package dev.opencoach.app.account

import dev.opencoach.app.persistence.JdbcOwnData
import dev.opencoach.app.support.ALL_DATA_TABLES
import dev.opencoach.app.support.MutableClock
import dev.opencoach.app.support.OwnRowSeeder
import dev.opencoach.app.support.TestPostgres
import org.assertj.core.api.Assertions.assertThat
import org.flywaydb.core.Flyway
import org.junit.jupiter.api.Test
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.jdbc.datasource.DriverManagerDataSource
import org.springframework.jdbc.datasource.SingleConnectionDataSource
import tools.jackson.databind.JsonNode
import tools.jackson.databind.json.JsonMapper
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.sql.Timestamp
import java.time.Instant
import java.time.ZoneId
import java.util.zip.ZipInputStream

/**
 * ADR 0049 section 1.2 on a real schema with two people who have a row in EVERY table: the ZIP of one holds all of their rows and no byte of the
 * other's, nor of anything an export leaves out. The reads run over the owner connection, which row-level security does not filter, so it is the
 * `user_id` in every statement that is tested here, not the policy.
 */
class AccountExporterTest {

    private val postgres = TestPostgres.newDatabase()
    private val owner = SingleConnectionDataSource(postgres.url, postgres.user, postgres.secret, true)
    private val jdbc = JdbcTemplate(owner).also {
        Flyway.configure().dataSource(DriverManagerDataSource(postgres.url, postgres.user, postgres.secret)).load().migrate()
    }
    private val json = JsonMapper.builder().build()
    private val clock = MutableClock(Instant.parse("2026-12-22T23:30:00Z"))
    private val exporter = AccountExporter(JdbcOwnData(owner), clock, ZoneId.of("Europe/Amsterdam"), "1.2.3")

    private val created = Instant.parse("2026-03-15T10:00:00Z")
    private val anna = user("anna", "ADMIN", "LEAKHASH-anna")
    private val bert = user("bert", "USER", "LEAKHASH-bert")

    private fun user(name: String, role: String, hash: String): Long = checkNotNull(
        jdbc.queryForObject(
            "INSERT INTO app_user (username, password_hash, role, created_at) VALUES (?, ?, ?, ?) RETURNING id",
            Long::class.java, name, hash, role, Timestamp.from(created),
        ),
    )

    private fun seedBoth() {
        for (id in listOf(anna, bert)) {
            assertThat(OwnRowSeeder(jdbc).seed(id)).describedAs("tables that could not be seeded for user $id").isEmpty()
            jdbc.update(
                "INSERT INTO auth_session (user_id, token_sha256, client, created_at, last_used_at, expires_at) VALUES (?, ?, 'APP', now(), now(), now() + interval '1 day')",
                id, "$id".padEnd(64, 'e').replace(Regex("[^0-9a-f]"), "a"),
            )
        }
    }

    private fun export(user: Long, language: ExportLanguage = ExportLanguage.NL): List<Pair<String, ByteArray>> {
        val own = jdbc.queryForMap("SELECT username, role, created_at FROM app_user WHERE id = ?", user)
        val info = AccountInfo(user, own["username"] as String, own["role"] as String, (own["created_at"] as Timestamp).toInstant())
        val out = ByteArrayOutputStream()
        exporter.export(info, language, out)
        return unzip(out.toByteArray())
    }

    private fun unzip(bytes: ByteArray): List<Pair<String, ByteArray>> = ZipInputStream(ByteArrayInputStream(bytes)).use { zip ->
        generateSequence { zip.nextEntry }.map { it.name to zip.readAllBytes() }.toList()
    }

    private fun List<Pair<String, ByteArray>>.text(name: String) = String(first { it.first == name }.second, Charsets.UTF_8)

    private fun List<Pair<String, ByteArray>>.rows(table: String): JsonNode = json.readTree(text("data/$table.json"))

