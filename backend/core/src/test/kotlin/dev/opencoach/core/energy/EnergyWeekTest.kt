package dev.opencoach.core.energy

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID

/** ADR 0034 section 23, the named cases of points 1 to 5 on the pure function. Zone Europe/Amsterdam, `today` 2026-12-16, `end` 2026-12-15 unless said. */
class EnergyWeekTest {
    private val zone: ZoneId = ZoneId.of("Europe/Amsterdam")
    private val today = LocalDate.parse("2026-12-16")
    private val end = LocalDate.parse("2026-12-15")

    private fun date(text: String) = LocalDate.parse(text)

    private fun at(day: LocalDate, hhmm: String): Instant = Instant.from(day.atTime(java.time.LocalTime.parse(hhmm)).atZone(zone))

    private fun p(day: LocalDate, hhmm: String, level: Int) = CurvePoint(at(day, hhmm), level)

    /** A line that passes the coverage rule: a point every hour from 08:00 to 20:00 at 50, with [changes] (time to level) put over it. */
    private fun covered(day: LocalDate, vararg changes: Pair<String, Int>): List<CurvePoint> {
        val set = changes.toMap()
        val hours = (8..20).map { "%02d:00".format(it) }
        return (hours + changes.map { it.first }).distinct().map { CurvePoint(at(day, it), set[it] ?: 50) }.sortedBy { it.at }
    }

    private fun week(
        end: LocalDate = this.end,
        today: LocalDate = this.today,
        report: List<CurvePoint> = emptyList(),
        own: List<CurvePoint> = emptyList(),
        moments: List<EnergyMoment> = emptyList(),
        checks: List<FatigueCheck> = emptyList(),
        batteries: Map<LocalDate, StoredBatteryDay> = emptyMap(),
        categories: List<OwnCategory> = emptyList(),
        garmin: Boolean = true,
        threshold: Int = 25,
    ): EnergyWeek = EnergyWeek.of(WeekInput(end, today, zone, threshold, if (garmin) report else emptyList(), if (garmin) own else emptyList(), moments, checks, batteries, categories))

    private fun moment(day: LocalDate, hhmm: String, category: FixedCategory? = FixedCategory.VISIT, own: Long? = null, minutes: Int? = 30) =
        EnergyMoment(UUID.randomUUID(), category, own, at(day, hhmm), day, minutes)

    /** A battery day whose BODY score is [body] (a multiple of 25: the two BODY statements of the date are answered body / 25). */
    private fun bodyDay(day: LocalDate, body: Int, overLimit: Boolean? = null): StoredBatteryDay {
        val answers = BatteryRotation.itemsFor(day).filter { it.battery == Battery.BODY }.take(2).associateWith { body / BatteryRules.SCALE }
        return StoredBatteryDay(overLimit, Instant.EPOCH, answers)
    }

    private fun lowestOf(day: LocalDate, report: List<CurvePoint>): CurvePoint? = week(end = day, today = day.plusDays(1), report = report).days.last().lowest

    // ------------------------------------------------------------------------------------------------ 23.1 the days

    @Test
    fun `an answer has seven days oldest first and four series in order also with nothing stored`() {
        val w = week()

        assertThat(w.days.map { it.date }).containsExactly(*(9..15).map { date("2026-12-%02d".format(it)) }.toTypedArray())
        assertThat(w.from).isEqualTo(date("2026-12-09"))
        assertThat(w.to).isEqualTo(end)
        assertThat(w.days.map { it.measured }).containsOnly(WeekMeasured.NONE)
        assertThat(w.days.map { it.line.source }).containsOnlyNulls()
        assertThat(w.days.flatMap { it.line.points }).isEmpty()
        assertThat(w.weeks.series.map { it.key }).containsExactly(WeekSeriesKey.BODY, WeekSeriesKey.FEELING, WeekSeriesKey.MIND, WeekSeriesKey.LOWEST)
        assertThat(w.weeks.series.flatMap { it.averages }).hasSize(12).containsOnlyNulls()
        assertThat(w.weeks.from).isEqualTo(date("2026-09-23"))
        assertThat(w.weeks.to).isEqualTo(end)
        assertThat(w.weeks.blocks).containsExactly(date("2026-09-23"), date("2026-10-21"), date("2026-11-18"))
        assertThat(w.earlier).isNull()
        assertThat(w.later).isNull()
        assertThat(w.ownCategories).isEmpty()
    }

