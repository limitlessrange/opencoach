package dev.opencoach.app.week

import com.github.tomakehurst.wiremock.client.WireMock.aResponse
import com.github.tomakehurst.wiremock.client.WireMock.delete
import com.github.tomakehurst.wiremock.client.WireMock.deleteRequestedFor
import com.github.tomakehurst.wiremock.client.WireMock.equalTo
import com.github.tomakehurst.wiremock.client.WireMock.get
import com.github.tomakehurst.wiremock.client.WireMock.post
import com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor
import com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo
import com.github.tomakehurst.wiremock.client.WireMock.urlPathMatching
import com.jayway.jsonpath.JsonPath
import dev.opencoach.app.persistence.JdbcWeekPlanRepository
import dev.opencoach.app.persistence.JdbcWellnessRepository
import dev.opencoach.app.integrations.ics
import dev.opencoach.app.integrations.vevent
import dev.opencoach.app.outbound.OutsideCalls
import dev.opencoach.app.support.ALLOWED_ORIGIN
import dev.opencoach.app.support.OwnerScopeExtension
import dev.opencoach.app.support.PostgresTestContainer
import dev.opencoach.app.support.TestDatabase
import dev.opencoach.app.support.loopbackUrl
import dev.opencoach.app.support.loopbackWireMock
import dev.opencoach.app.support.rawJson
import dev.opencoach.app.support.testUser
import dev.opencoach.core.coach.FakeLanguageModel
import dev.opencoach.core.shared.LanguageModel
import dev.opencoach.core.shared.LanguageModels
import dev.opencoach.core.shared.ModelReply
import dev.opencoach.core.shared.ModelRequest
import dev.opencoach.core.shared.ModelStatus
import dev.opencoach.core.shared.ModelStop
import dev.opencoach.core.model.UserId
import dev.opencoach.core.model.WeightGoal
import dev.opencoach.core.plan.Intensity
import dev.opencoach.core.plan.PlanContent
import dev.opencoach.core.plan.PlanSource
import dev.opencoach.core.plan.PlanWorkout
import dev.opencoach.core.plan.PlannedKind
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
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneOffset
import java.util.concurrent.CountDownLatch
import java.util.concurrent.ExecutorService
import java.util.concurrent.TimeUnit

/** Sunday 2026-11-29 10:00 UTC: today is in ISO week 2026-W48; the planned week 2026-W49 starts on Monday 2026-11-30. */
private val NOW: Instant = Instant.parse("2026-11-29T10:00:00Z")
private const val MEALIE_TOKEN = "WEEK-MEALIE-TOKEN-5d2e"

/** The model of the test: whatever [model] is, for every user. Like the real one it refuses to answer inside a database transaction. */
class SwitchableModels : LanguageModels {
    @Volatile var model: LanguageModel = FakeLanguageModel(ModelStatus.NOT_CONFIGURED) { _, _ -> error("no model") }

    override fun forUser(userId: UserId): LanguageModel {
        val inner = model
        return object : LanguageModel by inner {
            override fun complete(request: ModelRequest): ModelReply {
                OutsideCalls.refuseInsideTransaction("the language model")
                return inner.complete(request)
            }
        }
    }
}

/**
 * ADR 0021 section 9: the week, profile and proposal endpoints end to end: REST -> core -> Postgres, the draft job on the
 * coach executor with a fake model, Mealie as WireMock.
 */
@SpringBootTest(
    properties = [
        "garmincoach.sync.zone=UTC",
        "garmincoach.sync.run-on-startup=false",
        "garmincoach.scheduling.enabled=false",
        "garmincoach.integrations.allow-insecure-feeds=true",
        "garmincoach.garmin.min-request-interval=0ms",
    ],
)
@AutoConfigureMockMvc(print = MockMvcPrint.NONE)
@ExtendWith(OwnerScopeExtension::class)
@Import(PostgresTestContainer::class, WeekEndToEndTest.TestConfig::class)
class WeekEndToEndTest {

    @TestConfiguration(proxyBeanMethods = false)
    class TestConfig {
        @Bean
        @Primary
        fun testApiKeySupplier(): ApiKeySupplier = ApiKeySupplier { "test-api-key" }

        @Bean
        @Primary
        fun fixedClock(): Clock = dev.opencoach.app.support.MutableClock(NOW) // stands on NOW; one test moves it and puts it back

        @Bean
        @Primary
        fun switchableModels() = SwitchableModels()
    }

    @Autowired lateinit var mvc: MockMvc
    @Autowired lateinit var clock: Clock
    @Autowired lateinit var postgres: TestDatabase
    @Autowired lateinit var models: SwitchableModels
    @Autowired lateinit var plans: JdbcWeekPlanRepository
    @Autowired lateinit var wellness: JdbcWellnessRepository
    @Autowired lateinit var sunday: dev.opencoach.app.scheduling.CoachScheduler
    @Autowired lateinit var calendarTimer: dev.opencoach.app.scheduling.IntegrationsScheduler
    @Autowired @Qualifier("coachExecutor") lateinit var coach: ExecutorService
    @Autowired @Qualifier("integrationsExecutor") lateinit var integrations: ExecutorService

    private val server by lazy { mealie }

    /** The context is cached: leave the owner's switches as the bootstrap made them (Weekplan on, help never answered). */
    @org.junit.jupiter.api.AfterEach
    fun restoreSwitches() {
        (clock as dev.opencoach.app.support.MutableClock).now = NOW
        postgres.owner.update("UPDATE user_functions SET week_on = true, planning_on = false, planning_chosen_at = NULL, planning_asked_on = NULL, planning_paused_at = NULL")
        postgres.owner.update("DELETE FROM activity WHERE activity_id BETWEEN 71000 AND 71099")
    }

    /** Twelve runs in the last five weeks: running is a usual sport, so the rules place sessions of their own. */
    private fun usualRunning() {
        for (n in 0 until 12) {
            val start = NOW.minusSeconds(86_400L * (2 + 3 * n) + 3 * 3600)
            postgres.owner.update(
                "INSERT INTO activity (user_id, activity_id, name, type_key, start_time, start_time_local, duration_seconds, summary_raw, summary_synced_at) " +
                    "VALUES (?, ?, 'run', 'running', ?::timestamptz, (?::timestamptz AT TIME ZONE 'UTC'), 2400, '{}', now())",
                testUser().value, 71_000L + n, start.toString(), start.toString(),
            )
        }
    }

