package dev.oter.maniaccore.api.event

import dev.oter.maniaccore.api.game.DormRole
import dev.oter.maniaccore.api.game.MatchPhase
import dev.oter.maniaccore.api.particles.ClientPlayerVisualSnapshot
import dev.oter.maniaccore.api.particles.ParticleBridge
import dev.oter.maniaccore.api.profile.PlayerProfileData
import java.util.UUID

class CoreInitializedEvent : ManiacEvent

data class AddonsLoadedEvent(
    val loadedIds: List<String>,
    val failedIds: Map<String, String>
) : ManiacEvent

data class PlayerJoinedServerEvent(
    val playerId: UUID,
    val username: String,
    val profile: PlayerProfileData
) : ManiacEvent

data class PlayerLeftServerEvent(
    val playerId: UUID,
    val username: String
) : ManiacEvent

data class PlayerProfileSyncedEvent(
    val playerId: UUID,
    val profile: PlayerProfileData
) : ManiacEvent

data class BlixBalanceChangedEvent(
    val playerId: UUID,
    val oldBalance: Int,
    val newBalance: Int,
    val reason: String
) : ManiacEvent

data class MinigamePhaseChangedEvent(
    val oldPhase: MatchPhase,
    val newPhase: MatchPhase,
    val mapName: String
) : ManiacEvent

data class PlayerRoleChangedEvent(
    val playerId: UUID,
    val oldRole: DormRole,
    val newRole: DormRole
) : ManiacEvent

data class ClientVisualTickEvent(
    val tick: Long,
    val players: List<ClientPlayerVisualSnapshot>,
    val particles: ParticleBridge
) : ManiacEvent