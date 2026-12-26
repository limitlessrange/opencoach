package dev.opencoach.mobile.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.dp
import dev.opencoach.mobile.api.ApiJson
import dev.opencoach.mobile.api.OpenCoachApi
import dev.opencoach.mobile.api.Status
import dev.opencoach.mobile.api.WeekResponse
import dev.opencoach.mobile.i18n.Lang
import dev.opencoach.mobile.settings.AppSettings
import dev.opencoach.mobile.settings.InMemoryStore
import dev.opencoach.mobile.text.PlanText
import dev.opencoach.mobile.ui.CheckinHarness.read
import dev.opencoach.mobile.ui.components.DISCLOSURE_ARROW_TAG
import dev.opencoach.mobile.ui.components.LocalTextLayoutProbe
import dev.opencoach.mobile.ui.components.PeriodAndKey
import dev.opencoach.mobile.ui.components.Text
import dev.opencoach.mobile.ui.components.sidebarWidth
import dev.opencoach.mobile.ui.screens.plan.PastRow
import dev.opencoach.mobile.ui.screens.plan.StripAxis
import dev.opencoach.mobile.ui.screens.plan.stripAxisHeight
import dev.opencoach.mobile.ui.screens.today.TodayScreen
import dev.opencoach.mobile.ui.screens.today.TodayTags
import dev.opencoach.mobile.ui.screens.today.WeekPage
import dev.opencoach.mobile.ui.snapshot.BehindNormal
import dev.opencoach.mobile.ui.snapshot.Snapshots
import dev.opencoach.mobile.ui.theme.Gc
import dev.opencoach.mobile.ui.theme.GcTheme
import dev.opencoach.mobile.ui.theme.PlatformA11y
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * #323 (system.md 15.2): positions and sizes the first design review of large text asked for: the past day's arrow at its first line, the hours' height,
 * the key under the period, the last 8 weeks as one list, the name and push word of the evidence rows at one size, the VO2 max label level with its dot.
 * Measured boxes only. Synthetic fixtures.
 */
@OptIn(ExperimentalTestApi::class)
class FixRound323UiTest {
    private fun ComposeUiTest.tagged(tag: String) = onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes()

    @Composable
    private fun Themed(width: Int, a11y: PlatformA11y?, probe: ((String, TextLayoutResult) -> Unit)? = null, content: @Composable () -> Unit) {
        GcTheme(regular = false, darkOverride = false, a11yOverride = a11y) {
            CompositionLocalProvider(LocalLang provides Lang.NL, LocalTextLayoutProbe provides probe) { Box(Modifier.width(width.dp)) { content() } }
        }
    }

    private val ax5 = PlatformA11y.Ax5

    // ---- the past day's arrow ----

    @Test
    fun `at the largest size the arrow of a past day stands at the first line, the day, not halfway down the three`() {
        val day = ApiJson.decodeFromString(WeekResponse.serializer(), read("plan-week-accepted")).days[1]
        runDesktopComposeUiTest(393, 1200) {
            setContent { Themed(353, ax5) { PastRow(day, false, false, true) {} } }
            waitForIdle()
            val arrow = tagged(DISCLOSURE_ARROW_TAG).single().boundsInRoot
            val dayWord = onAllNodesWithText(PlanText.dayShort(day.date, Lang.NL), useUnmergedTree = true).fetchSemanticsNodes().first().boundsInRoot
            assertEquals(dayWord.center.y, arrow.center.y, 3f * density.density, "the arrow ${arrow.center.y} is level with the day ${dayWord.center.y}")
        }
    }

    @Test
    fun `at the usual size the arrow of a past day is as it was, in the middle of the row`() {
        val day = ApiJson.decodeFromString(WeekResponse.serializer(), read("plan-week-accepted")).days[1]
        runDesktopComposeUiTest(393, 1200) {
            setContent { Themed(353, null) { PastRow(day, false, false, true) {} } }
            waitForIdle()
            val arrow = tagged(DISCLOSURE_ARROW_TAG).single().boundsInRoot
            val row = onAllNodes(androidx.compose.ui.test.hasClickAction(), useUnmergedTree = true).fetchSemanticsNodes().first().boundsInRoot
            assertEquals(row.center.y, arrow.center.y, 1.5f * density.density, "centred in its row")
        }
    }

    // ---- the hours above the first strip ----

    @Test
    fun `the height of the hours is 16 at the default size and its line plus 4 once the text is larger, never less than 16`() {
        assertEquals(16.dp, stripAxisHeight(14.dp, larger = false))
        assertEquals(16.dp, stripAxisHeight(20.dp, larger = false))
        assertEquals(16.dp, stripAxisHeight(8.dp, larger = true))
        assertEquals(24.dp, stripAxisHeight(20.dp, larger = true))
    }

