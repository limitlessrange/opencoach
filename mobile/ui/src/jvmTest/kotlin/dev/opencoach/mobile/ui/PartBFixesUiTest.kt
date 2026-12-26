package dev.opencoach.mobile.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.dp
import dev.opencoach.mobile.api.ApiJson
import dev.opencoach.mobile.api.CoachStatus
import dev.opencoach.mobile.api.Status
import dev.opencoach.mobile.api.StrengthAdvice
import dev.opencoach.mobile.i18n.Lang
import dev.opencoach.mobile.i18n.onboarding
import dev.opencoach.mobile.i18n.plan
import dev.opencoach.mobile.i18n.strength
import dev.opencoach.mobile.text.FitRow
import dev.opencoach.mobile.text.Piece
import dev.opencoach.mobile.text.WeekText
import dev.opencoach.mobile.ui.components.FitsList
import dev.opencoach.mobile.ui.components.GcButton
import dev.opencoach.mobile.ui.components.GcWeightPair
import dev.opencoach.mobile.ui.components.SectionHeader
import dev.opencoach.mobile.ui.screens.food.CommitCapsule
import dev.opencoach.mobile.ui.screens.onboarding.FactGroup
import dev.opencoach.mobile.ui.screens.settings.OptInBody
import dev.opencoach.mobile.ui.screens.strength.AdviceBlock
import dev.opencoach.mobile.ui.screens.today.WeekPage
import dev.opencoach.mobile.ui.snapshot.XxxLarge
import dev.opencoach.mobile.ui.theme.Gc
import dev.opencoach.mobile.ui.theme.GcTheme
import dev.opencoach.mobile.ui.theme.PlatformA11y
import java.io.File
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Part B of the #327 / #323 fix round: the columns of labels of a group (system.md 15.2: as wide as the LONGEST label plus 12), the pair of buttons that
 * shares a row by weight, and the tests part A built without (the link of a section header, "Negeren", the commit capsule, the default size of Week's
 * range line). Measured boxes and the size the text layer laid out. The words are the app's own (NL dictionaries) or synthetic.
 */
@OptIn(ExperimentalTestApi::class)
class PartBFixesUiTest {
    private val ax5 = PlatformA11y.Ax5

    private fun run(width: Int, a11y: PlatformA11y?, content: @Composable () -> Unit, then: ComposeUiTest.() -> Unit) = runDesktopComposeUiTest(width, 3000) {
        setContent {
            GcTheme(regular = false, darkOverride = false, a11yOverride = a11y) {
                CompositionLocalProvider(LocalLang provides Lang.NL) { Box(Modifier.width(width.dp)) { content() } }
            }
        }
        waitForIdle()
        then()
    }

    private fun ComposeUiTest.node(text: String, substring: Boolean = false): SemanticsNode =
        onAllNodesWithText(text, substring = substring, useUnmergedTree = true).fetchSemanticsNodes().first()

    private fun ComposeUiTest.layoutOf(text: String): Pair<SemanticsNode, TextLayoutResult> {
        val n = node(text)
        val out = mutableListOf<TextLayoutResult>()
        n.config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action?.invoke(out)
        return n to out.first()
    }

    private fun ComposeUiTest.left(text: String, substring: Boolean = false) = node(text, substring).boundsInRoot.left
    private fun ComposeUiTest.top(text: String) = node(text).boundsInRoot.top
    private fun ComposeUiTest.size(text: String) = layoutOf(text).second.layoutInput.style.fontSize.value

    // ---- B5: the column of labels is as wide as the longest label of its group ----

    @Test
    fun `the labels of the opt-in card are one column wide enough for the longest label, so the answers start on one edge at the default size and at xxxl`() {
        val nl = Lang.NL
        val sends = nl.plan["optin.sends"].take(14)
        val never = nl.plan["optin.never"].take(14)
        for (a in listOf(null, XxxLarge)) {
            run(393, a, { OptInBody(CoachStatus()) }) {
                assertEquals(left(sends, true), left(never, true), 0.5f, "$a: the answers of the card start on one edge (own-label columns put them apart)")
            }
        }
    }

