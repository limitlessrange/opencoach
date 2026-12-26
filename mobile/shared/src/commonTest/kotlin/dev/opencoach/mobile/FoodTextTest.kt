package dev.opencoach.mobile

import dev.opencoach.mobile.api.ApiException
import dev.opencoach.mobile.api.ApiJson
import dev.opencoach.mobile.api.FoodRemaining
import dev.opencoach.mobile.api.FoodSource
import dev.opencoach.mobile.api.FoodUnit
import dev.opencoach.mobile.api.FoodTotals
import dev.opencoach.mobile.api.IntakeSource
import dev.opencoach.mobile.api.MealSlot
import dev.opencoach.mobile.api.Per100
import dev.opencoach.mobile.api.TargetHistory
import dev.opencoach.mobile.api.WeightGrip
import dev.opencoach.mobile.api.WeightGripState
import dev.opencoach.mobile.i18n.Lang
import dev.opencoach.mobile.i18n.food
import dev.opencoach.mobile.text.FoodField
import dev.opencoach.mobile.text.FoodText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The words of ADR 0022 section 10 for each state of food.md: one assertion per row of the Vandaag table and per lede. */
class FoodTextTest {
    private val nb = FoodText.NBSP
    private val nl = Lang.NL
    private val en = Lang.EN
    private fun history(json: String) = ApiJson.decodeFromString(TargetHistory.serializer(), json).days

    @Test
    fun `the Vandaag row says what is left of the target and of the protein`() {
        assertEquals("Nog 820${nb}kcal · nog 48${nb}g eiwit", FoodText.rowValue(foodDay(), nl))
        assertEquals("820${nb}kcal left · 48${nb}g protein to go", FoodText.rowValue(foodDay(), en))
    }

    @Test
    fun `the Vandaag row of a day with nothing logged names the target and the protein goal`() {
        assertEquals("Doel 2.250${nb}kcal · 144${nb}g eiwit", FoodText.rowValue(foodDay(Fixtures.foodEmpty), nl))
        assertEquals("Target 2,250${nb}kcal · 144${nb}g protein", FoodText.rowValue(foodDay(Fixtures.foodEmpty), en))
    }

    @Test
    fun `the Vandaag row of a day over the target counts the kcal above it and says enough protein`() {
        assertEquals("190${nb}kcal boven je doel · genoeg eiwit", FoodText.rowValue(foodDay(Fixtures.foodOver), nl))
    }

    @Test
    fun `the Vandaag row of a day exactly on the target says Op je dagdoel`() {
        val day = foodDay().copy(remaining = FoodRemaining(0.0, 12.0))
        assertEquals("Op je dagdoel · nog 12${nb}g eiwit", FoodText.rowValue(day, nl))
        assertEquals("On target · 12${nb}g protein to go", FoodText.rowValue(day, en))
    }

    @Test
    fun `the Vandaag row without a target says what was eaten and leaves out unknown protein`() {
        assertEquals("1.430${nb}kcal gegeten · 96${nb}g eiwit", FoodText.rowValue(foodDay(Fixtures.foodTargetNone), nl))
        val noProtein = foodDay(Fixtures.foodTargetNone).copy(totals = FoodTotals(1430.0))
        assertEquals("1.430${nb}kcal gegeten", FoodText.rowValue(noProtein, nl))
        assertEquals("Nog niets vandaag", FoodText.rowValue(foodDay(Fixtures.foodTargetNone).copy(intakeSource = IntakeSource.NONE, totals = FoodTotals()), nl))
        assertEquals("Nothing yet today", FoodText.rowValue(foodDay(Fixtures.foodTargetNone).copy(intakeSource = IntakeSource.NONE, totals = FoodTotals()), en))
    }

    @Test
    fun `the Vandaag row has no valence word in any state`() {
        val states = listOf(Fixtures.foodDay, Fixtures.foodEmpty, Fixtures.foodOver, Fixtures.foodTargetNone, Fixtures.foodFloor)
        val banned = listOf("goed", "slecht", "te veel", "helaas", "great", "bad", "too much", "good job")
        states.forEach { s -> Lang.entries.forEach { l -> val v = FoodText.rowValue(foodDay(s), l).lowercase(); banned.forEach { assertTrue(it !in v, "$it in $v") } } }
    }

