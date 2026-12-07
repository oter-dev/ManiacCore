package dev.oter.maniacaddon.emotes.math

import com.mojang.blaze3d.vertex.PoseStack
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

data class Vec3f(val x: Float = 0f, val y: Float = 0f, val z: Float = 0f) {
    operator fun plus(o: Vec3f) = Vec3f(x + o.x, y + o.y, z + o.z)
    operator fun minus(o: Vec3f) = Vec3f(x - o.x, y - o.y, z - o.z)
    operator fun times(k: Float) = Vec3f(x * k, y * k, z * k)

    fun lerp(target: Vec3f, t: Float): Vec3f = Vec3f(
        x + (target.x - x) * t,
        y + (target.y - y) * t,
        z + (target.z - z) * t
    )

    companion object {
        val ZERO = Vec3f(0f, 0f, 0f)
        val ONE = Vec3f(1f, 1f, 1f)
    }
}

// Авторский кватернион порядка YXZ (Yaw -> Pitch -> Roll) для иерархии костей.
data class Quat4f(val x: Float = 0f, val y: Float = 0f, val z: Float = 0f, val w: Float = 1f) {

    operator fun times(q: Quat4f): Quat4f = Quat4f(
        x = w * q.x + x * q.w + y * q.z - z * q.y,
        y = w * q.y - x * q.z + y * q.w + z * q.x,
        z = w * q.z + x * q.y - y * q.x + z * q.w,
        w = w * q.w - x * q.x - y * q.y - z * q.z
    )

    fun normalized(): Quat4f {
        val len = sqrt(x * x + y * y + z * z + w * w)
        if (len < 1e-6f) return IDENTITY
        val inv = 1.0f / len
        return Quat4f(x * inv, y * inv, z * inv, w * inv)
    }

