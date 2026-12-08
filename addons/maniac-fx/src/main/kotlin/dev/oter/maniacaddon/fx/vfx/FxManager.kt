package dev.oter.maniacaddon.fx.vfx

import dev.oter.maniacaddon.fx.common.FxEffectSpec
import dev.oter.maniacaddon.fx.common.FxPresetLibrary
import dev.oter.maniacaddon.fx.common.ManiacFxApi
import dev.oter.maniacaddon.fx.config.FxConfig
import dev.oter.maniacaddon.fx.opt.AdaptiveFpsGovernor
import dev.oter.maniacaddon.fx.opt.ShaderCompat
import dev.oter.maniacaddon.fx.render.ParticlePool
import dev.oter.maniacaddon.fx.render.TrailPool
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.GuiGraphics
import net.minecraft.world.phys.AABB
import kotlin.math.max
import kotlin.math.sin

object FxManager : ManiacFxApi.RuntimeBridge {
    private val effects = ArrayList<ActiveEffect>(32)
    private val customEffects = ArrayList<CustomFxInstance>(32)
    private var nextHandleId = 1
    private var globalTime = 0f

    var activeCount: Int = 0
        private set
    var culledThisFrame: Int = 0
        internal set

    var cameraTrauma: Float = 0f
        private set
    private var flashR = 1f
    private var flashG = 1f
    private var flashB = 1f
    private var flashAlpha = 0f

    fun spawn(
        presetId: String,
        x: Double,
        y: Double,
        z: Double,
        scale: Float = 1f,
        durationOverride: Float = -1f,
        followEntityId: Int = -1
    ): Boolean {
        // Пользовательский пресет из редактора имеет приоритет даже над встроенным с тем же id
        val userSpec = FxPresetLibrary.get(presetId)
        if (userSpec != null && (!userSpec.builtIn || FxPreset.find(presetId) == null)) {
            playSpecInternal(userSpec, x, y, z, scale, durationOverride, followEntityId)
            return true
        }
        val preset = FxPreset.find(presetId) ?: return false
        val dur = if (durationOverride > 0f) durationOverride else preset.defaultDuration
        effects.add(ActiveEffect(preset, x, y, z, scale.coerceIn(0.2f, 5f), dur, followEntityId))
        activeCount = effects.size + customEffects.size
        return true
    }

    override fun playPreset(id: String, x: Double, y: Double, z: Double, scale: Float, duration: Float): Int {
        val spec = FxPresetLibrary.get(id)
        if (spec != null && (!spec.builtIn || FxPreset.find(id) == null)) {
            return playSpecInternal(spec, x, y, z, scale, duration, -1)
        }
        val preset = FxPreset.find(id)
        if (preset != null) {
            val dur = if (duration > 0f) duration else preset.defaultDuration
            effects.add(ActiveEffect(preset, x, y, z, scale.coerceIn(0.2f, 5f), dur, -1))
            activeCount = effects.size + customEffects.size
            return 0
        }
        return -1
    }

    override fun playSpec(spec: FxEffectSpec, x: Double, y: Double, z: Double, scale: Float, duration: Float): Int =
        playSpecInternal(spec, x, y, z, scale, duration, -1)

    override fun attachToEntity(entityId: Int, id: String, scale: Float, duration: Float): Int {
        val spec = FxPresetLibrary.get(id) ?: return -1
        return playSpecInternal(spec, 0.0, 0.0, 0.0, scale, duration, entityId)
    }

    override fun attachSpecToEntity(entityId: Int, spec: FxEffectSpec, scale: Float, duration: Float): Int =
        playSpecInternal(spec, 0.0, 0.0, 0.0, scale, duration, entityId)

    override fun stopHandle(handleId: Int) {
        customEffects.removeAll { it.handleId == handleId }
        activeCount = effects.size + customEffects.size
    }

    override fun detachEntity(entityId: Int) {
        effects.removeAll { it.followEntityId == entityId }
        customEffects.removeAll { it.followEntityId == entityId }
        activeCount = effects.size + customEffects.size
    }

    private fun playSpecInternal(
        spec: FxEffectSpec,
        x: Double, y: Double, z: Double,
        scale: Float, duration: Float, followEntityId: Int
    ): Int {
        val id = nextHandleId++
        customEffects.add(CustomFxInstance(id, spec, x, y, z, scale.coerceIn(0.1f, 6f), duration, followEntityId))
        activeCount = effects.size + customEffects.size
        return id
    }

    fun clearAll() {
        for (fx in effects) fx.cleanup()
        effects.clear()
        customEffects.clear()
        ParticlePool.clear()
        TrailPool.clear()
        cameraTrauma = 0f
        flashAlpha = 0f
        activeCount = 0
    }

