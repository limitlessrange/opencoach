package dev.opencoach.app.persistence

import dev.opencoach.app.garmin.FitRouteDecoderAdapter
import dev.opencoach.app.scheduling.GarminRetentionPlan
import dev.opencoach.app.support.GpsRecord
import dev.opencoach.app.support.TestPostgres
import dev.opencoach.app.support.gpsFitFile
import dev.opencoach.core.model.UserId
import org.assertj.core.api.Assertions.assertThat
import org.flywaydb.core.Flyway
import org.junit.jupiter.api.Test
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate
import org.springframework.jdbc.datasource.DataSourceTransactionManager
import org.springframework.jdbc.datasource.DriverManagerDataSource
import org.springframework.jdbc.datasource.SingleConnectionDataSource
import org.springframework.transaction.PlatformTransactionManager
import org.springframework.transaction.TransactionDefinition
import org.springframework.transaction.TransactionStatus
import java.sql.DriverManager
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/** The statements of ADR 0046 section 2.1 and 2.2 over the owner connection: the batch is 200 rows to a transaction, and the budget is the person's. */
class JdbcGarminRetentionTest {

    private val postgres = TestPostgres.newDatabase()
    private val owner = SingleConnectionDataSource(postgres.url, postgres.user, postgres.secret, true)
    private val jdbc = JdbcTemplate(owner).also {
        Flyway.configure().dataSource(DriverManagerDataSource(postgres.url, postgres.user, postgres.secret)).load().migrate()
    }
    private val commits = AtomicInteger()
    private val manager = object : PlatformTransactionManager {
        private val delegate = DataSourceTransactionManager(owner)
        override fun getTransaction(definition: TransactionDefinition?): TransactionStatus = delegate.getTransaction(definition)
        override fun commit(status: TransactionStatus) {
            commits.incrementAndGet()
            delegate.commit(status)
        }
        override fun rollback(status: TransactionStatus) = delegate.rollback(status)
    }
    private val activities = JdbcActivityRepository(NamedParameterJdbcTemplate(owner), Clock.fixed(Instant.parse("2026-12-22T01:00:00Z"), ZoneOffset.UTC))
    private val store = JdbcGarminRetention(NamedParameterJdbcTemplate(owner), manager, activities, FitRouteDecoderAdapter())
    private val anna = user("anna")
    private val bert = user("bert")

    private fun user(name: String): Long = checkNotNull(
        jdbc.queryForObject("INSERT INTO app_user (username, password_hash, role, created_at) VALUES (?, 'h', 'USER', now()) RETURNING id", Long::class.java, name),
    )

    private val plan = GarminRetentionPlan(
        rawBeforeDate = LocalDate.parse("2026-09-23"), rawBefore = Instant.parse("2026-09-23T00:00:00Z"),
        fitFileBefore = Instant.parse("2026-12-21T12:00:00Z"), failedFitFileBefore = Instant.parse("2026-11-22T12:00:00Z"),
        batchSize = 200, maxRows = 20_000,
    )

    private fun finishedFiles(user: Long, count: Int) {
        jdbc.update(
            "INSERT INTO activity (user_id, activity_id, summary_raw, summary_synced_at, file_status, route_status, route_trimmed, strength_status) " +
                "SELECT CAST(? AS bigint), g, '{}', now(), 'DONE', 'DONE', true, 'NONE' FROM generate_series(1, ?) g", user, count,
        )
        jdbc.update("INSERT INTO activity_file (user_id, activity_id, fit, stored_at) SELECT CAST(? AS bigint), g, '\\x01'::bytea, TIMESTAMPTZ '2026-01-01 00:00+00' FROM generate_series(1, ?) g", user, count)
    }

    private fun files(user: Long) = checkNotNull(jdbc.queryForObject("SELECT count(*) FROM activity_file WHERE user_id = ?", Int::class.java, user))

