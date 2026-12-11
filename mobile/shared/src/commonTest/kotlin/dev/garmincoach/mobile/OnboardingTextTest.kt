package dev.garmincoach.mobile

import dev.garmincoach.mobile.api.Backfill
import dev.garmincoach.mobile.api.GarminMode
import dev.garmincoach.mobile.api.OnboardingStep
import dev.garmincoach.mobile.api.SyncRun
import dev.garmincoach.mobile.i18n.Lang
import dev.garmincoach.mobile.i18n.onboarding
import dev.garmincoach.mobile.text.OnboardingText
import dev.garmincoach.mobile.text.StripInput
import dev.garmincoach.mobile.text.StripKind
import dev.garmincoach.mobile.text.StripWhere
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** ADR 0033 section 4: the week strip's state table, first match. */
class OnboardingTextTest {
    private fun b(planned: Int = 180, daysIn: Int = 0, withData: Int = 0, needs: Int = 14, complete: Boolean = false, active: Boolean = true) =
        Backfill(planned, daysIn, withData, needs, complete, active)

    private fun input(
        backfill: Backfill?,
        mode: GarminMode = GarminMode.CONNECTED,
        running: Boolean = false,
        lastRun: SyncRun? = null,
        where: StripWhere = StripWhere.FLOW,
    ) = StripInput(mode, backfill, running, lastRun, where)

    private fun strip(i: StripInput) = OnboardingText.strip(Lang.NL, i)
    private val failedRun = SyncRun(1, "MANUAL", "FAILED", "2026-12-05T09:00:00Z")

    @Test
    fun `the strip has ceil of days planned over seven ticks`() {
        assertEquals(26, OnboardingText.tickCount(180))
        assertEquals(2, OnboardingText.tickCount(10))
        assertEquals(1, OnboardingText.tickCount(0))
        assertEquals(1, OnboardingText.tickCount(7))
        assertEquals(2, OnboardingText.tickCount(8))
    }

    @Test
    fun `pending shows the key line in the flow and nothing on Vandaag`() {
        val flow = strip(input(null, GarminMode.PENDING))
        assertEquals(StripKind.NO_KEY, flow?.kind)
        assertEquals(Lang.NL.onboarding["strip.noKey"], flow?.line)
        assertNull(strip(input(null, GarminMode.PENDING, where = StripWhere.TODAY)))
    }

    @Test
    fun `no Garmin has no strip`() {
        assertNull(strip(input(null, GarminMode.NONE)))
        assertNull(strip(input(b(), GarminMode.NONE)))
    }

    @Test
    fun `connected without a backfill answer has no strip`() {
        assertNull(strip(input(null)))
    }

    @Test
    fun `no days with data is progress with the start line and no announcement`() {
        val s = assertNotNull(strip(input(b(daysIn = 0, withData = 0))))
        assertEquals(StripKind.PROGRESS, s.kind)
        assertEquals(26, s.ticks)
        assertEquals(0, s.filled)
        assertFalse(s.announce)
        assertTrue(s.line.contains("0") && s.line.contains("180"), s.line)
    }

    @Test
    fun `some days with data under the need is the learning line`() {
        val s = assertNotNull(strip(input(b(daysIn = 5, withData = 2, planned = 10))))
        assertEquals(StripKind.PROGRESS, s.kind)
        assertEquals(1, s.filled)
        assertFalse(s.announce)
        assertTrue(s.sub?.contains("14") == true && s.sub.contains("2"), s.sub)
    }

    @Test
    fun `enough days with data while it runs is the known line and is announced`() {
        val s = assertNotNull(strip(input(b(daysIn = 30, withData = 14))))
        assertEquals(StripKind.PROGRESS, s.kind)
        assertTrue(s.announce)
        assertEquals(Lang.NL.onboarding["strip.sub.known"], s.sub)
    }

    @Test
    fun `filled ticks never pass the ticks`() {
        val s = assertNotNull(strip(input(b(planned = 180, daysIn = 180, withData = 3, active = true))))
        assertEquals(s.ticks, s.filled)
    }

    @Test
    fun `all days in but not complete is the rest state`() {
        val s = assertNotNull(strip(input(b(planned = 10, daysIn = 10, withData = 3, complete = false))))
        assertEquals(StripKind.REST, s.kind)
        assertNotNull(s.sub)
    }

    @Test
    fun `complete is done with the days that have data`() {
        val s = assertNotNull(strip(input(b(planned = 10, daysIn = 10, withData = 20, needs = 14, complete = true, active = false))))
        assertEquals(StripKind.DONE, s.kind)
        assertNull(s.sub)
        assertTrue(s.announce)
        assertTrue(s.line.contains("20"), s.line)
    }

