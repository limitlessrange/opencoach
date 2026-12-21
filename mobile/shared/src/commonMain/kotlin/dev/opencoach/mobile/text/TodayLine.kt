package dev.opencoach.mobile.text

import dev.opencoach.mobile.api.BodySeverity
import dev.opencoach.mobile.api.AvoidBecause
import dev.opencoach.mobile.api.CallBasis
import dev.opencoach.mobile.api.CallLevel
import dev.opencoach.mobile.api.CallReason
import dev.opencoach.mobile.api.CallReasonCode
import dev.opencoach.mobile.api.Disagreement
import dev.opencoach.mobile.api.EffectMetric
import dev.opencoach.mobile.api.ItemStatus
import dev.opencoach.mobile.api.LeadDomain
import dev.opencoach.mobile.api.NightStatus
import dev.opencoach.mobile.api.PerformingState
import dev.opencoach.mobile.api.PlanIntensity
import dev.opencoach.mobile.api.PlannedKind
import dev.opencoach.mobile.api.PlannedWorkout
import dev.opencoach.mobile.api.Phase
import dev.opencoach.mobile.api.RangeStatus
import dev.opencoach.mobile.api.RecoveryMetric
import dev.opencoach.mobile.api.RecoveryMetricValue
import dev.opencoach.mobile.api.RecoveryState
import dev.opencoach.mobile.api.SignVerdict
import dev.opencoach.mobile.api.SleepStressState
import dev.opencoach.mobile.api.Status
import dev.opencoach.mobile.format.CalendarDate
import dev.opencoach.mobile.i18n.Lang
import dev.opencoach.mobile.i18n.V3Dict
import dev.opencoach.mobile.i18n.reasonAlso
import dev.opencoach.mobile.i18n.reasonAlsoValue
import dev.opencoach.mobile.i18n.reasonBecause
import dev.opencoach.mobile.i18n.reasonComma
import dev.opencoach.mobile.i18n.reasonHigher
import dev.opencoach.mobile.i18n.reasonInOrder
import dev.opencoach.mobile.i18n.reasonInOrderOne
import dev.opencoach.mobile.i18n.reasonLower
import dev.opencoach.mobile.i18n.reasonNotAll
import dev.opencoach.mobile.i18n.reasonRestOk
import dev.opencoach.mobile.i18n.sevenDaysHigher
import dev.opencoach.mobile.i18n.sevenDaysLower
import dev.opencoach.mobile.i18n.signBetterNot
import dev.opencoach.mobile.i18n.signHarder
import dev.opencoach.mobile.i18n.v3

// ADR 0014 amendment 2026-12-16 (S29 to S32), the client rules of Vandaag: the sign on a planned session, "as planned" only beside a session
// that fits the advice, the one reason line in the hero (and where the why card draws it instead), and the 7-day clause on a Herstel card.
// Pure: the screens only draw what this returns. The cases are docs/adr/0014-today-line-cases.json (TodayLineCasesTest runs every one of them
// in both languages); the web's twin is frontend/lib/todayLine.ts.

/** The sign on one planned session (S29): the stair filled to today's step, or the severity of the spot (null = the part is not in `recovery.spots`, no mark). */
sealed interface PlanSign {
    data class Harder(val step: Int) : PlanSign
    data class BetterNot(val part: String, val severity: BodySeverity?) : PlanSign
}

/** Which of the two draws the reason on Vandaag: nothing, the movers line ("Vooral door ..."), or the card's own state sentence. */
enum class CardReasonKind { NONE, MOVERS, OWN }

object TodayLine {
    /** Garmin type keys of a planned kind: a copy of the backend's PlanModels.kt (kind to type keys). OTHER has none. */
    internal val kindTypeKeys: Map<PlannedKind, List<String>> = mapOf(
        PlannedKind.STRENGTH to listOf("strength_training"),
        PlannedKind.RUN to listOf("running", "treadmill_running", "trail_running"),
        PlannedKind.BASKETBALL to listOf("basketball"),
        PlannedKind.YOGA to listOf("yoga"),
        PlannedKind.CYCLING to listOf("cycling", "indoor_cycling", "road_biking", "mountain_biking"),
        PlannedKind.WALK to listOf("walking", "hiking"),
        PlannedKind.MOBILITY to listOf("yoga", "pilates", "breathwork"),
        PlannedKind.SWIM to listOf("lap_swimming", "open_water_swimming"),
        PlannedKind.OTHER to emptyList(),
    )

