package dev.opencoach.mobile

import dev.opencoach.mobile.text.SoftHyphens
import dev.opencoach.mobile.text.TextFit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** #77 + #87: the four steps of the text layer's decision, on a fake font where every character is 10 wide at scale 1. */
class TextFitTest {
    private val width = { s: String, scale: Float -> s.length * 10f * scale }
    private val drawn = TextFit.DRAWN
    private val nbsp = Char(0xA0)

    private fun fit(text: String, line: Float, floor: Float = 0.75f, pointsOnly: Boolean = false) = TextFit.fit(text, line, floor, pointsOnly, width)

    @Test
    fun `a word that fits its own line is left whole`() {
        val r = fit("Ovengebakken zalm", 130f)
        assertEquals("Ovengebakken zalm", r.shown)
        assertEquals(1f, r.scale)
    }

    @Test
    fun `step 2 breaks a word with points at the last point that fits with a drawn hyphen`() {
        // "Ovengebakken" is 12 wide (120) on a line of 100: the only point is after "Oven"; "gebakken" (80) fits whole.
        val r = fit("Ovengebakken zalm", 100f)
        assertEquals("Oven${drawn}gebakken zalm", r.shown)
        assertEquals(1f, r.scale)
        assertEquals("Ovengebakken zalm", SoftHyphens.strip(r.shown))
    }

    @Test
    fun `step 2 breaks the rest again when it is still too wide`() {
        // "gesynchroniseerd" (16) on 60: ge·synchro·ni·seerd. The last point whose part + "-" fits is after "synchro" no, "gesynchro-" is 10 wide: 100 > 60.
        val r = fit("gesynchroniseerd", 80f)
        val parts = r.shown.split(drawn)
        assertTrue(parts.size >= 2, "broken at points: ${r.shown}")
        parts.dropLast(1).forEach { assertTrue(width("$it-", 1f) <= 80f, "'$it-' fits") }
        assertTrue(parts.all { width(it, 1f) <= 80f }, "every part fits: $parts")
        assertEquals("gesynchroniseerd", SoftHyphens.strip(r.shown))
    }

    @Test
    fun `step 3 makes the one text smaller when the word has no points and never below its floor`() {
        // 22 letters, no points: 220 wide on a line of 160 -> scale about 0.72, above the floor 0.5, no cut.
        val r = fit("Zoeteaardappelstamppot", 160f, floor = 0.5f)
        assertEquals("Zoeteaardappelstamppot", r.shown)
        assertTrue(r.scale < 1f && r.scale >= 0.5f, "scale ${r.scale}")
        assertTrue(width(r.shown, r.scale) <= 160f, "the word fits at that scale")
    }

    @Test
    fun `step 4 cuts a word at the floor with a drawn hyphen when it is still too wide`() {
        val line = 120f
        val r = fit("Zoeteaardappelstamppot", line, floor = 0.8f)
        assertEquals(0.8f, r.scale)
        val parts = r.shown.split(drawn)
        assertTrue(parts.size >= 2, "cut: ${r.shown}")
        parts.dropLast(1).forEach { assertTrue(width("$it-", r.scale) <= line, "'$it-' fits") }
        assertTrue(parts.all { it.length >= 3 }, "at least 3 letters on each side: $parts")
        assertEquals("Zoeteaardappelstamppot", SoftHyphens.strip(r.shown))
        // After a vowel that is followed by a consonant and a vowel, or between two consonants after a vowel.
        assertTrue(parts.first().let { it.last() in "aeiou" || it.length >= 3 })
    }

    @Test
    fun `step 4 takes the last point that fits and else the last letter that fits`() {
        // No vowel-consonant shape at all: it still gets a "-" at the last letter that fits.
        val r = fit("bcdfghjklmnpqrst", 100f, floor = 1f)
        val parts = r.shown.split(drawn)
        assertTrue(parts.size >= 2)
        assertTrue(width(parts.first() + "-", 1f) <= 100f)
    }

