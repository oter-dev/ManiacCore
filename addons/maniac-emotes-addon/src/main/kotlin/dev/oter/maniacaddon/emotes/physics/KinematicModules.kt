package dev.oter.maniacaddon.emotes.physics

import dev.oter.maniaccore.common.utils.math.DEG_TO_RAD
import dev.oter.maniaccore.common.utils.math.Quatf
import dev.oter.maniaccore.common.utils.math.SpringDamper1D
import dev.oter.maniaccore.common.utils.math.Vec3f
import net.minecraft.world.entity.player.Player
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

class HitReactionMatrix {

    enum class HitZone { NONE, RIGHT_SHOULDER, LEFT_SHOULDER, CHEST_FRONT, BACK, HEAD, LEGS }

    private var prevHurtTime = 0
    var activeZone = HitZone.NONE
        private set

    var prevHitWeight = 0f; private set
    var hitWeight = 0f; private set
    var hitDirLocalX = 0f; private set
    var hitDirLocalY = 0f; private set
    var hitDirLocalZ = 0f; private set

    val rightArmSnapPitch = SymplecticInertiaChannel(mass = 0.85f, stiffness = 210f, damping = 14f)
    val rightArmSnapRoll = SymplecticInertiaChannel(mass = 0.85f, stiffness = 210f, damping = 14f)
    val leftArmSnapPitch = SymplecticInertiaChannel(mass = 0.85f, stiffness = 210f, damping = 14f)
    val leftArmSnapRoll = SymplecticInertiaChannel(mass = 0.85f, stiffness = 210f, damping = 14f)
    val spineTwistImpulse = SymplecticInertiaChannel(mass = 1.5f, stiffness = 175f, damping = 15f)
    val spinePitchImpulse = SymplecticInertiaChannel(mass = 1.7f, stiffness = 185f, damping = 16f)
    val headWhipPitch = SymplecticInertiaChannel(mass = 0.9f, stiffness = 220f, damping = 15f)
    val headWhipYaw = SymplecticInertiaChannel(mass = 0.9f, stiffness = 220f, damping = 15f)
    val legFalterSpring = SpringDamper1D(omega = 22f, zeta = 0.60f)

    var prevRightArmOverride = 0f; var rightArmOverride = 0f; private set
    var prevLeftArmOverride = 0f; var leftArmOverride = 0f; private set
    var falterFootSide = 1

    fun stepTick(player: Player, memory: MotionMemoryBuffer, vx: Float, vy: Float, vz: Float) {
        val dt = 0.05f
        prevHitWeight = hitWeight
        prevRightArmOverride = rightArmOverride
        prevLeftArmOverride = leftArmOverride

        val hurtTime = player.hurtTime
        if (hurtTime > prevHurtTime && hurtTime > 0) {
            triggerDirectionalHit(player, memory, vx, vy, vz)
        }
        prevHurtTime = hurtTime

        val targetHitW = if (hurtTime > 0) (hurtTime / 10f).coerceIn(0f, 1f) else 0f
        hitWeight += (targetHitW - hitWeight) * (1f - exp(-18f * dt))

        val rTarget = if (activeZone == HitZone.RIGHT_SHOULDER && hurtTime > 2) 1f else 0f
        val lTarget = if (activeZone == HitZone.LEFT_SHOULDER && hurtTime > 2) 1f else 0f
        rightArmOverride += (rTarget - rightArmOverride) * (1f - exp(-22f * dt))
        leftArmOverride += (lTarget - leftArmOverride) * (1f - exp(-22f * dt))

        rightArmSnapPitch.applyForce(0f, dt)
        rightArmSnapRoll.applyForce(0f, dt)
        leftArmSnapPitch.applyForce(0f, dt)
        leftArmSnapRoll.applyForce(0f, dt)
        spineTwistImpulse.applyForce(0f, dt)
        spinePitchImpulse.applyForce(0f, dt)
        headWhipPitch.applyForce(0f, dt)
        headWhipYaw.applyForce(0f, dt)
        legFalterSpring.stepTick(0f, dt)
    }

    private fun triggerDirectionalHit(player: Player, memory: MotionMemoryBuffer, vx: Float, vy: Float, vz: Float) {
        val yawRad = player.yBodyRot * DEG_TO_RAD
        val fwdX = -sin(yawRad); val fwdZ = cos(yawRad)
        val leftX = cos(yawRad); val leftZ = sin(yawRad)

        val srcPos = runCatching { player.lastDamageSource?.sourcePosition }.getOrNull()
        val dirWorldX: Float; val dirWorldY: Float; val dirWorldZ: Float

        if (srcPos != null) {
            val dx = (srcPos.x - player.x).toFloat()
            val dy = (srcPos.y - (player.y + 1.1)).toFloat()
            val dz = (srcPos.z - player.z).toFloat()
            val len = sqrt(dx * dx + dy * dy + dz * dz).coerceAtLeast(1e-4f)
            dirWorldX = dx / len; dirWorldY = dy / len; dirWorldZ = dz / len
        } else {
            val dvx = vx - memory.preImpactVelocityX(1)
            val dvz = vz - memory.preImpactVelocityZ(1)
            val dLen = sqrt(dvx * dvx + dvz * dvz)
            if (dLen > 0.02f) {
                dirWorldX = -dvx / dLen; dirWorldZ = -dvz / dLen
                dirWorldY = if (vy < -0.18f) -0.8f else 0.25f
            } else {
                dirWorldX = fwdX; dirWorldZ = fwdZ
                dirWorldY = if (player.fallDistance > 2.5f) -0.95f else 0.2f
            }
        }

        hitDirLocalX = dirWorldX * leftX + dirWorldZ * leftZ
        hitDirLocalZ = -(dirWorldX * fwdX + dirWorldZ * fwdZ)
        hitDirLocalY = dirWorldY

        activeZone = when {
            hitDirLocalY < -0.55f -> HitZone.LEGS
            hitDirLocalY > 0.52f -> HitZone.HEAD
            hitDirLocalX < -0.34f -> HitZone.RIGHT_SHOULDER
            hitDirLocalX > 0.34f -> HitZone.LEFT_SHOULDER
            hitDirLocalZ > 0.25f -> HitZone.BACK
            else -> HitZone.CHEST_FRONT
        }
        falterFootSide = memory.lastSupportFoot()

        when (activeZone) {
            HitZone.RIGHT_SHOULDER -> {
                rightArmSnapPitch.impulse(195f); rightArmSnapRoll.impulse(145f); leftArmSnapPitch.impulse(-65f)
                spineTwistImpulse.impulse(-175f); spinePitchImpulse.impulse(75f)
                headWhipYaw.impulse(120f); headWhipPitch.impulse(-85f); legFalterSpring.impulse(110f)
            }
            HitZone.LEFT_SHOULDER -> {
                leftArmSnapPitch.impulse(195f); leftArmSnapRoll.impulse(-145f); rightArmSnapPitch.impulse(-65f)
                spineTwistImpulse.impulse(175f); spinePitchImpulse.impulse(75f)
                headWhipYaw.impulse(-120f); headWhipPitch.impulse(-85f); legFalterSpring.impulse(110f)
            }
            HitZone.CHEST_FRONT -> {
                spinePitchImpulse.impulse(-160f); rightArmSnapPitch.impulse(-110f); leftArmSnapPitch.impulse(-110f)
                headWhipPitch.impulse(-130f); legFalterSpring.impulse(95f)
            }
            HitZone.BACK -> {
                spinePitchImpulse.impulse(175f); rightArmSnapPitch.impulse(-135f); leftArmSnapPitch.impulse(-135f)
                headWhipPitch.impulse(115f); legFalterSpring.impulse(115f)
            }
            HitZone.HEAD -> {
                headWhipPitch.impulse(-190f); headWhipYaw.impulse(-hitDirLocalX * 165f)
                spinePitchImpulse.impulse(-95f); rightArmSnapPitch.impulse(-95f); legFalterSpring.impulse(80f)
            }
            HitZone.LEGS -> {
                legFalterSpring.impulse(180f); spinePitchImpulse.impulse(130f)
                rightArmSnapPitch.impulse(-75f); leftArmSnapPitch.impulse(-75f)
            }
            HitZone.NONE -> {}
        }
    }
}

