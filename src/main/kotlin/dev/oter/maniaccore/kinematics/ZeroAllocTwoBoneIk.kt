package dev.oter.maniaccore.kinematics

import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.sqrt

/**
 * Без-аллокационный аналитический решатель 2-костного IK с мягким Soft-IK анти-щелчком.
 * Один экземпляр переиспользуется как scratch-буфер внутри SkeletonPoseBuffer.
 */
class ZeroAllocTwoBoneIk {

    // Выходные данные после solve() — 0 аллокаций на кадр
    val upperWorldQuat = FloatArray(4)
    var lowerHingeXRad: Float = 0f
        private set

    var midX: Float = 0f; private set
    var midY: Float = 0f; private set
    var midZ: Float = 0f; private set

    var endX: Float = 0f; private set
    var endY: Float = 0f; private set
    var endZ: Float = 0f; private set

    fun solve(
        rootX: Float, rootY: Float, rootZ: Float,
        goalX: Float, goalY: Float, goalZ: Float,
        poleX: Float, poleY: Float, poleZ: Float,
        upperLen: Float,
        lowerLen: Float,
        isLeg: Boolean,
        softZoneFraction: Float = 0.06f
    ) {
        var dx = goalX - rootX
        var dy = goalY - rootY
        var dz = goalZ - rootZ
        val rawDist = sqrt(dx * dx + dy * dy + dz * dz)

        val ux: Float; val uy: Float; val uz: Float
        if (rawDist > 1e-5f) {
            val inv = 1f / rawDist
            ux = dx * inv; uy = dy * inv; uz = dz * inv
        } else {
            ux = 0f; uy = 1f; uz = 0f
        }

        val maxLen = upperLen + lowerLen
        val minLen = abs(upperLen - lowerLen) + 0.02f
        val softStart = maxLen * (1f - softZoneFraction.coerceIn(0.01f, 0.25f))
        val hardCap = maxLen * 0.9985f

        val dist = if (rawDist <= softStart) {
            rawDist.coerceAtLeast(minLen)
        } else {
            val denom = (maxLen * softZoneFraction.coerceAtLeast(0.01f))
            val excess = rawDist - softStart
            (softStart + (hardCap - softStart) * (1f - exp(-excess / denom))).coerceIn(minLen, hardCap)
        }

        // Направление pole-вектора, ортогональное оси root -> goal
        var px = poleX - rootX
        var py = poleY - rootY
        var pz = poleZ - rootZ
        val pDotU = px * ux + py * uy + pz * uz
        px -= ux * pDotU
        py -= uy * pDotU
        pz -= uz * pDotU

        val pSq = px * px + py * py + pz * pz
        val vx: Float; val vy: Float; val vz: Float
        if (pSq > 1e-8f) {
            val invP = 1f / sqrt(pSq)
            vx = px * invP; vy = py * invP; vz = pz * invP
        } else {
            // Безопасный фолбэк перпендикуляра
            val ax = if (abs(ux) < 0.9f) 1f else 0f
            val ay = if (abs(ux) < 0.9f) 0f else 1f
            var fx = uy * 0f - uz * ay
            var fy = uz * ax - ux * 0f
            var fz = ux * ay - uy * ax
            val invF = 1f / sqrt(fx * fx + fy * fy + fz * fz).coerceAtLeast(1e-6f)
            vx = fx * invF; vy = fy * invF; vz = fz * invF
        }

        // Теорема косинусов
        val cosAlpha = ((upperLen * upperLen + dist * dist - lowerLen * lowerLen) / (2f * upperLen * dist)).coerceIn(-1f, 1f)
        val sinAlpha = sqrt(max(0f, 1f - cosAlpha * cosAlpha))

        val cosBend = ((dist * dist - upperLen * upperLen - lowerLen * lowerLen) / (2f * upperLen * lowerLen)).coerceIn(-1f, 1f)
        val bendMag = acos(cosBend)
        lowerHingeXRad = if (isLeg) bendMag else -bendMag

        // Направление верхней кости (axisY)
        val upX = ux * cosAlpha + vx * sinAlpha
        val upY = uy * cosAlpha + vy * sinAlpha
        val upZ = uz * cosAlpha + vz * sinAlpha

        midX = rootX + upX * upperLen
        midY = rootY + upY * upperLen
        midZ = rootZ + upZ * upperLen
        endX = rootX + ux * dist
        endY = rootY + uy * dist
        endZ = rootZ + uz * dist

        // Ось шарнира (axisX): для ноги v x u, для руки u x v (в обеих позах даёт +X вправо/влево)
        var hx: Float; var hy: Float; var hz: Float
        if (isLeg) {
            hx = vy * uz - vz * uy
            hy = vz * ux - vx * uz
            hz = vx * uy - vy * ux
        } else {
            hx = uy * vz - uz * vy
            hy = uz * vx - ux * vz
            hz = ux * vy - uy * vx
        }
        // Ре-ортогонализация axisX относительно axisY
        val hDotUp = hx * upX + hy * upY + hz * upZ
        hx -= upX * hDotUp; hy -= upY * hDotUp; hz -= upZ * hDotUp
        val hLen = sqrt(hx * hx + hy * hy + hz * hz).coerceAtLeast(1e-6f)
        hx /= hLen; hy /= hLen; hz /= hLen

        // axisZ = axisX x axisY
        val zx = hy * upZ - hz * upY
        val zy = hz * upX - hx * upZ
        val zz = hx * upY - hy * upX

        FlatMath.quatFromBasis(
            hx, hy, hz,
            upX, upY, upZ,
            zx, zy, zz,
            upperWorldQuat, 0
        )
    }
}