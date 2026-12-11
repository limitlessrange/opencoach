package dev.garmincoach.mobile

import dev.garmincoach.mobile.api.FoodEntry
import dev.garmincoach.mobile.api.FoodSource
import dev.garmincoach.mobile.api.FoodUnit
import dev.garmincoach.mobile.api.MealSlot
import dev.garmincoach.mobile.i18n.Lang
import dev.garmincoach.mobile.text.FoodText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

/** ADR 0022 F19 (docs/design/v4/food-macros.md): macros per meal, the notes of items without macros, the named unknown-macros line. */
class FoodMacrosTest {
    private val nb = FoodText.NBSP
    private val nl = Lang.NL
    private val en = Lang.EN

    private fun entry(
        id: Long, name: String? = "Item $id", slot: MealSlot = MealSlot.BREAKFAST, protein: Double? = null, carbs: Double? = null, fat: Double? = null,
        source: FoodSource = FoodSource.ESTIMATE, brand: String? = null, kcal: Double? = 100.0,
    ) = FoodEntry(id = id, slot = slot, source = source, name = name, brand = brand, kcal = kcal, proteinG = protein, carbsG = carbs, fatG = fat)

    private fun day(vararg entries: FoodEntry) = foodDay().copy(entries = entries.toList(), plannedMeals = emptyList())
    private fun slot(d: dev.garmincoach.mobile.api.FoodDay, s: MealSlot = MealSlot.BREAKFAST) = FoodText.slotGroups(d).single { it.slot == s }

    // ---- the slot line ----

    @Test
    fun `the slot line of the food day fixture sums the counted entries of each slot`() {
        val groups = FoodText.slotGroups(foodDay()).associateBy { it.slot }
        assertEquals("Eiwit 16${nb}g · koolhydraten 72${nb}g · vet 7${nb}g", FoodText.slotMacroLine(groups.getValue(MealSlot.BREAKFAST), nl))
        assertEquals("Eiwit 24${nb}g · koolhydraten 52${nb}g · vet 21${nb}g", FoodText.slotMacroLine(groups.getValue(MealSlot.LUNCH), nl))
        assertEquals("Protein 24${nb}g · carbs 25${nb}g · fat 21${nb}g", FoodText.slotMacroLine(groups.getValue(MealSlot.SNACK), en))
    }

    @Test
    fun `the slot sum is rounded once and never from the rounded rows`() {
        val d = day(entry(1, protein = 0.4), entry(2, protein = 0.4), entry(3, protein = 0.4, carbs = 2.5), entry(4, protein = 0.0))
        assertEquals("Eiwit 1${nb}g · koolhydraten 3${nb}g", FoodText.slotMacroLine(slot(d), nl))
    }

    @Test
    fun `a known zero shows as 0 g and an unknown part is left out`() {
        val zero = day(entry(1, protein = 0.0, carbs = 4.0, fat = null))
        assertEquals("Eiwit 0${nb}g · koolhydraten 4${nb}g", FoodText.slotMacroLine(slot(zero), nl))
        val fatOnly = day(entry(1, fat = 3.0), entry(2))
        assertEquals("Vet 3${nb}g", FoodText.slotMacroLine(slot(fatOnly), nl))
    }

    @Test
    fun `an entry that knows no macro adds nothing and a slot where none is known has no line`() {
        val d = day(entry(1, protein = 5.0), entry(2), entry(3, slot = MealSlot.LUNCH))
        assertEquals("Eiwit 5${nb}g", FoodText.slotMacroLine(slot(d), nl))
        assertNull(FoodText.slotMacroLine(slot(d, MealSlot.LUNCH), nl))
    }

    @Test
    fun `a slot with only a planned meal has no macro line`() {
        val planned = foodDay().plannedMeals.single { it.slot == MealSlot.DINNER }
        val g = FoodText.slotGroups(foodDay()).single { it.slot == MealSlot.DINNER }
        assertEquals(listOf(planned.recipeName), g.planned.map { it.recipeName })
        assertNull(FoodText.slotMacroLine(g, nl))
        assertNull(FoodText.slotMacroSpoken(g, nl))
    }

