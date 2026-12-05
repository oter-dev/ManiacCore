package dev.oter.maniaccore.api.config

import dev.oter.maniaccore.api.state.ReactiveState

data class CoreConfigData(
    val disableOffhandSwap: Boolean = true,
    val ventAdminCanUse: Boolean = true,
    val ventPeekMaxYaw: Float = 26f,
    val ventPeekMaxPitch: Float = 16f,
    val maxStamina: Float = 100f,
    val staminaDrainPerSec: Float = 22f,
    val staminaRegenPerSec: Float = 16f,
    val blixTaskReward: Int = 25,
    val blixKillReward: Int = 50,
    val preparationSeconds: Int = 30,
    val huntSeconds: Int = 240
)

interface CoreConfigService {
    val config: ReactiveState<CoreConfigData>
    fun updateConfig(mutator: (CoreConfigData) -> CoreConfigData)
}