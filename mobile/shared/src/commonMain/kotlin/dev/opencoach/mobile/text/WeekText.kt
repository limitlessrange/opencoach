package dev.opencoach.mobile.text

import dev.opencoach.mobile.api.AvailabilityStatus
import dev.opencoach.mobile.api.CallReason
import dev.opencoach.mobile.api.CallReasonCode
import dev.opencoach.mobile.api.PerformingWeek
import dev.opencoach.mobile.api.Status
import dev.opencoach.mobile.api.Valence
import dev.opencoach.mobile.api.VerloopWeek
import dev.opencoach.mobile.api.WeekEvidence
import dev.opencoach.mobile.api.WeekPush
import dev.opencoach.mobile.api.WeekSignal
import dev.opencoach.mobile.api.WeekVerdict
import dev.opencoach.mobile.format.CalendarDate
import dev.opencoach.mobile.format.formatDayRange
import dev.opencoach.mobile.format.formatNumber
import dev.opencoach.mobile.format.isoWeek
import dev.opencoach.mobile.i18n.Lang
import dev.opencoach.mobile.i18n.v3
import dev.opencoach.mobile.i18n.week

// "Fitter of voorzichtig" (ADR 0020, design D27-D32) as text models. Codes and numbers of `performing.week` in, the words
// of ADR 0020 section 7 out. Today shows ONE line, the effective verdict (the early sentence wins, W8); the page shows
// the evaluation behind that line; Verloop shows the settled word per week.

/** What the effective sentence is made of. */
enum class WeekKind { FITTER, STABLE, WATCH, EARLY, LEARNING, NO_DATA }

/** The effective sentence: [head] plus its [tail] (the lede tail on the page; Today shows only the head). */
data class WeekSentence(val kind: WeekKind, val head: String, val tail: String)

/** Today's row under the Presteren answer (D27): one line and its spoken form. */
data class WeekRowToday(val text: String, val spoken: String)

/** How heavy a word is set: 640 ink, 400 ink, or ink3 (muted). */
enum class WordWeight { STRONG, REGULAR, MUTED }

/** One of the 6 rows of "Wat meetelt" (D28): [mark] is "+" / "−" or null, [push] null on a muted row. */
data class WeekEvidenceRow(
    val signal: WeekSignal,
    val name: String,
    val mark: String?,
    val push: String?,
    val pushWeight: WordWeight,
    val text: String,
    val detail: String?,
    val muted: Boolean,
    val spoken: String,
)

/** One of "De laatste 8 weken" (D28). */
data class WeekListRow(val label: String, val range: String, val word: String, val weight: WordWeight, val spoken: String)

data class WeekPageModel(
    val title: String,
    val head: String,
    val tail: String,
    val range: String,
    val evidenceTitle: String,
    val evidenceSub: String,
    val evidence: List<WeekEvidenceRow>,
    /** ADR 0048 R23: "+ in je voordeel · - in je nadeel", only when at least one row has a mark; null = the key is not drawn. */
    val key: String?,
    val lede: String,
    val cadence: String,
    val weeksTitle: String,
    val weeks: List<WeekListRow>,
)

/**
 * The week's word on a Verloop row (D29). [spoken] = "weekoordeel: fitter" (Verloop), [bare] = "fitter" (the 8-week list); both empty for an unknown code.
 */
data class WeekWord(val text: String, val weight: WordWeight, val spoken: String, val bare: String)

object WeekText {
    private const val MINUS = "−"

    private fun joinAnd(items: List<String>, lang: Lang): String = when (items.size) {
        0 -> ""
        1 -> items[0]
        else -> items.dropLast(1).joinToString(", ") + lang.week.and + items.last()
    }

    /** The signal phrases of the verdict's way ("hogere VO2 max en lagere rusthartslag"); unknown signals are skipped. */
    fun signalPhrases(signals: List<WeekSignal>, careful: Boolean, lang: Lang): String {
        val map = if (careful) lang.week.signalCareful else lang.week.signalFitter
        return joinAnd(signals.mapNotNull { map[it] }, lang)
    }

