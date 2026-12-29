package dev.opencoach.mobile

import dev.opencoach.mobile.api.Backfill
import dev.opencoach.mobile.api.GarminMode
import dev.opencoach.mobile.api.OnboardingStep
import dev.opencoach.mobile.api.SyncRun
import dev.opencoach.mobile.i18n.Lang
import dev.opencoach.mobile.i18n.onboarding
import dev.opencoach.mobile.text.OnboardingText
import dev.opencoach.mobile.text.Strip
import dev.opencoach.mobile.text.StripInput
import dev.opencoach.mobile.text.StripKind
import dev.opencoach.mobile.text.StripWhere
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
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
        never: Boolean = false,
    ) = StripInput(mode, backfill, running, lastRun, where, never)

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

    // ---- ADR 0048 R22 (#54): nothing was ever fetched and the first sync is not active ----

    private fun never(backfill: Backfill?, running: Boolean = false, lastRun: SyncRun? = null, mode: GarminMode = GarminMode.CONNECTED, where: StripWhere = StripWhere.TODAY) =
        input(backfill, mode, running, lastRun, where, never = true)

    private fun waiting(i: StripInput): Strip {
        val s = assertNotNull(strip(i))
        assertEquals(StripKind.WAITING, s.kind)
        assertEquals(Lang.NL.onboarding["strip.waiting"], s.line)
        assertNull(s.sub, "no sub line")
        assertEquals(0, s.ticks, "no ticks")
        assertEquals(0, s.filled)
        assertFalse(s.announce)
        return s
    }

    @Test
    fun `a server whose sync is off and that never ran shows the waiting line`() {
        val i = never(null)
        waiting(i)
        assertTrue(OnboardingText.stripShown(strip(i), i, false))
        assertTrue(OnboardingText.stripOwnsFetching(strip(i), i, true))
    }

    @Test
    fun `a backfill that is not active and not complete with no run shows the waiting line`() {
        val i = never(b(daysIn = 0, withData = 0, active = false))
        waiting(i)
        assertTrue(OnboardingText.stripShown(strip(i), i, false))
    }

    @Test
    fun `a failed last run of a day with nothing fetched is the failed strip without ticks when there is no backfill`() {
        val i = never(null, lastRun = failedRun)
        val s = assertNotNull(strip(i))
        assertEquals(StripKind.FAILED, s.kind)
        assertEquals(Lang.NL.onboarding["strip.failed"], s.line)
        assertEquals(0, s.ticks)
        assertTrue(OnboardingText.stripShown(s, i, false))
        assertTrue(OnboardingText.stripOwnsFetching(s, i, true))
    }

    @Test
    fun `a failed last run with an inactive backfill keeps the ticks of the failed strip`() {
        val i = never(b(daysIn = 40, withData = 0, active = false), lastRun = failedRun)
        val s = assertNotNull(strip(i))
        assertEquals(StripKind.FAILED, s.kind)
        assertEquals(26, s.ticks)
        assertTrue(OnboardingText.stripShown(s, i, false))
    }

    @Test
    fun `a failed last run while a new run is under way is the waiting line again`() {
        waiting(never(null, running = true, lastRun = failedRun))
    }

    @Test
    fun `a first sync that is active keeps its progress strip and is not the waiting one`() {
        val i = never(b(daysIn = 5, withData = 0))
        assertEquals(StripKind.PROGRESS, strip(i)?.kind)
        assertFalse(OnboardingText.stripOwnsFetching(strip(i), i, true), "the fetching statement of the progress strip is its own")
    }

    @Test
    fun `a day with a sync time is not the waiting state and shows nothing when the first sync is not active`() {
        val i = input(b(daysIn = 5, withData = 2, active = false), where = StripWhere.TODAY)
        assertNotEquals(StripKind.WAITING, strip(i)?.kind)
        assertFalse(OnboardingText.stripShown(strip(i), i, false))
        val none = input(null, where = StripWhere.TODAY)
        assertNull(strip(none))
        assertFalse(OnboardingText.stripShown(strip(none), none, false))
    }

    @Test
    fun `a complete backfill is never the waiting state`() {
        val i = never(b(planned = 10, daysIn = 10, withData = 20, complete = true, active = false))
        assertEquals(StripKind.DONE, strip(i)?.kind)
        assertFalse(OnboardingText.stripOwnsFetching(strip(i), i, true))
    }

    @Test
    fun `the waiting state is for Vandaag and a connected mode only`() {
        assertNull(strip(never(null, mode = GarminMode.NONE)))
        assertNull(strip(never(null, mode = GarminMode.PENDING)))
        assertNull(strip(never(null, mode = GarminMode.PENDING, where = StripWhere.FLOW)).takeIf { it?.kind == StripKind.WAITING })
        assertNull(strip(never(null, where = StripWhere.FLOW)), "the flow keeps its own states")
    }

    @Test
    fun `Vandaag keeps its own fetch line when the strip is not the one of a day with nothing fetched`() {
        val i = input(b(daysIn = 5, withData = 2, active = false), where = StripWhere.TODAY)
        assertFalse(OnboardingText.stripOwnsFetching(strip(i), i, true))
        val w = never(null)
        assertFalse(OnboardingText.stripOwnsFetching(strip(w), w, false), "a strip that is not drawn owns nothing")
    }

    // ---- ADR 0048 R21 (#53): the preview's Gepland row ----

    @Test
    fun `the preview draws today's plan row when there is one and the example otherwise`() {
        val w = dev.opencoach.mobile.api.PlannedWorkout(id = 1, kind = dev.opencoach.mobile.api.PlannedKind.RUN, start = "07:30", minutes = 45, intensity = dev.opencoach.mobile.api.PlanIntensity.EASY)
        val row = assertNotNull(OnboardingText.previewPlanned(listOf(w), false, Lang.NL))
        assertTrue(row.startsWith("07:30"), row)
        assertNull(OnboardingText.previewPlanned(emptyList(), false, Lang.NL), "no row today: the example")
        assertNull(OnboardingText.previewPlanned(null, false, Lang.NL), "no week read: the example")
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

    /** #187.2: the iPad preview shows the words Vandaag will show, and a promise only where weigh-ins were found. */
    @Test
    fun `the preview lines say the empty words and the promise of found weigh ins`() {
        assertEquals("Nog niets vandaag", OnboardingText.previewFood(Lang.NL).value)
        val found = dev.opencoach.mobile.api.FunctionsView(weight = dev.opencoach.mobile.api.FunctionSwitch(why = dev.opencoach.mobile.api.FunctionWhy("FOUND")))
        val promise = OnboardingText.previewWeight(found, GarminMode.CONNECTED, Lang.NL)
        assertEquals("Je laatste weegmoment komt hier" to true, promise.value to promise.quiet)
        val none = OnboardingText.previewWeight(null, GarminMode.CONNECTED, Lang.NL)
        assertFalse(none.quiet)
        assertNotEquals(none.value, OnboardingText.previewWeight(null, GarminMode.NONE, Lang.NL).value, "without Garmin the words differ")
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
