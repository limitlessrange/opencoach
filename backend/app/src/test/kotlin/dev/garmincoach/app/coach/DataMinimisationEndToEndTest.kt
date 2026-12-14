package dev.garmincoach.app.coach

import com.github.tomakehurst.wiremock.WireMockServer
import com.github.tomakehurst.wiremock.client.WireMock.aResponse
import com.github.tomakehurst.wiremock.client.WireMock.get
import com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo
import com.github.tomakehurst.wiremock.client.WireMock.urlPathMatching
import com.jayway.jsonpath.JsonPath
import dev.garmincoach.app.integrations.ics
import dev.garmincoach.app.integrations.vevent
import dev.garmincoach.app.persistence.JdbcActivityRepository
import dev.garmincoach.app.persistence.JdbcWeekPlanRepository
import dev.garmincoach.app.support.ALLOWED_ORIGIN
import dev.garmincoach.app.support.OwnerScopeExtension
import dev.garmincoach.app.support.PostgresTestContainer
import dev.garmincoach.app.support.TestDatabase
import dev.garmincoach.app.support.activitySummary
import dev.garmincoach.app.support.loopbackUrl
import dev.garmincoach.app.support.loopbackWireMock
import dev.garmincoach.app.support.rawJson
import dev.garmincoach.app.support.testUser
import dev.garmincoach.core.coach.port.LanguageModel
import dev.garmincoach.core.coach.port.LanguageModels
import dev.garmincoach.core.coach.port.ModelMessage
import dev.garmincoach.core.coach.port.ModelPurpose
import dev.garmincoach.core.coach.port.ModelReply
import dev.garmincoach.core.coach.port.ModelRequest
import dev.garmincoach.core.coach.port.ModelStatus
import dev.garmincoach.core.coach.port.ModelStop
import dev.garmincoach.core.coach.port.ToolCall
import dev.garmincoach.core.model.UserId
import dev.garmincoach.core.planner.AdjustService
import dev.garmincoach.core.planner.Intensity
import dev.garmincoach.core.planner.PlanContent
import dev.garmincoach.core.planner.PlanSource
import dev.garmincoach.core.planner.PlanWorkout
import dev.garmincoach.core.planner.PlannerPrompts
import dev.garmincoach.core.planner.PlannedKind
import dev.garmincoach.garmin.ApiKeySupplier
import org.assertj.core.api.Assertions.assertThat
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
import tools.jackson.databind.json.JsonMapper
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneOffset
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.ExecutorService
import java.util.concurrent.TimeUnit

/** Sunday 2026-11-29 10:00 UTC. */
private val NOW: Instant = Instant.parse("2026-11-29T10:00:00Z")

private const val ICS_TOKEN = "ICS-URL-SECRET-8a2f61"
private const val MEALIE_TOKEN = "MEALIE-TOKEN-SECRET-d41b07"
/** A username may hold only a-z, 0-9, dot, underscore and hyphen (V12), so there is no stored e-mail address: the nearest thing is a mail-like name. */
private const val USERNAME = "minimiser.jan.example.test"
private const val EVENT_TITLE = "Divorce lawyer Mr Marlowe"
private const val EVENT_PLACE = "Secret Clinic Roermond room 7"
private const val EVENT_NOTE = "Bring the medical letters"
private const val ATTENDEE = "secret.attendee@example.test"
private const val GARMIN_SENTINEL = "RAW-GARMIN-SENTINEL-77c3"
private const val ACTIVITY_NAME = "Sentinel Sunday Long Run"
private const val OTHER_USER_GOAL = "OTHER-USER-SECRET-GOAL-5e1"
private const val OTHER_USER_CHAT = "other-user-chat-sentinel-9b4"
private const val FOOD_SENTINEL = "Secret Midnight Stroopwafel"
private const val OTHER_USER_FOOD = "Other user secret pizza"

/** The grams of alcohol of the stored beer of 2026-11-28; a number no other value of the scenario has. */
private const val ALCOHOL_SENTINEL = "23.7"

/** ADR 0041 V11: the stored micronutrients of that beer (vitamin B6 mg, calcium mg); numbers no other value of the scenario has. They never reach a model. */
private const val MICRO_SENTINEL_B6 = "37.4"
private const val MICRO_SENTINEL_CALCIUM = "4321.7"
private const val FEEL_NOTE = "feel-note-sentinel my knee and my boss 6d1"

