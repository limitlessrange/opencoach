package dev.garmincoach.mobile

import dev.garmincoach.mobile.i18n.EnForms
import dev.garmincoach.mobile.i18n.FormDict
import dev.garmincoach.mobile.i18n.NlForms
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.test.fail

/**
 * ADR 0021 R32: the settings form words are the web's words, character for character
 * (`frontend/lib/i18n/{nl,en}/{settings,auth,admin,day}.ts`). Every [FormDict] word must appear as a string literal in the
 * web dictionary it came from (`{name}` as `${name}`, `{min}` as `${min}`), so a changed web word fails here until the app
 * follows. Only `garmin.expiryRow` has no web counterpart. Fails (never skips) when the web folder is missing.
 */
class FormWordsParityTest {
    private val dir: File = File(System.getProperty("gc.webi18n") ?: fail("system property gc.webi18n is not set")).also {
        if (!it.isDirectory) fail("web dictionaries not found at $it")
    }

    private fun source(lang: String, file: String) = File(dir, "$lang/$file.ts").readText()

    /** The web file a key was copied from. */
    private fun fileOf(key: String): String = when {
        key.startsWith("garmin.err.") -> "day"
        key.startsWith("garmin.") || key.startsWith("form.") -> "settings"
        key.startsWith("account.") -> "auth"
        else -> "admin"
    }

    private fun literal(word: String) = word.replace("{min}", "\${min}").replace("{name}", "\${name}")

    private fun contains(text: String, word: String) = listOf("\"", "`").any { q -> text.contains(q + literal(word) + q) }

    private fun check(lang: String, dict: FormDict) {
        for (key in dict.keys.sorted()) {
            // The app's own rows: no web counterpart (`err.DEMO_READ_ONLY` is ADR 0044 section 5.2, pinned by DemoWordsParityTest).
            if (key == "garmin.expiryRow" || key == "err.DEMO_READ_ONLY") continue
            val text = source(lang, fileOf(key))
            val word = dict[key]
            when {
                // The web builds the minutes with a ternary: its sentence is the two halves around the unit.
                key == "account.tooMany" -> {
                    val (before, after) = word.split("{unit}")
                    assertTrue(text.contains(literal(before)) && text.contains(literal(after)), "$lang $key: $word")
                }
                key == "account.minute.one" || key == "account.minute.other" -> assertTrue(text.contains("\"$word\""), "$lang $key: $word")
                else -> assertTrue(contains(text, word), "$lang $key is not a string of the web dictionary: $word")
            }
        }
    }

    @Test
    fun `every Dutch form word is a string of the web dictionaries`() = check("nl", NlForms)

    @Test
    fun `every English form word is a string of the web dictionaries`() = check("en", EnForms)

    @Test
    fun `the app words of the form dictionary are exactly the one the web lacks`() {
        assertEquals(NlForms.keys, EnForms.keys)
        // A key that vanished from the web would show up as a failure above; this guards the exception list itself.
        assertTrue("garmin.expiryRow" in NlForms.keys)
    }
}
