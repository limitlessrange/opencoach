package dev.opencoach.mobile.ui.screens.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import dev.opencoach.mobile.ui.components.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import dev.opencoach.mobile.i18n.onboarding
import dev.opencoach.mobile.text.FunctionsText
import dev.opencoach.mobile.ui.LocalNoGarmin
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.withLink
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.semantics.error
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import dev.opencoach.mobile.api.CoachProfile
import dev.opencoach.mobile.api.CoachStatus
import dev.opencoach.mobile.api.FeedStatus
import dev.opencoach.mobile.api.FixedSession
import dev.opencoach.mobile.api.IntegrationsResponse
import dev.opencoach.mobile.api.MealSlot
import dev.opencoach.mobile.api.PlanIntensity
import dev.opencoach.mobile.api.PlannedKind
import dev.opencoach.mobile.text.SessionMinutes
import dev.opencoach.mobile.api.Weekday
import dev.opencoach.mobile.api.WeightDirection
import dev.opencoach.mobile.text.FoodText
import dev.opencoach.mobile.text.garminGoalToName
import dev.opencoach.mobile.format.DASH
import dev.opencoach.mobile.format.formatNumber
import dev.opencoach.mobile.i18n.food
import dev.opencoach.mobile.i18n.plan
import dev.opencoach.mobile.i18n.forms
import dev.opencoach.mobile.ui.components.GcTextField
import dev.opencoach.mobile.ui.components.Spinner
import dev.opencoach.mobile.i18n.settingsWords
import dev.opencoach.mobile.i18n.v4
import dev.opencoach.mobile.settings.AppSettings
import dev.opencoach.mobile.state.CoachNotice
import dev.opencoach.mobile.state.CoachStore
import dev.opencoach.mobile.state.LoadState
import dev.opencoach.mobile.state.ModelForm
import dev.opencoach.mobile.state.PickTarget
import dev.opencoach.mobile.state.PlanStore
import dev.opencoach.mobile.text.PlanText
import dev.opencoach.mobile.ui.LocalLang
import dev.opencoach.mobile.ui.LocalNativeNav
import dev.opencoach.mobile.ui.Page
import androidx.compose.foundation.rememberScrollState
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.testTag
import dev.opencoach.mobile.ui.components.Chip
import dev.opencoach.mobile.ui.components.ChipFlow
import dev.opencoach.mobile.ui.components.GcDayToggles
import dev.opencoach.mobile.ui.components.StepperLine
import dev.opencoach.mobile.ui.components.DisclosureRow
import dev.opencoach.mobile.ui.components.FailedRetry
import dev.opencoach.mobile.ui.screens.strength.TextAction
import dev.opencoach.mobile.ui.components.atFirstLine
import dev.opencoach.mobile.ui.components.markAlignment
import dev.opencoach.mobile.ui.components.gcIconSize
import dev.opencoach.mobile.ui.components.GcListSection
import dev.opencoach.mobile.ui.components.GcSegmented
import dev.opencoach.mobile.i18n.weigh
import dev.opencoach.mobile.text.WeighText
import dev.opencoach.mobile.ui.components.GcToggleRow
import dev.opencoach.mobile.ui.components.LocalListInset
import dev.opencoach.mobile.ui.components.Hairline
import dev.opencoach.mobile.ui.components.GcBarRow
import dev.opencoach.mobile.ui.components.Panel
import dev.opencoach.mobile.ui.components.RowTick
import dev.opencoach.mobile.ui.components.StepGlyph
import dev.opencoach.mobile.ui.components.Segmented
import dev.opencoach.mobile.ui.components.Track
import dev.opencoach.mobile.ui.components.gcClickable
import dev.opencoach.mobile.ui.components.spokenOnce
import dev.opencoach.mobile.ui.components.stepper
import dev.opencoach.mobile.ui.theme.Gc

// Settings > Coach, > Koppelingen and the opt-in (ADR 0021 sections 5, 6; D42-D45; docs/design/v4/week-coach.md 9-11).
// These pages live inside the settings screen (a Compose stack: the sheet's own bar stays, each page draws "‹ Instellingen").
// Koppelingen is STATUS ONLY in the app (D44): links and tokens are entered in the web app, which this page opens.

/** The bar of a pushed settings page: "‹ Instellingen" and the title. */
@Composable
internal fun SubBar(title: String, onBack: () -> Unit) {
    // Under the SwiftUI shell the page is pushed in the sheet's NavigationStack: its bar is native (D43, system §9).
    if (LocalNativeNav.current != null) return
    val lang = LocalLang.current
    // The title stays centred when it fits between the back label and the edge, else it goes on its own line under the row (GcBarRow).
    GcBarRow(title, Modifier.fillMaxWidth().padding(horizontal = Gc.spacing.gutter), leading = {
        dev.opencoach.mobile.ui.components.BackLabel(lang.dict.common.nav.settings, onBack)
    })
}

/** A form bar: Annuleren top-leading, the title, the confirming verb top-trailing (ink 640, D21). */
@Composable
internal fun FormBar(title: String, confirm: String, onCancel: () -> Unit, enabled: Boolean = true, saving: Boolean = false, cancel: String? = null, onConfirm: () -> Unit) {
    val lang = LocalLang.current
    val c = Gc.colors
    GcBarRow(title, Modifier.fillMaxWidth().padding(horizontal = Gc.spacing.gutter), leading = {
        Box(Modifier.heightIn(min = 44.dp).gcClickable(role = Role.Button, enabled = !saving, onClick = onCancel), contentAlignment = Alignment.CenterStart) {
            Text(cancel ?: lang.v4.cancel, style = Gc.type.body, color = if (saving) c.ink3 else c.ink)
        }
    }, trailing = {
        // While a save runs the spinner takes Opslaan's slot (spoken "Opslaan…").
        Box(Modifier.heightIn(min = 44.dp).gcClickable(role = Role.Button, enabled = enabled && !saving, onClick = onConfirm)
            .semantics { if (saving) contentDescription = lang.forms["form.saving"] }, contentAlignment = Alignment.CenterEnd) {
            if (saving) Spinner() else Text(confirm, style = Gc.type.body.copy(fontWeight = FontWeight(640)), color = if (enabled) c.ink else c.ink3)
        }
    })
}

// ---- Opt-in (D42) ----

/**
 * "Coach aanzetten": two labelled answers, what goes to the model and what never does, before one deliberate "Zet aan".
 * Annuleren top-leading, Zet aan top-trailing. The provider is a display name, never the adapter id (R4).
 */
@Composable
internal fun OptInPage(status: CoachStatus, onCancel: () -> Unit, onConfirm: () -> Unit, error: String? = null) {
    val lang = LocalLang.current
    val c = Gc.colors
    Column(Modifier.fillMaxSize().background(c.bg)) {
        // Native shell: a .medium sheet with Annuleren and Zet aan in its own bar.
        if (LocalNativeNav.current == null) FormBar(lang.plan["optin.title"], lang.plan["optin.confirm"], onCancel, onConfirm = onConfirm)
        Page(maxWidth = 580.dp) { OptInBody(status, error) }
    }
}

/**
 * The consent card's content (the same in the sheet and, in the onboarding flow, inline in step 3): the lead, what goes along, what does
 * not, what never does, the note. ADR 0033 section 3.4 (D93): the list is composed from what the server says goes along (`coachSends`),
 * then "Staat uit" names what does not; with nothing known (not read, a failed read) the card says what it said before.
 */
