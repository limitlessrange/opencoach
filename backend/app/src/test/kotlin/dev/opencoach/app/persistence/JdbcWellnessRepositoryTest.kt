package dev.opencoach.app.persistence

import dev.opencoach.app.support.testUser
import dev.opencoach.app.support.PersistenceTest
import dev.opencoach.app.support.TEST_NOW
import dev.opencoach.app.support.bodyBattery
import dev.opencoach.app.support.dailySummary
import dev.opencoach.app.support.hrvRecord
import dev.opencoach.app.support.rawJson
import dev.opencoach.app.support.sleepRecord
import dev.opencoach.core.model.BodyBatteryEvent
import dev.opencoach.core.model.BodyBatterySample
import dev.opencoach.core.model.DailyHeartRate
import dev.opencoach.core.model.FitnessAgeRecord
import dev.opencoach.core.model.HeartRateZones
import dev.opencoach.core.model.StressRecord
import dev.opencoach.core.model.Vo2MaxRecord
import dev.opencoach.core.model.Vo2MaxSport
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.jdbc.core.JdbcTemplate
import java.time.Instant
import java.time.LocalDate

@PersistenceTest
class JdbcWellnessRepositoryTest @Autowired constructor(
    private val repository: JdbcWellnessRepository,
    private val jdbc: JdbcTemplate,
) {
    private val day = LocalDate.of(2026, 3, 10)

    private fun count(table: String) = jdbc.queryForObject("SELECT count(*) FROM $table", Long::class.java)

    @Test
    fun `daily summary insert then update`() {
        repository.upsertDailySummaries(testUser(), listOf(dailySummary(day, steps = 1000), dailySummary(day.plusDays(1))))
        assertThat(count("daily_summary")).isEqualTo(2)

        repository.upsertDailySummaries(testUser(), listOf(dailySummary(day, steps = 9999).copy(stressMax = null)))

        assertThat(count("daily_summary")).isEqualTo(2)
        val row = jdbc.queryForMap("SELECT steps, stress_max, raw ->> 'calendarDate' AS cd, synced_at FROM daily_summary WHERE calendar_date = ?", day)
        assertThat(row["steps"]).isEqualTo(9999)
        assertThat(row["stress_max"]).isNull()
        assertThat(row["cd"]).isEqualTo("2026-03-10")
        assertThat((row["synced_at"] as java.sql.Timestamp).toInstant()).isEqualTo(TEST_NOW)
    }

    @Test
    fun `sleep insert then update`() {
        repository.upsertSleep(testUser(), listOf(sleepRecord(day, score = 70)))
        repository.upsertSleep(testUser(), listOf(sleepRecord(day, score = 91).copy(raw = rawJson("calendarDate" to "changed"))))

        assertThat(count("sleep")).isEqualTo(1)
        val row = jdbc.queryForMap("SELECT score_overall, raw ->> 'calendarDate' AS cd FROM sleep")
        assertThat(row["score_overall"]).isEqualTo(91)
        assertThat(row["cd"]).isEqualTo("changed")
    }

    @Test
    fun `hrv insert then update`() {
        repository.upsertHrv(testUser(), listOf(hrvRecord(day, lastNightAvg = 50)))
        repository.upsertHrv(testUser(), listOf(hrvRecord(day, lastNightAvg = 61, status = "LOW")))

        assertThat(count("hrv")).isEqualTo(1)
        val row = jdbc.queryForMap("SELECT last_night_avg, status, raw ->> 'calendarDate' AS cd FROM hrv")
        assertThat(row["last_night_avg"]).isEqualTo(61)
        assertThat(row["status"]).isEqualTo("LOW")
        assertThat(row["cd"]).isEqualTo("2026-03-10")
    }

    @Test
    fun `body battery insert then update`() {
        repository.upsertBodyBattery(testUser(), listOf(bodyBattery(day, highest = 80)))
        repository.upsertBodyBattery(testUser(), listOf(bodyBattery(day, highest = 95)))

        assertThat(count("body_battery")).isEqualTo(1)
        assertThat(jdbc.queryForObject("SELECT highest FROM body_battery", Int::class.java)).isEqualTo(95)
    }

    @Test
    fun `daily summary writes the stress duration columns and updates them`() {
        repository.upsertDailySummaries(testUser(), listOf(dailySummary(day)))
        repository.upsertDailySummaries(testUser(), 
            listOf(dailySummary(day).copy(stressRestSeconds = 1, stressLowSeconds = null, stressMediumSeconds = 3, stressHighSeconds = 4)),
        )

        val row = jdbc.queryForMap("SELECT stress_rest_seconds r, stress_low_seconds l, stress_medium_seconds m, stress_high_seconds h FROM daily_summary")
        assertThat(listOf(row["r"], row["l"], row["m"], row["h"])).containsExactly(1, null, 3, 4)
    }

    @Test
    fun `daily summary stores the initial stress durations`() {
        repository.upsertDailySummaries(testUser(), listOf(dailySummary(day)))

        val row = jdbc.queryForMap("SELECT stress_rest_seconds r, stress_low_seconds l, stress_medium_seconds m, stress_high_seconds h FROM daily_summary")
        assertThat(listOf(row["r"], row["l"], row["m"], row["h"])).containsExactly(30000, 12000, 4000, 900)
    }

    @Test
    fun `sleep writes feedback and insight to their own columns, and a re-sync of a day whose raw was cleared writes raw back and updates them (ADR 0046 section 2)`() {
        repository.upsertSleep(testUser(), listOf(sleepRecord(day).copy(scoreFeedback = "POSITIVE_RECOVERING", scoreInsight = "NONE")))
        jdbc.update("UPDATE sleep SET raw = NULL")

        repository.upsertSleep(testUser(), listOf(sleepRecord(day, score = 85).copy(scoreFeedback = "NEGATIVE_LONG_BUT_NOT_ENOUGH_DEEP", scoreInsight = "OFFSET_ACTIVITY_TIME")))

        val row = jdbc.queryForMap("SELECT score_overall, score_feedback, score_insight, raw ->> 'calendarDate' AS cd FROM sleep")
        assertThat(row["score_overall"]).isEqualTo(85)
        assertThat(row["score_feedback"]).describedAs("the re-sync updates the column").isEqualTo("NEGATIVE_LONG_BUT_NOT_ENOUGH_DEEP")
        assertThat(row["score_insight"]).isEqualTo("OFFSET_ACTIVITY_TIME")
        assertThat(row["cd"]).describedAs("the re-read of the last days writes raw back").isEqualTo("2026-03-10")
    }

    @Test
    fun `sleep writes sleep end and sleep need and updates them`() {
        repository.upsertSleep(testUser(), listOf(sleepRecord(day)))
        val first = jdbc.queryForMap("SELECT sleep_end, sleep_need_minutes n, sleep_need_baseline_minutes b FROM sleep")
        assertThat((first["sleep_end"] as java.sql.Timestamp).toInstant()).isEqualTo(Instant.parse("2026-03-10T06:30:00Z"))
        assertThat(first["n"]).isEqualTo(480)
        assertThat(first["b"]).isEqualTo(500)

        repository.upsertSleep(testUser(), listOf(sleepRecord(day).copy(sleepEnd = Instant.parse("2026-03-10T07:00:00Z"), sleepNeedMinutes = null, sleepNeedBaselineMinutes = 510)))
        val second = jdbc.queryForMap("SELECT sleep_end, sleep_need_minutes n, sleep_need_baseline_minutes b FROM sleep")
        assertThat((second["sleep_end"] as java.sql.Timestamp).toInstant()).isEqualTo(Instant.parse("2026-03-10T07:00:00Z"))
        assertThat(second["n"]).isNull()
        assertThat(second["b"]).isEqualTo(510)
    }

    private fun sample(minute: Int, level: Int) = BodyBatterySample(Instant.parse("2026-03-10T06:00:00Z").plusSeconds(minute * 60L), level)

    private fun storedSamples(date: LocalDate) = jdbc.query(
        "SELECT ts, level FROM body_battery_sample WHERE calendar_date = ? ORDER BY ts",
        { rs, _ -> BodyBatterySample(rs.getTimestamp("ts").toInstant(), rs.getInt("level")) },
        date,
    )

    private fun event(type: String, minute: Int, impact: Int? = 5, durationSeconds: Long? = 600, feedback: String? = null) =
        BodyBatteryEvent(type, Instant.parse("2026-03-10T06:00:00Z").plusSeconds(minute * 60L), durationSeconds, impact, feedback, feedback?.let { "short-$it" })

    private fun storedEvents(date: LocalDate) = jdbc.query(
        "SELECT event_type, start_utc, duration_s, impact, feedback_type, short_feedback FROM body_battery_event WHERE calendar_date = ? ORDER BY start_utc, event_type",
        { rs, _ ->
            BodyBatteryEvent(
                rs.getString("event_type"), rs.getTimestamp("start_utc").toInstant(),
                rs.getObject("duration_s", Long::class.javaObjectType), rs.getObject("impact", Int::class.javaObjectType),
                rs.getString("feedback_type"), rs.getString("short_feedback"),
            )
        },
        date,
    )

    @Test
    fun `body battery upsert stores the events, replaces that date's events and leaves other dates alone`() {
        val other = day.plusDays(1)
        val sleep = event("SLEEP", 0, impact = 50, durationSeconds = null)
        val recovery = event("RECOVERY", 600, impact = null, feedback = "RELAXED")
        val stress = event("STRESS", 700, impact = -6)
        repository.upsertBodyBattery(testUser(), listOf(bodyBattery(other, events = listOf(stress))))
        repository.upsertBodyBattery(testUser(), listOf(bodyBattery(day, events = listOf(sleep, recovery))))
        assertThat(storedEvents(day)).containsExactly(sleep, recovery)

        repository.upsertBodyBattery(testUser(), listOf(bodyBattery(day, events = listOf(recovery))))
        assertThat(storedEvents(day)).containsExactly(recovery)
        assertThat(storedEvents(other)).containsExactly(stress)

        repository.upsertBodyBattery(testUser(), listOf(bodyBattery(day, events = emptyList())))
        assertThat(storedEvents(day)).isEmpty()
    }

    @Test
    fun `two body battery events with the same type and start do not throw and the last one wins`() {
        repository.upsertBodyBattery(testUser(), listOf(bodyBattery(day, events = listOf(event("RECOVERY", 0, impact = 3), event("RECOVERY", 0, impact = 9)))))

        assertThat(storedEvents(day)).containsExactly(event("RECOVERY", 0, impact = 9))
    }

    @Test
    fun `body battery upsert replaces that date's samples and leaves other dates alone`() {
        val other = day.plusDays(1)
        val a = sample(0, 30)
        val b = sample(10, 40)
        val c = sample(20, 50)
        repository.upsertBodyBattery(testUser(), listOf(bodyBattery(other, samples = listOf(a))))
        repository.upsertBodyBattery(testUser(), listOf(bodyBattery(day, samples = listOf(a, b))))
        assertThat(storedSamples(day)).containsExactly(a, b)

        repository.upsertBodyBattery(testUser(), listOf(bodyBattery(day, samples = listOf(b, c))))
        assertThat(storedSamples(day)).containsExactly(b, c)
        repository.upsertBodyBattery(testUser(), listOf(bodyBattery(day, samples = listOf(b, c))))
        assertThat(storedSamples(day)).containsExactly(b, c)
        assertThat(storedSamples(other)).containsExactly(a)

        repository.upsertBodyBattery(testUser(), listOf(bodyBattery(day, samples = emptyList())))
        assertThat(storedSamples(day)).isEmpty()
    }

    @Test
    fun `a re-synced chunked day replaces the day's samples`() {
        val coarse = (0 until 6).map { sample(it * 180, 90 - it * 10) }
        val chunked = (0 until 96).flatMap { i -> listOf(sample(i * 15, 80 - i / 2), sample(i * 15 + 14, 78 - i / 2)) }
        val other = day.plusDays(1)
        repository.upsertBodyBattery(testUser(), listOf(bodyBattery(other, samples = listOf(sample(0, 30)))))
        repository.upsertBodyBattery(testUser(), listOf(bodyBattery(day, samples = coarse)))
        assertThat(storedSamples(day)).hasSize(6)

        repository.upsertBodyBattery(testUser(), listOf(bodyBattery(day, samples = chunked)))

        assertThat(storedSamples(day)).containsExactlyElementsOf(chunked.sortedBy { it.timestamp })
        assertThat(storedSamples(other)).containsExactly(sample(0, 30))
    }

    @Test
    fun `two body battery records for one date with overlapping timestamps do not throw and the last one wins`() {
        val first = bodyBattery(day, highest = 80, samples = listOf(sample(0, 30), sample(10, 40)))
        val second = bodyBattery(day, highest = 95, samples = listOf(sample(10, 55), sample(20, 60)))

        repository.upsertBodyBattery(testUser(), listOf(first, second))

        assertThat(storedSamples(day)).containsExactly(sample(10, 55), sample(20, 60))
        assertThat(jdbc.queryForObject("SELECT highest FROM body_battery WHERE calendar_date = ?", Int::class.java, day)).isEqualTo(95)
        assertThat(count("body_battery")).isEqualTo(1)
    }

    @Test
    fun `stress insert then update`() {
        val record = StressRecord(day, 30, 100, 200, 300, 400, rawJson("calendarDate" to "2026-03-10"))
        repository.upsertStress(testUser(), listOf(record))
        repository.upsertStress(testUser(), listOf(record.copy(overallStressLevel = 45)))

        assertThat(count("stress")).isEqualTo(1)
        val row = jdbc.queryForMap("SELECT overall_stress_level, raw ->> 'calendarDate' AS cd FROM stress")
        assertThat(row["overall_stress_level"]).isEqualTo(45)
        assertThat(row["cd"]).isEqualTo("2026-03-10")
    }

    @Test
    fun `vo2 max is keyed by date and sport`() {
        val generic = Vo2MaxRecord(day, Vo2MaxSport.GENERIC, 50.0, 50.4, rawJson("v" to 1))
        repository.upsertVo2Max(testUser(), listOf(generic, generic.copy(sport = Vo2MaxSport.CYCLING)))
        repository.upsertVo2Max(testUser(), listOf(generic.copy(value = 52.0)))

        assertThat(count("vo2_max")).isEqualTo(2)
        assertThat(jdbc.queryForObject("SELECT value FROM vo2_max WHERE sport = 'GENERIC'", Double::class.java)).isEqualTo(52.0)
    }

    @Test
    fun `daily heart rate insert then update`() {
        val record = DailyHeartRate(day, 50, 40, 160, 51, rawJson("calendarDate" to "2026-03-10"))
        repository.upsertDailyHeartRate(testUser(), listOf(record))
        repository.upsertDailyHeartRate(testUser(), listOf(record.copy(restingHeartRate = 48)))

        assertThat(count("daily_heart_rate")).isEqualTo(1)
        assertThat(jdbc.queryForObject("SELECT resting_heart_rate FROM daily_heart_rate", Int::class.java)).isEqualTo(48)
    }

    @Test
    fun `fitness age insert then update`() {
        val record = FitnessAgeRecord(day, 30.5, 35, 28.0, rawJson("calendarDate" to "2026-03-10"))
        repository.upsertFitnessAge(testUser(), listOf(record))
        repository.upsertFitnessAge(testUser(), listOf(record.copy(fitnessAge = 29.0)))

        assertThat(count("fitness_age")).isEqualTo(1)
        assertThat(jdbc.queryForObject("SELECT fitness_age FROM fitness_age", Double::class.java)).isEqualTo(29.0)
    }

    @Test
    fun `heart rate zones insert then update`() {
        val record = HeartRateZones("DEFAULT", "HR_RESERVE", 50, 190, listOf(100, 120, 140, 160, 180), rawJson("sport" to "DEFAULT"))
        repository.upsertHeartRateZones(testUser(), listOf(record))
        repository.upsertHeartRateZones(testUser(), listOf(record.copy(maxHeartRateUsed = 195, zoneFloors = listOf(101, 121, 141, 161, 181))))

        assertThat(count("heart_rate_zones")).isEqualTo(1)
        val row = jdbc.queryForMap("SELECT max_heart_rate_used, zone5_floor, raw ->> 'sport' AS sport FROM heart_rate_zones")
        assertThat(row["max_heart_rate_used"]).isEqualTo(195)
        assertThat(row["zone5_floor"]).isEqualTo(181)
        assertThat(row["sport"]).isEqualTo("DEFAULT")
    }

    @Test
    fun `empty lists are a no-op`() {
        repository.upsertDailySummaries(testUser(), emptyList())
        repository.upsertSleep(testUser(), emptyList())
        repository.upsertHrv(testUser(), emptyList())
        repository.upsertBodyBattery(testUser(), emptyList())
        repository.upsertStress(testUser(), emptyList())
        repository.upsertVo2Max(testUser(), emptyList())
        repository.upsertDailyHeartRate(testUser(), emptyList())
        repository.upsertFitnessAge(testUser(), emptyList())
        repository.upsertHeartRateZones(testUser(), emptyList())

        assertThat(count("daily_summary")).isZero()
        // The same count sees a stored day (ADR 0019 U4: the zero is not row-level security hiding rows).
        repository.upsertDailySummaries(testUser(), listOf(dailySummary(LocalDate.parse("2026-03-10"))))
        assertThat(count("daily_summary")).isEqualTo(1)
    }
}
