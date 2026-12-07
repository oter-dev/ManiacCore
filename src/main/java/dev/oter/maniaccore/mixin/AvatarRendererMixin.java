package dev.oter.maniaccore.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.oter.maniaccore.animation.AvatarRenderStateExt;
import dev.oter.maniaccore.animation.OterSegmentedPlayerModel;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.client.renderer.entity.player.AvatarRenderer;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Avatar;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(AvatarRenderer.class)
public abstract class AvatarRendererMixin<AvatarlikeEntity extends Avatar & net.minecraft.client.entity.ClientAvatarEntity>
        extends LivingEntityRenderer<AvatarlikeEntity, AvatarRenderState, PlayerModel> {

    @Unique private static boolean oter$loggedExtract = false;

    protected AvatarRendererMixin(EntityRendererProvider.Context ctx, PlayerModel model, float shadow) {
        super(ctx, model, shadow);
    }

    @Inject(
            method = "extractRenderState(Lnet/minecraft/world/entity/Avatar;Lnet/minecraft/client/renderer/entity/state/AvatarRenderState;F)V",
            at = @At("TAIL")
    )
    private void oter$captureRenderData(Avatar entity, AvatarRenderState state, float partialTick, CallbackInfo ci) {
        if (!oter$loggedExtract) {
            oter$loggedExtract = true;
            dev.oter.maniaccore.Maniaccore.Companion.getLOGGER().info(
                    "[OterEmotes-DBG] extractRenderState called! entityUuid={}, stateIsExt={}",
                    entity.getUUID(),
                    (state instanceof AvatarRenderStateExt)
            );
        }

        if (state instanceof AvatarRenderStateExt ext) {
            ext.oter$setPartialTick(partialTick);
            ext.oter$setPlayerUuid(entity.getUUID());
        }
    }

    @Inject(
            method = "renderRightHand(Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;ILnet/minecraft/resources/ResourceLocation;Z)V",
            at = @At("HEAD")
    )
    private void oter$resetRightHand(PoseStack ps, SubmitNodeCollector col, int light, ResourceLocation tex, boolean sleeve, CallbackInfo ci) {
        if ((Object) this.getModel() instanceof OterSegmentedPlayerModel seg) {
            seg.oter$prepareFirstPersonHand(true, sleeve);
        }
    }

    @Inject(
            method = "renderLeftHand(Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;ILnet/minecraft/resources/ResourceLocation;Z)V",
            at = @At("HEAD")
    )
    private void oter$resetLeftHand(PoseStack ps, SubmitNodeCollector col, int light, ResourceLocation tex, boolean sleeve, CallbackInfo ci) {
        if ((Object) this.getModel() instanceof OterSegmentedPlayerModel seg) {
            seg.oter$prepareFirstPersonHand(false, sleeve);
        }
    }
}