    @Test
    fun `a chunk with its own hyphen is measured by its parts`() {
        // "Garmin-instellingen": "Garmin-" is 70 and "instellingen" is 120: both fit a line of 120, so nothing changes.
        assertEquals("Garmin-instellingen", fit("Garmin-instellingen", 120f).shown)
    }

    @Test
    fun `a text that was already fitted gets no second hyphen`() {
        // "Productgegevens:" (16) on 120: "Product-" and "gegevens:" both fit, so the second pass (a caller fits, then the text layer) has nothing to do.
        val once = fit("Productgegevens: Open", 120f)
        assertEquals("Product${drawn}gegevens: Open", once.shown)
        val twice = fit(once.shown, 120f)
        assertEquals(once.shown, twice.shown)
        assertEquals(1f, twice.scale)
        // A styled text is rebuilt from the offsets of the new cuts only: the hyphen it came with is not one of them.
        assertEquals(emptyList(), twice.cuts)
        val more = fit("${once.shown} ovengebakken", 100f)
        assertEquals("${once.shown} oven${drawn}gebakken", more.shown)
        assertEquals(listOf("${once.shown} oven".length), more.cuts.map { it.at })
    }

    /** #283: the places of an address, drawn as nothing; the engine takes the last one that fits. */
    @Test
    fun `an address that is wider than its line may break after its own signs only`() {
        fun parts(s: String) = fit(s, 60f, floor = 1f).shown.split(TextFit.PLACE)
        assertEquals(listOf("https://", "coach.", "jouwdomein.", "nl:", "8080/", "pad_", "1"), parts("https://coach.jouwdomein.nl:8080/pad_1"))
        assertEquals(listOf("naam@", "voorbeeld.", "nl"), parts("naam@voorbeeld.nl"))
        assertEquals(listOf("192.", "168.", "1.", "18:", "8080"), parts("192.168.1.18:8080"))
        assertEquals(1f, fit("Kan 192.168.1.18:8080 niet bereiken.", 100f, floor = 0.5f).scale, "an address that can break makes nothing smaller")
        assertTrue(fit("app.voorbeelddomein.nl", 60f, floor = 0.1f).scale < 1f, "a part that is too wide itself does")
        assertEquals("app.nl", fit("app.nl", 60f, floor = 1f).shown, "it fits: nothing changes")
        // A number with points is no address: it is left to the engine as before.
        assertEquals("1.234.567", fit("1.234.567", 60f, floor = 1f).shown)
    }

    /** #323: the full months and "sept" bind only for a caller that measures its line; without that a range binds exactly what it did before. */
    @Test
    fun `full month names bind a range only where the line is measured and the short ones at every size`() {
        fun found(s: String, fullMonths: Boolean) = TextFit.ranges(s, fullMonths).map { s.substring(it.start, it.end) }
        // Below the accessibility sizes: only the numbers of a range with a long month, as ever.
        assertEquals(listOf("28 – 30"), found("28 – 30 november", false))
        assertEquals(emptyList(), found("30 november – 6 december", false))
        assertEquals(listOf("14 – 20"), found("14 – 20 Sept", false))
        // The same texts where the line is measured: the month stays in the range.
        assertEquals(listOf("28 – 30 november"), found("28 – 30 november", true))
        assertEquals(listOf("30 november – 6 december"), found("30 november – 6 december", true))
        assertEquals(listOf("14 – 20 Sept"), found("14 – 20 Sept", true))
        // The short months are bound at both sizes (#283): "16 – 22 nov" stays bound at the default size.
        assertEquals(listOf("16 – 22 nov"), found("Week 47, 16 – 22 nov · 3 trainingen", false))
        assertEquals(listOf("16 – 22 nov"), found("Week 47, 16 – 22 nov · 3 trainingen", true))
        assertEquals(listOf("30 nov – 6 dec"), found("Je plan voor 30 nov – 6 dec", false))
    }

