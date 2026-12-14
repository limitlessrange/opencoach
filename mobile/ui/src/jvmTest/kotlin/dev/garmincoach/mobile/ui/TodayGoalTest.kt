package dev.garmincoach.mobile.ui

import dev.garmincoach.mobile.api.WeightDirection
import dev.garmincoach.mobile.api.WeightResponse
import dev.garmincoach.mobile.i18n.Lang
import dev.garmincoach.mobile.ui.screens.today.TodayGoal
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** ADR 0024 section 4.5 (D78 section 3): the order rule and the goal line of the Gewicht readout, case by case. */
class TodayGoalTest {
    private val nbsp = Char(0xA0)
    private val lose = WeightDirection.LOSE
    private val gain = WeightDirection.GAIN

    private fun weight(latest: Double? = 84.2, avg: Double? = 84.5, change: Double? = -0.4, goal: Double? = 80.0) =
        WeightResponse(latestKg = latest, latestDate = "2026-11-28", avg7Kg = avg, changePerWeekKg = change, goalKg = goal)

    private fun plain(s: String?) = s?.replace(nbsp, ' ')

    @Test
    fun `LOSE or GAIN is goal order and HOLD or not chosen is day order`() {
        assertTrue(TodayGoal.goalOrder(lose))
        assertTrue(TodayGoal.goalOrder(gain))
        assertFalse(TodayGoal.goalOrder(WeightDirection.HOLD))
        assertFalse(TodayGoal.goalOrder(null))
        assertFalse(TodayGoal.goalOrder(WeightDirection.UNKNOWN))
    }

    @Test
    fun `LOSE with a goal to go says how far in the first line and the trend in the second`() {
        val l = TodayGoal.lines(weight(), lose, Lang.NL) ?: error("no lines")
        assertEquals("nog 4,2 kg tot 80,0 kg", plain(l.line))
        assertEquals("Je gewicht daalt: 0,4 kg per week.", plain(l.line2))
        assertTrue(l.goalLine)
        assertEquals("Gewicht 84,2 kg, gewogen 28 november. Nog 4,2 kg tot 80,0 kg. Je gewicht daalt: 0,4 kg per week.", plain(l.spoken))
    }

    @Test
    fun `the tile says the short form and the long sentence stays elsewhere`() {
        val nl = TodayGoal.lines(weight(), lose, Lang.NL) ?: error("no lines")
        assertEquals("daalt 0,4 kg per week", plain(nl.tileLine2))
        assertEquals("Je gewicht daalt: 0,4 kg per week.", plain(nl.line2))
        val up = TodayGoal.lines(weight(latest = 80.0, avg = 80.0, change = 0.3, goal = 82.0), gain, Lang.NL) ?: error("no lines")
        assertEquals("stijgt 0,3 kg per week", plain(up.tileLine2))
        val en = TodayGoal.lines(weight(), lose, Lang.EN) ?: error("no lines")
        assertEquals("down 0.4 kg per week", plain(en.tileLine2))
        val steady = TodayGoal.lines(weight(change = 0.0), lose, Lang.NL) ?: error("no lines")
        assertEquals("blijft gelijk", plain(steady.tileLine2))
    }

    @Test
    fun `the number never leaves its unit`() {
        val l = TodayGoal.lines(weight(), lose, Lang.NL) ?: error("no lines")
        assertEquals("nog 4,2${nbsp}kg tot 80,0${nbsp}kg", l.line)
    }

    @Test
    fun `GAIN reads the same with the goal above`() {
        val l = TodayGoal.lines(weight(latest = 80.0, avg = 80.0, change = 0.3, goal = 82.0), gain, Lang.NL) ?: error("no lines")
        assertEquals("nog 2,0 kg tot 82,0 kg", plain(l.line))
        assertEquals("Je gewicht stijgt: 0,3 kg per week.", plain(l.line2))
    }

    @Test
    fun `the English words fill the same slots`() {
        val l = TodayGoal.lines(weight(), lose, Lang.EN) ?: error("no lines")
        assertEquals("4.2 kg to go to 80.0 kg", plain(l.line))
    }

    @Test
    fun `too few weigh-ins keeps the goal line and says there is no trend yet`() {
        val l = TodayGoal.lines(weight(change = null), lose, Lang.NL) ?: error("no lines")
        assertEquals("nog 4,2 kg tot 80,0 kg", plain(l.line))
        assertEquals(dev.garmincoach.mobile.text.PlanText.weight(weight(change = null), Lang.NL).trend, l.line2)
        assertTrue(l.line2?.isNotBlank() == true)
    }

