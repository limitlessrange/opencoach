package dev.garmincoach.mobile.ui.screens.settings

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import dev.garmincoach.mobile.api.CalendarFeed
import dev.garmincoach.mobile.api.FeedKind
import dev.garmincoach.mobile.api.FeedStatus
import dev.garmincoach.mobile.api.GarminCoachApi
import dev.garmincoach.mobile.format.deviceToday
import dev.garmincoach.mobile.i18n.deviceCalendar
import dev.garmincoach.mobile.i18n.forms
import dev.garmincoach.mobile.i18n.plan
import dev.garmincoach.mobile.i18n.v4
import dev.garmincoach.mobile.state.AdminStore
import dev.garmincoach.mobile.state.CoachNotice
import dev.garmincoach.mobile.state.CoachStore
import dev.garmincoach.mobile.state.DeviceCalendarStore
import dev.garmincoach.mobile.state.FeedForm
import dev.garmincoach.mobile.state.FormError
import dev.garmincoach.mobile.state.LoadState
import dev.garmincoach.mobile.state.MealieForm
import dev.garmincoach.mobile.state.MealieServerForm
import dev.garmincoach.mobile.state.Msg
import dev.garmincoach.mobile.state.Slot
import dev.garmincoach.mobile.text.FormText
import dev.garmincoach.mobile.text.PlanText
import dev.garmincoach.mobile.text.SettingsView
import dev.garmincoach.mobile.ui.LocalLang
import dev.garmincoach.mobile.ui.Page
import dev.garmincoach.mobile.ui.components.ActionKind
import dev.garmincoach.mobile.ui.components.GcButton
import dev.garmincoach.mobile.ui.components.GcListItem
import dev.garmincoach.mobile.ui.components.GcListSection
import dev.garmincoach.mobile.ui.components.Hairline
import dev.garmincoach.mobile.ui.components.ResultLine
import dev.garmincoach.mobile.ui.components.SetApartAction
import dev.garmincoach.mobile.ui.components.gcClickable
import dev.garmincoach.mobile.ui.theme.Gc

// Settings > Koppelingen (week-coach.md 11.2): the status rows, and every form as a pushed page. Links and tokens are secrets:
// secure fields, cleared after every attempt, never shown again (the API returns status only).

/** Whether this user is an admin: the session says so, or the setup list carries the admin-only step. */
internal fun isAdminUser(role: String?, setup: dev.garmincoach.mobile.api.SetupResponse?): Boolean =
    role == "ADMIN" || (setup?.steps?.any { it.id == "MEALIE_SERVER" } == true)

/**
 * One page of Koppelingen (redesign R8: Instellingen › Koppelingen › Agenda's | Mealie, each its own page): the bar (Compose
 * chrome), the load error with retry, the intro (or why secrets cannot be stored) and the failed-write line, then [content].
 */
@Composable
private fun LinkPage(
    title: String,
    coach: CoachStore,
    admin: AdminStore,
    isAdmin: Boolean,
    onBack: () -> Unit,
    content: @Composable androidx.compose.foundation.layout.ColumnScope.(dev.garmincoach.mobile.api.IntegrationsResponse, SettingsView.LinksRows) -> Unit,
) {
    val lang = LocalLang.current
    val c = Gc.colors
    val state by coach.integrations.state.collectAsState()
    val i = (state as? LoadState.Data)?.value
    val feedMax by coach.feedMax.collectAsState()
    val notice by coach.notice.collectAsState()
    val adminSetup = (admin.setup.state.collectAsState().value as? LoadState.Data)?.value
    LaunchedEffect(coach) { coach.integrations.reload() }
    LaunchedEffect(isAdmin) { if (isAdmin) admin.setup.reload() }
    Column(Modifier.fillMaxSize()) {
        SubBar(title, onBack)
        Page(maxWidth = 580.dp) {
            if (state is LoadState.Error) {
                Text(lang.plan["settings.loadError"], style = Gc.type.subhead, color = c.ink, modifier = Modifier.padding(horizontal = 16.dp).semantics { liveRegion = LiveRegionMode.Assertive })
                GcButton(lang.v4.retry, { coach.integrations.reload() }, kind = ActionKind.Secondary)
            }
            if (i == null) return@Page
            val envServer = adminSetup?.mealie?.managedBy == "ENV"
            val rows = SettingsView.links(i, feedMax, isAdmin, envServer)
            Text(
                if (i.secretsReady) lang.plan["settings.linksIntro"] else FormText.secretsMissing(isAdmin, i.secretsReason, lang),
                style = Gc.type.subheadRegular, color = c.ink2, modifier = Modifier.padding(horizontal = 16.dp),
            )
            if (notice == CoachNotice.FAILED) ResultLine(lang.plan["action.notSaved"], rule = false)
            if (notice == CoachNotice.DEMO_READ_ONLY) ResultLine(lang.forms["err.DEMO_READ_ONLY"], rule = false)
            content(i, rows)
        }
    }
}

