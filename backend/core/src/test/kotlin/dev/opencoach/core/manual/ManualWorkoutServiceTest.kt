package dev.opencoach.core.manual

import dev.opencoach.core.OTHER_USER
import dev.opencoach.core.TEST_USER
import dev.opencoach.core.garmin.GarminConnectedException
import dev.opencoach.core.garmin.GarminMode
import dev.opencoach.core.onboarding.FakeGarminModes
import dev.opencoach.core.plan.PlannedKind
import dev.opencoach.core.planner.PlanItems
import dev.opencoach.core.planner.PlannerWorld
import dev.opencoach.core.plan.WorkoutStatus
import dev.opencoach.core.planner.WEEK
import dev.opencoach.core.planner.clockAt
import dev.opencoach.core.planner.content
import dev.opencoach.core.planner.day
import dev.opencoach.core.planner.workout
import dev.opencoach.core.shared.TransactionRunner
import dev.opencoach.core.workout.InvalidManualWorkoutException
import dev.opencoach.core.workout.ManualWorkoutField
import dev.opencoach.core.workout.ManualWorkoutInput
import dev.opencoach.core.workout.ManualWorkoutNotFoundException
import dev.opencoach.core.workout.ManualWorkoutService
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import java.time.LocalDate
import java.time.ZoneOffset

/** ADR 0033 section 5.5 and 9: the manual workout rules (ranges, mode, the plan link and its revert) on in-memory fakes. */
class ManualWorkoutServiceTest {
    private val today: LocalDate = day(2)
    private val world = PlannerWorld(clock = clockAt(day(2), "12:00")).apply { enable() }
    private val manual = FakeManualWorkouts()
    private val modes = FakeGarminModes(GarminMode.NONE)
    private val service = ManualWorkoutService(
        manual, modes, PlanItems(world.plans, world.planner, world.occurrences),
        object : TransactionRunner { override fun <T> run(block: () -> T): T = block() }, world.clock, ZoneOffset.UTC,
    )

    private fun input(
        date: Any? = today.toString(), kind: Any? = "RUN", title: Any? = null, minutes: Any? = 35, intensity: Any? = "NORMAL", distanceKm: Any? = 5.2, planItem: Any? = null,
    ) = ManualWorkoutInput(date, kind, title, minutes, intensity, distanceKm, planItem)

    private fun refused(field: ManualWorkoutField, block: () -> Unit) {
        assertThatThrownBy(block).isInstanceOfSatisfying(InvalidManualWorkoutException::class.java) { assertThat(it.field).isEqualTo(field) }
        assertThat(manual.rows).describedAs("a refused workout stores nothing").isEmpty()
    }

    /** An ACCEPTED plan of the week with two items: [PLANNED] on day(1) and on day(2). Returns their ids. */
    private fun acceptedPlan(firstMoved: Boolean = false): Pair<Long, Long> {
        val now = world.clock.instant()
        val planId = checkNotNull(world.plans.createGenerating(TEST_USER, WEEK, now))
        // a moved item (an accepted move) is MOVED with the `moved` mark, until it is done
        val first = workout(day(1), PlannedKind.RUN).let { if (firstMoved) it.copy(status = WorkoutStatus.MOVED, moved = true) else it }
        world.plans.complete(TEST_USER, planId, content(first, workout(day(2), PlannedKind.RUN)), now)
        world.plans.accept(TEST_USER, planId, now)
        val ids = world.plans.workouts(TEST_USER, planId).sortedBy { it.date }.map { it.id }
        return ids[0] to ids[1]
    }

    private fun statusOf(id: Long): WorkoutStatus = checkNotNull(world.plans.workout(TEST_USER, id)).workout.status

    // ------------------------------------------------------------------------------------------------ the fields

    @Test
    fun `a valid workout is stored with rounded distance and a trimmed title`() {
        val saved = service.create(TEST_USER, input(title = "  Ochtendloop ", distanceKm = 5.204))

        assertThat(saved.title).isEqualTo("Ochtendloop")
        assertThat(saved.distanceKm).isEqualTo(5.2)
        assertThat(manual.rows).hasSize(1)
    }

