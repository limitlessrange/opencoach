package dev.garmincoach.mobile.ui.snapshot

import java.io.File
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * ADR 0022 F27 (B15) and F28 (B8), the app's shot list: the Eten day with alcohol (dinner footnote and day line), the editor of a beer
 * (the alcohol field), the own-product form (new and filled), "Eigen product toevoegen" under the results and on the not-found states,
 * own rows above the search results, and the fixed-meal editor with its items. Default size and AX5, light. Synthetic fixtures only
 * (`food-alcohol-day.json`, `own-*.json`). Run with `./gradlew :mobile-ui:snapshots --tests '*FoodOwnSnapshot*'`;
 * PNGs in ui/build/snapshots/food-own/<state>/.
 */
class FoodOwnSnapshotTest {
    private val fixtures = File(System.getProperty("gc.fixtures") ?: "../shared/src/commonTest/fixtures")
    private fun fx(name: String): String = File(fixtures, "$name.json").readText()

    private fun sizes(height: Int, axHeight: Int) = listOf(
        Variant("iphone-light", 393, height),
        Variant("iphone-ax5-light", 393, axHeight, ax5 = true),
    )

    private fun withDark(height: Int, axHeight: Int) = sizes(height, axHeight) + Variant("iphone-dark", 393, height, dark = true)

    private fun shoot(name: String, tab: String, detail: String?, routes: Map<String, String>, vs: List<Variant>, lang: String = "nl") {
        val files = Snapshots.render("food-own/$name", tab, vs, detail = detail, routes = routes, lang = lang)
        assertTrue(files.all { it.length() > 10_000 }, "every snapshot has content: ${files.map { "${it.name}=${it.length()}" }}")
    }

    @Test
    fun `the Eten day shows the alcohol of a beer in the dinner footnote and the day line`() {
        shoot("day-alcohol", "food", null, mapOf("/api/food" to fx("food-alcohol-day")), sizes(1100, 4200))
        shoot("day-alcohol-en", "food", null, mapOf("/api/food" to fx("food-alcohol-day")), sizes(1100, 4200).take(1), lang = "en")
    }

    private fun problem(status: Int, code: String) = "$status {\"code\":\"$code\"}"

    @Test
    fun `the Eten day shows an own entry with its note beside the beer`() {
        shoot("day-own", "food", null, mapOf("/api/food" to fx("food-own-day")), sizes(1100, 4200))
    }

    @Test
    fun `Zoeken lists own rows above the results and offers Eigen product toevoegen`() {
        shoot("search-own-rows", "food", "food-add::SEARCH:own-rows", emptyMap(), sizes(1500, 4200))
        shoot("search-own-rows-en", "food", "food-add::SEARCH:own-rows", emptyMap(), sizes(1500, 4200).take(1), lang = "en")
    }

    @Test
    fun `not found and no results offer Eigen product toevoegen`() {
        val none = mapOf("/api/food/products" to """{"products":[]}""", "/api/food/recipes" to """{"recipes":[]}""")
        shoot("none-own-verb", "food", "food-add::SEARCH:results", none, sizes(900, 3000))
        shoot("barcode-not-found-own-verb", "food", "food-add::SEARCH:barcode", mapOf("/api/food/products/barcode/8710400000102" to problem(404, "PRODUCT_NOT_FOUND")), sizes(900, 3000))
    }

    @Test
    fun `the scan not found state offers Eigen product toevoegen`() {
        class Fake : dev.garmincoach.mobile.scan.BarcodeScanner {
            override val supported = true
            override fun access() = dev.garmincoach.mobile.scan.CameraAccess.AUTHORIZED
            override fun scan(onResult: (dev.garmincoach.mobile.scan.ScanResult) -> Unit) = onResult(dev.garmincoach.mobile.scan.ScanResult.Code("8710400000999"))
            override fun openSettings() {}
        }
        val files = Snapshots.render(
            "food-own/scan-not-found", "food", sizes(900, 3000), detail = "food-add::SEARCH:scan", scanner = Fake(),
            routes = mapOf("/api/food/products/barcode/8710400000999" to problem(404, "PRODUCT_NOT_FOUND")),
        )
        assertTrue(files.all { it.length() > 10_000 }, "every snapshot has content")
    }

    @Test
    fun `the own product form renders new with a barcode filled and with errors`() {
        shoot("form-new", "food", "food-add::SEARCH:own-new", emptyMap(), withDark(1500, 5200))
        shoot("form-barcode", "food", "food-add::SEARCH:own-barcode", emptyMap(), sizes(1500, 5200).take(1))
        shoot("form-filled", "food", "food-add::SEARCH:own-filled", emptyMap(), sizes(1500, 5200))
        shoot("form-errors", "food", "food-add::SEARCH:own-error", emptyMap(), sizes(1500, 5200))
        shoot("form-edit", "food", "food-add::SEARCH:own-edit", emptyMap(), sizes(1500, 5200))
        shoot("form-new-en", "food", "food-add::SEARCH:own-new", emptyMap(), sizes(1500, 5200).take(1), lang = "en")
    }

    @Test
    fun `the amount step of an own product shows the saved line and the edit verb`() {
        shoot("amount-own", "food", "food-add::SEARCH:own-amount", emptyMap(), sizes(1100, 3600))
    }

    private val session = """{"authEnabled":true,"authenticated":true,"user":{"username":"demo","role":"ADMIN","mustChangePassword":false}}"""
    private val breakfastId = "6f1c2d3e-0000-4000-8000-000000000001"

    @Test
    fun `the fixed meal editor shows the items with amounts a total and remove`() {
        val files = Snapshots.render(
            "food-own/fixed-meal-items", "settings", withDark(1500, 6200), detail = "coach/fixed-meal:$breakfastId", auth = dev.garmincoach.mobile.state.AuthState.Ready, session = true,
            routes = mapOf("/api/auth/session" to session, "/api/coach/profile" to fx("fixed-meals-profile")),
        )
        assertTrue(files.all { it.length() > 10_000 }, "every snapshot has content")
        val en = Snapshots.render(
            "food-own/fixed-meal-items-en", "settings", sizes(1500, 6200).take(1), detail = "coach/fixed-meal:$breakfastId", lang = "en", auth = dev.garmincoach.mobile.state.AuthState.Ready, session = true,
            routes = mapOf("/api/auth/session" to session, "/api/coach/profile" to fx("fixed-meals-profile")),
        )
        assertTrue(en.all { it.length() > 10_000 }, "every snapshot has content")
    }

    @Test
    fun `the editor of a beer offers the alcohol field`() {
        shoot("edit-beer", "food", "food-edit:22", mapOf("/api/food" to fx("food-alcohol-day")), sizes(900, 3000))
    }
}
