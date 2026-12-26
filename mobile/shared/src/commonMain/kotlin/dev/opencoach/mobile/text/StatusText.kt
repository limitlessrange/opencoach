package dev.opencoach.mobile.text

import dev.opencoach.mobile.api.AvailabilityStatus
import dev.opencoach.mobile.api.AvoidBecause
import dev.opencoach.mobile.api.BodyAnswer
import dev.opencoach.mobile.api.BodyKind
import dev.opencoach.mobile.api.BodySeverity
import dev.opencoach.mobile.api.CallBasis
import dev.opencoach.mobile.api.CallLevel
import dev.opencoach.mobile.api.CallReason
import dev.opencoach.mobile.api.CallReasonCode
import dev.opencoach.mobile.api.DataStatus
import dev.opencoach.mobile.api.Disagreement
import dev.opencoach.mobile.api.EffectMetric
import dev.opencoach.mobile.api.HealingState
import dev.opencoach.mobile.api.Intensity
import dev.opencoach.mobile.api.LeadDomain
import dev.opencoach.mobile.api.NightStatus
import dev.opencoach.mobile.api.PerformingState
import dev.opencoach.mobile.api.Phase
import dev.opencoach.mobile.api.RangeStatus
import dev.opencoach.mobile.api.RecoveryMetric
import dev.opencoach.mobile.api.RecoveryMetricValue
import dev.opencoach.mobile.api.RecoveryState
import dev.opencoach.mobile.api.SleepStressState
import dev.opencoach.mobile.api.Spot
import dev.opencoach.mobile.api.Status
import dev.opencoach.mobile.api.TrendDirection
import dev.opencoach.mobile.api.Usual
import dev.opencoach.mobile.format.CalendarDate
import dev.opencoach.mobile.format.dateTimeParts
import dev.opencoach.mobile.format.formatDayHeading
import dev.opencoach.mobile.format.formatNumber
import dev.opencoach.mobile.format.formatTypeKey
import dev.opencoach.mobile.format.formatWeekdayLong
import dev.opencoach.mobile.format.formatWeekdayShort
import dev.opencoach.mobile.i18n.Lang
import dev.opencoach.mobile.i18n.hm
import dev.opencoach.mobile.i18n.noGarmin
import dev.opencoach.mobile.i18n.onboarding
import dev.opencoach.mobile.i18n.syncFailed
import dev.opencoach.mobile.i18n.v3
import dev.opencoach.mobile.i18n.v4

// Design v3 Vandaag as text models (system.md §3.1, §7, §9, §10): the UI only lays these out. Every word comes from the
// codes and numbers of GET /api/status (ADR 0014); the backend owns the rules (lead, words, disagreement), the client
// only picks templates. Pure functions, unit-tested in TodayV3TextTest.

/** A mark drawn before a piece of text: a metric shape (colour = identity), a severity mark (ink), or a check. */
enum class Mark { SLEEP, HRV, RHR, BB, LOAD, MILD, MODERATE, BAD, CHECK }

/** A run of text, optionally bold, optionally led by a mark. */
data class Piece(val text: String, val bold: Boolean = false, val mark: Mark? = null)

typealias Rich = List<Piece>

fun Rich.plain(): String = joinToString("") { it.text }

enum class Domain { PERFORMING, RECOVERY, SLEEP }

data class StairModel(val step: Int, val word: String, val a11y: String)

data class FitRow(val label: String, val text: Rich)

data class LearningRow(val mark: Mark, val name: String, val progress: Float, val text: String)

/** [words] false = the button alone: before the first fetch no sentence about when the watch sends the night (ADR 0048 R36). */
data class PendingModel(val lead: String, val time: String?, val fetch: String, val fetching: String, val hint: String, val words: Boolean = true)

/**
 * One reason line (ADR 0014 S31): the pieces (without the trailing " ›"), the `TodaySub` key the whole line opens (null = plain text) and its
 * spoken label (the plain line, then "Opent {page}."; null with [target]).
 */
data class ReasonLine(val rich: Rich, val target: String?, val spoken: String?)

data class VerdictModel(
    val topBold: String,
    val topRest: String,
    val stair: StairModel,
    val readinessLabel: String,
    val readinessValue: String,
    val readinessKnown: Boolean,
    /** A2: false under a CHECKIN call (no Gereedheid row: there is no Garmin readiness to follow). */
    val readinessShown: Boolean = true,
    val sentence1: String?,
    val sentence2: String,
    val because: Rich?,
    /** ADR 0014 S9a: the `TodaySub` key the because line opens, or null (plain text). */
    val becauseTarget: String?,
    /** The link's spoken label ("Vooral door HRV onder je normaal. Opent Herstel."); null with [becauseTarget]. */
    val becauseSpoken: String?,
    val pending: PendingModel?,
    val known: Rich?,
    val note: Rich?,
    val fits: List<FitRow>,
    val learningRows: List<LearningRow>,
    val spoken: String,
    /** ADR 0033 section 5.2 (`nog.honest`): the foot line under the because line of a CHECKIN-basis verdict; null otherwise. */
    val honest: String? = null,
    /**
     * ADR 0014 S31: the one reason line under sentence 2 of the hero, or null (no line: [TodayLine.heroReason]). [because] stays the why
     * card's own line; [TodayLine.cardReason] says which of the two is drawn where (one place per page).
     */
    val heroReason: ReasonLine? = null,
)

sealed interface TrendModel {
    /** Weekly load, zero-based; the last bar is this week (ink cap). Band = the normal week. */
    data class LoadBars(val values: List<Double>, val low: Double?, val high: Double?) : TrendModel
    /** 7 nights of HRV; the last = today (big dot, or a dashed hollow mark when pending). */
    data class HrvLine(val values: List<Double?>, val low: Double?, val high: Double?, val pending: Boolean) : TrendModel
    /**
     * 7 nights of sleep minutes and the need rule; pending = tonight's bar dashed hollow. [needs] = each night's own
     * need (v4 §6.7: the mini diverges from it); empty = use [need] for every night.
     */
    data class SleepBars(val values: List<Double?>, val need: Double?, val pending: Boolean, val needs: List<Double?> = emptyList()) : TrendModel
    /** Body Battery today: (fraction of the day 0..1, level 0..100), session blocks as day fractions. */
    data class BodyBatteryDay(val points: List<Pair<Float, Double>>, val blocks: List<Pair<Float, Float>>) : TrendModel
    data object None : TrendModel
}

data class AnswerModel(
    val domain: Domain,
    val label: String,
    val word: String,
    /** Pending / no night: the word in ink3. */
    val muted: Boolean,
    val line: Rich,
    /** Wide only (≥ 900): one extra line. */
    val wideExtra: Rich?,
    val trend: TrendModel,
    val trendLabel: String,
    val spoken: String,
)

data class HealCell(val severity: BodySeverity?, val today: Boolean, val pending: Boolean, val label: String, val usual: Boolean)

data class HealLine(
    val part: String,
    val mark: Mark,
    val name: String,
    val kind: String,
    val day: String,
    val word: String?,
    /** Wide only: "Gisteren iets beter. Bij jou meestal weg na 5–6 dagen." */
    val sentence: String?,
    val cells: List<HealCell>,
    val spoken: String,
)

