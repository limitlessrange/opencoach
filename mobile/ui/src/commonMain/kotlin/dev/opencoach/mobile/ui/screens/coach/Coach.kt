package dev.opencoach.mobile.ui.screens.coach

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import dev.opencoach.mobile.ui.components.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.unit.dp
import dev.opencoach.mobile.i18n.body
import dev.opencoach.mobile.state.BodyCoachStore
import dev.opencoach.mobile.state.LoadState
import dev.opencoach.mobile.state.doneKey
import dev.opencoach.mobile.state.message
import dev.opencoach.mobile.text.BodyCoachText
import dev.opencoach.mobile.text.BodyParts
import dev.opencoach.mobile.text.HeldLine
import dev.opencoach.mobile.text.SpotHelpModel
import dev.opencoach.mobile.text.SuggestionRow
import dev.opencoach.mobile.ui.LocalLang
import dev.opencoach.mobile.ui.Page
import dev.opencoach.mobile.ui.components.BackLink
import dev.opencoach.mobile.ui.components.ErrorState
import dev.opencoach.mobile.ui.components.Hairline
import dev.opencoach.mobile.ui.components.LargeTitle
import dev.opencoach.mobile.ui.components.Panel
import dev.opencoach.mobile.ui.components.SectionHeader
import dev.opencoach.mobile.ui.components.GcSectionHeader
import dev.opencoach.mobile.ui.components.StepNumber
import dev.opencoach.mobile.ui.components.SkeletonPanels
import dev.opencoach.mobile.ui.components.gcClickable
import dev.opencoach.mobile.ui.components.spokenOnce
import dev.opencoach.mobile.ui.screens.strength.TextAction
import dev.opencoach.mobile.ui.components.FailedRetry
import dev.opencoach.mobile.ui.theme.Gc
import dev.opencoach.mobile.ui.theme.inShape
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.jetbrains.compose.resources.decodeToImageBitmap

// ADR 0016 section 7, design v4 rulings P1-P2: "Wat helpt" on the spot page, the exercise page, "Voor je lichaam" on
// Kracht. Ink and stone only; Gedaan is an outline toggle (D6), a tap is saved (D2/D3); the copy is calm and never
// medical except the one physio line. Layout and words match the web (frontend/components/coach/).

/**
 * A photo from a server path of the payload, read through the store (memory cache) and decoded here. Blank (the
 * `surface2` tone) while loading and when the read fails: a missing photo never breaks a row.
 */
@Composable
fun Photo(store: BodyCoachStore, path: String?, description: String?, modifier: Modifier = Modifier, scale: ContentScale = ContentScale.Crop) {
    val bitmap by produceState<ImageBitmap?>(null, store, path) {
        value = path?.let { p ->
            (store.decodedPhotos[p] as? ImageBitmap) ?: store.photo(p)?.let { bytes ->
                // Decoding is CPU work: off the main thread, and the result is kept for the next time the row shows.
                val decoded = withContext(Dispatchers.Default) {
                    try {
                        bytes.decodeToImageBitmap()
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        null
                    }
                }
                decoded?.also { store.decodedPhotos[p] = it }
            }
        }
    }
    Box(modifier.background(Gc.colors.surface2)) {
        bitmap?.let { Image(it, contentDescription = description, contentScale = scale, modifier = Modifier.fillMaxSize()) }
    }
}

/**
 * "Wat helpt" under the spot's own content: the mode line (and the physio line) as a lede on the canvas, the rows,
 * "Sterker maken" for a recurring spot, and every held weight as ONE row to Kracht. REST is only the lede (+ held row).
 * Nothing while loading or when the spot is closed: the page above stays whole without it. Same order and words as the
 * web's SpotHelp.
 */
@Composable
fun WhatHelpsSection(store: BodyCoachStore, part: String, onOpenExercise: (String, String) -> Unit, onOpenStrength: () -> Unit, modifier: Modifier = Modifier) {
    val lang = LocalLang.current
    val loader = remember(store, part) { store.openPart(part) }
    val state by loader.state.collectAsState()
    val data = (state as? LoadState.Data)?.value ?: return
    val spot = data.spot ?: return
    val m = remember(data, lang) { BodyCoachText.spot(spot, data.held, lang) } ?: return
    Column(modifier) {
        GcSectionHeader(m.heading, aside = m.aside)
        Column(verticalArrangement = Arrangement.spacedBy(Gc.spacing.s12)) {
            Lede(m)
            if (m.rows.isNotEmpty()) RowsPanel(store, part, m.rows, onOpenExercise)
            m.strongerHeading?.let { stronger ->
                GcSectionHeader(stronger)
                RowsPanel(store, part, m.strengthRows, onOpenExercise)
            }
            m.held?.let { HeldRow(it, onOpenStrength) }
        }
    }
}

/** One sentence is not a panel: the mode line sits on the canvas, the physio line under it in ink2. */
@Composable
private fun Lede(m: SpotHelpModel) {
    val c = Gc.colors
    Column(Modifier.fillMaxWidth().padding(horizontal = 2.dp).semantics(mergeDescendants = true) { }) {
        Text(m.modeLine, style = Gc.type.takeaway, color = c.ink)
        m.physioLine?.let { Text(it, style = Gc.type.subheadRegular, color = c.ink2, modifier = Modifier.padding(top = 2.dp)) }
    }
}

