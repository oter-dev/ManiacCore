package dev.oter.maniacaddon.emotes

import dev.oter.maniaccore.api.ui.HollowTheme
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.GuiGraphics
import net.minecraft.client.gui.screens.Screen
import net.minecraft.client.input.MouseButtonEvent
import net.minecraft.network.chat.Component
import net.minecraft.sounds.SoundEvents
import org.lwjgl.glfw.GLFW
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin

class EmoteWheelScreen : Screen(Component.literal("Барабан эмоций")) {
    private val emotes = EmoteType.entries
    private var hoveredIndex = -1
    private var lastHoveredIndex = -1

    private fun getWindowHandle(): Long = runCatching {
        val w = Minecraft.getInstance().window ?: return 0L
        val f = runCatching { w::class.java.getDeclaredField("window") }.getOrNull()
            ?: w::class.java.getDeclaredField("handle")
        f.isAccessible = true
        f.getLong(w)
    }.getOrDefault(0L)

    override fun tick() {
        super.tick()
        val windowHandle = getWindowHandle()
        val hDown = if (windowHandle != 0L) GLFW.glfwGetKey(windowHandle, GLFW.GLFW_KEY_H) == GLFW.GLFW_PRESS else false
        if (!hDown) {
            if (hoveredIndex != -1) {
                triggerSelectedEmote()
            } else {
                onClose()
            }
        }
    }

    override fun renderBackground(guiGraphics: GuiGraphics, mouseX: Int, mouseY: Int, partialTick: Float) {
        guiGraphics.fill(0, 0, width, height, 0x8805060A.toInt())
    }

    override fun render(guiGraphics: GuiGraphics, mouseX: Int, mouseY: Int, partialTick: Float) {
        renderBackground(guiGraphics, mouseX, mouseY, partialTick)

        val font = Minecraft.getInstance().font
        val cx = width / 2
        val cy = height / 2

        val dx = mouseX - cx.toDouble()
        val dy = mouseY - cy.toDouble()
        val distSq = dx * dx + dy * dy
        val innerRadius = 38
        val outerRadius = 105

        hoveredIndex = if (distSq >= innerRadius * innerRadius) {
            calculateSectorIndex(dx, dy, emotes.size)
        } else {
            -1
        }

        if (hoveredIndex != lastHoveredIndex && hoveredIndex != -1) {
            Minecraft.getInstance().player?.playSound(SoundEvents.UI_BUTTON_CLICK.value(), 0.35f, 1.6f)
            lastHoveredIndex = hoveredIndex
        }

        val sectorAngleDeg = 360.0 / emotes.size
        for (i in emotes.indices) {
            val emote = emotes[i]
            val isHovered = (i == hoveredIndex)
            val startAngle = Math.toRadians(i * sectorAngleDeg - 90.0 - sectorAngleDeg / 2.0)
            val endAngle = Math.toRadians((i + 1) * sectorAngleDeg - 90.0 - sectorAngleDeg / 2.0)
            val midAngle = (startAngle + endAngle) / 2.0

            drawRadialSector(
                guiGraphics, cx, cy, innerRadius, outerRadius,
                startAngle, endAngle,
                if (isHovered) emote.accentColor else 0xCC12141D.toInt(),
                isHovered
            )

            val textRadius = (innerRadius + outerRadius) / 2
            val tx = (cx + cos(midAngle) * textRadius).toInt()
            val ty = (cy + sin(midAngle) * textRadius).toInt()

            val labelColor = if (isHovered) HollowTheme.TEXT_PRIMARY else HollowTheme.TEXT_SECONDARY
            guiGraphics.drawCenteredString(font, emote.displayName, tx, ty - 4, labelColor)
        }

        guiGraphics.fill(cx - innerRadius, cy - innerRadius, cx + innerRadius, cy + innerRadius, 0xEE090A0F.toInt())
        val centerBorderColor = if (hoveredIndex != -1) emotes[hoveredIndex].accentColor else HollowTheme.BORDER
        drawCircularOutline(guiGraphics, cx, cy, innerRadius, centerBorderColor)

        if (hoveredIndex != -1) {
            val selected = emotes[hoveredIndex]
            guiGraphics.drawCenteredString(font, "► ЭМОЦИЯ ◄", cx, cy - 18, selected.accentColor)
            guiGraphics.drawCenteredString(font, selected.displayName, cx, cy - 6, HollowTheme.TEXT_PRIMARY)
            guiGraphics.drawCenteredString(font, "[Клик / Отпустить]", cx, cy + 8, HollowTheme.TEXT_MUTED)

            val descW = font.width(selected.description) + 20
            guiGraphics.fill((width - descW) / 2, cy + outerRadius + 18, (width + descW) / 2, cy + outerRadius + 36, 0xDD0C0E14.toInt())
            guiGraphics.drawCenteredString(font, selected.description, cx, cy + outerRadius + 23, HollowTheme.TEXT_SECONDARY)
        } else {
            guiGraphics.drawCenteredString(font, "ВЫБЕРИТЕ", cx, cy - 10, HollowTheme.TEXT_MUTED)
            guiGraphics.drawCenteredString(font, "ЭМОЦИЮ", cx, cy + 2, HollowTheme.TEXT_MUTED)
        }

        guiGraphics.drawCenteredString(font, "БАРАБАН ЭМОЦИЙ // КОММУНИКАЦИЯ", cx, cy - outerRadius - 22, HollowTheme.TEXT_PRIMARY)
    }

