package dev.oter.maniaccore.api.interact

import dev.oter.maniaccore.api.state.Disposable
import dev.oter.maniaccore.api.ui.HollowTheme

data class PromptInfo(
    val keyLabel: String = "F",
    val subject: String,
    val action: String,
    val accentColor: Int = HollowTheme.ACCENT_EMERALD,
    val onTrigger: () -> Unit
)

interface InteractionPromptService {
    fun registerProvider(id: String, priority: Int, provider: () -> PromptInfo?): Disposable
    fun currentPrompt(): PromptInfo?
}

interface VentStateService {
    fun isPlayerInVent(playerId: java.util.UUID): Boolean
    fun isLocalPlayerInVent(): Boolean
}