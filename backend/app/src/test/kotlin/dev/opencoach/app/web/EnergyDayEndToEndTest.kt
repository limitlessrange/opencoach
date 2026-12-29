package dev.opencoach.app.web

import dev.opencoach.app.support.ALLOWED_ORIGIN
import dev.opencoach.app.support.MutableClock
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.http.MediaType
import org.springframework.test.json.JsonCompareMode
import org.springframework.test.web.servlet.ResultActionsDsl
import org.springframework.test.web.servlet.delete
import java.nio.file.Files
import java.nio.file.Path
import java.time.Instant
import java.time.LocalDate

/**
 * ADR 0034 sections 6 and 9 (batch E5) on real Postgres: `GET /api/energy/day` in its four states over seeded days, and the contract fixtures the web
 * copies (`docs/adr/0034-fixtures/`), produced by STRICT shape tests (`GARMINCOACH_WRITE_FIXTURES=1` writes them). Synthetic data only; Garmin is the
 * loopback WireMock (never called here). Auth is off (the owner is the user); isolation between users is in `CrossUserIsolationTest`. The clock stands on
 * 2026-12-07 13:55Z, the zone is UTC. Moments, the check and the settings are written through the real endpoints.
 */
class EnergyDayEndToEndTest : OnboardingWebTestBase() {

    private val d = LocalDate.parse("2026-12-07")
    private val yesterday = d.minusDays(1)
    private val visit = "8f0c5a2e-3d41-4b7a-9c10-5d2e7a6b1f01"
    private val walk = "8f0c5a2e-3d41-4b7a-9c10-5d2e7a6b1f02"
    private val napMoment = "8f0c5a2e-3d41-4b7a-9c10-5d2e7a6b1f03"
    private val garden = "8f0c5a2e-3d41-4b7a-9c10-5d2e7a6b1f04"

    private val tables = listOf(
        "energy_exercise", "energy_battery_answer", "energy_battery_day", "energy_question", "energy_moment", "energy_category", "fatigue_check", "energy_settings", "body_battery", "daily_progress",
        "daily_summary", "sleep", "hrv", "notification_settings",
    )

    private fun clean() = db.execute("TRUNCATE ${tables.joinToString()} RESTART IDENTITY CASCADE")

    @BeforeEach
    fun cleanBefore() {
        clean()
        (clock as MutableClock).now = Instant.parse("2026-12-07T13:55:00Z")
        // The reminder question is answered (no): these fixtures are the day as ADR 0034 fixed it, without the key of ADR 0035 section 11.7 (that is in EnergyBatteriesEndToEndTest).
        put("/api/notifications/day-check", """{"on":false}""").andExpect { status { isOk() } }
    }

    @AfterEach
    fun cleanAfter() = clean()

    // ------------------------------------------------------------------------------------------------ the world

    private fun utc(date: LocalDate, hhmm: String): java.time.OffsetDateTime = Instant.parse("${date}T$hhmm:00Z").atOffset(java.time.ZoneOffset.UTC)

    private fun consent() {
        post("/api/energy/consent", """{"version":"energie-2"}""").andExpect { status { isOk() } }
    }

    private fun delete(path: String): ResultActionsDsl = mvc.delete(path) {
        header("Origin", ALLOWED_ORIGIN)
        contentType = MediaType.APPLICATION_JSON
    }

    private fun bodyBatteryDay(date: LocalDate) {
        db.update("INSERT INTO body_battery (user_id, calendar_date, raw, synced_at) VALUES (?, ?, '{}', now()) ON CONFLICT DO NOTHING", owner, date)
    }

    private fun reportPoint(date: LocalDate, hhmm: String, level: Int) {
        bodyBatteryDay(date)
        db.update("INSERT INTO body_battery_sample (user_id, calendar_date, ts, level) VALUES (?, ?, ?, ?)", owner, date, utc(date, hhmm), level)
    }

    private fun ownSample(date: LocalDate, hhmm: String, level: Int) {
        db.update(
            "INSERT INTO daily_progress (user_id, calendar_date, observed_at, body_battery_latest) VALUES (?, ?, ?, ?)",
            owner, date, utc(date, hhmm), level,
        )
    }

    private fun event(date: LocalDate, type: String, hhmm: String, seconds: Long?, impact: Int?) {
        bodyBatteryDay(date)
        db.update(
            "INSERT INTO body_battery_event (user_id, calendar_date, event_type, start_utc, duration_s, impact) VALUES (?, ?, ?, ?, ?, ?)",
            owner, date, type, utc(date, hhmm), seconds, impact,
        )
    }