    /** A number with at most [max] decimals and no trailing zeros: 55.0 -> "55", 1.40 -> "1,4", 1.42 -> "1,42". */
    private fun num(value: Double?, lang: Lang, max: Int = 1): String {
        if (value == null) return "–"
        val full = formatNumber(value, lang, max)
        val separator = if (lang == Lang.NL) ',' else '.'
        return if (max > 0 && full.contains(separator)) full.trimEnd('0').trimEnd(separator) else full
    }

    private fun CalendarDate.iso() = toString()

    private fun earlyRange(asOf: String, lang: Lang): String {
        val end = CalendarDate.parse(asOf) ?: return asOf
        return formatDayRange(end.plusDays(-6).iso(), asOf, lang)
    }

    /**
     * The effective sentence (W8): the early one when `early` is non-null, else the settled verdict, else the null line
     * (LEARNING progress, NO_DATA). Null when there is nothing to say (no week, an unknown code, an OK null verdict).
     */
    fun sentence(week: PerformingWeek?, lang: Lang): WeekSentence? {
        week ?: return null
        val w = lang.week
        val early = week.early
        if (early != null) {
            val phrases = signalPhrases(early.signals, true, lang)
            return WeekSentence(WeekKind.EARLY, w.early, if (phrases.isEmpty()) "" else w.tailSignals(phrases))
        }
        return when (week.verdict) {
            WeekVerdict.FITTER -> WeekSentence(WeekKind.FITTER, w.verdict[WeekVerdict.FITTER] ?: return null, signalTail(week, false, lang))
            WeekVerdict.WATCH -> WeekSentence(WeekKind.WATCH, w.verdict[WeekVerdict.WATCH] ?: return null, signalTail(week, true, lang))
            WeekVerdict.STABLE -> WeekSentence(WeekKind.STABLE, w.verdict[WeekVerdict.STABLE] ?: return null, w.tailStable)
            WeekVerdict.UNKNOWN -> null
            null -> {
                val a = week.availability
                val have = a.have
                val need = a.need
                when {
                    a.status == AvailabilityStatus.LEARNING && have != null && need != null -> WeekSentence(WeekKind.LEARNING, w.learning(have, need), w.tailLearning)
                    a.status == AvailabilityStatus.NO_DATA -> WeekSentence(WeekKind.NO_DATA, w.noData, w.tailNoData)
                    else -> null
                }
            }
        }
    }

    private fun signalTail(week: PerformingWeek, careful: Boolean, lang: Lang): String {
        val phrases = signalPhrases(week.signals, careful, lang)
        return if (phrases.isEmpty()) "" else lang.week.tailSignals(phrases)
    }

    /** Today's row (D27): hidden while Today itself is learning, and when there is no sentence. */
    fun todayRow(status: Status, lang: Lang): WeekRowToday? {
        if (status.learning.active) return null
        val s = sentence(status.performing.week, lang) ?: return null
        return WeekRowToday(s.head, lang.week.a11yTodayRow(s.head))
    }

    /** The Presteren page door's small line: the effective sentence (D28, entry points). */
    fun doorPreview(status: Status, lang: Lang): String? = sentence(status.performing.week, lang)?.head

    private fun name(signal: WeekSignal, lang: Lang): String = lang.week.signal[signal] ?: ""

    private fun judgedMark(e: WeekEvidence): String? = when (e.valence) {
        Valence.BETTER -> "+"
        Valence.WORSE -> MINUS
        else -> null
    }

    private fun pushWord(e: WeekEvidence, lang: Lang): Pair<String, WordWeight> {
        val w = lang.week
        return when {
            e.push == WeekPush.FITTER -> w.pushFitter to WordWeight.STRONG
            e.push == WeekPush.CAREFUL -> w.pushCareful to WordWeight.STRONG
            // W16: an unknown push renders as NONE, neutral and not emphasised.
            e.push == WeekPush.NONE && e.valence == Valence.WORSE -> w.pushBlocks to WordWeight.STRONG
            else -> w.pushNone to WordWeight.MUTED
        }
    }

