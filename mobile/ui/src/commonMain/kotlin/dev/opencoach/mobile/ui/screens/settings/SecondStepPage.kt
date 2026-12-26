package dev.opencoach.mobile.ui.screens.settings

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.autofill.ContentType
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import dev.opencoach.mobile.api.OpenCoachApi
import dev.opencoach.mobile.api.SecondFactorState
import dev.opencoach.mobile.i18n.Lang
import dev.opencoach.mobile.i18n.ownData
import dev.opencoach.mobile.i18n.second
import dev.opencoach.mobile.i18n.v4
import dev.opencoach.mobile.state.CodeProblem
import dev.opencoach.mobile.state.HoldForm
import dev.opencoach.mobile.text.AccountError
import dev.opencoach.mobile.text.AccountProblem
import dev.opencoach.mobile.ui.components.CodeAskField
import dev.opencoach.mobile.state.LoadState
import dev.opencoach.mobile.state.Loader
import dev.opencoach.mobile.state.SecondAsk
import dev.opencoach.mobile.state.SecondPhase
import dev.opencoach.mobile.state.SecondStepFlow
import dev.opencoach.mobile.text.AccountText
import dev.opencoach.mobile.text.SecondError
import dev.opencoach.mobile.text.SecondProblem
import dev.opencoach.mobile.text.SecondText
import dev.opencoach.mobile.ui.LocalLang
import dev.opencoach.mobile.ui.LocalNativeNav
import dev.opencoach.mobile.ui.Page
import dev.opencoach.mobile.ui.components.ActionKind
import dev.opencoach.mobile.ui.components.BreakText
import dev.opencoach.mobile.ui.components.CodeField
import dev.opencoach.mobile.ui.components.GcButton
import dev.opencoach.mobile.ui.components.GcListItem
import dev.opencoach.mobile.ui.components.GcListSection
import dev.opencoach.mobile.ui.i18n.redesign
import dev.opencoach.mobile.ui.components.ResultLine
import dev.opencoach.mobile.ui.components.Text
import dev.opencoach.mobile.ui.platform.LocalLinkOpener
import dev.opencoach.mobile.ui.platform.rememberCopier
import dev.opencoach.mobile.ui.theme.Gc

// ADR 0049 section 3.1, 3.2 and 3.6 (#47): Instellingen > Account > Tweede stap. A page with its own buttons (not a form page: no Opslaan), reached only
// with a session. Every decision is in SecondStepFlow and SecondText (shared); this file draws them. The key and the ten codes break only BETWEEN groups
// (one Text per group in a FlowRow), at any text size.

/** Test tags of the page. */
object SecondTags {
    const val ROW = "settings-second-step-row"
    const val INTRO = "second-intro"
    const val OLD_APPS = "second-old-apps"
    const val PASSWORD = "second-password"
    const val START = "second-start"
    const val LINE = "second-line"
    const val OPEN_APP = "second-open-app"
    const val NO_APP = "second-no-app"
    const val KEY_LABEL = "second-key-label"
    const val KEY = "second-key"
    const val KEY_GROUP_PREFIX = "second-key-group-"
    const val COPY_KEY = "second-copy-key"
    const val CODE = "second-code"
    const val TURN_ON = "second-turn-on"
    const val CLOCK = "second-clock"
    const val CODES_TITLE = "second-codes-title"
    const val CODES_INTRO = "second-codes-intro"
    const val CODES = "second-codes"
    const val CODE_PREFIX = "second-code-"
    const val CODE_GROUP = "-group-"
    const val COPY_CODES = "second-copy-codes"
    const val COPIED = "second-copied"
    const val CODES_DONE = "second-codes-done"
    const val ON_SINCE = "second-on-since"
    const val CODES_LEFT = "second-codes-left"
    const val CODES_UNSEEN = "second-codes-unseen"
    const val NEW_CODES = "second-new-codes"
    const val TURN_OFF = "second-turn-off"
    const val ASK = "second-ask"
    const val ASK_PASSWORD = "second-ask-password"
    const val ASK_CODE = "second-ask-code"
    const val ASK_SUBMIT = "second-ask-submit"
    const val ASK_CANCEL = "second-ask-cancel"
    const val READ_ERROR = "second-read-error"
}

