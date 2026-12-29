package dev.opencoach.core.strength

import dev.opencoach.core.body.Spot
import dev.opencoach.core.model.BodyPart
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

/** Outcome of the strength decode of one stored FIT file (`activity.strength_status`, ADR 0015 section 2). */
enum class StrengthStatus { PENDING, DONE, NONE, FAILED }

/** One `workout_step` of the Garmin workout that was run; [category] and [exerciseName] are SDK enum names. */
data class StrengthStep(
    val index: Int,
    val durationType: String?,
    val targetReps: Int?,
    val category: String?,
    val exerciseName: String?,
    val weightKg: Double?,
    val rounds: Int,
)

/** One ACTIVE set of a session. */
data class StrengthSet(
    val seq: Int,
    val startTime: Instant?,
    val category: String?,
    val exerciseName: String?,
    val reps: Int?,
    val weightKg: Double?,
    val durationSeconds: Double?,
    val stepIndex: Int?,
)

/** What the FIT file of one activity says: the Garmin workout (name + steps) and the sets that were done. */
data class StrengthSession(val workoutName: String?, val steps: List<StrengthStep>, val sets: List<StrengthSet>) {
    /**
     * ADR 0048 R9: a session is strength when it has a set or a step with an exercise category. A run with intervals has steps
     * without any category and no sets: it is no strength session.
     */
    val isStrength: Boolean get() = sets.isNotEmpty() || steps.any { it.category != null }
}

/** A stored session with the moment it started; [date] is the calendar date in the sync zone. */
data class StrengthActivity(
    val activityId: Long,
    val startTimeLocal: LocalDateTime?,
    val startTime: Instant?,
    val session: StrengthSession,
) {
    fun date(zone: ZoneId): LocalDate? = startTimeLocal?.toLocalDate() ?: startTime?.atZone(zone)?.toLocalDate()
}

/** A user's own rep range / sets / step for one exercise (`strength_exercise_setting`). */
data class ExerciseSettingValues(val repLow: Int, val repHigh: Int, val sets: Int, val stepKg: Double)

enum class SettingsSource { SAVED, WORKOUT, DEFAULT }

data class ExerciseSettings(val repLow: Int, val repHigh: Int, val sets: Int, val stepKg: Double, val source: SettingsSource)

enum class AdviceKind { UPDATE_WORKOUT, ADD_WEIGHT, HOLD }
enum class AdviceReason { TARGET_REACHED, LIFTED_HEAVIER, PART_PAIN, PART_SORE, WEEK_CAREFUL }
enum class Trend { UP, FLAT, DOWN, NOT_ENOUGH }
enum class AdviceDecision { DONE, DISMISSED }

data class AdviceEvidence(val sets: Int, val repsPerSet: List<Int>, val weightKg: Double, val repHigh: Int)

data class Advice(
    val id: String,
    val kind: AdviceKind,
    val reason: AdviceReason,
    val exerciseKey: String,
    val category: String,
    val exerciseName: String?,
    val workoutName: String?,
    val sessionDate: LocalDate,
    val activityId: Long,
    val fromKg: Double,
    val toKg: Double,
    val evidence: AdviceEvidence,
    /** ADR 0016: the spot that holds this exercise back; set exactly for [AdviceKind.HOLD]. */
    val part: BodyPart? = null,
)

data class ExerciseSummary(
    val exerciseKey: String,
    val category: String,
    val exerciseName: String?,
    val sessions: Int,
    val lastDate: LocalDate,
    val topKg: Double?,
    val plannedKg: Double?,
    val nextKg: Double?,
    val trend: Trend,
    val openAdvice: Boolean,
    /** ADR 0015 K15: the person pinned it. */
    val pinned: Boolean = false,
    /** ADR 0015 K14: the latest session's estimated max (information only); null when no set qualifies. */
    val e1rmKg: Double? = null,
    /** ADR 0015 K16: the best set of the last 5 sessions over all stored sessions, oldest first; filled only for pinned exercises. */
    val recent: List<RecentSet> = emptyList(),
)

/** ADR 0015 K14/K16: the best set of one session; [kg] is null for bodyweight, [e1rmKg] null when the set has no estimate. */
data class RecentSet(val date: LocalDate, val activityId: Long, val kg: Double?, val reps: Int, val e1rmKg: Double?)

/** A pinned exercise key in pin order (ADR 0015 K15). */
data class Pin(val exerciseKey: String, val pinnedAt: Instant)

/** ADR 0015 (2026-12-26): a suggestion that is still a candidate and that the person marked done or dismissed. */
data class DecidedAdvice(val advice: Advice, val decision: AdviceDecision)

/** [decided] is in the order of the candidates, at most [StrengthService.MAX_DECIDED]. */
data class StrengthOverview(val advice: List<Advice>, val exercises: List<ExerciseSummary>, val decided: List<DecidedAdvice>)

data class ExerciseSession(
    val date: LocalDate,
    val activityId: Long,
    val workoutName: String?,
    val topKg: Double?,
    val plannedKg: Double?,
    val volumeKg: Double,
    val sets: Int,
    val reps: Int,
    val repsPerSet: List<Int>,
    val targetReached: Boolean,
    /** ADR 0015 K14: the highest estimated max among this session's sets; null when none qualifies. */
    val e1rmKg: Double? = null,
)

data class ExerciseDetail(
    val exerciseKey: String,
    val category: String,
    val exerciseName: String?,
    val from: LocalDate,
    val to: LocalDate,
    val settings: ExerciseSettings,
    val sessions: List<ExerciseSession>,
    val advice: List<Advice>,
    val pinned: Boolean = false,
)

/** The exercise key has no stored session. Fixed text: the key is never echoed. */
class UnknownExerciseException : RuntimeException("No such exercise")

/** The user already pins the maximum number of exercises (ADR 0015 K15). Fixed text. */
class PinLimitException : RuntimeException("At most 5 exercises can be pinned")

/** The advice id is not (or no longer) advice. Fixed text: the id is never echoed. */
class NoAdviceException : RuntimeException("No advice with that id")

/** A setting outside the ADR 0015 section 5 bounds. Fixed texts. */
class InvalidSettingsException(message: String) : RuntimeException(message)

/** ADR 0016 Hold back: the worst open spot that holds weight for an exercise (key, category), null when none. */
fun interface HoldRule {
    fun holdFor(key: String, category: String, spots: List<Spot>): Spot?
}
