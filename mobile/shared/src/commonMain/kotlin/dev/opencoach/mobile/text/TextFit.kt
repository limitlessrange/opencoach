package dev.opencoach.mobile.text

/**
 * #77 + #87 (docs/design/v5/p1-app-rulings.md): at large text a word is never cut without a sign. The pure decision of the app's text
 * layer: which chunks (the text between two spaces, with their comma or their " ›") are wider than their own line, and what to do
 * with each, in four steps:
 *
 * 1. It fits on a line of its own: it moves there whole (nothing to do here).
 * 2. It has break points ([SoftHyphens.points]): it breaks at the LAST point whose first part plus "-" fits, then the same for the rest;
 *    the "-" is drawn ("-" + soft hyphen is inserted at that one point).
 * 3. It has none (free text): this one text gets smaller until its widest chunk fits, no smaller than [floorScale].
 * 4. Still too wide at the floor: at the floor size it breaks with a drawn "-" after a vowel that is followed by one consonant and a vowel,
 *    or between two consonants after a vowel (at least 3 letters on both sides), the last such point that fits; none: the last letter
 *    that fits, still with the "-".
 *
 * An address or a name with "_" ([isLiteral]) takes neither 2 nor 4: it breaks after its own signs without a "-", and step 3 only makes it
 * small enough for its widest part.
 *
 * The caller measures: `widthOf(chunk, scale)` is the width of [chunk] on one line at [scale] times the text's own size.
 */
object TextFit {
    /**
     * Steps 2 to 4 run only for chunks of this many letters or more. The layer runs only at an accessibility size, where a word of four
     * letters can be wider than its line ("normaal" beside a value); a normal screen measures nothing.
     */
    const val MIN_LETTERS = 4

    /**
     * The width of a column of labels beside their values (#323, code review C7): the longest label plus [gap], never under [minimum]. A fixed 86 left
     * "Al bekend" beside its text at 12 pt of room when text is larger than the default, so the column follows the words.
     */
    fun labelColumn(longestLabel: Float, minimum: Float = 86f, gap: Float = 12f): Float = maxOf(minimum, longestLabel + gap)

    /** The text as shown (with "-" + soft hyphen at the chosen points) and the one scale of the whole text (1 = its own size). */
    class Result(val shown: String, val scale: Float, val cuts: List<Cut> = emptyList())

    /** One place where [fit] put something into the text: [sign] stands before the character at [at] of the text before. */
    class Cut(val at: Int, val sign: String)

    /** Lets the engine break and draws nothing: the break places of an address ([literalPoints]). */
    val PLACE: String = Char(0x200B).toString()

    /** The drawn hyphen: the sign and the soft hyphen that lets the engine break right after it. */
    val DRAWN: String = "-" + SoftHyphens.SHY

    private val ZWJ: Char = Char(0x200D)
    private val VS16: Char = Char(0xFE0F)
    private const val NBSP_CODE = 0xA0
    val NBSP: Char = Char(NBSP_CODE)

    /**
     * #327: a day label of a pager ("wo 23 dec · week 52") at accessibility sizes: the line may break after a "·" only, a part never inside
     * (no-break spaces between its words), and the dot stays with the part before it. The spoken label keeps the plain text.
     */
    fun dayLabel(label: String): String =
        label.split(" · ").joinToString("$NBSP· ") { part -> part.replace(' ', NBSP) }

    private val CHUNK = Regex("""[^ \t\r\n]+""")
    private const val VOWELS = "aeiouyàáâäèéêëìíîïòóôöùúûüAEIOUY"

    /**
     * #88: a " ›" or " ↗" is bound to the word before it (no-break space), at every text size, so a line may break before the last
     * word and never between the word and its sign. One character for one, so offsets stay.
     */
    fun glueSigns(text: String): String {
        val at = glueOffsets(text)
        if (at.isEmpty()) return text
        val glued = text.toCharArray()
        at.forEach { glued[it] = NBSP }
        return glued.concatToString()
    }

