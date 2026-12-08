package dev.oter.maniacaddon.emotes.physics

import dev.oter.maniacaddon.emotes.client.AnimationStateManager
import dev.oter.maniacaddon.emotes.content.OterAnimations
import dev.oter.maniacaddon.emotes.engine.AnimationPipeline
import dev.oter.maniacaddon.emotes.engine.PlayerAnimationState
import dev.oter.maniacaddon.emotes.rig.BoneId
import dev.oter.maniaccore.api.ManiacApi
import dev.oter.maniaccore.common.utils.math.LimbHitboxRig
import dev.oter.maniaccore.kinematics.AnalyticalSpring1D
import dev.oter.maniaccore.kinematics.BodyHullSensors
import dev.oter.maniaccore.kinematics.FlatMath
import dev.oter.maniaccore.kinematics.JointConstraints
import dev.oter.maniaccore.kinematics.KIN_DEG_TO_RAD
import dev.oter.maniaccore.kinematics.KinJoint
import dev.oter.maniaccore.kinematics.MotionCurves
import dev.oter.maniaccore.kinematics.MotionEventBus
import dev.oter.maniaccore.kinematics.SkeletonPoseBuffer
import dev.oter.maniaccore.kinematics.VerletChain
import dev.oter.maniaccore.kinematics.WorldFootAnchor
import net.minecraft.client.Minecraft
import net.minecraft.world.InteractionHand
import net.minecraft.world.entity.player.Player
import net.minecraft.world.item.Item
import net.minecraft.world.item.ItemStack
import java.util.IdentityHashMap
import java.util.UUID
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

enum class HeldGripType { NONE, WEAPON, SHIELD, HEAVY_TOOL }

class BiomechanicalState {

    companion object {
        private val gripCache = IdentityHashMap<Item, HeldGripType>()

        private fun classifyGrip(stack: ItemStack): HeldGripType {
            if (stack.isEmpty) return HeldGripType.NONE
            return gripCache.computeIfAbsent(stack.item) { item ->
                val id = item.toString().lowercase()
                when {
                    "shield" in id -> HeldGripType.SHIELD
                    "sword" in id || "trident" in id || "mace" in id || "bow" in id || "crossbow" in id -> HeldGripType.WEAPON
                    "pickaxe" in id || "axe" in id || "shovel" in id -> HeldGripType.HEAVY_TOOL
                    else -> HeldGripType.NONE
                }
            }
        }
    }

    var prevPosX = 0f; var currPosX = 0f
    var prevPosY = 0f; var currPosY = 0f
    var prevPosZ = 0f; var currPosZ = 0f
    var prevYawDeg = 0f; var currYawDeg = 0f
    var prevHeadYawWorldDeg = 0f; var currHeadYawWorldDeg = 0f
    var currOnGround = true
    var prevVertVel = 0f; var currVertVel = 0f
    var isSneakingRaw = false
    var isSprintingRaw = false
    var hasMainHandItem = false
    var mainGrip = HeldGripType.NONE
    var offGrip = HeldGripType.NONE
    var healthRatio = 1f
    var coldWetWeight = 0f
    var isManiac = false
    var panicActive = false

    private var emaVx = 0f; private var emaVy = 0f; private var emaVz = 0f
    private var prevVx = 0f; private var prevVy = 0f; private var prevVz = 0f
    private var prevBodyYaw = 0f; private var prevHeadPitch = 0f
    private var initialized = false
    var fallDistance = 0f

    var prevGaitPhase = 0f; var gaitPhase = 0f
    var prevSpeedSmooth = 0f; var speedSmooth = 0f
    var walkBlend = 0f
    var sprintBlend = 0f
    var sneakBlend = 0f
    var airBlend = 0f
    var highFallBlend = 0f
    var prevLoadNormalized = 0f; var loadNormalized = 0f
    var adrenaline = 0f
    var chestBreathScale = 1f

    var anchoredPelvisYaw = 0f
    var moveDirFwd = 1f
    var moveDirLeft = 0f
    var jumpLeadFootSide = 1f
    var lastResolvedWaistY = 12f

    val slideSpring = AnalyticalSpring1D(omega = 16f, zeta = 0.85f)
    var slideKneeSide = 1f
    var prevSlideCrouchWeight = 0f; var slideCrouchWeight = 0f

    val landingRollSpring = AnalyticalSpring1D(omega = 13f, zeta = 0.90f)
    var prevLandingRollWeight = 0f; var landingRollWeight = 0f
    var landingRollSide = 1f

    val brakeStepSpring = AnalyticalSpring1D(omega = 18f, zeta = 0.80f)
    var brakeStepFootSide = 1f; var brakeDirFwd = 1f; var brakeDirLeft = 0f

    val torsoYawFollow = SymplecticInertiaChannel(mass = 1.4f, stiffness = 135f, damping = 14.5f)
    val torsoPitchInertia = SymplecticInertiaChannel(mass = 2.4f, stiffness = 175f, damping = 17.5f)
    val chestCascadeInertia = SymplecticInertiaChannel(mass = 1.6f, stiffness = 145f, damping = 15.0f)
    val torsoRollBank = SymplecticInertiaChannel(mass = 2.1f, stiffness = 165f, damping = 16.5f)
    val torsoYawLag = SymplecticInertiaChannel(mass = 1.8f, stiffness = 145f, damping = 15.5f)
    val armSwingLag = SymplecticInertiaChannel(mass = 1.05f, stiffness = 128f, damping = 12.5f)
    val pelvisImpactSink = SymplecticInertiaChannel(mass = 2.0f, stiffness = 250f, damping = 19.0f)

    val footGroundSpringL = AnalyticalSpring1D(omega = 22f, zeta = 1.0f)
    val footGroundSpringR = AnalyticalSpring1D(omega = 22f, zeta = 1.0f)
    val ceilingDuckSpring = AnalyticalSpring1D(omega = 16f, zeta = 1.0f)
    val wallAvoidRollSpring = AnalyticalSpring1D(omega = 14f, zeta = 1.0f)
    val comShiftXSpring = AnalyticalSpring1D(omega = 15f, zeta = 1.0f)
    val comShiftZSpring = AnalyticalSpring1D(omega = 15f, zeta = 1.0f)
    val idleContrappostoSpring = AnalyticalSpring1D(omega = 6.5f, zeta = 1.0f)
    val idleLookSpring = AnalyticalSpring1D(omega = 4.2f, zeta = 1.0f)

    private var idleStillSec = 0f
    private var lastHeadYawForIdle = 0f

    private var stepAheadL = 0f; private var stepAheadR = 0f
    private var slopeL = 0f; private var slopeR = 0f
    private var groundOffL = 0f; private var groundOffR = 0f

    private val probeL = FloatArray(3)
    private val probeR = FloatArray(3)
    private val tmpWorld = FloatArray(3)
    private val tmpPole = FloatArray(3)
    private val scratchQuat = FloatArray(4)

    val hullSensors = BodyHullSensors()
    val footAnchorL = WorldFootAnchor()
    val footAnchorR = WorldFootAnchor()
    val capeChain = VerletChain(nodeCount = 5, segmentLenPx = 2.6f)
    val profile = BiomechanicalProfile()
    val poseBuffer = SkeletonPoseBuffer()
    val limbHitboxes = LimbHitboxRig()

    val memory = MotionMemoryBuffer()
    val hitMatrix = HitReactionMatrix()
    val loadSystem = InventoryLoadEstimator
    val staminaController = PlayerStaminaController()
    val bracingSolver = ProximityBracingSolver()
    val voxelBarrier = VoxelCollisionBarrier()
    val tremor = ChaoticTremorAttractor()

    private var wasLockedL = false
    private var wasLockedR = false
    private var wasBracingWall = false
    private var lastFrameNano = 0L
    private var roleTickCounter = 0