    @Test
    fun `files go 200 to a transaction, only the person's, and every activity row stays`() {
        routesOn(anna) // routes on: only the age rule deletes (a person with routes off loses every finished file the first night)
        routesOn(bert)
        finishedFiles(anna, 450)
        finishedFiles(bert, 30)

        val result = store.purge(anna, plan.copy(failedFitFileBefore = null, rawBeforeDate = null, rawBefore = null))

        assertThat(result.filesDeleted).isEqualTo(450)
        assertThat(commits.get()).describedAs("200 + 200 + 50: three transactions, and one for the look at the files of a routes-off person (it finds routes on)")
            .isEqualTo(4)
        assertThat(files(anna)).isZero()
        assertThat(files(bert)).describedAs("another person's files are not touched").isEqualTo(30)
        assertThat(jdbc.queryForObject("SELECT count(*) FROM activity WHERE user_id = ?", Int::class.java, anna)).isEqualTo(450)
    }

    @Test
    fun `raw of a table goes 200 rows to a transaction too, and the budget is shared by files and raw`() {
        finishedFiles(anna, 250)
        jdbc.update(
            "INSERT INTO daily_summary (user_id, calendar_date, raw, synced_at) SELECT CAST(? AS bigint), DATE '2020-01-01' + g, '{\"k\":1}', now() FROM generate_series(1, 300) g", anna,
        )

        val result = store.purge(anna, plan.copy(maxRows = 400))

        assertThat(result.filesDeleted).isEqualTo(250)
        assertThat(result.rawCleared).describedAs("the 150 left of the budget of 400").isEqualTo(150)
        assertThat(jdbc.queryForObject("SELECT count(*) FROM daily_summary WHERE raw IS NULL", Int::class.java)).isEqualTo(150)
        assertThat(store.purge(anna, plan).rawCleared).describedAs("the next night clears the rest").isEqualTo(150)
        assertThat(store.purge(anna, plan).total).isZero()
    }

    @Test
    fun `a table that fails ends only itself, the tables after it (activity last) are still cleared, and the counts are reported`() {
        finishedFiles(anna, 3)
        for (table in listOf("daily_summary", "hrv", "stress")) {
            jdbc.update("INSERT INTO $table (user_id, calendar_date, raw, synced_at) VALUES (?, '2020-01-01', '{\"k\":1}', now())", anna)
        }
        jdbc.update("UPDATE activity SET start_time = TIMESTAMPTZ '2020-01-01 00:00+00' WHERE user_id = ?", anna)
        jdbc.execute("CREATE FUNCTION fail_hrv() RETURNS trigger AS 'BEGIN RAISE EXCEPTION ''boom''; END' LANGUAGE plpgsql")
        jdbc.execute("CREATE TRIGGER fail_hrv BEFORE UPDATE ON hrv FOR EACH ROW EXECUTE FUNCTION fail_hrv()")

        val result = store.purge(anna, plan)

        assertThat(result.partsFailed).isEqualTo(1)
        assertThat(result.filesDeleted).isEqualTo(3)
        assertThat(result.rawCleared).describedAs("daily_summary before, stress and the 3 activities after the failing table").isEqualTo(5)
        assertThat(jdbc.queryForObject("SELECT count(*) FROM hrv WHERE raw IS NOT NULL", Int::class.java)).isEqualTo(1)
        assertThat(jdbc.queryForObject("SELECT count(*) FROM activity WHERE user_id = ? AND summary_raw IS NULL", Int::class.java, anna)).isEqualTo(3)
        assertThat(jdbc.queryForObject("SELECT count(*) FROM stress WHERE raw IS NULL", Int::class.java)).isEqualTo(1)
    }

    private val noCutoffs = plan.copy(fitFileBefore = null, failedFitFileBefore = null, rawBeforeDate = null, rawBefore = null)
    private val metre = Math.toDegrees(1.0 / 6_371_000.0)

    private fun activityWithFile(user: Long, id: Long, route: String, strength: String, trimmed: Boolean = true) {
        jdbc.update(
            "INSERT INTO activity (user_id, activity_id, summary_raw, summary_synced_at, file_status, route_status, route_trimmed, strength_status) " +
                "VALUES (?, ?, '{}', now(), 'DONE', ?, ?, ?)", user, id, route, trimmed, strength,
        )
        jdbc.update("INSERT INTO activity_file (user_id, activity_id, fit, stored_at) VALUES (?, ?, '\\x01'::bytea, now())", user, id)
    }

