package dev.opencoach.core.planner

import dev.opencoach.core.OTHER_USER
import dev.opencoach.core.TEST_USER
import dev.opencoach.core.body.BodyKind
import dev.opencoach.core.body.BodySeverity
import dev.opencoach.core.bodycoach.ExerciseLibrary
import dev.opencoach.core.bodycoach.ExerciseRole
import dev.opencoach.core.bodycoach.LibraryExercise
import dev.opencoach.core.bodycoach.LibrarySource
import dev.opencoach.core.bodycoach.Mappings
import dev.opencoach.core.bodycoach.OpenSpot
import dev.opencoach.core.bodycoach.SuggestionMode
import dev.opencoach.core.builder.BuilderPorts
import dev.opencoach.core.builder.Focus
import dev.opencoach.core.builder.FocusStatus
import dev.opencoach.core.builder.InvalidWorkoutException
import dev.opencoach.core.builder.Workout
import dev.opencoach.core.builder.WorkoutIssue
import dev.opencoach.core.builder.WorkoutKind
import dev.opencoach.core.builder.WorkoutService
import dev.opencoach.core.builder.WorkoutStep
import dev.opencoach.core.builder.WorkoutValidator
import dev.opencoach.core.chat.CoachChatService
import dev.opencoach.core.chat.FakeChatTurnStore
import dev.opencoach.core.chat.FakeCoachMessages
import dev.opencoach.core.coach.ActionKind
import dev.opencoach.core.coach.ActionOutcome
import dev.opencoach.core.coach.ActionStatus
import dev.opencoach.core.coach.CoachActionService
import dev.opencoach.core.coach.FakeLanguageModel
import dev.opencoach.core.coach.FocusPayload
import dev.opencoach.core.coach.WorkoutChangePayload
import dev.opencoach.core.coach.WorkoutNewPayload
import dev.opencoach.core.coach.WorkoutSchedulePayload
import dev.opencoach.core.profile.CoachProfile
import dev.opencoach.core.profile.FixedSession
import dev.opencoach.core.shared.ModelMessage
import dev.opencoach.core.shared.ModelReply
import dev.opencoach.core.shared.ModelRequest
import dev.opencoach.core.shared.ModelStop
import dev.opencoach.core.shared.ToolCall
import dev.opencoach.core.food.FakeFoodRepository
import dev.opencoach.core.food.FakePlannedMeals
import dev.opencoach.core.food.FakeProductSource
import dev.opencoach.core.food.FoodProductService
import dev.opencoach.core.food.FoodService
import dev.opencoach.core.model.UserId
import dev.opencoach.core.notify.emptyNotificationService
import dev.opencoach.core.builder.StepDiff
import dev.opencoach.core.builder.WorkoutMissingException
import dev.opencoach.core.builder.port.FocusRepository
import dev.opencoach.core.plan.Intensity
import dev.opencoach.core.plan.PlannedKind
import dev.opencoach.core.shared.NestedTransaction
import dev.opencoach.core.shared.TransactionRunner
import dev.opencoach.core.builder.port.WorkoutRepository
import dev.opencoach.core.weight.WeightService
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime

/** In-memory [WorkoutRepository]; another user's rows are invisible. */
class FakeWorkouts : WorkoutRepository {
    val rows = mutableListOf<Pair<UserId, Workout>>()
    private var next = 1L

    fun of(userId: UserId) = rows.filter { it.first == userId }.map { it.second }

    override fun list(userId: UserId) = of(userId).sortedByDescending { it.id }
    override fun find(userId: UserId, id: Long) = of(userId).firstOrNull { it.id == id }
    override fun lock(userId: UserId, id: Long) = find(userId, id)
    override fun insert(userId: UserId, workout: Workout): Workout = workout.copy(id = next++).also { rows += userId to it }
    override fun update(userId: UserId, workout: Workout): Boolean {
        val i = rows.indexOfFirst { it.first == userId && it.second.id == workout.id }
        if (i < 0) return false
        rows[i] = userId to workout
        return true
    }
    override fun delete(userId: UserId, id: Long) = rows.removeIf { it.first == userId && it.second.id == id }
}

/** In-memory [FocusRepository]. */
class FakeFocuses : FocusRepository {
    val rows = mutableListOf<Triple<UserId, Focus, Long?>>()
    private var next = 1L

    fun of(userId: UserId) = rows.filter { it.first == userId }.map { it.second }

    override fun list(userId: UserId) = of(userId).sortedWith(compareBy({ it.status != FocusStatus.ACTIVE }, { it.reviewOn }))
    override fun find(userId: UserId, id: Long) = of(userId).firstOrNull { it.id == id }
    override fun insert(userId: UserId, focus: Focus, actionId: Long?): Focus = focus.copy(id = next++).also { rows += Triple(userId, it, actionId) }
    override fun byAction(userId: UserId, actionId: Long) = rows.lastOrNull { it.first == userId && it.third == actionId }?.second
    override fun close(userId: UserId, id: Long, outcome: String?, now: Instant): Focus? {
        val i = rows.indexOfFirst { it.first == userId && it.second.id == id && it.second.status == FocusStatus.ACTIVE }
        if (i < 0) return null
        val closed = rows[i].second.copy(status = FocusStatus.CLOSED, closedAt = now, outcome = outcome)
        rows[i] = Triple(userId, closed, rows[i].third)
        return closed
    }
}

/** ADR 0026: the one validation, the builder's tools and cards through a chat turn and a tap, and the fixed sessions that follow a workout. */
class WorkoutBuilderTest {
    private val monday = day(0)

    private fun ex(
        id: String, role: ExerciseRole, muscles: List<String>, gentle: Boolean = false, avoid: List<String> = emptyList(), garmin: String? = null,
        secondary: List<String> = emptyList(),
    ) =
        LibraryExercise(
            id, id.replace('_', ' '), role, gentle, 1, "beginner", null, null, null, muscles, secondary,
            listOf("Step one of $id in English."), listOf("Stap een van $id."), 2, garmin, avoid,
        )

    private val library = ExerciseLibrary(
        LibrarySource("test", "1"),
        listOf(
            ex("Cat_Stretch", ExerciseRole.MOBILITY, listOf("lower back"), gentle = true, avoid = listOf("knee", "wrist")),
            ex("Hamstring_Stretch", ExerciseRole.STRETCH, listOf("hamstrings"), gentle = true),
            ex("Goblet_Squat", ExerciseRole.STRENGTH, listOf("quadriceps"), garmin = "SQUAT.GOBLET_SQUAT"),
            ex("Star_Jump", ExerciseRole.PLYOMETRIC, listOf("quadriceps"), avoid = listOf("knee")),
            ex("Plank", ExerciseRole.STRENGTH, listOf("abdominals")),
            ex("Quad_Stretch", ExerciseRole.STRETCH, listOf("quadriceps"), gentle = true),
            ex("Dumbbell_Squat", ExerciseRole.STRENGTH, listOf("quadriceps"), secondary = listOf("lower back")),
            ex("Jefferson_Squats", ExerciseRole.STRENGTH, listOf("quadriceps"), secondary = listOf("lower back")),
        ),
    )
    private val mappings = Mappings(
        partMuscles = mapOf("knee" to listOf("quadriceps"), "wrist" to listOf("forearms"), "lower-back" to listOf("lower back"), "hamstring-inner" to listOf("hamstrings")),
        jointParts = setOf("knee"),
        garminCategoryMuscles = mapOf("SQUAT" to listOf("quadriceps")),
        garminNameMuscles = emptyMap(),
    )
    private val validator = WorkoutValidator(library, mappings)

