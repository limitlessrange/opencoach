package dev.opencoach.mobile.ui.screens.strength

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.border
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
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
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
                if (o.advice.isEmpty() && o.exercises.isEmpty()) {
                    EmptyState(t.emptyTitle, t.emptySentence)
                    if (body != null) BodyForYouSection(body, onOpenSpot)
                } else {
                    Column {
                        SectionHeader(t.adviceHeading)
                        if (o.advice.isEmpty()) Panel { Text(t.noAdvice, style = Gc.type.body, color = Gc.colors.ink2) } else AdviceList(store, o.advice)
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

@Composable
internal fun AdviceBlock(a: StrengthAdvice, failed: Boolean, onDone: () -> Unit, onDismiss: () -> Unit, onRetry: () -> Unit) {
    val lang = LocalLang.current
    val t = lang.strength
    val c = Gc.colors
    val m = remember(a, lang) { StrengthText.advice(a, lang) }
    Column(Modifier.fillMaxWidth().padding(horizontal = Gc.spacing.s16, vertical = Gc.spacing.s12)) {
        Column(Modifier.spokenOnce(m.spoken)) {
            Text(m.head, style = Gc.type.subhead, color = c.ink2)
            Text(m.change, style = Gc.type.takeaway, color = c.ink, modifier = Modifier.padding(top = 2.dp))
            if (m.why.isNotEmpty()) Text(m.why, style = Gc.type.footnote, color = c.ink2, modifier = Modifier.padding(top = 4.dp))
        }
        // At an accessibility size the two buttons stand under each other, on the left edge (#327).
        if (Gc.a11y.accessibilitySize) Column(Modifier.padding(top = Gc.spacing.s12), horizontalAlignment = Alignment.Start, verticalArrangement = Arrangement.spacedBy(Gc.spacing.s8)) {
            OutlineAction(t.done, onDone)
            // "Negeren" is the word of a button too: at most the button size ("Gedaan" is 40 in its outline), and it starts at the edge, not 12 in.
            TextAction(t.dismiss, onDismiss, style = Gc.type.subheadRegular.inShape(), flush = true)
        } else Row(Modifier.padding(top = Gc.spacing.s12), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Gc.spacing.s8)) {
            OutlineAction(t.done, onDone)
            TextAction(t.dismiss, onDismiss)
        }
        if (failed) {
            FailedRetry(t.notSaved, Modifier.padding(top = 2.dp), polite = false) { flush -> TextAction(t.retry, onRetry, style = Gc.type.footnoteStrong, flush = flush) }
        }
    }
}

/** Gedaan: ink text on an `edge` outline, at least 44 pt (never ink-filled, D6). */
@Composable
private fun OutlineAction(text: String, onClick: () -> Unit) {
    Box(
        Modifier.heightIn(min = Gc.spacing.target).widthIn(min = 96.dp).clip(Gc.shapes.control).border(BorderStroke(1.dp, Gc.colors.edge), Gc.shapes.control)
            .gcClickable(role = Role.Button, shape = Gc.shapes.control, onClick = onClick).padding(horizontal = Gc.spacing.s16),
        contentAlignment = Alignment.Center,
    ) { Text(text, style = Gc.type.subhead.inShape(), color = Gc.colors.ink) }
}

/** Negeren / Opnieuw: ink text, 44 pt target, no fill. */
@Composable
internal fun TextAction(text: String, onClick: () -> Unit, style: androidx.compose.ui.text.TextStyle = Gc.type.subheadRegular, flush: Boolean = false) {
    // [flush]: the word starts at the edge of the column it stands in (under a name, or under another button), the 44 pt height stays.
    Box(
        Modifier.heightIn(min = Gc.spacing.target).gcClickable(role = Role.Button, onClick = onClick).padding(horizontal = if (flush) 0.dp else Gc.spacing.s12),
        contentAlignment = Alignment.Center,
    ) { Text(text, style = style, color = Gc.colors.ink) }
}

/** Test tag of the Vastgezet section and of one pinned row (`strength.pinned.<key>`). */
const val PINNED_TAG = "strength.pinned"
const val PINNED_ROW_TAG = "strength.pinned."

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
