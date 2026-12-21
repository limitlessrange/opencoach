package dev.opencoach.mobile.ui.snapshot

import dev.opencoach.mobile.api.MealSlot
import dev.opencoach.mobile.state.LoadState
import dev.opencoach.mobile.state.MealFrom
import dev.opencoach.mobile.state.MealPage
import dev.opencoach.mobile.text.known
import dev.opencoach.mobile.ui.AppHost
import dev.opencoach.mobile.ui.screens.food.MealChangeTags
import dev.opencoach.mobile.ui.screens.food.MealLogTags
import dev.opencoach.mobile.ui.screens.food.MealTags
import java.io.File
import java.util.Collections
import java.util.IdentityHashMap
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * D97 section 9, the app's shot list of "Mijn maaltijden": the day row with both verbs, the save form and its replace question, the root with the door,
 * the list (and a filter that finds nothing), the log step at 1,5 portions, the change page; iPhone light and dark, the AX5 of the day row, the save form,
 * the list, the log step and the change page, and the iPad landscape with the save form beside the list. Contract fixtures only.
 * Run with `./gradlew :mobile-ui:snapshots --tests '*SavedMealsSnapshot*'`; PNGs in ui/build/snapshots/saved-meals/<state>/.
 */
class SavedMealsSnapshotTest {
    private val fixtures = File(System.getProperty("gc.fixtures") ?: "../shared/src/commonTest/fixtures")
    private fun fx(name: String): String = File(fixtures, "$name.json").readText()

    private val breakfast = 7 * 60 + 40
    private val phone = listOf(Variant("iphone-light", 393, 1500), Variant("iphone-dark", 393, 1500, dark = true))
    private val ax5 = listOf(Variant("iphone-ax5-light", 393, 6500, ax5 = true))
    private val pad = listOf(Variant("ipad-landscape-light", 1180, 1100))

    private fun routes(taken: Boolean = false) = mapOf(
        "/api/food" to fx("saved-meals-day"),
        "/api/food/meals" to fx("saved-meals-list"),
        "POST /api/food/meals" to (if (taken) "409 {\"code\":\"SAVED_MEAL_NAME_TAKEN\"}" else "201 " + fx("saved-meals-save-201")),
        "/api/coach/profile" to fx("plan-profile").replace("\"enabled\": true", "\"enabled\": false"),
    )

    private fun fired() = Collections.newSetFromMap(IdentityHashMap<AppHost, Boolean>())

    private fun AppHost.ready() = stores.food.day.state.value is LoadState.Data && stores.food.meals.state.value.known != null

    private fun shoot(name: String, detail: String, vs: List<Variant>, routes: Map<String, String> = routes(), onScreenTag: String? = null, ready: (AppHost) -> Boolean) =
        Snapshots.render("saved-meals/$name", "today", vs, detail = detail, routes = routes, minute = breakfast, ready = ready, onScreenTag = onScreenTag)
            .also { files -> assertTrue(files.all { it.length() > 10_000 }, "every snapshot has content: ${files.map { "${it.name}=${it.length()}" }}") }

    @Test
    fun `the day row offers the verbs on one row`() {
        shoot("day-verbs", "food", phone) { it.ready() }
        shoot("day-verbs-ax5", "food", ax5) { it.ready() }
    }

    @Test
    fun `the save form opens in place of the verbs`() {
        val opened = fired()
        val ready: (AppHost) -> Boolean = { h ->
            if (h.ready() && opened.add(h)) { h.stores.food.meals.openSave(MealSlot.BREAKFAST); h.stores.food.meals.saveForm.value?.toggle(33) }
            h in opened && h.stores.food.meals.saveForm.value != null
        }
        shoot("save-form", "food", phone, ready = ready)
        shoot("save-form-ax5", "food", ax5, ready = ready)
    }

    @Test
    fun `a taken name shows the replace question under the name`() {
        val opened = fired()
        val ready: (AppHost) -> Boolean = { h ->
            if (h.ready() && opened.add(h)) {
                h.stores.food.meals.openSave(MealSlot.BREAKFAST)
                h.stores.food.meals.saveForm.value?.let { it.setName("Havermout met banaan"); it.save {} }
            }
            h in opened && h.stores.food.meals.saveForm.value?.state?.value?.asked != null
        }
        shoot("save-replace", "food", phone, routes(taken = true), ready = ready)
    }

    @Test
    fun `the root shows the door above the methods`() {
        shoot("door", "food-add::SEARCH", phone) { it.stores.foodAdd.meals.door.value.let { d -> d is dev.opencoach.mobile.text.DoorView.Count } }
    }

    @Test
    fun `the list shows every meal with its plus and the filter`() {
        val opened = fired()
        val ready: (AppHost) -> Boolean = { h ->
            if (h.ready() && opened.add(h)) h.stores.foodAdd.meals.openList()
            h in opened && h.stores.foodAdd.meals.page.value == MealPage.Browse
        }
        shoot("list", "food-add::SEARCH", phone, onScreenTag = MealTags.LIST, ready = ready)
        shoot("list-ax5", "food-add::SEARCH", ax5, onScreenTag = MealTags.LIST, ready = ready)
        val none = fired()
        shoot("list-nomatch", "food-add::SEARCH", phone, onScreenTag = MealTags.LIST) { h ->
            if (h.ready() && none.add(h)) { h.stores.foodAdd.meals.openList(); h.stores.foodAdd.meals.setFilter("zzzz") }
            h in none && h.stores.foodAdd.meals.filter.value == "zzzz" && h.stores.foodAdd.meals.page.value == MealPage.Browse
        }
    }

