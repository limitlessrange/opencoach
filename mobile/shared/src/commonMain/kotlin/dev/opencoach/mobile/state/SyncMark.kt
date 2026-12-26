package dev.opencoach.mobile.state

import dev.opencoach.mobile.api.SyncStatus

/**
 * ADR 0048 R29 (the app's half): whether a refresh's OWN run ended FAILED. The mark is the run that had ended before the tap
 * (`running` false and a `lastRun` with a `finishedAt`; web: `lib/syncRun.ts`); a run that ended with another id, after the tap, is ours
 * (started by the tap or found running). `SUCCEEDED`, `PARTIAL` and any word the app does not know are not a failure.
 *
 * [known] false = the read of the mark failed: the first good status read after the POST becomes the mark and claims nothing (a run that
 * ended before it is not ours to name), as the web does.
 */
class SyncMark(private var before: Long?, private var known: Boolean) {
    /** True when [s] says our own run is over and ended `FAILED`. */
    fun failed(s: SyncStatus): Boolean {
        if (!known) {
            before = endedId(s)
            known = true
            return false
        }
        val id = endedId(s) ?: return false
        return id != before && s.lastRun?.status == FAILED
    }

    companion object {
        const val FAILED = "FAILED"

        /** The id of the run that has ended in [s]; null = none (still running, or no run, or one without `finishedAt`). */
        fun endedId(s: SyncStatus): Long? = if (!s.running) s.lastRun?.takeIf { it.finishedAt != null }?.id else null

        /** The mark of a status read before the POST; null = that read failed. */
        fun of(before: SyncStatus?): SyncMark = if (before == null) SyncMark(null, false) else SyncMark(endedId(before), true)
    }
}
