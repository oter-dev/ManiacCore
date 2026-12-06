package dev.oter.maniacaddon.emotes

import com.mojang.blaze3d.platform.InputConstants
import com.mojang.math.Axis
import dev.oter.maniaccore.api.ManiacApi
import net.minecraft.client.KeyMapping
import net.minecraft.client.Minecraft
import net.minecraft.client.model.PlayerModel
import net.minecraft.client.player.AbstractClientPlayer
import net.minecraft.client.renderer.entity.player.PlayerRenderer
import net.minecraft.resources.ResourceLocation
import net.minecraft.world.InteractionHand
import net.minecraft.world.entity.player.Player
import net.neoforged.neoforge.client.event.ClientTickEvent
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent
import net.neoforged.neoforge.client.event.RenderHandEvent
import net.neoforged.neoforge.client.event.RenderLivingEvent
import org.lwjgl.glfw.GLFW
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

object EmotesClientSystem {
    data class ActiveEmote(
        val emote: EmoteType,
        val startMs: Long,
        val durationMs: Long
    )

    private val activeEmotes = ConcurrentHashMap<UUID, ActiveEmote>()

    // Клавиша вызова барабана эмоций (по умолчанию клавиша H)
    val EMOTE_KEY = KeyMapping(
        "key.maniacemotes.wheel",
        InputConstants.Type.KEYSYM,
        GLFW.GLFW_KEY_H,
        KeyMapping.Category(ResourceLocation.fromNamespaceAndPath(EmoteNetworkManager.ADDON_ID, "emotes"))
    )

    fun registerKeys(event: RegisterKeyMappingsEvent) {
        event.register(EMOTE_KEY)
    }

    fun playEmote(playerId: UUID, emote: EmoteType) {
        val durationMs = emote.durationTicks * 50L
        activeEmotes[playerId] = ActiveEmote(emote, System.currentTimeMillis(), durationMs)
    }

    fun onClientTick(event: ClientTickEvent.Post) {
        val mc = Minecraft.getInstance()
        val now = System.currentTimeMillis()

        // Очистка завершенных анимаций
        activeEmotes.entries.removeIf { now > it.value.startMs + it.value.durationMs }

        // Открытие экрана колеса по бинду (H)
        if (mc.player != null && mc.screen == null && ManiacApi.ventsOrNull()?.isLocalPlayerInVent() != true) {
            while (EMOTE_KEY.consumeClick()) {
                mc.setScreen(EmoteWheelScreen())
            }
        }
    }

