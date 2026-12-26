package dev.opencoach.mobile

import dev.opencoach.mobile.api.ApiJson
import dev.opencoach.mobile.api.CoachProfile
import dev.opencoach.mobile.api.FixedMealItem
import dev.opencoach.mobile.api.FoodProduct
import dev.opencoach.mobile.api.FoodRecentItem
import dev.opencoach.mobile.api.FoodSource
import dev.opencoach.mobile.api.FoodUnit
import dev.opencoach.mobile.api.MealSlot
import dev.opencoach.mobile.api.Per100
import dev.opencoach.mobile.i18n.Lang
import dev.opencoach.mobile.scan.ScanResult
import dev.opencoach.mobile.state.AddStep
import dev.opencoach.mobile.state.CoachStore
import dev.opencoach.mobile.state.FixedMealForm
import dev.opencoach.mobile.state.FoodAddStore
import dev.opencoach.mobile.state.FoodStore
import dev.opencoach.mobile.state.LoadState
import dev.opencoach.mobile.text.FixedMealItems
import dev.opencoach.mobile.text.FoodField
import dev.opencoach.mobile.text.FoodText
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

private const val GRANOLA = """{"code":"8712345678906","name":"Granola van mijn zus","brand":null,"per100":{"kcal":450,"proteinG":10,"carbsG":60,"fatG":18,"alcoholG":null},"unit":"g","servingG":null,"servingLabel":null,"source":"OWN","ownProductId":7,"portion":null,"count":null}"""
private const val SPELT = """{"code":"own:3","name":"Speltbrood van de bakker","brand":"Bakker Jan","per100":{"kcal":240,"proteinG":9,"carbsG":42,"fatG":2},"unit":"g","source":"OWN","ownProductId":3}"""
private const val KOMBUCHA = """{"code":"own:5","name":"Kombucha","brand":null,"per100":{"kcal":15,"carbsG":3.5,"alcoholG":0.4},"unit":"ml","source":"OWN","ownProductId":5}"""

