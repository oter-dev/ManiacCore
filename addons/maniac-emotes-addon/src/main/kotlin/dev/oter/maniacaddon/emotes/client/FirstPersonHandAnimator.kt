package dev.oter.maniacaddon.emotes.client

import dev.oter.maniacaddon.emotes.physics.BiomechanicalSolver
import dev.oter.maniaccore.common.utils.math.Quatf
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

        // Читаем плавные frame-rate значения напрямую (без 20Hz-рассинхрона)
        val walkPhase = bio.gaitPhase
        val speed = bio.speedSmooth
        val walkW = bio.walkBlend
        val sprintW = bio.sprintBlend
        val loadW = bio.loadNormalized
        val fatigueW = bio.staminaController.sampleFatigue(pt)
        val ceilingDuck = bio.ceilingDuckSpring.value
        val wallBias = bio.wallAvoidRollSpring.value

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
        val slideW = bio.slideCrouchWeight
        val rollW = bio.landingRollWeight

        val yawLag = (state.cameraYawSpring.sample(pt) + bio.torsoYawLag.sample(pt) * 0.25f).coerceIn(-28f, 28f)
        val pitchLag = (state.cameraPitchSpring.sample(pt) + bio.torsoPitchInertia.sample(pt) * 0.25f).coerceIn(-22f, 22f)

        val breath = sin(timeSec * bio.profile.breathFreq) * (0.011f + fatigueW * 0.024f + loadW * 0.008f)
        val stepSin = sin(walkPhase)
        val stepBob = stepSin * (speed * 0.15f).coerceIn(0f, 0.052f)

        val ps = event.poseStack
        val isMain = event.hand == InteractionHand.MAIN_HAND
        val sign = if (isMain) 1f else -1f

        var dx = -yawLag * 0.0034f + sign * stepBob * 0.45f
        var dy = breath + pitchLag * 0.0028f - abs(stepBob) * 0.38f - loadW * 0.032f - ceilingDuck * 0.045f
        var dz = -sprintW * 0.035f
        var rx = pitchLag * 0.45f - loadW * 4.5f - ceilingDuck * 6.0f
        var ry = yawLag * 0.55f
        var rz = -wallBias * 6.0f

        // Боевой/спортивный наклон оружия при спринте (живое движение вместо статичной руки)
        if (sprintW > 0.01f && isMain && !event.itemStack.isEmpty) {
            dx -= 0.065f * sprintW
            dy -= 0.035f * sprintW
            rx -= 14f * sprintW
            ry += 22f * sprintW
            rz += 16f * sprintW
        }

        // Лёгкое подтягивание руки к стене при проходе в узком коридоре
        val wallProx = if (isMain) (wallBias.coerceAtLeast(0f)) else ((-wallBias).coerceAtLeast(0f))
        if (wallProx > 0.05f && braceW < 0.25f) {
            dx -= 0.04f * sign * wallProx
            dy += 0.05f * wallProx
            rx += 12f * wallProx
            rz += 10f * sign * wallProx
        }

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

        // Дрожь при усталости / холоде / панике
        val shakePower = (fatigueW + bio.coldWetWeight * 0.45f).coerceIn(0f, 1.2f)
        if (shakePower > 0.02f) {
            val trX = bio.tremor.sampleX(pt); val trY = bio.tremor.sampleY(pt); val trZ = bio.tremor.sampleZ(pt)
            dx += trY * 0.0022f * shakePower; dy += trX * 0.0022f * shakePower
            rx += (trX * 0.65f + sin(timeSec * 44f) * 1.4f) * shakePower
            ry += trY * 0.55f * shakePower
            rz += (trZ * 0.75f + cos(timeSec * 52f) * 1.2f * sign) * shakePower
        }

        // Упор / толкание / перелезание
        if (braceW > 0.01f) {
            val activeBrace = braceW * (if (!isMain) (1f - lazyW * 0.78f) else 1f)
            val impactTotal = stage1Wrist * 0.45f + stage2Elbow * 0.55f
            val pushPulse = pushW * sin(pushPhase * 2.2f) * 0.032f
            val vaultPushDown = vaultW * sin(vaultPhase * Math.PI.toFloat()) * 0.16f
            dx += (-0.12f * sign - abdW * 0.04f * sign) * activeBrace
            dy += (0.11f - impactTotal * 0.016f - collapseW * 0.24f - vaultPushDown) * activeBrace
            dz += (-0.25f + impactTotal * 0.025f - pushPulse) * activeBrace
            rx += (30f - impactTotal * 5.5f - collapseW * 44f - vaultW * 24f) * activeBrace
            ry += (-16f * sign) * activeBrace
            rz += (20f * sign + abdW * 8f * sign + collapseW * 24f * sign) * activeBrace
        }

        val emoteId = state.activeEmoteId
        val w = (state.prevEmoteFadeInWeight + (state.emoteFadeInWeight - state.prevEmoteFadeInWeight) * pt).coerceIn(0f, 1f)
        val t = state.emoteElapsedSec + pt * 0.05f
        if (emoteId != null && w > 0.001f) {
            when (emoteId) {
                "greet" -> if (isMain) {
                    val wave = exp(-1.15f * t) * sin(t * 12.5f) * 24f
                    dx -= 0.12f * w; dy += 0.16f * w; dz -= 0.14f * w; rx += 18f * w; ry += 12f * w; rz += (16f + wave) * w
                }
                "panic" -> {
                    dx += (-0.10f * sign * w) + sin(t * 36f) * 0.04f * w; dy += 0.12f * w + cos(t * 28f) * 0.035f * w
                    dz -= 0.16f * w; rx += (22f + sin(t * 42f) * 8f) * w; rz += (14f * sign + cos(t * 34f) * 10f) * w
                }
                "point" -> if (isMain) {
                    dx -= 0.14f * w; dy += 0.08f * w; dz -= 0.24f * w; rx -= 14f * w; ry += 16f * w
                }
                "survey" -> if (isMain) {
                    dx -= 0.16f * w; dy += 0.18f * w; dz -= 0.12f * w; rx += 12f * w; ry += sin(t * 1.8f) * 14f * w; rz += 22f * w
                }
                "catch_breath" -> {
                    dy -= 0.14f * w + sin(t * 6.5f) * 0.025f * w; dz -= 0.08f * w; rx -= 18f * w
                }
                "tense_check" -> {
                    dx -= 0.07f * sign * w; dy += 0.05f * w; dz -= 0.10f * w; rx += 14f * w
                }
            }
        }

        val landHandDip = (state.landingSpring.sample(pt) * 0.008f + bio.pelvisImpactSink.sample(pt) * 0.014f).coerceIn(0f, 0.10f)
        dy -= landHandDip

        val highFallW = bio.highFallBlend
        if (highFallW > 0.01f) {
            val flail = sin(timeSec * 22f); val shake = cos(timeSec * 27f)
            dx += (-0.08f * sign + flail * 0.055f) * highFallW
            dy += (0.20f + shake * 0.055f) * highFallW
            dz -= 0.14f * highFallW
            rx += (26f + shake * 14f) * highFallW
            rz += (18f * sign + flail * 22f) * highFallW
        }

        ps.translate(dx.toDouble(), dy.toDouble(), dz.toDouble())
        ps.mulPose(Quatf.fromEulerDeg(rx, ry, rz).toJoml())
        @Suppress("UNUSED_VARIABLE") val u = walkW
    }
}