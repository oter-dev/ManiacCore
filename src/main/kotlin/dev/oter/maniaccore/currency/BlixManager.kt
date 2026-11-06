package dev.oter.maniaccore.currency

object BlixManager {
    private var balance: Int = 250

    fun getBalance(): Int = balance

    fun add(amount: Int) {
        if (amount > 0) balance += amount
    }

    fun spend(amount: Int): Boolean {
        if (amount <= 0) return true
        if (balance < amount) return false
        balance -= amount
        return true
    }
}