    @Test
    fun `where nobody measures the line a full month stays free of the range before it and a day still keeps its month`() {
        fun found(s: String) = TextFit.unmeasured(s).map { s.substring(it.start, it.end) }
        assertEquals(listOf("16 – 22"), found("16 – 22 september"))
        assertEquals(listOf("30 november", "6 december"), found("30 november – 6 december"))
        // The dot keeps its word, a unit its number, and a short month its range.
        assertEquals(listOf("16 – 22", "september ·"), found("16 – 22 september · 7 weken".substringBefore(" 7")))
        assertEquals(listOf("20 – 25", "25 min"), found("20 – 25 min"))
        assertEquals(listOf("16 – 22 nov"), found("16 – 22 nov"))
    }

    @Test
    fun `the number ranges of a text are found with what stands against them`() {
        fun found(s: String) = TextFit.ranges(s).map { r -> s.substring(r.start, r.end) to r.dashes.map { s[it] }.joinToString("") }
        assertEquals(listOf("(52–75)." to "–"), found("Je HRV is lager dan normaal (52–75)."))
        assertEquals(listOf("06:30 – 21:30" to "–"), found("06:30 – 21:30 · 15 min ruimte"))
        assertEquals(listOf("5–6" to "–", "7–8" to "–"), found("meestal 5–6 of 7–8 dagen"))
        assertEquals(emptyList(), found("ma – vr en 5 - 6"))
        // A date keeps its month, and only a month.
        assertEquals(listOf("16 – 22 nov" to "–"), found("Week 47, 16 – 22 nov · 3 trainingen"))
        assertEquals(listOf("16–22 May," to "–"), found("16–22 May, 3 workouts"))
        assertEquals(listOf("5–6" to "–"), found("5–6 meisjes"))
        // A month on both sides: the same range, whole (the web's `wholeRange`).
        assertEquals(listOf("30 nov – 6 dec" to "–"), found("Je plan voor 30 nov – 6 dec"))
        assertEquals(listOf("26 okt – 1 nov" to "–"), found("Week 44 · 26 okt – 1 nov"))
        assertEquals(listOf(2, 6, 8, 10), TextFit.rangeSpaces("30 nov – 6 dec", TextFit.ranges("30 nov – 6 dec").single()))
        assertEquals(listOf("30 Nov – 6 Dec" to "–"), found("Your plan for 30 Nov – 6 Dec"))
        assertEquals(emptyList(), found("ma – vr"))
        assertEquals(emptyList(), found("mei – 5 trainingen"))
        assertEquals(listOf(2, 4, 7), TextFit.rangeSpaces("16 – 22 nov", TextFit.ranges("16 – 22 nov").single()))
        // Two ranges glued by a no-break space are one chunk with two dashes.
        assertEquals(listOf("5–6${TextFit.NBSP}·7–8" to "––"), found("5–6${TextFit.NBSP}·7–8"))
        assertEquals(listOf(5, 7), TextFit.rangeSpaces("06:30 – 21:30", TextFit.ranges("06:30 – 21:30").single()))
        assertEquals(emptyList(), TextFit.rangeSpaces("5–6", TextFit.ranges("5–6").single()))
    }

    /** 14f (#330): each pair of the ruling stays on one line. */
    @Test
    fun `a number stays with the words that belong to it`() {
        // Through [TextFit.bind], on a line wide enough for all: overlapping finds ("458 van 150 g" and "150 g") are one piece.
        fun units(s: String) = TextFit.bind(s, TextFit.numberUnits(s)) { true }.map { s.substring(it.start, it.end) }
        assertEquals(listOf("14 eerdere dagen"), units("Nog 14 eerdere dagen"))
        assertEquals(listOf("458 van 150 g"), units("Koolhydraten: 458 van 150 g"))
        assertEquals(listOf("je bent 40)"), units("Vanaf 45 (je bent 40)"))
        assertEquals(listOf("< 50"), units("Score < 50"))
        assertEquals(listOf("eiwit 1 g"), units("Havermout, eiwit 1 g"))
        assertEquals(listOf("di 19:30"), units("Basketbal di 19:30"))
        assertEquals(listOf("1 training"), units("Nog 1 training"))
        assertEquals(listOf("7-"), units("Je 7-daggemiddelde"))
    }