object CoreRigModule {
    fun evaluate(
        soa: SkeletonSoABuffer,
        pt: Float, timeSec: Float, phase: Float,
        walkW: Float, sprintW: Float, sneakW: Float, airW: Float, vertVel: Float, highFallW: Float,
        loadW: Float, fatigueW: Float, brakeW: Float, braceW: Float,
        pushW: Float, pushPhase: Float, lazyLeanW: Float, vaultW: Float, vaultPhase: Float,
        slideW: Float, quadSettle: Float, landingRollW: Float, landingRollSide: Float,
        pelvisWorldLockOffsetDeg: Float, moveDirFwd: Float, moveDirLeft: Float, maniacScale: Float,
        bio: BiomechanicalState
    ): CoreOutput {
        val sinP = sin(phase); val cosP = cos(phase)
        val idleW = (1f - walkW) * (1f - highFallW) * (1f - airW)

        val breathFreq = 2.1f + fatigueW * 5.2f + loadW * 1.4f + pushW * 2.2f
        val breathAmp = 1.0f + fatigueW * 2.4f + loadW * 0.7f + pushW * 0.8f
        val breathWave = sin(timeSec * breathFreq) * 0.7f + sin(timeSec * breathFreq * 2f - 0.6f) * 0.3f

        val pitchInertia = bio.torsoPitchInertia.sample(pt).coerceIn(-22f, 24f)
        val chestInertia = bio.chestCascadeInertia.sample(pt).coerceIn(-18f, 20f)
        val rollBank = bio.torsoRollBank.sample(pt).coerceIn(-18f, 18f)
        val yawLag = bio.torsoYawLag.sample(pt).coerceIn(-26f, 26f)
        val impactSink = bio.pelvisImpactSink.sample(pt).coerceIn(0f, 6.8f)

        val hitTwist = bio.hitMatrix.spineTwistImpulse.sample(pt).coerceIn(-34f, 34f)
        val hitPitch = bio.hitMatrix.spinePitchImpulse.sample(pt).coerceIn(-30f, 30f)
        val stage3SpineBack = bio.bracingSolver.stage3SpineSpring.sample(pt).coerceIn(-16f, 20f)
        val collapseSlam = bio.bracingSolver.sampleCollapseWeight(pt) * 28f

        val trY = bio.tremor.sampleY(pt)
        val staggerShift = (sin(timeSec * 4.3f) * 0.45f + trY * 0.03f) * fatigueW * walkW

        // При повороте камеры на месте таз плавно держится в мире, а при ходьбе чуть открывается по вектору
        val omniHipOpenYaw = (moveDirLeft * (if (moveDirFwd < 0f) -12f else 12f)) * walkW
        val pelvisYaw = pelvisWorldLockOffsetDeg * idleW + omniHipOpenYaw +
                sinP * (5.5f + 6.5f * sprintW) * walkW + maniacScale * sinP * 2.5f +
                slideW * 22f * bio.slideKneeSide + landingRollW * 26f * landingRollSide

        val pushSurgePitch = pushW * (15f + sin(pushPhase * 2.2f) * 3.0f)
        val lazyLeanPitch = lazyLeanW * 5.0f
        val vaultTorsoPitch = vaultW * (sin(vaultPhase * Math.PI.toFloat()) * 32f)
        val pelvisOffsetZ = (braceW * 2.8f + pushW * 1.4f).coerceIn(0f, 4.2f)

        val thrustBankRoll = -moveDirLeft * (3.5f + 4.5f * sprintW) * walkW
        val thrustForwardLean = (moveDirFwd * (4.5f + 6.0f * sprintW)) * walkW

        val normalAirW = airW * (1f - highFallW)
        val jumpTakeoffW = (vertVel / 0.30f).coerceIn(0f, 1f) * normalAirW
        val jumpDescentW = (-vertVel / 0.35f).coerceIn(0f, 1f) * normalAirW
        val jumpTorsoPitch = (-7f * jumpTakeoffW) + (11f * jumpDescentW)

        // В покое таз не кренится вбок; крен появляется только при реальной ходьбе/беге или усталости!
        val pelvisRoll = cosP * (2.4f + 1.6f * sprintW) * walkW + staggerShift * 4.0f +
                landingRollW * 20f * landingRollSide + thrustBankRoll * 0.35f
        val pelvisPitch = slideW * 12f + landingRollW * 24f + pushW * 5f + vaultTorsoPitch * 0.35f

        soa.setEulerDeg(JointId.PELVIS, pelvisPitch, pelvisYaw, pelvisRoll)

        val totalLoadFlex = loadW * 14f + fatigueW * 12f
        val crouchTorso = sneakW * (25f + quadSettle * 6f) + slideW * 26f + landingRollW * 32f
        val chestFlex = totalLoadFlex * 0.64f + chestInertia * 0.55f + breathWave * 1.6f * breathAmp +
                crouchTorso * 0.55f + thrustForwardLean * 0.65f + jumpTorsoPitch * 0.65f - highFallW * 8f -
                stage3SpineBack * 0.65f + collapseSlam + hitPitch * 0.6f + pushSurgePitch * 0.62f + lazyLeanPitch + vaultTorsoPitch * 0.65f
        val lumbarFlex = totalLoadFlex * 0.36f + pitchInertia * 0.45f + crouchTorso * 0.45f +
                thrustForwardLean * 0.35f + jumpTorsoPitch * 0.35f - highFallW * 6f - stage3SpineBack * 0.35f + hitPitch * 0.4f + pushSurgePitch * 0.38f

        val followYaw = bio.torsoYawFollow.sample(pt).coerceIn(-40f, 40f) * idleW
        val lazyTwist = lazyLeanW * -10f
        val spineTwist = -sinP * (3.6f + 4.4f * sprintW) * walkW - omniHipOpenYaw * 0.65f +
                followYaw + yawLag * 0.42f + trY * 0.25f + hitTwist + lazyTwist -
                slideW * 14f * bio.slideKneeSide + landingRollW * 22f * landingRollSide

        val spineRoll = -pelvisRoll * 0.45f + rollBank * 0.52f + thrustBankRoll * 0.65f +
                sin(timeSec * 22f) * 6f * highFallW + landingRollW * 24f * landingRollSide

        soa.setEulerDeg(JointId.LUMBAR_SPINE, lumbarFlex, spineTwist * 0.42f, spineRoll * 0.40f)
        soa.setEulerDeg(JointId.CHEST, chestFlex, spineTwist * 0.58f, spineRoll * 0.60f)

        return CoreOutput(
            pelvisYaw, pelvisOffsetZ, lumbarFlex, chestFlex, spineTwist, spineRoll,
            breathWave, impactSink, staggerShift, yawLag, rollBank,
            braceW, brakeW, pushW, pushPhase, lazyLeanW, vaultW, vaultPhase
        )
    }

