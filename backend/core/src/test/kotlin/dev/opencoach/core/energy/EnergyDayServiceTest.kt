package dev.opencoach.core.energy

import dev.opencoach.core.TEST_USER
import dev.opencoach.core.dashboard.DashboardService
import dev.opencoach.core.dashboard.FakeDashboardInputs
import dev.opencoach.core.dashboard.emptyDay
import dev.opencoach.core.garmin.GarminMode
import dev.opencoach.core.model.BodyBatterySample
import dev.opencoach.core.model.UserId
import dev.opencoach.core.onboarding.FakeEnergySettingsRepository
import dev.opencoach.core.onboarding.FakeGarminModes
import dev.opencoach.core.energy.port.EnergyQueries
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.UUID

/** Reads of the Energie tables for the day view, in memory, per user. Every call is recorded (what "reads nothing else" is measured on). */
internal class FakeEnergyQueries : EnergyQueries {
    val calls = mutableListOf<String>()
    val report = mutableMapOf<UserId, MutableList<CurvePoint>>()
    val own = mutableMapOf<UserId, MutableList<CurvePoint>>()
    val momentRows = mutableMapOf<UserId, MutableList<EnergyMoment>>()
    val categories = mutableMapOf<UserId, MutableList<OwnCategory>>()
    val events = mutableMapOf<UserId, MutableMap<LocalDate, MutableList<GarminEnergyEvent>>>()
    val checks = mutableMapOf<Pair<UserId, LocalDate>, FatigueCheck>()

    override fun reportPoints(userId: UserId, from: Instant, to: Instant): List<CurvePoint> {
        calls += "report"
        return report[userId].orEmpty().filter { !it.at.isBefore(from) && it.at.isBefore(to) }.sortedBy { it.at }
    }

    override fun ownSamples(userId: UserId, from: LocalDate, to: LocalDate): List<CurvePoint> {
        calls += "own"
        return own[userId].orEmpty().filter { LocalDate.ofInstant(it.at, ZoneOffset.UTC) in from..to }.sortedBy { it.at }
    }

    override fun moments(userId: UserId, date: LocalDate): List<EnergyMoment> {
        calls += "moments"
        return momentRows[userId].orEmpty().filter { it.localDate == date }.sortedBy { it.at }
    }

    override fun ownCategoriesUsedOn(userId: UserId, date: LocalDate): List<OwnCategory> {
        calls += "categories"
        val used = momentRows[userId].orEmpty().filter { it.localDate == date }.mapNotNull { it.ownCategory }.toSet()
        return categories[userId].orEmpty().filter { it.id in used }
    }

    override fun garminEvents(userId: UserId, date: LocalDate): List<GarminEnergyEvent> {
        calls += "events"
        return events[userId]?.get(date).orEmpty()
    }

    override fun check(userId: UserId, date: LocalDate): FatigueCheck? {
        calls += "check"
        return checks[userId to date]
    }

    override fun momentsBetween(userId: UserId, from: LocalDate, to: LocalDate): List<EnergyMoment> {
        calls += "momentsBetween"
        return momentRows[userId].orEmpty().filter { it.localDate in from..to }.sortedBy { it.at }
    }

    override fun allOwnCategories(userId: UserId): List<OwnCategory> {
        calls += "allOwnCategories"
        return categories[userId].orEmpty()
    }

    override fun checksBetween(userId: UserId, from: LocalDate, to: LocalDate): List<FatigueCheck> {
        calls += "checksBetween"
        return checks.filterKeys { it.first == userId && it.second in from..to }.values.sortedBy { it.date }
    }

    val batteryRows = mutableMapOf<Pair<UserId, LocalDate>, StoredBatteryDay>()

    override fun batteryDay(userId: UserId, date: LocalDate): StoredBatteryDay? {
        calls += "batteryDay"
        return batteryRows[userId to date]
    }

