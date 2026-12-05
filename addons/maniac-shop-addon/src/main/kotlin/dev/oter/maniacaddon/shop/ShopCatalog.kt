package dev.oter.maniacaddon.shop

enum class CosmeticSlot(val displayName: String) {
    ACCESSORY("Аксессуар"),
    EFFECT("Эффект"),
    ANIMATION("Анимация")
}

enum class CosmeticRarity(val displayName: String, val colorHex: Int) {
    COMMON("Обычный", 0xFFA1A1AA.toInt()),
    RARE("Редкий", 0xFF38BDF8.toInt()),
    EPIC("Эпический", 0xFFA855F7.toInt()),
    MYTHIC("Мифический", 0xFFFBBF24.toInt())
}

enum class DormPose(val id: String, val displayName: String) {
    IDLE("idle", "Стояние"),
    WALK("walk", "Ходьба"),
    RUN("run", "Бег"),
    SNEAK("sneak", "Крадущийся"),
    SIT("sit", "Сидение"),
    WAVE("wave", "Приветствие"),
    PUNCH("punch", "Атака"),
    JUMP("jump", "Прыжок"),
    SLEEP("sleep", "Лежание");

    companion object {
        fun byId(id: String?): DormPose =
            entries.firstOrNull { it.id.equals(id, ignoreCase = true) } ?: IDLE
    }
}

data class ShopItem(
    val id: String,
    val name: String,
    val slot: CosmeticSlot,
    val rarity: CosmeticRarity,
    val price: Int,
    val description: String
)

object ShopCatalog {
    val items: List<ShopItem> = listOf(
        ShopItem(
            id = "halo",
            name = "Светлый нимб",
            slot = CosmeticSlot.ACCESSORY,
            rarity = CosmeticRarity.RARE,
            price = 120,
            description = "Парящее кольцо из светлых искр над головой."
        ),
        ShopItem(
            id = "mask_maniac",
            name = "Маска дежурного",
            slot = CosmeticSlot.ACCESSORY,
            rarity = CosmeticRarity.EPIC,
            price = 180,
            description = "Жутковатая декоративная маска ночного корпуса."
        ),
        ShopItem(
            id = "cape_fire",
            name = "Пепельный шлейф",
            slot = CosmeticSlot.ACCESSORY,
            rarity = CosmeticRarity.EPIC,
            price = 210,
            description = "Тлеющие угольки, тянущиеся за спиной игрока."
        ),
        ShopItem(
            id = "trail_spark",
            name = "След электро-искр",
            slot = CosmeticSlot.EFFECT,
            rarity = CosmeticRarity.COMMON,
            price = 90,
            description = "Разряды электричества при беге по коридорам."
        ),
        ShopItem(
            id = "aura_blix",
            name = "Аура Бликсов",
            slot = CosmeticSlot.EFFECT,
            rarity = CosmeticRarity.MYTHIC,
            price = 320,
            description = "Двойная орбита золотого и магического сияния."
        ),
        ShopItem(
            id = "shadow_mist",
            name = "Тень общежития",
            slot = CosmeticSlot.EFFECT,
            rarity = CosmeticRarity.RARE,
            price = 140,
            description = "Тёмная дымка и багровые споры вокруг силуэта."
        ),
        ShopItem(
            id = "anim_sprint",
            name = "Рывок: спринтер",
            slot = CosmeticSlot.ANIMATION,
            rarity = CosmeticRarity.RARE,
            price = 160,
            description = "Стиль стремительного бега по этажам."
        ),
        ShopItem(
            id = "anim_calm",
            name = "Стойка: хладнокровие",
            slot = CosmeticSlot.ANIMATION,
            rarity = CosmeticRarity.COMMON,
            price = 80,
            description = "Спокойная и уверенная поза ожидания матча."
        )
    )

    private val byId = items.associateBy { it.id }

    fun findById(id: String): ShopItem? = byId[id]
}