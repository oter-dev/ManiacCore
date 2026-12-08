package dev.oter.maniacaddon.emotes.client

import dev.oter.maniacaddon.emotes.content.OterAnimations
import dev.oter.maniacaddon.emotes.physics.BiomechanicalSolver
import dev.oter.maniaccore.animation.OterAnimationBridge
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.GuiGraphics
import net.minecraft.client.gui.components.Button
import net.minecraft.client.gui.screens.Screen
import net.minecraft.client.input.MouseButtonEvent
import net.minecraft.network.chat.Component
import net.minecraft.sounds.SoundEvents
import org.lwjgl.glfw.GLFW
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin

class OterEmoteWheelScreen : Screen(Component.literal("OterEmotes")) {

    private var items: List<OterAnimations.WheelItem> = emptyList()
    private var hovered = -1
    private val openedAt = System.currentTimeMillis()
    private var heldLong = false
    private var gearButton: EditorGearButton? = null

    override fun init() {
        items = OterAnimations.wheelEmotes()
        gearButton = EditorGearButton(width - 44, 14, 30) {
            minecraft?.setScreen(OterAnimationEditorScreen(this))
        }.also { addRenderableWidget(it) }
    }

    override fun tick() {
        super.tick()
        val handle = getHandle()
        val down = if (handle != 0L) GLFW.glfwGetKey(handle, GLFW.GLFW_KEY_B) == GLFW.GLFW_PRESS else false
        if (down && System.currentTimeMillis() - openedAt > 220L) heldLong = true
        if (heldLong && !down) {
            if (hovered != -1) fire(items[hovered]) else onClose()
        }
    }

    override fun renderBackground(g: GuiGraphics, mouseX: Int, mouseY: Int, partialTick: Float) {
        g.fill(0, 0, width, height, 0x9906070B.toInt())
    }

    override fun render(g: GuiGraphics, mouseX: Int, mouseY: Int, partialTick: Float) {
        renderBackground(g, mouseX, mouseY, partialTick)
        val cx = width / 2
        val cy = height / 2
        val dx = mouseX - cx.toDouble()
        val dy = mouseY - cy.toDouble()

        hovered = if (items.isNotEmpty() && dx * dx + dy * dy >= 42 * 42 && !(gearButton?.isHoveredOrFocused == true)) {
            var a = atan2(dy, dx) + PI / 2.0
            if (a < 0) a += 2 * PI
            val step = (2 * PI) / items.size
            (((a + step / 2.0) / step).toInt() % items.size).coerceIn(0, items.size - 1)
        } else -1

        val stepDeg = if (items.isNotEmpty()) 360.0 / items.size else 90.0
        val radius = when {
            items.size > 6 -> 138
            items.size > 4 -> 124
            else -> 104
        }
        for (i in items.indices) {
            val item = items[i]
            val isHover = i == hovered
            val rad = Math.toRadians(i * stepDeg - 90.0)
            val px = (cx + cos(rad) * radius).toInt()
            val py = (cy + sin(rad) * radius).toInt()
            val cw = 132
            val ch = 34
            val x1 = px - cw / 2
            val y1 = py - ch / 2

            val bg = if (isHover) 0xFF1E1118.toInt() else 0xEE12141C.toInt()
            val border = if (isHover) 0xFFFF2E54.toInt() else 0xFF212430.toInt()
            g.fill(x1, y1, x1 + cw, y1 + ch, bg)
            g.fill(x1, y1, x1 + cw, y1 + 1, border)
            g.fill(x1, y1 + ch - 1, x1 + cw, y1 + ch, border)
            g.fill(x1, y1, x1 + 1, y1 + ch, border)
            g.fill(x1 + cw - 1, y1, x1 + cw, y1 + ch, border)
            if (isHover) g.fill(x1, y1, x1 + 2, y1 + ch, 0xFFFF2E54.toInt())

            g.drawCenteredString(font, item.title, px, py - 4, if (isHover) 0xFFF4F5F8.toInt() else 0xFF9EA4B8.toInt())
        }

        if (hovered != -1) {
            g.drawCenteredString(font, items[hovered].desc, cx, cy + radius + 44, 0xFFD4D8E4.toInt())
        } else {
            g.drawCenteredString(font, "OTER EMOTES [B]", cx, cy - 4, 0xFF7D8399.toInt())
        }

        // Телеметрия биомеханики локального игрока внизу экрана колеса
        Minecraft.getInstance().player?.let { p ->
            val bio = BiomechanicalSolver.get(p.uuid)
            val stamPct = (bio.staminaController.sampleStamina(partialTick) * 100f).toInt().coerceIn(0, 100)
            val loadPct = (bio.loadNormalized * 100f).toInt().coerceIn(0, 135)
            val status = when {
                bio.staminaController.isExhausted -> "ИСТОЩЕНИЕ (ТРЕМОР / БЛОК БЕГА)"
                bio.bracingSolver.braceWeight > 0.25f -> "УПОР В ПРЕПЯТСТВИЕ"
                loadPct >= 70 -> "ПЕРЕГРУЗ СПИНЫ"
                else -> "НОРМА"
            }
            val stamColor = if (bio.staminaController.isExhausted) 0xFFFF2E54.toInt() else 0xFF9EA4B8.toInt()
            g.drawCenteredString(
                font,
                "СТАМИНА: $stamPct%   •   НАГРУЗКА: $loadPct%   •   $status",
                cx, height - 22, stamColor
            )
        }

        super.render(g, mouseX, mouseY, partialTick)
        if (gearButton?.isHoveredOrFocused == true) {
            val tip = "РЕДАКТОР АНИМАЦИЙ"
            val tw = font.width(tip) + 12
            val tx = width - tw - 14
            g.fill(tx, 50, tx + tw, 68, 0xF00B0C10.toInt())
            g.fill(tx, 50, tx + tw, 51, 0xFFFF2E54.toInt())
            g.drawString(font, tip, tx + 6, 55, 0xFFF4F5F8.toInt(), false)
        }
    }

