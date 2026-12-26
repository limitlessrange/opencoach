package dev.opencoach.mobile.ui.i18n

import dev.opencoach.mobile.i18n.Lang

/**
 * The app-only words of the redesign: ADR 0024 section 6, copied verbatim, key by key by
 * `node tools/words.mjs docs/adr/0024-app-redesign.md --section 6 --app <this file>`. `{label}` is a placeholder. They live in
 * `mobile/ui` (brief: `mobile/shared` stays untouched); `RedesignWordsParityTest` parses the ADR table and fails (never skips)
 * when this file and the ADR differ by one character or one key. Every other redesign text reuses an existing key.
 */
class RedesignDict(private val words: Map<String, String>) {
    /** The raw template of [key]; a missing key is a programming error, caught by the parity test. */
    operator fun get(key: String): String = words[key] ?: error("missing redesign word: $key")
    val keys: Set<String> get() = words.keys

    /** [key] with its `{name}` placeholders filled. */
    fun w(key: String, vararg values: Pair<String, String>): String =
        values.fold(get(key)) { acc, (name, value) -> acc.replace("{$name}", value) }
}

val Lang.redesign: RedesignDict get() = if (this == Lang.NL) NlRedesign else EnRedesign

val NlRedesign = RedesignDict(
    mapOf(
        // BEGIN GENERATED words (tools/words.mjs from ADR 0024 section 6; do not edit by hand)
        "settings.adminGroup" to "Beheer",
        "stepper.decrease" to "{label} verlagen",
        "stepper.increase" to "{label} verhogen",
        "domain.pickerLabel" to "Onderdeel",
        "today.noKey" to "Nog geen Garmin-sleutel: vul de jouwe in bij Instellingen.",
        "today.nightNoTime" to "Je slaap komt hier binnen zodra je horloge hem naar Garmin Connect stuurt.",
        "verloop.overview" to "Overzicht",
        "disclosure.expanded" to "uitgeklapt",
        "disclosure.collapsed" to "ingeklapt",
        // END GENERATED words
        // ADR 0024 section 4.3 (the check-in, amended 2026-12-16), verbatim; RedesignWordsParityTest reads that table too. `{n}` and `{answer}` are filled in.
        "checkin.askCoach" to "Vertel het de coach",
        "checkin.counts" to "Telt mee in je advies",
        "checkin.provisional" to "Geeft een voorlopig advies",
        "checkin.saved" to "Opgeslagen · telt mee in je advies",
        "checkin.savedProvisional" to "Opgeslagen · je advies is voorlopig",
        "checkin.savedShort" to "Opgeslagen",
        "checkin.moreSpot" to "Nog 1 zere plek",
        "checkin.moreSpots" to "Nog {n} zere plekken",
        "checkin.allSpots" to "Alle plekken sinds gisteren",
        "checkin.allOnce" to "Eén tik voor alle {n}",
        "checkin.allSaved" to "Alle {n} opgeslagen",
        "checkin.allFailedOne" to "Bij 1 plek niet opgeslagen",
        "checkin.allFailed" to "Bij {n} plekken niet opgeslagen",
        "checkin.failed" to "‘{answer}’ is niet opgeslagen",
        "checkin.failedOffline" to "‘{answer}’ is niet opgeslagen: geen verbinding",
        "checkin.refused" to "Deze plek staat niet meer open, je antwoord is niet opgeslagen.",
        "checkin.alsoToday" to "Je antwoord geldt ook op Vandaag.",
        "checkin.tapOther" to "Tik een ander om het te wijzigen.",
        // ADR 0024 section 4.5 (Vandaag by goal, D78), verbatim; RedesignWordsParityTest reads that table too.
        "today.goal.toGo" to "nog {kg} kg tot {goal} kg",
        "today.goal.reached" to "streefgewicht bereikt",
        "today.more" to "Training, herstel en slaap",
        "today.more.sub" to "De cijfers achter je advies",
    ),
)

val EnRedesign = RedesignDict(
    mapOf(
        // BEGIN GENERATED words (tools/words.mjs from ADR 0024 section 6; do not edit by hand)
        "settings.adminGroup" to "Admin",
        "stepper.decrease" to "{label}, decrease",
        "stepper.increase" to "{label}, increase",
        "domain.pickerLabel" to "Section",
        "today.noKey" to "No Garmin key yet: enter yours in Settings.",
        "today.nightNoTime" to "Your sleep arrives here once your watch sends it to Garmin Connect.",
        "verloop.overview" to "Overview",
        "disclosure.expanded" to "expanded",
        "disclosure.collapsed" to "collapsed",
        // END GENERATED words
        "checkin.askCoach" to "Tell the coach",
        "checkin.counts" to "Counts towards your advice",
        "checkin.provisional" to "Gives a provisional advice",
        "checkin.saved" to "Saved · counts towards your advice",
        "checkin.savedProvisional" to "Saved · your advice is provisional",
        "checkin.savedShort" to "Saved",
        "checkin.moreSpot" to "1 more sore spot",
        "checkin.moreSpots" to "{n} more sore spots",
        "checkin.allSpots" to "All spots since yesterday",
        "checkin.allOnce" to "One tap for all {n}",
        "checkin.allSaved" to "All {n} saved",
        "checkin.allFailedOne" to "1 spot was not saved",
        "checkin.allFailed" to "{n} spots were not saved",
        "checkin.failed" to "‘{answer}’ was not saved",
        "checkin.failedOffline" to "‘{answer}’ was not saved: no connection",
        "checkin.refused" to "This spot is no longer open, your answer was not saved.",
        "checkin.alsoToday" to "Your answer counts on Today too.",
        "checkin.tapOther" to "Tap another to change it.",
        "today.goal.toGo" to "{kg} kg to go to {goal} kg",
        "today.goal.reached" to "goal weight reached",
        "today.more" to "Training, recovery and sleep",
        "today.more.sub" to "The numbers behind your advice",
    ),
)
