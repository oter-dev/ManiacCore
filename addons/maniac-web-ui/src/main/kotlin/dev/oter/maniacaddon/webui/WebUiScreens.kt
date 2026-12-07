package dev.oter.maniacaddon.webui

import net.minecraft.client.Minecraft
import net.minecraft.client.OptionInstance
import net.minecraft.client.gui.GuiGraphics
import net.minecraft.client.gui.components.AbstractSliderButton
import net.minecraft.client.gui.components.AbstractWidget
import net.minecraft.client.gui.components.Button
import net.minecraft.client.gui.screens.Screen
import net.minecraft.client.resources.sounds.SimpleSoundInstance
import net.minecraft.client.sounds.SoundManager
import net.minecraft.network.chat.Component
import net.minecraft.sounds.SoundEvents
import net.minecraft.sounds.SoundSource
import net.minecraft.world.entity.player.PlayerModelPart

/* ============================================================
   ПЛОСКАЯ ТЕМА GTA 6 × MANIAC (БЕЗ ГРАДИЕНТОВ)
   ============================================================ */
private object FlatTheme {
    const val SURFACE = 0xEE0B0C10.toInt()
    const val CARD = 0xFF12141C.toInt()
    const val CARD_HOVER = 0xFF191C28.toInt()
    const val CARD_ACTIVE = 0xFF1E1118.toInt()
    const val BORDER = 0xFF212430.toInt()
    const val ACCENT = 0xFFFF2E54.toInt()
    const val TEXT = 0xFFF4F5F8.toInt()
    const val MUTED = 0xFF7D8399.toInt()

    fun drawCard(g: GuiGraphics, x: Int, y: Int, w: Int, h: Int, bg: Int = SURFACE, border: Int = BORDER) {
        g.fill(x, y, x + w, y + h, bg)
        g.fill(x, y, x + w, y + 1, border)
        g.fill(x, y + h - 1, x + w, y + h, border)
        g.fill(x, y, x + 1, y + h, border)
        g.fill(x + w - 1, y, x + w, y + h, border)
    }

    fun drawTooltip(g: GuiGraphics, text: String, mx: Int, my: Int, screenW: Int, screenH: Int) {
        if (text.isEmpty()) return
        val font = Minecraft.getInstance().font
        val tw = font.width(text) + 16
        val th = 20
        val tx = (mx + 12).coerceAtMost(screenW - tw - 8)
        val ty = (my - 24).coerceAtLeast(8).coerceAtMost(screenH - th - 8)
        drawCard(g, tx, ty, tw, th, 0xFF0B0C10.toInt(), ACCENT)
        g.drawString(font, text, tx + 8, ty + 6, TEXT, false)
    }
}

/* ============================================================
   ПЛОСКИЕ ВИДЖЕТЫ (НОЛЬ ГРАДИЕНТОВ)
   ============================================================ */
class FlatActionButton(
    x: Int,
    y: Int,
    width: Int,
    height: Int,
    private val labelText: String,
    private val iconId: String = "",
    private val badgeText: String = "",
    private val active: Boolean = false,
    private val danger: Boolean = false,
    onPressAction: () -> Unit
) : Button(x, y, width, height, Component.literal(labelText), { _ -> onPressAction() }, DEFAULT_NARRATION) {

    override fun playDownSound(soundManager: SoundManager) {
        soundManager.play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, 1.0f))
    }

    override fun renderWidget(g: GuiGraphics, mouseX: Int, mouseY: Int, partialTick: Float) {
        val hover = isHoveredOrFocused
        val bg = when {
            active && hover -> 0xFF28121B.toInt()
            active -> FlatTheme.CARD_ACTIVE
            hover && danger -> 0xFF2A1016.toInt()
            hover -> FlatTheme.CARD_HOVER
            else -> FlatTheme.CARD
        }
        val border = when {
            hover -> FlatTheme.ACCENT
            active -> FlatTheme.ACCENT
            else -> FlatTheme.BORDER
        }
        FlatTheme.drawCard(g, x, y, width, height, bg, border)

        if (active || hover) {
            g.fill(x, y, x + 2, y + height, FlatTheme.ACCENT)
        }

        val font = Minecraft.getInstance().font
        val textY = y + (height - 8) / 2
        var textX = x + 14

        if (iconId.isNotEmpty()) {
            val iw = PixelIcons.width(iconId, 2)
            val ih = PixelIcons.height(iconId, 2)
            val ic = if (hover || active || danger) FlatTheme.ACCENT else FlatTheme.MUTED
            PixelIcons.draw(g, iconId, x + 14, y + (height - ih) / 2, 2, ic)
            textX = x + 14 + iw + 12
        }

        val textColor = if (hover || active) FlatTheme.TEXT else 0xFFD4D8E4.toInt()
        g.drawString(font, labelText, textX, textY, textColor, false)

        if (badgeText.isNotEmpty()) {
            val bw = font.width(badgeText) + 12
            val bx = x + width - bw - 10
            val by = y + (height - 16) / 2
            g.fill(bx, by, bx + bw, by + 16, 0xFF0A0B0F.toInt())
            g.drawString(font, badgeText, bx + 6, by + 4, if (active || hover) FlatTheme.ACCENT else FlatTheme.MUTED, false)
        }
    }
}

