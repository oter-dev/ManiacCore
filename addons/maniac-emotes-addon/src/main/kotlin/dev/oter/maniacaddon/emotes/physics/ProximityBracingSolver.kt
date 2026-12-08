package dev.oter.maniacaddon.emotes.physics

import dev.oter.maniaccore.common.utils.math.DEG_TO_RAD
import dev.oter.maniaccore.common.utils.math.Vec3f
import net.minecraft.world.entity.player.Player
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin

class ProximityBracingSolver {

    private val obstacleInfo = FloatArray(5)

    var prevBraceWeight = 0f; private set
    var braceWeight = 0f; private set

    var prevAbductionWeight = 0f; private set
    var abductionWeight = 0f; private set

    var prevActivePushWeight = 0f; private set
    var activePushWeight = 0f; private set
    var prevPushPhase = 0f; private set
    var pushPhase = 0f; private set
    var prevLazyLeanWeight = 0f; private set
    var lazyLeanWeight = 0f; private set
    private var wallIdleTicks = 0

    var prevVaultWeight = 0f; private set
    var vaultWeight = 0f; private set
    var prevVaultPhase = 0f; private set
    var vaultPhase = 0f; private set
    var vaultTargetHeightBlocks = 1.0f; private set
    private var vaultTicks = 0
    private var vaultDurationTicks = 14

    // +X = левая рука (+4.2), -X = правая рука (-4.2)!
    var prevLeftPalmPx = Vec3f(4.2f, 3.6f, -6.2f); private set
    var leftPalmPx = Vec3f(4.2f, 3.6f, -6.2f); private set
    var prevRightPalmPx = Vec3f(-4.2f, 3.6f, -6.2f); private set
    var rightPalmPx = Vec3f(-4.2f, 3.6f, -6.2f); private set

    val stage1WristSpring = SymplecticInertiaChannel(mass = 0.65f, stiffness = 340f, damping = 19f)
    val stage2ElbowSpring = SymplecticInertiaChannel(mass = 1.20f, stiffness = 220f, damping = 17f)
    val stage3SpineSpring = SymplecticInertiaChannel(mass = 1.85f, stiffness = 165f, damping = 15f)
    val clavicleShrugSpring = SymplecticInertiaChannel(mass = 1.10f, stiffness = 190f, damping = 16f)
    val headDuckSpring = SymplecticInertiaChannel(mass = 1.25f, stiffness = 200f, damping = 16f)
    val armCollapseSpring = SymplecticInertiaChannel(mass = 1.30f, stiffness = 140f, damping = 12f)

    var prevCollapseWeight = 0f; private set
    var collapseWeight = 0f; private set
    var stumbleTicks = 0; private set

    private var prevApproachingSpeed = 0f