    /** The night and day rows of one date; the wake sample is Garmin's report point at the wake time (06:30). */
    private fun wellnessDay(date: LocalDate, sleepSeconds: Int, restingHr: Int, hrv: Int, stress: Int, wakeLevel: Int?) {
        db.update(
            "INSERT INTO daily_summary (user_id, calendar_date, resting_heart_rate, stress_avg, raw, synced_at) VALUES (?, ?, ?, ?, '{}', now())",
            owner, date, restingHr, stress,
        )
        db.update(
            "INSERT INTO sleep (user_id, calendar_date, sleep_seconds, sleep_end, first_synced_at, raw, synced_at) VALUES (?, ?, ?, ?, ?, '{}', now())",
            owner, date, sleepSeconds, utc(date, "06:30"), utc(date, "06:30"),
        )
        db.update("INSERT INTO hrv (user_id, calendar_date, last_night_avg, status, raw, synced_at) VALUES (?, ?, ?, 'BALANCED', '{}', now())", owner, date, hrv)
        if (wakeLevel != null) reportPoint(date, "06:30", wakeLevel)
    }

    /**
     * 20 earlier days of the person's own normal plus today's night, so every baseline is valid. [todayWake] null = today's Body Battery report has
     * not arrived yet (sleep and HRV have), so today has no report point at all.
     */
    private fun wellnessHistory(todayWake: Int? = 62) {
        for (back in 1..20) {
            wellnessDay(d.minusDays(back.toLong()), 25_200 + (back % 4) * 600, 55 + back % 3, 38 + back % 5, 30 + back % 4, 68 + back % 5)
        }
        wellnessDay(d, 24_720, 58, 31, 34, todayWake)
    }

    /** The earlier days of [likeMornings]: low mornings (a short night, a low wake) with a covered Body Battery line, for the outlook's `likeToday`. */
    private val likeBacks = listOf(9, 11, 13, 15, 17, 19)

    /**
     * 40 earlier days of the person's own normal, six of them low mornings ([likeBacks], each with a line covering 08:00-20:00 and one dip), and a low
     * morning today: the outlook is LOWER and has six mornings like this one (ADR 0034 section 10.1).
     */
    private fun likeHistory() {
        for (back in 1..40) {
            val date = d.minusDays(back.toLong())
            if (back in likeBacks) {
                wellnessDay(date, 21_000, 64, 25, 40, 52)
                val dipTime = if (back % 4 == 1) "16:00" else "14:00"
                val dip = 24 + (back % 5) * 2
                for (time in listOf("08:00", "10:00", "12:00", "14:00", "16:00", "18:00", "20:00")) reportPoint(date, time, if (time == dipTime) dip else 80)
            } else {
                wellnessDay(date, 25_200 + (back % 4) * 600, 55 + back % 3, 38 + back % 5, 30 + back % 4, 68 + back % 5)
            }
        }
        wellnessDay(d, 21_600, 62, 27, 34, 55)
    }

    /** Eight earlier days each with one own sample at 13:30: the levels the band is made of (sorted 28 31 35 38 42 45 47 50). */
    private fun usualHistory() {
        listOf(35, 50, 28, 42, 38, 45, 31, 47).forEachIndexed { i, level ->
            ownSample(d.minusDays(i + 1L), "13:30", level)
            // E9 (section 10.3): the same days fall 6 between 09:45 and 11:30 (the usual drop around the visit of today) and 8 between 11:30 and 12:30
            ownSample(d.minusDays(i + 1L), "09:45", level + 18)
            ownSample(d.minusDays(i + 1L), "11:30", level + 12)
            ownSample(d.minusDays(i + 1L), "12:30", level + 4)
        }
    }