    fun stepPhysics(player: Player, panicEmoteActive: Boolean) {
        val dt = 0.05f
        val mc = Minecraft.getInstance()
        val isLocal = player == mc.player
        panicActive = panicEmoteActive

        prevPosX = currPosX; prevPosY = currPosY; prevPosZ = currPosZ
        prevYawDeg = currYawDeg; prevHeadYawWorldDeg = currHeadYawWorldDeg
        prevVertVel = currVertVel
        prevSpeedSmooth = speedSmooth
        prevGaitPhase = gaitPhase
        prevLoadNormalized = loadNormalized
        prevSlideCrouchWeight = slideCrouchWeight
        prevLandingRollWeight = landingRollWeight

        currPosX = player.x.toFloat(); currPosY = player.y.toFloat(); currPosZ = player.z.toFloat()
        currYawDeg = player.yBodyRot; currHeadYawWorldDeg = player.yHeadRot
        currOnGround = player.onGround()
        isSneakingRaw = player.isShiftKeyDown
        isSprintingRaw = player.isSprinting
        hasMainHandItem = !player.mainHandItem.isEmpty
        mainGrip = classifyGrip(player.mainHandItem)
        offGrip = classifyGrip(player.getItemInHand(InteractionHand.OFF_HAND))

        healthRatio = (player.health / player.maxHealth.coerceAtLeast(1f)).coerceIn(0f, 1f)
        coldWetWeight = MotionCurves.damp(coldWetWeight, if (player.isInWaterOrRain) 1f else 0f, 3.5f, dt)

        val rawVx = (player.x - player.xo).toFloat()
        val rawVy = (player.y - player.yo).toFloat()
        val rawVz = (player.z - player.zo).toFloat()
        currVertVel = rawVy

        if (!initialized) {
            initialized = true
            prevPosX = currPosX; prevPosY = currPosY; prevPosZ = currPosZ
            prevYawDeg = currYawDeg; prevHeadYawWorldDeg = currHeadYawWorldDeg
            anchoredPelvisYaw = currYawDeg
            lastHeadYawForIdle = currHeadYawWorldDeg
            prevBodyYaw = currYawDeg; prevHeadPitch = player.xRot
            emaVx = rawVx; emaVy = rawVy; emaVz = rawVz
            capeChain.resetAt(0f, 1f, 2.2f)
        }

        val velAlpha = if (isLocal) 0.72f else 0.42f
        emaVx += (rawVx - emaVx) * velAlpha
        emaVy += (rawVy - emaVy) * velAlpha
        emaVz += (rawVz - emaVz) * velAlpha

        val horizSpeed = sqrt(emaVx * emaVx + emaVz * emaVz)
        val yawRad = player.yBodyRot * KIN_DEG_TO_RAD
        val fwdX = -sin(yawRad); val fwdZ = cos(yawRad)
        val leftX = cos(yawRad); val leftZ = sin(yawRad)
        val fwdVel = emaVx * fwdX + emaVz * fwdZ
        val latVel = emaVx * leftX + emaVz * leftZ

        if (horizSpeed > 0.015f) {
            val invS = 1f / horizSpeed
            val tFwd = (fwdVel * invS).coerceIn(-1f, 1f)
            val tLeft = (latVel * invS).coerceIn(-1f, 1f)
            val blend = MotionCurves.smoothstep(0.015f, 0.055f, horizSpeed)
            moveDirFwd = MotionCurves.damp(moveDirFwd, MotionCurves.lerp(1f, tFwd, blend), 14f, dt)
            moveDirLeft = MotionCurves.damp(moveDirLeft, MotionCurves.lerp(0f, tLeft, blend), 14f, dt)
            val l = sqrt(moveDirFwd * moveDirFwd + moveDirLeft * moveDirLeft).coerceAtLeast(1e-4f)
            moveDirFwd /= l; moveDirLeft /= l
        } else {
            moveDirFwd = MotionCurves.damp(moveDirFwd, 1f, 10f, dt)
            moveDirLeft = MotionCurves.damp(moveDirLeft, 0f, 10f, dt)
        }

        if (roleTickCounter++ % 5 == 0) {
            isManiac = runCatching {
                ManiacApi.game().matchState.value.players[player.uuid]?.role?.name == "MANIAC"
            }.getOrDefault(false)
        }

        val load = loadSystem.evaluate(player)
        loadNormalized = MotionCurves.damp(loadNormalized, load.normalizedLoad, 8f, dt)

        hullSensors.updateTick(player, player.yBodyRot, moveDirFwd, moveDirLeft)
        voxelBarrier.rebuildTickCache(player)

        val strideAmp = MotionCurves.smoothstep(0.01f, 0.22f, horizSpeed) * 0.28f
        val sinP = sin(gaitPhase)
        hullSensors.probeFootGround(
            player.x, player.y, player.z, fwdX, fwdZ, leftX, leftZ,
            isLeft = true, -sinP * strideAmp * moveDirLeft, -sinP * strideAmp * moveDirFwd,
            moveDirLeft, moveDirFwd, currOnGround, probeL
        )
        hullSensors.probeFootGround(
            player.x, player.y, player.z, fwdX, fwdZ, leftX, leftZ,
            isLeft = false, sinP * strideAmp * moveDirLeft, sinP * strideAmp * moveDirFwd,
            moveDirLeft, moveDirFwd, currOnGround, probeR
        )
        groundOffL = probeL[0]; stepAheadL += (probeL[1] - stepAheadL) * 0.55f; slopeL += (probeL[2] - slopeL) * 0.45f
        groundOffR = probeR[0]; stepAheadR += (probeR[1] - stepAheadR) * 0.55f; slopeR += (probeR[2] - slopeR) * 0.45f

        val prevSpeed = sqrt(prevVx * prevVx + prevVz * prevVz)
        val dvx = (emaVx - prevVx) / dt; val dvz = (emaVz - prevVz) / dt
        val fwdAccel = dvx * fwdX + dvz * fwdZ; val latAccel = dvx * leftX + dvz * leftZ
        val dYaw = MotionCurves.wrapDeg(player.yBodyRot - prevBodyYaw)
        val dPitch = player.xRot - prevHeadPitch

        val dotDir = if (prevSpeed > 0.04f && horizSpeed > 0.04f) {
            (prevVx * emaVx + prevVz * emaVz) / (prevSpeed * horizSpeed)
        } else 1f
        if (dotDir < -0.20f && prevSpeed > 0.11f && currOnGround && brakeStepSpring.value < 0.25f) {
            brakeStepFootSide = memory.lastSupportFoot().toFloat()
            brakeDirFwd = ((prevVx * fwdX + prevVz * fwdZ) / prevSpeed).coerceIn(-1f, 1f)
            brakeDirLeft = ((prevVx * leftX + prevVz * leftZ) / prevSpeed).coerceIn(-1f, 1f)
            brakeStepSpring.impulseToPeak(1.0f)
            torsoPitchInertia.impulse(brakeDirFwd * 80f)
            torsoRollBank.impulse(-brakeDirLeft * 70f)
        }

        if (isSneakingRaw && !memory.wasSneakingTicksAgo(0)) {
            val peak = memory.recentPeakSpeed(8)
            if (peak > 0.14f && currOnGround) {
                slideKneeSide = memory.lastSupportFoot().toFloat()
                slideSpring.impulseToPeak(1.0f)
                torsoPitchInertia.impulse(90f)
            }
        }

        if (memory.wasOnGroundTicksAgo(0) && !currOnGround && emaVy > 0.10f) {
            jumpLeadFootSide = (-memory.lastSupportFoot()).toFloat()
            torsoPitchInertia.impulse(-36f)
        }

        if (!currOnGround && emaVy < -0.025f) {
            fallDistance += -emaVy
        } else if (currOnGround) {
            if (!memory.wasOnGroundTicksAgo(0)) {
                val peakDown = max(-prevVy, memory.recentPeakDownwardSpeed(5))
                if (peakDown > 0.14f) {
                    val impact = (peakDown * 165f * (1f + loadNormalized * 0.65f)).coerceIn(20f, 250f)
                    pelvisImpactSink.applyForce(impact, dt, 1f + loadNormalized * 0.4f)
                    torsoPitchInertia.applyForce(impact * 0.72f, dt, 1f + loadNormalized * 0.4f)
                    chestCascadeInertia.applyForce(impact * 0.85f, dt)
                    MotionEventBus.emitHardLanding(player.uuid, player.x, player.y, player.z, (peakDown * 2.5f).coerceIn(0f, 1.5f))
                    if (healthRatio < 0.58f && peakDown > 0.34f) {
                        landingRollSide = memory.lastSupportFoot().toFloat()
                        landingRollSpring.impulseToPeak(1.0f)
                    }
                }
            }
            fallDistance = 0f
        }

        val cadenceGuess = (2.05f - sprintBlend * 0.30f) * profile.cadenceScale
        staminaController.stepTick(
            player = player, isLocalPlayer = isLocal,
            horizSpeed = horizSpeed, phaseDelta = horizSpeed * cadenceGuess,
            isSprinting = isSprintingRaw, isSneaking = isSneakingRaw,
            onGround = currOnGround, loadNormalized = loadNormalized, isManiacRole = isManiac
        )

        val pressingFwd = if (isLocal) mc.options.keyUp.isDown else (fwdVel > 0.025f || player.horizontalCollision)
        val pressingAny = if (isLocal) {
            mc.options.keyUp.isDown || mc.options.keyDown.isDown || mc.options.keyLeft.isDown || mc.options.keyRight.isDown
        } else (horizSpeed > 0.025f)

        bracingSolver.stepTick(
            player = player, vxWorld = emaVx, vyWorld = emaVy, vzWorld = emaVz,
            pressingForward = pressingFwd, pressingAnyMove = pressingAny,
            stamina = staminaController.stamina, isExhausted = staminaController.isExhausted,
            staminaCtrl = staminaController, barrier = voxelBarrier
        )

        val nowBracing = bracingSolver.braceWeight > 0.38f
        if (nowBracing && !wasBracingWall && fwdVel > 0.06f) {
            MotionEventBus.emitHandWallContact(
                player.uuid, false,
                hullSensors.frontHitWorldX.toDouble(), player.y + 1.2, hullSensors.frontHitWorldZ.toDouble(),
                (fwdVel * 3f).coerceIn(0.2f, 1.2f)
            )
        }
        wasBracingWall = nowBracing

        hitMatrix.stepTick(player, memory, emaVx, emaVy, emaVz)

        val massScale = 1f + loadNormalized * 0.85f
        torsoPitchInertia.applyForce((-fwdAccel * 20f - dPitch * 6.0f) * massScale, dt, massScale)
        chestCascadeInertia.applyForce((-fwdAccel * 24f) * massScale, dt, massScale)
        torsoRollBank.applyForce((latAccel * 18f + dYaw * 15f) * massScale, dt, massScale)
        torsoYawLag.applyForce(-dYaw * 24f * massScale, dt, massScale)
        armSwingLag.applyForce((-fwdAccel * 26f - dYaw * 18f) * massScale, dt, massScale)
        pelvisImpactSink.applyForce(0f, dt)

        val fatigue = staminaController.fatigueIntensity
        val stressTarget = maxOf(
            highFallBlend,
            if (panicEmoteActive) 0.92f else 0f,
            fatigue * 1.1f,
            (1f - healthRatio) * 0.85f,
            sprintBlend * 0.25f
        )
        adrenaline = MotionCurves.damp(adrenaline, stressTarget, 6f, dt)
        tremor.stepTick(profile.tremorAmp + adrenaline * 0.85f, 1.0f + fatigue * 0.9f)

        memory.push(
            velX = emaVx, velY = emaVy, velZ = emaVz,
            curPelvisY = lastResolvedWaistY, curPelvisYawDeg = anchoredPelvisYaw,
            phaseRad = gaitPhase, stamina = staminaController.stamina,
            loadNorm = loadNormalized, isSneaking = isSneakingRaw,
            grounded = currOnGround, bracingActive = nowBracing
        )

        prevVx = emaVx; prevVy = emaVy; prevVz = emaVz
        prevBodyYaw = player.yBodyRot; prevHeadPitch = player.xRot

        val now = System.nanoTime()
        if (lastFrameNano == 0L || (now - lastFrameNano) > 65_000_000L) {
            evaluateFramePose(player.uuid, 1.0f, forceStepDt = dt, lodTier = 1)
        }
    }

