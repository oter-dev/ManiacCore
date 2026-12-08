package dev.oter.maniaccore.kinematics

import kotlin.math.PI
import kotlin.math.acos
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

object JointConstraints {

    private class DofLimit(
        val minSwingX: Float, val maxSwingX: Float,
        val minSwingZ: Float, val maxSwingZ: Float,
        val minTwistY: Float, val maxTwistY: Float
    ) {
        val zeroCentered = (minSwingX <= 0f && maxSwingX >= 0f && minSwingZ <= 0f && maxSwingZ >= 0f)
        val centerX = 0.5f * (minSwingX + maxSwingX)
        val radiusX = 0.5f * (maxSwingX - minSwingX).coerceAtLeast(1e-4f)
        val centerZ = 0.5f * (minSwingZ + maxSwingZ)
        val radiusZ = 0.5f * (maxSwingZ - minSwingZ).coerceAtLeast(1e-4f)
    }

    private val limits = Array(KinJoint.entries.size) { idx ->
        when (KinJoint.entries[idx]) {
            KinJoint.PELVIS -> DofLimit(-35f * KIN_DEG_TO_RAD, 45f * KIN_DEG_TO_RAD, -22f * KIN_DEG_TO_RAD, 22f * KIN_DEG_TO_RAD, -68f * KIN_DEG_TO_RAD, 68f * KIN_DEG_TO_RAD)
            KinJoint.LUMBAR_SPINE -> DofLimit(-18f * KIN_DEG_TO_RAD, 32f * KIN_DEG_TO_RAD, -16f * KIN_DEG_TO_RAD, 16f * KIN_DEG_TO_RAD, -32f * KIN_DEG_TO_RAD, 32f * KIN_DEG_TO_RAD)
            KinJoint.CHEST -> DofLimit(-18f * KIN_DEG_TO_RAD, 34f * KIN_DEG_TO_RAD, -16f * KIN_DEG_TO_RAD, 16f * KIN_DEG_TO_RAD, -36f * KIN_DEG_TO_RAD, 36f * KIN_DEG_TO_RAD)
            KinJoint.NECK -> DofLimit(-38f * KIN_DEG_TO_RAD, 36f * KIN_DEG_TO_RAD, -24f * KIN_DEG_TO_RAD, 24f * KIN_DEG_TO_RAD, -45f * KIN_DEG_TO_RAD, 45f * KIN_DEG_TO_RAD)
            KinJoint.HEAD -> DofLimit(-45f * KIN_DEG_TO_RAD, 45f * KIN_DEG_TO_RAD, -25f * KIN_DEG_TO_RAD, 25f * KIN_DEG_TO_RAD, -55f * KIN_DEG_TO_RAD, 55f * KIN_DEG_TO_RAD)
            KinJoint.RIGHT_CLAVICLE -> DofLimit(-18f * KIN_DEG_TO_RAD, 24f * KIN_DEG_TO_RAD, -16f * KIN_DEG_TO_RAD, 26f * KIN_DEG_TO_RAD, -16f * KIN_DEG_TO_RAD, 16f * KIN_DEG_TO_RAD)
            KinJoint.LEFT_CLAVICLE -> DofLimit(-18f * KIN_DEG_TO_RAD, 24f * KIN_DEG_TO_RAD, -26f * KIN_DEG_TO_RAD, 16f * KIN_DEG_TO_RAD, -16f * KIN_DEG_TO_RAD, 16f * KIN_DEG_TO_RAD)
            KinJoint.RIGHT_UPPER_ARM -> DofLimit(-172f * KIN_DEG_TO_RAD, 58f * KIN_DEG_TO_RAD, -35f * KIN_DEG_TO_RAD, 162f * KIN_DEG_TO_RAD, -105f * KIN_DEG_TO_RAD, 105f * KIN_DEG_TO_RAD)
            KinJoint.LEFT_UPPER_ARM -> DofLimit(-172f * KIN_DEG_TO_RAD, 58f * KIN_DEG_TO_RAD, -162f * KIN_DEG_TO_RAD, 35f * KIN_DEG_TO_RAD, -105f * KIN_DEG_TO_RAD, 105f * KIN_DEG_TO_RAD)
            KinJoint.RIGHT_FOREARM, KinJoint.LEFT_FOREARM -> DofLimit(-142f * KIN_DEG_TO_RAD, -1.5f * KIN_DEG_TO_RAD, -4f * KIN_DEG_TO_RAD, 4f * KIN_DEG_TO_RAD, -12f * KIN_DEG_TO_RAD, 12f * KIN_DEG_TO_RAD)
            KinJoint.RIGHT_THIGH -> DofLimit(-122f * KIN_DEG_TO_RAD, 44f * KIN_DEG_TO_RAD, -20f * KIN_DEG_TO_RAD, 54f * KIN_DEG_TO_RAD, -36f * KIN_DEG_TO_RAD, 36f * KIN_DEG_TO_RAD)
            KinJoint.LEFT_THIGH -> DofLimit(-122f * KIN_DEG_TO_RAD, 44f * KIN_DEG_TO_RAD, -54f * KIN_DEG_TO_RAD, 20f * KIN_DEG_TO_RAD, -36f * KIN_DEG_TO_RAD, 36f * KIN_DEG_TO_RAD)
            KinJoint.RIGHT_SHIN, KinJoint.LEFT_SHIN -> DofLimit(0f, 134f * KIN_DEG_TO_RAD, -2f * KIN_DEG_TO_RAD, 2f * KIN_DEG_TO_RAD, -2.5f * KIN_DEG_TO_RAD, 2.5f * KIN_DEG_TO_RAD)
        }
    }

