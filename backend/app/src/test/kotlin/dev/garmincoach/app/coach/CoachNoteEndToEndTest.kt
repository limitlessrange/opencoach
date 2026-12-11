package dev.garmincoach.app.coach

import com.jayway.jsonpath.JsonPath
import dev.garmincoach.app.support.ALLOWED_ORIGIN
import dev.garmincoach.app.support.NoOwnerScope
import dev.garmincoach.app.support.OwnerScopeExtension
import dev.garmincoach.app.support.PostgresTestContainer
import dev.garmincoach.app.support.TestDatabase
import dev.garmincoach.app.week.SwitchableModels
import dev.garmincoach.core.coach.FakeLanguageModel
import dev.garmincoach.core.coach.port.ModelException
import dev.garmincoach.core.coach.port.ModelPurpose
import dev.garmincoach.core.coach.port.ModelReply
import dev.garmincoach.core.coach.port.ModelStatus
import dev.garmincoach.core.coach.port.ModelStop
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.beans.factory.annotation.Qualifier
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.test.context.TestConfiguration
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.boot.webmvc.test.autoconfigure.MockMvcPrint
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Import
import org.springframework.context.annotation.Primary
import org.springframework.http.HttpMethod
import org.springframework.http.MediaType
import org.springframework.mock.web.MockHttpServletResponse
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import java.util.concurrent.CountDownLatch
import java.util.concurrent.ExecutorService
import java.util.concurrent.TimeUnit

/** Sunday 2026-11-29 10:00 UTC: MORNING. */
private val NOW: Instant = Instant.parse("2026-11-29T10:00:00Z")

/**
 * ADR 0027 end to end (REST -> core -> Postgres, the generation on the coach executor): `GET /api/coach/note` answers NONE, WRITING
 * and READY, never calls the model in the request thread, generates once, stores FAILED for a refused note, and the chat then knows
 * the note.
 */
@SpringBootTest(
    properties = [
        "garmincoach.sync.zone=UTC",
        "garmincoach.sync.run-on-startup=false",
        "garmincoach.scheduling.enabled=false",
    ],
)
@AutoConfigureMockMvc(print = MockMvcPrint.NONE)
@ExtendWith(OwnerScopeExtension::class)
@NoOwnerScope
@Import(PostgresTestContainer::class, CoachNoteEndToEndTest.TestConfig::class)
class CoachNoteEndToEndTest {

    @TestConfiguration(proxyBeanMethods = false)
    class TestConfig {
        @Bean
        @Primary
        fun testApiKeySupplier(): dev.garmincoach.garmin.ApiKeySupplier = dev.garmincoach.garmin.ApiKeySupplier { "test-api-key" }

        @Bean
        @Primary
        fun fixedClock(): Clock = Clock.fixed(NOW, ZoneOffset.UTC)

        @Bean
        @Primary
        fun switchableModels() = SwitchableModels()
    }

    @Autowired lateinit var mvc: MockMvc
    @Autowired lateinit var postgres: TestDatabase
    @Autowired lateinit var models: SwitchableModels
    @Autowired @Qualifier("coachExecutor") lateinit var coach: ExecutorService

    @BeforeEach
    fun clean() {
        listOf("coach_daily_note", "coach_action", "coach_message", "coach_profile").forEach { postgres.owner.update("DELETE FROM $it") }
        models.model = FakeLanguageModel(ModelStatus.NOT_CONFIGURED) { _, _ -> error("no model") }
    }

    private fun call(method: String, path: String, body: String? = null): MockHttpServletResponse {
        val request = MockMvcRequestBuilders.request(HttpMethod.valueOf(method), path)
        if (method != "GET") {
            request.header("Origin", ALLOWED_ORIGIN).contentType(MediaType.APPLICATION_JSON)
            if (body != null) request.content(body)
        }
        return mvc.perform(request).andReturn().response
    }

    private fun profile(enabled: Boolean) {
        val r = call(
            "PUT", "/api/coach/profile",
            """{"enabled":$enabled,"intakeDone":true,"goalText":"","weightGoalKg":null,"weightGoalDate":null,"sessionsPerWeek":null,"fixedSessions":[],
               "earliest":"06:30","latestEnd":"21:30","bufferMinutes":30,"mealSlots":["DINNER"],"dislikes":"","notes":"","language":"nl"}""",
        )
        assertThat(r.status).describedAs(r.contentAsString).isEqualTo(200)
    }

