package dev.garmincoach.mobile.ui.screens.login

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.autofill.ContentType
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.contentType
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import dev.garmincoach.mobile.i18n.auth
import dev.garmincoach.mobile.settings.AppSettings
import dev.garmincoach.mobile.state.AuthState
import dev.garmincoach.mobile.state.AuthStore
import dev.garmincoach.mobile.state.LoginError
import dev.garmincoach.mobile.ui.LocalLang
import dev.garmincoach.mobile.ui.LocalRegular
import dev.garmincoach.mobile.ui.Page
import dev.garmincoach.mobile.ui.components.ActionKind
import dev.garmincoach.mobile.ui.components.GcButton
import dev.garmincoach.mobile.ui.components.Spinner
import dev.garmincoach.mobile.ui.components.gcClickable
import dev.garmincoach.mobile.ui.platform.withGcIme
import dev.garmincoach.mobile.ui.theme.Gc
import kotlinx.coroutines.delay

/**
 * The login screen (ADR 0018 section 7, design v4): the wordmark, "Inloggen" as the lede, the server address,
 * username and password on surface fields, one ink button. A result is one inline line with an ink rule; the retry
 * is a text button on that line (never a second button). The keyboard goes away on submit.
 */
@Composable
fun LoginScreen(auth: AuthStore, settings: AppSettings) {
    val w = LocalLang.current.auth
    val state by auth.state.collectAsState()
    val login = state as? AuthState.LoginRequired
    val busy = login?.busy == true
    val serverUrl by settings.serverUrl.collectAsState()
    var server by remember { mutableStateOf(serverUrl) }
    var username by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    val focus = LocalFocusManager.current
    val submit = {
        if (!busy) {
            focus.clearFocus()
            auth.login(server, username, password)
        }
    }
    val retry = {
        if (!busy) {
            focus.clearFocus()
            auth.retry(server)
        }
    }
    // The first edit after an error removes the old message; a wrong password is cleared as the web does.
    val edited = { if (login?.error != null && !busy) auth.clearError() }
    LaunchedEffect(login?.error) { if (login?.error?.kind == LoginError.Kind.INVALID_CREDENTIALS) password = "" }

    val formClock = rememberFormClock()
    CompositionLocalProvider(LocalFormIntroMs provides formClock) {
        AuthPage {
            Text(w.title, style = Gc.type.ledeNarrow, color = Gc.colors.ink, modifier = Modifier.formRise(0).semantics { heading() })
            Text(w.intro, style = Gc.type.subheadRegular, color = Gc.colors.ink2, modifier = Modifier.formRise(1).padding(top = 6.dp))
            Column(Modifier.padding(top = 24.dp), verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(16.dp)) {
                Field(w.server, server, { server = it; edited() }, KeyboardType.Uri, ImeAction.Next, null, rise = 2) { focus.moveFocus(FocusDirection.Next) }
                Field(w.username, username, { username = it; edited() }, KeyboardType.Ascii, ImeAction.Next, ContentType.Username, rise = 4) { focus.moveFocus(FocusDirection.Next) }
                Field(w.password, password, { password = it; edited() }, KeyboardType.Password, ImeAction.Done, ContentType.Password, secret = true, rise = 6) { submit() }
            }
            if (login != null && (login.error != null || (login.canRetry && !busy))) {
                ResultLine(login.error?.let { w.error(it) }, if (login.canRetry && !busy) w.retry else null) { retry() }
            }
            // The real Primary (V5-3 §2.5); while busy it shows its spinner, ignores taps and announces "Inloggen…" as its state.
            GcButton(
                w.logIn, { submit() },
                modifier = Modifier.formRise(8).padding(top = Gc.spacing.s12).semantics { if (busy) stateDescription = w.loggingIn },
                kind = ActionKind.Primary, busy = busy, fill = true,
            )
        }
    }
}

/**
 * The page frame shared by the login and the checking screen: the ghost mark behind the screen's top-right corner, then the 480 dp page
 * with the brand block (the mark, "OpenCoach", docs/design/brand/login.md) and the content; top offset on iPad.
 */
@Composable
private fun AuthPage(content: @Composable () -> Unit) {
    val focus = LocalFocusManager.current
    val clock = rememberBrandClock()
    Box(Modifier.fillMaxSize().background(Gc.colors.bg).imePadding().pointerInput(Unit) { detectTapGestures { focus.clearFocus() } }) {
        GhostMark(clock)
        Page(maxWidth = 480.dp) {
            Column(Modifier.fillMaxWidth().padding(top = if (LocalRegular.current) 96.dp else 0.dp)) {
                BrandBlock(clock)
                content()
            }
        }
    }
}