    // ------------------------------------------------------------------------------------------------ 23.2 the lowest

    @Test
    fun `of two equal lowest points the earliest is the lowest`() {
        val day = date("2026-12-10")

        val lowest = lowestOf(day, covered(day, "10:00" to 20, "15:00" to 20))

        assertThat(lowest).isEqualTo(p(day, "10:00", 20))
    }

    @Test
    fun `07-59 is out of the lowest and 08-00 is in`() {
        val day = date("2026-12-10")
        val before = covered(day, "08:00" to 30) + p(day, "07:59", 1)
        assertThat(lowestOf(day, before)).describedAs("07:59 is the night").isEqualTo(p(day, "08:00", 30))

        val inside = covered(day, "08:00" to 5) + p(day, "07:59", 40)
        assertThat(lowestOf(day, inside)).describedAs("08:00 counts").isEqualTo(p(day, "08:00", 5))
    }

    @Test
    fun `23-59 is in the lowest of its day and a line after 20-00 goes on down past its dot`() {
        val day = date("2026-12-10")

        val lowest = lowestOf(day, covered(day, "20:00" to 40) + p(day, "21:30", 22) + p(day, "23:59", 3))

        assertThat(lowest).isEqualTo(p(day, "23:59", 3))
    }

    @Test
    fun `a night lower than the dot stays out of the lowest and stays in the curve`() {
        val day = date("2026-12-10")
        val line = listOf(p(day, "00:20", 12), p(day, "09:00", 45)) + covered(day, "11:00" to 40, "13:00" to 33)

        val shown = week(end = day, today = day.plusDays(1), report = line).days.last()

        assertThat(shown.lowest).isEqualTo(p(day, "13:00", 33))
        assertThat(shown.line.points).contains(p(day, "00:20", 12))
    }

    @Test
    fun `a line with 12 at 00-20, 30 at 17-00 and 22 at 21-30 has its lowest at 21-30`() {
        val day = date("2026-12-10")
        val line = listOf(p(day, "00:20", 12), p(day, "09:00", 45), p(day, "11:00", 40), p(day, "13:00", 36), p(day, "15:00", 33), p(day, "17:00", 30), p(day, "19:00", 28), p(day, "21:30", 22))

        val shown = week(end = day, today = day.plusDays(1), report = line).days.last()

        assertThat(shown.lowest).isEqualTo(p(day, "21:30", 22))
        assertThat(shown.measured).isEqualTo(WeekMeasured.FULL)
    }

    @Test
    fun `the lowest of a day is not the tail of the evening before and a point after midnight belongs to the next day`() {
        val day = date("2026-12-10")
        val next = day.plusDays(1)
        val line = covered(day, "12:00" to 40) + p(next, "00:10", 2)

        val w = week(end = next, today = next.plusDays(1), report = line)

        assertThat(w.days.single { it.date == day }.lowest).isEqualTo(p(day, "12:00", 40))
        assertThat(w.days.single { it.date == next }.measured).describedAs("a point at 00:10 and nothing else: a line, no lowest").isEqualTo(WeekMeasured.PART)
        assertThat(w.days.single { it.date == next }.line.points).containsExactly(p(next, "00:10", 2))
    }

    @Test
    fun `the coverage rule holds the lowest back on a day with a hole, with a late start and with an early end`() {
        val day = date("2026-12-10")
        val hole = covered(day, "10:00" to 5).filter { it.at < at(day, "12:00") || it.at > at(day, "14:30") }
        val late = covered(day).filter { it.at >= at(day, "10:01") }
        val early = covered(day, "17:00" to 5).filter { it.at <= at(day, "17:30") }

        for ((name, line) in listOf("hole" to hole, "late start" to late, "early end" to early)) {
            val shown = week(end = day, today = day.plusDays(1), report = line).days.last()
            assertThat(shown.lowest).describedAs(name).isNull()
            assertThat(shown.measured).describedAs(name).isEqualTo(WeekMeasured.PART)
            assertThat(shown.line.points).describedAs("$name: the line stays").isNotEmpty()
        }
    }

    @Test
    fun `a line that stops between 18-00 and 20-00 has its lowest where it stops`() {
        val day = date("2026-12-10")
        val line = covered(day, "18:30" to 12).filter { it.at <= at(day, "18:30") }

        val shown = week(end = day, today = day.plusDays(1), report = line).days.last()

        assertThat(shown.lowest).isEqualTo(p(day, "18:30", 12))
        assertThat(shown.measured).isEqualTo(WeekMeasured.FULL)
    }

