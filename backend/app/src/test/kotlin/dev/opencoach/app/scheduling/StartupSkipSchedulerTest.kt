package dev.opencoach.app.scheduling

import ch.qos.logback.classic.Logger
import ch.qos.logback.classic.spi.ILoggingEvent
import ch.qos.logback.core.read.ListAppender
import dev.opencoach.app.auth.AuthProperties
import dev.opencoach.app.settings.SyncProperties
import dev.opencoach.core.model.UserId
import dev.opencoach.core.sync.port.SyncRunRepository
import dev.opencoach.core.sync.port.SyncStateRepository
import dev.opencoach.core.sync.StartupSkipCheck
import dev.opencoach.core.sync.StartupSkipRule
import dev.opencoach.core.sync.SyncAvailability
import dev.opencoach.core.sync.SyncOutcome
import dev.opencoach.core.sync.SyncRun
import dev.opencoach.core.sync.SyncRunStatus
import dev.opencoach.core.sync.SyncService
import dev.opencoach.core.sync.SyncSettings
import dev.opencoach.core.sync.SyncState
import dev.opencoach.core.sync.SyncStream
import dev.opencoach.core.sync.SyncTrigger
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.Timeout
import org.slf4j.LoggerFactory
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset
import java.util.Collections
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

private fun user(arg: Any?): UserId = arg as? UserId ?: UserId(arg as Long)

/**
 * ADR 0001 A2.5-A2.7: the startup round skips a user whose last completed run is recent and whose backfills are complete; a scheduled
 * or manual run never asks. The rule is the real [StartupSkipRule] over in-memory repositories; the sync service is a stub that
 * records who it ran.
 */
@Timeout(20)
class StartupSkipSchedulerTest {
    private val now = Instant.parse("2026-12-02T12:00:00Z")
    private val clock = Clock.fixed(now, ZoneOffset.UTC)
    private val a = UserId(1)
    private val b = UserId(2)
    private val executor: ExecutorService = Executors.newSingleThreadExecutor()
    private val syncService = mockk<SyncService>(relaxed = true)
    private val runs = FakeRuns()
    private val states = FakeStates()
    private val users = FakeSyncUsers(listOf(a, b))
    private val ran: MutableList<Pair<UserId, SyncTrigger>> = Collections.synchronizedList(mutableListOf())
    private val hooks: MutableList<String> = Collections.synchronizedList(mutableListOf())

    private val coach = object : CoachTriggerHook {
        override fun afterCheckin(userId: UserId) = Unit
        override fun afterSync(userId: UserId) {
            hooks += "coach $userId"
        }
        override fun afterCalendarRefresh(userId: UserId) = Unit
    }

    init {
        for (each in listOf(a, b)) {
            every { syncService.run(each, any()) } answers {
                ran += user(firstArg()) to secondArg<SyncTrigger>()
                val run = this@StartupSkipSchedulerTest.runs.start(each, secondArg(), now)
                SyncOutcome.Completed(run, null)
            }
            every { syncService.failStaleRuns(each) } answers { this@StartupSkipSchedulerTest.runs.failStaleRuns(each, now, now, "interrupted (application stopped)") }
        }
    }

    private fun scheduler(check: StartupSkipCheck, runOnStartup: Boolean = true) = SyncScheduler(
        syncService,
        SyncAvailabilityCheck { SyncAvailability.Enabled },
        executor,
        SyncProperties(runOnStartup = runOnStartup),
        users,
        AuthProperties(enabled = true),
        coach,
        { hooks += "target $it" },
        { hooks += "push $it" },
        check,
        energyPull = EnergyPullGate.NEVER,
        clock = clock,
    )

    private fun rule(within: Duration = Duration.ofMinutes(30)) =
        StartupSkipRule(runs, states, SyncSettings(zone = ZoneOffset.UTC, startupSkipWithin = within), clock)

    private fun awaitIdle() = executor.submit {}.get(5, TimeUnit.SECONDS)

    private fun completedRun(user: UserId, minutesAgo: Long, status: SyncRunStatus = SyncRunStatus.SUCCEEDED) {
        val started = now.minus(Duration.ofMinutes(minutesAgo + 1))
        val run = runs.start(user, SyncTrigger.SCHEDULED, started)
        runs.finish(user, run.id, status, now.minus(Duration.ofMinutes(minutesAgo)), null)
    }

