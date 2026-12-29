package dev.opencoach.mobile.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsNodeInteractionsProvider
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import dev.opencoach.mobile.api.OpenCoachApi
import dev.opencoach.mobile.i18n.Lang
import dev.opencoach.mobile.settings.AppSettings
import dev.opencoach.mobile.settings.InMemoryStore
import dev.opencoach.mobile.text.PlanText
import dev.opencoach.mobile.ui.screens.settings.CoachSettingsPage
import dev.opencoach.mobile.ui.screens.settings.GARMIN_DIFFERS_TAG
import dev.opencoach.mobile.ui.screens.settings.GARMIN_ONLY_TAG
import dev.opencoach.mobile.ui.screens.settings.GOAL_VALUE_TAG
import dev.opencoach.mobile.ui.screens.settings.ProfileFormRoute
import dev.opencoach.mobile.ui.screens.today.WeightPage
import dev.opencoach.mobile.ui.screens.today.WeightTags
import dev.opencoach.mobile.ui.snapshot.Snapshots
import dev.opencoach.mobile.ui.theme.GcTheme
import dev.opencoach.mobile.ui.theme.PlatformA11y
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * ADR 0040 R4 and R5 in the drawn screens: Gewicht's note under Streefgewicht (before Tempo) when Garmin still holds another goal, the
 * Garmin-only Streefgewicht row, and the same note in Settings > Coach (read view and form). Contract fixtures of :shared; "equal" is the
 * 90/93 fixture with Garmin's goal set to 90.
 */
@OptIn(ExperimentalTestApi::class)
class WeightGoalGarminUiTest {
    private val fixtures = File(System.getProperty("gc.fixtures") ?: "../shared/src/commonTest/fixtures")
    private fun read(name: String) = File(fixtures, "$name.json").readText()

    /** Profile 90 kg (PROFILE) against Garmin 93 kg: the goals differ. */
    private val differing = read("adr37-weight-charts-owner-sparse")
    private val equal = differing.replace("\"garminGoalKg\" : 93.0", "\"garminGoalKg\" : 90.0")
    /** Garmin's own goal (80, GARMIN) with a profile that holds none. */
    private val garminOnly = read("adr37-weight-charts-dense")

    /** The note as the app formats the word (PlanText.w joins "93,0 kg" with a no-break space); the key's own text is pinned by the word-parity test. */
    private val note93 = PlanText.w(Lang.NL, "profile.weightGoalGarminDiffers", "kg" to "93,0")

    @Composable
    private fun Host(routes: Map<String, String>, a11y: PlatformA11y? = null, content: @Composable (AppHost) -> Unit) {
        val scope = rememberCoroutineScope()
        val host = remember {
            val settings = AppSettings(InMemoryStore(mapOf(AppSettings.SERVER_URL to "http://fixtures", AppSettings.LANG to "nl")))
            val api = OpenCoachApi("http://fixtures", Snapshots.fixtureClient("adr-t4-morning-healing", routes = routes))
            AppHost(settings, { api }, scope, todayDate = { "2026-12-07" }, minuteOfDay = { 12 * 60 })
        }
        GcTheme(regular = false, darkOverride = false, a11yOverride = a11y) {
            CompositionLocalProvider(LocalLang provides Lang.NL, LocalNativeNav provides NativeNav({ _, _ -> }, {})) { content(host) }
        }
    }

