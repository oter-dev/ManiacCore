package dev.oter.maniacaddon.webui

import com.google.gson.GsonBuilder
import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import dev.oter.maniaccore.api.ManiacApi
import net.minecraft.client.Minecraft
import net.minecraft.client.OptionInstance
import net.minecraft.client.gui.screens.GenericMessageScreen
import net.minecraft.client.gui.screens.Screen
import net.minecraft.client.gui.screens.TitleScreen
import net.minecraft.client.gui.screens.multiplayer.JoinMultiplayerScreen
import net.minecraft.client.gui.screens.options.OptionsScreen
import net.minecraft.client.gui.screens.worldselection.SelectWorldScreen
import net.minecraft.network.chat.Component
import net.minecraft.sounds.SoundSource
import net.minecraft.world.entity.player.PlayerModelPart
import org.slf4j.LoggerFactory
import java.awt.Desktop
import java.io.File
import java.io.InputStreamReader
import java.net.InetSocketAddress
import java.net.URI
import java.util.Properties
import java.util.zip.ZipFile

private val LOG = LoggerFactory.getLogger("ManiacWebUI")

data class LoadedAddonInfo(
    val id: String,
    val name: String,
    val version: String,
    val environment: String,
    val authors: String,
    val description: String,
    val depends: String
)

object AddonRegistry {
    private var selfDescriptor: Any? = null

    @Volatile
    var cached: List<LoadedAddonInfo> = emptyList()
        private set

    fun setSelf(desc: Any) {
        selfDescriptor = desc
    }

    fun refresh(): List<LoadedAddonInfo> {
        val map = linkedMapOf<String, LoadedAddonInfo>()
        selfDescriptor?.let { d ->
            val info = fromDescriptor(d)
            map[info.id] = info
        }
        collectFromManiacApi().forEach { info -> map[info.id] = info }

        val dirs = listOf(File("maniaccore/addons"), File("run/maniaccore/addons"))
        for (dir in dirs) {
            if (!dir.isDirectory) continue
            val jars = dir.listFiles { f -> f.isFile && f.name.endsWith(".jar", ignoreCase = true) } ?: continue
            for (jar in jars.sortedBy { it.name }) {
                readPluginPropertiesFromJar(jar)?.let { info -> map.putIfAbsent(info.id, info) }
            }
        }
        cached = map.values.sortedBy { it.name.lowercase() }
        return cached
    }

    private fun fromDescriptor(d: Any): LoadedAddonInfo {
        val id = readProp(d, "id", "getId") ?: "unknown"
        val name = readProp(d, "name", "getName") ?: id
        val version = readProp(d, "version", "getVersion") ?: "1.0.0"
        val env = readProp(d, "environment", "getEnvironment") ?: "both"
        val authors = readListOrString(d, "authors", "getAuthors") ?: "—"
        val desc = readProp(d, "description", "getDescription") ?: "Модуль ManiacCore"
        val deps = readListOrString(d, "depends", "getDepends") ?: ""
        return LoadedAddonInfo(id, name, version, env, authors, desc, deps)
    }

    private fun collectFromManiacApi(): List<LoadedAddonInfo> {
        val result = mutableListOf<LoadedAddonInfo>()
        runCatching {
            val apiClass = ManiacApi::class.java
            val candidates = listOf("addons", "getAddons", "addonManager", "getAddonManager", "loadedAddons")
            for (mName in candidates) {
                val method = apiClass.methods.firstOrNull { it.name == mName && it.parameterCount == 0 } ?: continue
                val value = method.invoke(ManiacApi) ?: continue
                extractAddonsFromContainer(value, result)
                if (result.isNotEmpty()) break
            }
        }
        return result
    }

