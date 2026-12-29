package dev.opencoach.mobile.ui.screens.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import dev.opencoach.mobile.ui.components.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import dev.opencoach.mobile.api.CoachFocus
import dev.opencoach.mobile.api.WorkoutStep
import dev.opencoach.mobile.i18n.builder
import dev.opencoach.mobile.i18n.food
import dev.opencoach.mobile.i18n.plan
import dev.opencoach.mobile.i18n.v4
import dev.opencoach.mobile.state.DoseField
import dev.opencoach.mobile.state.LoadState
import dev.opencoach.mobile.state.WorkoutDraft
import dev.opencoach.mobile.state.WorkoutStore
import dev.opencoach.mobile.state.active
import dev.opencoach.mobile.state.closed
import dev.opencoach.mobile.state.doseField
import dev.opencoach.mobile.state.doseValue
import dev.opencoach.mobile.state.withDose
import dev.opencoach.mobile.text.BuilderText
import dev.opencoach.mobile.text.PlanText
import dev.opencoach.mobile.ui.LocalLang
import dev.opencoach.mobile.ui.Page
import dev.opencoach.mobile.ui.components.ActionKind
import dev.opencoach.mobile.ui.components.GcButton
import dev.opencoach.mobile.ui.components.GcButtonRow
import dev.opencoach.mobile.ui.components.GcStepper
import dev.opencoach.mobile.ui.components.GcTextField
import dev.opencoach.mobile.ui.components.Hairline
import dev.opencoach.mobile.ui.components.Panel
import dev.opencoach.mobile.ui.components.SetApartAction
import dev.opencoach.mobile.ui.components.gcClickable
import dev.opencoach.mobile.ui.screens.strength.TextAction
import dev.opencoach.mobile.ui.theme.Gc

/** Test tags of the workout and focus groups and the workout editor. */
object WorkoutSettingsTags {
    /** N17: "Opnieuw" under a failed read of the workouts / the focus list. */
    const val RETRY = "workouts.retry"
    const val FOCUS_RETRY = "focus.retry"
    const val GROUP = "workouts.group"
    const val EMPTY = "workouts.empty"
    const val ROW_PREFIX = "workouts.row."
    const val EDIT_PREFIX = "workouts.edit."
    const val FOCUS_GROUP = "focus.group"
    const val FOCUS_EMPTY = "focus.empty"
    const val FOCUS_CLOSE_PREFIX = "focus.close."
    const val NAME = "workoutEdit.name"
    const val SAVE = "workoutEdit.save"
    const val CANCEL = "workoutEdit.cancel"
    const val REMOVE = "workoutEdit.remove"
    const val STEP_PREFIX = "workoutEdit.step."
    const val UP_PREFIX = "workoutEdit.up."
    const val DOWN_PREFIX = "workoutEdit.down."
    const val DROP_PREFIX = "workoutEdit.drop."
}

/**
 * Settings > Coach > "Workouts" (ADR 0026 section 4): a row per workout (open = the workout page) with "Bewerken" (the editor page),
 * `workout.empty` when there is none. A failed read is one quiet line, not an alert over the page's own.
 */
@Composable
internal fun ColumnScope.WorkoutsGroup(builder: WorkoutStore, onOpen: (Long) -> Unit, onEdit: (Long) -> Unit) {
    val lang = LocalLang.current
    val b = lang.builder
    val state by builder.list.state.collectAsState()
    LaunchedEffect(builder) { builder.list.reload() }
    Group(b["workout.list"]) {
        Panel(Modifier.testTag(WorkoutSettingsTags.GROUP), padding = false) {
            val list = (state as? LoadState.Data)?.value?.workouts
            when {
                list == null -> if (state is LoadState.Error) RetryLine(lang.plan["settings.loadError"], WorkoutSettingsTags.RETRY) { builder.list.reload() }
                list.isEmpty() -> QuietLine(b["workout.empty"], Modifier.testTag(WorkoutSettingsTags.EMPTY))
                else -> list.forEachIndexed { i, w ->
                    if (i > 0) Hairline(Modifier.padding(horizontal = Gc.spacing.panel))
                    RowWithVerb(
                        body = { m ->
                            Column(
                                m.heightIn(min = 56.dp).savedFocus(FocusKeys.workout(w.id)).gcClickable(role = Role.Button) { onOpen(w.id) }.testTag(WorkoutSettingsTags.ROW_PREFIX + w.id)
                                    .padding(vertical = Gc.spacing.s8),
                                verticalArrangement = Arrangement.Center,
                            ) {
                                Text(w.name, style = Gc.type.bodyStrong, color = Gc.colors.ink)
                                Text(PlanText.minutes(w.minutes, lang), style = Gc.type.footnote, color = Gc.colors.ink2)
                            }
                        },
                        verb = { flush -> Column(Modifier.testTag(WorkoutSettingsTags.EDIT_PREFIX + w.id)) { TextAction(b["workout.edit"], { onEdit(w.id) }, style = Gc.type.subhead, flush = flush) } },
                    )
                }
            }
        }
    }
}

