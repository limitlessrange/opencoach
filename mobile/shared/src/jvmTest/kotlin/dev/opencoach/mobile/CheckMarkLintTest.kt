package dev.opencoach.mobile

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * #293, #217: a check mark is never spoken as a character. A chosen choice says it with `selected` (a radio row) or a toggle state (a
 * checkbox row), the semantics tree carries it, and VoiceOver reads "geselecteerd" or "aangevinkt" in the person's own words; a typed
 * "check mark" in a `contentDescription` or `stateDescription` is read as "vinkje" or lost. And a new visible check mark as text is a
 * design decision (#283 owns the look of the drawn ones): the places below are the ones that exist today, and the list can only shrink.
 */
class CheckMarkLintTest {
    private val mark = Char(0x2713).toString()
    private val roots = listOf(File("../ui/src/commonMain").canonicalFile, File("../shared/src/commonMain").canonicalFile)

    /** Every commonMain source, the dictionaries and templates (`i18n/`) too: a mark in a word a screen draws is a visible mark (#293). */
    private fun sources(): List<File> = roots.flatMap { root -> root.walkTopDown().filter { it.isFile && it.extension == "kt" }.toList() }

    /** [line] without its trailing `//` comment (a `//` inside a string literal stays). */
    internal fun codeOf(line: String): String {
        var inString = false
        var i = 0
        while (i < line.length) {
            val ch = line[i]
            if (ch == '\\' && inString) { i += 2; continue }
            if (ch == '"') inString = !inString
            if (!inString && ch == '/' && i + 1 < line.length && line[i + 1] == '/') return line.substring(0, i)
            i++
        }
        return line
    }

    /** The string literals of a code line that hold a check mark (typed or as an escape). */
    internal fun markLiterals(line: String): List<String> =
        Regex(""""[^"\n]*(?:$mark|\\u2713|\\u2714|0x2713)[^"\n]*"""").findAll(codeOf(line)).map { it.value }.toList()

    private fun codeLines(f: File): List<Pair<Int, String>> {
        var inBlock = false
        return f.readLines().withIndex().mapNotNull { (i, raw) ->
            val t = raw.trim()
            if (inBlock) { if ("*/" in t) inBlock = false; return@mapNotNull null }
            if (t.startsWith("/*")) { if ("*/" !in t) inBlock = true; return@mapNotNull null }
            if (t.startsWith("//") || t.startsWith("*")) return@mapNotNull null
            (i + 1) to raw
        }
    }

    /** A line that speaks: a `contentDescription` or `stateDescription` set, or a literal of the shape "label, check mark". */
    internal fun spokenMark(line: String): Boolean {
        val code = codeOf(line)
        val lits = markLiterals(code)
        if (lits.isEmpty()) return false
        val speaks = Regex("""\b(contentDescription|stateDescription)\b""").containsMatchIn(code)
        val joined = lits.any { Regex(""",\s*$mark|$mark\s*,""").containsMatchIn(it) }
        return speaks || joined
    }

    @Test
    fun `no check mark is written into what a screen reader says`() {
        val files = sources()
        assertTrue(files.size > 100, "the scan reaches the screens (${files.size} files)")
        val found = files.flatMap { f -> codeLines(f).filter { (_, l) -> spokenMark(l) }.map { (n, _) -> "${f.name}:$n" } }
        assertTrue(found.isEmpty(), "say it with `selected` or a toggle state, not a typed check mark: $found")
    }

    /** A place's count and the word on how it is spoken: the mark never is (`withoutTick`, a cleared node, a spoken line of its own). */
    private data class Place(val count: Int, val spoken: String)

    /**
     * The visible check marks that exist today, in screens AND in the dictionaries and templates a screen draws (file name, literal as
     * written): a new one is not allowed, a gone one leaves this list. Each says how its line is spoken without the mark (#293).
     */
    private val visible: Map<Pair<String, String>, Place> = mapOf(
        ("CoachActionCard.kt" to "\"$mark \$it\"") to Place(2, "spokenWithoutTick on the live region (the shown text and its spoken text)"),
        ("SavedMealsAdd.kt" to "\"$mark \"") to Place(1, "through Polite, which speaks withoutTick"),
        ("SavedMealsSave.kt" to "\"$mark \"") to Place(1, "through Polite, which speaks withoutTick"),
        ("FoodAdd.kt" to "\"$mark \"") to Place(2, "through Polite, which speaks withoutTick"),
        ("WeighText.kt" to "\"$mark \"") to Place(1, "the Week line speaks week.weigh.spokenDone (WeighText.weekLine spoken)"),
        ("WeighText.kt" to "\"$mark\$NBSP\"") to Place(1, "the Week line speaks week.weigh.spokenDone (WeighText.weekLine spoken)"),
        ("WeighDict.kt" to "\"$mark gewogen\"") to Place(1, "the Week line speaks week.weigh.spokenDone, not this word"),
        ("WeighDict.kt" to "\"$mark done\"") to Place(1, "the Week line speaks week.weigh.spokenDone, not this word"),
        ("PlanDict.kt" to "\"$mark gedaan\"") to Place(1, "workoutSpoken and pastRowSpoken say it through withoutTick"),
        ("PlanDict.kt" to "\"$mark done\"") to Place(1, "workoutSpoken and pastRowSpoken say it through withoutTick"),
        ("BodyCoachDict.kt" to "\"$mark Gedaan\"") to Place(1, "the done toggle clears its children: it speaks its description, role and state, its Text is not read"),
        ("BodyCoachDict.kt" to "\"$mark Done\"") to Place(1, "the done toggle clears its children: it speaks its description, role and state, its Text is not read"),
    )

    private fun visibleNow(): Map<Pair<String, String>, Int> =
        sources().flatMap { f -> codeLines(f).flatMap { (_, l) -> markLiterals(l).map { f.name to it } } }.groupingBy { it }.eachCount()

    @Test
    fun `no new visible check mark as text and no entry stays that is gone`() {
        val now = visibleNow()
        val extra = now.filter { (k, n) -> n > (visible[k]?.count ?: 0) }
        val gone = visible.filter { (k, p) -> (now[k] ?: 0) < p.count }
        assertTrue(extra.isEmpty(), "a check mark as text needs the design (#283), or a drawn one, and a word on how it is spoken here: $extra")
        assertTrue(gone.isEmpty(), "this check mark is gone: delete its entry from the list so the list shrinks: $gone")
    }

    @Test
    fun `every place of a visible check mark says how it is spoken and a dictionary word counts as a place`() {
        assertTrue(visible.values.all { it.spoken.length > 15 }, "each entry has its word on how it is spoken")
        val dictionaries = sources().filter { "/i18n/" in it.path }
        assertTrue(dictionaries.isNotEmpty(), "the scan reaches the dictionaries")
        assertTrue(visible.keys.any { (file, _) -> dictionaries.any { it.name == file } }, "the dictionaries' marks are on the list")
    }

    @Test
    fun `the scan sees a spoken mark and a visible one and not a comment`() {
        assertTrue(spokenMark("""    .semantics { contentDescription = label + if (on) ", $mark" else "" }"""))
        assertTrue(spokenMark("""    val spoken = label + ", $mark""""))
        assertTrue(spokenMark("""    stateDescription = "$mark aan""""))
        assertTrue(!spokenMark("""    Text("$mark", color = c.ink)"""), "a visible one is the other test's")
        assertTrue(!spokenMark("""    contentDescription = label // was "x, $mark" before"""), "a trailing comment is not code")
        assertEquals(listOf("\"$mark gedaan\""), markLiterals("""        "status.inline.DONE" to "$mark gedaan","""), "a dictionary word is a place too")
        assertEquals(listOf("\"$mark \""), markLiterals("""    "$mark " + name // "$mark" in a comment"""))
        assertEquals(emptyList(), markLiterals("""    val url = "https://a.b/c" // $mark"""))
    }
}