/**
 * `settings-second-step`. [status] is the row's state in Account (read again when this page changes it). [debug] starts the page in a state for the
 * JVM snapshots: `key`, `key-error`, `key-noapp`, `key-busy`, `codes`, `codes-new`, `on`, `on-few`, `on-one`, `on-none`, `ask-new`, `ask-off`, `ask-error`,
 * `off-error`, `off-busy`, `read-error`, `confirm`.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SecondStepPage(api: OpenCoachApi, status: Loader<SecondFactorState>?, onBack: () -> Unit, debug: String? = null) {
    val lang = LocalLang.current
    val w = lang.second
    val scope = rememberCoroutineScope()
    val opener by rememberUpdatedState(LocalLinkOpener.current)
    val flow = remember(api) { SecondStepFlow(scope, api, openLink = { url, done -> opener(url, done) }, changed = { status?.reload() }) }
    val confirmer = rememberConfirmer()
    val native = LocalNativeNav.current
    val hold = remember(flow) { HoldForm(flow.held, flow.blocking) }
    DisposableEffect(native, hold) {
        native?.forms?.register(hold)
        onDispose { native?.forms?.unregister(hold) }
    }
    LaunchedEffect(flow, debug) { if (debug == null) flow.load() else debugSecond(flow, debug, confirmer, w) }
    DisposableEffect(flow) { onDispose { flow.leave() } }
    val phase by flow.phase.collectAsState()
    val ask by flow.ask.collectAsState()
    val busy by flow.busy.collectAsState()
    val error by flow.error.collectAsState()
    val holding by flow.holding.collectAsState()
    // The Compose chrome's own back: with the codes on screen it asks first (the native shell holds the back button and the swipe itself).
    val blocking by flow.blocking.collectAsState()
    // While "Aanzetten" or "Nieuwe herstelcodes" runs leaving waits, without a question.
    val back = { if (blocking) Unit else if (holding) confirmer.ask(w["second.codesLeave"], w["second.codesDone"], cancel = w["second.codesStay"]) { onBack() } else onBack() }
    Column(Modifier.fillMaxSize()) {
        SubBar(w["second.title"], back)
        Page(maxWidth = 580.dp) {
            when (val p = phase) {
                SecondPhase.Loading -> Unit
                is SecondPhase.ReadError -> ResultLine(
                    AccountText.message(p.error, lang), Modifier.lineTag(SecondTags.READ_ERROR), action = lang.v4.retry, onAction = { flow.load() },
                )
                SecondPhase.Off -> OffBlock(flow, busy, error, lang)
                is SecondPhase.Key -> KeyBlock(flow, p, busy, error, lang)
                is SecondPhase.Codes -> CodesBlock(flow, p, confirmer, lang)
                is SecondPhase.On -> OnBlock(flow, p, ask, busy, error, confirmer, lang)
            }
            // A question stands where it belongs: above the codes (the back), in the place of the form's buttons (turn off); else here.
            val own = phase is SecondPhase.Codes || (phase is SecondPhase.On && ask == SecondAsk.TURN_OFF)
            if (!own) ConfirmCard(confirmer)
        }
    }
}

@Composable
private fun OffBlock(flow: SecondStepFlow, busy: Boolean, error: SecondError?, lang: Lang) {
    val w = lang.second
    val password by flow.password.collectAsState()
    BreakText(w["second.intro"], style = Gc.type.subheadRegular, color = Gc.colors.ink, modifier = Modifier.testTag(SecondTags.INTRO))
    BreakText(w["second.oldApps"], style = Gc.type.footnote, color = Gc.colors.ink2, modifier = Modifier.testTag(SecondTags.OLD_APPS))
    Box(Modifier.padding(top = 8.dp).testTag(SecondTags.PASSWORD)) {
        FormTextField(
            lang.ownData["account.password"], flow.password, flow::setPassword, enabled = !busy, secret = true,
            contentType = ContentType.Password, ime = ImeAction.Done, onDone = { flow.start() },
        )
    }
    GcButton(
        w["second.start"], { flow.start() }, Modifier.testTag(SecondTags.START), kind = ActionKind.Primary,
        busy = busy, enabled = password.isNotEmpty() || busy, fill = Gc.a11y.accessibilitySize,
    )
    error?.let { ErrorLine(it, lang) }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun KeyBlock(flow: SecondStepFlow, key: SecondPhase.Key, busy: Boolean, error: SecondError?, lang: Lang) {
    val w = lang.second
    val noApp by flow.noApp.collectAsState()
    val code by flow.code.collectAsState()
    val focusKey by flow.focusKey.collectAsState()
    val copy = rememberCopier()
    var copied by remember(key) { mutableStateOf(false) }
    // The app draws no QR code (ADR 0049 section 3.5: web only), so there is no `second.scan` line: the button comes first.
    GcButton(w["second.openApp"], { flow.openApp() }, Modifier.testTag(SecondTags.OPEN_APP), kind = ActionKind.Secondary, fill = Gc.a11y.accessibilitySize)
    if (noApp) ResultLine(w["second.noApp"], Modifier.lineTag(SecondTags.NO_APP))
    BreakText(w["second.keyLabel"], style = Gc.type.subhead, color = Gc.colors.ink, modifier = Modifier.padding(top = 8.dp).testTag(SecondTags.KEY_LABEL))
    FlowRow(
        Modifier.testTag(SecondTags.KEY).semantics(mergeDescendants = true) {},
        horizontalArrangement = Arrangement.spacedBy(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        SecondText.keyGroups(key.secret).forEachIndexed { i, g ->
            Text(g, style = Gc.type.bodyStrong, color = Gc.colors.ink, softWrap = false, modifier = Modifier.testTag(SecondTags.KEY_GROUP_PREFIX + i))
        }
    }
    CopyButton(w["second.copy"], copied, w["second.copied"], Modifier.testTag(SecondTags.COPY_KEY), lang) { copy(SecondText.keyToCopy(key.secret)); copied = true }
    Box(Modifier.padding(top = 8.dp).testTag(SecondTags.CODE)) {
        CodeField(
            code, flow::setCode, error = error?.takeIf { it.atCode() }?.let { SecondText.message(it, lang) }, label = w["second.code"], enabled = !busy,
            focusKey = focusKey, onDone = { flow.confirm() },
        )
    }
    if (error?.problem == SecondProblem.WRONG) {
        BreakText(w["second.clock"], style = Gc.type.footnote, color = Gc.colors.ink2, modifier = Modifier.padding(start = 16.dp).testTag(SecondTags.CLOCK))
    }
    GcButton(w["second.turnOn"], { flow.confirm() }, Modifier.testTag(SecondTags.TURN_ON), kind = ActionKind.Primary, busy = busy, fill = Gc.a11y.accessibilitySize)
    error?.takeIf { !it.atCode() }?.let { ErrorLine(it, lang) }
}

/** The wrong or empty code stands under the code field; every other refusal (the password, a limit, no network) under the button. */
private fun SecondError.atCode() = problem == SecondProblem.WRONG || problem == SecondProblem.EMPTY

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CodesBlock(flow: SecondStepFlow, codes: SecondPhase.Codes, confirmer: Confirmer, lang: Lang) {
    val w = lang.second
    val copy = rememberCopier()
    var copied by remember(codes) { mutableStateOf(false) }
    // The question of the back (Compose chrome) stands above the codes, not under ten of them.
    ConfirmCard(confirmer)
    Text(w["second.codesTitle"], style = Gc.type.title3, color = Gc.colors.ink, modifier = Modifier.testTag(SecondTags.CODES_TITLE).semantics { liveRegion = LiveRegionMode.Polite })
    BreakText(w["second.codesIntro"], style = Gc.type.subheadRegular, color = Gc.colors.ink, modifier = Modifier.testTag(SecondTags.CODES_INTRO))
    // A code that wraps has its lines 2.dp apart; the next code stands further off, so the eye sees where one ends. No gap after a hyphen
    // ("7K2M-" "9XQ4-" is one code), and 16 from the intro to the first code.
    Column(Modifier.padding(top = 8.dp).testTag(SecondTags.CODES), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        codes.codes.forEachIndexed { i, code ->
            FlowRow(
                Modifier.testTag(SecondTags.CODE_PREFIX + i).semantics(mergeDescendants = true) {},
                horizontalArrangement = Arrangement.spacedBy(0.dp), verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                val groups = SecondText.codeGroups(code)
                groups.forEachIndexed { g, text ->
                    Text(
                        if (g < groups.lastIndex) "$text-" else text, style = Gc.type.bodyStrong, color = Gc.colors.ink, softWrap = false,
                        modifier = Modifier.testTag(SecondTags.CODE_PREFIX + i + SecondTags.CODE_GROUP + g),
                    )
                }
            }
        }
    }
    // As far from the last code as the codes are from each other.
    CopyButton(w["second.copy"], copied, w["second.copied"], Modifier.padding(top = 16.dp).testTag(SecondTags.COPY_CODES), lang) { copy(SecondText.codesToCopy(codes.codes)); copied = true }
    GcButton(w["second.codesDone"], { flow.codesDone() }, Modifier.testTag(SecondTags.CODES_DONE), kind = ActionKind.Primary, fill = Gc.a11y.accessibilitySize)
}

