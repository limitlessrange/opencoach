package dev.opencoach.app.scheduling

import dev.opencoach.app.settings.RetentionProperties
import dev.opencoach.app.settings.SyncProperties
import dev.opencoach.app.garmin.FitRouteDecoderAdapter
import dev.opencoach.app.support.GpsRecord
import dev.opencoach.app.support.gpsFitFile
import dev.opencoach.app.persistence.JdbcDashboardInputs
import dev.opencoach.app.persistence.JdbcGarminRetention
import dev.opencoach.app.persistence.JdbcJournalQueries
import dev.opencoach.app.scope.UserScope
import dev.opencoach.app.support.ALL_DATA_TABLES
import dev.opencoach.app.support.OwnRowSeeder
import dev.opencoach.app.support.PostgresTestContainer
import dev.opencoach.app.support.TestDatabase
import dev.opencoach.app.support.truncateData
import dev.opencoach.core.model.DateRange
import dev.opencoach.core.model.UserId
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.test.context.TestConfiguration
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Import
import org.springframework.context.annotation.Primary
import java.sql.Timestamp
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

/**
 * ADR 0046 section 2.1 and 2.2 (#40), the real job through the app role (row-level security and `UserScope`) on a real schema. Today is 2026-12-22 in
 * UTC, so with 90 days the first day kept is 2026-09-23 (day 90), 2026-09-24 is day 89 and 2026-09-22 is day 91. The fit-file cutoff is 2026-12-21T12:00Z,
 * the failed one 2026-11-22T12:00Z.
 */
@SpringBootTest(
    properties = [
        "garmincoach.sync.zone=UTC",
        "garmincoach.sync.enabled=false",
        "garmincoach.sync.run-on-startup=false",
        "garmincoach.scheduling.enabled=false",
    ],
)
@Import(PostgresTestContainer::class, GarminDataRetentionEndToEndTest.TestBeans::class)
class GarminDataRetentionEndToEndTest {

    @TestConfiguration(proxyBeanMethods = false)
    class TestBeans {
        @Bean
        @Primary
        fun fixedClock(): Clock = Clock.fixed(NOW, ZoneOffset.UTC)
    }

    @Autowired lateinit var job: GarminDataRetention
    @Autowired lateinit var store: JdbcGarminRetention
    @Autowired lateinit var users: SyncUsers
    @Autowired lateinit var sync: SyncProperties
    @Autowired lateinit var postgres: TestDatabase
    @Autowired lateinit var dashboard: JdbcDashboardInputs
    @Autowired lateinit var journal: JdbcJournalQueries

    private val owner get() = postgres.owner
    private val today = LocalDate.parse("2026-12-22")

    @BeforeEach
    fun clean() {
        owner.update("DELETE FROM app_user WHERE username LIKE 'garmin-retention-%'")
        owner.truncateData(ALL_DATA_TABLES)
    }

    @AfterEach
    fun removePeople() {
        owner.update("DELETE FROM app_user WHERE username LIKE 'garmin-retention-%'")
    }

    /** [routes]: the person's switch (ADR 0046 section 2.3); a person with routes off loses every file the first night, so most tests have it on. */
    private fun person(name: String, disabled: Boolean = false, routes: Boolean? = true): Long = checkNotNull(
        owner.queryForObject(
            "INSERT INTO app_user (username, password_hash, role, created_at, disabled_at) VALUES (?, 'h', 'USER', now(), ${if (disabled) "now()" else "NULL"}) RETURNING id",
            Long::class.java, "garmin-retention-$name",
        ),
    ).also { id ->
        if (routes != null) owner.update("INSERT INTO route_settings (user_id, routes, updated_at) VALUES (?, ?, now())", id, routes)
    }

    private fun withoutKeys(block: () -> Unit) {
        owner.execute("SET session_replication_role = replica")
        try {
            block()
        } finally {
            owner.execute("SET session_replication_role = DEFAULT")
        }
    }

    private fun dayAgo(days: Long): LocalDate = today.minusDays(days)

