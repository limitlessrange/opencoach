package dev.garmincoach.app.coach.model

import dev.garmincoach.core.coach.port.LanguageModel
import dev.garmincoach.core.coach.port.ModelException
import dev.garmincoach.core.coach.port.ModelReply
import dev.garmincoach.core.coach.port.ModelRequest
import dev.garmincoach.core.coach.port.ModelStatus

/** ADR 0021 section 1, provider `none`: status NOT_CONFIGURED; the planner runs FALLBACK. A user without a connection gets this (R16.4). */
object NotConfiguredLanguageModel : LanguageModel {
    override val status: ModelStatus = ModelStatus.NOT_CONFIGURED

    override fun complete(request: ModelRequest): ModelReply = throw ModelException.Rejected("No language model is configured")
}
