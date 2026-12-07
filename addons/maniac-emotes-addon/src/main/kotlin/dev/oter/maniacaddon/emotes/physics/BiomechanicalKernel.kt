package dev.oter.maniacaddon.emotes.physics

import dev.oter.maniacaddon.emotes.math.DEG_TO_RAD
import dev.oter.maniacaddon.emotes.math.Quat4f
import dev.oter.maniacaddon.emotes.rig.BoneId
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Без-аллокационное хранилище (SoA) для 11 суставов рига.
 * Все вычисления углов, скоростей и смешиваний выполняются в плоских массивах примитивов.
 */
class SkeletonSoABuffer {
    val count = BoneId.entries.size
    val posX = FloatArray(count)
    val posY = FloatArray(count)
    val posZ = FloatArray(count)
    val qx = FloatArray(count)
    val qy = FloatArray(count)
    val qz = FloatArray(count)
    val qw = FloatArray(count) { 1f }
    val scaleX = FloatArray(count) { 1f }
    val scaleY = FloatArray(count) { 1f }
    val scaleZ = FloatArray(count) { 1f }

    fun resetIdentity() {
        for (i in 0 until count) {
            posX[i] = 0f; posY[i] = 0f; posZ[i] = 0f
            qx[i] = 0f; qy[i] = 0f; qz[i] = 0f; qw[i] = 1f
            scaleX[i] = 1f; scaleY[i] = 1f; scaleZ[i] = 1f
        }
    }

    fun setEulerDeg(bone: BoneId, rxDeg: Float, ryDeg: Float, rzDeg: Float) {
        val i = bone.ordinal
        val hx = rxDeg * DEG_TO_RAD * 0.5f
        val hy = ryDeg * DEG_TO_RAD * 0.5f
        val hz = rzDeg * DEG_TO_RAD * 0.5f
        val sx = sin(hx); val cx = cos(hx)
        val sy = sin(hy); val cy = cos(hy)
        val sz = sin(hz); val cz = cos(hz)

        var x = cy * sx * cz + sy * cx * sz
        var y = sy * cx * cz - cy * sx * sz
        var z = cy * cx * sz - sy * sx * cz
        var w = cy * cx * cz + sy * sx * sz
        val inv = 1f / sqrt(x * x + y * y + z * z + w * w).coerceAtLeast(1e-6f)
        qx[i] = x * inv; qy[i] = y * inv; qz[i] = z * inv; qw[i] = w * inv
    }

    fun mulEulerDeg(bone: BoneId, rxDeg: Float, ryDeg: Float, rzDeg: Float) {
        if (rxDeg == 0f && ryDeg == 0f && rzDeg == 0f) return
        val i = bone.ordinal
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
        var nx = aw * bx + ax * bw + ay * bz - az * by
        var ny = aw * by - ax * bz + ay * bw + az * bx
        var nz = aw * bz + ax * by - ay * bx + az * bw
        var nw = aw * bw - ax * bx - ay * by - az * bz
        val inv = 1f / sqrt(nx * nx + ny * ny + nz * nz + nw * nw).coerceAtLeast(1e-6f)
        qx[i] = nx * inv; qy[i] = ny * inv; qz[i] = nz * inv; qw[i] = nw * inv
    }

