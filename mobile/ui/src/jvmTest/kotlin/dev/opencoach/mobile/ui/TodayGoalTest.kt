package dev.opencoach.mobile.ui

import dev.opencoach.mobile.api.ApiJson
import dev.opencoach.mobile.api.WeightDirection
import dev.opencoach.mobile.api.WeightResponse
import dev.opencoach.mobile.i18n.Lang
import dev.opencoach.mobile.ui.screens.today.TodayGoal
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * ADR 0024 section 4.5 (D78 section 3) and ADR 0048 R35: the order rule and the goal line of the Gewicht readout, case by case. The line
 * shows the server's `toGoalKg` and `goalReached`; no test body has a sum that the server's numbers could be mistaken for.
 */
class TodayGoalTest {
    private val nbsp = Char(0xA0)
    private val lose = WeightDirection.LOSE
    private val gain = WeightDirection.GAIN
    private val fixtures = File(System.getProperty("gc.fixtures") ?: "../shared/src/commonTest/fixtures")
    private fun fixture(name: String) = ApiJson.decodeFromString(WeightResponse.serializer(), File(fixtures, "$name.json").readText())

    /** The body's two keys are given, never worked out: [to] and [reached] default to the 84,2 to 80,0 case. */
    private fun weight(latest: Double? = 84.2, avg: Double? = 84.5, change: Double? = -0.4, goal: Double? = 80.0, to: Double? = 4.2, reached: Boolean? = false) =
        WeightResponse(latestKg = latest, latestDate = "2026-11-28", avg7Kg = avg, changePerWeekKg = change, goalKg = goal, toGoalKg = to, goalReached = reached)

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
        val up = TodayGoal.lines(weight(latest = 80.0, avg = 80.0, change = 0.3, goal = 82.0, to = 2.0), gain, Lang.NL) ?: error("no lines")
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
        val l = TodayGoal.lines(weight(latest = 80.0, avg = 80.0, change = 0.3, goal = 82.0, to = 2.0), gain, Lang.NL) ?: error("no lines")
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
        assertEquals(dev.opencoach.mobile.text.PlanText.weight(weight(change = null), Lang.NL).trend, l.line2)
        assertTrue(l.line2?.isNotBlank() == true)
    }

    @Test
    fun `goalReached from the server says reached for LOSE and for GAIN in both languages`() {
        val reached = weight(latest = 79.8, avg = 79.9, goal = 80.0, to = 0.2, reached = true)
        assertEquals("streefgewicht bereikt", TodayGoal.lines(reached, lose, Lang.NL)?.line)
        assertEquals("streefgewicht bereikt", TodayGoal.lines(reached, gain, Lang.NL)?.line)
        assertEquals("goal weight reached", TodayGoal.lines(reached, lose, Lang.EN)?.line)
        assertTrue("bereikt" in TodayGoal.lines(reached, lose, Lang.NL)?.spoken.orEmpty(), "the spoken label says it too")
    }

    @Test
    fun `a weight beyond the goal says reached and nowhere the distance past it`() {
        val l = TodayGoal.lines(fixture("adr48-weight-beyond-goal"), lose, Lang.NL) ?: error("no lines")
        assertEquals("streefgewicht bereikt", l.line)
        assertFalse("0,6" in l.line.orEmpty() || "0,6" in l.spoken.orEmpty() || "0,6" in l.line2.orEmpty(), "line ${l.line} spoken ${l.spoken}")
        assertTrue("Je hebt je streefgewicht van 90,0 kg bereikt." in plain(l.spoken).orEmpty(), "spoken ${l.spoken}")
    }

    @Test
    fun `a weight short of the goal says the distance of the body`() {
        val l = TodayGoal.lines(fixture("adr48-weight-to-goal"), lose, Lang.NL) ?: error("no lines")
        assertEquals("nog 4,1 kg tot 90,0 kg", plain(l.line))
        assertTrue("Nog 4,1 kg tot 90,0 kg." in plain(l.spoken).orEmpty(), "spoken ${l.spoken}")
    }

    @Test
    fun `the distance is the bodys toGoalKg and not the subtraction and the judgement is the bodys goalReached`() {
        // 84,2 - 80,0 = 4,2, the body says 3,7 and 0,6 beyond: the line and the label show what the body says.
        val l = TodayGoal.lines(weight(to = 3.7), lose, Lang.NL) ?: error("no lines")
        assertEquals("nog 3,7 kg tot 80,0 kg", plain(l.line))
        assertTrue("Nog 3,7 kg tot 80,0 kg." in plain(l.spoken).orEmpty() && "Nog 4,2" !in plain(l.spoken).orEmpty(), "spoken ${l.spoken}")
        // The weight is 4,2 above the goal and the server still says reached (a person who wants to gain, the server's call).
        assertEquals("streefgewicht bereikt", TodayGoal.lines(weight(to = 4.2, reached = true), gain, Lang.NL)?.line)
        // Below the goal for LOSE and the server says not reached: not reached.
        assertEquals("nog 0,6 kg tot 80,0 kg", plain(TodayGoal.lines(weight(latest = 79.4, to = 0.6, reached = false), lose, Lang.NL)?.line))
    }

    @Test
    fun `one of the two keys missing is as without a goal weight`() {
        listOf(weight(to = null), weight(reached = null), weight(to = null, reached = null)).forEach { w ->
            val l = TodayGoal.lines(w, lose, Lang.NL) ?: error("no lines")
            assertEquals("Je gewicht daalt: 0,4 kg per week.", plain(l.line), "keys ${w.toGoalKg} ${w.goalReached}")
            assertNull(l.line2)
            assertFalse(l.goalLine)
            assertEquals("Gewicht 84,2 kg, gewogen 28 november. Je gewicht daalt: 0,4 kg per week.", plain(l.spoken))
        }
    }

    @Test
    fun `no goal weight leaves the trend alone as the first line`() {
        val l = TodayGoal.lines(weight(goal = null, to = null, reached = null), lose, Lang.NL) ?: error("no lines")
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
        assertNull(TodayGoal.lines(weight(latest = null, avg = null, change = null, to = null, reached = null), lose, Lang.NL))
    }

    @Test
    fun `the goal line never judges`() {
        val words = listOf("schema", "achter", "goed bezig", "week", "weken")
        val l = TodayGoal.lines(weight(), lose, Lang.NL) ?: error("no lines")
        words.forEach { w -> assertFalse(w in l.line.orEmpty(), "the goal line must not say '$w': ${l.line}") }
    }
}
