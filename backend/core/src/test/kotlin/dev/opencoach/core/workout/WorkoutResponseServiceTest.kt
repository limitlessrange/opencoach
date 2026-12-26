package dev.opencoach.core.workout

import dev.opencoach.core.TEST_USER
import dev.opencoach.core.dashboard.DashboardService
import dev.opencoach.core.owner.*
import dev.opencoach.core.dashboard.FakeDashboardInputs
import dev.opencoach.core.dashboard.emptyDay
import dev.opencoach.core.dashboard.wakeOf
import dev.opencoach.core.model.BodyBatterySample
import dev.opencoach.core.model.HeartRateSample
import dev.opencoach.core.model.HeartRateZoneRow
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.time.Clock
import java.time.LocalDate
import java.time.ZoneOffset

class WorkoutResponseServiceTest {
    private val queries = FakeWorkoutQueries()
    private val inputs = FakeDashboardInputs()
    private val clock = Clock.fixed(at("2026-11-20T10:00:00Z"), ZoneOffset.UTC) // today = 2026-11-20
    private val service = WorkoutResponseService(queries, DashboardService(inputs), clock, ZoneOffset.UTC)

    private fun d(day: Int) = LocalDate.of(2026, 11, day)

    private fun sleep(day: Int, end: String?, score: Int? = null) {
        end?.let { queries.sleepEnds[d(day)] = at(it) }
        inputs.put(emptyDay(d(day)).copy(sleepScore = score, sleepEnd = end?.let(::at)))
    }

    private fun detail(id: Long) = checkNotNull(service.detail(id)) { "workout $id not found" }

    @Test
    fun `endTime equals the detail end for a raw fractional duration, a missing duration and an unknown id`() {
        queries.activities += workout(1, "2026-11-19T18:00:00Z", durationSeconds = 3599.4996)
        queries.activities += workout(2, "2026-11-19T20:00:00Z", durationSeconds = null)
        queries.samples[2] = listOf(HeartRateSample(at("2026-11-19T21:17:03Z"), 120), HeartRateSample(at("2026-11-19T20:00:00Z"), 100))
        queries.activities += workout(3, "2026-11-19T22:00:00Z", durationSeconds = null) // no samples: end = start

        listOf(1L, 2L, 3L).forEach { id -> assertThat(service.endTime(id)).describedAs("$id").isEqualTo(detail(id).endTime) }
        assertThat(service.endTime(2)).isEqualTo(at("2026-11-19T21:17:03Z"))
        assertThat(service.endTime(99)).isNull()
    }

    // --- morning 1 / window ---------------------------------------------------------------------------------

    @Test
    fun `an evening session responds in the next two mornings, taken from the dashboard of those dates`() {
        queries.activities += workout(1, "2026-11-18T18:00:00Z")
        sleep(18, "2026-11-18T06:30:00Z", score = 50)
        sleep(19, "2026-11-19T06:30:00Z", score = 77)
        sleep(20, "2026-11-20T06:45:00Z", score = 81)

        val r = detail(1).response

        assertThat(r.window).isEqualTo(ResponseWindow(at("2026-11-18T19:00:00Z"), at("2026-11-20T06:45:00Z")))
        assertThat(r.mornings.map { it.date }).containsExactly(d(19), d(20))
        assertThat(r.mornings.map { it.index }).containsExactly(1, 2)
        assertThat(r.mornings.map { it.sleepScore?.value }).containsExactly(77, 81)
        assertThat(r.mornings.map { it.status }).containsOnly(MorningStatus.OK)
    }

    @Test
    fun `a session ending before that date's wake has that date as morning 1`() {
        queries.activities += workout(1, "2026-11-19T04:30:00Z", durationSeconds = 3600.0) // ends 05:30 < 06:30
        sleep(19, "2026-11-19T06:30:00Z", score = 70)
        sleep(20, "2026-11-20T06:30:00Z", score = 71)

        assertThat(detail(1).response.mornings.map { it.date }).containsExactly(d(19), d(20))
    }

