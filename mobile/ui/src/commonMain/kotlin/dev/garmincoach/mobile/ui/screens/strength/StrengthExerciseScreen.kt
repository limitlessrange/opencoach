package dev.garmincoach.mobile.ui.screens.strength

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.garmincoach.mobile.api.StrengthExerciseDetail
import dev.garmincoach.mobile.api.StrengthRange
import dev.garmincoach.mobile.api.StrengthSettings
import dev.garmincoach.mobile.format.formatDayShort
import dev.garmincoach.mobile.i18n.strength
import dev.garmincoach.mobile.state.LoadState
import dev.garmincoach.mobile.state.StrengthStore
import dev.garmincoach.mobile.state.message
import dev.garmincoach.mobile.text.StrengthChart
import dev.garmincoach.mobile.text.StrengthSettingsDraft
import dev.garmincoach.mobile.text.StrengthText
import dev.garmincoach.mobile.ui.LocalBottomClearance
import dev.garmincoach.mobile.ui.LocalLang
import dev.garmincoach.mobile.ui.LocalRegular
import dev.garmincoach.mobile.ui.Page
import dev.garmincoach.mobile.ui.components.BackLink
import dev.garmincoach.mobile.ui.components.ErrorState
import dev.garmincoach.mobile.ui.components.Hairline
import dev.garmincoach.mobile.ui.components.KvRow
import dev.garmincoach.mobile.ui.components.LargeTitle
import dev.garmincoach.mobile.ui.components.Panel
import dev.garmincoach.mobile.ui.components.Segmented
import dev.garmincoach.mobile.ui.components.SectionHeader
import dev.garmincoach.mobile.ui.components.SkeletonPanels
import dev.garmincoach.mobile.ui.components.gcClickable
import dev.garmincoach.mobile.ui.theme.Gc
import kotlinx.coroutines.launch
import kotlin.math.min

/**
 * One exercise (ADR 0015 section 6, D24, D26): its open advice, one range control (3 m · 6 m · 1 j), top weight and volume
 * as two small multiples in ink (planned kg dashed on the first), the latest sessions, and the rep-range settings
 * with a sheet to change them. No chart below 3 sessions.
 */
@Composable
fun StrengthExerciseScreen(store: StrengthStore, key: String, onBack: () -> Unit, startEditing: Boolean = false) {
    val lang = LocalLang.current
    val t = lang.strength
    var rangeIndex by rememberSaveable { mutableStateOf(1) }
    val range = StrengthRange.entries[rangeIndex]
    val loader = remember(store, key, range) { store.exercise(key, range) }
    val state by loader.state.collectAsState()
    val overview by store.overview.state.collectAsState()
    var editing by rememberSaveable { mutableStateOf(startEditing) }
    val native = dev.garmincoach.mobile.ui.LocalNativeNav.current
    LaunchedEffect(store) { if (store.overview.state.value is LoadState.Loading) store.overview.reload() }
    // The advice shown here is the live list (a tap removes it at once); the page's own answer is the fallback.
    val liveAdvice = (overview as? LoadState.Data)?.value?.advice?.filter { it.exerciseKey == key }
    (state as? LoadState.Data)?.value?.let { d -> dev.garmincoach.mobile.ui.NativeTitle(StrengthText.label(d, lang)) }
    // Redesign R6 (D52): the rep range is a form page, not a Compose-drawn sheet. Under the SwiftUI shell it is a contextual
    // form sheet (`strength-reprange`); under the Compose chrome the form page replaces this page until it is left.
    if (editing && native == null) {
        RepRangePage(store, key, onBack = { editing = false })
        return
    }
    val openEditor: () -> Unit = { if (native != null) native.navigate("strength-reprange", key) else editing = true }

    Box(Modifier.fillMaxSize()) {
        Page(maxWidth = 760.dp) {
            BackLink("‹ ${t.back}", onBack)
            when (val s = state) {
                is LoadState.Loading -> {
                    LargeTitle(StrengthText.label(key, lang))
                    SkeletonPanels(t.loading, listOf(160, 160, 200))
                }
                is LoadState.Error -> {
                    LargeTitle(StrengthText.label(key, lang))
                    ErrorState(lang.dict.v2.errorTitle, s.error.message(lang), lang.dict.v2.retry, loader::reload, null, null)
                }
                is LoadState.Data -> {
                    val d = s.value
                    LargeTitle(StrengthText.label(d, lang), d.sessions.lastOrNull()?.workoutName)
                    val advice = liveAdvice ?: d.advice
                    if (advice.isNotEmpty()) {
                        Column {
                            SectionHeader(t.adviceHeading)
                            AdviceList(store, advice)
                        }
                    }
                    PinRow(store, d)
                    Box(Modifier.widthIn(max = 248.dp)) {
                        Segmented(t.ranges, rangeIndex, { rangeIndex = it }, minHeight = 26.dp, a11yLabel = t.rangeNames[rangeIndex])
                    }
                    TopCard(d)
                    VolumeCard(d)
                    if (d.sessions.isNotEmpty()) SessionsCard(d)
                    SettingsCard(d.settings, openEditor)
                }
            }
        }
    }
}