    override fun batteryDaysBetween(userId: UserId, from: LocalDate, to: LocalDate): Map<LocalDate, StoredBatteryDay> {
        calls += "batteryDaysBetween"
        return batteryRows.filterKeys { it.first == userId && it.second in from..to }.mapKeys { it.key.second }
    }

    override fun firstLoggingDay(userId: UserId): LocalDate? {
        calls += "firstLoggingDay"
        return (
            momentRows[userId].orEmpty().map { it.localDate } + checks.filterKeys { it.first == userId }.keys.map { it.second } +
                batteryRows.filterKeys { it.first == userId }.keys.map { it.second }
            ).minOrNull()
    }
}

/** ADR 0034 section 6 (batch E5): the day view assembled from the stored data. The clock stands on 2026-12-07 13:55Z, the zone is UTC. */
class EnergyDayServiceTest {
    private val now = Instant.parse("2026-12-07T13:55:00Z")
    private val today = LocalDate.parse("2026-12-07")
    private val u = TEST_USER
    private val other = UserId(TEST_USER.value + 1)

    private val settings = FakeEnergySettingsRepository()
    private val modes = FakeGarminModes(GarminMode.CONNECTED)
    private val queries = FakeEnergyQueries()
    private val inputs = FakeDashboardInputs()
    private val service = EnergyDayService(settings, modes, queries, DashboardService(inputs), inputs, questionFinder(settings, queries, inputs),Clock.fixed(now, ZoneOffset.UTC), ZoneOffset.UTC)

    init {
        consent(u)
    }

    private fun consent(user: UserId, medication: Boolean? = null, threshold: Int = 25, version: String = EnergyConsent.CURRENT_VERSION) {
        settings.rows[user] = StoredEnergySettings(version, now, medication, threshold, now)
    }

    private fun at(date: LocalDate, hhmm: String): Instant = Instant.parse("${date}T$hhmm:00Z")

    private fun p(date: LocalDate, hhmm: String, level: Int) = CurvePoint(at(date, hhmm), level)

    private fun report(vararg points: CurvePoint, user: UserId = u) {
        queries.report.getOrPut(user) { mutableListOf() }.addAll(points)
    }

    private fun own(vararg points: CurvePoint, user: UserId = u) {
        queries.own.getOrPut(user) { mutableListOf() }.addAll(points)
    }

    private fun full(date: LocalDate? = null): EnergyDay.Full = service.day(u, date) as EnergyDay.Full

    /** Previous days each with one own sample at 13:30 and the given levels, newest first. */
    private fun usualDays(vararg levels: Int) {
        levels.forEachIndexed { i, level -> own(p(today.minusDays(i + 1L), "13:30", level)) }
    }

    // ------------------------------------------------------------------------------------------------ states

    @Test
    fun `missing consent reads nothing else`() {
        settings.rows.clear()

        val day = service.day(u, null)

        assertThat(day).isEqualTo(EnergyDay.ConsentMissing(today, EnergyConsent.CURRENT_VERSION))
        assertThat(queries.calls).describedAs("no Energie read").isEmpty()
        assertThat(inputs.sampleQueries).describedAs("no dashboard read").isEmpty()
    }

    @Test
    fun `an outdated consent version is missing too and reads nothing else`() {
        consent(u, version = "energie-0")

        assertThat(service.day(u, null)).isInstanceOf(EnergyDay.ConsentMissing::class.java)
        assertThat(queries.calls).isEmpty()
    }

