package dev.oter.maniaccore.client.ui

import dev.oter.maniaccore.api.ManiacApi
import dev.oter.maniaccore.api.event.BlixBalanceChangedEvent
import dev.oter.maniaccore.api.event.PlayerProfileSyncedEvent
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

object BlixHudAnimator {
    data class AbsorbingOrb(
        val startXRatio: Float,
        val startYRatio: Float,
        val curveOffset: Float,
        val createdMs: Long,
        val durationMs: Long
    )

    private var lastKnownBalance: Int? = null
    var popupUntilMs: Long = 0L
        private set
    var lastDelta: Int = 0
        private set
    val orbs = mutableListOf<AbsorbingOrb>()

    // Клиентская стамина (0..maxStamina), обновляется плавно в ClientEvents
    @Volatile
    var currentStamina: Float = 100f

    fun init() {
        ManiacApi.events.subscribe<PlayerProfileSyncedEvent> { event ->
            val old = lastKnownBalance
            val next = event.profile.blix
            lastKnownBalance = next
            if (old != null && next > old) {
                triggerPickup(next - old)
            }
        }
        ManiacApi.events.subscribe<BlixBalanceChangedEvent> { event ->
            if (event.newBalance > event.oldBalance) {
                triggerPickup(event.newBalance - event.oldBalance)
            }
        }
    }

    fun triggerPickup(delta: Int) {
        val now = System.currentTimeMillis()
        lastDelta = delta
        popupUntilMs = now + 3600L

        val count = delta.coerceIn(3, 10)
        for (i in 0 until count) {
            val angle = Random.nextDouble(0.0, Math.PI * 2.0)
            val rx = 0.5f + (cos(angle) * 0.14).toFloat()
            val ry = 0.56f + (sin(angle) * 0.14).toFloat()
            orbs += AbsorbingOrb(
                startXRatio = rx,
                startYRatio = ry,
                curveOffset = Random.nextFloat() * 50f - 25f,
                createdMs = now + i * 55L,
                durationMs = 560L + i * 35L
            )
        }
    }

    fun cleanupExpired(nowMs: Long) {
        orbs.removeIf { nowMs > it.createdMs + it.durationMs + 50L }
    }
}