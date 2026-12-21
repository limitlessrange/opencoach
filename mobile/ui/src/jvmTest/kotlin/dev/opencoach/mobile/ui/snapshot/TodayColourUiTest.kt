package dev.opencoach.mobile.ui.snapshot

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import androidx.compose.ui.unit.dp
import dev.opencoach.mobile.api.OpenCoachApi
import dev.opencoach.mobile.i18n.Lang
import dev.opencoach.mobile.settings.AppSettings
import dev.opencoach.mobile.settings.InMemoryStore
import dev.opencoach.mobile.state.LoadState
import dev.opencoach.mobile.ui.AppHost
import dev.opencoach.mobile.ui.LocalBottomClearance
import dev.opencoach.mobile.ui.LocalLang
import dev.opencoach.mobile.ui.LocalNativeNav
import dev.opencoach.mobile.ui.NativeNav
import dev.opencoach.mobile.ui.components.READOUT_CHART_TAG
import dev.opencoach.mobile.ui.screens.plan.PLAN_CHIP_TAG
import dev.opencoach.mobile.ui.screens.today.TodayScreen
import dev.opencoach.mobile.ui.screens.today.TodayTags
import dev.opencoach.mobile.ui.theme.GcColors
import dev.opencoach.mobile.ui.theme.GcTheme
import java.io.File
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * V5-1 (docs/design/v5/system.md §4, §5) at page level: the hero is a panel (the day's colour with a call, `surface` without, same padding),
 * the Eten and Gewicht tiles stand on their domain tints, the plan row leads with a `load-tint` chip, and on the wide page the grid lives
 * inside the hero. Reads pixels and bounds of the rendered page (light theme).
 */
@OptIn(ExperimentalTestApi::class)
class TodayColourUiTest {
    private val fixtures = File(System.getProperty("gc.fixtures") ?: "../shared/src/commonTest/fixtures")
    private val light = GcColors.Light

    /** A node's rectangle in dp. */
    private data class R(val x: Float, val y: Float, val w: Float, val h: Float) {
        val right get() = x + w
        val bottom get() = y + h
    }

    private class Page(val pixel: (xDp: Float, yDp: Float) -> Color, val bounds: (String) -> R?) {
        val stair get() = bounds(TodayTags.STAIR) ?: error("no stair")
        val stairLeft get() = stair.x
        val stairMid get() = stair.y + stair.h / 2
    }

    private fun page(status: String, week: String?, width: Int = 402, height: Int = 900, check: (Page) -> Unit) = runDesktopComposeUiTest(width, height) {
        var hostRef: AppHost? = null
        setContent {
            val scope = rememberCoroutineScope()
            val host = remember {
                val settings = AppSettings(InMemoryStore(mapOf(AppSettings.SERVER_URL to "http://fixtures", AppSettings.LANG to "nl")))
                val api = OpenCoachApi("http://fixtures", Snapshots.fixtureClient(status, week = week))
                AppHost(settings, { api }, scope, todayDate = { "2026-12-01" }, minuteOfDay = { 12 * 60 }).also { hostRef = it }
            }
            GcTheme(regular = width >= 820, darkOverride = false) {
                CompositionLocalProvider(
                    LocalLang provides Lang.NL, LocalNativeNav provides NativeNav({ _, _ -> }, {}), LocalBottomClearance provides 100.dp,
                ) {
                    val s = host.stores
                    TodayScreen(s.today, host.settings.jargon, {}, {}, regular = width >= 820, strength = s.strength, body = s.body, plan = s.plan, food = s.food, foodAdd = s.foodAdd, garmin = s.garmin, coach = s.coach)
                }
            }
        }
        waitUntil(timeoutMillis = 10_000) {
            listOf(TodayTags.STAIR, TodayTags.FOOD, TodayTags.WEIGHT).all { onAllNodesWithTag(it, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() } &&
                hostRef?.stores?.let { it.food.row.state.value is LoadState.Data && it.plan.weight.state.value is LoadState.Data } == true
        }
        waitForIdle()
        waitForIdle()
        val img = onRoot().captureToImage().toPixelMap()
        val d = density.density
        check(
            Page(
                pixel = { x, y -> img[(x * d).toInt().coerceIn(0, img.width - 1), (y * d).toInt().coerceIn(0, img.height - 1)] },
                bounds = { tag ->
                    onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes().firstOrNull()?.let { n ->
                        R(n.positionInRoot.x / d, n.positionInRoot.y / d, n.size.width / d, n.size.height / d)
                    }
                },
            ),
        )
    }

    private fun close(a: Color, b: Color) = abs(a.red - b.red) < 0.02f && abs(a.green - b.green) < 0.02f && abs(a.blue - b.blue) < 0.02f

    @Test
    fun `a day with a call has its hero in the tone of that call`() = page("status", "adr20-status-early-watch") { p ->
        // adr20-status-early-watch: call level EASY, the stair step Rustige dag.
        val fill = p.pixel(p.stairLeft - 6f, p.stairMid)
        assertTrue(close(fill, light.day.rustig.fill), "the hero fill left of the stair word is the rustig tone: $fill against ${light.day.rustig.fill}")
        assertTrue(!close(fill, light.bg), "the hero is not the page")
    }

    @Test
    fun `a day without a call has a neutral surface hero`() = page("adr33-status-checkin-none", null) { p ->
        val fill = p.pixel(p.stairLeft - 6f, p.stairMid)
        val all = listOf(light.day.rust, light.day.rustig, light.day.gewoon, light.day.goed)
        assertTrue(all.none { close(fill, it.fill) }, "no day colour behind a day without a call: $fill")
        assertTrue(close(fill, light.surface), "the panel is neutral surface, not the bare page: $fill against ${light.surface}")
    }

    @Test
    fun `the stair word sits at the same x with and without a call`() {
        var withCall = 0f
        var without = 0f
        page("status", "adr20-status-early-watch") { p -> withCall = p.stairLeft }
        page("adr33-status-checkin-none", null) { p -> without = p.stairLeft }
        assertTrue(withCall > 0f && withCall == without, "nothing shifts when the call arrives: $without against $withCall")
    }

    @Test
    fun `the Eten tile stands on the food tint and the Gewicht tile on the weight tint`() = page("status", "adr20-status-early-watch") { p ->
        val f = p.bounds(TodayTags.FOOD) ?: error("no Eten tile")
        val w = p.bounds(TodayTags.WEIGHT) ?: error("no Gewicht tile")
        assertTrue(close(p.pixel(f.x + 5f, f.y + f.h / 2), light.foodTint), "the Eten tile is on the food tint: ${p.pixel(f.x + 5f, f.y + f.h / 2)}")
        assertTrue(close(p.pixel(w.x + 5f, w.y + w.h / 2), light.weightTint), "the Gewicht tile is on the weight tint: ${p.pixel(w.x + 5f, w.y + w.h / 2)}")
    }

    @Test
    fun `the chart of the Eten tile ends where the chart of the Gewicht tile ends`() = page("status", "adr20-status-early-watch") { p ->
        val f = p.bounds(TodayTags.FOOD) ?: error("no Eten tile")
        val w = p.bounds(TodayTags.WEIGHT) ?: error("no Gewicht tile")
        // The first chart node in the tree is the Eten meter (Eten composes before Gewicht).
        val charts = listOfNotNull(p.bounds(READOUT_CHART_TAG))
        assertTrue(charts.isNotEmpty(), "a tile chart is on the page")
        // Both tiles are one height and both charts sit on the tile's foot: the Eten meter is not left hanging under its text.
        assertEquals(f.bottom, w.bottom, "the tiles are one height")
        val food = charts.first()
        assertTrue(f.bottom - food.bottom < 20f, "the Eten meter sits on the tile's bottom edge: ends ${food.bottom}, tile ends ${f.bottom}")
    }

    @Test
    fun `the Gepland row leads with a 44 pt chip on the load tint`() = page("status", "adr20-status-early-watch") { p ->
        val chip = p.bounds(PLAN_CHIP_TAG) ?: error("no plan chip")
        assertEquals(44f, chip.w, "chip width")
        assertEquals(44f, chip.h, "chip height")
        assertTrue(close(p.pixel(chip.x + 4f, chip.y + chip.h / 2), light.loadTint), "the chip is on the load tint: ${p.pixel(chip.x + 4f, chip.y + chip.h / 2)}")
    }

    @Test
    fun `on the wide page the left column has hero why and plan and the right has the tiles and the doors`() = page("status", "adr20-status-early-watch", width = 1180, height = 1600) { p ->
        // V5-2 §14: two columns from 860 pt of content; left hero, why, plan, check-in; right note, tiles, Je lijf, doors.
        val hero = p.bounds(TodayTags.HERO) ?: error("no hero")
        val why = p.bounds(TodayTags.WHY) ?: error("no why card")
        val plan = p.bounds(TodayTags.PLAN) ?: error("no plan")
        val prompt = p.bounds(TodayTags.PROMPT) ?: error("no check-in")
        val food = p.bounds(TodayTags.FOOD) ?: error("no Eten tile")
        val gewicht = p.bounds(TodayTags.WEIGHT) ?: error("no Gewicht tile")
        val doors = p.bounds(TodayTags.DOORS) ?: error("no doors card")
        assertTrue(why.y >= hero.bottom && plan.y >= why.bottom && prompt.y >= plan.bottom, "left column: hero, why, plan, check-in: $hero $why $plan $prompt")
        assertEquals(hero.x, plan.x, 1f, "the left column's blocks share one left edge")
        assertTrue(food.x >= hero.right, "the tiles are in the right column: ${food.x} against the hero's right ${hero.right}")
        assertTrue(doors.x >= hero.right && doors.y >= gewicht.bottom, "the doors are in the right column under the tiles")
        assertEquals(food.x, doors.x, 1f, "the right column's blocks share one left edge")
        // ADR 0014 S31 (ruling U3, list B): the reason stands in the hero now, in one place; the why card has no "Vooral door" beside it.
        assertTrue(p.bounds(TodayTags.HERO_REASON)?.let { it.y >= hero.y && it.bottom <= hero.bottom } == true, "the reason line is inside the hero")
        assertEquals(null, p.bounds(TodayTags.BECAUSE), "no second place for the reason")
    }
}