    fun rotateVec(v: Vec3f): Vec3f {
        val ux = x
        val uy = y
        val uz = z
        val s = w
        val dotUV = ux * v.x + uy * v.y + uz * v.z
        val dotUU = ux * ux + uy * uy + uz * uz
        val cx = uy * v.z - uz * v.y
        val cy = uz * v.x - ux * v.z
        val cz = ux * v.y - uy * v.x
        val k = s * s - dotUU
        return Vec3f(
            2f * dotUV * ux + k * v.x + 2f * s * cx,
            2f * dotUV * uy + k * v.y + 2f * s * cy,
            2f * dotUV * uz + k * v.z + 2f * s * cz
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
        val sinP = (2f * (w * y - z * x)).coerceIn(-1f, 1f)
        val yRot = asin(sinP)
        val xRot = atan2(2f * (w * x + y * z), 1f - 2f * (x * x + y * y))
        val zRot = atan2(2f * (w * z + x * y), 1f - 2f * (y * y + z * z))
        return Vec3f(xRot, yRot, zRot)
    }

    fun slerp(target: Quat4f, alpha: Float): Quat4f {
        val t = alpha.coerceIn(0f, 1f)
        var dot = x * target.x + y * target.y + z * target.z + w * target.w
        var tx = target.x
        var ty = target.y
        var tz = target.z
        var tw = target.w

        if (dot < 0f) {
            dot = -dot
            tx = -tx; ty = -ty; tz = -tz; tw = -tw
        }

        if (dot > 0.9995f) {
            return Quat4f(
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

        return Quat4f(
            x * s0 + tx * s1,
            y * s0 + ty * s1,
            z * s0 + tz * s1,
            w * s0 + tw * s1
        )
    }

    fun toJoml(): Quaternionf = Quaternionf(x, y, z, w)

    companion object {
        val IDENTITY = Quat4f(0f, 0f, 0f, 1f)

        fun fromEulerDeg(rxDeg: Float, ryDeg: Float, rzDeg: Float): Quat4f =
            fromEulerRad(rxDeg * DEG_TO_RAD, ryDeg * DEG_TO_RAD, rzDeg * DEG_TO_RAD)

        fun fromEulerRad(rx: Float, ry: Float, rz: Float): Quat4f {
            val hx = rx * 0.5f; val hy = ry * 0.5f; val hz = rz * 0.5f
            val sx = sin(hx); val cx = cos(hx)
            val sy = sin(hy); val cy = cos(hy)
            val sz = sin(hz); val cz = cos(hz)

            return Quat4f(
                x = cy * sx * cz + sy * cx * sz,
                y = sy * cx * cz - cy * sx * sz,
                z = cy * cx * sz - sy * sx * cz,
                w = cy * cx * cz + sy * sx * sz
            ).normalized()
        }
    }
}

data class BoneTransform(
    val offsetPx: Vec3f = Vec3f.ZERO,
    val rotDeg: Vec3f = Vec3f.ZERO,
    val scale: Vec3f = Vec3f.ONE,
    val quatOverride: Quat4f? = null
) {
    fun toQuat(): Quat4f = quatOverride ?: Quat4f.fromEulerDeg(rotDeg.x, rotDeg.y, rotDeg.z)

    /**
     * Аддитивное наложение без прохода через Эйлеровы углы,
     * если кость уже находится в кватернионном блендинге.
     */
    fun add(other: BoneTransform, weight: Float = 1f): BoneTransform {
        if (weight <= 1e-4f) return this
        val w = weight
        val dOffset = other.offsetPx * w
        val dScale = Vec3f(
            scale.x + (other.scale.x - 1f) * w,
            scale.y + (other.scale.y - 1f) * w,
            scale.z + (other.scale.z - 1f) * w
        )
        val hasRot = other.quatOverride != null || other.rotDeg.x != 0f || other.rotDeg.y != 0f || other.rotDeg.z != 0f
        if (!hasRot) {
            return BoneTransform(offsetPx + dOffset, rotDeg, dScale, quatOverride)
        }
        val deltaQ = if (other.quatOverride != null) {
            Quat4f.IDENTITY.slerp(other.quatOverride, w.coerceIn(0f, 1f))
        } else {
            Quat4f.fromEulerDeg(other.rotDeg.x * w, other.rotDeg.y * w, other.rotDeg.z * w)
        }
        val newQ = (toQuat() * deltaQ).normalized()
        return BoneTransform(
            offsetPx = offsetPx + dOffset,
            rotDeg = rotDeg + other.rotDeg * w,
            scale = dScale,
            quatOverride = newQ
        )
    }

    /**
     * Прямая SLERP-интерполяция в 4D-кватернионах (полностью исключает поломку рук при > 90°).
     */
    fun blendTo(target: BoneTransform, weight: Float): BoneTransform {
        val w = weight.coerceIn(0f, 1f)
        if (w <= 0f) return this
        if (w >= 1f) return target

        val q = toQuat().slerp(target.toQuat(), w)
        return BoneTransform(
            offsetPx = offsetPx.lerp(target.offsetPx, w),
            rotDeg = rotDeg.lerp(target.rotDeg, w),
            scale = scale.lerp(target.scale, w),
            quatOverride = q
        )
    }

    fun applyToPoseStack(poseStack: PoseStack, pivotPx: Vec3f) {
        poseStack.translate(
            (pivotPx.x + offsetPx.x) * PIXEL_UNIT,
            (pivotPx.y + offsetPx.y) * PIXEL_UNIT,
            (pivotPx.z + offsetPx.z) * PIXEL_UNIT
        )
        val q = toQuat()
        if (q != Quat4f.IDENTITY) {
            poseStack.mulPose(q.toJoml())
        }
        if (scale.x != 1f || scale.y != 1f || scale.z != 1f) {
            poseStack.scale(scale.x, scale.y, scale.z)
        }
    }

    companion object {
        val IDENTITY = BoneTransform()
    }
}

// Физический пружинно-демпферный фильтр 2-го порядка для инерции и наклонов.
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

    fun stepTick(target: Float, dtSec: Float = 0.05f) {
        prevValue = value
        val subDt = dtSec * 0.5f
        val k = omega * omega
        val c = 2f * zeta * omega
        repeat(2) {
            val accel = k * (target - value) - c * velocity
            velocity += accel * subDt
            value += velocity * subDt
        }
    }

    fun sample(partialTick: Float): Float =
        prevValue + (value - prevValue) * partialTick.coerceIn(0f, 1f)

    fun reset() {
        prevValue = 0f
        value = 0f
        velocity = 0f
    }
}