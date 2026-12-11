package dev.garmincoach.app.support

import java.sql.Timestamp
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime

/**
 * Two users whose Garmin data can be told apart (ADR 0019 U11): the same dates and the same activity id hold different
 * values, and each has dates and ids the other lacks. Written through the owner connection (it bypasses row-level
 * security), with `user_id` named in every insert.
 *
 * | | A | B |
 * |---|---|---|
 * | `daily_summary` 2026-03-14 steps | 1111 | 2222 |
 * | `daily_summary` other date | 2026-03-15 (1112) | 2026-03-10 (5555) |
 * | `sleep` 2026-03-14 score | 81 | 42 |
 * | activity id 7 | "A-run", running | "B-ride", cycling |
 * | other activity id | 8 "A-walk" | 100 "B-swim" |
 */
object TwoUserData {
    val DAY = LocalDate.parse("2026-03-14")
    val A_ONLY_DAY = LocalDate.parse("2026-03-15")
    val B_ONLY_DAY = LocalDate.parse("2026-03-10")

    const val SHARED_ID = 7L
    const val A_ONLY_ID = 8L
    const val B_ONLY_ID = 100L

    val A_RUN_START: Instant = Instant.parse("2026-03-14T17:00:00Z")
    val B_RIDE_START: Instant = Instant.parse("2026-03-14T19:00:00Z")
    val A_HR_AT: Instant = Instant.parse("2026-03-14T17:10:00Z")
    val B_HR_AT: Instant = Instant.parse("2026-03-14T19:10:00Z")

    /** Seeds both users; [a] and [b] are existing `app_user` ids. */
    fun seed(db: TestDatabase, a: Long, b: Long) {
        seedWellness(db, a, steps = 1111, otherDay = A_ONLY_DAY, otherSteps = 1112, score = 81, sleepSeconds = 27000, wake = "2026-03-14T06:30:00Z",
            hrv = 60, hrvDay = DAY, highest = 90, lowest = 10, level = 70, sampleAt = "2026-03-14T06:30:00Z", eventType = "RECOVERY",
            eventAt = "2026-03-14T14:00:00Z", impact = 12, bpm = 61)
        seedWellness(db, b, steps = 2222, otherDay = B_ONLY_DAY, otherSteps = 5555, score = 42, sleepSeconds = 18000, wake = "2026-03-14T09:00:00Z",
            hrv = 99, hrvDay = B_ONLY_DAY, highest = 40, lowest = 3, level = 20, sampleAt = "2026-03-14T09:00:00Z", eventType = "NAP",
            eventAt = "2026-03-14T15:00:00Z", impact = -4, bpm = 99)

        activity(db, a, SHARED_ID, "A-run", "running", A_RUN_START, load = 100.0, route = true, hrAt = A_HR_AT, bpm = 140, lat = 52.0)
        activity(db, a, A_ONLY_ID, "A-walk", "walking", Instant.parse("2026-03-13T10:00:00Z"), load = 10.0, route = false, hrAt = null, bpm = 0, lat = 0.0)
        activity(db, b, SHARED_ID, "B-ride", "cycling", B_RIDE_START, load = 300.0, route = true, hrAt = B_HR_AT, bpm = 99, lat = 10.0)
        activity(db, b, B_ONLY_ID, "B-swim", "swimming", Instant.parse("2026-03-12T10:00:00Z"), load = 20.0, route = false, hrAt = null, bpm = 0, lat = 0.0)

        zones(db, a, 100)
        zones(db, b, 90)
        db.owner.update(
            "INSERT INTO vo2_max (user_id, calendar_date, sport, value, precise_value, raw, synced_at) VALUES (?, ?, 'GENERIC', ?, ?, '{}', now())",
            a, DAY, 50.0, 50.4,
        )
        db.owner.update(
            "INSERT INTO vo2_max (user_id, calendar_date, sport, value, precise_value, raw, synced_at) VALUES (?, ?, 'GENERIC', ?, ?, '{}', now())",
            b, DAY, 30.0, 30.2,
        )
        db.owner.update(
            "INSERT INTO vo2_max (user_id, calendar_date, sport, value, precise_value, raw, synced_at) VALUES (?, ?, 'CYCLING', ?, ?, '{}', now())",
            b, B_ONLY_DAY, 28.0, 28.1,
        )
        db.owner.update(
            "INSERT INTO fitness_age (user_id, calendar_date, fitness_age, chronological_age, achievable_fitness_age, raw, synced_at) VALUES (?, ?, ?, 40, 30.0, '{}', now())",
            a, DAY, 35.0,
        )
        db.owner.update(
            "INSERT INTO fitness_age (user_id, calendar_date, fitness_age, chronological_age, achievable_fitness_age, raw, synced_at) VALUES (?, ?, ?, 41, 31.0, '{}', now())",
            b, DAY, 55.0,
        )
        for ((user, stress) in listOf(a to 33, b to 77)) {
            db.owner.update(
                "INSERT INTO daily_progress (user_id, calendar_date, observed_at, stress_avg) VALUES (?, ?, ?, ?)",
                user, A_ONLY_DAY, ts("2026-03-15T09:00:00Z"), stress,
            )
        }
        db.owner.update(
            "INSERT INTO sync_run (user_id, trigger, status, started_at, finished_at) VALUES (?, 'SCHEDULED', 'SUCCEEDED', ?, ?)",
            a, ts("2026-03-15T07:00:00Z"), ts("2026-03-15T07:30:00Z"),
        )
        db.owner.update(
            "INSERT INTO sync_run (user_id, trigger, status, started_at, finished_at) VALUES (?, 'SCHEDULED', 'SUCCEEDED', ?, ?)",
            b, ts("2026-03-15T07:45:00Z"), ts("2026-03-15T08:00:00Z"),
        )
    }

