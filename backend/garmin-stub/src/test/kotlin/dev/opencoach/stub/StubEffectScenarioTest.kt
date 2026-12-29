package dev.opencoach.stub

import dev.opencoach.garmin.ApiKeySupplier
import dev.opencoach.garmin.GarminClientConfig
import dev.opencoach.garmin.GarminPersonalApiClient
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import tools.jackson.databind.json.JsonMapper
import java.net.URI
import java.time.Clock
import java.time.DayOfWeek
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * ADR 0008 section 5, scenarios S2, S3, S5 and S6 (S1 and S4 are the existing yoga week and basketball streak). Everything
 * is read through the real client (what the stub SERVES) and judged by the definitions of ADR 0008 section 1 and ADR 0007
 * section 1, which this file copies because the stub may not depend on `core`. Where a dip is asserted EXACTLY it is
 * compared with the day's own noise stream (the same one the generator uses for "that day's normal").
 */
@org.junit.jupiter.api.Tag("scenario")
class StubEffectScenarioTest {
    private enum class M(val fallback: Double, val higherIsBetter: Boolean) {
        HRV(3.0, true), RESTING_HR(2.0, false), SLEEP_SCORE(2.0, true), SLEEP_DURATION(1200.0, true), BODY_BATTERY_AT_WAKE(5.0, true)
    }

    private class Session(val id: Long, val name: String, val typeKey: String, val start: Instant, val end: Instant)

    /** The served window of one stub state, with ADR 0008 section 1 computed from it. */
    private class Model(val stub: StubHarness) {
        val today: LocalDate = stub.clock.instant().atZone(ZONE).toLocalDate()
        private val now: Instant = stub.clock.instant()
        private val client = GarminPersonalApiClient(
            GarminClientConfig(baseUrl = URI.create(stub.baseUrl), minRequestInterval = Duration.ZERO),
            ApiKeySupplier { "stub-key" },
            Clock.fixed(now, ZONE),
        )
        private val adr = Adr0004.fromServed(stub)
        private val start = today.minusDays(Scenarios.WINDOW_DAYS - 1)

        val sessions: List<Session> = generateSequence(0) { it + 100 }.map { client.searchActivities(start, today, it, 100) }
            .takeWhile { it.isNotEmpty() }.flatten().map {
                val dto = requireNotNull(it.dto)
                val from = LocalDateTime.parse(requireNotNull(dto.startTimeGMT), GMT).toInstant(ZoneOffset.UTC)
                Session(requireNotNull(dto.activityId), requireNotNull(dto.activityName), requireNotNull(dto.activityType?.typeKey), from, from.plusSeconds(requireNotNull(dto.duration).toLong()))
            }.sortedBy { it.start }.toList()

        private val sleep = generateSequence(start) { it.plusDays(28) }.takeWhile { !it.isAfter(today) }
            .flatMap { from -> client.sleepSummaries(from, minOf(from.plusDays(27), today)) }.map { it.dto }.toList()
        val sleepEnd: Map<LocalDate, Instant> = sleep.associate { LocalDate.parse(requireNotNull(it.calendarDate)) to Instant.ofEpochMilli(requireNotNull(it.sleepEndTimestampGMT)) }
        private val sleepSeconds: Map<LocalDate, Int> = sleep.mapNotNull { s -> s.sleepTimeSeconds?.let { LocalDate.parse(requireNotNull(s.calendarDate)) to it } }.toMap()

        private val dates = generateSequence(start) { it.plusDays(1) }.takeWhile { !it.isAfter(today) }.toList()
        private val series: Map<M, Map<LocalDate, Int>> = mapOf(
            M.HRV to dates.mapNotNull { d -> adr.hrvLastNight(d)?.let { d to it } }.toMap(),
            M.RESTING_HR to dates.mapNotNull { d -> adr.restingHr(d)?.let { d to it } }.toMap(),
            M.SLEEP_SCORE to dates.mapNotNull { d -> adr.sleepScore(d)?.let { d to it } }.toMap(),
            M.SLEEP_DURATION to sleepSeconds,
            M.BODY_BATTERY_AT_WAKE to dates.mapNotNull { d -> adr.bodyBatteryAtWake(d)?.let { d to it } }.toMap(),
        )

