package dev.opencoach.mobile.ui.screens.settings

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import dev.opencoach.mobile.ui.components.Text
import dev.opencoach.mobile.ui.components.atFirstLine
import dev.opencoach.mobile.ui.components.gcIconSize
import dev.opencoach.mobile.ui.components.underGroupInset
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import dev.opencoach.mobile.i18n.energy
import dev.opencoach.mobile.i18n.onboarding
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import dev.opencoach.mobile.api.ApiException
import dev.opencoach.mobile.api.OpenCoachApi
import dev.opencoach.mobile.format.deviceToday
import dev.opencoach.mobile.i18n.Lang
import dev.opencoach.mobile.i18n.SettingsDict
import dev.opencoach.mobile.i18n.settingsWords
import dev.opencoach.mobile.settings.AppSettings
import dev.opencoach.mobile.i18n.auth
import dev.opencoach.mobile.state.AuthStore
import dev.opencoach.mobile.state.AdminStore
import dev.opencoach.mobile.state.GarminStore
import dev.opencoach.mobile.state.CoachStore
import dev.opencoach.mobile.state.PlanStore
import androidx.compose.runtime.saveable.rememberSaveable
import dev.opencoach.mobile.state.LoadState
import dev.opencoach.mobile.state.Loader
import dev.opencoach.mobile.state.SyncStore
import dev.opencoach.mobile.text.SecurityText
import dev.opencoach.mobile.text.SecurityVerdict
import dev.opencoach.mobile.text.SettingsText
import dev.opencoach.mobile.text.SettingsView
import dev.opencoach.mobile.text.PlanText
import dev.opencoach.mobile.i18n.plan
import dev.opencoach.mobile.i18n.security
import dev.opencoach.mobile.i18n.ownData
import dev.opencoach.mobile.i18n.retention
import dev.opencoach.mobile.state.RetentionStore
import dev.opencoach.mobile.text.RetentionText
import dev.opencoach.mobile.i18n.forms
import dev.opencoach.mobile.ui.i18n.redesign
import dev.opencoach.mobile.ui.LocalLang
import dev.opencoach.mobile.ui.LocalRegular
import dev.opencoach.mobile.ui.Page
import dev.opencoach.mobile.ui.components.GcBarRow
import dev.opencoach.mobile.ui.components.GcButton
import dev.opencoach.mobile.ui.components.ActionKind
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.testTag
import dev.opencoach.mobile.ui.components.GcListItem
import dev.opencoach.mobile.ui.components.GcListSection
import dev.opencoach.mobile.ui.components.GcSectionHeader
import dev.opencoach.mobile.ui.components.GcSegmented
import dev.opencoach.mobile.ui.components.Hairline
import dev.opencoach.mobile.ui.components.gcClickable
import dev.opencoach.mobile.ui.theme.Gc
import dev.opencoach.mobile.i18n.v4
import dev.opencoach.mobile.ui.LocalNativeNav
import dev.opencoach.mobile.ui.platform.Haptics
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.text.font.FontWeight
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/**
 * Instellingen (design v4 D21; redesign R8, docs/redesign.md §8.11): a sheet (SwiftUI owns its bar: title centre, Klaar
 * top-trailing; the Compose chrome draws the same bar). The root: [Aan de slag, while steps are open] · Account (to the
 * Account page; without logins the Server form row) · Coach (Coach, Taalmodel) · Koppelingen (Garmin-sleutel, Agenda's,
 * Mealie) · Gegevens (laatst opgehaald, Nu ophalen = POST /api/sync) · Taal · Beheer (admin) · Over. Every row opens a page;
 * nothing destructive sits on the root (Sleutel verwijderen is on Garmin-sleutel, D12).
 */
