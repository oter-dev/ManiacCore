package dev.oter.maniaccore.client.ui

import dev.oter.maniaccore.Maniaccore
import dev.oter.maniaccore.api.ManiacApi
import dev.oter.maniaccore.api.game.DormRole
import dev.oter.maniaccore.api.ui.HollowTheme
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.GuiGraphics
import net.minecraft.client.gui.components.Button
import net.minecraft.client.gui.screens.Screen
import net.minecraft.client.gui.screens.options.OptionsScreen
import net.minecraft.client.renderer.RenderPipelines
import net.minecraft.network.chat.Component
import net.minecraft.resources.ResourceLocation

class ManiacPauseScreen : Screen(Component.translatable("menu.game")) {
    companion object {
        private val PANEL_BG = ResourceLocation.fromNamespaceAndPath(Maniaccore.MOD_ID, "textures/gui/menu/pause_panel_bg.png")
        private val EMBLEM = ResourceLocation.fromNamespaceAndPath(Maniaccore.MOD_ID, "textures/gui/menu/pause_emblem.png")
        private val PAUSE_ART = ResourceLocation.fromNamespaceAndPath(Maniaccore.MOD_ID, "textures/gui/menu/pause_art.png")
        private val BTN_NORM = ResourceLocation.fromNamespaceAndPath(Maniaccore.MOD_ID, "textures/gui/buttons/btn_pause_normal.png")
        private val BTN_HOV = ResourceLocation.fromNamespaceAndPath(Maniaccore.MOD_ID, "textures/gui/buttons/btn_pause_hover.png")
    }

    override fun init() {
        clearWidgets()
        val panelX = (width / 2 - 210).coerceAtLeast(24)
        val panelY = (height - 270) / 2
        val btnX = panelX + 24
        val btnW = 200
        val btnH = 26

        var by = panelY + 94
        addRenderableWidget(PauseTextureButton(btnX, by, btnW, btnH, "ПРОДОЛЖИТЬ ИГРУ", false) {
            onClose()
        })
        by += 34

        addRenderableWidget(PauseTextureButton(btnX, by, btnW, btnH, "ЦЕНТР УПРАВЛЕНИЯ [M]", false) {
            Minecraft.getInstance().setScreen(HubScreen("home"))
        })
        by += 34

        addRenderableWidget(PauseTextureButton(btnX, by, btnW, btnH, "НАСТРОЙКИ", false) {
            val mc = Minecraft.getInstance()
            mc.setScreen(OptionsScreen(this, mc.options))
        })
        by += 44

        addRenderableWidget(PauseTextureButton(btnX, by, btnW, btnH, "ВЫЙТИ В ГЛАВНОЕ МЕНЮ", true) {
            val mc = Minecraft.getInstance()
            mc.connection?.connection?.disconnect(Component.literal("Выход в главное меню"))
        })
    }

    override fun renderBackground(guiGraphics: GuiGraphics, mouseX: Int, mouseY: Int, partialTick: Float) {
        guiGraphics.fill(0, 0, width, height, 0xB8040508.toInt())
    }

    override fun render(guiGraphics: GuiGraphics, mouseX: Int, mouseY: Int, partialTick: Float) {
        renderBackground(guiGraphics, mouseX, mouseY, partialTick)
        val mc = Minecraft.getInstance()
        val font = mc.font

        val panelW = 248
        val panelH = 270
        val panelX = (width / 2 - 210).coerceAtLeast(24)
        val panelY = (height - panelH) / 2

        // Левая панель-досье
        guiGraphics.fill(panelX, panelY, panelX + panelW, panelY + panelH, 0xEE0B0C11.toInt())
        guiGraphics.fill(panelX, panelY, panelX + panelW, panelY + 2, HollowTheme.ACCENT_CRIMSON)
        guiGraphics.blit(RenderPipelines.GUI_TEXTURED, PANEL_BG, panelX, panelY, 0f, 0f, panelW, panelH, panelW, panelH)

        // Заголовок паузы
        guiGraphics.drawString(font, "ПАУЗА // ПОСТ ОХРАНЫ", panelX + 24, panelY + 18, HollowTheme.TEXT_PRIMARY, true)
        guiGraphics.blit(RenderPipelines.GUI_TEXTURED, EMBLEM, panelX + 24, panelY + 28, 0f, 0f, 200, 48, 200, 48)

        // Статус роли вверху
        val myUuid = mc.player?.uuid
        val match = ManiacApi.game().matchState.value
        val role = myUuid?.let { match.players[it]?.role } ?: DormRole.LOBBY
        guiGraphics.drawString(font, "Роль: ${role.displayName}", panelX + 24, panelY + 76, role.accentHex, false)

        // Правый декоративный блок с крупным артом-пасхалкой (если экран достаточно широкий)
        if (width > 560) {
            val artX = panelX + panelW + 24
            val artSize = 180
            val artY = (height - artSize) / 2 - 12
            guiGraphics.blit(RenderPipelines.GUI_TEXTURED, PAUSE_ART, artX, artY, 0f, 0f, artSize, artSize, artSize, artSize)
            guiGraphics.drawString(font, "ОБЩЕЖИТИЕ №4 • ПОСЛЕ 23:00 НЕ ШУМЕТЬ", artX, artY + artSize + 8, HollowTheme.TEXT_MUTED, true)
            guiGraphics.drawString(font, "Бликс-баланс: ${ManiacApi.economy().localBalance.value} Бл.", artX, artY + artSize + 20, HollowTheme.ACCENT_GOLD, true)
        }

        for (r in renderables) {
            r.render(guiGraphics, mouseX, mouseY, partialTick)
        }
    }

    override fun isPauseScreen(): Boolean = true

    private class PauseTextureButton(
        x: Int,
        y: Int,
        w: Int,
        h: Int,
        private val label: String,
        private val danger: Boolean,
        onClick: () -> Unit
    ) : Button(x, y, w, h, Component.literal(label), { onClick() }, DEFAULT_NARRATION) {

        override fun renderWidget(guiGraphics: GuiGraphics, mouseX: Int, mouseY: Int, partialTick: Float) {
            val hovered = isHoveredOrFocused
            val bg = when {
                danger && hovered -> 0xDD4C111E.toInt()
                hovered -> 0xDD1A1D28.toInt()
                else -> 0xCC101117.toInt()
            }
            val border = when {
                danger -> HollowTheme.ACCENT_CRIMSON
                hovered -> HollowTheme.ACCENT_CYAN
                else -> HollowTheme.BORDER
            }
            guiGraphics.fill(x, y, x + width, y + height, bg)
            guiGraphics.fill(x, y, x + width, y + 1, border)
            guiGraphics.fill(x, y + height - 1, x + width, y + height, border)
            guiGraphics.fill(x, y, x + 2, y + height, border)
            guiGraphics.blit(RenderPipelines.GUI_TEXTURED, if (hovered) BTN_HOV else BTN_NORM, x, y, 0f, 0f, width, height, width, height)

            val fg = if (danger) 0xFFFFE4E6.toInt() else if (hovered) HollowTheme.ACCENT_CYAN else HollowTheme.TEXT_PRIMARY
            guiGraphics.drawCenteredString(Minecraft.getInstance().font, label, x + width / 2, y + (height - 8) / 2, fg)
        }
    }
}