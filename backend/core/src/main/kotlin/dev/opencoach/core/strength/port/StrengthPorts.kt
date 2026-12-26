package dev.opencoach.core.strength.port

import dev.opencoach.core.model.UserId
import dev.opencoach.core.strength.AdviceDecision
import dev.opencoach.core.strength.ExerciseSettingValues
import dev.opencoach.core.strength.Pin
import dev.opencoach.core.strength.StrengthActivity
import java.time.Instant

/** Reads for the strength coach. */
interface StrengthQueries {
    /** Every activity with `strength_status = 'DONE'` (a set or a step with an exercise category, `StrengthSession.isStrength`, ADR 0048 R9), with its decoded session. */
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
