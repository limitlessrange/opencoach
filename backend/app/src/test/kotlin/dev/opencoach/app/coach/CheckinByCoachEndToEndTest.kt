package dev.opencoach.app.coach

import com.jayway.jsonpath.JsonPath
import dev.opencoach.app.support.ALLOWED_ORIGIN
import dev.opencoach.app.support.NoOwnerScope
import dev.opencoach.app.support.OwnerScopeExtension
import dev.opencoach.app.support.PostgresTestContainer
import dev.opencoach.app.support.TestDatabase
import dev.opencoach.app.week.SwitchableModels
import dev.opencoach.core.coach.FakeLanguageModel
import dev.opencoach.core.coach.port.ModelMessage
import dev.opencoach.core.coach.port.ModelReply
import dev.opencoach.core.coach.port.ModelStatus
import dev.opencoach.core.coach.port.ModelStop
import dev.opencoach.core.coach.port.ToolCall
import dev.opencoach.garmin.ApiKeySupplier
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.springframework.beans.factory.annotation.Autowired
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
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit

/** Sunday 2026-11-29 10:00 UTC. */
private val NOW: Instant = Instant.parse("2026-11-29T10:00:00Z")

/**
 * ADR 0025 A10 end to end (REST -> core -> Postgres): the coach opens the check-in, maps what the person says to a CHECKIN or
 * BODY_SPOT card, and the tap saves through the check-in and body services. Models are scripted or the stub; nothing leaves the machine.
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
@Import(PostgresTestContainer::class, CheckinByCoachEndToEndTest.TestConfig::class)
class CheckinByCoachEndToEndTest {

    @TestConfiguration(proxyBeanMethods = false)
    class TestConfig {
        @Bean
        @Primary
        fun testApiKeySupplier(): ApiKeySupplier = ApiKeySupplier { "test-api-key" }

        @Bean
        @Primary
        fun fixedClock(): Clock = Clock.fixed(NOW, ZoneOffset.UTC)

        @Bean
        @Primary
        fun switchableModels() = SwitchableModels()

        @Bean
        @Primary
        fun watchedCoachWork() = CoachWork(coach)
    }

    /** The coach's one thread, which tells when work is queued. */
    class WatchedExecutor : ThreadPoolExecutor(1, 1, 0, TimeUnit.SECONDS, LinkedBlockingQueue(), { Thread(it, "watched-coach").apply { isDaemon = true } }) {
        @Volatile var onExecute: () -> Unit = {}

        override fun execute(command: Runnable) {
            onExecute()
            super.execute(command)
        }
    }

    @Autowired lateinit var mvc: MockMvc
    @Autowired lateinit var postgres: TestDatabase
    @Autowired lateinit var models: SwitchableModels

    private companion object {
        val coach = WatchedExecutor()
    }

    @BeforeEach
    fun clean() {
        coach.onExecute = {}
        listOf("coach_action", "coach_message", "body_log", "morning_checkin", "coach_profile").forEach { postgres.owner.update("DELETE FROM $it") }
        postgres.owner.update("DELETE FROM app_user WHERE id <> ?", postgres.ownerId())
        models.model = FakeLanguageModel(ModelStatus.NOT_CONFIGURED) { _, _ -> error("no model") }
        val r = call(
            "PUT", "/api/coach/profile",
            """{"enabled":true,"intakeDone":true,"goalText":"","weightGoalKg":null,"weightGoalDate":null,"sessionsPerWeek":null,"fixedSessions":[],
               "earliest":"06:30","latestEnd":"21:30","bufferMinutes":30,"mealSlots":["DINNER"],"dislikes":"","notes":"","language":"nl"}""",
        )
        assertThat(r.status).describedAs(r.contentAsString).isEqualTo(200)
    }

    // ------------------------------------------------------------------------------------------------ helpers

    private fun call(method: String, path: String, body: String? = null): MockHttpServletResponse {
        val request = MockMvcRequestBuilders.request(HttpMethod.valueOf(method), path)
        if (method != "GET") {
            request.header("Origin", ALLOWED_ORIGIN).contentType(MediaType.APPLICATION_JSON)
            if (body != null) request.content(body)
        }
        return mvc.perform(request).andReturn().response
    }

    private fun say(text: String) = call("POST", "/api/coach/messages", """{"text":"$text"}""")

    private fun open(body: String? = """{"intent":"CHECKIN"}""") = call("POST", "/api/coach/messages/open", body)

    private fun toolCalls(vararg calls: ToolCall) = ModelReply(null, calls.toList(), ModelStop.TOOL_CALLS)

    private fun scripted(vararg calls: ToolCall): FakeLanguageModel {
        val model = FakeLanguageModel { _, n -> if (n == 1) toolCalls(*calls) else ModelReply("Ik heb het klaargezet.", emptyList(), ModelStop.END) }
        models.model = model
        return model
    }

    /** A spot rated yesterday and still open: the follow-up of today. */
    private fun followUpOnLowerBack() {
        postgres.owner.update(
            "INSERT INTO body_log (user_id, calendar_date, part, kind, severity, source, created_at, updated_at) VALUES (?, '2026-11-28', 'lower-back', 'STIFF', 'MILD', 'USER', now(), now())",
            postgres.ownerId(),
        )
    }

    /** A spot that was gone 5 days ago. */
    private fun closedKnee() {
        val u = postgres.ownerId()
        postgres.owner.update("INSERT INTO body_log (user_id, calendar_date, part, kind, severity, source, created_at, updated_at) VALUES (?, '2026-11-20', 'knee-left', 'PAIN', 'MILD', 'USER', now(), now())", u)
        postgres.owner.update("INSERT INTO body_log (user_id, calendar_date, part, answer, source, created_at, updated_at) VALUES (?, '2026-11-24', 'knee-left', 'GONE', 'USER', now(), now())", u)
    }

    private fun card(r: MockHttpServletResponse, index: Int = 0) = JsonPath.parse(r.contentAsString).read<Map<String, Any?>>("$.reply.actions[$index]")

    private fun accept(id: Any) = call("POST", "/api/coach/actions/$id/accept")

    private fun energyRows(): Int = postgres.owner.queryForObject("SELECT count(*) FROM morning_checkin", Int::class.java) ?: -1

    private fun answerOf(part: String): String? =
        postgres.owner.queryForList("SELECT answer FROM body_log WHERE part = ? AND calendar_date = '2026-11-29'", String::class.java, part).firstOrNull()

    // ------------------------------------------------------------------------------------------------ the opening

    @Test
    fun `the CHECKIN opening stores one coach message in a conversation that has messages, and returns null once nothing is open`() {
        models.model = dev.opencoach.app.coach.model.FakeLanguageModel()
        followUpOnLowerBack()
        assertThat(say("hoi").status).isEqualTo(200)

        val opened = open()

        assertThat(opened.status).describedAs(opened.contentAsString).isEqualTo(200)
        val json = JsonPath.parse(opened.contentAsString)
        assertThat(json.read<String>("$.reply.role")).isEqualTo("COACH")
        assertThat(json.read<String>("$.reply.text")).isEqualTo("Even checken: hoe voel je je vanochtend, en hoe gaat het met je rug?")
        assertThat(json.read<List<Any>>("$.reply.actions")).describedAs("the opening only asks").isEmpty()
        val roles = postgres.owner.queryForList("SELECT role FROM coach_message ORDER BY id", String::class.java)
        assertThat(roles).containsExactly("USER", "COACH", "COACH")
        assertThat(postgres.owner.queryForObject("SELECT count(*) FROM coach_action", Int::class.java)).isZero()

        // Everything answered: nothing is open any more, no new message.
        assertThat(call("PUT", "/api/checkin/today", """{"energy":3}""").status).isEqualTo(200)
        assertThat(call("PUT", "/api/body/today/lower-back/follow-up", """{"answer":"SAME"}""").status).isEqualTo(200)
        val again = open()
        assertThat(again.status).isEqualTo(200)
        assertThat(JsonPath.read<Any?>(again.contentAsString, "$.reply")).isNull()
        assertThat(postgres.owner.queryForObject("SELECT count(*) FROM coach_message", Int::class.java)).isEqualTo(3)
    }

    @Test
    fun `a second CHECKIN opening is null while the last message is today's check-in opening, and possible again after the person wrote`() {
        models.model = dev.opencoach.app.coach.model.FakeLanguageModel()
        followUpOnLowerBack()

        assertThat(JsonPath.read<Any?>(open().contentAsString, "$.reply")).isNotNull()
        val repeat = open()
        assertThat(repeat.status).isEqualTo(200)
        assertThat(JsonPath.read<Any?>(repeat.contentAsString, "$.reply")).describedAs("questions are still open, but nobody wrote").isNull()
        assertThat(postgres.owner.queryForObject("SELECT count(*) FROM coach_message WHERE opening = 'CHECKIN'", Int::class.java)).isEqualTo(1)

        assertThat(say("hoi").status).isEqualTo(200)
        assertThat(JsonPath.read<Any?>(open().contentAsString, "$.reply")).isNotNull()
        assertThat(postgres.owner.queryForObject("SELECT count(*) FROM coach_message WHERE opening = 'CHECKIN'", Int::class.java)).isEqualTo(2)
    }

    @Test
    fun `the instruction of the CHECKIN opening names the open follow-up and the spot closed in the last 14 days`() {
        followUpOnLowerBack()
        closedKnee()
        val model = FakeLanguageModel { _, _ -> ModelReply("Even checken.", emptyList(), ModelStop.END) }
        models.model = model

        assertThat(open().status).isEqualTo(200)

        val prompt = (model.requests.single().messages.single() as ModelMessage.User).text
        assertThat(prompt).contains("onderrug").contains("linkerknie").contains("was gone since 2026-11-24")
    }

    @Test
    fun `an unknown intent is 400 INVALID_INTENT and stores nothing`() {
        followUpOnLowerBack()
        models.model = dev.opencoach.app.coach.model.FakeLanguageModel()

        val r = open("""{"intent":"BREAKFAST"}""")

        assertThat(r.status).isEqualTo(400)
        assertThat(JsonPath.read<String>(r.contentAsString, "$.code")).isEqualTo("INVALID_INTENT")
        assertThat(postgres.owner.queryForObject("SELECT count(*) FROM coach_message", Int::class.java)).isZero()
    }

    // ------------------------------------------------------------------------------------------------ fill_checkin and the tap

    @Test
    fun `the stub maps 'moe, rug gaat beter' to a CHECKIN card, the tap saves the energy and the answer and the advice reads them`() {
        models.model = dev.opencoach.app.coach.model.FakeLanguageModel()
        followUpOnLowerBack()
        val before = JsonPath.parse(call("GET", "/api/status").contentAsString)
        assertThat(before.read<Boolean>("$.verdict.checkin.done")).isFalse()

        val turn = say("moe, rug gaat beter")

        assertThat(turn.status).describedAs(turn.contentAsString).isEqualTo(200)
        val card = card(turn)
        assertThat(card["kind"]).isEqualTo("CHECKIN")
        assertThat(card["status"]).isEqualTo("OPEN")
        assertThat(card["title"]).isEqualTo("Check-in van vandaag")
        assertThat(card["lines"]).isEqualTo(listOf("Energie: Moe", "Onderrug: Beter"))
        assertThat(card["confirmLabel"]).isEqualTo("Opslaan")
        assertThat(card["refresh"]).isEqualTo(listOf("checkin", "today"))
        assertThat(energyRows()).describedAs("nothing is saved before the tap").isZero()

        val tapped = accept(card["id"]!!)

        assertThat(tapped.status).describedAs(tapped.contentAsString).isEqualTo(200)
        assertThat(JsonPath.read<String>(tapped.contentAsString, "$.action.doneText")).isEqualTo("Je check-in staat erin. Je advies van vandaag is bijgewerkt.")
        assertThat(answerOf("lower-back")).isEqualTo("BETTER")
        val after = JsonPath.parse(call("GET", "/api/status").contentAsString)
        assertThat(after.read<Boolean>("$.verdict.checkin.done")).isTrue()
        assertThat(after.read<Int>("$.verdict.checkin.energy")).isEqualTo(2)
        assertThat(after.read<List<Map<String, Any?>>>("$.verdict.checkin.spotAnswers")).containsExactly(mapOf("part" to "lower-back", "answer" to "BETTER"))
        val home = JsonPath.parse(call("GET", "/api/home").contentAsString)
        assertThat(home.read<Int>("$.checkin.energy")).isEqualTo(2)
    }

    @Test
    fun `the advice is judged again only once the tapped check-in is committed`() {
        scripted(ToolCall("a", "fill_checkin", """{"energy":2,"spots":[]}"""))
        val card = card(say("moe"))
        val seen = mutableListOf<Int>()
        coach.onExecute = { seen += energyRows() } // through another connection: it counts committed rows only

        val tapped = accept(card["id"]!!)

        assertThat(tapped.status).describedAs(tapped.contentAsString).isEqualTo(200)
        assertThat(seen).describedAs("check-ins the coach's thread could read when its work was queued").containsExactly(1)
    }

    @Test
    fun `the tap skips a line that was answered meanwhile in the app and saves the rest`() {
        followUpOnLowerBack()
        models.model = FakeLanguageModel { _, n ->
            if (n == 1) toolCalls(ToolCall("a", "fill_checkin", """{"energy":2,"spots":[{"part":"lower-back","answer":"BETTER"}]}""")) else ModelReply("Klaar.", emptyList(), ModelStop.END)
        }
        val card = card(say("moe, rug beter"))
        // Meanwhile, in the app: the spot is answered (WORSE).
        assertThat(call("PUT", "/api/body/today/lower-back/follow-up", """{"answer":"WORSE"}""").status).isEqualTo(200)

        val tapped = accept(card["id"]!!)

        assertThat(tapped.status).describedAs(tapped.contentAsString).isEqualTo(200)
        assertThat(answerOf("lower-back")).describedAs("the answer given in the app stays").isEqualTo("WORSE")
        assertThat(JsonPath.read<Int>(call("GET", "/api/home").contentAsString, "$.checkin.energy")).describedAs("the rest is saved").isEqualTo(2)
        assertThat(JsonPath.read<String>(tapped.contentAsString, "$.action.doneText")).isEqualTo("Je check-in staat erin. Je advies van vandaag is bijgewerkt.")
    }

    @Test
    fun `a tap that skips every line is DONE and says nothing changed, also when the message is read again`() {
        followUpOnLowerBack()
        models.model = FakeLanguageModel { _, n ->
            if (n == 1) toolCalls(ToolCall("a", "fill_checkin", """{"energy":2,"spots":[{"part":"lower-back","answer":"BETTER"}]}""")) else ModelReply("Klaar.", emptyList(), ModelStop.END)
        }
        val card = card(say("moe, rug beter"))
        assertThat(call("PUT", "/api/checkin/today", """{"energy":4}""").status).isEqualTo(200)
        assertThat(call("PUT", "/api/body/today/lower-back/follow-up", """{"answer":"WORSE"}""").status).isEqualTo(200)

        val tapped = accept(card["id"]!!)

        assertThat(tapped.status).describedAs(tapped.contentAsString).isEqualTo(200)
        assertThat(JsonPath.read<String>(tapped.contentAsString, "$.action.status")).isEqualTo("DONE")
        assertThat(JsonPath.read<String>(tapped.contentAsString, "$.action.doneText")).isEqualTo("Dit stond er al in; er is niets veranderd.")
        assertThat(answerOf("lower-back")).isEqualTo("WORSE")
        val history = call("GET", "/api/coach/messages")
        assertThat(JsonPath.read<List<String>>(history.contentAsString, "$..actions[?(@.kind=='CHECKIN')].doneText")).containsExactly("Dit stond er al in; er is niets veranderd.")
    }

    @Test
    fun `the tap does not overwrite an energy filled in meanwhile`() {
        models.model = FakeLanguageModel { _, n ->
            if (n == 1) toolCalls(ToolCall("a", "fill_checkin", """{"energy":2}""")) else ModelReply("Klaar.", emptyList(), ModelStop.END)
        }
        val card = card(say("moe"))
        assertThat(call("PUT", "/api/checkin/today", """{"energy":4}""").status).isEqualTo(200)

        assertThat(accept(card["id"]!!).status).isEqualTo(200)

        assertThat(JsonPath.read<Int>(call("GET", "/api/home").contentAsString, "$.checkin.energy")).isEqualTo(4)
    }

    @Test
    fun `fill_checkin for a spot that has no follow-up today is a tool error and no card`() {
        val model = scripted(ToolCall("a", "fill_checkin", """{"spots":[{"part":"lower-back","answer":"BETTER"}]}"""))

        val turn = say("rug beter")

        assertThat(turn.status).isEqualTo(200)
        assertThat(JsonPath.read<List<Any>>(turn.contentAsString, "$.reply.actions")).isEmpty()
        assertThat(model.requests[1].messages.filterIsInstance<ModelMessage.ToolResult>().single().json).contains("SPOT_NOT_OPEN")
    }

    // ------------------------------------------------------------------------------------------------ log_spot and the tap

    @Test
    fun `log_spot prepares a BODY_SPOT card, the tap writes the spot and the coach's own body read and the home read show it`() {
        scripted(ToolCall("a", "log_spot", """{"part":"knee","side":"left","kind":"PAIN","severity":"MODERATE"}"""))
        val card = card(say("mijn linkerknie doet pijn"))

        assertThat(card["kind"]).isEqualTo("BODY_SPOT")
        assertThat(card["title"]).isEqualTo("Lichaam vastleggen · Linkerknie")
        assertThat(card["lines"]).isEqualTo(listOf("Pijn, matig"))
        assertThat(card["refresh"]).isEqualTo(listOf("body", "today"))
        assertThat(postgres.owner.queryForObject("SELECT count(*) FROM body_log", Int::class.java)).describedAs("nothing is written before the tap").isZero()

        val tapped = accept(card["id"]!!)

        assertThat(tapped.status).describedAs(tapped.contentAsString).isEqualTo(200)
        assertThat(JsonPath.read<String>(tapped.contentAsString, "$.action.doneText")).isEqualTo("Vastgelegd. De coach houdt het in de gaten.")
        val row = postgres.owner.queryForMap("SELECT kind, severity, source FROM body_log WHERE part = 'knee-left' AND calendar_date = '2026-11-29'")
        assertThat(row).containsEntry("kind", "PAIN").containsEntry("severity", "MODERATE").containsEntry("source", "USER")
        val open = JsonPath.read<List<Map<String, Any?>>>(call("GET", "/api/home").contentAsString, "$.body.open")
        assertThat(open.map { it["part"] }).containsExactly("knee-left")
        // The coach reads the same spot (get_body), the source of the spot rules of the workout builder (ADR 0026).
        val reads = scripted(ToolCall("b", "get_body", "{}"))
        say("wat zie je?")
        assertThat(reads.requests[1].messages.filterIsInstance<ModelMessage.ToolResult>().single().json).contains("knee-left").contains("PAIN")
    }

    @Test
    fun `log_spot without the side is a tool error so the coach has to ask, and nothing is prepared`() {
        val model = scripted(ToolCall("a", "log_spot", """{"part":"knee","kind":"PAIN","severity":"MILD"}"""))

        val turn = say("mijn knie doet pijn")

        assertThat(JsonPath.read<List<Any>>(turn.contentAsString, "$.reply.actions")).isEmpty()
        assertThat(model.requests[1].messages.filterIsInstance<ModelMessage.ToolResult>().single().json).contains("SIDE_NEEDED")
    }

    // ------------------------------------------------------------------------------------------------ another user

    @Test
    fun `another user's CHECKIN card is a 404 and nothing of theirs is saved`() {
        val b = checkNotNull(
            postgres.owner.queryForObject("INSERT INTO app_user (username, password_hash, role, created_at) VALUES ('b-checkin', 'x', 'USER', now()) RETURNING id", Long::class.java),
        )
        val message = checkNotNull(
            postgres.owner.queryForObject(
                "INSERT INTO coach_message (user_id, role, text, kind, proposal_ids, created_at) VALUES (?, 'COACH', 'hoi', 'TEXT', '{}', now()) RETURNING id", Long::class.java, b,
            ),
        )
        val action = checkNotNull(
            postgres.owner.queryForObject(
                "INSERT INTO coach_action (user_id, message_id, kind, payload, status, created_at) VALUES (?, ?, 'CHECKIN', '{\"energy\":2,\"spots\":[]}'::jsonb, 'OPEN', now()) RETURNING id",
                Long::class.java, b, message,
            ),
        )

        val r = accept(action)

        assertThat(r.status).isEqualTo(404)
        assertThat(JsonPath.read<String>(r.contentAsString, "$.code")).isEqualTo("ACTION_NOT_FOUND")
        assertThat(energyRows()).isZero()
        assertThat(postgres.owner.queryForObject("SELECT status FROM coach_action WHERE id = ?", String::class.java, action)).isEqualTo("OPEN")
    }
}
