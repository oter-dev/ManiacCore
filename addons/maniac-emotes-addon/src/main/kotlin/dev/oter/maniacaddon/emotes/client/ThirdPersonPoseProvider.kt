package dev.oter.maniacaddon.emotes.client

import dev.oter.maniacaddon.emotes.physics.BiomechanicalSolver
import dev.oter.maniaccore.animation.ThirdPersonPoseSnapshot
import java.util.UUID

object ThirdPersonPoseProvider {
    fun provide(playerUuid: UUID, partialTick: Float): ThirdPersonPoseSnapshot =
        BiomechanicalSolver.buildThirdPersonPose(playerUuid, partialTick)
}