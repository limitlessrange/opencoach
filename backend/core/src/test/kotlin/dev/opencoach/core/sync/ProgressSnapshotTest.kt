package dev.opencoach.core.sync

import dev.opencoach.core.TEST_USER
import dev.opencoach.core.model.UserId
import dev.opencoach.core.model.DailySummary
import dev.opencoach.core.model.ProgressSnapshot
import dev.opencoach.core.model.RawJson
import dev.opencoach.core.sync.port.GarminSourceException
import dev.opencoach.core.sync.port.ProgressSnapshotRepository
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.Timeout
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

@Timeout(20)
class ProgressSnapshotTest {
    private val repo = FakeProgressSnapshotRepository()
    private val today = LocalDate.parse("2026-11-18")

    private fun recorder(instant: String = "2026-11-18T08:07:42Z", zone: ZoneId = ZoneOffset.UTC) =
        ProgressRecorder(repo, SyncSettings(zone = zone), Clock.fixed(Instant.parse(instant), ZoneOffset.UTC))

    private fun summary(date: LocalDate, steps: Int? = 8000, stressAvg: Int? = 30, latest: Int? = null) =
        DailySummary(date, 50, 45, 150, steps, 10000, 10, 5, 150, stressAvg, 80, 20, 90, 70, 60, 30000, 12000, 4000, 900, RawJson("{}"), bodyBatteryLatest = latest)

    @Test
    fun `a snapshot with only a changed latest value is recorded`() {
        assertThat(recorder("2026-11-18T08:07:42Z").record(TEST_USER, listOf(summary(today, latest = 60)))).isEqualTo(SnapshotOutcome.Recorded)

        assertThat(recorder("2026-11-18T08:22:42Z").record(TEST_USER, listOf(summary(today, latest = 58)))).isEqualTo(SnapshotOutcome.Recorded)

        assertThat(repo.rows.map { it.bodyBatteryLatest }).containsExactly(60, 58)
        // Nothing else changed between the two rows.
        assertThat(repo.rows[0].copy(observedAt = repo.rows[1].observedAt, bodyBatteryLatest = 58)).isEqualTo(repo.rows[1])
    }

    @Test
    fun `an unchanged latest value is not a new snapshot`() {
        recorder("2026-11-18T08:07:42Z").record(TEST_USER, listOf(summary(today, latest = 60)))

        assertThat(recorder("2026-11-18T08:22:42Z").record(TEST_USER, listOf(summary(today, latest = 60)))).isEqualTo(SnapshotOutcome.Unchanged)
        assertThat(repo.rows).hasSize(1)
    }

    @Test
    fun `a latest value that was not reported is stored as null`() {
        recorder().record(TEST_USER, listOf(summary(today, latest = null)))

        assertThat(repo.rows.single().bodyBatteryLatest).isNull()
    }

    @Test
    fun `the four stress totals of the running day are kept, each in its own field`() {
        recorder().record(TEST_USER, listOf(summary(today)))

        val row = repo.rows.single()
        assertThat(listOf(row.stressRestSeconds, row.stressLowSeconds, row.stressMediumSeconds, row.stressHighSeconds))
            .containsExactly(30000, 12000, 4000, 900)
    }

    @Test
    fun `a snapshot with only one changed stress total is recorded`() {
        val first = summary(today)
        recorder("2026-11-18T08:07:42Z").record(TEST_USER, listOf(first))

        val changes = listOf(
            first.copy(stressRestSeconds = 30060),
            first.copy(stressRestSeconds = 30060, stressLowSeconds = 12060),
            first.copy(stressRestSeconds = 30060, stressLowSeconds = 12060, stressMediumSeconds = 4060),
            first.copy(stressRestSeconds = 30060, stressLowSeconds = 12060, stressMediumSeconds = 4060, stressHighSeconds = 960),
        )
        changes.forEachIndexed { i, changed ->
            assertThat(recorder("2026-11-18T08:2$i:42Z").record(TEST_USER, listOf(changed))).isEqualTo(SnapshotOutcome.Recorded)
        }

        assertThat(recorder("2026-11-18T08:30:42Z").record(TEST_USER, listOf(changes.last()))).isEqualTo(SnapshotOutcome.Unchanged)
        assertThat(repo.rows).hasSize(5)
    }

    @Test
    fun `stress totals that were not reported are stored as null`() {
        val withoutTotals = summary(today).copy(stressRestSeconds = null, stressLowSeconds = null, stressMediumSeconds = null, stressHighSeconds = null)

        recorder().record(TEST_USER, listOf(withoutTotals))

        val row = repo.rows.single()
        assertThat(listOf(row.stressRestSeconds, row.stressLowSeconds, row.stressMediumSeconds, row.stressHighSeconds)).containsOnlyNulls()
        assertThat(row.stressAvg).isEqualTo(30)
    }

    @Test
    fun `a summary for today gives a snapshot with the mapped values`() {
        val outcome = recorder().record(TEST_USER, listOf(summary(today)))

        assertThat(outcome).isEqualTo(SnapshotOutcome.Recorded)
        val row = repo.rows.single()
        assertThat(row.date).isEqualTo(today)
        assertThat(listOf(row.steps, row.intensityModerate, row.intensityVigorous, row.stressAvg, row.bodyBatteryCharged, row.bodyBatteryDrained))
            .containsExactly(8000, 10, 5, 30, 70, 60)
    }

