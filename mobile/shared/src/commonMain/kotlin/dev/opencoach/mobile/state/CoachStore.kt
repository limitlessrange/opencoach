package dev.opencoach.mobile.state

import dev.opencoach.mobile.api.ActionStatus
import dev.opencoach.mobile.api.ApiException
import dev.opencoach.mobile.api.CoachAction
import dev.opencoach.mobile.api.ChatMessage
import dev.opencoach.mobile.api.ChatRole
import dev.opencoach.mobile.api.CoachProfile
import dev.opencoach.mobile.api.OpenCoachApi
import dev.opencoach.mobile.api.IntegrationsResponse
import dev.opencoach.mobile.api.PhotoInput
import dev.opencoach.mobile.api.Proposal
import dev.opencoach.mobile.format.instantEpochSeconds
import dev.opencoach.mobile.photo.NoPhotoPicker
import dev.opencoach.mobile.photo.PhotoAttachment
import dev.opencoach.mobile.photo.PhotoPicker
import dev.opencoach.mobile.photo.PhotoResult
import dev.opencoach.mobile.photo.PhotoSource
import dev.opencoach.mobile.scan.CameraAccess
import dev.opencoach.mobile.text.FoodText
import dev.opencoach.mobile.text.PlanText
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** The one-line result of the last Settings > Coach write (polite live line). */
enum class CoachNotice {
    ON_DONE, OFF_DONE, SAVED, FAILED, INVALID, WEIGHT_INVALID, MODEL_SAVED,

    /** ADR 0044 D12: a removal (a feed, Mealie, the model) was refused by a demo server: `demo.readOnly`. */
    DEMO_READ_ONLY,
}

/** The outcome of "Maak dit je vaste ..." for [slot]: `fixedMeal.made` when [ok], else `action.notSaved`. */
data class FixedMealResult(val slot: dev.opencoach.mobile.api.MealSlot, val ok: Boolean)

/**
 * Settings > Coach and > Koppelingen (ADR 0021 sections 5, 6, 9): the profile, the status of the integrations (never a
 * URL or a token; links and tokens are entered on the web, D44) and the opt-in. Turning the coach on or off commits at
 * once and sends the SAVED profile, not an unsaved form (week-coach.md section 10).
 */
