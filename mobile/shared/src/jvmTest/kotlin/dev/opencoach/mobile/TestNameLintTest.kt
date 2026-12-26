package dev.opencoach.mobile

import java.io.File
import kotlin.test.Test
import kotlin.test.assertTrue

/** Kotlin/Native refuses these characters in a test name, the JVM accepts them (retro 066). Same pattern as `run_mobile` in `tools/verify.sh`. */
class TestNameLintTest {
    private val root = File("..").canonicalFile
    private val folders = listOf("shared/src/commonTest", "shared/src/iosTest", "ui/src/commonTest").map { File(root, it) }
    private val refused = Regex("fun `[^`]*[\\[\\](),;]")

    @Test
    fun `no test name that also runs on iOS holds a character Kotlin Native refuses`() {
        assertTrue(folders.all { it.isDirectory }, "a test folder moved: $folders")
        val found = folders.flatMap { dir ->
            dir.walkTopDown().filter { it.extension == "kt" }.flatMap { f ->
                f.readLines().withIndex().filter { (_, line) -> refused.containsMatchIn(line) }.map { (i, _) -> "${f.name}:${i + 1}" }
            }.toList()
        }
        assertTrue(found.isEmpty(), "no comma, semicolon, parenthesis or square bracket in these test names: $found")
    }
}