    /**
     * ADR 0034 section 22: the 28 days before today, each with a Body Battery point every quarter hour from 07:00 (so the 06:30 wake point stays the wake), flat at
     * a level of its own (36 to 48, so 41 is within the usual band at 13:45) and 16 lower from [crossing] on: a reading of 41 against the limit of 25 reaches it
     * exactly at [crossing] on every one of these days. The days in [skip] keep the line they have.
     */
    private fun aheadLines(crossing: String, skip: Set<Int> = emptySet()) {
        val at = crossing.substringBefore(':').toInt() * 60 + crossing.substringAfter(':').toInt()
        for (back in 1..28) {
            if (back in skip) continue
            val date = d.minusDays(back.toLong())
            val top = 36 + back % 13
            bodyBatteryDay(date)
            db.batchUpdate(
                "INSERT INTO body_battery_sample (user_id, calendar_date, ts, level) VALUES (?, ?, ?, ?) ON CONFLICT DO NOTHING",
                (420..1425 step 15).map { m -> arrayOf<Any>(owner, date, utc(date, "%02d:%02d".format(m / 60, m % 60)), if (m < at) top else top - 16) },
            )
        }
    }

    /** The earlier check (ADR 0035: no endpoint writes it any more; its rows stay and are shown), seeded as the earlier app left it. */
    private fun oldCheck(date: LocalDate, level: Int, overLimit: Boolean?) {
        db.update(
            "INSERT INTO fatigue_check (user_id, calendar_date, level, over_limit, answered_at, updated_at) VALUES (?, ?, ?, ?, ?, ?)",
            owner, date, level, overLimit, utc(date, "13:00"), utc(date, "13:00"),
        )
    }

    private fun putMoment(id: String, json: String) {
        put("/api/energy/moments/$id", json).andExpect { status { isOk() } }
    }

    /** Coarse Garmin (a few points, wake at 06:30) and own samples from 10:15: Garmin's night and wake, our own day. */
    private fun mixedDay() {
        storeKey()
        likeHistory()
        usualHistory()
        reportPoint(d, "00:00", 45)
        reportPoint(d, "03:00", 58)
        reportPoint(d, "09:45", 58)
        reportPoint(d, "12:00", 40)
        // the visit (10:00-11:30) costs 14 from the Garmin point at 09:45; the nap (12:00-12:40) brings 8 back, as Garmin's own NAP event says
        for ((time, level) in listOf("10:15" to 48, "11:30" to 44, "12:50" to 52, "13:30" to 30, "13:45" to 22)) ownSample(d, time, level)
        event(d, "NAP", "12:00", 2400, 8)
        event(d, "RECOVERY", "10:30", 1200, 3)
        event(d, "ACTIVITY", "08:10", 1800, -12)
        event(d, "SLEEP", "01:00", 28_800, 40)
        event(d, "STRESS", "09:30", 1500, -6)
    }

    private fun answersOf(day: LocalDate? = null): String = body(get("/api/energy/day" + (day?.let { "?date=$it" } ?: "")).andExpect { status { isOk() } })

    private fun assertDayFixture(name: String, actual: String) {
        if (System.getenv("GARMINCOACH_WRITE_FIXTURES") == "1") {
            Files.createDirectories(FIXTURES_0034)
            Files.writeString(FIXTURES_0034.resolve(name), pretty(actual) + "\n")
        }
        org.springframework.test.json.JsonComparator.of(JsonCompareMode.STRICT).assertIsMatch(Files.readString(FIXTURES_0034.resolve(name)), actual)
    }

    private fun pretty(json: String): String {
        val mapper = tools.jackson.databind.json.JsonMapper.builder().enable(tools.jackson.databind.SerializationFeature.INDENT_OUTPUT).build()
        return mapper.writeValueAsString(mapper.readTree(json))
    }

    // ------------------------------------------------------------------------------------------------ the contract fixtures