    fun evaluateFramePose(uuid: UUID, pt: Float, forceStepDt: Float = -1f, lodTier: Int = 0) {
        val nowNs = System.nanoTime()
        val dt: Float
        if (forceStepDt > 0f) {
            dt = forceStepDt
            lastFrameNano = nowNs
        } else {
            val elapsedNs = if (lastFrameNano == 0L) 16_000_000L else (nowNs - lastFrameNano)
            if (elapsedNs < 1_500_000L) return
            lastFrameNano = nowNs
            dt = (elapsedNs * 1e-9f).coerceIn(0.001f, 0.045f)
        }

        val anim = AnimationStateManager.getOrCreate(uuid)
        val timeSec = (anim.prevTickCount + (anim.tickCount - anim.prevTickCount) * pt) * 0.05f
        val px = MotionCurves.lerp(prevPosX, currPosX, pt)
        val py = MotionCurves.lerp(prevPosY, currPosY, pt)
        val pz = MotionCurves.lerp(prevPosZ, currPosZ, pt)
        val bodyYawInterp = prevYawDeg + MotionCurves.wrapDeg(currYawDeg - prevYawDeg) * pt
        val headYawWorld = prevHeadYawWorldDeg + MotionCurves.wrapDeg(currHeadYawWorldDeg - prevHeadYawWorldDeg) * pt
        val vertVel = MotionCurves.lerp(prevVertVel, currVertVel, pt)

        val horizSpeed = sqrt(emaVx * emaVx + emaVz * emaVz)
        speedSmooth = MotionCurves.damp(speedSmooth, horizSpeed.coerceIn(0f, 0.46f), 14f, dt)

        val rawWalkW = MotionCurves.smootherstep(0.008f, 0.088f, speedSmooth)
        val sprintAllowed = if (isSprintingRaw && !staminaController.isExhausted) 1f else 0f
        val rawSprintW = MotionCurves.smootherstep(0.11f, 0.21f, speedSmooth) * sprintAllowed
        val rawSneakW = if (isSneakingRaw) 1f else 0f
        val rawAirW = if (!currOnGround) 1f else 0f
        val rawHighFallW = if (!currOnGround && (fallDistance > 2.4f || vertVel < -0.52f)) 1f else 0f

        walkBlend = MotionCurves.damp(walkBlend, rawWalkW, 13f, dt)
        sprintBlend = MotionCurves.damp(sprintBlend, rawSprintW, 9f, dt)
        sneakBlend = MotionCurves.damp(sneakBlend, rawSneakW, 12f, dt)
        airBlend = MotionCurves.damp(airBlend, rawAirW, 16f, dt)
        highFallBlend = MotionCurves.damp(highFallBlend, rawHighFallW, 10f, dt)

        val idleW = (1f - walkBlend) * (1f - airBlend) * (1f - highFallBlend)
        val fatigueW = staminaController.sampleFatigue(pt)
        profile.evaluateFromState(loadNormalized, fatigueW, sneakBlend, healthRatio, coldWetWeight, if (isManiac) 1f else 0f, panicActive)

        val strideGain = (2.06f - sprintBlend * 0.30f + sneakBlend * 0.26f) * profile.cadenceScale
        val tickScale = dt / 0.05f
        if (walkBlend > 0.06f && currOnGround) {
            gaitPhase += speedSmooth * strideGain * tickScale
        } else if (currOnGround) {
            val neutral = MotionCurves.nearestNeutralPhase(gaitPhase)
            gaitPhase = MotionCurves.damp(gaitPhase, neutral, 9.5f, dt)
        }

        slideSpring.step(0f, dt)
        landingRollSpring.step(0f, dt)
        brakeStepSpring.step(0f, dt)
        slideCrouchWeight = slideSpring.value.coerceIn(0f, 1f)
        landingRollWeight = landingRollSpring.value.coerceIn(0f, 1f)

        footGroundSpringL.step(groundOffL * 16f, dt)
        footGroundSpringR.step(groundOffR * 16f, dt)

        val gap = MotionCurves.wrapDeg(headYawWorld - anchoredPelvisYaw)
        val deadzone = 36f
        val targetPelvisYaw = if (walkBlend > 0.12f || !currOnGround) {
            bodyYawInterp
        } else if (abs(gap) > deadzone) {
            headYawWorld - (if (gap > 0f) deadzone else -deadzone)
        } else {
            anchoredPelvisYaw
        }
        val prevAnchored = anchoredPelvisYaw
        anchoredPelvisYaw = MotionCurves.dampAngleDeg(anchoredPelvisYaw, targetPelvisYaw, if (walkBlend > 0.1f) 18f else 10f, dt)
        val pelvisLockOffset = MotionCurves.wrapDeg(anchoredPelvisYaw - bodyYawInterp).coerceIn(-68f, 68f)
        val pivotSpeed = abs(MotionCurves.wrapDeg(anchoredPelvisYaw - prevAnchored)) / dt
        val pivotTurnFactor = MotionCurves.smoothstep(25f, 180f, pivotSpeed) * idleW

        val ceilingTargetDrop = MotionCurves.smootherstep(0.42f, 0.02f, hullSensors.ceilingClearanceBlocks)
        ceilingDuckSpring.step(ceilingTargetDrop, dt)
        val wallBias = MotionCurves.smootherstep(0.36f, 0.16f, hullSensors.rightWallDistBlocks) -
                MotionCurves.smootherstep(0.36f, 0.16f, hullSensors.leftWallDistBlocks)
        wallAvoidRollSpring.step(wallBias, dt)

        val wanderTarget = (sin(timeSec * 0.53f) * 0.6f + sin(timeSec * 0.29f + 1.4f) * 0.4f) * idleW * profile.swayAmplitude
        idleContrappostoSpring.step(wanderTarget, dt)

        val headMoved = abs(MotionCurves.wrapDeg(headYawWorld - lastHeadYawForIdle)) > 0.25f
        lastHeadYawForIdle = headYawWorld
        if (speedSmooth < 0.015f && currOnGround && !headMoved && anim.activeEmoteId == null) {
            idleStillSec = (idleStillSec + dt).coerceAtMost(20f)
        } else {
            idleStillSec = 0f
        }
        val lookTarget = if (idleStillSec > 2.2f) {
            (sin(timeSec * 0.72f) * 0.65f + sin(timeSec * 1.18f + 0.8f) * 0.35f) * 15f *
                    MotionCurves.smoothstep(2.2f, 3.2f, idleStillSec) * idleW
        } else 0f
        idleLookSpring.step(lookTarget, dt)

        val sinP = sin(gaitPhase); val cosP = cos(gaitPhase)
        val breathWave = sin(timeSec * profile.breathFreq) * 0.7f + sin(timeSec * profile.breathFreq * 2f - 0.6f) * 0.3f
        chestBreathScale = 1f + breathWave * 0.014f * profile.breathAmp

        val braceW = bracingSolver.sampleBraceWeight(pt)
        val pushW = bracingSolver.sampleActivePushWeight(pt)
        val pushPhase = bracingSolver.samplePushPhase(pt)
        val lazyW = bracingSolver.sampleLazyLeanWeight(pt)
        val vaultW = bracingSolver.sampleVaultWeight(pt)
        val vaultPhase = bracingSolver.sampleVaultPhase(pt)

        val ceilingDuck = ceilingDuckSpring.value
        val wallAvoid = wallAvoidRollSpring.value
        val impactSink = pelvisImpactSink.sample(pt).coerceIn(0f, 6.8f)

        val pitchIn = torsoPitchInertia.sample(pt).coerceIn(-22f, 24f)
        val chestIn = chestCascadeInertia.sample(pt).coerceIn(-18f, 20f)
        val rollBank = torsoRollBank.sample(pt).coerceIn(-18f, 18f)
        val yawLag = torsoYawLag.sample(pt).coerceIn(-26f, 26f)
        val hitTwist = hitMatrix.spineTwistImpulse.sample(pt).coerceIn(-34f, 34f)
        val hitPitch = hitMatrix.spinePitchImpulse.sample(pt).coerceIn(-30f, 30f)

        val contra = idleContrappostoSpring.value
        val targetComX = (-sinP * 0.85f * walkBlend) + contra * 0.65f - wallAvoid * 0.7f
        val targetComZ = (braceW * 2.6f + pushW * 1.4f - hullSensors.ledgeDropFrontBlocks * 0.8f * walkBlend).coerceIn(-1.2f, 4.0f)
        comShiftXSpring.step(targetComX, dt)
        comShiftZSpring.step(targetComZ, dt)

        val omniOpenYaw = (moveDirLeft * (if (moveDirFwd < 0f) -12f else 12f)) * walkBlend
        val pelvisYaw = pelvisLockOffset * idleW + omniOpenYaw +
                sinP * (5.5f + 6.5f * sprintBlend) * walkBlend +
                slideCrouchWeight * 22f * slideKneeSide + landingRollWeight * 26f * landingRollSide
        val pelvisRoll = cosP * (2.4f + 1.6f * sprintBlend) * walkBlend + contra * 3.2f -
                moveDirLeft * (1.2f + 1.6f * sprintBlend) * walkBlend + landingRollWeight * 20f * landingRollSide
        val pelvisPitch = slideCrouchWeight * 12f + landingRollWeight * 24f + pushW * 5f +
                vaultW * sin(vaultPhase * PI.toFloat()) * 11f

        val liftLPx = footGroundSpringL.value
        val liftRPx = footGroundSpringR.value
        val minLiftPx = min(liftLPx, liftRPx)
        val terrainDropPx = if (liftLPx < -1.2f && liftRPx < -1.2f) (-max(liftLPx, liftRPx)).coerceIn(0f, 8.8f) else (-minLiftPx).coerceIn(-1.5f, 4.5f)
        val crouchPx = sneakBlend * 3.8f + slideCrouchWeight * 3.8f + landingRollWeight * 3.6f + ceilingDuck * 5.2f + profile.pelvisDropPx
        val waistY = 12f + terrainDropPx + impactSink + crouchPx + (if (isSneakingRaw) -2.0f else 0f)

        poseBuffer.resetPose(comShiftXSpring.value, waistY, comShiftZSpring.value)
        poseBuffer.setLocalEulerDeg(KinJoint.PELVIS, pelvisPitch, pelvisYaw, pelvisRoll)

        val crouchTorso = sneakBlend * 25f + slideCrouchWeight * 26f + landingRollWeight * 32f + ceilingDuck * 30f
        val slopeLean = ((stepAheadL + stepAheadR) * 14f - (slopeL + slopeR) * 0.18f).coerceIn(-8f, 14f) * walkBlend
        val jumpPitch = ((-vertVel / 0.30f).coerceIn(0f, 1f) * -7f + (-vertVel / 0.35f).coerceIn(0f, 1f) * 11f) * airBlend * (1f - highFallBlend)
        val fwdLean = moveDirFwd * (4.5f + 6.0f * sprintBlend) * walkBlend + slopeLean + jumpPitch +
                vaultW * sin(vaultPhase * PI.toFloat()) * 22f

        val chestFlex = profile.postureSlouchDeg * 0.62f + chestIn * 0.55f + breathWave * 1.5f * profile.breathAmp +
                crouchTorso * 0.55f + fwdLean * 0.65f + hitPitch * 0.6f + pushW * 10f + lazyW * 5f - highFallBlend * 8f
        val lumbarFlex = profile.postureSlouchDeg * 0.38f + pitchIn * 0.45f + crouchTorso * 0.45f +
                fwdLean * 0.35f + hitPitch * 0.4f + pushW * 6f - highFallBlend * 6f

        val headGap = MotionCurves.wrapDeg(headYawWorld - (bodyYawInterp + pelvisYaw)).coerceIn(-75f, 75f)
        val spineTwist = -sinP * (3.6f + 4.4f * sprintBlend) * walkBlend - omniOpenYaw * 0.65f +
                headGap * 0.24f * idleW + yawLag * 0.40f + hitTwist - wallAvoid * 14f - lazyW * 10f -
                slideCrouchWeight * 14f * slideKneeSide + landingRollWeight * 22f * landingRollSide
        val spineRoll = -pelvisRoll * 0.45f + rollBank * 0.50f - moveDirLeft * (2.2f + 2.8f * sprintBlend) * walkBlend -
                wallAvoid * 9f + sin(timeSec * 22f) * 6f * highFallBlend + landingRollWeight * 24f * landingRollSide

        poseBuffer.setLocalEulerDeg(KinJoint.LUMBAR_SPINE, lumbarFlex, spineTwist * 0.42f, spineRoll * 0.40f)
        poseBuffer.setLocalEulerDeg(KinJoint.CHEST, chestFlex, spineTwist * 0.58f, spineRoll * 0.60f)

        val headPitch = MotionCurves.lerp(anim.prevMotion.headPitchDeg, anim.currMotion.headPitchDeg, pt)
        val remYaw = MotionCurves.wrapDeg(headYawWorld - (bodyYawInterp + pelvisYaw + spineTwist)).coerceIn(-75f, 75f) +
                lazyW * sin(timeSec * 0.85f) * 24f + wallAvoid * 14f
        val trX = tremor.sampleX(pt); val trY = tremor.sampleY(pt); val trZ = tremor.sampleZ(pt)
        val totalSpinePitch = lumbarFlex + chestFlex
        val neckPitch = -(totalSpinePitch * 0.54f) + ceilingDuck * 18f + landingRollWeight * 16f - pushW * 9f
        val finalHeadPitch = headPitch - totalSpinePitch * 0.32f + highFallBlend * 28f + trX * 0.4f +
                hitMatrix.headWhipPitch.sample(pt).coerceIn(-34f, 34f) - ceilingDuck * 10f

        val idleYaw = idleLookSpring.value
        poseBuffer.setLocalEulerDeg(KinJoint.NECK, neckPitch, remYaw * 0.38f + idleYaw * 0.30f, -spineRoll * 0.45f)
        poseBuffer.setLocalEulerDeg(
            KinJoint.HEAD,
            finalHeadPitch,
            remYaw * 0.62f + idleYaw * 0.70f + hitMatrix.headWhipYaw.sample(pt).coerceIn(-38f, 38f),
            -spineRoll * 0.45f + trZ * 0.35f
        )

        solveUpperBodyAndArms(pt, timeSec, vertVel, breathWave, pushW, pushPhase, lazyW, vaultW, vaultPhase, braceW, wallAvoid, trX, trY, trZ, lodTier)
        solveLegsWithFootLocking(uuid, pt, dt, timeSec, px, py, pz, bodyYawInterp, vertVel, sinP, cosP, liftLPx, liftRPx, contra, pivotTurnFactor, lodTier)

        if (lodTier == 0) {
            val yawR = bodyYawInterp * KIN_DEG_TO_RAD
            val fx = -sin(yawR); val fz = cos(yawR); val lx = cos(yawR); val lz = sin(yawR)
            val vxLocal = (emaVx * lx + emaVz * lz) * 320f
            val vyLocal = -emaVy * 320f
            val vzLocal = -(emaVx * fx + emaVz * fz) * 320f
            capeChain.step(0f, waistY - 11f, 2.2f, vxLocal, vyLocal, vzLocal, dt, 0f, waistY - 3f, 0f, 4.6f)
        }

        applyActiveEmoteToBuffer(anim, pt)
        JointConstraints.clampAll(poseBuffer)
        poseBuffer.computeWorldTransforms()

        lastResolvedWaistY = waistY
        limbHitboxes.updateFromSkeletonBuffer(poseBuffer, px, py, pz, bodyYawInterp)
    }

