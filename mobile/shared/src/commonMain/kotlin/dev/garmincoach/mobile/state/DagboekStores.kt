package dev.garmincoach.mobile.state

import dev.garmincoach.mobile.api.Body
import dev.garmincoach.mobile.api.BodyAnswer
import dev.garmincoach.mobile.api.BodyKind
import dev.garmincoach.mobile.api.BodySeverity
import dev.garmincoach.mobile.api.GarminCoachApi
import dev.garmincoach.mobile.api.Home
import dev.garmincoach.mobile.api.InsightsResponse
import dev.garmincoach.mobile.api.JournalDayKey
import dev.garmincoach.mobile.api.JournalItem
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * Lichaam (in Dagboek): the body log comes with GET /api/home (`body` + `painPatterns`, ADR 0009). A rating
 * (PUT/DELETE /api/body/today/{part}) or a follow-up answer (PUT .../follow-up) answers with the new Body, shown at once;
 * the home is then re-read for the patterns.
 */
class BodyStore(
    private val scope: CoroutineScope,
    private val api: GarminCoachApi,
    /** A rating or answer was written: its other readers (Vandaag's home, Kracht's advice) are read again, hard. */
    private val onChanged: () -> Unit = {},
) {
    val home: Loader<Home> = Loader(scope) { api.home() }
    val action = ActionStatus()

    /** The "Er doet iets pijn" sheet's own status, so a failed sheet save never shows on Lichaam through [action]. */
    private val sheet = ActionStatus()

    fun rate(part: String, kind: BodyKind, severity: BodySeverity, onDone: () -> Unit = {}) = write(onDone) { api.putBodyRating(part, kind, severity) }

    fun remove(part: String, onDone: () -> Unit = {}) = write(onDone) { api.deleteBodyRating(part) }

    fun answer(part: String, answer: BodyAnswer) = write({}) { api.putFollowUp(part, answer) }

    /**
     * D81 B17: the "Er doet iets pijn" sheet's save (PUT /api/body/today/{part}, dated today by the server), answered with whether it
     * was stored, so the form keeps its choices on a failure. The other readers are told as after [rate].
     */
    suspend fun rateNow(part: String, kind: BodyKind, severity: BodySeverity): Boolean {
        val body = sheet.run { api.putBodyRating(part, kind, severity) } ?: return false
        (home.state.value as? LoadState.Data)?.let { home.set(it.value.copy(body = body)) }
        onChanged()
        home.reload()
        return true
    }

    private fun write(onDone: () -> Unit, block: suspend () -> Body) {
        scope.launch {
            val body = action.run { block() }
            if (body != null) {
                (home.state.value as? LoadState.Data)?.let { home.set(it.value.copy(body = body)) }
                onDone()
                onChanged()
            }
            home.reload()
        }
    }
}

/**
 * The Dagboek extras next to [JournalStore]: "Hoe vaak" from GET /api/insights (`journal.cards[].days`), and saving
 * an item WITH its body parts (PUT /api/journal/{day}/{item} with `parts`), which answers with the new Journal.
 */
class DagboekStore(private val scope: CoroutineScope, private val api: GarminCoachApi, private val journal: JournalStore) {
    val insights: Loader<InsightsResponse> = Loader(scope) { api.insights() }

    fun saveParts(day: JournalDayKey, item: JournalItem, time: String?, parts: List<String>) {
        scope.launch {
            val updated = journal.action.run { api.putJournalEntry(day, item, time, parts) }
            if (updated != null) journal.journal.set(updated) else journal.journal.reload()
            insights.reload()
        }
    }
}
