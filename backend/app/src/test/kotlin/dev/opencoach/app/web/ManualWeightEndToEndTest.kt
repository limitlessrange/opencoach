package dev.opencoach.app.web

import com.jayway.jsonpath.JsonPath
import dev.opencoach.app.support.ALLOWED_ORIGIN
import dev.opencoach.app.support.MANUAL_TABLES
import dev.opencoach.app.support.truncateData
import dev.opencoach.core.model.UserId
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.test.web.servlet.delete

/**
 * ADR 0033 sections 5.2, 5.3 and 9 on real Postgres, as the HTTP client sees them: manual weigh-ins (`PUT/DELETE /api/weight/manual/{date}`,
 * `GET /api/weight` with `canEnter` and the point `source`), and the day advice of a person without a Garmin (`basis` CHECKIN, one fixture per
 * row of the section 5.2 table). The key is only ever present or absent: it is never read, returned or logged.
 */
class ManualWeightEndToEndTest : OnboardingWebTestBase() {

    @BeforeEach
    fun emptyManualWorld() {
        db.truncateData(MANUAL_TABLES + listOf("morning_checkin", "body_log"), options = "CASCADE")
        // truncateData hands the owner back as the bootstrap made them; these tests are about a person who has not been through the flow (as the base does).
        db.execute("DELETE FROM user_onboarding")
        db.execute("DELETE FROM user_functions")
    }

    private fun day(back: Long) = today.minusDays(back).toString()

    private fun weight(): String = body(get("/api/weight").andExpect { status { isOk() } })

    private fun enter(date: String, kgJson: String) = put("/api/weight/manual/$date", """{"kg":$kgJson}""")

    private fun delete(path: String) = mvc.delete(path) { header("Origin", ALLOWED_ORIGIN) }

    private fun manualRows() = db.queryForList("SELECT calendar_date::text, weight_kg::float8 FROM manual_weigh_in WHERE user_id = ? ORDER BY 1", owner)
        .map { it["calendar_date"] to it["weight_kg"] }

    // ------------------------------------------------------------------------------------------------ PUT

    @Test
    fun `without a key a PUT stores the weigh-in and answers the weight page with canEnter true and the point marked MANUAL`() {
        val response = body(enter(day(0), "81.4").andExpect { status { isOk() } })

        assertThat(JsonPath.read<Boolean>(response, "$.canEnter")).isTrue()
        assertThat(JsonPath.read<Double>(response, "$.latestKg")).isEqualTo(81.4)
        assertThat(JsonPath.read<String>(response, "$.points[0].source")).isEqualTo("MANUAL")
        assertThat(response).isEqualTo(weight())
        assertThat(manualRows()).containsExactly(day(0) to 81.4)
        assertThat(count("weight_entry")).describedAs("never written into weight_entry (Garmin's table)").isZero()
    }

    @Test
    fun `a PUT answers toGoalKg and goalReached for a person with a direction, and both null for one without a profile (ADR 0048 R35)`() {
        val noProfile = body(enter(day(1), "88.0").andExpect { status { isOk() } })
        assertThat(JsonPath.parse(noProfile).read<Map<String, Any?>>("$")).containsEntry("toGoalKg", null).containsEntry("goalReached", null)

        db.update(
            "INSERT INTO coach_profile (user_id, enabled, weight_direction, weight_pace_kg_per_week, weight_goal_kg, updated_at) VALUES (?, false, 'LOSE', 0.5, 90, now())", owner,
        )
        val withDirection = body(enter(day(0), "88.0").andExpect { status { isOk() } })

        assertThat(JsonPath.read<Double>(withDirection, "$.toGoalKg")).isEqualTo(2.0)
        assertThat(JsonPath.read<Boolean>(withDirection, "$.goalReached")).isTrue()
        assertThat(withDirection).isEqualTo(weight())
    }

    @Test
    fun `a second entry for the same date replaces the first, one weigh-in per day`() {
        enter(day(2), "82.0").andExpect { status { isOk() } }
        enter(day(2), "81.2").andExpect { status { isOk() } }

        assertThat(manualRows()).containsExactly(day(2) to 81.2)
        assertThat(JsonPath.read<List<Double>>(weight(), "$.points[*].kg")).containsExactly(81.2)
    }

    @Test
    fun `with a stored key a PUT answers 409 GARMIN_CONNECTED and stores nothing, canEnter is false`() {
        storeKey()

        enter(day(0), "81.4").andExpect {
            status { isConflict() }
            jsonPath("$.code") { value("GARMIN_CONNECTED") }
        }

        assertThat(count("manual_weigh_in")).isZero()
        assertThat(JsonPath.read<Boolean>(weight(), "$.canEnter")).isFalse()
    }