    private fun ts(text: String) = Timestamp.from(Instant.parse(text))

    @Suppress("LongParameterList")
    private fun seedWellness(
        db: TestDatabase, user: Long, steps: Int, otherDay: LocalDate, otherSteps: Int, score: Int, sleepSeconds: Int, wake: String,
        hrv: Int, hrvDay: LocalDate, highest: Int, lowest: Int, level: Int, sampleAt: String, eventType: String, eventAt: String,
        impact: Int, bpm: Int,
    ) {
        val o = db.owner
        for ((day, n) in listOf(DAY to steps, otherDay to otherSteps)) {
            o.update(
                "INSERT INTO daily_summary (user_id, calendar_date, steps, resting_heart_rate, raw, synced_at) VALUES (?, ?, ?, 50, '{}', now())",
                user, day, n,
            )
        }
        o.update(
            "INSERT INTO sleep (user_id, calendar_date, score_overall, sleep_seconds, sleep_end, first_synced_at, raw, synced_at) VALUES (?, ?, ?, ?, ?, ?, '{}', now())",
            user, DAY, score, sleepSeconds, ts(wake), ts(wake),
        )
        o.update(
            "INSERT INTO hrv (user_id, calendar_date, last_night_avg, status, raw, synced_at) VALUES (?, ?, ?, 'BALANCED', '{}', now())",
            user, hrvDay, hrv,
        )
        o.update(
            "INSERT INTO body_battery (user_id, calendar_date, highest, lowest, raw, synced_at) VALUES (?, ?, ?, ?, '{}', now())",
            user, DAY, highest, lowest,
        )
        o.update("INSERT INTO body_battery_sample (user_id, calendar_date, ts, level) VALUES (?, ?, ?, ?)", user, DAY, ts(sampleAt), level)
        o.update(
            "INSERT INTO body_battery_event (user_id, calendar_date, event_type, start_utc, duration_s, impact) VALUES (?, ?, ?, ?, 600, ?)",
            user, DAY, eventType, ts(eventAt), impact,
        )
        val sampleMs = Instant.parse("2026-03-14T14:05:00Z").toEpochMilli()
        o.update(
            "INSERT INTO daily_heart_rate (user_id, calendar_date, raw, synced_at) VALUES (?, ?, ?::jsonb, now())",
            user, DAY, """{"heartRateValues":[[$sampleMs,$bpm]]}""",
        )
    }

    @Suppress("LongParameterList")
    private fun activity(
        db: TestDatabase, user: Long, id: Long, name: String, type: String, start: Instant, load: Double, route: Boolean,
        hrAt: Instant?, bpm: Int, lat: Double,
    ) {
        val o = db.owner
        o.update(
            """
            INSERT INTO activity (user_id, activity_id, name, type_key, start_time, start_time_local, duration_seconds, training_load,
                                  route_status, summary_raw, summary_synced_at)
            VALUES (?, ?, ?, ?, ?, ?, 3600, ?, ?, '{}', now())
            """.trimIndent(),
            user, id, name, type, Timestamp.from(start), Timestamp.valueOf(LocalDateTime.ofInstant(start, java.time.ZoneOffset.UTC)), load,
            if (route) "DONE" else "NONE",
        )
        if (hrAt != null) {
            o.update("INSERT INTO activity_heart_rate_sample (user_id, activity_id, ts, bpm) VALUES (?, ?, ?, ?)", user, id, Timestamp.from(hrAt), bpm)
        }
        if (route) {
            o.update(
                "INSERT INTO activity_route_point (user_id, activity_id, seq, ts, lat, lon) VALUES (?, ?, 0, ?, ?, ?)",
                user, id, Timestamp.from(start), lat, lat,
            )
        }
    }

    private fun zones(db: TestDatabase, user: Long, floor: Int) {
        db.owner.update(
            """
            INSERT INTO heart_rate_zones (user_id, sport, zone1_floor, zone2_floor, zone3_floor, zone4_floor, zone5_floor, raw, synced_at)
            VALUES (?, 'DEFAULT', ?, ?, ?, ?, ?, '{}', now())
            """.trimIndent(),
            user, floor, floor + 20, floor + 40, floor + 60, floor + 80,
        )
    }
}