    @Test
    fun `the ZIP holds every table of the person in the order of the contract, the FIT file and the screenshot`() {
        seedBoth()
        val entries = export(anna)
        val names = entries.map { it.first }
        assertThat(names.take(2)).containsExactly("LEESMIJ.txt", "account.json")
        assertThat(names.drop(2).take(OwnTables.EXPORTED.size)).isEqualTo(OwnTables.EXPORTED.map { "data/${it.name}.json" })
        val feedbackId = jdbc.queryForObject("SELECT id::text FROM feedback WHERE user_id = ?", String::class.java, anna)
        assertThat(names.drop(2 + OwnTables.EXPORTED.size)).containsExactly("fit/1.fit", "feedback/$feedbackId.jpg")
        assertThat(entries.text("fit/1.fit")).isEqualTo("FIT$anna-bytes")
        assertThat(entries.text("feedback/$feedbackId.jpg")).isEqualTo("JPG$anna-bytes")
        for (table in OwnTables.EXPORTED) {
            val rows = entries.rows(table.name)
            assertThat(rows.isArray).describedAs(table.name).isTrue()
            assertThat(rows.size()).describedAs("rows of ${table.name}").isEqualTo(1)
            assertThat(rows[0].propertyNames().toList()).describedAs("columns of ${table.name}").doesNotContain("user_id")
        }
        assertThat(ALL_DATA_TABLES.size - 2).isEqualTo(OwnTables.EXPORTED.size)
    }

    @Test
    fun `the answer to help with planning comes out with its time and its question date (ADR 0051)`() {
        seedBoth()

        val row = export(anna).rows("user_functions").single()

        assertThat(row.get("planning_on").asBoolean()).isTrue()
        assertThat(row.get("planning_chosen_at").asString()).startsWith("2026-03-14T10:00:00")
        assertThat(row.get("planning_asked_on").asString()).isEqualTo("2026-03-13")
    }

    @Test
    fun `a cleared raw is null in its data file, a deleted FIT file is no entry and no file row, and the export still succeeds (ADR 0046)`() {
        seedBoth()
        jdbc.update("UPDATE sleep SET raw = NULL WHERE user_id = ?", anna)
        jdbc.update("UPDATE activity SET summary_raw = NULL, detail_raw = NULL WHERE user_id = ?", anna)
        jdbc.update("DELETE FROM activity_file WHERE user_id = ?", anna)

        val entries = export(anna)

        assertThat(entries.map { it.first }).noneMatch { it.startsWith("fit/") }
        assertThat(entries.rows("activity_file").size()).isZero()
        val sleep = entries.rows("sleep")
        assertThat(sleep.size()).isEqualTo(1)
        assertThat(sleep[0].get("raw")?.isNull ?: true).describedAs("a cleared raw is null, never {}").isTrue()
        assertThat(entries.rows("activity")[0].get("summary_raw")?.isNull ?: true).isTrue()
        assertThat(entries.rows("daily_summary").size()).describedAs("a table with a raw that stayed is whole").isEqualTo(1)
    }

    @Test
    fun `no byte of the ZIP holds a value of another person or of anything the export leaves out`() {
        seedBoth()
        val entries = export(anna)
        val everything = entries.joinToString("\n") { (name, bytes) -> name + "\n" + String(bytes, Charsets.ISO_8859_1) }
        // Bert's values (text columns, his FIT file and screenshot), and every pointer, key, hash and address of either person.
        assertThat(everything).doesNotContain("S$bert:").doesNotContain("FIT$bert").doesNotContain("JPG$bert")
        assertThat(everything).doesNotContain("LEAK")
        for (left in listOf("integration_secret", "push_subscription")) {
            assertThat(everything).describedAs("a value of $left").doesNotContain("S$anna:$left.")
        }
        val hashes = jdbc.queryForList("SELECT password_hash FROM app_user UNION SELECT token_sha256 FROM auth_session", String::class.java)
        for (hash in hashes) assertThat(everything).describedAs("a hash").doesNotContain(hash)
        // The person's own text does come out (the check above is not blind): every text column of anna's rows has her marker.
        assertThat(everything).contains("S$anna:activity.").contains("S$anna:calendar_feed.label")
    }

