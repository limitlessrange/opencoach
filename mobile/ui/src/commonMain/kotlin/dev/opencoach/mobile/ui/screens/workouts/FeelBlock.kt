package dev.opencoach.mobile.ui.screens.workouts

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import dev.opencoach.mobile.ui.components.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.opencoach.mobile.api.FEEL_NOTE_MAX
import dev.opencoach.mobile.api.Feel
import dev.opencoach.mobile.api.WorkoutDetail
import dev.opencoach.mobile.api.WorkoutFeel
import dev.opencoach.mobile.i18n.notify
import dev.opencoach.mobile.i18n.plan
import dev.opencoach.mobile.state.LoadState
import dev.opencoach.mobile.state.WorkoutsStore
import dev.opencoach.mobile.text.FoodText
import dev.opencoach.mobile.text.NotifyText
import dev.opencoach.mobile.text.StatusText
import dev.opencoach.mobile.text.WorkoutText
import dev.opencoach.mobile.ui.LocalLang
import dev.opencoach.mobile.ui.LocalSpotDoor
import dev.opencoach.mobile.ui.screens.today.SpotRows
import dev.opencoach.mobile.ui.screens.today.TodaySub
import dev.opencoach.mobile.ui.components.ActionKind
import dev.opencoach.mobile.ui.components.GcButton
import dev.opencoach.mobile.ui.components.GcButtonRow
import dev.opencoach.mobile.ui.components.GcListItem
import dev.opencoach.mobile.ui.components.GcListSection
import dev.opencoach.mobile.ui.components.GcSegmented
import dev.opencoach.mobile.ui.components.GcTextField
import dev.opencoach.mobile.ui.components.Hairline
import dev.opencoach.mobile.ui.components.LocalListInset
import dev.opencoach.mobile.ui.screens.settings.ConfirmCard
import dev.opencoach.mobile.ui.screens.settings.rememberConfirmer
import dev.opencoach.mobile.ui.theme.Gc
import dev.opencoach.mobile.i18n.food
import dev.opencoach.mobile.i18n.v4

/** Test tags of the feel block. */
object FeelTags {
    const val GOOD = "feel-good"
    const val HARD = "feel-hard"
    const val SAVED = "feel-saved"
    const val ADD_NOTE = "feel-add-note"
    const val SAVE = "feel-save"
    const val CANCEL = "feel-cancel"
    const val DELETE = "feel-delete"
    const val NOTE = "feel-note"
    /** D82: the due-spot rows under the block. */
    const val SPOTS = "feel-spots"
}

/**
 * "Hoe ging het?" on the workout detail (ADR 0031, design D79 section 3), under the title and date line, above the recap, in the same
 * place in every state: A asks (two Secondary capsules of equal weight, one tap saves), B shows the stored answer (a list row, editable
 * inside 7 days of the workout's date), C changes it (segmented, note with its counter, Annuleren / Opslaan, Verwijderen). Nothing stored
 * after day 7: no block at all.
 */
@Composable
internal fun FeelBlock(detail: WorkoutDetail, store: WorkoutsStore) {
    val lang = LocalLang.current
    val w = lang.notify
    val id = detail.workout.id
    val closed by store.feelClosed.collectAsState()
    val block = NotifyText.feelBlock(WorkoutText.localDate(detail.workout)?.toString(), store.today(), detail.feel, closed = id in closed)
    if (block == NotifyText.FeelBlock.None) return
    var editing by rememberSaveable(id) { mutableStateOf(false) }
    val saving by store.feelSaving.collectAsState()
    val error by store.feelAction.error.collectAsState()
    val saved by store.feelSaved.collectAsState()
    val confirmer = rememberConfirmer()
    // The block announces a save once (a polite line), then lets go of it.
    LaunchedEffect(saved) { if (saved != null) { kotlinx.coroutines.delay(4000); store.feelAnnounced() } }
    Column(verticalArrangement = Arrangement.spacedBy(Gc.spacing.s4)) {
        GcListSection {
            when (block) {
                NotifyText.FeelBlock.Ask -> Ask(id, store, saving)
                is NotifyText.FeelBlock.Saved ->
                    if (editing && block.editable) Change(id, block.feel, store, saving, onDone = { editing = false }, confirmer = confirmer)
                    else Saved(block.feel, block.editable, onEdit = { editing = true })
                NotifyText.FeelBlock.None -> Unit
            }
        }
        ConfirmCard(confirmer)
        if (saved == id && !editing) {
            val feel = detail.feel?.feel
            if (feel != null) Text(
                w.w("feel.saved", "feel" to NotifyText.feelWord(feel, lang)), style = Gc.type.footnote, color = Gc.colors.ink2,
                modifier = Modifier.padding(horizontal = 16.dp).testTag(FeelTags.SAVED).semantics { liveRegion = LiveRegionMode.Polite },
            )
        }
        if (error != null) Text(lang.plan["action.notSaved"], style = Gc.type.subhead, color = Gc.colors.ink, modifier = Modifier.padding(horizontal = 16.dp).semantics { liveRegion = LiveRegionMode.Polite })
        // D82: in A and B (never while C is open) the follow-ups that are due, Vandaag's own rows without "Er doet iets pijn".
        val changing = editing && block is NotifyText.FeelBlock.Saved && block.editable
        if (!changing) DueSpots(WorkoutText.localDate(detail.workout)?.toString(), store.today())
    }
}

