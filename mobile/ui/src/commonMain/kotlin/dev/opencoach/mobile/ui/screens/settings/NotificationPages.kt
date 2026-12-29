package dev.opencoach.mobile.ui.screens.settings

import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import dev.opencoach.mobile.push.PushBlock
import dev.opencoach.mobile.push.PushButton
import dev.opencoach.mobile.push.PushPermission
import dev.opencoach.mobile.push.PushRules
import dev.opencoach.mobile.push.PushText
import dev.opencoach.mobile.state.AppPushStore
import dev.opencoach.mobile.state.PushState
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import dev.opencoach.mobile.ui.components.Text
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
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.opencoach.mobile.api.NotificationDevice
import dev.opencoach.mobile.api.NotificationSettings
import dev.opencoach.mobile.api.WeighCadence
import dev.opencoach.mobile.i18n.batteries
import dev.opencoach.mobile.i18n.energy
import dev.opencoach.mobile.i18n.notify
import dev.opencoach.mobile.i18n.onboarding
import dev.opencoach.mobile.i18n.plan
import dev.opencoach.mobile.i18n.v4
import dev.opencoach.mobile.state.LoadState
import dev.opencoach.mobile.state.NotificationStore
import dev.opencoach.mobile.state.NotifySection
import dev.opencoach.mobile.text.BatteryRemind
import dev.opencoach.mobile.text.FunctionsText
import dev.opencoach.mobile.text.NotifyText
import dev.opencoach.mobile.text.StatusAction
import dev.opencoach.mobile.text.TestOutcome
import dev.opencoach.mobile.text.WeighText
import dev.opencoach.mobile.i18n.weigh
import dev.opencoach.mobile.ui.LocalLang
import dev.opencoach.mobile.ui.Page
import dev.opencoach.mobile.ui.components.ActionKind
import dev.opencoach.mobile.ui.components.GcButton
import dev.opencoach.mobile.ui.components.GcListItem
import dev.opencoach.mobile.ui.components.GcListSection
import dev.opencoach.mobile.ui.components.GcSectionHeader
import dev.opencoach.mobile.ui.components.GcSegmented
import dev.opencoach.mobile.ui.components.GcStepper
import dev.opencoach.mobile.ui.components.GcToggleRow
import dev.opencoach.mobile.ui.components.Hairline
import dev.opencoach.mobile.ui.components.LocalListInset
import dev.opencoach.mobile.ui.components.ResultLine
import dev.opencoach.mobile.ui.components.RowTick
import dev.opencoach.mobile.ui.components.SetApartAction
import dev.opencoach.mobile.ui.components.SkeletonPanels
import dev.opencoach.mobile.ui.components.gcClickable
import dev.opencoach.mobile.ui.components.spokenOnce
import dev.opencoach.mobile.ui.theme.Gc

// Instellingen › Meldingen (ADR 0031, design D79 sections 1, 2 and the app column): the root group, the page, the device page and the weigh
// picker. Turning on for this phone is the block "In deze app" (ADR 0050 A2). Every control saves on its own;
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
    /** ADR 0050 A2: the block "In deze app", its sentence (one polite live region), its one button, the "twice" note and the second privacy paragraph. */
    const val APP_BLOCK = "notify-app-block"
    const val APP_SENTENCE = "notify-app-sentence"
    const val APP_BUTTON = "notify-app-button"
    const val APP_TWICE = "notify-app-twice"
    const val PRIVACY_APP = "notify-privacy-app"
    const val APP_BLOCKED = "notify-app-blocked"
    const val APP_LOGOUT_NOTE = "notify-app-logout-note"
    /** The Energie door to the block (`energy.push.setup`). */
    const val ENERGY_DOOR = "notify-energy-door"
}

/** The root group of Instellingen (design D79 section 1: the Coach group's grammar, one row): `Meldingen › ` with its value. */
@Composable
internal fun ColumnScope.NotificationsGroup(store: NotificationStore, push: AppPushStore? = null, open: (String, String) -> Unit) {
    val lang = LocalLang.current
    LaunchedEffect(store) { store.reloadIfStale() }
    LaunchedEffect(push) { push?.refresh() }
    val ps = push?.state?.collectAsState()?.value
    val settings = (store.settings.state.collectAsState().value as? LoadState.Data)?.value
    val devices = (store.devices.state.collectAsState().value as? LoadState.Data)?.value?.let { shownDevices(it, ps) }
    val value = NotifyText.rootValue(settings, devices, store.nowEpoch(), lang)
    GcListSection(header = lang.notify["notify.title"]) {
        GcListItem(lang.notify["notify.title"], value = value ?: "—", onClick = { open("notifications", "") })
    }
}

