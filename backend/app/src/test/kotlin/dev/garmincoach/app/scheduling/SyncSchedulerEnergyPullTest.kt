package dev.garmincoach.app.scheduling

import dev.garmincoach.app.auth.AuthProperties
import dev.garmincoach.app.config.SyncAvailabilityCheck
import dev.garmincoach.app.config.SyncProperties
import dev.garmincoach.core.model.UserId
import dev.garmincoach.core.sync.BodyBatteryRefresh
import dev.garmincoach.core.sync.EnergyPullOutcome
import dev.garmincoach.core.sync.SnapshotOutcome
import dev.garmincoach.core.sync.SyncAvailability
import dev.garmincoach.core.sync.SyncService
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.Timeout
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

private val ENERGY_USER = UserId(7)
private val PLAIN_USER = UserId(8)

/**
 * ADR 0034 section 3.5, the scheduler's part: which users get the 15-minute pull (Energie on, current consent, inside the window), the max
 * age each user is asked with, the push evaluation after a refresh with a new point, and a rate limit ending the tick. What the pull does is
 * `EnergyPullTest` (core).
 */
@Timeout(20)
class SyncSchedulerEnergyPullTest {
    private val executor: ExecutorService = Executors.newSingleThreadExecutor()
    private val syncService = mockk<SyncService>(relaxed = true)
    private val users = FakeSyncUsers(listOf(ENERGY_USER, PLAIN_USER))
    private val events = CopyOnWriteArrayList<String>()
    private var energyUsers: Set<UserId> = setOf(ENERGY_USER)
    private var now = Instant.parse("2026-12-02T10:00:00Z")
    private val zone = ZoneId.of("Europe/Amsterdam")
    private val clock = object : Clock() {
        override fun instant(): Instant = now
        override fun getZone(): ZoneId = ZoneOffset.UTC
        override fun withZone(zone: ZoneId): Clock = fixed(now, zone)
    }

    @AfterEach
    fun stop() {
        executor.shutdownNow()
    }

    private fun scheduler(properties: SyncProperties = SyncProperties(zone = zone), gate: EnergyPullGate = EnergyPullGate { it in energyUsers }) = SyncScheduler(
        syncService, SyncAvailabilityCheck { SyncAvailability.Enabled }, executor, properties, users, AuthProperties(enabled = true),
        CoachTriggerHook.NONE, TargetSnapshotHook.NONE, NotificationHook { events += "push:${it.value}" },
        energyPull = gate, clock = clock,
    )

    private fun quiet() {
        // mockk's any() cannot build a UserId: every user is named.
        for (user in listOf(ENERGY_USER, PLAIN_USER)) {
            every { syncService.snapshotIfDue(user, any(), any()) } returns null
            every { syncService.energyPullIfDue(user, any()) } returns null
            every { syncService.pollActivitiesIfDue(user) } returns null
        }
    }

    private fun noPulls() {
        for (user in listOf(ENERGY_USER, PLAIN_USER)) verify(exactly = 0) { syncService.energyPullIfDue(user, any()) }
    }

    @Test
    fun `the scheduler uses 15 minutes for an Energie user and 55 for others`() {
        quiet()

        scheduler().snapshotRun()

        // The pull's 15 minutes are core's (`SyncSettings.energyPull`, EnergyPullTest); the scheduler only chooses who gets the pull.
        verify(exactly = 1) { syncService.energyPullIfDue(ENERGY_USER, Duration.ofMinutes(15)) }
        verify(exactly = 0) { syncService.snapshotIfDue(ENERGY_USER, any(), any()) }
        verify(exactly = 1) { syncService.snapshotIfDue(PLAIN_USER, Duration.ofMinutes(55), Duration.ofMinutes(15)) }
        verify(exactly = 0) { syncService.energyPullIfDue(PLAIN_USER, any()) }
    }

    @Test
    fun `the scheduler passes the configured failure back-off and core applies the floor`() {
        quiet()

        scheduler(SyncProperties(zone = zone, snapshotFailureBackoff = Duration.ofMinutes(2))).snapshotRun()

        verify(exactly = 1) { syncService.energyPullIfDue(ENERGY_USER, Duration.ofMinutes(2)) }
    }

    @Test
    fun `a user without consent keeps the hourly snapshot`() {
        quiet()

        scheduler(gate = EnergyPullGate { false }).snapshotRun()

        noPulls()
        verify(exactly = 1) { syncService.snapshotIfDue(ENERGY_USER, Duration.ofMinutes(55), Duration.ofMinutes(15)) }
    }

