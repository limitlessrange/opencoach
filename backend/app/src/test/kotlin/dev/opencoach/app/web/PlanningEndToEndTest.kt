package dev.opencoach.app.web

import dev.opencoach.app.support.MutableClock
import com.jayway.jsonpath.JsonPath
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.time.Instant

/**
 * ADR 0051 step 1 (issue #332) on real Postgres: the `planning` key of `GET /api/functions`, `PUT /api/functions/planning` and
 * `PUT /api/functions/planning/asked`, every 400, the questions' once-rule on the server's clock, and the contract fixtures in
 * `docs/adr/0051-fixtures/` (`GARMINCOACH_WRITE_FIXTURES=1` writes them). The demo 403 is in `DemoEndToEndTest`. Step 2 (issue #333) adds `paused`; the
 * Sunday message itself is in `SundayMessageEndToEndTest`.
 */
class PlanningEndToEndTest : OnboardingWebTestBase() {
    // The base clock stands on Saturday 2026-12-05 09:14 UTC; its Friday is the 4th and the next Sunday the 6th.
    private val saturday = NOW
    private val wednesday = Instant.parse("2026-12-09T10:00:00Z")
    private val tuesday = Instant.parse("2026-12-08T10:00:00Z")

    /** The base class restores the bootstrap owner after this (it inserts the row again): nothing of this class's answers leaks into the next one. */
    @org.junit.jupiter.api.AfterEach
    fun forgetAnswers() {
        db.execute("DELETE FROM user_functions")
    }

    private fun at(now: Instant) {
        (clock as MutableClock).now = now
    }

    private fun setupDone(daysBeforeSaturday: Long = 20) {
        db.update(
            "INSERT INTO user_onboarding (user_id, step, completed_at, completed_via, updated_at) VALUES (?, 'COACH', ?::timestamptz, 'DONE', now())",
            owner, saturday.minusSeconds(daysBeforeSaturday * 86_400).toString(),
        )
    }

    private fun functions(): String = body(get("/api/functions").andExpect { status { isOk() } })

    private fun planningRow() = db.queryForMap("SELECT planning_on, planning_chosen_at, planning_asked_on, week_on, week_chosen FROM user_functions WHERE user_id = ?", owner)

    private fun assert400(path: String, body: String?) {
        val result = put(path, body).andExpect { status { isBadRequest() } }.andReturn().response
        assertThat(result.contentAsString).describedAs("$path $body").contains("\"code\":\"INVALID_PARAMETER\"")
        assertThat(count("user_functions")).describedAs("a refused call fixes nothing").isZero()
    }

    // ------------------------------------------------------------------------------------------------ the view and the fixtures

    @Test
    fun `an unanswered person in the weekend, after the setup, is asked once and the answer carries the date of the next Sunday`() {
        storeKey()
        setupDone()

        val json = functions()

        assertFixture("functions-planning-ask.json", json, FIXTURES_0051)
        assertThat(json).contains("\"planning\":{\"on\":false,\"chosen\":false,\"ask\":true,\"nextOn\":\"2026-12-06\",\"paused\":false}")
        assertThat(count("user_functions")).describedAs("a GET never writes").isZero()
    }

    @Test
    fun `on a weekday nobody is asked`() {
        storeKey()
        setupDone()
        at(wednesday)

        val json = functions()

        assertFixture("functions-planning-never.json", json, FIXTURES_0051)
        assertThat(json).contains("\"planning\":{\"on\":false,\"chosen\":false,\"ask\":false,\"nextOn\":\"2026-12-13\",\"paused\":false}")
    }

