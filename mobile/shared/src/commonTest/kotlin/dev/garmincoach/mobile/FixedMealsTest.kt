package dev.garmincoach.mobile

import dev.garmincoach.mobile.api.ApiJson
import dev.garmincoach.mobile.api.CoachProfile
import dev.garmincoach.mobile.api.FoodDay
import dev.garmincoach.mobile.api.MealSlot
import dev.garmincoach.mobile.api.WeekResponse
import dev.garmincoach.mobile.api.Weekday
import dev.garmincoach.mobile.i18n.Lang
import dev.garmincoach.mobile.i18n.food
import dev.garmincoach.mobile.i18n.plan
import dev.garmincoach.mobile.state.CoachStore
import dev.garmincoach.mobile.state.FixedMealForm
import dev.garmincoach.mobile.state.FoodStore
import dev.garmincoach.mobile.state.LoadState
import dev.garmincoach.mobile.text.FixedMealItems
import dev.garmincoach.mobile.text.FixedMealText
import dev.garmincoach.mobile.text.FoodText
import dev.garmincoach.mobile.text.PlanText
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** ADR 0022 F15: fixed meals in the DTOs, the one-tap Gegeten, "Maak dit je vaste ...", the settings form and the words. */
@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class FixedMealsTest {
    private val breakfastId = "6f1c2d3e-0000-4000-8000-000000000001"
    private val lunchId = "6f1c2d3e-0000-4000-8000-000000000002"
    private var stored: CoachProfile = profile(Fixtures.fixedMealsProfile)

    private fun backend() = FoodBackend(mutableMapOf(), Fixtures.fixedMealsFoodDay)

    private fun TestScope.profileServer() = PlanServer { m, p, _, body ->
        when {
            p == "/api/coach/profile" && m == "GET" -> Answer(body = stored.encode())
            p == "/api/coach/profile" && m == "PUT" -> {
                // The server's rule (F15.2, F15.9): an ABSENT fixedMeals keeps the stored list.
                val sent = ApiJson.decodeFromString(CoachProfile.serializer(), body ?: "{}")
                val absent = ApiJson.parseToJsonElement(body ?: "{}").jsonObject["fixedMeals"] == null
                stored = if (absent) sent.copy(fixedMeals = stored.fixedMeals) else sent
                Answer(body = stored.encode())
            }
            else -> Answer(404, problem("NOT_IN_TEST"))
        }
    }

    private fun TestScope.coach(server: PlanServer) = CoachStore(this, server.api(this), language = { "nl" })

    @Test
    fun `the food day decodes fixed meals with a null planned meal id and entries with a fixed meal id`() {
        val day = foodDay(Fixtures.fixedMealsFoodDay)
        val fixed = day.plannedMeals.first { it.fixedMealId == breakfastId }
        assertNull(fixed.plannedMealId)
        assertTrue(fixed.fixed)
        assertTrue(fixed.logged)
        assertEquals("f:$breakfastId", fixed.key)
        assertEquals("p:40", day.plannedMeals.single { it.plannedMealId == 40L }.key)
        assertEquals(fixed.key, day.entries.single { it.id == 31L }.plannedKey)
        assertNull(day.entries.single { it.id == 32L }.plannedKey)
    }

    @Test
    fun `the profile decodes fixed meals and an old profile without them has none`() {
        assertEquals(2, stored.fixedMeals.size)
        assertEquals(MealSlot.BREAKFAST, stored.fixedMeals[0].slot)
        assertEquals(7, stored.fixedMeals[0].weekdays.size)
        assertEquals(listOf(1, 3, 5), stored.fixedMeals[1].weekdays.map { it.iso })
        assertEquals(2, stored.fixedMeals[1].items.size)
        assertTrue(profile(Fixtures.planProfile).fixedMeals.isEmpty())
    }

    @Test
    fun `the fixed meals write their weekdays as DayOfWeek names`() {
        val written = ApiJson.parseToJsonElement(stored.encode()).jsonObject["fixedMeals"]!!.jsonArray[1].jsonObject
        assertEquals(JsonPrimitive("LUNCH"), written["slot"])
        assertEquals(listOf("MONDAY", "WEDNESDAY", "FRIDAY"), written["weekdays"]!!.jsonArray.map { (it as JsonPrimitive).content })
    }

    @Test
    fun `a week day lists a fixed meal with its own kcal and a note`() {
        val json = """{"week":"2026-W49","from":"2026-11-30","to":"2026-12-06","view":"ACCEPTED","days":[{"date":"2026-12-01","busy":[],"allDayBusy":false,"workouts":[],
            "meals":[{"id":null,"fixed":true,"fixedMealId":"$breakfastId","slot":"BREAKFAST","recipeId":null,"recipeName":"Havermout met melk","kcal":317}]}]}"""
        val meal = ApiJson.decodeFromString(WeekResponse.serializer(), json).days.single().meals.single()
        assertTrue(meal.fixed)
        assertNull(meal.id)
        assertEquals("Ontbijt · Havermout met melk · 317 kcal · vaste maaltijd", PlanText.mealLine(meal, Lang.NL).flat())
        assertEquals("Breakfast · Havermout met melk · 317 kcal · fixed meal", PlanText.mealLine(meal, Lang.EN).flat())
    }

    @Test
    fun `Gegeten on a fixed meal posts only the date the slot PLANNED and the fixed meal id`() = runTest {
        val backend = backend()
        val store = FoodStore(foodEnv(backend.server))
        store.open(null)
        advanceUntilIdle()
        val meal = (store.day.state.value as LoadState.Data<FoodDay>).value.plannedMeals.single { it.fixedMealId == lunchId }
        store.eatPlanned(meal)
        assertTrue(meal.key in store.busyPlanned.value)
        advanceUntilIdle()
        val body = backend.posts().single().obj()
        assertEquals("PLANNED", body.str("source"))
        assertEquals(lunchId, body.str("fixedMealId"))
        assertEquals("LUNCH", body.str("slot"))
        assertEquals("2026-12-01", body.str("date"))
        assertNull(body.str("plannedMealId"))
        assertNull(body.str("name"))
        assertEquals("Volkoren brood met kaas", store.added.value?.name)
        assertTrue(store.busyPlanned.value.isEmpty())
    }

    @Test
    fun `an entry of a fixed meal says vaste maaltijd as its note`() {
        val day = foodDay(Fixtures.fixedMealsFoodDay)
        assertEquals("vaste maaltijd", FoodText.entryRow(day.entries.single { it.id == 31L }, Lang.NL).note)
        assertEquals("fixed meal", FoodText.entryRow(day.entries.single { it.id == 31L }, Lang.EN).note)
    }

    @Test
    fun `the fixed meal line fills slot name kcal and days`() {
        assertEquals("Ontbijt · Havermout met melk · 317 kcal · elke dag", FixedMealText.line(stored.fixedMeals[0], Lang.NL).flat())
        assertEquals("Lunch · Volkoren brood met kaas · 315 kcal · ma, wo, vr", FixedMealText.line(stored.fixedMeals[1], Lang.NL).flat())
        assertEquals("lunch", FixedMealText.slotWord(MealSlot.LUNCH, Lang.EN))
    }

    @Test
    fun `making a fixed meal from a slot puts the profile with everything else kept and says it is made`() = runTest {
        val server = profileServer()
        val coach = coach(server)
        val entries = foodDay(Fixtures.foodDay).entries.filter { it.slot == MealSlot.SNACK && it.source != dev.garmincoach.mobile.api.FoodSource.GARMIN && it.id in setOf(27L, 28L) }
        assertEquals(2, entries.size)
        val before = stored
        coach.makeFixedMeal(MealSlot.SNACK, entries, Lang.NL)
        advanceUntilIdle()
        val sent = ApiJson.decodeFromString(CoachProfile.serializer(), server.seen.single { it.method == "PUT" }.body ?: "")
        assertEquals(before.goalText, sent.goalText)
        assertEquals(before.fixedSessions, sent.fixedSessions)
        assertEquals(before.weightPaceKgPerWeek, sent.weightPaceKgPerWeek)
        assertEquals(3, sent.fixedMeals.size)
        // The read-only since and madeFrom are not sent back.
        assertEquals(before.fixedMeals.map { it.copy(since = null, madeFrom = null) }, sent.fixedMeals.take(2))
        val made = sent.fixedMeals.last()
        assertNull(made.id)
        assertEquals(MealSlot.SNACK, made.slot)
        assertEquals("Griekse yoghurt 10% + Pure chocolade 70%", made.name)
        assertEquals(7, made.weekdays.size)
        assertEquals(listOf(180.0, 95.0), made.items.map { it.kcal })
        assertEquals(listOf("g", "g"), made.items.map { it.unit })
        assertEquals(MealSlot.SNACK, coach.fixedMade.value?.slot)
        assertTrue(assertNotNull(coach.fixedMade.value).ok)
        assertEquals("Tussendoor staat nu als vaste maaltijd in je plan.", FixedMealText.made(MealSlot.SNACK, Lang.NL))
    }

    @Test
    fun `making a fixed meal in a slot that has one takes its days and a failed save is reported`() = runTest {
        val server = profileServer()
        val coach = coach(server)
        val entries = foodDay(Fixtures.foodDay).entries.filter { it.id == 21L }
        coach.makeFixedMeal(MealSlot.BREAKFAST, entries, Lang.NL)
        advanceUntilIdle()
        // The old breakfast gave up all seven days and is gone, so (slot, weekday) stays unique.
        assertEquals(listOf(MealSlot.LUNCH, MealSlot.BREAKFAST), stored.fixedMeals.map { it.slot })
        // A failing PUT is said, nothing is stored.
        val failing = PlanServer { m, p, _, _ -> if (m == "GET") Answer(body = stored.encode()) else if (p == "/api/coach/profile") Answer(500, problem("INTERNAL")) else Answer(404) }
        val coach2 = coach(failing)
        val count = stored.fixedMeals.size
        coach2.makeFixedMeal(MealSlot.LUNCH, foodDay(Fixtures.foodDay).entries.filter { it.id == 24L }, Lang.NL)
        advanceUntilIdle()
        assertFalse(assertNotNull(coach2.fixedMade.value).ok)
        assertEquals(count, stored.fixedMeals.size)
    }

    @Test
    fun `a slot with a Garmin item only or an entry without kcal cannot be made fixed`() {
        val day = foodDay(Fixtures.foodDay)
        assertNull(FixedMealText.makeable(day.entries.filter { it.source == dev.garmincoach.mobile.api.FoodSource.GARMIN }))
        assertNull(FixedMealText.makeable(listOf(day.entries.first().copy(kcal = null))))
        assertNull(FixedMealText.makeable(emptyList()))
        assertEquals(2, FixedMealText.makeable(day.entries.filter { it.id in setOf(21L, 22L) })?.size)
    }

    @Test
    fun `make-this-fixed is hidden while the slot shows an unlogged fixed meal and shows again without one`() {
        val own = foodDay(Fixtures.foodDay).entries.filter { it.id in setOf(21L, 22L) }
        val unlogged = dev.garmincoach.mobile.api.PlannedMealItem(fixedMealId = "f1", slot = MealSlot.BREAKFAST, recipeName = "Havermout", logged = false)
        assertNull(FixedMealText.makeable(own, listOf(unlogged)), "the fixed meal of the slot is still to be eaten")
        assertEquals(2, FixedMealText.makeable(own, listOf(unlogged.copy(logged = true)))?.size)
        assertEquals(2, FixedMealText.makeable(own, listOf(unlogged.copy(fixedMealId = null, plannedMealId = 7)))?.size, "a plan meal does not hide it")
        assertEquals(2, FixedMealText.makeable(own, emptyList())?.size)
    }

    @Test
    fun `the settings form saves name slot and days through the profile put and keeps the items`() = runTest {
        val server = profileServer()
        val coach = coach(server)
        coach.reload()
        advanceUntilIdle()
        val meal = stored.fixedMeals[1]
        val form = FixedMealForm(this, coach, meal)
        assertFalse(form.dirty.value)
        form.setName("Brood met hagelslag")
        form.setSlot(MealSlot.SNACK)
        form.toggleDay(1)
        form.toggleDay(2)
        assertTrue(form.dirty.value)
        var done = 0
        form.save { done += 1 }
        advanceUntilIdle()
        assertEquals(1, done)
        val sent = ApiJson.decodeFromString(CoachProfile.serializer(), server.seen.single { it.method == "PUT" }.body ?: "")
        val saved = sent.fixedMeals.single { it.id == lunchId }
        assertEquals("Brood met hagelslag", saved.name)
        assertEquals(MealSlot.SNACK, saved.slot)
        assertEquals(listOf(2, 3, 5), saved.weekdays.map { it.iso })
        assertEquals(meal.items, saved.items)
        assertEquals(stored.fixedMeals[0], sent.fixedMeals.single { it.id == breakfastId })
        assertEquals(sent.fixedMeals, assertIs<LoadState.Data<CoachProfile>>(coach.profile.state.value).value.fixedMeals)
    }

    @Test
    fun `the settings form cannot save without a name or a day`() = runTest {
        val form = FixedMealForm(this, coach(profileServer()), stored.fixedMeals[1])
        form.setName("  ")
        assertFalse(form.canSave.value)
        form.setName("Brood")
        form.toggleDay(1)
        form.toggleDay(3)
        form.toggleDay(5)
        assertFalse(form.canSave.value)
    }

    @Test
    fun `removing a fixed meal puts the profile without it`() = runTest {
        val server = profileServer()
        val coach = coach(server)
        coach.removeFixedMeal(breakfastId)
        advanceUntilIdle()
        val sent = ApiJson.decodeFromString(CoachProfile.serializer(), server.seen.single { it.method == "PUT" }.body ?: "")
        assertEquals(listOf(lunchId), sent.fixedMeals.map { it.id })
        assertEquals(listOf(lunchId), stored.fixedMeals.map { it.id })
    }

    private fun String.flat() = replace(Char(0xA0), ' ')

    @Test
    fun `the days text is every day for seven and the lower case short names in week order otherwise`() {
        assertEquals("elke dag", FixedMealText.daysText(FixedMealText.ALL_DAYS, Lang.NL))
        assertEquals("every day", FixedMealText.daysText(FixedMealText.ALL_DAYS, Lang.EN))
        assertEquals("za, zo", FixedMealText.daysText(listOf(Weekday(7), Weekday(6)), Lang.NL))
        assertEquals("Mon, Wed", FixedMealText.daysText(listOf(Weekday(3), Weekday(1)), Lang.EN))
    }

    @Test
    fun `the general profile save leaves fixedMeals out and a meal the coach added meanwhile survives`() = runTest {
        val server = profileServer()
        val coach = coach(server)
        coach.reload()
        advanceUntilIdle()
        // The coach card adds a meal on the server after the app read the profile.
        stored = stored.copy(fixedMeals = stored.fixedMeals + stored.fixedMeals[0].copy(id = "from-the-coach", slot = MealSlot.SNACK))
        coach.setEnabled(false)
        advanceUntilIdle()
        val body = ApiJson.parseToJsonElement(server.seen.single { it.method == "PUT" }.body ?: "").jsonObject
        assertFalse("fixedMeals" in body, "absent, not null and not the old list")
        assertEquals(3, stored.fixedMeals.size, "the meal added meanwhile is still stored")
        assertEquals(3, assertIs<LoadState.Data<CoachProfile>>(coach.profile.state.value).value.fixedMeals.size)
    }

    @Test
    fun `the form save of the profile leaves fixedMeals out too`() = runTest {
        val server = profileServer()
        val coach = coach(server)
        coach.reload()
        advanceUntilIdle()
        coach.save(stored.copy(goalText = "Een ander doel"))
        advanceUntilIdle()
        val body = ApiJson.parseToJsonElement(server.seen.single { it.method == "PUT" }.body ?: "").jsonObject
        assertFalse("fixedMeals" in body)
        assertEquals("Een ander doel", stored.goalText)
        assertEquals(2, stored.fixedMeals.size)
    }

    @Test
    fun `a fixed meal action sends the meals after a fresh GET and never the server set since and madeFrom`() = runTest {
        val server = profileServer()
        val coach = coach(server)
        coach.removeFixedMeal(lunchId)
        advanceUntilIdle()
        assertEquals(listOf("GET", "PUT"), server.seen.filter { it.path == "/api/coach/profile" }.map { it.method })
        val meals = ApiJson.parseToJsonElement(server.seen.single { it.method == "PUT" }.body ?: "").jsonObject["fixedMeals"]!!.jsonArray
        assertEquals(1, meals.size)
        val meal = meals.single().jsonObject
        assertFalse("since" in meal || "madeFrom" in meal, "read-only fields are never sent: ${meal.keys}")
    }

    @Test
    fun `since and madeFrom are read as the server sent them`() {
        assertEquals("2026-11-30", stored.fixedMeals[0].since)
        assertEquals("2026-11-29", stored.fixedMeals[0].madeFrom)
        assertNull(stored.fixedMeals[1].since)
        assertNull(stored.fixedMeals[1].madeFrom)
    }

    @Test
    fun `the overlap lines name the days another meal of the slot gives up`() {
        val lunch = stored.fixedMeals[1]
        assertEquals(
            listOf("Op wo, vr vervangt dit Volkoren brood met kaas."),
            FixedMealText.overlapLines(stored.fixedMeals, MealSlot.LUNCH, setOf(3, 5, 6), Lang.NL).map { it.flat() },
        )
        assertEquals(listOf("On Wed this replaces Volkoren brood met kaas."), FixedMealText.overlapLines(listOf(lunch), MealSlot.LUNCH, setOf(3), Lang.EN).map { it.flat() })
        assertTrue(FixedMealText.overlapLines(stored.fixedMeals, MealSlot.LUNCH, setOf(2, 4), Lang.NL).isEmpty(), "no shared day, no line")
        assertTrue(FixedMealText.overlapLines(stored.fixedMeals, MealSlot.SNACK, setOf(1, 3), Lang.NL).isEmpty(), "another slot never overlaps")
    }

    @Test
    fun `saving a meal takes only the overlapping days from another meal of the slot`() {
        val lunch = stored.fixedMeals[1]
        val other = lunch.copy(id = "other", name = "Soep", weekdays = listOf(Weekday(3), Weekday(4)))
        val after = FixedMealText.withEdited(listOf(lunch, other), other.copy(weekdays = listOf(Weekday(4), Weekday(5))))
        assertEquals(listOf(1, 3), after.single { it.id == lunch.id }.weekdays.map { it.iso }, "Friday goes, Monday and Wednesday stay")
        assertEquals(listOf(4, 5), after.single { it.id == "other" }.weekdays.map { it.iso })
        val gone = FixedMealText.withEdited(listOf(lunch, other), other.copy(weekdays = listOf(Weekday(1), Weekday(3), Weekday(5))))
        assertEquals(listOf("other"), gone.map { it.id }, "a meal with no day left is removed")
    }

    @Test
    fun `Maak dit je vaste is hidden under a slot holding an entry that came from a fixed meal`() {
        val day = foodDay(Fixtures.fixedMealsFoodDay)
        assertNull(FixedMealText.makeable(day.entries.filter { it.slot == MealSlot.BREAKFAST }))
        assertEquals(1, FixedMealText.makeable(day.entries.filter { it.slot == MealSlot.SNACK })?.size)
    }

    @Test
    fun `the week refresh name re-reads both weeks and the weight`() = runTest {
        val server = PlanServer { _, _, _, _ -> Answer(404, problem("NOT_IN_TEST")) }
        val stores = dev.garmincoach.mobile.state.AppStores(this, server.api(this))
        stores.refreshFor("week")
        advanceUntilIdle()
        assertEquals(2, server.count("GET /api/week"))
        assertEquals(1, server.count("GET /api/weight"))
        val before = server.seen.size
        stores.refreshFor("something-else")
        advanceUntilIdle()
        assertEquals(before, server.seen.size)
    }

    // ---- ADR 0022 F34.6: "Laat de coach schatten" for an item of a fixed meal (fixtures fixed-meals-profile-gap and adr22-item-macro-estimate) ----

    private val nl = Lang.NL
    private val estimateRoute = "/api/food/estimate-macros"
    private val banana = 2

    private class Gap(val server: PlanServer, val coach: CoachStore, val form: FixedMealForm) {
        fun row(key: Int) = form.items.value.first { it.key == key }
        val posts get() = server.seen.filter { it.method == "POST" && it.path == "/api/food/estimate-macros" }
        val puts get() = server.seen.filter { it.method == "PUT" }
    }

    /** The gap profile and a linked model; [estimate] answers the POST. [load] false = the coach profile and the model are not read (describing unknown). */
    private fun TestScope.gap(
        estimate: Answer = Answer(body = Fixtures.adr22ItemMacroEstimate), connection: String = Fixtures.planConnection, load: Boolean = true,
        meal: (dev.garmincoach.mobile.api.FixedMeal) -> dev.garmincoach.mobile.api.FixedMeal = { it },
    ): Gap {
        val server = PlanServer { m, p, _, body ->
            when {
                p == "/api/coach/profile" && m == "GET" -> Answer(body = Fixtures.fixedMealsProfileGap)
                p == "/api/coach/profile" && m == "PUT" -> Answer(body = body ?: "{}")
                p == "/api/coach/connection" && m == "GET" -> Answer(body = connection)
                p == estimateRoute && m == "POST" -> estimate
                else -> Answer(404, problem("NOT_IN_TEST"))
            }
        }
        val coach = coach(server)
        if (load) { coach.reload(); advanceUntilIdle() }
        val opening = meal(profile(Fixtures.fixedMealsProfileGap).fixedMeals.single())
        return Gap(server, coach, FixedMealForm(this, coach, opening))
    }

    private fun Gap.tap(scope: TestScope, key: Int = banana) { form.estimate(key); scope.advanceUntilIdle() }

    @Test
    fun `an item is eligible with a name a kcal and an unknown macro and alcohol alone never makes it eligible`() {
        val full = dev.garmincoach.mobile.api.FixedMealItem("Havermout", 60.0, "g", 225.0, 8.0, 38.0, 4.0)
        assertFalse(FixedMealItems.estimable(full))
        assertFalse(FixedMealItems.estimable(full.copy(alcoholG = null)), "a null alcohol alone")
        assertTrue(FixedMealItems.estimable(full.copy(fatG = null)))
        assertTrue(FixedMealItems.estimable(full.copy(proteinG = null, carbsG = null, fatG = null)))
        assertFalse(FixedMealItems.estimable(full.copy(fatG = null, name = "  ")), "a blank name")
        assertFalse(FixedMealItems.estimable(full.copy(fatG = null, kcal = null)), "no kcal")
    }

    @Test
    fun `the marker and the link show for an item with an unknown macro when describing is available`() = runTest {
        val g = gap()
        assertEquals("alleen calorieën", FixedMealItems.marker(g.row(banana).opened, nl))
        assertNull(FixedMealItems.marker(g.row(0).opened, nl), "Havermout knows all three")
        assertEquals("vet onbekend", FixedMealItems.marker(g.row(0).opened.copy(fatG = null), nl))
        assertEquals("eiwit en vet onbekend", FixedMealItems.marker(g.row(0).opened.copy(proteinG = null, fatG = null), nl))
        assertEquals(listOf(false, false, true), g.form.items.value.map { g.form.linkShown(it) })
        assertEquals("Banaan, Laat de coach schatten", FixedMealItems.linkLabel("Banaan", false, nl))
        assertEquals("Banaan, De coach schat in…", FixedMealItems.linkLabel("Banaan", true, nl))
        val line = FixedMealItems.lineParts(FixedMealItems.previewParts(g.row(banana).shown, nl), FixedMealItems.marker(g.row(banana).opened, nl))
        val joined = FixedMealItems.joined(line)
        assertTrue(joined.contains("${Char(0xA0)}· alleen calorieën"), "the marker joins the line with a no-break space before the dot")
        assertEquals("105 kcal · alleen calorieën", joined.flat())
    }

    @Test
    fun `no link while describing is unknown or unavailable or the amount is invalid and the marker stays`() = runTest {
        val unknown = gap(load = false)
        assertFalse(unknown.form.linkShown(unknown.row(banana)), "describing unknown")
        assertNotNull(FixedMealItems.marker(unknown.row(banana).opened, nl))
        val off = gap(connection = """{ "provider": "none" }""")
        assertFalse(off.form.linkShown(off.row(banana)), "no model linked")
        val bad = gap()
        bad.form.setAmount(banana, "0")
        assertFalse(bad.form.linkShown(bad.row(banana)), "invalid amount")
        assertNotNull(FixedMealItems.marker(bad.row(banana).opened, nl), "the marker stays")
        bad.form.estimate(banana)
        advanceUntilIdle()
        assertTrue(bad.posts.isEmpty(), "a tap on a hidden link sends nothing")
    }

    @Test
    fun `a tap sends the item as it reads now and untouched as opened`() = runTest {
        val g = gap()
        g.tap(this)
        val sent = ApiJson.parseToJsonElement(g.posts.single().body ?: "").jsonObject
        assertEquals("nl", sent["language"]?.toString()?.trim('"'))
        val item = sent["item"]?.jsonObject ?: error("item")
        assertEquals("Banaan", item["name"]?.toString()?.trim('"'))
        assertEquals(1.0, item["amount"]?.toString()?.toDouble())
        assertEquals(105.0, item["kcal"]?.toString()?.toDouble())
        assertTrue(item["proteinG"] == null || item["proteinG"].toString() == "null")
        assertEquals("serving", item["unit"]?.toString()?.trim('"'))
        assertEquals(setOf("language", "item"), sent.keys)
    }

    @Test
    fun `a tap sends the typed amount with kcal scaled and rounded`() = runTest {
        val g = gap()
        g.form.setAmount(banana, "2,5")
        g.tap(this)
        val item = ApiJson.parseToJsonElement(g.posts.single().body ?: "").jsonObject["item"]?.jsonObject ?: error("item")
        assertEquals(2.5, item["amount"]?.toString()?.toDouble())
        assertEquals(262.5, item["kcal"]?.toString()?.toDouble())
        assertEquals(60_000L, g.posts.single().requestTimeoutMs)
    }

    @Test
    fun `a fill sets only the filled fields and updates the line the total and the estimated line`() = runTest {
        val partial = gap(estimate = Answer(body = """{ "proteinG": 1.2, "carbsG": 24.3, "fatG": 0.4, "alcoholG": null, "filled": ["proteinG"] }"""))
        partial.tap(this)
        val p = partial.row(banana)
        assertEquals(1.2, p.opened.proteinG)
        assertNull(p.opened.carbsG, "a field not in filled keeps its value")
        assertNull(p.opened.fatG)
        assertEquals(105.0, p.opened.kcal, "the known kcal stays the truth")
        assertEquals("koolhydraten en vet onbekend", FixedMealItems.marker(p.opened, nl), "the marker names what is still unknown")
        assertTrue(p.filled)

        val g = gap()
        g.tap(this)
        val r = g.row(banana)
        assertEquals(1.2, r.opened.proteinG)
        assertEquals(24.3, r.opened.carbsG)
        assertEquals(0.4, r.opened.fatG)
        assertNull(r.opened.alcoholG)
        assertTrue(r.filled && r.linkGone)
        assertNull(FixedMealItems.marker(r.opened, nl), "the marker goes")
        assertFalse(g.form.linkShown(r), "the link goes for this item in this session")
        assertTrue(FixedMealItems.preview(r.shown, nl).flat().contains("eiwit 1 g"), FixedMealItems.preview(r.shown, nl))
        val total = FixedMealItems.total(g.form.items.value.map { it.shown })
        assertEquals(16.0, total.protein ?: 0.0, 0.001)
        assertEquals(422.0, total.kcal)
        assertNotNull(FixedMealItems.totalLine(g.form.items.value.map { it.shown }, nl))
        assertEquals("De coach vulde aan wat ontbrak. Kijk het na en sla op.", nl.food["food.entry.estimated"])
        assertTrue(g.form.dirty.value, "the filled item counts as changed")
    }

    @Test
    fun `a filled item scales with a later amount change`() = runTest {
        val g = gap()
        g.tap(this)
        g.form.setAmount(banana, "2")
        val shown = g.row(banana).shown
        assertEquals(2.4, shown.protein ?: 0.0, 0.0001)
        assertEquals(48.6, shown.carbs ?: 0.0, 0.0001)
        assertEquals(210.0, shown.kcal)
    }

    @Test
    fun `a fill at a typed amount becomes the base of the next amount change`() = runTest {
        val g = gap()
        g.form.setAmount(banana, "2")
        g.tap(this)
        assertEquals(210.0, g.row(banana).opened.kcal, "the sent item was at 2 portions")
        g.form.setAmount(banana, "4")
        val shown = g.row(banana).shown
        assertEquals(420.0, shown.kcal)
        assertEquals(2.4, shown.protein ?: 0.0, 0.0001, "the answer's values are for the amount sent: 1,2 g at 2 portions is 2,4 g at 4")
        g.form.setAmount(banana, "2")
        assertEquals(1.2, g.row(banana).shown.protein ?: 0.0, 0.0001)
    }

    @Test
    fun `Opslaan sends the filled item in the profile PUT and Annuleren sends nothing`() = runTest {
        val cancelled = gap()
        cancelled.tap(this)
        cancelled.form.cancelEstimate()
        assertTrue(cancelled.puts.isEmpty(), "Annuleren: nothing was stored")

        val g = gap()
        g.tap(this)
        var done = 0
        g.form.save { done += 1 }
        advanceUntilIdle()
        assertEquals(1, done)
        val sent = ApiJson.decodeFromString(CoachProfile.serializer(), g.puts.single().body ?: "")
        val item = sent.fixedMeals.single().items.single { it.name == "Banaan" }
        assertEquals(1.2, item.proteinG)
        assertEquals(24.3, item.carbsG)
        assertEquals(0.4, item.fatG)
        assertEquals(105.0, item.kcal)
        assertEquals(listOf("GET", "PUT"), g.server.seen.filter { it.path == "/api/coach/profile" }.map { it.method }.takeLast(2))
    }

    /** ADR 0041 V10, V11: the estimate-macros body never carries micros; the item keeps them for the fill and the PUT. */
    @Test
    fun `the estimate-macros body carries no micros while the item keeps them for the profile PUT`() = runTest {
        val micros = mapOf("fibre" to 2.6, "potassium" to 358.0)
        val g = gap(meal = { m -> m.copy(items = m.items.map { if (it.name == "Banaan") it.copy(micros = micros) else it }) })
        assertEquals(micros, g.row(banana).opened.micros)
        g.tap(this)
        val body = ApiJson.parseToJsonElement(g.posts.single().body ?: "").jsonObject
        val sentItem = body.getValue("item").jsonObject
        assertEquals("Banaan", sentItem.getValue("name").toString().trim('"'))
        assertTrue(sentItem["micros"] == null || sentItem["micros"] is kotlinx.serialization.json.JsonNull, "no micros to the estimate: ${sentItem["micros"]}")
        assertEquals(micros, g.row(banana).opened.micros, "the filled item keeps its micros")
        g.form.save {}
        advanceUntilIdle()
        val saved = ApiJson.decodeFromString(CoachProfile.serializer(), g.puts.single().body ?: "").fixedMeals.single().items.single { it.name == "Banaan" }
        assertEquals(micros, saved.micros)
        assertEquals(1.2, saved.proteinG)
    }

    @Test
    fun `an answer after the item was removed or the editor closed is dropped`() = runTest {
        val removed = gap()
        removed.server.latency = { if (it == estimateRoute) 5_000L else 0L }
        removed.form.estimate(banana)
        runCurrent()
        assertEquals(banana, removed.form.busy.value)
        removed.form.removeItem(banana)
        runCurrent()
        assertEquals(banana, removed.form.busy.value, "F34.6e: the editor stays busy until the answer or timeout")
        advanceUntilIdle()
        assertTrue(removed.form.items.value.none { it.key == banana })
        assertTrue(removed.form.items.value.none { it.filled }, "nothing filled")
        assertNull(removed.form.busy.value)

        val closed = gap()
        closed.server.latency = { if (it == estimateRoute) 5_000L else 0L }
        closed.form.estimate(banana)
        runCurrent()
        closed.form.cancelEstimate()
        advanceUntilIdle()
        assertFalse(closed.row(banana).filled)
        assertNull(closed.row(banana).opened.proteinG)
        assertNull(closed.form.busy.value)
        assertNull(closed.form.focus.value)
    }

    @Test
    fun `one request at a time and the link stays shown while it runs`() = runTest {
        val g = gap(meal = { m -> m.copy(items = m.items + dev.garmincoach.mobile.api.FixedMealItem("Appel", 1.0, "serving", 52.0)) })
        g.server.latency = { if (it == estimateRoute) 5_000L else 0L }
        g.form.estimate(banana)
        runCurrent()
        assertEquals(banana, g.form.busy.value)
        assertTrue(g.form.linkShown(g.row(banana)), "the busy link stays mounted")
        g.form.estimate(3)
        g.form.estimate(banana)
        runCurrent()
        assertEquals(1, g.posts.size, "taps while it runs are ignored")
        advanceUntilIdle()
        assertNull(g.form.busy.value)
        g.form.estimate(3)
        advanceUntilIdle()
        assertEquals(2, g.posts.size, "the next one runs after the first")
    }

    private fun TestScope.refused(status: Int, code: String?, then: Gap.() -> Unit) {
        val g = gap(estimate = Answer(status, if (code == null) "{}" else problem(code)))
        val before = g.row(banana).opened
        g.tap(this)
        assertEquals(before, g.row(banana).opened, "an error never changes a value ($status $code)")
        assertFalse(g.row(banana).filled)
        assertNull(g.form.busy.value)
        g.then()
    }

    private fun Gap.words(): String? = row(banana).problem?.let { FixedMealItems.problemWords(it, nl) }

    @Test
    fun `error group a keeps the link and says it could not be estimated`() = runTest {
        val failed = nl.food["food.entry.estimateFailed"]
        listOf(502 to "ESTIMATE_FAILED", 400 to "INVALID_PARAMETER", 500 to null, 500 to "SOMETHING_NEW").forEach { (status, code) ->
            refused(status, code) {
                assertEquals(failed, words(), "$status $code")
                assertTrue(form.linkShown(row(banana)), "$status $code keeps the link")
            }
        }
        // A retry works after the failure.
        val g = gap(estimate = Answer(502, problem("ESTIMATE_FAILED")))
        g.tap(this)
        g.server.handler = { _, _, _, _ -> Answer(body = Fixtures.adr22ItemMacroEstimate) }
        g.tap(this)
        assertTrue(g.row(banana).filled)
        assertNull(g.row(banana).problem, "a success takes the line away")
    }

    @Test
    fun `error group b keeps the link and says the model is busy`() = runTest {
        refused(503, "MODEL_BUSY") {
            assertEquals(nl.plan["error.MODEL_BUSY"], words())
            assertTrue(form.linkShown(row(banana)))
        }
    }

    @Test
    fun `error group c removes the link and says the code`() = runTest {
        listOf(409 to "MACROS_KNOWN", 409 to "COACH_DISABLED", 503 to "COACH_UNAVAILABLE", 429 to "ESTIMATE_DAILY_LIMIT").forEach { (status, code) ->
            refused(status, code) {
                assertEquals(nl.food["error.$code"], words(), code)
                assertFalse(form.linkShown(row(banana)), "$code removes the link")
            }
        }
    }

    @Test
    fun `error group c2 removes the link and says the coach could not estimate it well`() = runTest {
        refused(422, "MACROS_NOT_ESTIMATED") {
            assertEquals("De coach kon dit niet goed schatten.", words())
            assertTrue(words() != nl.food["error.MACROS_NOT_ESTIMATED"], "not the entry editor's words")
            assertFalse(form.linkShown(row(banana)))
        }
    }

    @Test
    fun `error group d removes the link and says the values do not fit`() = runTest {
        refused(400, "INVALID_NUTRITION") {
            assertEquals(nl.food["error.INVALID_NUTRITION"], words())
            assertFalse(form.linkShown(row(banana)))
        }
    }

    @Test
    fun `error group e a 404 without a code removes the link silently and the marker stays`() = runTest {
        refused(404, null) {
            assertNull(words(), "no words")
            assertFalse(form.linkShown(row(banana)))
            assertNotNull(FixedMealItems.marker(row(banana).opened, nl))
        }
    }

    @Test
    fun `an error line goes with the next tap of that link`() = runTest {
        val g = gap(estimate = Answer(502, problem("ESTIMATE_FAILED")))
        g.tap(this)
        assertNotNull(g.row(banana).problem)
        g.server.latency = { if (it == estimateRoute) 5_000L else 0L }
        g.form.estimate(banana)
        runCurrent()
        assertNull(g.row(banana).problem, "the line goes with the tap")
        advanceUntilIdle()
    }

    @Test
    fun `focus stays with the link while busy and moves to the estimated line after a fill`() = runTest {
        val g = gap()
        g.server.latency = { if (it == estimateRoute) 5_000L else 0L }
        g.form.estimate(banana)
        runCurrent()
        assertNull(g.form.focus.value, "busy: the link keeps focus")
        advanceUntilIdle()
        assertEquals(banana to FixedMealForm.ItemFocus.Target.ESTIMATED, g.form.focus.value?.let { it.key to it.target })
    }

    @Test
    fun `focus stays on the link after an error that keeps it`() = runTest {
        refused(502, "ESTIMATE_FAILED") { assertNull(form.focus.value) }
    }

    @Test
    fun `focus moves to the error line after an error that removes the link`() = runTest {
        refused(422, "MACROS_NOT_ESTIMATED") { assertEquals(banana to FixedMealForm.ItemFocus.Target.PROBLEM, form.focus.value?.let { it.key to it.target }) }
    }

    @Test
    fun `a silent 404 moves focus to the item's amount field`() = runTest {
        refused(404, null) { assertEquals(banana to FixedMealForm.ItemFocus.Target.AMOUNT, form.focus.value?.let { it.key to it.target }, "there is no line to focus") }
    }

    @Test
    fun `a 200 that filled nothing removes the link and moves focus to the amount field`() = runTest {
        val g = gap(estimate = Answer(body = """{ "proteinG": null, "carbsG": null, "fatG": null, "alcoholG": null, "filled": [] }"""))
        g.tap(this)
        val r = g.row(banana)
        assertFalse(r.filled, "no estimated line")
        assertTrue(r.linkGone)
        assertNull(r.opened.proteinG)
        assertEquals(banana to FixedMealForm.ItemFocus.Target.AMOUNT, g.form.focus.value?.let { it.key to it.target })
        assertNull(g.form.busy.value)
    }

    @Test
    fun `a failed Opslaan with a request in flight drops the answer and the editor stays usable`() = runTest {
        val g = gap()
        val serve = g.server.handler
        g.server.handler = { m, p, q, b -> if (m == "PUT") Answer(500, "{}") else serve(m, p, q, b) }
        g.server.latency = { if (it == estimateRoute) 5_000L else 0L }
        g.form.estimate(banana)
        runCurrent()
        var done = 0
        g.form.save { done += 1 }
        advanceUntilIdle()
        assertEquals(0, done, "the save failed and the editor stays")
        assertFalse(g.row(banana).filled, "the late answer is dropped")
        assertNull(g.form.busy.value)
        g.server.latency = { 0L }
        g.tap(this)
        assertTrue(g.row(banana).filled, "the link works again")
    }

    @Test
    fun `warming the probe reads nothing that is already loading`() = runTest {
        val g = gap(load = false)
        g.server.latency = { if (it == "/api/coach/profile" || it == "/api/coach/connection") 5_000L else 0L }
        g.coach.profile.reload()
        g.coach.connection.reload()
        runCurrent()
        g.form.describing.warm()
        advanceUntilIdle()
        assertEquals(1, g.server.seen.count { it.method == "GET" && it.path == "/api/coach/profile" })
        assertEquals(1, g.server.seen.count { it.method == "GET" && it.path == "/api/coach/connection" })
    }

    @Test
    fun `the item estimate answer decodes and the estimate words exist in both languages`() {
        val a = ApiJson.decodeFromString(dev.garmincoach.mobile.api.MacroEstimate.serializer(), Fixtures.adr22ItemMacroEstimate)
        assertEquals(listOf("proteinG", "carbsG", "fatG"), a.filled)
        assertNull(a.alcoholG)
        assertEquals("The coach couldn't estimate this well.", Lang.EN.food["food.fixedItems.notEstimated"])
    }
}
