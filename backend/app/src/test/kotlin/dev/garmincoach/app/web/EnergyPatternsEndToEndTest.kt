package dev.garmincoach.app.web

import dev.garmincoach.app.support.MutableClock
import dev.garmincoach.core.energy.Battery
import dev.garmincoach.core.energy.BatteryRotation
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.test.json.JsonCompareMode
import java.nio.file.Files
import java.nio.file.Path
import java.time.Instant
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.util.UUID

/**
 * ADR 0034 section 10 and 9 (batch E9) on real Postgres: `GET /api/energy/patterns` over a seeded month, and the contract fixtures the web copies
 * (`docs/adr/0034-fixtures/`, written with `GARMINCOACH_WRITE_FIXTURES=1`, compared STRICT otherwise). Synthetic data only; Garmin is never called. Auth is
 * off (the owner is the user); isolation between users is in `CrossUserIsolationTest`. The clock stands on 2026-12-07 13:55Z, the zone is UTC.
 *
 * The month: 30 logging days (2026-11-07 .. 2026-12-06) with a check every day; a visit (90 minutes from 10:00) on every 4th of them, the next day's check
 * is 4 and every other check 2; Body Battery falls 1 per quarter hour from 06:30 and on a visit day a further 6 after 10:00. Checks of level 2 from before
 * the 56 days are the person's earlier history (they make the 7-day baselines valid).
 */
class EnergyPatternsEndToEndTest : OnboardingWebTestBase() {

    private val d = LocalDate.parse("2026-12-07")
    private val tables = listOf("energy_moment", "energy_category", "fatigue_check", "energy_battery_answer", "energy_battery_day", "energy_settings", "body_battery", "body_battery_event", "daily_progress")

    private fun clean() = db.execute("TRUNCATE ${tables.joinToString()} RESTART IDENTITY CASCADE")

    @BeforeEach
    fun cleanBefore() {
        clean()
        (clock as MutableClock).now = Instant.parse("2026-12-07T13:55:00Z")
    }

    @AfterEach
    fun cleanAfter() = clean()

    private fun consent() {
        post("/api/energy/consent", """{"version":"energie-2"}""").andExpect { status { isOk() } }
    }

    private fun utc(date: LocalDate, hhmm: String): OffsetDateTime = Instant.parse("${date}T$hhmm:00Z").atOffset(ZoneOffset.UTC)

    private fun check(date: LocalDate, level: Int) {
        db.update(
            "INSERT INTO fatigue_check (user_id, calendar_date, level, over_limit, answered_at, updated_at) VALUES (?, ?, ?, NULL, now(), now())",
            owner, date, level,
        )
    }

    private fun moment(date: LocalDate, category: String?, own: Long?, hhmm: String, minutes: Int?, id: UUID = UUID.randomUUID()) {
        db.update(
            "INSERT INTO energy_moment (user_id, id, local_date, at, category, own_category, minutes, created_at, updated_at) VALUES (?, ?, ?, ?, ?, ?, ?, now(), now())",
            owner, id, date, utc(date, hhmm), category, own, minutes,
        )
    }

    private fun bodyBatteryDay(date: LocalDate) {
        db.update("INSERT INTO body_battery (user_id, calendar_date, raw, synced_at) VALUES (?, ?, '{}', now()) ON CONFLICT DO NOTHING", owner, date)
    }

    /** Garmin's report of [date]: a point every 30 minutes from 06:30 to 20:00, falling 1 per quarter hour, [visitShift] lower after 10:00. */
    private fun curve(date: LocalDate, visitShift: Int = 0) {
        bodyBatteryDay(date)
        val rows = (0..27).map { i ->
            val minutes = 6 * 60 + 30 + i * 30
            val hhmm = "%02d:%02d".format(minutes / 60, minutes % 60)
            val level = 90 - (minutes - (6 * 60 + 30)) / 15 - (if (minutes > 10 * 60) visitShift else 0)
            arrayOf<Any>(owner, date, utc(date, hhmm), level)
        }
        db.batchUpdate("INSERT INTO body_battery_sample (user_id, calendar_date, ts, level) VALUES (?, ?, ?, ?)", rows)
    }

    private fun event(date: LocalDate, type: String, hhmm: String, seconds: Long, impact: Int) {
        bodyBatteryDay(date)
        db.update(
            "INSERT INTO body_battery_event (user_id, calendar_date, event_type, start_utc, duration_s, impact) VALUES (?, ?, ?, ?, ?, ?)",
            owner, date, type, utc(date, hhmm), seconds, impact,
        )
    }