    fun clampAll(buf: SkeletonPoseBuffer) {
        val q = buf.localQuat
        for (idx in 0 until KinJoint.entries.size) {
            val i = idx * 4
            val lim = limits[idx]
            var qx = q[i]; var qy = q[i + 1]; var qz = q[i + 2]; var qw = q[i + 3]
            val lenSq = qx * qx + qy * qy + qz * qz + qw * qw
            if (lenSq < 1e-10f) { q[i] = 0f; q[i + 1] = 0f; q[i + 2] = 0f; q[i + 3] = 1f; continue }
            val invLen = 1f / sqrt(lenSq)
            qx *= invLen; qy *= invLen; qz *= invLen; qw *= invLen

            val twistSq = qy * qy + qw * qw
            var ty: Float; var tw: Float
            if (twistSq < 1e-8f) { ty = 0f; tw = 1f }
            else {
                val invT = 1f / sqrt(twistSq)
                ty = qy * invT; tw = qw * invT
                if (tw < 0f) { ty = -ty; tw = -tw }
            }

            var twist = 2f * atan2(ty, tw)
            if (twist > PI.toFloat()) twist -= (2.0 * PI).toFloat()
            val cTwist = twist.coerceIn(lim.minTwistY, lim.maxTwistY)
            val cty = sin(cTwist * 0.5f); val ctw = cos(cTwist * 0.5f)

            var sx = qx * tw - qz * ty; var sz = qz * tw + qx * ty; var sw = qw * tw + qy * ty
            if (sw < 0f) { sx = -sx; sz = -sz; sw = -sw }

            val swC = sw.coerceIn(-1f, 1f)
            val swingAngle = 2f * acos(swC)
            var rx = 0f; var rz = 0f
            if (swingAngle > 1e-5f) {
                val sinHalf = sin(swingAngle * 0.5f).coerceAtLeast(1e-6f)
                rx = swingAngle * (sx / sinHalf); rz = swingAngle * (sz / sinHalf)
            }

            var changed = false
            if (lim.zeroCentered) {
                val lx = if (rx >= 0f) lim.maxSwingX else -lim.minSwingX
                val lz = if (rz >= 0f) lim.maxSwingZ else -lim.minSwingZ
                val nx = if (lx > 1e-4f) rx / lx else 0f
                val nz = if (lz > 1e-4f) rz / lz else 0f
                val e = sqrt(nx * nx + nz * nz)
                if (e > 1f) { rx /= e; rz /= e; changed = true }
            } else {
                val dx = rx - lim.centerX; val dz = rz - lim.centerZ
                val nx = dx / lim.radiusX; val nz = dz / lim.radiusZ
                val e = sqrt(nx * nx + nz * nz)
                if (e > 1f) { rx = lim.centerX + dx / e; rz = lim.centerZ + dz / e; changed = true }
                val hrx = rx.coerceIn(lim.minSwingX, lim.maxSwingX)
                val hrz = rz.coerceIn(lim.minSwingZ, lim.maxSwingZ)
                if (hrx != rx || hrz != rz) { rx = hrx; rz = hrz; changed = true }
            }

            val csx: Float; val csz: Float; val csw: Float
            if (changed || !lim.zeroCentered) {
                val na = sqrt(rx * rx + rz * rz)
                if (na > 1e-6f) {
                    val sn = sin(na * 0.5f) / na
                    csx = rx * sn; csz = rz * sn; csw = cos(na * 0.5f)
                } else { csx = 0f; csz = 0f; csw = 1f }
            } else { csx = sx; csz = sz; csw = swC }

            val fx = csx * ctw - csz * cty
            val fy = csw * cty
            val fz = csz * ctw + csx * cty
            val fw = csw * ctw
            val invF = 1f / sqrt(fx * fx + fy * fy + fz * fz + fw * fw).coerceAtLeast(1e-6f)
            q[i] = fx * invF; q[i + 1] = fy * invF; q[i + 2] = fz * invF; q[i + 3] = fw * invF
        }
    }
}
