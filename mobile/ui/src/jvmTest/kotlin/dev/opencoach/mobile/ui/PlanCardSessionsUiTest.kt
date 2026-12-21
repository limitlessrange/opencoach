package dev.opencoach.mobile.ui

import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import dev.opencoach.mobile.ui.CheckinHarness.read
import dev.opencoach.mobile.ui.screens.plan.PLAN_CHIP_TAG
import dev.opencoach.mobile.ui.screens.today.TodayTags
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * BL-206 design review: several sessions in Vandaag's Gepland card get the web's hairline and row padding between them (the sign line of
 * one session never touches the next title). The icon rule (only a basketball session carries the basketball) is `PlanChipGlyphTest`.
 */
@OptIn(ExperimentalTestApi::class)
class PlanCardSessionsUiTest {
    /** The accepted week with today's basketball and a yoga session before it (synthetic, from the plan fixture). */
    private fun week(sessions: Int): String {
        val w = Json.parseToJsonElement(read("plan-week-accepted")).jsonObject
        val today = w.getValue("acceptedToday").jsonArray.map { it.jsonObject }
        val yoga = JsonObject(today.first() + mapOf(
            "id" to kotlinx.serialization.json.JsonPrimitive(82), "kind" to kotlinx.serialization.json.JsonPrimitive("YOGA"),
            "title" to kotlinx.serialization.json.JsonPrimitive("Yoga"), "intensity" to kotlinx.serialization.json.JsonPrimitive("LIGHT"),
            "start" to kotlinx.serialization.json.JsonPrimitive("08:00"), "minutes" to kotlinx.serialization.json.JsonPrimitive(30),
            "fixed" to kotlinx.serialization.json.JsonPrimitive(false),
        ))
        val list = if (sessions == 2) listOf(yoga) + today else today
        return JsonObject(w + ("acceptedToday" to JsonArray(list))).toString()
    }

    private fun ComposeUiTest.count(tag: String) = onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes().size

    @Test
    fun `two sessions have a hairline between them and one session has none`() {
        for ((sessions, separators) in listOf(2 to 1, 1 to 0)) {
            runDesktopComposeUiTest(393, 2400) {
                setContent { CheckinHarness.Today(read("status"), mutableMapOf("/api/week" to week(sessions)), mutableListOf()) }
                waitUntil(timeoutMillis = 10_000) { count(PLAN_CHIP_TAG) == sessions }
                waitForIdle()
                assertEquals(separators, count(TodayTags.PLAN_SEP), "$sessions sessions")
                if (sessions == 2) {
                    val chips = onAllNodesWithTag(PLAN_CHIP_TAG, useUnmergedTree = true).fetchSemanticsNodes()
                    val sep = onAllNodesWithTag(TodayTags.PLAN_SEP, useUnmergedTree = true).fetchSemanticsNodes().single()
                    val first = chips[0].positionInRoot.y + chips[0].size.height
                    val second = chips[1].positionInRoot.y
                    assertTrue(sep.positionInRoot.y >= first, "the hairline is under the first session")
                    assertTrue(sep.positionInRoot.y + sep.size.height < second, "and above the second, with padding: ${sep.positionInRoot.y} < $second")
                }
            }
        }
    }
}
