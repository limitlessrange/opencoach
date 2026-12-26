package dev.opencoach.app.scheduling

import dev.opencoach.app.settings.SyncProperties
import dev.opencoach.app.auth.AuthProperties
import dev.opencoach.app.scope.UserScope
import dev.opencoach.core.model.UserId
import dev.opencoach.core.sync.SnapshotOutcome
import dev.opencoach.core.sync.SyncAvailability
import dev.opencoach.core.sync.SyncOutcome
import dev.opencoach.core.sync.SyncRun
import dev.opencoach.core.sync.SyncRunStatus
import dev.opencoach.core.sync.SyncService
import dev.opencoach.core.sync.SyncTrigger
import io.mockk.confirmVerified
import io.mockk.every
import io.mockk.excludeRecords
import io.mockk.mockk
import io.mockk.verify
import io.mockk.verifyOrder
import ch.qos.logback.classic.Level
import ch.qos.logback.classic.Logger
import ch.qos.logback.classic.spi.ILoggingEvent
import ch.qos.logback.core.read.ListAppender
import org.slf4j.LoggerFactory
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.Timeout
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.Semaphore
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

private const val OWNER_ID = 7L
private const val NO_SCOPE = -1L
private val CLOCK: Clock = Clock.fixed(Instant.EPOCH, ZoneOffset.UTC)
private val OWNER = UserId(OWNER_ID)

/** `app_user` as the scheduler sees it, without a database. */
class FakeSyncUsers(var enabled: List<UserId>, var disabled: List<UserId> = emptyList()) : SyncUsers {
    override fun enabledUserIds() = enabled
    override fun allUserIds() = (enabled + disabled).sortedBy { it.value }
    override fun isEnabled(userId: UserId) = userId in enabled
    override fun ownerId() = allUserIds().firstOrNull()
}

@Timeout(20)
class SyncSchedulerTest {
    private val executor: ExecutorService = Executors.newSingleThreadExecutor()
    private val syncService = mockk<SyncService>(relaxed = true).also {
        // mockk's any() cannot build a UserId (checked positive), so "no run/snapshot for any user" is checked with
        // confirmVerified: every recorded call must be verified, except the busy check, which is not recorded.
        excludeRecords { it.isRunning }
    }
    private var availability: SyncAvailability = SyncAvailability.Enabled

    /** With auth off, as in these single-user tests, the owner is the only user a round syncs (ADR 0019 U1). */
    private val users = FakeSyncUsers(listOf(OWNER))

    private fun scheduler(runOnStartup: Boolean = true, properties: SyncProperties = SyncProperties(runOnStartup = runOnStartup)) =
        SyncScheduler(syncService, SyncAvailabilityCheck { availability }, executor, properties, users, AuthProperties(), energyPull = EnergyPullGate.NEVER, clock = CLOCK)

    @Test
    fun `the run, the snapshot and the stale-run cleanup all act in the scope of their user, also on the sync executor`() {
        val scopes = ConcurrentHashMap<String, Long>()
        val ran = CountDownLatch(1)
        every { syncService.failStaleRuns(OWNER) } answers {
            scopes["cleanup"] = UserScope.currentUserId() ?: NO_SCOPE
            0
        }
        every { syncService.run(OWNER, SyncTrigger.STARTUP) } answers {
            scopes["run"] = UserScope.currentUserId() ?: NO_SCOPE
            ran.countDown()
            SyncOutcome.AlreadyRunning
        }
        every { syncService.snapshotIfDue(OWNER, any(), any()) } answers {
            scopes["snapshot"] = UserScope.currentUserId() ?: NO_SCOPE
            null
        }
        val scheduler = scheduler()

        scheduler.snapshotRun()
        scheduler.onStartup()
        assertThat(ran.await(5, TimeUnit.SECONDS)).isTrue()

        assertThat(scopes).containsExactlyInAnyOrderEntriesOf(mapOf("cleanup" to OWNER_ID, "run" to OWNER_ID, "snapshot" to OWNER_ID))
        // The caller's thread is outside any scope again.
        assertThat(UserScope.currentUserId()).isNull()
    }

    @AfterEach
    fun stop() {
        executor.shutdownNow()
    }

    @Test
    fun `snapshotRun skips when sync is not available and does not call the service`() {
        availability = SyncAvailability.Disabled("no API key")

        scheduler().snapshotRun()

        confirmVerified(syncService) // no snapshot (nor anything else) for any user
    }

