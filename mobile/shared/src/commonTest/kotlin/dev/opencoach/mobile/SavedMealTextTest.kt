package dev.opencoach.mobile

import dev.opencoach.mobile.api.ApiException
import dev.opencoach.mobile.api.ApiJson
import dev.opencoach.mobile.api.FoodPortion
import dev.opencoach.mobile.api.FoodSource
import dev.opencoach.mobile.api.FoodUnit
import dev.opencoach.mobile.api.MealSlot
import dev.opencoach.mobile.api.SavedMeal
import dev.opencoach.mobile.api.SavedMealItem
import dev.opencoach.mobile.api.SavedMealItemPut
import dev.opencoach.mobile.api.SavedMealPutInput
import dev.opencoach.mobile.api.SavedMeals
import dev.opencoach.mobile.i18n.Lang
import dev.opencoach.mobile.text.DoorView
import dev.opencoach.mobile.text.FoodText
import dev.opencoach.mobile.text.EditRow
import dev.opencoach.mobile.text.ItemKind
import dev.opencoach.mobile.text.MealIssue
import dev.opencoach.mobile.text.MealsState
import dev.opencoach.mobile.text.SavedMealText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The pure rules of "Mijn maaltijden" (ADR 0022 F36, D97): what a screen decides lives here and is checked on content. */
class SavedMealTextTest {
    private val meals: List<SavedMeal> = ApiJson.decodeFromString(SavedMeals.serializer(), Fixtures.savedMealsList).meals

    private fun meal(id: Long, name: String, vararg items: String) =
        SavedMeal(id, name, 100.0, items = items.mapIndexed { i, n -> SavedMealItem(id * 10 + i, FoodSource.ESTIMATE, n, kcal = 10.0) })

    private fun http(status: Int, code: String?) = ApiException(ApiException.Kind.HTTP, status, code)

    @Test
    fun `the contract list decodes with its items and unknown keys ignored`() {
        assertEquals(10, meals.size)
        assertEquals("Havermout met banaan", meals[0].name)
        assertEquals(listOf(101L, 102L, 103L), meals[0].items.map { it.id })
        assertEquals(1.0, meals[0].items[1].count)
        assertEquals(120.0, meals[0].items[1].portion?.grams)
        assertNull(meals[2].proteinG)
        val extra = ApiJson.decodeFromString(SavedMeals.serializer(), """{"meals":[{"id":1,"name":"x","kcal":1,"items":[],"surprise":true}],"more":1}""")
        assertEquals(1, extra.meals.size)
    }

    @Test
    fun `an unknown item source decodes to UNKNOWN`() {
        val m = ApiJson.decodeFromString(SavedMeals.serializer(), """{"meals":[{"id":1,"name":"x","kcal":1,"items":[{"id":2,"source":"NEW","unit":"cup","kcal":1}]}]}""").meals.single()
        assertEquals(FoodSource.UNKNOWN, m.items.single().source)
        assertEquals(FoodUnit.UNKNOWN, m.items.single().unit)
    }

    @Test
    fun `the door follows what is known of the list`() {
        assertEquals(DoorView.None, SavedMealText.door(MealsState.Unknown))
        assertEquals(DoorView.None, SavedMealText.door(MealsState.Unsupported))
        assertEquals(DoorView.None, SavedMealText.door(MealsState.Loaded(emptyList())))
        assertEquals(DoorView.Count(10), SavedMealText.door(MealsState.Loaded(meals)))
        assertEquals(DoorView.Unavailable, SavedMealText.door(MealsState.Failed(null)))
        assertEquals(DoorView.Count(10), SavedMealText.door(MealsState.Failed(meals)))
        assertEquals(DoorView.None, SavedMealText.door(MealsState.Failed(emptyList())))
    }

    @Test
    fun `the verb shows only with a saveable entry and a list that is neither unknown nor unsupported`() {
        val day = foodDay()
        val breakfast = SavedMealText.slotEntries(day, MealSlot.BREAKFAST)
        assertEquals(listOf(21L, 22L, 23L), SavedMealText.saveableOf(breakfast).map { it.id })
        assertTrue(SavedMealText.verbShown(MealsState.Loaded(meals), breakfast))
        assertTrue(SavedMealText.verbShown(MealsState.Failed(null), breakfast))
        assertFalse(SavedMealText.verbShown(MealsState.Unknown, breakfast))
        assertFalse(SavedMealText.verbShown(MealsState.Unsupported, breakfast))
        assertFalse(SavedMealText.verbShown(MealsState.Loaded(meals), emptyList()))
    }