@Composable
internal fun OptInBody(status: CoachStatus, error: String? = null) {
    val lang = LocalLang.current
    val c = Gc.colors
    val known by (LocalNoGarmin.current?.functions?.known ?: kotlinx.coroutines.flow.MutableStateFlow(null)).collectAsState()
    val sends = FunctionsText.sends(known, lang) ?: lang.plan["optin.sends"]
    val offList = FunctionsText.offList(known, lang)
    // B5 (system.md 15.2): the labels of the card are one group, one column as wide as the longest label plus 12.
    val labels = listOfNotNull(lang.plan["optin.sendsLabel"], if (offList != null) lang.onboarding["optin.offLabel"] else null, lang.plan["optin.neverLabel"])
    val column = dev.opencoach.mobile.ui.components.labelColumnWidth(labels, Gc.type.subhead)
    Column(verticalArrangement = Arrangement.spacedBy(Gc.spacing.s12)) {
        Text(FunctionsText.weekText(weekIsOn(), "optin.lead", lang, "provider" to PlanText.providerName(status, lang)), style = Gc.type.body, color = c.ink)
        Answer(lang.plan["optin.sendsLabel"], sends, column, first = true)
        if (offList != null) Answer(lang.onboarding["optin.offLabel"], offList, column)
        Answer(lang.plan["optin.neverLabel"], lang.plan["optin.never"], column)
        Text(FunctionsText.offNote(known, lang), style = Gc.type.subheadRegular, color = c.ink2)
        if (error != null) Text(error, style = Gc.type.subhead, color = c.ink, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
    }
}

/** A label/value pair as Past / Liever niet on Vandaag: the label 560 ink2, the value ink. */
@Composable
private fun Answer(label: String, value: String, column: androidx.compose.ui.unit.Dp, first: Boolean = false) {
    // At an accessibility size the label sits over the value: an 86 dp column would break "Staat uit" and every long word inside it. The stacked
    // pairs get air between them (A10), else a value runs into the next label at line spacing.
    if (Gc.a11y.accessibilitySize) {
        Column(Modifier.fillMaxWidth().padding(top = if (first) 0.dp else Gc.spacing.s8).semantics(mergeDescendants = true) { }) {
            Text(label, style = Gc.type.subhead, color = Gc.colors.ink2)
            Text(value, style = Gc.type.subheadRegular, color = Gc.colors.ink)
        }
        return
    }
    Row(Modifier.fillMaxWidth().semantics(mergeDescendants = true) { }, verticalAlignment = Alignment.Top) {
        Text(label, style = Gc.type.subhead, color = Gc.colors.ink2, modifier = Modifier.width(column))
        Text(value, style = Gc.type.subheadRegular, color = Gc.colors.ink, modifier = Modifier.weight(1f))
    }
}

// ---- Settings > Coach (D43, D45) ----

/** Settings > Coach: the toggle, the note, "Wat de coach van je weet" read first, "Aanpassen" opens the form. */
@Composable
internal fun CoachSettingsPage(
    coach: CoachStore, plan: PlanStore?, open: (String, String) -> Unit, startPage: String = "", onBack: () -> Unit, focus: String? = null,
    /** ADR 0026: the workout builder's store; null leaves the Workouts and Focus groups out. */
    builder: dev.opencoach.mobile.state.WorkoutStore? = null,
) {
    val lang = LocalLang.current
    val confirmer = rememberConfirmer()
    val connection = (coach.connection.state.collectAsState().value as? LoadState.Data)?.value
    val c = Gc.colors
    val native = LocalNativeNav.current
    val integrations = (coach.integrations.state.collectAsState().value as? LoadState.Data)?.value
    val profile = (coach.profile.state.collectAsState().value as? LoadState.Data)?.value
    val notice by coach.notice.collectAsState()
    val again by coach.again.collectAsState()
    val weightNow = (plan?.weight?.state?.collectAsState()?.value as? LoadState.Data)?.value
    val garminGoal = weightNow?.takeIf { it.goalSource == dev.opencoach.mobile.api.GoalSource.GARMIN }?.goalKg
    val garminDiffers = garminGoalToName(weightNow) // ADR 0040 R4.2: the saved state from the weight response
    val active = activeFunctions()
    // `startPage` is a debug start for screenshots: "edit" (the form) or "fixed" (its sub-form), "optin" (the sheet).
    var page by rememberSaveable { mutableStateOf(if (startPage == "edit" || startPage == "fixed") "edit" else "read") }
    var optIn by rememberSaveable { mutableStateOf(startPage == "optin") }
    LaunchedEffect(coach) { coach.clearNotice(); coach.reload(); plan?.weight?.reload() }
    val status = integrations?.coach
    if (optIn && status != null) {
        OptInPage(status, onCancel = { optIn = false }, onConfirm = { coach.setEnabled(true); optIn = false })
        return
    }
    if (page == "edit" && profile != null) {
        ProfileForm(coach, profile, garminGoal, startFixed = startPage == "fixed", onClose = { page = "read" }, focus = focus, weightKg = weightNow?.avg7Kg, garminDiffers = garminDiffers)
        return
    }
    Column(Modifier.fillMaxSize()) {
        SubBar(lang.plan["settings.coach"], onBack)
        Page(maxWidth = 580.dp) {
            // The track is hidden (not greyed) while no model is set up.
            if (status != null && status.available) {
                // Design pass S8 (redesign.md §8.11): a labelled switch row "Coach". It shows the coach's real state: turning it on asks
                // first (the opt-in), and the switch only flips once the coach is on (D42); turning it off is immediate.
                GcListSection {
                    Box(Modifier.padding(horizontal = LocalListInset.current)) {
                        GcToggleRow(
                            lang.plan["settings.coach"], status.enabled,
                            { on -> if (on) { if (native != null) native.navigate("optin", "") else optIn = true } else coach.setEnabled(false) },
                        )
                    }
                }
            }
            if (status != null) Text(PlanText.coachNote(status, lang, weekIsOn()), style = Gc.type.footnote, color = c.ink2, modifier = Modifier.padding(start = 16.dp))
            notice?.let { n -> NoticeLine(n, status, lang, again) }
            if (coach.integrations.state.collectAsState().value is LoadState.Error) {
                Text(lang.plan["settings.loadError"], style = Gc.type.subhead, color = c.ink, modifier = Modifier.padding(horizontal = 16.dp).semantics { liveRegion = LiveRegionMode.Assertive })
                dev.opencoach.mobile.ui.components.GcButton(lang.v4.retry, { coach.integrations.reload() }, kind = dev.opencoach.mobile.ui.components.ActionKind.Secondary)
            }
            ModelGroup(coach, open)
            // At an accessibility size the verb stands under the title, on its left edge: beside it both words were a column of one word each (#327).
            val ax = Gc.a11y.accessibilitySize
            val title: @Composable (Modifier) -> Unit = { m -> Text(lang.plan["profile.title"], style = Gc.type.subhead, color = c.ink2, modifier = m.semantics { heading() }) }
            val verb: @Composable () -> Unit = {
                if (profile != null) Box(Modifier.savedFocus(FocusKeys.PROFILE).heightIn(min = 44.dp).gcClickable(role = Role.Button) { SavedFocus.drop(); coach.beginEdit(); if (native != null) native.navigate("settings-coach-edit", "") else page = "edit" }, contentAlignment = if (ax) Alignment.CenterStart else Alignment.CenterEnd) {
                    Text(lang.plan["profile.edit"], style = Gc.type.subhead.copy(fontWeight = FontWeight(600)), color = c.accentText)
                }
            }
            if (ax) Column(Modifier.fillMaxWidth().padding(top = Gc.spacing.s8, start = 16.dp)) { title(Modifier); verb() }
            else Row(Modifier.fillMaxWidth().padding(top = Gc.spacing.s8, start = 16.dp), verticalAlignment = Alignment.CenterVertically) { title(Modifier.weight(1f)); verb() }
            if (profile != null) {
                // ADR 0040 R4.2: the Garmin notes sit inside the panel, directly under the Streefgewicht value (as on the web); never both (R2 needs the profile goal to win).
                Panel(padding = false) { ProfileRead(profile, garminGoal, garminDiffers) }
                if (!profile.intakeDone) Text(lang.plan["profile.intakeNote"], style = Gc.type.footnote, color = c.ink2, modifier = Modifier.padding(horizontal = 16.dp))
            }
            // ADR 0022 F15.7c: the fixed meals, a row each (the editor is a pushed form page).
            // ADR 0033 E51: the Vaste maaltijden group goes with Eten.
            if (profile != null && active.food) FixedMealsGroup(profile, open)
            // ADR 0026 section 4: the person's own workouts (open = the workout page, a pushed page of its own) and the coach's focus.
            if (builder != null) {
                WorkoutsGroup(
                    builder,
                    onOpen = { id -> if (native != null) native.navigate("workout-template", "$id") else open("workout-template", "$id") },
                    onEdit = { id -> open("workout-edit", "$id") },
                )
                FocusGroup(builder)
            }
            // D50: "Taalmodel ontkoppelen" is the last thing on the page; a native confirm first (D52).
            ConfirmCard(confirmer)
            if (dev.opencoach.mobile.text.SettingsView.model(connection).remove) {
                // E50: with Weekplan off the note does not say the coach stops planning.
                val removeNote = FunctionsText.weekText(weekIsOn(), "model.removeNote", lang)
                dev.opencoach.mobile.ui.components.SetApartAction(lang.plan["model.remove"], removeNote, {
                    confirmer.ask(removeNote, lang.plan["model.remove"]) {
                        SavedFocus.wanted.value = FocusKeys.after(FocusKeys.MODEL_LINKED, FocusKeys.MODEL)
                        coach.removeModel()
                    }
                })
            }
        }
    }
}

/**
 * "Taalmodel" (R16, R32): the model and the state of the link as label/value rows; "Taalmodel koppelen / Koppeling wijzigen"
 * pushes the form. A link managed by the server configuration (the owner's ENV) is read-only with one foot line.
 */
@Composable
private fun ColumnScope.ModelGroup(coach: CoachStore, open: (String, String) -> Unit) {
    val lang = LocalLang.current
    val conn = (coach.connection.state.collectAsState().value as? LoadState.Data)?.value
    val notice by coach.notice.collectAsState()
    val rows = dev.opencoach.mobile.text.SettingsView.model(conn)
    val today = remember { dev.opencoach.mobile.format.deviceToday() }
    Group(lang.plan["model.title"]) {
        Panel(padding = false) {
            if (conn != null && rows.linked) {
                LabelValue(lang.plan["model.model"], PlanText.modelLine(conn, lang))
                Hairline(Modifier.padding(horizontal = Gc.spacing.panel))
                // R39.5: the backup, read-only here (and the only place an ENV-managed link shows it).
                LabelValue(lang.plan["model.fallback"], conn.fallbackModel?.takeIf { it.isNotBlank() } ?: "—")
                // ADR 0043 section 7: what the coach costs per month, after Reservemodel (also for a server-managed link).
                CostSummaryRow(conn)
                Hairline(Modifier.padding(horizontal = Gc.spacing.panel))
                LabelValue(lang.plan["model.status"], PlanText.modelStatus(conn, today, lang), square = conn.lastCheck?.ok == true)
            }
            if (rows.connectRow) {
                if (rows.linked) Hairline(Modifier.padding(horizontal = Gc.spacing.panel))
                dev.opencoach.mobile.ui.components.GcListItem(
                    lang.plan[if (rows.linked) "model.change" else "model.connect"],
                    Modifier.savedFocus(FocusKeys.MODEL, present = if (rows.linked) listOf(FocusKeys.MODEL_LINKED) else emptyList()).padding(horizontal = Gc.spacing.panel),
                    onClick = { open("coach-model", "") },
                )
            }
        }
        if (rows.envNote) GroupNote(lang.plan["model.env"])
        if (notice == CoachNotice.MODEL_SAVED) GroupNote(lang.plan["model.saved"], polite = true)
    }
}

/**
 * `settings-coach-model`: Soort (a preset only fills Adres and Naam), Adres, Model, Naam (Anders only), API-sleutel (secure).
 * Opslaan checks on tap and validates against the model server before it stores (R15.3).
 */
@Composable
internal fun ModelFormPage(coach: CoachStore, api: dev.opencoach.mobile.api.OpenCoachApi, isAdmin: Boolean, onBack: () -> Unit, onOpen: (String, String) -> Unit, debug: String? = null) {
    val lang = LocalLang.current
    val p = lang.plan
    val integrations = (coach.integrations.state.collectAsState().value as? LoadState.Data)?.value
    val connState by coach.connection.state.collectAsState()
    LaunchedEffect(coach) { if (coach.connection.state.value is LoadState.Loading) coach.connection.reload() }
    // No form (so no Opslaan) until the current link is known; a failed read says so with "Opnieuw".
    val loaded = connState as? LoadState.Data ?: run {
        if (connState is LoadState.Error) LoadFailedPage(p["model.title"], onBack) { coach.connection.reload() }
        return
    }
    val opening = loaded.value
    // The form lives on the store (a scope of its own, R34): the list page is pushed over this page and reads the same form.
    // A page that is only covered by it (the Compose chrome replaces it) finds its form again while `picking`; any other
    // arrival starts a new form (the old one, if any, is released).
    val form = remember { (coach.modelForm.value?.takeIf { it.picking } ?: coach.newModelForm(opening, p["model.preset.ollama"])).apply { focusOnSaved { FocusKeys.MODEL } } }
    androidx.compose.runtime.DisposableEffect(form) {
        onDispose { if (!form.picking && coach.modelForm.value === form) coach.releaseModelForm() }
    }
    val leave by form.leave.collectAsState()
    // ENV_MANAGED on the list call: back to Coach, which has re-read the connection.
    LaunchedEffect(leave) { if (leave) onBack() }
    LaunchedEffect(debug) {
        when (debug) {
            "error" -> { form.setModel("gemini-2.5-flash"); form.debugState(listOf(dev.opencoach.mobile.state.FormError(dev.opencoach.mobile.state.Slot.ADDRESS, dev.opencoach.mobile.state.Msg.INVALID_URL_MODEL))) }
            "saving" -> { form.setModel("gemini-2.5-flash"); form.debugState(saving = true) }
            "picked" -> { form.setKey("demo"); form.setModel("gemini-2.5-pro") }
            "longid" -> { form.setKey("demo"); form.setModel("llama3.1:70b-instruct-q4_K_M-with-a-long-suffix-for-the-test") }
            "other" -> form.chooseOther()
            "perplexity" -> form.choosePreset(dev.opencoach.mobile.state.ModelPreset.PERPLEXITY)
            "perplexitykeyneeded" -> { form.choosePreset(dev.opencoach.mobile.state.ModelPreset.PERPLEXITY); form.debugState(listOf(dev.opencoach.mobile.state.FormError(dev.opencoach.mobile.state.Slot.KEY, dev.opencoach.mobile.state.Msg.KEY_NEEDED))) }
            "fallback" -> { form.setKey("demo"); form.setModel("gemini-2.5-pro"); form.setFallback("gemini-2.5-flash") }
            "fallbackother" -> { form.setKey("demo"); form.setModel("gemini-2.5-pro"); form.openPicker(PickTarget.FALLBACK) {}; form.chooseOther() }
            "estimate" -> { form.setKey("demo"); form.setModel("gemini-3.1-flash-lite") }
            "priceerror" -> { form.setInPrice("0,30"); form.debugState(listOf(dev.opencoach.mobile.state.FormError(dev.opencoach.mobile.state.Slot.PRICE, dev.opencoach.mobile.state.Msg.PRICE_BOTH))) }
            "loading", "nomodels" -> { form.setKey("demo"); form.openPicker {} }
        }
    }
    val saving by form.saving.collectAsState()
    val preset by form.preset.collectAsState()
    val url by form.url.collectAsState()
    val model by form.model.collectAsState()
    val key by form.key.collectAsState()
    val freeText by form.freeText.collectAsState()
    val noModels by form.noModels.collectAsState()
    val listState by form.list.collectAsState()
    val words = ErrorWords(admin = isAdmin, secretsReason = integrations?.secretsReason)
    val presets = ModelPresetUi.entries
    val native = dev.opencoach.mobile.ui.LocalNativeNav.current
    val uri = LocalUriHandler.current
    FormPage(p[if (form.linked) "model.change" else "model.connect"], form, onBack, words) {
        // D66 / R35: Soort, Adres, Naam (Anders), API-sleutel, Model.
        // R48 design review: four kinds do not fit one row on a phone; wrapped by label width they became two tracks of two that read as
        // two separate controls. Below 480 pt (every iPhone, iPad split view) they stack as one track, one kind a row, like the web's
        // `.cm-kind` below 30rem; wider (the iPad form column, ~500 pt) they stay one row.
        androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxWidth()) {
            dev.opencoach.mobile.ui.components.GcSegmented(
                presets.map { p[it.word] }, presets.indexOfFirst { it.preset == preset }.takeIf { it >= 0 }, { form.choosePreset(presets[it].preset) },
                question = p["model.kind"], enabled = !saving, columns = if (maxWidth < 480.dp) 1 else null,
            )
        }
        val perplexity = preset == dev.opencoach.mobile.state.ModelPreset.PERPLEXITY
        // R48: with Perplexity the address is the preset's; its row (and the name row) are not shown.
        if (preset.showsAddress) FormTextField(p["model.url"], form.url, form::setUrl, enabled = !saving, error = form.errorText(dev.opencoach.mobile.state.Slot.ADDRESS, words), keyboard = KeyboardType.Uri)
        if (preset == dev.opencoach.mobile.state.ModelPreset.OTHER) FormTextField(p["model.name"], form.name, form::setName, enabled = !saving, capitalization = androidx.compose.ui.text.input.KeyboardCapitalization.Sentences)
        // `model.keySet` only while the stored key could still be kept (R29.3: scheme, host and port unchanged).
        FormTextField(
            p["model.key"], form.key, form::setKey, enabled = !saving, error = form.errorText(dev.opencoach.mobile.state.Slot.KEY, words), secret = true,
            help = if (url.isNotEmpty() && form.keyKept) p["model.keySet"] else null,
        )
        if (perplexity) {
            FieldHelp(p["model.keyHelp.perplexity"])
            val open = { if (native != null) native.navigate("safari", PERPLEXITY_CONSOLE_URL) else uri.openUri(PERPLEXITY_CONSOLE_URL) }
            // R48.6.4: a whole row (44 pt at least), the words underlined, then the "opens elsewhere" mark (GarminPages' hint).
            // The same row as the guide in Veiligheid: at an accessibility size the words fill the row (weight) and the mark stands at the FIRST line.
            val ax = Gc.a11y.accessibilitySize
            DisclosureRow(
                Modifier.fillMaxWidth().heightIn(min = 44.dp).testTag("perplexity-key-link")
                    .gcClickable(role = Role.Button, onClick = open).padding(horizontal = 16.dp),
            ) {
                Text(p["model.keyLink.perplexity"], style = Gc.type.footnote, color = Gc.colors.ink, fontWeight = FontWeight(600), textDecoration = androidx.compose.ui.text.style.TextDecoration.Underline, modifier = Modifier.weight(1f, fill = ax))
                Box(Modifier.padding(start = 4.dp).then(if (ax) Modifier.atFirstLine(Gc.type.footnote, 16.dp) else Modifier).testTag("perplexity-key-link.out")) { ExternalMark() }
            }
        }
        // One control per value: the picker box, or after "Ander model..." and after a failed load the text input.
        if (freeText) {
            FormTextField(
                p["model.model"], form.model, form::setModel, enabled = !saving, error = form.errorText(dev.opencoach.mobile.state.Slot.MODEL, words), keyboard = KeyboardType.Ascii,
                focusOnStart = form.focusFree, help = if (noModels) p["model.noModels"] else null,
                ime = androidx.compose.ui.text.input.ImeAction.Done, onDone = { form.save(onBack) },
            )
        } else {
            val keyFirst = key.isEmpty() && form.keyFirst
            ModelPickerField(
                label = p["model.model"], value = model.trim(), placeholder = p["model.pick"], loadingWord = p["model.loadingModels"], focusKey = FocusKeys.MODEL_FIELD,
                loading = listState == dev.opencoach.mobile.state.ModelList.LOADING, keyFirstHelp = if (key.isEmpty() && form.showsKeyFirstHint) p["model.keyFirst"] else null,
                enabled = !keyFirst && !saving, error = form.errorText(dev.opencoach.mobile.state.Slot.MODEL, words),
                // R48.6.2: with Perplexity the values are already chosen, in normal ink; R49.2: without a key the line says why the row does not open.
                hint = if (perplexity) p[if (keyFirst) "model.chosenKeyFirst" else "model.chosenForYou"] else null,
            ) { form.openPicker(PickTarget.MODEL) { form.picking = true; onOpen("coach-model-pick", "") } }
        }
        // R39.5: Reservemodel after Model, with its hint under it; the same list, loading and failure states (one load serves both).
        val fallback by form.fallback.collectAsState()
        val fallbackFree by form.fallbackFree.collectAsState()
        if (fallbackFree || listState == dev.opencoach.mobile.state.ModelList.FAILED) {
            FormTextField(
                p["model.fallback"], form.fallback, form::setFallback, enabled = !saving, keyboard = KeyboardType.Ascii,
                focusOnStart = form.focusFallback, help = p["model.fallbackHint"],
                ime = androidx.compose.ui.text.input.ImeAction.Done, onDone = { form.save(onBack) },
            )
        } else {
            val keyFirst = key.isEmpty() && form.keyFirst
            ModelPickerField(
                label = p["model.fallback"], value = fallback.trim(), placeholder = p["model.fallbackNone"], loadingWord = p["model.loadingModels"], focusKey = FocusKeys.FALLBACK_FIELD,
                loading = listState == dev.opencoach.mobile.state.ModelList.LOADING, keyFirstHelp = null,
                enabled = !keyFirst && !saving, error = null, hint = p["model.fallbackHint"],
            ) { form.openPicker(PickTarget.FALLBACK) { form.picking = true; onOpen("coach-model-pick", "") } }
        }
        // ADR 0043 section 7: the model's price (empty = the built-in price) and, under it, what the model being picked would cost.
        PriceGroup(form, opening, saving, words) { form.save(onBack) }
        CostEstimate(form)
    }
}