    @Test
    fun `the facts of a group start their texts on one edge at the default size and at xxxl, the Garmin facts and the no-Garmin pair`() {
        val o = Lang.NL.onboarding
        val groups = listOf(
            listOf("read", "own", "hidden", "revoke").map { o["garmin.fact.$it.label"] to o["garmin.fact.$it"] },
            listOf(o["nogarmin.works.label"] to o["nogarmin.works"], o["nogarmin.not.label"] to o["nogarmin.not"]),
        )
        for (facts in groups) for (a in listOf(null, XxxLarge)) {
            run(393, a, { androidx.compose.foundation.layout.Column { FactGroup(facts) } }) {
                val lefts = facts.map { left(it.second.take(10), true) }
                assertTrue(lefts.all { abs(it - lefts.first()) < 0.5f }, "$a ${facts.first().first}: texts of one group on one edge: $lefts")
            }
        }
    }

    @Test
    fun `a list of fits takes the column of its group when it is given one, wider than its own labels`() {
        val rows = listOf(FitRow("Past", listOf(Piece("hardlopen"))), FitRow("Liever niet", listOf(Piece("squats"))))
        var own = 0f
        var group = 0f
        run(393, XxxLarge, { FitsList(rows) }) { own = left("hardlopen") }
        run(393, XxxLarge, { FitsList(rows, column = 200.dp) }) { group = left("hardlopen"); assertEquals(left("squats"), group, 0.5f, "both texts on the column's edge") }
        assertTrue(group > own + 20f, "the given column is used: own $own, given $group")
    }

    // ---- B6: two buttons that share a row by weight ----

    @Test
    fun `Annuleren and Opslaan stand side by side and as wide as each other at the default size, one under the other at AX5 on 320 and 393`() {
        val pair: @Composable () -> Unit = {
            GcWeightPair(
                start = { m -> GcButton("Annuleren", {}, m) },
                end = { m -> GcButton("Opslaan", {}, m) },
                endLeadsStack = true,
            )
        }
        for (w in listOf(320, 393)) {
            run(w, null, pair) {
                assertEquals(top("Annuleren"), top("Opslaan"), 1f, "$w default: one row")
                assertTrue(left("Opslaan") > left("Annuleren"), "$w default: Annuleren first")
            }
            run(w, ax5, pair) {
                val (_, cancel) = layoutOf("Annuleren")
                val (_, save) = layoutOf("Opslaan")
                assertEquals(1, cancel.lineCount, "$w AX5: Annuleren is one line, whole")
                assertEquals(1, save.lineCount, "$w AX5: Opslaan is one line")
                assertTrue(top("Opslaan") < top("Annuleren"), "$w AX5: the primary (Opslaan) is on top, Annuleren under it")
                val centres = listOf("Opslaan", "Annuleren").map { node(it).boundsInRoot.center.x }
                assertEquals(centres[0], centres[1], 1f, "$w AX5: both words centred in a full-width button: $centres")
            }
        }
    }

    @Test
    fun `the two screens that share a row of buttons by weight use the pair`() {
        val root = File(System.getProperty("user.dir"), "src/commonMain/kotlin/dev/opencoach/mobile/ui/screens")
        for (f in listOf("food/EntryEditor.kt", "journal/BodyPage.kt")) {
            assertTrue("GcWeightPair(" in File(root, f).readText(), "$f stacks its two buttons at an accessibility size")
        }
    }

    // ---- a range with a dot behind it: no line starts with "·" (found in the Coach settings picture at 393 AX5) ----

    @Test
    fun `no line starts with a dot after a time range at AX5 on 320 and 393 and the text found is the original`() {
        val text = "06:30 – 21:30 · 30 min ruimte rond afspraken"
        for (w in listOf(320, 393)) run(w, ax5, { dev.opencoach.mobile.ui.components.Text(text, style = Gc.type.body) }) {
            val (_, l) = layoutOf(text)
            val shown = l.layoutInput.text.text
            val lines = (0 until l.lineCount).map { shown.substring(l.getLineStart(it), l.getLineEnd(it)).trim() }
            assertTrue(lines.none { it.startsWith("·") }, "$w: no line starts with the dot: $lines")
            assertTrue(lines.size > 1, "$w: it wraps: $lines")
        }
    }

