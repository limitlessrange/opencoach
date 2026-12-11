package dev.garmincoach.app.web

import dev.garmincoach.app.support.ALLOWED_ORIGIN
import dev.garmincoach.app.support.MutableClock
import dev.garmincoach.app.support.PostgresTestContainer
import dev.garmincoach.app.support.NoOwnerScope
import dev.garmincoach.app.support.OwnerScopeExtension
import dev.garmincoach.app.support.TestDatabase
import org.junit.jupiter.api.extension.ExtendWith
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
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.ResultActionsDsl
import org.springframework.test.web.servlet.delete
import org.springframework.test.web.servlet.get
import org.springframework.test.web.servlet.put
import java.time.Clock
import java.time.Instant

/**
 * ADR 0016 sections 3 to 5 on real Postgres: Spring wiring, V11, the bundled library, Done writing the journal in ONE
 * transaction and the undo semantics through `/api/journal`.
 */
@SpringBootTest(
    properties = [
        "garmincoach.sync.zone=UTC",
        "garmincoach.sync.run-on-startup=false",
        "garmincoach.scheduling.enabled=false",
    ],
)
@AutoConfigureMockMvc
@ExtendWith(OwnerScopeExtension::class)
@NoOwnerScope
@Import(PostgresTestContainer::class, BodyCoachEndToEndTest.TestConfig::class)
class BodyCoachEndToEndTest {

    @TestConfiguration(proxyBeanMethods = false)
    class TestConfig {
        @Bean
        @Primary
        fun movingClock(): Clock = MutableClock(Instant.parse("2026-11-23T10:00:00Z"))
    }

    @Autowired lateinit var mvc: MockMvc
    @Autowired lateinit var postgres: TestDatabase

    /** Setup and inspection as the database owner: sees every row, whatever the scope (ADR 0019 U4). */
    private val jdbc: JdbcTemplate get() = postgres.owner

    private val stretch = "Seated_Floor_Hamstring_Stretch"
    private val other = "Hamstring_Stretch"
    private val part = "hamstring-inner-right"

    @BeforeEach
    fun reset() {
        jdbc.execute("TRUNCATE body_log, journal_entry, journal_moment, exercise_done CASCADE")
        jdbc.update(
            """
            INSERT INTO body_log (user_id, calendar_date, part, kind, severity, source, created_at, updated_at)
            VALUES (?, '2026-11-23', 'hamstring-inner-right', 'STIFF', 'MILD', 'USER', now(), now())
            """.trimIndent(),
            postgres.ownerId(),
        )
    }

    @AfterEach
    fun dropTrigger() {
        jdbc.execute("DROP TRIGGER IF EXISTS fail_entry ON journal_entry")
        jdbc.execute("DROP TRIGGER IF EXISTS fail_done ON exercise_done")
        jdbc.execute("DROP FUNCTION IF EXISTS refuse()")
    }

    private fun put(path: String, body: String?): ResultActionsDsl = mvc.put(path) {
        contentType = MediaType.APPLICATION_JSON
        if (body != null) content = body
        header("Origin", ALLOWED_ORIGIN)
    }

    private fun remove(path: String): ResultActionsDsl = mvc.delete(path) { header("Origin", ALLOWED_ORIGIN) }

    private fun entryParts(): List<String?> =
        jdbc.queryForList("SELECT unnest(parts) FROM journal_entry WHERE item = 'STRETCHING' AND calendar_date = '2026-11-23'", String::class.java)

    private fun entries() = jdbc.queryForObject("SELECT count(*) FROM journal_entry WHERE item = 'STRETCHING'", Int::class.java)

    private fun marks() = jdbc.queryForObject("SELECT count(*) FROM exercise_done", Int::class.java)

    @Test
    fun `the suggestions of an open spot come from the bundled library`() {
        mvc.get("/api/body/suggestions").andExpect {
            status { isOk() }
            jsonPath("$.date") { value("2026-11-23") }
            jsonPath("$.spots.length()") { value(1) }
            jsonPath("$.spots[0].part") { value(part) }
            jsonPath("$.spots[0].mode") { value("STRETCH") }
            jsonPath("$.spots[0].exercises[0].id") { value(stretch) }
            jsonPath("$.held.length()") { value(0) }
        }
    }

