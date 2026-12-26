package dev.opencoach.app.persistence

import dev.opencoach.app.support.PersistenceTest
import dev.opencoach.app.support.testUser
import dev.opencoach.core.onboarding.Evidence
import dev.opencoach.core.sync.RefusedDay
import dev.opencoach.core.sync.SyncState
import dev.opencoach.core.sync.SyncStream
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.context.annotation.Import
import org.springframework.jdbc.core.JdbcTemplate
import java.time.Instant
import java.time.LocalDate

/** The evidence behind the defaults (ADR 0033 section 3.2): the windows, the kcal > 0 rule and `known`. */
@PersistenceTest
@Import(JdbcFunctionEvidence::class)
class JdbcFunctionEvidenceTest @Autowired constructor(
    private val evidence: JdbcFunctionEvidence,
    private val syncState: JdbcSyncStateRepository,
    private val jdbc: JdbcTemplate,
) {
    private val today = LocalDate.of(2026, 12, 5)
    private val owner get() = testUser().value

    private fun foodDay(date: LocalDate, kcal: Int?) {
        jdbc.update(
            "INSERT INTO garmin_food_day (user_id, calendar_date, kcal, raw, synced_at) VALUES (?, ?, ?, '{}'::jsonb, now())",
            owner, date, kcal,
        )
    }

    private fun weighIn(date: LocalDate, hour: Int = 7) {
        jdbc.update(
            "INSERT INTO weight_entry (user_id, timestamp_gmt, calendar_date, weight_kg, raw, synced_at) VALUES (?, ?::timestamptz, ?, 80, '{}'::jsonb, now())",
            owner, "${date}T0$hour:00:00Z", date,
        )
    }

    private fun synced(stream: SyncStream, oldest: LocalDate?, complete: Boolean = false) {
        syncState.save(testUser(), SyncState(stream, oldestSyncedDate = oldest, backfillCompletedAt = if (complete) Instant.parse("2026-12-05T08:00:00Z") else null))
    }

    @Test
    fun `six food days in the window are not seven, and seven are`() {
        for (i in 1..6) foodDay(today.minusDays(i.toLong()), 2000)
        assertThat(evidence.foodDays28(testUser(), today).days).isEqualTo(6)

        foodDay(today.minusDays(7), 1800)
        assertThat(evidence.foodDays28(testUser(), today).days).isEqualTo(7)
    }

    @Test
    fun `the food window is today minus 28 through yesterday and only counts kcal above zero`() {
        foodDay(today.minusDays(28), 2000) // first day inside
        foodDay(today.minusDays(29), 2000) // one day too old
        foodDay(today, 2000) // today is not in the window
        foodDay(today.minusDays(1), 0) // zero kcal
        foodDay(today.minusDays(2), null) // no kcal

        assertThat(evidence.foodDays28(testUser(), today).days).isEqualTo(1)
    }

    @Test
    fun `a weigh-in on day 90 counts and one on day 91 does not`() {
        weighIn(today.minusDays(91))
        assertThat(evidence.weighIns90(testUser(), today).days).isZero()

        weighIn(today.minusDays(90))
        assertThat(evidence.weighIns90(testUser(), today).days).isEqualTo(1)
    }

    @Test
    fun `a weigh-in today counts and two on one date count as one day`() {
        weighIn(today)
        weighIn(today, hour = 8)

        assertThat(evidence.weighIns90(testUser(), today).days).isEqualTo(1)
    }

    @Test
    fun `none is not known before the window is synced`() {
        assertThat(evidence.foodDays28(testUser(), today)).isEqualTo(Evidence(0, known = false))
        assertThat(evidence.weighIns90(testUser(), today)).isEqualTo(Evidence(0, known = false))

        synced(SyncStream.FOOD_LOG, today.minusDays(27))
        synced(SyncStream.WEIGHT, today.minusDays(89))

        assertThat(evidence.foodDays28(testUser(), today).known).describedAs("food oldest synced day 27").isFalse()
        assertThat(evidence.weighIns90(testUser(), today).known).describedAs("weight oldest synced day 89").isFalse()
    }

    @Test
    fun `none is known once the oldest synced date reaches the window start`() {
        synced(SyncStream.FOOD_LOG, today.minusDays(28))
        synced(SyncStream.WEIGHT, today.minusDays(90))

        assertThat(evidence.foodDays28(testUser(), today)).isEqualTo(Evidence(0, known = true))
        assertThat(evidence.weighIns90(testUser(), today)).isEqualTo(Evidence(0, known = true))
    }

    @Test
    fun `none is known when the backfill is complete even if the oldest date is later`() {
        synced(SyncStream.FOOD_LOG, today.minusDays(3), complete = true)
        synced(SyncStream.WEIGHT, null, complete = true)

        assertThat(evidence.foodDays28(testUser(), today).known).isTrue()
        assertThat(evidence.weighIns90(testUser(), today).known).isTrue()
    }

    @Test
    fun `no food is not known while Garmin refused as many days of the window as the food function needs (ADR 0048 R41)`() {
        fun refused(vararg daysAgo: Long) = syncState.save(
            testUser(),
            SyncState(
                SyncStream.FOOD_LOG, oldestSyncedDate = today.minusDays(119), backfillCompletedAt = Instant.parse("2026-12-05T08:00:00Z"),
                refusedDays = daysAgo.map { RefusedDay(today.minusDays(it), 3, Instant.parse("2026-12-05T08:00:00Z")) },
            ),
        )

        refused(1, 2, 3, 4, 5, 6, 40)
        assertThat(evidence.foodDays28(testUser(), today).known).describedAs("six in the window cannot turn it on").isTrue()

        refused(1, 2, 3, 4, 5, 6, 28)
        assertThat(evidence.foodDays28(testUser(), today).known).isFalse()
    }

    @Test
    fun `positive evidence is known at once, before any coverage`() {
        foodDay(today.minusDays(1), 2000)
        weighIn(today)

        assertThat(evidence.foodDays28(testUser(), today)).isEqualTo(Evidence(1, known = true))
        assertThat(evidence.weighIns90(testUser(), today)).isEqualTo(Evidence(1, known = true))
    }

    @Test
    fun `the other stream's coverage does not make a stream known`() {
        synced(SyncStream.WEIGHT, today.minusDays(200), complete = true)

        assertThat(evidence.foodDays28(testUser(), today).known).isFalse()
    }
}
