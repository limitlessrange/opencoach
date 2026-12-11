package dev.garmincoach.mobile

import dev.garmincoach.mobile.calendar.SportWords
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** ADR 0023 section 9: the classification table and its rules, keyword by keyword. */
class SportWordsTest {
    private fun check(sport: String, vararg titles: String) =
        titles.forEach { assertEquals(sport, SportWords.classify(it), "title '$it'") }

    @Test fun `yoga keywords`() = check("YOGA", "Yoga", "yin", "Vinyasa flow", "hatha", "Ashtanga", "Yogales")
    @Test fun `mobility keywords`() = check("MOBILITY", "Pilates", "Pilatesles", "stretch", "Stretching", "mobili", "Mobiliteit")
    @Test fun `run keywords`() = check("RUN", "hardloop", "Hardlopen", "Hardloopgroep", "run", "Running", "parkrun", "Parkrun Zuiderpark")
    @Test fun `strength keywords`() = check("STRENGTH", "kracht", "Krachttraining", "fitness", "Fitnessles", "crossfit", "bootcamp", "sportschool", "Sportschool vanavond", "gym", "Gym", "strength")
    @Test fun `cycling keywords`() = check("CYCLING", "wielren", "Wielrennen", "spinning", "fietstocht", "Fietstocht Texel", "cycling", "mtb", "zwift", "fietsen")
    @Test fun `swim keywords`() = check("SWIM", "zwem", "Zwemles", "Zwemmen", "swim", "swimming")
    @Test fun `walk keywords`() = check("WALK", "wandel", "Wandeling", "walk", "hike", "hiking")
    @Test fun `basketball keywords`() = check("BASKETBALL", "basketbal", "Basketbaltraining", "basket")
    @Test fun `other keywords`() = check(
        "OTHER", "padel", "Tennis", "squash", "voetbal", "hockey", "volleybal", "badminton", "boks", "kickboks", "boulder", "Boulderen", "klimhal",
        "roei", "Roeien", "sport", "Sport", "klimmen", "dansen",
    )

    @Test fun `case and diacritics are folded`() {
        assertEquals("YOGA", SportWords.classify("YOGA"))
        assertEquals("MOBILITY", SportWords.classify("PILATES"))
        // Decomposed (e + combining acute) and precomposed accents both fold.
        assertEquals("OTHER", SportWords.classify("Tennís"))
        assertEquals("OTHER", SportWords.classify("Tennís"))
        assertEquals("SWIM", SportWords.classify("Zwémles"))
    }

    @Test fun `words are split on anything that is not a letter or digit`() {
        assertEquals("RUN", SportWords.classify("Ochtend-run (5k)"))
        assertEquals("STRENGTH", SportWords.classify("Gym/Kracht"))
        assertEquals("STRENGTH", SportWords.classify("met Sem: gym!"))
        assertEquals("RUN", SportWords.classify("2x run"))
    }

    @Test fun `the first row in table order wins`() {
        assertEquals("YOGA", SportWords.classify("Yoga en zwemmen"))
        assertEquals("YOGA", SportWords.classify("zwemmen daarna yoga"))
        assertEquals("MOBILITY", SportWords.classify("Stretch en run"))
        assertEquals("RUN", SportWords.classify("Run of gym"))
        assertEquals("STRENGTH", SportWords.classify("gym en zwem"))
        assertEquals("BASKETBALL", SportWords.classify("Basketbal sport"))
        assertEquals("STRENGTH", SportWords.classify("Sportschool tennis"))
    }

    @Test fun `word only keywords do not match inside longer words`() {
        assertNull(SportWords.classify("Gymnasium ouderavond"), "gym is word-only")
        assertNull(SportWords.classify("Runway review"), "run is word-only")
        assertNull(SportWords.classify("Klimaat overleg"), "klimmen is word-only and klimhal is not klimaat")
        assertNull(SportWords.classify("Sporten met de buren"), "sport is word-only")
        assertNull(SportWords.classify("Yinyang overleg"), "yin is word-only")
        assertNull(SportWords.classify("Walkie talkie test"), "walk is word-only")
        assertNull(SportWords.classify("Basketry workshop"), "basket is word-only")
        assertNull(SportWords.classify("Swimsuit kopen"), "swim is word-only")
        assertNull(SportWords.classify("Hikes en meer"), "hike is word-only")
        assertNull(SportWords.classify("Cyclingshop"), "cycling is word-only")
    }

    @Test fun `prefix keywords match the start of a word only`() {
        assertEquals("STRENGTH", SportWords.classify("krachttraining"))
        assertNull(SportWords.classify("Onderzwem"), "a prefix keyword does not match inside a word")
        assertNull(SportWords.classify("Inkracht"), "not at the start")
    }

    @Test fun `ordinary appointments have no sport`() {
        listOf("Tandarts", "Teamoverleg", "Verjaardag Opa", "Lunch met Sem", "Sprint planning", "Boodschappen").forEach {
            assertNull(SportWords.classify(it), it)
        }
    }

    @Test fun `empty and null have no sport`() {
        assertNull(SportWords.classify(null))
        assertNull(SportWords.classify(""))
        assertNull(SportWords.classify("   "))
        assertNull(SportWords.classify("---"))
    }
}