    private fun extractAddonsFromContainer(container: Any, out: MutableList<LoadedAddonInfo>) {
        if (container is Iterable<*>) {
            for (item in container) if (item != null) extractSingleAddon(item, out)
            return
        }
        if (container is Map<*, *>) {
            for (item in container.values) if (item != null) extractSingleAddon(item, out)
            return
        }
        val subMethods = listOf("loaded", "getLoaded", "addons", "getAddons", "all", "getAll", "descriptors", "getDescriptors")
        for (mName in subMethods) {
            val m = container::class.java.methods.firstOrNull { it.name == mName && it.parameterCount == 0 } ?: continue
            val sub = runCatching { m.invoke(container) }.getOrNull() ?: continue
            if (sub !== container) {
                extractAddonsFromContainer(sub, out)
                if (out.isNotEmpty()) return
            }
        }
    }

    private fun extractSingleAddon(item: Any, out: MutableList<LoadedAddonInfo>) {
        val descObj = runCatching {
            item::class.java.methods.firstOrNull {
                (it.name == "descriptor" || it.name == "getDescriptor") && it.parameterCount == 0
            }?.invoke(item)
        }.getOrNull() ?: item
        readProp(descObj, "id", "getId") ?: return
        out.add(fromDescriptor(descObj))
    }

    private fun readProp(obj: Any, vararg names: String): String? {
        for (n in names) {
            runCatching {
                val m = obj::class.java.methods.firstOrNull { it.name == n && it.parameterCount == 0 }
                if (m != null) return m.invoke(obj)?.toString()
            }
        }
        return null
    }

    private fun readListOrString(obj: Any, vararg names: String): String? {
        for (n in names) {
            runCatching {
                val m = obj::class.java.methods.firstOrNull { it.name == n && it.parameterCount == 0 } ?: return@runCatching
                return when (val v = m.invoke(obj)) {
                    is Iterable<*> -> v.filterNotNull().joinToString(", ")
                    is Array<*> -> v.filterNotNull().joinToString(", ")
                    else -> v?.toString()
                }
            }
        }
        return null
    }

    private fun readPluginPropertiesFromJar(jar: File): LoadedAddonInfo? {
        return runCatching {
            ZipFile(jar).use { zip ->
                val entry = zip.getEntry("META-INF/plugin.properties") ?: return null
                val props = Properties()
                zip.getInputStream(entry).use { stream ->
                    InputStreamReader(stream, Charsets.UTF_8).use { reader -> props.load(reader) }
                }
                val id = props.getProperty("id")?.trim()?.takeIf { it.isNotEmpty() } ?: return null
                LoadedAddonInfo(
                    id = id,
                    name = props.getProperty("name")?.trim()?.ifEmpty { id } ?: id,
                    version = props.getProperty("version")?.trim()?.ifEmpty { "1.0.0" } ?: "1.0.0",
                    environment = props.getProperty("environment")?.trim()?.ifEmpty { "both" } ?: "both",
                    authors = props.getProperty("authors")?.trim()?.ifEmpty { "—" } ?: "—",
                    description = props.getProperty("description")?.trim()?.ifEmpty { "Аддон ManiacCore" } ?: "Аддон ManiacCore",
                    depends = props.getProperty("depends")?.trim() ?: ""
                )
            }
        }.getOrNull()
    }
}

/* ============================================================
   УНИВЕРСАЛЬНЫЙ ДОСТУП К НАСТРОЙКАМ MINECRAFT (1.21.10 SAFE)
   ============================================================ */
object McOptionsBridge {

    @Suppress("UNCHECKED_CAST")
    fun findOption(vararg methodNames: String): OptionInstance<Any?>? {
        val opts = Minecraft.getInstance().options
        for (name in methodNames) {
            val m = opts.javaClass.methods.firstOrNull { it.name == name && it.parameterCount == 0 } ?: continue
            val res = runCatching { m.invoke(opts) }.getOrNull()
            if (res is OptionInstance<*>) {
                return res as OptionInstance<Any?>
            }
        }
        return null
    }

    fun isModelPartEnabled(part: PlayerModelPart): Boolean {
        val opts = Minecraft.getInstance().options
        return runCatching {
            val m = opts.javaClass.methods.firstOrNull {
                it.name == "isModelPartEnabled" && it.parameterCount == 1
            } ?: return@runCatching true
            m.invoke(opts, part) as? Boolean ?: true
        }.getOrDefault(true)
    }

