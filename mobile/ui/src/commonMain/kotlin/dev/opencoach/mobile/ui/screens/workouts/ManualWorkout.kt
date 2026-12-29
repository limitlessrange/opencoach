package dev.opencoach.mobile.ui.screens.workouts

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import dev.opencoach.mobile.ui.components.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import dev.opencoach.mobile.api.GarminMode
import dev.opencoach.mobile.i18n.noGarmin
import dev.opencoach.mobile.state.LoadState
import dev.opencoach.mobile.state.ManualStore
import dev.opencoach.mobile.text.NoGarminText
import dev.opencoach.mobile.text.PlanText
import dev.opencoach.mobile.ui.LocalLang
import dev.opencoach.mobile.ui.NoGarminEnv
import dev.opencoach.mobile.ui.components.ActionKind
import dev.opencoach.mobile.ui.components.GcButton
import dev.opencoach.mobile.ui.components.GcListItem
import dev.opencoach.mobile.ui.components.GcSegmented
import dev.opencoach.mobile.ui.components.GcSectionHeader
import dev.opencoach.mobile.ui.components.GcTextField
import dev.opencoach.mobile.ui.components.Hairline
import dev.opencoach.mobile.ui.components.ResultLine
import dev.opencoach.mobile.ui.components.SegmentStyle
import dev.opencoach.mobile.ui.components.SetApartAction
import dev.opencoach.mobile.ui.screens.settings.ConfirmCard
import dev.opencoach.mobile.ui.screens.settings.FormPage
import dev.opencoach.mobile.ui.screens.settings.DateBounds
import dev.opencoach.mobile.ui.screens.settings.LocalDatePicker
import dev.opencoach.mobile.ui.screens.settings.rememberConfirmer
import dev.opencoach.mobile.ui.theme.Gc

/** Test tags of the manual workout parts. */
internal object ManualWorkoutTags {
    const val GROUP = "workouts.manual"
    const val ADD = "workouts.manual.add"
    const val ROW = "workouts.manual.row"
    const val DELETE = "workouts.manual.delete"
    const val EMPTY = "workouts.manual.empty"
    const val SHOW_ALL = "workouts.manual.showAll"
    const val KIND = "workout.entry.kind"
    const val PLAN_ERROR = "workout.entry.planItemError"
    const val MINUTES = "workout.entry.minutes"
    const val DISTANCE = "workout.entry.distance"
    const val TITLE = "workout.entry.title"
    const val JUST_DONE = "workout.entry.justDone"
    const val DELETE_SHEET = "workout.entry.delete"
}

/**
 * The workout sheet (D92 "The workout sheet"): kind (nine words in the contract order, two a row, "Anders" alone on the last at the same width: A4, #320), date, minutes, "Hoe zwaar was het?" (three), distance (only for the
 * kinds that carry one), a name (counter from 50 of 60). Kind and intensity start unchosen. [arg] is "new", "plan" (opened from Week's "Gedaan",
 * prefilled, with "Alleen afvinken") or the id of a manual workout (edit, with "Verwijderen" set apart at the end).
 */
