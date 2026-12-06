package dev.oter.maniaccore.api.interact

import dev.oter.maniaccore.api.state.Disposable
import dev.oter.maniaccore.api.ui.HollowTheme

data class PromptInfo(
    val keyLabel: String = "F",
    val subject: String,
    val action: String,
    val accentColor: Int = HollowTheme.ACCENT_EMERALD,
    val worldX: Double? = null,
    val worldY: Double? = null,
    val worldZ: Double? = null,
    val onTrigger: () -> Unit
)

data class SpatialMarkerTarget(
    val worldX: Double,
    val worldY: Double,
    val worldZ: Double
)

interface InteractionPromptService {
    fun registerProvider(id: String, priority: Int, provider: () -> PromptInfo?): Disposable
    fun registerMarkerScanner(id: String, scanner: () -> List<SpatialMarkerTarget>): Disposable
    fun currentPrompt(): PromptInfo?
    fun nearbyDots(): List<SpatialMarkerTarget>
}

interface VentStateService {
    fun isPlayerInVent(playerId: java.util.UUID): Boolean
    fun isLocalPlayerInVent(): Boolean
}