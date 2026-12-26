package dev.opencoach.core.sync

import dev.opencoach.core.model.UserId
import dev.opencoach.core.sync.port.ActivityRepository
import dev.opencoach.core.sync.port.GarminDataSource
import dev.opencoach.core.sync.port.GarminSourceException
import dev.opencoach.core.sync.port.PendingActivity
import org.slf4j.LoggerFactory

/**
 * Fetches detail JSON and the FIT file of [userId]'s activities that still need them, from that user's [source].
 *
 * Detail and file are independent, each with its own status on the activity, and neither a failure of one nor of
 * an activity blocks the next one:
 * - NotFound or Forbidden: the item is UNAVAILABLE, final (`markDetailUnavailable` / `markFileUnavailable`).
 * - [GarminSourceException.Unavailable] and any other non-abort exception (e.g. a corrupt ZIP or FIT file):
 *   one failed attempt (`record*Failure`); FAILED after `maxActivityEnrichmentAttempts`, so a poisoned activity
 *   cannot occupy the per-run limit forever. A full run tries a few FAILED ones again, a day and later a week apart
 *   (ADR 0048 R38).
 * - A fetched detail or file that cannot be stored counts the same way (ADR 0048 R13).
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
        if (only != null && only.isEmpty()) return 0
        val batch = if (only == null) {
            repository.findPending(userId, limit)
        } else {
            repository.findPending(userId, POLL_SCAN_LIMIT).filter { it.activityId in only }.take(limit)
        }
        val room = if (only == null) minOf(settings.failedRetry.maxPerRun, limit - batch.size) else 0
        // Read before the batch runs: what fails in this run is not tried twice in it. An activity in both lists has its FAILED part here.
        val retries = if (room > 0) repository.findFailedDue(userId, settings.failedRetry, room) else emptyList()
        val tally = StoreTally()
        val stored = batch.sumOf { enrich(it, tally) }
        // Counted before the retries: a 429 or 401 in one of them aborts the run, and must not take the batch's failed attempts with it.
        tally.count()
        val again = retries.sumOf { enrich(it, tally, retry = true) }
        tally.settle()
        return stored + again
    }

    /**
     * What went wrong while storing in one run (ADR 0048 R13). The attempts are counted only when the batch is done, judged per kind (details
     * and files apart): when no save of that kind succeeded and two or more activities failed it, the fault is the storage's, not
     * an activity's, so no attempt is counted for that kind and all of them come back once it is repaired. A failed save is never
     * silent: [settle] ends the stream. A FAILED activity tried again (R38) says nothing about the storage, and its attempt is always
     * counted: it has none left to lose, and uncounted it would be due again in every run.
     */
    private class StoreTally {
        private val saved = mutableMapOf<String, Int>()
        private val failures = linkedMapOf<String, LinkedHashMap<Long, () -> Unit>>()
        private val retriesFailed = linkedSetOf<Long>()
        private val causes = linkedSetOf<String>()

        fun saved(kind: String) {
            saved[kind] = (saved[kind] ?: 0) + 1
        }

        fun failed(kind: String, id: Long, causeChain: String, record: () -> Unit) {
            failures.getOrPut(kind) { linkedMapOf() }[id] = record
            causes += causeChain
        }

        fun retryFailed(id: Long, causeChain: String, record: () -> Unit) {
            record()
            retriesFailed += id
            causes += causeChain
        }

        private var storageFault = emptySet<String>()

        /** Judges the batch and counts its failed attempts, once, when the batch is done. */
        fun count() {
            storageFault = failures.filter { (kind, ids) -> (saved[kind] ?: 0) == 0 && ids.size >= 2 }.keys
            failures.filterKeys { it !in storageFault }.values.forEach { records -> records.values.forEach { it() } }
        }

        fun settle() {
            if (failures.isEmpty() && retriesFailed.isEmpty()) return
            val activities = (failures.values.flatMap { it.keys } + retriesFailed).toSet().size
            throw ActivitiesNotStored(
                "Could not save fetched data of " + (if (activities == 1) "1 activity" else "$activities activities") +
                    (if (storageFault.isEmpty()) "" else " (storage fault in ${storageFault.joinToString()}, no attempt counted for it)") +
                    ": " + causes.joinToString("; "),
            )
        }
    }

    private fun enrich(pending: PendingActivity, tally: StoreTally, retry: Boolean = false): Int {
        val id = pending.activityId
        var stored = 0
        if (pending.needsDetail) {
            fetch(id, "detail", { source.activityDetail(id) }, { repository.markDetailUnavailable(userId, id, it) }) {
                repository.recordDetailFailure(userId, id, it, settings.maxActivityEnrichmentAttempts)
            }?.let {
                if (store(id, "detail", { repository.saveDetail(userId, it) }, tally, retry) {
                        repository.recordDetailFailure(userId, id, it, settings.maxActivityEnrichmentAttempts)
                    }
                ) {
                    stored++
                }
            }
        }
        if (pending.needsFile) {
            fetch(id, "file", { source.activityFile(id) }, { repository.markFileUnavailable(userId, id, it) }) {
                repository.recordFileFailure(userId, id, it, settings.maxActivityEnrichmentAttempts)
            }?.let {
                if (store(id, "file", { repository.saveFile(userId, it) }, tally, retry) {
                        repository.recordFileFailure(userId, id, it, settings.maxActivityEnrichmentAttempts)
                    }
                ) {
                    stored++
                }
            }
        }
        return stored
    }

    /**
     * ADR 0048 R13: a detail or file that was fetched but cannot be stored (the repository throws for this one row) is handed to
     * [tally] as a failed attempt like a fetch that failed, and the others go on. Returns whether it was stored. An
     * interruption propagates. After a failed save one cheap read (`findPending`) runs; if that throws too, the exception
     * propagates: the database itself is gone and the stream ends there. Only the class names of the cause chain are logged and recorded, never a message (a database
     * message can hold a value of the row).
     */
    private fun store(id: Long, what: String, save: () -> Unit, tally: StoreTally, retry: Boolean, failed: (String) -> Unit): Boolean = try {
        save()
        tally.saved(what)
        true
    } catch (e: Exception) {
        if (e.isInterruption()) throw e
        val chain = classNames(e)
        log.warn("Storing {} of activity {} failed ({})", what, id, chain)
        // One cheap read: when the database does not answer either, it is gone and the stream ends here, not after the last activity.
        repository.findPending(userId, 1)
        val record = { failed(chain.take(MAX_REASON_LENGTH)) }
        if (retry) tally.retryFailed(id, chain, record) else tally.failed(what, id, chain, record)
        false
    }

    private fun classNames(e: Throwable): String =
        generateSequence(e) { it.cause }.take(MAX_CAUSE_DEPTH).joinToString(" <- ") { it::class.simpleName.orEmpty() }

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
        const val MAX_CAUSE_DEPTH = 6

        /** How many pending rows (newest first) the poll looks through for its own inserts. */
        const val POLL_SCAN_LIMIT = 200
        val log = LoggerFactory.getLogger(ActivityEnricher::class.java)
    }
}
