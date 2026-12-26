package dev.opencoach.app.scheduling

import dev.opencoach.app.account.OwnRetention
import dev.opencoach.app.account.RetentionIncomplete
import dev.opencoach.app.scope.UserScope
import org.slf4j.LoggerFactory
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component

/**
 * ADR 0049 section 2.4: the nightly job that removes what a person chose not to keep, for EVERY user, disabled ones too, each under its own [UserScope].
 * One person's failure never stops the next. The rules (no row or null deletes nothing, the one-hour rule, which tables) are [OwnRetention]'s. Logs ids
 * and counts only, never a row's content.
 */
@Component
class OwnRetentionJob(private val retention: OwnRetention, private val users: SyncUsers) {

    @Scheduled(cron = "\${garmincoach.retention.own-cron:0 50 3 * * *}", zone = "\${garmincoach.sync.zone:}")
    fun purge(): Int {
        var removed = 0
        for (userId in users.allUserIds()) {
            if (Thread.currentThread().isInterrupted) break
            try {
                val count = UserScope.run(userId.value) { retention.purge(userId.value) }
                if (count > 0) log.info("Own retention: removed {} rows of user {}", count, userId.value)
                removed += count
            } catch (e: RetentionIncomplete) {
                removed += e.removed
                log.warn("Own retention of user {} stopped: {} rows removed, {} tables failed", userId.value, e.removed, e.failed)
            } catch (e: RuntimeException) {
                log.warn("Own retention of user {} failed ({})", userId.value, e.javaClass.simpleName)
            }
        }
        return removed
    }

    private companion object {
        val log = LoggerFactory.getLogger(OwnRetentionJob::class.java)
    }
}
