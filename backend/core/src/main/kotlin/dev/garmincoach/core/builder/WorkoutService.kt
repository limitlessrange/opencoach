package dev.garmincoach.core.builder

import dev.garmincoach.core.bodycoach.ExerciseLibrary
import dev.garmincoach.core.model.UserId
import dev.garmincoach.core.planner.CoachProfile
import dev.garmincoach.core.planner.FixedSession
import dev.garmincoach.core.planner.Guardrails
import dev.garmincoach.core.planner.Intensity
import dev.garmincoach.core.planner.InvalidProfileException
import dev.garmincoach.core.planner.OpenSpot
import dev.garmincoach.core.planner.PlannedKind
import dev.garmincoach.core.planner.PlannerSignalSource
import dev.garmincoach.core.port.CoachProfileRepository
import dev.garmincoach.core.port.FocusRepository
import dev.garmincoach.core.port.TransactionRunner
import dev.garmincoach.core.port.WorkoutRepository
import java.time.Clock
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

/** The workout (or, with [focus], the focus) a call named does not exist (or is another user's): 404, or a FAILED card. */
class WorkoutMissingException(val focus: Boolean = false) : RuntimeException("No such workout or focus")

/** A step as the person's page shows it: the stored step plus what the library adds (ADR 0026 section 5). */
data class StepView(val step: WorkoutStep, val photos: Int, val instructions: List<String>, val loadsSpot: String? = null)

/** Where a workout is scheduled: the weekdays and start times of the fixed sessions that point to it. */
data class ScheduledSlot(val weekday: DayOfWeek, val start: LocalTime)

data class WorkoutView(val workout: Workout, val steps: List<StepView>, val focus: Focus?, val schedule: List<ScheduledSlot>)

/**
 * The person's workouts and focuses (ADR 0026 sections 2, 3 and 5): the reads and edits of the REST endpoints, and what a coach
 * card does when it is tapped. Every edit goes through the one [WorkoutValidator]. A call that changes a workout also keeps the
 * fixed sessions that point to it in step (name, length, kind), and a delete removes the link, so the planner never sees a stale
 * session (ADR 0026 section 4).
 *
 * Lock order of everything that writes here: the workout row first, then the profile row.
 */
