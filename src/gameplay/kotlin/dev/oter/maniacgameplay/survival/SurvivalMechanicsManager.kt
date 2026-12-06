package dev.oter.maniacgameplay.survival

import com.google.gson.JsonObject
import dev.oter.maniaccore.Maniaccore
import dev.oter.maniaccore.api.ManiacApi
import dev.oter.maniaccore.api.game.DormRole
import dev.oter.maniaccore.api.game.InjuryState
import dev.oter.maniaccore.core.game.CoreMinigameBridge
import dev.oter.maniaccore.core.interact.CoreManualPickupHandler
import dev.oter.maniaccore.network.CoreNetworkHandler
import dev.oter.maniacgameplay.ManiacGameplay
import dev.oter.maniacgameplay.item.StudentIdItem
import net.minecraft.core.particles.ParticleTypes
import net.minecraft.network.chat.Component
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.ServerPlayer
import net.minecraft.sounds.SoundEvents
import net.minecraft.sounds.SoundSource
import net.minecraft.world.effect.MobEffectInstance
import net.minecraft.world.effect.MobEffects
import net.minecraft.world.entity.Pose
import net.minecraft.world.level.block.Blocks
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs

object SurvivalMechanicsManager {
    private val bleedoutTimers = ConcurrentHashMap<UUID, Int>() // seconds remaining
    private val adrenalineUsed = ConcurrentHashMap.newKeySet<UUID>()
    private val revivingTarget = ConcurrentHashMap<UUID, UUID>() // rescuer -> downedUuid
    private var tickCount = 0L

    fun initNetwork() {
        val net = ManiacApi.network()

        // Союзник начал поднимать упавшего или игрок вколол Адреналин
        net.onServer(ManiacGameplay.MOD_ID, "revive_or_adrenaline") { ctx, payload ->
            val sp = CoreNetworkHandler.currentServer?.playerList?.getPlayer(ctx.senderUuid ?: return@onServer) ?: return@onServer
            val mode = payload.get("mode")?.asString ?: return@onServer

            if (mode == "adrenaline") {
                if (bleedoutTimers.containsKey(sp.uuid) && adrenalineUsed.add(sp.uuid)) {
                    revivePlayer(sp, toInjured = true)
                    sp.addEffect(MobEffectInstance(MobEffects.SPEED, 80, 1, false, false))
                    sp.displayClientMessage(Component.literal("§eВы вкололи Адреналин и поднялись на ноги!"), true)
                }
            } else if (mode == "start_revive") {
                val targetId = runCatching { UUID.fromString(payload.get("targetUuid")?.asString) }.getOrNull() ?: return@onServer
                val target = CoreNetworkHandler.currentServer?.playerList?.getPlayer(targetId) ?: return@onServer
                if (bleedoutTimers.containsKey(targetId) && sp.distanceToSqr(target) <= 12.25) {
                    revivingTarget[sp.uuid] = targetId
                    net.sendToPlayer(sp.uuid, Maniaccore.MOD_ID, "start_skillcheck", JsonObject().apply {
                        addProperty("title", "ПОДНЯТИЕ: ${target.name.string}")
                    })
                }
            }
        }

        // Когда скилл-чек поднятия успешен -> поднимаем союзника!
        net.onServer(ManiacGameplay.MOD_ID, "skillcheck_result") { ctx, payload ->
            val spId = ctx.senderUuid ?: return@onServer
            val targetId = revivingTarget.remove(spId) ?: return@onServer
            if (payload.get("success")?.asBoolean == true) {
                val target = CoreNetworkHandler.currentServer?.playerList?.getPlayer(targetId) ?: return@onServer
                revivePlayer(target, toInjured = true)
                ManiacApi.economy().grant(spId, 30, "revive_ally")
                target.displayClientMessage(Component.literal("§aСоюзник поднял вас!"), true)
            }
        }
    }

    // Распространение шума в мире (видит Маньяк в радиусе noiseRadius!)
    fun emitNoise(level: ServerLevel, sourcePlayer: ServerPlayer?, x: Double, y: Double, z: Double, noiseRadius: Double, label: String) {
        if (noiseRadius <= 0.0) return
        val server = level.server
        val match = ManiacApi.game().matchState.value
        val rSq = noiseRadius * noiseRadius

        for (p in server.playerList.players) {
            if (p.uuid == sourcePlayer?.uuid) continue
            val role = match.players[p.uuid]?.role
            if (role == DormRole.MANIAC && p.distanceToSqr(x, y, z) <= rSq) {
                ManiacApi.network().sendToPlayer(p.uuid, Maniaccore.MOD_ID, "noise_pulse", JsonObject().apply {
                    addProperty("x", x)
                    addProperty("y", y)
                    addProperty("z", z)
                    addProperty("label", label)
                })
            }
        }
    }