    private val kneeRest = OpenSpot("knee-left", BodyKind.PAIN, BodySeverity.BAD, SuggestionMode.REST)
    private val kneeGentle = OpenSpot("knee-left", BodyKind.PAIN, BodySeverity.MILD, SuggestionMode.GENTLE)
    private val wristSore = OpenSpot("wrist-right", BodyKind.SORE, BodySeverity.MILD, SuggestionMode.STRETCH)

    private fun step(
        id: String? = "Hamstring_Stretch", name: String = "Own step", sets: Int = 2, reps: Int? = null, hold: Int? = 30, duration: Int? = null, perSide: Boolean = true,
        kg: Double? = null, rest: Int = 20, how: String? = null, why: String = "Rekt je achterkant.", garmin: String? = null,
    ) = WorkoutStep(id, name, garmin, sets, reps, hold, duration, perSide, kg, rest, how, why)

    private fun invalid(block: () -> Unit): WorkoutIssue {
        try {
            block()
        } catch (e: InvalidWorkoutException) {
            return e.issue
        }
        error("expected the workout to be refused")
    }

    private val inline = object : TransactionRunner {
        override fun <T> run(block: () -> T): T = block()
    }

    // ------------------------------------------------------------------------------------------------ the one validation (section 2)

    @Test
    fun `a workout inside every limit is accepted and a library step takes its name and Garmin key from the library`() {
        val own = step(id = null, name = "Wandoefening", hold = null, reps = 8, how = "Schuif langs de muur.", garmin = "WARM_UP.ARM_CIRCLES")
        val checked = validator.validate("Losmaken", 25, listOf(step(id = "Goblet_Squat", name = "wat de coach zei", hold = null, reps = 8, garmin = "OTHER.THING"), own), emptyList())

        assertThat(checked.first()).matches { it.name == "Goblet Squat" && it.garmin == "SQUAT.GOBLET_SQUAT" && it.exerciseId == "Goblet_Squat" }
        assertThat(checked[1]).isEqualTo(own)
    }

    @Test
    fun `every limit of section 2 is refused just outside its edge and accepted on it`() {
        fun refused(field: String, name: String = "Losmaken", minutes: Int = 25, steps: List<WorkoutStep> = listOf(step())) {
            assertThat(invalid { validator.validate(name, minutes, steps, emptyList()) }.field).describedAs(field).isEqualTo(field)
        }
        fun accepted(name: String = "Losmaken", minutes: Int = 25, steps: List<WorkoutStep> = listOf(step())) = validator.validate(name, minutes, steps, emptyList())

        refused("name", name = "")
        refused("name", name = "x".repeat(81))
        accepted(name = "x".repeat(80))
        refused("minutes", minutes = 4)
        refused("minutes", minutes = 181)
        accepted(minutes = 5)
        accepted(minutes = 180)
        refused("steps", steps = emptyList())
        refused("steps", steps = List(31) { step() })
        accepted(steps = List(30) { step() })
        refused("steps[0].sets", steps = listOf(step(sets = 0)))
        refused("steps[0].sets", steps = listOf(step(sets = 11)))
        accepted(steps = listOf(step(sets = 10)))
        refused("steps[0].reps", steps = listOf(step(hold = null, reps = 0)))
        refused("steps[0].reps", steps = listOf(step(hold = null, reps = 101)))
        accepted(steps = listOf(step(hold = null, reps = 100)))
        refused("steps[0].holdSeconds", steps = listOf(step(hold = 4)))
        refused("steps[0].holdSeconds", steps = listOf(step(hold = 601)))
        accepted(steps = listOf(step(hold = 5)))
        accepted(steps = listOf(step(hold = 600)))
        refused("steps[0].durationSeconds", steps = listOf(step(hold = null, duration = 9)))
        refused("steps[0].durationSeconds", steps = listOf(step(hold = null, duration = 3601)))
        accepted(steps = listOf(step(hold = null, duration = 10)))
        accepted(steps = listOf(step(hold = null, duration = 3600)))
        refused("steps[0].weightKg", steps = listOf(step(kg = 400.1)))
        refused("steps[0].weightKg", steps = listOf(step(kg = -1.0)))
        accepted(steps = listOf(step(kg = 400.0)))
        accepted(steps = listOf(step(kg = 0.0)))
        refused("steps[0].restSeconds", steps = listOf(step(rest = 601)))
        refused("steps[0].restSeconds", steps = listOf(step(rest = -1)))
        accepted(steps = listOf(step(rest = 600)))
        refused("steps[0].how", steps = listOf(step(id = null, how = "x".repeat(401))))
        accepted(steps = listOf(step(id = null, how = "x".repeat(400))))
        refused("steps[0].why", steps = listOf(step(why = "")))
        refused("steps[0].why", steps = listOf(step(why = "x".repeat(201))))
        accepted(steps = listOf(step(why = "x".repeat(200))))
        refused("steps[0].name", steps = listOf(step(id = null, name = "")))
        refused("steps[0].name", steps = listOf(step(id = null, name = "x".repeat(81))))
    }

    @Test
    fun `a step has exactly one of reps, hold and duration`() {
        assertThat(invalid { validator.validate("W", 25, listOf(step(reps = 10, hold = 30)), emptyList()) }.reason).isEqualTo(WorkoutIssue.Reason.DOSE)
        assertThat(invalid { validator.validate("W", 25, listOf(step(reps = null, hold = null, duration = null)), emptyList()) }.reason).isEqualTo(WorkoutIssue.Reason.DOSE)
        assertThat(invalid { validator.validate("W", 25, listOf(step(id = "Nope")), emptyList()) }.reason).isEqualTo(WorkoutIssue.Reason.UNKNOWN_EXERCISE)
    }

    @Test
    fun `a step on a body part with a spot in REST mode is refused, with no spot it is not`() {
        val squat = step(id = "Goblet_Squat", hold = null, reps = 8)

        assertThat(invalid { validator.validate("W", 25, listOf(step(), squat), listOf(kneeRest)) }).matches { it.field == "steps[1].exerciseId" && it.reason == WorkoutIssue.Reason.OPEN_SPOT }
        assertThat(validator.validate("W", 25, listOf(step(), squat), emptyList())).hasSize(2)
    }