@Composable
fun SettingsScreen(
    settings: AppSettings,
    sync: SyncStore,
    api: OpenCoachApi,
    onDone: (() -> Unit)? = null,
    auth: AuthStore? = null,
    /** ADR 0021: "Week en coach" (Coach, Koppelingen). Null leaves the group out. */
    coach: CoachStore? = null,
    plan: PlanStore? = null,
    /** The Garmin key (R32) and the admin pages; null leaves their groups out. */
    garmin: GarminStore? = null,
    admin: AdminStore? = null,
    /**
     * Pages to open at once, "/"-separated, each `page[:arg][!state]`: "coach", "coach/coach-model", "garmin-key", "user:7";
     * "" = the root. The `!error` / `!saving` suffix is a debug start for the JVM snapshots.
     */
    start: String = "",
    /** ADR 0026: the stores of the workout builder's groups and pages; null leaves them out. */
    app: dev.opencoach.mobile.state.AppStores? = null,
    /** A door's key for the Compose chrome (the workout page's "Vraag de coach" selects the Coach tab). */
    onOpenKey: ((String) -> Unit)? = null,
) {
    val lang = LocalLang.current
    val w = lang.settingsWords
    val v4 = lang.v4
    LaunchedEffect(sync) { sync.status.reload() }
    LaunchedEffect(garmin) { garmin?.connection?.reload() }
    // Under the SwiftUI shell every page is pushed in the sheet's NavigationStack ("settings-<page>"); under the Compose
    // chrome the sheet keeps its own stack of pages (the JVM snapshots start on any of them).
    val native = LocalNativeNav.current
    var stack by remember { mutableStateOf(start.split("/").filter { it.isNotEmpty() }) }
    val open: (String, String) -> Unit = { page, arg ->
        SavedFocus.wanted.value = null // #145: a wish no row met is gone when the person goes on
        if (native != null) native.navigate("settings-$page", arg) else stack = stack + (if (arg.isEmpty()) page else "$page:$arg")
    }
    val top = stack.lastOrNull()
    if (top != null && coach != null && garmin != null && admin != null) {
        SettingsPage(top, PageCtx(settings, api, auth, coach, plan, garmin, admin, open, { stack = stack.dropLast(1) }, sync, app, onOpenKey))
        return
    }
    val role by (auth?.role ?: kotlinx.coroutines.flow.MutableStateFlow<String?>(null)).collectAsState()
    val serverUrl by settings.serverUrl.collectAsState()
    val authState by (auth?.state ?: kotlinx.coroutines.flow.MutableStateFlow<dev.opencoach.mobile.state.AuthState>(dev.opencoach.mobile.state.AuthState.Checking)).collectAsState()
    val canLogOut by (auth?.canLogOut ?: kotlinx.coroutines.flow.MutableStateFlow(false)).collectAsState()
    val sessionReady = authState == dev.opencoach.mobile.state.AuthState.Ready
    val setup =(coach?.setup?.state?.collectAsState()?.value as? LoadState.Data)?.value
    LaunchedEffect(coach) { coach?.integrations?.reload(); coach?.setup?.reload(); coach?.connection?.reload() }
    // N17: when a read behind the root's rows failed (their values would only say "—"), one line says so with "Opnieuw", as on Koppelingen.
    val reads = listOfNotNull(coach?.integrations, coach?.connection, garmin?.connection, sync.status)
    val failed = reads.map { it.state.collectAsState().value }.any { it is LoadState.Error }

    // Redesign R8 (§8.11): [Aan de slag, while steps are open] · Account · Coach · Koppelingen · Gegevens · Taal · Beheer (admin)
    // · Over. Every group is rows to pages (max depth 3); no destructive item on the root.
    Column(Modifier.fillMaxSize()) {
        if (LocalNativeNav.current == null) SheetBar(w.title, v4.done, onDone)
        Page(maxWidth = 580.dp) {
            if (failed) {
                Text(lang.plan["settings.loadError"], style = Gc.type.subhead, color = Gc.colors.ink, modifier = Modifier.padding(horizontal = 16.dp).semantics { liveRegion = LiveRegionMode.Assertive })
                GcButton(v4.retry, { reads.forEach { it.reload() }; coach?.setup?.reload() }, Modifier.testTag(SettingsRootTags.RETRY), kind = ActionKind.Secondary)
            }
            if (setup != null && setup.steps.any { !it.done }) {
                GcListSection {
                    GcListItem(
                        lang.plan["setup.settingsRow"], value = PlanText.w(lang, "setup.progress", "done" to setup.steps.count { it.done }.toString(), "total" to setup.steps.size.toString()),
                        onClick = { open("setup", "") },
                    )
                }
            }
            AccountGroup(auth, settings, sync, open)
            // ADR 0033 (design D93): Functies sits directly after Account, for every user.
            if (app != null) FunctionsGroup(app, open)
            if (coach != null) CoachGroup(coach, open)
            // ADR 0031 (design D79 section 1): Meldingen sits between Coach and Koppelingen.
            if (app != null) NotificationsGroup(app.notifications, app.push, open)
            if (coach != null && garmin != null) LinksGroup(coach, garmin, open)
            Sync(sync, api, lang, w, plan?.todayDate() ?: deviceToday(), canLogOut, app?.retention, open)
            Column {
                GcSectionHeader(w.language)
                Language(settings, lang, w)
            }
            if (admin != null && isAdminUser(role, setup)) AdminGroup(coach, admin, serverUrl, sessionReady, canLogOut, open)
            // ADR 0032 section 1: Feedback sits directly above Over; drawn only when the server says feedback is on.
            if (app != null) FeedbackGroup(app.feedback, open)
            About(w)
        }
    }
}

