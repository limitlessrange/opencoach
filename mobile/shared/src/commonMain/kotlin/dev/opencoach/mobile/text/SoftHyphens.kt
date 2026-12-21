package dev.opencoach.mobile.text

/**
 * D81 §4 (N4, N18): where a long word may break at an accessibility size. Skia (the text engine on iOS and the JVM) does not hyphenate,
 * so at AX5 a long Dutch compound broke anywhere ("binnengekomen" as "binnengekom|en"). The app's text layer inserts soft hyphens
 * (U+00AD) at display time, only at accessibility sizes, at the curated points of this table; Skia then breaks there (it draws no "-":
 * the lead accepted the break without a drawn hyphen for now, polish-b1.md §8 ruling 1). Nothing stored, no dictionary, ADR table or
 * parity test ever contains U+00AD (the N24 lint), and what VoiceOver reads stays the dictionary string.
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
        "dag·gemiddelde", "rust·hartslag", "hartslag·zones", "slaap·behoefte", "milli·seconden",
        "intensiteits·minuten", "fitness·leeftijd", "energie·voorraad",
        "herstel·signalen", "over·belasting", "voorzichtig·heid",
        "over·geslagen", "ochtend·sessies", "avond·sessies", "buiten·training", "wissel·diensten",
        "gebruikers·naam", "begin·wachtwoord", "wacht·woorden", "sleutel·bestand",
        "synchroni·satie", "synchroni·seren", "gesynchroni·seerd",
        "meldingen·dienst", "server·configuratie", "omgevings·variabele", "product·gegevens",
        "fysio·therapeut", "diabetes·verpleeg·kundige",
        "lichaams·deel", "lichaams·delen", "schouder·bladen", "achilles·pees", "sport·massage",
        "instel·lingen", "samen·vatting", "geschie·denis", "beschrij·ving", "hoeveel·heden",
        "weeg·momenten", "week·voorstel", "morgen·ochtend", "voor·bereiden", "uit·geschakeld",
        "notifi·cations", "physio·therapist", "measure·ments", "milli·seconds", "appoint·ments",
        // Added by the builder (2026-12-02): words the AX5 break test found broken inside at 320 pt (Meldingen, Verloop, Dagdoel).
        "weeg·moment", "begin·scherm", "bij·gehouden", "voor·zichtig", "basket·bal", "pijn·dagen",
        // ADR 0041 design review A1 (M3): the micros footnote "Gezondheidsraad" broke inside its word at AX5.
        "gezondheids·raad",
        // ADR 0042 design review A1: the NOVA option labels and the explain text broke inside their words at AX5.
        "onbe·werkt", "ultra·bewerkt", "ultra·bewerkte", "keuken·ingrediënt", "keuken·ingrediënten",
        // ADR 0022 F38: the new sentence on Dagdoel ("target.learn.complete") broke inside this word at AX5 on 320 pt.
        "op·geschreven",
    )

    /** Food heads (polish-b1.md §4, "Ovengebakken" is in the estimate fixture). */
    private val HEADS: List<String> = listOf(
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
        if (lower.length < 10) return emptyList()
        val head = HEADS.firstOrNull { lower.endsWith(it) && lower.length - it.length >= 3 } ?: return emptyList()
        return listOf(lower.length - head.length)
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

    /** [text] without soft hyphens: what was shown, read back as the dictionary string. */
    fun strip(text: String): String = text.replace(SHY.toString(), "")
}
