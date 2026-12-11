package dev.garmincoach.app.coach

import com.jayway.jsonpath.JsonPath
import dev.garmincoach.app.persistence.JdbcWeekPlanRepository
import dev.garmincoach.app.support.ALLOWED_ORIGIN
import dev.garmincoach.app.support.OwnerScopeExtension
import dev.garmincoach.app.support.PostgresTestContainer
import dev.garmincoach.app.support.TestDatabase
import dev.garmincoach.app.support.testUser
import dev.garmincoach.app.week.SwitchableModels
import dev.garmincoach.core.coach.FakeLanguageModel
import dev.garmincoach.core.coach.port.ModelException
import dev.garmincoach.core.coach.port.ModelMessage
import dev.garmincoach.core.coach.port.ModelReply
import dev.garmincoach.core.coach.port.ModelStatus
import dev.garmincoach.core.coach.port.ModelStop
import dev.garmincoach.core.coach.port.ToolCall
import dev.garmincoach.core.planner.Intensity
import dev.garmincoach.core.planner.PlanContent
import dev.garmincoach.core.planner.PlanSource
import dev.garmincoach.core.planner.PlanWorkout
import dev.garmincoach.core.planner.PlannedKind
import dev.garmincoach.garmin.ApiKeySupplier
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
import org.springframework.transaction.support.TransactionSynchronizationManager
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneOffset

/** Sunday 2026-11-29 10:00 UTC: today is in ISO week 2026-W48 (Monday 2026-11-23). */
private val NOW: Instant = Instant.parse("2026-11-29T10:00:00Z")

/**
 * ADR 0021 section 5 and 9, R5, R8, R20.3: the coach chat end to end (REST -> core -> Postgres) with a scripted model: the
 * tool loop, TOOL_LIMIT, a proposal through the validator, the intake with `update_profile`, and every status code. A
 * failed turn stores nothing, 429 is decided before anything is stored, and no database transaction is open while the
 * model works.
 */
