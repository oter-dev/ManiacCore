package dev.oter.maniaccore.api.addon

import com.google.gson.JsonObject
import dev.oter.maniaccore.api.event.ManiacEventBus
import dev.oter.maniaccore.api.network.AddonNetworkBus
import dev.oter.maniaccore.api.service.ServiceRegistry
import kotlinx.coroutines.CoroutineScope

enum class AddonEnvironment {
    CLIENT, SERVER, BOTH;

    companion object {
        fun parse(raw: String?): AddonEnvironment = when (raw?.trim()?.lowercase()) {
            "client" -> CLIENT
            "server" -> SERVER
            else -> BOTH
        }
    }
}

enum class RuntimeSide {
    CLIENT, SERVER;

    val isClient: Boolean get() = this == CLIENT
    val isServer: Boolean get() = this == SERVER
}

data class AddonDescriptor(
    val id: String,
    val name: String,
    val version: String,
    val entry: String,
    val environment: AddonEnvironment,
    val authors: List<String>,
    val description: String,
    val depends: List<String>
)

enum class AddonStatus {
    LOADED, SKIPPED_SIDE, FAILED, UNLOADED
}

data class LoadedAddonInfo(
    val descriptor: AddonDescriptor,
    val status: AddonStatus,
    val sourceName: String,
    val error: String? = null
)

interface AddonLogger {
    fun info(message: String)
    fun warn(message: String)
    fun error(message: String, throwable: Throwable? = null)
}

interface AddonStorage {
    fun loadJson(fileName: String): JsonObject?
    fun saveJson(fileName: String, data: JsonObject)
}

interface ManiacAddonContext {
    val descriptor: AddonDescriptor
    val side: RuntimeSide
    val services: ServiceRegistry
    val events: ManiacEventBus
    val network: AddonNetworkBus
    val storage: AddonStorage
    val logger: AddonLogger

    fun onClient(block: () -> Unit) {
        if (side.isClient) block()
    }

    fun onServer(block: () -> Unit) {
        if (side.isServer) block()
    }
}

interface ManiacAddonEntrypoint {
    suspend fun load(context: ManiacAddonContext, scope: CoroutineScope)
    suspend fun unload(context: ManiacAddonContext) {}
}

interface AddonQueryService {
    fun listAddons(): List<LoadedAddonInfo>
}