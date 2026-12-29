package dev.opencoach.mobile.ui.screens.settings

import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import dev.opencoach.mobile.ui.components.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.opencoach.mobile.api.EnergyLimit
import dev.opencoach.mobile.api.StartScreen
import dev.opencoach.mobile.i18n.batteries
import dev.opencoach.mobile.i18n.energy
import dev.opencoach.mobile.i18n.notify
import dev.opencoach.mobile.i18n.onboarding
import dev.opencoach.mobile.state.AppStores
import dev.opencoach.mobile.state.EnergyFlow
import dev.opencoach.mobile.state.EnergySection
import dev.opencoach.mobile.state.EnergyStore
import dev.opencoach.mobile.state.LoadState
import dev.opencoach.mobile.state.WipeState
import dev.opencoach.mobile.text.EnergyText
import dev.opencoach.mobile.ui.LocalLang
import dev.opencoach.mobile.ui.Page
import dev.opencoach.mobile.ui.components.ActionKind
import dev.opencoach.mobile.ui.components.BreakText
import dev.opencoach.mobile.ui.components.stepper
import dev.opencoach.mobile.ui.components.GcButton
import dev.opencoach.mobile.ui.components.GcListItem
import dev.opencoach.mobile.push.PushRules
import dev.opencoach.mobile.push.PushText
import dev.opencoach.mobile.ui.components.GcListSection
import dev.opencoach.mobile.ui.components.GcSegmented
import dev.opencoach.mobile.ui.components.GcToggleRow
import dev.opencoach.mobile.ui.components.LocalListInset
import dev.opencoach.mobile.ui.components.ResultLine
import dev.opencoach.mobile.ui.components.RuledText
import dev.opencoach.mobile.ui.components.StepGlyph
import dev.opencoach.mobile.ui.components.gcClickable
import dev.opencoach.mobile.ui.platform.Haptics
import dev.opencoach.mobile.ui.theme.ET
import dev.opencoach.mobile.ui.theme.Gc

// Energie in Instellingen (ADR 0034 sections 1, 2 and 12, design 5.1-5.3): the consent and the medication question, Weergave, Instellingen › Energie.
// Every control saves on its own; a failed save puts the control back and says `energy.saveFailed` (D14).

/**
 * The style of an explanation under a setting of Instellingen › Energie: Energie's own small role at the usual size, the app's `footnote` at an accessibility
 * size, where Energie's small stands at 30 and every other explanation of Instellingen at 44 (C17, design S18).
 */
@Composable
internal fun settingsExplainStyle(): androidx.compose.ui.text.TextStyle = if (Gc.a11y.accessibilitySize) Gc.type.footnote else ET.small

/** Test tags of the Energie pages. */
object EnergyTags {
    const val AGREE = "energy-consent-agree"
    const val LATER = "energy-consent-later"
    const val MED_YES = "energy-med-yes"
    const val MED_NO = "energy-med-no"
    const val MED_UNSURE = "energy-med-unsure"
    const val NEXT = "energy-med-next"
    const val LARGE = "display-large"
    const val START = "display-start"
    const val LIMIT_DOWN = "energy-limit-down"
    const val LIMIT_UP = "energy-limit-up"
    const val LIMIT_VALUE = "energy-limit-value"
    const val MED_SETTING = "energy-med-setting"
    const val MED_NOTE = "energy-med-note"
    const val PUSH = "energy-push"
    const val QUESTIONS = "energy-questions"
    const val EXERCISES = "energy-exercises"
    const val CONSENT_ROW = "energy-consent-row"
    const val WIPE = "energy-wipe"
    const val WIPE_CONFIRM = "energy-wipe-confirm"
    const val WIPE_CANCEL = "energy-wipe-cancel"
    const val WIPE_DONE = "energy-wipe-done"
    const val OFF_DOOR = "energy-off-door"
    const val CLOSE = "energy-consent-close"
    const val SETTINGS_DOOR = "energy-settings-door"
}

/** A step's title: a heading that takes the focus when the step appears (so a screen reader starts at the step, not at the page). */
@Composable
private fun StepTitle(text: String, key: Any?) {
    val requester = remember(key) { FocusRequester() }
    LaunchedEffect(key) { requester.requestFocus() }
    Text(
        text, style = ET.head, color = Gc.colors.ink,
        modifier = Modifier.focusRequester(requester).focusable().semantics { heading() },
    )
}

