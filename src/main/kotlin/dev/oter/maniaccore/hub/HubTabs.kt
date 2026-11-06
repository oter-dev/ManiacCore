package dev.oter.maniaccore.hub

import net.minecraft.client.gui.GuiGraphics
import net.minecraft.network.chat.Component

interface HubTab {
    val id: String
    val title: Component
    fun render(guiGraphics: GuiGraphics, mouseX: Int, mouseY: Int, partialTick: Float, contentX: Int, contentY: Int, contentW: Int, contentH: Int)
    fun mouseClicked(mouseX: Double, mouseY: Double, contentX: Int, contentY: Int, contentW: Int, contentH: Int): Boolean = false
}

object HubTabRegistry {
    private val tabs = linkedMapOf<String, HubTab>()

    fun register(tab: HubTab) {
        tabs[tab.id] = tab
    }

    fun all(): List<HubTab> = tabs.values.toList()

    fun get(id: String): HubTab? = tabs[id]
}
