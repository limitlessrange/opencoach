package dev.opencoach.core.profile

import dev.opencoach.core.model.UserId
import dev.opencoach.core.profile.port.CoachProfileQueries
import dev.opencoach.core.profile.port.CoachProfileRepository
import java.time.Instant

/**
 * The coach profile for the features that also change a part of it: the card a person taps (`coach`), the fixed sessions that follow a
 * workout (`builder`) and the language of the first draft (`planner`). The whole form goes through [CoachProfileService].
 */
class CoachProfiles(private val repository: CoachProfileRepository) : CoachProfileQueries by repository {
    /**
     * Writes only the [fields] of [updated] (ADR 0021 R29.1), or the whole profile when the person had none. [stored] is the profile the
     * caller read and changed, null for none; [updated] is already validated.
     */
    fun change(userId: UserId, stored: CoachProfile?, updated: CoachProfile, fields: Set<String>, now: Instant) {
        if (stored == null) repository.save(userId, updated, now) else repository.patch(userId, updated, fields, now)
    }

    /** Stores only the language (R5); creates the row with defaults when there is none. */
    fun saveLanguage(userId: UserId, language: String, now: Instant) = repository.saveLanguage(userId, language, now)
}
