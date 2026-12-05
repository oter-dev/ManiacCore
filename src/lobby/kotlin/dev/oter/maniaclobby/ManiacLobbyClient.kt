package dev.oter.maniaclobby

import com.google.gson.JsonObject
import dev.oter.maniaccore.api.ManiacApi
import dev.oter.maniaccore.api.game.DormRole
import dev.oter.maniaccore.api.ui.ButtonVariant
import dev.oter.maniaccore.api.ui.HollowTheme
import dev.oter.maniaccore.api.ui.HubTab
import dev.oter.maniaccore.api.ui.ToastKind
import dev.oter.maniaccore.api.ui.UiCanvas
import dev.oter.maniaccore.client.ui.CanvasUiRenderer
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.GuiGraphics
import net.minecraft.client.gui.screens.Screen
import net.minecraft.client.input.MouseButtonEvent
import net.minecraft.network.chat.Component

object ManiacLobbyClient {
    fun init() {
        ManiacApi.hubOrNull()?.registerTab(LobbySettingsTab())
    }

    fun openCompassScreen() {
        val mc = Minecraft.getInstance()
        mc.execute { mc.setScreen(SpectatorTeleportScreen()) }
    }
}

class LobbySettingsTab : HubTab {
    override val id = "lobby"
    override val title = "Лобби"
    override val subtitle = "Выбор корпуса, параметры запуска игры и развлечения в холле"
    override val order = 5
    override val accentColor = HollowTheme.ACCENT_CYAN

    private val maps = listOf("Корпус №4", "Общежитие Б", "Старое крыло")
    private var selectedMapIndex = 0

    override fun render(ui: UiCanvas) {
        val mc = Minecraft.getInstance()
        val isAdmin = mc.player?.hasPermissions(2) == true
        val match = ManiacApi.game().matchState.value

        ui.card(ui.contentX, ui.contentY, ui.contentW, 92, HollowTheme.BG_SURFACE, HollowTheme.BORDER, HollowTheme.ACCENT_CYAN)
        ui.text("ПОДГОТОВКА ИГРЫ В ЛОББИ", ui.contentX + 12, ui.contentY + 12, HollowTheme.TEXT_PRIMARY, shadow = true)
        ui.text("Текущая фаза: ${match.phase.displayName} • Карта: ${match.mapName}", ui.contentX + 12, ui.contentY + 28, HollowTheme.TEXT_SECONDARY)

        var px = ui.contentX + 12
        for ((idx, name) in maps.withIndex()) {
            px += ui.pill("lobby:map:$idx", name, px, ui.contentY + 46, selectedMapIndex == idx, HollowTheme.ACCENT_CYAN) {
                selectedMapIndex = idx
            } + 6
        }

        if (isAdmin) {
            val by = ui.contentY + 104
            ui.button("lobby:start", "Запустить фазу Подготовки", ui.contentX, by, 210, 24, ButtonVariant.SUCCESS) {
                ManiacApi.network().sendToServer(ManiacLobby.MOD_ID, "lobby_control", JsonObject().apply {
                    addProperty("action", "start_prep")
                    addProperty("map", maps[selectedMapIndex])
                })
                ui.toast("Матч переведён в Подготовку!", ToastKind.SUCCESS)
            }
            ui.button("lobby:reset", "Вернуть всех в Лобби", ui.contentX + 220, by, 190, 24, ButtonVariant.SECONDARY) {
                ManiacApi.network().sendToServer(ManiacLobby.MOD_ID, "lobby_control", JsonObject().apply {
                    addProperty("action", "to_lobby")
                })
                ui.toast("Все игроки переведены в Лобби", ToastKind.INFO)
            }
        }
    }
}

class SpectatorTeleportScreen : Screen(Component.literal("Компас умершего")) {
    private val ui = CanvasUiRenderer()

    override fun renderBackground(guiGraphics: GuiGraphics, mouseX: Int, mouseY: Int, partialTick: Float) {
        guiGraphics.fill(0, 0, width, height, 0x99040408.toInt())
    }

    override fun render(guiGraphics: GuiGraphics, mouseX: Int, mouseY: Int, partialTick: Float) {
        renderBackground(guiGraphics, mouseX, mouseY, partialTick)
        val mc = Minecraft.getInstance()
        val w = 320
        val h = 250
        val x = (width - w) / 2
        val y = (height - h) / 2

        ui.beginFrame(guiGraphics, mc.font, x + 12, y + 36, w - 24, h - 48, mouseX, mouseY, partialTick, 0f)
        ui.card(x, y, w, h, HollowTheme.BG_WINDOW, HollowTheme.BORDER, HollowTheme.ACCENT_CYAN)
        ui.text("КОМПАС УМЕРШЕГО — ТЕЛЕПОРТАЦИЯ", x + 14, y + 12, HollowTheme.TEXT_PRIMARY, shadow = true)

        val targets = ManiacApi.game().matchState.value.players.values
            .filter { it.role == DormRole.SURVIVOR || it.role == DormRole.MANIAC }

        if (targets.isEmpty()) {
            ui.text("Живых участников матча пока нет", x + 14, y + 48, HollowTheme.TEXT_MUTED)
        } else {
            ui.scrollRegion("spec:targets", x + 10, y + 34, w - 20, h - 72, targets.size * 30) { scroll ->
                var py = y + 36 - scroll
                for (p in targets) {
                    ui.button(
                        "spec:tp:${p.uuid}",
                        "${p.name} — ${p.role.displayName}",
                        x + 14, py, w - 34, 24,
                        if (p.role == DormRole.MANIAC) ButtonVariant.DANGER else ButtonVariant.PRIMARY
                    ) {
                        ManiacApi.network().sendToServer(ManiacLobby.MOD_ID, "spectator_tp", JsonObject().apply {
                            addProperty("targetUuid", p.uuid.toString())
                        })
                        onClose()
                    }
                    py += 28
                }
            }
        }

        ui.button("spec:close", "Закрыть", x + w - 94, y + h - 30, 80, 20, ButtonVariant.SECONDARY) { onClose() }
    }

    override fun mouseClicked(event: MouseButtonEvent, doubleClick: Boolean): Boolean {
        if (event.button() == 0 && ui.handleClick(event.x(), event.y())) return true
        return super.mouseClicked(event, doubleClick)
    }

    override fun mouseScrolled(mouseX: Double, mouseY: Double, scrollX: Double, scrollY: Double): Boolean {
        if (ui.handleScroll(mouseX, mouseY, scrollY)) return true
        return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY)
    }

    override fun isPauseScreen(): Boolean = false
}