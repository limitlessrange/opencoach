package dev.opencoach.app.coach

import com.jayway.jsonpath.JsonPath
import dev.opencoach.app.support.ALLOWED_ORIGIN
import dev.opencoach.app.support.MutableClock
import dev.opencoach.app.support.NoOwnerScope
import dev.opencoach.app.support.OwnerScopeExtension
import dev.opencoach.app.support.PostgresTestContainer
import dev.opencoach.app.support.TestDatabase
import dev.opencoach.app.week.SwitchableModels
import dev.opencoach.core.coach.FakeLanguageModel
import dev.opencoach.core.shared.ModelMessage
import dev.opencoach.core.shared.ModelPurpose
import dev.opencoach.core.shared.ModelReply
import dev.opencoach.core.shared.ModelStatus
import dev.opencoach.core.shared.ModelStop
import dev.opencoach.core.shared.ToolCall
import dev.opencoach.garmin.ApiKeySupplier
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
import java.util.concurrent.ExecutorService
import java.util.concurrent.TimeUnit

/**
 * ADR 0027 N6 and ADR 0025 A24 end to end (Testcontainers Postgres, scripted model, no Garmin call): the owner's shape, coach on, two
 * workouts without a feel inside the 2-day window: a ride yesterday and a run today. The note asks once (one question per local day),
 * the chat reply "ging goed" becomes a FEEL card, the tap stores GOOD (never a note), and the next note does not ask, nor about the ride.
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
@Import(PostgresTestContainer::class, CoachFeelAskEndToEndTest.TestConfig::class)
class CoachFeelAskEndToEndTest {

    @TestConfiguration(proxyBeanMethods = false)
    class TestConfig {
        @Bean
        @Primary
        fun testApiKeySupplier(): ApiKeySupplier = ApiKeySupplier { "test-api-key" }

        @Bean
        @Primary
        fun movingClock(): Clock = clock

        @Bean
        @Primary
        fun switchableModels() = SwitchableModels()
    }

    @Autowired lateinit var mvc: MockMvc
    @Autowired lateinit var postgres: TestDatabase
    @Autowired lateinit var models: SwitchableModels
    @Autowired @Qualifier("coachExecutor") lateinit var coach: ExecutorService

    private var owner = 0L

    @BeforeEach
    fun reset() {
        postgres.owner.execute("TRUNCATE activity_feel, activity, coach_daily_note, coach_action, coach_message, coach_profile CASCADE")
        owner = postgres.ownerId()
        // Wednesday 2 December 2026: a run this morning and a ride yesterday evening (both inside the 2-day window), neither with a feel.
        activity(7100, "2026-12-01T18:00:00Z", "cycling", 3600.0)
        activity(7101, "2026-12-02T06:30:00Z", "running", 2520.0)
        val r = call(
            "PUT", "/api/coach/profile",
            """{"enabled":true,"intakeDone":true,"goalText":"","weightGoalKg":null,"weightGoalDate":null,"sessionsPerWeek":null,"fixedSessions":[],
               "earliest":"06:30","latestEnd":"21:30","bufferMinutes":30,"mealSlots":["DINNER"],"dislikes":"","notes":"","language":"nl"}""",
        )
        assertThat(r.status).describedAs(r.contentAsString).isEqualTo(200)
    }

    private fun activity(id: Long, start: String, typeKey: String, seconds: Double) = postgres.owner.update(
        """
        INSERT INTO activity (user_id, activity_id, name, type_key, start_time, start_time_local, duration_seconds, summary_raw, summary_synced_at)
        VALUES (?, ?, 'Workout', ?, CAST(? AS timestamptz), CAST(? AS timestamptz)::timestamp, ?, '{}', now())
        """.trimIndent(),
        owner, id, typeKey, start, start, seconds,
    )

    private fun call(method: String, path: String, body: String? = null): MockHttpServletResponse {
        val request = MockMvcRequestBuilders.request(HttpMethod.valueOf(method), path)
        if (method != "GET") {
            request.header("Origin", ALLOWED_ORIGIN).contentType(MediaType.APPLICATION_JSON)
            if (body != null) request.content(body)
        }
        return mvc.perform(request).andReturn().response
    }

    private fun idle() = coach.submit {}.get(60, TimeUnit.SECONDS)

    private fun at(time: String) {
        clock.now = Instant.parse("2026-12-02T${time}:00Z")
    }

    private fun status(r: MockHttpServletResponse) = JsonPath.read<String>(r.contentAsString, "$.status")

    /** GET the note; when it is WRITING wait for the coach executor and GET again. */
    private fun note(): MockHttpServletResponse {
        val first = call("GET", "/api/coach/note")
        if (status(first) != "WRITING") return first
        assertThat(first.contentAsString).describedAs("ADR 0027 N8: only a READY note asks").doesNotContain("feelAsk")
        idle()
        return call("GET", "/api/coach/note")
    }

    private fun asked(part: String): Long? =
        postgres.owner.queryForList("SELECT feel_ask_activity_id FROM coach_daily_note WHERE user_id = ? AND part_of_day = ?", Long::class.javaObjectType, owner, part).firstOrNull()

    private fun feelRows(): List<String> =
        postgres.owner.queryForList("SELECT activity_id || '|' || feel || '|' || coalesce(note, '-') FROM activity_feel WHERE user_id = ?", String::class.java, owner).filterNotNull()

    private val noteAsks = "Rustig aan vandaag. Hoe ging het hardlopen vandaag?"

    /**
     * Notes and chat in one scripted model: a DAILY_NOTE call answers from [notes] in order; the chat answers "ging goed" with `set_feel`
     * for the activity the system prompt's note line names (else 7101, as a get_activities read would give) and then with text.
     */
    private fun script(vararg notes: String): FakeLanguageModel {
        val seen = java.util.concurrent.atomic.AtomicInteger()
        val model = FakeLanguageModel(ModelStatus.AVAILABLE) { request, _ ->
            if (request.purpose == ModelPurpose.DAILY_NOTE) {
                ModelReply(notes[seen.getAndIncrement()], emptyList(), ModelStop.END)
            } else if (request.messages.any { it is ModelMessage.ToolResult }) {
                ModelReply("Ik heb het klaargezet.", emptyList(), ModelStop.END)
            } else {
                val id = Regex("It asked how activity (\\d+) went").find(request.system)?.groupValues?.get(1) ?: "7101"
                ModelReply(null, listOf(ToolCall("feel", "set_feel", """{"doneWorkout":$id,"feel":"GOOD"}""")), ModelStop.TOOL_CALLS)
            }
        }
        models.model = model
        return model
    }

    private fun say(text: String) = call("POST", "/api/coach/messages", """{"text":"$text"}""")

    private fun card(r: MockHttpServletResponse) = JsonPath.parse(r.contentAsString).read<Map<String, Any?>>("$.reply.actions[0]")

    @Test
    fun `the morning note asks about today's run, after ging goed in the chat the FEEL card stores GOOD and the rewrite does not ask, the afternoon note does not ask about yesterday's ride`() {
        val model = script(noteAsks, "Rustig aan vandaag.", "Goed bezig vandaag.")

        // Morning: the newest workout (today's run) without a feel is asked about, and the note records it.
        at("08:30")
        assertThat(status(call("GET", "/api/coach/note"))).isEqualTo("WRITING")
        idle()
        val morning = call("GET", "/api/coach/note")
        assertThat(JsonPath.read<String>(morning.contentAsString, "$.text")).isEqualTo(noteAsks)
        assertThat(model.requests.single().system).contains("\"askFeel\":{\"type\":\"running\",\"relative\":\"today\",\"minutes\":42}")
        assertThat(asked("MORNING")).isEqualTo(7101L)

        // Afternoon: nobody answered; the note does not ask about the run again (once per workout), and not about yesterday's ride either,
        // although it is in the window and has no feel (at most one feel question per local day).
        at("14:00")
        val afternoon = note()
        assertThat(JsonPath.read<String>(afternoon.contentAsString, "$.text")).isEqualTo("Rustig aan vandaag.")
        assertThat(model.requests).hasSize(2)
        assertThat(model.requests[1].system).doesNotContain("\"askFeel\"")
        assertThat(asked("AFTERNOON")).describedAs("the afternoon note asked nothing").isNull()

        // The reply in the chat: a FEEL card for the run, nothing stored until the tap.
        at("14:05")
        val turn = say("ging goed")
        assertThat(turn.status).describedAs(turn.contentAsString).isEqualTo(200)
        val c = card(turn)
        assertThat(c).containsEntry("kind", "FEEL").containsEntry("title", "Hoe ging het? · Hardlopen, vandaag").containsEntry("confirmLabel", "Opslaan").containsEntry("status", "OPEN")
        assertThat(c["lines"]).isEqualTo(listOf("Ging goed"))
        assertThat(feelRows()).describedAs("nothing before the tap").isEmpty()

        val accepted = call("POST", "/api/coach/actions/${c["id"]}/accept")
        assertThat(accepted.status).describedAs(accepted.contentAsString).isEqualTo(200)
        assertThat(JsonPath.read<String>(accepted.contentAsString, "$.action.doneText")).isEqualTo("Opgeslagen bij je training.")
        assertThat(JsonPath.read<List<String>>(accepted.contentAsString, "$.action.refresh")).containsExactly("today")
        assertThat(feelRows()).containsExactly("7101|GOOD|-")

        // The note turns stale (the person wrote and saved a feel after it): WRITING after the interval, rewritten without a question.
        at("14:30")
        assertThat(status(call("GET", "/api/coach/note"))).isEqualTo("WRITING")
        idle()
        val rewritten = call("GET", "/api/coach/note")
        assertThat(JsonPath.read<String>(rewritten.contentAsString, "$.text")).isEqualTo("Goed bezig vandaag.")
        assertThat(model.requests.last().purpose).isEqualTo(ModelPurpose.DAILY_NOTE)
        assertThat(model.requests.last().system).doesNotContain("\"askFeel\"")
        assertThat(asked("AFTERNOON")).isNull()
        assertThat(asked("MORNING")).describedAs("the morning note keeps its record: still never asked again").isEqualTo(7101L)
    }

    @Test
    fun `a chat reply ging goed after the morning note leads to a FEEL card that stores GOOD for today's run on accept, and the next note GET is WRITING`() {
        val model = script(noteAsks)
        at("08:30")
        assertThat(status(call("GET", "/api/coach/note"))).isEqualTo("WRITING")
        idle()

        at("08:35")
        val turn = say("ging goed")

        assertThat(turn.status).describedAs(turn.contentAsString).isEqualTo(200)
        val chatSystem = model.requests.first { it.purpose == ModelPurpose.CHAT }.system
        assertThat(chatSystem).contains("This is the note you showed on Vandaag at 08:30: $noteAsks It asked how activity 7101 went (running, today).")
        assertThat(card(turn)).containsEntry("kind", "FEEL")
        val accepted = call("POST", "/api/coach/actions/${card(turn)["id"]}/accept")
        assertThat(accepted.status).isEqualTo(200)
        assertThat(feelRows()).containsExactly("7101|GOOD|-")

        // ADR 0027 N4: the feel was saved after the note, so once the 10-minute interval has passed the next GET is WRITING.
        at("08:45")
        assertThat(status(call("GET", "/api/coach/note"))).isEqualTo("WRITING")
        idle()
    }

    @Test
    fun `a feel stored for yesterday's ride through the feel REST after a morning note that asked about it makes the next GET rewrite the note without the question`() {
        postgres.owner.update("DELETE FROM activity WHERE user_id = ? AND activity_id = 7101", owner) // only the ride is left: the morning note asks about it
        val askRide = "Rustig aan. Hoe ging het fietsen gisteren?"
        val model = script(askRide, "Rustig aan vandaag.")
        at("08:30")
        assertThat(status(call("GET", "/api/coach/note"))).isEqualTo("WRITING")
        idle()
        assertThat(JsonPath.read<String>(call("GET", "/api/coach/note").contentAsString, "$.text")).isEqualTo(askRide)
        assertThat(model.requests.single().system).contains("\"askFeel\":{\"type\":\"cycling\",\"relative\":\"yesterday\",\"minutes\":60}")
        assertThat(asked("MORNING")).isEqualTo(7100L)
        // N8: the note names the ride for the answer buttons.
        assertThat(JsonPath.read<Int>(call("GET", "/api/coach/note").contentAsString, "$.feelAsk.activityId")).isEqualTo(7100)

        at("08:35")
        val saved = call("PUT", "/api/workouts/7100/feel", """{"feel":"HARD"}""")
        assertThat(saved.status).describedAs(saved.contentAsString).isEqualTo(200)
        assertThat(feelRows()).containsExactly("7100|HARD|-")

        at("08:36")
        val answered = call("GET", "/api/coach/note").contentAsString
        assertThat(JsonPath.read<String>(answered, "$.text")).describedAs("inside the 10-minute interval the note stays").isEqualTo(askRide)
        assertThat(JsonPath.read<Map<String, Any?>>(answered, "$")).describedAs("answered: no buttons any more").doesNotContainKey("feelAsk")
        at("08:50")
        assertThat(status(call("GET", "/api/coach/note"))).describedAs("the feel of yesterday's ride made the note stale").isEqualTo("WRITING")
        idle()
        val rewritten = call("GET", "/api/coach/note")
        assertThat(JsonPath.read<String>(rewritten.contentAsString, "$.text")).isEqualTo("Rustig aan vandaag.")
        assertThat(model.requests).hasSize(2)
        assertThat(model.requests[1].system).doesNotContain("\"askFeel\"")
        assertThat(asked("MORNING")).describedAs("the rewrite keeps the record").isEqualTo(7100L)
    }

    companion object {
        private val clock = MutableClock(Instant.parse("2026-12-02T06:00:00Z"))
    }
}