/**
 * The Model picker as a form field (D66): label above (never shrinks), a `surface2` box with a 1 pt edge holding the value
 * (wraps) or `model.pick`, and a trailing ›. While the list loads the box shows the spinner and `model.loadingModels` in
 * place; nothing opens before the list is there. Not tappable (and no button) when the key is asked first.
 */
@Composable
private fun ModelPickerField(
    label: String, value: String, placeholder: String, loadingWord: String, loading: Boolean, keyFirstHelp: String?, enabled: Boolean, error: String?,
    hint: String? = null, focusKey: String, onClick: () -> Unit,
) {
    val c = Gc.colors
    Column(Modifier.fillMaxWidth()) {
        Text(label, style = Gc.type.subhead, color = c.ink2, modifier = Modifier.padding(start = 16.dp, bottom = 4.dp).clearAndSetSemantics { })
        Row(
            Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(Gc.shapes.control).background(c.surface2)
                .border(if (error != null) 2.dp else 1.dp, if (error != null) c.ink else c.edge, Gc.shapes.control)
                .savedFocus(focusKey)
                .then(if (enabled && !loading) Modifier.gcClickable(role = Role.Button, shape = Gc.shapes.control, onClick = onClick) else Modifier)
                .clearAndSetSemantics { contentDescription = listOfNotNull(label, if (loading) loadingWord else value.ifEmpty { placeholder }, keyFirstHelp).joinToString(", "); if (enabled && !loading) role = Role.Button; if (error != null) error(error) }
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = markAlignment(),
        ) {
            if (loading) {
                Spinner(Modifier.atFirstLine(Gc.type.body, gcIconSize(15.dp)))
                Text(loadingWord, style = Gc.type.body, color = c.ink2, modifier = Modifier.padding(start = 8.dp).weight(1f).semantics { liveRegion = LiveRegionMode.Polite })
            } else {
                Text(value.ifEmpty { placeholder }, style = Gc.type.body, color = if (value.isEmpty() || keyFirstHelp != null) c.ink2 else c.ink, modifier = Modifier.weight(1f))
                if (enabled) Text("  ›", style = Gc.type.takeaway, color = c.ink3)
            }
        }
        if (error != null) dev.opencoach.mobile.ui.components.ResultLine(error, Modifier.padding(start = 16.dp, end = 16.dp), rule = false)
        if (keyFirstHelp != null) Box(Modifier.padding(top = 4.dp)) { FieldHelp(keyFirstHelp) }
        if (hint != null) Box(Modifier.padding(top = 4.dp)) { FieldHelp(hint) }
    }
}