    // ---- B7: SectionHeader's link ----

    @Test
    fun `the link of a section header stands beside its title at the default size and under it, on its left edge, at AX5`() {
        val header: @Composable () -> Unit = { SectionHeader("Laatste training", "Alle 8", {}) }
        run(393, null, header) {
            assertTrue(left("Alle 8 ›") > left("Laatste training"), "default: the link is beside the title")
            assertEquals(top("Laatste training"), top("Alle 8 ›"), 14f, "default: one row")
        }
        for (w in listOf(320, 393)) run(w, ax5, header) {
            val (title, l) = layoutOf("Laatste training")
            assertTrue(top("Alle 8 ›") >= title.boundsInRoot.bottom - 1f, "$w AX5: the link (${top("Alle 8 ›")}) is under the title (bottom ${title.boundsInRoot.bottom}, ${l.lineCount} lines)")
            assertEquals(left("Laatste training"), left("Alle 8 ›"), 1f, "$w AX5: the link on the title's left edge")
        }
    }

    // ---- B7: "Negeren" is a button's word, and starts at the edge ----

    @Test
    fun `Negeren is at most the button size and starts on the left edge of the advice at AX5`() {
        val advice = StrengthAdvice(id = "a1", exerciseKey = "bench", sessionDate = "2026-12-01", fromKg = 60.0, toKg = 62.5)
        val head = Lang.NL.strength.addWeight
        var limit = 0f
        for (w in listOf(320, 393)) run(w, ax5, { limit = Gc.type.button.fontSize.value; AdviceBlock(advice, false, {}, {}, {}) }) {
            assertTrue(size("Negeren") <= limit, "$w: Negeren ${size("Negeren")} over button $limit")
            assertEquals(left(head.take(8), true), left("Negeren"), 1f, "$w: Negeren starts at the edge of the advice, not 12 in")
        }
    }

    // ---- B7: the commit capsule's word is at most the button size ----

    @Test
    fun `the word of the commit capsule is at most the button size at AX5, filled and outlined`() {
        var limit = 0f
        for (w in listOf(320, 393)) {
            run(w, ax5, { limit = Gc.type.button.fontSize.value; CommitCapsule("Opslaan", busy = false, onClick = {}) }) { assertTrue(size("Opslaan") <= limit, "$w: ${size("Opslaan")} over button $limit") }
            run(w, ax5, {
                CompositionLocalProvider(dev.opencoach.mobile.ui.screens.food.LocalCommitOutline provides true) { CommitCapsule("Opslaan", busy = false, onClick = {}) }
            }) { assertTrue(size("Opslaan") <= limit, "$w outline: ${size("Opslaan")} over button $limit") }
        }
    }

    // ---- B8: the mark of a metric stands level with the FIRST line of its name when the name wraps ----

    private fun ComposeUiTest.markAtFirstLine(name: String, what: String) {
        val n = node(name, substring = true)
        val l = mutableListOf<TextLayoutResult>().also { n.config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action?.invoke(it) }.first()
        val first = n.boundsInRoot.top + (l.getLineTop(0) + l.getLineBottom(0)) / 2f
        assertTrue(l.lineCount >= 2, "$what: the name wraps (else the test proves nothing)")
        val mark = onAllNodesWithTag(dev.opencoach.mobile.ui.components.METRIC_MARK_TAG, useUnmergedTree = true).fetchSemanticsNodes().first().boundsInRoot
        val d = n.layoutInfo.density.density
        assertTrue(abs((mark.top + mark.bottom) / 2f - first) <= 2.5f * d, "$what: mark mid ${(mark.top + mark.bottom) / 2f}, first line mid $first")
    }

    @Test
    fun `the mark of a band row stands level with the first line of a name that wraps at AX5 in 320 and 393`() {
        for (w in listOf(320, 393)) run(w, ax5, {
            dev.opencoach.mobile.ui.components.BandRow(
                dev.opencoach.mobile.ui.components.Metric.RHR, " Rustende hartslag gemeten over de hele nacht", "53", "bpm", {}, "gelijk", 0, null,
            )
        }) { markAtFirstLine("Rustende", "$w") }
    }

