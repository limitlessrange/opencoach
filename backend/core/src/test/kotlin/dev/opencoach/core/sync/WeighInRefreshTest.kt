package dev.opencoach.core.sync

import dev.opencoach.core.TEST_USER
import dev.opencoach.core.body.FakeBodyLogRepository
import dev.opencoach.core.bodycoach.DirectTransactions
import dev.opencoach.core.model.DateRange
import dev.opencoach.core.model.RawJson
import dev.opencoach.core.model.UserId
import dev.opencoach.core.model.WeightEntry
import dev.opencoach.core.notify.FakeFeels
import dev.opencoach.core.notify.FakeLedger
import dev.opencoach.core.notify.FakeNotificationReads
import dev.opencoach.core.notify.FakeNotificationSettings
import dev.opencoach.core.notify.FakePushDevices
import dev.opencoach.core.notify.FakePushSender
import dev.opencoach.core.notify.FakeTargetLearning
import dev.opencoach.core.notify.FakeWeighIns
import dev.opencoach.core.notify.NotificationService
import dev.opencoach.core.notify.TestClock
import dev.opencoach.core.planner.CoachProfile
import dev.opencoach.core.planner.FakeProfiles
import dev.opencoach.core.port.GarminSourceException
import dev.opencoach.core.port.WeighInRefresh
import dev.opencoach.core.port.WeighInRefresher
import dev.opencoach.core.weight.WeightDirection
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.Timeout
import java.time.DayOfWeek
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * ADR 0031 A6: `SyncService.refreshWeightToday`, the one weight call right before a planned weigh-in push, and the Garmin failure
 * modes it meets (`garmin/http-failure-modes.md`): every failure is FAILED (the stored weigh-ins decide, the push still goes),
 * nothing of the sync's bookkeeping changes, and it never throws.
 */
@Timeout(20)
class WeighInRefreshTest {
    private val source = FakeGarminDataSource()
    private val wellness = FakeWellnessRepository()
    private val runs = FakeSyncRunRepository()
    private val states = FakeSyncStateRepository()
    private var available: SyncAvailability = SyncAvailability.Enabled

    /** Wednesday 2 December 2026, 08:30 in Amsterdam (07:30 UTC). */
    private val clock = TestClock(Instant.parse("2026-12-02T07:30:00Z"))
    private val zone = ZoneId.of("Europe/Amsterdam")
    private val today = LocalDate.parse("2026-12-02")
    private val pause = Duration.ofSeconds(60)

    private val service = SyncService(
        source, wellness, FakeActivityRepository(), FakeProgressSnapshotRepository(), states, runs,
        { available }, SyncSettings(zone = zone, refreshRateLimitPause = pause), clock,
    )

    private fun rateLimitedWeight() {
        source.beforeCall = { if (it.name == "weight") throw GarminSourceException.RateLimited("429 after the bounded back-off") }
    }

    @Test
    fun `A8 2 after a rate limit every refresh answers FAILED without a Garmin call until the max back-off has passed`() {
        rateLimitedWeight()
        val other = UserId(2)

        assertThat(service.refreshWeightToday(TEST_USER)).isEqualTo(WeighInRefresh.FAILED)
        assertThat(service.refreshWeightToday(other)).describedAs("another user, same process").isEqualTo(WeighInRefresh.FAILED)
        clock.now = clock.now.plus(pause).minusSeconds(1)
        assertThat(service.refreshWeightToday(TEST_USER)).isEqualTo(WeighInRefresh.FAILED)
        assertThat(source.callsTo("weight")).describedAs("only the first refresh asked Garmin").hasSize(1)

        source.beforeCall = {}
        clock.now = clock.now.plusSeconds(1)
        assertThat(service.refreshWeightToday(other)).describedAs("the pause is over").isEqualTo(WeighInRefresh.REFRESHED)
        assertThat(source.callsTo("weight")).hasSize(2)
    }

