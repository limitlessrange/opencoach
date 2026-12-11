package dev.garmincoach.mobile.ui.snapshot

import dev.garmincoach.mobile.settings.TodayPrefs
import dev.garmincoach.mobile.state.LoadState
import java.io.File
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * ADR 0024 section 4.5 (D78): Vandaag in goal order (profile LOSE) and in day order (HOLD), the disclosure closed (default) and open, at the
 * fold, the whole page, dark and at AX5. Run with `./gradlew :mobile-ui:snapshots --tests '*TodayGoalSnapshot*'`; PNGs in
 * ui/build/snapshots/today-goal/<state>/. Synthetic data only (the stub fixtures of :shared).
 */
class TodayGoalSnapshotTest {
    private val fixtures = File(System.getProperty("gc.fixtures") ?: "../shared/src/commonTest/fixtures")
    private fun read(name: String) = File(fixtures, "$name.json").readText()

    private val fold = listOf(Variant("iphone-light", 393, 852), Variant("iphone-dark", 393, 852, dark = true))
    private val long = listOf(Variant("iphone-long-light", 393, 2600), Variant("iphone-long-dark", 393, 2600, dark = true))
    private val ax5 = listOf(Variant("iphone-long-ax5", 393, 5600, ax5 = true))

    private fun shoot(state: String, profile: String, open: Boolean, variants: List<Variant>): List<File> =
        Snapshots.render(
            "today-goal/$state", "today", variants, status = "status", lang = "nl", week = "adr20-status-early-watch",
            routes = mapOf("/api/coach/profile" to read(profile), "/api/coach/note" to read("adr27-coach-note-ready")),
            prefs = if (open) mapOf(TodayPrefs.MORE_OPEN to "true") else emptyMap(),
            ready = { h -> h.stores.coach.profile.state.value is LoadState.Data && h.stores.plan.weight.state.value is LoadState.Data },
        )

    private fun check(files: List<File>) = assertTrue(files.all { it.length() > 10_000 }, "every snapshot has content: ${files.map { "${it.parentFile.name}/${it.name}=${it.length()}" }}")

    @Test
    fun `goal order with the disclosure closed`() = check(shoot("goal-closed", "plan-profile", false, fold + long + ax5))

    @Test
    fun `goal order with the disclosure open`() = check(shoot("goal-open", "plan-profile", true, long + ax5))

    @Test
    fun `day order with the disclosure closed`() = check(shoot("day-closed", "plan-profile-hold", false, fold + long + ax5))

    @Test
    fun `day order with the disclosure open`() = check(shoot("day-open", "plan-profile-hold", true, long + ax5))
}
