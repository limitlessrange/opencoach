package dev.opencoach.mobile.ui

import dev.opencoach.mobile.api.OpenCoachApi
import dev.opencoach.mobile.auth.InMemoryTokenStore
import dev.opencoach.mobile.push.PushPermission
import dev.opencoach.mobile.settings.AppSettings
import dev.opencoach.mobile.settings.InMemoryStore
import dev.opencoach.mobile.ui.snapshot.Snapshots
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * ADR 0050 A4 through the REAL wiring of [AppHost] (no copy of it in the test): another server address hands the leaver the old address and the
 * old login, and an attempt's cleanup runs with the server and login the attempt began with, not the app's of the moment. The clients of the
 * cleanup are recorded by `pushApiWith`; everything else is the host's own.
 */
class AppHostPushWiringTest {
    private val row = """{"id":"13","label":"iPhone · app","enabled":true,"createdAt":"2026-12-23T10:00:00Z","lastSuccessAt":null,"lastFailureAt":null}"""
    private val routes = mapOf(
        "/api/notifications/app-push" to """{"relay":"https://push.opencoach.nl"}""",
        "POST /api/notifications/devices" to "201 $row",
        "POST /api/notifications/devices/13/test" to """{"ok":true,"status":201,"reason":null}""",
        "DELETE /api/notifications/devices/13" to "204 ",
    )

    private class Wiring(routes: Map<String, String>, gates: Map<String, CompletableDeferred<Unit>> = emptyMap()) {
        val tokens = InMemoryTokenStore().also { it.useServer("http://fixtures"); it.set("tok-old") }
        val settings = AppSettings(InMemoryStore(mapOf(AppSettings.SERVER_URL to "http://fixtures", AppSettings.LANG to "nl")), tokens)
        val asked = mutableListOf<Pair<String, String?>>()
        val writes = mutableListOf<String>()
        val host = AppHost(
            settings, { OpenCoachApi(it, Snapshots.fixtureClient("adr-t4-morning-healing", routes = routes, gates = gates, writes = writes)) },
            CoroutineScope(Dispatchers.Unconfined), tokens = tokens,
            pushApiWith = { server, token ->
                synchronized(asked) { asked += server to token }
                OpenCoachApi(server, Snapshots.fixtureClient("adr-t4-morning-healing", routes = routes, writes = writes))
            },
        )

        fun asked() = synchronized(asked) { asked.toList() }
    }

    @Test
    fun `another server address leaves the old address with the old login through the host`() = runBlocking {
        val w = Wiring(routes)
        w.host.pushMemory.on = true
        w.host.pushMemory.deviceId = "13"
        w.host.pushMemory.token = "aa11"
        w.host.devicePush.target = FakeDevicePush(permission = PushPermission.ALLOWED)
        assertTrue(w.settings.setServerUrl("http://other:8080"))
        withTimeout(10_000) { while (w.asked().isEmpty()) delay(10) }
        assertEquals(listOf("http://fixtures" to "tok-old"), w.asked())
        withTimeout(10_000) { while (synchronized(w.writes) { w.writes.none { it.startsWith("DELETE /api/notifications/devices/13") } }) delay(10) }
        assertEquals(null, w.host.pushMemory.deviceId, "what is local ended at once")
    }

    @Test
    fun `a row made after another server and login took over is deleted with the address and login of the tap`() = runBlocking {
        val gate = CompletableDeferred<Unit>()
        val w = Wiring(routes, gates = mapOf("/api/notifications/devices" to gate))
        w.host.devicePush.target = FakeDevicePush(permission = PushPermission.ALLOWED)
        val push = w.host.stores.push
        push.turnOn()
        withTimeout(10_000) { while (push.state.value.relay != dev.opencoach.mobile.push.RelayState.AVAILABLE) delay(10) }
        delay(300)
        assertTrue(synchronized(w.writes) { w.writes.none { it.startsWith("POST /api/notifications/devices ") } }, "the POST is held")
        // The person is on another server with another login by the time the POST answers.
        assertTrue(w.settings.setServerUrl("http://other:8080"))
        w.tokens.set("tok-new")
        assertTrue(w.host.stores.push !== push, "the stores of the old server are replaced and their attempt stopped")
        gate.complete(Unit)
        withTimeout(10_000) { while (synchronized(w.writes) { w.writes.none { it.startsWith("DELETE /api/notifications/devices/13") } }) delay(10) }
        assertEquals(listOf("http://fixtures" to "tok-old"), w.asked(), "the cleanup used the server and the login the tap began with")
    }
}
