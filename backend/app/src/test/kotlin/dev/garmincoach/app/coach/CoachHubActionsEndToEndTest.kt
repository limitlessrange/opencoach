package dev.garmincoach.app.coach

import com.jayway.jsonpath.JsonPath
import dev.garmincoach.app.support.ALLOWED_ORIGIN
import dev.garmincoach.app.support.NoOwnerScope
import dev.garmincoach.app.support.OwnerScopeExtension
import dev.garmincoach.app.support.PostgresTestContainer
import dev.garmincoach.app.support.TestDatabase
import dev.garmincoach.app.week.SwitchableModels
import dev.garmincoach.core.coach.FakeLanguageModel
import dev.garmincoach.core.coach.port.ModelMessage
import dev.garmincoach.core.coach.port.ModelReply
import dev.garmincoach.core.coach.port.ModelStatus
import dev.garmincoach.core.coach.port.ModelStop
import dev.garmincoach.core.coach.port.ToolCall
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
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset

/** Sunday 2026-11-29 10:00 UTC. */
private val NOW: Instant = Instant.parse("2026-11-29T10:00:00Z")

/**
 * ADR 0025 A11 end to end (REST -> core -> Postgres): the coach prepares JOURNAL, WORKOUT_STATUS, FOOD_EDIT, FOOD_DELETE and WEEK_DRAFT
 * cards; a tap executes them through the app's own services, and a target that is gone, changed or already in place is FAILED or "nothing new".
 * Models are scripted; nothing leaves the machine.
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
@Import(PostgresTestContainer::class, CoachHubActionsEndToEndTest.TestConfig::class)
class CoachHubActionsEndToEndTest {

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

    private var owner = 0L
    private var other = 0L

    @BeforeEach
    fun clean() {
        listOf("coach_action", "coach_message", "food_entry", "journal_entry", "journal_moment", "coach_proposal", "planned_workout", "planned_meal", "week_plan", "coach_profile")
            .forEach { postgres.owner.update("DELETE FROM $it") }
        postgres.owner.update("DELETE FROM app_user WHERE id <> ?", postgres.ownerId())
        owner = postgres.ownerId()
        other = checkNotNull(
            postgres.owner.queryForObject("INSERT INTO app_user (username, password_hash, role, created_at) VALUES ('hub-a11-other', 'x', 'USER', now()) RETURNING id", Long::class.java),
        )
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

    private fun say(text: String = "doe maar") = call("POST", "/api/coach/messages", """{"text":"$text"}""")

    private fun scripted(vararg calls: ToolCall): FakeLanguageModel {
        val model = FakeLanguageModel { _, n -> if (n == 1) ModelReply(null, calls.toList(), ModelStop.TOOL_CALLS) else ModelReply("Ik heb het klaargezet.", emptyList(), ModelStop.END) }
        models.model = model
        return model
    }

    private fun results(model: FakeLanguageModel) = model.requests[1].messages.filterIsInstance<ModelMessage.ToolResult>().associateBy { it.callId }

    private fun card(r: MockHttpServletResponse, index: Int = 0) = JsonPath.parse(r.contentAsString).read<Map<String, Any?>>("$.reply.actions[$index]")

    private fun accept(card: Map<String, Any?>) = call("POST", "/api/coach/actions/${card["id"]}/accept")

    private fun actionRows(): Int = postgres.owner.queryForObject("SELECT count(*) FROM coach_action", Int::class.java) ?: -1

    private fun food(userId: Long, name: String, date: String = "2026-11-29", slot: String = "LUNCH", source: String = "ESTIMATE", amount: Int = 2, kcal: Int = 320): Long = checkNotNull(
        postgres.owner.queryForObject(
            "INSERT INTO food_entry (user_id, calendar_date, slot, source, name, amount, unit, kcal, protein_g, carbs_g, fat_g, created_at, updated_at) " +
                "VALUES (?, ?::date, ?, ?, ?, ?, 'serving', ?, 16, 38, 10, now(), now()) RETURNING id",
            Long::class.java, userId, date, slot, source, name, amount, kcal,
        ),
    )

    private fun foodRow(id: Long): String? =
        postgres.owner.queryForList("SELECT slot || '|' || amount::float8 || '|' || kcal::float8 FROM food_entry WHERE id = ?", String::class.java, id).firstOrNull()

    private fun workouts(userId: Long): Triple<Long, Long, Long> {
        postgres.owner.update(
            "INSERT INTO week_plan (user_id, id, week_start, status, source, focus, mealie_sync, created_at, updated_at, accepted_at) VALUES (?, ?, '2026-11-23', 'ACCEPTED', 'MODEL', 'x', 'NONE', now(), now(), now())",
            userId, 800 + userId,
        )
        fun workout(id: Long, date: String, title: String) = postgres.owner.update(
            "INSERT INTO planned_workout (user_id, id, plan_id, plan_date, kind, title, intensity, start_time, minutes) VALUES (?, ?, ?, ?::date, 'RUN', ?, 'EASY', '18:00', 45)",
            userId, id, 800 + userId, date, title,
        )
        val base = userId * 10
        workout(base + 1, "2026-11-27", "Rustige duurloop")
        workout(base + 2, "2026-11-29", "Zondagrun")
        workout(base + 3, "2026-11-30", "Maandagrun")
        return Triple(base + 1, base + 2, base + 3)
    }

    private fun workoutStatus(id: Long): String? = postgres.owner.queryForList("SELECT status FROM planned_workout WHERE id = ?", String::class.java, id).firstOrNull()

    private fun journalRows(userId: Long, item: String): List<String> =
        postgres.owner.queryForList("SELECT calendar_date || '|' || coalesce(time_local::text, '') FROM journal_entry WHERE user_id = ? AND item = ?", String::class.java, userId, item).filterNotNull()

    // ------------------------------------------------------------------------------------------------ JOURNAL

    @Test
    fun `a journal card is prepared, writes nothing until the tap, then puts the entry in the Dagboek, and the same card again says nothing is new`() {
        val model = scripted(ToolCall("a", "log_journal", """{"day":"yesterday","item":"SAUNA","time":"20:15"}"""))

        val turn = say()

        assertThat(turn.status).describedAs(turn.contentAsString).isEqualTo(200)
        val c = card(turn)
        assertThat(c).containsEntry("kind", "JOURNAL").containsEntry("title", "Dagboek · gisteren").containsEntry("confirmLabel", "Vastleggen").containsEntry("status", "OPEN")
        assertThat(c["lines"]).isEqualTo(listOf("Sauna · 20:15"))
        assertThat(results(model).getValue("a").isError).isFalse()
        assertThat(journalRows(owner, "SAUNA")).describedAs("nothing before the tap").isEmpty()

        val accepted = accept(c)

        assertThat(accepted.status).describedAs(accepted.contentAsString).isEqualTo(200)
        val json = JsonPath.parse(accepted.contentAsString)
        assertThat(json.read<String>("$.action.status")).isEqualTo("DONE")
        assertThat(json.read<String>("$.action.doneText")).isEqualTo("Staat in je dagboek.")
        assertThat(json.read<List<String>>("$.action.refresh")).containsExactly("journal", "today")
        assertThat(journalRows(owner, "SAUNA")).containsExactly("2026-11-28|20:15:00")

        // ADR 0025 A21.3: the same item on the same day again is no card at all (it used to be a card that said "nothing is new").
        val before = actionRows()
        val again = scripted(ToolCall("a", "log_journal", """{"day":"yesterday","item":"SAUNA","time":"20:15"}"""))
        say()
        assertThat(results(again).getValue("a")).matches { it.isError && it.json.contains("ALREADY_IN_JOURNAL") }
        assertThat(actionRows()).isEqualTo(before)
        assertThat(journalRows(owner, "SAUNA")).hasSize(1)
    }

    @Test
    fun `a journal item with another time is a real change, the exact duplicate is no card, and parts on an item without body parts are a tool error with no card`() {
        scripted(ToolCall("a", "log_journal", """{"day":"today","item":"PHYSIO","time":"09:00","parts":["lower-back"]}"""))
        accept(card(say()))
        scripted(ToolCall("a", "log_journal", """{"day":"today","item":"PHYSIO","time":"10:00","parts":["lower-back"]}"""))
        val second = accept(card(say()))

        assertThat(JsonPath.read<String>(second.contentAsString, "$.action.doneText")).isEqualTo("Staat in je dagboek.")
        assertThat(journalRows(owner, "PHYSIO")).containsExactly("2026-11-29|10:00:00")

        // ADR 0025 A21.3: the same time and parts again is no card.
        val sameDay = actionRows()
        val dup = scripted(ToolCall("a", "log_journal", """{"day":"today","item":"PHYSIO","time":"10:00","parts":["lower-back"]}"""))
        say()
        assertThat(results(dup).getValue("a")).matches { it.isError && it.json.contains("ALREADY_IN_JOURNAL") }
        assertThat(actionRows()).isEqualTo(sameDay)

        val before = actionRows()
        val model = scripted(ToolCall("bad", "log_journal", """{"day":"today","item":"SAUNA","parts":["lower-back"]}"""))
        say()
        assertThat(results(model).getValue("bad")).matches { it.isError && it.json.contains("PARTS_NOT_ALLOWED") }
        assertThat(actionRows()).isEqualTo(before)
    }

    // ------------------------------------------------------------------------------------------------ WORKOUT_STATUS

    @Test
    fun `a workout status card sets the status through the Week's service, nothing new when it already has it, and refuses a future workout`() {
        val (past, today, future) = workouts(owner)
        val model = scripted(ToolCall("p", "set_workout_status", """{"workoutId":$past,"status":"DONE"}"""), ToolCall("f", "set_workout_status", """{"workoutId":$future,"status":"DONE"}"""))

        val turn = say()

        val c = card(turn)
        assertThat(c).containsEntry("kind", "WORKOUT_STATUS").containsEntry("title", "Training bijwerken · Rustige duurloop, 27 november").containsEntry("confirmLabel", "Bijwerken")
        assertThat(c["lines"]).isEqualTo(listOf("Gedaan"))
        assertThat(results(model).getValue("f")).matches { it.isError && it.json.contains("WORKOUT_IN_FUTURE") }
        assertThat(JsonPath.read<List<Any>>(turn.contentAsString, "$.reply.actions")).hasSize(1)
        assertThat(workoutStatus(past)).isEqualTo("PLANNED")

        val accepted = accept(c)

        assertThat(JsonPath.read<String>(accepted.contentAsString, "$.action.doneText")).isEqualTo("Bijgewerkt in je week.")
        assertThat(JsonPath.read<List<String>>(accepted.contentAsString, "$.action.refresh")).containsExactly("week", "today")
        assertThat(workoutStatus(past)).isEqualTo("DONE")

        scripted(ToolCall("p", "set_workout_status", """{"workoutId":$past,"status":"DONE"}"""))
        val again = accept(card(say()))
        assertThat(JsonPath.read<String>(again.contentAsString, "$.action.doneText")).isEqualTo("Dit stond er al in; er is niets veranderd.")

        scripted(ToolCall("s", "set_workout_status", """{"workoutId":$today,"status":"SKIPPED"}"""))
        accept(card(say()))
        assertThat(workoutStatus(today)).isEqualTo("SKIPPED")
    }

    @Test
    fun `a workout status card of a plan that is no longer accepted is FAILED at the tap and changes nothing`() {
        val (past, _, _) = workouts(owner)
        scripted(ToolCall("p", "set_workout_status", """{"workoutId":$past,"status":"SKIPPED"}"""))
        val c = card(say())
        postgres.owner.update("UPDATE week_plan SET status = 'ARCHIVED' WHERE user_id = ?", owner)

        val tap = accept(c)

        assertThat(tap.status).isEqualTo(422)
        assertThat(JsonPath.read<String>(tap.contentAsString, "$.code")).isEqualTo("ACTION_INVALID")
        assertThat(workoutStatus(past)).isEqualTo("PLANNED")
        assertThat(postgres.owner.queryForObject("SELECT status FROM coach_action WHERE id = ?", String::class.java, (c["id"] as Number).toLong())).isEqualTo("FAILED")
    }

    @Test
    fun `another user's workouts, food entries and ids are refused by the tools and nothing of theirs changes`() {
        val theirs = workouts(other)
        val theirFood = food(other, "Hun brood")
        val model = scripted(
            ToolCall("w", "set_workout_status", """{"workoutId":${theirs.first},"status":"DONE"}"""),
            ToolCall("e", "edit_food", """{"entryId":$theirFood,"kcal":10}"""),
            ToolCall("d", "delete_food", """{"entryId":$theirFood}"""),
        )

        val turn = say()

        val r = results(model)
        assertThat(r.getValue("w")).matches { it.isError && it.json.contains("NO_SUCH_WORKOUT") }
        assertThat(r.getValue("e")).matches { it.isError && it.json.contains("NO_SUCH_ENTRY") }
        assertThat(r.getValue("d")).matches { it.isError && it.json.contains("NO_SUCH_ENTRY") }
        assertThat(JsonPath.read<List<Any>>(turn.contentAsString, "$.reply.actions")).isEmpty()
        assertThat(workoutStatus(theirs.first)).isEqualTo("PLANNED")
        assertThat(foodRow(theirFood)).isEqualTo("LUNCH|2|320")
    }

    // ------------------------------------------------------------------------------------------------ FOOD_EDIT

    @Test
    fun `a food edit card shows Was and Wordt, the tap changes the entry with the PATCH rules, and an entry edited meanwhile makes it FAILED`() {
        val id = food(owner, "Brood met kaas")
        val model = scripted(ToolCall("e", "edit_food", """{"entryId":$id,"amount":1,"kcal":160,"proteinG":8,"carbsG":19,"fatG":5,"slot":"DINNER"}"""))

        val turn = say()

        val c = card(turn)
        assertThat(results(model).getValue("e").isError).isFalse()
        assertThat(c).containsEntry("kind", "FOOD_EDIT").containsEntry("title", "Eten aanpassen · Brood met kaas").containsEntry("confirmLabel", "Aanpassen")
        assertThat(c["lines"]).isEqualTo(listOf("Was: 2 porties · 320 kcal · Lunch", "Wordt: 1 portie · 160 kcal · Avondeten"))
        assertThat(foodRow(id)).describedAs("nothing before the tap").isEqualTo("LUNCH|2|320")

        val accepted = accept(c)

        assertThat(accepted.status).describedAs(accepted.contentAsString).isEqualTo(200)
        assertThat(JsonPath.read<String>(accepted.contentAsString, "$.action.doneText")).isEqualTo("Aangepast.")
        assertThat(JsonPath.read<List<String>>(accepted.contentAsString, "$.action.refresh")).containsExactly("food")
        assertThat(foodRow(id)).isEqualTo("DINNER|1|160")

        // The person changes the entry in the app after the card was made: the tap does not overwrite that.
        val second = scripted(ToolCall("e", "edit_food", """{"entryId":$id,"kcal":200}"""))
        val stale = card(say())
        assertThat(results(second).getValue("e").isError).isFalse()
        assertThat(call("PATCH", "/api/food/entries/$id", """{"kcal":170,"proteinG":null,"carbsG":null,"fatG":null}""").status).isEqualTo(200)

        val tap = accept(stale)

        assertThat(tap.status).isEqualTo(422)
        assertThat(JsonPath.read<String>(tap.contentAsString, "$.code")).isEqualTo("ACTION_INVALID")
        assertThat(JsonPath.read<String>(tap.contentAsString, "$.action.doneText")).isEqualTo("Dit lukte niet meer; er is niets veranderd.")
        assertThat(foodRow(id)).isEqualTo("DINNER|1|170")
    }

    @Test
    fun `a food edit card whose entry is deleted meanwhile is FAILED`() {
        val id = food(owner, "Brood met kaas")
        scripted(ToolCall("e", "edit_food", """{"entryId":$id,"amount":3}"""))
        val c = card(say())
        assertThat(call("DELETE", "/api/food/entries/$id").status).isEqualTo(204)

        val tap = accept(c)

        assertThat(tap.status).isEqualTo(422)
        assertThat(JsonPath.read<String>(tap.contentAsString, "$.action.status")).isEqualTo("FAILED")
    }

    @Test
    fun `edit_food refuses numbers that do not add up, entries older than 31 days and a call without a change, with no card`() {
        val fresh = food(owner, "Brood")
        val old = food(owner, "Oud brood", date = "2026-10-20")
        val model = scripted(
            ToolCall("s1", "edit_food", """{"entryId":$fresh,"kcal":100,"proteinG":50,"carbsG":50,"fatG":50}"""),
            ToolCall("old", "edit_food", """{"entryId":$old,"kcal":100}"""),
            ToolCall("none", "edit_food", """{"entryId":$fresh}"""),
        )

        val turn = say()

        val r = results(model)
        assertThat(r.getValue("s1")).matches { it.isError && it.json.contains("INVALID_NUTRITION") }
        assertThat(r.getValue("old")).matches { it.isError && it.json.contains("ENTRY_TOO_OLD") }
        assertThat(r.getValue("none")).matches { it.isError && it.json.contains("NOTHING_TO_CHANGE") }
        assertThat(JsonPath.read<List<Any>>(turn.contentAsString, "$.reply.actions")).isEmpty()
        assertThat(foodRow(fresh)).isEqualTo("LUNCH|2|320")
    }

    // ------------------------------------------------------------------------------------------------ FOOD_DELETE

    @Test
    fun `a food delete card removes only that entry at the tap, and is FAILED when the entry is gone`() {
        val gone = food(owner, "Weg brood", slot = "BREAKFAST", date = "2026-11-28")
        val keep = food(owner, "Blijf brood")
        scripted(ToolCall("d", "delete_food", """{"entryId":$gone}"""))
        val c = card(say())
        assertThat(c).containsEntry("kind", "FOOD_DELETE").containsEntry("title", "Eten verwijderen · ontbijt, gisteren").containsEntry("confirmLabel", "Verwijderen")
        assertThat(c["lines"]).isEqualTo(listOf("Weg brood · 2 porties · 320 kcal"))
        assertThat(foodRow(gone)).describedAs("nothing before the tap").isNotNull()

        val accepted = accept(c)

        assertThat(JsonPath.read<String>(accepted.contentAsString, "$.action.doneText")).isEqualTo("Verwijderd.")
        assertThat(JsonPath.read<List<String>>(accepted.contentAsString, "$.action.refresh")).containsExactly("food")
        assertThat(foodRow(gone)).isNull()
        assertThat(foodRow(keep)).isNotNull()

        scripted(ToolCall("d", "delete_food", """{"entryId":$keep}"""))
        val second = card(say())
        assertThat(call("DELETE", "/api/food/entries/$keep").status).isEqualTo(204)
        val tap = accept(second)
        assertThat(tap.status).isEqualTo(422)
        assertThat(JsonPath.read<String>(tap.contentAsString, "$.action.status")).isEqualTo("FAILED")
    }

    // ------------------------------------------------------------------------------------------------ WEEK_DRAFT

    @Test
    fun `a week draft card starts a draft for the week at the tap and the generation runs after the commit, the accepted plan stays`() {
        workouts(owner)
        val model = scripted(ToolCall("w", "request_week_draft", """{"week":"next"}"""))

        val turn = say("maak een nieuw plan")

        val c = card(turn)
        assertThat(results(model).getValue("w").isError).isFalse()
        assertThat(c).containsEntry("kind", "WEEK_DRAFT").containsEntry("title", "Nieuw weekvoorstel · 30 november – 6 december").containsEntry("confirmLabel", "Voorstel maken")
        assertThat(postgres.owner.queryForObject("SELECT count(*) FROM week_plan WHERE week_start = '2026-11-30'", Int::class.java)).describedAs("nothing before the tap").isZero()
        models.model = FakeLanguageModel(ModelStatus.NOT_CONFIGURED) { _, _ -> error("no model") } // the draft takes the deterministic fallback

        val accepted = accept(c)

        assertThat(accepted.status).describedAs(accepted.contentAsString).isEqualTo(200)
        assertThat(JsonPath.read<String>(accepted.contentAsString, "$.action.doneText")).isEqualTo("De coach maakt je voorstel; je ziet het zo in Week.")
        assertThat(JsonPath.read<List<String>>(accepted.contentAsString, "$.action.refresh")).containsExactly("week")
        var status: String? = null
        val deadline = System.nanoTime() + 20_000_000_000L
        while (System.nanoTime() < deadline) {
            status = postgres.owner.queryForList("SELECT status FROM week_plan WHERE week_start = '2026-11-30'", String::class.java).firstOrNull()
            if (status == "DRAFT") break
            Thread.sleep(100)
        }
        assertThat(status).describedAs("the draft was generated on the coach executor after the tap committed").isEqualTo("DRAFT")
        assertThat(postgres.owner.queryForObject("SELECT status FROM week_plan WHERE week_start = '2026-11-23'", String::class.java)).isEqualTo("ACCEPTED")
    }

    @Test
    fun `a week draft is refused by the tool when a draft exists, and FAILED at the tap when one appeared meanwhile`() {
        scripted(ToolCall("w", "request_week_draft", """{"week":"next"}"""))
        val c = card(say())
        postgres.owner.update(
            "INSERT INTO week_plan (user_id, week_start, status, created_at, updated_at) VALUES (?, '2026-11-30', 'GENERATING', now(), now())", owner,
        )

        val tap = accept(c)

        assertThat(tap.status).isEqualTo(422)
        assertThat(JsonPath.read<String>(tap.contentAsString, "$.action.status")).isEqualTo("FAILED")

        val model = scripted(ToolCall("w", "request_week_draft", """{"week":"next"}"""))
        val turn = say()
        assertThat(results(model).getValue("w")).matches { it.isError && it.json.contains("DRAFT_EXISTS") }
        assertThat(JsonPath.read<List<Any>>(turn.contentAsString, "$.reply.actions")).isEmpty()
    }
}
