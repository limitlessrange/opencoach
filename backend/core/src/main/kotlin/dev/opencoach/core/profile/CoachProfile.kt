package dev.opencoach.core.profile

import dev.opencoach.core.food.FixedMeal
import dev.opencoach.core.food.FixedMeals
import dev.opencoach.core.plan.Intensity
import dev.opencoach.core.plan.MealSlot
import dev.opencoach.core.plan.PlannedKind
import dev.opencoach.core.plan.PlannedMinutes
import dev.opencoach.core.weight.WeightDirection
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime

/** A session the user does every week at a fixed time (ADR 0021 section 5, guardrail G8). */
data class FixedSession(
    val weekday: DayOfWeek,
    val start: LocalTime,
    val minutes: Int,
    val kind: PlannedKind,
    val intensity: Intensity,
    val title: String,
    /** ADR 0026 section 4: the person's own workout (`workout_template`) this session plans; null for a plain session. */
    val workoutId: Long? = null,
)

/** [field] names the part of the profile that is wrong when it is known (ADR 0022 F15.2: `fixedMeals`); never a value. */
class InvalidProfileException(message: String, val field: String? = null) : RuntimeException(message)

/** `coach_profile` (ADR 0021 section 5, R5, R17): one per user. [enabled] is the section 0 opt-in. */
data class CoachProfile(
    val enabled: Boolean = false,
    val intakeDone: Boolean = false,
    val goalText: String = "",
    val weightGoalKg: Double? = null,
    val weightGoalDate: LocalDate? = null,
    val sessionsPerWeek: Int? = null,
    val fixedSessions: List<FixedSession> = emptyList(),
    val earliest: LocalTime = DEFAULT_EARLIEST,
    val latestEnd: LocalTime = DEFAULT_LATEST_END,
    val bufferMinutes: Int = DEFAULT_BUFFER,
    val mealSlots: List<MealSlot> = listOf(MealSlot.DINNER),
    val dislikes: String = "",
    val notes: String = "",
    val language: String = "nl",
    /** ADR 0022 section 5 and F23: kg per week, a magnitude; one of [WeightDirection.paces] of [weightDirection] (0 when it is null). */
    val weightPaceKgPerWeek: Double = DEFAULT_PACE,
    /** ADR 0022 F23: lose, maintain or gain; null = not chosen (computed as HOLD). */
    val weightDirection: WeightDirection? = null,
    /** Read-only here (ADR 0021 R15.4). */
    val setupDismissedAt: Instant? = null,
    /** ADR 0022 F15: meals eaten the same way on set weekdays. Changed by the settings form, the Eten page and the coach's FIXED_MEAL card. */
    val fixedMeals: List<FixedMeal> = emptyList(),
    /**
     * ADR 0022 F22: the person turned on the carb guide (a daily carb number that follows their training, fuelling advice around
     * long sessions, and the long-day kcal change of S2). Off by default; changed by the settings form and the coach's PROFILE card.
     */
    val carbGuide: Boolean = false,
    /**
     * ADR 0022 F25: the weekdays on which the person plans to weigh; empty = no plan. Week shows them (`weighIn`), T2 reminds on
     * them (ADR 0031 A6). Changed by the settings form and the coach's PROFILE card; usable with the coach off.
     */
    val weighDays: Set<DayOfWeek> = emptySet(),
) {
    /** @throws InvalidProfileException when a value is out of range. The message is fixed text. */
    fun validated(): CoachProfile {
        fun check(ok: Boolean) { if (!ok) throw InvalidProfileException("The profile has a value that is out of range") }
        check(earliest < latestEnd)
        check(bufferMinutes in 0..MAX_BUFFER)
        check(sessionsPerWeek == null || sessionsPerWeek in 0..14)
        check(weightGoalKg == null || weightGoalKg in 30.0..300.0)
        check(goalText.length <= MAX_SHORT_TEXT && dislikes.length <= MAX_SHORT_TEXT && notes.length <= MAX_NOTES)
        check(language in LANGUAGES)
        if (!WeightDirection.valid(weightDirection, weightPaceKgPerWeek)) {
            throw InvalidProfileException("The weight direction and pace do not go together", "weightPace")
        }
        check(mealSlots.size == mealSlots.distinct().size)
        if (!FixedMeals.validate(fixedMeals)) throw InvalidProfileException("The fixed meals have a value that is out of range", "fixedMeals")
        check(fixedSessions.size <= MAX_FIXED)
        check(fixedSessions.groupBy { it.weekday }.values.all { it.size <= 2 })
        // At least one weekday stays free, so that G6 can always be met.
        check(fixedSessions.map { it.weekday }.distinct().size <= 6)
        check(
            fixedSessions.all {
                it.minutes in PlannedMinutes.MIN..maxMinutes(it.kind) && it.intensity != Intensity.REST && it.title.length <= MAX_TITLE
            },
        )
        // Two sessions of one weekday may not overlap (ADR 0021 R24): they could not both be planned as given.
        check(
            fixedSessions.groupBy { it.weekday }.values.all { day ->
                day.size < 2 || day.sortedBy { it.start }.zipWithNext().all { (a, b) -> a.start.plusMinutes(a.minutes.toLong()) <= b.start && a.start < a.start.plusMinutes(a.minutes.toLong()) }
            },
        )
        return this
    }

    /** This profile with the chat-whitelisted [fields] taken from [other] (ADR 0021 R29.1); `enabled` and `language` are never taken. */
    fun withFieldsOf(other: CoachProfile, fields: Set<String>): CoachProfile = copy(
        goalText = if ("goalText" in fields) other.goalText else goalText,
        weightGoalKg = if ("weightGoalKg" in fields) other.weightGoalKg else weightGoalKg,
        weightGoalDate = if ("weightGoalDate" in fields) other.weightGoalDate else weightGoalDate,
        sessionsPerWeek = if ("sessionsPerWeek" in fields) other.sessionsPerWeek else sessionsPerWeek,
        fixedSessions = if ("fixedSessions" in fields) other.fixedSessions else fixedSessions,
        earliest = if ("earliest" in fields) other.earliest else earliest,
        latestEnd = if ("latestEnd" in fields) other.latestEnd else latestEnd,
        bufferMinutes = if ("bufferMinutes" in fields) other.bufferMinutes else bufferMinutes,
        mealSlots = if ("mealSlots" in fields) other.mealSlots else mealSlots,
        dislikes = if ("dislikes" in fields) other.dislikes else dislikes,
        notes = if ("notes" in fields) other.notes else notes,
        intakeDone = if ("intakeDone" in fields) other.intakeDone else intakeDone,
        // A direction change may move the pace with it (F23), so the two travel together.
        weightPaceKgPerWeek = if ("weightPaceKgPerWeek" in fields || "weightDirection" in fields) other.weightPaceKgPerWeek else weightPaceKgPerWeek,
        weightDirection = if ("weightDirection" in fields) other.weightDirection else weightDirection,
        fixedMeals = if ("fixedMeals" in fields) other.fixedMeals else fixedMeals,
        carbGuide = if ("carbGuide" in fields) other.carbGuide else carbGuide,
        weighDays = if ("weighDays" in fields) other.weighDays else weighDays,
    )

    /** This profile with [direction] chosen: the pace stays when it is allowed for it, else it becomes that direction's default (LOSE 0.5, GAIN 0.25, HOLD 0). */
    fun withDirection(direction: WeightDirection?): CoachProfile {
        val pace = if (WeightDirection.valid(direction, weightPaceKgPerWeek)) weightPaceKgPerWeek else direction?.defaultPace ?: 0.0
        return copy(weightDirection = direction, weightPaceKgPerWeek = pace)
    }

    /**
     * An older client sends a pace and no direction (F23): 0 means HOLD; a pace above 0 keeps the stored LOSE or GAIN when the pace is
     * allowed for it, else it is LOSE (the only meaning an older client knew). A pace equal to the stored one changes nothing (an older client
     * that saves the form again must not turn "not chosen" into HOLD).
     */
    fun withPaceOfOldClient(pace: Double): CoachProfile {
        if (pace == weightPaceKgPerWeek && WeightDirection.valid(weightDirection, pace)) return this
        val direction = when {
            pace == 0.0 -> WeightDirection.HOLD
            weightDirection != null && weightDirection != WeightDirection.HOLD && pace in weightDirection.paces -> weightDirection
            else -> WeightDirection.LOSE
        }
        return copy(weightDirection = direction, weightPaceKgPerWeek = pace)
    }

    companion object {
        /** Longest fixed session or one-off (ADR 0022 F22.4, amends ADR 0021): 300 minutes for RUN, CYCLING, SWIM and WALK, else [PlannedMinutes.MAX]. Model-placed workouts stay at 120 (G9). */
        const val MAX_ENDURANCE_MINUTES = 300
        private val ENDURANCE = setOf(PlannedKind.RUN, PlannedKind.CYCLING, PlannedKind.SWIM, PlannedKind.WALK)

        fun maxMinutes(kind: PlannedKind): Int = if (kind in ENDURANCE) MAX_ENDURANCE_MINUTES else PlannedMinutes.MAX

        val DEFAULT_EARLIEST: LocalTime = LocalTime.of(6, 30)
        val DEFAULT_LATEST_END: LocalTime = LocalTime.of(21, 30)
        const val DEFAULT_BUFFER = 30
        const val MAX_BUFFER = 240
        const val MAX_FIXED = 14
        const val MAX_TITLE = 80
        const val MAX_SHORT_TEXT = 500
        const val MAX_NOTES = 2000
        val LANGUAGES = setOf("nl", "en")
        /** F23: a new person starts with the direction not chosen, so the pace is 0 (no deficit assumed). */
        const val DEFAULT_PACE = 0.0

        /** Every pace any direction allows. */
        val PACES = setOf(0.0, 0.25, 0.5, 0.75)
    }
}
