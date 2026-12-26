package dev.opencoach.mobile.ui

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.width
import dev.opencoach.mobile.api.OpenCoachApi
import dev.opencoach.mobile.i18n.Lang
import dev.opencoach.mobile.settings.AppSettings
import dev.opencoach.mobile.settings.InMemoryStore
import dev.opencoach.mobile.settings.TodayPrefs
import dev.opencoach.mobile.ui.components.READOUT_CHART_TAG
import dev.opencoach.mobile.ui.components.Readout
import dev.opencoach.mobile.ui.components.TILE_MARK_TAG
import dev.opencoach.mobile.ui.components.TileDomain
import dev.opencoach.mobile.ui.screens.settings.SettingsRootTags
import dev.opencoach.mobile.ui.screens.settings.SettingsScreen
import dev.opencoach.mobile.ui.screens.today.TodayScreen
import dev.opencoach.mobile.ui.screens.today.TodayTags
import dev.opencoach.mobile.ui.snapshot.BehindNormal
import dev.opencoach.mobile.ui.snapshot.Snapshots
import dev.opencoach.mobile.ui.theme.GcTheme
import dev.opencoach.mobile.ui.theme.PlatformA11y
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * V5-2 app fix round after the design review: the Je lijf card (no closing rule, 44 pt spot rows), the Slaap page (one duration format, the
 * stress note, the end label), the "je normaal" key, the Presteren now cap, the iPad domain switcher hugging its labels, the AX5 tiles, the
 * opened answers card, and the Weergave row. Synthetic fixtures only.
 */
@OptIn(ExperimentalTestApi::class)
class V52FixRoundUiTest {
    private fun ComposeUiTest.tagged(tag: String) = onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes()

    /** Vandaag (or a domain page: [detail]) in the shell's hosting; [status] is a fixture name, [statusJson] replaces its answer. */
    private fun page(
        detail: String? = null, width: Int = 393, height: Int = 2600, regular: Boolean = false, a11y: PlatformA11y? = null,
        status: String = "status", statusJson: String? = null, store: InMemoryStore = InMemoryStore(), native: Boolean = true, verloop: Boolean = false, body: ComposeUiTest.() -> Unit,
    ) = runDesktopComposeUiTest(width, height) {
        setContent {
            val scope = rememberCoroutineScope()
            val h = remember {
                store.set(AppSettings.SERVER_URL, "http://fixtures")
                store.set(AppSettings.LANG, "nl")
                val settings = AppSettings(store)
                val routes = statusJson?.let { mapOf("/api/status" to it) } ?: emptyMap()
                val api = OpenCoachApi("http://fixtures", Snapshots.fixtureClient(status, routes = routes))
                AppHost(settings, { api }, scope, todayDate = { "2026-12-01" }, minuteOfDay = { 12 * 60 })
            }
            GcTheme(regular = regular, darkOverride = false, a11yOverride = a11y) {
                CompositionLocalProvider(LocalLang provides Lang.NL, LocalNativeNav provides (if (native) NativeNav({ _, _ -> }, {}) else null), LocalInitialDetail provides detail, LocalBottomClearance provides 99.dp) {
                    val s = h.stores
                    if (verloop) dev.opencoach.mobile.ui.screens.days.VerloopScreen(s.today, s.api, regular = regular, onSettings = {}, onOpenDay = {}, onOpenInsights = {})
                    else TodayScreen(
                        s.today, h.settings.jargon, {}, {}, regular = regular, strength = s.strength, body = s.body, plan = s.plan, food = s.food,
                        foodAdd = s.foodAdd, garmin = s.garmin, coach = s.coach, prefs = h.settings.today,
                    )
                }
            }
        }
        body()
    }

    private fun texts(node: androidx.compose.ui.semantics.SemanticsNode) =
        node.config.getOrNull(androidx.compose.ui.semantics.SemanticsProperties.Text)?.joinToString("") { it.text }.orEmpty()

    // ---- Je lijf ----

    private fun ComposeUiTest.spotsReady() {
        waitUntil(timeoutMillis = 10_000) { tagged(TodayTags.SPOTS).isNotEmpty() }
        waitForIdle()
    }

