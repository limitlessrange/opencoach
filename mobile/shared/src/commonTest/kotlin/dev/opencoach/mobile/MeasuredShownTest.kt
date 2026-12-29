package dev.opencoach.mobile

import dev.opencoach.mobile.api.ApiJson
import dev.opencoach.mobile.api.EnergyPatterns
import dev.opencoach.mobile.i18n.Lang
import dev.opencoach.mobile.i18n.energy
import dev.opencoach.mobile.text.MEASURED_SQUARES
import dev.opencoach.mobile.text.MeasuredShown
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * ADR 0034 section 21.8 and 21.9 (issue #353): "Je horloge en wat jij invulde" as pure functions with content tests. One test per row of the table of states
 * (not there, zero, count, no link, links) and the tolerant reading: what the app does not know is left out, a broken `measured` is no part at all.
 */
class MeasuredShownTest {
    private val nl = Lang.NL
    private fun fixture(json: String) = ApiJson.decodeFromString<EnergyPatterns>(json)
    private fun patterns(measured: String?): EnergyPatterns {
        val tail = if (measured != null) ",\"measured\":$measured" else ""
        return ApiJson.decodeFromString<EnergyPatterns>("{\"state\":\"OK\",\"loggingDays\":10$tail}")
    }
    private fun measured(days: Int, excluded: String = "[]", cards: String = "[]", unclear: String = "[]", needed: Int = 30) =
        patterns("""{"neededDays":$needed,"days":$days,"excluded":$excluded,"cards":$cards,"unclear":$unclear}""")
    private fun card(value: String = "SLEEP", part: String = "MIND", direction: String = "LOWER", low: Int = 31, high: Int = 28) =
        """{"value":"$value","part":"$part","direction":"$direction","lowDays":$low,"highDays":$high}"""
    private fun view(p: EnergyPatterns, lang: Lang = nl) = assertNotNull(MeasuredShown.view(lang, p), "the part is drawn")

    // ---- not there ----

    @Test
    fun `an older server or a null or a learning page draw nothing`() {
        assertNull(MeasuredShown.view(nl, patterns(null)), "absent")
        assertNull(MeasuredShown.view(nl, patterns("null")), "null")
        assertNull(MeasuredShown.view(nl, fixture(Fixtures.adr34EnergyPatternsLearning)))
        assertNull(MeasuredShown.view(nl, fixture(Fixtures.adr35BatteryPatternsOk)))
    }

    @Test
    fun `a measured that is a string or a number or an array or has broken numbers is no part and the rest of the page reads`() {
        for (broken in listOf("\"x\"", "12", "[]", "{}", """{"days":5}""", """{"neededDays":30}""", """{"neededDays":"30","days":5}""", """{"neededDays":30,"days":"5"}""", """{"neededDays":30,"days":5.5}""",
            """{"neededDays":0,"days":5}""", """{"neededDays":30,"days":-1}""")) {
            val p = patterns(broken)
            assertNull(p.measured, broken)
            assertNull(MeasuredShown.view(nl, p), broken)
            assertEquals(10, p.loggingDays, "the page itself still reads: $broken")
        }
    }

    @Test
    fun `cards that are not a list read as no cards and the part stays`() {
        val v = view(measured(40, cards = "\"x\"", unclear = "[\"SLEEP\"]"))
        assertEquals(MeasuredShown.State.NO_LINK, v.state)
        assertEquals("Nog geen duidelijke samenhang: slaap.", v.none)
        val v2 = view(patterns("""{"neededDays":30,"days":40,"cards":{"a":1},"unclear":5,"excluded":"STRESS"}"""))
        assertEquals(MeasuredShown.State.NO_LINK, v2.state)
        assertNull(v2.none, "names that are not a list are no names")
        assertNull(v2.excluded, "an excluded that is not a list excludes nothing")
    }

    // ---- zero and count ----

    @Test
    fun `zero days says the intro and how it begins with no count`() {
        val v = view(fixture(Fixtures.adr34EnergyPatternsOk))
        assertEquals(MeasuredShown.State.ZERO, v.state)
        assertEquals("Je horloge en wat jij invulde", v.title)
        assertEquals("Hier zie je later of je antwoorden samenhangen met je slaap, energie en stress.", v.intro)
        assertEquals("Dit begint als je Lichaam, Gevoel of Hoofd invult en je horloge draagt.", v.zero)
        assertNull(v.countRow, "no \"0 van 30\"")
        assertNull(v.wait)
        assertTrue(v.cards.isEmpty())
        assertNull(v.none); assertNull(v.excluded); assertNull(v.noneLong); assertNull(v.usual)
    }

    @Test
    fun `zero days with medicine says the intro without stress`() {
        val v = view(measured(0, excluded = "[\"STRESS\"]"))
        assertEquals("Hier zie je later of je antwoorden samenhangen met je slaap en energie.", v.intro)
        assertEquals("Dit begint als je Lichaam, Gevoel of Hoofd invult en je horloge draagt.", v.zero)
        assertNull(v.excluded, "zero draws the title, the intro and the zero line only")
    }

    @Test
    fun `the count state has the intro and the row with 30 squares and the wait line`() {
        val v = view(fixture(Fixtures.adr34EnergyPatternsMeasuredCount))
        assertEquals(MeasuredShown.State.COUNT, v.state)
        assertEquals("Hier zie je later of je antwoorden samenhangen met je slaap, energie en stress.", v.intro)
        val row = assertNotNull(v.countRow)
        assertEquals("Dagen met antwoord en meting", row.label)
        assertEquals("12 van 30", row.count)
        assertEquals(12, row.filled)
        assertEquals("Dagen met antwoord en meting: 12 van 30.", row.spoken)
        assertEquals("Vanaf 30 dagen kunnen we vergelijken. Een dag overslaan mag.", v.wait)
        assertNull(v.zero); assertNull(v.none); assertNull(v.usual); assertNull(v.noneLong)
    }

    @Test
    fun `29 days is still counting and 30 days compares`() {
        val at29 = view(measured(29, unclear = "[\"SLEEP\"]"))
        assertEquals(MeasuredShown.State.COUNT, at29.state)
        assertEquals(29, at29.countRow?.filled)
        assertNull(at29.none, "no names before 30 days")
        val at30 = view(measured(30, unclear = "[\"SLEEP\"]"))
        assertEquals(MeasuredShown.State.NO_LINK, at30.state)
        assertNull(at30.countRow)
        assertEquals(MeasuredShown.State.LINKS, view(measured(30, cards = "[${card()}]")).state)
        assertEquals(MeasuredShown.State.COUNT, view(measured(29, cards = "[${card()}]")).state, "cards do not count before the days do")
    }

    @Test
    fun `the squares fill the days up to 30 and never more`() {
        assertEquals(1, MeasuredShown.filledSquares(1))
        assertEquals(MEASURED_SQUARES, MeasuredShown.filledSquares(30))
        assertEquals(MEASURED_SQUARES, MeasuredShown.filledSquares(94))
        assertEquals(0, MeasuredShown.filledSquares(-3))
        assertEquals(30, MEASURED_SQUARES)
    }

    // ---- no link ----

    @Test
    fun `two cards of one value draw only the first`() {
        val v = view(measured(40, cards = "[${card("SLEEP", "MIND", "LOWER", 31, 28)},${card("SLEEP", "BODY", "HIGHER", 5, 6)},${card("WAKE", "BODY")}]"))
        assertEquals(listOf("Slaap", "Energie bij opstaan"), v.cards.map { it.label })
        assertEquals("Na een korte nacht vulde je bij Hoofd meestal lager in.", v.cards[0].sentence)
        assertEquals("Vergeleken: 31 korte en 28 lange nachten.", v.cards[0].count)
    }

    @Test
    fun `no link names the values and says medicine and that it can take months`() {
        val v = view(fixture(Fixtures.adr34EnergyPatternsMeasuredNone))
        assertEquals(MeasuredShown.State.NO_LINK, v.state)
        assertNull(v.intro, "no intro once there are 30 days")
        assertTrue(v.cards.isEmpty())
        assertEquals("Nog geen duidelijke samenhang: slaap, energie bij opstaan en laagste energie.", v.none)
        assertEquals("Stress telt hier niet mee. Je gebruikt een middel dat je hartslag verandert.", v.excluded)
        assertEquals("Dat kan maanden duren, en soms is er geen.", v.noneLong)
        assertNull(v.usual)
    }

    @Test
    fun `no link without medicine has no excluded line and without names no none line but the rest stays`() {
        val v = view(measured(60, unclear = "[\"LOWEST\"]"))
        assertNull(v.excluded)
        assertEquals("Nog geen duidelijke samenhang: laagste energie.", v.none)
        val bare = view(measured(60))
        assertNull(bare.none)
        assertEquals("Dat kan maanden duren, en soms is er geen.", bare.noneLong)
        val bareMedicine = view(measured(60, excluded = "[\"STRESS\"]"))
        assertNull(bareMedicine.none)
        assertNotNull(bareMedicine.excluded)
        assertNotNull(bareMedicine.noneLong)
    }

    // ---- links ----

    @Test
    fun `links draw the cards in the server order then the names then usual`() {
        val v = view(fixture(Fixtures.adr34EnergyPatternsMeasured))
        assertEquals(MeasuredShown.State.LINKS, v.state)
        assertEquals(2, v.cards.size)
        assertEquals("Slaap", v.cards[0].label)
        assertEquals("Na een korte nacht vulde je bij Hoofd meestal lager in.", v.cards[0].sentence)
        assertEquals("Vergeleken: 29 korte en 27 lange nachten.", v.cards[0].count)
        assertEquals("Stress", v.cards[1].label)
        assertEquals("Op dagen dat je horloge veel stress mat, vulde je bij Gevoel meestal lager in.", v.cards[1].sentence)
        assertEquals("Vergeleken: 29 dagen met veel, 38 met weinig.", v.cards[1].count, "STRESS says {high} first")
        assertEquals("Nog geen duidelijke samenhang: energie bij opstaan en laagste energie.", v.none)
        assertNull(v.excluded)
        assertEquals("Weinig of veel, kort of lang: dat is vergeleken met je eigen weken. De dagen ertussenin tellen niet mee.", v.usual)
        assertNull(v.noneLong); assertNull(v.intro); assertNull(v.wait)
    }

    @Test
    fun `a card is one stop that says the label and the sentence and the count`() {
        val c = view(fixture(Fixtures.adr34EnergyPatternsMeasured)).cards[0]
        assertEquals("Slaap. Na een korte nacht vulde je bij Hoofd meestal lager in. Vergeleken: 29 korte en 27 lange nachten.", c.spoken)
    }

    @Test
    fun `HIGHER reads its own sentence and every value has its count line`() {
        val v = view(measured(40, cards = "[${card("WAKE", "BODY", "HIGHER", 10, 12)},${card("LOWEST", "FEELING", "HIGHER", 7, 9)}]"))
        assertEquals("Op dagen met weinig energie bij opstaan vulde je bij Lichaam meestal hoger in.", v.cards[0].sentence)
        assertEquals("Vergeleken: 10 dagen met weinig, 12 met veel.", v.cards[0].count)
        assertEquals("Energie bij opstaan", v.cards[0].label)
        assertEquals("Op dagen dat je energie ver zakte, vulde je bij Gevoel meestal hoger in.", v.cards[1].sentence)
        assertEquals("Vergeleken: 7 dagen ver gezakt, 9 minder ver.", v.cards[1].count)
        assertEquals("Laagste energie van de dag", v.cards[1].label)
    }

    @Test
    fun `medicine with a link says the excluded line between the names and usual`() {
        val v = view(measured(40, excluded = "[\"STRESS\"]", cards = "[${card()}]", unclear = "[\"WAKE\"]"))
        assertEquals(MeasuredShown.State.LINKS, v.state)
        assertEquals("Nog geen duidelijke samenhang: energie bij opstaan.", v.none)
        assertEquals("Stress telt hier niet mee. Je gebruikt een middel dat je hartslag verandert.", v.excluded)
        assertNotNull(v.usual)
    }

    @Test
    fun `no names with a link leaves the none line out`() {
        val v = view(measured(40, cards = "[${card()}]"))
        assertNull(v.none)
        assertNotNull(v.usual)
    }

    // ---- the joined names ----

    @Test
    fun `one and two and three names are joined with en and in English with and and no comma before it`() {
        assertEquals("a", MeasuredShown.joinNames(nl, listOf("a")))
        assertEquals("a en b", MeasuredShown.joinNames(nl, listOf("a", "b")))
        assertEquals("a, b en c", MeasuredShown.joinNames(nl, listOf("a", "b", "c")))
        assertEquals("a and b", MeasuredShown.joinNames(Lang.EN, listOf("a", "b")))
        assertEquals("a, b and c", MeasuredShown.joinNames(Lang.EN, listOf("a", "b", "c")))
        assertEquals("No clear link yet: sleep, energy at waking and lowest energy.", view(fixture(Fixtures.adr34EnergyPatternsMeasuredNone), Lang.EN).none)
        assertEquals("Nog geen duidelijke samenhang: slaap en stress.", view(measured(40, unclear = "[\"SLEEP\",\"STRESS\"]")).none)
        assertEquals("Nog geen duidelijke samenhang: slaap.", view(measured(40, unclear = "[\"SLEEP\"]")).none)
    }

    @Test
    fun `English has the cards and the count with its own words`() {
        val v = view(fixture(Fixtures.adr34EnergyPatternsMeasured), Lang.EN)
        assertEquals("Your watch and what you filled in", v.title)
        assertEquals("After a short night you usually gave Mind a lower score.", v.cards[0].sentence)
        assertEquals("Compared: 29 short and 27 long nights.", v.cards[0].count)
    }

    // ---- what the app does not know ----

    @Test
    fun `a value and a part and a direction the app does not know drop their card and the others stay`() {
        val v = view(measured(40, cards = "[${card("HRV")},${card(part = "SOUL")},${card(direction = "SIDEWAYS")},${card("STRESS", "BODY", "HIGHER")}]"))
        assertEquals(1, v.cards.size)
        assertEquals("Stress", v.cards[0].label)
        val onlyUnknown = view(measured(40, cards = "[${card("HRV")}]", unclear = "[\"SLEEP\"]"))
        assertEquals(MeasuredShown.State.NO_LINK, onlyUnknown.state, "no drawable card is no link")
        assertEquals("Dat kan maanden duren, en soms is er geen.", onlyUnknown.noneLong)
    }

    @Test
    fun `a card with a broken field or a negative group is left out and the rest of the page stays`() {
        val broken = """{"value":"SLEEP","part":"MIND","direction":"LOWER","lowDays":"x","highDays":3}"""
        val missing = """{"value":"SLEEP","part":"MIND","direction":"LOWER","lowDays":3}"""
        val negative = card(low = -1)
        val v = view(measured(40, cards = "[$broken,$missing,$negative,\"x\",null,${card("WAKE")}]"))
        assertEquals(listOf("Energie bij opstaan"), v.cards.map { it.label })
    }

    @Test
    fun `a name the app does not know is left out of the names and nothing breaks`() {
        val v = view(measured(40, unclear = "[\"HRV\",\"SLEEP\",\"RESTING_HR\",\"WAKE\",7,null]"))
        assertEquals("Nog geen duidelijke samenhang: slaap en energie bij opstaan.", v.none)
        val none = view(measured(40, unclear = "[\"HRV\"]"))
        assertNull(none.none, "no names left: the none line goes, the rest stays")
        assertNotNull(none.noneLong)
        assertEquals(MeasuredShown.State.NO_LINK, none.state)
    }

    @Test
    fun `an excluded value other than stress does not switch the stress line on`() {
        val v = view(measured(40, excluded = "[\"SLEEP\",\"HRV\"]", unclear = "[\"SLEEP\"]"))
        assertNull(v.excluded)
        assertEquals("Hier zie je later of je antwoorden samenhangen met je slaap, energie en stress.", view(measured(0, excluded = "[\"SLEEP\"]")).intro)
    }

    // ---- privacy ----

    @Test
    fun `the new classes print nothing of the person`() {
        val p = fixture(Fixtures.adr34EnergyPatternsMeasured)
        assertEquals("EnergyPatterns(redacted)", p.toString())
        assertEquals("EnergyMeasured(redacted)", p.measured.toString())
        assertEquals("EnergyMeasuredCard(redacted)", p.measured?.cards?.first().toString())
        assertEquals("MeasuredShown.View(redacted)", view(p).toString())
        assertEquals("[MeasuredShown.Card(redacted), MeasuredShown.Card(redacted)]", view(p).cards.toString())
        assertEquals("MeasuredShown.CountRow(redacted)", view(fixture(Fixtures.adr34EnergyPatternsMeasuredCount)).countRow.toString())
    }

    @Test
    fun `the measured fixtures decode and survive a round trip`() {
        for (json in listOf(Fixtures.adr34EnergyPatternsMeasured, Fixtures.adr34EnergyPatternsMeasuredCount, Fixtures.adr34EnergyPatternsMeasuredNone, Fixtures.adr34EnergyPatternsOk)) {
            val p = fixture(json)
            assertEquals(p.measured, ApiJson.decodeFromString<EnergyPatterns>(ApiJson.encodeToString(EnergyPatterns.serializer(), p)).measured)
        }
        assertEquals(94, fixture(Fixtures.adr34EnergyPatternsMeasured).measured?.days)
        assertEquals(30, fixture(Fixtures.adr34EnergyPatternsMeasured).measured?.neededDays)
    }

    @Test
    fun `every word the part draws exists in both languages`() {
        val p = fixture(Fixtures.adr34EnergyPatternsMeasured)
        for (lang in listOf(Lang.NL, Lang.EN)) {
            assertTrue(lang.energy.keys.count { it.startsWith("energy.measured.") } == 32, "${lang.name}: 32 rows")
            assertTrue(view(p, lang).cards.all { it.label.isNotBlank() && it.sentence.isNotBlank() && !it.sentence.contains("{") })
        }
    }
}
