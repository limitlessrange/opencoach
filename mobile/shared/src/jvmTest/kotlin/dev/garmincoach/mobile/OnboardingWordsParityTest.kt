package dev.garmincoach.mobile

import dev.garmincoach.mobile.i18n.Lang
import dev.garmincoach.mobile.i18n.notify
import dev.garmincoach.mobile.i18n.onboarding
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.test.fail

/**
 * ADR 0033 section 12 is the source of the onboarding and Functies words: every row of its tables (NL and EN) must equal the
 * dictionary character for character, and the dictionary has no key the tables lack. The test fails (never skips) when the ADR file
 * or its section 12 is missing or when a row does not have exactly three cells.
 */
class OnboardingWordsParityTest {
    private fun adrRows(): Map<String, Pair<String, String>> {
        val path = System.getProperty("gc.adr33") ?: fail("system property gc.adr33 is not set")
        val file = File(path)
        if (!file.exists()) fail("ADR 0033 not found at $path")
        val lines = file.readLines()
        val from = lines.indexOfFirst { it.startsWith("### 12.") }
        val to = lines.indexOfFirst { it.startsWith("### 13.") }
        assertTrue(from in 0 until to, "section 12 not found in $path")
        val rows = linkedMapOf<String, Pair<String, String>>()
        for (line in lines.subList(from, to).filter { it.startsWith("|") && !it.startsWith("|---") }) {
            val cells = line.removePrefix("| ").removeSuffix(" |").split(" | ")
            if (cells.size != 3) fail("table row with ${cells.size} cells: $line")
            if (cells[0] == "key" && cells[1] == "NL" && cells[2] == "EN") continue
            rows[cells[0]] = decodeAdrCell(cells[1]) to decodeAdrCell(cells[2])
        }
        return rows
    }

    @Test
    fun `the words tables of ADR 0033 section 12 are found and have rows`() {
        val rows = adrRows()
        assertTrue(rows.size > 100, "only ${rows.size} rows read")
        assertTrue(rows.containsKey("fn.bodyData") && rows.containsKey("fn.error.GARMIN_CONNECTED"), "the two rows the no-Garmin screens read must be there")
    }

    /** The `optin.sends` row of ADR 0021 section 10 (NL, EN), `\\uXXXX` decoded. */
    private fun adr21Sends(): Pair<String, String> {
        val adr33 = System.getProperty("gc.adr33") ?: fail("system property gc.adr33 is not set")
        val file = File(File(adr33).parentFile, "0021-week-planner-coach.md")
        if (!file.exists()) fail("ADR 0021 not found at ${file.path}")
        val row = file.readLines().firstOrNull { it.startsWith("| optin.sends |") } ?: fail("no optin.sends row in ${file.path}")
        val cells = row.removePrefix("| ").removeSuffix(" |").split(" | ")
        if (cells.size != 3) fail("optin.sends row with ${cells.size} cells")
        return decodeAdrCell(cells[1]) to decodeAdrCell(cells[2])
    }

    @Test
    fun `the twelve consent parts joined equal ADR 0021 optin sends in NL and EN`() {
        // `optin.part.GOALS.beforeLast` (E54) is a variant of GOALS, not a thirteenth part.
        val codes = adrRows().keys.filter { it.startsWith("optin.part.") && !it.endsWith(".beforeLast") }.map { it.removePrefix("optin.part.") }
        assertEquals(12, codes.size, "section 12.4 has twelve parts")
        val (nl, en) = adr21Sends()
        val all = dev.garmincoach.mobile.api.FunctionsView(coachSends = codes)
        assertEquals(nl, dev.garmincoach.mobile.text.FunctionsText.sends(all, Lang.NL), "NL composed from coachSends")
        assertEquals(en, dev.garmincoach.mobile.text.FunctionsText.sends(all, Lang.EN), "EN composed from coachSends")
        // The plain join of the dictionary rows (the rule of section 3.4) is the same text.
        fun join(lang: Lang) = codes.map { lang.onboarding["optin.part.$it"] }.let { p -> p.dropLast(1).joinToString(", ") + " " + lang.onboarding["list.and"] + " " + p.last() }
        assertEquals(nl, join(Lang.NL))
        assertEquals(en, join(Lang.EN))
    }

    // E54: with Weekplan and Eten off the list ends GOALS, CHAT: GOALS reads "je doelen, wat je over jezelf schreef" so no "en" stands twice.
    @Test
    fun `GOALS directly before the last part uses the beforeLast variant in NL and EN`() {
        val v = dev.garmincoach.mobile.api.FunctionsView(coachSends = listOf("RECOVERY", "JOURNAL", "GOALS", "CHAT"))
        assertEquals("je herstel, je dagboek, je doelen, wat je over jezelf schreef en wat je de coach vertelt", dev.garmincoach.mobile.text.FunctionsText.sends(v, Lang.NL))
        assertEquals("your recovery, your journal, your goals, what you wrote about yourself and what you tell the coach", dev.garmincoach.mobile.text.FunctionsText.sends(v, Lang.EN))
        // GOALS anywhere else keeps its own row (all twelve: the parity with optin.sends above).
        val notLast = dev.garmincoach.mobile.api.FunctionsView(coachSends = listOf("GOALS", "FREE_TIME", "CHAT"))
        assertEquals("je doelen en wat je over jezelf schreef, je vrije tijden (zonder agendatitels) en wat je de coach vertelt", dev.garmincoach.mobile.text.FunctionsText.sends(notLast, Lang.NL))
    }

    // E52: with both kinds on the composed Details line IS `notify.details.sub`, word for word, in both languages.
    @Test
    fun `the composed Details line with both kinds visible equals notify details sub in NL and EN`() {
        for (lang in Lang.entries) {
            assertEquals(lang.notify["notify.details.sub"], dev.garmincoach.mobile.text.FunctionsText.notifyDetails(emptyList(), lang), "$lang")
        }
    }

    @Test
    fun `every row of ADR 0033 section 12 equals the dictionaries in NL and EN`() {
        val rows = adrRows()
        assertEquals(emptySet(), rows.keys - Lang.NL.onboarding.keys, "rows without an NL word")
        assertEquals(emptySet(), Lang.NL.onboarding.keys - rows.keys, "NL words without a row")
        assertEquals(Lang.NL.onboarding.keys, Lang.EN.onboarding.keys, "NL and EN have the same keys")
        rows.forEach { (key, cells) ->
            assertEquals(cells.first, Lang.NL.onboarding[key], "NL $key")
            assertEquals(cells.second, Lang.EN.onboarding[key], "EN $key")
        }
    }
}
