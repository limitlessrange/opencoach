package dev.garmincoach.mobile

import dev.garmincoach.mobile.api.ApiJson
import dev.garmincoach.mobile.api.CoachProfile
import dev.garmincoach.mobile.api.FixedMeal
import dev.garmincoach.mobile.api.FoodDay
import dev.garmincoach.mobile.api.FoodRecentItem
import dev.garmincoach.mobile.api.FoodSource
import dev.garmincoach.mobile.api.FoodUnit
import dev.garmincoach.mobile.api.MealSlot
import dev.garmincoach.mobile.api.NovaDto
import dev.garmincoach.mobile.api.NovaSource
import dev.garmincoach.mobile.i18n.Lang
import dev.garmincoach.mobile.state.AddStep
import dev.garmincoach.mobile.state.CoachStore
import dev.garmincoach.mobile.state.EditForm
import dev.garmincoach.mobile.state.FixedMealForm
import dev.garmincoach.mobile.state.FoodAddStore
import dev.garmincoach.mobile.state.FoodStore
import dev.garmincoach.mobile.text.FixedMealText
import dev.garmincoach.mobile.text.FoodText
import dev.garmincoach.mobile.text.Nova
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * ADR 0042 section 5 rows 18-22 (A1b): what every client send path puts in `nova`. Send bodies are read from the fake API; the group describes the food,
 * so an amount, kcal, count, unit or name edit never touches it (N7) and only a pick does.
 */
