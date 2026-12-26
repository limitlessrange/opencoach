package dev.opencoach.app.persistence

import dev.opencoach.app.support.PersistenceTest
import dev.opencoach.app.support.TestDatabase
import dev.opencoach.app.support.TwoUserData
import dev.opencoach.app.support.TwoUserData.A_ONLY_DAY
import dev.opencoach.app.support.TwoUserData.A_ONLY_ID
import dev.opencoach.app.support.TwoUserData.B_ONLY_DAY
import dev.opencoach.app.support.TwoUserData.B_ONLY_ID
import dev.opencoach.app.support.TwoUserData.DAY
import dev.opencoach.app.support.TwoUserData.SHARED_ID
import dev.opencoach.core.model.UserId
import dev.opencoach.core.model.DateRange
import dev.opencoach.core.model.Vo2MaxSport
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate
import org.springframework.jdbc.core.simple.JdbcClient
import java.time.Instant
import java.util.concurrent.atomic.AtomicInteger

/**
 * ADR 0019 section 2 / U14 for the read models: every query names `user_id` itself. These adapters run on the OWNER
 * connection, which bypasses row-level security, so only the `WHERE user_id = :userId` of each statement can keep the
 * other user's rows out (the RLS-bound path is covered by [UserScopeTest]). Two users hold different values for the
 * same dates and the same activity id, plus dates and ids the other lacks ([TwoUserData]); every "A does not see B" check
 * sits next to the positive check of what A does see.
 */
@PersistenceTest
class MultiUserReadQueriesTest @Autowired constructor(private val db: TestDatabase) {
    private val named by lazy { NamedParameterJdbcTemplate(checkNotNull(db.owner.dataSource)) }
    private val client by lazy { JdbcClient.create(checkNotNull(db.owner.dataSource)) }

    private val overview by lazy { JdbcOverviewQueries(named) }
    private val inputs by lazy { JdbcDashboardInputs(named) }
    private val workouts by lazy { JdbcWorkoutQueries(named) }
    private val status by lazy { JdbcStatusQueries(client) }
    private val insights by lazy { JdbcInsightsQueries(client) }
    private val journal by lazy { JdbcJournalQueries(client) }

    private var a = UserId(1)
    private var b = UserId(1)

    private val week = DateRange(DAY.minusDays(7), DAY.plusDays(7))

    @BeforeEach
    fun twoUsers() {
        val n = counter.incrementAndGet()
        a = newUser("reader-a-$n")
        b = newUser("reader-b-$n")
        TwoUserData.seed(db, a.value, b.value)
    }

    private fun newUser(name: String) = UserId(
        checkNotNull(
            db.owner.queryForObject(
                "INSERT INTO app_user (username, password_hash, role, created_at) VALUES (?, 'h', 'USER', now()) RETURNING id",
                Long::class.java, name,
            ),
        ),
    )

    @Test
    fun `the first user in a fresh database is id 1, the owner the single-user tests act as`() {
        assertThat(db.ownerId()).isEqualTo(dev.opencoach.core.TEST_USER.value)
    }

    @Test
    fun `overview lists days, activities and heart rate of the asked user only`() {
        val daysA = overview.recentDays(a, 20)
        val daysB = overview.recentDays(b, 20)
        assertThat(daysA.map { it.date }).containsExactly(A_ONLY_DAY, DAY)
        assertThat(daysA.single { it.date == DAY }.steps).isEqualTo(1111)
        assertThat(daysA.single { it.date == DAY }.sleepScore).isEqualTo(81)
        assertThat(daysA.single { it.date == DAY }.hrvLastNightAvg).isEqualTo(60)
        assertThat(daysA.single { it.date == DAY }.bodyBatteryMax).isEqualTo(90)
        assertThat(daysB.map { it.date }).containsExactly(DAY, B_ONLY_DAY)
        assertThat(daysB.single { it.date == DAY }.steps).isEqualTo(2222)
        assertThat(daysB.single { it.date == DAY }.sleepScore).isEqualTo(42)
        assertThat(daysB.single { it.date == B_ONLY_DAY }.hrvLastNightAvg).isEqualTo(99)

        assertThat(overview.recentActivities(a, 10).map { it.activityId to it.name }).containsExactly(SHARED_ID to "A-run", A_ONLY_ID to "A-walk")
        assertThat(overview.recentActivities(b, 10).map { it.activityId to it.name }).containsExactly(SHARED_ID to "B-ride", B_ONLY_ID to "B-swim")
        assertThat(overview.recentActivities(a, 10).first().heartRateSampleCount).isEqualTo(1)
        assertThat(overview.recentActivities(a, 10).last().heartRateSampleCount).isZero()

        assertThat(overview.activityHeartRate(a, SHARED_ID).map { it.bpm }).containsExactly(140)
        assertThat(overview.activityHeartRate(b, SHARED_ID).map { it.bpm }).containsExactly(99)
        assertThat(overview.activityHeartRate(a, B_ONLY_ID)).isEmpty() // B's id is unknown to A
        assertThat(overview.activityHeartRate(b, B_ONLY_ID)).isEmpty() // and has no samples for B either: the pair above is the real check
        assertThat(overview.activityHeartRate(b, SHARED_ID)).isNotEmpty()
    }

