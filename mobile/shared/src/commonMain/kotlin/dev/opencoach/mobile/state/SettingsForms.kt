package dev.opencoach.mobile.state

import dev.opencoach.mobile.api.AdminSecurity
import dev.opencoach.mobile.api.AdminSetup
import dev.opencoach.mobile.api.AdminUser
import dev.opencoach.mobile.api.ApiException
import dev.opencoach.mobile.api.CoachConnection
import dev.opencoach.mobile.api.CoachConnectionInput
import dev.opencoach.mobile.api.CoachCost
import dev.opencoach.mobile.api.CoachEstimateInput
import dev.opencoach.mobile.api.CoachModelsInput
import dev.opencoach.mobile.api.OpenCoachApi
import dev.opencoach.mobile.api.GarminConnection
import dev.opencoach.mobile.api.SyncRequestResult
import dev.opencoach.mobile.api.UserRole
import dev.opencoach.mobile.text.CostText
import dev.opencoach.mobile.text.Nova
import dev.opencoach.mobile.text.PriceParse
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

// ADR 0021 R32 forms (design v4 D52, week-coach.md section 16). The shape of every form is in Forms.kt.

private fun ApiException.isCode(code: String) = this.code == code

// ---------------------------------------------------------------------------------------------------------------------
// Garmin key (ADR 0002)
// ---------------------------------------------------------------------------------------------------------------------

/** The line a Garmin key change leaves in the Garmin group's footnote. */
enum class KeyNotice { SAVED, REMOVED, REMOVE_FAILED, DEMO_READ_ONLY }

/** What "Eerste synchronisatie starten" answered; the page words it with `SettingsText.syncResult`. */
data class SyncAnswer(val result: SyncRequestResult?, val error: ApiException?)

class GarminStore(private val scope: CoroutineScope, private val api: OpenCoachApi, private val onChanged: () -> Unit = {}) {
    val connection: Loader<GarminConnection> = Loader(scope) { api.garminConnection() }
    private val _notice = MutableStateFlow<KeyNotice?>(null)
    val notice: StateFlow<KeyNotice?> = _notice.asStateFlow()
    private val _sync = MutableStateFlow<SyncAnswer?>(null)
    val sync: StateFlow<SyncAnswer?> = _sync.asStateFlow()
    private val _syncing = MutableStateFlow(false)
    val syncing: StateFlow<Boolean> = _syncing.asStateFlow()

    /** The key was saved: the answer is the new state; "Eerste synchronisatie starten" appears. */
    fun saved(answer: GarminConnection) {
        connection.set(answer)
        _notice.value = KeyNotice.SAVED
        _sync.value = null
        onChanged()
    }

    fun clearNotice() {
        _notice.value = null
        _sync.value = null
    }

    /** "Sleutel verwijderen", after the native confirm. 409 MANAGED_BY_ENVIRONMENT re-reads (the page then shows the ENV state). */
    fun remove() {
        scope.launch {
            try {
                api.deleteGarminKey()
                _notice.value = KeyNotice.REMOVED
            } catch (e: CancellationException) {
                throw e
            } catch (e: ApiException) {
                _notice.value = when {
                    e.isCode("MANAGED_BY_ENVIRONMENT") -> null
                    e.isDemoReadOnly -> KeyNotice.DEMO_READ_ONLY
                    else -> KeyNotice.REMOVE_FAILED
                }
            }
            _sync.value = null
            connection.reload()
            onChanged()
        }
    }

    /** POST /api/sync, one at a time. */
    fun firstSync() {
        if (_syncing.value) return
        _syncing.value = true
        scope.launch {
            _sync.value = try {
                SyncAnswer(api.requestSync(), null)
            } catch (e: CancellationException) {
                throw e
            } catch (e: ApiException) {
                SyncAnswer(null, e)
            } finally {
                _syncing.value = false
            }
            onChanged()
        }
    }
}

class GarminKeyForm(scope: CoroutineScope, private val api: OpenCoachApi, private val garmin: GarminStore) : BaseForm(scope) {
    private val _key = MutableStateFlow("")
    /** The key as typed. Secret: read by the field and by [attempt] only. */
    val key: StateFlow<String> get() = _key
    private val _expiresOn = MutableStateFlow<String?>(null)
    val expiresOn: StateFlow<String?> = _expiresOn.asStateFlow()

    init { refresh() }

    private fun refresh() = publish(canSave = _key.value.isNotEmpty(), dirty = _key.value.isNotEmpty() || _expiresOn.value != null)

    fun setKey(v: String) { _key.value = v; edited(Slot.KEY, Slot.TOP); refresh() }
    fun setExpiresOn(v: String?) { _expiresOn.value = v; refresh() }

    /** A12: true only when the last request was accepted (200); a LEAVE (the key is managed by the environment) saved nothing and starts no sync. */
    var accepted: Boolean = false
        private set

    override suspend fun attempt(): FormOutcome = try {
        accepted = false
        garmin.saved(api.putGarminKey(_key.value, _expiresOn.value))
        accepted = true
        FormOutcome.SAVED
    } catch (e: ApiException) {
        when {
            e.isCode("MANAGED_BY_ENVIRONMENT") -> { garmin.connection.reload(); FormOutcome.LEAVE }
            e.isCode("INVALID_FORMAT") -> keyError(Msg.GARMIN_INVALID_FORMAT)
            e.isCode("KEY_REJECTED") -> keyError(Msg.GARMIN_KEY_REJECTED)
            e.isCode("GARMIN_UNREACHABLE") -> keyError(Msg.GARMIN_UNREACHABLE)
            e.isDemoReadOnly -> { fail(FormError(Slot.TOP, Msg.DEMO_READ_ONLY)); FormOutcome.STAY }
            e.kind == ApiException.Kind.NETWORK || (e.status == 502 && e.code == null) -> { fail(FormError(Slot.TOP, Msg.BACKEND_UNREACHABLE)); FormOutcome.STAY }
            else -> { fail(FormError(Slot.TOP, Msg.SOMETHING_WRONG)); FormOutcome.STAY }
        }
    }

    private fun keyError(m: Msg): FormOutcome { fail(FormError(Slot.KEY, m)); return FormOutcome.STAY }

    override fun clearSecrets() { _key.value = ""; refresh() }
}

// ---------------------------------------------------------------------------------------------------------------------
// Koppelingen: calendar feed, Mealie token, the server's Mealie address
// ---------------------------------------------------------------------------------------------------------------------

class FeedForm(scope: CoroutineScope, private val api: OpenCoachApi, private val coach: CoachStore) : BaseForm(scope) {
    private val _name = MutableStateFlow("")
    val name: StateFlow<String> get() = _name
    private val _link = MutableStateFlow("")
    /** The secret iCal link: pasted, never shown, never kept. */
    val link: StateFlow<String> get() = _link

    init { refresh() }

    private fun refresh() = publish(canSave = _name.value.isNotBlank() && _link.value.isNotEmpty(), dirty = _name.value.isNotEmpty() || _link.value.isNotEmpty())