    fun onIncomingDamage(event: LivingIncomingDamageEvent) {
        val victim = event.entity as? ServerPlayer ?: return
        val match = ManiacApi.game().matchState.value
        val info = match.players[victim.uuid] ?: return
        if (info.role != DormRole.SURVIVOR) return

        // Поверженный игрок получает урон только по таймеру кровотечения (или не умирает мгновенно на полу)
        if (info.injury == InjuryState.DOWNED) {
            event.setCanceled(true)
            return
        }

        // При первом ранении — переводим в INJURED и даём слышимый стон + шум
        if (info.injury == InjuryState.HEALTHY) {
            setInjury(victim, InjuryState.INJURED)
            emitNoise(victim.level(), victim, victim.x, victim.y, victim.z, 18.0, "СТОНЫ БОЛИ")
        }
    }

    fun onPlayerDeath(event: LivingDeathEvent) {
        val victim = event.entity as? ServerPlayer ?: return
        val match = ManiacApi.game().matchState.value
        val info = match.players[victim.uuid] ?: return
        if (info.role != DormRole.SURVIVOR) return

        // Если это не смерть от кровотечения (ещё не в DOWNED) -> срабатывает «Последний шанс»!
        if (info.injury != InjuryState.DOWNED) {
            event.setCanceled(true)
            victim.health = 6.0f
            bleedoutTimers[victim.uuid] = 45
            setInjury(victim, InjuryState.DOWNED, 45)
            victim.displayClientMessage(Component.literal("§cВы тяжело ранены и истекаете кровью! Зовите союзника!"), true)
            emitNoise(victim.level(), victim, victim.x, victim.y, victim.z, 26.0, "ПАДЕНИЕ ВЫЖИВШЕГО")
            return
        }

        // Окончательная смерть -> выпадает Студенческий билет
        bleedoutTimers.remove(victim.uuid)
        adrenalineUsed.remove(victim.uuid)
        val ticket = StudentIdItem.createForPlayer(victim, status = "ВЫБЫЛ")
        CoreManualPickupHandler.spawnManualStack(victim.level(), victim.x, victim.y, victim.z, ticket)

        val killer = event.source.entity as? ServerPlayer
        if (killer != null && killer.uuid != victim.uuid) {
            ManiacApi.economy().grant(killer.uuid, ManiacApi.config().config.value.blixKillReward, "maniac_kill")
        }
        ManiacApi.game().setPlayerRole(victim.uuid, victim.name.string, DormRole.SPECTATOR, alive = false)
    }