    /** The offsets of the spaces [glueSigns] turns into no-break spaces (for a styled text, where only characters can be replaced). */
    fun glueOffsets(text: String): List<Int> =
        if (!text.contains('›') && !text.contains('↗')) emptyList()
        else text.indices.filter { i -> text[i] == ' ' && signFollows(text, i) }

    /** The spaces from [i] on (one or two) end in a sign: the run before the sign is glued as a whole. */
    private fun signFollows(text: String, i: Int): Boolean {
        var j = i
        while (j < text.length && text[j] == ' ') j++
        return j < text.length && (text[j] == '›' || text[j] == '↗')
    }

    /** A number range in a text ("52–75", "06:30 – 21:30", "16 – 22 nov"): the whole chunk it stands in, brackets and full stop with it, and its dashes. */
    class NumberRange(val start: Int, val end: Int, val dashes: List<Int>)

    /** The months as the app writes them (`format/Dates.kt`): NL and EN, short and full, the longest first so "november" is not read as "nov". */
    private const val MONTH_NAMES = "januari|februari|january|february|augustus|september|oktober|november|december|october|august|march|maart|april|juni|juli|june|july|sept|jan|feb|mrt|mar|apr|mei|may|jun|jul|aug|sep|okt|oct|nov|dec"

    /** The short months only: what [ranges] binds below the accessibility sizes, as before #323 (the default size must not change). */
    private const val SHORT_MONTH_NAMES = "jan|feb|mrt|mar|apr|mei|may|jun|jul|aug|sep|okt|oct|nov|dec"

    /** A date range keeps its months ("16 – 22" on one line and "nov" on the next read as two things; "30 nov – 6 dec"). */
    private fun month(names: String) = "(?: (?:$names)\\b"
    private val RANGE = Regex("\\S*\\d${month(SHORT_MONTH_NAMES)})? ?– ?\\d\\S*${month(SHORT_MONTH_NAMES)}\\S*)?", RegexOption.IGNORE_CASE)
    private val DASH = Regex("\\d${month(SHORT_MONTH_NAMES)})? ?– ?\\d", RegexOption.IGNORE_CASE)
    private val RANGE_FULL = Regex("\\S*\\d${month(MONTH_NAMES)})? ?– ?\\d\\S*${month(MONTH_NAMES)}\\S*)?", RegexOption.IGNORE_CASE)
    private val DASH_FULL = Regex("\\d${month(MONTH_NAMES)})? ?– ?\\d", RegexOption.IGNORE_CASE)

    /**
     * #283, as #319 on the web: a line may end after an en dash (UAX #14), so "(52–75)" broke into "(52–" and "75)". The number ranges of [text]:
     * the text layer (`components/Text.kt`) keeps each on one line; at an accessibility size only one that fits its line, a wider one breaks as before.
     * The months are the short ones, as ever ("16 – 22 nov", "30 nov – 6 dec"). With [fullMonths] the full months and "sept" count too
     * ("30 november – 6 december"): only for a caller that measures (the accessibility sizes). Below those the layer does not know the line, and a
     * range of 24 characters it kept whole was cut inside "december" (#323); there a day still stays with its month ([numberUnits]).
     */
    fun ranges(text: String, fullMonths: Boolean = false): List<NumberRange> {
        if (!text.contains('–')) return emptyList()
        val range = if (fullMonths) RANGE_FULL else RANGE
        val dash = if (fullMonths) DASH_FULL else DASH
        return range.findAll(text).map { m -> NumberRange(m.range.first, m.range.last + 1, dash.findAll(m.value).map { m.range.first + it.range.first + it.value.indexOf('–') }.toList()) }.toList()
    }

