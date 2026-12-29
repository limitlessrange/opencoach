package dev.opencoach.app.web

import dev.opencoach.app.support.allFunctionsOn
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
        assertThat(json).contains("\"hidden\":[\"weighIn\",\"week\",\"energyLow\",\"dayCheck\"]", "\"dayCheckAt\":\"20:00\"", "\"reachesDevice\":false")
    }

    private fun dayCheckSettings(withDevice: Boolean): String {
        val folder = java.nio.file.Path.of("../../docs/adr/0035-fixtures")
        storeKey()
        db.allFunctionsOn(owner)
        db.update("UPDATE user_functions SET energy_on = true WHERE user_id = ?", owner)
        db.update("INSERT INTO energy_settings (user_id, consent_version, consent_at, threshold, updated_at) VALUES (?, 'energie-2', now(), 25, now())", owner)
        try {
            if (withDevice) {
                db.update(
                    "INSERT INTO push_subscription (user_id, endpoint, p256dh, auth, label, created_at) VALUES (?, 'https://fcm.googleapis.com/fcm/send/fixture-245', 'k', 'a', 'Mac', now())",
                    owner,
                )
            }
            val json = body(put("/api/notifications/day-check", """{"on":true}""").andExpect { status { isOk() } })
            assertFixture(if (withDevice) "notifications-day-check-on.json" else "notifications-day-check-on-no-device.json", json, folder)
            return json
        } finally {
            db.update("DELETE FROM push_subscription WHERE user_id = ?", owner)
            db.update("DELETE FROM energy_settings WHERE user_id = ?", owner)
            db.update("DELETE FROM notification_settings WHERE user_id = ?", owner)
        }
    }

    @Test
    fun `the day-check yes with a device that is on shows dayCheck true, dayCheckAt and reachesDevice true and matches the contract fixture`() {
        val json = dayCheckSettings(withDevice = true)

        assertThat(json).contains("\"dayCheck\":true", "\"dayCheckAt\":\"20:00\"", "\"reachesDevice\":true", "\"hidden\":[]")
    }

    @Test
    fun `the day-check yes without a device shows reachesDevice false and matches the contract fixture`() {
        val json = dayCheckSettings(withDevice = false)

        assertThat(json).contains("\"dayCheck\":true", "\"reachesDevice\":false", "\"hidden\":[]")
    }

    @Test
    fun `without a Garmin and with Energie off the notification settings hide workout, garmin and energyLow`() {
        put("/api/functions/garmin", """{"answer":"NO"}""").andExpect { status { isOk() } }
        for (fn in listOf("week", "food", "weight")) put("/api/functions/$fn", """{"on":true}""").andExpect { status { isOk() } }

        val json = hiddenSettings()

        assertFixture("notifications-hidden-none.json", json)
        assertThat(json).contains("\"hidden\":[\"workout\",\"garmin\",\"energyLow\",\"dayCheck\"]")
    }
}
