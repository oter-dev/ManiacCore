package dev.oter.maniacaddon.emotes.engine

import dev.oter.maniacaddon.emotes.content.OterAnimations
import dev.oter.maniacaddon.emotes.math.BoneTransform
import dev.oter.maniaccore.common.utils.math.SpringDamper1D
import dev.oter.maniaccore.common.utils.math.Vec3f
import dev.oter.maniacaddon.emotes.rig.BoneId
import java.util.EnumMap
import kotlin.math.exp
import kotlin.math.pow

enum class AnimLayer {
    LOCOMOTION,
    ACTION,
    EMOTE
}

enum class EasingCurve {
    LINEAR,
    SMOOTHSTEP,
    CUBIC_OUT,
    SPRING_OVERSHOOT;

    fun eval(tRaw: Float): Float {
        val t = tRaw.coerceIn(0f, 1f)
        return when (this) {
            LINEAR -> t
            SMOOTHSTEP -> t * t * (3f - 2f * t)
            CUBIC_OUT -> 1f - (1f - t).pow(3)
            SPRING_OVERSHOOT -> {
                val c1 = 1.70158f
                val c3 = c1 + 1f
                1f + c3 * (t - 1f).pow(3) + c1 * (t - 1f).pow(2)
            }
        }
    }
}

data class Keyframe(
    var timeSec: Float,
    val bones: MutableMap<BoneId, BoneTransform> = EnumMap(BoneId::class.java),
    var easing: EasingCurve = EasingCurve.SMOOTHSTEP
)

data class AnimationClip(
    val id: String,
    var durationSec: Float,
    var loop: Boolean,
    var upperBodyOnly: Boolean,
    val keyframes: MutableList<Keyframe>
) {
    fun sample(timeSec: Float, out: MutableMap<BoneId, BoneTransform>) {
        if (keyframes.isEmpty()) return
        keyframes.sortBy { it.timeSec }
        val t = if (loop && durationSec > 0f) (timeSec % durationSec) else timeSec.coerceIn(0f, durationSec)

        if (keyframes.size == 1) {
            out.putAll(keyframes[0].bones)
            return
        }

        var prev = keyframes.first()
        var next = keyframes.last()
        if (t <= prev.timeSec) {
            out.putAll(prev.bones)
            return
        }
        if (t >= next.timeSec) {
            out.putAll(next.bones)
            return
        }

        for (i in 0 until keyframes.size - 1) {
            if (t >= keyframes[i].timeSec && t <= keyframes[i + 1].timeSec) {
                prev = keyframes[i]
                next = keyframes[i + 1]
                break
            }
        }

        val span = (next.timeSec - prev.timeSec).coerceAtLeast(1e-4f)
        val alpha = next.easing.eval((t - prev.timeSec) / span)

        for (bone in BoneId.entries) {
            val a = prev.bones[bone]
            val b = next.bones[bone]
            if (a == null && b == null) continue
            out[bone] = (a ?: BoneTransform.IDENTITY).blendTo(b ?: BoneTransform.IDENTITY, alpha)
        }
    }
}

data class PlayerMotionSnapshot(
    val speedBlocksPerTick: Float = 0f,
    val verticalVel: Float = 0f,
    val forwardDot: Float = 0f,
    val strafeDot: Float = 0f,
    val isSprinting: Boolean = false,
    val isSneaking: Boolean = false,
    val onGround: Boolean = true,
    val bodyYawDeg: Float = 0f,
    val headYawRelDeg: Float = 0f,
    val headPitchDeg: Float = 0f,
    val hasMainHandItem: Boolean = false
)

class PlayerAnimationState {
    var prevTickCount: Float = 0f
    var tickCount: Float = 0f

    var prevMotion = PlayerMotionSnapshot()
    var currMotion = PlayerMotionSnapshot()

    var activeEmoteId: String? = null
    var emoteElapsedSec: Float = 0f
    var emoteDurationSec: Float = 0f
    var emoteFadeInWeight: Float = 0f
    var prevEmoteFadeInWeight: Float = 0f

