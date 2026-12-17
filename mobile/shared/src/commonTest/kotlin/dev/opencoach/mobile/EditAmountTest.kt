package dev.opencoach.mobile

import dev.opencoach.mobile.api.FoodDay
import dev.opencoach.mobile.api.FoodSource
import dev.opencoach.mobile.state.EditForm
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals

/** F36 D97 ruling: an amount shows with at most 2 decimals and an untouched text sends the stored number. */
@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class EditAmountTest {
    private val strict = Json { ignoreUnknownKeys = false }
    private val milk get() = strict.decodeFromString(FoodDay.serializer(), Fixtures.adr41FoodDayPartial).entries.first { it.source == FoodSource.OFF }

    @Test
    fun `an untouched amount of 33 75 g shows as 33 75 and is sent as 33 75`() = runTest {
        val backend = FoodBackend()
        val form = EditForm(foodEnv(backend.server), milk.copy(amount = 33.75), onSaved = {}, onDeleted = { _, _ -> })
        assertEquals("33,75", form.fields.amount.value)
        form.touched()
        form.save {}
        advanceUntilIdle()
        assertEquals(33.75, backend.server.seen.single { it.method == "PATCH" }.obj().num("amount"))
    }

    @Test
    fun `an untouched amount with three decimals shows rounded and is sent as stored`() = runTest {
        val backend = FoodBackend()
        val form = EditForm(foodEnv(backend.server), milk.copy(amount = 33.756), onSaved = {}, onDeleted = { _, _ -> })
        assertEquals("33,76", form.fields.amount.value)
        form.touched()
        form.save {}
        advanceUntilIdle()
        assertEquals(33.756, backend.server.seen.single { it.method == "PATCH" }.obj().num("amount"))
    }

    @Test
    fun `a typed amount is sent as typed`() = runTest {
        val backend = FoodBackend()
        val form = EditForm(foodEnv(backend.server), milk.copy(amount = 33.75), onSaved = {}, onDeleted = { _, _ -> })
        form.fields.amount.value = "40"
        form.touched()
        form.save {}
        advanceUntilIdle()
        assertEquals(40.0, backend.server.seen.single { it.method == "PATCH" }.obj().num("amount"))
    }
}
