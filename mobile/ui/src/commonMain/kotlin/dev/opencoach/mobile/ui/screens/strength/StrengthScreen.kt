package dev.opencoach.mobile.ui.screens.strength

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import dev.opencoach.mobile.ui.components.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import dev.opencoach.mobile.api.AdviceKind
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.opencoach.mobile.api.StrengthAdvice
import dev.opencoach.mobile.api.StrengthExercise
import dev.opencoach.mobile.i18n.strength
import dev.opencoach.mobile.state.BodyCoachStore
import dev.opencoach.mobile.state.LoadState
import dev.opencoach.mobile.state.StrengthStore
import dev.opencoach.mobile.state.message
import dev.opencoach.mobile.text.StrengthText
import dev.opencoach.mobile.ui.LocalLang
import dev.opencoach.mobile.ui.Page
import dev.opencoach.mobile.ui.components.BackLink
import dev.opencoach.mobile.ui.components.EmptyState
import dev.opencoach.mobile.ui.components.ErrorState
import dev.opencoach.mobile.ui.components.Hairline
import dev.opencoach.mobile.ui.components.LargeTitle
import dev.opencoach.mobile.ui.components.GcLede
import dev.opencoach.mobile.ui.components.Panel
import dev.opencoach.mobile.ui.components.SectionHeader
import dev.opencoach.mobile.ui.components.SkeletonPanels
import dev.opencoach.mobile.ui.components.gcClickable
import dev.opencoach.mobile.ui.components.spokenOnce
import dev.opencoach.mobile.ui.screens.coach.BodyForYouSection
import dev.opencoach.mobile.ui.components.FailedRetry
import dev.opencoach.mobile.ui.components.ActionKind
import dev.opencoach.mobile.ui.components.GcButton
import dev.opencoach.mobile.ui.components.GcListItem
import dev.opencoach.mobile.api.DecidedAdvice
import dev.opencoach.mobile.ui.i18n.redesign
import dev.opencoach.mobile.ui.screens.settings.SavedFocus
import dev.opencoach.mobile.ui.screens.settings.savedFocus
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.opencoach.mobile.ui.theme.Gc
import dev.opencoach.mobile.ui.theme.inShape

/**
 * Kracht (ADR 0015 section 6, design v4): the open advice with Gedaan (outline) and Negeren (text), then the exercises,
 * each ending in ›. A tap saves at once (D2/D3): the advice leaves the list; a failed write brings it back with
 * "Niet opgeslagen · Opnieuw" under it. No toast, no ink-filled button.
 */
