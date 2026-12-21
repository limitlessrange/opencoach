package dev.opencoach.app.web

import dev.opencoach.app.support.MutableClock
import dev.opencoach.app.support.truncateData
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.test.json.JsonCompareMode
import java.nio.file.Files
import java.nio.file.Path
import java.time.Instant
import java.time.LocalDate

/**
 * ADR 0022 F37: the contract fixtures of `GET /api/food/target/history` with eaten next to burned
 * (`docs/adr/0022-fixtures/`, written with `GARMINCOACH_WRITE_FIXTURES=1`, compared STRICT otherwise). Synthetic numbers only. The server's
 * today is a Wednesday (2026-12-09), set in the test: the shared `NOW` of the base stays what it is.
 *
 * Which date shows which case (weeks=8, from Thursday 2026-10-15; the ISO weeks start 10-19 ... 12-07):
 * - Last week, Monday 11-30 to Sunday 12-06: 11-30 less, 12-01 more, 12-02 about equal (under 100), 12-03 incomplete (flag), 12-04 no Garmin
 *   value, 12-05 no food, 12-06 less: 4 counted days, mean -280.
 * - Running week from 12-07: Monday 12-07 and Tuesday 12-08 (yesterday, settled: today has a heart rate) counted, today 12-09 running.
 * - Week of 11-09: a big surplus and a day (11-12) with neither food nor Garmin. 11-19: resting value missing. Week of 10-26: 3 counted days.
 */
class FoodTargetHistoryFixtureEndToEndTest : OnboardingWebTestBase() {

    private val wednesday = LocalDate.parse("2026-12-09")
    private val firstDay = wednesday.minusDays(55)

    private class Day(val eaten: Int?, val burned: Int?, val resting: Int?, val incomplete: Boolean = false, val complete: Boolean = false)

    @BeforeEach
    fun clean() {
        db.truncateData(listOf("food_entry", "food_day", "food_target_day", "garmin_food_day"), options = "CASCADE")
        (clock as MutableClock).now = Instant.parse("2026-12-09T10:30:00Z")
    }

    @AfterEach
    fun cleanAfter() {
        db.truncateData(listOf("food_entry", "food_day", "food_target_day", "garmin_food_day"), options = "CASCADE")
    }

    private fun d(text: String) = LocalDate.parse(text)

    /** An ordinary day: every number differs from every other day's (the multipliers are coprime to the moduli), eaten 1.807-3.197, burned 2.263-3.559. */
    private fun ordinary(i: Int) = Day(eaten = 1807 + (i * 631 + 37) % 1391, burned = 2263 + (i * 457) % 1297, resting = 1650 + (i * 29) % 260)

    private fun days(): Map<LocalDate, Day> {
        val all = (0..55).associate { firstDay.plusDays(it.toLong()) to ordinary(it) }.toMutableMap()
        // last week
        all[d("2026-11-30")] = Day(2150, 2840, 1712)
        all[d("2026-12-01")] = Day(3120, 2480, 1689)
        all[d("2026-12-02")] = Day(2610, 2655, 1731)
        all[d("2026-12-03")] = Day(2330, 2710, 1704, incomplete = true)
        all[d("2026-12-04")] = Day(2290, null, null)
        all[d("2026-12-05")] = Day(null, 2530, 1698)
        all[d("2026-12-06")] = Day(1990, 3010, 1725)
        // the running week; today (12-09) is a running day
        all[d("2026-12-07")] = Day(2460, 2790, 1741)
        all[d("2026-12-08")] = Day(2870, 2640, 1694)
        all[d("2026-12-09")] = Day(1180, 2290, 1683)
        // an older week with a big surplus, and a day with neither food nor Garmin
        listOf(3190 to 2251, 3150 to 2273, 3110 to 2264, null to null, 3185 to 2290, 3170 to 2236, 3197 to 2205).forEachIndexed { n, (eaten, burned) ->
            all[d("2026-11-09").plusDays(n.toLong())] = if (eaten == null) Day(null, null, null) else Day(eaten, burned, 1660 + n * 7)
        }
        // one older day whose resting value is missing
        all[d("2026-11-19")] = Day(2415, 2976, null)
        // an older week with 3 counted days: Thursday to Sunday are marked incomplete
        (29..31).forEach { all[d("2026-10-$it")] = Day(all.getValue(d("2026-10-$it")).eaten, all.getValue(d("2026-10-$it")).burned, all.getValue(d("2026-10-$it")).resting, incomplete = true) }
        all[d("2026-11-01")] = Day(all.getValue(d("2026-11-01")).eaten, all.getValue(d("2026-11-01")).burned, all.getValue(d("2026-11-01")).resting, incomplete = true)
        return all
    }

