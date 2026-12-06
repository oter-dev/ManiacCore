package dev.oter.maniaccore.client.ui

import dev.oter.maniaccore.api.ui.ButtonVariant
import dev.oter.maniaccore.api.ui.HollowTheme
import dev.oter.maniaccore.api.ui.ToastKind
import dev.oter.maniaccore.api.ui.UiCanvas
import dev.oter.maniaccore.api.ui.UiRect
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.Font
import net.minecraft.client.gui.GuiGraphics
import net.minecraft.client.gui.screens.inventory.InventoryScreen
import net.minecraft.client.renderer.RenderPipelines
import net.minecraft.resources.ResourceLocation
import net.minecraft.world.entity.Pose
import org.joml.Quaternionf
import org.joml.Vector3f
import kotlin.math.max
import kotlin.math.min

class CanvasUiRenderer : UiCanvas {
    data class ClickTarget(val id: String, val rect: UiRect, val action: () -> Unit)
    data class ScrollTarget(val id: String, val rect: UiRect, val maxScroll: Int)
    data class DragPreviewTarget(
        val id: String,
        val rect: UiRect,
        val onDrag: (Float) -> Unit,
        val onZoom: (Float) -> Unit
    )

    companion object {
        private val TEX_BTN_NORMAL = ResourceLocation.fromNamespaceAndPath("maniaccore", "textures/gui/buttons/btn_normal.png")
        private val TEX_BTN_HOVER = ResourceLocation.fromNamespaceAndPath("maniaccore", "textures/gui/buttons/btn_hover.png")
        private val TEX_BTN_DANGER = ResourceLocation.fromNamespaceAndPath("maniaccore", "textures/gui/buttons/btn_danger.png")
    }

    private lateinit var g: GuiGraphics
    private lateinit var font: Font

    override var contentX: Int = 0
        private set
    override var contentY: Int = 0
        private set
    override var contentW: Int = 0
        private set
    override var contentH: Int = 0
        private set
    override var mouseX: Int = 0
        private set
    override var mouseY: Int = 0
        private set
    override var partialTick: Float = 0f
        private set
    override var timeSeconds: Float = 0f
        private set

    private val clickTargets = mutableListOf<ClickTarget>()
    private val scrollTargets = mutableListOf<ScrollTarget>()
    private val dragTargets = mutableListOf<DragPreviewTarget>()
    private val scrollOffsets = mutableMapOf<String, Int>()
    private val scissorStack = ArrayDeque<UiRect>()

    fun beginFrame(
        guiGraphics: GuiGraphics,
        font: Font,
        contentX: Int,
        contentY: Int,
        contentW: Int,
        contentH: Int,
        mouseX: Int,
        mouseY: Int,
        partialTick: Float,
        timeSeconds: Float
    ) {
        this.g = guiGraphics
        this.font = font
        this.contentX = contentX
        this.contentY = contentY
        this.contentW = contentW
        this.contentH = contentH
        this.mouseX = mouseX
        this.mouseY = mouseY
        this.partialTick = partialTick
        this.timeSeconds = timeSeconds
        clickTargets.clear()
        scrollTargets.clear()
        dragTargets.clear()
        scissorStack.clear()
    }

    fun registerExternalClick(id: String, rect: UiRect, action: () -> Unit) {
        clickTargets += ClickTarget(id, rect, action)
    }

    fun handleClick(mx: Double, my: Double): Boolean {
        for (target in clickTargets.asReversed()) {
            if (target.rect.contains(mx, my)) {
                target.action()
                return true
            }
        }
        return false
    }

    fun findDragPreviewAt(mx: Double, my: Double): DragPreviewTarget? =
        dragTargets.asReversed().firstOrNull { it.rect.contains(mx, my) }

    fun handleScroll(mx: Double, my: Double, scrollY: Double): Boolean {
        for (preview in dragTargets.asReversed()) {
            if (preview.rect.contains(mx, my)) {
                preview.onZoom((scrollY * 0.1f).toFloat())
                return true
            }
        }
        for (scroll in scrollTargets.asReversed()) {
            if (scroll.rect.contains(mx, my)) {
                val cur = scrollOffsets[scroll.id] ?: 0
                val next = (cur - (scrollY * 22).toInt()).coerceIn(0, scroll.maxScroll)
                scrollOffsets[scroll.id] = next
                return true
            }
        }
        return false
    }

    override fun rect(x: Int, y: Int, w: Int, h: Int, color: Int) {
        if (w <= 0 || h <= 0) return
        g.fill(x, y, x + w, y + h, color)
    }

    override fun outlineRect(x: Int, y: Int, w: Int, h: Int, fillColor: Int, borderColor: Int, thickness: Int) {
        rect(x, y, w, h, fillColor)
        if (thickness <= 0) return
        rect(x, y, w, thickness, borderColor)
        rect(x, y + h - thickness, w, thickness, borderColor)
        rect(x, y, thickness, h, borderColor)
        rect(x + w - thickness, y, thickness, h, borderColor)
    }

