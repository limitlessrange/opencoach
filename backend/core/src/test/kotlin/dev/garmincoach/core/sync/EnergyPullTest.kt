package dev.garmincoach.core.sync

import dev.garmincoach.core.TEST_USER
import dev.garmincoach.core.model.BodyBatterySample
import dev.garmincoach.core.model.UserId
import dev.garmincoach.core.notify.TestClock
import dev.garmincoach.core.port.GarminSourceException
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.Timeout
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * ADR 0034 section 3.5 and EB4: the 15-minute energy pull (`SyncService.energyPullIfDue`) inside every
 * ADR 0001 A1 rule: the lock by tryLock with HELD calling nothing, the shared pause, a 429 starting it, no `sync_run`, no `sync_state`.
 * The scheduler's choice (who is an Energie user, which max age) is `SyncSchedulerEnergyPullTest` (app); here the same choice is made by
 * [tick], so a simulated day proves the budget of the whole mechanism.
 */
@Timeout(60)
class EnergyPullTest {
    private val source = FakeGarminDataSource()
    private val wellness = FakeWellnessRepository()
    private val progress = FakeProgressSnapshotRepository()
    private val runs = FakeSyncRunRepository()
    private val states = FakeSyncStateRepository()
    private val zone = ZoneId.of("Europe/Amsterdam")
    private val pull = EnergyPullSettings()
    private val hourly = Duration.ofMinutes(55)
    private val backoff = Duration.ofMinutes(15)
    private val other = UserId(2)

    /** Wednesday 2 December 2026, 10:00 in Amsterdam. */
    private val clock = TestClock(Instant.parse("2026-12-02T09:00:00Z"))

    private fun service(available: () -> SyncAvailability = { SyncAvailability.Enabled }) = SyncService(
        source, wellness, FakeActivityRepository(), progress, states, runs, { available() },
        SyncSettings(zone = zone, refreshRateLimitPause = Duration.ofSeconds(60), energyPull = pull), clock,
    )

    private val service = service()

    /** What the scheduler does for one user on one tick: the pull inside the window for an Energie user, else the hourly snapshot. */
    private fun tick(service: SyncService, userId: UserId, energy: Boolean, failureBackoff: Duration = backoff): Any? =
        if (energy && pull.inWindow(clock.now, zone)) service.energyPullIfDue(userId, failureBackoff)
        else service.snapshotIfDue(userId, hourly, backoff)

    /** The watch syncs: a new latest value and a newer report reading, stamped with the clock. */
    private var level = 40
    private fun watchSyncs() {
        level += 1
        source.bodyBatteryLatest = level
        source.bodyBatterySamples = listOf(BodyBatterySample(clock.now.minusSeconds(120), level))
    }

    private fun reportCalls() = source.callsTo("bodyBattery").size
    private fun summaryCalls() = source.callsTo("dailySummaries").size

    // ---------------------------------------------------------------- EB4

    private class Walk(val calls: List<Pair<Instant, String>>, val ticks: Int, val silentTicksInWindow: Int, val ticksInWindow: Int)

    /** One local day (Europe/Amsterdam, DST-free in December) in 5-minute ticks; [flaky] makes every 7th Garmin call fail. */
    private fun walkDay(flaky: Boolean, watchEveryTick: Boolean, failureBackoff: Duration = backoff): Walk {
        clock.now = Instant.parse("2026-12-01T23:00:00Z") // 00:00 local
        progress.rows(TEST_USER).clear() // a walk starts on an empty day
        val calls = mutableListOf<Pair<Instant, String>>()
        var count = 0
        source.beforeCall = {
            calls += clock.now to it.name
            count++
            if (flaky && count % 7 == 0) {
                throw if (count % 14 == 0) GarminSourceException.RateLimited("429") else GarminSourceException.Unavailable("503")
            }
        }
        val walkService = service()
        var ticks = 0
        var inWindow = 0
        var silent = 0
        val end = Instant.parse("2026-12-02T23:00:00Z")
        while (clock.now.isBefore(end)) {
            if (watchEveryTick || ticks % 3 == 0) watchSyncs()
            val before = calls.size
            tick(walkService, TEST_USER, energy = true, failureBackoff = failureBackoff)
            ticks++
            if (pull.inWindow(clock.now, zone)) {
                inWindow++
                if (calls.size == before) silent++
            }
            clock.now = clock.now.plus(Duration.ofMinutes(5))
        }
        return Walk(calls, ticks, silent, inWindow)
    }