        fun value(metric: M, date: LocalDate): Int? = series.getValue(metric)[date]

        /** ADR 0008 section 1: delta vs the 7-day baseline (valid from 4 days), over the margin (28-day sample SD, valid from 14 days, else fixed). */
        fun z(metric: M, morning: LocalDate): Double? {
            val s = series.getValue(metric)
            val value = s[morning] ?: return null
            val week = (1..7).mapNotNull { s[morning.minusDays(it.toLong())] }
            if (week.size < 4) return null
            val delta = value - week.average()
            val month = (1..28).mapNotNull { s[morning.minusDays(it.toLong())] }
            val sd = if (month.size >= 14) month.average().let { mean -> sqrt(month.sumOf { (it - mean) * (it - mean) } / (month.size - 1)) } else null
            val margin = if (sd != null && sd > 0.0) sd else metric.fallback
            return delta / margin
        }

        fun localDate(instant: Instant): LocalDate = instant.atZone(ZONE).toLocalDate()

        fun wake(morning: LocalDate): Instant = sleepEnd[morning] ?: morning.atTime(12, 0).atZone(ZONE).toInstant()

        fun morning1(session: Session): LocalDate {
            val e = localDate(session.end)
            return if (sleepEnd[e]?.isAfter(session.end) == true) e else e.plusDays(1)
        }

        private fun freeUntil(session: Session, morning: LocalDate) =
            sessions.none { it.id != session.id && !it.start.isBefore(session.end) && it.start.isBefore(wake(morning)) }

        fun eligibleMorning1(session: Session) = !morning1(session).isAfter(today) && freeUntil(session, morning1(session))

        fun eligibleMorning2(session: Session) = morning1(session).plusDays(1).let { !it.isAfter(today) && freeUntil(session, it) }

        /** One metric over a group of sessions at a morning chosen per session. */
        fun effect(metric: M, group: List<Session>, morningOf: (Session) -> LocalDate): Effect {
            val zs = group.mapNotNull { z(metric, morningOf(it)) }
            if (zs.size < MIN_SESSIONS) return Effect(metric, zs.size, null)
            return Effect(metric, zs.size, zs.average())
        }

        fun effects(group: List<Session>, morningOf: (Session) -> LocalDate) = M.entries.map { effect(it, group, morningOf) }

        fun ofType(typeKey: String) = sessions.filter { it.typeKey == typeKey }

        // ADR 0008 amendment #337: the four kinds of card, each as the metrics that count. A metric without a value here does not count.

        fun typeCard(typeKey: String): List<Counted> {
            val eligible = ofType(typeKey).filter { eligibleMorning1(it) }
            return counting(effects(eligible) { morning1(it) }, eligible.map { morning1(it) }, otherMornings(typeKey))
        }

        /** Only the metrics below normal can count. */
        fun recoveryCard(typeKey: String): List<Counted> {
            val eligible = ofType(typeKey).filter { eligibleMorning2(it) }
            val second = effects(eligible) { morning1(it).plusDays(1) }.filter { it.effectSd != null }.map { it.metric }
            val dips = effects(eligible) { morning1(it) }.filter { it.metric in second && it.worse }
            return counting(dips, eligible.map { morning1(it) }, otherMornings(typeKey))
        }

        fun timeOfDayCard(typeKey: String): List<Counted> {
            val eligible = ofType(typeKey).filter { eligibleMorning1(it) }
            val early = eligible.filter { it.start.atZone(ZONE).toLocalTime() < LocalTime.NOON }
            val late = eligible.filter { it.start.atZone(ZONE).toLocalTime() >= LocalTime.of(17, 0) }
            val differences = effects(late) { morning1(it) }.zip(effects(early) { morning1(it) }) { l, e ->
                Effect(l.metric, minOf(l.sampleSize, e.sampleSize), l.effectSd?.let { a -> e.effectSd?.let { b -> a - b } })
            }
            return counting(differences, late.map { morning1(it) }, early.map { morning1(it) })
        }

