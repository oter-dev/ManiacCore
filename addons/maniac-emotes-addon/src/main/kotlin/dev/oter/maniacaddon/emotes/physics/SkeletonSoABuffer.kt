package dev.oter.maniacaddon.emotes.physics

import dev.oter.maniaccore.common.utils.math.DEG_TO_RAD
import dev.oter.maniaccore.common.utils.math.Quatf
import kotlin.math.acos
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Без-аллокационное SoA-хранилище (Structure of Arrays) для всех 15 суставов.
 * Все промежуточные повороты, иерархии и SLERP выполняются на плоских примитивных массивах.
 */
class SkeletonSoABuffer {
    val count = JointId.entries.size

    // Локальные трансформации суставов
    val qx = FloatArray(count)
    val qy = FloatArray(count)
    val qz = FloatArray(count)
    val qw = FloatArray(count) { 1f }

    // Мировые кватернионы после обхода иерархии (вычисляются без аллокаций)
    val wqx = FloatArray(count)
    val wqy = FloatArray(count)
    val wqz = FloatArray(count)
    val wqw = FloatArray(count) { 1f }

    fun resetIdentity() {
        for (i in 0 until count) {
            qx[i] = 0f; qy[i] = 0f; qz[i] = 0f; qw[i] = 1f
            wqx[i] = 0f; wqy[i] = 0f; wqz[i] = 0f; wqw[i] = 1f
        }
    }

    fun setEulerDeg(joint: JointId, rxDeg: Float, ryDeg: Float, rzDeg: Float) {
        val i = joint.ordinal
        val hx = rxDeg * DEG_TO_RAD * 0.5f
        val hy = ryDeg * DEG_TO_RAD * 0.5f
        val hz = rzDeg * DEG_TO_RAD * 0.5f
        val sx = sin(hx); val cx = cos(hx)
        val sy = sin(hy); val cy = cos(hy)
        val sz = sin(hz); val cz = cos(hz)

        val x = cy * sx * cz + sy * cx * sz
        val y = sy * cx * cz - cy * sx * sz
        val z = cy * cx * sz - sy * sx * cz
        val w = cy * cx * cz + sy * sx * sz
        val inv = 1f / sqrt(x * x + y * y + z * z + w * w).coerceAtLeast(1e-6f)
        qx[i] = x * inv; qy[i] = y * inv; qz[i] = z * inv; qw[i] = w * inv
    }

    fun setQuat(joint: JointId, q: Quatf) {
        val i = joint.ordinal
        qx[i] = q.x; qy[i] = q.y; qz[i] = q.z; qw[i] = q.w
    }

    fun mulEulerDeg(joint: JointId, rxDeg: Float, ryDeg: Float, rzDeg: Float) {
        if (rxDeg == 0f && ryDeg == 0f && rzDeg == 0f) return
        val i = joint.ordinal
        val hx = rxDeg * DEG_TO_RAD * 0.5f
        val hy = ryDeg * DEG_TO_RAD * 0.5f
        val hz = rzDeg * DEG_TO_RAD * 0.5f
        val sx = sin(hx); val cx = cos(hx)
        val sy = sin(hy); val cy = cos(hy)
        val sz = sin(hz); val cz = cos(hz)

        val bx = cy * sx * cz + sy * cx * sz
        val by = sy * cx * cz - cy * sx * sz
        val bz = cy * cx * sz - sy * sx * cz
        val bw = cy * cx * cz + sy * sx * sz

        val ax = qx[i]; val ay = qy[i]; val az = qz[i]; val aw = qw[i]
        val nx = aw * bx + ax * bw + ay * bz - az * by
        val ny = aw * by - ax * bz + ay * bw + az * bx
        val nz = aw * bz + ax * by - ay * bx + az * bw
        val nw = aw * bw - ax * bx - ay * by - az * bz
        val inv = 1f / sqrt(nx * nx + ny * ny + nz * nz + nw * nw).coerceAtLeast(1e-6f)
        qx[i] = nx * inv; qy[i] = ny * inv; qz[i] = nz * inv; qw[i] = nw * inv
    }

    fun slerpJointTo(joint: JointId, target: Quatf, alpha: Float) {
        val t = alpha.coerceIn(0f, 1f)
        if (t <= 0f) return
        val i = joint.ordinal
        if (t >= 1f) {
            qx[i] = target.x; qy[i] = target.y; qz[i] = target.z; qw[i] = target.w
            return
        }
        val ax = qx[i]; val ay = qy[i]; val az = qz[i]; val aw = qw[i]
        var tx = target.x; var ty = target.y; var tz = target.z; var tw = target.w
        var dot = ax * tx + ay * ty + az * tz + aw * tw
        if (dot < 0f) {
            dot = -dot; tx = -tx; ty = -ty; tz = -tz; tw = -tw
        }
        val x: Float; val y: Float; val z: Float; val w: Float
        if (dot > 0.9995f) {
            x = ax + (tx - ax) * t
            y = ay + (ty - ay) * t
            z = az + (tz - az) * t
            w = aw + (tw - aw) * t
        } else {
            val theta0 = acos(dot.coerceIn(-1f, 1f))
            val sin0 = sin(theta0)
            val theta = theta0 * t
            val s0 = sin(theta0 - theta) / sin0
            val s1 = sin(theta) / sin0
            x = ax * s0 + tx * s1
            y = ay * s0 + ty * s1
            z = az * s0 + tz * s1
            w = aw * s0 + tw * s1
        }
        val inv = 1f / sqrt(x * x + y * y + z * z + w * w).coerceAtLeast(1e-6f)
        qx[i] = x * inv; qy[i] = y * inv; qz[i] = z * inv; qw[i] = w * inv
    }