    /** The closed list of units a number stays with (#323), Dutch and English; a word that is none of them ("3 mensen") is not bound. */
    private const val UNITS =
        "min|minuten|minutes|uur|uren|u|kcal|g|kg|mg|ml|km|m|bpm|ms|d|dag|dagen|weken|week|maanden|maand|jaar|keer|stuk|stuks|bekend|voorstellen|training|trainingen|hr|hours?|days?|weeks?|months?|years?|times"
    private val NUMBER_UNIT = Regex("\\d[\\d.,]*(?: (?:$UNITS)\\b| %)")

    /** "belasting 210": not when the number has a unit of its own ("Belasting 7 dagen" is the load of 7 days: it breaks before the 7). */
    private val LOAD_NUMBER = Regex("\\b(?:belasting|load) \\d[\\d.,]*(?![\\d.,]| (?:$UNITS)\\b| %)", RegexOption.IGNORE_CASE)

    /** A day with its month, NL and EN, short and full ("1 mei", "3 december", "13 Nov"). */
    private val DAY_MONTH = Regex("\\b\\d{1,2} (?:$MONTH_NAMES)\\b", RegexOption.IGNORE_CASE)

    /** "zone 4": the number is the zone's name. */
    private val ZONE_NUMBER = Regex("\\bzone \\d\\b", RegexOption.IGNORE_CASE)

    /** "18 → 20 kg": from and to stay together; where that is too wide the line breaks after the arrow, as after a range's dash. */
    private val ARROW_RANGE = Regex("\\d[\\d.,]* → \\d[\\d.,]*(?: (?:$UNITS)\\b)?")

    /** A "·" and the word before it: the line breaks after the dot, never before it. Only a dot with a word before it and a space or the end after it. */
    private val DOT_WITH_WORD = Regex("[^ \\t\\r\\n]+ ·(?= |$)")

    /** 14f (#330): "14 eerdere dagen", "458 van 150", "(je bent 40)", "< 50", "eiwit 1 g": a number and the words that belong to it. */
    private val NUMBER_PHRASES = listOf(
        Regex("\\d[\\d.,]* (?:eerdere|earlier) (?:dagen|days)\\b"),
        Regex("\\d[\\d.,]* (?:van|of) \\d[\\d.,]*(?: (?:$UNITS)\\b)?"),
        Regex("\\b(?:je bent|you are) \\d+\\)?"),
        Regex("[<>≤≥] \\d[\\d.,]*"),
        Regex("\\b(?:eiwit|koolhydraten|vet|protein|carbs|fat) \\d[\\d.,]* g\\b", RegexOption.IGNORE_CASE),
        // A day and its time: "wo 18:30", "basketbal di 19:30".
        Regex("\\b(?:ma|di|wo|do|vr|za|zo|mon|tue|wed|thu|fri|sat|sun) \\d{1,2}:\\d{2}", RegexOption.IGNORE_CASE),
        // ADR 0051 step 1 leftover: "rond 18:00" / "around 18:00". The planning lines keep the plain space at accessibility sizes, so the text
        // layer binds the phrase only where the whole fits its line (a no-break space always broke inside the time at 320 wide, AX5).
        Regex("\\b(?:rond|around) \\d{1,2}:\\d{2}"),
    )

    /** 14f (#330): "7-daggemiddelde": no line ends after the number's hyphen. Its dash is the hyphen, so the text layer puts a word joiner behind it. */
    private val NUMBER_HYPHEN = Regex("\\b\\d+-(?=\\p{L})")

