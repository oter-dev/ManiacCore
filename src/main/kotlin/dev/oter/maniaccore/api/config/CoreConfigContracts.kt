package dev.oter.maniaccore.api.config

import dev.oter.maniaccore.api.state.ReactiveState

data class CoreConfigData(
    val disableOffhandSwap: Boolean = true,
    val ventAdminCanUse: Boolean = true,
    val ventPeekMaxYaw: Float = 26f,
    val ventPeekMaxPitch: Float = 16f,
    val maxStamina: Float = 100f,
    val staminaSprintDrainPerSec: Float = 9.0f,
    val staminaJumpCost: Float = 14.0f,
    val staminaRegenIdlePerSec: Float = 6.5f,
    val staminaRegenWalkPerSec: Float = 3.5f,
    val staminaExhaustedRegenPerSec: Float = 2.4f,
    val staminaRegenDelayMs: Long = 900L,
    val staminaExhaustedDelayMs: Long = 1800L,
    val staminaExhaustedThreshold: Float = 30.0f,
    val blixTaskReward: Int = 25,
    val blixKillReward: Int = 50,
    val preparationSeconds: Int = 30,
    val huntSeconds: Int = 240
)

interface CoreConfigService {
    val config: ReactiveState<CoreConfigData>
    fun updateConfig(mutator: (CoreConfigData) -> CoreConfigData)
}