/**
 * D82 (notifications.md 3.1): Vandaag's spot rows for the spots that are due ([NotifyText.dueSpots]) under the feel block, read from the Today
 * store's status (loaded when absent; no extra endpoint). Nothing without a due spot, without the door (no Today store) or when the read
 * failed: the feel is the page's task. A tap opens the spot's page through the door `spot:<part>`.
 */
@Composable
private fun DueSpots(workoutDate: String?, deviceToday: String) {
    val door = LocalSpotDoor.current ?: return
    val lang = LocalLang.current
    // A workout clearly outside today and yesterday (by the device date) never has a row: no read of the status for it (as the web's pre-check).
    val inWindow = NotifyText.inSpotWindow(workoutDate, deviceToday)
    var asked by remember(door) { mutableStateOf(false) }
    LaunchedEffect(door, inWindow) {
        if (inWindow) door.today.status.reloadIfStale()
        asked = true
    }
    if (!inWindow) return
    val state by door.today.status.state.collectAsState()
    val saved by door.today.saved.collectAsState()
    val data = state as? LoadState.Data ?: return
    // Rows appear once: not from a status older than the staleness window (yesterday's verdict) while its re-read runs or is about to start.
    if (door.today.status.isStale() && (data.refreshing || !asked)) return
    val status = data.value
    // A spot answered by a tap on its page this visit is done at once, before the re-read (D82 rule 5: rows do not change while looking).
    val due = NotifyText.dueSpots(status, workoutDate).filter { it.part !in saved }
    if (due.isEmpty()) return
    val model = StatusText.healing(status.copy(recovery = status.recovery.copy(spots = due)), lang)
    Column(Modifier.testTag(FeelTags.SPOTS)) {
        SpotRows(model, open = { s -> if (s is TodaySub.Spot) door.open(s.part) })
    }
}

/** A: the question and two capsules; at an accessibility size they stack, "Ging goed" first. */
@Composable
private fun Ask(id: Long, store: WorkoutsStore, saving: Feel?) {
    val w = LocalLang.current.notify
    Column(Modifier.padding(horizontal = LocalListInset.current, vertical = Gc.spacing.s12), verticalArrangement = Arrangement.spacedBy(Gc.spacing.s8)) {
        Text(w["feel.title"], style = Gc.type.bodyStrong, color = Gc.colors.ink, modifier = Modifier.semantics { heading() })
        FeelChoices(saving, { store.saveFeel(id, it, null) })
    }
}

/** The two answers, equal capsules ([saving] = the busy one); stacked at an accessibility size. Also under the coach's note (ADR 0027 N8). */
@Composable
internal fun FeelChoices(saving: Feel?, onChoose: (Feel) -> Unit, modifier: Modifier = Modifier) {
    val w = LocalLang.current.notify
    val button: @Composable (Feel, String, Modifier) -> Unit = { feel, tag, m ->
        GcButton(
            w["feel.${feel.name}"], { onChoose(feel) }, m.testTag(tag), kind = ActionKind.Secondary,
            busy = saving == feel, enabled = saving == null, fill = true,
        )
    }
    if (Gc.a11y.accessibilitySize) {
        Column(modifier, verticalArrangement = Arrangement.spacedBy(Gc.spacing.s8)) {
            button(Feel.GOOD, FeelTags.GOOD, Modifier)
            button(Feel.HARD, FeelTags.HARD, Modifier)
        }
    } else {
        Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Gc.spacing.s8)) {
            button(Feel.GOOD, FeelTags.GOOD, Modifier.weight(1f))
            button(Feel.HARD, FeelTags.HARD, Modifier.weight(1f))
        }
    }
}