    /** 14f (#330): a range that fits a line of its own stays whole when the dot behind it no longer fits beside it. */
    @Test
    fun `a time range stays whole where it fits and the dot after it is left free`() {
        val s = "Tijden 06:30 – 21:30 · 30 min"
        val bound = TextFit.bind(s, TextFit.ranges(s) + TextFit.numberUnits(s)) { it.end - it.start <= 14 }.map { s.substring(it.start, it.end) }
        assertEquals(listOf("06:30 – 21:30", "30 min"), bound)
    }

    /** 14f (#330): a model name breaks only at its hyphens, never with a drawn sign, and a number's hyphen never ends a line. */
    @Test
    fun `a model name is a literal and a number hyphen is not a break place`() {
        assertTrue(TextFit.isLiteral("gemini-2.5-flash"))
        assertEquals(listOf(7, 11), TextFit.literalPoints("gemini-2.5-flash"))
        assertTrue(!fit("gemini-2.5-flash", 100f, floor = 1f).shown.contains(drawn))
    }

    @Test
    fun `chunks under four letters are never measured`() {
        var asked = 0
        TextFit.fit("een ik zo of nu 12 km", 5f, 0.75f, false) { s, k -> asked++; s.length * 10f * k }
        assertEquals(0, asked)
    }

    @Test
    fun `a word of four to seven letters that is wider than its line is measured and cut with a sign`() {
        // "normaal" (7) on a line of 50: the engine would cut it without a sign; the layer shrinks it or cuts it with a drawn hyphen.
        val r = fit("Je normaal", 50f, floor = 1f)
        assertTrue(r.shown.contains(drawn), "cut with a drawn hyphen at the floor: ${r.shown}")
        assertEquals("Je normaal", SoftHyphens.strip(r.shown))
    }

    @Test
    fun `fitAt gives the offset of each chunk in the text`() {
        val seen = mutableListOf<Pair<Int, String>>()
        TextFit.fitAt("aaaa bbbbbbbb", 30f, 1f) { at, s, k -> seen += at to s; s.length * 10f * k }
        assertTrue(seen.contains(0 to "aaaa"), "the first chunk at 0: $seen")
        assertTrue(seen.contains(5 to "bbbbbbbb"), "the second chunk at 5: $seen")
    }

    @Test
    fun `an address or a name with an underscore never gets a drawn hyphen`() {
        listOf("https://coach.jouwdomein.nl", "GARMIN_PERSONAL_API_KEY", "naam@voorbeeld.nl", "app.opencoach.nl").forEach { s ->
            val r = fit(s, 60f, floor = 0.5f)
            assertTrue(!r.shown.contains(drawn), "'$s' has no drawn hyphen: ${r.shown}")
        }
    }

    @Test
    fun `two words joined by a slash are not an address and keep their hyphen`() {
        val r = fit("kracht/conditietraining", 120f, floor = 0.8f)
        assertTrue(r.shown.contains(drawn), "cut with a sign: ${r.shown}")
        assertTrue(!TextFit.isLiteral("kracht/conditietraining"))
        assertTrue(TextFit.isLiteral("https://coach.jouwdomein.nl") && TextFit.isLiteral("map/bestand_1") && TextFit.isLiteral("pad/naam.txt"))
    }

    @Test
    fun `a free word is still cut with a sign`() {
        assertTrue(fit("Zoeteaardappelstamppot", 120f, floor = 0.8f).shown.contains(drawn))
    }

    @Test
    fun `no cut falls inside an emoji`() {
        // No vowel-consonant shape: the cut is "the last letter that fits", and with 10 a character that is index 9, between the halves of the first emoji.
        val apple = "\uD83C\uDF4E"
        val word = "bcdfghjk" + apple + apple + apple + "ttt"
        val r = fit(word, 100f, floor = 1f)
        assertTrue(r.shown.contains(drawn), "it was cut: ${r.shown}")
        r.shown.split(drawn).forEach { part -> assertTrue(part.none { it.isHighSurrogate() } || part.none { it.isLowSurrogate() } || part.indexOfFirst { it.isHighSurrogate() } < part.indexOfFirst { it.isLowSurrogate() }, "pairs stay whole: '$part'") }
        r.shown.split(drawn).dropLast(1).forEach { assertTrue(!it.last().isHighSurrogate(), "a part does not end inside the emoji: '$it'") }
        r.shown.split(drawn).drop(1).forEach { assertTrue(!it.first().isLowSurrogate(), "a part does not start inside the emoji: '$it'") }
    }

