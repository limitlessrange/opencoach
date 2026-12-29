package dev.opencoach.mobile.text

import dev.opencoach.mobile.api.Batteries
import dev.opencoach.mobile.api.BatteriesWrite
import dev.opencoach.mobile.api.BatteryPart
import dev.opencoach.mobile.api.EnergyCheck
import dev.opencoach.mobile.api.EnergyMetric
import dev.opencoach.mobile.api.Valence
import dev.opencoach.mobile.i18n.Lang
import dev.opencoach.mobile.i18n.batteries
import dev.opencoach.mobile.i18n.energy

// ADR 0035 sections 2, 3 and 7 (batch BT5): what the card and the step screens of the daily check decide to show. Pure, so a test can prove each
// rule; the Composables only draw the answer. The daily mix is the server's: `items` are the date's statements in screen order and nothing
// here computes or reorders them (a port of `frontend/lib/batteries.ts` and the branches of `BatteryCard.tsx` / `BatteryFlow.tsx`).

/** `NEW`: nothing stored; `COMPLETE`: every part has a score; `PARTIAL`: something stored (an over-limit answer alone is partial). */
enum class CardKind { NEW, PARTIAL, COMPLETE }

/** The one verb of the card: "Beginnen", "Verder" (at [BatteryCardPlan.verbStart]) or "Aanpassen" (screen 1, answers selected). */
enum class CardVerb { START, RESUME, CHANGE }

/** One of the three rows of a complete card. [score] null = "Te weinig antwoorden" and no bar. */
data class ScoreRow(val part: BatteryPart, val name: String, val score: Int?, val spoken: String)

/** The old 1-5 answer of a day as `battery.old.answer` cut at its `{feeling}`: the word is drawn bold between the two parts. */
data class OldLine(val before: String, val feeling: String, val after: String) {
    val spoken: String get() = before + feeling + after
}

/** What the card draws (design batteries.md section 3). The Composable draws exactly these parts and decides nothing else. */
data class BatteryCardPlan(
    /** `battery.title` as the card's heading (also the focus target after the flow). False for an old day with only the old answer. */
    val heading: Boolean,
    /** `battery.error.date` with the alert role: midnight passed under an open flow. */
    val alert: Boolean,
    val intro: Boolean,
    /** "{n} van {total} ingevuld", the tally and `battery.card.kept`. */
    val progress: Boolean,
    /** The three rows. */
    val rows: Boolean,
    /** The day's over-limit line (true = "Over je grens: ja"); null = no line. */
    val overLimit: Boolean?,
    /** The old answer ("Moeheid: Erg moe", its note) and its own over-limit line when the day's batteries have none. */
    val old: EnergyCheck?,
    val oldOverLimit: Boolean?,
    val verb: CardVerb?,
    /** 0-based screen the verb opens on. */
    val verbStart: Int,
    /** "Wat is dit?". */
    val explain: Boolean,
)

/** How one answer is drawn: the stored one (check, 2.5 ink ring), the one on its way (the same ring, fill and weight, but no check yet) or a plain one. */
enum class AnswerLook { STORED, PENDING, PLAIN }

/** What sits in the slot under the statement: the hint, the failure line, or nothing (the last screen, the over-limit question, has no hint, a statement without words nothing). */
enum class StepSlot { NONE, HINT, FAILURE }

/** One screen of the flow. [statement] is null for a statement the words do not know (a newer server): then no answers show, "Sla over" still moves on. */
data class BatteryScreen(
    val number: Int,
    val total: Int,
    val tenth: Boolean,
    val part: BatteryPart?,
    val partName: String?,
    val statement: String?,
    val answers: List<String>,
    /** The stored answer's index in [answers]; on the over-limit screen (`tenth`: the last one) 0 = Ja, 1 = Nee. */
    val stored: Int?,
    val hint: String,
) {
    val known: Boolean get() = statement != null
    /** "Volgende" with a stored answer, else "Sla over". */
    val next: Boolean get() = stored != null
}

object BatteryShown {
    /** Which screens hold a stored answer, in screen order: the statements, then the over-limit question (the last screen). */
    fun tally(b: Batteries): List<Boolean> = b.items.map { it.answer != null } + (b.overLimit != null)