    @Test
    fun `every field is judged and the one that is wrong is named`() {
        refused(ManualWorkoutField.DATE) { service.create(TEST_USER, input(date = today.plusDays(1).toString())) }
        refused(ManualWorkoutField.DATE) { service.create(TEST_USER, input(date = today.minusDays(32).toString())) }
        refused(ManualWorkoutField.DATE) { service.create(TEST_USER, input(date = "yesterday")) }
        refused(ManualWorkoutField.DATE) { service.create(TEST_USER, input(date = null)) }
        refused(ManualWorkoutField.KIND) { service.create(TEST_USER, input(kind = "REST")) }
        refused(ManualWorkoutField.KIND) { service.create(TEST_USER, input(kind = null)) }
        refused(ManualWorkoutField.MINUTES) { service.create(TEST_USER, input(minutes = 0)) }
        refused(ManualWorkoutField.MINUTES) { service.create(TEST_USER, input(minutes = 601)) }
        refused(ManualWorkoutField.MINUTES) { service.create(TEST_USER, input(minutes = 35.5)) }
        refused(ManualWorkoutField.MINUTES) { service.create(TEST_USER, input(minutes = "35")) }
        refused(ManualWorkoutField.INTENSITY) { service.create(TEST_USER, input(intensity = "REST")) }
        refused(ManualWorkoutField.INTENSITY) { service.create(TEST_USER, input(intensity = null)) }
        refused(ManualWorkoutField.DISTANCE_KM) { service.create(TEST_USER, input(distanceKm = 0.05)) }
        refused(ManualWorkoutField.DISTANCE_KM) { service.create(TEST_USER, input(distanceKm = 300.5)) }
        refused(ManualWorkoutField.DISTANCE_KM) { service.create(TEST_USER, input(distanceKm = "5")) }
        refused(ManualWorkoutField.TITLE) { service.create(TEST_USER, input(title = "x".repeat(61))) }
        refused(ManualWorkoutField.TITLE) { service.create(TEST_USER, input(title = "a\nb")) }
        refused(ManualWorkoutField.TITLE) { service.create(TEST_USER, input(title = 7)) }
        refused(ManualWorkoutField.PLAN_ITEM) { service.create(TEST_USER, input(planItem = "x")) }
        refused(ManualWorkoutField.PLAN_ITEM) { service.create(TEST_USER, input(planItem = 0)) }
    }

    @Test
    fun `the limits themselves are accepted`() {
        service.create(TEST_USER, input(date = today.minusDays(31).toString(), minutes = 1, distanceKm = 0.1))
        service.create(TEST_USER, input(date = today.toString(), minutes = 600, distanceKm = 300.0, title = "x".repeat(60)))

        assertThat(manual.rows).hasSize(2)
    }

    @Test
    fun `a distance only goes with run, cycling, walk or swim`() {
        for (kind in listOf("STRENGTH", "BASKETBALL", "YOGA", "MOBILITY", "OTHER")) {
            refused(ManualWorkoutField.DISTANCE_KM) { service.create(TEST_USER, input(kind = kind, distanceKm = 3.0)) }
        }
        for (kind in listOf("RUN", "CYCLING", "WALK", "SWIM")) service.create(TEST_USER, input(kind = kind, distanceKm = 3.0))
        service.create(TEST_USER, input(kind = "STRENGTH", distanceKm = null))

        assertThat(manual.rows).hasSize(5)
    }

    @Test
    fun `a blank title is stored as none`() {
        assertThat(service.create(TEST_USER, input(title = "   ")).title).isNull()
    }

    // ------------------------------------------------------------------------------------------------ mode and check order

    @Test
    fun `create and edit are closed while a Garmin is connected, before any field is judged, and delete still works`() {
        val saved = service.create(TEST_USER, input())
        modes.modes[TEST_USER] = GarminMode.CONNECTED

        assertThatThrownBy { service.create(TEST_USER, input(minutes = 0)) }.isInstanceOf(GarminConnectedException::class.java)
        assertThatThrownBy { service.update(TEST_USER, saved.id, input()) }.isInstanceOf(GarminConnectedException::class.java)
        assertThatThrownBy { service.update(TEST_USER, 999, input(minutes = 0)) }.describedAs("409 comes before 400 and 404").isInstanceOf(GarminConnectedException::class.java)

        service.delete(TEST_USER, saved.id)
        assertThat(manual.rows).isEmpty()
    }

    @Test
    fun `an edit changes the fields but not the plan link, and judges fields before the id`() {
        val (item, _) = acceptedPlan()
        val saved = service.create(TEST_USER, input(date = day(1).toString(), planItem = item))

        val edited = service.update(TEST_USER, saved.id, input(date = day(1).toString(), minutes = 50, planItem = 12345))

        assertThat(edited.minutes).isEqualTo(50)
        assertThat(edited.planItem).describedAs("planItem is ignored on edit").isEqualTo(item)
        assertThatThrownBy { service.update(TEST_USER, 999, input(minutes = 0)) }
            .isInstanceOfSatisfying(InvalidManualWorkoutException::class.java) { assertThat(it.field).isEqualTo(ManualWorkoutField.MINUTES) }
        assertThatThrownBy { service.update(TEST_USER, 999, input()) }.isInstanceOf(ManualWorkoutNotFoundException::class.java)
    }

