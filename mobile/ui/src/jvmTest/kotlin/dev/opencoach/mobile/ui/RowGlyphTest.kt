package dev.opencoach.mobile.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import androidx.compose.ui.text.TextLayoutResult
import dev.opencoach.mobile.ui.components.GcListItem
import dev.opencoach.mobile.ui.components.LocalTextLayoutProbe
import dev.opencoach.mobile.ui.theme.GcTheme
import dev.opencoach.mobile.ui.theme.PlatformA11y
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * #215: at an accessibility size a row's › follows the last word of its headline (`TextWithGlyph`). On Gewicht it stood on a line of its own
 * under "Streefgewicht": the word fitted, the word with its sign did not.
 */
@OptIn(ExperimentalTestApi::class)
class RowGlyphTest {
    private val rows = listOf("Streefgewicht", "Afvallen of aankomen", "Weegdagen", "Dagdoel", "Training, herstel en slaap", "Alle cijfers en de methode", "Goal weight", "Weigh-in days", "Losing or gaining")

    /** The lines of every headline as drawn, the sign as "›". */
    private fun lines(width: Int): Map<String, List<String>> {
        val found = mutableMapOf<String, TextLayoutResult>()
        runDesktopComposeUiTest(width, 4000) {
            setContent {
                GcTheme(regular = false, darkOverride = false, a11yOverride = PlatformA11y.Ax5) {
                    CompositionLocalProvider(LocalTextLayoutProbe provides { text, layout -> found[text] = layout }) {
                        Column { rows.forEach { GcListItem(it, onClick = {}) } }
                    }
                }
            }
            waitForIdle()
        }
        return found.mapValues { (_, l) -> (0 until l.lineCount).map { l.layoutInput.text.text.substring(l.getLineStart(it), l.getLineEnd(it)) } }
    }

    @Test
    fun `a value that asks for something is heavier than an ordinary value`() {
        val weights = mutableMapOf<String, Pair<androidx.compose.ui.text.font.FontWeight?, androidx.compose.ui.graphics.Color>>()
        var ink = androidx.compose.ui.graphics.Color.Unspecified
        runDesktopComposeUiTest(393, 800) {
            setContent {
                GcTheme(regular = false, darkOverride = false) {
                    ink = dev.opencoach.mobile.ui.theme.Gc.colors.ink
                    CompositionLocalProvider(LocalTextLayoutProbe provides { text, l -> weights[text] = l.layoutInput.style.fontWeight to l.layoutInput.style.color }) {
                        Column {
                            GcListItem("Veiligheid", value = "Actie nodig", valueStrong = true, onClick = {})
                            GcListItem("Taal", value = "Nederlands", onClick = {})
                        }
                    }
                }
            }
            waitForIdle()
        }
        val strong = weights.getValue("Actie nodig")
        val plain = weights.getValue("Nederlands")
        assertTrue((strong.first?.weight ?: 0) > (plain.first?.weight ?: 400), "$strong and $plain")
        assertEquals(ink, strong.second)
        assertTrue(plain.second != ink, "an ordinary value stays quieter")
    }

    @Test
    fun `at AX5 the sign of a row never stands on a line of its own`() {
        // The text column of a phone of 393, 375 and 320 wide, and every width between them.
        val loose = (280..353).flatMap { width ->
            val drawn = lines(width)
            assertEquals(rows.toSet(), drawn.keys, "every headline was drawn")
            drawn.filterValues { it.last().none(Char::isLetter) }.map { (text, l) -> "$width \"$text\": $l" }
        }
        assertTrue(loose.isEmpty(), "loose signs:\n${loose.joinToString("\n")}")
    }
}
