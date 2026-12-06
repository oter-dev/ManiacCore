package dev.oter.maniacaddon.emotes

import dev.oter.maniaccore.api.ui.HollowTheme

enum class EmoteType(
    val id: String,
    val displayName: String,
    val durationTicks: Int,
    val accentColor: Int,
    val description: String
) {
    WAVE(
        id = "wave",
        displayName = "Махать рукой",
        durationTicks = 70, // 3.5 секунды
        accentColor = HollowTheme.ACCENT_CYAN,
        description = "Дружелюбный жест рукой в сторону союзника"
    ),
    POINT(
        id = "point",
        displayName = "Указать пальцем",
        durationTicks = 50, // 2.5 секунды
        accentColor = HollowTheme.ACCENT_GOLD,
        description = "Указать на подозрительное место или предмет"
    ),
    PANIC(
        id = "panic",
        displayName = "Паника",
        durationTicks = 60, // 3.0 секунды
        accentColor = HollowTheme.ACCENT_CRIMSON,
        description = "Хаотичные взмахи руками от страха перед маньяком"
    ),
    MIDDLE_FINGER(
        id = "middle_finger",
        displayName = "Грубый жест",
        durationTicks = 45, // 2.2 секунды
        accentColor = HollowTheme.ACCENT_CRIMSON,
        description = "Провокационный жест в спину маньяку"
    ),
    FACEPALM(
        id = "facepalm",
        displayName = "Рукалицо",
        durationTicks = 60, // 3.0 секунды
        accentColor = HollowTheme.ACCENT_VIOLET,
        description = "Приложить ладонь ко лбу от безысходности"
    ),
    CHEER(
        id = "cheer",
        displayName = "Победный клич",
        durationTicks = 55, // 2.7 секунды
        accentColor = HollowTheme.ACCENT_EMERALD,
        description = "Вскинуть кулак вверх в знак успеха"
    );

    companion object {
        fun byId(id: String?): EmoteType =
            entries.firstOrNull { it.id.equals(id, ignoreCase = true) } ?: WAVE
    }
}