/** Test tags of the settings root. */
object SettingsRootTags {
    /** N17: "Opnieuw" under the load error of the root's reads. */
    const val RETRY = "settings-root-retry"
    const val FUNCTIONS = "settings-root-functions"
    /** ADR 0034: Weergave (directly under Functies) and Energie (while the function is on). */
    const val DISPLAY = "settings-root-display"
    const val ENERGY = "settings-root-energy"
    /** Beheer's Gebruikers and Veiligheid rows (ADR 0046 section 5). */
    const val USERS = "settings-root-users"
    const val SECURITY = "settings-root-security"
    const val MEALIE_SERVER = "settings-root-mealie-server"
    /** Gegevens' second card: Hoe lang bewaren and Je gegevens downloaden. */
    const val OWN_DATA_CARD = "settings-root-own-data-card"
    /** The footnote under Gegevens' first card (about the hourly fetch). */
    const val SYNC_NOTE = "settings-root-sync-note"
    /** The line between Laatst opgehaald and Nu ophalen (inset like the list's own row lines). */
    const val SYNC_LINE = "settings-root-sync-line"
}

/** Functies (ADR 0033, D93): one row, "Functies · 3 van 4 aan ›", to the page; "—" until the switches are read. */
@Composable
private fun ColumnScope.FunctionsGroup(app: dev.opencoach.mobile.state.AppStores, open: (String, String) -> Unit) {
    val lang = LocalLang.current
    val store = app.functions
    LaunchedEffect(store) { store.view.reloadIfStale(); app.display.read() }
    val known by store.known.collectAsState()
    val display by app.display.view.collectAsState()
    GcListSection(header = lang.onboarding["settings.functions"]) {
        GcListItem(
            lang.onboarding["settings.functions"], Modifier.testTag(SettingsRootTags.FUNCTIONS),
            value = dev.opencoach.mobile.text.FunctionsText.rootValue(known, lang) ?: "—", onClick = { open("functions", "") },
        )
        // ADR 0034 section 1.5: Weergave sits directly under Functies; Energie's own settings while the function is on.
        GcListItem(
            lang.energy["display.title"], Modifier.testTag(SettingsRootTags.DISPLAY),
            value = dev.opencoach.mobile.text.AppearanceText.rowValue(display, lang), onClick = { open("display", "") },
        )
        if (known?.energy?.on == true) {
            GcListItem(lang.energy["fn.energy"], Modifier.testTag(SettingsRootTags.ENERGY), onClick = { open("energy", "") })
        }
    }
}

