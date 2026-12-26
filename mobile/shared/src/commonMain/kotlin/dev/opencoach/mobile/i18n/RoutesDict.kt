package dev.opencoach.mobile.i18n

/**
 * The words of "Routes bewaren" and of the caption under the map: ADR 0046 section 2.4, copied verbatim, key by key. `RoutesWordsParityTest`
 * parses the ADR table and fails (never skips) when this file and the ADR differ by one character or one key. The backend sends codes only.
 */
class RoutesDict(private val words: Map<String, String>) {
    operator fun get(key: String): String = words[key] ?: error("missing routes word: $key")
    val keys: Set<String> get() = words.keys
}

val Lang.routes: RoutesDict get() = if (this == Lang.NL) NlRoutes else EnRoutes

val NlRoutes = RoutesDict(
    mapOf(
        "route.cut" to "Binnen 200 meter van je start en einde staat je route er niet op.",
        "routes.title" to "Routes bewaren",
        "routes.note" to "De kaart van je buitentrainingen. Uit betekent dat deze server geen routes van je bewaart.",
        "routes.confirm" to "Al je bewaarde routes worden nu verwijderd. Dit kan niet ongedaan worden.",
        "routes.confirmVerb" to "Routes verwijderen",
    ),
)

val EnRoutes = RoutesDict(
    mapOf(
        "route.cut" to "Your route is left out within 200 metres of where you started and finished.",
        "routes.title" to "Keep routes",
        "routes.note" to "The map of your outdoor workouts. Off means this server keeps no routes of yours.",
        "routes.confirm" to "All your stored routes are deleted now. This cannot be undone.",
        "routes.confirmVerb" to "Delete routes",
    ),
)
