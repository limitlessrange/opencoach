package dev.opencoach.app.web

import dev.opencoach.app.support.ALLOWED_ORIGIN
import dev.opencoach.app.support.LogMessages
import dev.opencoach.app.support.truncateData
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.springframework.boot.test.system.CapturedOutput
import org.springframework.boot.test.system.OutputCaptureExtension
import org.springframework.test.context.TestPropertySource
import org.springframework.test.web.servlet.ResultActionsDsl
import org.springframework.test.web.servlet.delete

/**
 * ADR 0033 sections 5.4 and 9 on real Postgres: `GET/PUT/DELETE /api/food/body`, `targetNeeds` (BODY, WEIGHT, null), the BODY target of
 * `GET /api/food`, `BODY_INVALID` per field and `BODY_UNDER_18` in the check order, and section 7: no body value in a problem, a log line or
 * the stored target. The owner starts without a key (mode PENDING) and with the bootstrap's functions (all on).
 */
@ExtendWith(OutputCaptureExtension::class)
@TestPropertySource(properties = ["logging.level.dev.opencoach=DEBUG", "logging.level.org.springframework.web=DEBUG"]) // MVC then logs each body it read, the check below needs lines to read
class BodyTargetEndToEndTest : OnboardingWebTestBase() {

    @BeforeEach
    fun emptyBodyAndTargets() {
        db.truncateData(listOf("body_profile", "food_target_day", "food_entry", "manual_weigh_in"), options = "CASCADE")
    }

    private fun food(): String = body(get("/api/food").andExpect { status { isOk() } })

    private fun putBody(json: String): ResultActionsDsl = put("/api/food/body", json)

    private fun deleteBody(): ResultActionsDsl = mvc.delete("/api/food/body") { header("Origin", ALLOWED_ORIGIN) }

    private fun bodyRows(): Int = count("body_profile")

    // ------------------------------------------------------------------------------------------------ targetNeeds and the BODY target

    @Test
    fun `without body data the food day has no target and needs BODY, and GET body is null`() {
        val json = food()

        assertThat(json).contains("\"target\":null", "\"remaining\":null", "\"targetNeeds\":\"BODY\"")
        assertFixture("food-target-needs-body.json", json)
        get("/api/food/body").andExpect {
            status { isOk() }
            content { json("""{"body":null}""", org.springframework.test.json.JsonCompareMode.STRICT) }
        }
    }

    @Test
    fun `mode NONE needs BODY too, a connected user without E_g is not asked for it`() {
        put("/api/functions/garmin", """{"answer":"NO"}""").andExpect { status { isOk() } }
        assertThat(food()).contains("\"targetNeeds\":\"BODY\"")

        storeKey()
        assertThat(food()).contains("\"target\":null", "\"targetNeeds\":null")
    }

    @Test
    fun `body data without a weigh-in of the last 30 days needs WEIGHT, a weigh-in of 30 days ago gives the BODY target`() {
        putBody("""{"heightCm":178,"birthYear":1988,"sex":"UNSAID","activity":"SITTING"}""").andExpect { status { isOk() } }
        val needsWeight = food()
        assertThat(needsWeight).contains("\"target\":null", "\"targetNeeds\":\"WEIGHT\"")
        assertFixture("food-target-needs-weight.json", needsWeight)

        weighInDaysAgo(31)
        assertThat(food()).contains("\"target\":null", "\"targetNeeds\":\"WEIGHT\"")

        weighInDaysAgo(30)
        // W = 80 kg, A = 2026 - 1988 = 38: RMR = 800 + 1112.5 - 190 - 78 = 1644.5; E_b = 1.3 * RMR = 2137.85 -> 2140 (HOLD); protein 1.8 * 80 = 144.
        assertThat(food()).contains("\"target\":{\"kcal\":2140,\"proteinG\":144,\"source\":\"BODY\",\"expenditureKcal\":2138,", "\"targetNeeds\":null")
        assertThat(db.queryForObject("SELECT source FROM food_target_day WHERE user_id = ? AND calendar_date = ?", String::class.java, owner, today))
            .isEqualTo("BODY")
        assertThat(body(get("/api/food/target/history?weeks=1"))).contains("\"source\":\"BODY\",\"targetKcal\":2140")
    }