    @Test
    fun `yes is stored with its time and ends the question, the counts and the coach lists stay as they were`() {
        storeKey()
        setupDone()
        val before = functions()

        val answer = body(put("/api/functions/planning", """{"on":true}""").andExpect { status { isOk() } })

        assertFixture("functions-planning-yes.json", answer, FIXTURES_0051)
        assertThat(answer).contains("\"planning\":{\"on\":true,\"chosen\":true,\"ask\":false,\"nextOn\":\"2026-12-06\",\"paused\":false}")
        assertThat(functions()).isEqualTo(answer)
        assertThat(planningRow()).containsEntry("planning_on", true)
        assertThat(db.queryForObject("SELECT planning_chosen_at = ?::timestamptz FROM user_functions WHERE user_id = ?", Boolean::class.java, saturday.toString(), owner)).isTrue()
        for (key in listOf("onCount", "onCountAll", "coachOff", "coachSends")) {
            assertThat(JsonPath.read<Any>(answer, "$.$key")).describedAs("$key is not changed by help (H3)").isEqualTo(JsonPath.read<Any>(before, "$.$key"))
        }
        assertThat(JsonPath.read<Any>(answer, "$.coach")).isEqualTo(JsonPath.read<Any>(before, "$.coach"))
    }

    @Test
    fun `no is stored as an answer too and ends the question`() {
        storeKey()
        setupDone()

        val answer = body(put("/api/functions/planning", """{"on":false}""").andExpect { status { isOk() } })

        assertFixture("functions-planning-no.json", answer, FIXTURES_0051)
        assertThat(answer).contains("\"planning\":{\"on\":false,\"chosen\":true,\"ask\":false,\"nextOn\":\"2026-12-06\",\"paused\":false}")
        assertThat(planningRow()["planning_chosen_at"]).isNotNull()
    }

    @Test
    fun `yes stored while Weekplan is off is still shown as stored and Weekplan says off`() {
        storeKey()
        setupDone()
        put("/api/functions/planning", """{"on":true}""").andExpect { status { isOk() } }

        val json = body(put("/api/functions/week", """{"on":false}""").andExpect { status { isOk() } })

        assertFixture("functions-planning-week-off.json", json, FIXTURES_0051)
        assertThat(json).contains("\"week\":{\"on\":false,\"why\":null}", "\"planning\":{\"on\":true,\"chosen\":true,\"ask\":false,")
        assertThat(planningRow()).containsEntry("planning_on", true)
    }

    @Test
    fun `after three ignored proposals the switch says paused until a new yes, and says nothing while help is off`() {
        storeKey()
        setupDone()
        put("/api/functions/planning", """{"on":true}""").andExpect { status { isOk() } }
        db.update("UPDATE user_functions SET planning_paused_at = ?::timestamptz WHERE user_id = ?", saturday.toString(), owner)

        val paused = functions()

        assertFixture("functions-planning-paused.json", paused, FIXTURES_0051)
        assertThat(paused).contains("\"planning\":{\"on\":true,\"chosen\":true,\"ask\":false,\"nextOn\":\"2026-12-06\",\"paused\":true}")

        val off = body(put("/api/functions/planning", """{"on":false}""").andExpect { status { isOk() } })
        assertThat(off).describedAs("off is off, not paused").contains("\"paused\":false")
        val again = body(put("/api/functions/planning", """{"on":true}""").andExpect { status { isOk() } })
        assertThat(again).describedAs("a new yes starts again (H20)").contains("\"on\":true,", "\"paused\":false")
        assertThat(db.queryForObject("SELECT planning_paused_at IS NULL FROM user_functions WHERE user_id = ?", Boolean::class.java, owner)).isTrue()
    }

    // ------------------------------------------------------------------------------------------------ the writes

    @Test
    fun `yes while Weekplan is off turns Weekplan on and marks it chosen in the same call, no changes nothing else`() {
        storeKey()
        put("/api/functions/week", """{"on":false}""").andExpect { status { isOk() } }
        put("/api/functions/food", """{"on":false}""").andExpect { status { isOk() } }

        val json = body(put("/api/functions/planning", """{"on":true}""").andExpect { status { isOk() } })

        assertThat(json).contains("\"week\":{\"on\":true,\"why\":null}", "\"food\":{\"on\":false")
        assertThat(planningRow()).containsEntry("week_on", true).containsEntry("week_chosen", true).containsEntry("planning_on", true)

        put("/api/functions/week", """{"on":false}""").andExpect { status { isOk() } }
        put("/api/functions/planning", """{"on":false}""").andExpect { status { isOk() } }
        assertThat(planningRow()).describedAs("no leaves Weekplan as it was").containsEntry("week_on", false).containsEntry("planning_on", false)
    }

