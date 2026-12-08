package dev.oter.maniacaddon.emotes.physics

import dev.oter.maniaccore.common.utils.math.DEG_TO_RAD
import dev.oter.maniaccore.common.utils.math.SpringDamper1D
import net.minecraft.world.entity.player.Player
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin
import kotlin.math.sqrt

class HitReactionMatrix {

    enum class HitZone { NONE, RIGHT_SHOULDER, LEFT_SHOULDER, CHEST_FRONT, BACK, HEAD, LEGS }

    private var prevHurtTime = 0
    var activeZone = HitZone.NONE
        private set

    var prevHitWeight = 0f; private set
    var hitWeight = 0f; private set
    var hitDirLocalX = 0f; private set
    var hitDirLocalY = 0f; private set
    var hitDirLocalZ = 0f; private set

    val rightArmSnapPitch = SymplecticInertiaChannel(mass = 0.85f, stiffness = 210f, damping = 14f)
    val rightArmSnapRoll = SymplecticInertiaChannel(mass = 0.85f, stiffness = 210f, damping = 14f)
    val leftArmSnapPitch = SymplecticInertiaChannel(mass = 0.85f, stiffness = 210f, damping = 14f)
    val leftArmSnapRoll = SymplecticInertiaChannel(mass = 0.85f, stiffness = 210f, damping = 14f)
    val spineTwistImpulse = SymplecticInertiaChannel(mass = 1.5f, stiffness = 175f, damping = 15f)
    val spinePitchImpulse = SymplecticInertiaChannel(mass = 1.7f, stiffness = 185f, damping = 16f)
    val headWhipPitch = SymplecticInertiaChannel(mass = 0.9f, stiffness = 220f, damping = 15f)
    val headWhipYaw = SymplecticInertiaChannel(mass = 0.9f, stiffness = 220f, damping = 15f)
    val legFalterSpring = SpringDamper1D(omega = 22f, zeta = 0.60f)

    var prevRightArmOverride = 0f; var rightArmOverride = 0f; private set
    var prevLeftArmOverride = 0f; var leftArmOverride = 0f; private set
    var falterFootSide = 1

    fun stepTick(player: Player, memory: MotionMemoryBuffer, vx: Float, vy: Float, vz: Float) {
        val dt = 0.05f
        prevHitWeight = hitWeight
        prevRightArmOverride = rightArmOverride
        prevLeftArmOverride = leftArmOverride

        val hurtTime = player.hurtTime
        if (hurtTime > prevHurtTime && hurtTime > 0) {
            triggerDirectionalHit(player, memory, vx, vy, vz)
        }
        prevHurtTime = hurtTime

        val targetHitW = if (hurtTime > 0) (hurtTime / 10f).coerceIn(0f, 1f) else 0f
        hitWeight += (targetHitW - hitWeight) * (1f - exp(-18f * dt))

        val rTarget = if (activeZone == HitZone.RIGHT_SHOULDER && hurtTime > 2) 1f else 0f
        val lTarget = if (activeZone == HitZone.LEFT_SHOULDER && hurtTime > 2) 1f else 0f
        rightArmOverride += (rTarget - rightArmOverride) * (1f - exp(-22f * dt))
        leftArmOverride += (lTarget - leftArmOverride) * (1f - exp(-22f * dt))

        rightArmSnapPitch.applyForce(0f, dt)
        rightArmSnapRoll.applyForce(0f, dt)
        leftArmSnapPitch.applyForce(0f, dt)
        leftArmSnapRoll.applyForce(0f, dt)
        spineTwistImpulse.applyForce(0f, dt)
        spinePitchImpulse.applyForce(0f, dt)
        headWhipPitch.applyForce(0f, dt)
        headWhipYaw.applyForce(0f, dt)
        legFalterSpring.stepTick(0f, dt)
    }

