package dev.oter.maniacaddon.emotes.physics

import dev.oter.maniaccore.common.utils.math.DEG_TO_RAD
import kotlin.math.PI
import kotlin.math.acos
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

enum class JointId(val parent: JointId?) {
    PELVIS(null),
    LUMBAR_SPINE(PELVIS),
    CHEST(LUMBAR_SPINE),
    NECK(CHEST),
    HEAD(NECK),

    RIGHT_CLAVICLE(CHEST),
    RIGHT_UPPER_ARM(RIGHT_CLAVICLE),
    RIGHT_FOREARM(RIGHT_UPPER_ARM),

    LEFT_CLAVICLE(CHEST),
    LEFT_UPPER_ARM(LEFT_CLAVICLE),
    LEFT_FOREARM(LEFT_UPPER_ARM),

    RIGHT_THIGH(PELVIS),
    RIGHT_SHIN(RIGHT_THIGH),

    LEFT_THIGH(PELVIS),
    LEFT_SHIN(LEFT_THIGH)
}

object JointConstraints {

    data class DofLimit(
        val minSwingXRad: Float,
        val maxSwingXRad: Float,
        val minSwingZRad: Float,
        val maxSwingZRad: Float,
        val minTwistYRad: Float,
        val maxTwistYRad: Float
    ) {
        val zeroCentered: Boolean = (minSwingXRad <= 0f && maxSwingXRad >= 0f && minSwingZRad <= 0f && maxSwingZRad >= 0f)
        val centerX: Float = 0.5f * (minSwingXRad + maxSwingXRad)
        val radiusX: Float = 0.5f * (maxSwingXRad - minSwingXRad).coerceAtLeast(1e-4f)
        val centerZ: Float = 0.5f * (minSwingZRad + maxSwingZRad)
        val radiusZ: Float = 0.5f * (maxSwingZRad - minSwingZRad).coerceAtLeast(1e-4f)
    }

    private val limits: Array<DofLimit> = Array(JointId.entries.size) { idx ->
        when (JointId.entries[idx]) {
            JointId.PELVIS -> DofLimit(
                -35f * DEG_TO_RAD, 45f * DEG_TO_RAD,
                -22f * DEG_TO_RAD, 22f * DEG_TO_RAD,
                -68f * DEG_TO_RAD, 68f * DEG_TO_RAD
            )
            JointId.LUMBAR_SPINE -> DofLimit(
                -18f * DEG_TO_RAD, 32f * DEG_TO_RAD,
                -16f * DEG_TO_RAD, 16f * DEG_TO_RAD,
                -32f * DEG_TO_RAD, 32f * DEG_TO_RAD
            )
            JointId.CHEST -> DofLimit(
                -18f * DEG_TO_RAD, 34f * DEG_TO_RAD,
                -16f * DEG_TO_RAD, 16f * DEG_TO_RAD,
                -36f * DEG_TO_RAD, 36f * DEG_TO_RAD
            )
            JointId.NECK -> DofLimit(
                -38f * DEG_TO_RAD, 36f * DEG_TO_RAD,
                -24f * DEG_TO_RAD, 24f * DEG_TO_RAD,
                -45f * DEG_TO_RAD, 45f * DEG_TO_RAD
            )
            JointId.HEAD -> DofLimit(
                -45f * DEG_TO_RAD, 45f * DEG_TO_RAD,
                -25f * DEG_TO_RAD, 25f * DEG_TO_RAD,
                -55f * DEG_TO_RAD, 55f * DEG_TO_RAD
            )
            JointId.RIGHT_CLAVICLE -> DofLimit(
                -18f * DEG_TO_RAD, 24f * DEG_TO_RAD,
                -16f * DEG_TO_RAD, 26f * DEG_TO_RAD,
                -16f * DEG_TO_RAD, 16f * DEG_TO_RAD
            )
            JointId.LEFT_CLAVICLE -> DofLimit(
                -18f * DEG_TO_RAD, 24f * DEG_TO_RAD,
                -26f * DEG_TO_RAD, 16f * DEG_TO_RAD,
                -16f * DEG_TO_RAD, 16f * DEG_TO_RAD
            )
            JointId.RIGHT_UPPER_ARM -> DofLimit(
                -172f * DEG_TO_RAD, 58f * DEG_TO_RAD,
                -35f * DEG_TO_RAD, 162f * DEG_TO_RAD,
                -105f * DEG_TO_RAD, 105f * DEG_TO_RAD
            )
            JointId.LEFT_UPPER_ARM -> DofLimit(
                -172f * DEG_TO_RAD, 58f * DEG_TO_RAD,
                -162f * DEG_TO_RAD, 35f * DEG_TO_RAD,
                -105f * DEG_TO_RAD, 105f * DEG_TO_RAD
            )
            JointId.RIGHT_FOREARM, JointId.LEFT_FOREARM -> DofLimit(
                -142f * DEG_TO_RAD, -1.5f * DEG_TO_RAD,
                -4f * DEG_TO_RAD, 4f * DEG_TO_RAD,
                -12f * DEG_TO_RAD, 12f * DEG_TO_RAD
            )
            JointId.RIGHT_THIGH -> DofLimit(
                -122f * DEG_TO_RAD, 44f * DEG_TO_RAD,
                -20f * DEG_TO_RAD, 54f * DEG_TO_RAD,
                -36f * DEG_TO_RAD, 36f * DEG_TO_RAD
            )
            JointId.LEFT_THIGH -> DofLimit(
                -122f * DEG_TO_RAD, 44f * DEG_TO_RAD,
                -54f * DEG_TO_RAD, 20f * DEG_TO_RAD,
                -36f * DEG_TO_RAD, 36f * DEG_TO_RAD
            )
            JointId.RIGHT_SHIN, JointId.LEFT_SHIN -> DofLimit(
                0f * DEG_TO_RAD, 132f * DEG_TO_RAD,
                -2.0f * DEG_TO_RAD, 2.0f * DEG_TO_RAD,
                -2.5f * DEG_TO_RAD, 2.5f * DEG_TO_RAD
            )
        }
    }

