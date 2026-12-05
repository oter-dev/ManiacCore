package dev.oter.maniaccore.hub

import dev.oter.maniaccore.currency.BlixManager
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.GuiGraphics
import net.minecraft.client.gui.screens.Screen
import net.minecraft.client.input.MouseButtonEvent
import net.minecraft.network.chat.Component

class HubScreen : Screen(Component.literal("ManiacCore Hub")) {
    private var activeTabId: String = "main"

    // Убираем вызов super.renderBackground, чтобы избежать ошибки "Can only blur once per frame"
    override fun renderBackground(guiGraphics: GuiGraphics, mouseX: Int, mouseY: Int, partialTick: Float) {
        // Строгий матовый фон окна в стилистике HollowEngine без системного размытия
        guiGraphics.fill(12, 12, this.width - 12, this.height - 12, 0xFF09090B.toInt())
        // Боковая панель навигации
        guiGraphics.fill(12, 12, 160, this.height - 12, 0xFF121216.toInt())
        guiGraphics.fill(159, 12, 160, this.height - 12, 0xFF27272A.toInt()) // Разделительная линия
    }

    override fun render(guiGraphics: GuiGraphics, mouseX: Int, mouseY: Int, partialTick: Float) {
        // Вызываем отрисовку фона напрямую, минуя баг с повторным блюром в Screen
        this.renderBackground(guiGraphics, mouseX, mouseY, partialTick)

        val font = Minecraft.getInstance().font

        // Шапка боковой панели
        guiGraphics.drawString(font, "MANIAC HUB", 24, 24, 0xFFFAFAFA.toInt(), true)
        guiGraphics.drawString(font, "Баланс: ${BlixManager.getBalance()} Бл.", 24, 38, 0xFF38BDF8.toInt(), false)

        // Отрисовка списка вкладок
        var y = 64
        for (tab in HubTabRegistry.all()) {
            val selected = tab.id == activeTabId
            val hover = mouseX >= 18 && mouseX <= 154 && mouseY >= y - 3 && mouseY <= y + 15

            val bg = when {
                selected -> 0xFF27272A.toInt()
                hover -> 0xFF1E1E24.toInt()
                else -> 0x00000000
            }
            if (bg != 0) {
                guiGraphics.fill(18, y - 3, 154, y + 15, bg)
                if (selected) {
                    guiGraphics.fill(18, y - 3, 20, y + 15, 0xFF38BDF8.toInt()) // Акцентная полоска слева
                }
            }

            val textColor = if (selected) 0xFFFAFAFA.toInt() else 0xFFA1A1AA.toInt()
            guiGraphics.drawString(font, tab.title, 28, y + 2, textColor, false)
            y += 22
        }

        // Рендер активной вкладки с отступами контентной зоны
        val active = HubTabRegistry.get(activeTabId) ?: HubTabRegistry.all().firstOrNull()
        if (active != null) {
            active.render(guiGraphics, mouseX, mouseY, partialTick, 172, 12, this.width - 184, this.height - 24)
        }
    }

    override fun mouseClicked(event: MouseButtonEvent, doubleClick: Boolean): Boolean {
        if (event.button() == 0) {
            val mx = event.x()
            val my = event.y()
            var y = 64
            for (tab in HubTabRegistry.all()) {
                if (mx >= 18.0 && mx <= 154.0 && my >= (y - 3).toDouble() && my <= (y + 15).toDouble()) {
                    activeTabId = tab.id
                    return true
                }
                y += 22
            }
            val active = HubTabRegistry.get(activeTabId)
            if (active != null && active.mouseClicked(mx, my, 172, 12, this.width - 184, this.height - 24)) return true
        }
        return super.mouseClicked(event, doubleClick)
    }

    override fun isPauseScreen(): Boolean = false
}