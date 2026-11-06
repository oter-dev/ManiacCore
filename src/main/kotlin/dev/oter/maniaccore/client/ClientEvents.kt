package dev.oter.maniaccore.client

import com.mojang.blaze3d.platform.InputConstants
import dev.oter.maniaccore.Maniaccore
import dev.oter.maniaccore.hub.HubScreen
import dev.oter.maniaccore.hub.HubTabRegistry
import dev.oter.maniaccore.hub.tabs.CustomizationTab
import dev.oter.maniaccore.hub.tabs.MainTab
import dev.oter.maniaccore.hub.tabs.ShopTab
import net.minecraft.client.KeyMapping
import net.minecraft.client.Minecraft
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
    private var tabsReady = false

    private fun ensureTabs() {
        if (tabsReady) return
        HubTabRegistry.register(MainTab())
        HubTabRegistry.register(ShopTab())
        HubTabRegistry.register(CustomizationTab())
        tabsReady = true
    }

    fun onClientTick(event: ClientTickEvent.Post) {
        val mc = Minecraft.getInstance()
        if (mc.player != null) {
            ensureTabs()
            val isPressed = KeyInputHandler.MENU_KEY.isDown()
            if (isPressed && !wasPressed) {
                mc.setScreen(HubScreen())
            }
            wasPressed = isPressed
        }
    }
}
