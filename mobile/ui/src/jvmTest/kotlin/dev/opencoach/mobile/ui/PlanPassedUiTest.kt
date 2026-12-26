package dev.opencoach.mobile.ui

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import dev.opencoach.mobile.ui.screens.today.DEVICE_MINUTE_TICK_MS
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import dev.opencoach.mobile.ui.CheckinHarness.read
import dev.opencoach.mobile.ui.theme.PlatformA11y
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * ADR 0048 R32 (#96): in Vandaag's Gepland card a session whose end has passed (the harness clock is 12:00) is read as "tijd voorbij"
 * and an open one is not. The row is one merged label (`clearAndSetSemantics`), so the words are checked on that label.
 */
@OptIn(ExperimentalTestApi::class)
class PlanPassedUiTest {
    private val passedWord = "tijd voorbij"

    /** Today's basketball (19:30, open) and a yoga session at 08:00 for 30 minutes (over at 12:00). */
    private fun week(): String {
        val w = Json.parseToJsonElement(read("plan-week-accepted")).jsonObject
        val today = w.getValue("acceptedToday").jsonArray.map { it.jsonObject }
        val yoga = JsonObject(today.first() + mapOf(
            "id" to JsonPrimitive(82), "kind" to JsonPrimitive("YOGA"), "title" to JsonPrimitive("Yoga"), "intensity" to JsonPrimitive("LIGHT"),
            "start" to JsonPrimitive("08:00"), "minutes" to JsonPrimitive(30), "fixed" to JsonPrimitive(false),
        ))
        return JsonObject(w + ("acceptedToday" to JsonArray(listOf(yoga) + today))).toString()
    }

    private fun labelOf(title: String) = SemanticsMatcher("label with $title") { n ->
        n.config.getOrNull(SemanticsProperties.ContentDescription)?.any { it.contains(title) } == true
    }

    private fun ComposeUiTest.labels(title: String): List<String> =
        onAllNodes(labelOf(title)).fetchSemanticsNodes().map { it.config[SemanticsProperties.ContentDescription].joinToString(" ") }

    private fun check(ax5: Boolean) = runDesktopComposeUiTest(393, if (ax5) 4200 else 2400) {
        setContent { CheckinHarness.Today(read("status"), mutableMapOf("/api/week" to week()), mutableListOf(), a11y = if (ax5) PlatformA11y.Ax5 else null) }
        waitUntil(timeoutMillis = 10_000) { labels("Yoga").isNotEmpty() && labels("Basketbal").isNotEmpty() }
        val yoga = labels("Yoga")
        val ball = labels("Basketbal")
        assertEquals(1, yoga.size, "$yoga")
        assertTrue(yoga.single().contains(passedWord), "the session that is over says so: $yoga")
        assertTrue(ball.none { it.contains(passedWord) }, "the open session does not: $ball")
    }

    @Test
    fun `A session that is over says tijd voorbij and an open one does not`() = check(ax5 = false)

    @Test
    fun `A session that is over says tijd voorbij at the largest text size`() = check(ax5 = true)

    // ---- ADR 0048 R32: the clock follows the device while the page is up, with no data change ----

    private val lifeOwner = object : LifecycleOwner {
        val registry: LifecycleRegistry = LifecycleRegistry.createUnsafe(this)
        override val lifecycle: Lifecycle get() = registry
    }

    /** Yoga ends 08:30; the clock starts at 08:10 (not over). [body] moves it. */
    private val onShow = androidx.compose.runtime.mutableStateOf(true)

    private fun clockTest(body: ComposeUiTest.(clock: androidx.compose.runtime.MutableIntState, shown: androidx.compose.runtime.MutableState<Boolean>) -> Unit) =
        runDesktopComposeUiTest(393, 2400) {
            val clock = androidx.compose.runtime.mutableIntStateOf(8 * 60 + 10)
            val shown = androidx.compose.runtime.mutableStateOf(true)
            onShow.value = true
            lifeOwner.registry.currentState = Lifecycle.State.RESUMED
            setContent {
                CheckinHarness.Today(
                    read("status"), mutableMapOf("/api/week" to week()), mutableListOf(),
                    minute = { clock.intValue }, lifecycleOwner = lifeOwner, shown = { shown.value }, stripVisible = { onShow.value },
                )
            }
            waitUntil(timeoutMillis = 10_000) { labels("Yoga").isNotEmpty() && labels("Basketbal").isNotEmpty() }
            assertTrue(labels("Yoga").none { it.contains(passedWord) }, "08:10: the session is not over")
            body(clock, shown)
        }

    @Test
    fun `The clock going past the end of a session while the page stays up changes the label with no data change`() = clockTest { clock, _ ->
        clock.intValue = 8 * 60 + 40
        mainClock.advanceTimeBy(DEVICE_MINUTE_TICK_MS + 1_000)
        waitForIdle()
        assertTrue(labels("Yoga").single().contains(passedWord), "the minute tick read the clock: ${labels("Yoga")}")
    }

    @Test
    fun `A Vandaag kept alive but not on show does not tick and reads the clock when it is shown again`() = clockTest { clock, _ ->
        onShow.value = false
        waitForIdle()
        clock.intValue = 8 * 60 + 40
        mainClock.advanceTimeBy(DEVICE_MINUTE_TICK_MS * 3)
        waitForIdle()
        assertTrue(!labels("Yoga").single().contains(passedWord), "hidden: no tick read the clock: ${labels("Yoga")}")
        mainClock.autoAdvance = false
        onShow.value = true
        repeat(5) { mainClock.advanceTimeByFrame() }
        assertTrue(labels("Yoga").single().contains(passedWord), "shown again: the clock was read: ${labels("Yoga")}")
    }

    @Test
    fun `Returning to the app reads the clock at once`() = clockTest { clock, _ ->
        clock.intValue = 8 * 60 + 40
        runOnUiThread { lifeOwner.registry.currentState = Lifecycle.State.STARTED; lifeOwner.registry.currentState = Lifecycle.State.RESUMED }
        waitForIdle()
        assertTrue(labels("Yoga").single().contains(passedWord), "ON_RESUME read the clock: ${labels("Yoga")}")
    }

    @Test
    fun `The page coming back on screen reads the clock`() = clockTest { clock, shown ->
        shown.value = false
        waitForIdle()
        clock.intValue = 8 * 60 + 40
        // No virtual time passes: the label is the new composition's own read, not a minute tick's.
        mainClock.autoAdvance = false
        shown.value = true
        repeat(5) { mainClock.advanceTimeByFrame() }
        assertTrue(labels("Yoga").single().contains(passedWord), "a new composition read the clock: ${labels("Yoga")}")
    }
}
