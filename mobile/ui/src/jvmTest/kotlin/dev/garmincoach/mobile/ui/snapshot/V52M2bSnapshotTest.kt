package dev.garmincoach.mobile.ui.snapshot

import dev.garmincoach.mobile.ui.components.DOMAIN_BAND_TAG
import dev.garmincoach.mobile.ui.screens.today.TodayTags
import java.io.File
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * V5-2 task M2b: the empty Gewicht and Eten pages (domain band, one Primary, empty frame), the Presteren load chart (one x scale, "Per dag"
 * clear of the bars) and the segmented controls (the domain switcher on the iPad, wrapping at AX5). A snapshot only proves the state renders;
 * the decisions are pinned in `TodayV52Test`, `V52ControlsUiTest` and `V52EmptyPagesUiTest`. Synthetic fixtures only.
 * Run with `./gradlew :mobile-ui:snapshots --tests '*V52M2bSnapshot*'`; PNGs in ui/build/snapshots/v52m2b/<state>/.
 */
class V52M2bSnapshotTest {
    private val fixtures = File(System.getProperty("gc.fixtures") ?: "../shared/src/commonTest/fixtures")
    private fun fx(name: String): String = File(fixtures, "$name.json").readText()

    private val phone = listOf(
        Variant("iphone-light", 393, 852),
        Variant("iphone-dark", 393, 852, dark = true),
        Variant("iphone-ax5", 393, 2600, ax5 = true),
    )
    private val pad = listOf(Variant("ipad-light", 1180, 820), Variant("ipad-dark", 1180, 820, dark = true))

    private val status = "adr33-status-checkin-none"
    private val emptyWeight = """{"latestKg":null,"latestDate":null,"avg7Kg":null,"changePerWeekKg":null,"goalKg":null,"goalSource":null,"points":[],"canEnter":true}"""
    private val emptyDay =
        """{ "date": "2026-12-01", "target": null, "totals": { "kcal": 0, "proteinG": null, "carbsG": null, "fatG": null }, "remaining": null, "intakeSource": "NONE", "incomplete": false, "entries": [], "plannedMeals": [], "offAttribution": false }"""

    private fun check(files: List<File>) = assertTrue(files.all { it.length() > 10_000 }, "every snapshot has content: ${files.map { "${it.name}=${it.length()}" }}")

    @Test fun `empty Gewicht page`() = check(
        Snapshots.render(
            "v52m2b/weight-empty", "weight", phone, status = status, onScreenTag = DOMAIN_BAND_TAG,
            routes = mapOf("/api/functions" to fx("adr33-functions-none"), "/api/weight" to emptyWeight),
        ),
    )

    @Test fun `empty Eten page`() = check(
        Snapshots.render("v52m2b/food-empty", "today", phone, status = status, detail = "food", onScreenTag = DOMAIN_BAND_TAG, routes = mapOf("/api/food" to emptyDay)),
    )

    @Test fun `Presteren load chart`() = check(
        Snapshots.render("v52m2b/presteren", "today", listOf(Variant("iphone-long-light", 393, 1500), Variant("iphone-long-dark", 393, 1500, dark = true), Variant("iphone-long-ax5", 393, 4200, ax5 = true)), detail = "presteren", onScreenTag = TodayTags.LOAD_BARS),
    )

    @Test fun `domain switcher on the iPad`() = check(Snapshots.render("v52m2b/presteren-ipad", "today", pad, detail = "presteren"))
}