    @Test
    fun `a session after midnight has that date as morning 1`() {
        queries.activities += workout(1, "2026-11-19T00:10:00Z", durationSeconds = 1800.0)
        sleep(19, "2026-11-19T06:30:00Z")
        sleep(20, "2026-11-20T06:30:00Z")

        assertThat(detail(1).response.mornings.map { it.date }).containsExactly(d(19), d(20))
    }

    @Test
    fun `a morning session after the wake has the next date as morning 1`() {
        queries.activities += workout(1, "2026-11-19T07:00:00Z")
        sleep(19, "2026-11-19T06:30:00Z")
        sleep(20, "2026-11-20T06:30:00Z")

        assertThat(detail(1).response.mornings.map { it.date }).containsExactly(d(20), d(21))
    }

    @Test
    fun `without a sleep row the window ends at 12 00 local of morning 2`() {
        queries.activities += workout(1, "2026-11-18T18:00:00Z")

        val r = detail(1).response

        assertThat(r.mornings.map { it.date }).containsExactly(d(19), d(20))
        assertThat(r.window.end).isEqualTo(at("2026-11-20T12:00:00Z"))
    }

    @Test
    fun `a null duration falls back to the last HR sample as the end, and to the start without samples`() {
        queries.activities += workout(1, "2026-11-19T23:00:00Z", durationSeconds = null)
        queries.samples[1] = listOf(HeartRateSample(at("2026-11-19T23:00:00Z"), 100), HeartRateSample(at("2026-11-20T00:20:00Z"), 120))
        queries.activities += workout(2, "2026-11-19T23:00:00Z", durationSeconds = null)

        assertThat(detail(1).endTime).isEqualTo(at("2026-11-20T00:20:00Z"))
        assertThat(detail(2).endTime).isEqualTo(at("2026-11-19T23:00:00Z"))
    }

    // --- overlaps -----------------------------------------------------------------------------------------------

    @Test
    fun `overlaps split at the wake of morning 1 and the window excludes its end`() {
        queries.activities += workout(1, "2026-11-18T18:00:00Z") // ends 19:00
        sleep(19, "2026-11-19T06:30:00Z")
        sleep(20, "2026-11-20T06:45:00Z")
        queries.activities += workout(10, "2026-11-18T18:59:59Z", typeKey = "other") // before the end: not an overlap
        queries.activities += workout(11, "2026-11-18T19:00:00Z", typeKey = "other") // == end: included, morning 1
        queries.activities += workout(12, "2026-11-19T06:29:59Z", typeKey = "other") // morning 1
        queries.activities += workout(13, "2026-11-19T06:30:00Z", typeKey = "other") // == Wake(M1): morning 2
        queries.activities += workout(14, "2026-11-20T06:44:59Z", typeKey = "other") // morning 2
        queries.activities += workout(15, "2026-11-20T06:45:00Z", typeKey = "other") // == window end: excluded

        val mornings = detail(1).response.mornings

        assertThat(mornings[0].overlaps.map { it.id }).containsExactly(11, 12)
        assertThat(mornings[1].overlaps.map { it.id }).containsExactly(13, 14)
    }

    @Test
    fun `an overlap carries its type, name and start times`() {
        queries.activities += workout(1, "2026-11-18T18:00:00Z")
        queries.activities += workout(2, "2026-11-19T07:00:00Z", typeKey = "strength_training")
        sleep(19, "2026-11-19T06:30:00Z")
        sleep(20, "2026-11-20T06:30:00Z")

        val overlap = detail(1).response.mornings[1].overlaps.single()

        assertThat(overlap).isEqualTo(OverlapView(2, "strength_training", "W2", at("2026-11-19T07:00:00Z"), queries.activity(TEST_USER, 2)?.startTimeLocal))
    }

    // --- NOT_YET -------------------------------------------------------------------------------------------------

