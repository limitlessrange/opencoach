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
import java.util.concurrent.atomic.AtomicBoolean

/**
 * The Sunday draft (ADR 0021 section 3.4): Sunday 18:00 in `garmincoach.sync.zone`, for every user whose coach is
 * enabled. The tick only hands each user to the coach executor, which does the slow work inside that user's scope.
 * At startup a plan still GENERATING lost its work with the previous process: it becomes FAILED (R24.4).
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

    @Scheduled(cron = "\${garmincoach.coach.sunday-cron:0 0 18 * * SUN}", zone = "\${garmincoach.sync.zone:}")
    fun sundayDraft() = runSundayDraft()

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

    /** One user after the other on the coach executor; a tick that finds the previous one still running is skipped. */
    fun runSundayDraft() {
        if (!running.compareAndSet(false, true)) {
            log.info("Skipped the Sunday draft: the previous one is still running")
            return
        }
        val candidates: List<UserId> = try {
            if (auth.enabled) users.enabledUserIds() else listOfNotNull(users.ownerId())
        } catch (e: Exception) {
            running.set(false)
            log.warn("Sunday draft: could not read the users ({})", e.javaClass.simpleName)
            return
        }
        if (candidates.isEmpty()) {
            running.set(false)
            return
        }
        candidates.forEachIndexed { i, userId ->
            work.later(userId, "Sunday draft") {
                try {
                    val outcome: SundayOutcome = job.run(userId)
                    log.info("Sunday draft of user {}: {}", userId.value, outcome)
                } finally {
                    if (i == candidates.lastIndex) running.set(false)
                }
            }
        }
    }

    private companion object {
        val log = LoggerFactory.getLogger(CoachScheduler::class.java)
    }
}