data class HealingLineModel(val lines: List<HealLine>, val more: String?, val morePart: String?)

data class StripSpot(val part: String, val mark: Mark, val label: String)

data class StripModel(
    val count: Int,
    val title: String,
    val questions: Rich,
    val done: Boolean,
    val saved: Rich?,
    val openByDefault: Boolean,
    val note: String,
    val spots: List<StripSpot>,
    val extraSpots: List<StripSpot>,
    val more: String?,
    val moment: Rich?,
)

data class TodayModel(
    val verdict: VerdictModel,
    val answers: List<AnswerModel>,
    val healing: HealingLineModel,
    val strip: StripModel,
    val door: String,
    val doorPreview: String,
    /** ADR 0020 D27: the effective weekly verdict as one line under the Presteren answer; null = no row. */
    val week: WeekRowToday? = null,
    /** ADR 0033 D92: mode NONE: no answers, no "Alle cijfers" door, "Zonder Garmin" in the top line. */
    val noGarmin: Boolean = false,
)

/** Terms whose meaning is shown inline the first 14 days (§9.3); [show] is the device counter's answer. */
enum class Jargon { HRV, BODY_BATTERY, LOAD }

object StatusText {
    private fun lower(s: String) = if (s.isEmpty()) s else s[0].lowercaseChar() + s.substring(1)
    private fun cap(s: String) = if (s.isEmpty()) s else s[0].uppercaseChar() + s.substring(1)

    fun severityMark(s: BodySeverity?): Mark = when (s) {
        BodySeverity.MILD -> Mark.MILD
        BodySeverity.BAD -> Mark.BAD
        else -> Mark.MODERATE
    }

    fun level(status: Status): CallLevel? = status.verdict.call.level?.takeIf { it != CallLevel.UNKNOWN && status.verdict.call.status == DataStatus.OK }

    /**
     * ADR 0033 section 5.2 and ruling E26: the call was built from today's check-in and spots alone. Then no night is awaited, nothing is
     * "voorlopig", no disagreement sentence is spoken (the server sends none; an older or odd answer is ignored here too), and the
     * headline is the section's table.
     */
    fun isCheckin(status: Status): Boolean = status.verdict.call.basis == CallBasis.CHECKIN

    /** ADR 0033 E43: the one door of the answered check-in card on a CHECKIN call ("Check-in aanpassen"); null on a GARMIN call. */
    fun checkinEditDoor(status: Status, lang: Lang): String? = if (isCheckin(status)) lang.noGarmin["nog.checkin.edit"] else null

    /** The head line of the open panel right after the last answer: on a CHECKIN call without "je advies blijft …" (E43: the verdict says it). */
    fun takenNow(status: Status, levelWord: String?, lang: Lang, changed: Boolean = false): String = lang.v4.takenNow(if (isCheckin(status)) null else levelWord, changed)

    /** The disagreement that may be spoken: none under a CHECKIN call (E26). */
    private fun disagreement(status: Status): Disagreement? = if (isCheckin(status)) null else status.verdict.disagreement

    /**
     * The headline of a CHECKIN call (ADR 0033 section 5.2's table), or null when the existing level sentences stand. No level (nothing
     * to go on): `nog.ask`. NORMAL without a reason and with an energy: `nog.ok` (3) or `nog.good` (4-5) and `nog.good.s2`.
     */
    fun checkinHeadline(status: Status, lang: Lang, heavier: Boolean = false): Pair<String, String>? {
        if (!isCheckin(status)) return null
        val ng = lang.noGarmin
        val level = level(status) ?: return ng["nog.ask.s1"] to ng["nog.ask.s2"]
        if (level != CallLevel.NORMAL || status.verdict.call.reasons.isNotEmpty()) return null
        val energy = status.verdict.checkin.energy ?: return null
        // ADR 0014 S30: "Doe wat je van plan was." gives way to the no-plan sentence beside a session heavier than the call.
        val s2 = if (heavier) lang.v3.actNormalNoPlan else ng["nog.good.s2"]
        return when {
            energy >= 4 -> ng["nog.good.s1"] to s2
            energy == 3 -> ng["nog.ok.s1"] to s2
            else -> null
        }
    }

    /** REST 1, EASY 2, NORMAL 3, GO 4; 0 = no level (ADR 0014 S29). */
    internal fun stepOf(level: CallLevel?): Int = when (level) {
        CallLevel.REST -> 1
        CallLevel.EASY -> 2
        CallLevel.NORMAL -> 3
        CallLevel.GO -> 4
        else -> 0
    }

    /** The stair + word (§6): pending night = outline "Advies volgt"; learning without a call = "We leren je kennen". */
    fun stair(status: Status, lang: Lang): StairModel {
        val t = lang.v3
        val level = level(status)
        val checkin = isCheckin(status)
        val pending = !checkin && status.night.status == NightStatus.PENDING
        val step = if (pending) 0 else stepOf(level)
        val word = when {
            pending -> t.adviceFollows
            level != null -> t.level[level] ?: t.adviceFollows
            status.learning.active && !checkin -> t.learning
            else -> t.adviceFollows
        }
        return StairModel(step, word, t.stairA11y(word, step))
    }

    /** "Zondag 22 november" + " · bijgewerkt 07:12" (or "laatste sync gisteren 23:05"). */
    fun topLine(status: Status, lang: Lang, failed: Boolean = false): Pair<String, String> {
        val t = lang.v3
        val heading = cap(formatDayHeading(status.date, lang))
        val parts = dateTimeParts(status.lastSyncedAt)
        val rest = when {
            parts == null -> t.neverSynced
            parts.first == status.date -> t.updated(parts.second)
            CalendarDate.parse(parts.first)?.plusDays(1)?.toString() == status.date -> t.lastSync(t.yesterday, parts.second)
            else -> t.lastSync(formatWeekdayShort(parts.first, lang), parts.second)
        }
        // D16 (amended 2026-12-16): after a failed fetch the readout says both, the failure first: "Ophalen lukte niet · Bijgewerkt 07:12";
        // never fetched: only "Ophalen lukte niet". It starts a sentence, so "laatste sync gisteren 21:40" gets its capital (the web's words).
        val readout = when {
            !failed -> rest
            parts == null -> t.syncFailed
            else -> "${t.syncFailed} · ${rest.replaceFirstChar { it.uppercaseChar() }}"
        }
        return heading to " · $readout"
    }

    /**
     * The readout as it is DRAWN: a line never starts with the dot (design-anti-patterns: a separator stays with the part before it). The
     * space before "·" is a no-break one, so the line breaks after the dot. The spoken label keeps the plain text.
     */
    fun dotWithPrevious(label: String): String = label.replace(" · ", "${Char(0xA0)}· ")

    /** The parts of a line with dots, for a size at which each stands on its own line; every space in them is an ordinary one ("90 min" too), so a part that does not fit breaks between its words and never inside one. */
    fun parts(line: String): List<String> = line.replace(Char(0xA0), ' ').split(" · ")

    /** A time and the word before it ("Bijgewerkt 21:38"), the pairs of [label] that are drawn on one line where they fit (#317). */
    fun timePairs(label: String): List<String> = Regex("""[^\s${Char(0xA0)}]+ \d{1,2}:\d{2}""").findAll(label).map { keepTimes(it.value) }.toList()

