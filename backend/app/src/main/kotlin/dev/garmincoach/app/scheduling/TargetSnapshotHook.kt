package dev.garmincoach.app.scheduling

import dev.garmincoach.core.model.UserId

/**
 * ADR 0022 ruling F7.4: after a completed sync run today's food target of that user is stored (idempotent), so the history
 * does not depend on the user opening the app. Runs on the sync thread; an implementation opens its own user scope.
 */
fun interface TargetSnapshotHook {
    fun afterSync(userId: UserId)

    companion object {
        val NONE = TargetSnapshotHook { }
    }
}
