package dev.oter.maniaccore.api

import net.minecraft.client.gui.GuiGraphics
import net.minecraft.network.chat.Component

interface IHubTab {
    val id: String
    val title: Component
    fun render(guiGraphics: GuiGraphics, mouseX: Int, mouseY: Int, partialTick: Float)
    fun onClick(mouseX: Double, mouseY: Double): Boolean
}

object TabRegistry {
    private val tabs = mutableMapOf<String, IHubTab>()

    fun registerTab(tab: IHubTab) {
        tabs[tab.id] = tab
    }

    fun getTabs(): Map<String, IHubTab> = tabs
}