package dev.opencoach.mobile

import dev.opencoach.mobile.api.ApiJson
import dev.opencoach.mobile.api.EstimateResponse
import dev.opencoach.mobile.api.FoodDay
import dev.opencoach.mobile.api.FoodProduct
import dev.opencoach.mobile.api.FoodProducts
import dev.opencoach.mobile.api.FoodRecent
import dev.opencoach.mobile.api.FoodRecipes
import dev.opencoach.mobile.api.FoodSource
import dev.opencoach.mobile.api.FoodUnit
import dev.opencoach.mobile.api.IntakeSource
import dev.opencoach.mobile.api.MealSlot
import dev.opencoach.mobile.api.TargetHistory
import dev.opencoach.mobile.api.TargetSource
import dev.opencoach.mobile.api.WeightGrip
import dev.opencoach.mobile.api.WeightGripState
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * ADR 0022 section 7: the contract example and the food fixtures decode strictly (an unknown key would fail), nullability
 * follows the rulings, and an unknown code decodes to UNKNOWN instead of failing the whole answer.
 */
class FoodDecodeTest {
    private val strict = Json { ignoreUnknownKeys = false }

    @Test
    fun `the ADR 0022 section 7 example decodes strictly`() {
        val day = strict.decodeFromString(FoodDay.serializer(), Fixtures.adr22FoodExample)
        assertEquals("2026-11-30", day.date)
        assertEquals(2250.0, day.target?.kcal)
        assertEquals(TargetSource.GARMIN, day.target?.source)
        assertEquals(IntakeSource.GARMINCOACH, day.intakeSource)
        assertEquals(820.0, day.remaining?.kcal)
        val entry = day.entries.single()
        assertEquals(FoodSource.OFF, entry.source)
        assertEquals(MealSlot.LUNCH, entry.slot)
        assertEquals(FoodUnit.G, entry.unit)
        assertEquals(7.2, entry.proteinG)
        assertEquals("8710400000000", entry.productCode)
        assertNull(entry.per100)
        assertEquals(40L, day.plannedMeals.single().plannedMealId)
        assertTrue(day.offAttribution)
    }

    @Test
    fun `every food fixture decodes strictly`() {
        listOf(Fixtures.foodDay, Fixtures.foodEmpty, Fixtures.foodGarmin, Fixtures.foodOver, Fixtures.foodPast, Fixtures.foodTargetNone, Fixtures.foodFloor, Fixtures.foodTargetAdaptive, Fixtures.foodTargetNoisy, Fixtures.foodTargetSparse, Fixtures.foodTargetGripUnknown)
            .forEach { strict.decodeFromString(FoodDay.serializer(), it) }
        listOf(Fixtures.foodHistory, Fixtures.foodHistoryAdaptive, Fixtures.foodHistoryNone).forEach { assertEquals(56, strict.decodeFromString(TargetHistory.serializer(), it).days.size) }
        assertEquals(8, strict.decodeFromString(FoodProducts.serializer(), Fixtures.foodProducts).products.size)
        strict.decodeFromString(FoodProduct.serializer(), Fixtures.foodBarcode)
        assertEquals(6, strict.decodeFromString(FoodRecent.serializer(), Fixtures.foodRecent).items.size)
        assertEquals(3, strict.decodeFromString(FoodRecipes.serializer(), Fixtures.foodRecipes).recipes.size)
        assertEquals(1, strict.decodeFromString(EstimateResponse.serializer(), Fixtures.foodEstimate).dropped)
    }

    @Test
    fun `null macros and a missing kcal are unknown and not zero`() {
        val day = ApiJson.decodeFromString(FoodDay.serializer(), Fixtures.foodDay)
        val quick = day.entries.single { it.source == FoodSource.QUICK }
        assertNull(quick.name)
        assertNull(quick.proteinG)
        assertEquals(100.0, quick.kcal)
        val noKcal = ApiJson.decodeFromString(FoodProduct.serializer(), Fixtures.foodBarcodeNokcal)
        assertNull(noKcal.per100.kcal)
        assertEquals(4.5, noKcal.per100.proteinG)
        assertNull(ApiJson.decodeFromString(FoodDay.serializer(), Fixtures.foodTargetNone).target)
    }

