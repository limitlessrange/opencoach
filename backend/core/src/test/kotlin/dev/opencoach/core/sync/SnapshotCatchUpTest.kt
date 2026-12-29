package dev.opencoach.core.sync

import dev.opencoach.core.TEST_USER
import dev.opencoach.core.model.ProgressSnapshot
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

/** ADR 0005 "Catch-up after sleep": SyncService.snapshotIfDue. */
@Timeout(20)
class SnapshotCatchUpTest {
    private val maxAge = Duration.ofMinutes(55)
    private val backoff = Duration.ofMinutes(15)
    private val repo = FakeProgressSnapshotRepository()
    private val source = FakeGarminDataSource()
    private var now = Instant.parse("2026-11-18T10:00:00Z")
    private val clock = object : Clock() {
        override fun instant(): Instant = now
        override fun getZone(): ZoneId = ZoneOffset.UTC
        override fun withZone(zone: ZoneId): Clock = fixed(now, zone)
    }

    private fun service(zone: ZoneId = ZoneOffset.UTC) = SyncService(
        source, FakeWellnessRepository(), FakeActivityRepository(), repo, FakeSyncStateRepository(), FakeSyncRunRepository(),
        { SyncAvailability.Enabled }, SyncSettings(zone = zone), clock,
    )

    private fun snapshotAt(observedAt: Instant, date: LocalDate = LocalDate.parse("2026-11-18")) =
        ProgressSnapshot(date, observedAt, 100, 1, 1, 30, 70, 60)

    /** Every value [FakeGarminDataSource] returns, so the next attempt is Unchanged. */
    private fun asTheSourceSays(date: LocalDate, observedAt: Instant) = ProgressSnapshot(
        date, observedAt, 8000, 10, 5, 30, 70, 60,
        stressRestSeconds = 30000, stressLowSeconds = 12000, stressMediumSeconds = 4000, stressHighSeconds = 900,
    )

    private fun existing(age: Duration, date: LocalDate = LocalDate.parse("2026-11-18")) {
        repo.rows += snapshotAt(now - age, date)
    }

    private fun sourceCalls() = source.callsTo("dailySummaries").size

    @Test
    fun `no snapshot yet takes one`() {
        assertThat(service().snapshotIfDue(TEST_USER, maxAge, backoff)).isEqualTo(SnapshotOutcome.Recorded)
        assertThat(repo.rows).hasSize(1)
    }

    @Test
    fun `a 30 minute old snapshot is not due and makes no source call`() {
        existing(Duration.ofMinutes(30))

        assertThat(service().snapshotIfDue(TEST_USER, maxAge, backoff)).isNull()
        assertThat(sourceCalls()).isZero()
    }

    @Test
    fun `a 70 minute old snapshot takes one`() {
        existing(Duration.ofMinutes(70))

        assertThat(service().snapshotIfDue(TEST_USER, maxAge, backoff)).isEqualTo(SnapshotOutcome.Recorded)
    }

    @Test
    fun `exactly maxAge old is not due, one second more is`() {
        existing(maxAge)
        val service = service()

        assertThat(service.snapshotIfDue(TEST_USER, maxAge, backoff)).isNull()
        assertThat(sourceCalls()).isZero()

        now = now.plusSeconds(1)
        assertThat(service.snapshotIfDue(TEST_USER, maxAge, backoff)).isEqualTo(SnapshotOutcome.Recorded)
    }

    @Test
    fun `yesterday's fresh snapshot does not count after midnight in the configured zone`() {
        // 23:30Z is 00:30 on the 19th in UTC+1; the 18th's snapshot is 10 minutes old but belongs to yesterday.
        now = Instant.parse("2026-11-18T23:30:00Z")
        existing(Duration.ofMinutes(10), LocalDate.parse("2026-11-18"))

        assertThat(service(ZoneOffset.ofHours(1)).snapshotIfDue(TEST_USER, maxAge, backoff)).isEqualTo(SnapshotOutcome.Recorded)
    }

    @Test
    fun `a clock jump forward of three hours (sleep) takes one`() {
        existing(Duration.ofMinutes(10))
        val service = service()
        assertThat(service.snapshotIfDue(TEST_USER, maxAge, backoff)).isNull()

        now = now.plus(Duration.ofHours(3))

        assertThat(service.snapshotIfDue(TEST_USER, maxAge, backoff)).isEqualTo(SnapshotOutcome.Recorded)
    }

