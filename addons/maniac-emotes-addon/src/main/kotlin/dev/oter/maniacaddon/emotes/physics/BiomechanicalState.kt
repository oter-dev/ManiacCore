package dev.oter.maniacaddon.emotes.physics

import dev.oter.maniaccore.common.utils.math.DEG_TO_RAD
import dev.oter.maniaccore.common.utils.math.LimbHitboxRig
import dev.oter.maniaccore.common.utils.math.SpringDamper1D
import dev.oter.maniaccore.api.ManiacApi
import net.minecraft.client.Minecraft
import net.minecraft.world.entity.player.Player
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.sqrt

class BiomechanicalState {
    private var prevVx = 0f; private var prevVy = 0f; private var prevVz = 0f
    private var prevBodyYaw = 0f; private var prevHeadPitch = 0f
    private var prevHeadYawWorld = 0f

    var prevPosX = 0f; var currPosX = 0f
    var prevPosY = 0f; var currPosY = 0f
    var prevPosZ = 0f; var currPosZ = 0f
    var prevYawDeg = 0f; var currYawDeg = 0f
    var prevHeadYawWorldDeg = 0f; var currHeadYawWorldDeg = 0f
    var currOnGround = true
    var prevVertVel = 0f; var currVertVel = 0f
    var lastResolvedWaistY = 12f

    // 1. Вращение камеры на месте (Procedural Pivot & Foot Shuffle)
    var prevAnchoredPelvisYaw = 0f; var anchoredPelvisYaw = 0f
    private var targetAnchoredPelvisYaw = 0f
    var prevPivotShuffleWeight = 0f; var pivotShuffleWeight = 0f
    var prevPivotShufflePhase = 0f; var pivotShufflePhase = 0f
    var pivotTurnSign = 1f
    var pivotShuffleFoot = 1f
    private var pivotStepTicks = 0
    private var pivotStartYaw = 0f
    private var initializedYaw = false

    // 2. Омнинаправленный вектор шага и тормозной шаг 180°
    var prevMoveDirFwd = 1f; var moveDirFwd = 1f
    var prevMoveDirLeft = 0f; var moveDirLeft = 0f
    var prevBrakeStepWeight = 0f; var brakeStepWeight = 0f
    var brakeStepFootSide = 1f
    var brakeDirFwd = 1f; var brakeDirLeft = 0f
    private var brakeStepTicks = 0

    // Непрерывность фазы шага (Phase Continuity)
    private var stoppedTicks = 0
    private var savedIdlePhase = 0f
    var prevAirBlend = 0f; var airBlend = 0f
    var jumpLeadFootSide = 1f

    var prevGaitPhase = 0f; var gaitPhase = 0f
    var prevSpeedSmooth = 0f; var speedSmooth = 0f
    var prevSprintBlend = 0f; var sprintBlend = 0f
    var prevSneakBlend = 0f; var sneakBlend = 0f
    var prevHighFallBlend = 0f; var highFallBlend = 0f
    var prevAdrenaline = 0f; var adrenaline = 0f
    var prevLoadNormalized = 0f; var loadNormalized = 0f
    var prevBrakeIntensity = 0f; var brakeIntensity = 0f
    var prevIsManiac = false; var isManiac = false
    var fallDistance = 0f

    var prevSlideCrouchWeight = 0f; var slideCrouchWeight = 0f
    var slideKneeSide = 1f
    private var slideCrouchTicks = 0
    var prevQuadSettleWeight = 0f; var quadSettleWeight = 0f

    var prevLandingRollWeight = 0f; var landingRollWeight = 0f
    var landingRollSide = 1f
    private var landingRollTicks = 0

    val footLiftSpringL = SpringDamper1D(omega = 20f, zeta = 0.80f)
    val footLiftSpringR = SpringDamper1D(omega = 20f, zeta = 0.80f)
    var prevStepAheadL = 0f; var stepAheadL = 0f
    var prevStepAheadR = 0f; var stepAheadR = 0f
    var prevSlopeL = 0f; var slopeL = 0f
    var prevSlopeR = 0f; var slopeR = 0f