    @Test
    fun `scenario A, a GENTLE knee spot accepts only gentle steps among those that load the knee, whatever the weight`() {
        for (id in listOf("Dumbbell_Squat", "Jefferson_Squats", "Goblet_Squat")) {
            val loaded = step(id = id, hold = null, reps = 8, kg = 12.5)
            assertThat(invalid { validator.validate("W", 25, listOf(loaded), listOf(kneeGentle)) }).describedAs(id).matches { it.reason == WorkoutIssue.Reason.OPEN_SPOT }
        }
        assertThat(validator.validate("W", 25, listOf(step(id = "Quad_Stretch"), step(id = "Plank", hold = null, reps = 8)), listOf(kneeGentle))).hasSize(2)
        assertThat(validator.blocked("Dumbbell_Squat", listOf(kneeGentle))).isTrue()
        assertThat(validator.blocked("Quad_Stretch", listOf(kneeGentle))).isFalse()
    }

    @Test
    fun `scenario B, a REST lower back refuses a squat whose SECONDARY muscle is the lower back`() {
        val lowerBackRest = OpenSpot("lower-back", BodyKind.PAIN, BodySeverity.BAD, SuggestionMode.REST)

        assertThat(invalid { validator.validate("W", 25, listOf(step(id = "Dumbbell_Squat", hold = null, reps = 8)), listOf(lowerBackRest)) }.reason).isEqualTo(WorkoutIssue.Reason.OPEN_SPOT)
        assertThat(validator.validate("W", 25, listOf(step(id = "Plank", hold = null, reps = 8)), listOf(lowerBackRest))).hasSize(1)
    }

    @Test
    fun `a spot that holds weight accepts only gentle steps even when it is not in GENTLE mode`() {
        val soreModerate = OpenSpot("knee-left", BodyKind.SORE, BodySeverity.MODERATE, SuggestionMode.STRETCH)
        val soreMild = OpenSpot("knee-left", BodyKind.SORE, BodySeverity.MILD, SuggestionMode.STRETCH)

        assertThat(invalid { validator.validate("W", 25, listOf(step(id = "Goblet_Squat", hold = null, reps = 8)), listOf(soreModerate)) }.reason).isEqualTo(WorkoutIssue.Reason.OPEN_SPOT)
        assertThat(validator.validate("W", 25, listOf(step(id = "Goblet_Squat", hold = null, reps = 8)), listOf(soreMild))).hasSize(1)
    }

    @Test
    fun `a own step with a Garmin key that was fine stays editable when a spot opens, but not with a higher dose`() {
        val own = step(id = null, name = "Eigen squat", hold = null, reps = 8, garmin = "SQUAT.OVERHEAD_SQUAT", how = "Zak diep.")
        val kept = validator.validate("W", 25, listOf(step(id = "Plank", hold = null, reps = 8), own), listOf(kneeRest), existing = listOf(own, step(id = "Plank", hold = null, reps = 8)))
        assertThat(kept).hasSize(2) // reordered, the other step edited: the own step is unchanged

        assertThat(validator.validate("Nieuwe naam", 30, listOf(own), listOf(kneeRest), existing = listOf(own))).hasSize(1) // rename and length
        assertThat(validator.validate("W", 25, listOf(own.copy(reps = 6)), listOf(kneeRest), existing = listOf(own))).hasSize(1) // lowered
        assertThat(invalid { validator.validate("W", 25, listOf(own.copy(sets = 3)), listOf(kneeRest), existing = listOf(own)) }.field).isEqualTo("steps[0].garmin")
    }

    @Test
    fun `an exercise whose avoidParts holds an open spot is refused whatever the mode of the spot`() {
        val cat = step(id = "Cat_Stretch")

        assertThat(invalid { validator.validate("W", 25, listOf(cat), listOf(wristSore)) }.reason).isEqualTo(WorkoutIssue.Reason.OPEN_SPOT)
        assertThat(invalid { validator.validate("W", 25, listOf(cat), listOf(kneeGentle)) }.reason).isEqualTo(WorkoutIssue.Reason.OPEN_SPOT)
        assertThat(validator.validate("W", 25, listOf(cat), emptyList())).hasSize(1)
    }

    @Test
    fun `a step of the coach's own is judged by its Garmin key, and free text alone is not judged`() {
        val squat = step(id = null, name = "Eigen squat", hold = null, reps = 8, garmin = "SQUAT.OVERHEAD_SQUAT", how = "Zak diep.")
        val free = step(id = null, name = "Eigen squat", hold = null, reps = 8, how = "Zak diep.")

        assertThat(invalid { validator.validate("W", 25, listOf(squat), listOf(kneeRest)) }.field).isEqualTo("steps[0].garmin")
        assertThat(validator.validate("W", 25, listOf(free), listOf(kneeRest))).hasSize(1)
    }

    @Test
    fun `a step that is already in the workout is not judged again when the person edits it`() {
        val squat = step(id = "Goblet_Squat", hold = null, reps = 8)

        val reordered = validator.validate("W", 25, listOf(step(), squat.copy(reps = 6)), listOf(kneeRest), existing = listOf(squat))

        assertThat(reordered).hasSize(2)
        assertThat(invalid { validator.validate("W", 25, listOf(step(), squat.copy(reps = 10)), listOf(kneeRest), existing = listOf(squat)) }.field).isEqualTo("steps[1].exerciseId")
        assertThat(invalid { validator.validate("W", 25, listOf(step(), squat.copy(weightKg = 5.0)), listOf(kneeRest), existing = listOf(squat)) }.reason).isEqualTo(WorkoutIssue.Reason.OPEN_SPOT)
    }

    @Test
    fun `an existing step exempts only as many new steps as there were, one to one`() {
        val squat = step(id = "Goblet_Squat", hold = null, reps = 8)

        assertThat(validator.validate("W", 25, listOf(squat), listOf(kneeRest), existing = listOf(squat))).hasSize(1)
        assertThat(invalid { validator.validate("W", 25, listOf(squat, squat, squat), listOf(kneeRest), existing = listOf(squat)) }.field).isEqualTo("steps[1].exerciseId")
        assertThat(invalid { validator.validate("W", 25, listOf(squat, squat, squat), listOf(kneeGentle), existing = listOf(squat, squat)) }.field).isEqualTo("steps[2].exerciseId")
        assertThat(validator.validate("W", 25, listOf(squat, squat), listOf(kneeGentle), existing = listOf(squat, squat))).hasSize(2)

        val small = squat.copy(sets = 1, reps = 5)
        val big = squat.copy(sets = 3, reps = 10)
        assertThat(validator.validate("W", 25, listOf(big), listOf(kneeRest), existing = listOf(small, big))).hasSize(1) // exempt through the 3 x 10 entry
        assertThat(invalid { validator.validate("W", 25, listOf(big, big), listOf(kneeRest), existing = listOf(small, big)) }.field).isEqualTo("steps[1].exerciseId")
    }

