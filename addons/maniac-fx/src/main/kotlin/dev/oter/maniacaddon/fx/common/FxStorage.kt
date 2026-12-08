package dev.oter.maniacaddon.fx.common

import com.google.gson.Gson
import com.google.gson.GsonBuilder
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths

object FxStorage {
    private val gson: Gson = GsonBuilder().setPrettyPrinting().create()
    private val presetsDir: Path = Paths.get("maniaccore", "fx_presets")

    fun ensureDir() {
        runCatching { Files.createDirectories(presetsDir) }
    }

    fun toJson(spec: FxEffectSpec): String = gson.toJson(spec)

    fun fromJson(json: String): FxEffectSpec? = runCatching {
        gson.fromJson(json, FxEffectSpec::class.java)
    }.getOrNull()

    fun saveUserPreset(spec: FxEffectSpec): Boolean = runCatching {
        ensureDir()
        val safeId = spec.id.replace(Regex("[^a-zA-Z0-9_\\-]"), "_")
        val file = presetsDir.resolve("$safeId.fx.json")
        Files.writeString(file, toJson(spec.copy(id = safeId, builtIn = false)), StandardCharsets.UTF_8)
        true
    }.getOrDefault(false)

    fun deleteUserPreset(id: String): Boolean = runCatching {
        val file = presetsDir.resolve("$id.fx.json")
        Files.deleteIfExists(file)
    }.getOrDefault(false)

    fun loadAllUserPresets(): List<FxEffectSpec> {
        ensureDir()
        if (!Files.isDirectory(presetsDir)) return emptyList()
        return runCatching {
            Files.list(presetsDir).use { stream ->
                stream.filter { it.toString().endsWith(".fx.json") }
                    .map { path ->
                        runCatching {
                            val raw = Files.readString(path, StandardCharsets.UTF_8)
                            fromJson(raw)?.copy(builtIn = false)
                        }.getOrNull()
                    }
                    .toList()
                    .filterNotNull()
            }
        }.getOrDefault(emptyList())
    }
}