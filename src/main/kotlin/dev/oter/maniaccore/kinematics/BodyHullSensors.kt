package dev.oter.maniaccore.kinematics

import net.minecraft.core.BlockPos
import net.minecraft.world.entity.player.Player
import net.minecraft.world.phys.shapes.Shapes
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.min
import kotlin.math.sin

/**
 * Пространственное сенсорное поле вокруг тела игрока (потолок, стены сбоку, препятствие спереди, обрывы).
 * Обновляется только в тике с кешированием по позиции — 0 запросов к миру в рендер-кадре.
 */
class BodyHullSensors {

    companion object {
        private const val MAX_BOXES = 96
        const val OBS_NONE = 0
        const val OBS_VAULTABLE = 1
        const val OBS_WALL = 2
    }

    private val boxes = FloatArray(MAX_BOXES * 6)
    private var boxCount = 0
    private val mutablePos = BlockPos.MutableBlockPos()
    private var curBx = 0; private var curBy = 0; private var curBz = 0

    private var lastRebuildX = Double.NaN
    private var lastRebuildY = Double.NaN
    private var lastRebuildZ = Double.NaN
    private var ticksSinceRebuild = 99

    // --- Результаты сенсорного поля (читаются каскадами реакций) ---
    var ceilingClearanceBlocks: Float = 1.0f; private set   // < 0.40 -> приседает таз и сгибается шея/спина
    var leftWallDistBlocks: Float = 1.0f; private set       // < 0.32 -> стена слева
    var rightWallDistBlocks: Float = 1.0f; private set      // < 0.32 -> стена справа
    var ledgeDropFrontBlocks: Float = 0.0f; private set     // > 0.60 -> обрыв прямо перед игроком

    var frontObsType: Int = OBS_NONE; private set
    var frontObsDistBlocks: Float = 99f; private set
    var frontObsTopRelBlocks: Float = 0f; private set
    var frontHitWorldX: Float = 0f; private set
    var frontHitWorldZ: Float = 0f; private set

    private val collector = Shapes.DoubleLineConsumer { minX, minY, minZ, maxX, maxY, maxZ ->
        if (boxCount < MAX_BOXES) {
            val b = boxCount * 6
            boxes[b] = (curBx + minX).toFloat(); boxes[b + 1] = (curBy + minY).toFloat(); boxes[b + 2] = (curBz + minZ).toFloat()
            boxes[b + 3] = (curBx + maxX).toFloat(); boxes[b + 4] = (curBy + maxY).toFloat(); boxes[b + 5] = (curBz + maxZ).toFloat()
            boxCount++
        }
    }

    fun updateTick(player: Player, bodyYawDeg: Float, moveFwd: Float, moveLeft: Float) {
        val dx = player.x - lastRebuildX
        val dy = player.y - lastRebuildY
        val dz = player.z - lastRebuildZ
        val moved = lastRebuildX.isNaN() || (dx * dx + dy * dy + dz * dz) > 0.0020 || ++ticksSinceRebuild >= 4

        if (moved) {
            ticksSinceRebuild = 0
            lastRebuildX = player.x; lastRebuildY = player.y; lastRebuildZ = player.z
            rebuildBoxes(player)
        }
        evaluateHullProbes(player, bodyYawDeg, moveFwd, moveLeft)
    }

    private fun rebuildBoxes(player: Player) {
        boxCount = 0
        val level = player.level()
        val fullCube = Shapes.block()
        val minBx = floor(player.x - 1.2).toInt(); val maxBx = floor(player.x + 1.2).toInt()
        val minBy = floor(player.y - 0.85).toInt(); val maxBy = floor(player.y + 2.55).toInt()
        val minBz = floor(player.z - 1.2).toInt(); val maxBz = floor(player.z + 1.2).toInt()

        for (by in minBy..maxBy) {
            for (bx in minBx..maxBx) {
                for (bz in minBz..maxBz) {
                    if (boxCount >= MAX_BOXES) return
                    mutablePos.set(bx, by, bz)
                    val state = level.getBlockState(mutablePos)
                    if (state.isAir) continue
                    val shape = state.getCollisionShape(level, mutablePos)
                    if (shape.isEmpty) continue
                    if (shape === fullCube) {
                        val b = boxCount * 6
                        boxes[b] = bx.toFloat(); boxes[b + 1] = by.toFloat(); boxes[b + 2] = bz.toFloat()
                        boxes[b + 3] = (bx + 1).toFloat(); boxes[b + 4] = (by + 1).toFloat(); boxes[b + 5] = (bz + 1).toFloat()
                        boxCount++
                    } else {
                        curBx = bx; curBy = by; curBz = bz
                        shape.forAllBoxes(collector)
                    }
                }
            }
        }
    }