    /** [label] with a no-break space before every time. */
    fun keepTimes(label: String): String = label.replace(Regex(""" (?=\d{1,2}:\d{2})"""), "${Char(0xA0)}")

    /** The age of the data, with a failed fetch in front of it when [failed] and [FetchFailure.shows] (the readout's one text, D16). */
    fun readout(status: Status, lang: Lang, failure: dev.opencoach.mobile.state.FetchFailure?): String =
        topLine(status, lang, failed = failure?.shows(status.lastSyncedAt) == true).second.removePrefix(" · ")

    private fun spot(status: Status, part: String?) = status.recovery.spots.firstOrNull { it.part == part }

    private fun hardYesterdayWeekday(status: Status, lang: Lang): String? {
        val hard = status.verdict.because.firstOrNull { it.code == CallReasonCode.HARD_YESTERDAY }
            ?: status.verdict.call.reasons.firstOrNull { it.code == CallReasonCode.HARD_YESTERDAY }
        val date = status.verdict.lead.session?.date
            ?: hard?.let { CalendarDate.parse(status.date)?.plusDays(-1)?.toString() }
        return date?.let { formatWeekdayLong(it, lang) }
    }

    /** ADR 0014 S8c.1: a RECOVERY BEHIND lead under a call that allows training (NORMAL or GO, status OK). */
    internal fun behindUnderTraining(status: Status): Boolean {
        val lead = status.verdict.lead
        return lead.domain == LeadDomain.RECOVERY && lead.state == RecoveryState.BEHIND.name &&
            (level(status) == CallLevel.NORMAL || level(status) == CallLevel.GO)
    }

    /**
     * ADR 0014 S8c.2: under NORMAL/GO the first far-off metric in the served order, else all three off; under EASY/REST
     * (and for a BEHIND with neither, impossible by S4) the plain "Je herstel loopt achter.".
     */
    private fun behindLead(status: Status, lang: Lang): String {
        val t = lang.v3
        if (!behindUnderTraining(status)) return t.recoveryBehind
        val metrics = status.recovery.metrics
        metrics.firstOrNull { it.farOff }?.let { m -> t.recoveryBehindFar[m.metric]?.let { return it } }
        val allOff = RecoveryMetric.entries.filter { it != RecoveryMetric.UNKNOWN }.all { r -> metrics.any { it.metric == r && it.off } }
        return if (allOff) t.recoveryBehindAll else t.recoveryBehind
    }

    /**
     * ADR 0048 R36 (#276): nothing was ever fetched and no night is in. Then no sentence may say that the sleep is still on the
     * watch, comes from it or was not sent: it comes with the first fetch.
     */
    fun nothingFetched(status: Status): Boolean = status.lastSyncedAt == null && status.night.status != NightStatus.IN

    /**
     * R36: the hero says that the first advice is coming. Not when the server has a call already (a complaint, a low energy or one sign is
     * enough for it once the night is no longer awaited): then the advice stands there (ADR 0033 E61). Never under a check-in call.
     */
    private fun awaitsFirstFetch(status: Status): Boolean =
        !isCheckin(status) && nothingFetched(status) && (status.night.status == NightStatus.PENDING || level(status) == null)

    /** The two empty states of a night (not in yet, or not in at all) while nothing was ever fetched: "Nog niet binnen" (R36). */
    private fun firstNight(status: Status, a: AvailabilityStatus): Boolean =
        nothingFetched(status) && (a == AvailabilityStatus.NOT_IN_YET || a == AvailabilityStatus.NO_DATA)

    /** Sentence 1 (§9.2): the lead domain's own word, as a template; null = "sentence 2 alone" (REST, nothing leads). */
    fun sentence1(status: Status, lang: Lang): String? {
        val t = lang.v3
        val level = level(status)
        val checkin = isCheckin(status)
        checkinHeadline(status, lang)?.let { return it.first }
        if (awaitsFirstFetch(status)) return lang.onboarding["today.first"]
        // R36: a Garmin person of whom nothing was fetched has no known training: "you kept it light" would be a guess.
        if ((checkin || !nothingFetched(status)) && status.phase == Phase.EVENING && (level == CallLevel.EASY || level == CallLevel.REST) &&
            status.performing.todaySessions.all { it.intensity == Intensity.LIGHT }
        ) return t.eveningLight
        val lead = status.verdict.lead
        val none = if (level == CallLevel.REST) null else t.withinNormal
        return when (lead.domain) {
            LeadDomain.NIGHT_PENDING -> if (checkin) none else t.nightPendingLead
            LeadDomain.LEARNING -> if (checkin) none else t.learningLead
            LeadDomain.RECOVERY -> when (lead.state) {
                RecoveryState.IN_PROGRESS.name -> {
                    val day = status.verdict.lead.session?.date?.let { formatWeekdayLong(it, lang) }
                    if (day != null) t.recoveringFrom(day) else t.recovering
                }
                RecoveryState.BEHIND.name -> behindLead(status, lang)
                RecoveryState.RECOVERED.name -> t.recovered
                // No recovery word yet (baselines warming up): never "within your normal" next to a WORSE sign.
                else -> if (status.recovery.availability.status == AvailabilityStatus.LEARNING) t.learningLead else none
            }
            LeadDomain.SLEEP_STRESS -> SleepStressState.entries.firstOrNull { it.name == lead.state }?.let { t.sleepLead[it] } ?: none
            LeadDomain.PERFORMING -> when (lead.state) {
                PerformingState.BUILDING.name -> t.buildingLead
                PerformingState.MUCH_MORE.name -> t.muchMoreLead
                else -> none
            }
            LeadDomain.BODY -> {
                val s = spot(status, lead.part)
                val healing = HealingState.entries.firstOrNull { it.name == lead.state }?.let { t.healing[it] }
                if (s == null || lead.part == null || healing == null) none
                else t.bodyLead(bodyIs(BodyParts.phrase(lead.part, lang), s.kind, lang), s.day, lower(healing))
            }
            LeadDomain.FEEL -> status.verdict.checkin.energy?.takeIf { it <= 2 }?.let(t.feelLead) ?: none
            else -> none
        }
    }

    /** ADR 0033 E38: the BODY lead's verb form, one row per kind of §13.1 on every basis ("Je rechterkuit doet pijn"); a kind this app does not know reads as stiff. */
    fun bodyIs(part: String, kind: BodyKind?, lang: Lang): String {
        val key = when (kind) {
            BodyKind.PAIN -> "nog.lead.body.PAIN"
            BodyKind.SORE -> "nog.lead.body.SORE"
            else -> "nog.lead.body.STIFF"
        }
        return lang.noGarmin.fill(key, "part" to part)
    }