@Composable
internal fun ManualWorkoutPage(env: NoGarminEnv, arg: String, onBack: () -> Unit) {
    val lang = LocalLang.current
    val t = lang.noGarmin
    val c = Gc.colors
    val manual = env.manual
    val list by manual.workouts.state.collectAsState()
    val editId = arg.toLongOrNull()
    // An edit opens on the stored values: the list is read first (a sheet opened from a link has none yet), the form only then.
    LaunchedEffect(manual, editId) { if (editId != null) manual.workouts.reloadIfStale() }
    val loaded = (list as? LoadState.Data)?.value
    val editing = editId?.let { id -> loaded?.workouts?.firstOrNull { it.id == id } }
    if (editId != null && editing == null) {
        // Gone meanwhile (deleted elsewhere): the 404 line over the list, as a failed save says it (D92), and back.
        LaunchedEffect(list) {
            if (loaded != null) manual.workoutGone()
            if (loaded != null || list is LoadState.Error) onBack()
        }
        return
    }
    val entry = remember(arg) { if (arg == "plan") manual.planEntry else null }
    val form = remember(arg, editing?.id) {
        if (entry != null) manual.workoutForm(prefill = entry.draft, planItem = entry.itemId)
        else manual.workoutForm(edit = editing)
    }
    DisposableEffect(arg) { onDispose { if (arg == "plan") manual.endPlanEntry() } }
    val draft by form.draft.collectAsState()
    val errors by form.fieldErrors.collectAsState()
    val picker = LocalDatePicker.current
    val confirmer = rememberConfirmer()
    fun word(field: String): String? = errors[field]?.let { t[it] }
    FormPage(if (form.edit != null) t["nog.workout.edit"] else t["nog.workout.add"], form, onBack, confirm = t["nog.workout.save"]) {
        // o3-fixes-2 A3: the content sits on the form's own 20 pt inset (no extra 16 dp), so "Hoe zwaar was het?" fits one row; A8: every
        // label on the field-label inset (16 dp, as coach-edit and the text fields).
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            // A4: a `planItem` 400 is about the plan item, not a field: its word sits at the top of the sheet (W10: never under Naam).
            word("planItem")?.let { ErrorLine(it, Modifier.testTag(ManualWorkoutTags.PLAN_ERROR)) }
            Column {
                Text(t["nog.workout.kind"], style = Gc.type.subhead, color = c.ink2, modifier = Modifier.padding(start = 16.dp, bottom = 6.dp).semantics { heading() })
                // B9 (E34, D92), o3-fixes-2 A4: ONE radio group of the nine kinds in the Answer style, two a row in one track ("Anders" alone
                // on the last, as wide as the others: #320), one a row at an accessibility size; nothing chosen until the person picks (prefilled only from a plan item).
                GcSegmented(
                    NoGarminText.kinds.map { PlanText.kind(it, lang) }, NoGarminText.kinds.indexOf(draft.kind).takeIf { it >= 0 },
                    { i -> form.set(draft.copy(kind = NoGarminText.kinds[i])) },
                    Modifier.testTag(ManualWorkoutTags.KIND), a11yLabel = t["nog.workout.kind"], style = SegmentStyle.Answer, columns = 2, startWhenStacked = true,
                )
                word("kind")?.let { ErrorLine(it) }
            }
            Column {
                Text(t["nog.workout.date"], style = Gc.type.subhead, color = c.ink2, modifier = Modifier.padding(start = 16.dp, bottom = 4.dp).semantics { contentDescription = "" })
                Row(Modifier.heightIn(min = 44.dp).padding(start = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                    picker(draft.date, { d -> form.set(draft.copy(date = d)) }, t["nog.workout.date"], DateBounds.manual(manual.today()))
                }
                word("date")?.let { ErrorLine(it) }
            }
            GcTextField(
                t["nog.workout.minutes"], draft.minutes, { form.set(draft.copy(minutes = it.filter { ch -> ch.isDigit() }.take(3))) },
                Modifier.testTag(ManualWorkoutTags.MINUTES), error = word("minutes"), keyboard = KeyboardType.Number,
            )
            Column {
                Text(t["nog.workout.feel"], style = Gc.type.subhead, color = c.ink2, modifier = Modifier.padding(start = 16.dp, bottom = 6.dp).semantics { heading() })
                GcSegmented(
                    NoGarminText.intensities.map { PlanText.intensity(it, lang) }, NoGarminText.intensities.indexOf(draft.intensity).takeIf { it >= 0 },
                    { i -> form.set(draft.copy(intensity = NoGarminText.intensities[i])) },
                    a11yLabel = t["nog.workout.feel"], style = SegmentStyle.Answer, startWhenStacked = true,
                )
                word("intensity")?.let { ErrorLine(it) }
            }
            if (NoGarminText.hasDistance(draft.kind)) {
                GcTextField(
                    t["nog.workout.distance"], draft.distance, { form.set(draft.copy(distance = it.take(6))) },
                    Modifier.testTag(ManualWorkoutTags.DISTANCE), error = word("distanceKm"), keyboard = KeyboardType.Decimal,
                )
            }
            GcTextField(
                t["nog.workout.title"], draft.title, { form.set(draft.copy(title = it)) },
                Modifier.testTag(ManualWorkoutTags.TITLE), error = word("title"),
                help = if (draft.title.length >= 50) "${draft.title.length} / 60" else null,
            )
            if (entry != null) {
                // "Alleen afvinken": the item turns done without a workout (the PATCH Week's tick always sent).
                GcButton(t["nog.workout.justDone"], { entry.justDone(); onBack() }, Modifier.testTag(ManualWorkoutTags.JUST_DONE), flush = true)
            }
            val existing = form.edit
            if (existing != null) {
                val id = existing.id
                SetApartAction(t["nog.workout.delete"], null, { confirmer.ask(t["nog.workout.deleteConfirm"], t["nog.workout.delete"]) { manual.deleteWorkout(id); onBack() } }, Modifier.testTag(ManualWorkoutTags.DELETE_SHEET))
                ConfirmCard(confirmer)
            }
        }
    }
}