    /** A muted row says what it has, or that it has too little (D28 "Muted rows"). */
    private fun mutedText(e: WeekEvidence, lang: Lang): String {
        val w = lang.week
        val now = e.now
        return when (e.signal) {
            WeekSignal.FITNESS_AGE -> if (now != null) w.rowFitnessAgeContext(num(now, lang)) else w.rowMissing
            WeekSignal.VO2_MAX -> if (now != null) w.rowNowOnly(num(now, lang)) else w.rowMissing
            WeekSignal.RESTING_HR -> if (now != null) w.rowNowOnly(w.valueRestingHr(num(now, lang))) else w.rowMissing
            WeekSignal.HRV -> if (now != null) w.rowNowOnly(w.valueHrv(num(now, lang))) else w.rowMissing
            WeekSignal.RECOVERY -> {
                val of = e.of
                if (now != null && of != null && of in 1..3) w.rowRecoveryFew(num(now, lang, 0), num(of.toDouble(), lang, 0)) else w.rowMissing
            }
            else -> w.rowMissing
        }
    }

    private fun judgedText(e: WeekEvidence, lang: Lang): String? {
        val w = lang.week
        val now = e.now ?: return null
        return when (e.signal) {
            WeekSignal.VO2_MAX -> w.rowVo2(num(e.then, lang), num(now, lang))
            WeekSignal.FITNESS_AGE -> w.rowFitnessAge(num(e.then, lang), num(now, lang))
            WeekSignal.RESTING_HR -> w.rowRestingHr(num(now, lang), num(e.then, lang))
            WeekSignal.HRV -> w.rowHrv(num(now, lang), num(e.then, lang))
            // W15: row.LOAD for every LOAD row; `strong` stays in the JSON but has no word of its own.
            WeekSignal.LOAD -> w.rowLoad(num(now, lang, 2))
            WeekSignal.RECOVERY -> e.of?.let { w.rowRecovery(num(now, lang, 0), num(it.toDouble(), lang, 0)) }
            WeekSignal.UNKNOWN -> null
        }
    }

    private fun cap(s: String) = if (s.isEmpty()) s else s[0].uppercaseChar() + s.substring(1)

    fun evidenceRow(e: WeekEvidence, lang: Lang): WeekEvidenceRow {
        val w = lang.week
        val name = name(e.signal, lang)
        // Fitness age without a `then` is context, never judged, whatever the flag says.
        val judged = e.judged && !(e.signal == WeekSignal.FITNESS_AGE && e.then == null)
        val text = if (judged) judgedText(e, lang) else null
        if (!judged || text == null) {
            val muted = mutedText(e, lang)
            return WeekEvidenceRow(e.signal, name, null, null, WordWeight.MUTED, muted, null, true, "$name: $muted. ${cap(w.rowNotCounted)}.")
        }
        val (push, weight) = pushWord(e, lang)
        val detail = if (e.signal == WeekSignal.LOAD && e.acute7d != null && e.chronic28dWeekly != null) w.rowLoadDetail(num(e.acute7d, lang, 0), num(e.chronic28dWeekly, lang, 0)) else null
        // W18: the detail joins with ", ", the spoken push word starts with a capital.
        val spoken = "$name: ${listOfNotNull(text, detail).joinToString(", ")}. ${cap(push)}."
        return WeekEvidenceRow(e.signal, name, judgedMark(e), push, weight, text, detail, false, spoken)
    }

    /** The newest 8 weeks, newest first; the first is the current week (D28). */
    fun weekList(status: Status, lang: Lang): List<WeekListRow> {
        val t = lang.v3
        return status.weeks.reversed().take(8).mapIndexed { i, wk ->
            val label = when (i) {
                0 -> t.thisWeek
                1 -> t.lastWeek
                else -> t.weekNumber(isoWeek(wk.from) ?: 0)
            }
            val range = formatDayRange(wk.from, wk.to, lang)
            val word = word(wk, current = i == 0, lang)
            // "{label}, {range}: {word}" with the bare word; an unknown code speaks nothing extra.
            val spoken = if (word.bare.isEmpty()) "$label, $range" else "$label, $range: ${word.bare}"
            WeekListRow(label, range, word.text, word.weight, spoken)
        }
    }