    override fun card(x: Int, y: Int, w: Int, h: Int, bgColor: Int, borderColor: Int, topAccent: Int?) {
        outlineRect(x, y, w, h, bgColor, borderColor, 1)
        if (topAccent != null) {
            rect(x + 1, y + 1, (w - 2).coerceAtLeast(0), 2, topAccent)
        }
    }

    override fun text(text: String, x: Int, y: Int, color: Int, shadow: Boolean) {
        g.drawString(font, text, x, y, color, shadow)
    }

    override fun textCentered(text: String, centerX: Int, y: Int, color: Int, shadow: Boolean) {
        val w = font.width(text)
        g.drawString(font, text, centerX - w / 2, y, color, shadow)
    }

    override fun textClipped(text: String, x: Int, y: Int, maxWidth: Int, color: Int) {
        if (font.width(text) <= maxWidth) {
            g.drawString(font, text, x, y, color, false)
            return
        }
        val trimmed = font.plainSubstrByWidth(text, (maxWidth - 8).coerceAtLeast(4)) + "…"
        g.drawString(font, trimmed, x, y, color, false)
    }

    override fun textWidth(text: String): Int = font.width(text)

    override fun badge(label: String, x: Int, y: Int, bgColor: Int, textColor: Int): Int {
        val w = font.width(label) + 10
        outlineRect(x, y, w, 14, bgColor, textColor and 0x55FFFFFF, 1)
        g.drawString(font, label, x + 5, y + 3, textColor, false)
        return w
    }

    private fun clipToScissor(raw: UiRect): UiRect {
        val sc = scissorStack.lastOrNull() ?: return raw
        val x1 = max(raw.x, sc.x)
        val y1 = max(raw.y, sc.y)
        val x2 = min(raw.x + raw.w, sc.x + sc.w)
        val y2 = min(raw.y + raw.h, sc.y + sc.h)
        return UiRect(x1, y1, (x2 - x1).coerceAtLeast(0), (y2 - y1).coerceAtLeast(0))
    }

    override fun isHovered(x: Int, y: Int, w: Int, h: Int): Boolean {
        val effective = clipToScissor(UiRect(x, y, w, h))
        return effective.w > 0 && effective.h > 0 && effective.contains(mouseX.toDouble(), mouseY.toDouble())
    }

    override fun clickableArea(id: String, x: Int, y: Int, w: Int, h: Int, onClick: () -> Unit): Boolean {
        val effective = clipToScissor(UiRect(x, y, w, h))
        if (effective.w > 0 && effective.h > 0) {
            clickTargets += ClickTarget(id, effective, onClick)
            return effective.contains(mouseX.toDouble(), mouseY.toDouble())
        }
        return false
    }

    override fun button(
        id: String,
        label: String,
        x: Int,
        y: Int,
        w: Int,
        h: Int,
        variant: ButtonVariant,
        enabled: Boolean,
        onClick: () -> Unit
    ) {
        val hovered = enabled && isHovered(x, y, w, h)
        val (bg, border, fg) = when {
            !enabled -> Triple(0xFF18181E.toInt(), 0xFF272730.toInt(), HollowTheme.TEXT_MUTED)
            variant == ButtonVariant.PRIMARY -> Triple(
                if (hovered) 0xFF0EA5E9.toInt() else 0xFF0284C7.toInt(),
                HollowTheme.ACCENT_CYAN,
                0xFFFFFFFF.toInt()
            )
            variant == ButtonVariant.SUCCESS -> Triple(
                if (hovered) 0xFF10B981.toInt() else 0xFF059669.toInt(),
                0xFF34D399.toInt(),
                0xFFFFFFFF.toInt()
            )
            variant == ButtonVariant.DANGER -> Triple(
                if (hovered) 0xFFE11D48.toInt() else 0xFFBE123C.toInt(),
                HollowTheme.ACCENT_CRIMSON,
                0xFFFFFFFF.toInt()
            )
            variant == ButtonVariant.GHOST -> Triple(
                if (hovered) 0xFF22222C.toInt() else 0x00000000,
                if (hovered) HollowTheme.BORDER_ACTIVE else 0x00000000,
                HollowTheme.TEXT_PRIMARY
            )
            else -> Triple(
                if (hovered) 0xFF2A2A36.toInt() else 0xFF20202A.toInt(),
                if (hovered) HollowTheme.BORDER_ACTIVE else HollowTheme.BORDER,
                HollowTheme.TEXT_PRIMARY
            )
        }

        outlineRect(x, y, w, h, bg, border, 1)
        val ty = y + (h - 8) / 2
        textCentered(label, x + w / 2, ty, fg, shadow = false)

        if (enabled) {
            clickableArea(id, x, y, w, h, onClick)
        }
    }

