package dev.opencoach.app.persistence

import dev.opencoach.app.account.RoutesPut
import dev.opencoach.app.support.TestPostgres
import dev.opencoach.core.model.ActivityFile
import dev.opencoach.core.model.RawJson
import dev.opencoach.core.model.RoutePoint
import dev.opencoach.core.model.RouteStatus
import dev.opencoach.core.model.UserId
import org.assertj.core.api.Assertions.assertThat
import org.flywaydb.core.Flyway
import org.junit.jupiter.api.Test
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate
import org.springframework.jdbc.datasource.DataSourceTransactionManager
import org.springframework.jdbc.datasource.DriverManagerDataSource
import org.springframework.jdbc.datasource.SingleConnectionDataSource
import org.springframework.transaction.support.TransactionTemplate
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * ADR 0046 section 2.3 and 2.4 on the stores, over the owner connection (the RLS side is in `CrossUserIsolationTest`): the location keys never reach a
 * stored JSON, a route is stored cut, a person without a `route_settings` row stores none, and the switch (off, on, off again) does what the ADR says.
 */
class RoutePrivacyStoreTest {

    private val postgres = TestPostgres.newDatabase()
    private val owner = SingleConnectionDataSource(postgres.url, postgres.user, postgres.secret, true)
    private val jdbc = JdbcTemplate(owner).also {
        Flyway.configure().dataSource(DriverManagerDataSource(postgres.url, postgres.user, postgres.secret)).load().migrate()
    }
    private val now = Instant.parse("2026-12-22T12:00:00Z")
    private val named = NamedParameterJdbcTemplate(owner)
    private val activities = JdbcActivityRepository(named, Clock.fixed(now, ZoneOffset.UTC))
    private val routes = JdbcOwnRoutes(named, DataSourceTransactionManager(owner))
    private val anna = user("anna")
    private val bert = user("bert")
    private val t0 = Instant.parse("2026-03-10T08:00:00Z")
    private val metre = Math.toDegrees(1.0 / 6_371_000.0)

    private fun user(name: String): Long = checkNotNull(
        jdbc.queryForObject("INSERT INTO app_user (username, password_hash, role, created_at) VALUES (?, 'h', 'USER', now()) RETURNING id", Long::class.java, name),
    )

    /** [count] points 90 m apart going north at 2 m/s: 12 of them are 0 to 990 m, and the points at 270 m to 720 m (index 3 to 8) stay. */
    private fun route(count: Int) = List(count) { RoutePoint(t0.plusSeconds(it * 45L), 52.0 + it * 90 * metre, 5.0, 120, 2.5) }

    private fun summary(id: Long, raw: String = "{\"activityId\":$id}") = dev.opencoach.app.support.activitySummary(id).copy(raw = RawJson(raw))

    private fun newActivity(user: Long, id: Long) = activities.upsertSummaries(UserId(user), listOf(summary(id)))

    private fun file(id: Long, route: List<RoutePoint>) = ActivityFile(id, byteArrayOf(1, 2, 3), emptyList(), route)

    private fun status(user: Long, id: Long) = jdbc.queryForObject("SELECT route_status FROM activity WHERE user_id = ? AND activity_id = ?", String::class.java, user, id)

    private fun points(user: Long, id: Long) =
        checkNotNull(jdbc.queryForObject("SELECT count(*) FROM activity_route_point WHERE user_id = ? AND activity_id = ?", Int::class.java, user, id))

    private fun files(user: Long) = checkNotNull(jdbc.queryForObject("SELECT count(*) FROM activity_file WHERE user_id = ?", Int::class.java, user))

    private fun turn(user: Long, on: Boolean, confirmed: Boolean = true) = routes.put(user, on, confirmed, now)

    @Test
    fun `a new person has no row, and no row is off`() {
        assertThat(jdbc.queryForObject("SELECT count(*) FROM route_settings WHERE user_id = ?", Int::class.java, anna)).isZero()
        assertThat(routes.read(anna)).isFalse()
    }

    @Test
    fun `the points the decoder hands over are stored as they are and marked trimmed, none at all is NONE`() {
        turn(anna, true)
        newActivity(anna, 1)
        newActivity(anna, 2)

        // The decoder has cut them already (FitRouteDecoderAdapter, proven in RouteEndToEndTest): a second cut here would take another 200 m.
        activities.saveFile(UserId(anna), file(1, route(6)))
        activities.saveFile(UserId(anna), file(2, emptyList()))

        assertThat(status(anna, 1)).isEqualTo("DONE")
        assertThat(points(anna, 1)).isEqualTo(6)
        assertThat(jdbc.queryForObject("SELECT route_trimmed FROM activity WHERE user_id = ? AND activity_id = 1", Boolean::class.java, anna)).isTrue()
        assertThat(status(anna, 2)).isEqualTo("NONE")
        assertThat(points(anna, 2)).isZero()
    }