    /**
     * #323: as soon as the text is larger than the default, a number stays with its unit ("90 min", "(28 d)", "2.250 kcal"), a day with its month
     * ("1 mei", "3 december", "13 Nov"), "belasting" with its number ("belasting 210"; not "Belasting 7 dagen", where the number has a unit), and a "·"
     * with the word before it ("Vorige week ·": no line starts with the dot), as a [range][ranges] does: each is a [NumberRange] without dashes, whose
     * spaces the text layer turns into no-break spaces where the whole fits its line. Spoken text and what tests find keep the plain space.
     */
    fun numberUnits(text: String): List<NumberRange> =
        (
            (NUMBER_UNIT.findAll(text) + LOAD_NUMBER.findAll(text) + DAY_MONTH.findAll(text) + ZONE_NUMBER.findAll(text) + DOT_WITH_WORD.findAll(text) +
                NUMBER_PHRASES.asSequence().flatMap { it.findAll(text) })
                .map { NumberRange(it.range.first, it.range.last + 1, emptyList()) } +
                NUMBER_HYPHEN.findAll(text).map { NumberRange(it.range.first, it.range.last + 1, listOf(it.range.last)) } +
                ARROW_RANGE.findAll(text).map { NumberRange(it.range.first, it.range.last + 1, listOf(it.range.first + it.value.indexOf('→'))) }
            ).sortedBy { it.start }.toList()

    /**
     * [ranges] and [numberUnits] for text that is larger than the default but below the accessibility sizes, where nobody measures the line: a day with
     * its month that stands against a range stays free of it. "16 – 22" and "22 september" as one piece of 17 characters was cut inside "september" on a
     * small phone; apart, the line breaks between them, as at the default size.
     */
    fun unmeasured(text: String): List<NumberRange> {
        val found = ranges(text)
        return found + numberUnits(text).filter { u ->
            found.none { it.start < u.end && u.start < it.end } || !DAY_MONTH.matches(text.substring(u.start, u.end))
        }
    }

    /**
     * A [range] too wide for its line breaks only after its dash (S1): the part up to the dash and the part after it, each whole, the space after the
     * dash left free ("16 –" / "22 nov"). A range without a dash is returned as it is.
     */
    fun partsAtDashes(text: String, range: NumberRange): List<NumberRange> {
        if (range.dashes.isEmpty()) return listOf(range)
        val parts = mutableListOf<NumberRange>()
        var from = range.start
        range.dashes.forEach { d ->
            parts += NumberRange(from, d + 1, emptyList())
            from = d + 1
            while (from < range.end && text[from] == ' ') from++
        }
        parts += NumberRange(from, range.end, emptyList())
        return parts.filter { it.end > it.start }
    }

    /**
     * What [ranges] become on a line that is [fits]-wide (B part, the "06:30 – 21:30 · 30 min" fault: the range and the "21:30 ·" overlap, each fitted
     * a line alone, together they did not, and the dot started the next line). Ranges that overlap are one chunk: whole when it fits; else its parts at
     * the dashes, each where it fits (the dot stays with "21:30"); else, with no dash, the pieces that do not overlap and fit, a "·" piece first.
     * A range that stands alone is as before: whole where it fits, else the parts at its dashes.
     */
    fun bind(text: String, ranges: List<NumberRange>, fits: (NumberRange) -> Boolean): List<NumberRange> {
        val sorted = ranges.sortedBy { it.start }
        val clusters = mutableListOf<MutableList<NumberRange>>()
        sorted.forEach { r -> if (clusters.isNotEmpty() && r.start < clusters.last().maxOf { it.end }) clusters.last() += r else clusters += mutableListOf(r) }
        return clusters.flatMap { c ->
            if (c.size == 1) {
                val r = c.single()
                return@flatMap if (fits(r)) listOf(r) else partsAtDashes(text, r).filter { it !== r && fits(it) }
            }
            val union = NumberRange(c.minOf { it.start }, c.maxOf { it.end }, c.flatMap { it.dashes }.distinct().sorted())
            if (fits(union)) return@flatMap listOf(union)
            // 14f (#330): a range that fits a line of its own stays whole; the dot behind it is then left free (and never starts a line, [leadingDotFix]).
            val wholeRanges = c.filter { r -> r.dashes.isNotEmpty() && r.end - r.start > 0 && text.substring(r.start, r.end).contains('–') && fits(r) }
            if (wholeRanges.isNotEmpty()) {
                val taken = wholeRanges.toMutableList()
                c.filter { it.dashes.isEmpty() }.forEach { r -> if (taken.none { it.start < r.end && r.start < it.end } && fits(r)) taken += r }
                return@flatMap taken.sortedBy { it.start }
            }
            if (union.dashes.isNotEmpty()) return@flatMap partsAtDashes(text, union).filter { it !== union && fits(it) }
            val taken = mutableListOf<NumberRange>()
            c.sortedBy { if (text[it.end - 1] == '·') 0 else 1 }.forEach { r -> if (taken.none { it.start < r.end && r.start < it.end } && fits(r)) taken += r }
            taken.sortedBy { it.start }
        }
    }