class CoachStore(
    private val scope: CoroutineScope,
    private val api: OpenCoachApi,
    /** The app language code, stored on the profile with every PUT (R5). */
    private val language: () -> String,
    /** A profile write was answered: what the profile changes elsewhere (the Eten target, its history) is read again, hard. */
    private val onProfileChanged: () -> Unit = {},
) {
    val integrations: Loader<IntegrationsResponse> = Loader(scope) { api.integrations() }
    val profile: Loader<CoachProfile> = Loader(scope) { api.coachProfile() }
    /** R16: the user's own language model, read-only here (the key is entered on the web). */
    val connection: Loader<dev.opencoach.mobile.api.CoachConnection> = Loader(scope) { api.coachConnection() }
    /** R15.4: the first-time setup, shown as status rows. */
    val setup: Loader<dev.opencoach.mobile.api.SetupResponse> = Loader(scope) { api.setup() }
    val action = ActionStatus()

    /** The Taalmodel form while it is on screen (R34): the pushed model list reads and sets it from here. Never persisted. */
    val modelForm = MutableStateFlow<ModelForm?>(null)

    /** The app language, for the separator the price fields are prefilled with (ADR 0043 section 7). */
    internal fun appLang(): dev.opencoach.mobile.i18n.Lang = dev.opencoach.mobile.i18n.Lang.parse(language())

    /** A new Taalmodel form on a child of this store's scope (it outlives the page); an older one is released first (its key goes). */
    fun newModelForm(opening: dev.opencoach.mobile.api.CoachConnection?, ollamaName: String): ModelForm {
        modelForm.value?.release()
        return ModelForm(scope, api, this, opening, ollamaName).also { modelForm.value = it }
    }

    /** The form ends (the settings sheet closed, Annuleren): the key is dropped and the holder is empty. */
    fun releaseModelForm() {
        modelForm.value?.release()
        modelForm.value = null
    }

    private val _notice = MutableStateFlow<CoachNotice?>(null)
    val notice: StateFlow<CoachNotice?> = _notice.asStateFlow()

    fun reload() {
        integrations.reload()
        profile.reload()
        connection.reload()
        setup.reload()
    }

    /** The soft read of [reload] for a tab appearing or the foreground. */
    fun reloadIfStale() {
        integrations.reloadIfStale()
        profile.reloadIfStale()
        connection.reloadIfStale()
        setup.reloadIfStale()
    }

    private val _draft = MutableStateFlow<CoachProfile?>(null)
    /** The profile form's unsaved state (null = not editing). It lives here so the native toolbar (Annuleren, Opslaan) can reach it. */
    val draft: StateFlow<CoachProfile?> = _draft.asStateFlow()
    private val _dirty = MutableStateFlow(false)
    /** True while the form differs from the saved profile: the sheet may not be dragged away then (D21). */
    val dirty: StateFlow<Boolean> = _dirty.asStateFlow()

    private fun saved(): CoachProfile? = (profile.state.value as? LoadState.Data)?.value

    /** "Aanpassen": the form starts from the saved profile. */
    fun beginEdit() {
        _draft.value = saved()
        _dirty.value = false
        _weightInvalid.value = false
    }

    fun updateDraft(next: CoachProfile) {
        _draft.value = next
        _dirty.value = next != saved()
    }

    /** "Annuleren": the unsaved form is dropped. */
    fun endEdit() {
        _draft.value = null
        _dirty.value = false
        _weightInvalid.value = false
    }

    private val _weightInvalid = MutableStateFlow(false)
    /** The form's Streefgewicht text is not a number: saving says `profile.weightGoalInvalid` instead of clearing the goal. */
    val weightInvalid: StateFlow<Boolean> = _weightInvalid.asStateFlow()

    fun setWeightInvalid(invalid: Boolean) {
        _weightInvalid.value = invalid
    }

    /** True from the tap on Opslaan until the answer: a second tap is ignored (one PUT, one [onSaved]). */
    private val _saving = MutableStateFlow(false)
    val saving: StateFlow<Boolean> = _saving.asStateFlow()

    /** "Opslaan" of the native toolbar: validates and saves the draft; [onSaved] runs after a successful save. */
    fun saveDraft(onSaved: () -> Unit = {}) {
        val d = _draft.value ?: return
        save(d) { endEdit(); onDraftSaved?.invoke(); onSaved() }
    }

    /** #145: runs after the profile form's save, whoever pressed Opslaan (the page or the native bar). */
    var onDraftSaved: (() -> Unit)? = null

    private val _feedMax = MutableStateFlow(false)
    /** A 409 TOO_MANY_FEEDS came back: Koppelingen says `settings.calendarMax` even if the list it holds is shorter. */
    val feedMax: StateFlow<Boolean> = _feedMax.asStateFlow()

    fun setFeedMax(on: Boolean) {
        _feedMax.value = on
    }

    /** After any write of Koppelingen, the model or a setup step: the three readers that show it are read again. */
    fun settingsChanged() {
        integrations.reload()
        connection.reload()
        setup.reload()
    }

    /** A model link was saved: its answer is the new state; the Coach page says `model.saved` once. */
    fun modelSaved(saved: dev.opencoach.mobile.api.CoachConnection) {
        connection.set(saved)
        integrations.reload()
        setup.reload()
        _notice.value = CoachNotice.MODEL_SAVED
    }

    /** One removal (a feed, Mealie, the model): confirmed by the page first. A failure shows `action.notSaved`. */
    private fun remove(block: suspend () -> Unit) {
        scope.launch {
            if (action.run { block() } != null) {
                _feedMax.value = false
                settingsChanged()
            } else {
                if (action.error.value?.isDemoReadOnly == true) _notice.value = CoachNotice.DEMO_READ_ONLY else failed { remove(block) }
            }
        }
    }

    fun removeFeed(id: Long) = remove { api.removeCalendarFeed(id) }
    fun removeMealie() = remove { api.removeMealie() }
    fun removeModel() = remove { api.deleteCoachConnection() }

    /** "Niet meer tonen": the setup is dismissed on the server (204), then read again. */
    fun dismissSetup() {
        scope.launch { if (action.run { api.dismissSetup() } != null) setup.reload() }
    }

    fun clearNotice() {
        _notice.value = null
        _again.value = null
    }

    private val _again = MutableStateFlow<(() -> Unit)?>(null)

    /**
     * The write behind [CoachNotice.FAILED] once more (#329), for "Opnieuw" beside "Niet opgeslagen"; null = it cannot be repeated from the page, so
     * only the words stand there: the form (its Opslaan is on screen) and turning the coach ON (what goes along is agreed to in its own sheet).
     */
    val again: StateFlow<(() -> Unit)?> = _again.asStateFlow()

    private fun failed(again: (() -> Unit)?) {
        // The line goes with the tap, so a second tap finds nothing to repeat.
        _again.value = again?.let { write -> { clearNotice(); write() } }
        _notice.value = CoachNotice.FAILED
    }

    /** The toggle and the opt-in sheet's "Zet aan": PUT the saved profile with `enabled`. */
    fun setEnabled(on: Boolean, onDone: () -> Unit = {}) {
        if (_saving.value) return
        val saved = (profile.state.value as? LoadState.Data)?.value ?: return
        _saving.value = true
        scope.launch {
            val answer = try {
                action.run { api.putCoachProfile(saved.copy(enabled = on, language = language())) }
            } finally {
                _saving.value = false
            }
            if (answer != null) {
                profile.set(answer)
                onProfileChanged()
                integrations.reload()
                _notice.value = if (answer.enabled) CoachNotice.ON_DONE else CoachNotice.OFF_DONE
                // The opt-in sheet closes only now; on a failure it stays open and says so.
                onDone()
            } else {
                failed(if (on) null else ({ setEnabled(false) }))
            }
        }
    }

    // ---- fixed meals (ADR 0022 F15): every change is the whole profile PUT, the stored profile read fresh first ----

    private val _fixedMade = MutableStateFlow<FixedMealResult?>(null)
    /** The line under an Eten slot after "Maak dit je vaste ...": made, or not saved. Null = none. */
    val fixedMade: StateFlow<FixedMealResult?> = _fixedMade.asStateFlow()
    private val _fixedBusy = MutableStateFlow(false)
    val fixedBusy: StateFlow<Boolean> = _fixedBusy.asStateFlow()

    fun clearFixedMade() {
        _fixedMade.value = null
    }

    /** PUT the stored profile with [change] applied to its fixed meals; null when anything failed (nothing was changed). */
    suspend fun putFixedMeals(change: (List<dev.opencoach.mobile.api.FixedMeal>) -> List<dev.opencoach.mobile.api.FixedMeal>?): CoachProfile? {
        val current = try {
            api.coachProfile()
        } catch (e: CancellationException) {
            throw e
        } catch (_: ApiException) {
            return null
        }
        val meals = change(current.fixedMeals) ?: return null
        val answer = action.run { api.putCoachProfile(current.copy(fixedMeals = meals, language = language()), withFixedMeals = true) } ?: return null
        profile.set(answer)
        onProfileChanged()
        return answer
    }

    /** F15.7b: the slot's entries become one fixed meal (every day); everything else of the profile is kept. */
    fun makeFixedMeal(slot: dev.opencoach.mobile.api.MealSlot, entries: List<dev.opencoach.mobile.api.FoodEntry>, lang: dev.opencoach.mobile.i18n.Lang, onDone: () -> Unit = {}) {
        if (_fixedBusy.value) return
        val own = dev.opencoach.mobile.text.FixedMealText.makeable(entries) ?: run { _fixedMade.value = FixedMealResult(slot, false); return }
        val made = dev.opencoach.mobile.text.FixedMealText.fromEntries(slot, own, lang)
        _fixedBusy.value = true
        scope.launch {
            val answer = try {
                putFixedMeals { dev.opencoach.mobile.text.FixedMealText.withMeal(it, made) }
            } finally {
                _fixedBusy.value = false
            }
            _fixedMade.value = FixedMealResult(slot, answer != null)
            if (answer != null) onDone()
        }
    }

    /** The editor's save: the meal with [updated]'s id is replaced. */
    suspend fun saveFixedMeal(updated: dev.opencoach.mobile.api.FixedMeal): Boolean =
        putFixedMeals { dev.opencoach.mobile.text.FixedMealText.withEdited(it, updated) } != null

    /** ADR 0022 F34.2: one POST for one fixed-meal item; stores nothing (the editor's Opslaan is the profile PUT). */
    suspend fun estimateItemMacros(item: dev.opencoach.mobile.api.FixedMealItem): dev.opencoach.mobile.api.MacroEstimate =
        api.estimateItemMacros(item, language())

    /** F34.6b: whether describing is available (coach on and a model linked; unknown = no) and what reads it, as the Eten add flow's probe. */
    fun describeProbe(): DescribeProbe = DescribeProbe(
        available = {
            (profile.state.value as? LoadState.Data)?.value?.enabled == true &&
                (connection.state.value as? LoadState.Data)?.value?.provider?.let { it != "none" } == true
        },
        watch = listOf(profile.state, connection.state),
        // The soft read: nothing while a read is already running, nothing for fresh data; a profile that is there stays on the open page (it only refreshes).
        warm = { profile.reloadIfStale(); connection.reloadIfStale() },
    )

    /** "Vaste maaltijd verwijderen". */
    fun removeFixedMeal(id: String?) {
        scope.launch {
            if (putFixedMeals { list -> list.filter { it.id != id } } == null) failed { removeFixedMeal(id) }
        }
    }

    /** The form's "Opslaan": validated here first; the coach toggle stays what it was. Returns through [notice]. */
    fun save(form: CoachProfile, onSaved: () -> Unit = {}) {
        if (_saving.value) return
        val saved = (profile.state.value as? LoadState.Data)?.value ?: return
        val body = form.copy(enabled = saved.enabled, intakeDone = saved.intakeDone, language = language())
        if (_weightInvalid.value) {
            _notice.value = CoachNotice.WEIGHT_INVALID
            return
        }
        if (!PlanText.profileValid(body)) {
            _notice.value = CoachNotice.INVALID
            return
        }
        _saving.value = true
        scope.launch {
            val answer = try {
                action.run { api.putCoachProfile(body) }
            } finally {
                _saving.value = false
            }
            when {
                answer != null -> {
                    profile.set(answer)
                    onProfileChanged()
                    _notice.value = CoachNotice.SAVED
                    onSaved()
                }
                action.error.value?.code == "INVALID_PROFILE" -> _notice.value = CoachNotice.INVALID
                else -> failed(null)
            }
        }
    }
}

