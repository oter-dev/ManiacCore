package dev.oter.maniacaddon.emotes.physics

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
            lx += dx * dt; ly += dy * dt; lz += dz * dt
        }
        outX = (lx * 0.085f * intensity).coerceIn(-14f, 14f)
        outY = (ly * 0.075f * intensity).coerceIn(-14f, 14f)
        outZ = ((lz - 24f) * 0.065f * intensity).coerceIn(-14f, 14f)
    }

    fun sampleX(pt: Float) = prevOutX + (outX - prevOutX) * pt
    fun sampleY(pt: Float) = prevOutY + (outY - prevOutY) * pt
    fun sampleZ(pt: Float) = prevOutZ + (outZ - prevOutZ) * pt
}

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