package dev.oter.maniaccore.common.utils.math

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

open class Vec3f(open val x: Float = 0f, open val y: Float = 0f, open val z: Float = 0f) {

    constructor(f: Float) : this(f, f, f)
    constructor(v: Vec3f) : this(v.x, v.y, v.z)

    operator fun component1(): Float = x
    operator fun component2(): Float = y
    operator fun component3(): Float = z

    operator fun plus(o: Vec3f) = Vec3f(x + o.x, y + o.y, z + o.z)
    operator fun plus(s: Float) = Vec3f(x + s, y + s, z + s)
    operator fun minus(o: Vec3f) = Vec3f(x - o.x, y - o.y, z - o.z)
    operator fun minus(s: Float) = Vec3f(x - s, y - s, z - s)
    operator fun unaryMinus() = Vec3f(-x, -y, -z)
    operator fun times(o: Vec3f) = Vec3f(x * o.x, y * o.y, z * o.z)
    operator fun times(k: Float) = Vec3f(x * k, y * k, z * k)
    operator fun div(o: Vec3f) = Vec3f(x / o.x, y / o.y, z / o.z)
    operator fun div(k: Float) = Vec3f(x / k, y / k, z / k)

    infix fun dot(o: Vec3f): Float = x * o.x + y * o.y + z * o.z

    fun cross(o: Vec3f): Vec3f = Vec3f(
        y * o.z - z * o.y,
        z * o.x - x * o.z,
        x * o.y - y * o.x
    )

    fun cross(o: Vec3f, out: MutableVec3f): MutableVec3f = out.set(
        y * o.z - z * o.y,
        z * o.x - x * o.z,
        x * o.y - y * o.x
    )

    fun sqrLength(): Float = x * x + y * y + z * z
    fun length(): Float = sqrt(sqrLength())
    fun sqrDistance(o: Vec3f): Float {
        val dx = x - o.x; val dy = y - o.y; val dz = z - o.z
        return dx * dx + dy * dy + dz * dz
    }
    fun distance(o: Vec3f): Float = sqrt(sqrDistance(o))

    fun normed(): Vec3f {
        val len = length()
        return if (len > 1e-6f) Vec3f(x / len, y / len, z / len) else ZERO
    }

    fun normed(out: MutableVec3f): MutableVec3f = out.set(this).norm()

    fun lerp(target: Vec3f, t: Float): Vec3f = Vec3f(
        x + (target.x - x) * t,
        y + (target.y - y) * t,
        z + (target.z - z) * t
    )

    fun lerp(target: Vec3f, t: Float, out: MutableVec3f): MutableVec3f = out.set(
        x + (target.x - x) * t,
        y + (target.y - y) * t,
        z + (target.z - z) * t
    )

    fun copy(x: Float = this.x, y: Float = this.y, z: Float = this.z): Vec3f = Vec3f(x, y, z)

    fun isFuzzyEqual(o: Vec3f, eps: Float = 1e-4f): Boolean =
        abs(x - o.x) <= eps && abs(y - o.y) <= eps && abs(z - o.z) <= eps

    override fun equals(other: Any?): Boolean =
        this === other || (other is Vec3f && x == other.x && y == other.y && z == other.z)

    override fun hashCode(): Int {
        var r = x.hashCode()
        r = 31 * r + y.hashCode()
        r = 31 * r + z.hashCode()
        return r
    }

    override fun toString(): String = "($x, $y, $z)"

    companion object {
        val ZERO = Vec3f(0f, 0f, 0f)
        val ONE = Vec3f(1f, 1f, 1f)
        val X_AXIS = Vec3f(1f, 0f, 0f)
        val Y_AXIS = Vec3f(0f, 1f, 0f)
        val Z_AXIS = Vec3f(0f, 0f, 1f)
        val NEG_X_AXIS = Vec3f(-1f, 0f, 0f)
        val NEG_Y_AXIS = Vec3f(0f, -1f, 0f)
        val NEG_Z_AXIS = Vec3f(0f, 0f, -1f)
    }
}

open class MutableVec3f(
    override var x: Float = 0f,
    override var y: Float = 0f,
    override var z: Float = 0f
) : Vec3f(x, y, z) {

    constructor(f: Float) : this(f, f, f)
    constructor(v: Vec3f) : this(v.x, v.y, v.z)

    fun set(x: Float, y: Float, z: Float): MutableVec3f {
        this.x = x; this.y = y; this.z = z
        return this
    }

    fun set(v: Vec3f): MutableVec3f = set(v.x, v.y, v.z)

    operator fun plusAssign(o: Vec3f) { x += o.x; y += o.y; z += o.z }
    operator fun minusAssign(o: Vec3f) { x -= o.x; y -= o.y; z -= o.z }
    operator fun timesAssign(k: Float) { x *= k; y *= k; z *= k }

    fun add(o: Vec3f): MutableVec3f = set(x + o.x, y + o.y, z + o.z)
    fun subtract(o: Vec3f): MutableVec3f = set(x - o.x, y - o.y, z - o.z)
    fun mul(k: Float): MutableVec3f = set(x * k, y * k, z * k)

    fun norm(): MutableVec3f {
        val l = length()
        return if (l > 1e-6f) mul(1f / l) else set(0f, 0f, 0f)
    }

    fun rotateAxisAngle(angleRad: Float, axis: Vec3f): MutableVec3f {
        val c = cos(angleRad); val c1 = 1f - c; val s = sin(angleRad)
        val ax = axis.x; val ay = axis.y; val az = axis.z
        return set(
            x * (ax * ax * c1 + c) + y * (ax * ay * c1 - az * s) + z * (ax * az * c1 + ay * s),
            x * (ay * ax * c1 + az * s) + y * (ay * ay * c1 + c) + z * (ay * az * c1 - ax * s),
            x * (ax * az * c1 - ay * s) + y * (ay * az * c1 + ax * s) + z * (az * az * c1 + c)
        )
    }
}

open class Vec3d(open val x: Double = 0.0, open val y: Double = 0.0, open val z: Double = 0.0) {
    operator fun plus(o: Vec3d) = Vec3d(x + o.x, y + o.y, z + o.z)
    operator fun minus(o: Vec3d) = Vec3d(x - o.x, y - o.y, z - o.z)
    operator fun times(k: Double) = Vec3d(x * k, y * k, z * k)
    infix fun dot(o: Vec3d): Double = x * o.x + y * o.y + z * o.z
    fun length(): Double = sqrt(x * x + y * y + z * z)
    fun distance(o: Vec3d): Double {
        val dx = x - o.x; val dy = y - o.y; val dz = z - o.z
        return sqrt(dx * dx + dy * dy + dz * dz)
    }
    fun toVec3f(): Vec3f = Vec3f(x.toFloat(), y.toFloat(), z.toFloat())

    companion object {
        val ZERO = Vec3d(0.0, 0.0, 0.0)
        val ONE = Vec3d(1.0, 1.0, 1.0)
    }
}

open class MutableVec3d(
    override var x: Double = 0.0,
    override var y: Double = 0.0,
    override var z: Double = 0.0
) : Vec3d(x, y, z) {
    fun set(x: Double, y: Double, z: Double): MutableVec3d {
        this.x = x; this.y = y; this.z = z
        return this
    }
    fun set(v: Vec3d): MutableVec3d = set(v.x, v.y, v.z)
    fun set(v: Vec3f): MutableVec3d = set(v.x.toDouble(), v.y.toDouble(), v.z.toDouble())
}

fun Vec3f.toVec3d(): Vec3d = Vec3d(x.toDouble(), y.toDouble(), z.toDouble())