    val torsoYawFollow = SymplecticInertiaChannel(mass = 1.4f, stiffness = 135f, damping = 14.5f)
    val torsoPitchInertia = SymplecticInertiaChannel(mass = 2.4f, stiffness = 175f, damping = 17.5f)
    val chestCascadeInertia = SymplecticInertiaChannel(mass = 1.6f, stiffness = 145f, damping = 15.0f)
    val torsoRollBank = SymplecticInertiaChannel(mass = 2.1f, stiffness = 165f, damping = 16.5f)
    val torsoYawLag = SymplecticInertiaChannel(mass = 1.8f, stiffness = 145f, damping = 15.5f)
    val armSwingLag = SymplecticInertiaChannel(mass = 1.05f, stiffness = 128f, damping = 12.5f)
    val pelvisImpactSink = SymplecticInertiaChannel(mass = 2.0f, stiffness = 250f, damping = 19.0f)

    val voxelBarrier = VoxelCollisionBarrier()
    val limbHitboxes = LimbHitboxRig()
    val memory = MotionMemoryBuffer()
    val hitMatrix = HitReactionMatrix()
    val loadSystem = InventoryLoadEstimator
    val staminaController = PlayerStaminaController()
    val bracingSolver = ProximityBracingSolver()
    val tremor = ChaoticTremorAttractor()
    val soaBuffer = SkeletonSoABuffer()

    private val probeL = FloatArray(3)
    private val probeR = FloatArray(3)
    private var roleTickCounter = 0

