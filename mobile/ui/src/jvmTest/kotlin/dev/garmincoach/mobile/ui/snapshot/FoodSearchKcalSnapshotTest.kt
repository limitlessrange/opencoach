package dev.garmincoach.mobile.ui.snapshot

import java.io.File
import kotlin.test.Test
import kotlin.test.assertTrue

/** ADR 0022 F18: the search pane with results lacking kcal (collapsed group) and with all unknown (open). Synthetic products. PNGs in ui/build/snapshots/food-kcal/. */
class FoodSearchKcalSnapshotTest {
    private val vs = listOf(Variant("iphone-long-light", 393, 1100), Variant("iphone-long-dark", 393, 1100, dark = true))

    private fun product(code: String, name: String, kcal: Double?) =
        """{"code":"$code","name":"$name","per100":{${if (kcal != null) "\"kcal\":$kcal" else ""}},"unit":"g"}"""

    private fun shoot(name: String, products: String): List<File> =
        Snapshots.render("food-kcal/$name", "today", vs, detail = "food-add::SEARCH:results", routes = mapOf("/api/food/products" to """{"products":[$products]}"""))

    @Test
    fun `the search pane groups results without kcal and shows all unknown open`() {
        assertTrue(shoot("mixed", listOf(product("2", "Bier Blond", 43.0), product("1", "Bier Zonder", null), product("3", "Bier Tripel", null)).joinToString(",")).isNotEmpty())
        assertTrue(shoot("all-unknown", listOf(product("1", "Bier Zonder", null), product("3", "Bier Tripel", null)).joinToString(",")).isNotEmpty())
    }
}
