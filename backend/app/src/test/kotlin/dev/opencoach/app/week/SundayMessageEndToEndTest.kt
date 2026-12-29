package dev.opencoach.app.week

import com.github.tomakehurst.wiremock.client.WireMock.aResponse
import com.github.tomakehurst.wiremock.client.WireMock.delete
import com.github.tomakehurst.wiremock.client.WireMock.deleteRequestedFor
import com.github.tomakehurst.wiremock.client.WireMock.equalTo
import com.github.tomakehurst.wiremock.client.WireMock.get
import com.github.tomakehurst.wiremock.client.WireMock.matchingJsonPath
import com.github.tomakehurst.wiremock.client.WireMock.post
import com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor
import com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo
import com.github.tomakehurst.wiremock.client.WireMock.urlPathMatching
import com.jayway.jsonpath.JsonPath
import dev.opencoach.app.auth.AuthProperties
import dev.opencoach.app.coach.CoachWork
import dev.opencoach.app.scheduling.CoachScheduler
import dev.opencoach.app.scheduling.SyncUsers
import dev.opencoach.app.support.ALLOWED_ORIGIN
import dev.opencoach.app.support.MutableClock
import dev.opencoach.app.support.NoOwnerScope
import dev.opencoach.app.support.OwnerScopeExtension
import dev.opencoach.app.support.PostgresTestContainer
import dev.opencoach.app.support.TestDatabase
import dev.opencoach.app.support.loopbackUrl
import dev.opencoach.app.support.loopbackWireMock
import dev.opencoach.core.coach.FakeLanguageModel
import dev.opencoach.core.model.UserId
import dev.opencoach.core.planner.SundayDraftJob
import dev.opencoach.core.planner.port.CoachStatus
import dev.opencoach.core.planner.port.CoachStatusQueries
import dev.opencoach.core.planner.port.WeekPlanRepository
import dev.opencoach.core.profile.port.CoachProfileRepository
import dev.opencoach.core.shared.ModelReply
import dev.opencoach.core.shared.ModelStatus
import dev.opencoach.core.shared.ModelStop
import dev.opencoach.garmin.ApiKeySupplier
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterEach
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
import org.springframework.core.env.Environment
import org.springframework.http.HttpMethod
import org.springframework.http.MediaType
import org.springframework.jdbc.datasource.DataSourceTransactionManager
import org.springframework.mock.web.MockHttpServletResponse
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.scheduling.support.CronExpression
import org.springframework.test.json.JsonComparator
import org.springframework.test.json.JsonCompareMode
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders
import org.springframework.transaction.support.TransactionTemplate
import java.nio.file.Files
import java.nio.file.Path
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.concurrent.Callable
import java.util.concurrent.CountDownLatch
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/** Sunday 2027-01-10, 18:00:04 in Amsterdam: the tick. The planned week is 2027-W02, from Monday 11 January. */
private val TICK: Instant = Instant.parse("2027-01-10T17:00:04Z")

/** The coach is done five minutes later; the message is from this moment. */
private val READY: Instant = Instant.parse("2027-01-10T17:05:11Z")
private val EVENING: Instant = Instant.parse("2027-01-10T19:30:00Z")
private val MONDAY_TICK: Instant = Instant.parse("2027-01-11T06:00:00Z")

/**
 * ADR 0051 step 2 (issue #333) end to end: the Sunday and Monday runs, the message in `GET /api/week`, the three answers of the person and what Mealie gets,
 * REST -> core -> Postgres with a fake model and Mealie as WireMock. Its answers are the contract fixtures of section 10 in `docs/adr/0051-fixtures/`
 * (`GARMINCOACH_WRITE_FIXTURES=1` writes them, compared STRICT otherwise; synthetic data only). The zone is Amsterdam, so a local day is not a UTC day.
 * The rules themselves are in `WeekMessageServiceTest` and `SundayDraftJobTest`, the undo against other writes in `WeekMessageTablesTest`.
 */
@SpringBootTest(
    properties = [
        "garmincoach.sync.zone=Europe/Amsterdam",
        "garmincoach.sync.run-on-startup=false",
        "garmincoach.scheduling.enabled=false",
        "garmincoach.integrations.allow-insecure-feeds=true",
        "garmincoach.garmin.min-request-interval=0ms",
    ],
)
@AutoConfigureMockMvc(print = MockMvcPrint.NONE)
@ExtendWith(OwnerScopeExtension::class)
@NoOwnerScope
@Import(PostgresTestContainer::class, SundayMessageEndToEndTest.TestConfig::class)
class SundayMessageEndToEndTest {

    @TestConfiguration(proxyBeanMethods = false)
    class TestConfig {
        @Bean
        @Primary
        fun testApiKeySupplier(): ApiKeySupplier = ApiKeySupplier { "test-api-key" }

        @Bean
        @Primary
        fun movingClock(): Clock = MutableClock(TICK)

        @Bean
        @Primary
        fun switchableModels() = SwitchableModels()

        /** The connection of the person, for the `coach` block of the week. */
        @Bean
        @Primary
        fun geminiStatus(profiles: CoachProfileRepository, models: SwitchableModels): CoachStatusQueries = object : CoachStatusQueries {
            override fun status(userId: UserId): CoachStatus {
                val enabled = profiles.find(userId)?.enabled ?: false
                return if (models.model.status == ModelStatus.AVAILABLE) CoachStatus("gemini", "Gemini", true, enabled) else CoachStatus("none", null, false, enabled)
            }
        }
    }

    @Autowired lateinit var mvc: MockMvc
    @Autowired lateinit var clock: Clock
    @Autowired lateinit var postgres: TestDatabase
    @Autowired lateinit var models: SwitchableModels
    @Autowired lateinit var scheduler: CoachScheduler
    @Autowired lateinit var job: SundayDraftJob
    @Autowired lateinit var plans: WeekPlanRepository
    @Autowired lateinit var work: CoachWork
    @Autowired lateinit var environment: Environment
    @Autowired @Qualifier("coachExecutor") lateinit var coach: ExecutorService
    @Autowired @Qualifier("integrationsExecutor") lateinit var integrations: ExecutorService

    private val server by lazy { mealie }
    private val owner: Long get() = postgres.ownerId()
    private var sequences: Map<String, Long> = emptyMap()

    private fun at(now: Instant) {
        (clock as MutableClock).now = now
    }