    private fun solveUpperBodyAndArms(
        pt: Float, timeSec: Float, vertVel: Float,
        breathWave: Float, pushW: Float, pushPhase: Float, lazyW: Float, vaultW: Float, vaultPhase: Float,
        braceW: Float, wallAvoid: Float, trX: Float, trY: Float, trZ: Float, lodTier: Int
    ) {
        val armPhase = sin(gaitPhase - 0.36f)
        val foreLag = sin(gaitPhase - 0.78f)
        val armAmp = (26f + 28f * sprintBlend) * (1f - 0.35f * sneakBlend) * walkBlend * (1f - highFallBlend) * (1f - loadNormalized * 0.30f)
        val elbowBase = -7f - 48f * sprintBlend - 14f * sneakBlend - loadNormalized * 10f - coldWetWeight * 14f
        val armLag = armSwingLag.sample(pt).coerceIn(-26f, 26f)

        val normalAirW = airBlend * (1f - highFallBlend)
        val jumpUpW = (vertVel / 0.28f).coerceIn(0f, 1f) * normalAirW
        val jumpDownW = (-vertVel / 0.35f).coerceIn(0f, 1f) * normalAirW
        val airPitchR = (-46f * jumpLeadFootSide * jumpUpW) + (-24f * jumpDownW) - 12f * normalAirW
        val airPitchL = (46f * jumpLeadFootSide * jumpUpW) + (-24f * jumpDownW) - 12f * normalAirW
        val airFlare = (16f + 10f * jumpDownW) * normalAirW

        val flailA = sin(timeSec * 22f); val flailB = cos(timeSec * 26f)
        val slideBalArm = slideCrouchWeight * 36f * (-slideKneeSide)

        var itemPitchR = 0f; var itemYawR = 0f; var itemRollR = 0f; var itemElbowR = 0f
        var itemPitchL = 0f; var itemRollL = 0f; var itemElbowL = 0f
        if (braceW < 0.3f) {
            when (mainGrip) {
                HeldGripType.WEAPON -> {
                    itemPitchR = -16f + sprintBlend * 32f; itemYawR = -6f - sprintBlend * 14f
                    itemRollR = 5f + sprintBlend * 14f; itemElbowR = -22f + sprintBlend * 16f
                }
                HeldGripType.HEAVY_TOOL -> { itemPitchR = -10f; itemRollR = 4f; itemElbowR = -16f }
                HeldGripType.SHIELD -> { itemPitchR = -24f - sneakBlend * 14f; itemYawR = 22f; itemElbowR = -38f }
                HeldGripType.NONE -> if (hasMainHandItem) { itemPitchR = -12f; itemYawR = -4f; itemElbowR = -16f }
            }
            if (offGrip == HeldGripType.SHIELD) {
                val guard = (0.35f + sneakBlend * 0.65f + hitMatrix.hitWeight * 0.8f).coerceIn(0f, 1f)
                itemPitchL = -22f * guard; itemRollL = -10f * guard; itemElbowL = -36f * guard
            }
        }

        val hitProtect = hitMatrix.hitWeight * (
                if (hitMatrix.activeZone == HitReactionMatrix.HitZone.HEAD ||
                    hitMatrix.activeZone == HitReactionMatrix.HitZone.CHEST_FRONT
                ) 1f else 0f
                )

        val rPitch = -armPhase * armAmp * (1f - normalAirW) + airPitchR + armLag * 0.55f + trX * 0.65f +
                loadNormalized * 5f + itemPitchR - hitProtect * 52f - landingRollWeight * 32f +
                highFallBlend * (-132f + flailA * 28f) + hitMatrix.rightArmSnapPitch.sample(pt).coerceIn(-55f, 65f)
        val rYaw = trY * 0.35f + itemYawR + highFallBlend * (-12f + flailB * 14f)
        val rRoll = 3.8f + sneakBlend * 4f + loadNormalized * 3.5f + airFlare + trZ * 0.5f + max(0f, wallAvoid) * 14f +
                max(0f, slideBalArm) + itemRollR + hitMatrix.rightArmSnapRoll.sample(pt).coerceIn(-30f, 65f) +
                highFallBlend * (34f + flailB * 18f) + landingRollWeight * (if (landingRollSide < 0f) -28f else 32f)
        val rElbow = (elbowBase - max(0f, -foreLag) * (24f + 16f * sprintBlend) * walkBlend - normalAirW * 26f +
                armLag * 0.4f + itemElbowR - hitProtect * 58f - landingRollWeight * 42f).coerceIn(-138f, -2f) *
                (1f - highFallBlend) + highFallBlend * (-46f + flailB * 34f)

        val lPitch = armPhase * armAmp * (1f - normalAirW) + airPitchL + armLag * 0.55f - trX * 0.65f +
                loadNormalized * 5f + itemPitchL - hitProtect * 46f - landingRollWeight * 32f +
                highFallBlend * (-128f - flailA * 28f) + hitMatrix.leftArmSnapPitch.sample(pt).coerceIn(-55f, 65f)
        val lYaw = -trY * 0.35f + highFallBlend * (12f - flailB * 14f)
        val lRoll = -3.8f - sneakBlend * 4f - loadNormalized * 3.5f - airFlare - trZ * 0.5f - max(0f, -wallAvoid) * 14f -
                max(0f, -slideBalArm) + itemRollL + hitMatrix.leftArmSnapRoll.sample(pt).coerceIn(-65f, 30f) +
                highFallBlend * (-34f - flailB * 18f) + landingRollWeight * (if (landingRollSide > 0f) 28f else -32f)
        val lElbow = (elbowBase - max(0f, foreLag) * (24f + 16f * sprintBlend) * walkBlend - normalAirW * 26f +
                armLag * 0.4f + itemElbowL - hitProtect * 52f - landingRollWeight * 42f).coerceIn(-138f, -2f) *
                (1f - highFallBlend) + highFallBlend * (-46f - flailB * 34f)

        val shrug = profile.shoulderHunchDeg - breathWave * 1.4f + braceW * 8f + pushW * sin(pushPhase * 2.2f) * 7.5f
        val rElev = max(0f, (-rPitch - 35f) * 0.20f).coerceIn(0f, 18f) + bracingSolver.clavicleShrugSpring.sample(pt).coerceIn(0f, 16f)
        val lElev = max(0f, (-lPitch - 35f) * 0.20f).coerceIn(0f, 18f) + bracingSolver.clavicleShrugSpring.sample(pt).coerceIn(0f, 16f)
        val droop = loadNormalized * 10f - (if (isManiac) 4f else 0f) + (if (mainGrip == HeldGripType.HEAVY_TOOL) 4f else 0f)

        poseBuffer.setLocalEulerDeg(KinJoint.RIGHT_CLAVICLE, shrug, 0f, droop - rElev)
        poseBuffer.setLocalEulerDeg(KinJoint.LEFT_CLAVICLE, shrug, 0f, -droop + lElev)
        poseBuffer.setLocalEulerDeg(KinJoint.RIGHT_UPPER_ARM, rPitch, rYaw, rRoll)
        poseBuffer.setLocalHingeXRad(KinJoint.RIGHT_FOREARM, rElbow * KIN_DEG_TO_RAD)
        poseBuffer.setLocalEulerDeg(KinJoint.LEFT_UPPER_ARM, lPitch, lYaw, lRoll)
        poseBuffer.setLocalHingeXRad(KinJoint.LEFT_FOREARM, lElbow * KIN_DEG_TO_RAD)

        if (lodTier <= 1 && braceW > 0.01f && highFallBlend < 0.35f) {
            poseBuffer.computeWorldTransforms()
            val ik = poseBuffer.ikSolver
            val abd = bracingSolver.sampleAbductionWeight(pt) * 0.32f
            val collapseW = bracingSolver.sampleCollapseWeight(pt)
            val vaultElbow = if (vaultW > 0.05f && vaultPhase in 0.32f..0.78f) {
                -sin(((vaultPhase - 0.32f) / 0.46f) * PI.toFloat()) * 36f * KIN_DEG_TO_RAD * vaultW
            } else 0f
            val extraFlex = -collapseW * 42f * KIN_DEG_TO_RAD + vaultElbow
            val rawR = bracingSolver.sampleRightPalm(pt)
            val rawL = bracingSolver.sampleLeftPalm(pt)

            val rP = KinJoint.RIGHT_UPPER_ARM.ordinal * 3
            val rsx = poseBuffer.worldPosPx[rP]; val rsy = poseBuffer.worldPosPx[rP + 1]; val rsz = poseBuffer.worldPosPx[rP + 2]
            ik.solve(rsx, rsy, rsz, rawR.x.coerceIn(-5.6f, -3.8f), rawR.y.coerceIn(1.8f, 4.8f), min(rawR.z, rsz - 8.6f),
                rsx - (2.2f + abd * 2.6f), rsy + 8.0f, rsz + 10f, 4.0f, 5.5f, isLeg = false)
            val rAlpha = (braceW * (1f - collapseW * 0.35f)).coerceIn(0f, 1f)
            poseBuffer.setLocalFromWorldQuat(KinJoint.RIGHT_UPPER_ARM, ik.upperWorldQuat, 0, rAlpha)
            poseBuffer.setLocalHingeXRad(KinJoint.RIGHT_FOREARM, MotionCurves.lerp(rElbow * KIN_DEG_TO_RAD, (ik.lowerHingeXRad + extraFlex).coerceIn(-2.25f, -0.05f), rAlpha))

            val lP = KinJoint.LEFT_UPPER_ARM.ordinal * 3
            val lsx = poseBuffer.worldPosPx[lP]; val lsy = poseBuffer.worldPosPx[lP + 1]; val lsz = poseBuffer.worldPosPx[lP + 2]
            val lAlpha = (rAlpha * (1f - lazyW * 0.82f)).coerceIn(0f, 1f)
            ik.solve(lsx, lsy, lsz, rawL.x.coerceIn(3.8f, 5.6f), rawL.y.coerceIn(1.8f, 4.8f), min(rawL.z, lsz - 8.6f),
                lsx + (2.2f + abd * 2.6f), lsy + 8.0f, lsz + 10f, 4.0f, 5.5f, isLeg = false)
            poseBuffer.setLocalFromWorldQuat(KinJoint.LEFT_UPPER_ARM, ik.upperWorldQuat, 0, lAlpha)
            poseBuffer.setLocalHingeXRad(KinJoint.LEFT_FOREARM, MotionCurves.lerp(lElbow * KIN_DEG_TO_RAD, (ik.lowerHingeXRad + extraFlex).coerceIn(-2.25f, -0.05f), lAlpha))
        }

        val rightSkimW = if (lodTier == 0 && braceW < 0.25f && mainGrip == HeldGripType.NONE && highFallBlend < 0.2f) {
            MotionCurves.smootherstep(0.38f, 0.22f, hullSensors.rightWallDistBlocks)
        } else 0f
        val leftSkimW = if (lodTier == 0 && braceW < 0.25f && offGrip != HeldGripType.SHIELD && highFallBlend < 0.2f) {
            MotionCurves.smootherstep(0.38f, 0.22f, hullSensors.leftWallDistBlocks)
        } else 0f

        if (rightSkimW > 0.02f) {
            poseBuffer.computeWorldTransforms()
            val ik = poseBuffer.ikSolver
            val rP = KinJoint.RIGHT_UPPER_ARM.ordinal * 3
            val sx = poseBuffer.worldPosPx[rP]; val sy = poseBuffer.worldPosPx[rP + 1]; val sz = poseBuffer.worldPosPx[rP + 2]
            val wallX = -(hullSensors.rightWallDistBlocks * 16f - 1.2f).coerceIn(4.2f, 6.8f)
            ik.solve(sx, sy, sz, wallX, sy + 6.2f, sz - 2.6f, sx - 2.5f, sy + 7.5f, sz + 8.0f, 4.0f, 5.5f, isLeg = false)
            poseBuffer.setLocalFromWorldQuat(KinJoint.RIGHT_UPPER_ARM, ik.upperWorldQuat, 0, rightSkimW * 0.78f)
            poseBuffer.setLocalHingeXRad(KinJoint.RIGHT_FOREARM, MotionCurves.lerp(rElbow * KIN_DEG_TO_RAD, ik.lowerHingeXRad, rightSkimW * 0.78f))
        }
        if (leftSkimW > 0.02f) {
            poseBuffer.computeWorldTransforms()
            val ik = poseBuffer.ikSolver
            val lP = KinJoint.LEFT_UPPER_ARM.ordinal * 3
            val sx = poseBuffer.worldPosPx[lP]; val sy = poseBuffer.worldPosPx[lP + 1]; val sz = poseBuffer.worldPosPx[lP + 2]
            val wallX = (hullSensors.leftWallDistBlocks * 16f - 1.2f).coerceIn(4.2f, 6.8f)
            ik.solve(sx, sy, sz, wallX, sy + 6.2f, sz - 2.6f, sx + 2.5f, sy + 7.5f, sz + 8.0f, 4.0f, 5.5f, isLeg = false)
            poseBuffer.setLocalFromWorldQuat(KinJoint.LEFT_UPPER_ARM, ik.upperWorldQuat, 0, leftSkimW * 0.78f)
            poseBuffer.setLocalHingeXRad(KinJoint.LEFT_FOREARM, MotionCurves.lerp(lElbow * KIN_DEG_TO_RAD, ik.lowerHingeXRad, leftSkimW * 0.78f))
        }
    }

