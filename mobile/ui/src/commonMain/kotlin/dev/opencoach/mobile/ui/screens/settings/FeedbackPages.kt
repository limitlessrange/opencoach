package dev.opencoach.mobile.ui.screens.settings

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import dev.opencoach.mobile.ui.components.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import dev.opencoach.mobile.i18n.feedback
import dev.opencoach.mobile.i18n.plan
import dev.opencoach.mobile.photo.PhotoAttachment
import dev.opencoach.mobile.state.FeedbackError
import dev.opencoach.mobile.state.FeedbackStore
import dev.opencoach.mobile.ui.LocalLang
import dev.opencoach.mobile.ui.LocalNativeNav
import dev.opencoach.mobile.ui.Page
import dev.opencoach.mobile.ui.components.ActionKind
import dev.opencoach.mobile.ui.components.BreakText
import dev.opencoach.mobile.ui.components.GcButton
import dev.opencoach.mobile.ui.components.GcListItem
import dev.opencoach.mobile.ui.components.GcListSection
import dev.opencoach.mobile.ui.components.GcTextField
import dev.opencoach.mobile.ui.components.Spinner
import dev.opencoach.mobile.ui.components.SpinnerLine
import dev.opencoach.mobile.ui.theme.Gc
import org.jetbrains.compose.resources.decodeToImageBitmap
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi

/** Test tags of the feedback form's parts. */
object FeedbackTags {
    const val FIELD = "feedback.field"
    const val COUNTER = "feedback.counter"
    const val ADD = "feedback.screenshot.add"
    const val REMOVE = "feedback.screenshot.remove"
    const val THUMB = "feedback.screenshot.thumb"
    const val PREPARING = "feedback.screenshot.preparing"
    const val WARNING = "feedback.screenshot.warning"
    const val SENDS = "feedback.sends"
    const val SENDING = "feedback.sending"
    const val SENT = "feedback.sent"
    const val AGAIN = "feedback.again"
    const val ERROR = "feedback.error"
    const val ROW = "settings-feedback-row"
}

/** How long the answer of `GET /api/feedback` is trusted when the page opens (ms). */
private const val INFO_MAX_AGE_MS = 60_000L

/** Instellingen root: the Feedback group, one row, directly above Over (ADR 0032 section 1). Nothing is drawn unless the server says it is on. */
@Composable
internal fun ColumnScope.FeedbackGroup(store: FeedbackStore, open: (String, String) -> Unit) {
    val lang = LocalLang.current
    val info by store.info.state.collectAsState()
    LaunchedEffect(store) { store.info.reloadIfStale(INFO_MAX_AGE_MS) }
    // Loading, failed and off draw nothing: quiet, no error line on the root for it.
    val shown = remember(info) { store.available() }
    if (!shown) return
    GcListSection(header = lang.feedback["feedback.group"]) {
        GcListItem(lang.feedback["feedback.title"], onClick = { open("feedback", "") }, modifier = Modifier.savedFocus(FocusKeys.FEEDBACK).testTag(FeedbackTags.ROW))
    }
}

/**
 * Instellingen › Feedback geven (ADR 0032 section 9, design D88): a native settings form, Annuleren | title | Versturen in the shell's bar (the
 * Compose chrome draws [FormBar]). The text and the screenshot stay in the store, in memory; every error keeps both.
 */