/**
 * `settings-coach-model-pick` (R34): the provider's models, searchable; the current value is marked, the last row is
 * "Ander model...". Under the SwiftUI shell this page is native (`.searchable`); this is the Compose chrome's.
 */
@Composable
internal fun ModelPickPage(coach: CoachStore, onBack: () -> Unit, debug: String? = null) {
    val p = LocalLang.current.plan
    // `!demo` (JVM snapshots start on this page, so no form page made the form): a Gemini form with a key typed and a model set.
    // `!demo-fallback` is the same for the Reservemodel row (R39.5): "Geen" first.
    if ((debug == "demo" || debug == "demo-fallback") && coach.modelForm.value == null) {
        remember {
            coach.newModelForm((coach.connection.state.value as? LoadState.Data)?.value, p["model.preset.ollama"]).also {
                it.setKey("demo"); it.setModel("gemini-2.5-pro"); it.picking = true
                it.openPicker(if (debug == "demo-fallback") PickTarget.FALLBACK else PickTarget.MODEL) {}
            }
        }
    }
    // The list opens only after the form loaded it (D66), so there is always a form and a list; no form = nothing to pick.
    val form = coach.modelForm.collectAsState().value ?: run { LaunchedEffect(Unit) { onBack() }; return }
    androidx.compose.runtime.DisposableEffect(form) { onDispose { form.picking = false } }
    val state by form.list.collectAsState()
    val models by form.models.collectAsState()
    val backup = form.pickTarget == PickTarget.FALLBACK
    val modelValue by form.model.collectAsState()
    val fallbackValue by form.fallback.collectAsState()
    val current = if (backup) fallbackValue else modelValue
    val query = remember { kotlinx.coroutines.flow.MutableStateFlow("") }
    val q by query.collectAsState()
    Column(Modifier.fillMaxSize()) {
        SubBar(p[if (backup) "model.fallback" else "model.model"], onBack)
        Page(maxWidth = 580.dp) {
            FormTextField(p["model.search"], query, { query.value = it }, placeholder = p["model.search"])
            if (state == dev.opencoach.mobile.state.ModelList.READY) {
                Panel(padding = false) {
                    // R39.5: the Reservemodel list starts with "Geen" (no backup).
                    if (backup) {
                        ModelChoiceRow(p["model.fallbackNone"], selected = current.isBlank()) { form.pickNone(); focusOnPicked(form); onBack() }
                        Hairline(Modifier.padding(horizontal = Gc.spacing.panel))
                    }
                    models.let { form.visibleModels(q) }.forEach { id ->
                        ModelChoiceRow(id, selected = id == current.trim()) { form.pick(id); focusOnPicked(form); onBack() }
                        Hairline(Modifier.padding(horizontal = Gc.spacing.panel))
                    }
                    dev.opencoach.mobile.ui.components.GcListItem(p["model.other"], Modifier.padding(horizontal = Gc.spacing.panel), onClick = { form.chooseOther(q); onBack() })
                }
            } else {
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp).semantics { liveRegion = LiveRegionMode.Polite }, verticalAlignment = markAlignment(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Spinner(Modifier.atFirstLine(Gc.type.subheadRegular, gcIconSize(15.dp)))
                    Text(p["model.loadingModels"], style = Gc.type.subheadRegular, color = Gc.colors.ink2)
                }
            }
        }
    }
}

/** #145: the focus goes to the box the picked model fills; the native list says it too (`ModelPickerPick`). */
internal fun focusOnPicked(form: ModelForm) {
    SavedFocus.wanted.value = if (form.pickTarget == PickTarget.FALLBACK) FocusKeys.FALLBACK_FIELD else FocusKeys.MODEL_FIELD
}

@Composable
private fun ModelChoiceRow(id: String, selected: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = Gc.spacing.row).gcClickable(role = Role.RadioButton, onClick = onClick)
            .clearAndSetSemantics { contentDescription = id; role = Role.RadioButton; this.selected = selected }.padding(horizontal = Gc.spacing.panel, vertical = 6.dp),
        verticalAlignment = markAlignment(),
    ) {
        Text(id, style = Gc.type.body, color = Gc.colors.ink, modifier = Modifier.weight(1f))
        if (selected) StateSquare(true, Modifier.atFirstLine(Gc.type.body, gcIconSize(8.dp)))
    }
}

/** R48: where a Perplexity key is made (opens outside the app). */
const val PERPLEXITY_CONSOLE_URL = "https://console.perplexity.ai"

private enum class ModelPresetUi(val preset: dev.opencoach.mobile.state.ModelPreset, val word: String) {
    GEMINI(dev.opencoach.mobile.state.ModelPreset.GEMINI, "model.preset.gemini"),
    PERPLEXITY(dev.opencoach.mobile.state.ModelPreset.PERPLEXITY, "model.preset.perplexity"),
    OLLAMA(dev.opencoach.mobile.state.ModelPreset.OLLAMA, "model.preset.ollama"),
    OTHER(dev.opencoach.mobile.state.ModelPreset.OTHER, "model.preset.other"),
}

/** The page that does one setup step (R32, D52): the form for every secret step, the Coach page for COACH_ON. */
private fun stepPage(id: String): String = when (id) {
    "GARMIN_KEY" -> "garmin-key"
    "MEALIE_SERVER" -> "mealie-server"
    "MEALIE_TOKEN" -> "links-mealie"
    "CALENDAR" -> "links-feed"
    "COACH_MODEL" -> "coach-model"
    // ADR 0021 R15.4, ADR 0022 F23 (D77 section 2.2): the goal step opens the profile form at the direction control (people with the coach off too).
    "GOAL" -> "coach-edit"
    else -> "coach"
}

/** The argument of [stepPage]: the GOAL step focuses the direction control ([PROFILE_FOCUS_PACE]). */
internal fun stepArg(id: String): String = if (id == "GOAL") PROFILE_FOCUS_PACE else ""

/**
 * "Aan de slag" (R15.4, R16.6, R32): the first-time setup as a checklist. Every open step is "Instellen ›" and pushes the form
 * that does it; the page is read again whenever a form has saved, so the row turns "klaar" without a refresh.
 */
