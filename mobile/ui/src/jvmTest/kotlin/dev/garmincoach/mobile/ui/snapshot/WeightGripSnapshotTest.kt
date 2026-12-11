package dev.garmincoach.mobile.ui.snapshot

import java.io.File
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * ADR 0022 F24: Dagdoel's "Zo leert het" with the grip line (NOISY, SPARSE; OK for contrast). Synthetic fixtures
 * (`food-target-noisy.json`, `food-target-sparse.json`, `food-target-adaptive.json`). Run with
 * `./gradlew :mobile-ui:snapshots --tests '*WeightGripSnapshot*'`; PNGs in ui/build/snapshots/grip/<state>/.
 */
class WeightGripSnapshotTest {
    private val fixtures = File(System.getProperty("gc.fixtures") ?: "../shared/src/commonTest/fixtures")
    private fun fx(name: String): String = File(fixtures, "$name.json").readText()

    private val page = listOf(Variant("iphone-light", 393, 1500), Variant("iphone-dark", 393, 1500, dark = true))

    private fun shoot(name: String, food: String, vs: List<Variant> = page, lang: String = "nl") {
        val files = Snapshots.render("grip/$name", "today", vs, detail = "food-target", routes = mapOf("/api/food" to fx(food)), lang = lang)
        assertTrue(files.all { it.length() > 10_000 }, "every snapshot has content: ${files.map { "${it.name}=${it.length()}" }}")
    }

    @Test
    fun `Dagdoel with the grip line per state`() {
        shoot("target-noisy", "food-target-noisy")
        shoot("target-sparse", "food-target-sparse", page.take(1))
        shoot("target-kept", "food-target-kept")
        shoot("target-kept-en", "food-target-kept", page.take(1), lang = "en")
        shoot("target-ok","food-target-adaptive", page.take(1))
        shoot("target-noisy-en", "food-target-noisy", page.take(1), lang = "en")
    }
}
