package dev.oter.maniaccore.core.interact

import com.google.gson.JsonObject
import dev.oter.maniaccore.Maniaccore
import dev.oter.maniaccore.api.ManiacApi
import dev.oter.maniaccore.api.event.PlayerJoinedServerEvent
import dev.oter.maniaccore.api.game.DormRole
import dev.oter.maniaccore.api.game.MatchPhase
import dev.oter.maniaccore.core.config.JsonCoreConfigService
import dev.oter.maniaccore.network.CoreNetworkHandler
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.network.chat.Component
import net.minecraft.resources.ResourceLocation
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.ServerPlayer
import net.minecraft.sounds.SoundEvents
import net.minecraft.sounds.SoundSource
import net.minecraft.world.effect.MobEffectInstance
import net.minecraft.world.effect.MobEffects
import net.minecraft.world.entity.Display
import net.minecraft.world.entity.EntityType
import net.minecraft.world.entity.Pose
import net.minecraft.world.item.ItemStack
import kotlin.random.Random

object CoreManualPickupHandler {
    fun spawnManualItem(player: ServerPlayer, itemId: String, count: Int): Boolean {
        val rl = ResourceLocation.tryParse(itemId) ?: return false
        val item = BuiltInRegistries.ITEM.getValue(rl)
        val stack = ItemStack(item, count.coerceIn(1, 64))
        if (stack.isEmpty) return false
        return spawnManualStack(player.level(), player.x, player.y, player.z, stack)
    }

    fun spawnManualStack(level: ServerLevel, x: Double, y: Double, z: Double, rawStack: ItemStack): Boolean {
        if (rawStack.isEmpty) return false
        val stack = rawStack.copy().apply {
            set(Maniaccore.MANUAL_LOOT.get(), true)
        }

        val display = Display.ItemDisplay(EntityType.ITEM_DISPLAY, level)
        display.setPos(x, y + 0.03, z)
        display.yRot = Random.nextFloat() * 360f
        display.getSlot(0)?.set(stack)
        level.addFreshEntity(display)

        // Поворот по X на 90 градусов (лежит плашмя на полу)
        val server = level.server
        val cmd = "data merge entity ${display.stringUUID} {transformation:{left_rotation:[0.7071068f,0f,0f,0.7071068f],right_rotation:[0f,0f,0f,1f],translation:[0f,0.02f,0f],scale:[0.58f,0.58f,0.58f]}}"
        server.commands.performPrefixedCommand(server.createCommandSourceStack().withSuppressedOutput(), cmd)
        return true
    }