    /** The step of a session's intensity (REST 1 to HARD 4); null = a step the client does not know. */
    private fun sessionStep(i: PlanIntensity): Int? = PlanText.step(i).takeIf { it > 0 }

    // ------------------------------------------------------------------ S29: the sign on a planned session

    /** The call's step, or null when there is no advice to compare with: no OK call, no level, or a GARMIN night that is still pending (S29.1). */
    private fun adviceStep(status: Status): Int? {
        val level = StatusText.level(status) ?: return null
        if (status.night.status == NightStatus.PENDING && !StatusText.isCheckin(status)) return null
        return StatusText.stepOf(level)
    }

    /** S29: HARDER, else BETTER_NOT, else null. One sign per session; it follows the served data alone. */
    fun planSign(status: Status, w: PlannedWorkout): PlanSign? {
        if (w.status != ItemStatus.PLANNED && w.status != ItemStatus.MOVED) return null
        val advice = adviceStep(status) ?: return null
        val step = sessionStep(w.intensity)
        if (step != null && step > 1 && step > advice) return PlanSign.Harder(advice)
        val keys = kindTypeKeys[w.kind].orEmpty()
        val part = status.verdict.fits.avoid.firstOrNull { it.because == AvoidBecause.PATTERN && it.part != null && it.typeKey in keys }?.part ?: return null
        return PlanSign.BetterNot(part, status.recovery.spots.firstOrNull { it.part == part }?.severity)
    }

    /** The words of a sign ("Zwaarder dan je advies", "Liever niet: je onderrug"). */
    fun signText(sign: PlanSign, lang: Lang): String = when (sign) {
        is PlanSign.Harder -> lang.v3.signHarder
        is PlanSign.BetterNot -> lang.v3.signBetterNot(BodyParts.phrase(sign.part, lang))
    }

    // ------------------------------------------------------------------ S30: "as planned" beside a heavier session

    /**
     * An item that is not SKIPPED and is heavier than the call (the step test of S29; DONE counts, so the headline does not turn back after
     * training). A step the client does not know counts as fitting. No OK call = nothing is heavier.
     */
    fun heavierThanCall(status: Status, items: List<PlannedWorkout>): Boolean {
        val level = StatusText.level(status) ?: return false
        val advice = StatusText.stepOf(level)
        return items.any { i -> i.status != ItemStatus.SKIPPED && (sessionStep(i.intensity) ?: 0) > advice }
    }

    /** "Planned today" for sentence 2: an item that is not SKIPPED, and none of them heavier than the call (S30). */
    fun planFitsAdvice(status: Status, items: List<PlannedWorkout>): Boolean =
        items.any { it.status != ItemStatus.SKIPPED } && !heavierThanCall(status, items)

    // ------------------------------------------------------------------ S31: the reason line in the hero

    /** S31.1 (the states the why card keeps as it is today): no hero line. The first-sync headline is the screen's own. */
    fun ownReasonCard(status: Status): Boolean {
        val v = status.verdict
        if (StatusText.level(status) == null) return true
        if (v.call.basis == CallBasis.CHECKIN) return true
        if (status.night.status == NightStatus.PENDING || status.night.status == NightStatus.MISSING) return true
        if (v.lead.domain == LeadDomain.LEARNING || v.disagreement == Disagreement.FEEL_LOWER) return true
        if (status.phase == Phase.EVENING) return true
        return status.phase == Phase.AFTER_SESSION && status.performing.todaySessions.isNotEmpty()
    }

    /** The value rows the headline names, when it names values: the first far-off one, else all three (S8c.2). */
    private fun headlineMetrics(status: Status): List<RecoveryMetric> {
        val lead = status.verdict.lead
        if (lead.domain != LeadDomain.RECOVERY || lead.state != RecoveryState.BEHIND.name || !StatusText.behindUnderTraining(status)) return emptyList()
        val metrics = status.recovery.metrics
        metrics.firstOrNull { it.farOff }?.let { return listOf(it.metric) }
        val all = RecoveryMetric.entries.filter { it != RecoveryMetric.UNKNOWN }
        return if (all.all { r -> metrics.any { it.metric == r && it.off } }) all else emptyList()
    }