    /** 12 points 90 m apart (0 to 990 m, so 4 stay when cut from the points: the first two and the last two are the door), stored whole, with a file that does not decode. */
    private fun storedRoute(user: Long, id: Long, trimmed: Boolean = false) {
        activityWithFile(user, id, "DONE", "NONE", trimmed)
        repeat(12) { i ->
            jdbc.update(
                "INSERT INTO activity_route_point (user_id, activity_id, seq, ts, lat, lon, bpm, speed_mps) " +
                    "VALUES (?, ?, ?, TIMESTAMPTZ '2026-03-10 08:00+00' + make_interval(secs => ?), ?, 5.0, 120, 2.5)",
                user, id, i, i * 45.0, 52.0 + i * 90 * metre,
            )
        }
    }

    private fun points(user: Long, id: Long) =
        checkNotNull(jdbc.queryForObject("SELECT count(*) FROM activity_route_point WHERE user_id = ? AND activity_id = ?", Int::class.java, user, id))

    private fun routesOn(user: Long) = jdbc.update("INSERT INTO route_settings (user_id, routes, updated_at) VALUES (?, true, now())", user)

    @Test
    fun `with routes off the file goes with every cutoff off, whatever the route status (OFF, NONE, FAILED), but not while strength waits`() {
        activityWithFile(anna, 1, "OFF", "NONE")
        activityWithFile(anna, 2, "NONE", "FAILED")
        activityWithFile(anna, 3, "OFF", "PENDING")
        activityWithFile(anna, 4, "DONE", "NONE")
        activityWithFile(anna, 5, "FAILED", "NONE")
        activityWithFile(anna, 6, "NONE", "NONE")
        activityWithFile(bert, 1, "OFF", "NONE")
        routesOn(bert)
        // anna has no row, which is off; once she has a row with false the same holds

        val result = store.purge(anna, noCutoffs)

        assertThat(result.filesDeleted).isEqualTo(5)
        assertThat(jdbc.queryForList("SELECT activity_id FROM activity_file WHERE user_id = ? ORDER BY activity_id", Long::class.java, anna)).containsExactly(3L)
        assertThat(files(bert)).describedAs("another person's file is not touched").isEqualTo(1)
        assertThat(jdbc.queryForList("SELECT route_status FROM activity WHERE user_id = ? ORDER BY activity_id", String::class.java, anna))
            .describedAs("statuses stay").containsExactly("OFF", "NONE", "OFF", "DONE", "FAILED", "NONE")
    }

    @Test
    fun `with routes on no file goes for the routes, whatever the route status, when every cutoff is off`() {
        routesOn(anna)
        activityWithFile(anna, 1, "OFF", "NONE")
        activityWithFile(anna, 2, "NONE", "NONE")
        activityWithFile(anna, 3, "FAILED", "NONE")
        activityWithFile(anna, 4, "DONE", "NONE")

        val result = store.purge(anna, noCutoffs)

        assertThat(result.filesDeleted).isZero()
        assertThat(files(anna)).isEqualTo(4)
    }

    @Test
    fun `a person with a row set to false is off too`() {
        jdbc.update("INSERT INTO route_settings (user_id, routes, updated_at) VALUES (?, false, now())", anna)
        activityWithFile(anna, 1, "NONE", "NONE")

        assertThat(store.purge(anna, noCutoffs).filesDeleted).isEqualTo(1)
    }

