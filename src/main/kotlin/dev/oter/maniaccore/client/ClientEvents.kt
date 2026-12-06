package dev.oter.maniaccore.client

import dev.oter.maniaccore.Maniaccore
import dev.oter.maniaccore.api.ManiacApi
import dev.oter.maniaccore.api.event.ClientVisualTickEvent
import dev.oter.maniaccore.api.game.DormRole
import dev.oter.maniaccore.api.particles.ClientPlayerVisualSnapshot
import dev.oter.maniaccore.client.ui.BlixHudAnimator
import dev.oter.maniaccore.client.ui.HorrorFeedbackSystem
import dev.oter.maniaccore.client.ui.HubScreen
import net.minecraft.client.Minecraft
import net.neoforged.neoforge.client.event.ClientTickEvent
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent
import kotlin.math.abs

object ClientEvents {
    private var tickCounter = 0L
    private var wasJumpDown = false
    private var lastStaminaSpendMs = 0L
    private var lastPickupClickMs = 0L

    private var lastStumbleMs = 0L
    private var wasCrawlPressed = false
    var isCrawling = false
        private set

    @Volatile
    var isExhausted: Boolean = false
        private set

    // Инерционный шлейф полосы стамины (как в Souls/хоррор-играх)
    @Volatile
    var displayTrailStamina: Float = 100f
        private set

    fun onClientTickPre(event: ClientTickEvent.Pre) {
        val mc = Minecraft.getInstance()
        val player = mc.player ?: return
        val cfg = ManiacApi.config().config.value
        val role = ManiacApi.game().matchState.value.players[player.uuid]?.role ?: DormRole.LOBBY

        if (role != DormRole.SPECTATOR && !player.isCreative && mc.screen == null) {
            // Ограничиваем активный слот хотбара первыми 5 слотами (0..4) в выживании/приключении
            if (player.inventory.selectedSlot > 4) {
                player.inventory.selectedSlot = 0
            }

            // При полном истощении запрещаем спринт и прыжки
            if (isExhausted || BlixHudAnimator.currentStamina <= 0.5f) {
                player.isSprinting = false
                mc.options.keySprint.isDown = false
                mc.options.keyJump.isDown = false
            }

            // Отслеживаем реальный прыжок и списываем большую часть стамины
            val jumpDown = mc.options.keyJump.isDown
            if (jumpDown && !wasJumpDown && player.onGround() && !player.isInWater) {
                if (BlixHudAnimator.currentStamina >= 2f) {
                    BlixHudAnimator.currentStamina = (BlixHudAnimator.currentStamina - cfg.staminaJumpCost).coerceAtLeast(0f)
                    lastStaminaSpendMs = System.currentTimeMillis()
                    if (BlixHudAnimator.currentStamina <= 0.5f) {
                        isExhausted = true
                        player.isSprinting = false
                    }
                } else {
                    mc.options.keyJump.isDown = false
                }
            }
            wasJumpDown = jumpDown
        }
    }

