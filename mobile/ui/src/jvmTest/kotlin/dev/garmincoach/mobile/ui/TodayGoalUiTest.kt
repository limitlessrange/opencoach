package dev.garmincoach.mobile.ui

import kotlinx.coroutines.CompletableDeferred
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import androidx.compose.ui.unit.dp
import dev.garmincoach.mobile.api.GarminCoachApi
import dev.garmincoach.mobile.api.WeightDirection
import dev.garmincoach.mobile.i18n.Lang
import dev.garmincoach.mobile.settings.AppSettings
import dev.garmincoach.mobile.settings.InMemoryStore
import dev.garmincoach.mobile.settings.TodayPrefs
import dev.garmincoach.mobile.state.LoadState
import dev.garmincoach.mobile.ui.screens.today.TodayScreen
import dev.garmincoach.mobile.ui.screens.today.TodayTags
import dev.garmincoach.mobile.ui.snapshot.Snapshots
import dev.garmincoach.mobile.ui.theme.GcTheme
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * ADR 0024 section 4.5 (D78) on screen: the order by the remembered or loaded direction, the disclosure (closed by default, remembered on the
 * device, spoken state), the open spots outside it and the goal line. Synthetic fixtures only.
 */
@OptIn(ExperimentalTestApi::class)
class TodayGoalUiTest {
    private val fixtures = File(System.getProperty("gc.fixtures") ?: "../shared/src/commonTest/fixtures")
    private val lose = "plan-profile"
    private val hold = "plan-profile-hold"

    private fun settings(vararg prefs: Pair<String, String>, store: InMemoryStore = InMemoryStore()): AppSettings {
        prefs.forEach { (k, v) -> store.set(k, v) }
        store.set(AppSettings.SERVER_URL, "http://fixtures")
        store.set(AppSettings.LANG, "nl")
        return AppSettings(store)
    }

    /** Vandaag in the shell's hosting (a [NativeNav]), [height] points tall; [block] gets the host to look into the stores. */
    private fun page(settings: AppSettings, profile: String? = lose, height: Int = 2600, initialScroll: Int = 0, profileGate: CompletableDeferred<Unit>? = null, block: ComposeUiTest.(() -> AppHost) -> Unit) =
        runDesktopComposeUiTest(393, height) {
            var hostRef: AppHost? = null
            setContent {
                val scope = rememberCoroutineScope()
                val host = remember {
                    val routes = profile?.let { mapOf("/api/coach/profile" to File(fixtures, "$it.json").readText()) } ?: emptyMap()
                    val api = GarminCoachApi("http://fixtures", Snapshots.fixtureClient("status", week = "adr20-status-early-watch", routes = routes, gates = profileGate?.let { mapOf("/api/coach/profile" to it) } ?: emptyMap()))
                    AppHost(settings, { api }, scope, todayDate = { "2026-12-01" }, minuteOfDay = { 12 * 60 }).also { hostRef = it }
                }
                GcTheme(regular = false, darkOverride = false) {
                    CompositionLocalProvider(
                        LocalLang provides Lang.NL,
                        LocalNativeNav provides NativeNav({ _, _ -> }, {}),
                        LocalBottomClearance provides 99.dp,
                        LocalInitialScroll provides initialScroll,
                    ) {
                        val s = host.stores
                        TodayScreen(
                            s.today, host.settings.jargon, {}, {}, regular = false, strength = s.strength, body = s.body, plan = s.plan, food = s.food,
                            foodAdd = s.foodAdd, garmin = s.garmin, coach = s.coach, prefs = host.settings.today,
                        )
                    }
                }
            }
            // With a held profile the page is looked at before the profile has answered.
            val ready = { hostRef?.stores?.let { (profileGate != null || it.coach.profile.state.value is LoadState.Data) && it.plan.weight.state.value is LoadState.Data } == true }
            waitUntil(timeoutMillis = 10_000) { ready() && has(TodayTags.FOOD) && has(TodayTags.STAIR) }
            waitForIdle()
            block { hostRef ?: error("no host") }
        }

    private fun ComposeUiTest.has(tag: String) = onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
    private fun ComposeUiTest.top(tag: String) = onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes().first().positionInRoot.y

    // V5-2 §13.1: the hero is first in BOTH orders; goal order puts the tiles right under it, BEFORE the plan; day order has the plan first.
    private fun ComposeUiTest.goalOrder() = top(TodayTags.FOOD) < top(TodayTags.PLAN)

    // ---- the order ----

    @Test
    fun `a LOSE profile puts Eten and Gewicht under the verdict and above the plan`() = page(settings()) {
        assertTrue(goalOrder(), "readouts above the plan")
        assertTrue(top(TodayTags.STAIR) < top(TodayTags.FOOD), "the verdict stays first")
    }

    @Test
    fun `a HOLD profile keeps the plan above the readouts`() = page(settings(), hold) {
        assertFalse(goalOrder(), "plan above the readouts")
        assertTrue(top(TodayTags.STAIR) < top(TodayTags.PLAN), "the verdict stays first")
    }