    @Test
    fun `a day of 23 hours and a day of 25 hours keep their points to the next midnight`() {
        val spring = date("2026-03-29")
        val autumn = date("2026-10-25")
        for (day in listOf(spring, autumn)) {
            val line = covered(day, "12:00" to 30) + p(day, "23:59", 8)

            val w = week(end = day, today = day.plusDays(1), report = line)

            assertThat(w.days.last().lowest).describedAs("$day").isEqualTo(p(day, "23:59", 8))
            assertThat(w.days.last().line.points.last()).isEqualTo(p(day, "23:59", 8))
        }
    }

    @Test
    fun `a day gives its two midnights in the sync zone, 23 hours in spring and 25 in autumn`() {
        val spring = date("2026-03-29")
        val autumn = date("2026-10-25")
        val winter = date("2026-12-12")
        for ((day, hours) in listOf(spring to 23L, autumn to 25L, winter to 24L)) {
            val d = week(end = day, today = day.plusDays(1), report = covered(day)).days.last()

            assertThat(d.start).describedAs("$day start").isEqualTo(day.atStartOfDay(zone).toInstant())
            assertThat(d.end).describedAs("$day end").isEqualTo(day.plusDays(1).atStartOfDay(zone).toInstant())
            assertThat(java.time.Duration.between(d.start, d.end).toHours()).describedAs("$day hours").isEqualTo(hours)
            assertThat(d.line.points).isNotEmpty()
            assertThat(d.line.points.all { !it.at.isBefore(d.start) && it.at.isBefore(d.end) }).isTrue()
        }
    }

    @Test
    fun `a day with only a nap or a moment but no line point is NONE and keeps its moments`() {
        val day = date("2026-12-12")

        val w = week(moments = listOf(moment(day, "13:00", FixedCategory.NAP, minutes = 40)))

        assertThat(w.days.single { it.date == day }.measured).isEqualTo(WeekMeasured.NONE)
        assertThat(w.days.single { it.date == day }.moments.map { it.category }).containsExactly(FixedCategory.NAP)
    }

    @Test
    fun `without a line point every day is NONE and the lowest series is empty but what was filled in stays`() {
        val day = date("2026-12-12")

        val w = week(garmin = false, report = covered(day), moments = listOf(moment(day, "13:00")), batteries = mapOf(day to bodyDay(day, 50)))

        assertThat(w.days.map { it.measured }).containsOnly(WeekMeasured.NONE)
        assertThat(w.days.flatMap { it.line.points }).isEmpty()
        assertThat(w.weeks.series.single { it.key == WeekSeriesKey.LOWEST }.days).isEmpty()
        assertThat(w.days.single { it.date == day }.moments).hasSize(1)
        assertThat(w.days.single { it.date == day }.scores).isNotNull
    }

    // ------------------------------------------------------------------------------------------------ 23.3 what was filled in

    @Test
    fun `the moments of a day come in the order they were given and a day's scores are those of BatteryDay`() {
        val day = date("2026-12-12")
        val first = moment(day, "09:00")
        val second = moment(day, "09:00", FixedCategory.GROCERIES)
        val other = moment(date("2026-12-13"), "08:00")

        val w = week(moments = listOf(first, second, other), batteries = mapOf(day to bodyDay(day, 75)))

        assertThat(w.days.single { it.date == day }.moments).containsExactly(first, second)
        assertThat(w.days.single { it.date == day }.scores?.toList()).containsExactly(Battery.BODY to 75, Battery.FEELING to null, Battery.MIND to null)
        assertThat(w.days.single { it.date == date("2026-12-13") }.scores).describedAs("no part has a score: null").isNull()
    }

    @Test
    fun `a part under two answers has no score and a day with one answer has no scores at all`() {
        val day = date("2026-12-12")
        val one = StoredBatteryDay(null, Instant.EPOCH, mapOf(BatteryRotation.itemsFor(day).first { it.battery == Battery.MIND } to 3))

        val w = week(batteries = mapOf(day to one))

        assertThat(w.days.single { it.date == day }.scores).isNull()
    }

