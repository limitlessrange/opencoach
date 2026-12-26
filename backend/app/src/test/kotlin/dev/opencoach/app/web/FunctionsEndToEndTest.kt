package dev.opencoach.app.web

import dev.opencoach.app.support.ALL_DATA_TABLES
import dev.opencoach.app.support.truncateData
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.nio.file.Files

/**
 * ADR 0033 sections 3 and 9 on real Postgres: `GET /api/functions` for every mode and `why` state, the moments the defaults are
 * fixed (ruling E16), `PUT /api/functions/{name}`, `PUT /api/functions/garmin`, every 400 and 409 and their check order. The key is
 * only ever present or absent; it is never read, returned or logged.
 */
class FunctionsEndToEndTest : OnboardingWebTestBase() {

    private fun functions(): String = body(get("/api/functions").andExpect { status { isOk() } })

    private fun functionsRow() = db.queryForMap(
        "SELECT week_on, food_on, weight_on, week_chosen, food_chosen, weight_chosen, defaults_from FROM user_functions WHERE user_id = ?", owner,
    )

    // ------------------------------------------------------------------------------------------------ the views

    @Test
    fun `a connected user with food evidence shows fixed false, the live defaults and the reasons, and a read writes nothing`() {
        storeKey()
        db.update("INSERT INTO user_onboarding (user_id, step, garmin_answer, updated_at) VALUES (?, 'FUNCTIONS', 'YES', now())", owner)
        foodDays(19)

        val json = functions()

        get("/api/functions").andExpect {
            status { isOk() }
            jsonPath("$.garmin") { value("CONNECTED") }
            jsonPath("$.garminAnswer") { value("YES") }
            jsonPath("$.fixed") { value(false) }
            jsonPath("$.food.on") { value(true) }
            jsonPath("$.food.why.code") { value("FOOD_DAYS") }
            jsonPath("$.food.why.n") { value(19) }
            jsonPath("$.weight.on") { value(false) }
            jsonPath("$.weight.why.code") { value("WAITING") }
            jsonPath("$.weight.why.n") { value(null) }
            jsonPath("$.week.why") { value(null) }
            jsonPath("$.coach.on") { value(false) }
        }
        assertThat(json).doesNotContain(TEST_KEY)
        assertThat(count("user_functions")).describedAs("a GET never fixes").isZero()
    }

    @Test
    fun `the contract fixture of the ADR example, connected and fixed with Eten from evidence, Gewicht waiting, Weekplan on, coach off`() {
        storeKey()
        db.update("INSERT INTO user_onboarding (user_id, step, garmin_answer, updated_at) VALUES (?, 'FUNCTIONS', 'YES', now())", owner)
        foodDays(19)
        put("/api/onboarding", """{"step":"FUNCTIONS"}""")

        val json = functions()

        assertFixture("functions-connected-evidence.json", json)
        assertThat(json).contains("\"fixed\":true", "\"onCount\":2", "\"coachOff\":[\"WEIGHT\"]")
        assertThat(json).contains("\"coachSends\":[\"RECOVERY\",\"FEEL\",\"WORKOUTS\",\"SPOTS\",\"JOURNAL\",\"GOALS\",\"FREE_TIME\",\"RECIPES\",\"FOOD\",\"ESTIMATES\",\"CHAT\"]")
    }

    @Test
    fun `a connected user whose backfill has not reached the evidence yet is WAITING, then NONE once known, then FOUND when it arrives, and no switch flips`() {
        storeKey()
        put("/api/onboarding", """{"step":"FUNCTIONS"}""")
        assertFixture("functions-waiting.json", functions())
        assertThat(functionsRow().values.toList().take(3)).containsExactly(true, false, false)

        syncState("FOOD_LOG", oldestDaysAgo = 120, complete = true)
        syncState("WEIGHT", oldestDaysAgo = 364, complete = true)
        get("/api/functions").andExpect {
            jsonPath("$.food.why.code") { value("FOOD_NONE") }
            jsonPath("$.weight.why.code") { value("WEIGHT_NONE") }
        }

        foodDays(12)
        weighInDaysAgo(3)
        get("/api/functions").andExpect {
            jsonPath("$.food.on") { value(false) }
            jsonPath("$.food.why.code") { value("FOUND") }
            jsonPath("$.food.why.n") { value(12) }
            jsonPath("$.weight.on") { value(false) }
            jsonPath("$.weight.why.code") { value("FOUND") }
            jsonPath("$.weight.why.n") { value(1) }
        }
        assertThat(functionsRow().values.toList().take(3)).describedAs("evidence changed only the reason").containsExactly(true, false, false)
    }

    @Test
    fun `a user without a key who answered Ja is PENDING and the switches say NO_KEY`() {
        put("/api/functions/garmin", """{"answer":"YES"}""").andExpect { status { isOk() } }
        put("/api/onboarding", """{"step":"FUNCTIONS"}""")

        val json = functions()

        assertFixture("functions-pending.json", json)
        assertThat(json).contains("\"garmin\":\"PENDING\"", "\"garminAnswer\":\"YES\"", "\"code\":\"NO_KEY\"")
        assertThat(json).doesNotContain("\"RECOVERY\"")
    }

