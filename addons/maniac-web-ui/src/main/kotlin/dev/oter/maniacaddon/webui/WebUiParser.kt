package dev.oter.maniacaddon.webui

data class UiButton(
    val icon: String,
    val label: String,
    val tooltip: String,
    val action: String,
    val danger: Boolean,
    val iconOnly: Boolean
)

data class UiPage(
    val id: String,
    val title: String,
    val accent: String,
    val subtitle: String,
    val buttons: List<UiButton>
)

object WebUiParser {

    fun parse(pageId: String): UiPage {
        val file = WebUi.pages[pageId] ?: "menu.html"
        val html = WebUi::class.java.classLoader
            .getResourceAsStream("${WebUi.RESOURCE_ROOT}/$file")
            ?.bufferedReader(Charsets.UTF_8)
            ?.use { it.readText() }
        return fromHtml(pageId, html) ?: fallback(pageId)
    }

    fun fromHtml(pageId: String, html: String?): UiPage? {
        if (html == null) return null

        var title = ""
        var accent = ""
        Regex("<h1>(.*?)</h1>", RegexOption.DOT_MATCHES_ALL).find(html)?.let { m ->
            val span = Regex("<span[^>]*>(.*?)</span>", RegexOption.DOT_MATCHES_ALL)
                .find(m.groupValues[1])
            if (span != null) {
                title = m.groupValues[1].replace(span.value, "").replace(Regex("<[^>]+>"), "").trim()
                accent = span.groupValues[1].replace(Regex("<[^>]+>"), "").trim()
            } else {
                title = m.groupValues[1].replace(Regex("<[^>]+>"), "").trim()
            }
        }

        val subtitle = Regex("<div[^>]*class=\"subtitle\"[^>]*>(.*?)</div>", RegexOption.DOT_MATCHES_ALL)
            .find(html)?.groupValues?.get(1)
            ?.replace(Regex("<[^>]+>"), "")?.trim() ?: ""

        val buttons = Regex("<button([^>]*)>(.*?)</button>", RegexOption.DOT_MATCHES_ALL)
            .findAll(html)
            .mapNotNull { m ->
                val attrs = m.groupValues[1]
                val inner = m.groupValues[2]

                val action = attr(attrs, "data-action")
                    ?: Regex("sendAction\\(\\s*['\"]([^'\"]+)['\"]\\s*\\)").find(attrs)?.groupValues?.get(1)
                    ?: return@mapNotNull null

                val icon = attr(attrs, "data-icon") ?: "play"
                val iconOnly = attr(attrs, "data-icon-only") == "true"
                val cls = attr(attrs, "class") ?: ""
                val danger = cls.split(' ').any { it.equals("btn-danger", true) }
                val tooltip = attr(attrs, "title") ?: ""

                val label = Regex("<span[^>]*class=\"btn-label\"[^>]*>(.*?)</span>", RegexOption.DOT_MATCHES_ALL)
                    .find(inner)?.groupValues?.get(1)
                    ?.replace(Regex("<[^>]+>"), "")?.trim()
                    ?: inner.replace(Regex("<svg.*?</svg>", RegexOption.DOT_MATCHES_ALL), "")
                        .replace(Regex("<[^>]+>"), "")
                        .trim()

                UiButton(
                    icon = icon,
                    label = if (iconOnly) "" else label,
                    tooltip = if (tooltip.isNotEmpty()) tooltip else label,
                    action = action.trim(),
                    danger = danger,
                    iconOnly = iconOnly
                )
            }
            .toList()

        if (title.isEmpty() && buttons.isEmpty()) return null
        return UiPage(pageId, title, accent, subtitle, buttons)
    }

    private fun attr(attrs: String, name: String): String? {
        return Regex("$name\\s*=\\s*\"([^\"]*)\"").find(attrs)?.groupValues?.get(1)
            ?: Regex("$name\\s*=\\s*'([^']*)'").find(attrs)?.groupValues?.get(1)
    }

    private fun fallback(pageId: String): UiPage = when (pageId) {
        "addons" -> UiPage(
            id = "addons",
            title = "АДДОНЫ",
            accent = "MANIACCORE",
            subtitle = "УСТАНОВЛЕННЫЕ МОДУЛИ ИГРЫ",
            buttons = listOf(UiButton("back", "НАЗАД", "Вернуться в меню", "nav:main", false, false))
        )
        "settings" -> UiPage(
            id = "settings",
            title = "НАСТРОЙКИ",
            accent = "СИСТЕМЫ",
            subtitle = "ВИДЕО // ЗВУК // УПРАВЛЕНИЕ",
            buttons = listOf(UiButton("back", "НАЗАД", "Вернуться в меню", "nav:main", false, false))
        )
        else -> UiPage(
            id = "main",
            title = "MANIAC",
            accent = "DORM PROTOCOL",
            subtitle = "КОРПУС ОБЩЕЖИТИЯ // СЕКЦИЯ Б",
            buttons = listOf(
                UiButton("play", "ИГРАТЬ", "Подключиться к серверам", "play", false, false),
                UiButton("addons", "АДДОНЫ", "Модули маньяка", "nav:addons", false, false),
                UiButton("settings", "", "Настройки", "nav:settings", false, true),
                UiButton("exit", "", "Выход из игры", "exit", true, true)
            )
        )
    }
}