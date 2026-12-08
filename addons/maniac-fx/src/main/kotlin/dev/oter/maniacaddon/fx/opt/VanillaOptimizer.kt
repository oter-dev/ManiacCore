package dev.oter.maniacaddon.fx.opt

import dev.oter.maniacaddon.fx.config.FxConfig
import net.minecraft.client.CloudStatus
import net.minecraft.client.Minecraft
import net.minecraft.server.level.ParticleStatus

/**
 * Безопасный клиентский оптимизатор ванильного рендера:
 * НЕ трогает renderDistance и graphicsMode во время игры (чтобы не вызывать лаги перестройки чанков),
 * меняет только безопасные параметры (частицы, тени сущностей, облака, дальность сущностей)
 * и полностью восстанавливает исходные значения пользователя при unload().
 */
object VanillaOptimizer {
    private var captured = false
    private var origParticles: ParticleStatus? = null
    private var origEntityShadows: Boolean? = null
    private var origClouds: CloudStatus? = null
    private var origEntityDistance: Double? = null

    private var tickCounter = 0

    fun captureDefaults() {
        if (captured) return
        val opts = Minecraft.getInstance().options
        origParticles = opts.particles().get()
        origEntityShadows = opts.entityShadows().get()
        origClouds = opts.cloudStatus().get()
        origEntityDistance = opts.entityDistanceScaling().get()
        captured = true
    }

    fun tick() {
        if (!FxConfig.current.autoOptimizeVanilla) return
        tickCounter++
        if (tickCounter % 40 != 0) return // раз в 2 секунды

        val mc = Minecraft.getInstance()
        if (mc.level == null) return
        captureDefaults()

        val opts = mc.options
        val tier = AdaptiveFpsGovernor.activeTier

        when (tier) {
            RenderTier.ULTRA, RenderTier.HIGH -> {
                origParticles?.let { if (opts.particles().get() != it) opts.particles().set(it) }
                origEntityShadows?.let { if (opts.entityShadows().get() != it) opts.entityShadows().set(it) }
                origClouds?.let { if (opts.cloudStatus().get() != it) opts.cloudStatus().set(it) }
                origEntityDistance?.let { if (opts.entityDistanceScaling().get() != it) opts.entityDistanceScaling().set(it) }
            }
            RenderTier.BALANCED -> {
                if (opts.particles().get() == ParticleStatus.ALL) {
                    opts.particles().set(ParticleStatus.DECREASED)
                }
                origEntityShadows?.let { opts.entityShadows().set(it) }
                origEntityDistance?.let { opts.entityDistanceScaling().set(it.coerceAtMost(0.85)) }
            }
            RenderTier.PERFORMANCE -> {
                opts.particles().set(ParticleStatus.DECREASED)
                opts.entityShadows().set(false)
                if (opts.cloudStatus().get() == CloudStatus.FANCY) {
                    opts.cloudStatus().set(CloudStatus.FAST)
                }
                opts.entityDistanceScaling().set(0.65)
            }
            RenderTier.POTATO -> {
                opts.particles().set(ParticleStatus.MINIMAL)
                opts.entityShadows().set(false)
                opts.cloudStatus().set(CloudStatus.OFF)
                opts.entityDistanceScaling().set(0.5)
            }
        }
    }

    fun restoreDefaults() {
        if (!captured) return
        val opts = Minecraft.getInstance().options
        origParticles?.let { opts.particles().set(it) }
        origEntityShadows?.let { opts.entityShadows().set(it) }
        origClouds?.let { opts.cloudStatus().set(it) }
        origEntityDistance?.let { opts.entityDistanceScaling().set(it) }
        captured = false
    }
}