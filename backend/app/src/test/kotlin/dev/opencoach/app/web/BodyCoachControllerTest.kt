package dev.opencoach.app.web

import dev.opencoach.core.TEST_USER
import dev.opencoach.app.support.WebMvcCurrentUser
import dev.opencoach.app.support.ALLOWED_ORIGIN
import dev.opencoach.core.body.BodyKind
import dev.opencoach.core.body.BodyLogRow
import dev.opencoach.core.model.BodyPart
import dev.opencoach.core.body.BodySeverity
import dev.opencoach.core.body.BodySource
import dev.opencoach.core.bodycoach.BodyCoach
import dev.opencoach.core.bodycoach.BodyCoachService
import dev.opencoach.core.bodycoach.DirectTransactions
import dev.opencoach.core.bodycoach.FakeExerciseDone
import dev.opencoach.core.journal.FakeJournalRepository
import dev.opencoach.core.journal.JournalItem
import dev.opencoach.core.journal.StretchingJournal
import dev.opencoach.core.bodycoach.port.ExerciseLibrarySource
import dev.opencoach.core.strength.FakeStrengthQueries
import dev.opencoach.core.strength.StrengthService
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.TestConfiguration
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Import
import org.springframework.http.MediaType
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.ResultActionsDsl
import org.springframework.test.web.servlet.delete
import org.springframework.test.web.servlet.get
import org.springframework.test.web.servlet.put
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** ADR 0016 section 5 endpoints, error codes, photos and the ADR 0002 section 6 filter on the writes. Today = 2026-11-23. */
@WebMvcTest(controllers = [BodyCoachController::class], properties = ["garmincoach.sync.zone=UTC"])
@Import(StrengthWiring::class, BodyCoachControllerTest.Wiring::class, WebMvcCurrentUser::class)
class BodyCoachControllerTest {

    @TestConfiguration(proxyBeanMethods = false)
    class Wiring {
        @Bean fun exerciseDone() = FakeExerciseDone()
        @Bean fun journal() = FakeJournalRepository()
        @Bean fun bodyCoachService(
            bodyLog: FakeBodyLogRepository, source: ExerciseLibrarySource, coach: BodyCoach, done: FakeExerciseDone, journal: FakeJournalRepository,
            strength: StrengthService, clock: Clock,
        ) = BodyCoachService(bodyLog, source, coach, done, StretchingJournal(journal), strength, DirectTransactions, clock, ZoneId.of("UTC"))
    }

    @Autowired lateinit var mvc: MockMvc
    @Autowired lateinit var bodyLog: FakeBodyLogRepository
    @Autowired lateinit var queries: FakeStrengthQueries
    @Autowired lateinit var done: FakeExerciseDone
    @Autowired lateinit var journal: FakeJournalRepository

    private val stretch = "Seated_Floor_Hamstring_Stretch"
    private val part = "hamstring-inner-right"
    private val today = LocalDate.of(2026, 11, 23)

    @BeforeEach
    fun reset() {
        bodyLog.rows.clear()
        queries.stored.clear()
        done.rows.clear()
        journal.entries.clear()
        val at = Instant.parse("2026-11-23T08:00:00Z")
        bodyLog.rows += BodyLogRow(today, BodyPart.HAMSTRING_INNER_RIGHT, BodyKind.STIFF, BodySeverity.MILD, null, null, null, BodySource.USER, at, at)
    }

    private fun write(path: String, body: String?, origin: String? = ALLOWED_ORIGIN) = mvc.put(path) {
        contentType = MediaType.APPLICATION_JSON
        if (body != null) content = body
        if (origin != null) header("Origin", origin)
    }

    private fun remove(path: String, origin: String? = ALLOWED_ORIGIN) = mvc.delete(path) { if (origin != null) header("Origin", origin) }

    private fun ResultActionsDsl.problem(status: Int, code: String) = andExpect {
        status { isEqualTo(status) }
        content { contentTypeCompatibleWith("application/problem+json") }
        jsonPath("$.code") { value(code) }
        jsonPath("$.status") { value(status) }
    }

    // --- reads ---------------------------------------------------------------------------------------------------

    @Test
    fun `an unknown part is 400 INVALID_PART with fixed text`() {
        mvc.get("/api/body/suggestions/lower-back-left").problem(400, "INVALID_PART")
        mvc.get("/api/body/suggestions/not-a-part").andExpect { jsonPath("$.detail") { value("Unknown body part") } }
    }

    @Test
    fun `an unknown exercise is 404 UNKNOWN_EXERCISE`() {
        mvc.get("/api/exercises/Nope").problem(404, "UNKNOWN_EXERCISE")
    }