    /** Sentence 2, the verb (§9.2, §3.2). */
    fun sentence2(status: Status, lang: Lang, planned: Boolean = true, heavier: Boolean = false): String {
        val t = lang.v3
        val level = level(status)
        checkinHeadline(status, lang, heavier)?.let { return it.second }
        if (awaitsFirstFetch(status)) return lang.onboarding["today.waitDeck"]
        if ((!isCheckin(status) && status.night.status == NightStatus.PENDING) || level == null) {
            return hardYesterdayWeekday(status, lang)?.let(t.startEasy) ?: t.doWhatFeelsGood
        }
        val easy = level == CallLevel.EASY || level == CallLevel.REST
        val sessions = status.performing.todaySessions
        return when {
            status.phase == Phase.EVENING && status.sleepStress.bedtimeAround != null -> t.bedtime(status.sleepStress.bedtimeAround)
            status.phase == Phase.AFTER_SESSION && easy && sessions.isNotEmpty() ->
                if (sessions.all { it.intensity == Intensity.LIGHT }) t.afterSessionLight else t.afterSessionDone
            // ADR 0025 A19 + ADR 0014 S30: "as planned" only when today has a planned session and none is heavier than the call
            // (the caller's [planned], [TodayLine.planFitsAdvice]).
            // ADR 0014 S8c.3: under a BEHIND lead the advice carries the caution (replaces GO, NORMAL and normalNoPlan only).
            behindUnderTraining(status) -> if (planned) t.actBehindPlanned else t.actBehindNoPlan
            level == CallLevel.NORMAL && !planned -> t.actNormalNoPlan
            else -> t.act[level] ?: t.doWhatFeelsGood
        }
    }

    /** One "because" item (§9.2 movers); [compact] is the "Al bekend" form ("rechterkuit dag 4"). */
    fun mover(r: CallReason, status: Status, lang: Lang, compact: Boolean = false): Rich? {
        val t = lang.v3
        return when (r.code) {
            CallReasonCode.SIGN_WORSE -> when (r.metric) {
                EffectMetric.HRV -> listOf(Piece(t.moverHrv, bold = true, mark = Mark.HRV))
                EffectMetric.RESTING_HR -> listOf(Piece(t.moverRhr, bold = true, mark = Mark.RHR))
                EffectMetric.BODY_BATTERY_AT_WAKE -> listOf(Piece(t.moverBb, bold = true, mark = Mark.BB))
                EffectMetric.SLEEP_SCORE -> listOf(Piece(t.moverSleepScore, bold = true, mark = Mark.SLEEP))
                EffectMetric.SLEEP_DURATION -> listOf(Piece(t.moverShortNight, bold = true, mark = Mark.SLEEP))
                else -> null
            }
            CallReasonCode.HARD_YESTERDAY -> {
                val sport = lower(formatTypeKey(r.typeKey, lang))
                val day = CalendarDate.parse(status.date)?.plusDays(-1)?.toString()?.let { formatWeekdayLong(it, lang) }
                listOf(Piece(t.moverHard(sport), bold = true, mark = Mark.LOAD)) + listOfNotNull(day?.let { Piece(" $it") })
            }
            CallReasonCode.COMPLAINT -> {
                val part = r.part ?: return null
                val s = spot(status, part)
                val mark = severityMark(r.severity ?: s?.severity)
                if (compact && s != null) listOf(Piece(BodyParts.phrase(part, lang), mark = mark), Piece(" ${t.dayN(s.day)}"))
                else listOf(Piece(BodyParts.phrase(part, lang), bold = true, mark = mark)) +
                    listOfNotNull((r.kind ?: s?.kind)?.let { lang.dict.home.kind[it] }?.let { Piece(" $it") })
            }
            CallReasonCode.LOAD_HIGH -> listOf(Piece(t.moverLoad, bold = true, mark = Mark.LOAD))
            CallReasonCode.ENERGY_LOW -> listOf(Piece(t.moverEnergy, bold = true))
            // ADR 0020 D30: ▮ + "je laatste weken" ("je laatste dagen" early), no signal list. WEEK_FITTER is never a mover.
            CallReasonCode.WEEK_CAREFUL -> listOf(Piece(WeekText.mover(r, lang), bold = true, mark = Mark.LOAD))
            else -> null
        }
    }

    /** The movers line alone: "Vooral door ● lagere HRV en ▮ zwaar basketbal zaterdag." The sentences of a state are [stateSentence]. */
    fun because(status: Status, lang: Lang): Rich? {
        val t = lang.v3
        val movers = status.verdict.because.mapNotNull { mover(it, status, lang) }.take(2)
        if (movers.isEmpty()) return null
        val out = mutableListOf(Piece(t.becausePrefix))
        movers.forEachIndexed { i, m ->
            if (i > 0) out += Piece(t.and)
            out += m
        }
        out += Piece(".")
        return out
    }

    /** The first reason that is drawn as a mover (the line's first mover). */
    private fun firstMover(status: Status): CallReason? =
        status.verdict.because.firstOrNull { mover(it, status, Lang.NL) != null }

    /**
     * ADR 0014 S9a: the `TodaySub` key the because line opens (the first mover's page), or null = plain text
     * (ENERGY_LOW, no mover). The state sentences (S31.6) are decided by [verdict], which only offers the target on the
     * movers line.
     */
    fun becauseTarget(status: Status): String? {
        val r = firstMover(status) ?: return null
        return moverTarget(r)
    }

    /** ADR 0014 S9a: the page one reason opens (the `TodaySub` key), or null (ENERGY_LOW, an unknown code). */
    internal fun moverTarget(r: CallReason): String? {
        return when (r.code) {
            CallReasonCode.SIGN_WORSE -> when (r.metric) {
                EffectMetric.HRV -> "herstel:hrv"
                EffectMetric.RESTING_HR -> "herstel:rhr"
                EffectMetric.BODY_BATTERY_AT_WAKE -> "herstel:bb"
                EffectMetric.SLEEP_SCORE, EffectMetric.SLEEP_DURATION -> "slaap"
                else -> null
            }
            CallReasonCode.HARD_YESTERDAY, CallReasonCode.LOAD_HIGH, CallReasonCode.WEEK_CAREFUL -> "presteren"
            CallReasonCode.COMPLAINT -> r.part?.let { "heal:$it" }
            else -> null
        }
    }

    /** The link's spoken label: the plain line + "Opent {page title}." (the target page's own title). */
    fun becauseSpoken(status: Status, lang: Lang): String? {
        val target = becauseTarget(status) ?: return null
        val line = because(status, lang)?.plain() ?: return null
        return "$line ${lang.v3.becauseOpens(pageOf(target, lang))}"
    }

    /** The title of the page a `TodaySub` key opens, as it is spoken ("Herstel"). */
    internal fun pageOf(target: String, lang: Lang): String {
        val t = lang.v3
        return when {
            target.startsWith("herstel") -> t.domainRecovery
            target == "slaap" -> t.domainSleepSpoken
            target == "presteren" -> t.domainPerforming
            else -> BodyParts.label(target.removePrefix("heal:"), lang)
        }
    }