class FlatIconButton(
    x: Int,
    y: Int,
    size: Int,
    private val iconId: String,
    val tooltipText: String,
    private val danger: Boolean = false,
    onPressAction: () -> Unit
) : Button(x, y, size, size, Component.empty(), { _ -> onPressAction() }, DEFAULT_NARRATION) {

    override fun playDownSound(soundManager: SoundManager) {
        soundManager.play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, 1.0f))
    }

    override fun renderWidget(g: GuiGraphics, mouseX: Int, mouseY: Int, partialTick: Float) {
        val hover = isHoveredOrFocused
        val bg = when {
            hover && danger -> 0xFF2E1018.toInt()
            hover -> FlatTheme.CARD_HOVER
            else -> FlatTheme.CARD
        }
        val border = if (hover) FlatTheme.ACCENT else FlatTheme.BORDER
        val ic = when {
            hover -> FlatTheme.TEXT
            danger -> FlatTheme.ACCENT
            else -> FlatTheme.MUTED
        }

        FlatTheme.drawCard(g, x, y, width, height, bg, border)
        val iw = PixelIcons.width(iconId, 2)
        val ih = PixelIcons.height(iconId, 2)
        PixelIcons.draw(g, iconId, x + (width - iw) / 2, y + (height - ih) / 2, 2, ic)
    }
}

class FlatSlider(
    x: Int,
    y: Int,
    width: Int,
    height: Int,
    private val caption: String,
    initialNorm: Double,
    private val formatter: (Double) -> String,
    private val onApply: (Double) -> Unit
) : AbstractSliderButton(x, y, width, height, Component.empty(), initialNorm.coerceIn(0.0, 1.0)) {

    init {
        updateMessage()
    }

    override fun updateMessage() {
        message = Component.literal("$caption: ${formatter(value)}")
    }

    override fun applyValue() {
        onApply(value)
    }

    override fun renderWidget(g: GuiGraphics, mouseX: Int, mouseY: Int, partialTick: Float) {
        val hover = isHoveredOrFocused
        FlatTheme.drawCard(g, x, y, width, height, FlatTheme.CARD, if (hover) FlatTheme.ACCENT else FlatTheme.BORDER)

        val font = Minecraft.getInstance().font
        g.drawString(font, caption, x + 14, y + (height - 8) / 2, 0xFFD4D8E4.toInt(), false)

        val barW = (width * 0.38f).toInt().coerceIn(90, 180)
        val barX = x + width - barW - 62
        val barY = y + height / 2 - 2
        g.fill(barX, barY, barX + barW, barY + 4, 0xFF232634.toInt())

        val fillW = (barW * value).toInt().coerceIn(0, barW)
        g.fill(barX, barY, barX + fillW, barY + 4, FlatTheme.ACCENT)
        val knobX = (barX + fillW - 2).coerceIn(barX, barX + barW - 4)
        g.fill(knobX, barY - 3, knobX + 4, barY + 7, FlatTheme.TEXT)

        val valStr = formatter(value)
        val vw = font.width(valStr)
        g.drawString(font, valStr, x + width - vw - 14, y + (height - 8) / 2, FlatTheme.ACCENT, false)
    }
}

/* ============================================================
   1. ГЛАВНЫЙ ЭКРАН (GTA 6 × МАНЬЯК В ОБЩЕЖИТИИ)
   ============================================================ */
class WebUiMainScreen : Screen(Component.literal("Maniac Dorm")) {

    private lateinit var page: UiPage
    private val iconButtons = mutableListOf<FlatIconButton>()
    private var addonCount = 0

    override fun shouldCloseOnEsc(): Boolean = minecraft?.level != null

    override fun init() {
        page = WebUiParser.parse("main")
        addonCount = AddonRegistry.refresh().size
        iconButtons.clear()

        val leftX = (width * 0.06f).toInt().coerceAtLeast(28)
        val menuW = 290
        val baseY = ((height - 260) / 2).coerceAtLeast(62)

        val mainButtons = page.buttons.filter { !it.iconOnly }
        var by = baseY + 86
        for ((idx, b) in mainButtons.withIndex()) {
            val isPlay = b.action == "play" || b.action == "vanilla:multiplayer" || idx == 0
            val badge = if (b.action.contains("addons")) "$addonCount" else ""
            addRenderableWidget(
                FlatActionButton(
                    x = leftX,
                    y = by,
                    width = menuW,
                    height = 44,
                    labelText = b.label,
                    iconId = b.icon,
                    badgeText = badge,
                    active = isPlay,
                    danger = b.danger
                ) { WebUi.dispatch(b.action) }
            )
            by += 52
        }

        val utilButtons = page.buttons.filter { it.iconOnly }
        var ux = leftX
        val uy = by + 10
        for (b in utilButtons) {
            val btn = FlatIconButton(
                x = ux,
                y = uy,
                size = 42,
                iconId = b.icon,
                tooltipText = b.tooltip,
                danger = b.danger
            ) { WebUi.dispatch(b.action) }
            iconButtons.add(btn)
            addRenderableWidget(btn)
            ux += 52
        }
    }

