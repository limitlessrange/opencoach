package dev.garmincoach.mobile

import dev.garmincoach.mobile.api.ApiJson
import dev.garmincoach.mobile.api.Feel
import dev.garmincoach.mobile.api.NotificationDevice
import dev.garmincoach.mobile.api.NotificationSettings
import dev.garmincoach.mobile.api.NotificationTestResult
import dev.garmincoach.mobile.api.WeighCadence
import dev.garmincoach.mobile.api.WorkoutFeel
import dev.garmincoach.mobile.format.instantEpochSeconds
import dev.garmincoach.mobile.format.dateTimeParts
import dev.garmincoach.mobile.i18n.Lang
import dev.garmincoach.mobile.text.NotifyText
import dev.garmincoach.mobile.text.StatusAction
import dev.garmincoach.mobile.text.TestOutcome
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The wording of Instellingen › Meldingen and the feel window (design D79 sections 2 and 3, ADR 0031 section 10). */
class NotifyTextTest {
    private val settings = ApiJson.decodeFromString(NotificationSettings.serializer(), Fixtures.notifySettings)
    private val devices = ApiJson.decodeFromString(kotlinx.serialization.builtins.ListSerializer(NotificationDevice.serializer()), Fixtures.notifyDevices)
    private val now = instantEpochSeconds("2026-12-02T10:00:00Z")!!

    @Test
    fun `a quiet hours step is 15 minutes and wraps past midnight`() {
        assertEquals("21:45", NotifyText.step("21:30", up = true))
        assertEquals("21:15", NotifyText.step("21:30", up = false))
        assertEquals("00:00", NotifyText.step("23:45", up = true))
        assertEquals("23:45", NotifyText.step("00:00", up = false))
    }

    @Test
    fun `an off-grid time snaps to the grid on its first step`() {
        assertEquals("21:30", NotifyText.step("21:20", up = true))
        assertEquals("21:15", NotifyText.step("21:20", up = false))
    }

    @Test
    fun `a time is spoken as hours and minutes`() {
        assertEquals("21 uur 30", NotifyText.spokenTime("21:30", Lang.NL))
        assertEquals("7 uur", NotifyText.spokenTime("07:00", Lang.NL))
        assertEquals("21:30", NotifyText.spokenTime("21:30", Lang.EN))
    }

    @Test
    fun `equal from and until mean no quiet hours`() {
        assertTrue(NotifyText.noQuietHours(settings.copy(quietFrom = "07:00", quietTo = "07:00")))
        assertEquals(false, NotifyText.noQuietHours(settings))
    }

    @Test
    fun `when reads the clock today and the day name later`() {
        val clock = dateTimeParts("2026-12-02T10:30:00Z")!!.second
        assertEquals(clock, NotifyText.whenWords(instantEpochSeconds("2026-12-02T10:30:00Z")!!, now, Lang.NL))
        assertTrue(NotifyText.whenWords(now + 86_400, now, Lang.NL).startsWith("morgen "))
        assertTrue(NotifyText.whenWords(now + 86_400, now, Lang.EN).startsWith("tomorrow "))
        assertTrue(Regex("""^[a-z]+ \d{1,2} [a-z]+$""").matches(NotifyText.whenWords(now + 7 * 86_400, now, Lang.NL)), NotifyText.whenWords(now + 7 * 86_400, now, Lang.NL))
    }

    @Test
    fun `the root row says Aan when a device is on`() {
        assertEquals("Aan", NotifyText.rootValue(settings, devices, now, Lang.NL))
        assertEquals("On", NotifyText.rootValue(settings, devices, now, Lang.EN))
    }

    @Test
    fun `the root row says Nog niet aan without an enabled device`() {
        assertEquals("Nog niet aan", NotifyText.rootValue(settings, devices.map { it.copy(enabled = false) }, now, Lang.NL))
        assertEquals("Nog niet aan", NotifyText.rootValue(settings, emptyList(), now, Lang.NL))
    }

    @Test
    fun `the root row says Alles uit when the master switch is off whatever the devices`() {
        assertEquals("Uit", NotifyText.rootValue(settings.copy(enabled = false), devices, now, Lang.NL))
    }

    @Test
    fun `the root row names the pause and an ended pause is no pause`() {
        val paused = settings.copy(pausedUntil = "2026-12-02T10:30:00Z")
        assertTrue(NotifyText.rootValue(paused, devices, now, Lang.NL)!!.startsWith("Stil tot "))
        assertEquals("Aan", NotifyText.rootValue(paused, devices, now + 3600, Lang.NL))
    }

