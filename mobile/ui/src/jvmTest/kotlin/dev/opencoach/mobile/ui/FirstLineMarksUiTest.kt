package dev.opencoach.mobile.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import dev.opencoach.mobile.i18n.whatWorks
import dev.opencoach.mobile.ui.components.GcListItem
import dev.opencoach.mobile.ui.screens.food.VERB_CHEVRON_TAG
import dev.opencoach.mobile.ui.screens.food.Verb
import dev.opencoach.mobile.ui.screens.insights.HOW_SIGN_TAG
import dev.opencoach.mobile.ui.screens.insights.HowToRead
import dev.opencoach.mobile.ui.screens.insights.LegendGlyph
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import androidx.compose.ui.text.TextLayoutResult
import dev.opencoach.mobile.api.ApiJson
import dev.opencoach.mobile.api.Home
import dev.opencoach.mobile.api.InsightsResponse
import dev.opencoach.mobile.api.MealSlot
import dev.opencoach.mobile.api.OpenCoachApi
import dev.opencoach.mobile.api.WorkoutSummary
import dev.opencoach.mobile.i18n.Lang
import dev.opencoach.mobile.i18n.auth
import dev.opencoach.mobile.settings.AppSettings
import dev.opencoach.mobile.settings.InMemoryStore
import dev.opencoach.mobile.text.WhatWorksText
import dev.opencoach.mobile.ui.components.METRIC_MARK_TAG
import dev.opencoach.mobile.ui.components.Metric
import dev.opencoach.mobile.ui.screens.days.VerloopScreen
import dev.opencoach.mobile.ui.screens.days.VerloopTags
import dev.opencoach.mobile.ui.screens.food.RECENT_SLOT_MENU
import dev.opencoach.mobile.ui.screens.food.RecentSlotMenu
import dev.opencoach.mobile.ui.screens.insights.EffectHeadline
import dev.opencoach.mobile.ui.screens.login.CHECKING_SPINNER_TAG
import dev.opencoach.mobile.ui.screens.login.CheckingFrame
import dev.opencoach.mobile.ui.screens.workouts.SLOPE_NAME_TAG
import dev.opencoach.mobile.ui.screens.workouts.SlopePlot
import dev.opencoach.mobile.ui.screens.workouts.SlopePlotRow
import dev.opencoach.mobile.ui.screens.workouts.WORKOUT_ROW_CHEVRON_TAG
import dev.opencoach.mobile.ui.screens.workouts.WorkoutRow
import dev.opencoach.mobile.ui.screens.workouts.slopeHeadTag
import dev.opencoach.mobile.ui.snapshot.Snapshots
import dev.opencoach.mobile.ui.snapshot.XxxLarge
import dev.opencoach.mobile.ui.theme.Gc
import dev.opencoach.mobile.ui.theme.GcTheme
import dev.opencoach.mobile.ui.theme.PlatformA11y
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * #323, the last round (system.md 15.2): a mark, an arrow, a spinner or a short word beside a text that wraps stands at the text's FIRST line; the word in
 * the meal picker's box is no larger than a button's; the slope chart's headings have one size and its names one left edge.
 */
@OptIn(ExperimentalTestApi::class)
class FirstLineMarksUiTest {
    private val ax5 = PlatformA11y.Ax5

    private fun run(width: Int, a11y: PlatformA11y?, body: @Composable () -> Unit, check: ComposeUiTest.() -> Unit) =
        runDesktopComposeUiTest(width, 3000) {
            setContent {
                GcTheme(regular = false, darkOverride = false, a11yOverride = a11y) { CompositionLocalProvider(LocalLang provides Lang.NL) { Column { body() } } }
            }
            waitForIdle()
            check()
        }

    private fun ComposeUiTest.tagged(tag: String): List<SemanticsNode> = onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes()

    private fun layoutOrNull(n: SemanticsNode): TextLayoutResult? {
        val out = mutableListOf<TextLayoutResult>()
        n.config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action?.invoke(out)
        return out.firstOrNull()
    }

    private fun texts(n: SemanticsNode): List<SemanticsNode> = (if (layoutOrNull(n) != null) listOf(n) else emptyList()) + n.children.flatMap { texts(it) }

    private fun spoken(n: SemanticsNode): String = n.config.getOrNull(SemanticsProperties.Text)?.joinToString("") { it.text }.orEmpty()

