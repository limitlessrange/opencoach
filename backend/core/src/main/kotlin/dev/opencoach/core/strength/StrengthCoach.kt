package dev.opencoach.core.strength

import dev.opencoach.core.body.BodyKind
import dev.opencoach.core.body.Spot
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit

/** The numbers of ADR 0015 section 4. */
object StrengthRules {
    const val DEFAULT_REP_LOW = 8
    const val DEFAULT_REP_HIGH = 12
    const val DEFAULT_SETS = 3
    const val DEFAULT_STEP_KG = 2.0
    const val ADVICE_MAX_AGE_DAYS = 42L
    const val ROUND_TO_KG = 0.25
    const val TREND_WINDOW = 4
    const val TREND_MIN_SESSIONS = 3

    /** ADR 0015 K15/K16: pins per user, and the sessions of `recent`. */
    const val MAX_PINS = 5

    /**
     * ADR 0048 R10: the one place that says which sets are an exercise to progress in. A set without a category is not, and
     * `CARDIO` is not (no weight to add). Strength overview, exercise list, advice and the pain coach's keys all use it.
     */
    fun progresses(category: String?): Boolean = category != null && category != CARDIO

    private const val CARDIO = "CARDIO"
}

private const val RECENT_SESSIONS = 5

/**
 * ADR 0015 K14: the estimated one-rep max of ONE set, information only (never an input of an advice rule). Epley:
 * the weight itself for 1 rep, else `weight x (1 + reps / 30)`, rounded to the nearest 0.5 kg. A set without a weight above zero, or
 * with more than 12 reps (Epley overshoots there), has none.
 */
object E1rm {
    const val MAX_REPS = 12
    private const val HALF_KG = 2.0
    private const val EPLEY_DIVISOR = 30.0

    fun of(set: StrengthSet): Double? {
        val kg = set.weightKg ?: return null
        val reps = set.reps ?: return null
        if (kg <= 0.0 || reps !in 1..MAX_REPS) return null
        val raw = if (reps == 1) kg else kg * (1.0 + reps / EPLEY_DIVISOR)
        return Math.floor(raw * HALF_KG + 0.5) / HALF_KG
    }
}

/** One exercise (key) in one activity, with everything the rules need. */
internal data class LoggedExercise(
    val activityId: Long,
    val date: LocalDate,
    val sortKey: Long,
    val key: String,
    val category: String,
    val exerciseName: String?,
    val workoutName: String?,
    val plan: Plan?,
    val sets: List<StrengthSet>,
) {
    /** Sets that count for the weight rules: reps >= 1 and a weight above zero. */
    val weighted: List<StrengthSet> = sets.filter { (it.reps ?: 0) >= 1 && (it.weightKg ?: 0.0) > 0.0 }
    val topKg: Double? = weighted.maxOfOrNull { checkNotNull(it.weightKg) }
    val working: List<StrengthSet> = weighted.filter { it.weightKg == topKg }
    val repsPerSet: List<Int> = sets.map { it.reps ?: 0 }
    val volumeKg: Double = Math.round(sets.sumOf { (it.reps ?: 0) * (it.weightKg ?: 0.0) } * 100.0) / 100.0

    /**
     * ADR 0015 K14: the set with the highest estimate (ties: heavier, then the earlier seq) and that estimate. Without any estimate the
     * heaviest set (then more reps, then the earlier seq), or for bodyweight the set with the most reps; [e1rmKg] is null then.
     */
    private val estimated: Pair<StrengthSet, Double>? = sets.mapNotNull { s -> E1rm.of(s)?.let { s to it } }
        .sortedWith(compareByDescending<Pair<StrengthSet, Double>> { it.second }.thenByDescending { it.first.weightKg }.thenBy { it.first.seq })
        .firstOrNull()
    val e1rmKg: Double? = estimated?.second
    val bestSet: StrengthSet? = estimated?.first ?: sets
        .sortedWith(compareByDescending<StrengthSet> { (it.weightKg ?: 0.0).coerceAtLeast(0.0) }.thenByDescending { it.reps ?: 0 }.thenBy { it.seq })
        .firstOrNull()
}