    data class CoreOutput(
        val pelvisYaw: Float, val pelvisOffsetZ: Float,
        val lumbarPitch: Float, val chestPitch: Float, val spineTwist: Float, val spineRoll: Float,
        val breathWave: Float, val impactSink: Float, val staggerShift: Float, val yawLag: Float, val rollBank: Float,
        val braceW: Float, val brakeW: Float, val pushW: Float, val pushPhase: Float,
        val lazyLeanW: Float, val vaultW: Float, val vaultPhase: Float
    )
}

object VestibularHeadModule {
    fun evaluate(
        soa: SkeletonSoABuffer, pt: Float, timeSec: Float,
        headPitchTarget: Float, headYawTarget: Float,
        highFallW: Float, fatigueW: Float, landingRollW: Float,
        core: CoreRigModule.CoreOutput, bio: BiomechanicalState
    ) {
        val trX = bio.tremor.sampleX(pt); val trY = bio.tremor.sampleY(pt); val trZ = bio.tremor.sampleZ(pt)
        val headDuck = bio.bracingSolver.headDuckSpring.sample(pt).coerceIn(-18f, 24f)
        val whipPitch = bio.hitMatrix.headWhipPitch.sample(pt).coerceIn(-36f, 36f)
        val whipYaw = bio.hitMatrix.headWhipYaw.sample(pt).coerceIn(-42f, 42f)
        val lazyLookYaw = core.lazyLeanW * sin(timeSec * 0.85f) * 26f

        val combinedSpinePitch = core.lumbarPitch + core.chestPitch
        val totalBodyYawBeforeNeck = core.pelvisYaw + core.spineTwist
        val remainingYawToGaze = wrapDeg(headYawTarget - totalBodyYawBeforeNeck).coerceIn(-75f, 75f) + lazyLookYaw

        val neckCompPitch = -(combinedSpinePitch * 0.52f) + headDuck * 0.55f + landingRollW * 18f - core.pushW * 10f
        val headPitch = headPitchTarget - combinedSpinePitch * 0.34f + highFallW * 28f +
                trX * 0.42f + fatigueW * 6f - headDuck * 0.45f + whipPitch + core.pushW * 8f

        soa.setEulerDeg(JointId.NECK, neckCompPitch, remainingYawToGaze * 0.38f, -core.spineRoll * 0.45f)
        soa.setEulerDeg(JointId.HEAD, headPitch, remainingYawToGaze * 0.62f, -core.spineRoll * 0.45f + trZ * 0.35f)
    }

    private fun wrapDeg(d: Float): Float {
        var r = d % 360f
        if (r >= 180f) r -= 360f
        if (r < -180f) r += 360f
        return r
    }
}

object UpperLimbsRigModule {
    private val handWorldScratch = FloatArray(3)

