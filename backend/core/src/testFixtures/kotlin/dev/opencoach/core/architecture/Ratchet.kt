package dev.opencoach.core.architecture

/**
 * A list of known violations that may only get shorter (agent-os/standards/global/module-boundaries.md): a violation that
 * is not on it fails the build, and so does a line whose violation is gone, so that a solved one cannot come back.
 */
object Ratchet {

    /** The known violations in the classpath resource [name]: one per line, `#` starts a comment. */
    fun baseline(name: String): Set<String> {
        val text = checkNotNull(Ratchet::class.java.classLoader.getResource(name)) { "no baseline $name on the classpath" }.readText()
        val lines = text.lines().map { it.substringBefore('#').trim() }.filter { it.isNotEmpty() }
        check(lines.size == lines.toSet().size) { "$name has duplicate lines: ${lines.groupBy { it }.filterValues { it.size > 1 }.keys}" }
        return lines.toSet()
    }

    /** What is wrong, as one message; null when [actual] is exactly [known]. [fix] says how to solve a new violation. */
    fun problem(actual: Set<String>, known: Set<String>, fix: String): String? {
        val added = (actual - known).sorted()
        val solved = (known - actual).sorted()
        if (added.isEmpty() && solved.isEmpty()) return null
        return buildString {
            if (added.isNotEmpty()) appendLine("NEW, not allowed. $fix").also { added.forEach { appendLine("  $it") } }
            if (solved.isNotEmpty()) appendLine("SOLVED: remove from the list of known violations.").also { solved.forEach { appendLine("  $it") } }
        }
    }
}
