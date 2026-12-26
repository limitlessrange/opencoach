package dev.opencoach.app.scheduling

import dev.opencoach.app.auth.AuthProperties
import dev.opencoach.app.settings.SyncProperties
import dev.opencoach.core.model.UserId
import dev.opencoach.core.sync.PollOutcome
import dev.opencoach.core.sync.SyncAvailability
import dev.opencoach.core.sync.SyncOutcome
import dev.opencoach.core.sync.SyncService
import dev.opencoach.core.sync.SyncTrigger
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import io.mockk.verifyOrder
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.Timeout
import org.springframework.boot.context.properties.bind.Binder
import org.springframework.boot.context.properties.source.MapConfigurationPropertySource
import org.springframework.boot.env.YamlPropertySourceLoader
import org.springframework.core.env.MapPropertySource
import org.springframework.core.env.StandardEnvironment
import org.springframework.core.env.SystemEnvironmentPropertySource
import org.springframework.core.io.ClassPathResource
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneOffset
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

private val FIRST = UserId(7)
private val SECOND = UserId(8)
private val CLOCK: Clock = Clock.fixed(Instant.EPOCH, ZoneOffset.UTC)

/**
 * ADR 0001 A1 (backlog N7), the scheduler's part: the poll follows each user's snapshot check on the 5-minute tick, a rate limit
 * ends the tick, and the coach and push hooks run once after a poll that inserted an activity. When a poll is due is
 * `ActivityPollTest` (core).
 */
@Timeout(20)
class ActivityPollSchedulerTest {
    private val executor: ExecutorService = Executors.newSingleThreadExecutor()
    private val syncService = mockk<SyncService>(relaxed = true)
    private val events = CopyOnWriteArrayList<String>()
    private val users = FakeSyncUsers(listOf(FIRST, SECOND))

    private val coach = object : CoachTriggerHook {
        override fun afterCheckin(userId: UserId) = Unit
        override fun afterSync(userId: UserId) { events += "coach:${userId.value}" }
        override fun afterCalendarRefresh(userId: UserId) = Unit
    }
    private val pushes = NotificationHook { userId -> events += "push:${userId.value}" }

    @AfterEach
    fun stop() {
        executor.shutdownNow()
    }

    private fun scheduler() = SyncScheduler(
        syncService, SyncAvailabilityCheck { SyncAvailability.Enabled }, executor, SyncProperties(), users,
        AuthProperties(enabled = true), coach, TargetSnapshotHook.NONE, pushes, energyPull = EnergyPullGate.NEVER, clock = CLOCK,
    )

    private fun quietSnapshots() {
        every { syncService.snapshotIfDue(FIRST, any(), any()) } returns null
        every { syncService.snapshotIfDue(SECOND, any(), any()) } returns null
        every { syncService.pollActivitiesIfDue(FIRST) } returns null
        every { syncService.pollActivitiesIfDue(SECOND) } returns null
    }

    @Test
    fun `the tick polls each user after that user's snapshot check, one user at a time`() {
        quietSnapshots()

        scheduler().snapshotRun()

        verifyOrder {
            syncService.snapshotIfDue(FIRST, any(), any())
            syncService.pollActivitiesIfDue(FIRST)
            syncService.snapshotIfDue(SECOND, any(), any())
            syncService.pollActivitiesIfDue(SECOND)
        }
    }

    @Test
    fun `the coach and push hooks run once after a poll with a new activity and not after one without`() {
        quietSnapshots()
        every { syncService.pollActivitiesIfDue(FIRST) } returns PollOutcome.Done(listOf(41L, 42L))
        every { syncService.pollActivitiesIfDue(SECOND) } returns PollOutcome.Done(emptyList())

        scheduler().snapshotRun()

        assertThat(events).describedAs("the coach first, then the push evaluation, for the user with a new activity only").containsExactly("coach:7", "push:7")

        events.clear()
        for (outcome in listOf(PollOutcome.Held, PollOutcome.Failed(rateLimited = false), null)) {
            every { syncService.pollActivitiesIfDue(FIRST) } returns outcome
            every { syncService.pollActivitiesIfDue(SECOND) } returns outcome
            scheduler().snapshotRun()
        }
        assertThat(events).describedAs("a held, failed or not-due poll runs neither").isEmpty()
    }

