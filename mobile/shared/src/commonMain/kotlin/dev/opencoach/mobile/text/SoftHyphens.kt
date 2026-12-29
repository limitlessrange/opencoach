package dev.opencoach.mobile.text

/**
 * D81 §4 (N4, N18): where a long word may break at an accessibility size. Skia (the text engine on iOS and the JVM) does not hyphenate,
 * so at AX5 a long Dutch compound broke anywhere ("binnengekomen" as "binnengekom|en"). The app's text layer ([TextFit], #77) inserts "-"
 * and a soft hyphen (U+00AD) at display time, only at accessibility sizes, at the ONE chosen curated point of this table per line; the
 * "-" is drawn (v5 ruling, replaces polish-b1.md §8 ruling 1). Nothing stored, no dictionary, ADR table or parity test ever contains
 * U+00AD (the N24 lint), and what VoiceOver reads stays the dictionary string.
 *
 * Data names (food, recipes) split before a listed head: the word has at least 10 letters, ends in the head (at least 4 letters), at
 * least 3 letters stay before it, and the longest head wins ("Eiwit·pannenkoek"). New breaks go into this table, never into a dictionary.
 */
object SoftHyphens {
    /** U+00AD written by its code, never as a raw (invisible) character (N24). */
    val SHY: Char = Char(0xAD)