/** Test tags of the pin switch row and of the lines under it. */
const val PIN_ROW_TAG = "strength.pin"
const val PIN_LIMIT_TAG = "strength.pin.limit"
const val PIN_FAILED_TAG = "strength.pin.failed"
const val E1RM_EXPLAIN_TAG = "strength.e1rm.explain"

/**
 * "Vastzetten bovenaan Kracht" (ADR 0015 K17, D86): a switch row that saves on tap (D2). A failed write puts the switch back and says
 * "Niet opgeslagen · Opnieuw"; a refused sixth pin (409 PIN_LIMIT) says `pin.limit` under the row and leaves the switch off.
 */
@Composable
private fun PinRow(store: StrengthStore, d: StrengthExerciseDetail) {
    val t = LocalLang.current.strength
    val c = Gc.colors
    val failed by store.pinFailed.collectAsState()
    val limit by store.pinLimit.collectAsState()
    Column(Modifier.testTag(PIN_ROW_TAG)) {
        dev.garmincoach.mobile.ui.components.GcToggleRow(t.pinToggle, d.pinned, { store.setPinned(d.exerciseKey, it) })
        if (d.exerciseKey in limit) Text(t.pinLimit, style = Gc.type.footnote, color = c.ink, modifier = Modifier.padding(bottom = 4.dp).testTag(PIN_LIMIT_TAG))
        if (d.exerciseKey in failed) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.testTag(PIN_FAILED_TAG)) {
                Text("${t.notSaved} · ", style = Gc.type.footnote, color = c.ink)
                TextAction(t.retry, { store.retryPin(d.exerciseKey) }, style = Gc.type.footnoteStrong)
            }
        }
    }
}

@Composable
private fun TopCard(d: StrengthExerciseDetail) {
    val lang = LocalLang.current
    val t = lang.strength
    val c = Gc.colors
    val chart = remember(d) { StrengthText.topChart(d) }
    Panel {
        Text(t.topTitle, style = Gc.type.takeaway, color = c.ink)
        if (chart == null) {
            Text(t.tooFewSessions, style = Gc.type.subheadRegular, color = c.ink2, modifier = Modifier.padding(top = 4.dp))
        } else {
            Text(StrengthText.topTakeaway(chart, lang), style = Gc.type.subheadRegular, color = c.ink2, modifier = Modifier.padding(top = 4.dp))
            val end = t.kg(StrengthText.kg(chart.last, lang))
            Box(Modifier.padding(top = 14.dp).semantics(mergeDescendants = true) {
                contentDescription = t.topA11y(StrengthText.kg(chart.first, lang), StrengthText.kg(chart.last, lang), chart.points.size)
            }) {
                LineChart(chart, end)
            }
            Row(Modifier.fillMaxWidth().padding(top = 6.dp)) {
                Text(rangeCaption(d, lang), style = Gc.type.chart, color = c.ink2, modifier = Modifier.weight(1f))
                if (chart.planned.isNotEmpty()) Text(if (StrengthText.plannedSame(d)) t.plannedSameKey else t.plannedKey, style = Gc.type.chart, color = c.ink2)
            }
        }
    }
}

@Composable
private fun VolumeCard(d: StrengthExerciseDetail) {
    val lang = LocalLang.current
    val t = lang.strength
    val c = Gc.colors
    val chart = remember(d) { StrengthText.volumeChart(d) }
    Panel {
        Text(t.volumeTitle, style = Gc.type.takeaway, color = c.ink)
        if (chart == null) {
            Text(t.tooFewSessions, style = Gc.type.subheadRegular, color = c.ink2, modifier = Modifier.padding(top = 4.dp))
        } else {
            val last = StrengthText.volume(chart.last, lang)
            Text(t.volumeTakeaway(last), style = Gc.type.subheadRegular, color = c.ink2, modifier = Modifier.padding(top = 4.dp))
            Box(Modifier.padding(top = 14.dp).semantics(mergeDescendants = true) { contentDescription = t.volumeA11y(last, chart.points.size) }) {
                BarChart(chart, t.kg(last))
            }
            Text(rangeCaption(d, lang), style = Gc.type.chart, color = c.ink2, modifier = Modifier.padding(top = 6.dp))
        }
    }
}

