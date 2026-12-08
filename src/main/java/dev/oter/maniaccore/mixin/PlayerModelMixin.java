package dev.oter.maniaccore.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.oter.maniaccore.Maniaccore;
import dev.oter.maniaccore.animation.AvatarRenderStateExt;
import dev.oter.maniaccore.animation.MutableThirdPersonPoseSnapshot;
import dev.oter.maniaccore.animation.OterAnimationBridge;
import dev.oter.maniaccore.animation.OterSegmentedPlayerModel;
import dev.oter.maniaccore.animation.ThirdPersonPartPose;
import dev.oter.maniaccore.animation.ThirdPersonPoseSnapshot;
import kotlin.jvm.functions.Function2;
import kotlin.jvm.functions.Function3;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.model.geom.PartPose;
import net.minecraft.client.model.geom.builders.CubeDeformation;
import net.minecraft.client.model.geom.builders.CubeListBuilder;
import net.minecraft.client.model.geom.builders.MeshDefinition;
import net.minecraft.client.model.geom.builders.PartDefinition;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.Pose;
import org.joml.Quaternionf;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.lang.reflect.Field;
import java.util.List;
import java.util.UUID;

@Mixin(PlayerModel.class)
public abstract class PlayerModelMixin extends HumanoidModel<AvatarRenderState> implements OterSegmentedPlayerModel {

    // Константы нахлеста и смещения шарниров (в пикселях 1/16 блока):
    // Верхний сегмент продлён на +0.75px за линию сустава (итого 6.75px).
    // Нижний сегмент заходит внутрь верхнего на -1.50px (итого 7.50px, суммарный нахлест 2.25px).
    @Unique private static final float UPPER_LEN_PX = 6.75f;
    @Unique private static final float LOWER_TOP_OVERLAP_PX = 1.50f;
    @Unique private static final float LOWER_LEN_PX = 6.0f + LOWER_TOP_OVERLAP_PX; // 7.50px

    // Сдвиг оси вращения (pivot) к внутренней складке сустава:
    // Локоть гнётся вперёд (-Z), колено гнётся назад (+Z).
    @Unique private static final float ELBOW_PIVOT_Y = 4.0f;
    @Unique private static final float ELBOW_PIVOT_Z = -0.5f;
    @Unique private static final float KNEE_PIVOT_Y = 6.0f;
    @Unique private static final float KNEE_PIVOT_Z = 0.5f;

    // Микро-сужение дочернего сегмента на 0.015px, чтобы исключить Z-fighting на перекрытии при 0°.
    @Unique private static final float OVERLAP_ANTI_ZF_DEFORM = -0.015f;

    @Shadow @Final public ModelPart leftSleeve;
    @Shadow @Final public ModelPart rightSleeve;
    @Shadow @Final public ModelPart leftPants;
    @Shadow @Final public ModelPart rightPants;

    @Unique private final MutableThirdPersonPoseSnapshot oter$poseScratch = new MutableThirdPersonPoseSnapshot();

    @Unique private ModelPart oter$rightForearm;
    @Unique private ModelPart oter$rightForearmSleeve;
    @Unique private ModelPart oter$leftForearm;
    @Unique private ModelPart oter$leftForearmSleeve;
    @Unique private ModelPart oter$rightShin;
    @Unique private ModelPart oter$rightShinPants;
    @Unique private ModelPart oter$leftShin;
    @Unique private ModelPart oter$leftShinPants;
    @Unique private boolean oter$hasSegments = false;
    @Unique private static boolean oter$loggedActive = false;

    protected PlayerModelMixin(ModelPart root) {
        super(root);
    }

