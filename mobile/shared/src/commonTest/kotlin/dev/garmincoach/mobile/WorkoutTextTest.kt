package dev.garmincoach.mobile

import dev.garmincoach.mobile.api.ApiJson
import dev.garmincoach.mobile.api.HeartRatePoint
import dev.garmincoach.mobile.api.HeartRateZones
import dev.garmincoach.mobile.api.HrvBand
import dev.garmincoach.mobile.api.Baseline
import dev.garmincoach.mobile.api.Metric
import dev.garmincoach.mobile.api.WorkoutDetail
import dev.garmincoach.mobile.api.WorkoutHeartRate
import dev.garmincoach.mobile.api.WorkoutList
import dev.garmincoach.mobile.api.WorkoutSummary
import dev.garmincoach.mobile.format.CalendarDate
import dev.garmincoach.mobile.i18n.Lang
import dev.garmincoach.mobile.text.MorningMetric
import dev.garmincoach.mobile.text.WorkoutText
import dev.garmincoach.mobile.text.ZoneRow
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class WorkoutTextTest {
    private val basketball = ApiJson.decodeFromString<WorkoutDetail>(Fixtures.workoutDetailBasketball)
    private val walk = ApiJson.decodeFromString<WorkoutDetail>(Fixtures.workoutDetail)

    private fun summary(id: Long, local: String, duration: Double? = 1800.0, distance: Double? = null) =
        WorkoutSummary(id = id, startTime = "${local}Z", startTimeLocal = local, durationSeconds = duration, distanceMeters = distance)

    @Test
    fun `the list is grouped by ISO week Monday first newest week first`() {
        val items = listOf(
            summary(4, "2026-11-22T07:40:00"), // Sunday
            summary(3, "2026-11-16T19:00:00"), // Monday, same week
            summary(2, "2026-11-15T08:00:00"), // Sunday of the week before
            summary(1, "2026-11-09T08:00:00"),
        )
        val weeks = WorkoutText.weeks(items)
        assertEquals(listOf(CalendarDate(2026, 11, 16), CalendarDate(2026, 11, 9)), weeks.map { it.monday })
        assertEquals(listOf(4L, 3L), weeks[0].items.map { it.id })
        assertEquals(listOf(2L, 1L), weeks[1].items.map { it.id })
    }

    @Test
    fun `a week header names the range the count and the total time`() {
        val week = WorkoutText.weeks(listOf(summary(2, "2026-11-22T07:40:00", 1200.0), summary(1, "2026-11-21T19:00:00", 3350.0))).single()
        assertEquals("16–22 nov · 2 trainingen · 1:16", WorkoutText.weekHeader(week, Lang.NL))
        assertEquals("16–22 Nov · 2 workouts · 1:16", WorkoutText.weekHeader(week, Lang.EN))
        assertEquals("26 okt – 1 nov", WorkoutText.weekRange(CalendarDate(2026, 10, 26), Lang.NL))
    }

    @Test
    fun `the stub list groups into weeks without losing a workout`() {
        val list = ApiJson.decodeFromString<WorkoutList>(Fixtures.workouts)
        val weeks = WorkoutText.weeks(list.workouts)
        assertEquals(list.workouts.size, weeks.sumOf { it.items.size })
        assertTrue(weeks.zipWithNext().all { (a, b) -> a.monday > b.monday })
    }

    @Test
    fun `a row shows the day the time as h-mm and the distance when there is one`() {
        assertEquals("za 21 nov · 0:56", WorkoutText.rowMeta(summary(1, "2026-11-21T19:00:00", 3350.0), Lang.NL))
        assertEquals("zo 22 nov · 0:20 · 1,7${Char(0xA0)}km",WorkoutText.rowMeta(summary(1, "2026-11-22T07:40:00", 1200.0, 1680.0), Lang.NL))
    }

    @Test
    fun `the time span adds the duration to the local start and wraps past midnight`() {
        assertEquals("19:00–19:56", WorkoutText.timeSpan(summary(1, "2026-11-21T19:00:00", 3350.0)))
        assertEquals("23:30–00:30", WorkoutText.timeSpan(summary(1, "2026-11-21T23:30:00", 3600.0)))
        assertEquals("23:30", WorkoutText.timeSpan(summary(1, "2026-11-21T23:30:00", null)))
    }

    @Test
    fun `zone rows spell each zone's bpm range from the floors`() {
        val rows = WorkoutText.zoneRows(basketball.heartRate)
        assertEquals(listOf("104–118", "119–132", "133–147", "148–162", "163+"), rows.map { it.range })
        assertEquals(basketball.heartRate.timeInZoneSeconds, rows.map { it.seconds })
        assertTrue(WorkoutText.zoneRows(WorkoutHeartRate()).isEmpty())
    }

    @Test
    fun `minutes in zone 4-5 need both zones`() {
        assertEquals(18, WorkoutText.zone45Minutes(listOf(1.0, 1.0, 1.0, 740.0, 346.0)))
        assertNull(WorkoutText.zone45Minutes(listOf(1.0, 1.0, 1.0, null, 346.0)))
        assertNull(WorkoutText.zone45Minutes(null))
    }

    @Test
    fun `the HR scale never starts at zero and ticks in round minutes`() {
        val scale = WorkoutText.hrScale(basketball.heartRate, 3350.0)
        assertTrue(scale.low <= 90.0)
        assertTrue(scale.high >= 173.0)
        assertEquals(listOf(0, 15, 30, 45), scale.tickMinutes)
        assertEquals(listOf(0, 5, 10, 15, 20), WorkoutText.hrScale(walk.heartRate, 1200.0).tickMinutes)
    }

    private fun hr(points: List<Pair<Double, Double>>) = WorkoutHeartRate(
        points = points.map { HeartRatePoint(it.first, it.second) },
        zones = HeartRateZones("DEFAULT", listOf(100.0, 120.0, 140.0, 160.0, 175.0)),
    )

    @Test
    fun `hard seconds are split at the middle of the session`() {
        // 0-600 easy, 600-1200 hard: all hard time in the second half of 1200 s.
        val late = hr(listOf(0.0 to 110.0, 600.0 to 165.0))
        assertEquals(0.0 to 600.0, WorkoutText.hardSecondsByHalf(late, 1200.0))
        // One hard stretch 300-900 crosses the middle: 300 s on each side.
        val across = hr(listOf(0.0 to 110.0, 300.0 to 170.0, 900.0 to 110.0))
        assertEquals(300.0 to 300.0, WorkoutText.hardSecondsByHalf(across, 1200.0))
        assertNull(WorkoutText.hardSecondsByHalf(WorkoutHeartRate(points = late.points), 1200.0))
    }

    @Test
    fun `the HR takeaway names where the hard minutes fell`() {
        fun detail(h: WorkoutHeartRate) = basketball.copy(heartRate = h, workout = basketball.workout.copy(durationSeconds = 1200.0, maxHeartRate = null))
        assertEquals(
            "Je ging harder in de tweede helft: daar vielen de meeste minuten in zone 4–5.",
            WorkoutText.hrTakeaway(detail(hr(listOf(0.0 to 110.0, 600.0 to 165.0))), Lang.NL),
        )
        assertEquals(
            "Je begon het hardst: de meeste minuten in zone 4–5 vielen in de eerste helft.",
            WorkoutText.hrTakeaway(detail(hr(listOf(0.0 to 165.0, 600.0 to 110.0))), Lang.NL),
        )
        assertEquals(
            "Je minuten in zone 4–5 lagen verspreid over de hele training.",
            WorkoutText.hrTakeaway(detail(hr(listOf(0.0 to 110.0, 300.0 to 170.0, 900.0 to 110.0))), Lang.NL),
        )
        assertEquals("Je bleef onder zone 4: je hartslag kwam tot 112 bpm.", WorkoutText.hrTakeaway(walk, Lang.NL))
        assertNull(WorkoutText.hrTakeaway(walk.copy(heartRate = WorkoutHeartRate()), Lang.NL))
        val noZones = detail(WorkoutHeartRate(points = listOf(HeartRatePoint(0.0, 100.0), HeartRatePoint(60.0, 120.0))))
        assertEquals("Your heart rate peaked at 120 bpm, 136 on average.", WorkoutText.hrTakeaway(noZones, Lang.EN))
    }

    @Test
    fun `the explanation adds when the peak came`() {
        assertEquals(
            "De lijn is je hartslag tijdens de training. De grijze vlakken zijn zone 4 en 5, de zware minuten. " +
                "Je hoogste hartslag, 173 bpm, kwam na 43 minuten.",
            WorkoutText.hrExplain(basketball, Lang.NL),
        )
    }

    @Test
    fun `slope rows take the value before from morning 1's own last 7 days and the band per ADR 0011`() {
        val rows = WorkoutText.slopeRows(basketball.response)
        assertEquals(MorningMetric.entries, rows.map { it.metric })
        val hrv = rows.first { it.metric == MorningMetric.HRV }
        assertEquals(58.0, hrv.before)
        assertEquals(41.0, hrv.morning1)
        assertEquals(52.0 to 75.0, hrv.low to hrv.high) // Garmin's balanced band
        assertEquals(-17.0, hrv.diff)
        assertEquals(true, hrv.outside)
        val rhr = rows.first { it.metric == MorningMetric.RHR }
        assertEquals(48.7 to 56.3, rhr.low to rhr.high) // 52.5 ± 3.8
        assertEquals(false, rhr.outside)
        assertTrue(rows.all { it.morning2Pending && it.morning2 == null && it.before != null })
    }

    @Test
    fun `an inverted or incomplete HRV band falls back to the 28-day band`() {
        val m = Metric(value = 50.0, baseline28d = Baseline(mean = 60.0, sampleDays = 28, valid = true, sd = 5.0))
        assertEquals(55.0 to 65.0, WorkoutText.band(MorningMetric.HRV, m, HrvBand(balancedLow = 70.0, balancedUpper = 60.0)))
        assertEquals(55.0 to 65.0, WorkoutText.band(MorningMetric.HRV, m, HrvBand(balancedLow = 50.0)))
        assertNull(WorkoutText.band(MorningMetric.SLEEP, m.copy(baseline28d = Baseline(mean = 60.0, valid = false)), null))
    }

    @Test
    fun `both mornings still to come give no rows to plot`() {
        assertTrue(WorkoutText.bothPending(walk.response))
        assertFalse(WorkoutText.bothPending(basketball.response))
        assertTrue(WorkoutText.slopeRows(walk.response).all { it.morning1 == null && it.before == null })
    }

    @Test
    fun `the mornings takeaway counts what lay outside and dates what is still to come`() {
        assertEquals(
            "Ochtend 1: 1 van de 4 buiten je normaal. Ochtend 2 zie je na het synchroniseren op ma 23 nov.",
            WorkoutText.morningsTakeaway(basketball.response, Lang.NL),
        )
        assertEquals(
            "Morning 1: 1 of 4 outside your normal. Morning 2 shows after your watch syncs on Mon 23 Nov.",
            WorkoutText.morningsTakeaway(basketball.response, Lang.EN),
        )
    }

    @Test
    fun `the recap compares zone 4-5 minutes with the same type and adds the morning after`() {
        assertEquals(
            "De zwaarste keer basketbal van je laatste 8: 18 min in zone 4–5, normaal is dat 13. " +
                "De ochtend erna lagen 1 van je 4 metingen buiten je normaal.",
            WorkoutText.recap(basketball, Lang.NL),
        )
        // The walk: no zone 4-5 minutes, nothing to compare with, both mornings to come.
        assertEquals("Hoe je herstelt zie je na het synchroniseren op ma 23 nov.", WorkoutText.recap(walk, Lang.NL))
    }

    @Test
    fun `the recap says all four in words when everything lay outside`() {
        assertEquals("De ochtend erna lagen alle vier je metingen buiten je normaal.", dev.garmincoach.mobile.i18n.WorkoutsScreenNl.recapMorning(4, 4))
        assertEquals("The morning after, all your measurements were within your normal.", dev.garmincoach.mobile.i18n.WorkoutsScreenEn.recapMorning(0, 4))
    }

    @Test
    fun `the comparison shows the newest five including this one`() {
        val rows = WorkoutText.comparisonRows(basketball.comparison)
        assertEquals(5, rows.size)
        assertTrue(rows.first().current)
        assertTrue(rows.zipWithNext().all { (a, b) -> (a.startTimeLocal ?: "") > (b.startTimeLocal ?: "") })
    }

    @Test
    fun `the comparison takeaway counts against the previous four and reads the readiness after`() {
        assertEquals(
            "Meer minuten in zone 4–5 dan de vorige vier. Je gereedheid de ochtend erna was lager dan normaal: 57 tegen 68.",
            WorkoutText.comparisonTakeaway(basketball.comparison, "basketball", Lang.NL),
        )
        assertEquals("Nog geen eerdere keer wandelen om mee te vergelijken.", WorkoutText.comparisonTakeaway(walk.comparison, "walking", Lang.NL))
    }

    @Test
    fun `the basketball fixture is a whole detail`() {
        assertNotNull(basketball.heartRate.zones)
        assertNull(basketball.route)
        assertNotNull(walk.route)
        assertEquals(8, basketball.comparison.sessions.size)
    }

    @Test
    fun `the zones footnote of a walk that was mostly below zone 1 says so instead of a wrong total`() {
        val zones = WorkoutText.zoneRows(assertNotNull(walk.heartRate))
        assertEquals(
            "40 s in de zones; de rest van de 0:20 lag onder zone 1. Zones uit je Garmin-instellingen. Gekleurde balken = zone 4–5.",
            WorkoutText.zonesFoot(zones, walk.workout.durationSeconds, Lang.NL),
        )
        assertEquals(
            "40 s in the zones; the rest of the 0:20 was below zone 1. Zones from your Garmin settings. Coloured bars = zones 4–5.",
            WorkoutText.zonesFoot(zones, walk.workout.durationSeconds, Lang.EN),
        )
    }

    @Test
    fun `the zones footnote gives the session total only when the zones add up to it within a minute`() {
        val zones = listOf(30.0, 600.0, 1200.0, 1000.0, 500.0).mapIndexed { i, s -> ZoneRow(i + 1, "", s) }
        assertEquals("Samen 0:56. Zones uit je Garmin-instellingen. Gekleurde balken = zone 4–5.", WorkoutText.zonesFoot(zones, 3370.0, Lang.NL))
        // 67 s below zone 1 is more than a minute: no "Samen".
        val basketballZones = WorkoutText.zoneRows(assertNotNull(basketball.heartRate))
        assertEquals(
            "55 min in de zones; de rest van de 0:56 lag onder zone 1. Zones uit je Garmin-instellingen. Gekleurde balken = zone 4–5.",
            WorkoutText.zonesFoot(basketballZones, basketball.workout.durationSeconds, Lang.NL),
        )
        assertEquals("40 s in de zones. Zones uit je Garmin-instellingen. Gekleurde balken = zone 4–5.", WorkoutText.zonesFoot(listOf(ZoneRow(1, "", 40.0)), null, Lang.NL))
        assertNull(WorkoutText.zonesFoot(listOf(ZoneRow(1, "", null)), 1200.0, Lang.NL))
    }
}
