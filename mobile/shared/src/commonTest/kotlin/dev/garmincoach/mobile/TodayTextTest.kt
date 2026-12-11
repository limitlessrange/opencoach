package dev.garmincoach.mobile

import dev.garmincoach.mobile.api.ApiJson
import dev.garmincoach.mobile.api.FactorKey
import dev.garmincoach.mobile.api.FactorRange
import dev.garmincoach.mobile.api.Home
import dev.garmincoach.mobile.api.RangeStatus
import dev.garmincoach.mobile.i18n.Lang
import dev.garmincoach.mobile.text.BandPlace
import dev.garmincoach.mobile.text.TodayText
import dev.garmincoach.mobile.text.V2Reason
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** Today in design v2 form, on the stub's home. */
class TodayTextTest {
    private val home = ApiJson.decodeFromString<Home>(Fixtures.home)

    @Test
    fun `the call sits on the word scale`() {
        assertEquals(1, TodayText.step(home.call, Lang.NL)) // EASY = Rustige dag, step 2 of 4
    }

    @Test
    fun `reasons lead with the fact in bold and the band in words`() {
        assertEquals(
            listOf(
                V2Reason(null, true, "Linkerknie", " doet pijn (sinds vandaag)"),
                V2Reason(FactorKey.HRV, false, "HRV 41 ms", ", onder normaal (52–75)"),
                V2Reason(null, false, "", "Gereedheid is matig (57)"),
            ),
            TodayText.reasons(home.call, home.ranges, home.date, Lang.NL),
        )
        assertEquals(V2Reason(FactorKey.HRV, false, "HRV 41 ms", ", below usual (52–75)"), TodayText.reasons(home.call, home.ranges, home.date, Lang.EN)[1])
    }

    @Test
    fun `a value just outside the band is a bit outside and a warming band gives no word`() {
        val range = FactorRange(FactorKey.RESTING_HR, RangeStatus.ABOVE, low = 48.0, high = 56.0)
        assertEquals(BandPlace("iets boven normaal", 1), TodayText.place(57.0, range, Lang.NL))
        assertEquals(BandPlace("boven normaal", 1), TodayText.place(62.0, range, Lang.NL))
        assertEquals(BandPlace("binnen normaal", 0), TodayText.place(50.0, range, Lang.NL))
        assertEquals(BandPlace("below usual", -1), TodayText.place(40.0, range, Lang.EN))
        assertNull(TodayText.place(50.0, FactorRange(FactorKey.HRV, RangeStatus.WARMING_UP, nightsNeeded = 3), Lang.NL))
    }

    @Test
    fun `a relaxed moment asks what it was with the heart rate against normal`() {
        val m = home.journal.moments.first()
        assertEquals("Erg ontspannen, 13:10–13:35 (+8 Body Battery). Je hartslag lag 4,6 bpm boven je normaal voor dat tijdstip. Wat was het?", TodayText.momentQuestion(m, Lang.NL))
    }

    @Test
    fun readoutsExplainSaysWhichValuesAreNotInFromGarminYet() {
        assertEquals(
            "Elke lijn is 7 dagen, de stip is vandaag. Het vlak in dezelfde kleur is jouw normaal over 28 dagen." +
                " Rusthartslag ligt vandaag onder die baan. Slaap, HRV en Body Battery van vandaag zijn nog niet binnen van Garmin; " +
                "dat komt bij een volgende synchronisatie.",
            Lang.NL.dict.v2.readoutsExplain(listOf("rusthartslag"), emptyList(), listOf("slaap", "HRV", "Body Battery")),
        )
        assertEquals(
            "Each line is 7 days, the dot is today. The band in the same colour is your usual over 28 days." +
                " Today they are all inside that band. Today's HRV is not in from Garmin yet; it arrives with a later sync.",
            Lang.EN.dict.v2.readoutsExplain(emptyList(), emptyList(), listOf("HRV")),
        )
    }
}
