package dev.opencoach.core.notify.port

import dev.opencoach.core.model.UserId
import dev.opencoach.core.sync.WeighInRefresh

/**
 * ADR 0031 A6: right before a planned T2 goes out, one user's Garmin weigh-ins of today are fetched again (one weight call,
 * under the sync's process-wide Garmin lock, so within the rate budget) and stored, so a weigh-in of this morning that the last
 * sync did not see yet suppresses the push. In the app: the sync service with that user's own key. Never throws.
 */
fun interface WeighInRefresher {
    fun refreshToday(userId: UserId): WeighInRefresh
}