    /** The screen "Verder" opens: the first one without a stored answer; with every statement stored the first one (that is "Aanpassen"). 0-based. */
    fun firstOpen(b: Batteries): Int {
        val open = b.items.indexOfFirst { it.answer == null }
        if (open >= 0) return open
        return if (b.overLimit == null) b.items.size else 0
    }

    fun kind(b: Batteries): CardKind = if (b.complete) CardKind.COMPLETE else if (b.answered == 0) CardKind.NEW else CardKind.PARTIAL

    /** The last screen is the over-limit question, after the date's statements. */
    fun lastStep(b: Batteries): Int = b.items.size

    fun total(b: Batteries): Int = b.items.size + 1

    fun clamp(b: Batteries, step: Int): Int = step.coerceIn(0, lastStep(b))

    /** The stored answer of a screen: the statement's 0-4, or on the last screen Ja = 0, Nee = 1. */
    fun stored(b: Batteries, step: Int): Int? =
        if (step >= lastStep(b)) b.overLimit?.let { if (it) 0 else 1 } else b.items.getOrNull(step)?.answer

    /** What a tap on answer [i] sends: only that statement, or the over-limit answer on the last screen. */
    fun patch(b: Batteries, step: Int, i: Int): BatteriesWrite? =
        if (step >= lastStep(b)) BatteriesWrite(overLimit = i == 0) else b.items.getOrNull(step)?.let { BatteriesWrite(answers = mapOf(it.key to i)) }

    /** "Beginnen" and "Verder" have the heavy outline (2.5, `ink`, ADR 0035 section 11.8); "Aanpassen" is a text verb and has none. */
    fun heavyOutline(verb: CardVerb): Boolean = verb == CardVerb.START || verb == CardVerb.RESUME

    /** The look of an answer (ADR 0035 section 2.1/2.2): only what is stored shows the check; what is on its way is not drawn as stored (design review S2). */
    fun look(stored: Boolean, pending: Boolean): AnswerLook = if (stored) AnswerLook.STORED else if (pending) AnswerLook.PENDING else AnswerLook.PLAIN

    /** The check mark belongs to the stored look alone. */
    fun showsCheck(look: AnswerLook): Boolean = look == AnswerLook.STORED

    /** The slot under the statement. */
    fun slot(screen: BatteryScreen, failed: Boolean): StepSlot = when {
        !screen.known -> StepSlot.NONE
        failed -> StepSlot.FAILURE
        screen.tenth -> StepSlot.NONE
        else -> StepSlot.HINT
    }

    fun screen(lang: Lang, b: Batteries, step: Int, yesterday: Boolean): BatteryScreen {
        val w = lang.batteries
        val e = lang.energy
        val at = clamp(b, step)
        val tenth = at == lastStep(b)
        val item = if (tenth) null else b.items.getOrNull(at)
        val hint = w[if (yesterday) "battery.step.hintYesterday" else "battery.step.hint"]
        val statement = if (tenth) e[if (yesterday) "energy.check.overLimitYesterday" else "energy.check.overLimit"]
        else item?.let { statementOf(lang, it.key, yesterday) }
        val answers = if (tenth) listOf(e["energy.check.yes"], e["energy.check.no"]) else (0..4).map { w["battery.answer.$it"] }
        return BatteryScreen(at + 1, total(b), tenth, item?.battery, item?.let { w["battery.name.${it.battery.name}"] }, statement, answers, stored(b, at), hint)
    }

    /** The statement's words (`battery.item.KEY[.yesterday]`); null for a key with no words, never the raw key. */
    fun statementOf(lang: Lang, key: String, yesterday: Boolean): String? =
        "battery.item.$key${if (yesterday) ".yesterday" else ""}".takeIf { lang.batteries.has(it) }?.let { lang.batteries[it] }

    fun progress(lang: Lang, screen: BatteryScreen): String = lang.batteries.fill("battery.step.progress", "n" to screen.number.toString(), "total" to screen.total.toString())

    /** What the focused progress line says: "Opgeslagen." (after a saved tap), the progress, the part and the statement, in that order (ADR 0035 section 2.2). */
    fun spoken(lang: Lang, screen: BatteryScreen, saved: Boolean): String =
        listOfNotNull(if (saved) lang.batteries["battery.step.saved"] else null, progress(lang, screen) + ".", screen.partName?.let { "$it." }, screen.statement).joinToString(" ")