    @Test
    fun `the day lede per state`() {
        assertEquals("Nog 820${nb}kcal" to "voor vandaag.", FoodText.dayLede(foodDay(), true, nl).let { it.head to it.tail })
        assertEquals("2.250${nb}kcal" to "is je doel voor vandaag.", FoodText.dayLede(foodDay(Fixtures.foodEmpty), true, nl).let { it.head to it.tail })
        assertEquals("190${nb}kcal boven je doel." to "Je at 2.440${nb}kcal.", FoodText.dayLede(foodDay(Fixtures.foodOver), true, nl).let { it.head to it.tail })
        assertEquals("1.430${nb}kcal gegeten." to null, FoodText.dayLede(foodDay(Fixtures.foodTargetNone), true, nl).let { it.head to it.tail })
        assertEquals("1.960${nb}kcal gegeten." to "Je doel was 2.250${nb}kcal.", FoodText.dayLede(foodDay(Fixtures.foodPast), false, nl).let { it.head to it.tail })
        assertEquals("Niets bijgehouden." to "Je doel was 2.250${nb}kcal.", FoodText.dayLede(foodDay(Fixtures.foodEmpty), false, nl).let { it.head to it.tail })
        assertEquals("On target." to "You ate 2,250${nb}kcal.", FoodText.dayLede(foodDay().copy(totals = FoodTotals(2250.0), remaining = FoodRemaining(0.0, 0.0)), true, en).let { it.head to it.tail })
        assertEquals("Nog niets bijgehouden." to null, FoodText.dayLede(foodDay(Fixtures.foodTargetNone).copy(intakeSource = IntakeSource.NONE), true, nl).let { it.head to it.tail })
    }

    @Test
    fun `the macro line lists what is known and the protein against its target`() {
        assertEquals("Eiwit 96 van 144${nb}g · koolhydraten 150${nb}g · vet 48${nb}g", FoodText.macroLine(foodDay(), nl))
        assertEquals("Eiwitdoel 144${nb}g", FoodText.macroLine(foodDay(Fixtures.foodEmpty), nl))
        assertEquals("Protein target 144${nb}g", FoodText.macroLine(foodDay(Fixtures.foodEmpty), en))
        val partial = foodDay().copy(totals = FoodTotals(1430.0, 96.0, null, 48.0))
        assertEquals("Eiwit 96 van 144${nb}g · vet 48${nb}g", FoodText.macroLine(partial, nl))
        assertNull(FoodText.macroLine(foodDay().copy(totals = FoodTotals(1430.0)), nl))
    }

    @Test
    fun `an entry row shows name amount kcal and the note of its source`() {
        val day = foodDay()
        fun row(id: Long) = FoodText.entryRow(day.entries.single { it.id == id }, nl)
        assertEquals(listOf("Havermout", "60${nb}g", "225${nb}kcal", "Huismerk"), row(21).let { listOf(it.name, it.amount, it.kcal, it.note) })
        assertEquals(listOf("Banaan", "1${nb}portie", "105${nb}kcal", "schatting"), row(23).let { listOf(it.name, it.amount, it.kcal, it.note) })
        assertEquals("uit je weekplan", row(26).note)
        assertEquals("recept uit Mealie", row(30).note)
        assertEquals(listOf("Snel ingevoerd", null, "100${nb}kcal", null), row(29).let { listOf(it.name, it.amount, it.kcal, it.note) })
        assertEquals("Halfvolle melk, 200 ml, 92 kcal, Zuivelhoeve. Aanpassen", row(22).spoken)
        assertEquals("Snel ingevoerd, 100 kcal. Aanpassen", row(29).spoken)
        assertEquals("Banaan, 1 serving, 105 kcal, estimate. Edit", FoodText.entryRow(day.entries.single { it.id == 23L }, en).spoken)
        assertEquals("uit Garmin Connect", row(51).note)
    }

