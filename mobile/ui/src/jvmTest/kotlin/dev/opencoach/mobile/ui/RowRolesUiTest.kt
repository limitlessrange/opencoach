package dev.opencoach.mobile.ui

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import dev.opencoach.mobile.api.ApiJson
import dev.opencoach.mobile.api.Home
import dev.opencoach.mobile.api.InsightsResponse
import dev.opencoach.mobile.api.OpenCoachApi
import dev.opencoach.mobile.api.PortionWord
import dev.opencoach.mobile.api.PortionWords
import dev.opencoach.mobile.format.formatTypeKey
import dev.opencoach.mobile.i18n.Lang
import dev.opencoach.mobile.settings.AppSettings
import dev.opencoach.mobile.settings.InMemoryStore
import dev.opencoach.mobile.state.BodyCoachStore
import dev.opencoach.mobile.state.DaysBrowser
import dev.opencoach.mobile.state.LoadState
import dev.opencoach.mobile.text.DaysText
import dev.opencoach.mobile.text.WhatWorksText
import dev.opencoach.mobile.ui.components.Track
import dev.opencoach.mobile.ui.screens.coach.DoneToggle
import dev.opencoach.mobile.ui.screens.days.DayList
import dev.opencoach.mobile.ui.screens.food.PortionPicker
import dev.opencoach.mobile.ui.screens.energy.BatteryExplain
import dev.opencoach.mobile.ui.screens.energy.BatteryTags
import dev.opencoach.mobile.ui.screens.energy.DayTags
import dev.opencoach.mobile.ui.screens.energy.Explain
import dev.opencoach.mobile.ui.screens.plan.PastRow
import dev.opencoach.mobile.api.ItemStatus
import dev.opencoach.mobile.api.WeekResponse
import androidx.compose.ui.test.onNodeWithTag
import dev.opencoach.mobile.ui.screens.insights.InsightsScreen
import dev.opencoach.mobile.ui.screens.workouts.WorkoutsScreen
import dev.opencoach.mobile.ui.snapshot.Snapshots
import dev.opencoach.mobile.ui.theme.GcTheme
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * #293 review round: a row that opens a page is a Button (one pane: no `selected` at all; two panes: `selected` marks the open page), an
 * in-place opener is a Button with its expanded or collapsed state, a drawn check mark is never in the spoken words.
 */
@OptIn(ExperimentalTestApi::class)
class RowRolesUiTest {
    private val fixtures = File(System.getProperty("gc.fixtures") ?: "../shared/src/commonTest/fixtures")
    private fun read(name: String) = File(fixtures, "$name.json").readText()
    private val tick = Char(0x2713)

    @Composable
    private fun Env(regular: Boolean, content: @Composable (AppHost) -> Unit) {
        val scope = rememberCoroutineScope()
        val host = remember {
            val settings = AppSettings(InMemoryStore(mapOf(AppSettings.SERVER_URL to "http://fixtures", AppSettings.LANG to "nl")))
            val api = OpenCoachApi("http://fixtures", Snapshots.fixtureClient("adr-t4-morning-healing"))
            AppHost(settings, { api }, scope, todayDate = { "2026-12-01" })
        }
        GcTheme(regular = regular, darkOverride = false) { CompositionLocalProvider(LocalLang provides Lang.NL, LocalRegular provides regular) { content(host) } }
    }

