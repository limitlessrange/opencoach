package dev.garmincoach.mobile.ui.snapshot

import dev.garmincoach.mobile.scan.BarcodeScanner
import dev.garmincoach.mobile.scan.CameraAccess
import dev.garmincoach.mobile.scan.ScanResult
import dev.garmincoach.mobile.state.AuthState
import java.io.File
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * ADR 0022 food.md section 14, the app's shot list: Vandaag's Eten row, the day page in every state, the add flow (the phone
 * sheet at 393 and the docked panel at 1180) on every pane and every error state, the scan button and the camera-denied state,
 * the entry editor with the delete question, Dagdoel in every source state and the pace setting. Light and dark. Synthetic
 * fixtures only (`food-*.json`, the ADR 0022 contract shapes). Run with `./gradlew :mobile-ui:snapshots --tests '*Food*'`;
 * PNGs in ui/build/snapshots/food/<state>/.
 */
class FoodSnapshotTest {
    private val phone = listOf(Variant("iphone-light", 393, 852), Variant("iphone-dark", 393, 852, dark = true))
    private val phoneLong = listOf(Variant("iphone-long-light", 393, 1750), Variant("iphone-long-dark", 393, 1750, dark = true))
    private val ipad = listOf(Variant("ipad-light", 1180, 1000), Variant("ipad-dark", 1180, 1000, dark = true))
    private val fold = listOf(Variant("iphone-light", 393, 852), Variant("iphone-long-light", 393, 2400), Variant("iphone-long-dark", 393, 2400, dark = true), Variant("ipad-light", 1180, 1100))

    private val fixtures = File(System.getProperty("gc.fixtures") ?: "../shared/src/commonTest/fixtures")
    private fun fx(name: String): String = File(fixtures, "$name.json").readText()

    private fun problem(status: Int, code: String) = """$status {"code":"$code"}"""

    private fun shoot(name: String, detail: String?, routes: Map<String, String> = emptyMap(), vs: List<Variant> = phoneLong + ipad, lang: String = "nl", tab: String = "today", scanner: BarcodeScanner? = null): List<File> =
        Snapshots.render("food/$name", tab, vs, detail = detail, lang = lang, routes = routes, scanner = scanner)

    private fun check(files: List<File>) = assertTrue(files.all { it.length() > 10_000 }, "every snapshot has content: ${files.map { "${it.name}=${it.length()}" }}")

    // ---- Vandaag: the Eten row (D54) ----

    @Test
    fun `Vandaag shows the Eten row in its four states and keeps the fold`() {
        check(shoot("row-day", null, vs = fold))
        check(shoot("row-empty", null, mapOf("/api/food" to fx("food-empty")), fold))
        check(shoot("row-over", null, mapOf("/api/food" to fx("food-over")), fold))
        check(shoot("row-target-none", null, mapOf("/api/food" to fx("food-target-none")), fold))
        check(shoot("row-error", null, mapOf("/api/food" to problem(500, "INTERNAL")), fold))
        check(shoot("row-en", null, vs = listOf(Variant("iphone-long-light", 393, 2400)), lang = "en"))
    }

    // ---- Eten, the day page ----

    @Test
    fun `the day page renders in each state`() {
        check(shoot("day", "food"))
        check(shoot("day-empty", "food", mapOf("/api/food" to fx("food-empty"))))
        check(shoot("day-garmin", "food", mapOf("/api/food" to fx("food-garmin"))))
        check(shoot("day-over", "food", mapOf("/api/food" to fx("food-over"))))
        check(shoot("day-past", "food:2026-11-30"))
        check(shoot("day-target-none", "food", mapOf("/api/food" to fx("food-target-none"), "/api/food/target/history" to fx("food-history-none"))))
        check(shoot("day-error", "food", mapOf("/api/food" to problem(500, "INTERNAL")), phone + ipad))
        check(shoot("day-en", "food", vs = listOf(Variant("iphone-long-light", 393, 1750), Variant("ipad-light", 1180, 1000)), lang = "en"))
    }

    // ---- the add flow: the phone sheet (393) ----

