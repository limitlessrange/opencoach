package dev.opencoach.app.persistence

import dev.opencoach.app.account.HistoryDate
import dev.opencoach.app.account.OwnRetention
import dev.opencoach.app.account.OwnTable
import dev.opencoach.app.account.PartlyPurged
import dev.opencoach.app.account.OwnTables
import dev.opencoach.app.account.PartChange
import dev.opencoach.app.account.Purged
import dev.opencoach.app.account.Retention
import dev.opencoach.app.account.StoredRetention
import dev.opencoach.app.account.RetentionChange
import dev.opencoach.app.account.RetentionChoice
import dev.opencoach.app.account.RetentionPut
import dev.opencoach.app.support.ALL_DATA_TABLES
import dev.opencoach.app.support.MutableClock
import dev.opencoach.app.support.OwnRowSeeder
import dev.opencoach.app.support.TestPostgres
import org.assertj.core.api.Assertions.assertThat
import org.flywaydb.core.Flyway
import org.junit.jupiter.api.Test
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate
import org.springframework.jdbc.datasource.DataSourceTransactionManager
import org.springframework.jdbc.datasource.DriverManagerDataSource
import org.springframework.jdbc.datasource.SingleConnectionDataSource
import org.springframework.transaction.PlatformTransactionManager
import org.springframework.transaction.TransactionDefinition
import org.springframework.transaction.TransactionStatus
import java.sql.DriverManager
import java.sql.Timestamp
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * The deletes of ADR 0049 section 2 on a real schema with two people who have a row in EVERY table. The statements run over the owner connection, which
 * row-level security does not filter, so it is the `user_id` in every statement that is tested here, not the policy. The first day kept is 2025-12-22
 * in Europe/Amsterdam (winter, so its start is 2025-12-21T23:00:00Z).
 */
class JdbcOwnRetentionTest {

    private val postgres = TestPostgres.newDatabase()
    private val owner = SingleConnectionDataSource(postgres.url, postgres.user, postgres.secret, true)
    private val jdbc = JdbcTemplate(owner).also {
        Flyway.configure().dataSource(DriverManagerDataSource(postgres.url, postgres.user, postgres.secret)).load().migrate()
    }
    private val manager = CountingManager(DataSourceTransactionManager(owner))
    private val store = JdbcOwnRetention(NamedParameterJdbcTemplate(owner), JdbcBodyLogRepository(JdbcClient.create(owner)), manager)
    private val zone = ZoneId.of("Europe/Amsterdam")
    private val keepFrom = LocalDate.parse("2025-12-22")
    private val today = LocalDate.parse("2026-12-22")
    private val cutoff = Instant.parse("2025-12-21T23:00:00Z")
    private val anna = user("anna")
    private val bert = user("bert")

    private class CountingManager(private val delegate: PlatformTransactionManager) : PlatformTransactionManager {
        val commits = AtomicInteger()

        /** Runs after a commit with the number of commits so far: the person's PUT landing between two transactions of a run. */
        @Volatile var afterCommit: ((Int) -> Unit)? = null
        override fun getTransaction(definition: TransactionDefinition?): TransactionStatus = delegate.getTransaction(definition)
        /** The commit with this number (counted from 1) fails: the transaction is rolled back and the caller sees an exception. */
        @Volatile var failsCommit: Int? = null
        override fun commit(status: TransactionStatus) {
            val count = commits.incrementAndGet()
            if (count == failsCommit) {
                delegate.rollback(status)
                throw IllegalStateException("database went away")
            }
            delegate.commit(status)
            afterCommit?.invoke(count)
        }
        override fun rollback(status: TransactionStatus) = delegate.rollback(status)
    }

    private fun user(name: String): Long = checkNotNull(
        jdbc.queryForObject(
            "INSERT INTO app_user (username, password_hash, role, created_at) VALUES (?, ?, 'USER', now()) RETURNING id", Long::class.java, name, "hash-$name",
        ),
    )

    private fun table(name: String): OwnTable = OwnTables.EXPORTED.single { it.name == name }

    private fun count(table: String, user: Long): Int = checkNotNull(jdbc.queryForObject("SELECT count(*) FROM $table WHERE user_id = ?", Int::class.java, user))

    private fun counts(user: Long): Map<String, Int> = ALL_DATA_TABLES.associateWith { count(it, user) }

    private fun reseed() {
        jdbc.execute("TRUNCATE ${ALL_DATA_TABLES.joinToString()} RESTART IDENTITY CASCADE")
        // anna first: her rows get id 1 in every table, so that her children belong to her parents (the keys are off while the seeder writes).
        for (id in listOf(anna, bert)) assertThat(OwnRowSeeder(jdbc).seed(id)).describedAs("tables that could not be seeded for user $id").isEmpty()
        // The seeder's text is not a body part: the job reads the rows through BodyLogRepository.
        jdbc.update("UPDATE body_log SET part = 'knee-left'")
        // The seeder leaves nullable columns empty: the activity gets its day (an activity without any start stays, and has its own test), the choice its numbers.
        jdbc.update("UPDATE activity SET start_time_local = TIMESTAMP '2026-03-14 11:00:00', start_time = TIMESTAMPTZ '2026-03-14 10:00:00+00'")
        jdbc.update("UPDATE data_retention SET history_months = 12, chat_months = 3")
    }

