package dev.opencoach.mobile.ui.screens.plan

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import dev.opencoach.mobile.ui.components.Hairline
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import dev.opencoach.mobile.ui.components.DisclosureArrow
import dev.opencoach.mobile.ui.components.Text
import dev.opencoach.mobile.ui.components.dotsBound
import dev.opencoach.mobile.ui.components.gcIconSize
import dev.opencoach.mobile.ui.screens.today.tickTop
import dev.opencoach.mobile.ui.icons.GcIcons
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import dev.opencoach.mobile.ui.i18n.redesign
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import dev.opencoach.mobile.ui.screens.food.StackedParts
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import dev.opencoach.mobile.api.ItemStatus
import dev.opencoach.mobile.api.GarminMode
import dev.opencoach.mobile.api.PlanDay
import dev.opencoach.mobile.api.PlannedKind
import dev.opencoach.mobile.i18n.noGarmin
import dev.opencoach.mobile.state.ManualStore
import dev.opencoach.mobile.state.ManualWorkoutDraft
import dev.opencoach.mobile.text.NoGarminText
import dev.opencoach.mobile.ui.LocalNoGarmin
import dev.opencoach.mobile.api.PlannedWorkout
import dev.opencoach.mobile.api.Proposal
import dev.opencoach.mobile.api.ProposalWorkout
import androidx.compose.ui.platform.testTag
import dev.opencoach.mobile.i18n.builder
import dev.opencoach.mobile.i18n.plan
import dev.opencoach.mobile.i18n.v4
import dev.opencoach.mobile.state.PlanStore
import dev.opencoach.mobile.state.ProposalResult
import dev.opencoach.mobile.text.FoodText
import dev.opencoach.mobile.text.PlanSign
import dev.opencoach.mobile.text.PlanText
import dev.opencoach.mobile.text.StatusText
import dev.opencoach.mobile.text.TodayLine
import dev.opencoach.mobile.ui.components.SeverityMark
import dev.opencoach.mobile.ui.components.toSeverity
import dev.opencoach.mobile.ui.LocalLang
import dev.opencoach.mobile.ui.components.ActionKind
import dev.opencoach.mobile.ui.components.GcButton
import dev.opencoach.mobile.ui.components.GcButtonRow
import dev.opencoach.mobile.ui.components.ResultLine
import dev.opencoach.mobile.ui.components.MiniStair
import dev.opencoach.mobile.ui.components.Track
import dev.opencoach.mobile.ui.components.gcClickable
import dev.opencoach.mobile.ui.components.probeLayout
import dev.opencoach.mobile.ui.components.spokenOnce
import dev.opencoach.mobile.ui.theme.Gc
import dev.opencoach.mobile.ui.theme.TextStyleKey

// Week, Vandaag and the chat share these parts (docs/design/v4/week-coach.md): the day strip (section 3), the workout
// row (section 4) and the proposal card (section 6). No colour beyond the ink ramp; every word comes from PlanText.

// ---- Day strip (section 3) ----

/**
 * One strip per day on the shared time domain [hours]: busy = `band-bg` with a 1 pt `edge-bg` outline on top and sides,
 * a workout = ink, the baseline 1 pt `edge-bg`, today a dashed ink "now" tick. Never a title or a label inside a block.
 */
