package dev.oter.maniaccore.client

import com.mojang.blaze3d.platform.InputConstants
import dev.oter.maniaccore.Maniaccore
import dev.oter.maniaccore.api.TabRegistry
import net.minecraft.client.KeyMapping
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.GuiGraphics
import net.minecraft.client.gui.screens.Screen
import net.minecraft.network.chat.Component
import net.neoforged.api.distmarker.Dist
import net.neoforged.bus.api.SubscribeEvent
import net.neoforged.fml.common.EventBusSubscriber
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent
import net.neoforged.neoforge.client.event.ClientTickEvent
import org.lwjgl.glfw.GLFW

@EventBusSubscriber(modid = Maniaccore.MOD_ID, value = [Dist.CLIENT])
object ClientEvents {
    val MENU_KEY = KeyMapping(
        "key.maniaccore.menu",
        InputConstants.Type.KEYSYM,
        GLFW.GLFW_KEY_M,
        "category.maniaccore.bindings"
    )

    @SubscribeEvent
    fun registerKeys(event: RegisterKeyMappingsEvent) {
        event.register(MENU_KEY)
    }

    @SubscribeEvent
    fun onClientTick(event: ClientTickEvent.Post) {
        while (MENU_KEY.consumeClick()) {
            Minecraft.getInstance().setScreen(HubScreen())
        }
    }
}

class HubScreen : Screen(Component.literal("ManiacCore Hub")) {
    private var activeTab: String = "main"

    override fun init() {
        super.init()
        // Инициализация элементов интерфейса
    }

    override fun render(guiGraphics: GuiGraphics, mouseX: Int, mouseY: Int, partialTick: Float) {
        super.renderBackground(guiGraphics, mouseX, mouseY, partialTick)

        // Отрисовка левой панели (в стиле HollowEngine)
        guiGraphics.fill(10, 10, 120, this.height - 10, 0xAA101010.toInt())
        guiGraphics.drawString(this.font, "Maniac Hub", 20, 20, 0xFFFFFF, true)

        // Отрисовка динамических вкладок из API
        val tabs = TabRegistry.getTabs()
        var yOffset = 50
        for ((id, tab) in tabs) {
            val isSelected = activeTab == id
            val color = if (isSelected) 0xFFFF55 else 0xFFFFFF
            guiGraphics.drawString(this.font, tab.title, 20, yOffset, color, false)
            yOffset += 20
        }

        // Рендер активной вкладки
        when (activeTab) {
            "customization" -> renderCustomizationTab(guiGraphics, mouseX, mouseY)
            else -> renderMainTab(guiGraphics)
        }

        super.render(guiGraphics, mouseX, mouseY, partialTick)
    }

    private fun renderMainTab(guiGraphics: GuiGraphics) {
        guiGraphics.drawString(this.font, "Главная панель управления", 140, 20, 0xFFFFFF, false)
    }

    private fun renderCustomizationTab(guiGraphics: GuiGraphics, mouseX: Int, mouseY: Int) {
        guiGraphics.drawString(this.font, "Кастомизация & 3D Рендер", 140, 20, 0xFFFFFF, false)
    }

    override fun mouseClicked(mouseX: Double, mouseY: Double, button: Int): Boolean {
        // Базовая логика обработки кликов по меню
        return super.mouseClicked(mouseX, mouseY, button)
    }
}