    private fun model(script: (dev.garmincoach.core.coach.port.ModelRequest, Int) -> ModelReply): FakeLanguageModel =
        FakeLanguageModel(ModelStatus.AVAILABLE, script).also { models.model = it }

    private fun answer(text: String) = ModelReply(text, emptyList(), ModelStop.END)

    private fun note(): MockHttpServletResponse = call("GET", "/api/coach/note")

    private fun idle() = coach.submit {}.get(60, TimeUnit.SECONDS)

    @Test
    fun `a coach that is turned off answers NONE and never calls the model`() {
        val m = model { _, _ -> error("no model call expected") }

        val r = note()
        idle()

        assertThat(r.status).isEqualTo(200)
        assertThat(r.contentAsString).isEqualTo("""{"status":"NONE"}""")
        assertThat(m.requests).isEmpty()
    }

    @Test
    fun `a missing note answers WRITING at once, is written on the coach executor, and then answers READY with the text`() {
        profile(enabled = true)
        val release = CountDownLatch(1)
        val m = model { _, _ ->
            check(release.await(30, TimeUnit.SECONDS)) { "the test never released the model" }
            answer("Een rustige zondag: wandel even en eet op tijd.")
        }

        // The model is blocked: both GETs answer WRITING, so neither waited for the model.
        val writing = note()
        val again = note()
        release.countDown()
        idle()
        val ready = note()

        assertThat(JsonPath.read<String>(writing.contentAsString, "$.status")).isEqualTo("WRITING")
        assertThat(JsonPath.read<String>(writing.contentAsString, "$.date")).isEqualTo("2026-11-29")
        assertThat(JsonPath.read<String>(writing.contentAsString, "$.partOfDay")).isEqualTo("MORNING")
        assertThat(JsonPath.read<String>(again.contentAsString, "$.status")).isEqualTo("WRITING")
        assertThat(JsonPath.read<String>(ready.contentAsString, "$.status")).isEqualTo("READY")
        assertThat(JsonPath.read<String>(ready.contentAsString, "$.text")).isEqualTo("Een rustige zondag: wandel even en eet op tijd.")
        assertThat(JsonPath.read<String>(ready.contentAsString, "$.writtenAt")).isEqualTo("2026-11-29T10:00:00Z")
        assertThat(m.requests).hasSize(1)
        assertThat(m.requests.single().purpose).isEqualTo(ModelPurpose.DAILY_NOTE)
        assertThat(postgres.owner.queryForObject("SELECT count(*) FROM coach_daily_note WHERE status = 'READY'", Int::class.java)).isEqualTo(1)
    }

    @Test
    fun `a failed generation stores FAILED and the note stays NONE without asking the model again`() {
        profile(enabled = true)
        val m = model { _, _ -> throw ModelException.Unavailable("down") }

        note()
        idle()
        val after = note()
        idle()

        assertThat(after.contentAsString).isEqualTo("""{"status":"NONE"}""")
        assertThat(m.requests).hasSize(1)
        assertThat(postgres.owner.queryForObject("SELECT status FROM coach_daily_note", String::class.java)).isEqualTo("FAILED")
    }

    @Test
    fun `a model that is not available answers NONE and stores nothing`() {
        profile(enabled = true)

        val r = note()
        idle()

        assertThat(r.contentAsString).isEqualTo("""{"status":"NONE"}""")
        assertThat(postgres.owner.queryForObject("SELECT count(*) FROM coach_daily_note", Int::class.java)).isZero()
    }

    private fun storedNote(status: String, text: String?, writtenAt: String) {
        postgres.owner.update(
            "INSERT INTO coach_daily_note (user_id, note_date, part_of_day, status, text, written_at) VALUES ((SELECT min(id) FROM app_user), '2026-11-29', 'MORNING', ?, ?, CAST(? AS timestamptz))",
            status, text, writtenAt,
        )
    }

    private fun userSaid(text: String, at: String) {
        postgres.owner.update(
            "INSERT INTO coach_message (user_id, role, text, kind, proposal_ids, created_at) VALUES ((SELECT min(id) FROM app_user), 'USER', ?, 'TEXT', '{}', CAST(? AS timestamptz))",
            text, at,
        )
    }

