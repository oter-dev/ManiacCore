package dev.oter.maniaccore.client

import dev.oter.maniaccore.Maniaccore
import dev.oter.maniaccore.api.ManiacApi
import net.minecraft.client.Minecraft
import net.minecraft.core.particles.ParticleTypes
import java.util.UUID
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

object BlixWorldOrbManager {
    private data class WorldOrb(
        val sx: Double,
        val sy: Double,
        val sz: Double,
        val targetUuid: UUID,
        val createdMs: Long,
        val durationMs: Long
    )

    private val orbs = CopyOnWriteArrayList<WorldOrb>()

    fun initNetwork() {
        ManiacApi.network().onClient(Maniaccore.MOD_ID, "blix_world_orbs") { _, payload ->
            val targetUuid = runCatching { UUID.fromString(payload.get("targetUuid")?.asString) }.getOrNull() ?: return@onClient
            val x = payload.get("x")?.asDouble ?: return@onClient
            val y = payload.get("y")?.asDouble ?: return@onClient
            val z = payload.get("z")?.asDouble ?: return@onClient
            val amount = payload.get("amount")?.asInt ?: 10
            val count = (amount / 10).coerceIn(4, 14)
            val now = System.currentTimeMillis()

            for (i in 0 until count) {
                val angle = Random.nextDouble(0.0, Math.PI * 2.0)
                val dist = Random.nextDouble(1.1, 2.2)
                orbs += WorldOrb(
                    sx = x + cos(angle) * dist,
                    sy = y + Random.nextDouble(0.2, 1.4),
                    sz = z + sin(angle) * dist,
                    targetUuid = targetUuid,
                    createdMs = now + i * 35L,
                    durationMs = 650L + i * 30L
                )
            }
        }
    }

    fun tickClient() {
        val mc = Minecraft.getInstance()
        val level = mc.level ?: return
        val now = System.currentTimeMillis()

        orbs.removeIf { orb ->
            if (now > orb.createdMs + orb.durationMs) return@removeIf true
            if (now < orb.createdMs) return@removeIf false

            val target = level.getPlayerByUUID(orb.targetUuid) ?: return@removeIf true
            val t = ((now - orb.createdMs).toDouble() / orb.durationMs.toDouble()).coerceIn(0.0, 1.0)
            val eased = t * t * (3.0 - 2.0 * t)
            val tx = target.x
            val ty = target.y + 1.0
            val tz = target.z

            val px = orb.sx + (tx - orb.sx) * eased
            val py = orb.sy + (ty - orb.sy) * eased + sin(t * Math.PI) * 0.45
            val pz = orb.sz + (tz - orb.sz) * eased

            level.addParticle(ParticleTypes.END_ROD, px, py, pz, 0.0, 0.01, 0.0)
            if (t < 0.7) {
                level.addParticle(ParticleTypes.ENCHANT, px, py, pz, 0.0, 0.04, 0.0)
            }
            false
        }
    }
}