/**
 * `settings-energy-consent`: step 1, the consent (five labelled paragraphs, "Ik ga akkoord", "Niet nu"), step 2, the medication question. With
 * [read] (the Afspraken row) it is the same text read-only, with "Sluiten".
 */
@Composable
internal fun EnergyConsentPage(app: AppStores, read: Boolean, onBack: () -> Unit) {
    val words = LocalLang.current.energy
    val store = app.energy
    val flow by store.flow.collectAsState()
    // The flow ended (finished, or switched off from elsewhere): the page goes. A read-only page has no flow.
    val seen = remember { booleanArrayOf(false) }
    if (!read) {
        LaunchedEffect(flow) { if (flow != null) seen[0] = true else if (seen[0]) onBack() }
        DisposableEffect(store) { onDispose { store.dismiss() } }
    }
    Column(Modifier.fillMaxSize()) {
        SubBar(words["energy.consent.title"], onBack)
        Page(maxWidth = 580.dp) {
            if (read) {
                ConsentText(changed = earlierConsent(store), key = "read") {
                    GcButton(words["energy.close"], onBack, Modifier.testTag(EnergyTags.CLOSE), kind = ActionKind.Secondary)
                }
            } else {
                EnergyFlowBody(store, flow)
            }
        }
    }
}

/** The consent step or the medication step for `flow` (nothing for null). The settings sheet and the first-login flow's step 2 both draw it. */
@Composable
internal fun EnergyFlowBody(store: EnergyStore, f: EnergyFlow?) {
    val words = LocalLang.current.energy
    when (f) {
        is EnergyFlow.Medication -> MedicationStep(store, f)
        is EnergyFlow.Consent -> ConsentText(f.changed || earlierConsent(store), key = "consent") {
            GcButton(words["energy.consent.agree"], { Haptics.selection(); store.agree() }, Modifier.fillMaxWidth().heightIn(min = 56.dp).testTag(EnergyTags.AGREE), kind = ActionKind.Primary, busy = f.busy, fill = true)
            if (f.failed) ResultLine(words["energy.saveFailed"], rule = false)
            GcButton(words["energy.consent.later"], { store.dismiss() }, Modifier.testTag(EnergyTags.LATER), kind = ActionKind.Plain)
        }
        null -> Unit
    }
}

/** B3 (ADR 0035 section 7.9): the stored consent, once read, is an earlier version than this app's: the text says the terms changed. */
@Composable
private fun earlierConsent(store: EnergyStore): Boolean {
    val loaded = (store.consent.state.collectAsState().value as? LoadState.Data)?.value
    return EnergyText.termsChanged(null, loaded?.acceptedVersion)
}

@Composable
private fun ConsentText(changed: Boolean, key: Any, actions: @Composable () -> Unit) {
    val words = LocalLang.current.energy
    val c = Gc.colors
    Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(Gc.spacing.s16)) {
        StepTitle(words["energy.consent.title"], key)
        // the one sentence that says why the page is back: the ruled line of the app's error look (design review S8)
        if (changed) RuledText(words["energy.consent.changed"], Modifier.semantics { liveRegion = LiveRegionMode.Polite }, strong = true)
        EnergyText.consentParts.forEach { (label, text) ->
            Column(verticalArrangement = Arrangement.spacedBy(Gc.spacing.s4)) {
                Text(words[label], style = ET.smallStrong, color = c.ink2, modifier = Modifier.semantics { heading() })
                BreakText(EnergyText.wordOf(LocalLang.current, text), style = ET.text, color = c.ink)
            }
        }
        actions()
    }
}

@Composable
private fun MedicationStep(store: EnergyStore, f: EnergyFlow.Medication) {
    val words = LocalLang.current.energy
    val c = Gc.colors
    Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(Gc.spacing.s16)) {
        StepTitle(words["energy.med.question"], "med-${f.unsure}")
        if (f.unsure) {
            BreakText(words["energy.med.unsure.note"], style = ET.text, color = c.ink, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
            GcButton(words["energy.next"], { store.continueAfterUnsure() }, Modifier.fillMaxWidth().heightIn(min = 56.dp).testTag(EnergyTags.NEXT), kind = ActionKind.Primary, fill = true, busy = f.busy)
        } else {
            BreakText(words["energy.med.why"], style = settingsExplainStyle(), color = c.ink2)
            Row(horizontalArrangement = Arrangement.spacedBy(Gc.spacing.s12)) {
                GcButton(words["energy.med.yes"], { Haptics.selection(); store.answerMedication(true) }, Modifier.weight(1f).heightIn(min = 56.dp).testTag(EnergyTags.MED_YES), kind = ActionKind.Secondary, enabled = !f.busy)
                GcButton(words["energy.med.no"], { Haptics.selection(); store.answerMedication(false) }, Modifier.weight(1f).heightIn(min = 56.dp).testTag(EnergyTags.MED_NO), kind = ActionKind.Secondary, enabled = !f.busy)
            }
            GcButton(words["energy.med.unsure"], { store.answerMedication(null) }, Modifier.testTag(EnergyTags.MED_UNSURE), kind = ActionKind.Plain, enabled = !f.busy)
        }
        if (f.failed) ResultLine(words["energy.saveFailed"], rule = false)
    }
}

