package dev.opencoach.core.sync

import dev.opencoach.core.model.UserId
import dev.opencoach.core.sync.port.GarminDataSources
import dev.opencoach.core.sync.port.GarminSourceException
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.Timeout
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** ADR 0019 sections 3-4 and U6: one sync use case, one lock, every call for one explicit user. */
@Timeout(20)
class MultiUserSyncTest {
    private val a = UserId(1)
    private val b = UserId(2)
    private var now = Instant.parse("2026-11-18T10:00:00Z")
    private val clock = object : Clock() {
        override fun instant(): Instant = now
        override fun getZone(): ZoneId = ZoneOffset.UTC
        override fun withZone(zone: ZoneId): Clock = fixed(now, zone)
    }

    /** One fake per user: a key is only ever used for its own user's sync. */
    private val sourceA = FakeGarminDataSource().apply { steps = 1111 }
    private val sourceB = FakeGarminDataSource().apply { steps = 2222 }
    private val sources = GarminDataSources { if (it == a) sourceA else if (it == b) sourceB else error("unknown user $it") }
    private val wellness = FakeWellnessRepository()
    private val activities = FakeActivityRepository()
    private val states = FakeSyncStateRepository()
    private val runs = FakeSyncRunRepository()
    private val progress = FakeProgressSnapshotRepository()
    private val availability = mutableMapOf(a to SyncAvailability.Enabled as SyncAvailability, b to SyncAvailability.Enabled)

    private val service = SyncService(
        sources, wellness, activities, progress, states, runs,
        { availability.getValue(it) }, SyncSettings(zone = ZoneOffset.UTC, backfillDays = 3, perDayBackfillDays = 1), clock,
        streams = listOf(SyncStream.DAILY_SUMMARY, SyncStream.SLEEP, SyncStream.HEART_RATE_ZONES, SyncStream.ACTIVITIES),
    )

    private fun completed(outcome: SyncOutcome) = outcome as SyncOutcome.Completed

    @Test
    fun `each user's run uses only that user's source and stores, states and runs only that user's rows`() {
        sourceA.activities = listOf(activitySummary(10, LocalDate.parse("2026-11-17")))

        completed(service.run(a, SyncTrigger.SCHEDULED))

        assertThat(sourceA.calls).isNotEmpty()
        assertThat(sourceB.calls).isEmpty()
        assertThat(wellness.keys("dailySummaries", a)).isNotEmpty()
        assertThat(wellness.keys("dailySummaries", b)).isEmpty()
        assertThat(activities.rows(a).keys).containsExactly(10L)
        assertThat(activities.rows(b)).isEmpty()
        assertThat(states.states(a)).isNotEmpty()
        assertThat(states.states(b)).isEmpty()
        assertThat(runs.runs(a)).hasSize(1)
        assertThat(runs.runs(b)).isEmpty()
        assertThat(progress.rows(a).map { it.steps }).containsExactly(1111)

        completed(service.run(b, SyncTrigger.SCHEDULED))

        assertThat(progress.rows(b).map { it.steps }).containsExactly(2222)
        assertThat(activities.rows(b)).isEmpty()
        assertThat(service.status(a).lastRun).isEqualTo(runs.runs(a).single())
        assertThat(service.status(b).lastRun).isEqualTo(runs.runs(b).single())
        assertThat(service.status(b).lastRun?.id).isNotEqualTo(service.status(a).lastRun?.id)
    }

    @Test
    fun `a run that loses its availability between two streams stops there, FAILED and STOPPED, without later calls`() {
        sourceA.beforeCall = { if (it.name == "sleep") availability[a] = SyncAvailability.Disabled("User is disabled") }

        val outcome = completed(service.run(a, SyncTrigger.SCHEDULED))

        assertThat(outcome.abort).isEqualTo(SyncAbort.STOPPED)
        assertThat(outcome.run.status).isEqualTo(SyncRunStatus.FAILED)
        // Streams run in SyncStream order: SLEEP is followed by ACTIVITIES here.
        assertThat(outcome.run.error).isEqualTo("Stopped at ACTIVITIES: User is disabled")
        assertThat(sourceA.calls.map { it.name }.distinct()).containsExactly("dailySummaries", "sleep")
        // Not a stream failure: no stream carries the stop.
        assertThat(states.states(a).values.mapNotNull { it.lastError }).isEmpty()
    }

