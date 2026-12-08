package dev.oter.maniacaddon.emotes.physics

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * 30-тиковый кольцевой буфер истории движений (History Ring Buffer):
 * хранит скорость, ускорение (a), позицию/угол таза, фазу шага (0.0..1.0),
 * опорную ногу (Left/Right) и накопленный уровень стамины/веса.
 */
class MotionMemoryBuffer {

    companion object {
        const val CAPACITY = 30
    }

    private val vx = FloatArray(CAPACITY)
    private val vy = FloatArray(CAPACITY)
    private val vz = FloatArray(CAPACITY)
    private val ax = FloatArray(CAPACITY)
    private val az = FloatArray(CAPACITY)
    private val horizSpeed = FloatArray(CAPACITY)
    private val pelvisY = FloatArray(CAPACITY)
    private val pelvisYaw = FloatArray(CAPACITY)
    private val normalizedPhase = FloatArray(CAPACITY) // 0.0 .. 1.0 (непрерывность шага)
    private val supportFoot = ByteArray(CAPACITY)      // -1 = правая, +1 = левая, 0 = двойная опора
    private val staminaArr = FloatArray(CAPACITY)
    private val loadArr = FloatArray(CAPACITY)
    private val sneaking = BooleanArray(CAPACITY)
    private val onGround = BooleanArray(CAPACITY)
    private val armBracing = BooleanArray(CAPACITY)

    private var head = 0
    private var filled = 0
    private var lastVx = 0f
    private var lastVz = 0f

    fun push(
        velX: Float,
        velY: Float,
        velZ: Float,
        curPelvisY: Float,
        curPelvisYawDeg: Float,
        phaseRad: Float,
        stamina: Float,
        loadNorm: Float,
        isSneaking: Boolean,
        grounded: Boolean,
        bracingActive: Boolean
    ) {
        val dt = 0.05f
        val speed = sqrt(velX * velX + velZ * velZ)
        val sinP = sin(phaseRad)
        val foot: Byte = when {
            !grounded -> 0
            abs(sinP) < 0.16f -> 0
            sinP > 0f -> (-1).toByte()
            else -> 1.toByte()
        }

        val twoPi = (2.0 * PI).toFloat()
        var normP = (phaseRad % twoPi) / twoPi
        if (normP < 0f) normP += 1f

        vx[head] = velX
        vy[head] = velY
        vz[head] = velZ
        ax[head] = (velX - lastVx) / dt
        az[head] = (velZ - lastVz) / dt
        horizSpeed[head] = speed
        pelvisY[head] = curPelvisY
        pelvisYaw[head] = curPelvisYawDeg
        normalizedPhase[head] = normP
        supportFoot[head] = foot
        staminaArr[head] = stamina
        loadArr[head] = loadNorm
        sneaking[head] = isSneaking
        onGround[head] = grounded
        armBracing[head] = bracingActive

        lastVx = velX; lastVz = velZ
        head = (head + 1) % CAPACITY
        if (filled < CAPACITY) filled++
    }

    private fun indexBack(ticksAgo: Int): Int {
        val clamped = ticksAgo.coerceIn(0, (filled - 1).coerceAtLeast(0))
        return (head - 1 - clamped + CAPACITY * 2) % CAPACITY
    }

    fun recentPeakSpeed(windowTicks: Int = 10): Float {
        if (filled == 0) return 0f
        val limit = minOf(windowTicks, filled)
        var peak = 0f
        for (t in 0 until limit) peak = max(peak, horizSpeed[indexBack(t)])
        return peak
    }

    fun recentPeakDownwardSpeed(windowTicks: Int = 8): Float {
        if (filled == 0) return 0f
        val limit = minOf(windowTicks, filled)
        var peakDown = 0f
        for (t in 0 until limit) {
            val down = -vy[indexBack(t)]
            if (down > peakDown) peakDown = down
        }
        return peakDown
    }

    fun preImpactVelocityX(ticksAgo: Int = 2): Float = if (filled == 0) 0f else vx[indexBack(ticksAgo)]
    fun preImpactVelocityZ(ticksAgo: Int = 2): Float = if (filled == 0) 0f else vz[indexBack(ticksAgo)]
    fun lastAccelX(): Float = if (filled == 0) 0f else ax[indexBack(0)]
    fun lastAccelZ(): Float = if (filled == 0) 0f else az[indexBack(0)]
    fun lastNormalizedPhase(): Float = if (filled == 0) 0f else normalizedPhase[indexBack(0)]

    fun wasSneakingTicksAgo(ticksAgo: Int): Boolean =
        if (filled <= ticksAgo) false else sneaking[indexBack(ticksAgo)]

    fun wasOnGroundTicksAgo(ticksAgo: Int): Boolean =
        if (filled <= ticksAgo) true else onGround[indexBack(ticksAgo)]

    fun lastSupportFoot(): Int {
        val limit = minOf(20, filled)
        for (t in 0 until limit) {
            val f = supportFoot[indexBack(t)].toInt()
            if (f != 0) return f
        }
        return 1
    }
}