    @Test
    fun `snapshotRun asks snapshotIfDue with the configured max age and failure back-off`() {
        every { syncService.snapshotIfDue(OWNER, any(), any()) } returns null
        val properties = SyncProperties(snapshotMaxAge = Duration.ofMinutes(40), snapshotFailureBackoff = Duration.ofMinutes(7))

        scheduler(properties = properties).snapshotRun()

        verify(exactly = 1) { syncService.snapshotIfDue(OWNER, Duration.ofMinutes(40), Duration.ofMinutes(7)) }
    }

    @Test
    fun `snapshotRun calls snapshotIfDue on the calling thread, not the sync executor`() {
        var calledOn: String? = null
        every { syncService.snapshotIfDue(OWNER, any(), any()) } answers {
            calledOn = Thread.currentThread().name
            SnapshotOutcome.Recorded
        }

        scheduler().snapshotRun()

        assertThat(calledOn).isEqualTo(Thread.currentThread().name)
    }

    @Test
    fun `a failed snapshot is only logged, and releases the flag so a manual run can start`() {
        every { syncService.snapshotIfDue(OWNER, any(), any()) } returns SnapshotOutcome.Failed("boom")
        val scheduler = scheduler()

        scheduler.snapshotRun()

        verify(exactly = 1) { syncService.snapshotIfDue(OWNER, any(), any()) }
        verify(exactly = 1) { syncService.pollActivitiesIfDue(OWNER) } // a failed snapshot does not skip the poll (ADR 0001 A1.3)
        confirmVerified(syncService) // no run for any user
        assertThat(scheduler.requestRun(OWNER, SyncTrigger.MANUAL)).isEqualTo(SyncRequestResult.Started)
    }

    @Test
    fun `snapshotRun does not call snapshotToday while a full run is submitted`() {
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        every { syncService.run(OWNER, any()) } answers {
            entered.countDown()
            release.await()
            SyncOutcome.AlreadyRunning
        }
        val scheduler = scheduler()
        assertThat(scheduler.requestRun(OWNER, SyncTrigger.MANUAL)).isEqualTo(SyncRequestResult.Started)
        assertThat(entered.await(5, TimeUnit.SECONDS)).isTrue()

        scheduler.snapshotRun()

        verify(exactly = 1) { syncService.run(OWNER, SyncTrigger.MANUAL) }
        confirmVerified(syncService) // no snapshot for any user
        release.countDown()
        executor.submit {}.get(5, TimeUnit.SECONDS)
        scheduler.snapshotRun() // the flag is free again
        verify(exactly = 1) { syncService.snapshotIfDue(OWNER, any(), any()) }
    }

    @Test
    fun `requestRun is AlreadyRunning while a snapshot is in progress, Started after it`() {
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        every { syncService.snapshotIfDue(OWNER, any(), any()) } answers {
            entered.countDown()
            release.await()
            SnapshotOutcome.Recorded
        }
        val scheduler = scheduler()
        val snapshot = Thread { scheduler.snapshotRun() }.apply { start() }
        try {
            assertThat(entered.await(5, TimeUnit.SECONDS)).isTrue()

            assertThat(scheduler.requestRun(OWNER, SyncTrigger.MANUAL)).isEqualTo(SyncRequestResult.AlreadyRunning)
            verify(exactly = 1) { syncService.snapshotIfDue(OWNER, any(), any()) }
            confirmVerified(syncService) // no run for any user
        } finally {
            release.countDown()
            snapshot.join(5000)
        }
        assertThat(scheduler.requestRun(OWNER, SyncTrigger.MANUAL)).isEqualTo(SyncRequestResult.Started)
    }

    @Test
    fun `requestRun is Disabled with the reason when sync is not available, and does not run`() {
        availability = SyncAvailability.Disabled("no API key")

        assertThat(scheduler().requestRun(OWNER, SyncTrigger.MANUAL)).isEqualTo(SyncRequestResult.Disabled("no API key"))

        confirmVerified(syncService) // no run for any user
    }

