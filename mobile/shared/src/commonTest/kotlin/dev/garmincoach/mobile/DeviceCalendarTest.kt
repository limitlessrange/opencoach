package dev.garmincoach.mobile

import dev.garmincoach.mobile.api.ApiJson
import dev.garmincoach.mobile.calendar.BusyInterval
import dev.garmincoach.mobile.calendar.BusyRules
import dev.garmincoach.mobile.calendar.CalendarAccess
import dev.garmincoach.mobile.calendar.DeviceCalendarInfo
import dev.garmincoach.mobile.calendar.DeviceCalendars
import dev.garmincoach.mobile.calendar.DeviceEvent
import dev.garmincoach.mobile.calendar.EventAvailability
import dev.garmincoach.mobile.calendar.PushWindow
import dev.garmincoach.mobile.format.instantEpochSeconds
import dev.garmincoach.mobile.settings.InMemoryStore
import dev.garmincoach.mobile.state.DeviceCalendarStore
import dev.garmincoach.mobile.state.FormOutcome
import dev.garmincoach.mobile.state.Msg
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** ADR 0023: which events count and what leaves the phone (sections 2, 3, 5; R1-R3), and the store's push, selection and removal rules. */
@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class DeviceCalendarTest {
    private val window = PushWindow("2026-12-01", "2026-12-22")
    private fun epoch(iso: String) = instantEpochSeconds(iso) ?: error("bad instant $iso")
    private fun timed(start: String, end: String, availability: EventAvailability = EventAvailability.BUSY, declined: Boolean = false, cancelled: Boolean = false, offset: Int = 3600) =
        DeviceEvent(allDay = false, availability = availability, declined = declined, cancelled = cancelled, startEpoch = epoch(start), endEpoch = epoch(end), offsetSeconds = offset)
    private fun allDay(first: String, last: String = first, availability: EventAvailability = EventAvailability.BUSY) =
        DeviceEvent(allDay = true, availability = availability, firstDate = first, lastDate = last)

    // ---- what counts (section 3) ----

    @Test
    fun `a timed event is busy unless it is free or declined or cancelled`() {
        val events = listOf(
            timed("2026-12-01T08:00:00Z", "2026-12-01T09:00:00Z"),
            timed("2026-12-01T10:00:00Z", "2026-12-01T11:00:00Z", availability = EventAvailability.FREE),
            timed("2026-12-01T12:00:00Z", "2026-12-01T13:00:00Z", declined = true),
            timed("2026-12-01T14:00:00Z", "2026-12-01T15:00:00Z", cancelled = true),
            timed("2026-12-01T16:00:00Z", "2026-12-01T17:00:00Z", availability = EventAvailability.TENTATIVE),
            timed("2026-12-01T18:00:00Z", "2026-12-01T19:00:00Z", availability = EventAvailability.NOT_SUPPORTED),
        )
        // Counted: the plain one, the tentative one and the one the calendar does not classify (08, 16 and 18 UTC = 09, 17 and 19 at +01:00).
        assertEquals(
            listOf("2026-12-01T09:00:00+01:00", "2026-12-01T17:00:00+01:00", "2026-12-01T19:00:00+01:00"),
            BusyRules.intervals(events, window).mapNotNull { it.start },
        )
    }

    @Test
    fun `an all-day event counts only when it is shown as busy or unavailable`() {
        val events = listOf(
            allDay("2026-12-05", availability = EventAvailability.BUSY),
            allDay("2026-12-06", availability = EventAvailability.UNAVAILABLE),
            allDay("2026-12-07", availability = EventAvailability.FREE),
            allDay("2026-12-08", availability = EventAvailability.NOT_SUPPORTED),
            allDay("2026-12-09", availability = EventAvailability.TENTATIVE),
        )
        assertEquals(listOf(BusyInterval(date = "2026-12-05"), BusyInterval(date = "2026-12-06")), BusyRules.intervals(events, window))
    }

    @Test
    fun `a multi day all-day event becomes one date per day inside the window`() {
        val out = BusyRules.intervals(listOf(allDay("2026-11-29", "2026-12-03")), window)
        assertEquals(listOf("2026-12-01", "2026-12-02", "2026-12-03"), out.mapNotNull { it.date }, "the days before the window are not sent")
    }

    // ---- what is sent (sections 2 and 5) ----

    @Test
    fun `a timed interval is sent as start and end with the offset and nothing else`() {
        val out = BusyRules.intervals(listOf(timed("2026-12-01T08:00:00Z", "2026-12-01T16:30:00Z")), window)
        assertEquals(listOf(BusyInterval(start = "2026-12-01T09:00:00+01:00", end = "2026-12-01T17:30:00+01:00")), out)
        assertNull(out.single().date)
    }

    @Test
    fun `an offset west of Greenwich and a half hour offset are written as the zone says`() {
        assertEquals("2026-12-01T03:00:00-05:00", BusyRules.iso(epoch("2026-12-01T08:00:00Z"), -5 * 3600))
        assertEquals("2026-12-01T13:30:00+05:30", BusyRules.iso(epoch("2026-12-01T08:00:00Z"), 5 * 3600 + 1800))
    }

    @Test
    fun `an event that starts before the window is clipped to its first day`() {
        val out = BusyRules.intervals(listOf(timed("2026-11-30T20:00:00Z", "2026-12-01T09:00:00Z")), window)
        assertEquals(listOf(BusyInterval(start = "2026-12-01T00:00:00+01:00", end = "2026-12-01T10:00:00+01:00")), out)
    }

    @Test
    fun `an event that ends after the window is clipped to the day after the last one`() {
        val out = BusyRules.intervals(listOf(timed("2026-12-22T10:00:00Z", "2026-12-26T10:00:00Z")), window)
        assertEquals(listOf(BusyInterval(start = "2026-12-22T11:00:00+01:00", end = "2026-12-23T00:00:00+01:00")), out)
    }

    @Test
    fun `an event longer than seven days is cut into pieces of at most seven days`() {
        val out = BusyRules.intervals(listOf(timed("2026-12-02T00:00:00Z", "2026-12-17T00:00:00Z")), window)
        assertEquals(3, out.size)
        val spans = out.map { (epoch(it.end.orEmpty()) - epoch(it.start.orEmpty())) }
        assertTrue(spans.all { it in 1..(7L * 86_400) }, "no piece is longer than 7 days: $spans")
        assertEquals(15L * 86_400, spans.sum(), "the pieces cover the whole event")
    }

    // ---- sport (section 9) ----

    @Test
    fun `a timed interval carries the sport its event named and an all-day one never does`() {
        val out = BusyRules.intervals(
            listOf(
                timed("2026-12-01T18:00:00Z", "2026-12-01T19:00:00Z").copy(sport = "YOGA"),
                // A sport on an all-day event cannot leave the phone (the bridge sets none; the rules drop it anyway).
                allDay("2026-12-05").copy(sport = "RUN"),
            ),
            window,
        )
        assertEquals(listOf(BusyInterval(start = "2026-12-01T19:00:00+01:00", end = "2026-12-01T20:00:00+01:00", sport = "YOGA"), BusyInterval(date = "2026-12-05")), out)
    }

    @Test
    fun `of identical intervals the one with a sport is kept`() {
        val plain = timed("2026-12-01T18:00:00Z", "2026-12-01T19:00:00Z")
        val yoga = plain.copy(sport = "YOGA")
        val expected = listOf(BusyInterval(start = "2026-12-01T19:00:00+01:00", end = "2026-12-01T20:00:00+01:00", sport = "YOGA"))
        assertEquals(expected, BusyRules.intervals(listOf(plain, yoga), window))
        assertEquals(expected, BusyRules.intervals(listOf(yoga, plain), window))
    }

    @Test
    fun `a long event keeps its sport in every piece`() {
        val out = BusyRules.intervals(listOf(timed("2026-12-02T00:00:00Z", "2026-12-12T00:00:00Z").copy(sport = "WALK")), window)
        assertEquals(2, out.size)
        assertTrue(out.all { it.sport == "WALK" })
    }

    @Test
    fun `the push body adds only the sport and never a title`() = runTest {
        val e = env(bridge = FakeCalendars(events = listOf(timed("2026-12-01T18:00:00Z", "2026-12-01T19:00:00Z").copy(sport = "YOGA"), allDay("2026-12-05"))))
        e.store.form().save {}
        advanceUntilIdle()
        val body = e.server.seen.single { it.method == "PUT" }.body.orEmpty()
        assertEquals(
            """{"label":"iPhone","from":"2026-12-01","to":"2026-12-22","intervals":[{"start":"2026-12-01T19:00:00+01:00","end":"2026-12-01T20:00:00+01:00","sport":"YOGA"},{"date":"2026-12-05"}]}""",
            body,
        )
        assertFalse(body.contains("title"), body)
    }

    @Test
    fun `identical intervals are sent once and at most 2000 are sent`() {
        val same = timed("2026-12-01T08:00:00Z", "2026-12-01T09:00:00Z")
        assertEquals(1, BusyRules.intervals(listOf(same, same), window).size)
        val base = epoch("2026-12-02T00:00:00Z")
        val many = (0 until 2500).map { same.copy(startEpoch = base + it * 60L, endEpoch = base + it * 60L + 30) }
        assertEquals(BusyRules.MAX_INTERVALS, BusyRules.intervals(many, window).size)
    }

    @Test
    fun `the window is today to today plus 21 days`() {
        assertEquals(PushWindow("2026-12-01", "2026-12-22"), BusyRules.window("2026-12-01"))
        assertEquals(PushWindow("2026-12-20", "2027-01-10"), BusyRules.window("2026-12-20"))
        assertNull(BusyRules.window("nonsense"))
    }

    // ---- the store ----

    private class FakeCalendars(
        var access: CalendarAccess = CalendarAccess.FULL,
        var grant: Boolean = true,
        var calendars: List<DeviceCalendarInfo> = listOf(
            DeviceCalendarInfo("home", "Thuis", "iCloud", subscription = false),
            DeviceCalendarInfo("work", "Werk", "iCloud", subscription = false),
            DeviceCalendarInfo("holidays", "Feestdagen", "Andere", subscription = true),
        ),
        var events: List<DeviceEvent> = emptyList(),
    ) : DeviceCalendars {
        override val supported = true
        override val deviceLabel = "iPhone"
        val asked = mutableListOf<List<String>>()
        var opened = 0
        override fun access() = access
        override fun requestAccess(onResult: (Boolean) -> Unit) { if (grant) access = CalendarAccess.FULL else access = CalendarAccess.DENIED; onResult(grant) }
        override fun calendars() = calendars
        override fun events(calendarIds: List<String>, from: String, to: String): List<DeviceEvent> { asked += calendarIds; return events }
        override fun openSettings() { opened++ }
    }

    private val feedJson = """{"id":9,"label":"iPhone","status":"OK","lastFetchedAt":"2026-12-01T06:12:00Z","kind":"DEVICE","stale":false,"installId":"11111111-1111-4111-8111-111111111111"}"""
    private val ownId = "11111111-1111-4111-8111-111111111111"

    /** The clock and the identity the store reads (it reads them while it is made, so they exist before it does). */
    private class Knobs {
        var now = 1_000_000L
        /** Whose state the store holds (server and user); null = nobody known. A test changes it to log in as someone else. */
        var who: String? = "http://s"
    }

    private class Env(val store: DeviceCalendarStore, val server: PlanServer, val bridge: FakeCalendars, val prefs: InMemoryStore, private val knobs: Knobs) {
        var now: Long by knobs::now
        var who: String? by knobs::who
    }

    private fun TestScope.env(
        bridge: FakeCalendars = FakeCalendars(),
        prefs: InMemoryStore = InMemoryStore(),
        handler: (String, String, String?) -> Answer = { _, _, _ -> Answer(body = """{"id":9,"label":"iPhone","status":"OK","kind":"DEVICE","stale":false,"installId":"11111111-1111-4111-8111-111111111111"}""") },
    ): Env {
        val server = PlanServer { m, p, _, b -> handler(m, p, b) }
        val knobs = Knobs()
        val store = DeviceCalendarStore(this, server.api(this), bridge, prefs, { knobs.who }, { "2026-12-01" }, { knobs.now }, newInstallId = { "11111111-1111-4111-8111-111111111111" })
        store.refresh()
        return Env(store, server, bridge, prefs, knobs)
    }

    @Test
    fun `a first save pushes only the ticked calendars and stores the unticked set and the install id`() = runTest {
        val e = env(bridge = FakeCalendars(events = listOf(timed("2026-12-01T08:00:00Z", "2026-12-01T09:00:00Z"))))
        val form = e.store.form()
        assertEquals(setOf("home", "work"), form.ticked.value, "subscriptions start unticked (R1)")
        form.toggle("work")
        var done = false
        form.save { done = true }
        advanceUntilIdle()
        assertTrue(done)
        val put = e.server.seen.single { it.method == "PUT" }
        assertEquals("/api/integrations/calendar/devices/$ownId", put.path)
        assertEquals(listOf(listOf("home")), e.bridge.asked, "only the ticked calendar was read")
        assertEquals(ownId, e.store.state.value.installId)
        assertEquals(setOf("work", "holidays"), e.store.state.value.unticked, "the UNticked set is what is kept (R1)")
        assertEquals(ownId, e.prefs.get("deviceCal.http://s.installId"))
    }

    @Test
    fun `the push body names only the label the window and the intervals`() = runTest {
        val e = env(bridge = FakeCalendars(events = listOf(timed("2026-12-01T08:00:00Z", "2026-12-01T09:00:00Z"), allDay("2026-12-05"))))
        e.store.form().save {}
        advanceUntilIdle()
        val body = e.server.seen.single { it.method == "PUT" }.body.orEmpty()
        assertEquals(
            """{"label":"iPhone","from":"2026-12-01","to":"2026-12-22","intervals":[{"start":"2026-12-01T09:00:00+01:00","end":"2026-12-01T10:00:00+01:00"},{"date":"2026-12-05"}]}""",
            body,
        )
    }

    @Test
    fun `a new calendar added later counts unless it is a subscription`() = runTest {
        val prefs = InMemoryStore(mapOf("deviceCal.http://s.installId" to ownId, "deviceCal.http://s.unticked" to "work\nholidays"))
        val bridge = FakeCalendars(calendars = FakeCalendars().calendars + listOf(
            DeviceCalendarInfo("new", "Nieuw", "iCloud", subscription = false),
        ))
        val e = env(bridge = bridge, prefs = prefs)
        assertEquals(setOf("home", "new"), e.store.tickedIds())
    }

    @Test
    fun `nothing ticked sends nothing and says so`() = runTest {
        val e = env()
        val form = e.store.form()
        form.toggle("home"); form.toggle("work")
        form.save {}
        advanceUntilIdle()
        assertTrue(e.server.seen.isEmpty(), "no request")
        assertEquals(Msg.NONE_PICKED, form.errors.value.single().msg)
        assertNull(e.store.state.value.installId)
    }

    @Test
    fun `too many devices stays on the page with its own line and keeps nothing`() = runTest {
        val e = env(handler = { _, _, _ -> Answer(409, problem("TOO_MANY_DEVICES")) })
        val form = e.store.form()
        form.save {}
        advanceUntilIdle()
        assertEquals(Msg.TOO_MANY_DEVICES, form.errors.value.single().msg)
        assertNull(e.store.state.value.installId)
        assertEquals("", e.prefs.get("deviceCal.http://s.installId").orEmpty())
    }

    @Test
    fun `a failed save says not saved and keeps the selection`() = runTest {
        val e = env(handler = { _, _, _ -> Answer(500, "{}") })
        val form = e.store.form()
        form.save {}
        advanceUntilIdle()
        assertEquals(Msg.NOT_SAVED, form.errors.value.single().msg)
        assertNull(e.store.state.value.installId)
    }

    private fun TestScope.on(handler: (String, String, String?) -> Answer = { _, _, _ -> Answer(body = """{"id":9,"label":"iPhone","status":"OK","kind":"DEVICE","stale":false,"installId":"$ownId"}""") }): Env {
        val e = env(prefs = InMemoryStore(mapOf("deviceCal.http://s.installId" to ownId, "deviceCal.http://s.unticked" to "holidays")), handler = handler)
        return e
    }

    private fun Env.puts() = server.seen.count { it.method == "PUT" }

    @Test
    fun `the silent push runs at most once per 60 seconds and a selection change forces one`() = runTest {
        val e = on()
        e.store.push()
        advanceUntilIdle()
        assertEquals(1, e.puts())
        e.now += 30
        e.store.onForeground()
        e.store.onStoreChanged()
        advanceUntilIdle()
        assertEquals(1, e.puts(), "debounced within 60 s")
        e.now += 31
        e.store.onForeground()
        advanceUntilIdle()
        assertEquals(2, e.puts(), "after 60 s")
        e.store.push(force = true)
        advanceUntilIdle()
        assertEquals(3, e.puts(), "a selection change is not debounced")
    }

    @Test
    fun `a failed push is tried again at the next trigger and shows nothing`() = runTest {
        var fail = true
        val e = on { _, _, _ -> if (fail) Answer(503, "{}") else Answer(body = feedJson) }
        e.store.push()
        advanceUntilIdle()
        assertEquals(1, e.puts())
        fail = false
        e.store.onStoreChanged()
        advanceUntilIdle()
        assertEquals(2, e.puts(), "no debounce after a failure")
        assertEquals(ownId, e.store.state.value.installId)
    }

    @Test
    fun `a demo server refusing the silent push shows nothing and is not asked again within the debounce`() = runTest {
        val e = on { _, _, _ -> Answer(403, problem("DEMO_READ_ONLY")) }
        e.store.push()
        advanceUntilIdle()
        assertEquals(1, e.puts())
        e.now += 30
        e.store.onForeground()
        e.store.onStoreChanged()
        advanceUntilIdle()
        assertEquals(1, e.puts(), "no retry loop: the refusal starts the debounce")
        assertEquals(ownId, e.store.state.value.installId, "the section stays as it was: no error state, nothing forgotten")
        assertEquals(setOf("holidays"), e.store.state.value.unticked)
    }

    @Test
    fun `a demo server refusing the checklist save reads not available in the demo`() = runTest {
        val e = env(handler = { _, _, _ -> Answer(403, problem("DEMO_READ_ONLY")) })
        val form = e.store.form()
        form.save {}
        advanceUntilIdle()
        assertEquals(Msg.DEMO_READ_ONLY, form.errors.value.single().msg)
        assertEquals("Niet beschikbaar in de demo.", dev.garmincoach.mobile.text.FormText.message(form.errors.value.single(), dev.garmincoach.mobile.i18n.Lang.NL))
        assertNull(e.store.state.value.installId)
    }

    @Test
    fun `no push without full access or without a source`() = runTest {
        val denied = on()
        denied.bridge.access = CalendarAccess.DENIED
        denied.store.push()
        advanceUntilIdle()
        assertEquals(0, denied.puts())
        val off = env()
        off.store.push()
        advanceUntilIdle()
        assertEquals(0, off.puts(), "off: nothing to push")
    }

    @Test
    fun `a push answered 410 turns the section off and forgets the selection and the id`() = runTest {
        val e = on { _, _, _ -> Answer(410, problem("DEVICE_REMOVED")) }
        e.store.push()
        advanceUntilIdle()
        assertNull(e.store.state.value.installId)
        assertTrue(e.store.state.value.unticked.isEmpty())
        assertEquals("", e.prefs.get("deviceCal.http://s.installId").orEmpty())
        assertEquals("", e.prefs.get("deviceCal.http://s.unticked").orEmpty())
        e.now += 100
        e.store.push()
        advanceUntilIdle()
        assertEquals(1, e.puts(), "nothing more is pushed")
    }

    @Test
    fun `a save answered 410 leaves the page and turns the section off`() = runTest {
        val e = on { _, _, _ -> Answer(410, problem("DEVICE_REMOVED")) }
        var outcome: FormOutcome? = null
        e.store.form().save { outcome = FormOutcome.LEAVE }
        advanceUntilIdle()
        assertEquals(FormOutcome.LEAVE, outcome)
        assertNull(e.store.state.value.installId)
    }

    @Test
    fun `niet meer gebruiken deletes the source forgets everything and a new id comes with the next turn on`() = runTest {
        var ids = 0
        val server = PlanServer { m, _, _, _ -> if (m == "DELETE") Answer(204, "") else Answer(body = feedJson) }
        val prefs = InMemoryStore(mapOf("deviceCal.http://s.installId" to ownId, "deviceCal.http://s.unticked" to "holidays"))
        val bridge = FakeCalendars()
        val store = DeviceCalendarStore(this, server.api(this), bridge, prefs, { "http://s" }, { "2026-12-01" }, { 0L }, newInstallId = { "22222222-2222-4222-8222-22222222222${++ids}" })
        store.refresh()
        var ok: Boolean? = null
        store.turnOff(9) { ok = it }
        advanceUntilIdle()
        assertEquals(true, ok)
        assertEquals(1, server.seen.count { it.method == "DELETE" && it.path == "/api/integrations/calendar/feeds/9" })
        assertNull(store.state.value.installId)
        assertTrue(store.state.value.unticked.isEmpty())
        store.form().save {}
        advanceUntilIdle()
        assertEquals("22222222-2222-4222-8222-222222222221", store.state.value.installId, "a new install id")
    }

    @Test
    fun `a failed removal keeps the source on`() = runTest {
        val e = on { m, _, _ -> if (m == "DELETE") Answer(500, "{}") else Answer(body = feedJson) }
        var ok: Boolean? = null
        e.store.turnOff(9) { ok = it }
        advanceUntilIdle()
        assertEquals(false, ok)
        assertEquals(ownId, e.store.state.value.installId)
    }

    @Test
    fun `turning on asks the system once and goes on only when it was granted`() = runTest {
        val granted = env(bridge = FakeCalendars(access = CalendarAccess.NOT_DETERMINED, grant = true))
        var ready = false
        granted.store.turnOn { ready = true }
        assertTrue(ready)
        assertEquals(CalendarAccess.FULL, granted.store.state.value.access)
        assertEquals(3, granted.store.state.value.calendars.size)

        val declined = env(bridge = FakeCalendars(access = CalendarAccess.NOT_DETERMINED, grant = false))
        var readyD = false
        declined.store.turnOn { readyD = true }
        assertFalse(readyD)
        assertEquals(CalendarAccess.DENIED, declined.store.state.value.access)
        assertTrue(declined.store.state.value.calendars.isEmpty())
        // Denied before any tap: no second ask, no checklist.
        val already = env(bridge = FakeCalendars(access = CalendarAccess.DENIED))
        var readyA = false
        already.store.turnOn { readyA = true }
        assertFalse(readyA)
    }

    // ---- per user (ADR 0019): the source belongs to the user logged in on the server, not to the server ----

    @Test
    fun `another user starts off and never pushes the previous users source`() = runTest {
        val e = on()
        e.store.push()
        advanceUntilIdle()
        assertEquals(1, e.puts())
        // Logout, login as someone else on the same server.
        e.who = "http://s|user:kim"
        e.now += 100
        e.store.refresh()
        assertNull(e.store.state.value.installId, "the section starts OFF for the new user")
        assertTrue(e.store.state.value.unticked.isEmpty(), "and does not hold the previous user's selection")
        e.store.onForeground()
        e.store.onStoreChanged()
        advanceUntilIdle()
        assertEquals(1, e.puts(), "nothing is pushed under the previous user's install id")
    }

    @Test
    fun `each user keeps their own install id and selection and gets them back`() = runTest {
        val e = on()
        e.who = "http://s|user:alex"
        e.prefs.set("deviceCal.http://s|user:alex.installId", ownId)
        e.prefs.set("deviceCal.http://s|user:alex.unticked", "holidays")
        e.store.refresh()
        assertEquals(ownId, e.store.state.value.installId)
        // Kim turns it on with a new id of their own.
        e.who = "http://s|user:kim"
        e.store.refresh()
        assertNull(e.store.state.value.installId)
        e.store.form().save {}
        advanceUntilIdle()
        val kim = e.store.state.value.installId
        assertEquals("11111111-1111-4111-8111-111111111111", kim)
        assertEquals(kim, e.prefs.get("deviceCal.http://s|user:kim.installId"))
        assertEquals(ownId, e.prefs.get("deviceCal.http://s|user:alex.installId"), "the first user's source is untouched")
        // Back to the first user: theirs, not kim's.
        e.who = "http://s|user:alex"
        e.store.refresh()
        assertEquals(ownId, e.store.state.value.installId)
        assertEquals(setOf("holidays"), e.store.state.value.unticked)
    }

    @Test
    fun `without a known user the section is off and nothing is pushed or saved`() = runTest {
        val e = on()
        e.who = null
        e.store.refresh()
        assertNull(e.store.state.value.installId)
        e.store.onForeground()
        advanceUntilIdle()
        assertEquals(0, e.puts())
        val form = e.store.form()
        form.save {}
        advanceUntilIdle()
        assertEquals(0, e.puts(), "no source is made for nobody")
        assertEquals(Msg.NOT_SAVED, form.errors.value.single().msg)
    }

    @Test
    fun `a save that returns after the user changed keeps nothing for the new user`() = runTest {
        val e = env()
        e.server.latency = { if (it.startsWith("/api/integrations/calendar/devices")) 500L else 0L }
        e.who = "http://s|user:alex"
        e.store.refresh()
        e.store.form().save {}
        testScheduler.advanceTimeBy(100)
        testScheduler.runCurrent()
        e.who = "http://s|user:kim"
        advanceUntilIdle()
        e.store.refresh()
        assertNull(e.store.state.value.installId, "kim did not turn anything on")
        assertEquals("", e.prefs.get("deviceCal.http://s|user:kim.installId").orEmpty())
        assertEquals(
            "11111111-1111-4111-8111-111111111111",
            e.prefs.get("deviceCal.http://s|user:alex.installId"),
            "the server holds alex's source: kept under alex, so a next Opslaan does not make a second one",
        )
    }

    @Test
    fun `a push that returns after the user changed does not debounce the new users first push`() = runTest {
        val e = on()
        e.server.latency = { if (it.startsWith("/api/integrations/calendar/devices")) 500L else 0L }
        e.prefs.set("deviceCal.http://s|user:kim.installId", "44444444-4444-4444-8444-444444444444")
        e.store.push()
        testScheduler.advanceTimeBy(100)
        testScheduler.runCurrent()
        e.who = "http://s|user:kim"
        // The store already holds kim before the old push answers.
        e.store.refresh()
        advanceUntilIdle()
        assertEquals(1, e.puts())
        e.store.onForeground()
        advanceUntilIdle()
        assertEquals(2, e.puts(), "kim's first push is not held back by the previous user's push")
    }

    @Test
    fun `a 410 for one user forgets only that users source`() = runTest {
        val e = on { _, _, _ -> Answer(410, problem("DEVICE_REMOVED")) }
        e.prefs.set("deviceCal.http://s|user:kim.installId", "44444444-4444-4444-8444-444444444444")
        e.store.push()
        advanceUntilIdle()
        assertNull(e.store.state.value.installId)
        assertEquals("44444444-4444-4444-8444-444444444444", e.prefs.get("deviceCal.http://s|user:kim.installId"), "kim's source is not touched")
    }

    @Test
    fun `the own source is the device feed with this install id`() = runTest {
        val e = on()
        val i = ApiJson.decodeFromString(
            dev.garmincoach.mobile.api.IntegrationsResponse.serializer(),
            """{"calendar":{"feeds":[{"id":1,"label":"Werk","status":"OK","kind":"ICS"},{"id":8,"label":"iPad","status":"OK","kind":"DEVICE","stale":true,"installId":"33333333-3333-4333-8333-333333333333"},$feedJson]}}""",
        )
        assertEquals(9L, e.store.ownFeed(i)?.id)
        assertNull(on().store.ownFeed(null))
        assertNull(env().store.ownFeed(i), "off: no own source")
    }

    // ---- ADR 0023 R4: a source survives a change of the server address ----

    private val oldKey = "http://old.local:8080|user:a"
    private val newKey = "https://new.example|user:a"

    /** The owner's state: the id under the old address, the server lists it (stale, last push six days ago). */
    private val staleFeedJson = """{"id":9,"label":"iPhone","status":"OK","lastFetchedAt":"2026-11-25T21:21:00Z","kind":"DEVICE","stale":true,"installId":"$ownId"}"""
    private fun integrationsJson(vararg feeds: String) = """{"calendar":{"feeds":[${feeds.joinToString(",")}]}}"""

    private fun TestScope.moved(
        prefs: InMemoryStore = InMemoryStore(mapOf("deviceCal.$oldKey.installId" to ownId, "deviceCal.$oldKey.unticked" to "holidays")),
        /** The GET answers per user: the argument is the identity the phone is logged in as at the moment the server answers. */
        get: (who: String?) -> Answer = { Answer(body = integrationsJson(staleFeedJson)) },
        put: () -> Answer = { Answer(body = feedJson) },
    ): Env {
        var who: () -> String? = { null }
        val e = env(prefs = prefs, handler = { m, p, _ -> if (m == "GET" && p == "/api/integrations") get(who()) else put() })
        who = { e.who }
        e.who = newKey
        e.store.refresh()
        return e
    }

    private fun Env.reads() = server.seen.count { it.method == "GET" && it.path == "/api/integrations" }

    @Test
    fun `a source turned on under one server address is pushed again after the address changes when the server lists its install id`() = runTest {
        val e = moved()
        assertNull(e.store.state.value.installId, "the new address holds no id yet")
        e.store.onForeground()
        advanceUntilIdle()
        val put = e.server.seen.single { it.method == "PUT" }
        assertEquals("/api/integrations/calendar/devices/$ownId", put.path)
        assertEquals(ownId, e.store.state.value.installId, "the section is ON")
        assertEquals(ownId, e.prefs.get("deviceCal.$newKey.installId"))
        assertEquals(ownId, e.prefs.get("deviceCal.$oldKey.installId"), "the old key stays (another server may still use it)")
    }

    @Test
    fun `adoption copies the unticked set of the key it came from`() = runTest {
        val e = moved()
        e.store.onForeground()
        advanceUntilIdle()
        assertEquals(setOf("holidays"), e.store.state.value.unticked)
        assertEquals("holidays", e.prefs.get("deviceCal.$newKey.unticked"))
        assertEquals(listOf(listOf("home", "work")), e.bridge.asked, "the copied selection decides what is read")
    }

    @Test
    fun `an install id the server does not list is never adopted and nothing is pushed`() = runTest {
        val e = moved(get = { Answer(body = integrationsJson("""{"id":8,"label":"iPad","status":"OK","kind":"DEVICE","stale":false,"installId":"33333333-3333-4333-8333-333333333333"}""")) })
        e.store.onForeground()
        advanceUntilIdle()
        assertEquals(1, e.reads())
        assertNull(e.store.state.value.installId)
        assertEquals("", e.prefs.get("deviceCal.$newKey.installId").orEmpty())
        assertEquals(0, e.puts())
    }

    @Test
    fun `without any stored install id a push trigger makes no integrations read`() = runTest {
        val e = env()
        e.store.onForeground()
        e.store.onStoreChanged()
        advanceUntilIdle()
        assertEquals(0, e.reads())
        assertEquals(0, e.puts())
    }

    @Test
    fun `the integrations read for adoption happens at most once per launch and key`() = runTest {
        val e = moved(get = { Answer(body = integrationsJson()) })
        repeat(3) { e.store.onForeground(); e.store.onStoreChanged(); advanceUntilIdle(); e.now += 100 }
        assertEquals(1, e.reads())
    }

    @Test
    fun `a failed adoption read is tried again at the next trigger`() = runTest {
        var fail = true
        val e = moved(get = { if (fail) Answer(503, problem("UNAVAILABLE")) else Answer(body = integrationsJson(staleFeedJson)) })
        e.store.onForeground()
        advanceUntilIdle()
        assertEquals(1, e.reads())
        assertNull(e.store.state.value.installId, "a failed read adopts nothing")
        fail = false
        e.now += 100
        e.store.onForeground()
        advanceUntilIdle()
        assertEquals(2, e.reads(), "the failed read did not count as looked up")
        assertEquals(ownId, e.store.state.value.installId)
        assertEquals(1, e.puts())
    }

    @Test
    fun `the unticked set is copied from the key saved most recently`() = runTest {
        // Two keys hold the id; the one that sorts first (http) was saved earlier than the other (https).
        val e = moved(
            prefs = InMemoryStore(
                mapOf(
                    "deviceCal.http://a.example|user:a.installId" to ownId, "deviceCal.http://a.example|user:a.unticked" to "work", "deviceCal.http://a.example|user:a.savedAt" to "100",
                    "deviceCal.https://b.example|user:a.installId" to ownId, "deviceCal.https://b.example|user:a.unticked" to "holidays", "deviceCal.https://b.example|user:a.savedAt" to "200",
                ),
            ),
        )
        e.store.onForeground()
        advanceUntilIdle()
        assertEquals(setOf("holidays"), e.store.state.value.unticked, "the newer key's selection, not the first in sorted order")
        assertEquals("holidays", e.prefs.get("deviceCal.$newKey.unticked"))
    }

    @Test
    fun `a 410 after adoption turns the section off`() = runTest {
        val e = moved(put = { Answer(410, problem("DEVICE_REMOVED")) })
        e.store.onForeground()
        advanceUntilIdle()
        // The adoption happened: its push went to the adopted id, and the old key still holds the id.
        assertEquals("/api/integrations/calendar/devices/$ownId", e.server.seen.single { it.method == "PUT" }.path)
        assertEquals(ownId, e.prefs.get("deviceCal.$oldKey.installId"))
        assertNull(e.store.state.value.installId)
        assertEquals("", e.prefs.get("deviceCal.$newKey.installId").orEmpty())
    }

    @Test
    fun `another user on the same phone never adopts the first user's id`() = runTest {
        // The server answers per user: a's list holds the id, b's is empty. a's read is in flight while a logs out and b logs in.
        val a = "https://new.example|user:a"
        val b = "https://new.example|user:b"
        val e = moved(
            prefs = InMemoryStore(mapOf("deviceCal.http://old.local:8080|user:a.installId" to ownId)),
            get = { who -> Answer(body = if (who == a) integrationsJson(staleFeedJson) else integrationsJson()) },
        )
        e.server.latency = { path -> if (path == "/api/integrations") 1_000L else 0L }
        e.who = a
        e.store.onForeground()
        runCurrent()
        assertEquals(1, e.reads(), "a's read has been sent and is waiting for its answer")
        e.who = b
        advanceUntilIdle()
        assertNull(e.store.state.value.installId)
        assertEquals("", e.prefs.get("deviceCal.$b.installId").orEmpty())
        assertEquals("", e.prefs.get("deviceCal.$a.installId").orEmpty())
        assertEquals(0, e.puts())
    }

    @Test
    fun `the page's own list adopts without a second read`() = runTest {
        val e = moved()
        e.store.adoptFrom(ApiJson.decodeFromString(dev.garmincoach.mobile.api.IntegrationsResponse.serializer(), integrationsJson(staleFeedJson)))
        advanceUntilIdle()
        assertEquals(ownId, e.store.state.value.installId)
        assertEquals(0, e.reads())
        assertEquals(1, e.puts())
    }
}
