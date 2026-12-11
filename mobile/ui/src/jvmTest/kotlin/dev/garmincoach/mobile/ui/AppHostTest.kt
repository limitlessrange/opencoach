package dev.garmincoach.mobile.ui

import dev.garmincoach.mobile.api.GarminCoachApi
import dev.garmincoach.mobile.settings.AppSettings
import dev.garmincoach.mobile.settings.InMemoryStore
import dev.garmincoach.mobile.ui.snapshot.Snapshots
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlin.test.Test
import kotlin.test.assertNotSame
import kotlin.test.assertSame

/** Design v4 D19 / shell spike check 1: the stores live outside every composition and survive screens coming and going. */
class AppHostTest {
    private fun host(): AppHost {
        val settings = AppSettings(InMemoryStore(mapOf(AppSettings.SERVER_URL to "http://fixtures")))
        return AppHost(settings, { GarminCoachApi(it, Snapshots.fixtureClient("adr-t4-morning-healing")) }, CoroutineScope(Dispatchers.Unconfined))
    }

    @Test
    fun `every screen of the process gets the same stores`() {
        val h = host()
        assertSame(h.stores, h.stores)
        assertSame(h.stores.today, h.stores.today)
    }

    @Test
    fun `a new login generation gets new stores`() {
        val h = host()
        val before = h.stores
        h.auth.onUnauthenticated()
        assertNotSame(before, h.stores)
    }

    // ADR 0033 E58 / A1: the native shell observes the switches of the CURRENT stores. A login, logout or server change builds a new
    // (all on) functions store; an observer bound to the old store would keep the previous person's tabs for the life of the process.
    @Test
    fun `the active functions flow follows the new stores after a new login generation`() = kotlinx.coroutines.runBlocking {
        val settings = AppSettings(InMemoryStore(mapOf(AppSettings.SERVER_URL to "http://fixtures")))
        val off = java.io.File(System.getProperty("gc.fixtures") ?: "../shared/src/commonTest/fixtures", "adr33-functions-off.json").readText()
        val h = AppHost(settings, { GarminCoachApi(it, Snapshots.fixtureClient("adr-t4-morning-healing", routes = mapOf("/api/functions" to off))) }, CoroutineScope(Dispatchers.Unconfined))
        val seen = mutableListOf<dev.garmincoach.mobile.state.ActiveFunctions>()
        val job = CoroutineScope(Dispatchers.Unconfined).launch { h.activeFunctions.collect { synchronized(seen) { seen += it } } }
        h.stores.functions.onForeground()
        kotlinx.coroutines.withTimeout(10_000) { while (synchronized(seen) { seen.lastOrNull()?.week } != false) kotlinx.coroutines.delay(10) }
        h.auth.onUnauthenticated()
        kotlinx.coroutines.withTimeout(10_000) { while (synchronized(seen) { seen.lastOrNull() } != dev.garmincoach.mobile.state.ActiveFunctions.ALL_ON) kotlinx.coroutines.delay(10) }
        job.cancel()
    }

    @Test
    fun `a new server address gets new stores`() {
        val h = host()
        val before = h.stores
        h.settings.setServerUrl("http://other:8080")
        assertNotSame(before, h.stores)
    }
}