    @Test
    fun `the add sheet renders each pane`() {
        val sheet = phoneLong
        check(shoot("add-planned", "food-add::PLANNED", vs = sheet))
        check(shoot("add-search", "food-add::SEARCH", vs = sheet))
        check(shoot("add-search-results", "food-add::SEARCH:results", vs = sheet))
        check(shoot("add-search-short", "food-add::SEARCH:short", vs = sheet))
        check(shoot("add-amount", "food-add::SEARCH:amount", vs = sheet))
        check(shoot("add-amount-nokcal", "food-add::SEARCH:amount-nokcal", vs = sheet))
        check(shoot("add-recipe", "food-add::SEARCH:recipe", vs = sheet))
        check(shoot("add-describe", "food-add::DESCRIBE", vs = sheet))
        check(shoot("add-describe-filled", "food-add::DESCRIBE:describe", vs = sheet))
        check(shoot("add-describe-working", "food-add::DESCRIBE:working", mapOf("POST /api/food/estimate" to "HANG"), sheet))
        check(shoot("add-estimate-confirm", "food-add::DESCRIBE:confirm", vs = sheet))
        check(shoot("add-estimate-confirm-open", "food-add::DESCRIBE:confirm-open", vs = sheet))
        check(shoot("add-quick", "food-add::QUICK", vs = sheet))
        check(shoot("add-other-day", "food-add:2026-11-30:SEARCH", vs = sheet))
        check(shoot("add-en", "food-add::SEARCH:results", vs = listOf(Variant("iphone-long-light", 393, 1750)), lang = "en"))
    }

    @Test
    fun `the add sheet shows the errors of the search and of the estimate`() {
        val sheet = phoneLong
        check(shoot("add-rate-limit", "food-add::SEARCH:results", mapOf("/api/food/products" to problem(429, "FOOD_RATE_LIMIT")), sheet))
        check(shoot("add-not-found", "food-add::SEARCH:barcode", mapOf("/api/food/products/barcode/8710400000102" to problem(404, "PRODUCT_NOT_FOUND")), sheet))
        check(shoot("add-source-down", "food-add::SEARCH:results", mapOf("/api/food/products" to problem(502, "FOOD_SOURCE_UNAVAILABLE")), sheet))
        check(shoot("add-no-results", "food-add::SEARCH:results", mapOf("/api/food/products" to """{"products":[]}""", "/api/food/recipes" to """{"recipes":[]}"""), sheet))
        val off = mapOf("/api/coach/profile" to fx("plan-profile").replace("\"enabled\": true", "\"enabled\": false"), "POST /api/food/estimate" to problem(409, "COACH_DISABLED"))
        check(shoot("add-estimate-off", "food-add::DESCRIBE", off, sheet))
        check(shoot("add-estimate-unavailable", "food-add::DESCRIBE:estimate-submit", mapOf("POST /api/food/estimate" to problem(503, "COACH_UNAVAILABLE")), sheet))
        check(shoot("add-estimate-limit", "food-add::DESCRIBE:estimate-submit", mapOf("POST /api/food/estimate" to problem(429, "ESTIMATE_DAILY_LIMIT")), sheet))
        // ADR 0021 R39.4: the busy words in the same place as the failed ones.
        check(shoot("add-estimate-busy", "food-add::DESCRIBE:estimate-submit", mapOf("POST /api/food/estimate" to problem(503, "MODEL_BUSY")), sheet))
        check(shoot("add-estimate-failed","food-add::DESCRIBE:estimate-submit", mapOf("POST /api/food/estimate" to problem(502, "ESTIMATE_FAILED")), sheet))
    }

    @Test
    fun `the search pane shows the scan button and the camera denied state`() {
        class Fake(override val supported: Boolean, private val access: CameraAccess) : BarcodeScanner {
            override fun access() = access
            override fun scan(onResult: (ScanResult) -> Unit) = onResult(ScanResult.Cancelled)
            override fun openSettings() {}
        }
        check(shoot("add-scan", "food-add::SEARCH", vs = phone, scanner = Fake(true, CameraAccess.AUTHORIZED)))
        check(shoot("add-scan-denied", "food-add::SEARCH", vs = phone, scanner = Fake(true, CameraAccess.DENIED)))
    }

    // ---- the add flow docked (1180) ----