@Composable
internal fun DayStrip(day: PlanDay, hours: Pair<Int, Int>, nowMinute: Int?, modifier: Modifier = Modifier) {
    val c = Gc.colors
    Canvas(modifier.fillMaxWidth().height(22.dp).clearAndSetSemantics { }) {
        val top = 4.dp.toPx()
        val h = 14.dp.toPx()
        val from = hours.first * 60f
        val span = (hours.second - hours.first) * 60f
        fun x(minute: Int) = ((minute - from) / span).coerceIn(0f, 1f) * size.width
        val line = 1.dp.toPx()
        fun block(start: Float, end: Float, fill: androidx.compose.ui.graphics.Color, outline: androidx.compose.ui.graphics.Color?) {
            val w = (end - start).coerceAtLeast(2.dp.toPx())
            drawRect(fill, Offset(start, top), Size(w, h))
            if (outline != null) {
                drawLine(outline, Offset(start, top + line / 2), Offset(start + w, top + line / 2), line)
                drawLine(outline, Offset(start + line / 2, top), Offset(start + line / 2, top + h), line)
                drawLine(outline, Offset(start + w - line / 2, top), Offset(start + w - line / 2, top + h), line)
            }
        }
        if (day.allDayBusy) block(0f, size.width, c.surface2, c.edge)
        day.busy.forEach { b ->
            val s = PlanText.toMinutes(b.start)
            val e = PlanText.toMinutes(b.end)
            if (s != null && e != null) block(x(s), x(e), c.surface2, c.edge)
        }
        day.workouts.forEach { w ->
            val s = PlanText.toMinutes(w.start)
            if (s != null) block(x(s), x(s + w.minutes), c.ink, null)
        }
        drawLine(c.edge, Offset(0f, top + h - line / 2), Offset(size.width, top + h - line / 2), line)
        if (nowMinute != null && nowMinute * 1f in from..(from + span)) {
            val nx = x(nowMinute)
            drawLine(c.ink, Offset(nx, 0f), Offset(nx, top + h + 4.dp.toPx()), 1.5.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(), 2.dp.toPx())))
        }
    }
}

/** The height of the hours above Week's first strip: 16 at the default text size, else their own [line] plus 4, never less than 16. */
internal fun stripAxisHeight(line: androidx.compose.ui.unit.Dp, larger: Boolean): androidx.compose.ui.unit.Dp =
    if (larger) maxOf(16.dp, line + 4.dp) else 16.dp

/** The hour captions above the first strip ("06 12 18 22"), printed once; [hours] is the strip domain. */
@Composable
internal fun StripAxis(hours: Pair<Int, Int>, modifier: Modifier = Modifier) {
    val span = (hours.second - hours.first).toFloat()
    val marks = (hours.first..hours.second).filter { (it - hours.first) % 6 == 0 || it == hours.second }.distinct()
    // The hours have their own line plus 4 as soon as the text is larger than the default, never less than 16 (exactly 16 at the default).
    val line = with(androidx.compose.ui.platform.LocalDensity.current) { Gc.type.chart.lineHeight.toDp() }
    val height = stripAxisHeight(line, larger = Gc.a11y.scale(TextStyleKey.Caption2) > 1f)
    androidx.compose.foundation.layout.BoxWithConstraints(modifier.fillMaxWidth().height(height).clearAndSetSemantics { }) {
        marks.forEach { hour ->
            val x = (maxWidth * ((hour - hours.first) / span) - 8.dp).coerceIn(0.dp, maxWidth - 16.dp)
            Text(hour.toString().padStart(2, '0'), style = Gc.type.chart, color = Gc.colors.ink3, modifier = Modifier.offset(x = x))
        }
    }
}

// ---- Workout row (section 4) ----

/** Test tag of the link a planned workout with a `workoutId` shows to its page. */
const val WORKOUT_LINK_TAG = "plan.workoutLink"

/** Test tag of the sport chip of a planned workout on Today. */
const val PLAN_CHIP_TAG = "plan.chip"

/** The stair at text size and the intensity word first: "▁▃▅█ Zwaar · 90 min · vaste training". */
@Composable
internal fun IntensityLine(w: PlannedWorkout, modifier: Modifier = Modifier, passed: Boolean = false) {
    val lang = LocalLang.current
    val word = PlanText.intensity(w.intensity, lang)
    val line = PlanText.workoutLine(w, lang, passed)
    Row(modifier, verticalAlignment = Alignment.Top) {
        // v5 §5: the mini stair's filled steps are `load` (its outline stays `edge`); the word is ink, so a lime data word
        // never reads as a link beside accent-text links (and matches the web Week word).
        Box(Modifier.padding(top = stairTop(Gc.type.subheadRegular), end = 4.dp)) { MiniStair(PlanText.step(w.intensity), fill = Gc.colors.load) }
        val strong = SpanStyle(fontWeight = FontWeight(600), color = Gc.colors.ink)
        // A-S4: 4 pt of start padding instead of a typed space (a space is a different width at every text size).
        val m = Modifier.weight(1f).padding(start = 4.dp)
        if (Gc.a11y.accessibilitySize) StackedParts(
            StatusText.parts(line).mapIndexed { i, part -> AnnotatedString(part, if (i == 0) strong else SpanStyle()) },
            spoken = line, name = "intensity", style = Gc.type.subheadRegular, color = Gc.colors.ink2, modifier = m,
        ) else Text(
            buildAnnotatedString {
                withStyle(strong) { append(word) }
                append(dotsBound(PlanText.nb(line.removePrefix(word)))) // no line starts with the dot (#312)
            },
            style = Gc.type.subheadRegular,
            color = Gc.colors.ink2,
            modifier = m,
        )
    }
}

