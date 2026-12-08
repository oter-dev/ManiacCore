package dev.oter.maniacaddon.emotes.physics

import dev.oter.maniacaddon.emotes.client.AnimationStateManager
import dev.oter.maniacaddon.emotes.client.OterAnimationEditorScreen
import dev.oter.maniacaddon.emotes.content.OterAnimations
import dev.oter.maniacaddon.emotes.math.BoneTransform
import dev.oter.maniacaddon.emotes.rig.BoneId
import dev.oter.maniaccore.animation.MutableThirdPersonPoseSnapshot
import dev.oter.maniaccore.animation.ThirdPersonPartPose
import dev.oter.maniaccore.animation.ThirdPersonPoseSnapshot
import dev.oter.maniaccore.common.utils.math.DEG_TO_RAD
import dev.oter.maniaccore.common.utils.math.LimbHitboxRig
import dev.oter.maniaccore.common.utils.math.Quatf
import dev.oter.maniaccore.common.utils.math.Vec3f
import dev.oter.maniaccore.kinematics.FlatMath
import dev.oter.maniaccore.kinematics.JointConstraints
import dev.oter.maniaccore.kinematics.KIN_DEG_TO_RAD
import dev.oter.maniaccore.kinematics.KinJoint
import dev.oter.maniaccore.kinematics.MotionCurves
import dev.oter.maniaccore.kinematics.SkeletonPoseBuffer
import net.minecraft.client.Minecraft
import net.minecraft.world.entity.player.Player
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

object BiomechanicalSolver {

    private val bioStates = ConcurrentHashMap<UUID, BiomechanicalState>()

    // Преаллоцированные scratch-буферы для редактора, поз и OBB-проверки подошв (0 аллокаций)
    private val editorPoseBuffer = SkeletonPoseBuffer()
    private val editorScratch = MutableThirdPersonPoseSnapshot()
    private val fallbackScratch = MutableThirdPersonPoseSnapshot()
    private val overrideQuatScratch = FloatArray(4)
    private val overrideMulScratch = FloatArray(4)
    private val bootVecScratch = FloatArray(3)
    private val bootAxScratch = FloatArray(3)
    private val bootAzScratch = FloatArray(3)

    // Хаотический аттрактор для превью усталости в редакторе
    private var editorTremorTimeNs = 0L
    private var edLx = 0.1f; private var edLy = 0f; private var edLz = 0f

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

    /**
     * Главная Zero-Alloc точка входа для PlayerModelMixin через OterAnimationBridge.populatePoseProvider.
     */
    fun populateThirdPersonPose(
        uuid: UUID,
        partialTick: Float,
        out: MutableThirdPersonPoseSnapshot
    ): Boolean {
        val mc = Minecraft.getInstance()
        val editor = OterAnimationEditorScreen.activeEditor
        if (editor != null && uuid == mc.player?.uuid) {
            if (editor.previewBiomechanics) {
                buildEditorPreviewInto(editor, out)
            } else {
                writeStaticPoseToMutable(editor.evaluateCurrentPose(), out)
            }
            return true
        }

        val bio = get(uuid)
        val pt = partialTick.coerceIn(0f, 1f)
        val lodTier = computeLodTier(mc, bio, uuid)

        // 1. Считаем процедурную кинематику и физику по единому frameDt
        bio.evaluateFramePose(uuid, pt, lodTier = lodTier)

        // 2. Если пользователь редактировал базовые позы (pose_idle / pose_walk / ...),
        //    накладываем их поверх, пересчитываем DOF и мировые матрицы
        val overridesApplied = applyCustomPoseOverridesIfAny(bio)

        // 3. Точная OBB-привязка подошвы для полнотельных эмоций (catch_breath) или кастомных поз
        val anim = AnimationStateManager.getOrCreate(uuid)
        val needPostGround = overridesApplied ||
                (anim.activeEmoteId != null && anim.emoteFadeInWeight > 0.01f) ||
                bio.slideCrouchWeight > 0.05f ||
                bio.landingRollWeight > 0.05f

        if (needPostGround && lodTier <= 1) {
            refineGroundContactObb(bio)
        } else if (overridesApplied) {
            JointConstraints.clampAll(bio.poseBuffer)
            bio.poseBuffer.computeWorldTransforms()
            val px = MotionCurves.lerp(bio.prevPosX, bio.currPosX, pt)
            val py = MotionCurves.lerp(bio.prevPosY, bio.currPosY, pt)
            val pz = MotionCurves.lerp(bio.prevPosZ, bio.currPosZ, pt)
            val yaw = bio.prevYawDeg + MotionCurves.wrapDeg(bio.currYawDeg - bio.prevYawDeg) * pt
            bio.limbHitboxes.updateFromSkeletonBuffer(bio.poseBuffer, px, py, pz, yaw)
        }

        // 4. Экспортируем в MutableThirdPersonPoseSnapshot (Single Source of Truth)
        val scaleX = (if (bio.isManiac) 1.06f else 1.0f) * bio.chestBreathScale
        val scaleY = if (bio.isManiac) 1.03f else 1.0f
        val scaleZ = (if (bio.isManiac) 1.05f else 1.0f) * bio.chestBreathScale
        bio.poseBuffer.exportToSnapshot(out, scaleX, scaleY, scaleZ)
        return true
    }