private fun rangeCaption(d: StrengthExerciseDetail, lang: dev.garmincoach.mobile.i18n.Lang) = "${formatDayShort(d.from, lang)} – ${formatDayShort(d.to, lang)}"

/** Top weight: a 2 pt ink line, "now" as a ringed dot, the planned weight dashed; y = union(data, planned) ± 12 %. */
@Composable
private fun LineChart(chart: StrengthChart, endLabel: String) {
    val c = Gc.colors
    val all = chart.points.map { it.value } + chart.planned.map { it.value }
    val rawLo = all.min()
    val rawHi = all.max()
    val pad = ((rawHi - rawLo).takeIf { it > 0 } ?: 1.0) * 0.12
    val lo = rawLo - pad
    val hi = rawHi + pad
    val height = 96.dp
    // The end label sits ON the last value (v4 section 6 rule 9), not mid-height.
    val endY = height * (1 - (chart.last - lo) / (hi - lo)).toFloat()
    Box(Modifier.fillMaxWidth().height(height)) {
        Canvas(Modifier.fillMaxWidth().height(height)) {
            val gutter = 46.dp.toPx()
            val plotW = size.width - gutter
            fun y(v: Double) = (size.height * (1 - (v - lo) / (hi - lo))).toFloat()
            fun x(p: Double) = (p * plotW).toFloat()
            if (chart.planned.size >= 2) {
                val planned = Path()
                chart.planned.forEachIndexed { i, p -> if (i == 0) planned.moveTo(x(p.x), y(p.value)) else planned.lineTo(x(p.x), y(p.value)) }
                drawPath(planned, c.ink2, style = Stroke(1.5.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(5.dp.toPx(), 4.dp.toPx()))))
            }
            val path = Path()
            chart.points.forEachIndexed { i, p -> if (i == 0) path.moveTo(x(p.x), y(p.value)) else path.lineTo(x(p.x), y(p.value)) }
            drawPath(path, c.ink, style = Stroke(2.dp.toPx(), cap = StrokeCap.Round))
            chart.points.dropLast(1).forEach { p -> drawCircle(c.ink, 2.5.dp.toPx(), Offset(x(p.x), y(p.value))) }
            chart.points.lastOrNull()?.let { p ->
                drawCircle(c.surface, 7.dp.toPx(), Offset(x(p.x), y(p.value)))
                drawCircle(c.ink, 5.dp.toPx(), Offset(x(p.x), y(p.value)))
            }
        }
        Text(endLabel, style = Gc.type.footnoteStrong, color = c.ink, modifier = Modifier.align(Alignment.TopEnd).offset(y = (endY - 9.dp).coerceIn(0.dp, height - 18.dp)))
    }
}

/** Volume: ink bars (≤ 8 pt on phone, ≤ 14 pt wide, gap ≥ bar) from 0, the baseline in `edge`, the end labelled. */
@Composable
private fun BarChart(chart: StrengthChart, endLabel: String) {
    val c = Gc.colors
    val regular = LocalRegular.current
    val max = (chart.points.maxOf { it.value }).coerceAtLeast(1.0) * 1.12
    val height = 72.dp
    val endY = height * (1 - chart.last / max).toFloat()
    Box(Modifier.fillMaxWidth().height(height)) {
        Canvas(Modifier.fillMaxWidth().height(height)) {
            val gutter = 46.dp.toPx()
            val plotW = size.width - gutter
            // Ink budget (v4 section 6 rule 2): bar <= 8 / 14 pt AND gap >= bar between the two closest sessions.
            val closest = chart.points.zipWithNext { a, b -> ((b.x - a.x) * plotW).toFloat() }.minOrNull() ?: plotW
            val bw = maxOf(2.dp.toPx(), min((if (regular) 14.dp else 8.dp).toPx(), min(plotW / (chart.points.size * 2f), closest / 2f)))
            drawLine(c.edge, Offset(0f, size.height - 0.5f), Offset(plotW, size.height - 0.5f), 1.dp.toPx())
            chart.points.forEach { p ->
                val h = (size.height * p.value / max).toFloat()
                val x = (p.x * (plotW - bw)).toFloat()
                drawRect(c.ink, Offset(x, size.height - h), Size(bw, h))
            }
        }
        Text(endLabel, style = Gc.type.footnoteStrong, color = c.ink, modifier = Modifier.align(Alignment.TopEnd).offset(y = (endY - 9.dp).coerceIn(0.dp, height - 18.dp)))
    }
}