@Composable
internal fun SetupPage(coach: CoachStore, onOpen: (String, String) -> Unit, onBack: () -> Unit) {
    val lang = LocalLang.current
    val c = Gc.colors
    val state by coach.setup.state.collectAsState()
    LaunchedEffect(coach) { coach.setup.reload() }
    Column(Modifier.fillMaxSize()) {
        SubBar(lang.plan["setup.title"], onBack)
        Page(maxWidth = 580.dp) {
            Text(FunctionsText.weekText(weekIsOn(), "setup.lede", lang), style = Gc.type.subheadRegular, color = c.ink2, modifier = Modifier.padding(horizontal = 16.dp))
            when (val s = state) {
                is LoadState.Error -> {
                    Text(lang.plan["settings.loadError"], style = Gc.type.subhead, color = c.ink, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Assertive })
                    dev.opencoach.mobile.ui.components.GcButton(lang.v4.retry, { coach.setup.reload() }, kind = dev.opencoach.mobile.ui.components.ActionKind.Secondary)
                }
                is LoadState.Data -> {
                    Panel(padding = false) {
                        s.value.steps.forEachIndexed { i, step ->
                            if (i > 0) Hairline(Modifier.padding(horizontal = Gc.spacing.panel))
                            val row = Modifier.fillMaxWidth().heightIn(min = Gc.spacing.row).then(
                                if (step.done) Modifier else Modifier.gcClickable(role = Role.Button) { coach.clearNotice(); if (step.id == "GOAL" && coach.profile.state.value is LoadState.Data) coach.beginEdit(); onOpen(stepPage(step.id), stepArg(step.id)) },
                            ).clearAndSetSemantics { contentDescription = PlanText.setupStep(step.id, lang) + ", " + (if (step.done) lang.plan["setup.done"] else lang.plan["setup.open"]); if (!step.done) role = Role.Button }.padding(horizontal = Gc.spacing.panel, vertical = 8.dp)
                            val state = if (step.done) lang.plan["setup.done"] else lang.plan["setup.open"]
                            // At an accessibility size the name has the line and its state stands under it on its left edge ("Instellen ›" beside it left the
                            // names in syllables, #323); the square of "klaar" at the first line of its words.
                            if (Gc.a11y.accessibilitySize) Column(row) {
                                Text(PlanText.setupStep(step.id, lang), style = Gc.type.body, color = c.ink)
                                // "Instellen ›" keeps its sign and the filled "klaar" its square, on one line under the name.
                                if (step.done) StateLine(true, state, Gc.type.subheadRegular, c.ink2)
                                else Text("$state ›", style = Gc.type.subheadRegular, color = c.ink2)
                            } else Row(row, verticalAlignment = Alignment.CenterVertically) {
                                Text(PlanText.setupStep(step.id, lang), style = Gc.type.body, color = c.ink, modifier = Modifier.weight(1f))
                                // §15: a done step ends in "■ klaar" and keeps the › column; an open one ends in "Instellen ›".
                                if (step.done) StateSquare(true)
                                Text(state, style = Gc.type.subheadRegular, color = c.ink2, modifier = Modifier.padding(start = 6.dp))
                                if (!step.done) Text("  ›", style = Gc.type.takeaway, color = c.ink3) else Box(Modifier.padding(start = 20.dp))
                            }
                        }
                    }
                    if (s.value.show) {
                        Box(Modifier.heightIn(min = 44.dp).gcClickable(role = Role.Button) { coach.dismissSetup() }.padding(horizontal = 16.dp), contentAlignment = Alignment.CenterStart) {
                            Text(lang.plan["setup.dismiss"], style = Gc.type.subhead.copy(fontWeight = FontWeight(600)), color = dev.opencoach.mobile.ui.components.verbColor())
                        }
                    }
                }
                LoadState.Loading -> Unit
            }
        }
    }
}

@Composable
private fun NoticeLine(n: CoachNotice, status: CoachStatus?, lang: dev.opencoach.mobile.i18n.Lang, again: (() -> Unit)?) {
    if (n == CoachNotice.FAILED && again != null) {
        // #329: the save that failed once more; a write that cannot be repeated from here (`CoachStore.again`) has the words alone.
        FailedRetry(lang.v4.notSaved, Modifier.padding(horizontal = 16.dp), style = Gc.type.subhead) { flush -> TextAction(lang.v4.retry, again, style = Gc.type.subhead, flush = flush) }
        return
    }
    val text = when (n) {
        CoachNotice.ON_DONE -> lang.plan["coach.onDone"]
        CoachNotice.OFF_DONE -> PlanText.w(lang, "coach.offDone", "provider" to (status?.let { PlanText.providerName(it, lang) } ?: lang.plan["provider.unknown"]))
        CoachNotice.SAVED -> lang.plan["profile.saved"]
        CoachNotice.FAILED -> lang.plan["action.notSaved"]
        CoachNotice.DEMO_READ_ONLY -> lang.forms["err.DEMO_READ_ONLY"]
        CoachNotice.INVALID -> lang.plan["profile.invalid"]
        CoachNotice.WEIGHT_INVALID -> lang.plan["profile.weightGoalInvalid"]
        // "Gekoppeld." is the Taalmodel group's footnote, not a line at the top.
        CoachNotice.MODEL_SAVED -> return
    }
    Text(text, style = Gc.type.subhead, color = Gc.colors.ink, modifier = Modifier.padding(horizontal = 16.dp).semantics { liveRegion = LiveRegionMode.Polite })
}

@Composable
private fun ProfileRead(p: CoachProfile, garminGoal: Double?, garminDiffers: Double?) {
    val lang = LocalLang.current
    // ADR 0033 E51: the rows of an off function are hidden (values kept, back when it is on), and the rest closes up.
    val active = activeFunctions()
    val rows = buildList {
        add(lang.plan["profile.goal"] to (p.goalText?.takeIf { it.isNotBlank() } ?: DASH))
        if (active.weight) add(lang.plan["profile.weightGoal"] to PlanText.weightGoalLine(p, lang))
        // Eten off: the direction only (the pace speaks of the dagdoel); Eten and Gewicht off: no pace row at all.
        if (active.food) add(lang.food["profile.pace"] to (dev.opencoach.mobile.text.FoodText.profileDirectionValue(p, lang) ?: DASH))
        else if (active.weight) add(lang.food["profile.pace"] to dev.opencoach.mobile.text.FoodText.profileDirectionOnly(p, lang))
        // ADR 0022 F25 (D80 section 1): the weigh days directly after the direction and pace.
        if (active.weight) add(lang.weigh["profile.weighDays"] to WeighText.value(p.weighDays, lang))
        // ADR 0022 F22: the carb guide, right under the pace (the form's switch is saved with Opslaan).
        if (active.food) add(lang.food["profile.carbGuide"] to lang.plan[if (p.carbGuide) "coach.on" else "coach.off"])
        if (active.week) {
            add(lang.plan["profile.sessionsPerWeek"] to (p.sessionsPerWeek?.toString() ?: DASH))
            add(lang.plan["profile.fixedSessions"] to (p.fixedSessions.joinToString("\n") { PlanText.fixedLine(it, lang) }.ifEmpty { DASH }))
            add(lang.plan["profile.times"] to PlanText.timesLine(p, lang))
        }
        if (active.food) {
            add(lang.plan["profile.mealSlots"] to PlanText.mealSlotsLine(p, lang))
            add(lang.plan["profile.dislikes"] to (p.dislikes?.takeIf { it.isNotBlank() } ?: DASH))
        }
        add(lang.plan["profile.notes"] to (p.notes?.takeIf { it.isNotBlank() } ?: DASH))
    }
    val goalLabel = lang.plan["profile.weightGoal"]
    Column(Modifier.padding(vertical = 6.dp)) {
        rows.forEach { (label, value) ->
            // The label stacks over its value (A8): no label column to run into the value or to wrap.
            Column(Modifier.fillMaxWidth().padding(horizontal = Gc.spacing.panel, vertical = 6.dp)) {
                Column(Modifier.fillMaxWidth().spokenOnce("$label: $value")) {
                    Text(label, style = Gc.type.footnote, color = Gc.colors.ink2)
                    Text(value, style = Gc.type.subheadRegular, color = Gc.colors.ink, modifier = if (label == goalLabel) Modifier.testTag(GOAL_VALUE_TAG) else Modifier)
                }
                if (label == goalLabel) {
                    val note = when {
                        garminGoal != null -> "profile.weightGoalGarmin" to garminGoal
                        garminDiffers != null -> "profile.weightGoalGarminDiffers" to garminDiffers
                        else -> null
                    }
                    if (note != null) Text(
                        PlanText.w(lang, note.first, "kg" to formatNumber(note.second, lang, 1)), style = Gc.type.footnote, color = Gc.colors.ink2,
                        modifier = Modifier.padding(top = 2.dp).testTag(if (note.first == "profile.weightGoalGarmin") GARMIN_ONLY_TAG else GARMIN_DIFFERS_TAG),
                    )
                }
            }
        }
    }
}

// ---- The form (D45): Annuleren / Opslaan; the coach toggle is never in it ----