    /**
     * Фолбэк-совместимость для ThirdPersonPoseProvider и внешних потребителей ThirdPersonPoseSnapshot.
     */
    fun buildThirdPersonPose(uuid: UUID, partialTick: Float): ThirdPersonPoseSnapshot {
        populateThirdPersonPose(uuid, partialTick, fallbackScratch)
        return snapshotFromMutable(fallbackScratch)
    }

    /**
     * Без-аллокационный raycast луча (атаки/выстрела) по 10 покостным 3D-хитбоксам игрока.
     * Возвращает индекс конечности (LimbHitboxRig.HEAD .. LEFT_SHIN) или -1 при промахе.
     */
    fun raycastLimbHit(
        targetUuid: UUID,
        originX: Double, originY: Double, originZ: Double,
        dirX: Double, dirY: Double, dirZ: Double,
        maxDistance: Double,
        padding: Float = 0.03f
    ): Int {
        val bio = bioStates[targetUuid] ?: return -1
        val boxes = bio.limbHitboxes.worldBoxes
        var bestT = maxDistance
        var bestLimb = -1

        val invDx = if (abs(dirX) > 1e-8) 1.0 / dirX else 1e12
        val invDy = if (abs(dirY) > 1e-8) 1.0 / dirY else 1e12
        val invDz = if (abs(dirZ) > 1e-8) 1.0 / dirZ else 1e12

        for (i in 0 until LimbHitboxRig.LIMB_COUNT) {
            val b = i * 6
            val minX = (boxes[b] - padding).toDouble()
            val minY = (boxes[b + 1] - padding).toDouble()
            val minZ = (boxes[b + 2] - padding).toDouble()
            val maxX = (boxes[b + 3] + padding).toDouble()
            val maxY = (boxes[b + 4] + padding).toDouble()
            val maxZ = (boxes[b + 5] + padding).toDouble()

            val t1 = (minX - originX) * invDx
            val t2 = (maxX - originX) * invDx
            val t3 = (minY - originY) * invDy
            val t4 = (maxY - originY) * invDy
            val t5 = (minZ - originZ) * invDz
            val t6 = (maxZ - originZ) * invDz

            val tMin = max(max(min(t1, t2), min(t3, t4)), min(t5, t6))
            val tMax = min(min(max(t1, t2), max(t3, t4)), max(t5, t6))

            if (tMax >= 0.0 && tMin <= tMax && tMin < bestT) {
                bestT = max(0.0, tMin)
                bestLimb = i
            }
        }
        return bestLimb
    }

