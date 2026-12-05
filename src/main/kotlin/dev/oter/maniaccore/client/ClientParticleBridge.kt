package dev.oter.maniaccore.client

import dev.oter.maniaccore.api.particles.ParticleBridge
import net.minecraft.client.Minecraft
import net.minecraft.core.particles.ParticleOptions
import net.minecraft.core.particles.ParticleTypes

object ClientParticleBridge : ParticleBridge {
    private val map: Map<String, ParticleOptions> = mapOf(
        "end_rod" to ParticleTypes.END_ROD,
        "spark" to ParticleTypes.ELECTRIC_SPARK,
        "flame" to ParticleTypes.FLAME,
        "small_flame" to ParticleTypes.SMALL_FLAME,
        "soul_flame" to ParticleTypes.SOUL_FIRE_FLAME,
        "enchant" to ParticleTypes.ENCHANT,
        "smoke" to ParticleTypes.SMOKE,
        "witch" to ParticleTypes.WITCH,
        "crimson_spore" to ParticleTypes.CRIMSON_SPORE,
        "portal" to ParticleTypes.PORTAL
    )

    override fun spawn(
        particleId: String,
        x: Double,
        y: Double,
        z: Double,
        vx: Double,
        vy: Double,
        vz: Double
    ) {
        val level = Minecraft.getInstance().level ?: return
        val type = map[particleId] ?: ParticleTypes.END_ROD
        level.addParticle(type, x, y, z, vx, vy, vz)
    }
}