    /**
     * Verloop (D29): FITTER / WATCH 640 ink, STABLE 400 ink, a null current week "loopt nog", a null past week "—" (ink3);
     * a code this app does not know shows "—" and speaks nothing.
     */
    fun word(wk: VerloopWeek, current: Boolean, lang: Lang): WeekWord {
        val w = lang.week
        val known = wk.fitness?.let { w.verloopWord[it] }
        val weight = when (wk.fitness) {
            WeekVerdict.FITTER, WeekVerdict.WATCH -> WordWeight.STRONG
            WeekVerdict.STABLE -> WordWeight.REGULAR
            else -> WordWeight.MUTED
        }
        return when {
            known != null -> WeekWord(known, weight, w.verloopWordA11y(known), known)
            wk.fitness == WeekVerdict.UNKNOWN -> WeekWord("—", WordWeight.MUTED, "", "")
            current -> WeekWord(w.verloopCurrent, WordWeight.MUTED, w.verloopWordA11y(w.verloopCurrent), w.verloopCurrent)
            else -> WeekWord("—", WordWeight.MUTED, w.verloopNone, w.verloopNone)
        }
    }

    /** The page (D28): the evaluation behind the effective sentence. Null without a week (the page shows its error line). */
    fun page(status: Status, lang: Lang): WeekPageModel? {
        val week = status.performing.week ?: return null
        val w = lang.week
        val s = sentence(week, lang)
        val early = week.early
        // W16: a row of an unknown signal is skipped.
        val rows = (early?.evidence ?: week.evidence).filter { it.signal != WeekSignal.UNKNOWN }.map { evidenceRow(it, lang) }
        val range = when {
            early != null -> w.weekEarly(earlyRange(early.asOf, lang))
            week.from != null -> w.weekRange(formatDayRange(week.from, week.to, lang))
            else -> ""
        }
        val head = s?.head ?: ""
        return WeekPageModel(
            title = w.pageTitle,
            head = head,
            tail = s?.tail ?: "",
            range = range,
            evidenceTitle = w.sectionEvidence,
            evidenceSub = w.sectionEvidenceSub,
            evidence = rows,
            key = w.key.takeIf { rows.any { it.mark != null } },
            lede = w.pageLede,
            cadence = w.pageCadence,
            weeksTitle = w.sectionWeeks,
            weeks = weekList(status, lang),
        )
    }

    fun error(lang: Lang): String = lang.week.error

    // ---- Call reasons, the because mover, the Kracht hold ----

    /** "Pas deze week op jezelf (hogere rusthartslag en veel belasting)": lead + " (rest)", no full stop. */
    fun reasonLine(r: CallReason, lang: Lang): String? {
        val w = lang.week
        return when (r.code) {
            CallReasonCode.WEEK_CAREFUL -> {
                val s = signalPhrases(r.signals, true, lang)
                when {
                    s.isEmpty() -> (if (r.early) w.early else w.verdict[WeekVerdict.WATCH] ?: "").trimEnd('.')
                    r.early -> w.reasonCarefulEarly(s)
                    else -> w.reasonCareful(s)
                }
            }
            CallReasonCode.WEEK_FITTER -> {
                val s = signalPhrases(r.signals, false, lang)
                if (s.isEmpty()) (w.verdict[WeekVerdict.FITTER] ?: "").trimEnd('.') else w.reasonFitter(s)
            }
            else -> null
        }
    }

    /** The mover of the because line: "je laatste weken" (early: "je laatste dagen"). */
    fun mover(r: CallReason, lang: Lang): String = if (r.early) lang.week.becauseCarefulEarly else lang.week.becauseCareful
}
