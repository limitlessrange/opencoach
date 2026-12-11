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
import java.util.concurrent.ExecutorService
import java.util.concurrent.TimeUnit

/** Sunday 2026-11-29 10:00 UTC: the planned week 2026-W49 starts on Monday 2026-11-30. */
private val NOW: Instant = Instant.parse("2026-11-29T10:00:00Z")

/**
 * ADR 0026 end to end (REST -> core -> Postgres): a consult turns into a focus and a workout the person taps, the workout page
 * REST, the validation with the body spots, the fixed sessions that follow a workout into the week, and the focus that comes due.
 * Models are scripted or the stub's; nothing leaves the machine.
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
@Import(PostgresTestContainer::class, WorkoutBuilderEndToEndTest.TestConfig::class)
class WorkoutBuilderEndToEndTest {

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
    @Autowired @Qualifier("coachExecutor") lateinit var coach: ExecutorService

    @BeforeEach
    fun clean() {
        listOf(
            "coach_action", "coach_message", "coach_proposal", "planned_meal", "planned_workout", "week_plan", "workout_template", "coach_focus", "body_log", "coach_profile",
        ).forEach { postgres.owner.update("DELETE FROM $it") }
        postgres.owner.update("DELETE FROM app_user WHERE id <> ?", postgres.ownerId())
        models.model = FakeLanguageModel(ModelStatus.NOT_CONFIGURED) { _, _ -> error("no model") }
        profile()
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

    private fun profile(fixed: String = "[]", language: String = "nl") {
        val r = call(
            "PUT", "/api/coach/profile",
            """{"enabled":true,"intakeDone":true,"goalText":"","weightGoalKg":null,"weightGoalDate":null,"sessionsPerWeek":null,"fixedSessions":$fixed,
               "earliest":"06:30","latestEnd":"21:30","bufferMinutes":30,"mealSlots":["DINNER"],"dislikes":"","notes":"","language":"$language"}""",
        )
        assertThat(r.status).describedAs(r.contentAsString).isEqualTo(200)
    }

    private fun say(text: String) = call("POST", "/api/coach/messages", """{"text":"$text"}""")

    private fun code(r: MockHttpServletResponse): String = JsonPath.read(r.contentAsString, "$.code")

    private fun scripted(vararg calls: ToolCall): FakeLanguageModel {
        val model = FakeLanguageModel { _, n -> if (n == 1) ModelReply(null, calls.toList(), ModelStop.TOOL_CALLS) else ModelReply("Ik heb het klaargezet.", emptyList(), ModelStop.END) }
        models.model = model
        return model
    }

    private fun cardIds(r: MockHttpServletResponse): List<Int> = JsonPath.read(r.contentAsString, "$.reply.actions[*].id")

    private fun accept(id: Int): MockHttpServletResponse = call("POST", "/api/coach/actions/$id/accept").also {
        assertThat(it.status).describedAs(it.contentAsString).isEqualTo(200)
    }

    private fun count(table: String): Long = checkNotNull(postgres.owner.queryForObject("SELECT count(*) FROM $table", Long::class.java))

    private val ownSteps = """[
        {"exerciseId":"Hamstring_Stretch","sets":2,"holdSeconds":30,"perSide":true,"restSeconds":15,"why":"Rekt je achterkant"},
        {"name":"Wandoefening","sets":2,"reps":8,"restSeconds":20,"how":"Schuif je armen langs de muur","why":"Ruimte voor je schouderbladen"}]"""

    /** Stores a workout through the coach, the way a person does: a card, then a tap. Returns its id. */
    private fun savedWorkout(name: String = "Losmaken", minutes: Int = 25, steps: String = ownSteps): Int {
        scripted(ToolCall("a", "propose_workout", """{"name":"$name","kind":"MOBILITY","minutes":$minutes,"steps":$steps}"""))
        accept(cardIds(say("maak een workout")).single())
        return postgres.owner.queryForObject("SELECT max(id) FROM workout_template", Int::class.java) ?: error("no workout stored")
    }

    // ------------------------------------------------------------------------------------------------ the consult

    @Test
    fun `a stiff message makes a focus card and a workout card for the stub, nothing is stored before the taps, and the workout page has the enriched steps`() {
        models.model = dev.garmincoach.app.coach.model.FakeLanguageModel()

        val turn = say("Mijn schouders en heupen voelen stijf na yoga")

        assertThat(turn.status).describedAs(turn.contentAsString).isEqualTo(200)
        val json = JsonPath.parse(turn.contentAsString)
        assertThat(json.read<List<String>>("$.reply.actions[*].kind")).containsExactly("FOCUS", "WORKOUT_NEW")
        assertThat(json.read<String>("$.reply.actions[0].title")).isEqualTo("Focus vastleggen · Stijve schouders en heupen")
        assertThat(json.read<List<String>>("$.reply.actions[0].lines")).containsExactly("Terugkijken op 13 december")
        assertThat(json.read<String>("$.reply.actions[1].title")).isEqualTo("Nieuwe workout · Losmaken: schouders en heupen, 25 min")
        assertThat(json.read<List<String>>("$.reply.actions[1].lines").first()).isEqualTo("Knee Across The Body · 2 × 20 s per kant")
        assertThat(json.read<List<String>>("$.reply.actions[1].lines").last()).isEqualTo("Wandoefening voor je schouders · 2 × 8")
        assertThat(json.read<List<String>>("$.reply.actions[*].status")).containsOnly("OPEN")
        assertThat(count("workout_template")).describedAs("no workout before the tap").isZero()
        assertThat(count("coach_focus")).describedAs("no focus before the tap").isZero()

        val ids = cardIds(turn)
        assertThat(JsonPath.read<String>(accept(ids[0]).contentAsString, "$.action.doneText")).isEqualTo("Vastgelegd. De coach komt erop terug.")
        assertThat(JsonPath.read<String>(accept(ids[1]).contentAsString, "$.action.doneText")).isEqualTo("Bewaard bij je workouts.")

        val focusId = postgres.owner.queryForObject("SELECT id FROM coach_focus", Long::class.java)
        val list = JsonPath.parse(call("GET", "/api/workouts/templates").contentAsString)
        assertThat(list.read<List<Any>>("$.workouts")).hasSize(1)
        val id = list.read<Int>("$.workouts[0].id")
        assertThat(list.read<Int>("$.workouts[0].focusId").toLong()).isEqualTo(focusId)

        val one = call("GET", "/api/workouts/templates/$id")
        assertThat(one.status).isEqualTo(200)
        val w = JsonPath.parse(one.contentAsString)
        assertThat(w.read<String>("$.kind")).isEqualTo("MOBILITY")
        assertThat(w.read<Int>("$.minutes")).isEqualTo(25)
        assertThat(w.read<String>("$.focus.topic")).isEqualTo("Stijve schouders en heupen")
        assertThat(w.read<List<Any>>("$.steps")).hasSize(5)
        assertThat(w.read<String>("$.steps[0].exerciseId")).isEqualTo("Knee_Across_The_Body")
        assertThat(w.read<String>("$.steps[0].name")).isEqualTo("Knee Across The Body")
        assertThat(w.read<Any?>("$.steps[0].loadsSpot")).describedAs("no open spot, nothing is marked").isNull()
        assertThat(w.read<Int>("$.steps[0].photos")).isEqualTo(2)
        assertThat(w.read<String>("$.steps[0].instructions[0]")).startsWith("Ga op de grond liggen met je rechterbeen gestrekt")
        assertThat(w.read<Boolean>("$.steps[0].perSide")).isTrue()
        assertThat(w.read<Int>("$.steps[0].holdSeconds")).isEqualTo(20)
        assertThat(w.read<Any?>("$.steps[0].reps")).isNull()
        assertThat(w.read<String?>("$.steps[4].exerciseId")).isNull()
        assertThat(w.read<Int>("$.steps[4].photos")).isZero()
        assertThat(w.read<List<String>>("$.steps[4].instructions")).isEmpty()
        assertThat(w.read<String>("$.steps[4].how")).startsWith("Sta met je rug tegen een muur")
        assertThat(JsonPath.read<String>(call("GET", "/api/workouts/templates/$id?lang=en").contentAsString, "$.steps[0].instructions[0]")).startsWith("Lie down on the floor with your right leg straight")
        assertThat(call("GET", "/api/exercises/Groiners/photos/1").status).describedAs("the ADR 0016 photo endpoint serves the new exercise").isEqualTo(200)
    }

    @Test
    fun `a dismissed workout card stores nothing`() {
        scripted(ToolCall("a", "propose_workout", """{"name":"Losmaken","kind":"MOBILITY","minutes":25,"steps":$ownSteps}"""))
        val id = cardIds(say("maak een workout")).single()

        val dismissed = call("POST", "/api/coach/actions/$id/dismiss")

        assertThat(dismissed.status).isEqualTo(200)
        assertThat(count("workout_template")).isZero()
    }

    @Test
    fun `a change card lists what changes and the tap changes the workout`() {
        val id = savedWorkout()
        scripted(
            ToolCall(
                "a", "change_workout",
                """{"workoutId":$id,"minutes":30,"steps":[
                    {"exerciseId":"Hamstring_Stretch","sets":3,"holdSeconds":45,"perSide":true,"restSeconds":15,"why":"Rekt je achterkant"},
                    {"exerciseId":"Cat_Stretch","sets":2,"reps":10,"restSeconds":15,"why":"Mobiliseert je rug"}]}""",
            ),
        )

        val turn = say("pas mijn workout aan")

        assertThat(JsonPath.read<String>(turn.contentAsString, "$.reply.actions[0].kind")).isEqualTo("WORKOUT_CHANGE")
        assertThat(JsonPath.read<List<String>>(turn.contentAsString, "$.reply.actions[0].lines"))
            .containsExactly("Duur: 30 min", "+ Cat Stretch · 2 × 10", "− Wandoefening", "Hamstring Stretch · 3 × 45 s per kant")
        assertThat(postgres.owner.queryForObject("SELECT minutes FROM workout_template WHERE id = ?", Int::class.java, id)).describedAs("nothing before the tap").isEqualTo(25)

        accept(cardIds(turn).single())

        val w = JsonPath.parse(call("GET", "/api/workouts/templates/$id").contentAsString)
        assertThat(w.read<Int>("$.minutes")).isEqualTo(30)
        assertThat(w.read<List<String>>("$.steps[*].name")).containsExactly("Hamstring Stretch", "Cat Stretch")
    }

    // ------------------------------------------------------------------------------------------------ the REST of the workout page

    @Test
    fun `PATCH changes the fields sent, validates the steps, and DELETE removes the workout`() {
        val id = savedWorkout()

        val renamed = call("PATCH", "/api/workouts/templates/$id", """{"name":"Anders","minutes":40}""")
        assertThat(renamed.status).describedAs(renamed.contentAsString).isEqualTo(200)
        assertThat(JsonPath.read<String>(renamed.contentAsString, "$.name")).isEqualTo("Anders")
        assertThat(JsonPath.read<List<Any>>(renamed.contentAsString, "$.steps")).describedAs("steps untouched").hasSize(2)

        val reordered = call(
            "PATCH", "/api/workouts/templates/$id",
            """{"steps":[
                {"name":"Wandoefening","sets":3,"reps":8,"restSeconds":20,"how":"Schuif je armen langs de muur","why":"Ruimte voor je schouderbladen"},
                {"exerciseId":"Hamstring_Stretch","sets":2,"holdSeconds":30,"perSide":true,"restSeconds":15,"why":"Rekt je achterkant"}]}""",
        )
        assertThat(reordered.status).describedAs(reordered.contentAsString).isEqualTo(200)
        assertThat(JsonPath.read<List<String>>(reordered.contentAsString, "$.steps[*].name")).containsExactly("Wandoefening", "Hamstring Stretch")
        assertThat(JsonPath.read<Int>(reordered.contentAsString, "$.steps[0].sets")).isEqualTo(3)

        val bad = call("PATCH", "/api/workouts/templates/$id", """{"steps":[{"name":"X","sets":11,"reps":8,"restSeconds":20,"why":"y"}]}""")
        assertThat(bad.status).isEqualTo(400)
        assertThat(code(bad)).isEqualTo("INVALID_WORKOUT")
        assertThat(JsonPath.read<String>(bad.contentAsString, "$.field")).isEqualTo("steps[0].sets")
        val wrongShape = call("PATCH", "/api/workouts/templates/$id", """{"steps":[{"name":"X","sets":"veel","reps":8,"restSeconds":20,"why":"y"}]}""")
        assertThat(wrongShape.status).isEqualTo(400)
        assertThat(code(wrongShape)).isEqualTo("INVALID_WORKOUT")
        assertThat(call("PATCH", "/api/workouts/templates/$id", """{"minutes":4}""").status).isEqualTo(400)
        assertThat(JsonPath.read<Int>(call("GET", "/api/workouts/templates/$id").contentAsString, "$.minutes")).describedAs("a refused edit changes nothing").isEqualTo(40)

        assertThat(call("PATCH", "/api/workouts/templates/987654", """{"name":"x"}""").status).isEqualTo(404)
        assertThat(call("GET", "/api/workouts/templates/987654").status).isEqualTo(404)
        assertThat(code(call("DELETE", "/api/workouts/templates/987654"))).isEqualTo("WORKOUT_NOT_FOUND")

        assertThat(call("DELETE", "/api/workouts/templates/$id").status).isEqualTo(204)
        assertThat(call("GET", "/api/workouts/templates/$id").status).isEqualTo(404)
        assertThat(JsonPath.read<List<Any>>(call("GET", "/api/workouts/templates").contentAsString, "$.workouts")).isEmpty()
    }

    @Test
    fun `a step that loads a spot in REST mode is refused for an edit and for a card, a step already in the workout stays editable`() {
        val id = savedWorkout()
        postgres.owner.update(
            "INSERT INTO body_log (user_id, calendar_date, part, kind, severity, created_at, updated_at) VALUES (?, '2026-11-29', 'knee-left', 'PAIN', 'BAD', now(), now())",
            postgres.ownerId(),
        )
        val squat = """{"exerciseId":"Goblet_Squat","sets":3,"reps":8,"restSeconds":30,"why":"Benen"}"""

        val refused = call("PATCH", "/api/workouts/templates/$id", """{"steps":[$squat]}""")
        assertThat(refused.status).isEqualTo(400)
        assertThat(code(refused)).isEqualTo("INVALID_WORKOUT")
        assertThat(JsonPath.read<String>(refused.contentAsString, "$.field")).isEqualTo("steps[0].exerciseId")

        // The hamstring stretch was in the workout before the knee started to hurt (hamstrings are muscles of the knee part): the
        // person can still change or keep it, while the same stretch as a NEW step would be refused like the squat.
        // The page marks the step that loads the spot now (ADR 0026 B13), in the request language.
        assertThat(JsonPath.read<String>(call("GET", "/api/workouts/templates/$id").contentAsString, "$.steps[0].loadsSpot")).isEqualTo("knie")
        assertThat(JsonPath.read<String>(call("GET", "/api/workouts/templates/$id?lang=en").contentAsString, "$.steps[0].loadsSpot")).isEqualTo("knee")
        assertThat(JsonPath.read<Any?>(call("GET", "/api/workouts/templates/$id").contentAsString, "$.steps[1].loadsSpot")).isNull()
        // More sets of it is a raise: judged again, refused. Fewer seconds is fine.
        val raised = call("PATCH", "/api/workouts/templates/$id", """{"steps":[{"exerciseId":"Hamstring_Stretch","sets":3,"holdSeconds":30,"perSide":true,"restSeconds":15,"why":"Rekt je achterkant"}]}""")
        assertThat(raised.status).isEqualTo(400)
        val stillThere = call("PATCH", "/api/workouts/templates/$id", """{"steps":[{"exerciseId":"Hamstring_Stretch","sets":2,"holdSeconds":25,"perSide":true,"restSeconds":15,"why":"Rekt je achterkant"}]}""")
        assertThat(stillThere.status).describedAs(stillThere.contentAsString).isEqualTo(200)

        val model = scripted(ToolCall("a", "propose_workout", """{"name":"Benen","kind":"STRENGTH","minutes":30,"steps":[$squat]}"""), ToolCall("b", "search_exercises", """{"role":"STRENGTH"}"""))
        val turn = say("benen trainen")
        assertThat(JsonPath.read<List<Any>>(turn.contentAsString, "$.reply.actions")).isEmpty()
        val results = model.requests[1].messages.filterIsInstance<ModelMessage.ToolResult>()
        assertThat(results[0]).matches { it.isError && it.json.contains("INVALID_WORKOUT") }
        assertThat(results[1].json).doesNotContain("Goblet_Squat")
    }

    // ------------------------------------------------------------------------------------------------ in the week

    @Test
    fun `a schedule card puts the workout in the fixed sessions, the planner carries its id into the week, and a change of the workout moves the session along`() {
        val id = savedWorkout()
        scripted(ToolCall("a", "schedule_workout", """{"workoutId":$id,"weekdays":["WEDNESDAY","FRIDAY"],"start":"18:30","intensity":"EASY"}"""))
        val turn = say("zet het in mijn week")
        assertThat(JsonPath.read<String>(turn.contentAsString, "$.reply.actions[0].title")).isEqualTo("Inplannen · Losmaken, wo, vr")
        assertThat(JsonPath.read<List<Any>>(call("GET", "/api/coach/profile").contentAsString, "$.fixedSessions")).describedAs("nothing before the tap").isEmpty()

        val done = accept(cardIds(turn).single())

        assertThat(JsonPath.read<String>(done.contentAsString, "$.action.doneText")).isEqualTo("Staat nu in je week.")
        val sessions = JsonPath.parse(call("GET", "/api/coach/profile").contentAsString)
        assertThat(sessions.read<List<String>>("$.fixedSessions[*].weekday")).containsExactly("WEDNESDAY", "FRIDAY")
        assertThat(sessions.read<List<Int>>("$.fixedSessions[*].workoutId")).containsOnly(id)
        assertThat(sessions.read<String>("$.fixedSessions[0].kind")).isEqualTo("MOBILITY")
        assertThat(sessions.read<Int>("$.fixedSessions[0].minutes")).isEqualTo(25)

        // Drafts the week (FALLBACK: no model) and reads it.
        val draft = call("POST", "/api/week/draft", """{"week":"2026-W49"}""")
        assertThat(draft.status).describedAs(draft.contentAsString).isEqualTo(202)
        coach.submit {}.get(30, TimeUnit.SECONDS)
        val week = JsonPath.parse(call("GET", "/api/week?week=2026-W49").contentAsString)
        val workouts = week.read<List<Map<String, Any?>>>("$.days[*].workouts[*]")
        assertThat(workouts).hasSize(2)
        assertThat(workouts.map { it["workoutId"] }).containsOnly(id)
        assertThat(workouts).allMatch { it["kind"] == "MOBILITY" && it["title"] == "Losmaken" && it["minutes"] == 25 && it["fixed"] == true }

        // Changing the length of the workout changes its sessions, and removing the workout only removes the link.
        assertThat(call("PATCH", "/api/workouts/templates/$id", """{"minutes":40}""").status).isEqualTo(200)
        assertThat(JsonPath.read<List<Int>>(call("GET", "/api/coach/profile").contentAsString, "$.fixedSessions[*].minutes")).containsOnly(40)
        assertThat(call("DELETE", "/api/workouts/templates/$id").status).isEqualTo(204)
        val after = JsonPath.parse(call("GET", "/api/coach/profile").contentAsString)
        assertThat(after.read<List<Any?>>("$.fixedSessions[*].workoutId")).containsOnlyNulls()
        assertThat(after.read<List<Int>>("$.fixedSessions[*].minutes")).containsOnly(40)
        assertThat(postgres.owner.queryForList("SELECT workout_id FROM planned_workout", Long::class.javaObjectType)).hasSize(2).containsOnlyNulls()
        assertThat(JsonPath.read<List<Any?>>(call("GET", "/api/week?week=2026-W49").contentAsString, "$.days[*].workouts[*].workoutId")).containsOnlyNulls()
    }

    @Test
    fun `a profile PUT without a workoutId keeps the link, null removes it, and an id that is not the person's own is refused`() {
        val id = savedWorkout()
        scripted(ToolCall("a", "schedule_workout", """{"workoutId":$id,"weekdays":["WEDNESDAY"],"start":"18:30"}"""))
        accept(cardIds(say("plan het in")).single())
        fun session(extra: String = "") = """[{"weekday":"WEDNESDAY","start":"18:30","minutes":25,"kind":"MOBILITY","intensity":"NORMAL","title":"Losmaken"$extra}]"""
        fun linked() = JsonPath.read<List<Any?>>(call("GET", "/api/coach/profile").contentAsString, "$.fixedSessions[*].workoutId")

        profile(fixed = session()) // an older client: the field is absent
        assertThat(linked()).containsExactly(id)

        profile(fixed = session(""","workoutId":null"""))
        assertThat(linked()).containsOnlyNulls()

        profile(fixed = session(""","workoutId":$id"""))
        assertThat(linked()).containsExactly(id)

        val unknown = call(
            "PUT", "/api/coach/profile",
            """{"enabled":true,"intakeDone":true,"goalText":"","weightGoalKg":null,"weightGoalDate":null,"sessionsPerWeek":null,"fixedSessions":${session(""","workoutId":987654""")},
               "earliest":"06:30","latestEnd":"21:30","bufferMinutes":30,"mealSlots":["DINNER"],"dislikes":"","notes":""}""",
        )
        assertThat(unknown.status).isEqualTo(400)
        assertThat(code(unknown)).isEqualTo("INVALID_PROFILE")
        assertThat(linked()).describedAs("a refused PUT changes nothing").containsExactly(id)

        // B9: a linked session takes minutes, kind and title from the workout, whatever a stale form says.
        profile(fixed = """[{"weekday":"WEDNESDAY","start":"18:30","minutes":99,"kind":"RUN","intensity":"NORMAL","title":"Oud","workoutId":$id}]""")
        val stored = JsonPath.parse(call("GET", "/api/coach/profile").contentAsString)
        assertThat(stored.read<Int>("$.fixedSessions[0].minutes")).isEqualTo(25)
        assertThat(stored.read<String>("$.fixedSessions[0].kind")).isEqualTo("MOBILITY")
        assertThat(stored.read<String>("$.fixedSessions[0].title")).isEqualTo("Losmaken")

        // B9: the workout is gone (deleted elsewhere) and a stale form still names it: the link is dropped, no error.
        postgres.owner.update("DELETE FROM workout_template")
        profile(fixed = session(""","workoutId":$id"""))
        assertThat(linked()).containsOnlyNulls()
    }

    // ------------------------------------------------------------------------------------------------ focus

    @Test
    fun `the focus endpoints list the person's focuses and close one with its outcome, a second close and an unknown id`() {
        postgres.owner.update(
            "INSERT INTO coach_focus (user_id, topic, conclusion, status, review_on, created_at) VALUES (?, 'Stijve schouders', 'Mobiliteit', 'ACTIVE', '2026-12-13', now())",
            postgres.ownerId(),
        )
        val id = postgres.owner.queryForObject("SELECT id FROM coach_focus", Int::class.java)

        val list = JsonPath.parse(call("GET", "/api/coach/focus").contentAsString)
        assertThat(list.read<List<String>>("$.focus[*].topic")).containsExactly("Stijve schouders")
        assertThat(list.read<String>("$.focus[0].status")).isEqualTo("ACTIVE")
        assertThat(list.read<String>("$.focus[0].reviewOn")).isEqualTo("2026-12-13")

        val closed = call("POST", "/api/coach/focus/$id/close", """{"outcome":"Beweeglijker"}""")
        assertThat(closed.status).describedAs(closed.contentAsString).isEqualTo(200)
        assertThat(JsonPath.read<String>(closed.contentAsString, "$.status")).isEqualTo("CLOSED")
        assertThat(JsonPath.read<String>(closed.contentAsString, "$.outcome")).isEqualTo("Beweeglijker")
        val again = call("POST", "/api/coach/focus/$id/close")
        assertThat(again.status).describedAs("a second close is harmless").isEqualTo(200)
        assertThat(JsonPath.read<String>(again.contentAsString, "$.outcome")).isEqualTo("Beweeglijker")
        val missing = call("POST", "/api/coach/focus/987654/close")
        assertThat(missing.status).isEqualTo(404)
        assertThat(code(missing)).isEqualTo("FOCUS_NOT_FOUND")
    }

    @Test
    fun `a focus whose review date has come reaches the model as due on the next message, and a close_focus card closes it on the tap`() {
        postgres.owner.update(
            "INSERT INTO coach_focus (user_id, topic, conclusion, status, review_on, created_at) VALUES (?, 'Stijve schouders', 'Mobiliteit', 'ACTIVE', '2026-11-29', '2026-11-15T10:00:00Z')",
            postgres.ownerId(),
        )
        val id = postgres.owner.queryForObject("SELECT id FROM coach_focus", Int::class.java)
        val model = scripted(ToolCall("a", "close_focus", """{"focusId":$id,"outcome":"Beweeglijker, de workout blijft"}"""))

        val turn = say("het gaat beter")

        val system = model.requests[0].system
        assertThat(system).contains("\"topic\":\"Stijve schouders\"").contains("\"due\":true")
        assertThat(JsonPath.read<String>(turn.contentAsString, "$.reply.actions[0].title")).isEqualTo("Focus afsluiten · Stijve schouders")
        assertThat(postgres.owner.queryForObject("SELECT status FROM coach_focus", String::class.java)).isEqualTo("ACTIVE")

        accept(cardIds(turn).single())

        assertThat(postgres.owner.queryForObject("SELECT status || '|' || outcome FROM coach_focus", String::class.java)).isEqualTo("CLOSED|Beweeglijker, de workout blijft")
    }
}
