package dev.oter.maniaccore.kinematics

import kotlin.math.PI
import kotlin.math.acos
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.round
import kotlin.math.sin
import kotlin.math.sqrt

const val KIN_DEG_TO_RAD = (PI / 180.0).toFloat()
const val KIN_RAD_TO_DEG = (180.0 / PI).toFloat()
const val KIN_PX_TO_BLOCK = 1.0f / 16.0f

object MotionCurves {

    fun smoothstep(edge0: Float, edge1: Float, x: Float): Float {
        val span = (edge1 - edge0).coerceAtLeast(1e-5f)
        val t = ((x - edge0) / span).coerceIn(0f, 1f)
        return t * t * (3f - 2f * t)
    }

    fun smootherstep(edge0: Float, edge1: Float, x: Float): Float {
        val span = (edge1 - edge0).coerceAtLeast(1e-5f)
        val t = ((x - edge0) / span).coerceIn(0f, 1f)
        return t * t * t * (t * (t * 6f - 15f) + 10f)
    }

    fun damp(current: Float, target: Float, lambda: Float, dt: Float): Float {
        if (dt <= 0f) return current
        return current + (target - current) * (1f - exp(-lambda * dt))
    }

    fun wrapDeg(deg: Float): Float {
        var d = deg % 360f
        if (d >= 180f) d -= 360f
        if (d < -180f) d += 360f
        return d
    }

    fun dampAngleDeg(currentDeg: Float, targetDeg: Float, lambda: Float, dt: Float): Float {
        if (dt <= 0f) return currentDeg
        return currentDeg + wrapDeg(targetDeg - currentDeg) * (1f - exp(-lambda * dt))
    }

    fun nearestNeutralPhase(phaseRad: Float): Float {
        val pi = PI.toFloat()
        return round(phaseRad / pi) * pi
    }

    fun lerp(a: Float, b: Float, t: Float): Float = a + (b - a) * t
}

/**
 * Точная аналитическая пружина 2-го порядка (Closed-Form).
 * Полная стабильность на любом dt (30 / 60 / 240 FPS и при лагах).
 */
class AnalyticalSpring1D(
    var omega: Float = 14f,
    var zeta: Float = 1.0f
) {
    var value: Float = 0f
    var velocity: Float = 0f

    fun impulse(dv: Float) {
        velocity += dv
    }

    /** Даёт импульс так, чтобы пиковое отклонение пружины достигло peakAmplitude. */
    fun impulseToPeak(peakAmplitude: Float) {
        velocity += peakAmplitude * omega * (1.72f + zeta)
    }

    fun snap(v: Float) {
        value = v
        velocity = 0f
    }

    fun step(target: Float, dt: Float) {
        if (dt <= 1e-6f) return
        val w = omega.coerceAtLeast(0.01f)
        val z = zeta.coerceIn(0.05f, 1.0f)
        val y0 = value - target
        val v0 = velocity

        if (z >= 0.999f) {
            val e = exp(-w * dt)
            val tmp = v0 + w * y0
            value = target + (y0 + tmp * dt) * e
            velocity = (v0 - tmp * w * dt) * e
        } else {
            val wd = w * sqrt(1f - z * z)
            val e = exp(-z * w * dt)
            val b = (v0 + z * w * y0) / wd
            val c = cos(wd * dt)
            val s = sin(wd * dt)
            value = target + e * (y0 * c + b * s)
            velocity = e * ((-z * w * y0 + wd * b) * c - (z * w * b + wd * y0) * s)
        }
    }
}

/**
 * Без-аллокационные операции с кватернионами и 3D-векторами поверх плоских буферов.
 */
object FlatMath {

    fun setQuatFromEulerYXZDeg(
        buf: FloatArray, qOffset: Int,
        rxDeg: Float, ryDeg: Float, rzDeg: Float
    ) {
        val hx = rxDeg * KIN_DEG_TO_RAD * 0.5f
        val hy = ryDeg * KIN_DEG_TO_RAD * 0.5f
        val hz = rzDeg * KIN_DEG_TO_RAD * 0.5f
        val sx = sin(hx); val cx = cos(hx)
        val sy = sin(hy); val cy = cos(hy)
        val sz = sin(hz); val cz = cos(hz)

        val x = cy * sx * cz + sy * cx * sz
        val y = sy * cx * cz - cy * sx * sz
        val z = cy * cx * sz - sy * sx * cz
        val w = cy * cx * cz + sy * sx * sz
        val inv = 1f / sqrt(x * x + y * y + z * z + w * w).coerceAtLeast(1e-6f)
        buf[qOffset] = x * inv
        buf[qOffset + 1] = y * inv
        buf[qOffset + 2] = z * inv
        buf[qOffset + 3] = w * inv
    }

