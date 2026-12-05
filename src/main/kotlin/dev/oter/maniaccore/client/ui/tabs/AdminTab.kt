package dev.oter.maniaccore.client.ui.tabs

import com.google.gson.JsonObject
import dev.oter.maniaccore.Maniaccore
import dev.oter.maniaccore.api.ManiacApi
import dev.oter.maniaccore.api.game.DormRole
import dev.oter.maniaccore.api.game.MatchPhase
import dev.oter.maniaccore.api.ui.ButtonVariant
import dev.oter.maniaccore.api.ui.HollowTheme
import dev.oter.maniaccore.api.ui.HubTab
import dev.oter.maniaccore.api.ui.ToastKind
import dev.oter.maniaccore.api.ui.UiCanvas
import net.minecraft.client.Minecraft

class AdminTab : HubTab {
    override val id = "admin"
    override val title = "Админка"
    override val subtitle = "Основные конфиги ядра, роли, кики и баны (только для OP)"
    override val order = 850
    override val accentColor = HollowTheme.ACCENT_CRIMSON

    override fun render(ui: UiCanvas) {
        val mc = Minecraft.getInstance()
        val player = mc.player
        if (player == null || !player.hasPermissions(2)) {
            ui.card(ui.contentX, ui.contentY, ui.contentW, 70, HollowTheme.BG_SURFACE, HollowTheme.BORDER, HollowTheme.ACCENT_CRIMSON)
            ui.text("Доступ запрещён: требуются права администратора (OP level 2)", ui.contentX + 14, ui.contentY + 26, HollowTheme.ACCENT_CRIMSON)
            return
        }

        val cfg = ManiacApi.config().config.value
        val x = ui.contentX
        val y = ui.contentY
        val w = ui.contentW
        val h = ui.contentH
        val gap = 10
        val leftW = (w * 0.48f).toInt()
        val rightX = x + leftW + gap
        val rightW = w - leftW - gap

        // Левая колонка: Редактор конфига
        ui.card(x, y, leftW, h, HollowTheme.BG_SURFACE, HollowTheme.BORDER, HollowTheme.ACCENT_GOLD)
        ui.text("ОСНОВНЫЕ НАСТРОЙКИ (КОНФИГ)", x + 12, y + 12, HollowTheme.TEXT_PRIMARY, shadow = true)

        var cy = y + 32
        ui.button(
            "adm:offhand",
            "Блокировать [F] вторую руку: ${if (cfg.disableOffhandSwap) "ДА" else "НЕТ"}",
            x + 12, cy, leftW - 24, 22,
            if (cfg.disableOffhandSwap) ButtonVariant.SUCCESS else ButtonVariant.SECONDARY
        ) {
            sendConfigPatch { addProperty("disableOffhandSwap", !cfg.disableOffhandSwap) }
            ui.toast("Настройка клавиши [F] обновлена", ToastKind.INFO)
        }
        cy += 27

        ui.button(
            "adm:vent_op",
            "Админам разрешена вентиляция: ${if (cfg.ventAdminCanUse) "ДА" else "НЕТ"}",
            x + 12, cy, leftW - 24, 22,
            if (cfg.ventAdminCanUse) ButtonVariant.SUCCESS else ButtonVariant.SECONDARY
        ) {
            sendConfigPatch { addProperty("ventAdminCanUse", !cfg.ventAdminCanUse) }
        }
        cy += 30

        cy = drawNumericRow(ui, "adm:stamina", "Макс. стамина: ${cfg.maxStamina.toInt()}", x + 12, cy, leftW - 24,
            onMinus = { sendConfigPatch { addProperty("maxStamina", (cfg.maxStamina - 20f).coerceAtLeast(40f)) } },
            onPlus = { sendConfigPatch { addProperty("maxStamina", (cfg.maxStamina + 20f).coerceAtMost(300f)) } }
        )

        cy = drawNumericRow(ui, "adm:hunt", "Длительность охоты: ${cfg.huntSeconds}с", x + 12, cy, leftW - 24,
            onMinus = { sendConfigPatch { addProperty("huntSeconds", (cfg.huntSeconds - 30).coerceAtLeast(30)) } },
            onPlus = { sendConfigPatch { addProperty("huntSeconds", (cfg.huntSeconds + 30).coerceAtMost(1200)) } }
        )

        cy = drawNumericRow(ui, "adm:reward", "Награда за задание: ${cfg.blixTaskReward} Бл.", x + 12, cy, leftW - 24,
            onMinus = { sendConfigPatch { addProperty("blixTaskReward", (cfg.blixTaskReward - 5).coerceAtLeast(0)) } },
            onPlus = { sendConfigPatch { addProperty("blixTaskReward", (cfg.blixTaskReward + 5).coerceAtMost(500)) } }
        )

        cy += 6
        ui.text("БЫСТРАЯ СМЕНА ФАЗЫ:", x + 12, cy, HollowTheme.TEXT_MUTED)
        cy += 14
        val phaseW = (leftW - 30) / 2
        ui.button("adm:ph_lobby", "Лобби", x + 12, cy, phaseW, 20, ButtonVariant.PRIMARY) {
            sendPlayerAction(player.name.string, "set_phase", MatchPhase.LOBBY.name)
        }
        ui.button("adm:ph_hunt", "Охота", x + 18 + phaseW, cy, phaseW, 20, ButtonVariant.DANGER) {
            sendPlayerAction(player.name.string, "set_phase", MatchPhase.HUNT.name)
        }

        // Правая колонка: Игроки онлайн (Роли / Кик / Бан)
        ui.card(rightX, y, rightW, h, HollowTheme.BG_SURFACE, HollowTheme.BORDER, HollowTheme.ACCENT_CRIMSON)
        ui.text("ИГРОКИ НА СЕРВЕРЕ", rightX + 12, y + 12, HollowTheme.TEXT_PRIMARY, shadow = true)

        val online = mc.connection?.onlinePlayers?.toList().orEmpty()
        val matchPlayers = ManiacApi.game().matchState.value.players

        ui.scrollRegion("adm:players", rightX + 8, y + 30, rightW - 16, h - 40, online.size * 58) { scroll ->
            var py = y + 32 - scroll
            for (info in online) {
                val pName = info.profile.name
                val pRole = matchPlayers[info.profile.id]?.role ?: DormRole.LOBBY

                ui.card(rightX + 10, py, rightW - 28, 52, HollowTheme.BG_CARD, HollowTheme.BORDER, pRole.accentHex)
                ui.text("$pName  [${pRole.displayName}]", rightX + 18, py + 7, HollowTheme.TEXT_PRIMARY)

                val bw = 54
                var bx = rightX + 18
                val by = py + 24
                ui.button("adm:r_maniac:$pName", "Маньяк", bx, by, bw, 20, ButtonVariant.DANGER) {
                    sendPlayerAction(pName, "set_role", DormRole.MANIAC.name)
                }
                bx += bw + 4
                ui.button("adm:r_surv:$pName", "Выжив.", bx, by, bw, 20, ButtonVariant.SUCCESS) {
                    sendPlayerAction(pName, "set_role", DormRole.SURVIVOR.name)
                }
                bx += bw + 4
                ui.button("adm:r_spec:$pName", "Набл.", bx, by, 44, 20, ButtonVariant.SECONDARY) {
                    sendPlayerAction(pName, "set_role", DormRole.SPECTATOR.name)
                }
                bx += 48
                ui.button("adm:ban:$pName", "Бан", bx, by, 38, 20, ButtonVariant.DANGER) {
                    sendPlayerAction(pName, "ban", "Забанен через AdminPanel")
                    ui.toast("Игрок $pName забанен", ToastKind.WARNING)
                }
                py += 58
            }
        }
    }