    /**
     * ADR 0014 S31.6: the sentence a state puts in the because slot instead of the movers, in this order (the web's `becauseLine`): no night
     * today, learning, the feeling lowered the advice, the evening's Body Battery, the session of today. Null = the movers. Plain text, never
     * a link (S9a). Only for a GARMIN call whose night is not awaited: the app's hero says the awaited night itself.
     */
    private fun stateSentence(status: Status, lang: Lang): Rich? {
        val t = lang.v3
        if (status.night.status == NightStatus.MISSING && !nothingFetched(status)) return listOf(Piece(t.noNightLine))
        if (status.verdict.lead.domain == LeadDomain.LEARNING) return listOf(Piece(t.learningIntro))
        if (disagreement(status) == Disagreement.FEEL_LOWER) return listOf(Piece(t.feelLowerBecause))
        val bb = status.sleepStress.bodyBattery?.latest
        if (status.phase == Phase.EVENING && bb != null) {
            return listOfNotNull(
                Piece(t.bbNowBold(formatNumber(bb, lang)), bold = true, mark = Mark.BB),
                Piece(t.bbJargon),
                if (bb < 40) Piece(t.bbReadyForSleep) else null,
                Piece("."),
            )
        }
        val sessions = status.performing.todaySessions
        // ADR 0048 R33: a careful week outranks the session, so that day names its movers.
        val careful = status.verdict.because.any { it.code == CallReasonCode.WEEK_CAREFUL }
        if (status.phase != Phase.AFTER_SESSION || sessions.isEmpty() || careful) return null
        return listOf(Piece(t.becauseToday)) + sessions.flatMapIndexed { i, s ->
            val what = listOfNotNull(typeName(s.typeKey.orEmpty(), lang), durationText(s.durationMinutes, lang)).joinToString(" ")
            val intensity = t.intensity[s.intensity]
            listOfNotNull(if (i > 0) Piece(", ") else null, Piece(what, bold = true, mark = Mark.LOAD), intensity?.let { Piece(", $it") })
        } + Piece(".")
    }

    /** The rest note belongs to a day that is still ahead with a night in: not in the evening and not without a night (S31.6, both clients). */
    fun note(status: Status, lang: Lang): Rich? {
        val t = lang.v3
        return when {
            disagreement(status) == Disagreement.FEEL_HIGHER -> {
                val word = status.verdict.checkin.energy?.let { lang.dict.v2.energyWords.getOrNull(it - 1) }?.lowercase() ?: ""
                listOf(Piece(t.feelHigherBold(word), bold = true), Piece(t.feelHigherRest))
            }
            level(status) == CallLevel.REST && (isCheckin(status) || (status.night.status == NightStatus.IN && status.phase != Phase.EVENING)) ->
                listOf(Piece(t.restNote))
            else -> null
        }
    }

    private fun typeName(typeKey: String, lang: Lang) = lower(formatTypeKey(typeKey, lang))

    private fun joinAnd(items: List<String>, lang: Lang): String = when (items.size) {
        0 -> ""
        1 -> items[0]
        else -> items.dropLast(1).joinToString(", ") + lang.v3.and + items.last()
    }

    /**
     * Past / Liever niet (§9.2 Fits), or in the evening Slaap / Morgen (§3.2, D81 S9). ADR 0033 E36: the night gate and the evening
     * night rows belong to a GARMIN call; under CHECKIN `verdict.fits` shows as served.
     */
    fun fits(status: Status, lang: Lang): List<FitRow> {
        val t = lang.v3
        val checkin = isCheckin(status)
        if (!checkin && status.night.status == NightStatus.PENDING) return emptyList()
        if (!checkin && status.phase == Phase.EVENING) {
            return listOfNotNull(
                status.sleepStress.needTonightMinutes?.let { FitRow(t.tonight, listOf(Piece(t.tonightNeed(lang.hm(it))))) },
                FitRow(t.tomorrow, listOf(Piece(t.tomorrowAround(status.night.expectedAround)))),
            )
        }
        val level = level(status)
        val f = status.verdict.fits
        val rows = mutableListOf<FitRow>()
        if (f.ok.isNotEmpty()) {
            val names = f.ok.map { typeName(it.typeKey, lang) }.toMutableList()
            if (names.size < 2 && f.ok.none { it.typeKey == "walking" || it.typeKey == "hiking" }) names += t.aWalk
            rows += FitRow(t.fitsOk, listOf(Piece(cap(names.joinToString(", ")))))
        }
        val avoid = mutableListOf<String>()
        // ADR 0048 R20 (ADR 0033 E36): a REST call of the Garmin kind has the one restAvoid line, no PATTERN rows; under CHECKIN they stay.
        f.avoid.filter { it.because == AvoidBecause.PATTERN && !(level == CallLevel.REST && !checkin) }.forEach { a ->
            val part = a.part
            avoid += if (part != null && a.kind != null) "${typeName(a.typeKey, lang)}, ${t.whileBody(BodyParts.phrase(part, lang), a.kind)}" else typeName(a.typeKey, lang)
        }
        if (level == CallLevel.REST) avoid += t.restAvoid
        else f.avoid.filter { it.because != AvoidBecause.PATTERN }.map { typeName(it.typeKey, lang) }.takeIf { it.isNotEmpty() }
            ?.let { avoid += t.hardSuchAs(joinAnd(it, lang)) }
        if (avoid.isNotEmpty()) rows += FitRow(t.fitsAvoid, listOf(Piece(cap(avoid.joinToString("; ")))))
        return rows
    }

    /** LearningRows (§7, must-fix 8): Slaap werkt al · Herstel 5 van 14 dagen · Presteren 5 van 28 dagen. */
    fun learningRows(status: Status, lang: Lang): List<LearningRow> {
        val t = lang.v3
        val domains = listOf(
            Triple(Mark.SLEEP, t.domainSleep.substringBefore(" &").substringBefore(" and"), status.sleepStress.availability),
            Triple(Mark.HRV, t.domainRecovery, status.recovery.availability),
            Triple(Mark.LOAD, t.domainPerforming, status.performing.availability),
        )
        if (!status.learning.active && domains.none { it.third.status == AvailabilityStatus.LEARNING }) return emptyList()
        return domains.map { (mark, name, a) ->
            val have = a.have
            val need = a.need
            if (a.status == AvailabilityStatus.LEARNING && have != null && need != null && need > 0) {
                LearningRow(mark, name, (have.toFloat() / need).coerceIn(0f, 1f), t.haveOf(have, need, a.unit ?: dev.opencoach.mobile.api.AvailabilityUnit.NIGHTS))
            } else if (firstNight(status, a.status)) {
                LearningRow(mark, name, 0f, lang.onboarding["night.first.word"]) // R36: nothing was ever fetched
            } else if (a.status == AvailabilityStatus.NOT_IN_YET) {
                // V3 (web round 2): a night that is not in yet is an empty bar and "Komt met je slaap", never "werkt al".
                LearningRow(mark, name, 0f, t.notInYet)
            } else {
                LearningRow(mark, name, 1f, t.worksAlready)
            }
        }
    }

