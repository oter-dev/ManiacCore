package dev.oter.maniacaddon.webui

import com.mojang.blaze3d.platform.InputConstants
import net.minecraft.client.KeyMapping
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.GuiGraphics
import net.minecraft.client.gui.components.AbstractWidget
import net.minecraft.client.gui.screens.Screen
import net.minecraft.network.chat.Component
import org.lwjgl.glfw.GLFW

class WebUiKeyBindsScreen(private val parent: Screen?) : Screen(Component.literal("Maniac KeyBinds")) {

    private enum class FilterMode { ALL, CONFLICTS, CATEGORY }

    private var filterMode = FilterMode.ALL
    private var selectedCategory: String = ""
    private var categories: List<String> = emptyList()

    private var listeningMapping: KeyMapping? = null
    private var listenStartMs: Long = 0L
    private var confirmResetAll = false

    private var scrollOffset = 0
    private var maxScroll = 0
    private val scrollRows = mutableListOf<Pair<AbstractWidget, Int>>()
    private val conflictMap = hashMapOf<KeyMapping, Boolean>()

    private fun boxW() = (width - 56).coerceIn(560, 840)
    private fun boxH() = (height - 80).coerceIn(300, 480)
    private fun boxX() = (width - boxW()) / 2
    private fun boxY() = (height - boxH()) / 2 + 12

    private fun listX() = boxX() + 204
    private fun listY() = boxY() + 58
    private fun listW() = boxW() - 230
    private fun listH() = boxH() - 116

    override fun shouldCloseOnEsc(): Boolean = listeningMapping == null

    override fun init() {
        scrollRows.clear()
        recomputeConflicts()

        val allMappings = Minecraft.getInstance().options.keyMappings
        val catList = allMappings.map { categoryLabel(it) }.distinct()
        // ManiacCore поднимаем наверх списка категорий
        categories = catList.sortedWith(compareBy<String> { !it.contains("Maniac", ignoreCase = true) }.thenBy { it })

        val bx = boxX()
        val by = boxY()
        val bw = boxW()
        val bh = boxH()

        val conflictCount = conflictMap.values.count { it }

        // Левый сайдбар фильтров
        var sy = by + 58
        addRenderableWidget(
            FlatActionButton(bx + 16, sy, 174, 30, "ВСЕ КЛАВИШИ", badgeText = "${allMappings.size}", active = filterMode == FilterMode.ALL) {
                filterMode = FilterMode.ALL
                scrollOffset = 0
                rebuild()
            }
        )
        sy += 35

        addRenderableWidget(
            FlatActionButton(
                bx + 16, sy, 174, 30, "КОНФЛИКТЫ",
                badgeText = "$conflictCount",
                active = filterMode == FilterMode.CONFLICTS,
                danger = conflictCount > 0
            ) {
                filterMode = FilterMode.CONFLICTS
                scrollOffset = 0
                rebuild()
            }
        )
        sy += 40

        for (cat in categories) {
            if (sy + 30 > by + bh - 62) break
            val shortName = if (cat.length > 18) cat.take(16) + ".." else cat
            val isAct = filterMode == FilterMode.CATEGORY && selectedCategory == cat
            addRenderableWidget(
                FlatActionButton(bx + 16, sy, 174, 28, shortName.uppercase(), active = isAct) {
                    filterMode = FilterMode.CATEGORY
                    selectedCategory = cat
                    scrollOffset = 0
                    rebuild()
                }
            )
            sy += 33
        }

        // Отфильтрованный список клавиш справа
        val filtered = allMappings.filter { m ->
            when (filterMode) {
                FilterMode.ALL -> true
                FilterMode.CONFLICTS -> conflictMap[m] == true
                FilterMode.CATEGORY -> categoryLabel(m) == selectedCategory
            }
        }

        val rx = listX()
        val rw = listW()
        var ry = listY()
        var prevCat = ""

        for (m in filtered) {
            val cat = categoryLabel(m)
            if (filterMode != FilterMode.CATEGORY && cat != prevCat) {
                prevCat = cat
                // Небольшой отступ под заголовок категории (рисуется в render)
                ry += 22
            }

            val isListening = (listeningMapping === m)
            val isConflict = (conflictMap[m] == true)
            val keyText = if (isListening) "НАЖМИТЕ..." else "[ ${m.translatedKeyMessage.string.uppercase()} ]"
            val actionLabel = Component.translatable(m.name).string

            val resetW = 68
            val keyBtnW = 140
            val labelW = (rw - keyBtnW - resetW - 12).coerceAtLeast(140)

            // Левый блок с названием действия (для наглядности и клика тоже активирует бинд)
            val titleBtn = FlatActionButton(
                x = rx,
                y = ry,
                width = labelW,
                height = 30,
                labelText = actionLabel,
                active = isListening,
                danger = isConflict && !isListening
            ) {
                startListening(m)
            }
            scrollRows.add(titleBtn to ry)
            addRenderableWidget(titleBtn)

            // Кнопка текущей клавиши
            val keyBtn = FlatActionButton(
                x = rx + labelW + 6,
                y = ry,
                width = keyBtnW,
                height = 30,
                labelText = keyText,
                active = isListening,
                danger = isConflict && !isListening
            ) {
                startListening(m)
            }
            scrollRows.add(keyBtn to ry)
            addRenderableWidget(keyBtn)

            // Кнопка сброса
            val resetBtn = FlatActionButton(
                x = rx + labelW + keyBtnW + 12,
                y = ry,
                width = resetW,
                height = 30,
                labelText = if (m.isDefault) "—" else "СБРОС",
                active = !m.isDefault
            ) {
                if (!m.isDefault) {
                    val opts = Minecraft.getInstance().options
                    m.setKey(m.defaultKey)
                    KeyMapping.resetMapping()
                    opts.save()
                    rebuild()
                }
            }
            scrollRows.add(resetBtn to ry)
            addRenderableWidget(resetBtn)

            ry += 36
        }

        val totalH = (ry - listY()).coerceAtLeast(0)
        maxScroll = (totalH - listH()).coerceAtLeast(0)
        scrollOffset = scrollOffset.coerceIn(0, maxScroll)
        applyScrollPositions()

        // Нижние кнопки
        addRenderableWidget(FlatActionButton(bx + 16, by + bh - 46, 174, 32, "НАЗАД", "back") {
            onClose()
        })

        val resetAllLabel = if (confirmResetAll) "ПОДТВЕРДИТЬ СБРОС?" else "СБРОСИТЬ ВСЁ"
        addRenderableWidget(
            FlatActionButton(bx + bw - 210, by + bh - 46, 194, 32, resetAllLabel, danger = confirmResetAll) {
                if (!confirmResetAll) {
                    confirmResetAll = true
                    rebuild()
                } else {
                    val opts = Minecraft.getInstance().options
                    for (km in opts.keyMappings) {
                        km.setKey(km.defaultKey)
                    }
                    KeyMapping.resetMapping()
                    opts.save()
                    confirmResetAll = false
                    rebuild()
                }
            }
        )
    }

