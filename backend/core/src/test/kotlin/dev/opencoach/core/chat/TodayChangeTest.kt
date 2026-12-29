package dev.opencoach.core.chat

import dev.opencoach.core.TEST_USER
import dev.opencoach.core.bodycoach.ExerciseLibrary
import dev.opencoach.core.bodycoach.LibrarySource
import dev.opencoach.core.bodycoach.Mappings
import dev.opencoach.core.builder.BuilderPorts
import dev.opencoach.core.builder.WorkoutService
import dev.opencoach.core.builder.WorkoutValidator
import dev.opencoach.core.notify.emptyNotificationService
import dev.opencoach.core.coach.ActionStatus
import dev.opencoach.core.coach.CoachActionService
import dev.opencoach.core.coach.FakeLanguageModel
import dev.opencoach.core.coach.WorkoutNewPayload
import dev.opencoach.core.coach.WorkoutStatusPayload
import dev.opencoach.core.shared.ModelMessage
import dev.opencoach.core.shared.ModelReply
import dev.opencoach.core.shared.ModelStop
import dev.opencoach.core.shared.ToolCall
import dev.opencoach.core.food.FakeFoodRepository
import dev.opencoach.core.food.FakePlannedMeals
import dev.opencoach.core.food.FakeProductSource
import dev.opencoach.core.food.FoodProductService
import dev.opencoach.core.food.FoodService
import dev.opencoach.core.plan.Intensity
import dev.opencoach.core.plan.PlannedKind
import dev.opencoach.core.plan.PlannerException
import dev.opencoach.core.plan.WorkoutStatus
import dev.opencoach.core.profile.CoachProfile
import dev.opencoach.core.planner.FakeCoachActions
import dev.opencoach.core.planner.FakeFocuses
import dev.opencoach.core.planner.FakeReads
import dev.opencoach.core.planner.FakeRecipes
import dev.opencoach.core.planner.FakeWeightQueries
import dev.opencoach.core.planner.FakeWorkouts
import dev.opencoach.core.profile.FixedSession
import dev.opencoach.core.planner.LocalSpan
import dev.opencoach.core.planner.PlanSessions
import dev.opencoach.core.planner.PlannerContexts
import dev.opencoach.core.planner.PlannerWorld
import dev.opencoach.core.planner.WEEK
import dev.opencoach.core.planner.WeekViewKind
import dev.opencoach.core.planner.ZONE
import dev.opencoach.core.planner.busy
import dev.opencoach.core.planner.content
import dev.opencoach.core.planner.day
import dev.opencoach.core.planner.instantAt
import dev.opencoach.core.planner.signals
import dev.opencoach.core.planner.workout
import dev.opencoach.core.shared.NestedTransaction
import dev.opencoach.core.shared.TransactionRunner
import dev.opencoach.core.weight.WeightService
import dev.opencoach.core.planner.port.OverrideSession
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import java.time.DayOfWeek
import java.time.LocalTime

/**
 * ADR 0025 A14.4 and A15: a change of plans for today lands in the plan, also without a week plan. The shape of the real chat of
 * Tuesday 1 December (a fixed basketball session at 21:00, no accepted plan; "kracht vanmiddag in plaats van basketbal", "half 5"),
 * with synthetic text.
 */
class TodayChangeTest {
    private val tuesday = day(1)
    private val basketball = FixedSession(DayOfWeek.TUESDAY, LocalTime.of(21, 0), 90, PlannedKind.BASKETBALL, Intensity.NORMAL, "Basketbal")
    private val thursdayRun = FixedSession(DayOfWeek.THURSDAY, LocalTime.of(18, 0), 45, PlannedKind.RUN, Intensity.EASY, "Duurloop")
    private val profile = CoachProfile(intakeDone = true, fixedSessions = listOf(basketball, thursdayRun))

    private val inline = object : TransactionRunner {
        override fun <T> run(block: () -> T): T = block()
    }

    private val steps = """[{"name":"Wandoefening","sets":2,"reps":8,"restSeconds":20,"how":"Schuif je armen langs de muur","why":"Ruimte voor je schouderbladen"}]"""

    private class Setup(
        val world: PlannerWorld, val model: FakeLanguageModel, val chat: CoachChatService, val actions: FakeCoachActions, val taps: CoachActionService,
        val workouts: FakeWorkouts,
    ) {
        fun results(round: Int = 1) = model.requests[round].messages.filterIsInstance<ModelMessage.ToolResult>()

        fun tapAll() = actions.of(TEST_USER).forEach { taps.accept(TEST_USER, it.id) }

        fun status(index: Int) = actions.of(TEST_USER)[index].status
    }