    // ---- B8: the back arrow stands on the first line of its label, in one text, at an accessibility size ----

    @Test
    fun `the back arrow is part of the label's own text at AX5 so it stands on its first line, and a separate text at the default size`() {
        // Every width from 190 to 300 dp: the word cut through a letter ("Instellinge" / "n") only where the word alone fits but the arrow and the word do not.
        for (w in 190..300 step 5) run(320, ax5, { Box(Modifier.width(w.dp)) { dev.opencoach.mobile.ui.components.BackLabel("Instellingen", {}) } }) {
            val n = node("Instellingen", substring = true)
            val drawn = n.config.getOrNull(SemanticsProperties.Text)?.joinToString("") { it.text }.orEmpty()
            assertTrue(drawn.startsWith(Char(0x2039)), "AX5: one text, the arrow first: $drawn")
            val layout = mutableListOf<TextLayoutResult>().also { n.config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action?.invoke(it) }.first()
            val text = layout.layoutInput.text.text
            // A line ends in a hyphen or a space, never through a letter.
            for (i in 0 until layout.lineCount - 1) {
                val end = layout.getLineEnd(i, visibleEnd = false)
                assertTrue(text[end - 1] == '-' || text[end - 1] == Char(0xAD) || text[end - 1].isWhitespace(), "AX5 width $w: line $i ends inside a word: '${text.substring(0, end)}' of '$text'")
            }
        }
        run(320, null, { dev.opencoach.mobile.ui.components.BackLabel("Instellingen", {}) }) {
            assertEquals("Instellingen", layoutOf("Instellingen").second.layoutInput.text.text, "default: the label alone, the arrow is its own text")
        }
    }

    @Test
    fun `what a screen reader says of the back label is the same at the default size and at AX5`() {
        fun ComposeUiTest.spoken(): String {
            val n = onAllNodes(androidx.compose.ui.test.hasClickAction()).fetchSemanticsNodes().first()
            return n.config.getOrNull(SemanticsProperties.Text)?.joinToString("") { it.text }.orEmpty()
        }
        var plain = ""
        run(320, null, { dev.opencoach.mobile.ui.components.BackLabel("Instellingen", {}) }) { plain = spoken() }
        assertEquals("‹ Instellingen", plain, "default: the arrow and the label, with a plain space")
        run(320, ax5, { dev.opencoach.mobile.ui.components.BackLabel("Instellingen", {}) }) { assertEquals(plain, spoken(), "AX5 reads the same, no no-break space") }
    }

    // ---- B7: Week's range line is the plain text at the default size ----

    @Test
    fun `the range line of Week is its plain text at the default size, no no-break space put in`() {
        val status = ApiJson.decodeFromString<Status>(File(System.getProperty("gc.fixtures") ?: "../shared/src/commonTest/fixtures", "adr20-status-watch.json").readText())
        val range = checkNotNull(WeekText.page(status, Lang.NL)).range
        assertTrue(range.isNotEmpty() && '·' in range, "the fixture has a range line with a dot: $range")
        run(393, null, { WeekPage(status, {}, {}, {}) }) {
            // The range "16 – 22 nov" is bound whole at every size (#283); the dot is not: plain spaces around it, no no-break space (U+00A0).
            // The node is found by its first words (the search text is not the thing under test); the drawn text is compared with the plain text.
            val n = node(range.take(8), substring = true)
            val out = mutableListOf<TextLayoutResult>().also { n.config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action?.invoke(it) }
            val drawn = out.first().layoutInput.text.text
            // The date range itself is bound at every size (no-break spaces and an invisible format mark, #283); with those read as what they are
            // the drawn text is the plain text, so the dot added nothing. The dot's own spaces are checked below.
            assertEquals(range, drawn.filterNot { it.category == CharCategory.FORMAT }.replace(Char(0xA0), ' '), "the drawn range line is the plain text at the default size")
            val dot = drawn.indexOf('·')
            assertEquals(" · ", drawn.substring(dot - 1, dot + 2), "the dot has plain spaces around it as drawn: $drawn")
        }
    }
}
