package dev.opencoach.mobile.ui.screens.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import dev.opencoach.mobile.ui.components.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import dev.opencoach.mobile.i18n.notify
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.autofill.ContentType
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import dev.opencoach.mobile.api.AdminUser
import dev.opencoach.mobile.api.OpenCoachApi
import dev.opencoach.mobile.api.UserRole
import dev.opencoach.mobile.format.deviceToday
import dev.opencoach.mobile.i18n.auth
import dev.opencoach.mobile.i18n.forms
import dev.opencoach.mobile.i18n.ownData
import dev.opencoach.mobile.i18n.second
import androidx.compose.ui.platform.testTag
import dev.opencoach.mobile.i18n.settingsWords
import dev.opencoach.mobile.settings.AppSettings
import dev.opencoach.mobile.state.SyncStore
import dev.opencoach.mobile.i18n.plan
import dev.opencoach.mobile.i18n.v4
import dev.opencoach.mobile.state.AdminStore
import dev.opencoach.mobile.state.AuthStore
import dev.opencoach.mobile.state.LoadState
import dev.opencoach.mobile.state.MIN_PASSWORD_LENGTH
import dev.opencoach.mobile.state.PasswordForm
import dev.opencoach.mobile.state.Slot
import dev.opencoach.mobile.state.UserAddForm
import dev.opencoach.mobile.state.UserResetForm
import dev.opencoach.mobile.text.FormText
import dev.opencoach.mobile.text.PlanText
import dev.opencoach.mobile.ui.LocalLang
import dev.opencoach.mobile.ui.Page
import androidx.compose.foundation.layout.Box
import dev.opencoach.mobile.ui.components.ActionKind
import dev.opencoach.mobile.ui.components.GcButton
import dev.opencoach.mobile.ui.components.GcListItem
import dev.opencoach.mobile.ui.components.GcListSection
import dev.opencoach.mobile.ui.components.Hairline
import dev.opencoach.mobile.ui.components.ResultLine
import dev.opencoach.mobile.ui.components.SetApartAction
import dev.opencoach.mobile.ui.components.gcClickable
import dev.opencoach.mobile.ui.screens.login.BrandBlock
import dev.opencoach.mobile.ui.screens.login.GhostMark
import dev.opencoach.mobile.ui.screens.login.LocalGhostInsets
import dev.opencoach.mobile.ui.screens.login.rememberBrandClock
import dev.opencoach.mobile.ui.theme.Gc

// Account (ADR 0018), the first-login password (ADR 0019 U9) and Gebruikers (ADMIN, ADR 0019): week-coach.md 16.2, 16.4, 16.5.

/**
 * The Account group of the Instellingen root (redesign R8): with a session, one row "<username> · Ingelogd als ›" to the
 * Account page; without logins (a local or stub server) the Server row itself, so the address is always one tap away.
 */
@Composable
internal fun ColumnScope.AccountGroup(auth: AuthStore?, settings: AppSettings, sync: SyncStore, open: (String, String) -> Unit) {
    val lang = LocalLang.current
    val a = lang.auth
    val canLogOut by (auth?.canLogOut ?: kotlinx.coroutines.flow.MutableStateFlow(false)).collectAsState()
    val username by (auth?.username ?: kotlinx.coroutines.flow.MutableStateFlow<String?>(null)).collectAsState()
    val serverUrl by settings.serverUrl.collectAsState()
    Column {
        GcListSection(header = a.account) {
            if (canLogOut) GcListItem(username ?: a.account, supporting = a.loggedInAs, onClick = { open("account", "") })
            else GcListItem(lang.settingsWords.server, Modifier.savedFocus(FocusKeys.SERVER), supporting = serverUrl, onClick = { open("server", "") })
        }
        if (!canLogOut) ServerState(sync)
    }
}

/** "■ Verbonden" / "□ Niet bereikbaar" under the server address (the state is in the word, the square is its shape). */
@Composable
internal fun ServerState(sync: SyncStore) {
    val w = LocalLang.current.settingsWords
    val status by sync.status.state.collectAsState()
    val (word, ok) = when (status) {
        is LoadState.Data -> w.connected to true
        is LoadState.Error -> w.unreachable to false
        LoadState.Loading -> w.checking to null
    }
    StateLine(ok, word, Gc.type.footnote, Gc.colors.ink2, Modifier.padding(start = dev.opencoach.mobile.ui.components.underGroupInset(), top = 8.dp))
}

