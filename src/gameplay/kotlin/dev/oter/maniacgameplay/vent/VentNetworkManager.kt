package dev.oter.maniacgameplay.vent

import com.google.gson.GsonBuilder
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import dev.oter.maniaccore.Maniaccore
import dev.oter.maniaccore.api.ManiacApi
import dev.oter.maniaccore.api.event.PlayerJoinedServerEvent
import dev.oter.maniaccore.api.event.PlayerLeftServerEvent
import dev.oter.maniaccore.api.game.DormRole
import dev.oter.maniaccore.network.CoreNetworkHandler
import dev.oter.maniacgameplay.ManiacGameplay
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.network.chat.Component
import net.minecraft.server.level.ServerPlayer
import net.minecraft.sounds.SoundSource
import net.minecraft.world.phys.Vec3
import java.nio.file.Files
import java.nio.file.Path
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

data class VentNode(
    val id: String,
    val building: String,
    val floor: String,
    val room: String,
    val x: Int,
    val y: Int,
    val z: Int,
    val facing: Direction
) {
    fun blockPos(): BlockPos = BlockPos(x, y, z)
}

object VentNetworkManager {
    private val gson = GsonBuilder().setPrettyPrinting().create()
    private val vents = ConcurrentHashMap<String, VentNode>()
    private val activeSessions = ConcurrentHashMap<UUID, String>()
    private val pendingExits = ConcurrentHashMap<UUID, Long>() // playerId -> exitTimestampMs

    @Volatile
    private var filePath: Path? = null

    fun bindWorld(worldRoot: Path) {
        val file = worldRoot.resolve("maniaccore").resolve("vents.json")
        filePath = file
        vents.clear()
        activeSessions.clear()
        pendingExits.clear()
        if (Files.exists(file)) {
            runCatching {
                val arr = JsonParser.parseString(Files.readString(file)).asJsonArray
                for (el in arr) {
                    val obj = el.asJsonObject
                    val node = decodeNode(obj)
                    vents[node.id] = node
                }
            }.onFailure {
                Maniaccore.LOGGER.error("Failed to read vents.json", it)
            }
        }
    }

    fun registerPlacedVent(pos: BlockPos, facing: Direction): VentNode {
        val existing = findByPos(pos)
        if (existing != null) return existing
        val id = "vent_${pos.x}_${pos.y}_${pos.z}"
        val node = VentNode(
            id = id,
            building = "Корпус А",
            floor = "1 этаж",
            room = "Коридор (${pos.x}, ${pos.z})",
            x = pos.x,
            y = pos.y,
            z = pos.z,
            facing = facing
        )
        vents[id] = node
        saveToDisk()
        syncAllClients()
        return node
    }

    fun removeVentAt(pos: BlockPos) {
        val node = findByPos(pos) ?: return
        vents.remove(node.id)
        for ((pid, vid) in activeSessions.toMap()) {
            if (vid == node.id) {
                CoreNetworkHandler.currentServer?.playerList?.getPlayer(pid)?.let { exitVent(it) }
            }
        }
        saveToDisk()
        syncAllClients()
    }

    fun updateVentMeta(pos: BlockPos, building: String, floor: String, room: String): Boolean {
        val old = findByPos(pos) ?: return false
        vents[old.id] = old.copy(building = building, floor = floor, room = room)
        saveToDisk()
        syncAllClients()
        return true
    }

    fun findByPos(pos: BlockPos): VentNode? =
        vents.values.firstOrNull { it.x == pos.x && it.y == pos.y && it.z == pos.z }

    fun canUseVent(player: ServerPlayer): Boolean {
        val role = ManiacApi.game().matchState.value.players[player.uuid]?.role
        if (role == DormRole.MANIAC) return true
        val cfg = ManiacApi.config().config.value
        return cfg.ventAdminCanUse && player.hasPermissions(2) && role != DormRole.SPECTATOR
    }

    fun isInVent(playerId: UUID): Boolean = activeSessions.containsKey(playerId)