/** The Garmin workout part of one exercise: the steps its sets link to. */
internal data class Plan(val plannedKg: Double?, val targetReps: Int?, val targetSets: Int)

/** The advice rules of ADR 0015 section 4. Pure: no clock, no I/O. */
class StrengthCoach(private val zone: ZoneId) {

    /** What [analyse] returns before the saved advice states are applied. */
    class Analysis internal constructor(
        /** Candidate advice (before DONE / DISMISSED is applied), newest session first, then exercise key. */
        val candidates: List<Advice>,
        val exercises: List<ExerciseSummary>,
        internal val byKey: Map<String, List<LoggedExercise>>,
        private val saved: Map<String, ExerciseSettingValues>,
        private val coach: StrengthCoach,
        private val openFilter: (String) -> Boolean,
    ) {
        fun isOpen(adviceId: String) = openFilter(adviceId)

        fun hasExercise(key: String) = byKey.containsKey(key)

        /** Settings for the latest session of [key] (K2: saved > the Garmin workout > default). */
        fun settingsOf(key: String): ExerciseSettings = coach.settingsFor(byKey.getValue(key).last(), saved)

        fun sessionsOf(key: String): List<ExerciseSession> =
            byKey.getValue(key).map { coach.sessionOf(it, saved) }

        /** ADR 0015 K16: the best set of the last [RECENT_SESSIONS] sessions of [key], oldest first, over ALL stored sessions (no day window). */
        fun recentOf(key: String): List<RecentSet> = byKey[key].orEmpty().takeLast(RECENT_SESSIONS).mapNotNull { e ->
            e.bestSet?.let { s ->
                RecentSet(e.date, e.activityId, s.weightKg?.takeIf { it > 0.0 }, s.reps ?: 0, e.e1rmKg)
            }
        }
    }

    fun analyse(
        activities: List<StrengthActivity>,
        saved: Map<String, ExerciseSettingValues>,
        openFilter: (String) -> Boolean,
        today: LocalDate,
        /** ADR 0016 Hold back: the open spot that holds weight for an exercise (key, category), null when none. */
        holdFor: (String, String) -> Spot? = { _, _ -> null },
        /** ADR 0020 section 5: the effective weekly verdict is WATCH, so every weight increase is held (WEEK_CAREFUL). */
        weekWatch: Boolean = false,
    ): Analysis {
        val byKey = activities.flatMap { logged(it) }
            .groupBy { it.key }
            .mapValues { (_, list) -> list.sortedWith(compareBy({ it.date }, { it.sortKey }, { it.activityId })) }
        val candidates = byKey.values
            .mapNotNull { list -> adviceOf(list.last(), saved, today)?.let { heldByWeek(held(it, holdFor(it.exerciseKey, it.category)), weekWatch) } }
            .sortedWith(compareByDescending<Advice> { it.sessionDate }.thenBy { it.exerciseKey })
        val open = candidates.filter { openFilter(it.id) }.map { it.exerciseKey }.toSet()
        val weekHeld = candidates.filter { it.reason == AdviceReason.WEEK_CAREFUL }.map { it.exerciseKey }.toSet()
        val exercises = byKey.values
            .map { summary(it, saved, it.last().key in open, holdFor(it.last().key, it.last().category) != null || it.last().key in weekHeld) }
            .sortedWith(compareByDescending<ExerciseSummary> { it.lastDate }.thenBy { it.exerciseKey })
        return Analysis(candidates, exercises, byKey, saved, this, openFilter)
    }

    private fun logged(activity: StrengthActivity): List<LoggedExercise> {
        val date = activity.date(zone) ?: return emptyList()
        val session = activity.session
        val steps = session.steps.associateBy { it.index }
        return session.sets.filter { StrengthRules.progresses(it.category) }
            .groupBy { key(checkNotNull(it.category), it.exerciseName) }
            .map { (key, sets) ->
                val first = sets.first()
                val plan = planOf(sets, steps)
                LoggedExercise(
                    activityId = activity.activityId,
                    date = date,
                    sortKey = (activity.startTime?.toEpochMilli() ?: 0L),
                    key = key,
                    category = checkNotNull(first.category),
                    exerciseName = first.exerciseName,
                    workoutName = if (plan != null) session.workoutName else null,
                    plan = plan,
                    sets = sets.sortedBy { it.seq },
                )
            }
    }