    @Test
    fun `the hours above the first strip have 16 at the default size and their own line plus 4 at the largest`() {
        for (a11y in listOf(null, ax5)) runDesktopComposeUiTest(393, 400) {
            var linePx = 0f
            setContent {
                Themed(353, a11y) {
                    linePx = with(androidx.compose.ui.platform.LocalDensity.current) { Gc.type.chart.lineHeight.toPx() }
                    StripAxis(6 to 22, Modifier.testTag("axis"))
                }
            }
            waitForIdle()
            val axis = tagged("axis").single().boundsInRoot
            if (a11y == null) assertEquals(16f * density.density, axis.height, 0.5f, "exactly 16 at the default size")
            else assertTrue(axis.height >= linePx + 4f * density.density - 0.5f, "the axis ${axis.height} holds its line $linePx plus 4")
        }
    }

    // ---- the key under its period ----

    @Test
    fun `a chart's key stands beside its period at the usual size and under it at an accessibility size`() {
        for ((a11y, under) in listOf(null to false, ax5 to true)) runDesktopComposeUiTest(393, 800) {
            setContent { Themed(353, a11y) { PeriodAndKey("laatste 4 weken", periodModifier = Modifier.testTag("period")) { Text("je normaal", style = Gc.type.chartKey, modifier = Modifier.testTag("key")) } } }
            waitForIdle()
            val period = tagged("period").single().boundsInRoot
            val key = tagged("key").single().boundsInRoot
            if (under) {
                assertTrue(key.top >= period.bottom - 1f, "under: $key $period")
                assertEquals(period.left, key.left, 1f, "at the period's edge")
            } else assertTrue(key.top < period.bottom && period.top < key.bottom, "beside: $key $period")
        }
    }

    // ---- the last 8 weeks and the evidence rows ----

    private fun week(width: Int, a11y: PlatformA11y?): Map<String, TextLayoutResult> {
        val seen = mutableMapOf<String, TextLayoutResult>()
        runDesktopComposeUiTest(width, 9000) {
            val status = ApiJson.decodeFromString<Status>(read("adr20-status-watch"))
            setContent { Themed(width, a11y, { name, l -> seen[name] = l }) { WeekPage(status, {}, {}, {}) } }
            waitForIdle()
        }
        return seen
    }

    private fun TextLayoutResult.size() = layoutInput.style.fontSize.value

    @Test
    fun `at the largest size the last 8 weeks are one list with each range whole on one line and no dot and one size for every week`() {
        for (width in listOf(320, 393)) {
            val seen = week(width, ax5)
            val ranges = seen.filterKeys { it.startsWith("range:") }
            val names = seen.filterKeys { it.startsWith("week:") }
            val words = seen.filterKeys { it.startsWith("word:") }
            assertEquals(8, ranges.size, "$width: eight weeks")
            assertEquals(8, words.size)
            ranges.forEach { (key, l) -> assertEquals(1, l.lineCount, "$width $key: the range is on one line (${l.layoutInput.text.text})") }
            names.values.forEach { l -> assertTrue(!l.layoutInput.text.text.contains('·'), "$width: no dot between the parts: ${l.layoutInput.text.text}") }
            val sizes = (names + ranges + words).values.map { it.size() }.distinct()
            assertEquals(1, sizes.size, "$width: one size for all three parts of every week: $sizes")
        }
    }

    @Test
    fun `at the usual size the week list is one line a week with its dot`() {
        val seen = week(393, null)
        assertEquals(8, seen.filterKeys { it.startsWith("week:") }.size)
        assertEquals(0, seen.filterKeys { it.startsWith("range:") }.size, "no stacked parts")
        assertTrue(seen.filterKeys { it.startsWith("week:") }.values.all { it.layoutInput.text.text.contains('·') })
    }

    @Test
    fun `at the largest size every name and word of Wat meetelt is one size for the whole list, in NL and EN, and the sentence under it is not larger`() {
        var detailsSeen = 0
        for (fixture in listOf("adr20-status-watch", "adr20-status-fitter", "adr20-status-stable", "adr20-status-new", "adr20-status-early-watch")) for (lang in listOf(Lang.NL, Lang.EN)) for (width in listOf(320, 393)) {
            val seen = mutableMapOf<String, TextLayoutResult>()
            runDesktopComposeUiTest(width, 9000) {
                val status = ApiJson.decodeFromString<Status>(read(fixture))
                setContent {
                    GcTheme(regular = false, darkOverride = false, a11yOverride = ax5) {
                        CompositionLocalProvider(LocalLang provides lang, LocalTextLayoutProbe provides { n, l -> seen[n] = l }) { Box(Modifier.width(width.dp)) { WeekPage(status, {}, {}, {}) } }
                    }
                }
                waitForIdle()
            }
            val where = "$fixture ${lang.name} $width"
            val named = seen.filterKeys { it.startsWith("name:") || it.startsWith("push:") }
            assertTrue(named.isNotEmpty(), "$where: evidence rows are drawn")
            assertEquals(1, named.values.map { it.size() }.distinct().size, "$where: one size for all names and all words: ${named.mapValues { it.value.size() }}")
            val bodies = seen.filterKeys { it.startsWith("text:") }.values
            assertTrue(bodies.all { it.size() <= named.values.first().size() + 0.01f }, "$where: the sentence is not larger than the names: ${bodies.map { it.size() }} against ${named.values.first().size()}")
            // F4: the third line (the detail of a load row) is not larger than the names either.
            val details = seen.filterKeys { it.startsWith("detail:") }.values
            assertTrue(details.all { it.size() <= named.values.first().size() + 0.01f }, "$where: the detail is not larger than the names: ${details.map { it.size() }} against ${named.values.first().size()}")
            detailsSeen += details.size
        }
        assertTrue(detailsSeen > 0, "some fixture has a detail line, or the check above proves nothing")
    }

