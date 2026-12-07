package dev.oter.maniacaddon.emotes.physics

import dev.oter.maniacaddon.emotes.client.AnimationStateManager
import dev.oter.maniacaddon.emotes.client.OterAnimationEditorScreen
import dev.oter.maniacaddon.emotes.content.OterAnimations
import dev.oter.maniacaddon.emotes.engine.AnimationPipeline
import dev.oter.maniacaddon.emotes.math.DEG_TO_RAD
import dev.oter.maniacaddon.emotes.math.Quat4f
import dev.oter.maniacaddon.emotes.math.Vec3f
import dev.oter.maniacaddon.emotes.rig.BoneId
import dev.oter.maniaccore.animation.ThirdPersonPartPose
import dev.oter.maniaccore.animation.ThirdPersonPoseSnapshot
import net.minecraft.client.Minecraft
import net.minecraft.world.entity.player.Player
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

object BiomechanicalSolver {

    private val bioStates = ConcurrentHashMap<UUID, BiomechanicalState>()
    private val ikTempL = FloatArray(2)
    private val ikTempR = FloatArray(2)

    fun get(uuid: UUID): BiomechanicalState = bioStates.computeIfAbsent(uuid) { BiomechanicalState() }

    fun stepPlayer(player: Player) {
        val bio = get(player.uuid)
        val anim = AnimationStateManager.getOrCreate(player.uuid)

        val vx = (player.x - player.xo).toFloat()
        val vy = (player.y - player.yo).toFloat()
        val vz = (player.z - player.zo).toFloat()

        // Прогнозируем положение стоп в текущей фазе шага для точного сканирования рельефа
        val strideAmp = (bio.speedSmooth * 3.8f).coerceIn(0f, 1f) * 0.28f
        val fwdL = -sin(bio.gaitPhase) * strideAmp
        val fwdR = sin(bio.gaitPhase) * strideAmp

        val liftL = TerrainFootSolver.sampleFootGroundOffsetBlocks(player, isLeftFoot = true, strideForwardBlocks = fwdL)
        val liftR = TerrainFootSolver.sampleFootGroundOffsetBlocks(player, isLeftFoot = false, strideForwardBlocks = fwdR)

        bio.stepPhysics(
            vxWorld = vx,
            vyWorld = vy,
            vzWorld = vz,
            bodyYawDeg = player.yBodyRot,
            headPitchDeg = player.xRot,
            onGround = player.onGround(),
            isSprinting = player.isSprinting,
            isSneaking = player.isShiftKeyDown,
            healthRatio = (player.health / player.maxHealth.coerceAtLeast(1f)).coerceIn(0f, 1f),
            panicActive = anim.activeEmoteId == "panic",
            terrainL = liftL,
            terrainR = liftR
        )
    }

