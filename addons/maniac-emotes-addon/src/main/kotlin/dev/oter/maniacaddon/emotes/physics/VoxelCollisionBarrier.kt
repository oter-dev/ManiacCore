package dev.oter.maniacaddon.emotes.physics

import dev.oter.maniaccore.common.utils.math.DEG_TO_RAD
import dev.oter.maniaccore.common.utils.math.Vec3f
import net.minecraft.core.BlockPos
import net.minecraft.world.entity.player.Player
import net.minecraft.world.phys.shapes.Shapes
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

class VoxelCollisionBarrier {

    companion object {
        private const val MAX_BOXES = 96
        const val OBS_NONE = 0f
        const val OBS_VAULTABLE = 1f
        const val OBS_WALL = 2f
    }

    private val boxes = FloatArray(MAX_BOXES * 6)
    private var boxCount = 0

    private val mutablePos = BlockPos.MutableBlockPos()
    private var curBx = 0
    private var curBy = 0
    private var curBz = 0

    private val boxCollector = Shapes.DoubleLineConsumer { minX, minY, minZ, maxX, maxY, maxZ ->
        if (boxCount < MAX_BOXES) {
            val base = boxCount * 6
            boxes[base] = (curBx + minX).toFloat()
            boxes[base + 1] = (curBy + minY).toFloat()
            boxes[base + 2] = (curBz + minZ).toFloat()
            boxes[base + 3] = (curBx + maxX).toFloat()
            boxes[base + 4] = (curBy + maxY).toFloat()
            boxes[base + 5] = (curBz + maxZ).toFloat()
            boxCount++
        }
    }