    @Test
    fun `after an Unchanged attempt the next tick makes no source call, 56 minutes later it does`() {
        existing(Duration.ofMinutes(70), LocalDate.parse("2026-11-18"))
        repo.rows.clear()
        // Same values as the fake source returns, so the attempt is Unchanged and observed_at does not advance.
        repo.rows += asTheSourceSays(LocalDate.parse("2026-11-18"), now - Duration.ofMinutes(70))
        val service = service()

        assertThat(service.snapshotIfDue(TEST_USER, maxAge, backoff)).isEqualTo(SnapshotOutcome.Unchanged)
        assertThat(sourceCalls()).isEqualTo(1)

        now = now.plus(Duration.ofMinutes(5))
        assertThat(service.snapshotIfDue(TEST_USER, maxAge, backoff)).isNull()
        assertThat(sourceCalls()).isEqualTo(1)

        now = now.plus(Duration.ofMinutes(51)) // 56 minutes after the attempt
        assertThat(service.snapshotIfDue(TEST_USER, maxAge, backoff)).isEqualTo(SnapshotOutcome.Unchanged)
        assertThat(sourceCalls()).isEqualTo(2)
    }

    @Test
    fun `the last attempt exactly maxAge ago still blocks, one second more does not`() {
        val service = service()
        assertThat(service.snapshotIfDue(TEST_USER, maxAge, backoff)).isEqualTo(SnapshotOutcome.Recorded)
        repo.rows.clear() // only the attempt time can block now

        now = now.plus(maxAge)
        assertThat(service.snapshotIfDue(TEST_USER, maxAge, backoff)).isNull()

        now = now.plusSeconds(1)
        assertThat(service.snapshotIfDue(TEST_USER, maxAge, backoff)).isEqualTo(SnapshotOutcome.Recorded)
    }

    @Test
    fun `AlreadyRunning does not count as an attempt, so the next tick retries`() {
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        source.beforeCall = {
            if (it.name == "dailySummaries") {
                entered.countDown()
                release.await()
            }
        }
        val service = service()
        val run = CompletableFuture.supplyAsync { service.run(TEST_USER, SyncTrigger.MANUAL) }
        try {
            assertThat(entered.await(5, TimeUnit.SECONDS)).isTrue()
            assertThat(service.snapshotIfDue(TEST_USER, maxAge, backoff)).isEqualTo(SnapshotOutcome.AlreadyRunning)
        } finally {
            release.countDown()
            run.get(10, TimeUnit.SECONDS)
        }
        // The full run recorded nothing a tick cares about here: drop its row so only lastAttempt can block.
        repo.rows.clear()
        source.beforeCall = {}
        now = now.plus(Duration.ofMinutes(5))

        assertThat(service.snapshotIfDue(TEST_USER, maxAge, backoff)).isEqualTo(SnapshotOutcome.Recorded)
    }

    @Test
    fun `a Failed attempt counts, so the next tick does not hit the source again`() {
        source.beforeCall = { throw IllegalStateException("boom") }
        val service = service()

        assertThat(service.snapshotIfDue(TEST_USER, maxAge, backoff)).isEqualTo(SnapshotOutcome.Failed("IllegalStateException"))
        now = now.plus(Duration.ofMinutes(5))

        assertThat(service.snapshotIfDue(TEST_USER, maxAge, backoff)).isNull()
        assertThat(sourceCalls()).isEqualTo(1)
    }

    private fun failing() {
        source.beforeCall = { throw IllegalStateException("boom") }
    }

    private fun healthy() {
        source.beforeCall = {}
    }

    @Test
    fun `a Failed attempt blocks only for the failure back-off, strictly`() {
        failing()
        val service = service()
        assertThat(service.snapshotIfDue(TEST_USER, maxAge, backoff)).isEqualTo(SnapshotOutcome.Failed("IllegalStateException"))

        now = now.plus(Duration.ofMinutes(10))
        assertThat(service.snapshotIfDue(TEST_USER, maxAge, backoff)).isNull()
        assertThat(sourceCalls()).isEqualTo(1)

        now = now.plus(Duration.ofMinutes(5)) // exactly 15 minutes
        assertThat(service.snapshotIfDue(TEST_USER, maxAge, backoff)).isNull()
        assertThat(sourceCalls()).isEqualTo(1)

        now = now.plusSeconds(1)
        assertThat(service.snapshotIfDue(TEST_USER, maxAge, backoff)).isInstanceOf(SnapshotOutcome.Failed::class.java)
        assertThat(sourceCalls()).isEqualTo(2)
    }