@Composable
private fun RowsPanel(store: BodyCoachStore, part: String, rows: List<SuggestionRow>, onOpen: (String, String) -> Unit) {
    Panel(padding = false) {
        rows.forEachIndexed { i, r ->
            if (i > 0) Hairline(Modifier.padding(start = Gc.spacing.s16))
            ExerciseRow(store, part, r) { onOpen(r.id, part) }
        }
    }
}

/**
 * One exercise. Line 1 is the link: 72 × 48 photo (the library's 3:2), English name, role word, ›. Line 2 is Gedaan
 * under the name, so a button never sits next to a › (D7); the same on 393 and on iPad.
 */
@Composable
private fun ExerciseRow(store: BodyCoachStore, part: String, r: SuggestionRow, onClick: () -> Unit) {
    val lang = LocalLang.current
    val c = Gc.colors
    val marks by store.marks.collectAsState()
    val done = marks[doneKey(r.id, part)] ?: r.doneToday
    Column(Modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 56.dp).gcClickable(role = Role.Button, onClick = onClick)
                .spokenOnce(BodyCoachText.rowSpoken(r, done, lang))
                .padding(start = Gc.spacing.s16, end = Gc.spacing.s16, top = Gc.spacing.s12, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Photo(store, r.photo, null, Modifier.size(width = 72.dp, height = 48.dp).clip(Gc.shapes.control))
            Column(Modifier.weight(1f).padding(start = Gc.spacing.s12)) {
                Text(r.name, style = Gc.type.bodyStrong, color = c.ink)
                Text(r.roleWord, style = Gc.type.footnote, color = c.ink2)
            }
            Text("›", style = Gc.type.takeaway, color = c.ink3, modifier = Modifier.padding(start = Gc.spacing.s12))
        }
        Box(Modifier.padding(start = Gc.spacing.s16 + 72.dp + Gc.spacing.s12, end = Gc.spacing.s16, bottom = Gc.spacing.s12)) {
            DoneToggle(store, r.id, part, r.doneToday, r.name)
        }
    }
}

/** Every held weight of the spot as one row that opens Kracht: head, "Romanian deadlift 30 kg · Goblet squat 16 kg", ›. */
@Composable
private fun HeldRow(h: HeldLine, onClick: () -> Unit) {
    val c = Gc.colors
    Panel(padding = false) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 56.dp).gcClickable(role = Role.Button, onClick = onClick)
                .spokenOnce("${h.head}. ${h.items}")
                .padding(horizontal = Gc.spacing.s16, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(h.head, style = Gc.type.subhead, color = c.ink)
                Text(h.items, style = Gc.type.footnote, color = c.ink2)
            }
            Text("›", style = Gc.type.takeaway, color = c.ink3, modifier = Modifier.padding(start = Gc.spacing.s12))
        }
    }
}

/**
 * Gedaan as one toggle: ink text on an `edge` outline, at least 44 pt, never ink-filled (D6); done = `band` fill +
 * "✓ Gedaan", the same size so nothing moves. Tap = saved (D2/D3); tapping a done mark takes it back (a mis-tap would
 * otherwise leave a STRETCHING journal entry). A failed write says "Niet opgeslagen · Opnieuw" under it. Same as the web.
 */
@Composable
internal fun DoneToggle(store: BodyCoachStore, id: String, part: String, server: Boolean, name: String) {
    val t = LocalLang.current.body
    val c = Gc.colors
    val marks by store.marks.collectAsState()
    val failed by store.failed.collectAsState()
    val done = marks[doneKey(id, part)] ?: server
    val base = Modifier.heightIn(min = Gc.spacing.target).widthIn(min = 120.dp).clip(Gc.shapes.control)
    Column {
        Box(
            (if (done) base.background(c.surface2) else base).border(BorderStroke(1.dp, c.edge), Gc.shapes.control)
                .gcClickable(role = Role.Checkbox, shape = Gc.shapes.control) { store.toggle(id, part, server) }
                // One label for the button: its child text ("✓ Gedaan") is not read again, so the word is said once and the drawn mark never (A11, #293).
                .clearAndSetSemantics { contentDescription = "${t.done}: $name"; role = Role.Checkbox; toggleableState = ToggleableState(done) }
                .padding(horizontal = Gc.spacing.s16),
            contentAlignment = Alignment.Center,
        ) {
            val shown = if (done) t.doneMarked else t.done
            Text(shown, style = Gc.type.subhead.inShape(), color = c.ink)
        }
        if (failed.containsKey(doneKey(id, part))) {
            FailedRetry(t.notSaved, Modifier.padding(top = 2.dp), polite = false) { flush -> TextAction(t.retry, { store.retry(id, part) }, style = Gc.type.footnoteStrong, flush = flush) }
        }
    }
}

