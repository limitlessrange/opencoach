package dev.opencoach.core.sync.port

import dev.opencoach.core.model.UserId
import java.time.LocalDate

/**
 * The first day the person lets their history stay (ADR 0049 section 2.4), or null for "everything" (no choice made). The sync reads it so that it does not
 * fetch back what the nightly job removes. Going back to a longer period fetches nothing again.
 */
fun interface HistoryKeepFrom {
    fun keepFrom(userId: UserId, today: LocalDate): LocalDate?

    companion object {
        val EVERYTHING = HistoryKeepFrom { _, _ -> null }
    }
}