    private fun noonOf(date: LocalDate): Instant = date.atStartOfDay(ZoneOffset.UTC).plusHours(12).toInstant()

    /** Puts every raw-carrying row of [user] on [date] with a raw value, so the job has something to clear or keep. */
    private fun place(user: Long, date: LocalDate) = withoutKeys {
        for (table in BY_DAY) owner.update("UPDATE $table SET calendar_date = ?, raw = '{\"k\":1}'::jsonb WHERE user_id = ?", date, user)
        for (table in BY_SYNCED_AT) owner.update("UPDATE $table SET synced_at = ?, raw = '{\"k\":1}'::jsonb WHERE user_id = ?", Timestamp.from(noonOf(date)), user)
        owner.update(
            "UPDATE activity SET start_time = ?, summary_raw = '{\"k\":1}'::jsonb, detail_raw = '{\"k\":1}'::jsonb, first_synced_at = ? WHERE user_id = ?",
            Timestamp.from(noonOf(date)), Timestamp.from(NOW), user,
        )
    }

    /** Everything of the row except the raw columns, per table: it must not change when the raw goes. */
    private fun withoutRaw(user: Long): Map<String, List<String?>> =
        (BY_DAY + BY_SYNCED_AT).associateWith { table ->
            owner.queryForList("SELECT (to_jsonb(t) - 'raw')::text FROM $table t WHERE user_id = ? ORDER BY 1", String::class.java, user)
        } + ("activity" to owner.queryForList("SELECT (to_jsonb(a) - 'summary_raw' - 'detail_raw')::text FROM activity a WHERE user_id = ? ORDER BY 1", String::class.java, user))

    private fun rawNull(user: Long): Map<String, Boolean> =
        (BY_DAY + BY_SYNCED_AT).associateWith { table ->
            checkNotNull(owner.queryForObject("SELECT bool_and(raw IS NULL) FROM $table WHERE user_id = ?", Boolean::class.java, user))
        } + ("activity" to checkNotNull(owner.queryForObject("SELECT bool_and(summary_raw IS NULL AND detail_raw IS NULL) FROM activity WHERE user_id = ?", Boolean::class.java, user)))

    private fun rawKept(user: Long): Map<String, Boolean> =
        (BY_DAY + BY_SYNCED_AT).associateWith { table ->
            checkNotNull(owner.queryForObject("SELECT bool_and(raw IS NOT NULL) FROM $table WHERE user_id = ?", Boolean::class.java, user))
        } + ("activity" to checkNotNull(owner.queryForObject("SELECT bool_and(summary_raw IS NOT NULL AND detail_raw IS NOT NULL) FROM activity WHERE user_id = ?", Boolean::class.java, user)))

    @Test
    fun `raw goes on day 91 and stays on day 89 and 90, in every table, for the person and a disabled one, never the other way round, and twice is once`() {
        // The seeder writes a row of every table, route_settings included: no row of ours.
        val anna = person("anna", routes = null)
        val bert = person("bert", disabled = true, routes = null)
        for (id in listOf(anna, bert)) assertThat(OwnRowSeeder(owner).seed(id)).isEmpty()
        val fileRowsBefore = owner.queryForObject("SELECT count(*) FROM activity_file", Int::class.java)

        for ((age, gone) in listOf(89L to false, 90L to false, 91L to true)) {
            place(anna, dayAgo(age))
            place(bert, dayAgo(if (gone) 89 else 91))
            val annaBefore = withoutRaw(anna)
            val bertBefore = withoutRaw(bert)

            val cleared = job.purge()

            val tables = BY_DAY.size + BY_SYNCED_AT.size + 1
            assertThat(cleared).describedAs("day $age: one row of every table is cleared (the other person's)").isEqualTo(tables)
            val annaState = if (gone) rawNull(anna) else rawKept(anna)
            val bertState = if (gone) rawKept(bert) else rawNull(bert)
            assertThat(annaState.filterValues { !it }).describedAs("day $age, anna, tables that are not as expected").isEmpty()
            assertThat(bertState.filterValues { !it }).describedAs("day $age, bert (disabled), tables that are not as expected").isEmpty()
            assertThat(withoutRaw(anna)).describedAs("day $age: nothing but raw changes").isEqualTo(annaBefore)
            assertThat(withoutRaw(bert)).isEqualTo(bertBefore)
            assertThat(job.purge()).describedAs("day $age: a second run finds nothing").isZero()
        }
        assertThat(owner.queryForObject("SELECT count(*) FROM activity_file", Int::class.java)).describedAs("seeded files wait for their decoders").isEqualTo(fileRowsBefore)
        assertThat(
            owner.queryForObject(
                "SELECT count(*) FROM sleep WHERE raw IS NOT NULL AND raw = '{}'::jsonb AND user_id = ?", Int::class.java, anna,
            ),
        ).describedAs("a cleared value is NULL, never {}").isZero()
    }

