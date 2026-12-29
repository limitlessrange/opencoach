package dev.opencoach.app.persistence

import dev.opencoach.app.support.PersistenceTest
import dev.opencoach.app.support.TestDatabase
import dev.opencoach.app.support.testUser
import dev.opencoach.core.energy.AccentTheme
import dev.opencoach.core.energy.ColourMode
import dev.opencoach.core.energy.StartScreen
import dev.opencoach.core.energy.StoredDisplay
import dev.opencoach.core.model.UserId
import dev.opencoach.core.onboarding.ActiveFunctions
import dev.opencoach.core.onboarding.DefaultsFrom
import dev.opencoach.core.onboarding.FunctionName
import dev.opencoach.core.onboarding.StoredFunctions
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.context.annotation.Import
import org.springframework.dao.DataAccessException
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate
import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import java.util.concurrent.atomic.AtomicInteger

/** `energy_settings`, `user_display` and the Energie switch of V50 (ADR 0034 section 9) through their repositories, and the wipe's statements. */
@PersistenceTest
@Import(JdbcEnergySettingsRepository::class, JdbcDisplayRepository::class, JdbcFunctionsRepository::class)
class JdbcEnergyRepositoriesTest @Autowired constructor(
    private val settings: JdbcEnergySettingsRepository,
    private val display: JdbcDisplayRepository,
    private val functions: JdbcFunctionsRepository,
    private val db: TestDatabase,
    private val jdbc: JdbcTemplate,
    named: NamedParameterJdbcTemplate,
    clock: Clock,
) {
    /** The fixed test clock is 2026-03-15 10:00 UTC, so today's local date in the sync zone is 2026-03-15. */
    private val wipe = JdbcEnergyDataWipe(named, clock, ZoneId.of("Europe/Amsterdam"))

    private val t1 = Instant.parse("2026-12-06T10:00:00Z")
    private val t2 = Instant.parse("2026-12-08T10:00:00Z")

    /** Rows of the scoped user, read in the test's own transaction (what the repositories wrote is not committed). */
    private fun ownCount(table: String): Long =
        checkNotNull(jdbc.queryForObject("SELECT count(*) FROM $table WHERE user_id = ?", Long::class.java, testUser().value))

    /** Rows of another user, over the owner connection (committed data only: the test inserts them there). */
    private fun ownerCount(table: String, user: UserId): Long =
        checkNotNull(db.owner.queryForObject("SELECT count(*) FROM $table WHERE user_id = ?", Long::class.java, user.value))

    // ------------------------------------------------------------------------------------------------ the switch

    @Test
    fun `the Energie switch and its chosen flag round trip, and set marks only Energie`() {
        val row = StoredFunctions(
            ActiveFunctions(week = true, food = false, weight = false, energy = true), false, false, false, DefaultsFrom.PLAIN, t1, t1, energyChosen = true,
        )
        assertThat(functions.insertIfAbsent(testUser(), row)).isTrue()
        assertThat(functions.find(testUser())).isEqualTo(row)

        assertThat(functions.set(testUser(), FunctionName.ENERGY, false, t2)).isTrue()

        val after = checkNotNull(functions.find(testUser()))
        assertThat(after.active).isEqualTo(ActiveFunctions(week = true, food = false, weight = false, energy = false))
        assertThat(listOf(after.weekChosen, after.foodChosen, after.weightChosen, after.energyChosen)).containsExactly(false, false, false, true)
        assertThat(after.updatedAt).isEqualTo(t2)
    }

    // ------------------------------------------------------------------------------------------------ settings and consent

    @Test
    fun `no row means no consent and no settings`() {
        assertThat(settings.find(testUser())).isNull()
        assertThat(settings.saveSettings(testUser(), true, 30, false, t1)).describedAs("the consent comes first").isFalse()
        assertThat(settings.find(testUser())).isNull()
    }

    @Test
    fun `the first consent stores the version and the moment with the defaults`() {
        settings.acceptConsent(testUser(), "energie-1", t1)

        val row = checkNotNull(settings.find(testUser()))
        assertThat(row.consentVersion).isEqualTo("energie-1")
        assertThat(row.consentAt).isEqualTo(t1)
        assertThat(row.heartRateMedication).isNull()
        assertThat(row.threshold).isEqualTo(25)
        assertThat(row.questions).describedAs("the switch starts on").isTrue()
    }

    @Test
    fun `a second consent of the same version keeps the first moment and the settings, another version takes the new moment`() {
        settings.acceptConsent(testUser(), "energie-1", t1)
        assertThat(settings.saveSettings(testUser(), true, 40, false, t1)).isTrue()

        settings.acceptConsent(testUser(), "energie-1", t2)
        val same = checkNotNull(settings.find(testUser()))
        assertThat(same.consentAt).isEqualTo(t1)
        assertThat(same.heartRateMedication).isTrue()
        assertThat(same.threshold).isEqualTo(40)

        settings.acceptConsent(testUser(), "energie-2", t2)
        val next = checkNotNull(settings.find(testUser()))
        assertThat(next.consentVersion).isEqualTo("energie-2")
        assertThat(next.consentAt).isEqualTo(t2)
        assertThat(next.heartRateMedication).isTrue()
        assertThat(next.threshold).isEqualTo(40)
        assertThat(listOf(same.questions, next.questions)).describedAs("a consent keeps the switch").containsOnly(false)
    }

    @Test
    fun `saveSettings writes the medication answer, including null, the threshold and the questions switch, and keeps the consent`() {
        settings.acceptConsent(testUser(), "energie-1", t1)

        assertThat(settings.saveSettings(testUser(), false, 55, false, t2)).isTrue()
        assertThat(checkNotNull(settings.find(testUser())).heartRateMedication).isFalse()
        assertThat(checkNotNull(settings.find(testUser())).questions).isFalse()
        assertThat(settings.saveSettings(testUser(), null, 5, true, t2)).isTrue()

        val row = checkNotNull(settings.find(testUser()))
        assertThat(row.heartRateMedication).isNull()
        assertThat(row.threshold).isEqualTo(5)
        assertThat(row.questions).isTrue()
        assertThat(row.consentVersion).isEqualTo("energie-1")
        assertThat(row.consentAt).isEqualTo(t1)
        assertThat(row.updatedAt).isEqualTo(t2)
    }

    // ------------------------------------------------------------------------------------------------ display

    @Test
    fun `the display row is an upsert and the reset only touches an Energie start screen`() {
        assertThat(display.find(testUser())).isNull()
        display.resetEnergyStartScreen(testUser(), t1)
        assertThat(display.find(testUser())).describedAs("a reset creates nothing").isNull()

        display.save(testUser(), true, StartScreen.ENERGY, ColourMode.SYSTEM, AccentTheme.VOLT, t1)
        display.save(testUser(), true, StartScreen.ENERGY, ColourMode.DARK, AccentTheme.PULSE, t2)
        assertThat(ownCount("user_display")).isEqualTo(1)
        val round = checkNotNull(display.find(testUser()))
        assertThat(round).describedAs("all four fields round trip").isEqualTo(
            StoredDisplay(true, StartScreen.ENERGY, ColourMode.DARK, AccentTheme.PULSE, t2),
        )

        display.resetEnergyStartScreen(testUser(), t2)
        val reset = checkNotNull(display.find(testUser()))
        assertThat(reset.startScreen).isEqualTo(StartScreen.TODAY)
        assertThat(reset.largeText).describedAs("the large text stays").isTrue()
        assertThat(reset.colourMode).describedAs("the colour mode stays").isEqualTo(ColourMode.DARK)
        assertThat(reset.accent).describedAs("the accent stays").isEqualTo(AccentTheme.PULSE)

        display.save(testUser(), false, StartScreen.TODAY, ColourMode.SYSTEM, AccentTheme.VOLT, t1)
        display.resetEnergyStartScreen(testUser(), t2)
        assertThat(checkNotNull(display.find(testUser())).updatedAt).describedAs("a TODAY row is not touched").isEqualTo(t1)
    }

    // ------------------------------------------------------------------------------------------------ the wipe's statements

    @Test
    fun `the wipe deletes this user's Energie settings, nothing of another user, and keeps the display row`() {
        val other = newUser()
        settings.acceptConsent(testUser(), "energie-1", t1)
        display.save(testUser(), true, StartScreen.ENERGY, ColourMode.LIGHT, AccentTheme.FLARE, t1)
        db.owner.update("INSERT INTO energy_settings (user_id, consent_version, consent_at, updated_at) VALUES (?, 'energie-1', now(), now())", other.value)
        db.owner.update("INSERT INTO user_display (user_id, large_text, updated_at) VALUES (?, true, now())", other.value)

        wipe.deleteAll(testUser())

        assertThat(ownCount("energy_settings")).isZero()
        assertThat(ownCount("user_display")).describedAs("settings, not health data").isEqualTo(1)
        assertThat(ownerCount("energy_settings", other)).isEqualTo(1)
        assertThat(ownerCount("user_display", other)).isEqualTo(1)
        wipe.deleteAll(testUser())
    }

    @Test
    fun `the wipe removes the ENERGY_LOW ledger rows of earlier dates, keeps today's and the other push types (D12)`() {
        for ((type, subject, date) in listOf(
            Triple("WEEK", "2026-W11", "2026-03-14"),
            Triple("ENERGY_LOW", "low:2026-03-14", "2026-03-14"),
            Triple("ENERGY_LOW", "low:2026-03-15", "2026-03-15"),
            Triple("DAY_CHECK", "day:2026-03-14", "2026-03-14"),
            Triple("DAY_CHECK", "day:2026-03-15", "2026-03-15"),
        )) {
            jdbc.update(
                "INSERT INTO notification_sent (user_id, type, subject, sent_at, local_date) VALUES (?, ?, ?, now(), ?::date)",
                testUser().value, type, subject, date,
            )
        }

        wipe.deleteAll(testUser())

        assertThat(jdbc.queryForList("SELECT subject FROM notification_sent WHERE user_id = ? ORDER BY subject", String::class.java, testUser().value))
            .describedAs("the earlier T6 and T7 rows are gone; today's rows (the once-a-day memory) and the WEEK row stay")
            .containsExactly("2026-W11", "day:2026-03-15", "low:2026-03-15")
    }

    // ------------------------------------------------------------------------------------------------ isolation

    @Test
    fun `another user's rows are invisible to this user's scope`() {
        val other = newUser()
        db.owner.update("INSERT INTO energy_settings (user_id, consent_version, consent_at, updated_at) VALUES (?, 'energie-1', now(), now())", other.value)
        db.owner.update("INSERT INTO user_display (user_id, large_text, updated_at) VALUES (?, true, now())", other.value)

        assertThat(settings.find(other)).describedAs("owner scope, other user's settings").isNull()
        assertThat(display.find(other)).describedAs("owner scope, other user's display").isNull()
        assertThat(settings.saveSettings(other, true, 30, true, t1)).isFalse()
        // Last: a refused write aborts the test's transaction.
        assertThatThrownBy { settings.acceptConsent(other, "energie-1", t1) }.describedAs("the policy refuses a row for another user").isInstanceOf(DataAccessException::class.java)
    }

    private fun newUser() = UserId(
        checkNotNull(
            db.owner.queryForObject(
                "INSERT INTO app_user (username, password_hash, role, created_at) VALUES (?, 'h', 'USER', now()) RETURNING id",
                Long::class.java, "energy-other-${counter.incrementAndGet()}",
            ),
        ),
    )

    private companion object {
        val counter = AtomicInteger()
    }
}