    @Test
    fun `the AX lines are one part each and start with a capital and the spoken form reads commas`() {
        val g = slot(day(entry(1, protein = 18.0, carbs = 62.0, fat = 9.0)))
        assertEquals(listOf("Eiwit 18${nb}g", "Koolhydraten 62${nb}g", "Vet 9${nb}g"), FoodText.slotMacroLines(g, nl))
        assertEquals("Eiwit 18 g, koolhydraten 62 g, vet 9 g", FoodText.slotMacroSpoken(g, nl))
        assertEquals("Protein 18 g, carbs 62 g, fat 9 g", FoodText.slotMacroSpoken(g, en))
    }

    @Test
    fun `hidden and invalid Garmin items do not count in a slot`() {
        val g = FoodText.slotGroups(foodDay(Fixtures.foodGarmin)).first { gr -> gr.entries.any { it.proteinG != null } }
        val line = assertNotNull(FoodText.slotMacroLine(g, nl))
        val withHidden = g.copy(entries = g.entries + g.entries.first().copy(id = 999, hidden = true, proteinG = 500.0) + g.entries.first().copy(id = 998, invalid = true, proteinG = 500.0))
        assertEquals(line, FoodText.slotMacroLine(withHidden, nl))
    }

    // ---- the notes of line 2 ----

    @Test
    fun `an entry without any macro says calories only and one without some says which`() {
        assertEquals("alleen calorieën", FoodText.entryRow(entry(1, source = FoodSource.QUICK, name = null), nl, marker = true).note)
        assertEquals("calories only", FoodText.entryRow(entry(1, source = FoodSource.QUICK, name = null), en, marker = true).note)
        assertEquals("schatting · vet onbekend", FoodText.entryRow(entry(2, protein = 1.0, carbs = 2.0), nl, marker = true).note)
        assertEquals("schatting · koolhydraten en vet onbekend", FoodText.entryRow(entry(3, protein = 1.0), nl, marker = true).note)
        assertEquals("estimate · carbs and fat unknown", FoodText.entryRow(entry(3, protein = 1.0), en, marker = true).note)
        assertEquals("Huismerk · eiwit onbekend", FoodText.entryRow(entry(4, source = FoodSource.OFF, brand = "Huismerk", carbs = 1.0, fat = 1.0), nl, marker = true).note)
        assertEquals("schatting · alleen calorieën", FoodText.entryRow(entry(5), nl, marker = true).note)
    }

    @Test
    fun `an entry that knows all macros has no marker and a row asked without marker has none`() {
        assertEquals("schatting", FoodText.entryRow(entry(1, protein = 1.0, carbs = 1.0, fat = 1.0), nl, marker = true).note)
        assertEquals("schatting", FoodText.entryRow(entry(2), nl).note)
        assertEquals("schatting", FoodText.entryRow(entry(2), nl, marker = false).note)
    }

    @Test
    fun `hidden and invalid Garmin items get no marker`() {
        val g = entry(1, source = FoodSource.GARMIN, name = "Appel")
        assertEquals("uit Garmin Connect · alleen calorieën", FoodText.entryRow(g, nl, marker = true).note)
        assertEquals("uit Garmin Connect", FoodText.entryRow(g.copy(hidden = true), nl, marker = true).note)
        assertEquals("Dit onderdeel klopt niet en telt niet mee.", FoodText.entryRow(g.copy(invalid = true), nl, marker = true).note)
    }

    @Test
    fun `the spoken row reads the marker after the note with a comma`() {
        val banaan = entry(23, name = "Banaan", protein = 1.3, carbs = 27.0, kcal = 105.0)
        assertEquals("Banaan, 1 portie, 105 kcal, schatting, vet onbekend. Aanpassen", FoodText.entryRow(banaan, nl, marker = true).spoken)
        val quick = entry(29, name = null, source = FoodSource.QUICK)
        assertEquals("Snel ingevoerd, 100 kcal, alleen calorieën. Aanpassen", FoodText.entryRow(quick, nl, marker = true).spoken)
    }

