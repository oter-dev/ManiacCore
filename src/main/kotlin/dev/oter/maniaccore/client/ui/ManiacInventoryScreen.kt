package dev.oter.maniaccore.client.ui

import dev.oter.maniaccore.Maniaccore
import dev.oter.maniaccore.api.ManiacApi
import dev.oter.maniaccore.api.game.DormRole
import dev.oter.maniaccore.api.ui.ButtonVariant
import dev.oter.maniaccore.api.ui.HollowTheme
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.GuiGraphics
import net.minecraft.client.gui.screens.Screen
import net.minecraft.client.gui.screens.inventory.InventoryScreen
import net.minecraft.client.input.MouseButtonEvent
import net.minecraft.client.renderer.RenderPipelines
import net.minecraft.network.chat.Component
import net.minecraft.resources.ResourceLocation
import net.minecraft.world.inventory.ClickType
import org.joml.Quaternionf
import org.joml.Vector3f

class ManiacInventoryScreen : Screen(Component.literal("Снаряжение")) {
    companion object {
        private val INV_BG = ResourceLocation.fromNamespaceAndPath(Maniaccore.MOD_ID, "textures/gui/inventory/inventory_bg.png")
        private val SLOT_BG = ResourceLocation.fromNamespaceAndPath(Maniaccore.MOD_ID, "textures/gui/inventory/slot_bg.png")
    }

    private data class SlotBox(val menuSlotIndex: Int, val x: Int, val y: Int, val tag: String = "")

    private val ui = CanvasUiRenderer()
    private val slotBoxes = mutableListOf<SlotBox>()
    private var previewYaw: Float = 15f
    private var draggingModel = false

    override fun renderBackground(guiGraphics: GuiGraphics, mouseX: Int, mouseY: Int, partialTick: Float) {
        guiGraphics.fill(0, 0, width, height, 0xAA050508.toInt())
    }