    @Test
    fun `a morning after today is NOT_YET with no values, but its overlaps are still listed`() {
        queries.activities += workout(1, "2026-11-19T18:00:00Z") // M1 = 11-20 (today), M2 = 11-21
        sleep(20, "2026-11-20T06:30:00Z", score = 60)
        queries.activities += workout(2, "2026-11-20T08:00:00Z", typeKey = "other") // after Wake(M1): morning 2

        val mornings = detail(1).response.mornings

        assertThat(mornings[0].status).isEqualTo(MorningStatus.OK)
        val notYet = mornings[1]
        assertThat(notYet.status).isEqualTo(MorningStatus.NOT_YET)
        assertThat(notYet.date).isEqualTo(d(21))
        assertThat(listOf(notYet.readiness, notYet.sleepScore, notYet.sleepDuration, notYet.hrv, notYet.hrvBand, notYet.restingHeartRate, notYet.bodyBatteryAtWake)).containsOnlyNulls()
        assertThat(notYet.overlaps.map { it.id }).containsExactly(2)
    }

    // --- before (ADR 0007 W7) ---------------------------------------------------------------------------------

    @Test
    fun `before is the day before morning 1 for an evening session and for an after-midnight session`() {
        queries.activities += workout(1, "2026-11-18T18:00:00Z") // M1 = 11-19
        queries.activities += workout(2, "2026-11-19T00:10:00Z", durationSeconds = 1800.0) // M1 = 11-19 (E)
        sleep(19, "2026-11-19T06:30:00Z")
        sleep(20, "2026-11-20T06:30:00Z")

        assertThat(detail(1).response.before.date).isEqualTo(d(18))
        assertThat(detail(2).response.before.date).isEqualTo(d(18))
    }

    @Test
    fun `before readiness is the dashboard readiness of that date`() {
        for (back in 28L downTo 0L) {
            val date = d(20).minusDays(back)
            inputs.put(
                emptyDay(date).copy(
                    sleepScore = if (date == d(18)) 95 else 70, sleepSeconds = 27000, sleepEnd = wakeOf(date),
                    hrvLastNight = 60, hrvLowUpper = 45, hrvBalancedLow = 52, hrvBalancedUpper = 71, restingHeartRate = 50,
                ),
            )
            queries.sleepEnds[date] = wakeOf(date)
        }
        queries.activities += workout(1, "2026-11-18T18:00:00Z")
        val dashboards = DashboardService(inputs)

        val before = detail(1).response.before

        assertThat(before.readiness).isEqualTo(dashboards.dashboard(d(18)).readiness)
        assertThat(before.readiness?.status).isEqualTo(dev.opencoach.core.dashboard.ReadinessStatus.OK)
        assertThat(before.readiness).isNotEqualTo(dashboards.dashboard(d(19)).readiness)
    }

    @Test
    fun `before has no readiness when its date is after today`() {
        queries.activities += workout(1, "2026-11-21T18:00:00Z") // M1 = 11-22, before = 11-21 > today
        val before = detail(1).response.before
        assertThat(before.date).isEqualTo(d(21))
        assertThat(before.readiness).isNull()
    }

    @Test
    fun `an empty or blank type filter lists everything`() {
        queries.activities += workout(1, "2026-11-18T18:00:00Z", typeKey = "running")
        queries.activities += workout(2, "2026-11-19T18:00:00Z", typeKey = "yoga")
        val all = service.list(null, null, 10).workouts.map { it.id }
        assertThat(service.list("", null, 10).workouts.map { it.id }).isEqualTo(all).hasSize(2)
        assertThat(service.list("  ", null, 10).workouts.map { it.id }).isEqualTo(all)
    }

    // --- heart rate, zones, recovery --------------------------------------------------------------------------

    @Test
    fun `zones come from the sport row of the type, else DEFAULT, else null`() {
        queries.activities += workout(1, "2026-11-18T18:00:00Z", typeKey = "running")
        queries.activities += workout(2, "2026-11-18T18:00:00Z", typeKey = "basketball")
        queries.activities += workout(3, "2026-11-18T18:00:00Z", typeKey = null)
        assertThat(detail(1).heartRate.zones).isNull()

        queries.zones["DEFAULT"] = HeartRateZoneRow("DEFAULT", listOf(98, 118, 137, 157, null))
        queries.zones["RUNNING"] = HeartRateZoneRow("RUNNING", listOf(100, 120, 140, 160, 180))

        assertThat(detail(1).heartRate.zones).isEqualTo(ZoneFloors("RUNNING", listOf(100, 120, 140, 160, 180)))
        assertThat(detail(2).heartRate.zones).isEqualTo(ZoneFloors("DEFAULT", listOf(98, 118, 137, 157, null)))
        assertThat(detail(3).heartRate.zones?.sport).isEqualTo("DEFAULT")
    }