@Composable
private fun ErrorLine(text: String, modifier: Modifier = Modifier) {
    Text(text, style = Gc.type.footnote, color = Gc.colors.ink, modifier = modifier.padding(start = 16.dp, top = 4.dp).semantics { liveRegion = LiveRegionMode.Polite })
}

/** E41: the newest 20 manual workouts, then "Toon alle {n}" reveals the rest of what was fetched (no extra request). */
internal const val MANUAL_WORKOUT_ROWS = 20

/**
 * Trainingen's "Zelf ingevoerd" group (D92): a "Training invoeren" Secondary capsule (full width on a phone, its own width from 700), then the
 * person's own trainings newest first as rows without a mark (meta "za 5 dec · 0:35 · Gewoon", the distance column, then the › column): a tap
 * opens the sheet. With a Garmin connected the rows open nothing and a Plain Verwijderen ends each (confirmed). Shown above the Garmin list when
 * the mode is not CONNECTED, below it otherwise, and then only when there are any. The newest 20 show, then "Toon alle {n}" (E41).
 * [garminRows]: the Garmin list has rows (E39: then no empty line here, the kept Garmin data follows); null while that list loads.
 */
@Composable
internal fun ManualWorkoutGroup(env: NoGarminEnv, mode: GarminMode, modifier: Modifier = Modifier, garminRows: Boolean? = false) {
    val lang = LocalLang.current
    val t = lang.noGarmin
    val c = Gc.colors
    val manual: ManualStore = env.manual
    val state by manual.workouts.state.collectAsState()
    val result by manual.workoutResult.collectAsState()
    val confirmer = rememberConfirmer()
    val rows = (state as? LoadState.Data)?.value?.workouts.orEmpty()
    val connected = mode == GarminMode.CONNECTED
    var all by remember { mutableStateOf(false) }
    if (connected && rows.isEmpty() && result == null) return
    Column(modifier.fillMaxWidth().testTag(ManualWorkoutTags.GROUP)) {
        GcSectionHeader(t["nog.workout.manual"])
        // The result line (the 404 and 409 lines, a failed delete) sits over the list (D92).
        result?.let { ResultLine(NoGarminText.resultWord(it, lang), Modifier.padding(bottom = 8.dp), rule = false) }
        if (!connected) {
            BoxWithConstraints(Modifier.fillMaxWidth().padding(bottom = 12.dp)) {
                GcButton(
                    t["nog.workout.add"], { manual.clearResults(); env.open("manual-workout", "new") }, Modifier.testTag(ManualWorkoutTags.ADD),
                    kind = ActionKind.Secondary, fill = maxWidth < 700.dp,
                )
            }
        }
        Hairline()
        // o3-fixes-2 C10: while the Garmin list loads (`garminRows` null) the empty line waits; kept Garmin rows may follow.
        if (rows.isEmpty() && state is LoadState.Data && !connected && garminRows == false) {
            Text(t["nog.workout.empty"], style = Gc.type.subheadRegular, color = c.ink2, modifier = Modifier.padding(vertical = 12.dp).testTag(ManualWorkoutTags.EMPTY))
        }
        val shown = if (all) rows else rows.take(MANUAL_WORKOUT_ROWS)
        val ax = Gc.a11y.accessibilitySize
        shown.forEach { w ->
            val row = NoGarminText.workoutRow(w, lang)
            // o3-fixes-2 A2, A10: the Garmin rows' own row (GcListItem): the same › glyph and column, and at an accessibility size the parts
            // one a line with the distance in the stack and the › after the name's last word (no word broken in the middle).
            GcListItem(
                row.name, Modifier.testTag(ManualWorkoutTags.ROW), supporting = if (ax) row.stacked else row.meta,
                value = if (ax) null else row.distance, valueNumeric = true, spoken = row.spoken,
                onClick = if (connected) null else ({ manual.clearResults(); env.open("manual-workout", w.id.toString()) }),
                trailing = if (!connected) null else ({
                    GcButton(
                        t["nog.workout.delete"], { confirmer.ask(t["nog.workout.deleteConfirm"], t["nog.workout.delete"]) { manual.deleteWorkout(w.id) } },
                        Modifier.testTag(ManualWorkoutTags.DELETE), spoken = "${t["nog.workout.delete"]}, ${row.name}", destructive = true,
                    )
                }),
            )
            Hairline()
        }
        if (!all && rows.size > MANUAL_WORKOUT_ROWS) {
            GcButton(t.fill("nog.workout.showAll", "n" to rows.size.toString()), { all = true }, Modifier.testTag(ManualWorkoutTags.SHOW_ALL), flush = true)
        }
        ConfirmCard(confirmer)
    }
}