    @Test
    fun `through the real reader the next FIT file is read only after the previous one is written to the sink`() {
        seedBoth()
        // Three more FIT files for anna (incompressible, so the ZIP entry is as big as the file), next to the seeded one.
        val size = 60_000
        val random = java.util.Random(11)
        jdbc.execute("SET session_replication_role = replica")
        jdbc.execute("CREATE TEMP TABLE fit_copy AS SELECT * FROM activity_file WHERE user_id = $anna")
        for (n in 1..3) {
            jdbc.update("UPDATE fit_copy SET activity_id = activity_id + ?, fit = ?", n * 1000L, ByteArray(size).also { random.nextBytes(it) })
            jdbc.execute("INSERT INTO activity_file SELECT * FROM fit_copy")
        }
        jdbc.update("UPDATE activity_file SET fit = ? WHERE user_id = ? AND length(fit) < 1000", ByteArray(size).also { random.nextBytes(it) }, anna)
        jdbc.execute("SET session_replication_role = DEFAULT")

        var written = 0L
        val events = mutableListOf<String>()
        val sink = object : java.io.OutputStream() {
            override fun write(b: Int) { written++ }
            override fun write(b: ByteArray, off: Int, len: Int) { written += len }
        }
        val real = JdbcOwnData(owner)
        val recording = object : OwnData {
            override fun <T> snapshot(userId: Long, block: (OwnDataReader) -> T): T = real.snapshot(userId) { reader ->
                block(object : OwnDataReader by reader {
                    override fun fit(activityId: Long): ByteArray? {
                        events += "read:$activityId:writtenBefore=$written"
                        return reader.fit(activityId)
                    }
                })
            }
        }
        val own = jdbc.queryForMap("SELECT username, role, created_at FROM app_user WHERE id = ?", anna)
        val info = AccountInfo(anna, own["username"] as String, own["role"] as String, (own["created_at"] as Timestamp).toInstant())
        AccountExporter(recording, clock, ZoneId.of("Europe/Amsterdam"), "1.2.3").export(info, ExportLanguage.NL, sink)

        assertThat(events).describedAs("every FIT file is read once").hasSize(4)
        val writtenBefore = events.map { it.substringAfter("writtenBefore=").toLong() }
        // The k-th read (k from 0) happens after the k files before it were written whole: at least k times the size went out.
        writtenBefore.forEachIndexed { k, bytes ->
            assertThat(bytes).describedAs("read $k of ${events[k]}: the previous files are in the sink").isGreaterThanOrEqualTo(k.toLong() * size)
        }
        assertThat(writtenBefore).isSorted()
    }

    @Test
    fun `a table without rows is an empty array, also when another person has rows in it`() {
        seedBoth()
        jdbc.update("DELETE FROM weight_goal WHERE user_id = ?", anna)
        jdbc.update("DELETE FROM feedback WHERE user_id = ?", anna)
        jdbc.update("DELETE FROM activity_file WHERE user_id = ?", anna)
        val entries = export(anna)
        assertThat(entries.text("data/weight_goal.json")).isEqualTo("[]")
        assertThat(entries.text("data/feedback.json")).isEqualTo("[]")
        assertThat(entries.map { it.first }).noneMatch { it.startsWith("fit/") || it.startsWith("feedback/") }
        assertThat(jdbc.queryForObject("SELECT count(*) FROM weight_goal WHERE user_id = ?", Long::class.java, bert)).isEqualTo(1)
    }

    @Test
    fun `a feedback row without a screenshot gives no file, and stays in the data`() {
        seedBoth()
        jdbc.update("UPDATE feedback SET screenshot = NULL WHERE user_id = ?", anna)
        val entries = export(anna)
        assertThat(entries.map { it.first }).noneMatch { it.startsWith("feedback/") }.contains("fit/1.fit")
        assertThat(entries.rows("feedback").size()).isEqualTo(1)
    }

    @Test
    fun `times are in UTC whatever the zone of the connection, and raw is the JSON as stored`() {
        seedBoth()
        jdbc.execute("SET TimeZone = 'Asia/Tokyo'")
        jdbc.update("UPDATE weight_entry SET timestamp_gmt = '2026-03-14 10:00:00+00' WHERE user_id = ?", anna)
        jdbc.update("UPDATE daily_summary SET raw = '{\"steps\": 1234, \"nested\": {\"a\": [1, 2]}}' WHERE user_id = ?", anna)
        val entries = export(anna)
        assertThat(entries.rows("weight_entry")[0].get("timestamp_gmt").asString()).isEqualTo("2026-03-14T10:00:00+00:00")
        val raw = entries.rows("daily_summary")[0].get("raw")
        assertThat(raw.isObject).describedAs("raw is an object, not a string").isTrue()
        assertThat(raw.get("steps").asInt()).isEqualTo(1234)
        assertThat(raw.get("nested").get("a").size()).isEqualTo(2)
        assertThat(jdbc.queryForObject("SHOW TimeZone", String::class.java)).describedAs("SET LOCAL ends with the transaction").isEqualTo("Asia/Tokyo")
    }