    @Test
    fun `check order, a shape error is 400 before the 409, a range error is 409 first and 400 only without a key`() {
        storeKey()
        // shape: no number, an unreadable date -> 400 WEIGHT_INVALID with the field, even with a key
        enter(day(0), "\"81.4\"").andExpect { status { isBadRequest() }; jsonPath("$.code") { value("WEIGHT_INVALID") }; jsonPath("$.field") { value("kg") } }
        put("/api/weight/manual/${day(0)}", "{}").andExpect { status { isBadRequest() }; jsonPath("$.field") { value("kg") } }
        enter("not-a-date", "81.4").andExpect { status { isBadRequest() }; jsonPath("$.field") { value("date") } }
        // range, with a key: the 409 comes first
        enter(day(0), "5").andExpect { status { isConflict() } }
        enter(day(60), "81.4").andExpect { status { isConflict() } }
        // range, without a key: 400
        java.nio.file.Files.deleteIfExists(KEY_FILE)
        keys.keyChanged(UserId(owner))
        enter(day(0), "5").andExpect { status { isBadRequest() }; jsonPath("$.field") { value("kg") } }
        assertThat(count("manual_weigh_in")).isZero()
    }

    @Test
    fun `kg outside 30-300 or with more than one decimal is 400 field kg, a date outside today-31 to today is 400 field date, nothing is stored`() {
        for (bad in listOf("29.9", "300.1", "0", "-81.4", "81.45", "1000")) {
            enter(day(0), bad).andExpect { status { isBadRequest() }; jsonPath("$.code") { value("WEIGHT_INVALID") }; jsonPath("$.field") { value("kg") } }
        }
        for (bad in listOf(day(32), today.plusDays(1).toString(), "2026-02-30")) {
            enter(bad, "81.4").andExpect { status { isBadRequest() }; jsonPath("$.code") { value("WEIGHT_INVALID") }; jsonPath("$.field") { value("date") } }
        }
        assertThat(count("manual_weigh_in")).isZero()

        // the edges are valid
        enter(day(31), "30.0").andExpect { status { isOk() } }
        enter(day(0), "300").andExpect { status { isOk() } }
        assertThat(count("manual_weigh_in")).isEqualTo(2)
    }

    @Test
    fun `on a day with a Garmin weigh-in Garmin wins and the point says GARMIN, the manual one stays stored`() {
        weighInDaysAgo(3) // 80.0 kg from Garmin
        enter(day(3), "95.0").andExpect { status { isOk() } }
        enter(day(1), "81.0").andExpect { status { isOk() } }

        val json = weight()

        assertThat(JsonPath.read<List<String>>(json, "$.points[*].date")).containsExactly(day(3), day(1))
        assertThat(JsonPath.read<List<Double>>(json, "$.points[*].kg")).containsExactly(80.0, 81.0)
        assertThat(JsonPath.read<List<String>>(json, "$.points[*].source")).containsExactly("GARMIN", "MANUAL")
        assertThat(JsonPath.read<Double>(json, "$.latestKg")).isEqualTo(81.0)
        assertThat(manualRows()).containsExactly(day(3) to 95.0, day(1) to 81.0)
    }

    @Test
    fun `on the latest date a Garmin weigh-in and a later manual one, latestKg and the point are the Garmin value`() {
        weighInDaysAgo(0) // 80.0 kg from Garmin at 07:00
        enter(day(0), "95.0").andExpect { status { isOk() } } // entered at 09:14, after the Garmin weigh-in

        val json = weight()

        assertThat(JsonPath.read<Double>(json, "$.latestKg")).isEqualTo(80.0)
        assertThat(JsonPath.read<String>(json, "$.latestDate")).isEqualTo(day(0))
        assertThat(JsonPath.read<List<String>>(json, "$.points[*].source")).containsExactly("GARMIN")
        assertThat(JsonPath.read<List<Double>>(json, "$.points[*].kg")).containsExactly(80.0)
    }

    // ------------------------------------------------------------------------------------------------ DELETE

    @Test
    fun `DELETE removes the entry, also with a key and also for a date with none, always 204`() {
        enter(day(1), "81.4").andExpect { status { isOk() } }
        storeKey()

        delete("/api/weight/manual/${day(1)}").andExpect { status { isNoContent() } }
        delete("/api/weight/manual/${day(1)}").andExpect { status { isNoContent() } }
        delete("/api/weight/manual/${day(400)}").andExpect { status { isNoContent() } }

        assertThat(count("manual_weigh_in")).isZero()
    }

