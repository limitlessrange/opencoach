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
import org.springframework.http.MediaType
import org.springframework.test.web.servlet.ResultActionsDsl
import org.springframework.test.web.servlet.delete
import java.time.Duration

/**
 * ADR 0034 sections 1, 2 and 9 (batch E2) on real Postgres: `energy` and `onCountAll` in `GET /api/functions`, `PUT /api/functions/energy`, the consent,
 * the settings, the display settings with the `gc-display` cookie, the wipe, the check order (auth, shape 400, consent 409, field 400) and EB5 (every
 * Energie write without the current consent is 409). Auth is off here (the owner is the user); isolation between users is in `CrossUserIsolationTest`.
 */
class EnergyFunctionEndToEndTest : OnboardingWebTestBase() {

    private fun delete(path: String): ResultActionsDsl = mvc.delete(path) {
        header("Origin", ALLOWED_ORIGIN)
        contentType = MediaType.APPLICATION_JSON
    }

    private fun consent() {
        post("/api/energy/consent", """{"version":"energie-2"}""").andExpect { status { isOk() } }
    }

    private fun energyOn() {
        consent()
        put("/api/functions/energy", """{"on":true}""").andExpect { status { isOk() } }
    }

    private fun cookies(result: ResultActionsDsl): List<String> = result.andReturn().response.getHeaders("Set-Cookie")

    private fun cleanEnergyTables() {
        db.update("DELETE FROM energy_settings")
        db.update("DELETE FROM user_display")
    }

    @BeforeEach
    fun cleanBefore() = cleanEnergyTables()

    @AfterEach
    fun cleanAfter() = cleanEnergyTables()

    // ------------------------------------------------------------------------------------------------ GET /api/functions

    @Test
    fun `GET api functions shows energy and onCountAll and keeps onCount`() {
        val before = get("/api/functions").andExpect {
            status { isOk() }
            jsonPath("$.energy.on") { value(false) }
            jsonPath("$.energy.why") { value(null) }
            jsonPath("$.energy.consent") { value("NONE") }
        }
        val onCount = checkNotNull(Regex("\"onCount\":(\\d+)").find(body(before))).groupValues[1].toInt()
        get("/api/functions").andExpect { jsonPath("$.onCountAll") { value(onCount) } }

        consent()
        get("/api/functions").andExpect {
            jsonPath("$.energy.on") { value(false) }
            jsonPath("$.energy.consent") { value("CURRENT") }
        }
        put("/api/functions/energy", """{"on":true}""").andExpect {
            status { isOk() }
            jsonPath("$.energy.on") { value(true) }
            jsonPath("$.energy.consent") { value("CURRENT") }
            jsonPath("$.onCount") { value(onCount) }
            jsonPath("$.onCountAll") { value(onCount + 1) }
        }
        assertThat(db.queryForMap("SELECT energy_on, energy_chosen FROM user_functions WHERE user_id = ?", owner).values).containsExactly(true, true)
    }

    @Test
    fun `an older consent version shows OUTDATED and is no consent`() {
        db.update("INSERT INTO energy_settings (user_id, consent_version, consent_at, updated_at) VALUES (?, 'energie-0', now(), now())", owner)

        get("/api/functions").andExpect { jsonPath("$.energy.consent") { value("OUTDATED") } }
        put("/api/functions/energy", """{"on":true}""").andExpect {
            status { isConflict() }
            jsonPath("$.code") { value("ENERGY_CONSENT_REQUIRED") }
        }
        put("/api/energy/settings", """{"threshold":30}""").andExpect { status { isConflict() } }
        get("/api/energy/consent").andExpect {
            jsonPath("$.version") { value("energie-2") }
            jsonPath("$.acceptedVersion") { value("energie-0") }
        }

        consent()
        get("/api/functions").andExpect { jsonPath("$.energy.consent") { value("CURRENT") } }
    }