    @Test
    fun `the root row waits for both reads`() {
        assertNull(NotifyText.rootValue(null, devices, now, Lang.NL))
        assertNull(NotifyText.rootValue(settings, null, now, Lang.NL))
    }

    @Test
    fun `the status line counts the devices that are on`() {
        assertEquals("Aan op 1 apparaat.", NotifyText.status(settings, devices, now, Lang.NL)?.text)
        assertEquals("Aan op 2 apparaten.", NotifyText.status(settings, devices.map { it.copy(enabled = true) }, now, Lang.NL)?.text)
        assertEquals("On for 1 device.", NotifyText.status(settings, devices, now, Lang.EN)?.text)
        assertEquals("Nog op geen apparaat aan.", NotifyText.status(settings, emptyList(), now, Lang.NL)?.text)
    }

    @Test
    fun `the status line offers Hervatten in a pause and Alles weer aan when everything is off`() {
        assertEquals(StatusAction.NONE, NotifyText.status(settings, devices, now, Lang.NL)?.action)
        assertEquals(StatusAction.RESUME, NotifyText.status(settings.copy(pausedUntil = "2026-12-02T10:30:00Z"), devices, now, Lang.NL)?.action)
        val off = NotifyText.status(settings.copy(enabled = false), devices, now, Lang.NL)
        assertEquals("Alles staat uit.", off?.text)
        assertEquals(StatusAction.ALL_ON, off?.action)
    }

    @Test
    fun `the weigh row reads the cadence alone without a plan and Uit when off`() {
        assertEquals("Elke week", NotifyText.weighValue(settings, Lang.NL))
        assertEquals("Every 2 weeks", NotifyText.weighValue(settings.copy(weighCadence = WeighCadence.BIWEEKLY), Lang.EN))
        assertEquals("Uit", NotifyText.weighValue(settings.copy(weighCadence = WeighCadence.OFF), Lang.NL))
        assertEquals("Elke week", NotifyText.weighValue(settings.copy(types = settings.types.copy(weighIn = false)), Lang.NL), "weighCadence is the single source (ADR 0031 A1)")
    }

    @Test
    fun `the weigh row reads Op je weegdagen and the days with a plan`() {
        val plan = settings.copy(weighDays = listOf(1, 3, 5))
        assertEquals("Op je weegdagen · Ma, wo, vr", NotifyText.weighValue(plan, Lang.NL))
        assertEquals("On your weigh days · Mon, Wed, Fri", NotifyText.weighValue(plan, Lang.EN))
        assertEquals("Uit", NotifyText.weighValue(plan.copy(weighCadence = WeighCadence.OFF), Lang.NL), "T2 off stays Uit under a plan")
        assertEquals("Op je weegdagen · Elke dag", NotifyText.weighValue(settings.copy(weighDays = (1..7).toList()), Lang.NL))
    }

    @Test
    fun `the T2 sub line follows the plan and loses the weigh day without one`() {
        assertEquals("Op je weegdagen 's ochtends, als je die dag nog niet gewogen bent. Schommelt je gewicht veel, dan soms een extra keer.", NotifyText.weighSub(settings.copy(weighDays = listOf(2)), Lang.NL))
        assertEquals("Een herinnering als je een tijd niet gewogen bent. Schommelt je gewicht veel, dan soms een extra keer.", NotifyText.weighSub(settings, Lang.NL))
        assertEquals("A reminder if you haven't weighed in for a while. If your weight moves around a lot, sometimes an extra one.", NotifyText.weighSub(settings, Lang.EN))
    }

    @Test
    fun `plan mode is days set and the plan cadence is stored then suggested then weekly`() {
        assertEquals(false, NotifyText.planMode(settings))
        assertEquals(true, NotifyText.planMode(settings.copy(weighDays = listOf(7))))
        assertEquals(WeighCadence.BIWEEKLY, NotifyText.planCadence(settings.copy(weighCadence = WeighCadence.BIWEEKLY, suggestedWeighCadence = WeighCadence.WEEKLY)))
        assertEquals(WeighCadence.BIWEEKLY, NotifyText.planCadence(settings.copy(weighCadence = WeighCadence.OFF, suggestedWeighCadence = WeighCadence.BIWEEKLY)))
        assertEquals(WeighCadence.WEEKLY, NotifyText.planCadence(settings.copy(weighCadence = WeighCadence.OFF, suggestedWeighCadence = null)))
        assertEquals(WeighCadence.WEEKLY, NotifyText.planCadence(settings.copy(weighCadence = WeighCadence.OFF, suggestedWeighCadence = WeighCadence.OFF)))
    }