/** Coach (redesign R8): Coach › (on / off) to the coach page, Taalmodel › (the model, or "Niet gekoppeld") to its form. */
@Composable
private fun ColumnScope.CoachGroup(coach: CoachStore, open: (String, String) -> Unit) {
    val lang = LocalLang.current
    val integrations = (coach.integrations.state.collectAsState().value as? LoadState.Data)?.value
    val connection = (coach.connection.state.collectAsState().value as? LoadState.Data)?.value
    val rows = dev.opencoach.mobile.text.SettingsView.model(connection)
    GcListSection(header = lang.plan["settings.coach"]) {
        GcListItem(lang.plan["settings.coach"], value = integrations?.let { PlanText.coachValue(it.coach, lang) } ?: "—", onClick = { open("coach", "") })
        val model = connection?.takeIf { rows.linked }?.let { it.model?.takeIf { m -> m.isNotBlank() } ?: PlanText.modelLine(it, lang) }
        // A link the server's configuration manages has no form: the row opens the coach page, which says so.
        GcListItem(
            lang.plan["model.title"], value = model ?: if (connection != null) lang.plan["settings.linksValue.none"] else "—",
            onClick = { open(if (rows.connectRow) "coach-model" else "coach", "") },
        )
    }
}

/** Koppelingen (redesign R8): Garmin-sleutel (its state), Agenda's (how many), Mealie (linked or not); each opens its page. */
@Composable
private fun ColumnScope.LinksGroup(coach: CoachStore, garmin: GarminStore, open: (String, String) -> Unit) {
    val lang = LocalLang.current
    val conn = (garmin.connection.state.collectAsState().value as? LoadState.Data)?.value
    val i = (coach.integrations.state.collectAsState().value as? LoadState.Data)?.value
    val calendars = i?.calendar?.feeds?.size?.let { n ->
        when (n) {
            0 -> lang.plan["settings.linksValue.none"]
            1 -> lang.plan["settings.linksValue.calendars.one"]
            else -> PlanText.w(lang, "settings.linksValue.calendars.other", "n" to n.toString())
        }
    }
    val mealie = i?.let { if (it.mealie.configured) lang.forms["users.garmin.linked"] else lang.plan["settings.linksValue.none"] }
    GcListSection(header = lang.plan["settings.links"]) {
        GcListItem(lang.v4.keyGroup, value = conn?.let { SettingsText.keyState(it, lang) } ?: "—", onClick = { open("garmin", "") })
        GcListItem(lang.plan["settings.calendar"], value = calendars ?: "—", onClick = { open("calendars", "") })
        GcListItem(lang.plan["settings.mealie"], value = mealie ?: "—", onClick = { open("mealie", "") })
    }
}

