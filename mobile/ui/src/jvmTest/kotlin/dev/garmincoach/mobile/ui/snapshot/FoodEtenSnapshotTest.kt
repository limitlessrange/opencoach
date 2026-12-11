package dev.garmincoach.mobile.ui.snapshot

import java.io.File
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * ADR 0022 F31 and F32 (D95, D96), the app's shots: the day page of the `usage-eten` shape (the fixed breakfast first in its slot, above
 * the logged coffee), the add flow opening on Beschrijven (`usage-eten-done`), and the entry editor with the coach link, after a fill and
 * after a failed estimate; at the default size and at AX5. Synthetic fixtures only. Run with `./gradlew :ui:snapshots --tests '*FoodEten*'`;
 * PNGs in ui/build/snapshots/food-eten/<state>/.
 */
class FoodEtenSnapshotTest {
    private val phone = listOf(Variant("iphone-light", 393, 1500), Variant("iphone-dark", 393, 1500, dark = true))
    private val ax5 = listOf(Variant("iphone-ax5-light", 393, 5200, ax5 = true))

    private val fixtures = File(System.getProperty("gc.fixtures") ?: "../shared/src/commonTest/fixtures")
    private fun fx(name: String): String = File(fixtures, "$name.json").readText()

    private val eten = mapOf("/api/food" to fx("food-usage-eten"), "POST /api/food/entries/41/estimate-macros" to fx("adr22-macro-estimate"))
    private val done = mapOf("/api/food" to fx("food-usage-eten-done"))

    private fun shoot(name: String, detail: String?, routes: Map<String, String>, vs: List<Variant>, lang: String = "nl"): List<File> =
        Snapshots.render("food-eten/$name", "today", vs, detail = detail, lang = lang, routes = routes)

    private fun check(files: List<File>) = assertTrue(files.all { it.length() > 10_000 }, "every snapshot has content: ${files.map { "${it.name}=${it.length()}" }}")

    @Test
    fun `the day page puts the fixed meal first in its slot`() {
        check(shoot("day", "food", eten, phone + ax5))
        check(shoot("day-en", "food", eten, listOf(Variant("iphone-light", 393, 1500)), lang = "en"))
    }

    @Test
    fun `the add flow opens on Beschrijven when the fixed meal is logged`() {
        check(shoot("add-default", "food-add::", done, phone + ax5))
    }

    @Test
    fun `the add flow opens on Gepland while the fixed meal waits`() {
        check(shoot("add-planned-default", "food-add::", eten, phone))
    }

    @Test
    fun `the editor shows the coach link and after a fill the filled fields and the line`() {
        check(shoot("edit-link", "food-edit:41", eten, phone + ax5))
        check(shoot("edit-filled", "food-edit:41!fill", eten, phone + ax5))
        check(shoot("edit-filled-en", "food-edit:41!fill", eten, listOf(Variant("iphone-light", 393, 1500)), lang = "en"))
        check(shoot("edit-estimate-filled", "food-edit:42!fill", eten + ("POST /api/food/entries/42/estimate-macros" to fx("adr22-macro-estimate")), phone))
    }

    @Test
    fun `the editor says the coach could not estimate and keeps the link`() {
        check(shoot("edit-failed", "food-edit:41!fill", eten + ("POST /api/food/entries/41/estimate-macros" to """502 {"code":"ESTIMATE_FAILED"}"""), phone + ax5))
        check(shoot("edit-refused", "food-edit:41!fill", eten + ("POST /api/food/entries/41/estimate-macros" to """422 {"code":"MACROS_NOT_ESTIMATED"}"""), phone))
    }
}