/** The latest sessions (newest first): date, weight, reps per set; "doel gehaald" in words, not colour. */
@Composable
private fun SessionsCard(d: StrengthExerciseDetail) {
    val lang = LocalLang.current
    val t = lang.strength
    val c = Gc.colors
    Column {
        SectionHeader(t.sessionsHeading)
        // K17: one line under the heading says what "geschat max" is; only where a session has an estimate (a bodyweight exercise has none).
        // R4: only a SHOWN session (the takeLast(5) drawn below) counts.
        if (d.sessions.takeLast(5).any { it.e1rmKg != null }) Text(t.e1rmExplain, style = Gc.type.footnote, color = c.ink2, modifier = Modifier.padding(bottom = 8.dp).testTag(E1RM_EXPLAIN_TAG))
        Panel(padding = false) {
            d.sessions.takeLast(5).reversed().forEachIndexed { i, s ->
                if (i > 0) Hairline(Modifier.padding(start = Gc.spacing.s16))
                val line = t.sessionRow(formatDayShort(s.date, lang), StrengthText.kg(s.topKg, lang), s.repsPerSet)
                Column(
                    Modifier.fillMaxWidth().heightIn(min = 52.dp).semantics(mergeDescendants = true) { }.padding(horizontal = Gc.spacing.s16, vertical = 10.dp),
                    verticalArrangement = Arrangement.Center,
                ) {
                    // K17: " · geschat max 92 kg" on a session with an estimate (a non-breaking space keeps the dot off a line start; one line each at AX).
                    val estimate = StrengthText.e1rm(s.e1rmKg, lang)
                    if (estimate != null && Gc.a11y.accessibilitySize) {
                        Text(line, style = Gc.type.subheadRegular, color = c.ink)
                        Text(estimate, style = Gc.type.footnote, color = c.ink2)
                    } else Text(if (estimate == null) line else "$line${Char(0xA0)}· $estimate", style = Gc.type.subheadRegular, color = c.ink)
                    if (s.targetReached) Text(t.reachedMark, style = Gc.type.footnote, color = c.ink2)
                }
            }
        }
    }
}

@Composable
private fun SettingsCard(s: StrengthSettings, onEdit: () -> Unit) {
    val lang = LocalLang.current
    val t = lang.strength
    Column {
        SectionHeader(t.settingsHeading)
        Panel {
            KvRow(t.repsLabel, t.repRange(s.repLow, s.repHigh))
            KvRow(t.setsLabel, s.sets.toString())
            KvRow(t.stepLabel, t.kg(StrengthText.kg(s.stepKg, lang)))
            t.source[s.source]?.let { Text(it, style = Gc.type.footnote, color = Gc.colors.ink2, modifier = Modifier.padding(top = 2.dp)) }
            Hairline(Modifier.padding(top = Gc.spacing.s8))
            dev.garmincoach.mobile.ui.components.GcButton(t.edit, onEdit, chevron = true)
        }
    }
}

/**
 * The rep range as a form (redesign R6, D52): Opslaan is the PUT and is enabled once something changed; nothing is a secret.
 * The page registers it with the shell's bar like every settings form (`FormRegistry`), so the native sheet's Annuleren asks
 * before dropping edits and Opslaan saves.
 */
internal class RepRangeForm(
    scope: kotlinx.coroutines.CoroutineScope,
    private val store: StrengthStore,
    private val key: String,
    private val current: StrengthSettings,
) : dev.garmincoach.mobile.state.BaseForm(scope) {
    private val _draft = kotlinx.coroutines.flow.MutableStateFlow(StrengthSettingsDraft.of(current))
    val draft: kotlinx.coroutines.flow.StateFlow<StrengthSettingsDraft> = _draft

    init {
        publish(canSave = false, dirty = false)
    }

    fun set(next: StrengthSettingsDraft) {
        _draft.value = next
        val changed = !next.sameAs(current)
        publish(canSave = changed, dirty = changed)
    }

    override suspend fun attempt(): dev.garmincoach.mobile.state.FormOutcome =
        if (store.saveSettings(key, _draft.value.input())) dev.garmincoach.mobile.state.FormOutcome.SAVED
        else {
            fail(dev.garmincoach.mobile.state.FormError(dev.garmincoach.mobile.state.Slot.TOP, dev.garmincoach.mobile.state.Msg.NOT_SAVED))
            dev.garmincoach.mobile.state.FormOutcome.STAY
        }

    override fun clearSecrets() = Unit
}