    @Test
    fun `a gate that fails leaves the user on the hourly snapshot`() {
        quiet()

        scheduler(gate = EnergyPullGate { error("db down") }).snapshotRun()

        noPulls()
        verify(exactly = 1) { syncService.snapshotIfDue(ENERGY_USER, Duration.ofMinutes(55), Duration.ofMinutes(15)) }
    }

    @Test
    fun `outside 06 to 23 local time every user keeps the hourly snapshot, DST by local time`() {
        quiet()
        // 05:59 and 23:00 in Amsterdam in winter (UTC+1), then 05:59 and 23:00 in summer time (UTC+2).
        for (time in listOf("2026-12-02T04:59:00Z", "2026-12-02T22:00:00Z", "2026-07-01T03:59:00Z", "2026-07-01T21:00:00Z")) {
            now = Instant.parse(time)
            scheduler().snapshotRun()
        }
        noPulls()
        verify(exactly = 4) { syncService.snapshotIfDue(ENERGY_USER, Duration.ofMinutes(55), Duration.ofMinutes(15)) }

        for (time in listOf("2026-12-02T05:00:00Z", "2026-12-02T21:59:00Z", "2026-07-01T04:00:00Z", "2026-07-01T20:59:00Z")) {
            now = Instant.parse(time)
            scheduler().snapshotRun()
        }
        verify(exactly = 4) { syncService.energyPullIfDue(ENERGY_USER, any()) }
    }

    @Test
    fun `the push evaluation runs after a refresh with a new point and not without`() {
        quiet()
        every { syncService.energyPullIfDue(ENERGY_USER, any()) } returns EnergyPullOutcome(SnapshotOutcome.Recorded, BodyBatteryRefresh.Done(newPoint = true))

        scheduler().snapshotRun()
        assertThat(events).describedAs("a stored new report point").containsExactly("push:7")

        events.clear()
        for (outcome in listOf(
            EnergyPullOutcome(SnapshotOutcome.Recorded, BodyBatteryRefresh.Done(newPoint = false)),
            EnergyPullOutcome(SnapshotOutcome.Recorded),
            EnergyPullOutcome(SnapshotOutcome.Unchanged),
            EnergyPullOutcome(SnapshotOutcome.AlreadyRunning),
            EnergyPullOutcome(SnapshotOutcome.Recorded, BodyBatteryRefresh.Failed(rateLimited = false)),
            EnergyPullOutcome(SnapshotOutcome.Recorded, BodyBatteryRefresh.Held),
            null,
        )) {
            every { syncService.energyPullIfDue(ENERGY_USER, any()) } returns outcome
            scheduler().snapshotRun()
        }
        assertThat(events).describedAs("no push evaluation without a new point").isEmpty()
    }

    @Test
    fun `a failing push evaluation after a pull does not stop the tick`() {
        quiet()
        every { syncService.energyPullIfDue(ENERGY_USER, any()) } returns EnergyPullOutcome(SnapshotOutcome.Recorded, BodyBatteryRefresh.Done(true))
        val failing = SyncScheduler(
            syncService, SyncAvailabilityCheck { SyncAvailability.Enabled }, executor, SyncProperties(zone = zone), users, AuthProperties(enabled = true),
            CoachTriggerHook.NONE, TargetSnapshotHook.NONE, NotificationHook { error("push service hiccup") },
            energyPull = EnergyPullGate { it == ENERGY_USER }, clock = clock,
        )

        failing.snapshotRun()

        verify(exactly = 1) { syncService.snapshotIfDue(PLAIN_USER, any(), any()) }
    }

    @Test
    fun `a rate-limited pull ends the tick for later users, also when only the report was limited`() {
        quiet()
        for (limited in listOf(
            EnergyPullOutcome(SnapshotOutcome.Failed("RateLimited", rateLimited = true)),
            EnergyPullOutcome(SnapshotOutcome.Recorded, BodyBatteryRefresh.Failed(rateLimited = true)),
        )) {
            every { syncService.energyPullIfDue(ENERGY_USER, any()) } returns limited
            scheduler().snapshotRun()
        }

        verify(exactly = 0) { syncService.snapshotIfDue(PLAIN_USER, any(), any()) }
        verify(exactly = 0) { syncService.pollActivitiesIfDue(PLAIN_USER) }
    }

    @Test
    fun `a held pull goes on to the poll and the next user`() {
        quiet()
        every { syncService.energyPullIfDue(ENERGY_USER, any()) } returns EnergyPullOutcome(SnapshotOutcome.AlreadyRunning)

        scheduler().snapshotRun()

        verify(exactly = 1) { syncService.pollActivitiesIfDue(ENERGY_USER) }
        verify(exactly = 1) { syncService.snapshotIfDue(PLAIN_USER, any(), any()) }
    }
}