    fun evaluate(
        soa: SkeletonSoABuffer, pt: Float, timeSec: Float, phase: Float,
        walkW: Float, sprintW: Float, sneakW: Float, airW: Float, vertVel: Float, highFallW: Float,
        loadW: Float, fatigueW: Float, slideW: Float, landingRollW: Float, landingRollSide: Float,
        itemW: Float, maniacScale: Float, waistPos: Vec3f,
        px: Float, py: Float, pz: Float, fwdX: Float, fwdZ: Float, leftX: Float, leftZ: Float,
        core: CoreRigModule.CoreOutput, bio: BiomechanicalState
    ) {
        // Захлёст (Overlapping Action): предплечье отстаёт от плеча на 0.42 рад
        val armPhase = sin(phase - 0.36f)
        val foreLag = sin(phase - 0.78f)
        val armAmp = (26f + 28f * sprintW) * (1f - 0.35f * sneakW) * walkW * (1f - highFallW) * (1f - loadW * 0.32f)
        val elbowBase = -7f - 48f * sprintW - 14f * sneakW - loadW * 10f
        val flailA = sin(timeSec * 22f); val flailB = cos(timeSec * 26f)

        val trX = bio.tremor.sampleX(pt); val trY = bio.tremor.sampleY(pt); val trZ = bio.tremor.sampleZ(pt)
        val spasmX = sin(timeSec * 44f) * 3.2f * fatigueW; val spasmZ = cos(timeSec * 53f) * 2.6f * fatigueW
        val armLag = bio.armSwingLag.sample(pt).coerceIn(-26f, 26f)

        val heavyArmHang = loadW * 5f + fatigueW * 4f
        val landFlare = core.impactSink * 4.5f
        val slideBalanceArm = slideW * 38f * (-bio.slideKneeSide)

        val normalAirW = airW * (1f - highFallW)
        val jumpUpW = (vertVel / 0.28f).coerceIn(0f, 1f) * normalAirW
        val jumpDownW = (-vertVel / 0.35f).coerceIn(0f, 1f) * normalAirW
        val leadSign = bio.jumpLeadFootSide
        val airArmPitchR = (-48f * leadSign * jumpUpW) + (-26f * jumpDownW) - 14f * normalAirW
        val airArmPitchL = (48f * leadSign * jumpUpW) + (-26f * jumpDownW) - 14f * normalAirW
        val airArmFlare = (18f + 10f * jumpDownW) * normalAirW

        var rPitch = -armPhase * armAmp * (1f - normalAirW) + airArmPitchR + armLag * 0.55f + trX * 0.65f + spasmX +
                heavyArmHang + highFallW * (-132f + flailA * 28f) - landingRollW * 35f
        val rYaw = core.yawLag * 0.3f + trY * 0.35f + highFallW * (-12f + flailB * 14f)
        var rRoll = 3.8f + sneakW * 4f + loadW * 3.5f + airArmFlare + trZ * 0.5f + spasmZ + landFlare +
                max(0f, slideBalanceArm) + highFallW * (34f + flailB * 18f) +
                landingRollW * (if (landingRollSide < 0f) -28f else 32f)
        val rElbow = (elbowBase - max(0f, -foreLag) * (24f + 16f * sprintW) * walkW - normalAirW * 28f + armLag * 0.4f + trX * 0.4f - landingRollW * 45f)
            .coerceIn(-138f, -2f) * (1f - highFallW) + highFallW * (-46f + flailB * 34f)

        var lPitch = armPhase * armAmp * (1f - normalAirW) + airArmPitchL + armLag * 0.55f - trX * 0.65f - spasmX +
                heavyArmHang + highFallW * (-128f - flailA * 28f) - landingRollW * 35f
        val lYaw = core.yawLag * 0.3f - trY * 0.35f + highFallW * (12f - flailB * 14f)
        var lRoll = -3.8f - sneakW * 4f - loadW * 3.5f - airArmFlare - trZ * 0.5f - spasmZ - landFlare -
                max(0f, -slideBalanceArm) + highFallW * (-34f - flailB * 18f) +
                landingRollW * (if (landingRollSide > 0f) 28f else -32f)
        val lElbow = (elbowBase - max(0f, foreLag) * (24f + 16f * sprintW) * walkW - normalAirW * 28f + armLag * 0.4f - trX * 0.4f - landingRollW * 45f)
            .coerceIn(-138f, -2f) * (1f - highFallW) + highFallW * (-46f - flailB * 34f)

        val rHitW = bio.hitMatrix.prevRightArmOverride + (bio.hitMatrix.rightArmOverride - bio.hitMatrix.prevRightArmOverride) * pt
        val lHitW = bio.hitMatrix.prevLeftArmOverride + (bio.hitMatrix.leftArmOverride - bio.hitMatrix.prevLeftArmOverride) * pt
        rPitch = rPitch * (1f - rHitW * 0.65f) + bio.hitMatrix.rightArmSnapPitch.sample(pt).coerceIn(-55f, 65f)
        rRoll += bio.hitMatrix.rightArmSnapRoll.sample(pt).coerceIn(-30f, 65f)
        lPitch = lPitch * (1f - lHitW * 0.65f) + bio.hitMatrix.leftArmSnapPitch.sample(pt).coerceIn(-55f, 65f)
        lRoll += bio.hitMatrix.leftArmSnapRoll.sample(pt).coerceIn(-65f, 30f)

        soa.setEulerDeg(JointId.RIGHT_UPPER_ARM, rPitch, rYaw, rRoll)
        soa.setEulerDeg(JointId.RIGHT_FOREARM, rElbow, 0f, 0f)
        soa.setEulerDeg(JointId.LEFT_UPPER_ARM, lPitch, lYaw, lRoll)
        soa.setEulerDeg(JointId.LEFT_FOREARM, lElbow, 0f, 0f)

        if (itemW > 0.01f && core.braceW < 0.3f && rHitW < 0.3f) {
            soa.mulEulerDeg(JointId.RIGHT_UPPER_ARM, -14f * itemW, -4f * itemW, 2.5f * itemW)
            soa.mulEulerDeg(JointId.RIGHT_FOREARM, -18f * itemW, 0f, 0f)
        }

        val pushClavPulse = core.pushW * sin(core.pushPhase * 2.2f) * 7.5f
        val braceShrug = bio.bracingSolver.clavicleShrugSpring.sample(pt).coerceIn(0f, 18f) + core.pushW * 6f + core.vaultW * 8f
        val rElev = max(0f, (-rPitch - 35f) * 0.20f).coerceIn(0f, 18f)
        val lElev = max(0f, (-lPitch - 35f) * 0.20f).coerceIn(0f, 18f)
        val baseDroop = loadW * 11f + fatigueW * 8f - maniacScale * 4f
        val shrugHunch = loadW * 9f + fatigueW * 6f - core.breathWave * 1.4f + core.braceW * 8f + pushClavPulse

        soa.setEulerDeg(JointId.RIGHT_CLAVICLE, shrugHunch, -core.rollBank * 0.25f, baseDroop - rElev - braceShrug)
        soa.setEulerDeg(JointId.LEFT_CLAVICLE, shrugHunch, -core.rollBank * 0.25f, -baseDroop + lElev + braceShrug)

        soa.computeWorldRotations()
        val qLumbarW = soa.getWorldQuat(JointId.LUMBAR_SPINE)
        val qChestW = soa.getWorldQuat(JointId.CHEST)
        val midSpine = waistPos + qLumbarW.rotateVec(Vec3f(0f, -6f, 0f))
        val qRClavW = soa.getWorldQuat(JointId.RIGHT_CLAVICLE)
        val qLClavW = soa.getWorldQuat(JointId.LEFT_CLAVICLE)
        val rShoulderCurr = midSpine + qChestW.rotateVec(Vec3f(-2f, -4f, 0f)) + qRClavW.rotateVec(Vec3f(-3f, 0f, 0f))
        val lShoulderCurr = midSpine + qChestW.rotateVec(Vec3f(2f, -4f, 0f)) + qLClavW.rotateVec(Vec3f(3f, 0f, 0f))

        val braceW = core.braceW
        if (braceW > 0.01f && highFallW < 0.35f) {
            val abductionW = bio.bracingSolver.sampleAbductionWeight(pt) * 0.32f
            val stage1Wrist = bio.bracingSolver.stage1WristSpring.sample(pt).coerceIn(-0.4f, 0.9f)
            val stage2Elbow = bio.bracingSolver.stage2ElbowSpring.sample(pt).coerceIn(-0.6f, 1.5f)
            val collapseW = bio.bracingSolver.sampleCollapseWeight(pt)
            val armBuckle = bio.bracingSolver.armCollapseSpring.sample(pt).coerceIn(0f, 4.5f)
            val pushArmJitter = core.pushW * sin(core.pushPhase * 2.2f) * 0.65f

            val rawR = bio.bracingSolver.sampleRightPalm(pt)
            val rawL = bio.bracingSolver.sampleLeftPalm(pt)
            val targetZFromShoulder = rShoulderCurr.z - 8.65f
            val rPalm = Vec3f(
                rawR.x.coerceIn(-5.6f, -4.2f),
                (rawR.y + armBuckle * 0.8f).coerceIn(1.8f, 4.8f),
                min(rawR.z + stage1Wrist * 0.35f + stage2Elbow * 0.35f - pushArmJitter, targetZFromShoulder)
            )
            val lPalm = Vec3f(
                rawL.x.coerceIn(4.2f, 5.6f),
                (rawL.y + armBuckle * 0.8f).coerceIn(1.8f, 4.8f),
                min(rawL.z + stage1Wrist * 0.35f + stage2Elbow * 0.35f - pushArmJitter, targetZFromShoulder)
            )

            val orientR = TerrainFootSolver.solveArmFromGoal3D(rShoulderCurr, rPalm, sideSign = -1f, abductionWeight = abductionW)
            val orientL = TerrainFootSolver.solveArmFromGoal3D(lShoulderCurr, lPalm, sideSign = 1f, abductionWeight = abductionW)

            val braceAlphaR = (braceW * (1f - collapseW * 0.35f)).coerceIn(0f, 1f)
            val braceAlphaL = (braceAlphaR * (1f - core.lazyLeanW * 0.82f)).coerceIn(0f, 1f)

            soa.slerpJointTo(JointId.RIGHT_UPPER_ARM, (qRClavW.conjugate() * orientR.upperWorldQuat).normalized(), braceAlphaR)
            soa.slerpJointTo(JointId.LEFT_UPPER_ARM, (qLClavW.conjugate() * orientL.upperWorldQuat).normalized(), braceAlphaL)

            val vaultElbowPush = if (core.vaultW > 0.05f && core.vaultPhase in 0.32f..0.78f) {
                -sin(((core.vaultPhase - 0.32f) / 0.46f) * Math.PI.toFloat()) * 36f * DEG_TO_RAD * core.vaultW
            } else 0f
            val extraFlexRad = -collapseW * 45f * DEG_TO_RAD - stage2Elbow * 6f * DEG_TO_RAD + vaultElbowPush

            soa.slerpJointTo(JointId.RIGHT_FOREARM, Quatf.fromAxisAngle(Vec3f.X_AXIS, (orientR.lowerHingeXRad + extraFlexRad).coerceIn(-2.25f, -0.05f)), braceAlphaR)
            soa.slerpJointTo(JointId.LEFT_FOREARM, Quatf.fromAxisAngle(Vec3f.X_AXIS, (orientL.lowerHingeXRad + extraFlexRad).coerceIn(-2.25f, -0.05f)), braceAlphaL)
        }

        if (braceW < 0.25f) {
            soa.computeWorldRotations()
            enforceSoftHandBarrier(soa, JointId.RIGHT_UPPER_ARM, JointId.RIGHT_FOREARM, qRClavW, rShoulderCurr, -1f, px, py, pz, fwdX, fwdZ, leftX, leftZ, bio.voxelBarrier)
            enforceSoftHandBarrier(soa, JointId.LEFT_UPPER_ARM, JointId.LEFT_FOREARM, qLClavW, lShoulderCurr, 1f, px, py, pz, fwdX, fwdZ, leftX, leftZ, bio.voxelBarrier)
        }
    }

