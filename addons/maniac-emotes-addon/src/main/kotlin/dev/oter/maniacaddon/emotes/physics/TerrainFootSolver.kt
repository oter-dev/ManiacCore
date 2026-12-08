package dev.oter.maniacaddon.emotes.physics

import dev.oter.maniaccore.common.utils.math.DEG_TO_RAD
import dev.oter.maniaccore.common.utils.math.IkSolver
import dev.oter.maniaccore.common.utils.math.Vec3f
import net.minecraft.core.BlockPos
import net.minecraft.world.entity.player.Player
import net.minecraft.world.level.Level
import net.minecraft.world.phys.Vec3
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.sin

object TerrainFootSolver {

    private val mutablePos = BlockPos.MutableBlockPos()

    fun probeFootTerrain(player: Player, isLeftFoot: Boolean, strideForwardBlocks: Float, outResult: FloatArray) {
        if (!player.onGround()) {
            outResult[0] = 0f; outResult[1] = 0f; outResult[2] = 0f
            return
        }
        val level = player.level()
        val yawRad = player.yBodyRot * DEG_TO_RAD
        val fwdX = -sin(yawRad).toDouble(); val fwdZ = cos(yawRad).toDouble()
        val leftX = cos(yawRad).toDouble(); val leftZ = sin(yawRad).toDouble()
        val sideSign = if (isLeftFoot) 1.0 else -1.0
        val baseX = player.x + leftX * 0.11875 * sideSign
        val baseZ = player.z + leftZ * 0.11875 * sideSign

        val heelY = raycastColumn(level, player.y, baseX + fwdX * (strideForwardBlocks - 0.085), baseZ + fwdZ * (strideForwardBlocks - 0.085))
        val toeY = raycastColumn(level, player.y, baseX + fwdX * (strideForwardBlocks + 0.115), baseZ + fwdZ * (strideForwardBlocks + 0.115))
        val lookAheadY = raycastColumn(level, player.y, baseX + fwdX * (strideForwardBlocks + 0.29), baseZ + fwdZ * (strideForwardBlocks + 0.29))

        val supportOffset = when {
            heelY.isFinite() && toeY.isFinite() -> max(heelY, toeY)
            heelY.isFinite() -> heelY
            toeY.isFinite() -> toeY
            else -> 0f
        }.coerceIn(-0.46f, 0.56f)

        outResult[0] = supportOffset
        outResult[1] = if (lookAheadY.isFinite()) (lookAheadY - supportOffset).coerceIn(0f, 0.58f) else 0f
        outResult[2] = if (heelY.isFinite() && toeY.isFinite()) {
            (atan2((toeY - heelY).toDouble(), 0.20) * 180.0 / PI).toFloat().coerceIn(-35f, 35f)
        } else 0f
    }

    private fun raycastColumn(level: Level, playerY: Double, probeX: Double, probeZ: Double): Float {
        val bx = floor(probeX).toInt(); val bz = floor(probeZ).toInt()
        val startBy = floor(playerY + 0.68).toInt()
        val rayTop = Vec3(probeX, playerY + 0.75, probeZ)
        val rayBot = Vec3(probeX, playerY - 0.82, probeZ)
        var bestY = Double.NEGATIVE_INFINITY
        for (by in startBy downTo (startBy - 2)) {
            mutablePos.set(bx, by, bz)
            val state = level.getBlockState(mutablePos)
            if (state.isAir) continue
            val shape = state.getCollisionShape(level, mutablePos)
            if (shape.isEmpty) continue
            val hit = shape.clip(rayTop, rayBot, mutablePos)
            if (hit != null && hit.location.y > bestY) { bestY = hit.location.y; break }
        }
        return if (bestY == Double.NEGATIVE_INFINITY) Float.NaN else (bestY - playerY).toFloat()
    }

    fun solveLegFromGoal3D(
        hipPosPx: Vec3f,
        footGoalPx: Vec3f,
        sideSign: Float,
        restReachPx: Float = 11.98f
    ): Pair<IkSolver.TwoBoneOrientations, Vec3f> {
        val kneeRest = hipPosPx + Vec3f(0f, 6f, -0.04f)
        val footRest = hipPosPx + Vec3f(0f, 12f, 0f)
        val pole = hipPosPx + Vec3f(sideSign * 0.6f, 5.0f, -18.0f)

        val solved = IkSolver.solve(
            joints = listOf(hipPosPx, kneeRest, footRest),
            goal = footGoalPx,
            bendToward = pole,
            bendAxis = Vec3f.X_AXIS,
            maxStretch = 1f,
            restReach = restReachPx
        )
        val orient = IkSolver.bakeTwoBoneOrientations(
            root = solved.joints[0],
            mid = solved.joints[1],
            end = solved.joints[2],
            pole = pole,
            isLeg = true
        )
        return orient to solved.joints[1]
    }

    fun solveArmFromGoal3D(
        shoulderPosPx: Vec3f,
        palmGoalPx: Vec3f,
        sideSign: Float,
        abductionWeight: Float = 0.25f
    ): IkSolver.TwoBoneOrientations {
        val elbowRest = shoulderPosPx + Vec3f(sideSign * 0.05f, 4f, 0.06f)
        val palmRest = shoulderPosPx + Vec3f(0f, 9.5f, 0f)
        val pole = shoulderPosPx + Vec3f(
            sideSign * (2.2f + abductionWeight * 2.6f),
            8.5f - abductionWeight * 1.5f,
            10.0f
        )

        val solved = IkSolver.solve(
            joints = listOf(shoulderPosPx, elbowRest, palmRest),
            goal = palmGoalPx,
            bendToward = pole,
            bendAxis = Vec3f.X_AXIS,
            maxStretch = 1f,
            restReach = 9.48f
        )
        return IkSolver.bakeTwoBoneOrientations(
            root = solved.joints[0],
            mid = solved.joints[1],
            end = solved.joints[2],
            pole = pole,
            isLeg = false
        )
    }

    fun solveLegIK(downPx: Float, forwardPx: Float, outRad: FloatArray) {
        val (orient, _) = solveLegFromGoal3D(Vec3f.ZERO, Vec3f(0f, downPx, -forwardPx), 1f)
        val e = orient.upperWorldQuat.toEulerZYXRad()
        outRad[0] = e.x
        outRad[1] = orient.lowerHingeXRad
    }
}