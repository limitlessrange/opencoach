package dev.garmincoach.mobile.ui.screens.settings

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.garmincoach.mobile.api.NotificationDevice
import dev.garmincoach.mobile.api.NotificationSettings
import dev.garmincoach.mobile.api.WeighCadence
import dev.garmincoach.mobile.i18n.energy
import dev.garmincoach.mobile.i18n.notify
import dev.garmincoach.mobile.i18n.onboarding
import dev.garmincoach.mobile.i18n.plan
import dev.garmincoach.mobile.i18n.v4
import dev.garmincoach.mobile.state.LoadState
import dev.garmincoach.mobile.state.NotificationStore
import dev.garmincoach.mobile.state.NotifySection
import dev.garmincoach.mobile.text.FunctionsText
import dev.garmincoach.mobile.text.NotifyText
import dev.garmincoach.mobile.text.StatusAction
import dev.garmincoach.mobile.text.TestOutcome
import dev.garmincoach.mobile.text.WeighText
import dev.garmincoach.mobile.i18n.weigh
import dev.garmincoach.mobile.ui.LocalLang
import dev.garmincoach.mobile.ui.Page
import dev.garmincoach.mobile.ui.components.ActionKind
import dev.garmincoach.mobile.ui.components.GcButton
import dev.garmincoach.mobile.ui.components.GcListItem
import dev.garmincoach.mobile.ui.components.GcListSection
import dev.garmincoach.mobile.ui.components.GcSectionHeader
import dev.garmincoach.mobile.ui.components.GcSegmented
import dev.garmincoach.mobile.ui.components.GcStepper
import dev.garmincoach.mobile.ui.components.GcToggleRow
import dev.garmincoach.mobile.ui.components.Hairline
import dev.garmincoach.mobile.ui.components.LocalListInset
import dev.garmincoach.mobile.ui.components.ResultLine
import dev.garmincoach.mobile.ui.components.SetApartAction
import dev.garmincoach.mobile.ui.components.SkeletonPanels
import dev.garmincoach.mobile.ui.components.gcClickable
import dev.garmincoach.mobile.ui.theme.Gc

// Instellingen › Meldingen (ADR 0031, design D79 sections 1, 2 and the app column): the root group, the page, the device page and the weigh
// picker. The app cannot receive pushes (free Apple team): no "turn on" button, no banner, one hint line. Every control saves on its own;
// a failed save puts the control back and says `action.notSaved` in its section's footer.

/** Test tags of the page. */
object NotifyTags {
    const val STATUS = "notify-status"
    const val RETRY = "notify-retry"
    const val DEVICE_PREFIX = "notify-device-"
    const val TYPE_PREFIX = "notify-type-"
    const val WEIGH_ROW = "notify-weigh-row"
    const val PAUSE_MORNING = "notify-pause-morning"
    const val PAUSE_WEEK = "notify-pause-week"
    const val CAP_PREFIX = "notify-cap-"
    const val DETAILS = "notify-details"
    const val ALL_OFF = "notify-all"
    const val RECEIVE = "notify-receive"
    const val TEST = "notify-test"
    const val REMOVE = "notify-remove"
    const val CADENCE_PREFIX = "notify-cadence-"
    /** Plan mode of T2's page (ADR 0031 A6, D80 section 5): the ✓ list "Op je weegdagen" / "Uit" and the Weegdagen door. */
    const val PLAN = "notify-plan"
    const val PLAN_OFF = "notify-plan-off"
    const val WEIGH_DAYS = "notify-weigh-days"
    /** ADR 0033 E52: the paragraphs under Soorten that say where a hidden kind comes back (`fn.notify.hidden`, then `fn.notify.hidden.garmin`). */
    const val HIDDEN_NOTE_PREFIX = "notify-hidden-note-"
}