    fun verdict(status: Status, lang: Lang, answers: List<AnswerModel>, planned: Boolean = true, noGarmin: Boolean = false, heavier: Boolean = false): VerdictModel {
        val t = lang.v3
        val checkin = isCheckin(status)
        val (topBold, topRestGarmin) = topLine(status, lang)
        val topRest = if (noGarmin) " · " + lang.noGarmin["nog.top"] else topRestGarmin
        val stair = stair(status, lang)
        val pendingNight = !checkin && status.night.status == NightStatus.PENDING
        val score = status.verdict.readiness?.score?.takeIf { !pendingNight && !checkin }
        val s1 = sentence1(status, lang)
        val s2 = sentence2(status, lang, planned, heavier)
        val learningRows = if (checkin) emptyList() else learningRows(status, lang)
        // The headline has said it (R36), or the hero says when the awaited night comes in.
        val silent = pendingNight || awaitsFirstFetch(status)
        val sentence = if (silent || checkin) null else stateSentence(status, lang)
        val because = if (silent) null else sentence ?: because(status, lang)
        // A5: the honest line belongs to a call; under the asking headline (no level yet, `nog.ask`) it is not drawn.
        val honest = if (checkin && level(status) != null) lang.noGarmin["nog.honest"] else null
        // S9a: only the movers line is a link; the sentence of a state never is.
        val moversLine = !silent && sentence == null
        val known = if (pendingNight) {
            val movers = status.verdict.because.mapNotNull { mover(it, status, lang, compact = true) }
            if (movers.isEmpty()) null else movers.flatMapIndexed { i, m -> if (i == 0) m else listOf(Piece(" · ")) + m }
        } else null
        val pending = if (pendingNight) PendingModel(t.nightUsuallyAround, status.night.expectedAround, t.fetchNow, t.fetching, t.garminConnectHint, words = !nothingFetched(status)) else null
        val words = answers.associate { it.domain to it.word }
        val spoken = if (noGarmin || checkin) {
            listOfNotNull(stair.a11y, s1, s2, honest).joinToString(" ")
        } else {
            t.spoken(stair.a11y, s1, s2, words[Domain.PERFORMING] ?: "", words[Domain.RECOVERY] ?: "", words[Domain.SLEEP] ?: "")
        }
        return VerdictModel(
            topBold = topBold,
            topRest = topRest,
            stair = stair,
            readinessLabel = t.readiness,
            readinessValue = score?.let { formatNumber(it, lang) } ?: t.readinessFollows,
            readinessKnown = score != null,
            readinessShown = !checkin,
            sentence1 = s1,
            sentence2 = s2,
            because = because,
            becauseTarget = if (moversLine) becauseTarget(status) else null,
            becauseSpoken = if (moversLine) becauseSpoken(status, lang) else null,
            pending = pending,
            known = known,
            note = note(status, lang),
            fits = fits(status, lang),
            learningRows = if (level(status) == null || status.learning.active) learningRows else emptyList(),
            spoken = spoken,
            honest = honest,
            // S31: no Garmin = no Garmin reasons; the first-sync headline is the screen's own (it clears this too).
            heroReason = if (noGarmin) null else TodayLine.heroReason(status, lang),
        )
    }

    // ---- The three answers (§7 AnswerRow, §9.3) ----

    private fun durationText(minutes: Int?, lang: Lang): String? {
        minutes ?: return null
        val h = minutes / 60
        val m = (minutes % 60).toString().padStart(2, '0')
        return "$h:$m"
    }

    /** [vo2Tail] false on Vandaag (ADR 0020 D27: the week row says it); the Presteren page keeps it. */
    fun performing(status: Status, lang: Lang, vo2Tail: Boolean = true, jargon: (Jargon) -> Boolean): AnswerModel {
        val t = lang.v3
        val p = status.performing
        val state = p.state?.takeIf { it != PerformingState.UNKNOWN }
        val learning = state == null && p.availability.status == AvailabilityStatus.LEARNING
        val word = state?.let { t.performing[it] } ?: t.workouts(p.sessions7d)
        val last7 = p.days.takeLast(7)
        val line: Rich = when {
            state == PerformingState.NO_TRAINING -> listOf(Piece(t.noWorkoutsLine))
            learning -> {
                val types = last7.flatMap { it.typeKeys }.distinct().map { typeName(it, lang) }.takeIf { it.isNotEmpty() }?.let { cap(joinAnd(it, lang)) }
                val days = ((p.availability.need ?: 28) - (p.availability.have ?: 0)).coerceAtLeast(0)
                val text = t.learningPerforming(types, days)
                val loadWord = lang.dict.day.factorShort[dev.opencoach.mobile.api.FactorKey.LOAD] ?: "Belasting"
                val idx = text.indexOf(loadWord)
                if (idx < 0) listOf(Piece(text)) else listOf(Piece(text.substring(0, idx)), Piece(loadWord, bold = true), Piece(text.substring(idx + loadWord.length)))
            }
            status.phase != Phase.MORNING && p.todaySessions.isNotEmpty() -> {
                val s = p.todaySessions.last()
                val what = listOfNotNull(s.typeKey?.let { typeName(it, lang) }, durationText(s.durationMinutes, lang)).joinToString(" ")
                val intensity = t.intensity[s.intensity]
                listOfNotNull(
                    Piece(t.todaySession),
                    Piece(what, bold = true, mark = Mark.LOAD),
                    Piece(if (intensity != null) ", $intensity." else "."),
                    state?.let { st -> t.weekCompare[st]?.let { Piece(" " + t.weekShort(t.workouts(p.sessions7d), it)) } },
                )
            }
            else -> {
                val vo2 = p.fitness.vo2max?.takeIf { it.value != null && vo2Tail }
                val fitness = when (vo2?.direction) {
                    TrendDirection.UP -> t.fitnessUp
                    TrendDirection.DOWN -> t.fitnessDown
                    null, TrendDirection.UNKNOWN -> if (vo2 != null) t.fitnessSteady else null
                    TrendDirection.STABLE -> t.fitnessSteady
                }
                listOfNotNull(
                    Piece(t.workouts(p.sessions7d), bold = true),
                    state?.let { t.weekCompare[it] }?.let { Piece(", $it.") } ?: Piece("."),
                    fitness?.let { Piece(" $it") },
                )
            }
        }
        val restDays = last7.count { it.sessions == 0 }
        val wide = if (state != null && state != PerformingState.NO_TRAINING) listOf(Piece(t.weekSoFar(t.workouts(p.sessions7d), restDays))) else null
        val weeks = p.weeks.takeLast(6).map { it.load ?: 0.0 }
        val trend = if (state == PerformingState.NO_TRAINING) TrendModel.LoadBars(List(6) { 0.0 }, null, null)
        else TrendModel.LoadBars(if (learning) last7.map { it.load ?: 0.0 } else weeks, p.normalWeek?.low, p.normalWeek?.high)
        val label = if (p.normalWeek == null) t.noNormalYet else t.sixWeeks
        return AnswerModel(Domain.PERFORMING, t.domainPerforming, word, false, line, wide, trend, label, t.answerSpoken(t.domainPerforming, word, line.plain()))
    }

    private fun metricName(m: RecoveryMetric, lang: Lang): String = when (m) {
        RecoveryMetric.HRV -> lang.v3.hrvName
        RecoveryMetric.RESTING_HR -> lang.v3.rhrName
        else -> lang.v3.bbName
    }

    fun metricValue(m: RecoveryMetricValue, lang: Lang, withName: Boolean = true): String {
        val unit = when (m.metric) {
            RecoveryMetric.HRV -> "${Char(0xA0)}ms"
            RecoveryMetric.RESTING_HR -> "${Char(0xA0)}bpm"
            else -> ""
        }
        val v = formatNumber(m.value, lang) + unit
        return if (withName) "${metricName(m.metric, lang)} $v" else v
    }