    /**
     * ADR 0022 F38 (`food-target-history-said.json`): the five reasons of `logStatus` in one answer. The usual burn of these days is about 2900.
     * Running week: 12-07 LOW with a burned value (1300 of 4085 burned, under half of the usual burn), 12-08 CONFIRMED (said complete, 1250 eaten
     * is LOW by the guess; yesterday, settled), today 12-09 as in the other fixtures. Week before: 11-30, 12-01, 12-02 and 12-06 ENOUGH (4 counted
     * days), 12-03 MARKED, 12-04 LOW without a burned value (1100 under 1200), 12-05 no intake.
     */
    private fun saidDays(): Map<LocalDate, Day> {
        val all = days().toMutableMap()
        all[d("2026-12-07")] = Day(1300, 4085, 2410)
        all[d("2026-12-08")] = Day(1250, 2640, 1694, complete = true)
        all[d("2026-12-04")] = Day(1100, null, null)
        return all
    }

    private fun seed(heartRateToday: Boolean, plan: Map<LocalDate, Day> = days()) {
        storeKey()
        for ((date, day) in plan) {
            if (day.burned != null) {
                db.update(
                    "INSERT INTO daily_summary (user_id, calendar_date, raw, synced_at, total_kcal, bmr_kcal, min_heart_rate) VALUES (?, ?, '{}', now(), ?, ?, ?)",
                    owner, date, day.burned, day.resting, if (date == wednesday && heartRateToday) 46 else null,
                )
            } else if (date == wednesday) {
                db.update("INSERT INTO daily_summary (user_id, calendar_date, raw, synced_at, min_heart_rate) VALUES (?, ?, '{}', now(), 46)", owner, date)
            }
            if (day.eaten != null) {
                db.update(
                    "INSERT INTO food_entry (user_id, calendar_date, slot, source, name, kcal, created_at, updated_at) VALUES (?, ?, 'LUNCH', 'QUICK', 'Lunch', ?, now(), now())",
                    owner, date, day.eaten,
                )
            }
            if (day.incomplete || day.complete) {
                db.update("INSERT INTO food_day (user_id, calendar_date, incomplete, complete, updated_at) VALUES (?, ?, ?, ?, now())", owner, date, day.incomplete, day.complete)
            }
            if (date != wednesday) {
                val i = (date.toEpochDay() - firstDay.toEpochDay()).toInt()
                val expenditure = (day.burned ?: 2600).toDouble()
                db.update(
                    "INSERT INTO food_target_day (user_id, calendar_date, expenditure_garmin_kcal, expenditure_kcal, target_kcal, protein_target_g, deficit_kcal, training_adjust_kcal, floor_applied, source, computed_at) " +
                        "VALUES (?, ?, ?, ?, ?, 150, 550, 0, false, 'GARMIN', now())",
                    owner, date, expenditure, expenditure, 2050 + (i * 47) % 500,
                )
            }
        }
        for (back in 0..62) {
            val date = wednesday.minusDays(back.toLong())
            db.update(
                "INSERT INTO weight_entry (user_id, timestamp_gmt, calendar_date, weight_kg, raw, synced_at) VALUES (?, ?::timestamptz, ?, ?, '{}', now())",
                owner, "${date}T06:45:00Z", date, 83.4 + back * 0.05 + ((back * 7) % 5) * 0.1,
            )
        }
    }

    private fun history(weeks: Int): String = body(get("/api/food/target/history?weeks=$weeks").andExpect { status { isOk() } })

    private fun assertFixture0022(name: String, actual: String) {
        if (System.getenv("GARMINCOACH_WRITE_FIXTURES") == "1") {
            Files.createDirectories(FIXTURES_0022)
            Files.writeString(FIXTURES_0022.resolve(name), pretty(actual) + "\n")
        }
        org.springframework.test.json.JsonAssert.comparator(JsonCompareMode.STRICT).assertIsMatch(Files.readString(FIXTURES_0022.resolve(name)), actual)
    }

    private fun pretty(json: String): String {
        val mapper = tools.jackson.databind.json.JsonMapper.builder().enable(tools.jackson.databind.SerializationFeature.INDENT_OUTPUT).build()
        return mapper.writeValueAsString(mapper.readTree(json))
    }

    private fun com.jayway.jsonpath.DocumentContext.day(date: String, field: String): Any? = read<List<Any?>>("$.days[?(@.date=='$date')].$field").single()

