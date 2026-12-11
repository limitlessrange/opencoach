package dev.garmincoach.app.scheduling

import dev.garmincoach.app.auth.AuthProperties
import dev.garmincoach.app.persistence.UserScope
import dev.garmincoach.core.model.UserId
import dev.garmincoach.core.notify.NotificationService
import dev.garmincoach.core.notify.PlannedPush
import org.slf4j.LoggerFactory
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.transaction.support.TransactionTemplate

/** ADR 0031 section 2: the push evaluation at the end of a completed sync run of a user. Never throws. */
fun interface NotificationHook {
    fun afterSync(userId: UserId)

    companion object {
        val NONE = NotificationHook { }
    }
}

/**
 * One push evaluation of one user (ADR 0031 section 2, rulings L1): in that user's [UserScope] and ONE transaction, which
 * the service starts by taking the user's advisory lock (namespace 29e9, `JdbcNotificationLedger`), so the end of a sync run
 * and the 5-minute tick never send twice. The lock is held while the push services answer (at most the send timeout per
 * device); a second evaluation of the same user waits and then finds the ledger row. A failure is logged and swallowed.
 */
class NotificationRunner(private val service: NotificationService, private val transactions: TransactionTemplate) : NotificationHook {

    override fun afterSync(userId: UserId) {
        evaluate(userId)
    }

    fun evaluate(userId: UserId): PlannedPush? = try {
        UserScope.run(userId.value) { transactions.execute { service.evaluate(userId) } }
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
