package dev.opencoach.mobile.state

import dev.opencoach.mobile.api.AccentChoice
import dev.opencoach.mobile.api.ApiException
import dev.opencoach.mobile.api.ColourMode
import dev.opencoach.mobile.api.DisplayView
import dev.opencoach.mobile.api.EnergyConsentView
import dev.opencoach.mobile.api.EnergyLimit
import dev.opencoach.mobile.api.EnergySettingsView
import dev.opencoach.mobile.api.OpenCoachApi
import dev.opencoach.mobile.api.StartScreen
import dev.opencoach.mobile.settings.ShellMemory
import dev.opencoach.mobile.settings.ThemeCache
import dev.opencoach.mobile.text.EnergyText
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

// ADR 0034 sections 1, 2 and 9 (batch E11a, native parity with the web's E8a): the display (large text, the start screen), the consent and
// medication steps behind "Energie aan", Instellingen › Energie (the limit, the medication answer, the wipe). The Energie screen itself
// (curve, log, check, insights) is E11b.

/**
 * `GET /api/display` and its writes (ADR 0034 section 1.3 and 1.5). The app has no cookie (D11): it reads this after the session is accepted
 * and on every foreground. A non-200 from the server (an older one: 404) is "normal text, start on Vandaag"; a lost connection keeps the last
 * answer, so large text does not flicker off on a bad network.
 */
class DisplayStore(
    private val scope: CoroutineScope, private val api: OpenCoachApi, private val cache: ThemeCache? = null, private val memory: ShellMemory? = null,
) {
    /** The app starts on Energie by the last answers (ADR 0033 E65): the first frame has Energie first in the bar and selected. */
    private val startedOnEnergy = memory?.startsOnEnergy ?: false

    /** Before the first answer the theme is the cached one (ADR 0034 section 17), so a cold start does not flash the default. */
    private val initial = DisplayView(
        colourMode = cache?.mode() ?: ColourMode.SYSTEM, accent = cache?.accent() ?: AccentChoice.VOLT,
        startScreen = if (startedOnEnergy) StartScreen.ENERGY else StartScreen.TODAY,
        storedStartScreen = if (startedOnEnergy) StartScreen.ENERGY else StartScreen.TODAY,
    )
    private val _view = MutableStateFlow(initial)
    /** What the app draws: the last answer, the defaults before the first one. */
    val view: StateFlow<DisplayView> = _view.asStateFlow()

    private val _failed = MutableStateFlow(false)
    /** The last write did not save (`display.failed`); the control is back on the stored value. Cleared by the next write. */
    val failed: StateFlow<Boolean> = _failed.asStateFlow()

    private val _launchTab = MutableStateFlow(if (startedOnEnergy) "energy" else null)
    /**
     * `"energy"` once: at once when the last answers of an earlier start said so (E65), else when the FIRST answer of this login says the effective
     * start screen is Energie (section 1.3: "the tab selected at launch and after login"); the shell takes it with [takeLaunchTab] and selects the
     * tab unless the person already chose one. Never again for the life of these stores, so changing the setting later does not move the person.
     */
    val launchTab: StateFlow<String?> = _launchTab.asStateFlow()
    private var launchDecided = startedOnEnergy

    private var seq = 0L
    private var lastApplied = 0L
    private var writing = 0
    private var saved = initial

    /** Reads `GET /api/display`. A read that leaves while a write runs is not applied (the write's answer is newer). */
    fun read() {
        val n = ++seq
        scope.launch {
            val answer: DisplayView? = try {
                api.display()
            } catch (e: CancellationException) {
                throw e
            } catch (e: ApiException) {
                // Only a 404 (an old server without the endpoint) means "normal text, no Energie, default theme". Every other failure
                // (no network, 401, 500) keeps what was known and the cached theme: a bad answer must not flip a Dark/Flare person to the defaults.
                if (e.status == 404) DisplayView() else return@launch
            }
            if (n <= lastApplied || writing > 0 || answer == null) return@launch
            lastApplied = n
            apply(answer)
            decideLaunch(answer)
        }
    }

    private fun apply(v: DisplayView) {
        saved = v
        _view.value = v
        cache?.remember(v.effectiveMode, v.effectiveAccent)
        memory?.rememberStart(v.startsOnEnergy)
    }

    private fun decideLaunch(v: DisplayView) {
        if (launchDecided) return
        launchDecided = true
        if (v.startsOnEnergy) _launchTab.value = "energy"
    }

    /** The shell has selected the launch tab (or the person chose another one first): it is not offered again. */
    fun takeLaunchTab() {
        _launchTab.value = null
    }

    /** "Grote letters en veel contrast": the page shows the new value at once (it is its own preview); a failed save gives it back. */
    fun setLargeText(on: Boolean) = write(optimistic = { it.copy(largeText = on) }) { api.putDisplay(largeText = on) }

    /** "Beginscherm" (Weergave) and "Begin de app met Energie" (Functies): `PUT /api/display {startScreen}`. */
    fun setStartScreen(start: StartScreen) = write(optimistic = { it.copy(startScreen = start, storedStartScreen = start) }) { api.putDisplay(startScreen = start) }

    /** "Licht of donker" (Weergave): `PUT /api/display {colourMode}` only; the page, and every screen, draws it at once; a failed save gives it back. */
    fun setColourMode(mode: ColourMode) = write(optimistic = { it.copy(colourMode = mode) }) { api.putDisplay(colourMode = mode) }

    /** "Kleur" (Weergave): `PUT /api/display {accent}` only; as [setColourMode]. */
    fun setAccent(accent: AccentChoice) = write(optimistic = { it.copy(accent = accent) }) { api.putDisplay(accent = accent) }

    private fun write(optimistic: (DisplayView) -> DisplayView, send: suspend () -> DisplayView) {
        _failed.value = false
        writing++
        val n = ++seq
        _view.value = optimistic(_view.value)
        scope.launch {
            try {
                val v = send()
                lastApplied = maxOf(lastApplied, n)
                apply(v)
            } catch (e: CancellationException) {
                throw e
            } catch (_: ApiException) {
                _view.value = saved
                _failed.value = true
            } finally {
                writing--
            }
        }
    }

    /** The page is left: its failed line goes. */
    fun clearFailed() {
        _failed.value = false
    }
}