    override fun renderBackground(g: GuiGraphics, mouseX: Int, mouseY: Int, partialTick: Float) {
        DormHorrorBackground.render(g, font, width, height, mouseX, mouseY, "MAIN")

        val leftX = (width * 0.06f).toInt().coerceAtLeast(28)
        val baseY = ((height - 260) / 2).coerceAtLeast(62)

        val pose = g.pose()
        pose.pushMatrix()
        pose.scale(2.4f, 2.4f)
        g.drawString(font, page.title.ifEmpty { "MANIAC" }, (leftX / 2.4f).toInt(), (baseY / 2.4f).toInt(), FlatTheme.TEXT, false)
        pose.popMatrix()

        g.fill(leftX, baseY + 26, leftX + 46, baseY + 28, FlatTheme.ACCENT)
        g.drawString(font, page.accent.ifEmpty { "ОБЩЕЖИТИЕ" }, leftX, baseY + 36, FlatTheme.ACCENT, false)
        g.drawString(font, page.subtitle, leftX, baseY + 52, FlatTheme.MUTED, false)
    }

    override fun render(g: GuiGraphics, mouseX: Int, mouseY: Int, partialTick: Float) {
        super.render(g, mouseX, mouseY, partialTick)
        for (btn in iconButtons) {
            if (btn.isHoveredOrFocused) {
                FlatTheme.drawTooltip(g, btn.tooltipText, mouseX, mouseY, width, height)
                break
            }
        }
    }
}

/* ============================================================
   2. МЕНЮ ПАУЗЫ В ИГРЕ (ESC В МИРЕ)
   ============================================================ */
class WebUiPauseScreen : Screen(Component.literal("Maniac Pause")) {

    override fun init() {
        val leftX = (width * 0.06f).toInt().coerceAtLeast(28)
        val menuW = 280
        val startY = ((height - 230) / 2).coerceAtLeast(64)

        addRenderableWidget(FlatActionButton(leftX, startY + 62, menuW, 42, "ПРОДОЛЖИТЬ", "play", active = true) {
            minecraft?.setScreen(null)
        })
        addRenderableWidget(FlatActionButton(leftX, startY + 112, menuW, 42, "АДДОНЫ", "addons", "${AddonRegistry.refresh().size}") {
            minecraft?.setScreen(WebUiAddonsScreen(this))
        })
        addRenderableWidget(FlatActionButton(leftX, startY + 162, menuW, 42, "НАСТРОЙКИ", "settings") {
            minecraft?.setScreen(WebUiSettingsScreen(this))
        })
        addRenderableWidget(FlatActionButton(leftX, startY + 212, menuW, 42, "ВЫЙТИ В МЕНЮ", "exit", danger = true) {
            McOptionsBridge.disconnectToMenu()
        })
    }

    override fun renderBackground(g: GuiGraphics, mouseX: Int, mouseY: Int, partialTick: Float) {
        DormHorrorBackground.render(g, font, width, height, mouseX, mouseY, "PAUSE")

        val leftX = (width * 0.06f).toInt().coerceAtLeast(28)
        val startY = ((height - 230) / 2).coerceAtLeast(64)

        val pose = g.pose()
        pose.pushMatrix()
        pose.scale(2.0f, 2.0f)
        g.drawString(font, "ПАУЗА", (leftX / 2.0f).toInt(), (startY / 2.0f).toInt(), FlatTheme.TEXT, false)
        pose.popMatrix()

        g.fill(leftX, startY + 24, leftX + 42, startY + 26, FlatTheme.ACCENT)
        g.drawString(font, "ТЕКУЩАЯ СЕССИЯ", leftX, startY + 34, FlatTheme.MUTED, false)
    }
}

/* ============================================================
   3. МЕНЮ АДДОНОВ (СПИСОК ЗАГРУЖЕННЫХ МОДУЛЕЙ)
   ============================================================ */
class WebUiAddonsScreen(private val parent: Screen?) : Screen(Component.literal("Maniac Addons")) {

    private var addons: List<LoadedAddonInfo> = emptyList()
    private var scrollOffset = 0
    private var maxScroll = 0

