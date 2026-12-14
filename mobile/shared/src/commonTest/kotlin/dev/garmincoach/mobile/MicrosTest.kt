package dev.garmincoach.mobile

import dev.garmincoach.mobile.api.ApiJson
import dev.garmincoach.mobile.api.EstimateItem
import dev.garmincoach.mobile.api.EstimateResponse
import dev.garmincoach.mobile.api.FixedMealItem
import dev.garmincoach.mobile.api.FoodDay
import dev.garmincoach.mobile.api.FoodEntry
import dev.garmincoach.mobile.api.FoodEntryInput
import dev.garmincoach.mobile.api.FoodSource
import dev.garmincoach.mobile.api.FoodUnit
import dev.garmincoach.mobile.api.IntakeSource
import dev.garmincoach.mobile.api.MealSlot
import dev.garmincoach.mobile.api.MicroKind
import dev.garmincoach.mobile.i18n.Lang
import dev.garmincoach.mobile.i18n.micros
import dev.garmincoach.mobile.state.AddStep
import dev.garmincoach.mobile.state.EditForm
import dev.garmincoach.mobile.state.EstimateDraft
import dev.garmincoach.mobile.state.FoodAddStore
import dev.garmincoach.mobile.state.FoodStore
import dev.garmincoach.mobile.text.FixedMealItems
import dev.garmincoach.mobile.text.FixedMealText
import dev.garmincoach.mobile.text.FoodText
import dev.garmincoach.mobile.text.Micros
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * ADR 0041 (vitamins and minerals): the contract fixtures decode strictly, the day block says what section 7 says in each state, an item's micros
 * follow its amount through the one scale helper (and are dropped on a unit change), the estimate POST carries them, an entry PATCH never does and a
 * fixed meal keeps them on save.
 */