@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class NovaWriteTest {
    private fun JsonObject.nova(): JsonObject? = (this["nova"] as? JsonObject)
    private fun JsonObject.novaAbsentOrNull(): Boolean = this["nova"] == null || this["nova"] is JsonNull
    private fun JsonObject.novaGroup(): String? = nova()?.str("group")

    // ---- row 19: the estimate confirm list ----

    private class AddRig(val backend: FoodBackend, val food: FoodStore, val add: FoodAddStore)

    private fun TestScope.addRig(estimate: String, day: String = Fixtures.foodDay): AddRig {
        val backend = FoodBackend(mutableMapOf("POST /api/food/estimate" to Answer(body = estimate)), day)
        val env = foodEnv(backend.server)
        val food = FoodStore(env)
        val add = FoodAddStore(env, food, FakeScanner(), { true }, { "Google Gemini" })
        food.open(null)
        advanceUntilIdle()
        add.open("2026-12-01")
        advanceUntilIdle()
        return AddRig(backend, food, add)
    }

    private fun TestScope.confirm(r: AddRig) = run {
        r.add.setEstimateText("een cola en zalm")
        r.add.submitEstimate()
        advanceUntilIdle()
        assertIs<AddStep.Estimate>(r.add.step.value).form
    }

    @Test
    fun `the estimate confirm POST carries each items group and source`() = runTest {
        val r = addRig(Fixtures.adr42EstimatePhoto)
        val form = confirm(r)
        form.save {}
        advanceUntilIdle()
        val posts = r.backend.posts().map { it.obj() }
        assertEquals(listOf("4", "1", null), posts.map { it.novaGroup() })
        assertEquals(listOf("OFF", "ESTIMATE", null), posts.map { it.nova()?.str("source") })
        assertTrue(posts[2].novaAbsentOrNull(), "an item without a group sends none")
    }

    @Test
    fun `Aanpassen of amount kcal unit and name keeps the group and the POST carries it`() = runTest {
        val r = addRig(Fixtures.adr42EstimatePhoto)
        val form = confirm(r)
        val salmon = form.drafts.value[1]
        salmon.editing.value = true
        salmon.fields.name.value = "Zalm uit de oven"
        salmon.fields.amount.value = "150"
        salmon.fields.unit.value = FoodUnit.G
        salmon.fields.kcal.value = "300"
        assertEquals(NovaDto(1, NovaSource.ESTIMATE), salmon.current().nova)
        val cola = form.drafts.value[0]
        cola.editing.value = true
        cola.fields.unit.value = FoodUnit.SERVING
        cola.fields.amount.value = "1"
        form.save {}
        advanceUntilIdle()
        val posts = r.backend.posts().map { it.obj() }
        assertEquals("Zalm uit de oven", posts[1].str("name"))
        assertEquals("1", posts[1].novaGroup(), "the group survives the edit")
        assertEquals("ESTIMATE", posts[1].nova()?.str("source"))
        assertEquals("4", posts[0].novaGroup(), "also after a unit change")
        assertEquals("OFF", posts[0].nova()?.str("source"))
    }

    @Test
    fun `a source the app does not know is never sent`() = runTest {
        val r = addRig(Fixtures.adr42EstimatePhoto.replace("\"source\": \"ESTIMATE\"", "\"source\": \"MAGIC\""))
        val form = confirm(r)
        assertEquals(NovaSource.UNKNOWN, form.drafts.value[1].current().nova?.source)
        form.save {}
        advanceUntilIdle()
        val posts = r.backend.posts().map { it.obj() }
        assertTrue(posts[1].novaAbsentOrNull(), "UNKNOWN is decoded and never sent: ${posts[1]["nova"]}")
        assertEquals("4", posts[0].novaGroup(), "a known source still goes")
    }

    // ---- row 20: a recent re-add ----

    private fun recent(json: String) = ApiJson.decodeFromString(FoodRecentItem.serializer(), json)

    @Test
    fun `a recent re-add sends the group of an estimate and a quick item as it is and no other source`() = runTest {
        val r = addRig(Fixtures.adr42EstimatePhoto)
        val estimate = recent("""{"name":"Granola","source":"ESTIMATE","amount":40,"unit":"g","kcal":140,"nova":{"group":3,"source":"USER"}}""")
        val quick = recent("""{"name":"Koffie","source":"QUICK","amount":1,"unit":"serving","kcal":30,"nova":{"group":1,"source":"ESTIMATE"}}""")
        val off = recent("""{"name":"Kaas","source":"OFF","productCode":"871","amount":30,"unit":"g","kcal":90,"nova":{"group":3,"source":"OFF"}}""")
        val own = recent("""{"name":"Eigen","source":"OWN","ownProductId":5,"amount":30,"unit":"g","kcal":90,"nova":{"group":2,"source":"USER"}}""")
        val planned = recent("""{"name":"Soep","source":"MEALIE","recipeId":"r-1","amount":1,"unit":"serving","kcal":300,"nova":{"group":2,"source":"USER"}}""")
        val unknown = recent("""{"name":"Cola","source":"ESTIMATE","amount":330,"unit":"ml","kcal":139,"nova":{"group":4,"source":"MAGIC"}}""")
        // N18 row 20 names a recipe-less PLANNED/MEALIE item "re-added as QUICK": the app never offers one (canQuickAdd is false without a recipe id), so it sends
        // nothing at all; the lead rules whether that stays (see the hand-back).
        val fixedItem = recent("""{"name":"Havermout","source":"MEALIE","amount":60,"unit":"g","kcal":225,"nova":{"group":1,"source":"USER"}}""")
        assertFalse(r.add.canQuickAdd(fixedItem), "a recipe-less fixed meal item is not offered for a quick re-add")
        listOf(estimate, quick, off, own, planned, unknown, fixedItem).forEachIndexed { i, item -> r.add.addRecent(i, item); advanceUntilIdle() }
        val posts = r.backend.posts().map { it.obj() }
        assertEquals("3", posts[0].novaGroup())
        assertEquals("USER", posts[0].nova()?.str("source"), "a USER choice stays USER (N16)")
        assertEquals("1", posts[1].novaGroup())
        assertEquals("ESTIMATE", posts[1].nova()?.str("source"))
        assertTrue(posts[2].novaAbsentOrNull(), "OFF is the server's")
        assertTrue(posts[3].novaAbsentOrNull(), "an own product has none")
        assertTrue(posts[4].novaAbsentOrNull(), "a recipe item has none")
        assertTrue(posts[5].novaAbsentOrNull(), "an unknown source is never sent")
        assertEquals(6, posts.size, "the six offered items were added; the recipe-less fixed meal item was not")
    }

    // ---- row 10: the PATCH of the entry editor ----

    private class EditRig(val backend: FoodBackend, val food: FoodStore)

    private fun TestScope.editRig(): EditRig {
        val backend = FoodBackend(day = Fixtures.adr42FoodDayPartial)
        val food = FoodStore(foodEnv(backend.server))
        food.open(null)
        advanceUntilIdle()
        return EditRig(backend, food)
    }

    private fun EditRig.editor(id: Long): EditForm {
        food.closeEditor()
        assertTrue(food.openEditor(id))
        return assertNotNull(food.editor.value)
    }

    private fun EditRig.patch() = backend.server.seen.single { it.method == "PATCH" }.obj()

    @Test
    fun `the editor opens on the stored group and a save with no pick sends no nova`() = runTest {
        val r = editRig()
        val form = r.editor(51)
        assertEquals(1, form.novaChoice.value)
        form.save {}
        advanceUntilIdle()
        assertTrue(r.patch().novaAbsentOrNull(), "unchanged: ${r.patch()["nova"]}")
    }

    @Test
    fun `an edit of the amount alone leaves nova out of the PATCH`() = runTest {
        val r = editRig()
        val form = r.editor(52)
        form.fields.amount.value = "150"
        form.touched()
        form.save {}
        advanceUntilIdle()
        assertEquals("150", r.patch().str("amount")?.removeSuffix(".0"))
        assertTrue(r.patch().novaAbsentOrNull())
    }

    @Test
    fun `a different pick sends the group alone`() = runTest {
        val r = editRig()
        val form = r.editor(51)
        form.setNova(3)
        assertTrue(form.dirty.value, "a pick makes the form dirty")
        form.save {}
        advanceUntilIdle()
        assertEquals("3", r.patch().novaGroup())
        assertTrue(r.patch().nova()?.get("source").let { it == null || it is JsonNull }, "the server stamps USER: no source is sent")
    }

    @Test
    fun `Onbekend sends group null when a group was stored and nothing when none was`() = runTest {
        val stored = editRig()
        val form = stored.editor(52)
        form.setNova(null)
        form.save {}
        advanceUntilIdle()
        val nova = assertNotNull(stored.patch().nova(), "the clear travels as an object")
        assertTrue(nova.containsKey("group") && nova["group"] is JsonNull, "group null clears: $nova")

        val none = editRig()
        val quick = none.editor(54)
        quick.setNova(null)
        assertFalse(quick.dirty.value, "Onbekend over no group is no change")
        quick.save {}
        advanceUntilIdle()
        assertTrue(none.patch().novaAbsentOrNull())
    }

    @Test
    fun `picking and picking back sends nothing`() = runTest {
        val r = editRig()
        val form = r.editor(51)
        form.setNova(4)
        form.setNova(1)
        assertFalse(form.dirty.value)
        form.save {}
        advanceUntilIdle()
        assertTrue(r.patch().novaAbsentOrNull())
    }

    @Test
    fun `only a GARMIN entry has no control`() {
        assertFalse(Nova.editable(FoodSource.GARMIN))
        FoodSource.entries.filter { it != FoodSource.GARMIN }.forEach { assertTrue(Nova.editable(it), "$it") }
    }

    // ---- rows 21 and 22: the fixed meal ----

    private val items = listOf(
        dev.garmincoach.mobile.api.FixedMealItem("Havermout", 60.0, "g", 225.0, 8.0, 38.0, 4.0, nova = NovaDto(1, NovaSource.OFF)),
        dev.garmincoach.mobile.api.FixedMealItem("Banaan", 1.0, "serving", 105.0, null, null, null, nova = NovaDto(1, NovaSource.ESTIMATE)),
        dev.garmincoach.mobile.api.FixedMealItem("Kroket", 1.0, "serving", 200.0, 5.0, 20.0, 10.0),
    )

    private class FixedRig(val server: PlanServer, val form: FixedMealForm) {
        val puts get() = server.seen.filter { it.method == "PUT" }
        fun row(key: Int) = form.items.value.first { it.key == key }
        fun saved() = ApiJson.decodeFromString(CoachProfile.serializer(), puts.single().body ?: "").fixedMeals.single().items
    }

    private fun TestScope.fixedRig(meal: FixedMeal): FixedRig {
        val server = PlanServer { m, p, _, body ->
            when {
                p == "/api/coach/profile" && m == "GET" -> Answer(body = Fixtures.fixedMealsProfileGap)
                p == "/api/coach/profile" && m == "PUT" -> Answer(body = body ?: "{}")
                p == "/api/coach/connection" && m == "GET" -> Answer(body = Fixtures.planConnection)
                p == "/api/food/estimate-macros" && m == "POST" -> Answer(body = Fixtures.adr22ItemMacroEstimate)
                else -> Answer(404, problem("NOT_IN_TEST"))
            }
        }
        val coach = CoachStore(this, server.api(this), language = { "nl" })
        coach.reload()
        advanceUntilIdle()
        return FixedRig(server, FixedMealForm(this, coach, meal))
    }

    /** The gap profile's meal (the server knows its id) with the three items of [items]'s nova. */
    private fun meal(): FixedMeal {
        val stored = ApiJson.decodeFromString(CoachProfile.serializer(), Fixtures.fixedMealsProfileGap).fixedMeals.single()
        assertEquals(items.size, stored.items.size)
        return stored.copy(items = stored.items.mapIndexed { i, it -> it.copy(nova = items[i].nova) })
    }

    @Test
    fun `Maak dit je vaste keeps each entrys group and source`() {
        val day = ApiJson.decodeFromString(FoodDay.serializer(), Fixtures.adr42FoodDayPartial)
        val made = FixedMealText.fromEntries(MealSlot.LUNCH, day.entries, Lang.NL)
        assertEquals(
            listOf(NovaDto(1, NovaSource.OFF), NovaDto(4, NovaSource.ESTIMATE), NovaDto(1, NovaSource.USER), null),
            made.items.map { it.nova },
        )
        val unknown = day.entries.take(1).map { it.copy(nova = NovaDto(2, NovaSource.UNKNOWN)) }
        assertNull(FixedMealText.fromEntries(MealSlot.LUNCH, unknown, Lang.NL).items.single().nova, "an unknown source is never sent")
    }

    @Test
    fun `an untouched fixed meal and an amount edit save every items nova as it was`() = runTest {
        val g = fixedRig(meal())
        g.form.setAmount(0, "90")
        advanceUntilIdle()
        g.form.save {}
        advanceUntilIdle()
        assertEquals(listOf(NovaDto(1, NovaSource.OFF), NovaDto(1, NovaSource.ESTIMATE), null), g.saved().map { it.nova })
        assertEquals(90.0, g.saved()[0].amount, "the amount edit went through")
    }

    @Test
    fun `a pick sets USER and Onbekend sets none and each item is its own`() = runTest {
        val g = fixedRig(meal())
        g.form.setNova(0, 4)
        g.form.setNova(1, null)
        g.form.setNova(2, 2)
        assertEquals(listOf(4, null, 2), g.form.items.value.map { it.nova })
        g.form.setAmount(0, "90")
        assertEquals(4, g.row(0).nova, "an amount edit keeps a pick")
        g.form.save {}
        advanceUntilIdle()
        assertEquals(listOf(NovaDto(4, NovaSource.USER), null, NovaDto(2, NovaSource.USER)), g.saved().map { it.nova })
    }

    @Test
    fun `a pick alone makes the meal changed and picking what is shown does not`() = runTest {
        val g = fixedRig(meal())
        assertFalse(g.form.dirty.value)
        g.form.setNova(0, 1)
        assertFalse(g.form.dirty.value, "the group already shown")
        g.form.setNova(0, 3)
        assertTrue(g.form.dirty.value)
    }

    @Test
    fun `picking another group and picking the opening group again restores the original and is no change`() = runTest {
        val g = fixedRig(meal())
        g.form.setNova(0, 4)
        assertTrue(g.form.dirty.value)
        g.form.setNova(0, 1)
        assertFalse(g.form.dirty.value, "back on the group it opened with")
        assertEquals(1, g.row(0).nova)
        // an item without a group: pick, then Onbekend again
        g.form.setNova(2, 3)
        assertTrue(g.form.dirty.value)
        g.form.setNova(2, null)
        assertFalse(g.form.dirty.value)
        g.form.setNova(1, 3)
        g.form.setNova(1, 1)
        assertFalse(g.form.dirty.value, "an ESTIMATE item picked back is no change either")
        g.form.setNova(0, 4)
        g.form.setNova(0, 1)
        g.form.setAmount(0, "90")
        g.form.save {}
        advanceUntilIdle()
        assertEquals(listOf(NovaDto(1, NovaSource.OFF), NovaDto(1, NovaSource.ESTIMATE), null), g.saved().map { it.nova }, "the saved nova is the original, not USER")
    }

    // ---- row 18: estimate-macros ----

    @Test
    fun `the estimate-macros body sends nova null while the item keeps its own`() = runTest {
        val g = fixedRig(meal())
        advanceUntilIdle()
        val banana = 2
        g.form.setNova(banana, 3)
        g.form.estimate(banana)
        advanceUntilIdle()
        val sent = ApiJson.parseToJsonElement(g.server.seen.single { it.path == "/api/food/estimate-macros" }.body ?: "").jsonObject.getValue("item").jsonObject
        assertTrue(sent["nova"] == null || sent["nova"] is JsonNull, "the body carries no nova: ${sent["nova"]}")
        assertEquals(NovaDto(3, NovaSource.USER), g.row(banana).opened.nova, "the item keeps the pick")
        assertTrue(g.row(banana).filled, "the fill did happen")
        g.form.save {}
        advanceUntilIdle()
        assertEquals(NovaDto(3, NovaSource.USER), g.saved()[banana].nova)
    }

    // ---- the pure rules ----

    @Test
    fun `the PATCH key is the choice against the stored group`() {
        assertNull(Nova.patch(NovaDto(4, NovaSource.ESTIMATE), 4))
        assertNull(Nova.patch(null, null))
        assertEquals(NovaDto(group = 2), Nova.patch(NovaDto(4, NovaSource.ESTIMATE), 2))
        assertEquals(NovaDto(group = null), Nova.patch(NovaDto(4, NovaSource.USER), null))
        assertEquals(NovaDto(group = 1), Nova.patch(null, 1))
        assertNull(Nova.patch(NovaDto(7, NovaSource.USER), null), "a stored group outside 1..4 reads as none")
    }

    @Test
    fun `sent keeps a known source and drops the rest`() {
        assertEquals(NovaDto(2, NovaSource.USER), Nova.sent(NovaDto(2, NovaSource.USER)))
        assertNull(Nova.sent(NovaDto(2, NovaSource.UNKNOWN)))
        assertNull(Nova.sent(NovaDto(2, null)))
        assertNull(Nova.sent(NovaDto(5, NovaSource.OFF)))
        assertNull(Nova.sent(null))
        assertEquals(NovaDto(3, NovaSource.USER), Nova.picked(3))
        assertNull(Nova.picked(null))
        assertNull(Nova.picked(9))
    }

    @Test
    fun `the control has five options and the from line names the stored source`() {
        val nl = Nova.options(Lang.NL)
        assertEquals(listOf(1, 2, 3, 4, null), nl.map { it.group })
        assertEquals("4${FoodText.NBSP}·${FoodText.NBSP}Ultrabewerkt", nl[3].text)
        assertEquals("4, Ultrabewerkt", nl[3].spoken)
        assertEquals("Onbekend", nl[4].text)
        assertEquals("Unknown", Nova.options(Lang.EN)[4].text)
        assertEquals("NOVA-groep", Nova.fieldLabel(Lang.NL))
        assertEquals("Van Open Food Facts", Nova.fromLine(NovaDto(1, NovaSource.OFF), Lang.NL))
        assertEquals("Geschat", Nova.fromLine(NovaDto(1, NovaSource.ESTIMATE), Lang.NL))
        assertEquals("Door jou gekozen", Nova.fromLine(NovaDto(1, NovaSource.USER), Lang.NL))
        assertEquals("Chosen by you", Nova.fromLine(NovaDto(1, NovaSource.USER), Lang.EN))
        assertNull(Nova.fromLine(null, Lang.NL))
        assertNull(Nova.fromLine(NovaDto(1, NovaSource.UNKNOWN), Lang.NL))
        assertNull(Nova.fromLine(NovaDto(null, NovaSource.USER), Lang.NL))
    }

    @Test
    fun `the estimate item is spoken with its group`() {
        val items = ApiJson.decodeFromString(dev.garmincoach.mobile.api.EstimateResponse.serializer(), Fixtures.adr42EstimatePhoto).items
        assertTrue(FoodText.estimateItemSpoken(items[1], Lang.NL).endsWith("NOVA-groep 1, Onbewerkt, geschat"))
        assertTrue(FoodText.estimateItemSpoken(items[0], Lang.NL).contains("NOVA-groep 4, Ultrabewerkt"))
        assertFalse(FoodText.estimateItemSpoken(items[2], Lang.NL).contains("NOVA"))
    }
}
