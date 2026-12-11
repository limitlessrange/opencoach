package dev.garmincoach.mobile.state

import dev.garmincoach.mobile.api.BodyKind
import dev.garmincoach.mobile.api.BodySeverity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * What the "Er doet iets pijn" sheet has picked so far (D81 B17): a body region (the zoom), a part in it, the kind and the
 * severity. It starts at the region picker (nothing picked). Another region drops the part; the kind and severity stay.
 */
data class SpotDraft(
    val region: String? = null,
    val part: String? = null,
    val kind: BodyKind? = null,
    val severity: BodySeverity? = null,
) {
    /** Opslaan is enabled: a part with a known kind and severity. */
    val complete: Boolean
        get() = part != null && kind != null && kind != BodyKind.UNKNOWN && severity != null && severity != BodySeverity.UNKNOWN

    fun pickRegion(key: String?): SpotDraft = if (key == region) this else copy(region = key, part = null)
}

/**
 * The form behind the "Er doet iets pijn" sheet (D81 B17): opened over Vandaag at the region picker, dated today; the native bar's
 * Opslaan saves the rating through [BodyStore.rateNow] and the sheet closes back to Vandaag. A failure keeps the choices and says
 * "Niet opgeslagen" at the top (the form's TOP slot).
 */
class SpotAddForm(scope: CoroutineScope, private val body: BodyStore) : BaseForm(scope) {
    private val _draft = MutableStateFlow(SpotDraft())
    val draft: StateFlow<SpotDraft> = _draft.asStateFlow()

    init {
        publish(canSave = false, dirty = false)
    }

    fun set(next: SpotDraft) {
        _draft.value = next
        edited(Slot.TOP)
        publish(canSave = next.complete, dirty = next.region != null || next.part != null || next.kind != null || next.severity != null)
    }

    override suspend fun attempt(): FormOutcome {
        val d = _draft.value
        val part = d.part
        val kind = d.kind
        val severity = d.severity
        if (part == null || kind == null || severity == null) return FormOutcome.STAY
        if (body.rateNow(part, kind, severity)) return FormOutcome.SAVED
        fail(FormError(Slot.TOP, Msg.NOT_SAVED))
        return FormOutcome.STAY
    }

    override fun clearSecrets() = Unit
}