    @Test
    fun `A8 2 two planned users in one tick, the first is rate-limited, the second makes no Garmin call and both get their push`() {
        val a = TEST_USER
        val b = UserId(2)
        val weighIns = FakeWeighIns()
        val profiles = FakeProfiles()
        val devices = FakePushDevices()
        val notifications = NotificationService(
            FakeNotificationSettings(), devices, FakeLedger(), FakeFeels(), FakeNotificationReads(), weighIns, profiles, FakeBodyLogRepository(),
            FakeTargetLearning(), FakePushSender(), WeighInRefresher { service.refreshWeightToday(it) }, DirectTransactions, clock, zone,
        )
        for ((i, user) in listOf(a, b).withIndex()) {
            profiles.rows[user] = CoachProfile(weightDirection = WeightDirection.LOSE, weightPaceKgPerWeek = 0.5, weighDays = setOf(DayOfWeek.WEDNESDAY))
            weighIns.dates[user] = mutableListOf(LocalDate.parse("2026-11-25"))
            devices.upsert(user, "https://push.example/$i", "p256dh", "auth", "phone", null, Instant.parse("2026-11-01T00:00:00Z"))
        }
        rateLimitedWeight()

        val pushes = listOf(a, b).map { notifications.evaluate(it) } // one tick, one user after the other

        assertThat(pushes.map { it?.subjects }).containsExactly(listOf("plan:2026-12-02"), listOf("plan:2026-12-02"))
        assertThat(source.callsTo("weight")).describedAs("the second user's refresh made no call into the rate limit").hasSize(1)
    }

    private fun weighIn(date: LocalDate, hour: Int) = WeightEntry(date.atTime(hour, 0).toInstant(ZoneOffset.UTC), date, 84.0, null, null, null, RawJson("{}"))

    @Test
    fun `one weight call for today in the sync zone replaces today's stored weigh-ins and touches nothing else`() {
        wellness.upsertWeight(TEST_USER, listOf(weighIn(today.minusDays(1), 6), weighIn(today, 5)))

        assertThat(service.refreshWeightToday(TEST_USER)).isEqualTo(WeighInRefresh.REFRESHED)

        assertThat(source.calls).containsExactly(Call("weight", DateRange.single(today).toString()))
        assertThat(wellness.keys("weight")).describedAs("yesterday kept, today's as Garmin has it now (the fake: one at 07:00 UTC)")
            .containsExactlyInAnyOrder(today.minusDays(1).atTime(6, 0).toInstant(ZoneOffset.UTC), today.atTime(7, 0).toInstant(ZoneOffset.UTC))
        assertThat(runs.runs(TEST_USER)).describedAs("no sync_run row").isEmpty()
        assertThat(states.states).describedAs("no sync_state change").isEmpty()
    }

    @Test
    fun `every Garmin failure is FAILED, logged by class only, and leaves the stored weigh-ins as they were`() {
        val failures = listOf(
            GarminSourceException.Unauthorized("401 after one retry"), // also: no or rejected key
            GarminSourceException.Forbidden("403"),
            GarminSourceException.NotFound("404"),
            GarminSourceException.Unavailable("5xx, bad JSON or a stall past the deadline"),
            IllegalStateException("anything else"),
            GarminSourceException.RateLimited("429 or 503 after the bounded back-off"), // last: it pauses all refreshes (A8.2)
        )
        wellness.upsertWeight(TEST_USER, listOf(weighIn(today, 5)))
        for (failure in failures) {
            source.beforeCall = { throw failure }

            assertThat(service.refreshWeightToday(TEST_USER)).describedAs(failure.javaClass.simpleName).isEqualTo(WeighInRefresh.FAILED)

            assertThat(wellness.keys("weight")).containsExactly(today.atTime(5, 0).toInstant(ZoneOffset.UTC))
        }
        assertThat(runs.runs(TEST_USER)).isEmpty()
        assertThat(service.isRunning).describedAs("the lock is released").isFalse()
    }

    @Test
    fun `an interrupt is HELD and keeps the thread's interrupt flag`() {
        source.beforeCall = { throw GarminSourceException.Interrupted("interrupted") }
        try {
            assertThat(service.refreshWeightToday(TEST_USER)).isEqualTo(WeighInRefresh.HELD)
            assertThat(Thread.currentThread().isInterrupted).isTrue()
        } finally {
            Thread.interrupted()
        }
    }

    @Test
    fun `a user sync would not run is not called`() {
        available = SyncAvailability.Disabled("No Garmin API key")

        assertThat(service.refreshWeightToday(TEST_USER)).isEqualTo(WeighInRefresh.FAILED)
        assertThat(source.calls).isEmpty()
    }

    @Test
    fun `while another run holds the Garmin lock nothing is called and the refresh is HELD (the rate budget is shared)`() {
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

        assertThat(service.refreshWeightToday(TEST_USER)).isEqualTo(WeighInRefresh.HELD)
        assertThat(source.callsTo("weight")).isEmpty()

        release.countDown()
        running.get(10, TimeUnit.SECONDS)
        assertThat(service.refreshWeightToday(TEST_USER)).isEqualTo(WeighInRefresh.REFRESHED)
    }
}
