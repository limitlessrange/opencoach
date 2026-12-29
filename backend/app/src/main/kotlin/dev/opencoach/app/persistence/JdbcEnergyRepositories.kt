package dev.opencoach.app.persistence

import dev.opencoach.core.energy.AccentTheme
import dev.opencoach.core.energy.ColourMode
import dev.opencoach.core.energy.StartScreen
import dev.opencoach.core.energy.StoredDisplay
import dev.opencoach.core.energy.StoredEnergySettings
import dev.opencoach.core.model.UserId
import dev.opencoach.core.energy.port.DisplayRepository
import dev.opencoach.core.energy.port.EnergyDataWipe
import dev.opencoach.core.energy.port.EnergySettingsRepository
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate
import org.springframework.stereotype.Repository
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** `energy_settings` of V50 (ADR 0034 sections 2, 9). Every statement names `user_id` itself (ADR 0019). Nothing here logs a value. */
@Repository
class JdbcEnergySettingsRepository(private val jdbc: NamedParameterJdbcTemplate) : EnergySettingsRepository {

    override fun find(userId: UserId): StoredEnergySettings? = jdbc.query(
        "SELECT consent_version, consent_at, heart_rate_medication, threshold, updated_at, questions, exercises FROM energy_settings WHERE user_id = :userId",
        mapOf("userId" to userId.value),
    ) { rs, _ ->
        StoredEnergySettings(
            consentVersion = rs.getString("consent_version"),
            consentAt = rs.instantOrNull("consent_at"),
            heartRateMedication = rs.booleanOrNull("heart_rate_medication"),
            threshold = rs.getInt("threshold"),
            updatedAt = checkNotNull(rs.instantOrNull("updated_at")),
            questions = rs.getBoolean("questions"),
            exercises = rs.getBoolean("exercises"),
        )
    }.firstOrNull()

    override fun lockWrites(userId: UserId) = lockEnergyWrites(jdbc, userId)

    /** The same version keeps its first `consent_at` (the CASE), so two racing or repeated calls are one acceptance. */
    override fun acceptConsent(userId: UserId, version: String, at: Instant) {
        jdbc.update(
            """
            INSERT INTO energy_settings (user_id, consent_version, consent_at, updated_at) VALUES (:userId, :version, :at, :at)
            ON CONFLICT (user_id) DO UPDATE SET
                consent_at = CASE WHEN energy_settings.consent_version = EXCLUDED.consent_version THEN energy_settings.consent_at ELSE EXCLUDED.consent_at END,
                consent_version = EXCLUDED.consent_version,
                updated_at = EXCLUDED.updated_at
            """.trimIndent(),
            mapOf("userId" to userId.value, "version" to version, "at" to at.toUtc()),
        )
    }

    override fun saveSettings(userId: UserId, heartRateMedication: Boolean?, threshold: Int, questions: Boolean, at: Instant): Boolean = jdbc.update(
        "UPDATE energy_settings SET heart_rate_medication = :medication, threshold = :threshold, questions = :questions, updated_at = :at WHERE user_id = :userId",
        mapOf("userId" to userId.value, "medication" to heartRateMedication, "threshold" to threshold, "questions" to questions, "at" to at.toUtc()),
    ) > 0

    override fun setExercises(userId: UserId, on: Boolean, at: Instant): Boolean = jdbc.update(
        "UPDATE energy_settings SET exercises = :on, updated_at = :at WHERE user_id = :userId",
        mapOf("userId" to userId.value, "on" to on, "at" to at.toUtc()),
    ) > 0
}

/** `user_display` of V50 (ADR 0034 sections 1.3, 1.5, 9). Every statement names `user_id` itself (ADR 0019). */
@Repository
class JdbcDisplayRepository(private val jdbc: NamedParameterJdbcTemplate) : DisplayRepository {

    override fun find(userId: UserId): StoredDisplay? = jdbc.query(
        "SELECT large_text, start_screen, colour_mode, accent, updated_at FROM user_display WHERE user_id = :userId",
        mapOf("userId" to userId.value),
    ) { rs, _ ->
        StoredDisplay(
            rs.getBoolean("large_text"),
            StartScreen.valueOf(rs.getString("start_screen")),
            ColourMode.valueOf(rs.getString("colour_mode")),
            AccentTheme.valueOf(rs.getString("accent")),
            checkNotNull(rs.instantOrNull("updated_at")),
        )
    }.firstOrNull()

