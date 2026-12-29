package dev.opencoach.mobile.ui.screens.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.opencoach.mobile.api.CalendarFeed
import dev.opencoach.mobile.api.FeedKind
import dev.opencoach.mobile.api.FeedStatus
import dev.opencoach.mobile.api.IntegrationsResponse
import dev.opencoach.mobile.calendar.CalendarAccess
import dev.opencoach.mobile.i18n.Lang
import dev.opencoach.mobile.i18n.deviceCalendar
import dev.opencoach.mobile.i18n.plan
import dev.opencoach.mobile.state.DeviceCalendarStore
import dev.opencoach.mobile.state.FormError
import dev.opencoach.mobile.state.Msg
import dev.opencoach.mobile.state.Slot
import dev.opencoach.mobile.text.PlanText
import dev.opencoach.mobile.ui.LocalLang
import dev.opencoach.mobile.ui.components.GcListItem
import dev.opencoach.mobile.ui.components.GcListSection
import dev.opencoach.mobile.ui.components.Hairline
import dev.opencoach.mobile.ui.components.RowTick
import dev.opencoach.mobile.ui.components.gcClickable
import dev.opencoach.mobile.ui.components.spokenOnce
import dev.opencoach.mobile.ui.theme.Gc

// Settings > Koppelingen > Agenda's, the phone's part (ADR 0023 section 7, week-coach.md 11.3.1): the section "Agenda's op deze iPhone"
// above "Andere agenda's", and the checklist page `settings-links-device`. No new component: list rows, LabelValue, the profile's ✓ rows.

/** The status line of a device source: `feed.OK` words, then " · " and the stale words ([here]: this device's own `staleHere`, else `stale(label)`). */
internal fun deviceStatusLine(f: CalendarFeed, today: String?, lang: Lang, here: Boolean): String {
    val base = PlanText.feedLine(f, today, lang)
    // ADR 0023 R8: the tail belongs to an OK source only (as on the web); a FAILED or PENDING line is the plain feed line.
    if (f.status != FeedStatus.OK || !f.stale) return base
    val words = if (here) lang.deviceCalendar["calendar.device.staleHere"] else lang.deviceCalendar.w("calendar.device.stale", "label" to f.label)
    return "$base · $words"
}

/** "7 agenda's" / "1 agenda": the ticked count with the Koppelingen plural. */
private fun countWords(n: Int, lang: Lang): String =
    if (n == 1) lang.plan["settings.linksValue.calendars.one"] else PlanText.w(lang, "settings.linksValue.calendars.other", "n" to n.toString())

/** Whether the section is drawn at all: this build has EventKit. */
internal fun deviceSectionShown(device: DeviceCalendarStore?): Boolean = device != null && device.supported

/** The device sources of the list that are not this install's, device sources first (by label, then oldest first). */
internal fun otherDeviceFeeds(i: IntegrationsResponse, own: CalendarFeed?): List<CalendarFeed> =
    i.calendar.feeds.filter { it.kind == FeedKind.DEVICE && it.id != own?.id }.sortedWith(compareBy({ it.label }, { it.id }))

/**
 * The section: head, the card per state (OFF, DENIED, ON, ON stale, access withdrawn), and the intro in every state. [open] pushes the
 * checklist (`links-device`); [confirm] asks before "Niet meer gebruiken".
 */
@Composable
internal fun DeviceSection(
    device: DeviceCalendarStore,
    i: IntegrationsResponse,
    today: String,
    open: (String, String) -> Unit,
    confirm: (title: String, verb: String, message: String?, run: () -> Unit) -> Unit,
    /** The removal failed: the section's footnote says `action.notSaved` above the intro. */
    removeFailed: Boolean,
    onRemoveResult: (Boolean) -> Unit,
) {
    val lang = LocalLang.current
    val d = lang.deviceCalendar
    val st by device.state.collectAsState()
    LaunchedEffect(device) { device.refresh() }
    // ADR 0023 R4: the list loaded for this page may list this install's source under an old server address: adopt it (no second GET).
    LaunchedEffect(device, i) { device.adoptFrom(i) }
    val own = device.ownFeed(i)
    val on = st.installId != null
    // D68 step 5: back from iOS Settings with access given and no source yet, the flow goes on where it stopped (the checklist).
    var wasDenied by remember { mutableStateOf(false) }
    LaunchedEffect(st.access, on) {
        if (st.access == CalendarAccess.DENIED) wasDenied = true
        else if (st.access == CalendarAccess.FULL && wasDenied && !on) { wasDenied = false; open("links-device", "") }
    }
    val denied = st.access == CalendarAccess.DENIED
    val label = device.label
    // Three device sources already and this install has none: the card is not drawn, the footnote says why (no iOS alert for a feature that cannot be turned on).
    val full = !on && i.calendar.feeds.count { it.kind == FeedKind.DEVICE } >= 3
    Column {
        Text(
            d[if (label == "iPad") "calendar.device.titleIpad" else "calendar.device.title"],
            style = Gc.type.subhead, color = Gc.colors.ink2,
            modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 8.dp).semantics { heading() },
        )
        if (!full) GcListSection {
            if (denied) {
                // The denied line is a sentence, not a target; "Toegang geven" opens iOS Settings.
                Text(d["calendar.device.denied"], style = Gc.type.body, color = Gc.colors.ink, modifier = Modifier.padding(horizontal = Gc.spacing.panel, vertical = 12.dp))
                Hairline(Modifier.padding(start = Gc.spacing.s16))
                GcListItem(d["calendar.device.allow"], onClick = device::openSettings, chevron = false)
                if (on) {
                    Hairline(Modifier.padding(start = Gc.spacing.s16))
                    StatusRow(own, today, lang, lang.plan["model.status"])
                    Hairline(Modifier.padding(start = Gc.spacing.s16))
                    TurnOffRow(device, own, label, confirm, onRemoveResult)
                }
            } else if (!on) {
                GcListItem(
                    d["calendar.device.turnOn"], Modifier.savedFocus(FocusKeys.DEVICE_OFF),
                    onClick = { device.turnOn { open("links-device", "") } }, chevron = false,
                )
            } else {
                StatusRow(own, today, lang, lang.plan["model.status"])
                Hairline(Modifier.padding(start = Gc.spacing.s16))
                GcListItem(
                    d["calendar.device.pick"], Modifier.savedFocus(FocusKeys.DEVICE_CALENDARS),
                    value = countWords(device.tickedIds().size, lang), onClick = { open("links-device", "") },
                )
                Hairline(Modifier.padding(start = Gc.spacing.s16))
                TurnOffRow(device, own, label, confirm, onRemoveResult)
            }
        }
        if (full) GroupNote(d["err.TOO_MANY_DEVICES"])
        if (removeFailed) GroupNote(lang.plan["action.notSaved"], polite = true)
        GroupNote(d["calendar.device.intro"])
    }
}

