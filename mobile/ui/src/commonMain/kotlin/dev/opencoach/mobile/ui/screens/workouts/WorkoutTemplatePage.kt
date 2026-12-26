package dev.opencoach.mobile.ui.screens.workouts

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import dev.opencoach.mobile.ui.components.StepNumber
import dev.opencoach.mobile.ui.components.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.unit.dp
import dev.opencoach.mobile.api.ItemStatus
import dev.opencoach.mobile.api.PlannedWorkout
import dev.opencoach.mobile.api.WorkoutStep
import dev.opencoach.mobile.api.WorkoutTemplate
import dev.opencoach.mobile.i18n.body
import dev.opencoach.mobile.i18n.builder
import dev.opencoach.mobile.i18n.plan
import dev.opencoach.mobile.i18n.v4
import dev.opencoach.mobile.state.BodyCoachStore
import dev.opencoach.mobile.state.ChatStore
import dev.opencoach.mobile.state.LoadState
import dev.opencoach.mobile.state.PlanStore
import dev.opencoach.mobile.state.WorkoutStore
import dev.opencoach.mobile.state.message
import dev.opencoach.mobile.text.BuilderText
import dev.opencoach.mobile.ui.LocalLang
import dev.opencoach.mobile.ui.NativeTitle
import dev.opencoach.mobile.ui.Page
import dev.opencoach.mobile.ui.components.ActionKind
import dev.opencoach.mobile.ui.components.BackLink
import dev.opencoach.mobile.ui.components.ErrorState
import dev.opencoach.mobile.ui.components.GcButton
import dev.opencoach.mobile.ui.components.LargeTitle
import dev.opencoach.mobile.ui.components.Panel
import dev.opencoach.mobile.ui.components.SkeletonPanels
import dev.opencoach.mobile.ui.components.TickedWord
import dev.opencoach.mobile.ui.components.gcClickable
import dev.opencoach.mobile.ui.screens.coach.Photo
import dev.opencoach.mobile.ui.screens.strength.TextAction
import dev.opencoach.mobile.ui.components.FailedRetry
import dev.opencoach.mobile.ui.theme.Gc
import dev.opencoach.mobile.ui.theme.inShape

/** Test tags of the workout page. */
object WorkoutPageTags {
    const val PAGE = "workoutPage"
    const val NOT_FOUND = "workoutPage.notFound"
    const val DONE = "workoutPage.done"
    const val ASK = "workoutPage.ask"
    const val SCHEDULE = "workoutPage.schedule"
    const val STEP_PREFIX = "workoutPage.step."
    const val LOADS_SPOT_PREFIX = "workoutPage.loadsSpot."
    const val EXERCISE_PREFIX = "workoutPage.exercise."
}

/**
 * The person's own workout, step by step (ADR 0026 section 4; the web's WorkoutTemplatePage): name, minutes, "Voor: {topic}", where it
 * is scheduled, then every step with its photos and instructions (library) or the coach's own description (no photos), the dose, the
 * rest and the reason. "Gedaan" marks today's planned workout of it (the existing status PATCH); "Vraag de coach om dit aan te passen"
 * opens the Coach tab with the composer prefilled (nothing is sent). A 404 says `workout.notFound`.
 *
 * [onAskCoach] runs after the text is handed to [chat]; [onOpenExercise] opens a library step's exercise page (null = no link).
 */
@Composable
fun WorkoutTemplatePage(
    id: Long,
    builder: WorkoutStore,
    plan: PlanStore,
    body: BodyCoachStore,
    chat: ChatStore,
    onAskCoach: () -> Unit,
    onBack: () -> Unit,
    onOpenExercise: ((String) -> Unit)? = null,
) {
    val lang = LocalLang.current
    val b = lang.builder
    val loader = remember(builder, id) { builder.openPage(id) }
    val state by loader.state.collectAsState()
    val week by plan.thisWeek.state.collectAsState()
    // The focus list is the fallback for the topic of an older answer; Today's plan says whether "Gedaan" applies.
    LaunchedEffect(builder, plan) {
        builder.focus.reloadIfStale()
        plan.thisWeek.reloadIfStale()
    }
    Page(maxWidth = 760.dp) {
        BackLink("‹ ${lang.plan["nav.week"]}", onBack)
        when (val s = state) {
            is LoadState.Loading -> SkeletonPanels(lang.dict.v2.loading, listOf(120, 260, 260))
            is LoadState.Error ->
                if (s.error.status == 404) {
                    NativeTitle(b["workout.title"])
                    Text(b["workout.notFound"], style = Gc.type.body, color = Gc.colors.ink, modifier = Modifier.testTag(WorkoutPageTags.NOT_FOUND))
                } else ErrorState(lang.dict.v2.errorTitle, s.error.message(lang), lang.dict.v2.retry, loader::reload, null, null)
            is LoadState.Data -> {
                val w = s.value
                val topic = builder.topicOf(w)
                val today = (week as? LoadState.Data)?.value?.acceptedToday?.firstOrNull { it.workoutId == w.id }
                NativeTitle(w.name)
                Column(Modifier.testTag(WorkoutPageTags.PAGE), verticalArrangement = Arrangement.spacedBy(Gc.spacing.s12)) {
                    LargeTitle(w.name, BuilderText.sub(w, topic, lang))
                    BuilderText.schedule(w.schedule, lang)?.let { Text(it, style = Gc.type.footnote, color = Gc.colors.ink2, modifier = Modifier.testTag(WorkoutPageTags.SCHEDULE)) }
                    if (today != null) DoneToggle(today, plan)
                    w.steps.forEachIndexed { i, step -> StepPanel(i, step, body, onOpenExercise) }
                    GcButton(
                        b["workout.askCoach"], { chat.prefill(BuilderText.askCoachText(w.name, lang)); onAskCoach() },
                        Modifier.testTag(WorkoutPageTags.ASK), kind = ActionKind.Secondary, chevron = true,
                    )
                }
            }
        }
    }
}

