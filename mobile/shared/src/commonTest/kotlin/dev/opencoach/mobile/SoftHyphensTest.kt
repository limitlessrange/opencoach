package dev.opencoach.mobile

import dev.opencoach.mobile.text.SoftHyphens
import kotlin.test.Test
import kotlin.test.assertEquals

/** D81 §4: the curated break points and the food heads; the text is otherwise untouched and strips back to itself. */
class SoftHyphensTest {
    private val s = SoftHyphens.SHY

    @Test
    fun `table words split at their curated points whatever their case`() {
        assertEquals("binnen${s}gekomen", SoftHyphens.insert("binnengekomen"))
        assertEquals("Trainings${s}cijfers", SoftHyphens.insert("Trainingscijfers"))
        // The answered check-in card (BL-210, polish-b1.md §4): "Meegenomen" breaks at Mee·genomen, and only there.
        assertEquals("Mee${s}genomen: je voelde je oké", SoftHyphens.insert("Meegenomen: je voelde je oké"))
        // "linkerknie" takes the side-prefix point (#87); "bovenste" has one since the review of #327 ("Linker bovenste kuit" was made smaller than the text under it).
        assertEquals("boven${s}ste linker${s}knie", SoftHyphens.insert("bovenste linkerknie"))
        assertEquals("Boven${s}lichaam en onder${s}lichaam, belas${s}ting, zwaar${s}der", SoftHyphens.insert("Bovenlichaam en onderlichaam, belasting, zwaarder"))
        assertEquals("kool${s}hydraten${s}doel 40 g", SoftHyphens.insert("koolhydratendoel 40 g"))
        assertEquals("7-dag${s}gemid${s}delde", SoftHyphens.insert("7-daggemiddelde"))
        assertEquals("Kracht${s}trainingen en kracht${s}training", SoftHyphens.insert("Krachttrainingen en krachttraining"))
        assertEquals("diabetes${s}verpleeg${s}kundige", SoftHyphens.insert("diabetesverpleegkundige"))
        assertEquals("notifi${s}cations", SoftHyphens.insert("notifications"))
    }

    @Test
    fun `the micros footnote words break at their curated points`() {
        // "referentie-inname" already breaks at its own hyphen; Gezondheidsraad needs the table (it broke inside at AX5).
        assertEquals("Dag${s}waarden: EU-referentie-inname van etiketten, vezels: Gezond${s}heids${s}raad.", SoftHyphens.insert("Dagwaarden: EU-referentie-inname van etiketten, vezels: Gezondheidsraad."))
        assertEquals("Gezond${s}heids${s}raad", SoftHyphens.insert("Gezondheidsraad"))
    }

    @Test
    fun `the NOVA option labels and the explain text break at their curated points`() {
        assertEquals("Onbe${s}werkt", SoftHyphens.insert("Onbewerkt"))
        assertEquals("Ultra${s}bewerkt", SoftHyphens.insert("Ultrabewerkt"))
        assertEquals("Keuken${s}ingre${s}diënt", SoftHyphens.insert("Keukeningrediënt"))
        assertEquals("2 Keuken${s}ingre${s}diënten: olie, boter.", SoftHyphens.insert("2 Keukeningrediënten: olie, boter."))
        assertEquals("ultra${s}bewerkte", SoftHyphens.insert("ultrabewerkte"))
    }

    /** F5 (re-check S4 and "How items 4 and 7 should look"): Slaapscore stood smaller than the names of its list; Beschrijven broke as "Beschrij-/ven" behind its arrow. */
    @Test
    fun `Slaapscore and Beschrijven break at their curated points`() {
        assertEquals("Slaap${s}score", SoftHyphens.insert("Slaapscore"))
        assertEquals("Slaap${s}scores", SoftHyphens.insert("Slaapscores"))
        assertEquals("Be${s}schrijven", SoftHyphens.insert("Beschrijven"))
    }

    @Test
    fun `the complete-day sentence on Dagdoel breaks its long word at the curated point`() {
        assertEquals("minstens de helft hebt op${s}ge${s}schreven van wat", SoftHyphens.insert("minstens de helft hebt opgeschreven van wat"))
    }

    @Test
    fun `food names split before the longest head`() {
        assertEquals("Eiwit${s}pannen${s}koek", SoftHyphens.insert("Eiwitpannenkoek"))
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

    @Test
    fun `the pieces that must fit a line are whole words and for a word with break points its longest part with its hyphen`() {
        // "boven·lichaam": "lichaam" (7) is longer than "boven-" (6); "Kracht" and "aan" have no point here and stay whole.
        assertEquals(listOf("aan", "lichaam"), SoftHyphens.pieces("aan bovenlichaam"))
        // Three parts: "voor-", "zichtig-", "heid": the middle one is the longest.
        assertEquals(listOf("zichtig-"), SoftHyphens.pieces("voorzichtigheid"))
        // Punctuation after a word belongs to its last part: "belas-" and "ting," are the parts of "belasting,".
        assertEquals(listOf("belas-", "ting,").maxBy { it.length }, SoftHyphens.pieces("belasting,").single())
        assertEquals(listOf("7", "dagen"), SoftHyphens.pieces("7 dagen"))
        assertEquals(emptyList(), SoftHyphens.pieces("  "))
    }
}