    fun toggleModelPart(part: PlayerModelPart) {
        val opts = Minecraft.getInstance().options
        val next = !isModelPartEnabled(part)
        runCatching {
            val setM = opts.javaClass.methods.firstOrNull { it.name == "setModelPart" && it.parameterCount == 2 }
            if (setM != null) {
                setM.invoke(opts, part, next)
            } else {
                val togM = opts.javaClass.methods.firstOrNull { it.name == "toggleModelPart" && it.parameterCount == 2 }
                togM?.invoke(opts, part, next)
            }
        }
        opts.save()
    }

    fun openReflectScreen(classNames: List<String>, fallbackParent: Screen) {
        val mc = Minecraft.getInstance()
        for (cn in classNames) {
            val opened = runCatching {
                val cls = Class.forName(cn)
                val ctor2 = cls.constructors.firstOrNull {
                    it.parameterCount == 2 && Screen::class.java.isAssignableFrom(it.parameterTypes[0])
                }
                val screen = when {
                    ctor2 != null -> {
                        val p2 = ctor2.parameterTypes[1]
                        val arg2: Any? = when {
                            p2.isAssignableFrom(mc.options.javaClass) -> mc.options
                            p2.isAssignableFrom(mc.languageManager.javaClass) -> mc.languageManager
                            else -> null
                        }
                        if (arg2 != null) ctor2.newInstance(fallbackParent, arg2) as Screen else null
                    }
                    else -> {
                        val ctor1 = cls.constructors.firstOrNull {
                            it.parameterCount == 1 && Screen::class.java.isAssignableFrom(it.parameterTypes[0])
                        }
                        ctor1?.newInstance(fallbackParent) as? Screen
                    }
                }
                if (screen != null) {
                    mc.setScreen(screen)
                    true
                } else false
            }.getOrDefault(false)
            if (opened) return
        }
        // Запасной вариант — открыть ванильный OptionsScreen без перехвата
        WebUi.bypassOptionsIntercept = true
        mc.setScreen(OptionsScreen(fallbackParent, mc.options))
        WebUi.bypassOptionsIntercept = false
    }

    fun disconnectToMenu() {
        val mc = Minecraft.getInstance()
        runCatching {
            val lvl = mc.level
            if (lvl != null) {
                val d1 = lvl.javaClass.methods.firstOrNull { it.name == "disconnect" && it.parameterCount == 1 }
                val d0 = lvl.javaClass.methods.firstOrNull { it.name == "disconnect" && it.parameterCount == 0 }
                if (d1 != null) d1.invoke(lvl, Component.translatable("multiplayer.disconnect.quitting"))
                else d0?.invoke(lvl)
            }
        }
        runCatching {
            val msgScreen = GenericMessageScreen(Component.translatable("menu.savingLevel"))
            val m0 = mc.javaClass.methods.firstOrNull { it.name == "disconnect" && it.parameterCount == 0 }
            val m1 = mc.javaClass.methods.firstOrNull { it.name == "disconnect" && it.parameterCount == 1 }
            val m2 = mc.javaClass.methods.firstOrNull { it.name == "disconnect" && it.parameterCount == 2 }
            when {
                m0 != null -> m0.invoke(mc)
                m1 != null -> m1.invoke(mc, msgScreen)
                m2 != null -> m2.invoke(mc, msgScreen, false)
            }
        }
        mc.setScreen(WebUiMainScreen())
    }
}

object WebUi {

    const val PORT = 27442
    const val RESOURCE_ROOT = "menu"

    private val gson = GsonBuilder().create()

    @Volatile
    var bypassOptionsIntercept = false

    val pages = linkedMapOf(
        "main" to "menu.html",
        "addons" to "addons.html",
        "settings" to "settings.html"
    )

    val customHandlers = linkedMapOf<String, (String) -> Unit>()
    private var server: HttpServer? = null

    @Volatile
    private var replacedOnce = false