@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class MicrosTest {
    private val strict = Json { ignoreUnknownKeys = false }
    private val nb = FoodText.NBSP
    private val nl = Lang.NL
    private val en = Lang.EN

    private fun near(a: Float, b: Float) = kotlin.math.abs(a - b) < 0.001f

    private fun partial(): FoodDay = strict.decodeFromString(FoodDay.serializer(), Fixtures.adr41FoodDayPartial)
    private fun none(): FoodDay = strict.decodeFromString(FoodDay.serializer(), Fixtures.adr41FoodDayNoneKnown)
    private fun full(): FoodDay = strict.decodeFromString(FoodDay.serializer(), Fixtures.foodDayMicrosFull)

    // ---- decoding ----

    @Test
    fun `the ADR 0041 fixtures decode strictly`() {
        val entry = strict.decodeFromString(FoodEntry.serializer(), Fixtures.adr41Entry)
        assertEquals(6, entry.micros?.size)
        assertEquals(11.0, entry.micros?.get("vitaminD"))
        assertEquals(300.0, entry.micros?.get("phosphorus"))
        val input = strict.decodeFromString(FoodEntryInput.serializer(), Fixtures.adr41EntryPostEstimate)
        assertEquals(FoodSource.ESTIMATE, input.source)
        assertEquals(0.2, input.micros?.get("salt"))
        val estimate = strict.decodeFromString(EstimateResponse.serializer(), Fixtures.adr41EstimatePhoto)
        assertEquals(3, estimate.items.size)
        assertEquals(6, estimate.items[1].micros?.size)
        assertNull(estimate.items[2].micros)
        val day = partial()
        assertEquals(mapOf("calcium" to 120.0, "vitaminB12" to 0.4, "salt" to 0.1), day.entries[0].per100?.micros)
        assertNull(day.entries.last().micros)
        val block = assertNotNull(day.micros)
        assertEquals(4, block.counted)
        assertEquals(3, block.withAny)
        assertEquals(21, block.nutrients.size)
        val salt = block.nutrients.last()
        assertEquals("salt", salt.id)
        assertEquals(MicroKind.MAX, salt.kind)
        assertEquals(7.0, salt.percent)
        assertNull(block.nutrients[1].amount)
        assertNull(block.nutrients[1].percent)
        val empty = assertNotNull(none().micros)
        assertEquals(0, empty.withAny)
        assertEquals(21, empty.nutrients.size)
    }

    @Test
    fun `the three ADR 0033 food fixtures that gained micros null decode strictly with no micros`() {
        listOf(Fixtures.adr33FoodBodyTarget, Fixtures.adr33FoodTargetNeedsBody, Fixtures.adr33FoodTargetNeedsWeight).forEach {
            val day = strict.decodeFromString(FoodDay.serializer(), it)
            assertNull(day.micros)
        }
    }

    @Test
    fun `an unknown kind decodes to UNKNOWN and an older server without the block has none`() {
        val json = Fixtures.adr41FoodDayNoneKnown.replace("\"kind\": \"MAX\"", "\"kind\": \"CEILING\"")
        assertEquals(MicroKind.UNKNOWN, ApiJson.decodeFromString(FoodDay.serializer(), json).micros?.nutrients?.last()?.kind)
        assertNull(ApiJson.decodeFromString(FoodDay.serializer(), Fixtures.foodDay).micros)
    }

    @Test
    fun `the section 1 table of the app equals the block the server sent`() {
        val block = assertNotNull(partial().micros)
        assertEquals(Micros.SET.map { it.id }, block.nutrients.map { it.id })
        block.nutrients.forEach { n ->
            val d = assertNotNull(Micros.def(n.id), n.id)
            assertEquals(d.unit, n.unit, "unit ${n.id}")
            assertEquals(d.reference, n.reference, "reference ${n.id}")
            assertEquals(d.kind, n.kind, "kind ${n.id}")
        }
    }

    // ---- the day block (sections 6 and 7) ----

    @Test
    fun `no section without a block or on a Garmin day or when nothing counted`() {
        assertNull(Micros.dayViewOf(foodDay(), nl))
        assertNull(Micros.dayViewOf(partial().copy(intakeSource = IntakeSource.GARMIN), nl))
        assertNull(Micros.dayViewOf(partial().copy(intakeSource = IntakeSource.NONE), nl))
        assertNull(Micros.dayViewOf(partial().copy(micros = partial().micros?.copy(counted = 0, withAny = 0)), nl))
        assertNotNull(Micros.dayViewOf(partial(), nl))
    }

    @Test
    fun `none known shows only the sentence and no bars`() {
        val view = assertNotNull(Micros.dayViewOf(none(), nl))
        assertEquals(Micros.DayState.NONE, view.state)
        assertEquals(nl.micros["food.micros.none"], view.none)
        assertEquals("Vitamines en mineralen", view.title)
        assertTrue(view.groups.isEmpty())
        assertNull(view.coverage)
        assertNull(view.unknownList)
        assertNull(view.source)
        assertEquals(en.micros["food.micros.none"], assertNotNull(Micros.dayViewOf(none(), en)).none)
    }

    @Test
    fun `partial shows lower bounds the coverage line and the nutrients nobody knows`() {
        val view = assertNotNull(Micros.dayViewOf(partial(), nl))
        assertEquals(Micros.DayState.PARTIAL, view.state)
        assertEquals("Bekend van 3 van 4 items", view.coverage)
        assertEquals(listOf(Micros.Group.FIBRE, Micros.Group.VITAMINS, Micros.Group.MINERALS), view.groups.map { it.group })
        assertEquals(listOf(null, "Vitamines", "Mineralen"), view.groups.map { it.heading })
        assertEquals(listOf("fibre"), view.groups[0].rows.map { it.id })
        assertEquals(listOf("vitaminB9", "vitaminB12", "vitaminC", "vitaminD", "vitaminK"), view.groups[1].rows.map { it.id })
        assertEquals(listOf("calcium", "phosphorus", "potassium", "selenium", "salt"), view.groups[2].rows.map { it.id })
        val rows = view.groups.flatMap { it.rows }.associateBy { it.id }
        // every shown nutrient is known for fewer than the 4 counted entries: a lower bound, drawn to the known value only
        assertTrue(rows.values.all { it.lowerBound })
        assertEquals("minstens 4,5${nb}g", rows.getValue("fibre").value)
        // a row shows the short percent at the end of its bar (food.micros.pct); the long words live in the spoken sentence only
        assertEquals("15${nb}%", rows.getValue("fibre").pct)
        assertNull(rows.getValue("fibre").detail)
        assertEquals(listOf("4,5${nb}g"), rows.getValue("fibre").strong, "only the quantity is bold, not minstens")
        assertEquals(listOf(9..13), Micros.strongRanges(rows.getValue("fibre").value, rows.getValue("fibre").strong), "minstens + space is 9 characters, the quantity 5")
        assertEquals("minstens 11${nb}µg", rows.getValue("vitaminD").value)
        assertEquals("minstens 4,3${nb}µg", rows.getValue("vitaminB12").value)
        assertEquals("minstens 310${nb}mg", rows.getValue("calcium").value)
        assertTrue(near(0.15f, rows.getValue("fibre").fraction), "fibre 4.5 of 30 g: ${rows.getValue("fibre").fraction}")
        assertTrue(rows.getValue("vitaminB12").fraction == 1f, "a goal above 100 % fills the bar and no more")
        assertEquals(0f, Micros.barShare(0f), "a known 0 draws an empty track")
        assertEquals(0.02f, Micros.barShare(0.001f), "a tiny positive value keeps a sliver")
        assertEquals(0.15f, Micros.barShare(0.15f))
        assertEquals(1f, Micros.barShare(1.4f))
        assertEquals("Nog onbekend: Vitamine A, Vitamine B1, Vitamine B2, Vitamine B3, Vitamine B6, Vitamine E, IJzer, Magnesium, Zink, Jodium", view.unknownList)
        assertEquals(nl.micros["food.micros.source"], view.source)
    }

    @Test
    fun `full shows the plain values and the all-items coverage line`() {
        val view = assertNotNull(Micros.dayViewOf(full(), nl))
        assertEquals(Micros.DayState.FULL, view.state)
        assertEquals("Bekend van alle 2 items", view.coverage)
        assertNull(view.unknownList)
        val rows = view.groups.flatMap { it.rows }
        assertEquals(21, rows.size)
        assertTrue(rows.none { it.lowerBound })
        assertEquals("25,5${nb}g", rows.single { it.id == "fibre" }.value)
        assertEquals("640${nb}µg", rows.single { it.id == "vitaminA" }.value)
        assertEquals("0,9${nb}mg", rows.single { it.id == "vitaminB1" }.value)
        val en = assertNotNull(Micros.dayViewOf(full(), Lang.EN))
        assertEquals("Known for all 2 items", en.coverage)
        assertEquals("25.5${nb}g", en.groups[0].rows.single().value)
    }

    @Test
    fun `salt is a maximum and above it the line adds a calm word and no deficit word ever appears`() {
        val view = assertNotNull(Micros.dayViewOf(full(), nl))
        val salt = view.groups.flatMap { it.rows }.single { it.id == "salt" }
        assertTrue(salt.max)
        assertTrue(salt.aboveMax)
        assertEquals("7,2${nb}g van max. 6${nb}g", salt.value)
        assertEquals("boven de richtwaarde", salt.detail)
        assertTrue(salt.fraction == 1f, "above the maximum the bar is full: ${salt.fraction}")
        val under = assertNotNull(Micros.dayViewOf(partial(), nl)).groups.flatMap { it.rows }.single { it.id == "salt" }
        assertTrue(under.max)
        assertFalse(under.aboveMax)
        assertNull(under.detail)
        assertEquals("minstens 0,4${nb}g van max. 6${nb}g", under.value)
        assertTrue(near(0.4f / 6f, under.fraction), "salt 0.4 of 6 g: ${under.fraction}")
        // a goal above 100 % is not above a maximum
        val d = view.groups.flatMap { it.rows }.single { it.id == "vitaminD" }
        assertFalse(d.aboveMax)
        assertEquals("220${nb}%", d.pct)
        // a maximum has no percent at the end of its bar and only its two quantities carry weight
        assertNull(salt.pct)
        assertEquals(listOf("7,2${nb}g", "6${nb}g"), salt.strong)
        assertEquals(listOf(0..4, 15..17), Micros.strongRanges(salt.value, salt.strong))
        val enSalt = assertNotNull(Micros.dayViewOf(full(), Lang.EN)).groups.flatMap { it.rows }.single { it.id == "salt" }
        assertEquals("above the guideline", enSalt.detail)
        // no deficit wording anywhere, in either language and state
        listOf(nl, Lang.EN).forEach { lang ->
            listOf(none(), partial(), full()).mapNotNull { Micros.dayViewOf(it, lang) }.forEach { v ->
                val all = (listOfNotNull(v.none, v.coverage, v.unknownList, v.source) + v.groups.flatMap { g -> g.rows.flatMap { listOfNotNull(it.value, it.detail, it.spoken) } }).joinToString(" ").lowercase()
                listOf("tekort", "te weinig", "too little", "deficien", "laag", "warning").forEach { assertFalse(it in all, "$it in $all") }
            }
        }
    }

    @Test
    fun `an id of section 1 only is shown and an unknown id from the server is ignored`() {
        val day = partial()
        val block = assertNotNull(day.micros)
        val extra = block.nutrients + block.nutrients.first().copy(id = "vitaminZ", known = 4, amount = 9.0)
        val view = assertNotNull(Micros.dayViewOf(day.copy(micros = block.copy(nutrients = extra)), nl))
        assertTrue(view.groups.flatMap { it.rows }.none { it.id == "vitaminZ" })
        assertEquals(10, view.unknownList?.removePrefix("Nog onbekend: ")?.split(", ")?.size)
    }

    @Test
    fun `each row is one spoken sentence with its percent`() {
        val rows = assertNotNull(Micros.dayViewOf(partial(), nl)).groups.flatMap { it.rows }.associateBy { it.id }
        assertEquals("Vitamine C, minstens 120 mg, 150 % van de dagwaarde", rows.getValue("vitaminC").spoken)
        assertEquals("Zout, minstens 0,4 g van max. 6 g", rows.getValue("salt").spoken)
    }

    // ---- numbers (section 8) ----

    @Test
    fun `g shows one decimal and mg and ug one decimal below 10 else whole`() {
        assertEquals("4,5${nb}g", Micros.amountText(4.5, "g", nl))
        assertEquals("30,0${nb}g", Micros.amountText(30.0, "g", nl))
        assertEquals("0,0${nb}g", Micros.amountText(0.0, "g", nl))
        assertEquals("4,3${nb}mg", Micros.amountText(4.3, "mg", nl))
        assertEquals("310${nb}mg", Micros.amountText(310.0, "mg", nl))
        assertEquals("1.050${nb}mg", Micros.amountText(1050.0, "mg", nl))
        assertEquals("9,5${nb}µg", Micros.amountText(9.5, "ug", nl))
        assertEquals("11${nb}µg", Micros.amountText(11.0, "ug", nl))
        assertEquals("10${nb}mg", Micros.amountText(9.96, "mg", nl))
        assertEquals("4.5${nb}g", Micros.amountText(4.5, "g", en))
        assertEquals("1,050${nb}mg", Micros.amountText(1050.0, "mg", en))
    }

    @Test
    fun `the percent is whole and rounds half up`() {
        assertEquals(23, Micros.percentOf(450.0, 2000.0))
        assertEquals(39, Micros.percentOf(310.0, 800.0))
        assertEquals(43, Micros.percentOf(300.0, 700.0))
    }

    // ---- the items ----

    @Test
    fun `the toggle counts the known nutrients and an item with none has no row`() {
        val zalm = assertNotNull(strict.decodeFromString(EstimateResponse.serializer(), Fixtures.adr41EstimatePhoto).items[0].micros)
        assertEquals("Vitamines en mineralen · 6 bekend", Micros.itemToggle(zalm, nl))
        assertEquals("Vitamins and minerals · 6 known", Micros.itemToggle(zalm, en))
        assertNull(Micros.itemToggle(null, nl))
        assertNull(Micros.itemToggle(emptyMap(), nl))
        assertNull(Micros.itemToggle(mapOf("vitaminZ" to 3.0, "fibre" to Double.NaN, "iron" to -1.0), nl))
        assertEquals(1, Micros.knownCount(mapOf("vitaminZ" to 3.0, "iron" to 0.0)))
    }

    @Test
    fun `an opened item lists name amount and percent of the reference in section 1 order`() {
        val zalm = assertNotNull(strict.decodeFromString(EstimateResponse.serializer(), Fixtures.adr41EstimatePhoto).items[0].micros)
        val rows = Micros.itemRows(zalm, nl)
        assertEquals(listOf("vitaminB12", "vitaminD", "phosphorus", "potassium", "selenium", "salt"), rows.map { it.id })
        assertEquals(listOf("Vitamine B12", "Vitamine D", "Fosfor", "Kalium", "Seleen", "Zout"), rows.map { it.name })
        assertEquals("3,5${nb}µg", rows[0].amount)
        assertEquals("140${nb}% van de dagwaarde", rows[0].percent)
        assertEquals("23${nb}% van de dagwaarde", rows[3].percent)
        // salt has a maximum, not a daily value (review A1 S5): "van max.", no percent line
        assertEquals("0,2${nb}g van max. 6${nb}g", rows[5].amount)
        assertNull(rows[5].percent)
        assertEquals("Zout, 0,2 g van max. 6 g", rows[5].spoken)
        // only the quantities bold: "van max." stays regular (design review W1 A1)
        val bold = { r: Micros.ItemRow -> Micros.strongRanges(r.amount, r.strong).map { r.amount.substring(it) } }
        assertEquals(listOf("3,5${nb}µg"), bold(rows[0]))
        assertEquals(listOf("0,2${nb}g", "6${nb}g"), bold(rows[5]))
    }

    // ---- scaling (V8) ----

    private val broccoli = mapOf("fibre" to 4.5, "vitaminC" to 120.0, "calcium" to 70.0)

    @Test
    fun `the amount scales every value by new over old`() {
        assertEquals(mapOf("fibre" to 2.25, "vitaminC" to 60.0, "calcium" to 35.0), Micros.scale(broccoli, 150.0, FoodUnit.G, 75.0, FoodUnit.G))
        assertEquals(mapOf("fibre" to 9.0, "vitaminC" to 240.0, "calcium" to 140.0), Micros.scale(broccoli, 150.0, FoodUnit.G, 300.0, FoodUnit.G))
        assertEquals(broccoli, Micros.scale(broccoli, 150.0, FoodUnit.G, 150.0, FoodUnit.G))
    }

    @Test
    fun `a unit change drops the micros and so does an amount to scale to that is not above 0`() {
        assertNull(Micros.scale(broccoli, 150.0, FoodUnit.G, 150.0, FoodUnit.ML))
        assertNull(Micros.scale(broccoli, 150.0, FoodUnit.G, 1.0, FoodUnit.SERVING))
        assertNull(Micros.scale(broccoli, 150.0, FoodUnit.G, null, FoodUnit.G))
        assertNull(Micros.scale(broccoli, 150.0, FoodUnit.G, 0.0, FoodUnit.G))
        assertNull(Micros.scale(broccoli, 150.0, FoodUnit.G, Double.NaN, FoodUnit.G))
        assertNull(Micros.scale(broccoli, 0.0, FoodUnit.G, 10.0, FoodUnit.G))
        assertNull(Micros.scale(null, 150.0, FoodUnit.G, 75.0, FoodUnit.G))
    }

    @Test
    fun `scaled values round to three decimals never become a key that was not there and keep a real zero`() {
        assertEquals(mapOf("vitaminB12" to 0.033), Micros.scale(mapOf("vitaminB12" to 0.1), 3.0, FoodUnit.G, 1.0, FoodUnit.G))
        assertEquals(mapOf("iron" to 0.0, "fibre" to 1.5), Micros.scale(mapOf("iron" to 0.0, "fibre" to 3.0), 2.0, FoodUnit.SERVING, 1.0, FoodUnit.SERVING))
        assertEquals(mapOf("fibre" to 1.5), Micros.scale(mapOf("fibre" to 3.0, "vitaminZ" to 9.0, "iron" to -1.0), 2.0, FoodUnit.G, 1.0, FoodUnit.G))
        assertNull(Micros.scale(mapOf("vitaminZ" to 9.0), 2.0, FoodUnit.G, 1.0, FoodUnit.G))
    }

    // ---- the estimate confirm step (POST carries the micros of the sent amount) ----

    private fun TestScope.estimating(): Pair<FoodBackend, dev.garmincoach.mobile.state.EstimateConfirmForm> {
        val backend = FoodBackend(mutableMapOf("POST /api/food/estimate" to Answer(body = Fixtures.adr41EstimatePhoto)))
        val env = foodEnv(backend.server)
        val food = FoodStore(env)
        val add = FoodAddStore(env, food, FakeScanner(), { true }, { "Google Gemini" })
        food.open(null)
        advanceUntilIdle()
        add.open("2026-12-13")
        advanceUntilIdle()
        add.setEstimateText("zalm met broccoli en aardappelen")
        add.submitEstimate()
        advanceUntilIdle()
        return backend to assertIs<AddStep.Estimate>(add.step.value).form
    }

    private fun JsonObject.micros(): Map<String, Double>? = (this["micros"] as? JsonObject)?.mapValues { it.value.jsonPrimitive.content.toDouble() }

    private fun TestScope.saved(form: dev.garmincoach.mobile.state.EstimateConfirmForm, backend: FoodBackend): List<JsonObject> {
        form.slotChosen(MealSlot.DINNER)
        form.save {}
        advanceUntilIdle()
        return backend.posts().map { it.obj() }
    }

    @Test
    fun `an untouched estimate sends the micros of each item exactly as the estimate gave them and an item without sends none`() = runTest {
        val (backend, form) = estimating()
        assertEquals(mapOf("vitaminB12" to 3.5, "vitaminD" to 11.0, "phosphorus" to 300.0, "potassium" to 450.0, "selenium" to 30.0, "salt" to 0.2), form.drafts.value[0].current().micros)
        val bodies = saved(form, backend)
        assertEquals(3, bodies.size)
        assertEquals(mapOf("vitaminB12" to 3.5, "vitaminD" to 11.0, "phosphorus" to 300.0, "potassium" to 450.0, "selenium" to 30.0, "salt" to 0.2), bodies[0].micros())
        assertEquals(mapOf("fibre" to 4.5, "vitaminB9" to 90.0, "vitaminC" to 120.0, "vitaminK" to 150.0, "calcium" to 70.0, "potassium" to 450.0), bodies[1].micros())
        assertTrue(bodies[2]["micros"] == null || bodies[2]["micros"] is JsonNull, "no micros: ${bodies[2]["micros"]}")
        assertEquals("ESTIMATE", bodies[0].getValue("source").jsonPrimitive.content)
    }

    private val zalmMicros = mapOf("vitaminB12" to 3.5, "vitaminD" to 11.0, "phosphorus" to 300.0, "potassium" to 450.0, "selenium" to 30.0, "salt" to 0.2)

    @Test
    fun `an amount edit that leaves the kcal alone leaves the micros alone`() = runTest {
        val (backend, form) = estimating()
        val zalm = form.drafts.value[0]
        zalm.editing.value = true
        zalm.fields.amount.value = "250"
        assertEquals(zalmMicros, zalm.current().micros, "the kcal did not move, so neither do the micros")
        val bodies = saved(form, backend)
        assertEquals(250.0, bodies[0].num("amount"))
        assertEquals(260.0, bodies[0].num("kcal"))
        assertEquals(zalmMicros, bodies[0].micros(), "the POST carries the micros next to the kcal it shows")
    }

    @Test
    fun `a kcal edit scales the micros by new kcal over the opened kcal`() = runTest {
        val (_, form) = estimating()
        val zalm = form.drafts.value[0]
        zalm.editing.value = true
        zalm.fields.kcal.value = "130"
        assertEquals(mapOf("vitaminB12" to 1.75, "vitaminD" to 5.5, "phosphorus" to 150.0, "potassium" to 225.0, "selenium" to 15.0, "salt" to 0.1), zalm.current().micros)
        zalm.fields.kcal.value = ""
        assertNull(zalm.current().micros, "no kcal to follow: none claimed")
        zalm.fields.kcal.value = "260"
        assertEquals(zalmMicros, zalm.current().micros, "back to the opened kcal")
    }

    @Test
    fun `Aanpassen of the amount with the kcal in proportion scales the micros and sends them with the typed kcal and macros`() = runTest {
        val (backend, form) = estimating()
        val zalm = form.drafts.value[0]
        zalm.editing.value = true
        zalm.fields.amount.value = "250"
        zalm.fields.kcal.value = "520"
        assertEquals(7.0, zalm.current().micros?.get("vitaminB12"))
        zalm.fields.protein.value = "50"
        zalm.fields.fat.value = "35"
        val bodies = saved(form, backend)
        assertEquals(250.0, bodies[0].num("amount"))
        assertEquals(520.0, bodies[0].num("kcal"))
        assertEquals(mapOf("vitaminB12" to 7.0, "vitaminD" to 22.0, "phosphorus" to 600.0, "potassium" to 900.0, "selenium" to 60.0, "salt" to 0.4), bodies[0].micros())
        // the others are untouched
        assertEquals(4.5, bodies[1].micros()?.get("fibre"))
    }

    @Test
    fun `a unit change in Aanpassen sends no micros for that item`() = runTest {
        val (backend, form) = estimating()
        val broccoli = form.drafts.value[1]
        broccoli.editing.value = true
        broccoli.fields.unit.value = FoodUnit.ML
        assertNull(broccoli.current().micros)
        val bodies = saved(form, backend)
        assertTrue(bodies[1]["micros"] == null || bodies[1]["micros"] is JsonNull)
        assertNotNull(bodies[0].micros())
    }

    @Test
    fun `an amount text left as it opened never scales and editing it back restores the micros`() {
        // No opened kcal: the micros follow the amount (the fallback of the kcal rule).
        val item = EstimateItem(name = "Kaas", amount = 0.33, unit = FoodUnit.SERVING, kcal = null, micros = mapOf("fibre" to 1.0))
        val draft = EstimateDraft(0, item, nl)
        assertEquals("0,3", draft.fields.amount.value)
        assertEquals(mapOf("fibre" to 1.0), draft.current().micros, "the rounded text is the opening amount")
        draft.fields.amount.value = "0,66"
        assertEquals(mapOf("fibre" to 2.0), draft.current().micros)
        draft.fields.amount.value = "0,3"
        assertEquals(mapOf("fibre" to 1.0), draft.current().micros, "back to the opening text")
    }

    @Test
    fun `a kcal text left as it opened never scales`() {
        val item = EstimateItem(name = "Kaas", amount = 30.0, unit = FoodUnit.G, kcal = 10.04, micros = mapOf("fibre" to 1.0))
        val draft = EstimateDraft(0, item, nl)
        assertEquals("10", draft.fields.kcal.value)
        assertEquals(mapOf("fibre" to 1.0), draft.current().micros, "the rounded kcal text is the opened kcal")
        draft.fields.kcal.value = "20"
        assertEquals(mapOf("fibre" to 1.992), draft.current().micros, "20 over the opened 10.04, not over the rounded text")
    }

    @Test
    fun `followKcal scales by the kcal falls back to the amount without opened kcal and drops on a unit change`() {
        assertEquals(mapOf("fibre" to 9.0, "vitaminC" to 240.0, "calcium" to 140.0), Micros.followKcal(broccoli, 51.0, 102.0, 150.0, FoodUnit.G, 150.0, FoodUnit.G))
        assertEquals(broccoli, Micros.followKcal(broccoli, 51.0, 51.0, 150.0, FoodUnit.G, 300.0, FoodUnit.G), "the amount alone moves nothing")
        // opened kcal 0 or unknown: new / old amount
        assertEquals(mapOf("fibre" to 9.0, "vitaminC" to 240.0, "calcium" to 140.0), Micros.followKcal(broccoli, 0.0, 0.0, 150.0, FoodUnit.G, 300.0, FoodUnit.G))
        assertEquals(mapOf("fibre" to 2.25, "vitaminC" to 60.0, "calcium" to 35.0), Micros.followKcal(broccoli, null, null, 150.0, FoodUnit.G, 75.0, FoodUnit.G))
        // a unit change drops them, whatever the kcal does; so does a new kcal that is not above 0 or unknown
        assertNull(Micros.followKcal(broccoli, 51.0, 51.0, 150.0, FoodUnit.G, 150.0, FoodUnit.ML))
        assertNull(Micros.followKcal(broccoli, 0.0, 0.0, 150.0, FoodUnit.G, 150.0, FoodUnit.ML))
        assertNull(Micros.followKcal(broccoli, 51.0, 0.0, 150.0, FoodUnit.G, 150.0, FoodUnit.G))
        assertNull(Micros.followKcal(broccoli, 51.0, null, 150.0, FoodUnit.G, 150.0, FoodUnit.G))
        assertNull(Micros.followKcal(null, 51.0, 102.0, 150.0, FoodUnit.G, 150.0, FoodUnit.G))
    }

    @Test
    fun `a counted item scales its micros with the count`() = runTest {
        val item = EstimateItem(
            name = "Plakjes", amount = 40.0, unit = FoodUnit.G, kcal = 44.0, proteinG = 9.0, carbsG = 0.0, fatG = 0.5,
            portion = dev.garmincoach.mobile.api.FoodPortion("plak", grams = 10.0), count = 4.0, micros = mapOf("vitaminB6" to 0.4),
        )
        val draft = EstimateDraft(0, item, nl)
        draft.step(1)
        assertEquals(0.5, draft.current().micros?.get("vitaminB6"))
    }

    // ---- the entry editor never sends micros; the server scales them ----

    private val zalmEntry get() = strict.decodeFromString(FoodEntry.serializer(), Fixtures.adr41Entry)

    @Test
    fun `an entry PATCH never carries micros whatever is edited`() = runTest {
        val backend = FoodBackend()
        val env = foodEnv(backend.server)
        val form = EditForm(env, zalmEntry, onSaved = {}, onDeleted = { _, _ -> })
        form.fields.amount.value = "250"
        form.fields.kcal.value = "520"
        form.fields.protein.value = "50"
        form.fields.fat.value = "35"
        form.touched()
        form.save {}
        advanceUntilIdle()
        val patch = backend.server.seen.single { it.method == "PATCH" }
        assertEquals("/api/food/entries/52", patch.path)
        val body = patch.obj()
        assertEquals(250.0, body.num("amount"))
        assertTrue(body["micros"] == null || body["micros"] is JsonNull, "no micros in a PATCH: ${body["micros"]}")
    }

    @Test
    fun `the editor shows the stored micros only while amount unit and kcal are as the entry opened`() = runTest {
        val form = EditForm(foodEnv(FoodBackend().server), zalmEntry, onSaved = {}, onDeleted = { _, _ -> })
        assertTrue(form.microsShown())
        form.fields.amount.value = "250"
        assertFalse(form.microsShown(), "a typed amount: the stored values no longer describe it")
        form.fields.amount.value = "125"
        assertTrue(form.microsShown(), "typed back")
        form.fields.kcal.value = "300"
        assertFalse(form.microsShown(), "a typed kcal")
        form.fields.kcal.value = "260"
        assertTrue(form.microsShown())
        form.fields.unit.value = FoodUnit.ML
        assertFalse(form.microsShown(), "a unit change")
    }

    @Test
    fun `an Open Food Facts entry PATCH never carries micros either`() = runTest {
        val backend = FoodBackend()
        val env = foodEnv(backend.server)
        val milk = partial().entries.first { it.source == FoodSource.OFF }
        assertNotNull(milk.micros)
        val form = EditForm(env, milk, onSaved = {}, onDeleted = { _, _ -> })
        form.fields.amount.value = "400"
        form.touched()
        form.save {}
        advanceUntilIdle()
        val body = backend.server.seen.single { it.method == "PATCH" }.obj()
        assertEquals(400.0, body.num("amount"))
        assertTrue(body["micros"] == null || body["micros"] is JsonNull, "no micros in a PATCH: ${body["micros"]}")
    }

    // ---- fixed meals (V15) ----

    private val oats = FixedMealItem("Havermout", 60.0, "g", 225.0, 8.0, 38.0, 4.0, null, mapOf("fibre" to 6.0, "vitaminB1" to 0.3))
    private val milk = FixedMealItem("Halfvolle melk", 200.0, "ml", 92.0, 6.8, 9.6, 3.0, null, mapOf("calcium" to 240.0))
    private val banana = FixedMealItem("Banaan", 1.0, "serving", 105.0, null, null, null)

    @Test
    fun `an amount edit of a fixed meal item scales its micros and the others keep theirs`() {
        val scaled = FixedMealItems.scaled(milk, 400.0)
        assertEquals(mapOf("calcium" to 480.0), scaled.micros)
        assertEquals(184.0, scaled.kcal)
        assertEquals(oats.micros, FixedMealItems.scaled(oats, 60.0).micros)
        assertNull(FixedMealItems.scaled(banana, 2.0).micros)
        assertEquals(mapOf("calcium" to 120.0), FixedMealItems.microsAt(milk, 100.0))
        assertEquals(milk.micros, FixedMealItems.microsAt(milk, null))
        assertEquals(mapOf("fibre" to 3.0, "vitaminB1" to 0.15), FixedMealItems.microsAt(oats, 30.0))
    }

    @Test
    fun `Maak dit je vaste keeps the micros of each logged entry and a hand-typed item has none`() {
        val day = partial()
        val entries = day.entries.filter { it.slot == MealSlot.DINNER || it.source == FoodSource.QUICK }
        val meal = FixedMealText.fromEntries(MealSlot.DINNER, entries, nl)
        val zalm = meal.items.first { it.name == "Zalm" }
        assertEquals(mapOf("vitaminB12" to 3.5, "vitaminD" to 11.0, "phosphorus" to 300.0, "potassium" to 450.0, "selenium" to 30.0, "salt" to 0.2), zalm.micros)
        val quick = meal.items.last()
        assertNull(quick.micros)
        // an unknown id of the server does not travel into the meal
        val odd = entries.first().copy(micros = mapOf("fibre" to 1.0, "vitaminZ" to 5.0))
        assertEquals(mapOf("fibre" to 1.0), FixedMealText.fromEntries(MealSlot.DINNER, listOf(odd), nl).items.single().micros)
    }

    @Test
    fun `a fixed meal item with micros survives an encode and decode and one without writes null`() {
        val json = ApiJson.encodeToString(FixedMealItem.serializer(), oats)
        assertEquals(oats, ApiJson.decodeFromString(FixedMealItem.serializer(), json))
        val plain = ApiJson.encodeToString(FixedMealItem.serializer(), banana)
        assertTrue(ApiJson.parseToJsonElement(plain).jsonObject["micros"] is JsonNull)
    }
}