    @Inject(method = "createMesh", at = @At("RETURN"))
    private static void oter$segmentPlayerMesh(
            CubeDeformation deform,
            boolean slim,
            CallbackInfoReturnable<MeshDefinition> cir
    ) {
        PartDefinition root = cir.getReturnValue().getRoot();
        float aw = slim ? 3.0f : 4.0f;
        float rOriginX = slim ? -2.0f : -3.0f;
        float lOriginX = -1.0f;

        CubeDeformation upperSleeveDef = deform.extend(0.25f);
        CubeDeformation lowerSkinDef = deform.extend(OVERLAP_ANTI_ZF_DEFORM);
        CubeDeformation lowerSleeveDef = deform.extend(0.25f + OVERLAP_ANTI_ZF_DEFORM);

        // Компенсируем originZ дочернего куба, чтобы в нейтральной позе (0°)
        // его геометрия оставалась строго на [-2.0 .. +2.0] ровно под верхним сегментом.
        float forearmOriginZ = -2.0f - ELBOW_PIVOT_Z; // -1.5f
        float shinOriginZ = -2.0f - KNEE_PIVOT_Z;     // -2.5f

        // ============================================================
        // ПРАВАЯ РУКА: Плечо (y: -2.0..+4.75) + Предплечье (y: -1.5..+6.0 от локтя)
        // Оба сегмента используют базовый texOffs(40, 16) и (40, 32), чтобы ладонь и верх плеча
        // сохраняли 100% нативные U-координаты, а боковые грани точно режутся в oter$bindSegmentParts.
        // ============================================================
        PartDefinition rightArm = root.addOrReplaceChild(
                "right_arm",
                CubeListBuilder.create().texOffs(40, 16).addBox(rOriginX, -2.0f, -2.0f, aw, UPPER_LEN_PX, 4.0f, deform),
                PartPose.offset(-5.0f, 2.0f, 0.0f)
        );
        rightArm.addOrReplaceChild(
                "right_sleeve",
                CubeListBuilder.create().texOffs(40, 32).addBox(rOriginX, -2.0f, -2.0f, aw, UPPER_LEN_PX, 4.0f, upperSleeveDef),
                PartPose.ZERO
        );
        PartDefinition rForearm = rightArm.addOrReplaceChild(
                "oter_right_forearm",
                CubeListBuilder.create().texOffs(40, 16).addBox(rOriginX, -LOWER_TOP_OVERLAP_PX, forearmOriginZ, aw, LOWER_LEN_PX, 4.0f, lowerSkinDef),
                PartPose.offset(0.0f, ELBOW_PIVOT_Y, ELBOW_PIVOT_Z)
        );
        rForearm.addOrReplaceChild(
                "oter_right_forearm_sleeve",
                CubeListBuilder.create().texOffs(40, 32).addBox(rOriginX, -LOWER_TOP_OVERLAP_PX, forearmOriginZ, aw, LOWER_LEN_PX, 4.0f, lowerSleeveDef),
                PartPose.ZERO
        );

        // ============================================================
        // ЛЕВАЯ РУКА
        // ============================================================
        PartDefinition leftArm = root.addOrReplaceChild(
                "left_arm",
                CubeListBuilder.create().texOffs(32, 48).addBox(lOriginX, -2.0f, -2.0f, aw, UPPER_LEN_PX, 4.0f, deform),
                PartPose.offset(5.0f, 2.0f, 0.0f)
        );
        leftArm.addOrReplaceChild(
                "left_sleeve",
                CubeListBuilder.create().texOffs(48, 48).addBox(lOriginX, -2.0f, -2.0f, aw, UPPER_LEN_PX, 4.0f, upperSleeveDef),
                PartPose.ZERO
        );
        PartDefinition lForearm = leftArm.addOrReplaceChild(
                "oter_left_forearm",
                CubeListBuilder.create().texOffs(32, 48).addBox(lOriginX, -LOWER_TOP_OVERLAP_PX, forearmOriginZ, aw, LOWER_LEN_PX, 4.0f, lowerSkinDef),
                PartPose.offset(0.0f, ELBOW_PIVOT_Y, ELBOW_PIVOT_Z)
        );
        lForearm.addOrReplaceChild(
                "oter_left_forearm_sleeve",
                CubeListBuilder.create().texOffs(48, 48).addBox(lOriginX, -LOWER_TOP_OVERLAP_PX, forearmOriginZ, aw, LOWER_LEN_PX, 4.0f, lowerSleeveDef),
                PartPose.ZERO
        );

        // ============================================================
        // ПРАВАЯ НОГА: Бедро (y: 0.0..+6.75) + Голень (y: -1.5..+6.0 от колена)
        // ============================================================
        PartDefinition rightLeg = root.addOrReplaceChild(
                "right_leg",
                CubeListBuilder.create().texOffs(0, 16).addBox(-2.0f, 0.0f, -2.0f, 4.0f, UPPER_LEN_PX, 4.0f, deform),
                PartPose.offset(-1.9f, 12.0f, 0.0f)
        );
        rightLeg.addOrReplaceChild(
                "right_pants",
                CubeListBuilder.create().texOffs(0, 32).addBox(-2.0f, 0.0f, -2.0f, 4.0f, UPPER_LEN_PX, 4.0f, upperSleeveDef),
                PartPose.ZERO
        );
        PartDefinition rShin = rightLeg.addOrReplaceChild(
                "oter_right_shin",
                CubeListBuilder.create().texOffs(0, 16).addBox(-2.0f, -LOWER_TOP_OVERLAP_PX, shinOriginZ, 4.0f, LOWER_LEN_PX, 4.0f, lowerSkinDef),
                PartPose.offset(0.0f, KNEE_PIVOT_Y, KNEE_PIVOT_Z)
        );
        rShin.addOrReplaceChild(
                "oter_right_shin_pants",
                CubeListBuilder.create().texOffs(0, 32).addBox(-2.0f, -LOWER_TOP_OVERLAP_PX, shinOriginZ, 4.0f, LOWER_LEN_PX, 4.0f, lowerSleeveDef),
                PartPose.ZERO
        );

        // ============================================================
        // ЛЕВАЯ НОГА
        // ============================================================
        PartDefinition leftLeg = root.addOrReplaceChild(
                "left_leg",
                CubeListBuilder.create().texOffs(16, 48).addBox(-2.0f, 0.0f, -2.0f, 4.0f, UPPER_LEN_PX, 4.0f, deform),
                PartPose.offset(1.9f, 12.0f, 0.0f)
        );
        leftLeg.addOrReplaceChild(
                "left_pants",
                CubeListBuilder.create().texOffs(0, 48).addBox(-2.0f, 0.0f, -2.0f, 4.0f, UPPER_LEN_PX, 4.0f, upperSleeveDef),
                PartPose.ZERO
        );
        PartDefinition lShin = leftLeg.addOrReplaceChild(
                "oter_left_shin",
                CubeListBuilder.create().texOffs(16, 48).addBox(-2.0f, -LOWER_TOP_OVERLAP_PX, shinOriginZ, 4.0f, LOWER_LEN_PX, 4.0f, lowerSkinDef),
                PartPose.offset(0.0f, KNEE_PIVOT_Y, KNEE_PIVOT_Z)
        );
        lShin.addOrReplaceChild(
                "oter_left_shin_pants",
                CubeListBuilder.create().texOffs(0, 48).addBox(-2.0f, -LOWER_TOP_OVERLAP_PX, shinOriginZ, 4.0f, LOWER_LEN_PX, 4.0f, lowerSleeveDef),
                PartPose.ZERO
        );
    }