@Composable
private fun StatusRow(own: CalendarFeed?, today: String, lang: Lang, label: String) {
    val line = own?.let { deviceStatusLine(it, today, lang, here = true) } ?: "—"
    LabelValue(label, line, square = own?.let { it.status == FeedStatus.OK && !it.stale })
}

@Composable
private fun TurnOffRow(device: DeviceCalendarStore, own: CalendarFeed?, label: String, confirm: (String, String, String?, () -> Unit) -> Unit, onResult: (Boolean) -> Unit) {
    val lang = LocalLang.current
    val d = lang.deviceCalendar
    val id = own?.id
    GcListItem(
        d["calendar.device.turnOff"], chevron = false,
        // Without the source in the list there is nothing to DELETE yet (the list is still being read).
        onClick = id?.let { feed ->
            {
                confirm(d.w("calendar.device.removeTitle", "label" to label), d["calendar.device.turnOff"], d["calendar.device.removeNote"]) {
                    // #145: "turn on" takes the place of the row that was turned off.
                    SavedFocus.wanted.value = FocusKeys.DEVICE_OFF
                    device.turnOff(feed, onResult)
                }
            }
        },
    )
}

/** `settings-links-device`: Welke agenda's tellen mee? Groups by account, the ✓ rows of the profile's meals, the all-day note under them. */
@Composable
internal fun DeviceChecklistPage(device: DeviceCalendarStore, onBack: () -> Unit, debug: String? = null) {
    val lang = LocalLang.current
    val d = lang.deviceCalendar
    val form = remember { device.refresh(); device.form().apply { focusOnSaved { FocusKeys.DEVICE_CALENDARS } } }
    LaunchedEffect(debug) {
        when (debug) {
            "none" -> { form.ticked.value.forEach(form::toggle); form.save { } }
            "error" -> form.debugState(listOf(FormError(Slot.TOP, Msg.TOO_MANY_DEVICES)))
            "saving" -> form.debugState(saving = true)
        }
    }
    val st by device.state.collectAsState()
    val ticked by form.ticked.collectAsState()
    val saving by form.saving.collectAsState()
    val c = Gc.colors
    FormPage(d["calendar.device.pick"], form, onBack) {
        // iOS Calendar's own order: the accounts as the bridge lists them, the ones that only hold subscriptions last; calendars by title inside.
        val groups = st.calendars.groupBy { it.account }.entries.sortedBy { (_, calendars) -> if (calendars.all { it.subscription }) 1 else 0 }
        groups.forEach { (account, calendars) ->
            Text(account, style = Gc.type.subhead, color = c.ink2, modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp).semantics { heading() })
            GcListSection {
                calendars.sortedBy { it.title.lowercase() }.forEachIndexed { k, cal ->
                    if (k > 0) Hairline(Modifier.padding(start = Gc.spacing.s16))
                    val on = cal.id in ticked
                    Row(
                        Modifier.fillMaxWidth().heightIn(min = Gc.spacing.row)
                            .gcClickable(role = Role.Checkbox) { if (!saving) form.toggle(cal.id) }
                            .spokenOnce(cal.title) { toggleableState = ToggleableState(on) }
                            .padding(horizontal = Gc.spacing.panel),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(cal.title, style = Gc.type.body, color = c.ink, modifier = Modifier.weight(1f))
                        RowTick(on)
                    }
                }
            }
        }
        FieldHelp(d["calendar.device.allDayNote"])
    }
}