    /** Moves the one seeded row of [table] to [value] in [column] (a column of type date or timestamptz), with the foreign keys off for the update. */
    private fun move(table: String, column: String, user: Long, value: String) {
        val type = checkNotNull(
            jdbc.queryForObject("SELECT udt_name FROM information_schema.columns WHERE table_name = ? AND column_name = ?", String::class.java, table, column),
        )
        jdbc.execute("SET session_replication_role = replica")
        try {
            assertThat(jdbc.update("UPDATE $table SET $column = CAST(? AS $type) WHERE user_id = ?", value, user)).describedAs("$table.$column of $user").isEqualTo(1)
        } finally {
            jdbc.execute("SET session_replication_role = DEFAULT")
        }
    }

    /** The row the run begins with: the person has chosen 12 and 3 a long time ago. */
    private fun begin(user: Long): StoredRetention {
        jdbc.update(
            "INSERT INTO data_retention (user_id, history_months, chat_months, updated_at) VALUES (?, 12, 3, ?) " +
                "ON CONFLICT (user_id) DO UPDATE SET history_months = 12, chat_months = 3, updated_at = EXCLUDED.updated_at",
            user, Timestamp.from(Instant.parse("2026-01-01T00:00:00Z")),
        )
        return checkNotNull(store.read(user))
    }

    private fun purge(table: String, user: Long = anna): Int = store.purge(user, begin(user), table(table), keepFrom, today, zone).removed

    /** The person turns the choice back: the same write as the PUT's (`history` null), on the owner connection after a commit of the run. */
    private fun turnBack() {
        jdbc.update("UPDATE data_retention SET history_months = NULL, chat_months = NULL, updated_at = ? WHERE user_id = ?", Timestamp.from(Instant.parse("2027-12-22T11:59:00Z")), anna)
    }

    /**
     * Holds the person's lock in another connection, starts [run] (which must wait for it), lets [change] write on the holder's connection, commits, and
     * returns what [run] returned: [run] has then seen the row as [change] left it.
     */
    private fun <T> whileTheLockIsHeld(user: Long, change: (java.sql.Statement) -> Unit, run: () -> T): T {
        DriverManager.getConnection(postgres.url, postgres.user, postgres.secret).use { holder ->
            holder.autoCommit = false
            holder.createStatement().use { it.execute("SELECT pg_advisory_xact_lock(${AdvisoryLock.RETENTION.key(user)})") }
            val future = CompletableFuture.supplyAsync(run)
            val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(30)
            fun waiting(): Boolean = holder.createStatement().use { s ->
                s.executeQuery("SELECT count(*) FROM pg_stat_activity WHERE wait_event_type = 'Lock' AND wait_event = 'advisory'").use { it.next() && it.getInt(1) > 0 }
            }
            while (!waiting() && System.nanoTime() < deadline) Thread.sleep(20)
            assertThat(waiting()).describedAs("the delete waits for the person's lock").isTrue()
            holder.createStatement().use { change(it) }
            holder.commit()
            return future.get(30, TimeUnit.SECONDS)
        }
    }

    @Test
    fun `a choice turned back between two batches of activities leaves the batches that were not yet deleted`() {
        for (user in listOf(anna, bert)) {
            jdbc.update(
                """
                INSERT INTO activity (user_id, activity_id, name, type_key, start_time_local, start_time, summary_raw, summary_synced_at)
                SELECT ?, g, 'old', 'running', TIMESTAMP '2025-01-01 10:00:00', TIMESTAMPTZ '2025-01-01 09:00:00+00', '{}', now() FROM generate_series(1000, 1449) g
                """.trimIndent(),
                user,
            )
        }
        val began = begin(anna)
        manager.afterCommit = { commits -> if (commits == 1) turnBack() }

        val result = store.purge(anna, began, table("activity"), keepFrom, today, zone)

        assertThat(result).describedAs("one batch of 200, then the row differs").isEqualTo(Purged(200, turnedBack = true))
        assertThat(count("activity", anna)).isEqualTo(250)
        assertThat(count("activity", bert)).isEqualTo(450)
    }

    @Test
    fun `a later batch of activities that fails names the rows the earlier batches already removed`() {
        jdbc.update(
            """
            INSERT INTO activity (user_id, activity_id, name, type_key, start_time_local, start_time, summary_raw, summary_synced_at)
            SELECT ?, g, 'old', 'running', TIMESTAMP '2025-01-01 10:00:00', TIMESTAMPTZ '2025-01-01 09:00:00+00', '{}', now() FROM generate_series(1000, 1449) g
            """.trimIndent(),
            anna,
        )
        val began = begin(anna)
        manager.failsCommit = manager.commits.get() + 2 // the first batch commits, the second one fails

        val failure = runCatching { store.purge(anna, began, table("activity"), keepFrom, today, zone) }.exceptionOrNull()
        manager.failsCommit = null

        assertThat(failure).isInstanceOf(PartlyPurged::class.java)
        assertThat((failure as PartlyPurged).removed).isEqualTo(200)
        assertThat(count("activity", anna)).isEqualTo(250)
    }

