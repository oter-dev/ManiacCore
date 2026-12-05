package dev.oter.maniacaddon.shop.ui

import dev.oter.maniacaddon.shop.CosmeticSlot
import dev.oter.maniacaddon.shop.ShopCatalog
import dev.oter.maniacaddon.shop.ShopClientState
import dev.oter.maniacaddon.shop.ShopItem
import dev.oter.maniaccore.api.ManiacApi
import dev.oter.maniaccore.api.ui.ButtonVariant
import dev.oter.maniaccore.api.ui.HollowTheme
import dev.oter.maniaccore.api.ui.HubTab
import dev.oter.maniaccore.api.ui.UiCanvas

class ShopTab : HubTab {
    override val id = "shop"
    override val title = "Магазин"
    override val subtitle = "Косметика, эффекты и стили анимаций за Бликсы"
    override val order = 10
    override val accentColor = HollowTheme.ACCENT_GOLD

    private var selectedSlotFilter: CosmeticSlot? = null
    private var onlyOwned: Boolean = false
    private var selectedItemId: String = ShopCatalog.items.first().id

    override fun badgeText(): String = "${ManiacApi.economy().localBalance.value} Бл."

    override fun render(ui: UiCanvas) {
        val state = ShopClientState.local.value
        val balance = ManiacApi.economy().localBalance.value

        val x = ui.contentX
        val y = ui.contentY
        val w = ui.contentW
        val h = ui.contentH

        // Верхняя панель фильтров
        var fx = x
        fx += ui.pill("filter:all", "Все", fx, y, selectedSlotFilter == null, HollowTheme.ACCENT_GOLD) {
            selectedSlotFilter = null
        } + 6

        for (slot in CosmeticSlot.entries) {
            fx += ui.pill("filter:${slot.name}", slot.displayName, fx, y, selectedSlotFilter == slot, HollowTheme.ACCENT_CYAN) {
                selectedSlotFilter = slot
            } + 6
        }

        ui.pill("filter:owned", "Только купленные", fx, y, onlyOwned, HollowTheme.ACCENT_EMERALD) {
            onlyOwned = !onlyOwned
        }

        // Разделение: сетка каталога слева (64%) и инспектор справа (36%)
        val bodyY = y + 26
        val bodyH = (h - 26).coerceAtLeast(120)
        val gap = 10
        val gridW = (w * 0.63f).toInt()
        val inspectorX = x + gridW + gap
        val inspectorW = w - gridW - gap

        val filtered = ShopCatalog.items.filter { item ->
            (selectedSlotFilter == null || item.slot == selectedSlotFilter) &&
                    (!onlyOwned || item.id in state.ownedIds)
        }

        ui.card(x, bodyY, gridW, bodyH, HollowTheme.BG_SURFACE, HollowTheme.BORDER)

        if (filtered.isEmpty()) {
            ui.text("В этой категории пока нет предметов", x + 14, bodyY + 18, HollowTheme.TEXT_MUTED)
        } else {
            val cols = 2
            val cardGap = 8
            val cardW = (gridW - 24 - cardGap) / cols
            val cardH = 74
            val rows = (filtered.size + cols - 1) / cols
            val totalContentH = rows * (cardH + cardGap) + 8

            ui.scrollRegion("shop:items", x + 8, bodyY + 8, gridW - 16, bodyH - 16, totalContentH) { scroll ->
                for ((idx, item) in filtered.withIndex()) {
                    val col = idx % cols
                    val row = idx / cols
                    val cx = x + 10 + col * (cardW + cardGap)
                    val cy = bodyY + 10 + row * (cardH + cardGap) - scroll

                    val isSelected = item.id == selectedItemId
                    val isOwned = item.id in state.ownedIds
                    val isEquipped = state.equippedBySlot[item.slot] == item.id
                    val hovered = ui.isHovered(cx, cy, cardW, cardH)

                    val bg = when {
                        isSelected -> 0xFF252534.toInt()
                        hovered -> HollowTheme.BG_CARD_HOVER
                        else -> HollowTheme.BG_CARD
                    }
                    val border = if (isSelected) item.rarity.colorHex else HollowTheme.BORDER

                    ui.card(cx, cy, cardW, cardH, bg, border, item.rarity.colorHex)
                    ui.textClipped(item.name, cx + 10, cy + 10, cardW - 20, HollowTheme.TEXT_PRIMARY)
                    ui.text("${item.slot.displayName} • ${item.rarity.displayName}", cx + 10, cy + 24, item.rarity.colorHex)

                    // Статус или цена внизу карточки
                    when {
                        isEquipped -> ui.badge("НАДЕТО", cx + 10, cy + 48, 0x3310B981, HollowTheme.ACCENT_EMERALD)
                        isOwned -> ui.badge("КУПЛЕНО", cx + 10, cy + 48, 0x3338BDF8, HollowTheme.ACCENT_CYAN)
                        else -> {
                            val canAfford = balance >= item.price
                            val priceColor = if (canAfford) HollowTheme.ACCENT_GOLD else HollowTheme.ACCENT_CRIMSON
                            ui.badge("${item.price} Бл.", cx + 10, cy + 48, 0xFF15151E.toInt(), priceColor)
                        }
                    }

                    ui.clickableArea("shop:select:${item.id}", cx, cy, cardW, cardH) {
                        selectedItemId = item.id
                    }
                }
            }
        }

        // Инспектор выбранного товара справа
        val selected: ShopItem = ShopCatalog.findById(selectedItemId) ?: filtered.firstOrNull() ?: ShopCatalog.items.first()
        renderInspector(ui, inspectorX, bodyY, inspectorW, bodyH, selected, balance, state.ownedIds, state.equippedBySlot)
    }