    @Test
    fun `with a REST spot a switch of the kind of dose, a raised rep count or weight is judged again, a weight of 0 is not a raise`() {
        val reps = step(id = "Goblet_Squat", hold = null, reps = 8)
        val hold = step(id = "Goblet_Squat", hold = 30, reps = null)
        val duration = step(id = "Goblet_Squat", hold = null, reps = null, duration = 60)

        fun refused(before: WorkoutStep, now: WorkoutStep) =
            invalid { validator.validate("W", 25, listOf(now), listOf(kneeRest), existing = listOf(before)) }.reason

        assertThat(refused(reps, hold)).isEqualTo(WorkoutIssue.Reason.OPEN_SPOT)
        assertThat(refused(hold, duration)).isEqualTo(WorkoutIssue.Reason.OPEN_SPOT)
        assertThat(refused(reps, duration)).isEqualTo(WorkoutIssue.Reason.OPEN_SPOT)
        assertThat(refused(reps, reps.copy(reps = 9))).isEqualTo(WorkoutIssue.Reason.OPEN_SPOT)
        assertThat(refused(reps, reps.copy(weightKg = 2.5))).isEqualTo(WorkoutIssue.Reason.OPEN_SPOT)
        assertThat(refused(reps.copy(weightKg = 2.5), reps.copy(weightKg = 5.0))).isEqualTo(WorkoutIssue.Reason.OPEN_SPOT)
        assertThat(validator.validate("W", 25, listOf(reps.copy(weightKg = 0.0)), listOf(kneeRest), existing = listOf(reps))).hasSize(1)
        assertThat(validator.validate("W", 25, listOf(reps), listOf(kneeRest), existing = listOf(reps.copy(weightKg = 5.0)))).hasSize(1) // lowered
    }

    // ------------------------------------------------------------------------------------------------ the chat turn and the tap

    private class Setup(
        val world: PlannerWorld, val model: FakeLanguageModel, val chat: CoachChatService, val actions: FakeCoachActions,
        val workouts: FakeWorkouts, val focuses: FakeFocuses, val taps: CoachActionService, val service: WorkoutService, val contexts: PlannerContexts,
    ) {
        fun results(round: Int = 1): List<ModelMessage.ToolResult> = model.requests[round].messages.filterIsInstance<ModelMessage.ToolResult>()

        fun tap(index: Int = 0): ActionOutcome = taps.accept(TEST_USER, actions.of(TEST_USER)[index].id)
    }

    private fun call(name: String, args: String, id: String = "c-$name") = ToolCall(id, name, args)

    private fun setup(
        vararg calls: ToolCall,
        spots: List<OpenSpot> = emptyList(),
        profile: CoachProfile = CoachProfile(intakeDone = true),
        withBuilder: Boolean = true,
        script: ((ModelRequest, Int) -> ModelReply)? = null,
    ): Setup {
        val model = FakeLanguageModel { req, n ->
            script?.invoke(req, n) ?: if (n == 1) ModelReply(null, calls.toList(), ModelStop.TOOL_CALLS) else ModelReply("Ik heb het klaargezet.", emptyList(), ModelStop.END)
        }
        val world = PlannerWorld(model = model)
        world.clock.now = instantAt(monday, "08:00")
        world.sig.current = signals(today = monday, spots = spots)
        world.enable(profile)
        val messages = FakeCoachMessages()
        val actions = FakeCoachActions()
        val workouts = FakeWorkouts()
        val focuses = FakeFocuses()
        val contexts = PlannerContexts(world.sig, world.calendar, world.recipes, WeightService(FakeWeightQueries(), world.clock, ZONE), world.workouts, world.clock, ZONE, focuses = focuses)
        val ports = BuilderPorts(workouts, focuses, validator, library)
        val store = FakeChatTurnStore(world.plans, world.profiles, messages, actions)
        val chat = CoachChatService(
            world.plans, world.profiles, messages, store, actions, contexts, world.sig, FakeReads(), world.models, world.clock, ZONE,
            builder = ports.takeIf { withBuilder },
        )
        val service = WorkoutService(workouts, focuses, world.profiles.changes, validator, library, { world.sig.signals(it).spots }, inline, world.clock, ZONE)
        val foodRepo = FakeFoodRepository()
        val food = FoodService(foodRepo, FakePlannedMeals(), FakeRecipes(emptyList()), FoodProductService(foodRepo, FakeProductSource(), world.clock), world.clock, ZONE, world.profiles)
        val taps = CoachActionService(actions, food, world.profiles.changes, world.clock, ZONE, NestedTransaction { it() }, service, focuses, notifications = emptyNotificationService(world.profiles, world.clock))
        return Setup(world, model, chat, actions, workouts, focuses, taps, service, contexts)
    }

    private fun focusArgs(topic: String = "Stijve schouders en heupen", days: Int? = null) =
        """{"topic":"$topic","conclusion":"Mobiliteit twee keer per week helpt","reviewInDays":${days ?: 14}}"""

    private val mobilitySteps = """[
        {"exerciseId":"Hamstring_Stretch","sets":2,"holdSeconds":30,"perSide":true,"restSeconds":15,"why":"Rekt je achterkant"},
        {"name":"Wandoefening","sets":2,"reps":8,"restSeconds":20,"how":"Schuif je armen langs de muur","why":"Ruimte voor je schouderbladen"}]"""

    private fun workoutArgs(name: String = "Losmaken", kind: String = "MOBILITY", minutes: Int = 25, steps: String = mobilitySteps, extra: String = "") =
        """{"name":"$name","kind":"$kind","minutes":$minutes,"steps":$steps$extra}"""

    /** A stored workout for [TEST_USER] with two steps. */
    private fun stored(s: Setup, minutes: Int = 25): Workout = s.workouts.insert(
        TEST_USER,
        Workout(
            0, "Losmaken", WorkoutKind.MOBILITY, minutes, null,
            listOf(step(name = "Hamstring Stretch"), step(id = "Plank", name = "Plank", hold = null, reps = 12, sets = 3)), s.world.clock.now, s.world.clock.now,
        ),
    )

    @Test
    fun `propose_workout and set_focus prepare cards, nothing is stored before the tap, and the tap stores exactly what the cards showed`() {
        val s = setup(call("set_focus", focusArgs()), call("propose_workout", workoutArgs()))

        val turn = s.chat.send(TEST_USER, "ik voel me stijf", null)

        assertThat(s.results().map { it.isError }).containsOnly(false)
        assertThat(turn.extras.actions.map { it.kind }).containsExactly("FOCUS", "WORKOUT_NEW")
        assertThat(turn.extras.actions[0]).matches { it.title == "Focus vastleggen · Stijve schouders en heupen" && it.lines == listOf("Terugkijken op 14 december") && it.status == "OPEN" }
        assertThat(turn.extras.actions[1].title).isEqualTo("Nieuwe workout · Losmaken, 25 min")
        assertThat(turn.extras.actions[1].lines).containsExactly("Hamstring Stretch · 2 × 30 s per kant", "Wandoefening · 2 × 8")
        assertThat(s.workouts.of(TEST_USER)).describedAs("no workout before the tap").isEmpty()
        assertThat(s.focuses.of(TEST_USER)).describedAs("no focus before the tap").isEmpty()

        assertThat(s.tap(0)).isInstanceOf(ActionOutcome.Decided::class.java)
        assertThat(s.tap(1)).isInstanceOf(ActionOutcome.Decided::class.java)

        val focus = s.focuses.of(TEST_USER).single()
        assertThat(focus).matches { it.topic == "Stijve schouders en heupen" && it.status == FocusStatus.ACTIVE && it.reviewOn == monday.plusDays(14) }
        val workout = s.workouts.of(TEST_USER).single()
        assertThat(workout).matches { it.name == "Losmaken" && it.kind == WorkoutKind.MOBILITY && it.minutes == 25 && it.focusId == focus.id }
        assertThat(workout.steps.map { it.name }).containsExactly("Hamstring Stretch", "Wandoefening")
        assertThat(s.actions.of(TEST_USER).map { it.status }).containsOnly(ActionStatus.DONE)
    }

