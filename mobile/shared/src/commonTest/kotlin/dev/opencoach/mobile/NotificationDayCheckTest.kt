package dev.opencoach.mobile

import dev.opencoach.mobile.state.EnergyDayStore
import dev.opencoach.mobile.state.LoadState
import dev.opencoach.mobile.state.NotificationStore
import dev.opencoach.mobile.text.Remind
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * ADR 0035 section 11.12 at the settings: the 200 of the question in the Energie card is the notification store's state too (also when that visit is over),
 * so the next save at Meldingen carries `dayCheck: true`, and the switch there says what the card's line may say.
 */
@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class NotificationDayCheckTest {
    private val off = Fixtures.adr35NotificationsDayCheckOn.replace("\"dayCheck\" : true", "\"dayCheck\" : false")

    private class Wired(val server: FakeNotifyServer, val notifications: NotificationStore, val day: EnergyDayStore)

    private fun TestScope.wired(settings: String = off): Wired {
        val server = FakeNotifyServer()
        server.settings = settings
        server.trackDayCheck()
        val api = server.api(this)
        val notifications = NotificationStore(this, api, { "nl" }, now = { 1_796_205_600L })
        val day = EnergyDayStore(this, api, null, true, nowMs = { 1_796_651_400_000L }, hourOf = { 20 }, onDayCheckAnswered = { notifications.adopt(it) })
        notifications.onDayCheck = day::settingsSaid
        notifications.reload()
        day.load()
        advanceUntilIdle()
        return Wired(server, notifications, day)
    }

    private fun NotificationStore.current() = (settings.state.value as LoadState.Data).value

    @Test
    fun `after a yes a change of quiet hours at Meldingen sends no switch and the yes stays on the server`() = runTest {
        val w = wired()
        assertEquals(false, w.notifications.current().types.dayCheck)
        w.day.answerReminder(true)
        advanceUntilIdle()
        assertEquals(true, w.notifications.current().types.dayCheck, "the 200 is the store's state")
        w.notifications.setQuiet("21:45", "07:00")
        advanceUntilIdle()
        val put = w.server.writes("PUT", "/api/notifications/settings").single()
        assertTrue(!put.contains("dayCheck"), "a switch that was not moved is left out: $put")
        assertTrue(put.contains("\"quietFrom\":\"21:45\""), put)
        assertEquals(true, w.server.dayCheck)
        assertEquals(true, w.notifications.current().types.dayCheck)
    }

    @Test
    fun `the same when the visit to Energie is over before the answer lands`() = runTest {
        val w = wired()
        w.server.dayCheckAnswer = Fixtures.adr35NotificationsDayCheckOn
        w.day.answerReminder(true)
        w.day.energyChosen()
        advanceUntilIdle()
        assertEquals(Remind.Open, w.day.remind.value)
        assertEquals(true, w.notifications.current().types.dayCheck)
        w.notifications.setCap(3)
        advanceUntilIdle()
        assertTrue(!w.server.writes("PUT", "/api/notifications/settings").single().contains("dayCheck"))
        assertEquals(true, w.server.dayCheck)
    }

    @Test
    fun `an edit that waits keeps its own fields and takes over only the three of the answer`() = runTest {
        val w = wired()
        w.notifications.setQuiet("22:00", "07:00")
        runCurrent()
        w.day.answerReminder(true)
        runCurrent()
        advanceTimeBy(100)
        val shown = w.notifications.current()
        assertEquals("22:00", shown.quietFrom, "the stepper's tap is not undone")
        assertEquals(true, shown.types.dayCheck)
        assertEquals("20:00", shown.dayCheckAt)
        assertEquals(true, shown.reachesDevice)
        advanceUntilIdle()
        val put = w.server.writes("PUT", "/api/notifications/settings").single()
        assertTrue(put.contains("\"quietFrom\":\"22:00\"") && !put.contains("dayCheck"), put)
        assertEquals(true, w.server.dayCheck)
    }

    @Test
    fun `the switch at Meldingen turned off takes the line of the card away and on leaves it`() = runTest {
        val w = wired(settings = Fixtures.adr35NotificationsDayCheckOn)
        w.day.answerReminder(true)
        advanceUntilIdle()
        assertEquals(Remind.On("20:00"), w.day.remind.value)
        w.notifications.setDayCheck(false)
        assertEquals(Remind.Done, w.day.remind.value, "the line does not say stored while the switch is off")
        advanceUntilIdle()
        assertTrue(w.server.writes("PUT", "/api/notifications/settings").single().contains("\"dayCheck\":false"))
    }

    @Test
    fun `a read of the settings that says off takes the line away`() = runTest {
        val w = wired(settings = Fixtures.adr35NotificationsDayCheckOn)
        w.day.answerReminder(true)
        advanceUntilIdle()
        w.server.settings = off
        w.server.dayCheck = false
        w.notifications.reload()
        advanceUntilIdle()
        assertEquals(Remind.Done, w.day.remind.value)
    }

    private val settingsPath = "/api/notifications/settings"
    private fun TestScope.yesWhileSaving(w: Wired): Unit {
        w.day.answerReminder(true)
        runCurrent()
    }

    @Test
    fun `a yes that lands while save 1 runs and save 2 waits is carried by every later save and the newest quiet hours stay`() = runTest {
        val w = wired()
        w.server.hold(settingsPath, "PUT")
        w.notifications.setCap(3)
        runCurrent()
        w.notifications.setQuiet("21:00", "07:00")
        advanceTimeBy(700)
        runCurrent()
        assertEquals(1, w.server.writes("PUT", settingsPath).size, "save 1 runs, save 2 waits behind it")
        yesWhileSaving(w)
        assertEquals(true, w.notifications.current().types.dayCheck, "the 200 counts at once, before the lock")
        assertEquals(Remind.On("20:00"), w.day.remind.value)
        w.server.release()
        advanceUntilIdle()
        val puts = w.server.writes("PUT", settingsPath)
        assertEquals(2, puts.size)
        assertTrue(!puts[0].contains("dayCheck") && !puts[1].contains("dayCheck"), "no save sends the switch: $puts")
        assertEquals(true, w.server.dayCheck, "and the yes stays on the server")
        assertTrue(puts[1].contains("\"quietFrom\":\"21:00\"") && puts[1].contains("\"dailyCap\":3"), "and the edits of both taps: ${puts[1]}")
        assertEquals(true, w.notifications.current().types.dayCheck)
        assertEquals("21:00", w.notifications.current().quietFrom)
        assertEquals(Remind.On("20:00"), w.day.remind.value, "the line stays: save 1's answer did not take the yes back")
        assertEquals(null, w.notifications.failed.value)
    }

    @Test
    fun `order a the yes is stored and a save of something else is sent before its 200 lands`() = runTest {
        val w = wired()
        w.server.hold("/api/notifications/day-check")
        w.day.answerReminder(true)
        runCurrent()
        assertEquals(true, w.server.dayCheck, "the server stored the yes at the request")
        w.notifications.setCap(3)
        runCurrent() // not idle: the held request would run into its 15 s
        val put = w.server.writes("PUT", settingsPath).single()
        assertTrue(!put.contains("dayCheck"), "an old false would turn the stored yes into a no: $put")
        assertEquals(true, w.server.dayCheck)
        w.server.release()
        advanceUntilIdle()
        assertEquals(true, w.notifications.current().types.dayCheck)
        assertEquals(Remind.On("20:00"), w.day.remind.value)
        assertEquals(true, w.server.dayCheck)
    }

    @Test
    fun `order b a save answers before the 200 lands and the old quiet hours do not come back`() = runTest {
        val w = wired()
        w.server.hold("/api/notifications/day-check")
        w.day.answerReminder(true)
        runCurrent()
        assertEquals(1, w.server.writes("PUT", "/api/notifications/day-check").size, "the yes left before the save, and is held")
        w.notifications.setQuiet("22:00", "07:00")
        advanceTimeBy(700) // the stepper's wait and the save; never idle, the held yes would run into its 15 s
        runCurrent()
        assertEquals("22:00", w.notifications.current().quietFrom)
        assertEquals(1, w.server.writes("PUT", settingsPath).size)
        // the read after the 200 is held, so that only the 200 itself decides what shows now
        w.server.hold(settingsPath, "GET")
        w.server.release("/api/notifications/day-check")
        runCurrent()
        assertEquals(Remind.On("20:00"), w.day.remind.value, "the 200 has landed")
        assertEquals("22:00", w.notifications.current().quietFrom, "the 200 was made with the old quiet hours; only its three fields count")
        assertEquals(true, w.notifications.current().types.dayCheck)
        w.notifications.setCap(3)
        runCurrent()
        assertTrue(w.server.writes("PUT", settingsPath).last().contains("\"quietFrom\":\"22:00\""), "the next edit does not write the old hours back")
        w.server.release()
        advanceUntilIdle()
        assertEquals("22:00", w.notifications.current().quietFrom)
    }

    @Test
    fun `order c the no is slow and the person turns the switch on at Meldingen while that save waits`() = runTest {
        val w = wired(settings = Fixtures.adr35NotificationsDayCheckOn)
        w.server.hold("/api/notifications/day-check")
        w.server.hold(settingsPath, "PUT")
        w.day.answerReminder(false)
        runCurrent()
        assertEquals(false, w.server.dayCheck)
        w.notifications.setDayCheck(true)
        runCurrent()
        w.server.release("/api/notifications/day-check")
        runCurrent()
        assertEquals(true, w.notifications.current().types.dayCheck, "the late 200 of the no does not set the later choice back")
        w.server.release(settingsPath)
        advanceUntilIdle()
        assertTrue(w.server.writes("PUT", settingsPath).single().contains("\"dayCheck\":true"), "the waiting save says on")
        assertEquals(true, w.server.dayCheck)
        assertEquals(true, w.notifications.current().types.dayCheck)
    }

    @Test
    fun `an off that waits behind a running save still goes out`() = runTest {
        val w = wired(settings = Fixtures.adr35NotificationsDayCheckOn)
        w.server.hold(settingsPath, "PUT")
        w.notifications.setCap(3)
        runCurrent()
        w.notifications.setDayCheck(false)
        runCurrent()
        w.server.release()
        advanceUntilIdle()
        val puts = w.server.writes("PUT", settingsPath)
        assertEquals(2, puts.size)
        assertTrue(!puts[0].contains("dayCheck"), "the first save was sent before the tap")
        assertTrue(puts[1].contains("\"dayCheck\":false"), puts[1])
        assertEquals(false, w.server.dayCheck)
        assertEquals(false, w.notifications.current().types.dayCheck)
    }

    @Test
    fun `a failed off goes back to the yes`() = runTest {
        val w = wired(settings = Fixtures.adr35NotificationsDayCheckOn)
        w.server.putStatus = 500
        w.notifications.setDayCheck(false)
        advanceUntilIdle()
        assertEquals(true, w.notifications.current().types.dayCheck)
        assertEquals(dev.opencoach.mobile.state.NotifySection.TYPES, w.notifications.failed.value)
        w.server.putStatus = 200
        w.notifications.setCap(3)
        advanceUntilIdle()
        assertTrue(!w.server.writes("PUT", settingsPath).last().contains("dayCheck"), "after a failed save the flag is cleared: the next save of something else sends no switch")
    }

    @Test
    fun `a server that sends no switch gets no such key`() = runTest {
        val server = FakeNotifyServer()
        val notifications = NotificationStore(this, server.api(this), { "nl" }, now = { 1_796_205_600L })
        notifications.reload()
        advanceUntilIdle()
        assertEquals(null, notifications.current().types.dayCheck, "the old fixture has no such key")
        notifications.setCap(3)
        advanceUntilIdle()
        assertTrue(!server.writes("PUT", settingsPath).single().contains("dayCheck"))
    }

    @Test
    fun `a pause that lands after a switch was moved leaves the switch as it is`() = runTest {
        val w = wired(settings = Fixtures.adr35NotificationsDayCheckOn)
        w.server.hold("/api/notifications/pause")
        w.notifications.pause("morning")
        runCurrent()
        w.notifications.setGarmin(false)
        runCurrent()
        w.server.release()
        advanceUntilIdle()
        assertEquals(false, w.notifications.current().types.garmin, "the pause's answer was made before the tap")
        assertTrue(w.server.writes("PUT", settingsPath).single().contains("\"garmin\":false"))
    }

    private fun TestScope.withLine(both: Boolean = false): Wired {
        val server = FakeNotifyServer()
        server.settings = Fixtures.adr35NotificationsDayCheckOn
        server.trackDayCheck()
        if (both) server.devices = server.devices.replace("\"enabled\": false", "\"enabled\": true")
        val api = server.api(this)
        val notifications = NotificationStore(this, api, { "nl" }, now = { 1_796_205_600L })
        val day = EnergyDayStore(this, api, null, true, nowMs = { 1_796_651_400_000L }, hourOf = { 20 }, onDayCheckAnswered = { notifications.adopt(it) })
        notifications.onDayCheck = day::settingsSaid
        notifications.reload()
        day.load()
        advanceUntilIdle()
        day.answerReminder(true)
        advanceUntilIdle()
        assertEquals(Remind.On("20:00"), day.remind.value)
        return Wired(server, notifications, day)
    }

    @Test
    fun `the only device turned off ends the line without a request`() = runTest {
        val w = withLine()
        val reads = w.server.log.count { it.startsWith("GET /api/notifications/settings") }
        w.notifications.setDeviceEnabled("11", false)
        advanceUntilIdle()
        assertEquals(Remind.Done, w.day.remind.value)
        assertEquals(reads, w.server.log.count { it.startsWith("GET /api/notifications/settings") }, "derived, no read of the settings")
    }

    @Test
    fun `the only device removed ends the line`() = runTest {
        val w = withLine()
        w.notifications.removeDevice("11")
        advanceUntilIdle()
        assertEquals(Remind.Done, w.day.remind.value)
    }

    @Test
    fun `the only device dropped after a 410 ends the line`() = runTest {
        val w = withLine()
        w.server.testStatus = 410
        w.notifications.test("11")
        advanceUntilIdle()
        assertEquals(Remind.Done, w.day.remind.value)
    }

    @Test
    fun `one of two devices turned off or a failed patch leave the line`() = runTest {
        val w = withLine(both = true)
        w.notifications.setDeviceEnabled("11", false)
        advanceUntilIdle()
        assertEquals(Remind.On("20:00"), w.day.remind.value, "the other one still gets it")
        val v = withLine()
        v.server.patchStatus = 500
        v.notifications.setDeviceEnabled("11", false)
        advanceUntilIdle()
        assertEquals(Remind.On("20:00"), v.day.remind.value, "nothing was stored")
    }

    @Test
    fun `the person's own later off wins over the remembered yes`() = runTest {
        val w = wired()
        w.server.hold(settingsPath, "PUT")
        w.notifications.setCap(3)
        runCurrent()
        yesWhileSaving(w)
        w.notifications.setDayCheck(false)
        assertEquals(Remind.Done, w.day.remind.value, "the line goes at the tap")
        w.server.release()
        advanceUntilIdle()
        assertTrue(w.server.writes("PUT", settingsPath).last().contains("\"dayCheck\":false"), "the last save says off")
        assertEquals(false, w.notifications.current().types.dayCheck, "and that is what stays")
    }

    @Test
    fun `a failed save goes back to a state that holds the yes`() = runTest {
        val w = wired()
        w.server.hold(settingsPath, "PUT")
        w.server.putStatus = 500 // the server stores nothing and fails once the answer is let go
        w.notifications.setCap(3)
        runCurrent()
        yesWhileSaving(w)
        w.server.release()
        advanceUntilIdle()
        val s = w.notifications.current()
        assertEquals(true, s.types.dayCheck, "the yes is stored whatever became of the save")
        assertEquals(2, s.dailyCap, "the failed edit is undone")
        assertEquals(dev.opencoach.mobile.state.NotifySection.CAP, w.notifications.failed.value)
        assertEquals(Remind.On("20:00"), w.day.remind.value)
    }

    @Test
    fun `the same while a pause is running`() = runTest {
        val w = wired()
        w.server.hold("/api/notifications/pause")
        w.notifications.pause("morning")
        runCurrent()
        yesWhileSaving(w)
        assertEquals(true, w.notifications.current().types.dayCheck)
        w.server.release()
        advanceUntilIdle()
        assertEquals(true, w.notifications.current().types.dayCheck, "the pause's answer was made before the yes")
        assertEquals("20:00", w.notifications.current().dayCheckAt)
        w.notifications.setCap(3)
        advanceUntilIdle()
        assertTrue(!w.server.writes("PUT", settingsPath).single().contains("dayCheck"))
        assertEquals(true, w.server.dayCheck)
        assertEquals(Remind.On("20:00"), w.day.remind.value)
    }

    @Test
    fun `a pause answered before a yes and landing after it keeps the yes on show and one read follows 359`() = runTest {
        val w = wired()
        w.server.hold("/api/notifications/pause")
        w.notifications.pause("morning")
        runCurrent()
        val readsBefore = w.server.writes("GET", settingsPath).size
        yesWhileSaving(w)
        assertEquals(readsBefore, w.server.writes("GET", settingsPath).size, "the yes waits for the pause: no read yet")
        w.server.release("/api/notifications/pause")
        runCurrent()
        assertEquals(true, w.notifications.current().types.dayCheck, "the pause's answer was made before the yes: the switch stays on")
        assertEquals("20:00", w.notifications.current().dayCheckAt)
        assertEquals(Remind.On("20:00"), w.day.remind.value, "and so does the line in the Energie card")
        advanceUntilIdle()
        assertEquals(readsBefore + 1, w.server.writes("GET", settingsPath).size, "one read follows the pause")
        assertEquals(true, w.notifications.current().types.dayCheck)
        assertEquals(null, w.notifications.failed.value)
    }

    @Test
    fun `a pause that fails after a yes keeps the yes on show and still reads once 359`() = runTest {
        val w = wired()
        w.server.hold("/api/notifications/pause")
        w.notifications.pause("morning")
        runCurrent()
        val readsBefore = w.server.writes("GET", settingsPath).size
        yesWhileSaving(w)
        w.server.pauseStatus = 500
        w.server.release("/api/notifications/pause")
        advanceUntilIdle()
        assertEquals(true, w.notifications.current().types.dayCheck)
        assertEquals(Remind.On("20:00"), w.day.remind.value)
        assertEquals(readsBefore + 1, w.server.writes("GET", settingsPath).size, "one read follows, also when the pause failed")
        assertEquals(dev.opencoach.mobile.state.NotifySection.PAUSE, w.notifications.failed.value)
    }

    @Test
    fun `a pause with an unsaved edit changes only the pause and no read is sent while the edit waits 359`() = runTest {
        val w = wired()
        w.server.hold("/api/notifications/pause")
        w.notifications.pause("morning")
        runCurrent()
        yesWhileSaving(w)
        w.notifications.setQuiet("21:45", "07:00") // unsaved for 600 ms
        runCurrent()
        val readsBefore = w.server.writes("GET", settingsPath).size
        w.server.release("/api/notifications/pause")
        runCurrent()
        assertEquals("21:45", w.notifications.current().quietFrom, "the edit stays")
        assertEquals(true, w.notifications.current().types.dayCheck)
        assertEquals(readsBefore, w.server.writes("GET", settingsPath).size, "no settings read while the edit is unsaved")
        advanceUntilIdle()
        assertEquals("21:45", w.notifications.current().quietFrom)
        assertEquals(true, w.notifications.current().types.dayCheck)
    }

    @Test
    fun `no settings read starts while an edit is unsaved but the devices are still read 359`() = runTest {
        val w = wired()
        w.notifications.setQuiet("21:45", "07:00")
        runCurrent()
        val settingsBefore = w.server.writes("GET", settingsPath).size
        val devicesBefore = w.server.writes("GET", "/api/notifications/devices").size
        w.notifications.reload()
        w.notifications.reloadIfStale()
        runCurrent()
        assertEquals(settingsBefore, w.server.writes("GET", settingsPath).size, "reload and reloadIfStale leave the settings alone")
        assertEquals(devicesBefore + 1, w.server.writes("GET", "/api/notifications/devices").size, "the devices are read")
        assertEquals("21:45", w.notifications.current().quietFrom)
        advanceUntilIdle()
        assertEquals("21:45", w.notifications.current().quietFrom)
        assertEquals(settingsBefore + 1, w.server.writes("GET", settingsPath).size, "the read that was dropped stays due and follows once, when the save is over")
    }

    @Test
    fun `a profile change while an edit is unsaved starts no settings read and the read follows after the edit 359`() = runTest {
        val server = FakeNotifyServer()
        server.settings = off
        server.trackDayCheck()
        val stores = dev.opencoach.mobile.state.AppStores(this, server.api(this), { "2026-12-01" })
        stores.notifications.reload()
        advanceUntilIdle()
        stores.notifications.setQuiet("21:45", "07:00")
        runCurrent()
        val before = server.writes("GET", settingsPath).size
        stores.profileChanged()
        runCurrent()
        assertEquals(before, server.writes("GET", settingsPath).size, "profileChanged reads no settings while the edit is unsaved")
        advanceUntilIdle()
        assertEquals(before + 1, server.writes("GET", settingsPath).size, "it follows once, when the save is over")
        assertEquals("21:45", stores.notifications.current().quietFrom)
    }

    @Test
    fun `a read dropped because of an edit follows when that edit failed alone 359`() = runTest {
        val w = wired()
        w.server.putStatus = 500
        w.notifications.setQuiet("21:45", "07:00")
        runCurrent()
        val before = w.server.writes("GET", settingsPath).size
        w.notifications.reload()
        runCurrent()
        assertEquals(before, w.server.writes("GET", settingsPath).size, "dropped while the edit is unsaved")
        advanceUntilIdle()
        assertEquals(dev.opencoach.mobile.state.NotifySection.QUIET, w.notifications.failed.value)
        assertEquals(before + 1, w.server.writes("GET", settingsPath).size, "and it follows when the edit has failed")
    }

    @Test
    fun `a pause counts as an edit for a read under way which never lands over it and one read follows 359`() = runTest {
        val w = wired()
        w.server.hold(settingsPath, "GET")
        val before = w.server.writes("GET", settingsPath).size
        val landed = w.notifications.settings.landings
        w.notifications.reload()
        runCurrent()
        w.server.hold("/api/notifications/pause")
        w.notifications.pause("morning")
        runCurrent()
        w.server.release(settingsPath)
        runCurrent()
        assertEquals(landed, w.notifications.settings.landings, "the older read did not land while the pause is on its way")
        w.server.release("/api/notifications/pause")
        advanceUntilIdle()
        assertEquals(before + 2, w.server.writes("GET", settingsPath).size, "the read under way and the one that follows the pause")
        assertEquals(landed + 1, w.notifications.settings.landings, "only the read after the pause landed, never the older one")
    }

    @Test
    fun `a settings read under way when an edit begins never lands over it 359`() = runTest {
        val w = wired()
        w.server.hold(settingsPath, "GET")
        w.notifications.reload()
        runCurrent()
        w.notifications.setQuiet("21:45", "07:00")
        runCurrent()
        w.server.release(settingsPath)
        runCurrent()
        assertEquals("21:45", w.notifications.current().quietFrom, "the older read did not land over the edit")
        advanceUntilIdle()
        assertEquals("21:45", w.notifications.current().quietFrom)
        assertTrue(w.server.writes("PUT", settingsPath).single().contains("\"quietFrom\":\"21:45\""))
    }

    @Test
    fun `an edit cancels a read under way without owing it so a failed save still sends one read 359`() = runTest {
        val w = wired()
        w.server.hold(settingsPath, "GET")
        val before = w.server.writes("GET", settingsPath).size
        w.notifications.reload()
        runCurrent()
        w.server.putStatus = 500
        w.notifications.setCap(3)
        runCurrent()
        w.server.release(settingsPath)
        advanceUntilIdle()
        assertEquals(before + 2, w.server.writes("GET", settingsPath).size, "the read under way and the one read that follows the failed save")
        assertEquals(dev.opencoach.mobile.state.NotifySection.CAP, w.notifications.failed.value)
    }

    @Test
    fun `the whole answer becomes the state when nothing was loaded`() = runTest {
        val server = FakeNotifyServer()
        val notifications = NotificationStore(this, server.api(this), { "nl" }, now = { 1_796_205_600L })
        notifications.adopt(dev.opencoach.mobile.api.ApiJson.decodeFromString(dev.opencoach.mobile.api.NotificationSettings.serializer(), Fixtures.adr35NotificationsDayCheckOn))
        advanceUntilIdle()
        assertEquals(true, notifications.current().types.dayCheck)
        assertEquals(2, notifications.current().dailyCap)
    }

    @Test
    fun `quiet hours that move the time after a yes change the line's time`() = runTest {
        val w = wired()
        w.day.answerReminder(true)
        advanceUntilIdle()
        assertEquals(Remind.On("20:00"), w.day.remind.value)
        w.server.putAnswer = Fixtures.adr35NotificationsDayCheckOn.replace("\"dayCheckAt\" : \"20:00\"", "\"dayCheckAt\" : \"19:30\"").replace("\"quietFrom\" : \"21:30\"", "\"quietFrom\" : \"20:30\"")
        w.notifications.setQuiet("20:30", "07:00")
        advanceUntilIdle()
        assertEquals(Remind.On("19:30"), w.day.remind.value, "the server now sends at 19:30: the line says so")
    }

    @Test
    fun `settings that reach no device any more take the line away`() = runTest {
        val w = wired()
        w.day.answerReminder(true)
        advanceUntilIdle()
        assertEquals(Remind.On("20:00"), w.day.remind.value)
        w.server.settings = Fixtures.adr35NotificationsDayCheckOn.replace("\"reachesDevice\" : true", "\"reachesDevice\" : false")
        w.notifications.reload()
        advanceUntilIdle()
        assertEquals(Remind.Done, w.day.remind.value)
    }

    @Test
    fun `the switch saves at once with the value of the tap`() = runTest {
        val w = wired()
        w.notifications.setDayCheck(true)
        assertEquals(true, w.notifications.current().types.dayCheck)
        advanceUntilIdle()
        assertTrue(w.server.writes("PUT", "/api/notifications/settings").single().contains("\"dayCheck\":true"))
    }
}
