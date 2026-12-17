package dev.opencoach.mobile

import dev.opencoach.mobile.api.ApiException
import dev.opencoach.mobile.api.ApiJson
import dev.opencoach.mobile.api.GarminMode
import dev.opencoach.mobile.api.TargetHistory
import dev.opencoach.mobile.api.TargetHistoryDay
import dev.opencoach.mobile.api.TargetHistoryWeek
import dev.opencoach.mobile.i18n.Lang
import dev.opencoach.mobile.state.LoadState
import dev.opencoach.mobile.text.Burned
import dev.opencoach.mobile.text.BurnedMean
import dev.opencoach.mobile.text.BurnedState
import dev.opencoach.mobile.text.BurnedWord
import dev.opencoach.mobile.text.FoodText
import dev.opencoach.mobile.text.HistoryPhase
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * "Gegeten en verbrand" on Gewicht (design D98, ADR 0022 F37): every decision of the section as a pure function, from the ADR's contract fixtures
 * (`food-history-burned.json`: today is Wednesday 2026-12-09; `food-history-waiting.json`: 12-08 waits for the watch).
 */
class BurnedTextTest {
    private val burned: TargetHistory = ApiJson.decodeFromString(TargetHistory.serializer(), Fixtures.foodHistoryBurned)
    private val waiting: TargetHistory = ApiJson.decodeFromString(TargetHistory.serializer(), Fixtures.foodHistoryWaiting)
    private val NB = FoodText.NBSP

    private fun TargetHistory.day(date: String) = days.first { it.date == date }
    private fun view(h: TargetHistory, date: String, lang: Lang = Lang.NL) = Burned.dayView(lang, h.day(date), date == Burned.lastDate(h), Burned.barMax(h))
    private fun synthetic(date: String = "2026-12-01", intake: Double? = 2000.0, complete: Boolean = true, burned: Double? = 2000.0, resting: Double? = 1700.0, active: Double? = 300.0, balance: Double? = null) =
        TargetHistoryDay(date, intakeKcal = intake, complete = complete, burnedKcal = burned, burnedRestingKcal = resting, burnedActiveKcal = active, balanceKcal = balance)

    // ---- the contract ----

    @Test
    fun `the burned fixture decodes its fields and its weeks`() {
        assertEquals(56, burned.days.size)
        assertEquals("2026-12-09", Burned.lastDate(burned))
        assertEquals(8, burned.weeks.size)
        assertEquals(TargetHistoryWeek("2026-11-30", 4, -280.0), burned.weeks.first { it.from == "2026-11-30" })
        assertNull(burned.weeks.first { it.from == "2026-12-07" }.meanBalanceKcal)
        val d = burned.day("2026-11-30")
        assertEquals(listOf(2840.0, 1712.0, 1128.0, -690.0), listOf(d.burnedKcal, d.burnedRestingKcal, d.burnedActiveKcal, d.balanceKcal))
        assertNull(burned.day("2026-11-19").burnedRestingKcal)
    }

    @Test
    fun `an older answer without the new fields reads as null and no weeks`() {
        val old = ApiJson.decodeFromString(TargetHistory.serializer(), Fixtures.foodHistory)
        assertTrue(old.weeks.isEmpty())
        assertTrue(old.days.all { it.burnedKcal == null && it.balanceKcal == null && it.burnedRestingKcal == null && it.burnedActiveKcal == null })
    }

    // ---- section choice (design 1) ----

    @Test
    fun `the burned section needs a burned value an eaten value and a week`() {
        assertTrue(Burned.showsBurned(burned, null))
        assertTrue(Burned.showsBurned(burned, false))
        assertFalse(Burned.showsBurned(burned.copy(weeks = emptyList()), null), "no weeks")
        assertFalse(Burned.showsBurned(burned.copy(days = burned.days.map { it.copy(burnedKcal = null) }), null), "no burned value")
        assertFalse(Burned.showsBurned(burned.copy(days = burned.days.map { it.copy(intakeKcal = null) }), null), "nothing eaten")
        assertFalse(Burned.showsBurned(TargetHistory(), null), "an empty answer")
    }

