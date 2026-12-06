package dev.oter.maniacgameplay.door

import com.google.gson.JsonArray
import com.google.gson.JsonObject
import dev.oter.maniaccore.Maniaccore
import dev.oter.maniaccore.api.ManiacApi
import dev.oter.maniaccore.api.event.PlayerJoinedServerEvent
import dev.oter.maniaccore.api.game.DormRole
import dev.oter.maniaccore.api.interact.PromptInfo
import dev.oter.maniaccore.api.ui.HollowTheme
import dev.oter.maniaccore.client.KeyInputHandler
import dev.oter.maniaccore.network.CoreNetworkHandler
import dev.oter.maniacgameplay.ManiacGameplay
import dev.oter.maniacgameplay.survival.SurvivalMechanicsManager
import net.minecraft.client.Minecraft
import net.minecraft.core.BlockPos
import net.minecraft.network.chat.Component
import net.minecraft.server.level.ServerPlayer
import net.minecraft.sounds.SoundSource
import net.minecraft.tags.BlockTags
import net.minecraft.world.level.block.DoorBlock
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf
import net.minecraft.world.phys.BlockHitResult
import net.minecraft.world.phys.HitResult
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

object DoorLockManager {
    private val lockedDoors = ConcurrentHashMap<BlockPos, UUID>() // lowerPos -> lockerUuid
    private val clientLockedDoors = ConcurrentHashMap.newKeySet<BlockPos>()
    private val pendingLockpicks = ConcurrentHashMap<UUID, BlockPos>()

    fun initNetwork() {
        val net = ManiacApi.network()

        ManiacApi.events.subscribe<PlayerJoinedServerEvent>(ownerId = ManiacGameplay.MOD_ID) { event ->
            net.sendToPlayer(event.playerId, ManiacGameplay.MOD_ID, "doors_sync", encodeDoors())
        }

        net.onServer(ManiacGameplay.MOD_ID, "door_action") { ctx, payload ->
            val sp = CoreNetworkHandler.currentServer?.playerList?.getPlayer(ctx.senderUuid ?: return@onServer) ?: return@onServer
            val rawPos = BlockPos(payload.get("x").asInt, payload.get("y").asInt, payload.get("z").asInt)
            val basePos = normalizeDoorPos(sp.level(), rawPos) ?: return@onServer
            if (sp.distanceToSqr(basePos.x + 0.5, basePos.y + 1.0, basePos.z + 0.5) > 16.0) return@onServer

            val role = ManiacApi.game().matchState.value.players[sp.uuid]?.role ?: DormRole.LOBBY
            if (role == DormRole.SPECTATOR) return@onServer

            val isLocked = lockedDoors.containsKey(basePos)
            if (!isLocked) {
                // Закрываем дверь и запираем на замок
                val st = sp.level().getBlockState(basePos)
                val door = st.block as? DoorBlock
                if (door != null && st.getValue(DoorBlock.OPEN)) {
                    door.setOpen(sp, sp.level(), st, basePos, false)
                }
                lockedDoors[basePos] = sp.uuid
                sp.level().playSound(null, basePos, ManiacGameplay.SOUND_DOOR_LOCK.get(), SoundSource.BLOCKS, 1.0f, 1.0f)
                syncAll()
            } else {
                // Если запирал сам игрок -> отпирает без взлома; если другой или Маньяк -> ВЗЛОМ!
                val owner = lockedDoors[basePos]
                if (owner == sp.uuid) {
                    lockedDoors.remove(basePos)
                    sp.level().playSound(null, basePos, ManiacGameplay.SOUND_DOOR_UNLOCK.get(), SoundSource.BLOCKS, 1.0f, 1.0f)
                    syncAll()
                } else if (role == DormRole.MANIAC) {
                    // Маньяк выбивает запертую дверь с громким шумом
                    lockedDoors.remove(basePos)
                    val st = sp.level().getBlockState(basePos)
                    (st.block as? DoorBlock)?.setOpen(sp, sp.level(), st, basePos, true)
                    sp.level().playSound(null, basePos, ManiacGameplay.SOUND_DOOR_BASH.get(), SoundSource.BLOCKS, 1.0f, 0.9f)
                    SurvivalMechanicsManager.emitNoise(sp.level(), sp, basePos.x + 0.5, basePos.y + 1.0, basePos.z + 0.5, 25.0, "ВЫБИТАЯ ДВЕРЬ")
                    syncAll()
                } else {
                    // Выживший взламывает замок через Скилл-чек!
                    pendingLockpicks[sp.uuid] = basePos
                    net.sendToPlayer(sp.uuid, Maniaccore.MOD_ID, "start_skillcheck", JsonObject().apply {
                        addProperty("title", "ВЗЛОМ ЗАМКА ДВЕРИ")
                    })
                }
            }
        }

        net.onServer(Maniaccore.MOD_ID, "skillcheck_result") { ctx, payload ->
            val spId = ctx.senderUuid ?: return@onServer
            val doorPos = pendingLockpicks.remove(spId) ?: return@onServer
            val sp = CoreNetworkHandler.currentServer?.playerList?.getPlayer(spId) ?: return@onServer
            if (payload.get("success")?.asBoolean == true) {
                lockedDoors.remove(doorPos)
                sp.level().playSound(null, doorPos, ManiacGameplay.SOUND_DOOR_UNLOCK.get(), SoundSource.BLOCKS, 1.0f, 1.0f)
                syncAll()
            } else {
                sp.level().playSound(null, doorPos, ManiacGameplay.SOUND_LOCKPICK_FAIL.get(), SoundSource.BLOCKS, 1.0f, 1.0f)
                SurvivalMechanicsManager.emitNoise(sp.level(), sp, doorPos.x + 0.5, doorPos.y + 1.0, doorPos.z + 0.5, 30.0, "ПРОВАЛ ВЗЛОМА")
            }
        }
    }

