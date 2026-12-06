package dev.oter.maniaccore.client

import com.mojang.blaze3d.platform.InputConstants
import dev.oter.maniaccore.Maniaccore
import net.minecraft.client.KeyMapping
import net.minecraft.resources.ResourceLocation
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent
import org.lwjgl.glfw.GLFW

object KeyInputHandler {
    private val CATEGORY = KeyMapping.Category(ResourceLocation.fromNamespaceAndPath(Maniaccore.MOD_ID, "maniaccore"))

    val MENU_KEY = KeyMapping(
        "key.maniaccore.menu",
        InputConstants.Type.KEYSYM,
        GLFW.GLFW_KEY_M,
        CATEGORY
    )

    val INTERACT_KEY = KeyMapping(
        "key.maniaccore.interact",
        InputConstants.Type.KEYSYM,
        GLFW.GLFW_KEY_F,
        CATEGORY
    )

    val ZOOM_KEY = KeyMapping(
        "key.maniaccore.zoom",
        InputConstants.Type.KEYSYM,
        GLFW.GLFW_KEY_C,
        CATEGORY
    )

    val RADIAL_KEY = KeyMapping(
        "key.maniaccore.radial",
        InputConstants.Type.KEYSYM,
        GLFW.GLFW_KEY_G,
        CATEGORY
    )

    val LOOK_BACK_KEY = KeyMapping(
        "key.maniaccore.look_back",
        InputConstants.Type.KEYSYM,
        GLFW.GLFW_KEY_LEFT_ALT,
        CATEGORY
    )

    val CRAWL_KEY = KeyMapping(
        "key.maniaccore.crawl",
        InputConstants.Type.KEYSYM,
        GLFW.GLFW_KEY_Z,
        CATEGORY
    )

    val LEAN_LEFT_KEY = KeyMapping(
        "key.maniaccore.lean_left",
        InputConstants.Type.KEYSYM,
        GLFW.GLFW_KEY_V,
        CATEGORY
    )

    val LEAN_RIGHT_KEY = KeyMapping(
        "key.maniaccore.lean_right",
        InputConstants.Type.KEYSYM,
        GLFW.GLFW_KEY_B,
        CATEGORY
    )

    fun registerKeys(event: RegisterKeyMappingsEvent) {
        event.register(MENU_KEY)
        event.register(INTERACT_KEY)
        event.register(ZOOM_KEY)
        event.register(RADIAL_KEY)
        event.register(LOOK_BACK_KEY)
        event.register(CRAWL_KEY)
        event.register(LEAN_LEFT_KEY)
        event.register(LEAN_RIGHT_KEY)
    }
}