    @Inject(method = "<init>", at = @At("TAIL"))
    private void oter$bindSegmentParts(ModelPart root, boolean slim, CallbackInfo ci) {
        if (this.rightArm.hasChild("oter_right_forearm")) {
            this.oter$rightForearm = this.rightArm.getChild("oter_right_forearm");
            this.oter$rightForearmSleeve = this.oter$rightForearm.getChild("oter_right_forearm_sleeve");
            this.oter$leftForearm = this.leftArm.getChild("oter_left_forearm");
            this.oter$leftForearmSleeve = this.oter$leftForearm.getChild("oter_left_forearm_sleeve");
            this.oter$rightShin = this.rightLeg.getChild("oter_right_shin");
            this.oter$rightShinPants = this.oter$rightShin.getChild("oter_right_shin_pants");
            this.oter$leftShin = this.leftLeg.getChild("oter_left_shin");
            this.oter$leftShinPants = this.oter$leftShin.getChild("oter_left_shin_pants");
            this.oter$hasSegments = true;

            // Точный линейный пересчёт UV боковых граней:
            // Верхние сегменты: 0.0 .. 6.75px полной 12px конечности.
            // Нижние сегменты: 4.5 .. 12.0px (с учётом нахлеста 1.5px вверх от середины 6.0px).
            // Внутренние торцы сустава (низ верхнего / верх нижнего) сдвигаются на +6px в середину стенки,
            // а ладони/ступни остаются на своих нативных UV!
            oter$remapSegmentUv(this.rightArm, 16.0f, 0.0f, 6.75f, true);
            oter$remapSegmentUv(this.rightSleeve, 32.0f, 0.0f, 6.75f, true);
            oter$remapSegmentUv(this.oter$rightForearm, 16.0f, 4.5f, 12.0f, false);
            oter$remapSegmentUv(this.oter$rightForearmSleeve, 32.0f, 4.5f, 12.0f, false);

            oter$remapSegmentUv(this.leftArm, 48.0f, 0.0f, 6.75f, true);
            oter$remapSegmentUv(this.leftSleeve, 48.0f, 0.0f, 6.75f, true);
            oter$remapSegmentUv(this.oter$leftForearm, 48.0f, 4.5f, 12.0f, false);
            oter$remapSegmentUv(this.oter$leftForearmSleeve, 48.0f, 4.5f, 12.0f, false);

            oter$remapSegmentUv(this.rightLeg, 16.0f, 0.0f, 6.75f, true);
            oter$remapSegmentUv(this.rightPants, 32.0f, 0.0f, 6.75f, true);
            oter$remapSegmentUv(this.oter$rightShin, 16.0f, 4.5f, 12.0f, false);
            oter$remapSegmentUv(this.oter$rightShinPants, 32.0f, 4.5f, 12.0f, false);

            oter$remapSegmentUv(this.leftLeg, 48.0f, 0.0f, 6.75f, true);
            oter$remapSegmentUv(this.leftPants, 48.0f, 0.0f, 6.75f, true);
            oter$remapSegmentUv(this.oter$leftShin, 48.0f, 4.5f, 12.0f, false);
            oter$remapSegmentUv(this.oter$leftShinPants, 48.0f, 4.5f, 12.0f, false);
        }
    }

