package dev.garmincoach.mobile.ui

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import androidx.compose.ui.graphics.asSkiaBitmap
import dev.garmincoach.mobile.api.ApiJson
import dev.garmincoach.mobile.api.GarminCoachApi
import dev.garmincoach.mobile.api.PlanSource
import dev.garmincoach.mobile.api.PlannedWorkout
import dev.garmincoach.mobile.api.Proposal
import dev.garmincoach.mobile.api.ProposalChange
import dev.garmincoach.mobile.api.ProposalStatus
import dev.garmincoach.mobile.api.ProposalTrigger
import dev.garmincoach.mobile.api.ProposalWorkout
import dev.garmincoach.mobile.api.WeekResponse
import dev.garmincoach.mobile.i18n.Lang
import dev.garmincoach.mobile.settings.AppSettings
import dev.garmincoach.mobile.settings.InMemoryStore
import dev.garmincoach.mobile.text.PlanText
import dev.garmincoach.mobile.ui.screens.plan.MOVE_ACTION_TAG
import dev.garmincoach.mobile.ui.screens.plan.MOVE_DAY_TAG
import dev.garmincoach.mobile.ui.screens.plan.MOVE_ERROR_TAG
import dev.garmincoach.mobile.ui.screens.plan.MOVE_LIST_TAG
import dev.garmincoach.mobile.ui.screens.plan.PlanNav
import dev.garmincoach.mobile.ui.screens.plan.PlanScreen
import dev.garmincoach.mobile.ui.snapshot.Snapshots
import dev.garmincoach.mobile.ui.theme.GcTheme
import dev.garmincoach.mobile.ui.theme.PlatformA11y
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * B11 (ADR 0021 R44.7, D85) in Week: "Verplaats naar…" shows only for a movable row, opens "Naar welke dag?", a day posts the move and the
 * "Verplaatsen?" card appears; a 422 keeps the list and says "Dat past niet in je week. Kies een andere dag.". The shots (light, AX5, dark)
 * are written to ui/build/snapshots/b5/b11-*. Fixture week 2026-W49, Tuesday 2026-12-01, 12:00.
 */
@OptIn(ExperimentalTestApi::class)
class MoveItemUiTest {
    private val fixtures = File(System.getProperty("gc.fixtures") ?: "../shared/src/commonTest/fixtures")
    private val accepted = ApiJson.decodeFromString(WeekResponse.serializer(), File(fixtures, "plan-week-accepted.json").readText())
    private val wed: PlannedWorkout = accepted.days.flatMap { it.workouts }.first { it.id == 82L }
    private val out = File(System.getProperty("gc.out") ?: "build/snapshots", "b5")

    private val userCard = Proposal(
        id = 9, workoutId = 82, trigger = ProposalTrigger.USER, status = ProposalStatus.OPEN, source = PlanSource.FALLBACK,
        change = ProposalChange(date = "2026-12-03"), why = "",
        workout = ProposalWorkout("2026-12-02", wed.start, wed.kind, wed.title, wed.intensity, wed.minutes),
    )
    private val moved = accepted.copy(proposals = accepted.proposals + userCard)

    private fun run(
        routes: Map<String, String>, height: Int = 2600, dark: Boolean = false, a11y: PlatformA11y? = null,
        body: ComposeUiTest.(writes: MutableList<String>) -> Unit,
    ) = runDesktopComposeUiTest(393, height) {
        val writes = mutableListOf<String>()
        setContent {
            val scope = rememberCoroutineScope()
            val host = remember {
                val settings = AppSettings(InMemoryStore(mapOf(AppSettings.SERVER_URL to "http://fixtures", AppSettings.LANG to "nl")))
                val api = GarminCoachApi("http://fixtures", Snapshots.fixtureClient("adr-t4-morning-healing", routes = routes, writes = writes))
                AppHost(settings, { api }, scope, todayDate = { "2026-12-01" }, minuteOfDay = { 12 * 60 })
            }
            GcTheme(regular = false, darkOverride = dark, a11yOverride = a11y) {
                CompositionLocalProvider(LocalLang provides Lang.NL) {
                    PlanScreen(host.stores.plan, host.stores.coach, PlanNav({}, {}, {}, {}), onSettings = null)
                }
            }
        }
        body(writes)
    }