    /** "3 van 10 ingevuld". */
    fun count(lang: Lang, b: Batteries): String = lang.batteries.fill("battery.card.progress", "n" to b.answered.toString(), "total" to b.total.toString())

    /**
     * AX3 and up (design review M2/M3): the Energie text role is at its cap there (36.8), where a chosen answer at weight 680 no longer fits its
     * row ("Klopt grotendeels" wraps) and "Opgeslagen." no longer shares a line with the progress. Under "Grote letters" (28) both fit. Then the
     * chosen answer keeps weight 400 (the ring, the fill and the check still mark it) and the cue has its own reserved line.
     */
    fun largestType(textSp: Float): Boolean = textSp >= LARGEST_TYPE_SP

    const val LARGEST_TYPE_SP = 32f

    /** The three rows in part order. */
    fun rows(lang: Lang, b: Batteries): List<ScoreRow> = listOf(BatteryPart.BODY, BatteryPart.FEELING, BatteryPart.MIND).map { part ->
        val w = lang.batteries
        val name = w["battery.name.${part.name}"]
        val n = b.scores.of(part)
        ScoreRow(part, name, n, if (n == null) w.fill("battery.score.noneAlt", "part" to name) else w.fill("battery.score.alt", "part" to name, "n" to n.toString()))
    }

    /** "Moeheid: " + **Erg moe**: the word of `energy.check.<level>` inside `battery.old.answer`. Null for a level with no word (never a raw number). */
    fun oldLine(lang: Lang, level: Int): OldLine? {
        val key = "energy.check.$level"
        if (!lang.energy.has(key)) return null
        val parts = lang.batteries["battery.old.answer"].split("{feeling}")
        return OldLine(parts.first(), lang.energy[key], parts.drop(1).joinToString("{feeling}"))
    }

    /**
     * The card of block 4 (ADR 0035 sections 2.5, 3). Nothing for a day with neither `batteries` nor an old answer (an older server), unless a date
     * error is to be told. [dateError] = a write was refused for the date (midnight passed): the card keeps its heading, says so, and offers no verb.
     */
    fun card(b: Batteries?, check: EnergyCheck?, yesterday: Boolean, dateError: Boolean): BatteryCardPlan? {
        if (b == null && check == null && !dateError) return null
        if (b == null) {
            // an old day: the old answer alone (no heading); after a date error the heading and the line stay (B8)
            return BatteryCardPlan(heading = dateError, alert = dateError, intro = false, progress = false, rows = false, overLimit = null, old = check, oldOverLimit = check?.overLimit, verb = null, verbStart = 0, explain = false)
        }
        val editable = b.editable && !dateError
        val old = check
        val oldOver = if (old != null && b.overLimit == null) old.overLimit else null
        return when {
            !editable || kind(b) == CardKind.COMPLETE ->
                BatteryCardPlan(true, dateError, false, false, true, b.overLimit, old, oldOver, if (editable) CardVerb.CHANGE else null, 0, true)
            kind(b) == CardKind.NEW ->
                BatteryCardPlan(true, false, true, false, false, null, old, oldOver, CardVerb.START, 0, true)
            else ->
                BatteryCardPlan(true, false, false, true, false, null, old, oldOver, CardVerb.RESUME, firstOpen(b), true)
        }
    }

    /** The card moves up under the number from 16:00 until it is complete (ADR 0035 section 2.6); today only, and only when there is a card to move. */
    fun cardUp(yesterday: Boolean, hour: Int, b: Batteries?): Boolean = !yesterday && EnergyChart.checkIsDue(hour) && b != null && !b.complete

    /** The sentence of a pattern card (ADR 0035 section 7.7 note): the energy words first, then the batteries words. Null when neither has it. */
    fun patternSentence(lang: Lang, metric: EnergyMetric, valence: Valence, item: String): String? {
        val key = "energy.patterns.${metric.name}.${valence.name}"
        return when {
            lang.energy.has(key) -> lang.energy.fill(key, "item" to item)
            lang.batteries.has(key) -> lang.batteries.fill(key, "item" to item)
            else -> null
        }
    }
}