    private fun call(name: String, args: String, id: String = "c-$name") = ToolCall(id, name, args)

    private fun setup(vararg calls: ToolCall, time: String = "14:00", withBuilder: Boolean = true, withPlan: Boolean = false): Setup {
        val model = FakeLanguageModel { _, n -> if (n == 1 && calls.isNotEmpty()) ModelReply(null, calls.toList(), ModelStop.TOOL_CALLS) else ModelReply("Klaar.", emptyList(), ModelStop.END) }
        val world = PlannerWorld(model = model)
        world.clock.now = instantAt(tuesday, time)
        world.sig.current = signals(today = tuesday)
        world.enable(profile)
        if (withPlan) {
            val id = world.plans.createGenerating(TEST_USER, WEEK, world.clock.now)!!
            world.plans.complete(TEST_USER, id, content(workout(tuesday, kind = PlannedKind.BASKETBALL, start = "21:00", title = "Basketbal", fixed = true)), world.clock.now)
            world.plans.accept(TEST_USER, id, world.clock.now)
        }
        val messages = FakeCoachMessages()
        val actions = FakeCoachActions()
        val workouts = FakeWorkouts()
        val focuses = FakeFocuses()
        val library = ExerciseLibrary(LibrarySource("test", "1"), emptyList())
        val validator = WorkoutValidator(library, Mappings(emptyMap(), emptySet(), emptyMap(), emptyMap()))
        val contexts = PlannerContexts(
            world.sig, world.calendar, world.recipes, WeightService(FakeWeightQueries(), world.clock, ZONE), world.workouts, world.clock, ZONE, focuses = focuses, sessions = world.sessions,
            overrides = world.overrides,
        )
        val chat = CoachChatService(
            world.plans, world.profiles, messages, FakeChatTurnStore(world.plans, world.profiles, messages, actions), actions, contexts, world.sig, FakeReads(), world.models,
            world.clock, ZONE, builder = BuilderPorts(workouts, focuses, validator, library).takeIf { withBuilder }, sessions = world.sessions, occurrences = world.occurrences,
        )
        val service = WorkoutService(workouts, focuses, world.profiles.changes, validator, library, { world.sig.signals(it).spots }, inline, world.clock, ZONE)
        val foodRepo = FakeFoodRepository()
        val food = FoodService(foodRepo, FakePlannedMeals(), FakeRecipes(emptyList()), FoodProductService(foodRepo, FakeProductSource(), world.clock), world.clock, ZONE, world.profiles)
        val taps = CoachActionService(
            actions, food, world.profiles.changes, world.clock, ZONE, NestedTransaction { it() }, service, focuses, plans = world.plans, planner = world.planner,
            occurrences = world.occurrences, notifications = emptyNotificationService(world.profiles, world.clock),
        )
        return Setup(world, model, chat, actions, taps, workouts)
    }

    private fun Setup.say(text: String = "Ik ga vanmiddag kracht trainen ipv basketbal") = chat.send(TEST_USER, text, null)

    private fun Setup.today() = world.view.week(TEST_USER, WEEK).days.first { it.date == tuesday }.workouts

    // ------------------------------------------------------------------------------------------------ 1: the coach's context

    @Test
    fun `the coach's context lists the fixed session that is due today when there is no plan, with its time, status and occurrence id`() {
        val s = setup()

        s.say("wat staat er vandaag?")

        val system = s.model.requests[0].system
        assertThat(system).contains("\"sessionsThisWeek\":")
        assertThat(system).contains("\"occurrenceId\":\"fx:2026-12-01:21:00\"")
        assertThat(system).contains("\"title\":\"Basketbal\"", "\"start\":\"21:00\"", "\"status\":\"PLANNED\"")
        assertThat(system).describedAs("this week's other fixed session too").contains("\"occurrenceId\":\"fx:2026-12-03:18:00\"")
        assertThat(system).contains(TodayChangePrompts.RULE)
    }

    @Test
    fun `get_week and get_day show the same items with the occurrence id, also once today's session has started`() {
        val s = setup(call("get_week", "{}", "week"), call("get_day", """{"date":"2026-12-01"}""", "day"), time = "22:00")

        s.say("en nu?")

        val byId = s.results().associateBy { it.callId }
        assertThat(byId.getValue("week").json).contains("fx:2026-12-01:21:00", "fx:2026-12-03:18:00")
        assertThat(byId.getValue("day").json).contains("fx:2026-12-01:21:00", "Basketbal")
    }