    @Test
    fun `dashboard inputs read the asked user's days, samples, loads, first day and last sync`() {
        val daysA = inputs.days(a, week).associateBy { it.date }
        val daysB = inputs.days(b, week).associateBy { it.date }
        assertThat(daysA.keys).containsExactly(DAY, A_ONLY_DAY)
        assertThat(daysA.getValue(DAY).steps).isEqualTo(1111)
        assertThat(daysA.getValue(DAY).sleepScore).isEqualTo(81)
        assertThat(daysA.getValue(DAY).bodyBatteryHighest).isEqualTo(90)
        assertThat(daysB.keys).containsExactly(B_ONLY_DAY, DAY)
        assertThat(daysB.getValue(DAY).steps).isEqualTo(2222)
        assertThat(daysB.getValue(DAY).sleepScore).isEqualTo(42)
        assertThat(daysB.getValue(DAY).bodyBatteryHighest).isEqualTo(40)

        val from = Instant.parse("2026-03-14T00:00:00Z")
        val to = Instant.parse("2026-03-15T00:00:00Z")
        assertThat(inputs.bodyBatterySamples(a, listOf(from..to)).map { it.level }).containsExactly(70)
        assertThat(inputs.bodyBatterySamples(b, listOf(from..to)).map { it.level }).containsExactly(20)

        assertThat(inputs.dailyTrainingLoad(a, week)).containsExactlyInAnyOrderEntriesOf(mapOf(DAY to 100.0, DAY.minusDays(1) to 10.0))
        assertThat(inputs.dailyTrainingLoad(b, week)).containsExactlyInAnyOrderEntriesOf(mapOf(DAY to 300.0, DAY.minusDays(2) to 20.0))

        assertThat(inputs.firstStoredDay(a)).isEqualTo(DAY)
        assertThat(inputs.firstStoredDay(b)).isEqualTo(B_ONLY_DAY)
        assertThat(inputs.lastSyncedAt(a)).isEqualTo(Instant.parse("2026-03-15T07:30:00Z"))
        assertThat(inputs.lastSyncedAt(b)).isEqualTo(Instant.parse("2026-03-15T08:00:00Z"))
    }

    @Test
    fun `a user without rows gets empty results, never another user's`() {
        val c = newUser("reader-c-${counter.incrementAndGet()}")

        assertThat(inputs.days(a, week)).isNotEmpty() // the data exists ...
        assertThat(inputs.days(c, week)).isEmpty() // ... and is invisible to C
        assertThat(inputs.firstStoredDay(c)).isNull()
        assertThat(inputs.lastSyncedAt(c)).isNull()
        assertThat(overview.recentActivities(c, 10)).isEmpty()
        assertThat(workouts.typeCounts(c)).isEmpty()
        assertThat(workouts.typeCounts(a)).isNotEmpty()
    }