    @Test
    fun `no Garmin gives NO_GARMIN with logs and check but no curve, now or rows`() {
        modes.modes[u] = GarminMode.NONE
        report(p(today, "06:00", 90), p(today, "06:15", 88), p(today, "06:30", 86))
        val moment = EnergyMoment(UUID.randomUUID(), FixedCategory.VISIT, null, at(today, "10:00"), today, 90)
        queries.momentRows[u] = mutableListOf(moment)
        val check = FatigueCheck(today, 4, true, at(today, "12:00"))
        queries.checks[u to today] = check
        consent(u, medication = true, threshold = 30)
        queries.calls.clear()

        val day = full()

        assertThat(day.state).isEqualTo(EnergyDayState.NO_GARMIN)
        assertThat(day.moments).containsExactly(moment)
        assertThat(day.check).isEqualTo(check)
        assertThat(day.threshold).isEqualTo(30)
        assertThat(day.heartRateMedication).isTrue()
        assertThat(day.now).isNull()
        assertThat(day.lowest).isNull()
        assertThat(day.wake).isNull()
        assertThat(day.curve).isEmpty()
        assertThat(day.curveSource).isNull()
        assertThat(day.rows).isEqualTo(DayRows.EMPTY)
        assertThat(day.garminEvents).isEmpty()
        assertThat(queries.calls).describedAs("no curve, event or history read without Garmin").doesNotContain("report", "own", "events")
        assertThat(inputs.sampleQueries).isEmpty()
    }

    @Test
    fun `a PENDING Garmin is NO_GARMIN as well`() {
        modes.modes[u] = GarminMode.PENDING

        assertThat(full().state).isEqualTo(EnergyDayState.NO_GARMIN)
    }

    @Test
    fun `no point on the day is NO_DATA_YET`() {
        val day = full()

        assertThat(day.state).isEqualTo(EnergyDayState.NO_DATA_YET)
        assertThat(day.now).isNull()
        assertThat(day.curve).isEmpty()
        assertThat(day.curveSource).isNull()
        assertThat(day.lowest).isNull()
    }

    @Test
    fun `OK has the curve, now with its age, the lowest point and Garmin's events`() {
        report(p(today, "06:00", 90), p(today, "07:00", 80), p(today, "08:00", 60), p(today, "09:00", 25), p(today, "10:00", 40), p(today, "13:40", 55))
        val nap = GarminEnergyEvent(GarminEventType.NAP, at(today, "12:00"), 2400, 8)
        queries.events[u] = mutableMapOf(today to mutableListOf(nap))

        val day = full()

        assertThat(day.state).isEqualTo(EnergyDayState.OK)
        assertThat(day.curveSource).isEqualTo(CurveSource.GARMIN)
        assertThat(day.now).isEqualTo(NowReading(55, at(today, "13:40"), 15, false))
        assertThat(day.lowest).isEqualTo(p(today, "09:00", 25))
        assertThat(day.garminEvents).containsExactly(nap)
    }

    @Test
    fun `a value older than 60 minutes is stale`() {
        report(p(today, "10:00", 70), p(today, "11:00", 66), p(today, "12:54", 61))
        assertThat(full().now).isEqualTo(NowReading(61, at(today, "12:54"), 61, true))

        queries.report[u]?.clear()
        report(p(today, "10:00", 70), p(today, "11:00", 66), p(today, "12:55", 61))
        assertThat(full().now).describedAs("exactly 60 minutes is not stale").isEqualTo(NowReading(61, at(today, "12:55"), 60, false))
    }

    @Test
    fun `60 minutes and 59 seconds is stale and shows 60 minutes`() {
        val point = CurvePoint(Instant.parse("2026-12-07T12:54:01Z"), 61)
        own(point)

        assertThat(full().now).isEqualTo(NowReading(61, point.at, 60, true))
    }

    @Test
    fun `lowest is a point of the drawn series, the last of its quarter hour`() {
        own(p(today, "09:01", 20), p(today, "09:12", 40), p(today, "10:00", 50))

        val day = full()

        assertThat(day.lowest).describedAs("the 09:01 low is folded away by the 09:12 point of the same slot").isEqualTo(p(today, "09:12", 40))
        assertThat(day.curve).contains(day.lowest)
    }