    private fun drawNumericRow(
        ui: UiCanvas,
        id: String,
        label: String,
        x: Int,
        y: Int,
        w: Int,
        onMinus: () -> Unit,
        onPlus: () -> Unit
    ): Int {
        ui.outlineRect(x, y, w, 22, HollowTheme.BG_CARD, HollowTheme.BORDER)
        ui.textClipped(label, x + 8, y + 7, w - 58, HollowTheme.TEXT_PRIMARY)
        ui.button("$id:m", "-", x + w - 46, y + 2, 20, 18, ButtonVariant.SECONDARY, onClick = onMinus)
        ui.button("$id:p", "+", x + w - 24, y + 2, 20, 18, ButtonVariant.SECONDARY, onClick = onPlus)
        return y + 27
    }

    private fun sendConfigPatch(build: JsonObject.() -> Unit) {
        ManiacApi.network().sendToServer(Maniaccore.MOD_ID, "admin_update_config", JsonObject().apply(build))
    }

    private fun sendPlayerAction(targetName: String, action: String, arg: String) {
        ManiacApi.network().sendToServer(Maniaccore.MOD_ID, "admin_player_action", JsonObject().apply {
            addProperty("targetName", targetName)
            addProperty("action", action)
            addProperty("arg", arg)
        })
    }
}