    fun clampInBuffer(soa: SkeletonSoABuffer, joint: JointId) {
        val i = joint.ordinal
        val lim = limits[i]

        var qx = soa.qx[i]; var qy = soa.qy[i]; var qz = soa.qz[i]; var qw = soa.qw[i]
        val lenSq = qx * qx + qy * qy + qz * qz + qw * qw
        if (lenSq < 1e-10f) {
            soa.qx[i] = 0f; soa.qy[i] = 0f; soa.qz[i] = 0f; soa.qw[i] = 1f
            return
        }
        val invLen = 1f / sqrt(lenSq)
        qx *= invLen; qy *= invLen; qz *= invLen; qw *= invLen

        val twistSq = qy * qy + qw * qw
        var ty: Float
        var tw: Float
        if (twistSq < 1e-8f) {
            ty = 0f; tw = 1f
        } else {
            val invT = 1f / sqrt(twistSq)
            ty = qy * invT; tw = qw * invT
            if (tw < 0f) { ty = -ty; tw = -tw }
        }

        var twistAngle = 2f * atan2(ty, tw)
        if (twistAngle > PI.toFloat()) twistAngle -= (2.0 * PI).toFloat()
        val clampedTwistAngle = twistAngle.coerceIn(lim.minTwistYRad, lim.maxTwistYRad)
        val cty = sin(clampedTwistAngle * 0.5f)
        val ctw = cos(clampedTwistAngle * 0.5f)

        var sx = qx * tw - qz * ty
        var sz = qz * tw + qx * ty
        var sw = qw * tw + qy * ty
        if (sw < 0f) { sx = -sx; sz = -sz; sw = -sw }

        val swClamped = sw.coerceIn(-1f, 1f)
        val swingAngle = 2f * acos(swClamped)
        var rx = 0f
        var rz = 0f
        if (swingAngle > 1e-5f) {
            val sinHalf = sin(swingAngle * 0.5f).coerceAtLeast(1e-6f)
            rx = swingAngle * (sx / sinHalf)
            rz = swingAngle * (sz / sinHalf)
        }

        var clampedChanged = false
        if (lim.zeroCentered) {
            val limX = if (rx >= 0f) lim.maxSwingXRad else -lim.minSwingXRad
            val limZ = if (rz >= 0f) lim.maxSwingZRad else -lim.minSwingZRad
            val nx = if (limX > 1e-4f) rx / limX else 0f
            val nz = if (limZ > 1e-4f) rz / limZ else 0f
            val ellipse = sqrt(nx * nx + nz * nz)
            if (ellipse > 1f) {
                rx /= ellipse
                rz /= ellipse
                clampedChanged = true
            }
        } else {
            val dx = rx - lim.centerX
            val dz = rz - lim.centerZ
            val nx = dx / lim.radiusX
            val nz = dz / lim.radiusZ
            val ellipse = sqrt(nx * nx + nz * nz)
            if (ellipse > 1f) {
                rx = lim.centerX + dx / ellipse
                rz = lim.centerZ + dz / ellipse
                clampedChanged = true
            }
            val hardRx = rx.coerceIn(lim.minSwingXRad, lim.maxSwingXRad)
            val hardRz = rz.coerceIn(lim.minSwingZRad, lim.maxSwingZRad)
            if (hardRx != rx || hardRz != rz) {
                rx = hardRx
                rz = hardRz
                clampedChanged = true
            }
        }

        val csx: Float; val csz: Float; val csw: Float
        if (clampedChanged || !lim.zeroCentered) {
            val newAngle = sqrt(rx * rx + rz * rz)
            if (newAngle > 1e-6f) {
                val sNew = sin(newAngle * 0.5f) / newAngle
                csx = rx * sNew
                csz = rz * sNew
                csw = cos(newAngle * 0.5f)
            } else {
                csx = 0f; csz = 0f; csw = 1f
            }
        } else {
            csx = sx; csz = sz; csw = swClamped
        }

        val fx = csx * ctw - csz * cty
        val fy = csw * cty
        val fz = csz * ctw + csx * cty
        val fw = csw * ctw
        val invF = 1f / sqrt(fx * fx + fy * fy + fz * fz + fw * fw).coerceAtLeast(1e-6f)
        soa.qx[i] = fx * invF
        soa.qy[i] = fy * invF
        soa.qz[i] = fz * invF
        soa.qw[i] = fw * invF
    }
}