/** The root group of Instellingen (design D79 section 1: the Coach group's grammar, one row): `Meldingen › ` with its value. */
@Composable
internal fun ColumnScope.NotificationsGroup(store: NotificationStore, open: (String, String) -> Unit) {
    val lang = LocalLang.current
    LaunchedEffect(store) { store.reloadIfStale() }
    val settings = (store.settings.state.collectAsState().value as? LoadState.Data)?.value
    val devices = (store.devices.state.collectAsState().value as? LoadState.Data)?.value
    val value = NotifyText.rootValue(settings, devices, store.nowEpoch(), lang)
    GcListSection(header = lang.notify["notify.title"]) {
        GcListItem(lang.notify["notify.title"], value = value ?: "—", onClick = { open("notifications", "") })
    }
}

/** `settings-notifications`: the page of design D79 section 2, top to bottom. [debug] `notsaved` starts a failed save for the JVM snapshots. */
@Composable
internal fun NotificationsPage(store: NotificationStore, open: (String, String) -> Unit, onBack: () -> Unit, debug: String? = null) {
    val lang = LocalLang.current
    val w = lang.notify
    LaunchedEffect(store) { store.reloadIfStale() }
    LaunchedEffect(debug) { if (debug == "notsaved") store.markFailed(NotifySection.TYPES) }
    val state by store.settings.state.collectAsState()
    val devicesState by store.devices.state.collectAsState()
    Column(Modifier.fillMaxSize()) {
        SubBar(w["notify.title"], onBack)
        Page(maxWidth = 580.dp) {
            when (val s = state) {
                LoadState.Loading -> SkeletonPanels(w["notify.title"], listOf(60, 200, 160))
                is LoadState.Error -> LoadFailed { store.reload() }
                is LoadState.Data -> NotificationsBody(store, s.value, devicesState, open)
            }
        }
    }
}

@Composable
private fun LoadFailed(onRetry: () -> Unit) {
    val lang = LocalLang.current
    Text(lang.notify["notify.loadError"], style = Gc.type.subhead, color = Gc.colors.ink, modifier = Modifier.padding(horizontal = 16.dp).semantics { liveRegion = LiveRegionMode.Assertive })
    GcButton(lang.v4.retry, onRetry, Modifier.testTag(NotifyTags.RETRY), kind = ActionKind.Secondary)
}

