package dev.oter.maniaccore.network

import com.google.gson.Gson
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import dev.oter.maniaccore.Maniaccore
import dev.oter.maniaccore.api.ManiacApi
import dev.oter.maniaccore.api.game.DormPlayerInfo
import dev.oter.maniaccore.api.game.DormRole
import dev.oter.maniaccore.api.game.InjuryState
import dev.oter.maniaccore.api.game.MatchPhase
import dev.oter.maniaccore.api.game.MatchStateSnapshot
import dev.oter.maniaccore.api.network.AddonNetworkBus
import dev.oter.maniaccore.api.network.AddonPacketContext
import dev.oter.maniaccore.api.state.Disposable
import dev.oter.maniaccore.core.game.CoreMinigameBridge
import dev.oter.maniaccore.core.profile.CoreProfileService
import dev.oter.maniaccore.core.storage.JsonProfileStorage
import net.minecraft.network.RegistryFriendlyByteBuf
import net.minecraft.network.codec.StreamCodec
import net.minecraft.network.protocol.common.custom.CustomPacketPayload
import net.minecraft.resources.ResourceLocation
import net.minecraft.server.MinecraftServer
import net.minecraft.server.level.ServerPlayer
import net.neoforged.neoforge.client.network.ClientPacketDistributor
import net.neoforged.neoforge.network.PacketDistributor
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent
import net.neoforged.neoforge.network.handling.IPayloadContext
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import dev.oter.maniaccore.animation.OterEmoteRequestPayload
import dev.oter.maniaccore.animation.OterEmoteSyncPayload

object CoreNetworkHandler : AddonNetworkBus {
    private const val CHANNEL_VERSION = "1"
    private val gson = Gson()

    @Volatile
    var currentServer: MinecraftServer? = null

    @Volatile
    var profileStorage: JsonProfileStorage? = null

    @Volatile
    var profileService: CoreProfileService? = null

    @Volatile
    var minigameBridge: CoreMinigameBridge? = null

    private val serverHandlers = ConcurrentHashMap<String, CopyOnWriteArrayList<(AddonPacketContext, JsonObject) -> Unit>>()
    private val clientHandlers = ConcurrentHashMap<String, CopyOnWriteArrayList<(AddonPacketContext, JsonObject) -> Unit>>()

    private fun key(addonId: String, channel: String) = "$addonId:$channel"

    fun registerPayloads(event: RegisterPayloadHandlersEvent) {
        val registrar = event.registrar(CHANNEL_VERSION)

        registrar.playToServer(
            AdminActionPayload.TYPE,
            AdminActionPayload.STREAM_CODEC,
            AdminActionPayload::handle
        )

        registrar.playToClient(
            SyncProfilePayload.TYPE,
            SyncProfilePayload.STREAM_CODEC,
            SyncProfilePayload::handle
        )

        registrar.playToServer(
            OterEmoteRequestPayload.TYPE,
            OterEmoteRequestPayload.STREAM_CODEC,
            OterEmoteRequestPayload::handle
        )

        registrar.playToClient(
            OterEmoteSyncPayload.TYPE,
            OterEmoteSyncPayload.STREAM_CODEC,
            OterEmoteSyncPayload::handle
        )

        registrar.playToClient(
            SyncMatchStatePayload.TYPE,
            SyncMatchStatePayload.STREAM_CODEC,
            SyncMatchStatePayload::handle
        )

        registrar.playBidirectional(
            AddonMessagePayload.TYPE,
            AddonMessagePayload.STREAM_CODEC,
            AddonMessagePayload::handle
        )
    }

    override fun onServer(
        addonId: String,
        channel: String,
        handler: (AddonPacketContext, JsonObject) -> Unit
    ): Disposable {
        val list = serverHandlers.computeIfAbsent(key(addonId, channel)) { CopyOnWriteArrayList() }
        list += handler
        return Disposable { list.remove(handler) }
    }

    override fun onClient(
        addonId: String,
        channel: String,
        handler: (AddonPacketContext, JsonObject) -> Unit
    ): Disposable {
        val list = clientHandlers.computeIfAbsent(key(addonId, channel)) { CopyOnWriteArrayList() }
        list += handler
        return Disposable { list.remove(handler) }
    }

    override fun sendToServer(addonId: String, channel: String, payload: JsonObject) {
        ClientPacketDistributor.sendToServer(
            AddonMessagePayload(addonId, channel, gson.toJson(payload))
        )
    }

    override fun sendToPlayer(playerId: UUID, addonId: String, channel: String, payload: JsonObject) {
        val player = currentServer?.playerList?.getPlayer(playerId) ?: return
        PacketDistributor.sendToPlayer(
            player,
            AddonMessagePayload(addonId, channel, gson.toJson(payload))
        )
    }