    @Test
    fun `a table of many rows comes whole and in key order, over several fetches`() {
        seedBoth()
        jdbc.update("DELETE FROM activity_heart_rate_sample")
        for (id in listOf(anna, bert)) {
            jdbc.update(
                "INSERT INTO activity_heart_rate_sample (user_id, activity_id, ts, bpm) " +
                    "SELECT ?, 1, timestamptz '2026-03-14 10:00:00+00' + (n || ' seconds')::interval, 100 + n % 50 FROM generate_series(1, 1050) n ORDER BY random()",
                id,
            )
        }
        val rows = export(anna).rows("activity_heart_rate_sample")
        assertThat(rows.size()).isEqualTo(1050)
        val times = rows.values().map { Instant.parse(it.get("ts").asString().replace("+00:00", "Z")) }
        assertThat(times).isSorted().doesNotHaveDuplicates()
    }

    @Test
    fun `account json, the README in the language of the request and the name of the file`() {
        seedBoth()
        val nl = export(anna)
        val account = json.readTree(nl.text("account.json"))
        assertThat(account.propertyNames().toList()).containsExactly("username", "role", "createdAt", "exportedAt", "server")
        assertThat(account.get("username").asString()).isEqualTo("anna")
        assertThat(account.get("role").asString()).isEqualTo("ADMIN")
        assertThat(account.get("createdAt").asString()).isEqualTo("2026-03-15T10:00:00Z")
        assertThat(account.get("exportedAt").asString()).isEqualTo("2026-12-22T23:30:00Z")
        assertThat(account.get("server").asString()).isEqualTo("1.2.3")
        assertThat(nl.text("account.json")).doesNotContain("password").doesNotContain("LEAKHASH")
        // The date is the server's: 23:30 UTC is already the 23rd in Amsterdam.
        assertThat(exporter.fileName()).isEqualTo("opencoach-2026-12-23.zip")
        assertThat(nl.text("LEESMIJ.txt")).startsWith("Dit zijn de gegevens van anna op de OpenCoach-server, gemaakt op 2026-12-23 met versie 1.2.3.\n")
            .contains("data: per onderwerp een bestand met je gegevens, in JSON. Tijden zijn in UTC.")
            .contains("Niet in dit bestand: wachtwoorden, sleutels, de geheime links van je agenda's, de apparaten waarop je bent ingelogd en de adressen voor je meldingen.")
        val en = export(anna, ExportLanguage.EN)
        assertThat(en.map { it.first }).contains("README.txt").doesNotContain("LEESMIJ.txt")
        assertThat(en.text("README.txt")).startsWith("This is the data of anna on the OpenCoach server, made on 2026-12-23 with version 1.2.3.\n")
            .contains("data: one file per subject with your data, in JSON. Times are in UTC.")
            .contains("Not in this file: passwords, keys, the secret links of your calendars, the devices you are logged in on and the addresses for your notifications.")
        assertThat(ExportLanguage.of(null)).isEqualTo(ExportLanguage.NL)
        assertThat(ExportLanguage.of("fr")).isEqualTo(ExportLanguage.NL)
        assertThat(ExportLanguage.of("en")).isEqualTo(ExportLanguage.EN)
    }

    @Test
    fun `a person with no data gets a complete ZIP of empty tables`() {
        val entries = export(bert)
        assertThat(entries.map { it.first }).isEqualTo(listOf("LEESMIJ.txt", "account.json") + OwnTables.EXPORTED.map { "data/${it.name}.json" })
        assertThat(entries.drop(2).map { String(it.second) }).allMatch { it == "[]" }
    }
}