    @Test
    fun `heart rate view has the raw sample count, the downsampled points and rounded time in zone`() {
        queries.activities += workout(1, "2026-11-18T18:00:00Z", zoneSeconds = listOf(600.4, 1500.5, null, 1200.0, 0.0))
        queries.samples[1] = (0L until 400).map { HeartRateSample(at("2026-11-18T18:00:00Z").plusSeconds(it), 100 + (it % 5).toInt()) }

        val hr = detail(1).heartRate

        assertThat(hr.sampleCount).isEqualTo(400)
        assertThat(hr.points.size).isLessThanOrEqualTo(300)
        assertThat(hr.timeInZoneSeconds).containsExactly(600, 1501, null, 1200, 0)
    }

    @Test
    fun `a workout without a series has no points and no time in zone when the column is null`() {
        queries.activities += workout(1, "2026-11-18T18:00:00Z")

        val hr = detail(1).heartRate

        assertThat(hr.points).isEmpty()
        assertThat(hr.sampleCount).isEqualTo(0)
        assertThat(hr.timeInZoneSeconds).isNull()
    }

    @Test
    fun `recovery has Garmin's value and the drops from the series`() {
        queries.activities += workout(1, "2026-11-18T18:00:00Z", durationSeconds = 600.0)
        queries.activities[0] = queries.activities[0].copy(recoveryHeartRate = 31)
        val end = at("2026-11-18T18:10:00Z")
        queries.samples[1] = listOf(HeartRateSample(end, 170), HeartRateSample(end.plusSeconds(60), 140), HeartRateSample(end.plusSeconds(121), 120))

        assertThat(detail(1).recovery).isEqualTo(Recovery(31, 30, 50))
    }

    // --- comparison -----------------------------------------------------------------------------------------------

    private fun sessions(count: Int, typeKey: String? = "basketball", avgHr: (Int) -> Double? = { 130.0 + it }) {
        for (i in 1..count) {
            queries.activities += workout(i.toLong(), "2026-10-${10 + i}T18:00:00Z", typeKey, averageHeartRate = avgHr(i))
        }
    }

    @Test
    fun `comparison keeps the current session and the nine before it, oldest first`() {
        sessions(12)

        val c = detail(12).comparison

        assertThat(c.typeKey).isEqualTo("basketball")
        assertThat(c.sessions.map { it.id }).containsExactly(3, 4, 5, 6, 7, 8, 9, 10, 11, 12)
        assertThat(c.sessions.map { it.current }).containsExactly(false, false, false, false, false, false, false, false, false, true)
    }

    @Test
    fun `comparison of an older session only looks at sessions before it, and other types are ignored`() {
        sessions(12)
        queries.activities += workout(99, "2026-10-12T20:00:00Z", typeKey = "running")

        assertThat(detail(5).comparison.sessions.map { it.id }).containsExactly(1, 2, 3, 4, 5)
    }

    @Test
    fun `of two sessions with the same start the lower id is the earlier one in the comparison (ADR 0048 R12)`() {
        queries.activities += workout(1, "2026-10-10T18:00:00Z", "basketball")
        queries.activities += workout(7, "2026-10-11T18:00:00Z", "basketball")
        queries.activities += workout(5, "2026-10-11T18:00:00Z", "basketball")

        assertThat(detail(7).comparison.sessions.map { it.id }).containsExactly(1, 5, 7)
        assertThat(detail(5).comparison.sessions.map { it.id }).containsExactly(1, 5)
    }

