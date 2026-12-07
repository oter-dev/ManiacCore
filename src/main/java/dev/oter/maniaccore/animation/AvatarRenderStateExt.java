package dev.oter.maniaccore.animation;

import java.util.UUID;

public interface AvatarRenderStateExt {
    float oter$getPartialTick();
    void oter$setPartialTick(float partialTick);
    UUID oter$getPlayerUuid();
    void oter$setPlayerUuid(UUID uuid);
}