/** Why the chat has no working composer or no answer (week-coach.md section 8.2). */
enum class ChatProblem {
    FAILED, LIMIT, DISABLED, UNAVAILABLE, BUSY,
    /** ADR 0029: 400 PHOTO_INVALID; the turn was not stored, the text is back in the composer, the photo is gone. */
    PHOTO_INVALID,
    /** ADR 0029: 422 PHOTO_UNSUPPORTED (the model cannot read photos). */
    PHOTO_UNSUPPORTED,
}

/** Everything the chat screen shows. [pending] is a message of yours that the server has not stored (R8). */
data class ChatState(
    val messages: List<ChatMessage> = emptyList(),
    val hasMore: Boolean = false,
    val loaded: Boolean = false,
    val loadError: ApiException? = null,
    val typing: Boolean = false,
    /** R37: the coach is opening the intake. The screen shows the typing line, but the composer stays usable. */
    val opening: Boolean = false,
    val pending: String? = null,
    /** ADR 0029: the pending turn carries a photo (shown as the "foto" marker, never the image). */
    val pendingPhoto: Boolean = false,
    val problem: ChatProblem? = null,
    /** The local day a 429 arrived: the composer stays replaced until the next local day. */
    val limitDay: String? = null,
    /** Proposals that came with replies in this visit (the week's OPEN list does not hold them yet). */
    val proposals: Map<Long, Proposal> = emptyMap(),
    /** ADR 0025: cards whose accept or dismiss request is running. */
    val actionBusy: Set<Long> = emptySet(),
    /** ADR 0025: cards whose last request failed for a reason other than "closed" (the generic error line and the same retry). */
    val actionFailed: Set<Long> = emptySet(),
)