    override fun render(guiGraphics: GuiGraphics, mouseX: Int, mouseY: Int, partialTick: Float) {
        renderBackground(guiGraphics, mouseX, mouseY, partialTick)
        val mc = Minecraft.getInstance()
        val player = mc.player ?: return
        val menu = player.inventoryMenu
        slotBoxes.clear()

        // Точный размер твоей текстуры inventory_bg.png: 280x210
        val winW = 280
        val winH = 210
        val wx = (width - winW) / 2
        val wy = (height - winH) / 2

        ui.beginFrame(guiGraphics, mc.font, wx, wy, winW, winH, mouseX, mouseY, partialTick, 0f)

        // Рисуем ровно 1-в-1 твою текстуру фона инвентаря (без лишних рамок поверх!)
        guiGraphics.blit(RenderPipelines.GUI_TEXTURED, INV_BG, wx, wy, 0f, 0f, winW, winH, winW, winH)

        // Заголовок в верхней плашке
        val role = ManiacApi.game().matchState.value.players[player.uuid]?.role ?: DormRole.LOBBY
        ui.text("СНАРЯЖЕНИЕ", wx + 16, wy + 10, HollowTheme.TEXT_PRIMARY, shadow = true)
        val roleW = mc.font.width(role.displayName)
        ui.text(role.displayName, wx + winW - 14 - roleW, wy + 10, role.accentHex, shadow = true)

        // 4 слота брони слева (внутри ячеек текстуры inventory_bg.png)
        val armorLabels = listOf("Г", "Т", "Н", "Б")
        for (i in 0 until 4) {
            slotBoxes += SlotBox(5 + i, wx + 16, wy + 28 + i * 22, armorLabels[i])
        }

        // Центр: 3D-персонаж вписан строго в синюю рамку с уголками (wx+44..136, wy+28..116)
        val modelX1 = wx + 45
        val modelY1 = wy + 29
        val modelX2 = wx + 135
        val modelY2 = wy + 115

        val bodyRot = Quaternionf()
            .rotateZ(Math.PI.toFloat())
            .rotateY(Math.toRadians((180.0 + previewYaw)).toFloat())
        val lookYaw = ((modelX1 + modelX2) / 2f - mouseX) * 0.08f
        val lookPitch = ((modelY1 + modelY2) / 2f - mouseY) * 0.05f
        val camRot = Quaternionf()
            .rotateX(Math.toRadians(lookPitch.toDouble()).toFloat())
            .rotateY(Math.toRadians(lookYaw.toDouble()).toFloat())

        guiGraphics.enableScissor(modelX1, modelY1, modelX2, modelY2)
        runCatching {
            InventoryScreen.renderEntityInInventory(
                guiGraphics,
                modelX1, modelY1, modelX2, modelY2,
                34f,
                Vector3f(0f, player.bbHeight / 2f + 0.05f, 0f),
                bodyRot,
                camRot,
                player
            )
        }
        guiGraphics.disableScissor()

        // Правый блок профиля (wx+145..264, wy+28..116)
        val rightX = wx + 151
        val rightW = 107
        ui.text("БЛИКСЫ: ${ManiacApi.economy().localBalance.value}", rightX, wy + 34, HollowTheme.ACCENT_GOLD, shadow = true)

        if (ManiacApi.hub().tabs().any { it.id == "customization" }) {
            ui.button("inv:custom", "Кастомизация", rightX, wy + 52, rightW, 18, ButtonVariant.PRIMARY) {
                player.closeContainer()
                ManiacApi.hub().openHub("customization")
            }
        }
        if (ManiacApi.hub().tabs().any { it.id == "shop" }) {
            ui.button("inv:shop", "Магазин", rightX, wy + 73, rightW, 18, ButtonVariant.SECONDARY) {
                player.closeContainer()
                ManiacApi.hub().openHub("shop")
            }
        }
        ui.button("inv:hub", "Меню [M]", rightX, wy + 94, rightW, 18, ButtonVariant.SECONDARY) {
            player.closeContainer()
            ManiacApi.hub().openHub("home")
        }

        // Нижние 5 слотов карманов (выровнены строго в нарисованные квадраты: wx+86, wy+136)
        ui.text("КАРМАНЫ", wx + 16, wy + 142, HollowTheme.TEXT_MUTED)
        for (i in 0 until 5) {
            slotBoxes += SlotBox(9 + i, wx + 86 + i * 22, wy + 136)
        }

        // Нижние 5 слотов хотбара (wy+168) + Слот второй руки слева на выравненной высоте (wx+56, wy+168)
        ui.text("ХОТБАР", wx + 16, wy + 174, HollowTheme.TEXT_MUTED)
        slotBoxes += SlotBox(45, wx + 58, wy + 168, "Л")
        for (i in 0 until 5) {
            slotBoxes += SlotBox(36 + i, wx + 86 + i * 22, wy + 168)
        }

        // Отрисовка предметов в слотах и мягкой подсветки при наведении
        var hoveredSlot: SlotBox? = null
        for (box in slotBoxes) {
            val isHover = mouseX >= box.x && mouseX < box.x + 20 && mouseY >= box.y && mouseY < box.y + 20
            if (isHover) hoveredSlot = box

            // Для слота второй руки рисуем подложку slot_bg.png, остальные уже нарисованы на inventory_bg.png
            if (box.menuSlotIndex == 45) {
                guiGraphics.blit(RenderPipelines.GUI_TEXTURED, SLOT_BG, box.x, box.y, 0f, 0f, 20, 20, 20, 20)
            }
            if (isHover) {
                guiGraphics.fill(box.x + 1, box.y + 1, box.x + 19, box.y + 19, 0x3338BDF8)
            }

            val stack = menu.getSlot(box.menuSlotIndex).item
            if (stack.isEmpty && box.tag.isNotEmpty()) {
                ui.text(box.tag, box.x + 7, box.y + 6, HollowTheme.TEXT_MUTED)
            } else if (!stack.isEmpty) {
                guiGraphics.renderItem(stack, box.x + 2, box.y + 2)
                guiGraphics.renderItemDecorations(mc.font, stack, box.x + 2, box.y + 2)
            }
        }

        // Предмет на курсоре
        val carried = menu.carried
        if (!carried.isEmpty) {
            guiGraphics.renderItem(carried, mouseX - 8, mouseY - 8)
            guiGraphics.renderItemDecorations(mc.font, carried, mouseX - 8, mouseY - 8)
        } else if (hoveredSlot != null) {
            val hoveredStack = menu.getSlot(hoveredSlot.menuSlotIndex).item
            if (!hoveredStack.isEmpty) {
                guiGraphics.setTooltipForNextFrame(mc.font, hoveredStack, mouseX, mouseY)
            }
        }
    }

    override fun mouseClicked(event: MouseButtonEvent, doubleClick: Boolean): Boolean {
        val mc = Minecraft.getInstance()
        val player = mc.player ?: return false

        if (event.button() == 0 && ui.handleClick(event.x(), event.y())) {
            return true
        }

        val hitSlot = slotBoxes.firstOrNull {
            event.x() >= it.x && event.x() < it.x + 20 && event.y() >= it.y && event.y() < it.y + 20
        }
        if (hitSlot != null) {
            val clickType = if (mc.options.keyShift.isDown) ClickType.QUICK_MOVE else ClickType.PICKUP
            mc.gameMode?.handleInventoryMouseClick(
                player.inventoryMenu.containerId,
                hitSlot.menuSlotIndex,
                event.button(),
                clickType,
                player
            )
            return true
        }

        if (event.button() == 0) {
            draggingModel = true
            return true
        }
        return super.mouseClicked(event, doubleClick)
    }

    override fun mouseDragged(event: MouseButtonEvent, dragX: Double, dragY: Double): Boolean {
        if (draggingModel && event.button() == 0) {
            previewYaw = (previewYaw + (dragX * 1.3).toFloat()) % 360f
            return true
        }
        return super.mouseDragged(event, dragX, dragY)
    }

    override fun mouseReleased(event: MouseButtonEvent): Boolean {
        if (event.button() == 0) draggingModel = false
        return super.mouseReleased(event)
    }

    override fun onClose() {
        Minecraft.getInstance().player?.closeContainer()
        super.onClose()
    }

    override fun isPauseScreen(): Boolean = false
}