    @Test
    fun `the low of the evening before, just after midnight, is not the lowest of the day`() {
        val yesterday = today.minusDays(1)
        report(p(yesterday, "00:15", 12), p(yesterday, "07:00", 70), p(yesterday, "17:30", 31), p(yesterday, "22:00", 35))
        own(p(today, "00:15", 14), p(today, "09:00", 66), p(today, "13:30", 48))

        assertThat(full(yesterday).lowest).isEqualTo(p(yesterday, "17:30", 31))
        val day = full()
        assertThat(day.lowest).isEqualTo(p(today, "13:30", 48))
        assertThat(day.curve.first()).describedAs("the line itself still starts at midnight").isEqualTo(p(today, "00:15", 14))
    }

    @Test
    fun `the lowest counts from 08 00 in the sync zone, that minute included, and is empty before it`() {
        // 7 December in Amsterdam is one hour ahead of UTC: 06:59Z is 07:59 there, 07:00Z is 08:00.
        own(p(today, "05:00", 20), p(today, "06:59", 10), p(today, "07:00", 30), p(today, "09:00", 45), p(today, "11:00", 30))
        fun dayAt(time: String) = EnergyDayService(
            settings, modes, queries, DashboardService(inputs), inputs, questionFinder(settings, queries, inputs),
            Clock.fixed(at(today, time), ZoneOffset.UTC), java.time.ZoneId.of("Europe/Amsterdam"),
        ).day(u, null) as EnergyDay.Full

        val early = dayAt("06:59")
        assertThat(early.state).isEqualTo(EnergyDayState.OK)
        assertThat(early.now?.level).describedAs("the reading itself is there").isEqualTo(10)
        assertThat(early.lowest).describedAs("before 08:00 the day has no lowest yet").isNull()
        assertThat(dayAt("07:00").lowest).isEqualTo(p(today, "07:00", 30))
        assertThat(dayAt("13:55").lowest).describedAs("of two equal ones the earliest").isEqualTo(p(today, "07:00", 30))
    }

    @Test
    fun `a past date has no now and no comparison, and its line runs to the end of that day`() {
        val yesterday = today.minusDays(1)
        report(p(yesterday, "06:00", 90), p(yesterday, "20:00", 30), p(yesterday, "23:30", 22))
        own(p(today, "13:00", 44))
        queries.checks[u to yesterday] = FatigueCheck(yesterday, 2, null, at(yesterday, "20:00"))

        val day = full(yesterday)

        assertThat(day.date).isEqualTo(yesterday)
        assertThat(day.state).isEqualTo(EnergyDayState.OK)
        assertThat(day.now).isNull()
        assertThat(day.usual).isEqualTo(UsualBand(null, null, 0, false, null))
        assertThat(day.lowest).isEqualTo(p(yesterday, "23:30", 22))
        assertThat(day.curve.map { it.level }).containsExactly(90, 30, 22)
        assertThat(day.check?.level).isEqualTo(2)
    }

    @Test
    fun `dates before the last 28 days or after today are refused`() {
        assertThat(service.day(u, today.minusDays(27))).isInstanceOf(EnergyDay.Full::class.java)
        assertThatThrownBy { service.day(u, today.minusDays(28)) }.isInstanceOf(EnergyDayDateException::class.java)
        assertThatThrownBy { service.day(u, today.plusDays(1)) }.isInstanceOf(EnergyDayDateException::class.java)
    }

    @Test
    fun `the date is judged in the sync zone`() {
        // 2026-12-07 23:30Z is 8 December 00:30 in Amsterdam: the 8th is today there, the 9th is not.
        val late = Clock.fixed(Instant.parse("2026-12-07T23:30:00Z"), ZoneOffset.UTC)
        val amsterdam = EnergyDayService(settings, modes, queries, DashboardService(inputs), inputs, questionFinder(settings, queries, inputs),late, java.time.ZoneId.of("Europe/Amsterdam"))

        assertThat((amsterdam.day(u, null)).date).isEqualTo(LocalDate.parse("2026-12-08"))
        assertThatThrownBy { amsterdam.day(u, LocalDate.parse("2026-12-09")) }.isInstanceOf(EnergyDayDateException::class.java)
    }

    // ------------------------------------------------------------------------------------------------ usual