    /** Whether the headline (sentence 1) already names this reason (S31.2's table). */
    private fun headlineNames(status: Status): (CallReason) -> Boolean {
        val lead = status.verdict.lead
        val metrics = headlineMetrics(status)
        val yesterday = CalendarDate.parse(status.date)?.plusDays(-1)?.toString()
        return { r ->
            when (lead.domain) {
                LeadDomain.BODY -> r.code == CallReasonCode.COMPLAINT && lead.part != null && r.part == lead.part
                LeadDomain.RECOVERY ->
                    if (lead.state == RecoveryState.IN_PROGRESS.name) r.code == CallReasonCode.HARD_YESTERDAY && yesterday != null && lead.session?.date == yesterday
                    else r.code == CallReasonCode.SIGN_WORSE && r.metric != null && metricOf(r.metric) in metrics
                LeadDomain.SLEEP_STRESS -> when (lead.state) {
                    SleepStressState.SHORT.name, SleepStressState.NEARLY_ENOUGH.name -> r.code == CallReasonCode.SIGN_WORSE && r.metric == EffectMetric.SLEEP_DURATION
                    SleepStressState.RESTLESS.name -> r.code == CallReasonCode.SIGN_WORSE && r.metric == EffectMetric.SLEEP_SCORE
                    else -> false
                }
                LeadDomain.PERFORMING -> (lead.state == PerformingState.BUILDING.name || lead.state == PerformingState.MUCH_MORE.name) && r.code == CallReasonCode.LOAD_HIGH
                LeadDomain.FEEL -> r.code == CallReasonCode.ENERGY_LOW
                else -> false
            }
        }
    }

    private fun metricOf(m: EffectMetric): RecoveryMetric? = when (m) {
        EffectMetric.HRV -> RecoveryMetric.HRV
        EffectMetric.RESTING_HR -> RecoveryMetric.RESTING_HR
        EffectMetric.BODY_BATTERY_AT_WAKE -> RecoveryMetric.BODY_BATTERY_AT_WAKE
        else -> null
    }

    /** A mover without its marks: bold facts and plain runs only (no data hue enters the day panel). */
    private fun unmarked(rich: Rich): Rich = rich.map { it.copy(mark = null) }

    private fun isJudged(m: RecoveryMetricValue): Boolean = m.range?.status.let { it == RangeStatus.IN_RANGE || it == RangeStatus.BELOW || it == RangeStatus.ABOVE }

    private fun lower(s: String) = if (s.isEmpty()) s else s[0].lowercaseChar() + s.substring(1)

    private fun lead(m: RecoveryMetric, t: V3Dict): String = when (m) {
        RecoveryMetric.HRV -> t.hrvName
        RecoveryMetric.RESTING_HR -> t.rhrName
        else -> t.bbName
    }

    private fun inline(m: RecoveryMetric, t: V3Dict): String = if (m == RecoveryMetric.RESTING_HR) lower(t.rhrName) else lead(m, t)

    private fun direction(m: RecoveryMetric, t: V3Dict): String = if (m == RecoveryMetric.RESTING_HR) t.reasonHigher else t.reasonLower

    private fun moverWord(m: RecoveryMetric, t: V3Dict): String = when (m) {
        RecoveryMetric.HRV -> t.moverHrv
        RecoveryMetric.RESTING_HR -> t.moverRhr
        else -> t.moverBb
    }

    private fun withLink(rich: Rich, target: String?, lang: Lang): ReasonLine {
        val line = rich.plain()
        return ReasonLine(rich, target, if (target != null) "$line. ${lang.v3.becauseOpens(StatusText.pageOf(target, lang))}" else null)
    }

