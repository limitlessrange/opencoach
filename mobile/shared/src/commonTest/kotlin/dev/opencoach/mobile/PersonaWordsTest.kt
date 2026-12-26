package dev.opencoach.mobile

import dev.opencoach.mobile.i18n.Lang
import dev.opencoach.mobile.i18n.food
import dev.opencoach.mobile.i18n.plan
import dev.opencoach.mobile.i18n.settingsWords
import dev.opencoach.mobile.i18n.v4
import dev.opencoach.mobile.i18n.week
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** The words the persona user test (2026-12-02) fixed: UX1 privacy, UX2 notes hint and medical line, UX4 weight source, UX8 plain words. */
class PersonaWordsTest {
    private val langs = listOf(Lang.NL, Lang.EN)

    @Test
    fun `the privacy line no longer claims an own network and names the language model and Open Food Facts`() {
        langs.forEach { l ->
            val p = l.settingsWords.privacy
            assertFalse(p.contains("eigen netwerk") || p.contains("own network"), p)
            assertTrue(p.contains("Open Food Facts"), p)
        }
        assertTrue(Lang.NL.settingsWords.privacy.startsWith("Je gegevens staan op de server waar deze app draait, niet bij een bedrijf."))
        assertTrue(Lang.EN.settingsWords.privacy.contains("to the language model you chose under Coach"))
    }

    @Test
    fun `the consent list names the journal and what you ate and photographs`() {
        langs.forEach { l ->
            val s = l.plan["optin.sends"]
            assertFalse(s.contains("zonder wat je at") || s.contains("not what you ate"), s)
        }
        listOf("je dagboek", "wat je at met de calorieën", "fotografeert").forEach { assertTrue(Lang.NL.plan["optin.sends"].contains(it), it) }
        listOf("your journal", "what you ate with its calories", "photograph").forEach { assertTrue(Lang.EN.plan["optin.sends"].contains(it), it) }
    }

    @Test
    fun `no NL food word says verbruik and no EN food word says expenditure`() {
        val nl = Lang.NL.food.keys.filter { Lang.NL.food[it].contains("verbruik", ignoreCase = true) }
        val en = Lang.EN.food.keys.filter { Lang.EN.food[it].contains("expenditure", ignoreCase = true) }
        assertEquals(emptyList(), nl, "NL food words with verbruik")
        assertEquals(emptyList(), en, "EN food words with expenditure")
    }

    @Test
    fun `the English week words say take it easier and the title stays`() {
        val w = Lang.EN.week
        val joined = listOf(w.early, w.pageTitle, w.door, w.reasonCareful("x"), w.reasonCarefulEarly("x"), w.holdCareful("5 kg")).joinToString()
        assertFalse(joined.contains("atch yourself"), joined)
        assertEquals("Fitter or careful", w.pageTitle)
        assertEquals("Fitter or careful", w.door)
        assertEquals("Take it easier this week (x)", w.reasonCareful("x"))
        assertEquals("See Over time", Lang.EN.v4.inVerloop)
    }

    @Test
    fun `the weight words name Garmin Connect`() {
        assertEquals("Nog geen weegmomenten in Garmin Connect.", Lang.NL.plan["weight.none"])
        assertEquals("No weigh-ins in Garmin Connect yet.", Lang.EN.plan["weight.none"])
        assertTrue(Lang.NL.plan["weight.source"].startsWith("Je gewicht komt uit Garmin Connect."))
        assertTrue(Lang.EN.plan["weight.source"].startsWith("Your weight comes from Garmin Connect."))
        assertTrue(Lang.NL.food["target.learn.weight"].contains("van je weegschaal of zelf ingevuld in Garmin Connect."))
        assertTrue(Lang.EN.food["target.learn.weight"].contains("from your scale or entered in Garmin Connect."))
        // #281: how often is said once, by the grip line right under it.
        assertFalse(Lang.NL.food["target.learn.weight"].contains("per week"))
        assertFalse(Lang.EN.food["target.learn.weight"].contains("a week"))
    }

    @Test
    fun `the notes hint and the medical line have words in both languages`() {
        langs.forEach { l ->
            assertTrue(l.plan["profile.notesHint"].isNotBlank())
            assertTrue(l.food["target.medical"].isNotBlank())
        }
        assertTrue(Lang.NL.food["target.medical"].contains("huisarts"))
        assertTrue(Lang.EN.food["target.medical"].contains("doctor"))
    }
}
