package dev.oter.maniaccore.kinematics

import java.util.UUID
import java.util.concurrent.CopyOnWriteArrayList

interface MotionEventListener {
    fun onFootPlant(uuid: UUID, isLeft: Boolean, worldX: Double, worldY: Double, worldZ: Double, intensity: Float) {}
    fun onHardLanding(uuid: UUID, worldX: Double, worldY: Double, worldZ: Double, energy: Float) {}
    fun onHandWallContact(uuid: UUID, isLeft: Boolean, worldX: Double, worldY: Double, worldZ: Double, energy: Float) {}
}

object MotionEventBus {
    private val listeners = CopyOnWriteArrayList<MotionEventListener>()

    fun register(listener: MotionEventListener) {
        if (listener !in listeners) listeners.add(listener)
    }

    fun unregister(listener: MotionEventListener) {
        listeners.remove(listener)
    }

    fun clear() {
        listeners.clear()
    }

    fun emitFootPlant(uuid: UUID, isLeft: Boolean, wx: Double, wy: Double, wz: Double, intensity: Float) {
        for (l in listeners) l.onFootPlant(uuid, isLeft, wx, wy, wz, intensity)
    }

    fun emitHardLanding(uuid: UUID, wx: Double, wy: Double, wz: Double, energy: Float) {
        for (l in listeners) l.onHardLanding(uuid, wx, wy, wz, energy)
    }

    fun emitHandWallContact(uuid: UUID, isLeft: Boolean, wx: Double, wy: Double, wz: Double, energy: Float) {
        for (l in listeners) l.onHandWallContact(uuid, isLeft, wx, wy, wz, energy)
    }
}