    @Test
    fun `a mode known to be without a Garmin shows the chart whatever the answer holds`() {
        assertFalse(Burned.showsBurned(burned, true))
        assertEquals(true, Burned.noGarmin(GarminMode.NONE))
        assertEquals(true, Burned.noGarmin(GarminMode.PENDING))
        assertEquals(false, Burned.noGarmin(GarminMode.CONNECTED))
        assertNull(Burned.noGarmin(null), "not known yet: the answer decides")
    }

    // ---- the week (design 2) ----

    @Test
    fun `it opens on the week of yesterday`() {
        assertEquals("2026-12-07", Burned.defaultMonday(burned.days))
        assertEquals("2026-12-07", Burned.resolveMonday(null, burned))
    }

    @Test
    fun `an answer that ends on a Monday opens on last week`() {
        val monday = burned.copy(days = burned.days.dropLast(2) + burned.day("2026-12-06").copy() + burned.day("2026-12-06").copy(date = "2026-12-07"))
        assertEquals("2026-11-30", Burned.defaultMonday(monday.days))
        val tuesday = monday.copy(days = monday.days + burned.day("2026-12-06").copy(date = "2026-12-08"))
        assertEquals("2026-12-07", Burned.defaultMonday(tuesday.days))
    }

    @Test
    fun `a picked week that the answer no longer lists gives the default week`() {
        assertEquals("2026-11-30", Burned.resolveMonday("2026-11-30", burned))
        assertEquals("2026-12-07", Burned.resolveMonday("2026-01-05", burned))
    }

    @Test
    fun `the week buttons are hidden at both ends of the weeks`() {
        assertEquals(null to "2026-10-26", Burned.neighbours(burned, "2026-10-19"))
        assertEquals("2026-11-30" to null, Burned.neighbours(burned, "2026-12-07"))
        assertEquals("2026-11-23" to "2026-12-07", Burned.neighbours(burned, "2026-11-30"))
    }

    @Test
    fun `the running week lists its days up to the last day of the answer`() {
        assertEquals(listOf("2026-12-07", "2026-12-08", "2026-12-09"), Burned.weekDays(burned, "2026-12-07").map { it.date })
        assertEquals(7, Burned.weekDays(burned, "2026-11-30").size)
    }

    @Test
    fun `the week label names the running week and the one before and gives older weeks the range alone`() {
        assertEquals("Deze week${NB}· 7 – 13 dec", Burned.weekLabel(Lang.NL, burned, "2026-12-07"))
        assertEquals("Vorige week${NB}· 30 nov – 6 dec", Burned.weekLabel(Lang.NL, burned, "2026-11-30"))
        assertEquals("23 – 29 nov", Burned.weekLabel(Lang.NL, burned, "2026-11-23"))
        assertEquals("This week${NB}· 7 – 13 Dec", Burned.weekLabel(Lang.EN, burned, "2026-12-07"))
        assertEquals("Last week${NB}· 30 Nov – 6 Dec", Burned.weekLabel(Lang.EN, burned, "2026-11-30"))
        assertEquals("Vorige week\n30 nov – 6 dec", Burned.weekLabel(Lang.NL, burned, "2026-11-30", stacked = true))
    }

    @Test
    fun `today is the last day of the answer and never the clock`() {
        assertEquals(BurnedWord.TODAY, Burned.wordKind(burned.day("2026-12-09"), isToday = true))
        // The answer of yesterday keeps its own last day as today.
        val yesterdays = burned.copy(days = burned.days.dropLast(1))
        assertEquals("2026-12-08", Burned.lastDate(yesterdays))
        assertEquals("vandaag loopt nog", view(yesterdays, "2026-12-08").word)
    }

    // ---- the mean (design 2 "The week") ----