    @Test
    fun `switching Energie off never needs consent and the coach lists never name Energie`() {
        put("/api/functions/energy", """{"on":false}""").andExpect {
            status { isOk() }
            jsonPath("$.energy.on") { value(false) }
            jsonPath("$.coachOff[?(@ == 'ENERGY')]") { isEmpty() }
        }
        assertThat(db.queryForMap("SELECT energy_on, energy_chosen FROM user_functions WHERE user_id = ?", owner).values).containsExactly(false, true)
    }

    @Test
    fun `a bad function name or body is the shape 400 before anything else`() {
        put("/api/functions/energie", """{"on":true}""").andExpect { status { isBadRequest() } }
        put("/api/functions/energy", """{"on":"yes"}""").andExpect { status { isBadRequest() } }
        put("/api/functions/energy", """{}""").andExpect {
            status { isBadRequest() }
            jsonPath("$.code") { value("INVALID_PARAMETER") }
        }
    }

    // ------------------------------------------------------------------------------------------------ EB5

    @Test
    fun `every Energie write without consent is 409 and stores nothing`() {
        val writes = listOf(
            "PUT" to ("/api/functions/energy" to """{"on":true}"""),
            "PUT" to ("/api/energy/settings" to """{"heartRateMedication":true,"threshold":30}"""),
            "PUT" to ("/api/energy/settings" to """{"threshold":30}"""),
            "PUT" to ("/api/energy/settings" to """{"heartRateMedication":null}"""),
            // Check order: the consent 409 comes before the field 400.
            "PUT" to ("/api/energy/settings" to """{"threshold":7}"""),
            "PUT" to ("/api/energy/settings" to """{"threshold":"high","heartRateMedication":"x"}"""),
            "PUT" to ("/api/energy/settings" to """{}"""),
            "PUT" to ("/api/energy/settings" to """{"questions":false}"""),
            "PUT" to ("/api/energy/settings" to """{"questions":"off"}"""),
        )
        for ((method, call) in writes) {
            val (path, json) = call
            val result = if (method == "PUT") put(path, json) else post(path, json)
            result.andExpect {
                status { isConflict() }
                jsonPath("$.code") { value("ENERGY_CONSENT_REQUIRED") }
            }
        }
        assertThat(count("energy_settings")).isZero()
        assertThat(count("user_functions")).describedAs("a refused switch does not even fix the defaults").isZero()
        get("/api/energy/settings").andExpect {
            status { isOk() }
            jsonPath("$.heartRateMedication") { value(null) }
            jsonPath("$.threshold") { value(25) }
        }

        consent()
        put("/api/energy/settings", """{"threshold":30}""").andExpect { status { isOk() } }
        put("/api/functions/energy", """{"on":true}""").andExpect { status { isOk() } }
    }

    // ------------------------------------------------------------------------------------------------ consent

    @Test
    fun `the consent is idempotent and a second call keeps the first acceptedAt`() {
        get("/api/energy/consent").andExpect {
            status { isOk() }
            jsonPath("$.version") { value("energie-2") }
            jsonPath("$.acceptedVersion") { value(null) }
            jsonPath("$.acceptedAt") { value(null) }
        }
        post("/api/energy/consent", """{"version":"energie-2"}""").andExpect {
            status { isOk() }
            jsonPath("$.acceptedVersion") { value("energie-2") }
            jsonPath("$.acceptedAt") { value(NOW.toString()) }
        }
        (clock as MutableClock).now = NOW.plus(Duration.ofDays(2))

        post("/api/energy/consent", """{"version":"energie-2"}""").andExpect {
            status { isOk() }
            jsonPath("$.acceptedAt") { value(NOW.toString()) }
        }
        get("/api/energy/consent").andExpect { jsonPath("$.acceptedAt") { value(NOW.toString()) } }
        assertThat(count("energy_settings")).isEqualTo(1)
    }

    @Test
    fun `a consent for another version is 400 CONSENT_VERSION_MISMATCH and stores nothing, a bad body is the shape 400`() {
        post("/api/energy/consent", """{"version":"energie-1"}""").andExpect {
            status { isBadRequest() }
            jsonPath("$.code") { value("CONSENT_VERSION_MISMATCH") }
        }
        post("/api/energy/consent", """{"version":1}""").andExpect {
            status { isBadRequest() }
            jsonPath("$.code") { value("INVALID_PARAMETER") }
        }
        post("/api/energy/consent", """{}""").andExpect { status { isBadRequest() } }
        post("/api/energy/consent", """["energie-2"]""").andExpect { status { isBadRequest() } }
        assertThat(count("energy_settings")).isZero()
    }

