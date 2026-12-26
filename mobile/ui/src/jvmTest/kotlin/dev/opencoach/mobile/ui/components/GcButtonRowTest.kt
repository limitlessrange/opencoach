package dev.opencoach.mobile.ui.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.dp
import dev.opencoach.mobile.i18n.Lang
import dev.opencoach.mobile.i18n.plan
import dev.opencoach.mobile.ui.theme.GcTheme
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** #223: the pair on a coach proposal, "Pas het plan aan" | "Hou het plan": beside each other where they fit, else each on its own line, whole. */
@OptIn(ExperimentalTestApi::class)
class GcButtonRowTest {
    private val accept = Lang.NL.plan["proposal.accept"]
    private val keep = Lang.NL.plan["proposal.keep"]

    /** The inside of the proposal card on a phone of 320 and of 393 points. */
    private val narrow = 248
    private val usual = 321

    private fun ComposeUiTest.pair(width: Int) {
        setContent {
            GcTheme(darkOverride = false) {
                Box(Modifier.width(width.dp)) {
                    GcButtonRow(primary = { m -> GcButton(accept, {}, m, kind = ActionKind.Secondary) }, secondary = { m -> GcButton(keep, {}, m) })
                }
            }
        }
        waitForIdle()
    }

    private fun ComposeUiTest.bounds(text: String): Rect = onNode(hasText(text), useUnmergedTree = true).fetchSemanticsNode().boundsInRoot

    private fun ComposeUiTest.lines(text: String): Int {
        val layouts = mutableListOf<TextLayoutResult>()
        assertTrue(onNode(hasText(text), useUnmergedTree = true).fetchSemanticsNode().config[SemanticsActions.GetTextLayoutResult].action?.invoke(layouts) == true)
        return layouts.single().lineCount
    }

    @Test
    fun `on a narrow phone the second button goes under the first and both labels keep one line`() = runDesktopComposeUiTest(320, 400) {
        pair(narrow)
        assertEquals(listOf(1, 1), listOf(lines(accept), lines(keep)))
        assertTrue(bounds(keep).top >= bounds(accept).bottom, "under it: ${bounds(accept)} and ${bounds(keep)}")
        assertEquals(0f, bounds(keep).left, 1f, "at the edge of the text above it")
    }

    /** week-coach.md section 6: at least 20 between the capsule and the words beside it. */
    private fun ComposeUiTest.besideEachOther() {
        assertEquals(listOf(1, 1), listOf(lines(accept), lines(keep)))
        assertEquals(bounds(accept).center.y, bounds(keep).center.y, 1f)
        val capsule = onNode(hasText(accept) and hasClickAction()).fetchSemanticsNode().boundsInRoot
        assertTrue(bounds(keep).left - capsule.right >= 20f * density.density, "air between them: $capsule and ${bounds(keep)}")
    }

    @Test
    fun `on a phone of the usual width the two stand beside each other`() = runDesktopComposeUiTest(393, 400) {
        pair(usual)
        besideEachOther()
    }

    @Test
    fun `on a phone of 375 points they still fit beside each other`() = runDesktopComposeUiTest(375, 400) {
        pair(303)
        besideEachOther()
    }
}