/**
 * `settings-account` (redesign R8, §8.11): Ingelogd als (value), Server ›, Wachtwoord wijzigen ›, Uitloggen, then Overal
 * uitloggen set apart (a native confirm first). Only reached with a session on this device.
 */
@Composable
internal fun AccountPage(
    auth: AuthStore, settings: AppSettings, sync: SyncStore, open: (String, String) -> Unit, onBack: () -> Unit,
    /** ADR 0049 (#47): whether the second step is on, for the value of its row; null = no value (nothing read). */
    second: dev.opencoach.mobile.state.Loader<dev.opencoach.mobile.api.SecondFactorState>? = null,
    /** ADR 0050 A4: while notifications are on in this app, the logout note says they turn off; null = no such line. */
    push: dev.opencoach.mobile.state.AppPushStore? = null,
) {
    val lang = LocalLang.current
    val a = lang.auth
    val f = lang.forms
    val username by auth.username.collectAsState()
    val changed by auth.passwordChanged.collectAsState()
    val logoutFailed by auth.logoutAllFailed.collectAsState()
    val logoutRefused by auth.logoutAllRefused.collectAsState()
    val serverUrl by settings.serverUrl.collectAsState()
    val confirmer = rememberConfirmer()
    LaunchedEffect(sync) { sync.status.reload() }
    LaunchedEffect(second) { second?.reload() }
    val secondRead = second?.state?.collectAsState()?.value
    Column(Modifier.fillMaxSize()) {
        SubBar(a.account, onBack)
        Page(maxWidth = 580.dp) {
            GcListSection {
                username?.let { GcListItem(a.loggedInAs, value = it) }
                GcListItem(lang.settingsWords.server, Modifier.savedFocus(FocusKeys.SERVER), supporting = serverUrl, onClick = { open("server", "") })
                GcListItem(f["account.changeTitle"], Modifier.savedFocus(FocusKeys.PASSWORD), onClick = { open("password", "") })
                // ADR 0049 section 3.6 (#47): "Tweede stap" (value Aan / Uit once read) and "Apparaten", after "Wachtwoord wijzigen"; the page is only reached with a session, so login is on.
                GcListItem(
                    lang.second["second.title"], onClick = { open("second-step", "") }, modifier = Modifier.testTag(SecondTags.ROW),
                    value = (secondRead as? dev.opencoach.mobile.state.LoadState.Data)?.value?.let { lang.second[if (it.on) "second.on" else "second.off"] },
                )
                GcListItem(lang.second["devices.title"], onClick = { open("devices", "") }, modifier = Modifier.testTag(DevicesTags.ROW_SETTINGS))
                Hairline(Modifier.padding(horizontal = dev.opencoach.mobile.ui.components.LocalListInset.current))
                Box(Modifier.padding(horizontal = dev.opencoach.mobile.ui.components.LocalListInset.current)) { GcButton(a.logOut, { auth.logout() }) }
            }
            ServerState(sync)
            GroupNote(if (changed) f["account.changed"] else a.logOutNote, polite = changed)
            val pushOn = push?.state?.collectAsState()?.value?.on == true
            if (pushOn) GroupNote(lang.notify["notify.app.logoutNote"], modifier = Modifier.testTag(NotifyTags.APP_LOGOUT_NOTE))
            ConfirmCard(confirmer)
            // D12: set apart, its consequence under it, a native confirm first.
            SetApartAction(f["account.logoutAll"], f["account.logoutAllNote"], { confirmer.ask(f["account.logoutAllNote"], f["account.logoutAll"]) { auth.logoutAll() } }, Modifier.testTag(OwnDataTags.LOGOUT_ALL_BLOCK))
            if (logoutFailed) ResultLine(dev.opencoach.mobile.text.FormText.logoutAllFailed(logoutRefused, lang), rule = false)
            // ADR 0049 (#45): the last row, below "Overal uitloggen"; the page is only reached with a session, so login is on.
            GcListSection(Modifier.padding(top = Gc.spacing.s24)) {
                GcListItem(lang.ownData["delete.title"], onClick = { open("delete-account", "") }, modifier = Modifier.testTag(OwnDataTags.ROW_DELETE))
            }
        }
    }
}

