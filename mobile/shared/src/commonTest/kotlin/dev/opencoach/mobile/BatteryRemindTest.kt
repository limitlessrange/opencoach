package dev.opencoach.mobile

import dev.opencoach.mobile.api.ApiJson
import dev.opencoach.mobile.api.EnergyDay
import dev.opencoach.mobile.api.EnergyState
import dev.opencoach.mobile.api.NotificationSettings
import dev.opencoach.mobile.text.BatteryRemind
import dev.opencoach.mobile.text.BatteryShown
import dev.opencoach.mobile.text.CardVerb
import dev.opencoach.mobile.text.Remind
import dev.opencoach.mobile.text.RemindLanding
import dev.opencoach.mobile.text.RemindPlan
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** ADR 0035 section 11.12 (the table of the question's states) and 11.13 (what the tap opens), as the pure functions decide them. */
class BatteryRemindTest {
    private fun plan(r: Remind, at: String? = "20:00", yesterday: Boolean = false, card: Boolean = true) = BatteryRemind.plan(r, at, yesterday, card)

    @Test
    fun `open and failed show only while the day carries the field`() {
        assertEquals(RemindPlan.Question("20:00", null, false), plan(Remind.Open))
        assertNull(plan(Remind.Open, at = null), "answered on another device: no block")
        assertEquals(RemindPlan.Question("20:00", null, true), plan(Remind.Failed(true)))
        assertNull(plan(Remind.Failed(true), at = null), "a read dropped the field: no failure line either")
    }

    @Test
    fun `busy stands until its answer lands also when a read dropped the field`() {
        assertEquals(RemindPlan.Question("20:00", true, false), plan(Remind.Busy(true, "20:00"), at = null))
        assertEquals(RemindPlan.Question("20:00", false, false), plan(Remind.Busy(false, "20:00")))
    }

    @Test
    fun `on is the line with its time and done is nothing`() {
        assertEquals(RemindPlan.Line("20:15"), plan(Remind.On("20:15"), at = null))
        assertNull(plan(Remind.Done))
    }

    @Test
    fun `Gisteren and a page without the card have no block in any state`() {
        val all = listOf(Remind.Open, Remind.Busy(true, "20:00"), Remind.Failed(false), Remind.On("20:00"), Remind.Done)
        all.forEach {
            assertNull(plan(it, yesterday = true), "$it on Gisteren")
            assertNull(plan(it, card = false), "$it without the card")
        }
    }

    @Test
    fun `where a 200 leads the page`() {
        assertEquals(RemindLanding.GONE, BatteryRemind.landing(false, true))
        assertEquals(RemindLanding.GONE, BatteryRemind.landing(false, false))
        assertEquals(RemindLanding.LINE, BatteryRemind.landing(true, true))
        assertEquals(RemindLanding.MELDINGEN, BatteryRemind.landing(true, false), "no device: Meldingen opens")
        assertEquals(RemindLanding.LINE, BatteryRemind.landing(true, null), "a server that does not say")
    }

    private fun settings(json: String = Fixtures.adr35NotificationsDayCheckOn) = ApiJson.decodeFromString(NotificationSettings.serializer(), json)

    @Test
    fun `the row at Meldingen is there with a time and not hidden`() {
        assertEquals("20:00", BatteryRemind.meldingenTime(settings()))
        assertNull(BatteryRemind.meldingenTime(settings().copy(dayCheckAt = null)), "no time: no row")
        assertNull(BatteryRemind.meldingenTime(settings().copy(hidden = listOf("energyLow", "dayCheck"))), "hidden by the server")
        assertEquals("20:00", BatteryRemind.meldingenTime(settings().copy(hidden = listOf("energyLow"))))
        assertNull(BatteryRemind.meldingenTime(settings(Fixtures.notifySettings)), "an older server sends none")
    }

    @Test
    fun `the switch reads on only for true`() {
        assertTrue(BatteryRemind.meldingenOn(settings()))
        assertFalse(BatteryRemind.meldingenOn(settings().let { it.copy(types = it.types.copy(dayCheck = false)) }))
        assertFalse(BatteryRemind.meldingenOn(settings().let { it.copy(types = it.types.copy(dayCheck = null)) }))
    }

    private fun day(json: String) = ApiJson.decodeFromString(EnergyDay.serializer(), json)

    @Test
    fun `the tap opens the check only on an editable day with nothing answered`() {
        val new = day(Fixtures.adr35BatteryAskNew)
        assertTrue(BatteryRemind.opensCheck(new, flowOpen = false, dateError = false))
        assertFalse(BatteryRemind.opensCheck(new, flowOpen = true, dateError = false), "already open")
        assertFalse(BatteryRemind.opensCheck(new, flowOpen = false, dateError = true), "the date error stands")
        assertFalse(BatteryRemind.opensCheck(day(Fixtures.adr35BatteryAskPartial), false, false), "a day that is partly filled in: nothing opens")
        assertFalse(BatteryRemind.opensCheck(day(Fixtures.adr35BatteryAskComplete), false, false))
        assertFalse(BatteryRemind.opensCheck(new.copy(batteries = null), false, false), "a server without batteries")
        assertFalse(BatteryRemind.opensCheck(new.copy(batteries = new.batteries?.copy(editable = false)), false, false))
        assertFalse(BatteryRemind.opensCheck(new.copy(state = EnergyState.CONSENT_MISSING), false, false))
    }

    @Test
    fun `Beginnen and Verder have the heavy outline and no other verb`() {
        fun verb(json: String) = assertNotNull(BatteryShown.card(day(json).batteries, null, yesterday = false, dateError = false)?.verb)
        assertEquals(CardVerb.START, verb(Fixtures.adr35BatteryAskNew))
        assertTrue(BatteryShown.heavyOutline(verb(Fixtures.adr35BatteryAskNew)), "Beginnen")
        assertEquals(CardVerb.RESUME, verb(Fixtures.adr35BatteryAskPartial))
        assertTrue(BatteryShown.heavyOutline(verb(Fixtures.adr35BatteryAskPartial)), "Verder")
        assertEquals(CardVerb.CHANGE, verb(Fixtures.adr35BatteryAskComplete))
        assertFalse(BatteryShown.heavyOutline(verb(Fixtures.adr35BatteryAskComplete)), "Aanpassen")
    }
}