    private fun startListening(m: KeyMapping) {
        confirmResetAll = false
        listeningMapping = m
        listenStartMs = System.currentTimeMillis()
        rebuild()
    }

    override fun tick() {
        super.tick()
        val target = listeningMapping ?: return
        if (System.currentTimeMillis() - listenStartMs < 130L) return

        val handle = getWindowHandle()
        if (handle == 0L) return

        // ESC отменяет ввод
        if (GLFW.glfwGetKey(handle, GLFW.GLFW_KEY_ESCAPE) == GLFW.GLFW_PRESS) {
            listeningMapping = null
            rebuild()
            return
        }

        // Delete / Backspace очищают бинд
        if (GLFW.glfwGetKey(handle, GLFW.GLFW_KEY_DELETE) == GLFW.GLFW_PRESS ||
            GLFW.glfwGetKey(handle, GLFW.GLFW_KEY_BACKSPACE) == GLFW.GLFW_PRESS
        ) {
            applyKeyBind(target, InputConstants.UNKNOWN)
            return
        }

        // Кнопки мыши 0..7
        for (btn in 0..7) {
            if (GLFW.glfwGetMouseButton(handle, btn) == GLFW.GLFW_PRESS) {
                applyKeyBind(target, InputConstants.Type.MOUSE.getOrCreate(btn))
                return
            }
        }

        // Клавиши клавиатуры
        for (k in GLFW.GLFW_KEY_SPACE..GLFW.GLFW_KEY_LAST) {
            if (k == GLFW.GLFW_KEY_ESCAPE || k == GLFW.GLFW_KEY_DELETE || k == GLFW.GLFW_KEY_BACKSPACE) continue
            if (GLFW.glfwGetKey(handle, k) == GLFW.GLFW_PRESS) {
                applyKeyBind(target, InputConstants.Type.KEYSYM.getOrCreate(k))
                return
            }
        }
    }

    private fun applyKeyBind(mapping: KeyMapping, key: InputConstants.Key) {
        val opts = Minecraft.getInstance().options
        mapping.setKey(key)
        KeyMapping.resetMapping()
        opts.save()
        listeningMapping = null
        rebuild()
    }

    private fun recomputeConflicts() {
        conflictMap.clear()
        val all = Minecraft.getInstance().options.keyMappings
        for (i in all.indices) {
            val a = all[i]
            if (a.isUnbound) {
                conflictMap[a] = false
                continue
            }
            var hasConflict = false
            for (j in all.indices) {
                if (i == j) continue
                val b = all[j]
                if (!b.isUnbound && a.same(b)) {
                    hasConflict = true
                    break
                }
            }
            conflictMap[a] = hasConflict
        }
    }

