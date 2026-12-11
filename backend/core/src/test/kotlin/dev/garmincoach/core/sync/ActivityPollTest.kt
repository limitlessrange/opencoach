package dev.garmincoach.core.sync

import dev.garmincoach.core.TEST_USER
import dev.garmincoach.core.model.ActivityDetailStatus
import dev.garmincoach.core.model.UserId
import dev.garmincoach.core.notify.TestClock
import dev.garmincoach.core.port.GarminSourceException
import dev.garmincoach.core.port.WeighInRefresh
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.Timeout
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * ADR 0001 A1 (backlog N7): `SyncService.pollActivities` and `pollActivitiesIfDue`, the daytime poll of the activity list, and its
 * failure modes (`garmin/http-failure-modes.md`): a rate limit pauses every light call of the process, a held poll calls nothing,
 * a poll writes no `sync_run` and no `sync_state`, and nothing throws.
 */
@Timeout(20)
class ActivityPollTest {
    private val source = FakeGarminDataSource()
    private val activities = FakeActivityRepository()
    private val runs = FakeSyncRunRepository()
    private val states = FakeSyncStateRepository()
    private var available: SyncAvailability = SyncAvailability.Enabled

    /** Wednesday 2 December 2026, 08:30 in Amsterdam (07:30 UTC). */
    private val clock = TestClock(Instant.parse("2026-12-02T07:30:00Z"))
    private val zone = ZoneId.of("Europe/Amsterdam")
    private val today = LocalDate.parse("2026-12-02")
    private val pause = Duration.ofSeconds(60)
    private val other = UserId(2)

    private fun service(poll: ActivityPollSettings = ActivityPollSettings()) = SyncService(
        source, FakeWellnessRepository(), activities, FakeProgressSnapshotRepository(), states, runs,
        { available }, SyncSettings(zone = zone, refreshRateLimitPause = pause, activityPoll = poll), clock,
    )

    private val service = service()

    private fun summary(id: Long, date: LocalDate, hour: Int) = activitySummary(id, date).copy(startTimeLocal = LocalDateTime.of(date, LocalTime.of(hour, 0)))

    private fun rateLimitedActivities() {
        source.beforeCall = { if (it.name == "activities") throw GarminSourceException.RateLimited("429 after the bounded back-off") }
    }

    @Test
    fun `a poll lists yesterday and today only and enriches at most three new activities, newest first`() {
        source.activities = listOf(
            summary(1, today.minusDays(2), 9), // outside the chunk
            summary(2, today.minusDays(1), 8), summary(3, today.minusDays(1), 20),
            summary(4, today, 6), summary(5, today, 7), summary(6, today, 8),
        )

        val outcome = service.pollActivities(TEST_USER)

        assertThat(outcome).isInstanceOf(PollOutcome.Done::class.java)
        assertThat(source.ranges("activities")).describedAs("one chunk, paged until an empty page: two requests")
            .containsExactly("${today.minusDays(1)}..$today offset=0", "${today.minusDays(1)}..$today offset=5")
        assertThat(activities.rows.keys).describedAs("the older activity is not stored").containsExactlyInAnyOrder(2, 3, 4, 5, 6)
        assertThat(source.callsTo("activityDetail").map { it.arg }).describedAs("3 of the 5 pending, newest first").containsExactly("6", "5", "4")
        assertThat(source.callsTo("activityFile").map { it.arg }).containsExactly("6", "5", "4")
        assertThat(source.calls.map { it.name }.toSet()).describedAs("no other stream").containsExactlyInAnyOrder("activities", "activityDetail", "activityFile")
    }

    @Test
    fun `a poll writes no sync run and no sync state`() {
        source.activities = listOf(summary(2, today, 8))

        service.pollActivities(TEST_USER)

        assertThat(runs.runs(TEST_USER)).isEmpty()
        assertThat(states.states).isEmpty()
        assertThat(states.saves).isEmpty()
        assertThat(service.isRunning).describedAs("the lock is released").isFalse()
    }