    fun stepTick(
        player: Player,
        vxWorld: Float,
        vyWorld: Float,
        vzWorld: Float,
        pressingForward: Boolean,
        pressingAnyMove: Boolean,
        stamina: Float,
        isExhausted: Boolean,
        staminaCtrl: PlayerStaminaController,
        barrier: VoxelCollisionBarrier
    ) {
        val dt = 0.05f
        prevBraceWeight = braceWeight
        prevAbductionWeight = abductionWeight
        prevActivePushWeight = activePushWeight
        prevPushPhase = pushPhase
        prevLazyLeanWeight = lazyLeanWeight
        prevVaultWeight = vaultWeight
        prevVaultPhase = vaultPhase
        prevLeftPalmPx = leftPalmPx
        prevRightPalmPx = rightPalmPx
        prevCollapseWeight = collapseWeight

        val yawRad = player.yBodyRot * DEG_TO_RAD
        val fwdX = -sin(yawRad).toDouble()
        val fwdZ = cos(yawRad).toDouble()
        val leftX = cos(yawRad).toDouble()
        val leftZ = sin(yawRad).toDouble()

        val fwdSpeed = (vxWorld * fwdX + vzWorld * fwdZ).toFloat()

        barrier.probeForwardObstacle(player.x, player.y, player.z, player.yBodyRot, obstacleInfo)
        val obsType = obstacleInfo[0]
        val obsDist = obstacleInfo[1]
        val obsTopRel = obstacleInfo[2]
        val hitWorldX = obstacleInfo[3].toDouble()
        val hitWorldZ = obstacleInfo[4].toDouble()

        val isJumpingAtVaultable = obsType == VoxelCollisionBarrier.OBS_VAULTABLE &&
                obsDist <= 0.86f &&
                ((!player.onGround() && vyWorld > -0.18f && obsTopRel > 0.20f) ||
                        (pressingForward && player.horizontalCollision && vyWorld > 0.02f))

        if (vaultTicks == 0 && isJumpingAtVaultable) {
            vaultTicks = 1
            vaultDurationTicks = if (obsTopRel > 1.25f) 15 else 12
            vaultTargetHeightBlocks = obsTopRel.coerceIn(0.75f, 1.58f)
        }

        if (vaultTicks > 0) {
            vaultTicks++
            vaultPhase = (vaultTicks.toFloat() / vaultDurationTicks.toFloat()).coerceIn(0f, 1f)
            if (vaultTicks >= vaultDurationTicks || (player.onGround() && vaultPhase > 0.72f)) {
                vaultTicks = 0
                vaultPhase = 0f
            }
        }
        val targetVaultW = if (vaultTicks > 0) 1f else 0f
        vaultWeight += (targetVaultW - vaultWeight) * (1f - exp(-(if (targetVaultW > vaultWeight) 28f else 14f) * dt))

        val hasObstacle = obsType != VoxelCollisionBarrier.OBS_NONE && obsDist <= 0.88f
        val isWallOrHoldingFence = obsType == VoxelCollisionBarrier.OBS_WALL || (obsType == VoxelCollisionBarrier.OBS_VAULTABLE && vaultTicks == 0)
        val approaching = fwdSpeed > 0.035f || player.horizontalCollision || (obsDist < 0.48f && prevApproachingSpeed > 0.045f)
        val closeFacingWall = hasObstacle && obsDist < 0.56f && !player.isShiftKeyDown

        val targetBrace = when {
            vaultTicks > 0 -> 1f
            hasObstacle && isWallOrHoldingFence && (approaching || pressingForward) -> ((0.90f - obsDist) / 0.42f).coerceIn(0.45f, 1f)
            closeFacingWall -> 0.72f
            else -> 0f
        }
        val targetAbd = if (targetBrace > 0.3f) ((0.92f - obsDist) / 0.36f).coerceIn(0.40f, 1f) else 0f

        braceWeight += (targetBrace - braceWeight) * (1f - exp(-(if (targetBrace > braceWeight) 25f else 10f) * dt))
        abductionWeight += (targetAbd - abductionWeight) * (1f - exp(-26f * dt))

        val activePushNow = hasObstacle && obsDist < 0.62f && pressingForward && vaultTicks == 0 && !player.isShiftKeyDown
        if (activePushNow) {
            wallIdleTicks = 0
            pushPhase += 0.32f
        } else if (closeFacingWall && !pressingAnyMove && vaultTicks == 0) {
            wallIdleTicks++
        } else {
            wallIdleTicks = 0
        }

        val targetPushW = if (activePushNow) 1f else 0f
        val targetLazyW = if (!activePushNow && closeFacingWall && wallIdleTicks >= 8) 1f else 0f
        activePushWeight += (targetPushW - activePushWeight) * (1f - exp(-12f * dt))
        lazyLeanWeight += (targetLazyW - lazyLeanWeight) * (1f - exp(-6.5f * dt))

        if (hasObstacle) {
            val topOrChestY = if (vaultTicks > 0) {
                player.y + vaultTargetHeightBlocks
            } else if (obsType == VoxelCollisionBarrier.OBS_VAULTABLE) {
                player.y + obsTopRel.coerceIn(0.88f, 1.48f)
            } else {
                player.y + 1.26
            }

            val basePalm = worldToPlanePx(player, hitWorldX, topOrChestY, hitWorldZ, fwdX, fwdZ, leftX, leftZ)
            // Ладони держатся на ширине плеч (4.2 px), а не заваливаются к центру груди!
            val lSide = (basePalm.x + 4.2f).coerceIn(3.6f, 5.6f)
            val rSide = (basePalm.x - 4.2f).coerceIn(-5.6f, -3.6f)
            val lazyDropR = lazyLeanWeight * 0.9f
            val vaultPalmPushY = if (vaultTicks > 0) sin(vaultPhase * Math.PI.toFloat()) * 2.2f else 0f

            val lTarget = Vec3f(lSide, (basePalm.y + vaultPalmPushY).coerceIn(1.8f, 6.2f), basePalm.z)
            val rTarget = Vec3f(rSide, (basePalm.y + lazyDropR + vaultPalmPushY).coerceIn(1.8f, 6.2f), basePalm.z)

            leftPalmPx = leftPalmPx.lerp(lTarget, 0.72f)
            rightPalmPx = rightPalmPx.lerp(rTarget, 0.72f)
        }

        val impactDrop = (prevApproachingSpeed - fwdSpeed).coerceAtLeast(0f)
        val hardWallImpact = hasObstacle && vaultTicks == 0 && obsDist < 0.56f &&
                (impactDrop > 0.065f || (player.horizontalCollision && prevApproachingSpeed > 0.10f))

        if (hardWallImpact) {
            val totalEnergy = (maxOf(impactDrop, prevApproachingSpeed) * 155f).coerceIn(14f, 92f)
            if (isExhausted || stamina < 0.20f) {
                stumbleTicks = 16
                armCollapseSpring.impulse(totalEnergy * 1.45f)
                stage3SpineSpring.impulse(-totalEnergy * 1.1f)
                headDuckSpring.impulse(totalEnergy * 1.1f)
                staminaCtrl.consumeCollisionStumble()
            } else {
                stage1WristSpring.impulse(totalEnergy * 0.22f)
                stage2ElbowSpring.impulse(totalEnergy * 0.85f)
                clavicleShrugSpring.impulse(totalEnergy * 0.78f)
                stage3SpineSpring.impulse(totalEnergy * 0.95f)
                headDuckSpring.impulse(-totalEnergy * 0.88f)
            }
        }

        if (stumbleTicks > 0) stumbleTicks--
        val targetCollapse = if (stumbleTicks > 0) (stumbleTicks / 16f).coerceIn(0f, 1f) else 0f
        collapseWeight += (targetCollapse - collapseWeight) * (1f - exp(-16f * dt))

        stage1WristSpring.applyForce(0f, dt)
        stage2ElbowSpring.applyForce(0f, dt)
        stage3SpineSpring.applyForce(0f, dt)
        clavicleShrugSpring.applyForce(0f, dt)
        headDuckSpring.applyForce(0f, dt)
        armCollapseSpring.applyForce(0f, dt)

        prevApproachingSpeed = fwdSpeed.coerceAtLeast(0f)
    }