    private fun boxW() = (width - 80).coerceIn(440, 720)
    private fun boxH() = (height - 96).coerceIn(250, 440)
    private fun boxX() = (width - boxW()) / 2
    private fun boxY() = (height - boxH()) / 2 + 12

    override fun init() {
        addons = AddonRegistry.refresh()
        val bx = boxX()
        val by = boxY()
        val bw = boxW()
        val bh = boxH()

        val listH = bh - 118
        maxScroll = (addons.size * 72 - listH).coerceAtLeast(0)
        scrollOffset = scrollOffset.coerceIn(0, maxScroll)

        addRenderableWidget(FlatActionButton(bx + 20, by + bh - 48, 140, 34, "НАЗАД", "back") {
            onClose()
        })
        addRenderableWidget(FlatActionButton(bx + bw - 170, by + bh - 48, 150, 34, "ОБНОВИТЬ", "addons") {
            addons = AddonRegistry.refresh()
            clearWidgets()
            init()
        })
    }

    override fun mouseScrolled(mouseX: Double, mouseY: Double, scrollX: Double, scrollY: Double): Boolean {
        scrollOffset = (scrollOffset - (scrollY * 28).toInt()).coerceIn(0, maxScroll)
        return true
    }

    override fun renderBackground(g: GuiGraphics, mouseX: Int, mouseY: Int, partialTick: Float) {
        DormHorrorBackground.render(g, font, width, height, mouseX, mouseY, "ADDONS")

        val bx = boxX()
        val by = boxY()
        val bw = boxW()
        val bh = boxH()

        FlatTheme.drawCard(g, bx, by, bw, bh, FlatTheme.SURFACE, FlatTheme.BORDER)
        g.drawString(font, "АДДОНЫ МАНЬЯКА (${addons.size})", bx + 20, by + 18, FlatTheme.TEXT, false)
        g.drawString(font, "MANIACCORE // ЗАГРУЖЕННЫЕ МОДУЛИ", bx + 20, by + 32, FlatTheme.MUTED, false)
        g.fill(bx + 20, by + 48, bx + bw - 20, by + 49, FlatTheme.BORDER)

        val listX = bx + 20
        val listY = by + 58
        val listW = bw - 48
        val listH = bh - 116

        g.enableScissor(listX, listY, listX + listW, listY + listH)
        if (addons.isEmpty()) {
            g.drawString(font, "Нет загруженных аддонов.", listX + 8, listY + 18, FlatTheme.MUTED, false)
        } else {
            var cy = listY - scrollOffset
            for (a in addons) {
                if (cy + 64 >= listY && cy <= listY + listH) {
                    FlatTheme.drawCard(g, listX, cy, listW, 64, FlatTheme.CARD, FlatTheme.BORDER)
                    g.fill(listX, cy, listX + 2, cy + 64, FlatTheme.ACCENT)
                    PixelIcons.draw(g, "addons", listX + 14, cy + 14, 2, FlatTheme.ACCENT)

                    g.drawString(font, "${a.name}  v${a.version}", listX + 48, cy + 12, FlatTheme.TEXT, false)
                    val env = a.environment.uppercase()
                    val ew = font.width(env) + 12
                    g.fill(listX + listW - ew - 10, cy + 10, listX + listW - 10, cy + 24, 0xFF1D1117.toInt())
                    g.drawString(font, env, listX + listW - ew - 4, cy + 13, FlatTheme.ACCENT, false)

                    g.drawString(font, "${a.id}  •  ${a.authors}", listX + 48, cy + 28, 0xFF9EA4B8.toInt(), false)
                    val desc = if (a.description.length > 74) a.description.take(71) + "..." else a.description
                    g.drawString(font, desc, listX + 48, cy + 43, FlatTheme.MUTED, false)
                }
                cy += 72
            }
        }
        g.disableScissor()

        if (maxScroll > 0) {
            val sbX = bx + bw - 20
            g.fill(sbX, listY, sbX + 3, listY + listH, 0xFF161822.toInt())
            val thumbH = (listH * listH / (listH + maxScroll)).coerceIn(22, listH)
            val thumbY = listY + ((listH - thumbH) * scrollOffset / maxScroll)
            g.fill(sbX, thumbY, sbX + 3, thumbY + thumbH, FlatTheme.ACCENT)
        }
    }

    override fun onClose() {
        minecraft?.setScreen(parent ?: WebUiMainScreen())
    }
}

/* ============================================================
   4. ПЕРЕДЕЛАННОЕ МЕНЮ НАСТРОЕК (ВСЕ РАЗДЕЛЫ)
   ============================================================ */
class WebUiSettingsScreen(private val parent: Screen?) : Screen(Component.literal("Maniac Settings")) {

    private var activeTab = 0
    private var scrollOffset = 0
    private var maxScroll = 0

