package dev.opencoach.app.web

import ch.qos.logback.classic.Level
import ch.qos.logback.classic.Logger
import ch.qos.logback.classic.spi.ILoggingEvent
import ch.qos.logback.core.read.ListAppender
import com.jayway.jsonpath.JsonPath
import org.slf4j.LoggerFactory
import dev.opencoach.app.support.MutableClock
import dev.opencoach.core.energy.Battery
import dev.opencoach.core.energy.BatteryItem
import dev.opencoach.core.energy.BatteryRotation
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
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.UUID
import org.springframework.boot.test.context.SpringBootTest

/**
 * ADR 0034 section 23 on real Postgres: `GET /api/energy/week` and the six contract fixtures the web and the app copy (`docs/adr/0034-fixtures/energy-week-*.json`,
 * written with `GARMINCOACH_WRITE_FIXTURES=1`, compared STRICT otherwise). Synthetic data only; Garmin is never called. Auth is off (the owner is the user);
 * isolation is in `CrossUserIsolationTest`. The clock stands on 2026-12-16 09:00Z and the sync zone is Europe/Amsterdam (the properties are those of
 * `EnergyLogZoneEndToEndTest`, so the Spring context is shared): the clients show Dutch local time, so a day runs from 23:00Z to 23:00Z and the page of
 * "yesterday" is 9 to 15 December.
 *
 * The big world has a Body Battery line of 48 points a day (one per half hour, jagged: the night charges, the day goes down with dips and a rise, the
 * evening recovers) on every third day of the twelve weeks and on the days of the pages; a day starts where the day before ended and no two days have the same
 * height or hour of the lowest. Plus the answers of the batteries that make the blocks of the twelve weeks.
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
class EnergyWeekEndToEndTest : OnboardingWebTestBase() {

    private val tables = listOf(
        "energy_question", "energy_moment", "energy_category", "fatigue_check", "energy_battery_answer", "energy_battery_day", "energy_settings",
        "body_battery_sample", "body_battery", "body_battery_event", "daily_progress",
    )

    private fun clean() = db.execute("TRUNCATE ${tables.joinToString()} RESTART IDENTITY CASCADE")

    @BeforeEach
    fun cleanBefore() {
        clean()
        (clock as MutableClock).now = Instant.parse("2026-12-16T09:00:00Z")
    }

    @AfterEach
    fun cleanAfter() = clean()

    private fun d(text: String) = LocalDate.parse(text)

    private fun consent() {
        post("/api/energy/consent", """{"version":"energie-2"}""").andExpect { status { isOk() } }
    }

    private val zone: ZoneId = ZoneId.of("Europe/Amsterdam")

    /** [minute] of the local [date] as a timestamp. */
    private fun local(date: LocalDate, minute: Int): OffsetDateTime = date.atStartOfDay(zone).toInstant().plusSeconds(minute * 60L).atOffset(ZoneOffset.UTC)

    // ------------------------------------------------------------------------------------------------ rows

    /**
     * A day's line, one point per half hour (local): [start] at 00:00 (the end of the day before), charging to [wake] at about 06:30, going down in steps with a
     * rise at noon to [low] at [lowAt] (minute of the day), up again and [end] at 23:30. Never smooth: every point but the keys carries a -2..2 jitter, and
     * the points next to the lowest stay above it. [hole] drops points (their indexes, 0 to 47).
     */
    private fun track(date: LocalDate, start: Int, wake: Int, lowAt: Int, low: Int, end: Int, hole: IntRange? = null, ownFrom: Int? = null) {
        db.update("INSERT INTO body_battery (user_id, calendar_date, raw, synced_at) VALUES (?, ?, '{}', now()) ON CONFLICT DO NOTHING", owner, date)
        val dom = date.dayOfMonth
        val len = java.time.Duration.between(date.atStartOfDay(zone), date.plusDays(1).atStartOfDay(zone)).toMinutes().toInt()
        fun el(wall: Int) = if (len == 1500 && wall >= 180) wall + 60 else wall // wall-clock minute to minutes since midnight (the repeated hour of 25 October)
        val n = len / 30
        val last = len - 30
        val at = el(lowAt)
        // the morning, then the day goes down to the lowest in steps of 2 1/2 hours with a rise or a dip at each (no ramp)
        val bumps = listOf(5, -4, 7, -2)
        val down = (540..(at - 120) step 150).mapIndexed { k, m ->
            m to (wake - 9) + (low + 6 - (wake - 9)) * (m - 540) / (at - 60 - 540) + bumps[(k + dom) % 4]
        }
        val around = (listOf(0 to start, el(390 + dom % 3 * 30) to wake) + down)
            .filter { it.first < 480 || ((it.first <= at - 120 || it.first >= at + 90) && it.second >= low + 10) }
        // after the lowest the line stays low (a few points above it) to bedtime
        val after = if (at >= last) emptyList() else buildList {
            if (at + 60 < last) add((at + 60) to low + 6)
            if (el(1320) >= at + 90 && el(1320) < last) add(el(1320) to low + 6 + dom % 2)
            add(last to end)
        }
        val keys = (around + listOf((at - 60) to low + 6, at to low) + after).sortedBy { it.first }
        val keyMinutes = keys.map { it.first }.toSet()
        require(ownFrom == null || (at / 30) % 2 == 0) { "the lowest of a MIXED day lies on an own sample" }
        val points = (0 until n).filter { hole?.contains(it) != true }.map { i ->
            val m = i * 30
            val (a, b) = keys.zipWithNext().first { m >= it.first.first && m <= it.second.first }
            val base = a.second + (b.second - a.second) * (m - a.first) / (b.first - a.first)
            val noise = if (m in keyMinutes) 0 else (i * 7 + dom * 3) % 5 - 2
            Triple(i, m, (base + noise).coerceIn(5, 95))
        }
        // a MIXED day: the report only every three hours up to [ownFrom] (not fine), then our own samples every hour
        val report = points.filter { ownFrom == null || (it.second < ownFrom && it.first % 6 == 0) }
        val own = if (ownFrom == null) emptyList() else points.filter { it.second >= ownFrom && (it.first % 2 == 0 || it.first == n - 1) }
        db.batchUpdate("INSERT INTO body_battery_sample (user_id, calendar_date, ts, level) VALUES (?, ?, ?, ?)", report.map { arrayOf<Any>(owner, date, local(date, it.second), it.third) })
        db.batchUpdate("INSERT INTO daily_progress (user_id, calendar_date, observed_at, body_battery_latest) VALUES (?, ?, ?, ?)", own.map { arrayOf<Any>(owner, date, local(date, it.second), it.third) })
    }

    /** A day of the twelve weeks that is not on a page of its own: the shape varies with [idx] (days since 23 September). */
    private fun background(date: LocalDate, idx: Int) =
        track(date, 45, 80 + idx % 4 * 3, 900 + idx % 5 * 30, 30 + idx % 5 * 3, 52 + idx % 3 * 2)

    private fun moment(date: LocalDate, category: String?, own: Long?, hhmm: String, minutes: Int?) {
        val (h, m) = hhmm.split(":").map { it.toInt() }
        db.update(
            "INSERT INTO energy_moment (user_id, id, local_date, at, category, own_category, minutes, created_at, updated_at) VALUES (?, ?, ?, ?, ?, ?, ?, now(), now())",
            owner, UUID.randomUUID(), date, local(date, h * 60 + m), category, own, minutes,
        )
    }

    private fun ownCategory(name: String, icon: String, archived: Boolean): Long {
        db.update(
            "INSERT INTO energy_category (user_id, name, icon, archived_at, created_at, updated_at) VALUES (?, ?, ?, ?, now(), now())",
            owner, name, icon, if (archived) OffsetDateTime.parse("2026-12-01T10:00:00Z") else null,
        )
        return requireNotNull(db.queryForObject("SELECT id FROM energy_category WHERE user_id = ? AND name = ?", Long::class.java, owner, name))
    }

    /**
     * A battery day: each given part answers its three statements so that the score is the nearest one to the number given (0 to 100), with different
     * answers where the number allows it (a part left null stays unanswered; [mindOne] answers one MIND statement only).
     */
    private fun scores(date: LocalDate, body: Int?, feeling: Int?, mind: Int?, overLimit: Boolean? = null, mindOne: Boolean = false) {
        db.update("INSERT INTO energy_battery_day (user_id, calendar_date, over_limit, created_at, updated_at) VALUES (?, ?, ?, now(), now())", owner, date, overLimit)
        val answers = mutableListOf<Pair<BatteryItem, Int>>()
        for ((part, score) in listOf(Battery.BODY to body, Battery.FEELING to feeling, Battery.MIND to mind)) {
            val asked = BatteryRotation.itemsFor(date).filter { it.battery == part }
            if (score != null) {
                val sum = Math.round(score.coerceIn(0, 100) * 3 / 25.0).toInt()
                val base = sum / 3
                val rest = sum % 3
                val values = mutableListOf(base + if (rest > 0) 1 else 0, base + if (rest > 1) 1 else 0, base)
                if (values.toSet().size < 3 && values[0] < 4 && values[2] > 0) { values[0]++; values[2]-- } // 2,2,2 becomes 3,2,1
                answers += asked.take(3).zip(values.let { v -> v.drop(date.dayOfMonth % 3) + v.take(date.dayOfMonth % 3) })
            }
            if (part == Battery.MIND && mindOne && score == null) answers += asked.first() to 2
        }
        for ((item, answer) in answers) {
            db.update("INSERT INTO energy_battery_answer (user_id, calendar_date, item, answer, answered_at) VALUES (?, ?, ?, ?, now())", owner, date, item.name, answer)
        }
    }

    private fun oldCheck(date: LocalDate, level: Int, overLimit: Boolean?) {
        db.update(
            "INSERT INTO fatigue_check (user_id, calendar_date, level, over_limit, answered_at, updated_at) VALUES (?, ?, ?, ?, now(), now())",
            owner, date, level, overLimit,
        )
    }

    // ------------------------------------------------------------------------------------------------ the worlds

    /** The deterministic spread of the answers around a block's [mean]: dots on both sides of it, [amp] at most. */
    private fun spread(idx: Int, salt: Int, mean: Int, amp: Int): Int = (mean + ((idx * 37 + salt * 13 + 11) % 11 - 5) * amp / 5).coerceIn(0, 100)

    /**
     * The twelve weeks before a page: from [first] the first [days] days, 28 to a block. Lines (on every third day, with [lines]) and answers as real ones come:
     * not every day, a different number each time; BODY goes clearly down over the blocks, FEELING stays about level, MIND has [mindBlocks] with 5 days or more.
     */
    private fun twelveWeeks(first: LocalDate, days: Int, lines: Boolean = true, mindBlocks: List<Boolean> = listOf(true, false, true)) {
        for (idx in 0 until days) {
            val date = first.plusDays(idx.toLong())
            val block = idx / 28
            if (lines && idx % 3 == 0) background(date, idx)
            val body = if ((idx * 5) % 7 < 4) spread(idx, 1, listOf(78, 58, 38)[block], 22) else null
            val feeling = if ((idx * 3) % 5 < 3) spread(idx, 2, listOf(56, 59, 55)[block], 26) else null
            val mind = when {
                !mindBlocks[block] -> if (idx % 28 in listOf(2, 13, 20, 25)) spread(idx, 3, 52, 20) else null // four days: no mean for this block
                else -> if (idx % 3 == 1) spread(idx, 3, if (block == 0) 62 else 48, 20) else null
            }
            if (body != null || feeling != null || mind != null) scores(date, body, feeling, mind)
        }
    }

    /** Twelve weeks (23 September to 15 December) with every fact of ADR 0034 section 23 in it; the page asked for is the caller's. */
    private fun bigWorld() {
        consent()
        storeKey()
        val wandelen = ownCategory("Wandelen", "WALK", archived = false)
        val oud = ownCategory("Rustpauze", "STAR", archived = true)
        twelveWeeks(d("2026-09-23"), 70) // up to 1 December
        // 2 to 8 December: the step back (energy-week-earlier.json): a day with a hole, old checks, a day with nothing measured
        // (each day starts where the day before ended; the lowest differs in height and hour)
        // the lowest of the days stays low to bedtime: 15:30, 20:00 (a MIXED day), 21:30, 13:30, 17:30 (a hole), none, 19:30
        track(d("2026-12-02"), 50, 76, 930, 33, 39)
        moment(d("2026-12-02"), "VISIT", null, "10:00", 60)
        track(d("2026-12-03"), 39, 82, 1200, 41, 47, ownFrom = 510) // our own samples from 08:30: source MIXED
        scores(d("2026-12-03"), 58, 42, 25)
        track(d("2026-12-04"), 47, 78, 1290, 27, 33)
        oldCheck(d("2026-12-04"), 4, true)
        track(d("2026-12-05"), 33, 74, 810, 36, 42)
        oldCheck(d("2026-12-05"), 2, false)
        track(d("2026-12-06"), 42, 84, 1050, 32, 38, hole = 24..31) // no point from 12:00 to 15:30: a PART day
        moment(d("2026-12-06"), "NAP", null, "13:00", 30)
        moment(d("2026-12-07"), "GROCERIES", null, "11:00", 45)
        track(d("2026-12-08"), 40, 72, 1170, 25, 31)
        scores(d("2026-12-08"), 33, 50, 67, overLimit = true)
        // 9 to 15 December: the page of yesterday: 31 at 16:30, 22 at 21:00, a day with no line, 14 at 20:30, an ordinary day (a night lower than the dot),
        // 34 at 17:00, 28 at 22:00
        track(d("2026-12-09"), 31, 83, 990, 31, 37)
        for ((cat, own, at, minutes) in listOf(
            listOf("VISIT", null, "09:30", 45), listOf("GROCERIES", null, "11:00", 60), listOf(null, wandelen, "13:30", 30), listOf(null, oud, "15:00", 20), listOf("SCREEN", null, "19:00", null),
        )) moment(d("2026-12-09"), cat as String?, own as Long?, at as String, minutes as Int?)
        scores(d("2026-12-09"), 50, 25, null, overLimit = false, mindOne = true) // MIND has one answer: no score
        track(d("2026-12-10"), 37, 84, 1260, 22, 28)
        moment(d("2026-12-10"), "NAP", null, "13:00", 40)
        moment(d("2026-12-11"), "VISIT", null, "10:00", 90) // no line this day
        scores(d("2026-12-11"), 33, 25, 50)
        track(d("2026-12-12"), 40, 68, 1230, 14, 20) // the lowest is after 20:00
        moment(d("2026-12-12"), "REST", null, "15:00", 60)
        scores(d("2026-12-12"), 25, 58, 42, overLimit = true)
        track(d("2026-12-13"), 20, 66, 930, 36, 42) // the night starts lower than the dot
        track(d("2026-12-14"), 42, 79, 1020, 34, 40)
        oldCheck(d("2026-12-14"), 3, true)
        track(d("2026-12-15"), 40, 85, 1320, 28, 34)
        scores(d("2026-12-15"), null, 58, 42) // BODY has no answers: no score
    }

    /** Twelve weeks that end on 8 December and nothing after: the seven days of the page of yesterday are empty. */
    private fun quietWorld() {
        consent()
        storeKey()
        twelveWeeks(d("2026-09-23"), 77) // up to 8 December
    }

    /**
     * The clock change of 25 October 2026 (25 hours) and the days after it, up to 31 October; before it twelve weeks from 9 August (not a page of its own):
     * the 25-hour day ends on its lowest, at 23:30.
     */
    private fun clockWorld() {
        consent()
        storeKey()
        twelveWeeks(d("2026-08-09"), 77) // up to 24 October
        track(d("2026-10-25"), 45, 80, 1410, 29, 29) // 25 hours; the lowest is the last point
        scores(d("2026-10-25"), 42, 58, 67)
        track(d("2026-10-26"), 29, 84, 1020, 35, 41)
        track(d("2026-10-27"), 41, 82, 1290, 25, 31)
        moment(d("2026-10-28"), "VISIT", null, "14:00", 60)
        track(d("2026-10-29"), 38, 77, 900, 38, 44)
        scores(d("2026-10-29"), 58, null, 33)
        track(d("2026-10-30"), 44, 80, 1230, 19, 25)
        track(d("2026-10-31"), 25, 79, 1080, 33, 39)
    }

    private fun week(query: String = ""): String = body(get("/api/energy/week$query").andExpect { status { isOk() } })

    private fun assertFixture0034(name: String, actual: String) {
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

    private fun <T> read(json: String, path: String): T = JsonPath.read(json, path)

    /** What the clients draw from: every point inside its day, a day starts within 3 of where the day before ended, levels 5 to 90, and no two days alike. */
    private fun assertLineLooksRight(json: String) {
        val days = read<List<Map<String, Any?>>>(json, "$.days")
        fun points(day: Map<String, Any?>) = (day["curve"] as Map<*, *>)["points"] as List<*>
        fun level(p: Any?) = ((p as Map<*, *>)["level"] as Number).toInt()
        for (day in days) for (p in points(day)) {
            val at = (p as Map<*, *>)["at"] as String
            assertThat(at >= day["start"] as String && at < day["end"] as String).describedAs("${day["date"]} $at inside [start, end)").isTrue()
            assertThat(level(p)).describedAs("${day["date"]} $at").isBetween(5, 90)
        }
        for ((before, after) in days.zipWithNext()) {
            if (points(before).isEmpty() || points(after).isEmpty()) continue
            assertThat(level(points(after).first()) - level(points(before).last())).describedAs("${after["date"]} starts where the day before ended").isBetween(-3, 3)
        }
        val lows = days.mapNotNull { day -> (day["lowest"] as Map<*, *>?)?.let { it["level"] to (it["at"] as String).substring(11) } }
        assertThat(lows).describedAs("no two days with the same lowest").doesNotHaveDuplicates()
        assertThat(days.filter { points(it).isNotEmpty() }.map { d -> points(d).map { level(it) } }).describedAs("no two days alike").doesNotHaveDuplicates()
    }

    @Test
    fun `the week of 9 to 15 December matches the contract fixture and says what section 23 says`() {
        bigWorld()

        val json = week()

        assertFixture0034("energy-week-ok.json", json)
        assertThat(read<String>(json, "$.state")).isEqualTo("OK")
        assertThat(read<String>(json, "$.from")).isEqualTo("2026-12-09")
        assertThat(read<String>(json, "$.to")).isEqualTo("2026-12-15")
        assertThat(read<String>(json, "$.earlier")).isEqualTo("2026-12-08")
        assertThat(read<Any?>(json, "$.later")).isNull()
        assertThat(read<Int>(json, "$.threshold")).isEqualTo(25)
        assertThat(read<List<String>>(json, "$.days[*].measured")).containsExactly("FULL", "FULL", "NONE", "FULL", "FULL", "FULL", "FULL")
        assertThat(read<List<Any>>(json, "$.days[0].moments")).describedAs("a day with five moments").hasSize(5)
        assertThat(read<List<Any>>(json, "$.days[1].moments")).describedAs("a day with only a nap").hasSize(1)
        assertThat(read<List<Any>>(json, "$.days[2].moments")).describedAs("a day with no line, a visit and answers").hasSize(1)
        assertThat(read<Any?>(json, "$.days[2].scores")).isNotNull()
        assertThat(read<List<Any>>(json, "$.days[4].moments")).describedAs("a day measured with nothing filled in").isEmpty()
        assertThat(read<Any?>(json, "$.days[4].scores")).isNull()
        assertThat(read<Any?>(json, "$.days[4].overLimit")).isNull()
        assertThat(read<Any?>(json, "$.days[0].scores.MIND")).describedAs("one part has no score").isNull()
        assertThat(read<Int>(json, "$.days[0].scores.BODY")).isEqualTo(50)
        assertThat(read<List<Any?>>(json, "$.days[*].overLimit")).containsExactly(false, null, null, true, null, true, null)
        assertThat(read<List<String>>(json, "$.days[*].start")).containsExactly(
            "2026-12-08T23:00:00Z", "2026-12-09T23:00:00Z", "2026-12-10T23:00:00Z", "2026-12-11T23:00:00Z", "2026-12-12T23:00:00Z", "2026-12-13T23:00:00Z", "2026-12-14T23:00:00Z",
        )
        assertThat(read<List<String>>(json, "$.days[*].end")).containsExactly(
            "2026-12-09T23:00:00Z", "2026-12-10T23:00:00Z", "2026-12-11T23:00:00Z", "2026-12-12T23:00:00Z", "2026-12-13T23:00:00Z", "2026-12-14T23:00:00Z", "2026-12-15T23:00:00Z",
        )
        assertThat(read<List<String>>(json, "$.days[*].lowest.at"))
            .describedAs("the lowest of each measured day, in Dutch local time: 16:30, 21:00, 20:30, 15:30, 17:00, 22:00 (three before 18:00, three after 20:00)")
            .containsExactly("2026-12-09T15:30:00Z", "2026-12-10T20:00:00Z", "2026-12-12T19:30:00Z", "2026-12-13T14:30:00Z", "2026-12-14T16:00:00Z", "2026-12-15T21:00:00Z")
        assertThat(read<List<Int>>(json, "$.days[*].lowest.level")).containsExactly(31, 22, 14, 36, 34, 28)
        assertThat(read<List<String>>(json, "$.days[*].curve.source")).describedAs("a NONE day has no source").containsExactly("GARMIN", "GARMIN", null, "GARMIN", "GARMIN", "GARMIN", "GARMIN")
        assertThat(read<Any?>(json, "$.days[6].scores.BODY")).describedAs("a part other than MIND without a score").isNull()
        assertThat(read<Int>(json, "$.days[6].scores.FEELING")).isEqualTo(58)
        assertThat(read<Int>(json, "$.days[4].curve.points[0].level")).describedAs("a night lower than the dot").isLessThan(read<Int>(json, "$.days[4].lowest.level"))
        assertLineLooksRight(json)
        assertThat(read<List<String>>(json, "$.ownCategories[*].name")).containsExactly("Wandelen", "Rustpauze")
        assertThat(read<List<Boolean>>(json, "$.ownCategories[*].archived")).containsExactly(false, true)
        assertThat(read<List<String>>(json, "$.weeks.series[*].key")).containsExactly("BODY", "FEELING", "MIND", "LOWEST")
        assertThat(read<List<String>>(json, "$.weeks.blocks")).containsExactly("2026-09-23", "2026-10-21", "2026-11-18")
        val bodyMeans = read<List<Int>>(json, "$.weeks.series[0].averages")
        assertThat(bodyMeans).describedAs("BODY goes down over the blocks").hasSize(3).isSortedAccordingTo(Comparator.reverseOrder())
        assertThat(bodyMeans.first() - bodyMeans.last()).describedAs("BODY is clearly down").isGreaterThanOrEqualTo(25)
        val feelingMeans = read<List<Int>>(json, "$.weeks.series[1].averages")
        assertThat(feelingMeans.max() - feelingMeans.min()).describedAs("FEELING is about level").isLessThanOrEqualTo(12)
        assertThat(read<List<Int?>>(json, "$.weeks.series[2].averages").count { it == null }).describedAs("one block of MIND has under 5 days").isEqualTo(1)
        assertThat(read<List<Int?>>(json, "$.weeks.series[3].averages")).doesNotContainNull()
        // the dots lie on both sides of the mean: answers of a real person, not a row on one level
        for (series in 0..2) {
            val values = read<List<Map<String, Any>>>(json, "$.weeks.series[$series].days").map { (it["value"] as Number).toInt() }
            assertThat(values.distinct().size).describedAs("series $series has many different values").isGreaterThanOrEqualTo(6)
        }
        assertThat(read<List<Int>>(json, "$.weeks.series[0].days[*].value").any { it % 25 != 0 }).describedAs("scores of three answers are not only multiples of 25").isTrue()

        // the last day is Energie's day of yesterday: its line and its lowest
        val day = body(get("/api/energy/day?date=2026-12-15").andExpect { status { isOk() } })
        assertThat(read<Any>(json, "$.days[6].curve")).isEqualTo(read<Any>(day, "$.curve"))
        assertThat(read<Any>(json, "$.days[6].lowest")).describedAs("the lowest of the day view for the same date (a covered day)").isEqualTo(read<Any>(day, "$.lowest"))
    }

    @Test
    fun `one step back matches the contract fixture, with a day with a hole and a day of old check data`() {
        bigWorld()

        val json = week("?end=2026-12-08")

        assertFixture0034("energy-week-earlier.json", json)
        assertThat(read<String>(json, "$.from")).isEqualTo("2026-12-02")
        assertThat(read<String>(json, "$.earlier")).isEqualTo("2026-12-01")
        assertThat(read<String>(json, "$.later")).isEqualTo("2026-12-15")
        assertThat(read<List<String>>(json, "$.days[*].measured")).containsExactly("FULL", "FULL", "FULL", "FULL", "PART", "NONE", "FULL")
        assertThat(read<Any?>(json, "$.days[4].lowest")).describedAs("a PART day has a line and no dot").isNull()
        assertThat(read<List<Any?>>(json, "$.days[4].curve.points")).isNotEmpty()
        assertThat(read<List<Any?>>(json, "$.days[*].overLimit")).describedAs("old check data: the 1 to 5 answer itself is not on the page").containsExactly(null, null, true, false, null, null, true)
        assertThat(read<String>(json, "$.days[0].start")).isEqualTo("2026-12-01T23:00:00Z")
        assertThat(read<String>(json, "$.days[6].end")).isEqualTo("2026-12-08T23:00:00Z")
        assertThat(read<List<String?>>(json, "$.days[*].curve.source")).describedAs("one day is MIXED: the report up to the morning, then our own samples")
            .containsExactly("GARMIN", "MIXED", "GARMIN", "GARMIN", "GARMIN", null, "GARMIN")
        assertThat(read<String>(json, "$.days[1].curve.firstOwnAt")).isEqualTo("2026-12-03T08:00:00Z")
        assertThat(read<List<Any?>>(json, "$.days[*].curve.firstOwnAt").filterNotNull()).hasSize(1)
        assertThat(read<Any?>(json, "$.days[1].lowest.at")).describedAs("a MIXED day has its lowest too").isEqualTo("2026-12-03T19:00:00Z")
        assertThat(read<List<String>>(json, "$.days[*].lowest.at")).describedAs("five FULL days have a lowest, the PART day and the NONE day have none").hasSize(5)
        assertLineLooksRight(json)
    }

    @Test
    fun `nothing in the seven days but something in the twelve weeks has a step back and averages`() {
        quietWorld()

        val json = week()

        assertFixture0034("energy-week-quiet.json", json)
        assertThat(read<String>(json, "$.from")).isEqualTo("2026-12-09")
        assertThat(read<List<String>>(json, "$.days[*].measured")).hasSize(7).containsOnly("NONE")
        assertThat(read<List<Any>>(json, "$.days[*].moments[*]")).isEmpty()
        assertThat(read<List<Any?>>(json, "$.days[*].scores").filterNotNull()).isEmpty()
        assertThat(read<List<Any?>>(json, "$.days[*].overLimit").filterNotNull()).isEmpty()
        assertThat(read<List<String>>(json, "$.days[*].curve.points[*].at")).isEmpty()
        assertThat(read<String>(json, "$.earlier")).describedAs("there is something to go back to").isEqualTo("2026-12-08")
        assertThat(read<List<Int?>>(json, "$.weeks.series[3].averages")).describedAs("LOWEST: the older days are there").doesNotContainNull()
        assertThat(read<List<Any>>(json, "$.weeks.series[3].days")).isNotEmpty()
        assertThat(read<List<Int?>>(json, "$.weeks.series[0].averages").filterNotNull()).hasSize(3)
    }

    @Test
    fun `the day of 25 hours is a page of its own with the lowest of the day at 23-30`() {
        clockWorld()

        val json = week("?end=2026-10-31")

        assertFixture0034("energy-week-clock.json", json)
        assertThat(read<String>(json, "$.from")).isEqualTo("2026-10-25")
        assertThat(read<String>(json, "$.to")).isEqualTo("2026-10-31")
        assertThat(read<String>(json, "$.later")).isEqualTo("2026-11-07")
        assertThat(read<String>(json, "$.earlier")).isEqualTo("2026-10-24")
        assertThat(read<String>(json, "$.weeks.from")).isEqualTo("2026-08-09")
        assertThat(read<String>(json, "$.days[0].start")).describedAs("the day of 25 hours").isEqualTo("2026-10-24T22:00:00Z")
        assertThat(read<String>(json, "$.days[0].end")).isEqualTo("2026-10-25T23:00:00Z")
        assertThat(read<String>(json, "$.days[1].start")).isEqualTo("2026-10-25T23:00:00Z")
        assertThat(read<String>(json, "$.days[0].measured")).isEqualTo("FULL")
        assertThat(read<String>(json, "$.days[0].lowest.at")).describedAs("23:30 local, the last point of the day").isEqualTo("2026-10-25T22:30:00Z")
        assertThat(read<List<Any>>(json, "$.days[0].curve.points")).describedAs("a point every half hour, the repeated hour once").hasSizeGreaterThanOrEqualTo(48)
        assertThat(read<List<String>>(json, "$.days[*].measured")).containsExactly("FULL", "FULL", "FULL", "NONE", "FULL", "FULL", "FULL")
        assertLineLooksRight(json)
    }

    @Test
    fun `somebody new has three days in all and no averages`() {
        consent()
        storeKey()
        track(d("2026-12-13"), 45, 80, 960, 30, 36)
        scores(d("2026-12-13"), 50, 50, 25)
        track(d("2026-12-14"), 36, 78, 1050, 35, 41, hole = 24..31)
        scores(d("2026-12-14"), 25, 50, 50)
        moment(d("2026-12-15"), "REST", null, "14:00", 30)

        val json = week()

        assertFixture0034("energy-week-little.json", json)
        assertThat(read<List<String>>(json, "$.days[*].measured")).containsExactly("NONE", "NONE", "NONE", "NONE", "FULL", "PART", "NONE")
        assertThat(read<Any?>(json, "$.earlier")).isNull()
        assertThat(read<List<List<Int?>>>(json, "$.weeks.series[*].averages").flatten()).hasSize(12).containsOnlyNulls()
        assertLineLooksRight(json)
    }

    @Test
    fun `without a Garmin only what was filled in is there`() {
        consent() // no key: the person is not connected
        track(d("2026-12-12"), 40, 80, 960, 30, 36) // a line is stored, and it is not read
        // the answers that make the three pictures of the twelve weeks (23 September to 8 December), and three filled-in days in the seven
        twelveWeeks(d("2026-09-23"), 77, lines = false, mindBlocks = listOf(false, true, true)) // MIND has no 5 days in the first block: two pictures
        moment(d("2026-12-10"), "VISIT", null, "10:00", 45)
        scores(d("2026-12-10"), 67, 50, 25)
        scores(d("2026-12-12"), 50, 25, 58, overLimit = true)
        scores(d("2026-12-14"), 33, 58, 75)

        val json = week()

        assertFixture0034("energy-week-no-garmin.json", json)
        assertThat(read<List<String>>(json, "$.days[*].measured")).containsOnly("NONE")
        assertThat(read<List<Any>>(json, "$.days[*].curve.points[*]")).isEmpty()
        assertThat(read<List<Any>>(json, "$.weeks.series[3].days")).describedAs("LOWEST is empty").isEmpty()
        assertThat(read<List<Any>>(json, "$.days[*].moments[*]")).hasSize(1)
        assertThat(read<List<Any?>>(json, "$.days[*].scores").filterNotNull()).describedAs("three filled-in days in the seven").hasSize(3)
        assertThat(read<List<Any?>>(json, "$.weeks.series[0].averages")).doesNotContainNull()
        assertThat(read<List<Any?>>(json, "$.weeks.series[1].averages")).doesNotContainNull()
        assertThat(read<List<Int?>>(json, "$.weeks.series[2].averages")).describedAs("MIND: no mean in the first block, two pictures after").containsExactly(null, 47, 50)
    }

    @Test
    fun `nothing at all is seven empty days, four series and no step back`() {
        consent()
        storeKey()

        val json = week()

        assertFixture0034("energy-week-empty.json", json)
        assertThat(read<List<String>>(json, "$.days[*].measured")).hasSize(7).containsOnly("NONE")
        assertThat(read<List<String>>(json, "$.weeks.series[*].key")).hasSize(4)
        assertThat(read<Any?>(json, "$.earlier")).isNull()
        assertThat(read<Any?>(json, "$.later")).isNull()
        assertThat(read<Any?>(json, "$.days[0].curve.source")).isNull()
    }

    @Test
    fun `without the current consent the answer is the state and nothing else`() {
        storeKey()
        track(d("2026-12-12"), 40, 80, 960, 30, 36)

        val json = week()

        assertFixture0034("energy-week-consent-missing.json", json)
        assertThat(json).isEqualTo("""{"state":"CONSENT_MISSING"}""")
    }

    @Test
    fun `an end that is not an ISO date, today or too old is a 400 before the consent`() {
        for (bad in listOf("nonsense", "2026-12-16", "2026-12-17", "2026-09-14", "2026-13-01")) {
            get("/api/energy/week?end=$bad").andExpect {
                status { isBadRequest() }
                jsonPath("$.code") { value("INVALID_PARAMETER") }
            }
        }
        get("/api/energy/week?end=2026-09-15").andExpect { status { isOk() } } // today - 92
        get("/api/energy/week?end=2026-12-15").andExpect { status { isOk() } }
    }

    @Test
    fun `nothing of the week is in a log line with our own code at DEBUG, and the response classes print no value`() {
        bigWorld()
        val ours = LoggerFactory.getLogger("dev.opencoach") as Logger
        val springWeb = LoggerFactory.getLogger("org.springframework.web") as Logger
        val appender = ListAppender<ILoggingEvent>().apply { start() }
        val root = LoggerFactory.getLogger(Logger.ROOT_LOGGER_NAME) as Logger
        val previous = ours.level
        val previousSpringWeb = springWeb.level
        ours.level = Level.DEBUG
        springWeb.level = Level.INFO
        root.addAppender(appender)
        val json: String
        try {
            ours.debug("canary")
            json = week()
            get("/api/energy/week?end=2026-12-16").andExpect { status { isBadRequest() } }
        } finally {
            root.detachAppender(appender)
            ours.level = previous
            springWeb.level = previousSpringWeb
        }

        assertThat(appender.list.any { it.formattedMessage == "canary" }).describedAs("the capture works at DEBUG").isTrue()
        val lines = appender.list.map { it.formattedMessage }.filter { it != "canary" }
        assertThat(lines).describedAs("our code logs nothing on these paths").isEmpty()
        assertThat(read<String>(json, "$.state")).isEqualTo("OK")

        val moment = EnergyWeekMomentResponse("VISIT", null, Instant.parse("2026-12-09T09:30:00Z"), 45)
        val day = EnergyWeekDayResponse("2026-12-09", Instant.parse("2026-12-08T23:00:00Z"), Instant.parse("2026-12-09T23:00:00Z"), "FULL", null, EnergyCurveResponse(null, null, emptyList()), listOf(moment), mapOf("BODY" to 50), false)
        val series = EnergyWeekSeriesResponse("BODY", listOf(EnergyWeekValueResponse("2026-12-09", 77)), listOf(50, null, null))
        val weeks = EnergyWeekWeeksResponse("2026-09-23", "2026-12-15", listOf("2026-09-23"), listOf(series))
        val ok = EnergyWeekOkResponse("OK", "2026-12-09", "2026-12-15", null, null, 25, listOf(day), listOf(EnergyDayOwnCategoryResponse(3, "Geheim", "WALK", false)), weeks)
        for (response in listOf(moment, day, series, series.days.single(), weeks, ok, EnergyWeekConsentMissingResponse("CONSENT_MISSING"))) {
            assertThat(response.toString()).describedAs(response::class.simpleName).endsWith("(redacted)").doesNotContain("Geheim", "77", "2026")
        }
    }

    private companion object {
        val FIXTURES_0034: Path = Path.of("../../docs/adr/0034-fixtures")
    }
}