/** The step of the sheet behind "Energie aan" (design section 5): the consent texts, then the medication question. */
sealed interface EnergyFlow {
    /** `changed`: the terms changed under the person (`CONSENT_VERSION_MISMATCH`); `failed`: the POST did not save; `busy`: it is running. */
    data class Consent(val changed: Boolean = false, val failed: Boolean = false, val busy: Boolean = false) : EnergyFlow

    /** `unsure`: "Weet ik niet" was saved (null) and the note and "Verder" show; `failed`: the PUT did not save; `busy`: it is running. */
    data class Medication(val unsure: Boolean = false, val failed: Boolean = false, val busy: Boolean = false) : EnergyFlow
}

/** The wipe's two steps (ADR 0034 section 2.3): `CONFIRM` is the second, explicit one; `failed` keeps the confirm on screen. */
data class WipeState(val step: Step = Step.IDLE, val failed: Boolean = false, /** ADR 0044 D12: with [failed], a demo server refused it (`demo.readOnly`). */ val refused: Boolean = false) {
    enum class Step { IDLE, CONFIRM, BUSY, DONE }
}

/** Which control of Instellingen › Energie did not save (`energy.check.failed` under it). */
enum class EnergySection { LIMIT, MEDICATION, QUESTIONS, EXERCISES }

/**
 * Consent, medication, the limit and the wipe. The switch itself belongs to [FunctionsStore]: [requestOn] decides between the sheet and the
 * switch, [finish] ends the sheet with `PUT /api/functions/energy {on: true}`.
 */
