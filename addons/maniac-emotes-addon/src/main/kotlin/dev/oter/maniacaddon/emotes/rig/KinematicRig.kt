package dev.oter.maniacaddon.emotes.rig

import com.mojang.blaze3d.vertex.PoseStack
import dev.oter.maniacaddon.emotes.math.BoneTransform
import dev.oter.maniaccore.common.utils.math.DEG_TO_RAD
import dev.oter.maniaccore.common.utils.math.Vec3f
import net.minecraft.client.model.geom.ModelPart
import kotlin.math.cos
import kotlin.math.max

enum class SkinFormat(val armWidthPx: Float) {
    CLASSIC_4PX(4f),
    SLIM_3PX(3f);

    companion object {
        fun detectFromArmPart(armPart: ModelPart?): SkinFormat {
            if (armPart == null) return CLASSIC_4PX
            return runCatching {
                val cubesField = armPart.javaClass.declaredFields.firstOrNull {
                    java.util.List::class.java.isAssignableFrom(it.type)
                }?.apply { isAccessible = true }
                val cubes = cubesField?.get(armPart) as? List<*> ?: return CLASSIC_4PX
                val firstCube = cubes.firstOrNull() ?: return CLASSIC_4PX
                val minX = firstCube.javaClass.getDeclaredField("minX").apply { isAccessible = true }.getFloat(firstCube)
                val maxX = firstCube.javaClass.getDeclaredField("maxX").apply { isAccessible = true }.getFloat(firstCube)
                if ((maxX - minX) <= 3.1f) SLIM_3PX else CLASSIC_4PX
            }.getOrDefault(CLASSIC_4PX)
        }
    }
}

enum class BoneId(val parent: BoneId?) {
    PELVIS(null),
    TORSO(PELVIS),
    HEAD(TORSO),

    RIGHT_UPPER_ARM(TORSO),
    RIGHT_FOREARM(RIGHT_UPPER_ARM),
    RIGHT_HAND_ITEM(RIGHT_FOREARM),

    LEFT_UPPER_ARM(TORSO),
    LEFT_FOREARM(LEFT_UPPER_ARM),
    LEFT_HAND_ITEM(LEFT_FOREARM),

    RIGHT_THIGH(PELVIS),
    RIGHT_SHIN(RIGHT_THIGH),

    LEFT_THIGH(PELVIS),
    LEFT_SHIN(LEFT_THIGH)
}

data class SegmentSpec(
    val boneId: BoneId,
    val pivotPx: Vec3f,
    val boxOriginPx: Vec3f,
    val sizePx: Vec3f,
    val baseUv: Pair<Int, Int>,
    val overlayUv: Pair<Int, Int>,
    val minPitchDeg: Float = -180f,
    val maxPitchDeg: Float = 180f,
    val minYawDeg: Float = -180f,
    val maxYawDeg: Float = 180f,
    val minRollDeg: Float = -180f,
    val maxRollDeg: Float = 180f
)

class KinematicRig(val skinFormat: SkinFormat) {

    val specs: Map<BoneId, SegmentSpec> = buildSpecs(skinFormat)