/** Beheer (admin only; ADR 0024 §6 `settings.adminGroup`): Gebruikers ›, the server's Mealie address (a form, read-only under ENV). */
@Composable
private fun ColumnScope.AdminGroup(coach: CoachStore?, admin: AdminStore, serverUrl: String, sessionReady: Boolean, canLogOut: Boolean, open: (String, String) -> Unit) {
    val lang = LocalLang.current
    val adminSetup = (admin.setup.state.collectAsState().value as? LoadState.Data)?.value
    val security = admin.security.state.collectAsState().value
    // ADR 0046 section 5 (#43): a server without logins (the session says so, or a read answered 404 AUTH_DISABLED) has no Gebruikers and no
    // Veiligheid row, and the security read is never made; the Mealie server row stays.
    val sessionNoLogins = SettingsView.noLogins(sessionReady, canLogOut, null)
    val rows = SettingsView.adminRows(SettingsView.noLogins(sessionReady, canLogOut, (security as? LoadState.Error)?.error), coach != null)
    LaunchedEffect(admin) { admin.setup.reload() }
    // The verdict as the Veiligheid row's value: one more read when Beheer is drawn; loading or failed = no value, the row still opens the page.
    LaunchedEffect(admin, sessionNoLogins) { if (!sessionNoLogins) admin.security.reload() }
    val verdict = (security as? LoadState.Data)?.value?.let { SecurityText.verdict(it, serverUrl) }
    val env = adminSetup?.mealie?.managedBy == "ENV"
    if (!rows.any) return
    GcListSection(header = lang.redesign["settings.adminGroup"], footer = if (env) lang.plan["model.env"] else null) {
        if (rows.users) GcListItem(lang.forms["users.title"], Modifier.testTag(SettingsRootTags.USERS), onClick = { open("users", "") })
        if (rows.security) GcListItem(lang.security["security.title"], Modifier.testTag(SettingsRootTags.SECURITY), value = SecurityText.rowValue(verdict, lang), valueStrong = verdict is SecurityVerdict.Act, onClick = { open("security", "") })
        if (rows.mealieServer && coach != null) {
            val shown = adminSetup?.mealie?.defaultUrl?.takeIf { it.isNotBlank() } ?: "—"
            // Read-only under the server's configuration (ENV): no form, no ›.
            GcListItem(lang.plan["setup.step.MEALIE_SERVER"], Modifier.testTag(SettingsRootTags.MEALIE_SERVER), supporting = shown, onClick = if (env) null else ({ open("mealie-server", "") }))
        }
    }
}

/** The sheet bar of the Compose chrome: title centre, Klaar top-trailing (ink 640). */
@Composable
private fun SheetBar(title: String, done: String, onDone: (() -> Unit)?) {
    val c = Gc.colors
    GcBarRow(title, Modifier.fillMaxWidth().padding(horizontal = Gc.spacing.gutter), minHeight = 56.dp, trailing = onDone?.let { d ->
        {
            Box(Modifier.heightIn(min = 44.dp).gcClickable(role = Role.Button, onClick = d), contentAlignment = Alignment.Center) {
                Text(done, style = Gc.type.body.copy(fontWeight = FontWeight(640)), color = c.ink)
            }
        }
    })
}

@Composable
internal fun ColumnScope.Group(title: String, titleModifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.padding(top = Gc.spacing.s8)) {
        Text(title, style = Gc.type.subhead, color = Gc.colors.ink2, modifier = titleModifier.padding(start = 16.dp, bottom = 8.dp).semantics { heading() })
        content()
    }
}

/** Taal (§8.11): Nederlands │ English as a full-width GcSegmented(Switch). */
@Composable
private fun Language(settings: AppSettings, lang: Lang, w: SettingsDict) {
    GcSegmented(
        listOf(w.languageNl, w.languageEn),
        if (lang == Lang.NL) 0 else 1,
        { settings.setLang(if (it == 0) Lang.NL else Lang.EN) },
        Modifier.fillMaxWidth(),
        a11yLabel = w.language,
    )
}

/** The tag of a [StateSquare] (a position test finds it by it; the square says nothing). */
internal const val STATE_SQUARE_TAG = "state-square"

/** A small ink square (filled = fine, hollow = not, band = unknown yet): the state is in the word next to it. */
@Composable
internal fun StateSquare(ok: Boolean?, modifier: Modifier = Modifier) {
    val c = Gc.colors
    Canvas(modifier.size(gcIconSize(8.dp)).clearAndSetSemantics { testTag = STATE_SQUARE_TAG }) {
        when (ok) {
            true -> drawRect(c.ink)
            false -> drawRect(c.ink, style = Stroke(1.5.dp.toPx()))
            null -> drawRect(c.surface2)
        }
    }
}

/**
 * The state square and the words of its state ("■ Verbonden"): at an accessibility size the words may wrap, and the square stands at the FIRST line of them
 * (`atFirstLine`), not beside the middle of several. At the usual size it is centred on the one line, as before.
 */