    @Test
    fun `the pause for the morning ends at the next end of quiet hours`() {
        val s = settings.copy(quietTo = "07:00")
        val end = NotifyText.nextQuietEnd(s, now)
        assertTrue(end > now && end - now <= 86_400, "within the next 24 hours: ${end - now}")
        assertEquals("07:00", dateTimeParts(epochToIso(end))?.second, "on the device clock")
    }

    private fun epochToIso(epoch: Long): String {
        val day = dev.garmincoach.mobile.format.CalendarDate.fromEpochDay(epoch.floorDiv(86_400L))
        val s = epoch.mod(86_400L)
        fun two(n: Long) = n.toString().padStart(2, '0')
        return "${day}T${two(s / 3600)}:${two(s % 3600 / 60)}:${two(s % 60)}Z"
    }

    @Test
    fun `a device row says Toegevoegd with the date or that the last notification did not arrive`() {
        assertEquals("Toegevoegd 1 dec", NotifyText.deviceSupporting(devices[0], Lang.NL))
        assertEquals("De laatste melding kwam niet aan", NotifyText.deviceSupporting(devices[1], Lang.NL))
        assertEquals("The last notification didn't arrive", NotifyText.deviceSupporting(devices[1], Lang.EN))
    }

    @Test
    fun `a failure before a later success is not failing`() {
        val d = devices[0].copy(lastFailureAt = "2026-12-01T19:00:00Z", lastSuccessAt = "2026-12-02T07:45:00Z")
        assertEquals(false, NotifyText.failing(d))
        assertTrue(NotifyText.failing(d.copy(lastFailureAt = "2026-12-02T08:00:00Z")))
    }

    @Test
    fun `the device footnote adds the last notification when there was one`() {
        assertEquals("Toegevoegd 1 dec · laatste melding 2 dec", NotifyText.deviceFootnote(devices[0], Lang.NL))
        assertEquals("Toegevoegd 2 dec", NotifyText.deviceFootnote(devices[1], Lang.NL))
    }

    @Test
    fun `a test answer maps to sent gone wait refused or failed`() {
        assertEquals(TestOutcome.Sent, NotifyText.testOutcome(NotificationTestResult(true, 201, null)))
        assertEquals(TestOutcome.Gone, NotifyText.testOutcome(NotificationTestResult(false, 404, "x")))
        assertEquals(TestOutcome.Gone, NotifyText.testOutcome(NotificationTestResult(false, 410, "x")))
        assertEquals(TestOutcome.Wait, NotifyText.testOutcome(NotificationTestResult(false, 429, "x")))
        assertEquals(TestOutcome.Refused(403, "BadJwtToken"), NotifyText.testOutcome(NotificationTestResult(false, 403, "BadJwtToken")))
        assertEquals(TestOutcome.Failed, NotifyText.testOutcome(NotificationTestResult(false, 503, "x")))
        assertEquals(TestOutcome.Failed, NotifyText.testOutcome(NotificationTestResult(false, null, null)))
    }

    @Test
    fun `a refused test names the status and the reason as sent`() {
        assertEquals("De meldingendienst weigerde de melding (403): BadJwtToken", NotifyText.testWords(TestOutcome.Refused(403, "BadJwtToken"), Lang.NL))
        assertEquals("The push service refused the notification (403): BadJwtToken", NotifyText.testWords(TestOutcome.Refused(403, "BadJwtToken"), Lang.EN))
    }

    // ---- the feel window: today <= the workout's date + 7 ----

    private val stored = WorkoutFeel(Feel.HARD, "Zware benen na de rust.", "2026-11-22T09:15:00Z")

    @Test
    fun `nothing stored inside the window asks and day 7 still asks`() {
        assertEquals(NotifyText.FeelBlock.Ask, NotifyText.feelBlock("2026-11-22", "2026-11-22", null))
        assertEquals(NotifyText.FeelBlock.Ask, NotifyText.feelBlock("2026-11-22", "2026-11-29", null))
    }

    @Test
    fun `nothing stored after day 7 shows no block`() {
        assertEquals(NotifyText.FeelBlock.None, NotifyText.feelBlock("2026-11-22", "2026-11-30", null))
    }

    @Test
    fun `a stored feel is editable inside the window and read only after it`() {
        assertEquals(NotifyText.FeelBlock.Saved(stored, editable = true), NotifyText.feelBlock("2026-11-22", "2026-11-29", stored))
        assertEquals(NotifyText.FeelBlock.Saved(stored, editable = false), NotifyText.feelBlock("2026-11-22", "2026-11-30", stored))
    }