    private fun buildSpecs(fmt: SkinFormat): Map<BoneId, SegmentSpec> {
        val aw = fmt.armWidthPx
        val rightArmOriginX = if (fmt == SkinFormat.SLIM_3PX) -2f else -3f
        val leftArmOriginX = -1f

        return mapOf(
            BoneId.PELVIS to SegmentSpec(
                boneId = BoneId.PELVIS,
                pivotPx = Vec3f(0f, 12f, 0f),
                boxOriginPx = Vec3f.ZERO, sizePx = Vec3f.ZERO,
                baseUv = 0 to 0, overlayUv = 0 to 0,
                minPitchDeg = -45f, maxPitchDeg = 55f, minYawDeg = -45f, maxYawDeg = 45f, minRollDeg = -25f, maxRollDeg = 25f
            ),
            BoneId.TORSO to SegmentSpec(
                boneId = BoneId.TORSO,
                pivotPx = Vec3f(0f, 0f, 0f),
                boxOriginPx = Vec3f(-4f, -12f, -2f),
                sizePx = Vec3f(8f, 12f, 4f),
                baseUv = 16 to 16, overlayUv = 16 to 32,
                minPitchDeg = -35f, maxPitchDeg = 58f, minYawDeg = -50f, maxYawDeg = 50f, minRollDeg = -28f, maxRollDeg = 28f
            ),
            BoneId.HEAD to SegmentSpec(
                boneId = BoneId.HEAD,
                pivotPx = Vec3f(0f, -12f, 0f),
                boxOriginPx = Vec3f(-4f, -8f, -4f),
                sizePx = Vec3f(8f, 8f, 8f),
                baseUv = 0 to 0, overlayUv = 32 to 0,
                minPitchDeg = -65f, maxPitchDeg = 65f, minYawDeg = -78f, maxYawDeg = 78f, minRollDeg = -38f, maxRollDeg = 38f
            ),
            BoneId.RIGHT_UPPER_ARM to SegmentSpec(
                boneId = BoneId.RIGHT_UPPER_ARM,
                pivotPx = Vec3f(-5f, -10f, 0f),
                boxOriginPx = Vec3f(rightArmOriginX, -2f, -2f),
                sizePx = Vec3f(aw, 6f, 4f),
                baseUv = 40 to 16, overlayUv = 40 to 32,
                minPitchDeg = -170f, maxPitchDeg = 60f, minYawDeg = -85f, maxYawDeg = 85f, minRollDeg = -30f, maxRollDeg = 160f
            ),
            BoneId.RIGHT_FOREARM to SegmentSpec(
                boneId = BoneId.RIGHT_FOREARM,
                pivotPx = Vec3f(0f, 4f, 0f),
                boxOriginPx = Vec3f(rightArmOriginX, 0f, -2f),
                sizePx = Vec3f(aw, 6f, 4f),
                baseUv = 40 to 22, overlayUv = 40 to 38,
                minPitchDeg = -145f, maxPitchDeg = -2f, minYawDeg = -12f, maxYawDeg = 12f, minRollDeg = -15f, maxRollDeg = 15f
            ),
            BoneId.RIGHT_HAND_ITEM to SegmentSpec(
                boneId = BoneId.RIGHT_HAND_ITEM,
                pivotPx = Vec3f(if (fmt == SkinFormat.SLIM_3PX) -0.5f else -1f, 5f, 0f),
                boxOriginPx = Vec3f.ZERO, sizePx = Vec3f.ZERO,
                baseUv = 0 to 0, overlayUv = 0 to 0
            ),
            BoneId.LEFT_UPPER_ARM to SegmentSpec(
                boneId = BoneId.LEFT_UPPER_ARM,
                pivotPx = Vec3f(5f, -10f, 0f),
                boxOriginPx = Vec3f(leftArmOriginX, -2f, -2f),
                sizePx = Vec3f(aw, 6f, 4f),
                baseUv = 32 to 48, overlayUv = 48 to 48,
                minPitchDeg = -170f, maxPitchDeg = 60f, minYawDeg = -85f, maxYawDeg = 85f, minRollDeg = -160f, maxRollDeg = 30f
            ),
            BoneId.LEFT_FOREARM to SegmentSpec(
                boneId = BoneId.LEFT_FOREARM,
                pivotPx = Vec3f(0f, 4f, 0f),
                boxOriginPx = Vec3f(leftArmOriginX, 0f, -2f),
                sizePx = Vec3f(aw, 6f, 4f),
                baseUv = 32 to 54, overlayUv = 48 to 54,
                minPitchDeg = -145f, maxPitchDeg = -2f, minYawDeg = -12f, maxYawDeg = 12f, minRollDeg = -15f, maxRollDeg = 15f
            ),
            BoneId.LEFT_HAND_ITEM to SegmentSpec(
                boneId = BoneId.LEFT_HAND_ITEM,
                pivotPx = Vec3f(if (fmt == SkinFormat.SLIM_3PX) 0.5f else 1f, 5f, 0f),
                boxOriginPx = Vec3f.ZERO, sizePx = Vec3f.ZERO,
                baseUv = 0 to 0, overlayUv = 0 to 0
            ),
            BoneId.RIGHT_THIGH to SegmentSpec(
                boneId = BoneId.RIGHT_THIGH,
                pivotPx = Vec3f(-1.9f, 0f, 0f),
                boxOriginPx = Vec3f(-2f, 0f, -2f),
                sizePx = Vec3f(4f, 6f, 4f),
                baseUv = 0 to 16, overlayUv = 0 to 32,
                minPitchDeg = -125f, maxPitchDeg = 42f, minYawDeg = -35f, maxYawDeg = 35f, minRollDeg = -15f, maxRollDeg = 50f
            ),
            BoneId.RIGHT_SHIN to SegmentSpec(
                boneId = BoneId.RIGHT_SHIN,
                pivotPx = Vec3f(0f, 6f, 0f),
                boxOriginPx = Vec3f(-2f, 0f, -2f),
                sizePx = Vec3f(4f, 6f, 4f),
                baseUv = 0 to 22, overlayUv = 0 to 38,
                minPitchDeg = 0f, maxPitchDeg = 138f, minYawDeg = -4f, maxYawDeg = 4f, minRollDeg = -4f, maxRollDeg = 4f
            ),
            BoneId.LEFT_THIGH to SegmentSpec(
                boneId = BoneId.LEFT_THIGH,
                pivotPx = Vec3f(1.9f, 0f, 0f),
                boxOriginPx = Vec3f(-2f, 0f, -2f),
                sizePx = Vec3f(4f, 6f, 4f),
                baseUv = 16 to 48, overlayUv = 0 to 48,
                minPitchDeg = -125f, maxPitchDeg = 42f, minYawDeg = -35f, maxYawDeg = 35f, minRollDeg = -50f, maxRollDeg = 15f
            ),
            BoneId.LEFT_SHIN to SegmentSpec(
                boneId = BoneId.LEFT_SHIN,
                pivotPx = Vec3f(0f, 6f, 0f),
                boxOriginPx = Vec3f(-2f, 0f, -2f),
                sizePx = Vec3f(4f, 6f, 4f),
                baseUv = 16 to 54, overlayUv = 0 to 54,
                minPitchDeg = 0f, maxPitchDeg = 138f, minYawDeg = -4f, maxYawDeg = 4f, minRollDeg = -4f, maxRollDeg = 4f
            )
        )
    }

