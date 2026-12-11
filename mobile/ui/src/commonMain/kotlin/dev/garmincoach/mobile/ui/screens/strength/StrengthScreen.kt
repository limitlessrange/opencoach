package dev.garmincoach.mobile.ui.screens.strength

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
import androidx.compose.material3.Text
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
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.garmincoach.mobile.api.StrengthAdvice
import dev.garmincoach.mobile.api.StrengthExercise
import dev.garmincoach.mobile.i18n.strength
import dev.garmincoach.mobile.state.BodyCoachStore
import dev.garmincoach.mobile.state.LoadState
import dev.garmincoach.mobile.state.StrengthStore
import dev.garmincoach.mobile.state.message
import dev.garmincoach.mobile.text.StrengthText
import dev.garmincoach.mobile.ui.LocalLang
import dev.garmincoach.mobile.ui.Page
import dev.garmincoach.mobile.ui.components.BackLink
import dev.garmincoach.mobile.ui.components.EmptyState
import dev.garmincoach.mobile.ui.components.ErrorState
import dev.garmincoach.mobile.ui.components.Hairline
import dev.garmincoach.mobile.ui.components.LargeTitle
import dev.garmincoach.mobile.ui.components.GcLede
import dev.garmincoach.mobile.ui.components.Panel
import dev.garmincoach.mobile.ui.components.SectionHeader
import dev.garmincoach.mobile.ui.components.SkeletonPanels
import dev.garmincoach.mobile.ui.components.gcClickable
import dev.garmincoach.mobile.ui.screens.coach.BodyForYouSection
import dev.garmincoach.mobile.ui.theme.Gc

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
private fun AdviceBlock(a: StrengthAdvice, failed: Boolean, onDone: () -> Unit, onDismiss: () -> Unit, onRetry: () -> Unit) {
    val lang = LocalLang.current
    val t = lang.strength
    val c = Gc.colors
    val m = remember(a, lang) { StrengthText.advice(a, lang) }
    Column(Modifier.fillMaxWidth().padding(horizontal = Gc.spacing.s16, vertical = Gc.spacing.s12)) {
        Column(Modifier.semantics(mergeDescendants = true) { contentDescription = m.spoken }) {
            Text(m.head, style = Gc.type.subhead, color = c.ink2)
            Text(m.change, style = Gc.type.takeaway, color = c.ink, modifier = Modifier.padding(top = 2.dp))
            if (m.why.isNotEmpty()) Text(m.why, style = Gc.type.footnote, color = c.ink2, modifier = Modifier.padding(top = 4.dp))
        }
        Row(Modifier.padding(top = Gc.spacing.s12), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Gc.spacing.s8)) {
            OutlineAction(t.done, onDone)
            TextAction(t.dismiss, onDismiss)
        }
        if (failed) {
            Row(Modifier.padding(top = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("${t.notSaved} · ", style = Gc.type.footnote, color = c.ink)
                TextAction(t.retry, onRetry, style = Gc.type.footnoteStrong)
            }
        }
    }
}

/** Gedaan: ink text on an `edge` outline, at least 44 pt (never ink-filled, D6). */
@Composable
private fun OutlineAction(text: String, onClick: () -> Unit) {
    Box(
        Modifier.heightIn(min = Gc.spacing.target).widthIn(min = 96.dp).clip(Gc.shapes.control).border(BorderStroke(1.dp, Gc.colors.edge), Gc.shapes.control)
            .gcClickable(role = Role.Button, onClick = onClick).padding(horizontal = Gc.spacing.s16),
        contentAlignment = Alignment.Center,
    ) { Text(text, style = Gc.type.subhead, color = Gc.colors.ink) }
}

/** Negeren / Opnieuw: ink text, 44 pt target, no fill. */
@Composable
internal fun TextAction(text: String, onClick: () -> Unit, style: androidx.compose.ui.text.TextStyle = Gc.type.subheadRegular) {
    Box(
        Modifier.heightIn(min = Gc.spacing.target).gcClickable(role = Role.Button, onClick = onClick).padding(horizontal = Gc.spacing.s12),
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
            .semantics(mergeDescendants = true) { contentDescription = m.spoken }
            .padding(horizontal = Gc.spacing.s16, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(m.label, style = Gc.type.bodyStrong, color = c.ink)
            // The estimate uses the uncapped subhead role (`subhead` stops growing at AX3, so at AX5 it was smaller than the recent line).
            m.e1rm?.let { Text(it, style = Gc.type.subheadRegular.copy(fontWeight = FontWeight(600)), color = c.ink, modifier = Modifier.padding(top = 2.dp)) }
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
private fun ExerciseRow(e: StrengthExercise, onClick: () -> Unit) {
    val lang = LocalLang.current
    val c = Gc.colors
    val m = remember(e, lang) { StrengthText.exerciseRow(e, lang) }
    Row(
        Modifier.fillMaxWidth().heightIn(min = 56.dp).gcClickable(role = Role.Button, onClick = onClick)
            .semantics(mergeDescendants = true) { contentDescription = m.spoken }
            .padding(horizontal = Gc.spacing.s16, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(m.label, style = Gc.type.bodyStrong, color = c.ink)
            Text(m.meta, style = Gc.type.footnote, color = c.ink2)
            m.adviceOpen?.let { Text(it, style = Gc.type.footnoteStrong, color = c.ink) }
        }
        Text(m.top, style = Gc.type.subhead, color = c.ink, modifier = Modifier.padding(start = Gc.spacing.s12))
        Text("›", style = Gc.type.takeaway, color = c.ink3, modifier = Modifier.padding(start = Gc.spacing.s12))
    }
}