    @Test
    fun `a person without a row stores a file but no route, the status is OFF, also for the backfill`() {
        newActivity(anna, 1)

        activities.saveFile(UserId(anna), file(1, route(6)))

        assertThat(files(anna)).isEqualTo(1)
        assertThat(status(anna, 1)).isEqualTo("OFF")
        assertThat(points(anna, 1)).isZero()
        jdbc.update("UPDATE activity SET route_status = 'PENDING' WHERE user_id = ?", anna)
        activities.saveRoute(UserId(anna), 1, route(6))
        assertThat(status(anna, 1)).describedAs("a decode that ends after the switch-off keeps nothing").isEqualTo("OFF")
        assertThat(points(anna, 1)).isZero()
    }

    @Test
    fun `off on and off again - confirmation, removal of the points, OFF for DONE PENDING and FAILED, PENDING again where the file is`() {
        turn(anna, true)
        turn(bert, true)
        for (id in 1L..5L) newActivity(anna, id)
        newActivity(bert, 1)
        activities.saveFile(UserId(anna), file(1, route(6))) // DONE with a file
        activities.saveFile(UserId(anna), file(2, route(6))) // DONE, its file goes below
        activities.saveFile(UserId(anna), file(3, emptyList())) // NONE
        activities.markRoute(UserId(anna), 4, RouteStatus.FAILED)
        // 5 stays PENDING (no file yet)
        activities.saveFile(UserId(bert), file(1, route(6)))
        jdbc.update("DELETE FROM activity_file WHERE user_id = ? AND activity_id = 2", anna)

        assertThat(turn(anna, false, confirmed = false)).describedAs("off needs the yes").isEqualTo(RoutesPut.ConfirmRequired)
        assertThat(routes.read(anna)).isTrue()
        assertThat(points(anna, 1)).isEqualTo(6)

        assertThat(turn(anna, false)).isEqualTo(RoutesPut.Saved(false))
        assertThat(routes.read(anna)).isFalse()
        assertThat((1L..5L).map { status(anna, it) }).containsExactly("OFF", "OFF", "NONE", "OFF", "OFF")
        assertThat(jdbc.queryForObject("SELECT count(*) FROM activity_route_point WHERE user_id = ?", Int::class.java, anna)).isZero()
        assertThat(files(anna)).describedAs("the files stay until the night").isEqualTo(2)
        assertThat(points(bert, 1)).describedAs("another person's route is not touched").isEqualTo(6)
        assertThat(status(bert, 1)).isEqualTo("DONE")

        assertThat(turn(anna, true, confirmed = false)).describedAs("on needs no yes").isEqualTo(RoutesPut.Saved(true))
        assertThat((1L..5L).map { status(anna, it) })
            .describedAs("OFF becomes PENDING where the file is (1); 2 lost its file, 4 and 5 never had one, 3 was NONE and stays")
            .containsExactly("PENDING", "OFF", "NONE", "OFF", "OFF")
        assertThat(activities.pendingRouteIds(UserId(anna), 10)).containsExactly(1L)

        assertThat(turn(anna, false)).isEqualTo(RoutesPut.Saved(false))
        assertThat(status(anna, 1)).isEqualTo("OFF")
        assertThat(turn(anna, false, confirmed = false)).describedAs("asking for the state they are in changes nothing, and asks nothing").isEqualTo(RoutesPut.Saved(false))
    }

    @Test
    fun `the location keys never reach a stored summary or detail, at any depth, and the rest of the JSON stays`() {
        val raw = """{"activityId":1,"startLatitude":52.1,"startLongitude":5.2,"endLatitude":52.2,"endLongitude":5.3,"locationName":"Utrecht",
            "activityType":{"typeKey":"running"},"summaryDTO":{"startLatitude":52.1,"distance":5000.0,"minLongitudeX":1},
            "splitSummaries":[{"startLatitude":1.0,"splitType":"INTERVAL_ACTIVE"},{"endLongitude":2.0,"noteLATITUDE":3}],"description":"a run along the latitude"}"""
        activities.upsertSummaries(UserId(anna), listOf(summary(1, raw)))
        activities.saveDetail(UserId(anna), dev.opencoach.app.support.activityDetail(1).copy(raw = RawJson(raw)))
        // A re-sync (the conflict path) is stripped too.
        activities.upsertSummaries(UserId(anna), listOf(summary(1, raw)))

        for (column in listOf("summary_raw", "detail_raw")) {
            val stored = checkNotNull(jdbc.queryForObject("SELECT $column::text FROM activity WHERE user_id = ? AND activity_id = 1", String::class.java, anna))
            assertThat(stored.lowercase()).describedAs(column).doesNotContain("startlatitude", "endlongitude", "locationname", "minlongitudex", "notelatitude")
            assertThat(stored).describedAs(column).contains("\"typeKey\": \"running\"", "\"distance\": 5000.0", "INTERVAL_ACTIVE", "a run along the latitude")
        }
    }