    /**
     * A "·" must never start a line (system.md 15.2 ruling d: at the end of a line of running text, never at the start). When a word fits its line
     * and "word ·" does not, the dot is not drawn and the line breaks there: [lineStarts] are the offsets at which the drawn layout starts a line
     * (the caller measured them); for each one that is a "·" behind a plain or no-break space, the replacements ONE FOR ONE (so every offset, span and
     * cut holds): the space before it becomes "\n", the dot and the space after it become [JOINER], which draws nothing and takes no width. The
     * spoken text stays the original (the layer's semantics). A word that is cut ("Zuivel-" / "hoeve ·") keeps its dot after its last piece: that dot
     * ends its line and is not a line start, so it is not here.
     */
    fun leadingDotFix(text: String, lineStarts: List<Int>): Map<Int, Char> = buildMap {
        val joiner = JOINER.single()
        lineStarts.forEach { s ->
            if (s < 1 || s >= text.length || text[s] != '·') return@forEach
            val before = text[s - 1]
            if (before != ' ' && before != NBSP) return@forEach
            put(s - 1, '\n')
            put(s, joiner)
            if (s + 1 < text.length && text[s + 1] == ' ') put(s + 1, joiner)
        }
    }

    /** What makes [ranges] whole: a word joiner behind each dash; the spaces in it are replaced one for one ([rangeSpaces]). */
    val JOINER: String = Char(0x2060).toString()

    /** The offsets of the plain spaces in [range]: beside its dash and before its month. */
    fun rangeSpaces(text: String, range: NumberRange): List<Int> = (range.start until range.end).filter { text[it] == ' ' }

    private class Piece(val start: Int, val text: String)

    /**
     * Chunks split after each of their own hyphens ("Garmin-instellingen" breaks after "Garmin-" with the sign drawn): measure the parts.
     * A [DRAWN] pair splits the same way, after its soft hyphen: a text a caller already fitted keeps its hyphen and gets no second one.
     */
    private fun units(text: String): List<Piece> = buildList {
        CHUNK.findAll(text).forEach { m ->
            val s = m.value
            var from = 0
            for (i in s.indices) {
                // Not after a number's hyphen ("7-daggemiddelde", 14f) and not inside a model name ([MODEL_NAME]).
                if (s[i] != '-' || (i > 0 && s[i - 1].isDigit() && s.getOrNull(i + 1)?.isDigit() == false) || MODEL_NAME.containsMatchIn(s)) continue
                val next = if (i + 1 < s.length && s[i + 1] == SoftHyphens.SHY) i + 2 else i + 1
                if (next < s.length) {
                    add(Piece(m.range.first + from, s.substring(from, next)))
                    from = next
                }
            }
            add(Piece(m.range.first + from, s.substring(from)))
        }
    }

    private fun letters(s: String) = s.count { it.isLetter() }

    /** The break points of a unit: those of each of its words ([SoftHyphens.points]) at their place in the unit. */
    private fun unitPoints(u: String): List<Int> = buildList {
        Regex("""\p{L}+""").findAll(u).forEach { m -> SoftHyphens.points(m.value).forEach { add(m.range.first + it) } }
    }

