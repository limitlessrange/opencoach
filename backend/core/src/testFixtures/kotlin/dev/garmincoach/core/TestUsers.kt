package dev.garmincoach.core

import dev.garmincoach.core.model.UserId
/** The user existing single-user tests act as (the owner, id 1). */
val TEST_USER = UserId(1)

/** A second user, for the isolation tests of the in-memory fakes. */
val OTHER_USER = UserId(2)
