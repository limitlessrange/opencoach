package dev.garmincoach.mobile.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasText
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import dev.garmincoach.mobile.i18n.Lang
import dev.garmincoach.mobile.ui.LocalLang
import dev.garmincoach.mobile.ui.screens.food.SheetBar
import dev.garmincoach.mobile.ui.screens.settings.FormBar
import dev.garmincoach.mobile.ui.screens.settings.SubBar
import dev.garmincoach.mobile.ui.theme.GcTheme
import dev.garmincoach.mobile.ui.theme.PlatformA11y
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Retro 032 addendum (app text overlaps): the bars' title between a leading and a trailing item. When it fits at its natural width it is
 * centred in the row; when not (large text; the notify device page's long title) it is a full-width line directly under the row, and the
 * items keep their own width. Node-targeted: the bounds of the label, the title and the action.
 */
@OptIn(ExperimentalTestApi::class)
class GcBarRowTest {
    private fun ComposeUiTest.box(text: String): Rect = onAllNodes(hasText(text), useUnmergedTree = true).onFirst().fetchSemanticsNode().boundsInRoot

    private fun check(ax5: Boolean, content: @Composable () -> Unit, run: ComposeUiTest.() -> Unit) = runDesktopComposeUiTest(393, 600) {
        setContent {
            GcTheme(regular = false, darkOverride = false, a11yOverride = if (ax5) PlatformA11y.Ax5 else null) {
                CompositionLocalProvider(LocalLang provides Lang.NL) { content() }
            }
        }
        waitForIdle()
        run()
    }

    private fun ComposeUiTest.assertSideBySide(label: Rect, title: Rect, action: Rect?) {
        assertTrue(title.left >= label.right, "the title starts right of the label ($title vs $label)")
        if (action != null) assertTrue(title.right <= action.left, "the title ends left of the action ($title vs $action)")
        assertTrue(title.top < label.bottom, "the title shares the row with the label ($title vs $label)")
    }

    private fun ComposeUiTest.assertUnder(label: Rect, title: Rect, action: Rect?) {
        assertTrue(title.top >= label.bottom, "the title starts under the label ($title vs $label)")
        if (action != null) assertTrue(title.top >= action.bottom, "the title starts under the action ($title vs $action)")
        assertTrue(title.left <= label.left, "the title starts at the leading edge ($title vs $label)")
        assertTrue(title.right <= 393f * density.density, "the title stays inside the width ($title)")
    }

    /** The texts of the unmerged semantics tree in traversal (pre-)order: what VoiceOver reads, in that order. */
    private fun ComposeUiTest.readingOrder(): List<String> {
        val out = mutableListOf<String>()
        fun walk(n: androidx.compose.ui.semantics.SemanticsNode) {
            n.config.getOrNull(androidx.compose.ui.semantics.SemanticsProperties.Text)?.let { t -> out += t.joinToString(" ") { it.text } }
            n.children.forEach(::walk)
        }
        walk(onRoot(useUnmergedTree = true).fetchSemanticsNode())
        return out
    }

    @Test
    fun `the bar reads the cancel label, the title, then the action, also when the items stack`() {
        for (ax5 in listOf(false, true)) check(ax5, { FormBar("Vaste maaltijd", "Opslaan", {}) {} }) {
            val order = readingOrder()
            val at = listOf("Annuleren", "Vaste maaltijd", "Opslaan").map { order.indexOf(it) }
            assertTrue(at.all { it >= 0 } && at == at.sorted(), "reading order Annuleren, Vaste maaltijd, Opslaan at ax5=$ax5: $order")
        }
    }

    @Test
    fun `at AX5 the stacked cancel label and action have space between them and before the title`() = check(true, { FormBar("Vaste maaltijd", "Opslaan", {}) {} }) {
        val label = box("Annuleren")
        val action = box("Opslaan")
        val title = box("Vaste maaltijd")
        assertTrue(action.top - label.bottom >= 8f * density.density, "at least 8 dp between Annuleren and Opslaan ($label vs $action)")
        assertTrue(title.top - action.bottom >= 12f * density.density, "at least 12 dp between Opslaan and the title ($action vs $title)")
    }

    @Test
    fun `a title that fits sits between the cancel label and the action in one row`() = check(false, { FormBar("Vaste maaltijd", "Opslaan", {}) {} }) {
        assertSideBySide(box("Annuleren"), box("Vaste maaltijd"), box("Opslaan"))
    }

    @Test
    fun `at AX5 the form bar title goes under the cancel label and the action`() = check(true, { FormBar("Vaste maaltijd", "Opslaan", {}) {} }) {
        assertUnder(box("Annuleren"), box("Vaste maaltijd"), box("Opslaan"))
    }

    @Test
    fun `at AX5 a long form bar title wraps under the row and is not cut`() = check(true, { FormBar("Wat de coach van je weet", "Aanpassen", {}) {} }) {
        val title = box("Wat de coach van je weet")
        assertUnder(box("Annuleren"), title, box("Aanpassen"))
        assertTrue(title.height > 40f, "the title is on more than one line at AX5 (${title.height})")
    }

    @Test
    fun `the cancel label and the action keep their natural width at AX5`() {
        var normal = 0f
        var large = 0f
        check(false, { FormBar("Vaste maaltijd", "Opslaan", {}) {} }) { normal = box("Annuleren").width }
        check(true, { FormBar("Vaste maaltijd", "Opslaan", {}) {} }) { large = box("Annuleren").width }
        assertTrue(large > normal, "the label grew with the text size and is not truncated ($normal to $large)")
    }

    @Test
    fun `the food sheet bar keeps Klaar in its row and the title centred when it fits`() = check(false, { SheetBar("Vandaag", "Klaar") {} }) {
        val done = box("Klaar")
        val title = box("Vandaag")
        assertTrue(title.right <= done.left && title.top < done.bottom, "the title is beside Klaar ($title vs $done)")
    }

    @Test
    fun `at AX5 the food sheet bar title goes under Klaar`() = check(true, { SheetBar("Vandaag, 9 december", "Klaar") {} }) {
        val title = box("Vandaag, 9 december")
        assertUnder(box("Klaar"), title, null)
        assertTrue(title.height > 40f * density.density, "the title wraps over more than one line at AX5, never ellipsised (${title.height})")
    }

    @Test
    fun `the notify device title does not run into the back label at the default size`() = check(false, { SubBar("iPhone · beginscherm") {} }) {
        val back = box("Instellingen")
        val title = box("iPhone · beginscherm")
        assertUnder(back, title, null)
    }

    @Test
    fun `a short pushed page title stays centred beside the back label at the default size`() = check(false, { SubBar("Coach") {} }) {
        assertSideBySide(box("Instellingen"), box("Coach"), null)
    }

    @Test
    fun `at AX5 the action takes its own row when it does not fit beside the cancel label`() = check(true, { FormBar("Vaste maaltijd", "Opslaan", {}) {} }) {
        val label = box("Annuleren")
        val action = box("Opslaan")
        assertTrue(action.top >= label.bottom, "Opslaan starts under Annuleren ($action vs $label)")
        assertTrue(action.right > label.right, "Opslaan stays at the trailing edge ($action vs $label)")
    }

    @Test
    fun `at the default size the cancel label and the action share one row`() = check(false, { FormBar("Vaste maaltijd", "Opslaan", {}) {} }) {
        val label = box("Annuleren")
        val action = box("Opslaan")
        assertTrue(action.top < label.bottom && action.left >= label.right, "one row ($action vs $label)")
    }

    @Test
    fun `the items stack only when both do not fit in the width`() {
        assertEquals(false, BarTitle.sidesStack(leadWidth = 100, trailWidth = 100, gap = 8, width = 208))
        assertEquals(true, BarTitle.sidesStack(leadWidth = 100, trailWidth = 101, gap = 8, width = 208))
        assertEquals(false, BarTitle.sidesStack(leadWidth = 0, trailWidth = 300, gap = 8, width = 208))
    }

    @Test
    fun `the room rule keeps a title in the row only when its natural width fits`() {
        assertEquals(BarTitlePlace.IN_ROW, BarTitle.place(naturalWidth = 120, room = 120))
        assertEquals(BarTitlePlace.UNDER, BarTitle.place(naturalWidth = 121, room = 120))
    }
}
