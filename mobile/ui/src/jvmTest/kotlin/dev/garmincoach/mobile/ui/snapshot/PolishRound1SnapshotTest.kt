package dev.garmincoach.mobile.ui.snapshot

import dev.garmincoach.mobile.state.AuthState
import kotlin.test.Test
import kotlin.test.assertTrue

/** Polish round 1: the food day at AX5 (the entry value under the name, whole) and a Coach settings page that failed to load. PNGs in ui/build/snapshots/polish1/. */
class PolishRound1SnapshotTest {
    @Test
    fun `the food day at AX5 and the failed Coach settings page`() {
        val ax5 = Snapshots.render("polish1/food-ax5", "food", listOf(Variant("iphone-long-ax5", 393, 7000, ax5 = true)), detail = null)
        val failed = Snapshots.render(
            "polish1/coach-load-failed", "settings", listOf(Variant("iphone-light", 393, 900)),
            detail = "coach", auth = AuthState.Ready, routes = mapOf("/api/integrations" to "500 {}"),
        )
        assertTrue((ax5 + failed).all { it.length() > 10_000 })
    }
}