    override fun save(userId: UserId, largeText: Boolean, startScreen: StartScreen, colourMode: ColourMode, accent: AccentTheme, at: Instant) {
        jdbc.update(
            """
            INSERT INTO user_display (user_id, large_text, start_screen, colour_mode, accent, updated_at)
            VALUES (:userId, :largeText, :startScreen, :colourMode, :accent, :at)
            ON CONFLICT (user_id) DO UPDATE SET large_text = EXCLUDED.large_text, start_screen = EXCLUDED.start_screen,
                colour_mode = EXCLUDED.colour_mode, accent = EXCLUDED.accent, updated_at = EXCLUDED.updated_at
            """.trimIndent(),
            mapOf(
                "userId" to userId.value, "largeText" to largeText, "startScreen" to startScreen.name,
                "colourMode" to colourMode.name, "accent" to accent.name, "at" to at.toUtc(),
            ),
        )
    }

    override fun resetEnergyStartScreen(userId: UserId, at: Instant) {
        jdbc.update(
            "UPDATE user_display SET start_screen = 'TODAY', updated_at = :at WHERE user_id = :userId AND start_screen = 'ENERGY'",
            mapOf("userId" to userId.value, "at" to at.toUtc()),
        )
    }
}

/**
 * "Wis mijn energiegegevens" (ADR 0034 section 2.3): the DELETE statements of every Energie table of the person, in an order that respects the
 * foreign keys (moments before the categories they use), then the T6 and T7 ledger rows of EARLIER local dates (ruling D12: today's row stays, so a
 * wipe and a new consent on the same day cannot give a second T6 that day). The caller owns the transaction ([EnergyWipeService]).
 *
 * V51 (E4) added `energy_moment`, `energy_category` and `fatigue_check` to [ENERGY_DELETES], V73 `energy_question`. Each statement is a full literal so that
 * `SqlUserIdHygieneTest` can see that it names `user_id`. Never here: a Garmin table, `daily_progress`, `user_display` (the large text stays),
 * `notification_settings`. A bean of `NotificationConfiguration` (it needs the sync zone), not scanned.
 */
class JdbcEnergyDataWipe(
    private val jdbc: NamedParameterJdbcTemplate,
    private val clock: Clock,
    private val zone: ZoneId,
) : EnergyDataWipe {

    override fun deleteAll(userId: UserId) {
        val params = mapOf("userId" to userId.value)
        val today = LocalDate.now(clock.withZone(zone))
        // The same lock every Energie write takes (lockEnergyWrites), BEFORE any delete. A write takes it before it reads the consent, so one that
        // queued behind this wipe sees the consent gone once the wipe has committed and answers 409: nothing survives. No settings row: nothing to lock.
        lockEnergyWrites(jdbc, userId)
        for (statement in ENERGY_DELETES) jdbc.update(statement, params)
        jdbc.update(
            "DELETE FROM notification_sent WHERE user_id = :userId AND type = 'ENERGY_LOW' AND local_date < :today",
            params + ("today" to today),
        )
        // ADR 0035 section 11.6: the same for T7 (`day:<local date>`): today's row stays, so a wipe and a new consent on the day cannot give a second one
        jdbc.update(
            "DELETE FROM notification_sent WHERE user_id = :userId AND type = 'DAY_CHECK' AND local_date < :today",
            params + ("today" to today),
        )
    }

    companion object {
        /** The Energie tables to empty for one user. Order matters for foreign keys: children first. */
        val ENERGY_DELETES: List<String> = listOf(
            "DELETE FROM energy_battery_answer WHERE user_id = :userId",
            "DELETE FROM energy_battery_day WHERE user_id = :userId",
            "DELETE FROM energy_moment WHERE user_id = :userId",
            "DELETE FROM energy_question WHERE user_id = :userId",
            "DELETE FROM energy_exercise WHERE user_id = :userId",
            "DELETE FROM energy_category WHERE user_id = :userId",
            "DELETE FROM fatigue_check WHERE user_id = :userId",
            "DELETE FROM energy_settings WHERE user_id = :userId",
        )
    }
}
