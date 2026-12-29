package dev.opencoach.mobile

import dev.opencoach.mobile.api.EnergyCategory
import dev.opencoach.mobile.api.EnergyMoment
import dev.opencoach.mobile.api.EnergyQuestion
import dev.opencoach.mobile.api.EnergyQuestionKind
import dev.opencoach.mobile.text.ChartSpot
import dev.opencoach.mobile.text.DotPlace
import dev.opencoach.mobile.text.EnergyChart
import dev.opencoach.mobile.text.MarkerSpot
import dev.opencoach.mobile.text.Pt
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * #355, ADR 0034 section 20.14 "The chart" ("The now dot"): a moment's marker nearer than 28 px to the "now" dot does not stand on the line.
 * The same cases as the web's builder. The plot is 1440 px wide, so a minute is a px; Amsterdam is one hour ahead (10:00Z = minute 660).
 */
class EnergyNowMarkerTest {
    private val off: (Long) -> Int = { 3600 }
    private val date = "2026-12-07"
    private fun at(hhmm: String) = "2026-12-07T$hhmm:00Z"
    private fun moment(id: String, hhmm: String, asked: Boolean = false) = EnergyMoment(id, EnergyCategory.NAP, null, at(hhmm), null, asked = asked)
    private fun question(id: String, hhmm: String) = EnergyQuestion(id, EnergyQuestionKind.NAP, at(hhmm), at("23:00"))
    private fun flat(level: Double) = listOf(listOf(Pt(0.0, level), Pt(1440.0, level)))
    private val h = 168.0
    private val minute = 660.0

    private fun markers(ms: List<EnergyMoment>, runs: List<List<Pt>>, now: Double?, qs: List<EnergyQuestion> = emptyList()): List<MarkerSpot> =
        EnergyChart.chartSpots(ms, qs, runs, date, 1440.0, h, now, off).mapNotNull { (it as? ChartSpot.Marker)?.spot }

    @Test
    fun `a marker 28 px from the now dot stays on the line and 27 px goes up with its stem`() {
        val far = markers(listOf(moment("m", "10:00")), flat(50.0), minute + 28).single()
        assertEquals(0, far.lane)
        assertEquals(0.0, far.dy)
        val near = markers(listOf(moment("m", "10:00")), flat(50.0), minute + 27).single()
        assertEquals(1, near.lane)
        assertEquals(-EnergyChart.LANE_PX, near.dy)
        val before = markers(listOf(moment("m", "10:00")), flat(50.0), minute - 27).single()
        assertEquals(-EnergyChart.LANE_PX, before.dy)
    }

    @Test
    fun `a marker at the very place of the now dot goes up and the one near the top edge goes down`() {
        assertEquals(-EnergyChart.LANE_PX, markers(listOf(moment("m", "10:00")), flat(50.0), minute).single().dy)
        assertEquals(EnergyChart.LANE_PX, markers(listOf(moment("m", "10:00")), flat(100.0), minute + 5).single().dy)
    }

    @Test
    fun `a second moment near the now dot folds into the marker that stands beside the line`() {
        val s = markers(listOf(moment("a", "10:00"), moment("b", "10:20")), flat(50.0), minute + 10).single()
        assertEquals(2, s.more)
        assertEquals(1, s.lane)
        assertEquals("a", s.moment.id)
    }

    @Test
    fun `a moment in a data gap rests on the base line whatever the now dot does`() {
        val early = listOf(listOf(Pt(0.0, 50.0), Pt(300.0, 50.0)))
        val s = markers(listOf(moment("m", "10:00")), early, minute + 5).single()
        assertEquals(true, s.gap)
        assertEquals(0, s.lane)
    }

    @Test
    fun `yesterday has no now dot and nothing moves`() {
        val s = markers(listOf(moment("m", "10:00")), flat(50.0), null).single()
        assertEquals(0, s.lane)
        assertEquals(0.0, s.dy)
    }

    @Test
    fun `an answered moment near the now dot goes beside the line by the same rule`() {
        val s = markers(listOf(moment("m", "10:00", asked = true)), flat(50.0), minute + 10).single()
        assertEquals(1, s.lane)
        assertEquals(-EnergyChart.LANE_PX, s.dy)
    }

    @Test
    fun `a question's dot beside a marker that left the line for the now dot takes the line when it is clear`() {
        val s = EnergyChart.chartSpots(listOf(moment("m", "10:00")), listOf(question("q", "10:00")), flat(50.0), date, 1440.0, h, minute + 10, off)
        val dot = s.mapNotNull { (it as? ChartSpot.Dot)?.spot }.single()
        // the line at q's minute is 10 px from the now dot, so the dot may not stand there; the marker holds up, so the dot goes down
        assertEquals(DotPlace.DOWN, dot.place)
    }
}