    @Test
    fun `a Garmin item and a hidden or invalid or calorie-less entry are not saveable`() {
        val day = foodDay()
        val garmin = day.entries.first { it.source == FoodSource.GARMIN }
        val own = day.entries.first { it.id == 21L }
        assertFalse(SavedMealText.saveable(garmin))
        assertFalse(SavedMealText.saveable(own.copy(hidden = true)))
        assertFalse(SavedMealText.saveable(own.copy(invalid = true)))
        assertFalse(SavedMealText.saveable(own.copy(kcal = null)))
        assertTrue(SavedMealText.saveable(own))
        assertEquals(listOf(own.id), SavedMealText.leftOut(listOf(own.copy(kcal = null), garmin.copy(kcal = null))).map { it.id })
    }

    @Test
    fun `an entry the person never touched is ticked and a set tick survives`() {
        val entries = SavedMealText.slotEntries(foodDay(), MealSlot.BREAKFAST)
        val rows = SavedMealText.ticksFor(entries, mapOf(22L to false))
        assertEquals(listOf(true, false, true), rows.map { it.ticked })
        assertEquals(listOf(21L, 23L), SavedMealText.tickedIds(rows))
    }

    @Test
    fun `the portions step by halves from half to 20 and stay at the ends`() {
        assertEquals(1.5, SavedMealText.stepPortions(1.0, 1))
        assertEquals(2.5, SavedMealText.stepPortions(2.0, 1))
        assertEquals(0.5, SavedMealText.stepPortions(1.0, -1))
        assertEquals(0.5, SavedMealText.stepPortions(0.5, -1))
        assertEquals(20.0, SavedMealText.stepPortions(20.0, 1))
        assertEquals(19.5, SavedMealText.stepPortions(20.0, -1))
        assertEquals(1.5, SavedMealText.stepPortions(1.3, 1))
        assertEquals(1.0, SavedMealText.stepPortions(1.3, -1))
        assertEquals(1.5, SavedMealText.stepPortions(1.7, -1))
        assertEquals("1,5", SavedMealText.steppedPortionsText("1", 1, Lang.NL))
        assertEquals("1,5", SavedMealText.steppedPortionsText("", 1, Lang.NL))
    }

    @Test
    fun `typed portions are more than 0 up to 20 and rounded to 2 decimals`() {
        assertNull(SavedMealText.parsePortions("0"))
        assertNull(SavedMealText.parsePortions("20,5"))
        assertNull(SavedMealText.parsePortions("abc"))
        assertNull(SavedMealText.parsePortions("0,004"))
        assertEquals(1.33, SavedMealText.parsePortions("1,333"))
        assertEquals(20.0, SavedMealText.parsePortions("20"))
    }

    @Test
    fun `the preview multiplies the stored sums and keeps an unknown macro unknown`() {
        val m = meals[2]
        val n = SavedMealText.mealPreview(m, 2.0)
        assertEquals(1080.0, n.kcal)
        assertNull(n.protein)
        assertEquals(60.0, n.fat)
    }

    @Test
    fun `the filter ignores case and accents and also reads item names`() {
        assertEquals(listOf(8L), SavedMealText.filterMeals(meals, "creme brulee").map { it.id })
        assertEquals(listOf(8L), SavedMealText.filterMeals(meals, "CRÈME").map { it.id })
        assertTrue(SavedMealText.filterMeals(meals, "banaan").any { it.id == 1L })
        assertEquals(meals.size, SavedMealText.filterMeals(meals, "  ").size)
    }

    @Test
    fun `Zoeken lists meals from 2 characters and at most 5`() {
        assertTrue(SavedMealText.searchMeals(meals, "g").isEmpty())
        val many = (1L..9L).map { meal(it, "Soep $it", "x") }
        assertEquals(5, SavedMealText.searchMeals(many, "soep").size)
        assertEquals(listOf(3L), SavedMealText.searchMeals(many, "soep 3").map { it.id })
    }

    @Test
    fun `the filter box shows with more than 8 meals only`() {
        val nine = meals.take(9)
        val eight = meals.take(8)
        assertTrue(SavedMealText.listView(nine, nine.map { it.id }, "").filterShown)
        assertFalse(SavedMealText.listView(eight, eight.map { it.id }, "").filterShown)
        val none = SavedMealText.listView(nine, nine.map { it.id }, "zzzz")
        assertTrue(none.noMatch)
        assertTrue(none.rows.isEmpty())
        // 8 meals: the typed filter is not applied (the box is not there)
        assertEquals(8, SavedMealText.listView(eight, eight.map { it.id }, "zzzz").rows.size)
    }

