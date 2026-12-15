package dev.garmincoach.mobile

import dev.garmincoach.mobile.api.WeighCadence
import dev.garmincoach.mobile.state.LoadState
import dev.garmincoach.mobile.state.NotificationStore
import dev.garmincoach.mobile.state.NotifySection
import dev.garmincoach.mobile.text.TestOutcome
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * ADR 0031 section 6 and design D79 in the app: every control saves on its own (the screen changes at once, the whole settings object goes
 * out with the app language), a failed save puts the control back, the stepper waits 600 ms, the devices are listed, switched, removed and
 * tested. A fake of the endpoints (`FakeNotifyServer`) answers; its log is what the app sent.
 */
@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class NotificationStoreTest {
    private fun TestScope.loaded(server: FakeNotifyServer, language: String = "nl"): NotificationStore {
        val store = NotificationStore(this, server.api(this), { language }, now = { 1_796_205_600L })
        store.reload()
        advanceUntilIdle()
        return store
    }

    private fun NotificationStore.current() = (settings.state.value as LoadState.Data).value
    private fun NotificationStore.deviceList() = (devices.state.value as LoadState.Data).value

    @Test
    fun `a toggle shows at once and saves the whole settings with the app language`() = runTest {
        val server = FakeNotifyServer()
        val store = loaded(server, language = "en")
        store.setWeek(true)
        assertTrue(store.current().types.week, "the screen follows the tap before the answer")
        assertEquals(0, server.writes("PUT", "/api/notifications/settings").size, "nothing sent yet")
        advanceUntilIdle()
        val put = server.writes("PUT", "/api/notifications/settings").single()
        assertTrue(put.contains("\"week\":true"), put)
        assertTrue(put.contains("\"language\":\"en\""), "each save writes the UI language: $put")
        assertTrue(put.contains("\"quietFrom\":\"21:30\"") && put.contains("\"dailyCap\":2"), "the whole object goes out: $put")
        assertNull(store.failed.value)
    }

    @Test
    fun `the answer of a save is what shows not the optimistic state`() = runTest {
        val server = FakeNotifyServer()
        val store = loaded(server)
        // The server's effective settings differ from what was sent (here it keeps the daily cap at 1).
        server.putAnswer = Fixtures.notifySettings.replace("\"dailyCap\": 2", "\"dailyCap\": 1").replace("\"week\": false", "\"week\": true")
        store.setWeek(true)
        advanceUntilIdle()
        assertEquals(1, store.current().dailyCap, "the response is rendered")
        assertEquals(true, store.current().types.week)
    }

    @Test
    fun `the suggested cadence of the read is kept`() = runTest {
        val store = loaded(FakeNotifyServer())
        assertEquals(WeighCadence.WEEKLY, store.current().suggestedWeighCadence)
    }

    @Test
    fun `a failed save puts the control back and names its section`() = runTest {
        val server = FakeNotifyServer()
        val store = loaded(server)
        server.putStatus = 500
        store.setWorkout(false)
        assertEquals(false, store.current().types.workout)
        advanceUntilIdle()
        assertEquals(true, store.current().types.workout, "back to what the server has")
        assertEquals(NotifySection.TYPES, store.failed.value)
    }

    @Test
    fun `the next edit clears the failed section`() = runTest {
        val server = FakeNotifyServer()
        val store = loaded(server)
        server.putStatus = 500
        store.setCap(3)
        advanceUntilIdle()
        assertEquals(NotifySection.CAP, store.failed.value)
        server.putStatus = 200
        store.setCap(3)
        assertNull(store.failed.value, "a new attempt starts clean")
        advanceUntilIdle()
        assertEquals(3, store.current().dailyCap)
    }

    @Test
    fun `the quiet hours stepper saves once 600 ms after the last tap`() = runTest {
        val server = FakeNotifyServer()
        val store = loaded(server)
        store.setQuiet("21:45", "07:00")
        advanceTimeBy(300)
        store.setQuiet("22:00", "07:00")
        advanceTimeBy(300)
        store.setQuiet("22:15", "07:00")
        assertEquals("22:15", store.current().quietFrom, "the screen follows every tap")
        advanceTimeBy(599)
        runCurrent()
        assertEquals(0, server.writes("PUT", "/api/notifications/settings").size, "still waiting 599 ms after the last tap")
        advanceTimeBy(2)
        advanceUntilIdle()
        val puts = server.writes("PUT", "/api/notifications/settings")
        assertEquals(1, puts.size, "one save for three taps: $puts")
        assertTrue(puts.single().contains("\"quietFrom\":\"22:15\""), puts.single())
    }

    @Test
    fun `Uit for weighing turns the type off and any other cadence turns it on`() = runTest {
        val server = FakeNotifyServer()
        val store = loaded(server)
        store.setWeighCadence(WeighCadence.OFF)
        advanceUntilIdle()
        assertEquals(false, store.current().types.weighIn)
        assertEquals(WeighCadence.OFF, store.current().weighCadence)
        store.setWeighCadence(WeighCadence.BIWEEKLY)
        advanceUntilIdle()
        assertEquals(true, store.current().types.weighIn)
        assertTrue(server.writes("PUT", "/api/notifications/settings").last().contains("\"weighCadence\":\"BIWEEKLY\""))
    }

    @Test
    fun `Uit under Op je weegdagen writes OFF and keeps the days of the profile`() = runTest {
        val server = FakeNotifyServer()
        server.settings = Fixtures.notifySettingsPlan
        val store = loaded(server)
        // The server derives `types.weighIn` from the cadence (ADR 0031 A1) and echoes the days.
        server.putAnswer = Fixtures.notifySettingsPlan.replace("\"weighCadence\": \"WEEKLY\"", "\"weighCadence\": \"OFF\"").replace("\"weighIn\": true", "\"weighIn\": false")
        store.setWeighPlan(false)
        advanceUntilIdle()
        assertEquals(WeighCadence.OFF, store.current().weighCadence)
        assertEquals(false, store.current().types.weighIn)
        assertTrue(server.writes("PUT", "/api/notifications/settings").last().contains("\"weighCadence\":\"OFF\""))
        assertEquals(listOf(1, 3, 5), store.current().weighDays, "the days stay the profile's")
    }

    @Test
    fun `Op je weegdagen from Uit writes the suggested cadence and never the days`() = runTest {
        val server = FakeNotifyServer()
        server.settings = Fixtures.notifySettingsPlan.replace("\"weighCadence\": \"WEEKLY\"", "\"weighCadence\": \"OFF\"").replace("\"suggestedWeighCadence\": \"WEEKLY\"", "\"suggestedWeighCadence\": \"BIWEEKLY\"")
        val store = loaded(server)
        server.putAnswer = server.settings.replace("\"weighCadence\": \"OFF\"", "\"weighCadence\": \"BIWEEKLY\"")
        store.setWeighPlan(true)
        advanceUntilIdle()
        val put = server.writes("PUT", "/api/notifications/settings").last()
        assertTrue(put.contains("\"weighCadence\":\"BIWEEKLY\""), put)
        assertTrue(put.contains("\"weighIn\":true"), put)
        assertTrue(!put.contains("weighDays"), put)
    }

    @Test
    fun `Op je weegdagen keeps the stored cadence when it is not OFF`() = runTest {
        val server = FakeNotifyServer()
        server.settings = Fixtures.notifySettingsPlan.replace("\"weighCadence\": \"WEEKLY\"", "\"weighCadence\": \"BIWEEKLY\"")
        val store = loaded(server)
        store.setWeighPlan(true)
        advanceUntilIdle()
        assertTrue(server.writes("PUT", "/api/notifications/settings").last().contains("\"weighCadence\":\"BIWEEKLY\""))
    }

    @Test
    fun `the daily cap stays between 1 and 3`() = runTest {
        val server = FakeNotifyServer()
        val store = loaded(server)
        store.setCap(7)
        advanceUntilIdle()
        assertEquals(3, store.current().dailyCap)
        store.setCap(0)
        advanceUntilIdle()
        assertEquals(1, store.current().dailyCap)
    }

    @Test
    fun `Alles uit sends enabled false and keeps the choices`() = runTest {
        val server = FakeNotifyServer()
        val store = loaded(server)
        store.setEnabled(false)
        advanceUntilIdle()
        val put = server.writes("PUT", "/api/notifications/settings").single()
        assertTrue(put.contains("\"enabled\":false"), put)
        assertTrue(put.contains("\"workout\":true") && put.contains("\"weighCadence\":\"WEEKLY\""), "the types and the cadence are kept: $put")
        store.setEnabled(true)
        advanceUntilIdle()
        assertEquals(true, store.current().enabled)
    }

    @Test
    fun `two quick edits both survive and an older answer never overwrites the newer choice`() = runTest {
        val server = FakeNotifyServer()
        val store = loaded(server)
        store.setWeek(true)
        store.setDetails(true)
        advanceUntilIdle()
        assertEquals(true, store.current().types.week)
        assertEquals(true, store.current().details)
        assertTrue(server.writes("PUT", "/api/notifications/settings").last().contains("\"details\":true") )
    }

    @Test
    fun `pausing sends the choice and shows the answer and resuming sends null`() = runTest {
        val server = FakeNotifyServer()
        val store = loaded(server)
        server.pauseAnswer = Fixtures.notifySettings.replace("\"pausedUntil\": null", "\"pausedUntil\": \"2026-12-09T06:00:00Z\"")
        store.pause("7d")
        advanceUntilIdle()
        assertEquals("{\"until\":\"7d\"}", server.writes("POST", "/api/notifications/pause").single().substringAfter(" /api/notifications/pause "))
        assertEquals("2026-12-09T06:00:00Z", store.current().pausedUntil)
        server.pauseAnswer = null
        store.pause(null)
        advanceUntilIdle()
        assertTrue(server.writes("POST", "/api/notifications/pause").last().endsWith("{\"until\":null}"))
        assertNull(store.current().pausedUntil)
    }

    @Test
    fun `a failed pause says so in the pause section and keeps the settings`() = runTest {
        val server = FakeNotifyServer()
        val store = loaded(server)
        server.pauseStatus = 500
        store.pause("morning")
        advanceUntilIdle()
        assertEquals(NotifySection.PAUSE, store.failed.value)
        assertNull(store.current().pausedUntil)
    }

    @Test
    fun `the devices are listed with their id as text`() = runTest {
        val store = loaded(FakeNotifyServer())
        assertEquals(listOf("11", "12"), store.deviceList().map { it.id })
        assertEquals(listOf(true, false), store.deviceList().map { it.enabled })
    }

    @Test
    fun `a device switch saves with PATCH and a failure puts it back`() = runTest {
        val server = FakeNotifyServer()
        val store = loaded(server)
        store.setDeviceEnabled("12", true)
        assertEquals(true, store.deviceList().first { it.id == "12" }.enabled, "at once")
        advanceUntilIdle()
        assertEquals("PATCH /api/notifications/devices/12 {\"enabled\":true}", server.writes("PATCH", "/api/notifications/devices/12").single())
        server.patchStatus = 500
        store.setDeviceEnabled("11", false)
        advanceUntilIdle()
        assertEquals(true, store.deviceList().first { it.id == "11" }.enabled, "back to what it was")
        assertEquals(NotifySection.DEVICES, store.failed.value)
    }

    @Test
    fun `removing a device is a DELETE and the device leaves the list`() = runTest {
        val server = FakeNotifyServer()
        val store = loaded(server)
        var done = false
        store.removeDevice("12") { done = true }
        advanceUntilIdle()
        assertEquals(1, server.writes("DELETE", "/api/notifications/devices/12").size)
        assertEquals(listOf("11"), store.deviceList().map { it.id })
        assertTrue(done)
    }

    @Test
    fun `a device that could not be removed stays and says so`() = runTest {
        val server = FakeNotifyServer()
        val store = loaded(server)
        server.deleteStatus = 500
        var done = false
        store.removeDevice("12") { done = true }
        advanceUntilIdle()
        assertEquals(listOf("11", "12"), store.deviceList().map { it.id })
        assertEquals(NotifySection.DEVICES, store.failed.value)
        assertEquals(false, done)
    }

    @Test
    fun `a test notification that went out reads sent and is busy meanwhile`() = runTest {
        val server = FakeNotifyServer()
        val store = loaded(server)
        store.test("11")
        assertTrue("11" in store.testing.value)
        advanceUntilIdle()
        assertEquals(TestOutcome.Sent, store.tests.value["11"])
        assertTrue(store.testing.value.isEmpty())
        assertEquals(1, server.writes("POST", "/api/notifications/devices/11/test").size)
    }

    @Test
    fun `a test the push service refused shows its status and reason as sent`() = runTest {
        val server = FakeNotifyServer()
        val store = loaded(server)
        server.testAnswer = """{"ok":false,"status":403,"reason":"BadJwtToken"}"""
        store.test("11")
        advanceUntilIdle()
        assertEquals(TestOutcome.Refused(403, "BadJwtToken"), store.tests.value["11"])
    }

    @Test
    fun `a test a demo server refuses reads not available in the demo`() = runTest {
        val server = FakeNotifyServer()
        val store = loaded(server)
        server.testStatus = 403
        server.testCode = "DEMO_READ_ONLY"
        store.test("11")
        advanceUntilIdle()
        assertEquals(TestOutcome.DemoReadOnly, store.tests.value["11"])
        assertEquals("Niet beschikbaar in de demo.", dev.garmincoach.mobile.text.NotifyText.testWords(TestOutcome.DemoReadOnly, dev.garmincoach.mobile.i18n.Lang.NL))
        assertEquals("Not available in the demo.", dev.garmincoach.mobile.text.NotifyText.testWords(TestOutcome.DemoReadOnly, dev.garmincoach.mobile.i18n.Lang.EN))
    }

    @Test
    fun `a test answered 429 asks to wait`() = runTest {
        val server = FakeNotifyServer()
        val store = loaded(server)
        server.testAnswer = """{"ok":false,"status":429,"reason":"slow down"}"""
        store.test("11")
        advanceUntilIdle()
        assertEquals(TestOutcome.Wait, store.tests.value["11"])
    }

    @Test
    fun `a test to a device the push service no longer knows takes it out of the list`() = runTest {
        val server = FakeNotifyServer()
        val store = loaded(server)
        server.testAnswer = """{"ok":false,"status":410,"reason":"Gone"}"""
        store.test("11")
        advanceUntilIdle()
        assertEquals(TestOutcome.Gone, store.tests.value["11"])
        assertEquals(listOf("12"), store.deviceList().map { it.id })
    }

    @Test
    fun `a test that could not reach the server reads failed`() = runTest {
        val server = FakeNotifyServer()
        val store = loaded(server)
        server.network = true
        store.test("11")
        advanceUntilIdle()
        assertEquals(TestOutcome.Failed, store.tests.value["11"])
        assertEquals(2, store.deviceList().size)
    }

    @Test
    fun `a settings read that fails is the loader's error and a retry reads again`() = runTest {
        val server = FakeNotifyServer()
        server.network = true
        val store = NotificationStore(this, server.api(this))
        store.reload()
        advanceUntilIdle()
        assertTrue(store.settings.state.value is LoadState.Error)
        server.network = false
        store.reload()
        advanceUntilIdle()
        assertTrue(store.settings.state.value is LoadState.Data)
    }
}