    @Test
    fun `the day view of a seeded day with a coarse Garmin curve and own samples matches the contract fixture`() {
        consent()
        mixedDay()
        put("/api/energy/settings", """{"heartRateMedication":true,"threshold":25}""").andExpect { status { isOk() } }
        post("/api/energy/categories", """{"name":"Wandelen","icon":"WALK"}""").andExpect { status { isCreated() } }
        putMoment(visit, """{"category":"VISIT","ownCategory":null,"at":"2026-12-07T10:00:00Z","minutes":90}""")
        putMoment(walk, """{"category":null,"ownCategory":1,"at":"2026-12-07T12:30:00Z","minutes":20}""")
        putMoment(napMoment, """{"category":"NAP","ownCategory":null,"at":"2026-12-07T12:00:00Z","minutes":40}""")
        oldCheck(d, 4, null)
        put("/api/energy/batteries/$d", """{"answers":{"BODY_STRENGTH":3,"BODY_AFTER_BREAK":2,"FEELING_CALM":1}}""").andExpect { status { isOk() } }

        val json = answersOf()

        assertDayFixture("energy-day-ok-mixed.json", json)
        assertThat(json).describedAs("the nine statements of 2026-12-07 (group B) with the answers and the part scores").contains(
            "\"batteries\":{\"editable\":true,\"items\":[{\"key\":\"BODY_STRENGTH\",\"battery\":\"BODY\",\"anchor\":true,\"answer\":3}," +
                "{\"key\":\"BODY_AFTER_BREAK\",\"battery\":\"BODY\",\"anchor\":false,\"answer\":2},{\"key\":\"BODY_PAIN\",\"battery\":\"BODY\",\"anchor\":false,\"answer\":null},",
            "\"scores\":{\"BODY\":63,\"FEELING\":null,\"MIND\":null}", "\"answered\":3,\"total\":10,\"complete\":false",
        )
        assertDayFixture("energy-categories.json", body(get("/api/energy/categories").andExpect { status { isOk() } }))
        assertThat(json).contains(
            "\"state\":\"OK\"", "\"source\":\"MIXED\"", "\"now\":{\"level\":22,\"at\":\"2026-12-07T13:45:00Z\",\"ageMinutes\":10,\"stale\":false}",
            "\"lowest\":{\"level\":22,", "\"valid\":true", "\"low\":31,\"high\":45", "\"comparison\":\"BELOW\"",
            "\"heartRateMedication\":true", "\"greyed\":[\"RESTING_HR\",\"HRV\"]", "\"check\":{\"level\":4,\"overLimit\":null,",
            "\"ownCategories\":[{\"id\":1,\"name\":\"Wandelen\",\"icon\":\"WALK\",\"archived\":false}]",
        )
        // Garmin's night and wake, then own samples; the 12:00 Garmin point lies after the first own sample and is not part of the line.
        assertThat(json).contains("\"points\":[{\"at\":\"2026-12-07T00:00:00Z\",\"level\":45}")
        assertThat(json).doesNotContain("\"at\":\"2026-12-07T12:00:00Z\",\"level\":40")
        assertThat(json).contains("\"at\":\"2026-12-07T09:45:00Z\",\"level\":58")
        assertThat(json).contains("\"firstOwnAt\":\"2026-12-07T10:15:00Z\"")
        // Only ACTIVITY, NAP and RECOVERY events; SLEEP and STRESS are left out; end = start + duration.
        assertThat(json).contains(
            "{\"type\":\"ACTIVITY\",\"start\":\"2026-12-07T08:10:00Z\",\"end\":\"2026-12-07T08:40:00Z\",\"impact\":-12}",
            "{\"type\":\"RECOVERY\",\"start\":\"2026-12-07T10:30:00Z\",\"end\":\"2026-12-07T10:50:00Z\",\"impact\":3}",
            "{\"type\":\"NAP\",\"start\":\"2026-12-07T12:00:00Z\",\"end\":\"2026-12-07T12:40:00Z\",\"impact\":8}",
        )
        assertThat(json).doesNotContain("\"type\":\"SLEEP\"", "\"type\":\"STRESS\"")
        // E9 (section 10): the outlook is READY and LOWER (a short night, a low wake); with medication HRV and resting HR are excluded, not counted
        assertThat(json).contains(
            "\"outlook\":{\"state\":\"READY\",\"level\":\"LOWER\",\"signals\":[{\"key\":\"SLEEP\",\"cmp\":\"BELOW\"},{\"key\":\"HRV\",\"cmp\":null,\"excluded\":true}," +
                "{\"key\":\"RESTING_HR\",\"cmp\":null,\"excluded\":true},{\"key\":\"BODY_BATTERY_AT_WAKE\",\"cmp\":\"BELOW\"}],\"likeToday\":{\"days\":6,",
        )
        // six mornings like this one, each with a covered line: the median of their lows and of the times of those lows (D15: inside 08:00-20:00)
        assertThat(json).contains("\"likeToday\":{\"days\":6,\"lowestMedian\":", "\"lowestAtMedian\":\"")
        // E9 (section 10.3, D15): the visit costs 14 from 09:45 to 11:30 against a usual drop of 6 between exactly those times: 8 more than usual
        assertThat(json).contains("\"effect\":{\"before\":58,\"after\":44,\"delta\":-14,\"usualDelta\":-6,\"extra\":-8}")
        // the nap brings 8 back (Garmin's NAP event says +8), where the usual change between 11:30 and 12:50 is -8
        assertThat(json).contains("\"effect\":{\"before\":44,\"after\":52,\"delta\":8,\"usualDelta\":-8,\"extra\":16}")
        // the walk has no point before it
        assertThat(Regex("\"effect\":null").findAll(json).count()).isEqualTo(1)
        assertThat(Regex("\"id\":\"[0-9a-f-]{36}\"").findAll(json).map { it.value }.toList()).hasSize(3)
        assertThat(json.indexOf(visit)).describedAs("moments by time: visit 10:00, nap 12:00").isLessThan(json.indexOf(napMoment))
        assertThat(json.indexOf(napMoment)).describedAs("nap 12:00, walk 12:30").isLessThan(json.indexOf(walk))
    }

