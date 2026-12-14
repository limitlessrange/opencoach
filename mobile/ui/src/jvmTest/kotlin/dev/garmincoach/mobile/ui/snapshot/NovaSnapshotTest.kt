package dev.garmincoach.mobile.ui.snapshot

import dev.garmincoach.mobile.ui.screens.food.NOVA_DAY
import java.io.File
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * ADR 0042 section 8, the shot list of the day view (A1a): the Eten day section in NONE, PARTIAL and FULL (with the explain disclosure closed and
 * open) and the day list with an OFF, an ESTIMATE and a USER chip (the partial fixture). A snapshot only proves the state renders; the decisions
 * are [dev.garmincoach.mobile.NovaTest] and [dev.garmincoach.mobile.ui.NovaUiTest]. Run with
 * `./gradlew :mobile-ui:snapshots --tests '*NovaSnapshot*'`; PNGs in ui/build/snapshots/nova/<state>/.
 */
class NovaSnapshotTest {
    private val phone = listOf(Variant("iphone-long-light", 393, 4200), Variant("iphone-long-dark", 393, 4200, dark = true))
    private val pad = Variant("ipad-light", 1180, 2600)
    private val ax5 = Variant("iphone-ax5", 393, 16000, ax5 = true)
    private val fixtures = File(System.getProperty("gc.fixtures") ?: "../shared/src/commonTest/fixtures")
    private fun fx(name: String): String = File(fixtures, "$name.json").readText()

    private fun check(files: List<File>) = assertTrue(files.all { it.length() > 10_000 }, "every snapshot has content: ${files.map { "${it.name}=${it.length()}" }}")

    private fun day(name: String, fixture: String, vs: List<Variant>, lang: String = "nl", detail: String = "food") = check(
        Snapshots.render(
            "nova/$name", "today", vs, detail = detail, lang = lang, today = "2026-12-13",
            routes = mapOf("/api/food" to fx(fixture)), onScreenTag = NOVA_DAY,
        ),
    )

    @Test
    fun `the Eten day section when no item knows its group`() {
        day("day-none", "adr42-food-day-none-known", phone + pad)
        day("day-none-ax5", "adr42-food-day-none-known", listOf(ax5))
    }

    @Test
    fun `the Eten day section when some items know their group with chips in the day list`() {
        day("day-partial", "adr42-food-day-partial", phone + pad)
        day("day-partial-en", "adr42-food-day-partial", phone.take(1), lang = "en")
        day("day-partial-ax5", "adr42-food-day-partial", listOf(ax5))
        day("day-partial-open", "adr42-food-day-partial", phone.take(1), detail = "food!nova")
    }

    @Test
    fun `the Eten day section when every item knows its group`() {
        day("day-full", "adr42-food-day-full", phone + pad)
        day("day-full-ax5", "adr42-food-day-full", listOf(ax5))
    }
}
