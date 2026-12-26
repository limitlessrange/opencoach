package dev.opencoach.app.support

import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

/** ADR 0048 R4 (#39): a log-absence check reads the message of a line, never the prefix with the time, the PID and the thread. */
class LogMessagesTest {
    private val line = "2026-12-03T10:00:03.219+01:00  INFO 2011 --- [garmincoach] [nio-8080-exec-219] d.o.app.Foo : The message 42"

    @Test
    fun `the prefix of a line is cut off and the message stays`() {
        val messages = LogMessages.messages("$line\n$line")

        assertThat(messages).isEqualTo("The message 42\nThe message 42")
        for (accident in listOf("10:00", "2026-12-03", "2011", "219", "exec")) assertThat(messages).doesNotContain(accident)
    }

    @Test
    fun `a line that continues the one before stays whole`() {
        val messages = LogMessages.messages("$line\njava.lang.IllegalStateException: boom\n\tat dev.Foo.bar(Foo.kt:7)")

        assertThat(messages).isEqualTo("The message 42\njava.lang.IllegalStateException: boom\n\tat dev.Foo.bar(Foo.kt:7)")
    }

    @Test
    fun `a log without a line of the expected shape is refused, so a check cannot pass over nothing`() {
        assertThatThrownBy { LogMessages.messages("") }.isInstanceOf(AssertionError::class.java)
        assertThatThrownBy { LogMessages.messages("no prefix here : at all") }.isInstanceOf(AssertionError::class.java)
    }

    @Test
    fun `the message of one line`() {
        assertThat(LogMessages.message(line)).isEqualTo("The message 42")
        assertThatThrownBy { LogMessages.message("no separator") }.isInstanceOf(AssertionError::class.java)
    }
}