    @Test
    fun `four counted days give the lead and under four only the few line`() {
        val four = assertIs<BurnedMean.Lead>(Burned.mean(Lang.NL, Burned.weekOf(burned, "2026-11-30")))
        assertEquals("280${NB}kcal minder", four.lead)
        assertEquals("gegeten dan verbrand, gemiddeld per dag over de 4${NB}dagen die meetellen", four.tail)
        val few = assertIs<BurnedMean.Few>(Burned.mean(Lang.NL, Burned.weekOf(burned, "2026-10-26")))
        // S6: every space inside "{n} van de 4" is glued, not only the first.
        assertEquals("Nog geen gemiddelde. Dagen die meetellen: 3${NB}van${NB}de${NB}4 die nodig zijn.", few.text)
        assertEquals("Nog geen gemiddelde. Dagen die meetellen: 2${NB}van${NB}de${NB}4 die nodig zijn.", assertIs<BurnedMean.Few>(Burned.mean(Lang.NL, Burned.weekOf(burned, "2026-12-07"))).text)
        assertEquals("No average yet. Days that count: 3${NB}of${NB}the${NB}4 needed.", assertIs<BurnedMean.Few>(Burned.mean(Lang.EN, Burned.weekOf(burned, "2026-10-26"))).text)
        assertNull(Burned.mean(Lang.NL, null))
    }

    @Test
    fun `a mean over ten counted days reads in English too`() {
        val over = assertIs<BurnedMean.Lead>(Burned.mean(Lang.EN, TargetHistoryWeek("2026-11-09", 6, 910.0)))
        assertEquals("910${NB}kcal more", over.lead)
        assertEquals("than you burned, on average per day over the 6${NB}days that count", over.tail)
        assertEquals("910${NB}kcal meer", assertIs<BurnedMean.Lead>(Burned.mean(Lang.NL, TargetHistoryWeek("2026-11-09", 6, 910.0))).lead)
    }

    @Test
    fun `a mean under 100 either way reads about as much`() {
        for (m in listOf(-99.0, 0.0, 99.0)) {
            val lead = assertIs<BurnedMean.Lead>(Burned.mean(Lang.NL, TargetHistoryWeek("2026-11-09", 5, m)))
            assertEquals("Ongeveer evenveel", lead.lead, "mean $m")
            assertEquals("gegeten als verbrand, gemiddeld per dag over de 5${NB}dagen die meetellen", lead.tail)
        }
        assertEquals("100${NB}kcal minder", assertIs<BurnedMean.Lead>(Burned.mean(Lang.NL, TargetHistoryWeek("2026-11-09", 5, -100.0))).lead)
        assertEquals("100${NB}kcal meer", assertIs<BurnedMean.Lead>(Burned.mean(Lang.NL, TargetHistoryWeek("2026-11-09", 5, 100.0))).lead)
    }

    // ---- the word of a day (design 2 table) ----

    @Test
    fun `the word of a day follows the table cell by cell`() {
        fun kind(date: String, h: TargetHistory = burned) = Burned.wordKind(h.day(date), date == Burned.lastDate(h))
        assertEquals(BurnedWord.TODAY, kind("2026-12-09"), "1 today")
        assertEquals(BurnedWord.NONE, kind("2026-11-12"), "2 nothing eaten and nothing burned")
        assertEquals(BurnedWord.EVEN, kind("2026-12-02"), "3 under 100 either way")
        assertEquals(BurnedWord.UNDER, kind("2026-11-30"), "4 negative")
        assertEquals(BurnedWord.OVER, kind("2026-12-01"), "4 positive")
        assertEquals(BurnedWord.NO_FOOD, kind("2026-12-05"), "5 nothing eaten")
        assertEquals(BurnedWord.INCOMPLETE, kind("2026-12-03"), "6 not complete")
        assertEquals(BurnedWord.NO_GARMIN, kind("2026-12-04"), "7 nothing burned")
        assertEquals(BurnedWord.WAITING, kind("2026-12-08", waiting), "8 complete and no difference")
        assertEquals(BurnedWord.OVER, kind("2026-12-08"), "the same day with its difference")
    }

    @Test
    fun `the first match wins`() {
        // today beats a difference; none beats everything below; a difference beats incomplete; no food beats incomplete; incomplete beats no Garmin.
        assertEquals(BurnedWord.TODAY, Burned.wordKind(synthetic(balance = 500.0), true))
        assertEquals(BurnedWord.NONE, Burned.wordKind(synthetic(intake = null, burned = null, complete = false), false))
        assertEquals(BurnedWord.UNDER, Burned.wordKind(synthetic(complete = false, balance = -500.0), false))
        assertEquals(BurnedWord.NO_FOOD, Burned.wordKind(synthetic(intake = null, complete = false), false))
        assertEquals(BurnedWord.INCOMPLETE, Burned.wordKind(synthetic(burned = null, complete = false), false))
        assertEquals(BurnedWord.NO_GARMIN, Burned.wordKind(synthetic(burned = null), false))
    }

