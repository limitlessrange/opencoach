package dev.opencoach.core.onboarding

import dev.opencoach.core.model.UserId
import dev.opencoach.core.onboarding.port.FunctionsRepository

/**
 * The [ActiveFunctions] the server applies for a user (ADR 0033 section 3.1, ruling E17): the stored row's switches when the functions are
 * fixed, else the live defaults of section 3.2 for the current mode and evidence, computed on every call and never written by a read (so the
 * server matches `GET /api/functions` with `fixed: false`). [ActiveFunctions.ALL_ON] is not a fallback for a missing row. One read per request or job.
 */
class ActiveFunctionsReader(private val functions: FunctionsRepository, private val defaults: FunctionDefaults) {
    fun read(userId: UserId): ActiveFunctions = functions.find(userId)?.active ?: defaults.compute(userId).active
}