    @Test
    fun `a note the person talked after is rewritten on the executor with today's conversation, answers WRITING meanwhile and then READY with the new text`() {
        profile(enabled = true)
        storedNote("READY", "Vanavond basketbal.", "2026-11-29T09:00:00Z")
        userSaid("Vandaag ga ik de hele dag wandelen, geen basketbal.", "2026-11-29T09:30:00Z")
        val release = CountDownLatch(1)
        val m = model { _, _ ->
            check(release.await(30, TimeUnit.SECONDS)) { "the test never released the model" }
            answer("Dan wordt het een wandeldag: eet onderweg op tijd.")
        }

        val writing = note()
        val again = note()
        release.countDown()
        idle()
        val ready = note()

        assertThat(JsonPath.read<String>(writing.contentAsString, "$.status")).isEqualTo("WRITING")
        assertThat(JsonPath.read<String>(again.contentAsString, "$.status")).isEqualTo("WRITING")
        assertThat(JsonPath.read<String>(ready.contentAsString, "$.status")).isEqualTo("READY")
        assertThat(JsonPath.read<String>(ready.contentAsString, "$.text")).isEqualTo("Dan wordt het een wandeldag: eet onderweg op tijd.")
        assertThat(JsonPath.read<String>(ready.contentAsString, "$.writtenAt")).isEqualTo("2026-11-29T10:00:00Z")
        assertThat(m.requests).describedAs("one rewrite for two GETs").hasSize(1)
        assertThat(m.requests.single().system).contains("Person: Vandaag ga ik de hele dag wandelen, geen basketbal.")
        assertThat(postgres.owner.queryForObject("SELECT count(*) FROM coach_daily_note", Int::class.java)).isEqualTo(1)
    }

    @Test
    fun `a stale note within 10 minutes of its writing is still served as READY without a model call`() {
        profile(enabled = true)
        storedNote("READY", "Vanavond basketbal.", "2026-11-29T09:55:00Z")
        userSaid("Andere plannen vandaag.", "2026-11-29T09:58:00Z")
        val m = model { _, _ -> error("no model call expected") }

        val r = note()
        idle()

        assertThat(JsonPath.read<String>(r.contentAsString, "$.status")).isEqualTo("READY")
        assertThat(JsonPath.read<String>(r.contentAsString, "$.text")).isEqualTo("Vanavond basketbal.")
        assertThat(m.requests).isEmpty()
    }

    @Test
    fun `a note nobody talked after is served without a model call`() {
        profile(enabled = true)
        storedNote("READY", "Vanavond basketbal.", "2026-11-29T09:00:00Z")
        userSaid("Een vraag van gisteren.", "2026-11-28T20:00:00Z")
        val m = model { _, _ -> error("no model call expected") }

        val r = note()
        idle()

        assertThat(JsonPath.read<String>(r.contentAsString, "$.status")).isEqualTo("READY")
        assertThat(m.requests).isEmpty()
    }

    @Test
    fun `a failed rewrite stores FAILED over the old note and the card is hidden`() {
        profile(enabled = true)
        storedNote("READY", "Vanavond basketbal.", "2026-11-29T09:00:00Z")
        userSaid("Andere plannen vandaag.", "2026-11-29T09:30:00Z")
        model { _, _ -> throw ModelException.Unavailable("down") }

        note()
        idle()
        val after = note()

        assertThat(after.contentAsString).isEqualTo("""{"status":"NONE"}""")
        assertThat(postgres.owner.queryForObject("SELECT status FROM coach_daily_note", String::class.java)).isEqualTo("FAILED")
    }

    @Test
    fun `the chat then knows the note that was shown on Vandaag`() {
        profile(enabled = true)
        val m = model { request, _ ->
            if (request.purpose == ModelPurpose.DAILY_NOTE) answer("Rustig aan vandaag.") else answer("Omdat je herstel nog laag is.")
        }
        note()
        idle()

        val r = call("POST", "/api/coach/messages", """{"text":"hoezo rustig aan?"}""")

        assertThat(r.status).describedAs(r.contentAsString).isEqualTo(200)
        val chat = m.requests.single { it.purpose == ModelPurpose.CHAT }
        assertThat(chat.system).contains("This is the note you showed on Vandaag at 10:00: Rustig aan vandaag.")
    }
}
