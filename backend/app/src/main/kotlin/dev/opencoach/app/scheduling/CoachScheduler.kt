package dev.opencoach.app.scheduling

import dev.opencoach.app.auth.AuthProperties
import dev.opencoach.core.model.UserId
import dev.opencoach.core.planner.SundayDraftJob
import dev.opencoach.core.planner.SundayOutcome
import dev.opencoach.core.planner.port.WeekPlanRepository
import dev.opencoach.core.shared.BackgroundWork
import org.slf4j.LoggerFactory
import org.springframework.boot.context.event.ApplicationReadyEvent
import org.springframework.context.event.EventListener
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component
import java.time.Clock
import java.time.Instant
import java.util.concurrent.atomic.AtomicBoolean

/**
 * The Sunday proposal (ADR 0021 section 3.4, ADR 0051 H13, H17, H18): Sunday 18:00 in `garmincoach.sync.zone`, and once more on Monday 07:00 for whom that
 * left nothing, for every user for whom help with planning is on (the job decides). The tick only hands each user to the coach executor, which does the slow
 * work inside that user's scope. At startup a plan still GENERATING lost its work with the previous process: it becomes FAILED (R24.4).
 */
@Component
class CoachScheduler(
    private val job: SundayDraftJob,
    private val work: BackgroundWork,
    private val users: SyncUsers,
    private val auth: AuthProperties,
    private val plans: WeekPlanRepository,
    private val clock: Clock,
) {
    private val running = AtomicBoolean(false)
    private val mondayRunning = AtomicBoolean(false)

    @Scheduled(cron = "\${garmincoach.coach.sunday-cron:0 0 18 * * SUN}", zone = "\${garmincoach.sync.zone:}")
    fun sundayDraft() = runSundayDraft()

    @Scheduled(cron = "\${garmincoach.coach.monday-cron:0 0 7 * * MON}", zone = "\${garmincoach.sync.zone:}")
    fun mondayDraft() = runMondayDraft()

    @EventListener(ApplicationReadyEvent::class)
    fun onStartup() = failStaleAtStartup()

    /** Every GENERATING plan of every user is from a process that no longer exists. */
    fun failStaleAtStartup() {
        val all = try {
            users.allUserIds()
        } catch (e: Exception) {
            log.warn("Could not clean up stale week plans ({})", e.javaClass.simpleName)
            return
        }
        val bootedAt = clock.instant() // a draft created after this instant is a new one, whatever the queue looks like
        for (userId in all) {
            work.later(userId, "stale week plans") {
                val failed = plans.failUnfinished(userId, bootedAt, clock.instant())
                if (failed > 0) log.info("Marked {} stale week plan(s) of user {} FAILED", failed, userId.value)
            }
        }
    }

    fun runSundayDraft() = forEveryone("Sunday draft", running, job::run)

    /** ADR 0051 H18: its own flag, so a Sunday queue that is still busy does not cost the others their second try. */
    fun runMondayDraft() = forEveryone("Monday draft", mondayRunning, job::runMonday)

    /** One user after the other on the coach executor; a tick that finds the previous one of its kind still running is skipped. */
    private fun forEveryone(what: String, running: AtomicBoolean, draft: (UserId, Instant) -> SundayOutcome) {
        val tick = clock.instant() // ADR 0051 H13: the moment of the tick, the same for every user however long the queue is
        if (!running.compareAndSet(false, true)) {
            log.info("Skipped the {}: the previous one is still running", what)
            return
        }
        val candidates: List<UserId> = try {
            if (auth.enabled) users.enabledUserIds() else listOfNotNull(users.ownerId())
        } catch (e: Exception) {
            running.set(false)
            log.warn("{}: could not read the users ({})", what, e.javaClass.simpleName)
            return
        }
        if (candidates.isEmpty()) {
            running.set(false)
            return
        }
        candidates.forEachIndexed { i, userId ->
            val queued = work.later(userId, what) {
                try {
                    log.info("{} of user {}: {}", what, userId.value, draft(userId, tick))
                } finally {
                    if (i == candidates.lastIndex) running.set(false)
                }
            }
            if (!queued && i == candidates.lastIndex) running.set(false)
        }
    }

    private companion object {
        val log = LoggerFactory.getLogger(CoachScheduler::class.java)
    }
}
