package dev.garmincoach.mobile

import dev.garmincoach.mobile.api.ApiException
import dev.garmincoach.mobile.api.ApiJson
import dev.garmincoach.mobile.api.FoodDay
import dev.garmincoach.mobile.i18n.Lang
import dev.garmincoach.mobile.state.AppStores
import dev.garmincoach.mobile.state.FoodEnv
import dev.garmincoach.mobile.state.FoodStore
import dev.garmincoach.mobile.state.LoadState
import dev.garmincoach.mobile.state.Loader
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

/** Soft reads for a tab appearing or the foreground: fresh data and a read already running are not fetched again; hard reads always are. */
@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class FreshnessTest {
    private val hour = 3_600_000L
    private val day = 24 * hour

    /** A clock the test moves by hand; days are UTC days so the tests do not depend on the machine's zone. */
    private class Clock(var now: Long = 10 * 3_600_000L) {
        val nowMs: () -> Long = { now }
        val dayOf: (Long) -> Long = { ms -> ms.floorDiv(86_400_000L) }
    }

    private fun <T> TestScope.loader(clock: Clock, fetch: suspend () -> T) = Loader(this, clock.nowMs, clock.dayOf, fetch)

    private fun TestScope.store(backend: FoodBackend, clock: Clock) =
        FoodStore(FoodEnv(this, backend.server.api(this), { Lang.NL }, { 720 }, { "2026-12-01" }, clock.nowMs, clock.dayOf))

    private fun foodWithKcal(kcal: Double): String {
        val base = foodDay()
        return ApiJson.encodeToString(FoodDay.serializer(), base.copy(totals = base.totals.copy(kcal = kcal)))
    }

    @Test
    fun `a soft read leaves fresh data alone and reads stale data again`() = runTest {
        val clock = Clock()
        var reads = 0
        val loader = loader(clock) { ++reads }
        loader.reloadIfStale(30_000)
        advanceUntilIdle()
        assertEquals(1, reads)
        clock.now += 29_999
        loader.reloadIfStale(30_000)
        advanceUntilIdle()
        assertEquals(1, reads)
        clock.now += 1
        loader.reloadIfStale(30_000)
        advanceUntilIdle()
        assertEquals(2, reads)
        assertEquals(LoadState.Data(2), loader.state.value)
    }

    @Test
    fun `isStale is true before an answer and after the window and false in between`() = runTest {
        val clock = Clock()
        val loader = loader(clock) { 1 }
        assertEquals(true, loader.isStale(30_000), "nothing answered yet")
        loader.reload()
        advanceUntilIdle()
        assertEquals(false, loader.isStale(30_000))
        clock.now += 30_000
        assertEquals(true, loader.isStale(30_000))
        clock.now += day
        loader.set(2)
        assertEquals(false, loader.isStale(30_000), "a set value is fresh")
        clock.now += day
        assertEquals(true, loader.isStale(), "another calendar day")
    }

    @Test
    fun `data from the evening before is stale after a night with the device locked`() = runTest {
        val clock = Clock(now = 22 * hour)
        var reads = 0
        val loader = loader(clock) { ++reads }
        loader.reloadIfStale()
        advanceUntilIdle()
        clock.now += 9 * hour
        loader.reloadIfStale()
        advanceUntilIdle()
        assertEquals(2, reads)
    }

    @Test
    fun `a clock that went backwards makes the data stale`() = runTest {
        val clock = Clock()
        var reads = 0
        val loader = loader(clock) { ++reads }
        loader.reloadIfStale()
        advanceUntilIdle()
        clock.now -= 5_000
        loader.reloadIfStale()
        advanceUntilIdle()
        assertEquals(2, reads)
    }

    @Test
    fun `a new calendar day makes young data stale`() = runTest {
        val clock = Clock(now = day - 5_000) // five seconds before midnight
        var reads = 0
        val loader = loader(clock) { ++reads }
        loader.reloadIfStale()
        advanceUntilIdle()
        clock.now += 10_000 // ten seconds old, but after midnight
        loader.reloadIfStale()
        advanceUntilIdle()
        assertEquals(2, reads)
    }

    @Test
    fun `a soft read joins the read that is already running`() = runTest {
        val clock = Clock()
        var started = 0
        val loader = loader(clock) { started++; delay(100); started }
        loader.reloadIfStale()
        runCurrent()
        loader.reloadIfStale()
        runCurrent()
        loader.reloadIfStale()
        advanceUntilIdle()
        assertEquals(1, started)
    }

    @Test
    fun `a hard read always reads even when the data is fresh`() = runTest {
        var reads = 0
        val loader = loader(Clock()) { ++reads }
        loader.reload()
        advanceUntilIdle()
        loader.reload()
        advanceUntilIdle()
        assertEquals(2, reads)
    }

    @Test
    fun `a failed read is not fresh and the next soft read tries again`() = runTest {
        var reads = 0
        val loader = loader<Int>(Clock()) { reads++; throw ApiException(ApiException.Kind.NETWORK) }
        loader.reloadIfStale()
        advanceUntilIdle()
        loader.reloadIfStale()
        advanceUntilIdle()
        assertEquals(2, reads)
    }

    @Test
    fun `a value set by a write counts as fresh`() = runTest {
        var reads = 0
        val loader = loader(Clock()) { ++reads }
        loader.set(7)
        loader.reloadIfStale()
        advanceUntilIdle()
        assertEquals(0, reads)
        assertEquals(LoadState.Data(7), loader.state.value)
    }

    @Test
    fun `reading everything while viewing today asks the server for today once`() = runTest {
        val backend = FoodBackend()
        val store = store(backend, Clock())
        store.reloadAll()
        advanceUntilIdle()
        assertEquals(1, backend.server.count("GET /api/food"))
        assertIs<LoadState.Data<FoodDay>>(store.row.state.value)
        assertIs<LoadState.Data<FoodDay>>(store.day.state.value)
    }

    @Test
    fun `a hard read after a write does not join a read that started before it`() = runTest {
        val backend = FoodBackend()
        backend.server.latency = { 50L }
        val store = store(backend, Clock())
        store.reloadRow()
        advanceUntilIdle()
        assertEquals(1, backend.server.count("GET /api/food"))
        store.reloadRow() // starts a read
        runCurrent()
        store.reloadAll() // after a write: must start its own
        advanceUntilIdle()
        assertEquals(3, backend.server.count("GET /api/food"))
    }

    @Test
    fun `the Vandaag row appearing again within the freshness window is not read again`() = runTest {
        val backend = FoodBackend()
        val store = store(backend, Clock())
        store.reloadRowIfStale()
        store.reloadRowIfStale()
        advanceUntilIdle()
        store.reloadRowIfStale()
        advanceUntilIdle()
        assertEquals(1, backend.server.count("GET /api/food"))
    }

    private fun TestScope.stores(backend: FoodBackend): AppStores {
        val base = backend.server.handler
        backend.server.handler = { method, path, query, body ->
            when {
                path == "/api/coach/profile" && method == "GET" -> Answer(body = Fixtures.planProfile)
                path == "/api/coach/profile" && method == "PUT" -> Answer(body = body ?: Fixtures.planProfile)
                else -> base(method, path, query, body)
            }
        }
        return AppStores(this, backend.server.api(this), { "2026-12-01" })
    }

    private fun AppStores.rowKcal(): Double = assertIs<LoadState.Data<FoodDay>>(food.row.state.value).value.totals.kcal

    @Test
    fun `saving the coach profile reads the Vandaag Eten row again and shows the new answer`() = runTest {
        val backend = FoodBackend(day = foodWithKcal(1000.0))
        val stores = stores(backend)
        stores.food.reloadAll()
        advanceUntilIdle()
        assertEquals(1000.0, stores.rowKcal())
        stores.coach.profile.reload()
        advanceUntilIdle()
        backend.day = foodWithKcal(2000.0) // the backend now answers differently (a new target and totals)
        stores.coach.setEnabled(true)
        advanceUntilIdle()
        assertEquals(2000.0, stores.rowKcal())
        assertEquals(2000.0, assertIs<LoadState.Data<FoodDay>>(stores.food.day.state.value).value.totals.kcal)
        assertEquals(1, backend.server.count("GET /api/food/target/history"))
    }

    @Test
    fun `refreshing for food or profile is a hard read of the row`() = runTest {
        val backend = FoodBackend(day = foodWithKcal(1000.0))
        val stores = stores(backend)
        stores.food.reloadAll()
        advanceUntilIdle()
        backend.day = foodWithKcal(1500.0)
        stores.refreshFor("food")
        advanceUntilIdle()
        assertEquals(1500.0, stores.rowKcal())
        backend.day = foodWithKcal(1800.0)
        stores.refreshFor("profile")
        advanceUntilIdle()
        assertEquals(1800.0, stores.rowKcal())
    }

    @Test
    fun `refreshing for week reads both weeks again`() = runTest {
        val backend = FoodBackend()
        val stores = stores(backend)
        stores.plan.reload()
        advanceUntilIdle()
        val before = backend.server.count("GET /api/week")
        stores.refreshFor("week")
        advanceUntilIdle()
        assertEquals(before * 2, backend.server.count("GET /api/week"))
    }
}