    /** The drawn text node that starts with [start]. */
    private fun ComposeUiTest.textNode(start: String): SemanticsNode =
        checkNotNull(texts(onRoot(useUnmergedTree = true).fetchSemanticsNode()).firstOrNull { spoken(it).startsWith(start) }) { "no text $start" }

    private fun middle(n: SemanticsNode): Float = n.positionInRoot.y + n.size.height / 2f

    private fun firstLine(n: SemanticsNode): Float = checkNotNull(layoutOrNull(n)).let { l -> n.positionInRoot.y + (l.getLineTop(0) + l.getLineBottom(0)) / 2f }

    private fun assertAtFirstLine(mark: SemanticsNode, text: SemanticsNode, where: String) {
        assertTrue(checkNotNull(layoutOrNull(text)).lineCount > 1, "$where: the text wraps, or this proves nothing")
        assertTrue(abs(middle(mark) - firstLine(text)) <= 3f, "$where: the mark (${middle(mark)}) stands at the first line (${firstLine(text)})")
    }

    @Test
    fun `the word in the box of the meal picker is at most button at AX5 and is the usual one at the default size`() {
        for (selected in listOf(MealSlot.BREAKFAST, null)) {
            for (w in listOf(320, 393)) {
                var button = 0f
                run(w, ax5, { button = Gc.type.button.fontSize.value; RecentSlotMenu(selected, missing = false, asks = 0) {} }) {
                    val word = texts(tagged(RECENT_SLOT_MENU).single()).single()
                    val size = checkNotNull(layoutOrNull(word)).layoutInput.style.fontSize.value
                    assertTrue(size <= button, "$w $selected: $size over button $button")
                }
            }
            var usual = 0f
            run(393, null, { usual = Gc.type.subhead.fontSize.value; RecentSlotMenu(selected, missing = false, asks = 0) {} }) {
                assertEquals(usual, checkNotNull(layoutOrNull(texts(tagged(RECENT_SLOT_MENU).single()).single())).layoutInput.style.fontSize.value)
            }
        }
    }

    @Test
    fun `the spinner of the connection check stands at the first line of its words at AX5`() {
        val settings = AppSettings(InMemoryStore(mapOf(AppSettings.SERVER_URL to "http://thuis.nl", AppSettings.LANG to "nl")))
        runDesktopComposeUiTest(320, 3000) {
            setContent {
                GcTheme(regular = false, darkOverride = false, a11yOverride = ax5) {
                    CompositionLocalProvider(LocalLang provides Lang.NL) { CheckingFrame(unreachable = false, invalidUrl = false, settings, {}, {}) }
                }
            }
            waitUntil(timeoutMillis = 5_000) { tagged(CHECKING_SPINNER_TAG).isNotEmpty() }
            assertAtFirstLine(tagged(CHECKING_SPINNER_TAG).single(), textNode(Lang.NL.auth.checking("thuis.nl")), "320")
        }
    }

    private fun cards() = WhatWorksText.build(
        ApiJson.decodeFromString(InsightsResponse.serializer(), CheckinHarness.read("insights")),
        ApiJson.decodeFromString(Home.serializer(), CheckinHarness.read("home")).painPatterns, Lang.NL,
    ).ranked

    @Test
    fun `the mark of an effect stands at the first line of its headline at AX5`() {
        val e = cards().first()
        for (w in listOf(320, 393)) run(w, ax5, { EffectHeadline(e, withWhen = true) }) {
            assertAtFirstLine(tagged(METRIC_MARK_TAG).single(), textNode(e.headline), "$w")
        }
    }

    @Test
    fun `the three signs of Zo lees je een kaart stand at the first line of sentences of one size at AX5`() {
        val words = Lang.NL.whatWorks
        for (w in listOf(320, 393)) run(w, ax5, { HowToRead(words, startOpen = true) }) {
            val sizes = listOf(LegendGlyph.MEAN to words.howMean, LegendGlyph.BAND to words.howBand, LegendGlyph.COUNT to words.howCount).map { (glyph, sentence) ->
                val text = textNode(sentence)
                assertAtFirstLine(tagged(HOW_SIGN_TAG + glyph.name).single(), text, "$w $glyph")
                checkNotNull(layoutOrNull(text)).layoutInput.style.fontSize.value
            }
            assertEquals(1, sizes.distinct().size, "$w: one size: $sizes")
        }
    }

