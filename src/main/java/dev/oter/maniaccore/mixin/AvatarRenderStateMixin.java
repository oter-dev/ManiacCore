package dev.oter.maniaccore.mixin;

import dev.oter.maniaccore.animation.AvatarRenderStateExt;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

import java.util.UUID;

@Mixin(AvatarRenderState.class)
public class AvatarRenderStateMixin implements AvatarRenderStateExt {
    @Unique private float oter$partialTick = 1.0f;
    @Unique private UUID oter$playerUuid;

    @Override
    public float oter$getPartialTick() {
        return oter$partialTick;
    }

    @Override
    public void oter$setPartialTick(float partialTick) {
        this.oter$partialTick = partialTick;
    }

    @Override
    public UUID oter$getPlayerUuid() {
        return oter$playerUuid;
    }

    @Override
    public void oter$setPlayerUuid(UUID uuid) {
        this.oter$playerUuid = uuid;
    }
}