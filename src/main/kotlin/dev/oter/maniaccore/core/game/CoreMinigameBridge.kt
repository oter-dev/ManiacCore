package dev.oter.maniaccore.core.game

import dev.oter.maniaccore.api.ManiacApi
import dev.oter.maniaccore.api.event.MinigamePhaseChangedEvent
import dev.oter.maniaccore.api.event.PlayerRoleChangedEvent
import dev.oter.maniaccore.api.game.DormPlayerInfo
import dev.oter.maniaccore.api.game.DormRole
import dev.oter.maniaccore.api.game.MatchPhase
import dev.oter.maniaccore.api.game.MatchStateSnapshot
import dev.oter.maniaccore.api.game.MinigameBridgeService
import dev.oter.maniaccore.api.state.MutableReactiveState
import dev.oter.maniaccore.api.state.ReactiveState
import dev.oter.maniaccore.network.CoreNetworkHandler
import java.util.UUID

class CoreMinigameBridge : MinigameBridgeService {
    private val state = MutableReactiveState(MatchStateSnapshot())
    override val matchState: ReactiveState<MatchStateSnapshot> = state

    override fun setPhase(phase: MatchPhase, mapName: String, durationSeconds: Int) {
        val old = state.value
        val next = old.copy(
            phase = phase,
            mapName = mapName,
            remainingSeconds = durationSeconds.coerceAtLeast(0)
        )
        state.value = next
        if (old.phase != phase) {
            ManiacApi.events.post(MinigamePhaseChangedEvent(old.phase, phase, mapName))
        }
        CoreNetworkHandler.syncMatchStateToAll(next)
    }

    override fun setPlayerRole(playerId: UUID, name: String, role: DormRole, alive: Boolean) {
        val old = state.value
        val prevRole = old.players[playerId]?.role ?: DormRole.NONE
        val updatedPlayers = old.players.toMutableMap()
        val existingTasks = updatedPlayers[playerId]?.tasksDone ?: 0
        updatedPlayers[playerId] = DormPlayerInfo(playerId, name, role, alive, existingTasks)
        val next = old.copy(players = updatedPlayers)
        state.value = next
        if (prevRole != role) {
            ManiacApi.events.post(PlayerRoleChangedEvent(playerId, prevRole, role))
        }
        CoreNetworkHandler.syncMatchStateToAll(next)
    }

    override fun setPlayerAlive(playerId: UUID, alive: Boolean) {
        val old = state.value
        val existing = old.players[playerId] ?: return
        val updated = old.players.toMutableMap()
        updated[playerId] = existing.copy(alive = alive)
        val next = old.copy(players = updated)
        state.value = next
        CoreNetworkHandler.syncMatchStateToAll(next)
    }

    override fun completeTaskReward(playerId: UUID, blixReward: Int) {
        val old = state.value
        val existing = old.players[playerId]
        if (existing != null) {
            val updated = old.players.toMutableMap()
            updated[playerId] = existing.copy(tasksDone = existing.tasksDone + 1)
            val next = old.copy(players = updated)
            state.value = next
            CoreNetworkHandler.syncMatchStateToAll(next)
        }
        ManiacApi.profiles().updateStats(playerId) { it.tasksDone += 1 }
        if (blixReward > 0) {
            ManiacApi.economy().grant(playerId, blixReward, "dorm_task")
        }
    }

    override fun resetMatch() {
        val next = MatchStateSnapshot(phase = MatchPhase.LOBBY, mapName = state.value.mapName)
        state.value = next
        CoreNetworkHandler.syncMatchStateToAll(next)
    }

    fun tickSecondIfNeeded() {
        val current = state.value
        if (current.remainingSeconds > 0 && current.phase != MatchPhase.LOBBY && current.phase != MatchPhase.ENDED) {
            val next = current.copy(remainingSeconds = current.remainingSeconds - 1)
            state.value = next
            if (next.remainingSeconds % 5 == 0 || next.remainingSeconds <= 10) {
                CoreNetworkHandler.syncMatchStateToAll(next)
            }
        }
    }

    fun applyClientSyncedState(snapshot: MatchStateSnapshot) {
        state.value = snapshot
    }

    fun applyAndSync(next: MatchStateSnapshot) {
        state.value = next
        CoreNetworkHandler.syncMatchStateToAll(next)
    }
}