    @Test
    fun `the answer and its time are renewed by every answer, a second device's answer wins`() {
        storeKey()
        put("/api/functions/planning", """{"on":true}""").andExpect { status { isOk() } }
        at(saturday.plusSeconds(3600))
        put("/api/functions/planning", """{"on":true}""").andExpect { status { isOk() } }
        assertThat(db.queryForObject("SELECT planning_chosen_at = ?::timestamptz FROM user_functions WHERE user_id = ?", Boolean::class.java, saturday.plusSeconds(3600).toString(), owner))
            .describedAs("the same value renews the time").isTrue()

        at(saturday.plusSeconds(7200))
        val last = body(put("/api/functions/planning", """{"on":false}""").andExpect { status { isOk() } })
        assertThat(last).contains("\"planning\":{\"on\":false,\"chosen\":true,")
        assertThat(planningRow()).containsEntry("planning_on", false)
    }

    @Test
    fun `on missing or not a boolean, or a body that is no object, is 400 INVALID_PARAMETER and fixes nothing`() {
        for (body in listOf("{}", """{"on":"true"}""", """{"on":1}""", """{"on":null}""", "[]", "true", null)) assert400("/api/functions/planning", body)
    }

    @Test
    fun `friday missing, not a date or not a Friday is 400 INVALID_PARAMETER and fixes nothing`() {
        for (body in listOf("{}", """{"friday":null}""", """{"friday":"soon"}""", """{"friday":"2026-13-01"}""", """{"friday":"2026-12-05"}""", """{"friday":"2026-12-07"}""", """{"friday":20261204}""", "[]", null)) {
            assert400("/api/functions/planning/asked", body)
        }
    }

    @Test
    fun `a report of this weekend's Friday is stored once, keeps the question that weekend, and is 200 for every other case`() {
        storeKey()
        setupDone()

        val first = body(put("/api/functions/planning/asked", """{"friday":"2026-12-04"}""").andExpect { status { isOk() } })
        assertThat(first).contains("\"planning\":{\"on\":false,\"chosen\":false,\"ask\":true,")
        assertThat(planningRow()["planning_asked_on"].toString()).isEqualTo("2026-12-04")

        put("/api/functions/planning/asked", """{"friday":"2026-11-27"}""").andExpect { status { isOk() } }
        assertThat(planningRow()["planning_asked_on"].toString()).describedAs("the first report wins").isEqualTo("2026-12-04")

        at(Instant.parse("2026-12-12T10:00:00Z"))
        assertThat(functions()).describedAs("the next weekend: never twice").contains("\"ask\":false")
    }

    @Test
    fun `a report on a Tuesday for last Friday is stored`() {
        storeKey()
        setupDone()
        at(tuesday)

        put("/api/functions/planning/asked", """{"friday":"2026-12-04"}""").andExpect { status { isOk() } }

        assertThat(planningRow()["planning_asked_on"].toString()).isEqualTo("2026-12-04")
        at(Instant.parse("2026-12-11T20:00:00Z"))
        assertThat(functions()).describedAs("the next Friday: the question never comes again").contains("\"ask\":false")
    }

    @Test
    fun `a report for a future Friday, or after an answer changes nothing and answers 200`() {
        storeKey()
        setupDone()
        at(tuesday)
        val future = body(put("/api/functions/planning/asked", """{"friday":"2026-12-11"}""").andExpect { status { isOk() } })
        assertThat(count("user_functions")).describedAs("a Friday that has not come changes nothing, not even a row (H8)").isZero()
        assertThat(future).contains("\"planning\":")

        at(saturday)
        put("/api/functions/planning", """{"on":false}""").andExpect { status { isOk() } }
        put("/api/functions/planning/asked", """{"friday":"2026-12-04"}""").andExpect { status { isOk() } }
        assertThat(planningRow()["planning_asked_on"]).describedAs("after an answer").isNull()
    }

