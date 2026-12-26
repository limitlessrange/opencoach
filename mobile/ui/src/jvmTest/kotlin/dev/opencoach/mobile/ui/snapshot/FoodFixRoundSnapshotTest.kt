package dev.opencoach.mobile.ui.snapshot

import java.io.File
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * ADR 0022 F6 fix round: the states the design review found broken. Accessibility sizes (AX3), the docked panel with an inline editor
 * (one ink button), an Open Food Facts entry in servings whose product cannot be loaded, an invalid Garmin item in the open hidden group, the
 * narrow phones (320) and the iPad 13 portrait width. Run with `./gradlew :mobile-ui:snapshots --tests '*FoodFixRound*'`; PNGs in
 * ui/build/snapshots/food-fix/<state>/.
 */
class FoodFixRoundSnapshotTest {
    private val fixtures = File(System.getProperty("gc.fixtures") ?: "../shared/src/commonTest/fixtures")
    private fun fx(name: String): String = File(fixtures, "$name.json").readText()
    private fun problem(status: Int, code: String) = """$status {"code":"$code"}"""

    private val ax = listOf(Variant("iphone-long-ax3", 393, 4600, ax3 = true))
    private val widths = listOf(Variant("se-320", 320, 1700), Variant("iphone-393", 393, 1700), Variant("iphone-402", 402, 1700), Variant("ipad13-1032", 1032, 1376))

    private fun shoot(name: String, detail: String?, routes: Map<String, String> = emptyMap(), vs: List<Variant>, tab: String = "today") =
        Snapshots.render("food-fix/$name", tab, vs, detail = detail, routes = routes).also { files -> assertTrue(files.all { it.length() > 10_000 }) }

    private val servingDay = fx("food-day").replace(
        "\"name\": \"Griekse yoghurt 10%\", \"brand\": \"Huismerk\", \"amount\": 150, \"unit\": \"g\",",
        "\"name\": \"Griekse yoghurt 10%\", \"brand\": \"Huismerk\", \"amount\": 1, \"unit\": \"serving\",",
    )

    @Test
    fun `the accessibility size layouts do not squeeze or clip`() {
        shoot("ax-day", "food", vs = ax)
        shoot("ax-add-planned", "food-add::PLANNED", vs = ax)
        shoot("ax-add-quick", "food-add::QUICK", vs = ax)
        shoot("ax-target", "food-target", vs = ax)
        shoot("ax-garmin", "food!open", mapOf("/api/food" to fx("food-garmin")), ax)
    }

    @Test
    fun `the pace segments and the method switch never break a word at the phone widths`() {
        Snapshots.render("food-fix/pace-form", "settings", widths, detail = "coach-edit", auth = dev.opencoach.mobile.state.AuthState.Ready)
        // Design pass S5: from "Tempo aanpassen" (`coach-edit:pace`) the form opens scrolled to Afvaltempo (phone height, not long).
        Snapshots.render("food-fix/pace-form-focus", "settings", listOf(Variant("iphone-light", 393, 852), Variant("iphone-dark", 393, 852, dark = true)), detail = "coach-edit:pace", auth = dev.opencoach.mobile.state.AuthState.Ready)
        shoot("add-search-widths", "food-add::SEARCH", vs = widths)
        shoot("add-quick-widths", "food-add::QUICK", vs = widths)
    }

    @Test
    fun `the docked panel at the iPad 13 portrait width and with an inline editor open`() {
        // Under the Compose chrome the sidebar takes 220 pt, so 1260 gives the 1040 pt content area the native iPad 13 portrait (1032, no
        // sidebar) has; 1180 is the iPad landscape of the other shots.
        val wide = listOf(Variant("ipad13-1260", 1260, 1376), Variant("ipad-1180", 1180, 1100))
        shoot("docked-describe", "food::DESCRIBE", vs = wide)
        shoot("docked-editor-open", "food::QUICK:edit25", vs = wide)
        shoot("docked-editor-lookup-error", "food::SEARCH:edit27", mapOf("/api/food" to servingDay, "/api/food/products/barcode/8710400000035" to problem(502, "FOOD_SOURCE_UNAVAILABLE")), wide)
        shoot("docked-confirm", "food::DESCRIBE:confirm-open", vs = wide)
    }

    @Test
    fun `an invalid Garmin item sits in the open hidden group without a verb`() {
        shoot("garmin-invalid-open", "food!open", mapOf("/api/food" to fx("food-garmin")), listOf(Variant("iphone-long-light", 393, 1750), Variant("iphone-long-dark", 393, 1750, dark = true)))
    }

    /** The add sheet at AX5 (light and dark come from FoodSnapshotTest): the bar, the stacked method switch, the item rows. */
    @Test
    fun `the add sheet at AX5 in every method`() {
        val ax5 = listOf(Variant("iphone-ax5", 393, 3000, ax5 = true))
        shoot("ax5-add-planned", "food-add::PLANNED", vs = ax5)
        shoot("ax5-add-search", "food-add::SEARCH", vs = ax5 + Variant("se-320-ax5", 320, 3000, ax5 = true))
        Snapshots.render("food-fix/ax5-add-search-en", "today", ax5, detail = "food-add::SEARCH", lang = "en")
        shoot("ax5-add-search-results", "food-add::SEARCH:results", vs = ax5)
        shoot("ax5-add-describe", "food-add::DESCRIBE:describe", vs = ax5)
        shoot("ax5-add-confirm", "food-add::DESCRIBE:confirm-open", vs = listOf(Variant("iphone-ax5", 393, 4200, ax5 = true)))
        shoot("ax5-add-quick", "food-add::QUICK", vs = ax5)
    }

    @Test
    fun `the amount step and the slot picker`() {
        shoot("add-amount", "food-add::SEARCH:amount", vs = listOf(Variant("iphone-long-light", 393, 1500), Variant("se-320", 320, 1500)))
        shoot("add-confirm", "food-add::DESCRIBE:confirm-open", vs = listOf(Variant("iphone-long-light", 393, 1900)))
        shoot("target-none-few", "food-target", mapOf("/api/food" to fx("food-target-none"), "/api/food/target/history" to fx("food-history-none").replace("\"complete\": true", "\"complete\": false")), listOf(Variant("iphone-long-light", 393, 1500)))
    }
}