    @Test
    fun `requestRun is Started and runs the sync on the executor thread with the trigger`() {
        val ranOn = CompletableFuture<String>()
        every { syncService.run(OWNER, SyncTrigger.SCHEDULED) } answers {
            ranOn.complete(Thread.currentThread().name)
            SyncOutcome.AlreadyRunning
        }

        assertThat(scheduler().requestRun(OWNER, SyncTrigger.SCHEDULED)).isEqualTo(SyncRequestResult.Started)

        assertThat(ranOn.get(5, TimeUnit.SECONDS)).isNotEqualTo(Thread.currentThread().name)
    }

    /** Records which users the coach heard about (ADR 0021 section 4.3). */
    private class RecordingCoach : CoachTriggerHook {
        val synced = CopyOnWriteArrayList<UserId>()
        override fun afterCheckin(userId: UserId) = Unit
        override fun afterSync(userId: UserId) { synced += userId }
        override fun afterCalendarRefresh(userId: UserId) = Unit
    }

    @Test
    fun `the coach hears about a finished run of its user, after the run, and never about a run that did not happen`() {
        val coach = RecordingCoach()
        val outcomes = LinkedBlockingQueue<SyncOutcome>(
            listOf(
                SyncOutcome.Completed(SyncRun(1, SyncTrigger.MANUAL, Instant.EPOCH, Instant.EPOCH, SyncRunStatus.SUCCEEDED), null),
                SyncOutcome.AlreadyRunning,
                SyncOutcome.Disabled("no key"),
            ),
        )
        val ran = Semaphore(0)
        every { syncService.run(OWNER, SyncTrigger.MANUAL) } answers { outcomes.take().also { ran.release() } }
        val scheduler = SyncScheduler(syncService, SyncAvailabilityCheck { availability }, executor, SyncProperties(), users, AuthProperties(), coach, energyPull = EnergyPullGate.NEVER, clock = CLOCK)

        repeat(3) {
            assertThat(scheduler.requestRun(OWNER, SyncTrigger.MANUAL)).isEqualTo(SyncRequestResult.Started)
            assertThat(ran.tryAcquire(5, TimeUnit.SECONDS)).isTrue()
            executor.submit {}.get(5, TimeUnit.SECONDS)
        }

        assertThat(coach.synced).containsExactly(OWNER)
    }

    @Test
    fun `today's food target is stored after a completed run, never after one that did not happen, and a failure there does not fail the run (ADR 0022 F7)`() {
        val stored = CopyOnWriteArrayList<UserId>()
        val outcomes = LinkedBlockingQueue<SyncOutcome>(
            listOf(
                SyncOutcome.Completed(SyncRun(1, SyncTrigger.MANUAL, Instant.EPOCH, Instant.EPOCH, SyncRunStatus.SUCCEEDED), null),
                SyncOutcome.AlreadyRunning,
                SyncOutcome.Completed(SyncRun(2, SyncTrigger.MANUAL, Instant.EPOCH, Instant.EPOCH, SyncRunStatus.SUCCEEDED), null),
            ),
        )
        val ran = Semaphore(0)
        every { syncService.run(OWNER, SyncTrigger.MANUAL) } answers { outcomes.take().also { ran.release() } }
        val hook = TargetSnapshotHook { userId -> stored += userId; if (stored.size == 2) error("database hiccup") }
        val scheduler = SyncScheduler(syncService, SyncAvailabilityCheck { availability }, executor, SyncProperties(), users, AuthProperties(), CoachTriggerHook.NONE, hook, energyPull = EnergyPullGate.NEVER, clock = CLOCK)

        repeat(3) {
            assertThat(scheduler.requestRun(OWNER, SyncTrigger.MANUAL)).isEqualTo(SyncRequestResult.Started)
            assertThat(ran.tryAcquire(5, TimeUnit.SECONDS)).isTrue()
            executor.submit {}.get(5, TimeUnit.SECONDS)
        }

        assertThat(stored).containsExactly(OWNER, OWNER)
    }

