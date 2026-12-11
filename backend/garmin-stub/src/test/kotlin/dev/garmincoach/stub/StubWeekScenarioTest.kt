package dev.garmincoach.stub

import dev.garmincoach.garmin.contract.ContractSpec
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.EnumSource
import java.time.LocalDate
import java.time.LocalTime
import java.time.temporal.ChronoUnit

/**
 * ADR 0020 section 9: the scenarios `fitter` (F1), `watch` (F3) and `early-watch` (F4). TODAY is Thursday 2026-11-19, so
 * the judged week is Monday 11-09 to Sunday 11-15 and the current week has the 3 days 11-16 to 11-19. The verdicts
 * themselves (which need the sync and the services) are asserted by `StatusScenariosTest` in the app module.
 */
@org.junit.jupiter.api.Tag("scenario")
class StubWeekScenarioTest {
    private val effective = ContractSpec.effective()
    private val sunday = LocalDate.of(2026, 11, 15)

    private fun days(scenario: StubScenario) = StubHarness(scenario = scenario).use { it.days() }

    private fun day(days: Days, date: LocalDate): Day = checkNotNull(days.day(date)) { "no data on $date" }

    private fun mean(values: List<Int>) = values.average()

    private fun hrvOf(days: Days, from: LocalDate, to: LocalDate) = (0..ChronoUnit.DAYS.between(from, to)).mapNotNull { days.hrv(from.plusDays(it)) }

    private fun restingOf(days: Days, from: LocalDate, to: LocalDate) =
        (0..ChronoUnit.DAYS.between(from, to)).mapNotNull { days.day(from.plusDays(it))?.restingHr }

    @Test
    fun `the new scenarios have ids the settings accept`() {
        for (id in listOf("fitter", "watch", "early-watch")) {
            assertThat(StubSettings.parse(mapOf("STUB_SCENARIO" to id)).scenario.id).isEqualTo(id)
        }
    }

    @ParameterizedTest(name = "{0}")
    @EnumSource(StubScenario::class, names = ["FITTER", "WATCH", "EARLY_WATCH"])
    fun `every endpoint of the last 28 days conforms to the effective spec`(scenario: StubScenario) {
        StubHarness(scenario = scenario).use { stub ->
            val endpoints = endpointsFor(TODAY.minusDays(27), TODAY) + perDayEndpointsFor(TODAY) + perDayEndpointsFor(TODAY.minusDays(1))
            val violations = endpoints.flatMap { e ->
                val reply = stub.get(e.path)
                when {
                    reply.status == 204 && e.name == "hrv" -> emptyList()
                    reply.status != 200 -> listOf("${e.name}: HTTP ${reply.status}")
                    reply.body.isEmpty() -> emptyList()
                    else -> effective.violations(reply.text, e.specPath, e.path.substringBefore('?')).map { "${e.name}: $it" }
                }
            }
            assertThat(violations).isEmpty()
        }
    }

    @Test
    fun `fitter lifts VO2 max faster than the 1_0 bar, with resting HR 2 lower and HRV 4 higher in the last 4 weeks`() {
        val fitter = days(StubScenario.FITTER)
        val plain = days(StubScenario.DEFAULT)

        assertThat(fitter.vo2PerDay).isGreaterThan(plain.vo2PerDay)
        // the verdict compares the latest value with the newest one at least 8 weeks back
        assertThat(fitter.vo2PerDay * 56).isGreaterThanOrEqualTo(1.0)
        assertThat(plain.vo2PerDay * 56).isLessThan(1.0)

        val then = sunday.minusDays(55) to sunday.minusDays(28)
        val now = sunday.minusDays(27) to sunday
        val rhrDrop = mean(restingOf(plain, now.first, now.second)) - mean(restingOf(fitter, now.first, now.second)) -
            (mean(restingOf(plain, then.first, then.second)) - mean(restingOf(fitter, then.first, then.second)))
        val hrvGain = mean(hrvOf(fitter, now.first, now.second)) - mean(hrvOf(plain, now.first, now.second)) -
            (mean(hrvOf(fitter, then.first, then.second)) - mean(hrvOf(plain, then.first, then.second)))
        assertThat(rhrDrop).isBetween(1.9, 2.1) // each way half: -1 / +1 -> 2 bpm between the windows
        assertThat(hrvGain).isBetween(3.9, 4.1)
    }

    @Test
    fun `fitter has no extra load and a quiet day before today, like good-day`() {
        val fitter = days(StubScenario.FITTER)
        val plain = days(StubScenario.DEFAULT)

        for (back in 2L..13L) {
            val d = TODAY.minusDays(back)
            assertThat(fitter.day(d)?.activities?.map { it.id }).describedAs("$d").isEqualTo(plain.day(d)?.activities?.map { it.id })
        }
        assertThat(fitter.day(TODAY.minusDays(1))?.activities).isEmpty()
    }

    @Test
    fun `watch puts an extra noon ride on each day of the judged week and nowhere else`() {
        val watch = days(StubScenario.WATCH)
        val plain = days(StubScenario.DEFAULT)

        for (back in 0L..6L) {
            val d = sunday.minusDays(back)
            val extra = day(watch, d).activities.filter { it.id !in day(plain, d).activities.map { p -> p.id } }
            assertThat(extra).describedAs("$d").hasSize(1)
            assertThat(extra.single().kind).isEqualTo(ActivityKind.RIDE)
            assertThat(extra.single().startLocal.toLocalTime()).isEqualTo(LocalTime.NOON)
        }
        for (d in listOf(sunday.minusDays(7), sunday.plusDays(1), sunday.plusDays(2))) {
            assertThat(day(watch, d).activities.map { it.id }).describedAs("$d").isEqualTo(day(plain, d).activities.map { it.id })
        }
    }

