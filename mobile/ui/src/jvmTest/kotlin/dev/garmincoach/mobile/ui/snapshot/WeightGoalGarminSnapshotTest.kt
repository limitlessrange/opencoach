package dev.garmincoach.mobile.ui.snapshot

import dev.garmincoach.mobile.state.AuthState
import java.io.File
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * ADR 0040 R4 and R5: Gewicht with the note "In Garmin staat nog 93,0 kg ..." under Streefgewicht, Gewicht with a Garmin-only goal row, and
 * Settings > Coach (read view and form) with the same note. Contract fixtures (`adr37-weight-charts-owner-sparse`: profile 90, Garmin 93; `-dense`:
 * Garmin's own 80). Every shot waits for the note's or the row's tag, so a page without it fails. Run with
 * `./gradlew :mobile-ui:snapshots --tests '*WeightGoalGarminSnapshot*'`; PNGs in ui/build/snapshots/weight-goal-garmin/<state>/.
 */
class WeightGoalGarminSnapshotTest {
    private val fixtures = File(System.getProperty("gc.fixtures") ?: "../shared/src/commonTest/fixtures")
    private fun fx(name: String): String = File(fixtures, "$name.json").readText()

    private val phone = Variant("iphone-light", 393, 1500)
    private val ax5 = Variant("ax5-light", 393, 5200, ax5 = true)
    private val dark = Variant("iphone-dark", 393, 1500, dark = true)
    private val all = listOf(phone, ax5, dark)
    private val settingsPhone = listOf(Variant("iphone-light", 393, 2400), Variant("iphone-dark", 393, 2400, dark = true))

    private fun shoot(name: String, tab: String, detail: String?, routes: Map<String, String>, tag: String, lang: String = "nl", vs: List<Variant> = all) {
        val files = Snapshots.render("weight-goal-garmin/$name", tab, vs, detail = detail, routes = routes, lang = lang, today = "2026-12-07", auth = if (tab == "settings") AuthState.Ready else null, onScreenTag = tag)
        assertTrue(files.all { it.length() > 10_000 }, "every snapshot has content: ${files.map { "${it.name}=${it.length()}" }}")
    }

    private val differing = mapOf("/api/weight" to fx("adr37-weight-charts-owner-sparse"), "/api/coach/profile" to fx("plan-profile"))

    @Test
    fun `Gewicht with the Garmin goal note under Streefgewicht`() {
        shoot("gewicht-note", "weight", null, differing, "weight.goalGarminDiffers")
        shoot("gewicht-note-en", "weight", null, differing, "weight.goalGarminDiffers", lang = "en", vs = listOf(phone))
    }

    @Test
    fun `Gewicht with a Garmin only goal row`() {
        shoot("gewicht-garmin-only", "weight", null, mapOf("/api/weight" to fx("adr37-weight-charts-dense"), "/api/coach/profile" to fx("plan-profile-unset")), "weight.goal")
    }

    @Test
    fun `Settings Coach with the Garmin goal note`() {
        shoot("settings-read", "settings", "coach", differing, "profile.weightGoalGarminDiffers", vs = settingsPhone)
        shoot("settings-form", "settings", "coach-edit", differing, "profile.weightGoalGarminDiffers", vs = listOf(settingsPhone[0]))
    }
}