    var prevWalkWeight: Float = 0f
    var walkWeight: Float = 0f
    var prevSprintWeight: Float = 0f
    var sprintWeight: Float = 0f
    var prevSneakWeight: Float = 0f
    var sneakWeight: Float = 0f
    var prevAirWeight: Float = 0f
    var airWeight: Float = 0f
    var prevHighFallWeight: Float = 0f
    var highFallWeight: Float = 0f
    var prevItemWeight: Float = 0f
    var itemWeight: Float = 0f

    var crossfadeRemainingSec: Float = 0f
    var prevCrossfadeRemainingSec: Float = 0f
    var crossfadeTotalSec: Float = 0.28f
    val outgoingPoseSnapshot = EnumMap<BoneId, BoneTransform>(BoneId::class.java)

    val cameraYawSpring = SpringDamper1D(omega = 12.5f, zeta = 0.62f)
    val cameraPitchSpring = SpringDamper1D(omega = 14.0f, zeta = 0.66f)
    val speedLeanSpring = SpringDamper1D(omega = 9.5f, zeta = 0.82f)
    val turnBankSpring = SpringDamper1D(omega = 11.0f, zeta = 0.72f)
    val landingSpring = SpringDamper1D(omega = 19.0f, zeta = 0.56f)

    var prevWalkCycle: Float = 0f
    var walkCycle: Float = 0f
    private var maxFallSpeed: Float = 0f
    var fallDistanceBlocks: Float = 0f

    val bufOutPose = EnumMap<BoneId, BoneTransform>(BoneId::class.java)
    val bufLocoPose = EnumMap<BoneId, BoneTransform>(BoneId::class.java)
    val bufEmotePose = EnumMap<BoneId, BoneTransform>(BoneId::class.java)

    init {
        for (b in BoneId.entries) {
            outgoingPoseSnapshot[b] = BoneTransform.IDENTITY
            bufOutPose[b] = BoneTransform.IDENTITY
            bufLocoPose[b] = BoneTransform.IDENTITY
            bufEmotePose[b] = BoneTransform.IDENTITY
        }
    }

    fun startEmote(id: String, durationSec: Float) {
        snapshotCurrentPoseForCrossfade(0.24f)
        activeEmoteId = id
        emoteElapsedSec = 0f
        emoteDurationSec = durationSec
        emoteFadeInWeight = 0f
        prevEmoteFadeInWeight = 0f
    }

    fun stopEmote() {
        if (activeEmoteId != null) {
            snapshotCurrentPoseForCrossfade(0.30f)
        }
        activeEmoteId = null
        emoteElapsedSec = 0f
        emoteFadeInWeight = 0f
    }

    private fun snapshotCurrentPoseForCrossfade(durationSec: Float) {
        for (b in BoneId.entries) {
            outgoingPoseSnapshot[b] = bufOutPose[b] ?: BoneTransform.IDENTITY
        }
        crossfadeTotalSec = durationSec
        crossfadeRemainingSec = durationSec
        prevCrossfadeRemainingSec = durationSec
    }