    @Override
    public void oter$prepareFirstPersonHand(boolean rightHand, boolean sleeveVisible) {
        if (!this.oter$hasSegments) return;
        if (rightHand) {
            this.oter$rightForearm.resetPose();
            this.oter$rightForearmSleeve.visible = sleeveVisible;
        } else {
            this.oter$leftForearm.resetPose();
            this.oter$leftForearmSleeve.visible = sleeveVisible;
        }
    }

    @Inject(
            method = "setupAnim(Lnet/minecraft/client/renderer/entity/state/AvatarRenderState;)V",
            at = @At("TAIL")
    )
    private void oter$applyCustomPose(AvatarRenderState state, CallbackInfo ci) {
        if (!this.oter$hasSegments) return;

        this.oter$rightForearm.resetPose();
        this.oter$leftForearm.resetPose();
        this.oter$rightShin.resetPose();
        this.oter$leftShin.resetPose();

        this.oter$rightForearmSleeve.visible = this.rightSleeve.visible;
        this.oter$leftForearmSleeve.visible = this.leftSleeve.visible;
        this.oter$rightShinPants.visible = this.rightPants.visible;
        this.oter$leftShinPants.visible = this.leftPants.visible;

        if (state.isPassenger
                || state.pose == Pose.SLEEPING
                || state.pose == Pose.FALL_FLYING
                || state.pose == Pose.SWIMMING) {
            return;
        }

        if (!(state instanceof AvatarRenderStateExt ext)) return;

        UUID uuid = ext.oter$getPlayerUuid();
        if (uuid == null) return;

        float pt = ext.oter$getPartialTick();

        Function3<UUID, Float, MutableThirdPersonPoseSnapshot, Boolean> pop =
                OterAnimationBridge.INSTANCE.getPopulatePoseProvider();
        if (pop != null && Boolean.TRUE.equals(pop.invoke(uuid, pt, this.oter$poseScratch))) {
            if (!oter$loggedActive) {
                oter$loggedActive = true;
                Maniaccore.Companion.getLOGGER().info("[OterEmotes] 3rd-person seamless segmented rig active for {}", uuid);
            }

            oter$applyMutablePart(this.body, this.oter$poseScratch.getBody());
            oter$applyMutablePart(this.head, this.oter$poseScratch.getHead());
            oter$applyMutablePart(this.rightArm, this.oter$poseScratch.getRightUpperArm());
            oter$applyMutablePart(this.oter$rightForearm, this.oter$poseScratch.getRightForearm());
            oter$applyMutablePart(this.leftArm, this.oter$poseScratch.getLeftUpperArm());
            oter$applyMutablePart(this.oter$leftForearm, this.oter$poseScratch.getLeftForearm());
            oter$applyMutablePart(this.rightLeg, this.oter$poseScratch.getRightThigh());
            oter$applyMutablePart(this.oter$rightShin, this.oter$poseScratch.getRightShin());
            oter$applyMutablePart(this.leftLeg, this.oter$poseScratch.getLeftThigh());
            oter$applyMutablePart(this.oter$leftShin, this.oter$poseScratch.getLeftShin());
            return;
        }

        Function2<UUID, Float, ThirdPersonPoseSnapshot> provider = OterAnimationBridge.INSTANCE.getThirdPersonPoseProvider();
        if (provider == null) return;

        ThirdPersonPoseSnapshot pose = provider.invoke(uuid, pt);
        if (pose == null) return;

        if (!oter$loggedActive) {
            oter$loggedActive = true;
            Maniaccore.Companion.getLOGGER().info("[OterEmotes] 3rd-person seamless segmented rig active for {}", uuid);
        }

        oter$applyPart(this.body, pose.getBody());
        oter$applyPart(this.head, pose.getHead());
        oter$applyPart(this.rightArm, pose.getRightUpperArm());
        oter$applyPart(this.oter$rightForearm, pose.getRightForearm());
        oter$applyPart(this.leftArm, pose.getLeftUpperArm());
        oter$applyPart(this.oter$leftForearm, pose.getLeftForearm());
        oter$applyPart(this.rightLeg, pose.getRightThigh());
        oter$applyPart(this.oter$rightShin, pose.getRightShin());
        oter$applyPart(this.leftLeg, pose.getLeftThigh());
        oter$applyPart(this.oter$leftShin, pose.getLeftShin());
    }