/**
 * Coach chat (ADR 0021 sections 5, 9; R5, R8): one rolling conversation. A turn that ends in 502, 503, 409, 429 or a
 * timeout stores nothing on the server (R8), so the app keeps your text as [ChatState.pending] and never adds it to
 * [ChatState.messages]; "Opnieuw" resends the same text. One turn at a time; the request waits up to 120 s.
 */
class ChatStore(
    private val scope: CoroutineScope,
    private val api: OpenCoachApi,
    private val today: () -> String,
    private val language: () -> String,
    /** The week store: a reply that brings proposals makes the week re-read, so Week and Vandaag show them too. */
    private val plan: PlanStore? = null,
    /** The client clock in epoch seconds; the R20.2 match compares it at send start with the server's `createdAt`. */
    private val nowEpoch: () -> Long = { kotlin.time.Clock.System.now().epochSeconds },
    /** ADR 0025 §5: what a DONE card's `refresh` names (`food`, `profile`, ...); the host re-reads the matching stores. */
    private val onRefresh: (String) -> Unit = {},
    /** ADR 0029: the camera and the photo library of the platform; none on the JVM. */
    val photos: PhotoPicker = NoPhotoPicker,
) {
    private val _state = MutableStateFlow(ChatState())
    val state: StateFlow<ChatState> = _state.asStateFlow()
    private var localId = -1L

    private val _photo = MutableStateFlow<PhotoAttachment?>(null)
    /** ADR 0029: the photo attached to the composer; dropped when the turn is sent. */
    val photo: StateFlow<PhotoAttachment?> = _photo.asStateFlow()
    /** The photo of the turn in flight or failed, kept in memory only so "Opnieuw" can send it again; never shown, never stored. */
    private var pendingPhoto: PhotoAttachment? = null

    /** Whether "Maak een foto" is offered: a camera that exists and is not refused (else only the library). */
    fun canTakePhoto(): Boolean = photos.cameraAvailable && photos.access() != CameraAccess.DENIED

    fun attachPhoto(source: PhotoSource) {
        if (_state.value.typing) return
        if (source == PhotoSource.CAMERA && !canTakePhoto()) return
        _photoPreparing.value = true
        photos.pick(source) { result ->
            _photoPreparing.value = false
            if (result is PhotoResult.Picked) {
                _photo.value = result.photo
                clearPhotoProblem()
            } else if (result == PhotoResult.Unreadable) {
                // The same words as a photo the server refuses; nothing was attached.
                _state.value = _state.value.copy(problem = ChatProblem.PHOTO_INVALID)
            }
        }
    }

    private val _photoPreparing = MutableStateFlow(false)
    /** A photo was asked for and is not in yet: the slot shows busy and "Stuur" waits. */
    val photoPreparing: StateFlow<Boolean> = _photoPreparing.asStateFlow()

    fun removePhoto() {
        _photo.value = null
        clearPhotoProblem()
    }

    private fun clearPhotoProblem() {
        val p = _state.value.problem
        if (p == ChatProblem.PHOTO_INVALID || p == ChatProblem.PHOTO_UNSUPPORTED) _state.value = _state.value.copy(problem = null)
    }

    private val _prefill = MutableStateFlow<String?>(null)
    /**
     * ADR 0026 section 4: a door ("Vraag de coach om dit aan te passen") asks for the composer to hold this text (nothing is sent). The
     * composer takes it once it is on screen ([takePrefill]); a screen without a composer drops it ([dropPrefill]).
     */
    val prefill: StateFlow<String?> = _prefill.asStateFlow()
    fun prefill(text: String) { _prefill.value = text.take(MAX_CHARS) }
    fun dropPrefill() { _prefill.value = null }
    /** The pending text, once; null when none. */
    fun takePrefill(): String? = _prefill.value.also { _prefill.value = null }

    /** ADR 0024 §4.2: the opening's model call was made once this session (whatever its outcome); a tab switch never repeats it. */
    private var openingCalled = false

    /**
     * ADR 0024 §4.2: the Coach tab was selected again. A conversation that is on screen is only read again (never an opening); a first
     * load that failed is tried again as [open]; a first load still in flight is left alone.
     */
    fun refresh() {
        val s = _state.value
        when {
            s.loaded -> scope.launch {
                try {
                    val page = api.coachMessages(null, PAGE)
                    _state.value = _state.value.copy(messages = merged(page.messages), hasMore = page.hasMore)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: ApiException) {
                    // The conversation on screen stays.
                }
            }
            s.loadError != null -> open()
            else -> Unit
        }
    }

    /** The latest 30 messages (GET /api/coach/messages). */
    fun open() {
        scope.launch {
            try {
                val page = api.coachMessages(null, PAGE)
                _state.value = _state.value.copy(messages = merged(page.messages), hasMore = page.hasMore, loaded = true, loadError = null)
                // The merged list: a check-in question that arrived meanwhile means the conversation is not empty.
                if (_state.value.messages.isEmpty()) openIntake()
            } catch (e: CancellationException) {
                throw e
            } catch (e: ApiException) {
                _state.value = _state.value.copy(loadError = e)
            }
        }
    }

    /**
     * R37.5: the conversation is empty. When the profile says the intake is not done and the coach is on with an available
     * model, the coach speaks first (once per [open]). Every failure is quiet: no problem, the intro and the composer stay.
     * Runs inside the load's coroutine; [ChatState.opening] shows the typing line without blocking [send].
     */
    private suspend fun openIntake() {
        if (_state.value.opening) return
        // The flag goes up before the awaits (a check-in asked in their gap is remembered, not run beside the intake).
        _state.value = _state.value.copy(opening = true)
        intakeTurn()
        // A check-in asked while this opening ran runs now (its flags are set the way openCheckin sets them).
        if (checkinPending) {
            checkinPending = false
            checkinRunning = true
            _state.value = _state.value.copy(opening = true)
            checkinTurn()
        }
    }

    /** The intake's checks and its model call; the caller has raised [ChatState.opening], this lowers it. */
    private suspend fun intakeTurn() {
        try {
            val profile = api.coachProfile()
            if (profile.intakeDone) return
            val status = api.integrations().coach
            if (!status.enabled || !status.available) return
            // At most one model call per session (ADR 0024 §4.2): a quiet failure is not retried on the next tab switch.
            if (openingCalled) return
            openingCalled = true
            val opened = api.openCoachChat(language()).reply ?: return
            val now = _state.value
            // The conversation was empty when it opened, so the greeting is the oldest message (a message sent meanwhile follows it).
            if (now.messages.none { it.id == opened.id }) _state.value = now.copy(messages = listOf(opened) + now.messages)
        } catch (e: CancellationException) {
            throw e
        } catch (_: ApiException) {
            // Quiet (R37.5): the person can still start.
        } finally {
            _state.value = _state.value.copy(opening = false)
        }
    }

    /**
     * The messages of a read page plus what this visit appended that the page does not have yet (a reply that arrived while the read
     * was in flight): positive ids above the page's newest. Temporary local messages (negative ids) are the server's now.
     */
    private fun merged(page: List<ChatMessage>): List<ChatMessage> {
        val newest = page.maxOfOrNull { it.id } ?: 0L
        return page + _state.value.messages.filter { it.id > newest }
    }

    /** A check-in was asked while an opening ran: it runs when that opening has finished (once, however often it was asked). */
    private var checkinPending = false
    private var checkinRunning = false

    /**
     * ADR 0025 ruling A10: "Vertel het de coach" on Vandaag. The coach asks today's open check-in questions in the conversation
     * (`intent: CHECKIN`), once per call and whatever the conversation holds; independent of the once-per-session intake flag. The
     * typing line shows ([ChatState.opening]); the reply is appended; `reply: null` (nothing open) and every failure are quiet.
     * A second tap while a check-in turn runs is ignored; asked while the intake opening runs, it is remembered and runs when that has finished.
     */
    fun openCheckin() {
        if (checkinRunning) return
        if (_state.value.opening) {
            checkinPending = true
            return
        }
        checkinRunning = true
        _state.value = _state.value.copy(opening = true)
        scope.launch { checkinTurn() }
    }

    /** The check-in turn; the caller has raised [checkinRunning] and [ChatState.opening], this lowers both. */
    private suspend fun checkinTurn() {
        try {
            if (!_state.value.loaded) {
                val page = api.coachMessages(null, PAGE)
                _state.value = _state.value.copy(messages = merged(page.messages), hasMore = page.hasMore, loaded = true, loadError = null)
            }
            val opened = api.openCoachCheckin(language()).reply ?: return
            val now = _state.value
            if (now.messages.none { it.id == opened.id }) _state.value = now.copy(messages = now.messages + opened)
        } catch (e: CancellationException) {
            throw e
        } catch (_: ApiException) {
            // Quiet: the conversation and the composer stay as they were.
        } finally {
            checkinRunning = false
            _state.value = _state.value.copy(opening = false)
        }
    }

    /** "Eerdere berichten": 30 older ones in front of the list. */
    fun loadEarlier() {
        val before = _state.value.messages.firstOrNull { it.id > 0 }?.id ?: return
        scope.launch {
            try {
                val page = api.coachMessages(before, PAGE)
                _state.value = _state.value.copy(messages = page.messages + _state.value.messages, hasMore = page.hasMore)
            } catch (e: CancellationException) {
                throw e
            } catch (_: ApiException) {
                // The button stays; the next tap tries again.
            }
        }
    }

    /** True while a 429 of today holds the composer (the next local day lifts it). */
    fun limitActive(): Boolean = _state.value.problem == ChatProblem.LIMIT && _state.value.limitDay == today()

    /** Sends [text] with the attached photo, if any (ADR 0029: a photo alone is a turn); the photo leaves the composer at once. */
    fun send(text: String) = dispatch(text.trim(), _photo.value)

    private fun dispatch(clean: String, photo: PhotoAttachment?) {
        val s = _state.value
        if ((clean.isEmpty() && photo == null) || clean.length > MAX_CHARS || s.typing || limitActive() || _photoPreparing.value) return
        _photo.value = null
        pendingPhoto = photo
        _state.value = s.copy(typing = true, pending = clean, pendingPhoto = photo != null, problem = null)
        val sentAt = nowEpoch()
        scope.launch {
            try {
                val answer = api.postCoachMessage(clean, language(), photo?.let { PhotoInput(it.mimeType, it.data) })
                val sent = ChatMessage(localId--, ChatRole.USER, clean, photo = photo != null)
                pendingPhoto = null
                val now = _state.value
                _state.value = now.copy(
                    messages = now.messages + sent + answer.reply,
                    typing = false,
                    pending = null,
                    pendingPhoto = false,
                    proposals = now.proposals + answer.proposals.associateBy { it.id },
                )
                if (answer.proposals.isNotEmpty()) plan?.thisWeek?.reload()
            } catch (e: CancellationException) {
                throw e
            } catch (e: ApiException) {
                // R20.2: a timeout or network failure may still have been stored by the server: read the messages before
                // offering "Opnieuw", and drop the temporary message when the server has the turn.
                // R24.7: a 504 or any 5xx without a ProblemDetail code (a proxy giving up) is treated the same way.
                val unknownOutcome = e.status == null || (e.status in 500..599 && e.code == null)
                if (unknownOutcome && storedOnServer(clean, sentAt, photo != null)) { pendingPhoto = null; return@launch }
                val now = _state.value
                // ADR 0029: a photo the server refuses stores nothing; the text goes back to the composer and the photo is gone.
                val photoProblem = when (e.code) {
                    "PHOTO_INVALID" -> ChatProblem.PHOTO_INVALID
                    "PHOTO_UNSUPPORTED" -> ChatProblem.PHOTO_UNSUPPORTED
                    else -> null
                }
                if (photoProblem != null) {
                    pendingPhoto = null
                    if (clean.isNotEmpty()) _prefill.value = clean
                    _state.value = now.copy(typing = false, pending = null, pendingPhoto = false, problem = photoProblem)
                    return@launch
                }
                _state.value = when {
                    e.status == 429 -> now.copy(typing = false, problem = ChatProblem.LIMIT, limitDay = today())
                    e.status == 409 && e.code == "COACH_DISABLED" -> now.copy(typing = false, pending = null, pendingPhoto = false, problem = ChatProblem.DISABLED)
                    // R39.4: the model and its backup were busy or too slow: the text stays and "Opnieuw" sends it again.
                    e.status == 503 && e.code == "MODEL_BUSY" -> now.copy(typing = false, problem = ChatProblem.BUSY)
                    e.status == 503 -> now.copy(typing = false, pending = null, pendingPhoto = false, problem = ChatProblem.UNAVAILABLE)
                    else -> now.copy(typing = false, problem = ChatProblem.FAILED)
                }
            }
        }
    }

    /**
     * True (and the transcript replaced by the server's) when the latest USER message on the server is this text and is
     * newer than anything known before the send: the turn was stored although the answer never arrived.
     */
    private suspend fun storedOnServer(text: String, sentAt: Long, withPhoto: Boolean = false): Boolean = try {
        val page = api.coachMessages(null, PAGE)
        val latest = page.messages.lastOrNull { it.role == ChatRole.USER }
        // Same text and stored after the send started (5 s of clock skew allowed): an older "Ja" is not this turn.
        // A photo turn is stored as "[foto] <text>" with `photo` true (ADR 0029 section 5).
        val created = instantEpochSeconds(latest?.createdAt)
        val same = latest != null && latest.photo == withPhoto && (if (withPhoto) FoodText.withoutPhotoMarker(latest.text) else latest.text.trim()) == text
        if (latest != null && same && created != null && created >= sentAt - SKEW_SECONDS) {
            _state.value = _state.value.copy(messages = page.messages, hasMore = page.hasMore, typing = false, pending = null, pendingPhoto = false, problem = null)
            true
        } else false
    } catch (e: CancellationException) {
        throw e
    } catch (_: ApiException) {
        false
    }

    /** ADR 0025: "Toevoegen" / "Opslaan" on a card. Runs once per card at a time; after DONE the card's `refresh` is re-read. */
    fun acceptAction(id: Long) = decide(id, accept = true)

    /** ADR 0025: "Niet nu" on a card. */
    fun dismissAction(id: Long) = decide(id, accept = false)

    private fun decide(id: Long, accept: Boolean) {
        val s = _state.value
        if (id in s.actionBusy) return
        // A card that is not OPEN here has no buttons; a stale second call changes nothing.
        if (s.messages.flatMap { it.actions }.firstOrNull { it.id == id }?.status != ActionStatus.OPEN) return
        _state.value = s.copy(actionBusy = s.actionBusy + id, actionFailed = s.actionFailed - id)
        scope.launch {
            try {
                val card = (if (accept) api.acceptAction(id) else api.dismissAction(id)).action
                _state.value = _state.value.let { it.copy(messages = it.messages.withAction(card), actionBusy = it.actionBusy - id) }
                if (accept && card.status == ActionStatus.DONE) card.refresh.distinct().forEach(onRefresh)
            } catch (e: CancellationException) {
                throw e
            } catch (e: ApiException) {
                // 409 ACTION_CLOSED (decided elsewhere) and 422 ACTION_INVALID (the card became FAILED on the server): the server's card is the truth.
                if (e.status == 409 || e.status == 422 || e.status == 404) {
                    reread(id)
                } else {
                    _state.value = _state.value.let { it.copy(actionBusy = it.actionBusy - id, actionFailed = it.actionFailed + id) }
                }
            }
        }
    }

    private suspend fun reread(id: Long) {
        try {
            val page = api.coachMessages(null, PAGE)
            _state.value = _state.value.copy(messages = page.messages, hasMore = page.hasMore, actionBusy = _state.value.actionBusy - id)
        } catch (e: CancellationException) {
            throw e
        } catch (_: ApiException) {
            _state.value = _state.value.let { it.copy(actionBusy = it.actionBusy - id, actionFailed = it.actionFailed + id) }
        }
    }

    private fun List<ChatMessage>.withAction(card: CoachAction): List<ChatMessage> =
        map { m -> if (m.actions.any { it.id == card.id }) m.copy(actions = m.actions.map { if (it.id == card.id) card else it }) else m }

    /** "Opnieuw": the same text again. */
    fun retry() {
        _state.value.pending?.let { dispatch(it, pendingPhoto) }
    }

    /** The coach was turned on elsewhere (the opt-in): the off state goes away. */
    fun clearDisabled() {
        if (_state.value.problem == ChatProblem.DISABLED) _state.value = _state.value.copy(problem = null)
    }

    companion object {
        const val PAGE = 30
        const val MAX_CHARS = 2000
        const val SKEW_SECONDS = 5L
    }
}
