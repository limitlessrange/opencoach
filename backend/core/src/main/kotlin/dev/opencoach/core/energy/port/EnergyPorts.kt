package dev.opencoach.core.energy.port

import dev.opencoach.core.energy.AccentTheme
import dev.opencoach.core.energy.BatteryItem
import dev.opencoach.core.energy.ColourMode
import dev.opencoach.core.energy.CategoryIcon
import dev.opencoach.core.energy.EnergyMoment
import dev.opencoach.core.energy.AnsweredQuestion
import dev.opencoach.core.energy.FatigueCheck
import dev.opencoach.core.energy.NewQuestion
import dev.opencoach.core.energy.OwnCategory
import dev.opencoach.core.energy.QuestionStatus
import dev.opencoach.core.energy.StartScreen
import dev.opencoach.core.energy.ExerciseAndSwitch
import dev.opencoach.core.energy.StoredExercise
import dev.opencoach.core.energy.StoredBatteryDay
import dev.opencoach.core.energy.StoredDisplay
import dev.opencoach.core.energy.StoredEnergySettings
import dev.opencoach.core.energy.StoredQuestion
import dev.opencoach.core.model.UserId
import java.time.Instant
import java.time.LocalDate
import java.util.UUID

/** V50 `energy_settings` (ADR 0034 section 9). SQL only in the adapter; every call names the user (ADR 0019). */
interface EnergySettingsRepository : EnergySettingsQueries {
    /** The person's Energie write lock, held until the transaction ends: the one the log writes and the wipe take. Taken BEFORE the consent is read. */
    fun lockWrites(userId: UserId)

    /**
     * Stores [version] as the accepted consent. A row of the same version keeps its first `consent_at` (idempotent); a row of another
     * version, or no row, gets [at]. Medication and threshold are kept.
     */
    fun acceptConsent(userId: UserId, version: String, at: Instant)

    /** Sets medication, threshold and the questions switch on the user's existing row; false when there is none (the consent comes first). */
    fun saveSettings(userId: UserId, heartRateMedication: Boolean?, threshold: Int, questions: Boolean, at: Instant): Boolean

    /** Sets only the switch of something small (ADR 0035 section 12.7) on the user's existing row; false when there is none. */
    fun setExercises(userId: UserId, on: Boolean, at: Instant): Boolean
}

/** What other features read of the Energie settings (ADR 0045 §7 R1). */
interface EnergySettingsQueries {
    /** The user's row, or null (no consent, the defaults). */
    fun find(userId: UserId): StoredEnergySettings?
}

/** V50 `user_display` (ADR 0034 sections 1.3, 1.5, 9). Not health data: it survives the Energie wipe. */
interface DisplayRepository {
    /** The user's row, or null (the defaults: normal text, start screen TODAY). */
    fun find(userId: UserId): StoredDisplay?

    /** Upserts all four values. */
    fun save(userId: UserId, largeText: Boolean, startScreen: StartScreen, colourMode: ColourMode, accent: AccentTheme, at: Instant)

    /** Sets the start screen to TODAY where it is ENERGY; the large text is kept. No row, nothing to do. */
    fun resetEnergyStartScreen(userId: UserId, at: Instant)
}

/** V51 `energy_category` (ADR 0034 sections 4.4, 9). SQL only in the adapter; every call names the user (ADR 0019). */
interface EnergyCategoryRepository {
    /** Serialises the category and moment writes of one person (the limit of five, the unique name, archive versus delete). Held until the transaction ends. */
    fun lockWrites(userId: UserId)

    /** The person's active categories, oldest first. */
    fun listActive(userId: UserId): List<OwnCategory>

    /** One category of the person, archived ones included; null for an unknown id or another person's. */
    fun find(userId: UserId, id: Long): OwnCategory?

    /** True when an ACTIVE category (other than [exceptId]) has this name, compared case-insensitively. */
    fun activeNameExists(userId: UserId, name: String, exceptId: Long?): Boolean

    fun insert(userId: UserId, name: String, icon: CategoryIcon, at: Instant): OwnCategory

    /** Changes name and icon of an existing category; false when there is none. */
    fun update(userId: UserId, id: Long, name: String, icon: CategoryIcon, at: Instant): Boolean

    /** True when any moment of the person uses the category. */
    fun usedByMoments(userId: UserId, id: Long): Boolean

    /** Hides the category from the grid; an already archived one keeps its first `archived_at`. */
    fun archive(userId: UserId, id: Long, at: Instant)

    fun delete(userId: UserId, id: Long)
}