    @Test
    fun `points only leaves a word without points to the caller`() {
        val r = fit("Zoeteaardappelstamppot", 120f, pointsOnly = true)
        assertEquals("Zoeteaardappelstamppot", r.shown)
        assertEquals(1f, r.scale)
    }

    @Test
    fun `a sign at the end is bound to the word before it`() {
        assertEquals("Instellingen${nbsp}› Energie", TextFit.glueSigns("Instellingen › Energie"))
        assertEquals("Meer${nbsp}↗", TextFit.glueSigns("Meer ↗"))
        // Two spaces (#88): both become no-break spaces, so the sign is not left alone at the start of a line.
        assertEquals("Meer${nbsp}${nbsp}›", TextFit.glueSigns("Meer  ›"))
        assertEquals("zonder teken", TextFit.glueSigns("zonder teken"))
    }

    @Test
    fun `a short word with its sign wider than the line is fitted too`() {
        // "Garmin" is 60 wide (fits 62), "Garmin›" is 80: on a line of 62 the pair is cut, never left to break between the word and its sign.
        val r = fit("Garmin${nbsp}› Sleutel", 62f)
        assertTrue(r.scale < 1f || r.shown.contains(drawn), "the pair was fitted: ${r.shown} at ${r.scale}")
        // A word that fits its line alone is left alone (words of four letters and more are measured, and "Garmin" fits).
        assertEquals(1f, fit("Garmin zet", 62f).scale)
    }

    @Test
    fun `the sign stays with the word before it when a long word breaks`() {
        // "Instellingen ›" glued is 14 wide (140) on 100: the word breaks at its point, the sign follows its last part.
        val r = fit("Instellingen${nbsp}› Energie", 100f)
        assertTrue(r.shown.contains("${drawn}lingen${nbsp}›"), r.shown)
    }

    @Test
    fun `the side prefix of a spot name is a break point`() {
        assertEquals(listOf(6, 10), SoftHyphens.points("Linkerheupbuiger"))
        assertEquals(listOf(7, 15), SoftHyphens.points("Rechterachillespees"))
        assertEquals(listOf(6), SoftHyphens.points("Linkerenkel").take(1))
        assertEquals(listOf(5, 11), SoftHyphens.points("Eiwitpannenkoek"))
    }

    @Test
    fun `the day label of a pager breaks after the dot only and its parts stay whole`() {
        val label = TextFit.dayLabel("wo 23 dec · week 52")
        // the only ordinary space is the one after the dot
        assertEquals(listOf("wo${nbsp}23${nbsp}dec$nbsp·", "week${nbsp}52"), label.split(' '))
        assertEquals("wo 23 dec · week 52", label.replace(nbsp, ' '))
    }

    @Test
    fun `a day label without a dot has no ordinary space left`() {
        assertEquals("wo${nbsp}23${nbsp}dec", TextFit.dayLabel("wo 23 dec"))
    }

    private fun units(text: String) = TextFit.numberUnits(text).map { text.substring(it.start, it.end) }

    @Test
    fun `a number stays with its unit from the closed list in Dutch and English`() {
        assertEquals(listOf("90 min", "2.250 kcal"), units("Rust 90 min en 2.250 kcal vandaag"))
        assertEquals(listOf("28 d"), units("Gemiddelde (28 d)"))
        assertEquals(listOf("7,5 uur", "62 %"), units("Slaap 7,5 uur, 62 % diep"))
        assertEquals(listOf("3 days", "8 hours"), units("Every 3 days or 8 hours"))
        assertEquals(listOf("belasting 210"), units("Hoge belasting 210 gisteren"))
        assertEquals(listOf("Load 54"), units("Load 54 today"))
    }

