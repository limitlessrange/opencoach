package dev.garmincoach.mobile

import dev.garmincoach.mobile.api.ApiJson
import dev.garmincoach.mobile.api.Status
import dev.garmincoach.mobile.api.VerloopSport
import dev.garmincoach.mobile.api.VerloopWeek
import dev.garmincoach.mobile.api.WorkoutSummary
import dev.garmincoach.mobile.format.formatPace
import dev.garmincoach.mobile.i18n.Lang
import dev.garmincoach.mobile.i18n.workoutsScreen
import dev.garmincoach.mobile.text.VerloopText
import dev.garmincoach.mobile.text.WorkoutText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** B10/B20 (ADR 0014 S16c, D84): the sport lines of a Verloop week and the pace of a Trainingen row. */
class SportDepthTest {
    private val NB = Char(0xA0).toString()
    private val base = ApiJson.decodeFromString<Status>(Fixtures.status)

    private fun week(vararg sports: VerloopSport) =
        base.copy(weeks = listOf(VerloopWeek(from = "2026-11-16", to = "2026-11-22", sports = sports.toList())))

    private val running = VerloopSport("running", 2, 14200, 210.0)
    private val walking = VerloopSport("walking", 3, 5200, null)
    private val strength = VerloopSport("strength_training", 1, null, 45.0)

    @Test
    fun `a week lists its sports in served order with km and load only when served`() {
        val row = VerloopText.weeks(week(running, walking, strength), Lang.NL).single()
        assertEquals(
            listOf("Hardlopen 2${NB}keer · 14,2${NB}km · belasting 210", "Wandelen 3${NB}keer · 5,2${NB}km", "Krachttraining 1${NB}keer · belasting 45"),
            row.sports.map { it.text },
        )
        assertNull(row.moreSports)
        assertTrue(row.spoken.contains("Wandelen 3${NB}keer · 5,2${NB}km"), row.spoken)
        val en = VerloopText.weeks(week(running, walking, strength), Lang.EN).single()
        assertEquals("Running 2${NB}times · 14.2${NB}km · load 210", en.sports.first().text)
        assertEquals("Strength training once · load 45", en.sports.last().text)
    }

    @Test
    fun `more than three sports show three and the plus line`() {
        val four = week(running, walking, strength, VerloopSport("cycling", 1, 20000, 80.0))
        val row = VerloopText.weeks(four, Lang.NL).single()
        assertEquals(3, row.sports.size)
        assertEquals("+1 andere", row.moreSports)
        assertEquals("+1 more", VerloopText.weeks(four, Lang.EN).single().moreSports)
    }

    @Test
    fun `a week without sports has no sport line and an unknown type reads as other`() {
        val empty = VerloopText.weeks(week(), Lang.NL).single()
        assertTrue(empty.sports.isEmpty())
        assertNull(empty.moreSports)
        val unknown = VerloopText.weeks(week(VerloopSport(null, 1, null, null)), Lang.NL).single()
        assertEquals(1, unknown.sports.size)
        assertEquals(listOf("Overig 1${NB}keer"), unknown.sports.map { it.text })
    }

    @Test
    fun `a status without sports decodes to an empty list`() {
        assertTrue(base.weeks.all { it.sports.isEmpty() })
    }

    @Test
    fun `pace is minutes per km inside the bounds and nothing outside them`() {
        assertEquals("5:45", formatPace(7500.0, 43 * 60 + 8.0))
        assertEquals("5:44", formatPace(7500.0, 43 * 60.0))
        assertNull(formatPace(99.0, 60.0), "under 100 m")
        assertEquals("10:00", formatPace(100.0, 60.0))
        assertEquals("30:00", formatPace(1000.0, 1800.0))
        assertNull(formatPace(1000.0, 1801.0), "slower than 30:00 per km")
        assertNull(formatPace(null, 600.0))
        assertNull(formatPace(5000.0, null))
        assertNull(formatPace(5000.0, 0.0))
    }

    private fun workout(type: String?, seconds: Double?, meters: Double?) = WorkoutSummary(
        id = 1, typeKey = type, startTime = "2026-11-21T18:00:00Z", startTimeLocal = "2026-11-21T19:00:00",
        durationSeconds = seconds, distanceMeters = meters,
    )

    @Test
    fun `a run row reads day duration km and pace and the pace is spoken as tempo`() {
        val run = workout("running", 2580.0, 7500.0)
        assertEquals("za 21 nov · 0:43 · 7,5${NB}km · 5:44${NB}/km", WorkoutText.rowMeta(run, Lang.NL))
        assertEquals("Hardlopen, za 21 nov · 0:43 · 7,5${NB}km · tempo 5:44 per kilometer", WorkoutText.rowSpoken(run, Lang.NL))
        assertEquals("Running, Sat 21 Nov · 0:43 · 7.5${NB}km · pace 5:44 per kilometre", WorkoutText.rowSpoken(run, Lang.EN))
        assertEquals("5:44${NB}/km", Lang.NL.workoutsScreen.pace("5:44"))
        assertEquals("tempo 5:44 per kilometer", Lang.NL.workoutsScreen.paceSpoken("5:44"))
        assertEquals("5:44${NB}/km", Lang.EN.workoutsScreen.pace("5:44"))
        assertEquals("pace 5:44 per kilometre", Lang.EN.workoutsScreen.paceSpoken("5:44"))
    }

    @Test
    fun `pace shows for run and walk types and never for a ride`() {
        for (t in listOf("running", "treadmill_running", "trail_running", "walking", "hiking")) {
            assertEquals("6:00", WorkoutText.pace(workout(t, 3600.0, 10000.0)), t)
        }
        for (t in listOf("cycling", "strength_training", "yoga", null)) assertNull(WorkoutText.pace(workout(t, 3600.0, 10000.0)), t.toString())
        val ride = workout("cycling", 3600.0, 30000.0)
        assertEquals("za 21 nov · 1:00 · 30,0${NB}km", WorkoutText.rowMeta(ride, Lang.NL))
        // Inside the bounds only: a pause-long walk or a few metres has no pace, the row keeps its distance.
        assertEquals("za 21 nov · 1:00 · 0,1${NB}km", WorkoutText.rowMeta(workout("walking", 3600.0, 90.0).copy(distanceMeters = 100.0), Lang.NL))
        assertNull(WorkoutText.pace(workout("walking", 3600.0, 90.0)))
    }

    @Test
    fun `the row display never starts a line with a separator and stacks the parts at accessibility sizes`() {
        val run = workout("running", 2580.0, 7500.0)
        assertEquals("za 21 nov${NB}· 0:43${NB}· 7,5${NB}km${NB}· 5:44${NB}/km", WorkoutText.rowDisplay(run, Lang.NL, stacked = false))
        assertEquals("za 21 nov\n0:43\n7,5${NB}km\n5:44${NB}/km", WorkoutText.rowDisplay(run, Lang.NL, stacked = true))
    }
}