    @Test
    fun `typical is the mean of the other sessions, the current one excluded`() {
        sessions(4) { if (it == 4) 200.0 else 130.0 + it } // others: 131, 132, 133 -> 132.0; current 200 must not count

        val typical = checkNotNull(detail(4).comparison.typical)

        assertThat(typical.averageHeartRate).isEqualTo(132.0)
        assertThat(typical.maxHeartRate).isEqualTo(180.0)
        assertThat(typical.trainingLoad).isEqualTo(100.0)
        assertThat(typical.durationSeconds).isEqualTo(3600.0)
    }

    @Test
    fun `a typical field is null with fewer than 3 other values, and others are not affected`() {
        sessions(4) { if (it == 1) null else 130.0 } // others have 2 avg-HR values

        val typical = checkNotNull(detail(4).comparison.typical)

        assertThat(typical.averageHeartRate).isNull()
        assertThat(typical.maxHeartRate).isEqualTo(180.0)
    }

    @Test
    fun `typical rounds half up to one decimal`() {
        sessions(4) { listOf(0.0, 100.0, 100.0, 100.5, 0.0)[it] } // others 100, 100, 100.5 -> 100.1666 -> 100.2

        assertThat(detail(4).comparison.typical?.averageHeartRate).isEqualTo(100.2)
    }

    @Test
    fun `a session without a type is compared with nothing`() {
        sessions(5, typeKey = null)

        val c = detail(5).comparison

        assertThat(c.typeKey).isNull()
        assertThat(c.sessions.map { it.id }).containsExactly(5)
        assertThat(c.typical).isNull()
    }

    @Test
    fun `each compared session has its own next morning readiness, NOT_YET after today`() {
        queries.activities += workout(1, "2026-11-10T18:00:00Z")
        queries.activities += workout(2, "2026-11-19T18:00:00Z") // M1 = 11-20 = today
        queries.activities += workout(3, "2026-11-20T09:00:00Z") // M1 = 11-21: NOT_YET
        for (day in 10..20) inputs.put(emptyDay(d(day)).copy(sleepScore = 80, sleepSeconds = 28000))

        val next = detail(3).comparison.sessions.associate { it.id to it.nextMorning }

        assertThat(next.getValue(1)).extracting("date", "status").containsExactly(d(11), MorningStatus.OK)
        assertThat(next.getValue(2)).extracting("date", "status").containsExactly(d(20), MorningStatus.OK)
        assertThat(next.getValue(3)).isEqualTo(NextMorning(d(21), MorningStatus.NOT_YET, null, null))
    }

    @Test
    fun `ten compared sessions read the dashboard inputs once, and each morning equals the dashboard of its date`() {
        for (i in 1..10) queries.activities += workout(i.toLong(), "2026-11-${"%02d".format(8 + i)}T18:00:00Z")
        for (day in 1..20) {
            sleep(day, "2026-11-${"%02d".format(day)}T06:30:00Z", score = 50 + day)
            inputs.samples += BodyBatterySample(at("2026-11-${"%02d".format(day)}T06:30:00Z"), 40 + day)
        }

        val sessions = detail(10).comparison.sessions

        assertThat(inputs.sampleQueries).hasSize(1)
        assertThat(sessions).hasSize(10)
        for (session in sessions) {
            val readiness = DashboardService(inputs).dashboard(session.nextMorning.date).readiness
            assertThat(session.nextMorning).isEqualTo(NextMorning(session.nextMorning.date, MorningStatus.OK, readiness.score, readiness.band))
        }
    }

    @Test
    fun `a compared session with a null duration uses its last HR sample for its morning`() {
        queries.activities += workout(1, "2026-11-10T23:00:00Z", durationSeconds = null)
        queries.samples[1] = listOf(HeartRateSample(at("2026-11-11T00:30:00Z"), 100)) // ends after midnight
        queries.sleepEnds[d(11)] = at("2026-11-11T06:30:00Z")
        queries.activities += workout(2, "2026-11-15T18:00:00Z")

        assertThat(detail(2).comparison.sessions.first().nextMorning.date).isEqualTo(d(11))
    }

