package dev.oter.maniaccore.core.addon

import com.google.gson.GsonBuilder
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import dev.oter.maniaccore.Maniaccore
import dev.oter.maniaccore.api.ManiacApi
import dev.oter.maniaccore.api.addon.AddonDescriptor
import dev.oter.maniaccore.api.addon.AddonEnvironment
import dev.oter.maniaccore.api.addon.AddonLogger
import dev.oter.maniaccore.api.addon.AddonQueryService
import dev.oter.maniaccore.api.addon.AddonStatus
import dev.oter.maniaccore.api.addon.AddonStorage
import dev.oter.maniaccore.api.addon.LoadedAddonInfo
import dev.oter.maniaccore.api.addon.ManiacAddonContext
import dev.oter.maniaccore.api.addon.ManiacAddonEntrypoint
import dev.oter.maniaccore.api.addon.RuntimeSide
import dev.oter.maniaccore.api.event.AddonsLoadedEvent
import dev.oter.maniaccore.api.event.ManiacEventBus
import dev.oter.maniaccore.api.network.AddonNetworkBus
import dev.oter.maniaccore.api.service.ServiceRegistry
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import net.neoforged.fml.loading.FMLPaths
import java.io.InputStream
import java.io.InputStreamReader
import java.net.URLClassLoader
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path
import java.util.Properties
import java.util.jar.JarFile

class AddonManager(private val runtimeSide: RuntimeSide) : AddonQueryService {
    private data class Candidate(
        val descriptor: AddonDescriptor,
        val sourceName: String,
        val jarPath: Path?,
        val classLoader: ClassLoader
    )

    private data class ActiveAddon(
        val entrypoint: ManiacAddonEntrypoint,
        val context: ManiacAddonContext,
        val scope: CoroutineScope,
        val ownClassLoader: URLClassLoader?
    )

    private val records = mutableListOf<LoadedAddonInfo>()
    private val active = mutableListOf<ActiveAddon>()
    private val rootScope = CoroutineScope(
        SupervisorJob() + Dispatchers.Default + CoroutineExceptionHandler { _, err ->
            Maniaccore.LOGGER.error("Uncaught exception in addon coroutine", err)
        }
    )

    @Volatile
    private var loaded = false

    fun loadAll() {
        if (loaded) return
        loaded = true

        val gameDir = FMLPaths.GAMEDIR.get()
        val addonsDir = gameDir.resolve("maniaccore").resolve("addons")
        val configDir = gameDir.resolve("config").resolve("maniaccore").resolve("addons")
        Files.createDirectories(addonsDir)
        Files.createDirectories(configDir)

        val discovered = linkedMapOf<String, Candidate>()

        // 1. Внешние .jar аддоны из <gamedir>/maniaccore/addons/*.jar
        Files.list(addonsDir).use { stream ->
            stream.filter { Files.isRegularFile(it) && it.toString().endsWith(".jar", ignoreCase = true) }
                .sorted()
                .forEach { jarPath ->
                    readFromJar(jarPath)?.let { candidate ->
                        discovered.putIfAbsent(candidate.descriptor.id, candidate)
                    }
                }
        }

        // 2. Fallback: plugin.properties на classpath (если аддон подключен как мод/зависимость)
        val urls = Maniaccore::class.java.classLoader.getResources("META-INF/plugin.properties")
        while (urls.hasMoreElements()) {
            val url = urls.nextElement()
            runCatching {
                url.openStream().use { input ->
                    val descriptor = parseProperties(input)
                    if (descriptor != null && !discovered.containsKey(descriptor.id)) {
                        discovered[descriptor.id] = Candidate(
                            descriptor = descriptor,
                            sourceName = "classpath:${url.file}",
                            jarPath = null,
                            classLoader = Maniaccore::class.java.classLoader
                        )
                    }
                }
            }
        }

        val ordered = topologicalSort(discovered.values.toList())
        val loadedIds = mutableListOf(Maniaccore.MOD_ID)
        val failedIds = linkedMapOf<String, String>()

        for (candidate in ordered) {
            val desc = candidate.descriptor
            if (!matchesSide(desc.environment)) {
                records += LoadedAddonInfo(desc, AddonStatus.SKIPPED_SIDE, candidate.sourceName)
                continue
            }

            val missingDep = desc.depends.firstOrNull { dep -> dep !in loadedIds }
            if (missingDep != null) {
                val msg = "Missing dependency: $missingDep"
                records += LoadedAddonInfo(desc, AddonStatus.FAILED, candidate.sourceName, msg)
                failedIds[desc.id] = msg
                continue
            }

            try {
                val ownLoader = if (candidate.jarPath != null) {
                    URLClassLoader(arrayOf(candidate.jarPath.toUri().toURL()), Maniaccore::class.java.classLoader)
                } else null

                val loader = ownLoader ?: candidate.classLoader
                val clazz = Class.forName(desc.entry, true, loader)
                val instance = clazz.getDeclaredConstructor().newInstance() as? ManiacAddonEntrypoint
                    ?: error("${desc.entry} does not implement ManiacAddonEntrypoint")

                val addonScope = CoroutineScope(
                    SupervisorJob(rootScope.coroutineContext[kotlinx.coroutines.Job]) +
                            Dispatchers.Default +
                            CoroutineExceptionHandler { _, err ->
                                Maniaccore.LOGGER.error("Coroutine error in addon {}", desc.id, err)
                            }
                )

                val context = DefaultAddonContext(
                    descriptor = desc,
                    side = runtimeSide,
                    services = ManiacApi.services,
                    events = ManiacApi.events,
                    network = ManiacApi.network(),
                    storage = FileAddonStorage(configDir.resolve(desc.id)),
                    logger = Slf4jAddonLogger(desc.id)
                )

                runBlocking {
                    instance.load(context, addonScope)
                }

                active += ActiveAddon(instance, context, addonScope, ownLoader)
                records += LoadedAddonInfo(desc, AddonStatus.LOADED, candidate.sourceName)
                loadedIds += desc.id
                Maniaccore.LOGGER.info("Loaded ManiacCore addon '{}' v{} ({})", desc.id, desc.version, desc.environment)
            } catch (t: Throwable) {
                val msg = t.message ?: t::class.java.simpleName
                records += LoadedAddonInfo(desc, AddonStatus.FAILED, candidate.sourceName, msg)
                failedIds[desc.id] = msg
                Maniaccore.LOGGER.error("Failed to load addon '{}' from {}", desc.id, candidate.sourceName, t)
            }
        }

        ManiacApi.events.post(AddonsLoadedEvent(loadedIds, failedIds))
    }

