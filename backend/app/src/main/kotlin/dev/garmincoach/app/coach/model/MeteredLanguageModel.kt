package dev.garmincoach.app.coach.model

import dev.garmincoach.core.coach.port.LanguageModel
import dev.garmincoach.core.coach.port.ModelPurpose
import dev.garmincoach.core.coach.port.ModelReply
import dev.garmincoach.core.coach.port.ModelRequest
import dev.garmincoach.core.coach.port.ModelStatus
import dev.garmincoach.core.coach.port.ModelUsage
import dev.garmincoach.core.model.UserId
import org.slf4j.LoggerFactory
import java.time.Clock
import java.time.Instant

/** Where [MeteredLanguageModel] writes one answered call (ADR 0043 section 2). Counts and a model id only, never text. */
fun interface ModelUsageRecorder {
    fun record(userId: UserId, at: Instant, purpose: ModelPurpose, usage: ModelUsage)
}

/**
 * ADR 0043 section 1: the one recording point around whatever model [CoachConnectionService.forUser] returns. After an ANSWERED call it
 * records `(user, now, purpose, usage)`; a reply without `usage` and every failed call (the exception passes through) record nothing.
 * A recorder that throws never fails or changes the call: one WARN line with the exception class only (no text, no message).
 */
class MeteredLanguageModel(
    private val inner: LanguageModel,
    private val userId: UserId,
    private val recorder: ModelUsageRecorder,
    private val clock: Clock,
) : LanguageModel {

    override val status: ModelStatus get() = inner.status

    override val acceptsImages: Boolean get() = inner.acceptsImages

    override fun complete(request: ModelRequest): ModelReply {
        val reply = inner.complete(request)
        val usage = reply.usage ?: return reply
        try {
            recorder.record(userId, clock.instant(), request.purpose, usage)
        } catch (e: Exception) {
            log.warn("Model usage not recorded ({})", e.javaClass.simpleName)
        }
        return reply
    }

    override fun toString() = "MeteredLanguageModel(***)"

    private companion object {
        private val log = LoggerFactory.getLogger(MeteredLanguageModel::class.java)
    }
}