    @Test
    fun `with an accepted plan the context lists the plan's own rows with their ids and no occurrence id`() {
        val s = setup(withPlan = true)

        s.say("wat staat er vandaag?")

        val system = s.model.requests[0].system
        assertThat(system).contains("\"title\":\"Basketbal\"")
        assertThat(system).doesNotContain("fx:2026-12-01:21:00")
    }

    @Test
    fun `the planner still drops a fixed session that has started while the view lists it`() {
        val s = setup(time = "22:00")

        val rules = s.world.contexts.guardrails(TEST_USER, WEEK, profile, s.world.sig.current)

        assertThat(rules.expectedFixed().map { it.title }).describedAs("planner input").containsExactly("Duurloop")
        assertThat(s.today().map { it.title }).describedAs("Vandaag").containsExactly("Basketbal")
    }

    // ------------------------------------------------------------------------------------------------ 2: skipping an occurrence

    @Test
    fun `set_workout_status with an occurrenceId prepares a WORKOUT_STATUS card, and its tap makes Week and Vandaag show the session skipped`() {
        val s = setup(call("set_workout_status", """{"occurrenceId":"fx:2026-12-01:21:00","status":"SKIPPED"}"""))

        val turn = s.say()

        assertThat(s.results().single().isError).isFalse()
        assertThat(s.actions.of(TEST_USER).single().payload).isEqualTo(WorkoutStatusPayload(null, "Basketbal", tuesday, WorkoutStatus.SKIPPED, "fx:2026-12-01:21:00"))
        assertThat(turn.extras.actions.single()).matches { it.title == "Training bijwerken · Basketbal, vandaag" && it.lines == listOf("Overgeslagen") }
        assertThat(s.today().single { it.title == "Basketbal" }.status).describedAs("nothing before the tap").isEqualTo(WorkoutStatus.PLANNED)

        s.tapAll()

        assertThat(s.status(0)).isEqualTo(ActionStatus.DONE)
        val basket = s.today().single { it.title == "Basketbal" }
        assertThat(basket).matches { it.status == WorkoutStatus.SKIPPED && it.statusManual && it.occurrenceId == "fx:2026-12-01:21:00" && it.id == PlanSessions.fixedNumber(tuesday, LocalTime.of(21, 0)) && it.id < 0 }
        assertThat(s.world.view.week(TEST_USER, WEEK).acceptedToday.single { it.title == "Basketbal" }.status).isEqualTo(WorkoutStatus.SKIPPED)
        assertThat(s.world.view.week(TEST_USER, WEEK).view).describedAs("no plan was created").isEqualTo(WeekViewKind.NONE)
        assertThat(s.world.plans.plansOfWeek(TEST_USER, WEEK)).isEmpty()
    }

    @Test
    fun `an occurrence of a later day, a date without such a session and a malformed id are refused without a card`() {
        val s = setup(
            call("set_workout_status", """{"occurrenceId":"fx:2026-12-03:18:00","status":"SKIPPED"}""", "future"),
            call("set_workout_status", """{"occurrenceId":"fx:2026-12-01:20:00","status":"SKIPPED"}""", "wrongtime"),
            call("set_workout_status", """{"occurrenceId":"nonsense","status":"SKIPPED"}""", "bad"),
        )

        s.say()

        val byId = s.results().associateBy { it.callId }
        assertThat(byId.getValue("future").json).contains("WORKOUT_IN_FUTURE")
        assertThat(byId.getValue("wrongtime").json).contains("NO_SUCH_WORKOUT")
        assertThat(byId.getValue("bad").json).contains("NO_SUCH_WORKOUT")
        assertThat(s.actions.rows).isEmpty()
    }

    @Test
    fun `an occurrence status can be put back to PLANNED`() {
        val s = setup()
        s.world.occurrences.setStatus(TEST_USER, "fx:2026-12-01:21:00", WorkoutStatus.SKIPPED)
        assertThat(s.today().single { it.title == "Basketbal" }.status).isEqualTo(WorkoutStatus.SKIPPED)

        s.world.occurrences.setStatus(TEST_USER, "fx:2026-12-01:21:00", WorkoutStatus.PLANNED)

        assertThat(s.world.overrides.of(TEST_USER)).isEmpty()
        assertThat(s.today().single { it.title == "Basketbal" }.status).isEqualTo(WorkoutStatus.PLANNED)
    }

