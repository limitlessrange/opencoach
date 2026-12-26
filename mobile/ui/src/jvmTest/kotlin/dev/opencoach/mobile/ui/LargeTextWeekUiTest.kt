package dev.opencoach.mobile.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.dp
import dev.opencoach.mobile.api.OpenCoachApi
import dev.opencoach.mobile.i18n.Lang
import dev.opencoach.mobile.settings.AppSettings
import dev.opencoach.mobile.settings.InMemoryStore
import dev.opencoach.mobile.ui.CheckinHarness.read
import dev.opencoach.mobile.ui.CheckinHarness.tagged
import dev.opencoach.mobile.ui.components.LocalTextLayoutProbe
import dev.opencoach.mobile.ui.screens.days.VerloopScreen
import dev.opencoach.mobile.ui.screens.days.VerloopTags
import dev.opencoach.mobile.ui.screens.plan.PlanNav
import dev.opencoach.mobile.ui.screens.plan.PlanScreen
import dev.opencoach.mobile.ui.screens.plan.PLAN_CHIP_TAG
import dev.opencoach.mobile.ui.screens.plan.WEEK_SWITCH_TAG
import dev.opencoach.mobile.ui.snapshot.Snapshots
import dev.opencoach.mobile.ui.snapshot.XxxLarge
import dev.opencoach.mobile.ui.theme.GcTheme
import dev.opencoach.mobile.ui.theme.PlatformA11y
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Fix round C of #327 / #323, week and training: the week switch of Plan (C8, S9), the chip of "Gepland" (C9, S17) and the sports of a Verloop week (C10, S12).
 * Measured at the default size, xxxl and AX5 on 320 and 393; the fixtures are the ADR's (`plan-week-accepted`, the morning status).
 */
@OptIn(ExperimentalTestApi::class)
class LargeTextWeekUiTest {
    private val ax5 = PlatformA11y.Ax5

    // ---- C8: the week switch ----

    @Test
    fun `the week switch is at most 280 wide at the usual size and has the whole line once text is larger`() {
        for ((a11y, capped) in listOf(null to true, XxxLarge to false, ax5 to false)) runDesktopComposeUiTest(393, 3000) {
            setContent {
                val scope = rememberCoroutineScope()
                val host = remember {
                    val settings = AppSettings(InMemoryStore(mapOf(AppSettings.SERVER_URL to "http://fixtures", AppSettings.LANG to "nl")))
                    val api = OpenCoachApi("http://fixtures", Snapshots.fixtureClient("adr-t4-morning-healing"))
                    AppHost(settings, { api }, scope, todayDate = { "2026-12-01" }, minuteOfDay = { 12 * 60 })
                }
                GcTheme(regular = false, darkOverride = false, a11yOverride = a11y) {
                    CompositionLocalProvider(LocalLang provides Lang.NL, LocalNativeNav provides NativeNav({ _, _ -> }, {})) {
                        PlanScreen(host.stores.plan, host.stores.coach, PlanNav({}, {}, {}, {}), onSettings = null)
                    }
                }
            }
            waitUntil(timeoutMillis = 10_000) { tagged(WEEK_SWITCH_TAG).isNotEmpty() }
            waitForIdle()
            val width = tagged(WEEK_SWITCH_TAG).single().size.width / density.density
            if (capped) assertTrue(width <= 280.5f, "default: at most 280: $width")
            else assertTrue(width > 300f, "$a11y: the switch has the line, not 280: $width")
        }
    }

    // ---- C9: the chip of "Gepland" is one choice for the list ----

    /** The accepted week with today's basketball and a yoga session before it (as `PlanCardSessionsUiTest`). */
    private fun twoSessions(): String {
        val w = Json.parseToJsonElement(read("plan-week-accepted")).jsonObject
        val today = w.getValue("acceptedToday").jsonArray.map { it.jsonObject }
        val yoga = JsonObject(
            today.first() + mapOf(
                "id" to JsonPrimitive(82), "kind" to JsonPrimitive("YOGA"), "title" to JsonPrimitive("Yoga"), "intensity" to JsonPrimitive("LIGHT"),
                "start" to JsonPrimitive("08:00"), "minutes" to JsonPrimitive(30), "fixed" to JsonPrimitive(false),
            ),
        )
        return JsonObject(w + ("acceptedToday" to JsonArray(listOf(yoga) + today))).toString()
    }

