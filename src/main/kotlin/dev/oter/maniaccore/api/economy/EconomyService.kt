package dev.oter.maniaccore.api.economy

import dev.oter.maniaccore.api.state.ReactiveState
import java.util.UUID

data class EconomyResult(
    val success: Boolean,
    val newBalance: Int,
    val message: String
)

interface EconomyService {
    val localBalance: ReactiveState<Int>
    fun getBalance(playerId: UUID): Int
    fun grant(playerId: UUID, amount: Int, reason: String = "reward"): EconomyResult
    fun trySpend(playerId: UUID, amount: Int, reason: String = "purchase"): EconomyResult
    fun setBalance(playerId: UUID, amount: Int, reason: String = "admin"): EconomyResult
}