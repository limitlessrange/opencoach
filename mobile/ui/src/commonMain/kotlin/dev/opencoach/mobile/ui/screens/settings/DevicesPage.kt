package dev.opencoach.mobile.ui.screens.settings

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import dev.opencoach.mobile.api.DeviceSession
import dev.opencoach.mobile.api.OpenCoachApi
import dev.opencoach.mobile.format.deviceToday
import dev.opencoach.mobile.i18n.second
import dev.opencoach.mobile.i18n.v4
import dev.opencoach.mobile.state.DevicesFlow
import dev.opencoach.mobile.state.LoadState
import dev.opencoach.mobile.text.AccountError
import dev.opencoach.mobile.text.AccountProblem
import dev.opencoach.mobile.text.AccountText
import dev.opencoach.mobile.text.DevicesText
import dev.opencoach.mobile.ui.LocalLang
import dev.opencoach.mobile.ui.Page
import dev.opencoach.mobile.ui.components.ActionKind
import dev.opencoach.mobile.ui.components.BreakText
import dev.opencoach.mobile.ui.components.GcButton
import dev.opencoach.mobile.ui.components.GcListSection
import dev.opencoach.mobile.ui.components.LocalListDivider
import dev.opencoach.mobile.ui.components.LocalListInset
import dev.opencoach.mobile.ui.components.ResultLine
import dev.opencoach.mobile.ui.components.SetApartAction
import dev.opencoach.mobile.ui.components.Text
import dev.opencoach.mobile.ui.theme.Gc

// ADR 0049 section 3.6 (#47): Instellingen > Account > Apparaten. A page with its own buttons (not a form page: no Opslaan), reached only with a
// session and never while a password change is due (the Account page is not reachable then).

/** Test tags of the page. */
object DevicesTags {
    const val INTRO = "devices-intro"
    const val ROW_PREFIX = "devices-row-"
    const val END_PREFIX = "devices-end-"
    const val NAME_PREFIX = "devices-name-"
    const val SEEN_PREFIX = "devices-seen-"
    const val SINCE_PREFIX = "devices-since-"
    const val END_OTHERS = "devices-end-others"
    const val ONLY_THIS = "devices-only-this"
    const val LINE = "devices-line"
    const val READ_ERROR = "devices-read-error"
    const val ROW_SETTINGS = "settings-devices-row"
}

/** `settings-devices`. [debug]: `ending` / `endingOthers` / `line` start the page in that state for the JVM snapshots (the rest comes from the mock server). */
@Composable
internal fun DevicesPage(api: OpenCoachApi, onBack: () -> Unit, debug: String? = null) {
    val lang = LocalLang.current
    val w = lang.second
    val scope = rememberCoroutineScope()
    val flow = remember(api) { DevicesFlow(scope, api) }
    val confirmer = rememberConfirmer()
    LaunchedEffect(flow) { flow.load() }
    DisposableEffect(flow) { onDispose { flow.leave() } }
    val read by flow.list.collectAsState()
    val ending by flow.ending.collectAsState()
    val endingOthers by flow.endingOthers.collectAsState()
    val line by flow.line.collectAsState()
    // A question for a device that is gone (the list was read again) must not end anything: the in-Compose card closes with it.
    val data = (read as? LoadState.Data)?.value
    var askedId by remember { mutableStateOf<Long?>(null) }
    LaunchedEffect(data) {
        val id = askedId
        if (id != null && data != null && !DevicesText.mayEnd(data, id)) { confirmer.pending = null; askedId = null }
    }
    // The question about a device stands directly under that device's row while it is open (design S8); the end-all question stands under the list.
    val questionOpen = confirmer.pending != null
    val questionRow = if (questionOpen) askedId else null
    val endAll = DevicesText.endAllEnabled(endingOthers, ending, ownQuestionOpen = questionOpen && askedId == null)
    LaunchedEffect(debug, data == null) {
        val rows = data ?: return@LaunchedEffect
        when (debug) {
            "ending" -> rows.firstOrNull { !it.current }?.let { flow.debugState(rows, ending = setOf(it.id)) }
            "endingOthers" -> flow.debugState(rows, endingOthers = true)
            "line" -> flow.debugState(rows, line = AccountError(AccountProblem.UNREACHABLE))
            "confirm" -> rows.firstOrNull { !it.current }?.let { s -> askedId = s.id; confirmer.ask(DevicesText.endConfirm(s, lang), w["devices.end"]) { } }
        }
    }
    Column(Modifier.fillMaxSize()) {
        SubBar(w["devices.title"], onBack)
        Page(maxWidth = 580.dp) {
            when (val state = read) {
                LoadState.Loading -> Unit
                is LoadState.Error -> ResultLine(
                    AccountText.message(AccountText.of(state.error), lang), Modifier.lineTag(DevicesTags.READ_ERROR),
                    action = lang.v4.retry, onAction = { flow.load() },
                )
                is LoadState.Data -> {
                    val rows = state.value
                    val today = remember { deviceToday() }
                    BreakText(w["devices.intro"], style = Gc.type.subheadRegular, color = Gc.colors.ink, modifier = Modifier.testTag(DevicesTags.INTRO))
                    val (head, tail) = DevicesText.splitForQuestion(rows, questionRow)
                    val deviceRows: @Composable (List<DeviceSession>) -> Unit = { part ->
                        GcListSection {
                            part.forEach { s ->
                                DeviceRow(s, today, lang, busy = s.id in ending || endingOthers) {
                                    askedId = s.id
                                    confirmer.ask(DevicesText.endConfirm(s, lang), w["devices.end"]) { askedId = null; flow.end(s.id) }
                                }
                            }
                        }
                    }
                    deviceRows(head)
                    ConfirmCard(confirmer)
                    if (tail.isNotEmpty()) deviceRows(tail)
                    line?.let { ResultLine(AccountText.message(it, lang), Modifier.lineTag(DevicesTags.LINE)) }
                    if (DevicesText.hasOthers(rows)) {
                        SetApartAction(
                            w["devices.endOthers"], null,
                            {
                                if (endAll) { askedId = null; confirmer.ask(w["devices.endOthersConfirm"], w["devices.endOthers"]) { flow.endOthers() } }
                            },
                            Modifier.testTag(DevicesTags.END_OTHERS),
                            // Off while any end runs or its own question is open: a tap would do nothing, and a verb that does nothing must not look pressable.
                            enabled = endAll,
                        )
                    } else {
                        BreakText(
                            w["devices.onlyThis"], style = Gc.type.footnote, color = Gc.colors.ink2,
                            modifier = Modifier.padding(top = 8.dp).testTag(DevicesTags.ONLY_THIS),
                        )
                    }
                }
            }
        }
    }
}