    @Test
    fun `an Energie user gets at most two Garmin calls per 15 minutes in the window`() {
        // The last variant configures a 2-minute failure back-off: core's floor (the pull's max age) must still hold EB4.
        val variants = listOf(
            Triple(false, true, backoff), Triple(false, false, backoff), Triple(true, true, backoff), Triple(true, true, Duration.ofMinutes(2)),
        )
        for ((flaky, every, failureBackoff) in variants) {
            val walk = walkDay(flaky, every, failureBackoff)
            val inside = walk.calls.filter { pull.inWindow(it.first, zone) }
            // EB4: every 15-minute stretch that starts at a call holds at most two calls.
            for ((at, _) in inside) {
                val within = inside.count { !it.first.isBefore(at) && it.first.isBefore(at.plus(Duration.ofMinutes(15))) }
                assertThat(within).describedAs("flaky=%s watchEveryTick=%s: calls in the 15 minutes from %s", flaky, every, at).isLessThanOrEqualTo(2)
            }
            // Non-vacuity: the pull really ran (summaries and reports), and ticks really were blocked by the attempt clause.
            assertThat(walk.ticks).isEqualTo(288)
            assertThat(inside.count { it.second == "dailySummaries" }).describedAs("summaries in the window").isGreaterThan(40)
            if (!flaky) assertThat(inside.count { it.second == "bodyBattery" }).describedAs("reports in the window").isGreaterThan(40)
            assertThat(walk.silentTicksInWindow).describedAs("ticks blocked by the 15-minute rule").isGreaterThan(walk.ticksInWindow / 2)
            // Liveness: at least one pull per 20 minutes while the watch syncs (a 5-minute tick, a strict 15-minute rule).
            if (!flaky) {
                val summaries = inside.filter { it.second == "dailySummaries" }.map { it.first }
                assertThat(summaries.zipWithNext { a, b -> Duration.between(a, b) }.maxOrNull()).isLessThanOrEqualTo(Duration.ofMinutes(20))
            }
        }
    }

    @Test
    fun `outside the window only the hourly snapshot runs`() {
        val walk = walkDay(flaky = false, watchEveryTick = true)
        val outside = walk.calls.filterNot { pull.inWindow(it.first, zone) }

        assertThat(outside).describedAs("non-vacuity: the night is walked").isNotEmpty()
        assertThat(outside.map { it.second }.toSet()).describedAs("no report and nothing else outside the window").containsExactly("dailySummaries")
        val gaps = outside.map { it.first }.zipWithNext { a, b -> Duration.between(a, b) }.filter { it < Duration.ofHours(5) }
        assertThat(gaps).describedAs("the hourly cadence of ADR 0005").allSatisfy { assertThat(it).isGreaterThanOrEqualTo(Duration.ofMinutes(55)) }
    }

    @Test
    fun `the window is local time, so it holds across a daylight saving change`() {
        assertThat(pull.inWindow(Instant.parse("2026-03-28T04:59:00Z"), zone)).describedAs("05:59 local, winter time").isFalse()
        assertThat(pull.inWindow(Instant.parse("2026-03-28T05:00:00Z"), zone)).describedAs("06:00 local").isTrue()
        assertThat(pull.inWindow(Instant.parse("2026-03-29T03:59:00Z"), zone)).describedAs("05:59 local, after the change to summer time").isFalse()
        assertThat(pull.inWindow(Instant.parse("2026-03-29T04:00:00Z"), zone)).describedAs("06:00 local, summer time").isTrue()
        assertThat(pull.inWindow(Instant.parse("2026-03-29T20:59:00Z"), zone)).describedAs("22:59 local").isTrue()
        assertThat(pull.inWindow(Instant.parse("2026-03-29T21:00:00Z"), zone)).describedAs("23:00 local").isFalse()
    }