    @Test
    fun `another user's workout can be neither edited nor deleted`() {
        val saved = service.create(TEST_USER, input())

        assertThatThrownBy { service.update(OTHER_USER, saved.id, input()) }.isInstanceOf(ManualWorkoutNotFoundException::class.java)
        assertThatThrownBy { service.delete(OTHER_USER, saved.id) }.isInstanceOf(ManualWorkoutNotFoundException::class.java)
        assertThat(service.list(OTHER_USER)).isEmpty()
        assertThat(manual.rows).hasSize(1)
    }

    // ------------------------------------------------------------------------------------------------ the plan link

    @Test
    fun `entering a workout from a plan item sets that item DONE and stores the link, a workout without planItem touches no item`() {
        val (first, second) = acceptedPlan()

        val saved = service.create(TEST_USER, input(date = day(1).toString(), planItem = first))
        service.create(TEST_USER, input(date = day(2).toString()))

        assertThat(saved.planItem).isEqualTo(first)
        assertThat(statusOf(first)).isEqualTo(WorkoutStatus.DONE)
        assertThat(statusOf(second)).describedAs("a manual workout marks only the item it was entered from").isEqualTo(WorkoutStatus.PLANNED)
    }

    @Test
    fun `a plan item that is on another date, done already, unknown or another user's is refused and nothing changes`() {
        val (first, second) = acceptedPlan()
        service.create(TEST_USER, input(date = day(1).toString(), planItem = first))

        refused2(ManualWorkoutField.PLAN_ITEM) { service.create(TEST_USER, input(date = day(2).toString(), planItem = first)) }
        refused2(ManualWorkoutField.PLAN_ITEM) { service.create(TEST_USER, input(date = day(1).toString(), planItem = first)) }
        refused2(ManualWorkoutField.PLAN_ITEM) { service.create(TEST_USER, input(date = day(1).toString(), planItem = second)) }
        refused2(ManualWorkoutField.PLAN_ITEM) { service.create(TEST_USER, input(date = day(2).toString(), planItem = 424242)) }
        refused2(ManualWorkoutField.PLAN_ITEM) { service.create(TEST_USER, input(date = day(2).toString(), planItem = -5)) }
        refused2(ManualWorkoutField.PLAN_ITEM) { service.create(OTHER_USER, input(date = day(2).toString(), planItem = second)) }

        assertThat(statusOf(second)).isEqualTo(WorkoutStatus.PLANNED)
        assertThat(manual.rows).hasSize(1)
    }

    private fun refused2(field: ManualWorkoutField, block: () -> Unit) {
        assertThatThrownBy(block).isInstanceOfSatisfying(InvalidManualWorkoutException::class.java) { assertThat(it.field).isEqualTo(field) }
    }

    @Test
    fun `deleting the workout returns a still DONE item to PLANNED`() {
        val (first, _) = acceptedPlan()
        val saved = service.create(TEST_USER, input(date = day(1).toString(), planItem = first))

        service.delete(TEST_USER, saved.id)

        assertThat(statusOf(first)).isEqualTo(WorkoutStatus.PLANNED)
    }

    @Test
    fun `deleting the workout returns a DONE item that was moved to MOVED`() {
        val (first, _) = acceptedPlan(firstMoved = true)
        assertThat(statusOf(first)).isEqualTo(WorkoutStatus.MOVED)
        val saved = service.create(TEST_USER, input(date = day(1).toString(), planItem = first))
        assertThat(statusOf(first)).isEqualTo(WorkoutStatus.DONE)

        service.delete(TEST_USER, saved.id)

        assertThat(statusOf(first)).isEqualTo(WorkoutStatus.MOVED)
    }

    @Test
    fun `deleting the workout leaves an item the person re-planned or skipped since alone`() {
        val (first, second) = acceptedPlan()
        val a = service.create(TEST_USER, input(date = day(1).toString(), planItem = first))
        val b = service.create(TEST_USER, input(date = day(2).toString(), planItem = second))
        world.plans.setWorkoutStatus(TEST_USER, first, WorkoutStatus.SKIPPED)
        world.plans.setWorkoutStatus(TEST_USER, second, WorkoutStatus.PLANNED)

        service.delete(TEST_USER, a.id)
        service.delete(TEST_USER, b.id)

        assertThat(statusOf(first)).describedAs("skipped stays skipped").isEqualTo(WorkoutStatus.SKIPPED)
        assertThat(statusOf(second)).isEqualTo(WorkoutStatus.PLANNED)
    }

    // ------------------------------------------------------------------------------------------------ editing a linked workout (E27)

