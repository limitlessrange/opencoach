package dev.garmincoach.core.model

/**
 * The user whose data a port or use case reads or writes: the database id of the user (ADR 0019 section 2). Passed
 * explicitly: `core` has no ambient or thread-local user. Always positive, so an id can never name another user's path
 * or a missing scope (tests and mocks use real ids, never arbitrary values).
 */
@JvmInline
value class UserId(val value: Long) {
    init {
        require(value > 0) { "A user id is positive" }
    }

    override fun toString(): String = value.toString()
}