@Composable
fun StrengthScreen(
    store: StrengthStore,
    onOpenExercise: (String) -> Unit,
    onBack: () -> Unit,
    body: BodyCoachStore? = null,
    onOpenSpot: (String) -> Unit = {},
) {
    val lang = LocalLang.current
    val t = lang.strength
    LaunchedEffect(store) { store.overview.reload() }
    // ADR 0016: "Voor je lichaam" lists the open spots; read again on every visit.
    LaunchedEffect(body) { body?.suggestions?.reload() }
    val state by store.overview.state.collectAsState()
    // A wish of "Terugzetten" that no suggestion took ends with the page; an answer that comes after it asks nothing.
    val here = remember { booleanArrayOf(true) }
    DisposableEffect(Unit) {
        here[0] = true
        onDispose {
            here[0] = false
            if (SavedFocus.wanted.value?.startsWith(ADVICE_FOCUS) == true) SavedFocus.drop()
        }
    }
    val focusAdvice = { id: String -> if (here[0]) SavedFocus.wanted.value = adviceFocusKey(id) }
    Page(maxWidth = 760.dp) {
        BackLink("‹ ${lang.dict.common.nav.workouts}", onBack)
        // v4 lede: with data the page leads with the answer (same words as the web); the description only while unknown.
        val lede = (state as? LoadState.Data)?.value?.let { StrengthText.lede(it, lang) }
        if (lede == null) LargeTitle(t.title, t.subtitle) else {
            LargeTitle(t.title)
            GcLede(lede.first, lede.second)
        }
        when (val s = state) {
            is LoadState.Loading -> SkeletonPanels(t.loading, listOf(200, 280))
            is LoadState.Error -> ErrorState(lang.dict.v2.errorTitle, s.error.message(lang), lang.dict.v2.retry, store.overview::reload, null, null)
            is LoadState.Data -> {
                val o = s.value
                if (o.advice.isEmpty() && o.exercises.isEmpty() && o.decided.isEmpty()) {
                    EmptyState(t.emptyTitle, t.emptySentence)
                    if (body != null) BodyForYouSection(body, onOpenSpot)
                } else {
                    Column {
                        SectionHeader(t.adviceHeading)
                        if (o.advice.isEmpty()) Panel { Text(t.noAdvice, style = Gc.type.body, color = Gc.colors.ink2) } else AdviceList(store, o.advice)
                        if (o.decided.isNotEmpty()) DecidedSection(store, o.decided, focusAdvice)
                    }
                    // ADR 0015 K17 (B19): the pinned lifts above the list, only when something is pinned; they are not repeated below.
                    val pinned = StrengthText.pinned(o)
                    val rest = StrengthText.unpinned(o)
                    if (pinned.isNotEmpty()) Column(Modifier.testTag(PINNED_TAG)) {
                        SectionHeader(t.pinnedTitle)
                        Panel(padding = false) {
                            pinned.forEachIndexed { i, e ->
                                if (i > 0) Hairline(Modifier.padding(start = Gc.spacing.s16))
                                PinnedRow(e) { onOpenExercise(e.exerciseKey) }
                            }
                        }
                    }
                    // R1: Voorstellen, Vastgezet, Voor je lichaam, Oefeningen.
                    if (body != null) BodyForYouSection(body, onOpenSpot)
                    if (rest.isNotEmpty() || pinned.isEmpty()) Column {
                        SectionHeader(t.exercisesHeading)
                        Panel(padding = false) {
                            rest.forEachIndexed { i, e ->
                                if (i > 0) Hairline(Modifier.padding(start = Gc.spacing.s16))
                                ExerciseRow(e) { onOpenExercise(e.exerciseKey) }
                            }
                        }
                    }
                }
            }
        }
    }
}

/** The open advice in one panel, one block per piece of advice. */
@Composable
internal fun AdviceList(store: StrengthStore, advice: List<StrengthAdvice>) {
    val failed by store.failed.collectAsState()
    Panel(padding = false) {
        advice.forEachIndexed { i, a ->
            if (i > 0) Hairline(Modifier.padding(start = Gc.spacing.s16))
            AdviceBlock(a, failed.containsKey(a.id), onDone = { store.done(a.id) }, onDismiss = { store.dismiss(a.id) }, onRetry = { store.retry(a.id) })
        }
    }
}

/**
 * ADR 0015, amendment 2026-12-26: "Gedaan of genegeerd (n)", closed every time the page opens; each block offers only "Terugzetten", and the
 * suggestion that is open again takes the focus.
 */
@Composable
private fun DecidedSection(store: StrengthStore, decided: List<DecidedAdvice>, focusAdvice: (String) -> Unit) {
    val lang = LocalLang.current
    val t = lang.strength
    val c = Gc.colors
    val failed by store.putBackFailed.collectAsState()
    var open by remember { mutableStateOf(false) }
    val state = lang.redesign[if (open) "disclosure.expanded" else "disclosure.collapsed"]
    Column(Modifier.padding(top = Gc.spacing.s12)) {
        Panel(padding = false) {
            GcListItem(
                t.decidedToggle(decided.size), Modifier.padding(horizontal = Gc.spacing.s16).testTag(DECIDED_TOGGLE_TAG), onClick = { open = !open },
                disclosure = open, stateDescription = state, spoken = t.decidedToggleSpoken(decided.size),
            )
            if (open) decided.forEach { d ->
                val a = d.advice
                val m = remember(a, lang) { StrengthText.advice(a, lang) }
                val status = StrengthText.decidedStatus(d, lang)
                val putBack = { store.putBack(a.id) { focusAdvice(a.id) } }
                Hairline(Modifier.padding(start = Gc.spacing.s16))
                Column(Modifier.fillMaxWidth().padding(horizontal = Gc.spacing.s16, vertical = Gc.spacing.s12)) {
                    Column(Modifier.spokenOnce(listOf(m.spoken, status).filter { it.isNotEmpty() }.joinToString(". "))) {
                        Text(m.head, style = Gc.type.subhead, color = c.ink2)
                        Text(m.change, style = Gc.type.takeaway, color = c.ink, modifier = Modifier.padding(top = 2.dp))
                        if (m.why.isNotEmpty()) Text(m.why, style = Gc.type.footnote, color = c.ink2, modifier = Modifier.padding(top = 4.dp))
                        if (status.isNotEmpty()) Text(status, style = Gc.type.footnote, color = c.ink2, modifier = Modifier.padding(top = 4.dp))
                    }
                    // The same text verb as "Negeren", at every text size.
                    TextAction(
                        t.putBack, putBack, style = if (Gc.a11y.accessibilitySize) Gc.type.subheadRegular.inShape() else Gc.type.subheadRegular,
                        flush = true, modifier = Modifier.testTag(PUT_BACK_TAG + a.id), spoken = t.putBackFor(StrengthText.label(a, lang)),
                    )
                    if (a.id in failed) {
                        FailedRetry(t.notSaved, Modifier.padding(top = 2.dp), polite = false) { flush -> TextAction(t.retry, putBack, style = Gc.type.footnoteStrong, flush = flush) }
                    }
                }
            }
        }
    }
}

