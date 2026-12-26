package dev.opencoach.core.sync.port

import dev.opencoach.core.model.UserId
import dev.opencoach.core.strength.StrengthSession
import dev.opencoach.core.strength.StrengthStatus

/** Strength backfill over stored FIT files (ADR 0015 section 3). Reads and writes the local DB only. */
interface StrengthBackfillRepository {
    /** Ids with `strength_status = 'PENDING' AND file_status = 'DONE'`, newest first, at most [limit]. */
    fun pendingStrengthIds(userId: UserId, limit: Int): List<Long>

    /** The stored FIT bytes; null when none are stored. */
    fun fitBytes(userId: UserId, activityId: Long): ByteArray?

    /** REPLACES the steps and sets of the activity and sets strength_status DONE, in one transaction. */
    fun saveStrength(userId: UserId, activityId: Long, session: StrengthSession)

    /** Sets strength_status to NONE or FAILED and removes any steps and sets. */
    fun markStrength(userId: UserId, activityId: Long, status: StrengthStatus)
}

/** Decodes the sets and the Garmin workout of a FIT file; implemented in app/garmin. Throws on a corrupt file. */
fun interface StrengthDecoder {
    fun decode(fit: ByteArray): StrengthSession
}