    @BeforeEach
    fun clean() {
        server.resetAll()
        wipe()
        at(TICK)
        models.model = FakeLanguageModel(ModelStatus.NOT_CONFIGURED) { _, _ -> error("no model") }
        // The ids in the fixtures: the same in every run, whatever ran before.
        sequences = FIRST_IDS.keys.associateWith { nextId(it) }
        for ((table, first) in FIRST_IDS) startIdsAt(table, first)
    }

    /** The context and its database are shared: the switches as the bootstrap made them, and no id that another class still has to come to. */
    @AfterEach
    fun restore() {
        wipe()
        for ((table, before) in sequences) startIdsAt(table, maxOf(before, nextId(table)))
    }

    private fun wipe() {
        listOf(
            "coach_proposal", "planned_meal", "planned_workout", "week_message", "week_plan", "plan_override", "coach_daily_note", "coach_profile", "body_log",
            "calendar_busy", "mealie_recipe", "mealie_connection", "calendar_feed", "integration_secret",
        ).forEach { postgres.owner.update("DELETE FROM $it") }
        postgres.owner.update("DELETE FROM activity WHERE activity_id BETWEEN 72000 AND 72199")
        postgres.owner.update("DELETE FROM app_user WHERE username = 'sunday-other'")
        postgres.owner.update("UPDATE user_functions SET week_on = true, planning_on = false, planning_chosen_at = NULL, planning_asked_on = NULL, planning_paused_at = NULL")
    }

    private fun nextId(table: String): Long = checkNotNull(postgres.owner.queryForObject("SELECT nextval(pg_get_serial_sequence(?, 'id'))", Long::class.java, table))