    @Test
    fun `an fx occurrence is refused for a week with an accepted plan, and for a week before the current one (A17 b, c)`() {
        val withPlan = setup(withPlan = true)
        val noPlan = setup()

        assertThat(withPlan.world.occurrences.find(TEST_USER, "fx:2026-12-01:21:00")).describedAs("the plan row is the item").isNull()
        assertThatThrownBy { withPlan.world.occurrences.setStatus(TEST_USER, "fx:2026-12-01:21:00", WorkoutStatus.SKIPPED) }.isInstanceOf(PlannerException::class.java)
        assertThat(withPlan.world.overrides.of(TEST_USER)).isEmpty()
        assertThat(noPlan.world.occurrences.find(TEST_USER, "fx:2026-11-24:21:00")).describedAs("a week before the current one").isNull()
        assertThat(noPlan.world.occurrences.find(TEST_USER, "fx:2026-12-08:21:00")).describedAs("a later week").isNotNull()
    }

    @Test
    fun `fixed sessions are listed for the current and later weeks only, one-offs in every week, and a failed draft shows the derived items`() {
        val s = setup()
        val lastWeek = WEEK.minusWeeks(1)
        s.world.overrides.addExtra(TEST_USER, lastWeek.plusDays(1), OverrideSession(PlannedKind.WALK, "Wandeling", Intensity.EASY, LocalTime.of(10, 0), 30), null, s.world.clock.now, lastWeek.minusWeeks(8))

        val past = s.world.view.week(TEST_USER, lastWeek).days.flatMap { it.workouts }
        val next = s.world.view.week(TEST_USER, WEEK.plusWeeks(1)).days.flatMap { it.workouts }

        assertThat(past.map { it.title }).describedAs("no fx before the current week, the one-off stays").containsExactly("Wandeling")
        assertThat(next.map { it.title }).containsExactlyInAnyOrder("Basketbal", "Duurloop")
        val id = checkNotNull(s.world.plans.createGenerating(TEST_USER, WEEK, s.world.clock.now))
        s.world.plans.fail(TEST_USER, id, s.world.clock.now)
        assertThat(s.today().map { it.title }).describedAs("a FAILED draft, no accepted plan").containsExactly("Basketbal")
    }

    @Test
    fun `negative ids decode to the occurrence and back, for fixed sessions and one-offs`() {
        val fx = PlanSessions.fixedNumber(tuesday, LocalTime.of(21, 0))
        val ov = PlanSessions.extraNumber(77)

        assertThat(fx).isNegative()
        assertThat(PlanSessions.occurrenceIdOf(fx)).isEqualTo("fx:2026-12-01:21:00")
        assertThat(PlanSessions.occurrenceIdOf(ov)).isEqualTo("ov:77")
        assertThat(PlanSessions.occurrenceIdOf(5)).isNull()
        val s = setup()
        s.world.occurrences.setStatus(TEST_USER, checkNotNull(PlanSessions.occurrenceIdOf(fx)), WorkoutStatus.DONE)
        assertThat(s.today().single { it.title == "Basketbal" }.status).isEqualTo(WorkoutStatus.DONE)
    }

    @Test
    fun `the planner leaves a skipped fixed session out of the expected ones and treats a one-off session as busy time (A17 e)`() {
        val s = setup(time = "08:00")
        s.world.occurrences.setStatus(TEST_USER, "fx:2026-12-01:21:00", WorkoutStatus.SKIPPED)
        s.world.overrides.addExtra(TEST_USER, tuesday, OverrideSession(PlannedKind.STRENGTH, "Bovenlichaam", Intensity.NORMAL, LocalTime.of(16, 30), 50), null, s.world.clock.now, WEEK.minusWeeks(8))

        val withOverrides = s.world.contexts.guardrails(TEST_USER, WEEK, profile, s.world.sig.current, withOverrides = true)
        val plain = s.world.contexts.guardrails(TEST_USER, WEEK, profile, s.world.sig.current)

        assertThat(withOverrides.expectedFixed().map { it.title }).containsExactly("Duurloop")
        assertThat(plain.expectedFixed().map { it.title }).describedAs("the view's own input is not changed").containsExactlyInAnyOrder("Basketbal", "Duurloop")
        assertThat(withOverrides.busyOn(tuesday).spans).containsExactly(LocalSpan(LocalTime.of(16, 30), LocalTime.of(17, 20)))
        assertThat(plain.busyOn(tuesday).spans).isEmpty()
    }

    // ------------------------------------------------------------------------------------------------ 3: one tap creates and schedules