    private fun computeLodTier(mc: Minecraft, bio: BiomechanicalState, uuid: UUID): Int {
        if (uuid == mc.player?.uuid) return 0
        val cam = mc.gameRenderer.mainCamera.position
        val dx = bio.currPosX - cam.x.toFloat()
        val dy = bio.currPosY - cam.y.toFloat()
        val dz = bio.currPosZ - cam.z.toFloat()
        val distSq = dx * dx + dy * dy + dz * dz
        return when {
            distSq < 256f -> 0    // < 16 блоков: полная кинематика, Wall-Skim, FootLock, цепи, хитбоксы
            distSq < 1600f -> 1   // 16..40 блоков: IK + FootLock, без тяжёлых воксельных проекций колен/стен
            else -> 2             // > 40 блоков: сверхлёгкий процедурный цикл
        }
    }

    /**
     * Применяет пользовательские модификаторы базовых поз (pose_idle / pose_walk / ...),
     * если хотя бы одна из них не пуста в OterAnimations.clips.
     */
    private fun applyCustomPoseOverridesIfAny(bio: BiomechanicalState): Boolean {
        val walkW = bio.walkBlend
        val sprintW = bio.sprintBlend
        val sneakW = bio.sneakBlend
        val highFallW = bio.highFallBlend
        val idleW = (1f - walkW) * (1f - highFallW) * (1f - bio.airBlend)

        var applied = false
        applied = applySingleClipOverride("pose_idle", idleW, bio.poseBuffer) || applied
        applied = applySingleClipOverride("pose_walk", walkW * (1f - sprintW), bio.poseBuffer) || applied
        applied = applySingleClipOverride("pose_sprint", sprintW, bio.poseBuffer) || applied
        applied = applySingleClipOverride("pose_sneak", sneakW, bio.poseBuffer) || applied
        applied = applySingleClipOverride("pose_fall", highFallW, bio.poseBuffer) || applied
        return applied
    }

    private fun applySingleClipOverride(clipId: String, weight: Float, buf: SkeletonPoseBuffer): Boolean {
        if (weight <= 0.01f) return false
        val clip = OterAnimations.clips[clipId] ?: return false
        val kf = clip.keyframes.firstOrNull() ?: return false
        if (kf.bones.isEmpty()) return false

        for ((bone, delta) in kf.bones) {
            val rx = delta.rotDeg.x * weight
            val ry = delta.rotDeg.y * weight
            val rz = delta.rotDeg.z * weight
            if (rx == 0f && ry == 0f && rz == 0f) continue

            when (bone) {
                BoneId.PELVIS -> mulEulerToJoint(buf, KinJoint.PELVIS, rx, ry, rz)
                BoneId.TORSO -> {
                    mulEulerToJoint(buf, KinJoint.LUMBAR_SPINE, rx * 0.45f, ry * 0.45f, rz * 0.45f)
                    mulEulerToJoint(buf, KinJoint.CHEST, rx * 0.55f, ry * 0.55f, rz * 0.55f)
                }
                BoneId.HEAD -> mulEulerToJoint(buf, KinJoint.HEAD, rx, ry, rz)
                BoneId.RIGHT_UPPER_ARM -> mulEulerToJoint(buf, KinJoint.RIGHT_UPPER_ARM, rx, ry, rz)
                BoneId.RIGHT_FOREARM -> mulEulerToJoint(buf, KinJoint.RIGHT_FOREARM, rx, ry, rz)
                BoneId.LEFT_UPPER_ARM -> mulEulerToJoint(buf, KinJoint.LEFT_UPPER_ARM, rx, ry, rz)
                BoneId.LEFT_FOREARM -> mulEulerToJoint(buf, KinJoint.LEFT_FOREARM, rx, ry, rz)
                BoneId.RIGHT_THIGH -> mulEulerToJoint(buf, KinJoint.RIGHT_THIGH, rx, ry, rz)
                BoneId.RIGHT_SHIN -> mulEulerToJoint(buf, KinJoint.RIGHT_SHIN, rx, ry, rz)
                BoneId.LEFT_THIGH -> mulEulerToJoint(buf, KinJoint.LEFT_THIGH, rx, ry, rz)
                BoneId.LEFT_SHIN -> mulEulerToJoint(buf, KinJoint.LEFT_SHIN, rx, ry, rz)
                else -> {}
            }
        }
        return true
    }