@Composable
private fun NotificationsBody(store: NotificationStore, s: NotificationSettings, devicesState: LoadState<List<NotificationDevice>>, open: (String, String) -> Unit) {
    val lang = LocalLang.current
    val w = lang.notify
    val c = Gc.colors
    val failed by store.failed.collectAsState()
    val devices = (devicesState as? LoadState.Data)?.value
    val now = store.nowEpoch()
    val notSaved = lang.plan["action.notSaved"]

    // 2.0 The status line: will anything arrive?
    NotifyText.status(s, devices, now, lang)?.let { status ->
        Column {
            Text(status.text, style = Gc.type.body, color = c.ink, modifier = Modifier.padding(horizontal = 16.dp).testTag(NotifyTags.STATUS).semantics { liveRegion = LiveRegionMode.Polite })
            when (status.action) {
                StatusAction.RESUME -> GcButton(w["notify.resume"], { store.pause(null) }, Modifier.padding(horizontal = 16.dp))
                StatusAction.ALL_ON -> GcButton(w["notify.allOn"], { store.setEnabled(true) }, Modifier.padding(horizontal = 16.dp))
                StatusAction.NONE -> Unit
            }
        }
    }

    // 2.1 This device: the app has no block, only one ink2 line (no banner, no button, no link to the browser).
    dev.garmincoach.mobile.ui.components.BreakText(w["notify.app.hint"], style = Gc.type.subheadRegular, color = c.ink2, modifier = Modifier.padding(horizontal = 16.dp))

    // 2.2 Apparaten
    Column {
        GcSectionHeader(w["notify.devices.title"])
        when {
            devicesState is LoadState.Error -> LoadFailed { store.devices.reload() }
            devices != null -> {
                GcListSection {
                    if (devices.isEmpty()) {
                        Text(w["notify.devices.empty"], style = Gc.type.body, color = c.ink2, modifier = Modifier.padding(horizontal = Gc.spacing.panel, vertical = 12.dp))
                    }
                    devices.forEach { d ->
                        GcListItem(
                            d.label, Modifier.testTag(NotifyTags.DEVICE_PREFIX + d.id),
                            supporting = NotifyText.deviceSupporting(d, lang),
                            value = if (d.enabled) w["notify.on"] else w["notify.off"],
                            onClick = { open("notifications-device", d.id) },
                        )
                    }
                }
                if (failed == NotifySection.DEVICES) GroupNote(notSaved, polite = true)
                GroupNote(w["notify.devices.note"])
            }
        }
    }

    // 2.3 Soorten
    Column {
        // ADR 0033 section 9: a type the server lists in `hidden` (its function is off, or no key) is not shown; its stored value stays.
        var shownRows = 0
        GcListSection(header = w["notify.types.title"]) {
            // ADR 0034 section 7 (T6): the low-energy notification is the first row, while Energie is on.
            if ("energyLow" !in s.hidden) {
                val eWords = lang.energy
                shownRows++
                Box(Modifier.padding(horizontal = LocalListInset.current, vertical = Gc.spacing.s4).testTag(NotifyTags.TYPE_PREFIX + "T6")) {
                    GcToggleRow(eWords["notify.type.energyLow"], s.types.energyLow, { store.setEnergyLow(it) }, supporting = eWords["notify.type.energyLow.sub"])
                }
            }
            if ("workout" !in s.hidden) TypeRow("T1", s.types.workout, first = shownRows++ == 0) { store.setWorkout(it) }
            if ("weighIn" !in s.hidden) {
                shownRows++
                GcListItem(
                    w["notify.type.T2"], Modifier.testTag(NotifyTags.WEIGH_ROW), supporting = NotifyText.weighSub(s, lang),
                    value = NotifyText.weighValue(s, lang), onClick = { open("notifications-weigh", "") },
                )
            }
            if ("bodyCheck" !in s.hidden) TypeRow("T3", s.types.bodyCheck, first = shownRows++ == 0) { store.setBodyCheck(it) }
            if ("garmin" !in s.hidden) TypeRow("T4", s.types.garmin, first = shownRows++ == 0) { store.setGarmin(it) }
            if ("week" !in s.hidden) TypeRow("T5", s.types.week, first = shownRows++ == 0) { store.setWeek(it) }
        }
        if (failed == NotifySection.TYPES) GroupNote(notSaved, polite = true)
        // ADR 0033 E52: where a hidden kind comes back (a function is off, or no key): a paragraph each, always under Soorten.
        FunctionsText.notifyHiddenNotes(s.hidden, lang).forEachIndexed { i, note -> GroupNote(note, modifier = Modifier.testTag(NotifyTags.HIDDEN_NOTE_PREFIX + i)) }
    }

    // 2.4 Stille uren and the pauses
    Column {
        GcListSection(header = w["notify.quiet.title"]) {
            QuietStepper(w["notify.quiet.from"], s.quietFrom, lang,
                { store.setQuiet(NotifyText.step(s.quietFrom, up = false), s.quietTo) }, { store.setQuiet(NotifyText.step(s.quietFrom, up = true), s.quietTo) })
            Hairline(Modifier.padding(start = LocalListInset.current))
            QuietStepper(w["notify.quiet.to"], s.quietTo, lang,
                { store.setQuiet(s.quietFrom, NotifyText.step(s.quietTo, up = false)) }, { store.setQuiet(s.quietFrom, NotifyText.step(s.quietTo, up = true)) })
        }
        if (failed == NotifySection.QUIET) GroupNote(notSaved, polite = true)
        GroupNote(if (NotifyText.noQuietHours(s)) w["notify.quiet.none"] else w["notify.quiet.note"])
    }
    Column {
        val paused = NotifyText.pauseEnd(s, now)
        if (paused != null) {
            // During a pause the two rows give way to the status and "Hervatten".
            GcListSection {
                Column(Modifier.padding(horizontal = LocalListInset.current, vertical = Gc.spacing.s8)) {
                    Text(w.w("notify.status.paused", "when" to NotifyText.whenWords(paused, now, lang)), style = Gc.type.body, color = c.ink)
                    GcButton(w["notify.resume"], { store.pause(null) })
                }
            }
        } else {
            GcListSection {
                GcListItem(
                    w["notify.pause.morning"], Modifier.testTag(NotifyTags.PAUSE_MORNING),
                    supporting = w.w("notify.pause.until", "when" to NotifyText.whenWords(NotifyText.nextQuietEnd(s, now), now, lang)),
                    onClick = { store.pause("morning") }, chevron = false,
                )
                GcListItem(
                    w["notify.pause.week"], Modifier.testTag(NotifyTags.PAUSE_WEEK),
                    supporting = w.w("notify.pause.until", "when" to NotifyText.whenWords(NotifyText.weekPauseEnd(now), now, lang)),
                    onClick = { store.pause("7d") }, chevron = false,
                )
            }
        }
        if (failed == NotifySection.PAUSE) GroupNote(notSaved, polite = true)
    }

    // 2.5 Hoeveel per dag
    Column {
        GcSectionHeader(w["notify.cap.title"])
        GcSegmented(
            listOf("1", "2", "3"), (s.dailyCap - 1).coerceIn(0, 2), { store.setCap(it + 1) }, Modifier.fillMaxWidth().testTag(NotifyTags.CAP_PREFIX + "group"),
            a11yLabel = w["notify.cap.title"],
        )
        if (failed == NotifySection.CAP) GroupNote(notSaved, polite = true)
        GroupNote(w["notify.cap.note"])
    }

    // 2.6 Details
    Column {
        // ADR 0033 E52: the line names the kinds on show only; with neither (no key and Weekplan off) the toggle would change nothing, so it is
        // not drawn (its stored value stays) and the group keeps its "never" line.
        val detailsLine = FunctionsText.notifyDetails(s.hidden, lang)
        if (detailsLine != null) {
            GcListSection(header = w["notify.details.title"]) {
                Box(Modifier.padding(horizontal = LocalListInset.current).testTag(NotifyTags.DETAILS)) {
                    GcToggleRow(w["notify.details.toggle"], s.details, { store.setDetails(it) }, supporting = detailsLine)
                }
            }
        } else {
            GcSectionHeader(w["notify.details.title"])
        }
        if (failed == NotifySection.DETAILS) GroupNote(notSaved, polite = true)
        GroupNote(w["notify.details.never"])
    }

    // 2.7 End: the privacy line and the master switch (no confirm: the same button undoes it).
    dev.garmincoach.mobile.ui.components.BreakText(w["notify.privacy"], style = Gc.type.footnote, color = c.ink2, modifier = Modifier.padding(horizontal = 16.dp))
    GcButton(
        if (s.enabled) w["notify.allOff"] else w["notify.allOn"], { store.setEnabled(!s.enabled) },
        Modifier.testTag(NotifyTags.ALL_OFF), kind = ActionKind.Secondary, fill = true,
    )
    if (failed == NotifySection.ALL) GroupNote(notSaved, polite = true)
}

