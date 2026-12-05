package dev.oter.maniacgameplay.client

import com.google.gson.JsonObject
import dev.oter.maniaccore.api.ManiacApi
import dev.oter.maniaccore.api.game.DormRole
import dev.oter.maniaccore.api.interact.PromptInfo
import dev.oter.maniaccore.api.interact.VentStateService
import dev.oter.maniaccore.api.ui.ButtonVariant
import dev.oter.maniaccore.api.ui.HollowTheme
import dev.oter.maniaccore.client.KeyInputHandler
import dev.oter.maniaccore.client.ui.CanvasUiRenderer
import dev.oter.maniacgameplay.ManiacGameplay
import dev.oter.maniacgameplay.vent.VentNetworkManager
import dev.oter.maniacgameplay.vent.VentNode
import net.minecraft.client.DeltaTracker
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.GuiGraphics
import net.minecraft.client.gui.screens.Screen
import net.minecraft.client.input.MouseButtonEvent
import net.minecraft.network.chat.Component
import net.minecraft.resources.ResourceLocation
import net.minecraft.world.phys.BlockHitResult
import net.minecraft.world.phys.HitResult
import net.neoforged.bus.api.IEventBus
import net.neoforged.neoforge.client.event.ClientTickEvent
import net.neoforged.neoforge.client.event.RegisterGuiLayersEvent
import net.neoforged.neoforge.client.event.ViewportEvent
import net.neoforged.neoforge.common.NeoForge
import java.util.UUID

object VentClientSystem : VentStateService {
    private val VENT_LAYER_ID = ResourceLocation.fromNamespaceAndPath(ManiacGameplay.MOD_ID, "vent_overlay")

    var allVents: List<VentNode> = emptyList()
        private set
    var inVent: Boolean = false
        private set
    var currentVent: VentNode? = null
        private set

    private var baseYaw: Float = 0f
    private var peekYawOffset: Float = 0f
    private var peekPitchOffset: Float = 0f
    private var wasTabDown = false
    private var wasSpaceDown = false

    fun init(modEventBus: IEventBus) {
        ManiacApi.services.register<VentStateService>(this)

        modEventBus.addListener(::registerGuiLayer)
        NeoForge.EVENT_BUS.addListener(::onClientTick)
        NeoForge.EVENT_BUS.addListener(::onCameraAngles)

        ManiacApi.promptsOrNull()?.registerProvider("gameplay:vent", 20) {
            if (inVent) return@registerProvider null
            val mc = Minecraft.getInstance()
            val player = mc.player ?: return@registerProvider null
            val level = mc.level ?: return@registerProvider null

            val role = ManiacApi.game().matchState.value.players[player.uuid]?.role
            val cfg = ManiacApi.config().config.value
            val allowed = role == DormRole.MANIAC || (cfg.ventAdminCanUse && player.hasPermissions(2) && role != DormRole.SPECTATOR)
            if (!allowed) return@registerProvider null

            val hit = mc.hitResult
            if (hit !is BlockHitResult || hit.type != HitResult.Type.BLOCK) return@registerProvider null
            val state = level.getBlockState(hit.blockPos)
            if (!state.`is`(ManiacGameplay.VENT_BLOCK.get())) return@registerProvider null
            if (player.distanceToSqr(hit.blockPos.x + 0.5, hit.blockPos.y + 0.5, hit.blockPos.z + 0.5) > 12.25) {
                return@registerProvider null
            }

            val keyName = KeyInputHandler.INTERACT_KEY.translatedKeyMessage.string.uppercase()
            PromptInfo(
                keyLabel = keyName,
                subject = "Вентиляция",
                action = "Залезть",
                accentColor = HollowTheme.ACCENT_CRIMSON
            ) {
                ManiacApi.network().sendToServer(ManiacGameplay.MOD_ID, "vent_enter_pos", JsonObject().apply {
                    addProperty("x", hit.blockPos.x)
                    addProperty("y", hit.blockPos.y)
                    addProperty("z", hit.blockPos.z)
                })
            }
        }

        ManiacApi.network().onClient(ManiacGameplay.MOD_ID, "vents_sync") { _, payload ->
            allVents = decodeVents(payload)
        }

        ManiacApi.network().onClient(ManiacGameplay.MOD_ID, "vent_state") { _, payload ->
            allVents = decodeVents(payload)
            inVent = payload.get("inVent")?.asBoolean ?: false
            val vid = payload.get("currentVentId")?.asString
            currentVent = allVents.firstOrNull { it.id == vid }
            val openMenu = payload.get("openMenu")?.asBoolean ?: false

            if (inVent && currentVent != null) {
                baseYaw = currentVent!!.facing.toYRot()
                peekYawOffset = 0f
                peekPitchOffset = 0f
                if (openMenu) {
                    Minecraft.getInstance().execute {
                        Minecraft.getInstance().setScreen(VentMenuScreen())
                    }
                }
            } else if (!inVent) {
                Minecraft.getInstance().execute {
                    val mc = Minecraft.getInstance()
                    if (mc.screen is VentMenuScreen) mc.setScreen(null)
                }
            }
        }
    }

