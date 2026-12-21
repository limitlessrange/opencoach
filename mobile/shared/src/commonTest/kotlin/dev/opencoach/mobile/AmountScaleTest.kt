package dev.opencoach.mobile

import dev.opencoach.mobile.api.EstimateItem
import dev.opencoach.mobile.api.FoodEntry
import dev.opencoach.mobile.api.FoodPortion
import dev.opencoach.mobile.api.FoodSource
import dev.opencoach.mobile.api.FoodUnit
import dev.opencoach.mobile.api.MealSlot
import dev.opencoach.mobile.i18n.Lang
import dev.opencoach.mobile.state.EditForm
import dev.opencoach.mobile.state.EstimateDraft
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import dev.opencoach.mobile.text.FoodField
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Issue 26: "als ik iets aanpas in grammen, rekent hij niet opnieuw". An estimated item, and an entry whose nutrition is typed by hand, scale kcal
 * and macros with a typed amount, from the opened (or last typed) values, so no edit compounds.
 */
@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class AmountScaleTest {
    private val nl = Lang.NL
    private val rice = EstimateItem(name = "Rijst", amount = 150.0, unit = FoodUnit.G, kcal = 195.0, proteinG = 4.0, carbsG = 42.0, fatG = 0.6)

    private fun EstimateDraft.nutrition() = listOf(fields.kcal.value, fields.protein.value, fields.carbs.value, fields.fat.value)

    @Test
    fun `a typed amount of an estimated item scales kcal and macros`() {
        val draft = EstimateDraft(0, rice, nl)
        draft.setAmount("300")
        assertEquals(listOf("390", "8", "84", "1,2"), draft.nutrition())
        assertEquals(390.0, draft.current().kcal)
        draft.setAmount("75")
        assertEquals(listOf("97,5", "2", "21", "0,3"), draft.nutrition(), "from the opened values, never from the last scaled text")
        draft.setAmount("150")
        assertEquals(listOf("195", "4", "42", "0,6"), draft.nutrition(), "back to the opened amount is the opened nutrition")
    }

    @Test
    fun `an amount that is not a number above 0 leaves the nutrition as it is`() {
        val draft = EstimateDraft(0, rice, nl)
        draft.setAmount("300")
        draft.setAmount("")
        assertEquals(listOf("390", "8", "84", "1,2"), draft.nutrition())
        draft.setAmount("0")
        assertEquals(listOf("390", "8", "84", "1,2"), draft.nutrition())
    }

    @Test
    fun `typed kcal is the new base that a later amount scales`() {
        val draft = EstimateDraft(0, rice, nl)
        draft.fields.kcal.value = "250"
        draft.typedNutrition()
        draft.setAmount("300")
        assertEquals(listOf("500", "8", "84", "1,2"), draft.nutrition())
    }

    @Test
    fun `a value that only shows rounded keeps its unrounded base when another field is typed`() {
        val draft = EstimateDraft(0, rice, nl)
        draft.setAmount("7")
        assertEquals("0", draft.fields.fat.value, "0.028 g shows as 0")
        draft.fields.kcal.value = "10"
        draft.typedNutrition()
        draft.setAmount("150")
        assertEquals(listOf("214,3", "4", "42", "0,6"), draft.nutrition(), "the untouched macros come back as opened, the typed kcal scales")
    }

    @Test
    fun `the lines under the fields an amount rewrote are gone and a line of a field it left alone stays`() {
        val draft = EstimateDraft(0, rice.copy(fatG = null), nl)
        draft.errors.value = mapOf(FoodField.KCAL to "k", FoodField.MACROS to "m", FoodField.FAT to "f", FoodField.NAME to "n")
        draft.setAmount("300")
        assertEquals(mapOf(FoodField.FAT to "f", FoodField.NAME to "n"), draft.errors.value)
    }

    @Test
    fun `the entry editor clears the kcal line when the amount rewrites the kcal`() = runTest {
        val backend = FoodBackend()
        val form = EditForm(foodEnv(backend.server), estimated, onSaved = {}, onDeleted = { _, _ -> })
        form.fields.kcal.value = "5000"
        form.save {}
        advanceUntilIdle()
        assertTrue(FoodField.KCAL in form.fieldErrors.value, "the S1 check flagged the kcal")
        form.setAmount("200")
        assertFalse(FoodField.KCAL in form.fieldErrors.value)
        assertFalse(FoodField.MACROS in form.fieldErrors.value)
    }

    @Test
    fun `an unknown macro stays unknown and another unit scales nothing`() {
        val draft = EstimateDraft(0, rice.copy(fatG = null), nl)
        draft.setAmount("300")
        assertEquals("", draft.fields.fat.value)
        draft.fields.unit.value = FoodUnit.SERVING
        draft.setAmount("1")
        assertEquals("390", draft.fields.kcal.value, "grams do not convert to servings")
    }

    @Test
    fun `a counted item keeps following its count and not an amount`() {
        val eggs = EstimateItem(name = "Ei", amount = 100.0, unit = FoodUnit.G, kcal = 140.0, proteinG = 12.0, carbsG = 1.0, fatG = 10.0, portion = FoodPortion("stuk", grams = 50.0), count = 2.0)
        val draft = EstimateDraft(0, eggs, nl)
        draft.setAmount("500")
        assertEquals("140", draft.fields.kcal.value)
        draft.step(1)
        assertEquals("210", draft.fields.kcal.value)
    }

    private val estimated = FoodEntry(
        id = 7, date = "2026-12-01", slot = MealSlot.LUNCH, source = FoodSource.ESTIMATE, name = "Rijst",
        amount = 150.0, unit = FoodUnit.G, kcal = 195.0, proteinG = 4.0, carbsG = 42.0, fatG = 0.6,
    )

    @Test
    fun `the entry editor scales an estimated entry with its amount and sends the scaled nutrition`() = runTest {
        val backend = FoodBackend()
        val form = EditForm(foodEnv(backend.server), estimated, onSaved = {}, onDeleted = { _, _ -> })
        assertEquals(EditForm.Kind.FREE, form.kind)
        form.setAmount("200")
        assertEquals(listOf("260", "5,3", "56", "0,8"), listOf(form.fields.kcal.value, form.fields.protein.value, form.fields.carbs.value, form.fields.fat.value))
        form.save {}
        advanceUntilIdle()
        val patch = backend.server.seen.single { it.method == "PATCH" }.obj()
        assertEquals(200.0, patch.num("amount"))
        assertEquals(260.0, patch.num("kcal"))
        assertEquals(56.0, patch.num("carbsG"))
    }

    @Test
    fun `the entry editor scales typed kcal from the amount it was typed at`() = runTest {
        val backend = FoodBackend()
        val form = EditForm(foodEnv(backend.server), estimated, onSaved = {}, onDeleted = { _, _ -> })
        form.fields.kcal.value = "300"
        form.typedNutrition()
        form.setAmount("75")
        assertEquals("150", form.fields.kcal.value)
        assertEquals("21", form.fields.carbs.value)
    }

    @Test
    fun `a QUICK entry has no amount and nothing scales also after typed nutrition`() = runTest {
        val backend = FoodBackend()
        val quick = estimated.copy(source = FoodSource.QUICK, amount = 1.0, unit = FoodUnit.SERVING)
        val form = EditForm(foodEnv(backend.server), quick, onSaved = {}, onDeleted = { _, _ -> })
        form.setAmount("2")
        assertEquals("195", form.fields.kcal.value)
        form.typedNutrition()
        form.setAmount("3")
        assertEquals("195", form.fields.kcal.value)
    }
}