    @Test
    fun `the energy-pull settings refuse a max age under 10 minutes and a window that wraps or is empty`() {
        org.assertj.core.api.Assertions.assertThatThrownBy { EnergyPullSettings(maxAge = Duration.ofMinutes(9)) }.isInstanceOf(IllegalArgumentException::class.java)
        org.assertj.core.api.Assertions.assertThatThrownBy { EnergyPullSettings(from = LocalTime.of(23, 0), until = LocalTime.of(6, 0)) }.isInstanceOf(IllegalArgumentException::class.java)
        org.assertj.core.api.Assertions.assertThatThrownBy { EnergyPullSettings(from = LocalTime.of(6, 0), until = LocalTime.of(6, 0)) }.isInstanceOf(IllegalArgumentException::class.java)
        assertThat(EnergyPullSettings(maxAge = Duration.ofMinutes(10)).maxAge).isEqualTo(Duration.ofMinutes(10))
    }

    // ---------------------------------------------------------------- the report rule

    @Test
    fun `the report is fetched only when the latest value changed or for the first snapshot of the day`() {
        source.bodyBatteryLatest = 50
        source.bodyBatterySamples = listOf(BodyBatterySample(clock.now.minusSeconds(60), 50))

        val first = service.energyPullIfDue(TEST_USER, backoff)!!
        assertThat(first.snapshot).isEqualTo(SnapshotOutcome.Recorded)
        assertThat(first.report).describedAs("the first snapshot of the local day").isEqualTo(BodyBatteryRefresh.Done(newPoint = true))
        assertThat(reportCalls()).isEqualTo(1)

        // Another totals change (steps), the same latest value: a new snapshot row, but no report.
        clock.now = clock.now.plus(Duration.ofMinutes(20))
        source.steps = 9000
        val steps = service.energyPullIfDue(TEST_USER, backoff)!!
        assertThat(steps.snapshot).isEqualTo(SnapshotOutcome.Recorded)
        assertThat(steps.report).isNull()
        assertThat(reportCalls()).isEqualTo(1)

        // Nothing changed at all.
        clock.now = clock.now.plus(Duration.ofMinutes(20))
        assertThat(service.energyPullIfDue(TEST_USER, backoff)!!.report).isNull()
        assertThat(reportCalls()).isEqualTo(1)

        // The latest value changed: one report, whose reading is newer than the stored one.
        clock.now = clock.now.plus(Duration.ofMinutes(20))
        source.bodyBatteryLatest = 47
        source.bodyBatterySamples = listOf(BodyBatterySample(clock.now.minusSeconds(60), 47))
        val changed = service.energyPullIfDue(TEST_USER, backoff)!!
        assertThat(changed.report).isEqualTo(BodyBatteryRefresh.Done(newPoint = true))
        assertThat(changed.newPoint).isTrue()
        assertThat(reportCalls()).isEqualTo(2)
        assertThat(source.callsTo("bodyBattery").map { it.arg }.toSet()).describedAs("today only").containsExactly("${LocalDate.parse("2026-12-02")}..${LocalDate.parse("2026-12-02")}")
        assertThat(wellness.keys("bodyBattery")).containsExactly(LocalDate.parse("2026-12-02"))
    }

    @Test
    fun `a changed value whose report has no newer reading is not a new point`() {
        source.bodyBatteryLatest = 50
        source.bodyBatterySamples = listOf(BodyBatterySample(clock.now.minusSeconds(600), 50))
        service.energyPullIfDue(TEST_USER, backoff)
        clock.now = clock.now.plus(Duration.ofMinutes(20))
        source.bodyBatteryLatest = 49 // the summary moved, the report still ends at the same reading

        val outcome = service.energyPullIfDue(TEST_USER, backoff)!!

        assertThat(outcome.report).isEqualTo(BodyBatteryRefresh.Done(newPoint = false))
        assertThat(outcome.newPoint).isFalse()
    }

    @Test
    fun `a failed report is owed and asked again on the next due pull although the summary is unchanged`() {
        source.bodyBatteryLatest = 50
        source.beforeCall = { if (it.name == "bodyBattery") throw GarminSourceException.Unavailable("503") }
        val first = service.energyPullIfDue(TEST_USER, backoff)!!
        assertThat(first.report).isEqualTo(BodyBatteryRefresh.Failed(rateLimited = false))
        source.beforeCall = {}
        clock.now = clock.now.plus(Duration.ofMinutes(20))

        val second = service.energyPullIfDue(TEST_USER, backoff)!!

        assertThat(second.snapshot).isEqualTo(SnapshotOutcome.Unchanged)
        assertThat(second.report).isInstanceOf(BodyBatteryRefresh.Done::class.java)
        assertThat(reportCalls()).isEqualTo(2)
    }

