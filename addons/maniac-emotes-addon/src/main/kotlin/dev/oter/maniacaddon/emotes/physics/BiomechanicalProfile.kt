package dev.oter.maniacaddon.emotes.physics

import dev.oter.maniaccore.kinematics.MotionCurves

class BiomechanicalProfile {
    var postureSlouchDeg: Float = 0f
    var pelvisDropPx: Float = 0f
    var breathFreq: Float = 2.1f
    var breathAmp: Float = 1.0f
    var tremorAmp: Float = 0.06f
    var cadenceScale: Float = 1.0f
    var strideScale: Float = 1.0f
    var limpAsymmetry: Float = 0f
    var shoulderHunchDeg: Float = 0f
    var swayAmplitude: Float = 1.0f

    fun evaluateFromState(
        loadW: Float,
        fatigueW: Float,
        sneakW: Float,
        healthRatio: Float,
        coldWetW: Float,
        maniacW: Float,
        panicActive: Boolean
    ) {
        val injuryW = MotionCurves.smootherstep(0.60f, 0.15f, healthRatio)
        val panicW = if (panicActive) 1f else 0f

        postureSlouchDeg = loadW * 13f + fatigueW * 11f + injuryW * 9f + coldWetW * 5f - maniacW * 3f
        pelvisDropPx = loadW * 0.5f + fatigueW * 0.45f + injuryW * 0.7f
        breathFreq = 2.0f + fatigueW * 5.0f + loadW * 1.4f + panicW * 3.8f + coldWetW * 1.2f
        breathAmp = 1.0f + fatigueW * 2.2f + loadW * 0.65f + panicW * 1.6f
        tremorAmp = 0.05f + fatigueW * 1.75f + coldWetW * 0.75f + injuryW * 0.55f + panicW * 1.15f
        cadenceScale = (1f - 0.34f * loadW.coerceIn(0f, 1f) - 0.18f * fatigueW - 0.16f * injuryW).coerceIn(0.45f, 1.15f)
        strideScale = (1f - 0.25f * sneakW - 0.30f * loadW - 0.15f * fatigueW - 0.22f * injuryW).coerceIn(0.42f, 1.15f)
        limpAsymmetry = injuryW
        shoulderHunchDeg = loadW * 9f + fatigueW * 6f + coldWetW * 11f + injuryW * 7f
        swayAmplitude = 1f + fatigueW * 0.5f + injuryW * 0.6f
    }
}