    @Test
    fun `a WORKOUT_NEW card with a schedule says when, and one tap saves the workout and puts it in Week and Vandaag at that time`() {
        val s = setup(call("propose_workout", """{"name":"Bovenlichaam","kind":"STRENGTH","minutes":50,"steps":$steps,"schedule":{"date":"today","time":"16:30"}}"""))

        val turn = s.say()

        assertThat(s.results().single().isError).isFalse()
        assertThat(turn.extras.actions.single().lines.last()).isEqualTo("vandaag 16:30")
        assertThat(turn.extras.actions.single().refresh).containsExactly("workouts", "week", "today")
        assertThat((s.actions.of(TEST_USER).single().payload as WorkoutNewPayload).schedule?.time).isEqualTo(LocalTime.of(16, 30))
        assertThat(s.workouts.of(TEST_USER)).describedAs("nothing before the tap").isEmpty()
        assertThat(s.today().map { it.title }).containsExactly("Basketbal")

        s.tapAll()

        assertThat(s.status(0)).isEqualTo(ActionStatus.DONE)
        val created = s.workouts.of(TEST_USER).single()
        val items = s.today()
        assertThat(items.map { it.start.toString() to it.title }).containsExactly("16:30" to "Bovenlichaam", "21:00" to "Basketbal")
        assertThat(items.first()).matches { it.occurrenceId?.startsWith("ov:") == true && it.workoutId == created.id && it.minutes == 50 && it.kind == PlannedKind.STRENGTH }
        assertThat(s.world.plans.plansOfWeek(TEST_USER, WEEK)).describedAs("no plan was created").isEmpty()
    }

    @Test
    fun `a card without a schedule keeps its old shape and only saves the workout`() {
        val s = setup(call("propose_workout", """{"name":"Bovenlichaam","kind":"STRENGTH","minutes":50,"steps":$steps}"""))

        val turn = s.say()
        s.tapAll()

        assertThat(turn.extras.actions.single().refresh).containsExactly("workouts")
        assertThat(turn.extras.actions.single().lines).hasSize(1)
        assertThat(s.workouts.of(TEST_USER)).hasSize(1)
        assertThat(s.world.overrides.of(TEST_USER)).isEmpty()
    }

    @Test
    fun `a schedule outside this week or without a time is refused and prepares no card`() {
        val s = setup(
            call("propose_workout", """{"name":"A","kind":"STRENGTH","minutes":50,"steps":$steps,"schedule":{"date":"2026-12-07","time":"16:30"}}""", "nextweek"),
            call("propose_workout", """{"name":"B","kind":"STRENGTH","minutes":50,"steps":$steps,"schedule":{"date":"2026-11-30","time":"16:30"}}""", "yesterday"),
            call("propose_workout", """{"name":"C","kind":"STRENGTH","minutes":50,"steps":$steps,"schedule":{"date":"today"}}""", "notime"),
        )

        s.say()

        assertThat(s.results().map { it.isError }).containsOnly(true)
        assertThat(s.results().map { it.json }).allMatch { it.contains("INVALID_SCHEDULE") }
        assertThat(s.actions.rows).isEmpty()
    }

    @Test
    fun `a scheduled card tapped after the day has moved on is FAILED and nothing is scheduled`() {
        val s = setup(call("propose_workout", """{"name":"Bovenlichaam","kind":"STRENGTH","minutes":50,"steps":$steps,"schedule":{"date":"today","time":"16:30"}}"""))
        s.say()
        s.world.clock.now = instantAt(day(2), "08:00")

        s.tapAll()

        assertThat(s.status(0)).isEqualTo(ActionStatus.FAILED)
        assertThat(s.world.overrides.of(TEST_USER)).isEmpty()
    }

    // ------------------------------------------------------------------------------------------------ 4: the prompt

    @Test
    fun `the prompt asks for the cards that make a change of today real, in the person's time, and never promises scheduling without a schedule`() {
        val withBuilder = setup()
        withBuilder.say()
        val without = setup(withBuilder = false)
        without.say()

        val system = withBuilder.model.requests[0].system
        assertThat(system).contains(TodayChangePrompts.RULE, TodayChangePrompts.NEW_SESSION)
        assertThat(TodayChangePrompts.RULE).contains("in that same turn", "SKIPPED", "\"half 5\" is 16:30", "never say that you see no session")
        assertThat(TodayChangePrompts.NEW_SESSION).contains("WITH schedule", "WITHOUT schedule", "never say that tapping it plans it")
        assertThat(without.model.requests[0].system).contains(TodayChangePrompts.RULE).doesNotContain(TodayChangePrompts.NEW_SESSION)
    }
}
