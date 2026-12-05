package dev.oter.maniaccore.client

import dev.oter.maniaccore.api.ManiacApi
import dev.oter.maniaccore.api.event.ClientVisualTickEvent
import dev.oter.maniaccore.api.game.DormRole
import dev.oter.maniaccore.api.particles.ClientPlayerVisualSnapshot
import dev.oter.maniaccore.client.ui.BlixHudAnimator
import dev.oter.maniaccore.client.ui.HubScreen
import net.minecraft.client.Minecraft
import net.neoforged.neoforge.client.event.ClientTickEvent
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent
import kotlin.math.abs

object ClientEvents {
    private var tickCounter = 0L

    fun onClientTick(event: ClientTickEvent.Post) {
        val mc = Minecraft.getInstance()
        val player = mc.player ?: return
        val cfg = ManiacApi.config().config.value

        // Блокируем ванильный перенос в левую руку по [F], если включено в конфиге
        if (cfg.disableOffhandSwap && mc.screen == null) {
            while (mc.options.keySwapOffhand.consumeClick()) {
                // Поглощаем событие, чтобы F не перекладывала предметы
            }
        }

        // Обновляем ближайшую подсказку [F] и срабатывание по F
        CorePromptService.tickRefresh()
        if (mc.screen == null && ManiacApi.ventsOrNull()?.isLocalPlayerInVent() != true) {
            while (KeyInputHandler.INTERACT_KEY.consumeClick()) {
                CorePromptService.currentPrompt()?.onTrigger?.invoke()
            }
        }

        // Открытие Hub по [M]
        while (KeyInputHandler.MENU_KEY.consumeClick()) {
            if (mc.screen == null && ManiacApi.ventsOrNull()?.isLocalPlayerInVent() != true) {
                mc.setScreen(HubScreen("home"))
            }
        }

        // Обновление выносливости (Stamina)
        val role = ManiacApi.game().matchState.value.players[player.uuid]?.role ?: DormRole.LOBBY
        val maxStam = cfg.maxStamina
        if (role == DormRole.SPECTATOR || role == DormRole.LOBBY) {
            BlixHudAnimator.currentStamina = maxStam
        } else {
            val deltaSec = 0.05f
            if (player.isSprinting) {
                BlixHudAnimator.currentStamina = (BlixHudAnimator.currentStamina - cfg.staminaDrainPerSec * deltaSec).coerceAtLeast(0f)
                if (BlixHudAnimator.currentStamina <= 0.5f) {
                    player.isSprinting = false
                }
            } else {
                BlixHudAnimator.currentStamina = (BlixHudAnimator.currentStamina + cfg.staminaRegenPerSec * deltaSec).coerceAtMost(maxStam)
            }
        }

        val level = mc.level ?: return
        tickCounter++

        val snapshots = level.players().map { p ->
            val dx = abs(p.x - p.xo)
            val dz = abs(p.z - p.zo)
            ClientPlayerVisualSnapshot(
                uuid = p.uuid,
                name = p.name.string,
                x = p.x,
                y = p.y,
                z = p.z,
                yaw = p.yBodyRot,
                isMoving = (dx * dx + dz * dz) > 0.0004,
                isSneaking = p.isCrouching,
                isLocal = p.uuid == player.uuid
            )
        }
        ManiacApi.events.post(ClientVisualTickEvent(tickCounter, snapshots, ClientParticleBridge))
    }

    // Позволяет подбирать предмет с пола и на ПКМ по пустому месту/блоку
    fun onRightClickEmpty(event: PlayerInteractEvent.RightClickEmpty) {
        if (!event.level.isClientSide) return
        val prompt = CorePromptService.currentPrompt() ?: return
        if (prompt.action == "Собрать") {
            prompt.onTrigger()
        }
    }
}