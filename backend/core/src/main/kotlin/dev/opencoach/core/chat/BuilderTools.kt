package dev.opencoach.core.chat

import dev.opencoach.core.bodycoach.ExerciseLibrary
import dev.opencoach.core.bodycoach.ExerciseRole
import dev.opencoach.core.bodycoach.LibraryExercise
import dev.opencoach.core.bodycoach.OpenSpot
import dev.opencoach.core.builder.BuilderLimits
import dev.opencoach.core.builder.Focus
import dev.opencoach.core.builder.FocusStatus
import dev.opencoach.core.builder.InvalidWorkoutException
import dev.opencoach.core.builder.StepDiff
import dev.opencoach.core.builder.Workout
import dev.opencoach.core.builder.WorkoutDose
import dev.opencoach.core.builder.WorkoutIssue
import dev.opencoach.core.builder.WorkoutJson
import dev.opencoach.core.builder.WorkoutKind
import dev.opencoach.core.builder.WorkoutService
import dev.opencoach.core.builder.WorkoutStep
import dev.opencoach.core.builder.WorkoutValidator
import dev.opencoach.core.builder.port.BuiltWorkoutQueries
import dev.opencoach.core.builder.port.FocusQueries
import dev.opencoach.core.coach.ActionPayload
import dev.opencoach.core.coach.FocusClosePayload
import dev.opencoach.core.coach.FocusPayload
import dev.opencoach.core.coach.OneOffSchedule
import dev.opencoach.core.coach.WorkoutChangePayload
import dev.opencoach.core.coach.WorkoutNewPayload
import dev.opencoach.core.coach.WorkoutSchedulePayload
import dev.opencoach.core.json.MiniJson
import dev.opencoach.core.model.UserId
import dev.opencoach.core.model.cleanLine
import dev.opencoach.core.plan.Intensity
import dev.opencoach.core.profile.CoachProfile
import dev.opencoach.core.profile.FixedSession
import dev.opencoach.core.profile.InvalidProfileException
import dev.opencoach.core.shared.ToolSpec
import java.math.BigDecimal
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime

/** What one builder tool answers the model with: the JSON and whether it is an error (the same shape as the chat's other tools). */
internal class BuilderOutcome(val json: Map<String, Any?>, val isError: Boolean)

/**
 * The tools of the workout builder (ADR 0026 sections 1 to 3), used by `ChatTools` for one turn: three reads
 * (`search_exercises`, `get_workouts`, `get_focus`) and five that PREPARE a card (`set_focus`, `propose_workout`,
 * `change_workout`, `schedule_workout`, `close_focus`). Nothing here writes: a card executes when the person taps it. Every value
 * the model sends is cleaned and checked now (by the one [WorkoutValidator]), so the person is never shown a card that would fail
 * for a reason the server already knows. Reads are done once per turn: no tool changes data while the turn runs.
 */