    @BeforeEach
    fun clean() {
        server.resetAll()
        listOf(
            "coach_proposal", "planned_meal", "planned_workout", "week_message", "week_plan", "coach_profile", "morning_checkin", "weight_goal",
            "calendar_busy", "mealie_recipe", "mealie_connection", "calendar_feed", "integration_secret",
        ).forEach { postgres.owner.update("DELETE FROM $it") }
        postgres.owner.update("UPDATE user_functions SET planning_on = false, planning_chosen_at = NULL, planning_asked_on = NULL, planning_paused_at = NULL")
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

    private fun settle() {
        coach.submit {}.get(30, TimeUnit.SECONDS)
    }

    private fun week(week: String = "2026-W49"): String = call("GET", "/api/week?week=$week").also { assertThat(it.status).isEqualTo(200) }.contentAsString

    private fun problemCode(r: MockHttpServletResponse): String = JsonPath.read(r.contentAsString, "$.code")

    private fun enableCoach(language: String? = null) {
        val r = call("PUT", "/api/coach/profile", profileJson(enabled = true, language = language))
        assertThat(r.status).describedAs(r.contentAsString).isEqualTo(200)
    }

    private fun profileJson(
        enabled: Boolean = false,
        language: String? = "nl",
        weightGoalKg: String = "null",
        fixed: String = "[]",
        earliest: String = "06:30",
    ) = """
        {"enabled":$enabled,"intakeDone":true,"goalText":"10k lopen","weightGoalKg":$weightGoalKg,"weightGoalDate":null,"sessionsPerWeek":3,"fixedSessions":$fixed,
         "earliest":"$earliest","latestEnd":"21:30","bufferMinutes":30,"mealSlots":["DINNER"],"dislikes":"","notes":""${language?.let { ""","language":"$it"""" } ?: ""}}
    """.trimIndent()

    private fun planJson(vararg meals: String) = """
        {"focus":"Rustige week","workouts":[
          {"date":"2026-12-01","kind":"STRENGTH","title":"Kracht","intensity":"NORMAL","start":"07:00","minutes":45,"why":"Goed hersteld."},
          {"date":"2026-12-03","kind":"RUN","title":"Duurloop","intensity":"EASY","start":"18:00","minutes":40,"why":"Rustig."}],
         "restDays":["2026-12-04"],"meals":[${meals.joinToString(",")}]}
    """.trimIndent()

    private fun model(text: String) = FakeLanguageModel { _, _ -> ModelReply(text, emptyList(), ModelStop.END) }

    private fun linkMealie() {
        server.stubFor(get(urlPathEqualTo("/api/users/self")).willReturn(aResponse().withBody("{}")))
        server.stubFor(
            get(urlPathEqualTo("/api/recipes")).willReturn(
                aResponse().withBody("""{"page":1,"per_page":100,"total":2,"total_pages":1,"items":[{"id":"r1","slug":"soup","name":"Linzensoep","nutrition":{"calories":"320"}},{"id":"r2","slug":"curry","name":"Curry"}]}"""),
            ),
        )
        val r = call("PUT", "/api/integrations/mealie", """{"baseUrl":"${server.loopbackUrl}","token":"$MEALIE_TOKEN"}""")
        assertThat(r.status).describedAs(r.contentAsString).isEqualTo(200)
        integrations.submit {}.get(30, TimeUnit.SECONDS)
    }

    private val twoMeals = listOf(
        """{"date":"2026-12-01","slot":"DINNER","recipeId":"r1","servings":2}""",
        """{"date":"2026-12-02","slot":"DINNER","recipeId":"r2","servings":3}""",
    ).toTypedArray()

    /** Drafts and accepts a plan the way a user does; returns the plan id. */
    private fun draftAndAccept(model: LanguageModel = model(planJson(*twoMeals))): Long {
        models.model = model
        enableCoach()
        val id = JsonPath.read<Number>(call("POST", "/api/week/draft", """{"week":"2026-W49"}""").contentAsString, "$.planId").toLong()
        settle()
        assertThat(call("POST", "/api/week/plans/$id/accept").status).isEqualTo(200)
        return id
    }

    // ------------------------------------------------------------------------------------------------ GET /api/week

    @Test
    fun `a week without a plan has view NONE, seven days, the check-in, and the coach block`() {
        postgres.owner.update(
            "INSERT INTO morning_checkin (user_id, calendar_date, energy, created_at, updated_at) VALUES (?, '2026-11-29', 4, now(), now())", testUser().value,
        )

        val body = week("2026-W48")
        val json = JsonPath.parse(body)

        assertThat(json.read<Map<String, Any?>>("$")).containsOnlyKeys("week", "from", "to", "view", "accepted", "draft", "days", "proposals", "acceptedToday", "coach", "message")
        assertThat(json.read<Any?>("$.message")).describedAs("ADR 0051: nobody said yes").isNull()
        assertThat(json.read<String>("$.week")).isEqualTo("2026-W48")
        assertThat(json.read<String>("$.from")).isEqualTo("2026-11-23")
        assertThat(json.read<String>("$.to")).isEqualTo("2026-11-29")
        assertThat(json.read<String>("$.view")).isEqualTo("NONE")
        assertThat(json.read<Any?>("$.accepted")).isNull()
        assertThat(json.read<Any?>("$.draft")).isNull()
        assertThat(json.read<List<Any>>("$.days")).hasSize(7)
        assertThat(json.read<Map<String, Any?>>("$.days[6]")).containsOnlyKeys("date", "busy", "allDayBusy", "workouts", "meals", "checkinEnergy", "callLevel", "weighIn")
        assertThat(json.read<List<Any?>>("$.days[*].weighIn")).describedAs("ADR 0022 F25.2: no weigh plan, no line").containsOnlyNulls()
        assertThat(json.read<Int>("$.days[6].checkinEnergy")).isEqualTo(4)
        assertThat(json.read<Any?>("$.days[5].checkinEnergy")).isNull()
        assertThat(json.read<Map<String, Any?>>("$.coach")).containsOnlyKeys("available", "enabled", "providerName")
        assertThat(json.read<Boolean>("$.coach.enabled")).isFalse()
        assertThat(json.read<Boolean>("$.coach.available")).isFalse()
        // No week parameter: the current ISO week in the sync zone.
        assertThat(JsonPath.read<String>(call("GET", "/api/week").contentAsString, "$.week")).isEqualTo("2026-W48")
    }

    @Test
    fun `a bad week answers 400 INVALID_WEEK`() {
        for (bad in listOf("2026-49", "nonsense", "2026-W54", "2026-W00")) {
            val r = call("GET", "/api/week?week=$bad")
            assertThat(r.status).describedAs(bad).isEqualTo(400)
            assertThat(problemCode(r)).isEqualTo("INVALID_WEEK")
        }
    }

    // ------------------------------------------------------------------------------------------------ profile

    @Test
    fun `a user without a profile reads the defaults, and a profile round trips with its language`() {
        val defaults = JsonPath.parse(call("GET", "/api/coach/profile").contentAsString)
        assertThat(defaults.read<Map<String, Any?>>("$")).containsOnlyKeys(
            "enabled", "intakeDone", "goalText", "weightGoalKg", "weightGoalDate", "sessionsPerWeek", "fixedSessions", "earliest", "latestEnd",
            "bufferMinutes", "mealSlots", "dislikes", "notes", "language", "weightPaceKgPerWeek", "setupDismissedAt", "fixedMeals", "carbGuide", "weightDirection",
            "weighDays",
        )
        assertThat(defaults.read<List<Int>>("$.weighDays")).describedAs("ADR 0022 F25: no plan until the person picks days").isEmpty()
        assertThat(defaults.read<Any?>("$.weightDirection")).describedAs("ADR 0022 F23: a new person has not chosen lose, maintain or gain").isNull()
        assertThat(defaults.read<Double>("$.weightPaceKgPerWeek")).isEqualTo(0.0)
        assertThat(defaults.read<Boolean>("$.carbGuide")).describedAs("ADR 0022 F22: the guide is off until the person turns it on").isFalse()
        assertThat(defaults.read<Boolean>("$.enabled")).isFalse()
        assertThat(defaults.read<String>("$.earliest")).isEqualTo("06:30")
        assertThat(defaults.read<String>("$.latestEnd")).isEqualTo("21:30")
        assertThat(defaults.read<Int>("$.bufferMinutes")).isEqualTo(30)
        assertThat(defaults.read<List<String>>("$.mealSlots")).containsExactly("DINNER")
        assertThat(defaults.read<String>("$.language")).isEqualTo("nl")

        val fixed = """[{"weekday":"TUESDAY","start":"19:30","minutes":60,"kind":"BASKETBALL","intensity":"HARD","title":"Basketbal"}]"""
        val saved = call("PUT", "/api/coach/profile", profileJson(enabled = true, language = "en", weightGoalKg = "78.5", fixed = fixed, earliest = "07:00"))
        assertThat(saved.status).isEqualTo(200)
        val read = JsonPath.parse(call("GET", "/api/coach/profile").contentAsString)
        assertThat(read.read<Boolean>("$.enabled")).isTrue()
        assertThat(read.read<String>("$.language")).isEqualTo("en")
        assertThat(read.read<Double>("$.weightGoalKg")).isEqualTo(78.5)
        assertThat(read.read<String>("$.earliest")).isEqualTo("07:00")
        assertThat(read.read<String>("$.fixedSessions[0].weekday")).isEqualTo("TUESDAY")
        assertThat(read.read<String>("$.fixedSessions[0].start")).isEqualTo("19:30")
        assertThat(read.read<String>("$.fixedSessions[0].intensity")).isEqualTo("HARD")
        assertThat(read.read<Any?>("$.setupDismissedAt")).isNull()
        assertThat(JsonPath.read<Boolean>(call("GET", "/api/week?week=2026-W49").contentAsString, "$.coach.enabled")).isTrue()
    }

    @Test
    fun `a profile with a value out of range answers 400 INVALID_PROFILE and stores nothing`() {
        val bad = listOf(
            profileJson().replace("\"earliest\":\"06:30\"", "\"earliest\":\"23:00\""),
            profileJson().replace("\"earliest\":\"06:30\"", "\"earliest\":\"half past six\""),
            profileJson().replace("\"bufferMinutes\":30", "\"bufferMinutes\":-5"),
            profileJson().replace("\"mealSlots\":[\"DINNER\"]", "\"mealSlots\":[\"ELEVENSES\"]"),
            profileJson(fixed = """[{"weekday":"FUNDAY","start":"19:30","minutes":60,"kind":"RUN","intensity":"HARD","title":"x"}]"""),
            profileJson(fixed = """[{"weekday":"MONDAY","start":"19:30","minutes":5,"kind":"RUN","intensity":"HARD","title":"x"}]"""),
            profileJson(language = "fr"),
            """{"enabled":true}""",
        )
        for (body in bad) {
            val r = call("PUT", "/api/coach/profile", body)
            assertThat(r.status).describedAs(body).isEqualTo(400)
            assertThat(problemCode(r)).isEqualTo("INVALID_PROFILE")
        }
        assertThat(JsonPath.read<Boolean>(call("GET", "/api/coach/profile").contentAsString, "$.intakeDone")).isFalse()
        assertThat(call("PUT", "/api/coach/profile", "not json").status).isEqualTo(400)
    }

    // ------------------------------------------------------------------------------------------------ ADR 0022 F25: weigh days

    private fun withWeighDays(days: String) = profileJson().replace("\"enabled\"", "\"weighDays\":$days,\"enabled\"")

    @Test
    fun `the weigh days round trip sorted, a PUT without them keeps them, an empty list clears them`() {
        assertThat(call("PUT", "/api/coach/profile", withWeighDays("[5,1,3]")).status).isEqualTo(200)
        assertThat(JsonPath.read<List<Int>>(call("GET", "/api/coach/profile").contentAsString, "$.weighDays")).containsExactly(1, 3, 5)
        assertThat(call("PUT", "/api/coach/profile", profileJson()).status).describedAs("an older client sends no weighDays").isEqualTo(200)
        assertThat(JsonPath.read<List<Int>>(call("GET", "/api/coach/profile").contentAsString, "$.weighDays")).containsExactly(1, 3, 5)
        assertThat(call("PUT", "/api/coach/profile", withWeighDays("null")).status).describedAs("null keeps them too").isEqualTo(200)
        assertThat(JsonPath.read<List<Int>>(call("GET", "/api/coach/profile").contentAsString, "$.weighDays")).containsExactly(1, 3, 5)
        val cleared = call("PUT", "/api/coach/profile", withWeighDays("[]"))
        assertThat(JsonPath.read<List<Int>>(cleared.contentAsString, "$.weighDays")).isEmpty()
    }

    @Test
    fun `weigh days that are not distinct whole numbers 1-7 answer 400 INVALID_PROFILE with field weighDays and store nothing`() {
        assertThat(call("PUT", "/api/coach/profile", withWeighDays("[2]")).status).isEqualTo(200)
        // A8.4: a value that is not a list at all is the same INVALID_PROFILE weighDays, not a generic unreadable body.
        for (bad in listOf("[0]", "[8]", "[1,1]", "[\"MONDAY\"]", "[1.5]", "[null]", "[3,-1]", "\"MONDAY\"", "3", "{\"days\":[1]}", "true")) {
            val r = call("PUT", "/api/coach/profile", withWeighDays(bad))
            assertThat(r.status).describedAs(bad).isEqualTo(400)
            assertThat(problemCode(r)).isEqualTo("INVALID_PROFILE")
            assertThat(JsonPath.read<String>(r.contentAsString, "$.field")).describedAs(bad).isEqualTo("weighDays")
        }
        assertThat(JsonPath.read<List<Int>>(call("GET", "/api/coach/profile").contentAsString, "$.weighDays")).containsExactly(2)
    }

    @Test
    fun `each week day of the weigh plan is PLANNED or DONE by a weigh-in of that date, other days null, never a weight value`() {
        postgres.owner.update("DELETE FROM weight_entry")
        weighIn(84.3) // Saturday 28 November
        postgres.owner.update(
            "INSERT INTO weight_entry (user_id, timestamp_gmt, calendar_date, weight_kg, raw, synced_at) VALUES (?, '2026-11-27T07:00:00Z', '2026-11-27', 84.6, '{}', now())",
            postgres.ownerId(),
        ) // Friday, not planned
        assertThat(call("PUT", "/api/coach/profile", withWeighDays("[1,6,7]")).status).isEqualTo(200)

        val body = week("2026-W48") // 23-29 November, today Sunday 29
        val states = JsonPath.read<List<String?>>(body, "$.days[*].weighIn")

        assertThat(states).describedAs("Mon missed stays PLANNED, Fri weighed but unplanned is null, Sat DONE, Sun today PLANNED")
            .containsExactly("PLANNED", null, null, null, null, "DONE", "PLANNED")
        assertThat(body).doesNotContain("84.3").doesNotContain("84,3").doesNotContain("84.6").doesNotContain("weightKg")
        assertThat(JsonPath.read<List<String?>>(week("2026-W49"), "$.days[*].weighIn")).describedAs("next week: the same plan, nothing weighed yet")
            .containsExactly("PLANNED", null, null, null, null, "PLANNED", "PLANNED")
        postgres.owner.update("DELETE FROM weight_entry")
    }

    // ------------------------------------------------------------------------------------------------ ADR 0022 F22: carb guide, long sessions

    private fun session(kind: String, minutes: Int, weekday: String = "SUNDAY", start: String = "08:00") =
        """{"weekday":"$weekday","start":"$start","minutes":$minutes,"kind":"$kind","intensity":"NORMAL","title":"Lang"}"""

    @Test
    fun `the carb guide switch round trips, and a PUT without it keeps the stored switch`() {
        assertThat(call("PUT", "/api/coach/profile", profileJson().replace("\"enabled\"", "\"carbGuide\":true,\"enabled\"")).status).isEqualTo(200)
        assertThat(JsonPath.read<Boolean>(call("GET", "/api/coach/profile").contentAsString, "$.carbGuide")).isTrue()

        assertThat(call("PUT", "/api/coach/profile", profileJson()).status).describedAs("an older client sends no carbGuide").isEqualTo(200)
        assertThat(JsonPath.read<Boolean>(call("GET", "/api/coach/profile").contentAsString, "$.carbGuide")).isTrue()

        assertThat(call("PUT", "/api/coach/profile", profileJson().replace("\"enabled\"", "\"carbGuide\":false,\"enabled\"")).status).isEqualTo(200)
        assertThat(JsonPath.read<Boolean>(call("GET", "/api/coach/profile").contentAsString, "$.carbGuide")).isFalse()
    }

    @Test
    fun `a fixed run, ride, swim or walk may last 300 minutes, other kinds and anything over 300 are refused (ADR 0022 F22 amends 0021)`() {
        for (kind in listOf("RUN", "CYCLING", "SWIM", "WALK")) {
            val r = call("PUT", "/api/coach/profile", profileJson(fixed = "[${session(kind, 300)}]"))
            assertThat(r.status).describedAs("$kind 300: ${r.contentAsString}").isEqualTo(200)
            assertThat(JsonPath.read<Int>(call("GET", "/api/coach/profile").contentAsString, "$.fixedSessions[0].minutes")).isEqualTo(300)
        }
        for ((kind, minutes) in listOf("STRENGTH" to 300, "STRENGTH" to 121, "BASKETBALL" to 200, "YOGA" to 121, "RUN" to 301, "CYCLING" to 301, "WALK" to 9)) {
            val r = call("PUT", "/api/coach/profile", profileJson(fixed = "[${session(kind, minutes)}]"))
            assertThat(r.status).describedAs("$kind $minutes").isEqualTo(400)
            assertThat(problemCode(r)).isEqualTo("INVALID_PROFILE")
        }
        assertThat(call("PUT", "/api/coach/profile", profileJson(fixed = "[${session("STRENGTH", 120)}]")).status).describedAs("120 stays valid for every kind").isEqualTo(200)
    }

    private fun weighIn(kg: Double) = postgres.owner.update(
        "INSERT INTO weight_entry (user_id, timestamp_gmt, calendar_date, weight_kg, raw, synced_at) VALUES (?, '2026-11-28T07:00:00Z', '2026-11-28', ?, '{}', now())",
        postgres.ownerId(), kg,
    )

    private fun fuelProfile(carbGuide: Boolean) = profileJson(fixed = "[${session("CYCLING", 210)}]").replace("\"enabled\"", "\"carbGuide\":$carbGuide,\"enabled\"")

    @Test
    fun `a long fixed ride shows its fuelling on the week and on acceptedToday with the guide on, and null with it off`() {
        postgres.owner.update("DELETE FROM weight_entry")
        weighIn(70.0)
        assertThat(call("PUT", "/api/coach/profile", fuelProfile(true)).status).isEqualTo(200)

        val on = week("2026-W48") // today (Sunday 2026-11-29) is its last day
        val next = week("2026-W49")

        val expected = mapOf("beforeCarbsG" to 70, "duringMinGPerHour" to 60, "duringMaxGPerHour" to 90, "afterCarbsG" to 70, "afterProteinG" to 20)
        assertThat(JsonPath.read<Map<String, Any?>>(on, "$.days[6].workouts[0].fuel")).isEqualTo(expected)
        assertThat(JsonPath.read<Map<String, Any?>>(on, "$.acceptedToday[0].fuel")).isEqualTo(expected)
        assertThat(JsonPath.read<Map<String, Any?>>(next, "$.days[6].workouts[0].fuel")).isEqualTo(expected)

        assertThat(call("PUT", "/api/coach/profile", fuelProfile(false)).status).isEqualTo(200)
        assertThat(JsonPath.read<Any?>(week("2026-W49"), "$.days[6].workouts[0].fuel")).isNull()
        assertThat(JsonPath.read<Any?>(week("2026-W48"), "$.acceptedToday[0].fuel")).isNull()
    }

    @Test
    fun `the fuelling is not given for a short ride, nor without a weight`() {
        postgres.owner.update("DELETE FROM weight_entry")
        weighIn(70.0)
        val short = profileJson(fixed = "[${session("CYCLING", 89)}]").replace("\"enabled\"", "\"carbGuide\":true,\"enabled\"")
        assertThat(call("PUT", "/api/coach/profile", short).status).isEqualTo(200)
        assertThat(JsonPath.read<Any?>(week("2026-W49"), "$.days[6].workouts[0].fuel")).isNull()

        postgres.owner.update("DELETE FROM weight_entry")
        assertThat(call("PUT", "/api/coach/profile", fuelProfile(true)).status).isEqualTo(200)
        assertThat(JsonPath.read<Any?>(week("2026-W49"), "$.days[6].workouts[0].fuel")).isNull()
    }

    @Test
    fun `the profile's weight goal is the goal of the weight page when Garmin has none, and stays when Garmin also has one (ADR 0037 G1)`() {
        val none = JsonPath.read<Map<String, Any?>>(call("GET", "/api/weight").contentAsString, "$")
        assertThat(none["goalKg"]).isNull()
        assertThat(none).describedAs("ADR 0040 R1: explicit null without a Garmin goal").containsEntry("garminGoalKg", null)

        call("PUT", "/api/coach/profile", profileJson(weightGoalKg = "78.5"))
        val fromProfile = JsonPath.parse(call("GET", "/api/weight").contentAsString)
        assertThat(fromProfile.read<Double>("$.goalKg")).isEqualTo(78.5)
        assertThat(fromProfile.read<String>("$.goalSource")).isEqualTo("PROFILE")

        wellness.replaceWeightGoal(testUser(), WeightGoal(80_000.0, LocalDate.parse("2026-11-01"), LocalDate.parse("2027-02-01"), "WEIGHT_LOSS", rawJson("goal" to 80000)))
        val both = JsonPath.parse(call("GET", "/api/weight").contentAsString)
        assertThat(both.read<Double>("$.goalKg")).describedAs("the app's goal wins over Garmin's 80").isEqualTo(78.5)
        assertThat(both.read<String>("$.goalSource")).isEqualTo("PROFILE")
        assertThat(both.read<Double>("$.garminGoalKg")).describedAs("ADR 0040 R1: Garmin's goal travels next to the app's").isEqualTo(80.0)

        call("PUT", "/api/coach/profile", profileJson())
        val fromGarmin = JsonPath.parse(call("GET", "/api/weight").contentAsString)
        assertThat(fromGarmin.read<Double>("$.goalKg")).describedAs("without a profile goal Garmin's counts").isEqualTo(80.0)
        assertThat(fromGarmin.read<String>("$.goalSource")).isEqualTo("GARMIN")
        assertThat(fromGarmin.read<Double>("$.garminGoalKg")).isEqualTo(80.0)
    }

    // ------------------------------------------------------------------------------------------------ draft

    @Test
    fun `a draft answers 202 at once, is GENERATING while the model works, then a DRAFT of the model with its items`() {
        val release = CountDownLatch(1)
        val model = FakeLanguageModel { _, _ ->
            check(release.await(30, TimeUnit.SECONDS))
            ModelReply(planJson(*twoMeals), emptyList(), ModelStop.END)
        }
        models.model = model
        linkMealie()
        enableCoach(language = "en")

        val started = call("POST", "/api/week/draft", """{"week":"2026-W49","language":"en"}""")
        assertThat(started.status).isEqualTo(202)
        val planId = JsonPath.read<Number>(started.contentAsString, "$.planId").toLong()

        val generating = JsonPath.parse(week())
        assertThat(generating.read<String>("$.view")).isEqualTo("DRAFT")
        assertThat(generating.read<Int>("$.draft.id").toLong()).isEqualTo(planId)
        assertThat(generating.read<String>("$.draft.status")).isEqualTo("GENERATING")
        assertThat(generating.read<Any?>("$.draft.source")).isNull()

        release.countDown()
        settle()

        val done = JsonPath.parse(week())
        assertThat(done.read<Map<String, Any?>>("$.draft")).containsOnlyKeys("id", "status", "source", "fallbackReason", "focus", "createdAt", "mealieSync", "sunday")
        assertThat(done.read<Boolean>("$.draft.sunday")).describedAs("ADR 0051: the person's own draft").isFalse()
        assertThat(done.read<String>("$.draft.status")).isEqualTo("DRAFT")
        assertThat(done.read<String>("$.draft.source")).isEqualTo("MODEL")
        assertThat(done.read<Any?>("$.draft.fallbackReason")).isNull()
        assertThat(done.read<String>("$.draft.focus")).isEqualTo("Rustige week")
        assertThat(done.read<String>("$.draft.mealieSync")).isEqualTo("NONE")
        assertThat(done.read<List<Any>>("$.days")).hasSize(7)
        assertThat(done.read<Map<String, Any?>>("$.days[1].workouts[0]")).containsOnlyKeys(
            "id", "kind", "title", "intensity", "start", "minutes", "why", "status", "statusManual", "adjustedBy", "activityId", "fixed", "workoutId", "occurrenceId", "fuel", // ADR 0026 section 4, ADR 0025 A15 (occurrenceId; id stays a number, A17 a), ADR 0022 F22 (fuel, null unless a long session with the guide on)
        )
        assertThat(done.read<Any?>("$.days[1].workouts[0].workoutId")).describedAs("a plain workout follows no builder workout").isNull()
        assertThat(done.read<String>("$.days[1].workouts[0].kind")).isEqualTo("STRENGTH")
        assertThat(done.read<String>("$.days[1].workouts[0].start")).isEqualTo("07:00")
        assertThat(done.read<String>("$.days[1].workouts[0].why")).isEqualTo("Goed hersteld.")
        assertThat(done.read<Map<String, Any?>>("$.days[1].meals[0]")).containsOnlyKeys("id", "slot", "recipeId", "recipeName", "servings", "kcalPerServing", "mealieStatus")
        assertThat(done.read<String>("$.days[1].meals[0].recipeName")).isEqualTo("Linzensoep")
        assertThat(done.read<Double>("$.days[1].meals[0].kcalPerServing")).isEqualTo(320.0)
        assertThat(done.read<Any?>("$.days[2].meals[0].kcalPerServing")).isNull()
        assertThat(model.requests.single().system).contains("English")
        assertThat(JsonPath.read<String>(call("GET", "/api/coach/profile").contentAsString, "$.language")).isEqualTo("en")
    }

    @Test
    fun `a second draft for a week with a GENERATING or DRAFT plan answers 409 DRAFT_EXISTS, a past week 400 PAST_WEEK, a bad week 400`() {
        models.model = model(planJson())
        enableCoach()
        assertThat(call("POST", "/api/week/draft", """{"week":"2026-W49"}""").status).isEqualTo(202)
        settle()
        val again = call("POST", "/api/week/draft", """{"week":"2026-W49"}""")
        assertThat(again.status).isEqualTo(409)
        assertThat(problemCode(again)).isEqualTo("DRAFT_EXISTS")

        val past = call("POST", "/api/week/draft", """{"week":"2026-W47"}""")
        assertThat(past.status).isEqualTo(400)
        assertThat(problemCode(past)).isEqualTo("PAST_WEEK")

        for (body in listOf("""{"week":"2026-W99"}""", """{}""", """{"week":"2026-W50","language":"fr"}""")) {
            val r = call("POST", "/api/week/draft", body)
            assertThat(r.status).describedAs(body).isEqualTo(400)
            assertThat(problemCode(r)).isIn("INVALID_WEEK", "INVALID_LANGUAGE")
        }
    }

    @Test
    fun `without the opt-in the draft is a FALLBACK with reason OFF and the model is never called, why is null`() {
        val model = FakeLanguageModel { _, _ -> error("the model must not be called") }
        models.model = model
        call("PUT", "/api/coach/profile", profileJson(enabled = false, fixed = """[{"weekday":"TUESDAY","start":"19:30","minutes":60,"kind":"BASKETBALL","intensity":"NORMAL","title":"Basketbal"}]"""))

        call("POST", "/api/week/draft", """{"week":"2026-W49"}""")
        settle()

        val json = JsonPath.parse(week())
        assertThat(json.read<String>("$.draft.status")).isEqualTo("DRAFT")
        assertThat(json.read<String>("$.draft.source")).isEqualTo("FALLBACK")
        assertThat(json.read<String>("$.draft.fallbackReason")).isEqualTo("OFF")
        assertThat(json.read<String>("$.days[1].workouts[0].kind")).isEqualTo("BASKETBALL")
        assertThat(json.read<Boolean>("$.days[1].workouts[0].fixed")).isTrue()
        assertThat(json.read<String>("$.days[1].workouts[0].title")).isEqualTo("Basketbal")
        assertThat(json.read<Any?>("$.days[1].workouts[0].why")).isNull()
        assertThat(model.requests).isEmpty()
    }

    @Test
    fun `an opted-in user whose model fails gets a FALLBACK with reason FAILED, one without a model NOT_CONFIGURED`() {
        models.model = FakeLanguageModel { _, _ -> throw dev.opencoach.core.shared.ModelException.Unavailable("down") }
        enableCoach()
        call("POST", "/api/week/draft", """{"week":"2026-W49"}""")
        settle()
        assertThat(JsonPath.read<String>(week(), "$.draft.fallbackReason")).isEqualTo("FAILED")

        val id = JsonPath.read<Number>(week(), "$.draft.id").toLong()
        assertThat(call("POST", "/api/week/plans/$id/discard").status).isEqualTo(204)
        models.model = FakeLanguageModel(ModelStatus.NOT_CONFIGURED) { _, _ -> error("no model") }
        call("POST", "/api/week/draft", """{"week":"2026-W49"}""")
        settle()
        assertThat(JsonPath.read<String>(week(), "$.draft.fallbackReason")).isEqualTo("NOT_CONFIGURED")
    }

    // ------------------------------------------------------------------------------------------------ accept, discard, Mealie

    @Test
    fun `accepting a draft answers 200 with the week, writes the meals to Mealie, and the plan ends DONE`() {
        linkMealie()
        server.stubFor(post(urlPathEqualTo("/api/households/mealplans")).willReturn(aResponse().withBody("""{"id":"entry-1"}""")))
        val id = draftAndAccept()
        settle()

        val json = JsonPath.parse(week())
        assertThat(json.read<String>("$.view")).isEqualTo("ACCEPTED")
        assertThat(json.read<Int>("$.accepted.id").toLong()).isEqualTo(id)
        assertThat(json.read<String>("$.accepted.status")).isEqualTo("ACCEPTED")
        assertThat(json.read<Any?>("$.draft")).isNull()
        assertThat(json.read<String>("$.accepted.mealieSync")).isEqualTo("DONE")
        assertThat(json.read<List<String>>("$.days[*].meals[*].mealieStatus")).containsExactly("DONE", "DONE")
        server.verify(2, postRequestedFor(urlPathEqualTo("/api/households/mealplans")).withHeader("Authorization", equalTo("Bearer $MEALIE_TOKEN")))
        server.verify(postRequestedFor(urlPathEqualTo("/api/households/mealplans")).withRequestBody(com.github.tomakehurst.wiremock.client.WireMock.matchingJsonPath("$.recipeId", equalTo("r1"))))
    }

    @Test
    fun `a Mealie failure leaves the plan accepted with mealieSync FAILED, and the retry sends only what is missing`() {
        linkMealie()
        server.stubFor(post(urlPathEqualTo("/api/households/mealplans")).willReturn(aResponse().withBody("""{"id":"entry-ok"}""")))
        server.stubFor(
            post(urlPathEqualTo("/api/households/mealplans")).withRequestBody(com.github.tomakehurst.wiremock.client.WireMock.matchingJsonPath("$.recipeId", equalTo("r2")))
                .atPriority(1).willReturn(aResponse().withStatus(500)),
        )
        val id = draftAndAccept()
        settle()

        val failed = JsonPath.parse(week())
        assertThat(failed.read<String>("$.view")).isEqualTo("ACCEPTED")
        assertThat(failed.read<String>("$.accepted.mealieSync")).isEqualTo("FAILED")
        assertThat(failed.read<List<String>>("$.days[*].meals[*].mealieStatus")).containsExactly("DONE", "FAILED")

        server.resetRequests()
        server.stubFor(
            post(urlPathEqualTo("/api/households/mealplans")).withRequestBody(com.github.tomakehurst.wiremock.client.WireMock.matchingJsonPath("$.recipeId", equalTo("r2")))
                .atPriority(1).willReturn(aResponse().withBody("""{"id":"entry-2"}""")),
        )
        assertThat(call("POST", "/api/week/plans/$id/mealie-sync").status).isEqualTo(202)
        settle()

        server.verify(1, postRequestedFor(urlPathEqualTo("/api/households/mealplans")))
        server.verify(postRequestedFor(urlPathEqualTo("/api/households/mealplans")).withRequestBody(com.github.tomakehurst.wiremock.client.WireMock.matchingJsonPath("$.recipeId", equalTo("r2"))))
        val retried = JsonPath.parse(week())
        assertThat(retried.read<String>("$.accepted.mealieSync")).isEqualTo("DONE")
        assertThat(retried.read<List<String>>("$.days[*].meals[*].mealieStatus")).containsExactly("DONE", "DONE")
    }

    @Test
    fun `without a Mealie link the meals fail to send and the plan says so`() {
        draftAndAccept(model(planJson("""{"date":"2026-12-01","slot":"DINNER","recipeId":"r1","servings":2}""")))
        // No Mealie: the recipe list is empty, so the guardrail M1 dropped the meal and there is nothing to send.
        settle()
        assertThat(JsonPath.read<String>(week(), "$.accepted.mealieSync")).isEqualTo("NONE")
    }

    @Test
    fun `accepting a plan that is not a draft answers 409 NOT_A_DRAFT, an unknown plan 404`() {
        val id = draftAndAccept(model(planJson()))
        val again = call("POST", "/api/week/plans/$id/accept")
        assertThat(again.status).isEqualTo(409)
        assertThat(problemCode(again)).isEqualTo("NOT_A_DRAFT")
        val unknown = call("POST", "/api/week/plans/987654/accept")
        assertThat(unknown.status).isEqualTo(404)
        assertThat(problemCode(unknown)).isEqualTo("PLAN_NOT_FOUND")
        assertThat(call("POST", "/api/week/plans/987654/discard").status).isEqualTo(404)
    }

    @Test
    fun `discarding a draft answers 204 and the week has no plan again, discarding an accepted plan deletes its Mealie entries`() {
        models.model = model(planJson())
        enableCoach()
        call("POST", "/api/week/draft", """{"week":"2026-W49"}""")
        settle()
        val id = JsonPath.read<Number>(week(), "$.draft.id").toLong()
        assertThat(call("POST", "/api/week/plans/$id/discard").status).isEqualTo(204)
        assertThat(JsonPath.read<String>(week(), "$.view")).isEqualTo("NONE")

        linkMealie()
        server.stubFor(post(urlPathEqualTo("/api/households/mealplans")).willReturn(aResponse().withBody("""{"id":"entry-77"}""")))
        server.stubFor(delete(urlPathMatching("/api/households/mealplans/entry-77")).willReturn(aResponse().withBody("{}")))
        val accepted = draftAndAccept()
        settle()
        assertThat(call("POST", "/api/week/plans/$accepted/discard").status).isEqualTo(204)
        settle() // the Mealie deletes run on the coach executor, not in the request
        server.verify(deleteRequestedFor(urlPathEqualTo("/api/households/mealplans/entry-77")))
        assertThat(JsonPath.read<String>(week(), "$.view")).isEqualTo("NONE")
    }

    @Test
    fun `the Mealie retry needs an accepted plan, 409 NOT_ACCEPTED for a draft and 404 for an unknown plan`() {
        models.model = model(planJson())
        enableCoach()
        call("POST", "/api/week/draft", """{"week":"2026-W49"}""")
        settle()
        val id = JsonPath.read<Number>(week(), "$.draft.id").toLong()
        val r = call("POST", "/api/week/plans/$id/mealie-sync")
        assertThat(r.status).isEqualTo(409)
        assertThat(problemCode(r)).isEqualTo("NOT_ACCEPTED")
        assertThat(call("POST", "/api/week/plans/987654/mealie-sync").status).isEqualTo(404)
    }

    // ------------------------------------------------------------------------------------------------ workouts

    @Test
    fun `a manual status on an accepted workout answers 200 and sticks, a bad status 400, a draft workout 409, an unknown one 404`() {
        models.model = model(planJson())
        enableCoach()
        call("POST", "/api/week/draft", """{"week":"2026-W49"}""")
        settle()
        val draftWorkout = JsonPath.read<Number>(week(), "$.days[1].workouts[0].id").toLong()
        val onDraft = call("PATCH", "/api/week/workouts/$draftWorkout", """{"status":"DONE"}""")
        assertThat(onDraft.status).isEqualTo(409)
        assertThat(problemCode(onDraft)).isEqualTo("NOT_ACCEPTED")

        val planId = JsonPath.read<Number>(week(), "$.draft.id").toLong()
        call("POST", "/api/week/plans/$planId/accept")
        settle()

        val done = call("PATCH", "/api/week/workouts/$draftWorkout", """{"status":"DONE"}""")
        assertThat(done.status).isEqualTo(200)
        val json = JsonPath.parse(done.contentAsString)
        assertThat(json.read<String>("$.status")).isEqualTo("DONE")
        assertThat(json.read<Boolean>("$.statusManual")).isTrue()
        assertThat(JsonPath.read<String>(week(), "$.days[1].workouts[0].status")).isEqualTo("DONE")

        assertThat(call("PATCH", "/api/week/workouts/$draftWorkout", """{"status":"PLANNED"}""").status).isEqualTo(200)
        assertThat(JsonPath.read<Boolean>(week(), "$.days[1].workouts[0].statusManual")).isTrue()
        for (bad in listOf("""{"status":"MOVED"}""", """{"status":"NOPE"}""", """{}""")) {
            val r = call("PATCH", "/api/week/workouts/$draftWorkout", bad)
            assertThat(r.status).describedAs(bad).isEqualTo(400)
            assertThat(problemCode(r)).isEqualTo("INVALID_STATUS")
        }
        val unknown = call("PATCH", "/api/week/workouts/987654", """{"status":"DONE"}""")
        assertThat(unknown.status).isEqualTo(404)
        assertThat(problemCode(unknown)).isEqualTo("PLANNED_WORKOUT_NOT_FOUND")
    }

    // ------------------------------------------------------------------------------------------------ proposals

    /** An accepted plan for this week (2026-W48) with a NORMAL workout this evening: a check-in energy of 2 (call NORMAL) trips only T3. */
    private fun acceptedWithWorkoutToday(): Long {
        val user = testUser()
        val monday = LocalDate.parse("2026-11-23")
        val id = checkNotNull(plans.createGenerating(user, monday, NOW))
        val workout = PlanWorkout(
            date = LocalDate.parse("2026-11-29"), kind = PlannedKind.RUN, title = "Tempo", intensity = Intensity.NORMAL, start = LocalTime.of(18, 0), minutes = 45, why = "Fit.",
        )
        plans.complete(user, id, PlanContent(PlanSource.MODEL, null, "f", listOf(workout), emptyList()), NOW)
        plans.accept(user, id, NOW)
        return id
    }

    @Test
    fun `a low check-in energy opens a proposal on the coach executor, it shows with the workout, accepting changes the plan and 409 once closed`() {
        acceptedWithWorkoutToday()

        assertThat(call("PUT", "/api/checkin/today", """{"energy":2}""").status).isEqualTo(200)
        settle()

        val shown = JsonPath.parse(week("2026-W48"))
        assertThat(shown.read<List<Any>>("$.proposals")).hasSize(1)
        assertThat(shown.read<Map<String, Any?>>("$.proposals[0]")).containsOnlyKeys("id", "workoutId", "trigger", "status", "source", "change", "why", "createdAt", "workout")
        assertThat(shown.read<String>("$.proposals[0].trigger")).isEqualTo("T3")
        assertThat(shown.read<String>("$.proposals[0].status")).isEqualTo("OPEN")
        assertThat(shown.read<String>("$.proposals[0].source")).isEqualTo("FALLBACK")
        assertThat(shown.read<Map<String, Any?>>("$.proposals[0].change")).containsOnlyKeys("intensity", "kind", "start", "minutes", "rest", "date")
        assertThat(shown.read<String>("$.proposals[0].change.intensity")).isEqualTo("EASY")
        assertThat(shown.read<Boolean>("$.proposals[0].change.rest")).isFalse()
        assertThat(shown.read<String>("$.proposals[0].workout.intensity")).isEqualTo("NORMAL")
        assertThat(shown.read<String>("$.proposals[0].workout.start")).isEqualTo("18:00")
        assertThat(shown.read<Map<String, Any?>>("$.proposals[0].workout")).containsOnlyKeys("date", "start", "kind", "title", "intensity", "minutes")
        // R6: the accepted plan's workouts of today.
        assertThat(shown.read<List<Any>>("$.acceptedToday")).hasSize(1)

        val proposalId = shown.read<Number>("$.proposals[0].id").toLong()
        val accepted = call("POST", "/api/coach/proposals/$proposalId/accept")
        assertThat(accepted.status).isEqualTo(200)
        val after = JsonPath.parse(accepted.contentAsString)
        assertThat(after.read<String>("$.week")).isEqualTo("2026-W48")
        assertThat(after.read<List<Any>>("$.proposals")).isEmpty()
        assertThat(after.read<String>("$.days[6].workouts[0].intensity")).isEqualTo("EASY")

        val closed = call("POST", "/api/coach/proposals/$proposalId/accept")
        assertThat(closed.status).isEqualTo(409)
        assertThat(problemCode(closed)).isEqualTo("PROPOSAL_CLOSED")
        assertThat(call("POST", "/api/coach/proposals/987654/accept").status).isEqualTo(404)
    }

    @Test
    fun `keeping the plan dismisses the proposal with 204 and it is not made again`() {
        acceptedWithWorkoutToday()
        call("PUT", "/api/checkin/today", """{"energy":2}""")
        settle()
        val id = JsonPath.read<Number>(week("2026-W48"), "$.proposals[0].id").toLong()

        assertThat(call("POST", "/api/coach/proposals/$id/dismiss").status).isEqualTo(204)
        assertThat(call("POST", "/api/coach/proposals/$id/dismiss").status).describedAs("closed already: nothing to do").isEqualTo(204)
        call("PUT", "/api/checkin/today", """{"energy":2}""")
        settle()

        assertThat(JsonPath.read<List<Any>>(week("2026-W48"), "$.proposals")).isEmpty()
        val unknown = call("POST", "/api/coach/proposals/987654/dismiss")
        assertThat(unknown.status).isEqualTo(404)
        assertThat(problemCode(unknown)).isEqualTo("PROPOSAL_NOT_FOUND")
    }

    @Test
    fun `a check-in that is not low opens no proposal, and a better one expires an open proposal`() {
        acceptedWithWorkoutToday()
        call("PUT", "/api/checkin/today", """{"energy":4}""")
        settle()
        assertThat(JsonPath.read<List<Any>>(week("2026-W48"), "$.proposals")).isEmpty()

        call("PUT", "/api/checkin/today", """{"energy":2}""")
        settle()
        assertThat(JsonPath.read<List<Any>>(week("2026-W48"), "$.proposals")).hasSize(1)

        call("PUT", "/api/checkin/today", """{"energy":5}""")
        settle()
        assertThat(JsonPath.read<List<Any>>(week("2026-W48"), "$.proposals")).describedAs("T3 no longer holds: EXPIRED").isEmpty()
        assertThat(postgres.owner.queryForList("SELECT status FROM coach_proposal", String::class.java)).containsExactly("EXPIRED")
    }

    // ------------------------------------------------------------------------------------------------ timers and hooks

    /** ADR 0051: the answer to "Hulp bij plannen" of the test user, stored directly with its time (the fixed clock stands on the tick). */
    private fun helpAnsweredAt(at: Instant, planningOn: Boolean = true, weekOn: Boolean = true) {
        postgres.owner.update(
            "INSERT INTO user_functions (user_id, week_on, food_on, weight_on, defaults_from, fixed_at, updated_at, planning_on, planning_chosen_at) " +
                "VALUES (?, ?, true, true, 'EXISTING', now(), now(), ?, ?::timestamptz) " +
                "ON CONFLICT (user_id) DO UPDATE SET week_on = EXCLUDED.week_on, planning_on = EXCLUDED.planning_on, planning_chosen_at = EXCLUDED.planning_chosen_at",
            testUser().value, weekOn, planningOn, at.toString(),
        )
    }

    @Test
    fun `the Sunday timer drafts next week for a user who said yes, with the model, and nothing for who never answered even with the coach on`() {
        models.model = model(planJson())
        sunday.runSundayDraft()
        settle()
        assertThat(JsonPath.read<String>(week(), "$.view")).describedAs("not opted in").isEqualTo("NONE")

        enableCoach()
        sunday.runSundayDraft()
        settle()
        assertThat(JsonPath.read<String>(week(), "$.view")).describedAs("the coach is on, but nobody said yes").isEqualTo("NONE")
        helpAnsweredAt(NOW.plusSeconds(180), weekOn = true)
        sunday.runSundayDraft()
        settle()
        assertThat(JsonPath.read<String>(week(), "$.view")).describedAs("yes after the tick of this run").isEqualTo("NONE")

        helpAnsweredAt(NOW.minusSeconds(3600))
        sunday.runSundayDraft()
        settle()
        val json = JsonPath.parse(week())
        assertThat(json.read<String>("$.draft.status")).isEqualTo("DRAFT")
        assertThat(json.read<String>("$.draft.source")).isEqualTo("MODEL")
        assertThat(json.read<List<Any>>("$.days[*].workouts[*]")).hasSize(2)

        sunday.runSundayDraft()
        settle()
        assertThat(postgres.owner.queryForObject("SELECT count(*) FROM week_plan WHERE user_id = ?", Long::class.java, testUser().value)).describedAs("a draft exists: skipped").isEqualTo(1L)
    }

    @Test
    fun `the tick is taken when the cron fires, not when this person's turn comes, so a yes one minute after the tick gets no plan, a yes one minute before it does`() {
        models.model = model(planJson())
        enableCoach()
        val moving = clock as dev.opencoach.app.support.MutableClock
        val hold = CountDownLatch(1)
        coach.submit { hold.await(30, TimeUnit.SECONDS) } // the queue is busy: the person's turn comes later than the tick

        sunday.runSundayDraft() // the tick, NOW = 18:00 in the story
        helpAnsweredAt(NOW.plusSeconds(60)) // yes at 18:01
        moving.now = NOW.plusSeconds(180) // the turn comes at 18:03
        hold.countDown()
        settle()
        assertThat(JsonPath.read<String>(week(), "$.view")).describedAs("answered after the tick").isEqualTo("NONE")

        moving.now = NOW
        val again = CountDownLatch(1)
        coach.submit { again.await(30, TimeUnit.SECONDS) }
        sunday.runSundayDraft()
        helpAnsweredAt(NOW.minusSeconds(60)) // control: yes at 17:59
        moving.now = NOW.plusSeconds(180)
        again.countDown()
        settle()
        assertThat(JsonPath.read<String>(week(), "$.draft.status")).describedAs("control: answered before the tick").isEqualTo("DRAFT")
    }

    @Test
    fun `with the coach off a yes gets a plan from the rules without any model call, a yes with weekplan off or a no gets nothing`() {
        val recording = FakeLanguageModel { _, _ -> ModelReply(planJson(), emptyList(), ModelStop.END) }
        models.model = recording
        usualRunning() // with fixed sessions only there would be nothing to propose (ADR 0051 H19)
        call("PUT", "/api/coach/profile", profileJson(enabled = false, fixed = "[${session("STRENGTH", 45, weekday = "TUESDAY")}]")).also { assertThat(it.status).isEqualTo(200) }

        helpAnsweredAt(NOW.minusSeconds(3600), planningOn = true, weekOn = false)
        sunday.runSundayDraft()
        settle()
        helpAnsweredAt(NOW.minusSeconds(3600), planningOn = false)
        sunday.runSundayDraft()
        settle()
        assertThat(postgres.owner.queryForObject("SELECT count(*) FROM week_plan WHERE user_id = ?", Long::class.java, testUser().value)).describedAs("Weekplan off, then no").isZero()

        helpAnsweredAt(NOW.minusSeconds(3600))
        sunday.runSundayDraft()
        settle()

        val json = JsonPath.parse(week())
        assertThat(json.read<String>("$.draft.status")).isEqualTo("DRAFT")
        assertThat(json.read<String>("$.draft.source")).isEqualTo("FALLBACK")
        assertThat(json.read<String>("$.draft.fallbackReason")).isEqualTo("OFF")
        assertThat(json.read<List<Any>>("$.days[*].workouts[*]")).isNotEmpty()
        assertThat(recording.requests).isEmpty()
    }

    @Test
    fun `without a coach, a fixed session or a usual sport no plan is made at all`() {
        models.model = model(planJson())
        helpAnsweredAt(NOW.minusSeconds(3600))
        // No coach, no fixed sessions, no history: there is nothing to plan with (ADR 0051 H17.6).
        sunday.runSundayDraft()
        settle()

        assertThat(JsonPath.read<String>(week(), "$.view")).isEqualTo("NONE")
        assertThat(JsonPath.read<String>(week(), "$.message.kind")).isEqualTo("EMPTY")
        assertThat(postgres.owner.queryForObject("SELECT count(*) FROM week_plan", Long::class.java)).isZero()
        assertThat(postgres.owner.queryForObject("SELECT count(*) FROM planned_workout", Long::class.java)).isZero()
    }

    @Test
    fun `the person's accept and the job's withdrawal of one DRAFT at the same moment, exactly one wins and the plan ends as that winner says`() {
        models.model = model(planJson())
        enableCoach()
        val person = testUser() // read here: the scope of the test belongs to this thread
        var acceptWins = 0
        var discardWins = 0
        repeat(12) {
            listOf("coach_proposal", "planned_meal", "planned_workout", "week_plan").forEach { postgres.owner.update("DELETE FROM $it") }
            val id = JsonPath.read<Number>(call("POST", "/api/week/draft", """{"week":"2026-W49"}""").contentAsString, "$.planId").toLong()
            settle()
            val start = CountDownLatch(1)
            val pool = java.util.concurrent.Executors.newFixedThreadPool(2)
            try {
                val accept = pool.submit<Int> {
                    start.await()
                    dev.opencoach.app.scope.UserScope.run(person.value) { call("POST", "/api/week/plans/$id/accept").status }
                }
                val discard = pool.submit<Boolean> {
                    start.await()
                    dev.opencoach.app.scope.UserScope.run(person.value) { plans.discardDraft(person, id, NOW) }
                }
                start.countDown()
                val acceptStatus = accept.get(30, TimeUnit.SECONDS)
                val discarded = discard.get(30, TimeUnit.SECONDS)
                val status = postgres.owner.queryForObject("SELECT status FROM week_plan WHERE id = ?", String::class.java, id)
                if (discarded) {
                    assertThat(acceptStatus).describedAs("the withdrawal won").isEqualTo(409)
                    assertThat(status).isEqualTo("DISCARDED")
                    discardWins++
                } else {
                    assertThat(acceptStatus).describedAs("the tap won").isEqualTo(200)
                    assertThat(status).isEqualTo("ACCEPTED")
                    acceptWins++
                }
            } finally {
                pool.shutdownNow()
            }
        }
        assertThat(acceptWins + discardWins).isEqualTo(12)
    }

    private fun stubWorkIcs(vararg lines: String) = server.stubFor(
        get(urlPathEqualTo("/calendar/work.ics")).willReturn(aResponse().withBody(ics(*lines))),
    )

    private fun addWorkFeed() {
        val added = call("POST", "/api/integrations/calendar/feeds", """{"label":"Werk","url":"${server.loopbackUrl}/calendar/work.ics"}""")
        assertThat(added.status).isEqualTo(201)
        integrations.submit {}.get(30, TimeUnit.SECONDS)
        settle()
    }

    private val overlapsWorkout = vevent("e1", "DTSTART:20261129T170000Z", "DTEND:20261129T190000Z", "SUMMARY:Secret title")

    @Test
    fun `the fetch after adding a feed tells the coach, an appointment over today's workout opens a T2 proposal to move it`() {
        acceptedWithWorkoutToday()
        stubWorkIcs(overlapsWorkout)

        addWorkFeed()

        val json = JsonPath.parse(week("2026-W48"))
        assertThat(json.read<String>("$.proposals[0].trigger")).isEqualTo("T2")
        assertThat(json.read<String>("$.proposals[0].change.start")).isEqualTo("19:30")
        assertThat(json.read<Boolean>("$.proposals[0].change.rest")).isFalse()
        assertThat(json.read<List<Map<String, String?>>>("$.days[6].busy")).containsExactly(mapOf("start" to "17:00", "end" to "19:00", "sport" to null))
        assertThat(json.read<String>("$.proposals[0].workout.start")).isEqualTo("18:00")
        assertThat(call("POST", "/api/coach/proposals/${json.read<Number>("$.proposals[0].id")}/accept").status).isEqualTo(200)
        val moved = JsonPath.parse(week("2026-W48"))
        assertThat(moved.read<String>("$.days[6].workouts[0].start")).isEqualTo("19:30")
        assertThat(moved.read<String>("$.days[6].workouts[0].status")).isEqualTo("MOVED")
    }

    @Test
    fun `busy times pushed by a device show in the week view like ICS ones`() {
        acceptedWithWorkoutToday()

        val put = call(
            "PUT", "/api/integrations/calendar/devices/0b5e8f0e-1111-4222-8333-444455556666",
            """{"label":"iPhone","from":"2026-11-29","to":"2026-12-06","intervals":[{"start":"2026-11-29T17:00:00Z","end":"2026-11-29T19:00:00Z"},{"date":"2026-11-30"}]}""",
        )
        assertThat(put.status).describedAs(put.contentAsString).isEqualTo(200)

        val json = JsonPath.parse(week("2026-W48"))
        assertThat(json.read<List<Map<String, String?>>>("$.days[6].busy")).containsExactly(mapOf("start" to "17:00", "end" to "19:00", "sport" to null))
        assertThat(json.read<Boolean>("$.days[6].allDayBusy")).isFalse()
        assertThat(JsonPath.read<Boolean>(week("2026-W49"), "$.days[0].allDayBusy")).isTrue()
    }

    @Test
    fun `a busy span pushed with a sport carries it in the week view and a plain one shows null`() {
        acceptedWithWorkoutToday()

        val put = call(
            "PUT", "/api/integrations/calendar/devices/0b5e8f0e-1111-4222-8333-444455556666",
            """{"label":"iPhone","from":"2026-11-29","to":"2026-12-06","intervals":[{"start":"2026-11-29T19:00:00Z","end":"2026-11-29T20:00:00Z","sport":"YOGA"},{"start":"2026-11-29T08:00:00Z","end":"2026-11-29T09:00:00Z"}]}""",
        )
        assertThat(put.status).describedAs(put.contentAsString).isEqualTo(200)

        val busy = JsonPath.parse(week("2026-W48")).read<List<Map<String, String?>>>("$.days[6].busy")
        assertThat(busy).containsExactlyInAnyOrder(
            mapOf("start" to "19:00", "end" to "20:00", "sport" to "YOGA"),
            mapOf("start" to "08:00", "end" to "09:00", "sport" to null),
        )
    }

    @Test
    fun `a calendar refresh by the timer tells the coach too`() {
        acceptedWithWorkoutToday()
        stubWorkIcs() // an empty calendar first
        addWorkFeed()
        assertThat(JsonPath.read<List<Any>>(week("2026-W48"), "$.proposals")).isEmpty()

        stubWorkIcs(overlapsWorkout)
        calendarTimer.refreshCalendars()
        integrations.submit {}.get(30, TimeUnit.SECONDS)
        settle()

        assertThat(JsonPath.read<String>(week("2026-W48"), "$.proposals[0].trigger")).isEqualTo("T2")
    }

    @Test
    fun `plans left GENERATING by a previous process become FAILED at startup, others are left alone`() {
        val user = testUser()
        val stuck = checkNotNull(plans.createGenerating(user, LocalDate.parse("2026-12-07"), NOW.minusSeconds(30)))
        val done = checkNotNull(plans.createGenerating(user, LocalDate.parse("2026-12-14"), NOW))
        plans.complete(user, done, PlanContent(PlanSource.MODEL, null, "f", emptyList(), emptyList()), NOW)

        sunday.failStaleAtStartup()
        settle()

        assertThat(plans.plan(user, stuck)?.status).isEqualTo(dev.opencoach.core.plan.PlanStatus.FAILED)
        assertThat(plans.plan(user, done)?.status).isEqualTo(dev.opencoach.core.plan.PlanStatus.DRAFT)
    }

    // ------------------------------------------------------------------------------------------------ ADR 0021 R44 move

    private fun runIdOfThursday(): Long = JsonPath.read<Number>(week(), "$.days[3].workouts[0].id").toLong()

    @Test
    fun `move then accept puts the session on the new day as MOVED`() {
        draftAndAccept()
        val run = runIdOfThursday()

        val moved = call("POST", "/api/week/workouts/$run/move", """{"date":"2026-12-05"}""")
        assertThat(moved.status).describedAs(moved.contentAsString).isEqualTo(200)
        val json = JsonPath.parse(moved.contentAsString)
        assertThat(json.read<List<Any>>("$.proposals")).hasSize(1)
        assertThat(json.read<String>("$.proposals[0].trigger")).isEqualTo("USER")
        assertThat(json.read<String>("$.proposals[0].status")).isEqualTo("OPEN")
        assertThat(json.read<String>("$.proposals[0].source")).isEqualTo("FALLBACK")
        assertThat(json.read<String>("$.proposals[0].why")).isEmpty()
        assertThat(json.read<String>("$.proposals[0].change.date")).isEqualTo("2026-12-05")
        assertThat(json.read<Any?>("$.proposals[0].change.intensity")).isNull()
        assertThat(json.read<String>("$.proposals[0].workout.date")).isEqualTo("2026-12-03")
        // Nothing is applied before the card is accepted.
        assertThat(json.read<Number>("$.days[3].workouts[0].id").toLong()).isEqualTo(run)
        assertThat(json.read<String>("$.days[3].workouts[0].status")).isEqualTo("PLANNED")

        val proposalId = json.read<Number>("$.proposals[0].id").toLong()
        val accepted = call("POST", "/api/coach/proposals/$proposalId/accept")
        assertThat(accepted.status).describedAs(accepted.contentAsString).isEqualTo(200)
        val after = JsonPath.parse(accepted.contentAsString)
        assertThat(after.read<List<Any>>("$.days[3].workouts")).isEmpty()
        assertThat(after.read<Number>("$.days[5].workouts[0].id").toLong()).isEqualTo(run)
        assertThat(after.read<String>("$.days[5].workouts[0].status")).isEqualTo("MOVED")
        assertThat(after.read<String>("$.days[5].workouts[0].start")).isEqualTo("18:00")
        assertThat(after.read<List<Any>>("$.proposals")).isEmpty()
    }

    @Test
    fun `a move answers 400 for a missing or malformed date, 404 for an unknown item, 409 NOT_ACCEPTED, 409 PROPOSAL_OPEN and 422 MOVE_NOT_VALID`() {
        models.model = model(planJson())
        enableCoach()
        call("POST", "/api/week/draft", """{"week":"2026-W49"}""")
        settle()
        val draftRun = JsonPath.read<Number>(week(), "$.days[3].workouts[0].id").toLong()
        val onDraft = call("POST", "/api/week/workouts/$draftRun/move", """{"date":"2026-12-05"}""")
        assertThat(onDraft.status).isEqualTo(409)
        assertThat(problemCode(onDraft)).isEqualTo("NOT_ACCEPTED")
        val planId = JsonPath.read<Number>(week(), "$.draft.id").toLong()
        call("POST", "/api/week/plans/$planId/accept")
        settle()
        val run = runIdOfThursday()

        for (bad in listOf("""{}""", """{"date":"vrijdag"}""", """{"date":null}""")) {
            assertThat(call("POST", "/api/week/workouts/$run/move", bad).status).describedAs(bad).isEqualTo(400)
        }
        val unknown = call("POST", "/api/week/workouts/987654/move", """{"date":"2026-12-05"}""")
        assertThat(unknown.status).isEqualTo(404)
        assertThat(problemCode(unknown)).isEqualTo("PLANNED_WORKOUT_NOT_FOUND")
        val occurrence = call("POST", "/api/week/workouts/-5/move", """{"date":"2026-12-05"}""")
        assertThat(occurrence.status).isEqualTo(409)
        assertThat(problemCode(occurrence)).isEqualTo("NOT_ACCEPTED")

        for (invalid in listOf("2026-12-07", "2026-11-29", "2026-12-03")) { // next week, before the plan week, the item's own day
            val r = call("POST", "/api/week/workouts/$run/move", """{"date":"$invalid"}""")
            assertThat(r.status).describedAs(invalid).isEqualTo(422)
            assertThat(problemCode(r)).isEqualTo("MOVE_NOT_VALID")
        }
        assertThat(JsonPath.read<List<Any>>(week(), "$.proposals")).isEmpty()

        assertThat(call("POST", "/api/week/workouts/$run/move", """{"date":"2026-12-05"}""").status).isEqualTo(200)
        val second = call("POST", "/api/week/workouts/$run/move", """{"date":"2026-12-02"}""")
        assertThat(second.status).isEqualTo(409)
        assertThat(problemCode(second)).isEqualTo("PROPOSAL_OPEN")
    }

    @Test
    fun `the move route is behind the Origin filter`() {
        draftAndAccept()
        val run = runIdOfThursday()
        val r = mvc.perform(
            MockMvcRequestBuilders.post("/api/week/workouts/$run/move").contentType(MediaType.APPLICATION_JSON).content("""{"date":"2026-12-05"}"""),
        ).andReturn().response
        assertThat(r.status).isEqualTo(403)
        assertThat(problemCode(r)).isEqualTo("ORIGIN_NOT_ALLOWED")
        assertThat(JsonPath.read<List<Any>>(week(), "$.proposals")).isEmpty()
    }

    companion object {
        private val mealie by lazy { loopbackWireMock() }
    }
}