    override fun isPlayerInVent(playerId: UUID): Boolean =
        if (Minecraft.getInstance().player?.uuid == playerId) inVent else false

    override fun isLocalPlayerInVent(): Boolean = inVent

    fun requestTravel(ventId: String) {
        ManiacApi.network().sendToServer(ManiacGameplay.MOD_ID, "vent_travel", JsonObject().apply {
            addProperty("ventId", ventId)
        })
    }

    fun requestExit() {
        ManiacApi.network().sendToServer(ManiacGameplay.MOD_ID, "vent_exit", JsonObject())
    }

    private fun onClientTick(event: ClientTickEvent.Post) {
        val mc = Minecraft.getInstance()
        val player = mc.player ?: return
        if (!inVent) return

        while (mc.options.keyInventory.consumeClick()) {}

        if (mc.screen == null) {
            player.setDeltaMovement(0.0, 0.0, 0.0)
            val cfg = ManiacApi.config().config.value
            val maxYaw = cfg.ventPeekMaxYaw
            val maxPitch = cfg.ventPeekMaxPitch

            if (mc.options.keyLeft.isDown) peekYawOffset = (peekYawOffset - 1.6f).coerceIn(-maxYaw, maxYaw)
            if (mc.options.keyRight.isDown) peekYawOffset = (peekYawOffset + 1.6f).coerceIn(-maxYaw, maxYaw)
            if (mc.options.keyUp.isDown) peekPitchOffset = (peekPitchOffset - 1.2f).coerceIn(-maxPitch, maxPitch)
            if (mc.options.keyDown.isDown) peekPitchOffset = (peekPitchOffset + 1.2f).coerceIn(-maxPitch, maxPitch)

            // Меню вентиляций открывается по клавише TAB (список игроков)
            val tabDown = mc.options.keyPlayerList.isDown
            if (tabDown && !wasTabDown) {
                mc.setScreen(VentMenuScreen())
            }
            wasTabDown = tabDown

            // Вылезти наружу по нажатию на ПРОБЕЛ (прыжок)
            val spaceDown = mc.options.keyJump.isDown
            if (spaceDown && !wasSpaceDown) {
                requestExit()
            }
            wasSpaceDown = spaceDown
        }
    }

    private fun onCameraAngles(event: ViewportEvent.ComputeCameraAngles) {
        if (!inVent) return
        event.yaw = baseYaw + peekYawOffset
        event.pitch = peekPitchOffset
        event.roll = 0f
    }

    private fun registerGuiLayer(event: RegisterGuiLayersEvent) {
        event.registerAboveAll(VENT_LAYER_ID, ::renderVentOverlay)
    }