    private fun ComposeUiTest.openRow() {
        val row = hasContentDescription(PlanText.workoutSpoken(wed, Lang.NL))
        waitUntil(timeoutMillis = 10_000) { onAllNodes(row).fetchSemanticsNodes().isNotEmpty() }
        onAllNodes(row)[0].performScrollTo().performClick()
        waitForIdle()
    }

    private fun ComposeUiTest.shoot(name: String) {
        waitForIdle()
        val bitmap = onRoot().captureToImage().asSkiaBitmap()
        val png = org.jetbrains.skia.Image.makeFromBitmap(bitmap).encodeToData(org.jetbrains.skia.EncodedImageFormat.PNG)
        val file = File(out, "$name.png")
        file.parentFile.mkdirs()
        file.writeBytes(requireNotNull(png) { "png of $name" }.bytes)
        assertTrue(file.length() > 10_000, "$name has content")
    }

    private fun ComposeUiTest.tags(tag: String) = onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes()

    @Test
    fun `the action shows in the expanded block of a movable row only`() = run(emptyMap()) { _ ->
        openRow()
        assertEquals(1, tags(MOVE_ACTION_TAG).size, "the Wednesday session is movable")
        // Today's 19:30 session has an open coach proposal and the done 07:00 session of Monday is over: no action on either.
        val label = tags(MOVE_ACTION_TAG).single().config[androidx.compose.ui.semantics.SemanticsProperties.ContentDescription].single()
        assertEquals("Verplaats ${PlanText.workoutTitle(wed, Lang.NL, false)} naar een andere dag", label)
        shoot("b11-row-action")
    }