/**
 * One exercise (ADR 0016 section 7): both photos side by side at the library's 3:2, Gedaan right under them (in the
 * first screen, never under the tab bar) for the spot it was opened from, the steps in the UI language, then muscles,
 * equipment (no line when the library does not state it) and the Garmin name. [arg] is `<id>|<part>`; without a part
 * there is no Gedaan and the back link says Vandaag.
 */
@Composable
fun ExerciseScreen(store: BodyCoachStore, arg: String, onBack: () -> Unit) {
    val lang = LocalLang.current
    val t = lang.body
    val id = arg.substringBefore('|')
    val part = arg.substringAfter('|', "")
    val loader = remember(store, id) { store.exercise(id) }
    val state by loader.state.collectAsState()
    Page(maxWidth = 760.dp) {
        BackLink("‹ ${if (part.isNotEmpty()) BodyParts.label(part, lang) else t.back}", onBack)
        when (val s = state) {
            is LoadState.Loading -> SkeletonPanels(lang.dict.v2.loading, listOf(180, 220, 120))
            is LoadState.Error -> ErrorState(lang.dict.v2.errorTitle, s.error.message(lang), lang.dict.v2.retry, loader::reload, null, null)
            is LoadState.Data -> {
                val m = remember(s.value, lang) { BodyCoachText.exercise(s.value, lang) }
                // Redesign R3: the native bar names the exercise once it is known.
                dev.opencoach.mobile.ui.NativeTitle(m.title)
                LargeTitle(m.title, m.roleWord.ifEmpty { null })
                if (m.photos.isNotEmpty()) {
                    Row(horizontalArrangement = Arrangement.spacedBy(Gc.spacing.s8)) {
                        m.photos.take(2).forEachIndexed { i, p ->
                            Photo(
                                store, p, t.photoOf(i + 1, m.photos.size, m.title),
                                Modifier.weight(1f).aspectRatio(3f / 2f).clip(Gc.shapes.control), ContentScale.Fit,
                            )
                        }
                    }
                }
                if (part.isNotEmpty()) DoneBlock(store, id, part, m.title)
                if (m.steps.isNotEmpty()) {
                    GcSectionHeader(m.stepsHeading)
                    Panel(padding = false) {
                        m.steps.forEachIndexed { i, step ->
                            if (i > 0) Hairline(Modifier.padding(start = Gc.spacing.s16))
                            Row(Modifier.fillMaxWidth().padding(horizontal = Gc.spacing.s16, vertical = Gc.spacing.s12).semantics(mergeDescendants = true) { }) {
                                StepNumber(i + 1)
                                Text(step, style = Gc.type.body, color = Gc.colors.ink)
                            }
                        }
                    }
                }
                Panel {
                    DetailRow(m.musclesHeading, m.muscles)
                    m.equipment?.let { DetailRow(m.equipmentHeading, it) }
                    m.garmin?.let { DetailRow(m.garminHeading, it) }
                }
            }
        }
    }
}

@Composable
private fun DetailRow(label: String, value: String) {
    Column(Modifier.fillMaxWidth().padding(vertical = 4.dp).semantics(mergeDescendants = true) { }) {
        Text(label, style = Gc.type.footnote, color = Gc.colors.ink2)
        Text(value, style = Gc.type.subhead, color = Gc.colors.ink)
    }
}

/** Gedaan for the spot it was opened from; "done today" comes from that spot's suggestions. */
@Composable
private fun DoneBlock(store: BodyCoachStore, id: String, part: String, name: String) {
    val partState by remember(store, part) { store.part(part) }.state.collectAsState()
    val server = (partState as? LoadState.Data)?.value?.spot?.exercises?.firstOrNull { it.id == id }?.doneToday ?: false
    DoneToggle(store, id, part, server, name)
}

/** Kracht's "Voor je lichaam": one row per open spot (part; mode · count; ›) to its page; nothing when no spot is open. */
@Composable
fun BodyForYouSection(store: BodyCoachStore, onOpenSpot: (String) -> Unit) {
    val lang = LocalLang.current
    val state by store.suggestions.state.collectAsState()
    val data = (state as? LoadState.Data)?.value ?: return
    val rows = remember(data, lang) { BodyCoachText.bodyRows(data, lang) }
    if (rows.isEmpty()) return
    val c = Gc.colors
    Column {
        SectionHeader(lang.body.bodyHeading, sub = lang.body.bodySub)
        Panel(padding = false) {
            rows.forEachIndexed { i, r ->
                if (i > 0) Hairline(Modifier.padding(start = Gc.spacing.s16))
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 56.dp).gcClickable(role = Role.Button) { onOpenSpot(r.part) }
                        .spokenOnce(r.spoken)
                        .padding(horizontal = Gc.spacing.s16, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    // Line 1 the part, line 2 "Rek en beweeg · 3 oefeningen": a long Dutch part never squeezes the mode.
                    Column(Modifier.weight(1f)) {
                        Text(r.label, style = Gc.type.bodyStrong, color = c.ink)
                        Text(r.detail, style = Gc.type.footnote, color = c.ink2)
                    }
                    Text("›", style = Gc.type.takeaway, color = c.ink3, modifier = Modifier.padding(start = Gc.spacing.s12))
                }
            }
        }
    }
}
