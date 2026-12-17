package dev.opencoach.mobile

import dev.opencoach.mobile.api.ApiJson
import dev.opencoach.mobile.api.FoodDay
import dev.opencoach.mobile.api.FoodPortion
import dev.opencoach.mobile.api.MealSlot
import dev.opencoach.mobile.api.SavedMeal
import dev.opencoach.mobile.api.SavedMeals
import dev.opencoach.mobile.scan.CameraAccess
import dev.opencoach.mobile.state.AddMethod
import dev.opencoach.mobile.state.AddedLine
import dev.opencoach.mobile.state.MealNotice
import dev.opencoach.mobile.state.onDay
import dev.opencoach.mobile.state.FoodAddStore
import dev.opencoach.mobile.state.FoodStore
import dev.opencoach.mobile.state.LoadState
import dev.opencoach.mobile.state.MealFocusAsk
import dev.opencoach.mobile.state.MealFocusTarget
import dev.opencoach.mobile.state.MealFrom
import dev.opencoach.mobile.state.MealPage
import dev.opencoach.mobile.state.MealStack
import dev.opencoach.mobile.state.SaveFocusTarget
import dev.opencoach.mobile.text.DoorView
import dev.opencoach.mobile.text.MealsState
import dev.opencoach.mobile.text.known
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** "Mijn maaltijden" (ADR 0022 F36, D97): the list store, the save form of the day page and the add flow's pages. */
@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class SavedMealsStoreTest {
    private class Rig(val backend: FoodBackend, val food: FoodStore, val add: FoodAddStore) {
        val store get() = food.meals
        val flow get() = add.meals
        val server get() = backend.server
        fun count(prefix: String) = server.count(prefix)
    }

    /** The contract fixtures wrap an answer as `{ "$status": n, "$body": {...} }`. */
    private fun wrapped(json: String): Answer {
        val o = Json.parseToJsonElement(json) as JsonObject
        return Answer(requireNotNull(o["\$status"]).jsonPrimitive.int, requireNotNull(o["\$body"]).toString())
    }

    private fun TestScope.rig(withMeals: Boolean = true, minute: Int = 12 * 60): Rig {
        val backend = FoodBackend()
        if (withMeals) backend.overrides["GET /api/food/meals"] = Answer(body = Fixtures.savedMealsList)
        backend.overrides["POST /api/food/days/2026-12-01/meals"] = wrapped(Fixtures.savedMealsLog201)
        backend.overrides["POST /api/food/meals"] = wrapped(Fixtures.savedMealsSave201)
        backend.overrides["PUT /api/food/meals/1"] = Answer(body = Fixtures.savedMealsPut200)
        val env = foodEnv(backend.server, minute = minute)
        val food = FoodStore(env)
        return Rig(backend, food, FoodAddStore(env, food, FakeScanner(access = CameraAccess.AUTHORIZED), { true }, { "Google Gemini" }))
    }

    private fun TestScope.opened(withMeals: Boolean = true, minute: Int = 12 * 60): Rig = rig(withMeals, minute).also {
        it.food.open(null)
        it.add.open("2026-12-01")
        advanceUntilIdle()
    }

    private fun Rig.detail() = assertIs<MealPage.Detail>(flow.page.value)
    private fun Rig.change() = assertIs<MealPage.Change>(flow.page.value)
    private fun Rig.meals(): List<SavedMeal> = assertNotNull(store.state.value.known)
    private fun Rig.writes(method: String, prefix: String) = server.seen.filter { it.method == method && it.path.startsWith(prefix) }

    // What the server can answer after a write: the list the next read returns (a mocked answer that follows another must be one the server can give).
    private fun Rig.serverList(list: List<SavedMeal>) {
        backend.overrides["GET /api/food/meals"] = Answer(body = ApiJson.encodeToString(SavedMeals.serializer(), SavedMeals(list)))
    }
    private fun Rig.serverLoses(id: Long) = serverList(meals().filter { it.id != id })
    private fun Rig.serverGainsSaved() {
        val saved = ApiJson.decodeFromString(SavedMeal.serializer(), requireNotNull((Json.parseToJsonElement(Fixtures.savedMealsSave201) as JsonObject)["\$body"]).toString())
        serverList(listOf(saved) + meals())
    }

    // ---- the list store ----

    @Test
    fun `a fresh store holds nothing and the day visit reads the list once`() = runTest {
        val r = rig()
        assertEquals(MealsState.Unknown, r.store.state.value)
        r.food.open(null)
        advanceUntilIdle()
        assertEquals(1, r.count("GET /api/food/meals"))
        assertEquals(10, r.meals().size)
        r.food.pull()
        advanceUntilIdle()
        assertEquals(2, r.count("GET /api/food/meals"))
    }

    @Test
    fun `a 404 on the first list is an older server and shows no door and no verb`() = runTest {
        val r = opened(withMeals = false)
        assertEquals(MealsState.Unsupported, r.store.state.value)
        assertEquals(DoorView.None, r.flow.door.value)
        assertFalse(r.store.verbShown(MealSlot.BREAKFAST))
        assertTrue(r.flow.searchRows("havermout").isEmpty())
        assertFalse(r.store.openSave(MealSlot.BREAKFAST))
        // it stays unsupported whatever a later read says
        r.backend.overrides["GET /api/food/meals"] = Answer(500, problem("INTERNAL"))
        r.store.reload()
        advanceUntilIdle()
        assertEquals(MealsState.Unsupported, r.store.state.value)
    }

    @Test
    fun `a 404 after a list was read is a failed read that keeps the earlier list`() = runTest {
        val r = opened()
        r.backend.overrides["GET /api/food/meals"] = Answer(404, problem("NOT_IN_TEST"))
        r.store.reload()
        advanceUntilIdle()
        val failed = assertIs<MealsState.Failed>(r.store.state.value)
        assertEquals(10, failed.earlier?.size)
        assertEquals(DoorView.Count(10), r.flow.door.value)
        assertTrue(r.store.verbShown(MealSlot.BREAKFAST))
    }

    @Test
    fun `a failed first read has no list and shows the door as unavailable`() = runTest {
        val r = rig()
        r.backend.overrides["GET /api/food/meals"] = Answer(500, problem("INTERNAL"))
        r.food.open(null)
        r.add.open("2026-12-01")
        advanceUntilIdle()
        assertEquals(MealsState.Failed(null), r.store.state.value)
        assertEquals(DoorView.Unavailable, r.flow.door.value)
    }

    // ---- the save form of the day page ----

    private fun Rig.form() = assertNotNull(store.saveForm.value)

    private fun Rig.ids(seen: dev.opencoach.mobile.Seen) = (seen.obj()["entryIds"] as JsonArray).map { it.jsonPrimitive.long }

    @Test
    fun `an empty name sends nothing and puts focus on the name`() = runTest {
        val r = opened()
        assertTrue(r.store.openSave(MealSlot.BREAKFAST))
        r.form().save {}
        advanceUntilIdle()
        assertEquals(0, r.writes("POST", "/api/food/meals").size)
        assertEquals("food.meals.nameMissing", r.form().state.value.nameError)
        assertEquals(SaveFocusTarget.NAME, r.form().state.value.focus?.target)
    }

    @Test
    fun `no tick sends nothing and puts focus on the first check`() = runTest {
        val r = opened()
        r.store.openSave(MealSlot.BREAKFAST)
        val form = r.form()
        form.setName("Ontbijt")
        listOf(21L, 22L, 23L).forEach(form::toggle)
        form.save {}
        advanceUntilIdle()
        assertEquals(0, r.writes("POST", "/api/food/meals").size)
        assertTrue(form.state.value.itemsError)
        assertEquals(SaveFocusTarget.FIRST_CHECK, form.state.value.focus?.target)
    }

    @Test
    fun `saving posts the name and the ticked ids and puts the new meal first with a line under the slot`() = runTest {
        val r = opened()
        r.store.openSave(MealSlot.BREAKFAST)
        val form = r.form()
        r.serverGainsSaved()
        form.setName("  Ontbijt ")
        form.toggle(22)
        var done = 0
        form.save { done++ }
        advanceUntilIdle()
        val post = r.writes("POST", "/api/food/meals").single()
        assertEquals("Ontbijt", post.obj().str("name"))
        assertEquals(listOf(21L, 23L), r.ids(post))
        assertEquals("false", post.obj().str("replace"))
        assertEquals(1, done)
        assertNull(r.store.saveForm.value)
        assertEquals(11L, r.meals().first().id)
        val notice = assertNotNull(r.store.notice.value)
        assertEquals("food.meals.saved", notice.key)
        assertEquals(MealSlot.BREAKFAST, notice.slot)
        // the list is read again after the 201
        assertEquals(2, r.count("GET /api/food/meals"))
    }

    @Test
    fun `the replace question holds only for the exact name and ticked ids`() = runTest {
        val r = opened()
        r.backend.overrides["POST /api/food/meals"] = wrapped(Fixtures.savedMealsTakenPost)
        r.store.openSave(MealSlot.BREAKFAST)
        val form = r.form()
        form.setName("Ontbijt")
        form.save {}
        advanceUntilIdle()
        assertTrue(form.askShown(r.food.loaded()))
        assertEquals(SaveFocusTarget.QUESTION, form.state.value.focus?.target)
        // a changed tick, a changed name: the question goes
        form.toggle(22)
        assertFalse(form.askShown(r.food.loaded()))
        form.toggle(22)
        assertTrue(form.askShown(r.food.loaded()))
        form.setName("Ontbijt 2")
        assertFalse(form.askShown(r.food.loaded()))
        form.setName(" Ontbijt ")
        assertTrue(form.askShown(r.food.loaded()))
    }

    @Test
    fun `Vervangen sends replace true only while the question stands and Opslaan always sends false`() = runTest {
        val r = opened()
        r.backend.overrides["POST /api/food/meals"] = wrapped(Fixtures.savedMealsTakenPost)
        r.store.openSave(MealSlot.BREAKFAST)
        val form = r.form()
        form.setName("Ontbijt")
        // no question yet: Vervangen does nothing
        form.replace {}
        advanceUntilIdle()
        assertEquals(0, r.writes("POST", "/api/food/meals").size)
        form.save {}
        advanceUntilIdle()
        form.toggle(22)
        form.replace {}
        advanceUntilIdle()
        assertEquals(1, r.writes("POST", "/api/food/meals").size, "the question was gone: Vervangen sends nothing")
        form.toggle(22)
        form.save {}
        advanceUntilIdle()
        assertEquals("false", r.writes("POST", "/api/food/meals").last().obj().str("replace"))
        r.backend.overrides["POST /api/food/meals"] = wrapped(Fixtures.savedMealsSave201)
        form.replace {}
        advanceUntilIdle()
        assertEquals("true", r.writes("POST", "/api/food/meals").last().obj().str("replace"))
    }

    @Test
    fun `a stale or failed answer after the question removes it and the next save asks again with replace false`() = runTest {
        val r = opened()
        r.backend.overrides["POST /api/food/meals"] = wrapped(Fixtures.savedMealsTakenPost)
        r.store.openSave(MealSlot.BREAKFAST)
        val form = r.form()
        form.setName("Ontbijt")
        form.save {}
        advanceUntilIdle()
        assertTrue(form.askShown(r.food.loaded()))
        r.backend.overrides["POST /api/food/meals"] = Answer(500, problem("INTERNAL"))
        form.save {}
        advanceUntilIdle()
        assertFalse(form.askShown(r.food.loaded()))
        assertEquals("food.saveFailed", form.state.value.general)
        r.backend.overrides["POST /api/food/meals"] = wrapped(Fixtures.savedMealsTakenPost)
        form.save {}
        advanceUntilIdle()
        assertEquals("false", r.writes("POST", "/api/food/meals").last().obj().str("replace"))
        assertTrue(form.askShown(r.food.loaded()))
        r.backend.overrides["POST /api/food/meals"] = Answer(409, problem("MEAL_STALE"))
        form.save {}
        advanceUntilIdle()
        assertFalse(form.askShown(r.food.loaded()))
        assertTrue(form.state.value.stale)
        assertEquals("Ontbijt", form.state.value.name)
    }

    @Test
    fun `a stale answer closes the form with a line under the slot when nothing is left to save`() = runTest {
        val r = opened()
        r.store.openSave(MealSlot.BREAKFAST)
        val form = r.form()
        form.setName("Ontbijt")
        r.backend.overrides["POST /api/food/meals"] = Answer(409, problem("MEAL_STALE"))
        r.backend.day = ApiJson.encodeToString(FoodDay.serializer(), foodDay().let { d -> d.copy(entries = d.entries.filter { it.slot != MealSlot.BREAKFAST }) })
        form.save {}
        advanceUntilIdle()
        assertNull(r.store.saveForm.value)
        val notice = assertNotNull(r.store.notice.value)
        assertEquals("error.MEAL_STALE", notice.key)
        assertTrue(notice.error)
    }

    @Test
    fun `a stale answer with entries left keeps the form with its name and ticks`() = runTest {
        val r = opened()
        r.store.openSave(MealSlot.BREAKFAST)
        val form = r.form()
        form.setName("Ontbijt")
        form.toggle(22)
        r.backend.overrides["POST /api/food/meals"] = Answer(409, problem("MEAL_STALE"))
        form.save {}
        advanceUntilIdle()
        assertSame(form, r.store.saveForm.value)
        assertTrue(form.state.value.stale)
        assertEquals(listOf(21L, 23L), form.rows(r.food.loaded()).filter { it.ticked }.map { it.entry.id })
    }

    @Test
    fun `a save answered after the form closed adds the meal to the list but sets no line and does not call done`() = runTest {
        val r = opened()
        r.store.openSave(MealSlot.BREAKFAST)
        val form = r.form()
        form.setName("Ontbijt")
        r.serverGainsSaved()
        r.server.latency = { path -> if (path == "/api/food/meals") 500L else 0L }
        var done = 0
        form.save { done++ }
        runCurrent()
        r.store.closeSave()
        advanceUntilIdle()
        assertEquals(0, done)
        assertNull(r.store.notice.value)
        assertEquals(11L, r.meals().first().id)
    }

    @Test
    fun `opening the entry editor closes the save form and the other way round`() = runTest {
        val r = opened()
        r.store.openSave(MealSlot.BREAKFAST)
        assertNotNull(r.store.saveForm.value)
        assertTrue(r.food.openEditor(21))
        assertNull(r.store.saveForm.value)
        r.store.openSave(MealSlot.BREAKFAST)
        assertNull(r.food.editor.value)
    }

    // ---- the door ----

    @Test
    fun `the door shows the count once the list is read`() = runTest {
        val r = opened()
        assertEquals(DoorView.Count(10), r.flow.door.value)
    }

    @Test
    fun `a late list answer after the first interaction adds no door but a live count follows`() = runTest {
        val r = rig()
        r.server.latency = { path -> if (path == "/api/food/meals") 500L else 0L }
        r.food.open(null)
        r.add.open("2026-12-01")
        runCurrent()
        r.add.setQuery("ba")
        advanceTimeBy(600)
        runCurrent()
        assertEquals(10, r.meals().size)
        assertEquals(DoorView.None, r.flow.door.value, "presence is frozen after the first interaction")
        // the person's own save ends the freeze
        r.store.saved(SavedMeals.serializer().let { ApiJson.decodeFromString(it, Fixtures.savedMealsList) }.meals.first().copy(id = 50))
        assertEquals(DoorView.Count(11), r.flow.door.value)
        r.store.remove(50)
        assertEquals(DoorView.Count(10), r.flow.door.value)
        r.store.remove(1)
        assertEquals(DoorView.Count(9), r.flow.door.value)
        advanceUntilIdle()
    }

    // ---- the list and the "+" ----

    @Test
    fun `one tap on plus sends one post for one portion and a second tap while it runs sends none`() = runTest {
        val r = opened()
        r.flow.openList()
        assertEquals(MealPage.Browse, r.flow.page.value)
        r.server.latency = { path -> if (path.startsWith("/api/food/days/")) 300L else 0L }
        r.flow.plus(1)
        r.flow.plus(2)
        r.flow.back()
        r.flow.openMeal(3)
        runCurrent()
        assertEquals(1L, r.flow.plusBusy.value)
        assertEquals(MealPage.Browse, r.flow.page.value, "back and a row ignore taps while a write runs")
        advanceUntilIdle()
        val post = r.writes("POST", "/api/food/days/").single()
        assertEquals("/api/food/days/2026-12-01/meals", post.path)
        assertEquals(1L, post.obj().num("mealId")?.toLong())
        assertEquals(1.0, post.obj().num("portions"))
        assertNotNull(post.obj().str("slot"))
        assertEquals(MealPage.Root, r.flow.page.value)
        val line = assertNotNull(r.add.result.value)
        assertEquals("Havermout met banaan", line.name)
        assertTrue(line.meal)
        assertNull(r.flow.plusBusy.value)
    }

    @Test
    fun `undo after a meal deletes every returned id and reads the list again`() = runTest {
        val r = opened()
        r.flow.openList()
        r.flow.plus(1)
        advanceUntilIdle()
        val lists = r.count("GET /api/food/meals")
        r.add.undoResult()
        advanceUntilIdle()
        assertEquals(listOf("/api/food/entries/911", "/api/food/entries/912", "/api/food/entries/913"), r.writes("DELETE", "/api/food/entries/").map { it.path })
        assertNull(r.add.result.value)
        assertEquals(lists + 1, r.count("GET /api/food/meals"))
    }

    @Test
    fun `plus with no meal of the day sends nothing and asks for the picker`() = runTest {
        val r = rig()
        r.food.open("2026-11-20")
        r.add.open("2026-11-20")
        advanceUntilIdle()
        assertNull(r.add.recentSlot.value)
        r.flow.openList()
        r.flow.plus(1)
        advanceUntilIdle()
        assertEquals(0, r.writes("POST", "/api/food/days/").size)
        assertTrue(r.add.recentSlotMissing.value)
        assertEquals(1, r.add.recentSlotAsks.value)
        assertEquals(MealPage.Browse, r.flow.page.value)
    }

    @Test
    fun `after plus the chosen meal of the day is cleared`() = runTest {
        val r = opened()
        val default = r.add.recentSlot.value
        assertNotNull(default)
        r.add.pickRecentSlot(MealSlot.SNACK)
        r.flow.openList()
        r.flow.plus(1)
        advanceUntilIdle()
        assertEquals("SNACK", r.writes("POST", "/api/food/days/").single().obj().str("slot"))
        assertEquals(default, r.add.recentSlot.value)
    }

    @Test
    fun `a plus that fails says so under the row and a bare 404 is a failure`() = runTest {
        val r = opened()
        r.backend.overrides["POST /api/food/days/2026-12-01/meals"] = Answer(404, problem("NOT_IN_TEST"))
        r.flow.openList()
        r.flow.plus(1)
        advanceUntilIdle()
        assertEquals(setOf(1L), r.flow.plusFailed.value)
        assertEquals(MealPage.Browse, r.flow.page.value)
        assertEquals(10, r.meals().size)
        assertNull(r.flow.notice.value)
    }

    @Test
    fun `a plus on a gone meal removes it at once and says so at the top of the list`() = runTest {
        val r = opened()
        r.backend.overrides["POST /api/food/days/2026-12-01/meals"] = Answer(404, problem("SAVED_MEAL_NOT_FOUND"))
        r.serverLoses(1)
        r.flow.openList()
        r.flow.plus(1)
        advanceUntilIdle()
        assertTrue(r.meals().none { it.id == 1L })
        val notice = assertNotNull(r.flow.notice.value)
        assertEquals("error.SAVED_MEAL_NOT_FOUND", notice.key)
        assertTrue(notice.error)
        assertEquals(MealPage.Browse, r.flow.page.value)
    }

    @Test
    fun `a plus answered after the flow was reopened changes the day line but never the screen`() = runTest {
        val r = opened()
        r.flow.openList()
        r.server.latency = { path -> if (path.startsWith("/api/food/days/")) 300L else 0L }
        r.flow.plus(1)
        runCurrent()
        r.add.open("2026-12-01")
        runCurrent()
        assertEquals(MealPage.Root, r.flow.page.value)
        advanceUntilIdle()
        assertEquals(MealPage.Root, r.flow.page.value)
        assertNull(r.add.result.value, "the new flow shows no line of the old one")
        assertNotNull(r.food.added.value)
        assertEquals(listOf(911L, 912L, 913L), r.food.undoLine()?.ids)
    }

    private fun FoodStore.undoLine() = undo.value

    @Test
    fun `a retry that finds no meals goes to the root`() = runTest {
        val r = opened()
        r.flow.openList()
        r.backend.overrides["GET /api/food/meals"] = Answer(body = """{"meals":[]}""")
        val before = r.flow.headingFocus.value
        r.flow.retryList()
        advanceUntilIdle()
        assertEquals(MealPage.Root, r.flow.page.value)
        assertEquals(DoorView.None, r.flow.door.value)
        assertEquals(before + 1, r.flow.headingFocus.value)
    }

    @Test
    fun `a retry that finds meals stays on the list and focuses its heading`() = runTest {
        val r = opened()
        r.flow.openList()
        val before = r.flow.headingFocus.value
        r.flow.retryList()
        advanceUntilIdle()
        assertEquals(MealPage.Browse, r.flow.page.value)
        assertEquals(before + 1, r.flow.headingFocus.value)
    }

    @Test
    fun `the open list keeps its order when a new meal arrives and puts it at the end`() = runTest {
        val r = opened()
        r.flow.openList()
        val order = r.flow.list.value.rows.map { it.id }
        val added = r.meals().first().copy(id = 77, name = "Nieuw")
        r.backend.overrides["GET /api/food/meals"] = Answer(body = ApiJson.encodeToString(SavedMeals.serializer(), SavedMeals(listOf(added) + r.meals())))
        r.store.reload()
        advanceUntilIdle()
        assertEquals(order + 77L, r.flow.list.value.rows.map { it.id })
    }

    // ---- the log step ----

    @Test
    fun `Toevoegen sends the portions and the picked meal and returns to the root`() = runTest {
        val r = opened()
        r.flow.openMeal(1, MealFrom.SEARCH)
        val form = r.detail().form
        form.setPortions("1,5")
        form.pickSlot(MealSlot.DINNER)
        form.commit()
        advanceUntilIdle()
        val post = r.writes("POST", "/api/food/days/").single()
        assertEquals(1.5, post.obj().num("portions"))
        assertEquals("DINNER", post.obj().str("slot"))
        assertEquals(MealPage.Root, r.flow.page.value)
        assertEquals("DINNER", r.add.result.value?.slot?.name)
    }

    @Test
    fun `Toevoegen with no meal of the day sends nothing and counts the ask`() = runTest {
        val r = rig()
        r.food.open("2026-11-20")
        r.add.open("2026-11-20")
        advanceUntilIdle()
        r.flow.openMeal(1, MealFrom.SEARCH)
        val form = r.detail().form
        form.commit()
        form.commit()
        advanceUntilIdle()
        assertEquals(0, r.writes("POST", "/api/food/days/").size)
        assertTrue(form.state.value.slotMissing)
        assertEquals(2, form.state.value.slotAsks)
    }

    @Test
    fun `bad portions send nothing and keep the last good preview`() = runTest {
        val r = opened()
        r.flow.openMeal(1, MealFrom.SEARCH)
        val form = r.detail().form
        form.setPortions("2")
        form.setPortions("abc")
        form.commit()
        advanceUntilIdle()
        assertEquals(0, r.writes("POST", "/api/food/days/").size)
        assertTrue(form.state.value.portionsError)
        assertEquals(2.0, form.state.value.good)
    }

    @Test
    fun `every bad Toevoegen asks the screen to put the focus in the portions field`() = runTest {
        val r = opened()
        r.flow.openMeal(1, MealFrom.SEARCH)
        val form = r.detail().form
        assertEquals(0, form.state.value.portionsAsks)
        form.setPortions("abc")
        form.commit()
        advanceUntilIdle()
        assertEquals(1, form.state.value.portionsAsks)
        form.commit()
        advanceUntilIdle()
        assertEquals(2, form.state.value.portionsAsks)
    }

    @Test
    fun `the stepper of the log step goes by halves`() = runTest {
        val r = opened()
        r.flow.openMeal(1, MealFrom.SEARCH)
        val form = r.detail().form
        form.step(1)
        assertEquals("1,5", form.state.value.portions)
        form.step(1)
        form.step(1)
        assertEquals("2,5", form.state.value.portions)
        form.setPortions("0,5")
        form.step(-1)
        assertEquals("0,5", form.state.value.portions)
    }

    @Test
    fun `too much and a bare failure keep the page and a gone meal leaves it`() = runTest {
        val r = opened()
        r.flow.openMeal(1, MealFrom.SEARCH)
        val form = r.detail().form
        r.backend.overrides["POST /api/food/days/2026-12-01/meals"] = Answer(400, problem("INVALID_NUTRITION"))
        form.commit()
        advanceUntilIdle()
        assertTrue(form.state.value.tooMuch)
        r.backend.overrides["POST /api/food/days/2026-12-01/meals"] = Answer(500, problem("INTERNAL"))
        form.commit()
        advanceUntilIdle()
        assertTrue(form.state.value.failed)
        assertFalse(form.state.value.tooMuch)
        assertIs<MealPage.Detail>(r.flow.page.value)
        r.backend.overrides["POST /api/food/days/2026-12-01/meals"] = Answer(404, problem("SAVED_MEAL_NOT_FOUND"))
        r.serverLoses(1)
        form.commit()
        advanceUntilIdle()
        assertTrue(r.meals().none { it.id == 1L })
        assertEquals("error.SAVED_MEAL_NOT_FOUND", r.flow.notice.value?.key)
        assertEquals(MealPage.Browse, r.flow.page.value)
    }

    @Test
    fun `a meal that is gone with nothing left goes to the root`() = runTest {
        val r = rig()
        r.backend.overrides["GET /api/food/meals"] = Answer(body = ApiJson.encodeToString(SavedMeals.serializer(), SavedMeals(listOf(ApiJson.decodeFromString(SavedMeals.serializer(), Fixtures.savedMealsList).meals.first()))))
        r.food.open(null)
        r.add.open("2026-12-01")
        advanceUntilIdle()
        r.flow.openMeal(1, MealFrom.SEARCH)
        r.backend.overrides["POST /api/food/days/2026-12-01/meals"] = Answer(404, problem("SAVED_MEAL_NOT_FOUND"))
        r.serverList(emptyList())
        r.detail().form.commit()
        advanceUntilIdle()
        assertEquals(MealPage.Root, r.flow.page.value)
        assertEquals(DoorView.None, r.flow.door.value)
    }

    // ---- the change page ----

    @Test
    fun `an untouched change page sends every item by id alone`() = runTest {
        val r = opened()
        r.flow.openMeal(1, MealFrom.SEARCH)
        r.flow.openChange()
        val form = r.change().form
        form.save {}
        advanceUntilIdle()
        val put = r.writes("PUT", "/api/food/meals/").single()
        assertEquals("""{"name":"Havermout met banaan","items":[{"id":101},{"id":102},{"id":103}]}""", put.body)
        assertIs<MealPage.Detail>(r.flow.page.value)
        assertEquals("food.meals.changed", r.detail().form.state.value.changed?.key)
    }

    @Test
    fun `a changed size is sent for that item only`() = runTest {
        val r = opened()
        r.flow.openMeal(1, MealFrom.SEARCH)
        r.flow.openChange()
        val form = r.change().form
        form.setSize(101, "80")
        form.setSize(102, "2")
        form.save {}
        advanceUntilIdle()
        assertEquals("""{"name":"Havermout met banaan","items":[{"id":101,"amount":80.0},{"id":102,"count":2.0},{"id":103}]}""", r.writes("PUT", "/api/food/meals/").single().body)
    }

    @Test
    fun `a bad size sends nothing and the line sits under that item`() = runTest {
        val r = opened()
        r.flow.openMeal(1, MealFrom.SEARCH)
        r.flow.openChange()
        val form = r.change().form
        form.setSize(101, "0")
        form.save {}
        advanceUntilIdle()
        assertEquals(0, r.writes("PUT", "/api/food/meals/").size)
        assertEquals("error.INVALID_NUTRITION.amount", form.state.value.itemErrors[101L])
    }

    @Test
    fun `back from a dirty change page asks first and a busy one ignores it`() = runTest {
        val r = opened()
        r.flow.openMeal(1, MealFrom.SEARCH)
        r.flow.openChange()
        val form = r.change().form
        form.setName("Anders")
        assertTrue(r.flow.back())
        assertIs<MealPage.Change>(r.flow.page.value)
        assertTrue(form.state.value.discardAsk)
        r.flow.discardChange()
        assertIs<MealPage.Detail>(r.flow.page.value)
        r.flow.openChange()
        val clean = r.change().form
        assertTrue(r.flow.back())
        assertIs<MealPage.Detail>(r.flow.page.value)
        assertFalse(clean.state.value.discardAsk)
        r.flow.openChange()
        r.server.latency = { path -> if (path == "/api/food/meals/1") 300L else 0L }
        r.change().form.save {}
        runCurrent()
        assertTrue(r.flow.back())
        assertIs<MealPage.Change>(r.flow.page.value, "back is ignored while the write runs")
        advanceUntilIdle()
    }

    @Test
    fun `a delete acts at once on the store and the list says food deleted`() = runTest {
        val r = opened()
        r.flow.openList()
        r.flow.openMeal(2)
        r.flow.openChange()
        val form = r.change().form
        r.backend.overrides["DELETE /api/food/meals/2"] = Answer(204, "")
        r.serverLoses(2)
        form.requestDelete()
        // the list read behind the delete is slow: the page must not wait for it
        r.server.latency = { path -> if (path == "/api/food/meals/2") 300L else if (path == "/api/food/meals") 5000L else 0L }
        form.confirmDelete()
        runCurrent()
        // the answer has not come: the meal is still there and the page stays
        assertTrue(r.meals().any { it.id == 2L })
        assertIs<MealPage.Change>(r.flow.page.value)
        advanceTimeBy(400)
        runCurrent()
        assertTrue(r.meals().none { it.id == 2L }, "gone from the store before the list answers")
        advanceUntilIdle()
        assertTrue(r.meals().none { it.id == 2L })
        assertEquals(MealPage.Browse, r.flow.page.value)
        val notice = assertNotNull(r.flow.notice.value)
        assertEquals("food.deleted", notice.key)
        assertEquals("Griekse yoghurt", notice.name)
    }

    @Test
    fun `a delete that fails keeps the confirm open and a bare 404 is a failure`() = runTest {
        val r = opened()
        r.flow.openMeal(2, MealFrom.SEARCH)
        r.flow.openChange()
        val form = r.change().form
        r.backend.overrides["DELETE /api/food/meals/2"] = Answer(404, problem("NOT_IN_TEST"))
        form.requestDelete()
        form.confirmDelete()
        advanceUntilIdle()
        assertTrue(form.state.value.confirming)
        assertEquals("food.saveFailed", form.state.value.general)
        assertTrue(r.meals().any { it.id == 2L })
        r.backend.overrides["DELETE /api/food/meals/2"] = Answer(404, problem("SAVED_MEAL_NOT_FOUND"))
        r.serverLoses(2)
        form.confirmDelete()
        advanceUntilIdle()
        assertTrue(r.meals().none { it.id == 2L })
        assertEquals("food.deleted", r.flow.notice.value?.key)
    }

    @Test
    fun `a list that changes the items under the change page rebases it with the stale line and keeps the typed name`() = runTest {
        val r = opened()
        r.flow.openMeal(1, MealFrom.SEARCH)
        r.flow.openChange()
        val form = r.change().form
        form.setName("Mijn naam")
        val first = r.meals().first()
        val moved = first.copy(name = "Elders hernoemd", items = first.items.drop(1))
        r.backend.overrides["GET /api/food/meals"] = Answer(body = ApiJson.encodeToString(SavedMeals.serializer(), SavedMeals(listOf(moved) + r.meals().drop(1))))
        r.store.reload()
        advanceUntilIdle()
        assertTrue(form.state.value.stale)
        assertEquals("Mijn naam", form.state.value.name)
        assertEquals(listOf(102L, 103L), form.state.value.rows.map { it.item.id })
        form.save {}
        advanceUntilIdle()
        assertEquals("""{"name":"Mijn naam","items":[{"id":102},{"id":103}]}""", r.writes("PUT", "/api/food/meals/").single().body)
    }

    @Test
    fun `an untouched change page follows a rename from elsewhere`() = runTest {
        val r = opened()
        r.flow.openMeal(1, MealFrom.SEARCH)
        r.flow.openChange()
        val form = r.change().form
        val first = r.meals().first()
        r.backend.overrides["GET /api/food/meals"] = Answer(body = ApiJson.encodeToString(SavedMeals.serializer(), SavedMeals(listOf(first.copy(name = "Elders hernoemd")) + r.meals().drop(1))))
        r.store.reload()
        advanceUntilIdle()
        assertEquals("Elders hernoemd", form.state.value.name)
        assertFalse(form.state.value.stale)
        assertFalse(form.dirty.value)
    }

    @Test
    fun `a meal that vanishes from the list while the log step is open leaves it as gone`() = runTest {
        val r = opened()
        r.flow.openList()
        r.flow.openMeal(1)
        r.backend.overrides["GET /api/food/meals"] = Answer(body = ApiJson.encodeToString(SavedMeals.serializer(), SavedMeals(r.meals().drop(1))))
        r.store.reload()
        advanceUntilIdle()
        assertEquals(MealPage.Browse, r.flow.page.value)
        assertEquals("error.SAVED_MEAL_NOT_FOUND", r.flow.notice.value?.key)
    }

    // ---- the entry editor keeps the size of an entry ----

    private fun TestScope.editorRig(change: (FoodDay) -> FoodDay): Rig {
        val r = rig()
        r.backend.day = ApiJson.encodeToString(FoodDay.serializer(), change(foodDay()))
        r.food.open(null)
        advanceUntilIdle()
        return r
    }

    private fun TestScope.movedPatch(r: Rig, id: Long): Seen {
        assertTrue(r.food.openEditor(id))
        val form = assertNotNull(r.food.editor.value)
        form.slot.value = MealSlot.DINNER
        form.touched()
        form.save {}
        advanceUntilIdle()
        return r.writes("PATCH", "/api/food/entries/").single()
    }

    @Test
    fun `moving an entry with a count of one eighth keeps its size`() = runTest {
        val r = editorRig { d -> d.copy(entries = d.entries.map { if (it.id == 23L) it.copy(portion = FoodPortion("stuk", grams = 120.0), count = 0.125, amount = 15.0) else it }) }
        r.food.openEditor(23)
        assertEquals("0,13", assertNotNull(r.food.editor.value).count.value)
        assertEquals(0.125, movedPatch(r, 23).obj().num("count"))
    }

    @Test
    fun `moving an entry with a count of three quarters keeps its size`() = runTest {
        val r = editorRig { d -> d.copy(entries = d.entries.map { if (it.id == 23L) it.copy(portion = FoodPortion("stuk", grams = 120.0), count = 0.75, amount = 90.0) else it }) }
        assertEquals(0.75, movedPatch(r, 23).obj().num("count"))
    }

    @Test
    fun `a typed count is what is sent`() = runTest {
        val r = editorRig { d -> d.copy(entries = d.entries.map { if (it.id == 23L) it.copy(portion = FoodPortion("stuk", grams = 120.0), count = 0.125, amount = 15.0) else it }) }
        r.food.openEditor(23)
        val form = assertNotNull(r.food.editor.value)
        form.setCount("2")
        form.save {}
        advanceUntilIdle()
        assertEquals(2.0, r.writes("PATCH", "/api/food/entries/").single().obj().num("count"))
    }

    @Test
    fun `moving a recipe entry of three quarters of a serving keeps its size and shows two decimals`() = runTest {
        val r = editorRig { d -> d.copy(entries = d.entries.map { if (it.id == 26L) it.copy(amount = 0.75) else it }) }
        r.food.openEditor(26)
        assertEquals("0,75", assertNotNull(r.food.editor.value).servings.value)
        val patch = movedPatch(r, 26).obj()
        assertEquals(0.75, patch.num("amount"))
        assertEquals(0.75, patch.num("servings"))
    }

    @Test
    fun `moving a recipe entry of an eighth of a serving keeps its size though the text shows two decimals`() = runTest {
        val r = editorRig { d -> d.copy(entries = d.entries.map { if (it.id == 26L) it.copy(amount = 0.125) else it }) }
        r.food.openEditor(26)
        assertEquals("0,13", assertNotNull(r.food.editor.value).servings.value)
        val patch = movedPatch(r, 26).obj()
        assertEquals(0.125, patch.num("amount"))
        assertEquals(0.125, patch.num("servings"))
    }

    // ---- the shell's stack of pages (the keys the native stack holds, both directions) ----

    private fun Rig.stack() = MealStack.join(MealStack.keys(flow.page.value))

    @Test
    fun `every page has its stack of native keys and a meal from Zoeken has no list under it`() = runTest {
        val r = opened()
        assertEquals("", r.stack())
        r.flow.openList()
        assertEquals("meals", r.stack())
        r.flow.openMeal(1)
        assertEquals("meals,meal", r.stack())
        r.flow.openChange()
        assertEquals("meals,meal,meal-change", r.stack())
        r.flow.discardChange()
        r.flow.back()
        r.flow.back()
        assertEquals("", r.stack())
        r.flow.openMeal(1, MealFrom.SEARCH)
        assertEquals("meal", r.stack())
        r.flow.openChange()
        assertEquals("meal,meal-change", r.stack())
    }

    @Test
    fun `a native pop goes back to the pages that remain and answers with the keys it shows`() = runTest {
        val r = opened()
        r.flow.openList()
        r.flow.openMeal(1)
        assertEquals(listOf("meals"), r.flow.backTo(listOf("meals")))
        assertEquals(MealPage.Browse, r.flow.page.value)
        r.flow.openMeal(1)
        assertEquals(emptyList(), r.flow.backTo(emptyList()), "two pages popped at once")
        assertEquals(MealPage.Root, r.flow.page.value)
        // a target that is not under the pages leaves them where they are
        r.flow.openMeal(1, MealFrom.SEARCH)
        assertEquals(listOf("meal"), r.flow.backTo(listOf("meals", "meal")))
        assertEquals(listOf("meal"), r.flow.backTo(listOf("meal")), "nothing to go back to")
    }

    @Test
    fun `a native pop keeps the page while a write runs and while the change page has unsaved changes`() = runTest {
        val r = opened()
        r.flow.openMeal(1, MealFrom.SEARCH)
        r.flow.openChange()
        r.change().form.setName("Anders")
        assertEquals(listOf("meal", "meal-change"), r.flow.backTo(listOf("meal")), "dirty: the app asks first")
        assertTrue(r.change().form.state.value.discardAsk)
        r.flow.discardChange()
        assertEquals("meal", r.stack())
        r.flow.openChange()
        r.server.latency = { path -> if (path == "/api/food/meals/1") 300L else 0L }
        r.change().form.save {}
        runCurrent()
        assertEquals(listOf("meal", "meal-change"), r.flow.backTo(listOf("meal")), "busy: the page stays")
        advanceUntilIdle()
    }

    @Test
    fun `a log from the meal ends at the root with its line and the stack is empty`() = runTest {
        val r = opened()
        r.flow.openList()
        r.flow.openMeal(1)
        r.detail().form.commit()
        advanceUntilIdle()
        assertEquals("", r.stack())
        assertNotNull(r.add.result.value)
        assertEquals(1, r.writes("POST", "/api/food/days/2026-12-01/meals").size)
    }

    @Test
    fun `the list's own line goes when she leaves the list`() = runTest {
        val r = opened()
        r.flow.openList()
        r.flow.openMeal(2)
        r.flow.openChange()
        val form = r.change().form
        r.backend.overrides["DELETE /api/food/meals/2"] = Answer(204, "")
        r.serverLoses(2)
        form.requestDelete()
        form.confirmDelete()
        advanceUntilIdle()
        assertEquals(MealPage.Browse, r.flow.page.value)
        assertEquals("food.deleted", r.flow.notice.value?.key)
        assertTrue(r.flow.back())
        assertEquals(MealPage.Root, r.flow.page.value)
        assertNull(r.flow.notice.value, "the root shows no line of the list")
    }

    @Test
    fun `a delete that ends at the root replaces the older added line and its undo is not shown`() = runTest {
        val r = opened()
        val only = r.meals().filter { it.id == 2L }
        r.serverList(only)
        r.store.reload()
        advanceUntilIdle()
        r.flow.openList()
        r.flow.plus(2)
        advanceUntilIdle()
        assertEquals(MealPage.Root, r.flow.page.value)
        assertNotNull(r.add.result.value, "the added line is on the root")
        r.flow.openList()
        r.flow.openMeal(2)
        r.flow.openChange()
        val form = r.change().form
        r.backend.overrides["DELETE /api/food/meals/2"] = Answer(204, "")
        r.serverLoses(2)
        form.requestDelete()
        form.confirmDelete()
        advanceUntilIdle()
        assertEquals(MealPage.Root, r.flow.page.value)
        assertEquals("food.deleted", r.flow.notice.value?.key)
        assertNull(r.add.result.value, "the root shows ONE line: the newest")
    }

    @Test
    fun `a reopened flow starts without the line of a delete`() = runTest {
        val r = opened()
        val only = r.meals().filter { it.id == 2L }
        r.serverList(only)
        r.store.reload()
        advanceUntilIdle()
        r.flow.openList()
        r.flow.openMeal(2)
        r.flow.openChange()
        val form = r.change().form
        r.backend.overrides["DELETE /api/food/meals/2"] = Answer(204, "")
        r.serverLoses(2)
        form.requestDelete()
        form.confirmDelete()
        advanceUntilIdle()
        assertEquals("food.deleted", r.flow.notice.value?.key)
        r.flow.reset()
        assertNull(r.flow.notice.value)
    }

    @Test
    fun `a delete question that was cancelled leaves nothing in confirming for the next save`() = runTest {
        val r = opened()
        r.flow.openMeal(1, MealFrom.SEARCH)
        r.flow.openChange()
        val form = r.change().form
        form.requestDelete()
        assertTrue(form.state.value.confirming)
        form.setName("Havermout met banaan en meer")
        r.server.latency = { path -> if (path == "/api/food/meals/1") 500L else 0L }
        form.save {}
        runCurrent()
        assertTrue(form.state.value.busy)
        assertFalse(form.state.value.confirming, "the spinner belongs to Opslaan")
        advanceUntilIdle()
    }

    @Test
    fun `the log step is the one under the change page and a page that left has none`() = runTest {
        val r = opened()
        r.flow.openMeal(1, MealFrom.SEARCH)
        val log = r.detail()
        assertSame(log, MealStack.detailOf(log))
        r.flow.openChange()
        assertSame(log, MealStack.detailOf(r.flow.page.value))
        r.flow.discardChange()
        r.flow.back()
        assertNull(MealStack.detailOf(r.flow.page.value))
    }

    @Test
    fun `the keys parse and join the same way`() {
        assertEquals(emptyList(), MealStack.parse(""))
        assertEquals(listOf("meals", "meal", "meal-change"), MealStack.parse("meals,meal,meal-change"))
        assertEquals("meals,meal", MealStack.join(listOf("meals", "meal")))
    }

    // ---- the review of the app part (M1, S1-S6, N1-N4) ----

    @Test
    fun `a closed sheet always resets the flow whether the day is wide or not`() = runTest {
        val r = opened()
        r.flow.setDocked(true)
        r.flow.setSheetOpen(true)
        r.flow.openList()
        r.flow.openMeal(1)
        r.add.sheetClosed()
        assertEquals(MealPage.Root, r.flow.page.value)
        assertFalse(r.flow.sheetOpen.value)
        r.flow.setDocked(false)
        r.flow.openList()
        r.add.sheetClosed()
        assertEquals(MealPage.Root, r.flow.page.value)
    }

    @Test
    fun `the docked panel draws the root while the sheet is open and the flows page when it is not`() = runTest {
        val r = opened()
        r.flow.openList()
        val page = r.flow.page.value
        assertEquals(MealPage.Root, MealStack.panelPage(page, sheetOpen = true))
        assertEquals(page, MealStack.panelPage(page, sheetOpen = false))
    }

    @Test
    fun `a log answered by an old form of the same meal moves nothing of the new form`() = runTest {
        val r = opened()
        r.flow.openMeal(1, MealFrom.SEARCH)
        val old = r.detail().form
        r.server.latency = { path -> if (path.startsWith("/api/food/days/")) 300L else 0L }
        old.commit()
        runCurrent()
        r.add.open("2026-12-01")
        runCurrent()
        r.flow.openMeal(1, MealFrom.SEARCH)
        val fresh = r.detail().form
        advanceUntilIdle()
        assertSame(fresh, (r.flow.page.value as? MealPage.Detail)?.form)
    }

    @Test
    fun `a log answered after she moved to another day sets no line and no undo there`() = runTest {
        val r = opened()
        r.flow.openMeal(1, MealFrom.SEARCH)
        r.server.latency = { path -> if (path.startsWith("/api/food/days/")) 300L else 0L }
        r.detail().form.commit()
        runCurrent()
        r.food.previous()
        advanceUntilIdle()
        assertEquals("2026-11-30", r.food.date.value)
        assertNull(r.food.added.value)
        assertNull(r.food.undo.value)
        assertNull(r.add.result.value)
    }

    @Test
    fun `a recent plus answered after she moved to another day sets no line and no undo there`() = runTest {
        val r = opened()
        val items = (r.add.recent.state.value as LoadState.Data).value.items
        val item = items.first { r.add.canQuickAdd(it) }
        r.server.latency = { path -> if (path == "/api/food/entries") 300L else 0L }
        r.add.addRecent(items.indexOf(item), item)
        runCurrent()
        r.food.previous()
        advanceUntilIdle()
        assertNull(r.food.added.value)
        assertNull(r.food.undo.value)
        assertNull(r.add.result.value)
    }

    private fun TestScope.savingRig(): Rig {
        val r = opened()
        r.store.openSave(MealSlot.BREAKFAST)
        r.form().setName("Ontbijt")
        r.server.latency = { path -> if (path == "/api/food/meals") 300L else 0L }
        r.form().save {}
        runCurrent()
        assertTrue(r.store.saveRunning)
        return r
    }

    @Test
    fun `the day does not move while the save form saves`() = runTest {
        val r = savingRig()
        val form = r.form()
        r.food.previous()
        assertEquals("2026-12-01", r.food.date.value)
        assertSame(form, r.store.saveForm.value)
        advanceUntilIdle()
    }

    @Test
    fun `the entry editor does not open while the save form saves`() = runTest {
        val r = savingRig()
        val form = r.form()
        assertFalse(r.food.openEditor(21))
        assertNull(r.food.editor.value)
        assertSame(form, r.store.saveForm.value)
        advanceUntilIdle()
    }

    @Test
    fun `another verb does not open its form while the save form saves`() = runTest {
        val r = savingRig()
        val form = r.form()
        assertTrue(r.store.verbShown(MealSlot.LUNCH))
        assertFalse(r.store.openSave(MealSlot.LUNCH))
        assertSame(form, r.store.saveForm.value)
        advanceUntilIdle()
    }

    @Test
    fun `a plus that fails keeps the day on show when its re-read fails too`() = runTest {
        val r = opened()
        r.backend.overrides["POST /api/food/days/2026-12-01/meals"] = Answer(500, problem("INTERNAL"))
        r.backend.overrides["GET /api/food"] = Answer(500, problem("INTERNAL"))
        r.flow.openList()
        r.flow.plus(1)
        advanceUntilIdle()
        assertEquals(setOf(1L), r.flow.plusFailed.value)
        assertIs<LoadState.Data<*>>(r.food.day.state.value)
        assertFalse((r.food.day.state.value as LoadState.Data<*>).refreshing)
    }

    @Test
    fun `a log that fails keeps the day on show when its re-read fails too`() = runTest {
        val r = opened()
        r.backend.overrides["POST /api/food/days/2026-12-01/meals"] = Answer(500, problem("INTERNAL"))
        r.backend.overrides["GET /api/food"] = Answer(500, problem("INTERNAL"))
        r.flow.openMeal(1, MealFrom.SEARCH)
        r.detail().form.commit()
        advanceUntilIdle()
        assertTrue(r.detail().form.state.value.failed)
        assertIs<LoadState.Data<*>>(r.food.day.state.value)
    }

    @Test
    fun `a stale save keeps its form and name when the day cannot be read`() = runTest {
        val r = opened()
        r.store.openSave(MealSlot.BREAKFAST)
        val form = r.form()
        form.setName("Ontbijt")
        r.backend.overrides["POST /api/food/meals"] = Answer(409, problem("MEAL_STALE"))
        r.backend.overrides["GET /api/food"] = Answer(500, problem("INTERNAL"))
        form.save {}
        advanceUntilIdle()
        assertSame(form, r.store.saveForm.value)
        assertEquals("Ontbijt", form.state.value.name)
        assertTrue(form.state.value.stale)
        assertNull(r.store.notice.value)
    }

    @Test
    fun `selecting the Eten tab reads the list of meals again`() = runTest {
        val r = opened()
        val before = r.count("GET /api/food/meals")
        r.food.tabSelected()
        advanceUntilIdle()
        assertEquals(before + 1, r.count("GET /api/food/meals"))
    }

    @Test
    fun `each move of the flow asks for the focus the docked panel needs`() = runTest {
        val r = opened()
        assertNull(r.flow.focusAsk.value)
        r.flow.openList()
        assertEquals(MealFocusTarget.HEADING, r.flow.focusAsk.value?.target)
        val first = assertNotNull(r.flow.focusAsk.value).seq
        r.flow.openMeal(1)
        assertEquals(MealFocusTarget.HEADING, r.flow.focusAsk.value?.target)
        assertTrue(assertNotNull(r.flow.focusAsk.value).seq > first)
        r.flow.openChange()
        assertEquals(MealFocusTarget.HEADING, r.flow.focusAsk.value?.target)
        r.flow.discardChange()
        assertEquals(MealFocusTarget.HEADING, r.flow.focusAsk.value?.target)
        r.flow.back()
        assertEquals(MealFocusAsk(MealFocusTarget.LIST_ROW, 1L, r.flow.focusAsk.value?.seq ?: -1), r.flow.focusAsk.value)
        r.flow.back()
        assertEquals(MealFocusTarget.DOOR, r.flow.focusAsk.value?.target)
        r.flow.openMeal(1, MealFrom.SEARCH)
        r.flow.back()
        assertEquals(MealFocusTarget.FOUND_ROW, r.flow.focusAsk.value?.target)
        assertEquals(1L, r.flow.focusAsk.value?.mealId)
    }

    @Test
    fun `the focus of a move is the heading of a page that opens and the door or row on a back`() = runTest {
        val r = opened()
        r.flow.openMeal(1, MealFrom.SEARCH)
        val search = r.detail()
        r.flow.back()
        r.flow.openList()
        r.flow.openMeal(1)
        val list = r.detail()
        assertNull(MealStack.focusOnMove(MealPage.Browse, MealPage.Browse), "no move no ask")
        assertEquals(MealFocusTarget.HEADING, MealStack.focusOnMove(MealPage.Root, MealPage.Browse)?.target)
        assertEquals(MealFocusTarget.DOOR, MealStack.focusOnMove(MealPage.Browse, MealPage.Root)?.target)
        assertEquals(MealFocusTarget.LIST_ROW, MealStack.focusOnMove(list, MealPage.Browse)?.target)
        assertEquals(MealFocusTarget.FOUND_ROW, MealStack.focusOnMove(search, MealPage.Root)?.target)
        assertNull(MealStack.focusOnMove(list, MealPage.Root), "a log that ends at the root has its own line, which takes focus")
    }

    @Test
    fun `an older write answering after a reset does not lower the busy of a newer plus`() = runTest {
        val r = opened()
        r.flow.openList()
        r.server.latency = { path -> if (path.startsWith("/api/food/days/")) 300L else 0L }
        r.flow.plus(1)
        runCurrent()
        r.add.open("2026-12-01")
        runCurrent()
        r.server.latency = { path -> if (path.startsWith("/api/food/days/")) 1000L else 0L }
        r.flow.openList()
        r.flow.plus(2)
        runCurrent()
        assertEquals(2L, r.flow.plusBusy.value)
        advanceTimeBy(350)
        runCurrent()
        assertEquals(2L, r.flow.plusBusy.value, "the answer of the first plus is of a flow that is gone")
        assertTrue(r.flow.busy.value)
        advanceUntilIdle()
        assertFalse(r.flow.busy.value)
    }

    @Test
    fun `a tap on the door counts as interaction so a late coach answer keeps the method after back`() = runTest {
        // A day with no planned meal: Beschrijven is the default while the coach is not known to be off.
        val backend = FoodBackend(day = ApiJson.encodeToString(FoodDay.serializer(), foodDay().copy(plannedMeals = emptyList())))
        backend.overrides["GET /api/food/meals"] = Answer(body = Fixtures.savedMealsList)
        val env = foodEnv(backend.server)
        val food = FoodStore(env)
        var coach: Boolean? = null
        val add = FoodAddStore(env, food, FakeScanner(access = CameraAccess.AUTHORIZED), { coach }, { null })
        food.open(null)
        add.open("2026-12-01")
        advanceUntilIdle()
        assertEquals(AddMethod.DESCRIBE, add.effectiveMethod())
        add.meals.openList()
        add.meals.back()
        assertEquals(MealPage.Root, add.meals.page.value)
        coach = false
        assertEquals(AddMethod.DESCRIBE, add.effectiveMethod(), "the coach answer came after she used the door")
    }

    @Test
    fun `a meal lost while its log runs leaves the page when the log then fails`() = runTest {
        val r = opened()
        r.flow.openMeal(1, MealFrom.SEARCH)
        val form = r.detail().form
        r.backend.overrides["POST /api/food/days/2026-12-01/meals"] = Answer(500, problem("INTERNAL"))
        r.server.latency = { path -> if (path.startsWith("/api/food/days/")) 300L else 0L }
        form.commit()
        runCurrent()
        r.serverLoses(1)
        r.store.reload()
        runCurrent()
        assertIs<MealPage.Detail>(r.flow.page.value, "a busy form is not left under the write")
        advanceUntilIdle()
        assertTrue(r.flow.page.value !is MealPage.Detail, "the page would stay blank")
        assertEquals("error.SAVED_MEAL_NOT_FOUND", r.flow.notice.value?.key)
    }

    @Test
    fun `typing the opening text of a stored eighth back shows the lines of the eighth that is sent`() = runTest {
        val r = editorRig { d -> d.copy(entries = d.entries.map { if (it.id == 23L) it.copy(portion = FoodPortion("stuk", grams = 120.0), count = 0.125, amount = 15.0) else it }) }
        r.food.openEditor(23)
        val form = assertNotNull(r.food.editor.value)
        val opening = form.fields.kcal.value
        form.setCount("2")
        assertTrue(form.fields.kcal.value != opening)
        form.setCount("0,13")
        assertEquals(opening, form.fields.kcal.value, "0,13 typed back is the stored 0,125: the lines are those of the opening")
    }

    // ---- the re-check of the app part (M1, M2, S1-S4, N1, N2) ----

    /** Eten stands on yesterday while the "+" sheet (opened from Vandaag) adds to today. */
    private fun TestScope.sheetFromAnotherDay(): Rig {
        val r = opened()
        r.food.previous()
        advanceUntilIdle()
        assertEquals("2026-11-30", r.food.date.value)
        assertEquals("2026-12-01", r.add.date.value)
        return r
    }

    @Test
    fun `a recent plus from a sheet on another day than Eten says so and its undo deletes the entry`() = runTest {
        val r = sheetFromAnotherDay()
        val items = (r.add.recent.state.value as LoadState.Data).value.items
        val item = items.first { r.add.canQuickAdd(it) }
        r.add.addRecent(items.indexOf(item), item)
        advanceUntilIdle()
        assertNotNull(r.add.result.value, "the line")
        assertNotNull(r.food.undo.value, "the undo")
        r.add.undoResult()
        advanceUntilIdle()
        assertEquals(listOf("/api/food/entries/99"), r.writes("DELETE", "/api/food/entries/").map { it.path }, "the undo acts on the entry by its id")
        assertNull(r.add.result.value)
    }

    @Test
    fun `a meal plus from a sheet on another day than Eten says so and its undo deletes every id`() = runTest {
        val r = sheetFromAnotherDay()
        r.flow.openList()
        r.flow.plus(1)
        advanceUntilIdle()
        assertEquals(MealPage.Root, r.flow.page.value)
        assertEquals(true, r.add.result.value?.meal)
        assertNotNull(r.food.undo.value)
        r.add.undoResult()
        advanceUntilIdle()
        assertEquals(listOf("/api/food/entries/911", "/api/food/entries/912", "/api/food/entries/913"), r.writes("DELETE", "/api/food/entries/").map { it.path })
    }

    @Test
    fun `Toevoegen from a sheet on another day than Eten says so and offers the undo`() = runTest {
        val r = sheetFromAnotherDay()
        r.flow.openMeal(1, MealFrom.SEARCH)
        r.detail().form.commit()
        advanceUntilIdle()
        assertEquals(MealPage.Root, r.flow.page.value)
        assertNotNull(r.add.result.value)
        assertNotNull(r.food.undo.value)
    }

    @Test
    fun `a log answered after the day on show changed since it was sent sets no line`() = runTest {
        val r = sheetFromAnotherDay()
        r.flow.openMeal(1, MealFrom.SEARCH)
        r.server.latency = { path -> if (path.startsWith("/api/food/days/")) 300L else 0L }
        r.detail().form.commit()
        runCurrent()
        r.food.next()
        advanceUntilIdle()
        assertNull(r.add.result.value)
        assertNull(r.food.undo.value)
    }

    @Test
    fun `a failed log after a day shift whose read fails too ends in an error and not in the old day under the new date`() = runTest {
        val r = opened()
        r.flow.openMeal(1, MealFrom.SEARCH)
        r.backend.overrides["POST /api/food/days/2026-12-01/meals"] = Answer(500, problem("INTERNAL"))
        r.backend.overrides["GET /api/food"] = Answer(500, problem("INTERNAL"))
        r.server.latency = { path -> if (path == "/api/food") 1000L else if (path.startsWith("/api/food/days/")) 300L else 0L }
        r.detail().form.commit()
        runCurrent()
        r.food.previous()
        advanceUntilIdle()
        assertEquals("2026-11-30", r.food.date.value)
        assertIs<LoadState.Error>(r.food.day.state.value)
    }

    @Test
    fun `a stale save whose re-read fails keeps the rows of the day for the next try`() = runTest {
        val r = opened()
        r.store.openSave(MealSlot.BREAKFAST)
        val form = r.form()
        form.setName("Ontbijt")
        r.backend.overrides["POST /api/food/meals"] = Answer(409, problem("MEAL_STALE"))
        r.backend.overrides["GET /api/food"] = Answer(500, problem("INTERNAL"))
        form.save {}
        advanceUntilIdle()
        assertNotNull(r.food.loaded(), "the day on show is the old one, not an error page")
        assertTrue(form.rows(r.food.loaded()).isNotEmpty())
    }

    @Test
    fun `a spent focus ask is cleared and an ask of another number is not`() = runTest {
        val r = opened()
        r.flow.openList()
        r.flow.back()
        val ask = assertNotNull(r.flow.focusAsk.value)
        assertEquals(MealFocusTarget.DOOR, ask.target)
        r.flow.focusTaken(ask.seq + 1)
        assertEquals(ask, r.flow.focusAsk.value, "a late call for an older ask leaves the newer one")
        r.flow.focusTaken(ask.seq)
        assertNull(r.flow.focusAsk.value)
    }

    @Test
    fun `a meal result in the docked panel asks for focus on the line and the sheet does not`() = runTest {
        val r = opened()
        r.flow.openList()
        r.flow.plus(1)
        advanceUntilIdle()
        assertEquals(MealFocusTarget.RESULT, r.flow.focusAsk.value?.target)
        val sheet = opened()
        sheet.flow.setSheetOpen(true)
        sheet.flow.openList()
        sheet.flow.plus(1)
        advanceUntilIdle()
        assertTrue(sheet.flow.focusAsk.value?.target != MealFocusTarget.RESULT, "a sheet shows the page natively")
    }

    @Test
    fun `a result takes the place of a notice at the root`() = runTest {
        val r = opened()
        r.serverList(r.meals().filter { it.id == 2L })
        r.store.reload()
        advanceUntilIdle()
        r.flow.openList()
        r.flow.openMeal(2)
        r.flow.openChange()
        r.backend.overrides["DELETE /api/food/meals/2"] = Answer(204, "")
        r.serverLoses(2)
        r.change().form.requestDelete()
        r.change().form.confirmDelete()
        advanceUntilIdle()
        assertEquals("food.deleted", r.flow.notice.value?.key)
        val items = (r.add.recent.state.value as LoadState.Data).value.items
        val item = items.first { r.add.canQuickAdd(it) }
        r.add.addRecent(items.indexOf(item), item)
        advanceUntilIdle()
        assertNotNull(r.add.result.value)
        assertNull(r.flow.notice.value, "one line at the root: the newest")
    }

    @Test
    fun `the day's deleted line shows only when no result and no notice stands at the root`() {
        val line = AddedLine("x", MealSlot.LUNCH, date = null)
        val notice = MealNotice("food.deleted", "x", error = false, seq = 1)
        assertTrue(MealStack.deletedShown(null, null))
        assertFalse(MealStack.deletedShown(line, null))
        assertFalse(MealStack.deletedShown(null, notice))
    }

    @Test
    fun `a log answered after the sheet closed and the list opened again leaves that list open`() = runTest {
        val r = opened()
        r.flow.openList()
        r.server.latency = { path -> if (path.startsWith("/api/food/days/")) 300L else 0L }
        r.flow.plus(1)
        runCurrent()
        r.add.sheetClosed()
        r.flow.openList()
        assertEquals(MealPage.Browse, r.flow.page.value)
        advanceUntilIdle()
        assertEquals(MealPage.Browse, r.flow.page.value, "the answer is of a flow that is gone")
    }

    @Test
    fun `a re-read that finds no meal closes a list left open to the root`() = runTest {
        val r = opened()
        r.flow.openList()
        r.backend.overrides["GET /api/food/meals"] = Answer(body = """{"meals":[]}""")
        r.food.tabSelected()
        advanceUntilIdle()
        assertEquals(MealPage.Root, r.flow.page.value)
    }

    // ---- the last re-check (M1 date of the line, S2, S3, N1) ----

    @Test
    fun `the day page draws a line without a day and a line of its own day and no other`() {
        val line = AddedLine("x", MealSlot.LUNCH, date = "2026-12-01")
        assertEquals(line, line.onDay("2026-12-01"))
        assertNull(line.onDay("2026-11-30"))
        val open = AddedLine("y", MealSlot.LUNCH, date = null)
        assertEquals(open, open.onDay("2026-11-30"))
        assertNull(null.onDay("2026-12-01"))
    }

    @Test
    fun `a recent plus to today while Eten stands on yesterday carries today and its undo carries it to the deleted line`() = runTest {
        val r = sheetFromAnotherDay()
        val items = (r.add.recent.state.value as LoadState.Data).value.items
        val item = items.first { r.add.canQuickAdd(it) }
        r.add.addRecent(items.indexOf(item), item)
        advanceUntilIdle()
        assertEquals("2026-12-01", r.food.added.value?.date)
        assertNull(r.food.added.value.onDay(r.food.date.value), "yesterday's page draws nothing")
        assertNotNull(r.add.result.value, "the root keeps its line")
        r.add.undoResult()
        advanceUntilIdle()
        assertEquals("2026-12-01", r.food.deleted.value?.date)
        assertNull(r.food.deleted.value.onDay(r.food.date.value))
    }

    @Test
    fun `a saved meal logged to today while Eten stands on yesterday carries today`() = runTest {
        val r = sheetFromAnotherDay()
        r.flow.openList()
        r.flow.plus(1)
        advanceUntilIdle()
        assertEquals("2026-12-01", r.food.added.value?.date)
        assertNull(r.food.added.value.onDay(r.food.date.value))
        assertNotNull(r.add.result.value)
    }

    @Test
    fun `a recent plus on the day on show carries that day and the page draws it`() = runTest {
        val r = opened()
        val items = (r.add.recent.state.value as LoadState.Data).value.items
        val item = items.first { r.add.canQuickAdd(it) }
        r.add.addRecent(items.indexOf(item), item)
        advanceUntilIdle()
        assertNotNull(r.food.added.value.onDay(r.food.date.value))
    }

    @Test
    fun `typing in the search field or the list filter drops an open focus ask`() = runTest {
        val r = opened()
        r.flow.openMeal(1, MealFrom.SEARCH)
        r.flow.back()
        assertEquals(MealFocusTarget.FOUND_ROW, r.flow.focusAsk.value?.target)
        r.add.setQuery("zz")
        assertNull(r.flow.focusAsk.value)
        r.flow.openList()
        r.flow.openMeal(1)
        r.flow.back()
        assertEquals(MealFocusTarget.LIST_ROW, r.flow.focusAsk.value?.target)
        r.flow.setFilter("zz")
        assertNull(r.flow.focusAsk.value)
    }

    @Test
    fun `an empty retry and an empty re-read ask the docked root title for focus and a sheet does not`() = runTest {
        val r = opened()
        r.flow.openList()
        r.backend.overrides["GET /api/food/meals"] = Answer(body = """{"meals":[]}""")
        r.food.tabSelected()
        advanceUntilIdle()
        assertEquals(MealFocusTarget.ROOT_HEADING, r.flow.focusAsk.value?.target)
        val s = opened()
        s.flow.setSheetOpen(true)
        s.flow.openList()
        s.backend.overrides["GET /api/food/meals"] = Answer(body = """{"meals":[]}""")
        s.flow.retryList()
        advanceUntilIdle()
        assertEquals(MealPage.Root, s.flow.page.value)
        assertTrue(s.flow.focusAsk.value?.target != MealFocusTarget.ROOT_HEADING, "the sheet has its own bar")
        val d = opened()
        d.flow.openList()
        d.backend.overrides["GET /api/food/meals"] = Answer(body = """{"meals":[]}""")
        d.flow.retryList()
        advanceUntilIdle()
        assertEquals(MealFocusTarget.ROOT_HEADING, d.flow.focusAsk.value?.target)
    }

    @Test
    fun `a list with a line of its own that closes by itself leaves the focus to that line`() = runTest {
        val r = opened()
        r.flow.openList()
        r.flow.openMeal(2)
        r.flow.openChange()
        val form = r.change().form
        r.backend.overrides["DELETE /api/food/meals/2"] = Answer(204, "")
        r.serverLoses(2)
        form.requestDelete()
        form.confirmDelete()
        advanceUntilIdle()
        assertNotNull(r.flow.notice.value)
        r.backend.overrides["GET /api/food/meals"] = Answer(body = """{"meals":[]}""")
        r.food.tabSelected()
        advanceUntilIdle()
        assertEquals(MealPage.Root, r.flow.page.value)
        assertNotNull(r.flow.notice.value)
        assertTrue(r.flow.focusAsk.value?.target != MealFocusTarget.ROOT_HEADING, "the line takes the focus")
    }

    @Test
    fun `a result that arrives while the list is open leaves the list's own notice`() = runTest {
        val r = opened()
        r.flow.openList()
        r.backend.overrides["POST /api/food/days/2026-12-01/meals"] = Answer(404, problem("SAVED_MEAL_NOT_FOUND"))
        r.flow.plus(1)
        advanceUntilIdle()
        assertEquals(MealPage.Browse, r.flow.page.value)
        assertNotNull(r.flow.notice.value)
        val items = (r.add.recent.state.value as LoadState.Data).value.items
        val item = items.first { r.add.canQuickAdd(it) }
        r.add.addRecent(items.indexOf(item), item)
        advanceUntilIdle()
        assertNotNull(r.add.result.value)
        assertNotNull(r.flow.notice.value, "the list's own line stays until she leaves the list")
    }

    private fun <T> assertSame(expected: T, actual: T?) = assertTrue(expected === actual, "not the same instance")
}