/**
 * The server address as a form (redesign R6: it was an inline edit on the root). Nothing secret; an address the app cannot
 * use stays on the page with `settings.serverInvalid`. A new address re-checks the session and builds new stores (ADR 0018).
 */
internal class ServerForm(scope: kotlinx.coroutines.CoroutineScope, private val settings: AppSettings, private val auth: AuthStore?) :
    dev.opencoach.mobile.state.BaseForm(scope) {
    private val opening = settings.serverUrl.value
    private val _address = kotlinx.coroutines.flow.MutableStateFlow(opening)
    val address: kotlinx.coroutines.flow.StateFlow<String> = _address
    private val _invalid = kotlinx.coroutines.flow.MutableStateFlow(false)
    val invalid: kotlinx.coroutines.flow.StateFlow<Boolean> = _invalid

    init {
        publish(canSave = opening.isNotBlank(), dirty = false)
    }

    fun setAddress(value: String) {
        _address.value = value
        _invalid.value = false
        publish(canSave = value.isNotBlank(), dirty = value != opening)
    }

    override suspend fun attempt(): dev.opencoach.mobile.state.FormOutcome {
        val before = settings.serverUrl.value
        if (!settings.setServerUrl(_address.value)) {
            _invalid.value = true
            return dev.opencoach.mobile.state.FormOutcome.STAY
        }
        if (settings.serverUrl.value != before) auth?.serverChanged()
        return dev.opencoach.mobile.state.FormOutcome.SAVED
    }

    override fun clearSecrets() = Unit
}

/** `settings-server`: Serveradres, its hint; Opslaan in the bar (a form page, D52). */
@Composable
internal fun ServerPage(settings: AppSettings, auth: AuthStore?, onBack: () -> Unit) {
    val w = LocalLang.current.settingsWords
    val scope = rememberCoroutineScope()
    val form = remember(settings) { ServerForm(scope, settings, auth).apply { focusOnSaved { FocusKeys.SERVER } } }
    val saving by form.saving.collectAsState()
    val invalid by form.invalid.collectAsState()
    FormPage(w.server, form, onBack) {
        FormTextField(
            w.serverLabel, form.address, form::setAddress, enabled = !saving, error = if (invalid) w.serverInvalid else null,
            keyboard = KeyboardType.Uri, ime = ImeAction.Done, onDone = { form.save(onBack) }, focusOnStart = true, help = w.serverHint,
        )
    }
}

/** Wachtwoord wijzigen: three real passwords (AutoFill welcome), checks on tap, all three cleared after every attempt. */
@Composable
internal fun PasswordPage(auth: AuthStore, api: OpenCoachApi, onBack: () -> Unit, debug: String? = null) {
    val lang = LocalLang.current
    val f = lang.forms
    val scope = rememberCoroutineScope()
    val form = remember { PasswordForm(scope, api, initial = false) { auth.notePasswordChanged() }.apply { focusOnSaved { FocusKeys.PASSWORD } } }
    LaunchedEffect(debug) { if (debug == "error") form.debugState(listOf(dev.opencoach.mobile.state.FormError(Slot.CURRENT, dev.opencoach.mobile.state.Msg.WRONG_CURRENT))) else if (debug == "saving") form.debugState(saving = true) else if (debug == "code") form.ask.debugState() else if (debug == "code-wrong") form.ask.debugState(dev.opencoach.mobile.state.CodeProblem.WRONG) }
    val saving by form.saving.collectAsState()
    FormPage(f["account.changeTitle"], form, onBack) {
        PasswordFields(form, saving, current = f["account.current"], new = f["account.newPassword"], repeat = f["account.repeat"], onBack = onBack, first = false)
    }
}