    @Test
    fun `over je grens comes from the battery day and an empty answer there does not fall back to an old check that has one`() {
        val withRow = date("2026-12-12")
        val onlyCheck = date("2026-12-13")
        val no = date("2026-12-14")
        val checks = listOf(FatigueCheck(withRow, 4, true, Instant.EPOCH), FatigueCheck(onlyCheck, 4, true, Instant.EPOCH), FatigueCheck(no, 2, false, Instant.EPOCH))

        val w = week(checks = checks, batteries = mapOf(withRow to bodyDay(withRow, 50, overLimit = null), no to bodyDay(no, 50, overLimit = false)))

        assertThat(w.days.single { it.date == withRow }.overLimit).describedAs("the empty battery day wins").isNull()
        assertThat(w.days.single { it.date == onlyCheck }.overLimit).describedAs("an old check alone").isTrue()
        assertThat(w.days.single { it.date == no }.overLimit).isFalse()
        assertThat(w.days.single { it.date == date("2026-12-10") }.overLimit).describedAs("nothing at all").isNull()
    }

    @Test
    fun `own categories are those of the seven days, archived ones too, by id`() {
        val categories = listOf(OwnCategory(9, "Ander", CategoryIcon.BOOK, false), OwnCategory(3, "Wandelen", CategoryIcon.WALK, false), OwnCategory(4, "Oud", CategoryIcon.STAR, true), OwnCategory(5, "Elders", CategoryIcon.CAR, false))
        val moments = listOf(
            moment(date("2026-12-12"), "09:00", null, own = 9), moment(date("2026-12-12"), "10:00", null, own = 4), moment(date("2026-12-11"), "10:00", null, own = 4),
            moment(date("2026-12-01"), "10:00", null, own = 5), // outside the seven days
            moment(date("2026-12-13"), "10:00", null, own = 3),
        )

        val w = week(moments = moments, categories = categories)

        assertThat(w.ownCategories.map { it.id }).containsExactly(3L, 4L, 9L)
        assertThat(w.ownCategories.single { it.id == 4L }.archived).isTrue()
    }

    // ------------------------------------------------------------------------------------------------ 23.4 the twelve weeks

    @Test
    fun `three blocks with 5, 4 and 28 days of BODY give a mean, null and a mean`() {
        val first = end.minusDays(83)
        val rows = HashMap<LocalDate, StoredBatteryDay>()
        listOf(25, 50, 75, 50, 50).forEachIndexed { i, score -> rows[first.plusDays(i * 3L)] = bodyDay(first.plusDays(i * 3L), score) } // 250 / 5 = 50
        for (i in 0 until 4) rows[first.plusDays(28 + i * 3L)] = bodyDay(first.plusDays(28 + i * 3L), 50)
        for (i in 0 until 28) rows[first.plusDays(56L + i)] = bodyDay(first.plusDays(56L + i), 100)

        val body = week(batteries = rows).weeks.series.single { it.key == WeekSeriesKey.BODY }

        assertThat(body.days).hasSize(37)
        assertThat(body.averages).containsExactly(50, null, 100)
        assertThat(body.days.map { it.date }).isSorted
    }

    @Test
    fun `4 days in a block give no mean and 5 days do, exactly at the block's first and last day`() {
        val first = end.minusDays(83)
        val rows = HashMap<LocalDate, StoredBatteryDay>()
        for (offset in listOf(0L, 10L, 20L, 27L)) rows[first.plusDays(offset)] = bodyDay(first.plusDays(offset), 50) // block 1: 4 days
        for (offset in listOf(28L, 30L, 40L, 50L, 55L)) rows[first.plusDays(offset)] = bodyDay(first.plusDays(offset), 75) // block 2: 5 days, edges 28 and 55

        val body = week(batteries = rows).weeks.series.single { it.key == WeekSeriesKey.BODY }

        assertThat(body.averages).containsExactly(null, 75, null)
    }

    @Test
    fun `a mean that ends on a half is rounded up`() {
        val first = end.minusDays(27)
        val rows = HashMap<LocalDate, StoredBatteryDay>()
        listOf(25, 25, 25, 0, 0, 0).forEachIndexed { i, score -> rows[first.plusDays(i * 2L)] = bodyDay(first.plusDays(i * 2L), score) } // 75 / 6 = 12.5

        val body = week(batteries = rows).weeks.series.single { it.key == WeekSeriesKey.BODY }

        assertThat(body.averages).containsExactly(null, null, 13)
    }