        fun backToBackCard(typeKey: String): List<Counted> {
            val days = ofType(typeKey).map { localDate(it.start) }.toSet()
            val (second, single) = ofType(typeKey).filter { eligibleMorning1(it) }.partition { localDate(it.start).minusDays(1) in days }
            return counting(effects(second) { morning1(it) }, second.map { morning1(it) }, single.map { morning1(it) })
        }

        /** From the first morning after the type to today, without any morning after a session of it. */
        private fun otherMornings(typeKey: String): List<LocalDate> {
            val own = ofType(typeKey).map { morning1(it) }.toSet()
            return dates.filter { it >= own.min() && it !in own }
        }

        private fun counting(shown: List<Effect>, with: List<LocalDate>, without: List<LocalDate>): List<Counted> = shown.filter { it.clear }.mapNotNull { effect ->
            fun readings(mornings: List<LocalDate>) = mornings.distinct().mapNotNull { d -> z(effect.metric, d)?.let { d to it } }
            StubChance.verdict(readings(with), readings(without), up = requireNotNull(effect.effectSd) > 0)?.let { Counted(effect, fixedDays = it) }
        }
    }

    /** A metric that counts, and whether it may also be the weekday. */
    private class Counted(val effect: Effect, val fixedDays: Boolean) {
        override fun toString() = "${effect.metric} ${(requireNotNull(effect.effectSd) * 10).roundToInt() / 10.0}${if (fixedDays) " fixedDays" else ""}"
    }

    /** What the card names: the largest effect that counts. */
    private fun List<Counted>.headline(): Counted? = maxByOrNull { abs(requireNotNull(it.effect.effectSd)) }

    private class Effect(val metric: M, val sampleSize: Int, val effectSd: Double?) {
        val clear get() = effectSd != null && abs(effectSd) >= CLEAR_SD
        val worse get() = clear && effectSd != null && (effectSd < 0) == metric.higherIsBetter
        val better get() = clear && effectSd != null && (effectSd < 0) != metric.higherIsBetter
    }

    private fun clockAt(now: Instant) = StubHarness(clock = MutableClock(now))

    private fun weekShifts() = (0L..6L).map { NOW.plus(it, ChronoUnit.DAYS) }

    private fun local(instant: Instant) = instant.atZone(ZONE)

    // ---- S2 ----

    @Test
    fun `S2 the Sunday after a rhythm Saturday run has HRV 12 ms lower and resting HR 7 bpm higher than a quiet night, Monday is normal`() {
        StubHarness().use { stub ->
            val model = Model(stub)
            val noise = Noise(stub.seed)
            val adr = Adr0004.fromServed(stub)
            val saturdays = model.sessions.filter { it.typeKey == "running" && local(it.start).dayOfWeek == DayOfWeek.SATURDAY }
                .map { model.localDate(it.start) }
            // The Saturdays of the two scenario weeks have no run; the gap and onboarding keep theirs where they are served.
            // A Sunday in the gap week has no data at all (its Saturday run is still served).
            val dipSundays = saturdays.map { it.plusDays(1) }.filter { !it.isAfter(TODAY) && adr.hrvLastNight(it) != null }
            assertThat(dipSundays).describedAs("Sundays after a Saturday run").hasSizeGreaterThanOrEqualTo(8)
            dipSundays.forEach { sunday ->
                val hrvQuiet = 56 + (3 * noise.signed(sunday, "hrv")).roundToInt()
                assertThat(adr.hrvLastNight(sunday)).describedAs("HRV on $sunday").isEqualTo(hrvQuiet - 12)
                val rhrQuiet = 53 + noise.signed(sunday, "rhr").roundToInt()
                // No resting HR is served at the start of history (onboarding).
                adr.restingHr(sunday)?.let { assertThat(it).describedAs("resting HR on $sunday").isEqualTo(rhrQuiet + 7) }
                val monday = sunday.plusDays(1)
                // (A Monday inside the yoga week or the streak, or after a Sunday of basketball, has that scenario's values.)
                val sundayRel = ChronoUnit.DAYS.between(TODAY, sunday)
                if (!monday.isAfter(TODAY) && adr.hrvLastNight(monday) != null && Scenarios.rhythmDay(sundayRel + 1) && Scenarios.roundDay(sundayRel, DayOfWeek.SUNDAY) == null) {
                    val normal = 56 + (8 * noise.signed(monday, "hrv")).roundToInt()
                    assertThat(adr.hrvLastNight(monday)).describedAs("HRV on Monday $monday").isIn(normal, 48 + (2 * noise.signed(monday, "hrv")).roundToInt())
                }
            }
        }
    }