    private fun backfillsComplete(user: UserId, except: SyncStream? = null) {
        for (stream in SyncStream.entries - listOfNotNull(except).toSet()) states.save(user, SyncState(stream, backfillCompletedAt = now.minusSeconds(86_400)))
    }

    private fun capturingLog(block: () -> Unit): List<String> {
        val logger = LoggerFactory.getLogger(SyncScheduler::class.java) as Logger
        val appender = ListAppender<ILoggingEvent>().apply { start() }
        logger.addAppender(appender)
        try {
            block()
        } finally {
            logger.detachAppender(appender)
        }
        return appender.list.map { it.formattedMessage }
    }

    @AfterEach
    fun stop() {
        executor.shutdownNow()
    }

    @Test
    fun `a startup round skips a user whose last completed run ended 10 minutes ago and runs one whose run ended 40 minutes ago`() {
        completedRun(a, minutesAgo = 10, status = SyncRunStatus.PARTIAL)
        completedRun(b, minutesAgo = 40)
        backfillsComplete(a)
        backfillsComplete(b)

        val lines = capturingLog {
            assertThat(scheduler(rule()).requestRound(SyncTrigger.STARTUP)).isEqualTo(SyncRequestResult.Started)
            awaitIdle()
        }

        assertThat(ran).containsExactly(b to SyncTrigger.STARTUP)
        assertThat(lines).contains("Startup sync of user 1 skipped: last completed run 10 min ago")
        assertThat(lines.filter { it.startsWith("Startup sync of user") }).hasSize(1)
    }

    @Test
    fun `a startup round runs a user whose last run was FAILED by the stale-run cleanup and nothing completed in 30 minutes`() {
        completedRun(a, minutesAgo = 120)
        runs.start(a, SyncTrigger.SCHEDULED, now.minus(Duration.ofMinutes(5))) // left RUNNING by the stopped process
        backfillsComplete(a)
        users.enabled = listOf(a)

        scheduler(rule()).onStartup()
        awaitIdle()

        assertThat(runs.runs(a).map { it.status }).contains(SyncRunStatus.FAILED)
        assertThat(ran).containsExactly(a to SyncTrigger.STARTUP)
    }

    @Test
    fun `a startup round runs a user with an incomplete backfill`() {
        completedRun(a, minutesAgo = 5)
        backfillsComplete(a, except = SyncStream.FOOD_LOG) // a first sync that a deploy interrupted
        users.enabled = listOf(a)

        scheduler(rule()).requestRound(SyncTrigger.STARTUP)
        awaitIdle()

        assertThat(ran).containsExactly(a to SyncTrigger.STARTUP)
    }

    @Test
    fun `a skipped user gets no sync_run row and no hook call`() {
        completedRun(a, minutesAgo = 10)
        backfillsComplete(a)
        users.enabled = listOf(a)
        val rowsBefore = runs.runs(a).size

        scheduler(rule()).requestRound(SyncTrigger.STARTUP)
        awaitIdle()

        assertThat(ran).isEmpty()
        assertThat(runs.runs(a)).hasSize(rowsBefore)
        assertThat(states.findAll(a).map { it.lastAttemptAt }).containsOnlyNulls()
        assertThat(hooks).isEmpty()
    }

    @Test
    fun `startup-skip-within 0 never skips`() {
        completedRun(a, minutesAgo = 0)
        backfillsComplete(a)
        users.enabled = listOf(a)

        scheduler(rule(within = Duration.ZERO)).requestRound(SyncTrigger.STARTUP)
        awaitIdle()

        assertThat(ran).containsExactly(a to SyncTrigger.STARTUP)
    }

    @Test
    fun `manual and scheduled rounds never skip by the startup rule`() {
        val asked = Collections.synchronizedList(mutableListOf<UserId>())
        val alwaysSkip = StartupSkipCheck { asked += it; 1L }
        val scheduler = scheduler(alwaysSkip)

        scheduler.requestRound(SyncTrigger.SCHEDULED)
        awaitIdle()
        scheduler.requestRun(a, SyncTrigger.MANUAL)
        awaitIdle()

        assertThat(ran).containsExactly(a to SyncTrigger.SCHEDULED, b to SyncTrigger.SCHEDULED, a to SyncTrigger.MANUAL)
        assertThat(asked).isEmpty()

        scheduler.requestRound(SyncTrigger.STARTUP)
        awaitIdle()

        assertThat(asked).containsExactly(a, b)
        assertThat(ran).hasSize(3) // the startup round skipped both
    }