    @Test
    fun `without a Garmin a manual weigh-in and body data give the BODY target, and deleting the weigh-in needs WEIGHT again`() {
        // The main path of a person without a Garmin (ADR 0033 sections 5.3 and 5.4): no Garmin weigh-in at all, the weight entered by hand.
        put("/api/functions/garmin", """{"answer":"NO"}""").andExpect { status { isOk() } }
        put("/api/weight/manual/$today", """{"kg":80.0}""").andExpect { status { isOk() } }
        putBody("""{"heightCm":178,"birthYear":1988,"sex":"UNSAID","activity":"SITTING"}""").andExpect { status { isOk() } }

        // W = 80 kg from the manual weigh-in alone: the same numbers as a Garmin weigh-in of 80 kg.
        assertThat(food()).contains("\"target\":{\"kcal\":2140,\"proteinG\":144,\"source\":\"BODY\",", "\"targetNeeds\":null")
        assertThat(count("weight_entry")).isZero()

        mvc.delete("/api/weight/manual/$today") { header("Origin", ALLOWED_ORIGIN) }.andExpect { status { isNoContent() } }

        assertThat(food()).contains("\"target\":null", "\"targetNeeds\":\"WEIGHT\"")
    }

    @Test
    fun `the contract fixtures of a food day with a BODY target and of the body data`() {
        weighInDaysAgo(0)
        val saved = body(putBody("""{"heightCm":178,"birthYear":1988,"sex":"UNSAID","activity":"SITTING","unknown":"ignored"}""").andExpect { status { isOk() } })

        assertFixture("food-body.json", saved)
        assertFixture("food-body.json", body(get("/api/food/body")))
        val json = food()
        assertFixture("food-body-target.json", json)
        assertThat(json).contains("\"source\":\"BODY\"", "\"floorApplied\":false", "\"floorBasis\":\"BODY\"", "\"targetNeeds\":null")
    }

    @Test
    fun `a LOSE pace under the resting expenditure is lifted to the RMR floor`() {
        weighInDaysAgo(0)
        db.update(
            "INSERT INTO coach_profile (user_id, enabled, weight_direction, weight_pace_kg_per_week, updated_at) VALUES (?, false, 'LOSE', 0.75, now())", owner,
        )
        putBody("""{"heightCm":178,"birthYear":1988,"sex":"UNSAID","activity":"SITTING"}""").andExpect { status { isOk() } }

        // 2137.85 - 825 = 1312.85 -> 1310, under ceil(RMR 1644.5) = 1645
        assertThat(food()).contains("\"kcal\":1645,", "\"source\":\"BODY\"", "\"floorApplied\":true")
    }

    @Test
    fun `body data is allowed in every mode and a connected user without E_g gets the BODY target until Garmin has 4 of 7 days`() {
        storeKey()
        weighInDaysAgo(0)
        putBody("""{"heightCm":178,"birthYear":1988,"sex":"MALE","activity":"STANDING"}""").andExpect { status { isOk() } }
        assertThat(food()).contains("\"source\":\"BODY\"")

        for (back in 1L..4L) {
            db.update(
                "INSERT INTO daily_summary (user_id, calendar_date, total_kcal, bmr_kcal, raw, synced_at) VALUES (?, ?, 2900, 1700, '{}', now())",
                owner, today.minusDays(back),
            )
        }
        assertThat(food()).contains("\"target\":{\"kcal\":2900,", "\"source\":\"GARMIN\"", "\"targetNeeds\":null")
    }

    @Test
    fun `delete removes the row, the target is gone and needs BODY again, and a second delete is still 204`() {
        weighInDaysAgo(0)
        putBody("""{"heightCm":178,"birthYear":1988,"sex":"FEMALE","activity":"HEAVY"}""").andExpect { status { isOk() } }
        assertThat(food()).contains("\"source\":\"BODY\"")

        deleteBody().andExpect { status { isNoContent() } }
        deleteBody().andExpect { status { isNoContent() } }

        assertThat(bodyRows()).isZero()
        get("/api/food/body").andExpect { jsonPath("$.body") { value(null) } }
        assertThat(food()).contains("\"target\":null", "\"targetNeeds\":\"BODY\"")
    }

    // ------------------------------------------------------------------------------------------------ the 400s and their order

