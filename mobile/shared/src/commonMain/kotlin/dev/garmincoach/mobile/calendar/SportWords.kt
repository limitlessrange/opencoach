package dev.garmincoach.mobile.calendar

/**
 * ADR 0023 section 9: the kind of training an event's title names, recognised ON THE PHONE. The title is read in memory, classified and
 * dropped; only the result (a `PlannedKind` name) can ever leave the device. Rules: lowercase, diacritics folded, split into words on
 * anything that is not a letter or digit; the first row of [ROWS] with a matching word wins; a `prefix` keyword matches a word that STARTS
 * with it (Dutch compounds), a `word` keyword a whole word only; no match -> null.
 */
object SportWords {
    private class Row(val sport: String, val prefixes: List<String>, val words: List<String>)

    /** The table of section 9, in its order. */
    private val ROWS = listOf(
        Row("YOGA", listOf("yoga"), listOf("yin", "vinyasa", "hatha", "ashtanga")),
        Row("MOBILITY", listOf("pilates", "stretch", "mobili"), emptyList()),
        Row("RUN", listOf("hardloop", "hardlopen"), listOf("run", "running", "parkrun")),
        Row("STRENGTH", listOf("kracht", "fitness", "crossfit", "bootcamp", "sportschool"), listOf("gym", "strength")),
        Row("CYCLING", listOf("wielren", "spinning", "fietstocht"), listOf("cycling", "mtb", "zwift", "fietsen")),
        Row("SWIM", listOf("zwem"), listOf("swim", "swimming")),
        Row("WALK", listOf("wandel"), listOf("walk", "hike", "hiking")),
        Row("BASKETBALL", listOf("basketbal"), listOf("basket")),
        Row(
            "OTHER",
            listOf("padel", "tennis", "squash", "voetbal", "hockey", "volleybal", "badminton", "boks", "kickboks", "boulder", "klimhal", "roei"),
            listOf("sport", "klimmen", "dansen"),
        ),
    )

    /** The `PlannedKind` name the [title] names, or null. */
    fun classify(title: String?): String? {
        if (title.isNullOrBlank()) return null
        val words = words(title)
        if (words.isEmpty()) return null
        return ROWS.firstOrNull { row ->
            words.any { w -> w in row.words || row.prefixes.any { w.startsWith(it) } }
        }?.sport
    }

    private fun words(title: String): List<String> {
        val folded = StringBuilder()
        for (ch in title.lowercase()) {
            if (ch.code in 0x0300..0x036F) continue // a combining mark of a decomposed letter
            folded.append(fold(ch))
        }
        val out = mutableListOf<String>()
        val cur = StringBuilder()
        for (ch in folded) {
            if (ch.isLetterOrDigit()) cur.append(ch) else if (cur.isNotEmpty()) { out += cur.toString(); cur.clear() }
        }
        if (cur.isNotEmpty()) out += cur.toString()
        return out
    }

    private fun fold(ch: Char): Char = when (ch) {
        'à', 'á', 'â', 'ã', 'ä', 'å' -> 'a'
        'ç' -> 'c'
        'è', 'é', 'ê', 'ë' -> 'e'
        'ì', 'í', 'î', 'ï' -> 'i'
        'ñ' -> 'n'
        'ò', 'ó', 'ô', 'õ', 'ö', 'ø' -> 'o'
        'ù', 'ú', 'û', 'ü' -> 'u'
        'ý', 'ÿ' -> 'y'
        else -> ch
    }
}
