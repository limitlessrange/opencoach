package dev.opencoach.mobile.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.foundation.layout.Box
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import androidx.compose.ui.unit.dp
import dev.opencoach.mobile.api.OpenCoachApi
import dev.opencoach.mobile.api.WeightResponse
import dev.opencoach.mobile.ui.screens.plan.WeightMini
import dev.opencoach.mobile.ui.theme.Gc
import kotlinx.serialization.json.Json
import dev.opencoach.mobile.i18n.Lang
import dev.opencoach.mobile.settings.AppSettings
import dev.opencoach.mobile.settings.InMemoryStore
import dev.opencoach.mobile.state.LoadState
import dev.opencoach.mobile.ui.screens.today.TodayScreen
import dev.opencoach.mobile.ui.screens.today.TodayTags
import dev.opencoach.mobile.ui.screens.today.WeightPage
import dev.opencoach.mobile.ui.screens.today.WeightTags
import dev.opencoach.mobile.ui.snapshot.Snapshots
import dev.opencoach.mobile.ui.theme.GcTheme
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * ADR 0048 R35 on screen: Vandaag's Gewicht readout (the line and the spoken label) and the weight page (its row's spoken label) show the
 * server's `toGoalKg` and `goalReached`, from the contract's two fixtures; a body without the keys has no goal sentence anywhere.
 */
@OptIn(ExperimentalTestApi::class)
class WeightGoalSentenceUiTest {
    private val fixtures = File(System.getProperty("gc.fixtures") ?: "../shared/src/commonTest/fixtures")
    private fun read(name: String) = File(fixtures, "$name.json").readText()
    private val nbsp = Char(0xA0)
    private fun plain(s: String?) = s?.replace(nbsp, ' ').orEmpty()

    private val beyond = read("adr48-weight-beyond-goal")
    private val toGoal = read("adr48-weight-to-goal")
    private val older = toGoal.replace("\"toGoalKg\" : 4.1,", "").replace("\"goalReached\" : false,", "")

    @Composable
    private fun Host(routes: Map<String, String>, content: @Composable (AppHost) -> Unit) {
        val scope = rememberCoroutineScope()
        val host = remember {
            val settings = AppSettings(InMemoryStore(mapOf(AppSettings.SERVER_URL to "http://fixtures", AppSettings.LANG to "nl")))
            val api = OpenCoachApi("http://fixtures", Snapshots.fixtureClient("status", week = "adr20-status-early-watch", routes = routes))
            AppHost(settings, { api }, scope, todayDate = { "2026-12-07" }, minuteOfDay = { 12 * 60 })
        }
        GcTheme(regular = false, darkOverride = false) {
            CompositionLocalProvider(LocalLang provides Lang.NL, LocalNativeNav provides NativeNav({ _, _ -> }, {}), LocalBottomClearance provides 99.dp) { content(host) }
        }
    }

    private fun ComposeUiTest.has(tag: String) = onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()

    private fun routes(weight: String, profile: String = "plan-profile") = mapOf("/api/weight" to weight, "/api/coach/profile" to read(profile))

    private fun vandaag(weight: String, profile: String = "plan-profile", block: ComposeUiTest.() -> Unit) = runDesktopComposeUiTest(393, 2600) {
        var hostRef: AppHost? = null
        setContent {
            Host(routes(weight, profile)) { host ->
                hostRef = host
                val s = host.stores
                TodayScreen(
                    s.today, host.settings.jargon, {}, {}, regular = false, strength = s.strength, body = s.body, plan = s.plan, food = s.food,
                    foodAdd = s.foodAdd, garmin = s.garmin, coach = s.coach, prefs = host.settings.today,
                )
            }
        }
        waitUntil(timeoutMillis = 10_000) {
            hostRef?.stores?.let { it.coach.profile.state.value is LoadState.Data && it.plan.weight.state.value is LoadState.Data } == true && has(TodayTags.WEIGHT) && has(TodayTags.STAIR)
        }
        waitForIdle()
        block()
    }

