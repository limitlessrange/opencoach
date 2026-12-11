package dev.garmincoach.mobile

import java.io.File
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * N24 (backlog batch 1, D81 §4): no Kotlin source of the app holds a raw no-break space (U+00A0) or soft hyphen (U+00AD). Both are
 * invisible in an editor and in a review diff, so a source writes them by code (`Char(0xA0)`, `SoftHyphens.SHY`). In particular
 * no dictionary contains U+00AD: soft hyphens are inserted at display time only. Scans every `.kt` / `.kts` / `.swift` file under `mobile/`
 * (shared, ui, the build scripts), skipping build output.
 */
class InvisibleCharsLintTest {
    private val root = File("..").canonicalFile
    private val forbidden = mapOf(0xA0.toChar() to "U+00A0 (no-break space)", 0xAD.toChar() to "U+00AD (soft hyphen)")

    private fun sources(): List<File> = root.walkTopDown()
        .onEnter { it.name != "build" && it.name != ".gradle" && !it.name.startsWith(".") }
        .filter { it.isFile && (it.extension == "kt" || it.extension == "kts" || it.extension == "swift") }
        .toList()

    @Test
    fun `no Kotlin source holds a raw no-break space or soft hyphen`() {
        val files = sources()
        assertTrue(files.any { it.path.endsWith("i18n/V3Dict.kt") } && files.size > 200, "the scan reaches the app's sources (${files.size} files from $root)")
        val found = files.flatMap { f ->
            f.readLines().withIndex().flatMap { (i, line) ->
                forbidden.filterKeys { it in line }.values.map { what -> "${f.relativeTo(root)}:${i + 1} $what" }
            }
        }
        assertTrue(found.isEmpty(), "write these characters by code, never raw: $found")
    }
}
