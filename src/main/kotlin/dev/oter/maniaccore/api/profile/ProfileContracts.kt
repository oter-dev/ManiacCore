package dev.oter.maniaccore.api.profile

import com.google.gson.JsonObject
import dev.oter.maniaccore.api.state.ReactiveState
import java.util.UUID

data class PlayerStats(
    var gamesPlayed: Int = 0,
    var wins: Int = 0,
    var kills: Int = 0,
    var tasksDone: Int = 0
)

data class PlayerProfileData(
    val uuid: UUID,
    var username: String,
    var blix: Int = 250,
    val stats: PlayerStats = PlayerStats(),
    val addonData: MutableMap<String, JsonObject> = linkedMapOf()
)

interface ProfileService {
    fun getLocalProfile(): ReactiveState<PlayerProfileData?>
    fun getServerProfile(playerId: UUID): PlayerProfileData?
    fun getAddonSection(playerId: UUID, addonId: String): JsonObject
    fun updateAddonSection(
        playerId: UUID,
        addonId: String,
        syncToClient: Boolean = true,
        mutator: (JsonObject) -> Unit
    )
    fun updateStats(playerId: UUID, mutator: (PlayerStats) -> Unit)
}