    @Test
    fun `the Je lijf card closes on its last row with no rule along the bottom edge`() = page(status = "adr-t4-morning-healing") {
        spotsReady()
        onNodeWithTag(TodayTags.SPOTS, useUnmergedTree = true).performScrollTo()
        val card = tagged(TodayTags.SPOTS).first().boundsInRoot
        // BL-265: the last row of the card is the last spot (or the "+1 plek" row); "Er doet iets pijn" left for the check-in card.
        val last = onAllNodes(hasAnyAncestor(hasTestTag(TodayTags.SPOTS)) and hasClickAction(), useUnmergedTree = true).fetchSemanticsNodes().maxBy { it.boundsInRoot.bottom }.boundsInRoot
        // The list column's own 2 pt below the last row, nothing more (a trailing 1 pt rule made it 3).
        assertEquals(2f, card.bottom - last.bottom, 0.6f, "the last row ends ${card.bottom - last.bottom} above the card's edge")
    }

    @Test
    fun `every spot row in Je lijf is a 44 pt hit row`() = page(status = "adr-t4-morning-healing") {
        spotsReady()
        val rows = onAllNodes(hasAnyAncestor(hasTestTag(TodayTags.SPOTS)) and hasClickAction(), useUnmergedTree = true).fetchSemanticsNodes()
        assertTrue(rows.size >= 2, "two spot rows: ${rows.size}")
        rows.forEach { assertTrue(it.boundsInRoot.height >= 43.9f, "a spot row is ${it.boundsInRoot.height} pt high") }
    }

    // ---- Slaap ----

    @Test
    fun `the Slaap rows use hours and minutes with no colon format and carry the stress note`() = page("slaap", height = 3200, statusJson = BehindNormal.json()) {
        waitUntil(timeoutMillis = 10_000) { tagged(TodayTags.SLEEP_ROWS).isNotEmpty() }
        waitForIdle()
        val rows = onAllNodes(hasAnyAncestor(hasTestTag(TodayTags.SLEEP_ROWS)), useUnmergedTree = true).fetchSemanticsNodes().joinToString(" | ") { texts(it) }
        assertTrue(!Regex("\\d:\\d\\d").containsMatchIn(rows), "no 6:21 form: $rows")
        assertTrue(Regex("\\d\\p{Zs}u\\p{Zs}\\d\\d").containsMatchIn(rows), "the headline form: $rows")
        assertTrue(Regex("gemiddeld vandaag · \\d+ eerdere dagen om deze tijd").containsMatchIn(rows), "the stress note: $rows")
    }

    @Test
    fun `the sleep chart writes the last night at its end`() = page("slaap", height = 3200, statusJson = BehindNormal.json()) {
        waitUntil(timeoutMillis = 10_000) { tagged(TodayTags.SLEEP_END).isNotEmpty() }
        val end = tagged(TodayTags.SLEEP_END).single()
        assertTrue(Regex("\\d\\p{Zs}u\\p{Zs}\\d\\d").containsMatchIn(texts(end)), "the end label: ${texts(end)}")
    }

    // ---- a head with its mark (design review app-46 item 6) ----

    private fun markedHead(a11y: PlatformA11y?) = page("herstel", height = if (a11y == null) 2600 else 12000, a11y = a11y, statusJson = BehindNormal.json()) {
        waitUntil(timeoutMillis = 10_000) { tagged(TodayTags.MARKED_HEAD_MARK).isNotEmpty() }
        waitForIdle()
        val mark = tagged(TodayTags.MARKED_HEAD_MARK).first()
        val word = tagged(TodayTags.MARKED_HEAD_TEXT).first()
        val m = mark.boundsInRoot
        val w = word.boundsInRoot
        val density = mark.layoutInfo.density.density
        assertEquals(m.right + 8f * density, w.left, 1.5f, "an 8 dp spacer, not typed spaces")
        val layouts = mutableListOf<TextLayoutResult>()
        word.config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action?.invoke(layouts)
        val first = layouts.first()
        assertEquals(w.top + (first.getLineTop(0) + first.getLineBottom(0)) / 2f, (m.top + m.bottom) / 2f, 2f, "the mark stands level with the first line (${first.lineCount} lines)")
    }

    @Test
    fun `a head with a mark has an 8 dp gap and the mark level with its first line at the default size`() = markedHead(null)

    @Test
    fun `a head with a mark has an 8 dp gap and the mark level with its first line at AX5`() = markedHead(PlatformA11y.Ax5)

    // ---- je normaal ----

