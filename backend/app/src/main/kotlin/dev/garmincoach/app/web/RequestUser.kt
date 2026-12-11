package dev.garmincoach.app.web

import dev.garmincoach.core.model.UserId
import jakarta.servlet.http.HttpServletRequest

/**
 * The user this request acts as (ADR 0019 section 2), set by [UserScopeFilter]; controllers pass it down to core.
 * Fails closed: a request that reaches a data endpoint without one is a wiring bug, never "everyone's data".
 */
internal fun HttpServletRequest.userId(): UserId =
    UserId(checkNotNull(SessionRequests.currentUser(this)) { "no current user on a data request" }.id)
