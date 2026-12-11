package dev.garmincoach.core.sync

import dev.garmincoach.core.model.UserId
import dev.garmincoach.core.port.StrengthBackfillRepository
import dev.garmincoach.core.port.StrengthDecoder
import dev.garmincoach.core.strength.StrengthStatus
import org.slf4j.LoggerFactory

/**
 * Decodes the sets and the Garmin workout of stored FIT files whose strength status is still PENDING (ADR 0015 section
 * 3), at most `maxStrengthDecodesPerRun` per run. No sets and no steps is NONE; a decode error is FAILED and never
 * retried (the bytes will not change). No Garmin call. Only the activity id is logged.
 */
internal class StrengthBackfill(
    private val repository: StrengthBackfillRepository,
    private val decoder: StrengthDecoder,
    private val settings: SyncSettings,
) {
    /** Backfills [userId]'s activities; returns the number of activities stored (DONE). */
    fun run(userId: UserId): Int {
        var stored = 0
        for (id in repository.pendingStrengthIds(userId, settings.maxStrengthDecodesPerRun)) {
            // Up to maxStrengthDecodesPerRun CPU-bound decodes: do not delay a shutdown.
            if (Thread.currentThread().isInterrupted) break
            val fit = repository.fitBytes(userId, id)
            if (fit == null) {
                repository.markStrength(userId, id, StrengthStatus.FAILED)
                continue
            }
            val session = try {
                decoder.decode(fit)
            } catch (e: Exception) {
                if (e.isInterruption()) throw e
                log.warn("Strength data of activity {} cannot be decoded ({})", id, e::class.simpleName)
                repository.markStrength(userId, id, StrengthStatus.FAILED)
                continue
            }
            try {
                if (session.sets.isEmpty() && session.steps.isEmpty()) {
                    repository.markStrength(userId, id, StrengthStatus.NONE)
                } else {
                    repository.saveStrength(userId, id, session)
                    stored++
                }
            } catch (e: Exception) {
                if (e.isInterruption()) throw e
                // One bad item must never block the older PENDING ones: FAILED (best effort) and go on.
                log.warn("Strength data of activity {} cannot be stored ({})", id, e::class.simpleName)
                markFailedQuietly(userId, id)
            }
        }
        return stored
    }

    private fun markFailedQuietly(userId: UserId, id: Long) {
        try {
            repository.markStrength(userId, id, StrengthStatus.FAILED)
        } catch (e: Exception) {
            if (e.isInterruption()) throw e
            log.warn("Strength status of activity {} cannot be set to FAILED ({})", id, e::class.simpleName)
        }
    }

    private companion object {
        val log = LoggerFactory.getLogger(StrengthBackfill::class.java)
    }
}