    fun stepTick(nextMotion: PlayerMotionSnapshot) {
        prevTickCount = tickCount
        tickCount += 1f

        val deltaBodyYaw = wrapDegrees(nextMotion.bodyYawDeg - currMotion.bodyYawDeg)
        val deltaPitch = nextMotion.headPitchDeg - currMotion.headPitchDeg

        if (!nextMotion.onGround && nextMotion.verticalVel < -0.02f) {
            fallDistanceBlocks += -nextMotion.verticalVel
            maxFallSpeed = minOf(maxFallSpeed, nextMotion.verticalVel)
        } else if (nextMotion.onGround) {
            if (!currMotion.onGround) {
                val impact = (-maxFallSpeed * 28f).coerceIn(2.5f, 20f)
                landingSpring.impulse(impact * 12f)
            }
            maxFallSpeed = 0f
            fallDistanceBlocks = 0f
        }

        prevMotion = currMotion
        currMotion = nextMotion

        prevWalkCycle = walkCycle
        val strideFactor = if (nextMotion.isSprinting) 1.75f else 2.15f
        walkCycle += nextMotion.speedBlocksPerTick * strideFactor

        prevWalkWeight = walkWeight
        prevSprintWeight = sprintWeight
        prevSneakWeight = sneakWeight
        prevAirWeight = airWeight
        prevHighFallWeight = highFallWeight
        prevItemWeight = itemWeight

        val targetWalk = (nextMotion.speedBlocksPerTick * 4.8f).coerceIn(0f, 1f)
        val targetSprint = if (nextMotion.isSprinting && nextMotion.speedBlocksPerTick > 0.14f) 1f else 0f
        val targetSneak = if (nextMotion.isSneaking) 1f else 0f
        val targetAir = if (!nextMotion.onGround) 1f else 0f
        val targetHighFall = if (!nextMotion.onGround && (fallDistanceBlocks > 2.6f || nextMotion.verticalVel < -0.58f)) 1f else 0f
        val targetItem = if (nextMotion.hasMainHandItem) 1f else 0f

        walkWeight = smoothDamp(walkWeight, targetWalk, 14f)
        sprintWeight = smoothDamp(sprintWeight, targetSprint, 9f)
        sneakWeight = smoothDamp(sneakWeight, targetSneak, 12f)
        airWeight = smoothDamp(airWeight, targetAir, 11f)
        highFallWeight = smoothDamp(highFallWeight, targetHighFall, 10f)
        itemWeight = smoothDamp(itemWeight, targetItem, 13f)

        cameraYawSpring.impulse((-deltaBodyYaw * 3.2f).coerceIn(-120f, 120f))
        cameraPitchSpring.impulse((-deltaPitch * 2.8f).coerceIn(-100f, 100f))
        cameraYawSpring.stepTick(0f)
        cameraPitchSpring.stepTick(0f)

        val targetLean = (nextMotion.speedBlocksPerTick * 54f).coerceIn(0f, 18f) *
                (if (nextMotion.forwardDot < -0.1f) -0.35f else 1f) * (1f - sneakWeight * 0.4f)
        speedLeanSpring.stepTick(targetLean)

        val targetBank = (nextMotion.strafeDot * 5.5f + deltaBodyYaw * 0.35f).coerceIn(-9f, 9f)
        turnBankSpring.stepTick(targetBank)
        landingSpring.stepTick(0f)

        prevCrossfadeRemainingSec = crossfadeRemainingSec
        if (crossfadeRemainingSec > 0f) {
            crossfadeRemainingSec = (crossfadeRemainingSec - 0.05f).coerceAtLeast(0f)
        }

        prevEmoteFadeInWeight = emoteFadeInWeight
        if (activeEmoteId != null) {
            emoteElapsedSec += 0.05f
            val fadeIn = (emoteElapsedSec / 0.24f).coerceIn(0f, 1f)
            val fadeOut = ((emoteDurationSec - emoteElapsedSec) / 0.32f).coerceIn(0f, 1f)
            emoteFadeInWeight = EasingCurve.SMOOTHSTEP.eval(fadeIn) * EasingCurve.SMOOTHSTEP.eval(fadeOut)
            if (emoteElapsedSec >= emoteDurationSec) {
                activeEmoteId = null
                emoteFadeInWeight = 0f
            }
        } else {
            emoteFadeInWeight = (emoteFadeInWeight - 0.16f).coerceAtLeast(0f)
        }
    }

    private fun smoothDamp(curr: Float, target: Float, rate: Float): Float {
        val alpha = 1f - exp(-rate * 0.05f)
        return curr + (target - curr) * alpha
    }

    private fun wrapDegrees(deg: Float): Float {
        var d = deg % 360f
        if (d >= 180f) d -= 360f
        if (d < -180f) d += 360f
        return d
    }
}

object AnimationPipeline {

    private val UPPER_BONES = arrayOf(
        BoneId.TORSO, BoneId.HEAD,
        BoneId.RIGHT_UPPER_ARM, BoneId.RIGHT_FOREARM,
        BoneId.LEFT_UPPER_ARM, BoneId.LEFT_FOREARM
    )