    @Test
    fun `under 18 is refused with BODY_UNDER_18, nothing is stored and logging still works`() {
        weighInDaysAgo(0)
        val refused = body(
            putBody("""{"heightCm":170,"birthYear":2010,"sex":"FEMALE","activity":"SITTING"}""").andExpect {
                status { isBadRequest() }
                jsonPath("$.code") { value("BODY_UNDER_18") }
            },
        )

        assertThat(refused).doesNotContain("2010", "170")
        assertThat(bodyRows()).isZero()
        assertThat(food()).contains("\"target\":null", "\"targetNeeds\":\"BODY\"")
        post("/api/food/entries", """{"date":"$today","slot":"LUNCH","source":"QUICK","name":"Soep","amount":1,"unit":"serving","kcal":300}""")
            .andExpect { status { isCreated() } }
    }

    @Test
    fun `each field is BODY_INVALID with its name, checked in order, before the age, and the value is never echoed`() {
        fun field(json: String): String {
            val problem = body(putBody(json).andExpect { status { isBadRequest() }; jsonPath("$.code") { value("BODY_INVALID") } })
            assertThat(problem).doesNotContain("219", "1911", "\"LYING\"", "TALL")
            return Regex("\"field\":\"(\\w+)\"").find(problem)?.groupValues?.get(1) ?: "none"
        }

        assertThat(field("""{"heightCm":"TALL","birthYear":1988,"sex":"UNSAID","activity":"SITTING"}""")).isEqualTo("heightCm")
        assertThat(field("""{"heightCm":119,"birthYear":1988,"sex":"UNSAID","activity":"SITTING"}""")).isEqualTo("heightCm")
        assertThat(field("""{"heightCm":178.5,"birthYear":1988,"sex":"UNSAID","activity":"SITTING"}""")).isEqualTo("heightCm")
        assertThat(field("""{"birthYear":1988,"sex":"UNSAID","activity":"SITTING"}""")).isEqualTo("heightCm")
        assertThat(field("""{"heightCm":219,"birthYear":1911,"sex":"UNSAID","activity":"SITTING"}""")).isEqualTo("birthYear")
        assertThat(field("""{"heightCm":219,"birthYear":2030,"sex":"UNSAID","activity":"SITTING"}""")).isEqualTo("birthYear")
        assertThat(field("""{"heightCm":219,"birthYear":1988,"sex":null,"activity":"SITTING"}""")).isEqualTo("sex")
        assertThat(field("""{"heightCm":219,"birthYear":1988,"sex":"UNSAID","activity":"LYING"}""")).isEqualTo("activity")
        assertThat(field("""{"heightCm":219,"birthYear":1988,"sex":"UNSAID"}""")).isEqualTo("activity")
        // A minor with a missing activity: the field first, the refusal only for an otherwise valid form.
        assertThat(field("""{"heightCm":219,"birthYear":2015,"sex":"UNSAID"}""")).isEqualTo("activity")
        // 178.0 is a whole number.
        putBody("""{"heightCm":178.0,"birthYear":1988,"sex":"UNSAID","activity":"SITTING"}""").andExpect { status { isOk() }; jsonPath("$.body.heightCm") { value(178) } }
    }

    @Test
    fun `a body that is not a JSON object is INVALID_PARAMETER, unreadable JSON INVALID_FORMAT, and nothing is stored`() {
        putBody("""[178, 1988]""").andExpect { status { isBadRequest() }; jsonPath("$.code") { value("INVALID_PARAMETER") } }
        putBody("""{"heightCm":""").andExpect { status { isBadRequest() }; jsonPath("$.code") { value("INVALID_FORMAT") } }

        assertThat(bodyRows()).isZero()
    }

    @Test
    fun `a second PUT replaces the row`() {
        putBody("""{"heightCm":178,"birthYear":1988,"sex":"UNSAID","activity":"SITTING"}""").andExpect { status { isOk() } }
        putBody("""{"heightCm":181,"birthYear":1990,"sex":"MALE","activity":"HEAVY"}""").andExpect { status { isOk() } }

        assertThat(bodyRows()).isEqualTo(1)
        get("/api/food/body").andExpect {
            jsonPath("$.body.heightCm") { value(181) }
            jsonPath("$.body.birthYear") { value(1990) }
            jsonPath("$.body.sex") { value("MALE") }
            jsonPath("$.body.activity") { value("HEAVY") }
        }
    }