@Composable
internal fun StateLine(ok: Boolean?, text: String, style: androidx.compose.ui.text.TextStyle, color: androidx.compose.ui.graphics.Color, modifier: Modifier = Modifier, textModifier: Modifier = Modifier, onTextLayout: (androidx.compose.ui.text.TextLayoutResult) -> Unit = {}) {
    Row(modifier, verticalAlignment = dev.opencoach.mobile.ui.components.markAlignment()) {
        StateSquare(ok, Modifier.atFirstLine(style, gcIconSize(8.dp)))
        Text(text, style = style, color = color, modifier = textModifier.padding(start = 6.dp), onTextLayout = onTextLayout)
    }
}

/** [today] comes from the host's clock (the plan store's), for "vandaag 07:12". */
@Composable
private fun Sync(sync: SyncStore, api: OpenCoachApi, lang: Lang, w: SettingsDict, today: String, canLogOut: Boolean, retention: RetentionStore?, open: (String, String) -> Unit) {
    val c = Gc.colors
    val v4 = lang.v4
    LaunchedEffect(retention) { retention?.read() }
    val keep = retention?.stored?.collectAsState()?.value
    val state by sync.status.state.collectAsState()
    val scope = rememberCoroutineScope()
    var result by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    val status = (state as? LoadState.Data)?.value
    // §8.11 Gegevens: Laatst opgehaald (numeric value), "Nu ophalen" as GcButton(Plain) (D21: settings has no ink button) and the
    // result in the footnote (a polite line), else `v4.fetchNote`.
    val note = result ?: status?.let { SettingsText.syncNote(it, lang) } ?: v4.fetchNote
    Column {
        GcListSection(header = v4.data) {
            GcListItem(v4.lastFetched, value = status?.let { SettingsText.lastSynced(it, today, lang) } ?: "—", valueNumeric = true)
            if (status == null || status.enabled) {
                Hairline(Modifier.padding(horizontal = dev.opencoach.mobile.ui.components.LocalListInset.current).testTag(SettingsRootTags.SYNC_LINE))
                Box(Modifier.padding(horizontal = dev.opencoach.mobile.ui.components.LocalListInset.current)) {
                    GcButton(v4.fetchNow, {
                        busy = true
                        scope.launch {
                            result = try {
                                SettingsText.syncResult(api.requestSync(), null, lang)
                            } catch (e: CancellationException) {
                                throw e
                            } catch (e: ApiException) {
                                Haptics.error()
                                SettingsText.syncResult(null, e, lang)
                            }
                            busy = false
                            sync.status.reload()
                        }
                    }, busy = busy)
                }
            }
        }
        Text(note, style = Gc.type.footnote, color = c.ink2, modifier = Modifier.padding(horizontal = underGroupInset()).padding(top = 8.dp).testTag(SettingsRootTags.SYNC_NOTE).semantics { liveRegion = LiveRegionMode.Polite })
        // The note above is about the hourly fetch, so it stands under the fetch card; the two rows about the person's own data are a card of their own
        // (design review: under the note they looked like part of it).
        // ADR 0049 (#46): "Hoe lang bewaren" above the download row, also with login off; no value while the read is loading or failed.
        // ADR 0049 (#45): with login off there is no account to download from, so no download row.
        if (retention != null || canLogOut) {
            GcListSection(Modifier.padding(top = Gc.spacing.s16).testTag(SettingsRootTags.OWN_DATA_CARD)) {
                if (retention != null) {
                    GcListItem(
                        lang.retention["keep.title"], value = keep?.let { RetentionText.rowValue(it, lang) },
                        onClick = { open("retention", "") }, modifier = Modifier.testTag(RetentionTags.ROW),
                    )
                }
                if (canLogOut) {
                    GcListItem(lang.ownData["export.title"], onClick = { open("export", "") }, modifier = Modifier.testTag(OwnDataTags.ROW_EXPORT))
                }
            }
        }
    }
}