    private fun renderVentOverlay(guiGraphics: GuiGraphics, deltaTracker: DeltaTracker) {
        if (!inVent) return
        val mc = Minecraft.getInstance()
        val sw = mc.window.guiScaledWidth
        val sh = mc.window.guiScaledHeight
        val font = mc.font

        guiGraphics.fill(0, 0, sw, 26, 0xEC040406.toInt())
        guiGraphics.fill(0, sh - 36, sw, sh, 0xEC040406.toInt())
        guiGraphics.fill(0, 0, 38, sh, 0xDD040406.toInt())
        guiGraphics.fill(sw - 38, 0, sw, sh, 0xDD040406.toInt())

        val barCount = 5
        val step = sh / (barCount + 1)
        for (i in 1..barCount) {
            val by = i * step
            guiGraphics.fill(0, by - 5, sw, by + 5, 0x99111116.toInt())
            guiGraphics.fill(0, by - 6, sw, by - 5, 0xCC2C2C36.toInt())
            guiGraphics.fill(0, by + 5, sw, by + 6, 0xCC060608.toInt())
        }

        val cur = currentVent
        if (cur != null && mc.screen == null) {
            val title = "ВЕНТИЛЯЦИЯ: ${cur.building} • ${cur.floor} • ${cur.room}"
            val tw = font.width(title) + 20
            val tx = (sw - tw) / 2
            guiGraphics.fill(tx, 6, tx + tw, 22, 0xDD09090D.toInt())
            guiGraphics.drawString(font, title, tx + 10, 10, HollowTheme.ACCENT_CRIMSON, true)
        }

        if (mc.screen == null) {
            val leftText = "← [TAB] Меню вентиляций"
            val lw = font.width(leftText) + 20
            guiGraphics.fill(12, sh - 30, 12 + lw, sh - 8, 0xEE121218.toInt())
            guiGraphics.fill(12, sh - 30, 15, sh - 8, HollowTheme.ACCENT_CYAN)
            guiGraphics.drawString(font, leftText, 22, sh - 23, HollowTheme.TEXT_PRIMARY, true)

            val centerText = "[ПРОБЕЛ] Вылезти из вентиляции"
            val cw = font.width(centerText) + 24
            val cx = (sw - cw) / 2
            guiGraphics.fill(cx, sh - 30, cx + cw, sh - 8, 0xEE180D11.toInt())
            guiGraphics.fill(cx, sh - 30, cx + cw, sh - 28, HollowTheme.ACCENT_CRIMSON)
            guiGraphics.drawString(font, centerText, cx + 12, sh - 23, HollowTheme.TEXT_PRIMARY, true)
        }
    }

    private fun decodeVents(obj: JsonObject): List<VentNode> {
        val arr = obj.getAsJsonArray("vents") ?: return emptyList()
        return arr.mapNotNull { el ->
            runCatching { VentNetworkManager.decodeNode(el.asJsonObject) }.getOrNull()
        }
    }
}

class VentMenuScreen : Screen(Component.literal("Сеть вентиляции")) {
    private val ui = CanvasUiRenderer()
    private var selectedBuilding: String? = null
    private var selectedFloor: String? = null

    override fun renderBackground(guiGraphics: GuiGraphics, mouseX: Int, mouseY: Int, partialTick: Float) {
        guiGraphics.fill(0, 0, width, height, 0xAA050507.toInt())
    }

