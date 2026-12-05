package dev.oter.maniaccore.core.config

import com.google.gson.GsonBuilder
import dev.oter.maniaccore.Maniaccore
import dev.oter.maniaccore.api.ManiacApi
import dev.oter.maniaccore.api.config.CoreConfigData
import dev.oter.maniaccore.api.config.CoreConfigService
import dev.oter.maniaccore.api.state.MutableReactiveState
import dev.oter.maniaccore.api.state.ReactiveState
import net.neoforged.fml.loading.FMLPaths
import java.nio.file.Files
import java.nio.file.Path

class JsonCoreConfigService : CoreConfigService {
    private val gson = GsonBuilder().setPrettyPrinting().create()
    private val state = MutableReactiveState(CoreConfigData())
    override val config: ReactiveState<CoreConfigData> = state

    private val configFile: Path = FMLPaths.CONFIGDIR.get().resolve("maniaccore").resolve("core_config.json")

    fun loadFromDisk() {
        runCatching {
            Files.createDirectories(configFile.parent)
            if (Files.exists(configFile)) {
                val loaded = gson.fromJson(Files.readString(configFile), CoreConfigData::class.java)
                if (loaded != null) state.value = loaded
            } else {
                saveToDisk(state.value)
            }
        }.onFailure {
            Maniaccore.LOGGER.error("Failed to load core_config.json", it)
        }
    }

    override fun updateConfig(mutator: (CoreConfigData) -> CoreConfigData) {
        val next = mutator(state.value)
        state.value = next
        saveToDisk(next)
        syncToAllClients()
    }

    fun applyClientSynced(data: CoreConfigData) {
        state.value = data
    }

    fun serialize(data: CoreConfigData = state.value): String = gson.toJson(data)

    fun deserialize(raw: String): CoreConfigData =
        gson.fromJson(raw, CoreConfigData::class.java) ?: CoreConfigData()

    fun syncToPlayer(playerId: java.util.UUID) {
        val obj = com.google.gson.JsonParser.parseString(serialize()).asJsonObject
        ManiacApi.network().sendToPlayer(playerId, Maniaccore.MOD_ID, "sync_config", obj)
    }

    fun syncToAllClients() {
        val obj = com.google.gson.JsonParser.parseString(serialize()).asJsonObject
        ManiacApi.network().sendToAll(Maniaccore.MOD_ID, "sync_config", obj)
    }

    private fun saveToDisk(data: CoreConfigData) {
        runCatching {
            Files.createDirectories(configFile.parent)
            Files.writeString(configFile, gson.toJson(data))
        }.onFailure {
            Maniaccore.LOGGER.error("Failed to save core_config.json", it)
        }
    }
}