private val server: WireMockServer by lazy { loopbackWireMock() }

/**
 * Records every request, and answers by purpose. Each request is kept twice: serialized as JSON (the shape a provider
 * receives) and as plain text (system, messages, tool calls and results, tools with their schemas), because inside the
 * JSON the quotes of the context are escaped and a key such as `"typeKey"` would hide from a plain search.
 */
class RecordingModels(private val mapper: JsonMapper) : LanguageModels {
    val requests = CopyOnWriteArrayList<Pair<ModelPurpose, String>>()

    /** The plain-text form of each request, in the same order as [requests]. */
    val plain = CopyOnWriteArrayList<String>()

    private fun plain(request: ModelRequest): String = buildString {
        appendLine(request.system)
        request.messages.forEach { m ->
            when (m) {
                is ModelMessage.User -> appendLine(m.text)
                is ModelMessage.Assistant -> { appendLine(m.text.orEmpty()); m.toolCalls.forEach { appendLine("${it.name} ${it.argumentsJson}") } }
                is ModelMessage.ToolResult -> appendLine("${m.name} ${m.json}")
            }
        }
        request.tools.forEach { appendLine("${it.name} ${it.description} ${it.parametersSchema}") }
        appendLine(request.responseSchema.orEmpty())
    }

    private val model = object : LanguageModel {
        override val status = ModelStatus.AVAILABLE

        override fun complete(request: ModelRequest): ModelReply {
            requests += request.purpose to mapper.writeValueAsString(request)
            plain += plain(request)
            return when (request.purpose) {
                ModelPurpose.DRAFT_WEEK, ModelPurpose.REPAIR_WEEK -> text(
                    """{"focus":"Rustige week","workouts":[
                      {"date":"2026-12-01","kind":"STRENGTH","title":"Kracht","intensity":"NORMAL","start":"07:00","minutes":45,"why":"Goed hersteld."},
                      {"date":"2026-12-03","kind":"RUN","title":"Duurloop","intensity":"EASY","start":"18:00","minutes":40,"why":"Rustig."}],
                     "restDays":[],"meals":[{"date":"2026-12-01","slot":"DINNER","recipeId":"r1","servings":2}]}""",
                )
                ModelPurpose.ADJUST -> text("""{"intensity":null,"kind":null,"start":"20:00","minutes":null,"rest":false,"why":"Verschoven naar een vrij moment."}""")
                ModelPurpose.ESTIMATE_FOOD -> text("""{"items":[{"name":"Brood","amount":70,"unit":"g","kcal":170,"protein":7,"carbs":30,"fat":2}]}""")
                ModelPurpose.DAILY_NOTE -> text("Een rustige dag, let op je herstel.")
                ModelPurpose.CHAT ->
                    if (request.messages.last() is ModelMessage.ToolResult) text("Dinsdag heb je een afspraak, daar plan ik omheen.")
                    else ModelReply(null, listOf(ToolCall("t1", "get_day", """{"date":"2026-12-01"}"""), ToolCall("t2", "get_week", "{}"), ToolCall("t3", "get_activities", """{"from":"2026-11-20","to":"2026-11-29"}"""), ToolCall("t4", "get_food_day", """{"date":"2026-11-28"}""")), ModelStop.TOOL_CALLS)
            }
        }

        private fun text(json: String) = ModelReply(json, emptyList(), ModelStop.END)
    }

    override fun forUser(userId: UserId): LanguageModel = model
}

/**
 * ADR 0021 section 0, section 12, R24.6: what leaves the server for the model provider. The app-level test: an owner with
 * a calendar feed (events with a SUMMARY, LOCATION, DESCRIPTION and ATTENDEE), a Mealie token, a username that looks like
 * an e-mail address, a Garmin activity with its raw JSON, and another user with data of their own. A recording
 * [LanguageModels] bean captures every serialized [ModelRequest] of a draft, an adjust and a chat turn (with its tool results);
 * none of those values, and no Garmin raw JSON key, appears in any of them. What the model MAY see does appear, so the
 * test cannot pass on empty requests.
 */