    @Test
    fun `a choice turned back between two tables leaves every table that was not yet deleted, and the run does the rest of nothing`() {
        reseed()
        jdbc.update("UPDATE data_retention SET updated_at = ?", Timestamp.from(Instant.parse("2026-01-01T00:00:00Z")))
        val retention = OwnRetention(store, MutableClock(Instant.parse("2027-12-22T12:00:00Z")), zone)
        val order = OwnTables.EXPORTED.filter { it.retention is Retention.History }.map { it.name }
        val gone = 3
        manager.afterCommit = { commits -> if (commits == gone) turnBack() }
        val bertBefore = counts(bert)

        val removed = retention.purge(anna)

        assertThat(removed).describedAs("the tables before the change").isEqualTo(gone)
        assertThat(order.take(gone).map { count(it, anna) }).describedAs("the first three tables were done").containsOnly(0)
        assertThat(order.drop(gone).map { count(it, anna) }).describedAs("every later History table stands").containsOnly(1)
        assertThat(count("coach_message", anna)).describedAs("the chats group was not started either").isEqualTo(1)
        assertThat(counts(bert)).isEqualTo(bertBefore)
        manager.afterCommit = null
        assertThat(retention.purge(anna)).describedAs("the next night: nothing is chosen any more").isZero()
        assertThat(count("coach_message", anna)).isEqualTo(1)
    }

    @Test
    fun `a delete waits for the lock of the choice and then reads the row as the person left it`() {
        reseed()
        val began = begin(anna)

        val result = whileTheLockIsHeld(
            anna,
            change = { it.executeUpdate("UPDATE data_retention SET history_months = NULL, chat_months = NULL, updated_at = now() WHERE user_id = $anna") },
        ) { store.purge(anna, began, table("daily_summary"), keepFrom.plusYears(5), today, zone) }

        assertThat(result).isEqualTo(Purged(0, turnedBack = true))
        assertThat(count("daily_summary", anna)).describedAs("nothing was deleted").isEqualTo(1)
    }

    @Test
    fun `the open spots are read inside the delete, after the lock, so a spot that closes meanwhile loses its old rows`() {
        openSpot(anna, "knee-left", d("2025-06-01"), d("2026-12-10"))
        val began = begin(anna)

        val result = whileTheLockIsHeld(
            anna,
            change = {
                // The person ends the spot while the run waits: with the rows as they are now the spot is closed, so its old rows go like the rest.
                it.executeUpdate(
                    "INSERT INTO body_log (user_id, calendar_date, part, kind, severity, answer, source, created_at, updated_at) " +
                        "VALUES ($anna, DATE '2026-12-21', 'knee-left', NULL, NULL, 'GONE', 'USER', now(), now())",
                )
            },
        ) { store.purge(anna, began, table("body_log"), keepFrom, today, zone) }

        assertThat(result.turnedBack).isFalse()
        assertThat(logDates(anna, "knee-left")).describedAs("closed now: everything before the first day kept went").allMatch { !it.isBefore(keepFrom) }
        assertThat(logDates(anna, "knee-left")).contains(d("2026-12-21"))
    }

    private data class Spot(val column: String, val before: String, val on: String, val after: String, val cutoffSeconds: Boolean)

    private fun spotOf(table: OwnTable): Spot? {
        val step = if (table.name == "week_message") 7L else 1L // a week starts on a Monday, and so does the first day kept
        val dayColumn = { column: String -> Spot(column, keepFrom.minusDays(step).toString(), keepFrom.toString(), keepFrom.plusDays(step).toString(), false) }
        val momentColumn = { column: String ->
            Spot(column, cutoff.minusSeconds(1).toString(), cutoff.toString(), cutoff.plusSeconds(1).toString(), true)
        }
        return when (val retention = table.retention) {
            is Retention.Chats -> momentColumn(retention.column)
            is Retention.History -> when (val date = retention.date) {
                is HistoryDate.Day -> dayColumn(date.column)
                is HistoryDate.Moment -> momentColumn(date.column)
                else -> null
            }
            else -> null
        }
    }

    @Test
    fun `a row the day before the first day kept goes, a row on it and after it stays, in every table that goes by a date or a moment`() {
        val tables = OwnTables.EXPORTED.filter { spotOf(it) != null }
        assertThat(tables.map { it.name }).describedAs("the simple tables of the History and Chats groups").hasSize(30).contains("coach_message", "sync_run", "food_entry", "week_message", "energy_question")
        val problems = mutableListOf<String>()
        for (table in tables) {
            val spot = checkNotNull(spotOf(table))
            for ((label, value, goes) in listOf(Triple("before", spot.before, true), Triple("on", spot.on, false), Triple("after", spot.after, false))) {
                reseed()
                move(table.name, spot.column, anna, value)
                move(table.name, spot.column, bert, spot.before)
                val bertBefore = counts(bert)
                val removed = purge(table.name)
                val left = count(table.name, anna)
                if (removed != (if (goes) 1 else 0) || left != (if (goes) 0 else 1)) problems += "${table.name} $label: removed $removed, left $left"
                if (purge(table.name) != 0) problems += "${table.name} $label: a second run removed more"
                if (counts(bert) != bertBefore) problems += "${table.name} $label: the other person's rows changed"
            }
        }
        assertThat(problems).isEmpty()
    }

