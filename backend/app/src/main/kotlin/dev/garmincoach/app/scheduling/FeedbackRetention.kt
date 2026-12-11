package dev.garmincoach.app.scheduling

import dev.garmincoach.app.persistence.UserScope
import dev.garmincoach.core.feedback.FeedbackService
import org.slf4j.LoggerFactory
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component

/**
 * ADR 0032 section 7: a daily job deletes the feedback rows (and their screenshots) older than 30 days for EVERY user, disabled ones too,
 * each under its own [UserScope]. A failing user never stops the others. Logs ids and counts only, never a row's content.
 */
@Component
class FeedbackRetention(private val service: FeedbackService, private val users: SyncUsers) {

    @Scheduled(cron = "\${garmincoach.feedback.retention-cron:0 40 3 * * *}", zone = "\${garmincoach.sync.zone:}")
    fun purge(): Int {
        var deleted = 0
        for (userId in users.allUserIds()) {
            if (Thread.currentThread().isInterrupted) break
            try {
                val count = UserScope.run(userId.value) { service.purge(userId) }
                if (count > 0) log.info("Feedback retention: deleted {} rows of user {}", count, userId.value)
                deleted += count
            } catch (e: RuntimeException) {
                log.warn("Feedback retention of user {} failed ({})", userId.value, e.javaClass.simpleName)
            }
        }
        return deleted
    }

    private companion object {
        val log = LoggerFactory.getLogger(FeedbackRetention::class.java)
    }
}