    private fun enforceSoftHandBarrier(
        soa: SkeletonSoABuffer,
        upperJoint: JointId, foreJoint: JointId,
        clavWorld: Quatf, shoulderPos: Vec3f, sideSign: Float,
        px: Float, py: Float, pz: Float,
        fwdX: Float, fwdZ: Float, leftX: Float, leftZ: Float,
        barrier: VoxelCollisionBarrier
    ) {
        val elbowLocal = shoulderPos + soa.getWorldQuat(upperJoint).rotateVec(Vec3f(0f, 4f, 0f))
        val palmLocal = elbowLocal + soa.getWorldQuat(foreJoint).rotateVec(Vec3f(0f, 5.5f, 0f))

        barrier.bodyPxToWorld(px, py, pz, fwdX, fwdZ, leftX, leftZ, palmLocal, handWorldScratch)
        if (handWorldScratch[1] < py + 0.38f) return
        if (!barrier.projectBoxOut(handWorldScratch[0], handWorldScratch[1], handWorldScratch[2], 0.085f, 0.085f, handWorldScratch)) return

        val projectedPalm = barrier.worldToBodyPx(px, py, pz, fwdX, fwdZ, leftX, leftZ, handWorldScratch[0], handWorldScratch[1], handWorldScratch[2])
        if ((projectedPalm - palmLocal).length() < 0.45f) return

        val orient = TerrainFootSolver.solveArmFromGoal3D(shoulderPos, projectedPalm, sideSign = sideSign, abductionWeight = 0.20f)
        soa.slerpJointTo(upperJoint, (clavWorld.conjugate() * orient.upperWorldQuat).normalized(), 0.72f)
        soa.slerpJointTo(foreJoint, Quatf.fromAxisAngle(Vec3f.X_AXIS, orient.lowerHingeXRad.coerceIn(-2.35f, -0.04f)), 0.72f)
    }
}

object LowerLimbsRigModule {
    private val footWorldScratch = FloatArray(3)
    private val kneeWorldScratch = FloatArray(3)

    data class LowerOutput(val pelvisShiftX: Float, val waistY: Float, val liftLPx: Float, val liftRPx: Float)

    /**
     * Асимметричная функция шага по RuneVision:
     * 58% цикла — плавная линейная опора (Stance, 0 скольжения),
     * 42% цикла — высокий быстрый перенос стопы над землёй (Swing).
     */
    private fun evalStanceSwing(phaseRad: Float): Pair<Float, Float> { // (fwdNorm -1..+1, liftNorm 0..1)
        val twoPi = (2.0 * Math.PI).toFloat()
        var p = phaseRad % twoPi
        if (p < 0f) p += twoPi
        val t = p / twoPi // 0..1
        return if (t < 0.58f) {
            // Stance: стопа идёт с +1 (спереди) к -1 (сзади) по земле
            val u = t / 0.58f
            (1f - 2f * u) to 0f
        } else {
            // Swing: быстрый перенос с -1 (сзади) к +1 (спереди) по параболической дуге
            val u = (t - 0.58f) / 0.42f
            val smoothU = u * u * (3f - 2f * u)
            val lift = sin(u * Math.PI.toFloat())
            (-1f + 2f * smoothU) to (lift * lift * 0.35f + lift * 0.65f)
        }
    }