    // ------------------------------------------------------------------------------------------------ ADR 0022 F37: burned next to eaten

    private fun ate(date: String, kcal: Int) = db.update(
        "INSERT INTO food_entry (user_id, calendar_date, slot, source, name, kcal, created_at, updated_at) VALUES (?, ?::date, 'LUNCH', 'QUICK', 'Lunch', ?, now(), now())",
        owner, date, kcal,
    )

    private fun burnedBy(date: String, total: Double, bmr: Double?) = db.update(
        "INSERT INTO daily_summary (user_id, calendar_date, raw, synced_at, total_kcal, bmr_kcal) VALUES (?, ?::date, '{}', now(), ?, ?)",
        owner, date, total, bmr,
    )

    /**
     * Today is Saturday 2026-12-05, `weeks=2` runs Sunday 11-22 to today: the ISO weeks of Monday 11-23 (full) and 11-30 (running).
     * 11-22 has no Monday after it in the range, 11-28 has no Garmin value, 11-27 is eaten too little (incomplete), 11-29 has no log.
     */
    private fun seedBurnedAndEaten() {
        (22..30).forEach { burnedBy("2026-11-$it", 2600.0, 1700.0) }
        (1..5).forEach { burnedBy("2026-12-0$it", 2600.0, if (it == 3) null else 1700.0) }
        db.update("DELETE FROM daily_summary WHERE calendar_date = '2026-11-28'")
        listOf(23, 24, 25, 26).forEach { ate("2026-11-$it", 2400) }
        ate("2026-11-27", 900)
        ate("2026-11-28", 2400)
        ate("2026-11-30", 2700)
        ate("2026-12-01", 2500)
        ate("2026-12-02", 2600)
        ate("2026-12-05", 800)
    }

    @Test
    fun `the history sends what a connected person burned next to what they ate, per day and per week`() {
        storeKey()
        seedBurnedAndEaten()

        val json = body(get("/api/food/target/history?weeks=2").andExpect { status { isOk() } })
        val read = com.jayway.jsonpath.JsonPath.parse(json)
        fun day(date: String, field: String): Any? = read.read<List<Any?>>("$.days[?(@.date=='$date')].$field").single()

        assertThat(listOf("burnedKcal", "burnedRestingKcal", "burnedActiveKcal", "balanceKcal").map { day("2026-11-24", it) }).containsExactly(2600, 1700, 900, -200)
        assertThat(listOf("burnedKcal", "burnedRestingKcal", "burnedActiveKcal", "balanceKcal").map { day("2026-11-22", it) }).containsExactly(2600, 1700, 900, null)
        assertThat(day("2026-11-27", "burnedKcal")).isEqualTo(2600)
        assertThat(day("2026-11-27", "balanceKcal")).describedAs("eaten 900: an incomplete day").isNull()
        assertThat(day("2026-11-28", "burnedKcal")).describedAs("no Garmin value").isNull()
        assertThat(day("2026-11-28", "balanceKcal")).isNull()
        assertThat(day("2026-11-29", "balanceKcal")).describedAs("nothing eaten").isNull()
        assertThat(listOf("burnedKcal", "burnedRestingKcal", "burnedActiveKcal").map { day("2026-12-03", it) }).describedAs("no resting value").containsExactly(2600, null, null)
        assertThat(day("2026-11-30", "balanceKcal")).isEqualTo(100)
        assertThat(listOf("burnedKcal", "balanceKcal").map { day("2026-12-05", it) }).describedAs("today").containsExactly(2600, null)
        assertThat(read.read<Any>("$.weeks")).isEqualTo(
            listOf(
                mapOf("from" to "2026-11-23", "countedDays" to 4, "meanBalanceKcal" to -200),
                mapOf("from" to "2026-11-30", "countedDays" to 3, "meanBalanceKcal" to null),
            ),
        )
    }