/** One type's toggle row inside the Soorten section: hairline above (a row after the first), `notify.type.Tn` and its sub line. */
@Composable
private fun ColumnScope.TypeRow(key: String, on: Boolean, first: Boolean = false, onChange: (Boolean) -> Unit) {
    val w = LocalLang.current.notify
    if (!first) Hairline(Modifier.padding(start = LocalListInset.current))
    Box(Modifier.padding(horizontal = LocalListInset.current, vertical = Gc.spacing.s4).testTag(NotifyTags.TYPE_PREFIX + key)) {
        GcToggleRow(w["notify.type.$key"], on, onChange, supporting = w["notify.type.$key.sub"])
    }
}

/** A time stepper in a section row: 15-minute steps, wrapping past midnight, spoken "21 uur 30". */
@Composable
private fun QuietStepper(label: String, time: String, lang: dev.garmincoach.mobile.i18n.Lang, onDown: () -> Unit, onUp: () -> Unit) {
    Box(Modifier.padding(horizontal = LocalListInset.current)) {
        GcStepper(label, time, onDown, onUp, spokenValue = NotifyText.spokenTime(time, lang))
    }
}

/**
 * `settings-notifications-device` (arg = the device's id): the toggle `notify.device.receive`, a Secondary `notify.test` while the device is
 * on (the app can test the web app on the same phone, ADR 0031 ruling 3) with its result line, the footnote, then Verwijderen set apart
 * with a confirm.
 */