    @Test
    fun `the je normaal key is a swatch with its word on the Herstel and the Presteren page`() {
        page("presteren", height = 2600, statusJson = BehindNormal.json()) {
            waitUntil(timeoutMillis = 10_000) { tagged(TodayTags.NORMAL_KEY).isNotEmpty() }
            val key = tagged(TodayTags.NORMAL_KEY).first()
            assertTrue(key.boundsInRoot.width > 40f, "swatch and word: ${key.boundsInRoot}")
            assertEquals(2, tagged(TodayTags.NORMAL_KEY).size, "a key under the load chart and one under the VO2 band")
            assertEquals(1, onAllNodes(hasText("je normaal", substring = true) and hasAnyAncestor(hasTestTag(TodayTags.NORMAL_KEY)), useUnmergedTree = true).fetchSemanticsNodes().size, "the key's word")
            assertEquals("je normaal", texts(onAllNodes(hasText("je normaal", substring = true) and hasAnyAncestor(hasTestTag(TodayTags.NORMAL_KEY)), useUnmergedTree = true).fetchSemanticsNodes().first()), "the word has no leading space: the gap is a 4 dp spacer")
            assertTrue(onAllNodesWithText("▭", substring = true, useUnmergedTree = true).fetchSemanticsNodes().isEmpty(), "no typed ▭ glyph")
        }
        page("herstel", height = 2600, statusJson = BehindNormal.json()) {
            waitUntil(timeoutMillis = 10_000) { tagged(TodayTags.NORMAL_KEY).isNotEmpty() }
            assertEquals(3, tagged(TodayTags.NORMAL_KEY).size, "one key under each metric card")
        }
    }

    // ---- iPad domain switcher ----

    @Test
    fun `the iPad domain switcher hugs its labels instead of stretching across the page`() = page("presteren", width = 1180, height = 900, regular = true, statusJson = BehindNormal.json(), native = false) {
        val radio = androidx.compose.ui.test.SemanticsMatcher("is a radio button") { it.config.getOrNull(androidx.compose.ui.semantics.SemanticsProperties.Role) == androidx.compose.ui.semantics.Role.RadioButton }
        fun cell(n: String) = onAllNodes(radio and androidx.compose.ui.test.hasAnyDescendant(hasText(n)), useUnmergedTree = true).fetchSemanticsNodes()
        waitUntil(timeoutMillis = 10_000) { cell("Slaap & stress").isNotEmpty() }
        waitForIdle()
        val names = listOf("Presteren", "Herstel", "Slaap & stress")
        val cells = names.map { n -> cell(n).first().boundsInRoot }
        val span = cells.maxOf { it.right } - cells.minOf { it.left }
        assertTrue(span < 520f, "the switcher is $span pt wide on a 1180 pt page")
    }

    // ---- AX5 tiles ----

    private fun ComposeUiTest.tile(a11y: PlatformA11y?, onLine: (Float, Float) -> Unit = { _, _ -> }): Float {
        setContent {
            GcTheme(darkOverride = false, a11yOverride = a11y) {
                Readout("Eten", "1.250 kcal", null, "eiwit 80 g", {}, Modifier.width(360.dp), tile = TileDomain.FOOD)
            }
        }
        waitForIdle()
        fun sizeOf(text: String): Float {
            val results = mutableListOf<TextLayoutResult>()
            onAllNodesWithText(text, substring = true, useUnmergedTree = true).fetchSemanticsNodes().first().config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action?.invoke(results)
            return results.first().layoutInput.style.fontSize.value
        }
        onLine(sizeOf("1.250"), sizeOf("eiwit"))
        return tagged(TILE_MARK_TAG).single().boundsInRoot.height
    }

    @Test
    fun `at AX5 the tile shape grows with its label`() {
        var normal = 0f
        var big = 0f
        runDesktopComposeUiTest(393, 900) { normal = tile(null) }
        runDesktopComposeUiTest(393, 1200) { big = tile(PlatformA11y.Ax5) }
        assertTrue(big > normal * 1.3f, "the shape is $normal pt at the default size and $big pt at AX5")
    }

    @Test
    fun `at AX5 the tile sub-line is the footnote itself, 44, where the tiles stand under each other, and still smaller than the value`() {
        runDesktopComposeUiTest(393, 1200) {
            tile(PlatformA11y.Ax5) { value, line ->
                assertEquals(44f, line, 0.01f, "C18: the sub-line is the footnote (44), not 0.7 of the value ($value)")
                assertTrue(line < value, "sub-line $line against value $value")
            }
        }
        runDesktopComposeUiTest(393, 900) {
            tile(null) { value, line -> assertTrue(line < value, "sub-line $line against value $value at the default size") }
        }
    }

    // ---- the opened answers card ----