    // ---- the named unknown-macros line ----

    @Test
    fun `no line when every counted entry knows all macros`() {
        assertNull(FoodText.unknownMacrosLine(day(entry(1, protein = 1.0, carbs = 1.0, fat = 1.0)), nl))
    }

    @Test
    fun `one item missing only fat is named with the one form`() {
        val d = day(entry(1, name = "Banaan", protein = 1.0, carbs = 2.0))
        assertEquals("Van Banaan kennen we vet niet, dus je totalen kunnen hoger zijn.", FoodText.unknownMacrosLine(d, nl))
        assertEquals("We don't know the fat of Banaan, so your totals may be higher.", FoodText.unknownMacrosLine(d, en))
    }

    @Test
    fun `one item missing several macros joins them with en or and`() {
        val d = day(entry(1, name = "Energiebol", protein = 1.0))
        assertEquals("Van Energiebol kennen we koolhydraten en vet niet, dus je totalen kunnen hoger zijn.", FoodText.unknownMacrosLine(d, nl))
        assertEquals("We don't know the carbs and fat of Energiebol, so your totals may be higher.", FoodText.unknownMacrosLine(d, en))
    }

    @Test
    fun `a nameless quick entry is named Snel ingevoerd`() {
        val d = day(entry(1, name = null, source = FoodSource.QUICK))
        assertEquals("Van Snel ingevoerd kennen we eiwit, koolhydraten en vet niet, dus je totalen kunnen hoger zijn.", FoodText.unknownMacrosLine(d, nl))
    }

    @Test
    fun `two items are joined with en and their different macros with of`() {
        val d = day(entry(1, name = "Snel ingevoerd", protein = 1.0, carbs = 1.0), entry(2, name = "Energiebol", carbs = 1.0, fat = 1.0))
        assertEquals("Van Snel ingevoerd en Energiebol kennen we eiwit of vet niet, dus je totalen kunnen hoger zijn.", FoodText.unknownMacrosLine(d, nl))
        assertEquals("We don't know the protein or fat of Snel ingevoerd and Energiebol, so your totals may be higher.", FoodText.unknownMacrosLine(d, en))
    }

    @Test
    fun `three macros of several items read eiwit comma koolhydraten of vet`() {
        val d = day(entry(1, name = "A", carbs = 1.0, fat = 1.0), entry(2, name = "B", protein = 1.0, fat = 1.0), entry(3, name = "C", protein = 1.0, carbs = 1.0))
        assertEquals("Van A, B en C kennen we eiwit, koolhydraten of vet niet, dus je totalen kunnen hoger zijn.", FoodText.unknownMacrosLine(d, nl))
        assertEquals("We don't know the protein, carbs or fat of A, B and C, so your totals may be higher.", FoodText.unknownMacrosLine(d, en))
    }

    @Test
    fun `four or more items name the first three and count the rest`() {
        val four = day(entry(1, name = "A"), entry(2, name = "B", slot = MealSlot.LUNCH), entry(3, name = "C"), entry(4, name = "D", slot = MealSlot.SNACK))
        // page order: slot order (Ontbijt, Lunch, Avondeten, Tussendoor), then row order
        assertEquals("Van A, C, B en 1 andere kennen we eiwit, koolhydraten of vet niet, dus je totalen kunnen hoger zijn.", FoodText.unknownMacrosLine(four, nl))
        assertEquals("We don't know the protein, carbs or fat of A, C, B and 1 more, so your totals may be higher.", FoodText.unknownMacrosLine(four, en))
        val five = day(entry(1, name = "A"), entry(2, name = "B"), entry(3, name = "C"), entry(4, name = "D"), entry(5, name = "E"))
        assertEquals("Van A, B, C en 2 andere kennen we eiwit, koolhydraten of vet niet, dus je totalen kunnen hoger zijn.", FoodText.unknownMacrosLine(five, nl))
    }