    /**
     * Синхронизация удержания предмета в кисти с новым пивотом локтя (0, +4.0px, -0.5px):
     * переносит локальную матрицу в шарнир локтя, вращает по углам предплечья и возвращает
     * координату так, чтобы смещение ItemInHandLayer попадало точно в центр ладони.
     */
    @Inject(
            method = "translateToHand(Lnet/minecraft/client/renderer/entity/state/AvatarRenderState;Lnet/minecraft/world/entity/HumanoidArm;Lcom/mojang/blaze3d/vertex/PoseStack;)V",
            at = @At("TAIL")
    )
    private void oter$applyForearmToHeldItem(AvatarRenderState state, HumanoidArm arm, PoseStack poseStack, CallbackInfo ci) {
        if (!this.oter$hasSegments) return;
        ModelPart forearm = (arm == HumanoidArm.RIGHT) ? this.oter$rightForearm : this.oter$leftForearm;
        if (forearm == null) return;

        if (forearm.xRot != 0.0f || forearm.yRot != 0.0f || forearm.zRot != 0.0f) {
            poseStack.translate(0.0f, ELBOW_PIVOT_Y / 16.0f, ELBOW_PIVOT_Z / 16.0f);
            poseStack.mulPose(new Quaternionf().rotationZYX(forearm.zRot, forearm.yRot, forearm.xRot));
            poseStack.translate(0.0f, -ELBOW_PIVOT_Y / 16.0f, -ELBOW_PIVOT_Z / 16.0f);
        }
    }