@Suppress("LongParameterList", "TooManyFunctions")
internal class BuilderTools(
    private val userId: UserId,
    private val workouts: BuiltWorkoutQueries,
    private val focuses: FocusQueries,
    private val validator: WorkoutValidator,
    private val library: ExerciseLibrary,
    private val spots: List<OpenSpot>,
    private val language: String,
    private val today: LocalDate,
    /** The profile as the turn would leave it (the schedule checks the fixed sessions against it). */
    private val profile: () -> CoachProfile,
    private val setProfile: (CoachProfile) -> Unit,
    /** False once the turn holds its maximum of cards (ADR 0025 A6), whatever kind they are. */
    private val roomForCard: () -> Boolean,
) {
    private val focusCards = mutableListOf<ActionPayload>()
    private val workoutCards = mutableListOf<ActionPayload>()
    private val closing = mutableSetOf<Long>()

    private val allWorkouts: List<Workout> by lazy { workouts.list(userId) }
    private val allFocus: List<Focus> by lazy { focuses.list(userId) }

    /** The cards of this turn: focus cards first, so that tapping in order lets a workout find its focus. */
    fun cards(): List<ActionPayload> = focusCards + workoutCards

    fun cardCount(): Int = focusCards.size + workoutCards.size

    fun handles(name: String): Boolean = name in NAMES

    fun run(name: String, args: Map<String, Any?>): BuilderOutcome = when (name) {
        SEARCH_EXERCISES -> ok(searchExercises(args))
        GET_WORKOUTS -> ok(getWorkouts())
        GET_FOCUS -> ok(getFocus())
        SET_FOCUS -> setFocus(args)
        PROPOSE_WORKOUT -> proposeWorkout(args)
        CHANGE_WORKOUT -> changeWorkout(args)
        SCHEDULE_WORKOUT -> scheduleWorkout(args)
        CLOSE_FOCUS -> closeFocus(args)
        else -> error("UNKNOWN_TOOL", "There is no tool with this name")
    }

    private fun ok(json: Map<String, Any?>) = BuilderOutcome(json, false)

    private fun error(code: String, message: String) = BuilderOutcome(mapOf("error" to code, "message" to message), true)

    // ------------------------------------------------------------------------------------------------ reads

    private fun searchExercises(args: Map<String, Any?>): Map<String, Any?> {
        val query = (args["query"] as? String).orEmpty().trim().lowercase()
        val role = (args["role"] as? String)?.trim()?.uppercase()?.let { ExerciseRole.valueOf(it) }
        val muscles = strings(args["muscles"]).map { it.lowercase() }
        val equipment = strings(args["equipment"]).map { it.lowercase() }
        val gentle = args["gentle"] as? Boolean
        val found = library.exercises.asSequence()
            .filter { role == null || it.role == role }
            .filter { gentle == null || it.gentle == gentle }
            .filter { query.isEmpty() || it.name.lowercase().contains(query) || it.id.lowercase().replace('_', ' ').contains(query) }
            .filter { muscles.isEmpty() || (it.primaryMuscles + it.secondaryMuscles).any { m -> m.lowercase() in muscles } }
            .filter { equipment.isEmpty() || (it.equipment ?: "none").lowercase() in equipment }
            .filter { !validator.blocked(it.id, spots) }
            .sortedWith(compareBy({ it.rank }, { it.name }))
            .take(MAX_SEARCH)
            .toList()
        return mapOf("exercises" to found.map(::exerciseJson))
    }

    private fun exerciseJson(e: LibraryExercise): Map<String, Any?> = linkedMapOf(
        "id" to e.id, "name" to e.name, "role" to e.role.name, "muscles" to e.primaryMuscles, "equipment" to e.equipment, "gentle" to e.gentle,
        "garmin" to e.garmin, "summary" to summary(e),
    )

    /** The first step of the instructions, in the person's language, cut to one line. */
    private fun summary(e: LibraryExercise): String {
        val first = (if (language == "en") e.instructionsEn else e.instructionsNl).firstOrNull().orEmpty()
        return if (first.length <= SUMMARY_MAX) first else first.take(SUMMARY_MAX - 1).trimEnd() + "…"
    }

    private fun getWorkouts(): Map<String, Any?> {
        val sessions = profile().fixedSessions
        return mapOf(
            "workouts" to allWorkouts.take(MAX_LISTED).map { w ->
                linkedMapOf(
                    "id" to w.id, "name" to w.name, "kind" to w.kind.name, "minutes" to w.minutes, "focusId" to w.focusId,
                    "steps" to w.steps.map { s -> WorkoutJson.toMap(s) + ("dose" to WorkoutDose.format(s, language)) },
                    "scheduled" to sessions.filter { it.workoutId == w.id }.map { mapOf("weekday" to it.weekday.name, "start" to it.start.toString()) },
                )
            },
        )
    }

    private fun getFocus(): Map<String, Any?> = mapOf(
        "focus" to allFocus.filter { it.status == FocusStatus.ACTIVE }.take(MAX_LISTED).map { f ->
            linkedMapOf(
                "id" to f.id, "topic" to f.topic, "conclusion" to f.conclusion, "reviewOn" to f.reviewOn.toString(),
                "due" to !f.reviewOn.isAfter(today), "createdAt" to f.createdAt.toString(),
            )
        },
    )

    // ------------------------------------------------------------------------------------------------ cards

    private fun setFocus(args: Map<String, Any?>): BuilderOutcome {
        val topic = text(args, "topic")
        val conclusion = text(args, "conclusion")
        val days = args["reviewInDays"]?.let { whole(it) } ?: BuilderLimits.REVIEW_DAYS_DEFAULT
        if (topic.isEmpty() || topic.length > BuilderLimits.TOPIC_MAX) return error("INVALID_FOCUS", "topic must be 1 to ${BuilderLimits.TOPIC_MAX} characters, in the person's words")
        if (conclusion.isEmpty() || conclusion.length > BuilderLimits.CONCLUSION_MAX) return error("INVALID_FOCUS", "conclusion must be 1 to ${BuilderLimits.CONCLUSION_MAX} characters")
        if (days !in BuilderLimits.REVIEW_DAYS_MIN..BuilderLimits.REVIEW_DAYS_MAX) {
            return error("INVALID_FOCUS", "reviewInDays must be ${BuilderLimits.REVIEW_DAYS_MIN} to ${BuilderLimits.REVIEW_DAYS_MAX}")
        }
        if (focusCards.any { it is FocusPayload }) return error("ONE_FOCUS_PER_TURN", "One consult per turn: a focus card is prepared already")
        if (!roomForCard()) return tooMany()
        focusCards += FocusPayload(topic, conclusion, today.plusDays(days.toLong()))
        return prepared()
    }

    private fun proposeWorkout(args: Map<String, Any?>): BuilderOutcome {
        val name = text(args, "name")
        val kind = WorkoutKind.valueOf((args["kind"] as? String ?: throw IllegalArgumentException("kind")).trim().uppercase())
        val minutes = whole(args["minutes"] ?: throw IllegalArgumentException("minutes"))
        val steps = steps(args)
        val focusId = args["focusId"]?.let { whole(it).toLong() }
        if (focusId != null && allFocus.none { it.id == focusId && it.status == FocusStatus.ACTIVE }) {
            return error("NO_SUCH_FOCUS", "That focus does not exist or is closed; use the ids from get_focus")
        }
        val schedule = when (val raw = args["schedule"]) {
            null -> null
            is Map<*, *> -> oneOff(raw) ?: return error("INVALID_SCHEDULE", "schedule needs date (YYYY-MM-DD, or today) from today to the Sunday of this week, and time (HH:mm)")
            else -> throw IllegalArgumentException("schedule")
        }
        if (!roomForCard()) return tooMany()
        val checked = try {
            validator.validate(name, minutes, steps, spots)
        } catch (e: InvalidWorkoutException) {
            return invalid(e, steps)
        }
        workoutCards += WorkoutNewPayload(name, kind, minutes, checked, focusId, withTurnFocus = focusId == null && focusCards.any { it is FocusPayload }, schedule = schedule)
        return prepared()
    }

    /** ADR 0025 A15: `{date, time}` of a one-off session, today to the Sunday of this week; null when it is outside that or not a date and time. */
    private fun oneOff(raw: Map<*, *>): OneOffSchedule? {
        val dateText = (raw["date"] as? String)?.trim() ?: return null
        val date = if (dateText.equals("today", ignoreCase = true)) today else LocalDate.parse(dateText)
        val time = LocalTime.parse((raw["time"] as? String)?.trim() ?: return null)
        val sunday = today.with(DayOfWeek.MONDAY).plusDays(6)
        return OneOffSchedule(date, time).takeIf { !date.isBefore(today) && !date.isAfter(sunday) }
    }

    private fun changeWorkout(args: Map<String, Any?>): BuilderOutcome {
        val id = whole(args["workoutId"] ?: throw IllegalArgumentException("workoutId")).toLong()
        val current = allWorkouts.firstOrNull { it.id == id } ?: return error("NO_SUCH_WORKOUT", "That workout does not exist; use the ids from get_workouts (a workout prepared in this turn has no id yet)")
        val newName = (args["name"] as? String)?.let(::cleanLine)?.takeIf { it.isNotEmpty() }
        val newMinutes = args["minutes"]?.let { whole(it) }
        val newSteps = if (args["steps"] == null) null else steps(args)
        if (newName == null && newMinutes == null && newSteps == null) return error("NOTHING_TO_CHANGE", "Give steps, name or minutes")
        if (!roomForCard()) return tooMany()
        val checked = try {
            validator.validate(newName ?: current.name, newMinutes ?: current.minutes, newSteps ?: current.steps, spots, existing = current.steps)
        } catch (e: InvalidWorkoutException) {
            return invalid(e, newSteps ?: current.steps)
        }
        val steps = newSteps?.let { checked }
        val diff = if (steps == null) StepDiff(emptyList(), emptyList(), emptyList()) else StepDiff.of(current.steps, steps)
        val rename = newName?.takeIf { it != current.name }
        val minutes = newMinutes?.takeIf { it != current.minutes }
        if (rename == null && minutes == null && diff.isEmpty) return error("NOTHING_TO_CHANGE", "That is how the workout is already")
        workoutCards += WorkoutChangePayload(id, current.name, rename, minutes, steps, diff)
        return prepared()
    }

    private fun scheduleWorkout(args: Map<String, Any?>): BuilderOutcome {
        val id = whole(args["workoutId"] ?: throw IllegalArgumentException("workoutId")).toLong()
        val w = allWorkouts.firstOrNull { it.id == id } ?: return error("NO_SUCH_WORKOUT", "That workout does not exist; use the ids from get_workouts (a workout prepared in this turn has no id yet)")
        val weekdays = (args["weekdays"] as? List<*> ?: throw IllegalArgumentException("weekdays"))
            .map { DayOfWeek.valueOf((it as? String ?: throw IllegalArgumentException("weekday")).trim().uppercase()) }.distinct()
        val intensity = (args["intensity"] as? String)?.let { Intensity.valueOf(it.trim().uppercase()) } ?: Intensity.NORMAL
        val current = profile()
        val start = (args["start"] as? String)?.let { LocalTime.parse(it.trim()) } ?: defaultStart(current, w.minutes)
        if (weekdays.isEmpty() || intensity == Intensity.REST) return error("INVALID_SCHEDULE", "Give 1 to 6 weekdays and an intensity of EASY, NORMAL or HARD")
        val longest = CoachProfile.maxMinutes(WorkoutService.plannedKind(w.kind))
        if (!WorkoutService.schedulable(WorkoutService.plannedKind(w.kind), w.minutes)) return error("NOT_SCHEDULABLE", "A scheduled session of this kind lasts 10 to $longest minutes; change the workout's minutes first")
        if (!roomForCard()) return tooMany()
        val sessions = current.fixedSessions.filter { it.workoutId != id } + weekdays.map { FixedSession(it, start, w.minutes, WorkoutService.plannedKind(w.kind), intensity, w.name, id) }
        val next = try {
            current.copy(fixedSessions = sessions).validated()
        } catch (_: InvalidProfileException) {
            return error("NO_ROOM", "That does not fit the fixed sessions: at most ${CoachProfile.MAX_FIXED}, two a day without overlap, and one weekday stays free")
        }
        setProfile(next)
        workoutCards += WorkoutSchedulePayload(id, w.name, weekdays, start, intensity, w.minutes, WorkoutService.plannedKind(w.kind))
        return prepared()
    }

    private fun closeFocus(args: Map<String, Any?>): BuilderOutcome {
        val id = whole(args["focusId"] ?: throw IllegalArgumentException("focusId")).toLong()
        val outcome = text(args, "outcome")
        val focus = allFocus.firstOrNull { it.id == id && it.status == FocusStatus.ACTIVE } ?: return error("NO_SUCH_FOCUS", "That focus does not exist or is closed already; use the ids from get_focus")
        if (outcome.isEmpty() || outcome.length > BuilderLimits.OUTCOME_MAX) return error("INVALID_FOCUS", "outcome must be one line of 1 to ${BuilderLimits.OUTCOME_MAX} characters")
        if (!closing.add(id)) return error("ALREADY_PREPARED", "A card that closes this focus is prepared already")
        if (!roomForCard()) {
            closing -= id
            return tooMany()
        }
        focusCards += FocusClosePayload(id, focus.topic, outcome)
        return prepared()
    }

    // ------------------------------------------------------------------------------------------------ helpers

    private fun prepared() = ok(mapOf("ok" to true, "prepared" to true, "message" to PREPARED))

    private fun tooMany() = error("TOO_MANY_ACTIONS", "At most ${MAX_CARDS_HINT} cards in one turn")

    private fun invalid(e: InvalidWorkoutException, steps: List<WorkoutStep>): BuilderOutcome {
        val issue = e.issue
        val detail = when (issue.reason) {
            WorkoutIssue.Reason.OPEN_SPOT -> {
                val index = INDEX.find(issue.field)?.groupValues?.get(1)?.toIntOrNull()
                val part = index?.let { steps.getOrNull(it) }?.let { validator.loadedPart(it, spots) }
                "that exercise loads ${part ?: "a body part"} where the person has an open spot; leave it out or pick another (search_exercises already leaves such exercises out)"
            }
            WorkoutIssue.Reason.UNKNOWN_EXERCISE -> "no such exercise in the library; take exerciseId from search_exercises, or leave it out and give how"
            WorkoutIssue.Reason.DOSE -> "give exactly one of reps, holdSeconds or durationSeconds"
            WorkoutIssue.Reason.FORMAT -> "garmin must look like CATEGORY.NAME"
            WorkoutIssue.Reason.LIMIT -> "out of range (limits: name 1-${BuilderLimits.NAME_MAX} characters, minutes ${BuilderLimits.MINUTES_MIN}-${BuilderLimits.MINUTES_MAX}, " +
                "${BuilderLimits.STEPS_MIN}-${BuilderLimits.STEPS_MAX} steps, sets ${BuilderLimits.SETS_MIN}-${BuilderLimits.SETS_MAX}, reps ${BuilderLimits.REPS_MIN}-${BuilderLimits.REPS_MAX}, " +
                "holdSeconds ${BuilderLimits.HOLD_MIN}-${BuilderLimits.HOLD_MAX}, durationSeconds ${BuilderLimits.DURATION_MIN}-${BuilderLimits.DURATION_MAX}, weightKg 0-${BuilderLimits.WEIGHT_MAX.toInt()}, " +
                "restSeconds 0-${BuilderLimits.REST_MAX}, how up to ${BuilderLimits.HOW_MAX} and why 1-${BuilderLimits.WHY_MAX} characters)"
        }
        return error("INVALID_WORKOUT", "${issue.field}: $detail; nothing is prepared")
    }

    private fun steps(args: Map<String, Any?>): List<WorkoutStep> {
        val raw = args["steps"] as? List<*> ?: throw IllegalArgumentException("steps")
        return raw.map { WorkoutJson.fromMap(it as? Map<*, *> ?: throw IllegalArgumentException("step"), ::cleanLine) }
    }

    private fun text(args: Map<String, Any?>, key: String): String = cleanLine(args[key] as? String ?: throw IllegalArgumentException(key))

    private fun strings(raw: Any?): List<String> = (raw as? List<*>).orEmpty().mapNotNull { (it as? String)?.trim()?.takeIf { s -> s.isNotEmpty() } }

    /** A whole number from a JSON number or a numeric text; a fraction is an [ArithmeticException] (the chat's INVALID_ARGUMENTS). */
    private fun whole(raw: Any): Int = when (raw) {
        is BigDecimal -> raw.intValueExact()
        is String -> raw.trim().toBigDecimal().intValueExact()
        else -> throw IllegalArgumentException("number")
    }

    /** 18:00 when it leaves room inside the person's hours, else the earliest start. */
    private fun defaultStart(p: CoachProfile, minutes: Int): LocalTime {
        val evening = LocalTime.of(EVENING, 0)
        return if (evening >= p.earliest && !evening.plusMinutes(minutes.toLong()).isAfter(p.latestEnd) && evening.plusMinutes(minutes.toLong()) > evening) evening else p.earliest
    }

    companion object {
        const val SEARCH_EXERCISES = "search_exercises"
        const val GET_WORKOUTS = "get_workouts"
        const val GET_FOCUS = "get_focus"
        const val SET_FOCUS = "set_focus"
        const val PROPOSE_WORKOUT = "propose_workout"
        const val CHANGE_WORKOUT = "change_workout"
        const val SCHEDULE_WORKOUT = "schedule_workout"
        const val CLOSE_FOCUS = "close_focus"

        private val NAMES = setOf(SEARCH_EXERCISES, GET_WORKOUTS, GET_FOCUS, SET_FOCUS, PROPOSE_WORKOUT, CHANGE_WORKOUT, SCHEDULE_WORKOUT, CLOSE_FOCUS)

        /** The tools that prepare a card; in the opening they answer with an error (ADR 0025 A5). */
        val PREPARING = setOf(SET_FOCUS, PROPOSE_WORKOUT, CHANGE_WORKOUT, SCHEDULE_WORKOUT, CLOSE_FOCUS)

        private const val MAX_SEARCH = 20
        private const val MAX_LISTED = 20
        private const val SUMMARY_MAX = 140
        private const val MAX_CARDS_HINT = 5
        private const val EVENING = 18
        private val INDEX = Regex("^steps\\[(\\d+)]")
        private const val PREPARED = "Prepared as a card; it waits for the person's tap. Nothing has changed yet: say that you prepared it, never that it is done."

        private fun schema(properties: Map<String, Any?>, required: List<String>): String =
            MiniJson.write(mapOf("type" to "object", "properties" to properties, "required" to required))

        private val STRING = mapOf("type" to "string")
        private val INTEGER = mapOf("type" to "integer")

        private val STEP = mapOf(
            "type" to "object",
            "properties" to mapOf(
                "exerciseId" to mapOf("type" to "string", "description" to "The id from search_exercises; its name, photos and instructions come from the library. Leave out for your own step."),
                "name" to mapOf("type" to "string", "description" to "Needed for your own step; a library step takes the library's name"),
                "garmin" to mapOf("type" to "string", "description" to "CATEGORY.NAME of the Garmin exercise, only for your own step and only when it matches exactly"),
                "sets" to INTEGER,
                "reps" to INTEGER,
                "holdSeconds" to INTEGER,
                "durationSeconds" to INTEGER,
                "perSide" to mapOf("type" to "boolean"),
                "weightKg" to mapOf("type" to "number", "description" to "Only when the person told you the weight they use"),
                "restSeconds" to INTEGER,
                "how" to mapOf("type" to "string", "description" to "Your own instructions, for a step without exerciseId"),
                "why" to mapOf("type" to "string", "description" to "What this step gains, in the person's language, one short sentence"),
            ),
            "required" to listOf("sets", "restSeconds", "why"),
        )

        private val STEPS = mapOf("type" to "array", "items" to STEP)
        private val WEEKDAYS = mapOf("type" to "array", "items" to mapOf("type" to "string", "enum" to DayOfWeek.entries.map { it.name }))

        val SPECS: List<ToolSpec> = listOf(
            ToolSpec(
                SEARCH_EXERCISES,
                "Search the exercise library (with photos and Dutch instructions) for the workout builder: at most $MAX_SEARCH exercises, best first. " +
                    "Exercises that load a body part the person has an open spot on are left out. role is STRETCH, MOBILITY, STRENGTH or PLYOMETRIC.",
                schema(
                    mapOf(
                        "query" to STRING,
                        "role" to mapOf("type" to "string", "enum" to ExerciseRole.entries.map { it.name }),
                        "muscles" to mapOf("type" to "array", "items" to STRING),
                        "equipment" to mapOf("type" to "array", "items" to STRING),
                        "gentle" to mapOf("type" to "boolean"),
                    ),
                    emptyList(),
                ),
            ),
            ToolSpec(GET_WORKOUTS, "The person's own workouts with their steps and where they are scheduled in the week.", schema(emptyMap(), emptyList())),
            ToolSpec(GET_FOCUS, "The focuses the person and you agreed to work on (active ones), and whether a review is due.", schema(emptyMap(), emptyList())),
            ToolSpec(
                SET_FOCUS,
                "Prepare a card that records what you concluded together with the person, so that you come back to it. The person taps it; nothing is saved by this call. " +
                    "topic is the person's own words (at most ${BuilderLimits.TOPIC_MAX} characters), conclusion what you concluded (at most ${BuilderLimits.CONCLUSION_MAX}). " +
                    "reviewInDays is ${BuilderLimits.REVIEW_DAYS_MIN} to ${BuilderLimits.REVIEW_DAYS_MAX}, default ${BuilderLimits.REVIEW_DAYS_DEFAULT}. One focus per turn.",
                schema(mapOf("topic" to STRING, "conclusion" to STRING, "reviewInDays" to INTEGER), listOf("topic", "conclusion")),
            ),
            ToolSpec(
                PROPOSE_WORKOUT,
                "Prepare a card that saves a new workout of the person's own (1 to ${BuilderLimits.STEPS_MAX} steps). The person taps it; nothing is saved by this call. " +
                    "Use exercises from search_exercises where you can (exerciseId); a step without exerciseId is yours and needs name and how. " +
                    "Every step has exactly one of reps, holdSeconds or durationSeconds, sets, restSeconds and why. Combine with set_focus in the same turn to link it to the focus. " +
                    "Never use an exercise that loads a body part the person has an open spot on.",
                schema(
                    mapOf(
                        "name" to STRING,
                        "kind" to mapOf("type" to "string", "enum" to WorkoutKind.entries.map { it.name }),
                        "minutes" to INTEGER,
                        "steps" to STEPS,
                        "focusId" to mapOf("type" to "integer", "description" to "An active focus from get_focus; leave out when you set the focus in this same turn"),
                        "schedule" to mapOf(
                            "type" to "object",
                            "description" to "Optional: the tap then also puts the workout in the week once, at this date (YYYY-MM-DD or today, up to Sunday of this week) and time (HH:mm, the person's own time)",
                            "properties" to mapOf("date" to STRING, "time" to STRING),
                        ),
                    ),
                    listOf("name", "kind", "minutes", "steps"),
                ),
            ),
            ToolSpec(
                CHANGE_WORKOUT,
                "Prepare a card that changes one of the person's workouts (ids from get_workouts): steps is the whole new list, name and minutes replace those fields. " +
                    "The card lists what is added, removed and changed. The person taps it; nothing is changed by this call.",
                schema(mapOf("workoutId" to INTEGER, "steps" to STEPS, "name" to STRING, "minutes" to INTEGER), listOf("workoutId")),
            ),
            ToolSpec(
                SCHEDULE_WORKOUT,
                "Prepare a card that puts one of the person's workouts in their week on set weekdays, every week (a fixed session that the week plan then keeps). " +
                    "start is HH:mm (default early evening inside their hours), intensity EASY, NORMAL or HARD (default NORMAL). The workout must last 10 to 120 minutes. The person taps it.",
                schema(
                    mapOf("workoutId" to INTEGER, "weekdays" to WEEKDAYS, "start" to STRING, "intensity" to mapOf("type" to "string", "enum" to listOf("EASY", "NORMAL", "HARD"))),
                    listOf("workoutId", "weekdays"),
                ),
            ),
            ToolSpec(
                CLOSE_FOCUS,
                "Prepare a card that closes a focus (ids from get_focus) with a one-line outcome, when it is done or no longer needed. The person taps it.",
                schema(mapOf("focusId" to INTEGER, "outcome" to STRING), listOf("focusId", "outcome")),
            ),
        )
    }
}