    @Test
    fun `an activity is dated by start_time, else first_synced_at, and one with neither is not touched`() {
        val anna = person("anna")
        withoutKeys {
            for ((id, start, first) in listOf(
                Triple(1L, "2026-09-22T23:59:59Z", null), Triple(2L, "2026-09-23T00:00:00Z", null),
                Triple(3L, null, "2026-09-22T12:00:00Z"), Triple(4L, null, "2026-09-24T12:00:00Z"), Triple(5L, null, null),
            )) {
                owner.update(
                    "INSERT INTO activity (user_id, activity_id, summary_raw, detail_raw, summary_synced_at, start_time, first_synced_at) " +
                        "VALUES (?, ?, '{\"k\":1}', '{\"k\":1}', now(), CAST(? AS timestamptz), CAST(? AS timestamptz))",
                    anna, id, start, first,
                )
            }
        }
        val statusesBefore = owner.queryForList("SELECT (to_jsonb(a) - 'summary_raw' - 'detail_raw')::text FROM activity a WHERE user_id = ? ORDER BY activity_id", String::class.java, anna)

        job.purge()

        val cleared = owner.queryForList("SELECT activity_id FROM activity WHERE user_id = ? AND summary_raw IS NULL AND detail_raw IS NULL ORDER BY 1", Long::class.java, anna)
        assertThat(cleared).describedAs("23:59:59 of day 91 and a first_synced_at of day 91 go; midnight of day 90, day 89 and an activity without a date stay").containsExactly(1L, 3L)
        assertThat(owner.queryForList("SELECT (to_jsonb(a) - 'summary_raw' - 'detail_raw')::text FROM activity a WHERE user_id = ? ORDER BY activity_id", String::class.java, anna))
            .describedAs("every status stays").isEqualTo(statusesBefore)
    }

    private fun activity(user: Long, id: Long, file: String, route: String, strength: String, storedAt: Instant?) {
        owner.update(
            // route_trimmed = true: these tests are about files and raw; a DONE route with no points that was not cut yet is the nightly cut's business.
            "INSERT INTO activity (user_id, activity_id, summary_raw, summary_synced_at, file_status, route_status, route_trimmed, strength_status, start_time) " +
                "VALUES (?, ?, '{\"k\":1}', now(), ?, ?, true, ?, ?)",
            user, id, file, route, strength, Timestamp.from(NOW),
        )
        if (storedAt != null) owner.update("INSERT INTO activity_file (user_id, activity_id, fit, stored_at) VALUES (?, ?, '\\x0102'::bytea, ?)", user, id, Timestamp.from(storedAt))
    }

    private fun files(user: Long): List<Long> = owner.queryForList("SELECT activity_id FROM activity_file WHERE user_id = ? ORDER BY 1", Long::class.java, user).filterNotNull()

    private fun ago(hours: Long): Instant = NOW.minusSeconds(hours * 3600)