    fun unloadAll() {
        for (addon in active.asReversed()) {
            runCatching {
                runBlocking { addon.entrypoint.unload(addon.context) }
            }
            ManiacApi.events.unsubscribeByOwner(addon.context.descriptor.id)
            addon.scope.cancel()
            addon.ownClassLoader?.close()
        }
        active.clear()
        rootScope.cancel()
    }

    override fun listAddons(): List<LoadedAddonInfo> = records.toList()

    private fun matchesSide(env: AddonEnvironment): Boolean = when (env) {
        AddonEnvironment.BOTH -> true
        AddonEnvironment.CLIENT -> runtimeSide == RuntimeSide.CLIENT
        AddonEnvironment.SERVER -> runtimeSide == RuntimeSide.SERVER
    }

    private fun readFromJar(jarPath: Path): Candidate? = runCatching {
        JarFile(jarPath.toFile()).use { jar ->
            val entry = jar.getJarEntry("META-INF/plugin.properties")
                ?: jar.getJarEntry("META-INF/maniac-addon.properties")
                ?: return null
            jar.getInputStream(entry).use { input ->
                val descriptor = parseProperties(input) ?: return null
                Candidate(
                    descriptor = descriptor,
                    sourceName = jarPath.fileName.toString(),
                    jarPath = jarPath,
                    classLoader = Maniaccore::class.java.classLoader
                )
            }
        }
    }.onFailure {
        Maniaccore.LOGGER.error("Error scanning addon jar {}", jarPath, it)
    }.getOrNull()

    private fun parseProperties(input: InputStream): AddonDescriptor? {
        val props = Properties()
        InputStreamReader(input, StandardCharsets.UTF_8).use { reader ->
            props.load(reader)
        }
        val id = props.getProperty("id")?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val entry = props.getProperty("entry")?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        return AddonDescriptor(
            id = id,
            name = props.getProperty("name")?.trim().orEmpty().ifEmpty { id },
            version = props.getProperty("version")?.trim().orEmpty().ifEmpty { "1.0.0" },
            entry = entry,
            environment = AddonEnvironment.parse(props.getProperty("environment")),
            authors = props.getProperty("authors")?.split(",")?.map { it.trim() }?.filter { it.isNotEmpty() }.orEmpty(),
            description = props.getProperty("description")?.trim().orEmpty(),
            depends = props.getProperty("depends")?.split(",")?.map { it.trim() }?.filter { it.isNotEmpty() }.orEmpty()
        )
    }

    private fun topologicalSort(items: List<Candidate>): List<Candidate> {
        val byId = items.associateBy { it.descriptor.id }
        val visited = mutableSetOf<String>()
        val result = mutableListOf<Candidate>()

        fun visit(c: Candidate) {
            if (!visited.add(c.descriptor.id)) return
            for (dep in c.descriptor.depends) {
                byId[dep]?.let(::visit)
            }
            result += c
        }

        items.forEach(::visit)
        return result
    }

    private class DefaultAddonContext(
        override val descriptor: AddonDescriptor,
        override val side: RuntimeSide,
        override val services: ServiceRegistry,
        override val events: ManiacEventBus,
        override val network: AddonNetworkBus,
        override val storage: AddonStorage,
        override val logger: AddonLogger
    ) : ManiacAddonContext

    private class Slf4jAddonLogger(private val addonId: String) : AddonLogger {
        override fun info(message: String) = Maniaccore.LOGGER.info("[Addon:{}] {}", addonId, message)
        override fun warn(message: String) = Maniaccore.LOGGER.warn("[Addon:{}] {}", addonId, message)
        override fun error(message: String, throwable: Throwable?) =
            if (throwable != null) Maniaccore.LOGGER.error("[Addon:{}] {}", addonId, message, throwable)
            else Maniaccore.LOGGER.error("[Addon:{}] {}", addonId, message)
    }

    private class FileAddonStorage(private val dir: Path) : AddonStorage {
        private val gson = GsonBuilder().setPrettyPrinting().create()

        override fun loadJson(fileName: String): JsonObject? {
            val file = dir.resolve(fileName)
            if (!Files.exists(file)) return null
            return runCatching {
                JsonParser.parseString(Files.readString(file)).asJsonObject
            }.getOrNull()
        }

        override fun saveJson(fileName: String, data: JsonObject) {
            Files.createDirectories(dir)
            Files.writeString(dir.resolve(fileName), gson.toJson(data))
        }
    }
}