@Composable
internal fun ProfileForm(coach: CoachStore, saved: CoachProfile, garminGoal: Double?, startFixed: Boolean, onClose: () -> Unit, focus: String? = null, weightKg: Double? = null, garminDiffers: Double? = null) {
    val lang = LocalLang.current
    // Design pass S5: opened from "Tempo aanpassen" ([focus] = "pace", the route arg `coach-edit:pace`) the form opens scrolled to
    // Afvaltempo, its top at the top of the sheet, instead of at "Doel".
    val formScroll = rememberScrollState()
    var paceTop by remember { mutableStateOf<Int?>(null) }
    // ADR 0022 F22 (D76): from the Dagdoel offer door ([focus] = "carb") the form opens at the carb switch the same way.
    var carbTop by remember { mutableStateOf<Int?>(null) }
    // ADR 0022 F25 (D80): from the Gewicht and Meldingen doors ([focus] = "weighDays") the form opens at the weigh days picker.
    var weighTop by remember { mutableStateOf<Int?>(null) }
    // ADR 0051 (step 2): from "Kies dagen" on the week message ([focus] = "fixed") the form opens at the heading Vaste trainingen.
    var fixedTop by remember { mutableStateOf<Int?>(null) }
    var focused by remember { mutableStateOf(false) }
    LaunchedEffect(focus, paceTop, carbTop, weighTop, fixedTop) {
        val y = when (focus) { PROFILE_FOCUS_PACE -> paceTop; PROFILE_FOCUS_CARB -> carbTop; PROFILE_FOCUS_WEIGH -> weighTop; PROFILE_FOCUS_FIXED -> fixedTop; else -> null }
        // The field's top in the scrolled column (the page's 12 pt top padding stays above it).
        if (y != null && !focused) { formScroll.scrollTo(y); focused = true }
    }
    val c = Gc.colors
    val w = lang.settingsWords
    val native = LocalNativeNav.current
    val active = activeFunctions()
    val notice by coach.notice.collectAsState()
    // The unsaved form lives in the store: the native toolbar (Annuleren, Opslaan) and the sheet's dirty check reach it there.
    val draftNow by coach.draft.collectAsState()
    androidx.compose.runtime.DisposableEffect(coach) {
        val hook = { SavedFocus.wanted.value = FocusKeys.PROFILE }
        coach.onDraftSaved = hook
        // The hook goes with the form; a newer form's hook stays.
        onDispose { if (coach.onDraftSaved === hook) coach.onDraftSaved = null }
    }
    LaunchedEffect(coach) {
        if (coach.draft.value == null) {
            SavedFocus.drop()
            coach.beginEdit()
        }
    }
    var form by DraftHolder(coach, saved, draftNow)
    var weightText by remember { mutableStateOf(saved.weightGoalKg?.let { formatNumber(it, lang, 1) } ?: "") }
    var editing by rememberSaveable { mutableStateOf(startFixed) }
    if (editing && native == null) {
        FixedSessionForm(onCancel = { editing = false }, onAdd = { form = form.copy(fixedSessions = form.fixedSessions + it); editing = false; SavedFocus.wanted.value = FocusKeys.FIXED_ADDED })
        return
    }
    fun parseKg(t: String): Double? = t.replace(',', '.').trim().toDoubleOrNull()
    Column(Modifier.fillMaxSize()) {
        // The native shell has Annuleren and Opslaan in the navigation bar; the Compose chrome draws its own form bar.
        if (native == null) FormBar(lang.plan["profile.title"], w.serverSave, onCancel = { coach.clearNotice(); coach.endEdit(); onClose() }) {
            coach.saveDraft { onClose() }
        }
        Page(maxWidth = 580.dp, scroll = formScroll) {
            if (notice == CoachNotice.WEIGHT_INVALID) Text(lang.plan["profile.weightGoalInvalid"], style = Gc.type.subhead, color = c.ink, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
            if (notice == CoachNotice.INVALID || notice == CoachNotice.FAILED) {
                // #329: no "Opnieuw" here, as every other settings form: Opslaan stands in the bar and saves what the form holds now.
                Text(lang.plan[if (notice == CoachNotice.INVALID) "profile.invalid" else "action.notSaved"], style = Gc.type.subhead, color = c.ink, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
            }
            FormField(lang.plan["profile.goal"], form.goalText.orEmpty(), { form = form.copy(goalText = it.take(500)) }, singleLine = false)
            // An unparsable weight is never turned into "no goal" silently: it blocks the save and says why.
            val weightBad = weightText.isNotBlank() && parseKg(weightText) == null
            // ADR 0033 E51: the fields of an off function are not drawn; their stored values stay in the draft and go back unchanged on Opslaan.
            if (active.weight) {
                FormField(lang.plan["profile.weightGoal"], weightText, { weightText = it; coach.setWeightInvalid(it.isNotBlank() && parseKg(it) == null); form = form.copy(weightGoalKg = parseKg(it)) }, keyboard = KeyboardType.Decimal, suffix = "kg")
                if (weightBad) Text(lang.plan["profile.weightGoalInvalid"], style = Gc.type.footnote, color = c.ink, modifier = Modifier.padding(horizontal = 16.dp).semantics { liveRegion = LiveRegionMode.Polite })
                // The Garmin goal note sits under Streefgewicht (D49).
                // The list's note (#182.2): at the row's text edge, so never deeper than what stands above it.
                androidx.compose.runtime.CompositionLocalProvider(dev.opencoach.mobile.ui.components.LocalListInset provides if (Gc.a11y.accessibilitySize) 0.dp else Gc.spacing.s16) {
                    if (garminGoal != null) dev.opencoach.mobile.ui.components.GcListNote(PlanText.w(lang, "profile.weightGoalGarmin", "kg" to formatNumber(garminGoal, lang, 1)), testTag = GARMIN_ONLY_TAG)
                    if (garminDiffers != null) dev.opencoach.mobile.ui.components.GcListNote(PlanText.w(lang, "profile.weightGoalGarminDiffers", "kg" to formatNumber(garminDiffers, lang, 1)), testTag = GARMIN_DIFFERS_TAG)
                }
                // The system's own date picker, as the key's end date (#283): the field showed and asked "2027-05-01".
                Panel(Modifier.testTag(PROFILE_GOAL_DATE_TAG), padding = false) { DateRow(lang.plan["profile.weightGoalDate"], form.weightGoalDate, enabled = true) { form = form.copy(weightGoalDate = it) } }
            }
            // ADR 0022 F23 (D77 section 2.3): lose, maintain or gain and how fast. The stored value is shown as selected (nothing when the
            // person has not chosen); switching direction pre-selects that direction's default pace, visibly, before Opslaan. With Eten off the
            // direction stays without "Hoe snel", its notes and the reached-goal note (they speak of the dagdoel); with Gewicht off too, nothing.
            if (active.food || active.weight) {
                DirectionField(
                    form, FoodText.goalReachedNote(FoodText.profileDirection(form), form.weightGoalKg ?: garminGoal, weightKg, lang).takeIf { active.food },
                    Modifier.onGloballyPositioned { paceTop = it.positionInParent().y.toInt() }.testTag(PROFILE_PACE_TAG), showPace = active.food,
                ) { form = it }
            }
            // ADR 0022 F25 (D80 section 2): the weigh days, directly after "Hoe snel" and its note. Saved with Opslaan like the rest.
            if (active.weight) WeighDaysField(form.weighDays, Modifier.onGloballyPositioned { weighTop = it.positionInParent().y.toInt() }.testTag(PROFILE_WEIGH_TAG)) { form = form.copy(weighDays = it) }
            // ADR 0022 F22 (D76): the carb guide, a switch saved with Opslaan (not at once) with its note under it.
            if (active.food) Panel(Modifier.onGloballyPositioned { carbTop = it.positionInParent().y.toInt() }.testTag(PROFILE_CARB_TAG)) {
                GcToggleRow(lang.food["profile.carbGuide"], form.carbGuide, { form = form.copy(carbGuide = it) }, supporting = lang.food["profile.carbGuideNote"])
            }
            if (active.week) {
                Stepper(lang.plan["profile.sessionsPerWeek"], form.sessionsPerWeek?.toString() ?: DASH,
                    onMinus = { form = form.copy(sessionsPerWeek = ((form.sessionsPerWeek ?: 5) - 1).coerceAtLeast(1)) },
                    onPlus = { form = form.copy(sessionsPerWeek = ((form.sessionsPerWeek ?: 3) + 1).coerceAtMost(14)) })
                Text(
                    lang.plan["profile.fixedSessions"], style = Gc.type.subhead, color = c.ink2,
                    modifier = Modifier.padding(top = 8.dp, start = 16.dp).onGloballyPositioned { fixedTop = it.positionInParent().y.toInt() }.testTag(PROFILE_FIXED_TAG).semantics { heading() },
                )
                Panel(padding = false) {
                    form.fixedSessions.forEachIndexed { i, s ->
                        if (i > 0) Hairline(Modifier.padding(horizontal = Gc.spacing.panel))
                        val added = if (i == form.fixedSessions.lastIndex) Modifier.savedFocus(FocusKeys.FIXED_ADDED, own = true) else Modifier
                        FixedSessionRow(PlanText.fixedLine(s, lang), lang.plan["feed.remove"], added) { form = form.copy(fixedSessions = form.fixedSessions - s) }
                    }
                    if (form.fixedSessions.size < 10) {
                        if (form.fixedSessions.isNotEmpty()) Hairline(Modifier.padding(horizontal = Gc.spacing.panel))
                        Box(Modifier.fillMaxWidth().heightIn(min = 52.dp).gcClickable(role = Role.Button) { if (native != null) native.navigate("settings-coach-fixed", "") else editing = true }.padding(horizontal = Gc.spacing.panel), contentAlignment = Alignment.CenterStart) {
                            Text(lang.plan["profile.fixedAdd"], style = Gc.type.body.copy(fontWeight = FontWeight(600)), color = dev.opencoach.mobile.ui.components.verbColor())
                        }
                    }
                }
                // Times are set with steppers (15 min): the number pad has no ":" (reviewer must-fix 4); no keyboard is needed.
                TimeStepper(lang.plan["profile.earliest"], form.earliest) { form = form.copy(earliest = it) }
                TimeStepper(lang.plan["profile.latestEnd"], form.latestEnd) { form = form.copy(latestEnd = it) }
                Stepper(lang.plan["profile.buffer"], PlanText.w(lang, "workout.minutes", "n" to form.bufferMinutes.toString()),
                    onMinus = { form = form.copy(bufferMinutes = (form.bufferMinutes - 15).coerceAtLeast(0)) },
                    onPlus = { form = form.copy(bufferMinutes = (form.bufferMinutes + 15).coerceAtMost(120)) })
            }
            if (active.food) {
                Text(lang.plan["profile.mealSlots"], style = Gc.type.subhead, color = c.ink2, modifier = Modifier.padding(top = 8.dp, start = 16.dp).semantics { heading() })
                Panel(padding = false) { androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxWidth()) { Column {
                    val slots = listOf(MealSlot.BREAKFAST, MealSlot.LUNCH, MealSlot.DINNER, MealSlot.SNACK)
                    val word = dev.opencoach.mobile.ui.components.fittedTogether(
                        slots.map { PlanText.meal(it, lang) }, Gc.type.body, this@BoxWithConstraints.maxWidth - Gc.spacing.panel * 2 - dev.opencoach.mobile.ui.components.rowTickRoom(),
                    )
                    slots.forEachIndexed { i, slot ->
                        if (i > 0) Hairline(Modifier.padding(horizontal = Gc.spacing.panel))
                        val on = slot in form.mealSlots
                        Row(
                            Modifier.fillMaxWidth().heightIn(min = Gc.spacing.row).gcClickable(role = Role.Checkbox) { form = form.copy(mealSlots = if (on) form.mealSlots - slot else form.mealSlots + slot) }
                                .spokenOnce(PlanText.meal(slot, lang)) { toggleableState = ToggleableState(on) }.padding(horizontal = Gc.spacing.panel),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(PlanText.meal(slot, lang), style = word, color = c.ink, modifier = Modifier.weight(1f).padding(end = dev.opencoach.mobile.ui.components.ROW_TICK_GAP))
                            RowTick(on)
                        }
                    }
                } } }
                FormField(lang.plan["profile.dislikes"], form.dislikes.orEmpty(), { form = form.copy(dislikes = it.take(500)) }, singleLine = false)
            }
            // UX2 / ADR 0021 R41.4: what "Verder nog" is for, and that the coach gives no medical advice; the hint is the field's own help
            // (shown under it and part of its semantics).
            FormField(lang.plan["profile.notes"], form.notes.orEmpty(), { form = form.copy(notes = it.take(500)) }, singleLine = false, help = lang.plan["profile.notesHint"])
        }
    }
}

/**
 * Afvallen of aankomen (ADR 0022 F23, D77 section 2.3): `[ Afvallen | Houden | Aankomen ]`, then "Hoe snel" with that direction's paces
 * (hidden for Houden: there is nothing to choose) and the note, then, when the goal weight is reached, `profile.goalReached`.
 * Each control is a radio group named for a screen reader; the pace options are spoken with their unit.
 */
@Composable
private fun DirectionField(profile: CoachProfile, goalNote: String?, modifier: Modifier = Modifier, showPace: Boolean = true, onChange: (CoachProfile) -> Unit) {
    val lang = LocalLang.current
    val directions = listOf(WeightDirection.LOSE, WeightDirection.HOLD, WeightDirection.GAIN)
    val direction = FoodText.profileDirection(profile)
    val paces = FoodText.paces(direction)
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(lang.food["profile.pace"], style = Gc.type.subhead, color = Gc.colors.ink2, modifier = Modifier.padding(start = 16.dp).semantics { heading() })
        // One control, compact segments: "Aankomen" (8 letters) is the longest; from the large sizes the segments wrap inside themselves.
        GcSegmented(
            directions.map { lang.food["profile.direction.short.$it"] }, directions.indexOf(direction).takeIf { it >= 0 },
            { onChange(FoodText.withDirection(profile, directions[it])) }, a11yLabel = lang.food["profile.pace"], compact = true,
            modifier = Modifier.testTag(PROFILE_DIRECTION_TAG),
        )
        if (showPace && paces.isNotEmpty()) {
            Text(lang.food["profile.paceHow"], style = Gc.type.subhead, color = Gc.colors.ink2, modifier = Modifier.padding(start = 16.dp, top = 8.dp).semantics { heading() })
            GcSegmented(
                paces.map { FoodText.pace(it, lang) }, paces.indexOf(profile.weightPaceKgPerWeek).takeIf { it >= 0 },
                { onChange(profile.copy(weightPaceKgPerWeek = paces[it])) },
                a11yLabel = "${lang.food["profile.paceHow"]}, ${lang.food["profile.pace.unit"]}", compact = true,
                spoken = paces.map { FoodText.paceSpoken(it, lang) }, modifier = Modifier.testTag(PROFILE_HOW_TAG),
            )
            Text(lang.food["profile.pace.unit"], style = Gc.type.footnote, color = Gc.colors.ink2, modifier = Modifier.padding(horizontal = 16.dp))
        }
        FoodText.paceNote(direction, lang)?.takeIf { showPace }?.let { Text(it, style = Gc.type.footnote, color = Gc.colors.ink2, modifier = Modifier.padding(horizontal = 16.dp).testTag(PROFILE_PACE_NOTE_TAG)) }
        goalNote?.let { Text(it, style = Gc.type.footnote, color = Gc.colors.ink2, modifier = Modifier.padding(horizontal = 16.dp).testTag(PROFILE_GOAL_REACHED_TAG)) }
    }
}