    @Test
    fun `S2 RECOVERY for running is OK with a clear dip the morning after and none two mornings after, for every weekday of today`() {
        weekShifts().forEach { now ->
            clockAt(now).use { stub ->
                val model = Model(stub)
                val runs = model.ofType("running").filter { model.eligibleMorning2(it) }
                val m1 = model.effects(runs) { model.morning1(it) }
                val m2 = model.effects(runs) { model.morning1(it).plusDays(1) }
                val label = "today ${model.today} (${model.today.dayOfWeek}), eligible runs ${runs.size}, M1 ${m1.map { it.sampleSize }}, M2 ${m2.map { it.sampleSize }}"
                // ADR 0008 section 1: OK when some metric has >= 5 sessions in both groups.
                assertThat(M.entries.indices.any { m1[it].sampleSize >= MIN_SESSIONS && m2[it].sampleSize >= MIN_SESSIONS }).describedAs(label).isTrue()
                assertThat(runs.size).describedAs(label).isGreaterThanOrEqualTo(MIN_SESSIONS)
                assertThat(m1.filter { it.worse }.map { it.metric }).describedAs(label).contains(M.HRV, M.RESTING_HR)
                // recoveredBy = MORNING_2 (amendment #337 point 4): of the dips proven at morning 1, none is left at morning 2.
                val proven = model.recoveryCard("running").map { it.effect.metric }
                assertThat(proven).describedAs(label).isNotEmpty()
                assertThat(m2.filter { it.worse && it.metric in proven }).describedAs(label).isEmpty()
            }
        }
    }

    // ---- S3 ----

    @Test
    fun `S3 a Tuesday 19_30 strength session of 45 minutes sits in the rhythm and the Thursday 07_00 one stays`() {
        StubHarness().use { stub ->
            val model = Model(stub)
            val strength = model.ofType("strength_training")
            val tuesdays = strength.filter { local(it.start).dayOfWeek == DayOfWeek.TUESDAY }
            val thursdays = strength.filter { local(it.start).dayOfWeek == DayOfWeek.THURSDAY }
            assertThat(tuesdays).isNotEmpty()
            assertThat(tuesdays.map { local(it.start).toLocalTime() }).containsOnly(LocalTime.of(19, 30))
            assertThat(thursdays.map { local(it.start).toLocalTime() }).containsOnly(LocalTime.of(7, 0))
            assertThat(strength.size).isEqualTo(tuesdays.size + thursdays.size)
            (tuesdays + thursdays).forEach { assertThat(Duration.between(it.start, it.end).toMinutes()).describedAs(it.name).isBetween(40L, 50L) }
        }
    }

    @Test
    fun `S3 the night after strength has a sleep score 6 below a quiet night on a Tuesday evening and 6 above it on a Thursday morning`() {
        StubHarness().use { stub ->
            val model = Model(stub)
            val noise = Noise(stub.seed)
            val adr = Adr0004.fromServed(stub)
            for ((weekday, shift) in mapOf(DayOfWeek.TUESDAY to -6, DayOfWeek.THURSDAY to 6)) {
                // (The first day of the streak follows a strength session, but its night is the streak's.)
                val mornings = model.ofType("strength_training").filter { local(it.start).dayOfWeek == weekday }
                    .map { model.localDate(it.start).plusDays(1) }
                    .filter { !it.isAfter(TODAY) && adr.sleepScore(it) != null && Scenarios.rhythmDay(ChronoUnit.DAYS.between(TODAY, it)) }
                assertThat(mornings).describedAs("mornings after a $weekday").hasSizeGreaterThanOrEqualTo(8)
                mornings.forEach { morning ->
                    val quiet = 70 + (4 * noise.signed(morning, "sleep")).roundToInt()
                    assertThat(adr.sleepScore(morning)).describedAs("sleep score on $morning").isEqualTo(quiet + shift)
                }
            }
        }
    }