    private fun mulEulerToJoint(buf: SkeletonPoseBuffer, joint: KinJoint, rxDeg: Float, ryDeg: Float, rzDeg: Float) {
        val off = joint.ordinal * 4
        FlatMath.setQuatFromEulerYXZDeg(overrideQuatScratch, 0, rxDeg, ryDeg, rzDeg)
        FlatMath.mulQuat(buf.localQuat, off, overrideQuatScratch, 0, overrideMulScratch, 0)
        System.arraycopy(overrideMulScratch, 0, buf.localQuat, off, 4)
    }

    /**
     * Точная OBB-привязка нижней грани ботинок к уровню пола после наложения эмоций/кастомных поз.
     * Сдвигает таз, пересчитывает мир и синхронизирует хитбоксы (Single Source of Truth).
     */
    private fun refineGroundContactObb(bio: BiomechanicalState) {
        if (!bio.currOnGround || bio.highFallBlend > 0.25f) return
        val buf = bio.poseBuffer
        JointConstraints.clampAll(buf)
        buf.computeWorldTransforms()

        val rLowestY = computeShinLowestCornerY(buf, KinJoint.RIGHT_SHIN)
        val lLowestY = computeShinLowestCornerY(buf, KinJoint.LEFT_SHIN)

        val floorBaseY = if (bio.isSneakingRaw) 22.0f else 24.0f
        val liftL = bio.footGroundSpringL.value.coerceIn(-9.2f, 8.2f)
        val liftR = bio.footGroundSpringR.value.coerceIn(-9.2f, 8.2f)

        val targetFloorL = floorBaseY - liftL
        val targetFloorR = floorBaseY - liftR
        val deltaL = targetFloorL - lLowestY
        val deltaR = targetFloorR - rLowestY

        // Если обе ноги на одном уровне — ставим по самой нижней (опорной) точке ровно в 0;
        // если одна на ступеньке — берём мягкий баланс между опорами
        val correctionY = when {
            liftL < -1.2f && liftR < -1.2f -> min(deltaL, deltaR)
            abs(liftL - liftR) > 2.5f -> MotionCurves.lerp(min(deltaL, deltaR), max(deltaL, deltaR), 0.45f)
            else -> min(deltaL, deltaR)
        }.coerceIn(-4.5f, 6.0f)

        if (abs(correctionY) > 0.02f) {
            val pelX = buf.worldPosPx[0]
            val pelY = (buf.worldPosPx[1] + correctionY).coerceIn(8.2f, 22.8f)
            val pelZ = buf.worldPosPx[2]
            buf.setOffset(KinJoint.PELVIS, pelX, pelY, pelZ)
            buf.computeWorldTransforms()
            bio.lastResolvedWaistY = pelY
            bio.limbHitboxes.updateFromSkeletonBuffer(buf, bio.currPosX, bio.currPosY, bio.currPosZ, bio.currYawDeg)
        }
    }

    private fun computeShinLowestCornerY(buf: SkeletonPoseBuffer, shinJoint: KinJoint): Float {
        val pOff = shinJoint.ordinal * 3
        val qOff = shinJoint.ordinal * 4
        // Центр нижней грани ботинка с учётом смещения PlayerModelMixin (0, 6.0, -0.5)
        FlatMath.rotateVec(buf.worldQuat, qOff, 0f, 6.0f, -0.5f, bootVecScratch, 0)
        FlatMath.rotateVec(buf.worldQuat, qOff, 2.0f, 0f, 0f, bootAxScratch, 0)
        FlatMath.rotateVec(buf.worldQuat, qOff, 0f, 0f, 2.0f, bootAzScratch, 0)
        return buf.worldPosPx[pOff + 1] + bootVecScratch[1] + abs(bootAxScratch[1]) + abs(bootAzScratch[1])
    }

