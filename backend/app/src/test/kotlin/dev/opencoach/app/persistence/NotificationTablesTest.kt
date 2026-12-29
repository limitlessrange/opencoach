package dev.opencoach.app.persistence

import dev.opencoach.app.config.UserScopeConfiguration
import dev.opencoach.app.scope.UserScope
import dev.opencoach.app.support.MutableClock
import dev.opencoach.app.support.PostgresTestContainer
import dev.opencoach.app.support.TestDatabase
import dev.opencoach.core.model.UserId
import dev.opencoach.core.notify.Feel
import dev.opencoach.core.notify.GarminHealth
import dev.opencoach.core.notify.PushType
import dev.opencoach.core.notify.SentPush
import dev.opencoach.core.notify.SessionEndedException
import dev.opencoach.core.notify.StoredNotificationSettings
import dev.opencoach.core.notify.WeighCadence
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase
import org.springframework.boot.jdbc.test.autoconfigure.JdbcTest
import org.springframework.context.annotation.Import
import org.springframework.dao.DataAccessException
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate
import org.springframework.transaction.PlatformTransactionManager
import org.springframework.transaction.annotation.Propagation
import org.springframework.transaction.annotation.Transactional
import org.springframework.transaction.support.TransactionTemplate
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

/**
 * V36 (ADR 0031 section 3) on a real Postgres through the app's DataSource: row-level security of the four tables, the
 * user-first keys (the same endpoint for two users is two devices), the ledger's once-per-subject key, the feel's checks and
 * its cascade with the activity, the partial settings writes, the planner's reads, and the notification advisory lock.
 */
@JdbcTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import(PostgresTestContainer::class, UserScopeConfiguration::class)
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class NotificationTablesTest @Autowired constructor(
    private val jdbc: JdbcTemplate,
    named: NamedParameterJdbcTemplate,
    private val postgres: TestDatabase,
    private val manager: PlatformTransactionManager,
) {
    private val settings = JdbcNotificationSettingsRepository(named)
    private val now = Instant.parse("2026-12-02T10:00:00Z")
    private val clock = MutableClock(now)
    private val devices = JdbcPushDeviceRepository(named, clock)
    private val ledger = JdbcNotificationLedger(named)
    private val feels = JdbcActivityFeelRepository(named)
    private val reads = JdbcNotificationReads(named, ZoneId.of("Europe/Amsterdam"))
    private var a = 0L
    private var b = 0L

    private fun user(name: String): Long = checkNotNull(
        postgres.owner.queryForObject(
            "INSERT INTO app_user (username, password_hash, role, created_at) VALUES (?, 'h', 'USER', now()) ON CONFLICT (username) DO UPDATE SET username = EXCLUDED.username RETURNING id",
            Long::class.java, name,
        ),
    )

    private fun activity(user: Long, id: Long, start: String?, local: String?, seconds: Double = 1800.0) = postgres.owner.update(
        """
        INSERT INTO activity (user_id, activity_id, type_key, start_time, start_time_local, duration_seconds, distance_meters, summary_raw, summary_synced_at)
        VALUES (?, ?, 'running', CAST(? AS timestamptz), CAST(? AS timestamp), ?, 5000, '{}', now())
        """.trimIndent(),
        user, id, start, local, seconds,
    )

    private fun count(table: String, user: Long): Long = checkNotNull(postgres.owner.queryForObject("SELECT count(*) FROM $table WHERE user_id = ?", Long::class.java, user))

    @BeforeEach
    fun setUp() {
        postgres.owner.execute("TRUNCATE notification_settings, push_subscription, notification_sent, activity_feel, activity, sync_run, garmin_connection CASCADE")
        a = user("notify-a")
        b = user("notify-b")
    }

    @Test
    fun `without a scope nothing is visible and nothing gets written, with a scope only the own rows of all four tables`() {
        activity(a, 1, "2026-12-01T08:00:00Z", "2026-12-01T09:00:00")
        UserScope.run(a) {
            settings.saveLanguage(UserId(a), "en", now)
            devices.upsert(UserId(a), "https://push.example/a", "k", "s", "Mac", null, null, now)
            ledger.record(UserId(a), listOf(SentPush(PushType.WORKOUT, "1", now, LocalDate.parse("2026-12-02"))))
            feels.save(UserId(a), 1, Feel.GOOD, null, now)
        }
        for (table in listOf("notification_settings", "push_subscription", "notification_sent", "activity_feel")) {
            assertThat(jdbc.queryForObject("SELECT count(*) FROM $table", Long::class.java)).describedAs("$table without a scope").isZero()
            assertThat(jdbc.update("DELETE FROM $table")).isZero()
            assertThat(UserScope.run(b) { jdbc.queryForObject("SELECT count(*) FROM $table", Long::class.java) }).describedAs("$table as B").isZero()
            assertThat(count(table, a)).describedAs(table).isEqualTo(1)
        }
        UserScope.run(b) {
            assertThat(settings.find(UserId(a))).describedAs("naming A does not show A's settings").isNull()
            assertThat(devices.all(UserId(a))).isEmpty()
            assertThat(ledger.all(UserId(a))).isEmpty()
            assertThat(feels.find(UserId(a), 1)).isNull()
            assertThatThrownBy { jdbc.update("INSERT INTO notification_sent (user_id, type, subject, sent_at, local_date) VALUES (?, 'WEEK', 'x', now(), current_date)", a) }
                .isInstanceOf(DataAccessException::class.java)
            assertThatThrownBy { jdbc.update("INSERT INTO push_subscription (user_id, endpoint, p256dh, auth, label, created_at) VALUES (?, 'https://x', 'k', 's', 'l', now())", a) }
                .isInstanceOf(DataAccessException::class.java)
        }
    }

    @Test
    fun `the same endpoint is one device per user, a second subscribe updates it, and two users each have their own`() {
        val first = UserScope.run(a) { devices.upsert(UserId(a), "https://push.example/shared", "k1", "s1", "Mac", "https://coach.example", null, now) }
        UserScope.run(a) { devices.update(UserId(a), first.id, enabled = false, label = null) }
        val again = UserScope.run(a) { devices.upsert(UserId(a), "https://push.example/shared", "k2", "s2", "iPhone", null, null, now.plusSeconds(60)) }
        val ofB = UserScope.run(b) { devices.upsert(UserId(b), "https://push.example/shared", "k3", "s3", "Pixel", null, null, now) }

        assertThat(again.id).isEqualTo(first.id)
        assertThat(again).matches { it.p256dh == "k2" && it.label == "iPhone" && it.enabled && it.createdAt == now && it.origin == null }
        assertThat(ofB.id).isNotEqualTo(first.id)
        assertThat(UserScope.run(a) { devices.update(UserId(a), ofB.id, enabled = false, label = "x") }).isNull()
        assertThat(UserScope.run(a) { devices.delete(UserId(a), ofB.id) }).isFalse()
        UserScope.run(a) {
            devices.markSuccess(UserId(a), first.id, now)
            devices.markFailure(UserId(a), first.id, now.plusSeconds(5))
        }
        assertThat(UserScope.run(a) { devices.find(UserId(a), first.id) }).matches { it?.lastSuccessAt == now && it.lastFailureAt == now.plusSeconds(5) }
        assertThat(UserScope.run(b) { devices.find(UserId(b), ofB.id) }).matches { it?.label == "Pixel" && it.lastSuccessAt == null }
        assertThatThrownBy { UserScope.run(a) { devices.upsert(UserId(a), "https://push.example/y", "k", "s", "x".repeat(81), null, null, now) } }
            .isInstanceOf(DataAccessException::class.java)
    }

    @Test
    fun `A3_3 a permanent failure turns the device off with its time, a label change keeps the failure, turning it on clears it`() {
        val device = UserScope.run(a) { devices.upsert(UserId(a), "https://push.example/d", "k", "s", "Mac", null, null, now) }
        UserScope.run(a) { devices.disable(UserId(a), device.id, now.plusSeconds(10)) }
        assertThat(UserScope.run(a) { devices.find(UserId(a), device.id) }).matches { it?.enabled == false && it.lastFailureAt == now.plusSeconds(10) }

        assertThat(UserScope.run(a) { devices.update(UserId(a), device.id, enabled = null, label = "Mac 2") })
            .matches { it?.enabled == false && it.lastFailureAt == now.plusSeconds(10) && it.label == "Mac 2" }
        assertThat(UserScope.run(a) { devices.update(UserId(a), device.id, enabled = false, label = null) }?.lastFailureAt).isEqualTo(now.plusSeconds(10))
        assertThat(UserScope.run(a) { devices.update(UserId(a), device.id, enabled = true, label = null) }).matches { it?.enabled == true && it.lastFailureAt == null }
        UserScope.run(a) { devices.markFailure(UserId(a), device.id, now.plusSeconds(20)) }
        assertThat(UserScope.run(a) { devices.update(UserId(a), device.id, enabled = true, label = null) }?.lastFailureAt)
            .describedAs("an enabled device keeps its passing failure").isEqualTo(now.plusSeconds(20))
        UserScope.run(b) { devices.disable(UserId(b), device.id, now) }
        assertThat(UserScope.run(a) { devices.find(UserId(a), device.id) }?.enabled).describedAs("B cannot turn A's device off").isTrue()
    }

    @Test
    fun `A4_2 re-subscribing a device the server turned off turns it on and clears its failure, an enabled device keeps its passing failure`() {
        val device = UserScope.run(a) { devices.upsert(UserId(a), "https://push.example/r", "k", "s", "Mac", null, null, now) }
        UserScope.run(a) { devices.disable(UserId(a), device.id, now.plusSeconds(10)) }

        val again = UserScope.run(a) { devices.upsert(UserId(a), "https://push.example/r", "k2", "s2", "Mac", null, null, now.plusSeconds(60)) }
        assertThat(again).matches { it.id == device.id && it.enabled && it.lastFailureAt == null && it.p256dh == "k2" }

        UserScope.run(a) { devices.markFailure(UserId(a), device.id, now.plusSeconds(120)) }
        val resting = UserScope.run(a) { devices.upsert(UserId(a), "https://push.example/r", "k3", "s3", "Mac", null, null, now.plusSeconds(180)) }
        assertThat(resting.lastFailureAt).describedAs("a re-subscribe does not skip a passing failure's rest").isEqualTo(now.plusSeconds(120))
    }

    private fun session(user: Long, token: String, expiresAt: Instant = now.plusSeconds(86_400)): Long = checkNotNull(
        postgres.owner.queryForObject(
            "INSERT INTO auth_session (user_id, token_sha256, client, created_at, last_used_at, expires_at) VALUES (?, ?, 'APP', now(), now(), ?) RETURNING id",
            Long::class.java, user, token.repeat(64), java.sql.Timestamp.from(expiresAt),
        ),
    )

    @Test
    fun `P5 a device is stored with its session, the same address from a second session moves, and a session that has ended is SessionEnded`() {
        postgres.owner.execute("DELETE FROM auth_session")
        val first = session(a, "a")
        val second = session(a, "b")
        val ofB = session(b, "c")
        val address = "https://relay.example/v1/push/${"0".repeat(64)}"

        val stored = UserScope.run(a) { devices.upsert(UserId(a), address, "k", "s", "iPhone", null, first, now) }
        assertThat(postgres.owner.queryForObject("SELECT session_id FROM push_subscription WHERE id = ?", Long::class.java, stored.id)).isEqualTo(first)

        val moved = UserScope.run(a) { devices.upsert(UserId(a), address, "k", "s", "iPhone", null, second, now.plusSeconds(60)) }
        assertThat(moved.id).describedAs("one device, not two").isEqualTo(stored.id)
        assertThat(postgres.owner.queryForObject("SELECT session_id FROM push_subscription WHERE id = ?", Long::class.java, stored.id)).isEqualTo(second)
        postgres.owner.update("DELETE FROM auth_session WHERE id = ?", first)
        assertThat(UserScope.run(a) { devices.all(UserId(a)) }).describedAs("the first session ending does not end a device that moved").hasSize(1)

        val twoPeople = UserScope.run(b) { devices.upsert(UserId(b), address, "k", "s", "iPhone", null, ofB, now) }
        assertThat(twoPeople.id).describedAs("two people on one phone: each their own row").isNotEqualTo(stored.id)
        assertThat(UserScope.run(a) { devices.all(UserId(a)) }.map { it.id }).containsExactly(stored.id)
        assertThat(UserScope.run(b) { devices.all(UserId(b)) }.map { it.id }).containsExactly(twoPeople.id)

        postgres.owner.update("DELETE FROM auth_session WHERE id = ?", second)
        assertThat(UserScope.run(a) { devices.all(UserId(a)) }).describedAs("the session's end deletes the device").isEmpty()
        assertThat(UserScope.run(b) { devices.all(UserId(b)) }).describedAs("and not the other person's").hasSize(1)

        assertThatThrownBy { UserScope.run(a) { devices.upsert(UserId(a), address, "k", "s", "iPhone", null, second, now) } }
            .describedAs("the login ended during the call: 401 in the web layer").isInstanceOf(SessionEndedException::class.java)
        assertThatThrownBy { UserScope.run(a) { devices.upsert(UserId(a), address, "k", "s", "iPhone", null, ofB, now) } }
            .describedAs("another person's session is no session of this person").isInstanceOf(SessionEndedException::class.java)
        assertThat(UserScope.run(a) { devices.all(UserId(a)) }).isEmpty()
    }

    @Test
    fun `P5 a device whose session has expired but is not deleted yet is not read, found or listed, with the injected clock`() {
        postgres.owner.execute("DELETE FROM auth_session")
        val live = session(a, "a", expiresAt = now.plusSeconds(3600))
        val browser = UserScope.run(a) { devices.upsert(UserId(a), "https://push.example/browser", "k", "s", "Mac", null, null, now) }
        val phone = UserScope.run(a) { devices.upsert(UserId(a), "https://relay.example/v1/push/${"1".repeat(64)}", "k", "s", "iPhone", null, live, now) }
        assertThat(UserScope.run(a) { devices.all(UserId(a)) }.map { it.id }).containsExactly(browser.id, phone.id)

        clock.now = now.plusSeconds(3599)
        assertThat(UserScope.run(a) { devices.all(UserId(a)) }.map { it.id }).describedAs("a second before the end").containsExactly(browser.id, phone.id)
        clock.now = now.plusSeconds(3600)
        assertThat(UserScope.run(a) { devices.all(UserId(a)) }.map { it.id }).describedAs("at the end: only the browser's device").containsExactly(browser.id)
        assertThat(UserScope.run(a) { devices.find(UserId(a), phone.id) }).describedAs("not found either").isNull()
        assertThat(UserScope.run(a) { devices.find(UserId(a), browser.id) }).isNotNull()
        assertThat(count("push_subscription", a)).describedAs("the row itself is still there until the session is deleted").isEqualTo(2)
    }

    @Test
    fun `P5 an update (PATCH) of a device whose session has expired finds nothing, a delete still removes it, a live device updates`() {
        postgres.owner.execute("DELETE FROM auth_session")
        val live = session(a, "a", expiresAt = now.plusSeconds(3600))
        val phone = UserScope.run(a) { devices.upsert(UserId(a), "https://relay.example/v1/push/${"2".repeat(64)}", "k", "s", "iPhone", null, live, now) }
        clock.now = now
        assertThat(UserScope.run(a) { devices.update(UserId(a), phone.id, enabled = null, label = "Nieuw") }?.label).isEqualTo("Nieuw")

        clock.now = now.plusSeconds(3600)
        assertThat(UserScope.run(a) { devices.update(UserId(a), phone.id, enabled = false, label = "Weer nieuw") }).describedAs("PATCH on an expired phone: 404").isNull()
        assertThat(postgres.owner.queryForMap("SELECT label, enabled FROM push_subscription WHERE id = ?", phone.id))
            .describedAs("and nothing was written").containsEntry("label", "Nieuw").containsEntry("enabled", true)
        assertThat(UserScope.run(a) { devices.delete(UserId(a), phone.id) }).describedAs("DELETE stays without the condition").isTrue()
    }

    @Test
    fun `P5 on a server with logins a relay device without a session is left out of list, find and update, browser rows stay, and without logins it stays`() {
        postgres.owner.execute("DELETE FROM auth_session")
        val prefix = "https://relay.example/v1/push/"
        val withoutLogins = JdbcPushDeviceRepository(NamedParameterJdbcTemplate(jdbc), clock, prefix, loginsOn = false)
        val withLogins = JdbcPushDeviceRepository(NamedParameterJdbcTemplate(jdbc), clock, prefix, loginsOn = true)
        clock.now = now
        val address = "$prefix${"3".repeat(64)}"
        val browser = UserScope.run(a) { withoutLogins.upsert(UserId(a), "https://push.example/browser", "k", "s", "Mac", null, null, now) }
        val phone = UserScope.run(a) { withoutLogins.upsert(UserId(a), address, "k", "s", "iPhone", null, null, now) }
        assertThat(UserScope.run(a) { withoutLogins.all(UserId(a)) }.map { it.id }).describedAs("no logins: both stay").containsExactly(browser.id, phone.id)

        // The logins are turned on: the phone has no session, so it finds itself gone; the browser's row does not change.
        assertThat(UserScope.run(a) { withLogins.all(UserId(a)) }.map { it.id }).containsExactly(browser.id)
        assertThat(UserScope.run(a) { withLogins.find(UserId(a), phone.id) }).describedAs("not found, so not sent to").isNull()
        assertThat(UserScope.run(a) { withLogins.find(UserId(a), browser.id) }).isNotNull()
        assertThat(UserScope.run(a) { withLogins.update(UserId(a), phone.id, enabled = null, label = "x") }).isNull()
        assertThat(UserScope.run(a) { withLogins.update(UserId(a), browser.id, enabled = null, label = "x") }).isNotNull()

        // The app registers again, now with a session: it is back, as the same device.
        val session = session(a, "d")
        val back = UserScope.run(a) { withLogins.upsert(UserId(a), address, "k", "s", "iPhone", null, session, now.plusSeconds(60)) }
        assertThat(back.id).isEqualTo(phone.id)
        assertThat(UserScope.run(a) { withLogins.all(UserId(a)) }.map { it.id }).containsExactly(browser.id, phone.id)

        // The same relay address on the other side of the switch: a server without a relay never calls anything a relay device.
        val noRelay = JdbcPushDeviceRepository(NamedParameterJdbcTemplate(jdbc), clock, relayEndpointPrefix = null, loginsOn = true)
        postgres.owner.update("UPDATE push_subscription SET session_id = NULL WHERE id = ?", phone.id)
        assertThat(UserScope.run(a) { noRelay.all(UserId(a)) }.map { it.id }).describedAs("no relay configured: nothing is a relay row").containsExactly(browser.id, phone.id)
    }

    @Test
    fun `A4_3 a settings save never writes paused_until, so it can neither lift nor set a pause`() {
        val values = StoredNotificationSettings(enabled = true, dailyCap = 2, language = "nl", pausedUntil = now.plusSeconds(999))
        UserScope.run(a) { settings.save(UserId(a), values, now) }
        assertThat(UserScope.run(a) { settings.find(UserId(a)) }?.pausedUntil).describedAs("a new row").isNull()

        UserScope.run(a) { settings.savePause(UserId(a), now.plusSeconds(3600), now) }
        UserScope.run(a) { settings.save(UserId(a), values.copy(pausedUntil = null, dailyCap = 3), now) }
        assertThat(UserScope.run(a) { settings.find(UserId(a)) }).matches { it?.pausedUntil == now.plusSeconds(3600) && it.dailyCap == 3 }
    }

    @Test
    fun `the ledger keeps one row per user, type and subject, the first one wins`() {
        val day = LocalDate.parse("2026-12-02")
        UserScope.run(a) {
            ledger.record(UserId(a), listOf(SentPush(PushType.WORKOUT, "1", now, day), SentPush(PushType.WORKOUT, "2", now, day)))
            ledger.record(UserId(a), listOf(SentPush(PushType.WORKOUT, "1", now.plusSeconds(3600), day)))
        }
        UserScope.run(b) { ledger.record(UserId(b), listOf(SentPush(PushType.WORKOUT, "1", now, day))) }

        assertThat(UserScope.run(a) { ledger.all(UserId(a)) }).containsExactly(SentPush(PushType.WORKOUT, "1", now, day), SentPush(PushType.WORKOUT, "2", now, day))
        assertThatThrownBy { postgres.owner.update("INSERT INTO notification_sent (user_id, type, subject, sent_at, local_date) VALUES (?, 'NAP', 'x', now(), current_date)", a) }
            .isInstanceOf(DataAccessException::class.java)
    }

    @Test
    fun `a claim that is given back deletes only that user's rows of that type and subject`() {
        val day = LocalDate.parse("2026-12-02")
        fun row(type: PushType, subject: String) = SentPush(type, subject, now, day)
        UserScope.run(a) { ledger.record(UserId(a), listOf(row(PushType.WORKOUT, "1"), row(PushType.WORKOUT, "2"), row(PushType.WORKOUT, "3"), row(PushType.WEEK, "1"))) }
        UserScope.run(b) { ledger.record(UserId(b), listOf(row(PushType.WORKOUT, "1"))) }

        UserScope.run(a) {
            ledger.release(UserId(a), listOf(row(PushType.WORKOUT, "1"), row(PushType.WORKOUT, "2")))
            ledger.release(UserId(a), emptyList())
        }

        assertThat(UserScope.run(a) { ledger.all(UserId(a)) }).containsExactlyInAnyOrder(row(PushType.WORKOUT, "3"), row(PushType.WEEK, "1"))
        assertThat(UserScope.run(b) { ledger.all(UserId(b)) }).containsExactly(row(PushType.WORKOUT, "1"))
    }

    @Test
    fun `the evaluation lock of a user is held until the end of the transaction and is not another user's`() {
        val template = TransactionTemplate(manager)
        val held = UserScope.run(a) {
            template.execute {
                ledger.lock(UserId(a))
                val other = postgres.owner.queryForObject("SELECT pg_try_advisory_lock(?)", Boolean::class.java, AdvisoryLock.NOTIFICATIONS.key(a))
                val otherUser = postgres.owner.queryForObject("SELECT pg_try_advisory_lock(?)", Boolean::class.java, AdvisoryLock.NOTIFICATIONS.key(b))
                postgres.owner.queryForObject("SELECT pg_advisory_unlock(?)", Boolean::class.java, AdvisoryLock.NOTIFICATIONS.key(b))
                other to otherUser
            }
        }
        assertThat(held).isEqualTo(false to true)
        assertThat(postgres.owner.queryForObject("SELECT pg_try_advisory_lock(?)", Boolean::class.java, AdvisoryLock.NOTIFICATIONS.key(a))).describedAs("released at commit").isTrue()
        postgres.owner.queryForObject("SELECT pg_advisory_unlock(?)", Boolean::class.java, AdvisoryLock.NOTIFICATIONS.key(a))
    }

    @Test
    fun `a full save decides in its one statement, absent keeps the stored dayCheck and energyLow, false on NULL stays NULL, false on a yes is no`() {
        val full = StoredNotificationSettings(
            enabled = true, workout = true, bodyCheck = true, garmin = true, week = false, weighCadence = WeighCadence.OFF,
            quietFrom = LocalTime.of(21, 30), quietTo = LocalTime.of(7, 0), dailyCap = 2, details = false, language = "nl",
        )
        UserScope.run(a) {
            settings.save(UserId(a), full.copy(dayCheck = false), now)
            assertThat(settings.find(UserId(a))?.dayCheck).describedAs("false without a row: not asked").isNull()
            settings.saveDayCheck(UserId(a), true, now)
            // a save built before the yes was given (it sends nothing about it) arrives after it
            settings.save(UserId(a), full.copy(dayCheck = null, energyLow = false), now)
            assertThat(settings.find(UserId(a))).describedAs("absent keeps the yes; energyLow was sent").matches { it?.dayCheck == true && it.energyLow == false }
            settings.save(UserId(a), full.copy(dayCheck = null, energyLow = null), now)
            assertThat(settings.find(UserId(a))?.energyLow).describedAs("energyLow absent keeps").isFalse()
            settings.save(UserId(a), full.copy(dayCheck = true, energyLow = true), now)
            settings.save(UserId(a), full.copy(dayCheck = false), now)
            assertThat(settings.find(UserId(a))?.dayCheck).describedAs("false on a yes is a real no").isFalse()
        }
        UserScope.run(b) {
            settings.savePause(UserId(b), now, now)
            settings.save(UserId(b), full.copy(dayCheck = false), now)
            assertThat(settings.find(UserId(b))?.dayCheck).describedAs("false on a row whose answer is NULL stays NULL").isNull()
        }
    }

    @Test
    fun `settings round trip, a language or pause write keeps the other values, and the checks hold`() {
        val full = StoredNotificationSettings(
            enabled = true, workout = false, bodyCheck = true, garmin = true, week = true, weighCadence = WeighCadence.BIWEEKLY,
            quietFrom = LocalTime.of(22, 0), quietTo = LocalTime.of(6, 30), dailyCap = 3, details = true, pausedUntil = null, language = "nl",
        )
        UserScope.run(a) {
            settings.save(UserId(a), full, now)
            settings.saveLanguage(UserId(a), "en", now)
            settings.savePause(UserId(a), now.plusSeconds(3600), now)
        }
        assertThat(UserScope.run(a) { settings.find(UserId(a)) }).isEqualTo(full.copy(language = "en", pausedUntil = now.plusSeconds(3600)))
        UserScope.run(b) { settings.savePause(UserId(b), now, now) }
        assertThat(UserScope.run(b) { settings.find(UserId(b)) }).describedAs("a pause alone leaves every other value at its default").isEqualTo(StoredNotificationSettings(pausedUntil = now))
        assertThatThrownBy { UserScope.run(a) { settings.save(UserId(a), full.copy(dailyCap = 4), now) } }.isInstanceOf(DataAccessException::class.java)
    }

    @Test
    fun `feels returns only the asking user's feels for the given ids`() {
        listOf(1L, 2L, 3L).forEach { activity(a, it, "2026-12-01T08:00:00Z", "2026-12-01T09:00:00") }
        activity(b, 1, "2026-12-01T08:00:00Z", "2026-12-01T09:00:00")
        UserScope.run(a) {
            feels.save(UserId(a), 1, Feel.HARD, "secret note", now)
            feels.save(UserId(a), 2, Feel.GOOD, null, now)
        }
        UserScope.run(b) { feels.save(UserId(b), 1, Feel.GOOD, null, now) }

        assertThat(UserScope.run(a) { feels.feels(UserId(a), listOf(1L, 3L, 99L)) }).describedAs("no feel for 3, none for an unknown id").isEqualTo(mapOf(1L to Feel.HARD))
        assertThat(UserScope.run(a) { feels.feels(UserId(a), listOf(1L, 2L)) }).isEqualTo(mapOf(1L to Feel.HARD, 2L to Feel.GOOD))
        assertThat(UserScope.run(b) { feels.feels(UserId(b), listOf(1L, 2L)) }).describedAs("B sees only B's feel").isEqualTo(mapOf(1L to Feel.GOOD))
        assertThat(UserScope.run(a) { feels.feels(UserId(a), emptyList()) }).isEmpty()
    }

    @Test
    fun `the feel needs an activity of its own user, keeps a note of at most 200 characters, and goes with its activity`() {
        activity(a, 1, "2026-12-01T08:00:00Z", "2026-12-01T09:00:00")
        activity(b, 2, "2026-12-01T08:00:00Z", "2026-12-01T09:00:00")
        UserScope.run(a) {
            feels.save(UserId(a), 1, Feel.HARD, "é".repeat(200), now)
            feels.save(UserId(a), 1, Feel.GOOD, null, now.plusSeconds(1))
        }
        assertThat(UserScope.run(a) { feels.find(UserId(a), 1) }).matches { it?.feel == Feel.GOOD && it.note == null && it.updatedAt == now.plusSeconds(1) }
        assertThatThrownBy { UserScope.run(a) { feels.save(UserId(a), 2, Feel.GOOD, null, now) } }.describedAs("B's activity").isInstanceOf(DataAccessException::class.java)
        assertThatThrownBy { UserScope.run(a) { feels.save(UserId(a), 1, Feel.GOOD, "x".repeat(201), now) } }.isInstanceOf(DataAccessException::class.java)

        postgres.owner.update("DELETE FROM activity WHERE user_id = ? AND activity_id = 1", a)
        assertThat(count("activity_feel", a)).isZero()
    }

    @Test
    fun `the planner reads the local date (Garmin's, else the sync zone's), the last stored run and attempt, and the rejection`() {
        activity(a, 1, "2026-12-01T23:30:00Z", null) // 00:30 on 2 December in Amsterdam
        activity(a, 2, "2026-11-20T08:00:00Z", "2026-11-20T09:00:00")
        activity(a, 3, null, null) // no date at all: never a candidate
        activity(b, 4, "2026-12-01T08:00:00Z", "2026-12-01T09:00:00")
        postgres.owner.update(
            """
            INSERT INTO sync_run (user_id, trigger, status, started_at, finished_at) VALUES
              (?, 'SCHEDULED', 'SUCCEEDED', '2026-12-01T06:00:00Z', '2026-12-01T06:05:00Z'),
              (?, 'SCHEDULED', 'PARTIAL', '2026-12-01T08:00:00Z', '2026-12-01T08:05:00Z'),
              (?, 'SCHEDULED', 'FAILED', '2026-12-01T10:00:00Z', '2026-12-01T10:01:00Z'),
              (?, 'MANUAL', 'RUNNING', '2026-12-01T12:00:00Z', NULL)
            """.trimIndent(),
            a, a, a, a,
        )
        postgres.owner.update("INSERT INTO garmin_connection (user_id, rejected_at, rejected_reason) VALUES (?, '2026-12-01T10:00:00Z', 'x')", a)

        UserScope.run(a) {
            assertThat(reads.activitiesSince(UserId(a), LocalDate.parse("2026-11-21")).map { it.id to it.startDate }).containsExactly(1L to LocalDate.parse("2026-12-02"))
            assertThat(reads.activitiesSince(UserId(a), LocalDate.parse("2026-01-01")).map { it.id }).containsExactly(2L, 1L)
            assertThat(reads.activityDate(UserId(a), 2)).isEqualTo(LocalDate.parse("2026-11-20"))
            assertThat(reads.activityDate(UserId(a), 4)).describedAs("B's activity").isNull()
            assertThat(reads.garminHealth(UserId(a))).isEqualTo(
                GarminHealth(Instant.parse("2026-12-01T10:00:00Z"), Instant.parse("2026-12-01T08:05:00Z"), Instant.parse("2026-12-01T10:00:00Z")),
            )
        }
        assertThat(UserScope.run(b) { reads.garminHealth(UserId(b)) }).isEqualTo(GarminHealth(null, null, null))
    }

    @Test
    fun `deleting a user removes their rows from the four tables only`() {
        activity(a, 1, "2026-12-01T08:00:00Z", "2026-12-01T09:00:00")
        activity(b, 1, "2026-12-01T08:00:00Z", "2026-12-01T09:00:00")
        for (u in listOf(a, b)) UserScope.run(u) {
            settings.saveLanguage(UserId(u), "nl", now)
            devices.upsert(UserId(u), "https://push.example/$u", "k", "s", "Mac", null, null, now)
            ledger.record(UserId(u), listOf(SentPush(PushType.WEEK, "2026-W49", now, LocalDate.parse("2026-12-06"))))
            feels.save(UserId(u), 1, Feel.GOOD, null, now)
        }
        postgres.owner.update("DELETE FROM app_user WHERE id = ?", a)
        for (table in listOf("notification_settings", "push_subscription", "notification_sent", "activity_feel")) {
            assertThat(count(table, a)).describedAs(table).isZero()
            assertThat(count(table, b)).describedAs(table).isEqualTo(1)
        }
    }
}