    @Test
    fun `S3 TIME_OF_DAY for strength has at least 5 eligible sessions in both the morning and the evening group, for every weekday of today`() {
        weekShifts().forEach { now ->
            clockAt(now).use { stub ->
                val model = Model(stub)
                val eligible = model.ofType("strength_training").filter { model.eligibleMorning1(it) }
                val morning = eligible.filter { local(it.start).toLocalTime() < LocalTime.NOON }
                val evening = eligible.filter { local(it.start).toLocalTime() >= LocalTime.of(17, 0) }
                val m = model.effects(morning) { model.morning1(it) }
                val e = model.effects(evening) { model.morning1(it) }
                val label = "today ${model.today} (${model.today.dayOfWeek}): morning ${morning.size} ${m.map { it.sampleSize }}, evening ${evening.size} ${e.map { it.sampleSize }}"
                assertThat(M.entries.indices.any { m[it].sampleSize >= MIN_SESSIONS && e[it].sampleSize >= MIN_SESSIONS }).describedAs(label).isTrue()
                // The evening dip is the sleep score: evening is clearly worse than morning there.
                val sleepScore = M.SLEEP_SCORE.ordinal
                assertThat(requireNotNull(e[sleepScore].effectSd) - requireNotNull(m[sleepScore].effectSd)).describedAs(label).isLessThan(-CLEAR_SD)
            }
        }
    }

    // ---- S5 ----

    @Test
    fun `S5 exactly 3 Stub hike sessions of type hiking, on Fridays 10_00 local, outside every scenario week`() {
        weekShifts().forEach { now ->
            clockAt(now).use { stub ->
                val model = Model(stub)
                val hikes = model.sessions.filter { it.name == "Stub hike" }
                val label = "today ${model.today}"
                assertThat(hikes).describedAs(label).hasSize(3)
                assertThat(model.sessions.filter { it.typeKey == "hiking" }.map { it.id }).describedAs(label).isEqualTo(hikes.map { it.id })
                hikes.forEach { hike ->
                    val day = model.localDate(hike.start)
                    val rel = ChronoUnit.DAYS.between(model.today, day)
                    assertThat(local(hike.start).dayOfWeek).describedAs("$label $day").isEqualTo(DayOfWeek.FRIDAY)
                    assertThat(local(hike.start).toLocalTime()).describedAs("$label $day").isEqualTo(LocalTime.of(10, 0))
                    // Outside the basketball streak, yoga week, late ride, yesterday evening, gap, onboarding and no-Body-Battery days (and the morning after).
                    listOf(rel, rel + 1).forEach { r ->
                        assertThat(
                            Scenarios.basketballStreak(r) || Scenarios.yogaWeek(r) || Scenarios.lateNightRide(r) || Scenarios.eveningYesterday(r) ||
                                Scenarios.gap(r) || Scenarios.onboarding(r) || Scenarios.noBodyBatteryReport(r) || r == 0L,
                        ).describedAs("$label hike on $day (relative $rel) touches a scenario day at $r").isFalse()
                    }
                }
            }
        }
    }

    @Test
    fun `S5 TYPE hiking has 3 eligible sessions with a delta, below the 5 needed, and basketball RECOVERY stays below 5`() {
        StubHarness().use { stub ->
            val model = Model(stub)
            val hikes = model.ofType("hiking").filter { model.eligibleMorning1(it) }
            assertThat(hikes).describedAs("eligible hikes").hasSize(3)
            val effects = model.effects(hikes) { model.morning1(it) }
            // No metric reaches the 5 sessions the card needs: "3 of 5" and NOT_ENOUGH_DATA.
            assertThat(effects.map { it.sampleSize }.max()).isEqualTo(3)
            assertThat(effects.mapNotNull { it.effectSd }).isEmpty()

            val basketballRecovery = model.ofType("basketball").filter { model.eligibleMorning2(it) }
            assertThat(basketballRecovery.size).describedAs("basketball sessions eligible for morning 2 (the streak overlaps itself)").isLessThan(MIN_SESSIONS)
        }
    }

