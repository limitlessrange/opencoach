package dev.opencoach.mobile.ui.snapshot

import java.io.File
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * ADR 0036 W3: Gewicht with the "Vet en spieren" block, from the ADR's contract fixtures (`adr36-weight-composition-*.json`, copied verbatim): the
 * owner-like GAIN_MIXED (direction LOSE), STEADY_FAT_UP (HOLD) and UNCLEAR, at phone and iPad width, standard and AX5. Every shot waits for the
 * block's root tag, so a page without it fails instead of passing. Run with `./gradlew :mobile-ui:snapshots --tests '*WeightCompositionSnapshot*'`;
 * PNGs in ui/build/snapshots/weight-composition/<state>/.
 */
class WeightCompositionSnapshotTest {
    private val fixtures = File(System.getProperty("gc.fixtures") ?: "../shared/src/commonTest/fixtures")
    private fun fx(name: String): String = File(fixtures, "$name.json").readText()

    private val phone = Variant("iphone-light", 393, 1500)
    private val ipad = Variant("ipad-light", 1180, 1100)
    private val ax5 = Variant("ax5-light", 393, 3600, ax5 = true)
    private val all = listOf(phone, ipad, ax5)

    private fun shoot(name: String, weight: String, profile: String, vs: List<Variant> = all, lang: String = "nl") {
        val routes = mapOf("/api/weight" to fx("adr36-weight-composition-$weight"), "/api/coach/profile" to fx(profile))
        val files = Snapshots.render("weight-composition/$name", "weight", vs, routes = routes, lang = lang, today = "2026-12-07", onScreenTag = "weight.composition")
        assertTrue(files.all { it.length() > 10_000 }, "every snapshot has content: ${files.map { "${it.name}=${it.length()}" }}")
    }

    /**
     * ADR 0037 W3: the three charts, from the ADR's contract fixtures (`adr37-weight-charts-*.json`): owner-sparse (UNCLEAR, points only, profile goal 90),
     * dense (lines for Vet and Spieren) and no-water (no Vocht chart), phone and iPad, standard and AX5. Every shot waits for the charts' root tag.
     * PNGs in ui/build/snapshots/weight-charts/<state>/.
     */
    @Test
    fun `Gewicht with the composition charts`() {
        val capped = fx("adr36-food-capped-coach-profile")
        fun chartShot(name: String, profile: String) {
            val routes = mapOf("/api/weight" to fx("adr37-weight-charts-$name"), "/api/coach/profile" to profile)
            val files = Snapshots.render("weight-charts/$name", "weight", all, routes = routes, lang = "nl", today = "2026-12-07", onScreenTag = "weight.composition.charts")
            assertTrue(files.all { it.length() > 10_000 }, "every snapshot has content: ${files.map { "${it.name}=${it.length()}" }}")
        }
        chartShot("owner-sparse", capped.replace("\"weightGoalKg\": 80.0", "\"weightGoalKg\": 90.0"))
        chartShot("dense", capped.replace("\"weightGoalKg\": 80.0", "\"weightGoalKg\": null"))
        chartShot("no-water", fx("plan-profile-hold"))
    }

    /**
     * ADR 0022 F24.10: how the longest no-trend sentence (SHORT) wraps on the Vandaag tile and on Gewicht. The reason is forced onto a fixture
     * with a goal and a composition block (the server says FEW for these weigh-ins). PNGs in ui/build/snapshots/weight-no-trend/.
     */
    @Test
    fun `no trend because the weigh-ins cover too short a period`() {
        val short = fx("adr37-weight-charts-owner-sparse").replace("\"noTrend\" : \"FEW\"", "\"noTrend\" : \"SHORT\"")
        assertTrue(short.contains("\"noTrend\" : \"SHORT\""), "the fixture's reason was replaced")
        val routes = mapOf("/api/weight" to short,"/api/coach/profile" to fx("adr36-food-capped-coach-profile"))
        val shots = Snapshots.render("weight-no-trend/today", "today", all, routes = routes, lang = "nl", today = "2026-12-07") +
            Snapshots.render("weight-no-trend/page", "weight", all, routes = routes, lang = "nl", today = "2026-12-07", onScreenTag = "weight.composition")
        assertTrue(shots.all { it.length() > 10_000 }, "every snapshot has content: ${shots.map { "${it.name}=${it.length()}" }}")
    }

    @Test
    fun `Gewicht with the composition block per verdict`() {
        // The LOSE profile of the web's `food-capped` scenario (`adr36-food-capped-coach-profile`, copied from tools/fixtures), so side-by-side shots match.
        shoot("gain-mixed", "gain-mixed", "adr36-food-capped-coach-profile")
        shoot("steady-fat-up", "steady-fat-up", "plan-profile-hold")
        shoot("unclear", "unclear", "adr36-food-capped-coach-profile")
        shoot("gain-mixed-en", "gain-mixed", "adr36-food-capped-coach-profile", listOf(phone), lang = "en")
        shoot("gain-mixed", "gain-mixed", "adr36-food-capped-coach-profile", listOf(phone.copy(name = "iphone-dark", dark = true)))
    }
}
