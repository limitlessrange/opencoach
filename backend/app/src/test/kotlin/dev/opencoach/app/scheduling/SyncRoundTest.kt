package dev.opencoach.app.scheduling

import dev.opencoach.app.auth.AuthProperties
import dev.opencoach.app.settings.SyncProperties
import dev.opencoach.app.scope.UserScope
import dev.opencoach.core.model.UserId
import dev.opencoach.core.sync.SnapshotOutcome
import dev.opencoach.core.sync.SyncAbort
import dev.opencoach.core.sync.SyncAvailability
import dev.opencoach.core.sync.SyncOutcome
import dev.opencoach.core.sync.SyncRun
import dev.opencoach.core.sync.SyncRunStatus
import dev.opencoach.core.sync.SyncService
import dev.opencoach.core.sync.SyncTrigger
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.Timeout
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import java.util.Collections
import java.util.concurrent.CountDownLatch
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/** mockk hands a value-class argument to an answer unboxed (the Long), or boxed: either way the user it names. */
private fun userArg(arg: Any?): UserId = arg as? UserId ?: UserId(arg as Long)

/** ADR 0019 U6: a round is one executor task over the users that can be synced, one at a time, ordered by id. */
@Timeout(20)
class SyncRoundTest {
    private val a = UserId(1)
    private val b = UserId(2)
    private val c = UserId(3)

    /** Every user of these tests: mockk's any() cannot build a UserId (it is checked positive), so stubs name each. */
    private val everyone = listOf(a, b, c)
    private val executor: ExecutorService = Executors.newSingleThreadExecutor()
    private val syncService = mockk<SyncService>(relaxed = true)
    private val users = FakeSyncUsers(listOf(c, a, b).sortedBy { it.value })
    private val availability = mutableMapOf<UserId, SyncAvailability>(a to SyncAvailability.Enabled, b to SyncAvailability.Enabled, c to SyncAvailability.Enabled)

    /** Every syncService call as "<what> <user> in scope <scope>", in order. */
    private val calls: MutableList<String> = Collections.synchronizedList(mutableListOf())

    private fun scheduler(authEnabled: Boolean = true) = SyncScheduler(
        syncService,
        SyncAvailabilityCheck { availability[it] ?: SyncAvailability.Disabled("unknown") },
        executor,
        SyncProperties(runOnStartup = true),
        users,
        AuthProperties(enabled = authEnabled),
        energyPull = EnergyPullGate.NEVER,
        clock = Clock.fixed(Instant.EPOCH, ZoneOffset.UTC),
    )

    private fun completed(abort: SyncAbort? = null) = SyncOutcome.Completed(
        SyncRun(1, SyncTrigger.SCHEDULED, Instant.EPOCH, Instant.EPOCH, if (abort == null) SyncRunStatus.SUCCEEDED else SyncRunStatus.FAILED),
        abort,
    )

    private fun runs(outcomes: Map<UserId, SyncOutcome> = emptyMap()) {
        for (each in everyone) every { syncService.run(each, any()) } answers {
            val user = userArg(firstArg())
            calls += "run $user in scope ${UserScope.currentUserId()}"
            outcomes[user] ?: completed()
        }
    }

    private fun awaitIdle() = executor.submit {}.get(5, TimeUnit.SECONDS)

    @AfterEach
    fun stop() {
        executor.shutdownNow()
    }

    @Test
    fun `a round runs every user that can be synced, ordered by id, each in their own scope, on one executor task`() {
        runs()
        availability[b] = SyncAvailability.Disabled("No Garmin key yet: enter yours in Settings.")

        assertThat(scheduler().requestRound(SyncTrigger.SCHEDULED)).isEqualTo(SyncRequestResult.Started)
        awaitIdle()

        assertThat(calls).containsExactly("run 1 in scope 1", "run 3 in scope 3")
    }

    @Test
    fun `Garmin rejecting one user's key does not stop the round`() {
        runs(mapOf(a to completed(SyncAbort.UNAUTHORIZED)))

        scheduler().requestRound(SyncTrigger.SCHEDULED)
        awaitIdle()

        assertThat(calls).containsExactly("run 1 in scope 1", "run 2 in scope 2", "run 3 in scope 3")
    }

    @Test
    fun `RateLimited ends the round, so no later user is called`() {
        runs(mapOf(b to completed(SyncAbort.RATE_LIMITED)))

        scheduler().requestRound(SyncTrigger.SCHEDULED)
        awaitIdle()

        assertThat(calls).containsExactly("run 1 in scope 1", "run 2 in scope 2")
    }

    @Test
    fun `an interrupt ends the round`() {
        runs(mapOf(a to completed(SyncAbort.INTERRUPTED)))

        scheduler().requestRound(SyncTrigger.SCHEDULED)
        awaitIdle()

        assertThat(calls).containsExactly("run 1 in scope 1")
    }

    @Test
    fun `a user that became unavailable after the round started is skipped when their turn comes`() {
        for (each in everyone) every { syncService.run(each, any()) } answers {
            val user = userArg(firstArg())
            calls += "run $user in scope ${UserScope.currentUserId()}"
            if (user == a) availability[b] = SyncAvailability.Disabled(UserSyncAvailability.USER_UNAVAILABLE)
            completed()
        }

        scheduler().requestRound(SyncTrigger.SCHEDULED)
        awaitIdle()

        assertThat(calls).containsExactly("run 1 in scope 1", "run 3 in scope 3")
    }