/** One device: its name (`devices.this` behind this one), when it was last used and since when it is logged in; "Uitloggen" on every other one. */
@Composable
private fun DeviceRow(s: DeviceSession, today: String, lang: dev.opencoach.mobile.i18n.Lang, busy: Boolean, onEnd: () -> Unit) {
    val w = lang.second
    val c = Gc.colors
    val name = DevicesText.deviceName(s, lang)
    val inset = LocalListInset.current
    val divider = LocalListDivider.current
    val ax = Gc.a11y.accessibilitySize
    val hair = c.hair
    val (first, thisDevice) = DevicesText.titleParts(s, lang)
    // Design S5: the name at weight 600, "(dit apparaat)" at 400 in ink2, so the devices stand apart from their dates. S6: the dates in footnote, 12 above and below.
    val title = buildAnnotatedString {
        withStyle(SpanStyle(fontWeight = FontWeight.W600, color = c.ink)) { append(first) }
        if (thisDevice != null) withStyle(SpanStyle(fontWeight = FontWeight.W400, color = c.ink2)) { append(" $thisDevice") }
    }
    val end: (@Composable () -> Unit)? = if (s.current) null else ({
        GcButton(
            w["devices.end"], onEnd, Modifier.testTag(DevicesTags.END_PREFIX + s.id), kind = ActionKind.Plain, busy = busy, enabled = !busy,
            spoken = w["devices.end"] + ": " + name,
        )
    })
    Row(
        Modifier.testTag(DevicesTags.ROW_PREFIX + s.id).fillMaxWidth()
            .drawBehind { if (divider) drawLine(hair, Offset(inset.toPx(), 0f), Offset(size.width - inset.toPx(), 0f), 1.dp.toPx()) }
            .padding(horizontal = inset, vertical = Gc.spacing.s12),
        verticalAlignment = if (ax) Alignment.Top else Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = Gc.type.body, color = c.ink, modifier = Modifier.testTag(DevicesTags.NAME_PREFIX + s.id))
            Text(DevicesText.seenLine(s, today, lang), style = Gc.type.footnote, color = c.ink2, modifier = Modifier.testTag(DevicesTags.SEEN_PREFIX + s.id))
            Text(DevicesText.sinceLine(s, lang), style = Gc.type.footnote, color = c.ink2, modifier = Modifier.testTag(DevicesTags.SINCE_PREFIX + s.id))
            if (ax && end != null) Box(Modifier.padding(top = Gc.spacing.s8)) { end() }
        }
        if (!ax && end != null) Box(Modifier.padding(start = Gc.spacing.s8)) { end() }
    }
}
