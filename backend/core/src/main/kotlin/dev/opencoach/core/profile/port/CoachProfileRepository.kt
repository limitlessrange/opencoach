package dev.opencoach.core.profile.port

import dev.opencoach.core.model.UserId
import dev.opencoach.core.profile.CoachProfile
import java.time.Instant

/** The read other features take: the coach profile without the right to change it (ADR 0045 section 7). */
interface CoachProfileQueries {
    fun find(userId: UserId): CoachProfile?
}

/** `coach_profile` (ADR 0021 section 5). One row per user; every call names the user (ADR 0019). */
interface CoachProfileRepository : CoachProfileQueries {
    /** Insert or replace every field except `setupDismissedAt` (set elsewhere, read-only here). */
    fun save(userId: UserId, profile: CoachProfile, now: Instant)

    /**
     * ADR 0021 R29.1: writes ONLY the [fields] (names from the chat's `update_profile` whitelist) of [profile] to the existing
     * row, in one UPDATE. Never `enabled` (the opt-in is the user's) and never a field the caller did not change, so an edit the
     * user made meanwhile is not overwritten. A field name outside the whitelist is ignored.
     */
    fun patch(userId: UserId, profile: CoachProfile, fields: Set<String>, now: Instant)

    /** Stores only the language (R5); creates the row with defaults when there is none. */
    fun saveLanguage(userId: UserId, language: String, now: Instant)
}