    private fun evaluateHullProbes(player: Player, bodyYawDeg: Float, moveFwd: Float, moveLeft: Float) {
        val px = player.x.toFloat(); val py = player.y.toFloat(); val pz = player.z.toFloat()
        val yawRad = bodyYawDeg * KIN_DEG_TO_RAD
        val fwdX = -sin(yawRad); val fwdZ = cos(yawRad)
        val leftX = cos(yawRad); val leftZ = sin(yawRad)

        // 1. Потолок над головой и на полшага впереди
        var minCeiling = 1.0f
        val headProbeX = px + fwdX * (0.18f * moveFwd)
        val headProbeZ = pz + fwdZ * (0.18f * moveFwd)
        for (i in 0 until boxCount) {
            val b = i * 6
            val bMinY = boxes[b + 1]
            if (bMinY < py + 1.25f || bMinY > py + 2.35f) continue
            if (headProbeX + 0.24f <= boxes[b] || headProbeX - 0.24f >= boxes[b + 3]) continue
            if (headProbeZ + 0.24f <= boxes[b + 2] || headProbeZ - 0.24f >= boxes[b + 5]) continue
            val clearance = (bMinY - (py + 1.78f)).coerceAtLeast(0f)
            if (clearance < minCeiling) minCeiling = clearance
        }
        ceilingClearanceBlocks = minCeiling

        // 2. Стены слева и справа на уровне плеч/груди
        leftWallDistBlocks = probeSideDistance(px, py + 1.15f, pz, leftX, leftZ)
        rightWallDistBlocks = probeSideDistance(px, py + 1.15f, pz, -leftX, -leftZ)

        // 3. Обрыв впереди (в направлении движения)
        val dirX = fwdX * moveFwd + leftX * moveLeft
        val dirZ = fwdZ * moveFwd + leftZ * moveLeft
        val groundAhead = sweepVerticalBox(px + dirX * 0.45f, pz + dirZ * 0.45f, py, 0.08f, 0.08f)
        ledgeDropFrontBlocks = if (!groundAhead.isFinite()) 1.0f else (-groundAhead).coerceIn(0f, 1.0f)

        // 4. Препятствие спереди (стена / парапет для упора и перелезания)
        probeForwardObstacle(px, py, pz, fwdX, fwdZ)
    }

    private fun probeSideDistance(px: Float, chestY: Float, pz: Float, dirX: Float, dirZ: Float): Float {
        var nearest = 1.0f
        for (s in 1..4) {
            val dist = 0.24f + s * 0.12f
            val cx = px + dirX * dist; val cz = pz + dirZ * dist
            for (i in 0 until boxCount) {
                val b = i * 6
                if (boxes[b + 4] <= chestY - 0.25f || boxes[b + 1] >= chestY + 0.45f) continue
                if (cx + 0.12f <= boxes[b] || cx - 0.12f >= boxes[b + 3]) continue
                if (cz + 0.12f <= boxes[b + 2] || cz - 0.12f >= boxes[b + 5]) continue
                if (dist < nearest) nearest = dist
            }
        }
        return nearest
    }

    private fun probeForwardObstacle(px: Float, py: Float, pz: Float, fwdX: Float, fwdZ: Float) {
        frontObsType = OBS_NONE
        frontObsDistBlocks = 99f
        frontObsTopRelBlocks = 0f
        if (boxCount == 0) return

        var nearestDist = 99f
        var maxTopRel = 0f
        var hitX = px + fwdX * 0.5f; var hitZ = pz + fwdZ * 0.5f

        for (s in 0..5) {
            val dist = 0.22f + s * 0.14f
            val cx = px + fwdX * dist; val cz = pz + fwdZ * dist
            for (i in 0 until boxCount) {
                val b = i * 6
                if (boxes[b + 4] <= py + 0.68f || boxes[b + 1] >= py + 1.85f) continue
                if (cx + 0.20f <= boxes[b] || cx - 0.20f >= boxes[b + 3]) continue
                if (cz + 0.20f <= boxes[b + 2] || cz - 0.20f >= boxes[b + 5]) continue
                if (dist < nearestDist) {
                    nearestDist = dist
                    hitX = cx.coerceIn(boxes[b], boxes[b + 3])
                    hitZ = cz.coerceIn(boxes[b + 2], boxes[b + 5])
                }
                val relTop = boxes[b + 4] - py
                if (relTop > maxTopRel) maxTopRel = relTop
            }
        }
        if (nearestDist > 10f) return

        frontObsType = if (maxTopRel in 0.72f..1.58f) {
            val checkX = px + fwdX * (nearestDist + 0.14f)
            val checkZ = pz + fwdZ * (nearestDist + 0.14f)
            val airMinY = py + maxTopRel + 0.08f
            val airMaxY = airMinY + 0.92f
            var blocked = false
            for (i in 0 until boxCount) {
                val b = i * 6
                if (boxes[b + 4] <= airMinY || boxes[b + 1] >= airMaxY) continue
                if (checkX + 0.18f <= boxes[b] || checkX - 0.18f >= boxes[b + 3]) continue
                if (checkZ + 0.18f <= boxes[b + 2] || checkZ - 0.18f >= boxes[b + 5]) continue
                blocked = true; break
            }
            if (blocked) OBS_WALL else OBS_VAULTABLE
        } else OBS_WALL

        frontObsDistBlocks = nearestDist
        frontObsTopRelBlocks = maxTopRel
        frontHitWorldX = hitX
        frontHitWorldZ = hitZ
    }