    @Test
    fun `the opened answers card sits one block gap under the doors card with inset dividers`() {
        val store = InMemoryStore(mapOf(TodayPrefs.MORE_OPEN to "true"))
        page(status = "adr-t1-good-day", store = store) {
            waitUntil(timeoutMillis = 10_000) { tagged(TodayTags.ANSWERS).isNotEmpty() }
            waitForIdle()
            onNodeWithTag(TodayTags.ANSWERS, useUnmergedTree = true).performScrollTo()
            val doors = tagged(TodayTags.DOORS).first().boundsInRoot
            val answers = tagged(TodayTags.ANSWERS).first().boundsInRoot
            assertEquals(12f, answers.top - doors.bottom, 0.6f, "doors bottom ${doors.bottom}, answers top ${answers.top}")
            val dividers = tagged(TodayTags.ANSWER_DIVIDER)
            assertTrue(dividers.isNotEmpty(), "dividers between the answers")
            dividers.forEach {
                assertEquals(16f, it.boundsInRoot.left - answers.left, 0.6f, "a divider starts ${it.boundsInRoot.left - answers.left} in from the card")
                assertEquals(16f, answers.right - it.boundsInRoot.right, 0.6f, "and ends ${answers.right - it.boundsInRoot.right} short of its right edge")
            }
        }
    }

    // ---- the Gewicht tile's goal is said once ----

    @Test
    fun `the Gewicht tile draws no doel label under its sparkline since the subline says the goal`() = page(status = "adr-t1-good-day") {
        waitUntil(timeoutMillis = 10_000) { tagged(TodayTags.GOAL_LINE).isNotEmpty() }
        waitForIdle()
        assertTrue(tagged(TodayTags.GOAL_LINE).isNotEmpty(), "the subline names the goal")
        assertTrue(tagged(READOUT_CHART_TAG).isNotEmpty(), "the sparkline is drawn")
        assertEquals(0, tagged(dev.opencoach.mobile.ui.screens.plan.WEIGHT_GOAL_LABEL_TAG).size, "no doel label")
    }

    // ---- every key looks like its band ----

    private fun ComposeUiTest.noTypedKey() {
        val typed = onAllNodes(androidx.compose.ui.test.hasText("▭", substring = true), useUnmergedTree = true).fetchSemanticsNodes()
        assertEquals(0, typed.size, "no typed ▭ key is left: ${typed.map { texts(it) }}")
    }

    @Test
    fun `the Today answers draw their mini key as the band swatch and not a typed square`() {
        val store = InMemoryStore(mapOf(TodayPrefs.MORE_OPEN to "true"))
        page(status = "adr-t1-good-day", store = store) {
            waitUntil(timeoutMillis = 10_000) { tagged(TodayTags.ANSWERS).isNotEmpty() }
            waitForIdle()
            onNodeWithTag(TodayTags.ANSWERS, useUnmergedTree = true).performScrollTo()
            assertTrue(tagged(TodayTags.NORMAL_KEY).isNotEmpty(), "a swatch key under a mini chart")
            noTypedKey()
        }
    }

    @Test
    fun `the Verloop key is the neutral band swatch and not a typed square`() = page(status = "adr20-status-watch", height = 3200, verloop = true) {
        waitUntil(timeoutMillis = 10_000) { tagged(TodayTags.NORMAL_KEY).isNotEmpty() }
        assertEquals(1, tagged(TodayTags.NORMAL_KEY).size, "one key under the Verloop rows")
        noTypedKey()
    }

    // ---- Weergave on the settings root ----

    @Test
    fun `the Weergave row on the settings root shows the chosen mode and colour`() = runDesktopComposeUiTest(393, 3200) {
        val view = """{"largeText":false,"startScreen":"TODAY","storedStartScreen":"TODAY","colourMode":"LIGHT","accent":"PULSE"}"""
        setContent {
            val scope = rememberCoroutineScope()
            val h = remember {
                val settings = AppSettings(InMemoryStore(mapOf(AppSettings.SERVER_URL to "http://fixtures", AppSettings.LANG to "nl")))
                val api = OpenCoachApi("http://fixtures", Snapshots.fixtureClient("adr-t4-morning-healing", routes = mapOf("/api/display" to view)))
                AppHost(settings, { api }, scope, todayDate = { "2026-12-01" }, minuteOfDay = { 12 * 60 })
            }
            GcTheme(regular = false, darkOverride = false) {
                CompositionLocalProvider(LocalLang provides Lang.NL, LocalNativeNav provides NativeNav({ _, _ -> }, {})) {
                    val s = h.stores
                    SettingsScreen(h.settings, s.sync, s.api, auth = h.auth, coach = s.coach, plan = s.plan, garmin = s.garmin, admin = s.admin, app = s)
                }
            }
        }
        waitUntil(timeoutMillis = 10_000) { onAllNodesWithText("Licht${Char(0xA0)}· Pulse", useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }
        assertEquals(1, tagged(SettingsRootTags.DISPLAY).size)
    }
}
