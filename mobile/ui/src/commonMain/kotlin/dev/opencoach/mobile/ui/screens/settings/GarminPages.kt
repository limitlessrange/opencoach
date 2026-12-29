package dev.opencoach.mobile.ui.screens.settings

import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.foundation.text.appendInlineContent
import dev.opencoach.mobile.ui.components.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.Placeholder
import androidx.compose.ui.text.PlaceholderVerticalAlign
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.opencoach.mobile.api.ConnectionState
import dev.opencoach.mobile.api.OpenCoachApi
import dev.opencoach.mobile.i18n.forms
import dev.opencoach.mobile.i18n.v4
import dev.opencoach.mobile.state.FormError
import dev.opencoach.mobile.state.GarminKeyForm
import dev.opencoach.mobile.state.GarminStore
import dev.opencoach.mobile.state.KeyNotice
import dev.opencoach.mobile.state.LoadState
import dev.opencoach.mobile.state.Msg
import dev.opencoach.mobile.state.Slot
import dev.opencoach.mobile.text.FormText
import dev.opencoach.mobile.text.SettingsText
import dev.opencoach.mobile.text.SettingsView
import dev.opencoach.mobile.ui.LocalLang
import dev.opencoach.mobile.ui.LocalNativeNav
import dev.opencoach.mobile.ui.components.GcButton
import dev.opencoach.mobile.ui.components.GcListItem
import dev.opencoach.mobile.ui.components.GcListSection
import dev.opencoach.mobile.ui.components.Hairline
import dev.opencoach.mobile.ui.components.Panel
import dev.opencoach.mobile.ui.components.SetApartAction
import dev.opencoach.mobile.ui.theme.Gc
import dev.opencoach.mobile.i18n.settingsWords

// The Garmin key (ADR 0002, the one writer; week-coach.md 16.2 and 16.3). The key is typed in a secure field, sent once with
// PUT /api/garmin/key, cleared after the attempt and never shown again.

/** Garmin's own page where a key is made: the one external link left (opens in an in-app Safari view under the shell). */
const val GARMIN_TOKEN_URL = "https://connect.garmin.com/app/settings/personalApiToken"

/** The Garmin-sleutel group of the Instellingen root. */
@Composable
internal fun ColumnScope.GarminGroup(garmin: GarminStore, open: (String, String) -> Unit) {
    val lang = LocalLang.current
    val v4 = lang.v4
    val f = lang.forms
    val state by garmin.connection.state.collectAsState()
    val notice by garmin.notice.collectAsState()
    val syncAnswer by garmin.sync.collectAsState()
    val syncing by garmin.syncing.collectAsState()
    val conn = (state as? LoadState.Data)?.value
    val rows = SettingsView.garmin(conn)
    val keyState = conn?.let { SettingsText.keyState(it, lang) }
    androidx.compose.foundation.layout.Column {
        GcListSection(header = v4.keyGroup) {
            when {
                // No key: the state row itself pushes the form; there is no second row.
                rows.stateOpensForm -> GcListItem(
                    v4.key, Modifier.savedFocus(FocusKeys.GARMIN_KEY, present = if (rows.replace) listOf(FocusKeys.GARMIN_LINKED) else emptyList()),
                    value = keyState ?: "—", onClick = { open("garmin-key", "") },
                )
                // The state keeps its square (shape beside the word, v4 §2): the one settings row that draws one stays LabelValue.
                else -> LabelValue(v4.key, keyState ?: "—", square = conn?.state == ConnectionState.CONNECTED)
            }
            if (rows.replace) {
                GcListItem(v4.keyReplace, Modifier.savedFocus(FocusKeys.GARMIN_KEY), onClick = { open("garmin-key", "") })
                if (notice == KeyNotice.SAVED) {
                    Hairline(Modifier.padding(start = Gc.spacing.s16))
                    androidx.compose.foundation.layout.Box(Modifier.padding(horizontal = dev.opencoach.mobile.ui.components.LocalListInset.current)) { GcButton(f["garmin.firstSync"], { garmin.firstSync() }, busy = syncing) }
                }
            }
        }
        val line = syncAnswer?.let { SettingsText.syncResult(it.result, it.error, lang) }
            ?: FormText.keyNotice(notice, lang)
            ?: if (rows.managed) f["garmin.managed"] else v4.keyNote
        GroupNote(line, polite = notice != null || syncAnswer != null)
    }
}