    @Test
    fun `a week plan goes only when its whole week is before the first day kept, with its workouts, meals and proposals`() {
        val problems = mutableListOf<String>()
        // week_start + 6 is the last day of the week: on the first day kept (-6) the week still reaches it.
        for ((offset, goes) in listOf(-7 to true, -6 to false, -3 to false, 0 to false)) {
            reseed()
            move("week_plan", "week_start", anna, keepFrom.plusDays(offset.toLong()).toString())
            move("week_plan", "week_start", bert, keepFrom.minusDays(30).toString())
            val bertBefore = counts(bert)
            val removed = purge("week_plan")
            val children = listOf("planned_workout", "planned_meal", "coach_proposal").associateWith { count(it, anna) }
            if (removed != (if (goes) 1 else 0)) problems += "week_start $offset: removed $removed"
            if (children.values.any { it != (if (goes) 0 else 1) }) problems += "week_start $offset: children $children"
            if (purge("week_plan") != 0) problems += "week_start $offset: a second run removed more"
            if (counts(bert) != bertBefore) problems += "week_start $offset: the other person's rows changed"
        }
        assertThat(problems).isEmpty()
    }

    private fun activity(user: Long, id: Long, local: String?, start: String?) {
        jdbc.update(
            """
            INSERT INTO activity (user_id, activity_id, name, type_key, start_time_local, start_time, duration_seconds, route_status, summary_raw, summary_synced_at)
            VALUES (?, ?, 'run', 'running', CAST(? AS timestamp), CAST(? AS timestamptz), 3600, 'DONE', '{}', now())
            """.trimIndent(),
            user, id, local, start,
        )
        jdbc.update("INSERT INTO activity_file (user_id, activity_id, fit, stored_at) VALUES (?, ?, ?, now())", user, id, byteArrayOf(1, 2, 3))
        jdbc.update("INSERT INTO activity_heart_rate_sample (user_id, activity_id, ts, bpm) VALUES (?, ?, now(), 140)", user, id)
        jdbc.update("INSERT INTO activity_route_point (user_id, activity_id, seq, ts, lat, lon) VALUES (?, ?, 0, now(), 52.0, 4.0)", user, id)
    }

    private fun ids(user: Long): List<Long> = jdbc.queryForList("SELECT activity_id FROM activity WHERE user_id = ? ORDER BY activity_id", Long::class.java, user).filterNotNull()

    @Test
    fun `an activity goes by its local start, else by its start in the zone, and one without either stays, its file, heart rate and route go with it`() {
        // 1: the last second before; 2: the first second; 3: the day after; 4 and 5: no local start, the instant before and at the cut-off;
        // 6: no start at all; 7: the local start says kept, the instant says gone (the local start wins).
        for (user in listOf(anna, bert)) {
            activity(user, 1, "2025-12-21T23:59:59", "2025-12-21T22:59:59Z")
            activity(user, 2, "2025-12-22T00:00:00", "2025-12-21T23:00:00Z")
            activity(user, 3, "2025-12-23T08:00:00", "2025-12-23T07:00:00Z")
            activity(user, 4, null, cutoff.minusSeconds(1).toString())
            activity(user, 5, null, cutoff.toString())
            activity(user, 6, null, null)
            activity(user, 7, "2025-12-22T01:00:00", "2025-12-01T00:00:00Z")
        }
        val bertBefore = counts(bert)

        assertThat(purge("activity")).isEqualTo(2)

        assertThat(ids(anna)).containsExactly(2, 3, 5, 6, 7)
        for (child in listOf("activity_file", "activity_heart_rate_sample", "activity_route_point")) {
            assertThat(count(child, anna)).describedAs("$child of the five that stay").isEqualTo(5)
        }
        assertThat(counts(bert)).describedAs("the other person's rows").isEqualTo(bertBefore)
        assertThat(purge("activity")).describedAs("a second run").isZero()
        assertThat(ids(anna)).containsExactly(2, 3, 5, 6, 7)
    }

    @Test
    fun `activities go 200 to a transaction, all of them in the end, and not those of another person`() {
        for (user in listOf(anna, bert)) {
            jdbc.update(
                """
                INSERT INTO activity (user_id, activity_id, name, type_key, start_time_local, start_time, summary_raw, summary_synced_at)
                SELECT ?, g, 'old', 'running', TIMESTAMP '2025-01-01 10:00:00', TIMESTAMPTZ '2025-01-01 09:00:00+00', '{}', now() FROM generate_series(1000, 1449) g
                """.trimIndent(),
                user,
            )
            activity(user, 1, "2026-06-01T10:00:00", "2026-06-01T08:00:00Z")
        }
        val before = manager.commits.get()

        assertThat(purge("activity")).isEqualTo(450)

        assertThat(manager.commits.get() - before).describedAs("transactions: 200, 200 and 50").isEqualTo(3)
        assertThat(ids(anna)).containsExactly(1)
        assertThat(count("activity", bert)).isEqualTo(451)
    }