    @Test
    fun `a dismissed workout card stores nothing and a second tap is closed`() {
        val s = setup(call("propose_workout", workoutArgs()))
        s.chat.send(TEST_USER, "ik wil een workout", null)

        s.taps.dismiss(TEST_USER, s.actions.of(TEST_USER).single().id)

        assertThat(s.workouts.of(TEST_USER)).isEmpty()
        assertThat(s.tap()).isEqualTo(ActionOutcome.Closed)
    }

    @Test
    fun `a workout tapped before its focus is saved without the focus`() {
        val s = setup(call("set_focus", focusArgs()), call("propose_workout", workoutArgs()))
        s.chat.send(TEST_USER, "ik voel me stijf", null)

        s.tap(1)
        s.tap(0)

        assertThat(s.workouts.of(TEST_USER).single().focusId).isNull()
        assertThat(s.focuses.of(TEST_USER)).hasSize(1)
    }

    @Test
    fun `propose_workout with an exercise that loads an open spot is an error and prepares no card`() {
        val squat = """[{"exerciseId":"Goblet_Squat","sets":3,"reps":8,"restSeconds":30,"why":"Benen"}]"""
        val s = setup(call("propose_workout", workoutArgs(steps = squat)), spots = listOf(kneeRest))

        val turn = s.chat.send(TEST_USER, "iets met benen", null)

        assertThat(s.results().single()).matches { it.isError && it.json.contains("INVALID_WORKOUT") && it.json.contains("steps[0].exerciseId") && it.json.contains("open spot") }
        assertThat(turn.extras.actions).isEmpty()
        assertThat(s.actions.of(TEST_USER)).isEmpty()
    }

    @Test
    fun `a card whose workout stopped being valid before the tap fails and stores nothing`() {
        val squat = """[{"exerciseId":"Goblet_Squat","sets":3,"reps":8,"restSeconds":30,"why":"Benen"}]"""
        val s = setup(call("propose_workout", workoutArgs(steps = squat)))
        s.chat.send(TEST_USER, "iets met benen", null)
        s.world.sig.current = signals(today = monday, spots = listOf(kneeRest)) // the knee started to hurt meanwhile

        val outcome = s.tap()

        assertThat(outcome).isInstanceOf(ActionOutcome.Invalid::class.java)
        assertThat(s.workouts.of(TEST_USER)).isEmpty()
        assertThat(s.actions.of(TEST_USER).single()).matches { it.status == ActionStatus.FAILED && it.errorCode == "INVALID" }
    }

    @Test
    fun `search_exercises leaves out what loads an open spot, filters by role and gentle, and answers a one-line summary in the person's language`() {
        val s = setup(
            call("search_exercises", """{"role":"STRENGTH"}""", "a"), call("search_exercises", """{"gentle":true}""", "b"), call("search_exercises", """{"query":"star"}""", "c"),
            spots = listOf(kneeRest),
        )

        s.chat.send(TEST_USER, "welke oefeningen", null)

        val (strength, gentle, star) = s.results().map { it.json }
        assertThat(strength).contains("Plank").doesNotContain("Goblet_Squat") // the squat loads the knee that rests
        assertThat(gentle).contains("Hamstring_Stretch").doesNotContain("Cat_Stretch") // avoidParts holds the knee
        assertThat(star).doesNotContain("Star_Jump")
        assertThat(strength).contains("Stap een van Plank.")
    }

    @Test
    fun `get_workouts shows the person's own workouts with their steps and schedule and never another user's`() {
        val s = setup(call("get_workouts", "{}"))
        val mine = stored(s)
        s.workouts.insert(OTHER_USER, mine.copy(name = "Van een ander"))
        s.world.profiles.rows[TEST_USER] = s.world.profiles.rows.getValue(TEST_USER).copy(
            fixedSessions = listOf(FixedSession(DayOfWeek.WEDNESDAY, LocalTime.of(18, 0), 25, PlannedKind.MOBILITY, Intensity.EASY, "Losmaken", mine.id)),
        )

        s.chat.send(TEST_USER, "wat zijn mijn workouts", null)

        val json = s.results().single().json
        assertThat(json).contains("\"name\":\"Losmaken\"").doesNotContain("Van een ander").contains("WEDNESDAY").contains("\"dose\":\"2 × 30 s per kant\"")
    }

    @Test
    fun `change_workout makes a card that lists the added, removed and dose-changed steps, and the tap replaces the steps`() {
        val args = """{"workoutId":1,"steps":[
            {"exerciseId":"Hamstring_Stretch","sets":3,"holdSeconds":45,"perSide":true,"restSeconds":15,"why":"Rekt je achterkant"},
            {"exerciseId":"Cat_Stretch","sets":2,"reps":10,"restSeconds":15,"why":"Mobiliseert je rug"}],"minutes":30}"""
        val s = setup(call("change_workout", args))
        stored(s)

        val turn = s.chat.send(TEST_USER, "pas mijn workout aan", null)

        val card = turn.extras.actions.single()
        assertThat(card.title).isEqualTo("Workout aanpassen · Losmaken")
        assertThat(card.lines).containsExactly("Duur: 30 min", "+ Cat Stretch · 2 × 10", "− Plank", "Hamstring Stretch · 3 × 45 s per kant", "Hamstring Stretch · 15 s rust")
        assertThat(s.workouts.of(TEST_USER).single().steps).describedAs("nothing changes before the tap").hasSize(2)

        s.tap()

        val after = s.workouts.of(TEST_USER).single()
        assertThat(after.minutes).isEqualTo(30)
        assertThat(after.steps.map { it.name }).containsExactly("Hamstring Stretch", "Cat Stretch")
        assertThat(after.steps[0]).matches { it.sets == 3 && it.holdSeconds == 45 }
    }