    @Test
    fun `a search result line shows brand and per100 or says calories are unknown`() {
        val products = ApiJson.decodeFromString(dev.opencoach.mobile.api.FoodProducts.serializer(), Fixtures.foodProducts).products
        // "per" stays with its number and the number with its unit: at a large text size "g" never wraps alone
        assertEquals("Huismerk · 120${nb}kcal per${nb}100${nb}g", FoodText.resultLine(products[0], nl))
        assertEquals("Zuivelhoeve · calories unknown".replace("calories unknown", "calorieën onbekend"), FoodText.resultLine(products[1], nl))
        assertEquals("Kwark mager".let { "56${nb}kcal per${nb}100${nb}g" }, FoodText.resultLine(products[5], nl))
        assertEquals("Zuivelhoeve · 62${nb}kcal per${nb}100${nb}ml", FoodText.resultLine(products[3], nl))
    }

    @Test
    fun `slots appear only where an entry or an unlogged planned meal is and Garmin items stay out of an OpenCoach day`() {
        val groups = FoodText.slotGroups(foodDay())
        assertEquals(listOf(MealSlot.BREAKFAST, MealSlot.LUNCH, MealSlot.DINNER, MealSlot.SNACK), groups.map { it.slot })
        assertEquals(listOf(422.0, 520.0, null, 488.0), groups.map { it.totalKcal })
        assertEquals(listOf(3, 3, 0, 4), groups.map { it.entries.size })
        assertEquals(listOf("Linzensoep"), groups.single { it.slot == MealSlot.DINNER }.planned.map { it.recipeName })
        assertEquals(listOf("Appelcake"), groups.single { it.slot == MealSlot.SNACK }.planned.map { it.recipeName })
        assertTrue(groups.flatMap { it.entries }.none { it.source == FoodSource.GARMIN })
        val (notCounted, hidden) = FoodText.garminGroups(foodDay())
        assertEquals(listOf("Tosti kaas", "Appel"), notCounted.map { it.name })
        assertEquals(listOf("Croissant"), hidden.map { it.name })
        assertTrue(FoodText.slotGroups(foodDay(Fixtures.foodEmpty)).map { it.slot } == listOf(MealSlot.DINNER))
    }

    @Test
    fun `an invalid Garmin item carries its own note and a quick row shows no amount`() {
        val day = foodDay(Fixtures.foodGarmin)
        val bad = day.entries.first().copy(invalid = true, kcal = null)
        val row = FoodText.entryRow(bad, nl)
        assertEquals("Dit onderdeel klopt niet en telt niet mee.", row.note)
        assertEquals("—", row.kcal)
        assertEquals("This item doesn't add up and doesn't count.", FoodText.entryRow(bad, en).note)
        val named = foodDay(Fixtures.foodOver).entries.first()
        assertEquals(FoodSource.QUICK, named.source)
        assertNull(FoodText.entryRow(named, nl).amount)
    }

    @Test
    fun `a Garmin day shows its items in the slots and has no not counted group`() {
        val day = foodDay(Fixtures.foodGarmin)
        assertEquals(4, FoodText.slotGroups(day).sumOf { it.entries.size })
        assertEquals(emptyList(), FoodText.garminGroups(day).first)
    }

    @Test
    fun `an invalid Garmin item is listed with the hidden ones and never counted`() {
        val day = foodDay(Fixtures.foodGarmin)
        val bad = day.copy(entries = day.entries.map { if (it.id == 54L) it.copy(invalid = true) else it })
        assertEquals(3, FoodText.countedEntries(bad).size)
        assertEquals(listOf(54L, 55L), FoodText.garminGroups(bad).second.map { it.id }, "the fixture's own invalid item sits with it")
        assertEquals(3, FoodText.slotGroups(bad).sumOf { it.entries.size })
    }

    @Test
    fun `the unknown macro foot line shows when a counted entry lacks a macro`() {
        assertTrue(FoodText.hasUnknownMacros(foodDay()))
        assertTrue(!FoodText.hasUnknownMacros(foodDay(Fixtures.foodOver)))
    }

    @Test
    fun `the meter scale runs to the target until the day is over it`() {
        val m = assertNotNull(FoodText.meter(foodDay()))
        assertEquals(1430f / 2250f, m.fill)
        assertEquals(1f, m.tick)
        val over = assertNotNull(FoodText.meter(foodDay(Fixtures.foodOver)))
        assertEquals(1f, over.fill)
        assertEquals(2250f / 2440f, over.tick)
        assertNull(FoodText.meter(foodDay(Fixtures.foodTargetNone)))
        assertEquals("1.430 van 2.250 kcal gegeten", FoodText.meterSpoken(foodDay(), nl))
    }

