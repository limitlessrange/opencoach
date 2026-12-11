package dev.garmincoach.app.coach.model

import dev.garmincoach.core.coach.port.LanguageModel
import dev.garmincoach.core.coach.port.ModelException
import dev.garmincoach.core.coach.port.ModelMessage
import dev.garmincoach.core.coach.port.ModelReply
import dev.garmincoach.core.coach.port.ModelRequest
import dev.garmincoach.core.coach.port.ModelStatus
import org.slf4j.LoggerFactory
import java.time.Clock
import java.time.Duration

/** The pause before a retry; a fake in tests so they never sleep. */
fun interface Pause {
    fun pause(duration: Duration)

    companion object {
        val SLEEP = Pause { Thread.sleep(it) }
    }
}

/**
 * ADR 0021 R39.3: one wrapper around the user's model, so every purpose (draft, repair, adjust, chat, estimate) gets the
 * backup model and the retry. A failure with [ModelException.Unavailable] or [ModelException.RateLimited] moves on;
 * [ModelException.Rejected] (key/config) never does.
 *
 * With a [backup]: the main model gets half of the call's time budget (the request's timeout, else [defaultTimeout]), the backup
 * gets what is left. No retry of the main model. Without one: one retry of the main model after [RETRY_PAUSE], only for a 5xx/429
 * (not after a timeout) and only when at least [MIN_RETRY_BUDGET] of the budget remain. When the last attempt failed that way the
 * caller gets [ModelException.Busy] (R39.4). Logs name the attempt and the adapters' fixed reason texts, never a key, prompt or body.
 */
class ResilientLanguageModel(
    private val main: LanguageModel,
    private val backup: LanguageModel?,
    private val defaultTimeout: Duration,
    private val clock: Clock,
    private val pause: Pause = Pause.SLEEP,
) : LanguageModel {

    override val status: ModelStatus = main.status

    /** ADR 0029: the main model decides; a backup that cannot read images is simply not used for a call with images (R39). */
    override val acceptsImages: Boolean = main.acceptsImages

    override fun complete(request: ModelRequest): ModelReply {
        val withImages = request.messages.any { it is ModelMessage.User && it.images.isNotEmpty() }
        if (withImages && !main.acceptsImages) throw ModelException.ImagesUnsupported()
        val backup = backup?.takeUnless { withImages && !it.acceptsImages }
        val budget = request.timeout ?: defaultTimeout
        val started = clock.instant()
        fun left(): Duration = budget.minus(Duration.between(started, clock.instant()))

        val first: ModelException = try {
            return answered(ATTEMPT_MAIN, main.complete(request.copy(timeout = if (backup != null) budget.dividedBy(2) else budget)))
        } catch (e: ModelException) {
            failed(ATTEMPT_MAIN, e)
        }
        if (first is ModelException.Rejected) throw first // a key or configuration problem: another model would not help

        if (backup != null) {
            val remaining = left()
            if (remaining.isNegative || remaining.isZero) throw finalFailure(first)
            return attempt(ATTEMPT_BACKUP, backup, request.copy(timeout = remaining))
        }
        if (!retryable(first)) throw finalFailure(first)
        if (left().minus(RETRY_PAUSE) < MIN_RETRY_BUDGET) {
            log.info("Language model: no retry, too little time left")
            throw finalFailure(first)
        }
        pause.pause(RETRY_PAUSE)
        return attempt(ATTEMPT_RETRY, main, request.copy(timeout = left()))
    }

    private fun attempt(name: String, model: LanguageModel, request: ModelRequest): ModelReply = try {
        answered(name, model.complete(request))
    } catch (e: ModelException) {
        throw finalFailure(failed(name, e))
    }

    /** The last failure: [ModelException.Busy] for a busy/slow model, anything else (Rejected) as it is. */
    private fun finalFailure(e: ModelException): ModelException = if (e is ModelException.Unavailable || e is ModelException.RateLimited) ModelException.Busy(e.message.orEmpty()) else e

    private fun retryable(e: ModelException): Boolean = e is ModelException.RateLimited || (e is ModelException.Unavailable && e.retryable)

    private fun answered(name: String, reply: ModelReply): ModelReply {
        log.info("Language model answered (attempt: {})", name)
        return reply
    }

    private fun failed(name: String, e: ModelException): ModelException {
        log.info("Language model attempt failed (attempt: {}, {}: {})", name, e.javaClass.simpleName, e.message) // fixed adapter text
        return e
    }

    override fun toString() = "ResilientLanguageModel(***)"

    companion object {
        const val ATTEMPT_MAIN = "main"
        const val ATTEMPT_RETRY = "retry"
        const val ATTEMPT_BACKUP = "backup"
        val RETRY_PAUSE: Duration = Duration.ofSeconds(1)
        val MIN_RETRY_BUDGET: Duration = Duration.ofSeconds(5)
        private val log = LoggerFactory.getLogger(ResilientLanguageModel::class.java)
    }
}