    @Test
    fun `change_workout and schedule_workout on another user's or an unknown workout are errors`() {
        val s = setup(
            call("change_workout", """{"workoutId":1,"minutes":40}""", "a"),
            call("schedule_workout", """{"workoutId":1,"weekdays":["MONDAY"]}""", "b"),
            call("close_focus", """{"focusId":1,"outcome":"klaar"}""", "c"),
        )
        s.workouts.insert(OTHER_USER, Workout(0, "Van een ander", WorkoutKind.MIXED, 30, null, listOf(step()), s.world.clock.now, s.world.clock.now))
        s.focuses.insert(OTHER_USER, Focus(0, "Van een ander", "x", FocusStatus.ACTIVE, monday, s.world.clock.now), null)

        val turn = s.chat.send(TEST_USER, "pas dat aan", null)

        assertThat(s.results().map { it.isError }).containsOnly(true)
        assertThat(s.results()[0].json).contains("NO_SUCH_WORKOUT")
        assertThat(s.results()[2].json).contains("NO_SUCH_FOCUS")
        assertThat(turn.extras.actions).isEmpty()
    }

    @Test
    fun `schedule_workout adds one fixed session per weekday that points to the workout, and the planner places it with the workout id`() {
        val s = setup(call("schedule_workout", """{"workoutId":1,"weekdays":["WEDNESDAY","FRIDAY"],"start":"18:30","intensity":"EASY"}"""))
        val w = stored(s)

        val turn = s.chat.send(TEST_USER, "zet het in mijn week", null)

        assertThat(turn.extras.actions.single().title).isEqualTo("Inplannen · Losmaken, wo, vr")
        assertThat(s.world.profiles.rows.getValue(TEST_USER).fixedSessions).describedAs("nothing in the profile before the tap").isEmpty()

        s.tap()

        val sessions = s.world.profiles.rows.getValue(TEST_USER).fixedSessions
        assertThat(sessions.map { it.weekday }).containsExactly(DayOfWeek.WEDNESDAY, DayOfWeek.FRIDAY)
        assertThat(sessions).allMatch { it.workoutId == w.id && it.minutes == 25 && it.kind == PlannedKind.MOBILITY && it.title == "Losmaken" && it.start == LocalTime.of(18, 30) && it.intensity == Intensity.EASY }

        val planned = s.world.planner.draft(TEST_USER, WEEK).workouts.filter { it.fixed }
        assertThat(planned.map { it.date }).containsExactly(day(2), day(4))
        assertThat(planned).allMatch { it.workoutId == w.id && it.kind == PlannedKind.MOBILITY && it.minutes == 25 && it.title == "Losmaken" }
    }

    @Test
    fun `scheduling again replaces the earlier schedule of that workout and keeps other sessions`() {
        val other = FixedSession(DayOfWeek.TUESDAY, LocalTime.of(7, 0), 45, PlannedKind.RUN, Intensity.NORMAL, "Hardlopen")
        val s = setup(call("schedule_workout", """{"workoutId":1,"weekdays":["MONDAY"]}"""))
        val w = stored(s)
        s.world.profiles.rows[TEST_USER] = s.world.profiles.rows.getValue(TEST_USER).copy(
            fixedSessions = listOf(other, FixedSession(DayOfWeek.THURSDAY, LocalTime.of(18, 0), 25, PlannedKind.MOBILITY, Intensity.EASY, "Losmaken", w.id)),
        )

        s.chat.send(TEST_USER, "verplaats naar maandag", null)
        s.tap()

        val sessions = s.world.profiles.rows.getValue(TEST_USER).fixedSessions
        assertThat(sessions.map { it.weekday to it.workoutId }).containsExactlyInAnyOrder(DayOfWeek.TUESDAY to null, DayOfWeek.MONDAY to w.id)
    }

    @Test
    fun `a workout longer than a session can last cannot be scheduled and a week without room says so`() {
        val s = setup(call("schedule_workout", """{"workoutId":1,"weekdays":["MONDAY"]}""", "a"), call("schedule_workout", """{"workoutId":2,"weekdays":["MONDAY"],"start":"18:00"}""", "b"))
        stored(s, minutes = 150)
        val second = stored(s)
        s.world.profiles.rows[TEST_USER] = s.world.profiles.rows.getValue(TEST_USER).copy(
            fixedSessions = listOf(FixedSession(DayOfWeek.MONDAY, LocalTime.of(18, 0), 45, PlannedKind.RUN, Intensity.NORMAL, "Hardlopen")),
        )

        val turn = s.chat.send(TEST_USER, "plan ze in", null)

        assertThat(second.id).isEqualTo(2L)
        assertThat(s.results().map { it.isError }).containsExactly(true, true)
        assertThat(s.results()[0].json).contains("NOT_SCHEDULABLE")
        assertThat(s.results()[1].json).contains("NO_ROOM")
        assertThat(turn.extras.actions).isEmpty()
    }

    @Test
    fun `changing the minutes of a scheduled workout moves its fixed sessions along, and deleting it removes the link but keeps the sessions`() {
        val s = setup(call("noop", "{}"))
        val w = stored(s)
        s.world.profiles.rows[TEST_USER] = s.world.profiles.rows.getValue(TEST_USER).copy(
            fixedSessions = listOf(FixedSession(DayOfWeek.WEDNESDAY, LocalTime.of(18, 0), 25, PlannedKind.MOBILITY, Intensity.EASY, "Losmaken", w.id)),
        )

        s.service.edit(TEST_USER, w.id, "Losmaken lang", 40, null)

        assertThat(s.world.profiles.rows.getValue(TEST_USER).fixedSessions.single()).matches { it.minutes == 40 && it.title == "Losmaken lang" && it.workoutId == w.id }

        assertThat(s.service.delete(TEST_USER, w.id)).isTrue()

        assertThat(s.workouts.of(TEST_USER)).isEmpty()
        assertThat(s.world.profiles.rows.getValue(TEST_USER).fixedSessions.single()).matches { it.workoutId == null && it.minutes == 40 && it.weekday == DayOfWeek.WEDNESDAY }
    }

    private fun squatWorkout(s: Setup) = s.workouts.insert(
        TEST_USER,
        Workout(
            0, "Benen", WorkoutKind.STRENGTH, 30, null,
            listOf(step(id = "Goblet_Squat", name = "Goblet Squat", hold = null, reps = 8, sets = 3), step(id = "Plank", name = "Plank", hold = null, reps = 12)),
            s.world.clock.now, s.world.clock.now,
        ),
    )

    @Test
    fun `a coach change that raises the dose of a step that loads an open spot is refused, a change that leaves it alone is not`() {
        val raise = """{"workoutId":1,"steps":[{"exerciseId":"Goblet_Squat","sets":4,"reps":8,"restSeconds":20,"why":"Benen"},{"exerciseId":"Plank","sets":2,"reps":12,"restSeconds":20,"why":"Rekt je achterkant"}]}"""
        val keep = """{"workoutId":1,"name":"Benen rustig","steps":[{"exerciseId":"Goblet_Squat","sets":3,"reps":8,"restSeconds":20,"why":"Benen"},{"exerciseId":"Plank","sets":3,"reps":12,"restSeconds":20,"why":"Kern"}]}"""
        val s = setup(call("change_workout", raise, "a"), call("change_workout", keep, "b"), spots = listOf(kneeRest))
        squatWorkout(s)

        val turn = s.chat.send(TEST_USER, "meer benen", null)

        assertThat(s.results().map { it.isError }).containsExactly(true, false)
        assertThat(s.results()[0].json).contains("INVALID_WORKOUT").contains("steps[0].exerciseId")
        assertThat(turn.extras.actions).hasSize(1)
    }