    private fun role(of: androidx.compose.ui.semantics.SemanticsNode) = of.config.getOrNull(SemanticsProperties.Role)
    private fun textOf(of: androidx.compose.ui.semantics.SemanticsNode): List<String> = of.config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text }
    private fun selectedOf(of: androidx.compose.ui.semantics.SemanticsNode): Boolean?= of.config.getOrNull(SemanticsProperties.Selected)

    // ---- Verloop day rows ----

    private fun ComposeUiTest.dayList(regular: Boolean): Pair<DaysBrowser, List<dev.opencoach.mobile.text.DayRow>> {
        var browser: DaysBrowser? = null
        setContent {
            Env(regular) { h ->
                val scope = rememberCoroutineScope()
                val b = remember { DaysBrowser(scope, h.stores.api).also { browser = it } }
                LaunchedEffect(b) { b.start() }
                DayList(b, Modifier.fillMaxSize(), onOpen = b::select)
            }
        }
        waitUntil(timeoutMillis = 10_000) { browser?.list?.state?.value is LoadState.Data }
        val b = browser ?: error("no browser")
        val rows = DaysText.listRows((b.list.state.value as LoadState.Data).value, Lang.NL)
        assertTrue(rows.size >= 3, "the fixture has days: ${rows.size}")
        waitUntil(timeoutMillis = 10_000) { onAllNodes(hasContentDescription(rows.first().a11y)).fetchSemanticsNodes().isNotEmpty() }
        return b to rows
    }

    @Test
    fun `in one pane a day row is a button and says nothing of being selected`() = runDesktopComposeUiTest(393, 2400) {
        val (_, rows) = dayList(regular = false)
        for (row in rows.take(3)) {
            val node = onAllNodes(hasContentDescription(row.a11y)).fetchSemanticsNodes().first()
            assertEquals(Role.Button, role(node), row.date)
            assertEquals(null, selectedOf(node), "one pane: no Selected value for ${row.date}")
            assertEquals(emptyList(), textOf(node), "the row's children are not read again next to its description (${row.date})")
        }
    }

    @Test
    fun `in two panes a day row is a button and selected marks the open page`() = runDesktopComposeUiTest(1180, 2400) {
        val (browser, rows) = dayList(regular = true)
        // The browser opens the day the server answers for (the fixture's today): that row is the open page.
        waitUntil(timeoutMillis = 10_000) { browser.selected.value != null }
        val open = browser.selected.value
        assertTrue(rows.any { it.date == open }, "the open day is in the list: $open")
        waitUntil(timeoutMillis = 5_000) { rows.any { r -> r.date == open && selectedOf(onAllNodes(hasContentDescription(r.a11y)).fetchSemanticsNodes().first()) == true } }
        for (row in rows) {
            val node = onAllNodes(hasContentDescription(row.a11y)).fetchSemanticsNodes().first()
            assertEquals(Role.Button, role(node), row.date)
            assertEquals(row.date == open, selectedOf(node), "two panes: only the open day is selected (${row.date})")
        }
    }

    // ---- Trainingen rows ----

    @Test
    fun `in two panes a workout row is a button and the open one is selected and in one pane there is no selected`() {
        runDesktopComposeUiTest(1180, 852) {
            setContent { Env(regular = true) { h -> WorkoutsScreen(h.stores.workouts, h.stores.api, held = h.pages.workouts) } }
            val row = hasClickAction() and hasContentDescription(formatTypeKey("walking", Lang.NL), substring = true)
            waitUntil(timeoutMillis = 10_000) { onAllNodes(row).fetchSemanticsNodes().isNotEmpty() }
            // Two panes open the newest workout by themselves: that row is the open page, the others are not.
            waitUntil(timeoutMillis = 10_000) { onAllNodes(row).fetchSemanticsNodes().any { selectedOf(it) == true } }
            val rows = onAllNodes(row).fetchSemanticsNodes()
            assertTrue(rows.all { role(it) == Role.Button }, "a row opens a page: a button")
            assertEquals(1, rows.count { selectedOf(it) == true }, "one open page")
            assertTrue(rows.all { textOf(it).isEmpty() }, "the children are not read again next to the description")
            assertTrue(rows.all { selectedOf(it) != null }, "every row says whether it is the open page")
        }
        runDesktopComposeUiTest(393, 852) {
            setContent { Env(regular = false) { h -> WorkoutsScreen(h.stores.workouts, h.stores.api, held = h.pages.workouts) } }
            val row = hasClickAction() and hasContentDescription(formatTypeKey("walking", Lang.NL), substring = true)
            waitUntil(timeoutMillis = 10_000) { onAllNodes(row).fetchSemanticsNodes().isNotEmpty() }
            val node = onAllNodes(row).fetchSemanticsNodes().first()
            assertEquals(Role.Button, role(node))
            assertEquals(null, selectedOf(node), "one pane: no Selected value")
        }
    }

    // ---- Effect ranking row (iPad) ----

    @Test
    fun `an effect row of the ranking is a button and marks the open card with selected`() = runDesktopComposeUiTest(1180, 1600) {
        setContent { Env(regular = true) { h -> InsightsScreen(h.stores.insights, h.stores.today, onSettings = {}) } }
        val insights = ApiJson.decodeFromString(InsightsResponse.serializer(), read("insights"))
        val home = ApiJson.decodeFromString(Home.serializer(), read("home"))
        val card = WhatWorksText.build(insights, home.painPatterns, Lang.NL).ranked.first { it.clear }
        waitUntil(timeoutMillis = 10_000) { onAllNodes(hasContentDescription(card.rowSpoken)).fetchSemanticsNodes().isNotEmpty() }
        val node = onAllNodes(hasContentDescription(card.rowSpoken)).fetchSemanticsNodes().first()
        assertTrue(card.rowSpoken.contains(card.sizeWord.lowercase()), "the row draws its size word, so it says it")
        assertEquals(Role.Button, role(node), "it opens the card: a button, not a choice of several")
        assertTrue(selectedOf(node) != null, "the ranking marks the open card")
        assertEquals(emptyList(), textOf(node), "the children are not read again next to the description")
    }

    @Test
    fun `an effect card of the phone is a button and its children are not read again`() = runDesktopComposeUiTest(393, 2400) {
        setContent { Env(regular = false) { h -> InsightsScreen(h.stores.insights, h.stores.today, onSettings = {}) } }
        val insights = ApiJson.decodeFromString(InsightsResponse.serializer(), read("insights"))
        val home = ApiJson.decodeFromString(Home.serializer(), read("home"))
        val card = WhatWorksText.build(insights, home.painPatterns, Lang.NL).ranked.first { it.clear }
        waitUntil(timeoutMillis = 10_000) { onAllNodes(hasContentDescription(card.cardSpoken)).fetchSemanticsNodes().isNotEmpty() }
        val node = onAllNodes(hasContentDescription(card.cardSpoken)).fetchSemanticsNodes().first()
        assertEquals(Role.Button, role(node))
        assertEquals(emptyList(), textOf(node), "the children are not read again next to the description")
    }

    @Test
    fun `a recovery card of the phone speaks the note it draws`() = runDesktopComposeUiTest(393, 4000) {
        setContent { Env(regular = false) { h -> InsightsScreen(h.stores.insights, h.stores.today, onSettings = {}) } }
        val insights = ApiJson.decodeFromString(InsightsResponse.serializer(), read("insights"))
        val home = ApiJson.decodeFromString(Home.serializer(), read("home"))
        val card = WhatWorksText.build(insights, home.painPatterns, Lang.NL).ranked.first { it.id == "RECOVERY:running" }
        waitUntil(timeoutMillis = 10_000) { onAllNodes(hasContentDescription(card.cardSpoken)).fetchSemanticsNodes().isNotEmpty() }
        val node = onAllNodes(hasContentDescription(card.cardSpoken)).fetchSemanticsNodes().first()
        val spoken = node.config.getOrNull(SemanticsProperties.ContentDescription)?.firstOrNull().orEmpty()
        assertTrue(spoken.contains("weer normaal"), "the description holds the note: $spoken")
        assertEquals(emptyList(), textOf(node))
    }

    // ---- Portion picker: an in-place opener ----

    @Test
    fun `the portion picker is a button with its expanded state and its options are radios`() = runDesktopComposeUiTest(393, 900) {
        val options = listOf(
            PortionWords("slice", PortionWord("sneetje", "slice"), PortionWord("sneetjes", "slices")),
            PortionWords("cup", PortionWord("kop", "cup"), PortionWord("koppen", "cups")),
        )
        setContent {
            GcTheme(regular = false, darkOverride = false) {
                CompositionLocalProvider(LocalLang provides Lang.NL) {
                    var chosen by remember { mutableStateOf("slice") }
                    PortionPicker("Soort", options, chosen, true) { chosen = it }
                }
            }
        }
        val trigger = { onAllNodes(hasContentDescription("Soort: sneetje", substring = false) or hasContentDescription("Soort: kop")).fetchSemanticsNodes().first() }
        assertEquals(Role.Button, role(trigger()))
        assertEquals("ingeklapt", trigger().config.getOrNull(SemanticsProperties.StateDescription))
        assertEquals(emptyList(), textOf(trigger()), "the chosen word is said once, in the description")
        onAllNodes(hasContentDescription("Soort: sneetje")).onFirst().performClick()
        waitForIdle()
        assertEquals("uitgeklapt", trigger().config.getOrNull(SemanticsProperties.StateDescription))
        val radios = onAllNodes(SemanticsMatcher("radio") { it.config.getOrNull(SemanticsProperties.Role) == Role.RadioButton }).fetchSemanticsNodes()
        assertEquals(listOf(true, false), radios.map { selectedOf(it) }, "the chosen option is selected")
        onAllNodes(hasContentDescription("kop") and hasClickAction()).onFirst().performClick()
        waitForIdle()
        assertEquals("ingeklapt", trigger().config.getOrNull(SemanticsProperties.StateDescription))
        assertEquals("Soort: kop", trigger().config.getOrNull(SemanticsProperties.ContentDescription)?.firstOrNull())
    }

    // ---- In-place openers: a Button with its state and no `selected` ----

    private fun ComposeUiTest.explainRow(tag: String, content: @Composable () -> Unit) {
        setContent { GcTheme(regular = false, darkOverride = false) { CompositionLocalProvider(LocalLang provides Lang.NL) { content() } } }
        val node = onNodeWithTag(tag).fetchSemanticsNode()
        assertEquals(Role.Button, role(node))
        assertEquals("ingeklapt", node.config.getOrNull(SemanticsProperties.StateDescription))
        assertEquals(null, selectedOf(node), "an opener has its expanded state, never `selected`")
        onNodeWithTag(tag).performClick()
        waitForIdle()
        val open = onNodeWithTag(tag).fetchSemanticsNode()
        assertEquals("uitgeklapt", open.config.getOrNull(SemanticsProperties.StateDescription))
        assertEquals(null, selectedOf(open))
    }

    @Test
    fun `the explain row of the battery card is a Button with its state and no selected`() = runDesktopComposeUiTest(393, 600) {
        explainRow(BatteryTags.EXPLAIN) { BatteryExplain() }
    }

    @Test
    fun `the explain row of the energy day is a Button with its state and no selected`() = runDesktopComposeUiTest(393, 600) {
        explainRow(DayTags.EXPLAIN) { Explain() }
    }

    @Test
    fun `a past row of the plan keeps its state and has no open or close sentence and no mark`() = runDesktopComposeUiTest(393, 600) {
        val accepted = ApiJson.decodeFromString(WeekResponse.serializer(), read("plan-week-accepted"))
        val day = accepted.days[1].let { d -> d.copy(workouts = d.workouts.map { it.copy(status = ItemStatus.DONE) }) }
        var expanded by mutableStateOf(false)
        setContent { GcTheme(regular = false, darkOverride = false) { CompositionLocalProvider(LocalLang provides Lang.NL) { PastRow(day, expanded, false, true) { expanded = !expanded } } } }
        fun row() = onAllNodes(SemanticsMatcher("past row") { it.config.getOrNull(SemanticsProperties.Role) == Role.Button }).fetchSemanticsNodes().single()
        assertEquals("ingeklapt", row().config.getOrNull(SemanticsProperties.StateDescription))
        val said = row().config.getOrNull(SemanticsProperties.ContentDescription).orEmpty().single()
        assertTrue(said.endsWith(", gedaan."), said)
        assertTrue(!said.contains(tick) && !said.contains("klappen"), "no mark and no open or close sentence: $said")
        val shownText = row().config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text }
        assertEquals(emptyList(), shownText, "the children (day, titles, `✓ gedaan`) are not read again next to the description")
        assertTrue(row().config.contains(androidx.compose.ui.semantics.SemanticsActions.OnClick), "the row still clicks")
        onAllNodes(SemanticsMatcher("past row") { it.config.getOrNull(SemanticsProperties.Role) == Role.Button }).onFirst().performClick()
        waitForIdle()
        assertEquals("uitgeklapt", row().config.getOrNull(SemanticsProperties.StateDescription))
    }

    // ---- The drawn mark is no speech ----

    @Test
    fun `a chosen segment of a track says its option and selected and no mark`() = runDesktopComposeUiTest(393, 400) {
        setContent { GcTheme(regular = false, darkOverride = false) { Track(listOf("Ja", "Nee"), 0, {}, "Vraag") } }
        val radios = onAllNodes(SemanticsMatcher("radio") { it.config.getOrNull(SemanticsProperties.Role) == Role.RadioButton }).fetchSemanticsNodes()
        assertEquals(2, radios.size)
        val chosen = radios.first()
        assertEquals(true, selectedOf(chosen))
        val said = chosen.config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text } + chosen.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty()
        assertEquals(listOf("Ja"), said, "the option's word only; the chosen state is `selected`")
    }

    @Test
    fun `the done toggle of Kracht says Gedaan with its name and state and no mark in its text`() = runDesktopComposeUiTest(393, 400) {
        setContent {
            Env(regular = false) { h ->
                val scope = rememberCoroutineScope()
                val store = remember { BodyCoachStore(scope, h.stores.api) }
                DoneToggle(store, "plank", "all", server = true, name = "Plank")
            }
        }
        val node = onAllNodes(SemanticsMatcher("checkbox") { it.config.getOrNull(SemanticsProperties.Role) == Role.Checkbox }).fetchSemanticsNodes().single()
        assertEquals(listOf("Gedaan: Plank"), node.config.getOrNull(SemanticsProperties.ContentDescription))
        assertEquals(androidx.compose.ui.state.ToggleableState.On, node.config.getOrNull(SemanticsProperties.ToggleableState))
        val shown = node.config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text }
        assertEquals(emptyList(), shown, "the drawn text (`✓ Gedaan`) is cleared: the word is said once, by the description")
        assertTrue(node.config.contains(androidx.compose.ui.semantics.SemanticsActions.OnClick), "and the button still clicks")
    }

    private class Keys(override val inputMode: androidx.compose.ui.input.InputMode) : androidx.compose.ui.input.InputModeManager {
        override fun requestInputMode(inputMode: androidx.compose.ui.input.InputMode): Boolean = false
    }

    /** M3 (#217): a part that clips and borders itself passes its shape, so the ring runs inside its edge (a plain part's runs 4 pt outside, where the clip cuts it). */
    @Test
    fun `the ring of the done toggle runs inside its own clipped edge`() = runDesktopComposeUiTest(393, 400) {
        var accent = 0
        var dens = 1f
        setContent {
            Env(regular = false) { h ->
                accent = dev.opencoach.mobile.ui.theme.Gc.colors.accentText.toArgb()
                dens = androidx.compose.ui.platform.LocalDensity.current.density
                CompositionLocalProvider(androidx.compose.ui.platform.LocalInputModeManager provides Keys(androidx.compose.ui.input.InputMode.Keyboard)) {
                    val scope = rememberCoroutineScope()
                    val store = remember { BodyCoachStore(scope, h.stores.api) }
                    DoneToggle(store, "plank", "all", server = false, name = "Plank")
                }
            }
        }
        val box = SemanticsMatcher("checkbox") { it.config.getOrNull(SemanticsProperties.Role) == Role.Checkbox }
        fun left(): Int = onNode(box).captureToImage().let { it.toPixelMap()[(1 * dens).toInt(), it.height / 2].toArgb() }
        assertTrue(left() != accent, "no ring yet")
        onNode(box).requestFocus()
        waitForIdle()
        assertEquals(accent, left(), "the ring runs along the part's own left edge, inside the clip")
    }
}
