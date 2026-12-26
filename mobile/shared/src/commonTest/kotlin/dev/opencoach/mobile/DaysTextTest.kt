package dev.opencoach.mobile

import dev.opencoach.mobile.api.Agreement
import dev.opencoach.mobile.api.ApiJson
import dev.opencoach.mobile.api.DashboardDay
import dev.opencoach.mobile.api.DataStatus
import dev.opencoach.mobile.api.FactorKey
import dev.opencoach.mobile.api.FactorRange
import dev.opencoach.mobile.api.History
import dev.opencoach.mobile.api.HistoryDay
import dev.opencoach.mobile.api.HistoryRange
import dev.opencoach.mobile.api.RangeSource
import dev.opencoach.mobile.api.RangeStatus
import dev.opencoach.mobile.api.FactorStatus
import dev.opencoach.mobile.api.MissingReason
import dev.opencoach.mobile.api.Readiness
import dev.opencoach.mobile.api.ReadinessBand
import dev.opencoach.mobile.api.ReadinessFactor
import dev.opencoach.mobile.api.SleepFeedback
import dev.opencoach.mobile.api.Trend
import dev.opencoach.mobile.api.TrendDirection
import dev.opencoach.mobile.api.TrendMetric
import dev.opencoach.mobile.api.TrendWindow
import dev.opencoach.mobile.api.YouVsGarminDay
import dev.opencoach.mobile.i18n.Lang
import dev.opencoach.mobile.i18n.days
import dev.opencoach.mobile.text.DaysText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class DaysTextTest {
    private val day = ApiJson.decodeFromString<DashboardDay>(Fixtures.dashboard)
    private val history28 = ApiJson.decodeFromString<History>(Fixtures.history28)
    private val hrvBand = FactorRange(FactorKey.HRV, RangeStatus.BELOW, 52.0, 71.0, RangeSource.GARMIN_BALANCED)

    @Test
    fun `the day header has the long weekday and the short date`() {
        assertEquals("zondag 22 nov", DaysText.heading("2026-11-22", Lang.NL))
        assertEquals("Sunday 22 Nov", DaysText.heading("2026-11-22", Lang.EN))
    }

    @Test
    fun `the day list is newest first with score and band word and keeps days without a score`() {
        val rows = DaysText.listRows(history28, Lang.NL)
        assertEquals(28, rows.size)
        assertEquals("zo 22 nov", rows[0].label)
        assertEquals("57", rows[0].score)
        assertEquals("Matig", rows[0].band)
        assertEquals("Gereed", rows[1].band)
        val empty = DaysText.listRows(History("2026-11-21", "2026-11-21", listOf(HistoryDay("2026-11-21", readinessStatus = DataStatus.INSUFFICIENT_DATA))), Lang.NL)
        assertNull(empty.single().score)
        assertEquals("zaterdag 21 nov, geen score", empty.single().a11y)
    }

    @Test
    fun `the receipt takeaway names the two factors that cost the most points and the full ones`() {
        assertEquals(
            "57 van 100: matig. HRV en rusthartslag kosten de meeste punten; je belasting is in orde.",
            DaysText.receiptTakeaway(day.readiness, Lang.NL),
        )
        assertEquals(
            "57 of 100: moderate. HRV and resting heart rate cost the most points; your load is fine.",
            DaysText.receiptTakeaway(day.readiness, Lang.EN),
        )
        assertEquals("Nog geen gereedheid voor deze dag: er ontbreken metingen.", DaysText.receiptTakeaway(Readiness(DataStatus.INSUFFICIENT_DATA), Lang.NL))
    }

    @Test
    fun `the written sum adds the points and shows the exact sum only when it was rounded`() {
        // V5-2 §15.4: numbers only, the names are in the legend.
        assertEquals("57 = 19,2 + 13,7 + 8,9 + 5,4 + 10 (57,2, afgerond)", DaysText.writtenSum(day.readiness, Lang.NL))
        val exact = day.readiness.copy(score = 57.2)
        assertTrue(DaysText.writtenSum(exact, Lang.NL)!!.endsWith("+ 10"))
        assertNull(DaysText.writtenSum(Readiness(DataStatus.INSUFFICIENT_DATA), Lang.NL))
    }

    @Test
    fun `the formula line has no factor names in either language`() {
        listOf(Lang.NL, Lang.EN).forEach { lang ->
            val sum = DaysText.writtenSum(day.readiness, lang)!!
            DaysText.FACTORS.mapNotNull { lang.days.factorInText[it] }.forEach { name ->
                assertTrue(!sum.contains(name, ignoreCase = true), "$name in the formula line: $sum")
            }
        }
    }

    @Test
    fun `the legend names every part with its value in bar order and speaks one sentence per item`() {
        val items = DaysText.legend(day.readiness, Lang.NL)
        assertEquals(
            listOf("Slaap 19,2", "HRV 13,7", "Rusthartslag 8,9", "Body Battery 5,4", "Belasting 10"),
            items.map { "${it.name} ${it.valueText}" },
        )
        assertEquals(listOf(FactorKey.SLEEP, FactorKey.HRV, FactorKey.RESTING_HR, FactorKey.BODY_BATTERY, FactorKey.LOAD), items.map { it.key })
        assertEquals(
            "Slaap: 19,2 van 30 punten. HRV: 13,7 van 25 punten. Rusthartslag: 8,9 van 20 punten. Body Battery: 5,4 van 15 punten. Belasting: 10 van 10 punten.",
            items.joinToString(" ") { it.spoken },
        )
        assertEquals("Sleep 19.2", DaysText.legend(day.readiness, Lang.EN).first().let { "${it.name} ${it.valueText}" })
    }

    @Test
    fun `factor lines carry value neutral word points of max and the arithmetic`() {
        val lines = DaysText.factorLines(day.readiness, Lang.NL)
        assertEquals(listOf(FactorKey.SLEEP, FactorKey.HRV, FactorKey.RESTING_HR, FactorKey.BODY_BATTERY, FactorKey.LOAD), lines.map { it.key })
        val hrv = lines[1]
        assertEquals("41", hrv.valueText)
        assertEquals("onder normaal", hrv.place?.word)
        assertEquals(-1, hrv.place?.direction)
        assertEquals("13,7 van 25 punten", hrv.pointsText)
        assertEquals("Deelscore 54,7 × 25% = 13,7 punten", hrv.arithmetic)
        val load = lines[4]
        assertEquals("0,94", load.valueText)
        assertEquals("binnen veilig bereik", load.place?.word)
        assertEquals("10 van 10 punten", load.pointsText)
    }

    @Test
    fun `an older day asks for a longer fixed range and the window is sliced to end at it`() {
        assertEquals(HistoryRange.FOUR_WEEKS, DaysText.fetchRange(HistoryRange.FOUR_WEEKS, "2026-11-22", "2026-11-22"))
        assertEquals(HistoryRange.THREE_MONTHS, DaysText.fetchRange(HistoryRange.FOUR_WEEKS, "2026-11-22", "2026-11-15"))
        assertEquals(HistoryRange.YEAR, DaysText.fetchRange(HistoryRange.THREE_MONTHS, "2026-11-22", "2026-11-01"))
        assertEquals(HistoryRange.WEEK, DaysText.fetchRange(HistoryRange.WEEK, null, null))
        val w = DaysText.window(history28.days, "2026-11-20", 14)
        assertEquals(14, w.size)
        assertEquals("2026-11-07", w.first().date)
        assertEquals("2026-11-20", w.last().date)
    }

    @Test
    fun `the chart takeaway names direction place against the band and a superlative`() {
        val values = listOf(60.0, 62.0, 58.0, 61.0, 58.0, 46.0)
        assertEquals(
            "HRV zakte vandaag naar 46 ms: onder je normaal en je laagste in 4 weken.",
            DaysText.chartTakeaway(FactorKey.HRV, values, hrvBand, HistoryRange.FOUR_WEEKS, today = true, lang = Lang.NL),
        )
        assertEquals(
            "HRV fell to 46 ms today: below your usual and your lowest in 4 weeks.",
            DaysText.chartTakeaway(FactorKey.HRV, values, hrvBand, HistoryRange.FOUR_WEEKS, today = true, lang = Lang.EN),
        )
        assertEquals(
            "Je rusthartslag bleef die dag op 55 bpm: binnen je normaal.",
            DaysText.chartTakeaway(FactorKey.RESTING_HR, listOf(56.0, 55.2, 55.0), FactorRange(FactorKey.RESTING_HR, RangeStatus.IN_RANGE, 50.0, 57.0), HistoryRange.WEEK, today = false, lang = Lang.NL),
        )
        assertEquals("Geen meting vandaag.", DaysText.chartTakeaway(FactorKey.HRV, listOf(50.0, null), hrvBand, HistoryRange.WEEK, true, Lang.NL))
    }

    @Test
    fun `a warming-up band gives no place word and the explanation says the band is still being learned`() {
        val warming = FactorRange(FactorKey.HRV, RangeStatus.WARMING_UP, null, null, nightsNeeded = 6)
        assertEquals("HRV steeg vandaag naar 70 ms.", DaysText.chartTakeaway(FactorKey.HRV, listOf(60.0, 70.0), warming, HistoryRange.WEEK, true, Lang.NL))
        assertEquals(
            "De dikke lijn is je 7-daggemiddelde, de stippen zijn losse dagen. Er is nog geen vlak van je normaal: je normaal wordt nog opgebouwd.",
            DaysText.chartWatZieJe(listOf(60.0, 70.0), warming, true, Lang.NL),
        )
    }

    @Test
    fun `wat zie je counts the earlier days in the band and says where today's dot is`() {
        assertEquals(
            "De dikke lijn is je 7-daggemiddelde, de stippen zijn losse dagen. Tot de dag ervoor lag alles in het vlak van je normaal. Vandaag viel de stip eronder.",
            DaysText.chartWatZieJe(listOf(60.0, 62.0, 46.0), hrvBand, true, Lang.NL),
        )
        assertTrue(DaysText.chartWatZieJe(listOf(40.0, 62.0, 60.0), hrvBand, false, Lang.NL).endsWith("Van de 2 dagen ervoor lagen er 1 in het vlak van je normaal. Die dag lag de stip in de baan."))
    }

    @Test
    fun `the small multiples takeaway groups the metrics below and above the band`() {
        val w = DaysText.window(history28.days, "2026-11-22", 14)
        val rows = DaysText.nightsRows(w, history28.bands, Lang.NL)
        assertEquals(listOf(FactorKey.SLEEP, FactorKey.RESTING_HR, FactorKey.BODY_BATTERY), rows.map { it.key })
        assertEquals(14, rows[0].values.size)
        assertEquals("64", rows[0].valueText)
        // Sleep 64 is inside 63,2–82,2; resting HR 56 inside 48,7–56,3; Body Battery 36 inside 33,9–79,9.
        assertEquals("Vandaag lagen slaap, rusthartslag en Body Battery binnen je normaal.", DaysText.nightsTakeaway(rows, true, Lang.NL))
        val mixed = rows.mapIndexed { i, r -> r.copy(place = listOf(-1, 1, -1)[i]) }
        assertEquals(
            "Vandaag lagen slaap en Body Battery onder je normaal, en lag rusthartslag erboven.",
            DaysText.nightsTakeaway(mixed, true, Lang.NL),
        )
    }

    @Test
    fun `the rows under the chart are the other chart metrics so HRV can be shown again`() {
        assertEquals(listOf(FactorKey.SLEEP, FactorKey.RESTING_HR, FactorKey.BODY_BATTERY), DaysText.nightsKeys(FactorKey.HRV))
        assertEquals(listOf(FactorKey.HRV, FactorKey.SLEEP, FactorKey.BODY_BATTERY), DaysText.nightsKeys(FactorKey.RESTING_HR))
    }

    @Test
    fun `stress is placed against its own 28-day mean and spread`() {
        // Stress 27 against 28,2 ± 6,1: within.
        assertEquals("binnen normaal", DaysText.usualPlace(day.stress.average, Lang.NL)?.word)
        assertNull(DaysText.usualPlace(day.stress.average.copy(baseline28d = null), Lang.NL))
    }

    @Test
    fun `your morning reads the energy word and the agreement of that day`() {
        assertEquals(2, DaysText.energy(day))
        assertEquals("Moe", DaysText.energyWord(2, Lang.NL))
        val agreed = day.copy(youVsGarmin = listOf(YouVsGarminDay("2026-11-22", energy = 4, agreement = Agreement.YOU_HIGHER)), checkin = null)
        assertEquals(4, DaysText.energy(agreed))
        assertEquals("Je voelt je beter dan je metingen zeggen.", DaysText.agreementSentence(agreed, Lang.NL))
        assertNull(DaysText.agreementSentence(day.copy(youVsGarmin = emptyList()), Lang.NL))
    }

    @Test
    fun `trends are sentences with the recent and long-term means`() {
        val t = Trend(TrendMetric.RESTING_HR, DataStatus.OK, TrendWindow(52.8, 30), TrendWindow(53.7, 115), -1.0, TrendDirection.DOWN)
        assertEquals("Je rusthartslag daalt: gemiddeld 52,8 de laatste 30 dagen, tegen 53,7 over 6 maanden.", DaysText.trendSentence(t, Lang.NL))
        val sleep = Trend(TrendMetric.SLEEP_DURATION, DataStatus.OK, TrendWindow(26700.0, 30), TrendWindow(26100.0, 120), 600.0, TrendDirection.STABLE)
        assertEquals("Your sleep duration is steady: on average 7:25 over the last 30 days, against 7:15 over 6 months.", DaysText.trendSentence(sleep, Lang.EN))
        val few = Trend(TrendMetric.HRV, DataStatus.INSUFFICIENT_DATA, TrendWindow(null, 3))
        assertEquals("Je HRV: nog te weinig gegevens (3 van 14 dagen).", DaysText.trendSentence(few, Lang.NL))
    }

    @Test
    fun `sleep feedback codes become our own sentences and unknown codes say nothing`() {
        assertEquals("Je slaap: vooral lichte slaap.", DaysText.sleepFeedback(SleepFeedback("NEGATIVE_LIGHT", null), Lang.NL))
        assertEquals(
            "Korte slaap, maar verfrissend. Een zware training woog door op je slaap.",
            DaysText.sleepFeedback(SleepFeedback("POSITIVE_SHORT_BUT_REFRESHING", "NEGATIVE_STRENUOUS_EXERCISE"), Lang.NL),
        )
        assertNull(DaysText.sleepFeedback(SleepFeedback("SOMETHING_NEW", "ALSO_NEW"), Lang.NL))
        assertNull(DaysText.sleepFeedback(null, Lang.NL))
    }

    private fun okFactor(key: FactorKey, weight: Double, effective: Double, subScore: Double) = ReadinessFactor(
        key, FactorStatus.OK, weight = weight, effectiveWeight = effective, value = subScore, subScore = subScore,
        contribution = subScore * effective,
    )

    @Test
    fun `with a factor missing the slots use the effective weights and the missing factor has no slot`() {
        // HRV MISSING: its 25 % is re-normalised over the other four (ADR 0004), so sleep may score more than 30.
        val r = Readiness(
            DataStatus.OK, score = 82.0, band = ReadinessBand.READY,
            factors = listOf(
                okFactor(FactorKey.SLEEP, 0.30, 0.40, 90.0),
                ReadinessFactor(FactorKey.HRV, FactorStatus.MISSING, MissingReason.NO_DATA, weight = 0.25, effectiveWeight = 0.0),
                okFactor(FactorKey.RESTING_HR, 0.15, 0.20, 70.0),
                okFactor(FactorKey.BODY_BATTERY, 0.20, 0.80 / 3, 75.0),
                okFactor(FactorKey.LOAD, 0.10, 0.40 / 3, 100.0),
            ),
        )
        val lines = DaysText.factorLines(r, Lang.NL)
        val sleep = lines.first { it.key == FactorKey.SLEEP }
        assertEquals(40.0, sleep.max, 1e-9)
        assertEquals(36.0, sleep.points ?: 0.0, 1e-9)
        assertEquals("36 van 40 punten", sleep.pointsText)
        val hrv = lines.first { it.key == FactorKey.HRV }
        assertEquals(0.0, hrv.max)
        assertNull(hrv.points)
        assertEquals("telt niet mee", hrv.pointsText)
        assertEquals("not counted", DaysText.factorLines(r, Lang.EN).first { it.key == FactorKey.HRV }.pointsText)
        assertEquals(100.0, lines.sumOf { it.max }, 1e-9, "the slots add up to 100")
        lines.filter { it.max > 0 }.forEach { assertTrue((it.points ?: 0.0) <= it.max + 1e-9, "${it.key} fits its slot") }
    }

    @Test
    fun `warming up counts to 14 days for a 28-day band and 27 days for the load`() {
        fun warmingOn(key: FactorKey, needed: Int?) = Readiness(
            DataStatus.INSUFFICIENT_DATA,
            factors = listOf(ReadinessFactor(key, FactorStatus.MISSING, range = FactorRange(key, RangeStatus.WARMING_UP, nightsNeeded = needed))),
        )
        val hrv = DaysText.warming(warmingOn(FactorKey.HRV, 6), Lang.NL)
        assertEquals("Nog ongeveer 6 dagen tot je normaal bekend is.", hrv?.sentence)
        assertEquals("8 van 14 dagen", hrv?.count)
        assertEquals(8, hrv?.have)
        assertEquals(14, hrv?.of)
        val load = DaysText.warming(warmingOn(FactorKey.LOAD, 20), Lang.NL)
        assertEquals("Nog ongeveer 20 dagen tot je belasting bekend is.", load?.sentence)
        assertEquals("7 van 27 dagen", load?.count)
        assertEquals("7 of 27 days", DaysText.warming(warmingOn(FactorKey.LOAD, 20), Lang.EN)?.count)
    }

    @Test
    fun `the chart says the normal in full words and nothing without one`() {
        assertEquals("Jouw normaal 52 tot 71 milliseconden.", DaysText.chartA11y(FactorKey.HRV, hrvBand, Lang.NL))
        assertEquals("Your usual 52 to 71 milliseconds.", DaysText.chartA11y(FactorKey.HRV, hrvBand, Lang.EN))
        assertNull(DaysText.chartA11y(FactorKey.HRV, FactorRange(FactorKey.HRV, RangeStatus.WARMING_UP, nightsNeeded = 6), Lang.NL))
        assertNull(DaysText.chartA11y(FactorKey.HRV, null, Lang.EN))
    }

    @Test
    fun `warming up without nightsNeeded shows the state without a number`() {
        val r = Readiness(
            DataStatus.INSUFFICIENT_DATA,
            factors = listOf(ReadinessFactor(FactorKey.HRV, FactorStatus.MISSING, range = FactorRange(FactorKey.HRV, RangeStatus.WARMING_UP))),
        )
        val w = DaysText.warming(r, Lang.NL)
        assertEquals("Je normaal wordt nog opgebouwd.", w?.sentence)
        assertNull(w?.count)
        assertNull(DaysText.warming(day.readiness, Lang.NL), "no warming band, no warming line")
    }
}
