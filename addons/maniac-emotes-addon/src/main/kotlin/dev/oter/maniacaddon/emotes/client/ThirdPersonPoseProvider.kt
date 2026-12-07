package dev.oter.maniacaddon.emotes.client

import dev.oter.maniacaddon.emotes.content.OterAnimations
import dev.oter.maniacaddon.emotes.engine.AnimationPipeline
import dev.oter.maniacaddon.emotes.math.BoneTransform
import dev.oter.maniacaddon.emotes.math.Quat4f
import dev.oter.maniacaddon.emotes.math.Vec3f
import dev.oter.maniacaddon.emotes.rig.BoneId
import dev.oter.maniacaddon.emotes.rig.KinematicRig
import dev.oter.maniacaddon.emotes.rig.SkinFormat
import dev.oter.maniaccore.animation.ThirdPersonPartPose
import dev.oter.maniaccore.animation.ThirdPersonPoseSnapshot
import java.util.UUID

object ThirdPersonPoseProvider {

    private val rig = KinematicRig(SkinFormat.CLASSIC_4PX)

    fun provide(playerUuid: UUID, partialTick: Float): ThirdPersonPoseSnapshot? {
        val editor = OterAnimationEditorScreen.activeEditor
        if (editor != null && playerUuid == net.minecraft.client.Minecraft.getInstance().player?.uuid) {
            val pose = editor.evaluateCurrentPose()
            return buildSnapshot(pose, sneaking = false)
        }

        val state = AnimationStateManager.getOrCreate(playerUuid)
        val pose = AnimationPipeline.evaluatePose(state, partialTick) { id -> OterAnimations.clips[id] }
        return buildSnapshot(pose, state.currMotion.isSneaking)
    }

    private fun buildSnapshot(pose: Map<BoneId, BoneTransform>, sneaking: Boolean): ThirdPersonPoseSnapshot {
        val dropPx = rig.solvePelvisGroundDropPx(pose)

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

        val sneakCompPx = if (sneaking) -2.0f else 0f
        val waistPos = Vec3f(
            pelvis.offsetPx.x,
            12f + pelvis.offsetPx.y + dropPx + sneakCompPx,
            pelvis.offsetPx.z
        )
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
            rightForearm = part(Vec3f(0f, 4f, -0.5f), clampPitch(rFore, -145f, 8f).toQuat(), rFore.scale),
            leftUpperArm = part(lShoulderPos, (qTorsoWorld * lUpper.toQuat()).normalized(), lUpper.scale),
            leftForearm = part(Vec3f(0f, 4f, -0.5f), clampPitch(lFore, -145f, 8f).toQuat(), lFore.scale),
            rightThigh = part(rHipPos, (qPelvis * rThigh.toQuat()).normalized(), rThigh.scale),
            rightShin = part(Vec3f(0f, 6f, 0.5f), clampPitch(rShin, 0f, 132f).toQuat(), rShin.scale),
            leftThigh = part(lHipPos, (qPelvis * lThigh.toQuat()).normalized(), lThigh.scale),
            leftShin = part(Vec3f(0f, 6f, 0.5f), clampPitch(lShin, 0f, 132f).toQuat(), lShin.scale)
        )
    }

    private fun clampPitch(tr: BoneTransform, minDeg: Float, maxDeg: Float): BoneTransform =
        tr.copy(rotDeg = Vec3f(tr.rotDeg.x.coerceIn(minDeg, maxDeg), tr.rotDeg.y, tr.rotDeg.z))

    private fun part(posPx: Vec3f, q: Quat4f, scale: Vec3f): ThirdPersonPartPose {
        val e = q.toEulerZYXRad()
        return ThirdPersonPartPose(posPx.x, posPx.y, posPx.z, e.x, e.y, e.z, scale.x, scale.y, scale.z)
    }
}