/** Settings > Coach > "Focus": what the coach and the person agreed on (active with its review date, then done); "Afsluiten" closes one. */
@Composable
internal fun ColumnScope.FocusGroup(builder: WorkoutStore) {
    val lang = LocalLang.current
    val b = lang.builder
    val state by builder.focus.state.collectAsState()
    val action by builder.focusAction.error.collectAsState()
    LaunchedEffect(builder) { builder.focus.reload() }
    Group(b["focus.title"]) {
        Panel(Modifier.testTag(WorkoutSettingsTags.FOCUS_GROUP), padding = false) {
            val data = (state as? LoadState.Data)?.value
            if (data == null) {
                if (state is LoadState.Error) RetryLine(lang.plan["settings.loadError"], WorkoutSettingsTags.FOCUS_RETRY) { builder.focus.reload() }
                return@Panel
            }
            val active = data.active()
            val closed = data.closed()
            if (active.isEmpty() && closed.isEmpty()) QuietLine(b["focus.empty"], Modifier.testTag(WorkoutSettingsTags.FOCUS_EMPTY))
            if (active.isNotEmpty()) {
                SubHead(b["focus.active"])
                active.forEach { f -> ActiveFocusRow(f, builder) }
            }
            if (closed.isNotEmpty()) {
                if (active.isNotEmpty()) Hairline(Modifier.padding(horizontal = Gc.spacing.panel))
                SubHead(b["focus.closed"])
                closed.forEach { f ->
                    Column(Modifier.fillMaxWidth().padding(horizontal = Gc.spacing.panel, vertical = Gc.spacing.s8)) {
                        Text(f.topic, style = Gc.type.body, color = Gc.colors.ink)
                        f.outcome?.takeIf { it.isNotBlank() }?.let { Text(it, style = Gc.type.footnote, color = Gc.colors.ink2) }
                    }
                }
            }
        }
        if (action != null) GroupNote(lang.v4.notSaved, polite = true)
    }
}

@Composable
private fun ActiveFocusRow(f: CoachFocus, builder: WorkoutStore) {
    val lang = LocalLang.current
    val b = lang.builder
    RowWithVerb(
        body = { m ->
            Column(m.padding(vertical = Gc.spacing.s8)) {
                Text(f.topic, style = Gc.type.bodyStrong, color = Gc.colors.ink)
                BuilderText.review(f.reviewOn, lang)?.let { Text(it, style = Gc.type.footnote, color = Gc.colors.ink2) }
            }
        },
        verb = { flush -> Column(Modifier.testTag(WorkoutSettingsTags.FOCUS_CLOSE_PREFIX + f.id)) { TextAction(b["focus.close"], { builder.closeFocus(f.id) }, style = Gc.type.subhead, flush = flush) } },
    )
}

/**
 * A list row with a name and a verb ("Bewerken", "Afsluiten"): the verb stands at the end of the row beside the name; at an accessibility size under it, on
 * the name's left edge, the name having the line (#323: a name beside a verb stood in a column of syllables). [body] gets the modifier that gives it the
 * line, [verb] says whether it stands flush (under the name).
 */