    @Test
    fun `one user's crashing run does not stop the round`() {
        for (each in everyone) every { syncService.run(each, any()) } answers {
            val user = userArg(firstArg())
            calls += "run $user in scope ${UserScope.currentUserId()}"
            if (user == a) error("user deleted meanwhile") else completed()
        }

        scheduler().requestRound(SyncTrigger.SCHEDULED)
        awaitIdle()

        assertThat(calls).containsExactly("run 1 in scope 1", "run 2 in scope 2", "run 3 in scope 3")
    }

    @Test
    fun `with auth off the owner is the only user a round syncs`() {
        runs()

        scheduler(authEnabled = false).requestRound(SyncTrigger.SCHEDULED)
        awaitIdle()

        assertThat(calls).containsExactly("run 1 in scope 1")
    }

    @Test
    fun `a round with nobody to sync is Disabled with the one shared reason`() {
        availability.replaceAll { _, _ -> SyncAvailability.Disabled("Sync is disabled by configuration (garmincoach.sync.enabled=false)") }

        assertThat(scheduler().requestRound(SyncTrigger.SCHEDULED))
            .isEqualTo(SyncRequestResult.Disabled("Sync is disabled by configuration (garmincoach.sync.enabled=false)"))
        for (each in everyone) verify(exactly = 0) { syncService.run(each, any()) }
    }

    @Test
    fun `while a round is busy, a tick is skipped and Sync now of any user is AlreadyRunning`() {
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        for (each in everyone) every { syncService.run(each, any()) } answers {
            calls += "run ${userArg(firstArg())}"
            entered.countDown()
            release.await()
            completed()
        }
        val scheduler = scheduler()
        assertThat(scheduler.requestRound(SyncTrigger.SCHEDULED)).isEqualTo(SyncRequestResult.Started)
        assertThat(entered.await(5, TimeUnit.SECONDS)).isTrue()

        assertThat(scheduler.requestRound(SyncTrigger.SCHEDULED)).isEqualTo(SyncRequestResult.AlreadyRunning)
        assertThat(scheduler.requestRun(c, SyncTrigger.MANUAL)).isEqualTo(SyncRequestResult.AlreadyRunning)
        scheduler.snapshotRun()
        for (each in everyone) verify(exactly = 0) { syncService.snapshotIfDue(each, any(), any()) }

        release.countDown()
        awaitIdle()
        assertThat(calls).containsExactly("run 1", "run 2", "run 3")
    }

    @Test
    fun `Sync now runs only the asking user`() {
        runs()

        assertThat(scheduler().requestRun(b, SyncTrigger.MANUAL)).isEqualTo(SyncRequestResult.Started)
        awaitIdle()

        assertThat(calls).containsExactly("run 2 in scope 2")
    }

    @Test
    fun `Sync now while another user's run holds the sync lock is AlreadyRunning`() {
        every { syncService.isRunning } returns true

        assertThat(scheduler().requestRun(b, SyncTrigger.MANUAL)).isEqualTo(SyncRequestResult.AlreadyRunning)
    }

    @Test
    fun `the snapshot tick asks every user that can be synced, each in their own scope`() {
        availability[b] = SyncAvailability.Disabled("No Garmin key yet: enter yours in Settings.")
        for (each in everyone) every { syncService.snapshotIfDue(each, any(), any()) } answers {
            calls += "snapshot ${userArg(firstArg())} in scope ${UserScope.currentUserId()}"
            SnapshotOutcome.Recorded
        }

        scheduler().snapshotRun()

        assertThat(calls).containsExactly("snapshot 1 in scope 1", "snapshot 3 in scope 3")
    }

    @Test
    fun `one user's failing snapshot does not stop the others`() {
        for (each in everyone) every { syncService.snapshotIfDue(each, any(), any()) } answers {
            val user = userArg(firstArg())
            calls += "snapshot $user"
            if (user == a) error("db down") else SnapshotOutcome.Recorded
        }

        scheduler().snapshotRun()

        assertThat(calls).containsExactly("snapshot 1", "snapshot 2", "snapshot 3")
    }

    @Test
    fun `a rate-limited snapshot ends the snapshot tick, so no later user is asked`() {
        for (each in everyone) every { syncService.snapshotIfDue(each, any(), any()) } answers {
            val user = userArg(firstArg())
            calls += "snapshot $user"
            if (user == b) SnapshotOutcome.Failed("RateLimited", rateLimited = true) else SnapshotOutcome.Recorded
        }

        scheduler().snapshotRun()

        assertThat(calls).containsExactly("snapshot 1", "snapshot 2")
    }

    @Test
    fun `startup marks stale runs failed for every user, also disabled ones, each in their own scope`() {
        users.enabled = listOf(a, c)
        users.disabled = listOf(b)
        runs()
        for (each in everyone) every { syncService.failStaleRuns(each) } answers {
            calls += "cleanup ${userArg(firstArg())} in scope ${UserScope.currentUserId()}"
            0
        }

        scheduler().onStartup()
        awaitIdle()

        assertThat(calls).containsExactly(
            "cleanup 1 in scope 1", "cleanup 2 in scope 2", "cleanup 3 in scope 3",
            "run 1 in scope 1", "run 3 in scope 3",
        )
        assertThat(UserScope.currentUserId()).isNull()
    }
}