    @Test
    fun `watch has 5 poor nights in the judged week and resting HR about 5 higher in the last 4 weeks`() {
        val watch = days(StubScenario.WATCH)
        val plain = days(StubScenario.DEFAULT)

        val poor = (0L..6L).count { back ->
            val d = sunday.minusDays(back)
            checkNotNull(watch.hrv(d)) <= 50
        }
        assertThat(poor).isEqualTo(Scenarios.watchBadDaysBack.size)
        // outside the judged week and the last 4 weeks nothing differs
        for (back in 30L..40L) {
            val d = sunday.minusDays(back)
            assertThat(watch.hrv(d)).isEqualTo(plain.hrv(d))
            assertThat(watch.day(d)?.restingHr).isEqualTo(plain.day(d)?.restingHr)
        }
        // a day after the judged week keeps the resting HR rise but is not a poor night
        val d = sunday.plusDays(2)
        assertThat(checkNotNull(watch.day(d)?.restingHr) - checkNotNull(plain.day(d)?.restingHr)).isEqualTo(Scenarios.WATCH_RESTING_HR_RISE)
        assertThat(watch.hrv(d)).isEqualTo(plain.hrv(d))
    }

    @Test
    fun `early-watch leaves the judged week as it is and adds one early basketball session per day after it`() {
        val early = days(StubScenario.EARLY_WATCH)
        val plain = days(StubScenario.DEFAULT)

        for (back in 0L..13L) {
            val d = sunday.minusDays(back)
            assertThat(day(early, d).activities.map { it.id }).describedAs("$d").isEqualTo(day(plain, d).activities.map { it.id })
        }
        for (after in 1L..4L) {
            val d = sunday.plusDays(after)
            // today's walk comes last and takes the next index (the id the plain walk had), so compare by kind and time
            val extra = day(early, d).activities.filter { it.kind == ActivityKind.BASKETBALL && it.startLocal.toLocalTime() == LocalTime.of(4, 0) }
            assertThat(extra).describedAs("$d").hasSize(1)
            assertThat(extra.single().kind).isEqualTo(ActivityKind.BASKETBALL)
            assertThat(extra.single().startLocal.toLocalTime()).isEqualTo(LocalTime.of(4, 0))
            assertThat(extra.single().minutes).isBetween(30.0, 155.0)
        }
        // nothing is planned in the future
        assertThat(early.day(TODAY.plusDays(1))).isNull()
    }

    @Test
    fun `early-watch has poor nights on the days between the judged Sunday and today, not on today or the judged week`() {
        val early = days(StubScenario.EARLY_WATCH)
        val plain = days(StubScenario.DEFAULT)

        for (after in 1L..2L) {
            val d = sunday.plusDays(after) // TODAY is Thursday 11-19, so 11-16 to 11-18 are before today
            assertThat(checkNotNull(early.hrv(d))).describedAs("hrv $d").isLessThanOrEqualTo(50)
            assertThat(checkNotNull(early.day(d)?.restingHr)).describedAs("resting HR $d").isGreaterThan(checkNotNull(plain.day(d)?.restingHr))
        }
        assertThat(early.hrv(TODAY)).isEqualTo(plain.hrv(TODAY))
        for (back in 0L..6L) {
            val d = sunday.minusDays(back)
            assertThat(early.hrv(d)).describedAs("judged week $d").isEqualTo(plain.hrv(d))
            assertThat(early.day(d)?.restingHr).describedAs("judged week $d").isEqualTo(plain.day(d)?.restingHr)
        }
    }

    @Test
    fun `the default scenario is untouched by the new rules`() {
        val plain = days(StubScenario.DEFAULT)
        // an unrelated scenario (it only changes days -1 and 0) gives the default's values on every other day
        val other = days(StubScenario.REST_PAID_OFF)
        for (back in 2L..60L) {
            val d = TODAY.minusDays(back)
            if (plain.day(d) == null) continue
            assertThat(plain.hrv(d)).describedAs("hrv $d").isEqualTo(other.hrv(d))
            assertThat(plain.day(d)?.restingHr).describedAs("resting HR $d").isEqualTo(other.day(d)?.restingHr)
            assertThat(plain.day(d)?.activities?.map { it.id }).describedAs("activities $d").isEqualTo(other.day(d)?.activities?.map { it.id })
        }
        // VO2 max keeps its original formula: 50 + (relative day + 130 days) * 0.01
        assertThat(plain.vo2PerDay).isEqualTo(Scenarios.DEFAULT_VO2_PER_DAY)
        val run = checkNotNull((2L..14L).map { TODAY.minusDays(it) }.firstOrNull { d -> plain.day(d)?.activities?.any { it.kind == ActivityKind.RUN } == true })
        val expected = Math.round((50.0 + (plain.rel(run) + Scenarios.WINDOW_DAYS) * 0.01) * 10) / 10.0
        StubHarness().use { stub ->
            val reply = stub.get(endpointsFor(run, run).single { it.name == "vo2max" }.path)
            assertThat(reply.text).containsPattern("\"vo2MaxPreciseValue\"\\s*:\\s*${Regex.escape(expected.toString())}")
        }
    }
}
