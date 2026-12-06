package dev.oter.maniaccore.api.game

import dev.oter.maniaccore.api.state.ReactiveState
import java.util.UUID

enum class MatchPhase(val displayName: String, val accentHex: Int) {
    LOBBY("Лобби общежития", 0xFF38BDF8.toInt()),
    PREPARATION("Подготовка", 0xFFFBBF24.toInt()),
    HUNT("Охота маньяка", 0xFFF43F5E.toInt()),
    OVERTIME("Решающая минута", 0xFFEC4899.toInt()),
    ENDED("Матч завершён", 0xFF10B981.toInt())
}

enum class DormRole(val displayName: String, val accentHex: Int) {
    NONE("Без роли", 0xFFA1A1AA.toInt()),
    LOBBY("В лобби", 0xFF38BDF8.toInt()),
    SURVIVOR("Выживший", 0xFF10B981.toInt()),
    MANIAC("Маньяк", 0xFFF43F5E.toInt()),
    SPECTATOR("Наблюдатель", 0xFF94A3B8.toInt()),
    ADMIN("Куратор", 0xFFFBBF24.toInt())
}

enum class InjuryState(val displayName: String, val accentHex: Int) {
    HEALTHY("Здоров", 0xFF10B981.toInt()),
    INJURED("Ранен", 0xFFF59E0B.toInt()),
    DOWNED("При смерти", 0xFFE11D48.toInt()),
    DEAD("Выбыл", 0xFF71717A.toInt())
}

data class DormPlayerInfo(
    val uuid: UUID,
    val name: String,
    val role: DormRole,
    val alive: Boolean,
    val tasksDone: Int = 0,
    val injury: InjuryState = InjuryState.HEALTHY,
    val bleedoutSeconds: Int = 0,
    val adrenalineUsed: Boolean = false
)

data class MatchStateSnapshot(
    val phase: MatchPhase = MatchPhase.LOBBY,
    val mapName: String = "Корпус №4",
    val remainingSeconds: Int = 0,
    val players: Map<UUID, DormPlayerInfo> = emptyMap()
) {
    val survivorsAlive: Int
        get() = players.values.count { it.role == DormRole.SURVIVOR && it.alive }

    val totalSurvivors: Int
        get() = players.values.count { it.role == DormRole.SURVIVOR }
}

interface MinigameBridgeService {
    val matchState: ReactiveState<MatchStateSnapshot>
    fun setPhase(phase: MatchPhase, mapName: String = matchState.value.mapName, durationSeconds: Int = 0)
    fun setPlayerRole(playerId: UUID, name: String, role: DormRole, alive: Boolean = true)
    fun setPlayerAlive(playerId: UUID, alive: Boolean)
    fun completeTaskReward(playerId: UUID, blixReward: Int = 15)
    fun resetMatch()
}