    private fun androidx.compose.ui.test.ComposeUiTest.count(tag: String) = onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes().size
    private fun androidx.compose.ui.test.ComposeUiTest.top(tag: String) = onNodeWithTag(tag, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot.top
    private fun SemanticsNodeInteractionsProvider.has(text: String) = onAllNodesWithText(text, substring = true, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()

    /** Gewicht, once the weight has answered (its latest kg is drawn) and the profile has too (the pace door shows its value). */
    private fun androidx.compose.ui.test.ComposeUiTest.page(weight: String, profile: String, a11y: PlatformA11y? = null, loaded: String = "96,5") {
        setContent {
            Host(mapOf("/api/weight" to weight, "/api/coach/profile" to read(profile)), a11y) { h ->
                WeightPage(h.stores.plan, h.stores.food, h.stores.coach) { }
            }
        }
        waitUntil(timeoutMillis = 10_000) { count(WeightTags.PACE) == 1 && count(WeightTags.GOAL) == 1 && has(loaded) }
        waitForIdle()
    }

    @Test
    fun `Gewicht names the Garmin goal under Streefgewicht before Tempo`() = runDesktopComposeUiTest(393, 2800) {
        page(differing, "plan-profile")
        assertEquals(1, count(WeightTags.GOAL_NOTE))
        assertTrue(has(note93), "the note with the one-decimal kg")
        val goal = onNodeWithTag(WeightTags.GOAL, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        val note = top(WeightTags.GOAL_NOTE)
        val pace = top(WeightTags.PACE)
        assertTrue(goal.bottom <= note + 1f && note < pace, "goal row (${goal.bottom}) then note ($note) then Tempo ($pace)")
    }

    @Test
    fun `Gewicht keeps the note directly under Streefgewicht at AX5`() = runDesktopComposeUiTest(393, 6000) {
        page(differing, "plan-profile", PlatformA11y.Ax5)
        assertEquals(1, count(WeightTags.GOAL_NOTE))
        val goal = onNodeWithTag(WeightTags.GOAL, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        val note = top(WeightTags.GOAL_NOTE)
        assertTrue(goal.bottom <= note + 1f && note < top(WeightTags.PACE), "goal row, note, Tempo in that order at AX5")
    }

    @Test
    fun `Gewicht has no note when the goals print the same`() = runDesktopComposeUiTest(393, 2800) {
        page(equal, "plan-profile")
        assertEquals(0, count(WeightTags.GOAL_NOTE))
        assertEquals(1, count(WeightTags.GOAL))
    }

    @Test
    fun `Gewicht shows a Garmin only goal as the row value without a note`() = runDesktopComposeUiTest(393, 2800) {
        page(garminOnly, "plan-profile-unset", loaded = "84,1")
        assertEquals(0, count(WeightTags.GOAL_NOTE))
        // The node tagged as the goal row carries the value itself (not the target sentence or the chart that also print 80,0).
        val spoken = onNodeWithTag(WeightTags.GOAL).fetchSemanticsNode().config[androidx.compose.ui.semantics.SemanticsProperties.ContentDescription].joinToString(" ")
        assertTrue(spoken.contains("80,0" + Char(0xA0) + "kg"), "the goal row says its value: $spoken")
        assertTrue(top(WeightTags.GOAL) < top(WeightTags.PACE), "the row sits before Tempo")
    }

    /** #153: a GARMIN goal that is not the one Garmin reports now (the server should not send it): no note, the app's goal did not win. */
    @Test
    fun `Gewicht has no differs note for a GARMIN goal that differs from garminGoalKg`() = runDesktopComposeUiTest(393, 2800) {
        val odd = garminOnly.replace("\"garminGoalKg\" : 80.0", "\"garminGoalKg\" : 93.0")
        assertTrue(odd != garminOnly, "the fixture's Garmin goal was changed")
        page(odd, "plan-profile-unset", loaded = "84,1")
        assertEquals(0, count(WeightTags.GOAL_NOTE))
        assertEquals(1, count(WeightTags.GOAL))
        assertTrue(!has("In Garmin staat nog"))
    }

    /** The left edge of the exact text [text] (the row's headline), unmerged. */
    private fun androidx.compose.ui.test.ComposeUiTest.labelLeft(text: String) =
        onAllNodesWithText(text, useUnmergedTree = true).fetchSemanticsNodes().first().boundsInRoot.left

    @Test
    fun `Gewicht note starts at the goal label edge at the default size`() = runDesktopComposeUiTest(393, 2800) {
        page(differing, "plan-profile")
        val noteLeft = onNodeWithTag(WeightTags.GOAL_NOTE, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot.left
        assertEquals(labelLeft("Streefgewicht"), noteLeft, 0.5f)
        assertTrue(noteLeft > 0f, "grouped: inset")
    }

    @Test
    fun `Gewicht note starts at the goal label edge at AX5`() = runDesktopComposeUiTest(393, 6000) {
        page(differing, "plan-profile", PlatformA11y.Ax5)
        val noteLeft = onNodeWithTag(WeightTags.GOAL_NOTE, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot.left
        assertEquals(labelLeft("Streefgewicht"), noteLeft, 0.5f)
    }

    private fun androidx.compose.ui.test.ComposeUiTest.settings(weight: String) {
        setContent {
            Host(mapOf("/api/weight" to weight, "/api/coach/profile" to read("plan-profile"))) { h ->
                CoachSettingsPage(h.stores.coach, h.stores.plan, { _, _ -> }, onBack = {})
            }
        }
        waitUntil(timeoutMillis = 10_000) { has("Streefgewicht") }
        waitForIdle()
    }

    @Test
    fun `Settings Coach names the Garmin goal under the read view when the goals differ`() = runDesktopComposeUiTest(393, 2400) {
        settings(differing)
        waitUntil(timeoutMillis = 10_000) { count(GARMIN_DIFFERS_TAG) == 1 }
        assertTrue(has(note93))
        assertDirectlyAfterGoalValue(GARMIN_DIFFERS_TAG)
    }

    /** The note's text column is the value's and it follows the Streefgewicht value within a few dp (no row in between; it was ~11 rows below). */
    private fun androidx.compose.ui.test.ComposeUiTest.assertDirectlyAfterGoalValue(tag: String) {
        val value = onNodeWithTag(GOAL_VALUE_TAG, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        val note = onNodeWithTag(tag, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        assertEquals(value.left, note.left, 0.5f)
        assertTrue(note.top >= value.bottom - 0.5f && note.top - value.bottom < 24f, "note (${note.top}) directly under the value (${value.bottom})")
    }

    @Test
    fun `Settings Coach has neither Garmin note when the goals print the same`() = runDesktopComposeUiTest(393, 2400) {
        settings(equal)
        assertEquals(0, count(GARMIN_DIFFERS_TAG))
        assertTrue(!has("In Garmin staat nog"))
    }

    @Test
    fun `Settings Coach keeps the Garmin only note and no differs note for a Garmin only goal`() = runDesktopComposeUiTest(393, 2400) {
        setContent {
            Host(mapOf("/api/weight" to garminOnly, "/api/coach/profile" to read("plan-profile-unset"))) { h ->
                CoachSettingsPage(h.stores.coach, h.stores.plan, { _, _ -> }, onBack = {})
            }
        }
        waitUntil(timeoutMillis = 10_000) { has("Dat telt tot je hier zelf een streefgewicht invult") }
        assertEquals(0, count(GARMIN_DIFFERS_TAG))
        assertEquals(1, count(GARMIN_ONLY_TAG))
        assertDirectlyAfterGoalValue(GARMIN_ONLY_TAG)
    }

    @Test
    fun `the profile form names the Garmin goal under Streefgewicht when the goals differ`() = runDesktopComposeUiTest(393, 2400) {
        setContent {
            Host(mapOf("/api/weight" to differing, "/api/coach/profile" to read("plan-profile"))) { h ->
                LaunchedEffect(h) { h.stores.coach.profile.reload(); h.stores.plan.weight.reload() }
                ProfileFormRoute(h.stores.coach, h.stores.plan, onClose = {}, focus = null)
            }
        }
        waitUntil(timeoutMillis = 10_000) { count(GARMIN_DIFFERS_TAG) == 1 }
        assertTrue(has(note93))
    }
}
