package dev.opencoach.core.coach

import dev.opencoach.core.TEST_USER
import dev.opencoach.core.model.BodyPart
import dev.opencoach.core.food.FakeFoodRepository
import dev.opencoach.core.food.FakePlannedMeals
import dev.opencoach.core.food.FakeProductSource
import dev.opencoach.core.food.FoodProductService
import dev.opencoach.core.food.FoodService
import dev.opencoach.core.insights.FakeInsightsQueries
import dev.opencoach.core.journal.FakeClosedQuestions
import dev.opencoach.core.journal.FakeJournalQueries
import dev.opencoach.core.journal.FakeJournalRepository
import dev.opencoach.core.journal.JournalDayRef
import dev.opencoach.core.journal.JournalItem
import dev.opencoach.core.journal.JournalService
import dev.opencoach.core.planner.FakeCoachActions
import dev.opencoach.core.planner.FakeRecipes
import dev.opencoach.core.plan.PlanWorkout
import dev.opencoach.core.planner.PlannerWorld
import dev.opencoach.core.planner.WEEK
import dev.opencoach.core.plan.WorkoutStatus
import dev.opencoach.core.planner.content
import dev.opencoach.core.planner.day
import dev.opencoach.core.planner.instantAt
import dev.opencoach.core.planner.workout
import dev.opencoach.core.notify.emptyNotificationService
import dev.opencoach.core.shared.NestedTransaction
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneOffset

/** ADR 0025 A11 and A13: the JOURNAL and WORKOUT_STATUS taps, with in-memory fakes and a clock the test moves. */
class CoachHubTapTest {
    private val world = PlannerWorld().also { it.clock.now = instantAt(day(0), "23:50") }
    private val journalRepo = FakeJournalRepository()
    private val journal = JournalService(journalRepo, FakeJournalQueries(), FakeInsightsQueries(), FakeClosedQuestions(), world.clock, ZoneOffset.UTC)
    private val foodRepo = FakeFoodRepository()
    private val food = FoodService(foodRepo, FakePlannedMeals(), FakeRecipes(emptyList()), FoodProductService(foodRepo, FakeProductSource(), world.clock), world.clock, ZoneOffset.UTC, world.profiles)
    private val actions = FakeCoachActions()
    private val service = CoachActionService(
        actions, food, world.profiles.changes, world.clock, ZoneOffset.UTC, NestedTransaction { it() },
        journal = journal, planner = world.planner, plans = world.plans, notifications = emptyNotificationService(world.profiles, world.clock),
    )

    private fun card(payload: ActionPayload) = actions.insert(TEST_USER, 1, payload, world.clock.now)

    private fun tap(payload: ActionPayload): CoachAction {
        val id = card(payload).id
        service.accept(TEST_USER, id)
        return actions.of(TEST_USER).first { it.id == id }
    }

    private fun logged(date: LocalDate, item: JournalItem) = journalRepo.entriesIn(TEST_USER, date, date).firstOrNull { it.item == item }

    // ------------------------------------------------------------------------------------------------ JOURNAL (A13 c, e)

    @Test
    fun `a journal card without time or parts keeps the time and parts already logged, and one that adds nothing is nothing new`() {
        journal.put(TEST_USER, JournalDayRef.TODAY, JournalItem.PHYSIO, LocalTime.of(9, 0), listOf(BodyPart.LOWER_BACK))

        val same = tap(JournalPayload(day(0), JournalItem.PHYSIO, null, emptyList()))

        assertThat(same).matches { it.status == ActionStatus.DONE && it.errorCode == ActionCards.NOTHING_NEW }
        assertThat(logged(day(0), JournalItem.PHYSIO)).matches { it != null && it.time == LocalTime.of(9, 0) && it.parts == listOf(BodyPart.LOWER_BACK) }
    }