@Composable
private fun OnBlock(
    flow: SecondStepFlow, on: SecondPhase.On, ask: SecondAsk?, busy: Boolean, error: SecondError?, confirmer: Confirmer,
    lang: Lang,
) {
    val w = lang.second
    BreakText(SecondText.onSince(on.since, lang), style = Gc.type.subheadRegular, color = Gc.colors.ink, modifier = Modifier.testTag(SecondTags.ON_SINCE))
    // Few codes left asks for new ones: that line is heavier than the date line above it.
    val few = on.left <= 3
    BreakText(
        SecondText.codesLeft(on.left, lang), style = if (few) Gc.type.subhead else Gc.type.subheadRegular, color = Gc.colors.ink,
        modifier = Modifier.testTag(SecondTags.CODES_LEFT),
    )
    // Codes made that never got shown: said above the two rows, also after the form closed (ADR 0049 section 3.6).
    val unseen by flow.codesUnseen.collectAsState()
    if (unseen) ResultLine(w["second.codesUnseen"], Modifier.lineTag(SecondTags.CODES_UNSEEN))
    // The form stands directly under the row that opened it, the other row after it (reading order: row, form, other row). The rows unfold in place:
    // ⌄ closed, ⌃ open, and a tap on the open row closes it. Another row's question of the Compose chrome must not outlive the switch.
    GcListSection {
        AskRow(flow, SecondAsk.NEW_CODES, ask, confirmer, lang)
        if (ask != SecondAsk.NEW_CODES) AskRow(flow, SecondAsk.TURN_OFF, ask, confirmer, lang)
    }
    if (ask != null) AskBlock(flow, ask, busy, error, confirmer, lang)
    if (ask == SecondAsk.NEW_CODES) GcListSection { AskRow(flow, SecondAsk.TURN_OFF, ask, confirmer, lang) }
}

