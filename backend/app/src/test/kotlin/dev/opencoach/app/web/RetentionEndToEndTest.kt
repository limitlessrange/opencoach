package dev.opencoach.app.web

import dev.opencoach.app.scheduling.OwnRetentionJob
import dev.opencoach.app.support.ALLOWED_ORIGIN
import dev.opencoach.app.support.ALL_DATA_TABLES
import dev.opencoach.app.support.PostgresTestContainer
import dev.opencoach.app.support.TestDatabase
import dev.opencoach.app.support.truncateData
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.test.context.TestConfiguration
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Import
import org.springframework.context.annotation.Primary
import org.springframework.http.MediaType
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.get
import org.springframework.test.web.servlet.put
import tools.jackson.databind.json.JsonMapper
import java.nio.file.Files
import java.nio.file.Path
import java.sql.Timestamp
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset

/**
 * ADR 0049 section 2.5 (#46) end to end with login OFF: the person is the owner, as on every data endpoint. The 409 without the yes, a longer
 * period without it, both keys, the numbers, and the previews against `retention.json`. Saving removes nothing: only the nightly job does.
 */
@SpringBootTest(
    properties = [
        "garmincoach.sync.zone=Europe/Amsterdam",
        "garmincoach.sync.enabled=false",
        "garmincoach.sync.run-on-startup=false",
        "garmincoach.scheduling.enabled=false",
    ],
)
@AutoConfigureMockMvc
@Import(PostgresTestContainer::class, RetentionEndToEndTest.TestBeans::class)
class RetentionEndToEndTest {

    @TestConfiguration(proxyBeanMethods = false)
    class TestBeans {
        @Bean
        @Primary
        fun fixedClock(): Clock = Clock.fixed(Instant.parse("2026-12-22T12:00:00Z"), ZoneOffset.UTC)
    }

    @Autowired lateinit var mvc: MockMvc
    @Autowired lateinit var postgres: TestDatabase
    @Autowired lateinit var job: OwnRetentionJob

    private val json = JsonMapper.builder().build()
    private val fixture = json.readTree(Files.readString(Path.of("../../docs/adr/0049-fixtures/retention.json")))

    @BeforeEach
    fun clean() {
        postgres.owner.truncateData(ALL_DATA_TABLES)
        postgres.owner.update("DELETE FROM app_user WHERE username LIKE 'retention-%'")
    }

    @AfterEach
    fun removePeople() {
        postgres.owner.update("DELETE FROM app_user WHERE username LIKE 'retention-%'")
    }

    private val owner get() = postgres.ownerId()

    private fun put(body: String?) = mvc.put("/api/account/retention") {
        contentType = MediaType.APPLICATION_JSON
        header("Origin", ALLOWED_ORIGIN)
        if (body != null) content = body
    }.andReturn().response

    private fun get(path: String) = mvc.get(path).andReturn().response

    private fun stored(): String? = postgres.owner.queryForList(
        "SELECT COALESCE(history_months::text, '-') || '/' || COALESCE(chat_months::text, '-') FROM data_retention WHERE user_id = ?", String::class.java, owner,
    ).singleOrNull()

    private fun store(history: Int?, chats: Int?) {
        postgres.owner.update("DELETE FROM data_retention WHERE user_id = ?", owner)
        postgres.owner.update("INSERT INTO data_retention (user_id, history_months, chat_months, updated_at) VALUES (?, ?, ?, now())", owner, history, chats)
    }

    @Test
    fun `without a choice the answer is everything, null and null`() {
        val response = get("/api/account/retention")

        assertThat(response.status).isEqualTo(200)
        assertThat(json.readTree(response.contentAsString)).isEqualTo(fixture.get("everything"))
    }

    @Test
    fun `a shorter period needs the yes, without it 409 RETENTION_CONFIRM_REQUIRED and nothing is stored, with it the choice is stored and answered`() {
        val refused = put("""{"history":60,"chats":null}""")
        assertThat(refused.status).isEqualTo(409)
        assertThat(refused.contentAsString).contains("\"code\":\"RETENTION_CONFIRM_REQUIRED\"")
        assertThat(put("""{"history":60,"chats":null,"confirmed":false}""").status).isEqualTo(409)
        assertThat(stored()).describedAs("nothing written").isNull()

        val saved = put("""{"history":60,"chats":null,"confirmed":true}""")
        assertThat(saved.status).isEqualTo(200)
        assertThat(saved.contentAsString).isEqualTo("""{"history":60,"chats":null}""")
        assertThat(get("/api/account/retention").contentAsString).isEqualTo("""{"history":60,"chats":null}""")
    }