    @Test
    fun `a repeated name is named once`() {
        val d = day(entry(1, name = "Energiebol"), entry(2, name = "Energiebol"))
        assertEquals("Van Energiebol kennen we eiwit, koolhydraten en vet niet, dus je totalen kunnen hoger zijn.", FoodText.unknownMacrosLine(d, nl))
        val kaas = day(entry(1, name = "Kaas", protein = 1.0, carbs = 1.0), entry(2, name = "Kaas", protein = 2.0, carbs = 2.0))
        assertEquals("Van Kaas kennen we vet niet, dus je totalen kunnen hoger zijn.", FoodText.unknownMacrosLine(kaas, nl))
        assertEquals("We don't know the fat of Kaas, so your totals may be higher.", FoodText.unknownMacrosLine(kaas, en))
        val mixed = day(entry(1, name = "Kaas", protein = 1.0, carbs = 1.0), entry(2, name = "Kaas", carbs = 2.0, fat = 1.0))
        assertEquals("Van Kaas kennen we eiwit en vet niet, dus je totalen kunnen hoger zijn.", FoodText.unknownMacrosLine(mixed, nl))
    }

    @Test
    fun `the food day fixture names its quick entry`() {
        assertEquals("Van Snel ingevoerd kennen we eiwit, koolhydraten en vet niet, dus je totalen kunnen hoger zijn.", FoodText.unknownMacrosLine(foodDay(), nl))
    }

    // ---- the recipe editor preview ----

    @Test
    fun `the recipe preview scales the saved nutrition by the servings`() {
        val pompoen = foodDay().entries.single { it.id == 26L }
        assertEquals("205${nb}kcal · eiwit 7${nb}g · koolhydraten 24${nb}g · vet 8${nb}g", FoodText.recipePreview(pompoen, 1.0, nl))
        assertEquals("410${nb}kcal · eiwit 14${nb}g · koolhydraten 48${nb}g · vet 16${nb}g", FoodText.recipePreview(pompoen, 2.0, nl))
        assertEquals("308${nb}kcal · protein 11${nb}g · carbs 36${nb}g · fat 12${nb}g", FoodText.recipePreview(pompoen, 1.5, en))
        // saved with 2 servings: the entry holds the nutrition of both, one serving is half
        val twoSaved = pompoen.copy(amount = 2.0, unit = FoodUnit.SERVING, kcal = 410.0, proteinG = 14.0, carbsG = 48.0, fatG = 16.0)
        assertEquals("205${nb}kcal · eiwit 7${nb}g · koolhydraten 24${nb}g · vet 8${nb}g", FoodText.recipePreview(twoSaved, 1.0, nl))
    }

    @Test
    fun `a recipe without macros shows kcal only and without kcal or servings no line`() {
        val soup = foodDay().entries.single { it.id == 26L }.copy(proteinG = null, carbsG = null, fatG = null)
        assertEquals("410${nb}kcal", FoodText.recipePreview(soup, 2.0, nl))
        assertNull(FoodText.recipePreview(soup.copy(kcal = null), 2.0, nl))
        assertNull(FoodText.recipePreview(soup, null, nl))
        assertNull(FoodText.recipePreview(soup, 0.0, nl))
    }

    // ---- the day line parts ----

    @Test
    fun `the day macro parts feed both the one line and the AX lines`() {
        val parts = FoodText.dayMacroParts(foodDay(), nl)
        assertEquals(listOf("eiwit 96 van 144${nb}g", "koolhydraten 150${nb}g", "vet 48${nb}g"), parts)
        assertEquals(FoodText.macroLine(foodDay(), nl), "Eiwit 96 van 144${nb}g · koolhydraten 150${nb}g · vet 48${nb}g")
    }
}