    @Test
    fun `the day view of a fine Garmin curve appends the newest own point and matches the contract fixture`() {
        consent()
        storeKey()
        wellnessHistory()
        usualHistory()
        var minute = 0
        while (minute <= 13 * 60 + 30) {
            // 06:30 is the wake point wellnessHistory stored (62).
            if (minute != 6 * 60 + 30) reportPoint(d, "%02d:%02d".format(minute / 60, minute % 60), 60 - minute / 30)
            minute += 15
        }
        ownSample(d, "13:20", 31)
        ownSample(d, "13:50", 29)

        val json = answersOf()

        assertDayFixture("energy-day-ok-fine.json", json)
        assertThat(json).contains("\"source\":\"GARMIN\"", "\"now\":{\"level\":29,\"at\":\"2026-12-07T13:50:00Z\",\"ageMinutes\":5,\"stale\":false}")
        assertThat(json).describedAs("#370: the raised resting heart rate is higher on the page and in the outlook, and the morning is still a lower one")
            .contains("\"restingHrCmp\":\"ABOVE\"", "{\"key\":\"RESTING_HR\",\"cmp\":\"ABOVE\"}", "\"outlook\":{\"state\":\"READY\",\"level\":\"LOWER\"")
        assertThat(json).describedAs("the older own point is not part of a fine curve").doesNotContain("\"level\":31}")
        assertThat(json).describedAs("a Garmin line has no firstOwnAt").contains("\"firstOwnAt\":null")
    }

    @Test
    fun `the day view with fewer than 14 earlier nights has a LEARNING outlook and matches the contract fixture`() {
        consent()
        storeKey()
        for (back in 1..10) wellnessDay(d.minusDays(back.toLong()), 25_200 + (back % 4) * 600, 55 + back % 3, 38 + back % 5, 30 + back % 4, 68 + back % 5)
        wellnessDay(d, 24_720, 58, 31, 34, 62)
        reportPoint(d, "00:00", 45)
        ownSample(d, "13:45", 22)

        val json = answersOf()

        assertDayFixture("energy-day-learning.json", json)
        assertThat(json).contains("\"outlook\":{\"state\":\"LEARNING\",\"level\":null,", "\"likeToday\":null,\"learningDays\":10}")
        assertThat(json).describedAs("no baseline yet: no comparison word on a signal").doesNotContain("\"cmp\":\"BELOW\"", "\"cmp\":\"WITHIN\"", "\"cmp\":\"ABOVE\"")
    }

    @Test
    fun `the day view of a value older than 60 minutes is stale and matches the contract fixture`() {
        consent()
        storeKey()
        wellnessHistory()
        reportPoint(d, "00:00", 45)
        reportPoint(d, "03:00", 58)
        ownSample(d, "10:30", 40)

        val json = answersOf()

        assertDayFixture("energy-day-stale.json", json)
        assertThat(json).contains("\"now\":{\"level\":40,\"at\":\"2026-12-07T10:30:00Z\",\"ageMinutes\":205,\"stale\":true}")
        assertThat(json).contains("\"firstOwnAt\":\"2026-12-07T10:30:00Z\"")
        assertThat(json).contains("\"usual\":{\"low\":null,\"high\":null,\"days\":0,\"valid\":false,\"comparison\":null}")
    }