    override fun sendToAll(addonId: String, channel: String, payload: JsonObject) {
        val server = currentServer ?: return
        if (server.playerList.playerCount == 0) return
        PacketDistributor.sendToAllPlayers(
            AddonMessagePayload(addonId, channel, gson.toJson(payload))
        )
    }

    fun syncProfileToPlayer(playerId: UUID, profile: dev.oter.maniaccore.api.profile.PlayerProfileData) {
        val player = currentServer?.playerList?.getPlayer(playerId) ?: return
        val storage = profileStorage ?: return
        PacketDistributor.sendToPlayer(player, SyncProfilePayload(storage.toJsonString(profile)))
    }

    fun syncProfileToPlayer(player: ServerPlayer, profile: dev.oter.maniaccore.api.profile.PlayerProfileData) {
        val storage = profileStorage ?: return
        PacketDistributor.sendToPlayer(player, SyncProfilePayload(storage.toJsonString(profile)))
    }

    fun syncMatchStateToPlayer(player: ServerPlayer, snapshot: MatchStateSnapshot) {
        PacketDistributor.sendToPlayer(player, SyncMatchStatePayload(encodeMatchState(snapshot)))
    }

    fun syncMatchStateToAll(snapshot: MatchStateSnapshot) {
        val server = currentServer ?: return
        if (server.playerList.playerCount == 0) return
        PacketDistributor.sendToAllPlayers(SyncMatchStatePayload(encodeMatchState(snapshot)))
    }

    internal fun dispatchAddonMessage(payload: AddonMessagePayload, context: IPayloadContext) {
        val json = runCatching { JsonParser.parseString(payload.jsonPayload).asJsonObject }
            .getOrElse { JsonObject() }

        val k = key(payload.addonId, payload.channel)
        if (context.flow().isServerbound) {
            val sp = context.player() as? ServerPlayer ?: return
            val ctx = AddonPacketContext(
                senderUuid = sp.uuid,
                senderName = sp.name.string,
                isServer = true,
                hasAdminPermission = sp.hasPermissions(2)
            )
            serverHandlers[k]?.forEach { it(ctx, json) }
        } else {
            val ctx = AddonPacketContext(
                senderUuid = null,
                senderName = null,
                isServer = false,
                hasAdminPermission = false
            )
            clientHandlers[k]?.forEach { it(ctx, json) }
        }
    }

    private fun encodeMatchState(snapshot: MatchStateSnapshot): String {
        val root = JsonObject().apply {
            addProperty("phase", snapshot.phase.name)
            addProperty("mapName", snapshot.mapName)
            addProperty("remainingSeconds", snapshot.remainingSeconds)
            val playersObj = JsonObject()
            for ((uuid, info) in snapshot.players) {
                playersObj.add(uuid.toString(), JsonObject().apply {
                    addProperty("name", info.name)
                    addProperty("role", info.role.name)
                    addProperty("alive", info.alive)
                    addProperty("tasksDone", info.tasksDone)
                    addProperty("injury", info.injury.name)
                    addProperty("bleedoutSeconds", info.bleedoutSeconds)
                    addProperty("adrenalineUsed", info.adrenalineUsed)
                })
            }
            add("players", playersObj)
        }
        return gson.toJson(root)
    }

    internal fun decodeMatchState(raw: String): MatchStateSnapshot {
        val root = JsonParser.parseString(raw).asJsonObject
        val phase = runCatching { MatchPhase.valueOf(root.get("phase").asString) }.getOrDefault(MatchPhase.LOBBY)
        val mapName = root.get("mapName")?.asString ?: "Корпус №4"
        val remaining = root.get("remainingSeconds")?.asInt ?: 0
        val playersObj = root.getAsJsonObject("players")
        val players = linkedMapOf<UUID, DormPlayerInfo>()
        if (playersObj != null) {
            for (k in playersObj.keySet()) {
                runCatching {
                    val uuid = UUID.fromString(k)
                    val p = playersObj.getAsJsonObject(k)
                    players[uuid] = DormPlayerInfo(
                        uuid = uuid,
                        name = p.get("name")?.asString ?: "Player",
                        role = runCatching { DormRole.valueOf(p.get("role").asString) }.getOrDefault(DormRole.NONE),
                        alive = p.get("alive")?.asBoolean ?: true,
                        tasksDone = p.get("tasksDone")?.asInt ?: 0,
                        injury = runCatching { InjuryState.valueOf(p.get("injury").asString) }.getOrDefault(InjuryState.HEALTHY),
                        bleedoutSeconds = p.get("bleedoutSeconds")?.asInt ?: 0,
                        adrenalineUsed = p.get("adrenalineUsed")?.asBoolean ?: false
                    )
                }
            }
        }
        return MatchStateSnapshot(phase, mapName, remaining, players)
    }
}

