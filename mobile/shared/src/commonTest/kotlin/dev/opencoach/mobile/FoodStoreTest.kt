package dev.opencoach.mobile

import dev.opencoach.mobile.api.FoodDay
import dev.opencoach.mobile.api.FoodSource
import dev.opencoach.mobile.api.FoodUnit
import dev.opencoach.mobile.api.MealSlot
import dev.opencoach.mobile.state.EditForm
import dev.opencoach.mobile.state.FoodStore
import dev.opencoach.mobile.state.LoadState
import dev.opencoach.mobile.text.FoodField
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The day page, the Vandaag row, planned meals, the incomplete toggle, Garmin items and the entry editor (ADR 0022 section 7). */
@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class FoodStoreTest {
    private fun TestScope.store(backend: FoodBackend, today: String = "2026-12-01") = FoodStore(foodEnv(backend.server, today = today))

    private fun FoodStore.day(): FoodDay = assertIs<LoadState.Data<FoodDay>>(day.state.value).value

    @Test
    fun `a pushed day does not take back a day a door asked for since`() = runTest {
        val store = store(FoodBackend())
        store.open(null)
        advanceUntilIdle()
        val visit = store.keepVisit()
        store.open("2026-11-28")
        store.showDay("2026-11-29")
        store.restore(visit)
        assertEquals("2026-11-29", store.date.value)
    }

    @Test
    fun `the Vandaag row reads today without a date`() = runTest {
        val backend = FoodBackend()
        val store = store(backend)
        store.reloadRow()
        advanceUntilIdle()
        assertEquals("GET /api/food", backend.server.seen.single().toString())
        assertEquals("", backend.server.seen.single().query)
        assertEquals(1430.0, assertIs<LoadState.Data<FoodDay>>(store.row.state.value).value.totals.kcal)
    }

    @Test
    fun `an error answer leaves the Vandaag row in its error state`() = runTest {
        val backend = FoodBackend(mutableMapOf("GET /api/food" to Answer(500, problem("INTERNAL"))))
        val store = store(backend)
        store.reloadRow()
        advanceUntilIdle()
        assertIs<LoadState.Error>(store.row.state.value)
    }

    @Test
    fun `the day page reads today without a date and another day with one`() = runTest {
        val backend = FoodBackend()
        val store = store(backend)
        store.open(null)
        advanceUntilIdle()
        assertEquals("", backend.server.seen.last().query)
        store.previous()
        advanceUntilIdle()
        assertEquals("2026-11-30", store.date.value)
        assertEquals("date=2026-11-30", backend.server.seen.last().query)
        store.next()
        advanceUntilIdle()
        assertEquals("2026-12-01", store.date.value)
        assertEquals("", backend.server.seen.last().query)
    }

    @Test
    fun `there is no day after today`() = runTest {
        val store = store(FoodBackend())
        store.open(null)
        advanceUntilIdle()
        assertFalse(store.canGoNext)
        store.next()
        assertEquals("2026-12-01", store.date.value)
        store.previous()
        assertTrue(store.canGoNext)
    }

    @Test
    fun `one tap on a planned meal posts one serving to its own slot and reads the day again`() = runTest {
        val backend = FoodBackend()
        val store = store(backend)
        store.open(null)
        advanceUntilIdle()
        val reads = backend.server.count("GET /api/food")
        val meal = store.day().plannedMeals.single { it.recipeName == "Linzensoep" }
        store.eatPlanned(meal)
        assertTrue(meal.key in store.busyPlanned.value)
        advanceUntilIdle()
        val body = backend.posts().single().obj()
        assertEquals("PLANNED", body.str("source"))
        assertEquals(40.0, body.num("plannedMealId"))
        assertEquals(1.0, body.num("servings"))
        assertEquals("DINNER", body.str("slot"))
        assertEquals("2026-12-01", body.str("date"))
        assertEquals("app://garmincoach", backend.posts().single().origin)
        assertTrue(backend.server.count("GET /api/food") > reads)
        assertEquals("Linzensoep", store.added.value?.name)
        assertEquals(MealSlot.DINNER, store.added.value?.slot)
        assertTrue(store.busyPlanned.value.isEmpty())
    }

    @Test
    fun `a planned meal without calories is never posted as one tap`() = runTest {
        val backend = FoodBackend()
        val store = store(backend)
        store.open(null)
        advanceUntilIdle()
        val meal = store.day().plannedMeals.single { it.recipeName == "Appelcake" }
        assertTrue(store.needsQuick(meal))
        store.eatPlanned(meal)
        advanceUntilIdle()
        assertTrue(backend.posts().isEmpty())
    }

    @Test
    fun `a planned meal that fails to save is marked and nothing is added`() = runTest {
        val backend = FoodBackend(mutableMapOf("POST /api/food/entries" to Answer(500, problem("INTERNAL"))))
        val store = store(backend)
        store.open(null)
        advanceUntilIdle()
        val meal = store.day().plannedMeals.single { it.recipeName == "Linzensoep" }
        store.eatPlanned(meal)
        advanceUntilIdle()
        assertEquals(setOf("p:40"), store.failedPlanned.value)
        assertNull(store.added.value)
        assertTrue(store.busyPlanned.value.isEmpty())
        // The retry is the same tap: the mark goes and the request goes out again.
        backend.overrides.remove("POST /api/food/entries")
        store.eatPlanned(meal)
        advanceUntilIdle()
        assertTrue(store.failedPlanned.value.isEmpty())
        assertEquals(2, backend.posts().size)
    }

    @Test
    fun `the incomplete toggle saves on tap and the day then says so`() = runTest {
        val backend = FoodBackend()
        val store = store(backend)
        store.open(null)
        advanceUntilIdle()
        store.setIncomplete(true)
        assertEquals(true, store.incompleteOverride.value)
        advanceUntilIdle()
        val put = backend.server.seen.single { it.method == "PUT" }
        assertEquals("/api/food/days/2026-12-01", put.path)
        assertEquals(true, (put.obj()["incomplete"] as kotlinx.serialization.json.JsonPrimitive).content.toBoolean())
        assertTrue(store.day().incomplete)
        assertNull(store.incompleteOverride.value)
        assertFalse(store.incompleteFailed.value)
    }

    @Test
    fun `a failed incomplete toggle reverts and says it was not saved`() = runTest {
        val backend = FoodBackend(mutableMapOf("PUT /api/food/days/2026-12-01" to Answer(500, problem("INTERNAL"))))
        val store = store(backend)
        store.open(null)
        advanceUntilIdle()
        store.setIncomplete(true)
        advanceUntilIdle()
        assertNull(store.incompleteOverride.value)
        assertTrue(store.incompleteFailed.value)
        assertFalse(store.day().incomplete)
    }

    @Test
    fun `hiding a Garmin item patches only hidden and reads the day again`() = runTest {
        val backend = FoodBackend()
        val store = store(backend)
        store.open(null)
        advanceUntilIdle()
        val item = store.day().entries.first { it.source == FoodSource.GARMIN && !it.hidden }
        val reads = backend.server.count("GET /api/food")
        store.hideGarmin(item, true)
        advanceUntilIdle()
        val patch = backend.server.seen.single { it.method == "PATCH" }
        assertEquals("/api/food/entries/${item.id}", patch.path)
        assertEquals(setOf("hidden"), patch.obj().keys)
        assertTrue(backend.server.count("GET /api/food") > reads)
    }

    @Test
    fun `a Garmin item that fails to hide is marked`() = runTest {
        val backend = FoodBackend()
        val store = store(backend)
        store.open(null)
        advanceUntilIdle()
        val item = store.day().entries.first { it.source == FoodSource.GARMIN && !it.hidden }
        backend.overrides["PATCH /api/food/entries/${item.id}"] = Answer(500, problem("INTERNAL"))
        store.hideGarmin(item, true)
        advanceUntilIdle()
        assertEquals(setOf(item.id), store.hideFailed.value)
    }

    @Test
    fun `a Garmin item has no editor and an own entry has one`() = runTest {
        val store = store(FoodBackend())
        store.open(null)
        advanceUntilIdle()
        assertFalse(store.openEditor(51))
        assertNull(store.editor.value)
        assertFalse(store.openEditor(9999))
        assertTrue(store.openEditor(21))
        assertEquals(EditForm.Kind.OFF, store.editor.value?.kind)
        assertEquals(EditForm.Kind.RECIPE, run { store.closeEditor(); store.openEditor(26); store.editor.value?.kind })
        assertEquals(EditForm.Kind.FREE, run { store.closeEditor(); store.openEditor(25); store.editor.value?.kind })
    }

    @Test
    fun `changing the amount of an Open Food Facts entry sends the new amount and unit and reads the day again`() = runTest {
        val backend = FoodBackend()
        val store = store(backend)
        store.open(null)
        advanceUntilIdle()
        store.openEditor(21)
        val form = assertNotNull(store.editor.value)
        assertFalse(form.dirty.value)
        form.fields.amount.value = "100"
        form.touched()
        assertTrue(form.dirty.value)
        var done = false
        form.save { done = true }
        advanceUntilIdle()
        val patch = backend.server.seen.single { it.method == "PATCH" }
        assertEquals("/api/food/entries/21", patch.path)
        assertEquals(100.0, patch.obj().num("amount"))
        assertEquals("g", patch.obj().str("unit"))
        assertEquals(375.0, patch.obj().num("kcal"))
        assertTrue(done)
    }

    @Test
    fun `a quick entry has no amount and its edit sends the four nutrition values together`() = runTest {
        val backend = FoodBackend()
        val store = store(backend)
        store.open(null)
        advanceUntilIdle()
        store.openEditor(29)
        val form = assertNotNull(store.editor.value)
        assertTrue(form.quick)
        form.fields.amount.value = "999"
        form.fields.kcal.value = "120"
        form.fields.protein.value = "5"
        form.save {}
        advanceUntilIdle()
        val body = backend.server.seen.single { it.method == "PATCH" }.obj()
        assertEquals(1.0, body.num("amount"))
        assertEquals("serving", body.str("unit"))
        assertEquals(120.0, body.num("kcal"))
        assertEquals(5.0, body.num("proteinG"))
        assertTrue(body.keys.containsAll(setOf("proteinG", "carbsG", "fatG")), "null macros are sent as null, not left out")
        assertNull(body.num("carbsG"))
    }

    @Test
    fun `an Open Food Facts entry in servings loads its product before the editor opens`() = runTest {
        val day = foodDay().let { d -> d.copy(entries = d.entries.map { if (it.id == 27L) it.copy(unit = FoodUnit.SERVING, amount = 1.0) else it }) }
        val backend = FoodBackend(day = dev.opencoach.mobile.api.ApiJson.encodeToString(FoodDay.serializer(), day))
        val store = store(backend)
        store.open(null)
        advanceUntilIdle()
        assertTrue(store.openEditor(27))
        advanceUntilIdle()
        assertEquals("/api/food/products/barcode/8710400000035", backend.server.seen.last { it.path.startsWith("/api/food/products") }.path)
        val form = assertNotNull(store.editor.value)
        assertEquals(listOf(FoodUnit.G, FoodUnit.SERVING), form.units)
        assertEquals("1 bakje (150 g)", form.entry.servingLabel)
    }

    @Test
    fun `an Open Food Facts entry in servings whose product cannot be loaded shows the error and no editor`() = runTest {
        val day = foodDay().let { d -> d.copy(entries = d.entries.map { if (it.id == 27L) it.copy(unit = FoodUnit.SERVING, amount = 1.0) else it }) }
        val backend = FoodBackend(mutableMapOf("GET /api/food/products/barcode/8710400000035" to Answer(502, problem("FOOD_SOURCE_UNAVAILABLE"))), day = dev.opencoach.mobile.api.ApiJson.encodeToString(FoodDay.serializer(), day))
        val store = store(backend)
        store.open(null)
        advanceUntilIdle()
        store.openEditor(27)
        advanceUntilIdle()
        assertNull(store.editor.value)
        assertEquals("FOOD_SOURCE_UNAVAILABLE", store.editorError.value?.code)
    }

    @Test
    fun `an entry deleted from the day still on screen while she pages on is named on its own day`() = runTest {
        val backend = FoodBackend()
        val store = store(backend)
        store.open(null)
        advanceUntilIdle()
        val entryDay = assertNotNull(store.loaded()).date
        backend.server.latency = { path -> if (path == "/api/food") 500L else 0L }
        store.previous()
        assertTrue(store.openEditor(29), "the old day is still on screen")
        assertNotNull(store.editor.value).delete {}
        advanceUntilIdle()
        assertTrue(store.date.value != entryDay)
        assertEquals(entryDay, store.deleted.value?.date)
    }

    @Test
    fun `a recipe entry edits servings only`() = runTest {
        val backend = FoodBackend()
        val store = store(backend)
        store.open(null)
        advanceUntilIdle()
        store.openEditor(26)
        val form = assertNotNull(store.editor.value)
        form.servings.value = "1,5"
        form.save {}
        advanceUntilIdle()
        val body = backend.server.seen.single { it.method == "PATCH" }.obj()
        assertEquals(1.5, body.num("servings"))
        assertEquals("serving", body.str("unit"))
        assertEquals("r-pompoensoep", body.str("recipeId"))
    }

    @Test
    fun `an edit that breaks S1 sends nothing and shows the field line`() = runTest {
        val backend = FoodBackend()
        val store = store(backend)
        store.open(null)
        advanceUntilIdle()
        store.openEditor(25)
        val form = assertNotNull(store.editor.value)
        form.fields.kcal.value = "3500"
        form.save {}
        advanceUntilIdle()
        assertTrue(backend.server.seen.none { it.method == "PATCH" })
        assertEquals("error.INVALID_NUTRITION.kcal", form.fieldErrors.value[FoodField.KCAL])
    }

    @Test
    fun `the server naming a field puts its line under that field`() = runTest {
        val backend = FoodBackend()
        val store = store(backend)
        store.open(null)
        advanceUntilIdle()
        store.openEditor(25)
        val form = assertNotNull(store.editor.value)
        backend.overrides["PATCH /api/food/entries/25"] = invalid("macros")
        form.save {}
        advanceUntilIdle()
        assertEquals(mapOf(FoodField.MACROS to "error.INVALID_NUTRITION.macros"), form.fieldErrors.value)
        assertNull(form.general.value)
    }

    @Test
    fun `an entry that is no longer there closes the editor path and reads the day again`() = runTest {
        val backend = FoodBackend()
        val store = store(backend)
        store.open(null)
        advanceUntilIdle()
        store.openEditor(25)
        val form = assertNotNull(store.editor.value)
        backend.overrides["PATCH /api/food/entries/25"] = Answer(404, problem("ENTRY_NOT_FOUND"))
        val reads = backend.server.count("GET /api/food")
        var done = false
        form.save { done = true }
        advanceUntilIdle()
        assertTrue(form.gone.value)
        assertEquals("error.ENTRY_NOT_FOUND", form.general.value)
        assertFalse(done)
        assertTrue(backend.server.count("GET /api/food") > reads)
    }

    @Test
    fun `deleting an entry sends DELETE and keeps its name for the polite line`() = runTest {
        val backend = FoodBackend()
        val store = store(backend)
        store.open(null)
        advanceUntilIdle()
        store.openEditor(23)
        val form = assertNotNull(store.editor.value)
        var done = false
        form.delete { done = true }
        advanceUntilIdle()
        assertEquals("/api/food/entries/23", backend.server.seen.single { it.method == "DELETE" }.path)
        assertEquals("Banaan", store.deleted.value?.name)
        assertEquals(MealSlot.BREAKFAST, store.deleted.value?.slot)
        assertTrue(done)
    }

    @Test
    fun `deleting an entry that is already gone closes like a save would`() = runTest {
        val backend = FoodBackend(mutableMapOf("DELETE /api/food/entries/23" to Answer(404, problem("ENTRY_NOT_FOUND"))))
        val store = store(backend)
        store.open(null)
        advanceUntilIdle()
        store.openEditor(23)
        var done = false
        assertNotNull(store.editor.value).delete { done = true }
        advanceUntilIdle()
        assertTrue(done)
        assertNull(store.deleted.value)
    }

    @Test
    fun `an INVALID_SOURCE answer is the line above the commit`() = runTest {
        val backend = FoodBackend()
        val store = store(backend)
        store.open(null)
        advanceUntilIdle()
        store.openEditor(25)
        val form = assertNotNull(store.editor.value)
        backend.overrides["PATCH /api/food/entries/25"] = Answer(400, problem("INVALID_SOURCE"))
        form.save {}
        advanceUntilIdle()
        assertEquals("error.INVALID_SOURCE", form.general.value)
        assertTrue(form.fieldErrors.value.isEmpty())
    }

    @Test
    fun `the target history reads eight weeks`() = runTest {
        val backend = FoodBackend()
        val store = store(backend)
        store.history.reload()
        advanceUntilIdle()
        assertEquals("weeks=8", backend.server.seen.single().query)
        assertEquals(56, assertIs<LoadState.Data<dev.opencoach.mobile.api.TargetHistory>>(store.history.state.value).value.days.size)
    }

    @Test
    fun `an entry of another unit keeps its serving amount in English too`() = runTest {
        val backend = FoodBackend()
        val env = foodEnv(backend.server, lang = dev.opencoach.mobile.i18n.Lang.EN)
        val store = FoodStore(env)
        store.open(null)
        advanceUntilIdle()
        store.openEditor(25)
        assertEquals("40", assertNotNull(store.editor.value).fields.amount.value)
        assertEquals(FoodUnit.G, assertNotNull(store.editor.value).fields.unit.value)
    }
}

