package dev.opencoach.mobile.ui.snapshot

import dev.opencoach.mobile.state.LoadState
import dev.opencoach.mobile.ui.screens.today.TodayTags
import java.io.File
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * ADR 0048 R35 (#292): Vandaag with the goal line and the weight page, for the contract's two fixtures (a weight beyond the goal = reached,
 * a weight short of it = "nog 4,1 kg tot 90,0 kg"). Every shot waits for its page's own tag (the goal line of Vandaag, the goal row of Gewicht).
 * Run with `./gradlew :mobile-ui:snapshots --tests '*WeightGoalSentenceSnapshot*'`; PNGs in ui/build/snapshots/weight-goal-sentence/<state>/.
 */
class WeightGoalSentenceSnapshotTest {
    private val fixtures = File(System.getProperty("gc.fixtures") ?: "../shared/src/commonTest/fixtures")
    private fun fx(name: String): String = File(fixtures, "$name.json").readText()

    private val vandaag = listOf(Variant("iphone-light", 393, 1100), Variant("iphone-dark", 393, 1100, dark = true), Variant("ax5-light", 393, 5600, ax5 = true))
    private val gewicht = listOf(Variant("iphone-light", 393, 1500), Variant("iphone-dark", 393, 1500, dark = true), Variant("ax5-light", 393, 5200, ax5 = true))

    private fun check(files: List<File>) = assertTrue(files.all { it.length() > 10_000 }, "every snapshot has content: ${files.map { "${it.parentFile.name}/${it.name}=${it.length()}" }}")

    private fun routes(weight: String) = mapOf("/api/weight" to fx(weight), "/api/coach/profile" to fx("plan-profile"), "/api/coach/note" to fx("adr27-coach-note-ready"))

    private fun today(state: String, weight: String) = check(
        Snapshots.render(
            "weight-goal-sentence/$state", "today", vandaag, status = "status", lang = "nl", week = "adr20-status-early-watch", routes = routes(weight), today = "2026-12-07",
            ready = { h -> h.stores.coach.profile.state.value is LoadState.Data && h.stores.plan.weight.state.value is LoadState.Data },
            onScreenTag = TodayTags.GOAL_LINE,
        ),
    )

    private fun page(state: String, weight: String) = check(Snapshots.render("weight-goal-sentence/$state", "weight", gewicht, routes = routes(weight), lang = "nl", today = "2026-12-07", onScreenTag = "weight.goal"))

    @Test
    fun `Vandaag with a weight beyond the goal`() = today("vandaag-reached", "adr48-weight-beyond-goal")

    @Test
    fun `Vandaag with a weight short of the goal`() = today("vandaag-to-goal", "adr48-weight-to-goal")

    @Test
    fun `Gewicht with a weight beyond the goal`() = page("gewicht-reached", "adr48-weight-beyond-goal")

    @Test
    fun `Gewicht with a weight short of the goal`() = page("gewicht-to-goal", "adr48-weight-to-goal")
}
