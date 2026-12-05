package dev.oter.maniaccore.api.ui

import dev.oter.maniaccore.api.state.Disposable

object HollowTheme {
    const val BG_BACKDROP = 0xAA040406.toInt()
    const val BG_WINDOW = 0xFF09090B.toInt()
    const val BG_SIDEBAR = 0xFF101015.toInt()
    const val BG_SURFACE = 0xFF14141B.toInt()
    const val BG_CARD = 0xFF1B1B24.toInt()
    const val BG_CARD_HOVER = 0xFF23232E.toInt()
    const val BG_HEADER = 0xFF13131A.toInt()

    const val BORDER = 0xFF272733.toInt()
    const val BORDER_ACTIVE = 0xFF3F3F52.toInt()

    const val TEXT_PRIMARY = 0xFFF4F4F5.toInt()
    const val TEXT_SECONDARY = 0xFFA1A1AA.toInt()
    const val TEXT_MUTED = 0xFF71717A.toInt()

    const val ACCENT_CYAN = 0xFF38BDF8.toInt()
    const val ACCENT_CRIMSON = 0xFFF43F5E.toInt()
    const val ACCENT_GOLD = 0xFFFBBF24.toInt()
    const val ACCENT_EMERALD = 0xFF10B981.toInt()
    const val ACCENT_VIOLET = 0xFFA855F7.toInt()
}

enum class ButtonVariant {
    PRIMARY, SECONDARY, SUCCESS, DANGER, GHOST
}

enum class ToastKind(val accent: Int) {
    INFO(HollowTheme.ACCENT_CYAN),
    SUCCESS(HollowTheme.ACCENT_EMERALD),
    WARNING(HollowTheme.ACCENT_GOLD),
    ERROR(HollowTheme.ACCENT_CRIMSON)
}

data class UiRect(val x: Int, val y: Int, val w: Int, val h: Int) {
    fun contains(mx: Double, my: Double): Boolean =
        mx >= x && mx < x + w && my >= y && my < y + h
}

interface HubTab {
    val id: String
    val title: String
    val subtitle: String get() = ""
    val order: Int get() = 100
    val accentColor: Int get() = HollowTheme.ACCENT_CYAN
    fun badgeText(): String? = null
    fun render(ui: UiCanvas)
}

interface HubService {
    fun registerTab(tab: HubTab): Disposable
    fun unregisterTab(id: String)
    fun tabs(): List<HubTab>
    fun showToast(message: String, kind: ToastKind = ToastKind.INFO)
    fun openHub(initialTabId: String? = null)
    fun closeHub()
}

interface HudWidget {
    val id: String
    val order: Int get() = 100
    fun render(hud: HudCanvas)
}

interface HudService {
    fun registerWidget(widget: HudWidget): Disposable
    fun widgets(): List<HudWidget>
}

interface HudCanvas {
    val screenW: Int
    val screenH: Int
    fun rect(x: Int, y: Int, w: Int, h: Int, color: Int)
    fun outlineRect(x: Int, y: Int, w: Int, h: Int, fillColor: Int, borderColor: Int)
    fun text(text: String, x: Int, y: Int, color: Int, shadow: Boolean = false)
    fun textWidth(text: String): Int
    fun badge(label: String, x: Int, y: Int, bgColor: Int, textColor: Int): Int
}

interface UiCanvas {
    val contentX: Int
    val contentY: Int
    val contentW: Int
    val contentH: Int
    val mouseX: Int
    val mouseY: Int
    val partialTick: Float
    val timeSeconds: Float

    fun rect(x: Int, y: Int, w: Int, h: Int, color: Int)
    fun outlineRect(x: Int, y: Int, w: Int, h: Int, fillColor: Int, borderColor: Int, thickness: Int = 1)
    fun card(x: Int, y: Int, w: Int, h: Int, bgColor: Int = HollowTheme.BG_CARD, borderColor: Int = HollowTheme.BORDER, topAccent: Int? = null)
    fun text(text: String, x: Int, y: Int, color: Int = HollowTheme.TEXT_PRIMARY, shadow: Boolean = false)
    fun textCentered(text: String, centerX: Int, y: Int, color: Int = HollowTheme.TEXT_PRIMARY, shadow: Boolean = false)
    fun textClipped(text: String, x: Int, y: Int, maxWidth: Int, color: Int = HollowTheme.TEXT_PRIMARY)
    fun textWidth(text: String): Int
    fun badge(label: String, x: Int, y: Int, bgColor: Int, textColor: Int): Int
    fun isHovered(x: Int, y: Int, w: Int, h: Int): Boolean

    fun clickableArea(id: String, x: Int, y: Int, w: Int, h: Int, onClick: () -> Unit): Boolean

    fun button(
        id: String,
        label: String,
        x: Int,
        y: Int,
        w: Int,
        h: Int,
        variant: ButtonVariant = ButtonVariant.SECONDARY,
        enabled: Boolean = true,
        onClick: () -> Unit
    )

    fun pill(
        id: String,
        label: String,
        x: Int,
        y: Int,
        selected: Boolean,
        accentColor: Int = HollowTheme.ACCENT_CYAN,
        onClick: () -> Unit
    ): Int

    fun scrollRegion(
        id: String,
        x: Int,
        y: Int,
        w: Int,
        h: Int,
        contentHeight: Int,
        block: (scrollOffsetY: Int) -> Unit
    )

    fun playerPreview3D(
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
    )

    fun toast(message: String, kind: ToastKind = ToastKind.INFO)
}