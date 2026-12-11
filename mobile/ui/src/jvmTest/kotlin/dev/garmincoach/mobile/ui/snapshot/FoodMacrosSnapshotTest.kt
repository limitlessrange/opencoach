package dev.garmincoach.mobile.ui.snapshot

import java.io.File
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * ADR 0022 F19 / design D74 (food-macros.md section 9): the macro line under each slot head, the named unknown-macros line (one item
 * missing only fat; four or more items), the recipe editor's preview, AX3 and AX5. PNGs in ui/build/snapshots/food-macros/<state>/.
 */
class FoodMacrosSnapshotTest {
    private val fixtures = File(System.getProperty("gc.fixtures") ?: "../shared/src/commonTest/fixtures")
    private fun fx(name: String): String = File(fixtures, "$name.json").readText()

    private fun shoot(name: String, detail: String, routes: Map<String, String> = emptyMap(), vs: List<Variant>) =
        Snapshots.render("food-macros/$name", "today", vs, detail = detail, routes = routes).also { files -> assertTrue(files.all { it.length() > 10_000 }) }

    private val quickNulls = "\"kcal\": 100, \"proteinG\": null, \"carbsG\": null, \"fatG\": null"
    private val onlyFat = fx("food-day").replace(quickNulls, "\"kcal\": 100, \"proteinG\": 3.0, \"carbsG\": 12.0, \"fatG\": null")
    private val many = fx("food-day")
        .replace("\"kcal\": 225, \"proteinG\": 8.0, \"carbsG\": 36.0, \"fatG\": 4.0", "\"kcal\": 225, \"proteinG\": null, \"carbsG\": 36.0, \"fatG\": 4.0")
        .replace("\"kcal\": 170, \"proteinG\": 7.2, \"carbsG\": 28.0, \"fatG\": 2.1", "\"kcal\": 170, \"proteinG\": 7.2, \"carbsG\": null, \"fatG\": 2.1")
        .replace("\"kcal\": 95, \"proteinG\": 1.6, \"carbsG\": 7.0, \"fatG\": 6.5", "\"kcal\": 95, \"proteinG\": 1.6, \"carbsG\": 7.0, \"fatG\": null")

    private val phone = listOf(Variant("iphone-long-light", 393, 1900), Variant("iphone-long-dark", 393, 1900, dark = true))

    @Test
    fun `the day with macros per meal in light and dark`() {
        shoot("day", "food", vs = phone + listOf(Variant("ipad-light", 1180, 1100)))
    }

    @Test
    fun `the day at AX3 and AX5 puts one macro part on each line`() {
        shoot("ax3-day", "food", vs = listOf(Variant("iphone-long-ax3", 393, 5200, ax3 = true)))
        shoot("ax5-day", "food", vs = listOf(Variant("iphone-long-ax5", 393, 7000, ax5 = true)))
    }

    @Test
    fun `the named unknown macros line for one item and for four or more`() {
        shoot("unknown-one", "food", mapOf("/api/food" to onlyFat), phone)
        shoot("unknown-many", "food", mapOf("/api/food" to many), phone)
    }

    @Test
    fun `the recipe editor shows the preview line`() {
        shoot("edit-recipe", "food-edit:26", vs = listOf(Variant("iphone-light", 393, 852), Variant("iphone-dark", 393, 852, dark = true), Variant("iphone-ax5", 393, 2000, ax5 = true)))
    }
}