    fun enterVent(player: ServerPlayer, pos: BlockPos) {
        if (!canUseVent(player)) {
            player.displayClientMessage(Component.literal("§cВентиляцией может пользоваться только Маньяк!"), true)
            return
        }
        val node = findByPos(pos) ?: registerPlacedVent(pos, Direction.NORTH)
        pendingExits.remove(player.uuid)
        activeSessions[player.uuid] = node.id

        player.isInvisible = true
        player.isNoGravity = true
        player.noPhysics = true
        anchorPlayerInsideVent(player, node)

        player.level().playSound(null, pos, ManiacGameplay.SOUND_VENT_ENTER.get(), SoundSource.BLOCKS, 1.0f, 1.0f)
        sendVentStateToPlayer(player, inVent = true, current = node, openMenu = true, transition = "ENTER", transitionMs = 3000)
    }

    fun travelToVent(player: ServerPlayer, ventId: String) {
        if (!activeSessions.containsKey(player.uuid)) return
        val node = vents[ventId] ?: return
        activeSessions[player.uuid] = node.id
        player.noPhysics = true
        anchorPlayerInsideVent(player, node)
        player.level().playSound(null, node.blockPos(), ManiacGameplay.SOUND_VENT_CRAWL.get(), SoundSource.BLOCKS, 1.0f, 1.0f)
        sendVentStateToPlayer(player, inVent = true, current = node, openMenu = false)
    }

    fun requestDelayedExit(player: ServerPlayer) {
        if (!activeSessions.containsKey(player.uuid)) return
        if (pendingExits.containsKey(player.uuid)) return
        val ventId = activeSessions[player.uuid]
        val node = ventId?.let { vents[it] }

        pendingExits[player.uuid] = System.currentTimeMillis() + 2000L
        if (node != null) {
            player.level().playSound(null, node.blockPos(), ManiacGameplay.SOUND_VENT_EXIT.get(), SoundSource.BLOCKS, 1.0f, 1.0f)
        }
        sendVentStateToPlayer(player, inVent = true, current = node, openMenu = false, transition = "EXIT", transitionMs = 2000)
    }

    fun exitVent(player: ServerPlayer) {
        pendingExits.remove(player.uuid)
        val ventId = activeSessions.remove(player.uuid) ?: return
        val node = vents[ventId]
        player.isInvisible = false
        player.isNoGravity = false
        player.noPhysics = false

        if (node != null) {
            val outX = node.x + 0.5 + node.facing.stepX * 1.15
            val outY = node.y.toDouble()
            val outZ = node.z + 0.5 + node.facing.stepZ * 1.15
            player.teleportTo(player.level(), outX, outY, outZ, emptySet(), node.facing.toYRot(), 0f, false)
            player.level().playSound(null, node.blockPos(), ManiacGameplay.SOUND_VENT_EXIT.get(), SoundSource.BLOCKS, 1.0f, 1.0f)
        }
        sendVentStateToPlayer(player, inVent = false, current = null, openMenu = false)
    }

    fun tickServerSessions() {
        val server = CoreNetworkHandler.currentServer ?: return
        val now = System.currentTimeMillis()
        for ((uuid, exitAt) in pendingExits.toMap()) {
            if (now >= exitAt) {
                pendingExits.remove(uuid)
                server.playerList.getPlayer(uuid)?.let { exitVent(it) }
            }
        }

        for ((uuid, ventId) in activeSessions) {
            val player = server.playerList.getPlayer(uuid) ?: continue
            val node = vents[ventId] ?: continue
            player.fallDistance = 0.0
            player.noPhysics = true
            player.isNoGravity = true
            player.setDeltaMovement(Vec3.ZERO)
            val targetX = node.x + 0.5 + node.facing.stepX * 0.52
            val targetY = node.y + 0.5 - player.eyeHeight
            val targetZ = node.z + 0.5 + node.facing.stepZ * 0.52
            player.setPos(targetX, targetY, targetZ)
        }
    }

