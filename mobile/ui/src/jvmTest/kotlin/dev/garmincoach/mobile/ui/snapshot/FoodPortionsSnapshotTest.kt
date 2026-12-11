package dev.garmincoach.mobile.ui.snapshot

import java.io.File
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * ADR 0030 natural portions, light, dark and AX5: the estimate confirm with portion rows (the second item open in "Aanpassen" with the
 * portion picker and the size), the entry editor with its count, a product that carries a portion, the day rows and the recent list
 * ("4 plakjes"). Synthetic fixtures only (`food-*portion*.json`, the ADR 0030 contract shapes). Run with
 * `./gradlew :mobile-ui:snapshots --tests '*FoodPortions*'`; PNGs in ui/build/snapshots/food-portions/<state>/.
 */
class FoodPortionsSnapshotTest {
    private val phone = listOf(Variant("iphone-long-light", 393, 2100), Variant("iphone-long-dark", 393, 2100, dark = true))
    private val ax5 = listOf(Variant("iphone-ax5", 393, 5200, ax5 = true))
    private val fixtures = File(System.getProperty("gc.fixtures") ?: "../shared/src/commonTest/fixtures")
    private fun fx(name: String): String = File(fixtures, "$name.json").readText()

    private fun shoot(name: String, detail: String, routes: Map<String, String> = emptyMap(), vs: List<Variant>, lang: String = "nl") {
        val files = Snapshots.render("food-portions/$name", "today", vs, detail = detail, routes = routes, lang = lang)
        assertTrue(files.all { it.length() > 10_000 }, "every snapshot has content: ${files.map { "${it.name}=${it.length()}" }}")
    }

    private val estimate = mapOf("POST /api/food/estimate" to fx("food-estimate-portions"))
    private val day = mapOf("/api/food" to fx("food-day-portions"))
    private val product = mapOf("/api/food/products/barcode/8710400000035" to fx("food-barcode-portion"))

    @Test
    fun `the estimate confirm shows a count with minus and plus on every portion row`() {
        shoot("estimate-confirm", "food-add::DESCRIBE:confirm", estimate, phone)
        shoot("estimate-confirm", "food-add::DESCRIBE:confirm", estimate, ax5.map { it.copy(name = "iphone-ax5") })
    }

    @Test
    fun `the estimate confirm with a portion item open in Aanpassen`() {
        shoot("estimate-open", "food-add::DESCRIBE:confirm-open", estimate, phone)
        shoot("estimate-open", "food-add::DESCRIBE:confirm-open", estimate, ax5)
        shoot("estimate-open-en", "food-add::DESCRIBE:confirm-open", estimate, phone.take(1), lang = "en")
    }

    @Test
    fun `the entry editor shows the count of an entry with a portion`() {
        shoot("edit-estimate-count", "food-edit:61", day, phone.map { it.copy(height = 1100) })
        shoot("edit-estimate-count", "food-edit:61", day, ax5.map { it.copy(height = 3200) })
        shoot("edit-off-count", "food-edit:62", day, phone.map { it.copy(height = 1100) })
    }

    @Test
    fun `a product with a portion is added by count with a switch to grams`() {
        shoot("product-count", "food-add::SEARCH:amount", product, phone.map { it.copy(height = 1500) })
        shoot("product-count", "food-add::SEARCH:amount", product, ax5.map { it.copy(height = 4200) })
    }

    @Test
    fun `the day rows and the recent list read 4 plakjes`() {
        shoot("day", "food", day, phone)
        shoot("day", "food", day, ax5)
        shoot("recent", "food-add::SEARCH", mapOf("/api/food/recent" to fx("food-recent-portions")), phone.map { it.copy(height = 1400) })
    }

    @Test
    fun `the search results keep a long item name readable at AX5`() {
        shoot("search-results", "food-add::SEARCH:results", emptyMap(), ax5.map { it.copy(height = 5200) })
    }
}
