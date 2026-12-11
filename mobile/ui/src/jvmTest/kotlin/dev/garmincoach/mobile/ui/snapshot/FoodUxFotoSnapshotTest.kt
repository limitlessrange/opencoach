package dev.garmincoach.mobile.ui.snapshot

import java.io.File
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * ADR 0022 F17.1 and F17.4: the Eten day with the secondary "Foto" capsule beside "Eten toevoegen" (default size and AX5, where the two
 * stack; no button with the coach off) and the estimate confirm step with the dropped item named and its "zelf invullen" link.
 * Run with `./gradlew :mobile-ui:snapshots --tests '*FoodUxFoto*'`; PNGs in ui/build/snapshots/food-ux/<state>/.
 */
class FoodUxFotoSnapshotTest {
    private val phone = listOf(Variant("iphone-light", 393, 852), Variant("iphone-dark", 393, 852, dark = true))
    private val ax5 = listOf(Variant("iphone-ax5", 393, 2600, ax5 = true))
    private val fixtures = File(System.getProperty("gc.fixtures") ?: "../shared/src/commonTest/fixtures")
    private fun fx(name: String): String = File(fixtures, "$name.json").readText()

    private fun shoot(name: String, detail: String?, routes: Map<String, String> = emptyMap(), vs: List<Variant>, lang: String = "nl"): List<File> =
        Snapshots.render("food-ux/$name", "today", vs, detail = detail, lang = lang, routes = routes)

    private fun check(files: List<File>) = assertTrue(files.all { it.length() > 10_000 }, "every snapshot has content: ${files.map { "${it.name}=${it.length()}" }}")

    @Test
    fun `the Eten day shows the Foto button at default size and AX5`() {
        check(shoot("day-foto", "food", vs = phone + ax5))
        check(shoot("day-foto-en", "food", vs = phone.take(1) + ax5, lang = "en"))
        val off = mapOf("/api/coach/profile" to fx("plan-profile").replace("\"enabled\": true", "\"enabled\": false"))
        check(shoot("day-foto-coach-off", "food", off, phone.take(1)))
    }

    @Test
    fun `the confirm step names the dropped items`() {
        val one = fx("food-estimate")
        val many = one.replace("\"droppedNames\": [\"wijn\"]", "\"droppedNames\": [\"wijn\", \"bier\", \"chips\", \"nootjes\"]").replace("\"dropped\": 1", "\"dropped\": 4")
        val none = one.replace("\"droppedNames\": [\"wijn\"]", "\"droppedNames\": []")
        val sheet = listOf(Variant("iphone-long-light", 393, 1900))
        check(shoot("confirm-named-one", "food-add::DESCRIBE:confirm-open", vs = sheet + ax5.map { it.copy(height = 4200) }))
        check(shoot("confirm-named-many", "food-add::DESCRIBE:confirm-open", mapOf("POST /api/food/estimate" to many), sheet))
        // F17.6: one name and a remainder (dropped 3, one name): the named line, then the "2 onderdelen" line.
        check(shoot("confirm-named-rest", "food-add::DESCRIBE:confirm-open", mapOf("POST /api/food/estimate" to one.replace("\"dropped\": 1", "\"dropped\": 3")), sheet))
        // F17.6: Snel opened by "wijn zelf invullen" (with Annuleren), and the estimate back after Annuleren.
        check(shoot("own-open", "food-add::DESCRIBE:own-open", vs = sheet))
        check(shoot("own-back", "food-add::DESCRIBE:own-back", vs = sheet))
        check(shoot("confirm-named-none", "food-add::DESCRIBE:confirm-open", mapOf("POST /api/food/estimate" to none), sheet))
        check(shoot("confirm-named-one-en", "food-add::DESCRIBE:confirm-open", vs = sheet, lang = "en"))
    }
}
