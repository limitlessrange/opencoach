package dev.opencoach.mobile.state

import dev.opencoach.mobile.api.ApiException
import dev.opencoach.mobile.api.EnergyCategories
import dev.opencoach.mobile.api.EnergyIcon
import dev.opencoach.mobile.api.EnergyOwnCategory
import dev.opencoach.mobile.api.OpenCoachApi
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

// #94 (p1-app-rulings): the own Energie activities in Instellingen › Energie (list, form, delete).

/**
 * The list of own activities (`GET /api/energy/categories`) and its writes. The answer of a write IS the new list (no follow-up read);
 * a read that started before a write is dropped ([Loader.set] cancels it); a failed write sends one read, whatever the reason. [onList]
 * gets every list that lands, so the day's grid (a second reader of the same list) changes at once. 409 `ENERGY_CONSENT_REQUIRED` calls
 * [onConsentRequired] (the page then falls back to its state without Energie).
 */
class EnergyOwnStore(
    scope: CoroutineScope,
    private val api: OpenCoachApi,
    private val onList: (EnergyCategories) -> Unit = {},
    private val onConsentRequired: () -> Unit = {},
    /** The list's clock ([Loader]); tests pass their own. */
    nowMs: () -> Long = Freshness::nowMs,
    dayOf: (Long) -> Long = Freshness::dayOf,
) {
    val list: Loader<EnergyCategories> = Loader(scope, nowMs, dayOf) { api.energyCategories() }

    init {
        list.onLanded = { onList(it) }
    }

    /** The page opens: read when nothing fresh is shown. */
    fun open() = list.reloadIfStale()

    /** One way, from the day's grid: it made a category. The list shows it (and drops an older read) without telling the grid back.
     *  Null: the grid never had the list, so it is read here (and [onList] gives it to the grid): one new row must not pass for the whole list. */
    fun adoptFromDay(c: EnergyCategories?) { if (c != null) list.set(c) else list.reload() }

    suspend fun create(name: String, icon: EnergyIcon): EnergyOwnCategory = write {
        val made = api.postEnergyCategory(name, icon)
        adopt { own -> own.filter { it.id != made.id } + made }
        made
    }

    suspend fun update(id: Int, name: String, icon: EnergyIcon): EnergyOwnCategory = write {
        val saved = api.putEnergyCategory(id, name, icon)
        adopt { own -> own.map { if (it.id == saved.id) saved else it } }
        saved
    }

    suspend fun delete(id: Int) = write {
        api.deleteEnergyCategory(id)
        adopt { own -> own.filter { it.id != id } }
    }

    private fun adopt(change: (List<EnergyOwnCategory>) -> List<EnergyOwnCategory>) {
        val shown = (list.state.value as? LoadState.Data)?.value
        if (shown == null) {
            list.reload()
            return
        }
        val next = shown.copy(own = change(shown.own))
        list.set(next)
        onList(next)
    }

    private suspend fun <T> write(run: suspend () -> T): T {
        try {
            return run()
        } catch (e: CancellationException) {
            throw e
        } catch (e: ApiException) {
            // The server may have stored it before the connection broke, or another device changed the list: one read.
            if (e.code == CONSENT_REQUIRED) onConsentRequired()
            list.reload(keepOnError = true)
            throw e
        }
    }

    private companion object {
        const val CONSENT_REQUIRED = "ENERGY_CONSENT_REQUIRED"
    }
}

/** What the form of an own activity says is wrong; several at once (no name and no picture). */
enum class OwnProblem { NAME, ICON, EXISTS, LIMIT, FAILED, DEMO }

/**
 * The form behind `energy-own` and `energy-own:<id>` (the app's own grammar: a pushed page, Annuleren and Opslaan in the bar). Opslaan is always
 * there and says what is missing ([preflight]); a refusal sits under the field it is about ([problems]); no connection and 5xx keep the page and
 * what was typed (`FAILED`); a 404 `CATEGORY_NOT_FOUND` (removed on another device) closes it. [opening] null = a new one.
 */