    /** Заполняет out[0]=groundOffsetBlocks, out[1]=upcomingStepBlocks, out[2]=slopeDeg (0 аллокаций). */
    fun probeFootGround(
        px: Double, py: Double, pz: Double,
        fwdX: Float, fwdZ: Float, leftX: Float, leftZ: Float,
        isLeft: Boolean, strideLeftBlocks: Float, strideFwdBlocks: Float,
        moveLeftDir: Float, moveFwdDir: Float, onGround: Boolean,
        out: FloatArray
    ) {
        if (!onGround || boxCount == 0) {
            out[0] = 0f; out[1] = 0f; out[2] = 0f
            return
        }
        val side = if (isLeft) 1f else -1f
        val baseX = px.toFloat() + leftX * (0.11875f * side + strideLeftBlocks) + fwdX * strideFwdBlocks
        val baseZ = pz.toFloat() + leftZ * (0.11875f * side + strideLeftBlocks) + fwdZ * strideFwdBlocks
        val pyF = py.toFloat()

        val dX = leftX * moveLeftDir + fwdX * moveFwdDir
        val dZ = leftZ * moveLeftDir + fwdZ * moveFwdDir
        val centerY = sweepVerticalBox(baseX, baseZ, pyF, 0.065f, 0.065f)
        val heelY = sweepVerticalBox(baseX - dX * 0.075f, baseZ - dZ * 0.075f, pyF, 0.065f, 0.055f)
        val toeY = sweepVerticalBox(baseX + dX * 0.095f, baseZ + dZ * 0.095f, pyF, 0.065f, 0.055f)
        val aheadY = sweepVerticalBox(baseX + dX * 0.28f, baseZ + dZ * 0.28f, pyF, 0.08f, 0.06f)

        val supportOffset = when {
            centerY.isFinite() -> centerY
            heelY.isFinite() && toeY.isFinite() -> (heelY + toeY) * 0.5f
            heelY.isFinite() -> heelY
            toeY.isFinite() -> toeY
            else -> 0f
        }.coerceIn(-0.58f, 0.56f)

        out[0] = supportOffset
        out[1] = if (aheadY.isFinite()) (aheadY - supportOffset).coerceIn(0f, 0.58f) else 0f
        out[2] = if (heelY.isFinite() && toeY.isFinite()) {
            (atan2((toeY - heelY).toDouble(), 0.17) * 180.0 / kotlin.math.PI).toFloat().coerceIn(-35f, 35f)
        } else 0f
    }

    fun sweepVerticalBox(cx: Float, cz: Float, refY: Float, hx: Float, hz: Float): Float {
        val topLimit = refY + 0.65f
        val botLimit = refY - 0.72f
        var bestTop = Float.NEGATIVE_INFINITY
        val qMinX = cx - hx; val qMaxX = cx + hx
        val qMinZ = cz - hz; val qMaxZ = cz + hz
        for (i in 0 until boxCount) {
            val b = i * 6
            val bMaxY = boxes[b + 4]
            if (bMaxY > topLimit || bMaxY < botLimit) continue
            if (qMaxX <= boxes[b] || qMinX >= boxes[b + 3]) continue
            if (qMaxZ <= boxes[b + 2] || qMinZ >= boxes[b + 5]) continue
            if (bMaxY > bestTop) bestTop = bMaxY
        }
        return if (bestTop == Float.NEGATIVE_INFINITY) Float.NaN else (bestTop - refY)
    }

