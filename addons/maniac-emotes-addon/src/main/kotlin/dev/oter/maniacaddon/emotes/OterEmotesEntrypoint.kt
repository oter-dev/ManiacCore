package dev.oter.maniacaddon.emotes

import dev.oter.maniacaddon.emotes.client.AnimationStateManager
import dev.oter.maniacaddon.emotes.client.FirstPersonHandAnimator
import dev.oter.maniacaddon.emotes.client.OterEmoteWheelScreen
import dev.oter.maniacaddon.emotes.client.ThirdPersonPoseProvider
import dev.oter.maniacaddon.emotes.content.OterAnimations
import dev.oter.maniaccore.animation.OterAnimationBridge
import dev.oter.maniaccore.api.addon.ManiacAddonContext
import dev.oter.maniaccore.api.addon.ManiacAddonEntrypoint
import kotlinx.coroutines.CoroutineScope
import net.minecraft.client.Minecraft
import net.neoforged.neoforge.client.event.ClientTickEvent
import net.neoforged.neoforge.client.event.InputEvent
import net.neoforged.neoforge.client.event.RenderHandEvent
import net.neoforged.neoforge.common.NeoForge
import org.lwjgl.glfw.GLFW
import java.util.function.Consumer

class OterEmotesEntrypoint : ManiacAddonEntrypoint {

    @Volatile
    private var active = false
    private var registered = false

    private val builtinOrder = listOf("greet", "panic", "point", "survey")

    override suspend fun load(context: ManiacAddonContext, scope: CoroutineScope) {
        context.onClient {
            active = true
            context.logger.info("OterEmotes Biomechanical Engine v2 initialized on client.")

            OterAnimationBridge.onClientEmoteSync = { uuid, ord, _ ->
                if (active) {
                    val emoteId = builtinOrder.getOrNull(ord)
                    if (emoteId != null) {
                        val dur = OterAnimations.clips[emoteId]?.durationSec ?: 2.8f
                        AnimationStateManager.triggerEmote(uuid, emoteId, dur)
                    } else if (ord < 0) {
                        AnimationStateManager.getOrCreate(uuid).stopEmote()
                    }
                }
            }

            OterAnimationBridge.thirdPersonPoseProvider = { uuid, pt ->
                if (active) ThirdPersonPoseProvider.provide(uuid, pt) else null
            }

            if (!registered) {
                registered = true
                NeoForge.EVENT_BUS.addListener(Consumer<ClientTickEvent.Pre> {
                    if (active) AnimationStateManager.onClientPreTick()
                })
                NeoForge.EVENT_BUS.addListener(Consumer<ClientTickEvent.Post> { e ->
                    if (active) AnimationStateManager.onClientTick(e)
                })
                NeoForge.EVENT_BUS.addListener(Consumer<RenderHandEvent> { e ->
                    if (active) FirstPersonHandAnimator.onRenderHand(e)
                })
                NeoForge.EVENT_BUS.addListener(Consumer<InputEvent.Key> { e ->
                    if (active && e.key == GLFW.GLFW_KEY_B && e.action == GLFW.GLFW_PRESS) {
                        val mc = Minecraft.getInstance()
                        if (mc.player != null && mc.screen == null) {
                            mc.setScreen(OterEmoteWheelScreen())
                        }
                    }
                })
            }
        }
    }

    override suspend fun unload(context: ManiacAddonContext) {
        active = false
        OterAnimationBridge.thirdPersonPoseProvider = null
        OterAnimationBridge.onClientEmoteSync = null
        AnimationStateManager.clearAll()
    }
}