    private fun seedMonth(viaApi: Boolean = true) {
        val logging = (30 downTo 1).map { d.minusDays(it.toLong()) }
        val visits = logging.filterIndexed { i, _ -> i % 4 == 0 && i <= 28 }
        for (date in (60 downTo 1).map { d.minusDays(it.toLong()) }) curve(date, if (date in visits) 6 else 0)
        for (date in (84 downTo 56).map { d.minusDays(it.toLong()) }) check(date, 2)
        for (date in logging) check(date, if (date.minusDays(1) in visits) 4 else 2)
        for (date in visits) moment(date, "VISIT", null, "10:00", 90)
        if (viaApi) {
            post("/api/energy/categories", """{"name":"Wandelen","icon":"WALK"}""").andExpect { status { isCreated() } }
        } else {
            db.update("INSERT INTO energy_category (user_id, name, icon, created_at, updated_at) VALUES (?, 'Wandelen', 'WALK', now(), now())", owner)
        }
        for (date in logging.filterIndexed { i, _ -> i % 7 == 3 }.take(4)) moment(date, null, 1, "15:00", 30)
        for (date in logging.filterIndexed { i, _ -> i % 9 == 1 }.take(3)) moment(date, "NAP", null, "13:00", 20)
        for (date in logging.filterIndexed { i, _ -> i % 10 == 2 }) event(date, "NAP", "14:00", 1800, 7)
    }

    private fun patterns(): String = body(get("/api/energy/patterns").andExpect { status { isOk() } })

    private fun assertFixture0034(name: String, actual: String) {
        if (System.getenv("GARMINCOACH_WRITE_FIXTURES") == "1") {
            Files.createDirectories(FIXTURES_0034)
            Files.writeString(FIXTURES_0034.resolve(name), pretty(actual) + "\n")
        }
        org.springframework.test.json.JsonAssert.comparator(JsonCompareMode.STRICT).assertIsMatch(Files.readString(FIXTURES_0034.resolve(name)), actual)
    }

    private fun assertFixture0035(name: String, actual: String) {
        if (System.getenv("GARMINCOACH_WRITE_FIXTURES") == "1") {
            Files.createDirectories(FIXTURES_0035)
            Files.writeString(FIXTURES_0035.resolve(name), pretty(actual) + "\n")
        }
        org.springframework.test.json.JsonAssert.comparator(JsonCompareMode.STRICT).assertIsMatch(Files.readString(FIXTURES_0035.resolve(name)), actual)
    }

    /** A battery day with the three Lichaam statements of [date] all answered [body] and the three Hoofd statements all [mind] (the score is the answer x 25). */
    private fun scoreDay(date: LocalDate, body: Int, mind: Int) {
        db.update("INSERT INTO energy_battery_day (user_id, calendar_date, over_limit, created_at, updated_at) VALUES (?, ?, NULL, now(), now())", owner, date)
        for (item in BatteryRotation.itemsFor(date).filter { it.battery == Battery.BODY || it.battery == Battery.MIND }) {
            val answer = if (item.battery == Battery.BODY) body else mind
            db.update("INSERT INTO energy_battery_answer (user_id, calendar_date, item, answer, answered_at) VALUES (?, ?, ?, ?, now())", owner, date, item.name, answer)
        }
    }

    private fun pretty(json: String): String {
        val mapper = tools.jackson.databind.json.JsonMapper.builder().enable(tools.jackson.databind.SerializationFeature.INDENT_OUTPUT).build()
        return mapper.writeValueAsString(mapper.readTree(json))
    }

    @Test
    fun `the patterns of a seeded month match the contract fixture`() {
        consent()
        storeKey()
        seedMonth()

        val json = patterns()

        assertFixture0034("energy-patterns-ok.json", json)
        assertThat(json).contains("\"state\":\"OK\"", "\"loggingDays\":30", "\"since\":\"2026-09-14\"") // the earlier history's first check (84 days back), D15: the first logging day ever
        // the visit card: a CLEAR WORSE card, as tired the next day as the world is built
        assertThat(json).contains("\"item\":{\"kind\":\"CATEGORY\",\"code\":\"VISIT\",\"ownCategory\":null,\"name\":null},\"status\":\"OK\",\"strength\":\"CLEAR\"")
        assertThat(json).contains("\"valence\":\"WORSE\"")
        assertThat(json).describedAs("every card is CLEAR (D15)").doesNotContain("\"strength\":\"SMALL\"")
        // the walk (4 logging days) and the logged nap (3 days) are still short of 5: progress rows, counted in logging days WITH the item; the own category is named
        assertThat(json).contains("\"progress\":[{\"item\":{\"kind\":\"OWN\",\"code\":null,\"ownCategory\":1,\"name\":\"Wandelen\"},\"sampleSize\":4}")
        // eight visits, each costing a known 6 more than the usual drop between the same two times: the moment effect is exactly that shift (D15), no more
        assertThat(json).contains("\"momentEffects\":[{\"item\":{\"kind\":\"CATEGORY\",\"code\":\"VISIT\",\"ownCategory\":null,\"name\":null},\"extraMean\":-6,\"n\":8}")
        // the walks have a usual drop to compare with and cost nothing extra
        assertThat(json).contains("{\"item\":{\"kind\":\"OWN\",\"code\":null,\"ownCategory\":1,\"name\":\"Wandelen\"},\"extraMean\":0,\"n\":4}")
    }