@Composable
private fun AskRow(flow: SecondStepFlow, kind: SecondAsk, open: SecondAsk?, confirmer: Confirmer, lang: Lang) {
    val state = lang.redesign[if (open == kind) "disclosure.expanded" else "disclosure.collapsed"]
    GcListItem(
        lang.second[if (kind == SecondAsk.NEW_CODES) "second.newCodes" else "second.turnOff"],
        modifier = Modifier.testTag(if (kind == SecondAsk.NEW_CODES) SecondTags.NEW_CODES else SecondTags.TURN_OFF),
        disclosure = open == kind, stateDescription = state,
        onClick = { confirmer.pending = null; if (open == kind) flow.cancelAsk() else flow.openAsk(kind) },
    )
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun AskBlock(flow: SecondStepFlow, ask: SecondAsk, busy: Boolean, error: SecondError?, confirmer: Confirmer, lang: Lang) {
    val w = lang.second
    val password by flow.password.collectAsState()
    val verb = if (ask == SecondAsk.NEW_CODES) w["second.newCodes"] else w["second.turnOff"]
    val submit = {
        if (ask == SecondAsk.TURN_OFF) {
            // The code is checked first (like "Account verwijderen"): the question about turning off comes only when the form could be sent.
            if (password.isNotEmpty() && !busy && !flow.askCode.blocksSend()) confirmer.ask(w["second.turnOffConfirm"], w["second.turnOffVerb"]) { flow.submitAsk() }
        } else flow.submitAsk()
    }
    // The form opens below the fold on a long page at the large sizes: bring it into view.
    val view = remember { BringIntoViewRequester() }
    LaunchedEffect(ask) { view.bringIntoView() }
    val asking = ask == SecondAsk.TURN_OFF && confirmer.pending != null
    Column(Modifier.padding(top = 16.dp).bringIntoViewRequester(view).testTag(SecondTags.ASK), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (ask == SecondAsk.NEW_CODES) BreakText(w["second.newCodesNote"], style = Gc.type.footnote, color = Gc.colors.ink2, modifier = Modifier.padding(bottom = 8.dp))
        Box(Modifier.testTag(SecondTags.ASK_PASSWORD)) {
            FormTextField(
                lang.ownData["account.password"], flow.password, flow::setPassword, enabled = !busy && !asking, secret = true,
                contentType = ContentType.Password, ime = ImeAction.Next,
            )
        }
        // A phone code or a recovery code: the same field and "Herstelcode gebruiken" switch as at login and in the password forms. No focus when the
        // form opens: the password above is still empty. While the turn-off question stands both fields wait.
        Box(Modifier.testTag(SecondTags.ASK_CODE)) { CodeAskField(flow.askCode, enabled = !busy && !asking, onDone = { submit() }, focusOnStart = false) }
        if (asking) {
            // The turn-off question (Compose chrome) stands where the buttons were: the eye is there.
            ConfirmCard(confirmer)
        } else {
            GcButton(
                verb, { submit() }, Modifier.testTag(SecondTags.ASK_SUBMIT), kind = ActionKind.Primary, busy = busy,
                enabled = password.isNotEmpty() || busy, fill = Gc.a11y.accessibilitySize,
            )
            error?.takeIf { !it.atCode() }?.let { ErrorLine(it, lang) }
            GcButton(lang.v4.cancel, { flow.cancelAsk() }, Modifier.testTag(SecondTags.ASK_CANCEL), enabled = !busy)
        }
    }
}

@Composable
private fun CopyButton(label: String, copied: Boolean, copiedWord: String, modifier: Modifier, lang: Lang, onCopy: () -> Unit) {
    Column(modifier) {
        GcButton(label, onCopy, kind = ActionKind.Secondary, fill = Gc.a11y.accessibilitySize, spoken = label)
        if (copied) Text(copiedWord, style = Gc.type.footnote, color = Gc.colors.ink2, modifier = Modifier.padding(top = 4.dp).testTag(SecondTags.COPIED).semantics { liveRegion = LiveRegionMode.Polite })
    }
}

@Composable
private fun ErrorLine(e: SecondError, lang: Lang) {
    ResultLine(SecondText.message(e, lang), Modifier.lineTag(SecondTags.LINE))
}

private fun debugSecond(flow: SecondStepFlow, debug: String, confirmer: Confirmer, w: dev.opencoach.mobile.i18n.SecondDict) {
    val key = SecondPhase.Key("GEZDGNBVGY3TQOJQGEZDGNBVGY3TQOJQ", "otpauth://totp/OpenCoach:sam?secret=GEZDGNBVGY3TQOJQGEZDGNBVGY3TQOJQ&issuer=OpenCoach")
    val codes = SecondPhase.Codes(
        listOf(
            "7K2M-9XQ4-T0VB-3HNP", "C5RD-8W1Z-JF6A-Y2SE", "0QXT-M4B7-9KGV-5NCR", "H3PZ-6E8D-W2YJ-1FAS", "V9NC-R0K5-4TMX-8QBG",
            "2JWF-A7S3-PZ6H-D1YE", "X4GB-5V9R-0CNK-7TMQ", "E8YS-1DHJ-3WAF-6ZP2", "N6TQ-K2CM-8RXB-4V0G", "9FAE-Z3YP-7SJD-H5W1",
        ),
    )
    val since = "2026-12-22T19:30:00Z"
    val wrong = SecondError(SecondProblem.WRONG)
    when (debug) {
        "off-error" -> flow.debugState(SecondPhase.Off, error = SecondError(SecondProblem.NO_KEY))
        "off-busy" -> flow.debugState(SecondPhase.Off, busy = true)
        "off" -> flow.debugState(SecondPhase.Off)
        "read-error" -> flow.debugState(SecondPhase.ReadError(dev.opencoach.mobile.text.AccountError(dev.opencoach.mobile.text.AccountProblem.UNREACHABLE)))
        "key" -> flow.debugState(key)
        "key-error" -> flow.debugState(key, error = wrong)
        "key-noapp" -> flow.debugState(key, noApp = true)
        "key-busy" -> flow.debugState(key, busy = true)
        "codes", "codes-new" -> flow.debugState(codes)
        "on" -> flow.debugState(SecondPhase.On(since, 10))
        "on-unseen" -> flow.debugState(SecondPhase.On(since, 10), codesUnseen = true)
        "on-few" -> flow.debugState(SecondPhase.On(since, 2))
        "on-one" -> flow.debugState(SecondPhase.On(since, 1))
        "on-none" -> flow.debugState(SecondPhase.On(since, 0))
        "ask-new" -> flow.debugState(SecondPhase.On(since, 10), ask = SecondAsk.NEW_CODES)
        "ask-off" -> flow.debugState(SecondPhase.On(since, 10), ask = SecondAsk.TURN_OFF)
        "ask-error" -> { flow.debugState(SecondPhase.On(since, 10), ask = SecondAsk.NEW_CODES); flow.askCode.debugState(CodeProblem.WRONG) }
        "ask-new-recovery" -> { flow.debugState(SecondPhase.On(since, 10), ask = SecondAsk.NEW_CODES); flow.askCode.debugState(recovery = true) }
        "ask-recovery" -> { flow.debugState(SecondPhase.On(since, 10), ask = SecondAsk.TURN_OFF); flow.askCode.debugState(recovery = true) }
        "ask-recovery-wrong" -> { flow.debugState(SecondPhase.On(since, 10), ask = SecondAsk.TURN_OFF); flow.askCode.debugState(CodeProblem.WRONG, recovery = true) }
        "ask-nokey" -> { flow.debugState(SecondPhase.On(since, 10), ask = SecondAsk.TURN_OFF); flow.askCode.debugState(CodeProblem.KEY_MISSING, recovery = true) }
        "ask-error-other" -> flow.debugState(SecondPhase.On(since, 10), ask = SecondAsk.NEW_CODES, error = SecondError(SecondProblem.ACCOUNT, AccountError(AccountProblem.UNREACHABLE)))
        "confirm" -> {
            flow.debugState(SecondPhase.On(since, 10), ask = SecondAsk.TURN_OFF)
            confirmer.ask(w["second.turnOffConfirm"], w["second.turnOffVerb"]) { }
        }
    }
}