/** `settings-display` (Weergave, design 5.2): "Grote letters en veel contrast" and the Beginscherm. */
@Composable
internal fun DisplayPage(app: AppStores, open: (String, String) -> Unit, onBack: () -> Unit) {
    val lang = LocalLang.current
    val words = lang.energy
    val store = app.display
    val view by store.view.collectAsState()
    val failed by store.failed.collectAsState()
    val energyOn = activeFunctions().energy
    LaunchedEffect(store) { store.read() }
    DisposableEffect(store) { onDispose { store.clearFailed() } }
    Column(Modifier.fillMaxSize()) {
        SubBar(words["display.title"], onBack)
        Page(maxWidth = 580.dp) {
            GcListSection {
                Box(Modifier.padding(horizontal = LocalListInset.current, vertical = Gc.spacing.s4).testTag(EnergyTags.LARGE)) {
                    GcToggleRow(words["display.large"], view.largeText, { on -> Haptics.selection(); store.setLargeText(on) }, supporting = words["display.large.sub"])
                }
            }
            if (failed) GroupNote(words["display.failed"], polite = true)
            // ADR 0034 section 17: "Licht of donker" and "Kleur".
            AppearanceRows(lang, store, view)
            Column(Modifier.padding(horizontal = 16.dp, vertical = Gc.spacing.s16), verticalArrangement = Arrangement.spacedBy(Gc.spacing.s8)) {
                if (energyOn) {
                    GcSegmented(
                        listOf(words["display.start.today"], words["display.start.energy"]), if (view.startsOnEnergy) 1 else 0,
                        { i -> Haptics.selection(); store.setStartScreen(if (i == 1) StartScreen.ENERGY else StartScreen.TODAY) },
                        Modifier.testTag(EnergyTags.START), question = words["display.start"], headingLook = true,
                    )
                    BreakText(words["display.start.sub"], style = settingsExplainStyle(), color = Gc.colors.ink2)
                } else {
                    Text(words["display.start"], style = ET.smallStrong, color = Gc.colors.ink, modifier = Modifier.semantics { heading() })
                    BreakText(words["display.start.needsEnergy"], style = settingsExplainStyle(), color = Gc.colors.ink2)
                    GcButton(lang.onboarding["fn.hidden.link"], { open("functions", "") }, Modifier.testTag(EnergyTags.OFF_DOOR), kind = ActionKind.Plain)
                }
            }
        }
    }
}

/** `settings-energy` (Instellingen › Energie, design 5.3): push row, the limit, the medication answer, Afspraken, the wipe with a second step. */
@Composable
internal fun EnergySettingsPage(app: AppStores, open: (String, String) -> Unit, onBack: () -> Unit) {
    val lang = LocalLang.current
    val words = lang.energy
    val store = app.energy
    val on = activeFunctions().energy
    val wipe by store.wipe.collectAsState()
    LaunchedEffect(store) { store.reloadIfStale() }
    DisposableEffect(store) { onDispose { store.leftSettings() } }
    Column(Modifier.fillMaxSize()) {
        SubBar(words["fn.energy"], onBack)
        Page(maxWidth = 580.dp) {
            if (!on) {
                if (wipe.step == WipeState.Step.DONE) {
                    Column(Modifier.padding(horizontal = 16.dp)) { ResultLine(words["energy.wipe.done"], Modifier.testTag(EnergyTags.WIPE_DONE), rule = false) }
                } else {
                    BreakText(words["fn.hidden.energy"], style = settingsExplainStyle(), color = Gc.colors.ink2, modifier = Modifier.padding(horizontal = 16.dp))
                }
                GcButton(lang.onboarding["fn.hidden.link"], { open("functions", "") }, Modifier.padding(horizontal = 16.dp).testTag(EnergyTags.OFF_DOOR), kind = ActionKind.Plain)
            } else {
                EnergySettingsBody(app, open)
            }
        }
    }
}