    private fun evalSwingNorm(phaseRad: Float): Float {
        val twoPi = (2.0 * PI).toFloat()
        var p = phaseRad % twoPi
        if (p < 0f) p += twoPi
        val t = p / twoPi
        return if (t < 0.58f) 0f else {
            val u = (t - 0.58f) / 0.42f
            val lift = sin(u * PI.toFloat())
            lift * lift * 0.35f + lift * 0.65f
        }
    }

    private fun evalFwdNorm(phaseRad: Float): Float {
        val twoPi = (2.0 * PI).toFloat()
        var p = phaseRad % twoPi
        if (p < 0f) p += twoPi
        val t = p / twoPi
        return if (t < 0.58f) 1f - 2f * (t / 0.58f) else {
            val u = (t - 0.58f) / 0.42f
            -1f + 2f * (u * u * (3f - 2f * u))
        }
    }

    private fun solveLegsWithFootLocking(
        uuid: UUID, pt: Float, dt: Float, timeSec: Float,
        px: Float, py: Float, pz: Float, bodyYawDeg: Float, vertVel: Float,
        sinP: Float, cosP: Float, liftLPx: Float, liftRPx: Float,
        contra: Float, pivotFactor: Float, lodTier: Int
    ) {
        poseBuffer.computeWorldTransforms()
        val yawRad = bodyYawDeg * KIN_DEG_TO_RAD
        val fwdX = -sin(yawRad); val fwdZ = cos(yawRad)
        val leftX = cos(yawRad); val leftZ = sin(yawRad)

        val swingL = evalSwingNorm(gaitPhase + PI.toFloat())
        val swingR = evalSwingNorm(gaitPhase)
        val fwdNormL = evalFwdNorm(gaitPhase + PI.toFloat())
        val fwdNormR = evalFwdNorm(gaitPhase)

        val stepFactor = (1f - hullSensors.ledgeDropFrontBlocks * 0.45f).coerceIn(0.45f, 1f)
        val stridePx = (3.8f + 2.8f * sprintBlend + (if (isManiac) 0.35f else 0f)) *
                profile.strideScale * stepFactor * walkBlend * (1f - highFallBlend)
        val limpScaleL = 1f - profile.limpAsymmetry * 0.32f

        val liftBoostL = swingL * (2.2f + 2.4f * sprintBlend + min(stepAheadL * 16f, 6f) * 0.7f) * walkBlend
        val liftBoostR = swingR * (2.2f + 2.4f * sprintBlend + min(stepAheadR * 16f, 6f) * 0.7f) * walkBlend

        val lHipOff = KinJoint.LEFT_THIGH.ordinal * 3
        val rHipOff = KinJoint.RIGHT_THIGH.ordinal * 3
        val lhx = poseBuffer.worldPosPx[lHipOff]; val lhy = poseBuffer.worldPosPx[lHipOff + 1]; val lhz = poseBuffer.worldPosPx[lHipOff + 2]
        val rhx = poseBuffer.worldPosPx[rHipOff]; val rhy = poseBuffer.worldPosPx[rHipOff + 1]; val rhz = poseBuffer.worldPosPx[rHipOff + 2]

        val floorBaseY = if (isSneakingRaw) 22.0f else 24.0f
        var procGoalLX = lhx + fwdNormL * stridePx * limpScaleL * moveDirLeft + max(0f, contra) * 0.35f
        var procGoalLY = (floorBaseY - liftLPx.coerceIn(-9f, 8f) - liftBoostL - max(0f, -contra) * 0.45f).coerceIn(lhy + 4.0f, lhy + 11.9f)
        var procGoalLZ = lhz - fwdNormL * stridePx * limpScaleL * moveDirFwd

        var procGoalRX = rhx + fwdNormR * stridePx * moveDirLeft - max(0f, -contra) * 0.35f
        var procGoalRY = (floorBaseY - liftRPx.coerceIn(-9f, 8f) - liftBoostR - max(0f, contra) * 0.45f).coerceIn(rhy + 4.0f, rhy + 11.9f)
        var procGoalRZ = rhz - fwdNormR * stridePx * moveDirFwd

        val normalAirW = airBlend * (1f - highFallBlend)
        val vaultW = bracingSolver.sampleVaultWeight(pt)
        val vaultPhase = bracingSolver.sampleVaultPhase(pt)
        if (normalAirW > 0.01f && vaultW < 0.2f) {
            val jumpUp = (vertVel / 0.28f).coerceIn(0f, 1f) * normalAirW
            val jumpApex = (1f - (abs(vertVel) / 0.22f).coerceIn(0f, 1f)) * normalAirW
            val jumpDown = (-vertVel / 0.35f).coerceIn(0f, 1f) * normalAirW
            val leadLift = 4.2f * jumpUp + 2.4f * jumpApex + 1.2f * jumpDown
            val leadFwd = 4.0f * jumpUp + 2.4f * jumpApex + 2.2f * jumpDown
            val trailLift = 0.3f * jumpUp + 1.6f * jumpApex + 0.8f * jumpDown
            val trailFwd = -3.2f * jumpUp - 1.2f * jumpApex - 0.6f * jumpDown
            if (jumpLeadFootSide > 0f) {
                procGoalLY -= leadLift; procGoalLZ -= leadFwd; procGoalRY -= trailLift; procGoalRZ -= trailFwd
            } else {
                procGoalRY -= leadLift; procGoalRZ -= trailFwd; procGoalLY -= trailLift; procGoalLZ -= trailFwd
            }
        }

        val vaultTuck = vaultW * sin(vaultPhase * PI.toFloat()) * (if (bracingSolver.vaultTargetHeightBlocks > 1.2f) 5.8f else 3.8f)
        procGoalLY -= vaultTuck; procGoalRY -= vaultTuck

        val brakeW = brakeStepSpring.value.coerceIn(0f, 1f)
        if (brakeW > 0.01f) {
            val bAmt = brakeW * 4.4f
            if (brakeStepFootSide > 0f) { procGoalLX += brakeDirLeft * bAmt; procGoalLZ -= brakeDirFwd * bAmt; procGoalLY -= brakeW * 2.0f }
            else { procGoalRX += brakeDirLeft * bAmt; procGoalRZ -= brakeDirFwd * bAmt; procGoalRY -= brakeW * 2.0f }
        }

        if (slideCrouchWeight > 0.01f) {
            if (slideKneeSide < 0f) { procGoalLZ -= slideCrouchWeight * 4.8f; procGoalRZ += slideCrouchWeight * 3.4f; procGoalRY -= slideCrouchWeight * 2.5f }
            else { procGoalRZ -= slideCrouchWeight * 4.8f; procGoalLZ += slideCrouchWeight * 3.4f; procGoalLY -= slideCrouchWeight * 2.5f }
        }

        if (landingRollWeight > 0.01f) {
            procGoalLY -= if (landingRollSide > 0f) landingRollWeight * 4.2f else landingRollWeight * 1.4f
            procGoalRY -= if (landingRollSide < 0f) landingRollWeight * 4.2f else landingRollWeight * 1.4f
        }

        if (lodTier <= 1 && currOnGround && highFallBlend < 0.25f && vaultW < 0.2f && slideCrouchWeight < 0.15f) {
            val desiredLockL = (1f - swingL * 2.2f).coerceIn(0f, 1f) * (walkBlend + pivotFactor * 0.5f).coerceIn(0f, 1f)
            val desiredLockR = (1f - swingR * 2.2f).coerceIn(0f, 1f) * (walkBlend + pivotFactor * 0.5f).coerceIn(0f, 1f)

            val wxL = px + leftX * (procGoalLX * 0.0625f) + fwdX * (-procGoalLZ * 0.0625f)
            val wyL = py + groundOffL
            val wzL = pz + leftZ * (procGoalLX * 0.0625f) + fwdZ * (-procGoalLZ * 0.0625f)

            val wxR = px + leftX * (procGoalRX * 0.0625f) + fwdX * (-procGoalRZ * 0.0625f)
            val wyR = py + groundOffR
            val wzR = pz + leftZ * (procGoalRX * 0.0625f) + fwdZ * (-procGoalRZ * 0.0625f)

            footAnchorL.update(desiredLockL, wxL.toDouble(), wyL.toDouble(), wzL.toDouble(), dt)
            footAnchorR.update(desiredLockR, wxR.toDouble(), wyR.toDouble(), wzR.toDouble(), dt)

            if (footAnchorL.locked && !wasLockedL) {
                MotionEventBus.emitFootPlant(uuid, true, footAnchorL.anchorX, footAnchorL.anchorY, footAnchorL.anchorZ, 0.3f + walkBlend * 0.7f)
            }
            if (footAnchorR.locked && !wasLockedR) {
                MotionEventBus.emitFootPlant(uuid, false, footAnchorR.anchorX, footAnchorR.anchorY, footAnchorR.anchorZ, 0.3f + walkBlend * 0.7f)
            }
            wasLockedL = footAnchorL.locked; wasLockedR = footAnchorR.locked

            val hipWorldLX = px + leftX * (lhx * 0.0625f) + fwdX * (-lhz * 0.0625f)
            val hipWorldLZ = pz + leftZ * (lhx * 0.0625f) + fwdZ * (-lhz * 0.0625f)
            footAnchorL.clampReachXZ(hipWorldLX.toDouble(), hipWorldLZ.toDouble(), 0.70)

            val hipWorldRX = px + leftX * (rhx * 0.0625f) + fwdX * (-rhz * 0.0625f)
            val hipWorldRZ = pz + leftZ * (rhx * 0.0625f) + fwdZ * (-rhz * 0.0625f)
            footAnchorR.clampReachXZ(hipWorldRX.toDouble(), hipWorldRZ.toDouble(), 0.70)

            if (footAnchorL.lockWeight > 0.01f) {
                val dxL = (footAnchorL.anchorX.toFloat() - px)
                val dyL = (footAnchorL.anchorY.toFloat() - py)
                val dzL = (footAnchorL.anchorZ.toFloat() - pz)
                val axPx = (dxL * leftX + dzL * leftZ) * 16f
                val ayPx = (24f - dyL * 16f - sneakBlend * 2.0f).coerceIn(lhy + 4.0f, lhy + 11.9f)
                val azPx = -(dxL * fwdX + dzL * fwdZ) * 16f
                val wL = footAnchorL.lockWeight
                procGoalLX = MotionCurves.lerp(procGoalLX, axPx, wL)
                procGoalLY = MotionCurves.lerp(procGoalLY, ayPx, wL)
                procGoalLZ = MotionCurves.lerp(procGoalLZ, azPx, wL)
            }
            if (footAnchorR.lockWeight > 0.01f) {
                val dxR = (footAnchorR.anchorX.toFloat() - px)
                val dyR = (footAnchorR.anchorY.toFloat() - py)
                val dzR = (footAnchorR.anchorZ.toFloat() - pz)
                val axPx = (dxR * leftX + dzR * leftZ) * 16f
                val ayPx = (24f - dyR * 16f - sneakBlend * 2.0f).coerceIn(rhy + 4.0f, rhy + 11.9f)
                val azPx = -(dxR * fwdX + dzR * fwdZ) * 16f
                val wR = footAnchorR.lockWeight
                procGoalRX = MotionCurves.lerp(procGoalRX, axPx, wR)
                procGoalRY = MotionCurves.lerp(procGoalRY, ayPx, wR)
                procGoalRZ = MotionCurves.lerp(procGoalRZ, azPx, wR)
            }

            if (lodTier == 0) {
                val wxGL = px + leftX * (procGoalLX * 0.0625f) + fwdX * (-procGoalLZ * 0.0625f)
                val wyGL = py + (24f - procGoalLY) * 0.0625f
                val wzGL = pz + leftZ * (procGoalLX * 0.0625f) + fwdZ * (-procGoalLZ * 0.0625f)
                hullSensors.projectFootOut(wxGL, wyGL, wzGL, py, true, tmpWorld)
                procGoalLX = ((tmpWorld[0] - px) * leftX + (tmpWorld[2] - pz) * leftZ) * 16f
                procGoalLY = (24f - (tmpWorld[1] - py) * 16f).coerceIn(lhy + 4.0f, lhy + 11.9f)
                procGoalLZ = -((tmpWorld[0] - px) * fwdX + (tmpWorld[2] - pz) * fwdZ) * 16f

                val wxGR = px + leftX * (procGoalRX * 0.0625f) + fwdX * (-procGoalRZ * 0.0625f)
                val wyGR = py + (24f - procGoalRY) * 0.0625f
                val wzGR = pz + leftZ * (procGoalRX * 0.0625f) + fwdZ * (-procGoalRZ * 0.0625f)
                hullSensors.projectFootOut(wxGR, wyGR, wzGR, py, true, tmpWorld)
                procGoalRX = ((tmpWorld[0] - px) * leftX + (tmpWorld[2] - pz) * leftZ) * 16f
                procGoalRY = (24f - (tmpWorld[1] - py) * 16f).coerceIn(rhy + 4.0f, rhy + 11.9f)
                procGoalRZ = -((tmpWorld[0] - px) * fwdX + (tmpWorld[2] - pz) * fwdZ) * 16f
            }
        } else {
            footAnchorL.update(0f, px.toDouble(), py.toDouble(), pz.toDouble(), dt)
            footAnchorR.update(0f, px.toDouble(), py.toDouble(), pz.toDouble(), dt)
            wasLockedL = false; wasLockedR = false
        }

        val estShinTiltL = (abs(lhz - procGoalLZ) / 12f).coerceIn(0f, 0.7f)
        val estShinTiltR = (abs(rhz - procGoalRZ) / 12f).coerceIn(0f, 0.7f)
        procGoalLY = (procGoalLY - estShinTiltL * 1.45f).coerceIn(lhy + 4.0f, lhy + 11.9f)
        procGoalRY = (procGoalRY - estShinTiltR * 1.45f).coerceIn(rhy + 4.0f, rhy + 11.9f)

        if (lodTier <= 1) {
            val ik = poseBuffer.ikSolver
            val pelQ = poseBuffer.worldQuat

            FlatMath.rotateVec(pelQ, 0, 0.5f, 5.0f, -18.0f, tmpPole, 0)
            ik.solve(lhx, lhy, lhz, procGoalLX, procGoalLY, procGoalLZ, lhx + tmpPole[0], lhy + tmpPole[1], lhz + tmpPole[2], 6.0f, 6.0f, isLeg = true)
            if (lodTier == 0 && currOnGround && vaultW < 0.2f) {
                val wxKL = px + leftX * (ik.midX * 0.0625f) + fwdX * (-ik.midZ * 0.0625f)
                val wyKL = py + (24f - ik.midY) * 0.0625f
                val wzKL = pz + leftZ * (ik.midX * 0.0625f) + fwdZ * (-ik.midZ * 0.0625f)
                if (hullSensors.projectBoxOut(wxKL, wyKL, wzKL, 0.11f, 0.11f, tmpWorld)) {
                    val pushBackZ = (-((tmpWorld[0] - px) * fwdX + (tmpWorld[2] - pz) * fwdZ) * 16f - ik.midZ).coerceAtLeast(0f)
                    val pushUpY = (ik.midY - (24f - (tmpWorld[1] - py) * 16f)).coerceAtLeast(0f)
                    if (pushBackZ > 0.1f || pushUpY > 0.1f) {
                        ik.solve(lhx, lhy, lhz, procGoalLX, (procGoalLY - pushUpY * 0.6f).coerceAtLeast(lhy + 4.0f), procGoalLZ + pushBackZ * 0.8f,
                            lhx + tmpPole[0], lhy + tmpPole[1], lhz + tmpPole[2], 6.0f, 6.0f, isLeg = true)
                    }
                }
            }
            poseBuffer.setLocalFromWorldQuat(KinJoint.LEFT_THIGH, ik.upperWorldQuat, 0, 1f)
            poseBuffer.setLocalHingeXRad(KinJoint.LEFT_SHIN, ik.lowerHingeXRad)

            FlatMath.rotateVec(pelQ, 0, -0.5f, 5.0f, -18.0f, tmpPole, 0)
            ik.solve(rhx, rhy, rhz, procGoalRX, procGoalRY, procGoalRZ, rhx + tmpPole[0], rhy + tmpPole[1], rhz + tmpPole[2], 6.0f, 6.0f, isLeg = true)
            if (lodTier == 0 && currOnGround && vaultW < 0.2f) {
                val wxKR = px + leftX * (ik.midX * 0.0625f) + fwdX * (-ik.midZ * 0.0625f)
                val wyKR = py + (24f - ik.midY) * 0.0625f
                val wzKR = pz + leftZ * (ik.midX * 0.0625f) + fwdZ * (-ik.midZ * 0.0625f)
                if (hullSensors.projectBoxOut(wxKR, wyKR, wzKR, 0.11f, 0.11f, tmpWorld)) {
                    val pushBackZ = (-((tmpWorld[0] - px) * fwdX + (tmpWorld[2] - pz) * fwdZ) * 16f - ik.midZ).coerceAtLeast(0f)
                    val pushUpY = (ik.midY - (24f - (tmpWorld[1] - py) * 16f)).coerceAtLeast(0f)
                    if (pushBackZ > 0.1f || pushUpY > 0.1f) {
                        ik.solve(rhx, rhy, rhz, procGoalRX, (procGoalRY - pushUpY * 0.6f).coerceAtLeast(rhy + 4.0f), procGoalRZ + pushBackZ * 0.8f,
                            rhx + tmpPole[0], rhy + tmpPole[1], rhz + tmpPole[2], 6.0f, 6.0f, isLeg = true)
                    }
                }
            }
            poseBuffer.setLocalFromWorldQuat(KinJoint.RIGHT_THIGH, ik.upperWorldQuat, 0, 1f)
            poseBuffer.setLocalHingeXRad(KinJoint.RIGHT_SHIN, ik.lowerHingeXRad)
        } else {
            val amp = (28f + 22f * sprintBlend) * walkBlend
            poseBuffer.setLocalEulerDeg(KinJoint.LEFT_THIGH, -sinP * amp, 0f, -1.5f)
            poseBuffer.setLocalHingeXRad(KinJoint.LEFT_SHIN, max(0f, cosP) * 42f * KIN_DEG_TO_RAD * walkBlend)
            poseBuffer.setLocalEulerDeg(KinJoint.RIGHT_THIGH, sinP * amp, 0f, 1.5f)
            poseBuffer.setLocalHingeXRad(KinJoint.RIGHT_SHIN, max(0f, -cosP) * 42f * KIN_DEG_TO_RAD * walkBlend)
        }

        if (highFallBlend > 0.01f) {
            val fallLeg = sin(timeSec * 17f) * 34f
            val fallKnee = cos(timeSec * 17f) * 30f
            FlatMath.setQuatFromEulerYXZDeg(scratchQuat, 0, fallLeg - 10f, 0f, 8f)
            FlatMath.slerpQuatInPlace(poseBuffer.localQuat, KinJoint.RIGHT_THIGH.ordinal * 4, scratchQuat, 0, highFallBlend)
            FlatMath.setQuatFromAxisAngleX(scratchQuat, 0, (44f + fallKnee) * KIN_DEG_TO_RAD)
            FlatMath.slerpQuatInPlace(poseBuffer.localQuat, KinJoint.RIGHT_SHIN.ordinal * 4, scratchQuat, 0, highFallBlend)

            FlatMath.setQuatFromEulerYXZDeg(scratchQuat, 0, -fallLeg - 10f, 0f, -8f)
            FlatMath.slerpQuatInPlace(poseBuffer.localQuat, KinJoint.LEFT_THIGH.ordinal * 4, scratchQuat, 0, highFallBlend)
            FlatMath.setQuatFromAxisAngleX(scratchQuat, 0, (44f - fallKnee) * KIN_DEG_TO_RAD)
            FlatMath.slerpQuatInPlace(poseBuffer.localQuat, KinJoint.LEFT_SHIN.ordinal * 4, scratchQuat, 0, highFallBlend)
        }
    }

