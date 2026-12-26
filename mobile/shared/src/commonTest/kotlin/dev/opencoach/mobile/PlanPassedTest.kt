package dev.opencoach.mobile

import dev.opencoach.mobile.api.ItemStatus
import dev.opencoach.mobile.api.PlannedWorkout
import dev.opencoach.mobile.i18n.Lang
import dev.opencoach.mobile.text.PlanText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** ADR 0048 R32 (#96): a session of today that is still planned and whose start + minutes has passed ends in "tijd voorbij". */
class PlanPassedTest {
    private fun w(start: String, minutes: Int, status: ItemStatus = ItemStatus.PLANNED) =
        PlannedWorkout(id = 1, start = start, minutes = minutes, status = status)

    private fun at(h: Int, m: Int) = h * 60 + m

    @Test
    fun `a planned session before its end has not passed`() {
        assertFalse(PlanText.sessionPassed(w("19:30", 90), at(20, 59)))
    }

    @Test
    fun `a planned session at its end has passed`() {
        assertTrue(PlanText.sessionPassed(w("19:30", 90), at(21, 0)))
        assertTrue(PlanText.sessionPassed(w("19:30", 90), at(23, 30)))
    }

    @Test
    fun `a session that would end after midnight has not passed today`() {
        assertFalse(PlanText.sessionPassed(w("23:00", 90), at(23, 59)))
    }

    @Test
    fun `a session that ends exactly at midnight passes at the last minute`() {
        assertFalse(PlanText.sessionPassed(w("23:00", 60), at(23, 59)))
        assertTrue(PlanText.sessionPassed(w("22:00", 60), at(23, 59)))
    }

    @Test
    fun `done skipped and moved sessions never pass and keep their own word`() {
        listOf(ItemStatus.DONE, ItemStatus.SKIPPED, ItemStatus.MOVED, ItemStatus.UNKNOWN).forEach {
            assertFalse(PlanText.sessionPassed(w("07:00", 30, it), at(20, 0)), "$it")
        }
        val done = w("07:00", 30, ItemStatus.DONE)
        assertTrue(PlanText.workoutLine(done, Lang.NL, passed = true).endsWith("gedaan"))
    }

    @Test
    fun `R37 - the time of a moved session is over by the same clock`() {
        val moved = w("19:30", 90, ItemStatus.MOVED)
        assertFalse(PlanText.timeOver(moved, at(20, 59)))
        assertTrue(PlanText.timeOver(moved, at(21, 0)))
        assertFalse(PlanText.timeOver(w("23:00", 90, ItemStatus.MOVED), at(23, 59)))
    }

    @Test
    fun `a start that does not read passes never`() {
        assertFalse(PlanText.sessionPassed(w("soon", 30), at(23, 0)))
        assertFalse(PlanText.timeOver(w("soon", 30), at(23, 0)))
    }

    @Test
    fun `the line and the spoken label of a passed session say the same words in both languages`() {
        val s = w("07:00", 30)
        assertTrue(PlanText.workoutLine(s, Lang.NL, passed = true).endsWith("tijd voorbij"))
        assertTrue(PlanText.workoutSpoken(s, Lang.NL, passed = true).endsWith("tijd voorbij"))
        assertTrue(PlanText.workoutLine(s, Lang.EN, passed = true).endsWith("time passed"))
        assertTrue(PlanText.workoutSpoken(s, Lang.EN, passed = true).endsWith("time passed"))
    }

    @Test
    fun `without the passed flag the line has no such word as on the Week page`() {
        val s = w("07:00", 30)
        assertEquals(false, PlanText.workoutLine(s, Lang.NL).contains("voorbij"))
        assertEquals(false, PlanText.workoutSpoken(s, Lang.NL).contains("voorbij"))
    }
}