    @Test
    fun `the push evaluation runs after a completed run of its user, never after one that did not happen, and a failure there does not fail the run (ADR 0031)`() {
        val evaluated = CopyOnWriteArrayList<UserId>()
        val outcomes = LinkedBlockingQueue<SyncOutcome>(
            listOf(
                SyncOutcome.Completed(SyncRun(1, SyncTrigger.MANUAL, Instant.EPOCH, Instant.EPOCH, SyncRunStatus.SUCCEEDED), null),
                SyncOutcome.AlreadyRunning,
                SyncOutcome.Completed(SyncRun(2, SyncTrigger.MANUAL, Instant.EPOCH, Instant.EPOCH, SyncRunStatus.PARTIAL), null),
                SyncOutcome.Completed(SyncRun(3, SyncTrigger.MANUAL, Instant.EPOCH, Instant.EPOCH, SyncRunStatus.SUCCEEDED), null),
            ),
        )
        val ran = Semaphore(0)
        every { syncService.run(OWNER, SyncTrigger.MANUAL) } answers { outcomes.take().also { ran.release() } }
        val hook = NotificationHook { userId -> evaluated += userId; if (evaluated.size == 2) error("push service hiccup") }
        val scheduler = SyncScheduler(
            syncService, SyncAvailabilityCheck { availability }, executor, SyncProperties(), users, AuthProperties(), CoachTriggerHook.NONE, TargetSnapshotHook.NONE, hook,
            energyPull = EnergyPullGate.NEVER, clock = CLOCK,
        )

        repeat(4) {
            assertThat(scheduler.requestRun(OWNER, SyncTrigger.MANUAL)).isEqualTo(SyncRequestResult.Started)
            assertThat(ran.tryAcquire(5, TimeUnit.SECONDS)).isTrue()
            executor.submit {}.get(5, TimeUnit.SECONDS)
        }

        assertThat(evaluated).containsExactly(OWNER, OWNER, OWNER)
    }

    @Test
    fun `requestRun is AlreadyRunning while a run is blocked, and Started again once it ended`() {
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        every { syncService.run(OWNER, any()) } answers {
            entered.countDown()
            release.await()
            SyncOutcome.AlreadyRunning
        }
        val scheduler = scheduler()

        assertThat(scheduler.requestRun(OWNER, SyncTrigger.MANUAL)).isEqualTo(SyncRequestResult.Started)
        assertThat(entered.await(5, TimeUnit.SECONDS)).isTrue()

        assertThat(scheduler.requestRun(OWNER, SyncTrigger.MANUAL)).isEqualTo(SyncRequestResult.AlreadyRunning)
        assertThat(scheduler.requestRun(OWNER, SyncTrigger.SCHEDULED)).isEqualTo(SyncRequestResult.AlreadyRunning)

        release.countDown()
        executor.submit {}.get(5, TimeUnit.SECONDS) // the run ended before this no-op ran (single thread)
        assertThat(scheduler.requestRun(OWNER, SyncTrigger.MANUAL)).isEqualTo(SyncRequestResult.Started)
    }

    @Test
    fun `requestRun is AlreadyRunning when the service itself reports a run in progress`() {
        every { syncService.isRunning } returns true

        assertThat(scheduler().requestRun(OWNER, SyncTrigger.MANUAL)).isEqualTo(SyncRequestResult.AlreadyRunning)

        confirmVerified(syncService) // no run for any user
    }

    @Test
    fun `a failing run does not kill the executor and frees the slot`() {
        val calls = AtomicInteger()
        every { syncService.run(OWNER, any()) } answers {
            calls.incrementAndGet()
            error("boom")
        }
        val scheduler = scheduler()

        assertThat(scheduler.requestRun(OWNER, SyncTrigger.MANUAL)).isEqualTo(SyncRequestResult.Started)
        executor.submit {}.get(5, TimeUnit.SECONDS)

        assertThat(scheduler.requestRun(OWNER, SyncTrigger.MANUAL)).isEqualTo(SyncRequestResult.Started)
        executor.submit {}.get(5, TimeUnit.SECONDS)
        assertThat(calls.get()).isEqualTo(2)
    }

    @Test
    fun `a request after shutdown is rejected cleanly as Disabled and keeps being rejected, never AlreadyRunning`() {
        val scheduler = scheduler()
        executor.shutdown()

        assertThat(scheduler.requestRun(OWNER, SyncTrigger.MANUAL)).isEqualTo(SyncRequestResult.Disabled("Application is shutting down"))
        assertThat(scheduler.requestRun(OWNER, SyncTrigger.MANUAL)).isEqualTo(SyncRequestResult.Disabled("Application is shutting down"))
        confirmVerified(syncService) // no run for any user
    }