private const val ADVICE_FOCUS = "advice:"

private fun adviceFocusKey(id: String) = ADVICE_FOCUS + id

@Composable
internal fun AdviceBlock(a: StrengthAdvice, failed: Boolean, onDone: () -> Unit, onDismiss: () -> Unit, onRetry: () -> Unit) {
    val lang = LocalLang.current
    val t = lang.strength
    val c = Gc.colors
    val m = remember(a, lang) { StrengthText.advice(a, lang) }
    Column(Modifier.fillMaxWidth().padding(horizontal = Gc.spacing.s16, vertical = Gc.spacing.s12)) {
        // Put back ([DecidedSection]): this suggestion's lines take the focus.
        Column(Modifier.savedFocus(adviceFocusKey(a.id), own = true).testTag(ADVICE_LINES_TAG + a.id).spokenOnce(m.spoken)) {
            Text(m.head, style = Gc.type.subhead, color = c.ink2)
            Text(m.change, style = Gc.type.takeaway, color = c.ink, modifier = Modifier.padding(top = 2.dp))
            if (m.why.isNotEmpty()) Text(m.why, style = Gc.type.footnote, color = c.ink2, modifier = Modifier.padding(top = 4.dp))
        }
        // #202.3: a workout is changed in Garmin Connect, not "done" there.
        val changed = a.kind == AdviceKind.UPDATE_WORKOUT
        val verb = if (changed) t.updated else t.done
        val verbSpoken = if (changed) t.updatedFor(a.workoutName) else null
        // Gedaan / Aangepast is the app's Secondary button (a capsule, never ink-filled, D6).
        val done: @Composable () -> Unit = { GcButton(verb, onDone, Modifier.widthIn(min = 96.dp), kind = ActionKind.Secondary, spoken = verbSpoken) }
        // At an accessibility size the two buttons stand under each other, on the left edge (#327).
        if (Gc.a11y.accessibilitySize) Column(Modifier.padding(top = Gc.spacing.s12), horizontalAlignment = Alignment.Start, verticalArrangement = Arrangement.spacedBy(Gc.spacing.s8)) {
            done()
            // "Negeren" is the word of a button too: at most the button size ("Gedaan" is 40 in its outline), and it starts at the edge, not 12 in.
            TextAction(t.dismiss, onDismiss, style = Gc.type.subheadRegular.inShape(), flush = true)
        } else Row(Modifier.padding(top = Gc.spacing.s12), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Gc.spacing.s8)) {
            done()
            TextAction(t.dismiss, onDismiss)
        }
        if (failed) {
            FailedRetry(t.notSaved, Modifier.padding(top = 2.dp), polite = false) { flush -> TextAction(t.retry, onRetry, style = Gc.type.footnoteStrong, flush = flush) }
        }
    }
}

