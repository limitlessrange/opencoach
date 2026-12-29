package dev.opencoach.core.strength

import dev.opencoach.core.model.UserId
import dev.opencoach.core.fitness.WeekVerdict
import dev.opencoach.core.body.port.BodyLogQueries
import dev.opencoach.core.strength.port.StrengthAdviceStateRepository
import dev.opencoach.core.strength.port.StrengthPinRepository
import dev.opencoach.core.strength.port.StrengthQueries
import dev.opencoach.core.strength.port.StrengthSettingsRepository
import dev.opencoach.core.body.HealingRules
import dev.opencoach.core.body.Spot
import java.time.Clock
import java.time.LocalDate
import java.time.ZoneId

/** ADR 0015 section 5: the strength coach use cases. The clock is read once per call; dates are in [zone]. */
class StrengthService(
    private val queries: StrengthQueries,
    private val settings: StrengthSettingsRepository,
    private val states: StrengthAdviceStateRepository,
    private val bodyLog: BodyLogQueries,
    private val holds: HoldRule,
    private val clock: Clock,
    private val zone: ZoneId,
    /** ADR 0015 K15: the exercises pinned on Kracht. */
    private val pins: StrengthPinRepository,
    /** ADR 0020: the effective weekly verdict at a date (the app wires the week verdict service); no verdict by default. */
    private val effectiveWeek: (UserId, LocalDate) -> WeekVerdict? = { _, _ -> null },
) {
    private val coach = StrengthCoach(zone)

    /** What the pain-aware coach (ADR 0016) needs from the strength side, from ONE read of the sessions. */
    class CoachInput(val held: List<Advice>, val keysToday: Set<String>)

    /** Spot (PART_*) HOLD advice still open (a WEEK_CAREFUL hold has no part) and the Garmin keys of today's sets. [spots] are the caller's (ADR 0014 S13 order). */
    fun coachInput(userId: UserId, today: LocalDate, spots: List<Spot>): CoachInput {
        val activities = queries.activities(userId)
        val analysis = analyse(userId, today, states.all(userId), spots, activities, weekWatch = false) // only PART_* holds are used here
        val keys = activities.filter { it.date(zone) == today }
            .flatMap { it.session.sets }
            .mapNotNull { set -> set.category?.takeIf(StrengthRules::progresses)?.let { StrengthCoach.key(it, set.exerciseName) } }
            .toSet()
        return CoachInput(analysis.candidates.filter { it.kind == AdviceKind.HOLD && it.part != null && analysis.isOpen(it.id) }, keys)
    }

    private fun spots(userId: UserId, today: LocalDate): List<Spot> = HealingRules.spots(bodyLog.all(userId), today)

    fun overview(userId: UserId): StrengthOverview = overview(userId, clock.instant().atZone(zone).toLocalDate())

    /** @throws UnknownExerciseException when no session of [key] is stored. */
    fun exercise(userId: UserId, key: String, days: Int): ExerciseDetail {
        val today = clock.instant().atZone(zone).toLocalDate()
        return detail(analyse(userId, today, states.all(userId)), key, days, today, pins.pins(userId))
    }

    /** Validates first (400 before 404), then saves; [days] is the default range of the response. */
    fun saveSettings(userId: UserId, key: String, values: ExerciseSettingValues, days: Int): ExerciseDetail {
        validate(values)
        val now = clock.instant()
        val today = now.atZone(zone).toLocalDate()
        if (!hasExercise(userId, today, key)) throw UnknownExerciseException()
        settings.save(userId, key, values, now)
        return detail(analyse(userId, today, states.all(userId)), key, days, today, pins.pins(userId))
    }

    fun deleteSettings(userId: UserId, key: String, days: Int): ExerciseDetail {
        val today = clock.instant().atZone(zone).toLocalDate()
        if (!hasExercise(userId, today, key)) throw UnknownExerciseException()
        settings.delete(userId, key)
        return detail(analyse(userId, today, states.all(userId)), key, days, today, pins.pins(userId))
    }

    /**
     * ADR 0015 K15: pins [key] (idempotent: a key that is pinned keeps its place). At most [StrengthRules.MAX_PINS] pins per user.
     * Only visible pins count toward the limit (K19): a stored pin whose exercise has no session any more takes no place.
     * @throws UnknownExerciseException when no session of [key] is stored; PinLimitException for the sixth visible pin.
     */
    fun pin(userId: UserId, key: String, days: Int): ExerciseDetail {
        val now = clock.instant()
        val today = now.atZone(zone).toLocalDate()
        val analysis = analyse(userId, today, states.all(userId))
        if (!analysis.hasExercise(key)) throw UnknownExerciseException()
        val existing = pins.pins(userId)
        if (existing.none { it.exerciseKey == key }) {
            if (existing.count { analysis.hasExercise(it.exerciseKey) } >= StrengthRules.MAX_PINS) throw PinLimitException()
            pins.pin(userId, key, now)
            return detail(analysis, key, days, today, existing + Pin(key, now))
        }
        return detail(analysis, key, days, today, existing)
    }

    /**
     * ADR 0015 K15, K19: unpins [key]; idempotent (also when it was not pinned). A stored pin is removed whether or not its exercise
     * still has sessions (then the answer is an empty exercise page). @throws UnknownExerciseException when [key] is not pinned and has no session.
     */
    fun unpin(userId: UserId, key: String, days: Int): ExerciseDetail {
        val today = clock.instant().atZone(zone).toLocalDate()
        val analysis = analyse(userId, today, states.all(userId))
        val stored = pins.pins(userId).any { it.exerciseKey == key }
        if (!analysis.hasExercise(key) && !stored) throw UnknownExerciseException()
        pins.unpin(userId, key)
        if (!analysis.hasExercise(key)) {
            return ExerciseDetail(
                key, key.substringBefore('.'), null, today.minusDays(days - 1L), today,
                ExerciseSettings(
                    StrengthRules.DEFAULT_REP_LOW, StrengthRules.DEFAULT_REP_HIGH, StrengthRules.DEFAULT_SETS,
                    StrengthRules.DEFAULT_STEP_KG, SettingsSource.DEFAULT,
                ),
                emptyList(), emptyList(), pinned = false,
            )
        }
        return detail(analysis, key, days, today, pins.pins(userId))
    }

    /** Idempotent, the latest call wins. One clock read for the check and the overview (K12). */
    fun decide(userId: UserId, adviceId: String, decision: AdviceDecision): StrengthOverview {
        val now = clock.instant()
        val today = now.atZone(zone).toLocalDate()
        val weekWatch = weekWatch(userId, today) // evaluated once for the check and the overview
        if (analyse(userId, today, states.all(userId), weekWatch = weekWatch).candidates.none { it.id == adviceId }) throw NoAdviceException()
        states.save(userId, adviceId, decision, now)
        return overview(userId, today, weekWatch)
    }

    /** Undo: no state is still fine. */
    fun undo(userId: UserId, adviceId: String): StrengthOverview {
        states.delete(userId, adviceId)
        return overview(userId)
    }

    private fun weekWatch(userId: UserId, today: LocalDate) = effectiveWeek(userId, today) == WeekVerdict.WATCH

    private fun overview(userId: UserId, today: LocalDate, weekWatch: Boolean = weekWatch(userId, today)): StrengthOverview {
        val decided = states.all(userId) // read once: the advice list and openAdvice agree
        val analysis = analyse(userId, today, decided, weekWatch = weekWatch)
        val putBack = analysis.candidates.mapNotNull { advice -> decided[advice.id]?.let { DecidedAdvice(advice, it) } }.take(MAX_DECIDED)
        return StrengthOverview(open(analysis, decided), arranged(analysis, pins.pins(userId)), putBack)
    }

    /**
     * ADR 0015 K16: the pinned exercises first in pin order (each with its `recent`), then the rest as the analysis ordered them. A pin
     * whose exercise has no session any more is kept but not shown; a key never appears twice.
     */
    private fun arranged(analysis: StrengthCoach.Analysis, pinned: List<Pin>): List<ExerciseSummary> {
        val byKey = analysis.exercises.associateBy { it.exerciseKey }
        val first = pinned.mapNotNull { p -> byKey[p.exerciseKey]?.copy(pinned = true, recent = analysis.recentOf(p.exerciseKey)) }.distinctBy { it.exerciseKey }
        val taken = first.map { it.exerciseKey }.toSet()
        return first + analysis.exercises.filter { it.exerciseKey !in taken }
    }

    private fun hasExercise(userId: UserId, today: LocalDate, key: String) = analyse(userId, today, emptyMap(), emptyList(), weekWatch = false).hasExercise(key)

    private fun analyse(
        userId: UserId,
        today: LocalDate,
        decided: Map<String, AdviceDecision>,
        spots: List<Spot> = spots(userId, today),
        activities: List<StrengthActivity> = queries.activities(userId),
        weekWatch: Boolean = weekWatch(userId, today),
    ): StrengthCoach.Analysis =
        coach.analyse(
            activities, settings.all(userId), { it !in decided }, today,
            { key, category -> holds.holdFor(key, category, spots) },
            weekWatch = weekWatch,
        )

    private fun open(analysis: StrengthCoach.Analysis, decided: Map<String, AdviceDecision>): List<Advice> =
        analysis.candidates.filter { it.id !in decided }

    private fun detail(analysis: StrengthCoach.Analysis, key: String, days: Int, today: LocalDate, pinned: List<Pin>): ExerciseDetail {
        if (!analysis.hasExercise(key)) throw UnknownExerciseException()
        val from = today.minusDays(days - 1L)
        val latest = analysis.byKey.getValue(key).last()
        return ExerciseDetail(
            exerciseKey = key,
            category = latest.category,
            exerciseName = latest.exerciseName,
            from = from,
            to = today,
            settings = analysis.settingsOf(key),
            sessions = analysis.sessionsOf(key).filter { it.date >= from && it.date <= today },
            advice = analysis.candidates.filter { it.exerciseKey == key && analysis.isOpen(it.id) },
            pinned = pinned.any { it.exerciseKey == key },
        )
    }

    private fun validate(v: ExerciseSettingValues) {
        if (v.repLow !in 1..MAX_REPS || v.repHigh !in 1..MAX_REPS || v.repLow > v.repHigh) {
            throw InvalidSettingsException("repLow and repHigh must satisfy 1 <= repLow <= repHigh <= $MAX_REPS")
        }
        if (v.sets !in 1..MAX_SETS) throw InvalidSettingsException("sets must be between 1 and $MAX_SETS")
        val quarters = v.stepKg / STEP_KG
        if (v.stepKg.isNaN() || v.stepKg < MIN_STEP_KG || v.stepKg > MAX_STEP_KG || quarters != Math.rint(quarters)) {
            throw InvalidSettingsException("stepKg must be between $MIN_STEP_KG and $MAX_STEP_KG in steps of $STEP_KG")
        }
    }

    companion object {
        const val DEFAULT_DAYS = 182
        const val MAX_DECIDED = 10
        val ALLOWED_DAYS = listOf(90, 182, 365)
        private const val MAX_REPS = 50
        private const val MAX_SETS = 10
        private const val MIN_STEP_KG = 0.25
        private const val MAX_STEP_KG = 20.0
        private const val STEP_KG = 0.25
    }
}
