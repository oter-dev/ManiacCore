package dev.oter.maniaccore.client

import com.google.gson.JsonObject
import dev.oter.maniaccore.Maniaccore
import dev.oter.maniaccore.api.ManiacApi
import dev.oter.maniaccore.api.game.DormRole
import dev.oter.maniaccore.api.game.InjuryState
import dev.oter.maniaccore.api.interact.InteractionPromptService
import dev.oter.maniaccore.api.interact.PromptInfo
import dev.oter.maniaccore.api.interact.SpatialMarkerTarget
import dev.oter.maniaccore.api.state.Disposable
import dev.oter.maniaccore.api.ui.HollowTheme
import net.minecraft.client.Minecraft
import net.minecraft.world.entity.Display
import net.minecraft.world.phys.AABB
import java.util.concurrent.CopyOnWriteArrayList

object CorePromptService : InteractionPromptService {
    private data class ProviderEntry(val id: String, val priority: Int, val provider: () -> PromptInfo?)
    private data class ScannerEntry(val id: String, val scanner: () -> List<SpatialMarkerTarget>)

    private val providers = CopyOnWriteArrayList<ProviderEntry>()
    private val scanners = CopyOnWriteArrayList<ScannerEntry>()

    @Volatile
    private var cachedPrompt: PromptInfo? = null

    @Volatile
    private var cachedDots: List<SpatialMarkerTarget> = emptyList()

    init {
        // 1. Сканер точек в радиусе 5 блоков (Этап 1: белая точка над лежащими предметами и упавшими союзниками)
        registerMarkerScanner("core:loot_and_downed") {
            val mc = Minecraft.getInstance()
            val player = mc.player ?: return@registerMarkerScanner emptyList()
            val level = mc.level ?: return@registerMarkerScanner emptyList()
            val list = mutableListOf<SpatialMarkerTarget>()

            val box = AABB(player.position(), player.position()).inflate(5.2)
            for (ent in level.getEntitiesOfClass(Display.ItemDisplay::class.java, box) {
                it.isAlive && it.getSlot(0)?.get()?.get(Maniaccore.MANUAL_LOOT.get()) == true
            }) {
                list += SpatialMarkerTarget(ent.x, ent.y + 0.35, ent.z)
            }

            val match = ManiacApi.game().matchState.value
            for (other in level.players()) {
                if (other.uuid == player.uuid) continue
                if (match.players[other.uuid]?.injury == InjuryState.DOWNED && other.distanceToSqr(player) <= 27.0) {
                    list += SpatialMarkerTarget(other.x, other.y + 0.85, other.z)
                }
            }
            list
        }

        // 2. Этап 2: Подбор предмета в руке (при наведении <= 3.2 блоков)
        registerProvider("core:manual_items", 10) {
            val mc = Minecraft.getInstance()
            val player = mc.player ?: return@registerProvider null
            val level = mc.level ?: return@registerProvider null
            val role = ManiacApi.game().matchState.value.players[player.uuid]?.role
            if (role == DormRole.SPECTATOR) return@registerProvider null

            val box = AABB(player.position(), player.position()).inflate(3.2)
            val look = player.lookAngle
            val eye = player.eyePosition

            val candidates = level.getEntitiesOfClass(Display.ItemDisplay::class.java, box) { ent ->
                if (!ent.isAlive) return@getEntitiesOfClass false
                val st = ent.getSlot(0)?.get() ?: return@getEntitiesOfClass false
                !st.isEmpty && st.get(Maniaccore.MANUAL_LOOT.get()) == true
            }

            val best = candidates.filter { ent ->
                val dir = ent.position().add(0.0, 0.1, 0.0).subtract(eye).normalize()
                look.dot(dir) > 0.72 || ent.distanceToSqr(player) < 2.25
            }.maxByOrNull { ent ->
                val dir = ent.position().add(0.0, 0.1, 0.0).subtract(eye).normalize()
                look.dot(dir) - ent.distanceTo(player) * 0.15
            } ?: return@registerProvider null

            val stack = best.getSlot(0)?.get() ?: return@registerProvider null
            val maxSlot = if (player.isCreative) 8 else 4
            val selected = player.inventory.selectedSlot.coerceIn(0, maxSlot)
            val handBusy = !player.inventory.getItem(selected).isEmpty

            val keyName = KeyInputHandler.INTERACT_KEY.translatedKeyMessage.string.uppercase()
            PromptInfo(
                keyLabel = keyName,
                subject = stack.hoverName.string,
                action = if (handBusy) "Рука занята!" else "Подобрать",
                accentColor = if (handBusy) HollowTheme.ACCENT_CRIMSON else HollowTheme.ACCENT_EMERALD,
                worldX = best.x,
                worldY = best.y + 0.35,
                worldZ = best.z
            ) {
                if (!handBusy) {
                    ManiacApi.network().sendToServer(Maniaccore.MOD_ID, "pickup_item", JsonObject().apply {
                        addProperty("entityId", best.id)
                    })
                }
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

    override fun registerMarkerScanner(id: String, scanner: () -> List<SpatialMarkerTarget>): Disposable {
        val entry = ScannerEntry(id, scanner)
        scanners.removeIf { it.id == id }
        scanners += entry
        return Disposable { scanners.remove(entry) }
    }

    fun tickRefresh() {
        var found: PromptInfo? = null
        for (p in providers) {
            found = p.provider()
            if (found != null) break
        }
        cachedPrompt = found

        val dots = mutableListOf<SpatialMarkerTarget>()
        for (s in scanners) {
            dots += s.scanner()
        }
        cachedDots = dots
    }

    override fun currentPrompt(): PromptInfo? = cachedPrompt
    override fun nearbyDots(): List<SpatialMarkerTarget> = cachedDots
}