    fun slerpBoneTo(bone: BoneId, target: Quat4f, alpha: Float) {
        val t = alpha.coerceIn(0f, 1f)
        if (t <= 0f) return
        val i = bone.ordinal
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

    fun getQuat(bone: BoneId): Quat4f {
        val i = bone.ordinal
        return Quat4f(qx[i], qy[i], qz[i], qw[i])
    }
}

/**
 * Детерминированный хаотический аттрактор Лоренца для имитации реального мышечного
 * микро-тремора при адреналине, панике, холоде или истощении.
 * Никогда не повторяет синусоиду — рождает живую нелинейную микро-дрожь.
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

    fun stepTick(intensity: Float) {
        prevOutX = outX; prevOutY = outY; prevOutZ = outZ
        val dt = 0.012f
        val sigma = 10f; val rho = 28f; val beta = 2.6667f
        repeat(3) {
            val dx = sigma * (ly - lx)
            val dy = lx * (rho - lz) - ly
            val dz = lx * ly - beta * lz
            lx += dx * dt
            ly += dy * dt
            lz += dz * dt
        }
        // Нормализация аттрактора в физиологический диапазон углов (град.)
        outX = (lx * 0.08f * intensity).coerceIn(-12f, 12f)
        outY = (ly * 0.07f * intensity).coerceIn(-12f, 12f)
        outZ = ((lz - 24f) * 0.06f * intensity).coerceIn(-12f, 12f)
    }

    fun sampleX(pt: Float) = prevOutX + (outX - prevOutX) * pt
    fun sampleY(pt: Float) = prevOutY + (outY - prevOutY) * pt
    fun sampleZ(pt: Float) = prevOutZ + (outZ - prevOutZ) * pt
}

/**
 * Симплектический физический маятник 2-го порядка для инерции масс (торс, голова, руки).
 */
class SymplecticInertiaChannel(private val mass: Float, private val stiffness: Float, private val damping: Float) {
    var prevPos = 0f; private set
    var pos = 0f; private set
    var vel = 0f; private set

    fun applyForce(force: Float, dt: Float = 0.05f) {
        prevPos = pos
        val subDt = dt * 0.5f
        val invMass = 1f / mass.coerceAtLeast(0.1f)
        repeat(2) {
            val springForce = -stiffness * pos - damping * vel
            val accel = (force + springForce) * invMass
            vel += accel * subDt
            pos += vel * subDt
        }
    }

    fun sample(pt: Float) = prevPos + (pos - prevPos) * pt
}

/**
 * Телеметрия и непрерывное биомеханическое состояние персонажа.
 */
class BiomechanicalState {
    // Предыдущая/текущая линейная скорость в локальном пространстве тела (блоки/тик)
    private var prevVx = 0f; private var prevVz = 0f; private var prevVy = 0f
    private var prevBodyYaw = 0f; private var prevHeadPitch = 0f

    // Непрерывное поле импульсов и мышечного напряжения
    var prevAdrenaline = 0f; var adrenaline = 0f
    var prevGaitPhase = 0f; var gaitPhase = 0f
    var prevSpeedSmooth = 0f; var speedSmooth = 0f
    var prevSprintBlend = 0f; var sprintBlend = 0f
    var prevSneakBlend = 0f; var sneakBlend = 0f
    var prevHighFallBlend = 0f; var highFallBlend = 0f
    var fallDistance = 0f

    // Террейн под ногами (интерполируется между тиками)
    var prevGroundLiftL = 0f; var groundLiftL = 0f
    var prevGroundLiftR = 0f; var groundLiftR = 0f

    // Инерционные каналы масс тела (реакция на ускорение, рывки камеры и удары приземления)
    val torsoPitchRecoil = SymplecticInertiaChannel(mass = 2.4f, stiffness = 180f, damping = 18f)
    val torsoRollRecoil = SymplecticInertiaChannel(mass = 2.2f, stiffness = 170f, damping = 17f)
    val torsoYawLag = SymplecticInertiaChannel(mass = 1.8f, stiffness = 150f, damping = 16f)
    val armSwingLag = SymplecticInertiaChannel(mass = 1.1f, stiffness = 130f, damping = 13f)
    val pelvisImpactSink = SymplecticInertiaChannel(mass = 2.0f, stiffness = 260f, damping = 20f)

    val tremor = ChaoticTremorAttractor()
    val soaBuffer = SkeletonSoABuffer()

