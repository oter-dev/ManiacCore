package dev.oter.maniaccore.core.interact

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
import net.minecraft.server.level.ServerPlayer
import net.minecraft.sounds.SoundEvents
import net.minecraft.sounds.SoundSource
import net.minecraft.world.entity.item.ItemEntity
import net.minecraft.world.item.ItemStack

object CoreManualPickupHandler {
    const val MANUAL_PICKUP_TAG = "maniac_manual_pickup"

    // Спавнит предмет с задержкой подбора 32767 тиков (~27 минут),
    // благодаря чему автоподбор заблокирован намертво без ломких ивентов!
    fun spawnManualItem(player: ServerPlayer, itemId: String, count: Int): Boolean {
        val rl = ResourceLocation.tryParse(itemId) ?: return false
        val item = BuiltInRegistries.ITEM.getValue(rl)
        val stack = ItemStack(item, count.coerceIn(1, 64))
        if (stack.isEmpty) return false

        val entity = ItemEntity(player.level(), player.x, player.y + 0.15, player.z, stack)
        entity.setDeltaMovement(0.0, 0.05, 0.0)
        entity.setPickUpDelay(32767)
        entity.addTag(MANUAL_PICKUP_TAG)
        player.level().addFreshEntity(entity)
        return true
    }

    fun registerNetwork(configService: JsonCoreConfigService) {
        val net = ManiacApi.network()

        ManiacApi.events.subscribe<PlayerJoinedServerEvent> { event ->
            configService.syncToPlayer(event.playerId)
        }

        // Ручной подбор по нажатию [F] или клику ПКМ
        net.onServer(Maniaccore.MOD_ID, "pickup_item") { ctx, payload ->
            val playerId = ctx.senderUuid ?: return@onServer
            val server = CoreNetworkHandler.currentServer ?: return@onServer
            val player = server.playerList.getPlayer(playerId) ?: return@onServer

            val role = ManiacApi.game().matchState.value.players[playerId]?.role
            if (role == DormRole.SPECTATOR) return@onServer

            val entityId = payload.get("entityId")?.asInt ?: return@onServer
            val entity = player.level().getEntity(entityId) as? ItemEntity ?: return@onServer
            if (!entity.isAlive || entity.distanceToSqr(player) > 20.25) return@onServer

            val stack = entity.item.copy()
            if (stack.isEmpty) return@onServer

            if (player.inventory.add(stack)) {
                entity.level().playSound(
                    null, player.x, player.y, player.z,
                    SoundEvents.ITEM_PICKUP, SoundSource.PLAYERS, 0.7f, 1.1f
                )
                if (stack.isEmpty) {
                    entity.discard()
                } else {
                    entity.item = stack
                }
            }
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