    fun start() {
        if (server != null) return
        runCatching {
            server = HttpServer.create(InetSocketAddress("127.0.0.1", PORT), 0).apply {
                createContext("/") { exchange -> route(exchange) }
                setExecutor(null)
                start()
            }
            LOG.info("[ManiacWebUI] Сервер запущен: http://127.0.0.1:{}", PORT)
        }.onFailure { err ->
            LOG.warn("[ManiacWebUI] HTTP порт {} недоступен: {}", PORT, err.message)
        }
    }

    fun stop() {
        runCatching { server?.stop(0) }
        server = null
    }

    fun resetFallback() {
        replacedOnce = false
    }

    fun tickFallback() {
        if (replacedOnce) return
        val mc = Minecraft.getInstance()
        if (mc.screen is TitleScreen) {
            replacedOnce = true
            mc.setScreen(WebUiMainScreen())
        }
    }

    fun openBrowser() {
        val url = "http://127.0.0.1:$PORT"
        val os = System.getProperty("os.name").lowercase()
        when {
            os.contains("linux") -> runCatching { ProcessBuilder("xdg-open", url).start() }
            os.contains("mac") -> runCatching { ProcessBuilder("open", url).start() }
            Desktop.isDesktopSupported() -> runCatching { Desktop.getDesktop().browse(URI(url)) }
        }
    }

    private fun route(exchange: HttpExchange) {
        try {
            val path = exchange.requestURI.path
            when {
                exchange.requestMethod.equals("POST", true) && path.startsWith("/action/") -> {
                    exchange.sendResponseHeaders(204, -1)
                    exchange.close()
                    dispatch(path.removePrefix("/action/").take(96))
                }
                path == "/" || path == "/index.html" || path == "/menu.html" ->
                    serveStatic(exchange, "$RESOURCE_ROOT/menu.html")
                path == "/addons.html" ->
                    serveStatic(exchange, "$RESOURCE_ROOT/addons.html")
                path == "/settings.html" ->
                    serveStatic(exchange, "$RESOURCE_ROOT/settings.html")
                path == "/api/state" ->
                    serveBody(exchange, stateJson().toByteArray(Charsets.UTF_8), "application/json; charset=UTF-8")
                path == "/api/addons" -> {
                    val json = gson.toJson(AddonRegistry.refresh())
                    serveBody(exchange, json.toByteArray(Charsets.UTF_8), "application/json; charset=UTF-8")
                }
                path.startsWith("/page/") -> {
                    val id = path.removePrefix("/page/").take(48)
                    val file = pages[id] ?: return serve404(exchange, "Unknown page: $id")
                    serveStatic(exchange, "$RESOURCE_ROOT/$file")
                }
                else -> {
                    val safe = path.removePrefix("/")
                    if (safe.isEmpty() || safe.contains("..") || !safe.matches(Regex("[A-Za-z0-9._/-]+"))) {
                        serve404(exchange, "Not found")
                    } else {
                        serveStatic(exchange, "$RESOURCE_ROOT/$safe")
                    }
                }
            }
        } catch (e: Exception) {
            LOG.warn("[ManiacWebUI] Ошибка HTTP-запроса: {}", e.toString())
            runCatching { exchange.sendResponseHeaders(500, -1); exchange.close() }
        }
    }

    private fun serveStatic(exchange: HttpExchange, resourcePath: String) {
        val bytes = WebUi::class.java.classLoader.getResourceAsStream(resourcePath)?.use { it.readBytes() }
            ?: return serve404(exchange, "Missing resource: $resourcePath")
        serveBody(exchange, bytes, contentTypeOf(resourcePath))
    }

    private fun serveBody(exchange: HttpExchange, data: ByteArray, contentType: String) {
        exchange.responseHeaders.set("Content-Type", contentType)
        exchange.responseHeaders.set("Cache-Control", "no-store")
        exchange.sendResponseHeaders(200, data.size.toLong())
        exchange.responseBody.use { it.write(data) }
    }

    private fun serve404(exchange: HttpExchange, message: String) {
        val html = "<!doctype html><meta charset=\"utf-8\"><body style=\"background:#07080c;color:#ff2e54;" +
                "font-family:sans-serif;padding:40px\">404 // $message</body>"
        serveBody(exchange, html.toByteArray(Charsets.UTF_8), "text/html; charset=UTF-8")
    }

