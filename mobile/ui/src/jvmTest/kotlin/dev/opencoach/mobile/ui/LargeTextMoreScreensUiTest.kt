package dev.opencoach.mobile.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import androidx.compose.ui.text.TextLayoutResult
import dev.opencoach.mobile.i18n.Lang
import dev.opencoach.mobile.i18n.days
import dev.opencoach.mobile.state.DaysBrowser
import dev.opencoach.mobile.state.LoadState
import dev.opencoach.mobile.text.TextFit
import dev.opencoach.mobile.ui.screens.coach.ExerciseScreen
import dev.opencoach.mobile.ui.screens.days.DayDetail
import dev.opencoach.mobile.ui.screens.days.ReceiptTags
import dev.opencoach.mobile.ui.screens.food.Stepper
import dev.opencoach.mobile.ui.screens.plan.CoachChatScreen
import dev.opencoach.mobile.ui.screens.settings.WorkoutEditPage
import dev.opencoach.mobile.ui.screens.settings.WorkoutSettingsTags
import dev.opencoach.mobile.ui.screens.today.AllNumbersPage
import dev.opencoach.mobile.ui.theme.PlatformA11y
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** #323: the pages first looked at with the largest text on 2026-12-25 (their pictures: `LargeTextMoreScreensSnapshotTest`), at 320 and AX5. */
@OptIn(ExperimentalTestApi::class)
class LargeTextMoreScreensUiTest {
    private val fixtures = File(System.getProperty("gc.fixtures") ?: "../shared/src/commonTest/fixtures")

    private fun fixture(name: String) = File(fixtures, "$name.json").readText()

    /** A text as it is drawn: its lines, without what the layer adds, where it stands and how wide its first line is. */
    private class Drawn(val lines: List<String>, val at: Rect, val width: Float) {
        val text = lines.joinToString("") { it.replace(TextFit.DRAWN, "").replace(TextFit.JOINER, "").replace(TextFit.NBSP, ' ').replace('\n', ' ') }
    }

    private fun page(
        routes: Map<String, String> = emptyMap(), body: @Composable (AppHost) -> Unit, a11y: PlatformA11y? = PlatformA11y.Ax5, width: Int = 320, check: ComposeUiTest.() -> Unit,
    ) = runDesktopComposeUiTest(width, 16_000) {
        setContent { PageHost(routes.toMutableMap(), mutableListOf(), emptyMap(), {}, a11y = a11y, page = body) }
        check()
    }

    private fun ComposeUiTest.drawn(root: SemanticsNode = onRoot(useUnmergedTree = true).fetchSemanticsNode()): List<Drawn> {
        val all = mutableListOf<Drawn>()
        fun walk(n: SemanticsNode) {
            val out = mutableListOf<TextLayoutResult>()
            n.config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action?.invoke(out)
            // Up to the start of the next line: a break the text has itself stays in its line.
            out.forEach { r ->
                val starts = (0 until r.lineCount).map { r.getLineStart(it) } + r.layoutInput.text.length
                all += Drawn(starts.zipWithNext().map { (a, b) -> r.layoutInput.text.text.substring(a, b) }, n.boundsInRoot, r.getLineRight(0) - r.getLineLeft(0))
            }
            n.children.forEach(::walk)
        }
        walk(root)
        return all
    }

    private fun ComposeUiTest.waitFor(text: String) = waitUntil(timeoutMillis = 10_000) { drawn().any { text in it.text } }.also { waitForIdle() }

    private fun ComposeUiTest.first(text: String): Drawn = checkNotNull(drawn().firstOrNull { it.text.trim() == text }) { "no \"$text\" in ${drawn().map { it.text }}" }

    /** No line ends inside a word or a number without a hyphen that says so. */
    private fun assertWordsWhole(all: List<Drawn>) {
        assertTrue(all.isNotEmpty(), "there are texts")
        all.forEach { t ->
            t.lines.zipWithNext().forEach { (a, b) ->
                assertTrue(!(a.last().isLetterOrDigit() && b.first().isLetterOrDigit()), "a line ends inside a word: ${t.lines}")
            }
        }
    }

    private fun day(a11y: PlatformA11y? = PlatformA11y.Ax5, width: Int = 320, check: ComposeUiTest.() -> Unit) = page(a11y = a11y, width = width, body = { h ->
        val scope = rememberCoroutineScope()
        val browser = remember { DaysBrowser(scope, h.stores.api) }
        LaunchedEffect(browser) { browser.start() }
        DayDetail(browser, null)
    }) {
        waitFor("Samen")
        check()
    }

    @Test
    fun `the day keeps its numbers whole, with the sum under its word`() = day {
        assertWordsWhole(drawn())
        val sum = first("Samen")
        val total = drawn().first { it.text.endsWith("van 100") }
        assertTrue(total.at.top >= sum.at.bottom, "the total stands under Samen: ${sum.at}, ${total.at}")
        assertEquals(sum.at.left, total.at.left, 1f)
    }

