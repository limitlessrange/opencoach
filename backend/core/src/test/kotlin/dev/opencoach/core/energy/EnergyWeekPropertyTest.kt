package dev.opencoach.core.energy

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.util.Random
import java.util.UUID

/**
 * ADR 0034 section 23.6, EB15 Looking back (the property). Seeded worlds in Europe/Amsterdam: fine, mixed, holey and empty lines, a point at 07:59 and at
 * 23:59, equal lowest points, a night lower than the day, DST days, own and archived categories, old checks beside battery days, every `end`. The oracle
 * writes sections 23.1 to 23.5 again and calls neither [EnergyWeek], [DayLowest], [DayLines] nor [EnergyCurve] (not the line, the slots, the coverage rule or
 * the means). Every non-vacuity count is asserted above 0.
 */
class EnergyWeekPropertyTest {
    private val zone: ZoneId = ZoneId.of("Europe/Amsterdam")

    private class World(
        val today: LocalDate, val end: LocalDate, val garmin: Boolean, val threshold: Int,
        val report: List<CurvePoint>, val own: List<CurvePoint>, val moments: List<EnergyMoment>, val checks: List<FatigueCheck>,
        val batteries: Map<LocalDate, StoredBatteryDay>, val categories: List<OwnCategory>,
    )

    private class Counts {
        val kinds = HashMap<WeekMeasured, Int>()
        var lowestAfter20 = 0
        var nightLowerThanDot = 0
        var equalLowest = 0
        var halfMean = 0
        var emptyOverBesideCheck = 0
        var stopsBefore20 = 0
        var earlierNullOld = 0
        var earlierNullEmpty = 0
        var earlierSet = 0
        var dstInSeven = 0
        var dst23Measured = 0
        var dst25Measured = 0
        var fineWithOwn = 0
        var lowestAtMidnightEdge = 0
        var archivedUsed = 0
        var nullAverage = 0
        var valueAverage = 0
        var laterNull = 0
        var laterSet = 0
    }

    // ------------------------------------------------------------------------------------------------ the oracle

    private fun cleaned(points: List<CurvePoint>): List<CurvePoint> =
        points.filter { it.level in 0..100 }.sortedBy { it.at }.groupBy { it.at }.map { (_, same) -> same.last() }

    private class OLine(val source: String?, val line: List<CurvePoint>, val firstOwn: Instant?)

    /** Section 3.6 written again. */
    private fun oline(report: List<CurvePoint>, own: List<CurvePoint>): OLine {
        val g = cleaned(report)
        val o = cleaned(own)
        val gaps = g.zipWithNext { a, b -> b.at.epochSecond - a.at.epochSecond }.sorted()
        val fine = g.size >= 3 && (if (gaps.size % 2 == 1) gaps[gaps.size / 2] <= 3600 else gaps[gaps.size / 2 - 1] + gaps[gaps.size / 2] <= 7200)
        val line = when {
            fine && o.isNotEmpty() && o.last().at.epochSecond - g.last().at.epochSecond >= 300 -> g + o.last()
            fine || o.isEmpty() -> g
            else -> g.filter { it.at < o.first().at } + o
        }
        val source = if (line.isEmpty()) null else if (fine) "GARMIN" else "MIXED"
        return OLine(source, line, if (source == "MIXED") o.firstOrNull()?.at else null)
    }

    private fun slots(line: List<CurvePoint>): List<CurvePoint> {
        val bySlot = LinkedHashMap<LocalDateTime, CurvePoint>()
        for (p in line) {
            val local = LocalDateTime.ofInstant(p.at, zone).withSecond(0).withNano(0)
            bySlot[local.minusMinutes((local.minute % 15).toLong())] = p
        }
        return bySlot.values.sortedBy { it.at }
    }

    private fun secondsOf(date: LocalDate, hour: Int, minute: Int): Long = date.atTime(hour, minute).atZone(zone).toEpochSecond()

    private fun covered(line: List<CurvePoint>, date: LocalDate): Boolean {
        val open = secondsOf(date, 8, 0)
        val close = secondsOf(date, 20, 0)
        val window = line.filter { it.at.epochSecond in open..close }
        if (window.isEmpty()) return false
        if (window.first().at.epochSecond - open > 7200 || close - window.last().at.epochSecond > 7200) return false
        return window.zipWithNext().none { (a, b) -> b.at.epochSecond - a.at.epochSecond > 7200 }
    }