    @Test
    fun `a file is not deleted by a run that read the setting just before the person turned routes on`() {
        jdbc.update("INSERT INTO route_settings (user_id, routes, updated_at) VALUES (?, false, now())", anna)
        activityWithFile(anna, 1, "OFF", "NONE")
        val side = JdbcTemplate(DriverManagerDataSource(postgres.url, postgres.user, postgres.secret))
        val turningOn = DriverManager.getConnection(postgres.url, postgres.user, postgres.secret)
        turningOn.autoCommit = false
        try {
            // What JdbcOwnRoutes does: the settings row first, then the activities.
            turningOn.createStatement().use { it.execute("SELECT 1 FROM route_settings WHERE user_id = $anna FOR UPDATE") }
            // `owner` is one connection: from here to `get` only the purge thread uses it.
            val run = CompletableFuture.supplyAsync { store.purge(anna, noCutoffs) }
            val deadline = System.nanoTime() + Duration.ofSeconds(20).toNanos()
            var waiting = false
            while (!waiting && System.nanoTime() < deadline) {
                waiting = checkNotNull(side.queryForObject("SELECT count(*) FROM pg_stat_activity WHERE datname = current_database() AND wait_event_type = 'Lock'", Int::class.java)) > 0
                if (!waiting) Thread.sleep(50)
            }
            assertThat(waiting).describedAs("the delete waits for the row the switch holds").isTrue()
            turningOn.createStatement().use { it.execute("UPDATE route_settings SET routes = true WHERE user_id = $anna") }
            turningOn.createStatement().use { it.execute("UPDATE activity SET route_status = 'PENDING' WHERE user_id = $anna AND activity_id = 1") }
            turningOn.commit()

            assertThat(run.get(30, TimeUnit.SECONDS).filesDeleted).isZero()
        } finally {
            turningOn.close()
        }
        assertThat(files(anna)).describedAs("the file the backfill now has to decode is still there").isEqualTo(1)
    }

    @Test
    fun `the location keys are taken out of stored JSON, a row that only mentions one is left, a second run finds nothing, and another person's rows are not touched`() {
        val located = "{\"activityId\":1,\"startLatitude\":52.1,\"locationName\":\"Utrecht\",\"summaryDTO\":{\"endLongitude\":5.1,\"distance\":10.5}}"
        for ((user, id) in listOf(anna to 1L, anna to 2L, anna to 3L, bert to 1L)) {
            jdbc.update("INSERT INTO activity (user_id, activity_id, summary_raw, summary_synced_at) VALUES (?, ?, ?::jsonb, now())", user, id, if (id == 3L) "{\"d\":\"latitude\"}" else located)
        }
        jdbc.update("UPDATE activity SET detail_raw = '{\"splitSummaries\":[{\"startLongitude\":1,\"k\":2}]}'::jsonb WHERE user_id = ? AND activity_id = 2", anna)

        val first = store.purge(anna, noCutoffs)

        assertThat(first.locationsStripped).isEqualTo(2)
        fun stored(user: Long, id: Long, column: String) = jdbc.queryForObject("SELECT $column::text FROM activity WHERE user_id = ? AND activity_id = ?", String::class.java, user, id)
        assertThat(stored(anna, 1, "summary_raw")).doesNotContain("atitude", "locationName", "ongitude").contains("\"distance\": 10.5")
        assertThat(stored(anna, 2, "detail_raw")).doesNotContain("ongitude").contains("\"k\": 2")
        assertThat(stored(anna, 3, "summary_raw")).isEqualTo("{\"d\": \"latitude\"}")
        assertThat(stored(bert, 1, "summary_raw")).contains("startLatitude")
        assertThat(store.purge(anna, noCutoffs).locationsStripped).isZero()
    }

    @Test
    fun `stored routes are cut once, whatever the number of nights`() {
        routesOn(anna)
        routesOn(bert)
        storedRoute(anna, 1)
        storedRoute(anna, 2)
        storedRoute(anna, 3, trimmed = true)
        storedRoute(bert, 1)

        val first = store.purge(anna, noCutoffs)

        assertThat(first.routesTrimmed).isEqualTo(2)
        assertThat(listOf(1L, 2L, 3L).map { points(anna, it) }).containsExactly(4, 4, 12)
        assertThat(points(bert, 1)).describedAs("another person's route is not cut").isEqualTo(12)
        assertThat(store.purge(anna, noCutoffs).routesTrimmed).describedAs("twice is once").isZero()
        assertThat(listOf(1L, 2L, 3L).map { points(anna, it) }).containsExactly(4, 4, 12)
        assertThat(jdbc.queryForObject("SELECT count(*) FROM activity WHERE user_id = ? AND route_trimmed AND route_status = 'DONE'", Int::class.java, anna)).isEqualTo(3)
    }