    private fun contentTypeOf(path: String): String = when (path.substringAfterLast('.').lowercase()) {
        "html" -> "text/html; charset=UTF-8"
        "css" -> "text/css; charset=UTF-8"
        "js" -> "text/javascript; charset=UTF-8"
        "json" -> "application/json; charset=UTF-8"
        "png" -> "image/png"
        "svg" -> "image/svg+xml"
        else -> "application/octet-stream"
    }

    fun dispatch(action: String) {
        Minecraft.getInstance().execute { handleAction(action) }
    }

    private fun handleAction(actionRaw: String) {
        val mc = Minecraft.getInstance()
        val action = when (actionRaw) {
            "play" -> "vanilla:multiplayer"
            "solo" -> "vanilla:solo"
            "addons" -> "nav:addons"
            "settings" -> "nav:settings"
            "exit" -> "vanilla:quit"
            else -> actionRaw
        }
        when {
            action.startsWith("nav:") -> when (action.removePrefix("nav:")) {
                "main" -> mc.setScreen(WebUiMainScreen())
                "addons" -> mc.setScreen(WebUiAddonsScreen(currentParent()))
                "settings" -> mc.setScreen(WebUiSettingsScreen(currentParent()))
            }
            action.startsWith("vanilla:") -> when (action.removePrefix("vanilla:")) {
                "multiplayer" -> mc.setScreen(JoinMultiplayerScreen(currentParent()))
                "solo" -> mc.setScreen(SelectWorldScreen(currentParent()))
                "options" -> {
                    bypassOptionsIntercept = true
                    mc.setScreen(OptionsScreen(currentParent(), mc.options))
                    bypassOptionsIntercept = false
                }
                "quit" -> mc.stop()
            }
            action == "web:open" -> openBrowser()
            action.startsWith("opt:") -> handleOption(action.removePrefix("opt:"))
            customHandlers.containsKey(action) -> customHandlers[action]?.invoke(action)
        }
    }

    private fun currentParent(): Screen = Minecraft.getInstance().screen ?: WebUiMainScreen()

    private fun handleOption(opt: String) {
        val mc = Minecraft.getInstance()
        val (name, dir) = when {
            opt.endsWith(":+") -> opt.dropLast(2) to 1
            opt.endsWith(":-") -> opt.dropLast(2) to -1
            else -> opt to 0
        }
        when (name) {
            "fullscreen" -> {
                val target = !mc.options.fullscreen().get()
                mc.options.fullscreen().set(target)
                if (mc.window.isFullscreen != target) mc.window.toggleFullScreen()
            }
            "vsync" -> mc.options.enableVsync().set(!mc.options.enableVsync().get())
            "bobbing" -> mc.options.bobView().set(!mc.options.bobView().get())
            "fov" -> mc.options.fov().set((mc.options.fov().get() + dir * 5).coerceIn(30, 110))
            "gui" -> {
                val s = mc.options.guiScale().get()
                val n = if (dir >= 0) (if (s >= 4) 0 else s + 1) else (if (s <= 0) 4 else s - 1)
                mc.options.guiScale().set(n)
                mc.resizeDisplay()
            }
            "brightness" -> mc.options.gamma().set((mc.options.gamma().get() + dir * 0.1).coerceIn(0.0, 1.0))
            "volume" -> {
                val o = mc.options.getSoundSourceOptionInstance(SoundSource.MASTER)
                o.set((o.get() + dir * 0.1).coerceIn(0.0, 1.0))
            }
        }
        mc.options.save()
    }

    private fun stateJson(): String {
        val mc = Minecraft.getInstance()
        val master = mc.options.getSoundSourceOptionInstance(SoundSource.MASTER).get()
        return gson.toJson(
            mapOf(
                "fov" to mc.options.fov().get(),
                "gui" to mc.options.guiScale().get(),
                "gamma" to (mc.options.gamma().get() * 100).toInt(),
                "fullscreen" to mc.options.fullscreen().get(),
                "vsync" to mc.options.enableVsync().get(),
                "volume" to (master * 100).toInt()
            )
        )
    }
}