    override fun render(guiGraphics: GuiGraphics, mouseX: Int, mouseY: Int, partialTick: Float) {
        renderBackground(guiGraphics, mouseX, mouseY, partialTick)
        val mc = Minecraft.getInstance()
        val vents = VentClientSystem.allVents

        val w = (width - 80).coerceIn(380, 620)
        val h = (height - 60).coerceIn(240, 380)
        val x = (width - w) / 2
        val y = (height - h) / 2

        ui.beginFrame(guiGraphics, mc.font, x + 12, y + 38, w - 24, h - 80, mouseX, mouseY, partialTick, 0f)
        ui.card(x, y, w, h, HollowTheme.BG_WINDOW, HollowTheme.BORDER, HollowTheme.ACCENT_CRIMSON)
        ui.text("СЕТЬ ВЕНТИЛЯЦИИ ОБЩЕЖИТИЯ", x + 14, y + 12, HollowTheme.TEXT_PRIMARY, shadow = true)

        val buildings = vents.map { it.building }.distinct().sorted()
        if (selectedBuilding !in buildings) selectedBuilding = buildings.firstOrNull()

        val floors = vents.filter { it.building == selectedBuilding }.map { it.floor }.distinct().sorted()
        if (selectedFloor !in floors) selectedFloor = floors.firstOrNull()

        val rooms = vents.filter { it.building == selectedBuilding && it.floor == selectedFloor }

        val colGap = 8
        val col1W = (w - 32 - colGap * 2) / 4
        val col2W = col1W
        val col3W = (w - 32 - colGap * 2) - col1W - col2W
        val listY = y + 36
        val listH = h - 84

        ui.card(x + 12, listY, col1W, listH, HollowTheme.BG_SURFACE, HollowTheme.BORDER)
        ui.text("КОРПУС", x + 20, listY + 8, HollowTheme.TEXT_MUTED)
        var by = listY + 24
        for (b in buildings) {
            ui.button("vb:$b", b, x + 18, by, col1W - 12, 22, if (b == selectedBuilding) ButtonVariant.PRIMARY else ButtonVariant.SECONDARY) {
                selectedBuilding = b
                selectedFloor = null
            }
            by += 26
        }

        val c2x = x + 12 + col1W + colGap
        ui.card(c2x, listY, col2W, listH, HollowTheme.BG_SURFACE, HollowTheme.BORDER)
        ui.text("ЭТАЖ", c2x + 8, listY + 8, HollowTheme.TEXT_MUTED)
        var fy = listY + 24
        for (f in floors) {
            ui.button("vf:$f", f, c2x + 6, fy, col2W - 12, 22, if (f == selectedFloor) ButtonVariant.PRIMARY else ButtonVariant.SECONDARY) {
                selectedFloor = f
            }
            fy += 26
        }

        val c3x = c2x + col2W + colGap
        ui.card(c3x, listY, col3W, listH, HollowTheme.BG_SURFACE, HollowTheme.BORDER)
        ui.text("ТОЧКИ ВЕНТИЛЯЦИИ", c3x + 10, listY + 8, HollowTheme.TEXT_MUTED)
        ui.scrollRegion("vent:rooms", c3x + 6, listY + 22, col3W - 12, listH - 28, rooms.size * 30) { scroll ->
            var ry = listY + 24 - scroll
            for (v in rooms) {
                val isCurrent = VentClientSystem.currentVent?.id == v.id
                ui.button(
                    "vr:${v.id}",
                    if (isCurrent) "► ${v.room} (Вы здесь)" else v.room,
                    c3x + 8, ry, col3W - 22, 24,
                    if (isCurrent) ButtonVariant.SUCCESS else ButtonVariant.SECONDARY
                ) {
                    VentClientSystem.requestTravel(v.id)
                    onClose()
                }
                ry += 28
            }
        }

        val btnY = y + h - 34
        ui.button("vent:peek", "Смотреть сквозь решётку", x + 12, btnY, 175, 22, ButtonVariant.PRIMARY) {
            onClose()
        }
        ui.button("vent:exit", "[ПРОБЕЛ] Вылезти наружу", x + w - 187, btnY, 175, 22, ButtonVariant.DANGER) {
            VentClientSystem.requestExit()
            onClose()
        }
    }

    override fun mouseClicked(event: MouseButtonEvent, doubleClick: Boolean): Boolean {
        if (event.button() == 0 && ui.handleClick(event.x(), event.y())) return true
        return super.mouseClicked(event, doubleClick)
    }

    override fun mouseScrolled(mouseX: Double, mouseY: Double, scrollX: Double, scrollY: Double): Boolean {
        if (ui.handleScroll(mouseX, mouseY, scrollY)) return true
        return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY)
    }

    override fun shouldCloseOnEsc(): Boolean = true
    override fun isPauseScreen(): Boolean = false
}