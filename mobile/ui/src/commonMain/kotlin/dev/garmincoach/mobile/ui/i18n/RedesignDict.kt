package dev.garmincoach.mobile.ui.i18n

import dev.garmincoach.mobile.i18n.Lang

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
        // ADR 0024 section 4.3 (the check-in through the coach), verbatim; RedesignWordsParityTest reads that table too.
        "checkin.askCoach" to "Vertel het de coach",
        "checkin.self" to "Zelf invullen",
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
        "checkin.self" to "Fill it in yourself",
        "today.goal.toGo" to "{kg} kg to go to {goal} kg",
        "today.goal.reached" to "goal weight reached",
        "today.more" to "Training, recovery and sleep",
        "today.more.sub" to "The numbers behind your advice",
    ),
)
