package dev.garmincoach.app.coach

import dev.garmincoach.app.coach.model.Pause
import dev.garmincoach.app.coach.model.ResilientLanguageModel
import dev.garmincoach.core.coach.port.LanguageModel
import dev.garmincoach.core.coach.port.ModelException
import dev.garmincoach.core.coach.port.ModelPurpose
import dev.garmincoach.core.coach.port.ModelReply
import dev.garmincoach.core.coach.port.ModelRequest
import dev.garmincoach.core.coach.port.ModelStatus
import dev.garmincoach.core.coach.port.ModelStop
import dev.garmincoach.core.coach.port.ModelUsage
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset

/** A clock the fake models and the fake pause advance, so no test waits for real. */
private class TestClock : Clock() {
    var now: Instant = Instant.parse("2026-11-30T12:00:00Z")
    override fun instant(): Instant = now
    override fun getZone() = ZoneOffset.UTC
    override fun withZone(zone: java.time.ZoneId?): Clock = this
    fun advance(d: Duration) { now = now.plus(d) }
}

/** Plays a script: each call pops the next step, takes [took] of the clock, and answers or throws. */
private class ScriptedModel(private val clock: TestClock, private vararg val steps: Pair<Duration, Any>) : LanguageModel {
    override val status = ModelStatus.AVAILABLE
    override var acceptsImages = false
    val timeouts = mutableListOf<Duration?>()
    override fun complete(request: ModelRequest): ModelReply {
        val (took, outcome) = steps[timeouts.size.coerceAtMost(steps.size - 1)]
        timeouts += request.timeout
        clock.advance(took)
        if (outcome is ModelException) throw outcome
        return ModelReply(outcome as String, emptyList(), ModelStop.END)
    }
}

private fun s(seconds: Long) = Duration.ofSeconds(seconds)
private fun fail503() = ModelException.Unavailable("The language model failed (503)", retryable = true)
private fun timedOut() = ModelException.Unavailable("The language model could not be reached (UNREACHABLE)")

/** ADR 0021 R39.3 and R39.4: the backup model, the one retry, the time budget and the busy outcome. */
class ResilientLanguageModelTest {
    private val clock = TestClock()
    private val pauses = mutableListOf<Duration>()
    private val request = ModelRequest(ModelPurpose.ESTIMATE_FOOD, "system", emptyList(), timeout = s(30))

    private fun wrap(main: LanguageModel, backup: LanguageModel?) =
        ResilientLanguageModel(main, backup, s(90), clock, Pause { pauses += it; clock.advance(it) })

    @Test
    fun `the backup model answers when the main model is busy, with the time that is left`() {
        val main = ScriptedModel(clock, s(3) to fail503())
        val backup = ScriptedModel(clock, s(2) to "backup answer")

        val reply = wrap(main, backup).complete(request)

        assertThat(reply.text).isEqualTo("backup answer")
        assertThat(main.timeouts).containsExactly(s(15)) // half of the 30 s budget
        assertThat(backup.timeouts).containsExactly(s(27)) // the budget minus the 3 s the main model took
        assertThat(pauses).isEmpty() // no retry of the main model when there is a backup
    }

    @Test
    fun `the backup model is tried after a timeout of the main model`() {
        val main = ScriptedModel(clock, s(15) to timedOut())
        val backup = ScriptedModel(clock, s(4) to "late but there")

        assertThat(wrap(main, backup).complete(request).text).isEqualTo("late but there")
        assertThat(backup.timeouts).containsExactly(s(15))
    }

    @Test
    fun `the backup model is tried after a rate limit`() {
        val main = ScriptedModel(clock, s(1) to ModelException.RateLimited("The language model is rate limited (429)"))
        val backup = ScriptedModel(clock, s(1) to "ok")

        assertThat(wrap(main, backup).complete(request).text).isEqualTo("ok")
    }

