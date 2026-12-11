package dev.garmincoach.mobile

import dev.garmincoach.mobile.api.FoodUnit
import dev.garmincoach.mobile.api.MealSlot
import dev.garmincoach.mobile.scan.CameraAccess
import dev.garmincoach.mobile.scan.ScanResult
import dev.garmincoach.mobile.state.AddMethod
import dev.garmincoach.mobile.state.AddStep
import dev.garmincoach.mobile.state.EstimateState
import dev.garmincoach.mobile.state.FoodAddStore
import dev.garmincoach.mobile.state.FoodStore
import dev.garmincoach.mobile.state.LookupState
import dev.garmincoach.mobile.state.ScanState
import dev.garmincoach.mobile.state.SearchState
import dev.garmincoach.mobile.i18n.Lang
import dev.garmincoach.mobile.text.FoodField
import dev.garmincoach.mobile.text.FoodText
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The add flow: search on submit, barcode (typed and scanned), the amount step, Snel, recipes, recent and the estimate (ADR 0022 section 7, food.md 4-5). */
@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class FoodAddStoreTest {
    private class Rig(val backend: FoodBackend, val food: FoodStore, val add: FoodAddStore, val scanner: FakeScanner)

    private fun TestScope.rig(
        backend: FoodBackend = FoodBackend(),
        scanner: FakeScanner = FakeScanner(),
        minute: Int = 12 * 60,
        coachEnabled: Boolean? = true,
    ): Rig {
        val env = foodEnv(backend.server, minute = minute)
        val food = FoodStore(env)
        return Rig(backend, food, FoodAddStore(env, food, scanner, { coachEnabled }, { "Google Gemini" }), scanner)
    }

    private fun TestScope.opened(date: String = "2026-12-01", backend: FoodBackend = FoodBackend(), scanner: FakeScanner = FakeScanner(), minute: Int = 12 * 60, coachEnabled: Boolean? = true): Rig =
        rig(backend, scanner, minute, coachEnabled).also {
            it.food.open(date.takeIf { d -> d != "2026-12-01" })
            advanceUntilIdle()
            it.add.open(date)
            advanceUntilIdle()
        }

    // ---- the method switch ----

    @Test
    fun `Gepland is the default method while the day has an unlogged planned meal`() = runTest {
        val r = opened()
        assertEquals(AddMethod.PLANNED, r.add.method.value)
        assertEquals(listOf(AddMethod.PLANNED, AddMethod.DESCRIBE, AddMethod.SEARCH, AddMethod.QUICK), r.add.methods())
    }

    // ---- ADR 0022 F31: Eten follows real use ----

    @Test
    fun `the add methods read Gepland Beschrijven Zoeken Snel`() = runTest {
        assertEquals(listOf(AddMethod.PLANNED, AddMethod.DESCRIBE, AddMethod.SEARCH, AddMethod.QUICK), opened().add.methods())
        assertEquals(listOf(AddMethod.DESCRIBE, AddMethod.SEARCH, AddMethod.QUICK), opened(backend = FoodBackend(day = Fixtures.foodOver)).add.methods())
    }

    @Test
    fun `without an unlogged planned meal and with describing available the add flow opens on Beschrijven`() = runTest {
        val r = opened(backend = FoodBackend(day = Fixtures.foodOver))
        assertEquals(AddMethod.DESCRIBE, r.add.method.value)
        assertEquals(AddMethod.DESCRIBE, r.add.effectiveMethod())
        assertFalse(r.add.chose.value)
        // F31.2 (d): a picked method that is no longer offered shows the default of (a) computed now: Beschrijven here.
        r.add.selectMethod(AddMethod.PLANNED)
        assertEquals(AddMethod.DESCRIBE, r.add.effectiveMethod())
    }

    @Test
    fun `Gepland picked and its last meal eaten falls back to Beschrijven when available and to Zoeken when known unavailable`() = runTest {
        val over = FoodBackend(day = Fixtures.foodOver)
        var coach: Boolean? = true
        val env = foodEnv(over.server)
        val food = FoodStore(env)
        val add = FoodAddStore(env, food, FakeScanner(), { coach }, { null }, { coach })
        food.open(null)
        advanceUntilIdle()
        add.open("2026-12-01")
        advanceUntilIdle()
        add.selectMethod(AddMethod.PLANNED)
        assertEquals(AddMethod.DESCRIBE, add.effectiveMethod())
        coach = false
        assertEquals(AddMethod.SEARCH, add.effectiveMethod())
        coach = null
        assertEquals(AddMethod.DESCRIBE, add.effectiveMethod(), "unknown counts as available")
    }

    @Test
    fun `while the coach reads are unknown the add flow opens on Beschrijven`() = runTest {
        val over = FoodBackend(day = Fixtures.foodOver)
        val env = foodEnv(over.server)
        val food = FoodStore(env)
        val add = FoodAddStore(env, food, FakeScanner(), { null }, { null }, { null })
        food.open(null)
        advanceUntilIdle()
        add.open("2026-12-01")
        assertEquals(AddMethod.DESCRIBE, add.effectiveMethod())
        assertEquals(AddMethod.DESCRIBE, add.methods().first())
    }

    @Test
    fun `a late coach off before any interaction moves Beschrijven to Zoeken once and typed text keeps it`() = runTest {
        val over = FoodBackend(day = Fixtures.foodOver)
        var coach: Boolean? = null
        val env = foodEnv(over.server)
        val food = FoodStore(env)
        val add = FoodAddStore(env, food, FakeScanner(), { coach }, { null }, { coach })
        food.open(null)
        advanceUntilIdle()
        add.open("2026-12-01")
        assertEquals(AddMethod.DESCRIBE, add.effectiveMethod())
        coach = false
        assertEquals(AddMethod.SEARCH, add.effectiveMethod(), "no interaction yet: the default follows the answer")
        // Typed text in the describe pane: the method stays where it was shown and the text is never cleared.
        coach = null
        add.open("2026-12-01")
        assertEquals(AddMethod.DESCRIBE, add.effectiveMethod())
        add.setEstimateText("een biertje")
        coach = false
        assertEquals(AddMethod.DESCRIBE, add.effectiveMethod(), "typed text pins the method shown")
        assertEquals("een biertje", add.estimateText.value)
    }

    @Test
    fun `with the coach off or no model linked it opens on Zoeken`() = runTest {
        val over = FoodBackend(day = Fixtures.foodOver)
        assertEquals(AddMethod.SEARCH, opened(backend = over, coachEnabled = false).add.effectiveMethod())
        val env = foodEnv(over.server)
        val food = FoodStore(env)
        val unlinked = FoodAddStore(env, food, FakeScanner(), { true }, { null }, { false })
        food.open(null)
        advanceUntilIdle()
        unlinked.open("2026-12-01")
        advanceUntilIdle()
        assertEquals(AddMethod.SEARCH, unlinked.effectiveMethod())
    }

    @Test
    fun `an unlogged planned or fixed meal still opens Gepland`() = runTest {
        assertEquals(AddMethod.PLANNED, opened().add.effectiveMethod())
        assertEquals(AddMethod.PLANNED, opened(backend = FoodBackend(day = Fixtures.fixedMealsFoodDay)).add.effectiveMethod())
        // Also with the coach off.
        assertEquals(AddMethod.PLANNED, opened(coachEnabled = false).add.effectiveMethod())
    }

    @Test
    fun `a picked method or typed text or a photo request is never replaced when the availability arrives`() = runTest {
        val over = FoodBackend(day = Fixtures.foodOver)
        var coach: Boolean? = null
        val env = foodEnv(over.server)
        val food = FoodStore(env)
        val add = FoodAddStore(env, food, FakeScanner(), { coach }, { null }, { coach })
        food.open(null)
        advanceUntilIdle()
        // The coach is off while the panel opens: Zoeken. The person types a search, then the availability arrives: still Zoeken.
        coach = false
        add.open("2026-12-01")
        assertEquals(AddMethod.SEARCH, add.effectiveMethod())
        add.setQuery("havermout")
        coach = true
        assertEquals(AddMethod.SEARCH, add.effectiveMethod())
        // Nothing typed yet: the default follows the availability once.
        add.setQuery("")
        assertEquals(AddMethod.DESCRIBE, add.effectiveMethod())
        // A picked method stays.
        add.selectMethod(AddMethod.SEARCH)
        assertEquals(AddMethod.SEARCH, add.effectiveMethod())
        // A "Foto" request opens on Beschrijven whatever the availability says.
        coach = false
        add.openWithPhoto("2026-12-01")
        assertEquals(AddMethod.DESCRIBE, add.effectiveMethod())
        assertTrue(add.chose.value)
    }

    @Test
    fun `Gepland is hidden and the default is no longer Gepland when no planned meal is left`() = runTest {
        val r = opened(backend = FoodBackend(day = Fixtures.foodOver))
        assertEquals(AddMethod.DESCRIBE, r.add.method.value)
        assertEquals(listOf(AddMethod.DESCRIBE, AddMethod.SEARCH, AddMethod.QUICK), r.add.methods())
        r.add.selectMethod(AddMethod.PLANNED)
        assertEquals(AddMethod.DESCRIBE, r.add.effectiveMethod())
    }

    @Test
    fun `the slot default follows the clock for today and is empty for another day`() = runTest {
        assertEquals(MealSlot.BREAKFAST, opened(minute = 8 * 60).add.defaultSlot())
        assertEquals(MealSlot.LUNCH, opened(minute = 12 * 60).add.defaultSlot())
        assertEquals(MealSlot.DINNER, opened(minute = 18 * 60).add.defaultSlot())
        assertNull(opened(date = "2026-11-30", backend = FoodBackend(day = Fixtures.foodPast), minute = 12 * 60).add.defaultSlot())
    }

    // ---- Zoeken ----

    @Test
    fun `a search under three characters calls nothing and says so`() = runTest {
        val r = opened()
        r.add.setQuery("ab")
        r.add.submit()
        advanceUntilIdle()
        val problem = assertIs<SearchState.Problem>(r.add.search.value)
        assertTrue(problem.tooShort)
        assertEquals(0, r.backend.server.count("GET /api/food/products"))
        assertEquals(0, r.backend.server.count("GET /api/food/recipes"))
    }

    @Test
    fun `typing never searches and the field is capped at 80 characters`() = runTest {
        val r = opened()
        val before = r.backend.server.seen.size
        r.add.setQuery("yoghurt")
        r.add.setQuery("a".repeat(200))
        advanceUntilIdle()
        assertEquals(80, r.add.query.value.length)
        assertEquals(before, r.backend.server.seen.size)
    }

    @Test
    fun `a search on submit shows up to twenty products and the recipes`() = runTest {
        val r = opened()
        r.add.setQuery("  yoghurt ")
        r.add.submit()
        assertEquals(SearchState.Loading(barcode = false), r.add.search.value)
        advanceUntilIdle()
        val found = assertIs<SearchState.Results>(r.add.search.value)
        assertEquals("yoghurt", found.query)
        assertEquals(8, found.products.size)
        assertEquals(3, found.recipes.size)
        assertEquals("q=yoghurt", r.backend.server.seen.last { it.path == "/api/food/products" }.query)
        assertEquals("q=yoghurt", r.backend.server.seen.last { it.path == "/api/food/recipes" }.query)
    }

    @Test
    fun `a search with no product and no recipe says nothing was found`() = runTest {
        val backend = FoodBackend(mutableMapOf("GET /api/food/products" to Answer(body = """{"products":[]}"""), "GET /api/food/recipes" to Answer(body = """{"recipes":[]}""")))
        val r = opened(backend = backend)
        r.add.setQuery("zzzz")
        r.add.submit()
        advanceUntilIdle()
        assertEquals(SearchState.None("zzzz"), r.add.search.value)
    }

    @Test
    fun `Snel invoeren after a search with no result carries the query as the name`() = runTest {
        val r = opened()
        r.add.setQuery("zzzz")
        r.add.toQuick()
        assertEquals(AddMethod.QUICK, r.add.method.value)
        assertEquals("zzzz", r.add.quick.value.fields.name.value)
    }

    @Test
    fun `a rate limit and a source outage show their code and keep the recent list`() = runTest {
        listOf("FOOD_RATE_LIMIT" to 429, "FOOD_SOURCE_UNAVAILABLE" to 502).forEach { (code, status) ->
            val r = opened(backend = FoodBackend(mutableMapOf("GET /api/food/products" to Answer(status, problem(code)))))
            r.add.setQuery("yoghurt")
            r.add.submit()
            advanceUntilIdle()
            assertEquals(code, assertIs<SearchState.Problem>(r.add.search.value).code)
            assertEquals(6, assertIs<dev.garmincoach.mobile.state.LoadState.Data<dev.garmincoach.mobile.api.FoodRecent>>(r.add.recent.state.value).value.items.size)
        }
    }

    @Test
    fun `the recipes still show when Open Food Facts is down`() = runTest {
        val r = opened(backend = FoodBackend(mutableMapOf("GET /api/food/products" to Answer(502, problem("FOOD_SOURCE_UNAVAILABLE")))))
        r.add.setQuery("soep")
        r.add.submit()
        advanceUntilIdle()
        assertEquals(3, assertIs<SearchState.Problem>(r.add.search.value).recipes.size)
    }

    @Test
    fun `the server's QUERY_TOO_SHORT is the same line as the local check`() = runTest {
        val r = opened(backend = FoodBackend(mutableMapOf("GET /api/food/products" to Answer(400, problem("QUERY_TOO_SHORT")))))
        r.add.setQuery("abc")
        r.add.submit()
        advanceUntilIdle()
        assertEquals("QUERY_TOO_SHORT", assertIs<SearchState.Problem>(r.add.search.value).code)
    }

    // ---- barcode, typed ----

    @Test
    fun `a typed code of 8 to 14 digits goes to the barcode lookup and opens the amount step`() = runTest {
        val r = opened()
        r.add.setQuery("8710400000035")
        r.add.submit()
        assertEquals(SearchState.Loading(barcode = true), r.add.search.value)
        advanceUntilIdle()
        assertEquals(0, r.backend.server.seen.count { it.path == "/api/food/products" })
        assertEquals("/api/food/products/barcode/8710400000035", r.backend.server.seen.last { it.path.startsWith("/api/food/products") }.path)
        val step = assertIs<AddStep.Amount>(r.add.step.value)
        assertEquals("Griekse yoghurt 10%", step.form.product.name)
        assertEquals("1", step.form.fields.amount.value)
        assertEquals(FoodUnit.SERVING, step.form.fields.unit.value)
        assertEquals(SearchState.Idle, r.add.search.value)
    }

    @Test
    fun `an unknown barcode says so and offers the name search`() = runTest {
        val r = opened(backend = FoodBackend(mutableMapOf("GET /api/food/products/barcode/12345678" to Answer(404, problem("PRODUCT_NOT_FOUND")))))
        r.add.setQuery("12345678")
        r.add.submit()
        advanceUntilIdle()
        assertEquals("PRODUCT_NOT_FOUND", assertIs<SearchState.Problem>(r.add.search.value).code)
        assertIs<AddStep.Root>(r.add.step.value)
        r.add.searchByName()
        assertEquals("", r.add.query.value)
        assertEquals(SearchState.Idle, r.add.search.value)
    }

    @Test
    fun `a barcode lookup over the limit or against a down source shows the code`() = runTest {
        listOf("FOOD_RATE_LIMIT" to 429, "FOOD_SOURCE_UNAVAILABLE" to 502).forEach { (code, status) ->
            val r = opened(backend = FoodBackend(mutableMapOf("GET /api/food/products/barcode/87104000" to Answer(status, problem(code)))))
            r.add.setQuery("87104000")
            r.add.submit()
            advanceUntilIdle()
            assertEquals(code, assertIs<SearchState.Problem>(r.add.search.value).code)
        }
    }

    // ---- barcode, scanned (fake scanner port) ----

    @Test
    fun `a scanned code is looked up and opens the amount step`() = runTest {
        val r = opened(scanner = FakeScanner(next = ScanResult.Code("8710400000035")))
        r.add.scanBarcode()
        advanceUntilIdle()
        assertEquals(1, r.scanner.scans)
        assertEquals("barcode/8710400000035", r.backend.server.seen.last { it.path.startsWith("/api/food/products/") }.path.substringAfter("products/"))
        assertIs<AddStep.Amount>(r.add.step.value)
        assertEquals(ScanState.IDLE, r.add.scan.value)
    }

    @Test
    fun `a scanned code that is not in Open Food Facts shows the not found line`() = runTest {
        val r = opened(
            backend = FoodBackend(mutableMapOf("GET /api/food/products/barcode/5000000000000" to Answer(404, problem("PRODUCT_NOT_FOUND")))),
            scanner = FakeScanner(next = ScanResult.Code("5000000000000")),
        )
        r.add.scanBarcode()
        advanceUntilIdle()
        assertEquals(AddStep.Lookup(LookupState.NotFound), r.add.step.value)
    }

    @Test
    fun `a scanned code over the rate limit shows the limit line`() = runTest {
        val r = opened(
            backend = FoodBackend(mutableMapOf("GET /api/food/products/barcode/5000000000000" to Answer(429, problem("FOOD_RATE_LIMIT")))),
            scanner = FakeScanner(next = ScanResult.Code("5000000000000")),
        )
        r.add.scanBarcode()
        advanceUntilIdle()
        assertEquals(AddStep.Lookup(LookupState.Problem("FOOD_RATE_LIMIT")), r.add.step.value)
    }

    @Test
    fun `a scan opens the product step at once and the code never lands in the search field or state`() = runTest {
        val backend = FoodBackend()
        backend.server.latency = { path -> if (path.startsWith("/api/food/products/barcode/")) 2_000L else 0L }
        val r = opened(backend = backend, scanner = FakeScanner(next = ScanResult.Code("8710400000035")))
        r.add.scanBarcode()
        runCurrent()
        assertEquals(AddStep.Lookup(LookupState.Loading()), r.add.step.value)
        assertEquals("", r.add.query.value, "the digits are not in the field")
        assertEquals(SearchState.Idle, r.add.search.value)
        advanceUntilIdle()
        assertIs<AddStep.Amount>(r.add.step.value)
        assertEquals("", r.add.query.value)
        assertEquals(SearchState.Idle, r.add.search.value)
    }

    @Test
    fun `a slow answer says slow after 3 seconds and still opens the product when it arrives`() = runTest {
        val backend = FoodBackend()
        backend.server.latency = { path -> if (path.startsWith("/api/food/products/barcode/")) 5_000L else 0L }
        val r = opened(backend = backend, scanner = FakeScanner(next = ScanResult.Code("8710400000035")))
        r.add.scanBarcode()
        advanceTimeBy(2_900)
        assertEquals(AddStep.Lookup(LookupState.Loading(slow = false)), r.add.step.value)
        advanceTimeBy(200)
        assertEquals(AddStep.Lookup(LookupState.Loading(slow = true)), r.add.step.value)
        advanceUntilIdle()
        assertIs<AddStep.Amount>(r.add.step.value)
    }

    @Test
    fun `no answer in 8 seconds ends in the unavailable state and the late product is not shown`() = runTest {
        val backend = FoodBackend()
        backend.server.latency = { path -> if (path.startsWith("/api/food/products/barcode/")) 20_000L else 0L }
        val r = opened(backend = backend, scanner = FakeScanner(next = ScanResult.Code("8710400000035")))
        r.add.scanBarcode()
        advanceTimeBy(7_900)
        assertEquals(AddStep.Lookup(LookupState.Loading(slow = true)), r.add.step.value)
        advanceTimeBy(200)
        runCurrent()
        assertEquals(AddStep.Lookup(LookupState.Problem(null)), r.add.step.value)
        advanceUntilIdle()
        assertEquals(AddStep.Lookup(LookupState.Problem(null)), r.add.step.value)
    }

    @Test
    fun `a barcode lookup carries the 8 second request timeout`() = runTest {
        val r = opened(scanner = FakeScanner(next = ScanResult.Code("8710400000035")))
        r.add.scanBarcode()
        advanceUntilIdle()
        val seen = r.backend.server.seen.last { it.path.startsWith("/api/food/products/barcode/") }
        assertEquals(8_000L, seen.requestTimeoutMs)
        assertEquals(8_000L, seen.socketTimeoutMs)
    }

    @Test
    fun `a failed source and a network error are the unavailable state and Opnieuw looks the same code up again`() = runTest {
        val backend = FoodBackend(mutableMapOf("GET /api/food/products/barcode/5000000000000" to Answer(502, problem("FOOD_SOURCE_UNAVAILABLE"))))
        val r = opened(backend = backend, scanner = FakeScanner(next = ScanResult.Code("5000000000000")))
        r.add.scanBarcode()
        advanceUntilIdle()
        assertEquals(AddStep.Lookup(LookupState.Problem("FOOD_SOURCE_UNAVAILABLE")), r.add.step.value)
        backend.overrides.remove("GET /api/food/products/barcode/5000000000000")
        r.add.retryLookup()
        advanceUntilIdle()
        assertEquals(2, r.backend.server.seen.count { it.path == "/api/food/products/barcode/5000000000000" })
        assertIs<AddStep.Amount>(r.add.step.value)
        assertEquals("", r.add.query.value)
    }

    @Test
    fun `going back from the product step drops the answer that arrives later`() = runTest {
        val backend = FoodBackend()
        backend.server.latency = { path -> if (path.startsWith("/api/food/products/barcode/")) 2_000L else 0L }
        val r = opened(backend = backend, scanner = FakeScanner(next = ScanResult.Code("8710400000035")))
        r.add.scanBarcode()
        runCurrent()
        r.add.back()
        advanceUntilIdle()
        assertIs<AddStep.Root>(r.add.step.value)
    }

    @Test
    fun `from the product step Beschrijven and Snel open their panes and Snel has no name`() = runTest {
        val backend = FoodBackend(mutableMapOf("GET /api/food/products/barcode/5000000000000" to Answer(404, problem("PRODUCT_NOT_FOUND"))))
        val r = opened(backend = backend, scanner = FakeScanner(next = ScanResult.Code("5000000000000")))
        r.add.scanBarcode()
        advanceUntilIdle()
        r.add.describeInstead()
        assertIs<AddStep.Root>(r.add.step.value)
        assertEquals(AddMethod.DESCRIBE, r.add.method.value)
        r.add.scanBarcode()
        advanceUntilIdle()
        r.add.quickInstead()
        assertIs<AddStep.Root>(r.add.step.value)
        assertEquals(AddMethod.QUICK, r.add.method.value)
        assertEquals("", r.add.quick.value.fields.name.value)
    }

    @Test
    fun `the found product opens with one serving as the default amount when it has a serving`() = runTest {
        val r = opened(scanner = FakeScanner(next = ScanResult.Code("8710400000035")))
        r.add.scanBarcode()
        advanceUntilIdle()
        val form = assertIs<AddStep.Amount>(r.add.step.value).form
        assertEquals(FoodUnit.SERVING, form.fields.unit.value)
        assertEquals("1", form.fields.amount.value)
    }

    @Test
    fun `a closed scanner does nothing`() = runTest {
        val r = opened(scanner = FakeScanner(next = ScanResult.Cancelled))
        val calls = r.backend.server.seen.size
        r.add.scanBarcode()
        advanceUntilIdle()
        assertEquals(calls, r.backend.server.seen.size)
        assertIs<AddStep.Root>(r.add.step.value)
        assertEquals(ScanState.IDLE, r.add.scan.value)
    }

    @Test
    fun `a denied camera shows the allow verb and the verb opens the settings`() = runTest {
        val r = opened(scanner = FakeScanner(access = CameraAccess.DENIED))
        assertEquals(ScanState.DENIED, r.add.scan.value)
        r.add.scanBarcode()
        assertEquals(0, r.scanner.scans)
        r.add.allowCamera()
        assertEquals(1, r.scanner.settingsOpened)
    }

    @Test
    fun `a camera refused at the first prompt ends in the denied state`() = runTest {
        val r = opened(scanner = FakeScanner(access = CameraAccess.NOT_DETERMINED, next = ScanResult.Denied))
        assertEquals(ScanState.IDLE, r.add.scan.value)
        r.add.scanBarcode()
        assertEquals(1, r.scanner.scans)
        assertEquals(ScanState.DENIED, r.add.scan.value)
    }

    @Test
    fun `a device without a scanner never starts one`() = runTest {
        val r = opened(scanner = FakeScanner(supported = false, next = ScanResult.Code("8710400000035")))
        r.add.scanBarcode()
        advanceUntilIdle()
        assertEquals(0, r.scanner.scans)
        assertIs<AddStep.Root>(r.add.step.value)
    }

    // ---- the amount step (Open Food Facts) ----

    private fun TestScope.amountStep(r: Rig): dev.garmincoach.mobile.state.AmountForm {
        r.add.setQuery("8710400000035")
        r.add.submit()
        advanceUntilIdle()
        return assertIs<AddStep.Amount>(r.add.step.value).form
    }

    @Test
    fun `the amount step previews per100 times the amount and posts it with the clock slot`() = runTest {
        val r = opened()
        val form = amountStep(r)
        assertEquals(180.0, form.nutrition()?.kcal)
        assertEquals(MealSlot.LUNCH, form.slot.value)
        var done = false
        form.save { done = true }
        advanceUntilIdle()
        val body = r.backend.posts().single().obj()
        assertEquals("OFF", body.str("source"))
        assertEquals("8710400000035", body.str("productCode"))
        assertEquals("Griekse yoghurt 10%", body.str("name"))
        assertEquals(1.0, body.num("amount"))
        assertEquals("serving", body.str("unit"))
        assertEquals(180.0, body.num("kcal"))
        assertEquals(13.1, body.num("proteinG"))
        assertEquals("LUNCH", body.str("slot"))
        assertEquals("2026-12-01", body.str("date"))
        assertTrue(done)
        assertIs<AddStep.Root>(r.add.step.value)
        assertEquals("Griekse yoghurt 10%", r.add.result.value?.name)
        assertEquals(MealSlot.LUNCH, r.food.added.value?.slot)
    }

    @Test
    fun `changing the unit to grams recomputes the preview`() = runTest {
        val r = opened()
        val form = amountStep(r)
        form.fields.unit.value = FoodUnit.G
        form.fields.amount.value = "100"
        assertEquals(120.0, form.nutrition()?.kcal)
        assertEquals(listOf(FoodUnit.G, FoodUnit.SERVING), form.units)
    }

    @Test
    fun `a product without a serving size offers only grams`() = runTest {
        val plain = """{"code":"87104001","name":"Magere kwark","brand":null,"per100":{"kcal":56,"proteinG":10.0,"carbsG":3.5,"fatG":0.2},"servingG":null,"servingLabel":null,"unit":"g"}"""
        val backend = FoodBackend(mutableMapOf("GET /api/food/products/barcode/87104001" to Answer(body = plain)))
        val r = opened(backend = backend)
        r.add.setQuery("87104001")
        r.add.submit()
        advanceUntilIdle()
        val form = assertIs<AddStep.Amount>(r.add.step.value).form
        assertEquals(listOf(FoodUnit.G), form.units)
        assertEquals("100", form.fields.amount.value)
    }

    @Test
    fun `a product without calories goes to Snel with its name and brand and is never posted as Open Food Facts`() = runTest {
        val backend = FoodBackend(mutableMapOf("GET /api/food/products/barcode/87104001" to Answer(body = Fixtures.foodBarcodeNokcal)))
        val r = opened(backend = backend)
        r.add.setQuery("87104001")
        r.add.submit()
        advanceUntilIdle()
        assertIs<AddStep.Root>(r.add.step.value)
        assertEquals(AddMethod.QUICK, r.add.method.value)
        assertEquals("Yoghurt Grieks met honing (Zuivelhoeve)", r.add.quick.value.fields.name.value)
        assertTrue(r.backend.posts().isEmpty())
    }

    @Test
    fun `a recent Open Food Facts item in servings loads the product first and keeps its unit`() = runTest {
        val serving = """{"name":"Griekse yoghurt 10%","brand":"Huismerk","source":"OFF","productCode":"8710400000035","recipeId":null,"amount":1,"unit":"serving","kcal":180,"proteinG":13.0,"carbsG":6.0,"fatG":12.0,"per100":{"kcal":120,"proteinG":8.7,"carbsG":4.0,"fatG":8.0}}"""
        val backend = FoodBackend(mutableMapOf("GET /api/food/recent" to Answer(body = """{"items":[$serving]}""")))
        val r = opened(backend = backend)
        val item = assertIs<dev.garmincoach.mobile.state.LoadState.Data<dev.garmincoach.mobile.api.FoodRecent>>(r.add.recent.state.value).value.items.single()
        r.add.openRecent(item)
        advanceUntilIdle()
        assertEquals("/api/food/products/barcode/8710400000035", r.backend.server.seen.last { it.path.startsWith("/api/food/products") }.path)
        val form = assertIs<AddStep.Amount>(r.add.step.value).form
        assertEquals(FoodUnit.SERVING, form.fields.unit.value)
        assertEquals("1", form.fields.amount.value)
    }

    @Test
    fun `a recent Open Food Facts item in grams makes no lookup and a failed lookup shows its line without a guessed unit`() = runTest {
        val r = opened()
        val items = assertIs<dev.garmincoach.mobile.state.LoadState.Data<dev.garmincoach.mobile.api.FoodRecent>>(r.add.recent.state.value).value.items
        val calls = r.backend.server.seen.size
        r.add.openRecent(items.first { it.name == "Havermout" })
        assertEquals(calls, r.backend.server.seen.size)
        r.add.back()
        val serving = items.first { it.name == "Volkoren brood" }.copy(unit = FoodUnit.SERVING)
        r.backend.overrides["GET /api/food/products/barcode/8710400000000"] = Answer(502, problem("FOOD_SOURCE_UNAVAILABLE"))
        r.add.openRecent(serving)
        advanceUntilIdle()
        assertIs<AddStep.Root>(r.add.step.value)
        assertEquals("FOOD_SOURCE_UNAVAILABLE", assertIs<SearchState.Problem>(r.add.search.value).code)
    }

    @Test
    fun `an Open Food Facts amount step never runs the macros rule`() = runTest {
        val odd = """{"code":"87104002","name":"Bier","brand":null,"per100":{"kcal":43,"proteinG":0.5,"carbsG":3.6,"fatG":0.0},"servingG":null,"servingLabel":null,"unit":"ml"}"""
        val r = opened(backend = FoodBackend(mutableMapOf("GET /api/food/products/barcode/87104002" to Answer(body = odd))))
        r.add.setQuery("87104002")
        r.add.submit()
        advanceUntilIdle()
        val form = assertIs<AddStep.Amount>(r.add.step.value).form
        form.fields.amount.value = "330"
        form.save {}
        advanceUntilIdle()
        assertEquals(1, r.backend.posts().size)
        assertTrue(form.fieldErrors.value.isEmpty())
    }

    @Test
    fun `another day has no slot until one is chosen`() = runTest {
        val r = opened(date = "2026-11-30", backend = FoodBackend(day = Fixtures.foodPast))
        val form = amountStep(r)
        assertNull(form.slot.value)
        form.save {}
        advanceUntilIdle()
        assertTrue(r.backend.posts().isEmpty())
        assertTrue(form.slotMissing.value)
        form.slotChosen(MealSlot.BREAKFAST)
        assertFalse(form.slotMissing.value)
        form.save {}
        advanceUntilIdle()
        val body = r.backend.posts().single().obj()
        assertEquals("BREAKFAST", body.str("slot"))
        assertEquals("2026-11-30", body.str("date"))
    }

    @Test
    fun `an amount over the limit is refused before it is sent with the line for its unit`() = runTest {
        val r = opened()
        val form = amountStep(r)
        form.fields.amount.value = "21"
        form.save {}
        advanceUntilIdle()
        assertTrue(r.backend.posts().isEmpty())
        assertEquals("error.INVALID_NUTRITION.amountServing", form.fieldErrors.value[FoodField.AMOUNT])
        form.fields.unit.value = FoodUnit.G
        form.fields.amount.value = "3001"
        form.save {}
        assertEquals("error.INVALID_NUTRITION.amount", form.fieldErrors.value[FoodField.AMOUNT])
    }

    @Test
    fun `the server's INVALID_NUTRITION lands under the field it names and keeps the step`() = runTest {
        val backend = FoodBackend(mutableMapOf("POST /api/food/entries" to invalid("amount")))
        val r = opened(backend = backend)
        val form = amountStep(r)
        var done = false
        form.save { done = true }
        advanceUntilIdle()
        assertEquals("error.INVALID_NUTRITION.amountServing", form.fieldErrors.value[FoodField.AMOUNT])
        assertFalse(done)
        assertIs<AddStep.Amount>(r.add.step.value)
        form.edited(FoodField.AMOUNT)
        assertTrue(form.fieldErrors.value.isEmpty())
    }

    @Test
    fun `an INVALID_SOURCE answer is the line above the commit`() = runTest {
        val r = opened(backend = FoodBackend(mutableMapOf("POST /api/food/entries" to Answer(400, problem("INVALID_SOURCE")))))
        val form = amountStep(r)
        form.save {}
        advanceUntilIdle()
        assertEquals("error.INVALID_SOURCE", form.general.value)
    }

    // ---- Snel ----

    @Test
    fun `Snel posts a nameless entry as one serving`() = runTest {
        val r = opened()
        val form = r.add.quick.value
        form.fields.kcal.value = "250"
        form.save {}
        advanceUntilIdle()
        val body = r.backend.posts().single().obj()
        assertEquals("QUICK", body.str("source"))
        assertEquals("", body.str("name"))
        assertEquals(1.0, body.num("amount"))
        assertEquals("serving", body.str("unit"))
        assertEquals(250.0, body.num("kcal"))
        assertNull(body.num("proteinG"))
        assertNull(r.add.result.value?.name)
        // A fresh form for the next entry.
        assertEquals("", r.add.quick.value.fields.kcal.value)
    }

    @Test
    fun `Snel needs calories and checks every limit before it sends`() = runTest {
        val r = opened()
        val form = r.add.quick.value
        form.save {}
        assertEquals("error.INVALID_NUTRITION.kcal", form.fieldErrors.value[FoodField.KCAL])
        form.fields.kcal.value = "100"
        form.fields.protein.value = "50"
        form.fields.carbs.value = "50"
        form.fields.fat.value = "50"
        form.save {}
        assertEquals("error.INVALID_NUTRITION.macros", form.fieldErrors.value[FoodField.MACROS])
        form.fields.protein.value = "-1"
        form.save {}
        assertEquals("error.INVALID_NUTRITION.macro", form.fieldErrors.value[FoodField.PROTEIN])
        form.fields.protein.value = "10"
        form.fields.carbs.value = "10"
        form.fields.fat.value = "2"
        form.fields.name.value = "x".repeat(121)
        form.save {}
        assertEquals("error.INVALID_NUTRITION.name", form.fieldErrors.value[FoodField.NAME])
        advanceUntilIdle()
        assertTrue(r.backend.posts().isEmpty())
    }

    @Test
    fun `Snel with a comma decimal reads it`() = runTest {
        val r = opened()
        val form = r.add.quick.value
        form.fields.name.value = "  Koffie "
        form.fields.kcal.value = "30"
        form.fields.protein.value = "1,5"
        form.save {}
        advanceUntilIdle()
        val body = r.backend.posts().single().obj()
        assertEquals("Koffie", body.str("name"))
        assertEquals(1.5, body.num("proteinG"))
    }

    // ---- MEALIE recipes and recent ----

    @Test
    fun `a Mealie recipe posts its id and servings`() = runTest {
        val r = opened()
        r.add.setQuery("pannenkoek")
        r.add.submit()
        advanceUntilIdle()
        val recipe = assertIs<SearchState.Results>(r.add.search.value).recipes.first { it.recipeId == "r-pannenkoek" }
        r.add.openRecipe(recipe)
        val form = assertIs<AddStep.Recipe>(r.add.step.value).form
        form.servings.value = "2"
        form.save {}
        advanceUntilIdle()
        val body = r.backend.posts().single().obj()
        assertEquals("MEALIE", body.str("source"))
        assertEquals("r-pannenkoek", body.str("recipeId"))
        assertEquals(2.0, body.num("servings"))
        assertEquals(2.0, body.num("amount"))
        assertEquals("serving", body.str("unit"))
    }

    @Test
    fun `a recipe without calories goes to Snel with its name instead of posting`() = runTest {
        val r = opened()
        val recipe = assertNotNull(dev.garmincoach.mobile.api.ApiJson.decodeFromString(dev.garmincoach.mobile.api.FoodRecipes.serializer(), Fixtures.foodRecipes).recipes.firstOrNull { it.kcalPerServing == null })
        r.add.openRecipe(recipe)
        assertEquals(AddMethod.QUICK, r.add.method.value)
        assertEquals("Appelcake", r.add.quick.value.fields.name.value)
        assertIs<AddStep.Root>(r.add.step.value)
        assertTrue(r.backend.posts().isEmpty())
    }

    @Test
    fun `a planned meal without calories opens Snel with its name filled in`() = runTest {
        val r = opened()
        val meal = r.add.planned().first { it.kcalPerServing == null }
        assertTrue(r.food.needsQuick(meal))
        r.add.quickFor(meal.recipeName, meal.slot)
        assertEquals("Appelcake", r.add.quick.value.fields.name.value)
        assertEquals(MealSlot.SNACK, r.add.quick.value.slot.value)
    }

    @Test
    fun `a recent Open Food Facts item opens its amount step with the last amount`() = runTest {
        val r = opened()
        val items = assertIs<dev.garmincoach.mobile.state.LoadState.Data<dev.garmincoach.mobile.api.FoodRecent>>(r.add.recent.state.value).value.items
        r.add.openRecent(items.first { it.name == "Havermout" })
        val form = assertIs<AddStep.Amount>(r.add.step.value).form
        assertEquals("60", form.fields.amount.value)
        assertEquals(FoodUnit.G, form.fields.unit.value)
        assertEquals(225.0, form.nutrition()?.kcal)
    }

    @Test
    fun `a recent Quick item opens Snel with its calories`() = runTest {
        val r = opened()
        val items = assertIs<dev.garmincoach.mobile.state.LoadState.Data<dev.garmincoach.mobile.api.FoodRecent>>(r.add.recent.state.value).value.items
        r.add.openRecent(items.first { it.name == "Koffie met melk" })
        assertEquals(AddMethod.QUICK, r.add.method.value)
        assertEquals("30", r.add.quick.value.fields.kcal.value)
        assertEquals("Koffie met melk", r.add.quick.value.fields.name.value)
    }

    @Test
    fun `a recent recipe opens its servings`() = runTest {
        val r = opened()
        val items = assertIs<dev.garmincoach.mobile.state.LoadState.Data<dev.garmincoach.mobile.api.FoodRecent>>(r.add.recent.state.value).value.items
        r.add.openRecent(items.first { it.recipeId != null })
        assertEquals("r-pannenkoek", assertIs<AddStep.Recipe>(r.add.step.value).form.recipe.recipeId)
    }

    @Test
    fun `a failing recent list is silent`() = runTest {
        val r = opened(backend = FoodBackend(mutableMapOf("GET /api/food/recent" to Answer(500, problem("INTERNAL")))))
        assertIs<dev.garmincoach.mobile.state.LoadState.Error>(r.add.recent.state.value)
        assertEquals(AddMethod.PLANNED, r.add.method.value)
    }

    // ---- Beschrijven ----

    @Test
    fun `an estimate under three characters sends nothing`() = runTest {
        val r = opened()
        r.add.setEstimateText(" ab ")
        r.add.submitEstimate()
        advanceUntilIdle()
        assertTrue(assertIs<EstimateState.Problem>(r.add.estimate.value).tooShort)
        assertEquals(0, r.backend.server.count("POST /api/food/estimate"))
    }

    @Test
    fun `an estimate sends the text and the language and stores nothing`() = runTest {
        val r = opened()
        r.add.setEstimateText("twee boterhammen met kaas en een appel")
        r.add.submitEstimate()
        assertEquals(EstimateState.Working, r.add.estimate.value)
        advanceUntilIdle()
        val request = r.backend.server.seen.single { it.path == "/api/food/estimate" }.obj()
        assertEquals("twee boterhammen met kaas en een appel", request.str("text"))
        assertEquals("nl", request.str("language"))
        val form = assertIs<AddStep.Estimate>(r.add.step.value).form
        assertEquals(3, form.drafts.value.size)
        assertEquals(1, form.dropped)
        assertTrue(r.backend.posts().isEmpty())
    }

    @Test
    fun `leaving an item out shrinks the commit count and nothing is posted`() = runTest {
        val r = opened()
        r.add.setEstimateText("iets lekkers")
        r.add.submitEstimate()
        advanceUntilIdle()
        val form = assertIs<AddStep.Estimate>(r.add.step.value).form
        assertEquals(3, form.commitCount.value)
        form.leaveOut(form.drafts.value.last().key)
        assertEquals(2, form.commitCount.value)
        assertEquals("estimate.addShort", form.commitKey.value)
        assertTrue(r.backend.posts().isEmpty())
    }

    @Test
    fun `each estimated item is its own POST in order and the pane then says how many were saved`() = runTest {
        val r = opened()
        r.add.setEstimateText("iets lekkers")
        r.add.submitEstimate()
        advanceUntilIdle()
        val form = assertIs<AddStep.Estimate>(r.add.step.value).form
        form.drafts.value[1].fields.kcal.value = "150"
        var done = false
        form.save { done = true }
        advanceUntilIdle()
        val posts = r.backend.posts().map { it.obj() }
        assertEquals(listOf("Volkoren boterham", "Jonge kaas", "Appel"), posts.map { it.str("name") })
        assertEquals(listOf("ESTIMATE", "ESTIMATE", "ESTIMATE"), posts.map { it.str("source") })
        assertEquals(150.0, posts[1].num("kcal"))
        assertEquals(setOf("LUNCH"), posts.map { it.str("slot") }.toSet())
        assertTrue(done)
        assertEquals(3, r.add.result.value?.count)
        assertIs<AddStep.Root>(r.add.step.value)
        assertEquals("", r.add.estimateText.value)
    }

    @Test
    fun `an estimate item that breaks S1 stays open and nothing at all is sent`() = runTest {
        val r = opened()
        r.add.setEstimateText("iets lekkers")
        r.add.submitEstimate()
        advanceUntilIdle()
        val form = assertIs<AddStep.Estimate>(r.add.step.value).form
        form.drafts.value[2].fields.kcal.value = "9999"
        form.save {}
        advanceUntilIdle()
        assertTrue(r.backend.posts().isEmpty())
        assertTrue(form.drafts.value[2].editing.value)
        assertEquals("error.INVALID_NUTRITION.kcal", form.drafts.value[2].errors.value[FoodField.KCAL])
    }

    @Test
    fun `a failure part way keeps the saved items out of the list and a retry never saves them twice`() = runTest {
        val r = opened()
        r.add.setEstimateText("iets lekkers")
        r.add.submitEstimate()
        advanceUntilIdle()
        val form = assertIs<AddStep.Estimate>(r.add.step.value).form
        var calls = 0
        r.backend.overrides.remove("POST /api/food/entries")
        val original = r.backend.server.handler
        r.backend.server.handler = { method, path, query, body ->
            if (method == "POST" && path == "/api/food/entries" && ++calls == 2) invalid("kcal") else original(method, path, query, body)
        }
        var done = false
        form.save { done = true }
        advanceUntilIdle()
        assertFalse(done)
        // F11: the run went on past the failed item, so Appel saved too and only the failed one is left.
        assertEquals(listOf("Jonge kaas"), form.drafts.value.map { it.current().name })
        assertEquals(2 to 3, form.partial.value)
        assertEquals("error.INVALID_NUTRITION.kcal", form.drafts.value[0].errors.value[FoodField.KCAL])
        assertTrue(form.drafts.value[0].editing.value)
        assertIs<AddStep.Estimate>(r.add.step.value)
        // The retry sends only the one that is left.
        form.save { done = true }
        advanceUntilIdle()
        assertTrue(done)
        assertEquals(listOf("Volkoren boterham", "Jonge kaas", "Appel", "Jonge kaas"), r.backend.posts().map { it.obj().str("name") })
        assertEquals(3, r.add.result.value?.count)
    }

    @Test
    fun `an estimate with no item left says so and can describe again`() = runTest {
        val backend = FoodBackend(mutableMapOf("POST /api/food/estimate" to Answer(body = """{"items":[],"dropped":2}""")))
        val r = opened(backend = backend)
        r.add.setEstimateText("onduidelijk")
        r.add.submitEstimate()
        advanceUntilIdle()
        val form = assertIs<AddStep.Estimate>(r.add.step.value).form
        assertTrue(form.drafts.value.isEmpty())
        assertEquals(2, form.dropped)
        r.add.describeAgain()
        assertIs<AddStep.Root>(r.add.step.value)
        assertEquals(AddMethod.DESCRIBE, r.add.method.value)
        assertEquals("onduidelijk", r.add.estimateText.value)
    }

    @Test
    fun `every estimate error code keeps the text and is shown by its code`() = runTest {
        listOf("COACH_DISABLED" to 409, "COACH_UNAVAILABLE" to 503, "ESTIMATE_DAILY_LIMIT" to 429, "ESTIMATE_FAILED" to 502).forEach { (code, status) ->
            val r = opened(backend = FoodBackend(mutableMapOf("POST /api/food/estimate" to Answer(status, problem(code)))))
            r.add.setEstimateText("een appel")
            r.add.submitEstimate()
            advanceUntilIdle()
            assertEquals(code, assertIs<EstimateState.Problem>(r.add.estimate.value).error?.code)
            assertEquals("een appel", r.add.estimateText.value)
            assertIs<AddStep.Root>(r.add.step.value)
        }
    }

    @Test
    fun `an estimate answered 503 MODEL_BUSY keeps the text and says the busy words`() = runTest {
        val r = opened(backend = FoodBackend(mutableMapOf("POST /api/food/estimate" to Answer(503, problem("MODEL_BUSY")))))
        r.add.setEstimateText("een appel")
        r.add.submitEstimate()
        advanceUntilIdle()
        val problem = assertIs<EstimateState.Problem>(r.add.estimate.value)
        assertEquals("MODEL_BUSY", problem.error?.code)
        assertEquals("een appel", r.add.estimateText.value)
        val words = problem.error?.let { FoodText.estimateProblem(it, Lang.NL) }.orEmpty()
        assertTrue(words.startsWith("Het taalmodel is even overbelast"), words)
    }

    @Test
    fun `the describe pane knows beforehand when the coach is off`() = runTest {
        assertTrue(opened(coachEnabled = false).add.coachOff())
        assertFalse(opened(coachEnabled = true).add.coachOff())
        assertFalse(opened(coachEnabled = null).add.coachOff())
        assertEquals("Google Gemini", opened().add.provider())
    }

    @Test
    fun `a model known to be unlinked opens the describe pane like the off state only while the coach is on`() = runTest {
        val backend = FoodBackend()
        val env = foodEnv(backend.server)
        val food = FoodStore(env)
        assertTrue(FoodAddStore(env, food, coachEnabled = { true }, modelLinked = { false }).modelUnlinked())
        assertFalse(FoodAddStore(env, food, coachEnabled = { true }, modelLinked = { true }).modelUnlinked())
        assertFalse(FoodAddStore(env, food, coachEnabled = { true }, modelLinked = { null }).modelUnlinked())
        // Off wins: with the coach off the pane shows the opt-in, not the model link.
        assertFalse(FoodAddStore(env, food, coachEnabled = { false }, modelLinked = { false }).modelUnlinked())
    }

    @Test
    fun `the estimate request carries the app language`() = runTest {
        val backend = FoodBackend()
        val env = foodEnv(backend.server, lang = dev.garmincoach.mobile.i18n.Lang.EN)
        val food = FoodStore(env)
        val add = FoodAddStore(env, food)
        add.open("2026-12-01")
        add.setEstimateText("an apple")
        add.submitEstimate()
        advanceUntilIdle()
        assertEquals("en", backend.server.seen.single { it.path == "/api/food/estimate" }.obj().str("language"))
    }
}