    override fun pill(
        id: String,
        label: String,
        x: Int,
        y: Int,
        selected: Boolean,
        accentColor: Int,
        onClick: () -> Unit
    ): Int {
        val w = font.width(label) + 16
        val h = 18
        val hovered = isHovered(x, y, w, h)
        val bg = when {
            selected -> (accentColor and 0x00FFFFFF) or 0x33000000
            hovered -> HollowTheme.BG_CARD_HOVER
            else -> HollowTheme.BG_CARD
        }
        val border = if (selected) accentColor else HollowTheme.BORDER
        val fg = if (selected) accentColor else HollowTheme.TEXT_SECONDARY

        outlineRect(x, y, w, h, bg, border, 1)
        textCentered(label, x + w / 2, y + 5, fg, false)
        clickableArea(id, x, y, w, h, onClick)
        return w
    }

    override fun scrollRegion(
        id: String,
        x: Int,
        y: Int,
        w: Int,
        h: Int,
        contentHeight: Int,
        block: (scrollOffsetY: Int) -> Unit
    ) {
        val maxScroll = (contentHeight - h).coerceAtLeast(0)
        val currentOffset = (scrollOffsets[id] ?: 0).coerceIn(0, maxScroll)
        scrollOffsets[id] = currentOffset
        scrollTargets += ScrollTarget(id, UiRect(x, y, w, h), maxScroll)

        val clip = clipToScissor(UiRect(x, y, w, h))
        if (clip.w <= 0 || clip.h <= 0) return

        scissorStack.addLast(clip)
        g.enableScissor(clip.x, clip.y, clip.x + clip.w, clip.y + clip.h)
        try {
            block(currentOffset)
        } finally {
            g.disableScissor()
            scissorStack.removeLast()
        }

        if (maxScroll > 0) {
            val barX = x + w - 4
            rect(barX, y + 2, 2, h - 4, 0xFF1F1F29.toInt())
            val thumbH = ((h.toFloat() / contentHeight.toFloat()) * (h - 4)).toInt().coerceIn(18, h - 4)
            val thumbY = y + 2 + ((currentOffset.toFloat() / maxScroll.toFloat()) * (h - 4 - thumbH)).toInt()
            rect(barX, thumbY, 2, thumbH, HollowTheme.ACCENT_CYAN)
        }
    }

    override fun playerPreview3D(
        id: String,
        x: Int,
        y: Int,
        w: Int,
        h: Int,
        yawDegrees: Float,
        zoom: Float,
        poseId: String,
        slimModel: Boolean,
        activeLabels: List<String>,
        onRotateDrag: (deltaYaw: Float) -> Unit,
        onZoomScroll: (deltaZoom: Float) -> Unit
    ) {
        card(x, y, w, h, bgColor = 0xFF0B0B10.toInt(), borderColor = HollowTheme.BORDER, topAccent = HollowTheme.ACCENT_CYAN)
        dragTargets += DragPreviewTarget(id, UiRect(x, y, w, h), onRotateDrag, onZoomScroll)

        // Пьедестал под персонажем
        val pedW = (w * 0.56f).toInt()
        val pedX = x + (w - pedW) / 2
        val pedY = y + h - 34
        rect(pedX, pedY, pedW, 4, 0x3338BDF8)
        rect(pedX + 8, pedY + 4, (pedW - 16).coerceAtLeast(0), 2, 0x2238BDF8)

        val mc = Minecraft.getInstance()
        val player = mc.player
        if (player != null) {
            val scale = (min(w, h) * 0.36f * zoom).coerceIn(25f, 120f)
            val bodyRot = Quaternionf()
                .rotateZ(Math.PI.toFloat())
                .rotateY(Math.toRadians((180.0 + yawDegrees)).toFloat())
            val cameraRot = Quaternionf()
            val translation = Vector3f(0f, player.bbHeight / 2f + 0.06f, 0f)

            val prevPose = player.pose
            val targetPose = when (poseId.lowercase()) {
                "sneak" -> Pose.CROUCHING
                "sleep" -> Pose.SLEEPING
                "jump", "fly" -> Pose.FALL_FLYING
                else -> Pose.STANDING
            }

            try {
                player.pose = targetPose
                InventoryScreen.renderEntityInInventory(
                    g,
                    x + 6,
                    y + 18,
                    x + w - 6,
                    y + h - 30,
                    scale,
                    translation,
                    bodyRot,
                    cameraRot,
                    player
                )
            } catch (_: Throwable) {
                textCentered("3D превью недоступно", x + w / 2, y + h / 2, HollowTheme.ACCENT_CRIMSON)
            } finally {
                player.pose = prevPose
            }
        }

        // Инфо-бейджи сверху и подсказка снизу
        val modelText = if (slimModel) "Модель: Alex (Slim)" else "Модель: Steve"
        badge(modelText, x + 8, y + 8, 0xCC161620.toInt(), HollowTheme.ACCENT_CYAN)

        var labelY = y + 26
        for (lbl in activeLabels.take(3)) {
            badge(lbl, x + 8, labelY, 0xCC181822.toInt(), HollowTheme.ACCENT_GOLD)
            labelY += 17
        }

        textCentered("ЛКМ — вращать • Колёсико — масштаб", x + w / 2, y + h - 14, HollowTheme.TEXT_MUTED)
    }

    override fun toast(message: String, kind: ToastKind) {
        CoreHubService.showToast(message, kind)
    }
}