    /** S31.3: no movers served, on NORMAL and GO, from the three values (judged ones, in served order). */
    private fun valuesLine(status: Status, lang: Lang): ReasonLine? {
        val level = StatusText.level(status)
        val state = status.recovery.state
        if ((level != CallLevel.NORMAL && level != CallLevel.GO) || state == null || state == RecoveryState.UNKNOWN) return null
        val t = lang.v3
        val judged = status.recovery.metrics.filter { it.metric != RecoveryMetric.UNKNOWN && isJudged(it) }
        val off = judged.filter { it.off }
        val named = headlineMetrics(status)
        val rich: Rich
        if (named.isNotEmpty()) {
            val left = off.filter { it.metric !in named }
            if (left.isEmpty()) return null
            rich = listOf(Piece(t.reasonAlsoValue)) + left.flatMapIndexed { i, m -> (if (i > 0) listOf(Piece(t.and)) else emptyList()) + Piece(moverWord(m.metric, t), bold = true) }
        } else if (off.isEmpty()) {
            if (judged.size < 2) return null
            rich = listOf(Piece(lead(judged[0].metric, t), bold = true), Piece(t.and), Piece(inline(judged[1].metric, t), bold = true), Piece(t.reasonInOrder))
        } else if (off.size == 1 && judged.size == 2) {
            // S31.3 (lead, 2026-12-16): "de rest" would speak for a value nobody measured, so the other judged value is named.
            val other = judged.first { !it.off }
            rich = listOf(
                Piece(lead(off[0].metric, t), bold = true), Piece(direction(off[0].metric, t)), Piece(t.reasonComma),
                Piece(inline(other.metric, t), bold = true), Piece(t.reasonInOrderOne),
            )
        } else if (off.size == 1) {
            rich = listOf(Piece(lead(off[0].metric, t), bold = true), Piece(direction(off[0].metric, t)), Piece(t.reasonRestOk))
        } else if (off.size == 2) {
            rich = listOf(
                Piece(lead(off[0].metric, t), bold = true), Piece(direction(off[0].metric, t)), Piece(t.reasonComma),
                Piece(inline(off[1].metric, t), bold = true), Piece(direction(off[1].metric, t)),
            )
        } else return null
        return withLink(rich, "herstel", lang)
    }

    /**
     * S31: the one reason line under sentence 2 of the hero, or null. With movers (served `because`, at most two, without the ones the
     * headline names) "Door / Ook door / Niet voluit door ..."; without any mover the values line. The whole line is one link to the
     * page of the first mover it shows.
     */
    fun heroReason(status: Status, lang: Lang): ReasonLine? {
        if (ownReasonCard(status)) return null
        val t = lang.v3
        val named = headlineNames(status)
        val candidates = status.verdict.because.mapNotNull { r -> StatusText.mover(r, status, lang)?.let { r to it } }
        if (candidates.isEmpty()) return valuesLine(status, lang)
        val shown = candidates.filter { !named(it.first) }.take(2)
        if (shown.isEmpty()) return null
        val opening = when {
            shown.size < candidates.size -> t.reasonAlso
            StatusText.level(status) == CallLevel.NORMAL -> t.reasonNotAll
            else -> t.reasonBecause
        }
        val rich = listOf(Piece(opening)) + unmarked(shown[0].second) + (if (shown.size > 1) listOf(Piece(t.and)) + unmarked(shown[1].second) else emptyList())
        return withLink(rich, StatusText.moverTarget(shown[0].first), lang)
    }

    /** What the why card's because slot holds when the hero keeps its line ([heroKept]) or not (S31.5: one place per page). */
    fun cardReason(v: VerdictModel, heroKept: Boolean): ReasonLine? {
        val hero = v.heroReason
        val own = v.because?.let { ReasonLine(it, v.becauseTarget, v.becauseSpoken) }
        return when {
            hero == null -> own
            heroKept -> null
            // The fold took the line out of the hero (§13.4 step 3): the card draws it, movers as "Vooral door ...", a values line as itself.
            else -> own ?: hero
        }
    }

    /** The kind of what the card draws without a hero line, for the case file: NONE, the movers line, or the state sentence the card keeps. */
    fun cardKind(status: Status, v: VerdictModel): CardReasonKind {
        if (cardReason(v, heroKept = true) == null) return CardReasonKind.NONE
        return if (ownReasonCard(status)) CardReasonKind.OWN else CardReasonKind.MOVERS
    }

    // ------------------------------------------------------------------ S32: the 7-day clause on a Herstel card

    /** ", maar hoger dan de laatste 7 dagen" for a value IN_RANGE whose sign is WORSE; null otherwise. */
    fun lastSevenDaysClause(m: RecoveryMetricValue, lang: Lang): String? {
        if (m.range?.status != RangeStatus.IN_RANGE || m.sign != SignVerdict.WORSE) return null
        return when (m.metric) {
            RecoveryMetric.RESTING_HR -> lang.v3.sevenDaysHigher
            RecoveryMetric.HRV, RecoveryMetric.BODY_BATTERY_AT_WAKE -> lang.v3.sevenDaysLower
            else -> null
        }
    }
}