    fun evaluatePose(
        state: PlayerAnimationState,
        partialTick: Float,
        emoteResolver: (String) -> AnimationClip?
    ): EnumMap<BoneId, BoneTransform> {
        val pt = partialTick.coerceIn(0f, 1f)
        val out = state.bufOutPose
        val loco = state.bufLocoPose
        val emoteMap = state.bufEmotePose

        val timeSec = lerp(state.prevTickCount, state.tickCount, pt) * 0.05f
        val walkPhase = lerp(state.prevWalkCycle, state.walkCycle, pt)
        val speed = lerp(state.prevMotion.speedBlocksPerTick, state.currMotion.speedBlocksPerTick, pt)
        val headPitch = lerp(state.prevMotion.headPitchDeg, state.currMotion.headPitchDeg, pt)
        val headYaw = lerp(state.prevMotion.headYawRelDeg, state.currMotion.headYawRelDeg, pt)

        loco.clear()
        OterAnimations.evaluateLocomotion(
            state = state,
            partialTick = pt,
            timeSec = timeSec,
            walkPhase = walkPhase,
            speed = speed,
            headYaw = headYaw,
            headPitch = headPitch,
            out = loco
        )
        for (b in BoneId.entries) {
            out[b] = loco[b] ?: BoneTransform.IDENTITY
        }

        val itemW = lerp(state.prevItemWeight, state.itemWeight, pt)
        if (itemW > 0.01f) {
            out[BoneId.RIGHT_UPPER_ARM] = out[BoneId.RIGHT_UPPER_ARM]!!.add(
                BoneTransform(rotDeg = Vec3f(-14f, -4f, 3f)), 0.75f * itemW
            )
            out[BoneId.RIGHT_FOREARM] = out[BoneId.RIGHT_FOREARM]!!.add(
                BoneTransform(rotDeg = Vec3f(-20f, 0f, 0f)), 0.85f * itemW
            )
        }

        val emoteId = state.activeEmoteId
        val emoteWeight = lerp(state.prevEmoteFadeInWeight, state.emoteFadeInWeight, pt)
        val walkW = lerp(state.prevWalkWeight, state.walkWeight, pt)
        if (emoteId != null && emoteWeight > 0.001f) {
            emoteMap.clear()
            val clip = emoteResolver(emoteId)
            val emoteTime = state.emoteElapsedSec + pt * 0.05f
            clip?.sample(emoteTime, emoteMap)
            OterAnimations.applyEmoteProcedural(
                emoteId = emoteId,
                elapsedSec = emoteTime,
                headPitch = headPitch,
                headYaw = headYaw,
                standingFactor = 1f - walkW,
                out = emoteMap
            )

            val fullBodyAllowed = (walkW < 0.25f) && (clip?.upperBodyOnly != true)
            val onlyUpper = !fullBodyAllowed && (clip?.upperBodyOnly != false)
            for (b in BoneId.entries) {
                val targetTr = emoteMap[b] ?: continue
                if (onlyUpper && b !in UPPER_BONES && walkW >= 0.25f) continue
                val base = out[b] ?: BoneTransform.IDENTITY
                out[b] = base.blendTo(targetTr, emoteWeight)
            }
        }

        ProceduralModifiers.applyAll(state, pt, timeSec, out)

        val cfRem = lerp(state.prevCrossfadeRemainingSec, state.crossfadeRemainingSec, pt)
        if (cfRem > 0.001f && state.crossfadeTotalSec > 0f) {
            val cfAlpha = EasingCurve.CUBIC_OUT.eval(1f - (cfRem / state.crossfadeTotalSec))
            for (b in BoneId.entries) {
                val prevSnap = state.outgoingPoseSnapshot[b] ?: continue
                out[b] = prevSnap.blendTo(out[b] ?: BoneTransform.IDENTITY, cfAlpha)
            }
        }

        return out
    }

    private fun lerp(a: Float, b: Float, t: Float) = a + (b - a) * t
}