@Composable
private fun EnergySettingsBody(app: AppStores, open: (String, String) -> Unit) {
    val lang = LocalLang.current
    val words = lang.energy
    val store = app.energy
    val c = Gc.colors
    val settings = (store.settings.state.collectAsState().value as? LoadState.Data)?.value
    val consent = (store.consent.state.collectAsState().value as? LoadState.Data)?.value
    val edge by store.edge.collectAsState()
    val failed by store.failed.collectAsState()
    val wipe by store.wipe.collectAsState()
    val notify = (app.notifications.settings.state.collectAsState().value as? LoadState.Data)?.value
    LaunchedEffect(app.notifications) { app.notifications.reloadSettingsIfStale() }

    // The low-energy push: the same stored switch as Meldingen (T6), editable here too. Under it the door to turning notifications on for this
    // phone (ADR 0050 A2): in every state but "on" and "busy", and only once the state is known (the row does not appear late).
    val pushState by app.push.state.collectAsState()
    val deviceList = (app.notifications.devices.state.collectAsState().value as? LoadState.Data)?.value
    LaunchedEffect(app.push) { app.push.refresh() }
    LaunchedEffect(app.notifications) { app.notifications.devices.reloadIfStale() }
    val door = deviceList != null && PushText.energyDoor(PushRules.block(app.push.inputs(deviceList, pushState)), app.push.known(pushState))
    Column {
        GcListSection(header = words["energy.settings.pushGroup"]) {
            Box(Modifier.padding(horizontal = LocalListInset.current, vertical = Gc.spacing.s4).testTag(EnergyTags.PUSH)) {
                GcToggleRow(
                    words["notify.type.energyLow"], notify?.types?.energyLow == true, { app.notifications.setEnergyLow(it) },
                    supporting = words["energy.settings.push.sub"], enabled = notify != null,
                )
            }
            if (door) {
                GcListItem(words["energy.push.setup"], Modifier.testTag(NotifyTags.ENERGY_DOOR), onClick = { open("notifications", "") })
            }
        }
    }

    Column {
        GcListSection(header = words["energy.limit.title"]) {
            val t = settings?.threshold
            Column(Modifier.padding(horizontal = LocalListInset.current, vertical = Gc.spacing.s8)) {
                // #89: Jouw grens is one adjustable control (name = the section title, value = the number alone: #83); the − and + stay 56 pt tap targets.
                val stepsRow = if (t == null) Modifier else Modifier.stepper(
                    words["energy.limit.title"], t.toString(), t.toFloat(), EnergyLimit.MIN.toFloat()..EnergyLimit.MAX.toFloat(), EnergyLimit.STEP.toFloat(),
                    // At an end nothing moves and no haptic, but the store still says why (the line under becomes the edge line, as with the visible buttons).
                    onStep = { dir -> if (dir < 0 && t > EnergyLimit.MIN || dir > 0 && t < EnergyLimit.MAX) Haptics.selection(); store.stepLimit(dir * EnergyLimit.STEP) },
                )
                Row(Modifier.fillMaxWidth().then(stepsRow), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                    StepButton(up = false, words["energy.limit.lower"], Modifier.testTag(EnergyTags.LIMIT_DOWN)) { Haptics.selection(); store.stepLimit(-EnergyLimit.STEP) }
                    Text(
                        t?.toString() ?: "—", style = Gc.type.title3, color = c.ink, modifier = Modifier.testTag(EnergyTags.LIMIT_VALUE),
                    )
                    StepButton(up = true, words["energy.limit.higher"], Modifier.testTag(EnergyTags.LIMIT_UP)) { Haptics.selection(); store.stepLimit(EnergyLimit.STEP) }
                }
            }
        }
        GroupNote(EnergyText.limitLine(edge, lang), polite = true)
        if (failed == EnergySection.LIMIT) GroupNote(words["energy.saveFailed"], polite = true)
    }

    // #339: the questions switch. Only when the settings carry `questions` (an older server sends none: no switch). It saves by itself.
    val questionsOn = settings?.questions
    if (questionsOn != null) {
        Column(Modifier.padding(top = Gc.spacing.s16)) {
            GcListSection {
                Box(Modifier.padding(horizontal = LocalListInset.current, vertical = Gc.spacing.s4).testTag(EnergyTags.QUESTIONS)) {
                    GcToggleRow(
                        words["energy.questions.switch"], questionsOn, { on -> Haptics.selection(); store.setQuestions(on) },
                        supporting = words[if (questionsOn) "energy.questions.on" else "energy.questions.off"],
                    )
                }
            }
            if (failed == EnergySection.QUESTIONS) GroupNote(words["energy.saveFailed"], polite = true)
        }
    }

    // ADR 0035 section 12.7: something small at a very low score, a section of its own under the questions switch (its failure line cannot belong to the switch above).
    // Only when the settings carry `exercises`; it saves by itself, as the questions switch does.
    val exercisesOn = settings?.exercises
    if (exercisesOn != null) {
        val small = lang.batteries
        Column(Modifier.padding(top = Gc.spacing.s16)) {
            GcListSection {
                Box(Modifier.padding(horizontal = LocalListInset.current, vertical = Gc.spacing.s4).testTag(EnergyTags.EXERCISES)) {
                    GcToggleRow(
                        small["battery.small.switch"], exercisesOn, { on -> Haptics.selection(); store.setExercises(on) },
                        supporting = small["battery.small.switch.sub"],
                    )
                }
            }
            if (failed == EnergySection.EXERCISES) GroupNote(words["energy.saveFailed"], polite = true)
        }
    }

    Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(Gc.spacing.s8)) {
        // The segmented control's own question is the heading of the block (one label, not two).
        GcSegmented(
            listOf(words["energy.med.yes"], words["energy.med.no"]), when (settings?.heartRateMedication) { true -> 0; false -> 1; null -> null },
            { i -> Haptics.selection(); store.setMedication(i == 0) },
            Modifier.testTag(EnergyTags.MED_SETTING), question = words["energy.med.label"],
        )
        BreakText(EnergyText.medicationLine(settings?.heartRateMedication, lang), style = settingsExplainStyle(), color = c.ink2, modifier = Modifier.testTag(EnergyTags.MED_NOTE))
        if (failed == EnergySection.MEDICATION) GroupNote(words["energy.saveFailed"], polite = true)
    }

    // #94: between the medication question and Afspraken.
    OwnActivitiesGroup(app, open)

    GcListSection {
        GcListItem(
            words["energy.consent.row"], Modifier.testTag(EnergyTags.CONSENT_ROW), value = EnergyText.consentValue(consent, lang),
            onClick = { open("energy-consent", "read") },
        )
    }

    WipeBlock(wipe, store)
}

