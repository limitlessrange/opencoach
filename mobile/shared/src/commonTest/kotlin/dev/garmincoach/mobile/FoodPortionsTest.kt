package dev.garmincoach.mobile

import dev.garmincoach.mobile.api.ApiJson
import dev.garmincoach.mobile.api.EstimateResponse
import dev.garmincoach.mobile.api.FoodEntry
import dev.garmincoach.mobile.api.FoodPortion
import dev.garmincoach.mobile.api.FoodProduct
import dev.garmincoach.mobile.api.FoodRecentItem
import dev.garmincoach.mobile.api.FoodSource
import dev.garmincoach.mobile.api.FoodUnit
import dev.garmincoach.mobile.api.MealSlot
import dev.garmincoach.mobile.api.PortionList
import dev.garmincoach.mobile.i18n.Lang
import dev.garmincoach.mobile.i18n.food
import dev.garmincoach.mobile.i18n.portion
import dev.garmincoach.mobile.state.AddStep
import dev.garmincoach.mobile.state.EditForm
import dev.garmincoach.mobile.state.FoodAddStore
import dev.garmincoach.mobile.state.FoodStore
import dev.garmincoach.mobile.state.PortionCatalog
import dev.garmincoach.mobile.text.FoodField
import dev.garmincoach.mobile.text.FoodText
import dev.garmincoach.mobile.text.Portions
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Natural portions (ADR 0030): the stepper maths, the words, the estimate rows, the entry editor and the product step, against the web's twin behaviour. */
@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class FoodPortionsTest {
    /** U+00A0 by its code (N24). */
    private val nb = Char(0xA0)
    private val strict = Json { ignoreUnknownKeys = false }
    private val words = Portions.FALLBACK

    // ---- the maths and the words ----

    @Test
    fun `the stepper goes in halves up to one and in ones above it`() {
        assertEquals(listOf(1.0, 2.0, 3.0), generateSequence(0.5) { Portions.step(it, 1) }.drop(1).take(3).toList())
        assertEquals(listOf(2.0, 1.0, 0.5, 0.5), generateSequence(3.0) { Portions.step(it, -1) }.drop(1).take(4).toList())
        assertEquals(1.0, Portions.step(0.5, 1))
    }

    @Test
    fun `a typed count off the grid lands on the grid first`() {
        assertEquals(2.0, Portions.step(2.5, -1))
        assertEquals(3.0, Portions.step(2.5, 1))
        assertEquals(1.0, Portions.step(0.7, 1))
        assertEquals(0.5, Portions.step(0.7, -1))
    }

    @Test
    fun `the count never goes below one half or above the 3000 limit of its portion`() {
        assertEquals("0,5", Portions.stepped("0,5", -1, 10.0, Lang.NL))
        assertEquals("30", Portions.stepped("30", 1, 100.0, Lang.NL))
        assertEquals("2", Portions.stepped("", 1, 10.0, Lang.NL), "a blank text steps from 1")
        assertEquals(100.0, Portions.maxCount(10.0))
    }

    @Test
    fun `exactly one takes the singular and anything else the plural`() {
        assertEquals("1${nb}plakje", Portions.countText(words, "plakje", 1.0, Lang.NL))
        assertEquals("4${nb}plakjes", Portions.countText(words, "plakje", 4.0, Lang.NL))
        assertEquals("0,5${nb}plakjes", Portions.countText(words, "plakje", 0.5, Lang.NL))
        assertEquals("2${nb}boterhammen", Portions.countText(words, "boterham", 2.0, Lang.NL))
        assertEquals("1${nb}slice of bread", Portions.countText(words, "boterham", 1.0, Lang.EN))
        assertEquals("2${nb}glasses", Portions.countText(words, "glas", 2.0, Lang.EN))
        assertEquals("zakje", Portions.word(words, "zakje", 3.0, Lang.NL))
    }

    @Test
    fun `grams per portion read like the words say`() {
        assertEquals("10${nb}g per plakje", Portions.perText(words, FoodPortion("plakje", grams = 10.0), Lang.NL))
        assertEquals("150${nb}ml per cup", Portions.perText(words, FoodPortion("kopje", ml = 150.0), Lang.EN))
        assertNull(Portions.perText(words, FoodPortion("plakje", grams = 0.0), Lang.NL))
    }

    @Test
    fun `the local copy of the list equals the list of the endpoint and both languages have the same portion words`() {
        assertEquals(strict.decodeFromString(PortionList.serializer(), Fixtures.foodPortions).portions, Portions.FALLBACK)
        assertEquals(Lang.NL.portion.keys, Lang.EN.portion.keys)
        assertEquals("{count} {portion}", Lang.NL.portion["portion.count"])
        assertEquals("{grams} g per {portion}", Lang.EN.portion["portion.grams"])
    }

    @Test
    fun `the portion catalog reads the endpoint once and keeps the local copy when it fails`() = runTest {
        val ok = FoodBackend()
        val env = foodEnv(ok.server)
        val catalog = PortionCatalog(this, env.api)
        assertEquals(Portions.FALLBACK, catalog.list.value)
        catalog.ensureLoaded()
        catalog.ensureLoaded()
        advanceUntilIdle()
        assertEquals(1, ok.server.count("GET /api/food/portions"))
        assertEquals(10, catalog.list.value.size)
        val down = FoodBackend(mutableMapOf("GET /api/food/portions" to Answer(502, problem("FOOD_SOURCE_UNAVAILABLE"))))
        val failing = PortionCatalog(this, foodEnv(down.server).api)
        failing.ensureLoaded()
        advanceUntilIdle()
        assertEquals(Portions.FALLBACK, failing.list.value)
    }

    // ---- the DTOs ----

    @Test
    fun `the estimate and the day with portions decode strictly and a plain item has none`() {
        val items = strict.decodeFromString(EstimateResponse.serializer(), Fixtures.foodEstimatePortions).items
        assertEquals(FoodPortion("plakje", grams = 10.0), items[0].portion)
        assertEquals(4.0, items[0].count)
        assertNull(items[2].portion)
        assertNull(items[2].count)
        val day = foodDay(Fixtures.foodDayPortions)
        assertEquals(4.0, day.entries.first { it.id == 61L }.count)
        assertNull(day.entries.first { it.id == 63L }.portion)
        val product = strict.decodeFromString(FoodProduct.serializer(), Fixtures.foodBarcodePortion)
        assertEquals(FoodPortion("plakje", grams = 10.0), product.portion)
        assertEquals(10.0, product.portion?.size)
        assertEquals(FoodUnit.G, product.portion?.unit)
    }

    @Test
    fun `the day row and the recent line say 4 plakjes and 2 boterhammen`() {
        val day = foodDay(Fixtures.foodDayPortions)
        assertEquals("4${nb}plakjes", FoodText.entryRow(day.entries.first { it.id == 61L }, Lang.NL).amount)
        assertEquals("2${nb}boterhammen", FoodText.entryRow(day.entries.first { it.id == 62L }, Lang.NL).amount)
        assertEquals("40${nb}g", FoodText.entryRow(day.entries.first { it.id == 63L }, Lang.NL).amount)
        val recent = FoodRecentItem(name = "Kalkoenfilet", source = FoodSource.ESTIMATE, amount = 20.0, unit = FoodUnit.G, kcal = 22.0, portion = FoodPortion("plakje", grams = 10.0), count = 2.0)
        assertEquals("2${nb}plakjes · 22${nb}kcal", FoodText.recentLine(recent, Lang.NL))
        assertEquals("20${nb}g · 22${nb}kcal", FoodText.recentLine(recent.copy(portion = null, count = null), Lang.NL))
    }

    @Test
    fun `kcal per 100 g keeps its per and its unit together`() {
        val line = FoodText.perHundred(dev.garmincoach.mobile.api.Per100(kcal = 120.0), FoodUnit.G, Lang.NL)
        assertEquals("120${nb}kcal per${nb}100${nb}g", line)
    }

    // ---- the estimate confirm ----

    private fun TestScope.estimating(): Pair<FoodBackend, dev.garmincoach.mobile.state.EstimateConfirmForm> {
        val backend = FoodBackend(mutableMapOf("POST /api/food/estimate" to Answer(body = Fixtures.foodEstimatePortions)))
        val env = foodEnv(backend.server)
        val food = FoodStore(env)
        val add = FoodAddStore(env, food, FakeScanner(), { true }, { "Google Gemini" })
        food.open(null)
        advanceUntilIdle()
        add.open("2026-12-01")
        advanceUntilIdle()
        add.setEstimateText("4 plakjes kalkoenfilet")
        add.submitEstimate()
        advanceUntilIdle()
        return backend to assertIs<AddStep.Estimate>(add.step.value).form
    }

    @Test
    fun `a counted item shows its count and a step recomputes amount kcal and macros proportionally`() = runTest {
        val (_, form) = estimating()
        val turkey = form.drafts.value[0]
        assertEquals("4", turkey.counted?.count?.value)
        assertEquals("40", turkey.fields.amount.value)
        turkey.step(1)
        assertEquals("5", turkey.counted?.count?.value)
        assertEquals("50", turkey.fields.amount.value)
        assertEquals("55", turkey.fields.kcal.value)
        assertEquals("11,3", turkey.fields.protein.value)
        repeat(6) { turkey.step(-1) }
        assertEquals("0,5", turkey.counted?.count?.value)
        assertEquals("5", turkey.fields.amount.value)
        assertEquals("5,5", turkey.fields.kcal.value)
        // a plain item has no count at all
        assertNull(form.drafts.value[2].counted)
    }

    @Test
    fun `typing a size scales from the base nutrition per portion and never compounds`() = runTest {
        val (_, form) = estimating()
        val turkey = form.drafts.value[0]
        turkey.setSize("15")
        assertEquals("60", turkey.fields.amount.value)
        assertEquals("66", turkey.fields.kcal.value)
        turkey.setSize("1")
        turkey.setSize("10")
        assertEquals("44", turkey.fields.kcal.value)
        assertEquals("40", turkey.fields.amount.value)
    }

    @Test
    fun `kcal typed in Aanpassen is the new nutrition per portion at the current count`() = runTest {
        val (_, form) = estimating()
        val turkey = form.drafts.value[0]
        turkey.fields.kcal.value = "80"
        turkey.typedNutrition()
        turkey.step(1)
        assertEquals("100", turkey.fields.kcal.value)
    }

    @Test
    fun `saving a counted item sends the portion and the count and a plain item sends neither`() = runTest {
        val (backend, form) = estimating()
        form.drafts.value[0].step(1)
        var done = false
        form.save { done = true }
        advanceUntilIdle()
        assertTrue(done)
        val posts = backend.posts().map { it.obj() }
        assertEquals(listOf("Kalkoenfilet", "Volkoren boterham", "Appel"), posts.map { it.str("name") })
        val first = posts[0]
        assertEquals(5.0, first.num("count"))
        assertEquals(50.0, first.num("amount"))
        assertEquals("g", first.str("unit"))
        val portion = assertNotNull(first["portion"] as? kotlinx.serialization.json.JsonObject)
        assertEquals("plakje", (portion["name"] as kotlinx.serialization.json.JsonPrimitive).content)
        assertEquals(10.0, portion.num("grams"))
        assertTrue(portion["ml"] is JsonNull)
        assertEquals(2.0, posts[1].num("count"))
        assertTrue(posts[2]["portion"] is JsonNull)
        assertTrue(posts[2]["count"] is JsonNull)
    }

    @Test
    fun `a count that makes the amount too large stops before any request and shows the amount word`() = runTest {
        val (backend, form) = estimating()
        val turkey = form.drafts.value[0]
        turkey.setCount("400")
        form.save {}
        advanceUntilIdle()
        assertTrue(backend.posts().isEmpty())
        assertEquals("error.INVALID_NUTRITION.amount", turkey.errors.value[FoodField.AMOUNT])
        assertTrue(Lang.NL.food["error.INVALID_NUTRITION.amount"].isNotBlank())
        assertTrue(turkey.editing.value)
    }

    @Test
    fun `an out of range answer of the server on an estimate item shows the amount word under it`() = runTest {
        val (backend, form) = estimating()
        backend.overrides["POST /api/food/entries"] = invalid("amount")
        form.save {}
        advanceUntilIdle()
        assertEquals("error.INVALID_NUTRITION.amount", form.drafts.value[0].errors.value[FoodField.AMOUNT])
    }

    // ---- the entry editor ----

    private fun TestScope.editing(id: Long, overrides: MutableMap<String, Answer> = mutableMapOf()): Pair<FoodBackend, EditForm> {
        val backend = FoodBackend(overrides, day = Fixtures.foodDayPortions)
        val store = FoodStore(foodEnv(backend.server))
        store.open(null)
        advanceUntilIdle()
        assertTrue(store.openEditor(id))
        advanceUntilIdle()
        return backend to assertNotNull(store.editor.value)
    }

    @Test
    fun `an entry with a portion edits its count and the preview follows`() = runTest {
        val (_, form) = editing(61)
        assertEquals(EditForm.Kind.COUNT, form.kind)
        assertEquals("4", form.count.value)
        form.step(1)
        assertEquals("5", form.count.value)
        assertEquals("55", form.fields.kcal.value)
        assertTrue(form.dirty.value)
    }

    @Test
    fun `a count change sends the count alone and the server reuses the grams per portion`() = runTest {
        val (backend, form) = editing(61)
        form.step(1)
        var done = false
        form.save { done = true }
        advanceUntilIdle()
        assertTrue(done)
        val patch = backend.server.seen.single { it.method == "PATCH" }
        assertEquals("/api/food/entries/61", patch.path)
        val body = patch.obj()
        assertEquals(5.0, body.num("count"))
        assertEquals("LUNCH", body.str("slot"))
        listOf("portion", "amount", "unit", "kcal", "proteinG", "carbsG", "fatG", "name", "source").forEach { key ->
            assertTrue(body[key] == null || body[key] is JsonNull, "$key must not be sent")
        }
    }

    @Test
    fun `an Open Food Facts entry with a portion also sends the count alone`() = runTest {
        val (backend, form) = editing(62)
        assertEquals(EditForm.Kind.COUNT, form.kind)
        form.step(1)
        form.save {}
        advanceUntilIdle()
        val body = backend.server.seen.single { it.method == "PATCH" }.obj()
        assertEquals(3.0, body.num("count"))
        assertTrue(body["portion"] == null || body["portion"] is JsonNull)
        assertTrue(body["productCode"] == null || body["productCode"] is JsonNull)
    }

    @Test
    fun `a rename alone sends the name and the count and never the rounded nutrition`() = runTest {
        val (backend, form) = editing(61)
        form.fields.name.value = "Kalkoen"
        form.touched()
        form.save {}
        advanceUntilIdle()
        val body = backend.server.seen.single { it.method == "PATCH" }.obj()
        assertEquals("Kalkoen", body.str("name"))
        assertEquals(4.0, body.num("count"))
        listOf("kcal", "proteinG", "carbsG", "fatG", "portion", "amount").forEach { key -> assertTrue(body[key] == null || body[key] is JsonNull, "$key must not be sent") }
    }

    @Test
    fun `typed nutrition on a counted estimate entry sends all four values with the count`() = runTest {
        val (backend, form) = editing(61)
        form.fields.kcal.value = "50"
        form.typedNutrition()
        form.save {}
        advanceUntilIdle()
        val body = backend.server.seen.single { it.method == "PATCH" }.obj()
        assertEquals(50.0, body.num("kcal"))
        assertEquals(9.0, body.num("proteinG"))
        assertEquals(4.0, body.num("count"))
    }

    @Test
    fun `a count above 100 is stopped locally and the stepper stops at 100`() = runTest {
        val (backend, form) = editing(61)
        form.setCount("101")
        form.save {}
        advanceUntilIdle()
        assertTrue(backend.server.seen.none { it.method == "PATCH" })
        assertEquals("error.INVALID_NUTRITION.amount", form.fieldErrors.value[FoodField.AMOUNT])
        assertEquals(100.0, Portions.maxCount(5.0))
        assertEquals("100", Portions.stepped("100", 1, 5.0, Lang.NL))
        assertEquals(30.0, Portions.maxCount(100.0))
    }

    @Test
    fun `a typed size is checked against 500 and 1000 for a bord and a portie`() = runTest {
        assertTrue(Portions.sizeOk("plakje", 500.0))
        assertTrue(!Portions.sizeOk("plakje", 500.5))
        assertTrue(Portions.sizeOk("bord", 1000.0))
        assertTrue(!Portions.sizeOk("portie", 1001.0))
        assertTrue(!Portions.sizeOk("plakje", 0.0))
        assertEquals("Een portie is meer dan 0 en hoogstens 500${nb}g.", Portions.sizeRangeText("plakje", FoodUnit.G, Lang.NL))
        assertEquals("A portion is more than 0 and at most 1000${nb}ml.", Portions.sizeRangeText("bord", FoodUnit.ML, Lang.EN))
        val (backend, form) = estimating()
        val turkey = form.drafts.value[0]
        turkey.setSize("600")
        form.save {}
        advanceUntilIdle()
        assertTrue(backend.posts().isEmpty())
        assertTrue(turkey.sizeBad.value)
        assertTrue(FoodField.AMOUNT !in turkey.errors.value)
        turkey.setPortionName("bord")
        turkey.setSize("600")
        form.save {}
        advanceUntilIdle()
        assertTrue(!turkey.sizeBad.value)
    }

    @Test
    fun `a server amount error while the size was edited shows the size word`() = runTest {
        val (backend, form) = estimating()
        val turkey = form.drafts.value[0]
        turkey.setSize("20")
        backend.overrides["POST /api/food/entries"] = invalid("amount")
        form.save {}
        advanceUntilIdle()
        assertTrue(turkey.sizeBad.value)
        assertTrue(FoodField.AMOUNT !in turkey.errors.value)
        // the count was the edited field: the amount word stays with the count
        val (backend2, form2) = estimating()
        val t2 = form2.drafts.value[0]
        t2.step(1)
        backend2.overrides["POST /api/food/entries"] = invalid("amount")
        form2.save {}
        advanceUntilIdle()
        assertTrue(!t2.sizeBad.value)
        assertEquals("error.INVALID_NUTRITION.amount", t2.errors.value[FoodField.AMOUNT])
    }

    @Test
    fun `an out of range answer for a count shows the error word`() = runTest {
        val (_, form) = editing(61, mutableMapOf("PATCH /api/food/entries/61" to invalid("amount")))
        form.step(1)
        form.save {}
        advanceUntilIdle()
        assertEquals("error.INVALID_NUTRITION.amount", form.fieldErrors.value[FoodField.AMOUNT])
        assertTrue(Lang.NL.food[form.fieldErrors.value.getValue(FoodField.AMOUNT)].isNotBlank())
    }

    @Test
    fun `a count that is not a number stops before the request`() = runTest {
        val (backend, form) = editing(61)
        form.setCount("")
        form.save {}
        advanceUntilIdle()
        assertTrue(backend.server.seen.none { it.method == "PATCH" })
        assertEquals("error.INVALID_NUTRITION.amount", form.fieldErrors.value[FoodField.AMOUNT])
    }

    @Test
    fun `an entry without a portion keeps its amount editor`() = runTest {
        val (_, form) = editing(63)
        assertEquals(EditForm.Kind.FREE, form.kind)
    }

    // ---- a product with a portion ----

    private fun TestScope.productStep(): Pair<FoodBackend, dev.garmincoach.mobile.state.AmountForm> {
        val backend = FoodBackend()
        val env = foodEnv(backend.server)
        val food = FoodStore(env)
        val add = FoodAddStore(env, food, FakeScanner(), { true }, { "Google Gemini" })
        food.open(null)
        advanceUntilIdle()
        add.open("2026-12-01")
        advanceUntilIdle()
        add.openProduct(ApiJson.decodeFromString(FoodProduct.serializer(), Fixtures.foodBarcodePortion))
        return backend to assertIs<AddStep.Amount>(add.step.value).form
    }

    @Test
    fun `a product with a portion opens as a count of it with the nutrition of count times grams`() = runTest {
        val (_, form) = productStep()
        assertTrue(form.asPortion.value)
        assertEquals("4", form.count.value)
        assertEquals(44.0, form.nutrition()?.kcal)
        form.step(1)
        assertEquals(55.0, form.nutrition()?.kcal)
    }

    @Test
    fun `adding a product by its count sends the portion and the count and the switch to grams drops them`() = runTest {
        val (backend, form) = productStep()
        form.slotChosen(MealSlot.LUNCH)
        form.step(1)
        form.save {}
        advanceUntilIdle()
        val counted = backend.posts().single().obj()
        assertEquals(5.0, counted.num("count"))
        assertEquals(50.0, counted.num("amount"))
        assertEquals("8710400123999", counted.str("productCode"))
        assertEquals("plakje", ((counted["portion"] as kotlinx.serialization.json.JsonObject)["name"] as kotlinx.serialization.json.JsonPrimitive).content)

        val (backend2, grams) = productStep()
        grams.slotChosen(MealSlot.LUNCH)
        grams.setAsPortion(false)
        assertEquals("40", grams.fields.amount.value)
        assertEquals(FoodUnit.G, grams.fields.unit.value)
        grams.save {}
        advanceUntilIdle()
        val plain = backend2.posts().single().obj()
        assertEquals(40.0, plain.num("amount"))
        assertTrue(plain["portion"] is JsonNull)
        assertTrue(plain["count"] is JsonNull)
    }

    @Test
    fun `a product without a portion keeps grams and no count`() = runTest {
        val backend = FoodBackend()
        val env = foodEnv(backend.server)
        val form = dev.garmincoach.mobile.state.AmountForm(env, "2026-12-01", MealSlot.LUNCH, ApiJson.decodeFromString(FoodProduct.serializer(), Fixtures.foodBarcode), onSaved = { _, _ -> })
        assertNull(form.portion)
        assertEquals(false, form.asPortion.value)
        form.save {}
        advanceUntilIdle()
        assertTrue(backend.posts().single().obj()["count"] is JsonNull)
    }

    @Test
    fun `a recent item with a portion opens its product as that count`() = runTest {
        val backend = FoodBackend()
        val env = foodEnv(backend.server)
        val food = FoodStore(env)
        val add = FoodAddStore(env, food, FakeScanner(), { true }, { "Google Gemini" })
        food.open(null)
        advanceUntilIdle()
        add.open("2026-12-01")
        advanceUntilIdle()
        val item = FoodRecentItem(
            name = "Ovengebakken kalkoenfilet", source = FoodSource.OFF, productCode = "8710400123999", amount = 20.0, unit = FoodUnit.G, kcal = 22.0,
            per100 = dev.garmincoach.mobile.api.Per100(kcal = 110.0), portion = FoodPortion("plakje", grams = 10.0), count = 2.0,
        )
        add.openRecent(item)
        val form = assertIs<AddStep.Amount>(add.step.value).form
        assertEquals("2", form.count.value)
        assertTrue(form.asPortion.value)
    }

    @Test
    fun `the entry DTO keeps working for an entry the server sends without a portion`() {
        val entry = ApiJson.decodeFromString(FoodEntry.serializer(), """{"id":1,"slot":"LUNCH","source":"QUICK","name":"x","amount":1,"unit":"serving","kcal":1}""")
        assertNull(entry.portion)
        assertNull(entry.count)
    }
}
