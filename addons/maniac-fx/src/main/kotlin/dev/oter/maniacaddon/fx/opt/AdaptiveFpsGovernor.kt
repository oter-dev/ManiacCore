package dev.oter.maniacaddon.fx.opt

import dev.oter.maniacaddon.fx.config.FxConfig
import dev.oter.maniacaddon.fx.config.QualityMode
import kotlin.math.max
import kotlin.math.min

enum class RenderTier(
    val label: String,
    val particleRateScale: Float,
    val particleBudget: Int,
    val beamSegmentsScale: Float,
    val trailEnabled: Boolean,
    val subEmitsEnabled: Boolean,
    val maxDistMultiplier: Float
) {
    ULTRA("ULTRA", 1.0f, 4096, 1.0f, true, true, 1.0f),
    HIGH("HIGH", 0.85f, 3072, 0.85f, true, true, 0.9f),
    BALANCED("BALANCED", 0.60f, 2048, 0.60f, true, true, 0.75f),
    PERFORMANCE("PERF", 0.35f, 1024, 0.40f, true, false, 0.55f),
    POTATO("MINIMAL", 0.18f, 400, 0.25f, false, false, 0.35f)
}

object AdaptiveFpsGovernor {
    private var lastFrameNanos = 0L
    private val historyMs = FloatArray(120)
    private var historyIndex = 0
    private var historyCount = 0

    var emaFrameMs: Float = 16.6f
        private set
    var emaFps: Float = 60.0f
        private set
    var onePercentLowFps: Float = 60.0f
        private set
    var activeTier: RenderTier = RenderTier.ULTRA
        private set

    private var tierCooldownFrames = 0

    fun recordFrame() {
        val now = System.nanoTime()
        if (lastFrameNanos == 0L) {
            lastFrameNanos = now
            return
        }
        val rawMs = ((now - lastFrameNanos) / 1_000_000.0).toFloat().coerceIn(0.5f, 500f)
        lastFrameNanos = now

        emaFrameMs = emaFrameMs * 0.92f + rawMs * 0.08f
        emaFps = if (emaFrameMs > 0.01f) 1000f / emaFrameMs else 0f

        historyMs[historyIndex] = rawMs
        historyIndex = (historyIndex + 1) % historyMs.size
        if (historyCount < historyMs.size) historyCount++

        if (historyIndex == 0 && historyCount >= 30) {
            // Считаем 1% low без аллокаций через частичный поиск максимума
            var worst = 0f
            var secondWorst = 0f
            for (i in 0 until historyCount) {
                val v = historyMs[i]
                if (v > worst) {
                    secondWorst = worst
                    worst = v
                } else if (v > secondWorst) {
                    secondWorst = v
                }
            }
            onePercentLowFps = if (secondWorst > 0.1f) 1000f / secondWorst else emaFps
        }

        updateTier()
    }

    private fun updateTier() {
        val forced = when (FxConfig.current.qualityMode) {
            QualityMode.ULTRA -> RenderTier.ULTRA
            QualityMode.BALANCED -> RenderTier.BALANCED
            QualityMode.PERFORMANCE -> RenderTier.PERFORMANCE
            QualityMode.POTATO -> RenderTier.POTATO
            QualityMode.AUTO -> null
        }
        if (forced != null) {
            activeTier = forced
            return
        }

        if (tierCooldownFrames > 0) {
            tierCooldownFrames--
            return
        }

        val targetMs = 1000f / FxConfig.current.targetFps.coerceAtLeast(30)
        val shadersPenalty = if (ShaderCompat.isShaderPackActive()) 1.05f else 1.0f

        val next = when {
            emaFrameMs > targetMs * 1.9f * shadersPenalty -> {
                RenderTier.entries[min(activeTier.ordinal + 1, RenderTier.entries.lastIndex)]
            }
            emaFrameMs > targetMs * 1.25f * shadersPenalty -> {
                if (activeTier.ordinal < RenderTier.PERFORMANCE.ordinal) {
                    RenderTier.entries[activeTier.ordinal + 1]
                } else activeTier
            }
            emaFrameMs < targetMs * 0.85f -> {
                RenderTier.entries[max(activeTier.ordinal - 1, 0)]
            }
            else -> activeTier
        }

        if (next != activeTier) {
            activeTier = next
            tierCooldownFrames = 90 // ~1.5-3 сек гистерезиса, чтобы картинка не дёргалась
        }
    }

    fun reset() {
        lastFrameNanos = 0L
        historyCount = 0
        historyIndex = 0
        emaFrameMs = 16.6f
        emaFps = 60f
        onePercentLowFps = 60f
        activeTier = RenderTier.ULTRA
    }
}