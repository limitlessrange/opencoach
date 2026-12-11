package dev.garmincoach.core.coach

import dev.garmincoach.core.coach.port.LanguageModel
import dev.garmincoach.core.coach.port.LanguageModels
import dev.garmincoach.core.coach.port.ModelException
import dev.garmincoach.core.coach.port.ModelMessage
import dev.garmincoach.core.coach.port.ModelReply
import dev.garmincoach.core.coach.port.ModelRequest
import dev.garmincoach.core.coach.port.ModelStatus
import dev.garmincoach.core.coach.port.ModelStop
import dev.garmincoach.core.model.UserId
import java.util.concurrent.CopyOnWriteArrayList

/**
 * A scripted [LanguageModel] for tests (ADR 0021 section 12): [script] gets the request and the 1-based call number and
 * returns the reply, or throws a `ModelException`. Every request is recorded in [requests].
 */
class FakeLanguageModel(
    override var status: ModelStatus = ModelStatus.AVAILABLE,
    private val script: (ModelRequest, Int) -> ModelReply,
) : LanguageModel {
    /** ADR 0029: like a text-only adapter, a fake with false fails a call that carries images. */
    override var acceptsImages: Boolean = true

    val requests: MutableList<ModelRequest> = CopyOnWriteArrayList()

    override fun complete(request: ModelRequest): ModelReply {
        requests += request
        if (!acceptsImages && request.messages.any { it is ModelMessage.User && it.images.isNotEmpty() }) throw ModelException.ImagesUnsupported()
        return script(request, requests.size)
    }

    companion object {
        fun replying(text: String) = FakeLanguageModel { _, _ -> ModelReply(text, emptyList(), ModelStop.END) }
    }
}

/** Every user gets [model]; [perUser] overrides it for some users (a user without a connection gets a NOT_CONFIGURED model). */
class FakeLanguageModels(private val model: LanguageModel, private val perUser: Map<UserId, LanguageModel> = emptyMap()) : LanguageModels {
    override fun forUser(userId: UserId): LanguageModel = perUser[userId] ?: model
}
