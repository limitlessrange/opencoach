package dev.opencoach.app.coach.model

import dev.opencoach.core.shared.LanguageModel
import dev.opencoach.core.shared.ModelException
import dev.opencoach.core.shared.ModelReply
import dev.opencoach.core.shared.ModelRequest
import dev.opencoach.core.shared.ModelStatus

/** ADR 0021 section 1, provider `none`: status NOT_CONFIGURED; the planner runs FALLBACK. A user without a connection gets this (R16.4). */
object NotConfiguredLanguageModel : LanguageModel {
    override val status: ModelStatus = ModelStatus.NOT_CONFIGURED

    override fun complete(request: ModelRequest): ModelReply = throw ModelException.Rejected("No language model is configured")
}
