package dev.oter.maniacaddon.fx.config

import com.google.gson.JsonObject

enum class QualityMode(val displayName: String) {
    AUTO("Авто (Адаптивный)"),
    ULTRA("Ультра"),
    BALANCED("Баланс"),
    PERFORMANCE("Производительность"),
    POTATO("Макс. FPS");

    companion object {
        fun fromName(raw: String): QualityMode? =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) }
    }
}

data class FxConfig(
    var qualityMode: QualityMode = QualityMode.AUTO,
    var targetFps: Int = 60,
    var showProfilerHud: Boolean = false,
    var autoOptimizeVanilla: Boolean = true,
    var gamePhaseFxEnabled: Boolean = true,
    var screenEffectsEnabled: Boolean = true,
    var cameraShakeScale: Float = 1.0f,
    var maxViewDistance: Float = 72.0f
) {
    fun toJson(): JsonObject = JsonObject().apply {
        addProperty("qualityMode", qualityMode.name)
        addProperty("targetFps", targetFps)
        addProperty("showProfilerHud", showProfilerHud)
        addProperty("autoOptimizeVanilla", autoOptimizeVanilla)
        addProperty("gamePhaseFxEnabled", gamePhaseFxEnabled)
        addProperty("screenEffectsEnabled", screenEffectsEnabled)
        addProperty("cameraShakeScale", cameraShakeScale)
        addProperty("maxViewDistance", maxViewDistance)
    }

    fun applyFrom(json: JsonObject) {
        json.get("qualityMode")?.asString?.let { QualityMode.fromName(it) }?.let { qualityMode = it }
        json.get("targetFps")?.asInt?.let { targetFps = it.coerceIn(30, 240) }
        json.get("showProfilerHud")?.asBoolean?.let { showProfilerHud = it }
        json.get("autoOptimizeVanilla")?.asBoolean?.let { autoOptimizeVanilla = it }
        json.get("gamePhaseFxEnabled")?.asBoolean?.let { gamePhaseFxEnabled = it }
        json.get("screenEffectsEnabled")?.asBoolean?.let { screenEffectsEnabled = it }
        json.get("cameraShakeScale")?.asFloat?.let { cameraShakeScale = it.coerceIn(0f, 2f) }
        json.get("maxViewDistance")?.asFloat?.let { maxViewDistance = it.coerceIn(16f, 160f) }
    }

    companion object {
        val current = FxConfig()
    }
}