    private fun log(user: Long, date: LocalDate, part: String, kind: String?, answer: String? = null) {
        jdbc.update(
            "INSERT INTO body_log (user_id, calendar_date, part, kind, severity, answer, source, created_at, updated_at) VALUES (?, ?, ?, ?, ?, ?, 'USER', now(), now())",
            user, java.sql.Date.valueOf(date), part, kind, if (kind == null) null else "MILD", answer,
        )
    }

    private fun logDates(user: Long, part: String): List<LocalDate> =
        jdbc.queryForList("SELECT calendar_date FROM body_log WHERE user_id = ? AND part = ? ORDER BY calendar_date", java.sql.Date::class.java, user, part).map { checkNotNull(it).toLocalDate() }

    private fun d(text: String) = LocalDate.parse(text)

    /** A spot that is still open: an onset, then an entry every ten days up to [last], so that it never lapses. */
    private fun openSpot(user: Long, part: String, since: LocalDate, last: LocalDate) {
        log(user, since, part, "SORE")
        generateSequence(since.plusDays(10)) { it.plusDays(10) }.takeWhile { !it.isAfter(last) }.forEach { log(user, it, part, null, "SAME") }
    }

    @Test
    fun `a spot that is still open keeps its rows from its onset on, however old, and the old rows of a closed spot go`() {
        for (user in listOf(anna, bert)) {
            // knee-left: an old closed episode, then an episode open since 2025-10-01 (before the first day kept).
            log(user, d("2025-01-01"), "knee-left", "SORE")
            log(user, d("2025-01-05"), "knee-left", null, "GONE")
            openSpot(user, "knee-left", d("2025-10-01"), d("2026-12-21"))
            // knee-right: closed episodes, one before and one after the first day kept.
            log(user, d("2025-11-01"), "knee-right", "SORE")
            log(user, d("2025-11-03"), "knee-right", null, "GONE")
            log(user, d("2026-01-10"), "knee-right", "SORE")
            log(user, d("2026-01-12"), "knee-right", null, "GONE")
            // ankle-left: an old closed episode, then an episode open since after the first day kept.
            log(user, d("2025-01-01"), "ankle-left", "SORE")
            log(user, d("2025-01-02"), "ankle-left", null, "GONE")
            openSpot(user, "ankle-left", d("2026-06-01"), d("2026-12-20"))
        }
        val kneeLeftKept = logDates(anna, "knee-left").filter { it >= d("2025-10-01") }
        val ankleKept = logDates(anna, "ankle-left").filter { it >= d("2026-06-01") }
        val bertBefore = counts(bert)

        assertThat(purge("body_log")).isEqualTo(2 + 2 + 2)

        assertThat(logDates(anna, "knee-left")).describedAs("open since 2025-10-01: all of it stays").isEqualTo(kneeLeftKept).first().isEqualTo(d("2025-10-01"))
        assertThat(logDates(anna, "knee-right")).describedAs("closed: before the first day goes").containsExactly(d("2026-01-10"), d("2026-01-12"))
        assertThat(logDates(anna, "ankle-left")).describedAs("open since after the first day: the older closed episode goes").isEqualTo(ankleKept)
        assertThat(counts(bert)).describedAs("the other person's rows").isEqualTo(bertBefore)
        assertThat(purge("body_log")).describedAs("a second run").isZero()
    }

    @Test
    fun `a spot that lapsed goes like a closed one`() {
        // Last entry 2026-01-02 is more than 14 days before today (2026-12-22): not open, so the rows before 2025-12-22 go and the rest stays.
        log(anna, d("2025-06-01"), "knee-left", "SORE")
        log(anna, d("2025-06-11"), "knee-left", null, "SAME")
        log(anna, d("2026-01-02"), "knee-left", "SORE")

        assertThat(purge("body_log")).isEqualTo(2)

        assertThat(logDates(anna, "knee-left")).containsExactly(d("2026-01-02"))
    }

    @Test
    fun `a table of the Never, own-period or child group is refused by the job and nothing is deleted`() {
        reseed()
        val before = counts(anna)
        for (name in listOf("body_profile", "coach_daily_note", "activity_file", "data_retention")) {
            assertThat(runCatching { purge(name) }.exceptionOrNull()).describedAs(name).isInstanceOf(IllegalStateException::class.java)
        }
        assertThat(counts(anna)).isEqualTo(before)
    }

