package dev.oter.maniaccore.cosmetics

enum class CosmeticType(val displayName: String) {
    ACCESSORY("Аксессуар"),
    EFFECT("Эффект"),
    ANIMATION("Анимация")
}

data class CosmeticItem(
    val id: String,
    val name: String,
    val type: CosmeticType,
    val price: Int,
    val description: String
)

object CosmeticCatalog {
    val items: List<CosmeticItem> = listOf(
        CosmeticItem("halo", "Нимб", CosmeticType.ACCESSORY, 120, "Светящийся нимб над головой"),
        CosmeticItem("cape_fire", "Огненный плащ", CosmeticType.ACCESSORY, 180, "Плащ с огненным шлейфом"),
        CosmeticItem("mask", "Маска маньяка", CosmeticType.ACCESSORY, 150, "Декоративная маска"),
        CosmeticItem("trail_spark", "Искры", CosmeticType.EFFECT, 90, "След из искр при движении"),
        CosmeticItem("aura_blix", "Аура бликсов", CosmeticType.EFFECT, 200, "Мягкое свечение вокруг персонажа"),
        CosmeticItem("run_sprint", "Бег: спринт", CosmeticType.ANIMATION, 160, "Альтернативная анимация бега"),
        CosmeticItem("idle_calm", "Стойка: спокойная", CosmeticType.ANIMATION, 80, "Спокойная idle-поза")
    )

    private val owned = mutableSetOf<String>()

    fun isOwned(id: String): Boolean = id in owned

    fun markOwned(id: String) {
        owned += id
    }
}