    @Test
    fun `at the largest size the name and the word of an evidence row are one size`() {
        for (width in listOf(320, 393)) {
            val seen = week(width, ax5)
            val names = seen.filterKeys { it.startsWith("name:") }
            val pushes = seen.filterKeys { it.startsWith("push:") }
            assertTrue(names.isNotEmpty() && pushes.isNotEmpty(), "rows with a word: ${names.keys} ${pushes.keys}")
            pushes.forEach { (key, l) -> assertEquals(names.getValue(key.replace("push:", "name:")).size(), l.size(), 0.01f, "$width $key") }
        }
    }

    // ---- the VO2 max label ----

    @Test
    fun `the end label of the VO2 max chart stands level with its dot, not in the middle of the plot`() {
        val json = BehindNormal.json()
        val vo2 = ApiJson.decodeFromString<Status>(json).performing.fitness.vo2max ?: error("a fixture with VO2 max")
        val values = vo2.series.map { it.value }
        val first = values.first { it != null } ?: error("first")
        // The scale the chart draws with (one function: the test does not hold a copy of the formula).
        val frac = dev.opencoach.mobile.ui.screens.today.Vo2Scale(values, first).fracFromTop(values.last { it != null } ?: first)
        for (a11y in listOf(null, ax5)) runDesktopComposeUiTest(393, 3200) {
            setContent {
                val scope = rememberCoroutineScope()
                val h = remember {
                    val store = InMemoryStore(mapOf(AppSettings.SERVER_URL to "http://fixtures", AppSettings.LANG to "nl"))
                    val api = OpenCoachApi("http://fixtures", Snapshots.fixtureClient("status", routes = mapOf("/api/status" to json)))
                    AppHost(AppSettings(store), { api }, scope, todayDate = { "2026-12-01" }, minuteOfDay = { 12 * 60 })
                }
                GcTheme(regular = false, darkOverride = false, a11yOverride = a11y) {
                    CompositionLocalProvider(LocalLang provides Lang.NL, LocalNativeNav provides NativeNav({ _, _ -> }, {}), LocalInitialDetail provides "presteren", LocalBottomClearance provides 99.dp) {
                        val s = h.stores
                        TodayScreen(s.today, h.settings.jargon, {}, {}, regular = false, strength = s.strength, body = s.body, plan = s.plan, food = s.food, foodAdd = s.foodAdd, garmin = s.garmin, coach = s.coach, prefs = h.settings.today)
                    }
                }
            }
            waitUntil(timeoutMillis = 10_000) { tagged(TodayTags.VO2_END).isNotEmpty() }
            waitForIdle()
            val chart = tagged(TodayTags.VO2_CHART).single().boundsInRoot
            val label = tagged(TodayTags.VO2_END).single().boundsInRoot
            val want = (chart.top + frac * chart.height).coerceIn(chart.top + label.height / 2, chart.bottom - label.height / 2)
            assertEquals(want, label.center.y, 2f, "${a11y?.accessibilitySize}: the label ${label.center.y} is level with the dot $want (frac $frac in $chart)")
            // N4: the key "gelijk" under the chart stands right at the usual size and left (as the other keys) at an accessibility size.
            val key = tagged(TodayTags.NORMAL_KEY).map { it.boundsInRoot }.first { it.top >= chart.bottom }
            if (a11y != null) assertEquals(chart.left, key.left, 1f, "AX5: the VO2 key stands at the left edge, like the other keys ($key, chart $chart)")
            else assertEquals(chart.right, key.right, 1f, "default: the VO2 key stands right ($key, chart $chart)")
        }
    }

    // ---- the iPad sidebar ----

    @Test
    fun `the sidebar is as wide as its longest word needs, between 220 and 320`() {
        assertEquals(220.dp, sidebarWidth(50.dp, 22.dp))
        assertEquals(320.dp, sidebarWidth(400.dp, 44.dp))
        assertEquals(48.dp + 150.dp + 40.dp + 8.dp, sidebarWidth(150.dp, 40.dp))
    }
}
