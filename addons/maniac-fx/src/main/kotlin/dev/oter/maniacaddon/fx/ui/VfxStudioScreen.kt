package dev.oter.maniacaddon.fx.ui

import dev.oter.maniacaddon.fx.common.*
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.GuiGraphics
import net.minecraft.client.gui.screens.Screen
import net.minecraft.client.input.CharacterEvent
import net.minecraft.client.input.KeyEvent
import net.minecraft.client.input.MouseButtonEvent
import net.minecraft.core.BlockPos
import net.minecraft.network.chat.Component
import org.lwjgl.glfw.GLFW
import kotlin.math.floor
import kotlin.math.roundToInt

/**
 * Полноэкранный редактор VFX в стиле Blender / Blockbench / HollowEngine:
 * - Перетаскиваемые разделители между всеми панелями (Сцена, 3D Viewport, Инспектор, Таймлайн)
 * - Перемещение панелей Сцена ⇄ Инспектор ([⇄]), сворачивание ([−]) и развертывание ([⛶])
 * - Прямой 3D Transform Gizmo (стрелки X/Y/Z) прямо во вьюпорте
 * - История Ctrl+Z / Ctrl+Y и быстрая палитра цветов
 */
class VfxStudioScreen(
    private val parent: Screen?,
    initialPresetId: String = "abyss_portal"
) : Screen(Component.literal("ManiacFX Studio")) {

    private var spec: FxEffectSpec = (FxPresetLibrary.get(initialPresetId) ?: FxPresetLibrary.all().first()).copy()
    private val undoStack = ArrayDeque<FxEffectSpec>()
    private val redoStack = ArrayDeque<FxEffectSpec>()

    private var selectedNodeId: String? = spec.nodes.firstOrNull()?.id
    private var selectedProp: FxAnimProperty = FxAnimProperty.SCALE
    private var selectedInterp: FxInterp = FxInterp.EASE_IN_OUT

    private val viewport = VfxStudioViewport()

    // Настраиваемая раскладка окон (как в Blender / Blockbench)
    private var leftRatio = 0.21f
    private var rightRatio = 0.27f
    private var timelineRatio = 0.26f
    private var swapSides = false
    private var leftCollapsed = false
    private var rightCollapsed = false
    private var timelineCollapsed = false
    private var maximizedPanel: String? = null // "scene" | "viewport" | "inspector" | "timeline" | null

    private data class ClickHit(val id: String, val x: Int, val y: Int, val w: Int, val h: Int, val action: () -> Unit)
    private data class DragHit(val id: String, val x: Int, val y: Int, val w: Int, val h: Int, val onDrag: (Double, Double) -> Unit)

    private val clickHits = ArrayList<ClickHit>(96)
    private val dragHits = ArrayList<DragHit>(48)
    private var activeDragId: String? = null
    private var activeGizmoAxis: GizmoAxisScreen? = null
    private var gizmoDragStartNodePos: FxVec3 = FxVec3.ZERO
    private var gizmoDragStartNodeScale: FxVec3 = FxVec3.ONE
    private var gizmoDragStartX = 0.0
    private var gizmoDragStartY = 0.0
    private var gizmoReadoutText: String? = null

    private var vpBounds = intArrayOf(0, 0, 10, 10)
    private var inspBounds = intArrayOf(0, 0, 10, 10)
    private var sceneBounds = intArrayOf(0, 0, 10, 10)

    private var inspScroll = 0
    private var sceneScroll = 0
    private var presetMenuOpen = false
    private var addNodeMenuOpen = false

    private var editingTextTarget: String? = null
    private var editingDraft: String = ""
    private var editingColorSlot: String? = null

    private var toastText: String = ""
    private var toastUntilMs: Long = 0L

    private fun pushUndo(prev: FxEffectSpec = spec) {
        if (undoStack.lastOrNull() === prev) return
        undoStack.addLast(prev)
        if (undoStack.size > 40) undoStack.removeFirst()
        redoStack.clear()
    }

    private fun mutate(next: FxEffectSpec, recordUndo: Boolean = true) {
        if (next == spec) return
        if (recordUndo) pushUndo(spec)
        spec = next
    }

    private fun showToast(msg: String) {
        toastText = msg
        toastUntilMs = System.currentTimeMillis() + 2600L
    }

    override fun isPauseScreen(): Boolean = false

    override fun renderBackground(guiGraphics: GuiGraphics, mouseX: Int, mouseY: Int, partialTick: Float) {}

    override fun onClose() {
        viewport.dispose()
        Minecraft.getInstance().setScreen(parent)
    }

    override fun render(gui: GuiGraphics, mouseX: Int, mouseY: Int, partialTick: Float) {
        clickHits.clear()
        dragHits.clear()

        val w = this.width
        val h = this.height
        val topH = 26
        val tlH = when {
            maximizedPanel == "timeline" -> h - topH
            maximizedPanel != null -> 0
            timelineCollapsed -> 22
            else -> (h * timelineRatio).toInt().coerceIn(110, (h - topH - 120).coerceAtLeast(110))
        }
        val workH = (h - topH - tlH).coerceAtLeast(80)

        val lW = when {
            maximizedPanel == "scene" -> if (!swapSides) w else 0
            maximizedPanel == "inspector" -> if (swapSides) w else 0
            maximizedPanel != null -> 0
            else -> {
                val collapsed = if (swapSides) rightCollapsed else leftCollapsed
                if (collapsed) 22 else (w * (if (swapSides) rightRatio else leftRatio)).toInt().coerceIn(135, (w * 0.42f).toInt())
            }
        }
        val rW = when {
            maximizedPanel == "inspector" -> if (!swapSides) w else 0
            maximizedPanel == "scene" -> if (swapSides) w else 0
            maximizedPanel != null -> 0
            else -> {
                val collapsed = if (swapSides) leftCollapsed else rightCollapsed
                if (collapsed) 22 else (w * (if (swapSides) leftRatio else rightRatio)).toInt().coerceIn(155, (w * 0.45f).toInt())
            }
        }
        val midX = lW
        val midW = (w - lW - rW).coerceAtLeast(0)

        gui.fill(0, 0, w, h, 0xFF0B0D13.toInt())

        // 1) СНАЧАЛА рисуем 3D Viewport (чтобы соседние панели чисто отсекали края!)
        if (midW > 20 && workH > 20 && (maximizedPanel == null || maximizedPanel == "viewport")) {
            drawViewportBody(gui, midX, topH, midW, workH, mouseX, mouseY)
        } else {
            vpBounds = intArrayOf(0, 0, 0, 0)
        }

        // 2) Боковые панели (с поддержкой перестановки Сцена ⇄ Инспектор)
        val leftIsInspector = swapSides
        if (lW > 0) {
            if (leftIsInspector) drawInspectorPanel(gui, 0, topH, lW, workH, mouseX, mouseY, isLeftSide = true)
            else drawScenePanel(gui, 0, topH, lW, workH, mouseX, mouseY, isLeftSide = true)
        }
        if (rW > 0) {
            if (leftIsInspector) drawScenePanel(gui, midX + midW, topH, rW, workH, mouseX, mouseY, isLeftSide = false)
            else drawInspectorPanel(gui, midX + midW, topH, rW, workH, mouseX, mouseY, isLeftSide = false)
        }

        // 3) Оверлей кнопок поверх 3D Viewport (чтобы не перекрывался панелями)
        if (midW > 20 && workH > 20 && (maximizedPanel == null || maximizedPanel == "viewport")) {
            drawViewportOverlay(gui, midX, topH, midW, workH, mouseX, mouseY)
        }

        // 4) Таймлайн снизу и Верхняя панель
        if (tlH > 0) drawTimelinePanel(gui, 0, topH + workH, w, tlH, mouseX, mouseY)
        drawTopBar(gui, w, topH, mouseX, mouseY)

        // 5) Перетаскиваемые разделители панелей (Blender / Blockbench splitters)
        if (maximizedPanel == null) {
            drawSplitters(gui, w, h, topH, workH, lW, rW, midX, midW, tlH, mouseX, mouseY)
        }

        // 6) Выпадающие меню и тосты
        if (presetMenuOpen) drawPresetDropdown(gui, w, mouseX, mouseY)
        if (addNodeMenuOpen) drawAddNodeDropdown(gui, if (!swapSides) lW else w - rW, topH, mouseX, mouseY)

        if (System.currentTimeMillis() < toastUntilMs && toastText.isNotEmpty()) {
            val tw = font.width(toastText) + 20
            val tx = (w - tw) / 2
            val ty = h - 28
            box(gui, tx, ty, tw, 18, 0xEC161B28.toInt(), 0xFF3B82F6.toInt())
            gui.drawString(font, toastText, tx + 10, ty + 5, 0xFFFFFFFF.toInt(), true)
        }
    }

    private fun drawSplitters(
        gui: GuiGraphics, w: Int, h: Int, topH: Int, workH: Int,
        lW: Int, rW: Int, midX: Int, midW: Int, tlH: Int, mx: Int, my: Int
    ) {
        // Левый разделитель
        if (lW > 22) {
            val sx = lW - 2
            val hov = mx in (sx - 2)..(sx + 4) && my in topH..(topH + workH)
            if (hov || activeDragId == "split:left") gui.fill(sx, topH, sx + 3, topH + workH, 0xFF3B82F6.toInt())
            dragHits += DragHit("split:left", sx - 3, topH, 7, workH) { dx, _ ->
                val f = (dx.toFloat() / w).coerceIn(0.14f, 0.40f)
                if (swapSides) rightRatio = f else leftRatio = f
            }
        }
        // Правый разделитель
        if (rW > 22) {
            val sx = midX + midW - 1
            val hov = mx in (sx - 3)..(sx + 4) && my in topH..(topH + workH)
            if (hov || activeDragId == "split:right") gui.fill(sx, topH, sx + 3, topH + workH, 0xFF3B82F6.toInt())
            dragHits += DragHit("split:right", sx - 3, topH, 7, workH) { dx, _ ->
                val f = ((w - dx.toFloat()) / w).coerceIn(0.16f, 0.44f)
                if (swapSides) leftRatio = f else rightRatio = f
            }
        }
        // Нижний разделитель (Таймлайн)
        if (!timelineCollapsed && tlH > 24) {
            val sy = topH + workH - 2
            val hov = my in (sy - 3)..(sy + 4)
            if (hov || activeDragId == "split:bottom") gui.fill(0, sy, w, sy + 3, 0xFF3B82F6.toInt())
            dragHits += DragHit("split:bottom", 0, sy - 3, w, 7) { _, dy ->
                timelineRatio = ((h - dy.toFloat()) / h).coerceIn(0.16f, 0.48f)
            }
        }
    }

    private fun drawTopBar(gui: GuiGraphics, w: Int, h: Int, mx: Int, my: Int) {
        gui.fill(0, 0, w, h, 0xFF131620.toInt())
        gui.fill(0, h - 1, w, h, 0xFF283044.toInt())

        val compact = w < 640
        val title = if (compact) "§b✦FX" else "§b✦ ManiacFX"
        gui.drawString(font, title, 8, 9, 0xFFFFFFFF.toInt(), false)
        var bx = 10 + font.width(if (compact) "✦FX" else "✦ ManiacFX") + 8

        val presetW = if (compact) 86 else 124
        bx += drawBtn(gui, "top:presets", "${clip(spec.name, presetW - 14)} ▾", bx, 4, presetW, 18, 0xFF1D2333.toInt(), 0xFF334155.toInt(), mx, my) {
            presetMenuOpen = !presetMenuOpen
            addNodeMenuOpen = false
        } + 4

        bx += drawBtn(gui, "top:new", if (compact) "+" else "+ Новый", bx, 4, if (compact) 20 else 54, 18, 0xFF1D2333.toInt(), 0xFF334155.toInt(), mx, my) {
            pushUndo()
            val newId = "custom_${System.currentTimeMillis() % 10000}"
            spec = FxPresetLibrary.createBlank(newId, "Новый эффект")
            selectedNodeId = spec.nodes.firstOrNull()?.id
            viewport.restart()
            showToast("Создан новый эффект")
        } + 3

        bx += drawBtn(gui, "top:save", if (compact) "Сохр." else "Сохранить", bx, 4, if (compact) 40 else 68, 18, 0xFF1D4ED8.toInt(), 0xFF3B82F6.toInt(), mx, my) {
            val targetId = if (spec.builtIn) "${spec.id}_custom" else spec.id
            spec = spec.copy(id = targetId, builtIn = false)
            FxPresetLibrary.saveUser(spec)
            showToast("Сохранено: fx_presets/${spec.id}.fx.json")
        } + 3

        bx += drawBtn(gui, "top:world", if (compact) "▶ Мир" else "▶ В мир", bx, 4, if (compact) 42 else 58, 18, 0xFF065F46.toInt(), 0xFF10B981.toInt(), mx, my) {
            spawnInWorld()
        } + 3

        // Undo / Redo + Сброс раскладки окон
        val canUndo = undoStack.isNotEmpty()
        bx += drawBtn(gui, "top:undo", "↶", bx, 4, 20, 18, if (canUndo) 0xFF1D2333.toInt() else 0xFF131620.toInt(), 0xFF334155.toInt(), mx, my) {
            if (undoStack.isNotEmpty()) {
                redoStack.addLast(spec)
                spec = undoStack.removeLast()
            }
        } + 2

        bx += drawBtn(gui, "top:layout", "⟲", bx, 4, 20, 18, 0xFF1D2333.toInt(), 0xFF334155.toInt(), mx, my) {
            leftRatio = 0.21f; rightRatio = 0.27f; timelineRatio = 0.26f
            leftCollapsed = false; rightCollapsed = false; timelineCollapsed = false
            swapSides = false; maximizedPanel = null
            showToast("Раскладка сброшена")
        } + 3

        if (!spec.builtIn && bx + 54 < w - 58) {
            drawBtn(gui, "top:del", "Удалить", bx, 4, 50, 18, 0xFF7F1D1D.toInt(), 0xFFEF4444.toInt(), mx, my) {
                FxPresetLibrary.deleteUser(spec.id)
                spec = FxPresetLibrary.all().first().copy()
                selectedNodeId = spec.nodes.firstOrNull()?.id
                viewport.restart()
            }
        }

        val closeW = if (compact) 32 else 66
        drawBtn(gui, "top:close", if (compact) "ESC" else "Закрыть", w - closeW - 6, 4, closeW, 18, 0xFF1D2333.toInt(), 0xFF475569.toInt(), mx, my) {
            onClose()
        }
    }

    private fun drawScenePanel(gui: GuiGraphics, x: Int, y: Int, w: Int, h: Int, mx: Int, my: Int, isLeftSide: Boolean) {
        sceneBounds = intArrayOf(x, y, w, h)
        box(gui, x, y, w, h, 0xFF151822.toInt(), 0xFF283044.toInt())

        val collapsed = (isLeftSide && !swapSides && leftCollapsed) || (!isLeftSide && swapSides && leftCollapsed)
        if (collapsed) {
            drawCollapsedStrip(gui, "scene", "С", x, y, w, h, mx, my) { leftCollapsed = false }
            return
        }

        // Заголовок окна с кнопками [⇄] [−] [⛶]
        gui.fill(x + 1, y + 1, x + w - 1, y + 23, 0xFF1B202E.toInt())
        gui.drawString(font, "Сцена", x + 8, y + 8, 0xFFE2E8F0.toInt(), false)

        var rxBtn = x + w - 20
        drawBtn(gui, "sc:max", if (maximizedPanel == "scene") "❐" else "⛶", rxBtn, y + 4, 16, 15, 0xFF1D2333.toInt(), 0xFF334155.toInt(), mx, my) {
            maximizedPanel = if (maximizedPanel == "scene") null else "scene"
        }
        rxBtn -= 18
        drawBtn(gui, "sc:col", "−", rxBtn, y + 4, 16, 15, 0xFF1D2333.toInt(), 0xFF334155.toInt(), mx, my) {
            maximizedPanel = null
            leftCollapsed = true
        }
        rxBtn -= 18
        drawBtn(gui, "sc:swap", "⇄", rxBtn, y + 4, 16, 15, 0xFF1D2333.toInt(), 0xFF334155.toInt(), mx, my) {
            swapSides = !swapSides
        }
        rxBtn -= 48
        if (rxBtn > x + 46) {
            drawBtn(gui, "scene:add", "+ Нода", rxBtn, y + 4, 46, 15, 0xFF1E3A8A.toInt(), 0xFF3B82F6.toInt(), mx, my) {
                addNodeMenuOpen = !addNodeMenuOpen
                presetMenuOpen = false
            }
        }

        var ry = y + 28 - sceneScroll
        val rootSel = selectedNodeId == null
        if (ry in (y + 24)..(y + h - 22)) {
            val bg = if (rootSel) 0xFF28354D.toInt() else 0xFF1A1E2B.toInt()
            box(gui, x + 5, ry, w - 10, 19, bg, if (rootSel) 0xFF3B82F6.toInt() else 0xFF252B3B.toInt())
            gui.drawString(font, "§e✦ §f${clip(spec.name, w - 28)}", x + 10, ry + 6, 0xFFFFFFFF.toInt(), false)
            clickHits += ClickHit("scene:root", x + 5, ry, w - 10, 19) {
                selectedNodeId = null
                editingTextTarget = null
            }
        }
        ry += 22

        for (node in spec.nodes) {
            if (ry in (y + 24)..(y + h - 22)) {
                val isSel = node.id == selectedNodeId
                val hov = mx in (x + 5)..(x + w - 5) && my in ry..(ry + 19)
                val bg = when {
                    isSel -> 0xFF253248.toInt()
                    hov -> 0xFF1E2331.toInt()
                    else -> 0x00000000
                }
                if (bg != 0) gui.fill(x + 6, ry, x + w - 6, ry + 19, bg)
                if (isSel) gui.fill(x + 6, ry, x + 8, ry + 19, 0xFF3B82F6.toInt())

                val icon = when (node.kind) {
                    FxNodeKind.EMITTER -> "§b☀"
                    FxNodeKind.GROUND_CIRCLE -> "§d◎"
                    FxNodeKind.BEAM -> "§e⚡"
                    FxNodeKind.SPHERE_DOME -> "§3◈"
                    FxNodeKind.CAMERA_SHAKE -> "§c≈"
                    FxNodeKind.SCREEN_FLASH -> "§6✦"
                }
                val nameCol = if (node.enabled) 0xFFE2E8F0.toInt() else 0xFF64748B.toInt()
                gui.drawString(font, "$icon §r${clip(node.name, (w - 68).coerceAtLeast(30))}", x + 12, ry + 5, nameCol, false)

                val bx0 = x + w - 54
                drawBtn(gui, "node:dup:${node.id}", "⧉", bx0, ry + 2, 15, 15, 0xFF1B202C.toInt(), 0xFF2D3548.toInt(), mx, my) {
                    val copy = node.copy(id = spec.nextUniqueId(node.kind.name.lowercase()), name = "${node.name} *")
                    mutate(spec.addNode(copy))
                    selectedNodeId = copy.id
                }
                drawBtn(gui, "node:eye:${node.id}", if (node.enabled) "§a●" else "§8○", bx0 + 17, ry + 2, 15, 15, 0xFF1B202C.toInt(), 0xFF2D3548.toInt(), mx, my) {
                    mutate(spec.withNode(node.copy(enabled = !node.enabled)))
                }
                drawBtn(gui, "node:del:${node.id}", "§c×", bx0 + 34, ry + 2, 15, 15, 0xFF1B202C.toInt(), 0xFF2D3548.toInt(), mx, my) {
                    mutate(spec.removeNode(node.id))
                    if (selectedNodeId == node.id) selectedNodeId = spec.nodes.firstOrNull()?.id
                }

                clickHits += ClickHit("node:sel:${node.id}", x + 6, ry, (w - 64).coerceAtLeast(24), 19) {
                    selectedNodeId = node.id
                    editingTextTarget = null
                    editingColorSlot = null
                }
            }
            ry += 21
        }
    }

    private fun drawViewportBody(gui: GuiGraphics, x: Int, y: Int, w: Int, h: Int, mx: Int, my: Int) {
        vpBounds = intArrayOf(x, y, w, h)
        viewport.hoveredGizmoAxis = viewport.pickGizmoAxis(mx.toFloat(), my.toFloat())?.axis ?: -1
        viewport.render(gui, spec, selectedNodeId, x, y, w, h)
    }

    private fun drawViewportOverlay(gui: GuiGraphics, x: Int, y: Int, w: Int, h: Int, mx: Int, my: Int) {
        // Плавающая панель сверху слева (Play, Reset, Grid, Gizmo mode, Max)
        var tx = x + 8
        val ty = y + 8
        val compact = w < 280
        val barW = if (compact) 168 else 238
        box(gui, tx - 3, ty - 3, barW, 22, 0xCC151822.toInt(), 0xFF2B3245.toInt())

        tx += drawBtn(gui, "vp:play", if (viewport.isPlaying) "⏸" else "▶", tx, ty, 20, 16,
            if (viewport.isPlaying) 0xFF1D4ED8.toInt() else 0xFF1D2230.toInt(), 0xFF334155.toInt(), mx, my) {
            viewport.isPlaying = !viewport.isPlaying
        } + 3
        tx += drawBtn(gui, "vp:rst", "↻", tx, ty, 20, 16, 0xFF1D2230.toInt(), 0xFF334155.toInt(), mx, my) {
            viewport.restart()
        } + 3
        tx += drawBtn(gui, "vp:grid", if (compact) "#" else "Сетка", tx, ty, if (compact) 20 else 38, 16,
            if (viewport.showFloor) 0xFF1D4ED8.toInt() else 0xFF1D2230.toInt(), 0xFF334155.toInt(), mx, my) {
            viewport.showFloor = !viewport.showFloor
        } + 3
        tx += drawBtn(gui, "vp:gizmo", if (compact) "✥" else viewport.gizmoMode.label, tx, ty, if (compact) 22 else 66, 16,
            if (viewport.gizmoMode != StudioGizmoMode.NONE) 0xFF1D4ED8.toInt() else 0xFF1D2230.toInt(), 0xFF334155.toInt(), mx, my) {
            val vals = StudioGizmoMode.entries
            viewport.gizmoMode = vals[(viewport.gizmoMode.ordinal + 1) % vals.size]
        } + 3
        tx += drawBtn(gui, "vp:cam", if (compact) "⌖" else "Камера", tx, ty, if (compact) 20 else 44, 16, 0xFF1D2230.toInt(), 0xFF334155.toInt(), mx, my) {
            viewport.resetCamera()
        } + 3
        drawBtn(gui, "vp:max", if (maximizedPanel == "viewport") "❐" else "⛶", tx, ty, 20, 16,
            if (maximizedPanel == "viewport") 0xFF1D4ED8.toInt() else 0xFF1D2230.toInt(), 0xFF334155.toInt(), mx, my) {
            maximizedPanel = if (maximizedPanel == "viewport") null else "viewport"
        }

        // Камера справа сверху
        if (w > 220) {
            val camStr = "Yaw ${viewport.yaw.roundToInt()}° | ${String.format("%.1f", viewport.distance)}m"
            val cw = font.width(camStr) + 10
            gui.fill(x + w - cw - 8, y + 8, x + w - 8, y + 23, 0xAA0C0E14.toInt())
            gui.drawString(font, camStr, x + w - cw - 3, y + 12, 0xFF94A3B8.toInt(), false)
        }

        // Инфо снизу слева
        val pStr = "Партиклов: ${viewport.liveParticleCount} | ${String.format("%.2f", viewport.simTime)}с"
        val pw = font.width(pStr) + 12
        gui.fill(x + 8, y + h - 22, x + 8 + pw, y + h - 6, 0xBC0C0E14.toInt())
        gui.drawString(font, pStr, x + 14, y + h - 18, 0xFF94A3B8.toInt(), false)

        // Readout при перетаскивании оси 3D гизмо
        val rTxt = gizmoReadoutText
        if (rTxt != null) {
            val rw = font.width(rTxt) + 14
            box(gui, mx + 12, my - 18, rw, 16, 0xE8131620.toInt(), 0xFF3B82F6.toInt())
            gui.drawString(font, rTxt, mx + 19, my - 14, 0xFFFFFFFF.toInt(), true)
        }

        // Drag областью вьюпорта (3D-орбита или ось гизмо)
        dragHits += DragHit("vp:area", x, y + 26, w, (h - 26).coerceAtLeast(10)) { _, _ -> }
    }

    private fun drawInspectorPanel(gui: GuiGraphics, x: Int, y: Int, w: Int, h: Int, mx: Int, my: Int, isLeftSide: Boolean) {
        inspBounds = intArrayOf(x, y, w, h)
        box(gui, x, y, w, h, 0xFF151822.toInt(), 0xFF283044.toInt())

        val collapsed = (!isLeftSide && !swapSides && rightCollapsed) || (isLeftSide && swapSides && rightCollapsed)
        if (collapsed) {
            drawCollapsedStrip(gui, "insp", "И", x, y, w, h, mx, my) { rightCollapsed = false }
            return
        }

        gui.fill(x + 1, y + 1, x + w - 1, y + 23, 0xFF1B202E.toInt())
        gui.drawString(font, "Инспектор", x + 8, y + 8, 0xFFE2E8F0.toInt(), false)

        var rxBtn = x + w - 20
        drawBtn(gui, "in:max", if (maximizedPanel == "inspector") "❐" else "⛶", rxBtn, y + 4, 16, 15, 0xFF1D2333.toInt(), 0xFF334155.toInt(), mx, my) {
            maximizedPanel = if (maximizedPanel == "inspector") null else "inspector"
        }
        rxBtn -= 18
        drawBtn(gui, "in:col", "−", rxBtn, y + 4, 16, 15, 0xFF1D2333.toInt(), 0xFF334155.toInt(), mx, my) {
            maximizedPanel = null
            rightCollapsed = true
        }
        rxBtn -= 18
        drawBtn(gui, "in:swap", "⇄", rxBtn, y + 4, 16, 15, 0xFF1D2333.toInt(), 0xFF334155.toInt(), mx, my) {
            swapSides = !swapSides
        }

        val node = selectedNodeId?.let { spec.node(it) }
        var cy = y + 28 - inspScroll
        val minY = y + 24
        val maxY = y + h

        if (node == null) {
            cy = drawSectionTitle(gui, "Эффект", x, cy, w, minY, maxY)
            cy = drawEditableNameField(gui, "effect_name", "Название", spec.name, x, cy, w, minY, maxY)
            cy = drawSliderRow(gui, "insp:dur", "Длительность", spec.timeline.duration, 0.5f, 30f, x, cy, w, minY, maxY) { v ->
                mutate(spec.copy(timeline = spec.timeline.copy(duration = (v * 10f).roundToInt() / 10f)), recordUndo = false)
            }
            cy = drawToggleRow(gui, "insp:loop", "Зациклить", spec.timeline.loop, x, cy, w, minY, maxY, mx, my) {
                mutate(spec.copy(timeline = spec.timeline.copy(loop = !spec.timeline.loop)))
            }
            drawSliderRow(gui, "insp:rad", "Дальность", spec.boundingRadius, 1f, 24f, x, cy, w, minY, maxY) { v ->
                mutate(spec.copy(boundingRadius = v), recordUndo = false)
            }
            return
        }

        cy = drawEditableNameField(gui, "node_name", "Имя", node.name, x, cy, w, minY, maxY)

        cy = drawSectionTitle(gui, "Трансформация", x, cy, w, minY, maxY)
        cy = drawSliderRow(gui, "tr:px", "Позиция X", node.position.x, -8f, 8f, x, cy, w, minY, maxY) { v ->
            mutate(spec.withNode(node.copy(position = node.position.copy(x = v))), recordUndo = false)
        }
        cy = drawSliderRow(gui, "tr:py", "Позиция Y", node.position.y, -4f, 12f, x, cy, w, minY, maxY) { v ->
            mutate(spec.withNode(node.copy(position = node.position.copy(y = v))), recordUndo = false)
        }
        cy = drawSliderRow(gui, "tr:pz", "Позиция Z", node.position.z, -8f, 8f, x, cy, w, minY, maxY) { v ->
            mutate(spec.withNode(node.copy(position = node.position.copy(z = v))), recordUndo = false)
        }
        cy = drawSliderRow(gui, "tr:sc", "Масштаб", node.scale.x, 0.1f, 4f, x, cy, w, minY, maxY) { v ->
            mutate(spec.withNode(node.copy(scale = FxVec3(v, v, v))), recordUndo = false)
        }

        when (node.kind) {
            FxNodeKind.EMITTER -> {
                val em = node.emitter ?: return
                fun upd(next: FxEmitterConfig, rec: Boolean = true) = mutate(spec.withNode(node.copy(emitter = next)), rec)

                cy = drawSectionTitle(gui, "Материал и Форма", x, cy, w, minY, maxY)
                cy = drawCycleRow(gui, "em:sprite", "Спрайт", em.sprite.displayName, x, cy, w, minY, maxY, mx, my) {
                    val vals = FxSpriteKind.entries
                    upd(em.copy(sprite = vals[(em.sprite.ordinal + 1) % vals.size]))
                }
                cy = drawBlendPreviewRow(gui, "em:blend", em.blend, x, cy, w, minY, maxY) {
                    upd(em.copy(blend = if (em.blend == FxBlendMode.ADDITIVE) FxBlendMode.ALPHA else FxBlendMode.ADDITIVE))
                }
                cy = drawCycleRow(gui, "em:shape", "Форма", em.shape.displayName, x, cy, w, minY, maxY, mx, my) {
                    val vals = FxSpawnShape.entries
                    upd(em.copy(shape = vals[(em.shape.ordinal + 1) % vals.size]))
                }

                cy = drawSectionTitle(gui, "Эмиссия и Физика", x, cy, w, minY, maxY)
                cy = drawSliderRow(gui, "em:rad", "Радиус", em.radius, 0.05f, 5f, x, cy, w, minY, maxY) { upd(em.copy(radius = it), false) }
                cy = drawSliderRow(gui, "em:rate", "Частота", em.rate, 0f, 120f, x, cy, w, minY, maxY) { upd(em.copy(rate = it), false) }
                cy = drawSliderRow(gui, "em:burst", "Вспышка", em.burst.toFloat(), 0f, 120f, x, cy, w, minY, maxY) { upd(em.copy(burst = it.roundToInt()), false) }
                cy = drawSliderRow(gui, "em:spd", "Скорость", em.speedMax, 0f, 15f, x, cy, w, minY, maxY) { upd(em.copy(speedMin = it * 0.4f, speedMax = it), false) }
                cy = drawSliderRow(gui, "em:grav", "Гравитация", em.gravity, -4f, 12f, x, cy, w, minY, maxY) { upd(em.copy(gravity = it), false) }
                cy = drawSliderRow(gui, "em:noise", "Шум", em.noiseStrength, 0f, 3f, x, cy, w, minY, maxY) { upd(em.copy(noiseStrength = it), false) }
                cy = drawSliderRow(gui, "em:s0", "Разм. старт", em.sizeStart, 0.02f, 2f, x, cy, w, minY, maxY) { upd(em.copy(sizeStart = it), false) }
                cy = drawSliderRow(gui, "em:s1", "Разм. конец", em.sizeEnd, 0f, 2f, x, cy, w, minY, maxY) { upd(em.copy(sizeEnd = it), false) }
                cy = drawSliderRow(gui, "em:tr", "Шлейф", em.trailWidth, 0f, 0.25f, x, cy, w, minY, maxY) { upd(em.copy(trailWidth = it), false) }
                cy = drawToggleRow(gui, "em:vel", "По скорости", em.velocityAligned, x, cy, w, minY, maxY, mx, my) { upd(em.copy(velocityAligned = !em.velocityAligned)) }
                cy = drawToggleRow(gui, "em:col", "Отскок", em.collideWithWorld, x, cy, w, minY, maxY, mx, my) { upd(em.copy(collideWithWorld = !em.collideWithWorld)) }

                cy = drawSectionTitle(gui, "Цвета", x, cy, w, minY, maxY)
                cy = drawColorSection(gui, "start", "Старт", em.colorStart, x, cy, w, minY, maxY) { upd(em.copy(colorStart = it), false) }
                drawColorSection(gui, "end", "Конец", em.colorEnd, x, cy, w, minY, maxY) { upd(em.copy(colorEnd = it), false) }
            }

            FxNodeKind.GROUND_CIRCLE -> {
                val c = node.circle ?: return
                fun upd(next: FxCircleConfig, rec: Boolean = true) = mutate(spec.withNode(node.copy(circle = next)), rec)
                cy = drawSectionTitle(gui, "Магический круг", x, cy, w, minY, maxY)
                cy = drawCycleRow(gui, "gc:spr", "Текстура", c.sprite.displayName, x, cy, w, minY, maxY, mx, my) {
                    val vals = FxSpriteKind.entries
                    upd(c.copy(sprite = vals[(c.sprite.ordinal + 1) % vals.size]))
                }
                cy = drawBlendPreviewRow(gui, "gc:blend", c.blend, x, cy, w, minY, maxY) {
                    upd(c.copy(blend = if (c.blend == FxBlendMode.ADDITIVE) FxBlendMode.ALPHA else FxBlendMode.ADDITIVE))
                }
                cy = drawSliderRow(gui, "gc:rad", "Радиус", c.radius, 0.2f, 8f, x, cy, w, minY, maxY) { upd(c.copy(radius = it), false) }
                cy = drawSliderRow(gui, "gc:spin", "Вращ. °/с", c.spinSpeedDeg, -180f, 180f, x, cy, w, minY, maxY) { upd(c.copy(spinSpeedDeg = it), false) }
                cy = drawSliderRow(gui, "gc:pulse", "Пульс", c.pulseAmp, 0f, 0.4f, x, cy, w, minY, maxY) { upd(c.copy(pulseAmp = it), false) }
                drawColorSection(gui, "circle", "Оттенок", c.color, x, cy, w, minY, maxY) { upd(c.copy(color = it), false) }
            }

            FxNodeKind.BEAM -> {
                val b = node.beam ?: return
                fun upd(next: FxBeamConfig, rec: Boolean = true) = mutate(spec.withNode(node.copy(beam = next)), rec)
                cy = drawSectionTitle(gui, "Луч / Молния", x, cy, w, minY, maxY)
                cy = drawSliderRow(gui, "bm:ex", "Конец dX", b.endOffset.x, -12f, 12f, x, cy, w, minY, maxY) { upd(b.copy(endOffset = b.endOffset.copy(x = it)), false) }
                cy = drawSliderRow(gui, "bm:ey", "Конец dY", b.endOffset.y, -12f, 120f, x, cy, w, minY, maxY) { upd(b.copy(endOffset = b.endOffset.copy(y = it)), false) }
                cy = drawSliderRow(gui, "bm:ez", "Конец dZ", b.endOffset.z, -12f, 12f, x, cy, w, minY, maxY) { upd(b.copy(endOffset = b.endOffset.copy(z = it)), false) }
                cy = drawSliderRow(gui, "bm:w", "Ширина", b.width, 0.03f, 4f, x, cy, w, minY, maxY) { upd(b.copy(width = it), false) }
                cy = drawSliderRow(gui, "bm:seg", "Сегменты", b.segments.toFloat(), 2f, 40f, x, cy, w, minY, maxY) { upd(b.copy(segments = it.roundToInt()), false) }
                cy = drawSliderRow(gui, "bm:n", "Искажение", b.noiseAmp, 0f, 1.5f, x, cy, w, minY, maxY) { upd(b.copy(noiseAmp = it), false) }
                drawColorSection(gui, "beam", "Цвет луча", b.color, x, cy, w, minY, maxY) { upd(b.copy(color = it), false) }
            }

            FxNodeKind.SPHERE_DOME -> {
                val d = node.dome ?: return
                fun upd(next: FxDomeConfig) = mutate(spec.withNode(node.copy(dome = next)), false)
                cy = drawSectionTitle(gui, "Купол Френеля", x, cy, w, minY, maxY)
                cy = drawSliderRow(gui, "dm:r", "Радиус", d.radius, 0.3f, 6f, x, cy, w, minY, maxY) { upd(d.copy(radius = it)) }
                cy = drawSliderRow(gui, "dm:fp", "Френель", d.fresnelPower, 0.5f, 5f, x, cy, w, minY, maxY) { upd(d.copy(fresnelPower = it)) }
                drawColorSection(gui, "dome", "Цвет", d.color, x, cy, w, minY, maxY) { upd(d.copy(color = it)) }
            }

            FxNodeKind.CAMERA_SHAKE -> {
                val sh = node.shake ?: return
                fun upd(next: FxShakeConfig) = mutate(spec.withNode(node.copy(shake = next)), false)
                cy = drawSectionTitle(gui, "Тряска камеры", x, cy, w, minY, maxY)
                cy = drawSliderRow(gui, "sh:s", "Сила", sh.strength, 0.1f, 3f, x, cy, w, minY, maxY) { upd(sh.copy(strength = it)) }
                drawSliderRow(gui, "sh:d", "Радиус", sh.maxDistance, 4f, 96f, x, cy, w, minY, maxY) { upd(sh.copy(maxDistance = it)) }
            }

            FxNodeKind.SCREEN_FLASH -> {
                val fl = node.flash ?: return
                fun upd(next: FxFlashConfig) = mutate(spec.withNode(node.copy(flash = next)), false)
                cy = drawSectionTitle(gui, "Вспышка экрана", x, cy, w, minY, maxY)
                cy = drawSliderRow(gui, "fl:t", "Время (с)", fl.triggerTime, 0f, spec.timeline.duration, x, cy, w, minY, maxY) { upd(fl.copy(triggerTime = it)) }
                drawColorSection(gui, "flash", "Цвет", fl.color, x, cy, w, minY, maxY) { upd(fl.copy(color = it)) }
            }
        }
    }

    private fun drawTimelinePanel(gui: GuiGraphics, x: Int, y: Int, w: Int, h: Int, mx: Int, my: Int) {
        box(gui, x, y, w, h, 0xFF141720.toInt(), 0xFF283044.toInt())
        gui.fill(x + 1, y + 1, x + w - 1, y + 22, 0xFF1B202E.toInt())

        val dur = spec.timeline.duration.coerceAtLeast(0.2f)
        val curT = if (spec.timeline.loop) (viewport.simTime % dur) else viewport.simTime.coerceAtMost(dur)

        var tx = x + 8
        gui.drawString(font, "Таймлайн", tx, y + 7, 0xFFE2E8F0.toInt(), false)
        tx += 58

        if (timelineCollapsed) {
            drawBtn(gui, "tl:exp", "▲ Развернуть", w - 92, y + 3, 84, 16, 0xFF1D2333.toInt(), 0xFF334155.toInt(), mx, my) {
                timelineCollapsed = false
            }
            return
        }

        tx += drawBtn(gui, "tl:zero", "|<", tx, y + 3, 20, 16, 0xFF1D2333.toInt(), 0xFF334155.toInt(), mx, my) {
            viewport.restart()
        } + 3
        tx += drawBtn(gui, "tl:play", if (viewport.isPlaying) "⏸" else "▶", tx, y + 3, 20, 16, 0xFF1D4ED8.toInt(), 0xFF3B82F6.toInt(), mx, my) {
            viewport.isPlaying = !viewport.isPlaying
        } + 3
        tx += drawBtn(gui, "tl:loop", if (spec.timeline.loop) "Loop" else "Once", tx, y + 3, 38, 16,
            if (spec.timeline.loop) 0xFF065F46.toInt() else 0xFF1D2333.toInt(), 0xFF334155.toInt(), mx, my) {
            mutate(spec.copy(timeline = spec.timeline.copy(loop = !spec.timeline.loop)))
        } + 6

        gui.drawString(font, "${String.format("%.2f", curT)}/${String.format("%.1f", dur)}с", tx, y + 7, 0xFF93C5FD.toInt(), false)
        tx += 66

        val node = selectedNodeId?.let { spec.node(it) }
        if (node != null && tx + 130 < w - 42) {
            tx += drawBtn(gui, "tl:addkey", "+ Ключ", tx, y + 3, 48, 16, 0xFF1E3A8A.toInt(), 0xFF3B82F6.toInt(), mx, my) {
                val valNow = currentValueOf(node, selectedProp)
                mutate(spec.copy(timeline = spec.timeline.withKey(node.id, selectedProp, FxKeyframe(curT, valNow, selectedInterp))))
                showToast("Ключ поставлен на ${String.format("%.2f", curT)}с")
            } + 3
            tx += drawBtn(gui, "tl:delkey", "− Ключ", tx, y + 3, 48, 16, 0xFF7F1D1D.toInt(), 0xFFEF4444.toInt(), mx, my) {
                mutate(spec.copy(timeline = spec.timeline.withoutKeyAt(node.id, selectedProp, curT)))
            } + 3
            if (tx + 72 < w - 42) {
                drawBtn(gui, "tl:interp", selectedInterp.name, tx, y + 3, 72, 16, 0xFF1D2333.toInt(), 0xFF334155.toInt(), mx, my) {
                    val vals = FxInterp.entries
                    selectedInterp = vals[(selectedInterp.ordinal + 1) % vals.size]
                }
            }
        }

        drawBtn(gui, "tl:max", if (maximizedPanel == "timeline") "❐" else "⛶", w - 22, y + 3, 16, 15, 0xFF1D2333.toInt(), 0xFF334155.toInt(), mx, my) {
            maximizedPanel = if (maximizedPanel == "timeline") null else "timeline"
        }
        drawBtn(gui, "tl:col", "−", w - 40, y + 3, 16, 15, 0xFF1D2333.toInt(), 0xFF334155.toInt(), mx, my) {
            maximizedPanel = null
            timelineCollapsed = true
        }

        val headerW = (w * 0.20f).toInt().coerceIn(115, 165)
        val tracksY = y + 23
        val rulerH = 15
        val rowH = 14
        val gridX = x + headerW
        val gridW = (w - headerW - 8).coerceAtLeast(60)

        gui.fill(x + 1, tracksY, gridX, y + h - 1, 0xFF161923.toInt())
        gui.fill(gridX - 1, tracksY, gridX, y + h - 1, 0xFF283044.toInt())

        gui.fill(gridX, tracksY, gridX + gridW, tracksY + rulerH, 0xFF12151D.toInt())
        val marks = 8
        for (m in 0..marks) {
            val f = m.toFloat() / marks
            val mxPos = gridX + (f * gridW).toInt()
            gui.fill(mxPos, tracksY + 9, mxPos + 1, tracksY + rulerH, 0xFF475569.toInt())
            if (m < marks) {
                gui.drawString(font, String.format("%.1f", f * dur), mxPos + 2, tracksY + 3, 0xFF64748B.toInt(), false)
            }
        }
        dragHits += DragHit("tl:scrub", gridX, tracksY, gridW, (h - 24).coerceAtLeast(10)) { dx, _ ->
            viewport.isPlaying = false
            val frac = ((dx - gridX) / gridW).toFloat().coerceIn(0f, 1f)
            viewport.seekTo(frac * dur, spec)
        }

        for ((idx, prop) in FxAnimProperty.entries.withIndex()) {
            val ry = tracksY + rulerH + idx * rowH
            if (ry + rowH > y + h - 1) break
            val isSel = prop == selectedProp
            val keys = node?.let { n -> spec.timeline.tracks.firstOrNull { it.nodeId == n.id && it.property == prop }?.keys } ?: emptyList()

            if (isSel) gui.fill(x + 2, ry, gridX - 2, ry + rowH, 0xFF232D42.toInt())
            val color = propColor(prop)
            gui.fill(x + 5, ry + 2, x + 8, ry + rowH - 2, color)
            gui.drawString(font, clip(prop.displayName, headerW - 36), x + 12, ry + 3, if (isSel) 0xFFFFFFFF.toInt() else 0xFF94A3B8.toInt(), false)
            if (keys.isNotEmpty()) gui.drawString(font, "●${keys.size}", gridX - 22, ry + 3, color, false)

            clickHits += ClickHit("tl:prop:${prop.name}", x, ry, headerW, rowH) { selectedProp = prop }

            gui.fill(gridX, ry + rowH - 1, gridX + gridW, ry + rowH, 0xFF1B202C.toInt())
            if (keys.size >= 2) {
                val kx0 = gridX + ((keys.first().time / dur).coerceIn(0f, 1f) * gridW).toInt()
                val kx1 = gridX + ((keys.last().time / dur).coerceIn(0f, 1f) * gridW).toInt()
                gui.fill(kx0, ry + rowH / 2, kx1, ry + rowH / 2 + 1, color)
            }
            for (k in keys) {
                val kx = gridX + ((k.time / dur).coerceIn(0f, 1f) * gridW).toInt()
                drawDiamond(gui, kx, ry + rowH / 2, 4, color)
            }
        }

        val phX = gridX + ((curT / dur).coerceIn(0f, 1f) * gridW).toInt()
        gui.fill(phX - 3, tracksY, phX + 4, tracksY + 6, 0xFF60A5FA.toInt())
        gui.fill(phX, tracksY, phX + 1, y + h - 2, 0xFF60A5FA.toInt())
    }

    private fun drawCollapsedStrip(gui: GuiGraphics, id: String, letter: String, x: Int, y: Int, w: Int, h: Int, mx: Int, my: Int, onExpand: () -> Unit) {
        drawBtn(gui, "exp:$id", letter, x + 2, y + 6, w - 4, 24, 0xFF1D2333.toInt(), 0xFF3B82F6.toInt(), mx, my, onExpand)
    }

    // --- Виджеты инспектора ---
    private fun drawSectionTitle(gui: GuiGraphics, title: String, x: Int, y: Int, w: Int, minY: Int, maxY: Int): Int {
        if (y in minY..(maxY - 18)) {
            gui.fill(x + 6, y, x + w - 6, y + 15, 0xFF1E2434.toInt())
            gui.drawString(font, "▾ $title", x + 10, y + 4, 0xFF93C5FD.toInt(), false)
        }
        return y + 18
    }

    private fun drawEditableNameField(
        gui: GuiGraphics, key: String, label: String, current: String,
        x: Int, y: Int, w: Int, minY: Int, maxY: Int
    ): Int {
        if (y in minY..(maxY - 20)) {
            val active = editingTextTarget == key
            val shown = if (active) "$editingDraft|" else current
            gui.drawString(font, label, x + 8, y + 4, 0xFF94A3B8.toInt(), false)
            val fx = x + 56
            val fw = (w - 64).coerceAtLeast(40)
            box(gui, fx, y + 1, fw, 15, 0xFF0E1118.toInt(), if (active) 0xFF3B82F6.toInt() else 0xFF2D3548.toInt())
            gui.drawString(font, clip(shown, fw - 8), fx + 4, y + 4, 0xFFFFFFFF.toInt(), false)
            clickHits += ClickHit("edit:$key", fx, y + 1, fw, 15) {
                editingTextTarget = key
                editingDraft = current
            }
        }
        return y + 19
    }

    private fun drawSliderRow(
        gui: GuiGraphics, id: String, label: String, value: Float, minVal: Float, maxVal: Float,
        x: Int, y: Int, w: Int, minY: Int, maxY: Int, onChange: (Float) -> Unit
    ): Int {
        if (y in minY..(maxY - 16)) {
            val lblW = (w * 0.40f).toInt().coerceIn(58, 92)
            gui.drawString(font, clip(label, lblW - 4), x + 8, y + 3, 0xFFCBD5E1.toInt(), false)
            val sx = x + lblW + 4
            val sw = (w - lblW - 12).coerceAtLeast(38)
            val frac = ((value - minVal) / (maxVal - minVal)).coerceIn(0f, 1f)
            box(gui, sx, y + 1, sw, 13, 0xFF0F1219.toInt(), 0xFF2B3245.toInt())
            gui.fill(sx + 1, y + 2, sx + 1 + ((sw - 2) * frac).toInt(), y + 13, 0xFF2563EB.toInt())
            val numStr = if (maxVal - minVal >= 20f && value == value.roundToInt().toFloat()) value.roundToInt().toString()
            else String.format("%.2f", value)
            gui.drawString(font, numStr, sx + sw / 2 - font.width(numStr) / 2, y + 3, 0xFFFFFFFF.toInt(), true)

            dragHits += DragHit(id, sx, y + 1, sw, 13) { mx, _ ->
                val f = ((mx - sx) / sw).toFloat().coerceIn(0f, 1f)
                onChange(minVal + (maxVal - minVal) * f)
            }
        }
        return y + 16
    }

    private fun drawToggleRow(
        gui: GuiGraphics, id: String, label: String, state: Boolean,
        x: Int, y: Int, w: Int, minY: Int, maxY: Int, mx: Int, my: Int, onToggle: () -> Unit
    ): Int {
        if (y in minY..(maxY - 16)) {
            gui.drawString(font, clip(label, w - 62), x + 8, y + 3, 0xFFCBD5E1.toInt(), false)
            drawBtn(gui, id, if (state) "ВКЛ" else "ВЫКЛ", x + w - 50, y + 1, 42, 14,
                if (state) 0xFF065F46.toInt() else 0xFF1E2433.toInt(), 0xFF334155.toInt(), mx, my, onToggle)
        }
        return y + 17
    }

    private fun drawCycleRow(
        gui: GuiGraphics, id: String, label: String, valueText: String,
        x: Int, y: Int, w: Int, minY: Int, maxY: Int, mx: Int, my: Int, onClick: () -> Unit
    ): Int {
        if (y in minY..(maxY - 17)) {
            val lblW = (w * 0.36f).toInt().coerceIn(50, 80)
            gui.drawString(font, clip(label, lblW - 4), x + 8, y + 3, 0xFFCBD5E1.toInt(), false)
            val bw = (w - lblW - 12).coerceAtLeast(45)
            drawBtn(gui, id, clip(valueText, bw - 14) + " ▸", x + lblW + 4, y + 1, bw, 14,
                0xFF1D2333.toInt(), 0xFF334155.toInt(), mx, my, onClick)
        }
        return y + 17
    }

    private fun drawBlendPreviewRow(
        gui: GuiGraphics, id: String, blend: FxBlendMode,
        x: Int, y: Int, w: Int, minY: Int, maxY: Int, onToggle: () -> Unit
    ): Int {
        if (y in minY..(maxY - 18)) {
            val lblW = (w * 0.36f).toInt().coerceIn(50, 80)
            gui.drawString(font, "Смеш.", x + 8, y + 4, 0xFFCBD5E1.toInt(), false)
            val bx = x + lblW + 4
            val bw = (w - lblW - 12).coerceAtLeast(50)
            box(gui, bx, y + 1, bw, 15, 0xFF1A1E2B.toInt(), 0xFF3B82F6.toInt())
            gui.fill(bx + 3, y + 3, bx + 11, y + 14, 0xFF1E222B.toInt())
            gui.fill(bx + 11, y + 3, bx + 19, y + 14, 0xFFC8CDD6.toInt())
            gui.fill(bx + 6, y + 5, bx + 16, y + 11, if (blend == FxBlendMode.ADDITIVE) 0xFFFFAA33.toInt() else 0xBBFF8822.toInt())
            gui.drawString(font, if (blend == FxBlendMode.ADDITIVE) "Additive" else "Alpha", bx + 24, y + 4, 0xFFFFFFFF.toInt(), false)
            clickHits += ClickHit(id, bx, y + 1, bw, 15, onToggle)
        }
        return y + 18
    }

    private fun drawColorSection(
        gui: GuiGraphics, slot: String, label: String, col: FxRgba,
        x: Int, y: Int, w: Int, minY: Int, maxY: Int, onChange: (FxRgba) -> Unit
    ): Int {
        var cy = y
        val open = editingColorSlot == slot
        if (cy in minY..(maxY - 17)) {
            val lblW = (w * 0.38f).toInt().coerceIn(50, 86)
            gui.drawString(font, label, x + 8, cy + 3, 0xFFCBD5E1.toInt(), false)
            val cx = x + lblW + 4
            val cw = (w - lblW - 12).coerceAtLeast(36)
            box(gui, cx, cy + 1, cw, 13, col.toArgbInt(), if (open) 0xFFFFFFFF.toInt() else 0xFF334155.toInt())
            clickHits += ClickHit("col:$slot", cx, cy + 1, cw, 13) {
                editingColorSlot = if (open) null else slot
            }
        }
        cy += 16
        if (open) {
            // Быстрая палитра готовых оттенков
            val swatches = listOf(
                FxRgba.WHITE, FxRgba.CYAN, FxRgba.VIOLET, FxRgba(0.45f, 0.15f, 1f, 1f),
                FxRgba.GOLD, FxRgba(1f, 0.42f, 0.1f, 1f), FxRgba.CRIMSON, FxRgba(0.15f, 0.9f, 0.45f, 1f)
            )
            if (cy in minY..(maxY - 16)) {
                var sx = x + 10
                val sw = ((w - 20 - (swatches.size - 1) * 3) / swatches.size).coerceAtLeast(10)
                swatches.forEachIndexed { idx, swCol ->
                    box(gui, sx, cy, sw, 12, swCol.toArgbInt(), 0xFF475569.toInt())
                    clickHits += ClickHit("col:$slot:sw:$idx", sx, cy, sw, 12) {
                        onChange(swCol.copy(a = col.a))
                    }
                    sx += sw + 3
                }
            }
            cy += 15
            cy = drawSliderRow(gui, "col:$slot:r", "  R", col.r, 0f, 1f, x, cy, w, minY, maxY) { onChange(col.copy(r = it)) }
            cy = drawSliderRow(gui, "col:$slot:g", "  G", col.g, 0f, 1f, x, cy, w, minY, maxY) { onChange(col.copy(g = it)) }
            cy = drawSliderRow(gui, "col:$slot:b", "  B", col.b, 0f, 1f, x, cy, w, minY, maxY) { onChange(col.copy(b = it)) }
            cy = drawSliderRow(gui, "col:$slot:a", "  Alpha", col.a, 0f, 1f, x, cy, w, minY, maxY) { onChange(col.copy(a = it)) }
        }
        return cy
    }

    private fun drawPresetDropdown(gui: GuiGraphics, screenW: Int, mx: Int, my: Int) {
        val list = FxPresetLibrary.all()
        val px = 76.coerceAtMost((screenW - 190).coerceAtLeast(8))
        val py = 24
        val pw = 180
        val ph = list.size * 19 + 8
        box(gui, px, py, pw, ph, 0xF4151822.toInt(), 0xFF3B82F6.toInt())
        list.forEachIndexed { idx, item ->
            val ry = py + 4 + idx * 19
            val bg = if (item.id == spec.id) 0xFF1D4ED8.toInt() else 0xFF1A1E2B.toInt()
            drawBtn(gui, "pre:${item.id}", (if (item.builtIn) "✦ " else "★ ") + item.name, px + 4, ry, pw - 8, 17, bg, 0xFF2D3548.toInt(), mx, my) {
                pushUndo()
                spec = item.copy()
                selectedNodeId = spec.nodes.firstOrNull()?.id
                presetMenuOpen = false
                viewport.restart()
            }
        }
    }

    private fun drawAddNodeDropdown(gui: GuiGraphics, anchorX: Int, topH: Int, mx: Int, my: Int) {
        val pw = 148
        val px = (anchorX - pw).coerceIn(6, (this.width - pw - 6).coerceAtLeast(6))
        val py = topH + 24
        val kinds = FxNodeKind.entries
        box(gui, px, py, pw, kinds.size * 19 + 8, 0xF4151822.toInt(), 0xFF3B82F6.toInt())
        kinds.forEachIndexed { idx, kind ->
            val ry = py + 4 + idx * 19
            drawBtn(gui, "add:${kind.name}", "+ ${kind.displayName}", px + 4, ry, pw - 8, 17, 0xFF1A1E2B.toInt(), 0xFF2D3548.toInt(), mx, my) {
                val id = spec.nextUniqueId(kind.name.lowercase())
                val newNode = when (kind) {
                    FxNodeKind.EMITTER -> FxNodeSpec(id, "Эмиттер", kind, emitter = FxEmitterConfig())
                    FxNodeKind.GROUND_CIRCLE -> FxNodeSpec(id, "Маг. круг", kind, position = FxVec3(0f, 0.02f, 0f), circle = FxCircleConfig())
                    FxNodeKind.BEAM -> FxNodeSpec(id, "Луч", kind, beam = FxBeamConfig())
                    FxNodeKind.SPHERE_DOME -> FxNodeSpec(id, "Купол", kind, position = FxVec3(0f, 0.8f, 0f), dome = FxDomeConfig())
                    FxNodeKind.CAMERA_SHAKE -> FxNodeSpec(id, "Тряска", kind, shake = FxShakeConfig())
                    FxNodeKind.SCREEN_FLASH -> FxNodeSpec(id, "Вспышка", kind, flash = FxFlashConfig())
                }
                mutate(spec.addNode(newNode))
                selectedNodeId = newNode.id
                addNodeMenuOpen = false
            }
        }
    }

    private fun drawBtn(
        gui: GuiGraphics, id: String, label: String,
        x: Int, y: Int, w: Int, h: Int,
        bg: Int, border: Int, mx: Int, my: Int,
        onClick: () -> Unit
    ): Int {
        val hov = mx in x..(x + w) && my in y..(y + h)
        box(gui, x, y, w, h, if (hov) brighten(bg) else bg, border)
        val tw = font.width(label)
        gui.drawString(font, label, x + (w - tw) / 2, y + (h - 8) / 2, 0xFFFFFFFF.toInt(), false)
        clickHits += ClickHit(id, x, y, w, h, onClick)
        return w
    }

    private fun box(gui: GuiGraphics, x: Int, y: Int, w: Int, h: Int, bg: Int, border: Int) {
        gui.fill(x, y, x + w, y + h, bg)
        gui.fill(x, y, x + w, y + 1, border)
        gui.fill(x, y + h - 1, x + w, y + h, border)
        gui.fill(x, y, x + 1, y + h, border)
        gui.fill(x + w - 1, y, x + w, y + h, border)
    }

    private fun drawDiamond(gui: GuiGraphics, cx: Int, cy: Int, r: Int, col: Int) {
        for (dy in -r..r) {
            val span = r - kotlin.math.abs(dy)
            gui.fill(cx - span, cy + dy, cx + span + 1, cy + dy + 1, col)
        }
    }

    private fun brighten(argb: Int): Int {
        val a = argb ushr 24
        val r = ((argb ushr 16) and 0xFF) + 18
        val g = ((argb ushr 8) and 0xFF) + 18
        val b = (argb and 0xFF) + 18
        return (a shl 24) or (r.coerceAtMost(255) shl 16) or (g.coerceAtMost(255) shl 8) or b.coerceAtMost(255)
    }

    private fun clip(s: String, maxW: Int): String {
        if (maxW <= 8) return ""
        if (font.width(s) <= maxW) return s
        var cur = s
        while (cur.length > 1 && font.width("$cur..") > maxW) cur = cur.dropLast(1)
        return "$cur.."
    }

    private fun currentValueOf(node: FxNodeSpec, prop: FxAnimProperty): Float = when (prop) {
        FxAnimProperty.POS_X -> node.position.x
        FxAnimProperty.POS_Y -> node.position.y
        FxAnimProperty.POS_Z -> node.position.z
        FxAnimProperty.ROT_Y -> node.rotation.y
        FxAnimProperty.SCALE -> node.scale.x
        FxAnimProperty.ALPHA -> 1f
        FxAnimProperty.RATE -> 1f
    }

    private fun propColor(prop: FxAnimProperty): Int = when (prop) {
        FxAnimProperty.POS_X -> 0xFFE06C75.toInt()
        FxAnimProperty.POS_Y -> 0xFF98C379.toInt()
        FxAnimProperty.POS_Z -> 0xFF61AFEF.toInt()
        FxAnimProperty.ROT_Y -> 0xFFC678DD.toInt()
        FxAnimProperty.SCALE -> 0xFFE5C07B.toInt()
        FxAnimProperty.ALPHA -> 0xFFABB2BF.toInt()
        FxAnimProperty.RATE -> 0xFF56B6C2.toInt()
    }

    private fun spawnInWorld() {
        val player = Minecraft.getInstance().player
        if (player == null) {
            showToast("Зайдите в мир для теста")
            return
        }
        val look = player.lookAngle
        val tx = player.x + look.x * 3.5
        val tz = player.z + look.z * 3.5
        val level = Minecraft.getInstance().level
        var ty = player.y
        if (level != null) {
            val pos = BlockPos.MutableBlockPos(floor(tx).toInt(), floor(ty + 1.0).toInt(), floor(tz).toInt())
            for (step in 0 until 6) {
                if (!level.getBlockState(pos).getCollisionShape(level, pos).isEmpty) {
                    ty = (pos.y + 1).toDouble()
                    break
                }
                pos.y -= 1
            }
        }
        ManiacFxApi.playSpec(spec, tx, ty, tz, 1.0f, -1f)
        showToast("Запущено в мире: ${spec.name}")
    }

    // --- Ввод ---
    override fun mouseClicked(event: MouseButtonEvent, isDoubleClick: Boolean): Boolean {
        val mx = event.x().toInt()
        val my = event.y().toInt()

        // 1. Проверка клика по 3D-стрелке Gizmo в приоритете!
        if (event.button() == 0 && mx in vpBounds[0]..(vpBounds[0] + vpBounds[2]) && my in (vpBounds[1] + 26)..(vpBounds[1] + vpBounds[3])) {
            val axis = viewport.pickGizmoAxis(event.x().toFloat(), event.y().toFloat())
            val node = selectedNodeId?.let { spec.node(it) }
            if (axis != null && node != null) {
                pushUndo()
                activeDragId = "gizmo:axis"
                activeGizmoAxis = axis
                gizmoDragStartNodePos = node.position
                gizmoDragStartNodeScale = node.scale
                gizmoDragStartX = event.x()
                gizmoDragStartY = event.y()
                return true
            }
        }

        // 2. Разделители панелей в приоритете над обычными областями
        for (i in dragHits.lastIndex downTo 0) {
            val d = dragHits[i]
            if (d.id.startsWith("split:") && mx in d.x..(d.x + d.w) && my in d.y..(d.y + d.h)) {
                activeDragId = d.id
                d.onDrag(event.x(), event.y())
                return true
            }
        }

        for (i in clickHits.lastIndex downTo 0) {
            val hit = clickHits[i]
            if (mx in hit.x..(hit.x + hit.w) && my in hit.y..(hit.y + hit.h)) {
                hit.action()
                return true
            }
        }
        for (i in dragHits.lastIndex downTo 0) {
            val d = dragHits[i]
            if (mx in d.x..(d.x + d.w) && my in d.y..(d.y + d.h)) {
                if (d.id != "vp:area" && d.id != "tl:scrub") pushUndo()
                activeDragId = d.id
                d.onDrag(event.x(), event.y())
                return true
            }
        }
        editingTextTarget = null
        presetMenuOpen = false
        addNodeMenuOpen = false
        return super.mouseClicked(event, isDoubleClick)
    }

    override fun mouseDragged(event: MouseButtonEvent, dragX: Double, dragY: Double): Boolean {
        val dragId = activeDragId ?: return super.mouseDragged(event, dragX, dragY)
        if (dragId == "gizmo:axis") {
            val ax = activeGizmoAxis ?: return true
            val node = selectedNodeId?.let { spec.node(it) } ?: return true
            val sx = ax.tx - ax.ox
            val sy = ax.ty - ax.oy
            val sLen2 = sx * sx + sy * sy
            if (sLen2 < 1f) return true
            val mdx = (event.x() - gizmoDragStartX).toFloat()
            val mdy = (event.y() - gizmoDragStartY).toFloat()
            val projPx = (mdx * sx + mdy * sy) / kotlin.math.sqrt(sLen2)
            val fine = if (event.hasShiftDown()) 0.15f else 1.0f
            val deltaWorld = projPx * ax.worldPerPixel * fine

            if (viewport.gizmoMode == StudioGizmoMode.SCALE) {
                val nextScale = (gizmoDragStartNodeScale.x + deltaWorld).coerceIn(0.1f, 5f)
                spec = spec.withNode(node.copy(scale = FxVec3(nextScale, nextScale, nextScale)))
                gizmoReadoutText = "Scale: ${String.format("%.2f", nextScale)}"
            } else {
                val nextPos = when (ax.axis) {
                    0 -> gizmoDragStartNodePos.copy(x = gizmoDragStartNodePos.x + deltaWorld)
                    1 -> gizmoDragStartNodePos.copy(y = gizmoDragStartNodePos.y + deltaWorld)
                    else -> gizmoDragStartNodePos.copy(z = gizmoDragStartNodePos.z + deltaWorld)
                }
                spec = spec.withNode(node.copy(position = nextPos))
                val axisName = arrayOf("X", "Y", "Z")[ax.axis]
                val v = arrayOf(nextPos.x, nextPos.y, nextPos.z)[ax.axis]
                gizmoReadoutText = "$axisName: ${String.format("%.2f", v)}"
            }
            return true
        }
        if (dragId == "vp:area") {
            if (event.button() == 1) {
                val yawRad = Math.toRadians(viewport.yaw.toDouble()).toFloat()
                val rx = kotlin.math.cos(yawRad)
                val rz = -kotlin.math.sin(yawRad)
                val spd = viewport.distance * 0.0028f
                viewport.targetX -= rx * dragX.toFloat() * spd
                viewport.targetZ -= rz * dragX.toFloat() * spd
                viewport.targetY += dragY.toFloat() * spd
            } else {
                viewport.yaw = (viewport.yaw - dragX.toFloat() * 0.45f) % 360f
                viewport.pitch = (viewport.pitch + dragY.toFloat() * 0.45f).coerceIn(-85f, 85f)
            }
            return true
        }
        val d = dragHits.firstOrNull { it.id == dragId }
        if (d != null) {
            d.onDrag(event.x(), event.y())
            return true
        }
        return super.mouseDragged(event, dragX, dragY)
    }

    override fun mouseReleased(event: MouseButtonEvent): Boolean {
        activeDragId = null
        activeGizmoAxis = null
        gizmoReadoutText = null
        return super.mouseReleased(event)
    }

    override fun mouseScrolled(mouseX: Double, mouseY: Double, scrollX: Double, scrollY: Double): Boolean {
        val mx = mouseX.toInt()
        val my = mouseY.toInt()
        if (mx in vpBounds[0]..(vpBounds[0] + vpBounds[2]) && my in vpBounds[1]..(vpBounds[1] + vpBounds[3])) {
            viewport.distance = (viewport.distance - scrollY.toFloat() * 0.45f).coerceIn(1.1f, 22f)
            return true
        }
        if (mx in inspBounds[0]..(inspBounds[0] + inspBounds[2]) && my in inspBounds[1]..(inspBounds[1] + inspBounds[3])) {
            inspScroll = (inspScroll - scrollY.toInt() * 18).coerceIn(0, 480)
            return true
        }
        if (mx in sceneBounds[0]..(sceneBounds[0] + sceneBounds[2]) && my in sceneBounds[1]..(sceneBounds[1] + sceneBounds[3])) {
            sceneScroll = (sceneScroll - scrollY.toInt() * 18).coerceIn(0, 300)
            return true
        }
        return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY)
    }

    override fun keyPressed(event: KeyEvent): Boolean {
        if (event.isEscape()) {
            if (editingTextTarget != null) { editingTextTarget = null; return true }
            if (maximizedPanel != null) { maximizedPanel = null; return true }
            onClose()
            return true
        }
        val target = editingTextTarget
        if (target != null) {
            if (event.key() == GLFW.GLFW_KEY_BACKSPACE && editingDraft.isNotEmpty()) {
                editingDraft = editingDraft.dropLast(1); applyDraft(target); return true
            }
            if (event.key() == GLFW.GLFW_KEY_ENTER || event.key() == GLFW.GLFW_KEY_KP_ENTER) {
                applyDraft(target); editingTextTarget = null; return true
            }
            return true
        }
        if (event.hasControlDown() && event.key() == GLFW.GLFW_KEY_Z) {
            if (undoStack.isNotEmpty()) {
                redoStack.addLast(spec)
                spec = undoStack.removeLast()
                showToast("Отменено (Ctrl+Z)")
            }
            return true
        }
        if (event.hasControlDown() && event.key() == GLFW.GLFW_KEY_Y) {
            if (redoStack.isNotEmpty()) {
                undoStack.addLast(spec)
                spec = redoStack.removeLast()
                showToast("Повторено (Ctrl+Y)")
            }
            return true
        }
        when (event.key()) {
            GLFW.GLFW_KEY_SPACE -> { viewport.isPlaying = !viewport.isPlaying; return true }
            GLFW.GLFW_KEY_G -> { viewport.gizmoMode = StudioGizmoMode.TRANSLATE; return true }
            GLFW.GLFW_KEY_S -> { viewport.gizmoMode = StudioGizmoMode.SCALE; return true }
        }
        return super.keyPressed(event)
    }

    override fun charTyped(event: CharacterEvent): Boolean {
        val target = editingTextTarget ?: return super.charTyped(event)
        val cp = event.codepoint()
        if (cp >= 32) {
            editingDraft += event.codepointAsString()
            applyDraft(target)
            return true
        }
        return super.charTyped(event)
    }

    private fun applyDraft(target: String) {
        val clean = editingDraft.ifBlank { "Эффект" }
        if (target == "effect_name") {
            spec = spec.copy(name = clean)
        } else if (target == "node_name") {
            val id = selectedNodeId ?: return
            val node = spec.node(id) ?: return
            spec = spec.withNode(node.copy(name = clean))
        }
    }
}