    private fun startIdsAt(table: String, first: Long) {
        postgres.owner.queryForObject("SELECT setval(pg_get_serial_sequence(?, 'id'), ?, false)", Long::class.java, table, first)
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

    private fun ok(method: String, path: String, body: String? = null, status: Int = 200): String {
        val r = call(method, path, body)
        assertThat(r.status).describedAs("$method $path ${r.contentAsString}").isEqualTo(status)
        return r.contentAsString
    }

    private fun refused(path: String, code: String): String = ok("POST", path, status = 409).also { assertThat(JsonPath.read<String>(it, "$.code")).isEqualTo(code) }

    /** "Toch niet" ([answer] TAKEN) or "Toch bekijken" (SKIPPED). */
    private fun undo(id: Long, answer: String, status: Int = 200): String = ok("POST", "/api/week/plans/$id/reopen", """{"answer":"$answer"}""", status)

    private fun undoRefused(id: Long, answer: String, code: String): String =
        undo(id, answer, 409).also { assertThat(JsonPath.read<String>(it, "$.code")).isEqualTo(code) }

    private fun week(week: String = "2027-W02"): String = ok("GET", "/api/week?week=$week")

    private fun message(json: String = week()): Map<String, Any?>? = JsonPath.read(json, "$.message")

    private fun state(json: String = week()): Any? = message(json)?.get("state")

    private fun settle() {
        coach.submit {}.get(30, TimeUnit.SECONDS)
    }

    private fun sunday() {
        scheduler.runSundayDraft()
        settle()
    }

    private fun monday() {
        scheduler.runMondayDraft()
        settle()
    }

    private fun saidYes(at: Instant = TICK.minusSeconds(86_400), user: Long = owner) {
        postgres.owner.update(
            "INSERT INTO user_functions (user_id, week_on, food_on, weight_on, defaults_from, fixed_at, updated_at, planning_on, planning_chosen_at) " +
                "VALUES (?, true, true, true, 'EXISTING', now(), now(), true, ?::timestamptz) " +
                "ON CONFLICT (user_id) DO UPDATE SET week_on = true, planning_on = true, planning_chosen_at = EXCLUDED.planning_chosen_at, planning_paused_at = NULL",
            user, at.toString(),
        )
    }

    private val basketball = """{"weekday":"TUESDAY","start":"19:30","minutes":90,"kind":"BASKETBALL","intensity":"HARD","title":"Basketbal"}"""
    private val thursdayRun = """{"weekday":"THURSDAY","start":"18:30","minutes":45,"kind":"RUN","intensity":"EASY","title":"Loopgroep"}"""

    private fun profile(coachOn: Boolean, vararg fixed: String, perWeek: Int? = null) {
        ok(
            "PUT", "/api/coach/profile",
            """{"enabled":$coachOn,"intakeDone":true,"goalText":"","weightGoalKg":null,"weightGoalDate":null,"sessionsPerWeek":$perWeek,"fixedSessions":[${fixed.joinToString(",")}],
               "earliest":"06:30","latestEnd":"21:30","bufferMinutes":30,"mealSlots":["DINNER"],"dislikes":"","notes":"","language":"nl"}""",
        )
    }

    private fun planJson(vararg meals: String, monday: LocalDate = LocalDate.parse("2027-01-11")) = """
        {"focus":"Je bent goed hersteld, dus er kan een langere loop bij. Rond je basketbal houden we het rustig.","workouts":[
          {"date":"$monday","kind":"RUN","title":"Hardlopen","intensity":"EASY","start":"18:00","minutes":35,"why":"Rustig beginnen."},
          {"date":"${monday.plusDays(1)}","kind":"BASKETBALL","title":"Basketbal","intensity":"HARD","start":"19:30","minutes":90,"why":"Je vaste avond."},
          {"date":"${monday.plusDays(3)}","kind":"STRENGTH","title":"Krachttraining","intensity":"NORMAL","start":"18:00","minutes":45,"why":"Fris na een rustdag."},
          {"date":"${monday.plusDays(5)}","kind":"RUN","title":"Langere duurloop","intensity":"NORMAL","start":"10:00","minutes":60,"why":"Vijf minuten langer dan vorige week."}],
         "restDays":["${monday.plusDays(2)}","${monday.plusDays(4)}","${monday.plusDays(6)}"],"meals":[${meals.joinToString(",")}]}
    """.trimIndent()

    /** The coach answers with [text]; meanwhile the clock goes to the moment it is ready. */
    private fun coachPlans(text: String = planJson(), meanwhile: () -> Unit = {}): FakeLanguageModel = FakeLanguageModel { _, _ ->
        at(READY)
        meanwhile()
        ModelReply(text, emptyList(), ModelStop.END)
    }.also { models.model = it }

    /** The usual Sunday: yes, coach on, one fixed night; ends with an open proposal and returns its id. */
    private fun proposal(text: String = planJson()): Long {
        coachPlans(text)
        saidYes()
        profile(coachOn = true, basketball)
        sunday()
        return JsonPath.read<Number>(week(), "$.message.planId").toLong()
    }

    /** Twelve runs in the last five weeks: a usual sport, which the rules plan with. */
    private fun usualRunning(user: Long = owner, firstId: Long = 72_000) {
        for (n in 0 until 12) {
            val start = Instant.parse("2027-01-08T17:15:00Z").minusSeconds(86_400L * 3 * n)
            postgres.owner.update(
                "INSERT INTO activity (user_id, activity_id, name, type_key, start_time, start_time_local, duration_seconds, summary_raw, summary_synced_at) " +
                    "VALUES (?, ?, 'run', 'running', ?::timestamptz, (?::timestamptz AT TIME ZONE 'Europe/Amsterdam'), 2400, '{}', now())",
                user, firstId + n, start.toString(), start.toString(),
            )
        }
    }

    private fun row(weekStart: String): Map<String, Any?>? =
        postgres.owner.queryForList("SELECT kind, plan_id, made_at, tapped_at FROM week_message WHERE user_id = ? AND week_start = ?::date", owner, weekStart).firstOrNull()

    /** A message of an earlier week, as an earlier run left it. A proposal gets its plan, still open: nobody touched it. */
    private fun earlier(weekStart: String, kind: String) {
        val made = LocalDate.parse(weekStart).minusDays(1).atTime(17, 5).toInstant(java.time.ZoneOffset.UTC).toString()
        val plan = if (kind != "PROPOSAL") null else postgres.owner.queryForObject(
            "INSERT INTO week_plan (user_id, week_start, status, source, focus, mealie_sync, created_at, updated_at) " +
                "VALUES (?, ?::date, 'DRAFT', 'MODEL', '', 'NONE', ?::timestamptz, ?::timestamptz) RETURNING id",
            Long::class.java, owner, weekStart, made, made,
        )
        postgres.owner.update("INSERT INTO week_message (user_id, week_start, kind, plan_id, made_at) VALUES (?, ?::date, ?, ?, ?::timestamptz)", owner, weekStart, kind, plan, made)
    }

    /** The answer is the fixture, byte for byte in names, types, order and explicit nulls. */
    private fun assertFixture(name: String, actual: String) {
        val file = FIXTURES.resolve("week-message-$name.json")
        if (System.getenv("GARMINCOACH_WRITE_FIXTURES") == "1") {
            val mapper = tools.jackson.databind.json.JsonMapper.builder().enable(tools.jackson.databind.SerializationFeature.INDENT_OUTPUT).build()
            Files.writeString(file, mapper.writeValueAsString(mapper.readTree(actual)) + "\n")
        }
        JsonComparator.of(JsonCompareMode.STRICT).assertIsMatch(Files.readString(file), actual)
    }

    @Test
    fun `the two runs are on Sunday 18 00 and Monday 07 00 of the sync zone`() {
        val noon = Instant.parse("2027-01-10T11:00:00Z")
        for ((method, first) in mapOf("sundayDraft" to "2027-01-10T18:00+01:00[Europe/Amsterdam]", "mondayDraft" to "2027-01-11T07:00+01:00[Europe/Amsterdam]")) {
            val timer = CoachScheduler::class.java.getMethod(method).getAnnotation(Scheduled::class.java)
            val zone = ZoneId.of(environment.resolveRequiredPlaceholders(timer.zone))
            assertThat(CronExpression.parse(environment.resolveRequiredPlaceholders(timer.cron)).next(noon.atZone(zone)).toString()).describedAs(method).isEqualTo(first)
        }
    }

    // ------------------------------------------------------------------------------------------------ a proposal

    @Test
    fun `on Sunday evening next week has a proposal with its message, and nothing counts until it is taken`() {
        val id = proposal()
        at(EVENING)

        val json = week()

        assertFixture("open", json)
        assertThat(message(json)).isEqualTo(mapOf("kind" to "PROPOSAL", "state" to "OPEN", "planId" to id.toInt(), "fixedCount" to null, "madeAt" to READY.toString()))
        assertThat(JsonPath.read<Boolean>(json, "$.draft.sunday")).isTrue()
        assertThat(JsonPath.read<Any?>(json, "$.accepted")).describedAs("I3").isNull()
        assertThat(message(week("2027-W01"))).describedAs("this week has none").isNull()
        assertThat(message(week("2027-W03"))).isNull()

        sunday()
        monday()
        assertThat(postgres.owner.queryForObject("SELECT count(*) FROM week_plan", Int::class.java)).describedAs("another run makes no second one").isEqualTo(1)
    }

    @Test
    fun `without the coach the rules make the proposal, and a sore spot shows in the one session it eased`() {
        val unasked = coachPlans() // there is a model, but the person switched the coach off
        saidYes()
        usualRunning()
        profile(coachOn = false, basketball, perWeek = 3)
        postgres.owner.update(
            "INSERT INTO body_log (user_id, calendar_date, part, kind, severity, source, created_at, updated_at) VALUES (?, '2027-01-09', 'knee-left', 'PAIN', 'MILD', 'USER', now(), now())", owner,
        )

        sunday()
        at(EVENING)

        val json = week()
        assertFixture("open-rules", json)
        assertThat(unasked.requests).isEmpty()
        assertThat(JsonPath.read<String>(json, "$.draft.source")).isEqualTo("FALLBACK")
        assertThat(state(json)).isEqualTo("OPEN")
        assertThat(JsonPath.read<List<String>>(json, "$.days[*].workouts[*].adjustedBy[*]").filter { it == "G3" }).hasSize(1)
    }

    @Test
    fun `the proposal stays the message until Monday midnight, and can be taken when the day's session is over`() {
        val id = proposal()
        at(Instant.parse("2027-01-11T06:30:00Z"))
        val monday = week()
        assertFixture("monday", monday)
        assertThat(state(monday)).isEqualTo("OPEN")

        at(Instant.parse("2027-01-11T22:59:59Z")) // Monday 23:59:59 in Amsterdam
        assertThat(state()).isEqualTo("OPEN")
        at(Instant.parse("2027-01-11T23:00:00Z")) // Tuesday 00:00, still Monday in UTC
        assertThat(message()).isNull()
        assertThat(JsonPath.read<Boolean>(week(), "$.draft.sunday")).describedAs("the draft stays in Week and is still the job's").isTrue()

        at(Instant.parse("2027-01-11T20:00:00Z")) // Monday 21:00: the run of 18:00 is over
        val taken = ok("POST", "/api/week/plans/$id/accept")
        assertThat(state(taken)).isEqualTo("TAKEN")
        assertThat(JsonPath.read<String>(taken, "$.days[0].workouts[0].status")).isEqualTo("PLANNED")
    }

    @Test
    fun `taken on one device, Niet deze week on the other is refused and the plan with its marks stays`() {
        val id = proposal()
        at(EVENING)
        ok("POST", "/api/week/plans/$id/accept")
        settle()
        val taken = week()
        assertFixture("taken", taken)
        assertThat(state(taken)).isEqualTo("TAKEN")
        val workout = JsonPath.read<Number>(taken, "$.days[0].workouts[0].id").toLong()
        ok("PATCH", "/api/week/workouts/$workout", """{"status":"DONE"}""")

        refused("/api/week/plans/$id/skip", "NOT_A_DRAFT")

        val after = week()
        assertThat(state(after)).describedAs("the second device reads the week again").isEqualTo("TAKEN")
        assertThat(JsonPath.read<String>(after, "$.accepted.status")).isEqualTo("ACCEPTED")
        assertThat(JsonPath.read<String>(after, "$.days[0].workouts[0].status")).isEqualTo("DONE")
        assertFixture("in-use", undoRefused(id, "TAKEN", "PLAN_IN_USE"))
        assertThat(JsonPath.read<String>(week(), "$.days[0].workouts[0].status")).describedAs("a refused undo changes nothing").isEqualTo("DONE")
    }

    @Test
    fun `Niet deze week can be taken back the same day, a double tap changes nothing, and after midnight it is over`() {
        val id = proposal()
        at(EVENING)
        ok("POST", "/api/week/plans/$id/skip", status = 204)
        settle()
        val skipped = week()
        assertFixture("skipped", skipped)
        assertThat(state(skipped)).isEqualTo("SKIPPED")
        assertThat(JsonPath.read<Any?>(skipped, "$.draft")).isNull()
        ok("POST", "/api/week/plans/$id/skip", status = 204) // the other device, a moment later

        val reopened = undo(id, "SKIPPED")
        assertThat(state(reopened)).isEqualTo("OPEN")
        assertThat(JsonPath.read<Number>(reopened, "$.draft.id").toLong()).isEqualTo(id)
        assertThat(undo(id, "SKIPPED")).describedAs("a double tap").isEqualTo(reopened)

        ok("POST", "/api/week/plans/$id/accept")
        settle()
        at(Instant.parse("2027-01-10T23:00:00Z")) // Monday 00:00 in Amsterdam
        assertThat(message()).describedAs("taken yesterday: nothing to say").isNull()
        assertFixture("undo-over", undoRefused(id, "TAKEN", "UNDO_OVER"))
        assertThat(JsonPath.read<String>(week(), "$.view")).isEqualTo("ACCEPTED")
    }

    @Test
    fun `an undo without a known answer is a 400 and changes nothing`() {
        val id = proposal()
        at(EVENING)
        ok("POST", "/api/week/plans/$id/accept")
        settle()
        val taken = week()

        for (body in listOf(null, "{}", """{"answer":null}""", """{"answer":"OPEN"}""", """{"answer":"taken"}""", """{"answer":""}""")) {
            val refusal = ok("POST", "/api/week/plans/$id/reopen", body, 400)
            assertThat(JsonPath.read<String>(refusal, "$.code")).describedAs("$body").isEqualTo(if (body == null) "INVALID_FORMAT" else "INVALID_ANSWER")
        }

        assertThat(week()).isEqualTo(taken)
    }

    @Test
    fun `an undo beside a draft the person made meanwhile is refused, and that draft has no message`() {
        val id = proposal()
        at(EVENING)
        ok("POST", "/api/week/plans/$id/discard", status = 204) // "Gooi weg" in Week is an answer too
        assertThat(state()).isEqualTo("SKIPPED")
        ok("POST", "/api/week/draft", """{"week":"2027-W02"}""", status = 202)
        settle()

        val own = week()
        assertThat(message(own)).describedAs("H27: the message is about its own plan only").isNull()
        assertThat(JsonPath.read<Boolean>(own, "$.draft.sunday")).isFalse()
        assertFixture("draft-exists", undoRefused(id, "SKIPPED", "DRAFT_EXISTS"))
        assertThat(JsonPath.read<Number>(week(), "$.draft.id")).isEqualTo(JsonPath.read<Number>(own, "$.draft.id"))
    }

    @Test
    fun `an undo beside a plan that failed shows the reopened proposal`() {
        val id = proposal()
        ok("POST", "/api/week/plans/$id/skip", status = 204)
        postgres.owner.update(
            "INSERT INTO week_plan (user_id, week_start, status, focus, mealie_sync, created_at, updated_at) VALUES (?, '2027-01-11', 'FAILED', '', 'NONE', ?::timestamptz, ?::timestamptz)",
            owner, EVENING.toString(), EVENING.toString(),
        )

        val json = undo(id, "SKIPPED")

        assertThat(JsonPath.read<Number>(json, "$.draft.id").toLong()).isEqualTo(id)
        assertThat(state(json)).isEqualTo("OPEN")
    }

    @Test
    fun `Bekijk in Week is remembered once and changes nothing to see`() {
        val id = proposal()
        at(EVENING)
        val before = week()

        ok("PUT", "/api/week/plans/$id/looked", status = 204)
        val first = row("2027-01-11")?.get("tapped_at")
        at(EVENING.plusSeconds(600))
        ok("PUT", "/api/week/plans/$id/looked", status = 204)

        assertThat(first).isNotNull()
        assertThat(row("2027-01-11")?.get("tapped_at")).isEqualTo(first)
        assertThat(week()).isEqualTo(before)
    }

    @Test
    fun `the three calls know only a plan that came as a message`() {
        coachPlans()
        profile(coachOn = true, basketball)
        val own = JsonPath.read<Number>(ok("POST", "/api/week/draft", """{"week":"2027-W02"}""", status = 202), "$.planId").toLong()
        settle()
        for (id in listOf(own, 987_654L)) {
            for ((method, what) in listOf("POST" to "skip", "PUT" to "looked", "POST" to "reopen")) {
                val body = ok(method, "/api/week/plans/$id/$what", if (what == "reopen") """{"answer":"TAKEN"}""" else null, 404)
                assertThat(JsonPath.read<String>(body, "$.code")).describedAs("$what of $id").isEqualTo("PLAN_NOT_FOUND")
            }
        }
        assertThat(JsonPath.read<String>(week(), "$.draft.status")).isEqualTo("DRAFT")
    }

    // ------------------------------------------------------------------------------------------------ the other messages and no message

    @Test
    fun `with nothing to plan with the message is EMPTY, until there is a fixed session`() {
        saidYes()
        sunday()
        at(EVENING)

        val json = week()
        assertFixture("empty", json)
        assertThat(message(json)).containsEntry("kind", "EMPTY").containsEntry("planId", null)

        profile(coachOn = false, basketball)
        assertThat(message()).isNull()
    }

    @Test
    fun `with only fixed sessions the message says how many are left, and leaves no draft`() {
        saidYes()
        profile(coachOn = false, basketball, thursdayRun)
        sunday()
        at(EVENING)

        val two = week()
        assertFixture("fixed", two)
        assertThat(message(two)).containsEntry("kind", "FIXED").containsEntry("fixedCount", 2)
        assertThat(JsonPath.read<Any?>(two, "$.draft")).isNull()

        val occurrence = JsonPath.read<String>(two, "$.days[1].workouts[0].occurrenceId")
        ok("PATCH", "/api/week/occurrences/$occurrence", """{"status":"SKIPPED"}""")
        assertThat(message()).describedAs("counted at every read").containsEntry("fixedCount", 1)
    }

    @Test
    fun `one fixed night and nothing else is FIXED with one`() {
        saidYes()
        profile(coachOn = false, basketball)
        sunday()
        at(EVENING)

        val json = week()
        assertFixture("fixed-one", json)
        assertThat(message(json)).containsEntry("kind", "FIXED").containsEntry("fixedCount", 1)
    }

    @Test
    fun `a third week with only fixed sessions or nothing leaves its row and no message, and Monday does nothing more`() {
        for (kind in listOf("EMPTY", "FIXED")) {
            wipe()
            at(TICK)
            saidYes(Instant.parse("2026-12-20T10:00:00Z"))
            if (kind == "FIXED") profile(coachOn = false, basketball)
            earlier("2026-12-28", kind)
            sunday()
            assertThat(message()).describedAs("$kind, the second").containsEntry("kind", kind)

            postgres.owner.update("DELETE FROM week_message WHERE week_start = '2027-01-11'")
            earlier("2027-01-04", kind)
            sunday()

            assertThat(row("2027-01-11")).describedAs("$kind, the third has its row").containsEntry("kind", kind)
            assertThat(message()).describedAs("$kind, the third").isNull()
            at(MONDAY_TICK)
            monday()
            assertThat(message()).isNull()
            assertThat(row("2027-01-11")).containsEntry("kind", kind)
        }
    }

    @Test
    fun `three ignored proposals pause the sending, which that day says once, and weer sturen starts again`() {
        saidYes(Instant.parse("2026-12-01T10:00:00Z"))
        coachPlans()
        profile(coachOn = true, basketball)
        for (week in listOf("2026-12-21", "2026-12-28", "2027-01-04")) earlier(week, "PROPOSAL")

        sunday()

        at(EVENING)
        val json = week()
        assertFixture("pause", json)
        assertThat(message(json)).containsEntry("kind", "PAUSE").containsEntry("madeAt", TICK.toString())
        assertThat(JsonPath.read<Any?>(json, "$.draft")).isNull()
        assertThat(JsonPath.read<Boolean>(ok("GET", "/api/functions"), "$.planning.paused")).isTrue()

        at(MONDAY_TICK)
        monday()
        assertThat(message()).describedAs("the day after: no message, and Monday sends nothing").isNull()
        assertThat(JsonPath.read<Any?>(week(), "$.draft")).isNull()
        assertThat(JsonPath.read<Boolean>(ok("PUT", "/api/functions/planning", """{"on":true}"""), "$.planning.paused")).isFalse()

        at(Instant.parse("2027-01-17T17:00:00Z"))
        coachPlans(planJson(monday = LocalDate.parse("2027-01-18"))) { at(Instant.parse("2027-01-17T17:05:00Z")) }
        sunday()
        assertThat(message(week("2027-W03"))).containsEntry("kind", "PROPOSAL").containsEntry("state", "OPEN")
    }

    @Test
    fun `a pause that the Monday run sets is seen that Monday`() {
        saidYes(Instant.parse("2026-12-01T10:00:00Z"))
        for (week in listOf("2026-12-21", "2026-12-28", "2027-01-04")) earlier(week, "PROPOSAL")
        at(MONDAY_TICK)

        monday() // the server was down on Sunday

        assertThat(message()).containsEntry("kind", "PAUSE").containsEntry("madeAt", MONDAY_TICK.toString())
    }

    @Test
    fun `while the coach is still busy there is no message, but the draft is already known as the job's`() {
        val release = CountDownLatch(1)
        val model = coachPlans { check(release.await(30, TimeUnit.SECONDS)) }
        saidYes()
        profile(coachOn = true, basketball)

        scheduler.runSundayDraft()
        val json = try {
            val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(30)
            while (model.requests.isEmpty() && System.nanoTime() < deadline) Thread.sleep(20)
            week()
        } finally {
            release.countDown()
            settle()
        }

        assertFixture("running", json)
        assertThat(JsonPath.read<String>(json, "$.draft.status")).isEqualTo("GENERATING")
        assertThat(message(json)).isNull()
        assertThat(JsonPath.read<Boolean>(json, "$.draft.sunday")).isTrue()
        assertThat(state()).describedAs("and once it is ready there is").isEqualTo("OPEN")
    }

    @Test
    fun `a draft the person made themself has no message and stays theirs, also after the run`() {
        coachPlans()
        saidYes()
        profile(coachOn = true, basketball)
        at(TICK.minusSeconds(3600))
        ok("POST", "/api/week/draft", """{"week":"2027-W02"}""", status = 202)
        settle()
        at(TICK)
        sunday()
        at(EVENING)

        val json = week()
        assertFixture("none", json)
        assertThat(message(json)).isNull()
        assertThat(JsonPath.read<Boolean>(json, "$.draft.sunday")).isFalse()
        assertThat(row("2027-01-11")).isNull()
    }

    @Test
    fun `a week the calendar fills has no message and no row that counts, also with fixed sessions in the profile`() {
        saidYes()
        usualRunning()
        profile(coachOn = false, basketball)
        postgres.owner.update(
            "INSERT INTO integration_secret (user_id, kind, ref, ciphertext, nonce, created_at) VALUES (?, 'CALENDAR_FEED', 'sunday-feed', ?, ?, now())", owner, ByteArray(4), ByteArray(12),
        )
        postgres.owner.update("INSERT INTO calendar_feed (user_id, id, label, secret_ref, status, created_at) VALUES (?, 7201, 'vakantie', 'sunday-feed', 'OK', now())", owner)
        postgres.owner.update(
            "INSERT INTO calendar_busy (user_id, feed_id, starts_at, ends_at, all_day) VALUES (?, 7201, '2027-01-10T23:00:00Z', '2027-01-17T23:00:00Z', true)", owner,
        )

        sunday()

        assertThat(message()).isNull()
        assertThat(JsonPath.read<Any?>(week(), "$.draft")).isNull()
        assertThat(postgres.owner.queryForObject("SELECT status FROM week_plan", String::class.java)).isEqualTo("DISCARDED")
    }

    @Test
    fun `a yes a minute after the tick starts next Sunday, one a minute before it starts now`() {
        coachPlans()
        profile(coachOn = true, basketball)
        val tick = Instant.parse("2027-01-10T17:00:00Z")
        at(tick)
        saidYes(tick.plusSeconds(60))
        sunday()
        at(MONDAY_TICK)
        monday()
        assertThat(message()).describedAs("18:01: not on Sunday, not on Monday").isNull()
        assertThat(postgres.owner.queryForObject("SELECT count(*) FROM week_plan", Int::class.java)).isZero()

        saidYes(tick.minusSeconds(60))
        monday()
        assertThat(message()).describedAs("17:59, and Sunday left nothing").containsEntry("state", "OPEN")
    }

    @Test
    fun `a server that stopped while the coach worked leaves no message, and Monday makes one`() {
        saidYes()
        profile(coachOn = true, basketball)
        // What the start transaction left (H17.7); the end transaction never came.
        postgres.owner.update(
            "INSERT INTO week_plan (user_id, week_start, status, focus, mealie_sync, created_at, updated_at, started_at) " +
                "VALUES (?, '2027-01-11', 'GENERATING', '', 'NONE', ?::timestamptz, ?::timestamptz, ?::timestamptz)",
            owner, TICK.toString(), TICK.toString(), TICK.toString(),
        )
        postgres.owner.update(
            "INSERT INTO week_message (user_id, week_start, kind, plan_id, made_at) SELECT user_id, week_start, 'PROPOSAL', id, created_at FROM week_plan WHERE user_id = ?", owner,
        )
        at(EVENING)
        scheduler.failStaleAtStartup() // the server is back
        settle()
        val lost = week()
        assertThat(message(lost)).isNull()
        assertThat(JsonPath.read<String>(lost, "$.draft.status")).isEqualTo("FAILED")
        assertThat(JsonPath.read<Boolean>(lost, "$.draft.sunday")).describedAs("so there is no door to it").isTrue()

        coachPlans()
        at(MONDAY_TICK)
        monday()
        assertThat(state()).isEqualTo("OPEN")
    }

    /** Every write of [events] on the message rows fails while [block] runs, as when the server or the database stops right there. */
    private fun <T> messageWritesFail(events: String, block: () -> T): T {
        postgres.owner.execute("CREATE OR REPLACE FUNCTION fail_message() RETURNS trigger LANGUAGE plpgsql AS \$\$ BEGIN RAISE EXCEPTION 'no message today'; END \$\$")
        postgres.owner.execute("CREATE TRIGGER fail_message BEFORE $events ON week_message FOR EACH ROW EXECUTE FUNCTION fail_message()")
        return try {
            block()
        } finally {
            postgres.owner.execute("DROP TRIGGER fail_message ON week_message")
            postgres.owner.execute("DROP FUNCTION fail_message()")
        }
    }

    private fun stored(): List<Map<String, Any?>> = postgres.owner.queryForList("SELECT id, status, source, updated_at FROM week_plan ORDER BY id")

    @Test
    fun `when the message cannot be written at the start there is no draft either, and an earlier failed plan is as it was`() {
        coachPlans()
        saidYes()
        profile(coachOn = true, basketball)
        postgres.owner.update(
            "INSERT INTO week_plan (user_id, week_start, status, focus, mealie_sync, created_at, updated_at) VALUES (?, '2027-01-11', 'FAILED', '', 'NONE', ?::timestamptz, ?::timestamptz)",
            owner, TICK.minusSeconds(600).toString(), TICK.minusSeconds(600).toString(),
        )
        val before = stored()

        messageWritesFail("INSERT") { sunday() }

        assertThat(stored()).describedAs("one transaction: no draft without its row, the failed plan is not discarded").isEqualTo(before)
        assertThat(row("2027-01-11")).isNull()
        at(MONDAY_TICK)
        monday()
        assertThat(state()).isEqualTo("OPEN")
    }

    @Test
    fun `when the message cannot be written at the end the plan is failed and empty, nobody is told, and Monday makes one`() {
        coachPlans()
        saidYes()
        profile(coachOn = true, basketball)

        messageWritesFail("UPDATE") { sunday() }

        assertThat(stored().single()).describedAs("one transaction: it never was a draft").containsEntry("status", "FAILED").containsEntry("source", null)
        assertThat(postgres.owner.queryForObject("SELECT count(*) FROM planned_workout", Int::class.java)).isZero()
        assertThat(message()).isNull()
        coachPlans { at(MONDAY_TICK.plusSeconds(60)) }
        at(MONDAY_TICK)
        monday()
        assertThat(message()).containsEntry("state", "OPEN").containsEntry("madeAt", MONDAY_TICK.plusSeconds(60).toString())
    }

    @Test
    fun `no in the middle of the run withdraws the proposal`() {
        coachPlans { ok("PUT", "/api/functions/planning", """{"on":false}""") }
        saidYes()
        profile(coachOn = true, basketball)

        sunday()

        assertThat(message()).isNull()
        assertThat(JsonPath.read<Any?>(week(), "$.draft")).isNull()
        ok("PUT", "/api/functions/planning", """{"on":true}""")
        assertThat(message()).describedAs("the withdrawn plan never counts").isNull()
    }

    @Test
    fun `two people one after the other each get their own proposal and message`() {
        val other = checkNotNull(
            postgres.owner.queryForObject("INSERT INTO app_user (username, password_hash, role, created_at) VALUES ('sunday-other', 'h', 'USER', now()) RETURNING id", Long::class.java),
        )
        coachPlans()
        saidYes()
        saidYes(user = other)
        profile(coachOn = true, basketball)
        usualRunning(other, firstId = 72_100)
        val everyone = object : SyncUsers {
            override fun enabledUserIds() = listOf(UserId(owner), UserId(other))
            override fun allUserIds() = enabledUserIds()
            override fun isEnabled(userId: UserId) = true
            override fun ownerId() = UserId(owner)
        }

        CoachScheduler(job, work, everyone, AuthProperties(enabled = true), plans, clock).runSundayDraft()
        settle()

        val made = postgres.owner.queryForList(
            "SELECT m.user_id, m.kind, p.user_id AS plan_user, p.source, p.status FROM week_message m JOIN week_plan p ON p.id = m.plan_id WHERE m.week_start = '2027-01-11' ORDER BY m.user_id",
        )
        assertThat(made.map { listOf(it["user_id"], it["plan_user"], it["kind"], it["source"], it["status"]) }).containsExactly(
            listOf(owner, owner, "PROPOSAL", "MODEL", "DRAFT"), listOf(other, other, "PROPOSAL", "FALLBACK", "DRAFT"),
        )
    }

    // ------------------------------------------------------------------------------------------------ meals

    private fun linkMealie() {
        server.stubFor(get(urlPathEqualTo("/api/users/self")).willReturn(aResponse().withBody("{}")))
        server.stubFor(
            get(urlPathEqualTo("/api/recipes")).willReturn(
                aResponse().withBody("""{"page":1,"per_page":100,"total":2,"total_pages":1,"items":[{"id":"r1","slug":"soup","name":"Linzensoep","nutrition":{"calories":"320"}},{"id":"r2","slug":"curry","name":"Curry"}]}"""),
            ),
        )
        ok("PUT", "/api/integrations/mealie", """{"baseUrl":"${server.loopbackUrl}","token":"SUNDAY-MEALIE-TOKEN-77c1"}""")
        integrations.submit {}.get(30, TimeUnit.SECONDS)
        for (n in 1..2) {
            server.stubFor(
                post(urlPathEqualTo(MEAL_PLANS)).withRequestBody(matchingJsonPath("$.recipeId", equalTo("r$n"))).willReturn(aResponse().withBody("""{"id":"entry-$n"}""")),
            )
        }
    }

    private fun mealieDeletes(status: Int) {
        server.stubFor(delete(urlPathMatching("$MEAL_PLANS/.*")).willReturn(aResponse().withStatus(status).withBody("{}")))
    }

    private val withMeals = planJson(
        """{"date":"2027-01-11","slot":"DINNER","recipeId":"r1","servings":2}""", """{"date":"2027-01-13","slot":"DINNER","recipeId":"r2","servings":2}""",
    )

    private fun created() = server.findAll(postRequestedFor(urlPathEqualTo(MEAL_PLANS))).size

    private fun deleted() = server.findAll(deleteRequestedFor(urlPathMatching("$MEAL_PLANS/.*"))).size

    @Test
    fun `an undo takes the meals out of Mealie, and taking the plan again puts them in once more`() {
        linkMealie()
        mealieDeletes(200)
        val id = proposal(withMeals)
        at(EVENING)
        val open = week()
        assertFixture("meals", open)
        assertThat(created()).describedAs("a proposal writes nothing").isZero()

        ok("POST", "/api/week/plans/$id/accept")
        settle()
        assertThat(created()).isEqualTo(2)
        undo(id, "TAKEN")
        settle()

        assertThat(deleted()).isEqualTo(2)
        assertThat(week()).describedAs("as it was before the tap").isEqualTo(open)
        ok("POST", "/api/week/plans/$id/accept")
        settle()
        assertThat(created()).isEqualTo(4)
        assertThat(JsonPath.read<String>(week(), "$.accepted.mealieSync")).isEqualTo("DONE")
    }

    /** ADR 0051 H25 and section 10: the phone skipped, undid and took the plan, the tablet still shows "Toch bekijken". */
    @Test
    fun `skip, undo, take, and then the old Toch bekijken on the other device is refused, and the plan and its meals stay`() {
        linkMealie()
        mealieDeletes(200)
        val id = proposal(withMeals)
        at(EVENING)
        ok("POST", "/api/week/plans/$id/skip", status = 204)
        undo(id, "SKIPPED")
        ok("POST", "/api/week/plans/$id/accept")
        settle()
        val taken = week()
        val removed = deleted() // the clean-ups of the skip and its undo ran, before there was anything to remove

        undoRefused(id, "SKIPPED", "NOT_A_DRAFT")
        settle()

        assertThat(week()).isEqualTo(taken)
        assertThat(state(taken)).isEqualTo("TAKEN")
        assertThat(JsonPath.read<String>(taken, "$.accepted.mealieSync")).isEqualTo("DONE")
        assertThat(created()).isEqualTo(2)
        assertThat(removed).isZero()
        assertThat(deleted()).describedAs("its meals stay in Mealie").isZero()
        assertThat(state(undo(id, "TAKEN"))).describedAs("the line of the last answer still works").isEqualTo("OPEN")
    }

    /** The second tap on "Opnieuw" comes while the first one's sync is storing the entry it just made. */
    @Test
    fun `a second retry at the same moment as the first one's sync gives no meal twice`() {
        linkMealie()
        val id = proposal(planJson("""{"date":"2027-01-11","slot":"DINNER","recipeId":"r1","servings":2}"""))
        val hold = CountDownLatch(1)
        val pool = Executors.newSingleThreadExecutor()
        try {
            coach.submit { hold.await(30, TimeUnit.SECONDS) } // the sync of the plan waits; what it stores is written here, in a transaction that stays open
            ok("POST", "/api/week/plans/$id/accept")
            val storing = TransactionTemplate(DataSourceTransactionManager(checkNotNull(postgres.owner.dataSource)))
            val retry = storing.execute {
                postgres.owner.update("UPDATE planned_meal SET mealie_entry_id = 'entry-1', mealie_status = 'DONE' WHERE plan_id = ?", id)
                pool.submit(Callable { call("POST", "/api/week/plans/$id/mealie-sync").status }).also { awaitSomeoneWaiting() }
            }
            assertThat(retry?.get(60, TimeUnit.SECONDS)).isEqualTo(202)
        } finally {
            hold.countDown()
            pool.shutdownNow()
            settle()
        }

        assertThat(created()).describedAs("the one entry is known, so none is made").isZero()
        assertThat(postgres.owner.queryForObject("SELECT mealie_entry_id FROM planned_meal WHERE plan_id = ?", String::class.java, id)).isEqualTo("entry-1")
        assertThat(JsonPath.read<String>(week(), "$.accepted.mealieSync")).isEqualTo("DONE")
    }

    private fun awaitSomeoneWaiting() {
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(20)
        while (System.nanoTime() < deadline) {
            if (postgres.owner.queryForObject("SELECT count(*) FROM pg_locks WHERE NOT granted", Int::class.java) != 0) return
            Thread.sleep(20)
        }
        error("The second caller never waited for the first one")
    }

    @Test
    fun `with Mealie down during the undo, taking the plan again gives no meal twice`() {
        linkMealie()
        mealieDeletes(503)
        val id = proposal(withMeals)
        ok("POST", "/api/week/plans/$id/accept")
        settle()
        undo(id, "TAKEN")
        settle()
        assertThat(deleted()).describedAs("tried").isPositive()

        ok("POST", "/api/week/plans/$id/accept")
        settle()

        assertThat(created()).describedAs("the two entries are still there, so none is made again").isEqualTo(2)
        val json = week()
        assertThat(JsonPath.read<String>(json, "$.accepted.mealieSync")).isEqualTo("DONE")
        assertThat(JsonPath.read<List<String>>(json, "$.days[*].meals[*].mealieStatus")).containsExactly("DONE", "DONE")
    }

    @Test
    fun `an undo while the meals still wait to be sent sends none, and taking the plan again sends each once`() {
        linkMealie()
        mealieDeletes(200)
        val id = proposal(withMeals)
        val hold = CountDownLatch(1)
        coach.submit { hold.await(30, TimeUnit.SECONDS) }
        ok("POST", "/api/week/plans/$id/accept")
        undo(id, "TAKEN")
        hold.countDown()
        settle()
        assertThat(created()).isZero()
        assertThat(JsonPath.read<String>(week(), "$.draft.mealieSync")).isEqualTo("NONE")

        ok("POST", "/api/week/plans/$id/accept")
        settle()
        assertThat(created()).isEqualTo(2)
    }

    // ------------------------------------------------------------------------------------------------ two devices at once

    /** The two calls at the same moment, [ROUNDS] times, each time on a fresh proposal; [judge] gets the plan and both statuses. */
    private fun race(prepare: (Long) -> Unit, one: (Long) -> MockHttpServletResponse, two: (Long) -> MockHttpServletResponse, judge: (Long, Int, Int) -> Unit) {
        val pool = Executors.newFixedThreadPool(2)
        try {
            repeat(ROUNDS) {
                listOf("coach_proposal", "planned_meal", "planned_workout", "week_message", "week_plan").forEach { t -> postgres.owner.update("DELETE FROM $t") }
                at(TICK)
                val id = proposal()
                prepare(id)
                val start = CountDownLatch(1)
                val answers = listOf(one, two).map { c ->
                    pool.submit(Callable { check(start.await(20, TimeUnit.SECONDS)); c(id).status })
                }
                start.countDown()
                val (first, second) = answers.map { a -> a.get(60, TimeUnit.SECONDS) }
                settle()
                judge(id, first, second)
            }
        } finally {
            pool.shutdownNow()
        }
    }

    @Test
    fun `Neem dit plan and Niet deze week at the same moment, exactly one is done and the message says which`() {
        race(
            prepare = {}, one = { call("POST", "/api/week/plans/$it/accept") }, two = { call("POST", "/api/week/plans/$it/skip") },
        ) { _, accept, skip ->
            assertThat(accept to skip).isIn(200 to 409, 409 to 204)
            assertThat(state()).isEqualTo(if (accept == 200) "TAKEN" else "SKIPPED")
        }
    }

    @Test
    fun `an undo and a new draft at the same moment, exactly one is done and the week has one open plan`() {
        race(
            prepare = { ok("POST", "/api/week/plans/$it/skip", status = 204) },
            one = { call("POST", "/api/week/plans/$it/reopen", """{"answer":"SKIPPED"}""") }, two = { call("POST", "/api/week/draft", """{"week":"2027-W02"}""") },
        ) { id, reopen, draft ->
            assertThat(reopen to draft).isIn(200 to 409, 409 to 202)
            assertThat(JsonPath.read<Number>(week(), "$.draft.id").toLong() == id).isEqualTo(reopen == 200)
            assertThat(postgres.owner.queryForObject("SELECT count(*) FROM week_plan WHERE status IN ('GENERATING','DRAFT')", Int::class.java)).isEqualTo(1)
        }
    }

    @Test
    fun `an undo and a workout marked done at the same moment, a mark that was accepted is still there`() {
        var workout = 0L
        race(
            prepare = {
                ok("POST", "/api/week/plans/$it/accept")
                workout = JsonPath.read<Number>(week(), "$.days[0].workouts[0].id").toLong()
            },
            one = { call("POST", "/api/week/plans/$it/reopen", """{"answer":"TAKEN"}""") }, two = { call("PATCH", "/api/week/workouts/$workout", """{"status":"DONE"}""") },
        ) { _, reopen, mark ->
            assertThat(reopen to mark).isIn(200 to 409, 409 to 200)
            assertThat(JsonPath.read<String>(week(), "$.days[0].workouts[0].status")).isEqualTo(if (mark == 200) "DONE" else "PLANNED")
        }
    }

    private companion object {
        const val MEAL_PLANS = "/api/households/mealplans"
        const val ROUNDS = 10
        val FIXTURES: Path = Path.of("../../docs/adr/0051-fixtures")
        val FIRST_IDS = mapOf("week_plan" to 412L, "planned_workout" to 9001L, "planned_meal" to 5001L)
        private val mealie by lazy { loopbackWireMock() }
    }
}
