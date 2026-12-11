package dev.garmincoach.app.scheduling

import dev.garmincoach.app.auth.AuthProperties
import dev.garmincoach.app.config.SyncAvailabilityCheck
import dev.garmincoach.app.config.SyncProperties
import dev.garmincoach.app.persistence.UserScope
import dev.garmincoach.core.model.UserId
import dev.garmincoach.core.sync.PollOutcome
import dev.garmincoach.core.sync.SnapshotOutcome
import dev.garmincoach.core.sync.SyncAbort
import dev.garmincoach.core.sync.StartupSkipCheck
import dev.garmincoach.core.sync.SyncAvailability
import dev.garmincoach.core.sync.SyncOutcome
import dev.garmincoach.core.sync.SyncService
import dev.garmincoach.core.sync.SyncTrigger
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.DisposableBean
import org.springframework.beans.factory.annotation.Qualifier
import org.springframework.boot.context.event.ApplicationReadyEvent
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.context.event.EventListener
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component
import java.time.Clock
import java.time.Duration
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

/** Result of asking for a sync run or round; the work itself happens asynchronously. */
sealed interface SyncRequestResult {
    data object Started : SyncRequestResult
    data object AlreadyRunning : SyncRequestResult
    data class Disabled(val reason: String) : SyncRequestResult
}

@Configuration(proxyBeanMethods = false)
class SyncExecutorConfiguration {
    /** The single thread every sync run executes on, so runs never happen on request or timer threads. */
    @Bean(destroyMethod = "")
    fun syncExecutor(): ExecutorService = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "garmincoach-sync").apply { isDaemon = false }
    }
}

/**
 * Starts sync runs on request, on a timer and at startup (ADR 0019 section 4, U6). Never throws for scheduled/startup
 * triggers.
 *
 * - "Sync now" ([requestRun]) runs the asking user only.
 * - A round (startup, daily, frequent; [requestRound]) is ONE task on the sync executor over the users that can be
 *   synced, one at a time, ordered by id, so the pacing and back-off of ADR 0001 cover all calls together. With auth
 *   off the owner is the only user (U1). A user whose key Garmin rejects is marked INVALID (by the data source) and the
 *   round goes on; RateLimited or an interrupt ends the round.
 * - Anything busy (a run, a round or a snapshot tick) makes a request AlreadyRunning and skips a tick, for everyone.
 *
 * Every run, snapshot and cleanup runs inside the [UserScope] of the user it is for: work on the sync executor never
 * inherits the scope of the request that asked for it.
 */