    private fun oscores(date: LocalDate, stored: StoredBatteryDay?): Map<Battery, Int?>? {
        if (stored == null) return null
        val group = Math.floorMod(date.toEpochDay(), 3L).toInt()
        val scores = Battery.entries.associateWith { part ->
            val asked = BatteryItem.entries.filter { it.battery == part && (it.group == null || it.group.ordinal == group) }
            val answers = asked.mapNotNull { stored.answers[it] }
            if (answers.size < 2) null else (answers.sum() * 25 * 2 + answers.size).floorDiv(2 * answers.size)
        }
        return scores.takeIf { s -> s.values.any { it != null } }
    }

    private class ODay(val date: LocalDate, val text: String, val hasLine: Boolean, val hasMoment: Boolean, val scores: Map<Battery, Int?>?, val over: Boolean?, val lowest: CurvePoint?, val level: List<CurvePoint>)

    private fun oracleDays(w: World, counts: Counts?): List<ODay> {
        val reports = w.report.groupBy { LocalDate.ofInstant(it.at, zone) }
        val owns = w.own.groupBy { LocalDate.ofInstant(it.at, zone) }
        return (0 until 84).map { w.end.minusDays(83L - it) }.map { date ->
            val ol = if (w.garmin) oline(reports[date].orEmpty(), owns[date].orEmpty()) else OLine(null, emptyList(), null)
            val display = slots(ol.line)
            val low = if (covered(ol.line, date)) {
                display.filter { it.at.epochSecond >= secondsOf(date, 8, 0) && it.at.epochSecond < date.plusDays(1).atStartOfDay(zone).toEpochSecond() }
                    .let { inDay -> inDay.minOfOrNull { it.level }?.let { m -> inDay.first { it.level == m } } }
            } else {
                null
            }
            val moments = w.moments.filter { it.localDate == date }
            val stored = w.batteries[date]
            val scores = oscores(date, stored)
            val check = w.checks.firstOrNull { it.date == date }
            val over = if (stored != null) stored.overLimit else check?.overLimit
            val kind = if (low != null) "FULL" else if (ol.line.isNotEmpty()) "PART" else "NONE"
            counts?.let { c ->
                if (date > w.end.minusDays(7)) {
                    c.kinds.merge(WeekMeasured.valueOf(kind), 1, Int::plus)
                    if (low != null) {
                        val at = LocalDateTime.ofInstant(low.at, zone)
                        if (at.toLocalTime() >= LocalTime.of(20, 0)) c.lowestAfter20++
                        if (at.toLocalTime() >= LocalTime.of(23, 59)) c.lowestAtMidnightEdge++
                        if (display.any { it.at.epochSecond < secondsOf(date, 8, 0) && it.level < low.level }) c.nightLowerThanDot++
                        if (display.count { it.level == low.level && it.at.epochSecond >= secondsOf(date, 8, 0) } >= 2) c.equalLowest++
                    }
                    if (low != null && ol.line.last().at.epochSecond < secondsOf(date, 20, 0)) c.stopsBefore20++
                    if (stored != null && stored.overLimit == null && check?.overLimit != null) c.emptyOverBesideCheck++
                    val hours = Duration.between(date.atStartOfDay(zone), date.plusDays(1).atStartOfDay(zone)).toHours()
                    if (hours != 24L) c.dstInSeven++
                    if (hours == 23L && kind != "NONE") c.dst23Measured++
                    if (hours == 25L && kind != "NONE") c.dst25Measured++
                    if (ol.source == "GARMIN" && reports[date].orEmpty().isNotEmpty() && owns[date].orEmpty().isNotEmpty()) c.fineWithOwn++
                }
            }
            val text = listOf(
                date, Instant.ofEpochSecond(date.atStartOfDay(zone).toEpochSecond()), Instant.ofEpochSecond(secondsOf(date.plusDays(1), 0, 0)),
                kind, low?.let { "${it.level}@${it.at}" },
                "${ol.source}/${ol.firstOwn}/" + display.joinToString(",") { "${it.at}:${it.level}" },
                moments.joinToString(",") { "${it.category}/${it.ownCategory}/${it.at}/${it.minutes}" },
                scores?.entries?.joinToString(",") { "${it.key}=${it.value}" }, over,
            ).joinToString("|")
            ODay(date, text, ol.line.isNotEmpty(), moments.isNotEmpty(), scores, over, low, display)
        }
    }

