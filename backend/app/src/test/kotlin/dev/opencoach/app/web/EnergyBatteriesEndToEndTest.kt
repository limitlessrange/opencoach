package dev.opencoach.app.web

import dev.opencoach.app.support.ALLOWED_ORIGIN
import dev.opencoach.app.support.MutableClock
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.http.MediaType
import org.springframework.test.json.JsonCompareMode
import org.springframework.test.web.servlet.delete
import java.nio.file.Files
import java.nio.file.Path
import java.time.Instant

/**
 * ADR 0035 sections 5 and 9 (batch BT2) on real Postgres in the zone Europe/Amsterdam: the day response with `batteries`, the PUT, its errors, the retired
 * check and the consent, and the contract fixtures the clients copy (`docs/adr/0035-fixtures/`), produced by STRICT shape tests
 * (`GARMINCOACH_WRITE_FIXTURES=1` writes them). The clock stands on 2026-12-07T15:00Z (16:00 local, group B). Synthetic data only; Garmin is never called.
 * Auth is off (the owner is the user); isolation between users is in `CrossUserIsolationTest`.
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
class EnergyBatteriesEndToEndTest : OnboardingWebTestBase() {

    private val todayText = "2026-12-07"
    private val yesterday = "2026-12-06"
    private val past = "2026-12-03"

    private fun clean() {
        for (table in listOf("energy_exercise", "energy_battery_answer", "energy_battery_day", "energy_question", "energy_moment", "energy_category", "fatigue_check", "energy_settings", "notification_settings")) db.update("DELETE FROM $table")
    }

    @BeforeEach
    fun clockAndClean() {
        clean()
        (clock as MutableClock).now = Instant.parse("2026-12-07T15:00:00Z")
        // The person has answered the reminder question (no), so the older fixtures stay as they were; the tests of the question reopen it with [reopenQuestion].
        put("/api/notifications/day-check", """{"on":false}""").andExpect { status { isOk() } }
    }

    private fun reopenQuestion() {
        db.update("UPDATE notification_settings SET type_day_check = NULL")
    }

    private fun askDay() {
        (clock as MutableClock).now = Instant.parse("2026-12-28T15:00:00Z")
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

    // ------------------------------------------------------------------------------------------------ the day

    @Test
    fun `a day with nothing answered carries the nine statements of today and matches the contract fixture`() {
        consent()
        storeKey()

        val json = day()

        fixture("battery-day-new.json", json)
        assertThat(json).contains(
            "\"date\":\"2026-12-07\"", "\"consentVersion\":\"energie-2\"", "\"batteries\":{\"editable\":true,\"items\":[",
            "\"scores\":{\"BODY\":null,\"FEELING\":null,\"MIND\":null},\"overLimit\":null,\"answered\":0,\"total\":10,\"complete\":false,\"updatedAt\":null}",
        )
        // 2026-12-07 is group B: per part the anchor and the group's two, in this order
        val keys = Regex("\"key\":\"([A-Z_]+)\"").findAll(json.substringAfter("\"batteries\":")).map { it.groupValues[1] }.toList()
        assertThat(keys).containsExactly(
            "BODY_STRENGTH", "BODY_AFTER_BREAK", "BODY_PAIN", "FEELING_CALM", "FEELING_COPE", "FEELING_NEEDS", "MIND_CLEAR", "MIND_FOCUS", "MIND_CONVERSATION",
        )
    }

    @Test
    fun `a partly answered day shows the answers, one part score and the count and matches the contract fixture`() {
        consent()
        storeKey()
        put("/api/energy/batteries/$todayText", """{"answers":{"BODY_STRENGTH":3,"BODY_AFTER_BREAK":2,"FEELING_CALM":1}}""").andExpect { status { isOk() } }

        val json = day()

        fixture("battery-day-partial.json", json)
        assertThat(json).contains(
            "{\"key\":\"BODY_STRENGTH\",\"battery\":\"BODY\",\"anchor\":true,\"answer\":3}", "{\"key\":\"BODY_PAIN\",\"battery\":\"BODY\",\"anchor\":false,\"answer\":null}",
            "\"scores\":{\"BODY\":63,\"FEELING\":null,\"MIND\":null},\"overLimit\":null,\"answered\":3,\"total\":10,\"complete\":false,\"updatedAt\":\"2026-12-07T15:00:00Z\"",
        )
    }

    @Test
    fun `a complete day with one statement skipped and over-limit yes matches the contract fixture`() {
        consent()
        storeKey()
        put(
            "/api/energy/batteries/$todayText",
            """{"answers":{"BODY_STRENGTH":4,"BODY_AFTER_BREAK":3,"FEELING_CALM":2,"FEELING_COPE":2,"FEELING_NEEDS":1,"MIND_CLEAR":4,"MIND_FOCUS":3,"MIND_CONVERSATION":4},"overLimit":true}""",
        ).andExpect { status { isOk() } }

        val json = day()

        fixture("battery-day-complete.json", json)
        assertThat(json).contains("\"scores\":{\"BODY\":88,\"FEELING\":42,\"MIND\":92},\"overLimit\":true,\"answered\":9,\"total\":10,\"complete\":true")
        assertThat(json).contains("{\"key\":\"BODY_PAIN\",\"battery\":\"BODY\",\"anchor\":false,\"answer\":null}")
    }

    @Test
    fun `yesterday with an old check and no answers has no battery card and still shows the old answer, and matches the contract fixture`() {
        consent()
        storeKey()
        db.update(
            "INSERT INTO fatigue_check (user_id, calendar_date, level, over_limit, answered_at, updated_at) VALUES (?, ?::date, 4, true, ?::timestamptz, ?::timestamptz)",
            owner, yesterday, "2026-12-06T19:00:00Z", "2026-12-06T19:00:00Z",
        )

        reopenQuestion()
        val json = day(yesterday)

        fixture("battery-day-old-check.json", json)
        assertThat(json).describedAs("not today: nothing to ask").doesNotContain("askReminderAt")
        assertThat(json).contains("\"batteries\":null", "\"check\":{\"level\":4,\"overLimit\":true,\"answeredAt\":\"2026-12-06T19:00:00Z\"}")
    }

    @Test
    fun `a past date with answers is shown without being editable and matches the contract fixture`() {
        consent()
        storeKey()
        db.update("INSERT INTO energy_battery_day (user_id, calendar_date, over_limit, created_at, updated_at) VALUES (?, ?::date, false, ?::timestamptz, ?::timestamptz)", owner, past, "2026-12-03T18:00:00Z", "2026-12-03T18:30:00Z")
        for ((item, answer) in listOf("BODY_STRENGTH" to 2, "BODY_WOKE_RESTED" to 3, "FEELING_CALM" to 4, "MIND_CLEAR" to 1)) {
            db.update("INSERT INTO energy_battery_answer (user_id, calendar_date, item, answer, answered_at) VALUES (?, ?::date, ?, ?, ?::timestamptz)", owner, past, item, answer, "2026-12-03T18:30:00Z")
        }

        val json = day(past)

        fixture("battery-day-past.json", json)
        // 2026-12-03 is group A (3 days before 2026-12-06): the statements of that date, not of today
        assertThat(json).contains("\"editable\":false", "{\"key\":\"BODY_WOKE_RESTED\",\"battery\":\"BODY\",\"anchor\":false,\"answer\":3}", "\"updatedAt\":\"2026-12-03T18:30:00Z\"")
        // and no write for it is allowed
        put("/api/energy/batteries/$past", """{"answers":{"BODY_STRENGTH":1}}""").andExpect {
            status { isBadRequest() }
            jsonPath("$.field") { value("date") }
        }
        assertThat(day("2026-12-02")).describedAs("an older date without a day row has no card").contains("\"batteries\":null")
    }

    @Test
    fun `the day without a Garmin still carries the statements and matches the contract fixture`() {
        consent()
        put("/api/energy/batteries/$todayText", """{"answers":{"MIND_CLEAR":2}}""").andExpect { status { isOk() } }

        val json = day()

        fixture("battery-day-no-garmin.json", json)
        assertThat(json).contains("\"state\":\"NO_GARMIN\"", "\"batteries\":{\"editable\":true,")
        assertThat(json).describedAs("the question was answered").doesNotContain("askReminderAt")
        reopenQuestion()
        assertThat(day()).describedAs("also without a Garmin the open question is asked").contains("\"askReminderAt\":\"20:00\"")
    }

    @Test
    fun `without the current consent the day carries no statements`() {
        val json = day()

        assertThat(json).isEqualTo("""{"date":"2026-12-07","state":"CONSENT_MISSING","consentVersion":"energie-2"}""")
        db.update("INSERT INTO energy_settings (user_id, consent_version, consent_at, updated_at) VALUES (?, 'energie-1', now(), now())", owner)
        assertThat(day()).describedAs("the earlier consent version is outdated").isEqualTo("""{"date":"2026-12-07","state":"CONSENT_MISSING","consentVersion":"energie-2"}""")
    }

    // ------------------------------------------------------------------------------------------------ the writes

    @Test
    fun `a PUT answers with the batteries of that date and matches the contract fixture`() {
        consent()

        val json = body(
            put("/api/energy/batteries/$todayText", """{"answers":{"BODY_STRENGTH":3,"BODY_PAIN":2},"overLimit":false}""").andExpect {
                status { isOk() }
                jsonPath("$.editable") { value(true) }
                jsonPath("$.answered") { value(3) }
                jsonPath("$.scores.BODY") { value(63) }
            },
        )

        fixture("battery-put-200.json", json)
        assertThat(day()).describedAs("the PUT's 200 body is the day's batteries object").contains("\"batteries\":$json")
    }

    @Test
    fun `a PUT with a statement that is not on that date's list is BATTERY_INVALID item and matches the contract fixture`() {
        consent()

        val json = body(
            put("/api/energy/batteries/$todayText", """{"answers":{"BODY_STRENGTH":3,"BODY_WALK":2}}""").andExpect {
                status { isBadRequest() }
                jsonPath("$.code") { value("BATTERY_INVALID") }
                jsonPath("$.field") { value("item") }
            },
        )

        fixture("battery-put-invalid.json", json)
        assertThat(count("energy_battery_answer")).describedAs("all or nothing: the valid entry of the same body is not stored").isZero()
        assertThat(json).doesNotContain("BODY_WALK")
    }

    // ------------------------------------------------------------------------------------------------ the reminder question (ADR 0035 section 11)

    @Test
    fun `a day with nothing answered on 28 December carries nine statements and the reminder question, and matches the contract fixture`() {
        consent()
        storeKey()
        askDay()
        reopenQuestion()

        val json = day()

        fixture("battery-ask-new.json", json)
        val keys = Regex("\"key\":\"([A-Z_]+)\"").findAll(json.substringAfter("\"batteries\":")).map { it.groupValues[1] }.toList()
        assertThat(keys).describedAs("nine, the short list was taken back (section 11.17)").containsExactly(
            "BODY_STRENGTH", "BODY_AFTER_BREAK", "BODY_PAIN", "FEELING_CALM", "FEELING_COPE", "FEELING_NEEDS", "MIND_CLEAR", "MIND_FOCUS", "MIND_CONVERSATION",
        )
        assertThat(json).contains("\"date\":\"2026-12-28\"", "\"answered\":0,\"total\":10,\"complete\":false", "\"askReminderAt\":\"20:00\"")
    }

    @Test
    fun `a partly answered day with the question open matches the contract fixture`() {
        consent()
        storeKey()
        askDay()
        reopenQuestion()
        put("/api/energy/batteries/2026-12-28", """{"answers":{"BODY_STRENGTH":3,"BODY_AFTER_BREAK":2,"FEELING_CALM":1}}""").andExpect { status { isOk() } }

        val json = day()

        fixture("battery-ask-partial.json", json)
        assertThat(json).contains("\"scores\":{\"BODY\":63,\"FEELING\":null,\"MIND\":null}", "\"answered\":3,\"total\":10,\"complete\":false", "\"askReminderAt\":\"20:00\"")
    }

    @Test
    fun `a complete day with the question open matches the contract fixture`() {
        consent()
        storeKey()
        askDay()
        reopenQuestion()
        val json = body(
            put(
                "/api/energy/batteries/2026-12-28",
                """{"answers":{"BODY_STRENGTH":4,"BODY_AFTER_BREAK":3,"FEELING_CALM":2,"FEELING_COPE":2,"FEELING_NEEDS":1,"MIND_CLEAR":4,"MIND_FOCUS":3,"MIND_CONVERSATION":4},"overLimit":true}""",
            ).andExpect { status { isOk() } },
        )
        assertThat(json).describedAs("the PUT does not carry the reminder question").doesNotContain("askReminderAt")

        val read = day()

        fixture("battery-ask-complete.json", read)
        assertThat(read).contains("\"scores\":{\"BODY\":88,\"FEELING\":42,\"MIND\":92},\"overLimit\":true,\"answered\":9,\"total\":10,\"complete\":true", "\"askReminderAt\":\"20:00\"")
    }

    @Test
    fun `the reminder question is asked only for today, only while open, and is left out as a key otherwise`() {
        consent()
        storeKey()
        askDay()
        reopenQuestion()

        assertThat(day()).describedAs("today, open").contains("\"askReminderAt\":\"20:00\"")
        assertThat(day("2026-12-27")).describedAs("yesterday").doesNotContain("askReminderAt")

        post("/api/notifications/pause", """{"until":"7d"}""").andExpect { status { isOk() } }
        assertThat(day()).describedAs("a pause does not change the question").contains("askReminderAt")

        put("/api/notifications/day-check", """{"on":true}""").andExpect { status { isOk() } }
        assertThat(day()).describedAs("yes").doesNotContain("askReminderAt")
        put("/api/notifications/day-check", """{"on":false}""").andExpect { status { isOk() } }
        assertThat(day()).describedAs("no").doesNotContain("askReminderAt")

        reopenQuestion()
        put("/api/notifications/settings", """{"enabled":true,"types":{"workout":true,"weighIn":false,"bodyCheck":true,"garmin":true,"week":false,"dayCheck":false},"weighCadence":"OFF","quietFrom":"21:30","quietTo":"07:00","dailyCap":2,"details":false,"language":"nl"}""")
            .andExpect { status { isOk() } }
        assertThat(day()).describedAs("a settings page that sends dayCheck false is not an answer").contains("\"askReminderAt\":\"20:00\"")
    }

    @Test
    fun `without the consent the day has no reminder question and quiet hours over nine in the evening move it earlier`() {
        reopenQuestion()
        askDay()
        assertThat(day()).describedAs("CONSENT_MISSING").isEqualTo("""{"date":"2026-12-28","state":"CONSENT_MISSING","consentVersion":"energie-2"}""")

        consent()
        put("/api/notifications/settings", """{"enabled":true,"types":{"workout":true,"weighIn":false,"bodyCheck":true,"garmin":true,"week":false},"weighCadence":"OFF","quietFrom":"20:30","quietTo":"07:00","dailyCap":2,"details":false,"language":"nl"}""")
            .andExpect { status { isOk() } }
        reopenQuestion()
        assertThat(day()).describedAs("quiet hours from 20:30: 19:30").contains("\"askReminderAt\":\"19:30\"")
    }

    @Test
    fun `the old check answers 410 CHECK_RETIRED and matches the contract fixture`() {
        consent()

        val json = body(
            put("/api/energy/check/$todayText", """{"level":3}""").andExpect {
                status { isGone() }
                jsonPath("$.code") { value("CHECK_RETIRED") }
            },
        )

        fixture("check-retired-410.json", json)
        mvc.delete("/api/energy/check/$todayText") {
            header("Origin", ALLOWED_ORIGIN)
            contentType = MediaType.APPLICATION_JSON
        }.andExpect { status { isGone() } }
    }

    // ------------------------------------------------------------------------------------------------ the consent

    @Test
    fun `a person who never agreed gets the current version and no accepted fields, and the answer matches the contract fixture`() {
        val none = body(get("/api/energy/consent").andExpect { status { isOk() } })

        fixture("energy-consent-none.json", none)
        assertThat(none).contains("\"version\":\"energie-2\"", "\"acceptedVersion\":null", "\"acceptedAt\":null")
    }

    @Test
    fun `a person who agreed to energie-1 is outdated, agrees again to energie-2, and both answers match the contract fixtures`() {
        db.update("INSERT INTO energy_settings (user_id, consent_version, consent_at, updated_at) VALUES (?, 'energie-1', ?::timestamptz, ?::timestamptz)", owner, "2026-12-01T10:00:00Z", "2026-12-01T10:00:00Z")

        val outdated = body(get("/api/energy/consent").andExpect { status { isOk() } })

        fixture("energy-consent-outdated.json", outdated)
        assertThat(outdated).contains("\"version\":\"energie-2\"", "\"acceptedVersion\":\"energie-1\"")
        put("/api/energy/batteries/$todayText", """{"answers":{"BODY_STRENGTH":3}}""").andExpect {
            status { isConflict() }
            jsonPath("$.code") { value("ENERGY_CONSENT_REQUIRED") }
        }
        post("/api/energy/consent", """{"version":"energie-1"}""").andExpect {
            status { isBadRequest() }
            jsonPath("$.code") { value("CONSENT_VERSION_MISMATCH") }
        }

        val agreed = body(post("/api/energy/consent", """{"version":"energie-2"}""").andExpect { status { isOk() } })

        fixture("energy-consent-current.json", agreed)
        assertThat(body(get("/api/energy/consent"))).describedAs("the GET after agreeing has the same shape").isEqualTo(agreed)
        assertThat(agreed).contains("\"acceptedVersion\":\"energie-2\"", "\"acceptedAt\":\"2026-12-07T15:00:00Z\"")
        put("/api/energy/batteries/$todayText", """{"answers":{"BODY_STRENGTH":3}}""").andExpect { status { isOk() } }
    }

    private companion object {
        val FIXTURES_0035: Path = Path.of("../../docs/adr/0035-fixtures")
    }
}