/** V51 `energy_moment` (ADR 0034 sections 4, 9). Idempotent writes on the id the client made. */
interface EnergyMomentRepository {
    fun find(userId: UserId, id: UUID): EnergyMoment?

    /** Create or update by id: a second call with the same id changes the one row, `question` included. `created_at` stays the first one. */
    fun upsert(userId: UserId, moment: EnergyMoment, at: Instant)

    /** Also when there is no such moment. */
    fun delete(userId: UserId, id: UUID)

    /** True when any moment of the person names [question] (ADR 0034 section 20.5). */
    fun namesQuestion(userId: UserId, question: UUID): Boolean
}

/**
 * V73 `energy_question` (ADR 0034 section 20.8). SQL only in the adapter; every call names the user (ADR 0019). What may be asked and what an answer or an
 * undo does is decided in core, under [lockWrites]. The kind, the times and the levels of a stored question never change.
 */
interface EnergyQuestionRepository {
    /** The Energie write lock of [EnergySettingsRepository.lockWrites]. */
    fun lockWrites(userId: UserId)

    /** Every stored question of [date], whatever became of it, by start. */
    fun questionsOn(userId: UserId, date: LocalDate): List<StoredQuestion>

    /** One question of the person with when somebody put it aside; null for an unknown id or another person's. */
    fun find(userId: UserId, id: UUID): AnsweredQuestion?

    /** Stores [question] as OPEN under [id]. A question of the person with the same kind and start stays as it is and nothing is stored. */
    fun insert(userId: UserId, id: UUID, question: NewQuestion, at: Instant)

    /** Sets what became of a question; also when there is none. */
    fun setStatus(userId: UserId, id: UUID, status: QuestionStatus, nothingAt: Instant?, at: Instant)
}

/** V51 `fatigue_check` (ADR 0034 sections 5, 9): one row per local date, the last answer wins. */
interface FatigueCheckRepository {
    fun upsert(userId: UserId, check: FatigueCheck)

    /** Also when there is no such check. */
    fun delete(userId: UserId, date: LocalDate)
}

/**
 * The Energie rows of one person (ADR 0034 section 2.3): `energy_settings`, `energy_question` (V73), `energy_exercise` (V75), `energy_moment`, `energy_category`, `fatigue_check` (the
 * last three arrive with V51), the battery tables (V53) and the T6 and T7 ledger rows (`notification_sent` types `ENERGY_LOW`, V52, and `DAY_CHECK`, V74). Never a Garmin table, `daily_progress`,
 * `user_display` or `large_text`. The caller owns the transaction.
 */
interface EnergyDataWipe {
    fun deleteAll(userId: UserId)
}

/**
 * V75 `energy_exercise` (ADR 0035 section 12.8): ONE row per person, the last offer of something small. SQL only in the adapter; every call names the user
 * (ADR 0019). What is offered and what a state does is decided in core ([dev.opencoach.core.energy.ExerciseRules]), under the Energie write lock.
 */
interface ExerciseRepository {
    /** The person's row, or null. */
    fun find(userId: UserId): StoredExercise?

    /**
     * The person's row AND the switch `energy_settings.exercises` in ONE statement (a read of the day takes both from one snapshot, so a `NEVER` in between
     * cannot show the block with the switch it replaced), or null without a row.
     */
    fun findWithSwitch(userId: UserId): ExerciseAndSwitch?

    /** Writes the row over the old one (no history); `updated_at` is [at]. */
    fun save(userId: UserId, row: StoredExercise, at: Instant)
}

/** V53 `energy_battery_day` and `energy_battery_answer` (ADR 0035 section 5.1): writes of one person's answers; idempotent upserts on the natural key. */
interface BatteryRepository {
    /** Serialises the person's writes (and the Energie wipe) on the consent row, so a clear and a save cannot interleave. */
    fun lockWrites(userId: UserId)

    /** The date's day row with its answers, or null when there is no day row. */
    fun find(userId: UserId, date: LocalDate): StoredBatteryDay?

    /** Creates or updates the day row ([overLimit] null = not answered); `created_at` stays the first one. Must come before the date's answers. */
    fun upsertDay(userId: UserId, date: LocalDate, overLimit: Boolean?, at: Instant)

    fun upsertAnswer(userId: UserId, date: LocalDate, item: BatteryItem, answer: Int, at: Instant)

    /** Also when there is no such answer. */
    fun deleteAnswer(userId: UserId, date: LocalDate, item: BatteryItem)

    /** Deletes the day row and, by the cascade, its answers; also when there is none. */
    fun deleteDay(userId: UserId, date: LocalDate)
}
