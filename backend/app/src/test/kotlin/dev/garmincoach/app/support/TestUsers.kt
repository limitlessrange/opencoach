package dev.garmincoach.app.support

import dev.garmincoach.app.persistence.UserScope
import dev.garmincoach.core.model.UserId

/**
 * The user of the current [UserScope] as a [UserId], for the explicit user argument of port calls in tests (ADR 0019:
 * core and the repositories take the user explicitly). Inside [OwnerScopeExtension] that is the owner.
 */
fun testUser(): UserId = UserId(checkNotNull(UserScope.currentUserId()) { "Not inside a user scope: use OwnerScopeExtension or UserScope.run" })