    /**
     * Вычисляет финальную позу в 4D-кватернионах с ИК по рельефу, инерцией и блендингом эмоций.
     */
    fun buildThirdPersonPose(uuid: UUID, partialTick: Float): ThirdPersonPoseSnapshot {
        val editor = OterAnimationEditorScreen.activeEditor
        if (editor != null && uuid == Minecraft.getInstance().player?.uuid) {
            return snapshotFromStaticPose(editor.evaluateCurrentPose())
        }

        val bio = get(uuid)
        val anim = AnimationStateManager.getOrCreate(uuid)
        val pt = partialTick.coerceIn(0f, 1f)
        val soa = bio.soaBuffer
        soa.resetIdentity()

        val speed = lerp(bio.prevSpeedSmooth, bio.speedSmooth, pt)
        val sprintW = lerp(bio.prevSprintBlend, bio.sprintBlend, pt)
        val sneakW = lerp(bio.prevSneakBlend, bio.sneakBlend, pt)
        val highFallW = lerp(bio.prevHighFallBlend, bio.highFallBlend, pt)
        val walkW = (speed * 4.8f).coerceIn(0f, 1f)
        val idleW = (1f - walkW) * (1f - highFallW)
        val timeSec = (anim.prevTickCount + (anim.tickCount - anim.prevTickCount) * pt) * 0.05f
        val phase = lerp(bio.prevGaitPhase, bio.gaitPhase, pt)

        // 1. Вторичные инерционные силы и хаотический тремор Лоренца
        val pitchRecoil = bio.torsoPitchRecoil.sample(pt).coerceIn(-18f, 18f)
        val rollRecoil = bio.torsoRollRecoil.sample(pt).coerceIn(-14f, 14f)
        val yawLag = bio.torsoYawLag.sample(pt).coerceIn(-22f, 22f)
        val armLag = bio.armSwingLag.sample(pt).coerceIn(-24f, 24f)
        val impactSink = bio.pelvisImpactSink.sample(pt).coerceIn(0f, 6.5f)
        val trX = bio.tremor.sampleX(pt); val trY = bio.tremor.sampleY(pt); val trZ = bio.tremor.sampleZ(pt)

        // 2. Террейн-адаптивная ИК ног (ступеньки, полублоки, склоны)
        val liftLPx = lerp(bio.prevGroundLiftL, bio.groundLiftL, pt) * 16f
        val liftRPx = lerp(bio.prevGroundLiftR, bio.groundLiftR, pt) * 16f
        val minLiftPx = min(liftLPx, liftRPx)

        // Таз опускается к нижней опоре + амортизация приземления + компенсация -2px на приседе
        val sneakCompPx = if (anim.currMotion.isSneaking) -2.0f else 0f
        val strideClearL = max(0f, -cos(phase)) * (1.8f + 2.2f * sprintW) * walkW
        val strideClearR = max(0f, cos(phase)) * (1.8f + 2.2f * sprintW) * walkW
        val idleShift = sin(timeSec * 0.65f) * 0.35f * idleW

        val pelvisDropPx = (-minLiftPx).coerceIn(-1.5f, 4.8f) + impactSink + sneakW * 1.4f +
                (-abs(sin(phase)) * (0.45f + 0.65f * sprintW) * walkW)
        val waistY = 12f + pelvisDropPx + sneakCompPx

        // Целевые точки стоп для аналитической 2-костной ИК
        val stridePx = (3.4f + 2.6f * sprintW) * (1f - 0.3f * sneakW) * walkW * (1f - highFallW)
        val fwdFootL = -sin(phase) * stridePx + (if (idleW > 0.3f) 0.4f * idleW else 0f)
        val fwdFootR = sin(phase) * stridePx - (if (idleW > 0.3f) 0.4f * idleW else 0f)

        val downFootL = (11.88f - (liftLPx - minLiftPx) - strideClearL - impactSink * 0.7f - sneakW * 1.3f).coerceIn(5.2f, 11.96f)
        val downFootR = (11.88f - (liftRPx - minLiftPx) - strideClearR - impactSink * 0.7f - sneakW * 1.3f).coerceIn(5.2f, 11.96f)

        TerrainFootSolver.solveLegIK(downFootL, fwdFootL, ikTempL)
        TerrainFootSolver.solveLegIK(downFootR, fwdFootR, ikTempR)

        // 3. Сборка иерархии SoA в чистых кватернионах
        val pelvisYaw = sin(phase) * (5f + 6f * sprintW) * walkW
        val pelvisRoll = cos(phase) * (2.0f + 1.4f * sprintW) * walkW
        soa.setEulerDeg(BoneId.PELVIS, 0f, pelvisYaw, pelvisRoll)

        val torsoPitch = sneakW * 18f + sprintW * 9f + pitchRecoil * 0.7f + trX * 0.3f - highFallW * 14f
        val torsoYaw = -pelvisYaw * 0.65f + yawLag * 0.35f + trY * 0.2f
        val torsoRoll = -pelvisRoll * 0.45f + rollRecoil * 0.4f + sin(timeSec * 22f) * 6f * highFallW
        soa.setEulerDeg(BoneId.TORSO, torsoPitch, torsoYaw, torsoRoll)

        val headPitch = lerp(anim.prevMotion.headPitchDeg, anim.currMotion.headPitchDeg, pt)
        val headYaw = lerp(anim.prevMotion.headYawRelDeg, anim.currMotion.headYawRelDeg, pt)
        // Вестибулярная стабилизация взгляда + реакция на страх
        soa.setEulerDeg(
            BoneId.HEAD,
            headPitch - torsoPitch * 0.80f + highFallW * 30f + trX * 0.4f,
            headYaw - torsoYaw * 0.70f + trY * 0.45f,
            -torsoRoll * 0.85f + trZ * 0.25f
        )

        // Руки: фазовый захлёст + инерция массы + паника при высотном падении
        val armPhase = sin(phase - 0.38f)
        val armAmp = (24f + 26f * sprintW) * (1f - 0.35f * sneakW) * walkW * (1f - highFallW)
        val elbowBase = -10f - 46f * sprintW - 14f * sneakW
        val flailA = sin(timeSec * 22f); val flailB = cos(timeSec * 26f)

        soa.setEulerDeg(
            BoneId.RIGHT_UPPER_ARM,
            -armPhase * armAmp + armLag * 0.55f + trX * 0.5f + highFallW * (-132f + flailA * 28f),
            yawLag * 0.3f + highFallW * (-12f + flailB * 14f),
            4.5f + sneakW * 4f + trZ * 0.4f + highFallW * (34f + flailB * 18f)
        )
        soa.setEulerDeg(
            BoneId.RIGHT_FOREARM,
            (elbowBase - max(0f, -armPhase) * 24f * walkW + armLag * 0.4f).coerceIn(-135f, -3f) * (1f - highFallW) +
                    highFallW * (-46f + flailB * 34f),
            0f, 0f
        )
        soa.setEulerDeg(
            BoneId.LEFT_UPPER_ARM,
            armPhase * armAmp + armLag * 0.55f - trX * 0.5f + highFallW * (-128f - flailA * 28f),
            yawLag * 0.3f + highFallW * (12f - flailB * 14f),
            -4.5f - sneakW * 4f - trZ * 0.4f + highFallW * (-34f - flailB * 18f)
        )
        soa.setEulerDeg(
            BoneId.LEFT_FOREARM,
            (elbowBase - max(0f, armPhase) * 24f * walkW + armLag * 0.4f).coerceIn(-135f, -3f) * (1f - highFallW) +
                    highFallW * (-46f - flailB * 34f),
            0f, 0f
        )

        // Ноги: чистые углы из аналитической ИК + велосипедный перебор при падении с высоты
        val fallLeg = sin(timeSec * 17f) * highFallW
        soa.setEulerDeg(
            BoneId.RIGHT_THIGH,
            (ikTempR[0] / DEG_TO_RAD) * (1f - highFallW) + fallLeg * 34f - highFallW * 10f,
            0f, 1.5f + sneakW * 2.5f + highFallW * 8f
        )
        soa.setEulerDeg(
            BoneId.RIGHT_SHIN,
            (ikTempR[1] / DEG_TO_RAD) * (1f - highFallW) + highFallW * (44f + cos(timeSec * 17f) * 30f),
            0f, 0f
        )
        soa.setEulerDeg(
            BoneId.LEFT_THIGH,
            (ikTempL[0] / DEG_TO_RAD) * (1f - highFallW) - fallLeg * 34f - highFallW * 10f,
            0f, -1.5f - sneakW * 2.5f - highFallW * 8f
        )
        soa.setEulerDeg(
            BoneId.LEFT_SHIN,
            (ikTempL[1] / DEG_TO_RAD) * (1f - highFallW) + highFallW * (44f - cos(timeSec * 17f) * 30f),
            0f, 0f
        )

        // 4. Смешивание с ключевыми/процедурными эмоциями через чистый Quaternion SLERP
        val emoteId = anim.activeEmoteId
        val emoteW = lerp(anim.prevEmoteFadeInWeight, anim.emoteFadeInWeight, pt)
        if (emoteId != null && emoteW > 0.001f) {
            val emotePose = AnimationPipeline.evaluatePose(anim, pt) { id -> OterAnimations.clips[id] }
            for (b in BoneId.entries) {
                val tr = emotePose[b] ?: continue
                if (b == BoneId.RIGHT_UPPER_ARM || b == BoneId.RIGHT_FOREARM ||
                    b == BoneId.LEFT_UPPER_ARM || b == BoneId.LEFT_FOREARM ||
                    b == BoneId.TORSO || b == BoneId.HEAD
                ) {
                    soa.slerpBoneTo(b, tr.toQuat(), emoteW)
                }
            }
        }

        // 5. Мировая сборка вокруг поясничного шарнира для PlayerModelMixin
        val waistPos = Vec3f(idleShift, waistY, 0f)
        val qPelvis = soa.getQuat(BoneId.PELVIS)
        val qTorsoWorld = (qPelvis * soa.getQuat(BoneId.TORSO)).normalized()

        val neckPos = waistPos + qTorsoWorld.rotateVec(Vec3f(0f, -12f, 0f))
        val rShoulderPos = waistPos + qTorsoWorld.rotateVec(Vec3f(-5f, -10f, 0f))
        val lShoulderPos = waistPos + qTorsoWorld.rotateVec(Vec3f(5f, -10f, 0f))
        val rHipPos = waistPos + qPelvis.rotateVec(Vec3f(-1.9f, 0f, 0f))
        val lHipPos = waistPos + qPelvis.rotateVec(Vec3f(1.9f, 0f, 0f))

        return ThirdPersonPoseSnapshot(
            body = part(neckPos, qTorsoWorld),
            head = part(neckPos, (qTorsoWorld * soa.getQuat(BoneId.HEAD)).normalized()),
            rightUpperArm = part(rShoulderPos, (qTorsoWorld * soa.getQuat(BoneId.RIGHT_UPPER_ARM)).normalized()),
            rightForearm = part(Vec3f(0f, 4f, -0.5f), soa.getQuat(BoneId.RIGHT_FOREARM)),
            leftUpperArm = part(lShoulderPos, (qTorsoWorld * soa.getQuat(BoneId.LEFT_UPPER_ARM)).normalized()),
            leftForearm = part(Vec3f(0f, 4f, -0.5f), soa.getQuat(BoneId.LEFT_FOREARM)),
            rightThigh = part(rHipPos, (qPelvis * soa.getQuat(BoneId.RIGHT_THIGH)).normalized()),
            rightShin = part(Vec3f(0f, 6f, 0.5f), soa.getQuat(BoneId.RIGHT_SHIN)),
            leftThigh = part(lHipPos, (qPelvis * soa.getQuat(BoneId.LEFT_THIGH)).normalized()),
            leftShin = part(Vec3f(0f, 6f, 0.5f), soa.getQuat(BoneId.LEFT_SHIN))
        )
    }