    @Test
    fun `the day view without a Garmin shows logs and the check but no curve and matches the contract fixture`() {
        consent()
        reportPoint(d, "06:30", 62)
        putMoment(napMoment, """{"category":"REST","ownCategory":null,"at":"2026-12-07T12:00:00Z","minutes":30}""")
        oldCheck(d, 2, false)
        put("/api/energy/batteries/$d", """{"answers":{"MIND_CLEAR":4,"MIND_FOCUS":4},"overLimit":false}""").andExpect { status { isOk() } }

        val json = answersOf()

        assertDayFixture("energy-day-no-garmin.json", json)
        assertThat(json).describedAs("without a Garmin the check still works").contains("\"batteries\":{\"editable\":true,", "\"MIND\":100")
        assertThat(json).contains(
            "\"state\":\"NO_GARMIN\"", "\"now\":null", "\"wake\":null", "\"lowest\":null", "\"curve\":{\"source\":null,\"firstOwnAt\":null,\"points\":[]}", "\"garminEvents\":[]",
            "\"rows\":{\"sleepMinutes\":null,\"sleep\":null,\"restingHr\":null,\"restingHrCmp\":null,\"hrv\":null,\"hrvCmp\":null,\"stressAvg\":null,\"stress\":null}",
            "\"category\":\"REST\"", "\"check\":{\"level\":2,\"overLimit\":false,",
        )
    }

    @Test
    fun `the day view before any point of the day is NO_DATA_YET with the night rows and matches the contract fixture`() {
        consent()
        storeKey()
        wellnessHistory(todayWake = null)

        val json = answersOf()

        assertDayFixture("energy-day-no-data-yet.json", json)
        assertThat(json).contains("\"state\":\"NO_DATA_YET\"", "\"now\":null", "\"lowest\":null", "\"curve\":{\"source\":null,\"firstOwnAt\":null,\"points\":[]}", "\"wake\":null")
        assertThat(json).describedAs("the night is there: sleep, HRV and resting HR").contains("\"sleepMinutes\":412", "\"hrv\":31", "\"restingHr\":58")
    }

    @Test
    fun `the day view without consent is CONSENT_MISSING with only date, state and version, whatever is stored, and matches the contract fixture`() {
        storeKey()
        wellnessHistory()
        ownSample(d, "13:45", 22)
        db.update(
            "INSERT INTO fatigue_check (user_id, calendar_date, level, over_limit, answered_at, updated_at) VALUES (?, ?, 5, true, now(), now())",
            owner, d,
        )

        val json = answersOf()

        assertDayFixture("energy-day-consent-missing.json", json)
        assertThat(json).isEqualTo("""{"date":"2026-12-07","state":"CONSENT_MISSING","consentVersion":"energie-2"}""")
    }

    @Test
    fun `yesterday has no now, keeps its own categories archived ones included, and matches the contract fixture`() {
        consent()
        storeKey()
        wellnessHistory()
        post("/api/energy/categories", """{"name":"Wandelen","icon":"WALK"}""").andExpect { status { isCreated() } }
        post("/api/energy/categories", """{"name":"Tuinieren","icon":"PLANT"}""").andExpect { status { isCreated() } }
        putMoment(garden, """{"category":null,"ownCategory":2,"at":"2026-12-06T15:00:00Z","minutes":45}""")
        delete("/api/energy/categories/2").andExpect { status { isNoContent() } }
        oldCheck(yesterday, 3, true)
        reportPoint(yesterday, "20:00", 30)
        ownSample(yesterday, "08:15", 66)
        ownSample(yesterday, "21:40", 22)

        val json = answersOf(yesterday)

        assertDayFixture("energy-day-yesterday.json", json)
        assertThat(json).contains(
            "\"date\":\"2026-12-06\"", "\"state\":\"OK\"", "\"now\":null", "\"usual\":{\"low\":null,\"high\":null,\"days\":0,\"valid\":false,\"comparison\":null}",
            "\"ownCategories\":[{\"id\":2,\"name\":\"Tuinieren\",\"icon\":\"PLANT\",\"archived\":true}]", "\"check\":{\"level\":3,\"overLimit\":true,",
        )
        assertThat(json).describedAs("today's moments are not yesterday's").doesNotContain("Wandelen")
        assertThat(json).describedAs("a date with an old check and no answers shows no battery card (ADR 0035 section 3.4)").contains("\"batteries\":null")
        assertThat(body(get("/api/energy/categories").andExpect { status { isOk() } })).describedAs("the archived category is off the grid").doesNotContain("Tuinieren")
    }

    // ------------------------------------------------------------------------------------------------ looking ahead (ADR 0034 section 22)

