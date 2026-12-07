package dev.oter.maniacaddon.emotes.client

import dev.oter.maniacaddon.emotes.engine.PlayerAnimationState
import dev.oter.maniacaddon.emotes.engine.PlayerMotionSnapshot
import dev.oter.maniacaddon.emotes.math.Quat4f
import net.minecraft.client.Minecraft
import net.minecraft.world.InteractionHand
import net.neoforged.neoforge.client.event.ClientTickEvent
import net.neoforged.neoforge.client.event.RenderHandEvent
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.sin

object AnimationStateManager {
    private val states = ConcurrentHashMap<UUID, PlayerAnimationState>()

    fun getOrCreate(uuid: UUID): PlayerAnimationState =
        states.computeIfAbsent(uuid) { PlayerAnimationState() }

    fun triggerEmote(uuid: UUID, emoteId: String, durationSec: Float) {
        getOrCreate(uuid).startEmote(emoteId, durationSec)
    }

    fun onClientTick(event: ClientTickEvent.Post) {
        val level = Minecraft.getInstance().level ?: return
        for (player in level.players()) {
            dev.oter.maniacaddon.emotes.physics.BiomechanicalSolver.stepPlayer(player)

            val st = getOrCreate(player.uuid)
            val vx = (player.x - player.xo).toFloat()
            val vz = (player.z - player.zo).toFloat()
            val speed = hypot(vx, vz)

            val yawRad = Math.toRadians(player.yBodyRot.toDouble())
            val fwdX = -sin(yawRad).toFloat()
            val fwdZ = cos(yawRad).toFloat()
            val rightX = fwdZ
            val rightZ = -fwdX

            val fwdDot = if (speed > 1e-4f) (vx * fwdX + vz * fwdZ) / speed else 0f
            val strafeDot = if (speed > 1e-4f) (vx * rightX + vz * rightZ) / speed else 0f

            st.stepTick(
                PlayerMotionSnapshot(
                    speedBlocksPerTick = speed,
                    verticalVel = (player.y - player.yo).toFloat(),
                    forwardDot = fwdDot,
                    strafeDot = strafeDot,
                    isSprinting = player.isSprinting,
                    isSneaking = player.isShiftKeyDown,
                    onGround = player.onGround(),
                    bodyYawDeg = player.yBodyRot,
                    headYawRelDeg = (player.yHeadRot - player.yBodyRot).coerceIn(-60f, 60f),
                    headPitchDeg = player.xRot,
                    hasMainHandItem = !player.mainHandItem.isEmpty
                )
            )
        }
    }
}

object FirstPersonHandAnimator {

    fun onRenderHand(event: RenderHandEvent) {
        val mc = Minecraft.getInstance()
        val player = mc.player ?: return
        val state = AnimationStateManager.getOrCreate(player.uuid)

        val pt = event.partialTick.coerceIn(0f, 1f)
        val timeSec = (state.prevTickCount + (state.tickCount - state.prevTickCount) * pt) * 0.05f
        val walkPhase = state.prevWalkCycle + (state.walkCycle - state.prevWalkCycle) * pt
        val speed = state.prevMotion.speedBlocksPerTick + (state.currMotion.speedBlocksPerTick - state.prevMotion.speedBlocksPerTick) * pt

        val yawLag = state.cameraYawSpring.sample(pt).coerceIn(-25f, 25f)
        val pitchLag = state.cameraPitchSpring.sample(pt).coerceIn(-18f, 18f)
        val breath = sin(timeSec * 2.2f) * 0.012f
        val stepBob = sin(walkPhase) * (speed * 0.14f).coerceIn(0f, 0.045f)

        val ps = event.poseStack
        val isMain = event.hand == InteractionHand.MAIN_HAND
        val sign = if (isMain) 1f else -1f

        val emoteId = state.activeEmoteId
        val w = (state.prevEmoteFadeInWeight + (state.emoteFadeInWeight - state.prevEmoteFadeInWeight) * pt).coerceIn(0f, 1f)
        val t = state.emoteElapsedSec + pt * 0.05f

        var dx = -yawLag * 0.003f + sign * stepBob * 0.4f
        var dy = breath + pitchLag * 0.0025f - kotlin.math.abs(stepBob) * 0.35f
        var dz = 0f
        var rx = pitchLag * 0.45f
        var ry = yawLag * 0.55f
        var rz = 0f

        if (emoteId != null && w > 0.001f) {
            when (emoteId) {
                "greet" -> if (isMain) {
                    val wave = exp(-1.15f * t) * sin(t * 12.5f) * 24f
                    dx -= 0.12f * w
                    dy += 0.16f * w
                    dz -= 0.14f * w
                    rx += 18f * w
                    ry += 12f * w
                    rz += (16f + wave) * w
                }
                "panic" -> {
                    val jx = sin(t * 36f) * 0.04f * w
                    val jy = cos(t * 28f) * 0.035f * w
                    dx += (-0.10f * sign * w) + jx
                    dy += 0.12f * w + jy
                    dz -= 0.16f * w
                    rx += (22f + sin(t * 42f) * 8f) * w
                    rz += (14f * sign + cos(t * 34f) * 10f) * w
                }
                "point" -> if (isMain) {
                    dx -= 0.14f * w
                    dy += 0.08f * w
                    dz -= 0.24f * w
                    rx -= 14f * w
                    ry += 16f * w
                }
                "survey" -> if (isMain) {
                    val look = sin(t * 1.8f) * 14f
                    dx -= 0.16f * w
                    dy += 0.18f * w
                    dz -= 0.12f * w
                    rx += 12f * w
                    ry += look * w
                    rz += 22f * w
                }
            }
        }

        val landHandDip = state.landingSpring.sample(pt) * 0.008f
        dy -= landHandDip.coerceIn(0f, 0.08f)

        val highFallW = (state.prevHighFallWeight + (state.highFallWeight - state.prevHighFallWeight) * pt).coerceIn(0f, 1f)
        if (highFallW > 0.01f) {
            val flail = sin(timeSec * 22f)
            val shake = cos(timeSec * 27f)
            dx += (-0.08f * sign + flail * 0.055f) * highFallW
            dy += (0.20f + shake * 0.055f) * highFallW
            dz -= 0.14f * highFallW
            rx += (26f + shake * 14f) * highFallW
            rz += (18f * sign + flail * 22f) * highFallW
        }

        ps.translate(dx.toDouble(), dy.toDouble(), dz.toDouble())
        ps.mulPose(Quat4f.fromEulerDeg(rx, ry, rz).toJoml())
    }
}