    @Test
    fun `the words of the fixture days`() {
        assertEquals("690 minder", view(burned, "2026-11-30").word)
        assertEquals("640 meer", view(burned, "2026-12-01").word)
        assertEquals("ongeveer gelijk", view(burned, "2026-12-02").word)
        assertEquals("niet volledig", view(burned, "2026-12-03").word)
        assertEquals("niets van Garmin", view(burned, "2026-12-04").word)
        assertEquals("niets opgeschreven", view(burned, "2026-12-05").word)
        assertEquals("geen gegevens", view(burned, "2026-11-12").word)
        assertEquals("vandaag loopt nog", view(burned, "2026-12-09").word)
        assertEquals("wacht op Garmin", view(waiting, "2026-12-08").word)
        assertEquals("not complete", view(burned, "2026-12-03", Lang.EN).word)
        assertEquals("nothing from Garmin", view(burned, "2026-12-04", Lang.EN).word)
        assertEquals("waiting for Garmin", view(waiting, "2026-12-08", Lang.EN).word)
    }

    @Test
    fun `only a difference is strong`() {
        val strong = burned.days.filter { it.date >= "2026-11-30" && it.date <= "2026-12-09" }.map { view(burned, it.date) }.filter { it.strong }.map { it.kind }.toSet()
        assertEquals(setOf(BurnedWord.UNDER, BurnedWord.OVER, BurnedWord.EVEN), strong)
        assertFalse(view(burned, "2026-12-03").strong)
        assertFalse(view(burned, "2026-12-09").strong)
    }

    @Test
    fun `a difference under 100 either way is about equal and 100 is a difference`() {
        fun word(b: Double) = Burned.dayView(Lang.NL, synthetic(balance = b), false, 3000.0).word
        assertEquals("ongeveer gelijk", word(-99.0))
        assertEquals("ongeveer gelijk", word(0.0))
        assertEquals("ongeveer gelijk", word(99.0))
        assertEquals("100 minder", word(-100.0))
        assertEquals("100 meer", word(100.0))
    }

    @Test
    fun `opened a difference of minus 99 reads its exact number and zero reads Evenveel`() {
        fun first(b: Double, lang: Lang = Lang.NL) = Burned.dayView(lang, synthetic(balance = b), false, 3000.0).first
        assertEquals("99${NB}kcal minder gegeten dan verbrand.", first(-99.0))
        assertEquals("Evenveel gegeten als verbrand.", first(0.0))
        assertEquals("99${NB}kcal meer gegeten dan verbrand.", first(99.0))
        assertEquals("You ate as much as you burned.", first(0.0, Lang.EN))
        assertEquals("You ate 99${NB}kcal less than you burned.", first(-99.0, Lang.EN))
        assertNull(Burned.dayView(Lang.NL, synthetic(balance = null), false, 3000.0).first, "no difference: no first line")
    }

    @Test
    fun `a very large difference is a number like any other`() {
        val d = Burned.dayView(Lang.NL, synthetic(intake = 1000.0, burned = 3950.0, balance = -2950.0), false, 3950.0)
        assertEquals("2.950 minder", d.word)
        assertEquals("2.950${NB}kcal minder gegeten dan verbrand.", d.first)
        assertTrue(d.strong)
        assertEquals("2,950 less", Burned.dayView(Lang.EN, synthetic(balance = -2950.0), false, 3950.0).word)
    }

