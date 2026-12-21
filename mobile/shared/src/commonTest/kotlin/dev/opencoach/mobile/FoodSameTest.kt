package dev.opencoach.mobile

import dev.opencoach.mobile.api.ApiJson
import dev.opencoach.mobile.api.FoodDay
import dev.opencoach.mobile.api.FoodRecentItem
import dev.opencoach.mobile.api.FoodSource
import dev.opencoach.mobile.api.FoodUnit
import dev.opencoach.mobile.api.MealSlot
import dev.opencoach.mobile.api.PlannedMealItem
import dev.opencoach.mobile.i18n.Lang
import dev.opencoach.mobile.state.AddedLine
import dev.opencoach.mobile.state.FoodAddStore
import dev.opencoach.mobile.state.FoodStore
import dev.opencoach.mobile.text.FoodText
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** D75 / ADR 0022 F20: "Gisteren ... Ook vandaag" (when the row shows, copy, undo, 409) and the one-tap "+" of "Eerder toegevoegd". */
@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class FoodSameTest {
    private val yesterday = "date=2026-11-30"
    private val breakfastClock = 7 * 60 + 40

    /** Today = [today] (food-empty by default), yesterday = [past]; the copy and the deletes answer as [overrides] say. */
    private class Rig(val food: FoodStore, val add: FoodAddStore)

    private class SameBackend(
        var today: String = Fixtures.foodEmpty,
        var past: String = Fixtures.foodSameYesterday,
        var pastAnswer: Answer? = null,
        var copy: Answer = Answer(201, Fixtures.foodCopy),
        val deletes: MutableMap<Long, Answer> = mutableMapOf(),
    ) {
        val server = PlanServer { method, path, query, _ ->
            when {
                method == "GET" && path == "/api/food" -> if (query == "date=2026-11-30") pastAnswer ?: Answer(body = past) else Answer(body = today)
                method == "GET" && path == "/api/food/recent" -> Answer(body = Fixtures.foodRecent)
                method == "GET" && path == "/api/food/portions" -> Answer(body = Fixtures.foodPortions)
                method == "POST" && path == "/api/food/days/2026-12-01/copy" -> copy
                method == "POST" && path == "/api/food/entries" -> Answer(201, """{"id":99,"slot":"BREAKFAST","source":"QUICK","name":"x","amount":1,"unit":"serving","kcal":1}""")
                method == "DELETE" && path.startsWith("/api/food/entries/") -> deletes[path.substringAfterLast('/').toLong()] ?: Answer(204, "")
                else -> Answer(404, problem("NOT_IN_TEST"))
            }
        }
        fun reads(query: String) = server.seen.count { it.method == "GET" && it.path == "/api/food" && it.query == query }
        fun deleted() = server.seen.filter { it.method == "DELETE" }.map { it.path.substringAfterLast('/').toLong() }
        fun copies() = server.seen.filter { it.method == "POST" && it.path.endsWith("/copy") }
    }

    private fun TestScope.open(backend: SameBackend, minute: Int = breakfastClock): FoodStore {
        val food = FoodStore(foodEnv(backend.server, minute = minute))
        food.open(null)
        advanceUntilIdle()
        return food
    }

    private fun day(json: String): FoodDay = ApiJson.decodeFromString(FoodDay.serializer(), json)

    // ---- when the row shows ----

    @Test
    fun `an empty breakfast shows the row with yesterdays names and kcal at 07-40`() = runTest {
        val food = open(SameBackend())
        val rows = food.copyRows(food.loaded() ?: error("no day"))
        assertEquals(listOf(MealSlot.BREAKFAST), rows.map { it.slot })
        assertEquals("Griekse yoghurt 10% en Granola", FoodText.copyNames(rows.single().entries, Lang.NL))
        assertEquals(320.0, rows.single().kcal)
    }

    @Test
    fun `yesterday is read once per visit and again on a pull`() = runTest {
        val backend = SameBackend()
        val food = open(backend)
        food.reloadAll()
        advanceUntilIdle()
        assertEquals(1, backend.reads(yesterday))
        food.pull()
        advanceUntilIdle()
        assertEquals(2, backend.reads(yesterday))
    }

    @Test
    fun `yesterday is not read when no slot can show a row`() = runTest {
        // The full day has breakfast logged and no other slot has started at 07:40.
        val backend = SameBackend(today = Fixtures.foodDay)
        val food = open(backend)
        assertEquals(0, backend.reads(yesterday))
        assertTrue(food.copyRows(food.loaded() ?: error("no day")).isEmpty())
    }

    @Test
    fun `the slot start times decide which rows show with the injected clock`() {
        val today = day(Fixtures.foodEmpty).copy(plannedMeals = emptyList())
        val past = day(Fixtures.foodPast)
        fun slotsAt(minute: Int) = FoodText.copyRows(today, past, minute).map { it.slot }
        assertEquals(listOf(MealSlot.BREAKFAST), slotsAt(10 * 60 + 29))
        assertEquals(listOf(MealSlot.BREAKFAST, MealSlot.LUNCH), slotsAt(10 * 60 + 30))
        assertEquals(listOf(MealSlot.BREAKFAST, MealSlot.LUNCH), slotsAt(14 * 60 + 59))
        assertEquals(listOf(MealSlot.BREAKFAST, MealSlot.LUNCH, MealSlot.SNACK), slotsAt(15 * 60))
        assertEquals(listOf(MealSlot.BREAKFAST, MealSlot.LUNCH, MealSlot.SNACK), slotsAt(16 * 60 + 59))
        assertEquals(listOf(MealSlot.BREAKFAST, MealSlot.LUNCH, MealSlot.DINNER, MealSlot.SNACK), slotsAt(17 * 60))
    }

    @Test
    fun `a planned meal in the slot wins over the copy row`() {
        val past = day(Fixtures.foodPast)
        val planned = day(Fixtures.foodEmpty) // an unlogged planned DINNER
        assertTrue(FoodText.copyRows(planned, past, 18 * 60).none { it.slot == MealSlot.DINNER })
        val fixed = planned.copy(plannedMeals = listOf(PlannedMealItem(fixedMealId = "fm-1", slot = MealSlot.BREAKFAST, recipeName = "Vast ontbijt", kcalPerServing = 300.0)))
        assertTrue(FoodText.copyRows(fixed, past, 8 * 60).none { it.slot == MealSlot.BREAKFAST })
        val logged = fixed.copy(plannedMeals = fixed.plannedMeals.map { it.copy(logged = true) })
        assertEquals(MealSlot.BREAKFAST, FoodText.copyRows(logged, past, 8 * 60).first().slot)
    }

    @Test
    fun `a slot that holds an entry has no row`() {
        val past = day(Fixtures.foodPast)
        val full = day(Fixtures.foodDay)
        assertTrue(FoodText.copyRows(full, past, 12 * 60).none { it.slot == MealSlot.BREAKFAST || it.slot == MealSlot.LUNCH })
    }

    @Test
    fun `yesterday with only Garmin hidden or invalid items shows nothing`() {
        val today = day(Fixtures.foodEmpty)
        val garminOnly = day(Fixtures.foodGarmin).let { it.copy(entries = it.entries.map { e -> e.copy(date = "2026-11-30", slot = MealSlot.BREAKFAST) }) }
        assertTrue(garminOnly.entries.all { it.source == FoodSource.GARMIN })
        assertTrue(FoodText.copyRows(today, garminOnly, 8 * 60).isEmpty())
        val past = day(Fixtures.foodSameYesterday)
        val skipped = past.copy(entries = past.entries.filter { it.source != FoodSource.GARMIN }.map { it.copy(hidden = true) })
        assertTrue(FoodText.copyRows(today, skipped, 8 * 60).isEmpty())
        val invalid = past.copy(entries = past.entries.filter { it.source != FoodSource.GARMIN }.map { it.copy(invalid = true) })
        assertTrue(FoodText.copyRows(today, invalid, 8 * 60).isEmpty())
    }

    @Test
    fun `the row stays away when the read of yesterday fails`() = runTest {
        val food = open(SameBackend(pastAnswer = Answer(500, problem("INTERNAL"))))
        assertTrue(food.copyRows(food.loaded() ?: error("no day")).isEmpty())
    }

    @Test
    fun `another day than today has no row`() = runTest {
        val backend = SameBackend()
        val food = open(backend)
        food.previous()
        advanceUntilIdle()
        assertTrue(food.copyRows(food.loaded() ?: error("no day")).isEmpty())
    }

    @Test
    fun `more than three names become the first three and the rest`() {
        val past = day(Fixtures.foodPast)
        val five = (1..5).map { past.entries.first().copy(id = it.toLong(), name = "Item $it") }
        assertEquals("Item 1, Item 2, Item 3 en 2 andere", FoodText.copyNames(five, Lang.NL))
        assertEquals("Item 1", FoodText.copyNames(listOf(five[0], five[0].copy(id = 7)), Lang.NL))
        assertEquals("Item 1 and Item 2", FoodText.copyNames(five.take(2), Lang.EN))
    }

    // ---- copy, undo, 409 ----

    @Test
    fun `one tap posts from and slot then reads the day and says what was added with an undo`() = runTest {
        val backend = SameBackend()
        val food = open(backend)
        val row = food.copyRows(food.loaded() ?: error("no day")).single()
        backend.today = Fixtures.foodSameAfter
        food.copyYesterday(row)
        advanceUntilIdle()
        val post = backend.copies().single()
        assertEquals("/api/food/days/2026-12-01/copy", post.path)
        assertEquals("2026-11-30", post.obj().str("from"))
        assertEquals("BREAKFAST", post.obj().str("slot"))
        assertEquals(AddedLine("Griekse yoghurt 10% en Granola", MealSlot.BREAKFAST, date = "2026-12-01"), food.added.value)
        assertEquals(listOf(902L, 903L), food.undo.value?.ids)
        assertTrue(food.undo.value?.line === food.added.value)
        assertEquals(2, food.loaded()?.entries?.count { it.slot == MealSlot.BREAKFAST })
    }

    @Test
    fun `undo deletes every returned id then reads the day and says what was removed`() = runTest {
        val backend = SameBackend()
        val food = open(backend)
        val row = food.copyRows(food.loaded() ?: error("no day")).single()
        food.copyYesterday(row)
        advanceUntilIdle()
        food.undo()
        advanceUntilIdle()
        assertEquals(listOf(902L, 903L), backend.deleted())
        assertEquals(AddedLine("Griekse yoghurt 10% en Granola", MealSlot.BREAKFAST, date = "2026-12-01"), food.deleted.value)
        assertNull(food.added.value)
        assertNull(food.undo.value)
    }

    @Test
    fun `a 404 on undo counts as done`() = runTest {
        val backend = SameBackend(deletes = mutableMapOf(902L to Answer(404, problem("ENTRY_NOT_FOUND"))))
        val food = open(backend)
        food.copyYesterday(food.copyRows(food.loaded() ?: error("no day")).single())
        advanceUntilIdle()
        food.undo()
        advanceUntilIdle()
        assertEquals(listOf(902L, 903L), backend.deleted())
        assertNotNull(food.deleted.value)
        assertNull(food.undo.value)
    }

    @Test
    fun `a failed undo keeps the ids that are left and the retry deletes only those`() = runTest {
        val backend = SameBackend(deletes = mutableMapOf(903L to Answer(500, problem("INTERNAL"))))
        val food = open(backend)
        food.copyYesterday(food.copyRows(food.loaded() ?: error("no day")).single())
        advanceUntilIdle()
        food.undo()
        advanceUntilIdle()
        assertEquals(listOf(903L), food.undo.value?.ids)
        assertTrue(food.undo.value?.failed == true)
        assertNotNull(food.added.value)
        backend.deletes.clear()
        food.undo()
        advanceUntilIdle()
        assertEquals(listOf(902L, 903L, 903L), backend.deleted())
        assertNull(food.undo.value)
        assertNotNull(food.deleted.value)
    }

    @Test
    fun `a 409 COPY_STALE says so under the slot and reads the day again`() = runTest {
        val backend = SameBackend(copy = Answer(409, problem("COPY_STALE")))
        val food = open(backend)
        val reads = backend.reads("")
        food.copyYesterday(food.copyRows(food.loaded() ?: error("no day")).single())
        advanceUntilIdle()
        assertEquals(MealSlot.BREAKFAST, food.copyStale.value)
        assertEquals(reads + 1, backend.reads(""))
        assertNull(food.added.value)
        assertNull(food.undo.value)
        assertFalse(MealSlot.BREAKFAST in food.copyFailed.value)
    }

    @Test
    fun `any other failure of the copy marks the slot for a retry`() = runTest {
        val backend = SameBackend(copy = Answer(500, problem("INTERNAL")))
        val food = open(backend)
        food.copyYesterday(food.copyRows(food.loaded() ?: error("no day")).single())
        advanceUntilIdle()
        assertTrue(MealSlot.BREAKFAST in food.copyFailed.value)
        assertNull(food.copyStale.value)
        assertNull(food.undo.value)
    }

    @Test
    fun `a newer result line ends the undo and a later undo deletes nothing`() = runTest {
        val backend = SameBackend()
        val food = open(backend)
        food.copyYesterday(food.copyRows(food.loaded() ?: error("no day")).single())
        advanceUntilIdle()
        food.added(AddedLine("Koekje", MealSlot.SNACK, date = "2026-12-01"))
        advanceUntilIdle()
        assertNull(food.undo.value)
        food.undo()
        advanceUntilIdle()
        assertTrue(backend.deleted().isEmpty())
    }

    @Test
    fun `another day or a new visit ends the undo`() = runTest {
        val backend = SameBackend()
        val food = open(backend)
        food.copyYesterday(food.copyRows(food.loaded() ?: error("no day")).single())
        advanceUntilIdle()
        assertNotNull(food.undo.value)
        food.previous()
        advanceUntilIdle()
        assertNull(food.undo.value)
        assertNull(food.added.value)
    }

    @Test
    fun `a second tap while the copy runs posts nothing more`() = runTest {
        val backend = SameBackend()
        val food = open(backend)
        val row = food.copyRows(food.loaded() ?: error("no day")).single()
        food.copyYesterday(row)
        food.copyYesterday(row)
        advanceUntilIdle()
        assertEquals(1, backend.copies().size)
    }

    @Test
    fun `a slot whose only entry is a visible Garmin item has no row but a hidden or invalid one does`() {
        val past = day(Fixtures.foodPast)
        val garmin = day(Fixtures.foodGarmin).entries.first { it.source == FoodSource.GARMIN }.copy(slot = MealSlot.BREAKFAST, hidden = false, invalid = false)
        // OpenCoach intake: the Garmin item is not shown in the slot group but the server still counts it for the copy.
        val today = day(Fixtures.foodEmpty).copy(intakeSource = dev.opencoach.mobile.api.IntakeSource.GARMINCOACH, plannedMeals = emptyList(), entries = listOf(garmin))
        assertTrue(FoodText.slotGroups(today).none { it.slot == MealSlot.BREAKFAST }, "the group is empty")
        assertTrue(FoodText.copySlots(today, 8 * 60).none { it == MealSlot.BREAKFAST })
        assertTrue(FoodText.copyRows(today, past, 8 * 60).none { it.slot == MealSlot.BREAKFAST })
        val hidden = today.copy(entries = listOf(garmin.copy(hidden = true)))
        assertTrue(FoodText.copySlots(hidden, 8 * 60).contains(MealSlot.BREAKFAST))
        val invalid = today.copy(entries = listOf(garmin.copy(invalid = true)))
        assertTrue(FoodText.copySlots(invalid, 8 * 60).contains(MealSlot.BREAKFAST))
    }

    @Test
    fun `a copy row without a known kcal has no sum and shows a dash`() {
        val past = day(Fixtures.foodPast)
        val e = past.entries.first { FoodText.copyable(it) }.copy(kcal = null)
        val kcal = dev.opencoach.mobile.text.CopyRow(MealSlot.BREAKFAST, listOf(e)).kcal
        assertNull(kcal)
        assertEquals(dev.opencoach.mobile.format.DASH, FoodText.kcalText(kcal, Lang.NL))
    }

    @Test
    fun `the result line names the created entries and not the preview`() = runTest {
        val created = """{ "entries": [ { "id": 950, "date": "2026-12-01", "slot": "BREAKFAST", "source": "QUICK", "name": "Alleen dit", "amount": 1, "unit": "serving", "kcal": 50, "editable": true, "hidden": false, "invalid": false } ] }"""
        val backend = SameBackend(copy = Answer(201, created))
        val food = open(backend)
        food.copyYesterday(food.copyRows(food.loaded() ?: error("no day")).single())
        advanceUntilIdle()
        assertEquals(AddedLine("Alleen dit", MealSlot.BREAKFAST, date = "2026-12-01"), food.added.value)
        assertEquals(listOf(950L), food.undo.value?.ids)
    }

    @Test
    fun `a tap after the copy answered and before the day reloads posts nothing and keeps the line and the undo`() = runTest {
        val backend = SameBackend()
        val food = open(backend)
        val row = food.copyRows(food.loaded() ?: error("no day")).single()
        backend.today = Fixtures.foodSameAfter
        // The reload of the day answers late: between the 201 and that answer the old empty day is still on show.
        backend.server.latency = { path -> if (path == "/api/food") 500L else 0L }
        food.copyYesterday(row)
        testScheduler.advanceTimeBy(100)
        testScheduler.runCurrent()
        assertEquals(1, backend.copies().size)
        assertNotNull(food.undo.value, "the 201 has answered")
        assertTrue(MealSlot.BREAKFAST in food.copying.value, "the slot stays busy until the day reloads")
        food.copyYesterday(row)
        advanceUntilIdle()
        assertEquals(1, backend.copies().size)
        assertNotNull(food.added.value)
        assertEquals(listOf(902L, 903L), food.undo.value?.ids)
        assertNull(food.copyStale.value)
        assertTrue(food.copying.value.isEmpty(), "released once the day shows the copied entries")
        assertEquals(2, food.loaded()?.entries?.count { it.slot == MealSlot.BREAKFAST })
    }

    @Test
    fun `the slot is released when the reload after the copy fails`() = runTest {
        val backend = SameBackend()
        val food = open(backend)
        val row = food.copyRows(food.loaded() ?: error("no day")).single()
        val inner = backend.server.handler
        backend.server.handler = { m, p, q, b -> if (m == "GET" && p == "/api/food" && q == "") Answer(500, problem("INTERNAL")) else inner(m, p, q, b) }
        food.copyYesterday(row)
        advanceUntilIdle()
        assertTrue(food.copying.value.isEmpty())
        assertNotNull(food.undo.value)
    }

    @Test
    fun `the undo of a copy hands focus back to that slot and a plus undo does not`() = runTest {
        val backend = SameBackend()
        val food = open(backend)
        food.copyYesterday(food.copyRows(food.loaded() ?: error("no day")).single())
        advanceUntilIdle()
        assertNull(food.copyFocus.value)
        food.undo()
        advanceUntilIdle()
        assertEquals(MealSlot.BREAKFAST, food.copyFocus.value)
        food.copyFocusTaken()
        assertNull(food.copyFocus.value)
        food.added(AddedLine("Koekje", MealSlot.SNACK, date = "2026-12-01"), listOf(77L))
        food.undo()
        advanceUntilIdle()
        assertNull(food.copyFocus.value)
    }

    // ---- "Eerder toegevoegd": the one-tap "+" ----

    private fun TestScope.addRig(backend: SameBackend, date: String = "2026-12-01", minute: Int = breakfastClock): Rig {
        val env = foodEnv(backend.server, minute = minute)
        val food = FoodStore(env)
        val add = FoodAddStore(env, food)
        food.open(date.takeIf { it != "2026-12-01" })
        advanceUntilIdle()
        add.open(date)
        advanceUntilIdle()
        return Rig(food, add)
    }

    private fun recent(json: String) = ApiJson.decodeFromString(FoodRecentItem.serializer(), json)

    private fun SameBackend.postBodies() = server.seen.filter { it.method == "POST" && it.path == "/api/food/entries" }

    @Test
    fun `the plus adds an OFF item with its last amount to the picked meal and offers the undo`() = runTest {
        val backend = SameBackend()
        val r = addRig(backend)
        val items = (r.add.recent.state.value as dev.opencoach.mobile.state.LoadState.Data).value.items
        val yoghurt = items.first { it.name == "Griekse yoghurt 10%" }
        assertEquals(MealSlot.BREAKFAST, r.add.recentSlot.value)
        r.add.addRecent(items.indexOf(yoghurt), yoghurt)
        advanceUntilIdle()
        val body = backend.postBodies().single().obj()
        assertEquals("OFF", body.str("source"))
        assertEquals("BREAKFAST", body.str("slot"))
        assertEquals("8710400000035", body.str("productCode"))
        assertEquals(150.0, body.num("amount"))
        assertEquals("g", body.str("unit"))
        assertEquals(AddedLine("Griekse yoghurt 10%", MealSlot.BREAKFAST, date = "2026-12-01"), r.add.result.value)
        assertEquals(listOf(99L), r.food.undo.value?.ids)
        // The list keeps its order for the visit: no second read of the recent items.
        assertEquals(1, backend.server.seen.count { it.path == "/api/food/recent" })
    }

    @Test
    fun `the plus sends the recipe with its servings and a quick item with its calories`() = runTest {
        val backend = SameBackend()
        val r = addRig(backend)
        val items = (r.add.recent.state.value as dev.opencoach.mobile.state.LoadState.Data).value.items
        r.add.pickRecentSlot(MealSlot.SNACK)
        val pancake = items.first { it.recipeId == "r-pannenkoek" }
        r.add.addRecent(0, pancake)
        advanceUntilIdle()
        val coffee = items.first { it.name == "Koffie met melk" }
        r.add.addRecent(1, coffee)
        advanceUntilIdle()
        val posts = backend.postBodies().map { it.obj() }
        assertEquals("MEALIE", posts[0].str("source"))
        assertEquals("r-pannenkoek", posts[0].str("recipeId"))
        assertEquals(1.0, posts[0].num("servings"))
        assertEquals("SNACK", posts[0].str("slot"))
        assertEquals("QUICK", posts[1].str("source"))
        assertEquals(30.0, posts[1].num("kcal"))
    }

    @Test
    fun `the plus sends an estimate with its nutrition`() = runTest {
        val backend = SameBackend()
        val r = addRig(backend)
        val granola = recent("""{"name":"Granola","source":"ESTIMATE","amount":40,"unit":"g","kcal":140,"proteinG":8.0,"carbsG":38.0,"fatG":3.0}""")
        assertTrue(r.add.canQuickAdd(granola))
        r.add.addRecent(0, granola)
        advanceUntilIdle()
        val body = backend.postBodies().single().obj()
        assertEquals("ESTIMATE", body.str("source"))
        assertEquals(140.0, body.num("kcal"))
        assertEquals(40.0, body.num("amount"))
    }

    @Test
    fun `the plus sends a recent estimate with its cleaned micros and no other source does`() = runTest {
        val backend = SameBackend()
        val r = addRig(backend)
        val granola = recent("""{"name":"Granola","source":"ESTIMATE","amount":40,"unit":"g","kcal":140,"micros":{"vitaminC":0,"calcium":120.5,"bogus":3,"fibre":-1}}""")
        val off = recent("""{"name":"Kaas","source":"OFF","productCode":"871","amount":30,"unit":"g","kcal":90,"micros":{"calcium":200}}""")
        val quick = recent("""{"name":"Koffie","source":"QUICK","amount":1,"unit":"serving","kcal":30,"micros":{"calcium":200}}""")
        r.add.addRecent(0, granola)
        advanceUntilIdle()
        r.add.addRecent(1, off)
        advanceUntilIdle()
        r.add.addRecent(2, quick)
        advanceUntilIdle()
        val posts = backend.postBodies().map { it.obj() }
        val micros = posts[0]["micros"] as? kotlinx.serialization.json.JsonObject
        assertEquals(setOf("vitaminC", "calcium"), micros?.keys, "unknown ids and negatives are dropped, a known 0 stays")
        assertEquals(120.5, micros?.get("calcium")?.toString()?.toDoubleOrNull())
        assertNull(posts[1].str("micros"), "OFF is computed by the server")
        assertNull(posts[2].str("micros"), "a quick item carries none")
    }

    @Test
    fun `an item that needs a screen has no plus`() = runTest {
        val r = addRig(SameBackend())
        assertFalse(r.add.canQuickAdd(recent("""{"name":"Kaas","source":"OFF","productCode":"871","amount":30,"unit":"g"}""")), "OFF without kcal")
        assertFalse(r.add.canQuickAdd(recent("""{"name":"Soep","source":"MEALIE","recipeId":"r-1","amount":1,"unit":"serving"}""")), "recipe without kcal")
        assertTrue(r.add.canQuickAdd(recent("""{"name":"Kaas","source":"OFF","productCode":"871","amount":30,"unit":"g","kcal":90}""")))
    }

    @Test
    fun `the plus of an OFF item in servings adds it with the last amount and unit`() = runTest {
        val backend = SameBackend()
        val r = addRig(backend)
        val kaas = recent("""{"name":"Kaas","source":"OFF","productCode":"871","amount":2,"unit":"serving","kcal":90}""")
        assertTrue(r.add.canQuickAdd(kaas))
        r.add.addRecent(0, kaas)
        advanceUntilIdle()
        val body = backend.postBodies().single().obj()
        assertEquals("OFF", body.str("source"))
        assertEquals(2.0, body.num("amount"))
        assertEquals("serving", body.str("unit"))
    }

    @Test
    fun `without a meal on another day the plus posts nothing and says the meal is missing`() = runTest {
        val backend = SameBackend()
        val r = addRig(backend, date = "2026-11-30")
        assertNull(r.add.recentSlot.value)
        val items = (r.add.recent.state.value as dev.opencoach.mobile.state.LoadState.Data).value.items
        assertEquals(0, r.add.recentSlotAsks.value)
        r.add.addRecent(0, items.first())
        advanceUntilIdle()
        assertTrue(r.add.recentSlotMissing.value)
        assertEquals(1, r.add.recentSlotAsks.value, "the picker takes focus")
        r.add.addRecent(0, items.first())
        assertEquals(2, r.add.recentSlotAsks.value, "also on a repeated tap")
        assertTrue(backend.postBodies().isEmpty())
        r.add.pickRecentSlot(MealSlot.LUNCH)
        assertFalse(r.add.recentSlotMissing.value)
        r.add.addRecent(0, items.first())
        advanceUntilIdle()
        assertEquals("LUNCH", backend.postBodies().single().obj().str("slot"))
        assertEquals("2026-11-30", backend.postBodies().single().obj().str("date"))
    }

    @Test
    fun `undo of a plus deletes that entry and clears the pane line`() = runTest {
        val backend = SameBackend()
        val r = addRig(backend)
        val items = (r.add.recent.state.value as dev.opencoach.mobile.state.LoadState.Data).value.items
        r.add.addRecent(0, items.first())
        advanceUntilIdle()
        r.add.undoResult()
        advanceUntilIdle()
        assertEquals(listOf(99L), backend.deleted())
        assertNull(r.add.result.value)
        assertNotNull(r.food.deleted.value)
    }

    @Test
    fun `picking another meal re-sorts without a second recent request and the plus posts the item it sits on with the picked meal`() = runTest {
        val backend = SameBackend()
        val r = addRig(backend)
        val items = (r.add.recent.state.value as dev.opencoach.mobile.state.LoadState.Data).value.items
        r.add.pickRecentSlot(MealSlot.DINNER)
        advanceUntilIdle()
        assertEquals(1, backend.server.seen.count { it.path == "/api/food/recent" })
        val rows = FoodText.mealFirst(items, r.add.recentSlot.value)
        assertEquals(listOf("Halfvolle melk", "Eiwitpannenkoek"), rows.take(2).map { it.item.name })
        // The row now drawn first is the server's position 1; its plus posts that item to Avondeten.
        val first = rows.first()
        assertEquals(1, first.index)
        r.add.addRecent(first.index, first.item)
        advanceUntilIdle()
        val body = backend.postBodies().single().obj()
        assertEquals("8710400000028", body.str("productCode"))
        assertEquals("DINNER", body.str("slot"))
        // A plus never re-sorts: the picked meal is unchanged and so is the order.
        assertEquals(MealSlot.DINNER, r.add.recentSlot.value)
        assertEquals(rows, FoodText.mealFirst(items, r.add.recentSlot.value))
    }

    @Test
    fun `a busy plus stays on its item while another meal is picked`() = runTest {
        val backend = SameBackend()
        val r = addRig(backend)
        val items = (r.add.recent.state.value as dev.opencoach.mobile.state.LoadState.Data).value.items
        backend.server.latency = { if (it == "/api/food/entries") 1_000L else 0L }
        r.add.addRecent(0, items[0])
        testScheduler.runCurrent()
        r.add.pickRecentSlot(MealSlot.DINNER)
        assertEquals(setOf(0), r.add.recentBusy.value)
        val row = FoodText.mealFirst(items, r.add.recentSlot.value).first { it.index == 0 }
        assertEquals("Havermout", row.item.name)
        advanceUntilIdle()
        assertTrue(r.add.recentBusy.value.isEmpty())
    }

    @Test
    fun `a failed plus marks its row and keeps the list`() = runTest {
        val backend = SameBackend()
        val r = addRig(backend)
        val items = (r.add.recent.state.value as dev.opencoach.mobile.state.LoadState.Data).value.items
        backend.server.handler = { method, path, _, _ -> if (method == "POST" && path == "/api/food/entries") Answer(500, problem("INTERNAL")) else Answer(204, "") }
        r.add.addRecent(2, items[2])
        advanceUntilIdle()
        assertTrue(2 in r.add.recentFailed.value)
        assertTrue(r.add.recentBusy.value.isEmpty())
        assertNull(r.add.result.value)
    }

    @Test
    fun `a failed plus line does not move to another item when the recent list reloads with new positions`() = runTest {
        val backend = SameBackend()
        val r = addRig(backend)
        val items = (r.add.recent.state.value as dev.opencoach.mobile.state.LoadState.Data).value.items
        backend.server.handler = { method, path, _, _ -> if (method == "POST" && path == "/api/food/entries") Answer(500, problem("INTERNAL")) else Answer(204, "") }
        r.add.addRecent(1, items[1])
        advanceUntilIdle()
        assertEquals(setOf(1), r.add.recentFailed.value)
        // A log through search reloads the list; the new answer has a new item at position 0, so "Halfvolle melk" is now at position 2.
        val fresh = """{ "items": [{ "name": "Nieuw", "slots": ["DINNER"], "source": "QUICK", "amount": 1, "unit": "serving", "kcal": 10 }, """ +
            Fixtures.foodRecent.substringAfter("[")
        backend.server.handler = { _, path, _, _ -> if (path == "/api/food/recent") Answer(body = fresh) else Answer(body = Fixtures.foodEmpty) }
        r.add.recent.reload()
        advanceUntilIdle()
        val now = (r.add.recent.state.value as dev.opencoach.mobile.state.LoadState.Data).value.items
        assertEquals("Nieuw", now[0].name)
        assertTrue(r.add.recentFailed.value.isEmpty())
        assertTrue(r.add.recentBusy.value.isEmpty())
    }

    @Test
    fun `the amount step of a recent row opens on the picked meal`() = runTest {
        val backend = SameBackend()
        val r = addRig(backend)
        val items = (r.add.recent.state.value as dev.opencoach.mobile.state.LoadState.Data).value.items
        r.add.pickRecentSlot(MealSlot.DINNER)
        r.add.openRecent(items.first { it.name == "Havermout" })
        val step = r.add.step.value as dev.opencoach.mobile.state.AddStep.Amount
        assertEquals(MealSlot.DINNER, step.form.slot.value)
        assertEquals(FoodUnit.G, items.first { it.name == "Havermout" }.unit)
    }
}
