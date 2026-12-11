package dev.garmincoach.mobile.ui

import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import dev.garmincoach.mobile.ui.theme.PlatformA11y
import dev.garmincoach.mobile.ui.theme.ShippedNumeralWeights
import dev.garmincoach.mobile.ui.theme.ShippedTextWeights
import dev.garmincoach.mobile.ui.theme.gcType
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.test.fail

/**
 * A role or a `copy(fontWeight = ...)` must name a weight its font family ships: the numeral family has 600, 640, 650 and 700 only, so an
 * entry's kcal asked at 400 rendered at 600 (ADR 0022 F6 review M1). Fails (never skips) when the sources cannot be found.
 */
class TypeInstancesTest {
    private val text = FontFamily.SansSerif
    private val numerals = FontFamily.Monospace
    private val w86 = FontFamily.Serif
    private val w90 = FontFamily.Cursive

    @Test
    fun `every role of the type scale names a weight its family ships`() {
        listOf(false, true).forEach { ipad ->
            val t = gcType(text, numerals, PlatformA11y(), ipad, w86 to w90)
            val roles: Map<String, TextStyle> = mapOf(
                "score" to t.score, "largeTitle" to t.largeTitle, "call" to t.call, "readout" to t.readout, "stat" to t.stat, "title3" to t.title3,
                "takeaway" to t.takeaway, "body" to t.body, "bodyStrong" to t.bodyStrong, "subhead" to t.subhead, "subheadRegular" to t.subheadRegular,
                "footnote" to t.footnote, "footnoteStrong" to t.footnoteStrong, "caption" to t.caption, "chart" to t.chart, "verdict" to t.verdict,
                "verdictAct" to t.verdictAct, "lede" to t.lede, "ledeTail" to t.ledeTail, "ledeNarrow" to t.ledeNarrow, "ledeNarrowTail" to t.ledeNarrowTail,
                "answerWord" to t.answerWord, "num" to t.num, "button" to t.button,
            )
            roles.forEach { (name, style) ->
                val weight = style.fontWeight?.weight ?: fail("$name has no weight")
                val shipped = when (style.fontFamily) {
                    numerals -> ShippedNumeralWeights
                    w86 -> setOf(760)
                    w90 -> setOf(720)
                    else -> ShippedTextWeights
                }
                assertTrue(weight in shipped, "$name asks for $weight, which its family does not ship ($shipped)")
            }
        }
    }

    @Test
    fun `no screen asks the numeral role for a weight it does not ship`() {
        val root = listOf(File("src/commonMain/kotlin"), File("ui/src/commonMain/kotlin")).firstOrNull { it.isDirectory } ?: fail("ui sources not found from ${File(".").absolutePath}")
        val offenders = root.walkTopDown().filter { it.extension == "kt" }.flatMap { f ->
            Regex("""type\.num\.copy\(\s*fontWeight\s*=\s*[\w.]*FontWeight\((\d+)""").findAll(f.readText()).filter { it.groupValues[1].toInt() !in ShippedNumeralWeights }.map { "${f.name}: ${it.value}" }
        }.toList()
        assertEquals(emptyList(), offenders)
    }
}
