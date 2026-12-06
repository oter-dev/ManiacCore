package dev.oter.maniaccore.core.economy

import com.google.gson.JsonObject
import dev.oter.maniaccore.Maniaccore
import dev.oter.maniaccore.api.ManiacApi
import dev.oter.maniaccore.api.economy.EconomyResult
import dev.oter.maniaccore.api.economy.EconomyService
import dev.oter.maniaccore.api.event.BlixBalanceChangedEvent
import dev.oter.maniaccore.api.state.MutableReactiveState
import dev.oter.maniaccore.api.state.ReactiveState
import dev.oter.maniaccore.core.profile.CoreProfileService
import dev.oter.maniaccore.core.storage.JsonProfileStorage
import dev.oter.maniaccore.network.CoreNetworkHandler
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.resources.ResourceLocation
import net.minecraft.sounds.SoundEvents
import net.minecraft.sounds.SoundSource
import java.util.UUID

class CoreEconomyService(
    private val storage: JsonProfileStorage,
    private val profiles: CoreProfileService
) : EconomyService {
    private val localBalanceState = MutableReactiveState(0)
    override val localBalance: ReactiveState<Int> = localBalanceState

    init {
        profiles.getLocalProfile().subscribe(immediate = true) { profile ->
            localBalanceState.value = profile?.blix ?: 0
        }
    }

    override fun getBalance(playerId: UUID): Int {
        storage.getCached(playerId)?.let { return it.blix }
        val local = profiles.getLocalProfile().value
        return if (local?.uuid == playerId) local.blix else 0
    }

    override fun grant(playerId: UUID, amount: Int, reason: String): EconomyResult {
        if (amount <= 0) return EconomyResult(false, getBalance(playerId), "Сумма должна быть больше 0")
        val profile = storage.getCached(playerId)
            ?: return EconomyResult(false, 0, "Профиль игрока не найден на сервере")

        val old = profile.blix
        val next = (old.toLong() + amount).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
        profile.blix = next
        storage.markDirty(playerId)
        CoreNetworkHandler.syncProfileToPlayer(playerId, profile)
        ManiacApi.events.post(BlixBalanceChangedEvent(playerId, old, next, reason))

        // Спавним визуальные орбы Бликсов в 3D-мире, чтобы ВСЕ игроки видели получение Бликсов!
        val server = CoreNetworkHandler.currentServer
        val receiver = server?.playerList?.getPlayer(playerId)
        if (receiver != null) {
            ManiacApi.network().sendToAll(Maniaccore.MOD_ID, "blix_world_orbs", JsonObject().apply {
                addProperty("targetUuid", playerId.toString())
                addProperty("x", receiver.x)
                addProperty("y", receiver.y + 1.0)
                addProperty("z", receiver.z)
                addProperty("amount", amount)
            })
            val absorbSound = BuiltInRegistries.SOUND_EVENT
                .getOptional(ResourceLocation.fromNamespaceAndPath("maniacgameplay", "blix_absorb"))
                .orElse(SoundEvents.EXPERIENCE_ORB_PICKUP)
            receiver.level().playSound(null, receiver.x, receiver.y, receiver.z, absorbSound, SoundSource.PLAYERS, 0.85f, 1.15f)
        }

        return EconomyResult(true, next, "+$amount Бл.")
    }

    override fun trySpend(playerId: UUID, amount: Int, reason: String): EconomyResult {
        if (amount < 0) return EconomyResult(false, getBalance(playerId), "Некорректная сумма")
        if (amount == 0) return EconomyResult(true, getBalance(playerId), "Бесплатно")
        val profile = storage.getCached(playerId)
            ?: return EconomyResult(false, 0, "Профиль игрока не найден на сервере")

        if (profile.blix < amount) {
            return EconomyResult(false, profile.blix, "Недостаточно Бликсов (нужно $amount Бл.)")
        }

        val old = profile.blix
        val next = old - amount
        profile.blix = next
        storage.markDirty(playerId)
        CoreNetworkHandler.syncProfileToPlayer(playerId, profile)
        ManiacApi.events.post(BlixBalanceChangedEvent(playerId, old, next, reason))
        return EconomyResult(true, next, "-$amount Бл.")
    }

    override fun setBalance(playerId: UUID, amount: Int, reason: String): EconomyResult {
        val clamped = amount.coerceAtLeast(0)
        val profile = storage.getCached(playerId)
            ?: return EconomyResult(false, 0, "Профиль игрока не найден на сервере")

        val old = profile.blix
        profile.blix = clamped
        storage.markDirty(playerId)
        CoreNetworkHandler.syncProfileToPlayer(playerId, profile)
        ManiacApi.events.post(BlixBalanceChangedEvent(playerId, old, clamped, reason))
        return EconomyResult(true, clamped, "Баланс установлен: $clamped Бл.")
    }
}