    @Test
    fun `the target row names its source`() {
        assertEquals("op basis van wat je verbrandt volgens Garmin", FoodText.targetRowValue(foodDay(), nl))
        assertEquals("geleerd uit wat je at en woog", FoodText.targetRowValue(foodDay(Fixtures.foodTargetAdaptive), nl))
        assertEquals("nog niet te berekenen", FoodText.targetRowValue(foodDay(Fixtures.foodTargetNone), nl))
    }

    @Test
    fun `the clock picks the slot for today`() {
        assertEquals(MealSlot.BREAKFAST, FoodText.slotByClock(0))
        assertEquals(MealSlot.BREAKFAST, FoodText.slotByClock(10 * 60 + 29))
        assertEquals(MealSlot.LUNCH, FoodText.slotByClock(10 * 60 + 30))
        assertEquals(MealSlot.LUNCH, FoodText.slotByClock(14 * 60 + 59))
        assertEquals(MealSlot.SNACK, FoodText.slotByClock(15 * 60))
        assertEquals(MealSlot.DINNER, FoodText.slotByClock(17 * 60))
        assertEquals(MealSlot.DINNER, FoodText.slotByClock(20 * 60 + 59))
        assertEquals(MealSlot.SNACK, FoodText.slotByClock(21 * 60))
    }

    @Test
    fun `S1 limits are checked before a POST`() {
        fun bad(name: String = "x", amount: Double? = 1.0, unit: FoodUnit = FoodUnit.SERVING, kcal: Double? = 100.0, p: Double? = null, c: Double? = null, f: Double? = null) =
            FoodText.validate(name, amount, unit, kcal, p, c, f)
        assertEquals(emptySet(), bad())
        assertEquals(setOf(FoodField.KCAL), bad(kcal = null))
        assertEquals(setOf(FoodField.KCAL), bad(kcal = 3001.0))
        assertEquals(setOf(FoodField.KCAL), bad(kcal = -1.0))
        assertEquals(setOf(FoodField.AMOUNT), bad(amount = 0.0))
        assertEquals(setOf(FoodField.AMOUNT), bad(amount = 21.0))
        assertEquals(emptySet(), bad(amount = 3000.0, unit = FoodUnit.G))
        assertEquals(setOf(FoodField.AMOUNT), bad(amount = 3001.0, unit = FoodUnit.ML))
        assertEquals(setOf(FoodField.NAME), bad(name = "a".repeat(121)))
        assertEquals(setOf(FoodField.NAME), bad(name = "a\nb"))
        assertEquals(setOf(FoodField.PROTEIN), bad(p = -1.0))
        assertEquals(setOf(FoodField.MACROS), bad(kcal = 100.0, p = 50.0, c = 50.0, f = 50.0))
        assertEquals(emptySet(), bad(kcal = 100.0, p = 10.0, c = 12.0, f = 1.0))
        assertEquals(emptySet(), bad(kcal = 100.0, p = 50.0))
    }

    @Test
    fun `decimals read with a comma or a point`() {
        assertEquals(1.5, FoodText.parseDecimal("1,5"))
        assertEquals(1.5, FoodText.parseDecimal(" 1.5 "))
        assertNull(FoodText.parseDecimal(""))
        assertTrue(FoodText.parseDecimal("abc")?.isNaN() == true)
        assertEquals("1,5", FoodText.field(1.5, nl))
        assertEquals("1.5", FoodText.field(1.5, en))
        assertEquals("60", FoodText.field(60.0, nl))
    }

    @Test
    fun `a query of 6 to 14 digits is a barcode`() {
        assertTrue(FoodText.isBarcodeQuery("8710400000035"))
        assertTrue(FoodText.isBarcodeQuery(" 12345678 "))
        assertTrue(FoodText.isBarcodeQuery("1234567"))
        assertTrue(FoodText.isBarcodeQuery("123456"))
        assertTrue(!FoodText.isBarcodeQuery("12345"))
        assertTrue(!FoodText.isBarcodeQuery("123456789012345"))
        assertTrue(!FoodText.isBarcodeQuery("yoghurt 10"))
    }

