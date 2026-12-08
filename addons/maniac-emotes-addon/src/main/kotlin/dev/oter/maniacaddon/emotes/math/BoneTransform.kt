package dev.oter.maniacaddon.emotes.math

import com.mojang.blaze3d.vertex.PoseStack
import dev.oter.maniaccore.common.utils.math.PIXEL_UNIT
import dev.oter.maniaccore.common.utils.math.Quatf
import dev.oter.maniaccore.common.utils.math.Vec3f

data class BoneTransform(
    val offsetPx: Vec3f = Vec3f.ZERO,
    val rotDeg: Vec3f = Vec3f.ZERO,
    val scale: Vec3f = Vec3f.ONE,
    val quatOverride: Quatf? = null
) {
    fun toQuat(): Quatf = quatOverride ?: Quatf.fromEulerDeg(rotDeg.x, rotDeg.y, rotDeg.z)

    fun add(other: BoneTransform, weight: Float = 1f): BoneTransform {
        if (weight <= 1e-4f) return this
        val dOffset = other.offsetPx * weight
        val dScale = Vec3f(
            scale.x + (other.scale.x - 1f) * weight,
            scale.y + (other.scale.y - 1f) * weight,
            scale.z + (other.scale.z - 1f) * weight
        )
        val hasRot = other.quatOverride != null || other.rotDeg.x != 0f || other.rotDeg.y != 0f || other.rotDeg.z != 0f
        if (!hasRot) return BoneTransform(offsetPx + dOffset, rotDeg, dScale, quatOverride)
        val deltaQ = if (other.quatOverride != null) {
            Quatf.IDENTITY.slerp(other.quatOverride, weight.coerceIn(0f, 1f))
        } else {
            Quatf.fromEulerDeg(other.rotDeg.x * weight, other.rotDeg.y * weight, other.rotDeg.z * weight)
        }
        return BoneTransform(
            offsetPx + dOffset,
            rotDeg + other.rotDeg * weight,
            dScale,
            (toQuat() * deltaQ).normalized()
        )
    }

    fun blendTo(target: BoneTransform, weight: Float): BoneTransform {
        val w = weight.coerceIn(0f, 1f)
        if (w <= 0f) return this
        if (w >= 1f) return target
        return BoneTransform(
            offsetPx.lerp(target.offsetPx, w),
            rotDeg.lerp(target.rotDeg, w),
            scale.lerp(target.scale, w),
            toQuat().slerp(target.toQuat(), w)
        )
    }

    fun applyToPoseStack(poseStack: PoseStack, pivotPx: Vec3f) {
        poseStack.translate(
            (pivotPx.x + offsetPx.x) * PIXEL_UNIT,
            (pivotPx.y + offsetPx.y) * PIXEL_UNIT,
            (pivotPx.z + offsetPx.z) * PIXEL_UNIT
        )
        val q = toQuat()
        if (q != Quatf.IDENTITY) poseStack.mulPose(q.toJoml())
        if (scale.x != 1f || scale.y != 1f || scale.z != 1f) {
            poseStack.scale(scale.x, scale.y, scale.z)
        }
    }

    companion object {
        val IDENTITY = BoneTransform()
    }
}
