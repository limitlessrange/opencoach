package dev.opencoach.app.persistence

import dev.opencoach.app.scope.UserScope
import dev.opencoach.app.support.testUser
import dev.opencoach.app.support.PersistenceTest
import dev.opencoach.core.owner.*
import dev.opencoach.app.support.activityDetail
import dev.opencoach.app.support.activityFile
import dev.opencoach.app.support.activitySummary
import dev.opencoach.app.support.sleepRecord
import dev.opencoach.core.model.HeartRateZoneRow
import dev.opencoach.core.workout.TypeCount
import dev.opencoach.core.workout.WorkoutCursor
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate
import java.time.Instant
import java.time.LocalDate

@PersistenceTest
class JdbcWorkoutQueriesTest @Autowired constructor(
    private val queries: JdbcWorkoutQueries,
    private val activities: JdbcActivityRepository,
    private val wellness: JdbcWellnessRepository,
    private val jdbc: NamedParameterJdbcTemplate,
) {
    private fun t(text: String) = Instant.parse(text)

    private fun save(id: Long, start: String?, type: String? = "running") =
        activities.upsertSummaries(testUser(), listOf(activitySummary(id, start?.let(::t)).copy(typeKey = type)))

    @Test
    fun `activity maps every column, the array and has_heart_rate`() {
        save(1, "2026-03-10T08:00:00Z")
        activities.saveDetail(testUser(), activityDetail(1))
        activities.saveFile(testUser(), activityFile(1, 100, 110, start = t("2026-03-10T08:00:00Z")))
        save(2, "2026-03-10T09:00:00Z")

        val a = checkNotNull(queries.activity(1))

        assertThat(a.name).isEqualTo("Run 1")
        assertThat(a.typeKey).isEqualTo("running")
        assertThat(a.startTime).isEqualTo(t("2026-03-10T08:00:00Z"))
        assertThat(a.durationSeconds).isEqualTo(1800.0)
        assertThat(a.distanceMeters).isEqualTo(5000.0)
        assertThat(a.averageHeartRate).isEqualTo(140.0)
        assertThat(a.maxHeartRate).isEqualTo(170.0)
        assertThat(a.calories).isEqualTo(400.0)
        assertThat(a.aerobicTrainingEffect).isEqualTo(3.2)
        assertThat(a.anaerobicTrainingEffect).isEqualTo(0.5)
        assertThat(a.trainingLoad).isEqualTo(90.0)
        assertThat(a.trainingEffectLabel).isEqualTo("TEMPO")
        assertThat(a.bodyBatteryDifference).isEqualTo(-12.0)
        assertThat(a.recoveryHeartRate).isEqualTo(30)
        assertThat(a.hrTimeInZoneSeconds).containsExactly(60.0, 600.0, null, 300.0, 0.0)
        assertThat(a.hasHeartRate).isTrue()
        assertThat(checkNotNull(queries.activity(2)).hasHeartRate).isFalse()
        assertThat(queries.activity(404)).isNull()
    }

    @Test
    fun `activities are newest first, filtered by exact type, and before is exclusive`() {
        save(1, "2026-03-10T08:00:00Z")
        save(2, "2026-03-11T08:00:00Z", "yoga")
        save(3, "2026-03-12T08:00:00Z")
        save(4, null)

        assertThat(queries.activities(null, null, 10).map { it.id }).containsExactly(3, 2, 1)
        assertThat(queries.activities("running", null, 10).map { it.id }).containsExactly(3, 1)
        assertThat(queries.activities("curling", null, 10)).isEmpty()
        assertThat(queries.activities(null, WorkoutCursor(t("2026-03-12T08:00:00Z"), null), 10).map { it.id }).containsExactly(2, 1)
        assertThat(queries.activities(null, null, 2).map { it.id }).containsExactly(3, 2)
        assertThat(queries.activity(4)).isNull()
    }

    @Test
    fun `the keyset cursor pages rows sharing a start time without skipping or duplicating`() {
        save(1, "2026-03-10T08:00:00Z")
        save(2, "2026-03-12T08:00:00Z")
        save(3, "2026-03-12T08:00:00Z")
        save(4, "2026-03-12T08:00:00Z")
        val tie = t("2026-03-12T08:00:00Z")

        assertThat(queries.activities(null, null, 10).map { it.id }).containsExactly(4, 3, 2, 1)
        assertThat(queries.activities(null, WorkoutCursor(tie, 3), 10).map { it.id }).containsExactly(2, 1)
        assertThat(queries.activities(null, WorkoutCursor(tie, 2), 10).map { it.id }).containsExactly(1)
        assertThat(queries.activities(null, WorkoutCursor(tie, null), 10).map { it.id }).containsExactly(1)
        assertThat(queries.activities("curling", WorkoutCursor(tie, 3), 10)).isEmpty()
    }

    @Test
    fun `a type filter combines with a tie cursor`() {
        save(1, "2026-03-12T08:00:00Z")
        save(2, "2026-03-12T08:00:00Z", "yoga")
        save(3, "2026-03-12T08:00:00Z")
        save(4, "2026-03-12T08:00:00Z")
        save(5, "2026-03-10T08:00:00Z")
        val tie = t("2026-03-12T08:00:00Z")

        assertThat(queries.activities("running", WorkoutCursor(tie, 4), 10).map { it.id }).containsExactly(3, 1, 5)
        assertThat(queries.activities("running", WorkoutCursor(tie, 3), 10).map { it.id }).containsExactly(1, 5)
        assertThat(queries.activities("yoga", WorkoutCursor(tie, 3), 10).map { it.id }).containsExactly(2)
        assertThat(queries.activities("yoga", WorkoutCursor(tie, 2), 10)).isEmpty()
    }

    @Test
    fun `a microsecond precision start survives encode, parse and SQL equality with a tie`() {
        val micro = "2026-03-12T08:00:00.123456Z"
        save(1, micro)
        save(2, micro)
        save(3, micro)
        save(4, "2026-03-12T08:00:00.123457Z")

        val stored = checkNotNull(queries.activity(3)).startTime
        assertThat(stored).isEqualTo(t(micro))
        val cursor = checkNotNull(WorkoutCursor.parse(WorkoutCursor(stored, 3).encode()))

        assertThat(cursor).isEqualTo(WorkoutCursor(t(micro), 3))
        assertThat(queries.activities(null, cursor, 10).map { it.id }).containsExactly(2, 1)
    }

    @Test
    fun `type counts are all time, count descending, and skip activities without a start`() {
        save(1, "2026-03-10T08:00:00Z")
        save(2, "2026-03-11T08:00:00Z")
        save(3, "2026-03-12T08:00:00Z", "yoga")
        save(4, null)
        save(5, "2026-03-13T08:00:00Z", null)

        assertThat(queries.typeCounts()).containsExactly(TypeCount("running", 2), TypeCount("yoga", 1))
    }

    @Test
    fun `earlier sessions of a type are strictly before the start, newest first`() {
        save(1, "2026-03-10T08:00:00Z")
        save(2, "2026-03-11T08:00:00Z", "yoga")
        save(3, "2026-03-12T08:00:00Z")
        save(4, "2026-03-13T08:00:00Z")

        assertThat(queries.earlierOfType("running", t("2026-03-13T08:00:00Z"), 4, 9).map { it.id }).containsExactly(3, 1)
        assertThat(queries.earlierOfType("running", t("2026-03-13T08:00:00Z"), 4, 1).map { it.id }).containsExactly(3)
    }

    @Test
    fun `of two sessions with the same start the one with the lower id is the earlier one (ADR 0048 R12)`() {
        save(7, "2026-03-13T08:00:00Z")
        save(5, "2026-03-13T08:00:00Z")
        save(9, "2026-03-13T08:00:00Z")
        save(1, "2026-03-10T08:00:00Z")

        assertThat(queries.earlierOfType("running", t("2026-03-13T08:00:00Z"), 7, 9).map { it.id }).containsExactly(5, 1)
        assertThat(queries.earlierOfType("running", t("2026-03-13T08:00:00Z"), 5, 9).map { it.id }).containsExactly(1)
        assertThat(queries.earlierOfType("running", t("2026-03-13T08:00:00Z"), 9, 9).map { it.id }).containsExactly(7, 5, 1)
    }

    @Test
    fun `starting between includes from and excludes the upper bound`() {
        save(1, "2026-03-10T08:00:00Z")
        save(2, "2026-03-10T09:00:00Z")
        save(3, "2026-03-10T10:00:00Z")

        assertThat(queries.startingBetween(t("2026-03-10T08:00:00Z"), t("2026-03-10T10:00:00Z")).map { it.id }).containsExactly(1, 2)
    }

    @Test
    fun `starting on a local date uses start_time_local and is oldest first`() {
        // activitySummary's local time is UTC+1: 23:30Z is 00:30 local on the next day
        save(1, "2026-03-10T23:30:00Z")
        save(2, "2026-03-10T07:00:00Z")
        save(3, "2026-03-11T07:00:00Z")

        assertThat(queries.startingOnLocalDate(LocalDate.of(2026, 3, 10)).map { it.id }).containsExactly(2)
        assertThat(queries.startingOnLocalDate(LocalDate.of(2026, 3, 11)).map { it.id }).containsExactly(1, 3)
    }

    @Test
    fun `heart rate is ordered by time and the last timestamps are per activity`() {
        save(1, "2026-03-10T08:00:00Z")
        save(2, "2026-03-10T09:00:00Z")
        save(3, "2026-03-10T10:00:00Z")
        activities.saveFile(testUser(), activityFile(1, 100, 110, 120, start = t("2026-03-10T08:00:00Z")))
        activities.saveFile(testUser(), activityFile(2, 90, start = t("2026-03-10T09:00:00Z")))

        assertThat(queries.heartRate(1).map { it.bpm }).containsExactly(100, 110, 120)
        assertThat(queries.lastHeartRateTimestamps(listOf(1, 2, 3)))
            .containsExactlyInAnyOrderEntriesOf(mapOf(1L to t("2026-03-10T08:00:02Z"), 2L to t("2026-03-10T09:00:00Z")))
        assertThat(queries.lastHeartRateTimestamps(emptyList())).isEmpty()
    }

    @Test
    fun `zones are looked up by sport with the five floors in order`() {
        jdbc.update(
            """
            INSERT INTO heart_rate_zones (user_id, sport, zone1_floor, zone2_floor, zone3_floor, zone4_floor, zone5_floor, raw, synced_at)
            VALUES (:u, 'DEFAULT', 98, 118, 137, NULL, 176, '{}', now()), (:u, 'RUNNING', 100, 120, 140, 160, 180, '{}', now())
            """.trimIndent(),
            mapOf("u" to testUser().value),
        )

        assertThat(queries.heartRateZones("DEFAULT")).isEqualTo(HeartRateZoneRow("DEFAULT", listOf(98, 118, 137, null, 176)))
        assertThat(queries.heartRateZones("RUNNING")?.floors).containsExactly(100, 120, 140, 160, 180)
        assertThat(queries.heartRateZones("CYCLING")).isNull()
    }

    private fun arrived(id: Long, at: String?, user: Long = testUser().value) {
        jdbc.update("UPDATE activity SET first_synced_at = :t WHERE user_id = :u AND activity_id = :id", mapOf("t" to at?.let { java.sql.Timestamp.from(t(it)) }, "u" to user, "id" to id))
    }

    private fun feelSaved(id: Long, at: String) {
        jdbc.update(
            "INSERT INTO activity_feel (user_id, activity_id, feel, note, updated_at) VALUES (:u, :id, 'GOOD', NULL, :t)",
            mapOf("u" to testUser().value, "id" to id, "t" to java.sql.Timestamp.from(t(at))),
        )
    }

    private val day = LocalDate.of(2026, 3, 10)
    private val from = t("2026-03-09T23:00:00Z") // 2026-03-10 in Europe/Amsterdam
    private val to = t("2026-03-10T23:00:00Z")

    @Test
    fun `latestChangeOn returns the latest arrival or feel change of the date's activities, only the asking user's, and null without any`() {
        assertThat(queries.latestChangeOn(testUser(), day, from, to)).describedAs("no activity").isNull()
        save(1, "2026-03-10T08:00:00Z")
        save(2, "2026-03-10T09:00:00Z")
        save(3, "2026-03-11T08:00:00Z") // another local date
        assertThat(queries.latestChangeOn(testUser(), day, from, to)).describedAs("rows exist, each with the fixed test clock as arrival").isNotNull()
        arrived(1, null)
        arrived(2, null)
        assertThat(queries.latestChangeOn(testUser(), day, from, to)).describedAs("rows from before V44 have no arrival time").isNull()

        arrived(1, "2026-03-10T10:00:00Z")
        arrived(2, "2026-03-10T10:20:00Z")
        arrived(3, "2026-03-11T23:00:00Z")
        assertThat(queries.latestChangeOn(testUser(), day, from, to)).describedAs("the other date's arrival does not count").isEqualTo(t("2026-03-10T10:20:00Z"))

        feelSaved(1, "2026-03-10T12:00:00Z")
        assertThat(queries.latestChangeOn(testUser(), day, from, to)).describedAs("a feel saved later wins").isEqualTo(t("2026-03-10T12:00:00Z"))

        val other = checkNotNull(
            jdbc.queryForObject(
                "INSERT INTO app_user (username, password_hash, role, created_at) VALUES ('latest-change-other', 'h', 'USER', now()) RETURNING id",
                emptyMap<String, Any>(), Long::class.java,
            ),
        )
        UserScope.run(other) {
            activities.upsertSummaries(dev.opencoach.core.model.UserId(other), listOf(activitySummary(77, t("2026-03-10T08:00:00Z"))))
            arrived(77, "2026-03-10T22:00:00Z", other)
            assertThat(queries.latestChangeOn(dev.opencoach.core.model.UserId(other), day, from, to)).isEqualTo(t("2026-03-10T22:00:00Z"))
        }
        assertThat(queries.latestChangeOn(testUser(), day, from, to)).describedAs("the other user's later arrival is not seen").isEqualTo(t("2026-03-10T12:00:00Z"))
    }

    @Test
    fun `an activity without a local start time counts by its start time in the sync zone`() {
        save(5, "2026-03-12T23:30:00Z") // 00:30 on the 13th in Europe/Amsterdam
        jdbc.update("UPDATE activity SET start_time_local = NULL WHERE user_id = :u AND activity_id = 5", mapOf("u" to testUser().value))
        arrived(5, "2026-03-13T00:10:00Z")

        val onThe13th = queries.latestChangeOn(testUser(), LocalDate.of(2026, 3, 13), t("2026-03-12T23:00:00Z"), t("2026-03-13T23:00:00Z"))
        val onThe12th = queries.latestChangeOn(testUser(), LocalDate.of(2026, 3, 12), t("2026-03-11T23:00:00Z"), t("2026-03-12T23:00:00Z"))

        assertThat(onThe13th).isEqualTo(t("2026-03-13T00:10:00Z"))
        assertThat(onThe12th).isNull()
    }

    @Test
    fun `sleep ends are keyed by wake date and rows without an end are absent`() {
        wellness.upsertSleep(testUser(), listOf(sleepRecord(LocalDate.of(2026, 3, 10)), sleepRecord(LocalDate.of(2026, 3, 11)).copy(sleepEnd = null), sleepRecord(LocalDate.of(2026, 3, 13))))

        assertThat(queries.sleepEnds(LocalDate.of(2026, 3, 10), LocalDate.of(2026, 3, 12)))
            .containsExactlyEntriesOf(mapOf(LocalDate.of(2026, 3, 10) to t("2026-03-10T06:30:00Z")))
    }
}