    /** A route stored whole, as before ADR 0046: DONE and not trimmed. */
    private fun storeUncut(user: Long, id: Long, points: List<RoutePoint>) {
        jdbc.update("UPDATE activity SET route_status = 'DONE', route_trimmed = false WHERE user_id = ? AND activity_id = ?", user, id)
        points.forEachIndexed { i, p ->
            jdbc.update(
                "INSERT INTO activity_route_point (user_id, activity_id, seq, ts, lat, lon, bpm, speed_mps) VALUES (?, ?, ?, ?, ?, ?, 120, 2.5)",
                user, id, i, java.sql.Timestamp.from(p.timestamp), p.lat, p.lon,
            )
        }
    }

    @Test
    fun `the nightly cut leaves the route of a person whose routes are off alone, and takes the settings row before the activity row`() {
        newActivity(anna, 1)
        storeUncut(anna, 1, route(12))

        assertThat(activities.trimStoredRoute(UserId(anna), 1)).describedAs("no row: routes are off").isFalse()
        assertThat(points(anna, 1)).describedAs("it does not delete what the switch-off deletes").isEqualTo(12)

        // The switch-off, step by step on a connection of its own: it holds the settings row and has not touched the activities yet.
        turn(anna, true)
        val other = DriverManagerDataSource(postgres.url, postgres.user, postgres.secret)
        other.connection.use { off ->
            off.autoCommit = false
            off.prepareStatement("SELECT routes FROM route_settings WHERE user_id = $anna FOR UPDATE").use { it.execute() }
            val trimmer = Executors.newSingleThreadExecutor()
            try {
                val trimming = trimmer.submit<Boolean> {
                    TransactionTemplate(DataSourceTransactionManager(other)).execute {
                        JdbcActivityRepository(NamedParameterJdbcTemplate(other), Clock.fixed(now, ZoneOffset.UTC)).trimStoredRoute(UserId(anna), 1)
                    }
                }
                val waitUntil = System.nanoTime() + Duration.ofSeconds(15).toNanos()
                while (System.nanoTime() < waitUntil &&
                    jdbc.queryForObject("SELECT count(*) FROM pg_stat_activity WHERE wait_event_type = 'Lock' AND query LIKE '%FROM route_settings%'", Int::class.java) == 0
                ) Thread.sleep(50)
                assertThat(jdbc.queryForObject("SELECT count(*) FROM pg_stat_activity WHERE wait_event_type = 'Lock'", Int::class.java))
                    .describedAs("the cut waits for the settings row").isEqualTo(1)

                // With the settings row first, the cut holds no lock on the activity yet: the switch-off takes it at once (NOWAIT fails if the cut holds it).
                off.prepareStatement("SELECT activity_id FROM activity WHERE user_id = $anna FOR UPDATE NOWAIT").use { it.execute() }
                off.prepareStatement("DELETE FROM activity_route_point WHERE user_id = $anna").use { it.execute() }
                off.prepareStatement("UPDATE activity SET route_status = 'OFF', route_trimmed = false WHERE user_id = $anna").use { it.execute() }
                off.prepareStatement("UPDATE route_settings SET routes = false WHERE user_id = $anna").use { it.execute() }
                off.commit()

                assertThat(trimming.get(15, TimeUnit.SECONDS)).describedAs("routes are off when the cut gets its turn: it leaves the route alone").isFalse()
            } finally {
                trimmer.shutdownNow()
            }
        }

        assertThat(routes.read(anna)).isFalse()
        assertThat(status(anna, 1)).isEqualTo("OFF")
        assertThat(points(anna, 1)).isZero()
    }

    @Test
    fun `the nightly cut of a stored route happens once`() {
        turn(anna, true)
        newActivity(anna, 1)
        storeUncut(anna, 1, route(12))

        assertThat(activities.trimStoredRoute(UserId(anna), 1)).isTrue()
        assertThat(points(anna, 1)).describedAs("thinned points: the first two and the last two are the door").isEqualTo(4)
        assertThat(activities.trimStoredRoute(UserId(anna), 1)).describedAs("flagged, so not again").isFalse()
        assertThat(points(anna, 1)).isEqualTo(4)
        assertThat(status(anna, 1)).isEqualTo("DONE")
    }
}