    @Test
    fun `a number before a word that is no unit is not bound and a unit inside a longer word is not one`() {
        assertEquals(emptyList(), units("3 mensen en 2 vrienden"))
        assertEquals(emptyList(), units("Gisteren 4 maal"))
        assertEquals(emptyList(), units("12 minutieuze dingen"))
    }

    @Test
    fun `the longer units of the app are bound too`() {
        assertEquals(listOf("12 minuten"), units("12 minuten later"))
        assertEquals(listOf("2 uren", "3 maanden", "1 jaar"), units("2 uren, 3 maanden en 1 jaar"))
        assertEquals(listOf("5 minutes", "2 months", "4 years"), units("5 minutes, 2 months and 4 years"))
    }

    @Test
    fun `a day stays with its month in Dutch and English and in short and full form`() {
        assertEquals(listOf("1 mei"), units("Sinds 1 mei is het beter"))
        assertEquals(listOf("3 december"), units("Tot 3 december"))
        assertEquals(listOf("13 Nov"), units("Since 13 Nov"))
        assertEquals(listOf("3 December"), units("Until 3 December"))
        assertEquals(listOf("30 nov", "6 dec"), units("30 nov – 6 dec"))
        assertEquals(listOf("2 maart", "9 Sept"), units("2 maart en 9 Sept"))
        // Only a month name; a year or a time is no day.
        assertEquals(emptyList(), units("In 2026 mei"))
        assertEquals(emptyList(), units("5 meisjes"))
    }

    @Test
    fun `a dot stays with the word before it and only a dot between words`() {
        assertEquals(listOf("week ·", "nov ·"), units("Vorige week · 16 – 22 nov · 3 trainingen").filter { it.endsWith("·") })
        assertEquals(listOf("21:30 ·"), units("06:30 – 21:30 · 15 min ruimte").filter { it.endsWith("·") })
        assertEquals(listOf("een ·"), units("een · twee"))
        assertEquals(emptyList(), units(" · begin zonder woord ervoor"))
        assertEquals(emptyList(), units("punt·zonder spaties"))
    }

    @Test
    fun `belasting does not bind to its number when the number has a unit of its own`() {
        assertEquals(listOf("7 dagen"), units("Belasting 7 dagen opgeteld"))
        assertEquals(listOf("Belasting 210"), units("Belasting 210 vandaag"))
        assertEquals(listOf("Load 54", "7 days"), units("Load 54 over 7 days"))
        assertEquals(listOf("210 kcal"), units("Belasting 210 kcal"))
    }

    @Test
    fun `a date range that is too wide splits at its dash and the space after the dash stays free`() {
        fun parts(s: String) = TextFit.ranges(s).flatMap { TextFit.partsAtDashes(s, it) }.map { s.substring(it.start, it.end) }
        assertEquals(listOf("16 –", "22 nov"), parts("Week 16 – 22 nov"))
        assertEquals(listOf("30 nov –", "6 dec"), parts("30 nov – 6 dec"))
        assertEquals(listOf("52–", "75"), parts("(52–75)").map { it.trim('(', ')') })
        // Without a dash a range is itself.
        val one = TextFit.numberUnits("90 min").single()
        assertEquals(listOf(one), TextFit.partsAtDashes("90 min", one))
    }

    @Test
    fun `a number range is not a number plus unit and the units come in text order`() {
        assertEquals(listOf("20 min", "5 km"), units("20 min voor 5 km"))
        assertEquals(emptyList(), units("52–75"))
        assertTrue(TextFit.numberUnits("90 min").all { it.dashes.isEmpty() })
    }