    @Test
    fun `the chevron of a verb and the mark of a list row stand at the first line of words that wrap at AX5`() {
        val words = "Ander product kiezen voor dit onderdeel"
        run(320, ax5, { Verb(words, expanded = false) {} }) { assertAtFirstLine(tagged(VERB_CHEVRON_TAG).single(), textNode(words), "verb") }
        val name = "Hardlopen in het bos"
        run(320, ax5, { GcListItem(name, leading = { Box(Modifier.size(12.dp).testTag("mark")) }) }) { assertAtFirstLine(tagged("mark").single(), textNode(name), "list row") }
    }

    @Test
    fun `the mark and the arrow of a workout row stand at the first line of a name that wraps at AX5`() {
        val workout = WorkoutSummary(id = 1, typeKey = "indoor_cycling", startTime = "2026-12-01T08:00:00Z", startTimeLocal = "2026-12-01T09:00:00", durationSeconds = 3600.0, trainingLoad = 90.0)
        run(320, ax5, { WorkoutRow(workout, on = false, chevron = true) {} }) {
            val name = texts(onRoot(useUnmergedTree = true).fetchSemanticsNode()).first()
            assertAtFirstLine(tagged(dev.opencoach.mobile.ui.screens.workouts.SPORT_BAR_TAG).single(), name, "bar")
            assertAtFirstLine(tagged(WORKOUT_ROW_CHEVRON_TAG).single(), name, "arrow")
        }
    }

    @Test
    fun `at AX5 the headings of the slope chart have one size and a name of two lines has one left edge`() {
        val row = SlopePlotRow(Metric.RHR, "Rusthartslag", 58.0, 60.0, 59.0, false, 55.0, 65.0)
        for (w in listOf(240, 288, 361)) run(w, ax5, { SlopePlot(listOf(row), "voor", "ochtend 1", "ochtend 2", { it?.toString() ?: "-" }, "x") }) {
            val sizes = (0..2).map { checkNotNull(layoutOrNull(tagged(slopeHeadTag(it)).single())).layoutInput.style.fontSize.value }
            assertEquals(1, sizes.distinct().size, "$w: one size: $sizes")
            val name = checkNotNull(layoutOrNull(tagged(SLOPE_NAME_TAG).single()))
            val lefts = (0 until name.lineCount).map { name.getLineLeft(it) }
            assertTrue(lefts.all { abs(it - lefts.first()) < 0.5f }, "$w: one left edge: $lefts")
            assertTrue(!name.layoutInput.text.text.startsWith(" "), "$w: no space stands before the first line")
        }
    }

    @Test
    fun `at xxxl the word of a week on Verloop stands at the first line of a title that wraps`() {
        runDesktopComposeUiTest(393, 6000) {
            setContent {
                val scope = rememberCoroutineScope()
                val pair = remember {
                    val settings = AppSettings(InMemoryStore(mapOf(AppSettings.SERVER_URL to "http://fixtures", AppSettings.LANG to "nl")))
                    val api = OpenCoachApi("http://fixtures", Snapshots.fixtureClient("adr-t4-morning-healing"))
                    AppHost(settings, { api }, scope, todayDate = { "2026-12-01" }, minuteOfDay = { 12 * 60 }) to api
                }
                GcTheme(regular = false, darkOverride = false, a11yOverride = XxxLarge) {
                    CompositionLocalProvider(LocalLang provides Lang.NL, LocalNativeNav provides NativeNav({ _, _ -> }, {})) {
                        VerloopScreen(pair.first.stores.today, pair.second, regular = false, onSettings = {}, onOpenDay = {})
                    }
                }
            }
            waitUntil(timeoutMillis = 10_000) { tagged(VerloopTags.WEEK_VERDICT).isNotEmpty() }
            waitForIdle()
            val wrapped = tagged(VerloopTags.WEEK).mapNotNull { week ->
                val title = texts(week).first()
                val word = texts(week).firstOrNull { it.config.getOrNull(SemanticsProperties.TestTag) == VerloopTags.WEEK_VERDICT }
                if (word != null && checkNotNull(layoutOrNull(title)).lineCount > 1) title to word else null
            }
            assertTrue(wrapped.isNotEmpty(), "some week title wraps at xxxl, or this proves nothing")
            wrapped.forEach { (title, word) -> assertTrue(abs(firstLine(word) - firstLine(title)) <= 2f, "${spoken(word)} at ${firstLine(word)}, the title's first line at ${firstLine(title)}") }
        }
    }
}