    fun setName(v: String) { _name.value = v; edited(Slot.TOP); refresh() }
    fun setLink(v: String) { _link.value = v; edited(Slot.LINK, Slot.TOP); refresh() }

    override suspend fun attempt(): FormOutcome = try {
        api.addCalendarFeed(_name.value.trim(), _link.value.trim())
        coach.setFeedMax(false)
        coach.settingsChanged()
        FormOutcome.SAVED
    } catch (e: ApiException) {
        when {
            e.isCode("INVALID_URL") -> { fail(FormError(Slot.LINK, Msg.INVALID_URL_FEED)); FormOutcome.STAY }
            e.isCode("TOO_MANY_FEEDS") -> { coach.setFeedMax(true); coach.settingsChanged(); FormOutcome.LEAVE }
            e.isCode("SECRETS_KEY_MISSING") -> { coach.settingsChanged(); FormOutcome.LEAVE }
            else -> other(e)
        }
    }

    override fun clearSecrets() { _link.value = ""; refresh() }
}

class MealieForm(scope: CoroutineScope, private val api: OpenCoachApi, private val coach: CoachStore, private val opening: String?) : BaseForm(scope) {
    private val _address = MutableStateFlow(opening.orEmpty())
    val address: StateFlow<String> get() = _address
    private val _token = MutableStateFlow("")
    /** The Mealie API token: never shown, never kept. */
    val token: StateFlow<String> get() = _token

    init { refresh() }

    private fun refresh() = publish(canSave = _token.value.isNotEmpty(), dirty = _address.value != opening.orEmpty() || _token.value.isNotEmpty())

    fun setAddress(v: String) { _address.value = v; edited(Slot.ADDRESS, Slot.TOP); refresh() }
    fun setToken(v: String) { _token.value = v; edited(Slot.TOKEN, Slot.TOP); refresh() }

    override suspend fun attempt(): FormOutcome = try {
        api.putMealie(_address.value.trim().ifEmpty { null }, _token.value)
        coach.settingsChanged()
        FormOutcome.SAVED
    } catch (e: ApiException) {
        when {
            e.isCode("INVALID_URL") -> { fail(FormError(Slot.ADDRESS, Msg.INVALID_URL_MEALIE)); FormOutcome.STAY }
            e.isCode("MEALIE_UNREACHABLE") -> { fail(FormError(Slot.ADDRESS, Msg.MEALIE_UNREACHABLE)); FormOutcome.STAY }
            e.isCode("MEALIE_TOKEN_REJECTED") -> { fail(FormError(Slot.TOKEN, Msg.MEALIE_TOKEN_REJECTED)); FormOutcome.STAY }
            e.isCode("SECRETS_KEY_MISSING") -> { coach.settingsChanged(); FormOutcome.LEAVE }
            else -> other(e)
        }
    }

    override fun clearSecrets() { _token.value = ""; refresh() }
}

/** The server's own Mealie address (ADMIN, `PUT /api/admin/mealie`). Empty = no default. */
class MealieServerForm(scope: CoroutineScope, private val api: OpenCoachApi, private val admin: AdminStore, private val coach: CoachStore, private val opening: String?) : BaseForm(scope) {
    private val _address = MutableStateFlow(opening.orEmpty())
    val address: StateFlow<String> get() = _address

    init { refresh() }

    private fun refresh() = publish(canSave = _address.value != opening.orEmpty(), dirty = _address.value != opening.orEmpty())

    fun setAddress(v: String) { _address.value = v; edited(Slot.ADDRESS, Slot.TOP); refresh() }

    override suspend fun attempt(): FormOutcome = try {
        api.putAdminMealie(_address.value.trim().ifEmpty { null })
        admin.setup.reload()
        coach.settingsChanged()
        FormOutcome.SAVED
    } catch (e: ApiException) {
        when {
            e.isCode("INVALID_URL") -> { fail(FormError(Slot.ADDRESS, Msg.INVALID_URL_MEALIE)); FormOutcome.STAY }
            e.isCode("ENV_MANAGED") -> { admin.setup.reload(); FormOutcome.LEAVE }
            else -> other(e)
        }
    }

    override fun clearSecrets() = Unit
}

// ---------------------------------------------------------------------------------------------------------------------
// The language model (R16)
// ---------------------------------------------------------------------------------------------------------------------

/** R15.5: presets only fill the form; they have no server meaning. */
enum class ModelPreset(val baseUrl: String, val displayName: String?, val defaultModel: String? = null, val defaultFallback: String? = null) {
    GEMINI("https://generativelanguage.googleapis.com/v1beta/openai/", "Google Gemini"),
    /** R48: the address and name are the preset's (their rows are hidden); Model and Reservemodel start filled (R49.1: the cheap pair). */
    PERPLEXITY("https://api.perplexity.ai/orchestrator/v1/", "Perplexity", "google/gemini-3.5-flash-lite", "perplexity/glm-5.3-flash"),
    OLLAMA("http://localhost:11434/v1/", null),
    OTHER("", "");

    /** The Adres row shows for every kind whose address the person may change (R48: not Perplexity). */
    val showsAddress: Boolean get() = this != PERPLEXITY

    companion object {
        /** The preset a saved address belongs to (the web's `presetOf`). */
        fun of(baseUrl: String?): ModelPreset = when {
            hostOf(baseUrl) == "api.perplexity.ai" -> PERPLEXITY
            baseUrl?.contains("generativelanguage.googleapis.com") == true -> GEMINI
            baseUrl?.contains(":11434") == true -> OLLAMA
            else -> OTHER
        }
    }
}

/** The lower-case host of an address (no scheme, port or path), or null. A backslash ends the authority like a slash (R48.6.5), so it is never part of userinfo. */
private fun hostOf(u: String?): String? =
    Regex("""^\s*[A-Za-z][A-Za-z0-9+.-]*://(?:[^/\\@?#]*@)?([^/\\:?#]+|\[[^\]]*])""").find(u.orEmpty())?.groupValues?.get(1)?.lowercase()

/** True when scheme, host and port of both addresses are equal (R29.3: only then may the stored key be kept). */
fun sameOrigin(a: String?, b: String?): Boolean {
    fun origin(u: String?): Triple<String, String, Int>? {
        val m = Regex("""^\s*([A-Za-z][A-Za-z0-9+.-]*)://([^/:?#]+|\[[^\]]*])(?::(\d+))?""").find(u.orEmpty()) ?: return null
        val scheme = m.groupValues[1].lowercase()
        val port = m.groupValues[3].toIntOrNull() ?: if (scheme == "https") 443 else 80
        return Triple(scheme, m.groupValues[2].lowercase(), port)
    }
    val x = origin(a)
    return x != null && x == origin(b)
}

/** The model list of the Taalmodel form (R34). */
enum class ModelList { IDLE, LOADING, READY, FAILED }

/** ADR 0043 section 7: the live estimate follows the last change of the form after this pause. */
const val ESTIMATE_DELAY_MS = 400L