    @Test
    fun `a range and the dot behind it are fitted as one chunk and the dot never starts a line`() {
        fun bound(s: String, room: Int) = TextFit.bind(s, TextFit.ranges(s) + TextFit.numberUnits(s)) { it.end - it.start <= room }.map { s.substring(it.start, it.end) }
        val s = "Tijden 06:30 – 21:30 · 30 min ruimte"
        assertEquals(listOf("06:30 – 21:30 ·", "30 min"), bound(s, 20), "all together where they fit one line")
        // Too wide together: after the dash, and the dot stays with "21:30" (each alone fitted before and the dot was left to start a line).
        assertEquals(listOf("06:30 –", "21:30 ·", "30 min"), bound(s, 10))
        // No dash: the dot's piece wins over the number it overlaps.
        assertEquals(listOf("210 ·"), bound("belasting 210 · rest", 13))
        // A range alone is as before.
        assertEquals(listOf("16 –", "22 nov"), bound("Week 16 – 22 nov", 6))
    }

    /** Code review 9: ONE decision about a dot and its word: where "word ·" does not fit its line the dot is left free and the word is not touched. */
    @Test
    fun `a dot is bound to its word only where the pair fits the line and else it is left free`() {
        fun bound(s: String, room: Int) = TextFit.bind(s, TextFit.numberUnits(s)) { it.end - it.start <= room }.map { s.substring(it.start, it.end) }
        assertEquals(listOf("week ·"), bound("Vorige week · 3 mensen", 20), "where it fits")
        assertEquals(emptyList(), bound("Onderhoudsprestatie · 12", 12), "the pair is wider than the line: the dot is free, nothing is bound")
    }

    /** F1 (system.md 15.2 d): a line that starts with a dot loses it; the line breaks there, one character for one. */
    @Test
    fun `a dot at the start of a line is dropped and the line breaks before it with every offset kept`() {
        val s = "Zuivelhoeve · 200 ml · 1 stuk"
        val fix = TextFit.leadingDotFix(s, listOf(12))
        assertEquals(mapOf(11 to '\n', 12 to TextFit.JOINER.single(), 13 to TextFit.JOINER.single()), fix)
        val out = StringBuilder(s).also { b -> fix.forEach { (i, c) -> b[i] = c } }.toString()
        assertEquals(s.length, out.length)
        assertEquals("Zuivelhoeve\n${TextFit.JOINER}${TextFit.JOINER}200 ml · 1 stuk", out)
        // A no-break space before the dot goes too; a line that starts with anything else, or a dot with no space before it, is left alone.
        assertEquals(setOf(7, 8, 9), TextFit.leadingDotFix("trainen${nbsp}· laatst", listOf(8)).keys)
        assertEquals(emptyMap(), TextFit.leadingDotFix(s, listOf(14)), "a line that starts with a number")
        assertEquals(emptyMap(), TextFit.leadingDotFix("a·b", listOf(1)), "no space before the dot")
        assertEquals(emptyMap(), TextFit.leadingDotFix(s, emptyList()), "no line starts with it: nothing changes")
    }

    @Test
    fun `a column of labels is its longest label plus 12 and never under its minimum`() {
        assertEquals(86f, TextFit.labelColumn(40f))
        assertEquals(86f, TextFit.labelColumn(74f))
        assertEquals(87f, TextFit.labelColumn(75f))
        assertEquals(142f, TextFit.labelColumn(130f))
        assertEquals(120f, TextFit.labelColumn(60f, minimum = 120f))
    }

    @Test
    fun `a zone keeps its number and an arrow range breaks after its arrow only where it is too wide`() {
        assertEquals(listOf("zone 4"), units("tijd onder zone 4"))
        fun bound(s: String, room: Int) = TextFit.bind(s, TextFit.numberUnits(s)) { it.end - it.start <= room }.map { s.substring(it.start, it.end) }
        val text = "Bench press 18 → 20 kg en meer"
        assertEquals(listOf("18 → 20 kg"), bound(text, 10))
        assertEquals(listOf("18 →", "20 kg"), bound(text, 9))
        assertEquals(listOf("62,5 → 65"), units("van 62,5 → 65"))
    }

    @Test
    fun `stuk stuks bekend voorstellen and trainingen stay with their number`() {
        for (unit in listOf("stuk", "stuks", "bekend", "voorstellen", "trainingen")) {
            val text = "12 $unit laatst"
            val found = TextFit.numberUnits(text).map { text.substring(it.start, it.end) }
            assertEquals(listOf("12 $unit"), found, unit)
        }
    }
}