    @Test
    fun `a closed answer from the server beats the device day count`() {
        assertEquals(NotifyText.FeelBlock.None, NotifyText.feelBlock("2026-11-22", "2026-11-23", null, closed = true))
        assertEquals(NotifyText.FeelBlock.Saved(stored, editable = false), NotifyText.feelBlock("2026-11-22", "2026-11-23", stored, closed = true))
    }

    @Test
    fun `the suggested cadence is listed first`() {
        assertEquals(listOf(WeighCadence.WEEKLY, WeighCadence.BIWEEKLY, WeighCadence.OFF), NotifyText.cadenceChoices(WeighCadence.WEEKLY))
        assertEquals(listOf(WeighCadence.WEEKLY, WeighCadence.BIWEEKLY, WeighCadence.OFF), NotifyText.cadenceChoices(null))
        assertEquals(listOf(WeighCadence.BIWEEKLY, WeighCadence.WEEKLY, WeighCadence.OFF), NotifyText.cadenceChoices(WeighCadence.BIWEEKLY))
    }

    @Test
    fun `an unreadable date shows no block rather than a wrong one`() {
        assertEquals(NotifyText.FeelBlock.None, NotifyText.feelBlock(null, "2026-11-22", null))
        assertIs<NotifyText.FeelBlock.Saved>(NotifyText.feelBlock(null, "2026-11-22", stored))
    }

    @Test
    fun `a feel this app does not know reads as a dash`() {
        assertEquals("—", NotifyText.feelWord(Feel.UNKNOWN, Lang.NL))
        assertEquals("Zwaar", NotifyText.feelWord(Feel.HARD, Lang.NL))
        assertEquals("Tough", NotifyText.feelWord(Feel.HARD, Lang.EN))
    }

    // ---- D82 (notifications.md section 3.1): the spots due under the feel block. The t4 status is 2026-11-22 with three open spots:
    // gastrocnemius-left since today (day 1), lower-back since 2026-11-21 (day 2), gastrocnemius-right since 2026-11-19 (day 4). ----

    private val t4 = ApiJson.decodeFromString<dev.garmincoach.mobile.api.Status>(Fixtures.adrT4MorningHealing)

    @Test
    fun `a spot that started before today and is open is due for a workout of today`() {
        assertEquals(listOf("lower-back", "gastrocnemius-right"), NotifyText.dueSpots(t4, "2026-11-22").map { it.part })
    }

    @Test
    fun `the device date pre-check lets a workout of today or yesterday through only`() {
        assertTrue(NotifyText.inSpotWindow("2026-11-22", "2026-11-22"))
        assertTrue(NotifyText.inSpotWindow("2026-11-21", "2026-11-22"))
        assertFalse(NotifyText.inSpotWindow("2026-11-20", "2026-11-22"))
        assertFalse(NotifyText.inSpotWindow("2026-11-23", "2026-11-22"))
        assertFalse(NotifyText.inSpotWindow(null, "2026-11-22"))
    }

    @Test
    fun `a spot that started today is not due`() {
        assertTrue(NotifyText.dueSpots(t4, "2026-11-22").none { it.part == "gastrocnemius-left" })
    }

    @Test
    fun `a spot answered today is not due`() {
        val answered = t4.copy(recovery = t4.recovery.copy(spots = t4.recovery.spots.map { it.copy(answeredToday = true) }))
        assertTrue(NotifyText.dueSpots(answered, "2026-11-22").isEmpty())
    }

    @Test
    fun `a workout of yesterday still shows the due spots and an older one does not`() {
        assertEquals(2, NotifyText.dueSpots(t4, "2026-11-21").size)
        assertTrue(NotifyText.dueSpots(t4, "2026-11-20").isEmpty())
        assertTrue(NotifyText.dueSpots(t4, "2026-11-23").isEmpty(), "a workout of tomorrow is not the T1 window")
        assertTrue(NotifyText.dueSpots(t4, null).isEmpty())
    }

    @Test
    fun `due spots keep the status order and skip a kind this app does not know`() {
        val spots = t4.recovery.spots
        val three = spots + spots.last().copy(part = "knee-right", since = "2026-11-10") + spots.last().copy(part = "neck", kind = dev.garmincoach.mobile.api.BodyKind.UNKNOWN)
        val due = NotifyText.dueSpots(t4.copy(recovery = t4.recovery.copy(spots = three)), "2026-11-22")
        assertEquals(listOf("lower-back", "gastrocnemius-right", "knee-right"), due.map { it.part })
    }
}