    @Test
    fun `an edit that changes the date unlinks and returns the still DONE item to PLANNED`() {
        val (first, _) = acceptedPlan()
        val saved = service.create(TEST_USER, input(date = day(1).toString(), planItem = first))

        val edited = service.update(TEST_USER, saved.id, input(date = day(2).toString()))

        assertThat(edited.date).isEqualTo(day(2))
        assertThat(edited.planItem).isNull()
        assertThat(manual.rows.getValue(TEST_USER to saved.id).planItem).isNull()
        assertThat(statusOf(first)).isEqualTo(WorkoutStatus.PLANNED)
        // and a later delete touches the item no more
        world.plans.setWorkoutStatus(TEST_USER, first, WorkoutStatus.DONE)
        service.delete(TEST_USER, saved.id)
        assertThat(statusOf(first)).describedAs("no link left to revert").isEqualTo(WorkoutStatus.DONE)
    }

    @Test
    fun `an edit that changes the date returns a DONE item that was moved to MOVED`() {
        val (first, _) = acceptedPlan(firstMoved = true)
        val saved = service.create(TEST_USER, input(date = day(1).toString(), planItem = first))

        service.update(TEST_USER, saved.id, input(date = day(0).toString()))

        assertThat(statusOf(first)).isEqualTo(WorkoutStatus.MOVED)
    }

    @Test
    fun `an edit of kind, minutes, intensity, distance or title keeps the link and the item DONE`() {
        val (first, _) = acceptedPlan()
        val saved = service.create(TEST_USER, input(date = day(1).toString(), planItem = first))

        val edited = service.update(
            TEST_USER, saved.id, input(date = day(1).toString(), kind = "CYCLING", title = "Fiets", minutes = 90, intensity = "EASY", distanceKm = 30.0),
        )

        assertThat(edited.kind).isEqualTo(PlannedKind.CYCLING)
        assertThat(edited.planItem).isEqualTo(first)
        assertThat(statusOf(first)).isEqualTo(WorkoutStatus.DONE)
    }

    @Test
    fun `an edit that changes the date unlinks but leaves an item the person re-planned or skipped since alone`() {
        val (first, second) = acceptedPlan()
        val a = service.create(TEST_USER, input(date = day(1).toString(), planItem = first))
        val b = service.create(TEST_USER, input(date = day(2).toString(), planItem = second))
        world.plans.setWorkoutStatus(TEST_USER, first, WorkoutStatus.SKIPPED)
        world.plans.setWorkoutStatus(TEST_USER, second, WorkoutStatus.PLANNED)

        service.update(TEST_USER, a.id, input(date = day(0).toString()))
        service.update(TEST_USER, b.id, input(date = day(1).toString()))

        assertThat(statusOf(first)).isEqualTo(WorkoutStatus.SKIPPED)
        assertThat(statusOf(second)).isEqualTo(WorkoutStatus.PLANNED)
        assertThat(manual.rows.values.map { it.planItem }).containsOnlyNulls()
    }

    @Test
    fun `an edit refused for a field or a mode changes neither the link nor the item`() {
        val (first, _) = acceptedPlan()
        val saved = service.create(TEST_USER, input(date = day(1).toString(), planItem = first))

        assertThatThrownBy { service.update(TEST_USER, saved.id, input(date = day(2).toString(), minutes = 0)) }.isInstanceOf(InvalidManualWorkoutException::class.java)
        modes.default = GarminMode.CONNECTED
        assertThatThrownBy { service.update(TEST_USER, saved.id, input(date = day(2).toString())) }.isInstanceOf(GarminConnectedException::class.java)

        assertThat(manual.rows.getValue(TEST_USER to saved.id).planItem).isEqualTo(first)
        assertThat(statusOf(first)).isEqualTo(WorkoutStatus.DONE)
    }

    @Test
    fun `deleting a linked workout whose plan item is gone still deletes it`() {
        val (first, _) = acceptedPlan()
        val saved = service.create(TEST_USER, input(date = day(1).toString(), planItem = first))
        manual.rows[TEST_USER to saved.id] = saved.copy(planItem = 777_777)

        service.delete(TEST_USER, saved.id)

        assertThat(manual.rows).isEmpty()
    }

    @Test
    fun `the list is newest first and never holds another user's workouts`() {
        service.create(TEST_USER, input(date = day(1).toString()))
        val newest = service.create(TEST_USER, input(date = day(2).toString()))
        service.create(OTHER_USER, input(date = day(2).toString(), title = "B-secret-title"))

        val mine = service.list(TEST_USER)

        assertThat(mine.map { it.id }.first()).isEqualTo(newest.id)
        assertThat(mine).hasSize(2)
        assertThat(mine.mapNotNull { it.title }).doesNotContain("B-secret-title")
    }
}
