package dev.opencoach.core.planner

import dev.opencoach.core.journal.EntrySource
import dev.opencoach.core.journal.JournalEntry
import dev.opencoach.core.journal.JournalItem
import dev.opencoach.core.TEST_USER
import dev.opencoach.core.coach.FakeLanguageModel
import dev.opencoach.core.plan.PlannedKind
import dev.opencoach.core.plan.WorkoutStatus
import dev.opencoach.core.workout.FakeWorkoutQueries
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.time.LocalDate
import java.time.LocalTime

/** ADR 0021 section 4.1 and R9: automatic DONE matching. */
class DoneMatcherTest {
    private val today = day(2)

    private fun item(id: Long, date: LocalDate = day(1), kind: PlannedKind = PlannedKind.RUN, start: String = "18:00", status: WorkoutStatus = WorkoutStatus.PLANNED, manual: Boolean = false, activityId: Long? = null) =
        workout(date, kind, start = start, id = id).copy(status = status, statusManual = manual, activityId = activityId)

    private fun act(id: Long, typeKey: String, date: LocalDate = day(1), start: String = "18:10") = MatchActivity(id, date, typeKey, LocalTime.parse(start))

    @Test
    fun `an activity of a matching type on the same local date marks the item DONE and the item keeps the activity`() {
        val out = DoneMatcher.match(listOf(item(1)), listOf(act(10, "treadmill_running")), emptySet(), today)
        assertThat(out).containsExactly(MatchResult(1, WorkoutStatus.DONE, 10))
    }

    @Test
    fun `a different type or a different date does not match`() {
        val out = DoneMatcher.match(listOf(item(1)), listOf(act(10, "cycling"), act(11, "running", date = day(0))), emptySet(), today)
        assertThat(out).isEmpty()
    }

    @Test
    fun `one activity matches one item only, the item with the earliest planned start first`() {
        val items = listOf(item(1, start = "19:00"), item(2, start = "07:00"))
        val out = DoneMatcher.match(items, listOf(act(10, "running")), emptySet(), today)
        assertThat(out).containsExactly(MatchResult(2, WorkoutStatus.DONE, 10))
    }

    @Test
    fun `two activities match two items`() {
        val items = listOf(item(1, start = "07:00"), item(2, start = "19:00"))
        val out = DoneMatcher.match(items, listOf(act(10, "running", start = "19:05"), act(11, "trail_running", start = "07:05")), emptySet(), today)
        assertThat(out).containsExactlyInAnyOrder(MatchResult(1, WorkoutStatus.DONE, 11), MatchResult(2, WorkoutStatus.DONE, 10))
    }

    @Test
    fun `a manual status always wins, and its activity is not offered to another item`() {
        val items = listOf(item(1, manual = true, status = WorkoutStatus.SKIPPED), item(2, start = "19:00", manual = true, status = WorkoutStatus.DONE, activityId = 10), item(3, start = "20:00"))
        val out = DoneMatcher.match(items, listOf(act(10, "running")), emptySet(), today)
        assertThat(out).isEmpty()
    }

    @Test
    fun `a MOBILITY item is also matched by a stretching journal entry of its date, once a day`() {
        val items = listOf(item(1, kind = PlannedKind.MOBILITY, start = "07:00"), item(2, kind = PlannedKind.MOBILITY, start = "21:00"))
        val out = DoneMatcher.match(items, emptyList(), setOf(day(1)), today)
        assertThat(out).containsExactly(MatchResult(1, WorkoutStatus.DONE, null))
    }

    @Test
    fun `yoga counts for YOGA and for MOBILITY, an OTHER item never matches`() {
        val yoga = DoneMatcher.match(listOf(item(1, kind = PlannedKind.YOGA)), listOf(act(10, "yoga")), emptySet(), today)
        assertThat(yoga).containsExactly(MatchResult(1, WorkoutStatus.DONE, 10))
        val mobility = DoneMatcher.match(listOf(item(1, kind = PlannedKind.MOBILITY)), listOf(act(10, "pilates")), emptySet(), today)
        assertThat(mobility).containsExactly(MatchResult(1, WorkoutStatus.DONE, 10))
        assertThat(DoneMatcher.match(listOf(item(1, kind = PlannedKind.OTHER)), listOf(act(10, "running")), emptySet(), today)).isEmpty()
    }

    @Test
    fun `a DONE item whose activity is gone goes back to PLANNED, an item that is already right is not listed`() {
        val gone = DoneMatcher.match(listOf(item(1, status = WorkoutStatus.DONE, activityId = 10)), emptyList(), emptySet(), today)
        assertThat(gone).containsExactly(MatchResult(1, WorkoutStatus.PLANNED, null))
        val same = DoneMatcher.match(listOf(item(1, status = WorkoutStatus.DONE, activityId = 10)), listOf(act(10, "running")), emptySet(), today)
        assertThat(same).isEmpty()
    }

    @Test
    fun `a MOVED item whose activity is gone goes back to MOVED, not to PLANNED`() {
        val moved = item(1, status = WorkoutStatus.DONE, activityId = 10).copy(moved = true)
        assertThat(DoneMatcher.match(listOf(moved), emptyList(), emptySet(), today)).containsExactly(MatchResult(1, WorkoutStatus.MOVED, null))
    }

    @Test
    fun `a future item is not matched`() {
        assertThat(DoneMatcher.match(listOf(item(1, date = day(4))), listOf(act(10, "running", date = day(4))), emptySet(), today)).isEmpty()
    }

    @Test
    fun `the tracker marks accepted items DONE after a sync from stored activities and journal entries, one activity one item`() {
        val world = PlannerWorld(model = FakeLanguageModel { _, _ -> error("no model") })
        world.clock.now = instantAt(day(2), "20:00")
        val planId = world.plans.createGenerating(TEST_USER, WEEK, world.clock.now)!!
        world.plans.complete(TEST_USER, planId, content(workout(day(1), PlannedKind.RUN), workout(day(1), PlannedKind.RUN, start = "20:00"), workout(day(0), PlannedKind.MOBILITY, minutes = 20)), world.clock.now)
        val accepted = world.plans.accept(TEST_USER, planId, world.clock.now)
        assertThat(accepted).isNotNull()
        world.workouts.activities += dev.opencoach.core.workout.workout(id = 5, start = "${day(1)}T18:30:00Z", typeKey = "running")
        val journal = dev.opencoach.core.journal.FakeJournalRepository().also {
            it.upsert(TEST_USER, JournalEntry(day(0), JournalItem.STRETCHING, null, emptyList(), EntrySource.USER, null, world.clock.now, world.clock.now))
        }
        val tracker = PlanTracker(world.plans, world.workouts, journal, world.clock, ZONE)

        assertThat(tracker.syncDone(TEST_USER)).isEqualTo(2)

        val items = world.plans.workouts(TEST_USER, planId)
        assertThat(items.filter { it.status == WorkoutStatus.DONE }.map { it.kind to it.activityId }).containsExactlyInAnyOrder(PlannedKind.RUN to 5L, PlannedKind.MOBILITY to null)
        assertThat(items.count { it.status == WorkoutStatus.PLANNED }).isEqualTo(1)
        assertThat(tracker.syncDone(TEST_USER)).isZero() // idempotent
    }
}
