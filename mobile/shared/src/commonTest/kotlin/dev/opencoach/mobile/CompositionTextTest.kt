package dev.opencoach.mobile

import dev.opencoach.mobile.api.ApiJson
import dev.opencoach.mobile.api.CompositionCourse
import dev.opencoach.mobile.api.CompositionVerdict
import dev.opencoach.mobile.api.WeightDirection
import dev.opencoach.mobile.api.WeightResponse
import dev.opencoach.mobile.i18n.Lang
import dev.opencoach.mobile.i18n.composition
import dev.opencoach.mobile.text.CompositionText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** ADR 0036 section 9 on the contract fixtures: the same expected strings as the web's composition test, string for string. */
class CompositionTextTest {
    private val nb = Char(0xA0)
    private fun decode(json: String): WeightResponse = ApiJson.decodeFromString(WeightResponse.serializer(), json)
    private val mixed get() = decode(Fixtures.adr36WeightCompositionGainMixed)
    private val lean get() = decode(Fixtures.adr36WeightCompositionGainLean)
    private val steadyUp get() = decode(Fixtures.adr36WeightCompositionSteadyFatUp)
    private val unclear get() = decode(Fixtures.adr36WeightCompositionUnclear)
    private val none get() = decode(Fixtures.adr36WeightCompositionNone)

    private val note = "Je weegschaal schat spieren via het vocht in je lichaam. Na krachttraining of veel koolhydraten telt extra vocht even als spier mee. " +
        "Daarom kijken we naar de laatste 4 weken, niet naar één weegmoment."

    @Test
    fun `gain mixed with LOSE reads every line and the spoken text`() {
        val v = assertNotNull(CompositionText.view(mixed, WeightDirection.LOSE, Lang.NL))
        assertEquals("Vet en spieren", v.head)
        assertEquals("Wat je aankomt, is deels vet en deels spieren en vocht. Dat past niet bij afvallen.", v.sentence)
        assertEquals("Vet 24,7${nb}kg (25,6%)${nb}· stijgt 0,2${nb}kg per week", v.fat)
        assertEquals("Spieren 38,4${nb}kg${nb}· stijgt 0,1${nb}kg per week", v.muscle)
        assertEquals(note, v.foot)
        assertEquals(
            "Wat je aankomt, is deels vet en deels spieren en vocht. Dat past niet bij afvallen. " +
                "Vet 24,7${nb}kg (25,6%), stijgt 0,2${nb}kg per week. Spieren 38,4${nb}kg, stijgt 0,1${nb}kg per week. Vet +0,5${nb}kg sinds 12 november. Spieren +0,4${nb}kg sinds 12 november.",
            v.spoken,
        )
    }

    /** #183 (ADR 0036 D10): the steady sentence does not speak of water that nobody measured; with a measurement it does. */
    @Test
    fun `a steady week without a water measurement leaves the water out of its sentence`() {
        val dry = decode(Fixtures.adr37WeightChartsNoWater)
        val v = assertNotNull(CompositionText.view(dry, null, Lang.NL))
        assertEquals("Vet en spieren blijven gelijk.", v.sentence)
        assertTrue(v.spoken.startsWith("Vet en spieren blijven gelijk. "), v.spoken)
        assertEquals("Fat and muscle are holding steady.", CompositionText.view(dry, null, Lang.EN)?.sentence)
        val wet = dry.copy(composition = dry.composition?.copy(waterPct = 55.1))
        assertEquals("Vet, spieren en vocht blijven gelijk.", CompositionText.view(wet, null, Lang.NL)?.sentence)
    }

    @Test
    fun `gain lean with GAIN fits and a zero change is steady`() {
        val v = assertNotNull(CompositionText.view(lean, WeightDirection.GAIN, Lang.NL))
        assertEquals("Wat je aankomt, is vooral spieren en vocht. Dat past bij aankomen.", v.sentence)
        assertEquals("Vet 12,1${nb}kg (16,5%)${nb}· blijft gelijk", v.fat)
        assertEquals("Spieren 33,5${nb}kg${nb}· stijgt 0,2${nb}kg per week", v.muscle)
        assertEquals(
            "Wat je aankomt, is vooral spieren en vocht. Dat past bij aankomen. Vet 12,1${nb}kg (16,5%), blijft gelijk. Spieren 33,5${nb}kg, stijgt 0,2${nb}kg per week. Vet even hoog als op 12 november. Spieren +0,5${nb}kg sinds 12 november.",
            v.spoken,
        )
    }