    @Test
    fun `complete with a short history names how many days are still needed`() {
        val s = assertNotNull(strip(input(b(planned = 10, daysIn = 10, withData = 11, needs = 14, complete = true, active = false))))
        assertTrue(s.sub?.contains("3") == true, s.sub)
        val one = assertNotNull(strip(input(b(planned = 10, daysIn = 10, withData = 13, needs = 14, complete = true, active = false))))
        assertEquals(Lang.NL.onboarding["strip.sub.shortOne"], one.sub)
    }

    @Test
    fun `complete with one day with data uses the singular line`() {
        val s = assertNotNull(strip(input(b(planned = 10, daysIn = 10, withData = 1, complete = true, active = false))))
        assertEquals(Lang.NL.onboarding["strip.doneOne"], s.line)
    }

    @Test
    fun `a failed run with days missing and nothing running is the failed state`() {
        val s = assertNotNull(strip(input(b(daysIn = 40, withData = 20), lastRun = failedRun)))
        assertEquals(StripKind.FAILED, s.kind)
        assertFalse(s.announce)
        assertNull(strip(input(b(daysIn = 40, withData = 20), running = true, lastRun = failedRun))?.takeIf { it.kind == StripKind.FAILED })
        assertEquals(StripKind.DONE, strip(input(b(planned = 10, daysIn = 10, withData = 20, complete = true, active = false), lastRun = failedRun))?.kind)
    }

    @Test
    fun `Vandaag shows the strip only while it is active or in the session that saw it finish`() {
        val active = input(b(daysIn = 5, withData = 2), where = StripWhere.TODAY)
        assertTrue(OnboardingText.stripShown(strip(active), active, false))
        val done = input(b(planned = 10, daysIn = 10, withData = 20, complete = true, active = false), where = StripWhere.TODAY)
        assertFalse(OnboardingText.stripShown(strip(done), done, false))
        assertTrue(OnboardingText.stripShown(strip(done), done, true))
        val rest = input(b(planned = 10, daysIn = 10, withData = 3, complete = false, active = false), where = StripWhere.TODAY)
        assertFalse(OnboardingText.stripShown(strip(rest), rest, true))
        val flowDone = input(b(planned = 10, daysIn = 10, withData = 20, complete = true, active = false))
        assertTrue(OnboardingText.stripShown(strip(flowDone), flowDone, false), "the flow draws every connected state")
        val none = input(null, GarminMode.NONE, where = StripWhere.TODAY)
        assertFalse(OnboardingText.stripShown(strip(none), none, true))
    }

    @Test
    fun `Vandaag speaks of the first sync only while it is active and learning`() {
        assertTrue(OnboardingText.firstSyncHeadline(b(withData = 2), GarminMode.CONNECTED))
        assertFalse(OnboardingText.firstSyncHeadline(b(withData = 14), GarminMode.CONNECTED))
        assertFalse(OnboardingText.firstSyncHeadline(b(withData = 2, active = false), GarminMode.CONNECTED))
        assertFalse(OnboardingText.firstSyncHeadline(b(withData = 2), GarminMode.PENDING))
        assertFalse(OnboardingText.firstSyncHeadline(null, GarminMode.CONNECTED))
    }

    @Test
    fun `the coach note waits only while the first sync is active and the coach is on`() {
        assertTrue(OnboardingText.coachReading(b(), GarminMode.CONNECTED, true))
        assertFalse(OnboardingText.coachReading(b(), GarminMode.CONNECTED, false))
        assertFalse(OnboardingText.coachReading(b(active = false), GarminMode.CONNECTED, true))
        assertFalse(OnboardingText.coachReading(b(), GarminMode.NONE, true))
    }

    @Test
    fun `the captions name the step and Welkom has none`() {
        assertNull(OnboardingText.caption(OnboardingStep.WELCOME, Lang.NL))
        assertNull(OnboardingText.spoken(OnboardingStep.WELCOME, Lang.NL))
        val caption = OnboardingText.caption(OnboardingStep.FUNCTIONS, Lang.NL).orEmpty()
        assertTrue(caption.contains("2") && caption.contains("Functies"), caption)
        assertTrue(OnboardingText.spoken(OnboardingStep.GARMIN, Lang.NL)?.contains("1") == true)
        assertEquals(OnboardingText.title(OnboardingStep.WELCOME, Lang.NL), OnboardingText.title(OnboardingStep.UNKNOWN, Lang.NL))
    }
}
