package dev.opencoach.mobile

import dev.opencoach.mobile.api.ExerciseRole
import dev.opencoach.mobile.api.SuggestionMode
import dev.opencoach.mobile.i18n.Lang
import dev.opencoach.mobile.i18n.body
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.test.fail

/**
 * #153: the words of a sore spot's "Wat helpt" are the same in ADR 0016 section 7, the web (lib/i18n/{nl,en}/coach.ts) and the app
 * ([Lang.body]). The ADR names the Dutch words only; English is compared between web and app. Fails (never skips) when a file is missing.
 */
class SoreSpotWordsParityTest {
    private fun file(property: String, child: String? = null): File {
        val path = System.getProperty(property) ?: fail("system property $property is not set")
        return (child?.let { File(path, it) } ?: File(path)).also { if (!it.exists()) fail("not found: $it") }
    }

    /** The bullet "Spot page (ADR 0014 §3)" of section 7, on one line (it wraps in the file). */
    private fun spotPageBullet(): String {
        val lines = file("gc.adr16").readLines()
        val start = lines.indexOfFirst { it.startsWith("- Spot page") }
        assertTrue(start >= 0, "the 'Spot page' bullet of ADR 0016 section 7 was not found")
        return (listOf(lines[start]) + lines.drop(start + 1).takeWhile { it.startsWith("  ") }).joinToString(" ") { it.trim() }
    }

    @Test
    fun `the app says the words of ADR 0016 section 7`() {
        val bullet = spotPageBullet()
        val t = Lang.NL.body
        assertTrue("section \"${t.heading}\"" in bullet, "heading ${t.heading}: $bullet")
        assertEquals(SuggestionMode.entries.filter { it != SuggestionMode.UNKNOWN }.toSet(), t.modeLine.keys)
        t.modeLine.forEach { (mode, words) -> assertTrue("${mode.name}: \"$words\"" in bullet, "$mode \"$words\": $bullet") }
        assertTrue("\"${t.strongerHeading}\"" in bullet, "${t.strongerHeading}: $bullet")
    }

    @Test
    fun `the web says the same words as the app in NL and EN`() {
        listOf(Lang.NL to "nl", Lang.EN to "en").forEach { (lang, code) ->
            val web = file("gc.webi18n", "$code/coach.ts").readText()
            val t = lang.body
            val pairs = listOf(
                "title" to t.heading, "sub" to t.headingAside, "physio" to t.physioLine, "strongerTitle" to t.strongerHeading, "heldHead" to t.heldHead,
                "notSaved" to t.notSaved, "steps" to t.stepsHeading, "muscles" to t.musclesHeading, "equipment" to t.equipmentHeading, "garmin" to t.garminHeading,
                "title" to t.bodyHeading,
            ) + t.modeLine.map { (k, v) -> k.name to v } + t.modeWord.map { (k, v) -> k.name to v } +
                ExerciseRole.entries.filter { it != ExerciseRole.UNKNOWN }.map { it.name to t.roleWord.getValue(it) }
            pairs.forEach { (key, words) -> assertTrue("$key: \"$words\"" in web, "$code/coach.ts has no $key: \"$words\"") }
        }
    }
}
