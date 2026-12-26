package dev.opencoach.mobile.state

import dev.opencoach.mobile.api.ApiException
import dev.opencoach.mobile.api.CoachNote
import dev.opencoach.mobile.api.Feel
import dev.opencoach.mobile.api.OpenCoachApi
import dev.opencoach.mobile.api.WorkoutFeel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** What stands under the note's question for one workout: the buttons ([saving] = the busy one), or the answer once [saved] is there. */
data class NoteAnswer(
    val saving: Feel? = null,
    val saved: Feel? = null,
    /** The last save failed and can be tried again. */
    val failed: Boolean = false,
    /** The server takes no answer for this workout (404, or 409 outside the window): no buttons. */
    val closed: Boolean = false,
)

/** ADR 0027 N8: the answers to "Hoe ging het?" given under the coach's note, by workout. The question itself comes with the note. */
class NoteFeelStore(private val scope: CoroutineScope, private val api: OpenCoachApi) {
    private val _answers = MutableStateFlow<Map<Long, NoteAnswer>>(emptyMap())
    val answers: StateFlow<Map<Long, NoteAnswer>> = _answers.asStateFlow()

    /** Counts the answers that were stored or taken back, so a note read knows whether it is older than one of them. */
    private var changes = 0

    /** Called after an answer under the note was stored: the open workout page shows it too. */
    var onStored: (Long, WorkoutFeel) -> Unit = { _, _ -> }

    /** One tap: the label only, a stored note stays (ADR 0031 A3.4). */
    fun save(activityId: Long, feel: Feel) {
        if (_answers.value[activityId]?.saving != null) return
        put(activityId, NoteAnswer(saving = feel))
        scope.launch {
            try {
                val stored = api.putFeelLabel(activityId, feel)
                changes++
                put(activityId, NoteAnswer(saved = stored.feel))
                onStored(activityId, stored)
            } catch (e: ApiException) {
                val closed = e.status == 404 || e.status == 409
                put(activityId, NoteAnswer(failed = !closed, closed = closed))
            }
        }
    }

    /** "Wijzig" on the saved line: the two answers again. What was stored stays until the next tap. */
    fun reopen(activityId: Long) { _answers.value = _answers.value - activityId }

    /** The answer was given, changed or deleted (null) on the workout page. */
    fun adopt(activityId: Long, feel: WorkoutFeel?) {
        changes++
        if (feel == null) _answers.value = _answers.value - activityId else put(activityId, NoteAnswer(saved = feel.feel))
    }

    /** Reads the note; when it still asks, and no answer changed meanwhile, an answer remembered here was taken back elsewhere: ask again. */
    suspend fun reading(read: suspend () -> CoachNote): CoachNote {
        val before = changes
        val note = read()
        val asked = note.feelAsk?.activityId
        if (asked != null && before == changes && _answers.value[asked]?.saved != null) _answers.value = _answers.value - asked
        return note
    }

    private fun put(activityId: Long, answer: NoteAnswer) { _answers.value = _answers.value + (activityId to answer) }
}