    fun evaluate(
        soa: SkeletonSoABuffer, pt: Float, timeSec: Float, phase: Float,
        walkW: Float, sprintW: Float, sneakW: Float, airW: Float, vertVel: Float, highFallW: Float,
        loadW: Float, fatigueW: Float, brakeW: Float, slideW: Float, quadSettle: Float,
        landingRollW: Float, landingRollSide: Float,
        pivotShuffleW: Float, pivotShufflePhase: Float, pivotShuffleFoot: Float, pivotTurnSign: Float,
        moveDirFwd: Float, moveDirLeft: Float,
        brakeStepW: Float, brakeStepFootSide: Float, brakeDirFwd: Float, brakeDirLeft: Float,
        maniacScale: Float, isSneakingRaw: Boolean,
        px: Float, py: Float, pz: Float, fwdX: Float, fwdZ: Float, leftX: Float, leftZ: Float,
        core: CoreRigModule.CoreOutput, bio: BiomechanicalState
    ): LowerOutput {
        val sinP = sin(phase)
        val liftLPx = bio.footLiftSpringL.sample(pt) * 16f
        val liftRPx = bio.footLiftSpringR.sample(pt) * 16f
        val minLiftPx = min(liftLPx, liftRPx)
        val aheadL = bio.prevStepAheadL + (bio.stepAheadL - bio.prevStepAheadL) * pt
        val aheadR = bio.prevStepAheadR + (bio.stepAheadR - bio.prevStepAheadR) * pt
        val slopeL = bio.prevSlopeL + (bio.slopeL - bio.prevSlopeL) * pt
        val slopeR = bio.prevSlopeR + (bio.slopeR - bio.prevSlopeR) * pt

        val idleW = (1f - walkW) * (1f - highFallW) * (1f - airW)
        // Перенос веса таза на опорную ногу (RuneVision Weight Shift)
        val walkWeightShift = -sinP * 0.72f * walkW
        val idleWeightShift = sin(timeSec * 0.65f) * 0.30f * idleW
        val pelvisShiftX = walkWeightShift + idleWeightShift + core.staggerShift

        val sneakCompPx = if (isSneakingRaw) -2.0f else 0f
        val crouchDropPx = sneakW * (3.6f + quadSettle * 0.8f) + slideW * 3.8f + landingRollW * 3.6f
        val loadCrouchPx = loadW * 0.55f + fatigueW * 0.50f + brakeW * 0.85f + crouchDropPx + core.pushW * 0.8f
        val hitLegFalter = bio.hitMatrix.legFalterSpring.sample(pt).coerceIn(0f, 3.8f)

        val terrainPelvisDrop = if (liftLPx < -1.2f && liftRPx < -1.2f) {
            (-max(liftLPx, liftRPx)).coerceIn(0f, 8.8f)
        } else {
            (-minLiftPx).coerceIn(-1.5f, 4.5f)
        }
        var waistY = 12f + terrainPelvisDrop + core.impactSink + loadCrouchPx + sneakCompPx

        val (fwdNormL, swingLiftNormL) = evalStanceSwing(phase + Math.PI.toFloat())
        val (fwdNormR, swingLiftNormR) = evalStanceSwing(phase)

        val strideScale = (1f - 0.25f * sneakW - 0.32f * loadW - 0.15f * fatigueW).coerceIn(0.45f, 1.15f)
        val stridePx = (3.8f + 2.8f * sprintW + maniacScale * 0.35f) * strideScale * walkW * (1f - highFallW) * (1f - core.pushW * 0.7f)

        val terrainKneeBoostL = min(aheadL * 16f, 6.4f) * 0.75f
        val terrainKneeBoostR = min(aheadR * 16f, 6.4f) * 0.75f
        val strideClearL = swingLiftNormL * (2.2f + 2.5f * sprintW + terrainKneeBoostL) * walkW * (1f - loadW * 0.2f)
        val strideClearR = swingLiftNormR * (2.2f + 2.5f * sprintW + terrainKneeBoostR) * walkW * (1f - loadW * 0.2f)

        val sideCrossClearL = abs(moveDirLeft) * swingLiftNormL * 1.4f * walkW
        val sideCrossClearR = abs(moveDirLeft) * swingLiftNormR * 1.4f * walkW

        var fwdFootL = (fwdNormL * stridePx * moveDirFwd) + sideCrossClearL
        var sideFootL = (fwdNormL * stridePx * moveDirLeft)
        var fwdFootR = (fwdNormR * stridePx * moveDirFwd) + sideCrossClearR
        var sideFootR = (fwdNormR * stridePx * moveDirLeft)

        if (sneakW > 0.2f && walkW < 0.25f) {
            fwdFootL += 1.8f * sneakW; fwdFootR -= 1.6f * sneakW
        }

        if (brakeStepW > 0.01f) {
            val brakeAmt = brakeStepW * 4.4f
            if (brakeStepFootSide > 0f) { fwdFootL += brakeDirFwd * brakeAmt; sideFootL += brakeDirLeft * brakeAmt }
            else { fwdFootR += brakeDirFwd * brakeAmt; sideFootR += brakeDirLeft * brakeAmt }
        }

        if (core.pushW > 0.01f) {
            val pSin = sin(core.pushPhase)
            fwdFootL += core.pushW * (-4.0f + pSin * 2.0f); fwdFootR += core.pushW * (-4.0f - pSin * 2.0f)
            sideFootL += core.pushW * 1.8f; sideFootR -= core.pushW * 1.8f
        }

        var shuffleLiftL = 0f; var shuffleLiftR = 0f
        var shuffleHeelYawL = 0f; var shuffleHeelYawR = 0f
        if (pivotShuffleW > 0.01f && walkW < 0.25f) {
            val arcLift = sin(pivotShufflePhase) * 2.4f * pivotShuffleW
            val arcStep = sin(pivotShufflePhase) * 1.6f * pivotShuffleW
            if (pivotShuffleFoot > 0f) {
                shuffleLiftL = arcLift; fwdFootL += arcStep * 0.7f
                shuffleHeelYawR = -pivotTurnSign * 12f * sin(pivotShufflePhase) * pivotShuffleW
            } else {
                shuffleLiftR = arcLift; fwdFootR += arcStep * 0.7f
                shuffleHeelYawL = -pivotTurnSign * 12f * sin(pivotShufflePhase) * pivotShuffleW
            }
        }

        if (slideW > 0.01f) {
            if (bio.slideKneeSide < 0f) { fwdFootL += slideW * 4.8f; fwdFootR -= slideW * 3.4f }
            else { fwdFootR += slideW * 4.8f; fwdFootL -= slideW * 3.4f }
        }

        val normalAirW = airW * (1f - highFallW)
        val jumpTakeoffW = (vertVel / 0.28f).coerceIn(0f, 1f) * normalAirW
        val jumpApexW = (1f - (abs(vertVel) / 0.22f).coerceIn(0f, 1f)) * normalAirW
        val jumpDescentW = (-vertVel / 0.35f).coerceIn(0f, 1f) * normalAirW

        var airLiftL = 0f; var airFwdL = 0f
        var airLiftR = 0f; var airFwdR = 0f
        if (normalAirW > 0.01f && core.vaultW < 0.2f) {
            val leadIsLeft = bio.jumpLeadFootSide > 0f
            if (leadIsLeft) {
                airLiftL = 4.2f * jumpTakeoffW + 2.4f * jumpApexW + 1.2f * jumpDescentW
                airFwdL = 4.0f * jumpTakeoffW + 2.4f * jumpApexW + 2.2f * jumpDescentW
                airLiftR = 0.3f * jumpTakeoffW + 1.6f * jumpApexW + 0.8f * jumpDescentW
                airFwdR = -3.2f * jumpTakeoffW - 1.2f * jumpApexW - 0.6f * jumpDescentW
            } else {
                airLiftR = 4.2f * jumpTakeoffW + 2.4f * jumpApexW + 1.2f * jumpDescentW
                airFwdR = 4.0f * jumpTakeoffW + 2.4f * jumpApexW + 2.2f * jumpDescentW
                airLiftL = 0.3f * jumpTakeoffW + 1.6f * jumpApexW + 0.8f * jumpDescentW
                airFwdL = -3.2f * jumpTakeoffW - 1.2f * jumpApexW - 0.6f * jumpDescentW
            }
        }
        fwdFootL += airFwdL; fwdFootR += airFwdR

        val fatigueBuckleL = max(0f, sinP) * fatigueW * 1.45f * walkW
        val fatigueBuckleR = max(0f, -sinP) * fatigueW * 1.45f * walkW
        val hitDropL = if (bio.hitMatrix.falterFootSide > 0) hitLegFalter else 0f
        val hitDropR = if (bio.hitMatrix.falterFootSide < 0) hitLegFalter else 0f
        val rollBuckleL = if (landingRollSide > 0f) landingRollW * 4.2f else landingRollW * 1.2f
        val rollBuckleR = if (landingRollSide < 0f) landingRollW * 4.2f else landingRollW * 1.2f
        val brakeKneeDipL = if (brakeStepFootSide > 0f) brakeStepW * 2.2f else 0f
        val brakeKneeDipR = if (brakeStepFootSide < 0f) brakeStepW * 2.2f else 0f
        val vaultLegTuck = core.vaultW * sin(core.vaultPhase * Math.PI.toFloat()) * (if (bio.bracingSolver.vaultTargetHeightBlocks > 1.2f) 5.8f else 3.8f)

        val relLiftL = (liftLPx - minLiftPx).coerceIn(0f, 8.2f)
        val relLiftR = (liftRPx - minLiftPx).coerceIn(0f, 8.2f)
        if (relLiftL > 1.2f) fwdFootL += relLiftL * 0.85f
        if (relLiftR > 1.2f) fwdFootR += relLiftR * 0.85f

        val qPelvis = soa.getLocalQuat(JointId.PELVIS)
        val waistPos = Vec3f(pelvisShiftX, waistY, core.pelvisOffsetZ)
        val hipPosL = waistPos + qPelvis.rotateVec(Vec3f(1.9f, 0f, 0f))
        val hipPosR = waistPos + qPelvis.rotateVec(Vec3f(-1.9f, 0f, 0f))

        // Вращаем шаг и полюса колен вместе с тазом, чтобы при повороте на месте ноги НЕ заваливались вбок!
        val lOffsetPelvis = qPelvis.rotateVec(Vec3f(sideFootL, 0f, -fwdFootL))
        val rOffsetPelvis = qPelvis.rotateVec(Vec3f(sideFootR, 0f, -fwdFootR))

        val floorBaseY = if (isSneakingRaw) 21.4f else 24.0f
        val effFloorLiftL = liftLPx.coerceIn(-9.2f, 8.2f)
        val effFloorLiftR = liftRPx.coerceIn(-9.2f, 8.2f)

        val targetYL = (floorBaseY - effFloorLiftL - strideClearL - shuffleLiftL - airLiftL - vaultLegTuck -
                fatigueBuckleL - hitDropL - rollBuckleL - brakeKneeDipL - (if (bio.slideKneeSide > 0f) slideW * 2.6f else 0f))
            .coerceIn(hipPosL.y + 4.0f, hipPosL.y + 11.99f)
        val targetYR = (floorBaseY - effFloorLiftR - strideClearR - shuffleLiftR - airLiftR - vaultLegTuck -
                fatigueBuckleR - hitDropR - rollBuckleR - brakeKneeDipR - (if (bio.slideKneeSide < 0f) slideW * 2.6f else 0f))
            .coerceIn(hipPosR.y + 4.0f, hipPosR.y + 11.99f)

        var goalL = Vec3f(hipPosL.x + lOffsetPelvis.x, targetYL, hipPosL.z + lOffsetPelvis.z)
        var goalR = Vec3f(hipPosR.x + rOffsetPelvis.x, targetYR, hipPosR.z + rOffsetPelvis.z)

        if (bio.currOnGround && highFallW < 0.25f && core.vaultW < 0.2f) {
            bio.voxelBarrier.bodyPxToWorld(px, py, pz, fwdX, fwdZ, leftX, leftZ, goalL, footWorldScratch)
            bio.voxelBarrier.projectFootWorld(footWorldScratch[0], footWorldScratch[1], footWorldScratch[2], py, allowStepUp = true, outWorld = footWorldScratch)
            val pL = bio.voxelBarrier.worldToBodyPx(px, py, pz, fwdX, fwdZ, leftX, leftZ, footWorldScratch[0], footWorldScratch[1], footWorldScratch[2])
            goalL = Vec3f(pL.x, pL.y.coerceIn(hipPosL.y + 4.0f, hipPosL.y + 11.99f), pL.z)

            bio.voxelBarrier.bodyPxToWorld(px, py, pz, fwdX, fwdZ, leftX, leftZ, goalR, footWorldScratch)
            bio.voxelBarrier.projectFootWorld(footWorldScratch[0], footWorldScratch[1], footWorldScratch[2], py, allowStepUp = true, outWorld = footWorldScratch)
            val pR = bio.voxelBarrier.worldToBodyPx(px, py, pz, fwdX, fwdZ, leftX, leftZ, footWorldScratch[0], footWorldScratch[1], footWorldScratch[2])
            goalR = Vec3f(pR.x, pR.y.coerceIn(hipPosR.y + 4.0f, hipPosR.y + 11.99f), pR.z)
        }

        // Полюс колена ориентирован по тазу (никогда не заваливает колени боком при повороте камеры!)
        var (orientL, kneeL) = solveLegWithPelvisPole(hipPosL, goalL, qPelvis, sideSign = 1f)
        var (orientR, kneeR) = solveLegWithPelvisPole(hipPosR, goalR, qPelvis, sideSign = -1f)

        if (bio.currOnGround && highFallW < 0.25f && core.vaultW < 0.2f) {
            val adjL = projectKneeOut(kneeL, goalL, px, py, pz, fwdX, fwdZ, leftX, leftZ, bio.voxelBarrier)
            if (adjL != null) {
                goalL = adjL.first; waistY -= adjL.second
                orientL = solveLegWithPelvisPole(hipPosL, goalL, qPelvis, sideSign = 1f).first
            }
            val adjR = projectKneeOut(kneeR, goalR, px, py, pz, fwdX, fwdZ, leftX, leftZ, bio.voxelBarrier)
            if (adjR != null) {
                goalR = adjR.first; waistY -= adjR.second
                orientR = solveLegWithPelvisPole(hipPosR, goalR, qPelvis, sideSign = -1f).first
            }
        }

        val flatSoleMicroTurnL = loadW * max(0f, sinP) * 4.5f - slopeL * 0.12f
        val flatSoleMicroTurnR = loadW * max(0f, -sinP) * 4.5f - slopeR * 0.12f
        val spreadDeg = 1.4f + sneakW * 2.6f + loadW * 2.0f + brakeW * 4.0f + slideW * 4.5f

        val qPelvisInv = qPelvis.conjugate()
        val qThighLLocal = (qPelvisInv * orientL.upperWorldQuat * Quatf.fromEulerDeg(0f, shuffleHeelYawL - flatSoleMicroTurnL * 0.5f, -spreadDeg)).normalized()
        val qThighRLocal = (qPelvisInv * orientR.upperWorldQuat * Quatf.fromEulerDeg(0f, shuffleHeelYawR + flatSoleMicroTurnR * 0.5f, spreadDeg)).normalized()

        soa.setQuat(JointId.LEFT_THIGH, qThighLLocal)
        soa.setQuat(JointId.LEFT_SHIN, Quatf.fromAxisAngle(Vec3f.X_AXIS, (orientL.lowerHingeXRad + flatSoleMicroTurnL * DEG_TO_RAD).coerceIn(0f, 2.30f)))

        soa.setQuat(JointId.RIGHT_THIGH, qThighRLocal)
        soa.setQuat(JointId.RIGHT_SHIN, Quatf.fromAxisAngle(Vec3f.X_AXIS, (orientR.lowerHingeXRad + flatSoleMicroTurnR * DEG_TO_RAD).coerceIn(0f, 2.30f)))

        if (highFallW > 0.01f) {
            val fallLeg = sin(timeSec * 17f) * 34f
            soa.slerpJointTo(JointId.RIGHT_THIGH, Quatf.fromEulerDeg(fallLeg - 10f, 0f, 8f), highFallW)
            soa.slerpJointTo(JointId.RIGHT_SHIN, Quatf.fromEulerDeg(44f + cos(timeSec * 17f) * 30f, 0f, 0f), highFallW)
            soa.slerpJointTo(JointId.LEFT_THIGH, Quatf.fromEulerDeg(-fallLeg - 10f, 0f, -8f), highFallW)
            soa.slerpJointTo(JointId.LEFT_SHIN, Quatf.fromEulerDeg(44f - cos(timeSec * 17f) * 30f, 0f, 0f), highFallW)
        }

        return LowerOutput(pelvisShiftX, waistY, liftLPx, liftRPx)
    }

