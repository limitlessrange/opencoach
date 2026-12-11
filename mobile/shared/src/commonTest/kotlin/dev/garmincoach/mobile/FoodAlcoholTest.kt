package dev.garmincoach.mobile

import dev.garmincoach.mobile.api.EstimateItem
import dev.garmincoach.mobile.api.FoodEntry
import dev.garmincoach.mobile.api.FoodSource
import dev.garmincoach.mobile.api.FoodTotals
import dev.garmincoach.mobile.api.FoodUnit
import dev.garmincoach.mobile.api.IntakeSource
import dev.garmincoach.mobile.api.MealSlot
import dev.garmincoach.mobile.api.Per100
import dev.garmincoach.mobile.i18n.Lang
import dev.garmincoach.mobile.state.EditForm
import dev.garmincoach.mobile.state.NutritionFields
import dev.garmincoach.mobile.text.FoodField
import dev.garmincoach.mobile.text.FoodText
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** ADR 0022 F27 (B15): alcohol is its own nutrient; it shows only above 0 and the editors send the five values together. */
@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class FoodAlcoholTest {
    private val nb = FoodText.NBSP
    private val nl = Lang.NL
    private val en = Lang.EN

    private fun pils(id: Long = 1, alcohol: Double? = 19.7, slot: MealSlot = MealSlot.DINNER) =
        FoodEntry(id = id, slot = slot, source = FoodSource.ESTIMATE, name = "Pils", amount = 500.0, unit = FoodUnit.ML, kcal = 215.0, proteinG = 2.5, carbsG = 18.0, fatG = 0.0, alcoholG = alcohol)

    private fun day(vararg entries: FoodEntry, totals: FoodTotals = FoodTotals(215.0, 2.5, 18.0, 0.0, 19.7), source: IntakeSource = IntakeSource.GARMINCOACH) =
        foodDay().copy(entries = entries.toList(), plannedMeals = emptyList(), totals = totals, intakeSource = source, target = null)

    @Test
    fun `the amount preview shows alcohol only above 0`() {
        assertEquals("215${nb}kcal · eiwit 3${nb}g · koolhydraten 18${nb}g · vet 0${nb}g · alcohol 19,7${nb}g", FoodText.preview(215.0, 3.0, 18.0, 0.0, nl, 19.7))
        assertEquals("215${nb}kcal · protein 3${nb}g · carbs 18${nb}g · fat 0${nb}g · alcohol 19.7${nb}g", FoodText.preview(215.0, 3.0, 18.0, 0.0, en, 19.7))
        assertEquals("215${nb}kcal · eiwit 3${nb}g · koolhydraten 18${nb}g · vet 0${nb}g", FoodText.preview(215.0, 3.0, 18.0, 0.0, nl, 0.0))
        assertEquals("215${nb}kcal · eiwit 3${nb}g · koolhydraten 18${nb}g · vet 0${nb}g", FoodText.preview(215.0, 3.0, 18.0, 0.0, nl, null))
    }

    @Test
    fun `the slot footnote shows alcohol only above 0`() {
        val withAlcohol = FoodText.slotGroups(day(pils())).single { it.slot == MealSlot.DINNER }
        assertEquals("Eiwit 3${nb}g · koolhydraten 18${nb}g · vet 0${nb}g · alcohol 19,7${nb}g", FoodText.slotMacroLine(withAlcohol, nl))
        val none = FoodText.slotGroups(day(pils(alcohol = null))).single { it.slot == MealSlot.DINNER }
        assertEquals("Eiwit 3${nb}g · koolhydraten 18${nb}g · vet 0${nb}g", FoodText.slotMacroLine(none, nl))
        val zero = FoodText.slotGroups(day(pils(alcohol = 0.0))).single { it.slot == MealSlot.DINNER }
        assertEquals("Eiwit 3${nb}g · koolhydraten 18${nb}g · vet 0${nb}g", FoodText.slotMacroLine(zero, nl))
    }

    @Test
    fun `the day line shows alcohol only above 0 and never for a Garmin day`() {
        assertEquals("Eiwit 3${nb}g · koolhydraten 18${nb}g · vet 0${nb}g · alcohol 19,7${nb}g", FoodText.macroLine(day(pils()), nl))
        assertEquals("Eiwit 3${nb}g · koolhydraten 18${nb}g · vet 0${nb}g", FoodText.macroLine(day(pils(), totals = FoodTotals(215.0, 2.5, 18.0, 0.0, null)), nl))
        assertEquals("Eiwit 3${nb}g · koolhydraten 18${nb}g · vet 0${nb}g", FoodText.macroLine(day(pils(), totals = FoodTotals(215.0, 2.5, 18.0, 0.0, 0.0)), nl))
    }

    @Test
    fun `alcohol is never an unknown macro`() {
        assertTrue(FoodText.missingMacros(pils(alcohol = null), nl).isEmpty())
        assertNull(FoodText.unknownMacrosLine(day(pils(alcohol = null)), nl))
    }

    @Test
    fun `an estimate row names its alcohol above 0`() {
        val item = EstimateItem(name = "Pils", amount = 500.0, unit = FoodUnit.ML, kcal = 215.0, proteinG = 2.5, alcoholG = 19.7)
        assertEquals("500${nb}ml · eiwit 3${nb}g · alcohol 19,7${nb}g", FoodText.estimateItemLine(item, nl))
        assertEquals("500${nb}ml · eiwit 3${nb}g", FoodText.estimateItemLine(item.copy(alcoholG = null), nl))
    }

    @Test
    fun `the alcohol field shows only for an item that has alcohol`() {
        assertTrue(NutritionFields.of("Pils", 500.0, FoodUnit.ML, 215.0, 2.5, 18.0, 0.0, nl, 19.7).alcoholShown)
        assertFalse(NutritionFields.of("Pils", 500.0, FoodUnit.ML, 215.0, 2.5, 18.0, 0.0, nl, null).alcoholShown)
        assertFalse(NutritionFields.of("Pils", 500.0, FoodUnit.ML, 215.0, 2.5, 18.0, 0.0, nl, 0.0).alcoholShown)
        assertFalse(NutritionFields().alcoholShown)
    }

    @Test
    fun `a pils with its alcohol balances and without it the macros do not`() {
        assertEquals(emptySet(), FoodText.validate("Pils", 500.0, FoodUnit.ML, 215.0, 2.5, 18.0, 0.0, 19.7))
        assertEquals(setOf(FoodField.MACROS), FoodText.validate("Pils", 500.0, FoodUnit.ML, 215.0, 2.5, 18.0, 0.0, null))
    }

    @Test
    fun `negative alcohol and more alcohol energy than kcal are refused with the alcohol field`() {
        assertEquals(setOf(FoodField.ALCOHOL), FoodText.validate("Pils", 500.0, FoodUnit.ML, 215.0, null, null, null, -1.0))
        assertEquals(setOf(FoodField.ALCOHOL), FoodText.validate("Pils", 500.0, FoodUnit.ML, 100.0, null, null, null, 30.0))
        assertEquals("error.INVALID_NUTRITION.alcohol", FoodText.fieldErrorKey(FoodField.ALCOHOL, FoodUnit.ML))
        assertEquals(FoodField.ALCOHOL, FoodText.fieldOf("alcohol"))
    }

    @Test
    fun `a kcal edit of a beer sends the five values together with its alcohol`() = runTest {
        val backend = FoodBackend()
        val form = EditForm(foodEnv(backend.server), pils(id = 24), onSaved = {}, onDeleted = { _, _ -> })
        assertTrue(form.fields.alcoholShown)
        assertEquals("19,7", form.fields.alcohol.value)
        form.fields.kcal.value = "220"
        form.fields.alcohol.value = "20"
        form.save {}
        advanceUntilIdle()
        val body = backend.server.seen.single { it.method == "PATCH" }.obj()
        assertEquals(220.0, body.num("kcal"))
        assertEquals(2.5, body.num("proteinG"))
        assertEquals(18.0, body.num("carbsG"))
        assertEquals(0.0, body.num("fatG"))
        assertEquals(20.0, body.num("alcoholG"))
    }

    @Test
    fun `a product per 100 with alcohol scales to the typed amount`() {
        val n = FoodText.productNutrition(Per100(43.0, 0.5, 3.6, 0.0, 3.9), 300.0, FoodUnit.ML, null)
        assertEquals(11.7, n.alcohol?.let { kotlin.math.round(it * 10) / 10 })
        assertEquals("43${nb}kcal", FoodText.kcalText(43.0, nl))
    }
}