    @Test
    fun `a poll reports only the activities it inserted`() {
        source.activities = listOf(summary(2, today, 8), summary(3, today, 9))

        assertThat(service.pollActivities(TEST_USER)).isEqualTo(PollOutcome.Done(listOf(3L, 2L)))
        assertThat(service.pollActivities(TEST_USER)).describedAs("the same page again").isEqualTo(PollOutcome.Done(emptyList()))

        source.activities += summary(4, today, 10)
        assertThat(service.pollActivities(TEST_USER)).isEqualTo(PollOutcome.Done(listOf(4L)))
    }

    @Test
    fun `a 429 on the second page still reports the first page's inserts`() {
        source.activities = (1L..5L).map { summary(7000 + it, today, it.toInt() + 5) }
        source.beforeCall = { if (it.name == "activities" && it.arg.endsWith("offset=5")) throw GarminSourceException.RateLimited("429 on page two") }

        val outcome = service.pollActivities(TEST_USER)

        assertThat(outcome).isInstanceOf(PollOutcome.Failed::class.java)
        outcome as PollOutcome.Failed
        assertThat(outcome.rateLimited).isTrue()
        assertThat(outcome.inserted).describedAs("page one was stored before page two failed").containsExactlyInAnyOrder(7001L, 7002L, 7003L, 7004L, 7005L)
        assertThat(source.callsTo("activityDetail")).describedAs("a failed listing enriches nothing").isEmpty()
    }

    @Test
    fun `a poll enriches only the activities it inserted and never retries an older pending one`() {
        activities.upsertSummaries(TEST_USER, listOf(summary(1, today.minusDays(5), 9)))
        activities.recordDetailFailure(TEST_USER, 1, "earlier transient failure", 3)
        source.activities = listOf(summary(9, today, 8))

        service.pollActivities(TEST_USER)

        assertThat(source.callsTo("activityDetail").map { it.arg }).describedAs("only the new activity").containsExactly("9")
        assertThat(source.callsTo("activityFile").map { it.arg }).containsExactly("9")
        assertThat(activities.row(1).detailAttempts).describedAs("the older row keeps its one attempt, retries stay with the full run").isEqualTo(1)
        assertThat(activities.row(1).detailStatus).isEqualTo(ActivityDetailStatus.PENDING)
        assertThat(activities.row(9).detailStatus).isEqualTo(ActivityDetailStatus.DONE)
    }

    @Test
    fun `a poll while the sync lock is held is HELD and calls nothing`() {
        val inside = CountDownLatch(1)
        val release = CountDownLatch(1)
        source.beforeCall = { call ->
            if (call.name == "dailySummaries") {
                inside.countDown()
                release.await(10, TimeUnit.SECONDS)
            }
        }
        val running = CompletableFuture.supplyAsync { service.snapshotToday(TEST_USER) }
        assertThat(inside.await(10, TimeUnit.SECONDS)).isTrue()

        assertThat(service.pollActivities(other)).isEqualTo(PollOutcome.Held)
        assertThat(source.callsTo("activities")).isEmpty()

        release.countDown()
        running.get(10, TimeUnit.SECONDS)
        assertThat(service.pollActivities(other)).isInstanceOf(PollOutcome.Done::class.java)
    }

    @Test
    fun `a rate-limited poll pauses every poll and weigh-in refresh in the process`() {
        rateLimitedActivities()

        assertThat(service.pollActivities(TEST_USER)).isEqualTo(PollOutcome.Failed(rateLimited = true))
        source.beforeCall = {}
        assertThat(service.pollActivities(other)).describedAs("the second user makes no call").isEqualTo(PollOutcome.Held)
        assertThat(service.refreshWeightToday(TEST_USER)).describedAs("a refresh during the pause").isEqualTo(WeighInRefresh.FAILED)
        assertThat(source.callsTo("weight")).isEmpty()
        assertThat(source.callsTo("activities")).describedAs("only the first poll asked Garmin").hasSize(1)

        clock.now = clock.now.plus(pause)
        assertThat(service.pollActivities(other)).describedAs("the pause is over").isInstanceOf(PollOutcome.Done::class.java)
    }