    @Test
    fun `the whole group goes with its children by cascade, and the tables of the other groups stay, for the person only`() {
        reseed()
        val annaBefore = counts(anna)
        val bertBefore = counts(bert)
        assertThat(annaBefore.values).describedAs("a row in every table").allMatch { it == 1 }
        // today 2027-12-22: 12 months back is 2026-12-22 and 3 months back 2027-09-22, both after the seeded 2026-03-14.
        val retention = OwnRetention(store, MutableClock(Instant.parse("2027-12-22T12:00:00Z")), zone)

        assertThat(retention.purge(anna)).isPositive()

        val gone = OwnTables.EXPORTED.filter { it.retention is Retention.History || it.retention is Retention.Chats || it.retention is Retention.Child }.map { it.name }
        val after = counts(anna)
        assertThat(gone.filter { after.getValue(it) != 0 }).describedAs("History, Chats and children left").isEmpty()
        assertThat(after.filterKeys { it !in gone }).describedAs("Never and own-period tables are untouched").allSatisfy { table, rows ->
            assertThat(rows).describedAs(table).isEqualTo(1)
        }
        assertThat(counts(bert)).describedAs("the other person's rows").isEqualTo(bertBefore)
        assertThat(retention.purge(anna)).describedAs("a second run").isZero()
        assertThat(counts(anna)).isEqualTo(after)
    }

    @Test
    fun `no row, a row with nothing chosen, a row of less than an hour and the other choice each delete nothing they do not name`() {
        reseed()
        val clock = MutableClock(Instant.parse("2027-12-22T12:00:00Z"))
        val retention = OwnRetention(store, clock, zone)
        val before = counts(anna)

        jdbc.update("DELETE FROM data_retention WHERE user_id = ?", anna)
        assertThat(retention.purge(anna)).describedAs("no row").isZero()
        assertThat(counts(anna)).isEqualTo(before + ("data_retention" to 0))

        jdbc.update("INSERT INTO data_retention (user_id, history_months, chat_months, updated_at) VALUES (?, NULL, NULL, ?)", anna, Timestamp.from(Instant.parse("2026-01-01T00:00:00Z")))
        assertThat(retention.purge(anna)).describedAs("nothing chosen").isZero()
        assertThat(counts(anna)).isEqualTo(before)

        jdbc.update("UPDATE data_retention SET history_months = 12, chat_months = 3, updated_at = ? WHERE user_id = ?", Timestamp.from(clock.instant().minusSeconds(3599)), anna)
        assertThat(retention.purge(anna)).describedAs("59 minutes 59 seconds old").isZero()
        assertThat(counts(anna)).isEqualTo(before)

        // History only, exactly an hour old: the history goes, the chats stay however old (their choice is null).
        jdbc.update("UPDATE data_retention SET history_months = 12, chat_months = NULL, updated_at = ? WHERE user_id = ?", Timestamp.from(clock.instant().minusSeconds(3600)), anna)
        assertThat(retention.purge(anna)).describedAs("exactly an hour old").isPositive()
        assertThat(count("daily_summary", anna)).isZero()
        assertThat(count("coach_message", anna)).isEqualTo(1)
        assertThat(count("coach_action", anna)).isEqualTo(1)

        // Chats only: the chat tables go.
        jdbc.update("UPDATE data_retention SET history_months = NULL, chat_months = 3 WHERE user_id = ?", anna)
        assertThat(retention.purge(anna)).isEqualTo(1)
        assertThat(count("coach_message", anna)).isZero()
        assertThat(count("coach_action", anna)).isZero()
    }

    @Test
    fun `the preview counts what would go, as the job would find it, and only the person's own`() {
        reseed()
        // The seeded 2026-03-14 is in daily_summary, sleep, food_entry and journal_entry: one day; an activity and a manual workout: two workouts; one message.
        val later = LocalDate.parse("2026-03-15")
        val history = store.previewHistory(anna, later, today, zone)
        assertThat(history.keepFrom).isEqualTo(later)
        assertThat(history.days).describedAs("different days, not rows").isEqualTo(1)
        assertThat(history.workouts).isEqualTo(2)
        assertThat(store.previewHistory(anna, LocalDate.parse("2026-03-14"), today, zone).let { it.days to it.workouts }).describedAs("the day itself is kept").isEqualTo(0 to 0)
        assertThat(store.previewChats(anna, later, zone).messages).isEqualTo(1)
        assertThat(store.previewChats(anna, LocalDate.parse("2026-03-14"), zone).messages).describedAs("10:00Z on the first day kept").isZero()
        assertThat(store.previewChats(anna, later, zone).keepFrom).isEqualTo(later)
        // A second day in daily_summary counts as a second day.
        jdbc.execute("SET session_replication_role = replica")
        jdbc.update("UPDATE daily_summary SET calendar_date = DATE '2026-03-10' WHERE user_id = ?", bert)
        jdbc.execute("SET session_replication_role = DEFAULT")
        assertThat(store.previewHistory(anna, later, today, zone).days).describedAs("not bert's day").isEqualTo(1)
        assertThat(store.previewHistory(bert, later, today, zone).days).isEqualTo(2)
    }

    /** The tables whose old rows count as a day in the preview (ADR 0049 section 2.5), with the column that holds their day. */
    private fun dayTables(): List<Pair<String, String>> = OwnTables.EXPORTED.mapNotNull { table ->
        val history = table.retention as? Retention.History ?: return@mapNotNull null
        when (val date = history.date) {
            is HistoryDate.Day -> if (table.name in setOf("notification_sent", "manual_workout")) null else table.name to date.column
            HistoryDate.WholeWeek -> table.name to "week_start"
            HistoryDate.OpenSpot -> table.name to "calendar_date"
            else -> null
        }
    }