/**
 * `settings-calendars` (Koppelingen › Agenda's, redesign R8 + §8.12): the ICS feeds with remove, and Agenda toevoegen › (the
 * form). The phone-calendar part (ADR 0023) is a later deliverable (R23); this page leaves room above the feeds for it.
 */
@Composable
internal fun CalendarsPage(coach: CoachStore, admin: AdminStore, isAdmin: Boolean, open: (String, String) -> Unit, onBack: () -> Unit, device: DeviceCalendarStore? = null) {
    val lang = LocalLang.current
    val confirmer = rememberConfirmer()
    val today = remember { deviceToday() }
    var removeFailed by remember { mutableStateOf(false) }
    LinkPage(lang.plan["settings.calendar"], coach, admin, isAdmin, onBack) { i, rows ->
            // ADR 0023: this install's own source is lifted into the section above the list (week-coach.md 11.3, D67).
            val section = if (deviceSectionShown(device)) device else null
            // Observed: an adoption (ADR 0023 R4) changes the install id while this list is on screen, and the old row must leave at once.
            val deviceState = section?.state?.collectAsState()
            val own = section?.ownFeed(i, deviceState?.value?.installId)
            if (section != null) {
                DeviceSection(section, i, today, open, { t, v, m, run -> confirmer.ask(t, v, m, run) }, removeFailed) { ok -> removeFailed = !ok }
            }
            Column {
                GcListSection(header = if (section != null) lang.deviceCalendar["calendar.device.others"] else lang.plan["settings.calendar"]) {
                    // Device sources first (by label, then oldest first), then the ICS feeds in server order.
                    val listed = (if (section != null) otherDeviceFeeds(i, own) else i.calendar.feeds.filter { it.kind == FeedKind.DEVICE }.sortedWith(compareBy({ it.label }, { it.id }))) +
                        i.calendar.feeds.filter { it.kind != FeedKind.DEVICE }
                    listed.forEachIndexed { k, f ->
                        if (k > 0) Hairline(Modifier.padding(start = Gc.spacing.s16))
                        // A feed row keeps its own layout: its remove verb is the row's end and a custom action (one VoiceOver stop).
                        if (f.kind == FeedKind.DEVICE) {
                            FeedRow(f, lang.deviceCalendar.w("calendar.device.rowLabel", "label" to f.label), deviceStatusLine(f, today, lang, here = false)) {
                                confirmer.ask(
                                    lang.deviceCalendar.w("calendar.device.removeTitle", "label" to f.label), lang.deviceCalendar["calendar.device.turnOff"],
                                    lang.deviceCalendar.w("calendar.device.removeNoteOther", "label" to f.label),
                                ) { coach.removeFeed(f.id) }
                            }
                        } else FeedRow(f, f.label, PlanText.feedLine(f, today, lang)) {
                            // Centred, the dialog must say which calendar goes: the title names it, the message is the consequence.
                            confirmer.ask(PlanText.w(lang, "feed.removeTitle", "name" to f.label), lang.plan["feed.remove"], lang.plan["feed.removeNote"]) { coach.removeFeed(f.id) }
                        }
                    }
                    if (rows.addFeed) GcListItem(lang.plan["settings.calendarAdd"], onClick = { open("links-feed", "") })
                }
                if (rows.feedMaxNote) GroupNote(lang.plan["settings.calendarMax"], polite = true)
                // Disabled = hidden: the help goes with the add row.
                if (rows.addFeed) GroupNote(lang.plan["settings.calendarHelp"])
            }
            ConfirmCard(confirmer)
    }
}

