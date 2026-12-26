package dev.opencoach.app.persistence

import dev.opencoach.core.model.UserId

/**
 * Every database advisory lock of the app, in one place. The key of a per-user lock is `base + user id`; the bases lie a
 * billion apart so that no two namespaces meet. The VALUES are fixed: an old and a new server can run on one database at
 * the same time (a rolling update), so a base never changes and never gets reused. A new lock is a new entry here with
 * the next free base (35e9 and up; 26e9 was never taken, leave it); `AdvisoryLockTest` keeps the bases apart and the
 * rest of the main code from holding a base of its own.
 */
enum class AdvisoryLock(val base: Long) {
    /** The per-user limit of calendar feeds. */
    CALENDAR_FEEDS(21_000_000_000L),

    /** Replacing or unlinking the Mealie connection. */
    MEALIE(22_000_000_000L),

    /** Replacing or unlinking the model connection. */
    MODEL_CONNECTION(23_000_000_000L),

    /** The per-user limit of device calendar sources. */
    DEVICE_CALENDARS(24_000_000_000L),

    /** The coach's opening reply (only if the user has no message yet). */
    COACH_OPENING(25_000_000_000L),

    /** The daily note's write. */
    DAILY_NOTE(27_000_000_000L),

    /** The food copy. */
    FOOD_COPY(28_000_000_000L),

    /** The notification evaluation (ADR 0031 section 2). */
    NOTIFICATIONS(29_000_000_000L),

    /** The feedback send (ADR 0032 section 7). */
    FEEDBACK(30_000_000_000L),

    /** The saved meals. */
    SAVED_MEALS(31_000_000_000L),

    /** The journal's read-modify-write. */
    JOURNAL(32_000_000_000L),

    /** The first user: one lock for the whole table, no user id. */
    FIRST_USER(33_000_000_000L),

    /** The retention write and the job's deletes. */
    RETENTION(34_000_000_000L),
    ;

    /** The key of this lock for one user. */
    fun key(userId: Long): Long = base + userId

    fun key(userId: UserId): Long = key(userId.value)
}