@Component
class SyncScheduler(
    private val syncService: SyncService,
    private val availability: SyncAvailabilityCheck,
    @param:Qualifier("syncExecutor") private val executor: ExecutorService,
    private val properties: SyncProperties,
    private val users: SyncUsers,
    private val auth: AuthProperties,
    /** ADR 0021 section 4: the coach hears that a run finished (DONE matching, adjust triggers). */
    private val coach: CoachTriggerHook = CoachTriggerHook.NONE,
    /** ADR 0022 F7.4: today's food target is stored after every completed run. */
    private val targets: TargetSnapshotHook = TargetSnapshotHook.NONE,
    /** ADR 0031 section 2: the push evaluation of that user at the end of every completed run (it opens its own scope). */
    private val notifications: NotificationHook = NotificationHook.NONE,
    /** ADR 0001 A2.5: only a STARTUP round asks it; a scheduled or manual run never does. */
    private val startupSkip: StartupSkipCheck = StartupSkipCheck.NEVER,
    /** ADR 0034 section 3.5: who gets the 15-minute energy pull (Energie on, current consent). Asked in the user's scope. */
    private val energyPull: EnergyPullGate,
    /** The local time of the energy-pull window; the sync zone is [SyncProperties.zone]. */
    private val clock: Clock = Clock.systemUTC(),
) : DisposableBean {

    /** The push hook this scheduler calls after a run: a context test proves it is the notification runner (ADR 0031 A3.8). */
    internal val notificationHook: NotificationHook get() = notifications

    /** How long [destroy] lets a running sync finish before interrupting it. */
    internal var shutdownGrace: Duration = Duration.ofSeconds(DEFAULT_SHUTDOWN_GRACE_SECONDS)

    /** True from submitting a run or round (or starting a snapshot tick) until it ended, so two quick requests cannot both report STARTED. */
    private val submitted = AtomicBoolean(false)

    /** Guards [submitted] + [tickRunning] + [deferredRound] so a cron round cannot slip between a tick's end and its check. */
    private val deferLock = Any()

    /** True while a snapshot tick (not a run or round) holds [submitted]. Guarded by [deferLock]. */
    private var tickRunning = false

    /** The scheduled round refused during a snapshot tick; submitted when the tick ends. */
    private val deferredRound = AtomicReference<ScheduledKind?>(null)

    /** Reason of the previous tick's skip (null = it was not skipped); a skip is logged at INFO only when this changes. */
    private val lastSnapshotSkip = AtomicReference<String?>(null)

    private fun skipSnapshot(reason: String) {
        if (lastSnapshotSkip.getAndSet(reason) != reason) log.info("Skipped progress snapshot: {}", reason)
        else log.debug("Skipped progress snapshot: {}", reason)
    }

    /** One run of [userId] only ("Sync now"). AlreadyRunning while anything else is busy, also another user's run. */
    fun requestRun(userId: UserId, trigger: SyncTrigger): SyncRequestResult {
        (availability.check(userId) as? SyncAvailability.Disabled)?.let { return SyncRequestResult.Disabled(it.reason) }
        return submit(trigger) { runFor(userId, trigger) }
    }

    /** A round over every user that can be synced now (U6). Disabled with a reason when none can. */
    fun requestRound(trigger: SyncTrigger): SyncRequestResult {
        val (ready, reason) = readyUsers()
        if (ready.isEmpty()) return SyncRequestResult.Disabled(reason)
        return submit(trigger) { runRound(trigger) }
    }

    private fun submit(trigger: SyncTrigger, work: () -> Unit): SyncRequestResult {
        if (syncService.isRunning || !submitted.compareAndSet(false, true)) return SyncRequestResult.AlreadyRunning
        try {
            executor.execute {
                try {
                    work()
                } catch (e: Exception) {
                    log.error("Sync ({}) failed unexpectedly", trigger, e)
                } finally {
                    submitted.set(false)
                }
            }
        } catch (e: RejectedExecutionException) {
            submitted.set(false)
            log.warn("Sync ({}) rejected: the application is shutting down", trigger)
            return SyncRequestResult.Disabled("Application is shutting down")
        }
        return SyncRequestResult.Started
    }

    /** On the sync executor: the users are read again here, and each one's availability just before its run. */
    private fun runRound(trigger: SyncTrigger) {
        for (userId in roundUsers()) {
            if (Thread.currentThread().isInterrupted) {
                log.info("Sync round ({}) interrupted before user {}", trigger, userId)
                return
            }
            if (availability.check(userId) is SyncAvailability.Disabled) {
                log.debug("Sync round ({}): user {} skipped, not available", trigger, userId)
                continue
            }
            if (trigger == SyncTrigger.STARTUP) {
                // ADR 0001 A2.5-A2.6: no run row, no state write, no hooks; one INFO line (the id and whole minutes, nothing else).
                val minutes = recentCompletedRunMinutes(userId)
                if (minutes != null) {
                    log.info("Startup sync of user {} skipped: last completed run {} min ago", userId, minutes)
                    continue
                }
            }
            val outcome = try {
                runFor(userId, trigger)
            } catch (e: Exception) {
                // One user's broken run (e.g. deleted between the check and the run row) must not stop the others.
                log.error("Sync run ({}) of user {} failed unexpectedly", trigger, userId, e)
                continue
            }
            when ((outcome as? SyncOutcome.Completed)?.abort) {
                SyncAbort.RATE_LIMITED -> {
                    log.warn("Sync round ({}) ended at user {}: Garmin is rate limiting", trigger, userId)
                    return
                }
                SyncAbort.INTERRUPTED -> {
                    log.info("Sync round ({}) interrupted at user {}", trigger, userId)
                    return
                }
                SyncAbort.UNAUTHORIZED -> log.info("Sync round ({}): Garmin rejected the key of user {}; the round goes on", trigger, userId)
                SyncAbort.STOPPED, null -> Unit
            }
        }
    }

    /** Minutes since [userId]'s last completed run when the startup round skips them; null = run. A failing read never blocks the run. */
    private fun recentCompletedRunMinutes(userId: UserId): Long? = try {
        UserScope.run(userId.value) { startupSkip.minutesSinceLastCompleted(userId) }
    } catch (e: Exception) {
        log.warn("Startup skip check of user {} failed ({}); the user is synced", userId, e.javaClass.simpleName)
        null
    }

    private fun runFor(userId: UserId, trigger: SyncTrigger): SyncOutcome =
        UserScope.run(userId.value) { syncService.run(userId, trigger) }.also {
            if (it is SyncOutcome.Completed) {
                coach.afterSync(userId)
                snapshotTarget(userId)
                evaluatePushes(userId)
            }
        }

    /** A failure here must never fail or abort the sync round. */
    private fun evaluatePushes(userId: UserId) {
        try {
            notifications.afterSync(userId)
        } catch (e: RuntimeException) {
            log.warn("Push evaluation of user {} failed: {}", userId.value, e.javaClass.simpleName)
        }
    }

    /** A failure here must never fail or abort the sync round. */
    private fun snapshotTarget(userId: UserId) {
        try {
            targets.afterSync(userId)
        } catch (e: RuntimeException) {
            log.warn("Storing today's food target of user {} failed: {}", userId.value, e.javaClass.simpleName)
        }
    }

    /** The candidates of a round, ordered by id: the enabled users, or only the owner with auth off (U1). */
    private fun roundUsers(): List<UserId> = if (auth.enabled) users.enabledUserIds() else listOfNotNull(users.ownerId())

    /** The round users that can be synced now, and otherwise why not (the one reason, when all share it). */
    private fun readyUsers(): Pair<List<UserId>, String> {
        val checked = roundUsers().map { it to availability.check(it) }
        val ready = checked.filter { it.second is SyncAvailability.Enabled }.map { it.first }
        val reasons = checked.mapNotNull { (it.second as? SyncAvailability.Disabled)?.reason }.distinct()
        return ready to (reasons.singleOrNull() ?: if (checked.isEmpty()) "There is no user to sync" else "No user can be synced")
    }

    @Scheduled(cron = "\${garmincoach.sync.daily-cron:0 30 7 * * *}", zone = "\${garmincoach.sync.zone:}")
    fun dailyRun() = requestScheduled(ScheduledKind.DAILY)

    @Scheduled(cron = "\${garmincoach.sync.frequent-cron:0 0 */2 * * *}", zone = "\${garmincoach.sync.zone:}")
    fun frequentRun() = requestScheduled(ScheduledKind.FREQUENT)

    /**
     * Catch-up check for the lightweight snapshot of today's running totals (ADR 0005), for every user that can be
     * synced, one after the other: a fixed delay, because Spring never re-runs a cron missed while the machine slept.
     * Runs on the scheduler thread: at most one request per user, and it never queues behind a full sync
     * (`snapshotToday` returns AlreadyRunning instead).
     */
    @Scheduled(
        fixedDelayString = "\${garmincoach.sync.snapshot-check-interval:5m}",
        initialDelayString = "\${garmincoach.sync.snapshot-check-interval:5m}",
    )
    fun snapshotRun() {
        val (ready, reason) = readyUsers()
        if (ready.isEmpty()) {
            skipSnapshot(reason)
            return
        }
        // Same flag as requestRun: a full run that is submitted but has not taken the sync lock yet must not lose
        // it to the snapshot (its 202 would otherwise end in a discarded AlreadyRunning).
        val tookTick = synchronized(deferLock) {
            submitted.compareAndSet(false, true).also { if (it) tickRunning = true }
        }
        if (!tookTick) {
            skipSnapshot("full sync pending")
            return
        }
        lastSnapshotSkip.set(null)
        try {
            for (userId in ready) {
                // ADR 0019 U18: a rate limit ends the tick for every later user, as it ends a round (U6).
                // ADR 0034 section 3.5: an Energie user inside the window gets the 15-minute pull instead of the hourly snapshot.
                val rateLimited = if (isEnergyPullUser(userId)) {
                    energyPullFor(userId)
                } else {
                    snapshotFor(userId).let { it is SnapshotOutcome.Failed && it.rateLimited }
                }
                if (rateLimited) {
                    log.warn("Snapshot tick ended after user {}: Garmin rate limit", userId)
                    break
                }
                // ADR 0001 A1.3: after this user's snapshot check, the activity poll (when due); a rate limit ends the tick as above.
                if (pollFor(userId)) {
                    log.warn("Snapshot tick ended after the activity poll of user {}: Garmin rate limit", userId)
                    break
                }
            }
        } finally {
            val deferred = synchronized(deferLock) {
                submitted.set(false)
                tickRunning = false
                deferredRound.getAndSet(null)
            }
            // A scheduled round that came in during the tick (ADR 0001 A1, N7 review): it runs now instead of being lost for hours.
            deferred?.let { report("${it.label} (deferred)", requestRound(SyncTrigger.SCHEDULED)) }
        }
    }

    /**
     * [userId]'s activity poll when it is due (ADR 0001 A1). After a poll that inserted an activity the coach hook and then the push
     * evaluation run, as after a completed run (A1.7), so T1 goes out in the same tick; a poll that only updated known rows runs
     * neither. True when Garmin rate-limited the poll. Never throws.
     */
    private fun pollFor(userId: UserId): Boolean {
        val outcome = try {
            UserScope.run(userId.value) { syncService.pollActivitiesIfDue(userId) }
        } catch (e: Exception) {
            log.warn("Activity poll of user {} failed unexpectedly ({})", userId, e.javaClass.simpleName)
            return false
        }
        val inserted = when (outcome) {
            is PollOutcome.Done -> outcome.inserted
            is PollOutcome.Failed -> outcome.inserted
            PollOutcome.Held, null -> emptyList()
        }
        if (inserted.isNotEmpty()) {
            log.info("Activity poll of user {}: {} new activities", userId, inserted.size)
            try {
                coach.afterSync(userId)
            } catch (e: RuntimeException) {
                log.warn("Coach hook of user {} after an activity poll failed: {}", userId.value, e.javaClass.simpleName)
            }
            evaluatePushes(userId)
        }
        return (outcome as? PollOutcome.Failed)?.rateLimited == true
    }

    /**
     * True when [userId] has Energie on with the current consent AND the local time (sync zone, by local time so DST holds) is inside
     * `[energy-pull.from, until)`. A failing read says no: the user keeps the hourly snapshot.
     */
    private fun isEnergyPullUser(userId: UserId): Boolean {
        if (!properties.energyPull.toSettings().inWindow(clock.instant(), properties.zone)) return false
        return try {
            UserScope.run(userId.value) { energyPull.isEnergyUser(userId) }
        } catch (e: Exception) {
            log.warn("Energy pull gate of user {} failed ({}); the hourly snapshot applies", userId, e.javaClass.simpleName)
            false
        }
    }

    /**
     * ADR 0034 section 3.5: [userId]'s energy pull (summary with the short max age, and today's Body Battery report when the latest value
     * changed), after which a stored new report point runs the push evaluation (as ADR 0001 A1.7 after a poll) so T6 goes out in the same
     * tick. The max age and the EB4 floor of the failure back-off are core's (`SyncSettings.energyPull`). True when Garmin
     * rate-limited one of the calls. Logs the user id and the outcome class only. Never throws.
     */
    private fun energyPullFor(userId: UserId): Boolean {
        val outcome = try {
            UserScope.run(userId.value) { syncService.energyPullIfDue(userId, properties.snapshotFailureBackoff) }
        } catch (e: Exception) {
            log.warn("Energy pull of user {} failed unexpectedly ({})", userId, e.javaClass.simpleName)
            return false
        }
        if (outcome == null) {
            log.debug("No energy pull due for user {}", userId)
            return false
        }
        log.info("Energy pull of user {}: {}", userId, outcome.describe())
        if (outcome.newPoint) evaluatePushes(userId)
        return outcome.rateLimited
    }

    /** The outcome of [userId]'s snapshot check; null when none was due or it failed unexpectedly (logged). */
    private fun snapshotFor(userId: UserId): SnapshotOutcome? {
        try {
            return UserScope.run(userId.value) {
                val outcome = syncService.snapshotIfDue(userId, properties.snapshotMaxAge, properties.snapshotFailureBackoff)
                when (outcome) {
                    null -> log.debug("No progress snapshot due for user {}", userId)
                    is SnapshotOutcome.Failed -> log.warn("Progress snapshot of user {} failed: {}", userId, outcome.reason)
                    else -> log.info("Progress snapshot of user {}: {}", userId, outcome)
                }
                outcome
            }
        } catch (e: Exception) {
            log.warn("Progress snapshot of user {} failed unexpectedly ({})", userId, e.javaClass.simpleName)
            return null
        }
    }

    @EventListener(ApplicationReadyEvent::class)
    fun onStartup() {
        failStaleRuns()
        if (!properties.runOnStartup) return
        report("startup", requestRound(SyncTrigger.STARTUP))
    }

    /** Runs left RUNNING by a previous process can never finish; mark them, for every user, before this process starts its own. */
    private fun failStaleRuns() {
        val all = try {
            users.allUserIds()
        } catch (e: Exception) {
            log.error("Could not clean up stale sync runs", e)
            return
        }
        for (userId in all) {
            try {
                UserScope.run(userId.value) { syncService.failStaleRuns(userId) }
            } catch (e: Exception) {
                log.error("Could not clean up stale sync runs of user {}", userId, e)
            }
        }
    }

    /**
     * A cron round. Refused because a snapshot tick (poll, enrichment, notifications) holds the flag, it is remembered and submitted
     * when the tick ends, the daily one over a frequent one. Refused because a real run is busy: logged only, as before.
     */
    private fun requestScheduled(kind: ScheduledKind) {
        val result = synchronized(deferLock) {
            requestRound(SyncTrigger.SCHEDULED).also {
                if (it == SyncRequestResult.AlreadyRunning && tickRunning) {
                    deferredRound.updateAndGet { current -> if (current == null || kind.ordinal < current.ordinal) kind else current }
                }
            }
        }
        report(kind.label, result)
    }

    /** Most important first: the daily round outranks the frequent one when both wait for the same tick. */
    private enum class ScheduledKind(val label: String) { DAILY("daily"), FREQUENT("frequent") }

    private fun report(name: String, result: SyncRequestResult) = when (result) {
        SyncRequestResult.Started -> log.info("Requested {} sync round", name)
        SyncRequestResult.AlreadyRunning -> log.info("Skipped {} sync round: another run is in progress", name)
        is SyncRequestResult.Disabled -> log.info("Skipped {} sync round: {}", name, result.reason)
    }

    /** Lets a running sync finish (it may be mid-chunk) before the datasource goes away. */
    override fun destroy() {
        executor.shutdown()
        if (!executor.awaitTermination(shutdownGrace.toMillis(), TimeUnit.MILLISECONDS)) {
            log.warn("Sync run did not finish within {} s, interrupting", shutdownGrace.toSeconds())
            executor.shutdownNow()
            // The interrupted run still has to write its FAILED row before the datasource goes away.
            if (!executor.awaitTermination(INTERRUPT_WAIT_SECONDS, TimeUnit.SECONDS)) {
                log.warn("Sync run still running {} s after interrupt; its final state may not be saved", INTERRUPT_WAIT_SECONDS)
            }
        }
    }

    private companion object {
        const val DEFAULT_SHUTDOWN_GRACE_SECONDS = 30L
        const val INTERRUPT_WAIT_SECONDS = 5L
        val log = LoggerFactory.getLogger(SyncScheduler::class.java)
    }
}
