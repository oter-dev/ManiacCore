package dev.oter.maniaccore.hub.tabs

import dev.oter.maniaccore.hub.HubTab
import net.minecraft.client.gui.GuiGraphics
import net.minecraft.network.chat.Component

class MainTab : HubTab {
    override val id = "main"
    override val title: Component = Component.literal("Главная")

    override fun render(guiGraphics: GuiGraphics, mouseX: Int, mouseY: Int, partialTick: Float, contentX: Int, contentY: Int, contentW: Int, contentH: Int) {
        guiGraphics.drawString(net.minecraft.client.Minecraft.getInstance().font, "Главная панель (пока пусто)", contentX, contentY, 0xFFFFFFFF.toInt(), false)
        guiGraphics.drawString(net.minecraft.client.Minecraft.getInstance().font, "Скоро здесь появятся новости и быстрые действия.", contentX, contentY + 16, 0xFFAAAAAA.toInt(), false)
    }
}