/**
 * What you are going to do: the name of a planned training, the sign under it and the new line of a proposal. `subhead` at weight 600 (heavier than the
 * role's 560, on purpose); one weight for the seven places that say what is planned, so they cannot drift apart.
 */
@Composable
internal fun planTitleStyle(): androidx.compose.ui.text.TextStyle = Gc.type.subhead.copy(fontWeight = FontWeight(600))

/** The top of the mini stair beside a first line in [style]: 4 at the usual size, else level with that line's middle ([tickTop]). */
@Composable
internal fun stairTop(style: androidx.compose.ui.text.TextStyle): androidx.compose.ui.unit.Dp {
    val height = gcIconSize(12.dp)
    return if (height == 12.dp) 4.dp else tickTop(style, height)
}

/**
 * True when the widest word of [title] does not fit beside the sport chip and the arrow in [width] (320 pt at the largest text: "Basket-/bal").
 * Then the chip stands above the text (#283); never below the accessibility sizes.
 */
@Composable
private fun chipAbove(title: String, width: androidx.compose.ui.unit.Dp): Boolean = chipAboveList(listOf(title), emptyList(), width)

/**
 * One choice for the WHOLE list of "Gepland" (design review S17): the chip stands above the text in every row as soon as the widest word of any title
 * ([titles], in the title's style) or of any load line ([lines], "Zwaar · 90 min · vaste training") does not fit beside the chip and the arrow in
 * [width]. Else one row had its chip beside its title and the next above it.
 */
@Composable
internal fun chipAboveList(titles: List<String>, lines: List<String>, width: androidx.compose.ui.unit.Dp): Boolean {
    if (!Gc.a11y.accessibilitySize) return false
    val measurer = androidx.compose.ui.text.rememberTextMeasurer()
    val density = androidx.compose.ui.platform.LocalDensity.current
    val style = planTitleStyle()
    val lineStyle = Gc.type.subheadRegular
    val word = remember(titles, lines, style, lineStyle, density) {
        fun widest(texts: List<String>, s: androidx.compose.ui.text.TextStyle) = texts.flatMap { it.split(' ', Char(0xA0)) }.filter { it.isNotEmpty() }.maxOfOrNull { with(density) { measurer.measure(it, s, softWrap = false).size.width.toDp() } } ?: 0.dp
        maxOf(widest(titles, style), widest(lines, lineStyle))
    }
    // The 44 chip with its 12 and the arrow with its 8 stand beside the words.
    return word > width - 64.dp - gcIconSize(18.dp)
}

/**
 * The start of the title column beside the time: 52, or a time and 8 where that is wider (at the largest usual size "19:30" ran into the title). At
 * an accessibility size the time stands above the title and everything starts at the left edge.
 */
@Composable
internal fun titleColumn(): androidx.compose.ui.unit.Dp {
    if (Gc.a11y.accessibilitySize) return 0.dp
    val measurer = androidx.compose.ui.text.rememberTextMeasurer()
    val density = androidx.compose.ui.platform.LocalDensity.current
    val num = Gc.type.num
    return remember(num, density) { maxOf(52.dp, with(density) { measurer.measure("00:00", num, softWrap = false).size.width.toDp() } + 8.dp) }
}