    @Test
    fun `a finished file goes after a day, a failed one after 30, a pending one or one being decoded never, every status stays, and a second person with the same ids is not touched`() {
        val anna = person("anna")
        val bert = person("bert")
        withoutKeys {
            activity(anna, 1, "DONE", "DONE", "NONE", ago(25))
            activity(anna, 2, "DONE", "DONE", "NONE", ago(23))
            activity(anna, 3, "DONE", "PENDING", "DONE", ago(24 * 100))
            activity(anna, 4, "DONE", "DONE", "PENDING", ago(24 * 100))
            activity(anna, 5, "PENDING", "DONE", "DONE", ago(24 * 100))
            activity(anna, 6, "UNAVAILABLE", "NONE", "NONE", ago(24 * 100))
            activity(anna, 7, "DONE", "FAILED", "NONE", ago(24 * 12))
            activity(anna, 8, "DONE", "FAILED", "NONE", ago(24 * 30 + 1))
            activity(anna, 9, "DONE", "DONE", "FAILED", ago(24 * 30 - 1))
            activity(anna, 10, "DONE", "NONE", "FAILED", ago(24 * 31))
            activity(anna, 11, "DONE", "FAILED", "PENDING", ago(24 * 100))
            activity(anna, 12, "DONE", "DONE", "DONE", null)
            // Bert has the same ids; his file 1 is still being decoded by the route backfill.
            activity(bert, 1, "DONE", "PENDING", "NONE", ago(24 * 100))
            activity(bert, 2, "DONE", "DONE", "NONE", ago(24 * 100))
        }
        val activitiesBefore = owner.queryForList("SELECT (to_jsonb(a))::text FROM activity a ORDER BY user_id, activity_id", String::class.java)

        val removed = job.purge()

        assertThat(files(anna)).describedAs("kept: 23 hours, pending, pending, not downloaded, unavailable, failed 12 days, failed 29 days 23 hours, failed with a pending partner")
            .containsExactly(2L, 3L, 4L, 5L, 6L, 7L, 9L, 11L)
        assertThat(files(bert)).describedAs("bert 1 is PENDING (same id as anna's deleted 1), bert 2 is finished and old and goes").containsExactly(1L)
        assertThat(removed).describedAs("anna 1, 8 and 10, bert 2").isEqualTo(4)
        assertThat(owner.queryForList("SELECT (to_jsonb(a))::text FROM activity a ORDER BY user_id, activity_id", String::class.java))
            .describedAs("no status, no raw, nothing of any activity changes when its file goes").isEqualTo(activitiesBefore)
        assertThat(job.purge()).describedAs("twice is once").isZero()
    }

    @Test
    fun `0 keeps for ever, each of the three settings on its own`() {
        val anna = person("anna")
        withoutKeys {
            activity(anna, 1, "DONE", "DONE", "NONE", ago(24 * 5))
            activity(anna, 2, "DONE", "FAILED", "NONE", ago(24 * 60))
            owner.update("INSERT INTO sleep (user_id, calendar_date, raw, synced_at) VALUES (?, ?, '{\"k\":1}', now())", anna, dayAgo(400))
        }
        fun run(raw: Int, fit: Int, failed: Int) = GarminDataRetention(store, users, RetentionProperties(raw, fit, failed), sync, Clock.fixed(NOW, ZoneOffset.UTC)).purge()
        fun state() = Triple(files(anna), owner.queryForObject("SELECT raw IS NULL FROM sleep WHERE user_id = ?", Boolean::class.java, anna), 0)

        assertThat(run(0, 0, 0)).describedAs("all three 0: nothing at all").isZero()
        assertThat(state()).isEqualTo(Triple(listOf(1L, 2L), false, 0))
        assertThat(run(90, 0, 0)).describedAs("only the raw setting is on").isEqualTo(1)
        assertThat(state()).isEqualTo(Triple(listOf(1L, 2L), true, 0))
        owner.update("UPDATE sleep SET raw = '{\"k\":1}'")
        assertThat(run(0, 1, 0)).describedAs("only the finished file setting is on: the failed file and the raw stay").isEqualTo(1)
        assertThat(state()).isEqualTo(Triple(listOf(2L), false, 0))
        assertThat(run(0, 0, 30)).describedAs("only the failed file setting is on").isEqualTo(1)
        assertThat(state()).isEqualTo(Triple(emptyList<Long>(), false, 0))
    }

