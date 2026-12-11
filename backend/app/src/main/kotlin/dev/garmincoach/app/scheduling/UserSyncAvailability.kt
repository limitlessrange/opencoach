package dev.garmincoach.app.scheduling

import dev.garmincoach.app.config.SyncAvailabilityCheck
import dev.garmincoach.app.config.SyncProperties
import dev.garmincoach.app.connection.UserKeyStore
import dev.garmincoach.core.model.UserId
import dev.garmincoach.core.sync.SyncAvailability
import dev.garmincoach.garmin.EnvironmentOrFileApiKeySupplier

/**
 * Whether [UserId]'s sync can run now (ADR 0019 U5, U6). Re-evaluated on every call: a key saved later enables sync
 * without a restart, and a user disabled or deleted mid-run stops at the next stream.
 */
class UserSyncAvailability(
    private val properties: SyncProperties,
    private val users: SyncUsers,
    private val keys: UserKeyStore,
) : SyncAvailabilityCheck {

    override fun check(userId: UserId): SyncAvailability = when {
        !properties.enabled -> SyncAvailability.Disabled("Sync is disabled by configuration (garmincoach.sync.enabled=false)")
        !users.isEnabled(userId) -> SyncAvailability.Disabled(USER_UNAVAILABLE)
        keys.supplier(userId).apiKey() != null -> SyncAvailability.Enabled
        // Only the owner may read where the server looks for a key (U5): it is their server.
        keys.isOwner(userId) -> SyncAvailability.Disabled(
            "No Garmin Personal API key found. Set ${EnvironmentOrFileApiKeySupplier.KEY_VARIABLE} " +
                "or create ${keys.supplier(userId).describeSource()}",
        )
        else -> SyncAvailability.Disabled(NO_KEY_NON_OWNER)
    }

    companion object {
        /**
         * ADR 0019 Words `sync.noKeyNonOwner` (EN; backend reasons are English, like the owner's). Never names an
         * environment variable or a server path.
         */
        const val NO_KEY_NON_OWNER = "No Garmin key yet: enter yours in Settings."

        /** The user was disabled or deleted. */
        const val USER_UNAVAILABLE = "This user is disabled or no longer exists"
    }
}
