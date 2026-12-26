package dev.opencoach.mobile.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import androidx.compose.ui.test.onRoot
import dev.opencoach.mobile.i18n.Lang
import dev.opencoach.mobile.ui.components.BackText
import dev.opencoach.mobile.ui.components.FailedRetry
import dev.opencoach.mobile.ui.components.SpinnerLine
import dev.opencoach.mobile.ui.components.dotsBound
import androidx.compose.ui.platform.testTag
import dev.opencoach.mobile.ui.theme.GcTheme
import dev.opencoach.mobile.ui.theme.PlatformA11y
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Fix round E of #327 / #323: the one failed-and-retry part (E4), the back text (E7), the spinner line (E5), the dot rule (E9). */
@OptIn(ExperimentalTestApi::class)
class FixRoundEUiTest {
    private fun run(width: Int, a11y: PlatformA11y?, body: @Composable () -> Unit, check: androidx.compose.ui.test.ComposeUiTest.() -> Unit) =
        runDesktopComposeUiTest(width, 3000) {
            setContent {
                GcTheme(regular = false, darkOverride = false, a11yOverride = a11y) {
                    CompositionLocalProvider(LocalLang provides Lang.NL) { Column { body() } }
                }
            }
            waitForIdle()
            check()
        }

    @Test
    fun `at AX5 the retry of a failed line stands under it, on its left edge, whole, without a dot`() {
        for (w in listOf(320, 393)) {
            run(w, PlatformA11y.Ax5, { FailedRetry("Niet opgeslagen") { Text("Opnieuw", Modifier.testTag("retry")) } }) {
                val retry = onNodeWithTag("retry").fetchSemanticsNode()
                val all = onRoot().fetchSemanticsNode()
                assertFalse(allTexts().any { it.contains("·") }, "no dot at $w")
                val failed = allNodes("Niet opgeslagen")
                assertTrue(retry.positionInRoot.y >= failed.positionInRoot.y + failed.size.height - 1, "Opnieuw under the line at $w")
                assertEquals(failed.positionInRoot.x, retry.positionInRoot.x, "same left edge at $w")
                assertTrue(all.size.width > 0)
            }
        }
    }

    @Test
    fun `at the default size the failed line and its retry stand in one row with the dot`() {
        run(393, null, { FailedRetry("Niet opgeslagen") { Text("Opnieuw", Modifier.testTag("retry")) } }) {
            val retry = onNodeWithTag("retry").fetchSemanticsNode()
            val failed = allNodes("Niet opgeslagen · ")
            assertTrue(retry.positionInRoot.y < failed.positionInRoot.y + failed.size.height, "one row")
        }
    }

    @Test
    fun `the back text is joined by a no-break space only where text is larger and speaks the same`() {
        run(320, PlatformA11y.Ax5, { BackText("‹ Beschrijven", Modifier.testTag("back")) }) {
            val node = onNodeWithTag("back").fetchSemanticsNode()
            assertEquals("‹ Beschrijven", node.config.getOrNull(SemanticsProperties.Text)?.joinToString("") { it.text })
            assertEquals("‹${Char(0xA0)}Beschrijven", drawn(node))
        }
        run(320, null, { BackText("‹ Beschrijven", Modifier.testTag("back")) }) {
            assertEquals("‹ Beschrijven", drawn(onNodeWithTag("back").fetchSemanticsNode()))
        }
    }

    private fun drawn(n: androidx.compose.ui.semantics.SemanticsNode): String {
        val out = mutableListOf<androidx.compose.ui.text.TextLayoutResult>()
        n.config.getOrNull(androidx.compose.ui.semantics.SemanticsActions.GetTextLayoutResult)?.action?.invoke(out)
        return out.first().layoutInput.text.text
    }

    @Test
    fun `a spinner line puts the spinner at the first line of a wrapping text`() {
        run(320, PlatformA11y.Ax5, {
            SpinnerLine(dev.opencoach.mobile.ui.theme.Gc.type.subheadRegular, spinnerModifier = Modifier.testTag("spin")) {
                Text("Een heel lang bericht dat over meerdere regels loopt bij grote letters", Modifier.testTag("msg"), style = dev.opencoach.mobile.ui.theme.Gc.type.subheadRegular)
            }
        }) {
            val spin = onNodeWithTag("spin").fetchSemanticsNode()
            val msg = onNodeWithTag("msg").fetchSemanticsNode()
            assertTrue(msg.size.height > 2 * spin.size.height, "the text wraps")
            val spinMid = spin.positionInRoot.y + spin.size.height / 2f
            val out = mutableListOf<androidx.compose.ui.text.TextLayoutResult>()
            msg.config.getOrNull(androidx.compose.ui.semantics.SemanticsActions.GetTextLayoutResult)?.action?.invoke(out)
            val first = out.first()
            val firstMid = msg.positionInRoot.y + (first.getLineTop(0) + first.getLineBottom(0)) / 2f
            assertTrue(kotlin.math.abs(spinMid - firstMid) <= 3f, "the spinner's middle $spinMid is at the middle of the first line $firstMid")
        }
    }

    @Test
    fun `dotsBound keeps the no-break space at the default size and leaves the dot to the layer when text is larger`() {
        assertEquals(dev.opencoach.mobile.text.StatusText.dotWithPrevious("week · 12"), dotsBound("week · 12", false))
        assertEquals("week · 12", dotsBound("week · 12", true))
    }

    private fun androidx.compose.ui.test.ComposeUiTest.allTexts(): List<String> =
        collectTexts(onRoot().fetchSemanticsNode())

    private fun collectTexts(n: androidx.compose.ui.semantics.SemanticsNode): List<String> =
        (n.config.getOrNull(SemanticsProperties.Text)?.map { it.text } ?: emptyList()) + n.children.flatMap { collectTexts(it) }

    private fun androidx.compose.ui.test.ComposeUiTest.allNodes(text: String): androidx.compose.ui.semantics.SemanticsNode {
        fun find(n: androidx.compose.ui.semantics.SemanticsNode): androidx.compose.ui.semantics.SemanticsNode? =
            if (n.config.getOrNull(SemanticsProperties.Text)?.any { it.text == text } == true) n else n.children.firstNotNullOfOrNull { find(it) }
        return checkNotNull(find(onRoot().fetchSemanticsNode())) { "no text $text" }
    }
}