    @Test
    fun `with all three settings at 0 the files of a person with routes off still go the first night, whatever the route status, and nothing else does`() {
        val anna = person("anna", routes = false)
        val bert = person("bert", routes = true)
        val carol = person("carol", routes = null) // no row is off
        withoutKeys {
            activity(anna, 1, "DONE", "OFF", "NONE", ago(1))
            activity(anna, 2, "DONE", "OFF", "FAILED", ago(1))
            activity(anna, 3, "DONE", "NONE", "NONE", ago(24 * 100)) // a route cut to nothing: the status is not OFF
            activity(anna, 4, "DONE", "FAILED", "NONE", ago(1))
            activity(anna, 5, "DONE", "OFF", "PENDING", ago(1)) // strength still waits for this one
            activity(bert, 1, "DONE", "DONE", "NONE", ago(24 * 100))
            activity(bert, 2, "DONE", "NONE", "NONE", ago(24 * 100))
            activity(carol, 1, "DONE", "NONE", "NONE", ago(1))
            owner.update("INSERT INTO sleep (user_id, calendar_date, raw, synced_at) VALUES (?, ?, '{\"k\":1}', now())", anna, dayAgo(400))
        }

        val removed = GarminDataRetention(store, users, RetentionProperties(0, 0, 0), sync, Clock.fixed(NOW, ZoneOffset.UTC)).purge()

        assertThat(removed).isEqualTo(5)
        assertThat(files(anna)).describedAs("the file strength waits for stays").containsExactly(5L)
        assertThat(files(bert)).describedAs("routes on: nothing goes with every cutoff off").containsExactly(1L, 2L)
        assertThat(files(carol)).isEmpty()
        assertThat(owner.queryForObject("SELECT raw IS NULL FROM sleep WHERE user_id = ?", Boolean::class.java, anna)).isFalse()
    }

    @Test
    fun `the job as the app role takes the locations out and cuts the stored routes of every person with routes on, once, and leaves a person with routes off alone`() {
        val anna = person("anna")
        val bert = person("bert")
        val carol = person("carol", routes = null)
        val located = "{\"activityId\":1,\"startLatitude\":52.1,\"locationName\":\"Utrecht\",\"distance\":10.5}"
        for (user in listOf(anna, bert, carol)) {
            owner.update(
                "INSERT INTO activity (user_id, activity_id, summary_raw, detail_raw, summary_synced_at, file_status, route_status, route_trimmed, strength_status, start_time) " +
                    "VALUES (?, 1, CAST(? AS jsonb), CAST(? AS jsonb), now(), 'DONE', 'DONE', false, 'NONE', ?)",
                user, located, located, Timestamp.from(NOW),
            )
            repeat(12) { i ->
                owner.update(
                    "INSERT INTO activity_route_point (user_id, activity_id, seq, ts, lat, lon, bpm, speed_mps) VALUES (?, 1, ?, ?, ?, 5.0, 120, 2.5)",
                    user, i, Timestamp.from(NOW.plusSeconds(i * 45L)), 52.0 + i * 90 * METRE,
                )
            }
        }
        fun points(user: Long) = checkNotNull(owner.queryForObject("SELECT count(*) FROM activity_route_point WHERE user_id = ?", Int::class.java, user))
        fun summary(user: Long) = checkNotNull(owner.queryForObject("SELECT summary_raw::text FROM activity WHERE user_id = ?", String::class.java, user))

        val first = job.purge()

        assertThat(first).describedAs("three stripped activities (everyone's) and two cut routes (anna's and bert's)").isEqualTo(5)
        assertThat(listOf(points(anna), points(bert))).describedAs("12 points 90 m apart, no file: the first two and the last two are the door too, so the 4 between 360 m and 630 m stay").containsExactly(4, 4)
        for (user in listOf(anna, bert, carol)) {
            assertThat(summary(user)).describedAs("locations go for everyone").doesNotContain("atitude", "Utrecht").contains("\"distance\": 10.5")
            assertThat(owner.queryForObject("SELECT (detail_raw::text LIKE '%atitude%') FROM activity WHERE user_id = ?", Boolean::class.java, user)).isFalse()
        }
        assertThat(points(carol)).describedAs("no row is routes off: the route is not this job's to cut").isEqualTo(12)
        assertThat(job.purge()).describedAs("twice is once").isZero()
        assertThat(listOf(points(anna), points(bert), points(carol))).containsExactly(4, 4, 12)
    }