    @Test
    fun `an Open Food Facts amount previews per100 times the amount`() {
        val per = Per100(120.0, 8.7, 4.0, 8.0)
        val n = FoodText.productNutrition(per, 150.0, FoodUnit.G, 150.0)
        assertEquals(180.0, n.kcal)
        val serving = FoodText.productNutrition(per, 1.0, FoodUnit.SERVING, 150.0)
        assertEquals(180.0, serving.kcal)
        assertNull(FoodText.productNutrition(Per100(null, 4.5), 100.0, FoodUnit.G, null).kcal)
        assertEquals("180${nb}kcal · eiwit 13${nb}g · koolhydraten 6${nb}g · vet 12${nb}g", FoodText.preview(180.0, 13.05, 6.0, 12.0, nl))
        assertEquals("180${nb}kcal · eiwit 13${nb}g", FoodText.preview(180.0, 13.0, null, null, nl))
        assertEquals(1.0 to FoodUnit.SERVING, FoodText.defaultAmount(150.0, FoodUnit.G))
        assertEquals(100.0 to FoodUnit.ML, FoodText.defaultAmount(null, FoodUnit.ML))
    }

    @Test
    fun `the ledger adds up in the fixed order with the signs of the words`() {
        val rows = FoodText.ledger(foodDay().target!!, goalWeight = true, lang = nl)
        assertEquals(listOf("Wat je verbrandt", "Afvallen, 0,5${nb}kg per week", "Je training vandaag", "Dagdoel", "Eiwit"), rows.map { it.label })
        assertEquals(listOf("2.600${nb}kcal", "−${nb}550${nb}kcal", "+${nb}200${nb}kcal", "2.250${nb}kcal", "144${nb}g"), rows.map { it.value })
        assertEquals("gemiddelde van je laatste 7 dagen in Garmin", rows[0].note)
        assertEquals("uit je weekplan", rows[2].note)
        assertEquals("afgerond op 10${nb}kcal", rows[3].note)
        assertEquals("1,8${nb}g per kilo van je streefgewicht", rows[4].note)
        val weight = FoodText.ledger(foodDay().target!!, goalWeight = false, lang = nl)
        assertTrue(weight.last().note!!.contains("van je gewicht"))
    }

    @Test
    fun `the ledger energy row comes from the target and not from the profile`() {
        val target = foodDay().target!!
        assertEquals("Afvallen, 0,25${nb}kg per week", FoodText.ledger(target.copy(paceKgPerWeek = 0.25), true, nl)[1].label)
        assertEquals("niets gepland, of rust", FoodText.ledger(target.copy(trainingAdjustKcal = 0.0), true, nl)[2].note)
        assertEquals("Losing 0.5${nb}kg a week", FoodText.ledger(target, true, en)[1].label)
    }

    @Test
    fun `a floor adds its own row with what the floor added`() {
        val rows = FoodText.ledger(foodDay(Fixtures.foodFloor).target!!, true, nl)
        assertEquals(listOf("Wat je verbrandt", "Afvallen, 0,5${nb}kg per week", "Je training vandaag", "Ondergrens", "Dagdoel", "Eiwit"), rows.map { it.label })
        assertEquals("+${nb}300${nb}kcal", rows[3].value)
        assertEquals("je dagdoel is opgehoogd tot je ondergrens", rows[3].note)
    }

    @Test
    fun `a kept estimate says KEPT instead of ADAPTIVE and OK keeps the daily adjustment words`() {
        val base = history(Fixtures.foodHistoryAdaptive)
        val adaptive = foodDay(Fixtures.foodTargetAdaptive).target!!
        val kept = FoodText.learnLines(adaptive.copy(weightGrip = WeightGrip(WeightGripState.SPARSE, 2)), base, nl)
        assertEquals(FoodText.nb(nl.food["target.learn.KEPT"]), kept[0])
        assertTrue(kept.none { it.startsWith("Geleerd uit 22") })
        assertEquals("Learned from earlier weeks. It stays put until your weight gives enough to go on again.", FoodText.learnLines(adaptive.copy(weightGrip = WeightGrip(WeightGripState.NOISY, 9)), base, en)[0])
        assertTrue(FoodText.learnLines(adaptive, base, nl)[0].startsWith("Geleerd uit 22"))
        assertTrue(FoodText.learnLines(adaptive.copy(weightGrip = null), base, nl)[0].startsWith("Geleerd uit 22"), "an older server reads as OK")
    }

