package dev.oter.maniacaddon.emotes.engine

import dev.oter.maniacaddon.emotes.math.BoneTransform
import dev.oter.maniaccore.common.utils.math.Vec3f
import dev.oter.maniacaddon.emotes.rig.BoneId
import java.util.EnumMap
import kotlin.math.sin

object ProceduralModifiers {

    fun applyAll(
        state: PlayerAnimationState,
        partialTick: Float,
        timeSec: Float,
        pose: EnumMap<BoneId, BoneTransform>
    ) {
        val isPanic = state.activeEmoteId == "panic" || state.activeEmoteId == "catch_breath"
        val breathFreq = if (isPanic) 6.4f else 2.2f
        val breathAmp = if (isPanic) 2.5f else 1.0f

        val breathWave = sin(timeSec * breathFreq) * 0.7f + sin(timeSec * breathFreq * 2f - 0.6f) * 0.3f
        val chestScale = 1f + breathWave * 0.014f * breathAmp

        add(pose, BoneId.TORSO, BoneTransform(
            rotDeg = Vec3f(breathWave * 1.4f * breathAmp, 0f, 0f),
            scale = Vec3f(chestScale, 1f, chestScale)
        ))
        add(pose, BoneId.RIGHT_UPPER_ARM, BoneTransform(
            offsetPx = Vec3f(0f, -breathWave * 0.22f * breathAmp, 0f),
            rotDeg = Vec3f(0f, 0f, breathWave * 1.6f * breathAmp)
        ))
        add(pose, BoneId.LEFT_UPPER_ARM, BoneTransform(
            offsetPx = Vec3f(0f, -breathWave * 0.22f * breathAmp, 0f),
            rotDeg = Vec3f(0f, 0f, -breathWave * 1.6f * breathAmp)
        ))

        val yawLag = state.cameraYawSpring.sample(partialTick).coerceIn(-28f, 28f)
        val pitchLag = state.cameraPitchSpring.sample(partialTick).coerceIn(-20f, 20f)

        add(pose, BoneId.TORSO, BoneTransform(
            rotDeg = Vec3f(pitchLag * 0.15f, yawLag * 0.28f, yawLag * 0.12f)
        ))
        add(pose, BoneId.RIGHT_UPPER_ARM, BoneTransform(
            rotDeg = Vec3f(pitchLag * 0.35f, yawLag * 0.40f, -yawLag * 0.25f)
        ))
        add(pose, BoneId.RIGHT_FOREARM, BoneTransform(
            rotDeg = Vec3f(pitchLag * 0.45f, yawLag * 0.55f, 0f)
        ))
        add(pose, BoneId.LEFT_UPPER_ARM, BoneTransform(
            rotDeg = Vec3f(pitchLag * 0.35f, yawLag * 0.40f, -yawLag * 0.25f)
        ))
        add(pose, BoneId.LEFT_FOREARM, BoneTransform(
            rotDeg = Vec3f(pitchLag * 0.45f, yawLag * 0.55f, 0f)
        ))

        val speedLean = state.speedLeanSpring.sample(partialTick)
        val bankAngle = state.turnBankSpring.sample(partialTick)
        add(pose, BoneId.TORSO, BoneTransform(
            rotDeg = Vec3f(speedLean, 0f, bankAngle)
        ))
        add(pose, BoneId.HEAD, BoneTransform(
            rotDeg = Vec3f(-speedLean * 0.55f, yawLag * 0.25f, -bankAngle * 0.6f)
        ))
    }

    private fun add(pose: EnumMap<BoneId, BoneTransform>, bone: BoneId, delta: BoneTransform) {
        pose[bone] = (pose[bone] ?: BoneTransform.IDENTITY).add(delta, 1f)
    }
}