class EnergyOwnForm(
    scope: CoroutineScope,
    private val store: EnergyOwnStore,
    private val opening: EnergyOwnCategory? = null,
) : BaseForm(scope) {
    private val _name = MutableStateFlow(opening?.name ?: "")
    val name: StateFlow<String> = _name.asStateFlow()
    private val _icon = MutableStateFlow(opening?.icon?.takeIf { it != EnergyIcon.UNKNOWN })
    val icon: StateFlow<EnergyIcon?> = _icon.asStateFlow()
    private val _problems = MutableStateFlow<Set<OwnProblem>>(emptySet())
    val problems: StateFlow<Set<OwnProblem>> = _problems.asStateFlow()
    private val _deleting = MutableStateFlow(false)

    /** A delete is under way. */
    val deleting: StateFlow<Boolean> = _deleting.asStateFlow()

    val isNew: Boolean get() = opening == null

    init {
        publish(canSave = true, dirty = false)
    }

    fun setName(text: String) {
        _name.value = text.take(MAX_NAME)
        _problems.value = _problems.value - OwnProblem.NAME - OwnProblem.EXISTS - OwnProblem.FAILED - OwnProblem.DEMO
        refresh()
    }

    fun setIcon(icon: EnergyIcon) {
        _icon.value = icon
        _problems.value = _problems.value - OwnProblem.ICON - OwnProblem.FAILED - OwnProblem.DEMO
        refresh()
    }

    private fun refresh() {
        publish(canSave = true, dirty = _name.value != (opening?.name ?: "") || _icon.value != opening?.icon?.takeIf { it != EnergyIcon.UNKNOWN })
    }

    /** No name or no picture: said, nothing sent. The empty list is "stop here, no error line at the top" ([BaseForm.save]). */
    override fun preflight(): List<FormError>? {
        val missing = buildSet {
            if (_name.value.trim().isEmpty()) add(OwnProblem.NAME)
            if (_icon.value == null) add(OwnProblem.ICON)
        }
        _problems.value = missing
        return if (missing.isEmpty()) null else emptyList()
    }

    override suspend fun attempt(): FormOutcome {
        val chosen = _icon.value ?: return FormOutcome.STAY
        val typed = _name.value.trim()
        _problems.value = emptySet()
        return try {
            if (opening == null) store.create(typed, chosen) else store.update(opening.id, typed, chosen)
            FormOutcome.SAVED
        } catch (e: ApiException) {
            // The consent is gone (the store already asked Functies to read again): the page goes, Instellingen falls back to its state without Energie.
            if (e.code == NOT_FOUND || e.code == CONSENT_REQUIRED) return FormOutcome.LEAVE
            _problems.value = setOf(problemOf(e))
            FormOutcome.STAY
        }
    }

    override fun clearSecrets() {}

    /** "Verwijderen" (after the system's confirmation): [onDone] runs when it is gone, also when it already was (404). */
    fun delete(onFailed: () -> Unit = {}, onDone: () -> Unit) {
        val target = opening ?: return
        if (_deleting.value || saving.value) return
        _deleting.value = true
        _problems.value = emptySet()
        scope.launch {
            try {
                store.delete(target.id)
                onDone()
            } catch (e: CancellationException) {
                throw e
            } catch (e: ApiException) {
                if (e.code == NOT_FOUND || e.code == CONSENT_REQUIRED) onDone() else { onFailed(); _problems.value = setOf(problemOf(e)) }
            } finally {
                _deleting.value = false
            }
        }
    }

    private fun problemOf(e: ApiException): OwnProblem = when {
        e.code == "CATEGORY_INVALID" && e.field == "name" -> OwnProblem.NAME
        e.code == "CATEGORY_INVALID" && e.field == "icon" -> OwnProblem.ICON
        e.code == "CATEGORY_EXISTS" -> OwnProblem.EXISTS
        e.code == "CATEGORY_LIMIT" -> OwnProblem.LIMIT
        e.isDemoReadOnly -> OwnProblem.DEMO
        else -> OwnProblem.FAILED
    }

    companion object {
        const val MAX_NAME = 24
        private const val NOT_FOUND = "CATEGORY_NOT_FOUND"
        private const val CONSENT_REQUIRED = "ENERGY_CONSENT_REQUIRED"
    }
}
