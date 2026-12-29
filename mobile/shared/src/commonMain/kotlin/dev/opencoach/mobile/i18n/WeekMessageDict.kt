package dev.opencoach.mobile.i18n

/**
 * The words of the Sunday message and the pause (help with planning, step 2): ADR 0051 section 9.2, copied verbatim, key by key by
 * `tools/words.mjs` (`--section 9.2`). `PlanningWordsParityTest` parses the ADR table and fails (never skips) when this file and the ADR differ by
 * one character or one key. `{day}`, `{time}`, `{range}` and `{n}` are filled by `WeekMessageText`; clients set the no-break spaces themselves.
 * The backend sends codes only.
 */
class WeekMessageDict(private val words: Map<String, String>) {
    /** The raw text of [key]; a missing key is a programming error, caught by the parity test and the snapshots. */
    operator fun get(key: String): String = words[key] ?: error("missing week message word: $key")
    val keys: Set<String> get() = words.keys
}

val Lang.weekMessage: WeekMessageDict get() = if (this == Lang.NL) NlWeekMessage else EnWeekMessage

val NlWeekMessage = WeekMessageDict(
    mapOf(
        // BEGIN GENERATED words (tools/words.mjs from ADR 0051 section 9.2; do not edit by hand)
        "week.msg.from.coach" to "Van je coach · {time}",
        "week.msg.from.coach.day" to "Van je coach · {day} {time}",
        "week.msg.from.rules" to "{day} {time}",
        "week.msg.title" to "Weekvoorstel, {range}",
        "week.msg.look" to "Bekijk in Week",
        "week.msg.skip" to "Niet deze week",
        "week.msg.row.spoken" to "{date}, {time}, {name}, {intensity}, {n} minuten",
        "week.msg.eased" to "Rustiger gemaakt voor een plek in je lichaam.",
        "week.msg.meals" to "Met {n} maaltijden. Die zie je in Week.",
        "week.msg.meals.one" to "Met 1 maaltijd. Die zie je in Week.",
        "week.msg.taken" to "Je plan staat.",
        "week.msg.taken.first" to "Je plan staat. Je eerste training is {day} om {time}: {name}.",
        "week.msg.week" to "Je week",
        "week.msg.taken.undo" to "Toch niet",
        "week.msg.skipped" to "Geen plan voor die week. Volgende zondag komt er weer een voorstel.",
        "week.msg.skipped.undo" to "Toch bekijken",
        "week.msg.stop" to "Nooit meer sturen",
        "week.msg.stopped" to "Hulp bij plannen staat uit.",
        "week.msg.stopped.undo" to "Zet terug",
        "week.msg.undo.over" to "Terugdraaien kan niet meer. Aanpassen kan in Week.",
        "week.msg.empty.coach" to "Ik weet nog niet wanneer je traint. Kies je vaste dagen, dan maak ik een voorstel.",
        "week.msg.empty.rules" to "We weten nog niet wanneer je traint. Kies je vaste dagen, dan staan ze in je week.",
        "week.msg.empty.link" to "Kies dagen",
        "week.msg.fixed.next" to "Komende week staan je {n} vaste trainingen.",
        "week.msg.fixed.next.one" to "Komende week staat je vaste training.",
        "week.msg.fixed.this" to "Deze week staan je {n} vaste trainingen.",
        "week.msg.fixed.this.one" to "Deze week staat je vaste training.",
        "week.msg.fixed.nothing.coach" to "Ik zet er niets bij.",
        "week.msg.fixed.nothing.rules" to "We zetten er niets bij.",
        "week.msg.pause.coach" to "Ik stuur even geen weekvoorstel.",
        "week.msg.pause.rules" to "We sturen even geen weekvoorstel.",
        "planning.paused" to "Op pauze. Er komt nu geen voorstel op zondag.",
        "planning.resume" to "Weer sturen",
        "planning.resumed" to "Volgende zondag komt er weer een voorstel.",
        // END GENERATED words
    ),
)

val EnWeekMessage = WeekMessageDict(
    mapOf(
        // BEGIN GENERATED words (tools/words.mjs from ADR 0051 section 9.2; do not edit by hand)
        "week.msg.from.coach" to "From your coach · {time}",
        "week.msg.from.coach.day" to "From your coach · {day} {time}",
        "week.msg.from.rules" to "{day} {time}",
        "week.msg.title" to "Week proposal, {range}",
        "week.msg.look" to "View in Week",
        "week.msg.skip" to "Not this week",
        "week.msg.row.spoken" to "{date}, {time}, {name}, {intensity}, {n} minutes",
        "week.msg.eased" to "Made easier for a spot in your body.",
        "week.msg.meals" to "With {n} meals. You can see them in Week.",
        "week.msg.meals.one" to "With 1 meal. You can see it in Week.",
        "week.msg.taken" to "Your plan is set.",
        "week.msg.taken.first" to "Your plan is set. Your first session is {day} at {time}: {name}.",
        "week.msg.week" to "Your week",
        "week.msg.taken.undo" to "Never mind",
        "week.msg.skipped" to "No plan for that week. Next Sunday there is a new proposal.",
        "week.msg.skipped.undo" to "View it after all",
        "week.msg.stop" to "Never send again",
        "week.msg.stopped" to "Help with planning is off.",
        "week.msg.stopped.undo" to "Undo",
        "week.msg.undo.over" to "This can no longer be undone. You can change it in Week.",
        "week.msg.empty.coach" to "I do not know yet when you train. Choose your fixed days and I will make a proposal.",
        "week.msg.empty.rules" to "We do not know yet when you train. Choose your fixed days and they will be in your week.",
        "week.msg.empty.link" to "Choose days",
        "week.msg.fixed.next" to "Next week has your {n} fixed sessions.",
        "week.msg.fixed.next.one" to "Next week has your fixed session.",
        "week.msg.fixed.this" to "This week has your {n} fixed sessions.",
        "week.msg.fixed.this.one" to "This week has your fixed session.",
        "week.msg.fixed.nothing.coach" to "I am not adding anything.",
        "week.msg.fixed.nothing.rules" to "We are not adding anything.",
        "week.msg.pause.coach" to "I am not sending a week proposal for now.",
        "week.msg.pause.rules" to "We are not sending a week proposal for now.",
        "planning.paused" to "Paused. No proposal comes on Sunday for now.",
        "planning.resume" to "Send again",
        "planning.resumed" to "Next Sunday there is a new proposal.",
        // END GENERATED words
    ),
)