    @Test
    fun `the patterns of a seeded month of battery days match the contract fixture`() {
        consent()
        storeKey()
        val logging = (30 downTo 1).map { d.minusDays(it.toLong()) }
        fun every(step: Int, rest: Int) = logging.filterIndexed { i, _ -> i % step == rest && i <= 28 }
        val visits = every(4, 0)
        val groceries = every(5, 2)
        val therapy = logging.filterIndexed { i, _ -> i % 6 == 5 } // five days (the last is yesterday: its next day, today, has the check)
        // The earlier days (84 back to 31 back) are the person's history: they make the baselines valid and fix `since` (2026-09-14). The month has
        // no Body Battery curve; the scores and checks carry the three cards of ADR 0035 section 9:
        //  - Lichaam: 25 the day after a visit, else 75 (VISIT: BODY_NEXT);
        //  - Hoofd: 25 on a groceries day, else 75 (GROCERIES: MIND_SAME);
        //  - the old check (a retiring card, rows inside the window): 4 the day after therapy, else 2 (THERAPY: FATIGUE_NEXT).
        for (date in (84 downTo 0).map { d.minusDays(it.toLong()) }) {
            val body = if (date.minusDays(1) in visits) 1 else 3
            val mind = if (date in groceries) 1 else 3
            scoreDay(date, body, mind)
            check(date, if (date.minusDays(1) in therapy) 4 else 2)
        }
        for (date in visits) moment(date, "VISIT", null, "10:00", 90)
        for (date in groceries) moment(date, "GROCERIES", null, "11:00", 30)
        for (date in therapy) moment(date, "THERAPY", null, "12:00", 45)

        val json = patterns()

        assertFixture0035("battery-patterns-ok.json", json)
        assertThat(json).contains("\"state\":\"OK\"", "\"since\":\"2026-09-14\"")
        fun card(code: String, metric: String) =
            Regex("\"code\":\"$code\",\"ownCategory\":null,\"name\":null\\},\"status\":\"OK\",\"strength\":\"CLEAR\",\"headline\":\\{\"metric\":\"$metric\",[^}]*\"valence\":\"WORSE\"")
        assertThat(json).describedAs("Lichaam the day after a visit").containsPattern(card("VISIT", "BODY_NEXT").pattern)
        assertThat(json).describedAs("Hoofd on a groceries day").containsPattern(card("GROCERIES", "MIND_SAME").pattern)
        assertThat(json).describedAs("the old check the day after therapy (a retiring card)").containsPattern(card("THERAPY", "FATIGUE_NEXT").pattern)
    }

    @Test
    fun `the patterns of a person with few logging days are the learning answer and match the contract fixture`() {
        consent()
        storeKey()
        check(d.minusDays(3), 2)
        check(d.minusDays(2), 3)
        check(d.minusDays(1), 2)
        moment(d.minusDays(2), "REST", null, "11:00", 30)

        val json = patterns()

        assertFixture0034("energy-patterns-learning.json", json)
        assertThat(json).contains("\"loggingDays\":3", "\"since\":\"2026-12-04\"", "\"cards\":[]", "\"momentEffects\":[]")
        // a first logged day is already progress, 1 of 5, whatever the baselines (D15)
        assertThat(json).contains("\"progress\":[{\"item\":{\"kind\":\"CATEGORY\",\"code\":\"REST\",\"ownCategory\":null,\"name\":null},\"sampleSize\":1}]")
    }

    @Test
    fun `patterns without consent are CONSENT_MISSING and nothing else, whatever is stored, and match the contract fixture`() {
        storeKey()
        seedMonth(viaApi = false)

        val json = patterns()

        assertFixture0034("energy-patterns-consent-missing.json", json)
        assertThat(json).isEqualTo("""{"state":"CONSENT_MISSING"}""")
    }

    @Test
    fun `an archived own category keeps its card or row and its name`() {
        consent()
        storeKey()
        seedMonth()
        db.update("UPDATE energy_category SET archived_at = now() WHERE user_id = ?", owner)

        val json = patterns()

        assertThat(json).contains("\"ownCategory\":1,\"name\":\"Wandelen\"")
        assertThat(json).describedAs("only OWN items carry a name").doesNotContain("\"kind\":\"CATEGORY\",\"code\":\"VISIT\",\"ownCategory\":null,\"name\":\"")
    }

    @Test
    fun `a day of the seeded month carries the effect of its visit`() {
        consent()
        storeKey()
        seedMonth()
        val visitDay = d.minusDays(2) // idx 28 of the 30 logging days: 2026-12-05
        assertThat(visitDay.toString()).isEqualTo("2026-12-05")

        val json = body(get("/api/energy/day?date=$visitDay").andExpect { status { isOk() } })

        assertThat(json).contains("\"effect\":{\"before\":", "\"usualDelta\":-8", "\"extra\":-6")
    }

    private companion object {
        val FIXTURES_0034: Path = Path.of("../../docs/adr/0034-fixtures")
        val FIXTURES_0035: Path = Path.of("../../docs/adr/0035-fixtures")
    }
}