    @Test
    fun `the list keeps its order and a new meal comes at the end`() {
        val order = listOf(3L, 1L, 2L)
        val now = listOf(meal(9, "Nieuw", "x"), meal(1, "a", "x"), meal(2, "b", "x"), meal(3, "c", "x"))
        assertEquals(listOf(3L, 1L, 2L, 9L), SavedMealText.follow(order, now))
        assertEquals(listOf(3L, 2L), SavedMealText.follow(order, now.filter { it.id != 1L && it.id != 9L }))
        assertEquals(listOf(3L, 1L, 2L, 9L), SavedMealText.listView(now, order, "").rows.map { it.id })
    }

    @Test
    fun `the row line names the items and keeps a count of others together`() {
        val line = SavedMealText.rowLine(meals[3], Lang.NL)
        assertTrue(line.startsWith("${meals[3].kcal.toInt()}"), line)
        assertTrue(line.contains("Pasta"), line)
        val many = meal(1, "Veel", "A", "B", "C", "D", "E")
        val text = SavedMealText.rowLine(many, Lang.NL)
        assertTrue(text.contains("en 2${Char(0xA0)}andere"), text)
        // one item named like the meal: kcal only
        val same = SavedMeal(2, "Soep", 100.0, items = listOf(SavedMealItem(1, FoodSource.ESTIMATE, "soep", kcal = 100.0)))
        assertFalse(SavedMealText.rowLine(same, Lang.NL).contains("soep"))
    }

    @Test
    fun `only a 404 with the code SAVED_MEAL_NOT_FOUND is a gone meal`() {
        assertEquals(MealIssue.Gone, SavedMealText.logIssue(http(404, "SAVED_MEAL_NOT_FOUND")))
        assertIs<MealIssue.General>(SavedMealText.logIssue(http(404, null)))
        assertIs<MealIssue.General>(SavedMealText.logIssue(http(404, "NOT_FOUND")))
        assertEquals(MealIssue.TooMuch, SavedMealText.logIssue(http(400, "INVALID_NUTRITION")))
        assertEquals(MealIssue.Gone, SavedMealText.changeIssue(http(404, "SAVED_MEAL_NOT_FOUND"), "x"))
        assertIs<MealIssue.General>(SavedMealText.changeIssue(http(404, null), "x"))
        assertEquals(MealIssue.Stale, SavedMealText.changeIssue(http(400, "INVALID_PARAMETER"), "x"))
        assertEquals(MealIssue.NameLine("error.SAVED_MEAL_NAME_TAKEN"), SavedMealText.changeIssue(http(409, "SAVED_MEAL_NAME_TAKEN"), "x"))
    }

    // ---- the change page ----

    private val counted = SavedMealItem(
        7, FoodSource.ESTIMATE, "Banaan", amount = 15.0, unit = FoodUnit.G, portion = FoodPortion("stuk", grams = 120.0), count = 0.125, kcal = 13.0,
    )
    private val plain = SavedMealItem(8, FoodSource.OFF, "Havermout", amount = 33.75, unit = FoodUnit.G, kcal = 100.0)
    private val quick = SavedMealItem(9, FoodSource.QUICK, "Koffie", kcal = 20.0)

    @Test
    fun `an untouched size is the stored one even when its text is rounded`() {
        val text = SavedMealText.sizeText(counted, Lang.NL)
        assertEquals("0,13", text)
        val row = EditRow(counted, text, text)
        assertEquals(0.125, SavedMealText.rowSize(row))
        assertEquals(0.5, SavedMealText.rowSize(row.copy(text = "0,5")))
        assertEquals(ItemKind.COUNT, SavedMealText.itemKind(counted))
        assertEquals(ItemKind.AMOUNT, SavedMealText.itemKind(plain))
        assertEquals(ItemKind.QUICK, SavedMealText.itemKind(quick))
    }

    @Test
    fun `a PUT item with an untouched text has neither amount nor count in the body`() {
        val rows = listOf(EditRow(counted, "0,13", "0,13"), EditRow(plain, "40", "33,75"), EditRow(quick, "", ""))
        val put = SavedMealText.putItems(rows)
        assertEquals(listOf(SavedMealItemPut(7), SavedMealItemPut(8, amount = 40.0), SavedMealItemPut(9)), put)
        val body = ApiJson.encodeToString(SavedMealPutInput.serializer(), SavedMealPutInput("Naam", put))
        assertEquals("""{"name":"Naam","items":[{"id":7},{"id":8,"amount":40.0},{"id":9}]}""", body)
    }

    @Test
    fun `a changed count goes as count and a text that parses to the stored size sends none`() {
        val changed = SavedMealText.putItems(listOf(EditRow(counted, "2", "0,13")))
        assertEquals(listOf(SavedMealItemPut(7, count = 2.0)), changed)
        val same = SavedMealText.putItems(listOf(EditRow(plain, "33,75", "33,8")))
        assertEquals(listOf(SavedMealItemPut(8)), same)
    }