@Composable
private fun StepButton(up: Boolean, label: String, modifier: Modifier, onClick: () -> Unit) {
    // 56 pt round, focusable at the edge too (a tap there says why nothing changed).
    Box(
        modifier.size(56.dp).clip(CircleShape).border(1.dp, Gc.colors.edge, CircleShape).gcClickable(Role.Button, shape = CircleShape, onClick = onClick)
            .clearAndSetSemantics { contentDescription = label; role = Role.Button },
        contentAlignment = Alignment.Center,
    ) { StepGlyph(up) }
}

@Composable
private fun WipeBlock(wipe: WipeState, store: EnergyStore) {
    val lang = LocalLang.current
    val words = lang.energy
    val c = Gc.colors
    when (wipe.step) {
        WipeState.Step.IDLE, WipeState.Step.DONE -> GcListSection {
            GcListItem(words["energy.wipe"], Modifier.testTag(EnergyTags.WIPE), onClick = { store.askWipe() })
        }
        WipeState.Step.CONFIRM, WipeState.Step.BUSY -> Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(Gc.spacing.s12)) {
            val busy = wipe.step == WipeState.Step.BUSY
            Text(words["energy.wipe"], style = ET.smallStrong, color = c.ink, modifier = Modifier.semantics { heading() })
            BreakText(EnergyText.wipeWhat(lang), style = ET.text, color = c.ink)
            BreakText(words["energy.wipe.keeps"], style = settingsExplainStyle(), color = c.ink2)
            // Annuleren first: the safe answer is the first stop.
            GcButton(words["energy.cancel"], { store.cancelWipe() }, Modifier.fillMaxWidth().heightIn(min = 56.dp).testTag(EnergyTags.WIPE_CANCEL), kind = ActionKind.Primary, fill = true, enabled = !busy)
            GcButton(words["energy.wipe.confirm"], { store.confirmWipe() }, Modifier.fillMaxWidth().heightIn(min = 56.dp).testTag(EnergyTags.WIPE_CONFIRM), kind = ActionKind.Secondary, busy = busy, fill = true)
            if (wipe.failed) ResultLine(EnergyText.wipeFailed(wipe.refused, lang), rule = false)
        }
    }
}