    /**
     * Полноценное живое превью для 3D-вьюпорта редактора (OterAnimationEditorScreen) без аллокаций.
     */
    private fun buildEditorPreviewInto(editor: OterAnimationEditorScreen, out: MutableThirdPersonPoseSnapshot) {
        val nowNs = System.nanoTime()
        val dt = if (editorTremorTimeNs == 0L) 0.016f else ((nowNs - editorTremorTimeNs) * 1e-9f).coerceIn(0.001f, 0.04f)
        editorTremorTimeNs = nowNs

        val timeSec = (nowNs / 1_000_000_000.0).toFloat()
        val loadW = editor.simLoad.coerceIn(0f, 1.35f)
        val fatigueW = ((0.25f - editor.simStamina) / 0.25f).coerceIn(0f, 1f)
        val walkW = MotionCurves.smootherstep(0.01f, 0.25f, editor.simSpeed)
        val sprintW = MotionCurves.smootherstep(0.55f, 0.95f, editor.simSpeed)

        // Шагаем мини-Лоренца для живой микро-дрожи в редакторе при усталости
        val sigma = 10f; val rho = 28f; val beta = 2.6667f
        val subDt = (dt * 0.5f).coerceAtMost(0.014f)
        repeat(2) {
            val dx = sigma * (edLy - edLx)
            val dy = edLx * (rho - edLz) - edLy
            val dz = edLx * edLy - beta * edLz
            edLx += dx * subDt; edLy += dy * subDt; edLz += dz * subDt
        }
        val tremorAmp = 0.05f + fatigueW * 1.75f
        val trX = (edLx * 0.085f * tremorAmp).coerceIn(-12f, 12f)
        val trY = (edLy * 0.075f * tremorAmp).coerceIn(-12f, 12f)
        val trZ = ((edLz - 24f) * 0.065f * tremorAmp).coerceIn(-12f, 12f)

        val cadenceScale = (1f - 0.34f * loadW.coerceIn(0f, 1f) - 0.16f * fatigueW).coerceIn(0.45f, 1.15f)
        val phase = timeSec * (4.4f + editor.simSpeed * 5.2f) * cadenceScale * walkW
        val sinP = sin(phase); val cosP = cos(phase)
        val idleW = 1f - walkW
        val contra = (sin(timeSec * 0.65f) * 0.65f + sin(timeSec * 0.33f + 1.1f) * 0.35f) * idleW

        val breathFreq = 2.1f + fatigueW * 5.0f + loadW * 1.4f
        val breathAmp = 1f + fatigueW * 2.2f + loadW * 0.65f
        val breathWave = sin(timeSec * breathFreq) * 0.7f + sin(timeSec * breathFreq * 2f - 0.6f) * 0.3f

        val buf = editorPoseBuffer
        val comX = -sinP * 0.8f * walkW + contra * 0.6f
        val waistY = 12f + loadW * 0.65f + fatigueW * 0.55f
        buf.resetPose(comX, waistY, 0f)
        buf.setLocalEulerDeg(KinJoint.PELVIS, 0f, sinP * (5.5f + 5.5f * sprintW) * walkW, cosP * 2.2f * walkW + contra * 3.0f)

        val crouchSlouch = loadW * 14f + fatigueW * 12f
        val fwdLean = (4.5f + 5.5f * sprintW) * walkW
        val chestFlex = crouchSlouch * 0.64f + fwdLean * 0.64f + breathWave * 1.5f * breathAmp
        val lumbarFlex = crouchSlouch * 0.36f + fwdLean * 0.36f
        val twist = -sinP * (3.8f + 4.2f * sprintW) * walkW
        val roll = -cosP * 1.4f * walkW - contra * 1.5f

        buf.setLocalEulerDeg(KinJoint.LUMBAR_SPINE, lumbarFlex, twist * 0.42f, roll * 0.4f)
        buf.setLocalEulerDeg(KinJoint.CHEST, chestFlex, twist * 0.58f, roll * 0.6f)
        buf.setLocalEulerDeg(KinJoint.NECK, -(chestFlex + lumbarFlex) * 0.52f, -twist * 0.35f, -roll * 0.45f)
        buf.setLocalEulerDeg(KinJoint.HEAD, -(chestFlex + lumbarFlex) * 0.34f + trX * 0.4f, sin(timeSec * 0.75f) * 8f * idleW + trY * 0.3f, trZ * 0.35f)

        val armP = sin(phase - 0.36f)
        val foreLag = sin(phase - 0.78f)
        val armAmp = (26f + 26f * sprintW) * walkW * (1f - loadW * 0.28f)
        val rPitch = -armP * armAmp + loadW * 5.5f + trX * 0.6f
        val lPitch = armP * armAmp + loadW * 5.5f - trX * 0.6f
        val shrug = loadW * 9f + fatigueW * 6f - breathWave * 1.4f
        val rElev = max(0f, (-rPitch - 35f) * 0.2f).coerceIn(0f, 18f)
        val lElev = max(0f, (-lPitch - 35f) * 0.2f).coerceIn(0f, 18f)
        val droop = loadW * 10f

        buf.setLocalEulerDeg(KinJoint.RIGHT_CLAVICLE, shrug, 0f, droop - rElev)
        buf.setLocalEulerDeg(KinJoint.LEFT_CLAVICLE, shrug, 0f, -droop + lElev)
        buf.setLocalEulerDeg(KinJoint.RIGHT_UPPER_ARM, rPitch, trY * 0.3f, 4.2f + loadW * 3f + trZ * 0.45f)
        buf.setLocalHingeXRad(KinJoint.RIGHT_FOREARM, (-8f - 42f * sprintW - max(0f, -foreLag) * 22f * walkW).coerceIn(-135f, -2f) * KIN_DEG_TO_RAD)
        buf.setLocalEulerDeg(KinJoint.LEFT_UPPER_ARM, lPitch, -trY * 0.3f, -4.2f - loadW * 3f - trZ * 0.45f)
        buf.setLocalHingeXRad(KinJoint.LEFT_FOREARM, (-8f - 42f * sprintW - max(0f, foreLag) * 22f * walkW).coerceIn(-135f, -2f) * KIN_DEG_TO_RAD)

        buf.computeWorldTransforms()
        val ik = buf.ikSolver
        val stridePx = (3.8f + 2.6f * sprintW) * walkW * (1f - 0.30f * loadW).coerceIn(0.45f, 1f)
        val liftL = max(0f, -cosP) * (2.4f + 2.2f * sprintW) * walkW + max(0f, -contra) * 0.45f
        val liftR = max(0f, cosP) * (2.4f + 2.2f * sprintW) * walkW + max(0f, contra) * 0.45f

        val lHipOff = KinJoint.LEFT_THIGH.ordinal * 3
        val rHipOff = KinJoint.RIGHT_THIGH.ordinal * 3
        val lhx = buf.worldPosPx[lHipOff]; val lhy = buf.worldPosPx[lHipOff + 1]; val lhz = buf.worldPosPx[lHipOff + 2]
        val rhx = buf.worldPosPx[rHipOff]; val rhy = buf.worldPosPx[rHipOff + 1]; val rhz = buf.worldPosPx[rHipOff + 2]

        val gLZ = lhz + sinP * stridePx
        val gLY = (24.0f - liftL - (abs(sinP * stridePx) / 12f) * 1.3f).coerceIn(lhy + 4f, lhy + 11.9f)
        ik.solve(lhx, lhy, lhz, lhx + max(0f, contra) * 0.3f, gLY, gLZ, lhx + 0.5f, lhy + 5f, lhz - 18f, 6f, 6f, true)
        buf.setLocalFromWorldQuat(KinJoint.LEFT_THIGH, ik.upperWorldQuat, 0)
        buf.setLocalHingeXRad(KinJoint.LEFT_SHIN, ik.lowerHingeXRad)

        val gRZ = rhz - sinP * stridePx
        val gRY = (24.0f - liftR - (abs(sinP * stridePx) / 12f) * 1.3f).coerceIn(rhy + 4f, rhy + 11.9f)
        ik.solve(rhx, rhy, rhz, rhx - max(0f, -contra) * 0.3f, gRY, gRZ, rhx - 0.5f, rhy + 5f, rhz - 18f, 6f, 6f, true)
        buf.setLocalFromWorldQuat(KinJoint.RIGHT_THIGH, ik.upperWorldQuat, 0)
        buf.setLocalHingeXRad(KinJoint.RIGHT_SHIN, ik.lowerHingeXRad)

        // Накладываем редактируемый клип сверху
        val pose = editor.evaluateCurrentPose()
        for ((bone, tr) in pose) {
            if (tr == BoneTransform.IDENTITY) continue
            val q = tr.toQuat()
            overrideQuatScratch[0] = q.x; overrideQuatScratch[1] = q.y; overrideQuatScratch[2] = q.z; overrideQuatScratch[3] = q.w
            when (bone) {
                BoneId.TORSO -> {
                    FlatMath.slerpQuatInPlace(buf.localQuat, KinJoint.LUMBAR_SPINE.ordinal * 4, overrideQuatScratch, 0, 0.50f)
                    FlatMath.slerpQuatInPlace(buf.localQuat, KinJoint.CHEST.ordinal * 4, overrideQuatScratch, 0, 0.55f)
                }
                BoneId.HEAD -> FlatMath.slerpQuatInPlace(buf.localQuat, KinJoint.HEAD.ordinal * 4, overrideQuatScratch, 0, 0.85f)
                BoneId.RIGHT_UPPER_ARM -> FlatMath.slerpQuatInPlace(buf.localQuat, KinJoint.RIGHT_UPPER_ARM.ordinal * 4, overrideQuatScratch, 0, 0.9f)
                BoneId.RIGHT_FOREARM -> FlatMath.slerpQuatInPlace(buf.localQuat, KinJoint.RIGHT_FOREARM.ordinal * 4, overrideQuatScratch, 0, 0.9f)
                BoneId.LEFT_UPPER_ARM -> FlatMath.slerpQuatInPlace(buf.localQuat, KinJoint.LEFT_UPPER_ARM.ordinal * 4, overrideQuatScratch, 0, 0.9f)
                BoneId.LEFT_FOREARM -> FlatMath.slerpQuatInPlace(buf.localQuat, KinJoint.LEFT_FOREARM.ordinal * 4, overrideQuatScratch, 0, 0.9f)
                BoneId.RIGHT_THIGH -> FlatMath.slerpQuatInPlace(buf.localQuat, KinJoint.RIGHT_THIGH.ordinal * 4, overrideQuatScratch, 0, 0.9f)
                BoneId.RIGHT_SHIN -> FlatMath.slerpQuatInPlace(buf.localQuat, KinJoint.RIGHT_SHIN.ordinal * 4, overrideQuatScratch, 0, 0.9f)
                BoneId.LEFT_THIGH -> FlatMath.slerpQuatInPlace(buf.localQuat, KinJoint.LEFT_THIGH.ordinal * 4, overrideQuatScratch, 0, 0.9f)
                BoneId.LEFT_SHIN -> FlatMath.slerpQuatInPlace(buf.localQuat, KinJoint.LEFT_SHIN.ordinal * 4, overrideQuatScratch, 0, 0.9f)
                else -> {}
            }
        }

        JointConstraints.clampAll(buf)
        buf.computeWorldTransforms()

        val minFloorDelta = min(24.0f - computeShinLowestCornerY(buf, KinJoint.RIGHT_SHIN), 24.0f - computeShinLowestCornerY(buf, KinJoint.LEFT_SHIN))
        if (abs(minFloorDelta) > 0.02f) {
            buf.setOffset(KinJoint.PELVIS, buf.worldPosPx[0], (buf.worldPosPx[1] + minFloorDelta).coerceIn(8.5f, 22.0f), buf.worldPosPx[2])
            buf.computeWorldTransforms()
        }

        val chestScale = 1f + breathWave * 0.014f * breathAmp
        buf.exportToSnapshot(out, chestScale, 1f, chestScale)
    }