    @Test
    fun `a route too short once cut becomes NONE with no points`() {
        routesOn(anna)
        storedRoute(anna, 1)
        jdbc.update("DELETE FROM activity_route_point WHERE user_id = ? AND seq >= 5", anna) // 0 to 360 m

        assertThat(store.purge(anna, noCutoffs).routesTrimmed).isEqualTo(1)

        assertThat(points(anna, 1)).isZero()
        assertThat(jdbc.queryForObject("SELECT route_status FROM activity WHERE user_id = ? AND activity_id = 1", String::class.java, anna)).isEqualTo("NONE")
    }

    @Test
    fun `each route is cut in a transaction of its own, and one that fails is counted while the ones after it are cut the same night`() {
        routesOn(anna)
        storedRoute(anna, 1)
        storedRoute(anna, 2)
        storedRoute(anna, 3)
        jdbc.execute("CREATE FUNCTION fail_two() RETURNS trigger AS 'BEGIN IF NEW.activity_id = 2 THEN RAISE EXCEPTION ''boom''; END IF; RETURN NEW; END' LANGUAGE plpgsql")
        jdbc.execute("CREATE TRIGGER fail_two BEFORE UPDATE ON activity FOR EACH ROW EXECUTE FUNCTION fail_two()")

        val result = store.purge(anna, noCutoffs)

        assertThat(result.partsFailed).isEqualTo(1)
        assertThat(result.routesTrimmed).describedAs("routes 1 and 3 are cut and committed, 2 failed alone").isEqualTo(2)
        assertThat(listOf(1L, 2L, 3L).map { points(anna, it) }).containsExactly(4, 12, 4)
        jdbc.execute("DROP TRIGGER fail_two ON activity")
        assertThat(store.purge(anna, noCutoffs).routesTrimmed).describedAs("the next night finds route 2 again").isEqualTo(1)
        assertThat(listOf(1L, 2L, 3L).map { points(anna, it) }).containsExactly(4, 4, 4)
    }

    @Test
    fun `a row whose location keys cannot be taken out is counted and the rows after it are stripped the same night`() {
        val located = "{\"startLatitude\":52.1,\"distance\":1}"
        for (id in 1L..3L) jdbc.update("INSERT INTO activity (user_id, activity_id, summary_raw, summary_synced_at) VALUES (?, ?, ?::jsonb, now())", anna, id, located)
        jdbc.execute("CREATE FUNCTION fail_two() RETURNS trigger AS 'BEGIN IF NEW.activity_id = 2 THEN RAISE EXCEPTION ''boom''; END IF; RETURN NEW; END' LANGUAGE plpgsql")
        jdbc.execute("CREATE TRIGGER fail_two BEFORE UPDATE ON activity FOR EACH ROW EXECUTE FUNCTION fail_two()")

        val result = store.purge(anna, noCutoffs)

        assertThat(result.partsFailed).isEqualTo(1)
        assertThat(result.locationsStripped).isEqualTo(2)
        assertThat(jdbc.queryForList("SELECT activity_id FROM activity WHERE user_id = ? AND summary_raw::text LIKE '%atitude%'", Long::class.java, anna)).containsExactly(2L)
    }

    private val everyFileGoes = noCutoffs.copy(fitFileBefore = Instant.parse("2100-01-01T00:00:00Z"), failedFitFileBefore = Instant.parse("2100-01-01T00:00:00Z"))
    private val eastMetre = 1.0 / (111_194.9266 * Math.cos(Math.toRadians(52.0)))

    /** The ride: the first record is a wrong fix 3 km east, then 300 records one second and 4 m apart north from the door at 52.0, 5.0. */
    private fun rideFile(): ByteArray =
        gpsFitFile(records = listOf(GpsRecord(52.0, 5.0 + 3_000 * eastMetre, 120)) + (0 until 300).map { GpsRecord(52.0 + it * 4.0 * metre, 5.0, 120) })