    fun registerNetwork(configService: JsonCoreConfigService) {
        val net = ManiacApi.network()

        ManiacApi.events.subscribe<PlayerJoinedServerEvent> { event ->
            configService.syncToPlayer(event.playerId)
        }

        net.onServer(Maniaccore.MOD_ID, "pickup_item") { ctx, payload ->
            val playerId = ctx.senderUuid ?: return@onServer
            val server = CoreNetworkHandler.currentServer ?: return@onServer
            val player = server.playerList.getPlayer(playerId) ?: return@onServer

            val role = ManiacApi.game().matchState.value.players[playerId]?.role
            if (role == DormRole.SPECTATOR) return@onServer

            val entityId = payload.get("entityId")?.asInt ?: return@onServer
            val entity = player.level().getEntity(entityId) as? Display.ItemDisplay ?: return@onServer
            if (!entity.isAlive || entity.distanceToSqr(player) > 20.25) return@onServer

            val maxSlot = if (player.isCreative) 8 else 4
            val selectedSlot = player.inventory.selectedSlot.coerceIn(0, maxSlot)
            val currentInHand = player.inventory.getItem(selectedSlot)
            if (!currentInHand.isEmpty) {
                player.displayClientMessage(Component.literal("§cРука занята! Освободите текущий слот."), true)
                return@onServer
            }

            val raw = entity.getSlot(0)?.get() ?: return@onServer
            if (raw.isEmpty || raw.get(Maniaccore.MANUAL_LOOT.get()) != true) return@onServer

            val giveStack = raw.copy().apply { remove(Maniaccore.MANUAL_LOOT.get()) }
            player.inventory.setItem(selectedSlot, giveStack)

            val pickupSound = BuiltInRegistries.SOUND_EVENT
                .getOptional(ResourceLocation.fromNamespaceAndPath("maniacgameplay", "pickup_item"))
                .orElse(SoundEvents.ITEM_PICKUP)
            player.level().playSound(
                null, player.x, player.y, player.z,
                pickupSound, SoundSource.PLAYERS, 0.9f, 1.0f
            )
            entity.discard()
        }

        net.onServer(Maniaccore.MOD_ID, "toggle_crawl") { ctx, payload ->
            val sp = CoreNetworkHandler.currentServer?.playerList?.getPlayer(ctx.senderUuid ?: return@onServer) ?: return@onServer
            val crawling = payload.get("crawling")?.asBoolean ?: false
            if (crawling) {
                sp.forcedPose = Pose.SWIMMING
                sp.addEffect(MobEffectInstance(MobEffects.SLOWNESS, 999999, 1, false, false))
            } else {
                sp.forcedPose = null
                sp.removeEffect(MobEffects.SLOWNESS)
            }
        }

        net.onServer(Maniaccore.MOD_ID, "client_stumble") { ctx, _ ->
            val sp = CoreNetworkHandler.currentServer?.playerList?.getPlayer(ctx.senderUuid ?: return@onServer) ?: return@onServer
            sp.setDeltaMovement(0.0, sp.deltaMovement.y, 0.0)
            sp.addEffect(MobEffectInstance(MobEffects.SLOWNESS, 30, 2, false, false))
            val sound = BuiltInRegistries.SOUND_EVENT.getOptional(ResourceLocation.fromNamespaceAndPath("maniacgameplay", "stumble"))
                .orElse(SoundEvents.PLAYER_SMALL_FALL)
            sp.level().playSound(null, sp.x, sp.y, sp.z, sound, SoundSource.PLAYERS, 0.9f, 0.9f)
        }

        net.onServer(Maniaccore.MOD_ID, "admin_update_config") { ctx, payload ->
            if (!ctx.hasAdminPermission) return@onServer
            configService.updateConfig { cur ->
                cur.copy(
                    disableOffhandSwap = payload.get("disableOffhandSwap")?.asBoolean ?: cur.disableOffhandSwap,
                    ventAdminCanUse = payload.get("ventAdminCanUse")?.asBoolean ?: cur.ventAdminCanUse,
                    ventPeekMaxYaw = payload.get("ventPeekMaxYaw")?.asFloat ?: cur.ventPeekMaxYaw,
                    ventPeekMaxPitch = payload.get("ventPeekMaxPitch")?.asFloat ?: cur.ventPeekMaxPitch,
                    maxStamina = payload.get("maxStamina")?.asFloat ?: cur.maxStamina,
                    blixTaskReward = payload.get("blixTaskReward")?.asInt ?: cur.blixTaskReward,
                    huntSeconds = payload.get("huntSeconds")?.asInt ?: cur.huntSeconds
                )
            }
        }

        net.onServer(Maniaccore.MOD_ID, "admin_player_action") { ctx, payload ->
            if (!ctx.hasAdminPermission) return@onServer
            val server = CoreNetworkHandler.currentServer ?: return@onServer
            val targetName = payload.get("targetName")?.asString ?: return@onServer
            val action = payload.get("action")?.asString ?: return@onServer
            val arg = payload.get("arg")?.asString ?: ""

            val target = server.playerList.getPlayerByName(targetName)
            when (action) {
                "kick" -> target?.connection?.disconnect(Component.literal("Кикнут администратором: ${arg.ifBlank { "Нарушение правил" }}"))
                "ban" -> {
                    val reason = arg.ifBlank { "Забанен администратором ManiacCore" }
                    server.commands.performPrefixedCommand(server.createCommandSourceStack(), "ban $targetName $reason")
                }
                "grant_blix" -> {
                    val amt = arg.toIntOrNull() ?: 100
                    if (target != null) ManiacApi.economy().grant(target.uuid, amt, "admin_tab")
                }
                "set_role" -> {
                    val role = runCatching { DormRole.valueOf(arg.uppercase()) }.getOrNull() ?: return@onServer
                    if (target != null) {
                        ManiacApi.game().setPlayerRole(target.uuid, target.name.string, role, alive = role != DormRole.SPECTATOR)
                    }
                }
                "set_phase" -> {
                    val phase = runCatching { MatchPhase.valueOf(arg.uppercase()) }.getOrNull() ?: return@onServer
                    val secs = when (phase) {
                        MatchPhase.PREPARATION -> configService.config.value.preparationSeconds
                        MatchPhase.HUNT -> configService.config.value.huntSeconds
                        else -> 0
                    }
                    ManiacApi.game().setPhase(phase, durationSeconds = secs)
                }
            }
        }

        net.onClient(Maniaccore.MOD_ID, "sync_config") { _, payload ->
            configService.applyClientSynced(configService.deserialize(payload.toString()))
        }
    }
}