/** The device list as it is drawn and counted: this phone's row first and off while iOS refuses (pure: [PushRules.devicesFor]). */
private fun shownDevices(devices: List<NotificationDevice>, ps: PushState?): List<NotificationDevice> =
    if (ps == null) devices else PushRules.devicesFor(devices, ps.deviceId, ps.permission == PushPermission.REFUSED)

/**
 * `settings-notifications`: the page of design D79 section 2, top to bottom. [debug] `notsaved` starts a failed save for the JVM snapshots.
 * [push] (ADR 0050 A2) adds the block "In deze app"; null = a page without it (tests of the rest).
 */
@Composable
internal fun NotificationsPage(store: NotificationStore, open: (String, String) -> Unit, onBack: () -> Unit, debug: String? = null, push: AppPushStore? = null) {
    val lang = LocalLang.current
    val w = lang.notify
    LaunchedEffect(store) { store.reloadIfStale() }
    LaunchedEffect(debug) { if (debug == "notsaved") store.markFailed(NotifySection.TYPES) }
    // The page opened and left: the store reads the permission and `app-push` now, and forgets "in this visit" when it is left.
    DisposableEffect(push) {
        push?.pageOpened()
        onDispose { push?.pageClosed() }
    }
    val state by store.settings.state.collectAsState()
    val devicesState by store.devices.state.collectAsState()
    val ps = push?.state?.collectAsState()?.value
    // The skeleton stays until settings, devices and app-push have each answered or failed: the block does not appear after the rest.
    val pushKnown = push == null || ps == null || push.known(ps)
    Column(Modifier.fillMaxSize()) {
        SubBar(w["notify.title"], onBack)
        Page(maxWidth = 580.dp) {
            when (val s = state) {
                LoadState.Loading -> SkeletonPanels(w["notify.title"], listOf(60, 200, 160))
                is LoadState.Error -> LoadFailed { store.reload() }
                is LoadState.Data ->
                    if (devicesState is LoadState.Loading || !pushKnown) SkeletonPanels(w["notify.title"], listOf(60, 200, 160))
                    else NotificationsBody(store, s.value, devicesState, open, push)
            }
        }
    }
}

/**
 * The block "In deze app" (design section 2): a section with the sentence slot and at most one button. States 1, 6, 7 and 8 draw the same
 * button call, so it keeps its place; the slot keeps the height of the tallest of its sentences so nothing under it moves.
 */