    private val LITERAL_DOT = Regex("""\p{L}\.\p{L}""")
    private val IP = Regex("""\d{1,3}(\.\d{1,3}){3}""")

    /**
     * #77 review: an address, a path, a key or a name with "_" ("https://host.nl", "GARMIN_PERSONAL_API_KEY", "192.168.1.18:8080") is a literal
     * the user may type over: it never gets a drawn "-", it breaks without a sign after one of its own ([literalPoints]). A "/" alone is not
     * enough ("kracht/conditietraining" is two words): it takes "://", or a "." or "_" in the same unit.
     */
    fun isLiteral(unit: String): Boolean =
        unit.any { it == '_' || it == '@' } || unit.contains("://") || (unit.contains('/') && unit.contains('.')) || LITERAL_DOT.containsMatchIn(unit) || IP.containsMatchIn(unit) ||
            MODEL_NAME.containsMatchIn(unit)

    /** A model's name ("gemini-2.5-flash"): a literal whose only break places are its hyphens, with nothing drawn (14f, #330). */
    private val MODEL_NAME = Regex("""\p{L}-\d+\.\d""")

    /** Where a literal may break: after "/", ".", ":", "_" and "@" (p1-app-rulings.md), never inside a "//" or at its end; the last one that fits is the engine's. */
    fun literalPoints(unit: String): List<Int> {
        val signs = if (MODEL_NAME.containsMatchIn(unit)) "-" else "/.:_@"
        return (1 until unit.length).filter { unit[it - 1] in signs && unit[it] !in signs }
    }

    /** Step 2 for one unit at [scale]: the offsets to break at, empty when it fits, null when the points cannot do it. [widthOf] gets the offset in the unit. */
    private fun planPoints(u: String, line: Float, scale: Float, widthOf: (Int, String, Float) -> Float): List<Int>? {
        if (isLiteral(u)) return null
        val pts = unitPoints(u)
        if (pts.isEmpty()) return null
        val cuts = mutableListOf<Int>()
        var start = 0
        while (widthOf(start, u.substring(start), scale) > line) {
            val p = pts.lastOrNull { it > start && widthOf(start, u.substring(start, it) + "-", scale) <= line } ?: return null
            cuts += p
            start = p
        }
        return cuts
    }

    private fun isVowel(c: Char) = VOWELS.indexOf(c) >= 0
    private fun isConsonant(c: Char) = c.isLetter() && !isVowel(c)

    /** Step 4 for one unit at the floor size: the break offsets (always at least one letter before each). */
    private fun planHard(u: String, line: Float, scale: Float, widthOf: (Int, String, Float) -> Float): List<Int> {
        if (isLiteral(u)) return emptyList()
        val cuts = mutableListOf<Int>()
        var start = 0
        while (widthOf(start, u.substring(start), scale) > line && u.length - start > 1) {
            fun whole(i: Int) = !(i in 1 until u.length && (u[i - 1].isHighSurrogate() || u[i].isLowSurrogate() || u[i] == ZWJ || u[i - 1] == ZWJ || u[i] == VS16))
            fun fits(i: Int) = whole(i) && widthOf(start, u.substring(start, i) + "-", scale) <= line
            val shapely = (start + 3..u.length - 3).filter { i ->
                (isVowel(u[i - 1]) && isConsonant(u[i]) && i + 1 < u.length && isVowel(u[i + 1])) ||
                    (i >= 2 && isVowel(u[i - 2]) && isConsonant(u[i - 1]) && isConsonant(u[i]))
            }
            val p = shapely.lastOrNull { fits(it) }
                ?: (u.length - 1 downTo start + 1).firstOrNull { fits(it) }
                ?: (start + 1).let { f -> (f..u.length - 1).firstOrNull { whole(it) } ?: return cuts }
            cuts += p
            start = p
        }
        return cuts
    }