    private fun worldToPlanePx(
        player: Player,
        hx: Double, hy: Double, hz: Double,
        fwdX: Double, fwdZ: Double, leftX: Double, leftZ: Double
    ): Vec3f {
        val dx = hx - player.x
        val dz = hz - player.z
        val sidePx = ((dx * leftX + dz * leftZ) * 16.0).toFloat()
        val fwdPx = ((dx * fwdX + dz * fwdZ) * 16.0).toFloat().coerceIn(5.0f, 10.6f)
        val rawY = (24.0 - (hy - player.y) * 16.0).toFloat().coerceIn(1.8f, 6.2f)
        return Vec3f(sidePx, rawY, -fwdPx)
    }

    fun sampleBraceWeight(pt: Float) = prevBraceWeight + (braceWeight - prevBraceWeight) * pt
    fun sampleAbductionWeight(pt: Float) = prevAbductionWeight + (abductionWeight - prevAbductionWeight) * pt
    fun sampleActivePushWeight(pt: Float) = prevActivePushWeight + (activePushWeight - prevActivePushWeight) * pt
    fun samplePushPhase(pt: Float) = prevPushPhase + (pushPhase - prevPushPhase) * pt
    fun sampleLazyLeanWeight(pt: Float) = prevLazyLeanWeight + (lazyLeanWeight - prevLazyLeanWeight) * pt
    fun sampleVaultWeight(pt: Float) = prevVaultWeight + (vaultWeight - prevVaultWeight) * pt
    fun sampleVaultPhase(pt: Float) = prevVaultPhase + (vaultPhase - prevVaultPhase) * pt
    fun sampleCollapseWeight(pt: Float) = prevCollapseWeight + (collapseWeight - prevCollapseWeight) * pt
    fun sampleLeftPalm(pt: Float) = prevLeftPalmPx.lerp(leftPalmPx, pt)
    fun sampleRightPalm(pt: Float) = prevRightPalmPx.lerp(rightPalmPx, pt)
}