    private fun writeStaticPoseToMutable(pose: Map<BoneId, BoneTransform>, out: MutableThirdPersonPoseSnapshot) {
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

        val rH = 6f * cos(rThigh.rotDeg.x * DEG_TO_RAD) + 6f * cos((rThigh.rotDeg.x + rShin.rotDeg.x.coerceAtLeast(0f)) * DEG_TO_RAD)
        val lH = 6f * cos(lThigh.rotDeg.x * DEG_TO_RAD) + 6f * cos((lThigh.rotDeg.x + lShin.rotDeg.x.coerceAtLeast(0f)) * DEG_TO_RAD)
        val groundDrop = 12f - max(rH, lH).coerceIn(3f, 12f)

        val waistPos = Vec3f(pelvis.offsetPx.x, 12f + groundDrop + pelvis.offsetPx.y, pelvis.offsetPx.z)
        val qPelvis = pelvis.toQuat()
        val qTorsoW = (qPelvis * torso.toQuat()).normalized()
        val neckPos = waistPos + qTorsoW.rotateVec(Vec3f(0f, -12f, 0f))

        fun write(p: Vec3f, q: Quatf, s: Vec3f, dst: MutableThirdPersonPoseSnapshot.MutablePart) {
            val e = q.toEulerZYXRad()
            dst.set(p.x, p.y, p.z, e.x, e.y, e.z, s.x, s.y, s.z)
        }

        write(neckPos, qTorsoW, torso.scale, out.body)
        write(neckPos, (qTorsoW * head.toQuat()).normalized(), head.scale, out.head)
        write(waistPos + qTorsoW.rotateVec(Vec3f(-5f, -10f, 0f)), (qTorsoW * rUpper.toQuat()).normalized(), rUpper.scale, out.rightUpperArm)
        write(Vec3f(0f, 4f, -0.5f), rFore.toQuat(), rFore.scale, out.rightForearm)
        write(waistPos + qTorsoW.rotateVec(Vec3f(5f, -10f, 0f)), (qTorsoW * lUpper.toQuat()).normalized(), lUpper.scale, out.leftUpperArm)
        write(Vec3f(0f, 4f, -0.5f), lFore.toQuat(), lFore.scale, out.leftForearm)
        write(waistPos + qPelvis.rotateVec(Vec3f(-1.9f, 0f, 0f)), (qPelvis * rThigh.toQuat()).normalized(), rThigh.scale, out.rightThigh)
        write(Vec3f(0f, 6f, 0.5f), rShin.toQuat(), rShin.scale, out.rightShin)
        write(waistPos + qPelvis.rotateVec(Vec3f(1.9f, 0f, 0f)), (qPelvis * lThigh.toQuat()).normalized(), lThigh.scale, out.leftThigh)
        write(Vec3f(0f, 6f, 0.5f), lShin.toQuat(), lShin.scale, out.leftShin)
    }

    private fun snapshotFromMutable(m: MutableThirdPersonPoseSnapshot): ThirdPersonPoseSnapshot {
        fun p(s: MutableThirdPersonPoseSnapshot.MutablePart) =
            ThirdPersonPartPose(s.xPx, s.yPx, s.zPx, s.xRotRad, s.yRotRad, s.zRotRad, s.scaleX, s.scaleY, s.scaleZ)
        return ThirdPersonPoseSnapshot(
            p(m.body), p(m.head),
            p(m.rightUpperArm), p(m.rightForearm),
            p(m.leftUpperArm), p(m.leftForearm),
            p(m.rightThigh), p(m.rightShin),
            p(m.leftThigh), p(m.leftShin)
        )
    }
}