@Composable
private fun RowWithVerb(body: @Composable (Modifier) -> Unit, verb: @Composable (Boolean) -> Unit) {
    if (Gc.a11y.accessibilitySize) Column(Modifier.fillMaxWidth().padding(horizontal = Gc.spacing.panel)) {
        body(Modifier.fillMaxWidth())
        verb(true)
    } else Row(Modifier.fillMaxWidth().padding(start = Gc.spacing.panel, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        body(Modifier.weight(1f))
        verb(false)
    }
}

@Composable
private fun SubHead(text: String) {
    Text(text, style = Gc.type.footnote, color = Gc.colors.ink2, modifier = Modifier.padding(start = Gc.spacing.panel, top = Gc.spacing.s12).semantics { heading() })
}

@Composable
private fun QuietLine(text: String, modifier: Modifier = Modifier) {
    Text(text, style = Gc.type.footnote, color = Gc.colors.ink2, modifier = modifier.padding(horizontal = Gc.spacing.panel, vertical = Gc.spacing.s12))
}

/** N17: a failed read says so quietly and offers "Opnieuw" (a plain button, flush with the line), as Koppelingen and Account do. */
@Composable
private fun RetryLine(text: String, tag: String, onRetry: () -> Unit) {
    Text(text, style = Gc.type.footnote, color = Gc.colors.ink2, modifier = Modifier.padding(start = Gc.spacing.panel, end = Gc.spacing.panel, top = Gc.spacing.s12))
    androidx.compose.foundation.layout.Box(Modifier.padding(horizontal = Gc.spacing.panel).padding(bottom = Gc.spacing.s4)) {
        GcButton(LocalLang.current.v4.retry, onRetry, Modifier.testTag(tag))
    }
}

/**
 * `settings-workout-edit:<id>` (ADR 0026 section 4): rename, each step's sets and reps / seconds (steppers: always inside the server's
 * limits), reorder, remove a step, and remove the workout. Adding steps goes through the coach (the documented limit of v1). Opslaan
 * PATCHes the name and the whole step list; Annuleren leaves it. The edits live in a draft until then.
 */
@Composable
internal fun WorkoutEditPage(builder: WorkoutStore, id: Long, onBack: () -> Unit) {
    val lang = LocalLang.current
    val b = lang.builder
    val loader = remember(builder, id) { builder.openPage(id) }
    val state by loader.state.collectAsState()
    val saving by builder.action.busy.collectAsState()
    val error by builder.action.error.collectAsState()
    val conflict by builder.conflict.collectAsState()
    val confirmer = rememberConfirmer()
    LaunchedEffect(id) { SavedFocus.drop() }
    val w = (state as? LoadState.Data)?.value
    if (w == null) {
        if (state is LoadState.Error) LoadFailedPage(b["workout.edit"], onBack) { loader.reload() }
        return
    }
    // The draft follows the server's copy: when the workout changed underneath an open editor (a coach card), it starts again from the new copy.
    var draft by remember(w.id, w.updatedAt) { mutableStateOf(WorkoutDraft.of(w)) }
    Column(Modifier.fillMaxSize()) {
        SubBar(b["workout.edit"], onBack)
        Page(maxWidth = 580.dp) {
            // At an accessibility size the name wraps over up to three lines instead of scrolling out of sight; the return key is Klaar (14f).
            GcTextField(
                b["workout.rename"], draft.name, { draft = draft.withName(it.replace('\n', ' ')) }, Modifier.testTag(WorkoutSettingsTags.NAME), capitalization = KeyboardCapitalization.Sentences, maxLength = 80, enabled = !saving,
                lines = if (Gc.a11y.accessibilitySize) 1..3 else 1..1, ime = androidx.compose.ui.text.input.ImeAction.Done,
            )
            draft.steps.forEachIndexed { i, s -> StepEditor(i, s, draft, saving) { draft = it } }
            if (error != null || conflict) FieldHelp(lang.v4.notSaved)
            val save: @Composable (Modifier) -> Unit = { m ->
                GcButton(
                    lang.food["food.save"], {
                        val name = draft.name.trim().takeIf { it != w.name }
                        val steps = draft.steps.takeIf { it != w.steps }
                        // Nothing changed: no request, just back. Else the whole step list goes, checked against the copy the draft is built on.
                        if (name == null && steps == null) onBack() else builder.save(id, name, steps, base = w.updatedAt) {
                            SavedFocus.wanted.value = FocusKeys.workout(id)
                            onBack()
                        }
                    },
                    m.testTag(WorkoutSettingsTags.SAVE), kind = ActionKind.Primary, busy = saving, enabled = draft.valid,
                )
            }
            val cancel: @Composable (Modifier) -> Unit = { m -> GcButton(lang.food["food.cancel"], onBack, m.testTag(WorkoutSettingsTags.CANCEL), enabled = !saving) }
            // Under each other at an accessibility size (#323): beside "Opslaan" the word "Annuleren" had room for three letters a line.
            if (Gc.a11y.accessibilitySize) GcButtonRow(primary = save, secondary = cancel)
            else Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Gc.spacing.s8), verticalAlignment = Alignment.CenterVertically) {
                save(Modifier)
                cancel(Modifier)
            }
            ConfirmCard(confirmer)
            SetApartAction(b["workout.remove"], b["workout.removeNote"], {
                confirmer.ask(b["workout.removeNote"], b["workout.remove"]) { builder.remove(id) { onBack() } }
            }, Modifier.testTag(WorkoutSettingsTags.REMOVE))
        }
    }
}