    private val scrollRows = mutableListOf<Pair<AbstractWidget, Int>>()
    private val tabs = listOf(
        "ОСНОВНОЕ" to "cam",
        "ГРАФИКА" to "cam",
        "ЗВУК" to "play",
        "УПРАВЛЕНИЕ" to "sliders",
        "ВНЕШНИЙ ВИД" to "solo",
        "ЧАТ И ОНЛАЙН" to "web",
        "СИСТЕМА" to "settings"
    )

    private fun boxW() = (width - 64).coerceIn(520, 780)
    private fun boxH() = (height - 84).coerceIn(280, 460)
    private fun boxX() = (width - boxW()) / 2
    private fun boxY() = (height - boxH()) / 2 + 12

    private fun listX() = boxX() + 204
    private fun listY() = boxY() + 58
    private fun listW() = boxW() - 230
    private fun listH() = boxH() - 116

    override fun init() {
        scrollRows.clear()
        val bx = boxX()
        val by = boxY()
        val bh = boxH()

        var ty = by + 58
        for (i in tabs.indices) {
            val (title, icon) = tabs[i]
            addRenderableWidget(
                FlatActionButton(bx + 16, ty, 174, 32, title, icon, active = (activeTab == i)) {
                    activeTab = i
                    scrollOffset = 0
                    rebuild()
                }
            )
            ty += 37
        }

        val rx = listX()
        val rw = listW()
        var ry = listY()

        fun addRow(w: AbstractWidget, h: Int = 34) {
            scrollRows.add(w to ry)
            addRenderableWidget(w)
            ry += h + 8
        }

        val mc = Minecraft.getInstance()
        val opts = mc.options

        when (activeTab) {
            0 -> {
                val fovOpt = opts.fov()
                addRow(FlatSlider(rx, ry, rw, 34, "ПОЛЕ ЗРЕНИЯ (FOV)", (fovOpt.get() - 30) / 80.0, { v ->
                    "${(30 + (v * 80).toInt()).coerceIn(30, 110)}"
                }) { v ->
                    fovOpt.set((30 + (v * 80).toInt()).coerceIn(30, 110))
                    opts.save()
                })

                addRow(FlatSlider(rx, ry, rw, 34, "ЯРКОСТЬ", opts.gamma().get(), { v -> "${(v * 100).toInt()}%" }) { v ->
                    opts.gamma().set(v.coerceIn(0.0, 1.0))
                    opts.save()
                })

                val gs = opts.guiScale().get()
                addRow(FlatActionButton(rx, ry, rw, 34, "МАСШТАБ ИНТЕРФЕЙСА", badgeText = if (gs == 0) "АВТО" else "${gs}X") {
                    WebUi.dispatch("opt:gui:+")
                    rebuild()
                })

                addRow(FlatActionButton(rx, ry, rw, 34, "ЯЗЫК ИГРЫ...", badgeText = mc.languageManager.selected.uppercase()) {
                    McOptionsBridge.openReflectScreen(
                        listOf("net.minecraft.client.gui.screens.options.LanguageSelectScreen"),
                        this
                    )
                })

                addRow(FlatActionButton(rx, ry, rw, 34, "ОТКРЫТЬ WEB UI В БРАУЗЕРЕ", badgeText = "127.0.0.1:${WebUi.PORT}") {
                    WebUi.dispatch("web:open")
                })
            }

            1 -> {
                addBoolRow("ПОЛНЫЙ ЭКРАН", opts.fullscreen(), rx, rw, ::addRow) {
                    val target = opts.fullscreen().get()
                    if (mc.window.isFullscreen != target) mc.window.toggleFullScreen()
                }
                addBoolRow("ВЕРТИКАЛЬНАЯ СИНХРОНИЗАЦИЯ (VSYNC)", opts.enableVsync(), rx, rw, ::addRow)
                addReflectEnumRow("КАЧЕСТВО ГРАФИКИ", listOf("graphicsMode"), rx, rw, ::addRow)
                addIntSliderRow("ДАЛЬНОСТЬ ПРОРИСОВКИ", opts.renderDistance(), 2, 32, " ЧАНКОВ", rx, rw, ::addRow)
                addReflectIntRow("ДИСТАНЦИЯ СИМУЛЯЦИИ", listOf("simulationDistance"), 5, 32, " ЧАНКОВ", rx, rw, ::addRow)
                addIntSliderRow("ЧАСТОТА КАДРОВ", opts.framerateLimit(), 30, 260, " FPS", rx, rw, ::addRow) { v ->
                    if (v >= 260) "БЕЗ ЛИМИТА" else "$v FPS"
                }
                addReflectEnumRow("ОБЛАКА", listOf("cloudStatus"), rx, rw, ::addRow)
                addReflectEnumRow("ЧАСТИЦЫ", listOf("particles"), rx, rw, ::addRow)
                addReflectBoolRow("МЯГКОЕ ОСВЕЩЕНИЕ", listOf("ambientOcclusion"), rx, rw, ::addRow)
                addReflectBoolRow("ТЕНИ СУЩНОСТЕЙ", listOf("entityShadows"), rx, rw, ::addRow)
                addBoolRow("ПОКАЧИВАНИЕ КАМЕРЫ", opts.bobView(), rx, rw, ::addRow)
                addReflectIntRow("УРОВНИ MIPMAP", listOf("mipmapLevels"), 0, 4, "X", rx, rw, ::addRow)
                addReflectIntRow("СГЛАЖИВАНИЕ БИОМОВ", listOf("biomeBlendRadius"), 0, 7, "", rx, rw, ::addRow)
                addReflectDoubleRow("ЭФФЕКТЫ FOV", listOf("fovEffectScale"), rx, rw, ::addRow)
            }

            2 -> {
                val soundTabs = listOf(
                    SoundSource.MASTER to "ОБЩАЯ ГРОМКОСТЬ",
                    SoundSource.MUSIC to "МУЗЫКА",
                    SoundSource.RECORDS to "ПЛАСТИНКИ И БЛОКИ",
                    SoundSource.WEATHER to "ПОГОДА",
                    SoundSource.BLOCKS to "БЛОКИ",
                    SoundSource.HOSTILE to "ВРАГИ / МАНЬЯК",
                    SoundSource.NEUTRAL to "СУЩЕСТВА",
                    SoundSource.PLAYERS to "ИГРОКИ",
                    SoundSource.AMBIENT to "ОКРУЖЕНИЕ",
                    SoundSource.VOICE to "ГОЛОС И ПРОЧЕЕ"
                )
                for ((src, label) in soundTabs) {
                    val opt = opts.getSoundSourceOptionInstance(src)
                    addRow(FlatSlider(rx, ry, rw, 34, label, opt.get(), { v -> "${(v * 100).toInt()}%" }) { v ->
                        opt.set(v.coerceIn(0.0, 1.0))
                        opts.save()
                    })
                }
                addReflectBoolRow("СУБТИТРЫ", listOf("showSubtitles"), rx, rw, ::addRow)
                addReflectBoolRow("НАПРАВЛЕННЫЙ ЗВУК", listOf("directionalAudio"), rx, rw, ::addRow)
            }

            3 -> {
                addRow(FlatSlider(rx, ry, rw, 34, "ЧУВСТВИТЕЛЬНОСТЬ МЫШИ", opts.sensitivity().get(), { v ->
                    "${(v * 200).toInt()}%"
                }) { v ->
                    opts.sensitivity().set(v.coerceIn(0.0, 1.0))
                    opts.save()
                })
                addReflectBoolRow("ИНВЕРСИЯ МЫШИ", listOf("invertYMouse"), rx, rw, ::addRow)
                addReflectBoolRow("СЫРОЙ ВВОД МЫШИ", listOf("rawMouseInput"), rx, rw, ::addRow)
                addReflectBoolRow("ПРИСЕДАНИЕ (ПЕРЕКЛЮЧЕНИЕ)", listOf("toggleCrouch"), rx, rw, ::addRow)
                addReflectBoolRow("БЕГ (ПЕРЕКЛЮЧЕНИЕ)", listOf("toggleSprint"), rx, rw, ::addRow)
                addReflectBoolRow("АВТОПРЫЖОК", listOf("autoJump"), rx, rw, ::addRow)
                addRow(FlatActionButton(rx, ry, rw, 36, "НАЗНАЧЕНИЕ КЛАВИШ...", "sliders", badgeText = "ОТКРЫТЬ") {
                    minecraft?.setScreen(WebUiKeyBindsScreen(this))
                }, 36)
            }

            4 -> {
                addReflectEnumRow("ОСНОВНАЯ РУКА", listOf("mainHand"), rx, rw, ::addRow)
                val parts = listOf(
                    PlayerModelPart.CAPE to "ПЛАЩ",
                    PlayerModelPart.JACKET to "КУРТКА",
                    PlayerModelPart.LEFT_SLEEVE to "ЛЕВЫЙ РУКАВ",
                    PlayerModelPart.RIGHT_SLEEVE to "ПРАВЫЙ РУКАВ",
                    PlayerModelPart.LEFT_PANTS_LEG to "ЛЕВАЯ ШТАНИНА",
                    PlayerModelPart.RIGHT_PANTS_LEG to "ПРАВАЯ ШТАНИНА",
                    PlayerModelPart.HAT to "ГОЛОВНОЙ УБОР"
                )
                for ((part, label) in parts) {
                    val on = McOptionsBridge.isModelPartEnabled(part)
                    addRow(FlatActionButton(rx, ry, rw, 34, label, active = on, badgeText = if (on) "ВКЛ" else "ВЫКЛ") {
                        McOptionsBridge.toggleModelPart(part)
                        rebuild()
                    })
                }
            }

            5 -> {
                addReflectEnumRow("ВИДИМОСТЬ ЧАТА", listOf("chatVisibility"), rx, rw, ::addRow)
                addReflectDoubleRow("НЕПРОЗРАЧНОСТЬ ЧАТА", listOf("chatOpacity"), rx, rw, ::addRow)
                addReflectDoubleRow("МАСШТАБ ЧАТА", listOf("chatScale"), rx, rw, ::addRow)
                addReflectDoubleRow("ШИРИНА ЧАТА", listOf("chatWidth"), rx, rw, ::addRow)
                addReflectDoubleRow("ПРОЗРАЧНОСТЬ ФОНА ТЕКСТА", listOf("textBackgroundOpacity"), rx, rw, ::addRow)
                addReflectBoolRow("ССЫЛКИ В ЧАТЕ", listOf("chatLinks"), rx, rw, ::addRow)
                addReflectBoolRow("ПОКАЗЫВАТЬ МЕНЯ В СПИСКЕ СЕРВЕРА", listOf("allowServerListing"), rx, rw, ::addRow)
                addReflectBoolRow("УВЕДОМЛЕНИЯ REALMS", listOf("realmsNotifications"), rx, rw, ::addRow)
            }

            6 -> {
                addReflectEnumRow("ДИКТОР", listOf("narrator"), rx, rw, ::addRow)
                addReflectBoolRow("ВЫСОКИЙ КОНТРАСТ", listOf("highContrast"), rx, rw, ::addRow)
                addReflectDoubleRow("ЭФФЕКТ ТЕМНОТЫ", listOf("darknessEffectScale"), rx, rw, ::addRow)
                addReflectDoubleRow("ИНТЕНСИВНОСТЬ ЭФФЕКТОВ ЭКРАНА", listOf("screenEffectScale"), rx, rw, ::addRow)
                addRow(FlatActionButton(rx, ry, rw, 34, "НАБОРЫ РЕСУРСОВ...", badgeText = "ОТКРЫТЬ") {
                    McOptionsBridge.openReflectScreen(
                        listOf("net.minecraft.client.gui.screens.packs.PackSelectionScreen"),
                        this
                    )
                })
                addRow(FlatActionButton(rx, ry, rw, 34, "ОДИНОЧНАЯ ИГРА (ТЕСТ)", "solo") {
                    WebUi.dispatch("vanilla:solo")
                })
                addRow(FlatActionButton(rx, ry, rw, 34, "ТИТРЫ И АТРИБУЦИИ...", badgeText = "INFO") {
                    McOptionsBridge.openReflectScreen(
                        listOf("net.minecraft.client.gui.screens.CreditsAndAttributionScreen"),
                        this
                    )
                })
            }
        }

        val totalH = (ry - listY()).coerceAtLeast(0)
        maxScroll = (totalH - listH()).coerceAtLeast(0)
        scrollOffset = scrollOffset.coerceIn(0, maxScroll)
        applyScrollPositions()

        addRenderableWidget(FlatActionButton(bx + 16, by + bh - 46, 174, 32, "НАЗАД", "back") {
            onClose()
        })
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
        scrollOffset = (scrollOffset - (scrollY * 28).toInt()).coerceIn(0, maxScroll)
        applyScrollPositions()
        return true
    }