    @Test
    fun `a failing hook after a poll does not stop the tick`() {
        quietSnapshots()
        every { syncService.pollActivitiesIfDue(FIRST) } returns PollOutcome.Done(listOf(41L))
        val failing = SyncScheduler(
            syncService, SyncAvailabilityCheck { SyncAvailability.Enabled }, executor, SyncProperties(), users, AuthProperties(enabled = true),
            coach, TargetSnapshotHook.NONE, NotificationHook { error("push service hiccup") },
            energyPull = EnergyPullGate.NEVER, clock = CLOCK,
        )

        failing.snapshotRun()

        verify(exactly = 1) { syncService.pollActivitiesIfDue(SECOND) }
    }

    @Test
    fun `a rate-limited poll ends the tick for later users`() {
        quietSnapshots()
        every { syncService.pollActivitiesIfDue(FIRST) } returns PollOutcome.Failed(rateLimited = true)

        scheduler().snapshotRun()

        verify(exactly = 0) { syncService.snapshotIfDue(SECOND, any(), any()) }
        verify(exactly = 0) { syncService.pollActivitiesIfDue(SECOND) }
        assertThat(events).isEmpty()
    }

    @Test
    fun `a rate-limited poll that stored activities first runs both hooks, then ends the tick`() {
        quietSnapshots()
        every { syncService.pollActivitiesIfDue(FIRST) } returns PollOutcome.Failed(rateLimited = true, inserted = listOf(7001L))

        scheduler().snapshotRun()

        assertThat(events).describedAs("the coach, then the push evaluation, for the stored activity").containsExactly("coach:7", "push:7")
        verify(exactly = 0) { syncService.snapshotIfDue(SECOND, any(), any()) }
        verify(exactly = 0) { syncService.pollActivitiesIfDue(SECOND) }
    }

    @Test
    fun `a scheduled round requested while the tick is busy runs right after the tick, once however many arrived`() {
        quietSnapshots()
        val scheduler = scheduler()
        every { syncService.pollActivitiesIfDue(FIRST) } answers {
            scheduler.frequentRun()
            scheduler.dailyRun()
            scheduler.frequentRun()
            verify(exactly = 0) { syncService.run(FIRST, SyncTrigger.SCHEDULED) } // not during the tick
            verify(exactly = 0) { syncService.run(SECOND, SyncTrigger.SCHEDULED) }
            null
        }

        scheduler.snapshotRun()

        verify(timeout = 5_000, exactly = 1) { syncService.run(FIRST, SyncTrigger.SCHEDULED) }
        verify(timeout = 5_000, exactly = 1) { syncService.run(SECOND, SyncTrigger.SCHEDULED) }
        executor.shutdown()
        executor.awaitTermination(5, TimeUnit.SECONDS)
        verify(exactly = 1) { syncService.run(FIRST, SyncTrigger.SCHEDULED) }
    }

    @Test
    fun `a scheduled round refused because a full run is in progress is not queued again`() {
        quietSnapshots()
        val started = CountDownLatch(1)
        val release = CountDownLatch(1)
        every { syncService.run(FIRST, SyncTrigger.MANUAL) } answers {
            started.countDown()
            release.await(10, TimeUnit.SECONDS)
            mockk<SyncOutcome>()
        }
        val scheduler = scheduler()
        assertThat(scheduler.requestRun(FIRST, SyncTrigger.MANUAL)).isEqualTo(SyncRequestResult.Started)
        assertThat(started.await(10, TimeUnit.SECONDS)).isTrue()

        scheduler.frequentRun()
        scheduler.snapshotRun() // skipped: the run holds the flag
        release.countDown()
        executor.shutdown()
        assertThat(executor.awaitTermination(10, TimeUnit.SECONDS)).isTrue()

        verify(exactly = 0) { syncService.run(FIRST, SyncTrigger.SCHEDULED) }
        verify(exactly = 0) { syncService.run(SECOND, SyncTrigger.SCHEDULED) }
    }

