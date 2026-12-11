package dev.garmincoach.mobile

import dev.garmincoach.mobile.i18n.Lang
import dev.garmincoach.mobile.state.AddMethod
import dev.garmincoach.mobile.state.FoodAddStore
import dev.garmincoach.mobile.state.FoodEnv
import dev.garmincoach.mobile.state.FoodStore
import dev.garmincoach.mobile.state.SearchState
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

/** ADR 0022 F18: results without kcal below the others, and the coach estimate instead. Synthetic products. */
@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class FoodSearchKcalTest {
    private fun product(code: String, name: String, kcal: Double?) =
        """{"code":"$code","name":"$name","per100":{${if (kcal != null) "\"kcal\":$kcal" else ""}},"unit":"g"}"""

    private fun backend(vararg products: String) =
        FoodBackend(mutableMapOf("GET /api/food/products" to Answer(body = """{"products":[${products.joinToString(",")}]}""")))

    private fun TestScope.search(backend: FoodBackend, modelLinked: Boolean? = true, query: String = "bier"): FoodAddStore {
        val env = FoodEnv(this, backend.server.api(this), { Lang.NL }, { 12 * 60 }, { "2026-12-01" }, { 1_000_000L })
        val food = FoodStore(env)
        val add = FoodAddStore(env, food, coachEnabled = { true }, modelLinked = { modelLinked })
        food.open(null)
        advanceUntilIdle()
        add.open("2026-12-01")
        advanceUntilIdle()
        add.setQuery(query)
        add.submit()
        advanceUntilIdle()
        return add
    }

    @Test
    fun `mixed results split into known first and the group without kcal`() = runTest {
        val add = search(backend(product("1", "Bier A", null), product("2", "Bier B", 43.0), product("3", "Bier C", null)))
        val s = assertIs<SearchState.Results>(add.search.value)
        assertEquals(listOf("Bier B"), s.known.map { it.name })
        assertEquals(listOf("Bier A", "Bier C"), s.unknown.map { it.name })
        assertFalse(s.allUnknown)
    }

    @Test
    fun `results that all lack kcal are all unknown`() = runTest {
        val s = assertIs<SearchState.Results>(search(backend(product("1", "Bier A", null), product("3", "Bier C", null))).search.value)
        assertTrue(s.allUnknown)
        assertTrue(s.known.isEmpty())
    }

    @Test
    fun `results that all have kcal have no unknown group`() = runTest {
        val s = assertIs<SearchState.Results>(search(backend(product("1", "Bier A", 40.0), product("2", "Bier B", 43.0))).search.value)
        assertTrue(s.unknown.isEmpty())
        assertFalse(s.allUnknown)
    }

    @Test
    fun `the estimate link puts the search words in Beschrijven`() = runTest {
        val add = search(backend(product("1", "Bier A", null)), query = " bier ")
        add.estimateFrom("bier")
        assertEquals(AddMethod.DESCRIBE, add.effectiveMethod())
        assertEquals("bier", add.estimateText.value)
    }

    @Test
    fun `the estimate link does nothing while describing is unavailable`() = runTest {
        val add = search(backend(product("1", "Bier A", null)), modelLinked = null)
        add.selectMethod(AddMethod.SEARCH)
        add.estimateFrom("bier")
        assertEquals(AddMethod.SEARCH, add.effectiveMethod())
        assertEquals("", add.estimateText.value)
    }
}
