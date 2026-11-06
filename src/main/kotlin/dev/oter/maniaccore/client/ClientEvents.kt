package dev.oter.maniaccore.client

import com.mojang.blaze3d.platform.InputConstants
import dev.oter.maniaccore.Maniaccore
import dev.oter.maniaccore.api.TabRegistry
import net.minecraft.client.KeyMapping
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.GuiGraphics
import net.minecraft.client.gui.screens.Screen
import net.minecraft.client.input.MouseButtonEvent
import net.minecraft.network.chat.Component
import net.minecraft.resources.ResourceLocation
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent
import net.neoforged.neoforge.client.event.ClientTickEvent
import org.lwjgl.glfw.GLFW

object KeyInputHandler {
    val MENU_KEY = KeyMapping(
        "key.maniaccore.menu",
        InputConstants.Type.KEYSYM,
        GLFW.GLFW_KEY_M,
        KeyMapping.Category(ResourceLocation.fromNamespaceAndPath(Maniaccore.MOD_ID, "maniaccore"))
    )

    fun registerKeys(event: RegisterKeyMappingsEvent) {
        event.register(MENU_KEY)
    }
}

object ClientEvents {
    private var wasPressed = false

    fun onClientTick(event: ClientTickEvent.Post) {
        val mc = Minecraft.getInstance()
        if (mc.player != null) {
            val isPressed = KeyInputHandler.MENU_KEY.isDown()
            if (isPressed && !wasPressed) {
                mc.setScreen(HubScreen())
            }
            wasPressed = isPressed
        }
    }
}

class HubScreen : Screen(Component.literal("ManiacCore Hub")) {
    private var activeTab: String = "main"

    override fun renderBackground(guiGraphics: GuiGraphics, mouseX: Int, mouseY: Int, partialTick: Float) {
        super.renderBackground(guiGraphics, mouseX, mouseY, partialTick)
        guiGraphics.fill(10, 10, 120, this.height - 10, 0xAA101010.toInt())
    }

    override fun render(guiGraphics: GuiGraphics, mouseX: Int, mouseY: Int, partialTick: Float) {
        super.render(guiGraphics, mouseX, mouseY, partialTick)

        guiGraphics.drawString(this.font, "Maniac Hub", 20, 20, 0xFFFFFF, true)

        val tabs = TabRegistry.getTabs()
        var yOffset = 50
        for ((id, tab) in tabs) {
            val isSelected = activeTab == id
            val color = if (isSelected) 0xFFFF55 else 0xFFFFFF
            guiGraphics.drawString(this.font, tab.title, 20, yOffset, color, false)
            yOffset += 20
        }

        when (activeTab) {
            "customization" -> renderCustomizationTab(guiGraphics, mouseX, mouseY)
            else -> renderMainTab(guiGraphics)
        }
    }

    private fun renderMainTab(guiGraphics: GuiGraphics) {
        guiGraphics.drawString(this.font, "Главная панель управления", 140, 20, 0xFFFFFF, false)
    }

    private fun renderCustomizationTab(guiGraphics: GuiGraphics, mouseX: Int, mouseY: Int) {
        guiGraphics.drawString(this.font, "Кастомизация & 3D Рендер", 140, 20, 0xFFFFFF, false)
    }

    override fun mouseClicked(event: MouseButtonEvent, doubleClick: Boolean): Boolean {
        return super.mouseClicked(event, doubleClick)
    }
}