    private class OWeeks(val text: String, val earlier: LocalDate?, val later: LocalDate?)

    private fun oracleRest(w: World, all: List<ODay>, counts: Counts?): OWeeks {
        val first = w.end.minusDays(83)
        val blocks = listOf(first, first.plusDays(28), first.plusDays(56))
        val lines = mutableListOf<String>()
        for (key in listOf("BODY", "FEELING", "MIND", "LOWEST")) {
            val values = all.mapNotNull { d ->
                val v = if (key == "LOWEST") d.lowest?.level else d.scores?.get(Battery.valueOf(key))
                v?.let { d.date to it }
            }
            val averages = blocks.map { start ->
                val inBlock = values.filter { !it.first.isBefore(start) && it.first.isBefore(start.plusDays(28)) }.map { it.second }
                if (inBlock.size < 5) {
                    counts?.let { it.nullAverage++ }
                    null
                } else {
                    val sum = inBlock.sum()
                    if (key == "BODY" && (2 * sum) % inBlock.size == 0 && (2 * sum / inBlock.size) % 2 == 1) counts?.let { it.halfMean++ }
                    counts?.let { it.valueAverage++ }
                    (2 * sum + inBlock.size).floorDiv(2 * inBlock.size)
                }
            }
            lines += "$key|" + values.joinToString(",") { "${it.first}:${it.second}" } + "|" + averages.joinToString(",")
        }
        val cand = w.end.minusDays(7)
        val something = all.any { !it.date.isAfter(cand) && (it.hasLine || it.hasMoment || it.scores != null || it.over != null) }
        var earlier: LocalDate? = null
        if (cand < w.today.minusDays(85)) {
            counts?.let { it.earlierNullOld++ }
        } else if (!something) {
            counts?.let { it.earlierNullEmpty++ }
        } else {
            earlier = cand
            counts?.let { it.earlierSet++ }
        }
        val yesterday = w.today.minusDays(1)
        val later = if (w.end == yesterday) null else minOf(w.end.plusDays(7), yesterday)
        counts?.let { c -> if (later == null) c.laterNull++ else c.laterSet++ }
        val used = all.takeLast(7).flatMap { d -> w.moments.filter { it.localDate == d.date }.mapNotNull { it.ownCategory } }.toSet()
        counts?.let { c -> if (w.categories.any { it.archived && it.id in used }) c.archivedUsed++ }
        val cats = w.categories.filter { it.id in used }.sortedBy { it.id }.joinToString(",") { "${it.id}/${it.name}/${it.icon}/${it.archived}" }
        return OWeeks("$cats#" + blocks.joinToString(",") + "#" + lines.joinToString("#"), earlier, later)
    }

    // ------------------------------------------------------------------------------------------------ the function, as text

    private fun actual(w: World, today: LocalDate = w.today, moments: List<EnergyMoment> = w.moments, report: List<CurvePoint> = w.report,
        own: List<CurvePoint> = w.own, checks: List<FatigueCheck> = w.checks, batteries: Map<LocalDate, StoredBatteryDay> = w.batteries): EnergyWeek =
        EnergyWeek.of(WeekInput(w.end, today, zone, w.threshold, if (w.garmin) report else emptyList(), if (w.garmin) own else emptyList(), moments, checks, batteries, w.categories))

    private fun daysText(week: EnergyWeek): List<String> = week.days.map { d ->
        listOf(
            d.date, d.start, d.end, d.measured.name, d.lowest?.let { "${it.level}@${it.at}" },
            "${d.line.source}/${d.line.firstOwnAt}/" + d.line.points.joinToString(",") { "${it.at}:${it.level}" },
            d.moments.joinToString(",") { "${it.category}/${it.ownCategory}/${it.at}/${it.minutes}" },
            d.scores?.entries?.joinToString(",") { "${it.key}=${it.value}" }, d.overLimit,
        ).joinToString("|")
    }

    private fun restText(week: EnergyWeek): String {
        val cats = week.ownCategories.joinToString(",") { "${it.id}/${it.name}/${it.icon}/${it.archived}" }
        val series = week.weeks.series.map { s -> "${s.key}|" + s.days.joinToString(",") { "${it.date}:${it.value}" } + "|" + s.averages.joinToString(",") }
        return "$cats#" + week.weeks.blocks.joinToString(",") + "#" + series.joinToString("#")
    }