/** B: the title, the stored word and the note in full; a tap opens C inside the window (no › after it). A note can be added when there is none. */
@Composable
private fun Saved(stored: WorkoutFeel, editable: Boolean, onEdit: () -> Unit) {
    val lang = LocalLang.current
    val w = lang.notify
    val note = stored.note?.takeIf { it.isNotBlank() }
    GcListItem(
        w["feel.title"], Modifier.testTag(FeelTags.SAVED + "-row"), supporting = note, value = NotifyText.feelWord(stored.feel, lang),
        onClick = if (editable) onEdit else null,
    )
    if (editable && note == null) {
        GcListItem(w["feel.noteAdd"], Modifier.testTag(FeelTags.ADD_NOTE), onClick = onEdit)
    }
}

/** C: GcSegmented with the stored choice, the note (3 lines, 200 characters, the counter always), Annuleren / Opslaan, then Verwijderen. */
@Composable
private fun Change(
    id: Long, stored: WorkoutFeel, store: WorkoutsStore, saving: Feel?, onDone: () -> Unit,
    confirmer: dev.opencoach.mobile.ui.screens.settings.Confirmer,
) {
    val lang = LocalLang.current
    val w = lang.notify
    var feel by remember(id) { mutableStateOf(stored.feel.takeIf { it != Feel.UNKNOWN } ?: Feel.GOOD) }
    var note by remember(id) { mutableStateOf(stored.note.orEmpty()) }
    val busy = saving != null
    Column(Modifier.padding(horizontal = LocalListInset.current, vertical = Gc.spacing.s12), verticalArrangement = Arrangement.spacedBy(Gc.spacing.s8)) {
        Text(w["feel.title"], style = Gc.type.bodyStrong, color = Gc.colors.ink, modifier = Modifier.semantics { heading() })
        val choices = listOf(Feel.GOOD, Feel.HARD)
        GcSegmented(choices.map { w["feel.${it.name}"] }, choices.indexOf(feel), { feel = choices[it] }, Modifier.fillMaxWidth(), a11yLabel = w["feel.title"], enabled = !busy)
        GcTextField(
            w["feel.note"], note, { note = it }, Modifier.testTag(FeelTags.NOTE), lines = 3..3, maxLength = FEEL_NOTE_MAX, enabled = !busy,
            capitalization = androidx.compose.ui.text.input.KeyboardCapitalization.Sentences,
        )
        Row(Modifier.fillMaxWidth()) {
            Text(
                w.w("feel.count", "n" to FoodText.codePoints(note).toString()), style = Gc.type.footnote, color = Gc.colors.ink3,
                modifier = Modifier.weight(1f).padding(horizontal = 16.dp), textAlign = androidx.compose.ui.text.style.TextAlign.End,
            )
        }
        GcButtonRow(
            primary = { m -> GcButton(lang.food["food.save"], { store.saveFeel(id, feel, note, onDone) }, m.testTag(FeelTags.SAVE), kind = ActionKind.Primary, busy = busy, enabled = !busy) },
            secondary = { m -> GcButton(lang.v4.cancel, onDone, m.testTag(FeelTags.CANCEL), enabled = !busy) },
            primaryTrailing = true,
        )
        Hairline(Modifier.padding(top = Gc.spacing.s4))
        GcButton(
            w["feel.delete"],
            {
                // A note makes it worth asking; a bare answer goes at once (design D79 section 3).
                if (stored.note.isNullOrBlank()) store.deleteFeel(id, onDone)
                else confirmer.ask(w["feel.deleteConfirm"], w["feel.delete"]) { store.deleteFeel(id, onDone) }
            },
            Modifier.testTag(FeelTags.DELETE), enabled = !busy, destructive = true,
        )
    }
}