@SpringBootTest(
    properties = [
        "garmincoach.sync.zone=UTC",
        "garmincoach.sync.run-on-startup=false",
        "garmincoach.scheduling.enabled=false",
        "garmincoach.coach.daily-chat-limit=3",
    ],
)
@AutoConfigureMockMvc(print = MockMvcPrint.NONE)
@ExtendWith(OwnerScopeExtension::class)
@Import(PostgresTestContainer::class, CoachChatEndToEndTest.TestConfig::class)
class CoachChatEndToEndTest {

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
    }

    @Autowired lateinit var mvc: MockMvc
    @Autowired lateinit var postgres: TestDatabase
    @Autowired lateinit var models: SwitchableModels
    @Autowired lateinit var plans: JdbcWeekPlanRepository
    @Autowired lateinit var turnStore: dev.garmincoach.core.port.ChatTurnStore
    @Autowired lateinit var coachMessages: dev.garmincoach.app.persistence.JdbcCoachMessageRepository
    @Autowired lateinit var coachProfiles: dev.garmincoach.core.port.CoachProfileRepository
    @Autowired lateinit var transactions: org.springframework.transaction.PlatformTransactionManager

    @BeforeEach
    fun clean() {
        listOf("coach_action", "coach_message", "coach_proposal", "planned_meal", "planned_workout", "week_plan", "coach_profile").forEach { postgres.owner.update("DELETE FROM $it") }
        models.model = FakeLanguageModel(ModelStatus.NOT_CONFIGURED) { _, _ -> error("no model") }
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

    private fun say(text: String, language: String? = null): MockHttpServletResponse =
        call("POST", "/api/coach/messages", """{"text":${quote(text)}${language?.let { ""","language":"$it"""" } ?: ""}}""")

    private fun quote(s: String) = "\"" + s.replace("\\", "\\\\").replace("\"", "\\\"") + "\""

    private fun code(r: MockHttpServletResponse): String = JsonPath.read(r.contentAsString, "$.code")

    private fun profile(enabled: Boolean, intakeDone: Boolean = true) {
        val r = call(
            "PUT", "/api/coach/profile",
            """{"enabled":$enabled,"intakeDone":$intakeDone,"goalText":"","weightGoalKg":null,"weightGoalDate":null,"sessionsPerWeek":null,"fixedSessions":[],
               "earliest":"06:30","latestEnd":"21:30","bufferMinutes":30,"mealSlots":["DINNER"],"dislikes":"","notes":"","language":"nl"}""",
        )
        assertThat(r.status).describedAs(r.contentAsString).isEqualTo(200)
    }

    private fun stored(): Int = postgres.owner.queryForObject("SELECT count(*) FROM coach_message", Int::class.java) ?: 0

    private fun toolCalls(vararg calls: ToolCall) = ModelReply(null, calls.toList(), ModelStop.TOOL_CALLS)

    private fun answer(text: String) = ModelReply(text, emptyList(), ModelStop.END)

    /** An accepted plan of the current week with one HARD workout this evening (today is Sunday 2026-11-29, 10:00). */
    private fun acceptedPlanWithEveningWorkout(): Long {
        val user = testUser()
        val monday = LocalDate.parse("2026-11-23")
        val id = checkNotNull(plans.createGenerating(user, monday, NOW))
        val workout = PlanWorkout(
            date = LocalDate.parse("2026-11-29"), kind = PlannedKind.RUN, title = "Duurloop", intensity = Intensity.HARD, start = LocalTime.of(18, 0), minutes = 45, why = "x",
        )
        plans.complete(user, id, PlanContent(PlanSource.MODEL, null, "f", listOf(workout), emptyList()), NOW)
        plans.accept(user, id, NOW)
        return plans.workouts(user, id).single().id
    }

    // ------------------------------------------------------------------------------------------------ the turn

    @Test
    fun `a turn answers 200 with the reply and its proposals, both messages are stored and listed newest last with their kind`() {
        profile(enabled = true)
        models.model = FakeLanguageModel { _, _ -> answer("Je week ziet er goed uit.") }

        val r = say("Hoe staat het ervoor?", language = "nl")

        assertThat(r.status).describedAs(r.contentAsString).isEqualTo(200)
        val json = JsonPath.parse(r.contentAsString)
        assertThat(json.read<Map<String, Any?>>("$")).containsOnlyKeys("reply", "proposals")
        assertThat(json.read<Map<String, Any?>>("$.reply")).containsOnlyKeys("id", "role", "text", "createdAt", "proposalIds", "kind", "actions", "links", "photo")
        assertThat(json.read<List<Any>>("$.reply.actions")).isEmpty()
        assertThat(json.read<List<Any>>("$.reply.links")).isEmpty()
        assertThat(json.read<String>("$.reply.role")).isEqualTo("COACH")
        assertThat(json.read<String>("$.reply.text")).isEqualTo("Je week ziet er goed uit.")
        assertThat(json.read<String>("$.reply.kind")).isEqualTo("TEXT")
        assertThat(json.read<String>("$.reply.createdAt")).isEqualTo("2026-11-29T10:00:00Z")
        assertThat(json.read<List<Any>>("$.proposals")).isEmpty()

        val listed = JsonPath.parse(call("GET", "/api/coach/messages").contentAsString)
        assertThat(listed.read<Map<String, Any?>>("$")).containsOnlyKeys("messages", "hasMore")
        assertThat(listed.read<List<String>>("$.messages[*].role")).containsExactly("USER", "COACH")
        assertThat(listed.read<List<String>>("$.messages[*].text")).containsExactly("Hoe staat het ervoor?", "Je week ziet er goed uit.")
        assertThat(listed.read<List<String>>("$.messages[*].kind")).containsExactly("TEXT", "TEXT")
        assertThat(listed.read<Boolean>("$.hasMore")).isFalse()
    }

    @Test
    fun `a tool round runs in core and its result goes back to the model, the turn stores no tool traffic`() {
        profile(enabled = true)
        acceptedPlanWithEveningWorkout()
        models.model = FakeLanguageModel { request, n ->
            if (n == 1) toolCalls(ToolCall("t1", "get_week", "{}"), ToolCall("t2", "get_free_slots", """{"date":"2026-11-30"}"""))
            else answer((request.messages.filterIsInstance<ModelMessage.ToolResult>().first().json))
        }

        val r = say("Wat staat er?")

        val text = JsonPath.read<String>(r.contentAsString, "$.reply.text")
        assertThat(text).contains("Duurloop").contains("\"week\":\"2026-W48\"")
        assertThat(stored()).isEqualTo(2)
    }

    @Test
    fun `a model that keeps calling tools ends in a TOOL_LIMIT reply, stored with that kind and returned by the list too`() {
        profile(enabled = true)
        val model = FakeLanguageModel { _, _ -> toolCalls(ToolCall("t", "get_weight_trend", "{}")) }
        models.model = model

        val r = say("Alles tegelijk")

        assertThat(r.status).isEqualTo(200)
        assertThat(JsonPath.read<String>(r.contentAsString, "$.reply.kind")).isEqualTo("TOOL_LIMIT")
        assertThat(model.requests).hasSize(7)
        assertThat(JsonPath.read<List<String>>(call("GET", "/api/coach/messages").contentAsString, "$.messages[*].kind")).containsExactly("TEXT", "TOOL_LIMIT")
    }

    @Test
    fun `propose_change makes a validated proposal that the week shows and the user can accept`() {
        profile(enabled = true)
        val workoutId = acceptedPlanWithEveningWorkout()
        models.model = FakeLanguageModel { _, n ->
            if (n == 1) toolCalls(ToolCall("p", "propose_change", """{"workoutId":$workoutId,"change":{"intensity":"EASY"},"why":"Je hebt rust nodig."}"""))
            else answer("Ik stel voor om het rustiger te doen.")
        }

        val r = say("Kan het vandaag rustiger?")

        val json = JsonPath.parse(r.contentAsString)
        val proposalId = json.read<Number>("$.reply.proposalIds[0]").toLong()
        assertThat(json.read<Number>("$.proposals[0].id").toLong()).isEqualTo(proposalId)
        assertThat(json.read<String>("$.proposals[0].source")).isEqualTo("MODEL")
        assertThat(json.read<String>("$.proposals[0].status")).isEqualTo("OPEN")
        assertThat(json.read<String>("$.proposals[0].trigger")).isEqualTo("CHAT") // R28.1, stored through V18's widened check
        assertThat(json.read<String>("$.proposals[0].change.intensity")).isEqualTo("EASY")
        assertThat(json.read<String>("$.proposals[0].why")).isEqualTo("Je hebt rust nodig.")
        assertThat(json.read<String>("$.proposals[0].workout.intensity")).isEqualTo("HARD") // never applied without the user
        assertThat(JsonPath.read<List<Number>>(call("GET", "/api/week?week=2026-W48").contentAsString, "$.proposals[*].id").map { it.toLong() }).containsExactly(proposalId)

        val accepted = call("POST", "/api/coach/proposals/$proposalId/accept")
        assertThat(accepted.status).isEqualTo(200)
        assertThat(JsonPath.read<String>(call("GET", "/api/week?week=2026-W48").contentAsString, "$.days[6].workouts[0].intensity")).isEqualTo("EASY")
    }

    @Test
    fun `a proposal that breaks a rule reaches the model as an error and creates nothing`() {
        profile(enabled = true)
        val workoutId = acceptedPlanWithEveningWorkout()
        val model = FakeLanguageModel { _, n ->
            if (n == 1) toolCalls(ToolCall("p", "propose_change", """{"workoutId":$workoutId,"change":{"start":"09:00"},"why":"Eerder trainen."}"""))
            else answer("Dat kan niet.")
        }
        models.model = model

        val r = say("Kan de training een uur eerder? Het is nu 10:00")

        assertThat(JsonPath.read<List<Any>>(r.contentAsString, "$.proposals")).isEmpty()
        assertThat(postgres.owner.queryForObject("SELECT count(*) FROM coach_proposal", Int::class.java)).isZero()
        assertThat((model.requests[1].messages.last() as ModelMessage.ToolResult).isError).isTrue()
    }

    @Test
    fun `the intake prepares one profile card, the profile changes only when the person taps it, and a second tap is 409`() {
        profile(enabled = true, intakeDone = false)
        models.model = FakeLanguageModel { _, n ->
            if (n == 1) toolCalls(
                ToolCall("a", "update_profile", """{"field":"goalText","value":"Hardlopen en afvallen"}"""),
                ToolCall("b", "update_profile", """{"field":"sessionsPerWeek","value":"3"}"""),
                ToolCall("c", "update_profile", """{"field":"fixedSessions","value":"[{\"weekday\":\"TUESDAY\",\"start\":\"19:30\",\"minutes\":60,\"kind\":\"BASKETBALL\",\"intensity\":\"HARD\",\"title\":\"Basketbal\"}]"}"""),
                ToolCall("d", "update_profile", """{"field":"intakeDone","value":"true"}"""),
            ) else answer("Dank je, ik ken je nu.")
        }

        val turn = say("Ik wil hardlopen en afvallen")
        assertThat(turn.status).isEqualTo(200)

        // Nothing is saved by the turn; the answers wait on ONE card.
        val before = JsonPath.parse(call("GET", "/api/coach/profile").contentAsString)
        assertThat(before.read<String>("$.goalText")).isEmpty()
        assertThat(before.read<Boolean>("$.intakeDone")).isFalse()
        val card = JsonPath.parse(turn.contentAsString)
        assertThat(card.read<List<String>>("$.reply.actions[*].kind")).containsExactly("PROFILE")
        assertThat(card.read<List<String>>("$.reply.actions[0].lines")).hasSize(4).first().isEqualTo("Wat je wilt bereiken: Hardlopen en afvallen")
        assertThat(card.read<String>("$.reply.actions[0].status")).isEqualTo("OPEN")
        assertThat(card.read<String?>("$.reply.actions[0].doneText")).isNull()
        val id = card.read<Int>("$.reply.actions[0].id")

        val accepted = call("POST", "/api/coach/actions/$id/accept")
        assertThat(accepted.status).describedAs(accepted.contentAsString).isEqualTo(200)
        assertThat(JsonPath.read<String>(accepted.contentAsString, "$.action.status")).isEqualTo("DONE")
        assertThat(JsonPath.read<String>(accepted.contentAsString, "$.action.doneText")).isEqualTo("Opgeslagen in je profiel.")
        val profile = JsonPath.parse(call("GET", "/api/coach/profile").contentAsString)
        assertThat(profile.read<String>("$.goalText")).isEqualTo("Hardlopen en afvallen")
        assertThat(profile.read<Int>("$.sessionsPerWeek")).isEqualTo(3)
        assertThat(profile.read<Boolean>("$.intakeDone")).isTrue()
        assertThat(profile.read<Boolean>("$.enabled")).isTrue()
        assertThat(profile.read<String>("$.fixedSessions[0].weekday")).isEqualTo("TUESDAY")

        val again = call("POST", "/api/coach/actions/$id/accept")
        assertThat(again.status).isEqualTo(409)
        assertThat(code(again)).isEqualTo("ACTION_CLOSED")
    }

    // ------------------------------------------------------------------------------------------------ the statuses

    @Test
    fun `the coach off is 409 COACH_DISABLED and calls no model`() {
        val model = FakeLanguageModel { _, _ -> error("no model call expected") }
        models.model = model

        val r = say("hallo")

        assertThat(r.status).isEqualTo(409)
        assertThat(code(r)).isEqualTo("COACH_DISABLED")
        assertThat(model.requests).isEmpty()
        assertThat(stored()).isZero()
    }

    @Test
    fun `no model is 503 COACH_UNAVAILABLE and stores nothing`() {
        profile(enabled = true)
        models.model = FakeLanguageModel(ModelStatus.NOT_CONFIGURED) { _, _ -> error("no model call expected") }

        val r = say("hallo")

        assertThat(r.status).isEqualTo(503)
        assertThat(code(r)).isEqualTo("COACH_UNAVAILABLE")
        assertThat(stored()).isZero()
    }

    @Test
    fun `a model that fails is 502 COACH_FAILED and a failed turn stores nothing, not the message, the proposal nor the profile`() {
        profile(enabled = true, intakeDone = false)
        val workoutId = acceptedPlanWithEveningWorkout()
        models.model = FakeLanguageModel { _, n ->
            if (n == 1) toolCalls(
                ToolCall("a", "update_profile", """{"field":"goalText","value":"nieuw doel"}"""),
                ToolCall("b", "propose_change", """{"workoutId":$workoutId,"change":{"rest":true},"why":"Rust."}"""),
            ) else throw ModelException.Unavailable("provider down")
        }

        val r = say("hallo", language = "en")

        assertThat(r.status).isEqualTo(502)
        assertThat(code(r)).isEqualTo("COACH_FAILED")
        assertThat(stored()).isZero()
        assertThat(postgres.owner.queryForObject("SELECT count(*) FROM coach_proposal", Int::class.java)).isZero()
        assertThat(postgres.owner.queryForObject("SELECT count(*) FROM coach_action", Int::class.java)).isZero()
        val profile = JsonPath.parse(call("GET", "/api/coach/profile").contentAsString)
        assertThat(profile.read<String>("$.goalText")).isEmpty()
        assertThat(profile.read<String>("$.language")).isEqualTo("nl")
    }

    @Test
    fun `every model failure kind and an empty answer is 502 COACH_FAILED`() {
        profile(enabled = true)
        val failures = listOf<() -> ModelReply>(
            { throw ModelException.RateLimited("429") }, { throw ModelException.Rejected("401") }, { throw ModelException.Unavailable("timeout") },
            { ModelReply("", emptyList(), ModelStop.END) }, { ModelReply("no", emptyList(), ModelStop.REFUSED) },
        )
        for (failure in failures) {
            models.model = FakeLanguageModel { _, _ -> failure() }
            val r = say("hallo")
            assertThat(r.status).isEqualTo(502)
            assertThat(code(r)).isEqualTo("COACH_FAILED")
        }
        assertThat(stored()).isZero()
    }

    @Test
    fun `the daily limit is 429 COACH_DAILY_LIMIT, decided before anything is stored or sent`() {
        profile(enabled = true)
        val model = FakeLanguageModel { _, _ -> answer("ok") }
        models.model = model
        repeat(3) { assertThat(say("vraag $it").status).isEqualTo(200) }

        val r = say("een te veel")

        assertThat(r.status).isEqualTo(429)
        assertThat(code(r)).isEqualTo("COACH_DAILY_LIMIT")
        assertThat(stored()).isEqualTo(6)
        assertThat(model.requests).hasSize(3)
    }

    @Test
    fun `a bad text or language is 400, without anything stored`() {
        profile(enabled = true)
        models.model = FakeLanguageModel { _, _ -> answer("ok") }

        for (body in listOf("""{"text":""}""", """{"text":"   "}""", """{}""", """{"text":"${"x".repeat(2001)}"}""")) {
            val r = call("POST", "/api/coach/messages", body)
            assertThat(r.status).describedAs(body.take(30)).isEqualTo(400)
            assertThat(code(r)).isEqualTo("INVALID_MESSAGE")
        }
        val language = say("hoi", language = "de")
        assertThat(language.status).isEqualTo(400)
        assertThat(code(language)).isEqualTo("INVALID_LANGUAGE")
        assertThat(call("POST", "/api/coach/messages", "not json").status).isEqualTo(400)
        assertThat(say("x".repeat(2000)).status).isEqualTo(200)
        assertThat(stored()).isEqualTo(2)
    }

    @Test
    fun `while the model works no database transaction is open`() {
        profile(enabled = true)
        var open = -1
        var actual = true
        models.model = FakeLanguageModel { _, _ ->
            actual = TransactionSynchronizationManager.isActualTransactionActive()
            open = postgres.owner.queryForObject(
                "SELECT count(*) FROM pg_stat_activity WHERE datname = current_database() AND state LIKE 'idle in transaction%' AND pid <> pg_backend_pid()",
                Int::class.java,
            ) ?: -1
            answer("ok")
        }

        assertThat(say("hallo").status).isEqualTo(200)

        assertThat(actual).isFalse()
        assertThat(open).isZero()
    }

    @Test
    fun `history pages with before and limit, newest last, hasMore while older messages exist`() {
        profile(enabled = true)
        models.model = FakeLanguageModel { _, _ -> answer("ok") }
        repeat(3) { say("vraag $it") } // six messages

        val newest = JsonPath.parse(call("GET", "/api/coach/messages?limit=4").contentAsString)
        assertThat(newest.read<List<String>>("$.messages[*].text")).containsExactly("vraag 1", "ok", "vraag 2", "ok")
        assertThat(newest.read<Boolean>("$.hasMore")).isTrue()
        val firstId = newest.read<Number>("$.messages[0].id").toLong()

        val older = JsonPath.parse(call("GET", "/api/coach/messages?before=$firstId&limit=30").contentAsString)
        assertThat(older.read<List<String>>("$.messages[*].text")).containsExactly("vraag 0", "ok")
        assertThat(older.read<Boolean>("$.hasMore")).isFalse()
        assertThat(call("GET", "/api/coach/messages?limit=abc").status).isEqualTo(400)
    }

    @Test
    fun `the language of the turn goes to the model and is kept on the profile`() {
        profile(enabled = true)
        val model = FakeLanguageModel { _, _ -> answer("ok") }
        models.model = model

        say("hello", language = "en")

        assertThat(model.requests.single().system).contains("Answer in English")
        assertThat(JsonPath.read<String>(call("GET", "/api/coach/profile").contentAsString, "$.language")).isEqualTo("en")
    }

    // ------------------------------------------------------------------------------------------------ R37: the coach opens

    @Test
    fun `open answers 200 with the coach reply, a second call answers reply null and the conversation keeps exactly one message`() {
        profile(enabled = true, intakeDone = false)
        val model = FakeLanguageModel { _, _ -> answer("Hoi! Wat is je doel?") }
        models.model = model

        val first = call("POST", "/api/coach/messages/open", """{"language":"en"}""")

        assertThat(first.status).describedAs(first.contentAsString).isEqualTo(200)
        val json = JsonPath.parse(first.contentAsString)
        assertThat(json.read<Map<String, Any?>>("$")).containsOnlyKeys("reply", "proposals")
        assertThat(json.read<Map<String, Any?>>("$.reply")).containsOnlyKeys("id", "role", "text", "createdAt", "proposalIds", "kind", "actions", "links", "photo")
        assertThat(json.read<List<Any>>("$.reply.actions")).isEmpty()
        assertThat(json.read<List<Any>>("$.reply.links")).isEmpty()
        assertThat(json.read<String>("$.reply.role")).isEqualTo("COACH")
        assertThat(json.read<String>("$.reply.text")).isEqualTo("Hoi! Wat is je doel?")
        assertThat(json.read<String>("$.reply.kind")).isEqualTo("TEXT")
        assertThat(json.read<List<Any>>("$.proposals")).isEmpty()
        assertThat(model.requests.single().messages).containsExactly(ModelMessage.User(dev.garmincoach.core.planner.ChatPrompts.OPEN))
        assertThat(JsonPath.read<String>(call("GET", "/api/coach/profile").contentAsString, "$.language")).isEqualTo("en")

        val second = call("POST", "/api/coach/messages/open", """{"language":"en"}""")

        assertThat(second.status).isEqualTo(200)
        assertThat(JsonPath.read<Any?>(second.contentAsString, "$.reply")).isNull()
        assertThat(JsonPath.read<List<Any>>(second.contentAsString, "$.proposals")).isEmpty()
        assertThat(model.requests).hasSize(1)
        assertThat(stored()).isEqualTo(1)
    }

    @Test
    fun `the opening stores no card and no link even when the model prepares them`() {
        profile(enabled = true, intakeDone = false)
        models.model = FakeLanguageModel { _, n ->
            if (n == 1) toolCalls(
                ToolCall("a", "log_food", """{"slot":"BREAKFAST","items":[{"name":"Brood","amount":2,"unit":"serving","kcal":200}]}"""),
                ToolCall("b", "update_profile", """{"field":"goalText","value":"verzonnen"}"""),
                ToolCall("c", "show_link", """{"route":"food"}"""),
            ) else answer("Hoi! Wat is je doel?")
        }

        val r = call("POST", "/api/coach/messages/open", "{}")

        assertThat(r.status).describedAs(r.contentAsString).isEqualTo(200)
        assertThat(JsonPath.read<List<Any>>(r.contentAsString, "$.reply.actions")).isEmpty()
        assertThat(JsonPath.read<List<Any>>(r.contentAsString, "$.reply.links")).isEmpty()
        assertThat(postgres.owner.queryForObject("SELECT count(*) FROM coach_action", Int::class.java)).isZero()
        assertThat(postgres.owner.queryForObject("SELECT count(*) FROM coach_message WHERE links IS NOT NULL", Int::class.java)).isZero()
        assertThat(JsonPath.read<String>(call("GET", "/api/coach/profile").contentAsString, "$.goalText")).isEmpty()
    }

    @Test
    fun `open accepts an empty body and no body at all`() {
        profile(enabled = true, intakeDone = false)
        models.model = FakeLanguageModel { _, _ -> answer("Hoi!") }

        val empty = call("POST", "/api/coach/messages/open", "")
        assertThat(empty.status).describedAs(empty.contentAsString).isEqualTo(200)
        assertThat(JsonPath.read<String>(empty.contentAsString, "$.reply.text")).isEqualTo("Hoi!")
        postgres.owner.update("DELETE FROM coach_message")

        val none = call("POST", "/api/coach/messages/open")
        assertThat(none.status).describedAs(none.contentAsString).isEqualTo(200)
        assertThat(JsonPath.read<String>(none.contentAsString, "$.reply.text")).isEqualTo("Hoi!")
        assertThat(stored()).isEqualTo(1)
    }

    @Test
    fun `open answers reply null without a model call once the intake is done or the person has written`() {
        profile(enabled = true, intakeDone = true)
        val model = FakeLanguageModel { _, _ -> answer("ok") }
        models.model = model
        assertThat(JsonPath.read<Any?>(call("POST", "/api/coach/messages/open").contentAsString, "$.reply")).isNull()
        assertThat(model.requests).isEmpty()

        profile(enabled = true, intakeDone = false)
        say("hallo")
        assertThat(model.requests).hasSize(1)
        assertThat(JsonPath.read<Any?>(call("POST", "/api/coach/messages/open").contentAsString, "$.reply")).isNull()
        assertThat(model.requests).hasSize(1)
        assertThat(stored()).isEqualTo(2)
    }

    @Test
    fun `open has the statuses 409 COACH_DISABLED, 503 COACH_UNAVAILABLE, 502 COACH_FAILED and 400 INVALID_LANGUAGE, and stores nothing`() {
        val off = call("POST", "/api/coach/messages/open")
        assertThat(off.status).isEqualTo(409)
        assertThat(code(off)).isEqualTo("COACH_DISABLED")

        profile(enabled = true, intakeDone = false)
        val unavailable = call("POST", "/api/coach/messages/open")
        assertThat(unavailable.status).isEqualTo(503)
        assertThat(code(unavailable)).isEqualTo("COACH_UNAVAILABLE")

        models.model = FakeLanguageModel { _, _ -> throw ModelException.Unavailable("provider down") }
        val failed = call("POST", "/api/coach/messages/open", """{"language":"en"}""")
        assertThat(failed.status).isEqualTo(502)
        assertThat(code(failed)).isEqualTo("COACH_FAILED")

        val bad = call("POST", "/api/coach/messages/open", """{"language":"de"}""")
        assertThat(bad.status).isEqualTo(400)
        assertThat(code(bad)).isEqualTo("INVALID_LANGUAGE")

        assertThat(stored()).isZero()
        assertThat(JsonPath.read<String>(call("GET", "/api/coach/profile").contentAsString, "$.language")).isEqualTo("nl")
    }

    @Test
    fun `an opening is not stored when a message is already there at write time`() {
        profile(enabled = true, intakeDone = false)
        models.model = FakeLanguageModel { _, _ -> answer("ik was er eerst") }
        say("hallo")
        val before = stored()

        val written = turnStore.writeOpening(testUser(), "te laat", "en", NOW)

        assertThat(written).isNull()
        assertThat(stored()).isEqualTo(before)
        assertThat(JsonPath.read<String>(call("GET", "/api/coach/profile").contentAsString, "$.language")).isEqualTo("nl")
        assertThat(turnStore.writeOpening(testUser(), "nog later", null, NOW)).isNull()
    }

    @Test
    fun `writeOpening on an empty conversation stores one coach message and the language`() {
        profile(enabled = true, intakeDone = false)

        val written = turnStore.writeOpening(testUser(), "Hoi!", "en", NOW)

        assertThat(written).matches { it != null && it.role == dev.garmincoach.core.port.ChatRole.COACH && it.text == "Hoi!" && it.proposalIds.isEmpty() }
        assertThat(stored()).isEqualTo(1)
        assertThat(JsonPath.read<String>(call("GET", "/api/coach/profile").contentAsString, "$.language")).isEqualTo("en")
    }

    @Test
    fun `a new card replaces the OPEN card of the same date and slot or the same profile field, and nothing else, in the turn's transaction`() {
        profile(enabled = true)
        val user = testUser()
        val today = LocalDate.parse("2026-11-29")
        fun item(grams: Double, kcal: Double, name: String) = dev.garmincoach.core.food.EstimatedItem(name, grams, dev.garmincoach.core.food.FoodUnit.GRAM, kcal, kcal / 6, 0.0, 0.0)
        fun food(slot: dev.garmincoach.core.food.FoodSlot, grams: Double, date: LocalDate = today, name: String = "Magere kwark") =
            dev.garmincoach.core.coach.FoodLogPayload(date, slot, listOf(item(grams, grams * 0.6, name)), 0)
        fun profileCard(field: String, value: Any?, vararg more: Pair<String, Any?>) =
            dev.garmincoach.core.coach.ProfilePayload((listOf(field to value) + more).map { (f, v) -> dev.garmincoach.core.coach.ProfileChange(f, v) })
        fun turn(vararg cards: dev.garmincoach.core.coach.ActionPayload) =
            turnStore.write(user, "x", "y", dev.garmincoach.core.port.ChatKind.TEXT, emptyList(), cards.toList(), emptyList(), null, NOW)
        fun statuses(): Map<Long, String> = postgres.owner.queryForList("SELECT id, status FROM coach_action ORDER BY id").associate { (it["id"] as Number).toLong() to it["status"] as String }

        turn(food(dev.garmincoach.core.food.FoodSlot.BREAKFAST, 150.0), food(dev.garmincoach.core.food.FoodSlot.LUNCH, 100.0), food(dev.garmincoach.core.food.FoodSlot.BREAKFAST, 80.0, today.minusDays(1)), food(dev.garmincoach.core.food.FoodSlot.BREAKFAST, 40.0, name = "Toast"))
        turn(profileCard("goalText", "a"), profileCard("goalText", "b", "notes" to "n"))
        val before = statuses()
        assertThat(before.values).containsOnly("OPEN")

        turn(food(dev.garmincoach.core.food.FoodSlot.BREAKFAST, 300.0), profileCard("goalText", "c"))

        val ids = before.keys.toList()
        val after = statuses()
        assertThat(ids.map { after.getValue(it) }).describedAs("breakfast today, lunch, breakfast yesterday, toast (same slot, no shared item), goalText only, goalText with notes")
            .containsExactly("DISMISSED", "OPEN", "OPEN", "OPEN", "DISMISSED", "OPEN")
        assertThat(after.filterKeys { it !in ids }.values).describedAs("the new cards are OPEN").containsExactly("OPEN", "OPEN")
        val listed = JsonPath.parse(call("GET", "/api/coach/messages").contentAsString)
        assertThat(listed.read<List<String>>("$.messages[*].actions[*].status")).contains("DISMISSED")
        assertThat(postgres.owner.queryForObject("SELECT count(*) FROM coach_action WHERE status = 'DISMISSED' AND decided_at IS NOT NULL AND error_code IS NULL", Int::class.java)).isEqualTo(2)
    }

    @Test
    fun `a send that changes the language and an opening in progress lock in the same order and never deadlock`() {
        profile(enabled = true, intakeDone = false)
        val user = testUser()
        val pool = java.util.concurrent.Executors.newSingleThreadExecutor()
        try {
            val tx = org.springframework.transaction.support.TransactionTemplate(transactions)
            val sender = java.util.concurrent.atomic.AtomicReference<java.util.concurrent.Future<*>>()
            // T1 is an opening in progress: it holds the advisory lock, and takes the profile row lock (saveLanguage) only afterwards.
            val opening = java.util.concurrent.CompletableFuture.supplyAsync {
                dev.garmincoach.app.persistence.UserScope.run(user.value) {
                    tx.execute {
                        coachMessages.lockOpening(user)
                        sender.set(
                            pool.submit {
                                dev.garmincoach.app.persistence.UserScope.run(user.value) {
                                    turnStore.write(
                                        user, "hallo", "hoi", dev.garmincoach.core.port.ChatKind.TEXT, emptyList(),
                                        emptyList(), emptyList(), "en", NOW,
                                    )
                                }
                            },
                        )
                        val deadline = System.nanoTime() + java.time.Duration.ofSeconds(10).toNanos()
                        while ((postgres.owner.queryForObject("SELECT count(*) FROM pg_locks WHERE locktype = 'advisory' AND NOT granted", Int::class.java) ?: 0) == 0) {
                            check(System.nanoTime() < deadline) { "the send never waited for the advisory lock" }
                            Thread.onSpinWait()
                        }
                        coachProfiles.saveLanguage(user, "en", NOW) // the opening's second step; a send holding the profile lock first would deadlock here
                    }
                }
            }

            opening.get(10, java.util.concurrent.TimeUnit.SECONDS)
            sender.get().get(10, java.util.concurrent.TimeUnit.SECONDS)
        } finally {
            pool.shutdownNow()
        }

        val listed = JsonPath.parse(call("GET", "/api/coach/messages").contentAsString)
        assertThat(listed.read<List<String>>("$.messages[*].text")).containsExactly("hallo", "hoi")
    }

    @Test
    fun `the stub model opens with a Dutch or English greeting and the first intake question`() {
        val stub = dev.garmincoach.app.coach.model.FakeLanguageModel()
        fun reply(system: String) = stub.complete(
            dev.garmincoach.core.coach.port.ModelRequest(
                dev.garmincoach.core.coach.port.ModelPurpose.CHAT, system, listOf(ModelMessage.User(dev.garmincoach.core.planner.ChatPrompts.OPEN)), emptyList(),
                timeout = java.time.Duration.ofSeconds(5),
            ),
        )

        val nl = reply("Answer in Dutch\nIntake: not done yet.").text
        val en = reply("Answer in English\nIntake: not done yet.").text

        assertThat(nl).startsWith("Hoi").endsWith("?")
        assertThat(en).startsWith("Hi").endsWith("?")
        assertThat(reply("Answer in English").toolCalls).isEmpty()
    }
}