/** A line of the proposal card: at an accessibility size its parts under each other, else one text in which no line starts with the dot (#312). */
@Composable
private fun ProposalLine(line: String, name: String, style: androidx.compose.ui.text.TextStyle, color: androidx.compose.ui.graphics.Color, modifier: Modifier = Modifier) {
    if (Gc.a11y.accessibilitySize && " · " in line) StackedParts(StatusText.parts(line).map { AnnotatedString(it) }, line, name, style, color, modifier)
    else Text(dotsBound(line), style = style, color = color, modifier = modifier, onTextLayout = probeLayout(name))
}

/**
 * The third line of a Vandaag plan row (ADR 0014 S29, v5 §13.2): "Zwaarder dan je advies" with the small stair filled to today's
 * step, or "Liever niet: je onderrug" with that spot's severity mark. `ink` mark on the same left edge and of the same width as the
 * stair above; no hue, no target of its own (the row's one label carries it, see [WorkoutRow]).
 */
@Composable
private fun PlanSignLine(sign: PlanSign, lang: dev.opencoach.mobile.i18n.Lang) {
    // A-S4: 3 pt of air above (the lines stood 16 pt apart, one lump with the stair above), the same size as the line above it (§13.2) at
    // weight 600, and the same left edge for its words as the line above has (4 + 4 pt where that one has 4 beside its 4 pt gap).
    Row(Modifier.testTag(PLAN_SIGN_TAG).padding(top = 3.dp), verticalAlignment = Alignment.Top) {
        Box(Modifier.width(gcIconSize(22.dp)).padding(top = stairTop(planTitleStyle())), contentAlignment = Alignment.CenterStart) {
            when (sign) {
                is PlanSign.Harder -> MiniStair(sign.step)
                is PlanSign.BetterNot -> sign.severity.toSeverity()?.let { SeverityMark(it) }
            }
        }
        Text(
            TodayLine.signText(sign, lang),
            style = planTitleStyle(), color = Gc.colors.ink,
            modifier = Modifier.weight(1f).padding(start = 8.dp),
        )
    }
}

/** Test tag of the sign line under a Vandaag plan row. */
const val PLAN_SIGN_TAG = "plan.sign"

/**
 * One workout: line 1 + 2 are one button (the disclosure), the expanded block is its sibling so the links and the track
 * are never nested in a target. [why] is the server's text for a MODEL plan and null for a FALLBACK one (R5).
 */
