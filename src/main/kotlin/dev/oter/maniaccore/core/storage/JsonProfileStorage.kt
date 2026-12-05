package dev.oter.maniaccore.core.storage

import com.google.gson.GsonBuilder
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import dev.oter.maniaccore.Maniaccore
import dev.oter.maniaccore.api.profile.PlayerProfileData
import dev.oter.maniaccore.api.profile.PlayerStats
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

class JsonProfileStorage {
    private val gson = GsonBuilder().setPrettyPrinting().create()
    private val cache = ConcurrentHashMap<UUID, PlayerProfileData>()
    private val dirty = ConcurrentHashMap.newKeySet<UUID>()

    @Volatile
    private var rootDir: Path? = null

    fun bindWorldDirectory(worldRoot: Path) {
        val dir = worldRoot.resolve("maniaccore").resolve("players")
        Files.createDirectories(dir)
        rootDir = dir
        cache.clear()
        dirty.clear()
        Maniaccore.LOGGER.info("Profile storage bound to {}", dir)
    }

    fun unbind() {
        flushAll()
        cache.clear()
        dirty.clear()
        rootDir = null
    }

    fun loadOrCreate(uuid: UUID, username: String): PlayerProfileData {
        cache[uuid]?.let { existing ->
            if (existing.username != username) {
                existing.username = username
                markDirty(uuid)
            }
            return existing
        }

        val file = resolveFile(uuid)
        val loaded = if (file != null && Files.exists(file)) {
            runCatching {
                val root = JsonParser.parseString(Files.readString(file)).asJsonObject
                deserialize(uuid, username, root)
            }.onFailure {
                Maniaccore.LOGGER.error("Failed to read profile for {}, creating fresh", uuid, it)
            }.getOrNull()
        } else null

        val profile = loaded ?: PlayerProfileData(uuid = uuid, username = username).also {
            markDirty(uuid)
        }
        cache[uuid] = profile
        return profile
    }

    fun getCached(uuid: UUID): PlayerProfileData? = cache[uuid]

    fun markDirty(uuid: UUID) {
        dirty += uuid
    }

    fun saveAndEvict(uuid: UUID) {
        val profile = cache.remove(uuid) ?: return
        dirty.remove(uuid)
        writeProfile(profile)
    }

    fun flushAll() {
        val toFlush = dirty.toList()
        dirty.clear()
        for (uuid in toFlush) {
            cache[uuid]?.let(::writeProfile)
        }
    }

    private fun resolveFile(uuid: UUID): Path? =
        rootDir?.resolve("$uuid.json")

    private fun writeProfile(profile: PlayerProfileData) {
        val file = resolveFile(profile.uuid) ?: return
        runCatching {
            Files.createDirectories(file.parent)
            val tmp = file.resolveSibling("${profile.uuid}.json.tmp")
            Files.writeString(tmp, gson.toJson(serialize(profile)))
            Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
        }.onFailure {
            // Fallback если ФС не поддерживает ATOMIC_MOVE
            runCatching {
                val tmp = file.resolveSibling("${profile.uuid}.json.tmp")
                Files.writeString(tmp, gson.toJson(serialize(profile)))
                Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING)
            }.onFailure { err ->
                Maniaccore.LOGGER.error("Failed to persist profile {}", profile.uuid, err)
            }
        }
    }

    private fun serialize(profile: PlayerProfileData): JsonObject = JsonObject().apply {
        addProperty("uuid", profile.uuid.toString())
        addProperty("username", profile.username)
        addProperty("blix", profile.blix)

        add("stats", JsonObject().apply {
            addProperty("gamesPlayed", profile.stats.gamesPlayed)
            addProperty("wins", profile.stats.wins)
            addProperty("kills", profile.stats.kills)
            addProperty("tasksDone", profile.stats.tasksDone)
        })

        add("addonData", JsonObject().apply {
            for ((addonId, obj) in profile.addonData) {
                add(addonId, obj)
            }
        })
    }

    private fun deserialize(uuid: UUID, username: String, root: JsonObject): PlayerProfileData {
        val blix = root.get("blix")?.asInt ?: 250
        val statsObj = root.getAsJsonObject("stats")
        val stats = PlayerStats(
            gamesPlayed = statsObj?.get("gamesPlayed")?.asInt ?: 0,
            wins = statsObj?.get("wins")?.asInt ?: 0,
            kills = statsObj?.get("kills")?.asInt ?: 0,
            tasksDone = statsObj?.get("tasksDone")?.asInt ?: 0
        )
        val addonData = linkedMapOf<String, JsonObject>()
        val addonObj = root.getAsJsonObject("addonData")
        if (addonObj != null) {
            for (key in addonObj.keySet()) {
                val el = addonObj.get(key)
                if (el != null && el.isJsonObject) {
                    addonData[key] = el.asJsonObject
                }
            }
        }
        return PlayerProfileData(
            uuid = uuid,
            username = username,
            blix = blix.coerceAtLeast(0),
            stats = stats,
            addonData = addonData
        )
    }

    fun toJsonString(profile: PlayerProfileData): String = gson.toJson(serialize(profile))

    fun fromJsonString(json: String): PlayerProfileData {
        val root = JsonParser.parseString(json).asJsonObject
        val uuid = UUID.fromString(root.get("uuid").asString)
        val username = root.get("username")?.asString ?: "Player"
        return deserialize(uuid, username, root)
    }
}