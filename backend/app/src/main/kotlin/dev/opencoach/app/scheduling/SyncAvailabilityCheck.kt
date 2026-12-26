package dev.opencoach.app.scheduling

import dev.opencoach.core.model.UserId
import dev.opencoach.core.sync.SyncAvailability

/** Whether one user's sync can run; re-evaluated on every call (a key file that appears later enables sync without a restart). */
fun interface SyncAvailabilityCheck {
    fun check(userId: UserId): SyncAvailability
}
