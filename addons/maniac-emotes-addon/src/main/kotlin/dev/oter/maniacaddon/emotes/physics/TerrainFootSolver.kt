package dev.oter.maniacaddon.emotes.physics

import dev.oter.maniacaddon.emotes.math.DEG_TO_RAD
import net.minecraft.core.BlockPos
import net.minecraft.world.entity.player.Player
import net.minecraft.world.level.Level
import net.minecraft.world.phys.Vec3
import kotlin.math.acos
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.sin
import kotlin.math.sqrt

object TerrainFootSolver {

    private val mutablePos = BlockPos.MutableBlockPos()

    /**
     * Замеряет реальную высоту опоры под конкретной стопой игрока в блоках относительно player.y.
     * Работает со ступеньками, полублоками, слоями снега и склонами без единой аллокации BlockPos.
     */
    fun sampleFootGroundOffsetBlocks(
        player: Player,
        isLeftFoot: Boolean,
        strideForwardBlocks: Float
    ): Float {
        if (!player.onGround()) return 0f
        val level: Level = player.level()
        val yawRad = player.yBodyRot * DEG_TO_RAD
        val fwdX = -sin(yawRad).toDouble()
        val fwdZ = cos(yawRad).toDouble()
        val leftX = cos(yawRad).toDouble()
        val leftZ = sin(yawRad).toDouble()

        val sideSign = if (isLeftFoot) 1.0 else -1.0
        val hipHalfWidth = 0.11875 // 1.9 px в блоках
        val probeX = player.x + leftX * hipHalfWidth * sideSign + fwdX * strideForwardBlocks
        val probeZ = player.z + leftZ * hipHalfWidth * sideSign + fwdZ * strideForwardBlocks

        val bx = floor(probeX).toInt()
        val bz = floor(probeZ).toInt()
        val startBy = floor(player.y + 0.55).toInt()

        val rayTop = Vec3(probeX, player.y + 0.65, probeZ)
        val rayBot = Vec3(probeX, player.y - 0.75, probeZ)

        var bestY = Double.NEGATIVE_INFINITY
        for (by in startBy downTo (startBy - 2)) {
            mutablePos.set(bx, by, bz)
            val state = level.getBlockState(mutablePos)
            if (state.isAir) continue
            val shape = state.getCollisionShape(level, mutablePos)
            if (shape.isEmpty) continue

            val hit = shape.clip(rayTop, rayBot, mutablePos)
            if (hit != null && hit.location.y > bestY) {
                bestY = hit.location.y
                break
            }
        }

        if (bestY == Double.NEGATIVE_INFINITY) return 0f
        return (bestY - player.y).toFloat().coerceIn(-0.38f, 0.44f)
    }

    /**
     * Аналитический 2-костный ИК-решатель (равнобедренная нога: бедро 6px + голень 6px).
     * Выход: packed Long или outArray[0] = thighXRotRad, outArray[1] = shinXRotRad.
     */
    fun solveLegIK(downPx: Float, forwardPx: Float, outRad: FloatArray) {
        val dSq = downPx * downPx + forwardPx * forwardPx
        val d = sqrt(dSq).coerceIn(1.5f, 11.98f)
        val cosHalf = (d / 12.0f).coerceIn(-1f, 1f)
        val psi = acos(cosHalf)
        val phi = atan2(forwardPx, downPx)

        // В координатах ModelPart: -X на бедре ведёт ногу вперёд, +X на колене сгибает голень назад.
        outRad[0] = -(phi + psi)
        outRad[1] = 2.0f * psi
    }
}