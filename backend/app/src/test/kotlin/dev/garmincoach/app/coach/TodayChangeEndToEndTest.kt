package dev.garmincoach.app.coach

import com.jayway.jsonpath.JsonPath
import dev.garmincoach.app.support.ALLOWED_ORIGIN
import dev.garmincoach.app.support.NoOwnerScope
import dev.garmincoach.app.support.OwnerScopeExtension
import dev.garmincoach.app.support.PostgresTestContainer
import dev.garmincoach.app.support.TestDatabase
import dev.garmincoach.app.week.SwitchableModels
import dev.garmincoach.core.coach.FakeLanguageModel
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

/** Tuesday 2026-12-01 14:00 UTC, in the week of Monday 2026-11-30. */
private val TUESDAY_AFTERNOON: Instant = Instant.parse("2026-12-01T14:00:00Z")

/** A clock the test can move (the day a card was made versus the day it is tapped). */
private class MovableClock(@Volatile var now: Instant, private val zone: java.time.ZoneId = ZoneOffset.UTC, private val root: MovableClock? = null) : Clock() {
    override fun getZone(): java.time.ZoneId = zone

    /** A view in another zone that follows the same moving instant. */
    override fun withZone(zone: java.time.ZoneId): Clock = MovableClock(now, zone, root ?: this)

    override fun instant(): Instant = (root ?: this).now
}

