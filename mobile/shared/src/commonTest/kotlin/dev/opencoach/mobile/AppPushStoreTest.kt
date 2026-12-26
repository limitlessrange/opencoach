package dev.opencoach.mobile

import dev.opencoach.mobile.api.NotificationDevice
import dev.opencoach.mobile.api.SubscribeInput
import dev.opencoach.mobile.api.SubscribeKeys
import dev.opencoach.mobile.auth.InMemoryTokenStore
import dev.opencoach.mobile.push.PushBlock
import dev.opencoach.mobile.push.PushKeys
import dev.opencoach.mobile.push.PushFailure
import dev.opencoach.mobile.push.PushRules
import dev.opencoach.mobile.settings.AppSettings
import dev.opencoach.mobile.state.AuthState
import dev.opencoach.mobile.state.AuthStore
import dev.opencoach.mobile.state.LoadState
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlin.test.assertNotNull
import dev.opencoach.mobile.push.PushLeaver
import dev.opencoach.mobile.push.PushMemory
import dev.opencoach.mobile.push.PushPermission
import dev.opencoach.mobile.push.PushPhase
import dev.opencoach.mobile.push.RelayState
import dev.opencoach.mobile.settings.InMemoryStore
import dev.opencoach.mobile.state.AppPushStore
import dev.opencoach.mobile.state.NotificationStore
import dev.opencoach.mobile.state.PushEnv
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * ADR 0050 A2 and A5 as the shared code lives them: the attempt (one at a time, 20 s from the person's answer, a failed attempt leaves no row),
 * what is asked before iOS is, and the start check's table row by row. A fake server and a fake phone answer; their logs are what was sent.
 */
@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class AppPushStoreTest {
    private class Rig(scope: TestScope, val server: FakeNotifyServer, val phone: FakePush = FakePush(), demo: Boolean = false) {
        /** The session's demo flag as the app holds it (a read of the session may set it). */
        var demoFlag = demo
        val values = InMemoryStore()
        val memory = PushMemory(values)

        /** The server address and the login of the moment, as [PushEnv] reads them (a test changes them between a tap and an answer). */
        var serverUrl = "https://old.example"
        var login: String? = "tok-old"

        /** The server and the login every cleanup client was made for. */
        val cleanupFor = mutableListOf<Pair<String, String?>>()

        /** The session's demo flag: known or not yet, and what a read of it answers. */
        var demoKnown = true
        var sessionDemo: suspend () -> Boolean? = { false }
        val notifications = NotificationStore(scope, server.api(scope), { "nl" }, now = { 1_796_205_600L })
        val leaver = PushLeaver(scope, phone, memory, { s, token -> cleanupFor += s to token; server.api(scope, token) })
        val push = AppPushStore(
            scope, server.api(scope), notifications,
            PushEnv(phone, memory, leaver, demo = { demoFlag }, server = { serverUrl }, token = { login }, demoKnown = { demoKnown }, readDemo = { sessionDemo() }),
            { "nl" },
        )
    }

    private fun TestScope.rig(server: FakeNotifyServer = FakeNotifyServer(), phone: FakePush = FakePush(), demo: Boolean = false) = Rig(this, server, phone, demo)

    private fun Rig.posts() = server.writes("POST", "/api/notifications/devices ")
    private fun Rig.tests() = server.writes("POST", "/api/notifications/devices/13/test")
    private fun Rig.deletes() = server.writes("DELETE", "/api/notifications/devices/")

    // ---- the tap ----

    @Test
    fun `a tap registers this phone and counts as on when the test is accepted`() = runTest {
        val r = rig()
        r.push.turnOn()
        assertEquals(PushPhase.BUSY, r.push.state.value.phase, "busy from the tap")
        advanceUntilIdle()
        val body = r.posts().single()
        assertTrue("\"endpoint\":\"https://push.opencoach.nl/v1/push/aa11\"" in body, body)
        assertTrue("\"label\":\"iPhone · app\"" in body, body)
        assertEquals(1, r.tests().size)
        val s = r.push.state.value
        assertEquals(PushPhase.IDLE, s.phase)
        assertTrue(s.on && s.justOn && s.wasOn)
        assertEquals("13", s.deviceId)
        assertEquals("aa11", r.memory.token)
    }

    @Test
    fun `the keys never reach the key-value store`() = runTest {
        val r = rig()
        r.push.turnOn()
        advanceUntilIdle()
        val stored = r.values.keys().mapNotNull { r.values.get(it) }
        assertTrue(stored.none { "pub-1" in it || "sec-1" in it }, "no key in $stored")
        assertEquals("PushKeys(p256dh=***, auth=***)", PushKeys("pub-1", "sec-1").toString())
    }

    @Test
    fun `two taps make one attempt`() = runTest {
        val r = rig()
        r.push.turnOn()
        r.push.turnOn()
        advanceUntilIdle()
        assertEquals(1, r.posts().size, "the second tap, while busy, started nothing")
        assertEquals(1, r.phone.newKeysCalls, "one pair of keys")
        assertEquals(1, r.phone.asks)
    }

    @Test
    fun `iOS is asked once and never for a refusal that is already known`() = runTest {
        val phone = FakePush().also { it.permission = PushPermission.REFUSED }
        val r = rig(phone = phone)
        r.push.turnOn()
        advanceUntilIdle()
        assertEquals(0, phone.asks)
        assertTrue(r.posts().isEmpty())
        assertEquals(PushPhase.IDLE, r.push.state.value.phase)
    }

    @Test
    fun `a refusal in the iOS question ends without a request`() = runTest {
        val phone = FakePush().also { it.allow = false }
        val r = rig(phone = phone)
        r.push.turnOn()
        advanceUntilIdle()
        assertEquals(1, phone.asks)
        assertEquals(PushPermission.REFUSED, r.push.state.value.permission)
        assertTrue(r.posts().isEmpty())
        assertFalse(r.push.state.value.on)
    }

    @Test
    fun `a demo gets no iOS question and no request`() = runTest {
        val r = rig(demo = true)
        r.push.turnOn()
        advanceUntilIdle()
        assertEquals(0, r.phone.asks)
        assertTrue(r.posts().isEmpty())
        assertEquals(PushPhase.IDLE, r.push.state.value.phase)
    }

    @Test
    fun `a server without relay gets no iOS question`() = runTest {
        val server = FakeNotifyServer().also { it.appPush = """{"relay":null}""" }
        val r = rig(server)
        r.push.turnOn()
        advanceUntilIdle()
        assertEquals(0, r.phone.asks)
        assertEquals(RelayState.NOT_SERVER, r.push.state.value.relay)
        assertTrue(r.posts().isEmpty())
    }

    @Test
    fun `an older server with a 404 is a server that cannot`() = runTest {
        val server = FakeNotifyServer().also { it.appPushStatus = 404 }
        val r = rig(server)
        r.push.turnOn()
        advanceUntilIdle()
        assertEquals(0, r.phone.asks)
        assertEquals(RelayState.NOT_SERVER, r.push.state.value.relay)
    }

    @Test
    fun `a server that cannot be reached says so and asks nothing`() = runTest {
        val server = FakeNotifyServer().also { it.network = true }
        val r = rig(server)
        r.push.turnOn()
        advanceUntilIdle()
        assertEquals(0, r.phone.asks)
        assertEquals(PushPhase.FAILED, r.push.state.value.phase)
        assertEquals(PushFailure.UNREACHABLE, r.push.state.value.failure)
    }

    @Test
    fun `a demo answer to the POST turns the block to demo and leaves no failure`() = runTest {
        val server = FakeNotifyServer().also { it.subscribeStatus = 403; it.subscribeCode = "DEMO_READ_ONLY" }
        val r = rig(server)
        r.push.turnOn()
        advanceUntilIdle()
        assertTrue(r.push.state.value.demo)
        assertEquals(PushPhase.IDLE, r.push.state.value.phase)
    }

    // ---- an attempt that does not work leaves nothing ----

    @Test
    fun `a test that is not accepted deletes the row the attempt made`() = runTest {
        val server = FakeNotifyServer().also { it.testAnswer = """{"ok":false,"status":403,"reason":"BadJwtToken"}""" }
        val r = rig(server)
        r.push.turnOn()
        advanceUntilIdle()
        assertEquals(PushPhase.FAILED, r.push.state.value.phase)
        assertEquals(PushFailure.GENERIC, r.push.state.value.failure)
        assertEquals(listOf("DELETE /api/notifications/devices/13"), r.deletes())
        assertNull(r.memory.deviceId)
        assertFalse(r.push.state.value.on)
        assertTrue(r.phone.forgets >= 1, "the keys of the failed attempt go")
    }

    @Test
    fun `a failing POST is a failure without a row`() = runTest {
        val server = FakeNotifyServer().also { it.subscribeStatus = 500 }
        val r = rig(server)
        r.push.turnOn()
        advanceUntilIdle()
        assertEquals(PushPhase.FAILED, r.push.state.value.phase)
        assertTrue(r.deletes().isEmpty())
    }

    @Test
    fun `no token from Apple is a failure`() = runTest {
        val phone = FakePush().also { it.token = null }
        val r = rig(phone = phone)
        r.push.turnOn()
        advanceUntilIdle()
        assertEquals(PushPhase.FAILED, r.push.state.value.phase)
        assertTrue(r.posts().isEmpty())
    }

    @Test
    fun `the twenty seconds count from the answer to iOS and not from the tap`() = runTest {
        val phone = FakePush().also { it.holdAsk = true }
        val r = rig(phone = phone)
        r.push.turnOn()
        runCurrent()
        advanceTimeBy(120_000)
        assertEquals(PushPhase.BUSY, r.push.state.value.phase, "the person is still reading the question")
        phone.answerAsk()
        advanceUntilIdle()
        assertTrue(r.push.state.value.on, "the attempt got its full time after the answer")
    }

    @Test
    fun `an attempt that is still waiting twenty seconds after the answer failed`() = runTest {
        val phone = FakePush().also { it.holdToken = true }
        val r = rig(phone = phone)
        r.push.turnOn()
        runCurrent()
        advanceTimeBy(19_000)
        assertEquals(PushPhase.BUSY, r.push.state.value.phase)
        advanceTimeBy(2_000)
        assertEquals(PushPhase.FAILED, r.push.state.value.phase)
        phone.answerToken()
        advanceUntilIdle()
        assertTrue(r.posts().isEmpty(), "a late token from Apple starts nothing")
        assertFalse(r.push.state.value.on)
    }

    @Test
    fun `a POST that answers after the twenty seconds is deleted and changes nothing`() = runTest {
        val server = FakeNotifyServer().also { it.hold("/api/notifications/devices") }
        val r = rig(server)
        r.push.turnOn()
        advanceTimeBy(21_000)
        assertEquals(PushPhase.FAILED, r.push.state.value.phase)
        server.release()
        advanceUntilIdle()
        assertEquals(listOf("DELETE /api/notifications/devices/13"), r.deletes())
        assertEquals(PushPhase.FAILED, r.push.state.value.phase)
        assertFalse(r.push.state.value.on)
        assertTrue(r.tests().isEmpty(), "no test notification for a row nobody asked for")
        assertNull(r.memory.deviceId)
    }

    @Test
    fun `a test that answers after the twenty seconds deletes the row the POST made`() = runTest {
        val server = FakeNotifyServer().also { it.hold("/api/notifications/devices/13/test") }
        val r = rig(server)
        r.push.turnOn()
        advanceTimeBy(21_000)
        assertEquals(PushPhase.FAILED, r.push.state.value.phase)
        assertEquals(listOf("DELETE /api/notifications/devices/13"), r.deletes())
        server.release()
        advanceUntilIdle()
        assertFalse(r.push.state.value.on)
        assertEquals(PushPhase.FAILED, r.push.state.value.phase)
    }

    // ---- leaving the page and the app ----

    @Test
    fun `a stopped attempt that Apple still answers leaves nothing on`() = runTest {
        val phone = FakePush().also { it.holdToken = true }
        val r = rig(phone = phone)
        r.push.turnOn()
        runCurrent()
        r.leaver.leave("http://stub", "tok-old")
        phone.answerToken()
        advanceUntilIdle()
        assertTrue(r.posts().isEmpty())
        assertFalse(r.push.state.value.on)
        assertEquals(PushPhase.IDLE, r.push.state.value.phase)
        assertNull(r.memory.deviceId)
    }

    @Test
    fun `an attempt goes on when the page is left`() = runTest {
        val r = rig()
        r.push.pageOpened()
        r.push.turnOn()
        r.push.pageClosed()
        advanceUntilIdle()
        assertTrue(r.push.state.value.on)
    }

    @Test
    fun `the sent sentence belongs to the visit that turned it on`() = runTest {
        val r = rig()
        r.push.turnOn()
        advanceUntilIdle()
        assertTrue(r.push.state.value.justOn)
        r.push.pageOpened()
        advanceUntilIdle()
        assertFalse(r.push.state.value.justOn)
        assertTrue(r.push.state.value.on)
    }

    // ---- a build without notifications ----

    @Test
    fun `a build without push asks nothing and is known at once`() = runTest {
        val r = rig(phone = FakePush(supported = false))
        r.push.refresh()
        advanceUntilIdle()
        assertTrue(r.push.known())
        assertTrue(r.server.log.isEmpty(), "no request for a state that cannot change: ${r.server.log}")
    }

    @Test
    fun `a build with push is not known before the relay and iOS answered`() = runTest {
        val r = rig()
        assertFalse(r.push.known())
        r.push.refresh()
        advanceUntilIdle()
        assertTrue(r.push.known())
    }

    // ---- the foreground and the iOS settings ----

    @Test
    fun `coming back allowed from our own button turns on by itself`() = runTest {
        val phone = FakePush().also { it.permission = PushPermission.REFUSED }
        val r = rig(phone = phone)
        r.push.refresh()
        advanceUntilIdle()
        r.push.openSettings()
        assertEquals(1, phone.settingsOpened)
        phone.permission = PushPermission.ALLOWED
        r.push.onForeground()
        advanceUntilIdle()
        assertTrue(r.push.state.value.on)
        assertEquals(0, phone.asks, "no iOS question follows")
    }

    @Test
    fun `coming back allowed without our button only shows the button`() = runTest {
        val phone = FakePush().also { it.permission = PushPermission.REFUSED }
        val r = rig(phone = phone)
        r.push.refresh()
        advanceUntilIdle()
        phone.permission = PushPermission.ALLOWED
        r.push.onForeground()
        advanceUntilIdle()
        assertTrue(r.posts().isEmpty())
        assertEquals(PushPermission.ALLOWED, r.push.state.value.permission)
        assertFalse(r.push.state.value.on)
    }

    @Test
    fun `coming back still refused does nothing`() = runTest {
        val phone = FakePush().also { it.permission = PushPermission.REFUSED }
        val r = rig(phone = phone)
        r.push.refresh()
        advanceUntilIdle()
        r.push.openSettings()
        r.push.onForeground()
        advanceUntilIdle()
        assertTrue(r.posts().isEmpty())
    }

    // ---- this phone's page ----

    @Test
    fun `removing this phone forgets the keys and the memory but not that it was on`() = runTest {
        val r = rig()
        r.push.turnOn()
        advanceUntilIdle()
        val before = r.phone.forgets
        r.push.removedHere()
        assertEquals(before + 1, r.phone.forgets)
        assertFalse(r.memory.on)
        assertNull(r.memory.deviceId)
        assertTrue(r.memory.wasOn)
    }

    // ---- A5: the start check, row by row ----

    private fun TestScope.onHere(id: String, token: String = "aa11", keys: PushKeys? = PushKeys("pub-1", "sec-1"), tune: (FakeNotifyServer, FakePush) -> Unit = { _, _ -> }): Rig {
        val server = FakeNotifyServer()
        val phone = FakePush().also { it.permission = PushPermission.ALLOWED; it.keys = keys }
        tune(server, phone)
        val r = Rig(this, server, phone)
        r.memory.on = true
        r.memory.deviceId = id
        r.memory.token = token
        r.memory.markWasOn()
        return r
    }

    @Test
    fun `the start check with the same token and on does nothing`() = runTest {
        val r = onHere("11")
        r.push.startCheck()
        advanceUntilIdle()
        assertTrue(r.posts().isEmpty())
        assertTrue(r.deletes().isEmpty())
        assertTrue(r.memory.on)
    }

    @Test
    fun `the start check with a changed token posts the new one and deletes the old row`() = runTest {
        val r = onHere("11") { _, phone -> phone.token = "bb22" }
        r.push.startCheck()
        advanceUntilIdle()
        val body = r.posts().single()
        assertTrue("/v1/push/bb22" in body, body)
        assertEquals(listOf("DELETE /api/notifications/devices/11"), r.deletes())
        val posted = r.server.log.indexOfFirst { it.startsWith("POST /api/notifications/devices ") }
        val deleted = r.server.log.indexOfFirst { it.startsWith("DELETE /api/notifications/devices/11") }
        assertTrue(posted in 0 until deleted, "the new row first, then the old one: ${r.server.log}")
        assertEquals("13", r.memory.deviceId)
        assertEquals("bb22", r.memory.token)
        assertTrue(r.memory.on)
    }

    @Test
    fun `the start check with a row that is off posts nothing`() = runTest {
        val r = onHere("12") { _, phone -> phone.token = "bb22" }
        r.push.startCheck()
        advanceUntilIdle()
        assertTrue(r.posts().isEmpty(), "a POST would turn it on again")
        assertTrue(r.deletes().isEmpty())
        assertEquals("12", r.memory.deviceId)
    }

    @Test
    fun `the start check with a row that is gone turns it off here`() = runTest {
        val r = onHere("99")
        r.push.startCheck()
        advanceUntilIdle()
        assertFalse(r.memory.on)
        assertNull(r.memory.deviceId)
        assertTrue(r.memory.wasOn)
        assertEquals(1, r.phone.forgets)
        assertTrue(r.posts().isEmpty())
    }

    @Test
    fun `the start check without a token from Apple does nothing`() = runTest {
        val r = onHere("11") { _, phone -> phone.token = null }
        r.push.startCheck()
        advanceUntilIdle()
        assertTrue(r.posts().isEmpty())
        assertTrue(r.memory.on)
        assertEquals(0, r.phone.forgets)
    }

    @Test
    fun `the start check with a list that cannot be read does nothing`() = runTest {
        val r = onHere("11")
        r.server.network = true
        r.push.startCheck()
        advanceUntilIdle()
        assertTrue(r.memory.on)
        assertEquals("11", r.memory.deviceId)
        assertEquals(0, r.phone.forgets)
    }

    @Test
    fun `the start check with on and no keys turns it off and removes the row`() = runTest {
        val r = onHere("11", keys = null)
        r.push.startCheck()
        advanceUntilIdle()
        assertFalse(r.memory.on)
        assertEquals(listOf("DELETE /api/notifications/devices/11"), r.deletes())
        assertTrue(r.posts().isEmpty())
    }

    @Test
    fun `the start check when it was never on makes no request`() = runTest {
        val r = rig()
        assertNull(r.push.startCheck())
        advanceUntilIdle()
        assertTrue(r.server.log.isEmpty())
    }

    @Test
    fun `the start check runs once per start`() = runTest {
        val r = onHere("11")
        r.push.startCheck()
        advanceUntilIdle()
        val first = r.server.log.size
        assertNull(r.push.startCheck())
        advanceUntilIdle()
        assertEquals(first, r.server.log.size)
    }

    // ---- M1: the list the page holds is right before the state flips ----

    private fun TestScope.watchBlocks(r: Rig): List<PushBlock> {
        val seen = mutableListOf<PushBlock>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            combine(r.push.state, r.notifications.devices.state) { s, d -> PushRules.block(r.push.inputs((d as? LoadState.Data)?.value, s)) }
                .collect { if (seen.lastOrNull() != it) seen += it }
        }
        return seen
    }

    private fun Rig.blockNow() = PushRules.block(push.inputs((notifications.devices.state.value as? LoadState.Data)?.value))
    private fun Rig.listedIds() = ((notifications.devices.state.value as? LoadState.Data)?.value ?: emptyList()).map { it.id }

    @Test
    fun `the block goes from busy to on with nothing between while the list still lacks the new row`() = runTest {
        val server = FakeNotifyServer().also { it.listsNewRow = false }
        val r = rig(server)
        r.notifications.devices.reload()
        advanceUntilIdle()
        val seen = watchBlocks(r)
        server.hold("/api/notifications/devices", "GET")
        r.push.turnOn()
        runCurrent()
        assertEquals(listOf(PushBlock.OFF_NEVER, PushBlock.BUSY, PushBlock.ON_SENT), seen.toList(), "the second GET is held; the old list had no row of this phone")
        assertTrue(r.push.state.value.listPending, "the read behind the attempt has not landed")
        server.release()
        advanceUntilIdle()
    }

    @Test
    fun `the block stays on when the read behind the attempt fails`() = runTest {
        val server = FakeNotifyServer().also { it.listsNewRow = false; it.deviceReadsBeforeFailing = 1 }
        val r = rig(server)
        r.notifications.devices.reload()
        advanceUntilIdle()
        r.push.turnOn()
        advanceUntilIdle()
        assertEquals(PushBlock.ON_SENT, r.blockNow(), "a failed second read keeps the list on show")
        assertTrue(r.notifications.devices.state.value is LoadState.Data)
        assertFalse(r.push.state.value.listPending, "a failed read has also ended its wait")
    }

    @Test
    fun `the row of a failed attempt leaves the list although the read behind it fails`() = runTest {
        val server = FakeNotifyServer().also { it.deviceReadsBeforeFailing = 2 }
        val r = rig(server)
        r.notifications.devices.reload()
        runCurrent()
        server.hold("/api/notifications/devices/13/test")
        r.push.turnOn()
        runCurrent()
        r.notifications.devices.reload()
        runCurrent()
        assertTrue("13" in r.listedIds(), "the page read the list while the test was out: this phone's row is in it")
        server.testAnswer = """{"ok":false,"status":403,"reason":"BadJwtToken"}"""
        server.release()
        runCurrent()
        assertEquals(PushPhase.FAILED, r.push.state.value.phase)
        assertEquals(listOf("11", "12"), r.listedIds(), "the third read failed: the list on show is the one without the deleted row")
    }

    @Test
    fun `the start check puts the new row in the list and drops the old one before the read behind it`() = runTest {
        val r = onHere("11") { server, phone -> phone.token = "bb22"; server.listsNewRow = false; server.deviceReadsBeforeFailing = 1 }
        r.push.startCheck()
        advanceUntilIdle()
        assertEquals(setOf("12", "13"), r.listedIds().toSet())
        assertEquals("13", r.push.state.value.deviceId)
    }

    @Test
    fun `the start check with a POST that fails changes nothing`() = runTest {
        val r = onHere("11") { server, phone -> phone.token = "bb22"; server.subscribeStatus = 500 }
        r.push.startCheck()
        advanceUntilIdle()
        assertEquals(1, r.posts().size)
        assertTrue(r.deletes().isEmpty())
        assertEquals("11", r.memory.deviceId)
        assertEquals("aa11", r.memory.token)
        assertTrue(r.memory.on)
        assertEquals(0, r.phone.forgets)
    }

    @Test
    fun `the start check with a POST that answers the same id deletes nothing`() = runTest {
        val r = onHere("11") { server, phone -> phone.token = "bb22"; server.subscribeId = "11" }
        r.push.startCheck()
        advanceUntilIdle()
        assertEquals(1, r.posts().size)
        assertTrue(r.deletes().isEmpty(), "the row that was posted is the old row")
        assertEquals("11", r.memory.deviceId)
        assertEquals("bb22", r.memory.token)
    }

    // ---- M2: the start check stops like an attempt ----

    @Test
    fun `a start check stopped while the list is read changes nothing`() = runTest {
        val r = onHere("11") { server, _ -> server.hold("/api/notifications/devices", "GET") }
        r.push.startCheck()
        runCurrent()
        r.leaver.leave(r.serverUrl, r.login)
        r.server.release()
        advanceUntilIdle()
        assertTrue(r.notifications.devices.state.value is LoadState.Loading, "the list it read is nobody's")
    }

    @Test
    fun `a start check stopped while it waits for Apple posts nothing`() = runTest {
        val r = onHere("11") { _, phone -> phone.token = "bb22"; phone.holdToken = true }
        r.push.startCheck()
        runCurrent()
        r.leaver.leave(r.serverUrl, r.login)
        r.phone.answerToken()
        advanceUntilIdle()
        assertTrue(r.posts().isEmpty())
    }

    @Test
    fun `a start check with no keys stopped while it waits for Apple deletes nothing`() = runTest {
        val r = onHere("11", keys = null) { _, phone -> phone.holdToken = true }
        r.push.startCheck()
        runCurrent()
        r.push.stop()
        r.phone.answerToken()
        advanceUntilIdle()
        assertTrue(r.deletes().isEmpty(), "a stopped check touches nothing after its stop")
        assertTrue(r.memory.deviceId != null, "and forgets nothing")
    }

    @Test
    fun `a start check stopped while it reads app-push posts nothing`() = runTest {
        val r = onHere("11") { server, phone -> phone.token = "bb22"; server.hold("/api/notifications/app-push") }
        r.push.startCheck()
        runCurrent()
        r.leaver.leave(r.serverUrl, r.login)
        r.server.release()
        advanceUntilIdle()
        assertTrue(r.posts().isEmpty())
    }

    @Test
    fun `a start check stopped after its POST deletes the row it made with the login it began with`() = runTest {
        val r = onHere("11") { server, phone -> phone.token = "bb22"; server.hold("/api/notifications/devices", "POST") }
        r.push.startCheck()
        runCurrent()
        r.leaver.leave("https://old.example", "tok-old")
        r.serverUrl = "https://new.example"
        r.login = "tok-new"
        r.server.release()
        advanceUntilIdle()
        assertEquals(listOf("DELETE /api/notifications/devices/11", "DELETE /api/notifications/devices/13"), r.deletes())
        assertEquals("https://old.example" to "tok-old", r.cleanupFor.last())
        assertNull(r.memory.deviceId, "what the way out cleared stays cleared")
    }

    @Test
    fun `a start check does not post when the person switched the row off meanwhile`() = runTest {
        val r = onHere("11") { _, phone -> phone.token = "bb22"; phone.holdToken = true }
        r.push.startCheck()
        runCurrent()
        r.notifications.devices.set(listOf(NotificationDevice("11", "iPhone · beginscherm", enabled = false)))
        r.phone.answerToken()
        advanceUntilIdle()
        assertTrue(r.posts().isEmpty(), "a POST would turn the row on again")
    }

    @Test
    fun `removing this phone stops a start check`() = runTest {
        val r = onHere("11") { _, phone -> phone.token = "bb22"; phone.holdToken = true }
        r.push.startCheck()
        runCurrent()
        r.push.removedHere()
        r.phone.answerToken()
        advanceUntilIdle()
        assertTrue(r.posts().isEmpty())
    }

    // ---- M3: an attempt keeps the server and the login it began with ----

    @Test
    fun `a POST that answers after another server and login took over is deleted at the old address with the old login`() = runTest {
        val r = rig()
        r.server.hold("/api/notifications/devices", "POST")
        r.push.turnOn()
        runCurrent()
        r.serverUrl = "https://new.example"
        r.login = "tok-new"
        r.push.stop()
        r.server.release()
        advanceUntilIdle()
        assertEquals(listOf("DELETE /api/notifications/devices/13"), r.deletes())
        assertEquals("https://old.example" to "tok-old", r.cleanupFor.last())
        assertEquals("Bearer tok-old", r.server.auth[r.server.log.indexOfFirst { it.startsWith("DELETE ") }])
    }

    // ---- M2/M3 on the real way out: logout and a 401 ----

    private class Wired(scope: TestScope, val server: FakeNotifyServer) {
        val phone = FakePush()
        val values = InMemoryStore(mapOf(AppSettings.SERVER_URL to "http://stub"))
        val tokens = InMemoryTokenStore().also { it.useServer("http://stub"); it.set("tok-1") }
        val settings = AppSettings(values, tokens)
        val memory = PushMemory(values)
        val leaver = PushLeaver(scope, phone, memory, { _, t -> server.api(scope, t) })
        val auth: AuthStore = AuthStore(
            scope, settings, tokens, { _ -> server.api(scope, tokens.get(), { auth.onUnauthenticated() }) },
            label = { "iPhone" }, initial = AuthState.Ready, sessionTimeoutMs = null, push = leaver,
        )
        val notifications = NotificationStore(scope, server.api(scope), { "nl" })
        val push = AppPushStore(
            scope, server.api(scope, tokens.get(), { auth.onUnauthenticated() }), notifications,
            PushEnv(phone, memory, leaver, server = { settings.serverUrl.value }, token = { tokens.get() }), { "nl" },
        )
    }

    @Test
    fun `a logout while the POST is in flight deletes the row it made with the login of the tap`() = runTest {
        val server = FakeNotifyServer()
        val w = Wired(this, server)
        server.hold("/api/notifications/devices", "POST")
        w.push.turnOn()
        runCurrent()
        w.auth.logout()
        runCurrent()
        assertEquals(1, w.phone.forgets, "the way out forgot the keys at once")
        server.release()
        advanceUntilIdle()
        assertEquals(listOf("DELETE /api/notifications/devices/13"), server.writes("DELETE", "/api/notifications/devices/"))
        assertEquals("Bearer tok-1", server.auth[server.log.indexOfFirst { it.startsWith("DELETE /api/notifications/devices/13") }])
        assertEquals(1, w.phone.forgets, "the late answer does not forget again")
        assertNull(w.memory.deviceId)
        assertEquals(PushPhase.IDLE, w.push.state.value.phase)
        assertTrue(w.auth.state.value is AuthState.LoginRequired)
    }

    @Test
    fun `a 401 on the POST leaves once`() = runTest {
        val server = FakeNotifyServer().also { it.subscribeStatus = 401; it.subscribeCode = "UNAUTHENTICATED" }
        val w = Wired(this, server)
        w.push.turnOn()
        advanceUntilIdle()
        assertTrue(w.auth.state.value is AuthState.LoginRequired)
        assertEquals(1, w.phone.forgets, "one way out: the keys went once")
        assertTrue(server.writes("DELETE", "/api/notifications/devices/").isEmpty())
        assertEquals(PushPhase.IDLE, w.push.state.value.phase, "no failure line on the login screen's way")
        assertTrue(w.leaver.leaving)
    }

    // ---- M4/S5: from the start of leaving nothing can be turned on ----

    @Test
    fun `from the start of leaving until the next login a tap does nothing`() = runTest {
        val r = rig()
        r.leaver.leave(r.serverUrl, r.login)
        r.push.turnOn()
        advanceUntilIdle()
        assertEquals(PushPhase.IDLE, r.push.state.value.phase)
        assertTrue(r.server.log.isEmpty(), "no request: ${r.server.log}")
        assertEquals(0, r.phone.asks)
        r.leaver.loggedIn()
        r.push.turnOn()
        advanceUntilIdle()
        assertTrue(r.push.state.value.on)
    }

    // ---- S1: an attempt cut off between the POST and the test ----

    private fun TestScope.cutOff(tune: (FakeNotifyServer, FakePush) -> Unit = { _, _ -> }): Rig {
        val server = FakeNotifyServer()
        val phone = FakePush().also { it.permission = PushPermission.ALLOWED; it.keys = PushKeys("pub-1", "sec-1") }
        tune(server, phone)
        val r = Rig(this, server, phone)
        r.memory.deviceId = "13"
        r.memory.token = "aa11"
        return r
    }

    @Test
    fun `the start check after a cut attempt deletes the half-made row and then forgets`() = runTest {
        val r = cutOff { server, _ -> server.hold("/api/notifications/devices/13", "DELETE") }
        assertNotNull(r.push.startCheck())
        runCurrent()
        assertEquals(listOf("DELETE /api/notifications/devices/13"), r.deletes())
        assertEquals(0, r.phone.forgets, "the row first, then the keys")
        r.server.release()
        advanceUntilIdle()
        assertEquals(1, r.phone.forgets)
        assertNull(r.memory.deviceId)
        assertNull(r.memory.token)
        assertTrue(r.posts().isEmpty(), "never a POST")
    }

    @Test
    fun `a cut attempt whose row cannot be reached is tried again at the next start`() = runTest {
        val r = cutOff { server, _ -> server.network = true }
        r.push.startCheck()
        advanceUntilIdle()
        assertEquals("13", r.memory.deviceId, "the row may still be on the server")
        assertEquals(0, r.phone.forgets)
    }

    // ---- S2: nothing of an earlier registration is destroyed before this attempt made keys ----

    @Test
    fun `a failure before the attempt made keys destroys nothing`() = runTest {
        val r = onHere("11") { _, phone -> phone.token = null }
        r.push.turnOn()
        advanceUntilIdle()
        assertEquals(PushPhase.FAILED, r.push.state.value.phase)
        assertEquals("11", r.memory.deviceId)
        assertEquals("aa11", r.memory.token)
        assertTrue(r.memory.on)
        assertEquals(0, r.phone.forgets)
        assertNotNull(r.phone.keys)
        assertTrue(r.deletes().isEmpty())
    }

    @Test
    fun `a POST with another id deletes the old row so there is one row for this phone`() = runTest {
        val r = onHere("11") { _, phone -> phone.token = "bb22" }
        r.notifications.devices.reload()
        advanceUntilIdle()
        r.push.turnOn()
        advanceUntilIdle()
        assertEquals(listOf("DELETE /api/notifications/devices/11"), r.deletes())
        assertEquals("13", r.memory.deviceId)
        assertTrue(r.memory.on)
        assertEquals(setOf("12", "13"), r.listedIds().toSet())
    }

    @Test
    fun `this phone keeps a row in the list while its new row waits for the test and it says off until then`() = runTest {
        val r = onHere("11") { server, phone -> phone.token = "bb22"; server.hold("/api/notifications/devices/13/test", "POST") }
        r.notifications.devices.reload()
        advanceUntilIdle()
        r.push.turnOn()
        runCurrent()
        val rows = (r.notifications.devices.state.value as LoadState.Data).value
        assertEquals(setOf("12", "13"), rows.map { it.id }.toSet(), "the old row went and the new one took its place")
        assertFalse(rows.first { it.id == "13" }.enabled, "no 'on' before the test was accepted")
        r.server.release()
        advanceUntilIdle()
        assertTrue(r.push.state.value.on)
    }

    @Test
    fun `a POST that answers the id already remembered deletes nothing`() = runTest {
        val r = onHere("11") { s, phone -> phone.token = "bb22"; s.subscribeId = "11" }
        r.push.turnOn()
        advanceUntilIdle()
        assertTrue(r.deletes().isEmpty(), "the row of the POST is the old row")
        assertEquals("11", r.memory.deviceId)
        assertTrue(r.push.state.value.on)
        assertEquals(PushPhase.IDLE, r.push.state.value.phase)
    }

    @Test
    fun `a failure after keys were made also deletes the old row and its keys go`() = runTest {
        val r = onHere("11") { server, phone -> phone.token = "bb22"; server.subscribeStatus = 500 }
        r.push.turnOn()
        advanceUntilIdle()
        assertEquals(PushPhase.FAILED, r.push.state.value.phase)
        assertEquals(listOf("DELETE /api/notifications/devices/11"), r.deletes(), "its keys were replaced: it can't be read any more")
        assertNull(r.memory.deviceId)
        assertFalse(r.memory.on)
        assertEquals(1, r.phone.forgets)
    }

    // ---- a row that could not be deleted is not forgotten ----

    @Test
    fun `a failed attempt whose row cannot be deleted keeps the id without keys and the next start deletes it`() = runTest {
        val server = FakeNotifyServer().also { it.testStatus = 500; it.deleteStatus = 500 }
        val r = rig(server)
        r.push.turnOn()
        advanceUntilIdle()
        assertEquals(PushPhase.FAILED, r.push.state.value.phase)
        assertEquals("13", r.memory.deviceId, "the server still has the row")
        assertFalse(r.memory.on)
        assertTrue(r.phone.forgets >= 1, "the keys went")
        assertEquals(1, r.deletes().size, "tried once, not twice in a row")

        server.deleteStatus = 204
        assertNotNull(r.push.startCheck())
        advanceUntilIdle()
        assertEquals(2, r.deletes().size)
        assertNull(r.memory.deviceId)
    }

    @Test
    fun `a failure after keys were made keeps the id of an old row that cannot be deleted`() = runTest {
        val r = onHere("11") { server, phone -> phone.token = "bb22"; server.subscribeStatus = 500; server.deleteStatus = 500 }
        r.push.turnOn()
        advanceUntilIdle()
        assertEquals("11", r.memory.deviceId)
        assertFalse(r.memory.on, "its keys are gone: it is off here")
        assertEquals(1, r.phone.forgets)
    }

    @Test
    fun `a POST that answers too late and whose row cannot be deleted is remembered`() = runTest {
        val server = FakeNotifyServer().also { it.hold("/api/notifications/devices", "POST"); it.deleteStatus = 500 }
        val r = rig(server)
        r.push.turnOn()
        runCurrent()
        advanceTimeBy(21_000)
        assertEquals(PushPhase.FAILED, r.push.state.value.phase)
        server.release()
        advanceUntilIdle()
        assertEquals("13", r.memory.deviceId)
        assertFalse(r.memory.on)
    }

    @Test
    fun `a row that cannot be deleted after a way out is not remembered for the next login`() = runTest {
        val server = FakeNotifyServer().also { it.hold("/api/notifications/devices", "POST"); it.deleteStatus = 500 }
        val r = rig(server)
        r.push.turnOn()
        runCurrent()
        r.leaver.leave(r.serverUrl, r.login)
        server.release()
        advanceUntilIdle()
        assertNull(r.memory.deviceId)
    }

    @Test
    fun `the start check with no keys keeps the id of a row it cannot delete`() = runTest {
        val r = onHere("11", keys = null) { server, _ -> server.deleteStatus = 500 }
        r.push.startCheck()
        advanceUntilIdle()
        assertFalse(r.memory.on)
        assertEquals("11", r.memory.deviceId)
    }

    // ---- a tap while the start check runs ----

    @Test
    fun `a tap stops a start check that still reads an old list`() = runTest {
        val r = onHere("9") { server, _ -> server.hold("/api/notifications/devices", "GET") }
        r.push.startCheck()
        runCurrent()
        r.push.turnOn()
        runCurrent()
        assertTrue(r.push.state.value.on, "the attempt did not wait for the list")
        // The list the check asked for before the tap: without the new row.
        r.server.listsNewRow = false
        r.server.devices = "[]"
        r.server.release()
        advanceUntilIdle()
        assertEquals("13", r.memory.deviceId)
        assertTrue(r.memory.on)
        assertEquals(0, r.phone.forgets, "the new keys stay")
    }

    // ---- S3: a new attempt waits for the cleanup of the one before ----

    @Test
    fun `a new attempt waits for the cleanup of the one before and for five seconds at most`() = runTest {
        val server = FakeNotifyServer().also { it.testAnswer = """{"ok":false,"status":403,"reason":"BadJwtToken"}""" }
        val r = rig(server)
        server.hold("/api/notifications/devices/13", "DELETE")
        r.push.turnOn()
        runCurrent()
        assertEquals(PushPhase.FAILED, r.push.state.value.phase)
        server.testAnswer = """{"ok":true,"status":201,"reason":null}"""
        r.push.turnOn()
        runCurrent()
        advanceTimeBy(4_000)
        assertEquals(1, r.posts().size, "the second attempt waits for the DELETE of the first")
        assertEquals(PushPhase.BUSY, r.push.state.value.phase)
        advanceTimeBy(1_500)
        runCurrent()
        assertEquals(2, r.posts().size, "after five seconds it goes on")
        server.release()
        advanceUntilIdle()
        assertTrue(r.push.state.value.on)
    }

    // ---- S6: "on" without keys ----

    @Test
    fun `on with no keys and another token than before only forgets here`() = runTest {
        val r = onHere("11", keys = null) { _, phone -> phone.token = "bb22" }
        r.push.startCheck()
        advanceUntilIdle()
        assertTrue(r.deletes().isEmpty(), "the row may be the old phone's, which still works")
        assertFalse(r.memory.on)
        assertNull(r.memory.deviceId)
        assertEquals(1, r.phone.forgets)
    }

    // ---- S7: one spoken line ----

    @Test
    fun `the status line waits for the list after an attempt and not for anything else`() = runTest {
        val r = rig()
        r.notifications.devices.reload()
        advanceUntilIdle()
        assertFalse(r.push.state.value.listPending, "nothing pending without an attempt")
        r.server.hold("/api/notifications/devices", "GET")
        r.push.turnOn()
        runCurrent()
        assertTrue(r.push.state.value.listPending)
        assertFalse(PushRules.statusSpoken(r.push.state.value.phase, r.push.state.value.listPending))
        r.server.release()
        advanceUntilIdle()
        assertFalse(r.push.state.value.listPending, "the read landed")
        assertTrue(PushRules.statusSpoken(r.push.state.value.phase, r.push.state.value.listPending))
    }

    // ---- N1 to N3 ----

    @Test
    fun `the request body printed shows nothing of the endpoint`() {
        val input = SubscribeInput("https://push.opencoach.nl/v1/push/aa11bb22", SubscribeKeys("pub-1", "sec-1"), "iPhone · app", "nl")
        val text = input.toString()
        assertFalse("aa11bb22" in text || "push.opencoach.nl" in text, text)
        assertFalse("pub-1" in text || "sec-1" in text, text)
    }

    @Test
    fun `the tap gives up on app-push after ten seconds and asks iOS nothing`() = runTest {
        val server = FakeNotifyServer().also { it.hold("/api/notifications/app-push") }
        val r = rig(server)
        r.push.turnOn()
        runCurrent()
        advanceTimeBy(9_000)
        assertEquals(PushPhase.BUSY, r.push.state.value.phase)
        advanceTimeBy(1_500)
        assertEquals(PushPhase.FAILED, r.push.state.value.phase)
        assertEquals(PushFailure.UNREACHABLE, r.push.state.value.failure)
        assertEquals(0, r.phone.asks)
        server.release()
        advanceUntilIdle()
    }

    @Test
    fun `a demo that is not known at the tap is read first and costs no iOS question`() = runTest {
        val r = rig()
        r.demoKnown = false
        r.sessionDemo = { r.demoFlag = true; true }
        r.push.turnOn()
        advanceUntilIdle()
        assertEquals(0, r.phone.asks)
        assertTrue(r.posts().isEmpty())
        assertTrue(r.push.state.value.demo)
        assertEquals(PushPhase.IDLE, r.push.state.value.phase)
    }

    @Test
    fun `a session that says no demo lets the tap go on to iOS`() = runTest {
        val r = rig()
        r.demoKnown = false
        r.sessionDemo = { false }
        r.push.turnOn()
        advanceUntilIdle()
        assertEquals(1, r.phone.asks)
        assertTrue(r.push.state.value.on)
    }

    @Test
    fun `a session that cannot be read at the tap fails without an iOS question`() = runTest {
        val r = rig()
        r.demoKnown = false
        r.sessionDemo = { null }
        r.push.turnOn()
        advanceUntilIdle()
        assertEquals(0, r.phone.asks)
        assertEquals(PushPhase.FAILED, r.push.state.value.phase)
        assertEquals(PushFailure.UNREACHABLE, r.push.state.value.failure)
    }

    @Test
    fun `the session read and app-push share the same ten seconds`() = runTest {
        val server = FakeNotifyServer().also { it.hold("/api/notifications/app-push") }
        val r = rig(server)
        r.demoKnown = false
        r.sessionDemo = { delay(9_000); false }
        r.push.turnOn()
        runCurrent()
        advanceTimeBy(10_500)
        assertEquals(PushPhase.FAILED, r.push.state.value.phase)
        assertEquals(0, r.phone.asks)
        server.release()
        advanceUntilIdle()
    }
}
