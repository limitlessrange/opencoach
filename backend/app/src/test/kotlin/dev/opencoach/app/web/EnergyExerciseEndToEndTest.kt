package dev.opencoach.app.web

import ch.qos.logback.classic.Level
import ch.qos.logback.classic.Logger
import ch.qos.logback.classic.spi.ILoggingEvent
import ch.qos.logback.core.read.ListAppender
import dev.opencoach.app.support.ALLOWED_ORIGIN
import dev.opencoach.app.support.MutableClock
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.slf4j.LoggerFactory
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.http.MediaType
import org.springframework.test.json.JsonCompareMode
import org.springframework.test.web.servlet.delete
import java.nio.file.Files
import java.nio.file.Path
import java.sql.DriverManager
import java.time.Instant
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * ADR 0035 section 12 (issue #362) on real Postgres in the zone Europe/Amsterdam: something small at a very low score. The day of today and the 200 of the
 * answers' PUT carry `batteries.exercise` (left out when there is none), `PUT /api/energy/exercise/{date}` with its errors in their order, the switch in
 * the settings, the wipe, and the contract fixtures of section 12.11 (`docs/adr/0035-fixtures/`), produced by STRICT shape tests
 * (`GARMINCOACH_WRITE_FIXTURES=1` writes them). The clock stands on 2026-12-07T15:00Z (16:00 local, group B). Synthetic data only; Garmin is never called.
 * Isolation between users is in `CrossUserIsolationTest`.
 */
@SpringBootTest(
    properties = [
        "garmincoach.sync.zone=Europe/Amsterdam",
        "garmincoach.sync.run-on-startup=false",
        "garmincoach.sync.backfill-days=10",
        "garmincoach.sync.per-day-backfill-days=2",
        "garmincoach.scheduling.enabled=false",
        "garmincoach.garmin.min-request-interval=0ms",
        "garmincoach.garmin.initial-backoff=1ms",
        "garmincoach.garmin.max-backoff=1ms",
    ],
)
class EnergyExerciseEndToEndTest : OnboardingWebTestBase() {

    private val day = "2026-12-07"
    private val yesterday = "2026-12-06"
    private val past = "2026-12-03"

    private fun clean() {
        for (table in listOf("energy_exercise", "energy_battery_answer", "energy_battery_day", "energy_question", "energy_moment", "energy_category", "fatigue_check", "energy_settings", "notification_settings")) {
            db.update("DELETE FROM $table")
        }
    }

    @BeforeEach
    fun clockAndClean() {
        clean()
        (clock as MutableClock).now = Instant.parse("2026-12-07T15:00:00Z")
        // The person has answered the reminder question (no), so the day has no `askReminderAt`.
        put("/api/notifications/day-check", """{"on":false}""").andExpect { status { isOk() } }
    }

    @AfterEach
    fun cleanAfter() = clean()

    private fun consent() {
        post("/api/energy/consent", """{"version":"energie-2"}""").andExpect { status { isOk() } }
    }

    private fun day(date: String? = null): String = body(get("/api/energy/day" + (date?.let { "?date=$it" } ?: "")).andExpect { status { isOk() } })

    private fun fixture(name: String, actual: String) {
        if (System.getenv("GARMINCOACH_WRITE_FIXTURES") == "1") {
            Files.createDirectories(FIXTURES_0035)
            Files.writeString(FIXTURES_0035.resolve(name), pretty(actual) + "\n")
        }
        org.springframework.test.json.JsonComparator.of(JsonCompareMode.STRICT).assertIsMatch(Files.readString(FIXTURES_0035.resolve(name)), actual)
    }

    private fun pretty(json: String): String {
        val mapper = tools.jackson.databind.json.JsonMapper.builder().enable(tools.jackson.databind.SerializationFeature.INDENT_OUTPUT).build()
        return mapper.writeValueAsString(mapper.readTree(json))
    }

    /** 2026-12-07 is group B: per part the anchor and the group's two statements, in this order. */
    private fun answers(body: List<Int>, feeling: List<Int>, mind: List<Int>): String {
        val keys = listOf("BODY_STRENGTH", "BODY_AFTER_BREAK", "BODY_PAIN", "FEELING_CALM", "FEELING_COPE", "FEELING_NEEDS", "MIND_CLEAR", "MIND_FOCUS", "MIND_CONVERSATION")
        return """{"answers":{${keys.zip(body + feeling + mind).joinToString(",") { (key, value) -> "\"$key\":$value" }}}}"""
    }

    private val lowBody get() = answers(body = listOf(1, 1, 1), feeling = listOf(3, 3, 3), mind = listOf(3, 3, 3))

    private fun answer(json: String, date: String = day): String = body(put("/api/energy/batteries/$date", json).andExpect { status { isOk() } })

    private fun exercise(state: String, part: String = "BODY", number: Any = 1, date: String = day) =
        put("/api/energy/exercise/$date", """{"state":"$state","part":"$part","number":$number}""")

    private fun row(): String? = db.queryForList(
        "SELECT concat_ws(',', offered_on, part, number, state) FROM energy_exercise WHERE user_id = ?", String::class.java, owner,
    ).singleOrNull()

    private fun settings(): String = body(get("/api/energy/settings").andExpect { status { isOk() } })

    // ------------------------------------------------------------------------------------------------ the day and the answers' 200

    @Test
    fun `the answer that makes a day complete with a Lichaam of 25 offers one, the day serves it and matches the contract fixture`() {
        consent()
        storeKey()

        val saved = answer(lowBody)

        assertThat(saved).contains("\"complete\":true", "\"exercise\":{\"part\":\"BODY\",\"number\":1,\"state\":\"OFFERED\"}")
        assertThat(row()).isEqualTo("2026-12-07,BODY,1,OFFERED")
        val json = day()
        fixture("battery-exercise-offered.json", json)
        assertThat(json).contains("\"exercise\":{\"part\":\"BODY\",\"number\":1,\"state\":\"OFFERED\"}")
        assertThat(json).describedAs("the 200 of the PUT is the day's batteries object, `exercise` too").contains("\"batteries\":$saved")
    }

    @Test
    fun `a day without a low part or not complete leaves exercise out, and no existing key moves`() {
        consent()
        storeKey()

        assertThat(day()).doesNotContain("exercise")
        assertThat(answer(answers(listOf(3, 3, 3), listOf(3, 3, 3), listOf(3, 3, 3)))).doesNotContain("exercise")
        assertThat(day()).doesNotContain("exercise")
        assertThat(row()).isNull()
        assertThat(answer("""{"answers":{"BODY_STRENGTH":0}}""")).doesNotContain("exercise")
        assertThat(day()).describedAs("a read writes nothing").doesNotContain("exercise")
        assertThat(count("energy_exercise")).isZero()
    }

    @Test
    fun `opened with number 2 matches the contract fixture, and the 200 of the PUT is the batteries of today`() {
        consent()
        storeKey()
        answer(lowBody)

        val json = body(
            exercise("OPENED", "BODY", 2).andExpect {
                status { isOk() }
                jsonPath("$.exercise.state") { value("OPENED") }
                jsonPath("$.exercise.number") { value(2) }
            },
        )

        fixture("battery-exercise-put-200.json", json)
        val opened = day()
        fixture("battery-exercise-opened.json", opened)
        assertThat(opened).contains("\"batteries\":$json")
        assertThat(row()).isEqualTo("2026-12-07,BODY,2,OPENED")
    }

    @Test
    fun `two low parts serve the lowest, Gevoel of 17 over Hoofd of 25, and match the contract fixture`() {
        consent()
        storeKey()

        answer(answers(body = listOf(3, 3, 3), feeling = listOf(1, 0, 1), mind = listOf(1, 1, 1)))

        val json = day()
        fixture("battery-exercise-two.json", json)
        assertThat(json).contains("\"scores\":{\"BODY\":75,\"FEELING\":17,\"MIND\":25}", "\"exercise\":{\"part\":\"FEELING\",\"number\":1,\"state\":\"OFFERED\"}")
    }

    @Test
    fun `not now stays on the day as NOT_NOW and matches the contract fixture`() {
        consent()
        storeKey()
        answer(lowBody)

        exercise("NOT_NOW").andExpect { status { isOk() } }

        val json = day()
        fixture("battery-exercise-not-now.json", json)
        assertThat(json).contains("\"exercise\":{\"part\":\"BODY\",\"number\":1,\"state\":\"NOT_NOW\"}")
    }

    @Test
    fun `never switches the exercises off and stays on the day as NEVER, the undo switches them on, and both match the contract fixture`() {
        consent()
        storeKey()
        answer(lowBody)
        assertThat(settings()).contains("\"exercises\":true")

        exercise("NEVER").andExpect { status { isOk() } }

        assertThat(settings()).contains("\"exercises\":false")
        val json = day()
        fixture("battery-exercise-never.json", json)
        assertThat(json).contains("\"exercise\":{\"part\":\"BODY\",\"number\":1,\"state\":\"NEVER\"}")
        assertThat(row()).isEqualTo("2026-12-07,BODY,1,NEVER")

        exercise("OFFERED").andExpect { status { isOk() } }

        assertThat(settings()).contains("\"exercises\":true")
        assertThat(day()).contains("\"exercise\":{\"part\":\"BODY\",\"number\":1,\"state\":\"OFFERED\"}")
    }

    // ------------------------------------------------------------------------------------------------ the errors of the PUT

    @Test
    fun `a number that is not 1 to 4 is EXERCISE_INVALID number and matches the contract fixture, a part that is not served is 409 EXERCISE_GONE and matches too`() {
        consent()
        storeKey()
        answer(lowBody)

        val invalid = body(
            exercise("OPENED", "BODY", "\"2\"").andExpect {
                status { isBadRequest() }
                jsonPath("$.code") { value("EXERCISE_INVALID") }
                jsonPath("$.field") { value("number") }
            },
        )
        fixture("battery-exercise-put-invalid.json", invalid)

        val gone = body(
            exercise("OPENED", "MIND", 2).andExpect {
                status { isConflict() }
                jsonPath("$.code") { value("EXERCISE_GONE") }
            },
        )
        fixture("battery-exercise-gone.json", gone)
        assertThat(row()).describedAs("nothing was written").isEqualTo("2026-12-07,BODY,1,OFFERED")
        assertThat(invalid + gone).doesNotContain("MIND", "BODY", "OPENED")
    }

    @Test
    fun `the errors come in their order, and the date, state, part and number each name their field`() {
        put("/api/energy/exercise/$day", """[1]""").andExpect { status { isBadRequest() }; jsonPath("$.code") { value("INVALID_PARAMETER") } }
        put("/api/energy/exercise/$yesterday", """{"state":"X"}""").andExpect { status { isConflict() }; jsonPath("$.code") { value("ENERGY_CONSENT_REQUIRED") } }
        consent()
        storeKey()
        answer(lowBody)
        fun field(date: String, json: String, field: String) = put("/api/energy/exercise/$date", json).andExpect {
            status { isBadRequest() }
            jsonPath("$.code") { value("EXERCISE_INVALID") }
            jsonPath("$.field") { value(field) }
        }
        field(yesterday, """{"state":"X","part":"Y","number":9}""", "date")
        field("nope", """{"state":"OPENED","part":"BODY","number":1}""", "date")
        field(past, """{"state":"OPENED","part":"BODY","number":1}""", "date")
        field(day, """{"state":"X","part":"Y","number":9}""", "state")
        field(day, """{"part":"BODY","number":1}""", "state")
        field(day, """{"state":"OPENED","part":"Y","number":9}""", "part")
        field(day, """{"state":"OPENED","number":1}""", "part")
        for (number in listOf("0", "5", "-1", "\"2\"", "2.0", "null", "true")) field(day, """{"state":"OPENED","part":"BODY","number":$number}""", "number")
        field(day, """{"state":"NOT_NOW","part":"BODY"}""", "number")
        exercise("OPENED", "MIND", 1).andExpect { status { isConflict() }; jsonPath("$.code") { value("EXERCISE_GONE") } }
        assertThat(row()).isEqualTo("2026-12-07,BODY,1,OFFERED")
    }

    @Test
    fun `GONE when nothing is served, when the part differs and after the switch went off`() {
        consent()
        storeKey()
        exercise("OPENED").andExpect { status { isConflict() }; jsonPath("$.code") { value("EXERCISE_GONE") } }
        answer(lowBody)
        exercise("OPENED", "FEELING").andExpect { status { isConflict() }; jsonPath("$.code") { value("EXERCISE_GONE") } }

        put("/api/energy/settings", """{"exercises":false}""").andExpect { status { isOk() } }

        for (state in listOf("OPENED", "NOT_NOW", "NEVER", "OFFERED")) {
            exercise(state).andExpect { status { isConflict() }; jsonPath("$.code") { value("EXERCISE_GONE") } }
        }
        assertThat(day()).describedAs("nothing is served with the switch off").doesNotContain("exercise")
        assertThat(row()).describedAs("the row stays").isEqualTo("2026-12-07,BODY,1,OFFERED")
    }

    @Test
    fun `two PUTs of the same body give the same answer, and a late Niet nu after an opened one changes nothing`() {
        consent()
        storeKey()
        answer(lowBody)

        val first = body(exercise("OPENED", "BODY", 3).andExpect { status { isOk() } })
        val second = body(exercise("OPENED", "BODY", 3).andExpect { status { isOk() } })

        assertThat(second).isEqualTo(first)
        assertThat(body(exercise("NOT_NOW").andExpect { status { isOk() } })).describedAs("the last person to open it wins over a late Niet nu").isEqualTo(first)
        assertThat(row()).isEqualTo("2026-12-07,BODY,3,OPENED")
    }

    @Test
    fun `without the consent the PUT is 409 before any field is read, also after the wipe`() {
        consent()
        storeKey()
        answer(lowBody)

        mvc.delete("/api/energy") {
            header("Origin", ALLOWED_ORIGIN)
            contentType = MediaType.APPLICATION_JSON
        }.andExpect { status { isNoContent() } }

        assertThat(count("energy_exercise")).describedAs("the wipe removes the row").isZero()
        put("/api/energy/exercise/$yesterday", """{"state":"X"}""").andExpect { status { isConflict() }; jsonPath("$.code") { value("ENERGY_CONSENT_REQUIRED") } }
        consent()
        assertThat(settings()).describedAs("a wipe is a new start: the switch is on again").contains("\"exercises\":true")
        assertThat(count("energy_exercise")).isZero()
    }

    // ------------------------------------------------------------------------------------------------ the Energie write lock

    /**
     * A holder locks the person's `energy_settings` row; each call is submitted when Postgres shows the one before it blocked on a lock, so they queue in this
     * order, each in its own transaction. All must still wait when the holder lets go. Returns their answers (the status), in order.
     */
    private fun queued(vararg calls: () -> String): List<String> {
        val executor = Executors.newFixedThreadPool(calls.size)
        val holder = DriverManager.getConnection(postgres.url, postgres.user, postgres.secret)
        fun waiting(): Int = holder.createStatement().use { st ->
            st.executeQuery("SELECT count(*) FROM pg_stat_activity WHERE wait_event_type = 'Lock' AND datname = current_database()").use { rs ->
                rs.next()
                rs.getInt(1)
            }
        }
        try {
            holder.createStatement().use { it.execute("BEGIN") }
            holder.createStatement().use { it.executeQuery("SELECT user_id FROM energy_settings WHERE user_id = $owner FOR UPDATE").close() }
            val running = calls.mapIndexed { i, call ->
                val future = executor.submit<String> { call() }
                val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(20)
                while (waiting() < i + 1) {
                    check(System.nanoTime() < deadline) { "call ${i + 1} never queued on the lock" }
                    Thread.sleep(20)
                }
                future
            }
            assertThat(running.map { it.isDone }).describedAs("every call waits for the lock").containsOnly(false)
            holder.createStatement().use { it.execute("COMMIT") }
            return running.map { it.get(30, TimeUnit.SECONDS) }
        } finally {
            holder.close()
            executor.shutdownNow()
        }
    }

    private fun status(state: String): () -> String = { exercise(state).andReturn().response.status.toString() }

    private fun wipeCall(): String = mvc.delete("/api/energy") {
        header("Origin", ALLOWED_ORIGIN)
        contentType = MediaType.APPLICATION_JSON
    }.andReturn().response.status.toString()

    @Test
    fun `an exercise PUT queued on the lock before a wipe is answered 200 and the wipe leaves nothing`() {
        consent()
        storeKey()
        answer(lowBody)

        assertThat(queued(status("OPENED"), ::wipeCall)).containsExactly("200", "204")

        for (table in listOf("energy_exercise", "energy_battery_day", "energy_battery_answer", "energy_settings")) assertThat(count(table)).describedAs(table).isZero()
    }

    @Test
    fun `an exercise PUT queued on the lock behind a wipe is answered 409 and writes nothing`() {
        consent()
        storeKey()
        answer(lowBody)

        assertThat(queued(::wipeCall, status("OPENED"))).describedAs("the consent is read under the lock, after the wipe committed").containsExactly("204", "409")

        for (table in listOf("energy_exercise", "energy_battery_day", "energy_battery_answer", "energy_settings")) assertThat(count(table)).describedAs(table).isZero()
    }

    @Test
    fun `OPENED and NOT_NOW queued together end OPENED, in either order`() {
        for (order in listOf(listOf("OPENED", "NOT_NOW"), listOf("NOT_NOW", "OPENED"))) {
            clean()
            consent()
            storeKey()
            answer(lowBody)

            val answers = queued(*order.map { status(it) }.toTypedArray())

            assertThat(answers).describedAs("order $order").containsExactly("200", "200")
            assertThat(row()).describedAs("order $order").isEqualTo("2026-12-07,BODY,1,OPENED")
        }
    }

    // ------------------------------------------------------------------------------------------------ without a Garmin

    @Test
    fun `a day in the state NO_GARMIN carries the exercise too, the Energie check works without a Garmin`() {
        consent()

        val saved = answer(lowBody)

        val json = day()
        assertThat(json).contains("\"state\":\"NO_GARMIN\"", "\"exercise\":{\"part\":\"BODY\",\"number\":1,\"state\":\"OFFERED\"}")
        assertThat(json).contains("\"batteries\":$saved")
    }

    // ------------------------------------------------------------------------------------------------ other dates, the switch

    @Test
    fun `the day of yesterday and of a past date never hold exercise, and a save for yesterday does not touch the row`() {
        consent()
        storeKey()
        // 2026-12-06 is group A: other statements than today's; Lichaam 0, the others 100
        val saved = answer("""{"answers":{"BODY_STRENGTH":0,"BODY_WOKE_RESTED":0,"BODY_WALK":0,"FEELING_CALM":4,"FEELING_CONTACT":4,"FEELING_TOMORROW":4,"MIND_CLEAR":4,"MIND_STIMULI":4,"MIND_PLAN":4}}""", yesterday)

        assertThat(saved).doesNotContain("exercise")
        assertThat(day(yesterday)).doesNotContain("\"exercise\"")
        assertThat(row()).isNull()

        answer(lowBody)
        val before = row()
        answer("""{"answers":{"BODY_STRENGTH":4}}""", yesterday)
        assertThat(row()).isEqualTo(before)
        assertThat(day(yesterday)).doesNotContain("\"exercise\"")
        assertThat(day(past)).doesNotContain("\"exercise\"")
        assertThat(day()).contains("\"exercise\"")
    }

    @Test
    fun `a correction withdraws the offer and the day no longer serves it`() {
        consent()
        storeKey()
        answer(lowBody)

        val corrected = answer("""{"answers":{"BODY_STRENGTH":4,"BODY_AFTER_BREAK":4,"BODY_PAIN":4}}""")

        assertThat(corrected).doesNotContain("exercise")
        assertThat(day()).doesNotContain("exercise")
        assertThat(row()).describedAs("offered_on null: withdrawn, the part and the number stay").isEqualTo("BODY,1,OFFERED")
        assertThat(answer(lowBody)).describedAs("and the same answers again give the same one").contains("\"exercise\":{\"part\":\"BODY\",\"number\":1,\"state\":\"OFFERED\"}")
    }

    @Test
    fun `the settings carry exercises, an absent key keeps it, null or a non-boolean is ENERGY_SETTINGS_INVALID with the field`() {
        consent()
        assertThat(settings()).contains("\"exercises\":true")

        put("/api/energy/settings", """{"exercises":false}""").andExpect { status { isOk() }; jsonPath("$.exercises") { value(false) } }
        put("/api/energy/settings", """{"threshold":30}""").andExpect { status { isOk() }; jsonPath("$.exercises") { value(false) } }
        assertThat(settings()).contains("\"exercises\":false")
        for (bad in listOf("null", "\"false\"", "0")) {
            put("/api/energy/settings", """{"exercises":$bad}""").andExpect {
                status { isBadRequest() }
                jsonPath("$.code") { value("ENERGY_SETTINGS_INVALID") }
                jsonPath("$.field") { value("exercises") }
            }
        }
        put("/api/energy/settings", """{"exercises":true}""").andExpect { status { isOk() }; jsonPath("$.exercises") { value(true) } }
    }

    // ------------------------------------------------------------------------------------------------ nothing leaves

    @Test
    fun `no part, number or state is in a log line, with our own code at DEBUG`() {
        val appender = ListAppender<ILoggingEvent>().apply { start() }
        val root = LoggerFactory.getLogger(Logger.ROOT_LOGGER_NAME) as Logger
        val ours = LoggerFactory.getLogger("dev.opencoach") as Logger
        val springWeb = LoggerFactory.getLogger("org.springframework.web") as Logger
        val previousOurs = ours.level
        val previousSpringWeb = springWeb.level
        ours.level = Level.DEBUG
        springWeb.level = Level.INFO
        root.addAppender(appender)
        try {
            ours.debug("canary")
            consent()
            storeKey()
            answer(lowBody)
            exercise("OPENED", "BODY", 2).andExpect { status { isOk() } }
            exercise("OPENED", "MIND", 2).andExpect { status { isConflict() } }
            exercise("OPENED", "BODY", 9).andExpect { status { isBadRequest() } }
            exercise("NEVER").andExpect { status { isOk() } }
            exercise("OFFERED").andExpect { status { isOk() } }
            put("/api/energy/settings", """{"exercises":"geheim"}""").andExpect { status { isBadRequest() } }
            day()
        } finally {
            root.detachAppender(appender)
            ours.level = previousOurs
            springWeb.level = previousSpringWeb
        }

        val lines = appender.list.filter { it.formattedMessage != "canary" }
        assertThat(appender.list.map { it.formattedMessage }).describedAs("the capture works at DEBUG (canary)").contains("canary")
        assertThat(lines.map { it.formattedMessage }).describedAs("our code logs nothing on these paths").isEmpty()
        assertThat(ExerciseResponse("BODY", 2, "OPENED").toString()).isEqualTo("ExerciseResponse(redacted)")
    }

    private companion object {
        val FIXTURES_0035: Path = Path.of("../../docs/adr/0035-fixtures")
    }
}
