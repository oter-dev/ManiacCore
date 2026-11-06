package dev.oter.maniaccore.hub.tabs

import dev.oter.maniaccore.customization.CustomizationState
import dev.oter.maniaccore.hub.HubTab
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.GuiGraphics
import net.minecraft.client.gui.screens.inventory.InventoryScreen
import net.minecraft.network.chat.Component
import org.joml.Quaternionf
import org.joml.Vector3f

class CustomizationTab : HubTab {
    override val id = "customization"
    override val title: Component = Component.literal("Кастомизация")

    override fun render(guiGraphics: GuiGraphics, mouseX: Int, mouseY: Int, partialTick: Float, contentX: Int, contentY: Int, contentW: Int, contentH: Int) {
        val mc = Minecraft.getInstance()
        val font = mc.font

        CustomizationState.animationTick += partialTick * 0.5f

        // Фоновые панели в стиле HollowEngine
        guiGraphics.fill(contentX, contentY, contentX + contentW, contentY + contentH, 0xFF141418.toInt())
        guiGraphics.fill(contentX, contentY, contentX + contentW, contentY + 28, 0xFF1C1C22.toInt())
        guiGraphics.fill(contentX, contentY + 28, contentX + contentW, contentY + 29, 0xFF2D2D38.toInt())

        guiGraphics.drawString(font, "Управление персонажем и позами", contentX + 12, contentY + 10, 0xFFE4E4E7.toInt(), false)

        val panelX = contentX + 12
        val panelW = 210

        var currentY = contentY + 40
        guiGraphics.drawString(font, "Информация о модели:", panelX, currentY, 0xFFA1A1AA.toInt(), false)
        currentY += 14

        val skinTypeStr = if (CustomizationState.slimModel) "Alex (Тонкие руки)" else "Steve (Стандарт)"
        guiGraphics.drawString(font, "Тип: $skinTypeStr", panelX, currentY, 0xFFF4F4F5.toInt(), false)
        currentY += 16

        guiGraphics.drawString(font, "Текущая поза:", panelX, currentY, 0xFFA1A1AA.toInt(), false)
        currentY += 14
        guiGraphics.drawString(font, "► ${CustomizationState.pose.displayName}", panelX, currentY, 0xFF38BDF8.toInt(), false)
        currentY += 24

        drawButton(guiGraphics, panelX, currentY, panelW, 20, "Сменить модель (Steve/Alex)")
        currentY += 26
        drawButton(guiGraphics, panelX, currentY, panelW, 20, "Следующая поза ➔")
        currentY += 26
        drawButton(guiGraphics, panelX, currentY, panelW, 20, "⟳ Сбросить вращение")
        currentY += 36

        guiGraphics.drawString(font, "Управление мышкой:", panelX, currentY, 0xFFA1A1AA.toInt(), false)
        currentY += 14
        guiGraphics.drawString(font, "• Кнопки выше переключают параметры", panelX, currentY, 0xFF71717A.toInt(), false)

        // Правая зона: 3D превью персонажа
        val previewX1 = contentX + panelW + 24
        val previewY1 = contentY + 40
        val previewX2 = contentX + contentW - 16
        val previewY2 = contentY + contentH - 16

        guiGraphics.fill(previewX1 - 4, previewY1 - 4, previewX2 + 4, previewY2 + 4, 0xFF1C1C22.toInt())
        guiGraphics.fill(previewX1 - 5, previewY1 - 5, previewX2 + 5, previewY2 + 5, 0xFF2D2D38.toInt())
        guiGraphics.fill(previewX1, previewY1, previewX2, previewY2, 0xFF0D0D11.toInt())

        val player = mc.player
        if (player != null) {
            val size = 65f
            CustomizationState.rotation = (CustomizationState.rotation + 0.25f) % 360f
            val bodyRot = Quaternionf().rotateZ(Math.PI.toFloat())
                .rotateY(Math.toRadians((180.0 + CustomizationState.rotation)).toFloat())
            val cameraRot = Quaternionf()
            val translation = Vector3f(0f, player.bbHeight / 2f + 0.05f, 0f)

            try {
                InventoryScreen.renderEntityInInventory(
                    guiGraphics,
                    previewX1 + (previewX2 - previewX1) / 2 - 20,
                    previewY1 + 30,
                    previewX1 + (previewX2 - previewX1) / 2 + 20,
                    previewY2 - 20,
                    size,
                    translation,
                    bodyRot,
                    cameraRot,
                    player
                )
            } catch (_: Throwable) {
                guiGraphics.drawString(font, "Ошибка рендеринга 3D модели", previewX1 + 10, previewY1 + 20, 0xFFEF4444.toInt(), false)
            }
        }
    }

    override fun mouseClicked(mouseX: Double, mouseY: Double, contentX: Int, contentY: Int, contentW: Int, contentH: Int): Boolean {
        val panelX = contentX + 12
        val panelW = 210
        var currentY = contentY + 78

        if (hit(mouseX, mouseY, panelX, currentY, panelW, 20)) {
            CustomizationState.slimModel = !CustomizationState.slimModel
            return true
        }
        currentY += 26

        if (hit(mouseX, mouseY, panelX, currentY, panelW, 20)) {
            CustomizationState.nextPose()
            return true
        }
        currentY += 26

        if (hit(mouseX, mouseY, panelX, currentY, panelX + panelW, currentY + 20)) {
            CustomizationState.rotation = 0f
            return true
        }
        return false
    }

    private fun hit(mx: Double, my: Double, x: Int, y: Int, w: Int, h: Int): Boolean =
        mx >= x.toDouble() && mx <= (x + w).toDouble() && my >= y.toDouble() && my <= (y + h).toDouble()

    private fun drawButton(guiGraphics: GuiGraphics, x: Int, y: Int, w: Int, h: Int, label: String) {
        guiGraphics.fill(x, y, x + w, y + h, 0xFF27272A.toInt())
        guiGraphics.fill(x, y + h - 1, x + w, y + h, 0xFF3F3F46.toInt())
        guiGraphics.drawString(Minecraft.getInstance().font, label, x + 8, y + 6, 0xFFF4F4F5.toInt(), false)
    }
}