    private fun planOf(sets: List<StrengthSet>, steps: Map<Int, StrengthStep>): Plan? {
        val linked = sets.mapNotNull { it.stepIndex }.distinct().mapNotNull { steps[it] }
        if (linked.isEmpty()) return null
        val plannedKg = linked.mapNotNull { it.weightKg }.filter { it > 0.0 }.maxOrNull()
        // K11: a lighter step of the same exercise is a warm-up and does not count for the target.
        val working = if (plannedKg == null) linked else linked.filter { it.weightKg == plannedKg }
        return Plan(
            plannedKg = plannedKg,
            targetReps = working.mapNotNull { it.targetReps }.maxOrNull(),
            targetSets = working.sumOf { it.rounds },
        )
    }

    internal fun settingsFor(e: LoggedExercise, saved: Map<String, ExerciseSettingValues>): ExerciseSettings {
        saved[e.key]?.let { return ExerciseSettings(it.repLow, it.repHigh, it.sets, it.stepKg, SettingsSource.SAVED) }
        val plan = e.plan
        val targetReps = plan?.targetReps
        if (plan != null && targetReps != null && targetReps >= 1) {
            return ExerciseSettings(
                repLow = minOf(StrengthRules.DEFAULT_REP_LOW, targetReps),
                repHigh = targetReps,
                sets = if (plan.targetSets >= 1) plan.targetSets else StrengthRules.DEFAULT_SETS,
                stepKg = StrengthRules.DEFAULT_STEP_KG,
                source = SettingsSource.WORKOUT,
            )
        }
        return ExerciseSettings(
            StrengthRules.DEFAULT_REP_LOW, StrengthRules.DEFAULT_REP_HIGH, StrengthRules.DEFAULT_SETS,
            StrengthRules.DEFAULT_STEP_KG, SettingsSource.DEFAULT,
        )
    }

    private fun targetReached(e: LoggedExercise, s: ExerciseSettings): Boolean =
        e.topKg != null && e.working.size >= s.sets && e.working.all { (it.reps ?: 0) >= s.repHigh }

    private fun nextKg(e: LoggedExercise, s: ExerciseSettings): Double? {
        val top = e.topKg ?: return null
        if (targetReached(e, s)) return roundToQuarter(top + s.stepKg)
        // K13: lifting heavier than planned only counts when every working set reached repLow.
        val planned = e.plan?.plannedKg
        if (planned != null && top > planned && e.working.any { (it.reps ?: 0) < s.repLow }) return planned
        return roundToQuarter(top)
    }

    internal fun sessionOf(e: LoggedExercise, saved: Map<String, ExerciseSettingValues>) = ExerciseSession(
        date = e.date,
        activityId = e.activityId,
        workoutName = e.workoutName,
        topKg = e.topKg,
        plannedKg = e.plan?.plannedKg,
        volumeKg = e.volumeKg,
        sets = e.sets.size,
        reps = e.repsPerSet.sum(),
        repsPerSet = e.repsPerSet,
        targetReached = targetReached(e, settingsFor(e, saved)),
        e1rmKg = e.e1rmKg,
    )