    @Test
    fun `eight weeks eaten next to burned match the contract fixture`() {
        seed(heartRateToday = true)

        val json = history(8)
        val read = com.jayway.jsonpath.JsonPath.parse(json)

        assertFixture0022("food-target-history-burned.json", json)
        assertThat(read.read<List<Any?>>("$.days")).hasSize(56)
        assertThat(read.read<List<String>>("$.weeks[*].from")).containsExactly(
            "2026-10-19", "2026-10-26", "2026-11-02", "2026-11-09", "2026-11-16", "2026-11-23", "2026-11-30", "2026-12-07",
        )
        assertThat(read.read<Any?>("$.weeks[6]")).isEqualTo(mapOf("from" to "2026-11-30", "countedDays" to 4, "meanBalanceKcal" to -280))
        assertThat(read.read<Any?>("$.weeks[7]")).isEqualTo(mapOf("from" to "2026-12-07", "countedDays" to 2, "meanBalanceKcal" to null))
        assertThat(read.read<Any?>("$.weeks[3]")).describedAs("the week with the big surplus").isEqualTo(mapOf("from" to "2026-11-09", "countedDays" to 6, "meanBalanceKcal" to 910))
        assertThat(read.day("2026-11-12", "burnedKcal")).describedAs("neither food nor Garmin").isNull()
        assertThat(read.day("2026-11-12", "intakeKcal")).isNull()
        assertThat(listOf("burnedKcal", "burnedRestingKcal", "burnedActiveKcal").map { read.day("2026-11-19", it) }).containsExactly(2976, null, null)
        assertThat(read.read<List<Double>>("$.days[*].intakeKcal").filterNotNull().toSet()).describedAs("every eaten value differs").hasSize(54)
        assertThat(read.read<Int>("$.weeks[1].countedDays")).isEqualTo(3)
        assertThat(read.read<Any?>("$.weeks[1].meanBalanceKcal")).isNull()
        assertThat(read.day("2026-12-08", "balanceKcal")).describedAs("yesterday, the watch uploaded today").isEqualTo(230)
        assertThat(read.day("2026-12-09", "balanceKcal")).isNull()
    }

    @Test
    fun `yesterday without a heart rate of today has both numbers and no difference, and matches the contract fixture`() {
        seed(heartRateToday = false)

        val json = history(2)
        val read = com.jayway.jsonpath.JsonPath.parse(json)

        assertFixture0022("food-target-history-waiting.json", json)
        assertThat(read.read<List<Any?>>("$.days")).hasSize(14)
        assertThat(listOf("intakeKcal", "complete", "burnedKcal", "burnedRestingKcal", "burnedActiveKcal", "balanceKcal").map { read.day("2026-12-08", it) })
            .containsExactly(2870.0, true, 2640, 1694, 946, null)
        assertThat(read.day("2026-12-07", "balanceKcal")).describedAs("a day before yesterday does not wait").isEqualTo(-330)
        assertThat(read.read<Any?>("$.weeks")).isEqualTo(
            listOf(
                mapOf("from" to "2026-11-30", "countedDays" to 4, "meanBalanceKcal" to -280),
                mapOf("from" to "2026-12-07", "countedDays" to 1, "meanBalanceKcal" to null),
            ),
        )
    }

    @Test
    fun `all five reasons of logStatus in one answer match the contract fixture (ADR 0022 F38)`() {
        seed(heartRateToday = true, plan = saidDays())

        val json = history(8)
        val read = com.jayway.jsonpath.JsonPath.parse(json)

        assertFixture0022("food-target-history-said.json", json)
        fun status(date: String) = read.day(date, "logStatus")
        assertThat(listOf("2026-12-07", "2026-12-08", "2026-11-30", "2026-12-03", "2026-12-04", "2026-12-05").map { status(it) })
            .containsExactly("LOW", "CONFIRMED", "ENOUGH", "MARKED", "LOW", null)
        assertThat(listOf("2026-12-01", "2026-12-02", "2026-12-06").map { status(it) }).containsOnly("ENOUGH")
        assertThat(listOf("burnedKcal", "burnedRestingKcal", "burnedActiveKcal", "balanceKcal").map { read.day("2026-12-07", it) })
            .describedAs("LOW with a burned value: no difference").containsExactly(4085, 2410, 1675, null)
        assertThat(listOf("burnedKcal", "balanceKcal").map { read.day("2026-12-08", it) }).describedAs("CONFIRMED: burned and a difference").containsExactly(2640, 1250 - 2640)
        assertThat(listOf("burnedKcal", "balanceKcal").map { read.day("2026-12-04", it) }).describedAs("LOW without a burned value").containsExactly(null, null)
        assertThat(read.read<Int>("$.weeks[6].countedDays")).isEqualTo(4)
        assertThat(read.read<Any?>("$.weeks[6].meanBalanceKcal")).isNotNull()
    }

    private companion object {
        val FIXTURES_0022: Path = Path.of("../../docs/adr/0022-fixtures")
    }
}