    @Test
    fun `the log step shows one and a half portions and the items`() {
        val opened = fired()
        val ready: (AppHost) -> Boolean = { h ->
            if (h.ready() && opened.add(h)) { h.stores.foodAdd.meals.openList(); h.stores.foodAdd.meals.openMeal(1, MealFrom.LIST); (h.stores.foodAdd.meals.page.value as? MealPage.Detail)?.form?.setPortions("1,5") }
            h in opened && (h.stores.foodAdd.meals.page.value as? MealPage.Detail)?.form?.state?.value?.portions == "1,5"
        }
        shoot("log", "food-add::SEARCH", phone, onScreenTag = MealLogTags.STEP, ready = ready)
        shoot("log-ax5", "food-add::SEARCH", ax5, onScreenTag = MealLogTags.STEP, ready = ready)
    }

    @Test
    fun `the change page shows the name the sizes and the delete verb`() {
        val opened = fired()
        val ready: (AppHost) -> Boolean = { h ->
            if (h.ready() && opened.add(h)) { h.stores.foodAdd.meals.openList(); h.stores.foodAdd.meals.openMeal(1, MealFrom.LIST); h.stores.foodAdd.meals.openChange() }
            h in opened && h.stores.foodAdd.meals.page.value is MealPage.Change
        }
        shoot("change", "food-add::SEARCH", phone, onScreenTag = MealChangeTags.PAGE, ready = ready)
        shoot("change-ax5", "food-add::SEARCH", ax5, onScreenTag = MealChangeTags.PAGE, ready = ready)
    }

    @Test
    fun `the iPad shows the save form beside the list`() {
        val opened = fired()
        shoot("ipad", "food", pad) { h ->
            if (h.ready() && opened.add(h)) { h.stores.foodAdd.meals.openList(); h.stores.food.meals.openSave(MealSlot.BREAKFAST) }
            h in opened && h.stores.food.meals.saveForm.value != null && h.stores.foodAdd.meals.page.value == MealPage.Browse
        }
    }

    @Test
    fun `the portions field at the largest size holds one comma five and twelve comma twenty five`() {
        for ((name, text) in listOf("log-ax5-15" to "1,5", "log-ax5-1225" to "12,25")) {
            val opened = fired()
            shoot(name, "food-add::SEARCH", listOf(Variant("iphone-ax5-light", 393, 2600, ax5 = true)), onScreenTag = MealLogTags.STEP) { h ->
                if (h.ready() && opened.add(h)) { h.stores.foodAdd.meals.openList(); h.stores.foodAdd.meals.openMeal(1, MealFrom.LIST); (h.stores.foodAdd.meals.page.value as? MealPage.Detail)?.form?.setPortions(text) }
                h in opened && (h.stores.foodAdd.meals.page.value as? MealPage.Detail)?.form?.state?.value?.portions == text
            }
        }
    }

    @Test
    fun `the door with a list that did not load stacks its tail at the largest size`() {
        val failed = routes() + ("/api/food/meals" to """500 {"code":"INTERNAL"}""")
        shoot("door-failed-ax5", "food-add::SEARCH", listOf(Variant("iphone-ax5-light", 393, 2400, ax5 = true)), failed) { h ->
            h.stores.foodAdd.meals.door.value == dev.opencoach.mobile.text.DoorView.Unavailable
        }
    }

    @Test
    fun `the list that did not load shows the error and the retry`() {
        val failed = routes() + ("/api/food/meals" to """500 {"code":"INTERNAL"}""")
        val opened = fired()
        shoot("list-failed", "food-add::SEARCH", phone, failed, onScreenTag = MealTags.LIST) { h ->
            if (h.stores.foodAdd.meals.door.value == dev.opencoach.mobile.text.DoorView.Unavailable && opened.add(h)) h.stores.foodAdd.meals.openList()
            h in opened && h.stores.foodAdd.meals.page.value == MealPage.Browse
        }
    }

    @Test
    fun `a stale answer keeps the save form with its line above the buttons`() {
        val stale = routes() + ("POST /api/food/meals" to """409 {"code":"MEAL_STALE"}""")
        val opened = fired()
        shoot("save-stale", "food", phone, stale) { h ->
            if (h.ready() && opened.add(h)) {
                h.stores.food.meals.openSave(MealSlot.BREAKFAST)
                h.stores.food.meals.saveForm.value?.let { it.setName("Ontbijt"); it.save {} }
            }
            h in opened && h.stores.food.meals.saveForm.value?.state?.value?.stale == true
        }
    }

    @Test
    fun `the iPad shows the log step beside the save form with one filled button`() {
        val opened = fired()
        shoot("ipad-log-and-save", "food", pad) { h ->
            if (h.ready() && opened.add(h)) {
                h.stores.foodAdd.meals.openList(); h.stores.foodAdd.meals.openMeal(1, MealFrom.LIST); h.stores.food.meals.openSave(MealSlot.BREAKFAST)
            }
            h in opened && h.stores.food.meals.saveForm.value != null && h.stores.foodAdd.meals.page.value is MealPage.Detail
        }
    }

    @Test
    fun `the Zoeken pane with several meals shows up to five rows`() {
        val typed = fired()
        shoot("zoeken-several", "food-add::SEARCH", phone) { h ->
            if (h.ready() && typed.add(h)) h.stores.foodAdd.setQuery("met")
            h in typed && h.stores.foodAdd.meals.searchRows("met").size >= 3
        }
    }

    @Test
    fun `the Zoeken pane shows her meals above the rest with a rule`() {
        val typed = fired()
        shoot("zoeken", "food-add::SEARCH", phone) { h ->
            if (h.ready() && typed.add(h)) h.stores.foodAdd.setQuery("havermout")
            h in typed && h.stores.foodAdd.meals.searchRows("havermout").isNotEmpty()
        }
    }
}