    @Test
    fun `a user without a Garmin with all on and the coach off is mode NONE, no reasons and the consent list without RECOVERY`() {
        put("/api/functions/garmin", """{"answer":"NO"}""").andExpect { status { isOk() } }
        put("/api/functions/food", """{"on":true}""")
        put("/api/functions/weight", """{"on":true}""")

        val json = functions()

        assertFixture("functions-none.json", json)
        assertThat(json).contains("\"garmin\":\"NONE\"", "\"garminAnswer\":\"NO\"", "\"food\":{\"on\":true,\"why\":null}", "\"coachOff\":[]")
        assertThat(json).doesNotContain("\"RECOVERY\"")
    }

    @Test
    fun `a stored key makes the mode CONNECTED whatever the answer was`() {
        put("/api/functions/garmin", """{"answer":"NO"}""")
        get("/api/functions").andExpect { jsonPath("$.garmin") { value("NONE") } }

        storeKey()

        get("/api/functions").andExpect {
            jsonPath("$.garmin") { value("CONNECTED") }
            jsonPath("$.garminAnswer") { value("NO") }
        }
    }

    // ------------------------------------------------------------------------------------------------ fix moments (E16, section 3.2)

    @Test
    fun `PUT of one switch fixes the defaults of that moment first and marks only that switch chosen`() {
        storeKey()
        foodDays(9)
        weighInDaysAgo(2)

        put("/api/functions/weight", """{"on":false}""").andExpect {
            status { isOk() }
            jsonPath("$.fixed") { value(true) }
            jsonPath("$.weight.on") { value(false) }
            jsonPath("$.weight.why") { value(null) }
            jsonPath("$.food.on") { value(true) }
            jsonPath("$.food.why.code") { value("FOOD_DAYS") }
        }

        assertThat(functionsRow().values.toList()).containsExactly(true, true, false, false, false, true, "EVIDENCE")
    }

    @Test
    fun `later evidence never flips a switch of a fixed user`() {
        storeKey()
        put("/api/onboarding", """{"step":"FUNCTIONS"}""")
        assertThat(functionsRow().values.toList().take(3)).containsExactly(true, false, false)

        foodDays(20)
        weighInDaysAgo(1)

        get("/api/functions").andExpect {
            jsonPath("$.food.on") { value(false) }
            jsonPath("$.weight.on") { value(false) }
        }
        assertThat(functionsRow().values.toList().take(3)).containsExactly(true, false, false)
    }

    @Test
    fun `PUT is the only thing that changes a switch, and it changes only the named one`() {
        put("/api/functions/food", """{"on":true}""")
        put("/api/functions/week", """{"on":false}""").andExpect {
            status { isOk() }
            jsonPath("$.week.on") { value(false) }
            jsonPath("$.food.on") { value(true) }
            jsonPath("$.weight.on") { value(false) }
        }
        put("/api/functions/week", """{"on":true}""")

        assertThat(functionsRow().values.toList()).containsExactly(true, true, false, true, true, false, "PLAIN")
    }

    @Test
    fun `finish fixes the functions for a user who never touched a switch`() {
        post("/api/onboarding/finish", """{"via":"LATER"}""")

        assertThat(count("user_functions")).isEqualTo(1)
        get("/api/functions").andExpect { jsonPath("$.fixed") { value(true) } }
    }

    // ------------------------------------------------------------------------------------------------ the answer: 409 and 400, check order

    @Test
    fun `the answer is stored without a key, Ja then Nee rewrites it`() {
        put("/api/functions/garmin", """{"answer":"YES"}""").andExpect { status { isOk() }; jsonPath("$.garminAnswer") { value("YES") } }
        put("/api/functions/garmin", """{"answer":"NO"}""").andExpect { status { isOk() }; jsonPath("$.garminAnswer") { value("NO") }; jsonPath("$.garmin") { value("NONE") } }

        assertThat(db.queryForObject("SELECT garmin_answer FROM user_onboarding", String::class.java)).isEqualTo("NO")
        assertThat(db.queryForObject("SELECT step FROM user_onboarding", String::class.java)).describedAs("the answer creates the row at WELCOME").isEqualTo("WELCOME")
        assertThat(count("user_functions")).describedAs("the answer fixes nothing").isZero()
    }

    @Test
    fun `the answer is 409 GARMIN_CONNECTED while a key is stored and changes nothing`() {
        put("/api/functions/garmin", """{"answer":"YES"}""")
        storeKey()

        val response = body(
            put("/api/functions/garmin", """{"answer":"NO"}""").andExpect {
                status { isConflict() }
                jsonPath("$.code") { value("GARMIN_CONNECTED") }
            },
        )

        assertThat(response).doesNotContain(TEST_KEY)
        assertThat(db.queryForObject("SELECT garmin_answer FROM user_onboarding", String::class.java)).isEqualTo("YES")
    }