    fun rebuildTickCache(player: Player) {
        boxCount = 0
        val level = player.level()
        val fullCube = Shapes.block()

        val minBx = floor(player.x - 1.15).toInt()
        val maxBx = floor(player.x + 1.15).toInt()
        val minBy = floor(player.y - 0.78).toInt()
        val maxBy = floor(player.y + 2.35).toInt()
        val minBz = floor(player.z - 1.15).toInt()
        val maxBz = floor(player.z + 1.15).toInt()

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
                        val base = boxCount * 6
                        boxes[base] = bx.toFloat()
                        boxes[base + 1] = by.toFloat()
                        boxes[base + 2] = bz.toFloat()
                        boxes[base + 3] = (bx + 1).toFloat()
                        boxes[base + 4] = (by + 1).toFloat()
                        boxes[base + 5] = (bz + 1).toFloat()
                        boxCount++
                    } else {
                        curBx = bx; curBy = by; curBz = bz
                        shape.forAllBoxes(boxCollector)
                    }
                }
            }
        }
    }

    /**
     * Омнинаправленное Swept-зондирование под ЦЕНТРОМ стопы (arch),
     * чтобы нога не прилипала к следующей ступеньке раньше времени.
     * Возвращает: [0] = groundOffsetBlocks, [1] = upcomingStepBlocks, [2] = slopeDeg.
     */
    fun sweepFootTerrainOmni(
        px: Double,
        py: Double,
        pz: Double,
        bodyYawDeg: Float,
        isLeftFoot: Boolean,
        strideLeftBlocks: Float,
        strideFwdBlocks: Float,
        moveLeftDir: Float,
        moveFwdDir: Float,
        onGround: Boolean,
        outResult: FloatArray
    ) {
        if (!onGround || boxCount == 0) {
            outResult[0] = 0f; outResult[1] = 0f; outResult[2] = 0f
            return
        }

        val yawRad = bodyYawDeg * DEG_TO_RAD
        val fwdX = -sin(yawRad); val fwdZ = cos(yawRad)
        val leftX = cos(yawRad); val leftZ = sin(yawRad)
        val sideSign = if (isLeftFoot) 1f else -1f

        val baseX = px.toFloat() + leftX * (0.11875f * sideSign + strideLeftBlocks) + fwdX * strideFwdBlocks
        val baseZ = pz.toFloat() + leftZ * (0.11875f * sideSign + strideLeftBlocks) + fwdZ * strideFwdBlocks
        val pyF = py.toFloat()

        val dX = leftX * moveLeftDir + fwdX * moveFwdDir
        val dZ = leftZ * moveLeftDir + fwdZ * moveFwdDir

        val centerY = sweepVerticalBox(baseX, baseZ, pyF, 0.065f, 0.065f)
        val heelY = sweepVerticalBox(baseX - dX * 0.075f, baseZ - dZ * 0.075f, pyF, 0.065f, 0.055f)
        val toeY = sweepVerticalBox(baseX + dX * 0.095f, baseZ + dZ * 0.095f, pyF, 0.065f, 0.055f)
        val aheadY = sweepVerticalBox(baseX + dX * 0.28f, baseZ + dZ * 0.28f, pyF, 0.08f, 0.06f)

        // Главный приоритет — центр стопы; если центр попал в щель, берем среднее пятки и носка
        val supportOffset = when {
            centerY.isFinite() -> centerY
            heelY.isFinite() && toeY.isFinite() -> (heelY + toeY) * 0.5f
            heelY.isFinite() -> heelY
            toeY.isFinite() -> toeY
            else -> 0f
        }.coerceIn(-0.58f, 0.56f)

        val upcomingStep = if (aheadY.isFinite()) (aheadY - supportOffset).coerceIn(0f, 0.58f) else 0f
        val slopeDeg = if (heelY.isFinite() && toeY.isFinite()) {
            (atan2((toeY - heelY).toDouble(), 0.17) * 180.0 / kotlin.math.PI).toFloat().coerceIn(-35f, 35f)
        } else 0f

        outResult[0] = supportOffset
        outResult[1] = upcomingStep
        outResult[2] = slopeDeg
    }

    private fun sweepVerticalBox(cx: Float, cz: Float, refY: Float, hx: Float, hz: Float): Float {
        val topLimit = refY + 0.65f
        val botLimit = refY - 0.72f
        var bestTop = Float.NEGATIVE_INFINITY

        val qMinX = cx - hx; val qMaxX = cx + hx
        val qMinZ = cz - hz; val qMaxZ = cz + hz

        for (i in 0 until boxCount) {
            val base = i * 6
            val bMaxY = boxes[base + 4]
            if (bMaxY > topLimit || bMaxY < botLimit) continue
            if (qMaxX <= boxes[base] || qMinX >= boxes[base + 3]) continue
            if (qMaxZ <= boxes[base + 2] || qMinZ >= boxes[base + 5]) continue
            if (bMaxY > bestTop) bestTop = bMaxY
        }
        return if (bestTop == Float.NEGATIVE_INFINITY) Float.NaN else (bestTop - refY)
    }

    fun probeForwardObstacle(
        px: Double, py: Double, pz: Double,
        bodyYawDeg: Float,
        outInfo: FloatArray
    ) {
        outInfo[0] = OBS_NONE; outInfo[1] = 99f; outInfo[2] = 0f
        if (boxCount == 0) return

        val yawRad = bodyYawDeg * DEG_TO_RAD
        val fwdX = -sin(yawRad); val fwdZ = cos(yawRad)
        val pxF = px.toFloat(); val pyF = py.toFloat(); val pzF = pz.toFloat()

        var nearestDist = 99f
        var maxTopRel = 0f
        var hitX = pxF + fwdX * 0.5f
        var hitZ = pzF + fwdZ * 0.5f

        for (s in 0..5) {
            val dist = 0.22f + s * 0.14f
            val cx = pxF + fwdX * dist
            val cz = pzF + fwdZ * dist
            val qMinX = cx - 0.20f; val qMaxX = cx + 0.20f
            val qMinZ = cz - 0.20f; val qMaxZ = cz + 0.20f

            for (i in 0 until boxCount) {
                val base = i * 6
                val bMinY = boxes[base + 1]
                val bMaxY = boxes[base + 4]
                if (bMaxY <= pyF + 0.68f || bMinY >= pyF + 1.85f) continue
                if (qMaxX <= boxes[base] || qMinX >= boxes[base + 3]) continue
                if (qMaxZ <= boxes[base + 2] || qMinZ >= boxes[base + 5]) continue

                if (dist < nearestDist) {
                    nearestDist = dist
                    hitX = cx.coerceIn(boxes[base], boxes[base + 3])
                    hitZ = cz.coerceIn(boxes[base + 2], boxes[base + 5])
                }
                val relTop = bMaxY - pyF
                if (relTop > maxTopRel) maxTopRel = relTop
            }
        }

        if (nearestDist > 10f) return

        if (maxTopRel in 0.72f..1.58f) {
            val checkX = pxF + fwdX * (nearestDist + 0.14f)
            val checkZ = pzF + fwdZ * (nearestDist + 0.14f)
            val airMinY = pyF + maxTopRel + 0.08f
            val airMaxY = airMinY + 0.92f
            var ceilingBlocked = false
            for (i in 0 until boxCount) {
                val base = i * 6
                if (boxes[base + 4] <= airMinY || boxes[base + 1] >= airMaxY) continue
                if (checkX + 0.18f <= boxes[base] || checkX - 0.18f >= boxes[base + 3]) continue
                if (checkZ + 0.18f <= boxes[base + 2] || checkZ - 0.18f >= boxes[base + 5]) continue
                ceilingBlocked = true; break
            }
            outInfo[0] = if (ceilingBlocked) OBS_WALL else OBS_VAULTABLE
        } else {
            outInfo[0] = OBS_WALL
        }
        outInfo[1] = nearestDist; outInfo[2] = maxTopRel; outInfo[3] = hitX; outInfo[4] = hitZ
    }

    fun projectFootWorld(
        wx: Float, wy: Float, wz: Float,
        playerY: Float, allowStepUp: Boolean,
        outWorld: FloatArray
    ) {
        var rx = wx; var ry = wy; var rz = wz
        val hx = 0.095f; val hyBot = 0.005f; val hyTop = 0.22f; val hz = 0.095f
        if (boxCount == 0) {
            outWorld[0] = rx; outWorld[1] = ry; outWorld[2] = rz
            return
        }

        repeat(2) {
            for (i in 0 until boxCount) {
                val base = i * 6
                val bMinX = boxes[base]; val bMinY = boxes[base + 1]; val bMinZ = boxes[base + 2]
                val bMaxX = boxes[base + 3]; val bMaxY = boxes[base + 4]; val bMaxZ = boxes[base + 5]

                val qMinX = rx - hx; val qMaxX = rx + hx
                val qMinY = ry - hyBot; val qMaxY = ry + hyTop
                val qMinZ = rz - hz; val qMaxZ = rz + hz

                if (qMaxX <= bMinX || qMinX >= bMaxX) continue
                if (qMaxY <= bMinY || qMinY >= bMaxY) continue
                if (qMaxZ <= bMinZ || qMinZ >= bMaxZ) continue

                val penLeft = qMaxX - bMinX; val penRight = bMaxX - qMinX
                val penDown = qMaxY - bMinY; val penUp = bMaxY - qMinY
                val penBack = qMaxZ - bMinZ; val penFront = bMaxZ - qMinZ

                val minPenX = min(penLeft, penRight)
                val minPenZ = min(penBack, penFront)
                val minPenH = min(minPenX, minPenZ)

                val stepRise = bMaxY - playerY
                if (allowStepUp && penUp <= 0.56f && stepRise <= 0.58f && penUp <= minPenH + 0.14f) {
                    ry += penUp + 0.002f
                } else if (penDown < minPenH && penDown < penUp && stepRise > 0.65f) {
                    ry -= penDown + 0.002f
                } else if (minPenX <= minPenZ) {
                    if (penLeft < penRight) rx -= penLeft + 0.002f else rx += penRight + 0.002f
                } else {
                    if (penBack < penFront) rz -= penBack + 0.002f else rz += penFront + 0.002f
                }
            }
        }
        outWorld[0] = rx; outWorld[1] = ry; outWorld[2] = rz
    }

    fun projectBoxOut(
        wx: Float, wy: Float, wz: Float,
        halfWidth: Float, halfHeight: Float,
        outWorld: FloatArray
    ): Boolean {
        var rx = wx; var ry = wy; var rz = wz
        var collided = false
        if (boxCount == 0) {
            outWorld[0] = rx; outWorld[1] = ry; outWorld[2] = rz
            return false
        }

        repeat(2) {
            for (i in 0 until boxCount) {
                val base = i * 6
                val bMinX = boxes[base]; val bMinY = boxes[base + 1]; val bMinZ = boxes[base + 2]
                val bMaxX = boxes[base + 3]; val bMaxY = boxes[base + 4]; val bMaxZ = boxes[base + 5]

                val qMinX = rx - halfWidth; val qMaxX = rx + halfWidth
                val qMinY = ry - halfHeight; val qMaxY = ry + halfHeight
                val qMinZ = rz - halfWidth; val qMaxZ = rz + halfWidth

                if (qMaxX <= bMinX || qMinX >= bMaxX) continue
                if (qMaxY <= bMinY || qMinY >= bMaxY) continue
                if (qMaxZ <= bMinZ || qMinZ >= bMaxZ) continue

                collided = true
                val penLeft = qMaxX - bMinX; val penRight = bMaxX - qMinX
                val penDown = qMaxY - bMinY; val penUp = bMaxY - qMinY
                val penBack = qMaxZ - bMinZ; val penFront = bMaxZ - qMinZ

                val minX = min(penLeft, penRight); val minY = min(penDown, penUp); val minZ = min(penBack, penFront)
                if (minY <= minX && minY <= minZ) {
                    if (penUp < penDown) ry += penUp + 0.002f else ry -= penDown + 0.002f
                } else if (minX <= minZ) {
                    if (penLeft < penRight) rx -= penLeft + 0.002f else rx += penRight + 0.002f
                } else {
                    if (penBack < penFront) rz -= penBack + 0.002f else rz += penFront + 0.002f
                }
            }
        }
        outWorld[0] = rx; outWorld[1] = ry; outWorld[2] = rz
        return collided
    }

    fun bodyPxToWorld(
        px: Float, py: Float, pz: Float,
        fwdX: Float, fwdZ: Float, leftX: Float, leftZ: Float,
        localPx: Vec3f,
        outWorld: FloatArray
    ) {
        val lxB = localPx.x * 0.0625f
        val lyB = (24f - localPx.y) * 0.0625f
        val lFwdB = -localPx.z * 0.0625f
        outWorld[0] = px + leftX * lxB + fwdX * lFwdB
        outWorld[1] = py + lyB
        outWorld[2] = pz + leftZ * lxB + fwdZ * lFwdB
    }

    fun worldToBodyPx(
        px: Float, py: Float, pz: Float,
        fwdX: Float, fwdZ: Float, leftX: Float, leftZ: Float,
        wx: Float, wy: Float, wz: Float
    ): Vec3f {
        val dx = wx - px; val dy = wy - py; val dz = wz - pz
        return Vec3f((dx * leftX + dz * leftZ) * 16f, 24f - dy * 16f, -(dx * fwdX + dz * fwdZ) * 16f)
    }
}