    fun onClientTick(event: ClientTickEvent.Post) {
        val mc = Minecraft.getInstance()
        val player = mc.player ?: return
        val cfg = ManiacApi.config().config.value
        val now = System.currentTimeMillis()

        BlixWorldOrbManager.tickClient()
        HorrorFeedbackSystem.onClientTick(event)

        if (cfg.disableOffhandSwap && mc.screen == null) {
            while (mc.options.keySwapOffhand.consumeClick()) {}
        }

        CorePromptService.tickRefresh()
        if (mc.screen == null && ManiacApi.ventsOrNull()?.isLocalPlayerInVent() != true) {
            while (KeyInputHandler.INTERACT_KEY.consumeClick()) {
                CorePromptService.currentPrompt()?.onTrigger?.invoke()
            }
        }

        while (KeyInputHandler.MENU_KEY.consumeClick()) {
            if (mc.screen == null && ManiacApi.ventsOrNull()?.isLocalPlayerInVent() != true) {
                mc.setScreen(HubScreen("home"))
            }
        }

        // Ползание на Z (пролезание в щели 1 блок!)
        val crawlDown = KeyInputHandler.CRAWL_KEY.isDown
        if (crawlDown && !wasCrawlPressed && mc.screen == null && ManiacApi.ventsOrNull()?.isLocalPlayerInVent() != true) {
            isCrawling = !isCrawling
            ManiacApi.network().sendToServer(Maniaccore.MOD_ID, "toggle_crawl", com.google.gson.JsonObject().apply {
                addProperty("crawling", isCrawling)
            })
        }
        wasCrawlPressed = crawlDown

        val role = ManiacApi.game().matchState.value.players[player.uuid]?.role ?: DormRole.LOBBY
        val maxStam = cfg.maxStamina.coerceAtLeast(10f)

        // Влияние ранения на максимальную стамину (-30%)
        val injury = ManiacApi.game().matchState.value.players[player.uuid]?.injury
        val effectiveMaxStam = if (injury == dev.oter.maniaccore.api.game.InjuryState.INJURED) maxStam * 0.7f else maxStam
        if (BlixHudAnimator.currentStamina > effectiveMaxStam) {
            BlixHudAnimator.currentStamina = effectiveMaxStam
        }

        if (role == DormRole.SPECTATOR || player.isCreative) {
            BlixHudAnimator.currentStamina = effectiveMaxStam
            displayTrailStamina = effectiveMaxStam
            isExhausted = false
        } else {
            val dt = 0.05f
            val dx = abs(player.x - player.xo)
            val dz = abs(player.z - player.zo)
            val isMoving = (dx * dx + dz * dz) > 0.0005

            if (player.isSprinting && !isExhausted && isMoving) {
                BlixHudAnimator.currentStamina = (BlixHudAnimator.currentStamina - cfg.staminaSprintDrainPerSec * dt).coerceAtLeast(0f)
                lastStaminaSpendMs = now
                if (BlixHudAnimator.currentStamina <= 0.5f) {
                    isExhausted = true
                    player.isSprinting = false
                }
            } else {
                if (isExhausted) player.isSprinting = false

                val requiredDelay = if (isExhausted) cfg.staminaExhaustedDelayMs else cfg.staminaRegenDelayMs
                if (now - lastStaminaSpendMs >= requiredDelay) {
                    val regenRate = when {
                        isExhausted -> cfg.staminaExhaustedRegenPerSec
                        isMoving -> cfg.staminaRegenWalkPerSec
                        else -> cfg.staminaRegenIdlePerSec
                    }
                    BlixHudAnimator.currentStamina = (BlixHudAnimator.currentStamina + regenRate * dt).coerceAtMost(effectiveMaxStam)
                    if (isExhausted && BlixHudAnimator.currentStamina >= effectiveMaxStam * (cfg.staminaExhaustedThreshold / 100f)) {
                        isExhausted = false
                    }
                }
            }

            // Спотыкание при истощении, если игрок продолжает жать Спринт
            if (isExhausted && mc.options.keySprint.isDown && player.onGround() && now - lastStumbleMs > 2800L) {
                if (kotlin.random.Random.nextFloat() < 0.08f) {
                    lastStumbleMs = now
                    HorrorFeedbackSystem.triggerStumble("Вы споткнулись от усталости!")
                    ManiacApi.network().sendToServer(Maniaccore.MOD_ID, "client_stumble", com.google.gson.JsonObject())
                }
            }

            // Плавный инерционный хвост на полосе стамины
            val cur = BlixHudAnimator.currentStamina
            displayTrailStamina = if (displayTrailStamina > cur) {
                (displayTrailStamina - 0.8f).coerceAtLeast(cur)
            } else {
                cur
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

    private fun tryPickupOnRightClick() {
        val now = System.currentTimeMillis()
        if (now - lastPickupClickMs < 150L) return
        val prompt = CorePromptService.currentPrompt() ?: return
        if (prompt.action == "Подобрать") {
            lastPickupClickMs = now
            prompt.onTrigger()
        }
    }

    fun onRightClickEmpty(event: PlayerInteractEvent.RightClickEmpty) {
        if (event.level.isClientSide) tryPickupOnRightClick()
    }

    fun onRightClickBlock(event: PlayerInteractEvent.RightClickBlock) {
        if (event.level.isClientSide) tryPickupOnRightClick()
    }

    fun onRightClickItem(event: PlayerInteractEvent.RightClickItem) {
        if (event.level.isClientSide) tryPickupOnRightClick()
    }
}