    @Test
    fun `an entry of the score's key is one text, its value whole at the end`() = day {
        val items = onAllNodesWithTag(ReceiptTags.LEGEND_TEXT, useUnmergedTree = true).fetchSemanticsNodes().map { drawn(it).single() }
        assertEquals(listOf("Slaap 19,2", "HRV 13,7", "Rusthartslag 8,9", "Body Battery 5,4", "Belasting 10"), items.map { it.text.trim() })
        listOf("19,2", "13,7", "8,9", "5,4", "10").zip(items).forEach { (value, i) -> assertTrue(i.lines.last().contains(value), "the value is whole on the last line: ${i.lines}") }
        assertEquals(1, items.map { it.at.left }.distinct().size, "one left edge")
    }

    @Test
    fun `at the usual size the day keeps its rows`() = day(a11y = null, width = 393) {
        val sum = first("Samen")
        val total = drawn().first { it.text.endsWith("van 100") && it.at.top >= sum.at.top - 20f }
        assertTrue(total.at.left >= sum.at.right && total.at.top < sum.at.bottom, "the total beside Samen: ${sum.at}, ${total.at}")
        assertTrue(onAllNodesWithTag(ReceiptTags.LEGEND_TEXT, useUnmergedTree = true).fetchSemanticsNodes().isEmpty(), "name and value of the key are two texts")
        assertTrue(onAllNodesWithTag(ReceiptTags.LEGEND_ITEM, useUnmergedTree = true).fetchSemanticsNodes().size == 5, "the key has its five entries")
        // The key of the chart: the typed space after its sign, and its three entries as before.
        val key = Lang.NL.days.let { listOf(it.keyAverage, it.keyNight, it.keyNormal) }.map { w -> checkNotNull(drawn().firstOrNull { it.text == " $w" }) { "no \" $w\"" } }
        assertTrue(key[0].at.right < key[1].at.left && key[0].at.top == key[1].at.top, "average and night in one row: ${key.map { it.at }}")
    }

    private fun numbers(check: ComposeUiTest.() -> Unit) = page(body = { h ->
        val status = h.stores.today.status.state.collectAsState().value
        (status as? LoadState.Data)?.let { AllNumbersPage(h.stores.today, it.value) {} }
    }) {
        waitFor("van 100")
        check()
    }

    @Test
    fun `Alle cijfers has van 100 on one line and the three thresholds under each other`() = numbers {
        assertEquals(1, first("van 100").lines.size)
        val steps = listOf("onder 50", "50–74", "75+").map { w -> drawn().first { it.text.startsWith(w) } }
        steps.zipWithNext().forEach { (a, b) -> assertTrue(b.at.top >= a.at.bottom, "under each other: ${a.at}, ${b.at}") }
        assertEquals(1, steps.map { it.at.left }.distinct().size, "one left edge")
        assertWordsWhole(drawn())
    }

    @Test
    fun `a heading with a mark starts each line at one edge`() = numbers {
        val head = drawn().first { it.text.trim().startsWith("Herstel") }
        assertTrue(head.lines.size > 1 && head.lines.none { it.startsWith(" ") }, "no typed space before the first line: ${head.lines}")
    }

    @Test
    fun `the form of a workout has its buttons under each other, each word whole`() = page(
        mapOf("/api/workouts/templates" to fixture("adr26-workout-templates"), "/api/workouts/templates/1" to fixture("adr26-workout-template")),
        { h -> WorkoutEditPage(h.stores.builder, 1L, onBack = {}) },
    ) {
        waitUntil(timeoutMillis = 10_000) { onAllNodesWithTag(WorkoutSettingsTags.CANCEL).fetchSemanticsNodes().isNotEmpty() }
        waitForIdle()
        fun at(tag: String) = onNodeWithTag(tag, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        assertTrue(at(WorkoutSettingsTags.CANCEL).top >= at(WorkoutSettingsTags.SAVE).bottom, "Annuleren under Opslaan")
        assertTrue(at(WorkoutSettingsTags.DROP_PREFIX + 1).top >= at(WorkoutSettingsTags.UP_PREFIX + 1).bottom, "the remove verb under the arrows")
        assertWordsWhole(drawn())
    }

    @Test
    fun `the number of a step has air before its sentence`() = page(body = { h ->
        ExerciseScreen(h.stores.body, "Seated_Floor_Hamstring_Stretch|hamstring-inner-right") {}
    }) {
        waitFor("Ga op een")
        val number = first("1")
        val sentence = drawn().first { it.text.startsWith("Ga op een") }
        assertTrue(sentence.at.left - (number.at.left + number.width) >= 8f, "8 between ${number.at} and ${sentence.at}, the digit is ${number.width} wide")
    }

    @Test
    fun `half a portion stands on one line between its buttons`() = page(body = { Stepper("Porties", "10,5", true, {}, {}) }) {
        waitFor("10,5")
        assertEquals(1, first("10,5").lines.size)
    }

    @Test
    fun `the coach chat breaks a word only with a hyphen, an evening after its day`() = page(body = { h ->
        CoachChatScreen(h.stores.chat, h.stores.plan, h.stores.coach, onBack = null, onOpenSettings = {})
    }) {
        waitFor("bezet")
        assertWordsWhole(drawn())
        assertTrue(drawn().any { t -> t.lines.first() == "Woensdag" + TextFit.DRAWN }, "Woensdag-avond: ${drawn().map { it.lines }}")
    }
}