    // --- list / summary / not found -----------------------------------------------------------------------------

    @Test
    fun `an unknown id is null`() {
        assertThat(service.detail(404)).isNull()
    }

    @Test
    fun `summary rounds bpm and seconds half up and Garmin's decimals to one place`() {
        queries.activities += workout(1, "2026-11-18T18:00:00Z", durationSeconds = 5400.5, averageHeartRate = 141.5, trainingLoad = 168.25)

        val w = detail(1).workout

        assertThat(w.durationSeconds).isEqualTo(5401)
        assertThat(w.averageHeartRate).isEqualTo(142)
        assertThat(w.trainingLoad).isEqualTo(168.3)
        assertThat(w.distanceMeters).isNull()
    }

    @Test
    fun `the list is newest first, pages by the start of the last item and counts all types`() {
        sessions(5)
        queries.activities += workout(50, "2026-10-01T10:00:00Z", typeKey = "running")

        val first = service.list(null, null, 3)
        assertThat(first.workouts.map { it.id }).containsExactly(5, 4, 3)
        assertThat(first.nextBefore).isEqualTo(WorkoutCursor(at("2026-10-13T18:00:00Z"), 3))
        assertThat(first.types).containsExactly(TypeCount("basketball", 5), TypeCount("running", 1))

        val second = service.list(null, first.nextBefore, 3)
        assertThat(second.workouts.map { it.id }).containsExactly(2, 1, 50).describedAs("ids 2, 1 and the older running one")
        assertThat(second.nextBefore).isNull()
    }

    @Test
    fun `rows sharing a start time across a page boundary are neither skipped nor duplicated`() {
        queries.activities += workout(1, "2026-11-10T10:00:00Z")
        queries.activities += workout(2, "2026-11-18T10:00:00Z")
        queries.activities += workout(3, "2026-11-18T10:00:00Z")
        queries.activities += workout(4, "2026-11-18T10:00:00Z")

        val first = service.list(null, null, 2)
        assertThat(first.workouts.map { it.id }).containsExactly(4, 3)
        assertThat(first.nextBefore).isEqualTo(WorkoutCursor(at("2026-11-18T10:00:00Z"), 3))
        val second = service.list(null, first.nextBefore, 2)
        assertThat(second.workouts.map { it.id }).containsExactly(2, 1)
        assertThat(second.nextBefore).isNull()
    }

    @Test
    fun `a bare instant cursor is exclusive of that start time`() {
        queries.activities += workout(1, "2026-11-18T10:00:00Z")
        queries.activities += workout(2, "2026-11-18T10:00:00Z")
        queries.activities += workout(3, "2026-11-17T10:00:00Z")

        assertThat(service.list(null, WorkoutCursor(at("2026-11-18T10:00:00Z"), null), 10).workouts.map { it.id })
            .containsExactly(3)
    }

    @Test
    fun `types list only non-null type keys while null-type workouts stay in the list`() {
        queries.activities += workout(1, "2026-11-18T10:00:00Z", typeKey = null)
        queries.activities += workout(2, "2026-11-17T10:00:00Z", typeKey = "running")

        val page = service.list(null, null, 10)
        assertThat(page.workouts.map { it.id }).containsExactly(1, 2)
        assertThat(page.types).containsExactly(TypeCount("running", 1))
    }

    @Test
    fun `the cursor round trips through its text form and malformed text is rejected`() {
        val cursor = WorkoutCursor(at("2026-11-18T10:00:00Z"), 42)
        assertThat(WorkoutCursor.parse(cursor.encode())).isEqualTo(cursor)
        assertThat(WorkoutCursor.parse("2026-11-18T10:00:00Z")).isEqualTo(WorkoutCursor(at("2026-11-18T10:00:00Z"), null))
        listOf("", "x", "2026-11-18T10:00:00Z_", "2026-11-18T10:00:00Z_x", "2026-11-18T10:00:00Z_1_2", "_1").forEach {
            assertThat(WorkoutCursor.parse(it)).describedAs(it).isNull()
        }
    }