    @Test
    fun `the client never subtracts a difference it shows is the field of the answer`() {
        // The numbers say 2000 - 2000 = 0, the field says -420: the field is shown.
        assertEquals("420${NB}kcal minder gegeten dan verbrand.", Burned.dayView(Lang.NL, synthetic(balance = -420.0), false, 3000.0).first)
        // No field, no difference, whatever the two numbers say.
        val none = Burned.dayView(Lang.NL, synthetic(intake = 1500.0, burned = 2500.0, balance = null), false, 3000.0)
        assertNull(none.first)
        assertEquals("wacht op Garmin", none.word)
        // The mean is the field too.
        val lead = assertIs<BurnedMean.Lead>(Burned.mean(Lang.NL, TargetHistoryWeek("2026-11-30", 7, -280.0)))
        assertEquals("280${NB}kcal minder", lead.lead)
    }

    // ---- bars (design 2 "Bars") ----

    @Test
    fun `the bars scale over the whole answer`() {
        assertEquals(3547.0, Burned.barMax(burned))
        val max = Burned.barMax(burned)
        val a = view(burned, "2026-12-07")
        val old = view(burned, "2026-11-18")
        assertEquals(2790f / 3547f * 100f, assertNotNull(a.burnedPct), 0.01f)
        assertEquals(3534f / 3547f * 100f, assertNotNull(old.burnedPct), 0.01f)
        assertTrue(max > 0.0)
        assertEquals(0.0, Burned.barMax(TargetHistory()))
    }

    @Test
    fun `a null part has a dash and no bar`() {
        val noFood = view(burned, "2026-12-05")
        assertNull(noFood.eatenPct)
        assertEquals("—", noFood.eaten)
        assertNotNull(noFood.burnedPct)
        val none = view(burned, "2026-11-12")
        assertNull(none.eatenPct)
        assertNull(none.burnedPct)
        assertEquals("—" to "—", none.eaten to none.burned)
        assertEquals("—", view(burned, "2026-12-04").burned)
        // A zero is a bar of length zero, never a dash.
        assertEquals(0f, Burned.dayView(Lang.NL, synthetic(intake = 0.0), false, 3000.0).eatenPct)
    }

    @Test
    fun `the open bars follow the word`() {
        assertEquals(true to true, view(burned, "2026-12-09").let { it.eatenOpen to it.burnedOpen }, "today: both open")
        assertEquals(true to false, view(burned, "2026-12-03").let { it.eatenOpen to it.burnedOpen }, "incomplete: the eaten bar")
        assertEquals(false to true, view(waiting, "2026-12-08").let { it.eatenOpen to it.burnedOpen }, "waiting: the burned bar")
        assertEquals(false to false, view(burned, "2026-11-30").let { it.eatenOpen to it.burnedOpen })
    }

    // ---- opening a day (design 2 "Opening a day") ----

    @Test
    fun `a day without a burned value cannot open`() {
        assertFalse(view(burned, "2026-12-04").canOpen)
        assertFalse(view(burned, "2026-11-12").canOpen)
        assertTrue(view(burned, "2026-12-05").canOpen, "nothing eaten but burned: it opens")
        assertTrue(view(burned, "2026-12-09").canOpen, "today has burned")
    }

    @Test
    fun `an open day has resting and active or the noParts line`() {
        assertEquals("1.712${NB}kcal" to "1.128${NB}kcal", view(burned, "2026-11-30").parts)
        assertNull(view(burned, "2026-11-19").parts, "resting unknown: the two lines give way")
    }

    // ---- speech (design 5) ----

    @Test
    fun `a row is spoken with the date in full both parts and the first line`() {
        val spoken = view(burned, "2026-11-30").spoken
        assertEquals("Maandag 30 november. Gegeten 2.150 kcal, verbrand 2.840 kcal. 690 kcal minder gegeten dan verbrand.", spoken)
    }

    @Test
    fun `a row without a difference is spoken with its word and a null part is left out`() {
        assertEquals("Vrijdag 4 december. Gegeten 2.290 kcal. Niets van Garmin.", view(burned, "2026-12-04").spoken)
        assertEquals("Zaterdag 5 december. Verbrand 2.530 kcal. Niets opgeschreven.", view(burned, "2026-12-05").spoken)
        assertEquals("Donderdag 12 november. Geen gegevens.", view(burned, "2026-11-12").spoken)
        assertEquals("Woensdag 9 december. Gegeten 1.180 kcal, verbrand 2.290 kcal. Vandaag loopt nog.", view(burned, "2026-12-09").spoken)
        assertEquals("Wednesday 9 December. Eaten 1,180 kcal, burned 2,290 kcal. Today isn't over yet.", view(burned, "2026-12-09", Lang.EN).spoken)
        assertEquals("Wednesday 2 December. Eaten 2,610 kcal, burned 2,655 kcal. You ate 45 kcal less than you burned.", view(burned, "2026-12-02", Lang.EN).spoken)
    }