    @Test
    fun `one old row alone in any history table that goes by a day gives one day, and the server's own bookkeeping and the workouts give none`() {
        reseed()
        val firstKept = LocalDate.parse("2026-03-01")
        val tables = dayTables()
        assertThat(tables.map { it.first }).describedAs("every History table by a day, from OwnTables").contains("daily_summary", "manual_weigh_in", "weight_entry", "energy_moment", "energy_question", "energy_battery_day", "fatigue_check", "body_log", "morning_checkin", "week_plan", "week_message", "plan_override")
            .doesNotContain("sync_run", "notification_sent", "activity", "manual_workout")
        assertThat(store.previewHistory(anna, firstKept, today, zone).days).describedAs("nothing seeded is older than the first day kept").isZero()
        val problems = mutableListOf<String>()
        for ((table, column) in tables) {
            val seeded = checkNotNull(jdbc.queryForObject("SELECT CAST($column AS text) FROM $table WHERE user_id = ?", String::class.java, anna))
            move(table, column, anna, "2019-12-30") // a Monday: week_message takes no other day
            val days = store.previewHistory(anna, firstKept, today, zone).days
            if (days != 1) problems += "$table: $days days for one old row"
            if (store.previewHistory(bert, firstKept, today, zone).days != 0) problems += "$table: bert has a day"
            move(table, column, anna, seeded)
        }
        assertThat(problems).isEmpty()

        // Bookkeeping and workouts, however old, are no day of the person's; the workouts are counted as workouts.
        for ((table, column) in listOf("sync_run" to "started_at", "notification_sent" to "local_date", "activity" to "start_time_local", "manual_workout" to "workout_date")) {
            move(table, column, anna, "2020-01-01")
        }
        jdbc.update("UPDATE activity SET start_time = TIMESTAMPTZ '2020-01-01 10:00:00+00' WHERE user_id = ?", anna)
        val preview = store.previewHistory(anna, firstKept, today, zone)
        assertThat(preview.days).isZero()
        assertThat(preview.workouts).isEqualTo(2)
    }

    @Test
    fun `a choice is stored once, an unchanged one writes nothing, and a shorter one needs the yes`() {
        val t1 = Instant.parse("2026-12-01T10:00:00Z")
        val t2 = Instant.parse("2026-12-02T10:00:00Z")
        assertThat(store.read(anna)).describedAs("no row").isNull()

        assertThat(store.put(anna, both(60, null), confirmed = false, now = t1)).describedAs("a first choice of 5 years is shorter than everything").isEqualTo(RetentionPut.ConfirmRequired)
        assertThat(store.read(anna)).describedAs("nothing written").isNull()
        assertThat(store.put(anna, both(60, null), confirmed = true, now = t1)).isEqualTo(RetentionPut.Saved(RetentionChoice(60, null)))
        assertThat(store.read(anna)?.updatedAt).isEqualTo(t1)

        assertThat(store.put(anna, both(60, null), confirmed = false, now = t2)).isEqualTo(RetentionPut.Saved(RetentionChoice(60, null)))
        assertThat(store.read(anna)?.updatedAt).describedAs("unchanged: the one-hour rule keeps counting from the real change").isEqualTo(t1)

        assertThat(store.put(anna, both(null, 3), confirmed = false, now = t2)).describedAs("history longer, chats shorter").isEqualTo(RetentionPut.ConfirmRequired)
        assertThat(store.put(anna, both(null, null), confirmed = false, now = t2)).describedAs("back to everything needs no yes").isEqualTo(RetentionPut.Saved(RetentionChoice.EVERYTHING))
        assertThat(store.read(anna)).isEqualTo(dev.opencoach.app.account.StoredRetention(RetentionChoice.EVERYTHING, t2))
        assertThat(store.read(bert)).describedAs("the other person").isNull()
    }

    private fun both(history: Int?, chats: Int?) = RetentionChange(PartChange.Months(history), PartChange.Months(chats))

    private fun one(history: Int? = null, chats: Int? = null, sendHistory: Boolean = history != null) =
        if (sendHistory) RetentionChange(PartChange.Months(history), PartChange.Unchanged) else RetentionChange(PartChange.Unchanged, PartChange.Months(chats))