/** "Sleutel verwijderen": the ink verb at the very end of the root (D12), a native confirm first. */
@Composable
internal fun GarminRemove(garmin: GarminStore) {
    val lang = LocalLang.current
    val state by garmin.connection.state.collectAsState()
    if (!SettingsView.garmin((state as? LoadState.Data)?.value).remove) return
    val confirmer = rememberConfirmer()
    ConfirmCard(confirmer)
    SetApartAction(lang.v4.keyRemove, lang.forms["garmin.removeNote"], {
        confirmer.ask(lang.forms["garmin.confirmText"], lang.v4.keyRemove) {
            // #145: the key row that says "Instellen" takes the place of the removed one.
            SavedFocus.wanted.value = FocusKeys.after(FocusKeys.GARMIN_LINKED, FocusKeys.GARMIN_KEY)
            garmin.remove()
        }
    })
}

/**
 * `settings-garmin` (Koppelingen › Garmin-sleutel, redesign R8): the key's state and Sleutel vervangen › (the form), the note,
 * then Sleutel verwijderen set apart at the end (it left the Instellingen root: no destructive item there).
 */
@Composable
internal fun GarminPage(garmin: GarminStore, open: (String, String) -> Unit, onBack: () -> Unit) {
    val lang = LocalLang.current
    LaunchedEffect(garmin) { garmin.connection.reload() }
    androidx.compose.foundation.layout.Column(Modifier.fillMaxSize()) {
        SubBar(lang.v4.keyGroup, onBack)
        dev.opencoach.mobile.ui.Page(maxWidth = 580.dp) {
            GarminGroup(garmin, open)
            GarminRemove(garmin)
        }
    }
}

/** `settings-garmin-key`: the key (secure), the optional expiry date, the hint with Garmin's own page. */
@Composable
internal fun GarminKeyPage(garmin: GarminStore, api: OpenCoachApi, onBack: () -> Unit, debug: String? = null) {
    val lang = LocalLang.current
    val f = lang.forms
    val scope = rememberCoroutineScope()
    val form = remember(garmin) { GarminKeyForm(scope, api, garmin).apply { focusOnSaved { FocusKeys.GARMIN_KEY } } }
    LaunchedEffect(garmin) { if (garmin.connection.state.value is LoadState.Loading) garmin.connection.reload() }
    LaunchedEffect(debug) {
        when (debug) {
            "error" -> { form.setKey("x"); form.debugState(listOf(FormError(Slot.KEY, Msg.GARMIN_KEY_REJECTED))) }
            "saving" -> { form.setKey("x"); form.debugState(saving = true) }
        }
    }
    val conn = (garmin.connection.state.collectAsState().value as? LoadState.Data)?.value
    val saving by form.saving.collectAsState()
    val expires by form.expiresOn.collectAsState()
    val native = LocalNativeNav.current
    val uri = LocalUriHandler.current
    FormPage(lang.v4.keyGroup, form, onBack) {
        when (conn?.state) {
            ConnectionState.INVALID -> FieldHelp(listOfNotNull(f["garmin.invalidKey"], conn.rejectedReason?.takeIf { it.isNotBlank() }).joinToString(" "))
            ConnectionState.EXPIRED -> FieldHelp(f["garmin.expiredKey"])
            else -> Unit
        }
        FormTextField(
            f["garmin.keyLabel"], form.key, form::setKey, enabled = !saving, error = form.errorText(Slot.KEY),
            secret = true, ime = ImeAction.Done, onDone = { form.save(onBack) }, focusOnStart = true,
        )
        Text(f["garmin.expiryLabel"], style = Gc.type.subhead, color = Gc.colors.ink2, modifier = Modifier.padding(start = 16.dp).semantics { heading() })
        Panel(padding = false) { DateRow(f["garmin.expiryRow"], expires, enabled = !saving) { form.setExpiresOn(it) } }
        val open = { if (native != null) native.navigate("safari", GARMIN_TOKEN_URL) else uri.openUri(GARMIN_TOKEN_URL) }
        val link = SpanStyle(color = Gc.colors.ink, fontWeight = FontWeight(600), textDecoration = TextDecoration.Underline)
        val hint = buildAnnotatedString {
            append(f["garmin.hintBefore"])
            withLink(LinkAnnotation.Clickable("garmin-token", TextLinkStyles(link)) { open() }) { append(f["garmin.hintLink"]) }
            append(Char(0xA0)) // #88: the icon stays with the last word of the link
            appendInlineContent("external", "↗")
            append(f["garmin.hintAfter"])
        }
        Text(
            hint, style = Gc.type.footnote, color = Gc.colors.ink2, modifier = Modifier.padding(horizontal = 16.dp),
            inlineContent = mapOf("external" to InlineTextContent(Placeholder(14.sp, 14.sp, PlaceholderVerticalAlign.TextCenter)) { ExternalMark() }),
        )
    }
}