    // ------------------------------------------------------------------------------------------------ the worlds

    private fun at(date: LocalDate, minute: Int): Instant = date.atStartOfDay(zone).toInstant().plusSeconds(minute * 60L)

    private fun length(date: LocalDate): Int = Duration.between(date.atStartOfDay(zone), date.plusDays(1).atStartOfDay(zone)).toMinutes().toInt()

    private fun walk(rnd: Random, date: LocalDate, stop: Int, lowStart: Boolean, step: Int): List<CurvePoint> {
        var level = if (lowStart) 5 + rnd.nextInt(12) else 60 + rnd.nextInt(40)
        val out = ArrayList<CurvePoint>()
        var m = rnd.nextInt(20)
        while (m < minOf(stop, length(date))) {
            out += CurvePoint(at(date, m), level.coerceIn(0, 100))
            level += if (m < 360) (if (lowStart) 3 else rnd.nextInt(4)) else rnd.nextInt(4) - 3
            m += step
        }
        return out
    }

    private fun dayPoints(rnd: Random, date: LocalDate, own: MutableList<CurvePoint>): List<CurvePoint> = when (rnd.nextInt(15)) {
        0, 1 -> emptyList()
        2, 3, 4 -> walk(rnd, date, length(date), rnd.nextInt(3) == 0, 15)
        5 -> walk(rnd, date, length(date), false, 30)
        6 -> walk(rnd, date, listOf(1110, 1170, 1050)[rnd.nextInt(3)], false, 20) // stops between 17:30 and 19:30; may or may not be covered
        7 -> walk(rnd, date, length(date), false, 15).filter { it.at < at(date, 720) || it.at >= at(date, 930) } // a hole over 2 hours
        8 -> { // mixed: sparse report, own samples from 09:00
            for (m in 540 until 1140 step 25 + rnd.nextInt(10)) own += CurvePoint(at(date, m + rnd.nextInt(5)), 30 + rnd.nextInt(40))
            (0 until 1440 step 180).map { CurvePoint(at(date, it + rnd.nextInt(20)), 50 + rnd.nextInt(40)) }
        }
        9 -> (0 until 1440 step 180).map { CurvePoint(at(date, it + rnd.nextInt(20)), 50 + rnd.nextInt(40)) } // sparse only
        10 -> listOf(CurvePoint(at(date, 479), 1)) + (480..1200 step 90).map { CurvePoint(at(date, it), 40 + (it % 7)) } // 07:59 is out, 08:00 is in
        11 -> (480..1200 step 90).map { CurvePoint(at(date, it), 40 + (it % 5)) } + CurvePoint(at(date, 1439), 2) // 23:59 is in
        12 -> listOf(480, 600, 720, 840, 900, 960, 1080, 1200).map { m -> CurvePoint(at(date, m), if (m == 600 || m == 900) 20 else 35) } // two equal lowest points
        13 -> { // a fine report and one own sample newer than its last point: the line is Garmin's plus that sample
            own += CurvePoint(at(date, 1000), 33)
            walk(rnd, date, 900, false, 15)
        }
        else -> (0 until 1440 step 20).map { CurvePoint(at(date, it), (95 - it / 20).coerceAtLeast(3)) } + CurvePoint(at(date, 1300), 1) // a lowest after 20:00
    }