    @Test
    fun `a typed size is checked and a bad one has no size`() {
        assertNull(SavedMealText.rowSize(EditRow(plain, "0", "33,75")))
        assertNull(SavedMealText.rowSize(EditRow(plain, "3001", "33,75")))
        assertNull(SavedMealText.rowSize(EditRow(plain, "abc", "33,75")))
        assertEquals(250.0, SavedMealText.rowSize(EditRow(plain, "250", "33,75")))
    }

    @Test
    fun `the live line scales an item and its total sums the rows as they read now`() {
        val scaled = SavedMealText.rowItem(EditRow(plain, "67,5", "33,75"))
        assertEquals(200.0, scaled.kcal)
        assertEquals(67.5, scaled.amount)
        val untouched = SavedMealText.rowItem(EditRow(plain, "33,75", "33,75"))
        assertEquals(plain, untouched)
        assertEquals(120.0, SavedMealText.itemsSum(listOf(quick, plain)).kcal)
    }

    @Test
    fun `after a remove focus goes to the next item else the previous one`() {
        assertEquals(2L, SavedMealText.focusAfterRemove(listOf(1, 2, 3), 1))
        assertEquals(3L, SavedMealText.focusAfterRemove(listOf(1, 2, 3), 2))
        assertEquals(2L, SavedMealText.focusAfterRemove(listOf(1, 2, 3), 3))
        assertNull(SavedMealText.focusAfterRemove(listOf(1), 1))
    }

    @Test
    fun `the portions word is singular for one and plural for the rest`() {
        assertEquals("portie", SavedMealText.servingsWord(1.0, Lang.NL))
        assertEquals("porties", SavedMealText.servingsWord(1.5, Lang.NL))
        assertEquals("porties", SavedMealText.servingsWord(0.5, Lang.NL))
        assertEquals("serving", SavedMealText.servingsWord(1.0, Lang.EN))
        assertEquals("servings", SavedMealText.servingsWord(2.0, Lang.EN))
    }

    @Test
    fun `a tick row speaks the name the amount and the kcal and a quick entry has no amount`() {
        val day = ApiJson.decodeFromString(dev.opencoach.mobile.api.FoodDay.serializer(), Fixtures.savedMealsDay)
        val oats = SavedMealText.tickLine(day.entries.single { it.id == 31L }, Lang.NL)
        assertEquals("Havermout", oats.name)
        assertEquals("60 g", oats.amount?.replace(FoodText.NBSP, ' '))
        assertEquals("Havermout, 60 g, 225 kcal", oats.spoken.replace(FoodText.NBSP, ' '))
        val coffee = SavedMealText.tickLine(day.entries.single { it.id == 33L }, Lang.NL)
        assertNull(coffee.amount)
        assertEquals("Koffie met melk, 82 kcal", coffee.spoken.replace(FoodText.NBSP, ' '))
    }

    @Test
    fun `the parts of a line joined are the line and each part holds one number`() {
        val m = meals[0]
        val parts = SavedMealText.previewParts(m, 1.0, Lang.NL)
        assertTrue(parts.size >= 2, "$parts")
        assertEquals(SavedMealText.previewLine(m, 1.0, Lang.NL), dev.opencoach.mobile.text.FixedMealItems.joined(parts))
        assertTrue(parts.first().contains("kcal"), parts.first())
        val item = SavedMealText.itemParts(m.items[0], Lang.NL)
        assertEquals(SavedMealText.itemLine(m.items[0], Lang.NL), dev.opencoach.mobile.text.FixedMealItems.joined(item))
        val total = SavedMealText.itemsTotalParts(m.items, Lang.NL)
        assertEquals(SavedMealText.itemsTotalLine(m.items, Lang.NL), FoodText.w(Lang.NL, "food.fixedItems.total", "preview" to dev.opencoach.mobile.text.FixedMealItems.joined(total)))
    }

    @Test
    fun `the parts of a save total are empty with no tick`() {
        val day = ApiJson.decodeFromString(dev.opencoach.mobile.api.FoodDay.serializer(), Fixtures.savedMealsDay)
        val rows = day.entries.map { dev.opencoach.mobile.text.TickRow(it, false) }
        assertEquals(emptyList(), SavedMealText.saveTotalParts(rows, Lang.NL))
        val ticked = rows.map { it.copy(ticked = true) }
        val parts = SavedMealText.saveTotalParts(ticked, Lang.NL)
        assertTrue(parts.first().contains("kcal"), "$parts")
        assertEquals(SavedMealText.saveTotalLine(ticked, Lang.NL), FoodText.w(Lang.NL, "food.fixedItems.total", "preview" to dev.opencoach.mobile.text.FixedMealItems.joined(parts)))
    }
}