    @Test
    fun `the day list names the days after today without the own day and a tap posts the date and shows the card`() = run(mapOf("POST /api/week/workouts/82/move" to moved.let { ApiJson.encodeToString(WeekResponse.serializer(), it) })) { writes ->
        openRow()
        onAllNodes(hasText("Verplaats naar…"), useUnmergedTree = true)[0].performScrollTo().performClick()
        waitForIdle()
        assertEquals(1, tags(MOVE_LIST_TAG).size)
        assertTrue(onAllNodesWithText("Naar welke dag?", useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty())
        assertEquals(
            listOf("2026-12-03", "2026-12-04", "2026-12-05", "2026-12-06").map { MOVE_DAY_TAG + it },
            listOf("2026-12-03", "2026-12-04", "2026-12-05", "2026-12-06").map { MOVE_DAY_TAG + it }.filter { tags(it).isNotEmpty() },
        )
        assertTrue(tags(MOVE_DAY_TAG + "2026-12-02").isEmpty(), "the item's own day is absent")
        shoot("b11-day-list")
        onAllNodes(androidx.compose.ui.test.hasTestTag(MOVE_DAY_TAG + "2026-12-03"), useUnmergedTree = true)[0].performScrollTo().performClick()
        waitUntil(timeoutMillis = 10_000) { onAllNodesWithText("Verplaatsen?", useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }
        assertEquals("POST /api/week/workouts/82/move {\"date\":\"2026-12-03\"}", writes.single { it.startsWith("POST /api/week/workouts/82/move") })
        assertTrue(tags(MOVE_LIST_TAG).isEmpty(), "the list closed")
        assertTrue(onAllNodesWithText("in plaats van morgen", useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty())
        onAllNodes(hasText("Verplaatsen?"), useUnmergedTree = true)[0].performScrollTo()
        shoot("b11-user-card")
    }

    @Test
    fun `a refused day keeps the list open with the line under it`() = run(mapOf("POST /api/week/workouts/82/move" to "422 {\"code\":\"MOVE_NOT_VALID\"}")) { _ ->
        openRow()
        onAllNodes(hasText("Verplaats naar…"), useUnmergedTree = true)[0].performScrollTo().performClick()
        waitForIdle()
        onAllNodes(androidx.compose.ui.test.hasTestTag(MOVE_DAY_TAG + "2026-12-04"), useUnmergedTree = true)[0].performScrollTo().performClick()
        waitUntil(timeoutMillis = 10_000) { tags(MOVE_ERROR_TAG).isNotEmpty() }
        assertTrue(onAllNodesWithText("Dat past niet in je week. Kies een andere dag.", useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty())
        assertEquals(1, tags(MOVE_LIST_TAG).size, "the list stays")
        // The page's own write line stays silent: the day list says it.
        assertEquals(0, onAllNodesWithText("Niet opgeslagen.", useUnmergedTree = true).fetchSemanticsNodes().size, "no Niet opgeslagen. at the top after a 422")
        shoot("b11-refused")
    }

    @Test
    fun `a 409 PROPOSAL_OPEN leaves no Niet opgeslagen line at the top`() = run(mapOf("POST /api/week/workouts/82/move" to "409 {\"code\":\"PROPOSAL_OPEN\"}")) { _ ->
        openRow()
        onAllNodes(hasText("Verplaats naar…"), useUnmergedTree = true)[0].performScrollTo().performClick()
        waitForIdle()
        onAllNodes(androidx.compose.ui.test.hasTestTag(MOVE_DAY_TAG + "2026-12-04"), useUnmergedTree = true)[0].performScrollTo().performClick()
        waitUntil(timeoutMillis = 10_000) { tags(MOVE_LIST_TAG).isEmpty() }
        waitForIdle()
        assertEquals(0, onAllNodesWithText("Niet opgeslagen.", useUnmergedTree = true).fetchSemanticsNodes().size, "no Niet opgeslagen. at the top after a 409")
    }

    @Test
    fun `AX5 and dark keep the action the list and the card readable`() {
        val post = mapOf("POST /api/week/workouts/82/move" to ApiJson.encodeToString(WeekResponse.serializer(), moved))
        // A8: a window the reader can look at (a 4200 pt page is shown at half size): scrolled so the list with its toggle is in frame.
        run(post, height = 1900, a11y = PlatformA11y.Ax5) { _ ->
            openRow()
            onAllNodes(hasText("Verplaats naar…"), useUnmergedTree = true)[0].performScrollTo().performClick()
            waitForIdle()
            onAllNodes(androidx.compose.ui.test.hasTestTag(MOVE_DAY_TAG + "2026-12-06"), useUnmergedTree = true)[0].performScrollTo()
            shoot("b11-day-list-ax5")
        }
        run(post, height = 2600, dark = true) { _ ->
            openRow()
            onAllNodes(hasText("Verplaats naar…"), useUnmergedTree = true)[0].performScrollTo().performClick()
            waitForIdle()
            onAllNodes(androidx.compose.ui.test.hasTestTag(MOVE_DAY_TAG + "2026-12-03"), useUnmergedTree = true)[0].performScrollTo().performClick()
            waitUntil(timeoutMillis = 10_000) { onAllNodesWithText("Verplaatsen?", useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }
            shoot("b11-user-card-dark")
        }
        run(post.mapValues { ApiJson.encodeToString(WeekResponse.serializer(), moved) }, height = 1900, a11y = PlatformA11y.Ax5) { _ ->
            openRow()
            onAllNodes(hasText("Verplaats naar…"), useUnmergedTree = true)[0].performScrollTo().performClick()
            waitForIdle()
            onAllNodes(androidx.compose.ui.test.hasTestTag(MOVE_DAY_TAG + "2026-12-03"), useUnmergedTree = true)[0].performScrollTo().performClick()
            waitUntil(timeoutMillis = 10_000) { onAllNodesWithText("Verplaatsen?", useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }
            waitForIdle()
            // The last "Hou het plan" is the move card's (the coach's card of the evening sits above it).
            val keeps = onAllNodes(hasText("Hou het plan"), useUnmergedTree = true)
            keeps[keeps.fetchSemanticsNodes().size - 1].performScrollTo()
            shoot("b11-user-card-ax5")
        }
    }
}
