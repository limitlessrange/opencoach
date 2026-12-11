package dev.garmincoach.core.sync

import dev.garmincoach.core.model.UserId
import dev.garmincoach.core.port.ActivityRepository
import dev.garmincoach.core.port.GarminDataSource
import dev.garmincoach.core.port.GarminSourceException
import dev.garmincoach.core.port.PendingActivity
import org.slf4j.LoggerFactory

/**
 * Fetches detail JSON and the FIT file of [userId]'s activities that still need them, from that user's [source].
 *
 * Detail and file are independent, each with its own status on the activity, and neither a failure of one nor of
 * an activity blocks the next one:
 * - NotFound or Forbidden: the item is UNAVAILABLE, final (`markDetailUnavailable` / `markFileUnavailable`).
 * - [GarminSourceException.Unavailable] and any other non-abort exception (e.g. a corrupt ZIP or FIT file):
 *   one failed attempt (`record*Failure`); FAILED after `maxActivityEnrichmentAttempts`, so a poisoned activity
 *   cannot occupy the per-run limit forever.
 * - Unauthorized, RateLimited and interruption propagate: they abort the run.
 */
internal class ActivityEnricher(
    private val userId: UserId,
    private val source: GarminDataSource,
    private val repository: ActivityRepository,
    private val settings: SyncSettings,
) {
    /**
     * Returns the number of details and files stored. With [only] (the activity poll, ADR 0001 A1) just those ids are enriched, never an
     * older pending row: retries of those stay with the full run, so the poll does not use up their attempts.
     */
    fun enrichPending(limit: Int = settings.maxActivityEnrichmentsPerRun, only: Set<Long>? = null): Int {
        if (only == null) return repository.findPending(userId, limit).sumOf(::enrich)
        if (only.isEmpty()) return 0
        return repository.findPending(userId, POLL_SCAN_LIMIT).filter { it.activityId in only }.take(limit).sumOf(::enrich)
    }

    private fun enrich(pending: PendingActivity): Int {
        val id = pending.activityId
        var stored = 0
        if (pending.needsDetail) {
            fetch(id, "detail", { source.activityDetail(id) }, { repository.markDetailUnavailable(userId, id, it) }) {
                repository.recordDetailFailure(userId, id, it, settings.maxActivityEnrichmentAttempts)
            }?.let {
                repository.saveDetail(userId, it)
                stored++
            }
        }
        if (pending.needsFile) {
            fetch(id, "file", { source.activityFile(id) }, { repository.markFileUnavailable(userId, id, it) }) {
                repository.recordFileFailure(userId, id, it, settings.maxActivityEnrichmentAttempts)
            }?.let {
                repository.saveFile(userId, it)
                stored++
            }
        }
        return stored
    }

    /** Runs [call]; returns its result, or null after recording the outcome through [unavailable] / [failed]. */
    private fun <T : Any> fetch(
        id: Long,
        what: String,
        call: () -> T,
        unavailable: (String) -> Unit,
        failed: (String) -> Unit,
    ): T? = try {
        call()
    } catch (e: Exception) {
        when {
            e.abortsRun() -> throw e
            e is GarminSourceException.NotFound || e is GarminSourceException.Forbidden -> {
                log.warn("Activity {} has no accessible {}: {}", id, what, e.message)
                unavailable(describe(e))
            }
            else -> {
                log.warn("Fetching {} of activity {} failed", what, id, e)
                failed(describe(e))
            }
        }
        null
    }

    private fun describe(e: Exception): String =
        (if (e is GarminSourceException) e.message.orEmpty() else e::class.simpleName.orEmpty()).take(MAX_REASON_LENGTH)

    private companion object {
        const val MAX_REASON_LENGTH = 500

        /** How many pending rows (newest first) the poll looks through for its own inserts. */
        const val POLL_SCAN_LIMIT = 200
        val log = LoggerFactory.getLogger(ActivityEnricher::class.java)
    }
}