    @Test
    fun `workout queries return the asked user's activity for a shared id and treat the other user's id as unknown`() {
        assertThat(workouts.activity(a, SHARED_ID)?.name).isEqualTo("A-run")
        assertThat(workouts.activity(b, SHARED_ID)?.name).isEqualTo("B-ride")
        assertThat(workouts.activity(a, A_ONLY_ID)?.name).isEqualTo("A-walk")
        assertThat(workouts.activity(a, B_ONLY_ID)).isNull()
        assertThat(workouts.activity(b, B_ONLY_ID)?.name).isEqualTo("B-swim")
        assertThat(workouts.activity(b, A_ONLY_ID)).isNull()

        assertThat(workouts.activities(a, null, null, 10).map { it.name }).containsExactly("A-run", "A-walk")
        assertThat(workouts.activities(b, null, null, 10).map { it.name }).containsExactly("B-ride", "B-swim")
        assertThat(workouts.activities(a, "cycling", null, 10)).isEmpty() // B's type: nothing for A ...
        assertThat(workouts.activities(b, "cycling", null, 10).map { it.name }).containsExactly("B-ride") // ... but B has it
        assertThat(workouts.typeCounts(a).map { it.typeKey }).containsExactlyInAnyOrder("running", "walking")
        assertThat(workouts.typeCounts(b).map { it.typeKey }).containsExactlyInAnyOrder("cycling", "swimming")

        assertThat(workouts.earlierOfType(a, "running", Instant.parse("2026-03-20T00:00:00Z"), Long.MAX_VALUE, 5).map { it.name }).containsExactly("A-run")
        assertThat(workouts.earlierOfType(a, "cycling", Instant.parse("2026-03-20T00:00:00Z"), Long.MAX_VALUE, 5)).isEmpty()
        assertThat(workouts.earlierOfType(b, "cycling", Instant.parse("2026-03-20T00:00:00Z"), Long.MAX_VALUE, 5).map { it.name }).containsExactly("B-ride")
        val day = Instant.parse("2026-03-14T00:00:00Z") to Instant.parse("2026-03-15T00:00:00Z")
        assertThat(workouts.startingBetween(a, day.first, day.second).map { it.name }).containsExactly("A-run")
        assertThat(workouts.startingBetween(b, day.first, day.second).map { it.name }).containsExactly("B-ride")
        assertThat(workouts.startingOnLocalDate(a, DAY).map { it.name }).containsExactly("A-run")
        assertThat(workouts.startingOnLocalDate(b, DAY).map { it.name }).containsExactly("B-ride")
        // ADR 0027 N4 (d): the latest arrival of the date's activities, per user (the owner connection bypasses RLS: only user_id keeps B out).
        db.owner.update("UPDATE activity SET first_synced_at = ? WHERE user_id = ? AND activity_id = ?", java.sql.Timestamp.from(Instant.parse("2026-03-14T10:00:00Z")), a.value, SHARED_ID)
        db.owner.update("UPDATE activity SET first_synced_at = ? WHERE user_id = ? AND activity_id = ?", java.sql.Timestamp.from(Instant.parse("2026-03-14T20:00:00Z")), b.value, SHARED_ID)
        assertThat(workouts.latestChangeOn(a, DAY, day.first, day.second)).isEqualTo(Instant.parse("2026-03-14T10:00:00Z"))
        assertThat(workouts.latestChangeOn(b, DAY, day.first, day.second)).isEqualTo(Instant.parse("2026-03-14T20:00:00Z"))
        assertThat(workouts.activity(a, SHARED_ID)?.hasHeartRate).isTrue()
        assertThat(workouts.activity(a, A_ONLY_ID)?.hasHeartRate).isFalse()
    }

    @Test
    fun `workout heart rate, route, zones and sleep ends are per user`() {
        assertThat(workouts.heartRate(a, SHARED_ID).map { it.bpm }).containsExactly(140)
        assertThat(workouts.heartRate(b, SHARED_ID).map { it.bpm }).containsExactly(99)
        assertThat(workouts.heartRate(a, B_ONLY_ID)).isEmpty()
        assertThat(workouts.lastHeartRateTimestamps(a, listOf(SHARED_ID, A_ONLY_ID, B_ONLY_ID))).containsExactlyEntriesOf(mapOf(SHARED_ID to TwoUserData.A_HR_AT))
        assertThat(workouts.lastHeartRateTimestamps(b, listOf(SHARED_ID, A_ONLY_ID, B_ONLY_ID))).containsExactlyEntriesOf(mapOf(SHARED_ID to TwoUserData.B_HR_AT))

        assertThat(workouts.routePoints(a, SHARED_ID).map { it.lat }).containsExactly(52.0)
        assertThat(workouts.routePoints(b, SHARED_ID).map { it.lat }).containsExactly(10.0)
        assertThat(workouts.heartRateZones(a, "DEFAULT")?.floors).startsWith(100, 120)
        assertThat(workouts.heartRateZones(b, "DEFAULT")?.floors).startsWith(90, 110)

        assertThat(workouts.sleepEnds(a, week.start, week.end)).containsExactlyEntriesOf(mapOf(DAY to Instant.parse("2026-03-14T06:30:00Z")))
        assertThat(workouts.sleepEnds(b, week.start, week.end)).containsExactlyEntriesOf(mapOf(DAY to Instant.parse("2026-03-14T09:00:00Z")))
    }

    @Test
    fun `status queries read the asked user's sleep arrivals, VO2 max, fitness age, sessions and snapshots`() {
        assertThat(status.sleepArrivals(a, week)).containsOnlyKeys(DAY)
        assertThat(status.sleepArrivals(a, week).getValue(DAY)).isEqualTo(Instant.parse("2026-03-14T06:30:00Z"))
        assertThat(status.sleepArrivals(b, week).getValue(DAY)).isEqualTo(Instant.parse("2026-03-14T09:00:00Z"))

        assertThat(status.vo2Max(a, week).map { it.sport to it.value }).containsExactly(Vo2MaxSport.GENERIC to 50.0)
        assertThat(status.vo2Max(b, week).map { it.sport to it.value }).containsExactly(Vo2MaxSport.CYCLING to 28.0, Vo2MaxSport.GENERIC to 30.0)
        assertThat(status.fitnessAge(a, week).map { it.fitnessAge }).containsExactly(35.0)
        assertThat(status.fitnessAge(b, week).map { it.fitnessAge }).containsExactly(55.0)

        assertThat(status.sessions(a, week).map { it.name }).containsExactly("A-walk", "A-run")
        assertThat(status.sessions(b, week).map { it.name }).containsExactly("B-swim", "B-ride")
        assertThat(status.progressSnapshots(a, week).map { it.stressAvg }).containsExactly(33)
        assertThat(status.progressSnapshots(b, week).map { it.stressAvg }).containsExactly(77)
    }