    fun stepPhysics(player: Player, panicEmoteActive: Boolean) {
        val dt = 0.05f
        val mc = Minecraft.getInstance()
        val isLocal = player == mc.player

        prevPosX = currPosX; prevPosY = currPosY; prevPosZ = currPosZ
        prevYawDeg = currYawDeg
        prevHeadYawWorldDeg = currHeadYawWorldDeg
        prevVertVel = currVertVel
        currPosX = player.x.toFloat()
        currPosY = player.y.toFloat()
        currPosZ = player.z.toFloat()
        currYawDeg = player.yBodyRot
        currHeadYawWorldDeg = player.yHeadRot
        currOnGround = player.onGround()
        if (!initializedYaw) {
            initializedYaw = true
            prevPosX = currPosX; prevPosY = currPosY; prevPosZ = currPosZ
            prevYawDeg = currYawDeg; prevHeadYawWorldDeg = currHeadYawWorldDeg
            anchoredPelvisYaw = currYawDeg; prevAnchoredPelvisYaw = currYawDeg
            targetAnchoredPelvisYaw = currYawDeg
            prevHeadYawWorld = currHeadYawWorldDeg
        }

        voxelBarrier.rebuildTickCache(player)

        prevSpeedSmooth = speedSmooth
        prevSprintBlend = sprintBlend
        prevSneakBlend = sneakBlend
        prevAirBlend = airBlend
        prevHighFallBlend = highFallBlend
        prevAdrenaline = adrenaline
        prevLoadNormalized = loadNormalized
        prevBrakeIntensity = brakeIntensity
        prevGaitPhase = gaitPhase
        prevSlideCrouchWeight = slideCrouchWeight
        prevQuadSettleWeight = quadSettleWeight
        prevLandingRollWeight = landingRollWeight
        prevAnchoredPelvisYaw = anchoredPelvisYaw
        prevPivotShuffleWeight = pivotShuffleWeight
        prevPivotShufflePhase = pivotShufflePhase
        prevMoveDirFwd = moveDirFwd
        prevMoveDirLeft = moveDirLeft
        prevBrakeStepWeight = brakeStepWeight
        prevStepAheadL = stepAheadL; prevStepAheadR = stepAheadR
        prevSlopeL = slopeL; prevSlopeR = slopeR
        prevIsManiac = isManiac

        val load = loadSystem.evaluate(player)
        loadNormalized += (load.normalizedLoad - loadNormalized) * (1f - exp(-8f * dt))

        if (roleTickCounter++ % 5 == 0) {
            isManiac = runCatching {
                ManiacApi.game().matchState.value.players[player.uuid]?.role?.name == "MANIAC"
            }.getOrDefault(false)
        }

        val vx = (player.x - player.xo).toFloat()
        val vy = (player.y - player.yo).toFloat()
        val vz = (player.z - player.zo).toFloat()
        currVertVel = vy
        val horizSpeed = sqrt(vx * vx + vz * vz)
        val healthRatio = (player.health / player.maxHealth.coerceAtLeast(1f)).coerceIn(0f, 1f)

        val yawRad = player.yBodyRot * DEG_TO_RAD
        val fwdX = -sin(yawRad); val fwdZ = cos(yawRad)
        val leftX = cos(yawRad); val leftZ = sin(yawRad)
        val fwdVel = vx * fwdX + vz * fwdZ
        val latVel = vx * leftX + vz * leftZ

        // 1. Вращение камеры на месте (без заваливания ног вбок!)
        val dHeadWorld = wrapDeg(player.yHeadRot - prevHeadYawWorld)
        prevHeadYawWorld = player.yHeadRot

        if (horizSpeed > 0.038f || !player.onGround()) {
            anchoredPelvisYaw = lerpAngleDeg(anchoredPelvisYaw, player.yBodyRot, 1f - exp(-20f * dt))
            targetAnchoredPelvisYaw = anchoredPelvisYaw
            pivotStepTicks = 0
            pivotShuffleWeight += (0f - pivotShuffleWeight) * (1f - exp(-15f * dt))
            pivotShufflePhase = 0f
        } else {
            val yawGap = wrapDeg(player.yHeadRot - anchoredPelvisYaw)
            val absGap = abs(yawGap)
            val fastSpin = abs(dHeadWorld) > 15f && absGap > 28f

            if (pivotStepTicks == 0 && (absGap > 45f || fastSpin)) {
                pivotStepTicks = 1
                pivotStartYaw = anchoredPelvisYaw
                targetAnchoredPelvisYaw = pivotStartYaw + yawGap.coerceIn(-68f, 68f)
                pivotTurnSign = if (yawGap >= 0f) 1f else -1f
                pivotShuffleFoot = -pivotShuffleFoot
            }

            if (pivotStepTicks > 0) {
                pivotStepTicks++
                val stepDur = 7
                val t = (pivotStepTicks.toFloat() / stepDur.toFloat()).coerceIn(0f, 1f)
                val smoothT = t * t * (3f - 2f * t)
                anchoredPelvisYaw = lerpAngleDeg(pivotStartYaw, targetAnchoredPelvisYaw, smoothT)
                pivotShufflePhase = t * PI.toFloat()
                if (pivotStepTicks >= stepDur) {
                    pivotStepTicks = 0
                    anchoredPelvisYaw = targetAnchoredPelvisYaw
                    pivotShufflePhase = 0f
                }
            }
            val targetShuffleW = if (pivotStepTicks > 0) 1f else 0f
            pivotShuffleWeight += (targetShuffleW - pivotShuffleWeight) * (1f - exp(-(if (targetShuffleW > pivotShuffleWeight) 26f else 14f) * dt))
        }

        val spineHeadGap = wrapDeg(player.yHeadRot - anchoredPelvisYaw).coerceIn(-68f, 68f)
        torsoYawFollow.applyForce((spineHeadGap * 0.45f - torsoYawFollow.pos) * 140f, dt)

        // 2. Омнинаправленный вектор шага: при скорости < 0.045 затухает в (1, 0), чтобы ноги в покое стояли ровно!
        if (horizSpeed > 0.045f) {
            val targetFwd = (fwdVel / horizSpeed).coerceIn(-1f, 1f)
            val targetLeft = (latVel / horizSpeed).coerceIn(-1f, 1f)
            moveDirFwd += (targetFwd - moveDirFwd) * (1f - exp(-16f * dt))
            moveDirLeft += (targetLeft - moveDirLeft) * (1f - exp(-16f * dt))
            val len = sqrt(moveDirFwd * moveDirFwd + moveDirLeft * moveDirLeft).coerceAtLeast(1e-4f)
            moveDirFwd /= len; moveDirLeft /= len
        } else {
            moveDirFwd += (1f - moveDirFwd) * (1f - exp(-18f * dt))
            moveDirLeft += (0f - moveDirLeft) * (1f - exp(-18f * dt))
        }

        val prevSpeed = sqrt(prevVx * prevVx + prevVz * prevVz)
        val dotDir = if (prevSpeed > 0.05f && horizSpeed > 0.05f) {
            (prevVx * vx + prevVz * vz) / (prevSpeed * horizSpeed)
        } else 1f

        val dvx = (vx - prevVx) / dt
        val dvz = (vz - prevVz) / dt
        val fwdAccel = dvx * fwdX + dvz * fwdZ
        val latAccel = dvx * leftX + dvz * leftZ

        val dYaw = wrapDeg(player.yBodyRot - prevBodyYaw)
        val dPitch = player.xRot - prevHeadPitch

        val hardStop = (prevSpeed > 0.12f && horizSpeed < 0.045f)
        val sharpReversal = (dotDir < -0.18f && prevSpeed > 0.10f)
        if (sharpReversal && brakeStepTicks == 0 && player.onGround()) {
            brakeStepTicks = 8
            brakeStepFootSide = memory.lastSupportFoot().toFloat()
            val prevFwd = (prevVx * fwdX + prevVz * fwdZ) / prevSpeed
            val prevLeft = (prevVx * leftX + prevVz * leftZ) / prevSpeed
            brakeDirFwd = prevFwd.coerceIn(-1f, 1f)
            brakeDirLeft = prevLeft.coerceIn(-1f, 1f)
            torsoPitchInertia.impulse(prevFwd * 85f)
            torsoRollBank.impulse(-prevLeft * 75f)
        }
        if (brakeStepTicks > 0) brakeStepTicks--
        val brakeStepTarget = if (brakeStepTicks > 0) sin((brakeStepTicks / 8f) * PI.toFloat()).coerceIn(0f, 1f) else 0f
        brakeStepWeight += (brakeStepTarget - brakeStepWeight) * (1f - exp(-22f * dt))

        val targetBrake = when {
            sharpReversal -> 1.0f
            hardStop -> ((prevSpeed - horizSpeed) * 5.2f).coerceIn(0.3f, 1.0f)
            else -> 0f
        }
        brakeIntensity += (targetBrake - brakeIntensity) * (1f - exp(-12f * dt))

        // 3. Контекстный присед, отрыв в прыжок и приземление
        val startedSneaking = player.isShiftKeyDown && !memory.wasSneakingTicksAgo(0)
        if (startedSneaking) {
            val recentPeak = memory.recentPeakSpeed(8)
            if (recentPeak > 0.145f && player.onGround()) {
                slideCrouchTicks = 13
                slideKneeSide = memory.lastSupportFoot().toFloat()
                torsoPitchInertia.impulse(95f)
            } else {
                slideCrouchTicks = 0
            }
        }
        if (slideCrouchTicks > 0) slideCrouchTicks--
        val slideTarget = if (slideCrouchTicks > 0 && player.isShiftKeyDown) (slideCrouchTicks / 13f).coerceIn(0f, 1f) else 0f
        slideCrouchWeight += (slideTarget - slideCrouchWeight) * (1f - exp(-18f * dt))
        val quadTarget = if (player.isShiftKeyDown && slideCrouchTicks == 0) 1f else 0f
        quadSettleWeight += (quadTarget - quadSettleWeight) * (1f - exp(-9f * dt))

        if (memory.wasOnGroundTicksAgo(0) && !player.onGround() && vy > 0.10f) {
            jumpLeadFootSide = (-memory.lastSupportFoot()).toFloat()
            torsoPitchInertia.impulse(-38f)
        }

        if (!player.onGround() && vy < -0.025f) {
            fallDistance += -vy
        } else if (player.onGround()) {
            if (!memory.wasOnGroundTicksAgo(0)) {
                val peakDown = max(-prevVy, memory.recentPeakDownwardSpeed(5))
                if (peakDown > 0.14f) {
                    val impactForce = (peakDown * 165f * (1f + loadNormalized * 0.65f)).coerceIn(20f, 250f)
                    pelvisImpactSink.applyForce(impactForce, dt, 1f + loadNormalized * 0.4f)
                    torsoPitchInertia.applyForce(impactForce * 0.72f, dt, 1f + loadNormalized * 0.4f)
                    chestCascadeInertia.applyForce(impactForce * 0.85f, dt)

                    if (healthRatio < 0.58f && peakDown > 0.34f) {
                        landingRollTicks = 16
                        landingRollSide = memory.lastSupportFoot().toFloat()
                    }
                }
            }
            fallDistance = 0f
        }
        if (landingRollTicks > 0) landingRollTicks--
        val rollTarget = if (landingRollTicks > 0) sin((landingRollTicks / 16f) * PI.toFloat()).coerceIn(0f, 1f) else 0f
        landingRollWeight += (rollTarget - landingRollWeight) * (1f - exp(-20f * dt))

        val loadCadenceScale = (1f - 0.35f * loadNormalized.coerceIn(0f, 1f))
        val strideGain = (2.08f - sprintBlend * 0.32f + sneakBlend * 0.28f) * loadCadenceScale
        val phaseDelta = horizSpeed * strideGain

        if (horizSpeed > 0.022f && player.onGround()) {
            if (stoppedTicks > 0) gaitPhase = savedIdlePhase
            stoppedTicks = 0
            gaitPhase += phaseDelta
            savedIdlePhase = gaitPhase
        } else {
            stoppedTicks++
            if (stoppedTicks == 1) savedIdlePhase = gaitPhase
        }

        staminaController.stepTick(
            player = player, isLocalPlayer = isLocal,
            horizSpeed = horizSpeed, phaseDelta = phaseDelta,
            isSprinting = player.isSprinting, isSneaking = player.isShiftKeyDown,
            onGround = player.onGround(), loadNormalized = loadNormalized, isManiacRole = isManiac
        )

        val effectiveSprint = player.isSprinting && !staminaController.isExhausted && horizSpeed > 0.11f
        val targetSpeed = horizSpeed.coerceIn(0f, 0.46f)
        speedSmooth += (targetSpeed - speedSmooth) * (1f - exp(-14f * dt))
        sprintBlend += ((if (effectiveSprint) 1f else 0f) - sprintBlend) * (1f - exp(-9f * dt))
        sneakBlend += ((if (player.isShiftKeyDown) 1f else 0f) - sneakBlend) * (1f - exp(-12f * dt))
        airBlend += ((if (!player.onGround()) 1f else 0f) - airBlend) * (1f - exp(-18f * dt))

        val highFallTarget = if (!player.onGround() && (fallDistance > 2.4f || vy < -0.52f)) 1f else 0f
        highFallBlend += (highFallTarget - highFallBlend) * (1f - exp(-10f * dt))

        val strideAmp = (speedSmooth * 3.8f).coerceIn(0f, 1f) * 0.28f
        val sinP = sin(gaitPhase)
        val cosP = cos(gaitPhase)
        voxelBarrier.sweepFootTerrainOmni(
            player.x, player.y, player.z, player.yBodyRot,
            isLeftFoot = true, strideLeftBlocks = -sinP * strideAmp * moveDirLeft,
            strideFwdBlocks = -sinP * strideAmp * moveDirFwd,
            moveLeftDir = moveDirLeft, moveFwdDir = moveDirFwd,
            onGround = player.onGround(), outResult = probeL
        )
        voxelBarrier.sweepFootTerrainOmni(
            player.x, player.y, player.z, player.yBodyRot,
            isLeftFoot = false, strideLeftBlocks = sinP * strideAmp * moveDirLeft,
            strideFwdBlocks = sinP * strideAmp * moveDirFwd,
            moveLeftDir = moveDirLeft, moveFwdDir = moveDirFwd,
            onGround = player.onGround(), outResult = probeR
        )

        val swingFactorL = max(0f, -cosP) * (speedSmooth * 4.5f).coerceIn(0f, 1f)
        val swingFactorR = max(0f, cosP) * (speedSmooth * 4.5f).coerceIn(0f, 1f)
        footLiftSpringL.stepTick(probeL[0], dt, omegaOverride = 28f - swingFactorL * 11f, zetaOverride = 0.84f)
        footLiftSpringR.stepTick(probeR[0], dt, omegaOverride = 28f - swingFactorR * 11f, zetaOverride = 0.84f)

        stepAheadL += (probeL[1] - stepAheadL) * 0.55f
        stepAheadR += (probeR[1] - stepAheadR) * 0.55f
        slopeL += (probeL[2] - slopeL) * 0.45f
        slopeR += (probeR[2] - slopeR) * 0.45f

        val pressingFwd = if (isLocal) mc.options.keyUp.isDown else (fwdVel > 0.025f || player.horizontalCollision)
        val pressingAny = if (isLocal) {
            mc.options.keyUp.isDown || mc.options.keyDown.isDown || mc.options.keyLeft.isDown || mc.options.keyRight.isDown
        } else (horizSpeed > 0.025f)

        bracingSolver.stepTick(
            player = player, vxWorld = vx, vyWorld = vy, vzWorld = vz,
            pressingForward = pressingFwd, pressingAnyMove = pressingAny,
            stamina = staminaController.stamina, isExhausted = staminaController.isExhausted,
            staminaCtrl = staminaController, barrier = voxelBarrier
        )

        hitMatrix.stepTick(player, memory, vx, vy, vz)

        val massScale = 1f + loadNormalized * 0.85f
        val extraReverseForce = if (sharpReversal) (prevVx * fwdX + prevVz * fwdZ) * 85f else 0f
        torsoPitchInertia.applyForce((-fwdAccel * 22f - dPitch * 6.5f + extraReverseForce) * massScale, dt, massScale)
        chestCascadeInertia.applyForce((-fwdAccel * 26f + extraReverseForce * 1.15f) * massScale, dt, massScale)
        torsoRollBank.applyForce((latAccel * 19f + dYaw * 16.5f) * massScale, dt, massScale)
        torsoYawLag.applyForce(-dYaw * 26f * massScale, dt, massScale)
        armSwingLag.applyForce((-fwdAccel * 28f - dYaw * 20f) * massScale, dt, massScale)
        pelvisImpactSink.applyForce(0f, dt)

        val fatigue = staminaController.fatigueIntensity
        val stressTarget = maxOf(
            highFallBlend,
            if (panicEmoteActive) 0.92f else 0f,
            fatigue * 1.10f,
            (1f - healthRatio) * 0.85f,
            sprintBlend * 0.25f
        )
        adrenaline += (stressTarget - adrenaline) * (1f - exp(-6f * dt))
        tremor.stepTick(0.08f + adrenaline * 1.15f + fatigue * 1.75f, 1.0f + fatigue * 0.95f)

        memory.push(
            velX = vx, velY = vy, velZ = vz,
            curPelvisY = lastResolvedWaistY, curPelvisYawDeg = anchoredPelvisYaw,
            phaseRad = gaitPhase, stamina = staminaController.stamina,
            loadNorm = loadNormalized, isSneaking = player.isShiftKeyDown,
            grounded = player.onGround(), bracingActive = bracingSolver.braceWeight > 0.35f
        )

        prevVx = vx; prevVy = vy; prevVz = vz
        prevBodyYaw = player.yBodyRot; prevHeadPitch = player.xRot
    }

    private fun wrapDeg(d: Float): Float {
        var r = d % 360f
        if (r >= 180f) r -= 360f
        if (r < -180f) r += 360f
        return r
    }

    private fun lerpAngleDeg(a: Float, b: Float, t: Float): Float = a + wrapDeg(b - a) * t
}