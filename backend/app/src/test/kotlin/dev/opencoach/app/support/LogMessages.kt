package dev.opencoach.app.support

import org.assertj.core.api.Assertions.assertThat

/**
 * ADR 0048 R4 and `testing/test-levels.md` (log assertions): a test that asserts what the log does NOT contain looks at the message only. The
 * prefix of a Spring Boot log line (timestamp, level, PID, thread, logger) holds digits that match a value by accident: "7.5" matched 16:41:37.503
 * on public CI (retro 043), a line written at 20:40:03.187 failed a body test (2026-12-15), `"10:00"` fails a run at 10:00.
 */
object LogMessages {
    private val stamped = Regex("""^\d{4}-\d\d-\d\dT\d\d:\d\d:\d\d\.\d{3}\S*\s+[A-Z]+ \d+ ---""")
    private const val SEPARATOR = " : "

    /**
     * [log] with the prefix of every log line cut off (a line that continues the one before, such as a stack trace, stays whole). Asserts that at
     * least one line has the expected shape, so a test cannot pass over a log it did not read.
     */
    fun messages(log: String): String {
        val lines = log.lines()
        val headers = lines.filter { stamped.containsMatchIn(it) }
        assertThat(headers).describedAs("the log has lines that start with a timestamp").isNotEmpty()
        assertThat(headers).describedAs("every log line has its prefix and its message apart").allSatisfy { assertThat(it).contains(SEPARATOR) }
        return lines.joinToString("\n") { if (stamped.containsMatchIn(it)) it.substringAfter(SEPARATOR) else it }
    }

    /** The message of one log [line] (the text after the prefix). */
    fun message(line: String): String {
        assertThat(line).describedAs("a log line has its prefix and its message apart").contains(SEPARATOR)
        return line.substringAfter(SEPARATOR)
    }
}