/** One step (the web's Step): name (a link for a library step), dose and rest, photos, instructions or the coach's words, and the why. */
@Composable
private fun StepPanel(index: Int, step: WorkoutStep, store: BodyCoachStore, onOpenExercise: ((String) -> Unit)?) {
    val lang = LocalLang.current
    val b = lang.builder
    val c = Gc.colors
    val photos = BuilderText.photoPaths(step)
    val id = step.exerciseId
    Panel(Modifier.testTag(WorkoutPageTags.STEP_PREFIX + (index + 1))) {
        Column(verticalArrangement = Arrangement.spacedBy(Gc.spacing.s8)) {
            val nameModifier = if (id != null && onOpenExercise != null) Modifier.heightIn(min = 44.dp).gcClickable(role = Role.Button) { onOpenExercise(id) }.testTag(WorkoutPageTags.EXERCISE_PREFIX + id) else Modifier
            Row(nameModifier, verticalAlignment = Alignment.CenterVertically) {
                Text(step.name, style = Gc.type.takeaway, color = c.ink, modifier = Modifier.weight(1f, fill = false).semantics { heading() })
                if (id != null && onOpenExercise != null) Text(" ›", style = Gc.type.takeaway, color = c.ink3)
            }
            val dose = BuilderText.dose(step, lang)
            val rest = BuilderText.rest(step, lang)
            // At an accessibility size the rest stands under the dose with no dot: a Text of its own that began with "·" stood at the start of a line (#323 D1).
            if (Gc.a11y.accessibilitySize && rest != null) Column(Modifier.clearAndSetSemantics { contentDescription = "$dose · $rest" }) {
                Text(dose, style = Gc.type.subhead.copy(fontWeight = androidx.compose.ui.text.font.FontWeight(600)), color = c.ink)
                Text(rest, style = Gc.type.subheadRegular, color = c.ink2)
            } else Row {
                Text(dose, style = Gc.type.subhead.copy(fontWeight = androidx.compose.ui.text.font.FontWeight(600)), color = c.ink)
                rest?.let { Text(" · $it", style = Gc.type.subheadRegular, color = c.ink2) }
            }
            if (photos.isNotEmpty()) {
                Row(horizontalArrangement = Arrangement.spacedBy(Gc.spacing.s8)) {
                    photos.forEachIndexed { i, p ->
                        Photo(store, p, lang.body.photoOf(i + 1, photos.size, step.name), Modifier.weight(1f).aspectRatio(3f / 2f).clip(Gc.shapes.control), ContentScale.Fit)
                    }
                }
            }
            val instructions = if (step.library) step.instructions.orEmpty() else emptyList()
            if (instructions.isNotEmpty()) {
                Label(b["workout.how"])
                instructions.forEachIndexed { i, line ->
                    Row {
                        StepNumber(i + 1)
                        Text(line, style = Gc.type.body, color = c.ink)
                    }
                }
            }
            if (!step.library && !step.how.isNullOrBlank()) {
                Label(b["workout.ownStep"])
                Text(step.how.orEmpty(), style = Gc.type.body, color = c.ink)
            }
            if (step.why.isNotBlank()) {
                Label(b["workout.why"])
                Text(step.why, style = Gc.type.body, color = c.ink)
            }
            // Ruling B13: the step loads an open spot; the person decides, the coach offers an alternative.
            BuilderText.loadsSpot(step, lang)?.let { Text(it, style = Gc.type.footnote, color = c.ink, modifier = Modifier.testTag(WorkoutPageTags.LOADS_SPOT_PREFIX + (index + 1))) }
        }
    }
}

@Composable
private fun Label(text: String) {
    Text(text, style = Gc.type.footnote, color = Gc.colors.ink2, modifier = Modifier.padding(top = Gc.spacing.s4).semantics { heading() })
}

/**
 * Gedaan for today's planned workout of this workout: an outline toggle (never ink-filled, D6), "✓ Gedaan" band-filled when done; a tap is
 * the existing status PATCH (DONE, or back to PLANNED). The week re-read shows the saved state; a failed write says so with "Opnieuw".
 */
@Composable
private fun DoneToggle(item: PlannedWorkout, plan: PlanStore) {
    val lang = LocalLang.current
    val c = Gc.colors
    val failed by plan.statusFailed.collectAsState()
    val done = item.status == ItemStatus.DONE
    val base = Modifier.heightIn(min = Gc.spacing.target).widthIn(min = 120.dp).clip(Gc.shapes.control)
    Column {
        Box(
            (if (done) base.background(c.surface2) else base).border(BorderStroke(1.dp, c.edge), Gc.shapes.control)
                .gcClickable(role = Role.Checkbox, shape = Gc.shapes.control) { plan.setStatus(item, if (done) ItemStatus.PLANNED else ItemStatus.DONE) }
                .testTag(WorkoutPageTags.DONE)
                .semantics { contentDescription = lang.builder["workout.done"]; toggleableState = ToggleableState(done) }
                .padding(horizontal = Gc.spacing.s16),
            contentAlignment = Alignment.Center,
        ) { Box(Modifier.clearAndSetSemantics { }) { TickedWord(lang.builder["workout.done"], done, Gc.type.subhead.inShape(), c.ink) } }
        failed[item.id]?.let { again ->
            FailedRetry(lang.v4.notSaved, Modifier.padding(top = 2.dp), polite = false) { flush -> TextAction(lang.v4.retry, { plan.setStatus(item, again) }, style = Gc.type.footnoteStrong, flush = flush) }
        }
    }
}