/** `settings-mealie` (Koppelingen › Mealie, redesign R8): status, connect / replace › (the token form), the admin's server address, unlink last. */
@Composable
internal fun MealieLinkPage(coach: CoachStore, admin: AdminStore, isAdmin: Boolean, open: (String, String) -> Unit, onBack: () -> Unit) {
    val lang = LocalLang.current
    val confirmer = rememberConfirmer()
    val today = remember { deviceToday() }
    val adminSetup = (admin.setup.state.collectAsState().value as? LoadState.Data)?.value
    LinkPage(lang.plan["settings.mealie"], coach, admin, isAdmin, onBack) { i, rows ->
            Column {
                GcListSection(header = lang.plan["settings.mealie"]) {
                    if (i.mealie.configured) {
                        GcListItem(lang.plan["settings.mealieUrl"], value = i.mealie.baseUrl ?: "—")
                        // The status keeps its state square (shape beside the word, v4 §2), so it stays the settings row that draws one.
                        Hairline(Modifier.padding(start = Gc.spacing.s16))
                        LabelValue(lang.plan["model.status"], PlanText.mealieStatusLine(i.mealie, today, lang), square = i.mealie.status == FeedStatus.OK)
                    } else GcListItem(lang.plan["model.status"], value = lang.plan["settings.linksValue.none"])
                    if (rows.mealieForm) {
                        GcListItem(lang.plan[if (i.mealie.configured) "settings.mealieReplace" else "settings.mealieConnect"], onClick = { open("links-mealie", "") })
                    }
                    if (rows.serverAddress) {
                        val shown = adminSetup?.mealie?.defaultUrl?.takeIf { it.isNotBlank() } ?: "—"
                        GcListItem(lang.plan["setup.step.MEALIE_SERVER"], supporting = shown, onClick = if (rows.serverAddressReadOnly) null else ({ open("mealie-server", "") }))
                    }
                }
                if (rows.serverAddress && rows.serverAddressReadOnly) GroupNote(lang.plan["model.env"])
                if (rows.mealieForm) GroupNote(lang.plan["settings.mealieHelp"])
            }
            ConfirmCard(confirmer)
            if (rows.mealieRemove) {
                SetApartAction(lang.plan["settings.mealieRemove"], lang.plan["settings.mealieRemoveNote"], {
                    confirmer.ask(lang.plan["settings.mealieRemoveNote"], lang.plan["settings.mealieRemove"]) { coach.removeMealie() }
                })
            }
    }
}

/** A calendar feed: its name and state, and "Verwijderen" at the end of the row. One element for VoiceOver, the verb also a custom action. */
@Composable
private fun FeedRow(f: CalendarFeed, title: String, status: String, onRemove: () -> Unit) {
    val lang = LocalLang.current
    val c = Gc.colors
    val remove = lang.plan["feed.remove"]
    Row(
        Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(start = Gc.spacing.panel).semantics(mergeDescendants = false) {
            contentDescription = "$title, $status"
            customActions = listOf(CustomAccessibilityAction(remove) { onRemove(); true })
        },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(vertical = 8.dp).clearAndSetSemantics { }) {
            Text(title, style = Gc.type.body.copy(fontWeight = FontWeight(600)), color = c.ink)
            Row(verticalAlignment = Alignment.CenterVertically) {
                StateSquare(f.status == FeedStatus.OK && !f.stale)
                Text(status, style = Gc.type.footnote, color = c.ink2, modifier = Modifier.padding(start = 6.dp))
            }
        }
        Box(
            Modifier.heightIn(min = 44.dp).gcClickable(onClick = onRemove).semantics { contentDescription = "$remove: ${f.label}" }.padding(horizontal = Gc.spacing.panel),
            contentAlignment = Alignment.Center,
        ) { Text(remove, style = Gc.type.subhead.copy(fontWeight = FontWeight(600)), color = c.ink, modifier = Modifier.clearAndSetSemantics { }) }
    }
}