data class AdminActionPayload(val targetPlayer: String, val actionType: String) : CustomPacketPayload {
    override fun type(): CustomPacketPayload.Type<out CustomPacketPayload> = TYPE

    companion object {
        val TYPE = CustomPacketPayload.Type<AdminActionPayload>(
            ResourceLocation.fromNamespaceAndPath(Maniaccore.MOD_ID, "admin_action")
        )

        val STREAM_CODEC: StreamCodec<RegistryFriendlyByteBuf, AdminActionPayload> = StreamCodec.of(
            { buf, value ->
                buf.writeUtf(value.targetPlayer)
                buf.writeUtf(value.actionType)
            },
            { buf -> AdminActionPayload(buf.readUtf(64), buf.readUtf(64)) }
        )
    }

    fun handle(context: IPayloadContext) {
        context.enqueueWork {
            val player = context.player() as? ServerPlayer ?: return@enqueueWork
            if (!player.hasPermissions(2)) return@enqueueWork

            val server = CoreNetworkHandler.currentServer ?: return@enqueueWork
            val target = server.playerList.getPlayerByName(targetPlayer) ?: player

            when (actionType) {
                "grant_100_blix" -> ManiacApi.economy().grant(target.uuid, 100, "admin_panel")
                "phase_lobby" -> ManiacApi.game().setPhase(MatchPhase.LOBBY)
                "phase_hunt" -> ManiacApi.game().setPhase(MatchPhase.HUNT, durationSeconds = 180)
                "reset_match" -> ManiacApi.game().resetMatch()
            }
            Maniaccore.LOGGER.info("Admin {} executed {} on {}", player.name.string, actionType, target.name.string)
        }
    }
}

data class SyncProfilePayload(val profileJson: String) : CustomPacketPayload {
    override fun type(): CustomPacketPayload.Type<out CustomPacketPayload> = TYPE

    companion object {
        val TYPE = CustomPacketPayload.Type<SyncProfilePayload>(
            ResourceLocation.fromNamespaceAndPath(Maniaccore.MOD_ID, "sync_profile")
        )

        val STREAM_CODEC: StreamCodec<RegistryFriendlyByteBuf, SyncProfilePayload> = StreamCodec.of(
            { buf, value -> buf.writeUtf(value.profileJson, 262144) },
            { buf -> SyncProfilePayload(buf.readUtf(262144)) }
        )
    }

    fun handle(context: IPayloadContext) {
        context.enqueueWork {
            val storage = CoreNetworkHandler.profileStorage ?: return@enqueueWork
            val service = CoreNetworkHandler.profileService ?: return@enqueueWork
            val profile = storage.fromJsonString(profileJson)
            service.applyClientSyncedProfile(profile)
        }
    }
}

data class SyncMatchStatePayload(val matchJson: String) : CustomPacketPayload {
    override fun type(): CustomPacketPayload.Type<out CustomPacketPayload> = TYPE

    companion object {
        val TYPE = CustomPacketPayload.Type<SyncMatchStatePayload>(
            ResourceLocation.fromNamespaceAndPath(Maniaccore.MOD_ID, "sync_match_state")
        )

        val STREAM_CODEC: StreamCodec<RegistryFriendlyByteBuf, SyncMatchStatePayload> = StreamCodec.of(
            { buf, value -> buf.writeUtf(value.matchJson, 131072) },
            { buf -> SyncMatchStatePayload(buf.readUtf(131072)) }
        )
    }

    fun handle(context: IPayloadContext) {
        context.enqueueWork {
            val snapshot = CoreNetworkHandler.decodeMatchState(matchJson)
            CoreNetworkHandler.minigameBridge?.applyClientSyncedState(snapshot)
        }
    }
}

data class AddonMessagePayload(
    val addonId: String,
    val channel: String,
    val jsonPayload: String
) : CustomPacketPayload {
    override fun type(): CustomPacketPayload.Type<out CustomPacketPayload> = TYPE

    companion object {
        val TYPE = CustomPacketPayload.Type<AddonMessagePayload>(
            ResourceLocation.fromNamespaceAndPath(Maniaccore.MOD_ID, "addon_message")
        )

        val STREAM_CODEC: StreamCodec<RegistryFriendlyByteBuf, AddonMessagePayload> = StreamCodec.of(
            { buf, value ->
                buf.writeUtf(value.addonId, 64)
                buf.writeUtf(value.channel, 64)
                buf.writeUtf(value.jsonPayload, 262144)
            },
            { buf ->
                AddonMessagePayload(buf.readUtf(64), buf.readUtf(64), buf.readUtf(262144))
            }
        )
    }

    fun handle(context: IPayloadContext) {
        context.enqueueWork {
            CoreNetworkHandler.dispatchAddonMessage(this, context)
        }.exceptionally { e ->
            Maniaccore.LOGGER.error("Failed to dispatch addon message {}:{}", addonId, channel, e)
            null
        }
    }
}