    fun recovery(status: Status, lang: Lang, jargon: (Jargon) -> Boolean): AnswerModel {
        val t = lang.v3
        val r = status.recovery
        val state = r.state?.takeIf { it != RecoveryState.UNKNOWN }
        val a = r.availability.status
        val key = r.metrics.firstOrNull { it.metric == r.keyMetric && it.value != null } ?: r.metrics.firstOrNull { it.value != null }
        val learning = state == null && a == AvailabilityStatus.LEARNING
        val first = state == null && firstNight(status, a) // R36
        val (word, muted) = when {
            state != null -> (t.recovery[state] ?: "") to false
            first -> lang.onboarding["night.first.word"] to true
            a == AvailabilityStatus.NOT_IN_YET -> t.notInYet to true
            a == AvailabilityStatus.NO_DATA -> t.noNight to true
            key != null -> metricValue(key, lang) to false
            else -> t.notInYet to true
        }
        val line: Rich = when {
            first -> listOf(Piece(lang.onboarding["night.first.recovery"]))
            state == null && a == AvailabilityStatus.NOT_IN_YET -> listOf(Piece(t.nightPendingRecovery))
            state == null && a == AvailabilityStatus.NO_DATA -> listOf(Piece(t.noNightLine))
            learning -> listOf(Piece(t.learningRecovery(((r.availability.need ?: 14) - (r.availability.have ?: 0)).coerceAtLeast(0))))
            key == null -> emptyList()
            else -> {
                val off = r.metrics.filter { it.off && it.value != null }
                if (state == RecoveryState.BEHIND && off.size >= 3) {
                    val names = off.map { m ->
                        val name = metricName(m.metric, lang).let { n -> if (m.metric == RecoveryMetric.RESTING_HR) lower(n) else n }
                        if (m == off.first()) metricValue(m, lang) else "$name ${formatNumber(m.value, lang)}"
                    }
                    listOf(Piece(joinAnd(names, lang), bold = true), Piece(t.allThreeOutside))
                } else {
                    val jargonText = when (key.metric) {
                        RecoveryMetric.HRV -> t.hrvJargon.takeIf { jargon(Jargon.HRV) }
                        RecoveryMetric.BODY_BATTERY_AT_WAKE -> t.bbJargonShort.takeIf { jargon(Jargon.BODY_BATTERY) }
                        else -> null
                    }
                    val place = when (key.range?.status) {
                        RangeStatus.BELOW -> t.belowRange
                        RangeStatus.ABOVE -> t.aboveRange
                        RangeStatus.IN_RANGE -> t.inRange
                        else -> "."
                    }
                    listOfNotNull(Piece(metricValue(key, lang), bold = true), jargonText?.let { Piece(it) }, Piece(place))
                }
            }
        }
        val hrv = r.metrics.firstOrNull { it.metric == RecoveryMetric.HRV }
        val values = hrv?.last7?.map { it.value } ?: emptyList()
        val pending = a == AvailabilityStatus.NOT_IN_YET
        val band = hrv?.range?.takeIf { !learning && it.status != RangeStatus.WARMING_UP }
        val trend = if (hrv == null) TrendModel.None else TrendModel.HrvLine(values, band?.low, band?.high, pending)
        val label = when {
            pending -> t.tonightFollows
            learning -> t.nightsN(values.count { it != null })
            else -> t.nights7
        }
        return AnswerModel(Domain.RECOVERY, t.domainRecovery, word, muted, line, null, trend, label, t.answerSpoken(t.domainRecovery, word, line.plain()))
    }

    private fun fraction(iso: String?): Float? {
        val time = dateTimeParts(iso)?.second ?: return null
        val h = time.substringBefore(':').toIntOrNull() ?: return null
        val m = time.substringAfter(':').toIntOrNull() ?: return null
        return (h * 60 + m) / 1440f
    }

    fun sleep(status: Status, lang: Lang, jargon: (Jargon) -> Boolean): AnswerModel {
        val t = lang.v3
        val s = status.sleepStress
        val state = s.state?.takeIf { it != SleepStressState.UNKNOWN }
        val a = s.availability.status
        val evening = status.phase == Phase.EVENING
        val first = state == null && firstNight(status, a) // R36
        val (word, muted) = when {
            state != null -> (t.sleep[state] ?: "") to false
            first -> lang.onboarding["night.first.word"] to true
            a == AvailabilityStatus.NOT_IN_YET -> t.notInYet to true
            a == AvailabilityStatus.NO_DATA -> t.noNight to true
            s.night?.sleepMinutes != null -> lang.hm(s.night.sleepMinutes) to false
            else -> t.notInYet to true
        }
        val stressWord = s.stress?.level?.let { t.stressLevel[it] }
        val bbToday = s.bodyBattery?.today.orEmpty()
        val line: Rich = when {
            first -> listOf(Piece(lang.onboarding["night.first.sleep"]))
            state == null && a == AvailabilityStatus.NOT_IN_YET -> listOf(Piece(t.nightPendingSleep))
            state == null && a == AvailabilityStatus.NO_DATA -> emptyList()
            evening && bbToday.isNotEmpty() -> listOfNotNull(
                stressWord?.let { Piece(t.stressToday(it)) },
                Piece(t.bbName, bold = true),
                Piece(t.bbFell(formatNumber(bbToday.first().level, lang), formatNumber(s.bodyBattery?.latest ?: bbToday.last().level, lang))),
                s.bedtimeAround?.let { Piece(t.sleepAround(it)) },
            )
            else -> {
                val night = s.night
                val slept = night?.sleepMinutes
                val need = night?.needMinutes
                if (slept == null) listOfNotNull(stressWord?.let { Piece(t.stressSoFar(it).trim()) })
                else listOfNotNull(
                    Piece(lang.hm(slept), bold = true),
                    Piece(
                        when {
                            need == null -> "."
                            slept >= need -> t.enoughAsked
                            slept * 100 >= need * 95 -> t.nearlyAsked(lang.hm(need))
                            else -> t.shorterThanAsked(lang.hm(need - slept))
                        },
                    ),
                    stressWord?.let { Piece(t.stressSoFar(it)) },
                )
            }
        }
        val wide = listOfNotNull(
            s.debt7dMinutes?.takeIf { it > 0 }?.let { Piece(t.sleepDebt(lang.hm(it))) },
            s.needTonightMinutes?.let { Piece(t.needTonight(lang.hm(it))) },
        ).takeIf { it.isNotEmpty() }
        val pending = a == AvailabilityStatus.NOT_IN_YET
        val trend = if (evening && bbToday.isNotEmpty()) {
            TrendModel.BodyBatteryDay(
                bbToday.mapNotNull { p -> fraction(p.ts)?.let { it to p.level } },
                status.performing.todaySessions.mapNotNull { x -> fraction(x.start)?.let { st -> fraction(x.end)?.let { en -> st to en } } },
            )
        } else {
            TrendModel.SleepBars(s.last7.map { it.sleepMinutes?.toDouble() }, (s.last7.lastOrNull { it.needMinutes != null }?.needMinutes ?: s.night?.needMinutes)?.toDouble(), pending, s.last7.map { it.needMinutes?.toDouble() })
        }
        val label = when {
            evening && bbToday.isNotEmpty() -> "▲ ${t.today}"
            pending -> t.tonightFollows
            else -> t.need
        }
        return AnswerModel(Domain.SLEEP, t.domainSleep, word, muted, line, wide, trend, label, t.answerSpoken(t.domainSleepSpoken, word, line.plain()))
    }

