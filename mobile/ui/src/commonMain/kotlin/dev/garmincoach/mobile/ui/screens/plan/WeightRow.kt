package dev.garmincoach.mobile.ui.screens.plan

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawStyle
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.garmincoach.mobile.api.WeightResponse
import dev.garmincoach.mobile.format.CalendarDate
import dev.garmincoach.mobile.format.formatNumber
import dev.garmincoach.mobile.i18n.plan
import dev.garmincoach.mobile.state.LoadState
import dev.garmincoach.mobile.state.Loader
import dev.garmincoach.mobile.text.PlanText
import dev.garmincoach.mobile.ui.LocalLang
import dev.garmincoach.mobile.ui.theme.Gc

/**
 * The weight row (week-coach.md section 12, D46): a label, the latest weight as a number, one sentence for the trend
 * and the way to the goal, an ink mini and the window. No hue: weight is not one of the five metrics. On Week it hangs
 * under a 1.5 pt ink rule; on Presteren it is a card like its siblings ([card]). Silent while loading and on an error.
 */
@Composable
internal fun WeightRow(weight: Loader<WeightResponse>, card: Boolean, wide: Boolean, modifier: Modifier = Modifier, noneText: String? = null) {
    val state by weight.state.collectAsState()
    when (val s = state) {
        is LoadState.Data -> WeightContent(s.value, card, wide, modifier, noneText)
        LoadState.Loading -> Box(modifier.fillMaxWidth().height(96.dp).clip(Gc.shapes.panel).background(Gc.colors.surface2))
        is LoadState.Error -> Unit
    }
}

@Composable
private fun WeightContent(r: WeightResponse, card: Boolean, wide: Boolean, modifier: Modifier, noneText: String? = null) {
    val lang = LocalLang.current
    val c = Gc.colors
    // ADR 0033 `nog.weight.none` replaces the "no weigh-in" sentence when the person can enter one.
    val view = remember(r, lang, noneText) { PlanText.weight(r, lang).let { v -> if (v.none != null && noneText != null) v.copy(none = noneText) else v } }
    val body: @Composable () -> Unit = {
        Column(Modifier.semantics(mergeDescendants = true) { contentDescription = view.spoken ?: view.none.orEmpty() }) {
            Text(lang.plan["weight.title"], style = Gc.type.subhead, color = c.ink2, modifier = Modifier.semantics { heading() })
            val none = view.none
            if (none != null) {
                Text(none, style = Gc.type.subheadRegular, color = c.ink2, modifier = Modifier.padding(top = 4.dp))
            } else {
                Row(Modifier.fillMaxWidth().padding(top = 2.dp), verticalAlignment = Alignment.Bottom) {
                    Column(Modifier.weight(1f)) {
                        Text(view.latest.orEmpty(), style = Gc.type.stat.copy(fontWeight = androidx.compose.ui.text.font.FontWeight(640)), color = c.ink)
                    }
                    // Phone: the mini beside the number (120 x 36 plus its caption row); wide: under the sentence (D49).
                    if (!wide) WeightMini(r, 120.dp, 36.dp)
                }
                Text(listOfNotNull(view.trend, view.goal).joinToString(" "), style = Gc.type.subheadRegular, color = c.ink2, modifier = Modifier.padding(top = 6.dp))
                if (wide) Box(Modifier.padding(top = 8.dp)) { WeightMini(r, 320.dp, 72.dp) }
                Text(view.foot.orEmpty(), style = Gc.type.footnote, color = c.ink3, modifier = Modifier.padding(top = 2.dp))
            }
        }
    }
    if (card) {
        Column(modifier.fillMaxWidth().clip(Gc.shapes.panel).background(c.surface).padding(16.dp)) { body() }
    } else {
        Column(modifier.fillMaxWidth()) {
            Box(Modifier.fillMaxWidth().height(1.5.dp).background(c.ink))
            Box(Modifier.padding(top = 14.dp)) { body() }
        }
    }
}

/** ADR 0038 F8: one dot grammar on Gewicht, the weigh-ins are filled r 1.5 `ink3` dots as in the composition charts. */
internal object WeightMiniStyle {
    const val DOT_R_DP = 1.5f
    val dotStyle: DrawStyle = Fill
}