    @Test
    fun `a LOSE goal at or below the weight is reached and a goal on the far side counts as reached`() {
        assertEquals("streefgewicht bereikt", TodayGoal.lines(weight(latest = 79.8, avg = 79.9, goal = 80.0), lose, Lang.NL)?.line)
        // The goal 90 is above 84,5: for a person losing weight the far side of the direction.
        val far = TodayGoal.lines(weight(goal = 90.0), lose, Lang.NL)
        assertEquals("streefgewicht bereikt", far?.line)
        assertEquals("Je gewicht daalt: 0,4 kg per week.", plain(far?.line2))
        assertEquals("goal weight reached", TodayGoal.lines(weight(goal = 90.0), lose, Lang.EN)?.line)
    }

    @Test
    fun `a GAIN goal at or above the weight is reached and a goal below counts as reached`() {
        assertEquals("streefgewicht bereikt", TodayGoal.lines(weight(latest = 82.1, avg = 82.0, goal = 82.0), gain, Lang.NL)?.line)
        assertEquals("streefgewicht bereikt", TodayGoal.lines(weight(goal = 80.0), gain, Lang.NL)?.line)
        assertEquals("nog 2,0 kg tot 82,0 kg", plain(TodayGoal.lines(weight(latest = 80.0, avg = 80.0, goal = 82.0), gain, Lang.NL)?.line))
    }

    @Test
    fun `within a tenth of a kilo is reached in both directions`() {
        assertEquals("streefgewicht bereikt", TodayGoal.lines(weight(latest = 80.05, goal = 80.0), lose, Lang.NL)?.line)
        assertEquals("streefgewicht bereikt", TodayGoal.lines(weight(latest = 79.95, goal = 80.0), gain, Lang.NL)?.line)
    }

    @Test
    fun `the reference weight is the latest weigh-in the tile shows, never the 7-day average`() {
        // owner 2026-12-12: the tile showed 94,1 and "nog 4,9 kg tot 90,0 kg" (from the average 94,9); the sum must add up.
        assertEquals("nog 4,1 kg tot 90,0 kg", plain(TodayGoal.lines(weight(latest = 94.1, avg = 94.9, goal = 90.0), lose, Lang.NL)?.line))
        assertEquals("nog 1,0 kg tot 80,0 kg", plain(TodayGoal.lines(weight(latest = 81.0, avg = 80.0), lose, Lang.NL)?.line))
        assertEquals("nog 1,0 kg tot 80,0 kg", plain(TodayGoal.lines(weight(latest = 81.0, avg = null), lose, Lang.NL)?.line))
    }

    @Test
    fun `no goal weight leaves the trend alone as the first line`() {
        val l = TodayGoal.lines(weight(goal = null), lose, Lang.NL) ?: error("no lines")
        assertEquals("Je gewicht daalt: 0,4 kg per week.", plain(l.line))
        assertNull(l.line2)
        assertFalse(l.goalLine)
        assertEquals("Gewicht 84,2 kg, gewogen 28 november. Je gewicht daalt: 0,4 kg per week.", plain(l.spoken))
    }

    @Test
    fun `HOLD and not chosen show no goal line and leave the goal sentence out of the spoken label`() {
        listOf(WeightDirection.HOLD, null, WeightDirection.UNKNOWN).forEach { d ->
            val l = TodayGoal.lines(weight(), d, Lang.NL) ?: error("no lines")
            assertEquals("Je gewicht daalt: 0,4 kg per week.", plain(l.line), "direction $d")
            assertNull(l.line2)
            assertFalse(l.goalLine)
            assertFalse("tot" in l.spoken.orEmpty(), "spoken ${l.spoken}")
        }
    }

    @Test
    fun `no weigh-in at all gives no lines for the readout to replace by none`() {
        assertNull(TodayGoal.lines(weight(latest = null, avg = null, change = null), lose, Lang.NL))
    }

    @Test
    fun `the goal line never judges`() {
        val words = listOf("schema", "achter", "goed bezig", "week", "weken")
        val l = TodayGoal.lines(weight(), lose, Lang.NL) ?: error("no lines")
        words.forEach { w -> assertFalse(w in l.line.orEmpty(), "the goal line must not say '$w': ${l.line}") }
    }
}
