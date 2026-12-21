package dev.opencoach.app.persistence

import dev.opencoach.app.support.PersistenceTest
import dev.opencoach.app.support.TestDatabase
import dev.opencoach.app.support.bodyBattery
import dev.opencoach.app.support.dailySummary
import dev.opencoach.app.support.hrvRecord
import dev.opencoach.app.support.sleepRecord
import dev.opencoach.app.support.testUser
import dev.opencoach.core.insights.port.EffectDay
import dev.opencoach.core.model.DateRange
import dev.opencoach.core.model.UserId
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate
import java.time.Instant
import java.time.LocalDate

/** The effect-day read (ADR 0008 I9): the same values as the dashboard's days, from one statement that reads only those columns. */
@PersistenceTest
class JdbcEffectDayQueriesTest @Autowired constructor(
    private val effectDays: JdbcEffectDayQueries,
    private val dashboardInputs: JdbcDashboardInputs,
    private val wellness: JdbcWellnessRepository,
    private val jdbc: NamedParameterJdbcTemplate,
    private val db: TestDatabase,
) {
    private val d0 = LocalDate.of(2026, 3, 1)
    private val d1 = d0.plusDays(1)
    private val d2 = d0.plusDays(2)
    private val d3 = d0.plusDays(3)
    private val d4 = d0.plusDays(4)
    private val d5 = d0.plusDays(5)

    private fun sql(statement: String, vararg params: Pair<String, Any?>) = jdbc.update(statement, mapOf("u" to testUser().value, *params))

    private fun summary(date: LocalDate, rhr: Int?, stress: Int?) = sql(
        "INSERT INTO daily_summary (user_id, calendar_date, resting_heart_rate, stress_avg, raw, synced_at) VALUES (:u, :d, :rhr, :stress, '{}', now())",
        "d" to date, "rhr" to rhr, "stress" to stress,
    )

    private fun sleep(date: LocalDate, score: Int?, seconds: Int?, end: Instant?) = sql(
        "INSERT INTO sleep (user_id, calendar_date, score_overall, sleep_seconds, sleep_end, raw, synced_at) VALUES (:u, :d, :score, :seconds, :end, '{}', now())",
        "d" to date, "score" to score, "seconds" to seconds, "end" to end?.let { java.sql.Timestamp.from(it) },
    )

    private fun hrv(date: LocalDate, lastNight: Int?) = sql(
        "INSERT INTO hrv (user_id, calendar_date, last_night_avg, raw, synced_at) VALUES (:u, :d, :hrv, '{}', now())",
        "d" to date, "hrv" to lastNight,
    )

    private fun days(range: DateRange) = effectDays.days(testUser(), range)

    @Test
    fun `a date with only a summary, only a sleep row or only an HRV row is one row with the rest null`() {
        summary(d1, rhr = 41, stress = 47)
        sleep(d2, score = 66, seconds = 61, end = Instant.parse("2026-03-03T06:45:00Z"))
        hrv(d3, lastNight = 71)

        assertThat(days(DateRange(d1, d3))).containsExactly(
            EffectDay(d1, hrvLastNight = null, restingHeartRate = 41, sleepScore = null, sleepSeconds = null, sleepEnd = null, stressAvg = 47),
            EffectDay(d2, null, null, 66, 61, Instant.parse("2026-03-03T06:45:00Z"), null),
            EffectDay(d3, 71, null, null, null, null, null),
        )
    }

    @Test
    fun `both range bounds are included, dates outside are not, a body battery row alone is no day, and the rows come ascending`() {
        // each table has rows on both sides outside, on both bounds (d1, d4) and one inside; the three tables each decide for themselves
        for (d in listOf(d0, d1, d2, d4, d5)) {
            hrv(d, 70 + d.dayOfMonth)
            sleep(d, score = 80 + d.dayOfMonth, seconds = 1000, end = null)
            summary(d, rhr = 40 + d.dayOfMonth, stress = 20 + d.dayOfMonth)
        }
        wellness.upsertBodyBattery(testUser(), listOf(bodyBattery(d3)))

        assertThat(days(DateRange(d1, d4)).map { it.date }).containsExactly(d1, d2, d4)
        for (day in days(DateRange(d1, d4))) {
            val n = day.date.dayOfMonth
            assertThat(day).isEqualTo(EffectDay(day.date, 70 + n, 40 + n, 80 + n, 1000, null, 20 + n))
        }
        assertThat(days(DateRange(d2, d4)).map { it.hrvLastNight }).containsExactly(70 + d2.dayOfMonth, 70 + d4.dayOfMonth)
        assertThat(days(DateRange.single(d4)).map { it.date }).containsExactly(d4)
        assertThat(days(DateRange.single(d3))).isEmpty()
    }

    @Test
    fun `a value Garmin did not report stays null and is not 0`() {
        summary(d1, rhr = null, stress = null)
        sleep(d1, score = null, seconds = null, end = null)
        hrv(d1, lastNight = null)

        assertThat(days(DateRange.single(d1)).single()).isEqualTo(EffectDay(d1, null, null, null, null, null, null))
    }

    @Test
    fun `for a filled range the values equal those of the dashboard days`() {
        wellness.upsertDailySummaries(testUser(), listOf(dailySummary(d0), dailySummary(d2), dailySummary(d3)))
        wellness.upsertSleep(testUser(), listOf(sleepRecord(d1), sleepRecord(d2, score = null), sleepRecord(d3, seconds = null), sleepRecord(d4)))
        wellness.upsertHrv(testUser(), listOf(hrvRecord(d0, lastNightAvg = 61), hrvRecord(d3, lastNightAvg = 63), hrvRecord(d4, lastNightAvg = null)))
        wellness.upsertBodyBattery(testUser(), listOf(bodyBattery(d5)))
        val range = DateRange(d0, d5)

        val fromDashboard = dashboardInputs.days(testUser(), range)
            .map { EffectDay(it.date, it.hrvLastNight, it.restingHeartRate, it.sleepScore, it.sleepSeconds, it.sleepEnd, it.stressAvg) }
            .filter { it.date != d5 } // the body battery row alone: the dashboard lists it, the effect cards have no use for it

        assertThat(fromDashboard).hasSize(5)
        assertThat(days(range)).isEqualTo(fromDashboard)
    }

    @Test
    fun `another user's rows never appear, for the same dates or for dates only the other has`() {
        val a = newUser("effect-a")
        val b = newUser("effect-b")
        val reader = JdbcEffectDayQueries(NamedParameterJdbcTemplate(checkNotNull(db.owner.dataSource))) // the owner connection: only the WHERE user_id keeps rows apart
        seed(a, shared = 61, only = d1, onlyValue = 11)
        seed(b, shared = 99, only = d3, onlyValue = 33)
        val range = DateRange(d0, d5)

        assertThat(reader.days(a, range).map { it.date to it.hrvLastNight }).containsExactly(d1 to 11, d2 to 61)
        assertThat(reader.days(b, range).map { it.date to it.hrvLastNight }).containsExactly(d2 to 99, d3 to 33)
        assertThat(reader.days(a, range).map { it.restingHeartRate }).containsExactly(null, 50) // the summary of d2 is the only one
        assertThat(reader.days(UserId(a.value + b.value + 1000), range)).isEmpty()
    }

    private fun seed(user: UserId, shared: Int, only: LocalDate, onlyValue: Int) {
        for ((day, value) in listOf(d2 to shared, only to onlyValue)) {
            db.owner.update("INSERT INTO hrv (user_id, calendar_date, last_night_avg, raw, synced_at) VALUES (?, ?, ?, '{}', now())", user.value, day, value)
        }
        db.owner.update(
            "INSERT INTO daily_summary (user_id, calendar_date, resting_heart_rate, raw, synced_at) VALUES (?, ?, 50, '{}', now())", user.value, d2,
        )
    }

    private fun newUser(name: String) = UserId(
        checkNotNull(
            db.owner.queryForObject(
                "INSERT INTO app_user (username, password_hash, role, created_at) VALUES (?, 'h', 'USER', now()) RETURNING id",
                Long::class.java, "$name-${System.nanoTime()}",
            ),
        ),
    )
}