    @Test
    fun `steady weight with fat up and HOLD partly fits and a falling change says down`() {
        val v = assertNotNull(CompositionText.view(steadyUp, WeightDirection.HOLD, Lang.NL))
        assertEquals("Je gewicht blijft gelijk, maar vet stijgt en spieren en vocht dalen. Dat past deels bij gewicht houden.", v.sentence)
        assertEquals("Vet 18,7${nb}kg (23,3%)${nb}· stijgt 0,2${nb}kg per week", v.fat)
        assertEquals("Spieren 34,6${nb}kg${nb}· daalt 0,1${nb}kg per week", v.muscle)
        assertTrue(v.spoken.contains("Spieren 34,6${nb}kg, daalt 0,1${nb}kg per week. Vet "), v.spoken)
    }

    @Test
    fun `unclear shows the values only and no course`() {
        val v = assertNotNull(CompositionText.view(unclear, WeightDirection.LOSE, Lang.NL))
        assertEquals("Nog niet te zien hoe vet en spieren veranderen.", v.sentence)
        assertEquals("Vet 24,4${nb}kg (27,5%)", v.fat)
        assertEquals("Spieren 35,1${nb}kg", v.muscle)
        assertEquals("Nog niet te zien hoe vet en spieren veranderen. Vet 24,4${nb}kg (27,5%). Spieren 35,1${nb}kg. Vet +0,1${nb}kg sinds 25 november. Spieren even hoog als op 25 november.", v.spoken)
    }

    @Test
    fun `an unknown direction drops the course sentence`() {
        for (d in listOf(null, WeightDirection.UNKNOWN)) {
            val v = assertNotNull(CompositionText.view(mixed, d, Lang.NL))
            assertEquals("Wat je aankomt, is deels vet en deels spieren en vocht.", v.sentence)
        }
    }

    @Test
    fun `a water reading adds its own line and ends the spoken text`() {
        val dense = decode(Fixtures.adr37WeightChartsDense)
        val v = assertNotNull(CompositionText.view(dense, WeightDirection.LOSE, Lang.NL))
        assertEquals("Vocht 56,8%", v.water)
        assertTrue(v.spoken.contains("Spieren 34,8${nb}kg, blijft gelijk. Vocht 56,8%. Vet "), v.spoken)
        assertEquals("Water 56.8%", CompositionText.view(dense, WeightDirection.LOSE, Lang.EN)?.water)
        // The sparse owner: UNCLEAR, water kept in the spoken text without a change part.
        val sparse = assertNotNull(CompositionText.view(decode(Fixtures.adr37WeightChartsOwnerSparse), WeightDirection.LOSE, Lang.NL))
        assertTrue(sparse.spoken.startsWith("Nog niet te zien hoe vet en spieren veranderen. Vet 24,7${nb}kg (25,6%). Spieren 38,5${nb}kg. Vocht 52,5%."), sparse.spoken)
    }

    /** ADR 0038 E9 / section 5: per drawn chart ` {title} {change}.` with the LONG day, the minus sign U+2212, NBSP before kg. */
    @Test
    fun `the spoken text ends with the chart changes with long dates`() {
        val minus = Char(0x2212)
        val sparse = assertNotNull(CompositionText.view(decode(Fixtures.adr37WeightChartsOwnerSparse), WeightDirection.LOSE, Lang.NL))
        assertTrue(
            sparse.spoken.endsWith(" Vet +1,1${nb}kg sinds 14 september. Spieren +0,3${nb}kg sinds 14 september. Vocht ${minus}0,5 procentpunt sinds 14 september."),
            sparse.spoken,
        )
        val dense = assertNotNull(CompositionText.view(decode(Fixtures.adr37WeightChartsDense), WeightDirection.LOSE, Lang.NL))
        assertTrue(
            dense.spoken.endsWith(" Vet ${minus}2,5${nb}kg sinds 9 september. Spieren ${minus}0,3${nb}kg sinds 9 september. Vocht +1,3 procentpunt sinds 9 september."),
            dense.spoken,
        )
        val noWater = assertNotNull(CompositionText.view(decode(Fixtures.adr37WeightChartsNoWater), WeightDirection.HOLD, Lang.NL))
        assertTrue(noWater.spoken.endsWith(" Vet even hoog als op 20 oktober. Spieren even hoog als op 20 oktober."), noWater.spoken)
        // The visible lines carry no chart change; a block without charts speaks none.
        assertTrue("sinds" !in sparse.fat + sparse.muscle)
        val oneDay = assertNotNull(CompositionText.view(decode(Fixtures.adr37WeightChartsOneDay), WeightDirection.LOSE, Lang.NL))
        assertTrue("sinds" !in oneDay.spoken && "even hoog" !in oneDay.spoken, oneDay.spoken)
    }

