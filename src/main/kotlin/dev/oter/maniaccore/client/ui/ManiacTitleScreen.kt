package dev.oter.maniaccore.client.ui

import dev.oter.maniaccore.Maniaccore
import dev.oter.maniaccore.api.ManiacApi
import dev.oter.maniaccore.api.ui.HollowTheme
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.GuiGraphics
import net.minecraft.client.gui.components.Button
import net.minecraft.client.gui.screens.Screen
import net.minecraft.client.gui.screens.multiplayer.JoinMultiplayerScreen
import net.minecraft.client.gui.screens.options.OptionsScreen
import net.minecraft.client.gui.screens.worldselection.SelectWorldScreen
import net.minecraft.client.renderer.RenderPipelines
import net.minecraft.network.chat.Component
import net.minecraft.resources.ResourceLocation

class ManiacTitleScreen : Screen(Component.translatable("narrator.screen.title")) {
    companion object {
        private val BG_DORM = ResourceLocation.fromNamespaceAndPath(Maniaccore.MOD_ID, "textures/gui/menu/bg_dorm_night.png")
        private val LOGO = ResourceLocation.fromNamespaceAndPath(Maniaccore.MOD_ID, "textures/gui/menu/logo_emblem.png")
        private val VIGNETTE = ResourceLocation.fromNamespaceAndPath(Maniaccore.MOD_ID, "textures/gui/menu/vignette_scanlines.png")

        private val BTN_PLAY_NORM = ResourceLocation.fromNamespaceAndPath(Maniaccore.MOD_ID, "textures/gui/menu/btn_play_normal.png")
        private val BTN_PLAY_HOV = ResourceLocation.fromNamespaceAndPath(Maniaccore.MOD_ID, "textures/gui/menu/btn_play_hover.png")

        private val BTN_STD_NORM = ResourceLocation.fromNamespaceAndPath(Maniaccore.MOD_ID, "textures/gui/buttons/btn_normal.png")
        private val BTN_STD_HOV = ResourceLocation.fromNamespaceAndPath(Maniaccore.MOD_ID, "textures/gui/buttons/btn_hover.png")

        private val BTN_ICON_NORM = ResourceLocation.fromNamespaceAndPath(Maniaccore.MOD_ID, "textures/gui/menu/btn_icon_normal.png")
        private val BTN_ICON_HOV = ResourceLocation.fromNamespaceAndPath(Maniaccore.MOD_ID, "textures/gui/menu/btn_icon_hover.png")

        private val ICON_SETTINGS = ResourceLocation.fromNamespaceAndPath(Maniaccore.MOD_ID, "textures/gui/menu/icon_settings.png")
        private val ICON_EXIT = ResourceLocation.fromNamespaceAndPath(Maniaccore.MOD_ID, "textures/gui/menu/icon_exit.png")
    }

    private val sidebarW = 296

    override fun init() {
        clearWidgets()

        val leftX = 28
        val btnW = 240
        val playH = 44
        val playY = (height / 2 - 12).coerceAtLeast(165)

        // 1. Главная кнопка «ИГРАТЬ» (Мультиплеер / Серверы)
        addRenderableWidget(
            MenuImageButton(leftX, playY, btnW, playH, BTN_PLAY_NORM, BTN_PLAY_HOV) {
                Minecraft.getInstance().setScreen(JoinMultiplayerScreen(this))
            }
        )

        // 2. Кнопка «ОДИНОЧНАЯ ИГРА (ТЕСТ)»
        val soloY = playY + playH + 10
        addRenderableWidget(
            MenuLabeledTextureButton(leftX, soloY, btnW, 28, "ОДИНОЧНАЯ ИГРА (ТЕСТ)", BTN_STD_NORM, BTN_STD_HOV) {
                Minecraft.getInstance().setScreen(SelectWorldScreen(this))
            }
        )

        // 3. Нижний ряд: квадратные кнопки Настройки и Выход
        val iconBtnSize = 44
        val rowY = soloY + 28 + 12

        addRenderableWidget(
            MenuIconButton(leftX, rowY, iconBtnSize, BTN_ICON_NORM, BTN_ICON_HOV, ICON_SETTINGS) {
                val mc = Minecraft.getInstance()
                mc.setScreen(OptionsScreen(this, mc.options))
            }
        )

        addRenderableWidget(
            MenuIconButton(leftX + btnW - iconBtnSize, rowY, iconBtnSize, BTN_ICON_NORM, BTN_ICON_HOV, ICON_EXIT) {
                Minecraft.getInstance().stop()
            }
        )
    }

    override fun renderBackground(guiGraphics: GuiGraphics, mouseX: Int, mouseY: Int, partialTick: Float) {
        guiGraphics.fill(0, 0, width, height, 0xFF060608.toInt())
        guiGraphics.blit(RenderPipelines.GUI_TEXTURED, BG_DORM, 0, 0, 0f, 0f, width, height, width, height)
        guiGraphics.blit(RenderPipelines.GUI_TEXTURED, VIGNETTE, 0, 0, 0f, 0f, width, height, width, height)
    }