class EnergyStore(
    private val scope: CoroutineScope,
    private val api: OpenCoachApi,
    private val functions: FunctionsStore,
    private val display: DisplayStore,
    private val debounceMs: Long = 600L,
) {
    val consent: Loader<EnergyConsentView> = Loader(scope) { api.energyConsent() }
    val settings: Loader<EnergySettingsView> = Loader(scope) { api.energySettings() }

    private val _flow = MutableStateFlow<EnergyFlow?>(null)
    /** The step on screen; null = no sheet. A pushed page follows it: it opens when this turns non-null and closes when it turns null. */
    val flow: StateFlow<EnergyFlow?> = _flow.asStateFlow()

    // ---- "Energie aan": the sheet first ----

    /** A tap on "on" for Energie: with the current consent stored the switch turns on at once, else the consent sheet opens first (section 1.1). */
    fun requestOn() {
        if (functions.known.value?.energy?.consentCurrent == true) functions.set(FunctionKey.ENERGY, true) else openConsent()
    }

    /** The consent sheet opens (a tap on "on", or a refused switch, `409 ENERGY_CONSENT_REQUIRED`): its version is read first. */
    fun openConsent() {
        // B3: an earlier consent (OUTDATED) says the terms changed from the first moment; the sheet's own consent read can add it
        _flow.value = EnergyFlow.Consent(changed = EnergyText.termsChanged(functions.known.value?.energy?.consent, null))
        consent.reload()
    }

    /** The JVM snapshots start in the medication step (or after "Weet ik niet"); nothing else calls it. */
    fun forSnapshotMedication(unsure: Boolean = false) {
        _flow.value = EnergyFlow.Medication(unsure = unsure)
    }

    /** The JVM snapshots start in the consent step after the terms changed; nothing else calls it. */
    fun forSnapshotChanged() {
        _flow.value = EnergyFlow.Consent(changed = true)
    }

    /** "Niet nu", the back gesture and leaving the page: the sheet closes, the switch stays off, nothing was changed. */
    fun dismiss() {
        _flow.value = null
    }

    /** "Ik ga akkoord": `POST /api/energy/consent {version}`, then the medication question in the same sheet. */
    fun agree() {
        val f = _flow.value as? EnergyFlow.Consent ?: return
        if (f.busy) return
        _flow.value = f.copy(busy = true, failed = false)
        scope.launch {
            try {
                // The version this app was built for, never the server's (ADR 0035 section 4.1, B7): the text on screen is this app's own, so the
                // person must never accept a newer text they were not shown. A newer server answers 400 CONSENT_VERSION_MISMATCH.
                consent.set(api.postEnergyConsent(EnergyText.CONSENT_VERSION))
                _flow.value = EnergyFlow.Medication()
                // The stored consent is current now: the switch's own `consent` says so, and a second tap needs no sheet.
                functions.view.reload()
            } catch (e: CancellationException) {
                throw e
            } catch (e: ApiException) {
                if (e.kind == ApiException.Kind.HTTP && e.code == "CONSENT_VERSION_MISMATCH") {
                    // The server's text is newer than this app (B7): the sheet says `energy.consent.changed`. The app has no update prompt to point
                    // to (none exists; reported to the lead), so it shows only the words. The next agree posts the same built-in version again.
                    consent.reload()
                    _flow.value = EnergyFlow.Consent(changed = true)
                } else {
                    _flow.value = f.copy(busy = false, failed = true)
                }
            }
        }
    }

    /** "Ja" / "Nee" (the answer ends the sheet) and "Weet ik niet" (null: the note and "Verder" show). Saves `PUT /api/energy/settings`. */
    fun answerMedication(answer: Boolean?) {
        val f = _flow.value as? EnergyFlow.Medication ?: return
        if (f.busy) return
        _flow.value = f.copy(busy = true, failed = false)
        scope.launch {
            try {
                val s = if (answer == null) api.putEnergySettings(clearMedication = true) else api.putEnergySettings(medication = answer)
                settings.set(s)
                if (answer == null) _flow.value = EnergyFlow.Medication(unsure = true) else finish()
            } catch (e: CancellationException) {
                throw e
            } catch (_: ApiException) {
                _flow.value = EnergyFlow.Medication(unsure = f.unsure, failed = true)
            }
        }
    }

    /** "Verder" after "Weet ik niet". */
    fun continueAfterUnsure() {
        if ((_flow.value as? EnergyFlow.Medication)?.unsure == true) finish()
    }

    /** The sheet ends: it closes and the switch turns on (`PUT /api/functions/energy {on: true}`); the start row and the tab follow its answer. */
    private fun finish() {
        // The sheet stays (busy) until the PUT answered: a 409 `ENERGY_CONSENT_REQUIRED` turns it into the consent step, with no moment of "no sheet".
        val f = _flow.value as? EnergyFlow.Medication ?: EnergyFlow.Medication()
        _flow.value = f.copy(busy = true, failed = false)
        functions.set(FunctionKey.ENERGY, true) { r -> if (r != FunctionsResult.ConsentRequired) _flow.value = null }
    }

    // ---- Instellingen › Energie ----

    private val _edge = MutableStateFlow(false)
    /** The limit was tapped at 5 or 60: the sub line says `energy.limit.edge`. */
    val edge: StateFlow<Boolean> = _edge.asStateFlow()
    private val _failed = MutableStateFlow<EnergySection?>(null)
    val failed: StateFlow<EnergySection?> = _failed.asStateFlow()
    private var limitJob: Job? = null
    private var confirmedLimit: Int? = null
    private var limitUnsaved = false

    /** The page appears: the limit and the medication answer, the consent date, and the switches (a page of an off function says so). */
    fun reloadIfStale() {
        settings.reloadIfStale()
        consent.reloadIfStale()
    }

    private fun current(): EnergySettingsView? = (settings.state.value as? LoadState.Data)?.value

    /**
     * A tap on − or +: the value follows at once (steps of 5, 5 to 60); the save goes [debounceMs] after the last tap and the newest tap wins. At
     * the edge nothing moves and [edge] says why.
     */
    fun stepLimit(delta: Int) {
        val s = current() ?: return
        val next = s.threshold + delta
        if (next < EnergyLimit.MIN || next > EnergyLimit.MAX) {
            _edge.value = true
            return
        }
        _edge.value = false
        _failed.value = null
        if (!limitUnsaved) confirmedLimit = s.threshold
        limitUnsaved = true
        settings.set(s.copy(threshold = next))
        limitJob?.cancel()
        limitJob = scope.launch {
            delay(debounceMs)
            saveLimit()
        }
    }

    private suspend fun saveLimit() {
        val shown = current()?.threshold ?: return
        try {
            val answer = api.putEnergySettings(threshold = shown)
            confirmedLimit = answer.threshold
            // A newer tap made while this save ran stays on screen; its own save follows.
            if (current()?.threshold == shown) {
                // only its own field from the answer: an older answer must not flip the questions switch or the medication
                current()?.let { now -> settings.set(now.copy(threshold = answer.threshold)) }
                limitUnsaved = false
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: ApiException) {
            if (current()?.threshold == shown) {
                current()?.let { s -> confirmedLimit?.let { settings.set(s.copy(threshold = it)) } }
                limitUnsaved = false
            }
            _failed.value = EnergySection.LIMIT
        }
    }

    /** "Ja" / "Nee" in the settings (a segmented choice): saved at once; a failed save gives the old answer back. */
    fun setMedication(answer: Boolean) {
        val s = current() ?: return
        if (s.heartRateMedication == answer) return
        _failed.value = null
        settings.set(s.copy(heartRateMedication = answer))
        scope.launch {
            try {
                val a = api.putEnergySettings(medication = answer)
                // Only its own field from the answer: an older answer must not flip the limit or the questions switch of a newer tap
                settings.set(current()?.let { now -> now.copy(heartRateMedication = a.heartRateMedication) } ?: a)
            } catch (e: CancellationException) {
                throw e
            } catch (_: ApiException) {
                current()?.let { now -> settings.set(now.copy(heartRateMedication = s.heartRateMedication)) }
                _failed.value = EnergySection.MEDICATION
            }
        }
    }

    // ---- "Vragen bij opvallende momenten" (ADR 0034 section 20.14 "The switch") ----

    /**
     * One switch of the page that saves by itself (`PUT /api/energy/settings` with that one field): "Vragen bij opvallende momenten" and "Iets kleins bij een laag cijfer" are the
     * same code. The shown value is the field of [EnergySettingsView], which a tap changes at once; [stored] is what the server last confirmed; [wanted] the newest tap that is
     * not sent yet (the last tap wins). It sends its own field and nothing else, and never takes an answer over a tap that is still unsaved.
     */
    private inner class SwitchSave(
        val section: EnergySection,
        val field: (EnergySettingsView) -> Boolean?,
        val with: (EnergySettingsView, Boolean?) -> EnergySettingsView,
        val send: suspend (Boolean) -> EnergySettingsView,
    ) {
        private var stored: Boolean? = null
        private var wanted: Boolean? = null
        private var sending = false

        /** A tap that is not stored yet: sent after the one on its way, or still on its way. */
        val unsaved: Boolean get() = sending || wanted != null

        /**
         * A tap: it shows at once and saves by itself. A tap while one is on its way is sent after it and the last tap wins; a save that fails (when no newer tap waits) puts
         * the switch back to what is stored and says [section]. No switch, and nothing happens, when the settings hold no such field (an older server).
         */
        fun set(on: Boolean) {
            val s = current() ?: return
            if (field(s) == null) return
            if (!sending) stored = field(s)
            _failed.value = null
            settings.set(with(s, on))
            wanted = on
            if (sending) return
            sending = true
            scope.launch {
                try {
                    while (true) {
                        val next = wanted ?: break
                        wanted = null
                        try {
                            val saved = send(next)
                            stored = field(saved) ?: next
                            // a limit or medication tap that is still waiting for its save stays on screen
                            if (wanted == null) current()?.let { now -> settings.set(with(now, stored)) }
                        } catch (e: CancellationException) {
                            throw e
                        } catch (_: ApiException) {
                            if (wanted == null) {
                                current()?.let { now -> settings.set(with(now, stored)) }
                                _failed.value = section
                            }
                        }
                    }
                } finally {
                    sending = false
                }
            }
        }

        /**
         * The server said the value (the 200 of another write). It is what is stored from now on, so a tap that fails falls back to it; the shown value changes only when no tap
         * of the person's own is unsaved (that tap stays on screen).
         */
        fun said(on: Boolean) {
            val now = current() ?: return
            if (field(now) == null) return
            stored = on
            if (unsaved) return
            settings.set(with(now, on))
        }
    }

    private val questionsSwitch = SwitchSave(EnergySection.QUESTIONS, { it.questions }, { s, v -> s.copy(questions = v) }) { api.putEnergySettings(questions = it) }
    private val exercisesSwitch = SwitchSave(EnergySection.EXERCISES, { it.exercises }, { s, v -> s.copy(exercises = v) }) { api.putEnergySettings(exercises = it) }

    /** "Vragen bij opvallende momenten": see [SwitchSave.set]; `PUT /api/energy/settings {"questions": ...}`. */
    fun setQuestions(on: Boolean) = questionsSwitch.set(on)

    /** "Iets kleins bij een laag cijfer" (ADR 0035 section 12.7): the same behaviour, `PUT /api/energy/settings {"exercises": ...}`. */
    fun setExercises(on: Boolean) = exercisesSwitch.set(on)

    /** The 200 of "Nooit meer tonen" (false) or its undo (true) in the day: this one field is taken over, unless the switch was moved and not yet stored (section 12.12 "Settings"). */
    fun exercisesSaid(on: Boolean) = exercisesSwitch.said(on)

    // ---- "Wis mijn energiegegevens": two steps ----

    private val _wipe = MutableStateFlow(WipeState())
    val wipe: StateFlow<WipeState> = _wipe.asStateFlow()

    /** Step one: the row was tapped. Nothing is deleted; the page shows what goes and what stays, with Annuleren first. */
    fun askWipe() {
        if (_wipe.value.step == WipeState.Step.IDLE) _wipe.value = WipeState(WipeState.Step.CONFIRM)
    }

    fun cancelWipe() {
        if (_wipe.value.step == WipeState.Step.CONFIRM) _wipe.value = WipeState()
    }

    /** Step two: "Ja, wis alles": `DELETE /api/energy`. Done: the page says so; failed: the confirm stays with `energy.wipe.failed`. */
    fun confirmWipe() {
        if (_wipe.value.step != WipeState.Step.CONFIRM) return
        _wipe.value = WipeState(WipeState.Step.BUSY)
        scope.launch {
            try {
                api.deleteEnergy()
                _wipe.value = WipeState(WipeState.Step.DONE)
                // Energie is off now, the start screen is Vandaag, the consent is gone: everything that shows them reads again.
                functions.view.reload()
                display.read()
                consent.reload()
                settings.reload()
            } catch (e: CancellationException) {
                throw e
            } catch (e: ApiException) {
                _wipe.value = WipeState(WipeState.Step.CONFIRM, failed = true, refused = e.isDemoReadOnly)
            }
        }
    }

    /** Leaving the page: the result of a finished wipe and an open confirm are not kept for the next visit. */
    fun leftSettings() {
        _wipe.value = WipeState()
        _edge.value = false
        _failed.value = null
    }
}
