package dev.garmincoach.core.port

import dev.garmincoach.core.model.UserId
import dev.garmincoach.core.strength.AdviceDecision
import dev.garmincoach.core.strength.ExerciseSettingValues
import dev.garmincoach.core.strength.Pin
import dev.garmincoach.core.strength.StrengthActivity
import dev.garmincoach.core.strength.StrengthSession
import dev.garmincoach.core.strength.StrengthStatus
import java.time.Instant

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

/** Reads for the strength coach. */
interface StrengthQueries {
    /** Every activity with `strength_status = 'DONE'` (it has sets or steps), with its decoded session. */
    fun activities(userId: UserId): List<StrengthActivity>
}

/** The user's saved rep range / sets / step per exercise key. */
interface StrengthSettingsRepository {
    fun all(userId: UserId): Map<String, ExerciseSettingValues>
    fun save(userId: UserId, exerciseKey: String, values: ExerciseSettingValues, at: Instant)
    fun delete(userId: UserId, exerciseKey: String)
}

/** ADR 0015 K15: the exercises the person pinned on Kracht. Every call names the user (ADR 0019). */
interface StrengthPinRepository {
    /** The user's pins in `pinned_at` order (oldest first). */
    fun pins(userId: UserId): List<Pin>

    /** Idempotent: a key that is pinned already keeps its original `pinned_at`. */
    fun pin(userId: UserId, exerciseKey: String, at: Instant)

    /** Idempotent: an unpinned key is fine. */
    fun unpin(userId: UserId, exerciseKey: String)

    fun count(userId: UserId): Int
}

/** DONE / DISMISSED per advice id. The latest call wins. */
interface StrengthAdviceStateRepository {
    fun all(userId: UserId): Map<String, AdviceDecision>
    fun save(userId: UserId, adviceId: String, decision: AdviceDecision, at: Instant)
    fun delete(userId: UserId, adviceId: String)
}