    @Test
    fun `a longer period, or none, needs no yes, and a shorter one again does`() {
        store(12, 3)

        assertThat(put("""{"history":24,"chats":12}""").status).isEqualTo(200)
        assertThat(put("""{"history":null,"chats":null}""").status).describedAs("back to everything").isEqualTo(200)
        assertThat(stored()).isEqualTo("-/-")
        assertThat(get("/api/account/retention").contentAsString).isEqualTo("""{"history":null,"chats":null}""")

        assertThat(put("""{"history":24,"chats":null}""").status).describedAs("from everything to 2 years").isEqualTo(409)
    }

    @Test
    fun `every row of the fixture's table of confirmations answers as it says`() {
        for (case in fixture.get("needsConfirmation").values()) {
            val before = case.get("stored")
            val after = case.get("put")
            store(before.get("history").takeUnless { it.isNull }?.asInt(), before.get("chats").takeUnless { it.isNull }?.asInt())
            val response = put("""{"history":${after.get("history")},"chats":${after.get("chats")}}""")
            assertThat(response.status).describedAs(case.toString()).isEqualTo(if (case.get("needed").asBoolean()) 409 else 200)
        }
        val chosen = fixture.get("put")
        store(24, 3)
        assertThat(put(chosen.toString()).status).isEqualTo(200)
        assertThat(stored()).describedAs("history sent, chats not: chats stays 3").isEqualTo("12/3")
    }

    @Test
    fun `a PUT of one group leaves the other as stored, on every row of putOneGroup, and an explicit null is a choice`() {
        for (case in fixture.get("putOneGroup").values()) {
            val before = case.get("stored")
            store(before.get("history").takeUnless { it.isNull }?.asInt(), before.get("chats").takeUnless { it.isNull }?.asInt())
            val response = put(case.get("put").toString())
            assertThat(response.status).describedAs("${case}: ${response.contentAsString}").isEqualTo(200)
            assertThat(json.readTree(response.contentAsString)).describedAs(case.toString()).isEqualTo(case.get("after"))
            assertThat(json.readTree(get("/api/account/retention").contentAsString)).describedAs(case.toString()).isEqualTo(case.get("after"))
        }
        // Without a row, the first PUT sends one group; the group that was not sent is not shortened, so it needs no yes.
        postgres.owner.update("DELETE FROM data_retention WHERE user_id = ?", owner)
        assertThat(put("""{"chats":3}""").status).describedAs("null to 3 months is shorter, and unconfirmed").isEqualTo(409)
        assertThat(put("""{"history":null}""").status).describedAs("keeping everything needs no yes").isEqualTo(200)
        assertThat(stored()).describedAs("nothing changed, nothing written").isNull()
        assertThat(put("""{"chats":3,"confirmed":true}""").contentAsString).isEqualTo("""{"history":null,"chats":3}""")
    }

    @Test
    fun `two PUTs at once, one for each group, both survive, whichever is first`() {
        repeat(8) {
            postgres.owner.update("DELETE FROM data_retention WHERE user_id = ?", owner)
            val pool = java.util.concurrent.Executors.newFixedThreadPool(2)
            try {
                val start = java.util.concurrent.CountDownLatch(1)
                val history = pool.submit<Int> { start.await(); put("""{"history":12,"confirmed":true}""").status }
                val chats = pool.submit<Int> { start.await(); put("""{"chats":3,"confirmed":true}""").status }
                start.countDown()
                assertThat(history.get(30, java.util.concurrent.TimeUnit.SECONDS)).isEqualTo(200)
                assertThat(chats.get(30, java.util.concurrent.TimeUnit.SECONDS)).isEqualTo(200)
            } finally {
                pool.shutdownNow()
            }
            assertThat(stored()).describedAs("round $it: the second write must have started from the first").isEqualTo("12/3")
        }
    }