    fun initClient() {
        ManiacApi.network().onClient(ManiacGameplay.MOD_ID, "doors_sync") { _, payload ->
            clientLockedDoors.clear()
            val arr = payload.getAsJsonArray("doors") ?: return@onClient
            for (el in arr) {
                val o = el.asJsonObject
                clientLockedDoors += BlockPos(o.get("x").asInt, o.get("y").asInt, o.get("z").asInt)
            }
        }

        ManiacApi.promptsOrNull()?.registerProvider("gameplay:doors", 25) {
            val mc = Minecraft.getInstance()
            val player = mc.player ?: return@registerProvider null
            val level = mc.level ?: return@registerProvider null
            val hit = mc.hitResult
            if (hit !is BlockHitResult || hit.type != HitResult.Type.BLOCK) return@registerProvider null
            val state = level.getBlockState(hit.blockPos)
            if (!state.`is`(BlockTags.DOORS) || state.block !is DoorBlock) return@registerProvider null
            if (player.distanceToSqr(hit.blockPos.x + 0.5, hit.blockPos.y + 0.5, hit.blockPos.z + 0.5) > 10.5) return@registerProvider null

            val basePos = if (state.getValue(DoorBlock.HALF) == DoubleBlockHalf.UPPER) hit.blockPos.below() else hit.blockPos
            val isLocked = basePos in clientLockedDoors
            val role = ManiacApi.game().matchState.value.players[player.uuid]?.role ?: DormRole.LOBBY
            val keyName = KeyInputHandler.INTERACT_KEY.translatedKeyMessage.string.uppercase()

            PromptInfo(
                keyLabel = keyName,
                subject = if (isLocked) "Запертая дверь" else "Дверь",
                action = when {
                    !isLocked -> "Запереть"
                    role == DormRole.MANIAC -> "Выбить дверь"
                    else -> "Взломать"
                },
                accentColor = if (isLocked) HollowTheme.ACCENT_CRIMSON else HollowTheme.ACCENT_CYAN,
                worldX = basePos.x + 0.5,
                worldY = basePos.y + 1.15,
                worldZ = basePos.z + 0.5
            ) {
                ManiacApi.network().sendToServer(ManiacGameplay.MOD_ID, "door_action", JsonObject().apply {
                    addProperty("x", basePos.x)
                    addProperty("y", basePos.y)
                    addProperty("z", basePos.z)
                })
            }
        }
    }

    fun onBlockRightClickServer(event: PlayerInteractEvent.RightClickBlock) {
        if (event.level.isClientSide) return
        val basePos = normalizeDoorPos(event.level, event.pos) ?: return
        if (lockedDoors.containsKey(basePos)) {
            event.setCanceled(true)
            event.level.playSound(null, basePos, ManiacGameplay.SOUND_DOOR_RATTLE.get(), SoundSource.BLOCKS, 0.9f, 1.0f)
            event.entity.displayClientMessage(Component.literal("§cДверь заперта! Взломайте или откройте на [F]."), true)
        }
    }

    private fun normalizeDoorPos(level: net.minecraft.world.level.Level, pos: BlockPos): BlockPos? {
        val st = level.getBlockState(pos)
        if (!st.`is`(BlockTags.DOORS) || st.block !is DoorBlock) return null
        return if (st.getValue(DoorBlock.HALF) == DoubleBlockHalf.UPPER) pos.below() else pos
    }

    private fun encodeDoors(): JsonObject = JsonObject().apply {
        val arr = JsonArray()
        for (p in lockedDoors.keys) {
            arr.add(JsonObject().apply {
                addProperty("x", p.x)
                addProperty("y", p.y)
                addProperty("z", p.z)
            })
        }
        add("doors", arr)
    }

    private fun syncAll() {
        ManiacApi.network().sendToAll(ManiacGameplay.MOD_ID, "doors_sync", encodeDoors())
    }
}