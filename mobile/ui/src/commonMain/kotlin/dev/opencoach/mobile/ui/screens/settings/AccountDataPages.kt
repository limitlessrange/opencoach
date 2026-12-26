package dev.opencoach.mobile.ui.screens.settings

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.autofill.ContentType
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import dev.opencoach.mobile.api.DeleteState
import dev.opencoach.mobile.api.OpenCoachApi
import dev.opencoach.mobile.i18n.ownData
import dev.opencoach.mobile.i18n.v4
import dev.opencoach.mobile.state.AuthStore
import dev.opencoach.mobile.state.CodeProblem
import dev.opencoach.mobile.state.DeleteFlow
import dev.opencoach.mobile.state.ExportFlow
import dev.opencoach.mobile.state.ExportPhase
import dev.opencoach.mobile.state.LoadState
import dev.opencoach.mobile.text.AccountError
import dev.opencoach.mobile.text.AccountProblem
import dev.opencoach.mobile.text.AccountText
import dev.opencoach.mobile.ui.LocalLang
import dev.opencoach.mobile.ui.Page
import dev.opencoach.mobile.ui.components.ActionKind
import dev.opencoach.mobile.ui.components.BreakText
import dev.opencoach.mobile.ui.components.CodeAskField
import dev.opencoach.mobile.ui.components.GcButton
import dev.opencoach.mobile.ui.components.ResultLine
import dev.opencoach.mobile.ui.components.SetApartAction
import dev.opencoach.mobile.ui.components.Text
import dev.opencoach.mobile.ui.platform.LocalFileSharer
import dev.opencoach.mobile.ui.platform.ShareAnchor
import dev.opencoach.mobile.ui.platform.shareAnchor
import dev.opencoach.mobile.ui.theme.Gc

// ADR 0049 section 1.4 (#45): Instellingen > Gegevens > "Je gegevens downloaden" and Instellingen > Account > "Account verwijderen". Both are
// pages with their own buttons (not form pages: no Opslaan), reached only with a session (login off draws neither row).

/** Test tags of the two pages and their rows. */
object OwnDataTags {
    const val ROW_EXPORT = "settings-export-row"
    const val ROW_DELETE = "settings-delete-account-row"
    /** "Overal uitloggen" with its note (Account), for the gap to the delete card below it. */
    const val LOGOUT_ALL_BLOCK = "account-logout-all-block"
    const val EXPORT_PASSWORD = "export-password"
    const val EXPORT_NOTE = "export-note"
    const val EXPORT_SUBMIT = "export-submit"
    const val EXPORT_FETCHING = "export-fetching"
    const val EXPORT_READY = "export-ready"
    const val EXPORT_ERROR = "export-error"
    const val DELETE_SENTENCE = "delete-sentence"
    const val DELETE_PASSWORD = "delete-password"
    const val DELETE_SUBMIT = "delete-submit"
    const val DELETE_DOWNLOAD = "delete-download-link"
    const val DELETE_ERROR = "delete-error"
    const val DELETE_RETRY = "delete-read-retry"
}

/** `settings-export`: the intro, what is not in the file, the password and "Downloaden"; the button is busy until the file is whole. */
@Composable
internal fun ExportPage(api: OpenCoachApi, onBack: () -> Unit, debug: String? = null) {
    val lang = LocalLang.current
    val w = lang.ownData
    val langNow by rememberUpdatedState(lang)
    val scope = rememberCoroutineScope()
    val flow = remember(api) { ExportFlow(scope, api, { langNow }) }
    LaunchedEffect(debug) {
        when (debug) {
            "fetching" -> flow.debugState(fetching = true)
            "error" -> flow.debugState(error = AccountError(AccountProblem.TOO_MANY, minutes = 9))
            "ready" -> flow.debugState(ready = true)
            "code" -> flow.ask.debugState()
            "code-wrong" -> flow.ask.debugState(CodeProblem.WRONG)
        }
    }
    DisposableEffect(flow) { onDispose { flow.leave() } }
    val phase by flow.phase.collectAsState()
    val error by flow.error.collectAsState()
    val ready by flow.ready.collectAsState()
    val fetching = phase == ExportPhase.Fetching
    val anchor = remember { ShareAnchor() }
    val share = LocalFileSharer.current
    (phase as? ExportPhase.Ready)?.let { done -> LaunchedEffect(done) { share(done.file.path, anchor) { completed -> flow.sheetClosed(completed) } } }
    Column(Modifier.fillMaxSize()) {
        SubBar(w["export.title"], onBack)
        Page(maxWidth = 580.dp) {
            BreakText(w["export.intro"], style = Gc.type.subheadRegular, color = Gc.colors.ink)
            Box(Modifier.testTag(OwnDataTags.EXPORT_NOTE)) { Note(w["export.note"]) }
            Box(Modifier.padding(top = 16.dp).testTag(OwnDataTags.EXPORT_PASSWORD)) {
                FormTextField(
                    w["account.password"], flow.password, flow::setPassword, enabled = !fetching, secret = true,
                    contentType = ContentType.Password, ime = ImeAction.Done, onDone = { flow.submit() },
                )
            }
            val password by flow.password.collectAsState()
            CodeAskField(flow.ask, enabled = !fetching, onDone = { flow.submit() })
            GcButton(
                w["export.submit"], { flow.submit() }, Modifier.shareAnchor(anchor).testTag(OwnDataTags.EXPORT_SUBMIT), kind = ActionKind.Primary,
                busy = fetching, enabled = password.isNotEmpty() || fetching, fill = Gc.a11y.accessibilitySize,
            )
            if (fetching) {
                Text(
                    w["export.fetching"], style = Gc.type.footnote, color = Gc.colors.ink2,
                    modifier = Modifier.padding(vertical = 8.dp).testTag(OwnDataTags.EXPORT_FETCHING).semantics { liveRegion = LiveRegionMode.Polite },
                )
            }
            error?.let { ResultLine(AccountText.message(it, lang), Modifier.lineTag(OwnDataTags.EXPORT_ERROR)) }
            if (ready && error == null && !fetching) ResultLine(w["export.ready"], Modifier.lineTag(OwnDataTags.EXPORT_READY), rule = false)
        }
    }
}

