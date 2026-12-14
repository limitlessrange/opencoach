package dev.garmincoach.app.coach

import dev.garmincoach.app.coach.model.MeteredLanguageModel
import dev.garmincoach.app.coach.model.ModelUsageRecorder
import dev.garmincoach.core.coach.port.LanguageModel
import dev.garmincoach.core.coach.port.ModelException
import dev.garmincoach.core.coach.port.ModelMessage
import dev.garmincoach.core.coach.port.ModelPurpose
import dev.garmincoach.core.coach.port.ModelReply
import dev.garmincoach.core.coach.port.ModelRequest
import dev.garmincoach.core.coach.port.ModelStatus
import dev.garmincoach.core.coach.port.ModelStop
import dev.garmincoach.core.coach.port.ModelUsage
import dev.garmincoach.core.model.UserId
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.springframework.boot.test.system.CapturedOutput
import org.springframework.boot.test.system.OutputCaptureExtension
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset

private const val PROMPT = "my private question about my knee"
private const val REPLY = "a private answer about your knee"

/** ADR 0043 C1, C2 and section 2: the one recording point records an answered call, never a failed one, and never fails the call itself. */
@ExtendWith(OutputCaptureExtension::class)
class MeteredLanguageModelTest {
    private class Recorded(val userId: UserId, val at: Instant, val purpose: ModelPurpose, val usage: ModelUsage)

    private val written = mutableListOf<Recorded>()
    private val recorder = ModelUsageRecorder { userId, at, purpose, usage -> written += Recorded(userId, at, purpose, usage) }
    private val clock = Clock.fixed(Instant.parse("2026-12-13T08:00:00Z"), ZoneOffset.UTC)
    private val request = ModelRequest(ModelPurpose.DAILY_NOTE, "system", listOf(ModelMessage.User(PROMPT)))

    private class Inner(override val acceptsImages: Boolean = true, val outcome: () -> ModelReply) : LanguageModel {
        override val status = ModelStatus.AVAILABLE
        override fun complete(request: ModelRequest): ModelReply = outcome()
    }

    private fun metered(inner: LanguageModel, recorder: ModelUsageRecorder = this.recorder) = MeteredLanguageModel(inner, UserId(7), recorder, clock)

    private fun reply(usage: ModelUsage?) = ModelReply(REPLY, emptyList(), ModelStop.END, usage)

    @Test
    fun `an answered call is recorded for the user with the time, purpose and the usage of the reply, and the reply is returned unchanged`() {
        val usage = ModelUsage("backup-model", 1200, 300, 800)
        val answer = reply(usage)

        val got = metered(Inner { answer }).complete(request)

        assertThat(got).isSameAs(answer)
        assertThat(written).hasSize(1)
        assertThat(written.single().userId).isEqualTo(UserId(7))
        assertThat(written.single().at).isEqualTo(Instant.parse("2026-12-13T08:00:00Z"))
        assertThat(written.single().purpose).isEqualTo(ModelPurpose.DAILY_NOTE)
        assertThat(written.single().usage).isEqualTo(usage)
    }

    @Test
    fun `a reply without usage is not recorded`() {
        assertThat(metered(Inner { reply(null) }).complete(request).text).isEqualTo(REPLY)
        assertThat(written).isEmpty()
    }

    @Test
    fun `a failed call records nothing and its exception passes through unchanged`() {
        for (failure in listOf(ModelException.Unavailable("x"), ModelException.RateLimited("x"), ModelException.Busy("x"), ModelException.Rejected("x"))) {
            assertThatThrownBy { metered(Inner { throw failure }).complete(request) }.isSameAs(failure)
        }
        assertThat(written).isEmpty()
    }

    @Test
    fun `a recorder that throws never fails the call, and the log line has the exception class only`(output: CapturedOutput) {
        val broken = ModelUsageRecorder { _, _, _, _ -> throw IllegalStateException("INSERT INTO coach_model_usage ... $PROMPT") }
        val answer = reply(ModelUsage("m", 1, 1))

        val got = metered(Inner { answer }, broken).complete(request)

        assertThat(got).isSameAs(answer)
        assertThat(output.all).contains("Model usage not recorded").contains("IllegalStateException")
            .doesNotContain(PROMPT).doesNotContain(REPLY).doesNotContain("INSERT INTO")
    }

    @Test
    fun `status and image support are the wrapped model's`() {
        assertThat(metered(Inner(acceptsImages = true) { reply(null) }).acceptsImages).isTrue()
        assertThat(metered(Inner(acceptsImages = false) { reply(null) }).acceptsImages).isFalse()
        assertThat(metered(Inner { reply(null) }).status).isEqualTo(ModelStatus.AVAILABLE)
    }

    @Test
    fun `what is recorded holds no prompt or reply text`() {
        metered(Inner { reply(ModelUsage("m", 5, 6)) }).complete(request)

        assertThat(written.single().toString() + written.single().usage.toString()).doesNotContain(PROMPT).doesNotContain(REPLY)
    }
}