    private fun ComposeUiTest.goalLineText(): String? =
        onAllNodesWithTag(TodayTags.GOAL_LINE, useUnmergedTree = true).fetchSemanticsNodes().firstOrNull()
            ?.config?.getOrNull(SemanticsProperties.Text)?.joinToString("") { it.text }

    private fun ComposeUiTest.spokenOfTile(): String =
        onNodeWithTag(TodayTags.WEIGHT, useUnmergedTree = true).fetchSemanticsNode().config.getOrNull(SemanticsProperties.ContentDescription)?.joinToString(" ").orEmpty()

    // ---- Vandaag ----

    @Test
    fun `Vandaag with a weight beyond the goal says reached in the line and the spoken label and nowhere 0,6`() = vandaag(beyond) {
        assertEquals("streefgewicht bereikt", plain(goalLineText()))
        val spoken = plain(spokenOfTile())
        assertTrue(spoken.startsWith("Gewicht 89,4 kg, gewogen 7 december. Je hebt je streefgewicht van 90,0 kg bereikt."), "spoken: $spoken")
        assertFalse("0,6" in spoken, "spoken: $spoken")
    }

    @Test
    fun `Vandaag with a weight short of the goal says nog 4,1 kg tot 90,0 kg in the line and the spoken label`() = vandaag(toGoal) {
        assertEquals("nog 4,1 kg tot 90,0 kg", plain(goalLineText()))
        val spoken = plain(spokenOfTile())
        assertTrue("Nog 4,1 kg tot 90,0 kg." in spoken, "spoken: $spoken")
    }

    @Test
    fun `Vandaag shows the toGoalKg of the body and not the subtraction`() = vandaag(toGoal.replace("\"toGoalKg\" : 4.1", "\"toGoalKg\" : 3.7")) {
        assertEquals("nog 3,7 kg tot 90,0 kg", plain(goalLineText()))
        assertFalse("Nog 4,1" in plain(spokenOfTile()), "spoken: ${spokenOfTile()}")
    }

    @Test
    fun `Vandaag with a body without the two keys shows the weight and the trend and no goal line`() = vandaag(older) {
        assertFalse(has(TodayTags.GOAL_LINE), "no goal line")
        assertTrue(has(TodayTags.TREND_LINE), "the trend is the line")
        val spoken = plain(spokenOfTile())
        assertTrue(spoken.startsWith("Gewicht 94,1 kg"), "spoken: $spoken")
        assertFalse("tot 90,0" in spoken || "bereikt" in spoken, "spoken: $spoken")
    }

    @Test
    fun `Vandaag with HOLD keeps no goal line even with a goal sentence in the body`() = vandaag(toGoal, "plan-profile-hold") {
        assertFalse(has(TodayTags.GOAL_LINE), "HOLD: no goal line")
        assertFalse("tot 90,0" in plain(spokenOfTile()), "spoken: ${spokenOfTile()}")
    }

    // #298: the "geen trend" sentence wraps, so it stood as tight on the goal line as its own second line.
    @Test
    fun `the sentence that there is no trend yet stands 4 under the goal line and a short change does not`() {
        fun gap(weight: String): Pair<String, Float> {
            var out = "" to 0f
            vandaag(weight) {
                val goal = onNodeWithTag(TodayTags.GOAL_LINE, useUnmergedTree = true).fetchSemanticsNode()
                val trend = onNodeWithTag(TodayTags.TREND_LINE, useUnmergedTree = true).fetchSemanticsNode()
                out = plain(trend.config.getOrNull(SemanticsProperties.Text)?.joinToString("") { it.text }) to
                    (trend.positionInRoot.y - goal.positionInRoot.y - goal.size.height) / density.density
            }
            return out
        }
        val (noTrend, apart) = gap(beyond.replace(Regex("\"changePerWeekKg\"\\s*:\\s*[-0-9.]+"), "\"changePerWeekKg\" : null"))
        val (change, tight) = gap(toGoal.replace(Regex("\"changePerWeekKg\"\\s*:\\s*(null|[-0-9.]+)"), "\"changePerWeekKg\" : -0.4"))
        assertTrue(noTrend.endsWith("trend."), "the long sentence: $noTrend")
        assertEquals("daalt 0,4 kg per week", change)
        assertEquals(4f, apart, 0.6f)
        assertEquals(0f, tight, 0.6f)
    }