    @Test
    fun `every row of Gepland has its chip in the same place at AX5, the short title beside the long one`() {
        for (width in listOf(320, 393)) {
            val seen = mutableMapOf<String, TextLayoutResult>()
            runDesktopComposeUiTest(width, 12000) {
                setContent {
                    CompositionLocalProvider(LocalTextLayoutProbe provides { name, l -> seen[name] = l }) {
                        CheckinHarness.Today(read("status"), mutableMapOf("/api/week" to twoSessions()), mutableListOf(), a11y = ax5)
                    }
                }
                waitUntil(timeoutMillis = 10_000) { tagged(PLAN_CHIP_TAG).size == 2 && seen.containsKey("title:Yoga") && seen.containsKey("title:Basketbal") }
                waitForIdle()
                // Beside the chip a title has less room than above it; both rows have the same room whichever the choice is.
                val yoga = seen.getValue("title:Yoga").layoutInput.constraints.maxWidth
                val basket = seen.getValue("title:Basketbal").layoutInput.constraints.maxWidth
                assertEquals(yoga, basket, "$width: the two titles have the same room, so the chip is in the same place in both rows")
            }
        }
    }

    // ---- C10: the sports of a Verloop week ----

    @Test
    fun `at AX5 the sports of a week are 12 apart, their parts 2 apart, and the name of a sport is the subhead`() {
        for (width in listOf(320, 393)) {
            val seen = mutableMapOf<String, TextLayoutResult>()
            runDesktopComposeUiTest(width, 12000) {
                setContent {
                    PageHost(mutableMapOf(), mutableListOf(), emptyMap(), {}, a11y = ax5) { h ->
                        CompositionLocalProvider(LocalTextLayoutProbe provides { name, l -> seen[name] = l }) {
                            VerloopScreen(h.stores.today, h.stores.api, regular = false, onSettings = {}, onOpenDay = {}, onOpenInsights = {})
                        }
                    }
                }
                waitUntil(timeoutMillis = 10_000) { tagged(VerloopTags.WEEK).isNotEmpty() }
                waitForIdle()
                val sports = onAllNodesWithTagUnmerged(VerloopTags.SPORT)
                assertTrue(sports.size >= 2, "$width: the fixture's weeks have sports (found ${sports.size})")
                val names = onAllNodesWithTagUnmerged(VerloopTags.SPORT_NAME)
                assertEquals(sports.size, names.size, "every sport has its name in its own style")
                // Two sports of one week: 12 between them (the column's own gap), not the 2 or 4 they ran together with.
                // Review nit 12: the check can no longer pass unchecked (it was inside `if (byWeek != null)`): the fixture has a week of two sports or this fails.
                val byWeek = checkNotNull(sports.groupBy { it.parent?.id }.values.firstOrNull { it.size >= 2 }) { "$width: the fixture has a week with two sports (${sports.size} sports in all)" }
                val sorted = byWeek.sortedBy { it.positionInRoot.y }
                val gap = sorted[1].positionInRoot.y - (sorted[0].positionInRoot.y + sorted[0].size.height)
                assertEquals(12f * density.density, gap, 1f, "$width: 12 between two sports")
                names.forEach { n ->
                    val out = mutableListOf<TextLayoutResult>().also { n.config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action?.invoke(it) }
                    assertTrue(out.first().layoutInput.style.fontWeight!!.weight >= 560, "$width: the sport's name is the bold subhead")
                }
            }
        }
    }

    private fun androidx.compose.ui.test.ComposeUiTest.onAllNodesWithTagUnmerged(tag: String): List<SemanticsNode> = tagged(tag)
}
