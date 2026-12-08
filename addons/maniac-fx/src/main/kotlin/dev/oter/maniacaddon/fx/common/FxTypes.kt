package dev.oter.maniacaddon.fx.common

data class FxVec3(val x: Float = 0f, val y: Float = 0f, val z: Float = 0f) {
    companion object {
        val ZERO = FxVec3(0f, 0f, 0f)
        val ONE = FxVec3(1f, 1f, 1f)
    }
}

data class FxRgba(val r: Float = 1f, val g: Float = 1f, val b: Float = 1f, val a: Float = 1f) {
    fun toArgbInt(): Int {
        val ai = (a.coerceIn(0f, 1f) * 255f + 0.5f).toInt()
        val ri = (r.coerceIn(0f, 1f) * 255f + 0.5f).toInt()
        val gi = (g.coerceIn(0f, 1f) * 255f + 0.5f).toInt()
        val bi = (b.coerceIn(0f, 1f) * 255f + 0.5f).toInt()
        return (ai shl 24) or (ri shl 16) or (gi shl 8) or bi
    }

    companion object {
        val WHITE = FxRgba(1f, 1f, 1f, 1f)
        val CYAN = FxRgba(0.4f, 0.85f, 1f, 1f)
        val VIOLET = FxRgba(0.65f, 0.35f, 1f, 1f)
        val GOLD = FxRgba(1f, 0.82f, 0.38f, 1f)
        val CRIMSON = FxRgba(0.95f, 0.14f, 0.18f, 1f)
    }
}

/** Соответствует индексам плиток текстурного атласа (0..7). */
enum class FxSpriteKind(val displayName: String) {
    ABYSS_CIRCLE("Круг Бездны"),
    ABYSS_VORTEX("Вихрь Бездны"),
    SOFT_GLOW("Мягкое свечение"),
    SPARK_STREAK("Искра / Луч"),
    SMOKE_PUFF("Дым / Облако"),
    RUNE_GLYPH("Руна"),
    FORCE_HEX("Гекса-щит"),
    BEAM_STRIP("Лента / Шлейф")
}

enum class FxBlendMode(val displayName: String) {
    ADDITIVE("Свечение (Additive)"),
    ALPHA("Прозрачность (Alpha)")
}

enum class FxSpawnShape(val displayName: String) {
    POINT("Точка"),
    SPHERE("Сфера"),
    DISC("Диск"),
    RING("Кольцо"),
    CONE("Конус"),
    BOX("Короб")
}

enum class FxNodeKind(val displayName: String) {
    EMITTER("Эмиттер частиц"),
    GROUND_CIRCLE("Магический круг"),
    BEAM("Луч / Молния"),
    SPHERE_DOME("Купол / Сфера"),
    CAMERA_SHAKE("Тряска камеры"),
    SCREEN_FLASH("Вспышка экрана")
}

enum class FxInterp(val displayName: String) {
    LINEAR("Линейная"),
    EASE_IN_OUT("Плавная (Ease)"),
    STEP("Ступенька (Step)")
}

enum class FxAnimProperty(val displayName: String) {
    POS_X("Позиция X"),
    POS_Y("Позиция Y"),
    POS_Z("Позиция Z"),
    ROT_Y("Вращение Y"),
    SCALE("Масштаб"),
    ALPHA("Прозрачность"),
    RATE("Интенсивность")
}