    override fun render(guiGraphics: GuiGraphics, mouseX: Int, mouseY: Int, partialTick: Float) {
        renderBackground(guiGraphics, mouseX, mouseY, partialTick)
        val mc = Minecraft.getInstance()
        val font = mc.font

        // Левая полупрозрачная терминальная панель охраны (чтобы лого и кнопки чётко читались)
        guiGraphics.fill(0, 0, sidebarW, height, 0xC408090D.toInt())
        guiGraphics.fill(sidebarW, 0, sidebarW + 1, height, 0xFF282834.toInt())
        guiGraphics.fill(0, 0, sidebarW, 2, HollowTheme.ACCENT_CRIMSON)

        // Плашка камеры наблюдения + мигающий REC
        val blink = (System.currentTimeMillis() / 600L) % 2L == 0L
        guiGraphics.drawString(font, "CAM-04 // КОРПУС ОБЩЕЖИТИЯ", 28, 16, HollowTheme.TEXT_MUTED, false)
        val recColor = if (blink) HollowTheme.ACCENT_CRIMSON else 0xFF4C111E.toInt()
        guiGraphics.fill(sidebarW - 44, 17, sidebarW - 38, 23, recColor)
        guiGraphics.drawString(font, "REC", sidebarW - 34, 16, recColor, false)

        // Логотип слева сверху
        val logoW = 240
        val logoH = 120
        val logoY = ((height / 2 - 12) - logoH - 14).coerceAtLeast(34)
        guiGraphics.blit(RenderPipelines.GUI_TEXTURED, LOGO, 28, logoY, 0f, 0f, logoW, logoH, logoW, logoH)

        // Отрисовка кнопок
        for (renderable in renderables) {
            renderable.render(guiGraphics, mouseX, mouseY, partialTick)
        }

        // Индикатор модулей по центру между кнопками Настройки/Выход
        val rowCenterY = (height / 2 - 12).coerceAtLeast(165) + 44 + 10 + 28 + 26
        val addonsCount = runCatching { ManiacApi.addons().listAddons().size }.getOrDefault(0)
        val badgeText = "АДДОНОВ: $addonsCount"
        val btw = font.width(badgeText)
        guiGraphics.drawString(font, badgeText, 28 + (240 - btw) / 2, rowCenterY, HollowTheme.ACCENT_CYAN, false)

        // Подпись модулей внизу левой панели
        guiGraphics.drawString(font, "CORE • LOBBY • GAMEPLAY", 28, height - 20, HollowTheme.TEXT_MUTED, false)
    }

    override fun shouldCloseOnEsc(): Boolean = false
}

class MenuImageButton(
    x: Int,
    y: Int,
    width: Int,
    height: Int,
    private val normalTex: ResourceLocation,
    private val hoverTex: ResourceLocation,
    onClick: () -> Unit
) : Button(x, y, width, height, Component.empty(), { onClick() }, DEFAULT_NARRATION) {

    override fun renderWidget(guiGraphics: GuiGraphics, mouseX: Int, mouseY: Int, partialTick: Float) {
        val tex = if (isHoveredOrFocused) hoverTex else normalTex
        guiGraphics.blit(RenderPipelines.GUI_TEXTURED, tex, x, y, 0f, 0f, width, height, width, height)
    }
}

class MenuLabeledTextureButton(
    x: Int,
    y: Int,
    width: Int,
    height: Int,
    private val label: String,
    private val normalTex: ResourceLocation,
    private val hoverTex: ResourceLocation,
    onClick: () -> Unit
) : Button(x, y, width, height, Component.literal(label), { onClick() }, DEFAULT_NARRATION) {

    override fun renderWidget(guiGraphics: GuiGraphics, mouseX: Int, mouseY: Int, partialTick: Float) {
        val tex = if (isHoveredOrFocused) hoverTex else normalTex
        guiGraphics.blit(RenderPipelines.GUI_TEXTURED, tex, x, y, 0f, 0f, width, height, width, height)
        val font = Minecraft.getInstance().font
        val color = if (isHoveredOrFocused) HollowTheme.ACCENT_CYAN else HollowTheme.TEXT_PRIMARY
        guiGraphics.drawCenteredString(font, label, x + width / 2, y + (height - 8) / 2, color)
    }
}

class MenuIconButton(
    x: Int,
    y: Int,
    size: Int,
    private val normalTex: ResourceLocation,
    private val hoverTex: ResourceLocation,
    private val iconTex: ResourceLocation,
    onClick: () -> Unit
) : Button(x, y, size, size, Component.empty(), { onClick() }, DEFAULT_NARRATION) {

    override fun renderWidget(guiGraphics: GuiGraphics, mouseX: Int, mouseY: Int, partialTick: Float) {
        val bgTex = if (isHoveredOrFocused) hoverTex else normalTex
        guiGraphics.blit(RenderPipelines.GUI_TEXTURED, bgTex, x, y, 0f, 0f, width, height, width, height)

        val iconSize = 24
        val offset = (width - iconSize) / 2
        guiGraphics.blit(RenderPipelines.GUI_TEXTURED, iconTex, x + offset, y + offset, 0f, 0f, iconSize, iconSize, iconSize, iconSize)
    }
}