    @Test
    fun `a journal card with a new time replaces only the time, one with new parts replaces only the parts`() {
        journal.put(TEST_USER, JournalDayRef.TODAY, JournalItem.PHYSIO, LocalTime.of(9, 0), listOf(BodyPart.LOWER_BACK))

        val timed = tap(JournalPayload(day(0), JournalItem.PHYSIO, LocalTime.of(10, 30), emptyList()))
        assertThat(timed).matches { it.status == ActionStatus.DONE && it.errorCode == null }
        assertThat(logged(day(0), JournalItem.PHYSIO)).matches { it != null && it.time == LocalTime.of(10, 30) && it.parts == listOf(BodyPart.LOWER_BACK) }

        tap(JournalPayload(day(0), JournalItem.PHYSIO, null, listOf(BodyPart.KNEE_LEFT)))
        assertThat(logged(day(0), JournalItem.PHYSIO)).matches { it != null && it.time == LocalTime.of(10, 30) && it.parts == listOf(BodyPart.KNEE_LEFT) }
    }

    @Test
    fun `a journal card for an item not logged yet writes it with what the card says`() {
        val done = tap(JournalPayload(day(0), JournalItem.SAUNA, LocalTime.of(20, 0), emptyList()))

        assertThat(done).matches { it.status == ActionStatus.DONE && it.errorCode == null }
        assertThat(logged(day(0), JournalItem.SAUNA)).matches { it != null && it.time == LocalTime.of(20, 0) }
    }

    @Test
    fun `a journal card made today and tapped after midnight is written to yesterday, tapped two days later it is FAILED`() {
        val made = card(JournalPayload(day(0), JournalItem.SAUNA, null, emptyList()))
        val tooLate = card(JournalPayload(day(0), JournalItem.ALCOHOL, null, emptyList()))
        world.clock.now = instantAt(day(1), "00:10")

        service.accept(TEST_USER, made.id)

        assertThat(actions.of(TEST_USER).first { it.id == made.id }.status).isEqualTo(ActionStatus.DONE)
        assertThat(logged(day(0), JournalItem.SAUNA)).describedAs("the day of the card, now yesterday").isNotNull()
        assertThat(logged(day(1), JournalItem.SAUNA)).isNull()

        world.clock.now = instantAt(day(2), "08:00")
        service.accept(TEST_USER, tooLate.id)

        assertThat(actions.of(TEST_USER).first { it.id == tooLate.id }.status).isEqualTo(ActionStatus.FAILED)
        assertThat(logged(day(0), JournalItem.ALCOHOL)).isNull()
    }

    // ------------------------------------------------------------------------------------------------ WORKOUT_STATUS (A13 d)

    private fun acceptedWorkout(w: PlanWorkout): Long {
        val id = world.plans.createGenerating(TEST_USER, WEEK, world.clock.now)!!
        world.plans.complete(TEST_USER, id, content(w), world.clock.now)
        world.plans.accept(TEST_USER, id, world.clock.now)
        return world.plans.workouts(TEST_USER, id).single().id
    }

    @Test
    fun `a workout status card is DONE when the workout is as the card saw it, FAILED when its date or title changed`() {
        val id = acceptedWorkout(workout(day(0), title = "Duurloop"))

        val moved = tap(WorkoutStatusPayload(id, "Duurloop", day(-1), WorkoutStatus.DONE))
        val renamed = tap(WorkoutStatusPayload(id, "Intervallen", day(0), WorkoutStatus.DONE))
        assertThat(moved.status).isEqualTo(ActionStatus.FAILED)
        assertThat(renamed.status).isEqualTo(ActionStatus.FAILED)
        assertThat(world.plans.workout(TEST_USER, id)!!.workout.status).isEqualTo(WorkoutStatus.PLANNED)

        val ok = tap(WorkoutStatusPayload(id, "Duurloop", day(0), WorkoutStatus.DONE))
        assertThat(ok.status).isEqualTo(ActionStatus.DONE)
        assertThat(world.plans.workout(TEST_USER, id)!!.workout.status).isEqualTo(WorkoutStatus.DONE)
    }
}
