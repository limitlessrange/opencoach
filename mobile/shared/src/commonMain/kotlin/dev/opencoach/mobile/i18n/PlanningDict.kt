package dev.opencoach.mobile.i18n

/**
 * The words of "Hulp bij plannen" (help with planning), step 1: ADR 0051 section 9.1, copied verbatim, key by key by `tools/words.mjs`
 * (`--section 9.1`). `PlanningWordsParityTest` parses the ADR table and fails (never skips) when this file and the ADR differ by one
 * character or one key. Clients set the no-break spaces themselves (`PlanningText.glueTime`). The backend sends codes only.
 */
class PlanningDict(private val words: Map<String, String>) {
    /** The raw text of [key]; a missing key is a programming error, caught by the parity test and the snapshots. */
    operator fun get(key: String): String = words[key] ?: error("missing planning word: $key")
    val keys: Set<String> get() = words.keys
}

val Lang.planning: PlanningDict get() = if (this == Lang.NL) NlPlanning else EnPlanning

val NlPlanning = PlanningDict(
    mapOf(
        // BEGIN GENERATED words (tools/words.mjs from ADR 0051 section 9.1; do not edit by hand)
        "planning.question" to "Kun je hulp of een duwtje gebruiken bij het plannen van je week?",
        "planning.yes" to "Ja, graag",
        "planning.no" to "Nee, ik plan zelf",
        "planning.setup.yes" to "Elke zondag krijg je een voorstel voor je week. Jij beslist of je het neemt.",
        "planning.setup.no" to "Goed, je plant zelf. Aanzetten kan altijd in Instellingen › Functies.",
        "planning.once.body" to "Elke zondag krijg je dan een voorstel voor je week. Jij beslist of je het neemt.",
        "planning.once.foot" to "Dit vragen we maar één keer.",
        "planning.once.yes.sunday" to "Op zondag rond 18:00 staat je eerste voorstel op Vandaag.",
        "planning.once.yes.tonight" to "Vanavond rond 18:00 staat je eerste voorstel op Vandaag.",
        "planning.once.yes.next" to "Volgende zondag rond 18:00 staat je eerste voorstel op Vandaag.",
        "planning.once.now" to "Maak nu een plan",
        "planning.once.undo" to "Toch niet",
        "planning.once.change" to "Wijzig",
        "planning.name" to "Hulp bij plannen",
        "planning.on" to "Elke zondag een voorstel voor je week. Jij beslist of je het neemt.",
        "planning.off" to "Uit: geen voorstel voor je week op zondag.",
        "planning.done.on.sunday" to "Hulp bij plannen staat aan. Zondag rond 18:00 komt je voorstel.",
        "planning.done.on.tonight" to "Hulp bij plannen staat aan. Vanavond rond 18:00 komt je voorstel.",
        "planning.done.on.next" to "Hulp bij plannen staat aan. Volgende zondag rond 18:00 komt je voorstel.",
        "planning.done.on.week" to "Hulp bij plannen staat aan, en Weekplan ook.",
        "planning.done.off" to "Hulp bij plannen staat uit. Je plan en de tab Week blijven.",
        // END GENERATED words
    ),
)

val EnPlanning = PlanningDict(
    mapOf(
        // BEGIN GENERATED words (tools/words.mjs from ADR 0051 section 9.1; do not edit by hand)
        "planning.question" to "Could you use some help or a nudge with planning your week?",
        "planning.yes" to "Yes, please",
        "planning.no" to "No, I plan myself",
        "planning.setup.yes" to "Every Sunday you get a proposal for your week. You decide whether to use it.",
        "planning.setup.no" to "Fine, you plan yourself. You can always turn it on in Settings › Functions.",
        "planning.once.body" to "You then get a proposal for your week every Sunday. You decide whether to use it.",
        "planning.once.foot" to "We only ask this once.",
        "planning.once.yes.sunday" to "On Sunday around 18:00 your first proposal appears on the Today tab.",
        "planning.once.yes.tonight" to "This evening around 18:00 your first proposal appears on the Today tab.",
        "planning.once.yes.next" to "Next Sunday around 18:00 your first proposal appears on the Today tab.",
        "planning.once.now" to "Make a plan now",
        "planning.once.undo" to "Never mind",
        "planning.once.change" to "Change",
        "planning.name" to "Help with planning",
        "planning.on" to "A proposal for your week every Sunday. You decide whether to use it.",
        "planning.off" to "Off: no proposal for your week on Sunday.",
        "planning.done.on.sunday" to "Help with planning is on. Your proposal comes on Sunday around 18:00.",
        "planning.done.on.tonight" to "Help with planning is on. Your proposal comes this evening around 18:00.",
        "planning.done.on.next" to "Help with planning is on. Your proposal comes next Sunday around 18:00.",
        "planning.done.on.week" to "Help with planning is on, and so is Week plan.",
        "planning.done.off" to "Help with planning is off. Your plan and the Week tab stay.",
        // END GENERATED words
    ),
)