    override fun renderBackground(g: GuiGraphics, mouseX: Int, mouseY: Int, partialTick: Float) {
        DormHorrorBackground.render(g, font, width, height, mouseX, mouseY, "SETTINGS")

        val bx = boxX()
        val by = boxY()
        val bw = boxW()
        val bh = boxH()

        FlatTheme.drawCard(g, bx, by, bw, bh, FlatTheme.SURFACE, FlatTheme.BORDER)
        g.drawString(font, "НАСТРОЙКИ", bx + 18, by + 18, FlatTheme.TEXT, false)
        g.drawString(font, tabs[activeTab].first, bx + 100, by + 18, FlatTheme.ACCENT, false)
        g.drawString(font, "АВТОСОХРАНЕНИЕ", bx + bw - 120, by + 18, FlatTheme.MUTED, false)

        g.fill(bx + 16, by + 44, bx + bw - 16, by + 45, FlatTheme.BORDER)
        g.fill(bx + 196, by + 45, bx + 197, by + bh - 16, FlatTheme.BORDER)
        g.fill(bx + 16, by + bh - 54, bx + bw - 16, by + bh - 53, FlatTheme.BORDER)
    }

    override fun render(g: GuiGraphics, mouseX: Int, mouseY: Int, partialTick: Float) {
        renderBackground(g, mouseX, mouseY, partialTick)

        val lx = listX()
        val ly = listY()
        val lw = listW()
        val lh = listH()

        for (child in renderables) {
            if (scrollRows.none { it.first === child }) {
                child.render(g, mouseX, mouseY, partialTick)
            }
        }

        g.enableScissor(lx - 2, ly, lx + lw + 2, ly + lh)
        for ((widget, _) in scrollRows) {
            if (widget.visible) {
                widget.render(g, mouseX, mouseY, partialTick)
            }
        }
        g.disableScissor()

        if (maxScroll > 0) {
            val sbX = boxX() + boxW() - 16
            g.fill(sbX, ly, sbX + 3, ly + lh, 0xFF171923.toInt())
            val thumbH = (lh * lh / (lh + maxScroll)).coerceIn(24, lh)
            val thumbY = ly + ((lh - thumbH) * scrollOffset / maxScroll)
            g.fill(sbX, thumbY, sbX + 3, thumbY + thumbH, FlatTheme.ACCENT)
        }
    }