@Composable
private fun AppBlock(push: AppPushStore, devices: List<NotificationDevice>, cap: Int) {
    val lang = LocalLang.current
    val w = lang.notify
    val ps by push.state.collectAsState()
    val block = PushRules.block(push.inputs(devices, ps))
    val label = push.deviceLabel
    val sentence = PushText.sentence(block, cap, ps.wasOn, label, lang)
    val reserved = PushText.reserved(block, cap, ps.wasOn, label, lang)
    val button = PushText.button(block, label, lang)
    // Focus goes to the sentence when the button goes or changes (it would be a button that is no longer there).
    val focus = remember { FocusRequester() }
    var seen by remember { mutableStateOf<PushButton?>(null) }
    LaunchedEffect(block.button) {
        val before = seen
        seen = block.button
        if (before != null && before != block.button) runCatching { focus.requestFocus() }
    }
    GcListSection(header = w["notify.app.title"], modifier = Modifier.testTag(NotifyTags.APP_BLOCK)) {
        Column(Modifier.padding(horizontal = LocalListInset.current, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Box {
                // The sentences that are not shown are laid out (the slot keeps the tallest height) but invisible and without semantics.
                reserved?.filter { it != sentence }?.forEach { other ->
                    dev.opencoach.mobile.ui.components.BreakText(other, style = Gc.type.body, color = Gc.colors.ink, modifier = Modifier.alpha(0f).clearAndSetSemantics { })
                }
                dev.opencoach.mobile.ui.components.BreakText(
                    sentence, style = Gc.type.body, color = Gc.colors.ink,
                    modifier = Modifier.testTag(NotifyTags.APP_SENTENCE).focusRequester(focus).focusable().semantics { liveRegion = LiveRegionMode.Polite },
                )
            }
            when (block.button) {
                PushButton.ENABLE -> GcButton(
                    button.orEmpty(), { push.turnOn() }, Modifier.testTag(NotifyTags.APP_BUTTON),
                    kind = ActionKind.Primary, busy = block == PushBlock.BUSY, fill = Gc.a11y.accessibilitySize,
                )
                PushButton.TO_SETTINGS -> GcButton(
                    button.orEmpty(), { push.openSettings() }, Modifier.testTag(NotifyTags.APP_BUTTON),
                    kind = ActionKind.Secondary, fill = Gc.a11y.accessibilitySize,
                )
                PushButton.NONE -> Unit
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
private fun NotificationsBody(
    store: NotificationStore, s: NotificationSettings, devicesState: LoadState<List<NotificationDevice>>, open: (String, String) -> Unit, push: AppPushStore?,
) {
    val lang = LocalLang.current
    val w = lang.notify
    val c = Gc.colors
    val failed by store.failed.collectAsState()
    val devices = (devicesState as? LoadState.Data)?.value
    val now = store.nowEpoch()
    val notSaved = lang.plan["action.notSaved"]
    val ps = push?.state?.collectAsState()?.value
    // One spoken line per change: the status line stays quiet while the block is busy and until the list was read again after the attempt.
    val spoken = push == null || ps == null || PushRules.statusSpoken(ps.phase, ps.listPending)

    // 2.0 The status line: will anything arrive? (It does not announce itself while the block below is busy or settling: one announcement at a time.)
    NotifyText.status(s, devices?.let { shownDevices(it, ps) }, now, lang)?.let { status ->
        Column {
            Text(
                status.text, style = Gc.type.body, color = c.ink,
                modifier = Modifier.padding(horizontal = 16.dp).testTag(NotifyTags.STATUS).then(if (spoken) Modifier.semantics { liveRegion = LiveRegionMode.Polite } else Modifier),
            )
            when (status.action) {
                StatusAction.RESUME -> GcButton(w["notify.resume"], { store.pause(null) }, Modifier.padding(horizontal = 16.dp))
                StatusAction.ALL_ON -> GcButton(w["notify.allOn"], { store.setEnabled(true) }, Modifier.padding(horizontal = 16.dp))
                StatusAction.NONE -> Unit
            }
        }
    }

    // 2.1 This device (ADR 0050 A2, design 2026-12-23): the block "In deze app", only while Meldingen is on and the list could be read.
    if (push != null && devices != null && PushText.showBlock(s.enabled)) AppBlock(push, devices, s.dailyCap)

    // 2.2 Apparaten: this phone's row first (and Uit while iOS refuses).
    Column {
        GcSectionHeader(
            w["notify.devices.title"],
            Modifier.savedFocus(FocusKeys.NOTIFY_DEVICES, present = devices?.map { FocusKeys.notifyDevice(it.id) }.orEmpty(), own = true),
        )
        when {
            devicesState is LoadState.Error -> LoadFailed { store.devices.reload() }
            devices != null -> {
                GcListSection {
                    if (devices.isEmpty()) {
                        Text(w["notify.devices.empty"], style = Gc.type.body, color = c.ink2, modifier = Modifier.padding(horizontal = Gc.spacing.panel, vertical = 12.dp))
                    }
                    shownDevices(devices, ps).forEach { d ->
                        val mine = PushRules.isThisPhone(d.id, ps?.deviceId)
                        GcListItem(
                            d.label, Modifier.savedFocus(FocusKeys.notifyDevice(d.id)).testTag(NotifyTags.DEVICE_PREFIX + d.id),
                            supporting = if (mine) PushRules.thisPhoneSupporting(NotifyText.failing(d), lang) else NotifyText.deviceSupporting(d, lang),
                            value = if (d.enabled) w["notify.on"] else w["notify.off"],
                            onClick = { open("notifications-device", d.id) },
                        )
                    }
                }
                if (failed == NotifySection.DEVICES) GroupNote(notSaved, polite = true)
                if (push != null && PushRules.twice(shownDevices(devices, ps), ps?.deviceId, push.deviceLabel)) {
                    GroupNote(w.w("notify.app.twice", "device" to push.deviceLabel), modifier = Modifier.padding(bottom = 8.dp).testTag(NotifyTags.APP_TWICE))
                }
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
            // ADR 0035 section 11.8 (T7): directly under "Lage energie", only when the server sent `dayCheckAt` and `hidden` does not hold `dayCheck`.
            BatteryRemind.meldingenTime(s)?.let { time ->
                val bWords = lang.batteries
                if (shownRows++ > 0) Hairline(Modifier.padding(horizontal = LocalListInset.current))
                Box(Modifier.padding(horizontal = LocalListInset.current, vertical = Gc.spacing.s4).testTag(NotifyTags.TYPE_PREFIX + "T7")) {
                    GcToggleRow(bWords["notify.type.dayCheck"], BatteryRemind.meldingenOn(s), { store.setDayCheck(it) }, supporting = bWords.fill("notify.type.dayCheck.sub", "time" to time))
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
            Hairline(Modifier.padding(horizontal = LocalListInset.current))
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
    dev.opencoach.mobile.ui.components.BreakText(w["notify.privacy"], style = Gc.type.footnote, color = c.ink2, modifier = Modifier.padding(horizontal = 16.dp))
    dev.opencoach.mobile.ui.components.BreakText(
        w["notify.privacy.app"], style = Gc.type.footnote, color = c.ink2, modifier = Modifier.padding(horizontal = 16.dp).testTag(NotifyTags.PRIVACY_APP),
    )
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
    if (!first) Hairline(Modifier.padding(horizontal = LocalListInset.current))
    Box(Modifier.padding(horizontal = LocalListInset.current, vertical = Gc.spacing.s4).testTag(NotifyTags.TYPE_PREFIX + key)) {
        GcToggleRow(w["notify.type.$key"], on, onChange, supporting = w["notify.type.$key.sub"])
    }
}

/** A time stepper in a section row: 15-minute steps, wrapping past midnight, spoken "21 uur 30". */
@Composable
private fun QuietStepper(label: String, time: String, lang: dev.opencoach.mobile.i18n.Lang, onDown: () -> Unit, onUp: () -> Unit) {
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
internal fun NotificationDevicePage(store: NotificationStore, id: String, onBack: () -> Unit, push: AppPushStore? = null, debug: String? = null) {
    val lang = LocalLang.current
    val w = lang.notify
    LaunchedEffect(store) { store.reloadIfStale() }
    val devicesState by store.devices.state.collectAsState()
    val tests by store.tests.collectAsState()
    val testing by store.testing.collectAsState()
    val failed by store.failed.collectAsState()
    LaunchedEffect(push) { push?.refresh() }
    val ps = push?.state?.collectAsState()?.value
    // This phone while iOS refuses: Uit, no test button, and the sentence that says why (ADR 0050 A2 state 5).
    val mine = push != null && PushRules.isThisPhone(id, ps?.deviceId)
    val refused = mine && ps?.permission == PushPermission.REFUSED
    val found = (devicesState as? LoadState.Data)?.value?.firstOrNull { it.id == id }?.let { if (refused) it.copy(enabled = false) else it }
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
    // This phone: the body says what stops here, and once the row is gone the phone forgets its keys (ADR 0050 A4).
    val askRemove: () -> Unit = {
        if (device != null) {
            val body = if (mine) w["notify.app.removeBody"] else w["notify.device.removeBody"]
            confirmer.ask(w.w("notify.device.removeTitle", "label" to device.label), w["notify.device.remove"], body) {
                // #145: the next device's row, else the previous one, else the list's heading.
                val listed = (devicesState as? LoadState.Data)?.value.orEmpty()
                val wish = FocusKeys.afterRemoval(listed, device, { FocusKeys.notifyDevice(it.id) }, FocusKeys.NOTIFY_DEVICES)
                store.removeDevice(device.id) {
                    if (mine) push.removedHere()
                    SavedFocus.wanted.value = wish
                    onBack()
                }
            }
        }
    }
    // The JVM snapshots: `confirm` opens the question as a tap on Verwijderen would.
    LaunchedEffect(debug, found != null) { if (debug == "confirm" && found != null) askRemove() }
    Column(Modifier.fillMaxSize()) {
        SubBar(device?.label ?: w["notify.title"], onBack)
        Page(maxWidth = 580.dp) {
            if (device == null) return@Page
            GcListSection {
                Box(Modifier.padding(horizontal = LocalListInset.current).testTag(NotifyTags.RECEIVE)) {
                    GcToggleRow(
                        w["notify.device.receive"], device.enabled, { store.setDeviceEnabled(device.id, it) },
                        // While iOS refuses, this switch could not turn anything on: the button below leads to where it can.
                        enabled = found != null && !refused,
                    )
                }
            }
            if (failed == NotifySection.DEVICES) GroupNote(lang.plan["action.notSaved"], polite = true)
            if (refused) {
                GroupNote(w.w("notify.app.blocked", "device" to push.deviceLabel), modifier = Modifier.testTag(NotifyTags.APP_BLOCKED))
                GcButton(
                    w.w("notify.app.toSettings", "device" to push.deviceLabel), { push.openSettings(goOn = false) }, Modifier.testTag(NotifyTags.APP_BUTTON),
                    kind = ActionKind.Secondary, fill = true,
                )
            }
            if (device.enabled && found != null && !refused) {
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
                        askRemove,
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
                    // #145: the profile form opened from here says PROFILE when it saves.
                    lang.weigh["profile.weighDays"], Modifier.savedFocus(FocusKeys.PROFILE).testTag(NotifyTags.WEIGH_DAYS), value = WeighText.value(s.weighDays, lang),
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
            .spokenOnce(label) { selected = chosen }
            .padding(horizontal = Gc.spacing.panel),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, style = Gc.type.body, color = c.ink, modifier = Modifier.weight(1f))
        RowTick(chosen)
    }
}