/** One step: its name and dose line, sets and reps / seconds steppers, up, down and remove. The last step cannot be removed. */
@Composable
private fun StepEditor(index: Int, step: WorkoutStep, draft: WorkoutDraft, saving: Boolean, onChange: (WorkoutDraft) -> Unit) {
    val lang = LocalLang.current
    val b = lang.builder
    val field = step.doseField
    val value = step.doseValue ?: 0
    val (lo, hi, by) = when (field) {
        DoseField.REPS -> Triple(1, 100, 1)
        DoseField.HOLD -> Triple(5, 600, 5)
        DoseField.DURATION -> Triple(10, 3600, 10)
    }
    Panel(Modifier.testTag(WorkoutSettingsTags.STEP_PREFIX + (index + 1))) {
        val head = dev.opencoach.mobile.ui.components.rememberDotParts("${step.name} · ${BuilderText.dose(step, lang)}")
        Text(head.shown, style = Gc.type.bodyStrong, color = Gc.colors.ink, modifier = Modifier.semantics { heading() }.then(head.spoken))
        GcStepper(
            b["workout.sets"], step.sets.toString(),
            if (step.sets > 1 && !saving) ({ onChange(draft.withStep(index, step.copy(sets = step.sets - 1))) }) else null,
            if (step.sets < 10 && !saving) ({ onChange(draft.withStep(index, step.copy(sets = step.sets + 1))) }) else null,
        )
        GcStepper(
            if (field == DoseField.REPS) b["workout.reps"] else b["workout.seconds"], value.toString(),
            if (value - by >= lo && !saving) ({ onChange(draft.withStep(index, step.withDose(value - by))) }) else null,
            if (value + by <= hi && !saving) ({ onChange(draft.withStep(index, step.withDose(value + by))) }) else null,
        )
        // Under the arrows at an accessibility size (#323): beside them the words had a column of one word.
        val under = Gc.a11y.accessibilitySize
        val remove: @Composable (Boolean) -> Unit = { flush ->
            GcButton(
                b["workout.removeStep"], { onChange(draft.withoutStep(index)) }, Modifier.testTag(WorkoutSettingsTags.DROP_PREFIX + (index + 1)),
                enabled = draft.steps.size > 1 && !saving, spoken = "${b["workout.removeStep"]}: ${step.name}", flush = flush,
            )
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Gc.spacing.s4), verticalAlignment = Alignment.CenterVertically) {
            GcButton("↑", { onChange(draft.moved(index, -1)) }, Modifier.testTag(WorkoutSettingsTags.UP_PREFIX + (index + 1)), kind = ActionKind.Secondary, enabled = index > 0 && !saving, spoken = "${b["workout.reorder"]}: ${step.name} ↑")
            GcButton("↓", { onChange(draft.moved(index, 1)) }, Modifier.testTag(WorkoutSettingsTags.DOWN_PREFIX + (index + 1)), kind = ActionKind.Secondary, enabled = index < draft.steps.lastIndex && !saving, spoken = "${b["workout.reorder"]}: ${step.name} ↓")
            if (!under) remove(false)
        }
        if (under) remove(true)
    }
}