    // ---- S1 and S4 keep working: TYPE cards ----

    @Test
    fun `S1 TYPE yoga is clearly better and TYPE basketball clearly worse, each over at least 5 eligible sessions, and S4 basketball has back-to-back days`() {
        StubHarness().use { stub ->
            val model = Model(stub)
            fun headline(typeKey: String): Effect {
                val eligible = model.ofType(typeKey).filter { model.eligibleMorning1(it) }
                return model.effects(eligible) { model.morning1(it) }.filter { it.effectSd != null }.maxBy { abs(requireNotNull(it.effectSd)) }
            }
            assertThat(headline("yoga").better).describedAs("yoga ${headline("yoga").metric} ${headline("yoga").effectSd}").isTrue()
            assertThat(headline("basketball").worse).describedAs("basketball ${headline("basketball").metric} ${headline("basketball").effectSd}").isTrue()
            val basketballDays = model.ofType("basketball").map { model.localDate(it.start) }.toSet()
            val backToBack = basketballDays.filter { model.eligibleMorning1(model.ofType("basketball").first { s -> model.localDate(s.start) == it }) && (it.minusDays(1) in basketballDays) }
            assertThat(backToBack.size).describedAs("eligible back-to-back basketball sessions").isGreaterThanOrEqualTo(MIN_SESSIONS)
        }
    }

    // ---- S1 to S4 on the chance bar (ADR 0008 amendment #337 point 8) ----

    /**
     * The noise of the stub hangs on the date, so one week of dates proves little: five months of them. Not every date can hold: the window has about ten
     * nights of a scenario, and an unlucky noise in a few of them keeps a card under the bar.
     */
    @Test
    fun `S1 to S4 the served seed shows every kind of card CLEAR on the chance bar, on at least 95 percent of the dates`() {
        val dates = (-30L..120L).map { NOW.plus(it, ChronoUnit.DAYS) }
        val missing = mapOf("S1 better" to mutableListOf<String>(), "S1 worse" to mutableListOf(), "S2" to mutableListOf(), "S3" to mutableListOf(), "S4" to mutableListOf())
        for (now in dates) {
            StubHarness(seed = DEFAULT_SEED, clock = MutableClock(now)).use { stub ->
                val model = Model(stub)
                fun expect(card: String, counted: List<Counted>, asIntended: (Counted) -> Boolean) {
                    if (counted.headline()?.let(asIntended) != true) missing.getValue(card) += "${model.today} ${model.today.dayOfWeek} $counted"
                }
                // yoga and basketball fall on other weekdays every round; the run and the strength sessions never do
                expect("S1 better", model.typeCard("yoga")) { it.effect.better && !it.fixedDays }
                expect("S1 worse", model.typeCard("basketball")) { it.effect.worse && !it.fixedDays }
                expect("S2", model.recoveryCard("running")) { it.effect.worse && it.fixedDays }
                expect("S3", model.timeOfDayCard("strength_training")) { it.effect.worse && it.fixedDays }
                expect("S4", model.backToBackCard("basketball")) { it.effect.worse && !it.fixedDays }
            }
        }
        val report = missing.entries.joinToString("\n") { (card, misses) -> "$card misses ${misses.size} of ${dates.size}: $misses" }
        assertThat(missing.values).describedAs(report).allMatch { it.size * 20 <= dates.size }
    }

    // ---- S6 ----

    private val json = JsonMapper.builder().build()

    private fun todaysActivities(stub: StubHarness) =
        json.readTree(stub.get(endpointsFor(TODAY, TODAY).single { it.name == "activities" }.path).text).toList()