    fun setQuatFromAxisAngleX(buf: FloatArray, qOffset: Int, angleRad: Float) {
        val h = angleRad * 0.5f
        buf[qOffset] = sin(h)
        buf[qOffset + 1] = 0f
        buf[qOffset + 2] = 0f
        buf[qOffset + 3] = cos(h)
    }

    fun mulQuat(
        aBuf: FloatArray, aOff: Int,
        bBuf: FloatArray, bOff: Int,
        outBuf: FloatArray, outOff: Int
    ) {
        val ax = aBuf[aOff]; val ay = aBuf[aOff + 1]; val az = aBuf[aOff + 2]; val aw = aBuf[aOff + 3]
        val bx = bBuf[bOff]; val by = bBuf[bOff + 1]; val bz = bBuf[bOff + 2]; val bw = bBuf[bOff + 3]
        val nx = aw * bx + ax * bw + ay * bz - az * by
        val ny = aw * by - ax * bz + ay * bw + az * bx
        val nz = aw * bz + ax * by - ay * bx + az * bw
        val nw = aw * bw - ax * bx - ay * by - az * bz
        val inv = 1f / sqrt(nx * nx + ny * ny + nz * nz + nw * nw).coerceAtLeast(1e-6f)
        outBuf[outOff] = nx * inv
        outBuf[outOff + 1] = ny * inv
        outBuf[outOff + 2] = nz * inv
        outBuf[outOff + 3] = nw * inv
    }

    /** out = conjugate(a) * b */
    fun mulConjLeft(
        aBuf: FloatArray, aOff: Int,
        bBuf: FloatArray, bOff: Int,
        outBuf: FloatArray, outOff: Int
    ) {
        val ax = -aBuf[aOff]; val ay = -aBuf[aOff + 1]; val az = -aBuf[aOff + 2]; val aw = aBuf[aOff + 3]
        val bx = bBuf[bOff]; val by = bBuf[bOff + 1]; val bz = bBuf[bOff + 2]; val bw = bBuf[bOff + 3]
        val nx = aw * bx + ax * bw + ay * bz - az * by
        val ny = aw * by - ax * bz + ay * bw + az * bx
        val nz = aw * bz + ax * by - ay * bx + az * bw
        val nw = aw * bw - ax * bx - ay * by - az * bz
        val inv = 1f / sqrt(nx * nx + ny * ny + nz * nz + nw * nw).coerceAtLeast(1e-6f)
        outBuf[outOff] = nx * inv
        outBuf[outOff + 1] = ny * inv
        outBuf[outOff + 2] = nz * inv
        outBuf[outOff + 3] = nw * inv
    }

    fun slerpQuatInPlace(
        aBuf: FloatArray, aOff: Int,
        tBuf: FloatArray, tOff: Int,
        alpha: Float
    ) {
        val t = alpha.coerceIn(0f, 1f)
        if (t <= 0f) return
        if (t >= 1f) {
            aBuf[aOff] = tBuf[tOff]; aBuf[aOff + 1] = tBuf[tOff + 1]
            aBuf[aOff + 2] = tBuf[tOff + 2]; aBuf[aOff + 3] = tBuf[tOff + 3]
            return
        }
        val ax = aBuf[aOff]; val ay = aBuf[aOff + 1]; val az = aBuf[aOff + 2]; val aw = aBuf[aOff + 3]
        var tx = tBuf[tOff]; var ty = tBuf[tOff + 1]; var tz = tBuf[tOff + 2]; var tw = tBuf[tOff + 3]
        var dot = ax * tx + ay * ty + az * tz + aw * tw
        if (dot < 0f) {
            dot = -dot; tx = -tx; ty = -ty; tz = -tz; tw = -tw
        }
        val x: Float; val y: Float; val z: Float; val w: Float
        if (dot > 0.9995f) {
            x = ax + (tx - ax) * t; y = ay + (ty - ay) * t
            z = az + (tz - az) * t; w = aw + (tw - aw) * t
        } else {
            val theta0 = acos(dot.coerceIn(-1f, 1f))
            val sin0 = sin(theta0)
            val theta = theta0 * t
            val s0 = sin(theta0 - theta) / sin0
            val s1 = sin(theta) / sin0
            x = ax * s0 + tx * s1; y = ay * s0 + ty * s1
            z = az * s0 + tz * s1; w = aw * s0 + tw * s1
        }
        val inv = 1f / sqrt(x * x + y * y + z * z + w * w).coerceAtLeast(1e-6f)
        aBuf[aOff] = x * inv; aBuf[aOff + 1] = y * inv
        aBuf[aOff + 2] = z * inv; aBuf[aOff + 3] = w * inv
    }

