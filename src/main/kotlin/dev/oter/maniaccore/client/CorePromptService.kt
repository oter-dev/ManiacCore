package dev.oter.maniaccore.client

import dev.oter.maniaccore.Maniaccore
import dev.oter.maniaccore.api.ManiacApi
import dev.oter.maniaccore.api.game.DormRole
import dev.oter.maniaccore.api.interact.InteractionPromptService
import dev.oter.maniaccore.api.interact.PromptInfo
import dev.oter.maniaccore.api.state.Disposable
import dev.oter.maniaccore.api.ui.HollowTheme
import dev.oter.maniaccore.core.interact.CoreManualPickupHandler
import net.minecraft.client.Minecraft
import net.minecraft.world.entity.item.ItemEntity
import net.minecraft.world.phys.AABB
import java.util.concurrent.CopyOnWriteArrayList

object CorePromptService : InteractionPromptService {
    private data class ProviderEntry(val id: String, val priority: Int, val provider: () -> PromptInfo?)
    private val providers = CopyOnWriteArrayList<ProviderEntry>()

    @Volatile
    private var cachedPrompt: PromptInfo? = null

    init {
        // Провайдер лежащих предметов с ручным подбором (приоритет 10)
        registerProvider("core:manual_items", 10) {
            val mc = Minecraft.getInstance()
            val player = mc.player ?: return@registerProvider null
            val level = mc.level ?: return@registerProvider null
            val role = ManiacApi.game().matchState.value.players[player.uuid]?.role
            if (role == DormRole.SPECTATOR) return@registerProvider null

            val box = AABB(player.position(), player.position()).inflate(3.0)
            val look = player.lookAngle
            val eye = player.eyePosition

            val candidates = level.getEntitiesOfClass(ItemEntity::class.java, box) {
                it.isAlive && it.tags.contains(CoreManualPickupHandler.MANUAL_PICKUP_TAG)
            }
            val best = candidates.maxByOrNull { ent ->
                val dir = ent.position().add(0.0, 0.2, 0.0).subtract(eye).normalize()
                look.dot(dir) - ent.distanceTo(player) * 0.12
            } ?: return@registerProvider null

            val name = best.item.hoverName.string
            val keyName = KeyInputHandler.INTERACT_KEY.translatedKeyMessage.string.uppercase()
            PromptInfo(
                keyLabel = keyName,
                subject = name,
                action = "Собрать",
                accentColor = HollowTheme.ACCENT_EMERALD
            ) {
                ManiacApi.network().sendToServer(Maniaccore.MOD_ID, "pickup_item", com.google.gson.JsonObject().apply {
                    addProperty("entityId", best.id)
                })
            }
        }
    }

    override fun registerProvider(id: String, priority: Int, provider: () -> PromptInfo?): Disposable {
        val entry = ProviderEntry(id, priority, provider)
        providers.removeIf { it.id == id }
        providers += entry
        providers.sortBy { it.priority }
        return Disposable { providers.remove(entry) }
    }

    fun tickRefresh() {
        var found: PromptInfo? = null
        for (p in providers) {
            found = p.provider()
            if (found != null) break
        }
        cachedPrompt = found
    }

    override fun currentPrompt(): PromptInfo? = cachedPrompt
}