    // --- ПРОЦЕДУРНАЯ АНИМАЦИЯ ОТ 3-ГО ЛИЦА ---
    // Срабатывает прямо перед отправкой модели в буфер отрисовки
    fun onRenderLivingPre(event: RenderLivingEvent.Pre<*, *>) {
        val player = event.entity as? AbstractClientPlayer ?: return
        val anim = activeEmotes[player.uuid] ?: return
        val renderer = event.renderer as? PlayerRenderer ?: return
        val model: PlayerModel<*> = renderer.model

        val now = System.currentTimeMillis()
        val elapsed = now - anim.startMs
        if (elapsed > anim.durationMs) return

        // Вычисляем гладкую огибающую (плавное появление за 200мс, затухание за 250мс)
        val fadeIn = (elapsed / 200f).coerceIn(0f, 1f)
        val fadeOut = ((anim.durationMs - elapsed) / 250f).coerceIn(0f, 1f)
        val weight = fadeIn * fadeOut

        val timeSec = elapsed / 1000f

        when (anim.emote) {
            EmoteType.WAVE -> {
                // Поднимаем руку вверх и в сторону
                val targetXRot = -2.35f
                val targetZRot = 0.55f
                model.rightArm.xRot = lerp(model.rightArm.xRot, targetXRot, weight)
                model.rightArm.zRot = lerp(model.rightArm.zRot, targetZRot, weight)

                // Махи рукой влево-вправо с помощью синусоиды
                val waveFrequency = 11.0f // Частота махания
                val waveAmplitude = 0.42f // Амплитуда
                model.rightArm.zRot += sin(timeSec * waveFrequency) * waveAmplitude * weight
                model.rightArm.yRot += cos(timeSec * waveFrequency) * 0.18f * weight
            }

            EmoteType.POINT -> {
                // Вытягиваем руку прямо вперед (угол 90 градусов)
                val targetXRot = -(PI.toFloat() / 2f)
                val targetYRot = -0.15f
                model.rightArm.xRot = lerp(model.rightArm.xRot, targetXRot, weight)
                model.rightArm.yRot = lerp(model.rightArm.yRot, targetYRot, weight)
                // Легкое дрожание руки от напряжения
                model.rightArm.zRot += sin(timeSec * 25f) * 0.03f * weight
            }

            EmoteType.PANIC -> {
                // Панические взмахи и дрожь
                val targetXRot = -2.1f + sin(timeSec * 22f) * 0.35f
                val targetZRot = 0.45f + cos(timeSec * 18f) * 0.30f
                model.rightArm.xRot = lerp(model.rightArm.xRot, targetXRot, weight)
                model.rightArm.zRot = lerp(model.rightArm.zRot, targetZRot, weight)

                // В панике дергается и левая рука!
                val targetLeftXRot = -2.1f + cos(timeSec * 20f) * 0.35f
                model.leftArm.xRot = lerp(model.leftArm.xRot, targetLeftXRot, weight)
            }

            EmoteType.MIDDLE_FINGER -> {
                // Рука вперед и чуть согнута в локте
                val targetXRot = -1.35f
                val targetZRot = 0.15f
                model.rightArm.xRot = lerp(model.rightArm.xRot, targetXRot, weight)
                model.rightArm.zRot = lerp(model.rightArm.zRot, targetZRot, weight)
                // Небольшой покачивающий жест
                model.rightArm.xRot += sin(timeSec * 8f) * 0.08f * weight
            }

            EmoteType.FACEPALM -> {
                // Рука подносится ко лбу
                val targetXRot = -1.95f
                val targetYRot = -0.65f
                val targetZRot = -0.45f
                model.rightArm.xRot = lerp(model.rightArm.xRot, targetXRot, weight)
                model.rightArm.yRot = lerp(model.rightArm.yRot, targetYRot, weight)
                model.rightArm.zRot = lerp(model.rightArm.zRot, targetZRot, weight)
            }

            EmoteType.CHEER -> {
                // Рука победно вскинута вверх
                val targetXRot = -3.0f
                val targetZRot = 0.2f
                model.rightArm.xRot = lerp(model.rightArm.xRot, targetXRot, weight)
                model.rightArm.zRot = lerp(model.rightArm.zRot, targetZRot, weight)
                model.rightArm.yRot += sin(timeSec * 6f) * 0.1f * weight
            }
        }

        // Копируем поворот основы на второй слой скина (рукав), чтобы не было глитчей текстуры
        model.rightSleeve.copyFrom(model.rightArm)
        model.leftSleeve.copyFrom(model.leftArm)
    }

    // --- ПРОЦЕДУРНАЯ АНИМАЦИЯ ОТ 1-ГО ЛИЦА ---
    // Позволяет игроку самому видеть взмах руки на экране
    fun onRenderHand(event: RenderHandEvent) {
        if (event.hand != InteractionHand.MAIN_HAND) return
        val mc = Minecraft.getInstance()
        val player = mc.player ?: return
        val anim = activeEmotes[player.uuid] ?: return

        val now = System.currentTimeMillis()
        val elapsed = now - anim.startMs
        if (elapsed > anim.durationMs) return

        val fadeIn = (elapsed / 200f).coerceIn(0f, 1f)
        val fadeOut = ((anim.durationMs - elapsed) / 250f).coerceIn(0f, 1f)
        val weight = fadeIn * fadeOut
        val timeSec = elapsed / 1000f

        val poseStack = event.poseStack
        if (anim.emote == EmoteType.WAVE) {
            // Поднимаем руку в центр обзора и машем
            poseStack.translate(0.0, 0.25 * weight, -0.2 * weight)
            poseStack.mulPose(Axis.XP.rotationDegrees(-45f * weight))
            poseStack.mulPose(Axis.ZP.rotationDegrees(sin(timeSec * 11.0f) * 22f * weight))
            poseStack.mulPose(Axis.YP.rotationDegrees(cos(timeSec * 11.0f) * 12f * weight))
        } else if (anim.emote == EmoteType.PANIC) {
            // Тряска рук перед глазами
            poseStack.translate(
                (sin(timeSec * 25f) * 0.08 * weight).toFloat(),
                (0.15 + cos(timeSec * 20f) * 0.12 * weight).toFloat(),
                -0.1f * weight
            )
        }
    }

    private fun lerp(start: Float, end: Float, fraction: Float): Float =
        start + fraction * (end - start)
}