    @Test
    fun `the date column is the short weekday and the day`() {
        assertEquals("ma 7", view(burned, "2026-12-07").shortDate)
        assertEquals("Mon 7", view(burned, "2026-12-07", Lang.EN).shortDate)
    }

    // ---- large text (design 5) ----

    @Test
    fun `rows stack at an accessibility text size and at AX5 every part has its own line`() {
        assertFalse(Burned.partsOwnLine(40f / 17f), "AX3")
        assertTrue(Burned.partsOwnLine(53f / 17f), "AX5")
    }

    @Test
    fun `at AX5 a part is closer in itself than to the next and the other sizes keep 4`() {
        // R10: "2.150 kcal" stands closer to "gegeten" (inside its part) than to "verbrand" (the next part).
        val ax5 = Burned.stackGaps(true)
        assertEquals(Burned.StackGaps(betweenParts = 16, openTop = 12, betweenPairs = 16, partLineHeight = 1.15f), ax5)
        assertEquals(Burned.StackGaps(betweenParts = 4, openTop = 8, betweenPairs = 12, partLineHeight = null), Burned.stackGaps(false))
    }

    @Test
    fun `the date column is measured over every date of the answer and the word column is 96 or 144`() {
        val all = Burned.dateTexts(burned, Lang.NL)
        assertEquals(56, all.size, "all eight weeks, not the week on screen")
        assertTrue("ma 30" in all && "ma 7" in all)
        assertEquals(listOf("Mon 7"), Burned.dateTexts(burned, Lang.EN).filter { it == "Mon 7" })
        assertEquals(96f, Burned.wordColumn(393f))
        assertEquals(96f, Burned.wordColumn(479.5f))
        assertEquals(144f, Burned.wordColumn(480f), "from a section width of 480 dp")
        assertEquals(144f, Burned.wordColumn(680f))
    }

    @Test
    fun `the word column grows to the widest single word and never below 96 or 144`() {
        assertEquals(96f, Burned.wordColumn(393f, 80f), "a narrow word leaves the column at 96")
        assertEquals(96f, Burned.wordColumn(393f, 96f))
        assertEquals(131.5f, Burned.wordColumn(393f, 131.5f), "a wider word makes the column that wide")
        assertEquals(144f, Burned.wordColumn(1180f, 120f), "on the iPad 144 stays")
        assertEquals(150f, Burned.wordColumn(1180f, 150f))
    }

    @Test
    fun `the words the column is measured over are every single row word of the language in its style`() {
        val nl = Burned.wordTokens(Lang.NL)
        val strong = nl.filter { it.strong }.map { it.text }
        assertEquals(listOf("ongeveer", "gelijk"), strong, "only the even word is strong")
        val soft = nl.filter { !it.strong }.map { it.text }
        for (w in listOf("vandaag", "loopt", "nog", "niets", "opgeschreven", "van", "Garmin", "wacht", "op", "geen", "gegevens", "niet", "volledig")) assertTrue(w in soft, "$w is measured")
        assertTrue(nl.none { it.text.isEmpty() || ' ' in it.text }, "split on spaces")
        assertTrue(nl.none { it.text.any(Char::isDigit) } && "minder" !in nl.map { it.text } && "meer" !in nl.map { it.text }, "the words with a number are not in it")
        assertEquals(nl.size, nl.distinct().size, "each word once")
        val en = Burned.wordTokens(Lang.EN)
        assertTrue(en.any { it.text == "isn't" && !it.strong } && en.any { it.text == "equal" && it.strong }, "the language decides")
    }

    // ---- day changed (design 4) ----