/** The "doel 80" label under a [WeightMini]'s plot. */
internal const val WEIGHT_GOAL_LABEL_TAG = "weight.mini.goal"

/**
 * The mini (chart grammar, D46): `avg7Kg` as a 2 pt weight line, the daily weights as filled `ink3` dots (r 1.5, ADR 0038 F8), now as the
 * standard mark (r 5, ring, 1.5 pt ink outline), the goal as a 1.5 pt dashed ink rule labelled "doel 80" at its right
 * end. y-domain = union(goal, data) ± 12 %. Fewer than 3 points: no mini.
 */
@Composable
internal fun WeightMini(r: WeightResponse, width: Dp, height: Dp, showGoalLabel: Boolean = true) {
    if (r.points.size < 3) return
    val lang = LocalLang.current
    val c = Gc.colors
    val goal = r.goalKg
    val label = goal?.let { PlanText.w(lang, "weight.goalRef", "goal" to formatNumber(it, lang, if (it % 1.0 == 0.0) 0 else 1)) }
    // The goal label sits in a caption row under the plot, right-aligned: never beside the now mark, where it reads as the current value.
    Column(Modifier.clearAndSetSemantics { }, horizontalAlignment = Alignment.End) {
        Canvas(Modifier.width(width).height(height)) {
            val days = r.points.map { CalendarDate.parse(it.date)?.epochDay?.toFloat() ?: 0f }
            val values = r.points.map { it.kg.toFloat() } + r.points.mapNotNull { it.avg7Kg?.toFloat() } + listOfNotNull(goal?.toFloat())
            val lo0 = values.min()
            val hi0 = values.max()
            val pad = ((hi0 - lo0) * 0.12f).coerceAtLeast(0.2f)
            val lo = lo0 - pad
            val hi = hi0 + pad
            val d0 = days.min()
            val d1 = days.max().coerceAtLeast(d0 + 1f)
            val inset = 6.dp.toPx()
            fun px(day: Float) = inset + (day - d0) / (d1 - d0) * (size.width - 2 * inset)
            fun py(kg: Float) = size.height - (kg - lo) / (hi - lo) * size.height
            goal?.let {
                drawLine(c.ink3, Offset(0f, py(it.toFloat())), Offset(size.width, py(it.toFloat())), 1.5.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 3.dp.toPx())))
            }
            // D49: dots only where neighbouring dots are at least 6 px apart; otherwise the line and the now mark carry it.
            var lastX = -100f
            r.points.forEachIndexed { i, p ->
                val x = px(days[i])
                if (x - lastX >= 6.dp.toPx()) {
                    drawCircle(c.ink3, WeightMiniStyle.DOT_R_DP.dp.toPx(), Offset(x, py(p.kg.toFloat())), style = WeightMiniStyle.dotStyle)
                    lastX = x
                }
            }
            val path = Path()
            var started = false
            r.points.forEachIndexed { i, p ->
                val a = p.avg7Kg ?: return@forEachIndexed
                val o = Offset(px(days[i]), py(a.toFloat()))
                if (!started) { path.moveTo(o.x, o.y); started = true } else path.lineTo(o.x, o.y)
            }
            // v5 §5: the trend is the domain's hue; the goal line is dashed ink3.
            drawPath(path, c.weight, style = Stroke(2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
            val last = r.points.last()
            val now = Offset(px(days.last()), py((last.avg7Kg ?: last.kg).toFloat()))
            drawCircle(c.weight, 5.dp.toPx(), now)
            drawCircle(c.ink, 5.dp.toPx(), now, style = Stroke(1.5.dp.toPx()))
        }
        // The goal LINE is always drawn; its label only where the neighbouring text does not already say the goal (the Today tile's "tot 80,0 kg").
        if (label != null && showGoalLabel) Text(label, style = Gc.type.chart, color = c.ink3, modifier = Modifier.padding(top = 2.dp).testTag(WEIGHT_GOAL_LABEL_TAG))
    }
}