    @Test
    fun `the day view says when the person drops below the limit, with a READY outlook and likeToday, and matches the contract fixture`() {
        consent()
        storeKey()
        likeHistory()
        aheadLines("17:00", skip = likeBacks.toSet())
        ownSample(d, "13:45", 41)

        val json = answersOf()

        assertDayFixture("energy-day-ahead.json", json)
        assertThat(json).contains(
            "\"state\":\"OK\"", "\"threshold\":25", "\"now\":{\"level\":41,\"at\":\"2026-12-07T13:45:00Z\",\"ageMinutes\":10,\"stale\":false}", "\"comparison\":\"WITHIN\"",
            "\"outlook\":{\"state\":\"READY\"", "\"likeToday\":{\"days\":", "\"lookAhead\":{\"at\":\"17:00\"},",
        )
        assertThat(json).describedAs("likeToday is there, not null").doesNotContain("\"likeToday\":null")
        assertThat(json.indexOf("\"outlook\":")).describedAs("lookAhead is the sibling right after outlook").isLessThan(json.indexOf("\"lookAhead\":"))
        assertThat(json.indexOf("\"lookAhead\":")).isLessThan(json.indexOf("\"batteries\":"))
    }

    @Test
    fun `the day view says within the hour as at null, with a READY outlook without likeToday, and matches the contract fixture`() {
        consent()
        storeKey()
        wellnessHistory()
        aheadLines("14:15")
        ownSample(d, "13:45", 41)

        val json = answersOf()

        assertDayFixture("energy-day-ahead-soon.json", json)
        assertThat(json).contains("\"outlook\":{\"state\":\"READY\"", "\"likeToday\":null", "\"lookAhead\":{\"at\":null},")
    }

    @Test
    fun `the day view says the time while the outlook is still WAITING, and matches the contract fixture`() {
        consent()
        storeKey()
        wellnessHistory(todayWake = null)
        aheadLines("17:00")
        ownSample(d, "13:45", 41)

        val json = answersOf()

        assertDayFixture("energy-day-ahead-waiting.json", json)
        assertThat(json).contains("\"outlook\":{\"state\":\"WAITING\"", "\"lookAhead\":{\"at\":\"17:00\"},")
    }

    @Test
    fun `a past date and a stale reading have lookAhead null`() {
        consent()
        storeKey()
        wellnessHistory()
        aheadLines("17:00")
        ownSample(d, "13:45", 41)
        ownSample(d.minusDays(1), "21:40", 22)

        assertThat(answersOf()).contains("\"lookAhead\":{\"at\":\"17:00\"}")
        assertThat(answersOf(yesterday)).describedAs("a past date").contains("\"lookAhead\":null")

        (clock as MutableClock).now = Instant.parse("2026-12-07T14:46:00Z")
        assertThat(answersOf()).describedAs("the reading of 13:45 is 61 minutes old").contains("\"stale\":true", "\"lookAhead\":null")
    }

    // ------------------------------------------------------------------------------------------------ the date window

    @Test
    fun `dates outside the last 28 days are 400 INVALID_PARAMETER and the last 28 days are 200`() {
        consent()
        for (bad in listOf("2026-11-09", "2026-12-08", "yesterday", "2026-13-40", "")) {
            get("/api/energy/day?date=$bad").andExpect {
                status { isBadRequest() }
                jsonPath("$.code") { value("INVALID_PARAMETER") }
            }
        }
        get("/api/energy/day?date=2026-11-10").andExpect {
            status { isOk() }
            jsonPath("$.date") { value("2026-11-10") }
            jsonPath("$.now") { value(null) }
        }
        get("/api/energy/day?date=2026-12-07").andExpect { status { isOk() } }
    }

    @Test
    fun `an out of range date is 400 also without consent`() {
        get("/api/energy/day?date=2026-11-09").andExpect { status { isBadRequest() } }
        get("/api/energy/day?date=2026-11-10").andExpect {
            status { isOk() }
            jsonPath("$.state") { value("CONSENT_MISSING") }
        }
    }

    @Test
    fun `an own sample with a value outside 0 to 100 is left out of the curve`() {
        consent()
        storeKey()
        ownSample(d, "10:00", 120)
        ownSample(d, "10:30", 55)
        ownSample(d, "11:00", -4)

        val json = answersOf()

        assertThat(json).contains("\"now\":{\"level\":55,\"at\":\"2026-12-07T10:30:00Z\"", "\"points\":[{\"at\":\"2026-12-07T10:30:00Z\",\"level\":55}]")
    }

    private companion object {
        val FIXTURES_0034: Path = Path.of("../../docs/adr/0034-fixtures")
    }
}
