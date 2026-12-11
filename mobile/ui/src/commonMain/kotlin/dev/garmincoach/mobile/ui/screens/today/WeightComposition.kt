package dev.garmincoach.mobile.ui.screens.today

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.garmincoach.mobile.api.WeightDirection
import dev.garmincoach.mobile.api.WeightResponse
import dev.garmincoach.mobile.text.CompositionChart
import dev.garmincoach.mobile.text.CompositionText
import dev.garmincoach.mobile.ui.LocalLang
import dev.garmincoach.mobile.ui.screens.food.Foot
import dev.garmincoach.mobile.ui.screens.food.entryNum
import dev.garmincoach.mobile.ui.theme.Gc

internal object CompositionTags {
    const val BLOCK = "weight.composition"
    const val HEAD = "weight.composition.head"
    const val TEXT = "weight.composition.text"
    const val FOOT = "weight.composition.foot"
}

/**
 * ADR 0036 section 7: "Vet en spieren" on Gewicht, after the weigh-in parts and before the saved line. A readout only: neutral ink, no colour
 * or icon by verdict. The heading is its own heading node; the sentence and the fat and muscle lines are ONE node read as the spoken text;
 * the foot (with the measured date) is readable text and a separate node. No composition (or an unknown verdict): nothing is drawn.
 */
@Composable
internal fun WeightCompositionBlock(weight: WeightResponse?, direction: WeightDirection?, modifier: Modifier = Modifier) {
    val lang = LocalLang.current
    val view = weight?.let { CompositionText.view(it, direction, lang) } ?: return
    val ink = Gc.colors.ink
    // The lines are data: the sentence's size, ink, not bold, tabular numerals (D7).
    val line = entryNum()
    Column(modifier.fillMaxWidth().padding(top = 16.dp).testTag(CompositionTags.BLOCK)) {
        Text(view.head, style = Gc.type.takeaway, color = ink, modifier = Modifier.testTag(CompositionTags.HEAD).semantics { heading() })
        Column(Modifier.padding(top = 8.dp).testTag(CompositionTags.TEXT).clearAndSetSemantics { contentDescription = view.spoken }) {
            Text(view.sentence, style = Gc.type.subheadRegular, color = ink)
            Text(view.fat, style = line, color = ink, modifier = Modifier.padding(top = 8.dp))
            Text(view.muscle, style = line, color = ink, modifier = Modifier.padding(top = 4.dp))
            view.water?.let { Text(it, style = line, color = ink, modifier = Modifier.padding(top = 4.dp)) }
        }
        // ADR 0037 C12: the charts after the readout lines and before the foot.
        val charts = remember(weight, lang) { CompositionChart.charts(weight, lang) }
        val key = remember(charts, lang) { CompositionChart.key(charts, lang) }
        WeightCompositionCharts(charts, key, Modifier.padding(top = 12.dp))
        // ADR 0038 F4: 16 above the foot after the legend (the key of the charts, not the note's first line); 8 when there are no charts.
        Foot(view.foot, Modifier.padding(top = if (charts.isEmpty()) 8.dp else 16.dp).testTag(CompositionTags.FOOT))
    }
}