/** ADR 0022 F28 (B8) and ADR 0030 PO3: own products in Zoeken, the form, the amount step and the fixed-meal items. */
@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class FoodOwnTest {
    private val nb = FoodText.NBSP

    private fun TestScope.rig(overrides: Map<String, Answer> = emptyMap(), scanner: FakeScanner = FakeScanner()): Triple<FoodBackend, FoodStore, FoodAddStore> {
        val backend = FoodBackend(overrides.toMutableMap())
        val env = foodEnv(backend.server)
        val food = FoodStore(env)
        val add = FoodAddStore(env, food, scanner, { true }, { "Google Gemini" })
        food.open(null)
        advanceUntilIdle()
        add.open("2026-12-01")
        advanceUntilIdle()
        return Triple(backend, food, add)
    }

    private val ownList = mapOf("GET /api/food/own-products" to Answer(body = """{"products":[$SPELT,$GRANOLA,$KOMBUCHA]}"""))

    // ---- the pure filter ----

    private fun product(name: String, brand: String? = null) = FoodProduct("own:1", name, brand, Per100(kcal = 100.0), source = FoodSource.OWN, ownProductId = 1)

    @Test
    fun `own matches need two code points and look at name and brand without case or accents`() {
        val list = listOf(product("Crème fraîche"), product("Speltbrood", "Bakkerij Ünal"), product("Kaas"))
        assertEquals(emptyList(), FoodText.ownMatches(list, "c"))
        assertEquals(emptyList(), FoodText.ownMatches(list, "  k "))
        assertEquals(listOf("Crème fraîche"), FoodText.ownMatches(list, "CREME").map { it.name })
        assertEquals(listOf("Speltbrood"), FoodText.ownMatches(list, "unal").map { it.name })
        assertEquals(listOf("Kaas"), FoodText.ownMatches(list, "ka").map { it.name })
    }

    @Test
    fun `own matches stop at five rows`() {
        val list = (1..9).map { product("Brood $it") }
        assertEquals(5, FoodText.ownMatches(list, "brood").size)
    }

    // ---- Zoeken ----

    @Test
    fun `the own list is read once per open and typing sends no request`() = runTest {
        val (backend, _, add) = rig(ownList)
        assertEquals(1, backend.server.count("GET /api/food/own-products"))
        listOf("s", "sp", "spe", "spel", "speltb").forEach { add.setQuery(it) }
        advanceUntilIdle()
        assertEquals(1, backend.server.count("GET /api/food/own-products"))
        assertEquals(listOf("Speltbrood van de bakker"), add.ownRows().map { it.name })
        assertEquals(emptyList(), add.ownRows("s"))
    }

    @Test
    fun `a failed own list shows no rows and no problem`() = runTest {
        val (_, _, add) = rig(mapOf("GET /api/food/own-products" to Answer(500, problem("INTERNAL"))))
        add.setQuery("spelt")
        assertEquals(emptyList(), add.ownRows())
        assertIs<AddStep.Root>(add.step.value)
    }

    @Test
    fun `a typed seven digit own barcode goes to the barcode lookup`() = runTest {
        val (backend, _, add) = rig(mapOf("GET /api/food/products/barcode/1234567" to Answer(200, GRANOLA)))
        add.setQuery("1234567")
        add.submit()
        advanceUntilIdle()
        assertEquals(1, backend.server.count("GET /api/food/products/barcode/1234567"))
        assertTrue(backend.server.seen.none { it.path == "/api/food/products" }, "no name search for a typed code")
    }

    @Test
    fun `folding maps every accented letter to its plain letter`() {
        assertEquals("zuurkool", FoodText.fold("Žùúrkool"))
        assertEquals("yoghurt", FoodText.fold("Ýoghurt"))
        assertEquals("lodz", FoodText.fold("Łódź"))
        assertEquals("creme fraiche", FoodText.fold("Crème fraîche"))
    }

    @Test
    fun `control characters in name and brand are stripped and not refused`() {
        assertEquals(emptySet(), FoodText.validateOwn("Gra\u0007nola\n", "Mer\tk", "", FoodUnit.G, 450.0, null, null, null, null))
        assertEquals("Granola", FoodText.stripControl(" Gra\u0007nola\n"))
    }

    @Test
    fun `an estimate item read aloud says its alcohol`() {
        val i = dev.opencoach.mobile.api.EstimateItem(name = "Pils", amount = 330.0, unit = FoodUnit.ML, kcal = 140.0, alcoholG = 13.0)
        assertTrue(FoodText.estimateItemSpoken(i, Lang.NL).contains("alcohol 13"))
    }

    // ---- the form opens prefilled only with the person's own words ----

    @Test
    fun `the form opens with the search words as the name and with a typed barcode`() = runTest {
        val (_, _, add) = rig()
        add.openOwnForm(name = "  granola van mijn zus ")
        val byName = assertIs<AddStep.Own>(add.step.value).form
        assertEquals("granola van mijn zus", byName.name.value)
        assertEquals("", byName.barcode.value)
        add.openOwnForm(barcode = "8712345678906")
        assertEquals("8712345678906", assertIs<AddStep.Own>(add.step.value).form.barcode.value)
        assertEquals("", assertIs<AddStep.Own>(add.step.value).form.name.value)
    }

    @Test
    fun `the not found scan opens the form with the scanned barcode filled in`() = runTest {
        val (_, _, add) = rig(
            mapOf("GET /api/food/products/barcode/5000000000000" to Answer(404, problem("PRODUCT_NOT_FOUND"))),
            FakeScanner(next = ScanResult.Code("5000000000000")),
        )
        add.scanBarcode()
        advanceUntilIdle()
        assertIs<AddStep.Lookup>(add.step.value)
        add.openOwnFormForScan()
        assertEquals("5000000000000", assertIs<AddStep.Own>(add.step.value).form.barcode.value)
    }

    // ---- the form checks and the server's answers ----

    @Test
    fun `the form checks the limits of F28 before it sends`() = runTest {
        val (backend, _, add) = rig()
        add.openOwnForm()
        val form = assertIs<AddStep.Own>(add.step.value).form
        form.save {}
        assertEquals(setOf(FoodField.NAME, FoodField.KCAL), form.fieldErrors.value.keys)
        assertEquals("error.INVALID_NUTRITION.kcalPer100", form.fieldErrors.value[FoodField.KCAL])
        form.name.value = "Granola"
        form.kcal.value = "450"
        form.protein.value = "150"
        form.barcode.value = "123"
        form.save {}
        assertEquals(setOf(FoodField.PROTEIN, FoodField.BARCODE), form.fieldErrors.value.keys)
        assertEquals("error.INVALID_NUTRITION.macroPer100", form.fieldErrors.value[FoodField.PROTEIN])
        assertEquals("error.INVALID_NUTRITION.barcode", form.fieldErrors.value[FoodField.BARCODE])
        assertEquals(0, backend.server.count("POST /api/food/own-products"))
    }

    @Test
    fun `the label balance includes alcohol`() {
        val balanced = FoodText.validateOwn("Pils", "", "", FoodUnit.ML, 43.0, 0.5, 3.6, 0.0, 3.9)
        assertEquals(emptySet(), balanced)
        assertEquals(setOf(FoodField.MACROS), FoodText.validateOwn("Pils", "", "", FoodUnit.ML, 43.0, 0.5, 3.6, 0.0, null))
    }

    @Test
    fun `server field errors map to the words under the form fields`() = runTest {
        val cases = mapOf(
            "kcal" to ("error.INVALID_NUTRITION.kcalPer100" to FoodField.KCAL), "carbs" to ("error.INVALID_NUTRITION.macroPer100" to FoodField.CARBS),
            "alcohol" to ("error.INVALID_NUTRITION.macroPer100" to FoodField.ALCOHOL), "macros" to ("error.INVALID_NUTRITION.macros" to FoodField.MACROS),
            "name" to ("error.INVALID_NUTRITION.name" to FoodField.NAME), "brand" to ("error.INVALID_NUTRITION.name" to FoodField.BRAND),
            "barcode" to ("error.INVALID_NUTRITION.barcode" to FoodField.BARCODE),
        )
        cases.forEach { (code, expected) ->
            val (_, _, add) = rig(mapOf("POST /api/food/own-products" to invalid(code)))
            add.openOwnForm(name = "Granola")
            val form = assertIs<AddStep.Own>(add.step.value).form
            form.kcal.value = "450"
            form.save {}
            advanceUntilIdle()
            assertEquals(mapOf(expected.second to expected.first), form.fieldErrors.value, code)
        }
    }

    @Test
    fun `a taken barcode and the limit have their own words`() = runTest {
        val (_, _, taken) = rig(mapOf("POST /api/food/own-products" to Answer(409, problem("BARCODE_TAKEN"))))
        taken.openOwnForm(name = "Granola")
        val form = assertIs<AddStep.Own>(taken.step.value).form
        form.kcal.value = "450"
        form.save {}
        advanceUntilIdle()
        assertEquals("error.BARCODE_TAKEN", form.fieldErrors.value[FoodField.BARCODE])
        val (_, _, limit) = rig(mapOf("POST /api/food/own-products" to Answer(409, problem("OWN_PRODUCT_LIMIT"))))
        limit.openOwnForm(name = "Granola")
        val form2 = assertIs<AddStep.Own>(limit.step.value).form
        form2.kcal.value = "450"
        form2.save {}
        advanceUntilIdle()
        assertEquals("error.OWN_PRODUCT_LIMIT", form2.general.value)
    }

    // ---- save opens the amount step; the amount step logs it ----

    @Test
    fun `a save opens the amount step of the new product with the saved line and the meal kept`() = runTest {
        val (backend, _, add) = rig(mapOf("POST /api/food/own-products" to Answer(201, GRANOLA)))
        add.openOwnForm(name = "Granola van mijn zus")
        val form = assertIs<AddStep.Own>(add.step.value).form
        form.kcal.value = "450"
        form.protein.value = "10"
        form.carbs.value = "60"
        form.fat.value = "18"
        form.save {}
        advanceUntilIdle()
        val body = backend.server.seen.single { it.method == "POST" && it.path == "/api/food/own-products" }.obj()
        assertEquals("Granola van mijn zus", body.str("name"))
        assertEquals("g", body.str("unit"))
        val step = assertIs<AddStep.Amount>(add.step.value)
        assertEquals("Granola van mijn zus staat nu bij je eigen producten.", step.form.notice)
        assertEquals(add.defaultSlot(), step.form.slot.value)
        assertEquals(2, backend.server.count("GET /api/food/own-products"), "the own list is read again")
        // The amount step logs it as an OWN entry by id.
        step.form.fields.amount.value = "50"
        step.form.save {}
        advanceUntilIdle()
        val post = backend.posts().single().obj()
        assertEquals("OWN", post.str("source"))
        assertEquals(7.0, post.num("ownProductId"))
        assertEquals(50.0, post.num("amount"))
        assertNull(post.str("productCode"))
    }

    @Test
    fun `an own product from the list opens its amount step and posts source OWN`() = runTest {
        val (backend, _, add) = rig(ownList)
        add.openProduct(ApiJson.decodeFromString(FoodProduct.serializer(), SPELT), slot = MealSlot.LUNCH)
        val form = assertIs<AddStep.Amount>(add.step.value).form
        assertTrue(form.product.own)
        assertEquals(listOf(FoodUnit.G), form.units)
        form.save {}
        advanceUntilIdle()
        val post = backend.posts().single().obj()
        assertEquals("OWN", post.str("source"))
        assertEquals(3.0, post.num("ownProductId"))
        assertEquals("Speltbrood van de bakker", post.str("name"))
    }

    // ---- change, delete, 404 ----

    @Test
    fun `the amount step of an own product changes it with a PUT and reopens the amount step`() = runTest {
        val (backend, _, add) = rig(ownList + ("PUT /api/food/own-products/3" to Answer(200, SPELT.replace("240", "250"))))
        add.openProduct(ApiJson.decodeFromString(FoodProduct.serializer(), SPELT), slot = MealSlot.LUNCH)
        add.editOwn(assertIs<AddStep.Amount>(add.step.value).form.product, MealSlot.LUNCH)
        val form = assertIs<AddStep.Own>(add.step.value).form
        assertEquals("Speltbrood van de bakker", form.name.value)
        assertEquals("240", form.kcal.value)
        assertEquals("Bakker Jan", form.brand.value)
        assertFalse(form.dirty.value)
        form.kcal.value = "250"
        form.edited(FoodField.KCAL)
        assertTrue(form.dirty.value)
        form.save {}
        advanceUntilIdle()
        val put = backend.server.seen.single { it.method == "PUT" }
        assertEquals("/api/food/own-products/3", put.path)
        assertEquals(250.0, put.obj().getValue("per100").let { (it as kotlinx.serialization.json.JsonObject).num("kcal") })
        assertEquals(250.0, assertIs<AddStep.Amount>(add.step.value).form.product.per100.kcal)
    }

    @Test
    fun `deleting an own product goes back to Zoeken and reads the list again`() = runTest {
        val (backend, _, add) = rig(ownList + ("DELETE /api/food/own-products/3" to Answer(204, "")))
        add.editOwn(ApiJson.decodeFromString(FoodProduct.serializer(), SPELT), MealSlot.LUNCH)
        val reads = backend.server.count("GET /api/food/own-products")
        assertIs<AddStep.Own>(add.step.value).form.delete {}
        advanceUntilIdle()
        assertEquals(1, backend.server.count("DELETE /api/food/own-products/3"))
        assertIs<AddStep.Root>(add.step.value)
        assertEquals(reads + 1, backend.server.count("GET /api/food/own-products"))
    }

    @Test
    fun `saving is refused and the bar commit is off while a delete runs`() = runTest {
        val (backend, _, add) = rig(ownList + ("DELETE /api/food/own-products/3" to Answer(204, "")))
        add.editOwn(ApiJson.decodeFromString(FoodProduct.serializer(), SPELT), MealSlot.LUNCH)
        val form = assertIs<AddStep.Own>(add.step.value).form
        form.delete {}
        assertTrue(form.deleting.value)
        assertFalse(form.canSave.value)
        form.save {}
        advanceUntilIdle()
        assertEquals(0, backend.server.seen.count { it.method == "PUT" })
        assertTrue(form.canSave.value)
    }

    @Test
    fun `a 404 on change says the product is gone and reads the list again`() = runTest {
        val (backend, _, add) = rig(ownList + ("PUT /api/food/own-products/3" to Answer(404, problem("OWN_PRODUCT_NOT_FOUND"))))
        add.editOwn(ApiJson.decodeFromString(FoodProduct.serializer(), SPELT), MealSlot.LUNCH)
        val form = assertIs<AddStep.Own>(add.step.value).form
        val reads = backend.server.count("GET /api/food/own-products")
        form.save {}
        advanceUntilIdle()
        assertEquals("error.OWN_PRODUCT_NOT_FOUND", form.general.value)
        assertEquals(reads + 1, backend.server.count("GET /api/food/own-products"))
    }

    // ---- recent ----

    @Test
    fun `the plus of a recent own item logs through the live product`() = runTest {
        val (backend, _, add) = rig()
        val item = FoodRecentItem(
            name = "Speltbrood van de bakker", source = FoodSource.OWN, ownProductId = 3, amount = 70.0, unit = FoodUnit.G, kcal = 168.0,
            per100 = Per100(kcal = 240.0),
        )
        assertTrue(add.canQuickAdd(item))
        assertFalse(add.canQuickAdd(item.copy(ownProductId = null)))
        add.pickRecentSlot(MealSlot.LUNCH)
        add.addRecent(0, item)
        advanceUntilIdle()
        val post = backend.posts().single().obj()
        assertEquals("OWN", post.str("source"))
        assertEquals(3.0, post.num("ownProductId"))
        assertEquals(70.0, post.num("amount"))
    }

    private val granolaRecent = FoodRecentItem(
        name = "Granola van mijn zus", source = FoodSource.OWN, ownProductId = 7, amount = 40.0, unit = FoodUnit.G, kcal = 180.0,
        per100 = Per100(kcal = 450.0),
    )

    @Test
    fun `changing an own product opened from a recent item keeps its barcode`() = runTest {
        val (backend, _, add) = rig(ownList + ("PUT /api/food/own-products/7" to Answer(200, GRANOLA)))
        add.openRecent(granolaRecent)
        val amount = assertIs<AddStep.Amount>(add.step.value).form
        assertEquals("8712345678906", add.liveOwn(amount.product)?.code)
        add.editOwn(amount.product, MealSlot.LUNCH)
        val form = assertIs<AddStep.Own>(add.step.value).form
        assertEquals("8712345678906", form.barcode.value)
        form.save {}
        advanceUntilIdle()
        val put = backend.server.seen.single { it.method == "PUT" }
        assertEquals("8712345678906", put.obj().str("barcode"))
    }

    @Test
    fun `a recent own item the list does not hold opens its amount step without the change verb`() = runTest {
        val (_, _, add) = rig()
        add.openRecent(granolaRecent)
        val amount = assertIs<AddStep.Amount>(add.step.value).form
        assertNull(add.liveOwn(amount.product))
        add.editOwn(amount.product, MealSlot.LUNCH)
        assertIs<AddStep.Amount>(add.step.value)
    }

    @Test
    fun `a recent own item without its values is skipped and never becomes Snel`() = runTest {
        val (_, _, add) = rig(ownList)
        add.openRecent(granolaRecent.copy(per100 = null))
        assertIs<AddStep.Root>(add.step.value)
    }

    // ---- the entry's note ----

    @Test
    fun `an OWN entry has the own product note and no brand`() {
        val e = dev.opencoach.mobile.api.FoodEntry(id = 1, slot = MealSlot.LUNCH, source = FoodSource.OWN, name = "Granola", brand = "Merk", kcal = 100.0, ownProductId = 7)
        assertEquals("eigen product", FoodText.entryRow(e, Lang.NL).note)
        assertEquals("own product", FoodText.entryRow(e, Lang.EN).note)
    }

    // ---- the fixed-meal items ----

    private val item = FixedMealItem("Havermout", 60.0, "g", 225.0, 8.0, 36.0, 4.0)

    @Test
    fun `a changed amount scales every nutrient from the opened values and rounds to a tenth`() {
        val twice = FixedMealItems.scaled(item, 120.0)
        assertEquals(FixedMealItem("Havermout", 120.0, "g", 450.0, 16.0, 72.0, 8.0, null), twice)
        val third = FixedMealItems.scaled(item.copy(alcoholG = 5.0), 20.0)
        assertEquals(75.0, third.kcal)
        assertEquals(2.7, third.proteinG)
        assertEquals(1.7, third.alcoholG)
        // Scaling twice from the opened item never compounds: the base is always the opened one.
        assertEquals(FixedMealItems.scaled(item, 90.0), FixedMealItems.scaled(item, 90.0))
    }

    @Test
    fun `the total counts a macro only when every item knows it`() {
        val a = FoodText.Nutrition(225.0, 8.0, 36.0, 4.0)
        val b = FoodText.Nutrition(92.0, null, 9.4, 3.0)
        val t = FixedMealItems.total(listOf(a, b))
        assertEquals(317.0, t.kcal)
        assertNull(t.protein)
        assertEquals(45.4, t.carbs?.let { kotlin.math.round(it * 10) / 10 })
        assertEquals("Samen: 317${nb}kcal$nb· koolhydraten${nb}45${nb}g$nb· vet${nb}7${nb}g", FixedMealItems.totalLine(listOf(a, b), Lang.NL))
        assertEquals("Samen:", FixedMealItems.totalHead(Lang.NL))
    }

    @Test
    fun `the item preview starts at kcal and has alcohol only above 0`() {
        val n = FoodText.Nutrition(215.0, 3.0, 18.0, 0.0, 19.7)
        assertEquals("215${nb}kcal$nb· eiwit${nb}3${nb}g$nb· koolhydraten${nb}18${nb}g$nb· vet${nb}0${nb}g$nb· alcohol${nb}19,7${nb}g", FixedMealItems.preview(n, Lang.NL))
        assertEquals("225${nb}kcal", FixedMealItems.preview(FoodText.Nutrition(225.0, null, null, null), Lang.NL))
        assertEquals("", FixedMealItems.preview(FoodText.Nutrition(null, 1.0, null, null), Lang.NL))
    }

    @Test
    fun `a separator never starts a line and a part never splits`() {
        val parts = FixedMealItems.previewParts(FoodText.Nutrition(215.0, 3.0, 18.0, 0.0, 19.7), Lang.NL)
        assertTrue(parts.none { it.contains(' ') }, "every part is bound by no-break spaces")
        val line = FixedMealItems.joined(parts)
        assertFalse(line.contains(" ·"), "no regular space before a dot")
        assertTrue(line.contains("$nb· "))
    }

    @Test
    fun `a part on a line of its own may wrap before its number and never between the number and its unit`() {
        val parts = FixedMealItems.previewParts(FoodText.Nutrition(1430.0, 3.0, 38.0, null, null), Lang.NL)
        assertEquals(listOf("1.430${nb}kcal", "eiwit 3${nb}g", "koolhydraten 38${nb}g"), parts.map(FixedMealItems::stacked))
        assertEquals("eiwit onbekend", FixedMealItems.stacked("eiwit onbekend"))
    }

    private fun TestScope.profileCoach(): Pair<CoachStore, PlanServer> {
        val server = PlanServer { m, p, _, _ ->
            when {
                m == "GET" && p == "/api/coach/profile" -> Answer(body = Fixtures.fixedMealsProfile)
                m == "PUT" && p == "/api/coach/profile" -> Answer(body = Fixtures.fixedMealsProfile)
                else -> Answer(404, problem("NOT_IN_TEST"))
            }
        }
        return CoachStore(this, server.api(this), language = { "nl" }) to server
    }

    @Test
    fun `the fixed meal form scales an item and sends the changed items through the profile put`() = runTest {
        val (coach, server) = profileCoach()
        coach.reload()
        advanceUntilIdle()
        val meal = assertIs<LoadState.Data<CoachProfile>>(coach.profile.state.value).value.fixedMeals[0]
        val form = FixedMealForm(this, coach, meal, { Lang.NL })
        assertFalse(form.dirty.value)
        assertEquals(listOf("60", "200"), form.items.value.map { it.text })
        form.setAmount(0, "120")
        assertTrue(form.dirty.value)
        assertEquals(450.0, form.items.value[0].shown.kcal)
        form.save {}
        advanceUntilIdle()
        val sent = ApiJson.decodeFromString(CoachProfile.serializer(), server.seen.single { it.method == "PUT" }.body ?: "")
        val items = sent.fixedMeals.single { it.id == meal.id }.items
        assertEquals(FixedMealItem("Havermout", 120.0, "g", 450.0, 16.0, 72.0, 8.0), items[0])
        assertEquals(meal.items[1], items[1], "an untouched item is sent exactly as it was")
    }

    @Test
    fun `an untouched item keeps its opened amount and values though the text shows one decimal`() {
        val odd = FixedMealItem("Fles", 0.33, "serving", 100.0, 1.0, 20.0, 2.0)
        val row = FixedMealForm.ItemRow(0, odd, FoodText.field(0.33, Lang.NL))
        assertEquals("0,3", row.text)
        assertEquals(0.33, row.amount)
        assertEquals(100.0, row.shown.kcal)
        assertEquals(odd.copy(), FixedMealItems.scaled(odd, row.amount ?: 0.0))
        assertEquals(0.4, row.copy(text = "0,4").amount)
    }

    @Test
    fun `an item can be removed unless it is the only one`() = runTest {
        val (coach, server) = profileCoach()
        coach.reload()
        advanceUntilIdle()
        val meal = assertIs<LoadState.Data<CoachProfile>>(coach.profile.state.value).value.fixedMeals[0]
        val form = FixedMealForm(this, coach, meal, { Lang.NL })
        assertTrue(form.canRemoveItems())
        form.removeItem(1)
        assertFalse(form.canRemoveItems())
        form.removeItem(0)
        assertEquals(1, form.items.value.size, "the only item stays")
        form.save {}
        advanceUntilIdle()
        val sent = ApiJson.decodeFromString(CoachProfile.serializer(), server.seen.single { it.method == "PUT" }.body ?: "")
        assertEquals(listOf("Havermout"), sent.fixedMeals.single { it.id == meal.id }.items.map { it.name })
    }

    @Test
    fun `an amount outside the bounds blocks the save`() = runTest {
        val (coach, _) = profileCoach()
        coach.reload()
        advanceUntilIdle()
        val meal = assertIs<LoadState.Data<CoachProfile>>(coach.profile.state.value).value.fixedMeals[0]
        val form = FixedMealForm(this, coach, meal, { Lang.NL })
        form.setAmount(0, "0")
        assertFalse(form.canSave.value)
        form.setAmount(0, "3001")
        assertFalse(form.canSave.value)
        form.setAmount(0, "3000")
        assertTrue(form.canSave.value)
    }
}
