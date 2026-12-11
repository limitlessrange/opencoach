package dev.garmincoach.app.web

import dev.garmincoach.app.support.allFunctionsOn
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

/**
 * ADR 0033 client batch O4 (Instellingen > Functies, hiding, consent card): the contract fixtures the clients decode, produced by
 * these STRICT shape tests (`GARMINCOACH_WRITE_FIXTURES=1` writes them). Synthetic data, the temp key file only.
 */
class FunctionsClientFixturesTest : OnboardingWebTestBase() {

    private fun functions(): String = body(get("/api/functions").andExpect { status { isOk() } })

    private fun hiddenSettings(): String = body(get("/api/notifications/settings").andExpect { status { isOk() } })

    @Test
    fun `Weekplan and Eten switched off by the person show no reason, Gewicht switched on, and the coach list drops what those carry`() {
        storeKey()
        put("/api/functions/week", """{"on":false}""").andExpect { status { isOk() } }
        put("/api/functions/food", """{"on":false}""").andExpect { status { isOk() } }
        put("/api/functions/weight", """{"on":true}""").andExpect { status { isOk() } }

        val json = functions()

        assertFixture("functions-off.json", json)
        assertThat(json).contains(
            "\"garmin\":\"CONNECTED\"", "\"fixed\":true",
            "\"week\":{\"on\":false,\"why\":null}", "\"food\":{\"on\":false,\"why\":null}", "\"weight\":{\"on\":true,\"why\":null}",
            "\"onCount\":1", "\"coachOff\":[\"WEEK\",\"FOOD\"]",
        )
        assertThat(json).doesNotContain("FREE_TIME", "RECIPES", "ESTIMATES", "\"coachSends\":[\"RECOVERY\",\"FEEL\",\"WORKOUTS\",\"SPOTS\",\"JOURNAL\",\"GOALS\",\"FREE_TIME\"")
    }

    @Test
    fun `Eten fixed off while no food was known is FOUND once seven or more food days arrive, and Gewicht known without weigh-ins is WEIGHT_NONE`() {
        storeKey()
        put("/api/onboarding", """{"step":"FUNCTIONS"}""").andExpect { status { isOk() } }
        syncState("FOOD_LOG", oldestDaysAgo = 120, complete = true)
        syncState("WEIGHT", oldestDaysAgo = 364, complete = true)
        foodDays(12)

        val json = functions()

        assertFixture("functions-found.json", json)
        assertThat(json).contains(
            "\"garmin\":\"CONNECTED\"", "\"fixed\":true", "\"week\":{\"on\":true,\"why\":null}",
            "\"food\":{\"on\":false,\"why\":{\"code\":\"FOUND\",\"n\":12}}",
            "\"weight\":{\"on\":false,\"why\":{\"code\":\"WEIGHT_NONE\",\"n\":null}}", "\"onCount\":1",
        )
    }

    @Test
    fun `Eten and Gewicht fixed off and known to be empty are FOOD_NONE and WEIGHT_NONE`() {
        storeKey()
        put("/api/onboarding", """{"step":"FUNCTIONS"}""").andExpect { status { isOk() } }
        syncState("FOOD_LOG", oldestDaysAgo = 120, complete = true)
        syncState("WEIGHT", oldestDaysAgo = 364, complete = true)

        val json = functions()

        assertFixture("functions-none-known.json", json)
        assertThat(json).contains("\"code\":\"FOOD_NONE\"", "\"code\":\"WEIGHT_NONE\"")
    }

    private fun existingUserAllOn(coachOn: Boolean) {
        storeKey()
        db.allFunctionsOn(owner)
        db.update(
            "INSERT INTO coach_profile (user_id, enabled, updated_at) VALUES (?, ?, now()) ON CONFLICT (user_id) DO UPDATE SET enabled = EXCLUDED.enabled",
            owner, coachOn,
        )
    }

    @Test
    fun `an existing connected user with all functions and the coach on sends every coach part and has nothing off`() {
        existingUserAllOn(coachOn = true)

        val json = functions()

        assertFixture("functions-all-on.json", json)
        assertThat(json).contains(
            "\"garmin\":\"CONNECTED\"", "\"fixed\":true", "\"week\":{\"on\":true,\"why\":null}", "\"food\":{\"on\":true,\"why\":null}",
            "\"weight\":{\"on\":true,\"why\":null}", "\"coach\":{\"on\":true}", "\"onCount\":4", "\"coachOff\":[]",
        )
        assertThat(json).containsPattern("\"coachSends\":\\[(\"[A-Z_]+\",?){12}\\]")
    }

    @Test
    fun `an existing connected user with all functions on and the coach off has onCount 3 and the same coach parts`() {
        existingUserAllOn(coachOn = false)

        val json = functions()

        assertFixture("functions-all-on-coach-off.json", json)
        assertThat(json).contains("\"coach\":{\"on\":false}", "\"onCount\":3", "\"coachOff\":[]")
        assertThat(json).containsPattern("\"coachSends\":\\[(\"[A-Z_]+\",?){12}\\]")
    }

    @Test
    fun `with Weekplan and Gewicht off the notification settings hide week and weighIn`() {
        storeKey()
        put("/api/functions/week", """{"on":false}""").andExpect { status { isOk() } }
        put("/api/functions/weight", """{"on":false}""").andExpect { status { isOk() } }

        val json = hiddenSettings()

        assertFixture("notifications-hidden.json", json)
        assertThat(json).contains("\"hidden\":[\"weighIn\",\"week\",\"energyLow\"]")
    }

    @Test
    fun `without a Garmin and with Energie off the notification settings hide workout, garmin and energyLow`() {
        put("/api/functions/garmin", """{"answer":"NO"}""").andExpect { status { isOk() } }
        for (fn in listOf("week", "food", "weight")) put("/api/functions/$fn", """{"on":true}""").andExpect { status { isOk() } }

        val json = hiddenSettings()

        assertFixture("notifications-hidden-none.json", json)
        assertThat(json).contains("\"hidden\":[\"workout\",\"garmin\",\"energyLow\"]")
    }
}