    // ---------------------------------------------------------------- ADR 0001 A1

    @Test
    fun `no call while light calls are paused`() {
        source.beforeCall = { if (it.name == "activities") throw GarminSourceException.RateLimited("429 after the bounded back-off") }
        assertThat((service.pollActivities(TEST_USER) as PollOutcome.Failed).rateLimited).isTrue()
        source.beforeCall = {}
        source.calls.clear()

        assertThat(service.energyPullIfDue(TEST_USER, backoff)).describedAs("paused: nothing due, nothing called").isNull()
        assertThat(source.calls).isEmpty()

        // The hourly snapshot of the other users is unchanged: it does not obey the pause.
        assertThat(service.snapshotIfDue(other, hourly, backoff)).isEqualTo(SnapshotOutcome.Recorded)
        assertThat(source.callsTo("dailySummaries")).hasSize(1)

        clock.now = clock.now.plusSeconds(61)
        val resumed = service.energyPullIfDue(TEST_USER, backoff)
        assertThat(resumed).describedAs("the pause is over").isNotNull()
        assertThat(resumed?.report).isInstanceOf(BodyBatteryRefresh.Done::class.java)
    }

    @Test
    fun `a held refresh calls nothing and is no attempt`() {
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        source.beforeCall = {
            if (it.name == "dailySummaries") {
                entered.countDown()
                release.await()
            }
        }
        val run = CompletableFuture.supplyAsync { service.run(other, SyncTrigger.MANUAL) }
        try {
            assertThat(entered.await(5, TimeUnit.SECONDS)).isTrue()
            val callsBefore = source.calls.size

            assertThat(service.energyPullIfDue(TEST_USER, backoff)).isEqualTo(EnergyPullOutcome(SnapshotOutcome.AlreadyRunning))

            assertThat(source.calls).describedAs("held calls nothing").hasSize(callsBefore)
        } finally {
            release.countDown()
            run.get(10, TimeUnit.SECONDS)
        }
        source.beforeCall = {}
        source.calls.clear()
        progress.rows(TEST_USER).clear()

        // Not an attempt: the very next call, same instant, goes to Garmin.
        assertThat(service.energyPullIfDue(TEST_USER, backoff)!!.snapshot).isEqualTo(SnapshotOutcome.Recorded)
        assertThat(summaryCalls()).isEqualTo(1)
    }

    @Test
    fun `a rate-limited refresh starts the shared pause`() {
        source.beforeCall = { if (it.name == "bodyBattery") throw GarminSourceException.RateLimited("429") }

        val outcome = service.energyPullIfDue(TEST_USER, backoff)!!

        assertThat(outcome.report).isEqualTo(BodyBatteryRefresh.Failed(rateLimited = true))
        assertThat(outcome.rateLimited).describedAs("the tick ends for later users").isTrue()
        source.beforeCall = {}
        source.calls.clear()
        assertThat(service.energyPullIfDue(other, backoff)).isNull()
        assertThat(service.pollActivities(other)).describedAs("the poll obeys the same pause").isEqualTo(PollOutcome.Held)
        assertThat(service.refreshWeightToday(other)).isEqualTo(dev.garmincoach.core.port.WeighInRefresh.FAILED)
        assertThat(source.calls).isEmpty()
    }

    @Test
    fun `a rate-limited summary starts the pause and asks no report`() {
        source.beforeCall = { if (it.name == "dailySummaries") throw GarminSourceException.RateLimited("429") }

        val outcome = service.energyPullIfDue(TEST_USER, backoff)!!

        assertThat(outcome.rateLimited).isTrue()
        assertThat(outcome.report).isNull()
        assertThat(reportCalls()).isZero()
        source.beforeCall = {}
        source.calls.clear()
        assertThat(service.energyPullIfDue(other, backoff)).describedAs("the pause holds the next user").isNull()
        assertThat(source.calls).isEmpty()
    }