    private fun addBoolRow(
        label: String,
        opt: OptionInstance<Boolean>,
        x: Int,
        w: Int,
        add: (AbstractWidget, Int) -> Unit,
        extra: () -> Unit = {}
    ) {
        val on = opt.get()
        add(FlatActionButton(x, 0, w, 34, label, active = on, badgeText = if (on) "ВКЛ" else "ВЫКЛ") {
            opt.set(!opt.get())
            Minecraft.getInstance().options.save()
            extra()
            rebuild()
        }, 34)
    }

    private fun addIntSliderRow(
        label: String,
        opt: OptionInstance<Int>,
        min: Int,
        max: Int,
        suffix: String,
        x: Int,
        w: Int,
        add: (AbstractWidget, Int) -> Unit,
        customFmt: ((Int) -> String)? = null
    ) {
        val span = (max - min).coerceAtLeast(1)
        val norm = (opt.get() - min).toDouble() / span
        add(FlatSlider(x, 0, w, 34, label, norm, { v ->
            val num = (min + (v * span).toInt()).coerceIn(min, max)
            customFmt?.invoke(num) ?: "$num$suffix"
        }) { v ->
            opt.set((min + (v * span).toInt()).coerceIn(min, max))
            Minecraft.getInstance().options.save()
        }, 34)
    }

