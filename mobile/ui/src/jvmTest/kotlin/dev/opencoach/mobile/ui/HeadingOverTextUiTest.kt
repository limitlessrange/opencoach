package dev.opencoach.mobile.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.dp
import dev.opencoach.mobile.i18n.Lang
import dev.opencoach.mobile.ui.components.WatZieJe
import dev.opencoach.mobile.ui.theme.GcTheme
import dev.opencoach.mobile.ui.theme.PlatformA11y
import kotlin.test.Test
import kotlin.test.assertTrue

/** #327 (design review S7): the heading of "Wat zie je?" is never smaller than the text under it at the accessibility sizes; at the default it is unchanged. */
@OptIn(ExperimentalTestApi::class)
class HeadingOverTextUiTest {
    private fun sizes(a11y: PlatformA11y?): Pair<Float, Float> {
        var heading = 0f
        var text = 0f
        runDesktopComposeUiTest(480, 1600) {
            setContent {
                GcTheme(regular = false, darkOverride = false, a11yOverride = a11y) {
                    CompositionLocalProvider(LocalLang provides Lang.NL) { Box(Modifier.width(393.dp)) { WatZieJe("Titelwoord", "Tekstzin eronder") } }
                }
            }
            waitForIdle()
            fun size(s: String): Float {
                val out = mutableListOf<TextLayoutResult>()
                onAllNodesWithText(s, useUnmergedTree = true).fetchSemanticsNodes().first().config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action?.invoke(out)
                return out.single().layoutInput.style.fontSize.value
            }
            heading = size("Titelwoord")
            text = size("Tekstzin eronder")
        }
        return heading to text
    }

    @Test
    fun `the heading is at least as large as its text at AX1 and AX5`() {
        for (a in listOf(PlatformA11y.Ax1, PlatformA11y.Ax5)) {
            val (h, t) = sizes(a)
            assertTrue(h >= t, "$a: heading $h, text $t")
        }
    }

    @Test
    fun `at the default size the heading is the small bold one under its text size`() {
        val (h, t) = sizes(null)
        assertTrue(h <= t, "heading $h, text $t")
    }
}