    private fun solveLegWithPelvisPole(
        hipPosPx: Vec3f,
        footGoalPx: Vec3f,
        qPelvis: Quatf,
        sideSign: Float
    ): Pair<dev.oter.maniaccore.common.utils.math.IkSolver.TwoBoneOrientations, Vec3f> {
        val fwdLocal = qPelvis.rotateVec(Vec3f(sideSign * 0.5f, 5.0f, -18.0f))
        val kneeRest = hipPosPx + qPelvis.rotateVec(Vec3f(0f, 6f, -0.04f))
        val footRest = hipPosPx + qPelvis.rotateVec(Vec3f(0f, 12f, 0f))
        val pole = hipPosPx + fwdLocal

        val solved = dev.oter.maniaccore.common.utils.math.IkSolver.solve(
            joints = listOf(hipPosPx, kneeRest, footRest),
            goal = footGoalPx,
            bendToward = pole,
            bendAxis = qPelvis.rotateVec(Vec3f.X_AXIS),
            maxStretch = 1f,
            restReach = 11.98f
        )
        val orient = dev.oter.maniaccore.common.utils.math.IkSolver.bakeTwoBoneOrientations(
            root = solved.joints[0], mid = solved.joints[1], end = solved.joints[2],
            pole = pole, isLeg = true
        )
        return orient to solved.joints[1]
    }