    fun initNetwork() {
        val net = ManiacApi.network()

        ManiacApi.events.subscribe<PlayerJoinedServerEvent>(ownerId = ManiacGameplay.MOD_ID) { event ->
            net.sendToPlayer(event.playerId, ManiacGameplay.MOD_ID, "vents_sync", buildVentsListJson())
        }

        ManiacApi.events.subscribe<PlayerLeftServerEvent>(ownerId = ManiacGameplay.MOD_ID) { event ->
            activeSessions.remove(event.playerId)
            pendingExits.remove(event.playerId)
        }

        net.onServer(ManiacGameplay.MOD_ID, "vent_enter_pos") { ctx, payload ->
            val sp = CoreNetworkHandler.currentServer?.playerList?.getPlayer(ctx.senderUuid ?: return@onServer) ?: return@onServer
            val pos = BlockPos(payload.get("x").asInt, payload.get("y").asInt, payload.get("z").asInt)
            if (sp.distanceToSqr(pos.x + 0.5, pos.y + 0.5, pos.z + 0.5) <= 25.0) {
                enterVent(sp, pos)
            }
        }

        net.onServer(ManiacGameplay.MOD_ID, "vent_travel") { ctx, payload ->
            val sp = CoreNetworkHandler.currentServer?.playerList?.getPlayer(ctx.senderUuid ?: return@onServer) ?: return@onServer
            val vid = payload.get("ventId")?.asString ?: return@onServer
            travelToVent(sp, vid)
        }

        net.onServer(ManiacGameplay.MOD_ID, "vent_exit") { ctx, _ ->
            val sp = CoreNetworkHandler.currentServer?.playerList?.getPlayer(ctx.senderUuid ?: return@onServer) ?: return@onServer
            requestDelayedExit(sp)
        }

        net.onServer(ManiacGameplay.MOD_ID, "vent_edit") { ctx, payload ->
            if (!ctx.hasAdminPermission) return@onServer
            val pos = BlockPos(payload.get("x").asInt, payload.get("y").asInt, payload.get("z").asInt)
            updateVentMeta(
                pos,
                payload.get("building")?.asString ?: "Корпус А",
                payload.get("floor")?.asString ?: "1 этаж",
                payload.get("room")?.asString ?: "Комната"
            )
        }
    }

    private fun anchorPlayerInsideVent(player: ServerPlayer, node: VentNode) {
        val targetX = node.x + 0.5 + node.facing.stepX * 0.52
        val targetY = node.y + 0.5 - player.eyeHeight
        val targetZ = node.z + 0.5 + node.facing.stepZ * 0.52
        player.teleportTo(
            player.level(),
            targetX,
            targetY,
            targetZ,
            emptySet(),
            node.facing.toYRot(),
            0f,
            false
        )
    }

    private fun sendVentStateToPlayer(
        player: ServerPlayer,
        inVent: Boolean,
        current: VentNode?,
        openMenu: Boolean,
        transition: String = "NONE",
        transitionMs: Int = 0
    ) {
        val obj = buildVentsListJson().apply {
            addProperty("inVent", inVent)
            addProperty("openMenu", openMenu)
            addProperty("transition", transition)
            addProperty("transitionMs", transitionMs)
            if (current != null) addProperty("currentVentId", current.id)
        }
        ManiacApi.network().sendToPlayer(player.uuid, ManiacGameplay.MOD_ID, "vent_state", obj)
    }

    private fun syncAllClients() {
        ManiacApi.network().sendToAll(ManiacGameplay.MOD_ID, "vents_sync", buildVentsListJson())
    }

    private fun buildVentsListJson(): JsonObject = JsonObject().apply {
        val arr = JsonArray()
        for (v in vents.values) {
            arr.add(encodeNode(v))
        }
        add("vents", arr)
    }

    private fun encodeNode(n: VentNode): JsonObject = JsonObject().apply {
        addProperty("id", n.id)
        addProperty("building", n.building)
        addProperty("floor", n.floor)
        addProperty("room", n.room)
        addProperty("x", n.x)
        addProperty("y", n.y)
        addProperty("z", n.z)
        addProperty("facing", n.facing.getName())
    }

    fun decodeNode(o: JsonObject): VentNode = VentNode(
        id = o.get("id").asString,
        building = o.get("building").asString,
        floor = o.get("floor").asString,
        room = o.get("room").asString,
        x = o.get("x").asInt,
        y = o.get("y").asInt,
        z = o.get("z").asInt,
        facing = Direction.byName(o.get("facing")?.asString) ?: Direction.NORTH
    )

    private fun saveToDisk() {
        val file = filePath ?: return
        runCatching {
            Files.createDirectories(file.parent)
            val arr = JsonArray()
            vents.values.forEach { arr.add(encodeNode(it)) }
            Files.writeString(file, gson.toJson(arr))
        }
    }
}