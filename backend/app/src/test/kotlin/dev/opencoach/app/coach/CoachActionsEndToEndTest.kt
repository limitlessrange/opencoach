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

/** Sunday 2026-11-29 10:00 UTC. */
private val NOW: Instant = Instant.parse("2026-11-29T10:00:00Z")

/**
 * ADR 0025 end to end (REST -> core -> Postgres): the coach prepares food and profile cards and links, nothing changes until
 * the person taps, and a tap runs once. Models are scripted; nothing leaves the machine.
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
@Import(PostgresTestContainer::class, CoachActionsEndToEndTest.TestConfig::class)
class CoachActionsEndToEndTest {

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

    private val bread = """{"name":"Brood met kaas","amount":2,"unit":"serving","kcal":320,"proteinG":16,"carbsG":38,"fatG":10}"""

    @BeforeEach
    fun clean() {
        listOf("coach_action", "coach_message", "food_entry", "activity", "coach_profile").forEach { postgres.owner.update("DELETE FROM $it") }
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

    private fun code(r: MockHttpServletResponse): String = JsonPath.read(r.contentAsString, "$.code")

    private fun toolCalls(vararg calls: ToolCall) = ModelReply(null, calls.toList(), ModelStop.TOOL_CALLS)

    private fun answer(text: String) = ModelReply(text, emptyList(), ModelStop.END)

    /** A food card also asks for its facts (ADR 0041 V19), which gets the closing text here: unreadable, so the card stays as scripted. */
    private fun scripted(vararg calls: ToolCall): FakeLanguageModel {
        val model = FakeLanguageModel { _, n -> if (n == 1) toolCalls(*calls) else answer("Ik heb het klaargezet.") }
        models.model = model
        return model
    }

    private fun entries(): List<String> =
        postgres.owner.queryForList("SELECT name || '|' || source || '|' || slot || '|' || calendar_date FROM food_entry ORDER BY id", String::class.java).filterNotNull()

    private fun status(id: Int): String = postgres.owner.queryForObject("SELECT status FROM coach_action WHERE id = ?", String::class.java, id) ?: ""

    private fun foodCardId(r: MockHttpServletResponse): Int = JsonPath.read(r.contentAsString, "$.reply.actions[0].id")

    // ------------------------------------------------------------------------------------------------ log_food

    @Test
    fun `the stub model turns breakfast into a food card, nothing is logged until the tap, then the entry exists once`() {
        models.model = dev.opencoach.app.coach.model.FakeLanguageModel()

        val turn = say("Ik heb net ontbijt gegeten")

        assertThat(turn.status).describedAs(turn.contentAsString).isEqualTo(200)
        val json = JsonPath.parse(turn.contentAsString)
        assertThat(json.read<String>("$.reply.actions[0].kind")).isEqualTo("FOOD_LOG")
        assertThat(json.read<String>("$.reply.actions[0].status")).isEqualTo("OPEN")
        assertThat(json.read<String>("$.reply.actions[0].title")).isEqualTo("Eten loggen · ontbijt, vandaag")
        assertThat(json.read<List<String>>("$.reply.actions[0].lines")).containsExactly("Brood met kaas · 2 porties · 320 kcal", "Samen 320 kcal, 16 g eiwit")
        assertThat(json.read<String>("$.reply.actions[0].confirmLabel")).isEqualTo("Toevoegen")
        assertThat(json.read<String>("$.reply.actions[0].dismissLabel")).isEqualTo("Niet nu")
        assertThat(json.read<String?>("$.reply.actions[0].doneText")).isNull()
        assertThat(json.read<List<String>>("$.reply.actions[0].refresh")).containsExactly("food")
        assertThat(entries()).describedAs("no food entry before the tap").isEmpty()
        assertThat(postgres.owner.queryForObject("SELECT notes FROM coach_profile", String::class.java)).describedAs("nothing in the notes").isEmpty()

        val id = foodCardId(turn)
        val accepted = call("POST", "/api/coach/actions/$id/accept")
        assertThat(accepted.status).describedAs(accepted.contentAsString).isEqualTo(200)
        assertThat(JsonPath.read<String>(accepted.contentAsString, "$.action.status")).isEqualTo("DONE")
        assertThat(JsonPath.read<String>(accepted.contentAsString, "$.action.doneText")).isEqualTo("Toegevoegd bij ontbijt.")
        assertThat(entries()).containsExactly("Brood met kaas|ESTIMATE|BREAKFAST|2026-11-29")
        // ADR 0041 V19: the model logs the bread without vitamins and NOVA group; the app has them completed before the card is made.
        val day = JsonPath.parse(call("GET", "/api/food?date=2026-11-29").contentAsString)
        assertThat(day.read<Int>("$.micros.withAny")).isEqualTo(1)
        assertThat(postgres.owner.queryForObject("SELECT nova_group || ' ' || nova_source FROM food_entry", String::class.java)).isEqualTo("3 ESTIMATE")

        val again = call("POST", "/api/coach/actions/$id/accept")
        assertThat(again.status).isEqualTo(409)
        assertThat(code(again)).isEqualTo("ACTION_CLOSED")
        assertThat(entries()).hasSize(1)

        val listed = JsonPath.parse(call("GET", "/api/coach/messages").contentAsString)
        assertThat(listed.read<List<String>>("$.messages[1].actions[*].status")).containsExactly("DONE")
        assertThat(listed.read<String>("$.messages[1].actions[0].doneText")).isEqualTo("Toegevoegd bij ontbijt.")
    }

    @Test
    fun `dismissing a card logs nothing and closes it, a missing card is 404`() {
        scripted(ToolCall("a", "log_food", """{"slot":"LUNCH","items":[$bread]}"""))
        val id = foodCardId(say("lunch"))

        val dismissed = call("POST", "/api/coach/actions/$id/dismiss")

        assertThat(dismissed.status).isEqualTo(200)
        assertThat(JsonPath.read<String>(dismissed.contentAsString, "$.action.status")).isEqualTo("DISMISSED")
        assertThat(JsonPath.read<String>(dismissed.contentAsString, "$.action.doneText")).isEqualTo("Niet gedaan.")
        assertThat(entries()).isEmpty()
        assertThat(call("POST", "/api/coach/actions/$id/dismiss").status).isEqualTo(409)
        assertThat(call("POST", "/api/coach/actions/$id/accept").status).isEqualTo(409)
        val missing = call("POST", "/api/coach/actions/987654/accept")
        assertThat(missing.status).isEqualTo(404)
        assertThat(code(missing)).isEqualTo("ACTION_NOT_FOUND")
    }

    @Test
    fun `a card the food service rejects at tap time is 422 ACTION_INVALID, becomes FAILED and writes nothing`() {
        scripted(ToolCall("a", "log_food", """{"slot":"LUNCH","items":[$bread]}"""))
        val id = foodCardId(say("lunch"))
        // The stored items no longer pass S1 (a payload that predates a rule change, or was altered).
        postgres.owner.update("UPDATE coach_action SET payload = jsonb_set(payload, '{items,0,kcal}', '9000') WHERE id = ?", id)

        val r = call("POST", "/api/coach/actions/$id/accept")

        assertThat(r.status).describedAs(r.contentAsString).isEqualTo(422)
        assertThat(code(r)).isEqualTo("ACTION_INVALID")
        assertThat(JsonPath.read<String>(r.contentAsString, "$.action.status")).isEqualTo("FAILED")
        assertThat(JsonPath.read<String>(r.contentAsString, "$.action.doneText")).isEqualTo("Dit lukte niet meer; er is niets veranderd.")
        assertThat(entries()).isEmpty()
        assertThat(status(id)).isEqualTo("FAILED")
        assertThat(postgres.owner.queryForObject("SELECT error_code FROM coach_action WHERE id = ?", String::class.java, id)).isEqualTo("INVALID")
        assertThat(call("POST", "/api/coach/actions/$id/accept").status).isEqualTo(409)
    }

    @Test
    fun `during the intake an answer that names a meal slot is a profile card for the stub model, not a food card`() {
        postgres.owner.update("UPDATE coach_profile SET intake_done = false")
        models.model = dev.opencoach.app.coach.model.FakeLanguageModel()

        val turn = say("Ik wil een ontbijt in mijn plan")

        assertThat(JsonPath.read<List<String>>(turn.contentAsString, "$.reply.actions[*].kind")).containsExactly("PROFILE")
    }

    @Test
    fun `a food item that fails S1 twice is dropped from the card and counted, and a card with no valid item is a tool error without a card`() {
        val mixed = """{"slot":"SNACK","items":[$bread,{"name":"Reep","amount":1,"unit":"serving","kcal":100,"proteinG":50,"carbsG":50,"fatG":50}]}"""
        val model = scripted(
            ToolCall("first", "log_food", mixed), // ADR 0025 A27: refused once, with the name
            ToolCall("a", "log_food", mixed),
            ToolCall("b", "log_food", """{"slot":"SNACK","items":[{"name":"Reep","amount":1,"unit":"serving","kcal":100,"proteinG":50,"carbsG":50,"fatG":50}]}"""),
        )

        val r = say("tussendoortje")

        assertThat(JsonPath.read<List<String>>(r.contentAsString, "$.reply.actions[*].kind")).containsExactly("FOOD_LOG")
        assertThat(JsonPath.read<List<String>>(r.contentAsString, "$.reply.actions[0].lines").last()).isEqualTo("1 onderdeel kon de coach niet goed schatten en staat er niet bij.")
        val results = model.requests.last().messages.filterIsInstance<ModelMessage.ToolResult>()
        assertThat(results.map { it.isError }).containsExactly(true, false, true)
        assertThat(results[0].json).contains("UNUSABLE_ITEMS").contains("Reep")
        assertThat(results[2].json).contains("NO_VALID_ITEMS")
    }

    // ------------------------------------------------------------------------------------------------ update_profile

    @Test
    fun `update_profile prepares a profile card, the profile stays until the tap, and the tap writes only its field`() {
        scripted(ToolCall("a", "update_profile", """{"field":"dislikes","value":"spruitjes"}"""))
        val turn = say("ik lust geen spruitjes")
        val id = foodCardId(turn)
        assertThat(JsonPath.read<String>(turn.contentAsString, "$.reply.actions[0].kind")).isEqualTo("PROFILE")
        assertThat(JsonPath.read<List<String>>(turn.contentAsString, "$.reply.actions[0].lines")).containsExactly("Liever niet eten: spruitjes")
        assertThat(JsonPath.read<String>(call("GET", "/api/coach/profile").contentAsString, "$.dislikes")).isEmpty()
        postgres.owner.update("UPDATE coach_profile SET notes = 'eigen notitie', enabled = false") // an edit and an opt-out meanwhile

        val r = call("POST", "/api/coach/actions/$id/accept")

        assertThat(r.status).describedAs(r.contentAsString).isEqualTo(200)
        assertThat(JsonPath.read<List<String>>(r.contentAsString, "$.action.refresh")).containsExactly("profile")
        val profile = JsonPath.parse(call("GET", "/api/coach/profile").contentAsString)
        assertThat(profile.read<String>("$.dislikes")).isEqualTo("spruitjes")
        assertThat(profile.read<String>("$.notes")).isEqualTo("eigen notitie")
        assertThat(profile.read<Boolean>("$.enabled")).isFalse()
    }

    // ------------------------------------------------------------------------------------------------ show_link and the read tools

    @Test
    fun `a reply carries its links with labels, and a message JSON with a card and a link has the documented shape`() {
        val activity = insertActivity(postgres.ownerId(), 4711L)
        scripted(
            ToolCall("a", "log_food", """{"slot":"BREAKFAST","items":[$bread]}"""),
            ToolCall("b", "show_link", """{"route":"food:2026-11-29"}"""),
            ToolCall("c", "show_link", """{"route":"workout:$activity"}"""),
        )

        val r = say("laat zien")

        val json = JsonPath.parse(r.contentAsString)
        assertThat(json.read<List<Map<String, String>>>("$.reply.links")).containsExactly(
            mapOf("route" to "food:2026-11-29", "label" to "Open Eten"), mapOf("route" to "workout:$activity", "label" to "Open deze training"),
        )
        assertThat(json.read<Map<String, Any?>>("$.reply.actions[0]")).containsOnlyKeys(
            "id", "kind", "status", "title", "lines", "confirmLabel", "dismissLabel", "doneText", "refresh",
        )
        val listed = JsonPath.parse(call("GET", "/api/coach/messages").contentAsString)
        assertThat(listed.read<List<String>>("$.messages[1].links[*].route")).containsExactly("food:2026-11-29", "workout:$activity")
        assertThat(listed.read<List<Any>>("$.messages[0].links")).isEmpty()
        assertThat(listed.read<List<Any>>("$.messages[0].actions")).isEmpty()
    }

    @Test
    fun `the read tools see only this user's rows and a link to another user's workout is refused`() {
        val owner = postgres.ownerId()
        val other = checkNotNull(
            postgres.owner.queryForObject("INSERT INTO app_user (username, password_hash, role, created_at) VALUES ('hub-other', 'x', 'USER', now()) RETURNING id", Long::class.java),
        )
        val mine = insertActivity(owner, 4711L)
        val theirs = insertActivity(other, 4712L)
        postgres.owner.update("INSERT INTO food_entry (user_id, calendar_date, slot, source, name, kcal, created_at, updated_at) VALUES (?, '2026-11-29', 'SNACK', 'QUICK', 'MIJN-REEP', 100, now(), now())", owner)
        postgres.owner.update("INSERT INTO food_entry (user_id, calendar_date, slot, source, name, kcal, created_at, updated_at) VALUES (?, '2026-11-29', 'SNACK', 'QUICK', 'ANDERMANS-REEP', 100, now(), now())", other)
        val model = scripted(
            ToolCall("food", "get_food_day", "{}"), ToolCall("acts", "get_activities", """{"from":"2026-11-01","to":"2026-11-30"}"""),
            ToolCall("mine", "show_link", """{"route":"workout:$mine"}"""), ToolCall("theirs", "show_link", """{"route":"workout:$theirs"}"""),
            ToolCall("long", "get_journal", """{"from":"2026-01-01","to":"2026-11-30"}"""),
        )

        val r = say("hoe sta ik ervoor")

        assertThat(r.status).describedAs(r.contentAsString).isEqualTo(200)
        val results = model.requests[1].messages.filterIsInstance<ModelMessage.ToolResult>().associateBy { it.callId }
        assertThat(results.getValue("food").json).contains("MIJN-REEP").doesNotContain("ANDERMANS-REEP")
        assertThat(results.getValue("acts").json).contains("\"id\":$mine").doesNotContain("\"id\":$theirs")
        assertThat(results.getValue("mine").isError).isFalse()
        assertThat(results.getValue("theirs")).matches { it.isError && it.json.contains("NO_SUCH_WORKOUT") }
        assertThat(results.getValue("long")).matches { it.isError && it.json.contains("RANGE_TOO_LARGE") }
        assertThat(JsonPath.read<List<String>>(r.contentAsString, "$.reply.links[*].route")).containsExactly("workout:$mine")
    }

    private fun insertActivity(userId: Long, id: Long): Long {
        postgres.owner.update(
            """
            INSERT INTO activity (user_id, activity_id, name, type_key, start_time, start_time_local, duration_seconds, summary_raw, summary_synced_at,
                                  detail_status, detail_synced_at, file_status, route_status, strength_status)
            VALUES (?, ?, 'Duurloop', 'running', '2026-11-27T18:00:00Z', '2026-11-27T18:00:00', 3600, '{}', now(), 'DONE', now(), 'DONE', 'NONE', 'NONE')
            """.trimIndent(),
            userId, id,
        )
        return id
    }
}