    @Test
    fun `insight sessions and journal inputs are per user`() {
        assertThat(insights.sessions(a).map { it.id to it.typeKey }).containsExactly(A_ONLY_ID to "walking", SHARED_ID to "running")
        assertThat(insights.sessions(b).map { it.id to it.typeKey }).containsExactly(B_ONLY_ID to "swimming", SHARED_ID to "cycling")

        assertThat(journal.bodyBatteryEvents(a, DAY, DAY).map { it.type to it.impact }).containsExactly("RECOVERY" to 12)
        assertThat(journal.bodyBatteryEvents(b, DAY, DAY).map { it.type to it.impact }).containsExactly("NAP" to -4)
        assertThat(journal.bodyBatteryDays(a, DAY, DAY)).containsExactly(DAY)
        assertThat(journal.bodyBatteryDays(a, B_ONLY_DAY, B_ONLY_DAY)).isEmpty() // B has no body battery on that day either: pair below
        assertThat(journal.bodyBatteryDays(b, DAY, DAY)).containsExactly(DAY)

        val from = Instant.parse("2026-03-14T14:00:00Z")
        val to = Instant.parse("2026-03-14T15:00:00Z")
        assertThat(journal.heartRateSamples(a, from, to).map { it.bpm }).containsExactly(61)
        assertThat(journal.heartRateSamples(b, from, to).map { it.bpm }).containsExactly(99)
    }

    /** An activity without a duration (so the last heart-rate subquery runs), optionally with one heart-rate sample. */
    private fun activityWithoutDuration(user: UserId, id: Long, start: Instant, hrAt: Instant?) {
        db.owner.update(
            "INSERT INTO activity (user_id, activity_id, type_key, start_time, start_time_local, summary_raw, summary_synced_at) " +
                "VALUES (?, ?, 'running', ?, ?, '{}', now())",
            user.value, id, java.sql.Timestamp.from(start),
            java.sql.Timestamp.valueOf(java.time.LocalDateTime.ofInstant(start, java.time.ZoneOffset.UTC)),
        )
        if (hrAt != null) {
            db.owner.update(
                "INSERT INTO activity_heart_rate_sample (user_id, activity_id, ts, bpm) VALUES (?, ?, ?, 120)",
                user.value, id, java.sql.Timestamp.from(hrAt),
            )
        }
    }

    @Test
    fun `the last heart rate of a session without duration is the asked user's own, also for a shared activity id`() {
        val start = Instant.parse("2026-03-14T06:00:00Z")
        val lastOfA = Instant.parse("2026-03-14T06:20:00Z")
        val lastOfB = Instant.parse("2026-03-14T06:50:00Z") // later: a missing correlation would give B's max to A
        activityWithoutDuration(a, NO_DURATION_ID, start, lastOfA)
        activityWithoutDuration(b, NO_DURATION_ID, start, lastOfB)

        assertThat(insights.sessions(a).single { it.id == NO_DURATION_ID }.lastHeartRate).isEqualTo(lastOfA)
        assertThat(insights.sessions(b).single { it.id == NO_DURATION_ID }.lastHeartRate).isEqualTo(lastOfB)
        assertThat(status.sessions(a, week).single { it.id == NO_DURATION_ID }.lastHeartRate).isEqualTo(lastOfA)
        assertThat(status.sessions(b, week).single { it.id == NO_DURATION_ID }.lastHeartRate).isEqualTo(lastOfB)
    }

    @Test
    fun `an activity has heart rate only from its own user's samples, not from another user's samples on the same id`() {
        val start = Instant.parse("2026-03-14T07:00:00Z")
        activityWithoutDuration(a, HR_ONLY_FOR_B_ID, start, hrAt = null)
        activityWithoutDuration(b, HR_ONLY_FOR_B_ID, start, hrAt = start.plusSeconds(600))

        assertThat(workouts.activity(a, HR_ONLY_FOR_B_ID)?.hasHeartRate).isFalse()
        assertThat(workouts.activity(b, HR_ONLY_FOR_B_ID)?.hasHeartRate).isTrue()
    }

    private companion object {
        val counter = AtomicInteger()
        const val NO_DURATION_ID = 50L
        const val HR_ONLY_FOR_B_ID = 51L
    }
}