    fun tickServer() {
        val server = CoreNetworkHandler.currentServer ?: return
        val match = ManiacApi.game().matchState.value
        tickCount++

        for (p in server.playerList.players) {
            val info = match.players[p.uuid] ?: continue
            if (info.role != DormRole.SURVIVOR) continue

            // 1. Растяжка (Blocks.TRIPWIRE)
            val blockPos = p.blockPosition()
            if (p.level().getBlockState(blockPos).`is`(Blocks.TRIPWIRE) && !p.isCrouching) {
                p.level().removeBlock(blockPos, false)
                val back = p.lookAngle.multiply(-0.35, 0.0, -0.35)
                p.setDeltaMovement(back.x, 0.12, back.z)
                p.addEffect(MobEffectInstance(MobEffects.SLOWNESS, 32, 2, false, false))
                p.addEffect(MobEffectInstance(MobEffects.GLOWING, 80, 0, false, false))
                p.level().playSound(null, blockPos, SoundEvents.TRIPWIRE_CLICK_ON, SoundSource.BLOCKS, 1.0f, 0.7f)
                p.level().playSound(null, p.x, p.y, p.z, ManiacGameplay.SOUND_STUMBLE.get(), SoundSource.PLAYERS, 0.9f, 1.0f)
                emitNoise(p.level(), p, p.x, p.y, p.z, 30.0, "РАСТЯЖКА!")
                ManiacApi.network().sendToPlayer(p.uuid, Maniaccore.MOD_ID, "stumble", JsonObject().apply {
                    addProperty("reason", "Вы задели растяжку!")
                })
            }

            // 2. Разрядка и жужжание фонарика
            if (tickCount % 20L == 0L) {
                val main = p.mainHandItem
                val off = p.offhandItem
                val activeFlash = when {
                    main.`is`(ManiacGameplay.FLASHLIGHT.get()) && dev.oter.maniacgameplay.item.FlashlightItem.isOn(main) -> main
                    off.`is`(ManiacGameplay.FLASHLIGHT.get()) && dev.oter.maniacgameplay.item.FlashlightItem.isOn(off) -> off
                    else -> null
                }
                if (activeFlash != null) {
                    val nextBat = dev.oter.maniacgameplay.item.FlashlightItem.getBattery(activeFlash) - 1
                    dev.oter.maniacgameplay.item.FlashlightItem.setBattery(activeFlash, nextBat)
                    if (nextBat <= 0) {
                        dev.oter.maniacgameplay.item.FlashlightItem.setOn(activeFlash, false)
                        p.displayClientMessage(Component.literal("§cФонарик разрядился!"), true)
                    } else if (tickCount % 60L == 0L) {
                        p.level().playSound(null, p.x, p.y, p.z, ManiacGameplay.SOUND_FLASHLIGHT_HUM.get(), SoundSource.PLAYERS, 0.35f, 1.0f)
                        emitNoise(p.level(), p, p.x, p.y, p.z, 8.0, "ЖУЖЖАНИЕ ФОНАРИКА")
                    }
                }
            }

            when (info.injury) {
                InjuryState.INJURED -> {
                    // Хромота и следы крови каждые 15 тиков + стон каждые 70 тиков
                    if (tickCount % 15L == 0L) {
                        p.level().sendParticles(ParticleTypes.CRIMSON_SPORE, p.x, p.y + 0.5, p.z, 2, 0.15, 0.2, 0.15, 0.01)
                    }
                    if (tickCount % 70L == 0L) {
                        p.level().playSound(null, p.x, p.y, p.z, SoundEvents.PLAYER_HURT, SoundSource.PLAYERS, 0.5f, 0.9f)
                        emitNoise(p.level(), p, p.x, p.y, p.z, 12.0, "СТОН РАНЕНОГО")
                    }
                }
                InjuryState.DOWNED -> {
                    p.forcedPose = Pose.SWIMMING
                    p.addEffect(MobEffectInstance(MobEffects.SLOWNESS, 25, 2, false, false))
                    if (tickCount % 8L == 0L) {
                        p.level().sendParticles(ParticleTypes.CRIMSON_SPORE, p.x, p.y + 0.2, p.z, 4, 0.25, 0.05, 0.25, 0.01)
                    }
                    if (tickCount % 20L == 0L) {
                        val rem = (bleedoutTimers[p.uuid] ?: 1) - 1
                        if (rem <= 0) {
                            setInjury(p, InjuryState.DEAD, 0)
                            p.kill(p.level())
                        } else {
                            bleedoutTimers[p.uuid] = rem
                            setInjury(p, InjuryState.DOWNED, rem)
                        }
                    }
                }
                else -> {}
            }

            // Шум от движения: Shift = 0, Ходьба = 8, Бег (Спринт) = 18
            if (tickCount % 20L == 0L && !p.isCrouching) {
                val dx = abs(p.x - p.xo)
                val dz = abs(p.z - p.zo)
                if (dx * dx + dz * dz > 0.001) {
                    val radius = if (p.isSprinting) 18.0 else 8.0
                    val tag = if (p.isSprinting) "БЕГ" else "ШАГИ"
                    emitNoise(p.level(), p, p.x, p.y, p.z, radius, tag)
                }
            }
        }
    }

    private fun revivePlayer(player: ServerPlayer, toInjured: Boolean) {
        bleedoutTimers.remove(player.uuid)
        player.forcedPose = null
        player.removeEffect(MobEffects.SLOWNESS)
        player.health = if (toInjured) 10f else player.maxHealth
        setInjury(player, if (toInjured) InjuryState.INJURED else InjuryState.HEALTHY, 0)
    }

    private fun setInjury(player: ServerPlayer, state: InjuryState, bleedSec: Int = 0) {
        val bridge = ManiacApi.game() as? CoreMinigameBridge ?: return
        val cur = bridge.matchState.value
        val prev = cur.players[player.uuid] ?: return
        val updated = cur.players.toMutableMap()
        updated[player.uuid] = prev.copy(
            injury = state,
            bleedoutSeconds = bleedSec,
            adrenalineUsed = player.uuid in adrenalineUsed
        )
        bridge.applyAndSync(cur.copy(players = updated))
    }
}