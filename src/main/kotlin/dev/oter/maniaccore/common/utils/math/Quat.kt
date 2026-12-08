package dev.oter.maniaccore.common.utils.math

import org.joml.Quaternionf
import kotlin.math.PI
import kotlin.math.acos
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

const val DEG_TO_RAD = (PI / 180.0).toFloat()
const val RAD_TO_DEG = (180.0 / PI).toFloat()
const val PIXEL_UNIT = 1.0f / 16.0f

open class Quatf(
    open val x: Float = 0f,
    open val y: Float = 0f,
    open val z: Float = 0f,
    open val w: Float = 1f
) {
    constructor(q: Quatf) : this(q.x, q.y, q.z, q.w)

    operator fun component1(): Float = x
    operator fun component2(): Float = y
    operator fun component3(): Float = z
    operator fun component4(): Float = w

    operator fun times(q: Quatf): Quatf = Quatf(
        x = w * q.x + x * q.w + y * q.z - z * q.y,
        y = w * q.y - x * q.z + y * q.w + z * q.x,
        z = w * q.z + x * q.y - y * q.x + z * q.w,
        w = w * q.w - x * q.x - y * q.y - z * q.z
    )

    infix fun dot(q: Quatf): Float = x * q.x + y * q.y + z * q.z + w * q.w

    fun sqrLength(): Float = x * x + y * y + z * z + w * w
    fun length(): Float = sqrt(sqrLength())
    fun conjugate(): Quatf = Quatf(-x, -y, -z, w)

    fun inverted(): Quatf {
        val lenSq = sqrLength()
        if (lenSq < 1e-10f) return IDENTITY
        val inv = 1f / lenSq
        return Quatf(-x * inv, -y * inv, -z * inv, w * inv)
    }

    fun normalized(): Quatf {
        val lenSq = sqrLength()
        if (lenSq < 1e-10f) return IDENTITY
        val inv = 1.0f / sqrt(lenSq)
        return Quatf(x * inv, y * inv, z * inv, w * inv)
    }

    fun rotateVec(v: Vec3f): Vec3f {
        val dotUV = x * v.x + y * v.y + z * v.z
        val dotUU = x * x + y * y + z * z
        val cx = y * v.z - z * v.y
        val cy = z * v.x - x * v.z
        val cz = x * v.y - y * v.x
        val k = w * w - dotUU
        return Vec3f(
            2f * dotUV * x + k * v.x + 2f * w * cx,
            2f * dotUV * y + k * v.y + 2f * w * cy,
            2f * dotUV * z + k * v.z + 2f * w * cz
        )
    }

    fun toEulerYXZDeg(): Vec3f {
        val sinX = (2f * (w * x - y * z)).coerceIn(-1f, 1f)
        val rx = asin(sinX)
        val ry = atan2(2f * (w * y + x * z), 1f - 2f * (x * x + y * y))
        val rz = atan2(2f * (w * z + x * y), 1f - 2f * (x * x + z * z))
        return Vec3f(rx * RAD_TO_DEG, ry * RAD_TO_DEG, rz * RAD_TO_DEG)
    }

    fun toEulerZYXRad(): Vec3f {
        val sinP = 2f * (w * y - z * x)
        if (sinP >= 0.9995f) return Vec3f(2f * atan2(x, w), (PI * 0.5).toFloat(), 0f)
        if (sinP <= -0.9995f) return Vec3f(2f * atan2(x, w), -(PI * 0.5).toFloat(), 0f)
        val yRot = asin(sinP)
        val xRot = atan2(2f * (w * x + y * z), 1f - 2f * (x * x + y * y))
        val zRot = atan2(2f * (w * z + x * y), 1f - 2f * (y * y + z * z))
        return Vec3f(xRot, yRot, zRot)
    }

    fun slerp(target: Quatf, alpha: Float): Quatf {
        val t = alpha.coerceIn(0f, 1f)
        if (t <= 0f) return this
        if (t >= 1f) return target

        var dot = x * target.x + y * target.y + z * target.z + w * target.w
        var tx = target.x; var ty = target.y; var tz = target.z; var tw = target.w
        if (dot < 0f) {
            dot = -dot; tx = -tx; ty = -ty; tz = -tz; tw = -tw
        }
        if (dot > 0.9995f) {
            return Quatf(
                x + (tx - x) * t,
                y + (ty - y) * t,
                z + (tz - z) * t,
                w + (tw - w) * t
            ).normalized()
        }
        val theta0 = acos(dot.coerceIn(-1f, 1f))
        val sinTheta0 = sin(theta0)
        val theta = theta0 * t
        val s0 = sin(theta0 - theta) / sinTheta0
        val s1 = sin(theta) / sinTheta0
        return Quatf(
            x * s0 + tx * s1,
            y * s0 + ty * s1,
            z * s0 + tz * s1,
            w * s0 + tw * s1
        )
    }

    fun toJoml(): Quaternionf = Quaternionf(x, y, z, w)

    override fun equals(other: Any?): Boolean =
        this === other || (other is Quatf && x == other.x && y == other.y && z == other.z && w == other.w)

    override fun hashCode(): Int {
        var r = x.hashCode()
        r = 31 * r + y.hashCode()
        r = 31 * r + z.hashCode()
        r = 31 * r + w.hashCode()
        return r
    }

    override fun toString(): String = "($x, $y, $z, $w)"

    companion object {
        val IDENTITY = Quatf(0f, 0f, 0f, 1f)

        fun fromAxisAngle(axis: Vec3f, angleRad: Float): Quatf {
            val len = axis.length()
            if (len < 1e-6f) return IDENTITY
            val half = angleRad * 0.5f
            val s = sin(half) / len
            return Quatf(axis.x * s, axis.y * s, axis.z * s, cos(half)).normalized()
        }

        fun fromEulerDeg(rxDeg: Float, ryDeg: Float, rzDeg: Float): Quatf =
            fromEulerRad(rxDeg * DEG_TO_RAD, ryDeg * DEG_TO_RAD, rzDeg * DEG_TO_RAD)

        fun fromEulerRad(rx: Float, ry: Float, rz: Float): Quatf {
            val hx = rx * 0.5f; val hy = ry * 0.5f; val hz = rz * 0.5f
            val sx = sin(hx); val cx = cos(hx)
            val sy = sin(hy); val cy = cos(hy)
            val sz = sin(hz); val cz = cos(hz)

            return Quatf(
                x = cy * sx * cz + sy * cx * sz,
                y = sy * cx * cz - cy * sx * sz,
                z = cy * cx * sz - sy * sx * cz,
                w = cy * cx * cz + sy * sx * sz
            ).normalized()
        }

        fun fromBasis(axisX: Vec3f, axisY: Vec3f, axisZ: Vec3f): Quatf {
            val m00 = axisX.x; val m01 = axisY.x; val m02 = axisZ.x
            val m10 = axisX.y; val m11 = axisY.y; val m12 = axisZ.y
            val m20 = axisX.z; val m21 = axisY.z; val m22 = axisZ.z
            val trace = m00 + m11 + m22
            return when {
                trace > 0f -> {
                    val s = sqrt(trace + 1f) * 2f
                    Quatf((m21 - m12) / s, (m02 - m20) / s, (m10 - m01) / s, 0.25f * s).normalized()
                }
                m00 > m11 && m00 > m22 -> {
                    val s = sqrt(1f + m00 - m11 - m22) * 2f
                    Quatf(0.25f * s, (m01 + m10) / s, (m02 + m20) / s, (m21 - m12) / s).normalized()
                }
                m11 > m22 -> {
                    val s = sqrt(1f + m11 - m00 - m22) * 2f
                    Quatf((m01 + m10) / s, 0.25f * s, (m12 + m21) / s, (m02 - m20) / s).normalized()
                }
                else -> {
                    val s = sqrt(1f + m22 - m00 - m11) * 2f
                    Quatf((m02 + m20) / s, (m12 + m21) / s, 0.25f * s, (m10 - m01) / s).normalized()
                }
            }
        }
    }
}