    @Test
    fun `a refresh writes no sync run and no sync state`() {
        source.bodyBatteryLatest = 50
        source.bodyBatterySamples = listOf(BodyBatterySample(clock.now.minusSeconds(60), 50))

        val outcome = service.energyPullIfDue(TEST_USER, backoff)

        assertThat(outcome?.report).describedAs("non-vacuity: a summary and a report were stored").isInstanceOf(BodyBatteryRefresh.Done::class.java)
        assertThat(runs.runs(TEST_USER)).isEmpty()
        assertThat(states.saves).isEmpty()
        assertThat(service.isRunning).describedAs("the lock is released").isFalse()
        assertThat(service.isRunningFor(TEST_USER)).isFalse()
    }

    @Test
    fun `a rejected key in a refresh is a failure of that user only, the lock is released and the tick goes on`() {
        source.beforeCall = { if (it.name == "bodyBattery") throw GarminSourceException.Unauthorized("401 after one retry") }

        val refresh = service.energyPullIfDue(TEST_USER, backoff)!!

        assertThat(refresh.report).isEqualTo(BodyBatteryRefresh.Failed(rateLimited = false))
        assertThat(refresh.rateLimited).describedAs("a 401 does not end the tick").isFalse()
        assertThat(service.isRunning).describedAs("the lock is released").isFalse()
        source.beforeCall = { throw GarminSourceException.Unauthorized("401 after one retry") }
        val summary = service.energyPullIfDue(other, backoff)!!
        assertThat(summary.snapshot).isInstanceOf(SnapshotOutcome.Failed::class.java)
        assertThat(summary.rateLimited).isFalse()
        source.beforeCall = {}
        source.calls.clear()
        assertThat(service.energyPullIfDue(UserId(3), backoff)).describedAs("no pause was started by a 401").isNotNull()
        assertThat(source.calls).isNotEmpty()
    }

    @Test
    fun `a user that sync would not run is not called`() {
        val unavailable = service { SyncAvailability.Disabled("no API key") }

        assertThat(unavailable.energyPullIfDue(TEST_USER, backoff)!!.snapshot).isInstanceOf(SnapshotOutcome.Failed::class.java)
        assertThat(source.calls).isEmpty()
    }

    @Test
    fun `an interrupt in the report restores the flag and is held`() {
        source.beforeCall = { if (it.name == "bodyBattery") throw GarminSourceException.Interrupted("shutdown") }

        val outcome = try {
            service.energyPullIfDue(TEST_USER, backoff)
        } finally {
            Thread.interrupted() // clear the flag the service restored
        }

        assertThat(outcome?.report).isEqualTo(BodyBatteryRefresh.Held)
        assertThat(service.isRunning).isFalse()
    }

    @Test
    fun `an interrupt in the summary restores the flag, is held and is no attempt`() {
        source.beforeCall = { if (it.name == "dailySummaries") throw GarminSourceException.Interrupted("shutdown") }

        val outcome = service.energyPullIfDue(TEST_USER, backoff)
        val flagRestored = Thread.interrupted() // also clears it for the rest of the test

        assertThat(outcome).describedAs("held, not a failure").isEqualTo(EnergyPullOutcome(SnapshotOutcome.AlreadyRunning))
        assertThat(flagRestored).isTrue()
        assertThat(service.isRunning).describedAs("the lock is released").isFalse()
        assertThat(reportCalls()).isZero()
        // No attempt was recorded: the very next call, same instant, goes to Garmin again.
        source.beforeCall = {}
        source.calls.clear()
        assertThat(service.energyPullIfDue(TEST_USER, backoff)!!.snapshot).isEqualTo(SnapshotOutcome.Recorded)
        assertThat(summaryCalls()).isEqualTo(1)
    }

    @Test
    fun `the full-run plan and the hourly snapshot are unchanged by the energy settings`() {
        // Core reads no switch: a snapshot of any user is the ADR 0005 snapshot, with no report call.
        assertThat(service.snapshotIfDue(TEST_USER, hourly, backoff)).isEqualTo(SnapshotOutcome.Recorded)
        assertThat(reportCalls()).isZero()
    }
}