    @Test
    fun `check order of the answer, shape 400 before 409 before the value 400`() {
        storeKey()

        for (shape in listOf("""{}""", """{"answer":1}""", """{"answer":null}""", """[]""")) {
            put("/api/functions/garmin", shape).andExpect { status { isBadRequest() }; jsonPath("$.code") { value("INVALID_PARAMETER") } }
        }
        put("/api/functions/garmin", """{"answer":"MAYBE"}""").andExpect { status { isConflict() }; jsonPath("$.code") { value("GARMIN_CONNECTED") } }
        assertThat(count("user_onboarding")).isZero()

        Files.deleteIfExists(KEY_FILE)
        keys.keyChanged(dev.opencoach.core.model.UserId(owner))
        put("/api/functions/garmin", """{"answer":"MAYBE"}""").andExpect { status { isBadRequest() }; jsonPath("$.code") { value("INVALID_PARAMETER") } }
        assertThat(count("user_onboarding")).isZero()
    }

    // ------------------------------------------------------------------------------------------------ the 400s of the switches

    @Test
    fun `another name, including coach and any other case, is 400 INVALID_PARAMETER and fixes nothing`() {
        for (name in listOf("coach", "WEEK", "Food", "nope", "garmin2")) {
            put("/api/functions/$name", """{"on":true}""").andExpect { status { isBadRequest() }; jsonPath("$.code") { value("INVALID_PARAMETER") } }
        }
        assertThat(count("user_functions")).isZero()
    }

    @Test
    fun `on missing or not a boolean is 400 INVALID_PARAMETER and fixes nothing`() {
        for (bad in listOf("""{}""", """{"on":"true"}""", """{"on":1}""", """{"on":null}""", """[]""", """true""")) {
            put("/api/functions/food", bad).andExpect { status { isBadRequest() }; jsonPath("$.code") { value("INVALID_PARAMETER") } }
        }
        assertThat(count("user_functions")).isZero()
    }

    @Test
    fun `the path is checked before the body, and a connected user can still switch functions`() {
        storeKey()

        put("/api/functions/coach", """{}""").andExpect { status { isBadRequest() } }
        put("/api/functions/food", """{"on":false}""").andExpect { status { isOk() }; jsonPath("$.food.on") { value(false) } }
    }

    // ------------------------------------------------------------------------------------------------ I3 on real tables

    @Test
    fun `I3 toggling each switch off and on leaves every row of every data table byte-identical, only the user_functions row appears and changes`() {
        try {
            // A user with a row in EVERY table of ALL_DATA_TABLES (the cross-user world's second user), switches not yet fixed.
            db.truncateData(ALL_DATA_TABLES, options = "CASCADE")
            // seedB writes the owner's onboarding row and a functions row itself; start from none (not fixed yet).
            db.update("DELETE FROM user_onboarding WHERE user_id = ?", owner)
            db.update("DELETE FROM user_functions WHERE user_id = ?", owner)
            db.update("DELETE FROM route_settings WHERE user_id = ?", owner) // the test support gives the owner one (#41)
            CrossUserData.seedB(db, owner)
            db.update("DELETE FROM user_functions WHERE user_id = ?", owner)
            storeKey()
            assertThat(ALL_DATA_TABLES.filter { it != "user_functions" && count(it) == 0 }).describedAs("every table has a row").isEmpty()
            assertThat(count("user_functions")).isZero()
            val before = snapshot().filterKeys { it != "user_functions" }

            fun switch(fn: String, on: Boolean) {
                put("/api/functions/$fn", """{"on":$on}""").andExpect { status { isOk() } }
                val after = snapshot()
                assertThat(after.filterKeys { it != "user_functions" }).describedAs("every row of every other table after $fn $on").isEqualTo(before)
                assertThat(after.getValue("user_functions")).describedAs("the one switches row after $fn $on").hasSize(1)
            }
            for (fn in listOf("week", "food", "weight")) {
                switch(fn, on = false)
                switch(fn, on = true)
            }
            for (fn in listOf("week", "food", "weight")) switch(fn, on = false)

            assertThat(count("user_functions")).isEqualTo(1)
            assertThat(db.queryForMap("SELECT week_on, food_on, weight_on, week_chosen, food_chosen, weight_chosen FROM user_functions WHERE user_id = ?", owner).values.toList())
                .describedAs("all three off and all three chosen, nothing else moved").containsExactly(false, false, false, true, true, true)
            assertThat(before.getValue("garmin_food_day")).describedAs("the seeded food data is still there").isNotEmpty()
            assertThat(before.getValue("weight_entry")).isNotEmpty()
        } finally {
            db.truncateData(ALL_DATA_TABLES, options = "CASCADE")
        }
    }

    /** `row_to_json` of every row of every table in [ALL_DATA_TABLES] (owner connection, no RLS), in a stable order. */
    private fun snapshot(): Map<String, List<String>> = ALL_DATA_TABLES.associateWith { table ->
        db.queryForList("SELECT row_to_json(t)::text FROM $table t ORDER BY 1", String::class.java).filterNotNull()
    }
}