/** Negeren / Opnieuw: accent-text text, 44 pt target, no fill (#220; `system.md` §2.7). A destructive verb passes `ink`. */
@Composable
internal fun TextAction(
    text: String, onClick: () -> Unit, style: androidx.compose.ui.text.TextStyle = Gc.type.subheadRegular, flush: Boolean = false,
    color: androidx.compose.ui.graphics.Color = dev.opencoach.mobile.ui.components.verbColor(), modifier: Modifier = Modifier,
    /** The button's name when the word alone does not say which row it acts on; the word is then silent. */
    spoken: String? = null,
) {
    // [flush]: the word starts at the edge of the column it stands in (under a name, or under another button), the 44 pt height stays.
    Box(
        modifier.heightIn(min = Gc.spacing.target).then(if (spoken != null) Modifier.semantics { contentDescription = spoken } else Modifier)
            .gcClickable(role = Role.Button, onClick = onClick).padding(horizontal = if (flush) 0.dp else Gc.spacing.s12),
        contentAlignment = Alignment.Center,
    ) { Text(text, style = style.copy(fontWeight = FontWeight(600)), color = color, modifier = if (spoken != null) Modifier.clearAndSetSemantics { } else Modifier) }
}

/** Test tag of the Vastgezet section and of one pinned row (`strength.pinned.<key>`). */
const val PINNED_TAG = "strength.pinned"
const val PINNED_ROW_TAG = "strength.pinned."

/** Test tags of the decided suggestions (#252) and of an open suggestion's lines. */
const val DECIDED_TOGGLE_TAG = "strength.decided.toggle"
const val PUT_BACK_TAG = "strength.decided.putBack."
const val ADVICE_LINES_TAG = "strength.advice."

/**
 * A pinned exercise (K17): name, "geschat max 92 kg", the best set of the last sessions oldest to newest, ›. A separator never starts a
 * line (non-breaking space before the dot); at an accessibility size every set gets its own line. One spoken label for the row.
 */
@Composable
private fun PinnedRow(e: StrengthExercise, onClick: () -> Unit) {
    val lang = LocalLang.current
    val c = Gc.colors
    val m = remember(e, lang) { StrengthText.pinnedRow(e, lang) }
    Row(
        Modifier.fillMaxWidth().heightIn(min = 56.dp).testTag(PINNED_ROW_TAG + e.exerciseKey).gcClickable(role = Role.Button, onClick = onClick)
            .spokenOnce(m.spoken)
            .padding(horizontal = Gc.spacing.s16, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(m.label, style = Gc.type.bodyStrong, color = c.ink)
            m.e1rm?.let { Text(it, style = Gc.type.subhead.copy(fontWeight = FontWeight(600)), color = c.ink, modifier = Modifier.padding(top = 2.dp)) }
            if (m.recent.isNotEmpty()) {
                if (Gc.a11y.accessibilitySize) m.recent.forEach { Text(it, style = Gc.type.footnote, color = c.ink2, modifier = Modifier.padding(top = 2.dp)) }
                else Text(m.recent.joinToString("${Char(0xA0)}· "), style = Gc.type.footnote, color = c.ink2, modifier = Modifier.padding(top = 2.dp))
            }
        }
        Text("›", style = Gc.type.takeaway, color = c.ink3, modifier = Modifier.padding(start = Gc.spacing.s12))
    }
}

/** One exercise: name, "18 kg", sessions and trend, "Voorstel open"; ends in › (at least 56 pt). */
@Composable
internal fun ExerciseRow(e: StrengthExercise, onClick: () -> Unit) {
    val lang = LocalLang.current
    val c = Gc.colors
    val m = remember(e, lang) { StrengthText.exerciseRow(e, lang) }
    Row(
        Modifier.fillMaxWidth().heightIn(min = 56.dp).gcClickable(role = Role.Button, onClick = onClick)
            .spokenOnce(m.spoken)
            .padding(horizontal = Gc.spacing.s16, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(m.label, style = Gc.type.bodyStrong, color = c.ink)
            // At an accessibility size the weight stands under the name (#327): beside it the name was a column of one word.
            if (Gc.a11y.accessibilitySize) Text(m.top, style = Gc.type.subhead, color = c.ink)
            Text(m.meta, style = Gc.type.footnote, color = c.ink2)
            m.adviceOpen?.let { Text(it, style = Gc.type.footnoteStrong, color = c.ink) }
        }
        if (!Gc.a11y.accessibilitySize) Text(m.top, style = Gc.type.subhead, color = c.ink, modifier = Modifier.padding(start = Gc.spacing.s12))
        Text("›", style = Gc.type.takeaway, color = c.ink3, modifier = Modifier.padding(start = Gc.spacing.s12))
    }
}