    private fun snapshotFromStaticPose(pose: Map<BoneId, dev.oter.maniacaddon.emotes.math.BoneTransform>): ThirdPersonPoseSnapshot {
        val pelvis = pose[BoneId.PELVIS] ?: dev.oter.maniacaddon.emotes.math.BoneTransform.IDENTITY
        val torso = pose[BoneId.TORSO] ?: dev.oter.maniacaddon.emotes.math.BoneTransform.IDENTITY
        val head = pose[BoneId.HEAD] ?: dev.oter.maniacaddon.emotes.math.BoneTransform.IDENTITY
        val rUpper = pose[BoneId.RIGHT_UPPER_ARM] ?: dev.oter.maniacaddon.emotes.math.BoneTransform.IDENTITY
        val rFore = pose[BoneId.RIGHT_FOREARM] ?: dev.oter.maniacaddon.emotes.math.BoneTransform.IDENTITY
        val lUpper = pose[BoneId.LEFT_UPPER_ARM] ?: dev.oter.maniacaddon.emotes.math.BoneTransform.IDENTITY
        val lFore = pose[BoneId.LEFT_FOREARM] ?: dev.oter.maniacaddon.emotes.math.BoneTransform.IDENTITY
        val rThigh = pose[BoneId.RIGHT_THIGH] ?: dev.oter.maniacaddon.emotes.math.BoneTransform.IDENTITY
        val rShin = pose[BoneId.RIGHT_SHIN] ?: dev.oter.maniacaddon.emotes.math.BoneTransform.IDENTITY
        val lThigh = pose[BoneId.LEFT_THIGH] ?: dev.oter.maniacaddon.emotes.math.BoneTransform.IDENTITY
        val lShin = pose[BoneId.LEFT_SHIN] ?: dev.oter.maniacaddon.emotes.math.BoneTransform.IDENTITY

        val waistPos = Vec3f(pelvis.offsetPx.x, 12f + pelvis.offsetPx.y, pelvis.offsetPx.z)
        val qPelvis = pelvis.toQuat()
        val qTorsoWorld = (qPelvis * torso.toQuat()).normalized()
        val neckPos = waistPos + qTorsoWorld.rotateVec(Vec3f(0f, -12f, 0f))
        val rShoulderPos = waistPos + qTorsoWorld.rotateVec(Vec3f(-5f, -10f, 0f))
        val lShoulderPos = waistPos + qTorsoWorld.rotateVec(Vec3f(5f, -10f, 0f))
        val rHipPos = waistPos + qPelvis.rotateVec(Vec3f(-1.9f, 0f, 0f))
        val lHipPos = waistPos + qPelvis.rotateVec(Vec3f(1.9f, 0f, 0f))

        return ThirdPersonPoseSnapshot(
            body = part(neckPos, qTorsoWorld, torso.scale),
            head = part(neckPos, (qTorsoWorld * head.toQuat()).normalized(), head.scale),
            rightUpperArm = part(rShoulderPos, (qTorsoWorld * rUpper.toQuat()).normalized(), rUpper.scale),
            rightForearm = part(Vec3f(0f, 4f, -0.5f), rFore.toQuat(), rFore.scale),
            leftUpperArm = part(lShoulderPos, (qTorsoWorld * lUpper.toQuat()).normalized(), lUpper.scale),
            leftForearm = part(Vec3f(0f, 4f, -0.5f), lFore.toQuat(), lFore.scale),
            rightThigh = part(rHipPos, (qPelvis * rThigh.toQuat()).normalized(), rThigh.scale),
            rightShin = part(Vec3f(0f, 6f, 0.5f), rShin.toQuat(), rShin.scale),
            leftThigh = part(lHipPos, (qPelvis * lThigh.toQuat()).normalized(), lThigh.scale),
            leftShin = part(Vec3f(0f, 6f, 0.5f), lShin.toQuat(), lShin.scale)
        )
    }

    private fun part(posPx: Vec3f, q: Quat4f, scale: Vec3f = Vec3f.ONE): ThirdPersonPartPose {
        val e = q.toEulerZYXRad()
        return ThirdPersonPartPose(posPx.x, posPx.y, posPx.z, e.x, e.y, e.z, scale.x, scale.y, scale.z)
    }

    private fun lerp(a: Float, b: Float, t: Float) = a + (b - a) * t
}