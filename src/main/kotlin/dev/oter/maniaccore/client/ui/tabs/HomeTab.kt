package dev.oter.maniaccore.client.ui.tabs

import dev.oter.maniaccore.api.ManiacApi
import dev.oter.maniaccore.api.game.DormRole
import dev.oter.maniaccore.api.ui.ButtonVariant
import dev.oter.maniaccore.api.ui.HollowTheme
import dev.oter.maniaccore.api.ui.HubTab
import dev.oter.maniaccore.api.ui.ToastKind
import dev.oter.maniaccore.api.ui.UiCanvas
import dev.oter.maniaccore.network.AdminActionPayload
import net.minecraft.client.Minecraft
import net.neoforged.neoforge.client.network.ClientPacketDistributor

class HomeTab : HubTab {
    override val id = "home"
    override val title = "Главная"
    override val subtitle = "Сводка матча «Маньяк в общежитии», статистика и управление"
    override val order = 0
    override val accentColor = HollowTheme.ACCENT_CYAN

    override fun render(ui: UiCanvas) {
        val mc = Minecraft.getInstance()
        val player = mc.player
        val match = ManiacApi.game().matchState.value
        val profile = ManiacApi.profiles().getLocalProfile().value
        val myRole = player?.uuid?.let { match.players[it]?.role } ?: DormRole.NONE

        val x = ui.contentX
        val y = ui.contentY
        val w = ui.contentW

        // Верхние 3 KPI карточки
        val gap = 8
        val cardW = (w - gap * 2) / 3
        val cardH = 68

        ui.card(x, y, cardW, cardH, HollowTheme.BG_CARD, HollowTheme.BORDER, match.phase.accentHex)
        ui.text("ФАЗА МАТЧА", x + 10, y + 10, HollowTheme.TEXT_MUTED)
        ui.textClipped(match.phase.displayName, x + 10, y + 24, cardW - 20, match.phase.accentHex)
        ui.text("Карта: ${match.mapName}", x + 10, y + 44, HollowTheme.TEXT_SECONDARY)

        val c2x = x + cardW + gap
        ui.card(c2x, y, cardW, cardH, HollowTheme.BG_CARD, HollowTheme.BORDER, myRole.accentHex)
        ui.text("ВАША РОЛЬ", c2x + 10, y + 10, HollowTheme.TEXT_MUTED)
        ui.textClipped(myRole.displayName, c2x + 10, y + 24, cardW - 20, myRole.accentHex)
        val survText = "Выживших: ${match.survivorsAlive}/${match.totalSurvivors}"
        ui.text(survText, c2x + 10, y + 44, HollowTheme.TEXT_SECONDARY)

        val c3x = c2x + cardW + gap
        val stats = profile?.stats
        ui.card(c3x, y, cardW, cardH, HollowTheme.BG_CARD, HollowTheme.BORDER, HollowTheme.ACCENT_GOLD)
        ui.text("СТАТИСТИКА", c3x + 10, y + 10, HollowTheme.TEXT_MUTED)
        ui.text("Игр: ${stats?.gamesPlayed ?: 0} • Побед: ${stats?.wins ?: 0}", c3x + 10, y + 26, HollowTheme.TEXT_PRIMARY)
        ui.text("Заданий: ${stats?.tasksDone ?: 0} • Поимок: ${stats?.kills ?: 0}", c3x + 10, y + 44, HollowTheme.TEXT_SECONDARY)

        // Нижняя секция: игроки в матче + быстрые действия
        val lowerY = y + cardH + 10
        val lowerH = (ui.contentH - cardH - 10).coerceAtLeast(100)
        val leftW = (w * 0.58f).toInt()
        val rightX = x + leftW + gap
        val rightW = w - leftW - gap

        ui.card(x, lowerY, leftW, lowerH, HollowTheme.BG_SURFACE, HollowTheme.BORDER)
        ui.text("Участники матча (${match.players.size})", x + 12, lowerY + 10, HollowTheme.TEXT_PRIMARY, shadow = true)

        val playerList = match.players.values.toList()
        if (playerList.isEmpty()) {
            ui.text("Матч ещё не запущен другим модом или командой /maniac game", x + 12, lowerY + 34, HollowTheme.TEXT_MUTED)
        } else {
            ui.scrollRegion("home:players", x + 8, lowerY + 28, leftW - 16, lowerH - 36, playerList.size * 24) { scroll ->
                var py = lowerY + 30 - scroll
                for (p in playerList) {
                    ui.outlineRect(x + 10, py, leftW - 24, 20, HollowTheme.BG_CARD, HollowTheme.BORDER)
                    ui.text(p.name, x + 18, py + 6, if (p.alive) HollowTheme.TEXT_PRIMARY else HollowTheme.TEXT_MUTED)
                    val status = if (p.alive) p.role.displayName else "${p.role.displayName} (выбыл)"
                    val sw = ui.textWidth(status)
                    ui.text(status, x + leftW - 22 - sw, py + 6, p.role.accentHex)
                    py += 24
                }
            }
        }

        ui.card(rightX, lowerY, rightW, lowerH, HollowTheme.BG_SURFACE, HollowTheme.BORDER)
        ui.text("Управление", rightX + 12, lowerY + 10, HollowTheme.TEXT_PRIMARY, shadow = true)

        var by = lowerY + 30
        val hasShop = ManiacApi.hub().tabs().any { it.id == "shop" }
        if (hasShop) {
            ui.button("home:open_shop", "Открыть магазин Бликсов", rightX + 12, by, rightW - 24, 22, ButtonVariant.PRIMARY) {
                ManiacApi.hub().openHub("shop")
            }
            by += 28
        }

        val isAdmin = player?.hasPermissions(2) == true
        if (isAdmin) {
            ui.text("Панель администратора:", rightX + 12, by, HollowTheme.ACCENT_GOLD)
            by += 14
            ui.button("home:adm_blix", "+100 Бликсов себе", rightX + 12, by, rightW - 24, 20, ButtonVariant.SUCCESS) {
                ClientPacketDistributor.sendToServer(AdminActionPayload(player!!.name.string, "grant_100_blix"))
                ui.toast("Запрос на выдачу +100 Бл. отправлен", ToastKind.INFO)
            }
            by += 25
            ui.button("home:adm_hunt", "Тест-фаза: Охота", rightX + 12, by, rightW - 24, 20, ButtonVariant.DANGER) {
                ClientPacketDistributor.sendToServer(AdminActionPayload(player!!.name.string, "phase_hunt"))
            }
            by += 25
            ui.button("home:adm_reset", "Сбросить матч", rightX + 12, by, rightW - 24, 20, ButtonVariant.SECONDARY) {
                ClientPacketDistributor.sendToServer(AdminActionPayload(player!!.name.string, "reset_match"))
            }
        } else {
            ui.text("Горячая клавиша меню: [M]", rightX + 12, by, HollowTheme.TEXT_MUTED)
        }
    }
}