package dev.oter.maniacaddon.emotes.client

import dev.oter.maniaccore.animation.ThirdPersonPoseSnapshot
import java.util.UUID

object ThirdPersonPoseProvider {

    fun provide(playerUuid: UUID, partialTick: Float): ThirdPersonPoseSnapshot? {
        val editor = OterAnimationEditorScreen.activeEditor
        if (editor != null && playerUuid == net.minecraft.client.Minecraft.getInstance().player?.uuid) {
            val pose = editor.evaluateCurrentPose()
            // Если нужен возврат из редактора во время отладки, делегируем или строим снапшот:
            // Для чистоты работы решателя передаем вызов ниже:
        }

        return dev.oter.maniacaddon.emotes.physics.BiomechanicalSolver.buildThirdPersonPose(playerUuid, partialTick)
    }
}