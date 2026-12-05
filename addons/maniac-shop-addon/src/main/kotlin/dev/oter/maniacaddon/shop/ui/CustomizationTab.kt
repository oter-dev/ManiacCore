package dev.oter.maniacaddon.shop.ui

import dev.oter.maniacaddon.shop.CosmeticSlot
import dev.oter.maniacaddon.shop.DormPose
import dev.oter.maniacaddon.shop.ShopCatalog
import dev.oter.maniacaddon.shop.ShopClientState
import dev.oter.maniaccore.api.ManiacApi
import dev.oter.maniaccore.api.ui.ButtonVariant
import dev.oter.maniaccore.api.ui.HollowTheme
import dev.oter.maniaccore.api.ui.HubTab
import dev.oter.maniaccore.api.ui.ToastKind
import dev.oter.maniaccore.api.ui.UiCanvas

class CustomizationTab : HubTab {
    override val id = "customization"
    override val title = "Кастомизация"
    override val subtitle = "Модель игрока, позы, слоты косметики и 3D-просмотр"
    override val order = 20
    override val accentColor = HollowTheme.ACCENT_CYAN

    override fun render(ui: UiCanvas) {
        val state = ShopClientState.local.value
        val x = ui.contentX
        val y = ui.contentY
        val w = ui.contentW
        val h = ui.contentH

        val gap = 10
        val leftW = (w * 0.46f).toInt().coerceAtLeast(200)
        val previewX = x + leftW + gap
        val previewW = w - leftW - gap

        // Левая панель настроек
        ui.card(x, y, leftW, h, HollowTheme.BG_SURFACE, HollowTheme.BORDER)

        var cy = y + 12
        ui.text("МОДЕЛЬ ПЕРСОНАЖА", x + 12, cy, HollowTheme.TEXT_MUTED)
        cy += 12

        val modelLabel = if (state.slimModel) "Тип: Alex (Тонкие руки)" else "Тип: Steve (Стандарт)"
        ui.button("cust:toggle_model", modelLabel, x + 12, cy, leftW - 24, 22, ButtonVariant.SECONDARY) {
            ShopClientState.requestCustomization(slimModel = !state.slimModel)
            ui.toast("Модель изменена", ToastKind.INFO)
        }
        cy += 30

        // Экипированные слоты косметики
        ui.text("НАДЕТАЯ КОСМЕТИКА", x + 12, cy, HollowTheme.TEXT_MUTED)
        cy += 12
        for (slot in CosmeticSlot.entries) {
            val equippedId = state.equippedBySlot[slot]
            val equippedItem = equippedId?.let { ShopCatalog.findById(it) }
            ui.outlineRect(x + 12, cy, leftW - 24, 22, HollowTheme.BG_CARD, HollowTheme.BORDER)
            val label = "${slot.displayName}: ${equippedItem?.name ?: "Пусто"}"
            ui.textClipped(label, x + 18, cy + 7, leftW - 88, if (equippedItem != null) HollowTheme.TEXT_PRIMARY else HollowTheme.TEXT_MUTED)
            if (equippedItem != null) {
                ui.button("cust:unequip:${slot.name}", "Снять", x + leftW - 62, cy + 2, 46, 18, ButtonVariant.DANGER) {
                    ShopClientState.requestUnequip(slot)
                }
            } else {
                ui.button("cust:shop:${slot.name}", "Магазин", x + leftW - 68, cy + 2, 52, 18, ButtonVariant.GHOST) {
                    ManiacApi.hub().openHub("shop")
                }
            }
            cy += 25
        }

        cy += 6
        ui.text("ПОЗА ПЕРСОНАЖА (${state.pose.displayName})", x + 12, cy, HollowTheme.TEXT_MUTED)
        cy += 12

        // Сетка поз (2 колонки) + нижние кнопки камеры
        val bottomControlsH = 34
        val posesAreaH = (y + h - bottomControlsH - cy).coerceAtLeast(48)
        val poses = DormPose.entries
        val cols = 2
        val poseGap = 6
        val poseW = (leftW - 24 - poseGap) / cols
        val poseH = 20
        val rows = (poses.size + cols - 1) / cols

        ui.scrollRegion("cust:poses", x + 10, cy, leftW - 20, posesAreaH, rows * (poseH + poseGap)) { scroll ->
            for ((idx, pose) in poses.withIndex()) {
                val col = idx % cols
                val row = idx / cols
                val px = x + 12 + col * (poseW + poseGap)
                val py = cy + row * (poseH + poseGap) - scroll
                val selected = state.pose == pose

                ui.button(
                    id = "cust:pose:${pose.id}",
                    label = if (selected) "► ${pose.displayName}" else pose.displayName,
                    x = px,
                    y = py,
                    w = poseW,
                    h = poseH,
                    variant = if (selected) ButtonVariant.PRIMARY else ButtonVariant.SECONDARY
                ) {
                    ShopClientState.requestCustomization(pose = pose)
                }
            }
        }

        val ctrlY = y + h - 28
        val halfBtn = (leftW - 30) / 2
        ui.button(
            "cust:autorotate",
            if (ShopClientState.autoRotate) "Вращение: ВКЛ" else "Вращение: ВЫКЛ",
            x + 12,
            ctrlY,
            halfBtn,
            20,
            if (ShopClientState.autoRotate) ButtonVariant.SUCCESS else ButtonVariant.SECONDARY
        ) {
            ShopClientState.autoRotate = !ShopClientState.autoRotate
        }
        ui.button("cust:reset_cam", "Сброс камеры", x + 18 + halfBtn, ctrlY, halfBtn, 20, ButtonVariant.SECONDARY) {
            ShopClientState.previewYaw = 25f
            ShopClientState.previewZoom = 1.0f
        }

        // Правая зона: интерактивное 3D превью персонажа
        if (ShopClientState.autoRotate) {
            ShopClientState.previewYaw = (ShopClientState.previewYaw + ui.partialTick * 0.45f) % 360f
        }

        val activeLabels = buildList {
            add("Поза: ${state.pose.displayName}")
            for ((_, id) in state.equippedBySlot) {
                ShopCatalog.findById(id)?.let { add(it.name) }
            }
        }

        ui.playerPreview3D(
            id = "cust:preview3d",
            x = previewX,
            y = y,
            w = previewW,
            h = h,
            yawDegrees = ShopClientState.previewYaw,
            zoom = ShopClientState.previewZoom,
            poseId = state.pose.id,
            slimModel = state.slimModel,
            activeLabels = activeLabels,
            onRotateDrag = { deltaYaw ->
                ShopClientState.autoRotate = false
                ShopClientState.previewYaw = (ShopClientState.previewYaw + deltaYaw) % 360f
            },
            onZoomScroll = { deltaZoom ->
                ShopClientState.previewZoom = (ShopClientState.previewZoom + deltaZoom).coerceIn(0.65f, 1.85f)
            }
        )
    }
}