    @Test
    fun `a cursor with an instant outside years 1 to 9999 is rejected`() {
        listOf(
            "+10000-01-01T00:00:00Z", "+10000-01-01T00:00:00Z_5", "-0001-12-31T23:59:59Z", "-0001-12-31T23:59:59Z_5",
            "+999999999-01-01T00:00:00Z_1", "+1000000000-12-31T23:59:59.999999999Z_1", "-1000000000-01-01T00:00:00Z",
        ).forEach { assertThat(WorkoutCursor.parse(it)).describedAs(it).isNull() }
        assertThat(WorkoutCursor.parse("0001-01-01T00:00:00Z_1")).isEqualTo(WorkoutCursor(at("0001-01-01T00:00:00Z"), 1))
        assertThat(WorkoutCursor.parse("9999-12-31T23:59:59Z_1")).isEqualTo(WorkoutCursor(at("9999-12-31T23:59:59Z"), 1))
    }

    @Test
    fun `a bare instant cursor encodes without throwing and parses back`() {
        val bare = WorkoutCursor(at("2026-11-18T10:00:00.123456Z"), null)
        assertThat(bare.encode()).isEqualTo("2026-11-18T10:00:00.123456Z")
        assertThat(WorkoutCursor.parse(bare.encode())).isEqualTo(bare)
    }

    @Test
    fun `the list filters by exact type and an unknown type is empty`() {
        sessions(2)

        assertThat(service.list("basketball", null, 30).workouts).hasSize(2)
        assertThat(service.list("curling", null, 30).workouts).isEmpty()
    }

    @Test
    fun `workouts of a local date are oldest first`() {
        queries.activities += workout(2, "2026-11-18T19:00:00Z")
        queries.activities += workout(1, "2026-11-18T07:00:00Z")
        queries.activities += workout(3, "2026-11-19T07:00:00Z")

        assertThat(service.onLocalDate(d(18)).map { it.id }).containsExactly(1, 2)
    }

    // --- route (ADR 0009 section 6) ---------------------------------------------------------------------------

    private fun routePoints() = listOf(
        dev.opencoach.core.model.RoutePoint(at("2026-11-18T18:00:10Z"), 0.0, 0.0, 130, 2.5),
        dev.opencoach.core.model.RoutePoint(at("2026-11-18T18:00:20Z"), 0.01, 0.01, 170, null),
    )

    @Test
    fun `detail carries the projected route with zones from the type's zone row, else DEFAULT`() {
        queries.activities += workout(1, "2026-11-18T18:00:00Z", typeKey = "running", hasRoute = true)
        queries.routes[1] = routePoints()
        queries.zones["DEFAULT"] = HeartRateZoneRow("DEFAULT", listOf(100, 120, 140, 160, 180))
        queries.zones["RUNNING"] = HeartRateZoneRow("RUNNING", listOf(100, 110, 120, 130, 140))

        val route = checkNotNull(detail(1).route)

        assertThat(route.pointCount).isEqualTo(2)
        assertThat(route.points.map { it.t }).containsExactly(10, 20)
        assertThat(route.points.map { it.zone }).containsExactly(4, 5)
        queries.zones.remove("RUNNING")
        assertThat(checkNotNull(detail(1).route).points.map { it.zone }).containsExactly(2, 4)
    }

    @Test
    fun `no route unless the activity has a stored route, and the summaries say hasRoute`() {
        queries.activities += workout(1, "2026-11-18T18:00:00Z", hasRoute = false)
        queries.activities += workout(2, "2026-11-19T18:00:00Z", hasRoute = true)
        queries.routes[1] = routePoints()
        queries.routes[2] = routePoints()

        assertThat(detail(1).route).isNull()
        assertThat(detail(1).workout.hasRoute).isFalse()
        assertThat(detail(2).workout.hasRoute).isTrue()
        assertThat(service.list(null, null, 10).workouts.associate { it.id to it.hasRoute }).isEqualTo(mapOf(1L to false, 2L to true))
        assertThat(detail(2).route).isNotNull()
            }
}