/**
 * ADR 0025 A14.4 and A15 end to end (REST -> core -> Postgres): the shape of the real chat of Tuesday 1 December, with synthetic text.
 * A fixed basketball session at 21:00 and no accepted plan; the person replaces it by strength training at "half 5". The coach
 * prepares a skip card and a scheduled workout card in one turn; after the two taps Week and Vandaag show basketball skipped and the
 * new session at 16:30, and no plan was created.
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
@Import(PostgresTestContainer::class, TodayChangeEndToEndTest.TestConfig::class)
class TodayChangeEndToEndTest {

    @TestConfiguration(proxyBeanMethods = false)
    class TestConfig {
        @Bean
        @Primary
        fun testApiKeySupplier(): ApiKeySupplier = ApiKeySupplier { "test-api-key" }

        @Bean
        @Primary
        fun movableClock(): Clock = MovableClock(TUESDAY_AFTERNOON)

        @Bean
        @Primary
        fun switchableModels() = SwitchableModels()
    }

    @Autowired lateinit var mvc: MockMvc
    @Autowired lateinit var postgres: TestDatabase
    @Autowired lateinit var models: SwitchableModels
    @Autowired lateinit var clock: Clock

    @BeforeEach
    fun clean() {
        (clock as MovableClock).now = TUESDAY_AFTERNOON
        listOf(
            "coach_action", "coach_message", "coach_proposal", "planned_meal", "planned_workout", "week_plan", "workout_template", "coach_focus", "plan_override", "coach_daily_note",
            "coach_profile",
        ).forEach { postgres.owner.update("DELETE FROM $it") }
        postgres.owner.update("DELETE FROM app_user WHERE id <> ?", postgres.ownerId())
        models.model = FakeLanguageModel(ModelStatus.NOT_CONFIGURED) { _, _ -> error("no model") }
        val r = call(
            "PUT", "/api/coach/profile",
            """{"enabled":true,"intakeDone":true,"goalText":"","weightGoalKg":null,"weightGoalDate":null,"sessionsPerWeek":null,
               "fixedSessions":[{"weekday":"TUESDAY","start":"21:00","minutes":90,"kind":"BASKETBALL","intensity":"NORMAL","title":"Basketbal"}],
               "earliest":"06:30","latestEnd":"21:30","bufferMinutes":30,"mealSlots":["DINNER"],"dislikes":"","notes":"","language":"nl"}""",
        )
        assertThat(r.status).describedAs(r.contentAsString).isEqualTo(200)
    }

    private fun call(method: String, path: String, body: String? = null): MockHttpServletResponse {
        val request = MockMvcRequestBuilders.request(HttpMethod.valueOf(method), path)
        if (method != "GET") {
            request.header("Origin", ALLOWED_ORIGIN).contentType(MediaType.APPLICATION_JSON)
            if (body != null) request.content(body)
        }
        return mvc.perform(request).andReturn().response
    }

    private fun say(text: String) = call("POST", "/api/coach/messages", """{"text":"$text"}""")

    private fun accept(id: Int): MockHttpServletResponse = call("POST", "/api/coach/actions/$id/accept").also {
        assertThat(it.status).describedAs(it.contentAsString).isEqualTo(200)
    }

    private fun count(table: String): Long = checkNotNull(postgres.owner.queryForObject("SELECT count(*) FROM $table", Long::class.java))

    private val steps = """[{"name":"Wandoefening","sets":2,"reps":8,"restSeconds":20,"how":"Schuif je armen langs de muur","why":"Ruimte voor je schouderbladen"}]"""

    private fun week() = JsonPath.parse(call("GET", "/api/week?week=2026-W49").also { assertThat(it.status).isEqualTo(200) }.contentAsString)

    /** The two reads of Vandaag and Week for Tuesday: the day's items and `acceptedToday`, as `title|start|status|occurrence kind`. */
    private fun tuesday(json: com.jayway.jsonpath.DocumentContext): Pair<List<String>, List<String>> {
        fun line(prefix: String, i: Int): String {
            val occurrence = json.read<String?>("$prefix[$i].occurrenceId")
            return "${json.read<String>("$prefix[$i].title")}|${json.read<String>("$prefix[$i].start")}|${json.read<String>("$prefix[$i].status")}|${occurrence?.substringBefore(':')}"
        }
        val days = (0 until json.read<List<Any>>("$.days[1].workouts").size).map { line("$.days[1].workouts", it) }
        val vandaag = (0 until json.read<List<Any>>("$.acceptedToday").size).map { line("$.acceptedToday", it) }
        return days to vandaag
    }

    @Test
    fun `a change of today's plans without a week plan lands in Week and Vandaag after the two taps, and nothing before them`() {
        // The person tells the coach; the first reply asks for the time, the second turn has it and prepares both cards.
        val model = FakeLanguageModel { _, n ->
            when (n) {
                1 -> ModelReply("Hoe laat kun je bij de sportschool zijn?", emptyList(), ModelStop.END)
                2 -> ModelReply(
                    null,
                    listOf(
                        ToolCall("skip", "set_workout_status", """{"occurrenceId":"fx:2026-12-01:21:00","status":"SKIPPED"}"""),
                        ToolCall("new", "propose_workout", """{"name":"Bovenlichaam","kind":"STRENGTH","minutes":50,"steps":$steps,"schedule":{"date":"today","time":"16:30"}}"""),
                    ),
                    ModelStop.TOOL_CALLS,
                )
                else -> ModelReply("Ik heb twee kaartjes klaargezet: basketbal overslaan en de training om 16:30.", emptyList(), ModelStop.END)
            }
        }
        models.model = model
        val before = week()
        assertThat(before.read<String>("$.view")).isEqualTo("NONE")
        assertThat(tuesday(before).first).describedAs("Week lists the due fixed session without a plan").containsExactly("Basketbal|21:00|PLANNED|fx")
        assertThat(tuesday(before).second).describedAs("Vandaag too").containsExactly("Basketbal|21:00|PLANNED|fx")
        assertThat(before.read<Number>("$.days[1].workouts[0].id").toLong()).describedAs("a stable negative id (A17 a)")
            .isEqualTo(-(java.time.LocalDate.of(2026, 12, 1).toEpochDay() * 1440 + 21 * 60))

        assertThat(say("Ik ga vanmiddag kracht trainen ipv basketbal omdat ik vanavond naar een voetbalwedstrijd ga").status).isEqualTo(200)
        val turn = say("Rond half 5 kan ik bij de sportschool zijn")

        assertThat(turn.status).describedAs(turn.contentAsString).isEqualTo(200)
        assertThat(model.requests[0].system).contains("fx:2026-12-01:21:00", "\"title\":\"Basketbal\"")
        val cards = JsonPath.parse(turn.contentAsString)
        assertThat(cards.read<List<String>>("$.reply.actions[*].kind")).containsExactly("WORKOUT_STATUS", "WORKOUT_NEW")
        assertThat(cards.read<String>("$.reply.actions[0].title")).isEqualTo("Training bijwerken · Basketbal, vandaag")
        assertThat(cards.read<List<String>>("$.reply.actions[1].lines").last()).isEqualTo("vandaag 16:30")
        assertThat(cards.read<List<String>>("$.reply.actions[1].refresh")).containsExactly("workouts", "week", "today")
        assertThat(tuesday(week()).first).describedAs("nothing changed before the taps").containsExactly("Basketbal|21:00|PLANNED|fx")
        assertThat(count("workout_template")).isZero()

        val ids = cards.read<List<Int>>("$.reply.actions[*].id")
        ids.forEach { accept(it) }

        val after = week()
        val (days, vandaag) = tuesday(after)
        assertThat(days).describedAs("Week").containsExactly("Bovenlichaam|16:30|PLANNED|ov", "Basketbal|21:00|SKIPPED|fx")
        assertThat(vandaag).describedAs("Vandaag (acceptedToday)").containsExactly("Bovenlichaam|16:30|PLANNED|ov", "Basketbal|21:00|SKIPPED|fx")
        assertThat(after.read<Int>("$.days[1].workouts[0].workoutId")).describedAs("the extra points to the saved workout").isEqualTo(
            checkNotNull(postgres.owner.queryForObject("SELECT id FROM workout_template", Int::class.java)),
        )
        assertThat(after.read<String>("$.view")).describedAs("no plan was created").isEqualTo("NONE")
        assertThat(count("week_plan")).isZero()
        assertThat(count("plan_override")).isEqualTo(2)
        assertThat(count("workout_template")).isEqualTo(1)

        // A17 a: an installed client that only knows PATCH /api/week/workouts/{id} reaches both kinds by their negative ids.
        val extraId = after.read<Number>("$.days[1].workouts[0].id").toLong()
        val fixedId = after.read<Number>("$.days[1].workouts[1].id").toLong()
        assertThat(extraId).isLessThan(-1_000_000_000_000L)
        assertThat(call("PATCH", "/api/week/workouts/$extraId", """{"status":"DONE"}""").status).isEqualTo(200)
        assertThat(call("PATCH", "/api/week/workouts/$fixedId", """{"status":"PLANNED"}""").status).isEqualTo(200)
        assertThat(tuesday(week()).first).containsExactly("Bovenlichaam|16:30|DONE|ov", "Basketbal|21:00|PLANNED|fx")
        assertThat(call("PATCH", "/api/week/workouts/-5", """{"status":"DONE"}""").status).describedAs("a negative id that is no session").isEqualTo(404)
    }

    @Test
    fun `a fixed session skipped without a plan becomes the status of the plan row when the plan is accepted, and the row can be put back`() {
        assertThat(call("PATCH", "/api/week/occurrences/fx:2026-12-01:21:00", """{"status":"SKIPPED"}""").status).isEqualTo(200)
        val owner = postgres.ownerId()
        postgres.owner.update(
            "INSERT INTO week_plan (user_id, week_start, status, source, focus, mealie_sync, created_at, updated_at) VALUES (?, '2026-11-30', 'DRAFT', 'MODEL', 'x', 'NONE', now(), now())",
            owner,
        )
        val plan = checkNotNull(postgres.owner.queryForObject("SELECT id FROM week_plan WHERE user_id = ?", Long::class.java, owner))
        postgres.owner.update(
            "INSERT INTO planned_workout (user_id, plan_id, plan_date, kind, title, intensity, start_time, minutes, why, fixed) VALUES (?, ?, '2026-12-01', 'BASKETBALL', 'Basketbal', 'NORMAL', '21:00', 90, 'vast', true)",
            owner, plan,
        )

        val accepted = call("POST", "/api/week/plans/$plan/accept")

        assertThat(accepted.status).describedAs(accepted.contentAsString).isEqualTo(200)
        assertThat(count("plan_override")).describedAs("the override moved into the plan row").isZero()
        assertThat(postgres.owner.queryForObject("SELECT status || '|' || status_manual FROM planned_workout", String::class.java)).isEqualTo("SKIPPED|true")
        val week = week()
        assertThat(tuesday(week).first).containsExactly("Basketbal|21:00|SKIPPED|null")
        assertThat(tuesday(week).second).containsExactly("Basketbal|21:00|SKIPPED|null")
        val rowId = week.read<Number>("$.days[1].workouts[0].id").toLong()
        assertThat(rowId).isPositive()
        assertThat(call("PATCH", "/api/week/occurrences/fx:2026-12-01:21:00", """{"status":"SKIPPED"}""").status).describedAs("fx ids are for weeks without an accepted plan").isEqualTo(404)

        assertThat(call("PATCH", "/api/week/workouts/$rowId", """{"status":"PLANNED"}""").status).isEqualTo(200)

        assertThat(tuesday(week()).first).describedAs("the next GET shows the row planned again, no overlay").containsExactly("Basketbal|21:00|PLANNED|null")
    }

    @Test
    fun `a skip that matches no row of the accepted plan is kept, so it is back when the week has no plan again`() {
        assertThat(call("PATCH", "/api/week/occurrences/fx:2026-12-01:21:00", """{"status":"SKIPPED"}""").status).isEqualTo(200)
        val owner = postgres.ownerId()
        postgres.owner.update(
            "INSERT INTO week_plan (user_id, week_start, status, source, focus, mealie_sync, created_at, updated_at) VALUES (?, '2026-11-30', 'DRAFT', 'MODEL', 'x', 'NONE', now(), now())",
            owner,
        )
        val plan = checkNotNull(postgres.owner.queryForObject("SELECT id FROM week_plan WHERE user_id = ?", Long::class.java, owner))

        assertThat(call("POST", "/api/week/plans/$plan/accept").status).isEqualTo(200)

        assertThat(count("plan_override")).describedAs("no plan row took the skip, so it stays (A18)").isOne()
    }

    @Test
    fun `a scheduled card tapped the next day is FAILED and no workout is saved`() {
        models.model = FakeLanguageModel { _, n ->
            if (n == 1) {
                ModelReply(null, listOf(ToolCall("new", "propose_workout", """{"name":"Bovenlichaam","kind":"STRENGTH","minutes":50,"steps":$steps,"schedule":{"date":"today","time":"16:30"}}""")), ModelStop.TOOL_CALLS)
            } else {
                ModelReply("Klaar.", emptyList(), ModelStop.END)
            }
        }
        val id = JsonPath.read<List<Int>>(say("kracht om half 5").contentAsString, "$.reply.actions[*].id").single()
        (clock as MovableClock).now = Instant.parse("2026-12-02T08:00:00Z")

        val tap = call("POST", "/api/coach/actions/$id/accept")

        assertThat(tap.status).describedAs(tap.contentAsString).isEqualTo(422)
        assertThat(postgres.owner.queryForObject("SELECT status FROM coach_action WHERE id = ?", String::class.java, id)).isEqualTo("FAILED")
        assertThat(count("workout_template")).describedAs("the savepoint rolled the workout back").isZero()
        assertThat(count("plan_override")).isZero()
    }

    @Test
    fun `GET week shows the fixed session DONE with its activity id once the activity is stored, and a skipped one stays SKIPPED (A19)`() {
        val activityId = 880001L
        postgres.owner.update(
            """
            INSERT INTO activity (user_id, activity_id, name, type_key, start_time, start_time_local, duration_seconds, summary_raw, summary_synced_at,
                                  detail_status, detail_synced_at, file_status, route_status, strength_status)
            VALUES (?, ?, 'Basketbal', 'basketball', '2026-12-01T13:05:00Z', '2026-12-01T13:05:00', 3600, '{}', now(), 'DONE', now(), 'DONE', 'NONE', 'NONE')
            """.trimIndent(),
            postgres.ownerId(), activityId,
        )
        try {
            // Today is Tuesday 14:00 and the activity is on Tuesday: the derived item reads DONE in both reads.
            val json = week()
            assertThat(tuesday(json)).isEqualTo(listOf("Basketbal|21:00|DONE|fx") to listOf("Basketbal|21:00|DONE|fx"))
            assertThat(json.read<Number>("$.days[1].workouts[0].activityId").toLong()).isEqualTo(activityId)
            assertThat(json.read<Number>("$.acceptedToday[0].activityId").toLong()).isEqualTo(activityId)
            assertThat(count("plan_override")).describedAs("nothing is stored").isZero()

            call("PATCH", "/api/week/occurrences/fx:2026-12-01:21:00", """{"status":"SKIPPED"}""")
            assertThat(tuesday(week()).first).describedAs("a status the person set wins").containsExactly("Basketbal|21:00|SKIPPED|fx")
        } finally {
            postgres.owner.update("DELETE FROM activity WHERE activity_id = ?", activityId)
        }
    }

    @Test
    fun `the occurrence PATCH skips, marks done and restores a fixed session without a plan, and refuses what is not an occurrence`() {
        val skipped = call("PATCH", "/api/week/occurrences/fx:2026-12-01:21:00", """{"status":"SKIPPED"}""")
        assertThat(skipped.status).describedAs(skipped.contentAsString).isEqualTo(200)
        assertThat(JsonPath.parse(skipped.contentAsString).read<String>("$.status")).isEqualTo("SKIPPED")
        assertThat(JsonPath.parse(skipped.contentAsString).read<Number>("$.id").toLong()).isNegative()
        assertThat(JsonPath.parse(skipped.contentAsString).read<String>("$.occurrenceId")).isEqualTo("fx:2026-12-01:21:00")
        assertThat(tuesday(week()).first).containsExactly("Basketbal|21:00|SKIPPED|fx")

        val restored = call("PATCH", "/api/week/occurrences/fx:2026-12-01:21:00", """{"status":"PLANNED"}""")
        assertThat(restored.status).isEqualTo(200)
        assertThat(tuesday(week()).first).containsExactly("Basketbal|21:00|PLANNED|fx")
        assertThat(count("plan_override")).isZero()

        assertThat(call("PATCH", "/api/week/occurrences/fx:2026-12-01:20:00", """{"status":"SKIPPED"}""").status).describedAs("no such fixed session").isEqualTo(404)
        assertThat(call("PATCH", "/api/week/occurrences/ov:424242", """{"status":"SKIPPED"}""").status).isEqualTo(404)
        assertThat(call("PATCH", "/api/week/occurrences/fx:2026-12-01:21:00", """{"status":"MOVED"}""").status).isEqualTo(400)
    }
}
