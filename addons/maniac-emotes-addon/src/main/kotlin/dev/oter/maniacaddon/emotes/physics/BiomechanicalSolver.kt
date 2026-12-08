package dev.oter.maniacaddon.emotes.physics

import dev.oter.maniacaddon.emotes.client.AnimationStateManager
import dev.oter.maniacaddon.emotes.client.OterAnimationEditorScreen
import dev.oter.maniacaddon.emotes.content.OterAnimations
import dev.oter.maniacaddon.emotes.engine.AnimationPipeline
import dev.oter.maniacaddon.emotes.math.BoneTransform
import dev.oter.maniacaddon.emotes.rig.BoneId
import dev.oter.maniaccore.animation.ThirdPersonPartPose
import dev.oter.maniaccore.animation.ThirdPersonPoseSnapshot
import dev.oter.maniaccore.common.utils.math.DEG_TO_RAD
import dev.oter.maniaccore.common.utils.math.LimbHitboxRig
import dev.oter.maniaccore.common.utils.math.Quatf
import dev.oter.maniaccore.common.utils.math.RAD_TO_DEG
import dev.oter.maniaccore.common.utils.math.Vec3f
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
    private val previewIkL = FloatArray(2)
    private val previewIkR = FloatArray(2)

    fun get(uuid: UUID): BiomechanicalState = bioStates.computeIfAbsent(uuid) { BiomechanicalState() }

    fun pruneMissing(activeUuids: Set<UUID>) {
        bioStates.keys.removeIf { it !in activeUuids }
    }

    fun clearAll() {
        bioStates.clear()
    }

    fun stepPlayer(player: Player) {
        val bio = get(player.uuid)
        val anim = AnimationStateManager.getOrCreate(player.uuid)
        bio.stepPhysics(player, panicEmoteActive = anim.activeEmoteId == "panic")
    }

    fun buildThirdPersonPose(uuid: UUID, partialTick: Float): ThirdPersonPoseSnapshot {
        val editor = OterAnimationEditorScreen.activeEditor
        val mc = Minecraft.getInstance()
        if (editor != null && uuid == mc.player?.uuid) {
            return if (editor.previewBiomechanics) {
                buildEditorBiomechanicalPreview(editor, partialTick)
            } else {
                snapshotFromStaticPose(editor.evaluateCurrentPose())
            }
        }

        val bio = get(uuid)
        val anim = AnimationStateManager.getOrCreate(uuid)
        val pt = partialTick.coerceIn(0f, 1f)
        val soa = bio.soaBuffer
        soa.resetIdentity()

        val px = lerp(bio.prevPosX, bio.currPosX, pt)
        val py = lerp(bio.prevPosY, bio.currPosY, pt)
        val pz = lerp(bio.prevPosZ, bio.currPosZ, pt)
        val bodyYawDeg = lerpAngleDeg(bio.prevYawDeg, bio.currYawDeg, pt)
        val anchoredYawDeg = lerpAngleDeg(bio.prevAnchoredPelvisYaw, bio.anchoredPelvisYaw, pt)
        val pelvisLockOffsetDeg = wrapDeg(anchoredYawDeg - bodyYawDeg).coerceIn(-68f, 68f)

        val yawRad = bodyYawDeg * DEG_TO_RAD
        val fwdX = -sin(yawRad); val fwdZ = cos(yawRad)
        val leftX = cos(yawRad); val leftZ = sin(yawRad)

        val speed = lerp(bio.prevSpeedSmooth, bio.speedSmooth, pt)
        val sprintW = lerp(bio.prevSprintBlend, bio.sprintBlend, pt)
        val sneakW = lerp(bio.prevSneakBlend, bio.sneakBlend, pt)
        val airW = lerp(bio.prevAirBlend, bio.airBlend, pt)
        val vertVel = lerp(bio.prevVertVel, bio.currVertVel, pt)
        val highFallW = lerp(bio.prevHighFallBlend, bio.highFallBlend, pt)
        val loadW = lerp(bio.prevLoadNormalized, bio.loadNormalized, pt)
        val fatigueW = bio.staminaController.sampleFatigue(pt)
        val brakeW = lerp(bio.prevBrakeIntensity, bio.brakeIntensity, pt)
        val braceW = bio.bracingSolver.sampleBraceWeight(pt)
        val pushW = bio.bracingSolver.sampleActivePushWeight(pt)
        val pushPhase = bio.bracingSolver.samplePushPhase(pt)
        val lazyLeanW = bio.bracingSolver.sampleLazyLeanWeight(pt)
        val vaultW = bio.bracingSolver.sampleVaultWeight(pt)
        val vaultPhase = bio.bracingSolver.sampleVaultPhase(pt)
        val slideW = lerp(bio.prevSlideCrouchWeight, bio.slideCrouchWeight, pt)
        val quadSettle = lerp(bio.prevQuadSettleWeight, bio.quadSettleWeight, pt)
        val landingRollW = lerp(bio.prevLandingRollWeight, bio.landingRollWeight, pt)
        val pivotShuffleW = lerp(bio.prevPivotShuffleWeight, bio.pivotShuffleWeight, pt)
        val pivotShufflePhase = lerp(bio.prevPivotShufflePhase, bio.pivotShufflePhase, pt)
        val moveDirFwd = lerp(bio.prevMoveDirFwd, bio.moveDirFwd, pt)
        val moveDirLeft = lerp(bio.prevMoveDirLeft, bio.moveDirLeft, pt)
        val brakeStepW = lerp(bio.prevBrakeStepWeight, bio.brakeStepWeight, pt)
        val maniacScale = if (bio.isManiac) 1f else 0f

        val walkW = (speed * 4.8f).coerceIn(0f, 1f)
        val idleW = (1f - walkW) * (1f - highFallW) * (1f - airW)
        val timeSec = (anim.prevTickCount + (anim.tickCount - anim.prevTickCount) * pt) * 0.05f
        val phase = lerp(bio.prevGaitPhase, bio.gaitPhase, pt)

        val coreOut = CoreRigModule.evaluate(
            soa = soa, pt = pt, timeSec = timeSec, phase = phase,
            walkW = walkW, sprintW = sprintW, sneakW = sneakW,
            airW = airW, vertVel = vertVel, highFallW = highFallW,
            loadW = loadW, fatigueW = fatigueW, brakeW = brakeW, braceW = braceW,
            pushW = pushW, pushPhase = pushPhase, lazyLeanW = lazyLeanW,
            vaultW = vaultW, vaultPhase = vaultPhase,
            slideW = slideW, quadSettle = quadSettle,
            landingRollW = landingRollW, landingRollSide = bio.landingRollSide,
            pelvisWorldLockOffsetDeg = pelvisLockOffsetDeg,
            moveDirFwd = moveDirFwd, moveDirLeft = moveDirLeft,
            maniacScale = maniacScale, bio = bio
        )

        val headPitch = lerp(anim.prevMotion.headPitchDeg, anim.currMotion.headPitchDeg, pt)
        val headYawWorld = lerpAngleDeg(bio.prevHeadYawWorldDeg, bio.currHeadYawWorldDeg, pt)
        val headYawRelToBody = wrapDeg(headYawWorld - bodyYawDeg)
        VestibularHeadModule.evaluate(
            soa = soa, pt = pt, timeSec = timeSec,
            headPitchTarget = headPitch, headYawTarget = headYawRelToBody,
            highFallW = highFallW, fatigueW = fatigueW, landingRollW = landingRollW,
            core = coreOut, bio = bio
        )

        val lowerOut = LowerLimbsRigModule.evaluate(
            soa = soa, pt = pt, timeSec = timeSec, phase = phase,
            walkW = walkW, sprintW = sprintW, sneakW = sneakW,
            airW = airW, vertVel = vertVel, highFallW = highFallW,
            loadW = loadW, fatigueW = fatigueW, brakeW = brakeW,
            slideW = slideW, quadSettle = quadSettle,
            landingRollW = landingRollW, landingRollSide = bio.landingRollSide,
            pivotShuffleW = pivotShuffleW, pivotShufflePhase = pivotShufflePhase,
            pivotShuffleFoot = bio.pivotShuffleFoot, pivotTurnSign = bio.pivotTurnSign,
            moveDirFwd = moveDirFwd, moveDirLeft = moveDirLeft,
            brakeStepW = brakeStepW, brakeStepFootSide = bio.brakeStepFootSide,
            brakeDirFwd = bio.brakeDirFwd, brakeDirLeft = bio.brakeDirLeft,
            maniacScale = maniacScale, isSneakingRaw = anim.currMotion.isSneaking,
            px = px, py = py, pz = pz,
            fwdX = fwdX, fwdZ = fwdZ, leftX = leftX, leftZ = leftZ,
            core = coreOut, bio = bio
        )

        val itemW = lerp(anim.prevItemWeight, anim.itemWeight, pt)
        UpperLimbsRigModule.evaluate(
            soa = soa, pt = pt, timeSec = timeSec, phase = phase,
            walkW = walkW, sprintW = sprintW, sneakW = sneakW,
            airW = airW, vertVel = vertVel, highFallW = highFallW,
            loadW = loadW, fatigueW = fatigueW,
            slideW = slideW, landingRollW = landingRollW, landingRollSide = bio.landingRollSide,
            itemW = itemW, maniacScale = maniacScale,
            waistPos = Vec3f(lowerOut.pelvisShiftX, lowerOut.waistY, coreOut.pelvisOffsetZ),
            px = px, py = py, pz = pz,
            fwdX = fwdX, fwdZ = fwdZ, leftX = leftX, leftZ = leftZ,
            core = coreOut, bio = bio
        )

        applyPoseOverrideToSoA("pose_idle", idleW, soa)
        applyPoseOverrideToSoA("pose_walk", walkW * (1f - sprintW), soa)
        applyPoseOverrideToSoA("pose_sprint", sprintW, soa)
        applyPoseOverrideToSoA("pose_sneak", sneakW, soa)
        applyPoseOverrideToSoA("pose_fall", highFallW, soa)

        val emoteId = anim.activeEmoteId
        val emoteW = lerp(anim.prevEmoteFadeInWeight, anim.emoteFadeInWeight, pt)
        if (emoteId != null && emoteW > 0.001f) {
            val clip = OterAnimations.clips[emoteId]
            val emotePose = AnimationPipeline.evaluatePose(anim, pt) { id -> OterAnimations.clips[id] }
            val allowFullBody = (walkW < 0.25f) && (clip?.upperBodyOnly != true)
            val rHitBlock = 1f - (bio.hitMatrix.prevRightArmOverride + (bio.hitMatrix.rightArmOverride - bio.hitMatrix.prevRightArmOverride) * pt)
            val lHitBlock = 1f - (bio.hitMatrix.prevLeftArmOverride + (bio.hitMatrix.leftArmOverride - bio.hitMatrix.prevLeftArmOverride) * pt)

            for (b in BoneId.entries) {
                val tr = emotePose[b] ?: continue
                if (!allowFullBody && b != BoneId.RIGHT_UPPER_ARM && b != BoneId.RIGHT_FOREARM &&
                    b != BoneId.LEFT_UPPER_ARM && b != BoneId.LEFT_FOREARM &&
                    b != BoneId.TORSO && b != BoneId.HEAD
                ) continue

                when (b) {
                    BoneId.PELVIS -> soa.slerpJointTo(JointId.PELVIS, tr.toQuat(), emoteW)
                    BoneId.TORSO -> {
                        val qHalf = Quatf.IDENTITY.slerp(tr.toQuat(), 0.52f)
                        soa.slerpJointTo(JointId.LUMBAR_SPINE, qHalf, emoteW)
                        soa.slerpJointTo(JointId.CHEST, qHalf, emoteW)
                    }
                    BoneId.HEAD -> {
                        soa.slerpJointTo(JointId.NECK, Quatf.IDENTITY.slerp(tr.toQuat(), 0.35f), emoteW)
                        soa.slerpJointTo(JointId.HEAD, Quatf.IDENTITY.slerp(tr.toQuat(), 0.65f), emoteW)
                    }
                    BoneId.RIGHT_UPPER_ARM -> soa.slerpJointTo(JointId.RIGHT_UPPER_ARM, tr.toQuat(), emoteW * rHitBlock)
                    BoneId.RIGHT_FOREARM -> soa.slerpJointTo(JointId.RIGHT_FOREARM, tr.toQuat(), emoteW * rHitBlock)
                    BoneId.LEFT_UPPER_ARM -> soa.slerpJointTo(JointId.LEFT_UPPER_ARM, tr.toQuat(), emoteW * lHitBlock)
                    BoneId.LEFT_FOREARM -> soa.slerpJointTo(JointId.LEFT_FOREARM, tr.toQuat(), emoteW * lHitBlock)
                    BoneId.RIGHT_THIGH -> soa.slerpJointTo(JointId.RIGHT_THIGH, tr.toQuat(), emoteW)
                    BoneId.RIGHT_SHIN -> soa.slerpJointTo(JointId.RIGHT_SHIN, tr.toQuat(), emoteW)
                    BoneId.LEFT_THIGH -> soa.slerpJointTo(JointId.LEFT_THIGH, tr.toQuat(), emoteW)
                    BoneId.LEFT_SHIN -> soa.slerpJointTo(JointId.LEFT_SHIN, tr.toQuat(), emoteW)
                    else -> {}
                }
            }
        }

        soa.clampAllDof()
        soa.computeWorldRotations()

        val pinnedWaistY = postSolveGroundWaistY(
            soa = soa,
            fallbackWaistY = lowerOut.waistY,
            liftLPx = lowerOut.liftLPx,
            liftRPx = lowerOut.liftRPx,
            onGround = bio.currOnGround,
            isSneaking = anim.currMotion.isSneaking,
            vaultW = vaultW,
            vaultPhase = vaultPhase
        )
        bio.lastResolvedWaistY = pinnedWaistY

        // Обновляем покостные 3D-хитбоксы конечностей в ManiacCore (LimbHitboxRig)
        updateLimbHitboxes(bio, soa, px, py, pz, bodyYawDeg, lowerOut.pelvisShiftX, pinnedWaistY, coreOut.pelvisOffsetZ)

        return projectSoAToSnapshot(soa, lowerOut.pelvisShiftX, pinnedWaistY, coreOut.pelvisOffsetZ, maniacScale)
    }

    /**
     * Точная OBB-привязка подошвы к полу: учитывает толщину ботинка 4x6x4 (углы куба),
     * полностью исключая уход ботинок под землю при глубоком приседе, и опускает таз
     * на реальную ступеньку при подъёме/спуске по лестнице.
     */
    private fun postSolveGroundWaistY(
        soa: SkeletonSoABuffer,
        fallbackWaistY: Float,
        liftLPx: Float,
        liftRPx: Float,
        onGround: Boolean,
        isSneaking: Boolean,
        vaultW: Float,
        vaultPhase: Float
    ): Float {
        if (vaultW > 0.15f) return fallbackWaistY - sin(vaultPhase * Math.PI.toFloat()) * 4.5f * vaultW
        if (!onGround) return fallbackWaistY

        val qPelvis = soa.getWorldQuat(JointId.PELVIS)
        val rHipRelY = qPelvis.rotateVec(Vec3f(-1.9f, 0f, 0f)).y
        val lHipRelY = qPelvis.rotateVec(Vec3f(1.9f, 0f, 0f)).y

        val qRThighW = soa.getWorldQuat(JointId.RIGHT_THIGH)
        val qRShinW = soa.getWorldQuat(JointId.RIGHT_SHIN)
        val qLThighW = soa.getWorldQuat(JointId.LEFT_THIGH)
        val qLShinW = soa.getWorldQuat(JointId.LEFT_SHIN)

        // Учитываем нижние углы OBB куба ботинка (4x4 px), чтобы согнутый ботинок не уходил под блок!
        val rShinLowestY = qRShinW.rotateVec(Vec3f(0f, 6f, 0f)).y +
                2f * abs(qRShinW.rotateVec(Vec3f.X_AXIS).y) +
                2f * abs(qRShinW.rotateVec(Vec3f.Z_AXIS).y)
        val lShinLowestY = qLShinW.rotateVec(Vec3f(0f, 6f, 0f)).y +
                2f * abs(qLShinW.rotateVec(Vec3f.X_AXIS).y) +
                2f * abs(qLShinW.rotateVec(Vec3f.Z_AXIS).y)

        val rDrop = qRThighW.rotateVec(Vec3f(0f, 6f, 0f)).y + rShinLowestY
        val lDrop = qLThighW.rotateVec(Vec3f(0f, 6f, 0f)).y + lShinLowestY

        // При приседе Minecraft опускает PoseStack игрока на 0.125 блока (2.0 px)
        val floorBaseY = if (isSneaking) 21.8f else 24.0f
        val effLiftL = liftLPx.coerceIn(-9.2f, 8.2f)
        val effLiftR = liftRPx.coerceIn(-9.2f, 8.2f)

        val waistForL = (floorBaseY - effLiftL) - (lHipRelY + lDrop)
        val waistForR = (floorBaseY - effLiftR) - (rHipRelY + rDrop)

        return when {
            // Обе ноги на нижней ступеньке -> опускаем всё тело на реальную ступеньку
            effLiftL < -1.2f && effLiftR < -1.2f -> max(waistForL, waistForR).coerceIn(8.5f, 22.8f)
            // Мост между двумя разными ступеньками -> сглаженный перенос веса между нижней и верхней
            abs(effLiftL - effLiftR) > 2.5f -> lerp(min(waistForL, waistForR), max(waistForL, waistForR), 0.45f).coerceIn(8.5f, 22.0f)
            // Ровная поверхность -> ставим более длинную опорную ногу ровно в ноль на пол
            else -> min(waistForL, waistForR).coerceIn(8.5f, 20.5f)
        }
    }

    private fun updateLimbHitboxes(
        bio: BiomechanicalState,
        soa: SkeletonSoABuffer,
        px: Float, py: Float, pz: Float,
        bodyYawDeg: Float,
        pelvisShiftX: Float, waistY: Float, pelvisOffsetZ: Float
    ) {
        val rig = bio.limbHitboxes
        val waistPos = Vec3f(pelvisShiftX, waistY, pelvisOffsetZ)
        val qPelvis = soa.getWorldQuat(JointId.PELVIS)
        val qLumbarW = soa.getWorldQuat(JointId.LUMBAR_SPINE)
        val qChestW = soa.getWorldQuat(JointId.CHEST)
        val qSpineVisual = qLumbarW.slerp(qChestW, 0.50f)

        val midSpinePos = waistPos + qLumbarW.rotateVec(Vec3f(0f, -6f, 0f))
        val neckBasePos = midSpinePos + qChestW.rotateVec(Vec3f(0f, -6f, 0f))
        val bodyTopPos = waistPos + qSpineVisual.rotateVec(Vec3f(0f, -12f, 0f))

        val qRClavW = soa.getWorldQuat(JointId.RIGHT_CLAVICLE)
        val qLClavW = soa.getWorldQuat(JointId.LEFT_CLAVICLE)
        val rShoulder = midSpinePos + qChestW.rotateVec(Vec3f(-2f, -4f, 0f)) + qRClavW.rotateVec(Vec3f(-3f, 0f, 0f))
        val lShoulder = midSpinePos + qChestW.rotateVec(Vec3f(2f, -4f, 0f)) + qLClavW.rotateVec(Vec3f(3f, 0f, 0f))

        val rHip = waistPos + qPelvis.rotateVec(Vec3f(-1.9f, 0f, 0f))
        val lHip = waistPos + qPelvis.rotateVec(Vec3f(1.9f, 0f, 0f))

        val qRUpW = soa.getWorldQuat(JointId.RIGHT_UPPER_ARM)
        val qRForeW = soa.getWorldQuat(JointId.RIGHT_FOREARM)
        val qLUpW = soa.getWorldQuat(JointId.LEFT_UPPER_ARM)
        val qLForeW = soa.getWorldQuat(JointId.LEFT_FOREARM)
        val qRThighW = soa.getWorldQuat(JointId.RIGHT_THIGH)
        val qRShinW = soa.getWorldQuat(JointId.RIGHT_SHIN)
        val qLThighW = soa.getWorldQuat(JointId.LEFT_THIGH)
        val qLShinW = soa.getWorldQuat(JointId.LEFT_SHIN)

        rig.updateLimbBox(LimbHitboxRig.HEAD, px, py, pz, bodyYawDeg, neckBasePos, Vec3f(0f, -4f, 0f), Vec3f(4f, 4f, 4f), soa.getWorldQuat(JointId.HEAD))
        rig.updateLimbBox(LimbHitboxRig.TORSO, px, py, pz, bodyYawDeg, bodyTopPos, Vec3f(0f, 6f, 0f), Vec3f(4f, 6f, 2f), qSpineVisual)
        rig.updateLimbBox(LimbHitboxRig.RIGHT_UPPER_ARM, px, py, pz, bodyYawDeg, rShoulder, Vec3f(-1f, 2f, 0f), Vec3f(2f, 3f, 2f), qRUpW)
        rig.updateLimbBox(LimbHitboxRig.RIGHT_FOREARM, px, py, pz, bodyYawDeg, rShoulder + qRUpW.rotateVec(Vec3f(0f, 4f, 0f)), Vec3f(-1f, 3f, 0f), Vec3f(2f, 3f, 2f), qRForeW)
        rig.updateLimbBox(LimbHitboxRig.LEFT_UPPER_ARM, px, py, pz, bodyYawDeg, lShoulder, Vec3f(1f, 2f, 0f), Vec3f(2f, 3f, 2f), qLUpW)
        rig.updateLimbBox(LimbHitboxRig.LEFT_FOREARM, px, py, pz, bodyYawDeg, lShoulder + qLUpW.rotateVec(Vec3f(0f, 4f, 0f)), Vec3f(1f, 3f, 0f), Vec3f(2f, 3f, 2f), qLForeW)
        rig.updateLimbBox(LimbHitboxRig.RIGHT_THIGH, px, py, pz, bodyYawDeg, rHip, Vec3f(0f, 3f, 0f), Vec3f(2f, 3f, 2f), qRThighW)
        rig.updateLimbBox(LimbHitboxRig.RIGHT_SHIN, px, py, pz, bodyYawDeg, rHip + qRThighW.rotateVec(Vec3f(0f, 6f, 0f)), Vec3f(0f, 3f, 0f), Vec3f(2f, 3f, 2f), qRShinW)
        rig.updateLimbBox(LimbHitboxRig.LEFT_THIGH, px, py, pz, bodyYawDeg, lHip, Vec3f(0f, 3f, 0f), Vec3f(2f, 3f, 2f), qLThighW)
        rig.updateLimbBox(LimbHitboxRig.LEFT_SHIN, px, py, pz, bodyYawDeg, lHip + qLThighW.rotateVec(Vec3f(0f, 6f, 0f)), Vec3f(0f, 3f, 0f), Vec3f(2f, 3f, 2f), qLShinW)
    }

    private fun projectSoAToSnapshot(
        soa: SkeletonSoABuffer,
        pelvisShiftX: Float,
        waistY: Float,
        pelvisOffsetZ: Float,
        maniacScale: Float
    ): ThirdPersonPoseSnapshot {
        val waistPos = Vec3f(pelvisShiftX, waistY, pelvisOffsetZ)
        val qPelvis = soa.getWorldQuat(JointId.PELVIS)
        val qLumbarW = soa.getWorldQuat(JointId.LUMBAR_SPINE)
        val qChestW = soa.getWorldQuat(JointId.CHEST)
        val qSpineVisual = qLumbarW.slerp(qChestW, 0.50f)

        val midSpinePos = waistPos + qLumbarW.rotateVec(Vec3f(0f, -6f, 0f))
        val neckBasePos = midSpinePos + qChestW.rotateVec(Vec3f(0f, -6f, 0f))
        val bodyTopPos = waistPos + qSpineVisual.rotateVec(Vec3f(0f, -12f, 0f))

        val qRClavW = soa.getWorldQuat(JointId.RIGHT_CLAVICLE)
        val qLClavW = soa.getWorldQuat(JointId.LEFT_CLAVICLE)
        val rClavRoot = midSpinePos + qChestW.rotateVec(Vec3f(-2f, -4f, 0f))
        val lClavRoot = midSpinePos + qChestW.rotateVec(Vec3f(2f, -4f, 0f))
        val rShoulderPos = rClavRoot + qRClavW.rotateVec(Vec3f(-3f, 0f, 0f))
        val lShoulderPos = lClavRoot + qLClavW.rotateVec(Vec3f(3f, 0f, 0f))

        val rHipPos = waistPos + qPelvis.rotateVec(Vec3f(-1.9f, 0f, 0f))
        val lHipPos = waistPos + qPelvis.rotateVec(Vec3f(1.9f, 0f, 0f))

        val torsoScale = if (maniacScale > 0.5f) Vec3f(1.06f, 1.03f, 1.05f) else Vec3f.ONE

        return ThirdPersonPoseSnapshot(
            body = part(bodyTopPos, qSpineVisual, torsoScale),
            head = part(neckBasePos, soa.getWorldQuat(JointId.HEAD)),
            rightUpperArm = part(rShoulderPos, soa.getWorldQuat(JointId.RIGHT_UPPER_ARM)),
            rightForearm = part(Vec3f(0f, 4f, -0.5f), soa.getLocalQuat(JointId.RIGHT_FOREARM)),
            leftUpperArm = part(lShoulderPos, soa.getWorldQuat(JointId.LEFT_UPPER_ARM)),
            leftForearm = part(Vec3f(0f, 4f, -0.5f), soa.getLocalQuat(JointId.LEFT_FOREARM)),
            rightThigh = part(rHipPos, soa.getWorldQuat(JointId.RIGHT_THIGH)),
            rightShin = part(Vec3f(0f, 6f, 0.5f), soa.getLocalQuat(JointId.RIGHT_SHIN)),
            leftThigh = part(lHipPos, soa.getWorldQuat(JointId.LEFT_THIGH)),
            leftShin = part(Vec3f(0f, 6f, 0.5f), soa.getLocalQuat(JointId.LEFT_SHIN))
        )
    }

    private fun applyPoseOverrideToSoA(clipId: String, weight: Float, soa: SkeletonSoABuffer) {
        if (weight <= 0.01f) return
        val clip = OterAnimations.clips[clipId] ?: return
        val kf = clip.keyframes.firstOrNull() ?: return
        if (kf.bones.isEmpty()) return

        for ((bone, delta) in kf.bones) {
            val r = delta.rotDeg * weight
            when (bone) {
                BoneId.PELVIS -> soa.mulEulerDeg(JointId.PELVIS, r.x, r.y, r.z)
                BoneId.TORSO -> {
                    soa.mulEulerDeg(JointId.LUMBAR_SPINE, r.x * 0.45f, r.y * 0.45f, r.z * 0.45f)
                    soa.mulEulerDeg(JointId.CHEST, r.x * 0.55f, r.y * 0.55f, r.z * 0.55f)
                }
                BoneId.HEAD -> soa.mulEulerDeg(JointId.HEAD, r.x, r.y, r.z)
                BoneId.RIGHT_UPPER_ARM -> soa.mulEulerDeg(JointId.RIGHT_UPPER_ARM, r.x, r.y, r.z)
                BoneId.RIGHT_FOREARM -> soa.mulEulerDeg(JointId.RIGHT_FOREARM, r.x, r.y, r.z)
                BoneId.LEFT_UPPER_ARM -> soa.mulEulerDeg(JointId.LEFT_UPPER_ARM, r.x, r.y, r.z)
                BoneId.LEFT_FOREARM -> soa.mulEulerDeg(JointId.LEFT_FOREARM, r.x, r.y, r.z)
                BoneId.RIGHT_THIGH -> soa.mulEulerDeg(JointId.RIGHT_THIGH, r.x, r.y, r.z)
                BoneId.RIGHT_SHIN -> soa.mulEulerDeg(JointId.RIGHT_SHIN, r.x, r.y, r.z)
                BoneId.LEFT_THIGH -> soa.mulEulerDeg(JointId.LEFT_THIGH, r.x, r.y, r.z)
                BoneId.LEFT_SHIN -> soa.mulEulerDeg(JointId.LEFT_SHIN, r.x, r.y, r.z)
                else -> {}
            }
        }
    }

    private fun buildEditorBiomechanicalPreview(
        editor: OterAnimationEditorScreen,
        partialTick: Float
    ): ThirdPersonPoseSnapshot {
        val soa = SkeletonSoABuffer()
        soa.resetIdentity()
        val timeSec = (System.nanoTime() / 1_000_000_000.0).toFloat()
        val loadW = editor.simLoad
        val fatigueW = ((0.25f - editor.simStamina) / 0.25f).coerceIn(0f, 1f)
        val walkW = editor.simSpeed
        val cadenceScale = 1f - 0.35f * loadW.coerceIn(0f, 1f)
        val phase = timeSec * (4.5f + walkW * 4.5f) * cadenceScale * (if (walkW > 0.02f) 1f else 0f)
        val sinP = sin(phase); val cosP = cos(phase)

        val tremorX = (sin(timeSec * 39f) * 0.6f + cos(timeSec * 57f) * 0.4f) * 4.8f * fatigueW
        val tremorZ = (cos(timeSec * 43f) * 0.6f + sin(timeSec * 61f) * 0.4f) * 4.0f * fatigueW
        val breath = sin(timeSec * (2.2f + fatigueW * 5.0f)) * (1f + fatigueW * 2.1f)

        val stridePx = 4.0f * walkW * (1f - 0.32f * loadW).coerceIn(0.45f, 1f)
        val liftL = max(0f, -cosP) * 2.4f * walkW
        val liftR = max(0f, cosP) * 2.4f * walkW
        val crouch = loadW * 0.8f + fatigueW * 0.6f

        TerrainFootSolver.solveLegIK((11.98f - liftL - crouch).coerceIn(5.4f, 11.99f), -sinP * stridePx, previewIkL)
        TerrainFootSolver.solveLegIK((11.98f - liftR - crouch).coerceIn(5.4f, 11.99f), sinP * stridePx, previewIkR)

        val chestFlex = (loadW * 14f + fatigueW * 12f) * 0.64f + breath * 1.5f
        val lumbarFlex = (loadW * 14f + fatigueW * 12f) * 0.36f
        soa.setEulerDeg(JointId.LUMBAR_SPINE, lumbarFlex, -sinP * 4f * walkW, cosP * 1.5f * walkW)
        soa.setEulerDeg(JointId.CHEST, chestFlex, -sinP * 5f * walkW, cosP * 2.0f * walkW)
        soa.setEulerDeg(JointId.NECK, -(chestFlex + lumbarFlex) * 0.52f, 0f, 0f)
        soa.setEulerDeg(JointId.HEAD, -(chestFlex + lumbarFlex) * 0.34f + tremorX * 0.4f, tremorZ * 0.3f, 0f)

        val armP = sin(phase - 0.38f)
        val rPitch = -armP * 28f * walkW + tremorX + loadW * 6f
        val lPitch = armP * 28f * walkW - tremorX + loadW * 6f
        val rClavLift = max(0f, (-rPitch - 35f) * 0.2f)
        val lClavLift = max(0f, (-lPitch - 35f) * 0.2f)
        soa.setEulerDeg(JointId.RIGHT_CLAVICLE, loadW * 8f, 0f, loadW * 11f + fatigueW * 8f - rClavLift)
        soa.setEulerDeg(JointId.LEFT_CLAVICLE, loadW * 8f, 0f, -(loadW * 11f + fatigueW * 8f) + lClavLift)

        soa.setEulerDeg(JointId.RIGHT_UPPER_ARM, rPitch, 0f, 4.5f + tremorZ)
        soa.setEulerDeg(JointId.RIGHT_FOREARM, (-8f - max(0f, -armP) * 22f * walkW).coerceIn(-135f, -2f), 0f, 0f)
        soa.setEulerDeg(JointId.LEFT_UPPER_ARM, lPitch, 0f, -4.5f - tremorZ)
        soa.setEulerDeg(JointId.LEFT_FOREARM, (-8f - max(0f, armP) * 22f * walkW).coerceIn(-135f, -2f), 0f, 0f)

        soa.setEulerDeg(JointId.RIGHT_THIGH, previewIkR[0] * RAD_TO_DEG, 0f, 1.8f)
        soa.setEulerDeg(JointId.RIGHT_SHIN, previewIkR[1] * RAD_TO_DEG, 0f, 0f)
        soa.setEulerDeg(JointId.LEFT_THIGH, previewIkL[0] * RAD_TO_DEG, 0f, -1.8f)
        soa.setEulerDeg(JointId.LEFT_SHIN, previewIkL[1] * RAD_TO_DEG, 0f, 0f)

        val pose = editor.evaluateCurrentPose()
        for ((bone, tr) in pose) {
            if (tr == BoneTransform.IDENTITY) continue
            when (bone) {
                BoneId.TORSO -> {
                    val qH = Quatf.IDENTITY.slerp(tr.toQuat(), 0.5f)
                    soa.slerpJointTo(JointId.LUMBAR_SPINE, qH, 0.85f)
                    soa.slerpJointTo(JointId.CHEST, qH, 0.85f)
                }
                BoneId.HEAD -> soa.slerpJointTo(JointId.HEAD, tr.toQuat(), 0.85f)
                BoneId.RIGHT_UPPER_ARM -> soa.slerpJointTo(JointId.RIGHT_UPPER_ARM, tr.toQuat(), 0.9f)
                BoneId.RIGHT_FOREARM -> soa.slerpJointTo(JointId.RIGHT_FOREARM, tr.toQuat(), 0.9f)
                BoneId.LEFT_UPPER_ARM -> soa.slerpJointTo(JointId.LEFT_UPPER_ARM, tr.toQuat(), 0.9f)
                BoneId.LEFT_FOREARM -> soa.slerpJointTo(JointId.LEFT_FOREARM, tr.toQuat(), 0.9f)
                BoneId.RIGHT_THIGH -> soa.slerpJointTo(JointId.RIGHT_THIGH, tr.toQuat(), 0.9f)
                BoneId.RIGHT_SHIN -> soa.slerpJointTo(JointId.RIGHT_SHIN, tr.toQuat(), 0.9f)
                BoneId.LEFT_THIGH -> soa.slerpJointTo(JointId.LEFT_THIGH, tr.toQuat(), 0.9f)
                BoneId.LEFT_SHIN -> soa.slerpJointTo(JointId.LEFT_SHIN, tr.toQuat(), 0.9f)
                else -> {}
            }
        }

        soa.clampAllDof()
        soa.computeWorldRotations()
        val waistY = postSolveGroundWaistY(soa, 12f, 0f, 0f, onGround = true, isSneaking = false, vaultW = 0f, vaultPhase = 0f)
        @Suppress("UNUSED_VARIABLE") val unused = partialTick
        return projectSoAToSnapshot(soa, 0f, waistY, 0f, 0f)
    }

    private fun snapshotFromStaticPose(pose: Map<BoneId, BoneTransform>): ThirdPersonPoseSnapshot {
        val pelvis = pose[BoneId.PELVIS] ?: BoneTransform.IDENTITY
        val torso = pose[BoneId.TORSO] ?: BoneTransform.IDENTITY
        val head = pose[BoneId.HEAD] ?: BoneTransform.IDENTITY
        val rUpper = pose[BoneId.RIGHT_UPPER_ARM] ?: BoneTransform.IDENTITY
        val rFore = pose[BoneId.RIGHT_FOREARM] ?: BoneTransform.IDENTITY
        val lUpper = pose[BoneId.LEFT_UPPER_ARM] ?: BoneTransform.IDENTITY
        val lFore = pose[BoneId.LEFT_FOREARM] ?: BoneTransform.IDENTITY
        val rThigh = pose[BoneId.RIGHT_THIGH] ?: BoneTransform.IDENTITY
        val rShin = pose[BoneId.RIGHT_SHIN] ?: BoneTransform.IDENTITY
        val lThigh = pose[BoneId.LEFT_THIGH] ?: BoneTransform.IDENTITY
        val lShin = pose[BoneId.LEFT_SHIN] ?: BoneTransform.IDENTITY

        val rHeight = 6f * cos(rThigh.rotDeg.x * DEG_TO_RAD) + 6f * cos((rThigh.rotDeg.x + rShin.rotDeg.x.coerceAtLeast(0f)) * DEG_TO_RAD)
        val lHeight = 6f * cos(lThigh.rotDeg.x * DEG_TO_RAD) + 6f * cos((lThigh.rotDeg.x + lShin.rotDeg.x.coerceAtLeast(0f)) * DEG_TO_RAD)
        val groundDrop = 12f - max(rHeight, lHeight).coerceIn(3f, 12f)

        val waistPos = Vec3f(pelvis.offsetPx.x, 12f + groundDrop + pelvis.offsetPx.y, pelvis.offsetPx.z)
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

    private fun part(posPx: Vec3f, q: Quatf, scale: Vec3f = Vec3f.ONE): ThirdPersonPartPose {
        val e = q.toEulerZYXRad()
        return ThirdPersonPartPose(posPx.x, posPx.y, posPx.z, e.x, e.y, e.z, scale.x, scale.y, scale.z)
    }

    private fun lerp(a: Float, b: Float, t: Float) = a + (b - a) * t

    private fun wrapDeg(d: Float): Float {
        var r = d % 360f
        if (r >= 180f) r -= 360f
        if (r < -180f) r += 360f
        return r
    }

    private fun lerpAngleDeg(a: Float, b: Float, t: Float): Float = a + wrapDeg(b - a) * t
}