    @Test
    fun `as the app role a stored thinned route is cut from its FIT file, not from its thinned points, and another person's file and route are untouched`() {
        val anna = person("anna")
        val bert = person("bert")
        val eastMetre = 1.0 / (111_194.9266 * Math.cos(Math.toRadians(52.0)))
        // The ride: a wrong first fix 3 km east, then 300 records 4 m apart north from the door at 52.0, 5.0.
        val file = gpsFitFile(records = listOf(GpsRecord(52.0, 5.0 + 3_000 * eastMetre, 120)) + (0 until 300).map { GpsRecord(52.0 + it * 4.0 * METRE, 5.0, 120) })
        for (user in listOf(anna, bert)) {
            owner.update(
                "INSERT INTO activity (user_id, activity_id, summary_raw, summary_synced_at, file_status, route_status, route_trimmed, strength_status, start_time) " +
                    "VALUES (?, 1, '{}', now(), 'DONE', 'DONE', ?, 'NONE', ?)", user, user == bert, Timestamp.from(NOW),
            )
            // File stored now: younger than the one day of the age rule, so it is still there to compare.
            owner.update("INSERT INTO activity_file (user_id, activity_id, fit, stored_at) VALUES (?, 1, ?, ?)", user, file, Timestamp.from(NOW))
        }
        // anna: thinned to one point per 8 s as an earlier version stored it, a wrong fix 230 m east recorded twice, then the door itself, then 40 points of 80 m north.
        val thinned = listOf(Triple(0.0, 230.0, 0L), Triple(0.0, 230.0, 8L), Triple(0.0, 0.0, 16L)) + (1..40).map { Triple(it * 80.0, 0.0, 16L + it * 8) }
        thinned.forEachIndexed { i, (north, east, seconds) ->
            owner.update(
                "INSERT INTO activity_route_point (user_id, activity_id, seq, ts, lat, lon, bpm, speed_mps) VALUES (?, 1, ?, ?, ?, ?, 120, 10.0)",
                anna, i, Timestamp.from(NOW.plusSeconds(seconds)), 52.0 + north * METRE, 5.0 + east * eastMetre,
            )
        }
        repeat(12) { i ->
            owner.update(
                "INSERT INTO activity_route_point (user_id, activity_id, seq, ts, lat, lon, bpm, speed_mps) VALUES (?, 1, ?, ?, ?, 5.0, 120, 2.5)",
                bert, i, Timestamp.from(NOW.plusSeconds(i * 45L)), 52.0 + i * 90 * METRE,
            )
        }
        fun stamps(user: Long) = owner.queryForList("SELECT extract(epoch FROM ts)::bigint FROM activity_route_point WHERE user_id = ? ORDER BY seq", Long::class.java, user)

        job.purge()

        assertThat(stamps(anna)).describedAs("the decoder's cut of the file, which is not what cutting the thinned points gives")
            .isEqualTo(FitRouteDecoderAdapter.toCore(file).map { it.timestamp.epochSecond })
        val nearest = owner.query("SELECT lat, lon FROM activity_route_point WHERE user_id = ?", { rs, _ ->
            Math.hypot((rs.getDouble("lat") - 52.0) / METRE, (rs.getDouble("lon") - 5.0) / eastMetre)
        }, anna).min()
        assertThat(nearest).isGreaterThanOrEqualTo(200.0)
        assertThat(owner.queryForObject("SELECT route_trimmed FROM activity WHERE user_id = ?", Boolean::class.java, anna)).isTrue()
        assertThat(stamps(bert)).describedAs("another person's route is already cut and is left alone").hasSize(12)
        assertThat(owner.queryForObject("SELECT count(*) FROM activity_file WHERE user_id IN (?, ?)", Int::class.java, anna, bert)).describedAs("both files are younger than a day").isEqualTo(2)
    }

