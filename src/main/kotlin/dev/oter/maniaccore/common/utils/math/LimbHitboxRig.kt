package dev.oter.maniaccore.common.utils.math

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/**
 * Без-аллокационная система индивидуальных 3D-хитбоксов для каждой части тела игрока
 * (голова, торс, 2 плеча, 2 предплечья, 2 бедра, 2 голени) в мировых координатах.
 */
class LimbHitboxRig {

    companion object {
        const val HEAD = 0
        const val TORSO = 1
        const val RIGHT_UPPER_ARM = 2
        const val RIGHT_FOREARM = 3
        const val LEFT_UPPER_ARM = 4
        const val LEFT_FOREARM = 5
        const val RIGHT_THIGH = 6
        const val RIGHT_SHIN = 7
        const val LEFT_THIGH = 8
        const val LEFT_SHIN = 9
        const val LIMB_COUNT = 10
    }

    // Плоский буфер мировых AABB: [minX, minY, minZ, maxX, maxY, maxZ] * 10
    val worldBoxes = FloatArray(LIMB_COUNT * 6)

    // Центры конечностей в мире: [cx, cy, cz] * 10
    val worldCenters = FloatArray(LIMB_COUNT * 3)

    /**
     * Обновляет мировой AABB конкретной кости по её пивоту в пикселях модели,
     * локальному смещению центра бокса, полуразмерам в пикселях и мировому кватерниону.
     */
    fun updateLimbBox(
        limbIndex: Int,
        playerX: Float,
        playerY: Float,
        playerZ: Float,
        bodyYawDeg: Float,
        pivotModelPx: Vec3f,
        localCenterOffsetPx: Vec3f,
        halfSizePx: Vec3f,
        limbQuatModel: Quatf
    ) {
        // Центр бокса в локальных пикселях модели
        val rotatedOffset = limbQuatModel.rotateVec(localCenterOffsetPx)
        val cxModelPx = pivotModelPx.x + rotatedOffset.x
        val cyModelPx = pivotModelPx.y + rotatedOffset.y
        val czModelPx = pivotModelPx.z + rotatedOffset.z

        // Ориентированные полуоси OBB -> AABB в пространстве модели
        val ax = limbQuatModel.rotateVec(Vec3f(halfSizePx.x, 0f, 0f))
        val ay = limbQuatModel.rotateVec(Vec3f(0f, halfSizePx.y, 0f))
        val az = limbQuatModel.rotateVec(Vec3f(0f, 0f, halfSizePx.z))

        val extModelX = (abs(ax.x) + abs(ay.x) + abs(az.x)) * PIXEL_UNIT
        val extModelY = (abs(ax.y) + abs(ay.y) + abs(az.y)) * PIXEL_UNIT
        val extModelZ = (abs(ax.z) + abs(ay.z) + abs(az.z)) * PIXEL_UNIT

        val yawRad = bodyYawDeg * DEG_TO_RAD
        val fwdX = -sin(yawRad); val fwdZ = cos(yawRad)
        val leftX = cos(yawRad); val leftZ = sin(yawRad)

        val lxB = cxModelPx * PIXEL_UNIT
        val lyB = (24f - cyModelPx) * PIXEL_UNIT
        val lFwdB = -czModelPx * PIXEL_UNIT

        val wx = playerX + leftX * lxB + fwdX * lFwdB
        val wy = playerY + lyB
        val wz = playerZ + leftZ * lxB + fwdZ * lFwdB

        val extWorldX = abs(leftX) * extModelX + abs(fwdX) * extModelZ
        val extWorldZ = abs(leftZ) * extModelX + abs(fwdZ) * extModelZ

        val cBase = limbIndex * 3
        worldCenters[cBase] = wx
        worldCenters[cBase + 1] = wy
        worldCenters[cBase + 2] = wz

        val bBase = limbIndex * 6
        worldBoxes[bBase] = wx - extWorldX
        worldBoxes[bBase + 1] = wy - extModelY
        worldBoxes[bBase + 2] = wz - extWorldZ
        worldBoxes[bBase + 3] = wx + extWorldX
        worldBoxes[bBase + 4] = wy + extModelY
        worldBoxes[bBase + 5] = wz + extWorldZ
    }

    /**
     * Проверяет попадание мировой точки (например, луча или снаряда) в хитбокс конечности.
     * Возвращает индекс конечности (HEAD..LEFT_SHIN) или -1.
     */
    fun hitTestWorldPoint(x: Float, y: Float, z: Float, padding: Float = 0.04f): Int {
        for (i in 0 until LIMB_COUNT) {
            val b = i * 6
            if (x >= worldBoxes[b] - padding && x <= worldBoxes[b + 3] + padding &&
                y >= worldBoxes[b + 1] - padding && y <= worldBoxes[b + 4] + padding &&
                z >= worldBoxes[b + 2] - padding && z <= worldBoxes[b + 5] + padding
            ) {
                return i
            }
        }
        return -1
    }
}