@Suppress("LongParameterList", "TooManyFunctions")
class WorkoutService(
    private val workouts: WorkoutRepository,
    private val focuses: FocusRepository,
    private val profiles: CoachProfileRepository,
    private val validator: WorkoutValidator,
    private val library: ExerciseLibrary,
    private val signals: PlannerSignalSource,
    private val transactions: TransactionRunner,
    private val clock: Clock,
    private val zone: ZoneId,
) {
    private fun today(): LocalDate = clock.instant().atZone(zone).toLocalDate()

    // ------------------------------------------------------------------------------------------------ reads

    fun list(userId: UserId, language: String? = null): List<WorkoutView> {
        val schedule = profiles.find(userId)?.fixedSessions.orEmpty()
        val focusById = focuses.list(userId).associateBy { it.id }
        val all = workouts.list(userId)
        val spots = if (all.isEmpty()) emptyList() else signals.signals(userId).spots
        return all.map { view(it, language ?: languageOf(userId), focusById[it.focusId], schedule, spots) }
    }

    /** Null when there is no such workout (or it is another user's). */
    fun get(userId: UserId, id: Long, language: String? = null): WorkoutView? {
        val workout = workouts.find(userId, id) ?: return null
        return view(
            workout, language ?: languageOf(userId), workout.focusId?.let { focuses.find(userId, it) }, profiles.find(userId)?.fixedSessions.orEmpty(),
            signals.signals(userId).spots,
        )
    }

    /** The person's own workout, plain (no photos, no body signals); null when there is none. */
    fun find(userId: UserId, id: Long): Workout? = workouts.find(userId, id)

    private fun languageOf(userId: UserId): String = profiles.find(userId)?.language ?: "nl"

    /** [spots] are the open body spots now: a step that loads one is marked with the part's word (ruling B13). */
    private fun view(w: Workout, language: String, focus: Focus?, sessions: List<FixedSession>, spots: List<OpenSpot>) = WorkoutView(
        w,
        w.steps.map { s ->
            val e = s.exerciseId?.let(library::find)
            StepView(
                s, e?.photos ?: 0, e?.let { if (language == "en") it.instructionsEn else it.instructionsNl }.orEmpty(),
                validator.loadedPart(s, spots)?.let { BodyPartWords.word(it, language) },
            )
        },
        focus,
        sessions.filter { it.workoutId == w.id }.map { ScheduledSlot(it.weekday, it.start) },
    )

    // ------------------------------------------------------------------------------------------------ the person's edits

    /**
     * ADR 0026 section 5 PATCH: only the fields given change; [steps] is the whole array. Steps already in the workout are not
     * judged against the body spots again (the person may still remove or reorder them).
     * @throws InvalidWorkoutException, WorkoutMissingException
     */
    fun edit(userId: UserId, id: Long, name: String?, minutes: Int?, steps: List<WorkoutStep>?, language: String? = null): WorkoutView = transactions.run {
        val current = workouts.lock(userId, id) ?: throw WorkoutMissingException()
        val next = applyChange(userId, current, name, minutes, steps)
        workouts.update(userId, next)
        relink(userId, next)
        checkNotNull(get(userId, id, language)) { "the workout vanished inside its own transaction" }
    }

    /** Deletes the workout; the fixed sessions that point to it keep their time but lose the link. False when there is none. */
    fun delete(userId: UserId, id: Long): Boolean = transactions.run {
        if (workouts.lock(userId, id) == null) return@run false
        unlink(userId, id)
        workouts.delete(userId, id)
    }

    fun focusList(userId: UserId): List<Focus> = focuses.list(userId)

    /** @throws WorkoutMissingException when there is no such focus or it is closed. */
    fun closeFocus(userId: UserId, id: Long, outcome: String?): Focus = closeChecked(userId, id, outcome) ?: throw WorkoutMissingException(focus = true)

    /** The REST close: like [closeFocus], but a focus that is closed already is answered as it is (a second tap or tab is harmless). */
    fun closeOrGet(userId: UserId, id: Long, outcome: String?): Focus =
        closeChecked(userId, id, outcome) ?: focuses.find(userId, id)?.takeIf { it.status == FocusStatus.CLOSED } ?: throw WorkoutMissingException(focus = true)

    private fun closeChecked(userId: UserId, id: Long, outcome: String?): Focus? {
        val text = outcome?.trim()?.takeIf { it.isNotEmpty() }
        if (text != null && text.length > BuilderLimits.OUTCOME_MAX) throw InvalidWorkoutException(WorkoutIssue("outcome", WorkoutIssue.Reason.LIMIT))
        return focuses.close(userId, id, text, clock.instant())
    }

    // ------------------------------------------------------------------------------------------------ what a tap does

    /** WORKOUT_NEW: validated again as the body is now. [focusId] is the focus it serves (checked to be the user's own). */
    fun create(userId: UserId, name: String, kind: WorkoutKind, minutes: Int, steps: List<WorkoutStep>, focusId: Long?): Workout {
        val checked = validator.validate(name, minutes, steps, signals.signals(userId).spots)
        val focus = focusId?.let { focuses.find(userId, it) }
        val now = clock.instant()
        return workouts.insert(userId, Workout(0, name, kind, minutes, focus?.id, checked, now, now))
    }

    /** WORKOUT_CHANGE: replaces the fields given. @throws InvalidWorkoutException, WorkoutMissingException */
    fun change(userId: UserId, id: Long, name: String?, minutes: Int?, steps: List<WorkoutStep>?) {
        val current = workouts.lock(userId, id) ?: throw WorkoutMissingException()
        val next = applyChange(userId, current, name, minutes, steps)
        workouts.update(userId, next)
        relink(userId, next)
    }

    /**
     * WORKOUT_SCHEDULE: the workout's fixed sessions become one per weekday in [weekdays] (an earlier schedule of the same
     * workout is replaced), with the workout's name, kind and length as they are now.
     * @throws WorkoutMissingException, InvalidProfileException when the week no longer has room for them
     */
    fun schedule(userId: UserId, id: Long, weekdays: List<DayOfWeek>, start: LocalTime, intensity: Intensity) {
        val w = workouts.lock(userId, id) ?: throw WorkoutMissingException()
        val stored = profiles.find(userId)
        val base = stored ?: CoachProfile()
        val sessions = base.fixedSessions.filter { it.workoutId != id } + weekdays.distinct().map { sessionOf(w, it, start, intensity) }
        write(userId, stored, base.copy(fixedSessions = sessions).validated(), setOf(FIXED_SESSIONS))
    }

    /** FOCUS: stores the focus; the review date never lies in the past. */
    fun setFocus(userId: UserId, topic: String, conclusion: String, reviewOn: LocalDate, actionId: Long?): Focus =
        focuses.insert(userId, Focus(0, topic, conclusion, FocusStatus.ACTIVE, maxOf(reviewOn, today()), clock.instant()), actionId)

    // ------------------------------------------------------------------------------------------------ the fixed sessions follow

    private fun applyChange(userId: UserId, current: Workout, name: String?, minutes: Int?, steps: List<WorkoutStep>?): Workout {
        val next = current.copy(
            name = name ?: current.name,
            minutes = minutes ?: current.minutes,
            steps = steps ?: current.steps,
            updatedAt = clock.instant(),
        )
        // The body is only asked when steps change: a rename or a new length does not load any body part.
        val spots = if (steps == null) emptyList() else signals.signals(userId).spots
        val checked = validator.validate(next.name, next.minutes, next.steps, spots, existing = current.steps)
        return next.copy(steps = checked)
    }

    private fun sessionOf(w: Workout, weekday: DayOfWeek, start: LocalTime, intensity: Intensity) =
        FixedSession(weekday, start, w.minutes, plannedKind(w.kind), intensity, w.name, w.id)

    /** The sessions that point to [w] take its name, length and kind. A length the planner cannot place is [InvalidProfileException]. */
    private fun relink(userId: UserId, w: Workout) {
        val stored = profiles.find(userId) ?: return
        if (stored.fixedSessions.none { it.workoutId == w.id }) return
        val sessions = stored.fixedSessions.map { if (it.workoutId == w.id) it.copy(minutes = w.minutes, kind = plannedKind(w.kind), title = w.name) else it }
        if (sessions == stored.fixedSessions) return
        try {
            write(userId, stored, stored.copy(fixedSessions = sessions).validated(), setOf(FIXED_SESSIONS))
        } catch (_: InvalidProfileException) {
            throw InvalidWorkoutException(WorkoutIssue("minutes", WorkoutIssue.Reason.LIMIT))
        }
    }

    private fun unlink(userId: UserId, id: Long) {
        val stored = profiles.find(userId) ?: return
        if (stored.fixedSessions.none { it.workoutId == id }) return
        write(userId, stored, stored.copy(fixedSessions = stored.fixedSessions.map { if (it.workoutId == id) it.copy(workoutId = null) else it }), setOf(FIXED_SESSIONS))
    }

    private fun write(userId: UserId, stored: CoachProfile?, updated: CoachProfile, fields: Set<String>) {
        val now: Instant = clock.instant()
        if (stored == null) profiles.save(userId, updated, now) else profiles.patch(userId, updated, fields, now)
    }

    companion object {
        private const val FIXED_SESSIONS = "fixedSessions"

        /** The planner kind of a workout: plyometrics count as strength training on the watch; a mixed workout never auto-matches (manual DONE). */
        fun plannedKind(kind: WorkoutKind): PlannedKind = when (kind) {
            WorkoutKind.STRENGTH, WorkoutKind.PLYOMETRIC -> PlannedKind.STRENGTH
            WorkoutKind.MOBILITY -> PlannedKind.MOBILITY
            WorkoutKind.RUN -> PlannedKind.RUN
            WorkoutKind.MIXED -> PlannedKind.OTHER
        }

        /** Whether a session of [kind] and this length may be scheduled (the profile's rule, ADR 0021 section 5 as amended by ADR 0022 F22.4: 300 minutes for a run). */
        fun schedulable(kind: PlannedKind, minutes: Int): Boolean = minutes in Guardrails.MIN_MINUTES..CoachProfile.maxMinutes(kind)
    }
}