/** F13, S1 and M5: the server's today, and the editor lookup of an Open Food Facts entry in servings. */
@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class FoodEditorLookupTest {
    private fun servingDay(): String {
        val day = foodDay().let { d -> d.copy(entries = d.entries.map { if (it.id == 27L || it.id == 28L) it.copy(unit = FoodUnit.SERVING, amount = 1.0) else it }) }
        return dev.opencoach.mobile.api.ApiJson.encodeToString(FoodDay.serializer(), day)
    }

    private fun TestScope.store(backend: FoodBackend) = FoodStore(foodEnv(backend.server))

    @Test
    fun `the day page today is the date the server answers and not the device date`() = runTest {
        val tomorrow = Fixtures.foodDay.replace("\"date\": \"2026-12-01\"", "\"date\": \"2026-12-02\"")
        val store = store(FoodBackend(day = tomorrow))
        store.open(null)
        advanceUntilIdle()
        assertEquals("2026-12-02", store.date.value)
        assertEquals("2026-12-02", store.today())
        assertFalse(store.canGoNext)
        store.previous()
        assertTrue(store.canGoNext)
    }

    @Test
    fun `an answer that arrives late for an earlier entry never replaces the editor of the later one`() = runTest {
        val backend = FoodBackend(day = servingDay())
        backend.server.latency = { if (it.endsWith("0035")) 500L else 10L }
        val store = store(backend)
        store.open(null)
        advanceUntilIdle()
        store.openEditor(27)
        store.openEditor(28)
        advanceUntilIdle()
        assertEquals(28L, assertNotNull(store.editor.value).entry.id)
        assertEquals(28L, store.editorRequested.value)
    }

    @Test
    fun `a day reload while the product loads does not start a second lookup`() = runTest {
        val backend = FoodBackend(day = servingDay())
        backend.server.latency = { if (it.contains("barcode")) 500L else 0L }
        val store = store(backend)
        store.open(null)
        advanceUntilIdle()
        store.openEditor(27)
        assertEquals(27L, store.editorRequested.value)
        assertNull(store.editor.value)
        store.day.reload()
        store.openEditor(27)
        advanceUntilIdle()
        assertEquals(1, backend.server.seen.count { it.path.contains("barcode") })
        assertNotNull(store.editor.value)
    }

    @Test
    fun `closing the editor while its product loads drops the answer`() = runTest {
        val backend = FoodBackend(day = servingDay())
        backend.server.latency = { if (it.contains("barcode")) 500L else 0L }
        val store = store(backend)
        store.open(null)
        advanceUntilIdle()
        store.openEditor(27)
        store.closeEditor()
        advanceUntilIdle()
        assertNull(store.editor.value)
        assertNull(store.editorRequested.value)
    }
}