    private fun world(rnd: Random, index: Int): World {
        val today = DAYS[index % DAYS.size].plusDays(rnd.nextInt(3).toLong())
        val end = today.minusDays(1 + (if (rnd.nextInt(3) == 0) rnd.nextInt(92) else rnd.nextInt(8)).toLong())
        val garmin = rnd.nextInt(10) != 0
        val report = ArrayList<CurvePoint>()
        val own = ArrayList<CurvePoint>()
        val checks = ArrayList<FatigueCheck>()
        val batteries = HashMap<LocalDate, StoredBatteryDay>()
        val moments = ArrayList<EnergyMoment>()
        val categories = listOf(
            OwnCategory(3, "Wandelen", CategoryIcon.WALK, false), OwnCategory(4, "Oud", CategoryIcon.STAR, true), OwnCategory(9, "Ander", CategoryIcon.BOOK, false),
        )
        val emptyAfterwards = rnd.nextInt(8) == 0
        var date = end.minusDays(92)
        while (!date.isAfter(end.plusDays(5))) {
            val quiet = emptyAfterwards && !date.isAfter(end.minusDays(7))
            if (!quiet) {
                report += dayPoints(rnd, date, own)
                for (n in 0 until (if (rnd.nextInt(3) == 0) 1 + rnd.nextInt(5) else 0)) {
                    val cat = rnd.nextInt(4)
                    val atMoment = at(date, rnd.nextInt(length(date)))
                    moments += EnergyMoment(
                        UUID(0, moments.size.toLong()), if (cat < 2) FixedCategory.entries[rnd.nextInt(6)] else null,
                        if (cat < 2) null else categories[rnd.nextInt(3)].id, atMoment, LocalDate.ofInstant(atMoment, zone), if (rnd.nextBoolean()) null else 5 + rnd.nextInt(90),
                    )
                }
                if (rnd.nextInt(4) == 0) checks += FatigueCheck(date, 1 + rnd.nextInt(5), listOf(true, false, null)[rnd.nextInt(3)], at(date, 700))
                if (rnd.nextInt(3) == 0) {
                    val items = BatteryItem.entries.filter { rnd.nextInt(3) == 0 }.associateWith { rnd.nextInt(5) }
                    batteries[date] = StoredBatteryDay(listOf(true, false, null)[rnd.nextInt(3)], at(date, 1000), items)
                }
            }
            date = date.plusDays(1)
        }
        return World(today, end, garmin, 25, report, own, moments.sortedWith(compareBy({ it.at }, { it.id })), checks, batteries, categories)
    }

    @Test
    fun `the answer equals sections 23_1 to 23_5 written again in every world, and each fact occurs`() {
        val rnd = Random(2312)
        val counts = Counts()
        repeat(WORLDS) { index ->
            val w = world(rnd, index)
            val week = actual(w)
            val all = oracleDays(w, counts)
            val rest = oracleRest(w, all, counts)

            assertThat(week.from).isEqualTo(w.end.minusDays(6))
            assertThat(week.to).isEqualTo(w.end)
            assertThat(week.days).hasSize(7)
            assertThat(daysText(week)).describedAs("world $index days").isEqualTo(all.takeLast(7).map { it.text })
            assertThat(restText(week)).describedAs("world $index weeks and categories").isEqualTo(rest.text)
            assertThat(week.earlier).describedAs("world $index earlier").isEqualTo(rest.earlier)
            assertThat(week.later).describedAs("world $index later").isEqualTo(rest.later)
            assertThat(week.threshold).isEqualTo(25)
            assertThat(week.weeks.series.map { it.key }).containsExactly(WeekSeriesKey.BODY, WeekSeriesKey.FEELING, WeekSeriesKey.MIND, WeekSeriesKey.LOWEST)
            assertThat(week.weeks.series.map { it.averages.size }).containsOnly(3)

            // a lowest is always a point of that day's curve
            for (d in week.days) d.lowest?.let { assertThat(d.line.points).describedAs("world $index ${d.date}").contains(it) }
            // every point of a day lies inside [start, end)
            for (d in week.days) for (p in d.line.points) {
                assertThat(!p.at.isBefore(d.start) && p.at.isBefore(d.end)).describedAs("world $index ${d.date} ${p.at}").isTrue()
            }
        }
        assertThat(counts.kinds[WeekMeasured.FULL]).describedAs("FULL days").isGreaterThan(0)
        assertThat(counts.kinds[WeekMeasured.PART]).describedAs("PART days").isGreaterThan(0)
        assertThat(counts.kinds[WeekMeasured.NONE]).describedAs("NONE days").isGreaterThan(0)
        assertThat(counts.lowestAfter20).describedAs("a lowest after 20:00").isGreaterThan(0)
        assertThat(counts.lowestAtMidnightEdge).describedAs("a lowest at 23:59").isGreaterThan(0)
        assertThat(counts.nightLowerThanDot).describedAs("a night lower than the dot").isGreaterThan(0)
        assertThat(counts.equalLowest).describedAs("two equal lowest points").isGreaterThan(0)
        assertThat(counts.halfMean).describedAs("a mean that ends on a half").isGreaterThan(0)
        assertThat(counts.emptyOverBesideCheck).describedAs("an empty over-limit on a battery day beside an old check that has one").isGreaterThan(0)
        assertThat(counts.stopsBefore20).describedAs("a covered line that stops between 18:00 and 20:00").isGreaterThan(0)
        assertThat(counts.earlierNullOld).describedAs("earlier null: too old").isGreaterThan(0)
        assertThat(counts.earlierNullEmpty).describedAs("earlier null: nothing to go back to").isGreaterThan(0)
        assertThat(counts.earlierSet).describedAs("earlier set").isGreaterThan(0)
        println(
            "non-vacuity counts over $WORLDS worlds: kinds=${counts.kinds} lowestAfter20=${counts.lowestAfter20} nightLowerThanDot=${counts.nightLowerThanDot} " +
                "equalLowest=${counts.equalLowest} halfMean=${counts.halfMean} emptyOverBesideCheck=${counts.emptyOverBesideCheck} stopsBefore20=${counts.stopsBefore20} " +
                "earlierNullOld=${counts.earlierNullOld} earlierNullEmpty=${counts.earlierNullEmpty} earlierSet=${counts.earlierSet} " +
                "dst23Measured=${counts.dst23Measured} dst25Measured=${counts.dst25Measured} fineWithOwn=${counts.fineWithOwn} " +
                "lowestAtMidnightEdge=${counts.lowestAtMidnightEdge} archivedUsed=${counts.archivedUsed} nullAverage=${counts.nullAverage} " +
                "valueAverage=${counts.valueAverage} laterNull=${counts.laterNull} laterSet=${counts.laterSet}",
        )
        assertThat(counts.dst23Measured).describedAs("a measured 23-hour day in the seven").isGreaterThan(0)
        assertThat(counts.dst25Measured).describedAs("a measured 25-hour day in the seven").isGreaterThan(0)
        assertThat(counts.fineWithOwn).describedAs("a fine report beside an own sample").isGreaterThan(0)
        assertThat(counts.archivedUsed).describedAs("an archived category in use").isGreaterThan(0)
        assertThat(counts.nullAverage).describedAs("a block under 5 days").isGreaterThan(0)
        assertThat(counts.valueAverage).describedAs("a block mean").isGreaterThan(0)
        assertThat(counts.laterNull).describedAs("later null").isGreaterThan(0)
        assertThat(counts.laterSet).describedAs("later set").isGreaterThan(0)
    }