    @Test
    fun `a report while the setup is not done changes nothing and makes no row`() {
        storeKey()
        // no user_onboarding row at all, then one that is not completed
        put("/api/functions/planning/asked", """{"friday":"2026-12-04"}""").andExpect { status { isOk() } }
        assertThat(count("user_functions")).isZero()
        db.update("INSERT INTO user_onboarding (user_id, step, completed_at, completed_via, updated_at) VALUES (?, 'COACH', NULL, NULL, now())", owner)
        put("/api/functions/planning/asked", """{"friday":"2026-12-04"}""").andExpect { status { isOk() } }
        assertThat(count("user_functions")).describedAs("setup unfinished").isZero()
    }

    @Test
    fun `two answers at the same moment, yes and no, for a person without a row leave one row and one of the two orders`() {
        storeKey()
        setupDone()
        val pool = java.util.concurrent.Executors.newFixedThreadPool(2)
        try {
            val results = pool.invokeAll(
                listOf(true, false).map { on -> java.util.concurrent.Callable { put("/api/functions/planning", """{"on":$on}""").andReturn().response.status } },
            ).map { it.get() }
            assertThat(results).containsExactly(200, 200)
        } finally {
            pool.shutdownNow()
        }
        assertThat(count("user_functions")).isEqualTo(1)
        val row = planningRow()
        assertThat(row["planning_chosen_at"]).describedAs("answered").isNotNull()
        // yes then no, or no then yes: Weekplan stays on in both (yes turns it on, no changes nothing)
        assertThat(row["week_on"]).isEqualTo(true)
    }

    @Test
    fun `two reports with different Fridays at the same moment store one of them`() {
        storeKey()
        setupDone()
        at(Instant.parse("2026-12-12T10:00:00Z")) // Saturday: both Fridays are this or an earlier weekend's
        val pool = java.util.concurrent.Executors.newFixedThreadPool(2)
        try {
            val results = pool.invokeAll(
                listOf("2026-12-11", "2026-12-04").map { friday ->
                    java.util.concurrent.Callable { put("/api/functions/planning/asked", """{"friday":"$friday"}""").andReturn().response.status }
                },
            ).map { it.get() }
            assertThat(results).containsExactly(200, 200)
        } finally {
            pool.shutdownNow()
        }
        assertThat(count("user_functions")).isEqualTo(1)
        assertThat(planningRow()["planning_asked_on"].toString()).isIn("2026-12-11", "2026-12-04")
    }

    @Test
    fun `an answer on another device ends the question everywhere at the next read, also when the report comes later`() {
        storeKey()
        setupDone()
        assertThat(functions()).contains("\"ask\":true") // device one reads it
        put("/api/functions/planning", """{"on":true}""").andExpect { status { isOk() } } // device two answers
        val late = body(put("/api/functions/planning/asked", """{"friday":"2026-12-04"}""").andExpect { status { isOk() } }) // device one's report arrives
        assertThat(late).contains("\"on\":true,\"chosen\":true,\"ask\":false")
        assertThat(planningRow()["planning_asked_on"]).isNull()
    }

    @Test
    fun `the setup must be at least seven local days old and Weekplan on for the question`() {
        storeKey()
        setupDone(daysBeforeSaturday = 6)
        assertThat(functions()).describedAs("day 6").contains("\"ask\":false")
        db.update("UPDATE user_onboarding SET completed_at = ?::timestamptz WHERE user_id = ?", saturday.minusSeconds(7 * 86_400).toString(), owner)
        assertThat(functions()).describedAs("day 7").contains("\"ask\":true")
        put("/api/functions/week", """{"on":false}""").andExpect { status { isOk() } }
        assertThat(functions()).describedAs("Weekplan off").contains("\"ask\":false")
    }
}
