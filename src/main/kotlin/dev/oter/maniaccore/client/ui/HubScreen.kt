package dev.oter.maniaccore.client.ui

import dev.oter.maniaccore.api.ManiacApi
import dev.oter.maniaccore.api.game.DormRole
import dev.oter.maniaccore.api.ui.HollowTheme
import dev.oter.maniaccore.api.ui.UiRect
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.GuiGraphics
import net.minecraft.client.gui.screens.Screen
import net.minecraft.client.input.MouseButtonEvent
import net.minecraft.network.chat.Component

class HubScreen(initialTabId: String = "home") : Screen(Component.literal("ManiacCore Hub")) {
    private var activeTabId: String = initialTabId
    private val ui = CanvasUiRenderer()
    private val openedAtMs = System.currentTimeMillis()
    private var activePreviewDrag: CanvasUiRenderer.DragPreviewTarget? = null

    override fun renderBackground(guiGraphics: GuiGraphics, mouseX: Int, mouseY: Int, partialTick: Float) {
        guiGraphics.fill(0, 0, this.width, this.height, HollowTheme.BG_BACKDROP)
    }

    override fun render(guiGraphics: GuiGraphics, mouseX: Int, mouseY: Int, partialTick: Float) {
        this.renderBackground(guiGraphics, mouseX, mouseY, partialTick)

        val mc = Minecraft.getInstance()
        val font = mc.font
        val margin = 14
        val winX = margin
        val winY = margin
        val winW = (this.width - margin * 2).coerceAtLeast(420)
        val winH = (this.height - margin * 2).coerceAtLeast(260)
        val sidebarW = 166
        val headerH = 38

        val contentX = winX + sidebarW + 10
        val contentY = winY + headerH + 8
        val contentW = winW - sidebarW - 20
        val contentH = winH - headerH - 18

        ui.beginFrame(
            guiGraphics = guiGraphics,
            font = font,
            contentX = contentX,
            contentY = contentY,
            contentW = contentW,
            contentH = contentH,
            mouseX = mouseX,
            mouseY = mouseY,
            partialTick = partialTick,
            timeSeconds = (System.currentTimeMillis() - openedAtMs) / 1000f
        )

        // Главное окно и боковая панель
        ui.outlineRect(winX, winY, winW, winH, HollowTheme.BG_WINDOW, HollowTheme.BORDER, 1)
        ui.rect(winX + 1, winY + 1, sidebarW - 1, winH - 2, HollowTheme.BG_SIDEBAR)
        ui.rect(winX + sidebarW, winY + 1, 1, winH - 2, HollowTheme.BORDER)

        // Заголовок боковой панели
        ui.rect(winX + 1, winY + 1, sidebarW - 1, 3, HollowTheme.ACCENT_CRIMSON)
        ui.text("MANIAC CORE", winX + 14, winY + 13, HollowTheme.TEXT_PRIMARY, shadow = true)
        ui.text("Общежитие • v1.0", winX + 14, winY + 25, HollowTheme.TEXT_MUTED)

        // Карточка баланса и роли игрока
        val balance = ManiacApi.economy().localBalance.value
        val match = ManiacApi.game().matchState.value
        val myUuid = mc.player?.uuid
        val myRole = myUuid?.let { match.players[it]?.role } ?: DormRole.NONE

        ui.card(winX + 10, winY + 42, sidebarW - 20, 44, HollowTheme.BG_CARD, HollowTheme.BORDER, HollowTheme.ACCENT_GOLD)
        ui.text("БЛИКСЫ", winX + 18, winY + 50, HollowTheme.TEXT_MUTED)
        ui.text("$balance Бл.", winX + 18, winY + 62, HollowTheme.ACCENT_GOLD, shadow = true)
        ui.badge(myRole.displayName, winX + 10, winY + 90, 0xFF1A1A22.toInt(), myRole.accentHex)

        // Вкладки
        val tabs = ManiacApi.hub().tabs()
        val activeTab = tabs.firstOrNull { it.id == activeTabId } ?: tabs.firstOrNull()
        if (activeTab != null) activeTabId = activeTab.id

        var tabY = winY + 114
        for (tab in tabs) {
            val selected = tab.id == activeTab?.id
            val tabRect = UiRect(winX + 8, tabY, sidebarW - 16, 22)
            val hovered = tabRect.contains(mouseX.toDouble(), mouseY.toDouble())

            val bg = when {
                selected -> 0xFF22222E.toInt()
                hovered -> 0xFF191922.toInt()
                else -> 0x00000000
            }
            if (bg != 0) {
                ui.rect(tabRect.x, tabRect.y, tabRect.w, tabRect.h, bg)
            }
            if (selected) {
                ui.rect(tabRect.x, tabRect.y, 2, tabRect.h, tab.accentColor)
            }

            val titleColor = if (selected) HollowTheme.TEXT_PRIMARY else HollowTheme.TEXT_SECONDARY
            ui.textClipped(tab.title, tabRect.x + 10, tabRect.y + 7, tabRect.w - 42, titleColor)

            val badge = tab.badgeText()
            if (!badge.isNullOrBlank()) {
                val bw = ui.textWidth(badge) + 8
                ui.rect(tabRect.x + tabRect.w - bw - 4, tabRect.y + 4, bw, 14, 0xFF282836.toInt())
                ui.text(badge, tabRect.x + tabRect.w - bw, tabRect.y + 7, tab.accentColor)
            }

            ui.registerExternalClick("tab:${tab.id}", tabRect) {
                activeTabId = tab.id
            }
            tabY += 25
        }

        // Статус модулей внизу боковой панели
        val loadedCount = ManiacApi.addons().listAddons().size
        ui.card(winX + 10, winY + winH - 36, sidebarW - 20, 26, HollowTheme.BG_SURFACE, HollowTheme.BORDER)
        ui.text("Модули: $loadedCount акт.", winX + 18, winY + winH - 27, HollowTheme.ACCENT_EMERALD)

        // Верхняя шапка контента
        val headerX = winX + sidebarW + 1
        val headerW = winW - sidebarW - 2
        ui.rect(headerX, winY + 1, headerW, headerH, HollowTheme.BG_HEADER)
        ui.rect(headerX, winY + headerH, headerW, 1, HollowTheme.BORDER)

        if (activeTab != null) {
            ui.text(activeTab.title, headerX + 14, winY + 10, HollowTheme.TEXT_PRIMARY, shadow = true)
            if (activeTab.subtitle.isNotBlank()) {
                ui.text(activeTab.subtitle, headerX + 14, winY + 23, HollowTheme.TEXT_MUTED)
            }
        }

        // Кнопка закрытия [X]
        val closeRect = UiRect(winX + winW - 32, winY + 9, 22, 20)
        val closeHovered = closeRect.contains(mouseX.toDouble(), mouseY.toDouble())
        ui.outlineRect(
            closeRect.x,
            closeRect.y,
            closeRect.w,
            closeRect.h,
            if (closeHovered) HollowTheme.ACCENT_CRIMSON else HollowTheme.BG_CARD,
            HollowTheme.BORDER
        )
        ui.textCentered("X", closeRect.x + closeRect.w / 2, closeRect.y + 6, HollowTheme.TEXT_PRIMARY)
        ui.registerExternalClick("window:close", closeRect) { onClose() }

        // Контент активной вкладки
        activeTab?.render(ui)

        // Тост-уведомления (правый нижний угол)
        val now = System.currentTimeMillis()
        CoreHubService.toasts.removeIf { now - it.createdAtMs > 3500L }
        var toastY = winY + winH - 36
        for (toast in CoreHubService.toasts.asReversed()) {
            val tw = (ui.textWidth(toast.message) + 28).coerceAtLeast(180)
            val tx = winX + winW - tw - 14
            ui.outlineRect(tx, toastY, tw, 24, 0xEE14141C.toInt(), toast.kind.accent)
            ui.rect(tx, toastY, 3, 24, toast.kind.accent)
            ui.text(toast.message, tx + 10, toastY + 8, HollowTheme.TEXT_PRIMARY)
            toastY -= 29
        }
    }

    override fun mouseClicked(event: MouseButtonEvent, doubleClick: Boolean): Boolean {
        if (event.button() == 0) {
            val preview = ui.findDragPreviewAt(event.x(), event.y())
            if (preview != null) {
                activePreviewDrag = preview
                return true
            }
            if (ui.handleClick(event.x(), event.y())) {
                return true
            }
        }
        return super.mouseClicked(event, doubleClick)
    }

    override fun mouseDragged(event: MouseButtonEvent, dragX: Double, dragY: Double): Boolean {
        val preview = activePreviewDrag
        if (preview != null && event.button() == 0) {
            preview.onDrag((dragX * 1.4).toFloat())
            return true
        }
        return super.mouseDragged(event, dragX, dragY)
    }

    override fun mouseReleased(event: MouseButtonEvent): Boolean {
        if (event.button() == 0 && activePreviewDrag != null) {
            activePreviewDrag = null
            return true
        }
        return super.mouseReleased(event)
    }

    override fun mouseScrolled(mouseX: Double, mouseY: Double, scrollX: Double, scrollY: Double): Boolean {
        if (ui.handleScroll(mouseX, mouseY, scrollY)) {
            return true
        }
        return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY)
    }

    override fun isPauseScreen(): Boolean = false
}