    @Test
    fun `a failing skip check never blocks the startup run`() {
        users.enabled = listOf(a)

        val lines = capturingLog {
            scheduler(StartupSkipCheck { error("database hiccup") }).requestRound(SyncTrigger.STARTUP)
            awaitIdle()
        }

        assertThat(ran).containsExactly(a to SyncTrigger.STARTUP)
        assertThat(lines).contains("Startup skip check of user 1 failed (IllegalStateException); the user is synced")
        assertThat(lines.joinToString()).doesNotContain("database hiccup")
    }

    @Test
    fun `startup-skip-within and food-log-quiet-days bind, default to 30 minutes and 30 days, and bad values fail the settings`() {
        fun binder(vararg e: Pair<String, String>): SyncProperties =
            org.springframework.boot.context.properties.bind.Binder(org.springframework.boot.context.properties.source.MapConfigurationPropertySource(e.toMap()))
                .bind("garmincoach.sync", SyncProperties::class.java).get()
        val defaults = binder("garmincoach.sync.enabled" to "true")
        assertThat(defaults.startupSkipWithin).isEqualTo(Duration.ofMinutes(30))
        assertThat(defaults.foodLogQuietDays).isEqualTo(30)
        assertThat(defaults.toSettings().startupSkipWithin).isEqualTo(Duration.ofMinutes(30))

        val set = binder("garmincoach.sync.startup-skip-within" to "10m", "garmincoach.sync.food-log-quiet-days" to "7")
        assertThat(set.toSettings().startupSkipWithin).isEqualTo(Duration.ofMinutes(10))
        assertThat(set.toSettings().foodLogQuietDays).isEqualTo(7)
        assertThat(binder("garmincoach.sync.startup-skip-within" to "0").toSettings().startupSkipWithin).isZero()

        for (bad in listOf("garmincoach.sync.startup-skip-within" to "-1m", "garmincoach.sync.food-log-quiet-days" to "0", "garmincoach.sync.food-log-quiet-days" to "366")) {
            org.assertj.core.api.Assertions.assertThatThrownBy { binder(bad).toSettings() }.isInstanceOf(IllegalArgumentException::class.java)
        }
    }
}

private class FakeRuns : SyncRunRepository {
    private val byUser = mutableMapOf<UserId, MutableList<SyncRun>>()
    private var nextId = 1L

    fun runs(user: UserId): MutableList<SyncRun> = byUser.getOrPut(user) { mutableListOf() }

    override fun start(userId: UserId, trigger: SyncTrigger, at: Instant) = SyncRun(nextId++, trigger, at).also(runs(userId)::add)

    override fun finish(userId: UserId, runId: Long, status: SyncRunStatus, at: Instant, error: String?) {
        val list = runs(userId)
        val i = list.indexOfFirst { it.id == runId }
        list[i] = list[i].copy(status = status, finishedAt = at, error = error)
    }

    override fun latest(userId: UserId) = runs(userId).maxByOrNull { it.startedAt }

    override fun latestCompleted(userId: UserId) = runs(userId)
        .filter { (it.status == SyncRunStatus.SUCCEEDED || it.status == SyncRunStatus.PARTIAL) && it.finishedAt != null }
        .maxByOrNull { it.startedAt }

    override fun failStaleRuns(userId: UserId, startedBefore: Instant, at: Instant, error: String): Int {
        val list = runs(userId)
        var n = 0
        for (i in list.indices) if (list[i].status == SyncRunStatus.RUNNING && list[i].startedAt < startedBefore) {
            list[i] = list[i].copy(status = SyncRunStatus.FAILED, finishedAt = at, error = error)
            n++
        }
        return n
    }
}

private class FakeStates : SyncStateRepository {
    private val byUser = mutableMapOf<UserId, MutableMap<SyncStream, SyncState>>()

    override fun find(userId: UserId, stream: SyncStream) = byUser[userId]?.get(stream)
    override fun findAll(userId: UserId) = byUser[userId]?.values?.toList().orEmpty()
    override fun save(userId: UserId, state: SyncState) {
        byUser.getOrPut(userId) { mutableMapOf() }[state.stream] = state
    }
}
