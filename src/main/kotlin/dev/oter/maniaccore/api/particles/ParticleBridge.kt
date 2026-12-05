package dev.oter.maniaccore.api.particles

import java.util.UUID

data class ClientPlayerVisualSnapshot(
    val uuid: UUID,
    val name: String,
    val x: Double,
    val y: Double,
    val z: Double,
    val yaw: Float,
    val isMoving: Boolean,
    val isSneaking: Boolean,
    val isLocal: Boolean
)

interface ParticleBridge {
    fun spawn(
        particleId: String,
        x: Double,
        y: Double,
        z: Double,
        vx: Double = 0.0,
        vy: Double = 0.0,
        vz: Double = 0.0
    )
}