@Composable
internal fun FeedbackFormPage(store: FeedbackStore, onBack: () -> Unit) {
    val lang = LocalLang.current
    val w = lang.feedback
    val native = LocalNativeNav.current
    // #145: leaving after a message went out gives the focus back to the row "Feedback geven".
    val focusBack = { if (store.sent.value) SavedFocus.wanted.value = FocusKeys.FEEDBACK }
    DisposableEffect(store, native) {
        SavedFocus.drop()
        store.formShown()
        native?.forms?.register(store.form)
        onDispose {
            focusBack()
            native?.forms?.unregister(store.form)
        }
    }
    LaunchedEffect(store) { store.info.reloadIfStale(INFO_MAX_AGE_MS) }
    val info by store.info.state.collectAsState()
    val sending by store.sending.collectAsState()
    val sent by store.sent.collectAsState()
    val canSave by store.form.canSave.collectAsState()
    val dirty by store.form.dirty.collectAsState()
    val confirmer = rememberConfirmer()
    // Leaving in any way clears the draft (ADR 0032 section 11.5): the form lives only while it is open.
    val leave: () -> Unit = { focusBack(); store.discard(); onBack() }
    val cancel: () -> Unit = {
        if (dirty) confirmer.ask(lang.plan["form.discardTitle"], lang.plan["form.discard"]) { leave() } else leave()
    }
    Column(Modifier.fillMaxSize().imePadding()) {
        if (native == null) FormBar(w["feedback.title"], w["feedback.send"], cancel, enabled = canSave && !sending, saving = sending) { store.send() }
        Page(maxWidth = 580.dp) {
            // The info is the key, so a change of the screenshot door redraws the form.
            val screenshots = remember(info) { store.screenshotsAllowed() }
            if (sent) SentState(store) else FormBody(store, screenshots)
            ConfirmCard(confirmer)
        }
    }
}

@Composable
private fun ColumnScope.SentState(store: FeedbackStore) {
    val w = LocalLang.current.feedback
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    // Heading weight, the focus moves here and it is announced (one line, then the way to a new message).
    Text(
        w["feedback.sent"], style = Gc.type.takeaway, color = Gc.colors.ink,
        modifier = Modifier.padding(horizontal = 16.dp, vertical = Gc.spacing.s8).testTag(FeedbackTags.SENT)
            .focusRequester(focus).focusable().semantics { heading(); liveRegion = LiveRegionMode.Polite },
    )
    GcButton(w["feedback.again"], { store.again() }, Modifier.testTag(FeedbackTags.AGAIN), kind = ActionKind.Secondary)
}

@Composable
private fun ColumnScope.FormBody(store: FeedbackStore, screenshots: Boolean) {
    val w = LocalLang.current.feedback
    val text by store.text.collectAsState()
    val sending by store.sending.collectAsState()
    val error by store.error.collectAsState()
    BreakText(w["feedback.intro"], style = Gc.type.subheadRegular, color = Gc.colors.ink2, modifier = Modifier.padding(horizontal = 16.dp))
    // Five lines at least, then it grows. The store alone stops the text at 2000 UTF-16 units (a paste over it is cut there) and the field
    // shows what the store holds, so it never shows text that is not sent (no `maxLength`: that one counts code points).
    GcTextField(
        w["feedback.text"], text, store::setText, Modifier.testTag(FeedbackTags.FIELD), lines = 5..12,
        capitalization = androidx.compose.ui.text.input.KeyboardCapitalization.Sentences, ime = androidx.compose.ui.text.input.ImeAction.Default,
        enabled = !sending,
    )
    Counter(text.length)
    if (screenshots) ScreenshotSlot(store)
    BreakText(w["feedback.sends"], style = Gc.type.footnote, color = Gc.colors.ink3, modifier = Modifier.padding(horizontal = 16.dp).testTag(FeedbackTags.SENDS))
    if (sending) {
        SpinnerLine(
            Gc.type.subheadRegular, Modifier.padding(horizontal = 16.dp).testTag(FeedbackTags.SENDING).semantics { liveRegion = LiveRegionMode.Polite }, gap = 12.dp,
        ) {
            Text(w["feedback.sending"], style = Gc.type.subheadRegular, color = Gc.colors.ink2)
        }
    } else error?.let { ErrorLine(it, store.dailyLimit()) }
}

/** "128/2000" at the end of the field's line; spoken as `feedback.counterSpoken`, announced politely only from 1900. */
@Composable
private fun Counter(n: Int) {
    val w = LocalLang.current.feedback
    val max = FeedbackStore.MAX_CHARS
    Text(
        w.w("feedback.counter", "n" to n.toString(), "max" to max.toString()), style = Gc.type.footnote, color = Gc.colors.ink3, textAlign = TextAlign.End,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp).testTag(FeedbackTags.COUNTER).semantics {
            contentDescription = w.w("feedback.counterSpoken", "n" to n.toString(), "max" to max.toString())
            if (n >= 1900) liveRegion = LiveRegionMode.Polite
        },
    )
}