/** One inline result: a 3 dp ink rule, the message (560), and the retry as an ink text button under it. */
@Composable
private fun ResultLine(message: String?, retryLabel: String?, onRetry: () -> Unit) {
    val c = Gc.colors
    Row(Modifier.padding(top = Gc.spacing.s8).height(IntrinsicSize.Min)) {
        Box(Modifier.width(3.dp).fillMaxHeight().background(c.ink))
        Column(Modifier.padding(start = 12.dp)) {
            if (message != null) {
                Text(message, style = Gc.type.subhead, color = c.ink, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
            }
            if (retryLabel != null) {
                Box(Modifier.heightIn(min = 44.dp).gcClickable(role = Role.Button, onClick = onRetry), contentAlignment = Alignment.CenterStart) {
                    Text(retryLabel, style = Gc.type.body.copy(fontWeight = FontWeight(600)), color = c.ink)
                }
            }
        }
    }
}

/** A labelled text field: surface fill with an edge outline (control radius, at least 48 pt). VoiceOver reads the label once. */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun Field(
    label: String,
    value: String,
    onChange: (String) -> Unit,
    keyboard: KeyboardType,
    ime: ImeAction,
    type: ContentType?,
    secret: Boolean = false,
    /** The place of the label in the form's entry stagger; the field itself is the next one. */
    rise: Int = 0,
    action: () -> Unit,
) {
    val c = Gc.colors
    Column {
        Text(label, style = Gc.type.subhead, color = c.ink2, modifier = Modifier.formRise(rise).padding(bottom = 6.dp).clearAndSetSemantics { })
        BasicTextField(
            value = value,
            onValueChange = onChange,
            singleLine = true,
            textStyle = Gc.type.body.copy(color = c.ink),
            cursorBrush = SolidColor(c.ink),
            visualTransformation = if (secret) PasswordVisualTransformation() else VisualTransformation.None,
            keyboardOptions = KeyboardOptions(
                capitalization = KeyboardCapitalization.None,
                autoCorrectEnabled = false,
                keyboardType = keyboard,
                imeAction = ime,
            ).withGcIme(),
            keyboardActions = KeyboardActions(onNext = { action() }, onDone = { action() }),
            modifier = Modifier.fillMaxWidth().formRise(rise + 1).semantics {
                contentDescription = label
                if (type != null) contentType = type
            },
            decorationBox = { field ->
                Box(
                    Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(Gc.shapes.control).background(c.surface)
                        .border(1.dp, c.edge, Gc.shapes.control).padding(horizontal = 14.dp, vertical = 12.dp),
                    contentAlignment = Alignment.CenterStart,
                ) { field() }
            },
        )
    }
}

internal const val CHECKING_SPINNER_TAG = "checking-spinner"

/**
 * The state while the first session check runs (R12): the login's own frame (brand block in place), and under it the
 * standard spinner in ink2 beside "Verbinden met <host>…". For the first 250 ms only the brand block shows (D17): a fast
 * answer never flashes the spinner, and the screen is never blank. When the server does not answer ([AuthState.Unreachable])
 * the same frame says so: "Kan <host> niet bereiken." with "Opnieuw proberen" and "Ander adres" (an inline server field with
 * Opslaan, which saves and checks again at once). One ink Primary at a time (D6).
 */
@Composable
fun CheckingScreen(auth: AuthStore, settings: AppSettings) {
    val state by auth.state.collectAsState()
    val unreachable = state as? AuthState.Unreachable
    CheckingFrame(
        unreachable = unreachable != null,
        invalidUrl = unreachable?.invalidUrl == true,
        settings = settings,
        onRetry = { auth.recheck() },
        onSave = { auth.useServer(it) },
    )
}

/** The checking frame without the store: what [CheckingScreen] draws, so a snapshot can hold any state of it. */
@Composable
internal fun CheckingFrame(
    unreachable: Boolean,
    invalidUrl: Boolean,
    settings: AppSettings,
    onRetry: () -> Unit,
    onSave: (String) -> Unit,
    startEditing: Boolean = false,
) {
    val w = LocalLang.current.auth
    val serverUrl by settings.serverUrl.collectAsState()
    val host = serverUrl.substringAfter("://").substringBefore('/')
    var show by remember { mutableStateOf(false) }
    LaunchedEffect(unreachable) { show = false; if (!unreachable) { delay(250); show = true } }
    var editing by remember(unreachable) { mutableStateOf(startEditing) }
    var server by remember(unreachable) { mutableStateOf(serverUrl) }
    val focus = LocalFocusManager.current
    AuthPage {
        if (unreachable) {
            val c = Gc.colors
            Row(Modifier.height(IntrinsicSize.Min)) {
                Box(Modifier.width(3.dp).fillMaxHeight().background(c.ink))
                Column(Modifier.padding(start = 12.dp).semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite }) {
                    Text(w.unreachable(host), style = Gc.type.subhead.copy(fontWeight = FontWeight(560)), color = c.ink)
                    Text(w.unreachableHint, style = Gc.type.subheadRegular, color = c.ink2, modifier = Modifier.padding(top = 4.dp))
                }
            }
            Column(Modifier.padding(top = 24.dp), verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(12.dp)) {
                if (editing) {
                    Field(w.server, server, { server = it }, KeyboardType.Uri, ImeAction.Done, null) { focus.clearFocus(); onSave(server) }
                    if (invalidUrl) Text(w.invalidUrl, style = Gc.type.subhead, color = c.ink, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
                    GcButton(w.saveAddress, { focus.clearFocus(); onSave(server) }, kind = ActionKind.Primary, fill = true)
                    GcButton(w.retry, { focus.clearFocus(); onRetry() }, kind = ActionKind.Secondary, fill = true)
                } else {
                    GcButton(w.retry, onRetry, kind = ActionKind.Primary, fill = true)
                    GcButton(w.otherAddress, { editing = true }, kind = ActionKind.Secondary, fill = true)
                }
            }
        } else {
            Row(
                Modifier.heightIn(min = 40.dp).semantics(mergeDescendants = true) { if (show) contentDescription = w.checking(host) },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (show) {
                    Spinner(Modifier.testTag(CHECKING_SPINNER_TAG), color = Gc.colors.ink2)
                    Text(w.checking(host), style = Gc.type.subheadRegular, color = Gc.colors.ink2, modifier = Modifier.padding(start = 12.dp))
                }
            }
        }
    }
}
