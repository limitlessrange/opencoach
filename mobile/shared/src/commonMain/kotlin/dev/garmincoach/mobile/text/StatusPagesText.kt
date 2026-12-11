package dev.garmincoach.mobile.text

import dev.garmincoach.mobile.api.BodyAnswer
import dev.garmincoach.mobile.api.CallLevel
import dev.garmincoach.mobile.api.CallReasonCode
import dev.garmincoach.mobile.api.Healing
import dev.garmincoach.mobile.api.History
import dev.garmincoach.mobile.api.PatternDirection
import dev.garmincoach.mobile.api.ReasonEffect
import dev.garmincoach.mobile.api.SlopeMetric
import dev.garmincoach.mobile.api.Status
import dev.garmincoach.mobile.api.ThenVsNow
import dev.garmincoach.mobile.api.TrendDirection
import dev.garmincoach.mobile.format.CalendarDate
import dev.garmincoach.mobile.format.formatDayMonth
import dev.garmincoach.mobile.format.formatDayRange
import dev.garmincoach.mobile.format.formatDayShort
import dev.garmincoach.mobile.format.formatNumber
import dev.garmincoach.mobile.format.formatTypeKey
import dev.garmincoach.mobile.format.formatWeekdayLong
import dev.garmincoach.mobile.format.formatWeekdayShort
import dev.garmincoach.mobile.format.isoWeek
import dev.garmincoach.mobile.i18n.Lang
import dev.garmincoach.mobile.i18n.noGarmin
import dev.garmincoach.mobile.i18n.v3

// Text models of the v3 pages behind Vandaag: Verloop (SlopeTable, WeekRow, DayRow), the healing spot page and the
// readiness receipt of Alle cijfers (system.md §3, §7). Codes and numbers from ADR 0014 in, words out.

data class ThenNowRow(
    val metric: SlopeMetric,
    val mark: Mark?,
    val name: String,
    val unit: String,
    val then: String,
    val now: String,
    val word: String,
    val thenValue: Double?,
    val nowValue: Double?,
)

data class WeekRowModel(
    val title: String,
    val range: String,
    val performing: String?,
    val recovered: String?,
    val shortNights: String?,
    /** ADR 0020 D29: the weekly verdict's word at the right end of the week line. */
    val word: WeekWord,
    /** The whole row as one spoken label: "Deze week, 23 – 29 nov: 4 trainingen, ..., weekoordeel: fitter". */
    val spoken: String,
    /** D84 (S16c): at most 3 sport lines in served order, then the "+n andere" line; empty without sessions. */
    val sports: List<SportLine> = emptyList(),
    val moreSports: String? = null,
    /** ADR 0033 E42: false for mode NONE, a row of sport lines only (no counts, no week word). */
    val garmin: Boolean = true,
    /** ADR 0033 E45: `nog.week.empty` under the heading of a NONE week without a manual session; null otherwise. */
    val empty: String? = null,
)

/** One sport of a week row: its parts ("Hardlopen 3 keer", "21,4 km", "belasting 312"); [text] joins them with " · ". */
data class SportLine(val parts: List<String>) {
    val text: String get() = parts.joinToString(" · ")
}

data class DayRowModel(val date: String, val label: String, val sport: String, val sub: String?, val readiness: String)

data class VerloopModel(
    val top: String,
    val ledeHead: String,
    val ledeTail: String,
    val slopeTakeaway: String,
    val thenLabel: String,
    val slope: List<ThenNowRow>,
    val slopeWhat: String,
    val weeks: List<WeekRowModel>,
    val days: List<DayRowModel>,
)

object VerloopText {
    private fun cap(s: String) = if (s.isEmpty()) s else s[0].uppercaseChar() + s.substring(1)

    private fun markOf(m: SlopeMetric): Mark? = when (m) {
        SlopeMetric.RESTING_HR -> Mark.RHR
        SlopeMetric.HRV -> Mark.HRV
        SlopeMetric.SLEEP_DURATION -> Mark.SLEEP
        SlopeMetric.PAIN_DAYS -> Mark.MODERATE
        else -> null
    }

    fun value(m: SlopeMetric, v: Double?, lang: Lang): String = when {
        v == null -> "—"
        m == SlopeMetric.SLEEP_DURATION -> {
            val minutes = kotlin.math.round(v).toInt()
            "${minutes / 60}:${(minutes % 60).toString().padStart(2, '0')}"
        }
        else -> formatNumber(v, lang)
    }