    private fun projectKneeOut(
        kneeLocal: Vec3f, goalLocal: Vec3f,
        px: Float, py: Float, pz: Float,
        fwdX: Float, fwdZ: Float, leftX: Float, leftZ: Float,
        barrier: VoxelCollisionBarrier
    ): Pair<Vec3f, Float>? {
        barrier.bodyPxToWorld(px, py, pz, fwdX, fwdZ, leftX, leftZ, kneeLocal, kneeWorldScratch)
        if (!barrier.projectBoxOut(kneeWorldScratch[0], kneeWorldScratch[1], kneeWorldScratch[2], 0.11f, 0.11f, kneeWorldScratch)) {
            return null
        }
        val projKnee = barrier.worldToBodyPx(px, py, pz, fwdX, fwdZ, leftX, leftZ, kneeWorldScratch[0], kneeWorldScratch[1], kneeWorldScratch[2])
        val pushBackZ = (projKnee.z - kneeLocal.z).coerceAtLeast(0f)
        val pushUpY = (kneeLocal.y - projKnee.y).coerceAtLeast(0f)
        if (pushBackZ <= 0.1f && pushUpY <= 0.1f) return null
        val newGoal = Vec3f(goalLocal.x, (goalLocal.y - pushUpY * 0.65f).coerceAtLeast(16.0f), goalLocal.z + pushBackZ * 0.85f)
        return newGoal to (pushUpY * 0.45f).coerceIn(0f, 2.0f)
    }
}