    @Test
    fun `the weight line follows the grip and not the average at the window ends`() {
        val noWeightEnds = history(Fixtures.foodHistoryNone)
        val withWeight = history(Fixtures.foodHistory)
        val target = foodDay(Fixtures.foodGarmin).target!!
        fun weightLine(t: dev.opencoach.mobile.api.FoodTarget, h: List<dev.opencoach.mobile.api.TargetHistoryDay>) = FoodText.learnLines(t, h, nl).any { it.startsWith("Daarvoor is ook je gewicht nodig") }
        assertTrue(!weightLine(target, noWeightEnds), "grip missing reads as OK even with no avg7 at the ends")
        assertTrue(weightLine(target.copy(weightGrip = WeightGrip(WeightGripState.SPARSE, 1)), withWeight), "SPARSE shows it with avg7 present")
        assertTrue(weightLine(target.copy(weightGrip = WeightGrip(WeightGripState.NOISY, 9)), withWeight))
        assertTrue(!weightLine(target.copy(weightGrip = WeightGrip(WeightGripState.OK, 5)), noWeightEnds))
    }

    @Test
    fun `the sparse grip says too short only for the reason SHORT`() {
        val target = foodDay(Fixtures.foodTargetSparse).target!!
        fun key(reason: String?, state: WeightGripState = WeightGripState.SPARSE) = FoodText.gripKey(target.copy(weightGrip = WeightGrip(state, 4, reason)))
        assertEquals("target.grip.SPARSE.SHORT", key("SHORT"))
        assertEquals("target.grip.SPARSE", key("FEW"))
        assertEquals("target.grip.SPARSE", key(null), "an older server sends no reason")
        assertEquals("target.grip.SPARSE", key("SOMETHING_NEW"), "a word this app does not know")
        assertEquals("target.grip.NOISY", key("SHORT", WeightGripState.NOISY), "the reason belongs to SPARSE only")
        val lines = FoodText.learnLines(target.copy(weightGrip = WeightGrip(WeightGripState.SPARSE, 4, "SHORT")), history(Fixtures.foodHistoryNone), nl)
        assertTrue(FoodText.nb(nl.food["target.grip.SPARSE.SHORT"]) in lines, "the sentence of the reason is on the page")
        assertTrue(FoodText.nb(nl.food["target.grip.SPARSE"]) !in lines)
    }

    @Test
    fun `the grip line shows for SPARSE and NOISY and not for OK UNKNOWN or an older server`() {
        val base = history(Fixtures.foodHistoryNone)
        fun lines(json: String, lang: Lang = nl) = FoodText.learnLines(foodDay(json).target, base, lang)
        val weight = FoodText.nb(nl.food["target.learn.weight"])
        val noisy = lines(Fixtures.foodTargetNoisy)
        assertEquals(FoodText.nb(nl.food["target.grip.NOISY"]), noisy[noisy.indexOfFirst { it == weight } + 1])
        assertTrue(noisy.size == lines(Fixtures.foodGarmin).size + 2, "weight line and grip line")
        assertEquals(en.food["target.grip.NOISY"], lines(Fixtures.foodTargetNoisy, en).first { it.startsWith("Your weight moves") })
        assertTrue(lines(Fixtures.foodTargetSparse).any { it.startsWith("Nog te weinig wegingen") })
        val okTarget = foodDay(Fixtures.foodTargetAdaptive).target
        assertEquals(FoodText.learnLines(okTarget?.copy(weightGrip = null), base, nl), FoodText.learnLines(okTarget, base, nl), "OK adds nothing")
        assertEquals(lines(Fixtures.foodGarmin).size, lines(Fixtures.foodTargetGripUnknown).size, "UNKNOWN adds nothing")
        assertNull(FoodText.gripKey(foodDay(Fixtures.foodGarmin).target))
    }