    fun thenNowRow(r: ThenVsNow, lang: Lang): ThenNowRow {
        val t = lang.v3
        val (name, unit) = t.slopeNames[r.metric] ?: ("" to "")
        return ThenNowRow(r.metric, markOf(r.metric), name, unit, value(r.metric, r.then, lang), value(r.metric, r.now, lang),
            r.direction?.takeIf { it != TrendDirection.UNKNOWN }?.let { t.direction(r.metric, it) } ?: "", r.then, r.now)
    }

    fun slopeTakeaway(rows: List<ThenVsNow>, lang: Lang): String {
        val t = lang.v3
        val changed = rows.filter { it.direction == TrendDirection.UP || it.direction == TrendDirection.DOWN }
            .map { t.slopeChange(it.metric, it.direction ?: TrendDirection.STABLE) }
        val stable = rows.any { it.direction == TrendDirection.STABLE }
        return cap(t.slopeTakeaway(changed, stable))
    }

    /**
     * [garmin] = false (ADR 0033 E42, mode NONE): the sport lines only, no Garmin counts and no week word (no "geen ochtenden",
     * no dash for a missing metric).
     */
    fun weeks(status: Status, lang: Lang, garmin: Boolean = true): List<WeekRowModel> {
        val t = lang.v3
        val newestFirst = status.weeks.reversed()
        return newestFirst.take(4).mapIndexed { i, w ->
            val title = when (i) {
                0 -> t.thisWeek
                1 -> t.lastWeek
                else -> t.weekNumber(isoWeek(w.from) ?: 0)
            }
            val range = formatDayRange(w.from, w.to, lang)
            val performing = if (garmin) w.performingState?.let { t.performing[it] } else null
            val recovered = if (garmin && w.judgedMornings > 0) t.recoveredMornings(w.recoveredMornings, w.judgedMornings) else null
            val shortNights = if (garmin && w.nights > 0) t.shortNights(w.shortNights) else null
            val word = if (garmin) WeekText.word(w, current = i == 0, lang = lang) else WeekWord("", WordWeight.MUTED, "", "")
            // D29: "…, weekoordeel: fitter"; the row is read as one label, so no part is replaced by another.
            val sportLines = w.sports.take(3).map { s ->
                SportLine(t.verloopSport(
                    formatTypeKey(s.typeKey, lang), s.sessions,
                    s.distanceMeters?.takeIf { it > 0 }?.let { formatNumber(it / 1000.0, lang, 1) },
                    s.load?.let { formatNumber(it, lang) },
                ))
            }
            val more = (w.sports.size - 3).takeIf { it > 0 }?.let { t.verloopMoreSports(it) }
            // The sport lines come before the week word, which stays last (D29).
            // ADR 0033 E45: without a Garmin a week without a manual session keeps its heading and says so (the four weeks stay a fixed frame).
            val empty = if (!garmin && sportLines.isEmpty()) lang.noGarmin["nog.week.empty"] else null
            val parts = listOfNotNull(performing, recovered, shortNights) + sportLines.map { it.text } + listOfNotNull(more, word.spoken.takeIf { it.isNotEmpty() })
            val spoken = when {
                empty != null -> "$title, $range: $empty"
                parts.isEmpty() -> "$title, $range"
                else -> "$title, $range: ${parts.joinToString(", ")}"
            }
            WeekRowModel(title, range, performing, recovered, shortNights, word, spoken, sportLines, more, garmin, empty)
        }
    }

    fun days(status: Status, history: History?, lang: Lang): List<DayRowModel> {
        val t = lang.v3
        return status.performing.days.takeLast(7).reversed().map { d ->
            val sport = d.typeKeys.takeIf { it.isNotEmpty() }?.joinToString(", ") { formatTypeKey(it, lang).lowercase() } ?: t.rest
            val score = history?.days?.firstOrNull { it.date == d.date }?.readinessScore
            DayRowModel(
                date = d.date,
                label = "${formatWeekdayShort(d.date, lang)} ${CalendarDate.parse(d.date)?.day ?: ""}",
                sport = sport,
                sub = if (d.date == status.date) t.today else null,
                readiness = formatNumber(score, lang),
            )
        }
    }

