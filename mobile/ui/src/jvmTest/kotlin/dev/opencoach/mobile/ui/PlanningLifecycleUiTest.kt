package dev.opencoach.mobile.ui

import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import dev.opencoach.mobile.ui.CheckinHarness.read
import dev.opencoach.mobile.ui.screens.today.TodayTags
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * ADR 0051 H8: "with the app in front". The harness' day is Sunday 2026-11-22 (its Friday 2026-11-20); the clock is driven by hand (`autoAdvance` off) so a
 * second is a second: a report must not leave before it, whatever the paused or covered page did meanwhile.
 */
@OptIn(ExperimentalTestApi::class)
class PlanningLifecycleUiTest {
    private class Owner : LifecycleOwner {
        val registry: LifecycleRegistry = LifecycleRegistry.createUnsafe(this)
        override val lifecycle: Lifecycle get() = registry
    }

    private val ask = read("adr51-functions-planning-ask")

    private class Rig(val owner: Owner, val strip: MutableState<Boolean>, val shown: MutableState<Boolean>, val writes: MutableList<String>) {
        fun asked() = synchronized(writes) { writes.filter { it.startsWith("PUT /api/functions/planning/asked") } }
    }

    private fun ComposeUiTest.tagged(tag: String) = onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()

    private fun ComposeUiTest.rig(front: Boolean, stripOn: Boolean = true, withFunctions: Boolean = true): Rig {
        dev.opencoach.mobile.ui.screens.today.EntranceMemory.enabled = false
        val owner = Owner()
        owner.registry.currentState = if (front) Lifecycle.State.RESUMED else Lifecycle.State.STARTED
        val strip = mutableStateOf(stripOn)
        val shown = mutableStateOf(true)
        val writes = mutableListOf<String>()
        val routes = mutableMapOf("/api/functions" to ask, "PUT /api/functions/planning/asked" to ask)
        setContent {
            CheckinHarness.Today(
                read("adr-t4-morning-healing"), routes, writes, lifecycleOwner = owner, withFunctions = withFunctions,
                stripVisible = { strip.value }, shown = { shown.value },
            )
        }
        return Rig(owner, strip, shown, writes)
    }

    /** Frames by hand until the question stands; the clock then stands where the card was just drawn (a frame or two later at most). */
    private fun ComposeUiTest.untilQuestion() {
        mainClock.autoAdvance = false
        val end = System.currentTimeMillis() + 10_000
        while (!tagged(TodayTags.PLANNING_YES)) {
            check(System.currentTimeMillis() < end) { "the question never stood" }
            mainClock.advanceTimeByFrame()
            Thread.sleep(5)
        }
    }

    private fun ComposeUiTest.pass(ms: Long) {
        mainClock.advanceTimeBy(ms)
        Thread.sleep(50)
        mainClock.advanceTimeByFrame()
    }

    private fun ComposeUiTest.awaitAsked(rig: Rig, n: Int) {
        val end = System.currentTimeMillis() + 10_000
        while (rig.asked().size < n && System.currentTimeMillis() < end) { mainClock.advanceTimeByFrame(); Thread.sleep(10) }
    }

    @Test
    fun `a page that is paused reports nothing and the second runs once the app is in front`() = runDesktopComposeUiTest(393, 2600) {
        val rig = rig(front = false)
        untilQuestion()
        pass(3000)
        assertEquals(emptyList(), rig.asked(), "paused for three seconds: nothing")
        rig.owner.registry.currentState = Lifecycle.State.RESUMED
        mainClock.advanceTimeByFrame()
        pass(500)
        assertEquals(emptyList(), rig.asked(), "half a second in front: not yet")
        pass(600)
        awaitAsked(rig, 1)
        assertEquals(1, rig.asked().size, rig.asked().toString())
    }

    @Test
    fun `a pause at six tenths of a second starts the second over`() = runDesktopComposeUiTest(393, 2600) {
        val rig = rig(front = true)
        untilQuestion()
        pass(600)
        rig.owner.registry.currentState = Lifecycle.State.STARTED
        mainClock.advanceTimeByFrame()
        pass(3000)
        assertEquals(emptyList(), rig.asked(), "the first 0.6 s do not count with the second 0.6 s")
        rig.owner.registry.currentState = Lifecycle.State.RESUMED
        mainClock.advanceTimeByFrame()
        pass(500)
        assertEquals(emptyList(), rig.asked(), "0.5 s after the return: not yet")
        pass(600)
        awaitAsked(rig, 1)
        assertEquals(1, rig.asked().size, rig.asked().toString())
    }

    @Test
    fun `a page that is not on show reports nothing until it is`() = runDesktopComposeUiTest(393, 2600) {
        val rig = rig(front = true, stripOn = false)
        untilQuestion()
        pass(3000)
        assertEquals(emptyList(), rig.asked(), "covered: nothing")
        rig.strip.value = true
        mainClock.advanceTimeByFrame()
        pass(500)
        assertEquals(emptyList(), rig.asked(), "half a second on show: not yet")
        pass(600)
        awaitAsked(rig, 1)
        assertTrue(rig.asked().size == 1, rig.asked().toString())
    }

    @Test
    fun `the lifecycle observer of the card is removed when Vandaag leaves`() {
        fun observers(withFunctions: Boolean): Int {
            var count = -1
            runDesktopComposeUiTest(393, 2600) {
                val rig = rig(front = true, withFunctions = withFunctions)
                waitForIdle()
                rig.shown.value = false
                waitForIdle()
                count = rig.owner.registry.observerCount
            }
            return count
        }
        assertEquals(observers(withFunctions = false), observers(withFunctions = true), "nothing of the card is left on the lifecycle after Vandaag has left")
    }
}