/** F6 fix round: S7 unit conversion, the submit guard, the slot lock after a partial estimate, the servings preview. */
@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class FoodAddFixRoundTest {
    private fun TestScope.opened(backend: FoodBackend = FoodBackend()): Pair<FoodAddStore, FoodBackend> {
        val env = foodEnv(backend.server)
        val food = FoodStore(env)
        val add = FoodAddStore(env, food)
        food.open(null)
        advanceUntilIdle()
        add.open("2026-12-01")
        advanceUntilIdle()
        return add to backend
    }

    @Test
    fun `switching portie to grams converts through the serving size and back`() = runTest {
        val (add, _) = opened()
        add.setQuery("8710400000035")
        add.submit()
        advanceUntilIdle()
        val form = assertIs<AddStep.Amount>(add.step.value).form
        assertEquals("1", form.fields.amount.value)
        form.setUnit(FoodUnit.G)
        assertEquals("150", form.fields.amount.value)
        assertEquals(180.0, form.nutrition()?.kcal)
        form.fields.amount.value = "75"
        form.setUnit(FoodUnit.SERVING)
        assertEquals("0,5", form.fields.amount.value)
        assertEquals(90.0, form.nutrition()?.kcal, "75 g of a 120 kcal per 100 g yoghurt")
    }

    @Test
    fun `a second submit while a search runs sends nothing`() = runTest {
        val backend = FoodBackend()
        backend.server.latency = { if (it == "/api/food/products") 200L else 0L }
        val (add, _) = opened(backend)
        add.setQuery("yoghurt")
        add.submit()
        add.submit()
        advanceUntilIdle()
        assertEquals(1, backend.server.seen.count { it.path == "/api/food/products" })
    }

    @Test
    fun `after a partial estimate save the slot is locked`() = runTest {
        val (add, backend) = opened()
        add.setEstimateText("iets lekkers")
        add.submitEstimate()
        advanceUntilIdle()
        val form = assertIs<AddStep.Estimate>(add.step.value).form
        var calls = 0
        val original = backend.server.handler
        backend.server.handler = { m, p, q, b -> if (m == "POST" && p == "/api/food/entries" && ++calls == 2) invalid("kcal") else original(m, p, q, b) }
        form.save {}
        advanceUntilIdle()
        assertTrue(form.slotLocked)
        form.slotChosen(MealSlot.BREAKFAST)
        assertEquals(MealSlot.LUNCH, form.slot.value)
    }

    @Test
    fun `the servings step previews the nutrition of the typed servings`() = runTest {
        val (add, _) = opened()
        val recipe = dev.garmincoach.mobile.api.FoodRecipe("r-linzensoep", "Linzensoep", 420.0, 22.0, 52.0, 11.0)
        add.openRecipe(recipe)
        val form = assertIs<AddStep.Recipe>(add.step.value).form
        assertEquals(420.0, form.nutrition()?.kcal)
        form.servings.value = "1,5"
        assertEquals(630.0, form.nutrition()?.kcal)
        form.servings.value = "abc"
        assertNull(form.nutrition())
    }
}
