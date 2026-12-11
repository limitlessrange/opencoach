package dev.garmincoach.app.web

import dev.garmincoach.app.support.MutableClock
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.springframework.test.json.JsonCompareMode
import java.time.Instant

/**
 * ADR 0033 sections 2 and 9, `GET/PUT /api/onboarding` and `POST /api/onboarding/finish` on real Postgres through the unchanged `/api`
 * filter: the states of the flow, resume, finish (idempotent), the fix moments of the functions and every 400 of the error list.
 */
class OnboardingEndToEndTest : OnboardingWebTestBase() {

    @Test
    fun `a user who never started shows the flow at WELCOME, and the read writes nothing`() {
        val json = body(get("/api/onboarding").andExpect { status { isOk() } })

        assertFixture("onboarding-new.json", json)
        assertThat(count("user_onboarding")).isZero()
        assertThat(count("user_functions")).isZero()
    }

    @Test
    fun `every navigation writes the step, back navigation too, and a read returns it (resume on another device)`() {
        put("/api/onboarding", """{"step":"GARMIN"}""").andExpect { status { isOk() }; jsonPath("$.step") { value("GARMIN") } }
        put("/api/onboarding", """{"step":"COACH"}""").andExpect { status { isOk() } }

        val back = body(put("/api/onboarding", """{"step":"GARMIN"}""").andExpect { status { isOk() } })

        assertThat(body(get("/api/onboarding"))).isEqualTo(back)
        get("/api/onboarding").andExpect {
            status { isOk() }
            jsonPath("$.show") { value(true) }
            jsonPath("$.step") { value("GARMIN") }
            jsonPath("$.completedAt") { value(null) }
            jsonPath("$.completedVia") { value(null) }
        }
    }

    @Test
    fun `step FUNCTIONS fixes the functions with the defaults of that moment, other steps do not`() {
        put("/api/onboarding", """{"step":"WELCOME"}""").andExpect { status { isOk() } }
        put("/api/onboarding", """{"step":"GARMIN"}""").andExpect { status { isOk() } }
        assertThat(count("user_functions")).isZero()

        val json = body(put("/api/onboarding", """{"step":"FUNCTIONS"}""").andExpect { status { isOk() } })

        assertFixture("onboarding-functions.json", json)
        assertThat(count("user_functions")).isEqualTo(1)
        val row = db.queryForMap("SELECT week_on, food_on, weight_on, defaults_from, week_chosen, food_chosen, weight_chosen FROM user_functions")
        assertThat(row.values).containsExactly(true, false, false, "PLAIN", false, false, false)
    }

    @Test
    fun `finish DONE ends the flow at step COACH with the time of the clock, and fixes the functions`() {
        put("/api/onboarding", """{"step":"COACH"}""").andExpect { status { isOk() } }

        val json = body(
            post("/api/onboarding/finish", """{"via":"DONE"}""").andExpect {
                status { isOk() }
                content { json("""{"show":false,"step":"COACH","completedAt":"2026-12-05T09:14:03Z","completedVia":"DONE"}""", JsonCompareMode.STRICT) }
            },
        )

        assertFixture("onboarding-done.json", json)
        assertThat(count("user_functions")).isEqualTo(1)
        assertThat(body(get("/api/onboarding"))).isEqualTo(json)
    }

    @Test
    fun `finish LATER from Welkom sets step COACH too`() {
        post("/api/onboarding/finish", """{"via":"LATER"}""").andExpect {
            status { isOk() }
            jsonPath("$.show") { value(false) }
            jsonPath("$.step") { value("COACH") }
            jsonPath("$.completedVia") { value("LATER") }
        }
    }

    @Test
    fun `finish is idempotent, a second call keeps the first completedAt and completedVia`() {
        val first = body(post("/api/onboarding/finish", """{"via":"DONE"}""").andExpect { status { isOk() } })
        (clock as MutableClock).now = Instant.parse("2026-12-06T10:00:00Z")

        val second = body(post("/api/onboarding/finish", """{"via":"LATER"}""").andExpect { status { isOk() } })

        assertThat(second).isEqualTo(first)
    }

    @Test
    fun `after completion a step is ignored with 200 and an unchanged view`() {
        val done = body(post("/api/onboarding/finish", """{"via":"DONE"}"""))
        (clock as MutableClock).now = Instant.parse("2026-12-06T10:00:00Z")

        val after = body(put("/api/onboarding", """{"step":"WELCOME"}""").andExpect { status { isOk() } })

        assertThat(after).isEqualTo(done)
        assertThat(db.queryForObject("SELECT step FROM user_onboarding", String::class.java)).isEqualTo("COACH")
    }

    @Test
    fun `an unknown, missing or non-string step is 400 INVALID_PARAMETER and writes nothing`() {
        for (bad in listOf("""{"step":"NOPE"}""", """{"step":"welcome"}""", """{}""", """{"step":3}""", """{"step":null}""", """[]""", """"WELCOME"""")) {
            put("/api/onboarding", bad).andExpect {
                status { isBadRequest() }
                jsonPath("$.code") { value("INVALID_PARAMETER") }
            }
        }
        assertThat(count("user_onboarding")).isZero()
        assertThat(count("user_functions")).describedAs("a rejected FUNCTIONS step fixes nothing").isZero()
    }

    @Test
    fun `any via but DONE or LATER is 400 INVALID_PARAMETER, EXISTING included, and nothing is completed`() {
        for (bad in listOf("""{"via":"EXISTING"}""", """{"via":"done"}""", """{"via":"MAYBE"}""", """{}""", """{"via":true}""")) {
            post("/api/onboarding/finish", bad).andExpect {
                status { isBadRequest() }
                jsonPath("$.code") { value("INVALID_PARAMETER") }
            }
        }
        assertThat(count("user_onboarding")).isZero()
        assertThat(count("user_functions")).isZero()
    }

    @Test
    fun `a body that is not JSON is 400 and writes nothing`() {
        put("/api/onboarding", "{not json").andExpect { status { isBadRequest() } }
        post("/api/onboarding/finish", "{not json").andExpect { status { isBadRequest() } }
        assertThat(count("user_onboarding")).isZero()
    }

    @Test
    fun `a write without the allowed Origin is refused by the unchanged filter`() {
        mvc.perform(
            org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put("/api/onboarding")
                .contentType(org.springframework.http.MediaType.APPLICATION_JSON).content("""{"step":"GARMIN"}"""),
        ).andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isForbidden)
        assertThat(count("user_onboarding")).isZero()
    }
}