    @Test
    fun `the LOWEST series holds the lowest of each covered day and its blocks`() {
        val days = (0 until 6).map { end.minusDays(it * 2L + 1) }
        val report = days.flatMap { covered(it, "12:00" to 20 + (it.dayOfMonth % 3) * 10) }

        val lowest = week(report = report).weeks.series.single { it.key == WeekSeriesKey.LOWEST }

        assertThat(lowest.days).hasSize(6)
        assertThat(lowest.days.map { it.value }).allMatch { it in listOf(20, 30, 40) }
        assertThat(lowest.averages.take(2)).containsOnlyNulls()
        assertThat(lowest.averages[2]).isNotNull
    }

    // ------------------------------------------------------------------------------------------------ 23.5 earlier and later

    @Test
    fun `earlier is a week back when something older is there and null when nothing is`() {
        assertThat(week(moments = listOf(moment(date("2026-12-01"), "10:00"))).earlier).isEqualTo(date("2026-12-08"))
        assertThat(week(report = covered(date("2026-12-08"))).earlier).describedAs("a line point on end - 7").isEqualTo(date("2026-12-08"))
        assertThat(week(batteries = mapOf(date("2026-09-23") to bodyDay(date("2026-09-23"), 50))).earlier).describedAs("a score on end - 83").isEqualTo(date("2026-12-08"))
        assertThat(week(checks = listOf(FatigueCheck(date("2026-12-02"), 3, false, Instant.EPOCH))).earlier).describedAs("an over-limit answer counts").isEqualTo(date("2026-12-08"))
        assertThat(week(moments = listOf(moment(date("2026-12-09"), "10:00"))).earlier).describedAs("in the seven days themselves: not older").isNull()
        assertThat(week(moments = listOf(moment(date("2026-09-22"), "10:00"))).earlier).describedAs("before end - 83 is not looked at").isNull()
    }

    @Test
    fun `an old check with only its 1 to 5 and a battery day without a score or an answer do not count as something older`() {
        val day = date("2026-12-02")
        val oneAnswer = StoredBatteryDay(null, Instant.EPOCH, mapOf(BatteryRotation.itemsFor(day).first { it.battery == Battery.BODY } to 2))

        val w = week(checks = listOf(FatigueCheck(day, 3, null, Instant.EPOCH)), batteries = mapOf(date("2026-12-03") to oneAnswer))

        assertThat(w.earlier).isNull()
    }

    @Test
    fun `earlier is offered at today minus 85 and not one step further`() {
        val old = today.minusDays(100)
        val atLimit = today.minusDays(78) // end - 7 = today - 85
        val beyond = today.minusDays(79) // end - 7 = today - 86

        assertThat(week(end = atLimit, moments = listOf(moment(old, "10:00"))).earlier).isEqualTo(today.minusDays(85))
        assertThat(week(end = beyond, moments = listOf(moment(old, "10:00"))).earlier).isNull()
    }

    @Test
    fun `later is a week on, clamped to yesterday, and null when end is yesterday`() {
        assertThat(week(end = today.minusDays(1)).later).isNull()
        assertThat(week(end = today.minusDays(3)).later).describedAs("end + 7 is past yesterday").isEqualTo(today.minusDays(1))
        assertThat(week(end = today.minusDays(8)).later).describedAs("end + 7 is yesterday").isEqualTo(today.minusDays(1))
        assertThat(week(end = today.minusDays(9)).later).isEqualTo(today.minusDays(2))
        assertThat(week(end = today.minusDays(30)).later).isEqualTo(today.minusDays(23))
    }

    @Test
    fun `the threshold is the limit as it is now`() {
        assertThat(week(threshold = 33).threshold).isEqualTo(33)
    }

    // ------------------------------------------------------------------------------------------------ health data

    @Test
    fun `the classes say nothing of their values in toString`() {
        val day = date("2026-12-10")
        val w = week(
            report = covered(day), moments = listOf(moment(day, "10:00", own = null)), batteries = mapOf(day to bodyDay(day, 50)),
            categories = listOf(OwnCategory(1, "Geheim", CategoryIcon.WALK, false)),
        )

        val texts = listOf(w, w.days.first(), w.weeks, w.weeks.series.first(), WeekValue(day, 77), WeekInput(end, today, zone, 25, emptyList(), emptyList(), emptyList(), emptyList(), emptyMap(), emptyList()))
            .map { it.toString() } + EnergyWeekResult.Ok(w).toString()

        assertThat(texts).allMatch { it.contains("redacted") }
        assertThat(texts.joinToString()).doesNotContain("Geheim", "77", "2026")
    }
}