@Composable
internal fun WorkoutRow(
    w: PlannedWorkout,
    expanded: Boolean,
    onToggle: () -> Unit,
    why: String?,
    track: Boolean,
    plan: PlanStore,
    onOpenStrength: () -> Unit,
    onOpenWorkout: (Long) -> Unit,
    modifier: Modifier = Modifier,
    /** ADR 0026 section 4: a planned workout of the person's own (`workoutId`) opens its page from the row; the rule is the web's TodayPlan. */
    onOpenTemplate: (Long) -> Unit = {},
    /** R18, R20.1: in a FALLBACK plan only a fixed session keeps its title; the others show their kind word. */
    fallbackPlan: Boolean = false,
    /** The track's options ([PlanText.statusOptions]); without Gedaan for an occurrence item on a future day. */
    trackOptions: List<ItemStatus> = listOf(ItemStatus.PLANNED, ItemStatus.DONE, ItemStatus.SKIPPED),
    /** F22: the row sits on a day that is over, so its fuel block (food around the session) is left out. */
    pastDay: Boolean = false,
    /** v5 §5: the Gepland row on Today leads with a 44 x 44 `load-tint` sport chip (the week page keeps the time column). */
    chip: Boolean = false,
    /** The day the row sits on (ISO); the workout sheet of "Gedaan" without a Garmin opens on it. Null = today. */
    date: String? = null,
    /** ADR 0021 R44.7 (B11): the days "Verplaats naar…" offers; empty = the row is not movable and the action is absent. */
    moveTargets: List<PlanText.MoveTarget> = emptyList(),
    /** S29: only Vandaag passes it; the sign is the last part of the row's one spoken label. The Week page leaves it null. */
    sign: PlanSign? = null,
    /** ADR 0048 R32: only Vandaag passes it ([PlanText.sessionPassed] with the plan store's clock); the line and the spoken label say "tijd voorbij". */
    passed: Boolean = false,
    /** The list's one choice for the chip's place ([chipAboveList], S17); null = this row decides for itself (a list of one). */
    chipAboveAll: Boolean? = null,
    below: @Composable () -> Unit = {},
) {
    val lang = LocalLang.current
    val c = Gc.colors
    val pl = lang.plan
    Column(modifier.fillMaxWidth()) {
        BoxWithConstraints(Modifier.fillMaxWidth()) { val width = maxWidth; Row(
            Modifier.fillMaxWidth().heightIn(min = 44.dp).gcClickable(role = Role.Button, onClick = onToggle)
                // One label for the row: the children (time, title, stair line, chevron) are not read again (A11).
                .clearAndSetSemantics {
                    contentDescription = PlanText.workoutSpoken(w, lang, fallbackPlan, passed) + (sign?.let { ". " + TodayLine.signText(it, lang) } ?: "")
                    role = Role.Button
                    stateDescription = lang.redesign[if (expanded) "disclosure.expanded" else "disclosure.collapsed"]
                },
            verticalAlignment = Alignment.Top,
        ) {
            // At an accessibility size the time sits above the title: a 52 pt column broke "19:30" into pieces.
            val ax = Gc.a11y.accessibilitySize
            val title = PlanText.workoutTitle(w, lang, fallbackPlan)
            val above = chip && (chipAboveAll ?: chipAbove(title, width))
            val arrow: @Composable () -> Unit = {
                val size = gcIconSize(18.dp)
                // Level with the first line; on the chip's row its middle is the row's.
                DisclosureArrow(expanded, Modifier.padding(start = 8.dp, top = if (above) 0.dp else tickTop(planTitleStyle(), size) + if (chip) 2.dp else 0.dp))
            }
            if (chip) {
                // v5 §5 "Planned training": a 44 x 44 `load-tint` chip with the sport glyph in `load`; the time sits before the title.
                val sport: @Composable () -> Unit = {
                    Box(Modifier.size(44.dp).clip(RoundedCornerShape(14.dp)).background(c.loadTint).testTag(PLAN_CHIP_TAG), contentAlignment = Alignment.Center) {
                        Icon(
                            if (PlanText.chipGlyph(w.kind) == PlanText.ChipGlyph.BASKETBALL) GcIcons.Sport else GcIcons.Workouts,
                            contentDescription = null, tint = c.load, modifier = Modifier.size(gcIconSize(24.dp)),
                        )
                    }
                }
                if (!above) {
                    sport()
                    Spacer(Modifier.width(12.dp))
                }
                Column(Modifier.weight(1f).padding(top = 2.dp)) {
                    // The arrow stands on the chip's row then, so the words have the whole width.
                    if (above) Row(Modifier.fillMaxWidth().padding(bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        sport()
                        Spacer(Modifier.weight(1f))
                        arrow()
                    }
                    Text(
                        buildAnnotatedString {
                            withStyle(Gc.type.num.toSpanStyle()) { append(w.start) }
                            append(" ")
                            append(title)
                        },
                        style = planTitleStyle(), color = c.ink, onTextLayout = probeLayout("title:$title"),
                    )
                    IntensityLine(w, passed = passed)
                    if (sign != null) PlanSignLine(sign, lang)
                }
            } else {
                if (!ax) Text(w.start, style = Gc.type.num, color = c.ink, modifier = Modifier.width(titleColumn()).padding(top = 1.dp), onTextLayout = probeLayout("time:${w.start}"))
                Column(Modifier.weight(1f)) {
                    if (ax) Text(w.start, style = Gc.type.num, color = c.ink)
                    Text(title, style = planTitleStyle(), color = c.ink, onTextLayout = probeLayout("title:$title"))
                    IntensityLine(w, passed = passed)
                    if (sign != null) PlanSignLine(sign, lang)
                }
            }
            if (!above) arrow()
        } }
        // ADR 0026 section 4: the person's own workout opens its page from the row, expanded or not (the web's row is a link to it).
        w.workoutId?.let { wid ->
            Box(Modifier.padding(start = titleColumn())) { GcButton(lang.builder["workout.title"], { onOpenTemplate(wid) }, Modifier.testTag(WORKOUT_LINK_TAG), chevron = true, spoken = "${lang.builder["workout.title"]}: ${PlanText.workoutTitle(w, lang, fallbackPlan)}") }
        }
        if (expanded) {
            Column(Modifier.padding(start = titleColumn(), bottom = 6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (!why.isNullOrBlank()) Text(why, style = Gc.type.subheadRegular, color = c.ink2)
                PlanText.adjustedLine(w.adjustedBy, lang)?.let { Text(it, style = Gc.type.footnote, color = c.ink3) }
                // ADR 0022 F22 (D76): food around a long session, after the adjusted line; never on a skipped item or a past day.
                FoodText.fuelBlock(w, pastDay, lang)?.let { FuelBlockView(it) }
                // R19: the links as plain chevron buttons (44 pt, one Button node each).
                if (w.kind == dev.opencoach.mobile.api.PlannedKind.STRENGTH) GcButton(pl["workout.kracht"], onOpenStrength, chevron = true)
                if (w.status == ItemStatus.DONE && w.activityId != null) GcButton(pl["workout.activity"], { onOpenWorkout(w.activityId ?: 0L) }, chevron = true)
                if (moveTargets.isNotEmpty()) MoveAction(w, moveTargets, plan, fallbackPlan)
            }
            // The track keeps its full width (max 360): "Overgeslagen" must not break inside the word.
            if (track) Box(Modifier.padding(bottom = 6.dp)) { StatusTrack(w, plan, trackOptions, date, fallbackPlan) }
        }
        below()
    }
}

/** Test tags of the move action (B11): the text button, the day list and one day row (`plan.move.day.<date>`). */
const val MOVE_ACTION_TAG = "plan.move"
const val MOVE_LIST_TAG = "plan.move.list"
const val MOVE_DAY_TAG = "plan.move.day."
const val MOVE_ERROR_TAG = "plan.move.error"

/**
 * "Verplaats naar…" (ADR 0021 R44.7, D85): a text button in the expanded block; a tap opens the day list titled "Naar welke dag?" right
 * under it (no new words, so no Annuleren: the same button closes it). A day row posts the move; 200 closes the list and the card appears;
 * 422 keeps the list with `error.MOVE_NOT_VALID` under it; a write that did not arrive says "Niet opgeslagen".
 */
@Composable
private fun MoveAction(w: PlannedWorkout, targets: List<PlanText.MoveTarget>, plan: PlanStore, fallbackPlan: Boolean) {
    val lang = LocalLang.current
    val c = Gc.colors
    val pl = lang.plan
    var open by remember(w.id) { mutableStateOf(false) }
    val error by plan.moveError.collectAsState()
    val moving by plan.moving.collectAsState()
    val busy = moving == w.id
    GcButton(
        pl["item.move"], { plan.clearMoveError(); open = !open }, Modifier.testTag(MOVE_ACTION_TAG),
        spoken = PlanText.fill(pl["item.moveSpoken"], mapOf("name" to PlanText.workoutTitle(w, lang, fallbackPlan))),
        expanded = open,
    )
    if (open) Column(Modifier.fillMaxWidth().testTag(MOVE_LIST_TAG)) {
        Text(pl["move.title"], style = Gc.type.subhead.copy(fontWeight = FontWeight(600)), color = c.ink, modifier = Modifier.padding(top = 4.dp, bottom = 4.dp).semantics { heading() })
        targets.forEachIndexed { i, t ->
            if (i > 0) Hairline()
            Row(
                Modifier.fillMaxWidth().heightIn(min = 44.dp).testTag(MOVE_DAY_TAG + t.date)
                    .gcClickable(role = Role.Button, enabled = !busy) { plan.move(w.id, t.date) { open = false } }
                    .spokenOnce(t.spoken),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                // R3: the row is a label (subhead 600); a relative word carries its date after it, as the web's moveRow.
                val color = if (busy) c.ink3 else c.ink
                Text(
                    buildAnnotatedString {
                        append(t.label)
                        if (t.sub != null) withStyle(SpanStyle(fontWeight = FontWeight.Normal, color = if (busy) c.ink3 else c.ink2)) { append(" · ${t.sub}") }
                    },
                    style = Gc.type.subhead.copy(fontWeight = FontWeight(600)), color = color,
                )
            }
        }
        val e = error?.takeIf { it.first == w.id }?.second
        if (e != null) {
            val line = if (e == dev.opencoach.mobile.state.MoveOutcome.REFUSED) pl["error.MOVE_NOT_VALID"] else lang.v4.notSaved
            Text(line, style = Gc.type.subheadRegular, color = c.ink, modifier = Modifier.padding(top = 4.dp).testTag(MOVE_ERROR_TAG).semantics { liveRegion = LiveRegionMode.Polite })
        }
        Spacer(Modifier.height(12.dp))
    }
}

/** The fuel block (D76): the title in 15/600 ink, the lines in 15 ink2, the note and the doctor line as one foot paragraph (13 ink3); read as one text. */
@Composable
private fun FuelBlockView(b: FoodText.FuelBlock) {
    val c = Gc.colors
    Column(Modifier.fillMaxWidth().testTag(FUEL_BLOCK_TAG).clearAndSetSemantics { contentDescription = b.spoken }, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(b.title, style = planTitleStyle(), color = c.ink)
        b.lines.forEach { Text(it, style = Gc.type.subheadRegular, color = c.ink2) }
        Text(b.foot, style = Gc.type.footnote, color = c.ink3)
    }
}

/** Test tag of a workout's fuel block. */
const val FUEL_BLOCK_TAG = "plan.fuel"

/** Test tag of the line under a plan item after the workout sheet opened from it closed (ADR 0033 §5.5). */
const val PLAN_DONE_TAG = "plan.manualDone"

/** Gepland · Gedaan · Overgeslagen: save on tap (D2), no deselect (D3); a failure shows the stored status and "Niet opgeslagen · Opnieuw". */
@Composable
private fun StatusTrack(w: PlannedWorkout, plan: PlanStore, options: List<ItemStatus>, date: String?, fallbackPlan: Boolean) {
    val lang = LocalLang.current
    val failed by plan.statusFailed.collectAsState()
    val env = LocalNoGarmin.current
    val functions = env?.functions?.view?.state?.collectAsState()?.value
    val manualMode = env != null && functions != null && NoGarminText.mode(functions) != GarminMode.CONNECTED
    val planDone = env?.manual?.planDone?.collectAsState()?.value
    // MOVED items show the track with "Gepland" selected; on a future day (no Gedaan) the options are Gepland and Overgeslagen.
    val selected = options.indexOf(w.status).coerceAtLeast(0)
    Column(Modifier.widthIn(max = 360.dp)) {
        Track(
            options.map { PlanText.statusWord(it, lang) }, selected,
            { i ->
                val next = options[i]
                // ADR 0033 section 5.5 (D92): without a Garmin "Gedaan" opens the workout sheet, prefilled from the item ("Alleen afvinken" ticks it only).
                // B10: an occurrence (a negative id, ADR 0025 A17) too: `planItem` takes either id (§8).
                if (next == ItemStatus.DONE && w.status != ItemStatus.DONE && manualMode) {
                    val kind = w.kind.takeIf { it in NoGarminText.kinds } ?: PlannedKind.OTHER
                    env.manual.beginFromPlan(
                        ManualStore.PlanEntry(
                            w.id,
                            ManualWorkoutDraft(
                                kind = kind, date = date ?: env.manual.today(), minutes = w.minutes.toString(),
                                intensity = w.intensity.takeIf { it in NoGarminText.intensities }, title = w.title.orEmpty(),
                            ),
                            PlanText.workoutTitle(w, lang, fallbackPlan),
                            justDone = { plan.setStatus(w, ItemStatus.DONE) },
                        ),
                    )
                    env.open("manual-workout", "plan")
                } else plan.setStatus(w, next)
            },
            lang.plan["status.PLANNED"], height = 44.dp,
        )
        if (planDone != null && planDone.itemId == w.id) {
            // E30: a Garmin connected meanwhile says so under the item (the sheet closed; the item stays as it was).
            val line = if (planDone.connected) NoGarminText.resultWord(ManualStore.CONNECTED, lang) else lang.noGarmin.fill("nog.workout.planDone", "title" to planDone.title)
            ResultLine(line, Modifier.testTag(PLAN_DONE_TAG), rule = false)
        }
        failed[w.id]?.let { again ->
            dev.opencoach.mobile.ui.components.FailedRetry(lang.v4.notSaved, Modifier.padding(top = 4.dp), polite = false) { flush -> GcButton(lang.v4.retry, { plan.setStatus(w, again) }, flush = flush) }
        }
    }
}

// ---- Proposal card (section 6) ----

/**
 * The one box that appears for a decision: the title, the new item, what it replaces, why, "Pas het plan aan" (an outline
 * capsule, never ink) and "Hou het plan"; after a decision it is replaced in place by one line for the rest of the visit.
 * [onAsk] is the "Bespreek het met de coach ›" link, only while the coach is on and available.
 */
@Composable
internal fun ProposalCard(
    p: Proposal,
    old: ProposalWorkout?,
    showDay: Boolean,
    plan: PlanStore,
    onAsk: (() -> Unit)?,
    modifier: Modifier = Modifier,
    /** The accepted plan is a FALLBACK plan: the old item's title is its kind word (R18, R20.1). */
    fallbackPlan: Boolean = false,
) {
    val lang = LocalLang.current
    val c = Gc.colors
    val results by plan.results.collectAsState()
    val failed by plan.proposalFailed.collectAsState()
    val result = results[p.id]
    if (result != null) {
        val key = when (result) {
            ProposalResult.ACCEPTED -> "proposal.accepted"
            ProposalResult.KEPT -> "proposal.kept"
            ProposalResult.CLOSED -> "proposal.closed"
        }
        Text(lang.plan[key], style = Gc.type.subhead, color = c.ink, modifier = modifier.fillMaxWidth().padding(vertical = 12.dp).semantics { liveRegion = LiveRegionMode.Polite })
        return
    }
    val v = remember(p, old, showDay, lang, fallbackPlan) { PlanText.proposal(p, old, showDay, plan.todayDate(), lang, fallbackPlan) }
    // The lines are plain text, read once in order; the card carries no label of its own (it would read everything twice).
    Column(modifier.fillMaxWidth().clip(Gc.shapes.panel).background(c.surface).padding(16.dp)) {
        Text(v.title, style = Gc.type.takeaway, color = c.ink, modifier = Modifier.semantics { heading() })
        ProposalLine(v.newLine, "proposal.new", planTitleStyle(), c.ink, Modifier.padding(top = 4.dp))
        v.instead?.let { ProposalLine(it, "proposal.old", Gc.type.subheadRegular, c.ink2, if (Gc.a11y.accessibilitySize) Modifier.padding(top = 8.dp) else Modifier) }
        v.why?.let { Text(it, style = Gc.type.body, color = c.ink2, modifier = Modifier.padding(top = 6.dp)) }
        // R19: the pair as GcButtonRow (outline "Pas het plan aan" first, plain "Hou het plan"; stacked full width at an accessibility size).
        // "Pas het plan aan: 19:30 Basketbal, Gewoon, 60 min" (week-coach.md section 6, spoken).
        // Under each other "Hou het plan" starts at the card's text edge, as the coach link under it: centred it hung loose between two left edges.
        val ax = Gc.a11y.accessibilitySize
        GcButtonRow(
            primary = { m -> GcButton(lang.plan["proposal.accept"], { plan.acceptProposal(p.id) }, m, kind = ActionKind.Secondary, spoken = "${lang.plan["proposal.accept"]}: ${v.spokenAccept.replace(" · ", ", ")}") },
            secondary = { m -> GcButton(lang.plan["proposal.keep"], { plan.keepProposal(p.id) }, if (ax) Modifier else m, flush = if (ax) true else null) },
            modifier = Modifier.padding(top = 12.dp),
        )
        if (p.id in failed) ResultLine("${lang.v4.notSaved} · ${lang.v4.retry}", rule = false)
        if (onAsk != null) GcButton(lang.plan["proposal.ask"], onAsk, chevron = true)
    }
}