    @Test
    fun `the workout page marks the steps that load an open spot now with the part's word in the language asked`() {
        val s = setup(call("noop", "{}"), spots = listOf(kneeRest))
        val w = squatWorkout(s)

        val nl = checkNotNull(s.service.get(TEST_USER, w.id, "nl"))
        val en = checkNotNull(s.service.get(TEST_USER, w.id, "en"))

        assertThat(nl.steps.map { it.loadsSpot }).containsExactly("knie", null)
        assertThat(en.steps.map { it.loadsSpot }).containsExactly("knee", null)
        s.world.sig.current = signals(today = monday)
        assertThat(checkNotNull(s.service.get(TEST_USER, w.id, "nl")).steps.map { it.loadsSpot }).containsOnlyNulls()
    }

    @Test
    fun `a step diff compares whole steps and their order, and the same exercise twice is compared by position`() {
        fun st(id: String, reps: Int = 10, rest: Int = 20, why: String = "w") = WorkoutStep(id, id, null, 3, reps, null, null, false, null, rest, null, why)

        val rest = StepDiff.of(listOf(st("A"), st("B")), listOf(st("A", rest = 45), st("B")))
        assertThat(rest.restChanged.map { it.name }).containsExactly("A")
        assertThat(rest.changed).isEmpty()

        val why = StepDiff.of(listOf(st("A")), listOf(st("A", why = "anders")))
        assertThat(why.changed.map { it.name }).containsExactly("A")

        val order = StepDiff.of(listOf(st("A"), st("B")), listOf(st("B"), st("A")))
        assertThat(order).matches { it.reordered && it.added.isEmpty() && it.removed.isEmpty() && it.changed.isEmpty() }

        val twice = StepDiff.of(listOf(st("A"), st("A", reps = 5)), listOf(st("A"), st("A", reps = 8), st("A")))
        assertThat(twice.added).hasSize(1)
        assertThat(twice.changed.map { it.reps }).containsExactly(8)
        assertThat(StepDiff.of(listOf(st("A")), listOf(st("A"))).isEmpty).isTrue()
    }

    @Test
    fun `a workout tapped after its focus was closed is saved without the focus`() {
        val s = setup(call("set_focus", focusArgs()), call("propose_workout", workoutArgs()))
        s.chat.send(TEST_USER, "ik voel me stijf", null)
        s.tap(0)
        s.focuses.close(TEST_USER, s.focuses.of(TEST_USER).single().id, "klaar", s.world.clock.now)

        s.tap(1)

        assertThat(s.workouts.of(TEST_USER).single().focusId).isNull()
    }

    @Test
    fun `a profile card that rewrites the fixed sessions keeps the link of a session that stays, and never sets one`() {
        val kept = """{"weekday":"WEDNESDAY","start":"18:00","minutes":25,"kind":"MOBILITY","intensity":"EASY","title":"Losmaken","workoutId":99}"""
        val added = """{"weekday":"FRIDAY","start":"07:00","minutes":45,"kind":"STRENGTH","intensity":"NORMAL","title":"Kracht","workoutId":99}"""
        val value = (kept + "," + added).replace("\"", "\\\"")
        val s = setup(call("update_profile", """{"field":"fixedSessions","value":"[${value}]"}"""))
        s.world.profiles.rows[TEST_USER] = s.world.profiles.rows.getValue(TEST_USER).copy(
            fixedSessions = listOf(FixedSession(DayOfWeek.WEDNESDAY, LocalTime.of(18, 0), 25, PlannedKind.MOBILITY, Intensity.EASY, "Losmaken", 7)),
        )

        s.chat.send(TEST_USER, "ik train ook op vrijdag", null)
        s.tap()

        val sessions = s.world.profiles.rows.getValue(TEST_USER).fixedSessions
        assertThat(sessions.map { it.weekday to it.workoutId }).containsExactly(DayOfWeek.WEDNESDAY to 7L, DayOfWeek.FRIDAY to null)
    }

    @Test
    fun `another user's workout can be neither read nor edited nor deleted through the service`() {
        val s = setup(call("noop", "{}"))
        val theirs = s.workouts.insert(OTHER_USER, Workout(0, "Van een ander", WorkoutKind.MIXED, 30, null, listOf(step()), s.world.clock.now, s.world.clock.now))

        assertThat(s.service.get(TEST_USER, theirs.id)).isNull()
        assertThat(s.service.list(TEST_USER)).isEmpty()
        assertThat(s.service.delete(TEST_USER, theirs.id)).isFalse()
        assertThatThrownBy { s.service.edit(TEST_USER, theirs.id, "Mijn naam", null, null) }.isInstanceOf(WorkoutMissingException::class.java)
        assertThat(s.workouts.of(OTHER_USER).single().name).isEqualTo("Van een ander")
    }

    @Test
    fun `the service enriches library steps with their photo count and the instructions in the language asked`() {
        val s = setup(call("noop", "{}"))
        val w = stored(s)

        val nl = checkNotNull(s.service.get(TEST_USER, w.id, "nl"))
        val en = checkNotNull(s.service.get(TEST_USER, w.id, "en"))

        assertThat(nl.steps[0]).matches { it.photos == 2 && it.instructions == listOf("Stap een van Hamstring_Stretch.") }
        assertThat(en.steps[0].instructions).containsExactly("Step one of Hamstring_Stretch in English.")
    }

    @Test
    fun `without a language asked every workout is in the language of the profile, and in Dutch without a profile`() {
        val s = setup(call("noop", "{}"))
        repeat(2) { stored(s) }
        val first = s.workouts.of(TEST_USER).first().id
        fun instructions() = (s.service.list(TEST_USER) + checkNotNull(s.service.get(TEST_USER, first))).map { it.steps[0].instructions.single() }

        s.world.profiles.rows[TEST_USER] = s.world.profiles.rows.getValue(TEST_USER).copy(language = "en")
        assertThat(instructions()).hasSize(3).containsOnly("Step one of Hamstring_Stretch in English.")

        s.world.profiles.rows.remove(TEST_USER)
        assertThat(instructions()).hasSize(3).containsOnly("Stap een van Hamstring_Stretch.")
    }