/**
 * Weegdagen (ADR 0022 F25, design D80 section 2): the legend (subhead ink2, as "Hoe snel"), seven independent day toggles in an equal-width
 * grid ([GcDayToggles]) and `profile.weighDays.note` (foot 13 ink2). [onChange] gets the days sorted, each once.
 */
@Composable
private fun WeighDaysField(days: List<Int>, modifier: Modifier = Modifier, onChange: (List<Int>) -> Unit) {
    val lang = LocalLang.current
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(lang.weigh["profile.weighDays"], style = Gc.type.subhead, color = Gc.colors.ink2, modifier = Modifier.padding(start = 16.dp).semantics { heading() })
        GcDayToggles(
            cells = (1..7).map { WeighText.cell(it, lang) }, spoken = (1..7).map { WeighText.longName(it, lang) },
            selected = days.toSet(), onToggle = { onChange(WeighText.toggle(days, it)) },
        )
        Text(WeighText.note(lang), style = Gc.type.footnote, color = Gc.colors.ink2, modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp))
    }
}

/** The profile form's focus for the weigh days doors (Gewicht, Meldingen): the settings path `coach/coach-edit:weighDays` (ADR 0022 F25). */
const val PROFILE_FOCUS_WEIGH = "weighDays"

/** The settings path the weigh days doors open: the profile form, scrolled to Weegdagen. */
const val WEIGH_FORM_PATH = "coach/coach-edit:$PROFILE_FOCUS_WEIGH"

/** Test tag of the profile form's Weegdagen field. */
internal const val PROFILE_WEIGH_TAG = "profile.weighDays"

/** Test tags of the direction control (ADR 0022 F23). */
internal const val PROFILE_DIRECTION_TAG = "profile.direction"
internal const val PROFILE_HOW_TAG = "profile.paceHow"
internal const val PROFILE_PACE_NOTE_TAG = "profile.paceNote"
internal const val PROFILE_GOAL_REACHED_TAG = "profile.goalReached"
/** ADR 0040 R4.2: "In Garmin staat nog 93,0 kg. ..." under Streefgewicht, in the read view and in the form. */
internal const val GARMIN_DIFFERS_TAG = "profile.weightGoalGarminDiffers"
internal const val GARMIN_ONLY_TAG = "profile.weightGoalGarmin"
internal const val GOAL_VALUE_TAG = "profile.weightGoalValue"

/** The profile form's focus for "Tempo aanpassen" (Gewicht, Dagdoel): the settings path `coach/coach-edit:pace` (design pass S5). */
const val PROFILE_FOCUS_PACE = "pace"

/** The settings path a "Tempo aanpassen" door opens: the profile form, scrolled to Afvaltempo. */
const val PACE_FORM_PATH = "coach/coach-edit:$PROFILE_FOCUS_PACE"

/** The profile form's focus for the Dagdoel carb offer (ADR 0022 F22, D76): the settings path `coach/coach-edit:carb`. */
const val PROFILE_FOCUS_CARB = "carb"

/** The settings path the Dagdoel offer door opens: the profile form, scrolled to the carb switch. */
const val CARB_FORM_PATH = "coach/coach-edit:$PROFILE_FOCUS_CARB"

/** The profile form's focus for "Kies dagen" on the week message (ADR 0051 step 2): the settings path `coach/coach-edit:fixed`, scrolled to Vaste trainingen. */
const val PROFILE_FOCUS_FIXED = "fixed"

/** Test tag of the profile form's heading Vaste trainingen. */
internal const val PROFILE_FIXED_TAG = "profile.fixedSessions"

/** Test tag of the profile form's Afvaltempo field. */
internal const val PROFILE_PACE_TAG = "profile.pace"

/** Test tag of the profile form's carb switch. */
internal const val PROFILE_CARB_TAG = "profile.carbGuide"
internal const val PROFILE_GOAL_DATE_TAG = "profile.goalDate"

/** The native shell's pushed "Wat de coach van je weet" form: Annuleren and Opslaan are in the navigation bar. [focus]: see [ProfileForm]. */
@Composable
internal fun ProfileFormRoute(coach: CoachStore, plan: PlanStore?, onClose: () -> Unit, focus: String? = null) {
    val profile = (coach.profile.state.collectAsState().value as? LoadState.Data)?.value ?: return
    val weightNow = (plan?.weight?.state?.collectAsState()?.value as? LoadState.Data)?.value
    val garminGoal = weightNow?.takeIf { it.goalSource == dev.opencoach.mobile.api.GoalSource.GARMIN }?.goalKg
    ProfileForm(coach, profile, garminGoal, startFixed = false, onClose = onClose, focus = focus, weightKg = weightNow?.avg7Kg, garminDiffers = garminGoalToName(weightNow))
}

/** The opt-in's content for the native .medium sheet (its Annuleren and Zet aan are the sheet's own toolbar). */
@Composable
internal fun OptInRoute(coach: CoachStore) {
    val status = (coach.integrations.state.collectAsState().value as? LoadState.Data)?.value?.coach
    val notice by coach.notice.collectAsState()
    LaunchedEffect(coach) { coach.integrations.reload() }
    // The sheet stays open when the write failed, and says so in its body.
    if (status != null) OptInPage(status, onCancel = {}, onConfirm = {}, error = if (notice == CoachNotice.FAILED) LocalLang.current.plan["action.notSaved"] else null)
}

/** The form's profile as a property: reads the store's draft (the saved profile until it exists), writes through to the store. */
private class DraftHolder(private val coach: CoachStore, private val saved: CoachProfile, @Suppress("unused") private val observed: CoachProfile?) {
    operator fun getValue(thisRef: Any?, property: kotlin.reflect.KProperty<*>): CoachProfile = coach.draft.value ?: saved
    operator fun setValue(thisRef: Any?, property: kotlin.reflect.KProperty<*>, value: CoachProfile) = coach.updateDraft(value)
}

/** The fixed-session sub-form as its own pushed page (native shell): the draft gets the session, then back. */
@Composable
internal fun FixedSessionPage(coach: CoachStore, onDone: () -> Unit) {
    val saved = (coach.profile.state.collectAsState().value as? LoadState.Data)?.value ?: return
    val draft = coach.draft.collectAsState().value ?: saved
    FixedSessionForm(onCancel = onDone, onAdd = { coach.updateDraft(draft.copy(fixedSessions = draft.fixedSessions + it)); SavedFocus.wanted.value = FocusKeys.FIXED_ADDED; onDone() })
}