@SpringBootTest(
    properties = [
        "garmincoach.sync.zone=UTC",
        "garmincoach.sync.run-on-startup=false",
        "garmincoach.scheduling.enabled=false",
        "garmincoach.integrations.allow-insecure-feeds=true",
        "garmincoach.coach.provider=none",
    ],
)
@AutoConfigureMockMvc(print = MockMvcPrint.NONE)
@ExtendWith(OwnerScopeExtension::class)
@Import(PostgresTestContainer::class, DataMinimisationEndToEndTest.TestConfig::class)
class DataMinimisationEndToEndTest {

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
        fun recordingModels(mapper: JsonMapper) = RecordingModels(mapper)
    }

    @Autowired lateinit var mvc: MockMvc
    @Autowired lateinit var postgres: TestDatabase
    @Autowired lateinit var models: RecordingModels
    @Autowired lateinit var activities: JdbcActivityRepository
    @Autowired lateinit var plans: JdbcWeekPlanRepository
    @Autowired lateinit var adjust: AdjustService
    @Autowired @Qualifier("coachExecutor") lateinit var coach: ExecutorService
    @Autowired @Qualifier("integrationsExecutor") lateinit var integrations: ExecutorService

    private fun call(method: String, path: String, body: String? = null): MockHttpServletResponse {
        val request = MockMvcRequestBuilders.request(HttpMethod.valueOf(method), path)
        if (method != "GET") {
            request.header("Origin", ALLOWED_ORIGIN).contentType(MediaType.APPLICATION_JSON)
            if (body != null) request.content(body)
        }
        return mvc.perform(request).andReturn().response
    }

    private fun settle() {
        coach.submit {}.get(30, TimeUnit.SECONDS)
    }

    /** ADR 0043 C3: what is kept of a model call is counts, a model id, a purpose and a time. The text of a prompt or a reply has no column. */
    @Test
    fun `the usage of a model call has exactly the eight columns of ADR 0043 and no column for text`() {
        val columns = postgres.owner.queryForList(
            "SELECT column_name || ' ' || data_type FROM information_schema.columns WHERE table_schema = 'public' AND table_name = 'coach_model_usage' ORDER BY column_name",
            String::class.java,
        )

        assertThat(columns).containsExactlyInAnyOrder(
            "user_id bigint", "id bigint", "recorded_at timestamp with time zone", "purpose text", "model text",
            "input_tokens bigint", "output_tokens bigint", "cached_tokens bigint",
        )
        // `purpose` and `model` are the only text columns and are bounded by CHECKs: an enum of six names and at most 200 characters.
        val checks = postgres.owner.queryForList(
            "SELECT conname FROM pg_constraint WHERE conrelid = 'coach_model_usage'::regclass AND contype = 'c'", String::class.java,
        )
        assertThat(checks).contains("coach_model_usage_purpose_check", "coach_model_usage_model_length")
    }

    @Test
    fun `no calendar title, location, token, link, username, Garmin raw field or other user's data reaches the model in a draft, an adjust or a chat turn`() {
        val owner = testUser()
        // ---- the owner: a username that looks like an e-mail address, a Garmin activity with raw JSON
        postgres.owner.update("UPDATE app_user SET username = ? WHERE id = ?", USERNAME, owner.value)
        activities.upsertSummaries(
            owner,
            listOf(
                activitySummary(9001, Instant.parse("2026-11-27T08:00:00Z"), ACTIVITY_NAME)
                    .copy(raw = rawJson("activityId" to 9001, "typeKey" to "running", "trainingLoad" to 90, "garminOnlyField" to GARMIN_SENTINEL)),
            ),
        )
        // ---- how the owner felt about that run (ADR 0021 R42): the label may go to the model, the note never
        postgres.owner.update(
            "INSERT INTO activity_feel (user_id, activity_id, feel, note, updated_at) VALUES (?, 9001, 'HARD', ?, now())", owner.value, FEEL_NOTE,
        )
        // ---- what the owner ate today: ADR 0022 section 5 lets the model see the numbers, never the names
        postgres.owner.update(
            "INSERT INTO food_entry (user_id, calendar_date, slot, source, name, amount, unit, kcal, protein_g, created_at, updated_at) VALUES (?, '2026-11-29', 'LUNCH', 'QUICK', ?, 1, 'serving', 640, 30, now(), now())",
            owner.value, FOOD_SENTINEL,
        )
        // ---- a beer of the day before, with its alcohol (ADR 0022 F27.7): the chat reads that day with get_food_day, the draft and the note
        //      read the context; none of them may carry the grams of alcohol
        postgres.owner.update(
            // ADR 0042: the beer also carries a stored NOVA group (3, estimated); the words below must stay out of every model request
            "INSERT INTO food_entry (user_id, calendar_date, slot, source, name, amount, unit, kcal, protein_g, carbs_g, fat_g, alcohol_g, micros, nova_group, nova_source, created_at, updated_at) " +
                "VALUES (?, '2026-11-28', 'DINNER', 'ESTIMATE', 'Pils', 500, 'ml', 215, 2.5, 18, 0, ?, CAST(? AS jsonb), 3, 'ESTIMATE', now(), now())",
            owner.value, ALCOHOL_SENTINEL.toBigDecimal(), """{"vitaminB6":$MICRO_SENTINEL_B6,"calcium":$MICRO_SENTINEL_CALCIUM}""",
        )
        // ---- a week of Garmin calories, so today has a target (the coach context reaches S2 through TargetService)
        (1L..7L).forEach { back ->
            postgres.owner.update(
                "INSERT INTO daily_summary (user_id, calendar_date, total_kcal, raw, synced_at) VALUES (?, ?::date, 2600, '{}', now())",
                owner.value, LocalDate.parse("2026-11-29").minusDays(back).toString(),
            )
        }
        val shownTarget = JsonPath.read<Int>(call("GET", "/api/food").contentAsString, "$.target.kcal")
        assertThat(shownTarget).describedAs("GET /api/food shows a target for today").isPositive()
        // ---- another user with data of their own
        val other = checkNotNull(
            postgres.owner.queryForObject(
                "INSERT INTO app_user (username, password_hash, role, created_at) VALUES ('other-person', '!', 'USER', now()) RETURNING id", Long::class.java,
            ),
        )
        postgres.owner.update(
            "INSERT INTO coach_profile (user_id, enabled, goal_text, updated_at) VALUES (?, true, ?, now())", other, OTHER_USER_GOAL,
        )
        postgres.owner.update(
            "INSERT INTO coach_message (user_id, role, text, created_at) VALUES (?, 'USER', ?, now())", other, OTHER_USER_CHAT,
        )
        postgres.owner.update(
            "INSERT INTO food_entry (user_id, calendar_date, slot, source, name, amount, unit, kcal, created_at, updated_at) VALUES (?, '2026-11-29', 'DINNER', 'QUICK', ?, 1, 'serving', 99999, now(), now())",
            other, OTHER_USER_FOOD,
        )
        // ---- Mealie with a token, and a calendar feed whose events carry everything private
        server.stubFor(get(urlPathEqualTo("/api/users/self")).willReturn(aResponse().withBody("{}")))
        server.stubFor(
            get(urlPathEqualTo("/api/recipes")).willReturn(aResponse().withBody("""{"total_pages":1,"items":[{"id":"r1","slug":"soup","name":"Linzensoep","tags":[{"name":"vegan"}]}]}""")),
        )
        assertThat(call("PUT", "/api/integrations/mealie", """{"baseUrl":"${server.loopbackUrl}","token":"$MEALIE_TOKEN"}""").status).isEqualTo(200)
        server.stubFor(
            get(urlPathMatching("/calendar/.*")).willReturn(
                aResponse().withBody(
                    ics(
                        vevent(
                            "tuesday", "DTSTART:20261201T090000Z", "DTEND:20261201T100000Z", "SUMMARY:$EVENT_TITLE", "LOCATION:$EVENT_PLACE",
                            "DESCRIPTION:$EVENT_NOTE", "ATTENDEE;CN=Someone:mailto:$ATTENDEE", "ORGANIZER:mailto:$ATTENDEE",
                        ),
                        vevent("monday", "DTSTART:20261130T180000Z", "DTEND:20261130T190000Z", "SUMMARY:$EVENT_TITLE", "LOCATION:$EVENT_PLACE"),
                    ),
                ),
            ),
        )
        val feed = call("POST", "/api/integrations/calendar/feeds", """{"label":"Werk","url":"${server.loopbackUrl}/calendar/work-$ICS_TOKEN.ics"}""")
        assertThat(feed.status).describedAs(feed.contentAsString).isEqualTo(201)
        integrations.submit {}.get(30, TimeUnit.SECONDS)
        settle()
        assertThat(JsonPath.read<String>(call("GET", "/api/integrations").contentAsString, "$.calendar.feeds[0].status")).isEqualTo("OK")
        val optIn = call(
            "PUT", "/api/coach/profile",
            """{"enabled":true,"intakeDone":true,"goalText":"Een 10 km lopen","weightGoalKg":null,"weightGoalDate":null,"sessionsPerWeek":3,"fixedSessions":[],"earliest":"06:30","latestEnd":"21:30","bufferMinutes":30,"mealSlots":["DINNER"],"dislikes":"","notes":"","language":"nl"}""",
        )
        assertThat(optIn.status).isEqualTo(200)

        // ---- a draft
        assertThat(call("POST", "/api/week/draft", """{"week":"2026-W49"}""").status).isEqualTo(202)
        settle()
        val week = JsonPath.parse(call("GET", "/api/week?week=2026-W49").contentAsString)
        assertThat(week.read<String>("$.draft.source")).isEqualTo("MODEL")
        assertThat(call("POST", "/api/week/plans/${week.read<Number>("$.draft.id")}/discard").status).isEqualTo(204)

        // ---- an adjust: tomorrow's accepted workout overlaps the calendar (T2), so the model is asked for a change
        val monday = LocalDate.parse("2026-11-30")
        val planId = checkNotNull(plans.createGenerating(owner, monday, NOW.minusSeconds(60)))
        plans.complete(
            owner, planId,
            PlanContent(
                PlanSource.MODEL, null, "f",
                listOf(PlanWorkout(date = monday, kind = PlannedKind.RUN, title = "Duurloop", intensity = Intensity.NORMAL, start = LocalTime.of(18, 30), minutes = 45, why = "x")), emptyList(),
            ),
            NOW.minusSeconds(60),
        )
        plans.accept(owner, planId, NOW.minusSeconds(60))
        assertThat(adjust.evaluate(owner)).isEqualTo(1)

        // ---- a chat turn that reads a day with a calendar event through the tools
        val chat = call("POST", "/api/coach/messages", """{"text":"Wat staat er dinsdag in mijn agenda?"}""")
        assertThat(chat.status).describedAs(chat.contentAsString).isEqualTo(200)

        // ---- the daily note (ADR 0027): the same context as the chat, written on the coach executor
        assertThat(JsonPath.read<String>(call("GET", "/api/coach/note").contentAsString, "$.status")).isEqualTo("WRITING")
        coach.submit {}.get(60, TimeUnit.SECONDS)
        assertThat(JsonPath.read<String>(call("GET", "/api/coach/note").contentAsString, "$.status")).isEqualTo("READY")

        // ---- an estimate (ADR 0022 section 0): the owner has recipes, a profile, a calendar and food entries; none of it may go along
        val estimate = call("POST", "/api/food/estimate", """{"text":"twee boterhammen met pindakaas","language":"nl"}""")
        assertThat(estimate.status).describedAs(estimate.contentAsString).isEqualTo(200)
        assertThat(JsonPath.read<List<String>>(estimate.contentAsString, "$.items[*].name")).containsExactly("Brood")

        // ---- the recorded requests
        val purposes = models.requests.map { it.first }.toSet()
        assertThat(purposes).contains(ModelPurpose.DRAFT_WEEK, ModelPurpose.ADJUST, ModelPurpose.CHAT, ModelPurpose.ESTIMATE_FOOD, ModelPurpose.DAILY_NOTE)
        val all = models.requests.map { it.second }
        assertThat(models.plain).hasSameSizeAs(all)
        val forbidden = listOf(
            ICS_TOKEN, "calendar/work", EVENT_TITLE, "Marlowe", EVENT_PLACE, "Roermond", EVENT_NOTE, ATTENDEE, "mailto", MEALIE_TOKEN,
            server.loopbackUrl, "127.0.0.1", USERNAME, "example.test", "minimiser", GARMIN_SENTINEL, ACTIVITY_NAME,
            "\"typeKey\"", "\"trainingLoad\"", "\"activityId\"", "summary_raw", "first_synced_at", "firstSyncedAt", "garminOnlyField", OTHER_USER_GOAL, OTHER_USER_CHAT, "other-person",
            ALCOHOL_SENTINEL, "alcohol_g", "alcohol_per_100",
            "\"nova_group\"", "\"nova_source\"", "\"novaSource\"", "\"upfKcal\"", "\"knownKcal\"", "\"knownPercent\"", "\"nova\":{\"group\"", "\"nova\": {\"group\"", "\"nova\":3", "\"nova\": 3", // ADR 0042 N10: a stored NOVA group is in no coach request (the bare word "nova" is in the estimate prompt, so only the keys are listed)
            MICRO_SENTINEL_B6, MICRO_SENTINEL_CALCIUM, // ADR 0041 V11: a stored micronutrient value is in no coach request (the word "micros" is in the estimate prompt, so only the values are listed)
            FOOD_SENTINEL, "Stroopwafel", OTHER_USER_FOOD, "Other user secret", FEEL_NOTE, "feel-note-sentinel", "my boss",
            // ADR 0037 §3 C6: body water stays out of every model request
            "waterPct", "bodyWater",
        )
        for ((i, request) in all.withIndex()) {
            for (value in forbidden) {
                assertThat(request).describedAs("request #$i (${models.requests[i].first}), as JSON, must not contain '$value'").doesNotContain(value)
                assertThat(models.plain[i]).describedAs("request #$i (${models.requests[i].first}), as text, must not contain '$value'").doesNotContain(value)
            }
        }
        // Not vacuous: the chat DID read the day of the beer (its name, kcal and macros reach the model, the alcohol does not, see the list above).
        assertThat(models.plain.any { it.contains("get_food_day") && it.contains("\"name\":\"Pils\"") && it.contains("\"kcal\":215") }).isTrue()
        // What the model may see does appear: busy time without a title, the recipe name, the profile text, our own history keys.
        val draft = models.plain[models.requests.indexOfFirst { it.first == ModelPurpose.DRAFT_WEEK }]
        assertThat(draft).contains("Linzensoep", "Een 10 km lopen", "09:00", "10:00", "\"load\"", "\"type\":\"running\"", "\"busy\"")
        // The nutrition numbers are there (the owner's 640 kcal and 30 g protein of today, not the other user's), without a name.
        assertThat(draft).contains("\"nutrition\"", "\"todayIntakeKcal\":640", "\"todayProteinG\":30")
        // The coach context's target is the one the API shows (the one S2 function behind every entry point).
        assertThat(draft).contains("\"targetKcal\":$shownTarget")
        // The estimate carries ONLY the prompt and the description: no context, profile, recipes, calendar, history or nutrition numbers.
        val estimateRequest = models.plain.single { it.contains("twee boterhammen met pindakaas") }
        assertThat(models.requests.count { it.first == ModelPurpose.ESTIMATE_FOOD }).isEqualTo(1)
        assertThat(models.plain[models.requests.indexOfFirst { it.first == ModelPurpose.ESTIMATE_FOOD }]).isEqualTo(estimateRequest)
        assertThat(estimateRequest).doesNotContain(
            "Linzensoep", "Een 10 km lopen", "\"nutrition\"", "todayIntakeKcal", "\"busy\"", "\"profile\"", "\"calendar\"", "\"recipes\"", "\"load\"",
            "$shownTarget", "640", "09:00", "The context follows as JSON",
        )
        assertThat(estimateRequest.lines().filter { it.isNotBlank() }).hasSize(3) // the system prompt, the description, the response schema
        val lastChat = models.plain[models.requests.indexOfLast { it.first == ModelPurpose.CHAT }]
        assertThat(lastChat).contains("get_day", "\"allDayBusy\":false", "\"start\":\"09:00\"")
        // ADR 0021 R42, ADR 0025 A22: a stored feel note never reaches the model in a draft, an adjust, a chat turn or a daily note
        // (the forbidden list above), while the label does: in the context of each, and in the get_activities tool result.
        for (purpose in listOf(ModelPurpose.DRAFT_WEEK, ModelPurpose.ADJUST, ModelPurpose.DAILY_NOTE)) {
            val request = models.plain[models.requests.indexOfFirst { it.first == purpose }]
            assertThat(request).describedAs("$purpose carries the feel label").contains("\"feel\":\"HARD\"").contains(PlannerPrompts.FEEL_RULE)
        }
        assertThat(lastChat).describedAs("CHAT: the context and the get_activities result").contains("\"feel\":\"HARD\"").contains(PlannerPrompts.FEEL_RULE)
        assertThat(lastChat.lines().single { it.startsWith("get_activities {\"from\":\"2026-11-20\",\"to\":\"2026-11-29\",\"activities\"") }).describedAs("the get_activities tool result row").contains("\"feel\":\"HARD\"")
    }
}