    @Test
    fun `a summary for yesterday gives no snapshot`() {
        assertThat(recorder().record(TEST_USER, listOf(summary(today.minusDays(1))))).isEqualTo(SnapshotOutcome.NoData)
        assertThat(repo.rows).isEmpty()
    }

    @Test
    fun `a multi-day chunk gives only today's snapshot`() {
        val chunk = (0L..3L).map { summary(today.minusDays(it), steps = 1000 + it.toInt()) }

        recorder().record(TEST_USER, chunk)

        assertThat(repo.rows.map { it.date to it.steps }).containsExactly(today to 1000)
    }

    @Test
    fun `observedAt is truncated to the minute`() {
        recorder("2026-11-18T08:07:42.123Z").record(TEST_USER, listOf(summary(today)))

        assertThat(repo.rows.single().observedAt).isEqualTo(Instant.parse("2026-11-18T08:07:00Z"))
    }

    @Test
    fun `identical values are skipped even at another time, a changed value is recorded`() {
        assertThat(recorder("2026-11-18T08:07:42Z").record(TEST_USER, listOf(summary(today)))).isEqualTo(SnapshotOutcome.Recorded)
        assertThat(recorder("2026-11-18T09:07:42Z").record(TEST_USER, listOf(summary(today)))).isEqualTo(SnapshotOutcome.Unchanged)
        assertThat(repo.rows).hasSize(1)

        assertThat(recorder("2026-11-18T10:07:42Z").record(TEST_USER, listOf(summary(today, stressAvg = 31)))).isEqualTo(SnapshotOutcome.Recorded)
        assertThat(repo.rows).hasSize(2)
        // Compared with the LATEST snapshot: the first values again are a change now.
        assertThat(recorder("2026-11-18T11:07:42Z").record(TEST_USER, listOf(summary(today)))).isEqualTo(SnapshotOutcome.Recorded)
        assertThat(repo.rows).hasSize(3)
    }

    @Test
    fun `an all-null first snapshot is recorded`() {
        val empty = summary(today, steps = null, stressAvg = null).copy(
            intensityMinutesModerate = null, intensityMinutesVigorous = null, bodyBatteryCharged = null, bodyBatteryDrained = null,
        )

        assertThat(recorder().record(TEST_USER, listOf(empty))).isEqualTo(SnapshotOutcome.Recorded)
        assertThat(repo.rows).hasSize(1)
    }

    @Test
    fun `today follows the configured zone at midnight, not UTC`() {
        // 23:30Z is already 00:30 on the 19th in UTC+1.
        val outcome = recorder("2026-11-18T23:30:00Z", ZoneOffset.ofHours(1)).record(TEST_USER, listOf(summary(today), summary(today.plusDays(1), steps = 5)))

        assertThat(outcome).isEqualTo(SnapshotOutcome.Recorded)
        assertThat(repo.rows.map { it.date to it.steps }).containsExactly(today.plusDays(1) to 5)
    }

    @Test
    fun `a duplicate minute with other values is Unchanged, the first row stays`() {
        val first = recorder("2026-11-18T08:07:10Z")
        assertThat(first.record(TEST_USER, listOf(summary(today)))).isEqualTo(SnapshotOutcome.Recorded)

        // Same minute, different steps: the key exists, so nothing is written and the outcome must say so.
        val outcome = recorder("2026-11-18T08:07:50Z").record(TEST_USER, listOf(summary(today, steps = 9000)))

        assertThat(outcome).isEqualTo(SnapshotOutcome.Unchanged)
        assertThat(repo.rows.map { it.steps }).containsExactly(8000)
    }

    // --- SyncService.snapshotToday and the DAILY_SUMMARY stream ---

    private val source = FakeGarminDataSource()
    private val wellness = FakeWellnessRepository()
    private val states = FakeSyncStateRepository()
    private val runs = FakeSyncRunRepository()
    private var now = Instant.parse("2026-11-18T08:07:42Z")
    private val clock = object : Clock() {
        override fun instant(): Instant = now
        override fun getZone(): ZoneId = ZoneOffset.UTC
        override fun withZone(zone: ZoneId): Clock = fixed(now, zone)
    }

    private fun service(streams: List<SyncStream> = SyncStream.entries) = SyncService(
        source, wellness, FakeActivityRepository(), repo, states, runs, { SyncAvailability.Enabled },
        SyncSettings(zone = ZoneOffset.UTC), clock, streams,
    )

    @Test
    fun `a sync run records one snapshot from the daily summary stream`() {
        service(listOf(SyncStream.DAILY_SUMMARY)).run(TEST_USER, SyncTrigger.MANUAL)

        assertThat(repo.rows.map { it.date }).containsExactly(today)
    }