    /** Выталкивает мировую точку (outX, outY, outZ) из кешированных вокселей (без аллокаций). */
    fun projectFootOut(wx: Float, wy: Float, wz: Float, playerY: Float, allowStepUp: Boolean, out: FloatArray) {
        var rx = wx; var ry = wy; var rz = wz
        if (boxCount == 0) { out[0] = rx; out[1] = ry; out[2] = rz; return }
        val hx = 0.092f; val hyBot = 0.005f; val hyTop = 0.20f; val hz = 0.092f

        repeat(2) {
            for (i in 0 until boxCount) {
                val b = i * 6
                val bMinX = boxes[b]; val bMinY = boxes[b + 1]; val bMinZ = boxes[b + 2]
                val bMaxX = boxes[b + 3]; val bMaxY = boxes[b + 4]; val bMaxZ = boxes[b + 5]
                val qMinX = rx - hx; val qMaxX = rx + hx
                val qMinY = ry - hyBot; val qMaxY = ry + hyTop
                val qMinZ = rz - hz; val qMaxZ = rz + hz
                if (qMaxX <= bMinX || qMinX >= bMaxX) continue
                if (qMaxY <= bMinY || qMinY >= bMaxY) continue
                if (qMaxZ <= bMinZ || qMinZ >= bMaxZ) continue

                val penL = qMaxX - bMinX; val penR = bMaxX - qMinX
                val penD = qMaxY - bMinY; val penU = bMaxY - qMinY
                val penB = qMaxZ - bMinZ; val penF = bMaxZ - qMinZ
                val minX = min(penL, penR); val minZ = min(penB, penF)
                val minH = min(minX, minZ)
                val stepRise = bMaxY - playerY

                if (allowStepUp && penU <= 0.56f && stepRise <= 0.58f && penU <= minH + 0.14f) {
                    ry += penU + 0.002f
                } else if (penD < minH && penD < penU && stepRise > 0.65f) {
                    ry -= penD + 0.002f
                } else if (minX <= minZ) {
                    if (penL < penR) rx -= penL + 0.002f else rx += penR + 0.002f
                } else {
                    if (penB < penF) rz -= penB + 0.002f else rz += penF + 0.002f
                }
            }
        }
        out[0] = rx; out[1] = ry; out[2] = rz
    }

    /**
     * Выталкивает произвольный AABB сустава/конечности по закешированным боксам без аллокаций.
     * Возвращает true, если было пересечение хотя бы с одним боксом.
     */
    fun projectBoxOut(
        wx: Float, wy: Float, wz: Float,
        halfWidth: Float, halfHeight: Float,
        out: FloatArray
    ): Boolean {
        var rx = wx; var ry = wy; var rz = wz
        var hit = false
        if (boxCount == 0) {
            out[0] = rx; out[1] = ry; out[2] = rz
            return false
        }

        repeat(2) {
            for (i in 0 until boxCount) {
                val b = i * 6
                val bMinX = boxes[b]; val bMinY = boxes[b + 1]; val bMinZ = boxes[b + 2]
                val bMaxX = boxes[b + 3]; val bMaxY = boxes[b + 4]; val bMaxZ = boxes[b + 5]
                val qMinX = rx - halfWidth; val qMaxX = rx + halfWidth
                val qMinY = ry - halfHeight; val qMaxY = ry + halfHeight
                val qMinZ = rz - halfWidth; val qMaxZ = rz + halfWidth
                if (qMaxX <= bMinX || qMinX >= bMaxX) continue
                if (qMaxY <= bMinY || qMinY >= bMaxY) continue
                if (qMaxZ <= bMinZ || qMinZ >= bMaxZ) continue

                hit = true
                val pL = qMaxX - bMinX; val pR = bMaxX - qMinX
                val pD = qMaxY - bMinY; val pU = bMaxY - qMinY
                val pB = qMaxZ - bMinZ; val pF = bMaxZ - qMinZ
                val mX = min(pL, pR); val mY = min(pD, pU); val mZ = min(pB, pF)
                if (mY <= mX && mY <= mZ) {
                    if (pU < pD) ry += pU + 0.002f else ry -= pD + 0.002f
                } else if (mX <= mZ) {
                    if (pL < pR) rx -= pL + 0.002f else rx += pR + 0.002f
                } else {
                    if (pB < pF) rz -= pB + 0.002f else rz += pF + 0.002f
                }
            }
        }
        out[0] = rx; out[1] = ry; out[2] = rz
        return hit
    }
}