    @Test
    fun `DELETE with an unreadable date is 400 WEIGHT_INVALID field date`() {
        delete("/api/weight/manual/yesterday").andExpect { status { isBadRequest() }; jsonPath("$.field") { value("date") } }
    }

    // ------------------------------------------------------------------------------------------------ what manual weigh-ins feed

    @Test
    fun `the 7-day average and the weekly change are built from manual weigh-ins`() {
        for ((back, kg) in listOf(27L to "84.0", 21L to "83.5", 14L to "83.0", 7L to "82.5", 2L to "82.1", 1L to "82.0", 0L to "81.9")) {
            enter(day(back), kg).andExpect { status { isOk() } }
        }

        val json = weight()

        assertThat(JsonPath.read<Double>(json, "$.avg7Kg")).isEqualTo(82.0)
        assertThat(JsonPath.read<Double>(json, "$.changePerWeekKg")).describedAs("a falling line: grip OK from manual weigh-ins alone").isNegative()
        assertThat(JsonPath.read<List<Any>>(json, "$.points")).hasSize(7)
        assertThat(JsonPath.read<String>(json, "$.latestDate")).isEqualTo(day(0))
    }

    @Test
    fun `Week weighIn is DONE from a manual weigh-in of that date`() {
        // the plan: weigh on Friday (4 Dec) and Saturday (5 Dec, today) of the week 2026-W49
        db.update("INSERT INTO coach_profile (user_id, weigh_days, updated_at) VALUES (?, ARRAY[5, 6]::smallint[], now()) ON CONFLICT (user_id) DO UPDATE SET weigh_days = EXCLUDED.weigh_days", owner)
        enter(day(1), "81.4").andExpect { status { isOk() } }

        val states = JsonPath.read<List<String?>>(body(get("/api/week?week=2026-W49").andExpect { status { isOk() } }), "$.days[*].weighIn")

        assertThat(states).describedAs("Fri weighed by hand = DONE, Sat (today) not yet = PLANNED, other days null")
            .containsExactly(null, null, null, null, "DONE", "PLANNED", null)
    }

    @Test
    fun `manual weigh-ins never count as Garmin evidence for the Gewicht switch, a Garmin weigh-in does`() {
        // the person had no key when they entered these; now a key is stored and the weight backfill has covered the whole window
        db.update("INSERT INTO manual_weigh_in (user_id, calendar_date, weight_kg, entered_at) VALUES (?, ?, 81.4, now()), (?, ?, 81.5, now())", owner, today.minusDays(1), owner, today.minusDays(2))
        storeKey()
        syncState("WEIGHT", oldestDaysAgo = 364, complete = true)

        get("/api/functions").andExpect {
            jsonPath("$.weight.why.code") { value("WEIGHT_NONE") }
            jsonPath("$.weight.on") { value(false) }
        }

        weighInDaysAgo(5)

        get("/api/functions").andExpect {
            jsonPath("$.weight.on") { value(true) }
            jsonPath("$.weight.why.code") { value("WEIGH_INS") }
            jsonPath("$.weight.why.n") { value(1) }
        }
    }

    @Test
    fun `contract fixture, the weight page with manual points, and a Garmin day that wins over a manual one`() {
        weighInDaysAgo(4)
        enter(day(4), "95.0")
        enter(day(2), "81.6")
        enter(day(1), "81.4")
        enter(day(0), "81.0")

        assertFixture("weight-manual-points.json", weight())
    }

    // ------------------------------------------------------------------------------------------------ the day advice without a Garmin (section 5.2)

    private fun checkin(energy: Int) = put("/api/checkin/today", """{"energy":$energy}""").andExpect { status { isOk() } }

    private fun spot(part: String, kind: String, severity: String) =
        put("/api/body/today/$part", """{"kind":"$kind","severity":"$severity"}""").andExpect { status { isOk() } }

    private fun call(json: String, path: String) = JsonPath.read<Map<String, Any?>>(json, path)

    /** The verdict's lead as (domain, state, part); ADR 0033 E26. */
    private var lastLead: List<Any?> = emptyList()

    private fun statusCall(fixture: String): Map<String, Any?> {
        val json = body(get("/api/status").andExpect { status { isOk() } })
        assertFixture(fixture, json)
        // ADR 0033 E26: around a CHECKIN call there is no disagreement and nothing is provisional (no night ever comes without a key).
        assertThat(JsonPath.read<Any?>(json, "$.verdict.disagreement")).isNull()
        assertThat(JsonPath.read<Boolean>(json, "$.verdict.provisional")).isFalse()
        val lead = call(json, "$.verdict.lead")
        lastLead = listOf(lead["domain"], lead["state"], lead["part"])
        assertThat(lead["session"]).isNull()
        val call = call(json, "$.verdict.call")
        assertThat(call["basis"]).isEqualTo("CHECKIN")
        @Suppress("UNCHECKED_CAST")
        val signs = call["signs"] as List<Map<String, Any?>>
        assertThat(signs.map { it["verdict"] }).containsOnly("NO_DATA")
        assertThat(signs).hasSize(5)
        // the same call on /api/home
        assertThat(call(body(get("/api/home").andExpect { status { isOk() } }), "$.call")).isEqualTo(call)
        return call
    }

