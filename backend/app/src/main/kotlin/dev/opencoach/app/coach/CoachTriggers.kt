package dev.opencoach.app.coach

import dev.opencoach.app.persistence.UserScope
import dev.opencoach.app.scheduling.CoachTriggerHook
import dev.opencoach.core.model.UserId
import dev.opencoach.core.planner.AdjustService
import dev.opencoach.core.port.BackgroundWork
import dev.opencoach.core.planner.PlanTracker
import org.slf4j.LoggerFactory
import java.util.concurrent.ExecutorService
import java.util.concurrent.RejectedExecutionException

/**
 * Runs the coach's slow work on the single-thread `coachExecutor`, never in a request or timer thread (ADR 0021 R21),
 * inside the [UserScope] of the user it is for. Nothing here can throw into the caller.
 */
class CoachWork(private val executor: ExecutorService) : BackgroundWork {
    override fun later(userId: UserId, what: String, work: () -> Unit): Boolean {
        try {
            executor.execute {
                try {
                    UserScope.run(userId.value, work)
                } catch (e: Exception) {
                    log.warn("Coach work '{}' of user {} failed unexpectedly ({})", what, userId.value, e.javaClass.simpleName)
                }
            }
            return true
        } catch (_: RejectedExecutionException) {
            log.warn("Coach work '{}' of user {} rejected: the application is shutting down", what, userId.value)
            return false
        }
    }

    private companion object {
        val log = LoggerFactory.getLogger(CoachWork::class.java)
    }
}

/**
 * ADR 0021 section 4.1 and 4.3: DONE matching after a sync, the adjust triggers after check-in, sync and calendar refresh. [work] waits
 * for a running transaction ([AfterCommitWork]): a check-in saved by a tap on a coach card is not readable for the coach's thread before.
 */
class CoachTriggers(private val work: BackgroundWork, private val tracker: PlanTracker, private val adjust: AdjustService) : CoachTriggerHook {
    override fun afterCheckin(userId: UserId) {
        work.later(userId, "adjust after check-in") { adjust.evaluate(userId) }
    }

    override fun afterSync(userId: UserId) {
        work.later(userId, "done matching and adjust after sync") {
            tracker.syncDone(userId)
            adjust.evaluate(userId)
        }
    }

    override fun afterCalendarRefresh(userId: UserId) {
        work.later(userId, "adjust after calendar refresh") { adjust.evaluate(userId) }
    }
}