    // ---- the weight page ----

    private fun spokenRow(): SemanticsMatcher = SemanticsMatcher("the weight row's spoken label") { n ->
        n.config.getOrNull(SemanticsProperties.ContentDescription)?.firstOrNull()?.startsWith("Gewicht ") == true &&
            n.config.getOrNull(SemanticsProperties.ContentDescription)?.firstOrNull()?.contains("gewogen") == true
    }

    private fun page(weight: String, loaded: String, block: ComposeUiTest.(String) -> Unit) = runDesktopComposeUiTest(393, 2800) {
        setContent { Host(routes(weight)) { h -> WeightPage(h.stores.plan, h.stores.food, h.stores.coach) { } } }
        waitUntil(timeoutMillis = 10_000) {
            onAllNodesWithTag(WeightTags.PACE, useUnmergedTree = true).fetchSemanticsNodes().size == 1 && onAllNodesWithText(loaded, substring = true, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
        }
        waitForIdle()
        val nodes = onAllNodes(spokenRow()).fetchSemanticsNodes()
        assertEquals(1, nodes.size, "one weight row")
        block(plain(nodes.single().config[SemanticsProperties.ContentDescription].first()))
    }

    @Test
    fun `the weight page with a weight beyond the goal says reached and nowhere 0,6`() = page(beyond, "89,4") { spoken ->
        assertTrue(spoken.endsWith("Je hebt je streefgewicht van 90,0 kg bereikt."), "spoken: $spoken")
        assertFalse("0,6" in spoken, "spoken: $spoken")
        assertTrue(onAllNodesWithText("Je hebt je streefgewicht van 90,0${nbsp}kg bereikt.", substring = true, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty(), "the sentence is drawn")
        assertTrue(onAllNodesWithText("Nog 0,6", substring = true, useUnmergedTree = true).fetchSemanticsNodes().isEmpty(), "no distance past the goal is drawn")
    }

    @Test
    fun `the weight page with a weight short of the goal says nog 4,1 kg tot 90,0 kg`() = page(toGoal, "94,1") { spoken ->
        assertTrue(spoken.endsWith("Nog 4,1 kg tot 90,0 kg."), "spoken: $spoken")
        assertTrue(onAllNodesWithText("Nog 4,1${nbsp}kg tot 90,0${nbsp}kg.", substring = true, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty(), "the sentence is drawn")
    }

    // #296: 89,4 is past the goal of 90,0 while the average is still 91,3.
    @Test
    fun `the big dot of the chart stands on the side of the goal line the sentence says`() {
        for ((body, past) in listOf(beyond to true, toGoal to false)) runDesktopComposeUiTest(400, 200) {
            val r = Json { ignoreUnknownKeys = true }.decodeFromString(WeightResponse.serializer(), body)
            var fill = 0
            var dens = 1f
            setContent {
                GcTheme(regular = false, darkOverride = false) {
                    fill = Gc.colors.weight.toArgb()
                    dens = LocalDensity.current.density
                    Box(Modifier.testTag("chart")) { WeightMini(r, 320.dp, 72.dp, showGoalLabel = false) }
                }
            }
            val map = onNodeWithTag("chart").captureToImage().toPixelMap()
            val dot = (0 until map.height).filter { map[(314 * dens).toInt(), it].toArgb() == fill }.average()
            // The goal line runs from edge to edge; the first weigh-in starts at 4.5, so left of it only the line is drawn.
            val paper = map[0, 0].toArgb()
            val goal = (1 until map.height).filter { map[dens.toInt(), it].toArgb() != paper }.average()
            assertEquals(past, dot > goal, "dot at $dot, goal line at $goal")
        }
    }

    @Test
    fun `the weight page with a body without the two keys has no goal sentence`() = page(older, "94,1") { spoken ->
        assertFalse("tot 90,0" in spoken || "bereikt" in spoken, "spoken: $spoken")
        assertTrue(spoken.startsWith("Gewicht 94,1 kg"), "spoken: $spoken")
    }
}
