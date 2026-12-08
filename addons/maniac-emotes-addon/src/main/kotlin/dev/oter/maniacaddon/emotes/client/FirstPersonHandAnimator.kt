package dev.oter.maniacaddon.emotes.client

import dev.oter.maniaccore.common.utils.math.Quatf
import dev.oter.maniacaddon.emotes.physics.BiomechanicalSolver
import net.minecraft.client.Minecraft
import net.minecraft.world.InteractionHand
import net.neoforged.neoforge.client.event.RenderHandEvent
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin

object FirstPersonHandAnimator {

    fun onRenderHand(event: RenderHandEvent) {
        val mc = Minecraft.getInstance()
        val player = mc.player ?: return
        val state = AnimationStateManager.getOrCreate(player.uuid)
        val bio = BiomechanicalSolver.get(player.uuid)

        val pt = event.partialTick.coerceIn(0f, 1f)
        val timeSec = (state.prevTickCount + (state.tickCount - state.prevTickCount) * pt) * 0.05f
        val walkPhase = bio.prevGaitPhase + (bio.gaitPhase - bio.prevGaitPhase) * pt
        val speed = bio.prevSpeedSmooth + (bio.speedSmooth - bio.prevSpeedSmooth) * pt

        val loadW = bio.prevLoadNormalized + (bio.loadNormalized - bio.prevLoadNormalized) * pt
        val fatigueW = bio.staminaController.sampleFatigue(pt)
        val braceW = bio.bracingSolver.sampleBraceWeight(pt)
        val abdW = bio.bracingSolver.sampleAbductionWeight(pt)
        val pushW = bio.bracingSolver.sampleActivePushWeight(pt)
        val pushPhase = bio.bracingSolver.samplePushPhase(pt)
        val lazyW = bio.bracingSolver.sampleLazyLeanWeight(pt)
        val vaultW = bio.bracingSolver.sampleVaultWeight(pt)
        val vaultPhase = bio.bracingSolver.sampleVaultPhase(pt)
        val collapseW = bio.bracingSolver.sampleCollapseWeight(pt)
        val stage1Wrist = bio.bracingSolver.stage1WristSpring.sample(pt).coerceIn(-0.8f, 1.8f)
        val stage2Elbow = bio.bracingSolver.stage2ElbowSpring.sample(pt).coerceIn(-1.2f, 3.6f)
        val slideW = bio.prevSlideCrouchWeight + (bio.slideCrouchWeight - bio.prevSlideCrouchWeight) * pt
        val rollW = bio.prevLandingRollWeight + (bio.landingRollWeight - bio.prevLandingRollWeight) * pt

        val yawLag = (state.cameraYawSpring.sample(pt) + bio.torsoYawLag.sample(pt) * 0.25f).coerceIn(-28f, 28f)
        val pitchLag = (state.cameraPitchSpring.sample(pt) + bio.torsoPitchInertia.sample(pt) * 0.25f).coerceIn(-22f, 22f)

        val breathFreq = 2.2f + fatigueW * 5.0f + loadW * 1.3f + pushW * 2.0f
        val breath = sin(timeSec * breathFreq) * (0.011f + fatigueW * 0.024f + loadW * 0.008f)
        val stepBob = sin(walkPhase) * (speed * 0.14f).coerceIn(0f, 0.048f)

        val ps = event.poseStack
        val isMain = event.hand == InteractionHand.MAIN_HAND
        val sign = if (isMain) 1f else -1f

        val emoteId = state.activeEmoteId
        val w = (state.prevEmoteFadeInWeight + (state.emoteFadeInWeight - state.prevEmoteFadeInWeight) * pt).coerceIn(0f, 1f)
        val t = state.emoteElapsedSec + pt * 0.05f

        var dx = -yawLag * 0.0032f + sign * stepBob * 0.4f
        var dy = breath + pitchLag * 0.0026f - abs(stepBob) * 0.35f - loadW * 0.032f
        var dz = 0f
        var rx = pitchLag * 0.45f - loadW * 4.5f
        var ry = yawLag * 0.55f
        var rz = 0f

        if (slideW > 0.01f) {
            dx += 0.09f * sign * slideW; dy -= 0.08f * slideW; dz -= 0.10f * slideW
            rx -= 12f * slideW; rz += 18f * sign * slideW
        }
        if (rollW > 0.01f) {
            dy -= 0.14f * rollW; rz += 26f * bio.landingRollSide * rollW; rx -= 22f * rollW
        }

        val hPitch = if (isMain) bio.hitMatrix.rightArmSnapPitch.sample(pt) else bio.hitMatrix.leftArmSnapPitch.sample(pt)
        val hRoll = if (isMain) bio.hitMatrix.rightArmSnapRoll.sample(pt) else bio.hitMatrix.leftArmSnapRoll.sample(pt)
        val hTwist = bio.hitMatrix.spineTwistImpulse.sample(pt)
        dx += hRoll * 0.0028f; dy -= abs(hPitch) * 0.0018f
        rx += hPitch * 0.55f; ry += hTwist * 0.45f; rz += hRoll * 0.50f

        if (fatigueW > 0.01f) {
            val trX = bio.tremor.sampleX(pt)
            val trY = bio.tremor.sampleY(pt)
            val trZ = bio.tremor.sampleZ(pt)
            dx += trY * 0.0022f * fatigueW
            dy += trX * 0.0022f * fatigueW
            rx += (trX * 0.65f + sin(timeSec * 44f) * 1.4f) * fatigueW
            ry += trY * 0.55f * fatigueW
            rz += (trZ * 0.75f + cos(timeSec * 52f) * 1.2f * sign) * fatigueW
        }

        // Упор в стену + Активное толкание (W) + Ленивая опора (левая рука опускается) + Vaulting
        if (braceW > 0.01f) {
            val handMask = if (!isMain) (1f - lazyW * 0.78f) else 1f
            val activeBrace = braceW * handMask
            val impactTotal = stage1Wrist * 0.45f + stage2Elbow * 0.55f
            val pushPulse = pushW * sin(pushPhase * 2.2f) * 0.032f
            val vaultPushDown = vaultW * sin(vaultPhase * Math.PI.toFloat()) * 0.16f

            val wallZ = (-0.25f + impactTotal * 0.025f - pushPulse) * activeBrace
            val collapseDip = collapseW * 0.24f
            dx += (-0.12f * sign - abdW * 0.04f * sign) * activeBrace
            dy += (0.11f - impactTotal * 0.016f - collapseDip - vaultPushDown) * activeBrace
            dz += wallZ
            rx += (30f - impactTotal * 5.5f - collapseW * 44f - vaultW * 24f) * activeBrace
            ry += (-16f * sign) * activeBrace
            rz += (20f * sign + abdW * 8f * sign + collapseW * 24f * sign) * activeBrace
        }

        if (emoteId != null && w > 0.001f) {
            when (emoteId) {
                "greet" -> if (isMain) {
                    val wave = exp(-1.15f * t) * sin(t * 12.5f) * 24f
                    dx -= 0.12f * w; dy += 0.16f * w; dz -= 0.14f * w
                    rx += 18f * w; ry += 12f * w; rz += (16f + wave) * w
                }
                "panic" -> {
                    val jx = sin(t * 36f) * 0.04f * w
                    val jy = cos(t * 28f) * 0.035f * w
                    dx += (-0.10f * sign * w) + jx; dy += 0.12f * w + jy; dz -= 0.16f * w
                    rx += (22f + sin(t * 42f) * 8f) * w
                    rz += (14f * sign + cos(t * 34f) * 10f) * w
                }
                "point" -> if (isMain) {
                    dx -= 0.14f * w; dy += 0.08f * w; dz -= 0.24f * w
                    rx -= 14f * w; ry += 16f * w
                }
                "survey" -> if (isMain) {
                    val look = sin(t * 1.8f) * 14f
                    dx -= 0.16f * w; dy += 0.18f * w; dz -= 0.12f * w
                    rx += 12f * w; ry += look * w; rz += 22f * w
                }
                "catch_breath" -> {
                    val pant = sin(t * 6.5f) * 0.025f * w
                    dy -= 0.14f * w + pant; dz -= 0.08f * w; rx -= 18f * w
                }
                "tense_check" -> {
                    dx -= 0.07f * sign * w; dy += 0.05f * w; dz -= 0.10f * w; rx += 14f * w
                }
            }
        }

        val landHandDip = (state.landingSpring.sample(pt) * 0.008f + bio.pelvisImpactSink.sample(pt) * 0.014f).coerceIn(0f, 0.10f)
        dy -= landHandDip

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
        ps.mulPose(Quatf.fromEulerDeg(rx, ry, rz).toJoml())
    }
}