    @Test
    fun `a device that saw LOSE keeps goal order until a HOLD profile arrives at the top`() {
        val store = InMemoryStore()
        val gate = CompletableDeferred<Unit>()
        page(settings(TodayPrefs.DIRECTION to "LOSE", store = store), hold, profileGate = gate) { host ->
            // The profile is held back: the device's memory decides, so the readouts are above the verdict and no direction is stored yet.
            assertTrue(host().stores.coach.profile.state.value !is LoadState.Data, "the profile is still pending")
            assertTrue(goalOrder(), "remembered LOSE: goal order while the profile is pending")
            assertEquals("LOSE", store.get(TodayPrefs.DIRECTION))
            // The HOLD profile arrives at scroll 0: day order takes over, and the device remembers it.
            gate.complete(Unit)
            waitUntil(timeoutMillis = 10_000) { !goalOrder() }
            assertEquals(WeightDirection.HOLD, host().settings.today.direction)
            assertEquals("HOLD", store.get(TodayPrefs.DIRECTION))
        }
    }

    @Test
    fun `a loaded direction is remembered on the device`() {
        page(settings(), lose) { host -> assertEquals(WeightDirection.LOSE, host().settings.today.direction) }
    }

    /**
     * The switch happens only at scroll 0: the device remembered LOSE, the HOLD profile arrives while the page is scrolled down, so the page
     * keeps goal order; back at the top it takes day order.
     */
    @Test
    fun `a changed direction is applied only when the page is at the top`() {
        val store = InMemoryStore()
        page(settings(TodayPrefs.DIRECTION to "LOSE", store = store), hold, height = 500, initialScroll = 400) {
            // HOLD has arrived (page() waited for it) but the page is scrolled: still goal order (Eten above the stair word).
            assertTrue(goalOrder(), "scrolled page keeps goal order")
            // Back to the top: day order.
            repeat(6) { onNodeWithTag(TodayTags.FOOD, useUnmergedTree = true).performTouchInput { swipeDown(startY = 10f, endY = 480f) } }
            waitUntil(timeoutMillis = 10_000) { !goalOrder() }
        }
    }

    // ---- the disclosure ----

    @Test
    fun `the disclosure is closed by default and hides the answers and Alle cijfers`() = page(settings()) {
        assertTrue(has(TodayTags.MORE))
        assertFalse(has(TodayTags.MORE_BODY), "closed: the answers are not drawn")
        assertEquals("ingeklapt", onNodeWithTag(TodayTags.MORE, useUnmergedTree = true).fetchSemanticsNode().config[SemanticsProperties.StateDescription])
    }

    @Test
    fun `opening the disclosure shows the answers and says uitgeklapt and the choice is remembered`() {
        val store = InMemoryStore()
        val s = settings(store = store)
        page(s) { host ->
            onNodeWithTag(TodayTags.MORE, useUnmergedTree = true).performScrollTo().performClick()
            waitUntil(timeoutMillis = 10_000) { has(TodayTags.MORE_BODY) }
            assertEquals("uitgeklapt", onNodeWithTag(TodayTags.MORE, useUnmergedTree = true).fetchSemanticsNode().config[SemanticsProperties.StateDescription])
            val spoken = onNodeWithTag(TodayTags.MORE, useUnmergedTree = true).fetchSemanticsNode().config[SemanticsProperties.ContentDescription].joinToString(" ")
            assertTrue("Training, herstel en slaap" in spoken && "De cijfers achter je advies" in spoken, "spoken: $spoken")
            assertTrue(host().settings.today.moreOpen)
            assertEquals("true", store.get(TodayPrefs.MORE_OPEN))
        }
        // A relaunch on the same device (a new AppSettings on the same store): open without a tap.
        page(settings(store = store)) { assertTrue(has(TodayTags.MORE_BODY), "remembered open") }
        // And closing it is remembered too.
        page(settings(store = store)) {
            onNodeWithTag(TodayTags.MORE, useUnmergedTree = true).performScrollTo().performClick()
            waitUntil(timeoutMillis = 10_000) { !has(TodayTags.MORE_BODY) }
        }
        page(settings(store = store)) { assertFalse(has(TodayTags.MORE_BODY), "remembered closed") }
    }

    @Test
    fun `the open spots stay visible while the disclosure is closed`() = page(settings()) {
        assertFalse(has(TodayTags.MORE_BODY))
        assertTrue(has(TodayTags.SPOTS), "the spots sit outside the disclosure")
    }

    // ---- the goal line ----

    @Test
    fun `goal order shows the goal line and day order does not`() {
        page(settings()) { assertTrue(has(TodayTags.GOAL_LINE)) }
        page(settings(), hold) { assertFalse(has(TodayTags.GOAL_LINE)); assertTrue(has(TodayTags.TREND_LINE)) }
    }
}
