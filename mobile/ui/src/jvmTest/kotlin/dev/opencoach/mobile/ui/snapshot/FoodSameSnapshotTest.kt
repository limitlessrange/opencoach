package dev.opencoach.mobile.ui.snapshot

import dev.opencoach.mobile.api.MealSlot
import dev.opencoach.mobile.state.AddedLine
import dev.opencoach.mobile.state.LoadState
import dev.opencoach.mobile.ui.AppHost
import java.io.File
import java.util.Collections
import java.util.IdentityHashMap
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * D75 (docs/design/v4/food-same.md section 10), the app's shot list: the Eten day at 07:40 with an empty Ontbijt and a copyable yesterday
 * (iPhone light and dark, iPad light), the same after the copy (result line and undo), AX5 of the copy row, the Zoeken pane with the meal
 * picker and the "+" rows (light and dark), after a "+", and on another day with no meal picked. Synthetic fixtures only. Run with
 * `./gradlew :mobile-ui:snapshots --tests '*FoodSame*'`; PNGs in ui/build/snapshots/food-same/<state>/.
 */
class FoodSameSnapshotTest {
    private val fixtures = File(System.getProperty("gc.fixtures") ?: "../shared/src/commonTest/fixtures")
    private fun fx(name: String): String = File(fixtures, "$name.json").readText()

    private val breakfast = 7 * 60 + 40
    private val phone = listOf(Variant("iphone-light", 393, 1100), Variant("iphone-dark", 393, 1100, dark = true))
    private val phoneAndPad = phone + Variant("ipad-light", 1180, 1000)
    private val ax5 = listOf(Variant("iphone-ax5-light", 393, 5200, ax5 = true), Variant("iphone-ax5-dark", 393, 5200, dark = true, ax5 = true))

    private fun routes(today: String = "food-empty") = mapOf(
        "/api/food" to fx(today),
        "/api/food?date=2026-11-30" to fx("food-same-yesterday"),
        "POST /api/food/entries" to """201 {"id":99,"slot":"BREAKFAST","source":"QUICK","name":"x","amount":1,"unit":"serving","kcal":1}""",
    )

    private fun shoot(name: String, detail: String?, routes: Map<String, String>, vs: List<Variant>, ready: ((AppHost) -> Boolean)? = null) =
        Snapshots.render("food-same/$name", "today", vs, detail = detail, routes = routes, minute = breakfast, ready = ready)
            .also { files -> assertTrue(files.all { it.length() > 10_000 }, "every snapshot has content: ${files.map { "${it.name}=${it.length()}" }}") }

    private fun fired() = Collections.newSetFromMap(IdentityHashMap<AppHost, Boolean>())

    @Test
    fun `the day shows the copy row in an empty breakfast`() {
        shoot("day", "food", routes(), phoneAndPad)
        shoot("day-ax5", "food", routes(), ax5)
    }

    @Test
    fun `the day after the copy shows the result line and the undo`() {
        val fired = fired()
        val ready: (AppHost) -> Boolean = { h ->
            val food = h.stores.food
            val loaded = food.day.state.value is LoadState.Data
            if (loaded && fired.add(h)) food.added(AddedLine("Griekse yoghurt 10% en Granola", MealSlot.BREAKFAST, date = null), listOf(902L, 903L))
            loaded && h in fired && food.undo.value != null
        }
        shoot("day-copied", "food", routes("food-same-after"), phoneAndPad, ready)
        shoot("day-copied-ax5", "food", routes("food-same-after"), ax5, ready)
    }

    @Test
    fun `the Zoeken pane shows the meal menu and the plus rows`() {
        shoot("pane", "food-add::SEARCH", routes("food-over"), phone)
        shoot("pane-ax5", "food-add::SEARCH", routes("food-over"), ax5)
    }

    @Test
    fun `the Zoeken pane with a meal nobody logged leads with the label Andere maaltijden`() {
        val picked = fired()
        val ready: (AppHost) -> Boolean = { h ->
            val add = h.stores.foodAdd
            if ((add.recent.state.value as? LoadState.Data) != null && add.recentSlot.value != null && picked.add(h)) add.pickRecentSlot(MealSlot.DINNER)
            h in picked && add.recentSlot.value == MealSlot.DINNER
        }
        // The synthetic recent answer with every Avondeten dropped from the meals: group A is empty.
        val noDinner = routes("food-over") + ("/api/food/recent" to fx("food-recent").replace("\"DINNER\"", "\"SNACK\""))
        shoot("pane-dinner-empty-a", "food-add::SEARCH", noDinner, phone, ready)
    }

    @Test
    fun `the Zoeken pane with Avondeten picked shows the dinner items the label and the rest`() {
        val picked = fired()
        val ready: (AppHost) -> Boolean = { h ->
            val add = h.stores.foodAdd
            if ((add.recent.state.value as? LoadState.Data) != null && add.recentSlot.value != null && picked.add(h)) add.pickRecentSlot(MealSlot.DINNER)
            h in picked && add.recentSlot.value == MealSlot.DINNER
        }
        shoot("pane-dinner", "food-add::SEARCH", routes("food-over"), phone, ready)
        shoot("pane-dinner-ax5", "food-add::SEARCH", routes("food-over"), ax5, ready)
    }

    @Test
    fun `the Zoeken pane after a plus shows the result line with the undo and on another day no meal is picked`() {
        val fired = fired()
        val ready: (AppHost) -> Boolean = { h ->
            val add = h.stores.foodAdd
            val items = (add.recent.state.value as? LoadState.Data)?.value?.items
            if (items != null && add.recentSlot.value != null && fired.add(h)) add.addRecent(0, items.first())
            h in fired && add.result.value != null && h.stores.food.undo.value != null
        }
        shoot("pane-added", "food-add::SEARCH", routes("food-over"), phone, ready)
        // After the undo of that plus the pane says what was removed (food.deleted), like the web.
        val added = fired()
        val undone = fired()
        val readyUndone: (AppHost) -> Boolean = { h ->
            val add = h.stores.foodAdd
            val items = (add.recent.state.value as? LoadState.Data)?.value?.items
            if (items != null && add.recentSlot.value != null && added.add(h)) add.addRecent(0, items.first())
            if (h in added && h.stores.food.undo.value != null && undone.add(h)) add.undoResult()
            h in undone && add.result.value == null && h.stores.food.deleted.value != null
        }
        shoot("pane-undone", "food-add::SEARCH", routes("food-over") + ("DELETE /api/food/entries/99" to "204 "), phone, readyUndone)
        shoot("pane-other-day","food-add:2026-11-30:SEARCH", routes("food-over"), phone)
    }
}