    fun rotateVec(
        qBuf: FloatArray, qOff: Int,
        vx: Float, vy: Float, vz: Float,
        outVec: FloatArray, outOff: Int
    ) {
        val x = qBuf[qOff]; val y = qBuf[qOff + 1]; val z = qBuf[qOff + 2]; val w = qBuf[qOff + 3]
        val dotUV = x * vx + y * vy + z * vz
        val dotUU = x * x + y * y + z * z
        val cx = y * vz - z * vy
        val cy = z * vx - x * vz
        val cz = x * vy - y * vx
        val k = w * w - dotUU
        outVec[outOff] = 2f * dotUV * x + k * vx + 2f * w * cx
        outVec[outOff + 1] = 2f * dotUV * y + k * vy + 2f * w * cy
        outVec[outOff + 2] = 2f * dotUV * z + k * vz + 2f * w * cz
    }

    fun quatFromBasis(
        m00: Float, m10: Float, m20: Float, // axisX
        m01: Float, m11: Float, m21: Float, // axisY
        m02: Float, m12: Float, m22: Float, // axisZ
        outBuf: FloatArray, outOff: Int
    ) {
        val trace = m00 + m11 + m22
        var x: Float; var y: Float; var z: Float; var w: Float
        when {
            trace > 0f -> {
                val s = sqrt(trace + 1f) * 2f
                x = (m21 - m12) / s; y = (m02 - m20) / s; z = (m10 - m01) / s; w = 0.25f * s
            }
            m00 > m11 && m00 > m22 -> {
                val s = sqrt(1f + m00 - m11 - m22) * 2f
                x = 0.25f * s; y = (m01 + m10) / s; z = (m02 + m20) / s; w = (m21 - m12) / s
            }
            m11 > m22 -> {
                val s = sqrt(1f + m11 - m00 - m22) * 2f
                x = (m01 + m10) / s; y = 0.25f * s; z = (m12 + m21) / s; w = (m02 - m20) / s
            }
            else -> {
                val s = sqrt(1f + m22 - m00 - m11) * 2f
                x = (m02 + m20) / s; y = (m12 + m21) / s; z = 0.25f * s; w = (m10 - m01) / s
            }
        }
        val inv = 1f / sqrt(x * x + y * y + z * z + w * w).coerceAtLeast(1e-6f)
        outBuf[outOff] = x * inv; outBuf[outOff + 1] = y * inv
        outBuf[outOff + 2] = z * inv; outBuf[outOff + 3] = w * inv
    }

    /** Извлекает ZYX Эйлеры (в радианах) напрямую под Minecraft ModelPart. */
    fun quatToEulerZYXRad(
        qBuf: FloatArray, qOff: Int,
        outEuler: FloatArray, outOff: Int
    ) {
        val x = qBuf[qOff]; val y = qBuf[qOff + 1]; val z = qBuf[qOff + 2]; val w = qBuf[qOff + 3]
        val sinP = 2f * (w * y - z * x)
        if (sinP >= 0.9995f) {
            outEuler[outOff] = 2f * atan2(x, w)
            outEuler[outOff + 1] = (PI * 0.5).toFloat()
            outEuler[outOff + 2] = 0f
            return
        }
        if (sinP <= -0.9995f) {
            outEuler[outOff] = 2f * atan2(x, w)
            outEuler[outOff + 1] = -(PI * 0.5).toFloat()
            outEuler[outOff + 2] = 0f
            return
        }
        outEuler[outOff] = atan2(2f * (w * x + y * z), 1f - 2f * (x * x + y * y))
        outEuler[outOff + 1] = asin(sinP)
        outEuler[outOff + 2] = atan2(2f * (w * z + x * y), 1f - 2f * (y * y + z * z))
    }
}