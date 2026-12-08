package dev.oter.maniacaddon.emotes

import dev.oter.maniacaddon.emotes.client.AnimationStateManager
import dev.oter.maniacaddon.emotes.client.FirstPersonHandAnimator
import dev.oter.maniacaddon.emotes.client.OterEmoteWheelScreen
import dev.oter.maniacaddon.emotes.client.ThirdPersonPoseProvider
import dev.oter.maniacaddon.emotes.content.OterAnimations
import dev.oter.maniacaddon.emotes.physics.BiomechanicalSolver
import dev.oter.maniaccore.animation.OterAnimationBridge
import dev.oter.maniaccore.api.addon.ManiacAddonContext
import dev.oter.maniaccore.api.addon.ManiacAddonEntrypoint
import dev.oter.maniaccore.kinematics.MotionEventBus
import dev.oter.maniaccore.kinematics.MotionEventListener
import kotlinx.coroutines.CoroutineScope
import net.minecraft.client.Minecraft
import net.minecraft.core.BlockPos
import net.minecraft.core.particles.ParticleTypes
import net.minecraft.sounds.SoundSource
import net.neoforged.neoforge.client.event.ClientTickEvent
import net.neoforged.neoforge.client.event.InputEvent
import net.neoforged.neoforge.client.event.RenderHandEvent
import net.neoforged.neoforge.common.NeoForge
import org.lwjgl.glfw.GLFW
import java.util.UUID
import java.util.function.Consumer
import kotlin.math.cos
import kotlin.math.sin

class OterEmotesEntrypoint : ManiacAddonEntrypoint {

    @Volatile
    private var active = false
    private var registered = false

    private val builtinOrder = listOf("greet", "panic", "point", "survey")

    private val motionListener = object : MotionEventListener {
        override fun onFootPlant(uuid: UUID, isLeft: Boolean, worldX: Double, worldY: Double, worldZ: Double, intensity: Float) {
            if (!active) return
            val level = Minecraft.getInstance().level ?: return
            val bio = BiomechanicalSolver.get(uuid)
            val pos = BlockPos.containing(worldX, worldY - 0.1, worldZ)
            val state = level.getBlockState(pos)
            if (!state.fluidState.isEmpty) {
                repeat(3) {
                    level.addParticle(ParticleTypes.SPLASH, worldX, worldY + 0.05, worldZ, 0.0, 0.06, 0.0)
                }
            } else if (bio.sprintBlend > 0.35f || bio.slideCrouchWeight > 0.25f) {
                level.addParticle(ParticleTypes.CLOUD, worldX, worldY + 0.03, worldZ, 0.0, 0.018, 0.0)
            }
        }

        override fun onHardLanding(uuid: UUID, worldX: Double, worldY: Double, worldZ: Double, energy: Float) {
            if (!active) return
            val level = Minecraft.getInstance().level ?: return
            val pos = BlockPos.containing(worldX, worldY - 0.1, worldZ)
            val fallSound = level.getBlockState(pos).soundType.fallSound
            level.playLocalSound(worldX, worldY, worldZ, fallSound, SoundSource.PLAYERS, (0.35f * energy).coerceIn(0.15f, 0.8f), 0.9f, false)

            repeat((4 + (energy * 5f).toInt()).coerceIn(4, 10)) { i ->
                val a = i * (Math.PI * 2.0 / 8.0)
                level.addParticle(
                    ParticleTypes.CAMPFIRE_COSY_SMOKE,
                    worldX + cos(a) * 0.24, worldY + 0.05, worldZ + sin(a) * 0.24,
                    cos(a) * 0.045, 0.022, sin(a) * 0.045
                )
            }
        }
    }

    override suspend fun load(context: ManiacAddonContext, scope: CoroutineScope) {
        context.onClient {
            active = true
            context.logger.info("OterEmotes Biomechanical Engine v3 initialized on client.")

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

            OterAnimationBridge.populatePoseProvider = { uuid, pt, out ->
                if (active) BiomechanicalSolver.populateThirdPersonPose(uuid, pt, out) else false
            }

            OterAnimationBridge.thirdPersonPoseProvider = { uuid, pt ->
                if (active) ThirdPersonPoseProvider.provide(uuid, pt) else null
            }

            MotionEventBus.register(motionListener)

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
        MotionEventBus.unregister(motionListener)
        OterAnimationBridge.populatePoseProvider = null
        OterAnimationBridge.thirdPersonPoseProvider = null
        OterAnimationBridge.onClientEmoteSync = null
        AnimationStateManager.clearAll()
    }
}