    private fun applyActiveEmoteToBuffer(anim: PlayerAnimationState, pt: Float) {
        val emoteId = anim.activeEmoteId ?: return
        val emoteW = MotionCurves.lerp(anim.prevEmoteFadeInWeight, anim.emoteFadeInWeight, pt)
        if (emoteW <= 0.001f) return
        val clip = OterAnimations.clips[emoteId]
        val emotePose = AnimationPipeline.evaluatePose(anim, pt) { id -> OterAnimations.clips[id] }
        val allowFullBody = (walkBlend < 0.25f) && (clip?.upperBodyOnly != true)

        for (b in BoneId.entries) {
            val tr = emotePose[b] ?: continue
            if (!allowFullBody && b != BoneId.RIGHT_UPPER_ARM && b != BoneId.RIGHT_FOREARM &&
                b != BoneId.LEFT_UPPER_ARM && b != BoneId.LEFT_FOREARM && b != BoneId.TORSO && b != BoneId.HEAD
            ) continue
            val q = tr.toQuat()
            scratchQuat[0] = q.x; scratchQuat[1] = q.y; scratchQuat[2] = q.z; scratchQuat[3] = q.w
            when (b) {
                BoneId.PELVIS -> FlatMath.slerpQuatInPlace(poseBuffer.localQuat, KinJoint.PELVIS.ordinal * 4, scratchQuat, 0, emoteW)
                BoneId.TORSO -> {
                    FlatMath.slerpQuatInPlace(poseBuffer.localQuat, KinJoint.LUMBAR_SPINE.ordinal * 4, scratchQuat, 0, emoteW * 0.48f)
                    FlatMath.slerpQuatInPlace(poseBuffer.localQuat, KinJoint.CHEST.ordinal * 4, scratchQuat, 0, emoteW * 0.55f)
                }
                BoneId.HEAD -> FlatMath.slerpQuatInPlace(poseBuffer.localQuat, KinJoint.HEAD.ordinal * 4, scratchQuat, 0, emoteW)
                BoneId.RIGHT_UPPER_ARM -> FlatMath.slerpQuatInPlace(poseBuffer.localQuat, KinJoint.RIGHT_UPPER_ARM.ordinal * 4, scratchQuat, 0, emoteW)
                BoneId.RIGHT_FOREARM -> FlatMath.slerpQuatInPlace(poseBuffer.localQuat, KinJoint.RIGHT_FOREARM.ordinal * 4, scratchQuat, 0, emoteW)
                BoneId.LEFT_UPPER_ARM -> FlatMath.slerpQuatInPlace(poseBuffer.localQuat, KinJoint.LEFT_UPPER_ARM.ordinal * 4, scratchQuat, 0, emoteW)
                BoneId.LEFT_FOREARM -> FlatMath.slerpQuatInPlace(poseBuffer.localQuat, KinJoint.LEFT_FOREARM.ordinal * 4, scratchQuat, 0, emoteW)
                BoneId.RIGHT_THIGH -> FlatMath.slerpQuatInPlace(poseBuffer.localQuat, KinJoint.RIGHT_THIGH.ordinal * 4, scratchQuat, 0, emoteW)
                BoneId.RIGHT_SHIN -> FlatMath.slerpQuatInPlace(poseBuffer.localQuat, KinJoint.RIGHT_SHIN.ordinal * 4, scratchQuat, 0, emoteW)
                BoneId.LEFT_THIGH -> FlatMath.slerpQuatInPlace(poseBuffer.localQuat, KinJoint.LEFT_THIGH.ordinal * 4, scratchQuat, 0, emoteW)
                BoneId.LEFT_SHIN -> FlatMath.slerpQuatInPlace(poseBuffer.localQuat, KinJoint.LEFT_SHIN.ordinal * 4, scratchQuat, 0, emoteW)
                else -> {}
            }
        }
    }
}