    @Test
    fun `a hard training day eaten 1760 of 4085 burned is complete, has its difference and counts in the week's mean (ADR 0022 F38)`() {
        storeKey()
        seedBurnedAndEaten()
        // a usual burn of 2600 from the 28 days before 11-25 (11-22 to 11-24 are seeded; these are the days before them)
        (1..21).forEach { burnedBy("2026-11-%02d".format(it), 2600.0, 1700.0) }
        db.update("UPDATE daily_summary SET total_kcal = 4085 WHERE calendar_date = '2026-11-25'")
        db.update("DELETE FROM food_entry WHERE calendar_date = '2026-11-25'")
        ate("2026-11-25", 1760)

        val json = body(get("/api/food/target/history?weeks=2").andExpect { status { isOk() } })
        val read = com.jayway.jsonpath.JsonPath.parse(json)
        fun day(date: String, field: String): Any? = read.read<List<Any?>>("$.days[?(@.date=='$date')].$field").single()

        assertThat(listOf("complete", "logStatus", "burnedKcal", "balanceKcal").map { day("2026-11-25", it) }).containsExactly(true, "ENOUGH", 4085, 1760 - 4085)
        assertThat(day("2026-11-27", "logStatus")).describedAs("900 of 2600 burned: under half").isEqualTo("LOW")
        // 23, 24, 26: -200 each, 25: -2325 -> 4 counted days, -2925 / 4 = -731.25 -> -730
        assertThat(read.read<List<Map<String, Any?>>>("$.weeks")[0]).isEqualTo(mapOf("from" to "2026-11-23", "countedDays" to 4, "meanBalanceKcal" to -730))
    }

    @Test
    fun `a person without a Garmin gets no burned numbers and no weeks, and the rest of the history as before`() {
        put("/api/functions/garmin", """{"answer":"NO"}""").andExpect { status { isOk() } }
        seedBurnedAndEaten()

        val json = body(get("/api/food/target/history?weeks=2").andExpect { status { isOk() } })
        val read = com.jayway.jsonpath.JsonPath.parse(json)

        assertThat(read.read<List<Any?>>("$.days[*].burnedKcal")).hasSize(14).containsOnlyNulls()
        assertThat(read.read<List<Any?>>("$.days[*].burnedRestingKcal")).containsOnlyNulls()
        assertThat(read.read<List<Any?>>("$.days[*].burnedActiveKcal")).containsOnlyNulls()
        assertThat(read.read<List<Any?>>("$.days[*].balanceKcal")).containsOnlyNulls()
        assertThat(read.read<List<Any?>>("$.weeks")).isEmpty()
        // ADR 0022 F38.5: the reason is sent in every mode
        assertThat(read.read<List<String>>("$.days[?(@.date=='2026-11-27')].logStatus")).containsExactly("LOW")
        assertThat(read.read<List<String>>("$.days[?(@.date=='2026-11-24')].logStatus")).containsExactly("ENOUGH")
        assertThat(json).contains("\"burnedKcal\":null", "\"weeks\":[]")
        assertThat(read.read<List<Double>>("$.days[?(@.date=='2026-11-24')].intakeKcal")).containsExactly(2400.0)
    }

    // ------------------------------------------------------------------------------------------------ section 7: nothing leaves the server

    @Test
    fun `no body value reaches a log line, also on errors and on the target's computation`(output: CapturedOutput) {
        weighInDaysAgo(0)
        val start = output.length
        putBody("""{"heightCm":219,"birthYear":1911,"sex":"FEMALE","activity":"HEAVY"}""")
        putBody("""{"heightCm":219,"birthYear":2011,"sex":"FEMALE","activity":"HEAVY"}""")
        putBody("""{"heightCm":219,"birthYear":1947,"sex":"FEMALE","activity":"HEAVY"}""").andExpect { status { isOk() } }
        food()
        get("/api/food/body")
        get("/api/food/target/history?weeks=1")
        deleteBody()

        // Values only: a refusal may name its field (BODY_INVALID's `field`), never what was sent. The message of each line only: the prefix holds the
        // time, the PID and the thread, where "219" or "2011" turn up by accident (ADR 0048 R4, #39).
        val logged = LogMessages.messages(output.substring(start))
        assertThat(logged).describedAs("not vacuous: Spring logged the body it read at DEBUG, without its content").contains("FoodBodyRequest(***)")
        assertThat(logged).doesNotContain("219", "1911", "2011", "1947", "FEMALE", "HEAVY")
    }
}