    @Test
    fun `usual at this time needs seven days and uses the 25th and 75th percentile`() {
        own(p(today, "13:40", 40))
        usualDays(10, 20, 30, 40, 50, 60)
        val six = full().usual
        assertThat(six).describedAs("six days is not enough").isEqualTo(UsualBand(null, null, 6, false, null))

        own(p(today.minusDays(7), "13:30", 70))
        // Levels 10..70: nearest rank of 7 values: P25 = rank 2 = 20, P75 = rank 6 = 60.
        assertThat(full().usual).isEqualTo(UsualBand(20, 60, 7, true, EnergyComparison.WITHIN))
    }

    @Test
    fun `usual at this time compares now below, within and above`() {
        usualDays(10, 20, 30, 40, 50, 60, 70)
        own(p(today, "13:40", 15))
        assertThat(full().usual.comparison).isEqualTo(EnergyComparison.BELOW)

        queries.own[u]?.removeIf { it.at == at(today, "13:40") }
        own(p(today, "13:40", 20))
        assertThat(full().usual.comparison).describedAs("on the 25th percentile is within").isEqualTo(EnergyComparison.WITHIN)

        queries.own[u]?.removeIf { it.at == at(today, "13:40") }
        own(p(today, "13:40", 61))
        assertThat(full().usual.comparison).isEqualTo(EnergyComparison.ABOVE)
    }

    @Test
    fun `a day only counts when it has a point at most 60 minutes before the same time and not after it`() {
        own(p(today, "13:40", 40))
        // Within the hour before 13:40 (12:40 is exactly 60 minutes before): counts. 12:39: too old. 13:41: after the reference time.
        own(p(today.minusDays(1), "12:40", 10), p(today.minusDays(2), "12:39", 20), p(today.minusDays(3), "13:41", 30))
        own(p(today.minusDays(4), "13:40", 40), p(today.minusDays(5), "13:00", 50), p(today.minusDays(6), "13:39", 60), p(today.minusDays(7), "13:10", 70))

        assertThat(full().usual.days).isEqualTo(5)

        own(p(today.minusDays(8), "13:20", 80), p(today.minusDays(9), "13:20", 90))
        assertThat(full().usual).describedAs("seven counting days make the band valid").extracting({ it.valid }, { it.days }).containsExactly(true, 7)
    }

    // ------------------------------------------------------------------------------------------------ rows, wake, medication

    private fun history(restingHr: (LocalDate) -> Int, wakeLevel: (LocalDate) -> Int) {
        for (back in 0L..28L) {
            val date = today.minusDays(back)
            inputs.put(emptyDay(date).copy(restingHeartRate = restingHr(date), sleepEnd = at(date, "06:30"), sleepSeconds = 25_200, hrvLastNight = 40, stressAvg = 30))
            inputs.samples += BodyBatterySample(at(date, "06:30"), wakeLevel(date))
        }
    }

    @Test
    fun `the night and day rows and wake are compared with the person's own normal`() {
        history(restingHr = { if (it == today) 60 else 55 }, wakeLevel = { if (it == today) 55 else 70 })
        report(p(today, "06:30", 55), p(today, "07:00", 54), p(today, "07:30", 53))

        val day = full()

        // The baselines are constant, so the margins are the fixed ones (ADR 0008 section 1): resting HR 2 bpm, wake 5.
        assertThat(day.rows.restingHr).isEqualTo(60)
        assertThat(day.rows.restingHrCmp).isEqualTo(EnergyComparison.ABOVE)
        assertThat(day.rows.sleepMinutes).isEqualTo(420)
        assertThat(day.rows.sleep).isEqualTo(EnergyComparison.WITHIN)
        assertThat(day.rows.hrv).isEqualTo(40)
        assertThat(day.rows.hrvCmp).isEqualTo(EnergyComparison.WITHIN)
        assertThat(day.rows.stressAvg).isEqualTo(30)
        assertThat(day.rows.stress).isEqualTo(EnergyComparison.WITHIN)
        assertThat(day.wake).isEqualTo(WakeReading(55, 70.0, 28, EnergyComparison.BELOW))
    }