    @Test
    fun `a rate-limited weigh-in refresh pauses the polls`() {
        source.beforeCall = { if (it.name == "weight") throw GarminSourceException.RateLimited("429") }

        assertThat(service.refreshWeightToday(TEST_USER)).isEqualTo(WeighInRefresh.FAILED)
        source.beforeCall = {}

        assertThat(service.pollActivities(TEST_USER)).isEqualTo(PollOutcome.Held)
        assertThat(source.callsTo("activities")).isEmpty()
        clock.now = clock.now.plus(pause)
        assertThat(service.pollActivities(TEST_USER)).isInstanceOf(PollOutcome.Done::class.java)
    }

    @Test
    fun `a full run that is rate limited starts the same pause`() {
        source.beforeCall = { if (it.name == "dailySummaries") throw GarminSourceException.RateLimited("429 after the bounded back-off") }

        val outcome = service.run(TEST_USER, SyncTrigger.MANUAL)

        assertThat((outcome as SyncOutcome.Completed).abort).isEqualTo(SyncAbort.RATE_LIMITED)
        source.beforeCall = {}
        val callsAfterRun = source.calls.size
        assertThat(service.pollActivities(TEST_USER)).isEqualTo(PollOutcome.Held)
        assertThat(service.refreshWeightToday(TEST_USER)).isEqualTo(WeighInRefresh.FAILED)
        assertThat(source.calls).describedAs("no call after the rate-limited run").hasSize(callsAfterRun)
    }

    @Test
    fun `a rejected key in a poll is a failure without a pause, and the lock is released`() {
        source.beforeCall = { throw GarminSourceException.Unauthorized("401 after one retry") }

        assertThat(service.pollActivities(TEST_USER)).describedAs("a 401 ends the poll as a plain failure (no rate-limit flag, nothing thrown); marking the key is the data source's job").isEqualTo(PollOutcome.Failed(rateLimited = false))
        source.beforeCall = {}

        assertThat(service.pollActivities(other)).describedAs("no pause for another user").isInstanceOf(PollOutcome.Done::class.java)
        assertThat(service.isRunning).isFalse()
    }

    @Test
    fun `an interrupted poll restores the flag`() {
        source.beforeCall = { throw GarminSourceException.Interrupted("interrupted") }
        try {
            assertThat(service.pollActivities(TEST_USER)).isEqualTo(PollOutcome.Held)
            assertThat(Thread.currentThread().isInterrupted).isTrue()
        } finally {
            Thread.interrupted()
        }
        assertThat(service.isRunning).isFalse()
    }

    @Test
    fun `a user sync would not run is not called`() {
        available = SyncAvailability.Disabled("No Garmin API key")

        assertThat(service.pollActivities(TEST_USER)).isEqualTo(PollOutcome.Failed(rateLimited = false))
        assertThat(source.calls).isEmpty()
    }

    @Test
    fun `a failure while enriching still reports what the list inserted`() {
        source.activities = listOf(summary(2, today, 8))
        source.beforeCall = { if (it.name == "activityDetail") throw GarminSourceException.RateLimited("429") }

        assertThat(service.pollActivities(TEST_USER)).isEqualTo(PollOutcome.Failed(rateLimited = true, inserted = listOf(2L)))
    }

    // ---- when a poll is due (A1.3)

    private fun at(local: String) {
        clock.now = LocalDateTime.parse("2026-12-02T$local").atZone(zone).toInstant()
    }

    @Test
    fun `a poll is due only inside the window in the sync zone, from inclusive and until exclusive`() {
        val calls = mutableListOf<String>()
        for (time in listOf("05:59", "06:00", "22:59", "23:00")) {
            at(time)
            val fresh = service() // no earlier attempt
            val due = fresh.pollActivitiesIfDue(TEST_USER) != null
            if (due) calls += time
        }

        assertThat(calls).containsExactly("06:00", "22:59")
    }