    // ------------------------------------------------------------------------------------------------ settings

    @Test
    fun `an absent key keeps the stored value and an explicit null clears the medication answer`() {
        consent()
        put("/api/energy/settings", """{"heartRateMedication":true,"threshold":40}""").andExpect {
            status { isOk() }
            jsonPath("$.heartRateMedication") { value(true) }
            jsonPath("$.threshold") { value(40) }
        }
        put("/api/energy/settings", """{"threshold":35}""").andExpect {
            jsonPath("$.heartRateMedication") { value(true) }
            jsonPath("$.threshold") { value(35) }
        }
        put("/api/energy/settings", """{"heartRateMedication":false, "unknown": 1}""").andExpect {
            jsonPath("$.heartRateMedication") { value(false) }
            jsonPath("$.threshold") { value(35) }
        }
        put("/api/energy/settings", """{"heartRateMedication":null}""").andExpect {
            jsonPath("$.heartRateMedication") { value(null) }
            jsonPath("$.threshold") { value(35) }
        }
        get("/api/energy/settings").andExpect {
            jsonPath("$.heartRateMedication") { value(null) }
            jsonPath("$.threshold") { value(35) }
        }
        put("/api/energy/settings", """{}""").andExpect { jsonPath("$.threshold") { value(35) } }
    }

    @Test
    fun `the questions switch starts on, is kept when absent and refuses null and anything that is not a boolean`() {
        get("/api/energy/settings").andExpect { jsonPath("$.questions") { value(true) } }
        consent()
        put("/api/energy/settings", """{"questions":false}""").andExpect {
            status { isOk() }
            jsonPath("$.questions") { value(false) }
            jsonPath("$.threshold") { value(25) }
        }
        put("/api/energy/settings", """{"threshold":35}""").andExpect { jsonPath("$.questions") { value(false) } }
        for (bad in listOf("null", "\"true\"", "1", "[]")) {
            put("/api/energy/settings", """{"questions":$bad,"threshold":40}""").andExpect {
                status { isBadRequest() }
                jsonPath("$.code") { value("ENERGY_SETTINGS_INVALID") }
                jsonPath("$.field") { value("questions") }
            }
        }
        get("/api/energy/settings").andExpect {
            jsonPath("$.questions") { value(false) }
            jsonPath("$.threshold") { value(35) }
        }

        // The wipe takes the row, and with it the switch: on again.
        delete("/api/energy").andExpect { status { isNoContent() } }
        consent()
        get("/api/energy/settings").andExpect { jsonPath("$.questions") { value(true) } }
    }

    @Test
    fun `a threshold outside 5 to 60 in steps of 5 or a wrong type is 400 ENERGY_SETTINGS_INVALID with the field and changes nothing`() {
        consent()
        put("/api/energy/settings", """{"heartRateMedication":true,"threshold":45}""").andExpect { status { isOk() } }

        for (bad in listOf("0", "4", "7", "26", "61", "65", "-5", "25.5", "\"30\"", "null", "true", "9999999999")) {
            put("/api/energy/settings", """{"threshold":$bad}""").andExpect {
                status { isBadRequest() }
                jsonPath("$.code") { value("ENERGY_SETTINGS_INVALID") }
                jsonPath("$.field") { value("threshold") }
            }
        }
        put("/api/energy/settings", """{"heartRateMedication":"yes","threshold":30}""").andExpect {
            status { isBadRequest() }
            jsonPath("$.code") { value("ENERGY_SETTINGS_INVALID") }
            jsonPath("$.field") { value("heartRateMedication") }
        }
        put("/api/energy/settings", """[1]""").andExpect {
            status { isBadRequest() }
            jsonPath("$.code") { value("INVALID_PARAMETER") }
        }
        get("/api/energy/settings").andExpect {
            jsonPath("$.heartRateMedication") { value(true) }
            jsonPath("$.threshold") { value(45) }
        }
        for (good in listOf(5, 25, 60)) {
            put("/api/energy/settings", """{"threshold":$good}""").andExpect { jsonPath("$.threshold") { value(good) } }
        }
    }

