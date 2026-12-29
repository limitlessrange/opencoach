package dev.opencoach.mobile

import dev.opencoach.mobile.api.ApiException
import dev.opencoach.mobile.api.EnergyCategories
import dev.opencoach.mobile.api.EnergyIcon
import dev.opencoach.mobile.api.EnergyOwnCategory
import dev.opencoach.mobile.api.OpenCoachApi
import dev.opencoach.mobile.i18n.Lang
import dev.opencoach.mobile.state.EnergyOwnForm
import dev.opencoach.mobile.state.EnergyOwnStore
import dev.opencoach.mobile.state.LoadState
import dev.opencoach.mobile.state.OwnProblem
import dev.opencoach.mobile.text.OwnActivitiesModel
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockEngineConfig
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * #94 (p1-app-rulings): the own Energie activities in Instellingen. The category bodies are the ADR 0034 fixture
 * (`{"fixed": [...], "own": [{"id": 3, "name": "Wandelen", "icon": "WALK"}], "ownMax": 5}`).
 */
@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class EnergyOwnStoreTest {
    private val fixed = """["VISIT","GROCERIES","THERAPY","NAP","REST","SCREEN"]"""
    private fun own(vararg o: String) = """{"fixed": $fixed, "own": [${o.joinToString(",")}], "ownMax": 5}"""
    private val walk = """{"id": 3, "name": "Wandelen", "icon": "WALK"}"""
    private val garden = """{"id": 4, "name": "Tuinieren", "icon": "PLANT"}"""

    private class Server(answers: Map<String, Pair<Int, String>>) {
        val answers = answers.toMutableMap()
        val log = ConcurrentLog<String>()
        val delays = mutableMapOf<String, Long>()
        fun api(scope: TestScope) = OpenCoachApi(
            "http://stub",
            HttpClient(MockEngine(MockEngineConfig().apply {
                dispatcher = StandardTestDispatcher(scope.testScheduler)
                addHandler { req ->
                    val line = "${req.method.value} ${req.url.encodedPath}"
                    log += line
                    val hit = this@Server.answers[line] ?: (200 to "{}")
                    this@Server.delays[line]?.let { kotlinx.coroutines.delay(it) }
                    if (hit.first == 0) throw IllegalStateException("offline")
                    if (hit.first == 204) respond("", HttpStatusCode.NoContent)
                    else respond(hit.second, HttpStatusCode.fromValue(hit.first), headersOf(HttpHeaders.ContentType, "application/json"))
                }
            })),
        )
        fun count(line: String) = log.toList().count { it == line }
    }

    private class Rig(val server: Server, val store: EnergyOwnStore, val lists: MutableList<EnergyCategories>, val consent: IntArray)

    private fun TestScope.rig(vararg answers: Pair<String, Pair<Int, String>>): Rig {
        val server = Server(answers.toMap())
        val lists = mutableListOf<EnergyCategories>()
        val consent = intArrayOf(0)
        val store = EnergyOwnStore(this, server.api(this), onList = { lists += it }, onConsentRequired = { consent[0]++ })
        return Rig(server, store, lists, consent)
    }

    private fun Rig.shown(): List<Int>? = ((store.list.state.value as? LoadState.Data)?.value)?.own?.map { it.id }

    private val getList = "GET /api/energy/categories"

    @Test
    fun `the answer of a create is the new list and sends no read after it`() = runTest {
        val r = rig(getList to (200 to own(walk)), "POST /api/energy/categories" to (201 to garden))
        r.store.open(); advanceUntilIdle()
        assertEquals(listOf(3), r.shown())
        r.store.create("Tuinieren", EnergyIcon.PLANT)
        advanceUntilIdle()
        assertEquals(listOf(3, 4), r.shown())
        assertEquals(1, r.server.count(getList), "no follow-up read")
        assertEquals(listOf(3, 4), r.lists.last().own.map { it.id }, "the day's grid is told the new list")
    }

    @Test
    fun `an update replaces the row and a delete takes it away`() = runTest {
        val r = rig(
            getList to (200 to own(walk, garden)),
            "PUT /api/energy/categories/3" to (200 to """{"id": 3, "name": "Rennen", "icon": "SPORT"}"""),
            "DELETE /api/energy/categories/4" to (204 to ""),
        )
        r.store.open(); advanceUntilIdle()
        r.store.update(3, "Rennen", EnergyIcon.SPORT)
        assertEquals("Rennen", (r.store.list.state.value as LoadState.Data).value.own.first { it.id == 3 }.name)
        r.store.delete(4)
        assertEquals(listOf(3), r.shown())
        assertEquals(1, r.server.count(getList))
    }

    @Test
    fun `a stale read answering after a write does not bring the row back`() = runTest {
        val r = rig(getList to (200 to own(walk, garden)), "DELETE /api/energy/categories/4" to (204 to ""))
        r.store.open(); advanceUntilIdle()
        assertEquals(listOf(3, 4), r.shown())
        r.server.delays[getList] = 500
        r.store.list.reload()        // a read under way, it will say both rows ...
        launch { r.store.delete(4) } // ... and the write answers first
        advanceUntilIdle()
        assertEquals(listOf(3), r.shown(), "the older read's answer (both rows) never lands")
    }

    @Test
    fun `a failed write sends one read and throws on`() = runTest {
        val r = rig(getList to (200 to own(walk)), "POST /api/energy/categories" to (500 to "{}"))
        r.store.open(); advanceUntilIdle()
        assertFailsWith<ApiException> { r.store.create("Tuinieren", EnergyIcon.PLANT) }
        advanceUntilIdle()
        assertEquals(2, r.server.count(getList), "one read after the failure")
        assertEquals(0, r.consent[0])
        assertEquals(listOf(3), r.shown())
    }

    @Test
    fun `when the read after a failed write fails too the list stays and the next opening reads it again`() = runTest {
        val r = rig(getList to (200 to own(walk)), "POST /api/energy/categories" to (500 to "{}"))
        r.store.open(); advanceUntilIdle()
        r.server.answers[getList] = 500 to "{}"
        assertFailsWith<ApiException> { r.store.create("Tuinieren", EnergyIcon.PLANT) }
        advanceUntilIdle()
        assertEquals(listOf(3), r.shown(), "a failed read keeps the list")
        r.store.open(); advanceUntilIdle()
        assertEquals(3, r.server.count(getList), "opened again within half a minute: read again")
        assertEquals(listOf(3), r.shown(), "still offline: the list is kept, no error page in its place")
        // The server had stored it before the connection broke.
        r.server.answers[getList] = 200 to own(walk, garden)
        r.store.open(); advanceUntilIdle()
        assertEquals(listOf(3, 4), r.shown())
        r.store.open(); advanceUntilIdle()
        assertEquals(4, r.server.count(getList), "right again: no more reads")
    }

    @Test
    fun `t22 the list answered yesterday stays when a write after midnight and its re-read fail`() = runTest {
        val dayMs = 86_400_000L
        var now = 10 * dayMs - 60_000L
        val server = Server(mapOf(getList to (200 to own(walk)), "POST /api/energy/categories" to (500 to "{}")))
        val store = EnergyOwnStore(this, server.api(this), nowMs = { now }, dayOf = { it.floorDiv(dayMs) })
        store.open(); advanceUntilIdle()
        now += 6 * 60_000L // 00:05
        server.answers[getList] = 500 to "{}"
        assertFailsWith<ApiException> { store.create("Tuinieren", EnergyIcon.PLANT) }
        advanceUntilIdle()
        assertEquals(listOf(3), (store.list.state.value as? LoadState.Data)?.value?.own?.map { it.id }, "one failed write does not wipe the list")
    }

    /** The second write puts its row in the OLD list: that is not a new list from the server. */
    @Test
    fun `a write that works does not end the read a failed write still owes`() = runTest {
        val r = rig(getList to (200 to own(walk)), "POST /api/energy/categories" to (500 to "{}"))
        r.store.open(); advanceUntilIdle()
        r.server.answers[getList] = 500 to "{}"
        assertFailsWith<ApiException> { r.store.create("Tuinieren", EnergyIcon.PLANT) }
        advanceUntilIdle()
        val swim = """{"id":5,"name":"Zwemmen","icon":"WALK"}"""
        r.server.answers["POST /api/energy/categories"] = 201 to swim
        r.store.create("Zwemmen", EnergyIcon.WALK); advanceUntilIdle()
        assertEquals(listOf(3, 5), r.shown())
        r.server.answers[getList] = 200 to own(walk, garden, swim)
        r.store.open(); advanceUntilIdle()
        assertEquals(listOf(3, 4, 5), r.shown(), "the first one was stored after all")
    }

    @Test
    fun `a write that works while the read of a failed write is still on its way does not end it either`() = runTest {
        val r = rig(getList to (200 to own(walk)), "POST /api/energy/categories" to (500 to "{}"))
        r.store.open(); advanceUntilIdle()
        r.server.delays[getList] = 500
        r.server.answers[getList] = 200 to own(walk, garden)
        assertFailsWith<ApiException> { r.store.create("Tuinieren", EnergyIcon.PLANT) }
        r.server.answers["POST /api/energy/categories"] = 201 to """{"id":5,"name":"Zwemmen","icon":"WALK"}"""
        r.store.create("Zwemmen", EnergyIcon.WALK); advanceUntilIdle()
        assertEquals(listOf(3, 5), r.shown(), "the older read does not land over the new row")
        r.server.answers[getList] = 200 to own(walk, garden, """{"id":5,"name":"Zwemmen","icon":"WALK"}""")
        r.store.open(); advanceUntilIdle()
        assertEquals(listOf(3, 4, 5), r.shown())
    }

    @Test
    fun `a 409 without consent calls the consent road`() = runTest {
        val r = rig(getList to (200 to own(walk)), "POST /api/energy/categories" to (409 to """{"code":"ENERGY_CONSENT_REQUIRED"}"""))
        r.store.open(); advanceUntilIdle()
        assertFailsWith<ApiException> { r.store.create("Tuinieren", EnergyIcon.PLANT) }
        assertEquals(1, r.consent[0])
    }

    @Test
    fun `the day's grid takes a new list at once and drops a read that started before it`() = runTest {
        val r = rig(getList to (200 to own(walk, garden)))
        r.server.delays[getList] = 500
        val day = dev.opencoach.mobile.state.EnergyDayStore(this, r.server.api(this), null, false)
        day.loadCategories()          // a read under way: it will say both rows
        day.adoptCategories(EnergyCategories(own = listOf(EnergyOwnCategory(3, "Wandelen", EnergyIcon.WALK))))
        advanceUntilIdle()
        assertEquals(listOf(3), day.categories.value?.own?.map { it.id }, "the older read's answer never lands")
    }

    // ---- the form ----

    private fun TestScope.form(r: Rig, opening: EnergyOwnCategory? = null) = EnergyOwnForm(this, r.store, opening)

    @Test
    fun `a form with no name and no picture says both and sends nothing`() = runTest {
        val r = rig(getList to (200 to own(walk)))
        val f = form(r)
        var done = 0
        f.save { done++ }
        advanceUntilIdle()
        assertEquals(setOf(OwnProblem.NAME, OwnProblem.ICON), f.problems.value)
        assertEquals(0, done)
        assertEquals(0, r.server.log.toList().size, "nothing sent")
        f.setName("Tuinieren")
        assertEquals(setOf(OwnProblem.ICON), f.problems.value, "typing clears the name's line only")
        f.setIcon(EnergyIcon.PLANT)
        assertEquals(emptySet(), f.problems.value)
    }

    @Test
    fun `a picture with a blank name says the name is missing and sends nothing`() = runTest {
        val r = rig(getList to (200 to own(walk)))
        val f = form(r)
        f.setName("   "); f.setIcon(EnergyIcon.PLANT)
        var done = 0
        f.save { done++ }
        advanceUntilIdle()
        assertEquals(setOf(OwnProblem.NAME), f.problems.value)
        assertEquals(0, r.server.log.toList().size, "nothing sent")
        assertEquals(0, done)
    }

    @Test
    fun `a name that exists and the limit sit under their fields`() = runTest {
        val r = rig(getList to (200 to own(walk)), "POST /api/energy/categories" to (409 to """{"code":"CATEGORY_EXISTS"}"""))
        val f = form(r)
        f.setName("Wandelen"); f.setIcon(EnergyIcon.WALK)
        var done = 0
        f.save { done++ }
        advanceUntilIdle()
        assertEquals(setOf(OwnProblem.EXISTS), f.problems.value)
        assertEquals("Wandelen", f.name.value, "what was typed stays")
        assertEquals(0, done)
        r.server.answers["POST /api/energy/categories"] = 409 to """{"code":"CATEGORY_LIMIT"}"""
        f.save { done++ }
        advanceUntilIdle()
        assertEquals(setOf(OwnProblem.LIMIT), f.problems.value)
    }

    @Test
    fun `a refused name from the server is the name's line and a refused icon the icon's`() = runTest {
        val r = rig(getList to (200 to own(walk)), "POST /api/energy/categories" to (400 to """{"code":"CATEGORY_INVALID","field":"icon"}"""))
        val f = form(r)
        f.setName("Tuinieren"); f.setIcon(EnergyIcon.PLANT)
        f.save { }
        advanceUntilIdle()
        assertEquals(setOf(OwnProblem.ICON), f.problems.value)
        r.server.answers["POST /api/energy/categories"] = 400 to """{"code":"CATEGORY_INVALID","field":"name"}"""
        f.save { }
        advanceUntilIdle()
        assertEquals(setOf(OwnProblem.NAME), f.problems.value)
    }

    @Test
    fun `no connection keeps the page and what was typed and reads the list once`() = runTest {
        val r = rig(getList to (200 to own(walk)), "POST /api/energy/categories" to (0 to ""))
        r.store.open(); advanceUntilIdle()
        val f = form(r)
        f.setName("Tuinieren"); f.setIcon(EnergyIcon.PLANT)
        var done = 0
        f.save { done++ }
        advanceUntilIdle()
        assertEquals(setOf(OwnProblem.FAILED), f.problems.value)
        assertEquals(0, done)
        assertEquals("Tuinieren", f.name.value)
        assertEquals(2, r.server.count(getList))
    }

    @Test
    fun `a category removed on another device closes the page and reads the list again`() = runTest {
        val r = rig(getList to (200 to own(walk)), "PUT /api/energy/categories/3" to (404 to """{"code":"CATEGORY_NOT_FOUND"}"""))
        r.store.open(); advanceUntilIdle()
        val f = form(r, EnergyOwnCategory(3, "Wandelen", EnergyIcon.WALK))
        f.setName("Lopen")
        var done = 0
        f.save { done++ }
        advanceUntilIdle()
        assertEquals(1, done, "the page closes")
        assertEquals(2, r.server.count(getList), "and the list is read again")
    }

    @Test
    fun `a delete that finds nothing closes the page and one that fails keeps it`() = runTest {
        val r = rig(getList to (200 to own(walk)), "DELETE /api/energy/categories/3" to (404 to """{"code":"CATEGORY_NOT_FOUND"}"""))
        r.store.open(); advanceUntilIdle()
        val f = form(r, EnergyOwnCategory(3, "Wandelen", EnergyIcon.WALK))
        var done = 0
        f.delete { done++ }
        advanceUntilIdle()
        assertEquals(1, done)
        r.server.answers["DELETE /api/energy/categories/3"] = 500 to "{}"
        f.delete { done++ }
        advanceUntilIdle()
        assertEquals(1, done, "a failed delete does not close")
        assertEquals(setOf(OwnProblem.FAILED), f.problems.value)
    }

    @Test
    fun `a save refused for missing consent leaves the page and asks Functies to read again`() = runTest {
        val r = rig(getList to (200 to own(walk)), "PUT /api/energy/categories/3" to (409 to """{"code":"ENERGY_CONSENT_REQUIRED"}"""))
        r.store.open(); advanceUntilIdle()
        val f = form(r, EnergyOwnCategory(3, "Wandelen", EnergyIcon.WALK))
        f.setName("Lopen")
        var done = 0
        f.save { done++ }
        advanceUntilIdle()
        assertEquals(1, done, "the page closes")
        assertEquals(1, r.consent[0], "the functions are read again")
        assertTrue(f.problems.value.isEmpty(), "no saving-failed line on a page that is going")
    }

    @Test
    fun `a delete refused for missing consent leaves the page`() = runTest {
        val r = rig(getList to (200 to own(walk)), "DELETE /api/energy/categories/3" to (409 to """{"code":"ENERGY_CONSENT_REQUIRED"}"""))
        r.store.open(); advanceUntilIdle()
        val f = form(r, EnergyOwnCategory(3, "Wandelen", EnergyIcon.WALK))
        var done = 0
        f.delete { done++ }
        advanceUntilIdle()
        assertEquals(1, done)
        assertEquals(1, r.consent[0])
    }

    @Test
    fun `a failed delete calls onFailed and not onDone`() = runTest {
        val r = rig(getList to (200 to own(walk)), "DELETE /api/energy/categories/3" to (500 to "{}"))
        r.store.open(); advanceUntilIdle()
        val f = form(r, EnergyOwnCategory(3, "Wandelen", EnergyIcon.WALK))
        var done = 0
        var failed = 0
        f.delete(onFailed = { failed++ }, onDone = { done++ })
        advanceUntilIdle()
        assertEquals(0, done)
        assertEquals(1, failed)
    }

    @Test
    fun `a category made from the day's grid reaches Instellingen's list and beats a read in flight`() = runTest {
        val r = rig(getList to (200 to own(walk)), "POST /api/energy/categories" to (200 to garden))
        val day = dev.opencoach.mobile.state.EnergyDayStore(this, r.server.api(this), null, false, onCategoryCreated = { r.store.adoptFromDay(it) })
        day.loadCategories(); advanceUntilIdle()
        r.server.delays[getList] = 500
        day.loadCategories() // a read under way that does not know the new category
        day.createCategory("Tuinieren", EnergyIcon.PLANT)
        advanceUntilIdle()
        assertTrue(4 in (day.categories.value?.own?.map { it.id } ?: emptyList()), "the grid keeps the new category")
        assertEquals(listOf(3, 4), r.shown(), "Instellingen's list has it at once")
        assertEquals(2, r.server.count(getList), "without a read of its own")
    }

    @Test
    fun `a category made from a grid that never had the list makes Instellingen read it`() = runTest {
        val r = rig(getList to (500 to "{}"), "POST /api/energy/categories" to (200 to garden))
        val day = dev.opencoach.mobile.state.EnergyDayStore(this, r.server.api(this), null, false, onCategoryCreated = { r.store.adoptFromDay(it) })
        day.loadCategories(); advanceUntilIdle()
        r.server.answers[getList] = 200 to own(walk, garden)
        day.createCategory("Tuinieren", EnergyIcon.PLANT)
        advanceUntilIdle()
        assertEquals(listOf(3, 4), r.shown(), "all of them, not only the new one (the limit of five counts on it)")
    }

    @Test
    fun `an existing one opens clean and is dirty only after a change`() = runTest {
        val r = rig()
        val f = form(r, EnergyOwnCategory(3, "Wandelen", EnergyIcon.WALK))
        assertFalse(f.dirty.value)
        f.setName("Lopen")
        assertTrue(f.dirty.value)
        f.setName("Wandelen")
        assertFalse(f.dirty.value, "back to what it was")
    }

    @Test
    fun `a demo server refusing the write is its own line`() = runTest {
        val r = rig(getList to (200 to own(walk)), "POST /api/energy/categories" to (403 to """{"code":"DEMO_READ_ONLY"}"""))
        val f = form(r)
        f.setName("Tuinieren"); f.setIcon(EnergyIcon.PLANT)
        f.save { }
        advanceUntilIdle()
        assertEquals(setOf(OwnProblem.DEMO), f.problems.value)
    }

    // ---- the list's states ----

    private val five = EnergyCategories(own = (1..5).map { EnergyOwnCategory(it, "A$it", EnergyIcon.STAR) })

    @Test
    fun `the list is the header alone while loading and counts once it is read`() {
        val loading = OwnActivitiesModel.of(null, Lang.NL)
        assertEquals("Eigen activiteiten", loading.header)
        assertTrue(loading.rows.isEmpty() && !loading.showAdd && !loading.showLimit)
        val none = OwnActivitiesModel.of(EnergyCategories(), Lang.NL)
        assertEquals("Eigen activiteiten · 0 van 5", none.header)
        assertTrue(none.showAdd && !none.showLimit && none.rows.isEmpty())
        val two = OwnActivitiesModel.of(EnergyCategories(own = five.own.take(2)), Lang.EN)
        assertEquals("Own activities · 2 of 5", two.header)
        assertEquals(listOf(1, 2), two.rows.map { it.id })
        assertTrue(two.showAdd)
    }

    @Test
    fun `at five the add row goes and the limit sentence comes`() {
        val m = OwnActivitiesModel.of(five, Lang.NL)
        assertEquals("Eigen activiteiten · 5 van 5", m.header)
        assertTrue(!m.showAdd && m.showLimit)
        assertEquals(5, m.rows.size)
        val four = OwnActivitiesModel.of(EnergyCategories(own = five.own.take(4)), Lang.NL)
        assertTrue(four.showAdd && !four.showLimit)
    }
}