@Composable
internal fun NotificationDevicePage(store: NotificationStore, id: String, onBack: () -> Unit) {
    val lang = LocalLang.current
    val w = lang.notify
    LaunchedEffect(store) { store.reloadIfStale() }
    val devicesState by store.devices.state.collectAsState()
    val tests by store.tests.collectAsState()
    val testing by store.testing.collectAsState()
    val failed by store.failed.collectAsState()
    val found = (devicesState as? LoadState.Data)?.value?.firstOrNull { it.id == id }
    // A device that "was gone" leaves the list, but its page stays to say so.
    var last by remember(id) { mutableStateOf<NotificationDevice?>(null) }
    if (found != null) last = found
    val device = found ?: last
    val outcome = tests[id]
    val confirmer = rememberConfirmer()
    // Gone from the list for any other reason (removed on another device): back to the list.
    LaunchedEffect(devicesState, outcome) {
        if (devicesState is LoadState.Data && found == null && last == null) onBack()
    }
    Column(Modifier.fillMaxSize()) {
        SubBar(device?.label ?: w["notify.title"], onBack)
        Page(maxWidth = 580.dp) {
            if (device == null) return@Page
            GcListSection {
                Box(Modifier.padding(horizontal = LocalListInset.current).testTag(NotifyTags.RECEIVE)) {
                    GcToggleRow(
                        w["notify.device.receive"], device.enabled, { store.setDeviceEnabled(device.id, it) },
                        enabled = found != null,
                    )
                }
            }
            if (failed == NotifySection.DEVICES) GroupNote(lang.plan["action.notSaved"], polite = true)
            if (device.enabled && found != null) {
                GcButton(w["notify.test"], { store.test(device.id) }, Modifier.testTag(NotifyTags.TEST), kind = ActionKind.Secondary, busy = device.id in testing, fill = true)
            }
            if (outcome != null) {
                ResultLine(NotifyText.testWords(outcome, lang), rule = false, modifier = Modifier.padding(horizontal = 16.dp))
            }
            // ADR 0031 A3.3: a device the server turned off after a refusal reads Uit here and says why (`notify.device.failing`).
            if (NotifyText.failing(device)) GroupNote(w["notify.device.failing"], polite = true)
            GroupNote(NotifyText.deviceFootnote(device, lang))
            if (found != null) {
                ConfirmCard(confirmer)
                Box(Modifier.testTag(NotifyTags.REMOVE)) {
                    SetApartAction(
                        w["notify.device.remove"], null,
                        { confirmer.ask(w.w("notify.device.removeTitle", "label" to device.label), w["notify.device.remove"], w["notify.device.removeBody"]) { store.removeDevice(device.id, onBack) } },
                    )
                }
            }
        }
    }
}