/** The screenshot button or its thumbnail with "Screenshot weghalen", and the warning, always, under it (information, not an alarm). */
@Composable
private fun ColumnScope.ScreenshotSlot(store: FeedbackStore) {
    val w = LocalLang.current.feedback
    val shot by store.screenshot.collectAsState()
    val preparing by store.preparing.collectAsState()
    val sending by store.sending.collectAsState()
    val picked = shot
    when {
        preparing -> {
            val slot: @Composable () -> Unit = { Box(Modifier.size(56.dp).clip(Gc.shapes.inner).background(Gc.colors.surface2), contentAlignment = Alignment.Center) { Spinner() } }
            val line: @Composable (Modifier) -> Unit = { m ->
                Text(w["feedback.screenshot.preparing"], style = Gc.type.subheadRegular, color = Gc.colors.ink2, modifier = m.semantics { liveRegion = LiveRegionMode.Polite })
            }
            // At an accessibility size the line goes under the slot, as the photo slot of the food flow does.
            if (Gc.a11y.accessibilitySize) Column(Modifier.testTag(FeedbackTags.PREPARING), verticalArrangement = Arrangement.spacedBy(8.dp)) { slot(); line(Modifier) }
            else Row(Modifier.testTag(FeedbackTags.PREPARING), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) { slot(); line(Modifier.weight(1f)) }
        }
        picked != null -> {
            val remove: @Composable () -> Unit = { GcButton(w["feedback.screenshot.remove"], { store.removeScreenshot() }, Modifier.testTag(FeedbackTags.REMOVE), enabled = !sending, destructive = true) }
            if (Gc.a11y.accessibilitySize) Column(verticalArrangement = Arrangement.spacedBy(8.dp)) { ScreenshotThumb(picked); remove() }
            else Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) { ScreenshotThumb(picked); remove() }
        }
        else -> GcButton(w["feedback.screenshot.add"], { store.pickScreenshot() }, Modifier.testTag(FeedbackTags.ADD), kind = ActionKind.Secondary, enabled = !sending)
    }
    BreakText(w["feedback.screenshot.warning"], style = Gc.type.footnote, color = Gc.colors.ink2, modifier = Modifier.padding(horizontal = 16.dp).testTag(FeedbackTags.WARNING))
}

/** The picked screenshot, at most 96 pt tall, its own proportions; the `surface2` tone when it cannot be decoded. Described as `feedback.screenshot.alt`. */
@OptIn(ExperimentalEncodingApi::class)
@Composable
private fun ScreenshotThumb(photo: PhotoAttachment) {
    val alt = LocalLang.current.feedback["feedback.screenshot.alt"]
    val bitmap: ImageBitmap? = remember(photo.data) {
        try { Base64.decode(photo.data).decodeToImageBitmap() } catch (_: Exception) { null }
    }
    val ratio = bitmap?.let { it.width.toFloat() / it.height.toFloat() }?.coerceIn(0.4f, 2.5f) ?: 0.75f
    Box(
        Modifier.height(96.dp).width((96 * ratio).dp).clip(Gc.shapes.inner).background(Gc.colors.surface2).testTag(FeedbackTags.THUMB).semantics { contentDescription = alt },
    ) {
        bitmap?.let { Image(it, contentDescription = null, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize()) }
    }
}

/** One line under the form in the error style (ink with a rule, assertive): the words of [FeedbackError]; the form keeps its text and screenshot. */
@Composable
private fun ErrorLine(error: FeedbackError, limit: Int) {
    val words = dev.opencoach.mobile.text.FeedbackText.error(error, limit, LocalLang.current)
    Row(Modifier.padding(horizontal = 16.dp).height(IntrinsicSize.Min).testTag(FeedbackTags.ERROR)) {
        Box(Modifier.width(3.dp).fillMaxHeight().background(Gc.colors.ink))
        BreakText(
            words, style = Gc.type.subhead, color = Gc.colors.ink,
            modifier = Modifier.padding(start = Gc.spacing.s12).semantics { liveRegion = LiveRegionMode.Assertive },
        )
    }
}