    /** The split table (polish-b1.md §4): each word with its break points as "·"; inflected forms listed. Matched case-insensitively. */
    private val TABLE: List<String> = listOf(
        "binnen·gekomen", "mee·genomen", "trainings·cijfers", "kracht·training", "kracht·trainingen",
        "trainings·effect", "trainings·belasting", "trainings·dag", "trainings·dagen",
        "kool·hydraten", "kool·hydraten·doel", "onder·grens", "streef·gewicht",
        "dag·gemid·delde", "rust·hartslag", "hartslag·zones", "slaap·behoefte", "milli·seconden",
        "inten·siteits·minuten", "fitness·leeftijd", "energie·voorraad",
        "herstel·signalen", "over·belasting", "voor·zichtig·heid",
        "over·geslagen", "ochtend·sessies", "avond·sessies", "buiten·training", "wissel·diensten",
        "gebrui·kers·naam", "begin·wacht·woord", "wacht·woorden", "sleutel·bestand",
        "synchro·ni·satie", "synchro·ni·seren", "ge·synchro·ni·seerd",
        "meldingen·dienst", "server·confi·guratie", "omge·vings·variabele", "product·gegevens",
        "fysio·therapeut", "diabetes·verpleeg·kundige",
        "lichaams·deel", "lichaams·delen", "schouder·bladen", "achilles·pees", "sport·massage",
        "instel·lingen", "samen·vatting", "geschie·denis", "beschrij·ving", "hoeveel·heden",
        "weeg·momenten", "week·voorstel", "morgen·ochtend", "voor·bereiden", "uit·ge·schakeld",
        "notifi·cations", "physio·therapist", "measure·ments", "milli·seconds", "appoint·ments",
        // Added by the builder (2026-12-02): words the AX5 break test found broken inside at 320 pt (Meldingen, Verloop, Dagdoel).
        "weeg·moment", "begin·scherm", "bij·gehouden", "voor·zichtig", "basket·bal", "pijn·dagen",
        // ADR 0041 design review A1 (M3): the micros footnote "Gezondheidsraad" broke inside its word at AX5.
        "gezond·heids·raad",
        // ADR 0042 design review A1: the NOVA option labels and the explain text broke inside their words at AX5.
        "onbe·werkt", "ultra·bewerkt", "ultra·bewerkte", "keuken·ingre·diënt", "keuken·ingre·diënten",
        // ADR 0022 F38: the new sentence on Dagdoel ("target.learn.complete") broke inside this word at AX5 on 320 pt.
        "op·ge·schreven",
        // #340 (ADR 0034 section 22): "energy.explain.ahead" says "een verwachting" / "an expectation"; broke inside its word at AX5.
        "ver·wach·ting", "expec·tation",
        // #77: every part fits a 303 pt column at AX5 with its "-" (the dictionary-wide measure of p1-app-rulings.md); the test
        // `SoftHyphenFitTest` keeps this table from falling behind the words of the app.
        "aandoe·ning", "aange·geven", "aange·maakt", "abdom·inals", "acclima·tization", "adduc·toren", "admin·istrator", "agenda·links", "agenda·titels", "ant·woorden",
        "appear·ance", "appoint·ment", "associ·ation", "associ·ations", "auto·matisch", "beant·woorden", "beant·woordt", "behandel·advies", "beheer·ders", "bescha·digd",
        "beschik·baar", "be·schrijven", "slaap·score", "slaap·scores", "bij·voorbeeld", "binnen·komen", "binnen·komt", "bloed·suiker", "body·weight", "bood·schappen", "boter·hammen", "boven·benen",
        "buik·spieren", "bèta·blokker", "carbo·hydrates", "classifi·cation", "compar·ison", "compo·sition", "configu·ration", "connec·tions", "contro·leren",
        "conver·sation", "cross·trainer", "dagboek·item", "dag·waarden", "database·rol", "discon·tinuous", "door·gegeven", "energie·gegevens", "environ·ment",
        "every·where", "explan·ation", "foto·grafeert", "gastroc·nemius", "geblok·keerd", "geboorte·jaar", "gecontro·leerd", "gekopi·eerd", "gekop·pelde", "gemar·keerd",
        "gemeen·schap", "gemid·delde", "gereed·heid", "gezond·heid", "gezond·heids·gegevens", "gister·ochtend", "groten·deels", "herha·lingen", "herin·nering",
        "herstel·signaal", "herstel·sleutel", "herstel·zorg", "heup·buiger", "hoeveel·heid", "inge·bouwde", "in·schakelen", "kennis·maken", "klaar·maaltijden",
        "koppe·lingen", "lichaams·log", "maintain·ing", "manage·able", "measure·ment", "mee·gestuurd", "netwerk·fout", "non·recovering", "notifi·cation", "om·gerekend",
        "onder·armen", "onder·benen", "onder·broken", "onder·delen", "onder·houden", "ont·koppelen", "ont·spannen", "onzicht·baar", "on·boarding", "on·onder·broken",
        "op·gebouwd", "op·gehaalde", "op·gehoogd", "op·genomen", "op·geslagen", "over·reaching", "pannen·koek", "perfor·mance", "phos·phorus", "photo·graph",
        "prescrip·tion", "procent·punt", "reserve·model", "richt·waarde", "samen·hang", "samen·hangen", "sand·wiches", "sauna·dagen", "schat·tingen", "scherm·gebruik",
        "schom·me·ling", "schouder·blad", "server·adres", "sport·massage·dagen", "start·com·mando", "stretch·dagen", "stuur·tekens", "sugges·tions", "terug·kijken", "midder·nacht",
        "terug·zetten", "test·melding", "toe·gevoegd", "toe·gevoegde", "toe·stemming", "tussen·door", "uit·schakelen", "unbal·anced", "uninter·rupted", "unpro·cessed",
        "unreach·able", "van·ochtend", "veran·derde", "veran·deren", "verloop·datum", "verplaat·sen", "verschij·nen", "verscho·ven", "versleu·telde", "verwij·deren",
        "ver·brandde", "voor·gekomen", "wacht·woord", "weeg·dagen", "weeg·schaal", "week·oordeel", "wegge·laten", "zoek·woorden", "zondag·avond",
        "rotator·cuff", "knie·holte", "voet·zool", "boven·rug", "onder·rug",
        // #337: the explain sentence of a card that is not clear ("... toeval onwaarschijnlijk is") broke inside the word at AX5.
        "on·waar·schijn·lijk",
        // ADR 0046 (#41): routes.note, "De kaart van je buitentrainingen", is too wide whole at AX5.
        "buiten·trainingen",
        // Found by `SoftHyphenFitTest` when it was written (weight 750 and the example domain's placeholders).
        // OwnDataDict and RetentionDict (#45 #46, design review): found broken inside at AX5.
        "trainings·bestanden", "vergelij·kingen", "compar·isons", "down·loaden", "down·loading", "ge·sprekken",
        "weg·gehaald", "expen·diture", "jouw·domein", "place·holder", "una·vailable", "unsup·ported", "your·domain",
        // The second step at login (#47).
        "herstel·code", "herstel·codes", "aange·komen", "some·where",
        // #327 review (M4): a bold name at 320 pt and AX5 ("Kracht bovenlichaam", "Linker bovenste kuit", "Belasting, 7 dagen opgeteld", "Zwaarder dan je advies")
        // was made smaller than the plain text under it for want of a point.
        "boven·lichaam", "onder·lichaam", "boven·ste", "belas·ting", "zwaar·der",
        // Found by `SoftHyphenFitTest` at 320 pt (bold, 640): names a few points too wide whole.
        "mag·nesium", "oefe·ningen", "wijzi·gingen", "fysio·dagen", "quadri·ceps", "table·spoon", "table·spoons",
        // #323, last round: the three sentences of "Zo lees je een kaart" stood in three sizes at 320 pt for want of a point.
        "verge·leken",
        // #323, the pages first photographed at the largest size: an evening in the coach's own words ("Woensdaga-vond"), and the names on an exercise page.
        "maandag·avond", "dinsdag·avond", "woensdag·avond", "donder·dag·avond", "vrijdag·avond", "zater·dag·avond",
        "boven·been", "onder·been", "binnen·kant", "buiten·kant", "oefe·ning",
        // ADR 0051 step 2 (week.msg.undo.over, "Terugdraaien kan niet meer.") was 328 pt whole at AX5.
        "terug·draaien",
    )