    private fun codes(call: Map<String, Any?>) = (call["reasons"] as List<*>).map { (it as Map<*, *>)["code"] }

    @Test
    fun `row 1, no check-in and no capping spot gives INSUFFICIENT_DATA with no level`() {
        val call = statusCall("status-checkin-none.json")

        assertThat(call["status"]).isEqualTo("INSUFFICIENT_DATA")
        assertThat(call["level"]).isNull()
        assertThat(codes(call)).isEmpty()
        assertThat(lastLead).describedAs("never NIGHT_PENDING without a key").containsExactly("NONE", null, null)
    }

    @Test
    fun `row 2, energy 3 is NORMAL without a reason`() {
        checkin(3)
        val call = statusCall("status-checkin-energy3.json")

        assertThat(call["level"]).isEqualTo("NORMAL")
        assertThat(codes(call)).isEmpty()
        assertThat(lastLead).containsExactly("NONE", null, null)
    }

    @Test
    fun `row 3, energy 4 is NORMAL without a reason, never GO`() {
        checkin(4)
        val call = statusCall("status-checkin-energy4.json")

        assertThat(call["level"]).isEqualTo("NORMAL")
        assertThat(codes(call)).isEmpty()
        assertThat(lastLead).describedAs("energy 4 against NORMAL is no FEEL_HIGHER: there are no numbers to disagree with").containsExactly("NONE", null, null)
    }

    @Test
    fun `row 4, energy 2 is NORMAL with ENERGY_LOW`() {
        checkin(2)
        val call = statusCall("status-checkin-energy2.json")

        assertThat(call["level"]).isEqualTo("NORMAL")
        assertThat(codes(call)).containsExactly("ENERGY_LOW")
        assertThat(lastLead).describedAs("FEEL LOW, and no FEEL_LOWER disagreement").containsExactly("FEEL", "LOW", null)
    }

    @Test
    fun `row 5, energy 1 is EASY with ENERGY_LOW`() {
        checkin(1)
        val call = statusCall("status-checkin-energy1.json")

        assertThat(call["level"]).isEqualTo("EASY")
        assertThat(codes(call)).containsExactly("ENERGY_LOW")
        assertThat(lastLead).containsExactly("FEEL", "LOW", null)
    }

    @Test
    fun `row 6, PAIN with BAD is REST with COMPLAINT, whatever the energy`() {
        checkin(5)
        spot("knee-left", "PAIN", "BAD")
        val call = statusCall("status-checkin-pain-bad.json")

        assertThat(call["level"]).isEqualTo("REST")
        assertThat(codes(call)).containsExactly("COMPLAINT")
        assertThat(lastLead).describedAs("BODY with its spot (a spot logged today is NEW), and no FEEL_HIGHER disagreement").containsExactly("BODY", "NEW", "knee-left")
    }

    @Test
    fun `row 7, a capping spot without a check-in gives the cap`() {
        spot("lower-back", "SORE", "BAD")
        val call = statusCall("status-checkin-spot-no-checkin.json")

        assertThat(call["status"]).isEqualTo("OK")
        assertThat(call["level"]).isEqualTo("EASY")
        assertThat(codes(call)).containsExactly("COMPLAINT")
        assertThat(lastLead).containsExactly("BODY", "NEW", "lower-back")
    }

    @Test
    fun `a PENDING user's Garmin facts never reach the call, and after connecting the basis is GARMIN again`() {
        checkin(4)
        db.update(
            "INSERT INTO sleep (user_id, calendar_date, score_overall, raw, synced_at) VALUES (?, ?, 20, '{}', now()) ON CONFLICT DO NOTHING",
            owner, today,
        )
        assertThat(JsonPath.read<String>(body(get("/api/status")), "$.verdict.call.basis")).isEqualTo("CHECKIN")
        assertThat(JsonPath.read<String>(body(get("/api/status")), "$.verdict.call.level")).isEqualTo("NORMAL")

        storeKey()

        assertThat(JsonPath.read<String>(body(get("/api/status")), "$.verdict.call.basis")).isEqualTo("GARMIN")
        assertThat(JsonPath.read<String>(body(get("/api/home")), "$.call.basis")).isEqualTo("GARMIN")
    }
}