    // ---- Healing line (§7 HealingLine, HealMini) ----

    fun usualRange(u: Usual): String = if (u.low == u.high) "${u.low}" else "${u.low}–${u.high}"

    fun healCells(s: Spot, lang: Lang): List<HealCell> {
        val since = CalendarDate.parse(s.since) ?: return emptyList()
        val u = s.usual
        val last = maxOf(s.day, u?.high ?: 0)
        return (1..last).map { i ->
            val date = since.plusDays((i - 1).toLong()).toString()
            val entry = s.days.firstOrNull { it.date == date }
            HealCell(
                severity = if (i <= s.day) entry?.severity else null,
                today = i == s.day,
                pending = i == s.day && !s.answeredToday,
                label = formatWeekdayShort(date, lang),
                usual = u != null && i >= u.low && i <= u.high,
            )
        }
    }

    fun healLine(s: Spot, lang: Lang): HealLine {
        val t = lang.v3
        val name = BodyParts.label(s.part, lang)
        val word = t.healing[s.healingState]
        val sentence = listOfNotNull(
            s.trend?.let { t.yesterdayAnswer[it] },
            s.usual?.let { t.usuallyGone(usualRange(it)) } ?: t.nthTime(s.earlierEpisodes + 1),
        ).joinToString(" ")
        val day = t.dayN(s.day)
        return HealLine(
            part = s.part,
            mark = severityMark(s.severity),
            name = name,
            kind = lang.dict.home.kind[s.kind] ?: "",
            day = day,
            word = word,
            sentence = sentence,
            cells = healCells(s, lang),
            spoken = listOfNotNull(name, lang.dict.home.kind[s.kind], day, word).joinToString(", "),
        )
    }

    fun healing(status: Status, lang: Lang): HealingLineModel {
        val spots = status.recovery.spots.filter { it.kind != BodyKind.UNKNOWN }
        val shown = spots.take(2)
        val rest = spots.drop(2)
        return HealingLineModel(
            lines = shown.map { healLine(it, lang) },
            more = if (rest.isEmpty()) null else lang.v3.andOthers(rest.size, rest.joinToString(", ") { BodyParts.phrase(it.part, lang) }),
            morePart = rest.firstOrNull()?.part,
        )
    }

    // ---- "N vragen voor je" (§7 QuestionStrip) ----

    fun strip(status: Status, lang: Lang): StripModel {
        val t = lang.v3
        val c = status.verdict.checkin
        val needEnergy = !c.done
        // Which spot is asked (BL-263): a spot of day 1 does not count, so it never reopens a finished card.
        val open = status.recovery.spots.filter { SpotAsk.due(it, status.date) }
        val count = (if (needEnergy) 1 else 0) + open.size
        val spots = open.map { StripSpot(it.part, severityMark(it.severity), "${BodyParts.label(it.part, lang)}, ${lang.dict.home.kind[it.kind] ?: ""}") }
        val questions = mutableListOf<Piece>()
        if (needEnergy) questions += Piece(t.howDoYouFeel)
        open.take(2).forEach { s ->
            if (questions.isNotEmpty()) questions += Piece("  ")
            questions += Piece(t.spotQuestion(BodyParts.phrase(s.part, lang)), mark = severityMark(s.severity))
        }
        if (open.size > 2) questions += Piece("  ${t.morePlaces(open.size - 2)}")
        val level = level(status)
        val levelWord = level?.let { t.level[it] }
        // ADR 0033 E43: on a CHECKIN call the verdict above already is the check-in, so the answered card repeats nothing (no "Meegenomen"
        // sentence, no "Je advies blijft …"): it is only the door `nog.checkin.edit` (drawn by the screen).
        val saved = if (count == 0 && !isCheckin(status)) {
            val parts = listOfNotNull(c.energy?.let { e -> lang.dict.v2.energyWords.getOrNull(e - 1)?.lowercase()?.let(t.feltEnergy) }) +
                c.spotAnswers.mapNotNull { a ->
                    val i = listOf(BodyAnswer.BETTER, BodyAnswer.SAME, BodyAnswer.WORSE, BodyAnswer.GONE).indexOf(a.answer)
                    t.answerWords.getOrNull(i)?.let { t.spotAnswered(BodyParts.phrase(a.part, lang), it.lowercase()) }
                }
            listOfNotNull(
                Piece(t.counted, bold = true, mark = Mark.CHECK),
                Piece(" " + parts.joinToString(", ") + "."),
                levelWord?.let { Piece(" " + if (disagreement(status) == Disagreement.FEEL_LOWER) t.adviceNow(it) else t.adviceStays(it)) },
            )
        } else null
        return StripModel(
            count = count,
            title = t.questions(count),
            questions = questions,
            done = count == 0,
            saved = saved,
            openByDefault = !isCheckin(status) && status.night.status == NightStatus.PENDING && count > 0,
            note = if (!isCheckin(status) && status.night.status == NightStatus.PENDING) t.provisional else t.countsInAdvice,
            spots = spots.take(2),
            extraSpots = spots.drop(2),
            more = if (spots.size > 2) t.morePlaces(spots.size - 2) else null,
            // the "…" never stands alone on a line (the row's arrow grows with the text, #320)
            moment = if (status.phase == Phase.EVENING) listOf(Piece(t.momentRow, bold = true), Piece(t.momentExamples.replace(" …", "${Char(0xA0)}…"))) else null,
        )
    }

    /** The whole Vandaag. [jargon] answers whether a term still carries its meaning inline (§9.3 device counter). */
    fun today(status: Status, lang: Lang, planned: Boolean = true, jargon: (Jargon) -> Boolean = { true }, noGarmin: Boolean = false, heavier: Boolean = false): TodayModel {
        val t = lang.v3
        val learning = status.learning.active
        val j: (Jargon) -> Boolean = { learning || jargon(it) }
        // ADR 0033 D92 and E37: without a Garmin, and under every CHECKIN call (PENDING too), there are no Garmin answers to build.
        val answers = if (noGarmin || isCheckin(status)) emptyList() else listOf(performing(status, lang, vo2Tail = false, jargon = j), recovery(status, lang, j), sleep(status, lang, j))
        val verdict = verdict(status, lang, answers, planned, noGarmin, heavier)
        val readiness = if (verdict.readinessKnown) "${t.readiness} ${verdict.readinessValue}" else if (!isCheckin(status) && status.night.status == NightStatus.PENDING) "${t.readiness} ${t.readinessFollows}" else null
        return TodayModel(
            verdict, answers, healing(status, lang), strip(status, lang), t.door, t.doorPreview(readiness),
            if (noGarmin || isCheckin(status)) null else WeekText.todayRow(status, lang), noGarmin,
        )
    }
}
