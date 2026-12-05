package dev.oter.maniaccore.core.profile

import com.google.gson.JsonObject
import dev.oter.maniaccore.api.ManiacApi
import dev.oter.maniaccore.api.event.PlayerProfileSyncedEvent
import dev.oter.maniaccore.api.profile.PlayerProfileData
import dev.oter.maniaccore.api.profile.PlayerStats
import dev.oter.maniaccore.api.profile.ProfileService
import dev.oter.maniaccore.api.state.MutableReactiveState
import dev.oter.maniaccore.api.state.ReactiveState
import dev.oter.maniaccore.core.storage.JsonProfileStorage
import dev.oter.maniaccore.network.CoreNetworkHandler
import java.util.UUID

class CoreProfileService(private val storage: JsonProfileStorage) : ProfileService {
    private val localProfileState = MutableReactiveState<PlayerProfileData?>(null)

    override fun getLocalProfile(): ReactiveState<PlayerProfileData?> = localProfileState

    override fun getServerProfile(playerId: UUID): PlayerProfileData? = storage.getCached(playerId)

    override fun getAddonSection(playerId: UUID, addonId: String): JsonObject {
        val profile = storage.getCached(playerId)
            ?: localProfileState.value?.takeIf { it.uuid == playerId }
            ?: return JsonObject()
        return profile.addonData.computeIfAbsent(addonId) { JsonObject() }
    }

    override fun updateAddonSection(
        playerId: UUID,
        addonId: String,
        syncToClient: Boolean,
        mutator: (JsonObject) -> Unit
    ) {
        val profile = storage.getCached(playerId) ?: return
        val section = profile.addonData.computeIfAbsent(addonId) { JsonObject() }
        mutator(section)
        storage.markDirty(playerId)
        if (syncToClient) {
            CoreNetworkHandler.syncProfileToPlayer(playerId, profile)
        }
    }

    override fun updateStats(playerId: UUID, mutator: (PlayerStats) -> Unit) {
        val profile = storage.getCached(playerId) ?: return
        mutator(profile.stats)
        storage.markDirty(playerId)
        CoreNetworkHandler.syncProfileToPlayer(playerId, profile)
    }

    fun applyClientSyncedProfile(profile: PlayerProfileData) {
        localProfileState.setForce(profile)
        ManiacApi.events.post(PlayerProfileSyncedEvent(profile.uuid, profile))
    }

    fun clearClientProfile() {
        localProfileState.value = null
    }
}