@Composable
private fun PasswordFields(form: PasswordForm, saving: Boolean, current: String, new: String, repeat: String, onBack: () -> Unit, first: Boolean, done: () -> Unit = onBack) {
    val f = LocalLang.current.forms
    FormTextField(current, form.current, form::setCurrent, enabled = !saving, error = form.errorText(Slot.CURRENT), secret = true, contentType = ContentType.Password, focusOnStart = !first)
    FormTextField(new, form.new, form::setNew, enabled = !saving, error = form.errorText(Slot.NEW), secret = true, contentType = ContentType.NewPassword, help = f.w("account.hint", "min" to MIN_PASSWORD_LENGTH.toString()))
    FormTextField(repeat, form.repeat, form::setRepeat, enabled = !saving, error = form.errorText(Slot.REPEAT), secret = true, contentType = ContentType.NewPassword, ime = ImeAction.Done, onDone = { form.save(done) })
    // ADR 0049 section 3.6: the code only once the server asked; the forced first password asks none.
    if (!form.initial) dev.opencoach.mobile.ui.components.CodeAskField(form.ask, enabled = !saving, onDone = { form.save(done) })
}

/**
 * ADR 0019 U9: the first-login "choose your own password" (it replaces the blocking text). The bar's cancel is "Uitloggen";
 * a saved password asks the session again and the app opens. The admin.password words.
 */
@Composable
fun FirstLoginScreen(auth: AuthStore, api: OpenCoachApi) {
    val lang = LocalLang.current
    val f = lang.forms
    val scope = rememberCoroutineScope()
    val form = remember { PasswordForm(scope, api, initial = true) { auth.passwordChosen() } }
    val saving by form.saving.collectAsState()
    // A root screen (App.kt), not a pushed page: it paints its own canvas as LoginScreen does, else dark mode shows
    // light text on whatever is behind the Compose view (the white snapshot canvas; retro 035).
    // The brand block (docs/design/brand/login.md): the ghost hangs from the CONTENT's top-right corner, below the bar (the native bar on iOS, FormBar
    // in App()), and FormPage clips it to that content box, so no inset is added back: the clip already sits at the
    // safe edge, and an end inset would only push the ghost further under it in landscape.
    val clock = rememberBrandClock()
    val ghostInsets = WindowInsets(0, 0, 0, 0)
    Box(Modifier.fillMaxSize().background(Gc.colors.bg)) {
        FormPage(
            f["password.title"], form, onBack = { auth.logout() }, cancel = lang.auth.logOut, onDone = {},
            behind = { CompositionLocalProvider(LocalGhostInsets provides ghostInsets) { GhostMark(clock) } },
        ) {
            Column(Modifier.padding(horizontal = 16.dp)) {
                BrandBlock(clock)
                Text(f["password.intro"], style = Gc.type.subheadRegular, color = Gc.colors.ink2)
            }
            PasswordFields(form, saving, current = f["password.current"], new = f["password.new"], repeat = f["password.repeat"], onBack = {}, first = true)
        }
    }
}

// ---- Gebruikers ----

private fun lastSync(u: AdminUser, lang: dev.opencoach.mobile.i18n.Lang, today: String): String {
    val f = lang.forms
    return u.lastSyncAt?.let { "${f["users.col.lastSync"].lowercase()} ${PlanText.when_(it, today, lang)}" } ?: "${f["users.col.lastSync"].lowercase()}: ${f["users.lastSyncNever"].lowercase()}"
}

@Composable
internal fun UsersPage(admin: AdminStore, auth: AuthStore?, open: (String, String) -> Unit, back: () -> Unit) {
    val lang = LocalLang.current
    val f = lang.forms
    val state by admin.users.state.collectAsState()
    val note by admin.note.collectAsState()
    val me by (auth?.username ?: kotlinx.coroutines.flow.MutableStateFlow<String?>(null)).collectAsState()
    val today = remember { deviceToday() }
    LaunchedEffect(admin) { admin.users.reload() }
    Column(Modifier.fillMaxSize()) {
        SubBar(f["users.title"], back)
        Page(maxWidth = 580.dp) {
            when (val s = state) {
                is LoadState.Error -> {
                    Text(lang.plan["settings.loadError"], style = Gc.type.subhead, color = Gc.colors.ink, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Assertive })
                    GcButton(lang.v4.retry, { admin.users.reload() }, kind = ActionKind.Secondary)
                }
                is LoadState.Data -> GcListSection {
                    s.value.forEach { u ->
                        val you = me != null && u.username.equals(me, ignoreCase = true)
                        val line = (listOf(FormText.userLine(u, lang) + " · " + lastSync(u, lang, today)) + FormText.userNotes(u, lang)).joinToString("\n")
                        GcListItem(
                            u.username + if (you) " · ${f["users.extra.you"]}" else "", Modifier.savedFocus(FocusKeys.user(u.id)),
                            supporting = line, onClick = { open("user", u.id.toString()) },
                            spoken = "${u.username}${if (you) ", ${f["users.extra.you"]}" else ""}, ${line.replace("\n", ", ")}",
                        )
                    }
                    GcListItem(f["users.add.title"], Modifier.savedFocus(FocusKeys.USERS), onClick = { open("users-add", "") })
                }
                LoadState.Loading -> Unit
            }
            note?.let { GroupNote(FormText.adminNote(it, lang), polite = true) }
        }
    }
}