    @Test
    fun `Unauthorized and RateLimited end the run with an abort cause the caller can tell apart`() {
        sourceA.beforeCall = { if (it.name == "sleep") throw GarminSourceException.Unauthorized("key rejected") }
        sourceB.beforeCall = { if (it.name == "sleep") throw GarminSourceException.RateLimited("429 after retries") }

        assertThat(completed(service.run(a, SyncTrigger.SCHEDULED)).abort).isEqualTo(SyncAbort.UNAUTHORIZED)
        assertThat(completed(service.run(b, SyncTrigger.SCHEDULED)).abort).isEqualTo(SyncAbort.RATE_LIMITED)
    }

    @Test
    fun `an interrupted run ends with the INTERRUPTED cause, a complete run with none`() {
        assertThat(completed(service.run(b, SyncTrigger.SCHEDULED)).abort).isNull()

        sourceA.beforeCall = { if (it.name == "sleep") throw GarminSourceException.Interrupted("stop") }
        assertThat(completed(service.run(a, SyncTrigger.SCHEDULED)).abort).isEqualTo(SyncAbort.INTERRUPTED)
    }

    @Test
    fun `while A's run holds the lock B gets AlreadyRunning and status running is true only for A`() {
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        sourceA.beforeCall = {
            entered.countDown()
            release.await()
        }
        val first = CompletableFuture.supplyAsync { service.run(a, SyncTrigger.SCHEDULED) }
        try {
            assertThat(entered.await(5, TimeUnit.SECONDS)).isTrue()

            assertThat(service.run(b, SyncTrigger.MANUAL)).isEqualTo(SyncOutcome.AlreadyRunning)
            assertThat(service.snapshotToday(b)).isEqualTo(SnapshotOutcome.AlreadyRunning)
            assertThat(service.isRunning).isTrue()
            assertThat(service.status(a).running).isTrue()
            assertThat(service.status(b).running).isFalse()
        } finally {
            release.countDown()
        }
        assertThat(first.get(5, TimeUnit.SECONDS)).isInstanceOf(SyncOutcome.Completed::class.java)
        assertThat(service.status(a).running).isFalse()
        assertThat(sourceB.calls).isEmpty()
    }

    @Test
    fun `the snapshot back-off is per user, so A's recent attempt does not hold back B's snapshot`() {
        val maxAge = Duration.ofMinutes(55)
        val backoff = Duration.ofMinutes(15)
        sourceA.beforeCall = { throw GarminSourceException.Unavailable("down") }

        assertThat(service.snapshotIfDue(a, maxAge, backoff)).isInstanceOf(SnapshotOutcome.Failed::class.java)
        now = now.plusSeconds(60)

        assertThat(service.snapshotIfDue(a, maxAge, backoff)).isNull() // A within its own back-off
        assertThat(service.snapshotIfDue(b, maxAge, backoff)).isEqualTo(SnapshotOutcome.Recorded)
        assertThat(progress.rows(b)).hasSize(1)
        assertThat(progress.rows(a)).isEmpty()
    }

    @Test
    fun `forgetting a deleted user drops only that user's snapshot back-off`() {
        val maxAge = Duration.ofMinutes(55)
        val backoff = Duration.ofMinutes(15)
        sourceA.beforeCall = { throw GarminSourceException.Unavailable("down") }
        sourceB.beforeCall = { throw GarminSourceException.Unavailable("down") }
        assertThat(service.snapshotIfDue(a, maxAge, backoff)).isInstanceOf(SnapshotOutcome.Failed::class.java)
        assertThat(service.snapshotIfDue(b, maxAge, backoff)).isInstanceOf(SnapshotOutcome.Failed::class.java)
        now = now.plusSeconds(60)

        service.forgetUser(a)

        assertThat(service.snapshotIfDue(a, maxAge, backoff)).describedAs("A has no attempt left").isInstanceOf(SnapshotOutcome.Failed::class.java)
        assertThat(service.snapshotIfDue(b, maxAge, backoff)).describedAs("B keeps its back-off").isNull()
    }

    @Test
    fun `failStaleRuns of one user leaves the other user's RUNNING rows alone`() {
        runs.start(a, SyncTrigger.SCHEDULED, now.minusSeconds(60))
        runs.start(b, SyncTrigger.SCHEDULED, now.minusSeconds(60))

        assertThat(service.failStaleRuns(a)).isEqualTo(1)

        assertThat(runs.runs(a).single().status).isEqualTo(SyncRunStatus.FAILED)
        assertThat(runs.runs(b).single().status).isEqualTo(SyncRunStatus.RUNNING)
    }
}