    @Test
    fun `S6 the Stub walk of today is absent before it has completed at 08_00 local and present after, 20 minutes at 07_40 local`() {
        StubHarness().use { stub ->
            fun walk(at: String) = run {
                stub.clock.set(Instant.parse(at))
                todaysActivities(stub).filter { it.path("activityName").asString() == "Stub walk" }
            }
            // 06:59:59Z is 07:59:59 local (Amsterdam, UTC+1 in November): one second before the walk ends.
            assertThat(walk("2026-11-19T06:59:59Z")).describedAs("one second before it completed").isEmpty()
            assertThat(walk("2026-11-19T06:00:00Z")).describedAs("07:00 local").isEmpty()
            val after = walk("2026-11-19T07:00:00Z")
            assertThat(after).describedAs("at 08:00 local").hasSize(1)
            val served = after.single()
            assertThat(served.path("activityType").path("typeKey").asString()).isEqualTo("walking")
            assertThat(served.path("startTimeLocal").asString()).startsWith("2026-11-19 07:40")
            assertThat(served.path("duration").asDouble()).isEqualTo(1200.0)
            assertThat(walk("2026-11-19T21:00:00Z")).describedAs("evening").hasSize(1)
            // The same activity is reachable by id only once completed.
            val id = served.path("activityId").asLong()
            assertThat(stub.get("/activity-service/activity/$id").status).isEqualTo(200)
            stub.clock.set(Instant.parse("2026-11-19T06:00:00Z"))
            assertThat(stub.get("/activity-service/activity/$id").status).isEqualTo(404)
        }
    }

    @Test
    fun `S6 the walk starts after today's wake and both its mornings are in the future, whatever weekday today is`() {
        weekShifts().forEach { now ->
            clockAt(now.plus(12, ChronoUnit.HOURS)).use { stub ->
                val model = Model(stub)
                val walks = model.sessions.filter { it.name == "Stub walk" && model.localDate(it.start) == model.today }
                val label = "today ${model.today} (${model.today.dayOfWeek})"
                assertThat(walks).describedAs(label).hasSize(1)
                val walk = walks.single()
                assertThat(local(walk.start).toLocalTime()).describedAs(label).isEqualTo(LocalTime.of(7, 40))
                assertThat(walk.start).describedAs("$label: after today's wake").isAfter(requireNotNull(model.sleepEnd[model.today]))
                val m1 = model.morning1(walk)
                assertThat(m1).describedAs("$label morning 1 is tomorrow").isEqualTo(model.today.plusDays(1))
                assertThat(m1.plusDays(1)).isAfter(model.today)
                assertThat(model.eligibleMorning1(walk)).describedAs(label).isFalse()
                // No other session overlaps the walk in time.
                assertThat(model.sessions.filter { it.id != walk.id && it.start < walk.end && it.end > walk.start }).describedAs(label).isEmpty()
            }
        }
    }

    @Test
    fun `S6 today's wake is before 07_40 local for any seed and weekday, so the walk is always after it`() {
        (1L..40L).forEach { seed ->
            (0L..6L).forEach { shift ->
                val today = TODAY.plusDays(shift)
                val day = requireNotNull(Days(seed, ZONE, today).day(today)) { "seed $seed" }
                assertThat(day.sleepEnd.atZone(ZONE).toLocalTime()).describedAs("seed $seed, $today").isBefore(LocalTime.of(7, 40))
            }
        }
    }

    // ---- determinism ----

    @Test
    fun `the scenario sessions are the same in two builds of the same seed and day`() {
        fun plan(seed: Long) = (0L..89L).map { TODAY.minusDays(it) }.map { d ->
            Days(seed, ZONE, TODAY).day(d)?.activities.orEmpty().map { Triple(it.id, it.kind, it.startLocal) }
        }
        assertThat(plan(SEED)).isEqualTo(plan(SEED))
        assertThat(plan(SEED).flatten().map { it.second }).contains(ActivityKind.HIKE, ActivityKind.WALK)
    }

    private companion object {
        const val MIN_SESSIONS = 5
        const val CLEAR_SD = 0.5

        /** What `docker compose --profile stub` serves. */
        const val DEFAULT_SEED = 20_260_101L
        val GMT: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")
    }
}