    /**
     * [text] fitted to a line of [line] (the same unit as [widthOf]). [floorScale] is the smallest scale step 3 may use (the role's own
     * AX3 size over its size now; 1 = never smaller). [pointsOnly] runs step 2 only (the caller's own text layer does the rest).
     */
    fun fit(text: String, line: Float, floorScale: Float, pointsOnly: Boolean = false, widthOf: (String, Float) -> Float): Result =
        fitAt(text, line, floorScale, pointsOnly) { _, chunk, scale -> widthOf(chunk, scale) }

    /**
     * [fit] where [widthOf] also gets the offset of the chunk in [text] (a chunk's trailing "-" is measured too): a styled text measures
     * the chunk with its own spans (#77 review: a bold word is wider than the same word at the regular weight).
     */
    fun fitAt(text: String, line: Float, floorScale: Float, pointsOnly: Boolean = false, widthOf: (Int, String, Float) -> Float): Result {
        fun at(u: Piece): (Int, String, Float) -> Float = { rel, chunk, scale -> widthOf(u.start + rel, chunk, scale) }
        val wide = units(text).filter { qualifies(it.text) && at(it)(0, it.text, 1f) > line }
        if (wide.isEmpty()) return Result(text, 1f)
        val noPoints = if (pointsOnly) emptyList() else wide.filter { planPoints(it.text, line, 1f, at(it)) == null }
        var scale = 1f
        if (noPoints.isNotEmpty()) {
            // What has to fit on a line: the unit, or the widest part of an address, which has break places of its own. An address that breaks
            // well does not make its whole text smaller (#171: "Kan 192.168.1.18:8080 niet bereiken." stood smaller than the text under it).
            fun need(u: Piece, scale: Float): Float {
                if (!isLiteral(u.text)) return at(u)(0, u.text, scale)
                val ends = listOf(0) + literalPoints(u.text) + u.text.length
                return ends.zipWithNext().maxOf { (from, to) -> at(u)(from, u.text.substring(from, to), scale) }
            }
            scale = maxOf(floorScale, line / noPoints.maxOf { need(it, 1f) }).coerceAtMost(1f)
            var guard = 0
            while (guard++ < 6 && scale > floorScale && noPoints.any { need(it, scale) > line }) scale = maxOf(floorScale, scale * 0.98f)
        }
        val cuts = mutableListOf<Cut>()
        wide.forEach { u ->
            if (at(u)(0, u.text, scale) <= line) return@forEach
            if (isLiteral(u.text)) {
                if (!pointsOnly) literalPoints(u.text).forEach { cuts += Cut(u.start + it, PLACE) }
                return@forEach
            }
            val plan = planPoints(u.text, line, scale, at(u))
            val rel = plan ?: if (pointsOnly) emptyList() else planHard(u.text, line, scale, at(u))
            rel.forEach { cuts += Cut(u.start + it, DRAWN) }
        }
        if (cuts.isEmpty()) return Result(text, scale)
        val sorted = cuts.distinctBy { it.at }.sortedBy { it.at }
        val out = StringBuilder()
        var from = 0
        sorted.forEach { c -> out.append(text, from, c.at); out.append(c.sign); from = c.at }
        out.append(text, from, text.length)
        return Result(out.toString(), scale, sorted)
    }

    /** Whether [fit] could do anything for [text]: some chunk of [MIN_LETTERS] letters or more. */
    fun mayNeedFit(text: String): Boolean = CHUNK.findAll(text).any { qualifies(it.value) }

    /** A chunk [fit] may touch: [MIN_LETTERS] letters or more, or a word with its glued sign (#88: "Garmin ›" on a line narrower than both). */
    private fun qualifies(chunk: String): Boolean = letters(chunk) >= MIN_LETTERS || IP.containsMatchIn(chunk) || (chunk.length > 2 && chunk[chunk.length - 2] == NBSP && (chunk.last() == '›' || chunk.last() == '↗'))
}