    @Test
    fun `a later calendar day than the last day of the answer is a day changed`() {
        assertTrue(Burned.dayChanged(burned, "2026-12-10"))
        assertTrue(Burned.dayChanged(burned, "2027-01-01"))
        assertFalse(Burned.dayChanged(burned, "2026-12-09"), "the same day")
        assertFalse(Burned.dayChanged(burned, "2026-12-08"), "a clock that went back")
        assertFalse(Burned.dayChanged(null, "2026-12-10"), "nothing known and no failed read to compare with")
        assertFalse(Burned.dayChanged(TargetHistory(), "2026-12-10"))
    }

    @Test
    fun `a failed read with nothing known reads again on a return on a later device day than that read`() {
        // Design 4 FAILED x midnight: "re-read on return". The comparison day is the device day of the failed read.
        assertTrue(Burned.dayChanged(null, "2026-12-10", failedOn = "2026-12-09"))
        assertFalse(Burned.dayChanged(null, "2026-12-09", failedOn = "2026-12-09"), "the same day: no read on a return")
        assertFalse(Burned.dayChanged(null, "2026-12-08", failedOn = "2026-12-09"), "a clock that went back")
        assertTrue(Burned.dayChanged(burned, "2026-12-10", failedOn = "2026-12-01"), "an answer wins over the failed day")
        assertFalse(Burned.dayChanged(burned, "2026-12-09", failedOn = "2026-12-01"))
    }

    // ---- the state table (design 4) ----

    private val error = LoadState.Error(ApiException(ApiException.Kind.NETWORK))

    @Test
    fun `the phase follows the state table`() {
        val data = LoadState.Data(burned)
        val chart = LoadState.Data(burned.copy(weeks = emptyList()))
        assertEquals(HistoryPhase.LOADING, Burned.phase(LoadState.Loading, null, false, null))
        assertEquals(HistoryPhase.LOADING, Burned.phase(LoadState.Loading, null, false, false))
        assertEquals(HistoryPhase.CHART_LOADING, Burned.phase(LoadState.Loading, null, false, true), "mode known without a Garmin: as today")
        assertEquals(HistoryPhase.FAILED, Burned.phase(error, null, false, null))
        assertEquals(HistoryPhase.FAILED_BUSY, Burned.phase(LoadState.Loading, null, true, null), "Probeer opnieuw is running")
        assertEquals(HistoryPhase.FAILED_BUSY, Burned.phase(LoadState.Loading, null, true, true))
        assertEquals(HistoryPhase.WEEK, Burned.phase(data, null, false, null))
        assertEquals(HistoryPhase.WEEK, Burned.phase(LoadState.Data(burned, refreshing = true), null, false, false), "a re-read stays in WEEK")
        assertEquals(HistoryPhase.CHART, Burned.phase(chart, null, false, null))
        assertEquals(HistoryPhase.CHART, Burned.phase(data, null, false, true), "mode to no Garmin: the chart at once")
    }

    @Test
    fun `a failed re-read after data keeps the week and a mode without a Garmin shows the chart also then`() {
        // The loader keeps the data on a failed read (keepOnError): the phase is the one of the data.
        assertEquals(HistoryPhase.WEEK, Burned.phase(LoadState.Data(burned, refreshing = false), null, true, null))
        assertEquals(HistoryPhase.CHART, Burned.phase(LoadState.Data(burned, refreshing = false), null, false, true))
    }

    @Test
    fun `an answer known in this visit stays on screen while the store is an error or loading`() {
        // Dagdoel and the profile form reload the same loader without keepOnError: the store goes Error while Gewicht knows an answer (code review 2).
        assertEquals(HistoryPhase.WEEK, Burned.phase(error, burned, false, null), "FAILED is only for nothing known")
        assertEquals(HistoryPhase.WEEK, Burned.phase(LoadState.Loading, burned, false, null))
        assertEquals(HistoryPhase.WEEK, Burned.phase(error, burned, true, null))
        assertEquals(HistoryPhase.CHART, Burned.phase(error, burned, false, true), "mode to no Garmin: the chart, from the kept answer")
        assertEquals(HistoryPhase.CHART, Burned.phase(error, burned.copy(weeks = emptyList()), false, null))
        assertEquals(HistoryPhase.FAILED, Burned.phase(error, null, false, null), "nothing known: the error line")
    }

