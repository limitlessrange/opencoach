package dev.opencoach.core.sync.port

import dev.opencoach.core.model.UserId

/**
 * ADR 0033 section 4, ruling E18: whether the person's first sync is running (`backfill.active` of the sync status, the wait of the daily
 * note, ADR 0027 N5). The decision is [dev.opencoach.core.sync.FirstSyncRule]; the adapter only gathers its facts. Read per request.
 */
fun interface FirstSyncQueries {
    fun running(userId: UserId): Boolean
}