    fun stepPhysics(
        vxWorld: Float,
        vyWorld: Float,
        vzWorld: Float,
        bodyYawDeg: Float,
        headPitchDeg: Float,
        onGround: Boolean,
        isSprinting: Boolean,
        isSneaking: Boolean,
        healthRatio: Float,
        panicActive: Boolean,
        terrainL: Float,
        terrainR: Float
    ) {
        val dt = 0.05f
        prevSpeedSmooth = speedSmooth
        prevSprintBlend = sprintBlend
        prevSneakBlend = sneakBlend
        prevHighFallBlend = highFallBlend
        prevAdrenaline = adrenaline
        prevGroundLiftL = groundLiftL
        prevGroundLiftR = groundLiftR
        prevGaitPhase = gaitPhase

        groundLiftL = groundLiftL + (terrainL - groundLiftL) * 0.55f
        groundLiftR = groundLiftR + (terrainR - groundLiftR) * 0.55f

        val yawRad = bodyYawDeg * DEG_TO_RAD
        val fwdX = -sin(yawRad); val fwdZ = cos(yawRad)
        val leftX = cos(yawRad); val leftZ = sin(yawRad)

        val fwdVel = vxWorld * fwdX + vzWorld * fwdZ
        val latVel = vxWorld * leftX + vzWorld * leftZ
        val horizSpeed = sqrt(vxWorld * vxWorld + vzWorld * vzWorld)

        // Линейное ускорение в локальных осях тела -> биомеханическая отдача!
        val dvx = (vxWorld - prevVx) / dt
        val dvz = (vzWorld - prevVz) / dt
        val fwdAccel = dvx * fwdX + dvz * fwdZ
        val latAccel = dvx * leftX + dvz * leftZ

        val dYaw = wrapDeg(bodyYawDeg - prevBodyYaw)
        val dPitch = headPitchDeg - prevHeadPitch

        // Отслеживание свободного падения и ударного импульса при приземлении
        if (!onGround && vyWorld < -0.03f) {
            fallDistance += -vyWorld
        } else if (onGround) {
            if (prevVy < -0.18f) {
                val landingImpact = (-prevVy * 145f).coerceIn(15f, 210f)
                pelvisImpactSink.applyForce(landingImpact, dt)
                torsoPitchRecoil.applyForce(landingImpact * 0.65f, dt)
            }
            fallDistance = 0f
        }

        val targetSpeed = horizSpeed.coerceIn(0f, 0.45f)
        speedSmooth += (targetSpeed - speedSmooth) * (1f - exp(-14f * dt))
        sprintBlend += ((if (isSprinting && horizSpeed > 0.12f) 1f else 0f) - sprintBlend) * (1f - exp(-9f * dt))
        sneakBlend += ((if (isSneaking) 1f else 0f) - sneakBlend) * (1f - exp(-12f * dt))

        val highFallTarget = if (!onGround && (fallDistance > 2.5f || vyWorld < -0.55f)) 1f else 0f
        highFallBlend += (highFallTarget - highFallBlend) * (1f - exp(-10f * dt))

        // Интеграция нелинейного цикла шага (отношение темпа зависит от числа Фруда)
        val strideGain = 2.10f - sprintBlend * 0.35f + sneakBlend * 0.25f
        gaitPhase += horizSpeed * strideGain

        // Поле адреналина: падение, низкое здоровье, резкий рывок или паника
        val stressTarget = maxOf(
            highFallBlend,
            if (panicActive) 0.9f else 0f,
            (1f - healthRatio).coerceIn(0f, 1f) * 0.85f,
            sprintBlend * 0.28f
        )
        adrenaline += (stressTarget - adrenaline) * (1f - exp(-6f * dt))

        // Приложение реальных физических сил к инерционной цепи масс
        torsoPitchRecoil.applyForce(-fwdAccel * 18f - dPitch * 6f, dt)
        torsoRollRecoil.applyForce(latAccel * 16f + dYaw * 14f, dt)
        torsoYawLag.applyForce(-dYaw * 24f, dt)
        armSwingLag.applyForce(-fwdAccel * 26f - dYaw * 18f, dt)
        pelvisImpactSink.applyForce(0f, dt)

        tremor.stepTick(0.12f + adrenaline * 1.45f)

        prevVx = vxWorld; prevVy = vyWorld; prevVz = vzWorld
        prevBodyYaw = bodyYawDeg; prevHeadPitch = headPitchDeg
    }

    private fun wrapDeg(d: Float): Float {
        var r = d % 360f
        if (r >= 180f) r -= 360f
        if (r < -180f) r += 360f
        return r
    }
}