open class MutableQuatf(
    override var x: Float = 0f,
    override var y: Float = 0f,
    override var z: Float = 0f,
    override var w: Float = 1f
) : Quatf(x, y, z, w) {

    constructor(q: Quatf) : this(q.x, q.y, q.z, q.w)

    fun set(x: Float, y: Float, z: Float, w: Float): MutableQuatf {
        this.x = x; this.y = y; this.z = z; this.w = w
        return this
    }

    fun set(q: Quatf): MutableQuatf = set(q.x, q.y, q.z, q.w)

    fun norm(): MutableQuatf {
        val lenSq = x * x + y * y + z * z + w * w
        if (lenSq < 1e-10f) return set(0f, 0f, 0f, 1f)
        val inv = 1f / sqrt(lenSq)
        return set(x * inv, y * inv, z * inv, w * inv)
    }

    fun mul(q: Quatf): MutableQuatf = set(
        w * q.x + x * q.w + y * q.z - z * q.y,
        w * q.y - x * q.z + y * q.w + z * q.x,
        w * q.z + x * q.y - y * q.x + z * q.w,
        w * q.w - x * q.x - y * q.y - z * q.z
    )
}

class SpringDamper1D(
    private val omega: Float = 14.0f,
    private val zeta: Float = 0.65f
) {
    var prevValue: Float = 0f
        private set
    var value: Float = 0f
        private set
    private var velocity: Float = 0f

    fun impulse(dv: Float) {
        velocity += dv
    }

    fun snapTo(v: Float) {
        prevValue = v
        value = v
        velocity = 0f
    }

    fun stepTick(target: Float, dtSec: Float = 0.05f, omegaOverride: Float = omega, zetaOverride: Float = zeta) {
        prevValue = value
        val subDt = dtSec * 0.5f
        val k = omegaOverride * omegaOverride
        val c = 2f * zetaOverride * omegaOverride
        repeat(2) {
            val accel = k * (target - value) - c * velocity
            velocity += accel * subDt
            value += velocity * subDt
        }
    }

    fun sample(partialTick: Float): Float =
        prevValue + (value - prevValue) * partialTick.coerceIn(0f, 1f)

    fun reset() {
        prevValue = 0f; value = 0f; velocity = 0f
    }
}