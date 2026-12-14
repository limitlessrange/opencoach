package dev.garmincoach.mobile.ui.snapshot

import dev.garmincoach.mobile.ui.screens.food.plannedUnskipTag
import java.io.File
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * ADR 0022 F35: the Eten day at 12:00 with a skipped breakfast (the quiet "Niet gegeten" line with "Terugzetten"), a pending lunch (Gegeten
 * and the "Niet gegeten" link) and a skipped fixed snack. Synthetic fixture. Run with `./gradlew :mobile-ui:snapshots --tests '*FoodSkip*'`;
 * PNGs in ui/build/snapshots/food-skip/<state>/. The shot passes the skipped line's tag: a render of another page does not pass.
 */
class FoodSkipSnapshotTest {
    private val fixtures = File(System.getProperty("gc.fixtures") ?: "../shared/src/commonTest/fixtures")
    private fun fx(name: String): String = File(fixtures, "$name.json").readText()

    private val phone = listOf(Variant("iphone-light", 393, 1100), Variant("iphone-dark", 393, 1100, dark = true))
    private val ax5 = listOf(Variant("iphone-ax5-light", 393, 5200, ax5 = true))

    @Test
    fun `the day shows a skipped meal and a pending meal with the link`() {
        val routes = mapOf("/api/food" to fx("food-planned-skipped"))
        for ((name, vs) in listOf("day" to phone, "day-ax5" to ax5)) {
            val files = Snapshots.render("food-skip/$name", "today", vs, detail = "food", routes = routes, minute = 12 * 60, onScreenTag = plannedUnskipTag("p:40"))
            assertTrue(files.all { it.length() > 10_000 }, "every snapshot has content: ${files.map { "${it.name}=${it.length()}" }}")
        }
    }
}