    @Test
    fun `a poll that throws is logged and the tick goes on with the next user`() {
        quietSnapshots()
        every { syncService.pollActivitiesIfDue(FIRST) } throws IllegalStateException("database hiccup")

        scheduler().snapshotRun()

        verify(exactly = 1) { syncService.pollActivitiesIfDue(SECOND) }
    }

    // ---- the properties (A1.8)

    private fun bind(vararg entries: Pair<String, String>): SyncProperties =
        Binder(MapConfigurationPropertySource(entries.toMap())).bind("garmincoach.sync", SyncProperties::class.java).get()

    @Test
    fun `the activity-poll properties bind, application yml writes the defaults out, and an interval under 10 minutes fails at startup`() {
        val bound = bind(
            "garmincoach.sync.activity-poll.enabled" to "false", "garmincoach.sync.activity-poll.interval" to "15m",
            "garmincoach.sync.activity-poll.from" to "07:30", "garmincoach.sync.activity-poll.until" to "21:00", "garmincoach.sync.activity-poll.max-enrichments" to "5",
        ).toSettings().activityPoll
        assertThat(bound.enabled).isFalse()
        assertThat(bound.interval).isEqualTo(Duration.ofMinutes(15))
        assertThat(bound.from).isEqualTo(LocalTime.of(7, 30))
        assertThat(bound.until).isEqualTo(LocalTime.of(21, 0))
        assertThat(bound.maxEnrichments).isEqualTo(5)

        val yml = YamlPropertySourceLoader().load("application", ClassPathResource("application.yml")).first()
        val ymlEnvironment = StandardEnvironment().also { it.propertySources.addFirst(yml) }
        val fromYml = Binder.get(ymlEnvironment).bind("garmincoach.sync", SyncProperties::class.java).get().toSettings().activityPoll
        assertThat(fromYml.enabled).isTrue()
        assertThat(fromYml.interval).isEqualTo(Duration.ofMinutes(20))
        assertThat(fromYml.from).isEqualTo(LocalTime.of(6, 0))
        assertThat(fromYml.until).isEqualTo(LocalTime.of(23, 0))
        assertThat(fromYml.maxEnrichments).isEqualTo(3)

        assertThatThrownBy { bind("garmincoach.sync.activity-poll.interval" to "9m").toSettings() }
            .describedAs("SyncConfiguration builds the settings at startup").isInstanceOf(IllegalArgumentException::class.java).hasMessageContaining("at least 10 minutes")
        assertThatThrownBy { bind("garmincoach.sync.activity-poll.from" to "23:00", "garmincoach.sync.activity-poll.until" to "06:00").toSettings() }
            .isInstanceOf(IllegalArgumentException::class.java)
        assertThatThrownBy { bind("garmincoach.sync.activity-poll.max-enrichments" to "11").toSettings() }.isInstanceOf(IllegalArgumentException::class.java)
    }

    @Test
    fun `GARMINCOACH_SYNC_ACTIVITYPOLL_ENABLED=false turns the poll off`() {
        val environment = StandardEnvironment()
        environment.propertySources.replace(
            StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME,
            SystemEnvironmentPropertySource(StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME, mapOf("GARMINCOACH_SYNC_ACTIVITYPOLL_ENABLED" to "false")))
        environment.propertySources.addLast(MapPropertySource("defaults", mapOf("garmincoach.sync.enabled" to "true")))

        val bound = Binder.get(environment).bind("garmincoach.sync", SyncProperties::class.java).get()

        assertThat(bound.activityPoll.enabled).isFalse()
    }
}