    fun model(status: Status, history: History?, lang: Lang): VerloopModel {
        val t = lang.v3
        val current = status.weeks.lastOrNull()
        val lede = t.verloopLede(
            current?.performingState?.let { t.performing[it] } ?: status.performing.state?.let { t.performing[it] },
            status.recovery.state?.let { t.recovery[it] },
            current?.takeIf { it.nights > 0 }?.shortNights,
        )
        val comma = lede.indexOf(", ")
        val thenFrom = CalendarDate.parse(status.date)?.plusDays(-34)?.toString()
        val thenTo = CalendarDate.parse(status.date)?.plusDays(-28)?.toString()
        return VerloopModel(
            top = t.verloopTop(isoWeek(status.date) ?: 0),
            ledeHead = if (comma < 0) lede else lede.substring(0, comma + 1),
            ledeTail = if (comma < 0) "" else lede.substring(comma + 1),
            slopeTakeaway = slopeTakeaway(status.thenVsNow, lang),
            thenLabel = formatDayShort(thenFrom, lang),
            slope = status.thenVsNow.map { thenNowRow(it, lang) },
            slopeWhat = t.slopeWhat(formatDayRange(thenFrom, thenTo, lang)),
            weeks = weeks(status, lang),
            days = days(status, history, lang),
        )
    }

    /**
     * ADR 0033 E42/E32, mode NONE: the lede is `nog.verloop` (no date, no top line); no slope, no bands, no Per dag; Per week
     * stays with the manual sessions in its sport lines only.
     */
    fun noGarminModel(status: Status, lang: Lang): VerloopModel = VerloopModel(
        top = "",
        ledeHead = lang.noGarmin["nog.verloop"],
        ledeTail = "",
        slopeTakeaway = "",
        thenLabel = "",
        slope = emptyList(),
        slopeWhat = "",
        weeks = weeks(status, lang, garmin = false),
        days = emptyList(),
    )
}

data class ReportRow(val date: String, val mark: Mark?, val text: String, val sub: String?, val pending: Boolean)

data class PastRow(val range: String, val days: String)

data class PatternRow(val line: String, val count: String)

data class HealingPageModel(
    val eyebrow: String,
    val healingWord: String?,
    val mark: Mark,
    val ledeHead: String,
    val ledeTail: String,
    val reported: String?,
    val curveTakeaway: String,
    /** D81 B17: the question stays after an answer (the track shows today's answer and can change it); null without an open spot. */
    val question: String?,
    /** Today's answer for this spot (the same record as Vandaag's), selected on the track; null before an answer. */
    val todayAnswer: BodyAnswer?,
    val patterns: List<PatternRow>,
    val reports: List<ReportRow>,
    val past: List<PastRow>,
    val pastCount: String?,
)

object HealingText {
    private fun cap(s: String) = if (s.isEmpty()) s else s[0].uppercaseChar() + s.substring(1)

    /** D81 B17: today's follow-up answer of the open spot: its `days` entry for [today], else today's report; null before an answer. */
    fun todayAnswer(h: Healing, today: String): BodyAnswer? {
        val s = h.open ?: return null
        val fromDays = s.days.lastOrNull()?.takeIf { it.date == today }?.answer
        val fromReports = h.reports.lastOrNull { it.date == today }?.answer
        return (fromDays ?: fromReports)?.takeIf { it != BodyAnswer.UNKNOWN }
    }