/** `settings-links-feed`: Naam and the secret Link. Opslaan waits for both. */
@Composable
internal fun FeedPage(coach: CoachStore, api: GarminCoachApi, onBack: () -> Unit, debug: String? = null) {
    val lang = LocalLang.current
    val p = lang.plan
    val scope = rememberCoroutineScope()
    val form = remember { FeedForm(scope, api, coach) }
    LaunchedEffect(debug) {
        when (debug) {
            "error" -> { form.setName("Werk"); form.setLink("x"); form.debugState(listOf(FormError(Slot.LINK, Msg.INVALID_URL_FEED))) }
            "saving" -> { form.setName("Werk"); form.setLink("x"); form.debugState(saving = true) }
        }
    }
    val saving by form.saving.collectAsState()
    FormPage(p["settings.calendarAdd"], form, onBack) {
        FormTextField(p["settings.calendarName"], form.name, form::setName, enabled = !saving, capitalization = KeyboardCapitalization.Sentences, focusOnStart = true, placeholder = p["settings.calendarNamePlaceholder"])
        FormTextField(p["settings.calendarUrl"], form.link, form::setLink, enabled = !saving, error = form.errorText(Slot.LINK), secret = true, ime = ImeAction.Done, onDone = { form.save(onBack) })
        FieldHelp(p["settings.calendarHelp"])
    }
}

/** `settings-links-mealie`: Adres (prefilled) and the secret API-token. */
@Composable
internal fun MealiePage(coach: CoachStore, api: GarminCoachApi, onBack: () -> Unit, debug: String? = null) {
    val lang = LocalLang.current
    val p = lang.plan
    val scope = rememberCoroutineScope()
    val m = (coach.integrations.state.collectAsState().value as? LoadState.Data)?.value?.mealie
    val form = remember { MealieForm(scope, api, coach, m?.baseUrl) }
    LaunchedEffect(debug) {
        when (debug) {
            "error" -> { form.setToken("x"); form.debugState(listOf(FormError(Slot.TOKEN, Msg.MEALIE_TOKEN_REJECTED))) }
            "saving" -> { form.setToken("x"); form.debugState(saving = true) }
        }
    }
    val saving by form.saving.collectAsState()
    val prefilled = !m?.baseUrl.isNullOrBlank()
    FormPage(p[if (m?.configured == true) "settings.mealieReplace" else "settings.mealieConnect"], form, onBack) {
        FormTextField(p["settings.mealieUrl"], form.address, form::setAddress, enabled = !saving, error = form.errorText(Slot.ADDRESS), keyboard = KeyboardType.Uri, focusOnStart = !prefilled)
        FormTextField(p["settings.mealieToken"], form.token, form::setToken, enabled = !saving, error = form.errorText(Slot.TOKEN), secret = true, ime = ImeAction.Done, onDone = { form.save(onBack) }, focusOnStart = prefilled)
        FieldHelp(p["settings.mealieHelp"])
    }
}

/** `settings-mealie-server` (ADMIN): the server's own Mealie address; empty = no default. */
@Composable
internal fun MealieServerPage(coach: CoachStore, admin: AdminStore, api: GarminCoachApi, onBack: () -> Unit) {
    val lang = LocalLang.current
    val p = lang.plan
    val scope = rememberCoroutineScope()
    val state by admin.setup.state.collectAsState()
    LaunchedEffect(admin) { admin.setup.reload() }
    // No form (so no Opslaan) until the server's own address is known; a failed read says so with "Opnieuw".
    val setup = (state as? LoadState.Data)?.value ?: run {
        if (state is LoadState.Error) LoadFailedPage(p["setup.step.MEALIE_SERVER"], onBack) { admin.setup.reload() }
        return
    }
    val form = remember { MealieServerForm(scope, api, admin, coach, setup.mealie.defaultUrl) }
    val saving by form.saving.collectAsState()
    FormPage(p["setup.step.MEALIE_SERVER"], form, onBack) {
        FormTextField(p["settings.mealieUrl"], form.address, form::setAddress, enabled = !saving, error = form.errorText(Slot.ADDRESS), keyboard = KeyboardType.Uri, ime = ImeAction.Done, onDone = { form.save(onBack) }, focusOnStart = true)
    }
}