    @Test
    fun `the docked panel renders each pane`() {
        val wide = ipad
        check(shoot("docked-planned", "food::PLANNED", vs = wide))
        check(shoot("docked-search", "food::SEARCH", vs = wide))
        check(shoot("docked-search-results", "food::SEARCH:results", vs = wide))
        check(shoot("docked-amount", "food::SEARCH:amount", vs = wide))
        check(shoot("docked-describe", "food::DESCRIBE", vs = wide))
        check(shoot("docked-describe-working", "food::DESCRIBE:working", mapOf("POST /api/food/estimate" to "HANG"), wide))
        check(shoot("docked-estimate-confirm", "food::DESCRIBE:confirm-open", vs = wide))
        check(shoot("docked-quick", "food::QUICK", vs = wide))
        check(shoot("docked-rate-limit", "food::SEARCH:results", mapOf("/api/food/products" to problem(429, "FOOD_RATE_LIMIT")), wide))
        check(shoot("docked-not-found", "food::SEARCH:barcode", mapOf("/api/food/products/barcode/8710400000102" to problem(404, "PRODUCT_NOT_FOUND")), wide))
        check(shoot("docked-source-down", "food::SEARCH:results", mapOf("/api/food/products" to problem(502, "FOOD_SOURCE_UNAVAILABLE")), wide))
        check(shoot("docked-estimate-off", "food::DESCRIBE", mapOf("/api/coach/profile" to fx("plan-profile").replace("\"enabled\": true", "\"enabled\": false")), wide))
        check(shoot("docked-estimate-limit", "food::DESCRIBE:estimate-submit", mapOf("POST /api/food/estimate" to problem(429, "ESTIMATE_DAILY_LIMIT")), wide))
        check(shoot("docked-estimate-failed", "food::DESCRIBE:estimate-submit", mapOf("POST /api/food/estimate" to problem(502, "ESTIMATE_FAILED")), wide))
    }

    // ---- the entry editor ----

    @Test
    fun `the entry editor renders by source and with the delete question`() {
        check(shoot("edit-off", "food-edit:21", vs = phone))
        check(shoot("edit-estimate", "food-edit:25", vs = phone))
        check(shoot("edit-recipe", "food-edit:26", vs = phone))
        check(shoot("edit-delete", "food-edit:21!confirm", vs = phone))
    }

    // ---- Dagdoel ----

    @Test
    fun `Dagdoel renders in every source state`() {
        check(shoot("target-garmin", "food-target"))
        check(shoot("target-adaptive", "food-target", mapOf("/api/food" to fx("food-target-adaptive"), "/api/food/target/history" to fx("food-history-adaptive"))))
        check(shoot("target-none", "food-target", mapOf("/api/food" to fx("food-target-none"), "/api/food/target/history" to fx("food-history-none"))))
        check(shoot("target-floor", "food-target", mapOf("/api/food" to fx("food-floor"))))
        check(shoot("target-history-error", "food-target", mapOf("/api/food/target/history" to problem(500, "INTERNAL")), phone))
        check(shoot("target-error", "food-target", mapOf("/api/food" to problem(500, "INTERNAL")), phone))
        check(shoot("target-en", "food-target", vs = listOf(Variant("iphone-long-light", 393, 1750)), lang = "en"))
    }

    // ---- Settings > Coach: the pace ----

    @Test
    fun `Coach settings show the pace read and in the form`() {
        val vs = listOf(Variant("iphone-light", 393, 1500), Variant("iphone-dark", 393, 1500, dark = true), Variant("ipad-light", 820, 1500))
        check(Snapshots.render("food/settings-coach", "settings", vs, detail = "coach", auth = AuthState.Ready))
        check(Snapshots.render("food/settings-coach-form", "settings", vs, detail = "coach-edit", auth = AuthState.Ready))
        // An iPhone SE (320 pt): the pace segments wrap to two rows instead of breaking a word.
        check(Snapshots.render("food/settings-coach-form-se", "settings", listOf(Variant("se-light", 320, 1500)), detail = "coach-edit", auth = AuthState.Ready))
        check(shoot("add-search-se", "food-add::SEARCH", vs = listOf(Variant("se-light", 320, 900))))
    }
}