    @Test
    fun `a PUT that sends one group leaves the other as stored, on every row of the fixture, and the first PUT without a row works`() {
        val json = tools.jackson.databind.json.JsonMapper.builder().build()
        val fixture = json.readTree(java.nio.file.Files.readString(java.nio.file.Path.of("../../docs/adr/0049-fixtures/retention.json")))
        fun part(node: tools.jackson.databind.JsonNode, key: String) =
            if (node.has(key)) PartChange.Months(node.get(key).takeUnless { it.isNull }?.asInt()) else PartChange.Unchanged
        fun choice(node: tools.jackson.databind.JsonNode) = RetentionChoice(node.get("history").takeUnless { it.isNull }?.asInt(), node.get("chats").takeUnless { it.isNull }?.asInt())
        for (case in fixture.get("putOneGroup").values()) {
            jdbc.update("DELETE FROM data_retention WHERE user_id = ?", anna)
            val stored = choice(case.get("stored"))
            if (stored != RetentionChoice.EVERYTHING) {
                jdbc.update("INSERT INTO data_retention (user_id, history_months, chat_months, updated_at) VALUES (?, ?, ?, now())", anna, stored.history, stored.chats)
            }
            val put = case.get("put")
            val result = store.put(anna, RetentionChange(part(put, "history"), part(put, "chats")), put.get("confirmed").asBoolean(), Instant.parse("2026-12-02T10:00:00Z"))
            assertThat(result).describedAs(case.toString()).isEqualTo(RetentionPut.Saved(choice(case.get("after"))))
            assertThat(store.read(anna)?.choice).describedAs(case.toString()).isEqualTo(choice(case.get("after")))
        }
        // Without a row, one group sent: a shorter chat period still needs the yes, and nothing is written without it.
        jdbc.update("DELETE FROM data_retention WHERE user_id = ?", anna)
        assertThat(store.put(anna, one(chats = 3), confirmed = false, now = Instant.EPOCH)).isEqualTo(RetentionPut.ConfirmRequired)
        assertThat(store.read(anna)).isNull()
        assertThat(store.put(anna, one(chats = 3), confirmed = true, now = Instant.EPOCH)).isEqualTo(RetentionPut.Saved(RetentionChoice(null, 3)))
        // The other group, sent later without a yes and longer, keeps chats: an old page cannot put back what it did not send.
        assertThat(store.put(anna, one(history = null, sendHistory = true), confirmed = false, now = Instant.EPOCH)).isEqualTo(RetentionPut.Saved(RetentionChoice(null, 3)))
    }

    @Test
    fun `a shorter period in the group that was sent needs the yes even when the other group was sent as it is`() {
        jdbc.update("INSERT INTO data_retention (user_id, history_months, chat_months, updated_at) VALUES (?, 24, 12, now())", anna)

        assertThat(store.put(anna, one(history = 12), confirmed = false, now = Instant.EPOCH)).isEqualTo(RetentionPut.ConfirmRequired)
        assertThat(store.read(anna)?.choice).isEqualTo(RetentionChoice(24, 12))
        assertThat(store.put(anna, one(chats = 3), confirmed = true, now = Instant.EPOCH)).isEqualTo(RetentionPut.Saved(RetentionChoice(24, 3)))
        assertThat(store.read(anna)?.choice).describedAs("one yes covers the group that was sent, not the history").isEqualTo(RetentionChoice(24, 3))
    }

    @Test
    fun `the sync's first day kept is the history choice of that person only, and none without a row or a history choice`() {
        val keep = dev.opencoach.app.config.AccountConfiguration().historyKeepFrom(store)
        val id = dev.opencoach.core.model.UserId(anna)
        assertThat(keep.keepFrom(id, today)).describedAs("no row").isNull()

        jdbc.update("INSERT INTO data_retention (user_id, history_months, chat_months, updated_at) VALUES (?, NULL, 3, now()), (?, 24, NULL, now())", anna, bert)
        assertThat(keep.keepFrom(id, today)).describedAs("chats only: the history is kept whole").isNull()
        assertThat(keep.keepFrom(dev.opencoach.core.model.UserId(bert), today)).isEqualTo(LocalDate.parse("2024-12-22"))

        jdbc.update("UPDATE data_retention SET history_months = 12 WHERE user_id = ?", anna)
        assertThat(keep.keepFrom(id, today)).isEqualTo(keepFrom)
    }

    @Test
    fun `the yes is judged against the row as it is inside the write, not as it was before another write`() {
        jdbc.update("INSERT INTO data_retention (user_id, history_months, chat_months, updated_at) VALUES (?, 12, NULL, now())", anna)
        // The advisory lock of the write is held here, so the put waits; meanwhile the row moves to 60 months (5 years); the put must then see that row.
        DriverManager.getConnection(postgres.url, postgres.user, postgres.secret).use { holder ->
            holder.autoCommit = false
            holder.createStatement().use { it.execute("SELECT pg_advisory_xact_lock(${AdvisoryLock.RETENTION.key(anna)})") }
            val put = CompletableFuture.supplyAsync { store.put(anna, one(history = 24), confirmed = false, now = Instant.parse("2026-12-02T10:00:00Z")) }
            val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(30)
            fun waiting(): Boolean = holder.createStatement().use { s ->
                s.executeQuery("SELECT count(*) FROM pg_stat_activity WHERE wait_event_type = 'Lock' AND wait_event = 'advisory'").use { it.next() && it.getInt(1) > 0 }
            }
            while (!waiting() && System.nanoTime() < deadline) Thread.sleep(20)
            assertThat(waiting()).describedAs("the put waits for the lock").isTrue()
            holder.createStatement().use { it.executeUpdate("UPDATE data_retention SET history_months = 60 WHERE user_id = $anna") }
            holder.commit()

            // 24 is longer than the 12 that was stored when the put started, but shorter than the 60 that is stored when it writes.
            assertThat(put.get(30, TimeUnit.SECONDS)).isEqualTo(RetentionPut.ConfirmRequired)
        }
        assertThat(store.read(anna)?.choice).isEqualTo(RetentionChoice(60, null))
    }
}