    @Test
    fun `destroy lets a running sync finish and then terminates the executor`() {
        val entered = CountDownLatch(1)
        val finished = AtomicBoolean(false)
        every { syncService.run(OWNER, any()) } answers {
            entered.countDown()
            Thread.sleep(300)
            finished.set(true)
            SyncOutcome.AlreadyRunning
        }
        val scheduler = scheduler()
        scheduler.requestRun(OWNER, SyncTrigger.MANUAL)
        assertThat(entered.await(5, TimeUnit.SECONDS)).isTrue()

        scheduler.destroy()

        assertThat(finished).isTrue()
        assertThat(executor.isTerminated).isTrue()
    }

    @Test
    fun `destroy interrupts a run that outlives the grace period`() {
        val entered = CountDownLatch(1)
        val interrupted = CountDownLatch(1)
        val wroteFailedRow = AtomicBoolean(false)
        every { syncService.run(OWNER, any()) } answers {
            entered.countDown()
            try {
                CountDownLatch(1).await()
            } catch (e: InterruptedException) {
                interrupted.countDown()
                Thread.sleep(300) // the interrupted run still writes its FAILED row
                wroteFailedRow.set(true)
                Thread.currentThread().interrupt()
            }
            SyncOutcome.AlreadyRunning
        }
        val scheduler = scheduler().apply { shutdownGrace = Duration.ofMillis(100) }
        scheduler.requestRun(OWNER, SyncTrigger.MANUAL)
        assertThat(entered.await(5, TimeUnit.SECONDS)).isTrue()

        scheduler.destroy()

        assertThat(interrupted.await(5, TimeUnit.SECONDS)).isTrue()
        assertThat(wroteFailedRow).isTrue()
        assertThat(executor.isTerminated).isTrue()
    }

    @Test
    fun `startup marks stale runs failed before it requests the startup run`() {
        val ran = CountDownLatch(1)
        every { syncService.run(OWNER, SyncTrigger.STARTUP) } answers {
            ran.countDown()
            SyncOutcome.AlreadyRunning
        }

        scheduler().onStartup()

        assertThat(ran.await(5, TimeUnit.SECONDS)).isTrue()
        verifyOrder {
            syncService.failStaleRuns(OWNER)
            syncService.run(OWNER, SyncTrigger.STARTUP)
        }
    }

    @Test
    fun `stale runs are cleaned up even when the startup run is switched off, and a cleanup failure does not stop startup`() {
        every { syncService.failStaleRuns(OWNER) } throws IllegalStateException("db down")

        scheduler(runOnStartup = false).onStartup()

        verify(exactly = 1) { syncService.failStaleRuns(OWNER) }
        confirmVerified(syncService) // no run for any user
    }

    private fun skipLogs(block: () -> Unit): List<ILoggingEvent> {
        val logger = LoggerFactory.getLogger(SyncScheduler::class.java) as Logger
        val previous = logger.level
        val appender = ListAppender<ILoggingEvent>().apply { start() }
        logger.level = Level.DEBUG
        logger.addAppender(appender)
        try {
            block()
        } finally {
            logger.detachAppender(appender)
            logger.level = previous
        }
        return appender.list.filter { it.formattedMessage.startsWith("Skipped progress snapshot") }
    }

    @Test
    fun `a repeated snapshot skip reason logs at INFO once, a changed reason logs at INFO again`() {
        val scheduler = scheduler()
        val events = skipLogs {
            availability = SyncAvailability.Disabled("no API key")
            scheduler.snapshotRun()
            scheduler.snapshotRun()
            availability = SyncAvailability.Disabled("sync disabled")
            scheduler.snapshotRun()
            scheduler.snapshotRun()
        }

        assertThat(events.map { it.level }).containsExactly(Level.INFO, Level.DEBUG, Level.INFO, Level.DEBUG)
        assertThat(events[2].formattedMessage).endsWith("sync disabled")
    }

    @Test
    fun `a skip after a tick that was not skipped logs at INFO again`() {
        every { syncService.snapshotIfDue(OWNER, any(), any()) } returns null
        val scheduler = scheduler()
        val events = skipLogs {
            availability = SyncAvailability.Disabled("no API key")
            scheduler.snapshotRun()
            availability = SyncAvailability.Enabled
            scheduler.snapshotRun()
            availability = SyncAvailability.Disabled("no API key")
            scheduler.snapshotRun()
        }

        assertThat(events.map { it.level }).containsExactly(Level.INFO, Level.INFO)
    }
}