    @Test
    fun `the learning lines depend on the source and on the weight at the window ends`() {
        val base = history(Fixtures.foodHistory)
        val adaptive = history(Fixtures.foodHistoryAdaptive)
        val none = history(Fixtures.foodHistoryNone)
        assertEquals(9, FoodText.completeDays28(base))
        assertEquals(22, FoodText.completeDays28(adaptive))
        assertEquals(5, FoodText.completeDays28(none))
        val garmin = FoodText.learnLines(foodDay().target, base, nl)
        assertEquals("Na 14 volledig bijgehouden dagen in 4 weken leren we hoeveel je echt verbrandt uit wat je eet en hoe je gewicht verandert. Nu: 9 van 14.", garmin[0])
        assertEquals(3, garmin.size)
        assertEquals("Geleerd uit 22 volledig bijgehouden dagen in de laatste 4 weken. Het past zich elke dag een beetje aan.", FoodText.learnLines(foodDay(Fixtures.foodTargetAdaptive).target, adaptive, nl)[0])
        val noneLines = FoodText.learnLines(null, none, nl)
        assertTrue(noneLines.none { it.startsWith("Daarvoor is ook je gewicht nodig") }, "no target, no grip, no weight line")
        assertTrue(noneLines.none { it.startsWith("Lager dan je ondergrens") }, "no target to bound yet")
        assertTrue(FoodText.learnLines(foodDay(Fixtures.foodFloor).target, base, nl).last().startsWith("Lager dan je ondergrens"))
        assertTrue(garmin.last().startsWith("Lager dan je ondergrens"), "a target without a floor still says the safety rule")
        assertTrue(FoodText.learnLines(foodDay(Fixtures.foodTargetAdaptive).target, adaptive, nl).last().startsWith("Lager dan je ondergrens"))
    }

    @Test
    fun `the history keeps eight ISO weeks and leaves today out of the plot`() {
        val days = history(Fixtures.foodHistory)
        val weeks = FoodText.weekSummaries(days)
        assertEquals(8, weeks.size)
        assertEquals(42, weeks.first().week)
        assertEquals(49, weeks.last().week)
        assertEquals(55, FoodText.chartDays(days, "2026-12-01").size)
        assertEquals(56, FoodText.chartDays(days, null).size)
        assertEquals(1, weeks.last().complete)
        assertEquals("Week 49: geen volledige dagen.", FoodText.weekSpoken(weeks.first { it.complete == 0 }, nl).replace(Regex("Week \\d+"), "Week 49"))
        val withData = weeks.first { it.complete > 0 }
        assertTrue(FoodText.weekSpoken(withData, nl).startsWith("Week ${withData.week}: gemiddeld "))
        val domain = assertNotNull(FoodText.intakeDomain(days))
        assertTrue(domain.first < 2050 && domain.second > 2600)
        assertNull(FoodText.intakeDomain(emptyList()))
    }

    @Test
    fun `the chart end labels say gem and split into name and number`() {
        assertEquals("gem. verbrand" to "2.560", FoodText.endLabel(nl, "target.history.expenditure", "kcal" to "2.560"))
        assertEquals("gem." to "81,2${nb}kg", FoodText.endLabel(nl, "target.history.weightEnd", "kg" to "81,2"))
        assertEquals("avg. burned" to "2,560", FoodText.endLabel(en, "target.history.expenditure", "kcal" to "2,560"))
        assertEquals("gem. verbrand 2.560", FoodText.w(nl, "target.history.expenditure", "kcal" to "2.560"))
    }

    @Test
    fun `plot 1 needs a target or an expenditure somewhere in the days`() {
        assertTrue(FoodText.hasReference(history(Fixtures.foodHistory)))
        assertTrue(FoodText.hasReference(history(Fixtures.foodHistoryAdaptive)))
        assertTrue(!FoodText.hasReference(history(Fixtures.foodHistoryNone)))
    }

    @Test
    fun `the few line shows whenever fewer than three days are complete even with a weight plot`() {
        val none = history(Fixtures.foodHistoryNone)
        assertTrue(FoodText.weightPoints(none) >= 3)
        assertTrue(!FoodText.showsFewLine(none), "5 complete days")
        var left = 2
        val twoComplete = none.map { d -> if (d.intakeKcal != null && left > 0) { left--; d.copy(complete = true) } else d.copy(complete = false) }
        assertEquals(2, FoodText.completeCount(twoComplete))
        assertTrue(FoodText.showsFewLine(twoComplete))
        assertTrue(FoodText.weightPoints(twoComplete) >= 3)
    }