    /**
     * The route as an earlier version stored it, thinned to one point per 8 s with speeds up to 10 m/s (so hops up to 30 m/s are believed): a wrong first fix
     * 230 m east of the door ([twice]: recorded twice), the door itself, then 40 points 80 m apart north.
     */
    private fun thinnedStored(user: Long, id: Long, file: ByteArray?, twice: Boolean = false) {
        jdbc.update(
            "INSERT INTO activity (user_id, activity_id, summary_raw, summary_synced_at, file_status, route_status, route_trimmed, strength_status) " +
                "VALUES (?, ?, '{}', now(), 'DONE', 'DONE', false, 'NONE')", user, id,
        )
        if (file != null) jdbc.update("INSERT INTO activity_file (user_id, activity_id, fit, stored_at) VALUES (?, ?, ?, now())", user, id, file)
        val route = listOfNotNull(Triple(0.0, 230.0, 0L), if (twice) Triple(0.0, 230.0, 8L) else null, Triple(0.0, 0.0, 16L)) +
            (1..40).map { Triple(it * 80.0, 0.0, 16L + it * 8) }
        route.forEachIndexed { i, (north, east, seconds) ->
            jdbc.update(
                "INSERT INTO activity_route_point (user_id, activity_id, seq, ts, lat, lon, bpm, speed_mps) " +
                    "VALUES (?, ?, ?, TIMESTAMPTZ '2026-03-10 08:00+00' + make_interval(secs => ?), ?, ?, 120, 10.0)",
                user, id, i, seconds.toDouble(), 52.0 + north * metre, 5.0 + east * eastMetre,
            )
        }
    }

    /** The metres from the door at 52.0, 5.0 of the stored point nearest to it. */
    private fun nearestToDoor(user: Long, id: Long): Double = jdbc.query(
        "SELECT lat, lon FROM activity_route_point WHERE user_id = ? AND activity_id = ?", { rs, _ ->
            Math.hypot((rs.getDouble("lat") - 52.0) / metre, (rs.getDouble("lon") - 5.0) / eastMetre)
        }, user, id,
    ).min()

    private fun route(user: Long, id: Long) = jdbc.queryForMap("SELECT route_status, route_trimmed FROM activity WHERE user_id = ? AND activity_id = ?", user, id)

    @Test
    fun `an old thinned route with a wrong first fix is cut from its file before the file goes, and keeps nothing within 200 m of the true door`() {
        routesOn(anna)
        val file = rideFile()
        thinnedStored(anna, 1, file, twice = true)
        assertThat(nearestToDoor(anna, 1)).describedAs("before the night the stored points hold the door itself").isLessThan(1.0)

        val result = store.purge(anna, everyFileGoes)

        assertThat(result.routesTrimmed).isEqualTo(1)
        assertThat(nearestToDoor(anna, 1)).isGreaterThanOrEqualTo(200.0)
        assertThat(jdbc.queryForList("SELECT extract(epoch FROM ts)::bigint FROM activity_route_point WHERE user_id = ? ORDER BY seq", Long::class.java, anna))
            .describedAs("what is stored is the decoder's cut of the file, not a cut of the stored points")
            .isEqualTo(FitRouteDecoderAdapter.toCore(file).map { it.timestamp.epochSecond })
        assertThat(route(anna, 1)).containsEntry("route_status", "DONE").containsEntry("route_trimmed", true)
        assertThat(result.filesDeleted).describedAs("the file goes after the cut, in the same night").isEqualTo(1)
        assertThat(files(anna)).isZero()
    }

    @Test
    fun `a stored route without a file is cut from its points with the first two and the last two as the door`() {
        routesOn(anna)
        thinnedStored(anna, 1, file = null)
        assertThat(nearestToDoor(anna, 1)).isLessThan(1.0)

        assertThat(store.purge(anna, everyFileGoes).routesTrimmed).isEqualTo(1)

        assertThat(nearestToDoor(anna, 1)).describedAs("the wrong fix and the door are both the door").isGreaterThanOrEqualTo(200.0)
        assertThat(route(anna, 1)).containsEntry("route_status", "DONE").containsEntry("route_trimmed", true)
    }

