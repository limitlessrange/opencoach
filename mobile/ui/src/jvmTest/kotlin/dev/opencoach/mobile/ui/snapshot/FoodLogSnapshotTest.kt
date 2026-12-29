package dev.opencoach.mobile.ui.snapshot

import dev.opencoach.mobile.text.BurnedState
import dev.opencoach.mobile.ui.screens.food.EstimateTags
import dev.opencoach.mobile.ui.screens.today.BurnedSeed
import dev.opencoach.mobile.ui.screens.today.BurnedTags
import java.io.File
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * ADR 0022 F40 and ADR 0029 P7: Eten of yesterday with `LOW` and with `CONFIRMED`, a day with nothing written open in "Gegeten en
 * verbrand" with its door, and the confirm step after a failed lookup. Run with `./gradlew :mobile-ui:snapshots --tests '*FoodLogSnapshot*'`;
 * PNGs in ui/build/snapshots/food-log/<state>/.
 */
class FoodLogSnapshotTest {
    private val fixtures = File(System.getProperty("gc.fixtures") ?: "../shared/src/commonTest/fixtures")
    private fun fx(name: String): String = File(fixtures, "$name.json").readText()
    private val sizes = listOf(Variant("375-light", 375, 2000), Variant("320-ax5", 320, 9000, ax5 = true), Variant("ipad-light", 1180, 1300))

    private fun check(files: List<File>) = assertTrue(files.all { it.length() > 10_000 }, "every snapshot has content: ${files.map { "${it.name}=${it.length()}" }}")

    private fun day(status: String) = fx("food-past").replaceFirst("\"incomplete\": true", "\"incomplete\": false, \"logStatus\": \"$status\"")

    @Test
    fun `yesterday with a low and with a confirmed day`() {
        for (status in listOf("LOW", "CONFIRMED")) {
            val routes = mapOf("/api/food" to fx("food-day"), "/api/food?date=2026-11-30" to day(status))
            check(Snapshots.render("food-log/${status.lowercase()}", "food", sizes, detail = "food:2026-11-30", routes = routes, onScreenTag = BurnedTags.logButton("2026-11-30")))
        }
    }

    @Test
    fun `a day with nothing written opens with its door`() {
        BurnedSeed.start = BurnedState(week = "2026-11-30", open = setOf("2026-12-05"))
        try {
            val vs = listOf(Variant("375-light", 375, 1700), Variant("320-ax5", 320, 12500, ax5 = true), Variant("ipad-light", 1180, 1200))
            val routes = mapOf("/api/food/target/history" to fx("food-history-burned"))
            check(Snapshots.render("food-log/door", "weight", vs, routes = routes, today = "2026-12-09", onScreenTag = BurnedTags.toFood("2026-12-05")))
        } finally {
            BurnedSeed.start = BurnedState()
        }
    }

    @Test
    fun `the confirm step after a failed lookup`() {
        val answer = File(fixtures, "../../../../../docs/adr/0029-fixtures/estimate-lookup-failed.json").readText()
        val vs = listOf(Variant("375-light", 375, 1500), Variant("320-ax5", 320, 6000, ax5 = true))
        check(Snapshots.render("food-log/lookup-failed", "today", vs, detail = "food-add::DESCRIBE:confirm", routes = mapOf("POST /api/food/estimate" to answer), onScreenTag = EstimateTags.productLine(0)))
    }
}