    @Test
    fun `a write error maps to the line of the field the server named`() {
        fun err(code: String, field: String? = null, status: Int = 400) = ApiException(ApiException.Kind.HTTP, status, code, field = field)
        assertEquals(mapOf(FoodField.KCAL to "error.INVALID_NUTRITION.kcal"), FoodText.writeIssue(err("INVALID_NUTRITION", "kcal"), FoodUnit.G).fields)
        assertEquals(mapOf(FoodField.PROTEIN to "error.INVALID_NUTRITION.macro"), FoodText.writeIssue(err("INVALID_NUTRITION", "protein"), FoodUnit.G).fields)
        assertEquals(mapOf(FoodField.FAT to "error.INVALID_NUTRITION.macro"), FoodText.writeIssue(err("INVALID_NUTRITION", "fatG"), FoodUnit.G).fields)
        assertEquals(mapOf(FoodField.MACROS to "error.INVALID_NUTRITION.macros"), FoodText.writeIssue(err("INVALID_NUTRITION", "macros"), FoodUnit.G).fields)
        assertEquals(mapOf(FoodField.AMOUNT to "error.INVALID_NUTRITION.amount"), FoodText.writeIssue(err("INVALID_NUTRITION", "amount"), FoodUnit.G).fields)
        assertEquals(mapOf(FoodField.AMOUNT to "error.INVALID_NUTRITION.amountServing"), FoodText.writeIssue(err("INVALID_NUTRITION", "amount"), FoodUnit.SERVING).fields)
        assertEquals(mapOf(FoodField.NAME to "error.INVALID_NUTRITION.name"), FoodText.writeIssue(err("INVALID_NUTRITION", "name"), FoodUnit.G).fields)
        assertEquals("error.INVALID_NUTRITION", FoodText.writeIssue(err("INVALID_NUTRITION"), FoodUnit.G).general)
        assertEquals("error.INVALID_NUTRITION", FoodText.writeIssue(err("INVALID_NUTRITION", "weird"), FoodUnit.G).general)
        assertEquals("error.INVALID_SOURCE", FoodText.writeIssue(err("INVALID_SOURCE"), FoodUnit.G).general)
        val gone = FoodText.writeIssue(err("ENTRY_NOT_FOUND", status = 404), FoodUnit.G)
        assertEquals("error.ENTRY_NOT_FOUND", gone.general)
        assertTrue(gone.gone)
        assertEquals("food.saveFailed", FoodText.writeIssue(ApiException(ApiException.Kind.NETWORK), FoodUnit.G).general)
    }

    @Test
    fun `search and estimate failures use the words of their codes`() {
        fun err(code: String, status: Int) = ApiException(ApiException.Kind.HTTP, status, code)
        assertEquals("Deze barcode staat niet in Open Food Facts.", FoodText.searchProblem(err("PRODUCT_NOT_FOUND", 404), nl))
        assertEquals("Open Food Facts is nu niet bereikbaar.", FoodText.searchProblem(err("FOOD_SOURCE_UNAVAILABLE", 502), nl))
        assertEquals("Open Food Facts is getting too many requests from this server. Try again in a minute.", FoodText.searchProblem(err("FOOD_RATE_LIMIT", 429), en))
        assertEquals("Typ minstens 3 tekens.", FoodText.searchProblem(err("QUERY_TOO_SHORT", 400), nl))
        assertEquals("Schatten doet de coach, en die staat uit.", FoodText.estimateProblem(err("COACH_DISABLED", 409), nl))
        assertEquals("De coach kon dit niet schatten. Probeer het opnieuw of beschrijf het anders.", FoodText.estimateProblem(err("SOMETHING", 502), nl))
    }

    @Test
    fun `formatting keeps a number with its unit and a sign with its number`() {
        assertEquals("820${nb}kcal", FoodText.nb("820 kcal"))
        assertEquals("−${nb}550${nb}kcal", FoodText.nb("− 550 kcal"))
        assertEquals("0,5${nb}kg", FoodText.nb("0,5 kg"))
        assertEquals("1${nb}portie", FoodText.nb("1 portie"))
        assertEquals("200${nb}ml", FoodText.nb("200 ml"))
        assertEquals("144 gram", FoodText.nb("144 gram"))
        assertEquals("di 1 dec", FoodText.dateLabel("2026-12-01", nl))
        assertEquals("Tue 1 Dec", FoodText.dateLabel("2026-12-01", en))
    }
}