    @Test
    fun `a rejected request never moves on to the backup model`() {
        val main = ScriptedModel(clock, s(1) to ModelException.Rejected("The language model rejected the request (401)"))
        val backup = ScriptedModel(clock, s(1) to "never")

        assertThatThrownBy { wrap(main, backup).complete(request) }.isInstanceOf(ModelException.Rejected::class.java)
        assertThat(backup.timeouts).isEmpty()
    }

    @Test
    fun `a rejected backup model keeps its own error`() {
        val main = ScriptedModel(clock, s(1) to fail503())
        val backup = ScriptedModel(clock, s(1) to ModelException.Rejected("The language model rejected the request (404)"))

        assertThatThrownBy { wrap(main, backup).complete(request) }.isInstanceOf(ModelException.Rejected::class.java)
    }

    @Test
    fun `both models busy is the busy error`() {
        val main = ScriptedModel(clock, s(1) to fail503())
        val backup = ScriptedModel(clock, s(1) to ModelException.RateLimited("The language model is rate limited (429)"))

        assertThatThrownBy { wrap(main, backup).complete(request) }.isInstanceOf(ModelException.Busy::class.java)
    }

    @Test
    fun `without a backup a 503 is retried once after a one second pause`() {
        val main = ScriptedModel(clock, s(2) to fail503(), s(3) to "second try")

        val reply = wrap(main, null).complete(request)

        assertThat(reply.text).isEqualTo("second try")
        assertThat(pauses).containsExactly(s(1))
        assertThat(main.timeouts).containsExactly(s(30), s(27)) // the retry gets what is left after the 2 s and the pause
    }

    @Test
    fun `without a backup a rate limit is retried once`() {
        val main = ScriptedModel(clock, s(1) to ModelException.RateLimited("The language model is rate limited (429)"), s(1) to "ok")

        assertThat(wrap(main, null).complete(request).text).isEqualTo("ok")
    }

    @Test
    fun `the retry is only one, a second 503 is the busy error`() {
        val main = ScriptedModel(clock, s(1) to fail503())

        assertThatThrownBy { wrap(main, null).complete(request) }.isInstanceOf(ModelException.Busy::class.java)
        assertThat(main.timeouts).hasSize(2)
    }

    @Test
    fun `no retry after a timeout, it is the busy error`() {
        val main = ScriptedModel(clock, s(10) to timedOut(), s(1) to "never")

        assertThatThrownBy { wrap(main, null).complete(request) }.isInstanceOf(ModelException.Busy::class.java)
        assertThat(main.timeouts).hasSize(1)
        assertThat(pauses).isEmpty()
    }

    @Test
    fun `no retry of an unreadable reply`() {
        val main = ScriptedModel(clock, s(1) to ModelException.Unavailable("The language model answered something that is not a chat completion"), s(1) to "never")

        assertThatThrownBy { wrap(main, null).complete(request) }.isInstanceOf(ModelException.Busy::class.java)
        assertThat(main.timeouts).hasSize(1)
    }

    @Test
    fun `no retry with less than five seconds of the budget left`() {
        val main = ScriptedModel(clock, s(25) to fail503(), s(1) to "never") // 5 s left, minus the 1 s pause: 4 s

        assertThatThrownBy { wrap(main, null).complete(request) }.isInstanceOf(ModelException.Busy::class.java)
        assertThat(main.timeouts).hasSize(1)
        assertThat(pauses).isEmpty()
    }

    @Test
    fun `a rejected request is not retried`() {
        val main = ScriptedModel(clock, s(1) to ModelException.Rejected("The language model rejected the request (403)"), s(1) to "never")

        assertThatThrownBy { wrap(main, null).complete(request) }.isInstanceOf(ModelException.Rejected::class.java)
        assertThat(main.timeouts).hasSize(1)
    }

    @Test
    fun `a request without its own timeout uses the default budget`() {
        val main = ScriptedModel(clock, s(1) to fail503())
        val backup = ScriptedModel(clock, s(1) to "ok")

        wrap(main, backup).complete(request.copy(timeout = null))

        assertThat(main.timeouts).containsExactly(s(45))
        assertThat(backup.timeouts).containsExactly(s(89))
    }