    fun renderHierarchy(
        poseStack: PoseStack,
        pose: Map<BoneId, BoneTransform>,
        drawSegment: (BoneId, SegmentSpec, PoseStack) -> Unit
    ) {
        val pelvisDropPx = solvePelvisGroundDropPx(pose)
        val rawPelvis = pose[BoneId.PELVIS] ?: BoneTransform.IDENTITY
        val groundedPelvis = rawPelvis.copy(
            offsetPx = rawPelvis.offsetPx + Vec3f(0f, pelvisDropPx, 0f)
        )

        fun visit(bone: BoneId) {
            val spec = specs[bone] ?: return
            val tr = if (bone == BoneId.PELVIS) groundedPelvis else (pose[bone] ?: BoneTransform.IDENTITY)
            val clamped = tr.copy(
                rotDeg = Vec3f(
                    tr.rotDeg.x.coerceIn(spec.minPitchDeg, spec.maxPitchDeg),
                    tr.rotDeg.y.coerceIn(spec.minYawDeg, spec.maxYawDeg),
                    tr.rotDeg.z.coerceIn(spec.minRollDeg, spec.maxRollDeg)
                )
            )
            poseStack.pushPose()
            clamped.applyToPoseStack(poseStack, spec.pivotPx)
            if (spec.sizePx.x > 0f) {
                drawSegment(bone, spec, poseStack)
            }
            for (child in BoneId.entries) {
                if (child.parent == bone) visit(child)
            }
            poseStack.popPose()
        }

        visit(BoneId.PELVIS)
    }

    fun solvePelvisGroundDropPx(pose: Map<BoneId, BoneTransform>): Float {
        val rThigh = (pose[BoneId.RIGHT_THIGH]?.rotDeg?.x ?: 0f) * DEG_TO_RAD
        val rShin = (pose[BoneId.RIGHT_SHIN]?.rotDeg?.x ?: 0f).coerceAtLeast(0f) * DEG_TO_RAD
        val lThigh = (pose[BoneId.LEFT_THIGH]?.rotDeg?.x ?: 0f) * DEG_TO_RAD
        val lShin = (pose[BoneId.LEFT_SHIN]?.rotDeg?.x ?: 0f).coerceAtLeast(0f) * DEG_TO_RAD

        val rHeight = 6f * cos(rThigh) + 6f * cos(rThigh + rShin)
        val lHeight = 6f * cos(lThigh) + 6f * cos(lThigh + lShin)
        val supportHeight = max(rHeight, lHeight).coerceIn(3f, 12f)
        return 12f - supportHeight
    }
}