    @Test
    fun `close_focus makes a card that closes the focus with the outcome on the tap`() {
        val s = setup(call("close_focus", """{"focusId":1,"outcome":"Beweeglijker, de workout blijft"}"""))
        s.focuses.insert(TEST_USER, Focus(0, "Stijve schouders", "Mobiliteit", FocusStatus.ACTIVE, monday, s.world.clock.now), null)

        val turn = s.chat.send(TEST_USER, "het gaat beter", null)

        assertThat(turn.extras.actions.single()).matches { it.title == "Focus afsluiten · Stijve schouders" && it.lines == listOf("Beweeglijker, de workout blijft") }
        assertThat(s.focuses.of(TEST_USER).single().status).isEqualTo(FocusStatus.ACTIVE)

        s.tap()

        assertThat(s.focuses.of(TEST_USER).single()).matches { it.status == FocusStatus.CLOSED && it.outcome == "Beweeglijker, de workout blijft" }
    }

    @Test
    fun `a focus that is due is marked so in the context and the prompt tells the coach to look back at it`() {
        val s = setup(call("get_focus", "{}"))
        s.focuses.insert(TEST_USER, Focus(0, "Stijve schouders", "Mobiliteit", FocusStatus.ACTIVE, monday.minusDays(1), s.world.clock.now.minusSeconds(14 * 86400)), null)
        s.focuses.insert(TEST_USER, Focus(0, "Slapen", "Eerder naar bed", FocusStatus.ACTIVE, monday.plusDays(9), s.world.clock.now), null)
        s.focuses.insert(TEST_USER, Focus(0, "Afgerond", "Klaar", FocusStatus.CLOSED, monday.minusDays(30), s.world.clock.now), null)
        s.focuses.insert(OTHER_USER, Focus(0, "Van een ander", "x", FocusStatus.ACTIVE, monday.minusDays(1), s.world.clock.now), null)

        s.chat.send(TEST_USER, "hoi", null)

        val system = s.model.requests[0].system
        assertThat(system).contains("\"topic\":\"Stijve schouders\"").contains("\"due\":true").contains("\"topic\":\"Slapen\"").contains("\"due\":false")
        assertThat(system).doesNotContain("Afgerond").doesNotContain("Van een ander")
        assertThat(system).contains("focus that is due").contains("begin your answer")
        val tool = s.results().single().json
        assertThat(tool).contains("Stijve schouders").contains("Slapen").doesNotContain("Afgerond").doesNotContain("Van een ander")
    }

    @Test
    fun `the prompt carries the consult pattern with the pain red flags only when the chat has the builder`() {
        val with = setup(call("noop", "{}"))
        val without = setup(call("noop", "{}"), withBuilder = false)

        with.chat.send(TEST_USER, "hoi", null)
        without.chat.send(TEST_USER, "hoi", null)

        val prompt = with.model.requests[0].system
        assertThat(prompt).contains("(1) Explore").contains("(2) Conclude together").contains("(3) Offer two or three options").contains("(4) Let the person choose").contains("(5) Record a focus")
            .contains("never more than one per turn").contains("sharp, gets worse, or comes with swelling, numbness or pain at night").contains("advise seeing a professional")
        assertThat(with.model.requests[0].tools.map { it.name }).contains("search_exercises", "get_workouts", "get_focus", "set_focus", "propose_workout", "change_workout", "schedule_workout", "close_focus")
        assertThat(without.model.requests[0].system).doesNotContain("Explore")
        assertThat(without.model.requests[0].tools.map { it.name }).doesNotContain("set_focus")
    }

    @Test
    fun `at most five cards come out of one turn, the builder's cards count with the others, and the sixth is an error`() {
        val calls = (1..6).map { call("propose_workout", workoutArgs(name = "Workout $it"), "c$it") }
        val s = setup(*calls.toTypedArray())

        val turn = s.chat.send(TEST_USER, "maak er zes", null)

        assertThat(turn.extras.actions).hasSize(5)
        assertThat(s.results().map { it.isError }).containsExactly(false, false, false, false, false, true)
        assertThat(s.results().last().json).contains("TOO_MANY_ACTIONS")
    }

    @Test
    fun `one focus per turn, and a focus needs a review date between 3 and 60 days`() {
        val s = setup(call("set_focus", focusArgs(days = 2), "a"), call("set_focus", focusArgs(days = 61), "b"), call("set_focus", focusArgs(days = 3), "c"), call("set_focus", focusArgs("Nog een"), "d"))

        val turn = s.chat.send(TEST_USER, "focus", null)

        assertThat(s.results().map { it.isError }).containsExactly(true, true, false, true)
        assertThat(s.results()[3].json).contains("ONE_FOCUS_PER_TURN")
        assertThat((s.actions.of(TEST_USER).single().payload as FocusPayload).reviewOn).isEqualTo(monday.plusDays(3))
        assertThat(turn.extras.actions).hasSize(1)
    }

    @Test
    fun `in the opening nothing can be prepared by the builder tools either, but the reads still answer`() {
        val s = setup(
            script = { _, n ->
                if (n == 1) ModelReply(null, listOf(call("set_focus", focusArgs(), "a"), call("propose_workout", workoutArgs(), "b"), call("get_workouts", "{}", "c")), ModelStop.TOOL_CALLS)
                else ModelReply("Hoi, welkom.", emptyList(), ModelStop.END)
            },
            profile = CoachProfile(intakeDone = false),
        )

        val reply = s.chat.open(TEST_USER, null)

        assertThat(reply).isNotNull()
        assertThat(s.results().map { it.isError }).containsExactly(true, true, false)
        assertThat(s.results()[0].json).contains("NOTHING_TO_PREPARE")
        assertThat(s.actions.of(TEST_USER)).isEmpty()
    }

    @Test
    fun `a workout card made by one user cannot be tapped by another`() {
        val s = setup(call("propose_workout", workoutArgs()))
        s.chat.send(TEST_USER, "een workout", null)

        val outcome = s.taps.accept(OTHER_USER, s.actions.of(TEST_USER).single().id)

        assertThat(outcome).isEqualTo(ActionOutcome.NotFound)
        assertThat(s.workouts.of(OTHER_USER)).isEmpty()
        assertThat(s.workouts.of(TEST_USER)).isEmpty()
    }

    @Test
    fun `the cards of the builder are stored with the kinds of ADR 0026`() {
        val s = setup(
            call("set_focus", focusArgs(), "a"), call("propose_workout", workoutArgs(), "b"), call("schedule_workout", """{"workoutId":1,"weekdays":["MONDAY"]}""", "c"),
            call("change_workout", """{"workoutId":1,"name":"Anders"}""", "d"),
        )
        stored(s)

        s.chat.send(TEST_USER, "alles", null)

        assertThat(s.actions.of(TEST_USER).map { it.kind }).containsExactly(ActionKind.FOCUS, ActionKind.WORKOUT_NEW, ActionKind.WORKOUT_SCHEDULE, ActionKind.WORKOUT_CHANGE)
        val payloads = s.actions.of(TEST_USER).map { it.payload }
        assertThat(payloads[0]).isInstanceOf(FocusPayload::class.java)
        assertThat(payloads[1]).isInstanceOf(WorkoutNewPayload::class.java)
        assertThat(payloads[2]).isInstanceOf(WorkoutSchedulePayload::class.java)
        assertThat(payloads[3]).isInstanceOf(WorkoutChangePayload::class.java)
    }

}