/**
 * `strength-reprange:<key>`: the rep range as a form page (redesign R6; it was a Compose-drawn bottom sheet). Under the SwiftUI
 * shell it is the root of a contextual form sheet (Annuleren · Instellingen · Opslaan in the native bar); under the Compose
 * chrome [dev.garmincoach.mobile.ui.screens.settings.FormPage] draws the same bar. Four steppers inside the ADR bounds (a
 * control that cannot move is hidden, not greyed), and the reset (DELETE) last.
 */
@Composable
fun RepRangePage(store: StrengthStore, key: String, onBack: () -> Unit) {
    val loader = remember(store, key) { store.exercise(key, StrengthRange.entries[1]) }
    val state by loader.state.collectAsState()
    val current = (state as? LoadState.Data)?.value?.settings ?: run {
        if (state is LoadState.Error) {
            val lang = LocalLang.current
            Page { ErrorState(lang.dict.v2.errorTitle, (state as LoadState.Error).error.message(lang), lang.dict.v2.retry, loader::reload, null, null) }
        } else Page { SkeletonPanels(LocalLang.current.strength.loading, listOf(200)) }
        return
    }
    RepRangeContent(store, key, current, onBack)
}

@Composable
private fun RepRangeContent(store: StrengthStore, key: String, current: StrengthSettings, onBack: () -> Unit) {
    val lang = LocalLang.current
    val t = lang.strength
    val scope = rememberCoroutineScope()
    val form = remember(store, key, current) { RepRangeForm(scope, store, key, current) }
    val draft by form.draft.collectAsState()
    val busy by store.settingsAction.busy.collectAsState()
    dev.garmincoach.mobile.ui.screens.settings.FormPage(t.sheetTitle, form, onBack) {
        Panel {
            Stepper(t.repLowLabel, draft.repLow.toString(), draft.canRepLowDown, draft.canRepLowUp, { form.set(draft.repLowDown()) }, { form.set(draft.repLowUp()) })
            Stepper(t.repHighLabel, draft.repHigh.toString(), draft.canRepHighDown, draft.canRepHighUp, { form.set(draft.repHighDown()) }, { form.set(draft.repHighUp()) })
            Stepper(t.setsLabel, draft.sets.toString(), draft.canSetsDown, draft.canSetsUp, { form.set(draft.setsDown()) }, { form.set(draft.setsUp()) })
            Stepper(t.stepLabel, t.kg(StrengthText.kg(draft.stepKg, lang)), draft.canStepDown, draft.canStepUp, { form.set(draft.stepDown()) }, { form.set(draft.stepUp()) })
        }
        if (current.source == dev.garmincoach.mobile.api.SettingsSource.SAVED) {
            dev.garmincoach.mobile.ui.components.SetApartAction(t.reset, t.resetNote, { if (!busy) scope.launch { if (store.resetSettings(key)) onBack() } })
        }
    }
}

/** A label, − value + with 44 pt buttons; a button that cannot move leaves its space empty. */
@Composable
private fun Stepper(label: String, value: String, canDown: Boolean, canUp: Boolean, onDown: () -> Unit, onUp: () -> Unit) {
    val lang = LocalLang.current
    val t = lang.strength
    val c = Gc.colors
    Row(Modifier.fillMaxWidth().heightIn(min = 52.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = Gc.type.subheadRegular, color = c.ink, modifier = Modifier.weight(1f))
        StepButton("−", t.less(label), canDown, onDown)
        Text(value, style = Gc.type.subhead, color = c.ink, textAlign = androidx.compose.ui.text.style.TextAlign.Center, modifier = Modifier.widthIn(min = 72.dp).padding(horizontal = Gc.spacing.s8))
        StepButton("+", t.more(label), canUp, onUp)
    }
}

@Composable
private fun StepButton(glyph: String, description: String, enabled: Boolean, onClick: () -> Unit) {
    if (!enabled) {
        Box(Modifier.size(Gc.spacing.target))
        return
    }
    Box(
        Modifier.size(Gc.spacing.target).clip(Gc.shapes.control).background(Gc.colors.surface2).gcClickable(role = Role.Button, onClick = onClick)
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) { Text(glyph, style = Gc.type.takeaway, color = Gc.colors.ink) }
}