    override fun mouseClicked(event: MouseButtonEvent, doubleClick: Boolean): Boolean {
        if (event.button() == 0 && hoveredIndex != -1) {
            triggerSelectedEmote()
            return true
        }
        return super.mouseClicked(event, doubleClick)
    }

    private fun triggerSelectedEmote() {
        val emote = emotes[hoveredIndex]
        EmoteNetworkManager.sendRequestEmote(emote)
        Minecraft.getInstance().player?.playSound(SoundEvents.UI_BUTTON_CLICK.value(), 0.7f, 1.2f)
        onClose()
    }

    private fun calculateSectorIndex(dx: Double, dy: Double, totalSectors: Int): Int {
        var angleRad = atan2(dy, dx) + (PI / 2.0)
        if (angleRad < 0) angleRad += 2 * PI
        val sectorSize = (2 * PI) / totalSectors
        val idx = ((angleRad + sectorSize / 2.0) / sectorSize).toInt() % totalSectors
        return idx.coerceIn(0, totalSectors - 1)
    }

    private fun drawRadialSector(
        g: GuiGraphics,
        cx: Int, cy: Int,
        rIn: Int, rOut: Int,
        startRad: Double, endRad: Double,
        color: Int,
        highlight: Boolean
    ) {
        val steps = 14
        val stepRad = (endRad - startRad) / steps
        val alpha = if (highlight) 0x66000000 else 0x22000000
        val fillColor = (color and 0x00FFFFFF) or alpha

        for (i in 0 until steps) {
            val a1 = startRad + i * stepRad
            val a2 = a1 + stepRad
            val x1 = (cx + cos(a1) * rIn).toInt()
            val y1 = (cy + sin(a1) * rIn).toInt()
            val x2 = (cx + cos(a1) * rOut).toInt()
            val y2 = (cy + sin(a1) * rOut).toInt()
            val x3 = (cx + cos(a2) * rOut).toInt()
            val y3 = (cy + sin(a2) * rOut).toInt()

            g.fill(minOf(x1, x2, x3), minOf(y1, y2, y3), maxOf(x1, x2, x3) + 1, maxOf(y1, y2, y3) + 1, fillColor)
        }

        val edgeSteps = 10
        val edgeStepRad = (endRad - startRad) / edgeSteps
        for (i in 0 until edgeSteps) {
            val a = startRad + i * edgeStepRad
            val ex = (cx + cos(a) * rOut).toInt()
            val ey = (cy + sin(a) * rOut).toInt()
            val sz = if (highlight) 2 else 1
            g.fill(ex - sz, ey - sz, ex + sz, ey + sz, color)
        }
    }

    private fun drawCircularOutline(g: GuiGraphics, cx: Int, cy: Int, radius: Int, color: Int) {
        val steps = 36
        for (i in 0 until steps) {
            val rad = (i.toDouble() / steps) * 2 * PI
            val px = (cx + cos(rad) * radius).toInt()
            val py = (cy + sin(rad) * radius).toInt()
            g.fill(px, py, px + 1, py + 1, color)
        }
    }

    override fun isPauseScreen(): Boolean = false
}