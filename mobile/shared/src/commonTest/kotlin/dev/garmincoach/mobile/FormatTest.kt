package dev.garmincoach.mobile

import dev.garmincoach.mobile.api.MetricUnit
import dev.garmincoach.mobile.format.CalendarDate
import dev.garmincoach.mobile.format.formatCode
import dev.garmincoach.mobile.format.formatDayHeading
import dev.garmincoach.mobile.format.formatDayShort
import dev.garmincoach.mobile.format.formatDuration
import dev.garmincoach.mobile.format.formatHoursMinutes
import dev.garmincoach.mobile.format.formatMetricValue
import dev.garmincoach.mobile.format.formatNumber
import dev.garmincoach.mobile.format.formatSigned
import dev.garmincoach.mobile.format.formatTime
import dev.garmincoach.mobile.format.formatTypeKey
import dev.garmincoach.mobile.format.formatWeekdayShort
import dev.garmincoach.mobile.format.formatZoneTime
import dev.garmincoach.mobile.i18n.Lang
import kotlin.test.Test
import kotlin.test.assertEquals

/** nl-NL and en-GB as Intl formats them in the web app. */
class FormatTest {

    @Test
    fun `numbers use the locale's separators and round half away from zero`() {
        assertEquals("1.234,5", formatNumber(1234.45, Lang.NL, 1))
        assertEquals("1,234.5", formatNumber(1234.45, Lang.EN, 1))
        assertEquals("12.345", formatNumber(12345.0, Lang.NL))
        assertEquals("66", formatNumber(65.5, Lang.NL))
        assertEquals("-3", formatNumber(-2.5, Lang.EN))
        assertEquals("0", formatNumber(-0.2, Lang.EN))
        assertEquals("1,30", formatNumber(1.3, Lang.NL, 2))
        assertEquals("—", formatNumber(null, Lang.NL))
        assertEquals("—", formatNumber(Double.NaN, Lang.NL))
    }

    @Test
    fun `signed values use a real minus and no sign at zero`() {
        assertEquals("+3,6", formatSigned(3.6, Lang.NL))
        assertEquals("−2.1", formatSigned(-2.1, Lang.EN))
        assertEquals("0,0", formatSigned(0.04, Lang.NL))
    }

    @Test
    fun `durations and units`() {
        assertEquals("7:30", formatHoursMinutes(27000.0))
        assertEquals("1:02:05", formatDuration(3725.0))
        assertEquals("45:00", formatDuration(2700.0))
        assertEquals("58 ms", formatMetricValue(58.0, MetricUnit.ms, Lang.NL))
        assertEquals("1,12", formatMetricValue(1.123, MetricUnit.ratio, Lang.NL))
        assertEquals("6:21", formatMetricValue(22860.0, MetricUnit.seconds, Lang.EN))
        assertEquals("45 s", formatZoneTime(45.0, Lang.NL))
        assertEquals("1 u 05 min", formatZoneTime(3900.0, Lang.NL))
        assertEquals("1 h 05 min", formatZoneTime(3900.0, Lang.EN))
    }

    @Test
    fun `calendar dates are never shifted and read in both languages`() {
        assertEquals("zondag 22 november", formatDayHeading("2026-11-22", Lang.NL, 2026))
        assertEquals("Sunday 22 November 2026", formatDayHeading("2026-11-22", Lang.EN, 2025))
        assertEquals("vr", formatWeekdayShort("2026-11-20", Lang.NL))
        assertEquals("13 nov", formatDayShort("2026-11-13", Lang.NL))
        assertEquals("1 Sept", formatDayShort("2026-09-01", Lang.EN))
        assertEquals("2024-03-01", CalendarDate.parse("2024-02-28")!!.plusDays(2).toString())
        assertEquals("2026-01-01", CalendarDate.parse("2025-12-31")!!.plusDays(1).toString())
        assertEquals(4, CalendarDate.parse("1970-01-01")!!.isoDayOfWeek)
        assertEquals(null, CalendarDate.parse("2026-13-01"))
    }

    @Test
    fun `a local date-time is read as written`() {
        assertEquals("07:40", formatTime("2026-11-22T07:40:00"))
        assertEquals("—", formatTime("not a time"))
    }

    @Test
    fun `Garmin codes and workout types read as words`() {
        assertEquals("In balans", formatCode("BALANCED", Lang.NL))
        assertEquals("Highly improving", formatCode("HIGHLY_IMPROVING", Lang.EN))
        assertEquals("Krachttraining", formatTypeKey("strength_training", Lang.NL))
        assertEquals("Strength training", formatTypeKey("strength_training", Lang.EN))
        assertEquals("Overig", formatTypeKey(null, Lang.NL))
    }
}