    /** #87: the sides of a body part are joined to it ("Linkerheupbuiger", `BodyParts`): a point after the prefix, then those of the rest. */
    private val SIDES = listOf("linker", "rechter")

    /** Food heads (polish-b1.md §4, "Ovengebakken" is in the estimate fixture), and "oefening" for the names of exercises ("Wandoefening", #323). */
    private val HEADS: List<String> = listOf(
        "oefening",
        "gebakken", "gegrild", "gekookt", "gestoomd", "soep", "salade", "brood", "broodje", "filet", "pannenkoek", "koek", "yoghurt",
        "kwark", "saus", "schotel", "taart", "melk", "kaas", "worst", "burger", "rijst", "pasta", "wafel", "wafels", "reep", "drank",
    ).sortedByDescending { it.length }

    /** word (lowercase) -> the offsets of its break points. */
    private val POINTS: Map<String, List<Int>> = TABLE.associate { entry ->
        val parts = entry.split('·')
        val offsets = parts.dropLast(1).runningFold(0) { at, p -> at + p.length }.drop(1)
        parts.joinToString("") to offsets
    }

    private val WORD = Regex("""\p{L}+""")

    /** The break points of one word (offsets into it), from the table or the food heads; empty = it keeps whole. */
    fun points(word: String): List<Int> {
        val lower = word.lowercase()
        POINTS[lower]?.let { return it }
        SIDES.firstOrNull { lower.startsWith(it) && lower.length - it.length >= 3 }?.let { side ->
            return listOf(side.length) + points(lower.substring(side.length)).map { it + side.length }
        }
        if (lower.length < 10) return emptyList()
        val head = HEADS.firstOrNull { lower.endsWith(it) && lower.length - it.length >= 3 } ?: return emptyList()
        val at = lower.length - head.length
        // A head that is itself in the table keeps its own points ("eiwit·pannen·koek").
        return listOf(at) + (POINTS[head]?.map { it + at } ?: emptyList())
    }

    /**
     * What must fit one line of [text] at a size (design ruling 2 for "Wat meetelt"): every word of it whole, except a word with break points,
     * of which it is its LONGEST part with the hyphen it is drawn with ("Rust-hartslag" -> "hartslag", "Rust-" is shorter; "Kracht boven-lichaam" ->
     * "Kracht", "lichaam"). A word is kept whole when it has no point.
     */
    fun pieces(text: String): List<String> = text.split(' ').filter { it.isNotEmpty() }.map { chunk ->
        val hit = WORD.find(chunk)
        if (hit == null || hit.range.first != 0) return@map chunk
        val letters = hit.value
        val at = points(letters)
        if (at.isEmpty()) return@map chunk
        // What stands after the letters ("belasting,") belongs to the last part.
        val bounds = listOf(0) + at + chunk.length
        bounds.zipWithNext { a, b -> chunk.substring(a, b) + (if (b < chunk.length) "-" else "") }.maxBy { it.length }
    }

    /** Whether any word of [text] has a curated break point. */
    fun hasPoints(text: String): Boolean = WORD.findAll(text).any { points(it.value).isNotEmpty() }

    /**
     * [text] with a soft hyphen at every curated break point of the words [breaks] accepts (default: all); every other character as
     * it was. The app passes "this word alone is wider than the line": a word that fits on a line of its own moves there whole,
     * because Skia breaks greedily at a soft hyphen and draws no "-" ("Training binnen / gekomen" would read as two words).
     */
    fun insert(text: String, breaks: (String) -> Boolean = { true }): String = CHUNK.replace(text) { chunk ->
        // [breaks] is asked about the whole chunk between spaces ("bijgehouden," with its comma): that is what must fit on a line.
        if (!WORD.findAll(chunk.value).any { points(it.value).isNotEmpty() } || !breaks(chunk.value)) chunk.value
        else WORD.replace(chunk.value) { m ->
            val word = m.value
            val at = points(word)
            if (at.isEmpty()) word
            else buildString {
                var from = 0
                at.forEach { i -> append(word.substring(from, i)); append(SHY); from = i }
                append(word.substring(from))
            }
        }
    }

    private val CHUNK = Regex("""\S+""")

    /** [text] without what the layer added: the drawn hyphen pair ("-" + soft hyphen, never a "-" alone) and any soft hyphen on its own. */
    fun strip(text: String): String = text.replace("-" + SHY, "").replace(SHY.toString(), "")
}