    override fun mouseClicked(event: MouseButtonEvent, doubleClick: Boolean): Boolean {
        if (super.mouseClicked(event, doubleClick)) return true
        if (event.button() == 0 && hovered != -1) {
            fire(items[hovered])
            return true
        }
        return false
    }

    private fun fire(item: OterAnimations.WheelItem) {
        val player = Minecraft.getInstance().player ?: return
        AnimationStateManager.triggerEmote(player.uuid, item.id, item.durationSec)
        player.playSound(SoundEvents.UI_BUTTON_CLICK.value(), 0.6f, 1.2f)
        val builtinIdx = when (item.id) {
            "greet" -> 0
            "panic" -> 1
            "point" -> 2
            "survey" -> 3
            else -> -1
        }
        if (builtinIdx >= 0) {
            OterAnimationBridge.sendEmoteToServer(builtinIdx)
        }
        onClose()
    }

    private fun getHandle(): Long {
        val w = Minecraft.getInstance().window ?: return 0L
        runCatching {
            val m = w.javaClass.methods.firstOrNull {
                (it.name == "handle" || it.name == "getWindow") &&
                        it.parameterCount == 0 && it.returnType == java.lang.Long.TYPE
            }
            if (m != null) return m.invoke(w) as Long
        }
        return runCatching {
            val f = w.javaClass.declaredFields.firstOrNull { it.type == java.lang.Long.TYPE } ?: return 0L
            f.isAccessible = true
            f.getLong(w)
        }.getOrDefault(0L)
    }

    override fun isPauseScreen(): Boolean = false

    private class EditorGearButton(
        x: Int,
        y: Int,
        size: Int,
        onClick: () -> Unit
    ) : Button(x, y, size, size, Component.empty(), { _ -> onClick() }, DEFAULT_NARRATION) {

        private val gearGrid = arrayOf(
            "...####...",
            ".#.####.#.",
            "##########",
            ".##....##.",
            "##..##..##",
            "##..##..##",
            ".##....##.",
            "##########",
            ".#.####.#.",
            "...####..."
        )

        override fun renderWidget(g: GuiGraphics, mouseX: Int, mouseY: Int, partialTick: Float) {
            val hover = isHoveredOrFocused
            val bg = if (hover) 0xFF1F1118.toInt() else 0xEE12141C.toInt()
            val border = if (hover) 0xFFFF2E54.toInt() else 0xFF212430.toInt()
            val ic = if (hover) 0xFFFF2E54.toInt() else 0xFF9EA4B8.toInt()

            g.fill(x, y, x + width, y + height, bg)
            g.fill(x, y, x + width, y + 1, border)
            g.fill(x, y + height - 1, x + width, y + height, border)
            g.fill(x, y, x + 1, y + height, border)
            g.fill(x + width - 1, y, x + width, y + height, border)

            val px = x + (width - 20) / 2
            val py = y + (height - 20) / 2
            for (r in gearGrid.indices) {
                val row = gearGrid[r]
                for (c in row.indices) {
                    if (row[c] == '#') {
                        g.fill(px + c * 2, py + r * 2, px + c * 2 + 2, py + r * 2 + 2, ic)
                    }
                }
            }
        }
    }
}