    private fun renderInspector(
        ui: UiCanvas,
        x: Int,
        y: Int,
        w: Int,
        h: Int,
        item: ShopItem,
        balance: Int,
        ownedIds: Set<String>,
        equippedBySlot: Map<CosmeticSlot, String>
    ) {
        val isOwned = item.id in ownedIds
        val isEquipped = equippedBySlot[item.slot] == item.id

        ui.card(x, y, w, h, HollowTheme.BG_SURFACE, HollowTheme.BORDER, item.rarity.colorHex)

        var cy = y + 14
        val b1 = ui.badge(item.rarity.displayName, x + 12, cy, 0xFF1E1E28.toInt(), item.rarity.colorHex)
        ui.badge(item.slot.displayName, x + 18 + b1, cy, 0xFF1E1E28.toInt(), HollowTheme.TEXT_SECONDARY)
        cy += 24

        ui.textClipped(item.name, x + 12, cy, w - 24, HollowTheme.TEXT_PRIMARY)
        cy += 18

        // Перенос описания по ширине панели
        val lines = wrapText(ui, item.description, w - 24)
        for (line in lines) {
            ui.text(line, x + 12, cy, HollowTheme.TEXT_SECONDARY)
            cy += 12
        }

        cy += 12
        ui.card(x + 12, cy, w - 24, 48, HollowTheme.BG_CARD, HollowTheme.BORDER)
        ui.text("СТОИМОСТЬ", x + 22, cy + 8, HollowTheme.TEXT_MUTED)
        ui.text(
            if (isOwned) "Уже в коллекции" else "${item.price} Бликсов",
            x + 22,
            cy + 24,
            if (isOwned) HollowTheme.ACCENT_EMERALD else HollowTheme.ACCENT_GOLD,
            shadow = true
        )

        val btnY = y + h - 64
        when {
            isEquipped -> {
                ui.button("shop:unequip", "Снять (${item.slot.displayName})", x + 12, btnY, w - 24, 24, ButtonVariant.DANGER) {
                    ShopClientState.requestUnequip(item.slot)
                }
            }
            isOwned -> {
                ui.button("shop:equip", "Надеть предмет", x + 12, btnY, w - 24, 24, ButtonVariant.SUCCESS) {
                    ShopClientState.requestEquip(item.id)
                }
            }
            else -> {
                val canAfford = balance >= item.price
                val label = if (canAfford) "Купить за ${item.price} Бл." else "Не хватает ${item.price - balance} Бл."
                ui.button("shop:buy", label, x + 12, btnY, w - 24, 24, ButtonVariant.PRIMARY, enabled = canAfford) {
                    ShopClientState.requestBuy(item.id)
                }
            }
        }

        ui.button("shop:to_custom", "Открыть 3D Кастомизацию ➔", x + 12, y + h - 34, w - 24, 22, ButtonVariant.SECONDARY) {
            ManiacApi.hub().openHub("customization")
        }
    }

    private fun wrapText(ui: UiCanvas, text: String, maxWidth: Int): List<String> {
        val words = text.split(" ")
        val lines = mutableListOf<String>()
        var current = ""
        for (word in words) {
            val candidate = if (current.isEmpty()) word else "$current $word"
            if (ui.textWidth(candidate) <= maxWidth) {
                current = candidate
            } else {
                if (current.isNotEmpty()) lines += current
                current = word
            }
        }
        if (current.isNotEmpty()) lines += current
        return lines
    }
}