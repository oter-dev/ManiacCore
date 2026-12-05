package dev.oter.maniacaddon.shop

import dev.oter.maniaccore.api.addon.ManiacAddonContext
import dev.oter.maniaccore.api.event.ClientVisualTickEvent
import dev.oter.maniaccore.api.particles.ClientPlayerVisualSnapshot
import dev.oter.maniaccore.api.particles.ParticleBridge
import kotlin.math.cos
import kotlin.math.sin

object CosmeticParticleRenderer {
    fun register(context: ManiacAddonContext) {
        context.events.subscribe<ClientVisualTickEvent>(ownerId = ShopServerController.ADDON_ID) { event ->
            val localSnap = ShopClientState.local.value
            for (player in event.players) {
                val equipped = if (player.isLocal) {
                    localSnap.equippedBySlot
                } else {
                    ShopClientState.remoteVisuals[player.uuid]?.equippedBySlot ?: emptyMap()
                }
                if (equipped.isEmpty()) continue

                val acc = equipped[CosmeticSlot.ACCESSORY]
                val eff = equipped[CosmeticSlot.EFFECT]
                if (acc != null) renderAccessory(acc, player, event.tick, event.particles)
                if (eff != null) renderEffect(eff, player, event.tick, event.particles)
            }
        }
    }

    private fun renderAccessory(id: String, p: ClientPlayerVisualSnapshot, tick: Long, particles: ParticleBridge) {
        when (id) {
            "halo" -> {
                if (tick % 2L != 0L) return
                val angle = (tick * 0.25) % (Math.PI * 2.0)
                val headY = p.y + (if (p.isSneaking) 1.72 else 2.08)
                val r = 0.34
                particles.spawn("end_rod", p.x + cos(angle) * r, headY, p.z + sin(angle) * r, 0.0, 0.005, 0.0)
            }
            "cape_fire" -> {
                if (tick % 3L != 0L) return
                val rad = Math.toRadians(p.yaw.toDouble())
                val backX = sin(rad) * 0.32
                val backZ = -cos(rad) * 0.32
                particles.spawn("small_flame", p.x + backX, p.y + 0.9, p.z + backZ, 0.0, 0.02, 0.0)
            }
            "mask_maniac" -> {
                if (tick % 8L != 0L) return
                val headY = p.y + (if (p.isSneaking) 1.35 else 1.65)
                particles.spawn("crimson_spore", p.x, headY, p.z, 0.0, 0.01, 0.0)
            }
        }
    }

    private fun renderEffect(id: String, p: ClientPlayerVisualSnapshot, tick: Long, particles: ParticleBridge) {
        when (id) {
            "trail_spark" -> {
                if (p.isMoving && tick % 2L == 0L) {
                    particles.spawn("spark", p.x, p.y + 0.12, p.z, 0.0, 0.03, 0.0)
                }
            }
            "aura_blix" -> {
                if (tick % 2L != 0L) return
                val a1 = tick * 0.18
                val a2 = a1 + Math.PI
                val r = 0.65
                particles.spawn("enchant", p.x + cos(a1) * r, p.y + 0.85, p.z + sin(a1) * r, 0.0, 0.03, 0.0)
                particles.spawn("end_rod", p.x + cos(a2) * r, p.y + 0.45, p.z + sin(a2) * r, 0.0, 0.01, 0.0)
            }
            "shadow_mist" -> {
                if (tick % 3L != 0L) return
                val angle = tick * 0.22
                particles.spawn("smoke", p.x + cos(angle) * 0.45, p.y + 0.3, p.z + sin(angle) * 0.45, 0.0, 0.02, 0.0)
            }
        }
    }
}