    @Test
    fun `the Energie settings are in no log line, not on success and not on a refusal, and their classes print nothing`() {
        val logger = LoggerFactory.getLogger(Logger.ROOT_LOGGER_NAME) as Logger
        val appender = ListAppender<ILoggingEvent>().apply { start() }
        // DEBUG for our own code. Not for the root: Spring MVC at DEBUG prints the request body ("Read application/json to [{...}]"), which is the
        // framework's, off in production (INFO) and reported to the lead as a deployment rule.
        val ours = LoggerFactory.getLogger("dev.opencoach") as Logger
        val previousOurs = ours.level
        ours.level = Level.DEBUG
        // INFO as in production: a class with `logging.level.org.springframework.web=DEBUG` that ran earlier in this JVM leaves it at DEBUG
        val springWeb = LoggerFactory.getLogger("org.springframework.web") as Logger
        val previousSpringWeb = springWeb.level
        springWeb.level = Level.INFO
        logger.addAppender(appender)
        try {
            ours.debug("canary")
            put("/api/energy/settings", """{"heartRateMedication":true,"threshold":55}""").andExpect { status { isConflict() } }
            consent()
            put("/api/energy/settings", """{"heartRateMedication":true,"threshold":55}""").andExpect { status { isOk() } }
            put("/api/energy/settings", """{"heartRateMedication":true,"threshold":56}""").andExpect { status { isBadRequest() } }
            get("/api/energy/settings").andExpect { status { isOk() } }
        } finally {
            logger.detachAppender(appender)
            ours.level = previousOurs
            springWeb.level = previousSpringWeb
        }

        assertThat(appender.list.map { it.formattedMessage }).describedAs("the capture works at DEBUG (canary)").contains("canary")
        assertThat(appender.list.map { it.formattedMessage }.filter { it != "canary" }).describedAs("our code logs nothing on these paths").isEmpty()
        val text = appender.list.joinToString("\n") { "${it.formattedMessage} ${it.throwableProxy?.message.orEmpty()}" }
        assertThat(text).doesNotContain("heartRateMedication", "threshold", "EnergySettings")
        assertThat(text).doesNotContainPattern("\\b55\\b").doesNotContainPattern("\\b56\\b")
        assertThat(text).doesNotContainPattern("(?i)medication\\W{0,4}(true|false)")
        assertThat(EnergySettingsResponse(true, 55, true, true).toString()).doesNotContain("55", "true")
    }

    // ------------------------------------------------------------------------------------------------ display and the gc-display cookie

    @Test
    fun `PUT api display sets the gc-display cookie like gc-fn and every GET does too`() {
        val first = get("/api/display").andExpect {
            status { isOk() }
            jsonPath("$.largeText") { value(false) }
            jsonPath("$.startScreen") { value("TODAY") }
            jsonPath("$.storedStartScreen") { value("TODAY") }
            jsonPath("$.colourMode") { value("SYSTEM") }
            jsonPath("$.accent") { value("VOLT") }
        }
        assertThat(cookies(first)).singleElement().asString().startsWith("gc-display=00SV;")

        val large = put("/api/display", """{"largeText":true}""").andExpect {
            status { isOk() }
            jsonPath("$.largeText") { value(true) }
            jsonPath("$.startScreen") { value("TODAY") }
        }
        val cookie = cookies(large).single()
        assertThat(cookie).startsWith("gc-display=10SV;").contains("Path=/", "Max-Age=31536000", "SameSite=Lax").doesNotContain("HttpOnly", "Secure")

        energyOn()
        val energy = put("/api/display", """{"startScreen":"ENERGY"}""").andExpect {
            status { isOk() }
            jsonPath("$.largeText") { value(true) }
            jsonPath("$.startScreen") { value("ENERGY") }
            jsonPath("$.storedStartScreen") { value("ENERGY") }
        }
        assertThat(cookies(energy).single()).startsWith("gc-display=11SV;")
        assertThat(cookies(put("/api/display", """{"largeText":false}"""))).singleElement().asString().startsWith("gc-display=01SV;")
        assertThat(cookies(get("/api/display"))).singleElement().asString().startsWith("gc-display=01SV;")
    }