/**
 * `settings-delete-account`: reads `GET /api/account`. The owner and the last admin get one sentence; everyone else the consequences, a door
 * to the download, the password and "Account verwijderen" with its confirmation (Annuleren first).
 */
@Composable
internal fun DeleteAccountPage(api: OpenCoachApi, auth: AuthStore, open: (String, String) -> Unit, onBack: () -> Unit, debug: String? = null) {
    val lang = LocalLang.current
    val w = lang.ownData
    val scope = rememberCoroutineScope()
    val flow = remember(api, auth) { DeleteFlow(scope, api, auth) }
    LaunchedEffect(flow) { flow.account.reload() }
    val confirmer = rememberConfirmer()
    LaunchedEffect(debug) {
        when (debug) {
            "busy" -> flow.debugState(busy = true)
            "error" -> flow.debugState(error = AccountError(AccountProblem.WRONG_PASSWORD))
            "confirm" -> confirmer.ask(w["delete.confirm"], w["delete.confirmVerb"]) { }
            "code" -> flow.ask.debugState()
            "code-wrong" -> flow.ask.debugState(CodeProblem.WRONG)
        }
    }
    DisposableEffect(flow) { onDispose { flow.leave() } }
    val read by flow.account.state.collectAsState()
    val password by flow.password.collectAsState()
    val busy by flow.busy.collectAsState()
    val error by flow.error.collectAsState()
    Column(Modifier.fillMaxSize()) {
        SubBar(w["delete.title"], onBack)
        Page(maxWidth = 580.dp) {
            when (val state = read) {
                LoadState.Loading -> Unit
                is LoadState.Error -> ResultLine(
                    AccountText.message(AccountText.of(state.error), lang), Modifier.lineTag(OwnDataTags.DELETE_ERROR),
                    action = lang.v4.retry, onAction = { flow.account.reload() },
                )
                is LoadState.Data -> when (state.value.delete) {
                    DeleteState.OWNER -> Sentence(w["delete.owner"])
                    DeleteState.LAST_ADMIN -> Sentence(w["delete.lastAdmin"])
                    DeleteState.ALLOWED, DeleteState.UNKNOWN -> {
                        Sentence(w["delete.intro"])
                        Note(w["delete.backups"])
                        Note(w["delete.feedback"])
                        GcButton(
                            w["delete.downloadFirst"], { open("export", "") }, Modifier.testTag(OwnDataTags.DELETE_DOWNLOAD), enabled = !busy,
                        )
                        Box(Modifier.testTag(OwnDataTags.DELETE_PASSWORD)) {
                            FormTextField(
                                w["account.password"], flow.password, flow::setPassword, enabled = !busy, secret = true,
                                contentType = ContentType.Password, ime = ImeAction.Done,
                            )
                        }
                        CodeAskField(flow.ask, enabled = !busy, onDone = { })
                        // The question stands in the place of the verb it is about (not above a second, live copy of it).
                        if (confirmer.pending != null) ConfirmCard(confirmer) else SetApartAction(
                            w["delete.submit"], null,
                            {
                                if (password.isNotEmpty() && !busy && !flow.ask.blocksSend()) {
                                    flow.asked()
                                    confirmer.ask(w["delete.confirm"], w["delete.confirmVerb"]) { flow.confirm() }
                                }
                            },
                            Modifier.testTag(OwnDataTags.DELETE_SUBMIT),
                            enabled = !busy && password.isNotEmpty(),
                        )
                        if (busy) Text(w["delete.submit"] + "…", style = Gc.type.footnote, color = Gc.colors.ink2, modifier = Modifier.padding(vertical = 4.dp).semantics { liveRegion = LiveRegionMode.Polite })
                        error?.let { ResultLine(AccountText.message(it, lang), Modifier.lineTag(OwnDataTags.DELETE_ERROR)) }
                    }
                }
            }
        }
    }
}

/** A result line as one node (its text is what a test and a screen reader read), tagged. */
internal fun Modifier.lineTag(tag: String): Modifier = testTag(tag).semantics(mergeDescendants = true) {}

@Composable
private fun Sentence(text: String) {
    BreakText(text, style = Gc.type.subheadRegular, color = Gc.colors.ink, modifier = Modifier.testTag(OwnDataTags.DELETE_SENTENCE))
}

/** A footnote under the text above it, at the page's own edge (these pages are not list groups, so no list inset). */
@Composable
private fun Note(text: String) {
    BreakText(text, style = Gc.type.footnote, color = Gc.colors.ink2, modifier = Modifier.padding(top = 8.dp))
}