    private fun adviceOf(e: LoggedExercise, saved: Map<String, ExerciseSettingValues>, today: LocalDate): Advice? {
        if (ChronoUnit.DAYS.between(e.date, today) > StrengthRules.ADVICE_MAX_AGE_DAYS) return null
        val top = e.topKg ?: return null
        val settings = settingsFor(e, saved)
        val reached = targetReached(e, settings)
        val next = checkNotNull(nextKg(e, settings))
        val planned = e.plan?.plannedKg
        val evidence = AdviceEvidence(e.working.size, e.working.map { it.reps ?: 0 }, top, settings.repHigh)
        fun advice(kind: AdviceKind, reason: AdviceReason, from: Double, workout: String?) = Advice(
            id = "$kind:${e.key}:${e.activityId}",
            kind = kind, reason = reason, exerciseKey = e.key, category = e.category, exerciseName = e.exerciseName,
            workoutName = workout, sessionDate = e.date, activityId = e.activityId, fromKg = from, toKg = next, evidence = evidence,
        )
        return when {
            planned != null && next > planned ->
                advice(AdviceKind.UPDATE_WORKOUT, if (reached) AdviceReason.TARGET_REACHED else AdviceReason.LIFTED_HEAVIER, planned, e.workoutName)
            planned == null && reached -> advice(AdviceKind.ADD_WEIGHT, AdviceReason.TARGET_REACHED, top, null)
            else -> null
        }
    }

    /** ADR 0016: a weight advice for an exercise that loads a hurting spot becomes HOLD at the top weight. */
    private fun held(advice: Advice, spot: Spot?): Advice {
        if (spot == null) return advice
        val top = advice.evidence.weightKg
        return advice.copy(
            id = "${AdviceKind.HOLD}:${advice.exerciseKey}:${advice.activityId}",
            kind = AdviceKind.HOLD,
            reason = if (spot.kind == BodyKind.PAIN) AdviceReason.PART_PAIN else AdviceReason.PART_SORE,
            fromKg = top,
            toKg = top,
            part = spot.part,
        )
    }

    /** ADR 0020: a weight advice that no spot holds becomes HOLD (WEEK_CAREFUL, no part) while the week is WATCH; PART_* wins. */
    private fun heldByWeek(advice: Advice, weekWatch: Boolean): Advice {
        if (!weekWatch || advice.kind == AdviceKind.HOLD) return advice
        val top = advice.evidence.weightKg
        return advice.copy(
            // W13: its own id, so a Done/Dismiss never carries over to or from a PART_* hold or the original advice.
            id = "$WEEK_HOLD_PREFIX:${advice.exerciseKey}:${advice.activityId}",
            kind = AdviceKind.HOLD,
            reason = AdviceReason.WEEK_CAREFUL,
            fromKg = top,
            toKg = top,
            part = null,
        )
    }

    private fun summary(list: List<LoggedExercise>, saved: Map<String, ExerciseSettingValues>, open: Boolean, held: Boolean): ExerciseSummary {
        val last = list.last()
        return ExerciseSummary(
            exerciseKey = last.key, category = last.category, exerciseName = last.exerciseName, sessions = list.size,
            lastDate = last.date, topKg = last.topKg, plannedKg = last.plan?.plannedKg,
            nextKg = if (held) last.topKg else nextKg(last, settingsFor(last, saved)), trend = trend(list), openAdvice = open,
            e1rmKg = last.e1rmKg,
        )
    }

    /** topKg of the latest session against the median of the (up to) 4 sessions before it. */
    private fun trend(list: List<LoggedExercise>): Trend {
        if (list.size < StrengthRules.TREND_MIN_SESSIONS) return Trend.NOT_ENOUGH
        val latest = list.last().topKg ?: return Trend.NOT_ENOUGH
        val before = list.dropLast(1).takeLast(StrengthRules.TREND_WINDOW).mapNotNull { it.topKg }.sorted()
        if (before.isEmpty()) return Trend.NOT_ENOUGH
        val mid = before.size / 2
        val median = if (before.size % 2 == 1) before[mid] else (before[mid - 1] + before[mid]) / 2.0
        return when {
            latest > median -> Trend.UP
            latest < median -> Trend.DOWN
            else -> Trend.FLAT
        }
    }

    companion object {
        const val WEEK_HOLD_PREFIX = "HOLD_WEEK"

        fun key(category: String, name: String?) = if (name == null) category else "$category.$name"

        /** Half up to 0.25 kg. */
        fun roundToQuarter(kg: Double): Double = Math.floor(kg / StrengthRules.ROUND_TO_KG + 0.5) * StrengthRules.ROUND_TO_KG
    }
}