    @Test
    fun `colour mode and accent are stored, served by GET and carried by the cookie`() {
        val set = put("/api/display", """{"colourMode":"DARK","accent":"FLARE"}""").andExpect {
            status { isOk() }
            jsonPath("$.colourMode") { value("DARK") }
            jsonPath("$.accent") { value("FLARE") }
        }
        assertThat(cookies(set)).singleElement().asString().startsWith("gc-display=00DF;")
        get("/api/display").andExpect {
            jsonPath("$.colourMode") { value("DARK") }
            jsonPath("$.accent") { value("FLARE") }
            jsonPath("$.largeText") { value(false) }
        }
        assertThat(cookies(get("/api/display"))).singleElement().asString().startsWith("gc-display=00DF;")
        // Absent keeps them.
        assertThat(cookies(put("/api/display", """{"largeText":true}"""))).singleElement().asString().startsWith("gc-display=10DF;")
        assertThat(cookies(put("/api/display", """{"colourMode":"LIGHT","accent":"PULSE"}"""))).singleElement().asString().startsWith("gc-display=10LP;")
    }

    @Test
    fun `a bad colour mode or accent is 400 DISPLAY_INVALID with the field, no cookie, and the stored values stay`() {
        put("/api/display", """{"colourMode":"DARK","accent":"FLARE"}""").andExpect { status { isOk() } }

        val badMode = put("/api/display", """{"colourMode":"BLUE","accent":"PULSE"}""").andExpect {
            status { isBadRequest() }
            jsonPath("$.code") { value("DISPLAY_INVALID") }
            jsonPath("$.field") { value("colourMode") }
        }
        assertThat(cookies(badMode)).isEmpty()
        assertThat(badMode.andReturn().response.contentAsString).doesNotContain("BLUE")
        val badAccent = put("/api/display", """{"accent": 3}""").andExpect {
            status { isBadRequest() }
            jsonPath("$.code") { value("DISPLAY_INVALID") }
            jsonPath("$.field") { value("accent") }
        }
        assertThat(cookies(badAccent)).isEmpty()
        put("/api/display", """{"colourMode":null}""").andExpect { status { isBadRequest() } }
        assertThat(db.queryForMap("SELECT colour_mode, accent FROM user_display WHERE user_id = ?", owner).values).containsExactly("DARK", "FLARE")
    }

    @Test
    fun `the cookie follows the effective start screen when Energie is switched off and on`() {
        energyOn()
        put("/api/display", """{"startScreen":"ENERGY","largeText":true}""").andExpect { status { isOk() } }

        val off = put("/api/functions/energy", """{"on":false}""").andExpect { status { isOk() } }
        assertThat(cookies(off).single()).describedAs("effective start screen is TODAY while off").startsWith("gc-display=10SV;")
        get("/api/display").andExpect {
            jsonPath("$.startScreen") { value("TODAY") }
            jsonPath("$.storedStartScreen") { value("ENERGY") }
        }

        val on = put("/api/functions/energy", """{"on":true}""").andExpect { status { isOk() } }
        assertThat(cookies(on).single()).startsWith("gc-display=11SV;")
        assertThat(cookies(put("/api/functions/food", """{"on":true}"""))).describedAs("another switch writes no cookie").isEmpty()
    }

    @Test
    fun `startScreen ENERGY while Energie is off is 409 ENERGY_OFF and writes nothing`() {
        put("/api/display", """{"startScreen":"ENERGY"}""").andExpect {
            status { isConflict() }
            jsonPath("$.code") { value("ENERGY_OFF") }
        }
        // Check order: the 409 comes before the field 400 of another key.
        put("/api/display", """{"largeText":"yes","startScreen":"ENERGY"}""").andExpect {
            status { isConflict() }
            jsonPath("$.code") { value("ENERGY_OFF") }
        }
        assertThat(count("user_display")).isZero()
        put("/api/display", """{"startScreen":"TODAY","largeText":true}""").andExpect { status { isOk() } }
    }