internal object UsersTags {
    const val SECOND_ON = "users-second-on"
    const val MUST_CHANGE = "users-must-change"
    const val SECOND_RESET = "users-second-reset"
}

/** One user: facts, then the actions (not on your own row), then Verwijderen last. */
@Composable
internal fun UserPage(admin: AdminStore, auth: AuthStore?, id: Long, open: (String, String) -> Unit, back: () -> Unit) {
    val lang = LocalLang.current
    val f = lang.forms
    val state by admin.users.state.collectAsState()
    val note by admin.note.collectAsState()
    val busy by admin.busy.collectAsState()
    val me by (auth?.username ?: kotlinx.coroutines.flow.MutableStateFlow<String?>(null)).collectAsState()
    val today = remember { deviceToday() }
    val confirmer = rememberConfirmer()
    val u = (state as? LoadState.Data)?.value?.firstOrNull { it.id == id }
    // A user page opened directly (a stale route, a snapshot) reads the list itself.
    LaunchedEffect(admin) { if (admin.users.state.value is LoadState.Loading) admin.users.reload() }
    if (state is LoadState.Error) {
        LoadFailedPage(f["users.title"], back) { admin.users.reload() }
        return
    }
    Column(Modifier.fillMaxSize()) {
        SubBar(u?.username.orEmpty()) { back() }
        Page(maxWidth = 580.dp) {
            if (u == null) {
                if (state !is LoadState.Loading) GroupNote(note?.let { FormText.adminNote(it, lang) } ?: f["err.USER_NOT_FOUND"], polite = true)
                return@Page
            }
            val own = me != null && u.username.equals(me, ignoreCase = true)
            GcListSection {
                GcListItem(f["users.col.role"], value = f["users.role.${if (u.role == UserRole.ADMIN) "ADMIN" else "USER"}"])
                GcListItem(f["users.col.status"], value = f[if (u.disabled) "users.status.disabled" else "users.status.active"])
                GcListItem(f["users.col.garmin"], value = f[if (u.hasGarminKey) "users.garmin.linked" else "users.garmin.none"])
                GcListItem(f["users.col.lastSync"], value = u.lastSyncAt?.let { PlanText.when_(it, today, lang) } ?: f["users.lastSyncNever"])
                u.createdAt?.let { GcListItem(f["users.col.created"], value = PlanText.when_(it, today, lang)) }
                FormText.secondFactorFact(u, lang)?.let { GcListItem(lang.second["second.title"], value = it, modifier = Modifier.testTag(UsersTags.SECOND_ON)) }
            }
            FormText.userPageNotes(u, lang).forEach { GroupNote(it, modifier = Modifier.testTag(UsersTags.MUST_CHANGE)) }
            if (!own) {
                GcListSection {
                    GcListItem(f["users.resetPassword"], Modifier.savedFocus(FocusKeys.USER_PASSWORD), onClick = { open("user-password", u.id.toString()) })
                    if (FormText.mayResetSecondFactor(u, own)) {
                        Hairline(Modifier.padding(horizontal = dev.opencoach.mobile.ui.components.LocalListInset.current))
                        GcListItem(
                            lang.second["second.adminReset"], modifier = Modifier.testTag(UsersTags.SECOND_RESET),
                            onClick = { if (!busy) confirmer.ask(lang.second.fill("second.adminResetConfirm", "name" to u.username), lang.second["second.adminReset"]) { admin.resetSecondFactor(u.id) } },
                        )
                    }
                    Hairline(Modifier.padding(horizontal = dev.opencoach.mobile.ui.components.LocalListInset.current))
                    Box(Modifier.padding(horizontal = dev.opencoach.mobile.ui.components.LocalListInset.current)) {
                        if (u.disabled) {
                            // Inschakelen gives access back: it commits at once.
                            GcButton(f["users.enable"], { admin.setDisabled(u.id, false) }, busy = busy)
                        } else {
                            GcButton(f["users.disable"], { confirmer.ask(f.w("users.disableConfirm", "name" to u.username), f["users.disable"]) { admin.setDisabled(u.id, true) } }, busy = busy, destructive = true)
                        }
                    }
                }
            }
            note?.let { GroupNote(FormText.adminNote(it, lang), polite = true) }
            ConfirmCard(confirmer)
            val listed = (state as? LoadState.Data)?.value.orEmpty()
            if (!own) SetApartAction(f["users.delete"], null, {
                confirmer.ask(f.w("users.deleteConfirm", "name" to u.username), f["users.delete"]) {
                    // #145: the next user's row, else the previous one.
                    val wish = FocusKeys.afterRemoval(listed, u, { FocusKeys.user(it.id) }, FocusKeys.USERS)
                    admin.delete(u.id) { SavedFocus.wanted.value = wish; back() }
                }
            })
        }
    }
}

