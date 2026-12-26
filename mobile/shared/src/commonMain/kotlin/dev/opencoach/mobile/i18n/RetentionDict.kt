package dev.opencoach.mobile.i18n

/**
 * The words of "Hoe lang bewaren": ADR 0049 section 2.7, copied verbatim, key by key. Placeholders: `{date}`, `{days}`, `{workouts}`, `{messages}`.
 * `RetentionWordsParityTest` parses the ADR table and fails (never skips) when this file and the ADR differ by one character or one key.
 * The singular unit words ("1 dag") are the ADR's own list under the table and live in `RetentionText`, not here. The backend sends codes only.
 */
class RetentionDict(private val words: Map<String, String>) {
    /** The raw template of [key]; a missing key is a programming error, caught by the parity test and the snapshots. */
    operator fun get(key: String): String = words[key] ?: error("missing retention word: $key")
    val keys: Set<String> get() = words.keys
}

val Lang.retention: RetentionDict get() = if (this == Lang.NL) NlRetention else EnRetention

val NlRetention = RetentionDict(
    mapOf(
        "keep.title" to "Hoe lang bewaren",
        "keep.intro" to "Standaard blijft alles bewaard, zodat je jaren kunt vergelijken. Kies je een periode, dan wordt elke nacht verwijderd wat ouder is.",
        "keep.history" to "Metingen, trainingen en dagboek",
        "keep.chats" to "Gesprekken met je coach",
        "keep.never" to "Wat de coach van je weet, je doelen, eigen producten, maaltijden, workouts en instellingen blijven altijd staan. Ook een plek die nog niet over is.",
        "keep.value.all" to "Alles bewaren",
        "keep.value.set" to "Aangepast",
        "keep.value.3" to "3 maanden",
        "keep.value.12" to "1 jaar",
        "keep.value.24" to "2 jaar",
        "keep.value.60" to "5 jaar",
        "keep.confirm.history" to "Alles van vóór {date} wordt komende nacht verwijderd: nu {days} dagen en {workouts} trainingen. Daarna schuift die datum elke dag op. Records en vergelijkingen gaan dan alleen over wat er nog is.",
        "keep.confirm.historyNone" to "Er is nu niets van vóór {date}. Vanaf nu wordt elke nacht verwijderd wat ouder is.",
        "keep.confirm.chats" to "Berichten van vóór {date} worden komende nacht verwijderd: nu {messages}. Daarna schuift die datum elke dag op.",
        "keep.confirm.chatsNone" to "Er zijn nu geen berichten van vóór {date}. Vanaf nu wordt elke nacht verwijderd wat ouder is.",
        "keep.confirm.final" to "Verwijderd is weg, ook als je later weer langer bewaart. Tot die tijd kun je je keuze nog veranderen. In back-ups van de server kan het nog staan.",
        "keep.confirm.verb" to "Ouder verwijderen",
        "keep.saved" to "Opgeslagen. Het verwijderen begint komende nacht.",
        "keep.savedLonger" to "Opgeslagen. Wat al verwijderd is, komt niet terug.",
    ),
)

val EnRetention = RetentionDict(
    mapOf(
        "keep.title" to "How long to keep",
        "keep.intro" to "By default everything is kept, so you can compare years. Choose a period, and every night whatever is older is deleted.",
        "keep.history" to "Measurements, workouts and journal",
        "keep.chats" to "Chats with your coach",
        "keep.never" to "What the coach knows about you, your goals, own products, meals, workout plans and settings always stay. So does a sore spot that has not healed yet.",
        "keep.value.all" to "Keep everything",
        "keep.value.set" to "Changed",
        "keep.value.3" to "3 months",
        "keep.value.12" to "1 year",
        "keep.value.24" to "2 years",
        "keep.value.60" to "5 years",
        "keep.confirm.history" to "Everything from before {date} is deleted tonight: now {days} days and {workouts} workouts. After that the date moves on every day. Records and comparisons then only cover what is left.",
        "keep.confirm.historyNone" to "There is nothing from before {date} now. From now on, whatever is older is deleted every night.",
        "keep.confirm.chats" to "Messages from before {date} are deleted tonight: now {messages}. After that the date moves on every day.",
        "keep.confirm.chatsNone" to "There are no messages from before {date} now. From now on, whatever is older is deleted every night.",
        "keep.confirm.final" to "Deleted is gone, also if you keep things longer again later. Until then you can still change your choice. Backups of the server may still hold it.",
        "keep.confirm.verb" to "Delete older",
        "keep.saved" to "Saved. Deleting starts tonight.",
        "keep.savedLonger" to "Saved. What was already deleted does not come back.",
    ),
)
