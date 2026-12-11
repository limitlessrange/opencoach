package dev.garmincoach.app.persistence

import dev.garmincoach.app.support.PersistenceTest
import dev.garmincoach.app.support.TEST_NOW
import dev.garmincoach.app.support.rawJson
import dev.garmincoach.app.support.testUser
import dev.garmincoach.core.model.DateRange
import dev.garmincoach.core.port.WeightReading
import dev.garmincoach.core.port.WeightSource
import dev.garmincoach.core.model.WeightEntry
import dev.garmincoach.core.model.WeightGoal
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.jdbc.core.JdbcTemplate
import java.time.Instant
import java.time.LocalDate

/** ADR 0021 section 7: the weight tables behind `upsertWeight` / `replaceWeightGoal`, and `JdbcWeightQueries` (with ADR 0033 section 5.3's manual weigh-ins). */
@PersistenceTest
class WeightPersistenceTest @Autowired constructor(
    private val repository: JdbcWellnessRepository,
    private val queries: JdbcWeightQueries,
    private val jdbc: JdbcTemplate,
) {
    private val day = LocalDate.parse("2026-03-10")
    private val morning = Instant.parse("2026-03-10T06:30:00Z")
    private val evening = Instant.parse("2026-03-10T18:10:00Z")

    private fun entry(at: Instant, kg: Double, date: LocalDate = day) =
        WeightEntry(at, date, kg, bmi = 25.9, bodyFatPct = 19.8, muscleMass = 38900.0, raw = rawJson("weight" to kg))

    private fun goal(grams: Double = 80000.0) = WeightGoal(grams, LocalDate.parse("2026-01-01"), null, "MANUAL", rawJson("goalValue" to grams))

    private fun count(table: String) = jdbc.queryForObject("SELECT count(*) FROM $table", Long::class.java)

    @Test
    fun `a weigh-in is stored with its parsed columns, the raw JSON and the sync time`() {
        repository.upsertWeight(testUser(), listOf(entry(morning, 84.3)))

        val row = jdbc.queryForMap(
            "SELECT timestamp_gmt, calendar_date, weight_kg, bmi, body_fat_pct, muscle_mass, raw ->> 'weight' AS raw_weight, synced_at FROM weight_entry",
        )
        assertThat((row["timestamp_gmt"] as java.sql.Timestamp).toInstant()).isEqualTo(morning)
        assertThat(row["calendar_date"].toString()).isEqualTo("2026-03-10")
        assertThat(row["weight_kg"] as java.math.BigDecimal).isEqualByComparingTo("84.3")
        assertThat(row["bmi"] as java.math.BigDecimal).isEqualByComparingTo("25.9")
        assertThat(row["body_fat_pct"] as java.math.BigDecimal).isEqualByComparingTo("19.8")
        assertThat(row["muscle_mass"] as java.math.BigDecimal).isEqualByComparingTo("38900")
        assertThat(row["raw_weight"]).isEqualTo("84.3")
        assertThat((row["synced_at"] as java.sql.Timestamp).toInstant()).isEqualTo(TEST_NOW)
    }

    @Test
    fun `syncing the same weigh-in again is idempotent and a changed value updates the row`() {
        repository.upsertWeight(testUser(), listOf(entry(morning, 84.3), entry(evening, 84.9)))
        repository.upsertWeight(testUser(), listOf(entry(morning, 84.3), entry(evening, 84.9)))
        assertThat(count("weight_entry")).isEqualTo(2)

        repository.upsertWeight(testUser(), listOf(entry(morning, 84.1).copy(bmi = null, muscleMass = null)))

        assertThat(count("weight_entry")).isEqualTo(2)
        val row = jdbc.queryForMap("SELECT weight_kg, bmi, muscle_mass FROM weight_entry WHERE timestamp_gmt = ?", java.sql.Timestamp.from(morning))
        assertThat(row["weight_kg"] as java.math.BigDecimal).isEqualByComparingTo("84.1")
        assertThat(row["bmi"]).isNull()
        assertThat(row["muscle_mass"]).isNull()
    }

    @Test
    fun `an empty list writes nothing`() {
        repository.upsertWeight(testUser(), emptyList())

        assertThat(count("weight_entry")).isZero()
    }

    @Test
    fun `the weight goal is inserted, replaced by a new one and deleted by null`() {
        repository.replaceWeightGoal(testUser(), goal(80000.0))
        repository.replaceWeightGoal(testUser(), goal(78000.0).copy(endDate = LocalDate.parse("2027-01-01"), category = null))

        assertThat(count("weight_goal")).isEqualTo(1)
        val row = jdbc.queryForMap("SELECT goal_grams, start_date, end_date, category, raw ->> 'goalValue' AS raw_goal FROM weight_goal")
        assertThat(row["goal_grams"] as java.math.BigDecimal).isEqualByComparingTo("78000")
        assertThat(row["end_date"].toString()).isEqualTo("2027-01-01")
        assertThat(row["category"]).isNull()
        assertThat(row["raw_goal"]).isEqualTo("78000.0")

        repository.replaceWeightGoal(testUser(), null)

        assertThat(count("weight_goal")).isZero()
        repository.replaceWeightGoal(testUser(), null) // deleting nothing is fine
        assertThat(count("weight_goal")).isZero()
    }

    @Test
    fun `readings come back by calendar date and instant, only inside the range`() {
        repository.upsertWeight(
            testUser(),
            listOf(
                entry(evening, 84.9),
                entry(morning, 84.3),
                entry(Instant.parse("2026-03-09T06:00:00Z"), 85.0, LocalDate.parse("2026-03-09")),
                entry(Instant.parse("2026-03-01T06:00:00Z"), 86.0, LocalDate.parse("2026-03-01")),
                entry(Instant.parse("2026-03-12T06:00:00Z"), 83.0, LocalDate.parse("2026-03-12")),
            ),
        )

        val readings = queries.readings(testUser(), LocalDate.parse("2026-03-09"), LocalDate.parse("2026-03-11"))

        assertThat(readings.map { Triple(it.timestamp, it.date, it.weightKg) }).containsExactly(
            Triple(Instant.parse("2026-03-09T06:00:00Z"), LocalDate.parse("2026-03-09"), 85.0),
            Triple(morning, day, 84.3),
            Triple(evening, day, 84.9),
        )
    }

    @Test
    fun `replacing a chunk deletes the stored weigh-ins in its range that Garmin no longer returns, and only those (R11)`() {
        val d9 = LocalDate.parse("2026-03-09")
        val d11 = LocalDate.parse("2026-03-11")
        val gone = Instant.parse("2026-03-10T05:00:00Z")
        repository.upsertWeight(
            testUser(),
            listOf(
                entry(gone, 90.0), entry(morning, 84.3), entry(evening, 84.9),
                entry(Instant.parse("2026-03-09T06:00:00Z"), 85.0, d9), // inside the chunk, still returned
                entry(Instant.parse("2026-03-08T06:00:00Z"), 86.0, LocalDate.parse("2026-03-08")), // before the chunk: untouched
                entry(Instant.parse("2026-03-12T06:00:00Z"), 83.0, LocalDate.parse("2026-03-12")), // after the chunk: untouched
            ),
        )

        repository.replaceWeight(
            testUser(), DateRange(d9, d11),
            listOf(entry(morning, 84.2), entry(evening, 84.9), entry(Instant.parse("2026-03-09T06:00:00Z"), 85.0, d9)),
        )

        assertThat(jdbc.queryForList("SELECT timestamp_gmt FROM weight_entry ORDER BY timestamp_gmt", java.sql.Timestamp::class.java).map { checkNotNull(it).toInstant() })
            .containsExactly(
                Instant.parse("2026-03-08T06:00:00Z"), Instant.parse("2026-03-09T06:00:00Z"), morning, evening, Instant.parse("2026-03-12T06:00:00Z"),
            )
        assertThat(jdbc.queryForObject("SELECT weight_kg FROM weight_entry WHERE timestamp_gmt = ?", java.math.BigDecimal::class.java, java.sql.Timestamp.from(morning)))
            .describedAs("a returned entry is updated").isEqualByComparingTo("84.2")
    }

    @Test
    fun `an empty chunk deletes everything stored in its range, an empty list outside any data deletes nothing`() {
        repository.upsertWeight(testUser(), listOf(entry(morning, 84.3)))

        repository.replaceWeight(testUser(), DateRange(LocalDate.parse("2026-03-11"), LocalDate.parse("2026-03-12")), emptyList())
        assertThat(count("weight_entry")).isEqualTo(1)

        repository.replaceWeight(testUser(), DateRange(LocalDate.parse("2026-03-10"), LocalDate.parse("2026-03-10")), emptyList())
        assertThat(count("weight_entry")).isZero()
    }

    @Test
    fun `the latest weigh-in is the newest calendar date and instant up to the day asked for, however old (R13)`() {
        assertThat(queries.latest(testUser(), day)).isNull()
        repository.upsertWeight(
            testUser(),
            listOf(
                entry(Instant.parse("2025-06-01T06:00:00Z"), 91.0, LocalDate.parse("2025-06-01")),
                entry(morning, 84.3), entry(evening, 84.9),
                entry(Instant.parse("2026-03-20T06:00:00Z"), 80.0, LocalDate.parse("2026-03-20")),
            ),
        )

        assertThat(queries.latest(testUser(), LocalDate.parse("2026-03-15"))).isEqualTo(WeightReading(evening, day, 84.9, fatPct = 19.8, muscleGrams = 38900.0))
        assertThat(queries.latest(testUser(), LocalDate.parse("2026-03-09"))?.weightKg).isEqualTo(91.0)
        assertThat(queries.latest(testUser(), LocalDate.parse("2025-01-01"))).isNull()
    }

    private fun manual(date: LocalDate, kg: Double, enteredAt: Instant) = jdbc.update(
        "INSERT INTO manual_weigh_in (user_id, calendar_date, weight_kg, entered_at) VALUES (?, ?, ?, ?)",
        testUser().value, date, java.math.BigDecimal.valueOf(kg), java.sql.Timestamp.from(enteredAt),
    )

    @Test
    fun `readings return the Garmin and the manual weigh-ins of the range together, each with its source, by date and instant`() {
        repository.upsertWeight(testUser(), listOf(entry(morning, 84.3)))
        manual(day, 95.0, Instant.parse("2026-03-10T09:00:00Z"))
        manual(LocalDate.parse("2026-03-09"), 85.1, Instant.parse("2026-03-14T20:00:00Z"))
        manual(LocalDate.parse("2026-03-12"), 83.0, Instant.parse("2026-03-12T07:00:00Z")) // outside the range

        val readings = queries.readings(testUser(), LocalDate.parse("2026-03-09"), LocalDate.parse("2026-03-11"))

        assertThat(readings).containsExactly(
            WeightReading(Instant.parse("2026-03-14T20:00:00Z"), LocalDate.parse("2026-03-09"), 85.1, WeightSource.MANUAL),
            WeightReading(morning, day, 84.3, WeightSource.GARMIN, fatPct = 19.8, muscleGrams = 38900.0),
            WeightReading(Instant.parse("2026-03-10T09:00:00Z"), day, 95.0, WeightSource.MANUAL),
        )
    }

    @Test
    fun `body water is stored in its own column, updated by a re-sync, and read by readings and latest, null for a manual row (ADR 0037 C1, C2)`() {
        repository.upsertWeight(testUser(), listOf(entry(morning, 84.3).copy(bodyWaterPct = 55.2), entry(evening, 84.9)))
        manual(LocalDate.parse("2026-03-09"), 85.1, Instant.parse("2026-03-09T20:00:00Z"))

        assertThat(jdbc.queryForObject("SELECT body_water_pct FROM weight_entry WHERE timestamp_gmt = ?", java.math.BigDecimal::class.java, java.sql.Timestamp.from(morning)))
            .isEqualByComparingTo("55.2")
        assertThat(jdbc.queryForObject("SELECT body_water_pct FROM weight_entry WHERE timestamp_gmt = ?", java.math.BigDecimal::class.java, java.sql.Timestamp.from(evening))).isNull()
        val readings = queries.readings(testUser(), LocalDate.parse("2026-03-09"), LocalDate.parse("2026-03-11"))
        assertThat(readings.map { it.source to it.waterPct }).containsExactly(WeightSource.MANUAL to null, WeightSource.GARMIN to 55.2, WeightSource.GARMIN to null)
        assertThat(queries.latest(testUser(), LocalDate.parse("2026-03-10"))?.waterPct).describedAs("the evening reading has none").isNull()

        repository.upsertWeight(testUser(), listOf(entry(morning, 84.3).copy(bodyWaterPct = 56.0), entry(evening, 84.9).copy(bodyWaterPct = 54.5)))

        assertThat(queries.readings(testUser(), day, day).map { it.waterPct }).containsExactly(56.0, 54.5)
        repository.upsertWeight(testUser(), listOf(entry(morning, 84.3)))
        assertThat(queries.readings(testUser(), day, day).map { it.waterPct }).describedAs("a re-sync without water clears it").containsExactly(null, 54.5)
    }

    @Test
    fun `readings and latest carry body fat percent and muscle grams of a Garmin row, null for a manual row and for a scale without them (ADR 0036)`() {
        repository.upsertWeight(testUser(), listOf(entry(morning, 84.3), entry(evening, 84.9).copy(bodyFatPct = null, muscleMass = null)))
        manual(LocalDate.parse("2026-03-09"), 85.1, Instant.parse("2026-03-09T20:00:00Z"))

        val readings = queries.readings(testUser(), LocalDate.parse("2026-03-09"), LocalDate.parse("2026-03-11"))

        assertThat(readings.map { it.source to (it.fatPct to it.muscleGrams) }).containsExactly(
            WeightSource.MANUAL to (null to null),
            WeightSource.GARMIN to (19.8 to 38900.0),
            WeightSource.GARMIN to (null to null),
        )
        assertThat(queries.latest(testUser(), LocalDate.parse("2026-03-15"))).isEqualTo(WeightReading(evening, day, 84.9))
        assertThat(queries.latest(testUser(), LocalDate.parse("2026-03-09"))).isEqualTo(
            WeightReading(Instant.parse("2026-03-09T20:00:00Z"), LocalDate.parse("2026-03-09"), 85.1, WeightSource.MANUAL),
        )
    }

    @Test
    fun `the latest weigh-in of a day with a Garmin and a later manual weigh-in is the Garmin one, Garmin wins the day`() {
        repository.upsertWeight(testUser(), listOf(entry(morning, 84.3)))
        // Entered by hand after the Garmin weigh-in of the same date: newer by instant, still not the day's reading.
        manual(day, 95.0, Instant.parse("2026-03-10T21:00:00Z"))

        assertThat(queries.latest(testUser(), LocalDate.parse("2026-03-15"))).isEqualTo(WeightReading(morning, day, 84.3, WeightSource.GARMIN, 19.8, 38900.0))
    }

    @Test
    fun `a manual weigh-in of a later date than the last Garmin one is the latest, and one up to the day asked for only`() {
        repository.upsertWeight(testUser(), listOf(entry(morning, 84.3)))
        manual(LocalDate.parse("2026-03-11"), 83.9, Instant.parse("2026-03-11T07:00:00Z"))

        assertThat(queries.latest(testUser(), LocalDate.parse("2026-03-15")))
            .isEqualTo(WeightReading(Instant.parse("2026-03-11T07:00:00Z"), LocalDate.parse("2026-03-11"), 83.9, WeightSource.MANUAL))
        assertThat(queries.latest(testUser(), day)).isEqualTo(WeightReading(morning, day, 84.3, WeightSource.GARMIN, 19.8, 38900.0))
    }

    @Test
    fun `the Garmin goal in grams is read, and null when there is none`() {
        assertThat(queries.garminGoalGrams(testUser())).isNull()

        repository.replaceWeightGoal(testUser(), goal(80000.0))
        assertThat(queries.garminGoalGrams(testUser())).isEqualTo(80000.0)

        repository.replaceWeightGoal(testUser(), null)
        assertThat(queries.garminGoalGrams(testUser())).isNull()
    }
}