    @Test
    fun `Done writes the STRETCHING entry that the journal then shows with the part, and undo removes both`() {
        put("/api/exercises/$stretch/done", """{"part": "$part"}""").andExpect {
            status { isOk() }
            jsonPath("$.spot.exercises[?(@.id == '$stretch')].doneToday") { value(true) }
        }

        assertThat(entryParts()).containsExactly(part)
        assertThat(jdbc.queryForObject("SELECT created_journal FROM exercise_done", Boolean::class.java)).isTrue()
        mvc.get("/api/journal").andExpect { jsonPath("$.today.entries[?(@.item == 'STRETCHING')].parts[0]") { value(part) } }

        remove("/api/exercises/$stretch/done?part=$part").andExpect { status { isOk() } }

        assertThat(marks()).isZero()
        assertThat(entries()).isZero()
    }

    @Test
    fun `an entry the user made by hand survives undo, a second stretch keeps the part until it is undone too`() {
        put("/api/journal/today/STRETCHING", """{"time": "07:30"}""").andExpect { status { isOk() } }
        put("/api/exercises/$stretch/done", """{"part": "$part"}""")
        put("/api/exercises/$other/done", """{"part": "$part"}""")
        assertThat(entryParts()).containsExactly(part)
        assertThat(jdbc.queryForList("SELECT created_journal FROM exercise_done", Boolean::class.java)).containsOnly(false)

        remove("/api/exercises/$stretch/done?part=$part")
        assertThat(entryParts()).containsExactly(part)
        remove("/api/exercises/$other/done?part=$part")

        assertThat(entries()).isEqualTo(1)
        assertThat(entryParts()).isEmpty()
        assertThat(jdbc.queryForObject("SELECT time_local::text FROM journal_entry WHERE item = 'STRETCHING'", String::class.java)).isEqualTo("07:30:00")
    }

    @Test
    fun `a strength exercise is marked done without a journal entry`() {
        put("/api/exercises/Dumbbell_Incline_Row/done", """{"part": "$part"}""").andExpect { status { isOk() } }

        assertThat(marks()).isEqualTo(1)
        assertThat(entries()).isZero()
    }

    private fun refuse(table: String, name: String, events: String) {
        jdbc.execute("CREATE OR REPLACE FUNCTION refuse() RETURNS trigger AS ${'$'}${'$'} BEGIN RAISE EXCEPTION 'write refused'; END ${'$'}${'$'} LANGUAGE plpgsql")
        jdbc.execute("CREATE TRIGGER $name BEFORE $events ON $table FOR EACH ROW EXECUTE FUNCTION refuse()")
    }

    @Test
    fun `Done is ONE transaction, when the journal write fails the mark is not stored either`() {
        refuse("journal_entry", "fail_entry", "INSERT")

        put("/api/exercises/$stretch/done", """{"part": "$part"}""").andExpect { status { isInternalServerError() } }

        assertThat(marks()).isZero()
        assertThat(entries()).isZero()
    }

    @Test
    fun `Done is ONE transaction, when the mark write fails the journal entry is not stored either`() {
        refuse("exercise_done", "fail_done", "INSERT")

        put("/api/exercises/$stretch/done", """{"part": "$part"}""").andExpect { status { isInternalServerError() } }

        assertThat(entries()).isZero()
        assertThat(marks()).isZero()
    }

    @Test
    fun `undo is ONE transaction, when the journal DELETE is refused the done row is still there`() {
        put("/api/exercises/$stretch/done", """{"part": "$part"}""")
        refuse("journal_entry", "fail_entry", "DELETE")

        remove("/api/exercises/$stretch/done?part=$part").andExpect { status { isInternalServerError() } }

        assertThat(marks()).isEqualTo(1)
        assertThat(entries()).isEqualTo(1)
    }

    @Test
    fun `undo is ONE transaction, when the journal UPDATE is refused the done row is still there`() {
        put("/api/exercises/$stretch/done", """{"part": "$part"}""")
        put("/api/exercises/$other/done", """{"part": "abs"}""")
        refuse("journal_entry", "fail_entry", "UPDATE")

        remove("/api/exercises/$other/done?part=abs").andExpect { status { isInternalServerError() } }

        assertThat(marks()).isEqualTo(2)
        assertThat(entryParts()).containsExactlyInAnyOrder(part, "abs")
    }
}