    private fun addReflectBoolRow(label: String, names: List<String>, x: Int, w: Int, add: (AbstractWidget, Int) -> Unit) {
        val opt = McOptionsBridge.findOption(*names.toTypedArray()) ?: return
        val on = opt.get() as? Boolean ?: return
        add(FlatActionButton(x, 0, w, 34, label, active = on, badgeText = if (on) "ВКЛ" else "ВЫКЛ") {
            val cur = opt.get() as? Boolean ?: false
            opt.set(!cur)
            Minecraft.getInstance().options.save()
            rebuild()
        }, 34)
    }

    private fun addReflectIntRow(label: String, names: List<String>, min: Int, max: Int, suffix: String, x: Int, w: Int, add: (AbstractWidget, Int) -> Unit) {
        val opt = McOptionsBridge.findOption(*names.toTypedArray()) ?: return
        val cur = opt.get() as? Int ?: return
        val span = (max - min).coerceAtLeast(1)
        val norm = (cur - min).toDouble() / span
        add(FlatSlider(x, 0, w, 34, label, norm, { v ->
            "${(min + (v * span).toInt()).coerceIn(min, max)}$suffix"
        }) { v ->
            opt.set((min + (v * span).toInt()).coerceIn(min, max))
            Minecraft.getInstance().options.save()
        }, 34)
    }

    private fun addReflectDoubleRow(label: String, names: List<String>, x: Int, w: Int, add: (AbstractWidget, Int) -> Unit) {
        val opt = McOptionsBridge.findOption(*names.toTypedArray()) ?: return
        val cur = opt.get() as? Double ?: return
        add(FlatSlider(x, 0, w, 34, label, cur, { v -> "${(v * 100).toInt()}%" }) { v ->
            opt.set(v.coerceIn(0.0, 1.0))
            Minecraft.getInstance().options.save()
        }, 34)
    }

    private fun addReflectEnumRow(label: String, names: List<String>, x: Int, w: Int, add: (AbstractWidget, Int) -> Unit) {
        val opt = McOptionsBridge.findOption(*names.toTypedArray()) ?: return
        val cur = opt.get() ?: return
        val constants = cur.javaClass.enumConstants ?: return
        if (constants.isEmpty()) return
        val pretty = cur.toString().uppercase()
        add(FlatActionButton(x, 0, w, 34, label, badgeText = pretty) {
            val nowVal = opt.get() ?: cur
            val idx = constants.indexOfFirst { it == nowVal }.coerceAtLeast(0)
            val next = constants[(idx + 1) % constants.size]
            opt.set(next)
            Minecraft.getInstance().options.save()
            rebuild()
        }, 34)
    }

    override fun onClose() {
        minecraft?.setScreen(parent ?: WebUiMainScreen())
    }
}