    fun clampAllDof() {
        for (j in JointId.entries) {
            JointConstraints.clampInBuffer(this, j)
        }
    }

    fun computeWorldRotations() {
        for (j in JointId.entries) {
            val i = j.ordinal
            val parent = j.parent
            if (parent == null) {
                wqx[i] = qx[i]; wqy[i] = qy[i]; wqz[i] = qz[i]; wqw[i] = qw[i]
            } else {
                val p = parent.ordinal
                val ax = wqx[p]; val ay = wqy[p]; val az = wqz[p]; val aw = wqw[p]
                val bx = qx[i]; val by = qy[i]; val bz = qz[i]; val bw = qw[i]
                val nx = aw * bx + ax * bw + ay * bz - az * by
                val ny = aw * by - ax * bz + ay * bw + az * bx
                val nz = aw * bz + ax * by - ay * bx + az * bw
                val nw = aw * bw - ax * bx - ay * by - az * bz
                val inv = 1f / sqrt(nx * nx + ny * ny + nz * nz + nw * nw).coerceAtLeast(1e-6f)
                wqx[i] = nx * inv; wqy[i] = ny * inv; wqz[i] = nz * inv; wqw[i] = nw * inv
            }
        }
    }

    fun getLocalQuat(joint: JointId): Quatf {
        val i = joint.ordinal
        return Quatf(qx[i], qy[i], qz[i], qw[i])
    }

    fun getWorldQuat(joint: JointId): Quatf {
        val i = joint.ordinal
        return Quatf(wqx[i], wqy[i], wqz[i], wqw[i])
    }
}

/**
 * Нелинейный хаотический аттрактор Лоренца для имитации мышечного тремора при усталости (<20% стамины)
 * или адреналине. Никогда не зацикливается, создавая живую микро-дрожь рук, коленей и головы.
 */
class ChaoticTremorAttractor {
    private var lx = 0.1f
    private var ly = 0.0f
    private var lz = 0.0f

    var prevOutX = 0f; private set
    var prevOutY = 0f; private set
    var prevOutZ = 0f; private set
    var outX = 0f; private set
    var outY = 0f; private set
    var outZ = 0f; private set

    fun stepTick(intensity: Float, jitterSpeedMult: Float = 1f) {
        prevOutX = outX; prevOutY = outY; prevOutZ = outZ
        val dt = 0.012f * jitterSpeedMult.coerceIn(0.6f, 2.2f)
        val sigma = 10f; val rho = 28f; val beta = 2.6667f
        repeat(3) {
            val dx = sigma * (ly - lx)
            val dy = lx * (rho - lz) - ly
            val dz = lx * ly - beta * lz
            lx += dx * dt
            ly += dy * dt
            lz += dz * dt
        }
        outX = (lx * 0.085f * intensity).coerceIn(-14f, 14f)
        outY = (ly * 0.075f * intensity).coerceIn(-14f, 14f)
        outZ = ((lz - 24f) * 0.065f * intensity).coerceIn(-14f, 14f)
    }

    fun sampleX(pt: Float) = prevOutX + (outX - prevOutX) * pt
    fun sampleY(pt: Float) = prevOutY + (outY - prevOutY) * pt
    fun sampleZ(pt: Float) = prevOutZ + (outZ - prevOutZ) * pt
}

/**
 * Симплектический физический маятник 2-го порядка для инерции масс тела при разгоне, торможении и поворотах.
 */
class SymplecticInertiaChannel(
    private val mass: Float,
    private val stiffness: Float,
    private val damping: Float
) {
    var prevPos = 0f; private set
    var pos = 0f; private set
    var vel = 0f; private set

    fun impulse(dv: Float) {
        vel += dv
    }

    fun applyForce(force: Float, dt: Float = 0.05f, massScale: Float = 1f) {
        prevPos = pos
        val subDt = dt * 0.5f
        val invMass = 1f / (mass * massScale).coerceAtLeast(0.15f)
        repeat(2) {
            val springForce = -stiffness * pos - damping * vel
            val accel = (force + springForce) * invMass
            vel += accel * subDt
            pos += vel * subDt
        }
    }

    fun sample(pt: Float) = prevPos + (pos - prevPos) * pt
}