    @Test
    fun `a photo is image jpeg with the immutable cache header and the bytes of the file`() {
        val result = mvc.get("/api/exercises/$stretch/photos/1").andExpect {
            status { isOk() }
            header { string("Content-Type", "image/jpeg") }
            header { string("Cache-Control", "public, max-age=31536000, immutable") }
        }.andReturn().response.contentAsByteArray

        val expected = javaClass.getResourceAsStream("/library/photos/$stretch/1.jpg")?.use { it.readAllBytes() }
        assertThat(result).isNotEmpty().isEqualTo(expected)
        // JPEG magic number
        assertThat(result.take(3).map { it.toInt() and 0xFF }).containsExactly(0xFF, 0xD8, 0xFF)
    }

    @Test
    fun `an unknown exercise, a photo number past the count and a non-numeric number are all 404`() {
        mvc.get("/api/exercises/Nope/photos/0").andExpect { status { isNotFound() } }
        mvc.get("/api/exercises/$stretch/photos/2").andExpect { status { isNotFound() } }
        mvc.get("/api/exercises/$stretch/photos/abc").andExpect { status { isNotFound() } }
        mvc.get("/api/exercises/$stretch/photos/-1").andExpect { status { isNotFound() } }
        mvc.get("/api/exercises/$stretch/photos/00").andExpect { status { isNotFound() } }
        mvc.get("/api/exercises/$stretch/photos/99999999999").andExpect { status { isNotFound() } }
    }

    // --- writes --------------------------------------------------------------------------------------------------

    @Test
    fun `PUT done is 200 with the part's suggestions, marks the row done and writes the STRETCHING entry`() {
        write("/api/exercises/$stretch/done", """{"part": "$part"}""").andExpect {
            status { isOk() }
            jsonPath("$.part") { value(part) }
            jsonPath("$.open") { value(true) }
            jsonPath("$.spot.exercises[?(@.id == '$stretch')].doneToday") { value(true) }
        }

        assertThat(done.rows).hasSize(1)
        assertThat(journal.find(TEST_USER, today, JournalItem.STRETCHING)?.parts).containsExactly(BodyPart.HAMSTRING_INNER_RIGHT)
    }

    @Test
    fun `PUT done twice is idempotent`() {
        repeat(2) { write("/api/exercises/$stretch/done", """{"part": "$part"}""").andExpect { status { isOk() } } }

        assertThat(done.rows).hasSize(1)
    }

    @Test
    fun `DELETE done is 200, reverts the mark and the entry, and nothing to delete is 200 too`() {
        write("/api/exercises/$stretch/done", """{"part": "$part"}""")

        repeat(2) {
            remove("/api/exercises/$stretch/done?part=$part").andExpect {
                status { isOk() }
                jsonPath("$.spot.exercises[?(@.id == '$stretch')].doneToday") { value(false) }
            }
        }

        assertThat(done.rows).isEmpty()
        assertThat(journal.entries).isEmpty()
    }

    @Test
    fun `a missing, unknown or malformed part is 400 INVALID_PART on PUT and DELETE, and stores nothing`() {
        for (body in listOf(null, "", "{}", """{"part": null}""", """{"part": 7}""", """{"part": "nope"}""", """{"part": "lower-back-left"}""", "[]", "{broken")) {
            write("/api/exercises/$stretch/done", body).problem(400, "INVALID_PART")
        }
        remove("/api/exercises/$stretch/done").problem(400, "INVALID_PART")
        remove("/api/exercises/$stretch/done?part=nope").problem(400, "INVALID_PART")

        assertThat(done.rows).isEmpty()
        assertThat(journal.entries).isEmpty()
    }

    @Test
    fun `an unknown exercise together with an invalid part is 400 INVALID_PART, the part is checked first`() {
        write("/api/exercises/Nope/done", """{"part": "nope"}""").problem(400, "INVALID_PART")
        write("/api/exercises/Nope/done", null).problem(400, "INVALID_PART")
        remove("/api/exercises/Nope/done?part=nope").problem(400, "INVALID_PART")
        remove("/api/exercises/Nope/done").problem(400, "INVALID_PART")
    }

    @Test
    fun `an unknown exercise is 404 UNKNOWN_EXERCISE on PUT and DELETE`() {
        write("/api/exercises/Nope/done", """{"part": "$part"}""").problem(404, "UNKNOWN_EXERCISE")
        remove("/api/exercises/Nope/done?part=$part").problem(404, "UNKNOWN_EXERCISE")
    }

    @Test
    fun `ADR 0002 section 6 a write without or from a foreign Origin is 403 and stores nothing`() {
        for (origin in listOf(null, "https://evil.example", "http://127.0.0.1:3001")) {
            write("/api/exercises/$stretch/done", """{"part": "$part"}""", origin).andExpect { status { isForbidden() } }
            remove("/api/exercises/$stretch/done?part=$part", origin).andExpect { status { isForbidden() } }
        }

        assertThat(done.rows).isEmpty()
        assertThat(journal.entries).isEmpty()
    }

    @Test
    fun `a foreign Origin cannot delete an existing mark`() {
        write("/api/exercises/$stretch/done", """{"part": "$part"}""")

        remove("/api/exercises/$stretch/done?part=$part", "https://evil.example").andExpect { status { isForbidden() } }

        assertThat(done.rows).hasSize(1)
    }
}
