package dev.garmincoach.mobile

import dev.garmincoach.mobile.state.AppStores
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * ADR 0025 ruling A10 and the BODY_SPOT card: what a CHECKIN or BODY_SPOT card's `refresh` names is read again, hard. Every request is
 * answered with a 404 (the loaders fail quietly); what counts is which paths were asked.
 */
@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class CheckinRefreshTest {
    private fun kotlinx.coroutines.test.TestScope.stores(server: PlanServer) = AppStores(this, server.api(this), { "2026-12-01" }, { "nl" })

    private fun PlanServer.reads(path: String) = seen.count { it.method == "GET" && it.path == path }

    @Test
    fun `the checkin and today tokens read the status the chores and the readiness again`() = runTest {
        for (token in listOf("checkin", "today")) {
            val server = PlanServer { _, _, _, _ -> Answer(404, "{}") }
            val stores = stores(server)
            stores.refreshFor(token)
            advanceUntilIdle()
            assertEquals(1, server.reads("/api/status"), token)
            assertEquals(1, server.reads("/api/home"), token)
            assertEquals(1, server.reads("/api/dashboard"), token)
        }
    }

    @Test
    fun `the note token reads only the coach note again`() = runTest {
        val server = PlanServer { _, _, _, _ -> Answer(404, "{}") }
        val stores = stores(server)
        stores.refreshFor("note")
        advanceUntilIdle()
        assertEquals(1, server.reads("/api/coach/note"))
        assertEquals(0, server.reads("/api/status"))
        assertEquals(0, server.reads("/api/home"))
    }

    @Test
    fun `the journal token reads the Dagboek again and nothing else`() = runTest {
        val server = PlanServer { _, _, _, _ -> Answer(404, "{}") }
        val stores = stores(server)
        stores.refreshFor("journal")
        advanceUntilIdle()
        assertEquals(1, server.reads("/api/journal"), "ADR 0025 A11: a JOURNAL card re-reads the Dagboek")
        assertEquals(0, server.reads("/api/status"))
        assertTrue(server.seen.none { it.method != "GET" }, "refreshing only reads")
    }

    @Test
    fun `the body token reads the body log Vandaag Kracht the spot suggestions and the workouts again`() = runTest {
        val server = PlanServer { _, _, _, _ -> Answer(404, "{}") }
        val stores = stores(server)
        stores.body.part("linkerschouder")
        advanceUntilIdle()
        server.seen.clear()
        stores.refreshFor("body")
        advanceUntilIdle()
        // Dagboek's body log and Vandaag's chores both read the home.
        assertEquals(2, server.reads("/api/home"), "the body log and Vandaag read the home")
        assertEquals(1, server.reads("/api/status"))
        assertEquals(1, server.reads("/api/strength"), "Kracht's advice")
        assertEquals(1, server.reads("/api/body/suggestions"), "Voor je lichaam")
        assertEquals(1, server.reads("/api/body/suggestions/linkerschouder"), "the opened spot page is read again")
        assertEquals(1, server.reads("/api/workouts/templates"), "the workouts that load a spot")
        assertTrue(server.seen.none { it.method != "GET" }, "refreshing only reads")
    }
}