    @Test
    fun `no row of a date after end changes the answer, and another day of asking changes only earlier and later`() {
        val rnd = Random(77)
        var checked = 0
        var moved = 0
        repeat(WORLDS / 2) { index ->
            val w = world(rnd, index)
            val base = actual(w)
            fun upToEnd(at: Instant) = !LocalDate.ofInstant(at, zone).isAfter(w.end)
            val trimmed = actual(
                w,
                moments = w.moments.filter { !it.localDate.isAfter(w.end) },
                report = w.report.filter { upToEnd(it.at) },
                own = w.own.filter { upToEnd(it.at) },
                checks = w.checks.filter { !it.date.isAfter(w.end) },
                batteries = w.batteries.filterKeys { !it.isAfter(w.end) },
            )
            assertThat(daysText(trimmed)).describedAs("world $index").isEqualTo(daysText(base))
            assertThat(restText(trimmed)).isEqualTo(restText(base))
            assertThat(trimmed.earlier).isEqualTo(base.earlier)
            assertThat(trimmed.later).isEqualTo(base.later)

            val later = actual(w, today = w.today.plusDays(1 + rnd.nextInt(5).toLong()))
            assertThat(daysText(later)).describedAs("world $index, a later day of asking").isEqualTo(daysText(base))
            assertThat(restText(later)).isEqualTo(restText(base))
            if (later.earlier != base.earlier || later.later != base.later) moved++
            checked++
        }
        assertThat(checked).isGreaterThan(0)
        assertThat(moved).describedAs("asking on another day does move earlier or later").isGreaterThan(0)
    }

    private companion object {
        const val WORLDS = 400

        /** Starts of the worlds' `today`: around both clock changes of 2026 and ordinary weeks. */
        val DAYS: List<LocalDate> = listOf(
            "2026-03-30", "2026-04-02", "2026-10-26", "2026-11-02", "2026-12-16", "2026-06-10", "2026-03-27", "2026-10-28", "2026-12-28", "2026-07-15",
        ).map { LocalDate.parse(it) }
    }
}