    private fun categoryLabel(m: KeyMapping): String {
        val cat = runCatching {
            val getter = m.javaClass.methods.firstOrNull {
                (it.name == "getCategory" || it.name == "category") && it.parameterCount == 0
            }
            getter?.invoke(m)
        }.getOrNull() ?: return "Разное"

        if (cat is String) return Component.translatable(cat).string
        val lbl = runCatching {
            cat.javaClass.methods.firstOrNull { it.name == "label" && it.parameterCount == 0 }?.invoke(cat) as? Component
        }.getOrNull()
        return lbl?.string ?: cat.toString()
    }

    private fun getWindowHandle(): Long {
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

    private fun rebuild() {
        clearWidgets()
        init()
    }

    private fun applyScrollPositions() {
        val top = listY()
        val bot = top + listH()
        for ((widget, baseY) in scrollRows) {
            val ny = baseY - scrollOffset
            widget.y = ny
            widget.visible = (ny + widget.height > top) && (ny < bot)
        }
    }

    override fun mouseScrolled(mouseX: Double, mouseY: Double, scrollX: Double, scrollY: Double): Boolean {
        scrollOffset = (scrollOffset - (scrollY * 32).toInt()).coerceIn(0, maxScroll)
        applyScrollPositions()
        return true
    }

    override fun renderBackground(g: GuiGraphics, mouseX: Int, mouseY: Int, partialTick: Float) {
        DormHorrorBackground.render(g, font, width, height, mouseX, mouseY, "KEYBINDS")

        val bx = boxX()
        val by = boxY()
        val bw = boxW()
        val bh = boxH()

        g.fill(bx, by, bx + bw, by + bh, 0xEE0B0C10.toInt())
        g.fill(bx, by, bx + bw, by + 1, 0xFF212430.toInt())
        g.fill(bx, by + bh - 1, bx + bw, by + bh, 0xFF212430.toInt())
        g.fill(bx, by, bx + 1, by + bh, 0xFF212430.toInt())
        g.fill(bx + bw - 1, by, bx + bw, by + bh, 0xFF212430.toInt())

        g.drawString(font, "НАЗНАЧЕНИЕ КЛАВИШ", bx + 18, by + 18, 0xFFF4F5F8.toInt(), false)
        val hint = if (listeningMapping != null) {
            "НАЖМИТЕ КЛАВИШУ  •  ESC — ОТМЕНА  •  DEL — ОЧИСТИТЬ"
        } else {
            "КРАСНЫЕ СТРОКИ — КОНФЛИКТ КЛАВИШ"
        }
        val hw = font.width(hint)
        g.drawString(
            font,
            hint,
            bx + bw - hw - 18,
            by + 18,
            if (listeningMapping != null) 0xFFFF2E54.toInt() else 0xFF7D8399.toInt(),
            false
        )

        g.fill(bx + 16, by + 44, bx + bw - 16, by + 45, 0xFF212430.toInt())
        g.fill(bx + 196, by + 45, bx + 197, by + bh - 16, 0xFF212430.toInt())
        g.fill(bx + 16, by + bh - 54, bx + bw - 16, by + bh - 53, 0xFF212430.toInt())
    }

    override fun render(g: GuiGraphics, mouseX: Int, mouseY: Int, partialTick: Float) {
        renderBackground(g, mouseX, mouseY, partialTick)

        for (child in renderables) {
            if (scrollRows.none { it.first === child }) {
                child.render(g, mouseX, mouseY, partialTick)
            }
        }

        val lx = listX()
        val ly = listY()
        val lw = listW()
        val lh = listH()

        g.enableScissor(lx - 2, ly, lx + lw + 2, ly + lh)
        for ((widget, _) in scrollRows) {
            if (widget.visible) {
                widget.render(g, mouseX, mouseY, partialTick)
            }
        }

        // Подписи категорий над группами (при фильтрах ALL / CONFLICTS)
        if (filterMode != FilterMode.CATEGORY) {
            val allMappings = Minecraft.getInstance().options.keyMappings.filter {
                filterMode == FilterMode.ALL || conflictMap[it] == true
            }
            var ry = ly - scrollOffset
            var prevCat = ""
            for (m in allMappings) {
                val cat = categoryLabel(m)
                if (cat != prevCat) {
                    prevCat = cat
                    if (ry + 16 >= ly && ry <= ly + lh) {
                        g.drawString(font, cat.uppercase(), lx + 2, ry + 6, 0xFFFF2E54.toInt(), false)
                    }
                    ry += 22
                }
                ry += 36
            }
        }
        g.disableScissor()

        if (maxScroll > 0) {
            val sbX = boxX() + boxW() - 16
            g.fill(sbX, ly, sbX + 3, ly + lh, 0xFF171923.toInt())
            val thumbH = (lh * lh / (lh + maxScroll)).coerceIn(24, lh)
            val thumbY = ly + ((lh - thumbH) * scrollOffset / maxScroll)
            g.fill(sbX, thumbY, sbX + 3, thumbY + thumbH, 0xFFFF2E54.toInt())
        }
    }

    override fun onClose() {
        listeningMapping = null
        minecraft?.setScreen(parent ?: WebUiMainScreen())
    }
}