    fun model(h: Healing, today: String, lang: Lang): HealingPageModel {
        val t = lang.v3
        val d = lang.dict
        val s = h.open
        val name = BodyParts.label(h.part, lang)
        val usual = (s?.usual ?: h.usual)?.let { StatusText.usualRange(it) }
        val eyebrow = if (s == null) name else listOf(
            name,
            d.home.kind[s.kind] ?: "",
            t.since(formatWeekdayLong(s.since, lang), formatDayShort(s.since, lang)),
        ).joinToString(" · ")
        val answerOrder = listOf(BodyAnswer.BETTER, BodyAnswer.SAME, BodyAnswer.WORSE, BodyAnswer.GONE)
        val lastAnswer = h.reports.lastOrNull { it.answer != null && it.answer != BodyAnswer.UNKNOWN && it.date != today }?.answer
        val reported = lastAnswer?.let { a -> t.answerWords.getOrNull(answerOrder.indexOf(a))?.lowercase()?.let { w -> t.healReported(if (a == BodyAnswer.BETTER && lang == Lang.NL) "iets beter" else w) } }
        val patterns = h.patterns?.patterns.orEmpty()
            .filter { it.typeKey != null && (it.direction == PatternDirection.WORSE || it.direction == PatternDirection.BETTER) && it.n > 0 }
            .map { p ->
                val worse = p.direction == PatternDirection.WORSE
                PatternRow(t.patternLine(formatTypeKey(p.typeKey, lang).lowercase(), worse), t.patternCount(if (worse) p.worse else p.better, p.n))
            }
        val reports = h.reports.map { r ->
            val answerIndex = r.answer?.let { answerOrder.indexOf(it) } ?: -1
            val text = when {
                answerIndex >= 0 -> t.answerWords[answerIndex]
                r.kind != null && r.severity != null -> cap("${d.home.kind[r.kind] ?: ""}, ${d.home.severity[r.severity] ?: ""}")
                else -> t.notAnswered
            }
            ReportRow(
                date = "${formatWeekdayShort(r.date, lang)} ${formatDayShort(r.date, lang)}",
                mark = r.severity?.let { StatusText.severityMark(it) },
                text = text,
                sub = r.sessionsThatDay.takeIf { it.isNotEmpty() }?.joinToString(", ") { (it.name ?: formatTypeKey(it.typeKey, lang)).lowercase() } ?: t.rest,
                pending = false,
            )
        } + if (s != null && !s.answeredToday && h.reports.none { it.date == today }) {
            listOf(ReportRow("${formatWeekdayShort(today, lang)} ${formatDayShort(today, lang)}", null, t.notAnswered, t.today, true))
        } else emptyList()
        val past = h.past.map { p ->
            val a = CalendarDate.parse(p.since)
            val b = CalendarDate.parse(p.until)
            val range = if (a != null && b != null && a.month == b.month) "${a.day} – ${formatDayMonth(p.until, lang)}" else "${formatDayMonth(p.since, lang)} – ${formatDayMonth(p.until, lang)}"
            PastRow(range, t.days(p.days))
        }
        return HealingPageModel(
            eyebrow = eyebrow,
            healingWord = s?.let { t.healing[it.healingState] },
            mark = StatusText.severityMark(s?.severity),
            ledeHead = if (s != null) t.healLede(s.day) else name,
            ledeTail = if (s != null) t.healLedeTail(usual) else " ${t.nothingOpen}",
            reported = reported,
            curveTakeaway = t.curveTakeaway(s?.earlierEpisodes ?: h.past.size, usual),
            question = if (s != null) t.healQuestion(BodyParts.phrase(h.part, lang)) else null,
            todayAnswer = todayAnswer(h, today),
            patterns = patterns,
            reports = reports,
            past = past,
            pastCount = if (h.past.isEmpty()) null else t.earlierCount(h.past.size),
        )
    }
}

data class ReceiptModel(val score: String, val thresholdIndex: Int, val cap: String, val baseWord: String?, val finalWord: String?)

object CijfersText {
    /** "66 geeft Gewone dag. Twee signalen buiten je normaal maken het Rustige dag." (§7 ReadinessReceipt). */
    fun receipt(status: Status, lang: Lang): ReceiptModel? {
        val t = lang.v3
        val score = status.verdict.readiness?.score ?: return null
        val base = status.verdict.baseLevel?.takeIf { it != CallLevel.UNKNOWN }
        val final = StatusText.level(status)
        val baseWord = base?.let { t.level[it] }
        val finalWord = final?.let { t.level[it] }
        // W17: only the LIMITS reasons that bind the final level count as "signalen buiten je normaal"; a weekly verdict
        // is not a reading, so it has its own sentence when it is the only one that binds.
        val call = status.verdict.call
        val limits = call.reasons.filter { it.effect == ReasonEffect.LIMITS && it.cap == call.level }
        val signals = limits.count { it.code != CallReasonCode.READINESS && it.code != CallReasonCode.WEEK_CAREFUL }
        val weekBinds = limits.any { it.code == CallReasonCode.WEEK_CAREFUL }
        val s = formatNumber(score, lang)
        val lowered = finalWord?.takeIf { final != base }
        val cap = when {
            baseWord == null -> ""
            signals == 0 && weekBinds && lowered != null -> t.capWeek(s, baseWord, lowered)
            else -> t.capSentence(s, baseWord, signals.coerceAtLeast(1), lowered)
        }
        return ReceiptModel(s, if (score < 50) 0 else if (score < 75) 1 else 2, cap, baseWord, finalWord)
    }
}