    fun tick(dt: Float) {
        val mc = Minecraft.getInstance()
        val level = mc.level ?: return
        val cam = mc.gameRenderer.mainCamera.position()
        globalTime += dt

        val maxDist = FxConfig.current.maxViewDistance * AdaptiveFpsGovernor.activeTier.maxDistMultiplier
        val maxDistSq = maxDist * maxDist

        var i = 0
        while (i < effects.size) {
            val fx = effects[i]
            if (fx.followEntityId >= 0) {
                level.getEntity(fx.followEntityId)?.let { ent ->
                    fx.x = ent.x; fx.y = ent.y; fx.z = ent.z
                }
            }
            val dx = (fx.x - cam.x).toFloat()
            val dy = (fx.y - cam.y).toFloat()
            val dz = (fx.z - cam.z).toFloat()
            val distSq = dx * dx + dy * dy + dz * dz

            if (distSq <= maxDistSq) {
                applyImpulse(fx.tick(dt, distSq))
            } else {
                fx.age += dt
            }
            if (fx.isFinished) {
                fx.cleanup()
                effects.removeAt(i)
            } else i++
        }

        var c = 0
        while (c < customEffects.size) {
            val fx = customEffects[c]
            if (fx.followEntityId >= 0) {
                level.getEntity(fx.followEntityId)?.let { ent ->
                    fx.x = ent.x; fx.y = ent.y; fx.z = ent.z
                }
            }
            val dx = (fx.x - cam.x).toFloat()
            val dy = (fx.y - cam.y).toFloat()
            val dz = (fx.z - cam.z).toFloat()
            val distSq = dx * dx + dy * dy + dz * dz

            if (distSq <= maxDistSq) {
                applyImpulse(fx.tick(dt, distSq))
            } else {
                fx.age += dt
            }
            if (fx.isFinished) {
                customEffects.removeAt(c)
            } else c++
        }

        activeCount = effects.size + customEffects.size
        ParticlePool.tick(dt, level, globalTime)
        TrailPool.tick(dt)

        cameraTrauma = (cameraTrauma - dt * 2.1f).coerceAtLeast(0f)
        flashAlpha = (flashAlpha - dt * 2.6f).coerceAtLeast(0f)
    }

    private fun applyImpulse(imp: ScreenImpulse?) {
        if (imp == null) return
        if (imp.shake > 0f) {
            cameraTrauma = max(cameraTrauma, imp.shake * FxConfig.current.cameraShakeScale)
        }
        if (imp.flashAlpha > 0f && FxConfig.current.screenEffectsEnabled) {
            flashR = imp.flashR; flashG = imp.flashG; flashB = imp.flashB
            flashAlpha = max(flashAlpha, imp.flashAlpha)
        }
    }

    fun forEachVisible(
        camX: Double, camY: Double, camZ: Double,
        isVisible: (AABB) -> Boolean,
        action: (ActiveEffect) -> Unit
    ) {
        val maxDist = FxConfig.current.maxViewDistance * AdaptiveFpsGovernor.activeTier.maxDistMultiplier
        val maxDistSq = maxDist * maxDist
        var culled = 0

        for (i in 0 until effects.size) {
            val fx = effects[i]
            val dx = (fx.x - camX).toFloat()
            val dy = (fx.y - camY).toFloat()
            val dz = (fx.z - camZ).toFloat()
            if (dx * dx + dy * dy + dz * dz > maxDistSq) {
                culled++; continue
            }
            val r = fx.preset.boundingRadius * fx.scale
            val box = AABB(fx.x - r, fx.y - r, fx.z - r, fx.x + r, fx.y + r + 8.0, fx.z + r)
            if (!isVisible(box)) {
                culled++; continue
            }
            action(fx)
        }
        culledThisFrame = culled
    }

    fun forEachVisibleCustom(
        camX: Double, camY: Double, camZ: Double,
        isVisible: (AABB) -> Boolean,
        action: (CustomFxInstance) -> Unit
    ) {
        val maxDist = FxConfig.current.maxViewDistance * AdaptiveFpsGovernor.activeTier.maxDistMultiplier
        val maxDistSq = maxDist * maxDist
        var culled = 0

        for (i in 0 until customEffects.size) {
            val fx = customEffects[i]
            val dx = (fx.x - camX).toFloat()
            val dy = (fx.y - camY).toFloat()
            val dz = (fx.z - camZ).toFloat()
            if (dx * dx + dy * dy + dz * dz > maxDistSq) {
                culled++; continue
            }
            val r = fx.spec.boundingRadius * fx.scale
            val box = AABB(fx.x - r, fx.y - r, fx.z - r, fx.x + r, fx.y + r + 8.0, fx.z + r)
            if (!isVisible(box)) {
                culled++; continue
            }
            action(fx)
        }
        culledThisFrame += culled
    }

    fun getShakeOffsetAngles(): Pair<Float, Float> {
        if (cameraTrauma <= 0.001f) return 0f to 0f
        val amt = cameraTrauma * cameraTrauma
        val yaw = sin(globalTime * 47.0f) * amt * 2.4f
        val pitch = sin(globalTime * 59.0f + 1.3f) * amt * 1.9f
        return yaw to pitch
    }

    fun renderScreenImpulse(gui: GuiGraphics) {
        if (!FxConfig.current.screenEffectsEnabled || flashAlpha <= 0.01f) return
        val mult = if (ShaderCompat.isShaderPackActive()) 0.45f else 1.0f
        val a = ((flashAlpha * mult).coerceIn(0f, 0.55f) * 255f).toInt()
        val r = (flashR * 255f).toInt()
        val g = (flashG * 255f).toInt()
        val b = (flashB * 255f).toInt()
        val color = (a shl 24) or (r shl 16) or (g shl 8) or b
        gui.fill(0, 0, gui.guiWidth(), gui.guiHeight(), color)
    }
}