    @Test
    fun `the wake comparison is empty and the mean absent until the 28-day baseline has 14 days`() {
        for (back in 0L..10L) {
            val date = today.minusDays(back)
            inputs.put(emptyDay(date).copy(sleepEnd = at(date, "06:30")))
            inputs.samples += BodyBatterySample(at(date, "06:30"), 60)
        }

        assertThat(full().wake).isEqualTo(WakeReading(60, null, 10, null))
    }

    @Test
    fun `medication yes greys resting HR and HRV and keeps their values`() {
        history(restingHr = { 58 }, wakeLevel = { 70 })
        consent(u, medication = true)

        val day = full()

        assertThat(day.greyed).containsExactly(GreyedRow.RESTING_HR, GreyedRow.HRV)
        assertThat(day.heartRateMedication).isTrue()
        assertThat(day.rows.restingHr).isEqualTo(58)
        assertThat(day.rows.hrv).isEqualTo(40)
    }

    @Test
    fun `medication no or not answered greys nothing`() {
        consent(u, medication = false)
        assertThat(full().greyed).isEmpty()
        assertThat(full().heartRateMedication).isFalse()

        consent(u, medication = null)
        assertThat(full().greyed).isEmpty()
        assertThat(full().heartRateMedication).isNull()
    }

    // ------------------------------------------------------------------------------------------------ one user only

    @Test
    fun `the day shows only the person's own moments, categories, check and points`() {
        consent(other, threshold = 50)
        val mine = EnergyMoment(UUID.randomUUID(), FixedCategory.NAP, null, at(today, "09:00"), today, null)
        val theirs = EnergyMoment(UUID.randomUUID(), null, 7, at(today, "09:30"), today, 30)
        queries.momentRows[u] = mutableListOf(mine)
        queries.momentRows[other] = mutableListOf(theirs)
        queries.categories[other] = mutableListOf(OwnCategory(7, "theirs", CategoryIcon.STAR, false))
        queries.checks[other to today] = FatigueCheck(today, 5, true, now)
        report(p(today, "13:00", 11), user = other)

        val day = full()

        assertThat(day.moments).containsExactly(mine)
        assertThat(day.ownCategories).isEmpty()
        assertThat(day.check).isNull()
        assertThat(day.threshold).isEqualTo(25)
        assertThat(day.state).isEqualTo(EnergyDayState.NO_DATA_YET)
    }

    @Test
    fun `the day lists every own category its moments use, archived ones too`() {
        queries.categories[u] = mutableListOf(OwnCategory(3, "Wandelen", CategoryIcon.WALK, false), OwnCategory(4, "Oud", CategoryIcon.STAR, true), OwnCategory(5, "Ongebruikt", CategoryIcon.BOOK, false))
        queries.momentRows[u] = mutableListOf(
            EnergyMoment(UUID.randomUUID(), null, 3, at(today, "09:00"), today, null),
            EnergyMoment(UUID.randomUUID(), null, 4, at(today, "10:00"), today, null),
        )

        assertThat(full().ownCategories.map { it.id }).containsExactly(3L, 4L)
    }

    @Test
    fun `the date range of the fake history reads each source once per request`() {
        report(p(today, "06:00", 90), p(today, "07:00", 80), p(today, "08:00", 70))

        full()

        assertThat(queries.calls.count { it == "report" }).isEqualTo(1)
        assertThat(queries.calls.count { it == "own" }).isEqualTo(1)
    }

    // ------------------------------------------------------------------------------------------------ ADR 0035: the three parts

    private fun stored(vararg answers: Pair<BatteryItem, Int>, overLimit: Boolean? = null) =
        StoredBatteryDay(overLimit, now, answers.toMap())

