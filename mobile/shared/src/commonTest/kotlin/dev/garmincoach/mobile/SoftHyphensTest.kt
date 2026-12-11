package dev.garmincoach.mobile

import dev.garmincoach.mobile.text.SoftHyphens
import kotlin.test.Test
import kotlin.test.assertEquals

/** D81 §4: the curated break points and the food heads; the text is otherwise untouched and strips back to itself. */
class SoftHyphensTest {
    private val s = SoftHyphens.SHY

    @Test
    fun `table words split at their curated points whatever their case`() {
        assertEquals("binnen${s}gekomen", SoftHyphens.insert("binnengekomen"))
        assertEquals("Trainings${s}cijfers", SoftHyphens.insert("Trainingscijfers"))
        assertEquals("kool${s}hydraten${s}doel 40 g", SoftHyphens.insert("koolhydratendoel 40 g"))
        assertEquals("7-dag${s}gemiddelde", SoftHyphens.insert("7-daggemiddelde"))
        assertEquals("Kracht${s}trainingen en kracht${s}training", SoftHyphens.insert("Krachttrainingen en krachttraining"))
        assertEquals("diabetes${s}verpleeg${s}kundige", SoftHyphens.insert("diabetesverpleegkundige"))
        assertEquals("notifi${s}cations", SoftHyphens.insert("notifications"))
    }

    @Test
    fun `food names split before the longest head`() {
        assertEquals("Eiwit${s}pannenkoek", SoftHyphens.insert("Eiwitpannenkoek"))
        assertEquals("Oven${s}gebakken kip", SoftHyphens.insert("Ovengebakken kip"))
        assertEquals("Pompoen${s}soep", SoftHyphens.insert("Pompoensoep"))
        assertEquals("Kalkoen${s}filet", SoftHyphens.insert("Kalkoenfilet"))
        // Under 10 letters: whole. A head with fewer than 3 letters before it gives way to a shorter one that leaves enough.
        assertEquals("Tomatsoep", SoftHyphens.insert("Tomatsoep"))
        assertEquals("Pannen${s}koek", SoftHyphens.insert("Pannenkoek"))
    }

    @Test
    fun `other words and the rest of the text stay as they are`() {
        val plain = "Hoe voel je je? 2.250 kcal · nog 12 g eiwit"
        assertEquals(plain, SoftHyphens.insert(plain))
        assertEquals("binnengekomen", SoftHyphens.strip(SoftHyphens.insert("binnengekomen")))
    }
}