/**
 * `settings-notifications-weigh` (design D80 section 5, ADR 0031 A6, ADR 0022 F25.3). With weigh days set: one ✓ list "Op je weegdagen" / "Uit",
 * the Weegdagen door (the profile form at the picker; Opslaan returns here) and the notes. Without days: `notify.weigh.often` (Elke week,
 * Elke 2 weken, Uit) as before, `weighDay` being retired, plus the Weegdagen door ("Geen vaste dagen"). Each tap saves.
 */
@Composable
internal fun NotificationWeighPage(store: NotificationStore, open: (String, String) -> Unit, onBack: () -> Unit) {
    val lang = LocalLang.current
    val w = lang.notify
    LaunchedEffect(store) { store.reloadIfStale() }
    val state by store.settings.state.collectAsState()
    val failed by store.failed.collectAsState()
    Column(Modifier.fillMaxSize()) {
        SubBar(w["notify.type.T2"], onBack)
        Page(maxWidth = 580.dp) {
            val s = (state as? LoadState.Data)?.value
            if (s == null) {
                if (state is LoadState.Error) LoadFailed { store.reload() }
                return@Page
            }
            val cadence = if (NotifyText.weighOn(s)) s.weighCadence else WeighCadence.OFF
            val plan = NotifyText.planMode(s)
            if (plan) {
                // One ✓ list: "Op je weegdagen" writes the stored cadence (or the suggested one), "Uit" writes OFF.
                GcListSection {
                    ChoiceRow(lang.weigh["notify.weigh.PLAN"], cadence != WeighCadence.OFF, NotifyTags.PLAN) { store.setWeighPlan(true) }
                    Hairline(Modifier.padding(start = Gc.spacing.s16))
                    ChoiceRow(w["notify.weigh.OFF"], cadence == WeighCadence.OFF, NotifyTags.PLAN_OFF) { store.setWeighPlan(false) }
                }
            } else {
                Column {
                    GcSectionHeader(w["notify.weigh.often"])
                    GcListSection {
                        // ADR 0031 A3.8: the suggested cadence is listed first (it is not preselected; there is no separate on switch).
                        NotifyText.cadenceChoices(s.suggestedWeighCadence).forEachIndexed { k, c ->
                            if (k > 0) Hairline(Modifier.padding(start = Gc.spacing.s16))
                            ChoiceRow(NotifyText.cadenceWord(c, lang), c == cadence, NotifyTags.CADENCE_PREFIX + c.name) { store.setWeighCadence(c) }
                        }
                    }
                }
            }
            // The door: the same profile form, scrolled to Weegdagen; Opslaan there comes back to this page.
            GcListSection {
                GcListItem(
                    lang.weigh["profile.weighDays"], Modifier.testTag(NotifyTags.WEIGH_DAYS), value = WeighText.value(s.weighDays, lang),
                    onClick = { open("coach-edit", PROFILE_FOCUS_WEIGH) },
                )
            }
            if (failed == NotifySection.TYPES) GroupNote(lang.plan["action.notSaved"], polite = true)
            GroupNote(if (plan) "${lang.weigh["notify.weigh.planNote"]} ${w["notify.weigh.note"]}" else w["notify.weigh.note"])
        }
    }
}

/** One choice of a ✓ list: the word, a ✓ at the end when chosen (never colour alone); one radio node. */
@Composable
private fun ChoiceRow(label: String, chosen: Boolean, tag: String, onClick: () -> Unit) {
    val c = Gc.colors
    Row(
        Modifier.fillMaxWidth().heightIn(min = Gc.spacing.row).testTag(tag)
            .gcClickable(role = Role.RadioButton, onClick = onClick)
            .semantics { contentDescription = label + if (chosen) ", ✓" else "" }
            .padding(horizontal = Gc.spacing.panel),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, style = Gc.type.body, color = c.ink, modifier = Modifier.weight(1f))
        if (chosen) Text("✓", style = Gc.type.body.copy(fontWeight = FontWeight(640)), color = c.ink)
    }
}