    @Test
    fun `no water reading has no water line and no spoken water`() {
        val v = assertNotNull(CompositionText.view(decode(Fixtures.adr37WeightChartsNoWater), WeightDirection.HOLD, Lang.NL))
        assertNull(v.water)
        assertTrue("Vocht" !in v.spoken, v.spoken)
        assertNull(CompositionText.view(mixed, WeightDirection.LOSE, Lang.NL)?.water)
    }

    @Test
    fun `no composition gives no view`() {
        assertNull(CompositionText.view(none, WeightDirection.LOSE, Lang.NL))
    }

    @Test
    fun `an unknown verdict code gives no view`() {
        val json = Fixtures.adr36WeightCompositionGainMixed.replace("GAIN_MIXED", "SOMETHING_NEW")
        assertEquals(CompositionVerdict.UNKNOWN, decode(json).composition?.verdict)
        assertNull(CompositionText.view(decode(json), WeightDirection.LOSE, Lang.NL))
    }

    @Test
    fun `an unknown course code gives no view`() {
        val w = decode(Fixtures.adr36WeightCompositionGainMixed.replace("DIFFERS", "SOMETHING_NEW"))
        assertEquals(CompositionCourse.UNKNOWN, w.composition?.course)
        for (d in listOf(WeightDirection.LOSE, null)) assertNull(CompositionText.view(w, d, Lang.NL))
    }

    @Test
    fun `the foot starts with the measured date when the composition day is older than the latest weigh-in`() {
        val older = decode(Fixtures.adr36WeightCompositionGainMixed.replaceFirst("\"latestDate\" : \"2026-12-06\"", "\"latestDate\" : \"2026-12-08\""))
        val v = assertNotNull(CompositionText.view(older, WeightDirection.LOSE, Lang.NL))
        assertEquals("Vet en spieren gemeten 6 dec. $note", v.foot)
        // The measured date is not spoken.
        assertTrue("gemeten" !in v.spoken)
    }

    @Test
    fun `the change part rounds one decimal half up and a small change is steady`() {
        assertEquals("stijgt 0,2${nb}kg per week", CompositionText.change(0.15, Lang.NL))
        assertEquals("daalt 0,2${nb}kg per week", CompositionText.change(-0.15, Lang.NL))
        assertEquals("stijgt 0,1${nb}kg per week", CompositionText.change(0.1, Lang.NL))
        assertEquals("blijft gelijk", CompositionText.change(0.09, Lang.NL))
        assertEquals("blijft gelijk", CompositionText.change(-0.09, Lang.NL))
        assertNull(CompositionText.change(null, Lang.NL))
    }

    @Test
    fun `English reads the same fixture with its own words and a decimal point`() {
        val v = assertNotNull(CompositionText.view(mixed, WeightDirection.LOSE, Lang.EN))
        assertEquals("Fat and muscle", v.head)
        assertEquals("What you're gaining is partly fat, partly muscle and water. That doesn't fit losing weight.", v.sentence)
        assertEquals("Fat 24.7${nb}kg (25.6%)${nb}· up 0.2${nb}kg per week", v.fat)
        assertEquals("Muscle 38.4${nb}kg${nb}· up 0.1${nb}kg per week", v.muscle)
        assertEquals(Lang.EN.composition["composition.note"], v.foot)
    }
}