    @Test
    fun `at least one key is required, only the allowed numbers count, and each refusal is 400 INVALID_PARAMETER and stores nothing`() {
        for (body in listOf(
            """{}""", """{"confirmed":true}""", """{"history":6,"chats":3}""", """[1]""", """"text"""", """null""", """{"history":12,"chats":3,"confirmed":"yes"}""",
            """{"history":6,"chats":null}""", """{"history":3,"chats":null}""", """{"history":null,"chats":6}""", """{"history":12,"chats":24}""",
            """{"history":"12","chats":null}""", """{"history":12.5,"chats":null}""", """{"history":true,"chats":null}""", """{"history":12.0,"chats":null}""",
            """{"history":-12,"chats":null}""", """{"history":0,"chats":null}""", """{"history":99999999999,"chats":null}""",
            """not json""",
        )) {
            val response = put(body)
            assertThat(response.status).describedAs("body $body: ${response.contentAsString}").isEqualTo(400)
            assertThat(stored()).describedAs("after $body").isNull()
        }
        assertThat(put(null).status).describedAs("no body").isEqualTo(400)
        assertThat(put("""{"history":12,"chats":3}""").contentAsString).contains("RETENTION_CONFIRM_REQUIRED")
        assertThat(put("""{"history":12,"chats":3,"confirmed":true,"extra":1}""").status).describedAs("an extra key is ignored, as everywhere").isEqualTo(200)
    }

    private fun rows(table: String, user: Long): Int = checkNotNull(postgres.owner.queryForObject("SELECT count(*) FROM $table WHERE user_id = ?", Int::class.java, user))

    private fun person(name: String, disabled: Boolean): Long = checkNotNull(
        postgres.owner.queryForObject(
            "INSERT INTO app_user (username, password_hash, role, created_at, disabled_at) VALUES (?, 'h', 'USER', now(), ${if (disabled) "now()" else "NULL"}) RETURNING id",
            Long::class.java, name,
        ),
    )

    private fun oldAndRecentRows(user: Long) {
        postgres.owner.update("INSERT INTO daily_summary (user_id, calendar_date, steps, raw, synced_at) VALUES (?, DATE '2019-01-01', 1, '{}', now()), (?, DATE '2026-12-01', 1, '{}', now())", user, user)
        postgres.owner.update(
            "INSERT INTO coach_message (user_id, id, role, text, created_at) VALUES (?, 1, 'USER', 'old', ?), (?, 2, 'USER', 'recent', ?)",
            user, Timestamp.from(Instant.parse("2019-01-01T10:00:00Z")), user, Timestamp.from(Instant.parse("2026-12-20T10:00:00Z")),
        )
    }

    @Test
    fun `saving removes nothing, the nightly job does, through the app role, for the person who chose and a disabled one too, and not for anyone else`() {
        val bert = person("retention-bert", disabled = false)
        val cora = person("retention-cora", disabled = true)
        val dirk = person("retention-dirk", disabled = false)
        for (user in listOf(owner, bert, cora, dirk)) oldAndRecentRows(user)

        assertThat(put("""{"history":12,"chats":3,"confirmed":true}""").status).isEqualTo(200)

        for (table in listOf("daily_summary", "coach_message")) assertThat(rows(table, owner)).describedAs("saving removes nothing: $table").isEqualTo(2)

        // The others chose a long time ago (the owner's choice is only now: the job leaves it for tonight, so that it can still be turned back).
        for (user in listOf(bert, cora)) {
            postgres.owner.update(
                "INSERT INTO data_retention (user_id, history_months, chat_months, updated_at) VALUES (?, 12, 3, ?)", user, Timestamp.from(Instant.parse("2026-12-01T00:00:00Z")),
            )
        }
        assertThat(job.purge()).describedAs("the owner's choice is of this minute").isEqualTo(4)
        assertThat(rows("daily_summary", owner)).isEqualTo(2)

        postgres.owner.update("UPDATE data_retention SET updated_at = ? WHERE user_id = ?", Timestamp.from(Instant.parse("2026-12-01T00:00:00Z")), owner)
        assertThat(job.purge()).describedAs("the owner's 2 old rows").isEqualTo(2)

        for (user in listOf(owner, bert, cora)) {
            assertThat(rows("daily_summary", user)).describedAs("daily_summary of $user: the old day went, the recent one stays").isEqualTo(1)
            assertThat(rows("coach_message", user)).describedAs("coach_message of $user").isEqualTo(1)
        }
        assertThat(rows("daily_summary", cora)).isEqualTo(1)
        assertThat(rows("daily_summary", dirk)).describedAs("no choice, no deletion").isEqualTo(2)
        assertThat(rows("coach_message", dirk)).isEqualTo(2)
        assertThat(job.purge()).describedAs("a second run").isZero()
    }

    @Test
    fun `the previews count what a choice would remove, the numbers of the fixture, and ask only what was asked`() {
        // One old day (daily_summary, sleep, food_entry, journal_entry of the same date count once), the first day kept itself, one old workout, one kept workout.
        val day = "2025-06-01"
        postgres.owner.update("INSERT INTO daily_summary (user_id, calendar_date, steps, raw, synced_at) VALUES (?, DATE '$day', 1, '{}', now())", owner)
        postgres.owner.update("INSERT INTO daily_summary (user_id, calendar_date, steps, raw, synced_at) VALUES (?, DATE '2025-12-22', 1, '{}', now())", owner)
        postgres.owner.update("INSERT INTO sleep (user_id, calendar_date, score_overall, raw, synced_at) VALUES (?, DATE '$day', 70, '{}', now())", owner)
        postgres.owner.update(
            "INSERT INTO manual_workout (user_id, id, workout_date, kind, title, minutes, intensity, distance_km, plan_item, created_at, updated_at) " +
                "VALUES (?, 1, DATE '$day', 'RUN', 'old', 30, 'EASY', 4.5, NULL, now(), now()), (?, 2, DATE '2025-12-22', 'RUN', 'kept', 30, 'EASY', 4.5, NULL, now(), now())",
            owner, owner,
        )

        val historyOnly = get("/api/account/retention/preview?history=12")
        assertThat(historyOnly.status).isEqualTo(200)
        assertThat(json.readTree(historyOnly.contentAsString)).isEqualTo(fixture.get("previewHistoryOnly"))

        val nothing = get("/api/account/retention/preview?history=60")
        assertThat(json.readTree(nothing.contentAsString)).isEqualTo(fixture.get("previewNothing"))
    }

    @Test
    fun `the chat preview counts the messages before the start of the first day kept, in the server's zone`() {
        // 3 months before 2026-12-22 is 2026-09-22; its start in Amsterdam (summer time) is 2026-09-21T22:00:00Z.
        for ((id, at) in listOf(1 to "2026-09-21T21:59:59Z", 2 to "2026-09-21T22:00:00Z", 3 to "2026-09-23T10:00:00Z")) {
            postgres.owner.update("INSERT INTO coach_message (user_id, id, role, text, created_at) VALUES (?, ?, 'USER', 'x', ?)", owner, id, Timestamp.from(Instant.parse(at)))
        }

        val both = json.readTree(get("/api/account/retention/preview?history=12&chats=3").contentAsString)

        assertThat(both.get("chats").toString()).isEqualTo("""{"keepFrom":"2026-09-22","messages":1}""")
        assertThat(both.get("history").get("keepFrom").asString()).isEqualTo("2025-12-22")
        assertThat(json.readTree(get("/api/account/retention/preview?chats=12").contentAsString).get("history").isNull).isTrue()
    }

    @Test
    fun `a preview without either, with another number or with text is 400 INVALID_PARAMETER`() {
        for (path in listOf(
            "/api/account/retention/preview", "/api/account/retention/preview?history=6", "/api/account/retention/preview?chats=24",
            "/api/account/retention/preview?history=abc", "/api/account/retention/preview?chats=", "/api/account/retention/preview?history=12&chats=x",
        )) {
            val response = get(path)
            assertThat(response.status).describedAs(path).isEqualTo(400)
            assertThat(response.contentAsString).describedAs(path).contains("INVALID_PARAMETER")
        }
    }
}