/** Which row of the Taalmodel form the list page fills: Model, or (R39.5) Reservemodel. */
enum class PickTarget { MODEL, FALLBACK }

/**
 * A scope on the parent's dispatcher with a job of its own (the model form outlives the page that made it, R34): [ModelForm.release]
 * cancels it. It is not a child job of the parent, so a parent that waits for its children (a test scope) does not wait for it.
 */
private fun CoroutineScope.child(): CoroutineScope = CoroutineScope(coroutineContext.minusKey(Job) + SupervisorJob())

/**
 * [parent] is the store's scope: the form runs on a child of it, so the page that made the form leaving (the Compose chrome
 * replaces it when the list page is pushed) neither cancels a load nor a save. [release] ends the child.
 */
class ModelForm(parent: CoroutineScope, private val api: OpenCoachApi, private val coach: CoachStore, private val opening: CoachConnection?, private val ollamaName: String) : BaseForm(parent.child()) {
    val linked: Boolean = opening != null && !opening.provider.isNullOrBlank() && opening.provider != "none"
    private val openPreset = if (linked) ModelPreset.of(opening?.baseUrl) else ModelPreset.GEMINI
    private val openUrl = if (linked) opening?.baseUrl.orEmpty() else ModelPreset.GEMINI.baseUrl
    private val openModel = if (linked) opening?.model.orEmpty() else ""
    private val openName = if (linked) opening?.providerName.orEmpty() else ModelPreset.GEMINI.displayName.orEmpty()
    private val openFallback = if (linked) opening?.fallbackModel.orEmpty() else ""

    private val _preset = MutableStateFlow(openPreset)
    val preset: StateFlow<ModelPreset> = _preset.asStateFlow()
    private val _url = MutableStateFlow(openUrl)
    val url: StateFlow<String> get() = _url
    private val _model = MutableStateFlow(openModel)
    val model: StateFlow<String> get() = _model
    private val _fallback = MutableStateFlow(openFallback)
    /** R39.5: the Reservemodel; blank = none (sent as null). */
    val fallback: StateFlow<String> get() = _fallback
    private val _fallbackOther = MutableStateFlow(false)
    /** The Reservemodel row is a text input: after "Ander model…" and after a failed or empty list load. */
    val fallbackFree: StateFlow<Boolean> get() = _fallbackOther
    /** The Reservemodel text box takes focus only after "Ander model…". */
    var focusFallback: Boolean = false
        private set
    /** The row the list page fills; set when a row is tapped. */
    var pickTarget: PickTarget = PickTarget.MODEL
        private set
    private val _name = MutableStateFlow(openName)
    val name: StateFlow<String> get() = _name
    private val _key = MutableStateFlow("")
    /** The model's API key: never prefilled, never kept. */
    val key: StateFlow<String> get() = _key

    /** `model.keySet` shows only while the stored key could still be kept (R29.3). */
    val keyKept: Boolean get() = linked && opening?.apiKeySet == true && sameOrigin(_url.value.trim(), opening.baseUrl)

    // ---- ADR 0043 section 7: the model's price (as typed, dollars per million tokens) and the live estimate of the model being picked ----

    private val lang = coach.appLang()
    private val openInPrice = if (linked) opening?.price?.let { CostText.priceText(it.inputUsdPerMillion, lang) }.orEmpty() else ""
    private val openOutPrice = if (linked) opening?.price?.let { CostText.priceText(it.outputUsdPerMillion, lang) }.orEmpty() else ""
    private val _inPrice = MutableStateFlow(openInPrice)
    /** Prefilled from the saved `price`, so an untouched price is sent back unchanged. */
    val inPrice: StateFlow<String> get() = _inPrice
    private val _outPrice = MutableStateFlow(openOutPrice)
    val outPrice: StateFlow<String> get() = _outPrice
    private val _live = MutableStateFlow<CoachCost?>(null)
    /** What the server says the picked model would cost (always ESTIMATE); null = show nothing (not asked yet, asked for other inputs, failed, `cost: null`). */
    val liveCost: StateFlow<CoachCost?> get() = _live
    private var asked: CoachEstimateInput? = null
    private var generation = 0
    private var estimating: Job? = null

    init { refresh() }

    private fun refresh() {
        publish(
            canSave = true,
            dirty = _preset.value != openPreset || _url.value != openUrl || _model.value != openModel || _fallback.value != openFallback || _name.value != openName ||
                _inPrice.value != openInPrice || _outPrice.value != openOutPrice || _key.value.isNotEmpty(),
        )
        reestimate()
    }

    /** What the live estimate asks, or null: no Model, or a price that does not parse (one empty, out of range). Never the key. */
    private fun currentAsk(): CoachEstimateInput? {
        val model = _model.value.trim()
        if (model.isEmpty()) return null
        val prices = CostText.parsePrices(_inPrice.value, _outPrice.value) as? PriceParse.Ok ?: return null
        return CoachEstimateInput(_url.value.trim(), model, prices.input, prices.output)
    }