    @Test
    fun `an old error before the read of this visit has started is the skeleton and not the error line`() {
        assertEquals(HistoryPhase.LOADING, Burned.phase(error, null, false, null, readStarted = false))
        assertEquals(HistoryPhase.CHART_LOADING, Burned.phase(error, null, false, true, readStarted = false))
        assertEquals(HistoryPhase.FAILED, Burned.phase(error, null, false, null, readStarted = true), "its own failed read")
        assertEquals(HistoryPhase.LOADING, Burned.phase(LoadState.Loading, null, false, null, readStarted = true), "first read of a visit: no busy verb")
    }

    @Test
    fun `the read that opening the page started sets the week again unless this visit moved it`() {
        val monday = burned.copy(days = burned.days.dropLast(2))
        // Monday evening's answer was kept; Tuesday's lands: the default week moves from last week to the running week.
        val kept = BurnedState().landed(monday)
        assertEquals("2026-11-30", kept.week)
        assertEquals("2026-12-07", kept.opened(burned, monday, touched = false, focusInside = false).week)
        assertEquals("2026-11-30", kept.opened(burned, monday, touched = true, focusInside = false).week, "a tap on a week button or a day")
        assertEquals("2026-11-30", kept.opened(burned, monday, touched = false, focusInside = true).week, "keyboard focus inside the section")
        assertEquals("2026-11-16", BurnedState("2026-11-16").opened(monday, monday, touched = false, focusInside = false).week, "the same instance: the read failed and the week stays")
        assertEquals("2026-12-07", BurnedState("2026-11-16").opened(burned, monday, touched = false, focusInside = false).week, "a new instance: it landed")
        assertEquals(setOf("2026-12-01"), BurnedState("2026-11-30", setOf("2026-12-01")).opened(burned, monday, false, false).open, "open days are not touched")
        assertEquals("2026-12-07", BurnedState().opened(burned, null, false, false).week, "nothing kept: the first answer sets it")
    }

    @Test
    fun `the week is set once when the first answer lands and a later answer does not move it`() {
        val first = BurnedState().landed(burned)
        assertEquals("2026-12-07", first.week)
        // Tomorrow the answer ends on a Thursday: its default week is the same here, but an answer that ends on a Monday opens last week.
        val monday = burned.copy(days = burned.days.dropLast(2))
        assertEquals("2026-11-30", BurnedState().landed(monday).week)
        assertEquals("2026-12-07", first.landed(monday).week, "set once")
        assertEquals(BurnedState(), BurnedState().landed(TargetHistory()), "nothing to set a week from")
    }

    @Test
    fun `days open independently and a tap on an open day closes only it`() {
        val s = BurnedState("2026-12-07").toggle("2026-12-07").toggle("2026-12-08")
        assertEquals(setOf("2026-12-07", "2026-12-08"), s.open)
        assertEquals(setOf("2026-12-08"), s.toggle("2026-12-07").open)
    }

    @Test
    fun `the week buttons close every day`() {
        val s = BurnedState("2026-12-07", setOf("2026-12-07", "2026-12-08")).go("2026-11-30")
        assertEquals(BurnedState("2026-11-30", emptySet()), s)
    }

    @Test
    fun `a day that lost its burned value closes and stays closed when the value comes back`() {
        val open = BurnedState("2026-12-07", setOf("2026-12-07", "2026-12-08"))
        val lost = burned.copy(days = burned.days.map { if (it.date == "2026-12-07") it.copy(burnedKcal = null, balanceKcal = null) else it })
        val pruned = open.pruned(lost)
        assertEquals(setOf("2026-12-08"), pruned.open)
        assertEquals(setOf("2026-12-08"), pruned.pruned(burned).open, "it does not open again when the value is back")
        assertEquals(open, open.pruned(burned), "nothing lost: nothing changes")
    }

    @Test
    fun `a mode without a Garmin clears the week and the open days`() {
        assertEquals(BurnedState(), BurnedState("2026-11-30", setOf("2026-12-01")).cleared())
    }
}