/** A labelled text field: the label above (560 ink2), the field in a `surface2` box with a 1 pt edge. */
@Composable
internal fun FormField(label: String, value: String, onChange: (String) -> Unit, singleLine: Boolean = true, keyboard: KeyboardType = KeyboardType.Text, suffix: String? = null, help: String? = null) {
    // The shared field (R19) on a value this page owns; a multi-line one grows (no counter, no cap: the caller's onChange limits it).
    // Decision (step-A review): it grows without a line cap, as the old field did, so long coach text is read in the page's own scroll
    // and never in a nested 8-line scroller (two scroll areas inside each other are hard to use with VoiceOver and at AX sizes).
    GcTextField(label, value, onChange, help = help, suffix = suffix, keyboard = keyboard, lines = if (singleLine) 1..1 else 1..Int.MAX_VALUE)
}

/** A time "HH:mm" set in 15 minute steps, wrapping within the day. */
@Composable
internal fun TimeStepper(label: String, value: String, onChange: (String) -> Unit) {
    val minutes = PlanText.toMinutes(value) ?: 0
    fun step(delta: Int) {
        val m = (minutes + delta).mod(24 * 60)
        onChange("${(m / 60).toString().padStart(2, '0')}:${(m % 60).toString().padStart(2, '0')}")
    }
    // What VoiceOver says is "19 uur 30" (NotifyText.spokenTime), the drawn value stays "19:30".
    Stepper(label, value, onMinus = { step(-15) }, onPlus = { step(15) }, spoken = dev.opencoach.mobile.text.NotifyText.spokenTime(value, LocalLang.current))
}

/** A labelled stepper: the value between − and +, each a 44 pt target. [spoken] is the value a screen reader says. */
@Composable
internal fun Stepper(label: String, value: String, onMinus: () -> Unit, onPlus: () -> Unit, spoken: String = value) {
    val c = Gc.colors
    // #89: one adjustable control for VoiceOver (swipe up or down); the − and + stay tap targets for the finger.
    val oneControl = Modifier.stepper(label, spoken, 1f, 0f..2f, 1f, { direction -> if (direction < 0) onMinus() else onPlus() })
    // A sign at a text's edge is placed by its stroke, not by its box: at an accessibility size the − starts where the label above it starts. The 44
    // box holds the glyph (22 x the size) with the minus drawn from 5 to 19 of 24.
    val glyph = gcIconSize(22.dp)
    val signInset = if (Gc.a11y.accessibilitySize) (44.dp - glyph) / 2 + glyph * (5f / 24f) else 0.dp
    StepperLine(
        Modifier.fillMaxWidth().then(oneControl).heightIn(min = Gc.spacing.row).clip(Gc.shapes.control).background(c.surface).padding(start = Gc.spacing.panel),
        // Air for a label of two lines or more (large text): it touched the row's edges. One line stays inside the row's least height.
        label = { m -> Text(label, style = Gc.type.body, color = c.ink, modifier = m.padding(top = 6.dp, bottom = 6.dp, end = if (Gc.a11y.accessibilitySize) Gc.spacing.panel else 0.dp)) },
        signInset = signInset,
    ) {
        Box(Modifier.size(44.dp).gcClickable(role = Role.Button, shape = Gc.shapes.control, onClick = onMinus).semantics { contentDescription = "−" }, contentAlignment = Alignment.Center) { StepGlyph(up = false) }
        // The padding keeps a grown value ("60 min") clear of the two signs; inside the 56 at the usual size, so nothing moves there.
        Text(value, style = Gc.type.num, color = c.ink, modifier = Modifier.widthIn(min = 56.dp).padding(horizontal = 4.dp), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        Box(Modifier.size(44.dp).gcClickable(role = Role.Button, shape = Gc.shapes.control, onClick = onPlus).semantics { contentDescription = "+" }, contentAlignment = Alignment.Center) { StepGlyph(up = true) }
    }
}

/** "Vaste training toevoegen": Dag, Begint om, Minuten, Soort, Zwaarte, Naam; Annuleren / Opslaan. */
/** One fixed session in the profile: its line and the Verwijder button. At an accessibility size the button stands under the text (beside it the text had a few letters a line). */
@Composable
internal fun FixedSessionRow(line: String, remove: String, lineModifier: Modifier = Modifier, onRemove: () -> Unit) {
    // At an accessibility size the verb stands under the text on the text's left edge (the stepper layout put it at the right end under a left-aligned
    // line; S8, as the other rows that stack a verb under a name).
    if (Gc.a11y.accessibilitySize) {
        Column(Modifier.fillMaxWidth().heightIn(min = 52.dp).padding(horizontal = Gc.spacing.panel)) {
            Text(line, style = Gc.type.subheadRegular, color = Gc.colors.ink, modifier = lineModifier.fillMaxWidth().padding(vertical = 6.dp).testTag(FIXED_LINE_TAG))
            Box(Modifier.heightIn(min = 44.dp).testTag(FIXED_REMOVE_TAG).gcClickable(role = Role.Button, onClick = onRemove), contentAlignment = Alignment.CenterStart) {
                Text(remove, style = Gc.type.subhead.copy(fontWeight = FontWeight(600)), color = Gc.colors.ink)
            }
        }
        return
    }
    StepperLine(
        Modifier.fillMaxWidth().heightIn(min = 52.dp).padding(horizontal = Gc.spacing.panel),
        label = { m -> Text(line, style = Gc.type.subheadRegular, color = Gc.colors.ink, modifier = m.then(lineModifier).padding(vertical = 6.dp).testTag(FIXED_LINE_TAG)) },
    ) {
        Box(Modifier.heightIn(min = 44.dp).testTag(FIXED_REMOVE_TAG).gcClickable(role = Role.Button, onClick = onRemove), contentAlignment = Alignment.CenterEnd) {
            Text(remove, style = Gc.type.subhead.copy(fontWeight = FontWeight(600)), color = Gc.colors.ink)
        }
    }
}

internal const val FIXED_REMOVE_TAG = "fixed-session-remove"
internal const val FIXED_LINE_TAG = "fixed-session-line"

@Composable
private fun FixedSessionForm(onCancel: () -> Unit, onAdd: (FixedSession) -> Unit) {
    val lang = LocalLang.current
    val c = Gc.colors
    var weekday by remember { mutableStateOf(2) }
    var start by remember { mutableStateOf("19:30") }
    var minutes by remember { mutableStateOf(60) }
    var kind by remember { mutableStateOf(PlannedKind.STRENGTH) }
    var intensity by remember { mutableStateOf(PlanIntensity.NORMAL) }
    var title by remember { mutableStateOf("") }
    val levels = listOf(PlanIntensity.EASY, PlanIntensity.NORMAL, PlanIntensity.HARD)
    val kinds = listOf(PlannedKind.STRENGTH, PlannedKind.RUN, PlannedKind.BASKETBALL, PlannedKind.YOGA, PlannedKind.CYCLING, PlannedKind.WALK, PlannedKind.MOBILITY, PlannedKind.SWIM, PlannedKind.OTHER)
    val valid = PlanText.toMinutes(start) != null
    val native = LocalNativeNav.current
    Column(Modifier.fillMaxSize()) {
        // It does not save the profile: its commit is "Toevoegen" (profile.fixedAddShort); "Opslaan" stays the form's.
        // Native shell: the page is pushed (the back button is its Annuleren) and "Toevoegen" is an outline capsule at its end.
        if (native == null) FormBar(lang.plan["profile.fixedAdd"], lang.plan["profile.fixedAddShort"], onCancel) {
            if (valid) onAdd(FixedSession(Weekday(weekday), start, minutes, kind, intensity, title.ifBlank { null }, fresh = true))
        }
        Page(maxWidth = 580.dp) {
            Text(lang.plan["profile.weekday"], style = Gc.type.subhead, color = c.ink2, modifier = Modifier.padding(start = 16.dp))
            Segmented((1..7).map { PlanText.weekdayWord(it, lang) }, weekday - 1, { weekday = it + 1 }, wrapAt = 4, a11yLabel = lang.plan["profile.weekday"])
            TimeStepper(lang.plan["profile.start"], start) { start = it }
            // ADR 0022 F22 (D76): 5 min steps up to 120, 15 from 120 to 300 for a run, ride, swim or walk; other kinds stop at 120.
            Stepper(lang.plan["profile.minutes"], minutes.toString(), { minutes = SessionMinutes.down(minutes) }, { minutes = SessionMinutes.up(minutes, kind) })
            Text(lang.plan["profile.kind"], style = Gc.type.subhead, color = c.ink2, modifier = Modifier.padding(start = 16.dp, top = 4.dp))
            // One selection style on this page (N3): Taal's segmented control, three kinds per row; only the chosen row marks one.
            kinds.chunked(3).forEach { row ->
                // A kind with a lower ceiling takes the minutes down to it (the form never holds 180 min of basketball).
                Segmented(row.map { PlanText.kind(it, lang) }, row.indexOf(kind).takeIf { it >= 0 }, { kind = row[it]; minutes = SessionMinutes.clamp(minutes, row[it]) }, a11yLabel = lang.plan["profile.kind"])
            }
            Text(lang.plan["profile.intensity"], style = Gc.type.subhead, color = c.ink2, modifier = Modifier.padding(start = 16.dp, top = 4.dp))
            Segmented(levels.map { PlanText.intensity(it, lang) }, levels.indexOf(intensity), { intensity = levels[it] }, a11yLabel = lang.plan["profile.intensity"])
            FormField(lang.plan["profile.sessionTitle"], title, { title = it.take(60) })
            if (native != null) dev.opencoach.mobile.ui.components.GcButton(
                lang.plan["profile.fixedAddShort"], { onAdd(FixedSession(Weekday(weekday), start, minutes, kind, intensity, title.ifBlank { null }, fresh = true)) },
                Modifier.padding(top = 8.dp), kind = dev.opencoach.mobile.ui.components.ActionKind.Secondary, enabled = valid,
            )
        }
    }
}

// Settings > Koppelingen and the language-model form: LinksPages.kt and the model form below.