    /**
     * An answer is shown only for the inputs it was asked for: when Adres, Model or a price changes, the old amount goes at once, the
     * request still waiting is dropped and a new one is sent [ESTIMATE_DELAY_MS] after the last change. The newest answer wins; a
     * failure or `cost: null` only hides the lines.
     */
    private fun reestimate() {
        val ask = currentAsk()
        if (ask == asked) return
        asked = ask
        generation += 1
        val mine = generation
        estimating?.cancel()
        estimating = null
        _live.value = null
        if (ask == null) return
        estimating = scope.launch {
            delay(ESTIMATE_DELAY_MS)
            val cost = try {
                api.estimateCoachCost(ask).cost
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
            if (mine == generation) _live.value = cost
        }
    }

    fun setInPrice(v: String) { _inPrice.value = v; edited(Slot.PRICE); refresh() }
    fun setOutPrice(v: String) { _outPrice.value = v; edited(Slot.PRICE); refresh() }

    /** R39 review: a backup name belongs to the old server; on another Soort it would be rejected at every busy moment, so switching clears it. */
    fun choosePreset(p: ModelPreset) {
        val changed = p != _preset.value
        if (changed) { _fallback.value = "" }
        // ADR 0043 section 7: a price belongs to one model on one server; like the backup it does not follow a Soort change.
        if (changed) { _inPrice.value = ""; _outPrice.value = ""; edited(Slot.PRICE) }
        // R48.3: a Perplexity model id means nothing to the next kind; leaving Perplexity drops it with the backup (as the web).
        if (changed && _preset.value == ModelPreset.PERPLEXITY) { _model.value = "" }
        _preset.value = p; _url.value = p.baseUrl; _name.value = p.displayName.orEmpty()
        // R48: a preset with defaults fills Model and Reservemodel when the kind is chosen (a tap on the kind already shown keeps what is there).
        if (changed) {
            p.defaultModel?.let { _model.value = it }
            p.defaultFallback?.let { _fallback.value = it }
        }
        edited(Slot.ADDRESS, Slot.KEY); listStale(); refresh()
    }
    fun setUrl(v: String) { _url.value = v; edited(Slot.ADDRESS, Slot.KEY, Slot.TOP); listStale(); refresh() }
    fun setModel(v: String) { _model.value = v; edited(Slot.MODEL); refresh() }
    fun setFallback(v: String) { _fallback.value = v; refresh() }
    fun setName(v: String) { _name.value = v; refresh() }
    fun setKey(v: String) { _key.value = v; edited(Slot.KEY, Slot.TOP); listStale(); refresh() }

    // ---- R34: the model picker. The list is the provider's, fetched with what is typed (nothing is stored). ----

    private val _list = MutableStateFlow(ModelList.IDLE)
    val list: StateFlow<ModelList> = _list.asStateFlow()
    private val _models = MutableStateFlow<List<String>>(emptyList())
    /** The ids last fetched, as the server sent them (sorted). */
    val models: StateFlow<List<String>> = _models.asStateFlow()
    private val _freeText = MutableStateFlow(false)
    private val _noModels = MutableStateFlow(false)
    /** The load failed or gave nothing: `model.noModels` shows under the row (and the free-text field). */
    val noModels: StateFlow<Boolean> = _noModels.asStateFlow()
    /** The Model box is the text input (one control per value, D66): after "Ander model…" and after a failed or empty load. */
    val freeText: StateFlow<Boolean> get() = _freeText
    private var loading: Job? = null
    /** The text box takes focus only after "Ander model…" (a failed load must not grab the keyboard). */
    var focusFree: Boolean = false
        private set

    private val _leave = MutableStateFlow(false)
    /** `ENV_MANAGED` on the list call: the page pops to Coach (the connection is re-read), like the PUT. */
    val leave: StateFlow<Boolean> = _leave.asStateFlow()

    /** Only Gemini needs a key before the list can load, and a stored key counts while it could still be kept (R29.3); Ollama and Anders may try without (R35). */
    val keyFirst: Boolean get() = (_preset.value == ModelPreset.GEMINI || _preset.value == ModelPreset.PERPLEXITY) && _key.value.isEmpty() && !keyKept

    /** R48.6.2: `model.keyFirst` shows under Model only for a kind whose model the person picks; Perplexity's is chosen already (its rows stay disabled, and `model.chosenKeyFirst` says why, R49.2). */
    val showsKeyFirstHint: Boolean get() = keyFirst && _preset.value != ModelPreset.PERPLEXITY

    /** Soort, Adres or the key changed: the fetched or failed list no longer belongs to what is typed; the picker is back (the retry). */
    private fun listStale() {
        loading?.cancel()
        loading = null
        _list.value = ModelList.IDLE
        _models.value = emptyList()
        _noModels.value = false
        _freeText.value = false
        _fallbackOther.value = false
        focusFree = false
        focusFallback = false
    }

    /** The ids that contain [query] (case-insensitive, trimmed); everything for a blank query. */
    fun visibleModels(query: String): List<String> {
        val q = query.trim()
        return if (q.isEmpty()) _models.value else _models.value.filter { it.contains(q, ignoreCase = true) }
    }

    /** "Ander model…": the box becomes the text input, focused; [prefill] (the search text) goes in when it is not blank. */
    fun chooseOther(prefill: String? = null) {
        val typed = prefill?.trim()?.takeIf { it.isNotEmpty() }
        if (pickTarget == PickTarget.FALLBACK) {
            typed?.let { setFallback(it) }
            focusFallback = true
            _fallbackOther.value = true
            return
        }
        typed?.let { setModel(it) }
        focusFree = true
        _freeText.value = true
    }

    /** A list row was picked: the value of the row the list was opened from is set, the form stays dirty (Opslaan does the PUT). */
    fun pick(id: String) {
        if (pickTarget == PickTarget.FALLBACK) { _fallbackOther.value = false; setFallback(id); return }
        _freeText.value = false; _noModels.value = false; setModel(id)
    }

    /** "Geen" in the Reservemodel list: no backup (sent as null). */
    fun pickNone() { _fallbackOther.value = false; setFallback("") }

    /**
     * The Model box was tapped. Nothing happens while the key is asked first or a load runs; an empty Adres answers under Adres.
     * A loaded list opens at once; otherwise it loads in place ([ModelList.LOADING]) and [onReady] runs only on a 200 with at
     * least one id. A failure never calls it: the box becomes the text input and the error shows under its field.
     */
    fun openPicker(target: PickTarget = PickTarget.MODEL, onReady: () -> Unit) {
        if (keyFirst || _list.value == ModelList.LOADING) return
        pickTarget = target
        if (_url.value.isBlank()) { fail(FormError(Slot.ADDRESS, Msg.MODEL_URL_REQUIRED)); return }
        if (_list.value == ModelList.READY && _models.value.isNotEmpty()) { onReady(); return }
        loadModels(onReady)
    }

    private fun loadModels(onReady: () -> Unit) {
        loading?.cancel()
        _list.value = ModelList.LOADING
        val sentUrl = _url.value.trim()
        loading = scope.launch {
            try {
                // The key goes in this one body and is read here and nowhere else; blank = null (the stored key, same origin only).
                val ids = api.coachModels(CoachModelsInput(provider = "openai-compatible", baseUrl = sentUrl, apiKey = _key.value.ifEmpty { null })).models
                _models.value = ids
                if (ids.isEmpty()) {
                    _noModels.value = true
                    _freeText.value = true
                    _list.value = ModelList.FAILED
                } else {
                    _list.value = ModelList.READY
                    onReady()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: ApiException) {
                _models.value = emptyList()
                _list.value = ModelList.FAILED
                _freeText.value = true
                // A network failure or a 5xx may never have reached the server: the generic line, not `model.noModels` (R35).
                _noModels.value = listOf("INVALID_URL", "COACH_UNREACHABLE", "COACH_KEY_REJECTED", "INVALID_FORMAT", "SECRETS_KEY_MISSING").any { e.isCode(it) }
                when {
                    e.isCode("INVALID_URL") -> fail(addressError(Msg.INVALID_URL_MODEL))
                    e.isCode("COACH_UNREACHABLE") -> fail(addressError(Msg.COACH_UNREACHABLE))
                    e.isCode("COACH_KEY_REJECTED") -> fail(FormError(Slot.KEY, Msg.COACH_KEY_REJECTED))
                    // The same reading as the PUT: the key is asked again after an address change, otherwise it is the generic key error.
                    e.isCode("INVALID_FORMAT") -> fail(FormError(Slot.KEY, if (linked && opening?.apiKeySet == true && _key.value.isEmpty()) Msg.KEY_REQUIRED else Msg.NOT_SAVED))
                    e.isCode("SECRETS_KEY_MISSING") -> fail(FormError(Slot.TOP, Msg.SECRETS_MISSING))
                    e.isCode("ENV_MANAGED") -> { coach.connection.reload(); _leave.value = true }
                    e.isDemoReadOnly -> fail(FormError(Slot.TOP, Msg.DEMO_READ_ONLY))
                    else -> fail(FormError(Slot.TOP, if (e.kind == ApiException.Kind.NETWORK) Msg.NETWORK else Msg.SOMETHING_WRONG))
                }
            }
        }
    }

    /** R48.6.1: an address problem of the server answer. With Perplexity the Adres row is hidden, so it shows on the key row, worded for Perplexity. */
    private fun addressError(msg: Msg): FormError =
        if (_preset.value == ModelPreset.PERPLEXITY) FormError(Slot.KEY, Msg.COACH_UNREACHABLE_PERPLEXITY) else FormError(Slot.ADDRESS, msg)

    override fun preflight(): List<FormError>? {
        val found = mutableListOf<FormError>()
        if (_url.value.isBlank()) found += FormError(Slot.ADDRESS, Msg.MODEL_URL_REQUIRED)
        if (_model.value.isBlank()) found += FormError(Slot.MODEL, Msg.MODEL_REQUIRED)
        // ADR 0043 section 7: one empty, or out of 0..1000 / more than 4 decimals, is caught here; the server's 400 for it is never expected.
        when (CostText.parsePrices(_inPrice.value, _outPrice.value)) {
            PriceParse.Both -> found += FormError(Slot.PRICE, Msg.PRICE_BOTH)
            PriceParse.Invalid -> found += FormError(Slot.PRICE, Msg.PRICE_INVALID)
            is PriceParse.Ok -> {}
        }
        if (_preset.value == ModelPreset.PERPLEXITY && _key.value.isEmpty() && !keyKept) {
            // R48: Perplexity has no keyless use; no typed key and none to keep: ask, send nothing (also after another
            // kind's stored key, as on the web: the address is hidden, so "the address changed" would mean nothing).
            found += FormError(Slot.KEY, Msg.KEY_NEEDED)
        } else if (linked && opening?.apiKeySet == true && _key.value.isEmpty() && !sameOrigin(_url.value.trim(), opening.baseUrl)) {
            // R29.3: a changed address needs the key again; the server would answer 400 INVALID_FORMAT.
            found += FormError(Slot.KEY, Msg.KEY_REQUIRED)
        }

        return found.takeIf { it.isNotEmpty() }
    }

    override suspend fun attempt(): FormOutcome = try {
        val providerName = when (_preset.value) {
            ModelPreset.OTHER -> _name.value.trim().ifEmpty { null }
            ModelPreset.GEMINI -> ModelPreset.GEMINI.displayName
            ModelPreset.PERPLEXITY -> ModelPreset.PERPLEXITY.displayName
            ModelPreset.OLLAMA -> ollamaName
        }
        // Always sent (null when empty): what the form shows is what is stored (ADR 0043 C10). Preflight let only a valid pair through.
        val prices = CostText.parsePrices(_inPrice.value, _outPrice.value) as? PriceParse.Ok
            ?: run { fail(FormError(Slot.PRICE, Msg.PRICE_INVALID)); return FormOutcome.STAY }
        val saved = api.putCoachConnection(
            CoachConnectionInput(
                provider = "openai-compatible",
                baseUrl = _url.value.trim(),
                model = _model.value.trim(),
                providerName = providerName,
                apiKey = _key.value.ifEmpty { null },
                structuredOutput = linked && opening?.structuredOutput == true,
                fallbackModel = _fallback.value.trim().ifEmpty { null },
                inputUsdPerMillion = prices.input,
                outputUsdPerMillion = prices.output,
            ),
        )
        coach.modelSaved(saved)
        FormOutcome.SAVED
    } catch (e: ApiException) {
        when {
            e.isCode("INVALID_URL") -> { fail(addressError(Msg.INVALID_URL_MODEL)); FormOutcome.STAY }
            e.isCode("COACH_UNREACHABLE") -> { fail(addressError(Msg.COACH_UNREACHABLE)); FormOutcome.STAY }
            e.isCode("COACH_KEY_REJECTED") -> { fail(FormError(Slot.KEY, Msg.COACH_KEY_REJECTED)); FormOutcome.STAY }
            // 400 INVALID_FORMAT: a stored key that is to be kept no longer opens (or the address changed): the key is asked for again.
            e.isCode("INVALID_FORMAT") -> {
                fail(FormError(Slot.KEY, if (linked && opening?.apiKeySet == true && _key.value.isEmpty()) Msg.KEY_REQUIRED else Msg.NOT_SAVED))
                FormOutcome.STAY
            }
            e.isCode("SECRETS_KEY_MISSING") -> { fail(FormError(Slot.TOP, Msg.SECRETS_MISSING)); FormOutcome.STAY }
            e.isCode("ENV_MANAGED") -> { coach.connection.reload(); FormOutcome.LEAVE }
            else -> other(e)
        }
    }

    override fun clearSecrets() { _key.value = ""; refresh() }

    /** True while the list page is pushed over the form: the form page leaving then does not end the form (R34). */
    var picking: Boolean = false

    /** The form ends (Annuleren, back, saved): the key is dropped and a running load stops. */
    fun release() { clearSecrets(); scope.cancel() }
}

// ---------------------------------------------------------------------------------------------------------------------
// Account (ADR 0018) and the first-login password (ADR 0019 U9)
// ---------------------------------------------------------------------------------------------------------------------

const val MIN_PASSWORD_LENGTH = 12
const val MAX_PASSWORD_BYTES = 72

private fun bytes(s: String) = s.encodeToByteArray().size

/** Whole minutes to wait, rounded up, at least 1; 0 when the server gave no time. */
private fun minutesOf(seconds: Long?): Int = if (seconds == null) 0 else maxOf(1, ((seconds + 59) / 60).toInt())

/**
 * Wachtwoord wijzigen, and (with [initial]) the first-login "choose your own password" with the admin.password words.
 * The three fields are real passwords but still never kept: all are cleared after every request.
 */
class PasswordForm(scope: CoroutineScope, private val api: OpenCoachApi, val initial: Boolean, private val onChanged: () -> Unit) : BaseForm(scope) {
    private val _current = MutableStateFlow("")
    val current: StateFlow<String> get() = _current
    private val _new = MutableStateFlow("")
    val new: StateFlow<String> get() = _new
    private val _repeat = MutableStateFlow("")
    val repeat: StateFlow<String> get() = _repeat

    init { refresh() }

    private fun refresh() = publish(canSave = true, dirty = _current.value.isNotEmpty() || _new.value.isNotEmpty() || _repeat.value.isNotEmpty())

    fun setCurrent(v: String) { _current.value = v; edited(Slot.CURRENT, Slot.TOP); refresh() }
    fun setNew(v: String) { _new.value = v; edited(Slot.NEW, Slot.TOP); refresh() }
    fun setRepeat(v: String) { _repeat.value = v; edited(Slot.REPEAT, Slot.TOP); refresh() }

    private val wrong get() = if (initial) Msg.WRONG_INITIAL else Msg.WRONG_CURRENT

    /**
     * The code under the passwords (ADR 0049 sections 3.3 and 3.6): shown once the server asks. The forced first password ([initial], `mustChangePassword`)
     * asks no code, so that form never reads an answer about it and never shows the field.
     */
    val ask = CodeAsk()

    /** The last answer was about the second step: the attempt is given back, so the typed passwords stay for the retry. */
    private var givenBack = false

    override fun preflight(): List<FormError>? = when {
        _current.value.isEmpty() -> listOf(FormError(Slot.CURRENT, wrong))
        _new.value != _repeat.value -> listOf(FormError(Slot.REPEAT, Msg.MISMATCH))
        _new.value.length < MIN_PASSWORD_LENGTH -> listOf(FormError(Slot.NEW, Msg.TOO_SHORT))
        bytes(_new.value) > MAX_PASSWORD_BYTES -> listOf(FormError(Slot.NEW, Msg.TOO_LONG))
        !initial && ask.blocksSend() -> emptyList()
        else -> null
    }

    override suspend fun attempt(): FormOutcome = try {
        givenBack = false
        api.changePassword(_current.value, _new.value, if (initial) null else ask.payload())
        ask.reset()
        onChanged()
        FormOutcome.SAVED
    } catch (e: ApiException) {
        if (!initial && ask.answered(e)) {
            givenBack = true
        } else fail(
            when {
                e.isCode("INVALID_CREDENTIALS") -> FormError(Slot.CURRENT, wrong)
                e.isCode("PASSWORD_UNCHANGED") -> FormError(Slot.NEW, Msg.UNCHANGED)
                e.isCode("PASSWORD_TOO_SHORT") -> FormError(Slot.NEW, Msg.TOO_SHORT)
                e.isCode("PASSWORD_TOO_LONG") -> FormError(Slot.NEW, Msg.TOO_LONG)
                e.status == 429 || e.isCode("TOO_MANY_ATTEMPTS") -> FormError(Slot.TOP, Msg.TOO_MANY, minutesOf(e.retryAfterSeconds))
                e.isDemoReadOnly -> FormError(Slot.TOP, Msg.DEMO_READ_ONLY)
                e.isCode("ORIGIN_NOT_ALLOWED") || e.isCode("INVALID_LOGIN") -> FormError(Slot.TOP, Msg.REFUSED)
                e.kind == ApiException.Kind.NETWORK || e.status == 502 -> FormError(Slot.TOP, Msg.NETWORK)
                else -> FormError(Slot.TOP, Msg.SOMETHING_WRONG)
            },
        )
        FormOutcome.STAY
    }

    override fun clearSecrets() {
        ask.spent()
        // Given back by the second step: the person only adds the code, the three passwords stay.
        if (givenBack) { givenBack = false; return }
        _current.value = ""; _new.value = ""; _repeat.value = ""; refresh()
    }
}

// ---------------------------------------------------------------------------------------------------------------------
// Gebruikers (ADMIN, ADR 0019)
// ---------------------------------------------------------------------------------------------------------------------

/** The one result line of the users pages: a user was added or reset (footnote), or an action was refused (`err.*`). */
data class AdminNote(val kind: Kind, val name: String? = null, val code: String? = null) {
    enum class Kind { ADDED, RESET, ERROR }
}

class AdminStore(private val scope: CoroutineScope, private val api: OpenCoachApi) {
    val users: Loader<List<AdminUser>> = Loader(scope) { api.adminUsers() }
    val setup: Loader<AdminSetup> = Loader(scope) { api.adminSetup() }
    /** The Veiligheid page (ADR 0046 section 5); read only. */
    val security: Loader<AdminSecurity> = Loader(scope) { api.adminSecurity() }
    private val _note = MutableStateFlow<AdminNote?>(null)
    val note: StateFlow<AdminNote?> = _note.asStateFlow()
    private val _busy = MutableStateFlow(false)
    val busy: StateFlow<Boolean> = _busy.asStateFlow()

    fun note(n: AdminNote?) { _note.value = n }

    private fun run(block: suspend () -> Unit, onDone: () -> Unit = {}) {
        if (_busy.value) return
        _busy.value = true
        _note.value = null
        scope.launch {
            try {
                block()
                users.reload()
                onDone()
            } catch (e: CancellationException) {
                throw e
            } catch (e: ApiException) {
                _note.value = AdminNote(AdminNote.Kind.ERROR, code = e.code ?: if (e.kind == ApiException.Kind.NETWORK) "NETWORK" else "UNKNOWN")
                if (e.isCode("USER_NOT_FOUND")) users.reload()
            } finally {
                _busy.value = false
            }
        }
    }

    /** "Inschakelen" commits at once; "Uitschakelen" comes here after the confirm. */
    fun setDisabled(id: Long, disabled: Boolean) = run({ api.setUserDisabled(id, disabled) })

    /** "Tweede stap uitzetten", after the confirm (ADR 0049 section 3.6); the list is read again, so the badge goes. */
    fun resetSecondFactor(id: Long) = run({ api.resetUserSecondFactor(id) })

    /** "Verwijderen", after the confirm; [onDone] pops the user page. */
    fun delete(id: Long, onDone: () -> Unit) = run({ api.deleteUser(id) }, onDone)
}

class UserAddForm(scope: CoroutineScope, private val api: OpenCoachApi, private val admin: AdminStore) : BaseForm(scope) {
    private val _username = MutableStateFlow("")
    val username: StateFlow<String> get() = _username
    private val _password = MutableStateFlow("")
    /** Someone else's start password: never kept, no content type (it must not reach the admin's own keychain). */
    val password: StateFlow<String> get() = _password
    private val _role = MutableStateFlow(UserRole.USER)
    val role: StateFlow<UserRole> = _role.asStateFlow()

    init { refresh() }

    private fun refresh() = publish(canSave = _password.value.isNotEmpty(), dirty = _username.value.isNotEmpty() || _password.value.isNotEmpty() || _role.value != UserRole.USER)

    fun setUsername(v: String) { _username.value = v; edited(Slot.USERNAME, Slot.TOP); refresh() }
    fun setPassword(v: String) { _password.value = v; edited(Slot.PASSWORD, Slot.TOP); refresh() }
    fun setRole(r: UserRole) { _role.value = r; refresh() }

    override fun preflight(): List<FormError>? =
        if (bytes(_password.value) > MAX_PASSWORD_BYTES) listOf(FormError(Slot.PASSWORD, Msg.TOO_LONG)) else null

    override suspend fun attempt(): FormOutcome = try {
        val created = api.createUser(_username.value.trim(), _password.value, _role.value)
        admin.note(AdminNote(AdminNote.Kind.ADDED, name = created.username))
        admin.users.reload()
        FormOutcome.SAVED
    } catch (e: ApiException) {
        fail(
            when {
                e.isCode("INVALID_USERNAME") -> FormError(Slot.USERNAME, Msg.INVALID_USERNAME)
                e.isCode("USERNAME_TAKEN") -> FormError(Slot.USERNAME, Msg.USERNAME_TAKEN)
                e.isCode("PASSWORD_TOO_SHORT") -> FormError(Slot.PASSWORD, Msg.TOO_SHORT)
                e.isCode("PASSWORD_TOO_LONG") -> FormError(Slot.PASSWORD, Msg.TOO_LONG)
                e.isCode("INVALID_USER") -> FormError(Slot.TOP, Msg.INVALID_USER)
                e.isDemoReadOnly -> FormError(Slot.TOP, Msg.DEMO_READ_ONLY)
                e.kind == ApiException.Kind.NETWORK || e.status == 502 -> FormError(Slot.TOP, Msg.NETWORK)
                else -> FormError(Slot.TOP, Msg.SOMETHING_WRONG)
            },
        )
        FormOutcome.STAY
    }

    override fun clearSecrets() { _password.value = ""; refresh() }
}

/** "Nieuw beginwachtwoord" for one user: the user is logged out everywhere and chooses their own at next login. */
class UserResetForm(scope: CoroutineScope, private val api: OpenCoachApi, private val admin: AdminStore, private val user: AdminUser) : BaseForm(scope) {
    private val _password = MutableStateFlow("")
    val password: StateFlow<String> get() = _password

    init { refresh() }

    private fun refresh() = publish(canSave = _password.value.isNotEmpty(), dirty = _password.value.isNotEmpty())

    fun setPassword(v: String) { _password.value = v; edited(Slot.PASSWORD, Slot.TOP); refresh() }

    override fun preflight(): List<FormError>? =
        if (bytes(_password.value) > MAX_PASSWORD_BYTES) listOf(FormError(Slot.PASSWORD, Msg.TOO_LONG)) else null

    override suspend fun attempt(): FormOutcome = try {
        api.resetUserPassword(user.id, _password.value)
        admin.note(AdminNote(AdminNote.Kind.RESET, name = user.username))
        admin.users.reload()
        FormOutcome.SAVED
    } catch (e: ApiException) {
        when {
            e.isCode("USER_NOT_FOUND") -> { admin.note(AdminNote(AdminNote.Kind.ERROR, code = "USER_NOT_FOUND")); admin.users.reload(); FormOutcome.LEAVE }
            e.isCode("PASSWORD_TOO_SHORT") -> { fail(FormError(Slot.PASSWORD, Msg.TOO_SHORT)); FormOutcome.STAY }
            e.isCode("PASSWORD_TOO_LONG") -> { fail(FormError(Slot.PASSWORD, Msg.TOO_LONG)); FormOutcome.STAY }
            e.isDemoReadOnly -> { fail(FormError(Slot.TOP, Msg.DEMO_READ_ONLY)); FormOutcome.STAY }
            e.kind == ApiException.Kind.NETWORK || e.status == 502 -> { fail(FormError(Slot.TOP, Msg.NETWORK)); FormOutcome.STAY }
            else -> { fail(FormError(Slot.TOP, Msg.SOMETHING_WRONG)); FormOutcome.STAY }
        }
    }

    override fun clearSecrets() { _password.value = ""; refresh() }
}

// ---------------------------------------------------------------------------------------------------------------------
// Vaste maaltijden (ADR 0022 F15.7c, F28.7): name, slot and days of one fixed meal, and its items: the amount of each (the nutrition scales
// from the values it had when the editor opened), and removing one unless it is the only one
// ---------------------------------------------------------------------------------------------------------------------

class FixedMealForm(scope: CoroutineScope, private val coach: CoachStore, private val opening: dev.opencoach.mobile.api.FixedMeal, private val lang: () -> dev.opencoach.mobile.i18n.Lang = { dev.opencoach.mobile.i18n.Lang.NL }) : BaseForm(scope) {
    /** One item of the editor: [opened] is what the item was when the editor opened (the base of every scaling), [text] the typed amount. */
    data class ItemRow(
        val key: Int, val opened: dev.opencoach.mobile.api.FixedMealItem, val text: String, val openText: String = text,
        /** ADR 0022 F34.6d: the coach filled this item's macros in this session: [opened] is the filled item (the base of every later scaling), Opslaan saves it, `food.entry.estimated` shows. */
        val filled: Boolean = false,
        /** F34.6d, F34.6f: the link is gone for this item in this editor session (filled, or an error that removes it). */
        val linkGone: Boolean = false,
        /** F34.6f: the last refusal under the item; [dev.opencoach.mobile.text.FixedMealItems.problemWords] words it (null there = nothing to say). */
        val problem: dev.opencoach.mobile.api.ApiException? = null,
        /** ADR 0042 row 22: the person picked a NOVA option for this item in this session ([opened] then holds `{group, USER}` or no nova). */
        val novaPicked: Boolean = false,
    ) {
        /** The group the control shows as chosen (1..4), null = Onbekend. */
        val nova: Int? get() = Nova.selected(opened.nova)
        val untouched: Boolean get() = text == openText
        val unit: dev.opencoach.mobile.api.FoodUnit get() = dev.opencoach.mobile.text.FixedMealItems.unitOf(opened)
        /** An untouched item is the amount it had (the text is rounded to one decimal: 0.33 reads 0,3 and must not scale the item). */
        val amount: Double? get() = if (untouched) opened.amount else dev.opencoach.mobile.text.FoodText.parseDecimal(text)
        val ok: Boolean get() = dev.opencoach.mobile.text.FixedMealItems.amountOk(amount, unit)
        /** The nutrition at the typed amount (unrounded; the save rounds to 0.1). */
        val shown: dev.opencoach.mobile.text.FoodText.Nutrition get() = dev.opencoach.mobile.text.FixedMealItems.shown(opened, if (ok) amount else null)
    }

    private val _items = MutableStateFlow(opening.items.mapIndexed { i, it -> ItemRow(i, it, dev.opencoach.mobile.text.FoodText.field(it.amount, lang())) })
    /** The items in order, with the typed amounts; an item removed here is gone from the list. */
    val items: StateFlow<List<ItemRow>> get() = _items

    fun setAmount(key: Int, text: String) {
        _items.value = _items.value.map { if (it.key == key) it.copy(text = text) else it }
        edited(Slot.TOP); refresh()
    }

    /**
     * ADR 0042 row 22: a pick of the NOVA control. A group sets `{group, USER}`, "Onbekend" (null) sets none; picking what is shown does nothing. It is stored in
     * [ItemRow.opened], the base of every later scaling, so an amount edit keeps it (N7). N18: picking the group the item opened with restores its
     * original `{group, source}` and is no change (not dirty, no USER).
     */
    fun setNova(key: Int, group: Int?) {
        val row = _items.value.firstOrNull { it.key == key } ?: return
        if (row.nova == group) return
        // A row's key is its index in `opening.items` (from `mapIndexed`), kept after a removal: the original is read by that index.
        val original = opening.items.getOrNull(key)?.nova
        val restore = group == Nova.selected(original)
        update(key) { it.copy(opened = it.opened.copy(nova = if (restore) original else Nova.picked(group)), novaPicked = !restore) }
        edited(Slot.TOP); refresh()
    }

    /** F28.7c: an item can go unless it is the only one (removing the meal is `fixedMeal.remove`). */
    fun canRemoveItems(): Boolean = _items.value.size > 1

    fun removeItem(key: Int) {
        if (!canRemoveItems()) return
        // F34.6e: a request for the removed item keeps the editor busy until its answer or timeout; the answer is then dropped (key check in [estimate]).
        _items.value = _items.value.filter { it.key != key }
        edited(Slot.TOP); refresh()
    }

    /** The item as Opslaan (and the estimate POST) sends it: an untouched item exactly as it was, a changed amount scaled from the opened values and rounded to 0.1. */
    private fun savedItem(r: ItemRow): dev.opencoach.mobile.api.FixedMealItem {
        val amount = r.amount
        val item = if (amount == null || r.untouched) r.opened else dev.opencoach.mobile.text.FixedMealItems.scaled(r.opened, amount)
        // ADR 0042: group and source travel together; a source this app does not know is never sent (N16).
        return item.copy(nova = Nova.sent(item.nova))
    }

    private fun savedItems(): List<dev.opencoach.mobile.api.FixedMealItem> = _items.value.map { savedItem(it) }

    private fun itemsDirty(): Boolean = _items.value.size != opening.items.size || _items.value.any { !it.untouched || it.filled || it.novaPicked }

    // ---- ADR 0022 F34.6: "Laat de coach schatten" under an item without protein, carbs or fat ----

    /** F34.6b: whether describing is available (coach on and a model linked; unknown = no, the link stays hidden). */
    val describing: DescribeProbe = coach.describeProbe()

    private val _busy = MutableStateFlow<Int?>(null)
    /** F34.6c: the key of the item whose request runs (one per editor); its link reads `estimate.working` and every link ignores taps. */
    val busy: StateFlow<Int?> get() = _busy

    /** F34.6e: where the screen moves focus: the item's `food.entry.estimated` line after a fill, its error line after an error that removes the link. */
    data class ItemFocus(val key: Int, val target: Target, /** The request's number: a repeated focus on the same target is a new one. */ val seq: Int = 0) {
        /** AMOUNT: a silent removal of the link (an older server, or a 200 that filled nothing) moves focus to the item's amount field, never to the page. */
        enum class Target { ESTIMATED, PROBLEM, AMOUNT }
    }
    private val _focus = MutableStateFlow<ItemFocus?>(null)
    val focus: StateFlow<ItemFocus?> get() = _focus

    private var ticket = 0

    /** The link of [row] shows: the item is eligible, describing is available, the link is on offer, the amount passes the local check and the meal is not being saved. */
    fun linkShown(row: ItemRow): Boolean =
        !row.linkGone && dev.opencoach.mobile.text.FixedMealItems.estimable(row.opened) && row.ok && !saving.value && describing.available()

    /** The editor closed, Opslaan started or the item went: an answer still to come is dropped. */
    fun cancelEstimate() { ticket++; _busy.value = null }

    private fun update(key: Int, change: (ItemRow) -> ItemRow) { _items.value = _items.value.map { if (it.key == key) change(it) else it } }

    /** One POST for [key]'s item as it reads now; nothing is stored. A tap while a request runs or when the link is not shown does nothing. */
    fun estimate(key: Int) {
        val row = _items.value.firstOrNull { it.key == key } ?: return
        if (_busy.value != null || !linkShown(row)) return
        val sent = savedItem(row)
        val sentText = row.text
        val mine = ++ticket
        _busy.value = key
        _focus.value = null
        update(key) { it.copy(problem = null) }
        scope.launch {
            try {
                // ADR 0041 V10, V11: the body never carries micros (the estimate does not touch them); `sent` keeps them for the fill and the save.
                // ADR 0042 row 18: nor the nova; the item keeps its own.
                val answer = coach.estimateItemMacros(sent.copy(micros = null, nova = null))
                if (mine != ticket || _items.value.none { it.key == key }) return@launch
                val filled = dev.opencoach.mobile.text.FixedMealItems.withFill(sent, answer)
                if (filled == null) {
                    update(key) { it.copy(linkGone = true) }
                    _focus.value = ItemFocus(key, ItemFocus.Target.AMOUNT, mine)
                } else {
                    update(key) { it.copy(opened = filled, openText = sentText, filled = true, linkGone = true, problem = null) }
                    _focus.value = ItemFocus(key, ItemFocus.Target.ESTIMATED, mine)
                    edited(Slot.TOP); refresh()
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: dev.opencoach.mobile.api.ApiException) {
                if (mine != ticket || _items.value.none { it.key == key }) return@launch
                val keeps = dev.opencoach.mobile.text.FixedMealItems.keepsLink(e)
                update(key) { it.copy(problem = e, linkGone = !keeps) }
                if (!keeps) _focus.value = ItemFocus(
                    key, if (dev.opencoach.mobile.text.FixedMealItems.problemWords(e, lang()) != null) ItemFocus.Target.PROBLEM else ItemFocus.Target.AMOUNT, mine,
                )
            } finally {
                if (mine == ticket) _busy.value = null
            }
        }
    }

    private val _name = MutableStateFlow(opening.name)
    val name: StateFlow<String> get() = _name
    private val _slot = MutableStateFlow(opening.slot)
    val slot: StateFlow<dev.opencoach.mobile.api.MealSlot> get() = _slot
    private val _days = MutableStateFlow(opening.weekdays.map { it.iso }.filter { it in 1..7 }.toSet())
    /** The ISO weekdays (1 = Monday) the meal is planned on. */
    val days: StateFlow<Set<Int>> get() = _days

    init { refresh() }

    private fun openingDays() = opening.weekdays.map { it.iso }.filter { it in 1..7 }.toSet()

    private fun refresh() = publish(
        canSave = _name.value.isNotBlank() && _days.value.isNotEmpty() && _slot.value != dev.opencoach.mobile.api.MealSlot.UNKNOWN && _items.value.all { it.ok },
        dirty = _name.value != opening.name || _slot.value != opening.slot || _days.value != openingDays() || itemsDirty(),
    )

    fun setName(v: String) { _name.value = v.take(dev.opencoach.mobile.text.FixedMealText.MAX_NAME); edited(Slot.TOP); refresh() }
    fun setSlot(v: dev.opencoach.mobile.api.MealSlot) { _slot.value = v; edited(Slot.TOP); refresh() }
    fun toggleDay(iso: Int) { _days.value = if (iso in _days.value) _days.value - iso else _days.value + iso; edited(Slot.TOP); refresh() }

    override suspend fun attempt(): FormOutcome {
        cancelEstimate()
        val updated = opening.copy(name = _name.value.trim(), slot = _slot.value, weekdays = _days.value.sorted().map { dev.opencoach.mobile.api.Weekday(it) }, items = savedItems())
        return if (coach.saveFixedMeal(updated)) FormOutcome.SAVED else { fail(FormError(Slot.TOP, Msg.NOT_SAVED)); FormOutcome.STAY }
    }

    override fun clearSecrets() = Unit
}
