package dev.opencoach.mobile.ui.components

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import dev.opencoach.mobile.i18n.Lang
import dev.opencoach.mobile.text.BodyParts
import dev.opencoach.mobile.text.SoftHyphens
import dev.opencoach.mobile.ui.theme.Gc
import dev.opencoach.mobile.ui.theme.GcTheme
import dev.opencoach.mobile.ui.theme.PlatformA11y
import java.io.File
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * #77 + #87 (docs/design/v5/p1-app-rulings.md, "Test"): every word of the app's dictionaries (the string literals of the Kotlin files in `shared/.../i18n`) and the
 * label of every body part with both sides, in NL and EN, measured in Archivo 640 and 760 at AX5 body with a capital: on a column of 303 pt (the
 * narrowest text column of a phone) and 321 pt each word fits whole, or all its parts fit with their "-" (the table of [SoftHyphens]). A new word
 * that does not names itself; the fix is one table entry, so the table can never fall behind the words again.
 */
@OptIn(ExperimentalTestApi::class)
class SoftHyphenFitTest {
    private val i18n = File("../shared/src/commonMain/kotlin/dev/opencoach/mobile/i18n")
    private val texts = File("../shared/src/commonMain/kotlin/dev/opencoach/mobile/text")
    private val literal = Regex(""""((?:[^"\\]|\\.)*)"""")
    private val word = Regex("""\p{L}+""")

    private fun dictionaryWords(dirs: List<File> = listOf(i18n)): Set<String> {
        val files = dirs.flatMap { it.listFiles { f -> f.extension == "kt" }.orEmpty().toList() }
        assertTrue(files.size > 20, "the scan reaches the dictionaries (${files.size} files from ${dirs.joinToString { it.absolutePath }})")
        val out = sortedSetOf<String>()
        // ALL CAPS words are enum codes and map keys ("ANAEROBIC"), never drawn as they stand.
        fun drawn(w: String) = w.length >= 8 && w != w.uppercase()
        // Per line, never a comment line (a quote in a comment is no string), and no camelCase identifier ("addOwnPlain") either.
        fun isText(w: String) = drawn(w) && w.drop(1) == w.drop(1).lowercase()
        // An address and a letter table (`FoodText`'s accent groups) are no names: they break at their own signs or are never drawn.
        fun isName(literal: String, w: String) = !literal.contains("://") && w.all { it.code <= 0xFF }
        files.forEach { f ->
            f.readLines().filterNot { it.trimStart().let { t -> t.startsWith("//") || t.startsWith("*") || t.startsWith("/*") } }
                .forEach { line -> literal.findAll(line).forEach { m -> word.findAll(m.groupValues[1]).forEach { w -> if (isText(w.value) && isName(m.groupValues[1], w.value)) out += w.value } } }
        }
        Lang.entries.forEach { lang ->
            lang.dict.home.parts.muscles.keys.forEach { base ->
                listOf(base, "$base-left", "$base-right").forEach { id -> word.findAll(BodyParts.label(id, lang)).forEach { w -> if (drawn(w.value)) out += w.value } }
            }
        }
        return out
    }

    @Test
    fun `every word of the dictionaries fits a 303 and a 321 point column at AX5 whole or in parts with their hyphen`() = everyWordFits(listOf(303f, 321f), listOf(i18n), listOf(640, 750))

    /**
     * #327 review (M4): the fixed words of the app (the dictionaries, the texts of `shared/.../text`, the body parts with both sides) in the BOLD role (`bodyStrong`,
     * 640) at AX5 on a 320 pt phone, whose text column is 320 less its two page margins of 16: "Bovenste kuit", "Belasting", "Zwaarder" and "bovenlichaam" fit 303 and
     * not this, and a name that does not fit and has no hyphen point is made smaller than the plain text under it. The next such word fails here, not in a picture.
     */
    @Test
    fun `every bold name of the fixed words fits 320 points at AX5 whole or in parts with their hyphen`() =
        everyWordFits(listOf(288f), listOf(i18n, texts), listOf(640))

    private fun everyWordFits(columns: List<Float>, dirs: List<File>, weights: List<Int>) = runDesktopComposeUiTest(393, 800) {
        val failures = mutableListOf<String>()
        var count = 0
        setContent {
            GcTheme(regular = false, darkOverride = false, a11yOverride = PlatformA11y.Ax5) {
                val measurer = rememberTextMeasurer()
                val styles: List<TextStyle> = weights.map { Gc.type.bodyStrong.copy(fontWeight = FontWeight(it)) }
                val words = dictionaryWords(dirs)
                count = words.size
                fun width(s: String, style: TextStyle) = measurer.measure(s, style, softWrap = false, maxLines = 1).size.width / density.density
                words.forEach { w ->
                    val cap = w.replaceFirstChar { it.uppercase() }
                    columns.forEach { line ->
                        styles.forEach { style ->
                            val whole = width(cap, style) <= line
                            if (!whole) {
                                val at = SoftHyphens.points(w)
                                val parts = (listOf(0) + at + listOf(cap.length)).zipWithNext { a, b -> cap.substring(a, b) }
                                val partsFit = at.isNotEmpty() && parts.withIndex().all { (i, p) -> width(if (i < parts.size - 1) "$p-" else p, style) <= line }
                                if (!partsFit) failures += "$w at ${line.toInt()} pt weight ${style.fontWeight?.weight}: ${width(cap, style).toInt()} pt whole, parts ${parts.joinToString("·")}"
                            }
                        }
                    }
                }
            }
        }
        waitForIdle()
        assertTrue(count > 1000, "words were measured: $count")
        // One entry per word of SoftHyphens.TABLE fixes a failure; the word is named here.
        assertTrue(failures.isEmpty(), "${failures.size} words are too wide whole and have no points that fit (add one table entry each):\n${failures.distinct().joinToString("\n")}")
    }
}