    @Unique
    private static void oter$applyMutablePart(ModelPart part, MutableThirdPersonPoseSnapshot.MutablePart p) {
        part.x = p.getXPx();
        part.y = p.getYPx();
        part.z = p.getZPx();
        part.xRot = p.getXRotRad();
        part.yRot = p.getYRotRad();
        part.zRot = p.getZRotRad();
        part.xScale = p.getScaleX();
        part.yScale = p.getScaleY();
        part.zScale = p.getScaleZ();
    }

    @Unique
    private static void oter$applyPart(ModelPart part, ThirdPersonPartPose p) {
        part.x = p.getXPx();
        part.y = p.getYPx();
        part.z = p.getZPx();
        part.xRot = p.getXRotRad();
        part.yRot = p.getYRotRad();
        part.zRot = p.getZRotRad();
        part.xScale = p.getScaleX();
        part.yScale = p.getScaleY();
        part.zScale = p.getScaleZ();
    }

    @Unique
    @SuppressWarnings("unchecked")
    private static void oter$remapSegmentUv(ModelPart part, float vBasePx, float yStartPx, float yEndPx, boolean isUpper) {
        try {
            List<ModelPart.Cube> cubes = null;
            for (Field f : ModelPart.class.getDeclaredFields()) {
                if (List.class.isAssignableFrom(f.getType())) {
                    f.setAccessible(true);
                    Object val = f.get(part);
                    if (val instanceof List<?> list && !list.isEmpty() && list.get(0) instanceof ModelPart.Cube) {
                        cubes = (List<ModelPart.Cube>) list;
                        break;
                    }
                }
            }
            if (cubes == null) return;

            float vTop = (vBasePx + 4.0f + yStartPx) / 64.0f;
            float vBot = (vBasePx + 4.0f + yEndPx) / 64.0f;

            for (ModelPart.Cube cube : cubes) {
                float spanY = cube.maxY - cube.minY;
                if (spanY < 1e-4f) continue;

                for (ModelPart.Polygon poly : cube.polygons) {
                    float ny = poly.normal().y();
                    ModelPart.Vertex[] verts = poly.vertices();

                    if (Math.abs(ny) < 0.5f) {
                        for (int i = 0; i < verts.length; i++) {
                            float t = (verts[i].y() - cube.minY) / spanY;
                            if (t < 0.002f) t = 0.002f;
                            if (t > 0.998f) t = 0.998f;
                            float mappedV = vTop + (vBot - vTop) * t;
                            verts[i] = verts[i].remap(verts[i].u(), mappedV);
                        }
                    } else if ((isUpper && ny < -0.5f) || (!isUpper && ny > 0.5f)) {
                        // Внутренний срез сустава: сворачиваем UV в одну точку кожи,
                        // чтобы край рукава/штанов не дублировался внутри локтя/колена
                        float safeU = verts[0].u();
                        float safeV = (vBasePx + 7.0f) / 64.0f;
                        for (int i = 0; i < verts.length; i++) {
                            verts[i] = verts[i].remap(safeU, safeV);
                        }
                    }
                }
            }
        } catch (Throwable ignored) {
        }
    }
}