    @Test
    fun `a failing snapshot insert fails the DAILY_SUMMARY stream, keeps the summaries, holds coverage back and ends the run PARTIAL`() {
        val throwing = object : ProgressSnapshotRepository {
            override fun latest(userId: UserId, date: LocalDate) = null
            override fun insert(userId: UserId, snapshot: ProgressSnapshot): Boolean = throw IllegalStateException("db down")
        }
        val service = SyncService(
            source, wellness, FakeActivityRepository(), throwing, states, runs, { SyncAvailability.Enabled },
            SyncSettings(zone = ZoneOffset.UTC), clock, listOf(SyncStream.DAILY_SUMMARY, SyncStream.SLEEP),
        )

        val run = (service.run(TEST_USER, SyncTrigger.MANUAL) as SyncOutcome.Completed).run

        // One of two streams failed -> PARTIAL (SyncService.syncAll).
        assertThat(run.status).isEqualTo(SyncRunStatus.PARTIAL)
        assertThat(run.error).contains("DAILY_SUMMARY")
        val failed = states.states.getValue(SyncStream.DAILY_SUMMARY)
        assertThat(failed.lastError).contains("IllegalStateException")
        assertThat(failed.newestSyncedDate).isNull()
        assertThat(failed.oldestSyncedDate).isNull()
        assertThat(wellness.keys("dailySummaries")).contains(today)
        // The other stream is unaffected.
        assertThat(states.states.getValue(SyncStream.SLEEP).newestSyncedDate).isEqualTo(today)
    }

    @Test
    fun `snapshotToday records once, then reports Unchanged, fetching only today without touching sync tables`() {
        val service = service()

        assertThat(service.snapshotToday(TEST_USER)).isEqualTo(SnapshotOutcome.Recorded)
        assertThat(service.snapshotToday(TEST_USER)).isEqualTo(SnapshotOutcome.Unchanged)

        assertThat(repo.rows).hasSize(1)
        assertThat(source.ranges("dailySummaries")).containsExactly("$today..$today", "$today..$today")
        assertThat(wellness.keys("dailySummaries")).containsExactly(today)
        assertThat(runs.runs).isEmpty()
        assertThat(states.saves).isEmpty()
    }

    @Test
    fun `snapshotToday records again when the totals changed`() {
        val service = service()
        service.snapshotToday(TEST_USER)
        source.steps = 9000
        now = now.plusSeconds(3600) // another minute: same-minute rows would collide on the key

        assertThat(service.snapshotToday(TEST_USER)).isEqualTo(SnapshotOutcome.Recorded)
    }

    @Test
    fun `snapshotToday returns AlreadyRunning immediately while run holds the lock`() {
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        source.beforeCall = {
            if (it.name == "dailySummaries") {
                entered.countDown()
                release.await()
            }
        }
        val service = service()
        // Own threads, not the common pool: on a 2-CPU machine (CI) that pool has ONE thread, which the blocked run
        // holds, so snapshotToday(TEST_USER) would never start and the 2 s get() below would time out.
        Executors.newVirtualThreadPerTaskExecutor().use { threads ->
            val run = CompletableFuture.supplyAsync({ service.run(TEST_USER, SyncTrigger.MANUAL) }, threads)
            try {
                assertThat(entered.await(5, TimeUnit.SECONDS)).isTrue()

                val outcome = CompletableFuture.supplyAsync({ service.snapshotToday(TEST_USER) }, threads).get(2, TimeUnit.SECONDS)

                assertThat(outcome).isEqualTo(SnapshotOutcome.AlreadyRunning)
                assertThat(source.callsTo("dailySummaries")).hasSize(1)
            } finally {
                release.countDown()
                run.get(10, TimeUnit.SECONDS)
            }
        }
    }

    @Test
    fun `snapshotToday returns Failed on a source exception, never throws and leaves sync state alone`() {
        source.beforeCall = { throw GarminSourceException.Unauthorized("Garmin said no") }

        val outcome = service().snapshotToday(TEST_USER)

        assertThat(outcome).isEqualTo(SnapshotOutcome.Failed("Unauthorized: Garmin said no"))
        assertThat(repo.rows).isEmpty()
        assertThat(states.saves).isEmpty()
        assertThat(runs.runs).isEmpty()
        // The lock is released again.
        source.beforeCall = {}
        assertThat(service().snapshotToday(TEST_USER)).isEqualTo(SnapshotOutcome.Recorded)
    }

    @Test
    fun `snapshotToday marks a rate-limited failure, so the scheduler can end the snapshot tick`() {
        source.beforeCall = { throw GarminSourceException.RateLimited("slow down") }

        val outcome = service().snapshotToday(TEST_USER) as SnapshotOutcome.Failed

        assertThat(outcome.rateLimited).isTrue()
        source.beforeCall = { throw GarminSourceException.Unavailable("down") }
        assertThat((service().snapshotToday(TEST_USER) as SnapshotOutcome.Failed).rateLimited).isFalse()
    }

    @Test
    fun `snapshotToday maps any other exception to Failed with the class name only`() {
        source.beforeCall = { throw IllegalStateException("secret 12345") }

        assertThat(service().snapshotToday(TEST_USER)).isEqualTo(SnapshotOutcome.Failed("IllegalStateException"))
    }
}