    private val withPhoto = request.copy(
        messages = listOf(dev.garmincoach.core.coach.port.ModelMessage.User("kijk", listOf(dev.garmincoach.core.coach.port.ModelImage("image/jpeg", byteArrayOf(1, 2, 3))))),
    )

    // ADR 0029 section 2 and ADR 0021 R39: the backup model is used for a photo call only when it reads images too.

    @Test
    fun `a call with a photo is ImagesUnsupported when the main model cannot read images, and no model is called`() {
        val main = ScriptedModel(clock, s(1) to "never").also { it.acceptsImages = false }
        val backup = ScriptedModel(clock, s(1) to "never").also { it.acceptsImages = true }

        assertThatThrownBy { wrap(main, backup).complete(withPhoto) }.isInstanceOf(ModelException.ImagesUnsupported::class.java)
        assertThat(main.timeouts).isEmpty()
        assertThat(backup.timeouts).isEmpty()
    }

    @Test
    fun `a busy main model with a backup that cannot read images ends as busy for a photo call, without calling the backup`() {
        val main = ScriptedModel(clock, s(3) to fail503()).also { it.acceptsImages = true }
        val backup = ScriptedModel(clock, s(1) to "never").also { it.acceptsImages = false }

        assertThatThrownBy { wrap(main, backup).complete(withPhoto) }.isInstanceOf(ModelException.Busy::class.java)
        assertThat(backup.timeouts).isEmpty()
    }

    @Test
    fun `a busy main model with a backup that reads images falls back to it for a photo call`() {
        val main = ScriptedModel(clock, s(3) to fail503()).also { it.acceptsImages = true }
        val backup = ScriptedModel(clock, s(2) to "backup saw the photo").also { it.acceptsImages = true }

        assertThat(wrap(main, backup).complete(withPhoto).text).isEqualTo("backup saw the photo")
    }

    @Test
    fun `a text call still uses a backup that cannot read images`() {
        val main = ScriptedModel(clock, s(3) to fail503()).also { it.acceptsImages = true }
        val backup = ScriptedModel(clock, s(2) to "text backup").also { it.acceptsImages = false }

        assertThat(wrap(main, backup).complete(request).text).isEqualTo("text backup")
    }

    @Test
    fun `the wrapper takes images when the main model does`() {
        assertThat(wrap(ScriptedModel(clock, s(1) to "x").also { it.acceptsImages = true }, null).acceptsImages).isTrue()
        assertThat(wrap(ScriptedModel(clock, s(1) to "x"), null).acceptsImages).isFalse()
    }

    /** ADR 0043 C1: a model that answers with the usage it names, so the wrapper's pass-through can be told apart. */
    private class UsageModel(private val name: String, private val fail: ModelException? = null) : LanguageModel {
        override val status = ModelStatus.AVAILABLE
        override fun complete(request: ModelRequest): ModelReply {
            if (fail != null) throw fail
            return ModelReply("answer of $name", emptyList(), ModelStop.END, ModelUsage(name, 10, 5))
        }
    }

    @Test
    fun `the reply of the backup model keeps the usage of the backup, the reply of the main model that of the main`() {
        val failing = UsageModel("main-model", fail503())

        assertThat(wrap(failing, UsageModel("backup-model")).complete(request).usage?.model).isEqualTo("backup-model")
        assertThat(wrap(UsageModel("main-model"), UsageModel("backup-model")).complete(request).usage).isEqualTo(ModelUsage("main-model", 10, 5))
    }

    @Test
    fun `the model answers on the first try without any extra call`() {
        val main = ScriptedModel(clock, s(1) to "hi")
        val backup = ScriptedModel(clock, s(1) to "never")

        assertThat(wrap(main, backup).complete(request).text).isEqualTo("hi")
        assertThat(backup.timeouts).isEmpty()
    }
}