    private fun triggerDirectionalHit(player: Player, memory: MotionMemoryBuffer, vx: Float, vy: Float, vz: Float) {
        val yawRad = player.yBodyRot * DEG_TO_RAD
        val fwdX = -sin(yawRad); val fwdZ = cos(yawRad)
        val leftX = cos(yawRad); val leftZ = sin(yawRad)

        val srcPos = runCatching { player.lastDamageSource?.sourcePosition }.getOrNull()
        val dirWorldX: Float; val dirWorldY: Float; val dirWorldZ: Float

        if (srcPos != null) {
            val dx = (srcPos.x - player.x).toFloat()
            val dy = (srcPos.y - (player.y + 1.1)).toFloat()
            val dz = (srcPos.z - player.z).toFloat()
            val len = sqrt(dx * dx + dy * dy + dz * dz).coerceAtLeast(1e-4f)
            dirWorldX = dx / len; dirWorldY = dy / len; dirWorldZ = dz / len
        } else {
            val dvx = vx - memory.preImpactVelocityX(1)
            val dvz = vz - memory.preImpactVelocityZ(1)
            val dLen = sqrt(dvx * dvx + dvz * dvz)
            if (dLen > 0.02f) {
                dirWorldX = -dvx / dLen; dirWorldZ = -dvz / dLen
                dirWorldY = if (vy < -0.18f) -0.8f else 0.25f
            } else {
                dirWorldX = fwdX; dirWorldZ = fwdZ
                dirWorldY = if (player.fallDistance > 2.5f) -0.95f else 0.2f
            }
        }

        hitDirLocalX = dirWorldX * leftX + dirWorldZ * leftZ
        hitDirLocalZ = -(dirWorldX * fwdX + dirWorldZ * fwdZ)
        hitDirLocalY = dirWorldY

        activeZone = when {
            hitDirLocalY < -0.55f -> HitZone.LEGS
            hitDirLocalY > 0.52f -> HitZone.HEAD
            hitDirLocalX < -0.34f -> HitZone.RIGHT_SHOULDER
            hitDirLocalX > 0.34f -> HitZone.LEFT_SHOULDER
            hitDirLocalZ > 0.25f -> HitZone.BACK
            else -> HitZone.CHEST_FRONT
        }
        falterFootSide = memory.lastSupportFoot()

        when (activeZone) {
            HitZone.RIGHT_SHOULDER -> {
                rightArmSnapPitch.impulse(195f); rightArmSnapRoll.impulse(145f); leftArmSnapPitch.impulse(-65f)
                spineTwistImpulse.impulse(-175f); spinePitchImpulse.impulse(75f)
                headWhipYaw.impulse(120f); headWhipPitch.impulse(-85f); legFalterSpring.impulse(110f)
            }
            HitZone.LEFT_SHOULDER -> {
                leftArmSnapPitch.impulse(195f); leftArmSnapRoll.impulse(-145f); rightArmSnapPitch.impulse(-65f)
                spineTwistImpulse.impulse(175f); spinePitchImpulse.impulse(75f)
                headWhipYaw.impulse(-120f); headWhipPitch.impulse(-85f); legFalterSpring.impulse(110f)
            }
            HitZone.CHEST_FRONT -> {
                spinePitchImpulse.impulse(-160f); rightArmSnapPitch.impulse(-110f); leftArmSnapPitch.impulse(-110f)
                headWhipPitch.impulse(-130f); legFalterSpring.impulse(95f)
            }
            HitZone.BACK -> {
                spinePitchImpulse.impulse(175f); rightArmSnapPitch.impulse(-135f); leftArmSnapPitch.impulse(-135f)
                headWhipPitch.impulse(115f); legFalterSpring.impulse(115f)
            }
            HitZone.HEAD -> {
                headWhipPitch.impulse(-190f); headWhipYaw.impulse(-hitDirLocalX * 165f)
                spinePitchImpulse.impulse(-95f); rightArmSnapPitch.impulse(-95f); legFalterSpring.impulse(80f)
            }
            HitZone.LEGS -> {
                legFalterSpring.impulse(180f); spinePitchImpulse.impulse(130f)
                rightArmSnapPitch.impulse(-75f); leftArmSnapPitch.impulse(-75f)
            }
            HitZone.NONE -> {}
        }
    }
}