    @Test
    fun `the weight grip decodes with its state and an older server without it reads as no grip field`() {
        fun grip(json: String) = ApiJson.decodeFromString(FoodDay.serializer(), json).target?.weightGrip
        assertEquals(WeightGrip(WeightGripState.NOISY, 9), grip(Fixtures.foodTargetNoisy))
        assertEquals(WeightGrip(WeightGripState.SPARSE, 1), grip(Fixtures.foodTargetSparse))
        assertEquals(WeightGrip(WeightGripState.OK, 5), grip(Fixtures.foodTargetAdaptive))
        assertEquals(WeightGripState.UNKNOWN, grip(Fixtures.foodTargetGripUnknown)?.state)
        assertNull(grip(Fixtures.foodDay), "an older server sends no weightGrip")
    }

    @Test
    fun `the weight grip reason decodes and an absent or unknown word does not fail`() {
        fun grip(g: String) = ApiJson.decodeFromString(WeightGrip.serializer(), g)
        assertEquals("SHORT", grip("""{"state":"SPARSE","weighIns":6,"reason":"SHORT"}""").reason)
        assertNull(grip("""{"state":"SPARSE","weighIns":1,"reason":null}""").reason)
        assertNull(grip("""{"state":"NOISY","weighIns":9}""").reason, "absent on other states")
        assertEquals("LATER", grip("""{"state":"SPARSE","weighIns":1,"reason":"LATER"}""").reason)
    }

    @Test
    fun `an unknown code decodes to UNKNOWN and the answer still reads`() {
        val json = """{"date":"2026-12-01","intakeSource":"SOMETHING_NEW","target":{"kcal":2000,"source":"FUTURE"},
            "entries":[{"id":1,"slot":"ELEVENSES","source":"TELEPATHY","unit":"cups","amount":2,"kcal":10}],"extra":true}"""
        val day = ApiJson.decodeFromString(FoodDay.serializer(), json)
        assertEquals(IntakeSource.UNKNOWN, day.intakeSource)
        assertEquals(TargetSource.UNKNOWN, day.target?.source)
        val e = day.entries.single()
        assertEquals(MealSlot.UNKNOWN, e.slot)
        assertEquals(FoodSource.UNKNOWN, e.source)
        assertEquals(FoodUnit.UNKNOWN, e.unit)
    }

    @Test
    fun `every ADR 0041 fixture and the re-copied ADR 0033 food fixtures decode strictly`() {
        listOf(Fixtures.adr41FoodDayPartial, Fixtures.adr41FoodDayNoneKnown, Fixtures.foodDayMicrosFull, Fixtures.adr33FoodBodyTarget, Fixtures.adr33FoodTargetNeedsBody, Fixtures.adr33FoodTargetNeedsWeight)
            .forEach { strict.decodeFromString(FoodDay.serializer(), it) }
        assertEquals(3, strict.decodeFromString(EstimateResponse.serializer(), Fixtures.adr41EstimatePhoto).items.size)
        assertEquals(52L, strict.decodeFromString(dev.opencoach.mobile.api.FoodEntry.serializer(), Fixtures.adr41Entry).id)
        assertEquals(125.0, strict.decodeFromString(dev.opencoach.mobile.api.FoodEntryInput.serializer(), Fixtures.adr41EntryPostEstimate).amount)
    }

    @Test
    fun `the food unit goes out in lower case`() {
        assertEquals("\"serving\"", ApiJson.encodeToString(FoodUnit.serializer(), FoodUnit.SERVING))
        assertEquals("\"ml\"", ApiJson.encodeToString(FoodUnit.serializer(), FoodUnit.ML))
    }
}