    @Test
    fun `the day shows the nine statements of the date asked, today's and yesterday's differ`() {
        val todayBatteries = checkNotNull(full().batteries)
        val yesterdayBatteries = checkNotNull(full(today.minusDays(1)).batteries)

        assertThat(todayBatteries.items.map { it.item }).containsExactlyElementsOf(BatteryRotation.itemsFor(today))
        assertThat(yesterdayBatteries.items.map { it.item }).containsExactlyElementsOf(BatteryRotation.itemsFor(today.minusDays(1)))
        assertThat(todayBatteries.items.map { it.item }).isNotEqualTo(yesterdayBatteries.items.map { it.item })
        assertThat(todayBatteries.editable).isTrue()
        assertThat(yesterdayBatteries.editable).isTrue()
        assertThat(todayBatteries.total).isEqualTo(10)
        assertThat(todayBatteries.answered).isZero()
        assertThat(todayBatteries.updatedAt).isNull()
    }

    @Test
    fun `the day carries the stored answers, the part scores and the count`() {
        queries.batteryRows[u to today] = stored(BatteryItem.BODY_STRENGTH to 3, BatteryItem.BODY_AFTER_BREAK to 2, BatteryItem.FEELING_CALM to 1, overLimit = true)

        val batteries = checkNotNull(full().batteries)

        assertThat(batteries.scores).containsEntry(Battery.BODY, 63).containsEntry(Battery.FEELING, null).containsEntry(Battery.MIND, null)
        assertThat(batteries.answered).isEqualTo(4)
        assertThat(batteries.complete).isFalse()
        assertThat(batteries.overLimit).isTrue()
        assertThat(batteries.updatedAt).isEqualTo(now)
    }

    @Test
    fun `the day shows no card on a date with an old check and no answers`() {
        val yesterday = today.minusDays(1)
        queries.checks[u to yesterday] = FatigueCheck(yesterday, 4, null, now)

        val day = full(yesterday)

        assertThat(day.batteries).isNull()
        assertThat(day.check).isNotNull()
    }

    @Test
    fun `a date with both an old check and answers shows both`() {
        queries.checks[u to today] = FatigueCheck(today, 4, null, now)
        queries.batteryRows[u to today] = stored(BatteryItem.MIND_CLEAR to 4)

        val day = full()

        assertThat(day.batteries).isNotNull()
        assertThat(day.check).isNotNull()
    }

    @Test
    fun `a past date with answers is not editable and one without answers has no card`() {
        val past = LocalDate.parse("2026-12-03")
        queries.batteryRows[u to past] = stored(BatteryItem.BODY_STRENGTH to 1)

        val withAnswers = checkNotNull(full(past).batteries)

        assertThat(withAnswers.editable).isFalse()
        assertThat(withAnswers.items.map { it.item }).containsExactlyElementsOf(BatteryRotation.itemsFor(past))
        assertThat(full(LocalDate.parse("2026-12-02")).batteries).isNull()
    }

    @Test
    fun `without a Garmin the day still carries the statements`() {
        val noGarmin = FakeGarminModes(GarminMode.NONE)
        val svc = EnergyDayService(settings, noGarmin, queries, DashboardService(inputs), inputs, questionFinder(settings, queries, inputs),Clock.fixed(now, ZoneOffset.UTC), ZoneOffset.UTC)

        val day = svc.day(u, null) as EnergyDay.Full

        assertThat(day.state).isEqualTo(EnergyDayState.NO_GARMIN)
        assertThat(day.batteries).isNotNull()
    }

    @Test
    fun `another person's answers never show`() {
        queries.batteryRows[other to today] = stored(BatteryItem.BODY_STRENGTH to 4)

        assertThat(checkNotNull(full().batteries).answered).isZero()
    }

    @Test
    fun `a missing consent sends no statements`() {
        settings.rows.clear()

        assertThat(service.day(u, null)).isInstanceOf(EnergyDay.ConsentMissing::class.java)
        assertThat(queries.calls).doesNotContain("batteryDay")
    }
}