    @Test
    fun `the window follows local time on a DST day`() {
        // 2026-03-29: Amsterdam jumps from 02:00 to 03:00 (CET to CEST). 05:30 UTC is 07:30 local, 03:30 UTC is 05:30 local.
        clock.now = Instant.parse("2026-03-29T03:30:00Z")
        assertThat(service().pollActivitiesIfDue(TEST_USER)).describedAs("05:30 local").isNull()
        clock.now = Instant.parse("2026-03-29T04:00:00Z")
        assertThat(service().pollActivitiesIfDue(TEST_USER)).describedAs("06:00 local").isNotNull()
    }

    @Test
    fun `a user is polled at most once per interval, and not within the interval after their full run`() {
        at("10:00")
        assertThat(service.pollActivitiesIfDue(TEST_USER)).isNotNull()
        at("10:19")
        assertThat(service.pollActivitiesIfDue(TEST_USER)).describedAs("19 minutes after the poll").isNull()
        assertThat(service.pollActivitiesIfDue(other)).describedAs("another user has their own clock").isNotNull()
        at("10:20")
        assertThat(service.pollActivitiesIfDue(TEST_USER)).describedAs("exactly the interval").isNotNull()

        at("12:00")
        service.run(TEST_USER, SyncTrigger.SCHEDULED)
        at("12:19")
        assertThat(service.pollActivitiesIfDue(TEST_USER)).describedAs("the full run just did it").isNull()
        at("12:20")
        assertThat(service.pollActivitiesIfDue(TEST_USER)).isNotNull()
    }

    @Test
    fun `a held poll is no attempt, so the next tick tries again`() {
        at("10:00")
        val inside = CountDownLatch(1)
        val release = CountDownLatch(1)
        source.beforeCall = { call ->
            if (call.name == "dailySummaries") {
                inside.countDown()
                release.await(10, TimeUnit.SECONDS)
            }
        }
        val running = CompletableFuture.supplyAsync { service.snapshotToday(TEST_USER) }
        assertThat(inside.await(10, TimeUnit.SECONDS)).isTrue()

        assertThat(service.pollActivitiesIfDue(other)).isEqualTo(PollOutcome.Held)
        release.countDown()
        running.get(10, TimeUnit.SECONDS)
        source.beforeCall = {}

        at("10:05")
        assertThat(service.pollActivitiesIfDue(other)).describedAs("5 minutes later, still due").isInstanceOf(PollOutcome.Done::class.java)
    }

    @Test
    fun `a failed poll counts as an attempt`() {
        at("10:00")
        source.beforeCall = { throw GarminSourceException.Unavailable("5xx") }
        assertThat(service.pollActivitiesIfDue(TEST_USER)).isEqualTo(PollOutcome.Failed(rateLimited = false))
        source.beforeCall = {}

        at("10:05")
        assertThat(service.pollActivitiesIfDue(TEST_USER)).describedAs("the next try is an interval later").isNull()
    }

    @Test
    fun `a disabled poll is never due`() {
        at("10:00")
        assertThat(service(ActivityPollSettings(enabled = false)).pollActivitiesIfDue(TEST_USER)).isNull()
        assertThat(source.calls).isEmpty()
    }

    @Test
    fun `the poll settings reject an interval under 10 minutes, a window that wraps and too many enrichments`() {
        assertThatThrownBy { ActivityPollSettings(interval = Duration.ofMinutes(9)) }.isInstanceOf(IllegalArgumentException::class.java)
        assertThatThrownBy { ActivityPollSettings(from = LocalTime.of(23, 0), until = LocalTime.of(6, 0)) }.isInstanceOf(IllegalArgumentException::class.java)
        assertThatThrownBy { ActivityPollSettings(from = LocalTime.of(6, 0), until = LocalTime.of(6, 0)) }.isInstanceOf(IllegalArgumentException::class.java)
        assertThatThrownBy { ActivityPollSettings(maxEnrichments = 11) }.isInstanceOf(IllegalArgumentException::class.java)
        assertThat(ActivityPollSettings(interval = Duration.ofMinutes(10), maxEnrichments = 0).maxEnrichments).isZero()
    }
}
