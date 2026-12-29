package dev.opencoach.mobile.state

import dev.opencoach.mobile.api.OpenCoachApi
import dev.opencoach.mobile.api.StrengthAdvice
import dev.opencoach.mobile.api.StrengthExerciseDetail
import dev.opencoach.mobile.api.StrengthOverview
import dev.opencoach.mobile.api.StrengthRange
import dev.opencoach.mobile.api.StrengthSettingsInput
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** What the user decided about one piece of advice. */
enum class AdviceDecision { DONE, DISMISS }

/**
 * Kracht (ADR 0015 section 6): GET /api/strength and the advice writes. A tap is saved (D2/D3): the advice leaves the
 * list at once, the write answers with the new overview. A failed write puts the advice back where it was and marks it
 * in [failed] ("Niet opgeslagen · Opnieuw"); [retry] repeats the same decision. No toast, no undo bar.
 */
class StrengthStore(private val scope: CoroutineScope, private val api: OpenCoachApi) {
    val overview: Loader<StrengthOverview> = Loader(scope) { api.strength().withoutPending() }
    val action = ActionStatus()

    private val _failed = MutableStateFlow<Map<String, AdviceDecision>>(emptyMap())
    /** Advice whose last write failed, with the decision to repeat. */
    val failed: StateFlow<Map<String, AdviceDecision>> = _failed.asStateFlow()

    /** Ids decided and not yet answered: a slower answer must not bring them back. */
    private val pending = mutableSetOf<String>()

    fun done(id: String) = decide(id, AdviceDecision.DONE)
    fun dismiss(id: String) = decide(id, AdviceDecision.DISMISS)
    fun retry(id: String) { _failed.value[id]?.let { decide(id, it) } }

    private fun decide(id: String, decision: AdviceDecision) {
        val current = (overview.state.value as? LoadState.Data)?.value ?: return
        val index = current.advice.indexOfFirst { it.id == id }
        if (index < 0) return
        val advice = current.advice[index]
        _failed.value -= id
        pending += id
        overview.set(current.copy(advice = current.advice - advice).syncOpenFlags())
        val seq = ++started
        scope.launch {
            val answer = action.run {
                when (decision) {
                    AdviceDecision.DONE -> api.strengthAdviceDone(id)
                    AdviceDecision.DISMISS -> api.strengthAdviceDismiss(id)
                }
            }
            pending -= id
            if (answer != null) apply(seq, answer) else {
                _failed.value += (id to decision)
                restore(advice, index)
            }
        }
    }

    private val _putBackFailed = MutableStateFlow<Set<String>>(emptySet())
    /** Decided suggestions whose "Terugzetten" failed; the block stays and offers it again. */
    val putBackFailed: StateFlow<Set<String>> = _putBackFailed.asStateFlow()
    private val puttingBack = mutableSetOf<String>()

    /** DELETE the decision (ADR 0015, amendment 2026-12-26): the suggestion is open again. [onBack] runs once the list shows it. */
    fun putBack(id: String, onBack: () -> Unit = {}) {
        if (!puttingBack.add(id)) return
        _putBackFailed.value -= id
        val seq = ++started
        scope.launch {
            val answer = action.run { api.strengthAdviceUndo(id) }
            puttingBack -= id
            if (answer != null) {
                apply(seq, answer)
                onBack()
            } else _putBackFailed.value += id
        }
    }

    private var started = 0
    private var applied = 0

    /** An answer that lands after that of a later tap is old in one of the two lists: then the server is asked how it stands now. */
    private fun apply(seq: Int, answer: StrengthOverview) {
        if (seq > applied) {
            applied = seq
            overview.set(answer.withoutPending())
        } else overview.reload()
        details.values.forEach { it.reload() }
    }

    private fun restore(advice: StrengthAdvice, index: Int) {
        val now = (overview.state.value as? LoadState.Data)?.value ?: return overview.reload()
        if (now.advice.any { it.id == advice.id }) return
        val at = index.coerceAtMost(now.advice.size)
        overview.set(now.copy(advice = now.advice.toMutableList().apply { add(at, advice) }).syncOpenFlags())
    }

    private fun StrengthOverview.withoutPending(): StrengthOverview =
        if (pending.isEmpty()) this else copy(advice = advice.filter { it.id !in pending }).syncOpenFlags()

    /** `openAdvice` of an exercise follows the advice list, so the row's note disappears with the advice. */
    private fun StrengthOverview.syncOpenFlags(): StrengthOverview {
        val open = advice.map { it.exerciseKey }.toSet()
        return copy(exercises = exercises.map { if (it.openAdvice == (it.exerciseKey in open)) it else it.copy(openAdvice = it.exerciseKey in open) })
    }

    // ---- One exercise: progress and rep-range settings ----

    private val details = mutableMapOf<Pair<String, StrengthRange>, Loader<StrengthExerciseDetail>>()
    val settingsAction = ActionStatus()

    /** GET /api/strength/exercises/{key}?days=, kept per key and range so the range control does not refetch. */
    fun exercise(key: String, range: StrengthRange): Loader<StrengthExerciseDetail> =
        details.getOrPut(key to range) { Loader(scope) { api.strengthExercise(key, range) }.also { it.reload() } }

    /** PUT the rep range; true when saved. Every cached range of the key and the overview are read again. */
    suspend fun saveSettings(key: String, input: StrengthSettingsInput): Boolean =
        (settingsAction.run { api.putStrengthSettings(key, input) } != null).also { if (it) refresh(key) }

    /** DELETE the saved setting (back to the Garmin workout or the default); true when done. */
    suspend fun resetSettings(key: String): Boolean =
        (settingsAction.run { api.deleteStrengthSettings(key) } != null).also { if (it) refresh(key) }

    // ---- Pins (ADR 0015 K15-K17, B19) ----

    val pinAction = ActionStatus()
    private val _pinFailed = MutableStateFlow<Map<String, Boolean>>(emptyMap())
    /** Exercises whose last pin write did not arrive, with the wish to repeat ("Niet opgeslagen · Opnieuw"); the switch shows the stored state. */
    val pinFailed: StateFlow<Map<String, Boolean>> = _pinFailed.asStateFlow()
    private val _pinLimit = MutableStateFlow<Set<String>>(emptySet())
    /** Exercises whose pin the server refused (409 PIN_LIMIT, five are pinned): `pin.limit` under the row, the switch stays off. */
    val pinLimit: StateFlow<Set<String>> = _pinLimit.asStateFlow()

    /** Tap = saved (D2): the switch moves at once; a failure puts it back (and 409 says why). Success reads the overview and the key again. */
    fun setPinned(key: String, pinned: Boolean) {
        _pinFailed.value -= key
        _pinLimit.value -= key
        showPinned(key, pinned)
        scope.launch {
            val answer = pinAction.run { if (pinned) api.pinStrengthExercise(key) else api.unpinStrengthExercise(key) }
            if (answer != null) refresh(key) else {
                showPinned(key, !pinned)
                if (pinAction.error.value?.code == "PIN_LIMIT") _pinLimit.value += key else _pinFailed.value += (key to pinned)
            }
        }
    }

    fun retryPin(key: String) { _pinFailed.value[key]?.let { setPinned(key, it) } }

    private fun showPinned(key: String, pinned: Boolean) {
        details.filterKeys { it.first == key }.values.forEach { loader ->
            (loader.state.value as? LoadState.Data)?.value?.let { loader.set(it.copy(pinned = pinned)) }
        }
    }

    private fun refresh(key: String) {
        details.filterKeys { it.first == key }.values.forEach { it.reload() }
        overview.reload()
    }
}