    @Test
    fun `a bad display value is 400 DISPLAY_INVALID with the field, a bad body the shape 400, and nothing changes`() {
        energyOn()
        put("/api/display", """{"largeText":true,"startScreen":"ENERGY"}""").andExpect { status { isOk() } }

        put("/api/display", """{"startScreen":"WEEK"}""").andExpect {
            status { isBadRequest() }
            jsonPath("$.code") { value("DISPLAY_INVALID") }
            jsonPath("$.field") { value("startScreen") }
        }
        put("/api/display", """{"startScreen":3}""").andExpect { jsonPath("$.field") { value("startScreen") } }
        put("/api/display", """{"largeText":"yes"}""").andExpect {
            status { isBadRequest() }
            jsonPath("$.field") { value("largeText") }
        }
        put("/api/display", """{"largeText":null}""").andExpect { status { isBadRequest() } }
        put("/api/display", """"large"""").andExpect {
            status { isBadRequest() }
            jsonPath("$.code") { value("INVALID_PARAMETER") }
        }
        get("/api/display").andExpect {
            jsonPath("$.largeText") { value(true) }
            jsonPath("$.startScreen") { value("ENERGY") }
        }
        put("/api/display", """{}""").andExpect {
            status { isOk() }
            jsonPath("$.largeText") { value(true) }
            jsonPath("$.startScreen") { value("ENERGY") }
        }
    }

    // ------------------------------------------------------------------------------------------------ the wipe

    @Test
    fun `the wipe turns Energie off and resets an Energie start screen`() {
        energyOn()
        put("/api/energy/settings", """{"heartRateMedication":true,"threshold":40}""").andExpect { status { isOk() } }
        put("/api/display", """{"largeText":true,"startScreen":"ENERGY"}""").andExpect { status { isOk() } }

        val wiped = delete("/api/energy").andExpect { status { isNoContent() } }

        assertThat(cookies(wiped).single()).startsWith("gc-display=10SV;")
        assertThat(count("energy_settings")).isZero()
        assertThat(db.queryForMap("SELECT energy_on, energy_chosen FROM user_functions WHERE user_id = ?", owner).values).containsExactly(false, true)
        assertThat(db.queryForMap("SELECT large_text, start_screen FROM user_display WHERE user_id = ?", owner).values).containsExactly(true, "TODAY")
        get("/api/functions").andExpect {
            jsonPath("$.energy.on") { value(false) }
            jsonPath("$.energy.consent") { value("NONE") }
        }
        get("/api/energy/settings").andExpect {
            jsonPath("$.heartRateMedication") { value(null) }
            jsonPath("$.threshold") { value(25) }
        }
        put("/api/functions/energy", """{"on":true}""").andExpect {
            status { isConflict() }
            jsonPath("$.code") { value("ENERGY_CONSENT_REQUIRED") }
        }
    }

    @Test
    fun `the wipe keeps Garmin data and the large text and is 204 also when nothing is stored`() {
        delete("/api/energy").andExpect { status { isNoContent() } }
        delete("/api/energy").andExpect { status { isNoContent() } }

        storeKey()
        foodDays(3)
        weighInDaysAgo(1)
        db.update("INSERT INTO daily_progress (user_id, calendar_date, observed_at, body_battery_latest, stress_high_seconds) VALUES (?, ?, now(), 55, 900)", owner, today)
        put("/api/display", """{"largeText":true}""").andExpect { status { isOk() } }
        energyOn()

        delete("/api/energy").andExpect { status { isNoContent() } }

        assertThat(count("garmin_food_day")).isEqualTo(3)
        assertThat(count("weight_entry")).isEqualTo(1)
        assertThat(db.queryForList("SELECT stress_high_seconds FROM daily_progress", Int::class.java)).containsExactly(900) // ADR 0005 "Stress totals"
        assertThat(db.queryForObject("SELECT large_text FROM user_display WHERE user_id = ?", Boolean::class.java, owner)).isTrue()
    }
}