@Composable
internal fun UserAddPage(admin: AdminStore, api: OpenCoachApi, onBack: () -> Unit, debug: String? = null) {
    val lang = LocalLang.current
    val f = lang.forms
    val scope = rememberCoroutineScope()
    val form = remember {
        UserAddForm(scope, api, admin).apply {
            val known = (admin.users.state.value as? LoadState.Data)?.value?.map { it.id }
            focusOnSaved { FocusKeys.added("user", known, FocusKeys.USERS) }
        }
    }
    LaunchedEffect(debug) { if (debug == "error") form.debugState(listOf(dev.opencoach.mobile.state.FormError(Slot.USERNAME, dev.opencoach.mobile.state.Msg.USERNAME_TAKEN))) }
    val saving by form.saving.collectAsState()
    val role by form.role.collectAsState()
    FormPage(f["users.add.title"], form, onBack, confirm = f["users.add.submit"]) {
        FormTextField(f["users.col.username"], form.username, form::setUsername, enabled = !saving, error = form.errorText(Slot.USERNAME), keyboard = KeyboardType.Ascii, focusOnStart = true, help = f["users.add.usernameHint"])
        // Someone else's password: secure, and no content type (it must not land in the admin's own keychain).
        FormTextField(f["users.add.password"], form.password, form::setPassword, enabled = !saving, error = form.errorText(Slot.PASSWORD), secret = true, ime = ImeAction.Done, onDone = { form.save(onBack) },
            help = f.w("account.hint", "min" to MIN_PASSWORD_LENGTH.toString()))
        dev.opencoach.mobile.ui.components.GcSegmented(
            listOf(f["users.role.USER"], f["users.role.ADMIN"]), if (role == UserRole.ADMIN) 1 else 0, { form.setRole(if (it == 1) UserRole.ADMIN else UserRole.USER) },
            question = f["users.col.role"], enabled = !saving,
        )
    }
}

@Composable
internal fun UserResetPage(admin: AdminStore, api: OpenCoachApi, id: Long, onBack: () -> Unit) {
    val lang = LocalLang.current
    val f = lang.forms
    val scope = rememberCoroutineScope()
    val state by admin.users.state.collectAsState()
    // A page opened directly (a stale route, a snapshot) reads the list itself; no form, so no Opslaan, until the user is known.
    LaunchedEffect(admin) { if (admin.users.state.value is LoadState.Loading) admin.users.reload() }
    val user = (state as? LoadState.Data)?.value?.firstOrNull { it.id == id } ?: run {
        if (state is LoadState.Error) LoadFailedPage(f["users.title"], onBack) { admin.users.reload() }
        return
    }
    val form = remember(user.id) { UserResetForm(scope, api, admin, user).apply { focusOnSaved { FocusKeys.USER_PASSWORD } } }
    val saving by form.saving.collectAsState()
    FormPage(f["users.resetPassword"], form, onBack) {
        FormTextField(f["users.add.password"], form.password, form::setPassword, enabled = !saving, error = form.errorText(Slot.PASSWORD), secret = true, ime = ImeAction.Done, onDone = { form.save(onBack) }, focusOnStart = true,
            help = f.w("account.hint", "min" to MIN_PASSWORD_LENGTH.toString()))
    }
}