    @Test
    fun `one person loses at most 20 000 rows a night and the rest goes the next night`() {
        val anna = person("anna")
        owner.update(
            "INSERT INTO activity (user_id, activity_id, summary_raw, summary_synced_at, file_status, route_status, route_trimmed, strength_status) " +
                "SELECT CAST(? AS bigint), g, '{}', now(), 'DONE', 'DONE', true, 'NONE' FROM generate_series(1, 20050) g",
            anna,
        )
        owner.update("INSERT INTO activity_file (user_id, activity_id, fit, stored_at) SELECT CAST(? AS bigint), g, '\\x01'::bytea, TIMESTAMPTZ '2026-01-01 00:00+00' FROM generate_series(1, 20050) g", anna)

        assertThat(job.purge()).isEqualTo(JOB_LIMIT)
        assertThat(files(anna)).hasSize(50)
        assertThat(job.purge()).isEqualTo(50)
        assertThat(files(anna)).isEmpty()
    }

    @Test
    fun `the dashboard and the journal give the same answer before and after the job, from the columns and not from raw`() {
        val anna = person("anna")
        val old = dayAgo(120)
        val recent = dayAgo(3)
        for (day in listOf(old, recent)) {
            owner.update(
                "INSERT INTO sleep (user_id, calendar_date, sleep_seconds, score_overall, score_feedback, score_insight, raw, synced_at) " +
                    "VALUES (?, ?, 27000, 80, 'POSITIVE_RECOVERING', 'NONE', '{\"sleepScoreFeedback\":\"POSITIVE_RECOVERING\"}', now())",
                anna, day,
            )
            owner.update("INSERT INTO daily_summary (user_id, calendar_date, steps, resting_heart_rate, raw, synced_at) VALUES (?, ?, 9000, 51, '{\"k\":1}', now())", anna, day)
            owner.update("INSERT INTO hrv (user_id, calendar_date, last_night_avg, status, raw, synced_at) VALUES (?, ?, 55, 'BALANCED', '{\"k\":1}', now())", anna, day)
        }
        val ms = noonOf(recent).toEpochMilli()
        owner.update(
            "INSERT INTO daily_heart_rate (user_id, calendar_date, raw, synced_at) VALUES (?, ?, CAST(? AS jsonb), now())",
            anna, recent, """{"heartRateValues":[[$ms,60],[${ms + 120_000},62]]}""",
        )
        val range = DateRange(old, today)
        val from = noonOf(recent).minusSeconds(60)
        val to = noonOf(recent).plusSeconds(600)
        fun answers() = UserScope.run(anna) { dashboard.days(UserId(anna), range) to journal.heartRateSamples(UserId(anna), from, to) }

        val before = answers()
        assertThat(before.first.first { it.date == old }.sleepScoreFeedback).isEqualTo("POSITIVE_RECOVERING")
        assertThat(before.second).hasSize(2)

        assertThat(job.purge()).describedAs("the old day of sleep, daily_summary and hrv goes").isEqualTo(3)

        assertThat(owner.queryForObject("SELECT count(*) FROM sleep WHERE user_id = ? AND raw IS NULL", Int::class.java, anna)).isEqualTo(1)
        assertThat(answers()).isEqualTo(before)
    }

    private companion object {
        val NOW: Instant = Instant.parse("2026-12-22T12:00:00Z")
        const val JOB_LIMIT = 20_000
        val METRE = Math.toDegrees(1.0 / 6_371_000.0)
        val BY_DAY = listOf(
            "daily_summary", "sleep", "hrv", "body_battery", "stress", "vo2_max", "daily_heart_rate", "fitness_age",
            "weight_entry", "garmin_food_day", "food_entry",
        )
        val BY_SYNCED_AT = listOf("heart_rate_zones", "weight_goal")
    }
}