    @Test
    fun `a non-failed attempt still blocks for maxAge, not just the back-off`() {
        repo.rows += asTheSourceSays(LocalDate.parse("2026-11-18"), now - Duration.ofMinutes(70))
        val service = service()
        assertThat(service.snapshotIfDue(TEST_USER, maxAge, backoff)).isEqualTo(SnapshotOutcome.Unchanged)

        now = now.plus(Duration.ofMinutes(20))

        assertThat(service.snapshotIfDue(TEST_USER, maxAge, backoff)).isNull()
        assertThat(sourceCalls()).isEqualTo(1)
    }

    @Test
    fun `a Failed attempt followed by an Unchanged one switches back to the maxAge block`() {
        repo.rows += asTheSourceSays(LocalDate.parse("2026-11-18"), now - Duration.ofMinutes(70))
        failing()
        val service = service()
        assertThat(service.snapshotIfDue(TEST_USER, maxAge, backoff)).isInstanceOf(SnapshotOutcome.Failed::class.java)

        healthy()
        now = now.plus(Duration.ofMinutes(16))
        assertThat(service.snapshotIfDue(TEST_USER, maxAge, backoff)).isEqualTo(SnapshotOutcome.Unchanged)
        assertThat(sourceCalls()).isEqualTo(2)

        now = now.plus(Duration.ofMinutes(20)) // past the back-off, inside maxAge
        assertThat(service.snapshotIfDue(TEST_USER, maxAge, backoff)).isNull()
        assertThat(sourceCalls()).isEqualTo(2)
    }

    @Test
    fun `an attempt only counts for its own calendar date in the sync zone`() {
        val zone = ZoneOffset.ofHours(1)
        now = Instant.parse("2026-11-18T22:40:00Z") // 23:40 on the 18th local
        repo.rows += asTheSourceSays(LocalDate.parse("2026-11-18"), now - Duration.ofMinutes(70))
        val service = service(zone)
        assertThat(service.snapshotIfDue(TEST_USER, maxAge, backoff)).isEqualTo(SnapshotOutcome.Unchanged)

        now = Instant.parse("2026-11-18T23:05:00Z") // 00:05 on the 19th local, 25 minutes after the attempt

        assertThat(service.snapshotIfDue(TEST_USER, maxAge, backoff)).isEqualTo(SnapshotOutcome.Recorded)
        assertThat(sourceCalls()).isEqualTo(2)
    }

    @Test
    fun `overnight with a silent watch makes at most one source call per maxAge window`() {
        // The stored row is stale (70 min) and carries the fake source's values: the watch has not synced, so every
        // fetch is Unchanged and the stale row never advances. Clause (a) is therefore always true here; only the
        // attempt clause can keep ticks from calling Garmin.
        repo.rows += asTheSourceSays(LocalDate.parse("2026-11-18"), now - Duration.ofMinutes(70))
        val start = now
        val service = service()
        assertThat(service.snapshotIfDue(TEST_USER, maxAge, backoff)).isEqualTo(SnapshotOutcome.Unchanged)

        val callsAt = mutableListOf(0L)
        repeat(24) { // T+5 .. T+120 in 5-minute steps: 24 ticks, 2 hours
            now = now.plus(Duration.ofMinutes(5))
            val before = sourceCalls()
            val outcome = service.snapshotIfDue(TEST_USER, maxAge, backoff)
            val minute = Duration.between(start, now).toMinutes()
            assertThat(outcome).`as`("tick at T+%dm", minute).isIn(null, SnapshotOutcome.Unchanged)
            if (sourceCalls() > before) callsAt += minute
        }

        // An attempt blocks for strictly more than 55 min, so the next call is at the first tick past it.
        assertThat(callsAt).containsExactly(0L, 60L, 120L)
        assertThat(repo.rows).hasSize(1)
    }
}
