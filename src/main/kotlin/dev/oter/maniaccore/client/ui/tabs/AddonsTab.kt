package dev.oter.maniaccore.client.ui.tabs

import dev.oter.maniaccore.api.ManiacApi
import dev.oter.maniaccore.api.addon.AddonStatus
import dev.oter.maniaccore.api.ui.HollowTheme
import dev.oter.maniaccore.api.ui.HubTab
import dev.oter.maniaccore.api.ui.UiCanvas

class AddonsTab : HubTab {
    override val id = "addons"
    override val title = "Аддоны"
    override val subtitle = "Динамические модули ядра (maniaccore/addons/*.jar)"
    override val order = 900
    override val accentColor = HollowTheme.ACCENT_VIOLET

    override fun badgeText(): String = ManiacApi.addons().listAddons().count { it.status == AddonStatus.LOADED }.toString()

    override fun render(ui: UiCanvas) {
        val addons = ManiacApi.addons().listAddons()
        val x = ui.contentX
        val y = ui.contentY
        val w = ui.contentW
        val h = ui.contentH

        ui.card(x, y, w, h, HollowTheme.BG_SURFACE, HollowTheme.BORDER)
        ui.text("Зарегистрированные аддоны и сервисы ядра", x + 12, y + 10, HollowTheme.TEXT_PRIMARY, shadow = true)
        ui.text("Сервисы: ${ManiacApi.services.registeredTypeNames().joinToString(", ")}", x + 12, y + 24, HollowTheme.TEXT_MUTED)

        if (addons.isEmpty()) {
            ui.text("Аддоны не найдены. Поместите .jar в maniaccore/addons/", x + 12, y + 48, HollowTheme.ACCENT_GOLD)
            return
        }

        val rowH = 56
        ui.scrollRegion("addons:list", x + 10, y + 40, w - 20, h - 50, addons.size * (rowH + 6)) { scroll ->
            var ry = y + 42 - scroll
            for (info in addons) {
                val statusColor = when (info.status) {
                    AddonStatus.LOADED -> HollowTheme.ACCENT_EMERALD
                    AddonStatus.FAILED -> HollowTheme.ACCENT_CRIMSON
                    AddonStatus.SKIPPED_SIDE -> HollowTheme.ACCENT_GOLD
                    AddonStatus.UNLOADED -> HollowTheme.TEXT_MUTED
                }
                ui.card(x + 12, ry, w - 32, rowH, HollowTheme.BG_CARD, HollowTheme.BORDER, statusColor)
                ui.text("${info.descriptor.name} (${info.descriptor.id}) v${info.descriptor.version}", x + 22, ry + 9, HollowTheme.TEXT_PRIMARY)
                val bw = ui.badge(info.status.name, x + w - 120, ry + 7, 0xFF14141C.toInt(), statusColor)
                ui.text("Среда: ${info.descriptor.environment} • Источник: ${info.sourceName}", x + 22, ry + 24, HollowTheme.TEXT_SECONDARY)
                val desc = info.error ?: info.descriptor.description.ifBlank { "Автор(ы): ${info.descriptor.authors.joinToString()}" }
                ui.textClipped(desc, x + 22, ry + 38, w - 50 - bw, if (info.error != null) HollowTheme.ACCENT_CRIMSON else HollowTheme.TEXT_MUTED)
                ry += rowH + 6
            }
        }
    }
}