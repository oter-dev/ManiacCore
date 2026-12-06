package dev.oter.maniacaddon.emotes

import com.mojang.math.Axis
import dev.oter.maniaccore.api.ManiacApi
import net.minecraft.client.Minecraft
import net.minecraft.world.InteractionHand
import net.neoforged.neoforge.client.event.ClientTickEvent
import net.neoforged.neoforge.client.event.InputEvent
import net.neoforged.neoforge.client.event.RenderHandEvent
import org.lwjgl.glfw.GLFW
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.cos
import kotlin.math.sin

object EmotesClientSystem {
    data class ActiveEmote(
        val emote: EmoteType,
        val startMs: Long,
        val durationMs: Long
    )

    private val activeEmotes = ConcurrentHashMap<UUID, ActiveEmote>()

    private fun getWindowHandle(): Long = runCatching {
        val w = Minecraft.getInstance().window ?: return 0L
        val f = runCatching { w::class.java.getDeclaredField("window") }.getOrNull()
            ?: w::class.java.getDeclaredField("handle")
        f.isAccessible = true
        f.getLong(w)
    }.getOrDefault(0L)

    fun playEmote(playerId: UUID, emote: EmoteType) {
        val durationMs = emote.durationTicks * 50L
        activeEmotes[playerId] = ActiveEmote(emote, System.currentTimeMillis(), durationMs)

        val mc = Minecraft.getInstance()
        val level = mc.level ?: return
        val player = level.getPlayerByUUID(playerId) ?: return

        if (player.uuid == mc.player?.uuid) {
            ManiacApi.hubOrNull()?.showToast("Эмоция: ${emote.displayName}", dev.oter.maniaccore.api.ui.ToastKind.INFO)
        }
    }

    fun onClientTick(event: ClientTickEvent.Post) {
        val mc = Minecraft.getInstance()
        val now = System.currentTimeMillis()
        activeEmotes.entries.removeIf { now > it.value.startMs + it.value.durationMs }

        val level = mc.level
        if (level != null) {
            for ((uuid, anim) in activeEmotes) {
                val p = level.getPlayerByUUID(uuid) ?: continue
                if (now <= anim.startMs + anim.durationMs) {
                    level.addParticle(net.minecraft.core.particles.ParticleTypes.HAPPY_VILLAGER, p.x, p.y + p.bbHeight + 0.2, p.z, 0.0, 0.02, 0.0)
                }
            }
        }
    }

    // Надежное открытие барабана эмоций по клавише H через системный ивент NeoForge
    fun onKeyInput(event: InputEvent.Key) {
        if (event.key == GLFW.GLFW_KEY_H && event.action == GLFW.GLFW_PRESS) {
            val mc = Minecraft.getInstance()
            if (mc.player != null && mc.screen == null && ManiacApi.ventsOrNull()?.isLocalPlayerInVent() != true) {
                mc.setScreen(EmoteWheelScreen())
            }
        }
    }

    fun onRenderHand(event: RenderHandEvent) {
        if (event.hand != InteractionHand.MAIN_HAND) return
        val mc = Minecraft.getInstance()
        val player = mc.player ?: return
        val anim = activeEmotes[player.uuid] ?: return

        val now = System.currentTimeMillis()
        val elapsed = now - anim.startMs
        if (elapsed > anim.durationMs) return

        val weight = ((anim.durationMs - elapsed) / 250f).coerceIn(0f, 1f) * (elapsed / 200f).coerceIn(0f, 1f)
        val timeSec = elapsed / 1000f

        val poseStack = event.poseStack
        if (anim.emote == EmoteType.WAVE) {
            poseStack.translate(0.0, 0.25 * weight, -0.2 * weight)
            poseStack.mulPose(Axis.XP.rotationDegrees(-45f * weight))
            poseStack.mulPose(Axis.ZP.rotationDegrees(sin(timeSec * 11.0f) * 22f * weight))
        } else if (anim.emote == EmoteType.PANIC) {
            poseStack.translate(
                (sin(timeSec * 25f) * 0.08 * weight).toFloat(),
                (0.15 + cos(timeSec * 20f) * 0.12 * weight).toFloat(),
                -0.1f * weight
            )
        }
    }
}