/** The "opens elsewhere" mark: a box with an arrow out of its corner, ink2, decorative. */
@Composable
internal fun ExternalMark() {
    val ink2 = Gc.colors.ink2
    val surface = Gc.colors.surface
    Canvas(Modifier.size(16.dp).clearAndSetSemantics { }) {
        val s = size.width
        val sw = 1.6.dp.toPx()
        val stroke = Stroke(sw, cap = StrokeCap.Round)
        drawRect(ink2, Offset(s * 0.12f, s * 0.3f), Size(s * 0.58f, s * 0.58f), style = stroke)
        drawRect(surface, Offset(s * 0.42f, s * 0.12f), Size(s * 0.46f, s * 0.46f))
        drawLine(ink2, Offset(s * 0.45f, s * 0.55f), Offset(s * 0.88f, s * 0.12f), sw, StrokeCap.Round)
        drawLine(ink2, Offset(s * 0.58f, s * 0.12f), Offset(s * 0.88f, s * 0.12f), sw, StrokeCap.Round)
        drawLine(ink2, Offset(s * 0.88f, s * 0.12f), Offset(s * 0.88f, s * 0.42f), sw, StrokeCap.Round)
    }
}

@Composable
private fun About(w: SettingsDict) {
    val c = Gc.colors
    GcListSection(header = w.about) {
        GcListItem(w.font, value = w.fontLicence)
        // Both texts start where the rows' words do: 16 in the box, 0 where the section draws flat (#283).
        val inset = dev.opencoach.mobile.ui.components.LocalListInset.current
        Text(w.fontCopyright, style = Gc.type.footnote, color = c.ink2, modifier = Modifier.padding(horizontal = inset).padding(bottom = 12.dp))
        Hairline(Modifier.padding(horizontal = inset))
        Text(w.privacy, style = Gc.type.body, color = c.ink, modifier = Modifier.padding(horizontal = inset, vertical = Gc.spacing.panel))
    }
}

/**
 * A settings row: label left, value right (ink2), with an optional state square before the value. At accessibility
 * sizes the value drops under the label instead of squeezing it (§5: nothing truncates, nothing breaks mid-word).
 */
@Composable
internal fun LabelValue(label: String, value: String, square: Boolean? = null, spoken: String? = null, tag: String? = null) {
    val c = Gc.colors
    val valueContent: @Composable () -> Unit = {
        // [spoken]: what a screen reader says instead of [value] (ADR 0043: never the approximately sign); the Text below is cleared, not the row.
        val own = Modifier.then(if (spoken != null) Modifier.clearAndSetSemantics { contentDescription = spoken } else Modifier)
        if (square != null) StateLine(square, value, Gc.type.subheadRegular, c.ink2, own)
        else Row(own, verticalAlignment = Alignment.CenterVertically) { Text(value, style = Gc.type.subheadRegular, color = c.ink2) }
    }
    val rowTag = if (tag != null) Modifier.testTag(tag) else Modifier
    // A long value (a status sentence) drops under its label too: the label never breaks mid-word.
    if (Gc.a11y.accessibilitySize || value.length > 28) {
        Column(Modifier.fillMaxWidth().heightIn(min = Gc.spacing.row).then(rowTag).semantics(mergeDescendants = true) { }.padding(horizontal = Gc.spacing.panel, vertical = 10.dp)) {
            Text(label, style = Gc.type.body, color = c.ink)
            valueContent()
        }
    } else {
        Row(
            Modifier.fillMaxWidth().heightIn(min = Gc.spacing.row).then(rowTag).semantics(mergeDescendants = true) { }.padding(horizontal = Gc.spacing.panel),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(label, style = Gc.type.body, color = c.ink, modifier = Modifier.weight(1f).padding(end = Gc.spacing.s8))
            valueContent()
        }
    }
}
