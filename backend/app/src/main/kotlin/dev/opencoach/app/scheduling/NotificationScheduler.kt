package dev.opencoach.app.scheduling

import dev.opencoach.app.auth.AuthProperties
import dev.opencoach.app.persistence.UserScope
import dev.opencoach.core.model.UserId
import dev.opencoach.core.notify.NotificationService
import dev.opencoach.core.notify.PlannedPush
import org.slf4j.LoggerFactory
import org.springframework.scheduling.annotation.Scheduled

/** ADR 0031 section 2: the push evaluation at the end of a completed sync run of a user. Never throws. */
fun interface NotificationHook {
    fun afterSync(userId: UserId)

    companion object {
        val NONE = NotificationHook { }
    }
}

/**
 * One push evaluation of one user (ADR 0031 section 2, A13) in that user's [UserScope]. The service opens its own short
 * transaction to claim the push (under the user's advisory lock, namespace 29e9, `JdbcNotificationLedger`), so the end of a
 * sync run and the 5-minute tick never send twice, and sends after the commit. A failure is logged and swallowed.
 */
class NotificationRunner(private val service: NotificationService) : NotificationHook {

    override fun afterSync(userId: UserId) {
        evaluate(userId)
    }

    fun evaluate(userId: UserId): PlannedPush? = try {
        UserScope.run(userId.value) { service.evaluate(userId) }
    } catch (e: RuntimeException) {
        log.warn("Push evaluation of user {} failed: {}", userId, e.javaClass.simpleName)
        null
    }

    private companion object {
        val log = LoggerFactory.getLogger(NotificationRunner::class.java)
    }
}

/**
 * The 5-minute tick of ADR 0031 section 2: held pushes go out shortly after quiet hours end, T2/T3/T5 fire on time. Same
 * interval and scheduler as the progress snapshot tick (rulings L1: no new thread pool); every user that sync would run
 * (the enabled users, or the owner with auth off), one after the other.
 */
class NotificationTick(private val runner: NotificationRunner, private val users: SyncUsers, private val auth: AuthProperties) {

    @Scheduled(
        fixedDelayString = "\${garmincoach.sync.snapshot-check-interval:5m}",
        initialDelayString = "\${garmincoach.sync.snapshot-check-interval:5m}",
    )
    fun tick() {
        val ids = try {
            if (auth.enabled) users.enabledUserIds() else listOfNotNull(users.ownerId())
        } catch (e: RuntimeException) {
            log.warn("Push tick skipped: the users could not be read ({})", e.javaClass.simpleName)
            return
        }
        for (userId in ids) {
            if (Thread.currentThread().isInterrupted) return
            runner.evaluate(userId)
        }
    }

    private companion object {
        val log = LoggerFactory.getLogger(NotificationTick::class.java)
    }
}
