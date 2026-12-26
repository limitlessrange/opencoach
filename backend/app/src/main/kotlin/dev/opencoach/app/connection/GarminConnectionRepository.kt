package dev.opencoach.app.connection

import dev.opencoach.core.model.UserId
import java.time.Instant
import java.time.LocalDate

/** Non-secret metadata about the Garmin key (table `garmin_connection`). Never holds any part of the key. */
data class ConnectionMetadata(
    val keySetAt: Instant? = null,
    val expiresOn: LocalDate? = null,
    val rejectedAt: Instant? = null,
    val rejectedReason: String? = null,
)

/** One row per user: the metadata of THAT user's key (ADR 0019 section 3). */
interface GarminConnectionRepository {
    fun find(userId: UserId): ConnectionMetadata

    /** A new key was saved: records when and the optional expiry, and clears any rejection. */
    fun markKeySet(userId: UserId, at: Instant, expiresOn: LocalDate?)

    /**
     * Garmin refused the key that a call used. [callStartedAt] is when that call began: when a newer key was saved
     * after that moment (`key_set_at > callStartedAt`) the rejection is about the old key and is dropped.
     */
    fun markRejected(userId: UserId, at: Instant, reason: String, callStartedAt: Instant)

    /** A call that began at [callStartedAt] succeeded: clears a rejection recorded at or before that moment. */
    fun markAccepted(userId: UserId, callStartedAt: Instant)

    /** The key was deleted: forgets everything. */
    fun clear(userId: UserId)
}