    @Test
    fun `a file that does not decode leaves the cut of the stored points, and then the file goes the same night`() {
        routesOn(anna)
        storedRoute(anna, 1)

        val result = store.purge(anna, everyFileGoes)

        assertThat(result.routesTrimmed).isEqualTo(1)
        assertThat(points(anna, 1)).isEqualTo(4)
        assertThat(result.filesDeleted).isEqualTo(1)
        assertThat(result.partsFailed).describedAs("a corrupt file is no failure of the job").isZero()
    }

    @Test
    fun `no file of any kind goes while its route is DONE and not cut yet, and the cap of decodes a night lets the rest wait`() {
        routesOn(anna)
        val file = rideFile()
        for (id in 1L..5L) {
            thinnedStored(anna, id, file)
        }
        jdbc.update("UPDATE activity SET strength_status = 'FAILED' WHERE user_id = ? AND activity_id = 5", anna)

        val none = store.purge(anna, everyFileGoes.copy(routeFileCuts = 0))
        assertThat(none.total).describedAs("nothing is cut and no file goes, finished (1 to 4) or failed (5)").isZero()
        assertThat(files(anna)).isEqualTo(5)

        val first = store.purge(anna, everyFileGoes.copy(routeFileCuts = 2))
        assertThat(first.routesTrimmed).isEqualTo(2)
        assertThat(first.filesDeleted).isEqualTo(2)
        assertThat(jdbc.queryForList("SELECT activity_id FROM activity_file WHERE user_id = ? ORDER BY activity_id", Long::class.java, anna)).containsExactly(3L, 4L, 5L)
        assertThat((3L..5L).map { points(anna, it) }).describedAs("the three that wait are untouched").containsExactly(42, 42, 42)

        assertThat(store.purge(anna, everyFileGoes.copy(routeFileCuts = 2)).routesTrimmed).isEqualTo(2)
        assertThat(store.purge(anna, everyFileGoes.copy(routeFileCuts = 2)).routesTrimmed).isEqualTo(1)
        assertThat(files(anna)).isZero()
        assertThat(jdbc.queryForObject("SELECT count(*) FROM activity WHERE user_id = ? AND route_trimmed AND route_status = 'DONE'", Int::class.java, anna)).isEqualTo(5)
    }

    @Test
    fun `a first-time turn-on that has no settings row yet does not lose the file the backfill is going to decode`() {
        activityWithFile(anna, 1, "PENDING", "NONE")

        assertThat(store.purge(anna, noCutoffs).filesDeleted).isZero()
        assertThat(files(anna)).isEqualTo(1)
    }

    @Test
    fun `the cut from a file stores nothing when the route was cut meanwhile or the person turned routes off`() {
        routesOn(anna)
        storedRoute(anna, 1, trimmed = true)
        storedRoute(anna, 2)
        val cut = FitRouteDecoderAdapter.toCore(rideFile())

        assertThat(activities.storeRouteCutFromFile(UserId(anna), 1, cut)).describedAs("already cut: once").isFalse()
        assertThat(points(anna, 1)).isEqualTo(12)
        jdbc.update("UPDATE route_settings SET routes = false WHERE user_id = ?", anna)
        assertThat(activities.storeRouteCutFromFile(UserId(anna), 2, cut)).describedAs("routes off: no points are stored").isFalse()
        assertThat(points(anna, 2)).isEqualTo(12)
        jdbc.update("UPDATE route_settings SET routes = true WHERE user_id = ?", anna)
        assertThat(activities.storeRouteCutFromFile(UserId(anna), 2, cut)).isTrue()
        assertThat(points(anna, 2)).isEqualTo(cut.size)
    }

    @Test
    fun `a plan without a cutoff deletes nothing of its kind`() {
        routesOn(anna)
        finishedFiles(anna, 5)
        jdbc.update("INSERT INTO daily_summary (user_id, calendar_date, raw, synced_at) VALUES (?, '2020-01-01', '{\"k\":1}', now())", anna)

        assertThat(store.purge(anna, plan.copy(fitFileBefore = null, failedFitFileBefore = null, rawBeforeDate = null, rawBefore = null)).total).isZero()
        assertThat(files(anna)).isEqualTo(5)
        assertThat(jdbc.queryForObject("SELECT count(*) FROM daily_summary WHERE raw IS NOT NULL", Int::class.java)).isEqualTo(1)
    }
}
