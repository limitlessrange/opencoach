package dev.garmincoach.core.energy

import dev.garmincoach.core.dashboard.Rounding
import dev.garmincoach.core.insights.EffectSeries
import dev.garmincoach.core.insights.EffectStats
import dev.garmincoach.core.insights.Strength
import dev.garmincoach.core.insights.Valence
import dev.garmincoach.core.journal.EntrySource
import dev.garmincoach.core.journal.JournalEntry
import dev.garmincoach.core.journal.JournalItem
import dev.garmincoach.core.port.StoredBbEvent
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.time.Instant
import java.time.LocalDate
import java.util.UUID
import kotlin.math.abs
import kotlin.random.Random

/** ADR 0034 section 10.2 and EB7: what goes with what, from logging days only, on the ADR 0010 engine's arithmetic. */
class EnergyPatternsTest {
    private val today = LocalDate.parse("2026-12-07")
    private val seriesFrom = today.minusDays(84)

    private fun days(from: LocalDate, to: LocalDate): List<LocalDate> = generateSequence(from) { it.plusDays(1) }.takeWhile { !it.isAfter(to) }.toList()

    private fun moment(date: LocalDate, category: FixedCategory? = FixedCategory.VISIT, own: Long? = null, key: Int = 0) = EnergyMoment(
        UUID.nameUUIDFromBytes("$date/$category/$own/$key".toByteArray()), category, own, date.atTime(10, 0).toInstant(java.time.ZoneOffset.UTC), date, null,
    )

    private fun entry(date: LocalDate, item: JournalItem) = JournalEntry(date, item, null, emptyList(), EntrySource.USER, null, Instant.EPOCH, Instant.EPOCH)

    private fun event(date: LocalDate, type: String, seconds: Long?, impact: Int?) =
        StoredBbEvent(date, type, date.atTime(14, 0).toInstant(java.time.ZoneOffset.UTC), seconds, impact)

    private fun world(
        from: LocalDate,
        moments: List<EnergyMoment> = emptyList(),
        own: List<OwnCategory> = emptyList(),
        checkDays: Collection<LocalDate> = emptyList(),
        fatigue: Map<LocalDate, Int> = emptyMap(),
        journal: List<JournalEntry> = emptyList(),
        events: List<StoredBbEvent> = emptyList(),
        workouts: Set<LocalDate> = emptySet(),
        wake: Map<LocalDate, Int> = emptyMap(),
        lowest: Map<LocalDate, Int> = emptyMap(),
        overLimit: Map<LocalDate, Int> = emptyMap(),
        effects: Map<UUID, MomentEffect?> = emptyMap(),
        firstLoggingDay: LocalDate? = null,
        batteryDays: Collection<LocalDate> = emptyList(),
        scores: Map<Battery, Map<LocalDate, Int>> = emptyMap(),
        batteryOverLimit: Map<LocalDate, Int> = emptyMap(),
    ) = PatternsWorld(
        today, from, moments.map { MomentWithEffect(it, effects[it.id]) }, own, checkDays.toSet(), fatigue, overLimit, wake, lowest, journal, events, workouts,
        firstLoggingDay, batteryDays.toSet(), scores, batteryOverLimit,
    )

    /**
     * Like [visitWorld] but on battery days only (no old check): a visit on every 4th of 31 logging days, the part's score the next day 25 and 75 on every
     * other date (the earlier history 75 makes the baselines valid). Eight WITH days, 23 WITHOUT.
     */
    private fun batteryVisitWorld(part: Battery = Battery.BODY, withScore: Int = 25, otherScore: Int = 75): PatternsWorld {
        val from = today.minusDays(30)
        val window = days(from, today)
        val visits = window.filterIndexed { i, _ -> i % 4 == 0 && i <= 28 }
        val score = days(seriesFrom, today).associateWith { d -> if (d.minusDays(1) in visits) withScore else otherScore }
        return world(from, moments = visits.map { moment(it) }, batteryDays = window, scores = mapOf(part to score))
    }

    private fun sets(world: PatternsWorld) = EnergyPatterns.daySetsOf(world)

    /**
     * A visit on every 4th of 31 logging days (today - 30 .. today) with a next-day check of 4, a check of 2 on every other day. The checks before the
     * window (level 2) are the person's earlier history: they make the 7-day baselines valid. Eight WITH days, 23 WITHOUT.
     */
    private fun visitWorld(extraEvents: List<StoredBbEvent> = emptyList(), onlyGarmin: Boolean = false): PatternsWorld {
        val from = today.minusDays(30)
        val window = days(from, today)
        val visits = window.filterIndexed { i, _ -> i % 4 == 0 && i <= 28 }
        val fatigue = days(seriesFrom, today).associateWith { d -> if (d.minusDays(1) in visits) 4 else 2 }
        return world(
            from,
            moments = if (onlyGarmin) emptyList() else visits.map { moment(it) },
            checkDays = window,
            fatigue = fatigue,
            events = if (onlyGarmin) visits.map { event(it, "NAP", 1800, 6) } + extraEvents else extraEvents,
        )
    }

    private fun EnergyPatterns.card(item: EnergyItem) = cards.singleOrNull { it.item == item }

    private val visit = EnergyItem(ItemKind.CATEGORY, "VISIT", null)

    @Test
    fun `EB7 liveness - 8 visit days with a next-day check of 4 and 23 other days with 2 give a CLEAR WORSE FATIGUE_NEXT card`() {
        val world = visitWorld()
        val patterns = EnergyPatterns.of(world)

        val card = checkNotNull(patterns.card(visit))
        assertThat(card.strength).isEqualTo(Strength.CLEAR)
        assertThat(card.headline.metric).isEqualTo(EnergyMetric.FATIGUE_NEXT)
        assertThat(card.headline.valence).isEqualTo(Valence.WORSE)
        assertThat(card.headline.effectSd).isGreaterThanOrEqualTo(0.5)
        assertThat(card.withDays).isEqualTo(8)
        assertThat(card.sampleSize).isEqualTo(8)
        assertThat(patterns.loggingDays).isEqualTo(31)
        assertThat(patterns.since).isEqualTo(today.minusDays(30))
        assertThat(sets(world).getValue(visit).with).hasSize(8)
        assertThat(sets(world).getValue(visit).without).hasSize(23)
    }

    @Test
    fun `since is the first logging day ever when the world knows it`() {
        val base = visitWorld()
        val ever = today.minusDays(200)

        val patterns = EnergyPatterns.of(
            world(base.from, moments = base.moments.map { it.moment }, checkDays = base.checkDates, fatigue = base.fatigue, firstLoggingDay = ever),
        )

        assertThat(patterns.since).isEqualTo(ever)
        assertThat(patterns.loggingDays).describedAs("loggingDays stays the count inside the window").isEqualTo(31)
    }

    @Test
    fun `cards list only CLEAR results - a small difference is no card and no progress row`() {
        val from = today.minusDays(30)
        val window = days(from, today)
        val visits = window.filterIndexed { i, _ -> i % 3 == 0 && i <= 28 }
        // the next-day check alternates 2 and 3 with the day of the calendar, visit or not: the visit makes no difference
        val fatigue = days(seriesFrom, today).associateWith { d -> if (d.toEpochDay() % 2L == 0L) 3 else 2 }

        val patterns = EnergyPatterns.of(world(from, moments = visits.map { moment(it) }, checkDays = window, fatigue = fatigue))

        assertThat(patterns.cards.all { it.strength == Strength.CLEAR }).describedAs("every card is CLEAR").isTrue()
        assertThat(patterns.card(visit)).describedAs("no difference, no card").isNull()
        assertThat(patterns.progress.map { it.item }).describedAs("it reached 5, so it is no progress either").doesNotContain(visit)
    }

    @Test
    fun `progress counts the logging days with the item from its first day, at most 5 items, the largest first`() {
        val from = today.minusDays(30)
        val window = days(from, today)
        val fatigue = days(seriesFrom, today).associateWith { 2 }
        // REST on 1 day, WALK (own) on 3, NAP on 2, VISIT on 2, GROCERIES on 4, THERAPY on 1: six items, the five largest show
        val moments = window.take(1).map { moment(it, FixedCategory.REST) } +
            window.take(3).map { moment(it, null, own = 1) } +
            window.take(2).map { moment(it, FixedCategory.NAP) } +
            window.take(2).map { moment(it, FixedCategory.VISIT) } +
            window.take(4).map { moment(it, FixedCategory.GROCERIES) } +
            window.take(1).map { moment(it, FixedCategory.THERAPY) }
        val walk = OwnCategory(1, "Wandelen", CategoryIcon.WALK, archived = false)

        val patterns = EnergyPatterns.of(world(from, moments = moments, own = listOf(walk), checkDays = window.take(10), fatigue = fatigue))

        assertThat(patterns.progress.map { it.sampleSize }).isEqualTo(listOf(4, 3, 2, 2, 1))
        assertThat(patterns.progress).hasSize(5)
        val single = EnergyPatterns.of(world(from, moments = listOf(moment(window[0], FixedCategory.REST)), checkDays = window.take(3), fatigue = emptyMap()))
        assertThat(single.progress).describedAs("a first logged day is already progress, whatever the baselines").containsExactly(PatternProgress(EnergyItem(ItemKind.CATEGORY, "REST", null), 1))
    }

    @Test
    fun `the day's lowest is the minimum inside 08-00 to 20-00, not the tail of the night`() {
        val date = today.minusDays(1)
        fun pt(hhmm: String, level: Int) = CurvePoint(Instant.parse("${date}T$hhmm:00Z"), level)
        val covered = listOf("08:00", "10:00", "12:00", "14:00", "16:00", "18:00", "20:00").map { pt(it, 60) } + pt("15:00", 31)

        assertThat(DayLowest.of(covered + pt("00:10", 4) + pt("23:50", 5), date, java.time.ZoneOffset.UTC)).isEqualTo(31)
        assertThat(DayLowest.pointOf(covered + pt("00:10", 4), date, java.time.ZoneOffset.UTC)?.at).isEqualTo(Instant.parse("${date}T15:00:00Z"))
    }

    @Test
    fun `the day's lowest says nothing of a day with a hole, for instance a watch on the charger`() {
        val date = today.minusDays(1)
        fun pt(hhmm: String, level: Int) = CurvePoint(Instant.parse("${date}T$hhmm:00Z"), level)

        val charger = listOf("12:00", "14:00", "16:00", "18:00", "20:00").map { pt(it, 40) }

        assertThat(DayLowest.of(charger, date, java.time.ZoneOffset.UTC)).describedAs("nothing between 08:00 and 12:00").isNull()
        assertThat(DayLowest.of(listOf("08:00", "10:00", "12:00", "14:00", "16:00").map { pt(it, 40) }, date, java.time.ZoneOffset.UTC)).describedAs("nothing after 16:00").isNull()
    }

    @Test
    fun `a card needs 5 WITH and 5 WITHOUT days with the metric and progress lists the nearest items`() {
        val from = today.minusDays(30)
        val window = days(from, today)
        fun worldWith(visitCount: Int, withoutCount: Int): PatternsWorld {
            val visits = window.take(visitCount * 2).filterIndexed { i, _ -> i % 2 == 0 }
            val logged = (window.take(visitCount * 2 + withoutCount)).toSet()
            val fatigue = days(seriesFrom, today).associateWith { d -> if (d.minusDays(1) in visits) 4 else 2 }
            return world(from, moments = visits.map { moment(it) }, checkDays = logged, fatigue = fatigue)
        }

        val four = EnergyPatterns.of(worldWith(4, 20))
        val five = EnergyPatterns.of(worldWith(5, 20))

        assertThat(four.card(visit)).describedAs("4 WITH days are not enough").isNull()
        assertThat(four.progress.single { it.item == visit }.sampleSize).isEqualTo(4)
        assertThat(five.card(visit)).describedAs("5 WITH days are").isNotNull()
        assertThat(five.progress.map { it.item }).doesNotContain(visit)
    }

    @Test
    fun `the 5 WITHOUT side counts too`() {
        val from = today.minusDays(30)
        val window = days(from, today)
        // 10 visit days (every second day of the first 20), and only 4 other logged days (the days after them are the visits' neighbours: not logged).
        val visits = window.take(20).filterIndexed { i, _ -> i % 2 == 0 }
        val logged = visits.toSet() + window.drop(20).take(4)
        val fatigue = days(seriesFrom, today).associateWith { d -> if (d.minusDays(1) in visits) 4 else 2 }

        val world = world(from, moments = visits.map { moment(it) }, checkDays = logged, fatigue = fatigue)
        val patterns = EnergyPatterns.of(world)

        assertThat(sets(world).getValue(visit).without).hasSize(4)
        assertThat(patterns.card(visit)).describedAs("only 4 WITHOUT days").isNull()
    }

    @Test
    fun `a day without a log says nothing about no visit - WITHOUT is only from logging days`() {
        // The same visit world plus Garmin naps on days the person logged nothing: those days are neither WITH nor WITHOUT for any item.
        val nonLogging = days(today.minusDays(50), today.minusDays(35)) // inside the 56 days, before the first moment or check
        val base = visitWorld()
        val w = world(
            today.minusDays(55), moments = base.moments.map { it.moment }, checkDays = base.checkDates, fatigue = base.fatigue,
            events = nonLogging.map { event(it, "NAP", 1800, 6) },
        )

        val logging = sets(w).getValue(visit).let { it.with + it.without }
        assertThat(logging).describedAs("exactly the days with a moment or a check").hasSize(31)
        assertThat(logging).doesNotContainAnyElementsOf(nonLogging)
        val nap = sets(w).getValue(EnergyItem(ItemKind.GARMIN, "GARMIN_NAP", null))
        assertThat(nap.with).describedAs("Garmin naps on days nothing was logged are not WITH days").isEmpty()
        assertThat(nap.without).doesNotContainAnyElementsOf(nonLogging)
    }

    @Test
    fun `Garmin naps count as an item without logging`() {
        val patterns = EnergyPatterns.of(visitWorld(onlyGarmin = true))

        val nap = EnergyItem(ItemKind.GARMIN, "GARMIN_NAP", null)
        val card = checkNotNull(patterns.card(nap))
        assertThat(card.headline.metric).isEqualTo(EnergyMetric.FATIGUE_NEXT)
        assertThat(card.headline.valence).isEqualTo(Valence.WORSE)
        assertThat(card.strength).isEqualTo(Strength.CLEAR)
        assertThat(patterns.card(visit)).describedAs("no moment was logged").isNull()
    }

    @Test
    fun `the Garmin items use the thresholds of ADR 0010 section 5`() {
        val from = today.minusDays(10)
        val window = days(from, today)
        val events = listOf(
            event(window[0], "NAP", 600, null), // 10 min: counts
            event(window[1], "NAP", 599, null), // too short
            event(window[2], "RECOVERY", 1200, 2), // counts
            event(window[3], "RECOVERY", 1200, 1), // impact too low
            event(window[4], "RECOVERY", 1199, 5), // too short
            event(window[5], "STRESS", 900, -3), // counts
            event(window[6], "STRESS", 900, -2), // impact not low enough
            event(window[7], "STRESS", 899, -9), // too short
            event(window[8], "NAP", null, 5), // no duration reported
        )

        val w = world(from, checkDays = window, events = events, workouts = setOf(window[9]))

        fun with(code: String) = sets(w).getValue(EnergyItem(ItemKind.GARMIN, code, null)).with
        assertThat(with("GARMIN_NAP")).containsExactly(window[0])
        assertThat(with("GARMIN_RELAX")).containsExactly(window[2])
        assertThat(with("GARMIN_STRESS")).containsExactly(window[5])
        assertThat(with("WORKOUT")).containsExactly(window[9])
    }

    @Test
    fun `an archived own category keeps its card`() {
        val from = today.minusDays(30)
        val window = days(from, today)
        val visits = window.filterIndexed { i, _ -> i % 4 == 0 && i <= 28 }
        val fatigue = days(seriesFrom, today).associateWith { d -> if (d.minusDays(1) in visits) 4 else 2 }
        val walking = OwnCategory(3, "Wandelen", CategoryIcon.WALK, archived = true)

        val patterns = EnergyPatterns.of(
            world(from, moments = visits.map { moment(it, category = null, own = 3) }, own = listOf(walking), checkDays = window, fatigue = fatigue),
        )

        val card = checkNotNull(patterns.card(EnergyItem(ItemKind.OWN, null, 3)))
        assertThat(card.strength).isEqualTo(Strength.CLEAR)
    }

    @Test
    fun `a journal item gets a card from journal-only days, on the days from the first journal entry`() {
        val from = today.minusDays(30)
        val window = days(from, today)
        val sauna = window.filterIndexed { i, _ -> i % 4 == 0 && i <= 28 }
        val fatigue = days(seriesFrom, today).associateWith { d -> if (d.minusDays(1) in sauna) 4 else 2 }

        // Only the check days around count as logging days; the sauna days themselves carry a journal entry only.
        val checkDays = window.filter { it !in sauna }
        val w = world(from, checkDays = checkDays, fatigue = fatigue, journal = sauna.map { entry(it, JournalItem.SAUNA) })
        val patterns = EnergyPatterns.of(w)

        val item = EnergyItem(ItemKind.JOURNAL, "SAUNA", null)
        val sets = sets(w).getValue(item)
        assertThat(sets.with).containsExactlyInAnyOrderElementsOf(sauna)
        assertThat(sets.without).doesNotContainAnyElementsOf(sauna)
        assertThat(sets(w).getValue(visit).with + sets(w).getValue(visit).without).describedAs("a journal-only day is no logging day of a category").doesNotContainAnyElementsOf(sauna)
        assertThat(patterns.card(item)).isNotNull()
        assertThat(sets(w).keys.filter { it.kind == ItemKind.JOURNAL }).describedAs("only journal items the person used").containsExactly(item)
    }

    @Test
    fun `moment effects need three readings per item and show the rounded mean`() {
        val from = today.minusDays(30)
        val window = days(from, today)
        val visits = window.take(4).mapIndexed { i, d -> moment(d, key = i) }
        val naps = window.take(3).mapIndexed { i, d -> moment(d, FixedCategory.NAP, key = i) }
        val effects = mapOf<UUID, MomentEffect?>(
            visits[0].id to MomentEffect(50, 40, -10, -4, -6),
            visits[1].id to MomentEffect(50, 40, -10, -4, -7), // mean of -6, -7, -9 = -7.33 -> -7
            visits[2].id to MomentEffect(50, 38, -12, -3, -9),
            visits[3].id to MomentEffect(50, 49, -1, null, null), // no usual drop: counts for nothing
            naps[0].id to MomentEffect(50, 40, -10, -4, -6),
            naps[1].id to MomentEffect(50, 40, -10, -4, -6),
            naps[2].id to null, // only two readings
        )

        val patterns = EnergyPatterns.of(world(from, moments = visits + naps, checkDays = window, effects = effects))

        assertThat(patterns.momentEffects).containsExactly(MomentEffectMean(visit, -7, 3))
    }

    // ------------------------------------------------------------------------------------------------ EB7 property

    private class Built(val world: PatternsWorld, val logging: Set<LocalDate>, val journalDays: Set<LocalDate>)

    private fun randomWorld(r: Random): Built {
        val from = today.minusDays(r.nextLong(20, 56))
        val window = days(from, today)
        val moments = mutableListOf<EnergyMoment>()
        val own = (1L..3L).map { OwnCategory(it, "own$it", CategoryIcon.STAR, archived = r.nextBoolean()) }
        for (d in window) {
            if (r.nextInt(100) < 45) {
                repeat(r.nextInt(1, 3)) { k ->
                    moments += if (r.nextInt(3) == 0) moment(d, null, own[r.nextInt(own.size)].id, k) else moment(d, FixedCategory.entries[r.nextInt(FixedCategory.entries.size)], null, k)
                }
            }
        }
        val checkDays = window.filter { r.nextInt(100) < 55 }
        val visitDays = moments.filter { it.category == FixedCategory.VISIT }.map { it.localDate }.toSet()
        val fatigue = days(seriesFrom, today).filter { it < from || it in checkDays }.associateWith { d ->
            val base = r.nextInt(1, 4)
            if (d.minusDays(1) in visitDays) minOf(5, base + 2) else base
        }
        val overLimit = fatigue.keys.filter { r.nextInt(100) < 50 }.associateWith { r.nextInt(2) }
        val wake = days(seriesFrom, today).filter { r.nextInt(100) < 85 }.associateWith { d -> 60 + r.nextInt(20) - (if (d.minusDays(1) in visitDays) 12 else 0) }
        val lowest = days(seriesFrom, today.minusDays(1)).filter { r.nextInt(100) < 65 }.associateWith { 10 + r.nextInt(40) }
        val journalDays = window.filter { r.nextInt(100) < 15 }.toSet()
        val journal = journalDays.flatMap { d -> JournalItem.entries.filter { r.nextInt(100) < 25 }.map { entry(d, it) } }
        val events = window.filter { r.nextInt(100) < 40 }.map { d ->
            val type = listOf("NAP", "RECOVERY", "STRESS", "SLEEP", "ACTIVITY")[r.nextInt(5)]
            event(d, type, listOf(null, 500L, 700L, 1000L, 1300L)[r.nextInt(5)], listOf(null, -5, -3, 0, 2, 6)[r.nextInt(6)])
        }
        val workouts = window.filter { r.nextInt(100) < 20 }.toSet()
        // battery days over the whole series range (the earlier history too); a part's score by date, with a visit effect, and an over-limit answer on some
        val batteryDays = days(seriesFrom, today).filter { r.nextInt(100) < 80 }.toSet()
        fun score(d: LocalDate, hit: Boolean): Int? = if (r.nextInt(100) < 92) maxOf(0, listOf(50, 75, 100)[r.nextInt(3)] - (if (hit) 50 else 0)) else null
        val scores = mapOf(
            Battery.BODY to batteryDays.mapNotNull { d -> score(d, d.minusDays(1) in visitDays || d.minusDays(1) in workouts)?.let { d to it } }.toMap(),
            Battery.FEELING to batteryDays.mapNotNull { d -> score(d, false)?.let { d to it } }.toMap(),
            Battery.MIND to batteryDays.mapNotNull { d -> score(d, d in visitDays)?.let { d to it } }.toMap(),
        )
        val batteryOver = batteryDays.filter { r.nextInt(100) < 50 }.associateWith { r.nextInt(2) }
        val w = PatternsWorld(
            today, from, moments.map { MomentWithEffect(it, null) }, own, checkDays.toSet(), fatigue, overLimit, wake, lowest, journal, events, workouts,
            null, batteryDays, scores, batteryOver,
        )
        return Built(w, (moments.map { it.localDate } + checkDays + batteryDays.filter { it >= from }).toSet(), journal.map { it.date }.toSet())
    }

    private val items = FixedCategory.entries.map { EnergyItem(ItemKind.CATEGORY, it.name, null) } +
        (1L..3L).map { EnergyItem(ItemKind.OWN, null, it) } + JournalItem.entries.map { EnergyItem(ItemKind.JOURNAL, it.name, null) } +
        GarminItem.entries.map { EnergyItem(ItemKind.GARMIN, it.name, null) }

    /** The day sets of section 10.2 written out in the test: what each item's WITH days and its allowed base days are. */
    private fun oracleSets(b: Built, item: EnergyItem): Pair<Set<LocalDate>, Set<LocalDate>> {
        val w = b.world
        val inWindow = { d: LocalDate -> d >= w.from && d <= w.today }
        val withDays = when (item.kind) {
            ItemKind.CATEGORY -> w.moments.filter { it.moment.category?.name == item.code }.map { it.moment.localDate }
            ItemKind.OWN -> w.moments.filter { it.moment.ownCategory == item.ownCategory }.map { it.moment.localDate }
            ItemKind.JOURNAL -> w.journal.filter { it.item.name == item.code }.map { it.date }
            ItemKind.GARMIN -> when (item.code) {
                "WORKOUT" -> w.workoutDates.toList()
                "GARMIN_NAP" -> w.garminEvents.filter { it.type == "NAP" && (it.durationSeconds ?: 0) >= 600 }.map { it.date }
                "GARMIN_RELAX" -> w.garminEvents.filter { it.type == "RECOVERY" && (it.durationSeconds ?: 0) >= 1200 && (it.impact ?: -99) >= 2 }.map { it.date }
                else -> w.garminEvents.filter { it.type == "STRESS" && (it.durationSeconds ?: 0) >= 900 && (it.impact ?: 99) <= -3 }.map { it.date }
            }
        }.filter(inWindow).toSet()
        val base = if (item.kind == ItemKind.JOURNAL) {
            val start = b.journalDays.minOrNull()
            if (start == null) emptySet() else (b.logging + b.journalDays).filter { it >= start }.toSet()
        } else {
            b.logging
        }
        return withDays.filter { it in base }.toSet() to (base - withDays)
    }

    /** The ADR 0010 card arithmetic (`EffectStats`, `EffectSeries.observationOf`) on the oracle's sets: the headline of one item, or null. */
    private fun engineHeadline(b: Built, with: Set<LocalDate>, without: Set<LocalDate>): Triple<EnergyMetric, Double, Double>? {
        val w = b.world
        // ADR 0035 section 6.1 written out: the over-limit answer of a battery day wins where the day row exists, else the old check's
        val over = w.overLimit.filterKeys { it !in w.batteryDays } + w.batteryOverLimit
        fun part(p: Battery) = w.batteryScores.getValue(p)
        val series = mapOf(
            EnergyMetric.BODY_NEXT to part(Battery.BODY), EnergyMetric.FEELING_NEXT to part(Battery.FEELING), EnergyMetric.MIND_NEXT to part(Battery.MIND),
            EnergyMetric.BB_WAKE_NEXT to w.bodyBatteryAtWake, EnergyMetric.OVER_LIMIT_NEXT to over, EnergyMetric.FATIGUE_NEXT to w.fatigue,
            EnergyMetric.LOWEST_SAME to w.lowest,
            EnergyMetric.BODY_SAME to part(Battery.BODY), EnergyMetric.FEELING_SAME to part(Battery.FEELING), EnergyMetric.MIND_SAME to part(Battery.MIND),
            EnergyMetric.FATIGUE_SAME to w.fatigue,
        )
        fun stats(metric: EnergyMetric, group: Set<LocalDate>): EffectStats.Stats {
            val present = group.filter { if (metric.sameDay) it <= w.today.minusDays(1) else it.plusDays(1) <= w.today }
                .mapNotNull { EffectSeries.observationOf(series.getValue(metric), if (metric.sameDay) it else it.plusDays(1), metric.fallbackMargin) }
            return EffectStats.aggregate(present)
        }
        var best: Triple<EnergyMetric, Double, Double>? = null
        for (m in EnergyMetric.entries) {
            val a = stats(m, with)
            val c = stats(m, without)
            val za = a.meanZ ?: continue
            val zc = c.meanZ ?: continue
            val sd = za - zc
            if (best == null || abs(sd) > abs(best.third)) best = Triple(m, (a.delta ?: 0.0) - (c.delta ?: 0.0), sd)
        }
        return best?.let { Triple(it.first, Rounding.round(it.second, 1), Rounding.round(it.third, 1)) }
    }

    @Test
    fun `EB7 over seeded worlds WITH and WITHOUT are disjoint subsets of the logging days, no card is OK below 5 of 5, and the cards equal the engine on the same sets`() {
        val random = Random(34)
        var okCards = 0
        var worldsWithJournalOnlyDays = 0
        var worldsWithProgress = 0
        var worldsWithArchivedOwn = 0
        var worldsWithGarminWith = 0
        var suppressedSmall = 0
        var batteryCards = 0
        var worldsWithBatteryOnlyDays = 0
        repeat(120) {
            val b = randomWorld(random)
            val batteryOnly = b.world.batteryDays.filter { it >= b.world.from } - b.world.checkDates - b.world.moments.map { it.moment.localDate }.toSet()
            if (batteryOnly.isNotEmpty()) worldsWithBatteryOnlyDays++
            val patterns = EnergyPatterns.of(b.world)
            val daySets = EnergyPatterns.daySetsOf(b.world)
            val workoutSets = daySets.getValue(EnergyItem(ItemKind.GARMIN, "WORKOUT", null))
            assertThat(workoutSets.with + workoutSets.without).describedAs("the engine's base days include every battery-only day").containsAll(batteryOnly)
            val qualifying = mutableMapOf<EnergyItem, Int>() // items without a card and 1..4 WITH days: the progress rows

            assertThat(patterns.loggingDays).isEqualTo(b.logging.size)
            assertThat(patterns.since).isEqualTo(b.logging.minOrNull())
            if ((b.journalDays - b.logging).isNotEmpty()) worldsWithJournalOnlyDays++
            if (b.world.ownCategories.any { it.archived } && b.world.moments.any { m -> b.world.ownCategories.any { it.archived && it.id == m.moment.ownCategory } }) worldsWithArchivedOwn++
            if (patterns.progress.isNotEmpty()) worldsWithProgress++

            for (item in items) {
                val (with, without) = oracleSets(b, item)
                val sets = daySets[item]
                if (item.kind == ItemKind.JOURNAL && with.isEmpty()) {
                    assertThat(sets).describedAs("journal items the person never used have no card: $item").isNull()
                    continue
                }
                val got = checkNotNull(sets) { "no day sets for $item" }
                assertThat(got.with).describedAs("WITH of $item").isEqualTo(with)
                assertThat(got.without).describedAs("WITHOUT of $item").isEqualTo(without)
                assertThat(got.with intersect got.without).describedAs("disjoint").isEmpty()
                val base = if (item.kind == ItemKind.JOURNAL) b.logging + b.journalDays else b.logging
                assertThat(base).describedAs("subsets of the logging days: $item").containsAll(got.with + got.without)
                if (item.kind == ItemKind.GARMIN && with.isNotEmpty()) worldsWithGarminWith++

                val expected = engineHeadline(b, with, without)
                val card = patterns.card(item)
                if (expected == null) {
                    assertThat(card).describedAs("no usable metric, no card: $item").isNull()
                    if (with.size in 1..4) qualifying[item] = with.size
                } else if (!EffectStats.isClear(expected.third)) {
                    assertThat(card).describedAs("D15: a SMALL result is no card: $item").isNull()
                    suppressedSmall++
                } else {
                    val c = checkNotNull(card) { "the engine gives $item a card" }
                    assertThat(c.headline.metric).isEqualTo(expected.first)
                    assertThat(c.headline.delta).isEqualTo(expected.second)
                    assertThat(c.headline.effectSd).isEqualTo(expected.third)
                    assertThat(c.strength).isEqualTo(Strength.CLEAR)
                    assertThat(c.headline.valence).isEqualTo(EffectStats.valence(expected.first.betterWhenUp, expected.third))
                    assertThat(c.withDays).describedAs("5 WITH minimum").isGreaterThanOrEqualTo(5)
                    assertThat(c.withoutDays).describedAs("5 WITHOUT minimum").isGreaterThanOrEqualTo(5)
                    assertThat(c.sampleSize).isEqualTo(minOf(c.withDays, c.withoutDays))
                    okCards++
                    if (expected.first.name.startsWith("BODY") || expected.first.name.startsWith("FEELING") || expected.first.name.startsWith("MIND")) batteryCards++
                }
            }
            // ranking: inside the CLEAR cards |effectSd| descending, then sampleSize descending
            val rankKey = { c: EnergyPatternCard -> Pair(-abs(c.headline.effectSd), -c.sampleSize) }
            val sortedKeys = patterns.cards.map(rankKey).sortedWith(compareBy({ it.first }, { it.second }))
            assertThat(patterns.cards.map(rankKey)).isEqualTo(sortedKeys)
            // progress (D15): the items without a card with 1..4 logging days WITH them, at most 5, largest first
            assertThat(patterns.progress.size).isLessThanOrEqualTo(5)
            assertThat(patterns.progress.map { it.sampleSize }).isSortedAccordingTo(compareByDescending<Int> { it })
            for (row in patterns.progress) assertThat(qualifying[row.item]).describedAs("progress row ${row.item}").isEqualTo(row.sampleSize)
            assertThat(patterns.progress.size).describedAs("all qualifying items, or the 5 largest").isEqualTo(minOf(5, qualifying.size))
            assertThat(patterns.progress.map { it.item } intersect patterns.cards.map { it.item }.toSet()).isEmpty()
        }
        assertThat(okCards).describedAs("non-vacuity: cards occur").isGreaterThan(20)
        assertThat(worldsWithJournalOnlyDays).describedAs("non-vacuity: journal-only days occur").isGreaterThan(20)
        assertThat(worldsWithProgress).describedAs("non-vacuity: progress rows occur").isGreaterThan(20)
        assertThat(suppressedSmall).describedAs("non-vacuity: SMALL results occur and are not shown").isGreaterThan(10)
        assertThat(worldsWithArchivedOwn).describedAs("non-vacuity: archived own categories with moments occur").isGreaterThan(20)
        assertThat(worldsWithGarminWith).describedAs("non-vacuity: Garmin items with WITH days occur").isGreaterThan(50)
        assertThat(worldsWithBatteryOnlyDays).describedAs("non-vacuity: days with only a battery day occur").isGreaterThan(50)
        assertThat(batteryCards).describedAs("non-vacuity: cards headlined by a part's score occur").isGreaterThan(5)
    }

    // ------------------------------------------------------------------------------------------------ ADR 0035 section 6 (BT3)

    @Test
    fun `eight visit days with Lichaam 25 the next day and 23 other days with 75 give a clear worse BODY_NEXT card`() {
        val world = batteryVisitWorld()
        val patterns = EnergyPatterns.of(world)

        val card = checkNotNull(patterns.card(visit))
        assertThat(card.strength).isEqualTo(Strength.CLEAR)
        assertThat(card.headline.metric).isEqualTo(EnergyMetric.BODY_NEXT)
        assertThat(card.headline.valence).isEqualTo(Valence.WORSE)
        assertThat(card.headline.effectSd).isLessThanOrEqualTo(-0.5)
        assertThat(card.withDays).isEqualTo(8)
        assertThat(card.withoutDays).describedAs("today has no next day yet").isEqualTo(22)
        assertThat(patterns.loggingDays).describedAs("battery days are logging days").isEqualTo(31)
        assertThat(patterns.since).isEqualTo(today.minusDays(30))
        assertThat(sets(world).getValue(visit).with).hasSize(8)
        assertThat(sets(world).getValue(visit).without).hasSize(23)
    }

    @Test
    fun `the same-day metric reads the score of the day itself`() {
        val from = today.minusDays(30)
        val window = days(from, today)
        val visits = window.filterIndexed { i, _ -> i % 4 == 0 && i <= 28 }
        val score = days(seriesFrom, today).associateWith { d -> if (d in visits) 25 else 75 }

        val patterns = EnergyPatterns.of(world(from, moments = visits.map { moment(it) }, batteryDays = window, scores = mapOf(Battery.MIND to score)))

        val card = checkNotNull(patterns.card(visit))
        assertThat(card.headline.metric).isEqualTo(EnergyMetric.MIND_SAME)
        assertThat(card.headline.valence).isEqualTo(Valence.WORSE)
    }

    @Test
    fun `a battery day alone makes a logging day, an old check or a moment too`() {
        val from = today.minusDays(30)
        val window = days(from, today)

        val patterns = EnergyPatterns.of(
            world(from, moments = listOf(moment(window[0])), checkDays = listOf(window[1]), batteryDays = listOf(window[2], window[3], window[0], today.minusDays(40))),
        )

        assertThat(patterns.loggingDays).describedAs("moment, check, two battery days; the battery day outside the window is not counted").isEqualTo(4)
    }

    @Test
    fun `a retiring fatigue card disappears once its checks leave the window`() {
        // The 56-day window is today-55 .. today. Old checks end 41 days ago; five visits start on the window's first day (D + 1 inside the window: five
        // readable WITH days). One day later every old check, visit and reading moves one day back: the first visit is on day 57 back, outside the window.
        fun oldChecksWorld(shift: Long): PatternsWorld {
            val from = today.minusDays(55)
            val visits = (0L until 5L).map { today.minusDays(55 + shift).plusDays(2 * it) }
            val block = days(today.minusDays(60 + shift), today.minusDays(41 + shift))
            val fatigue = block.associateWith { d -> if (d.minusDays(1) in visits) 4 else 2 }
            return world(from, moments = visits.map { moment(it) }, checkDays = block, fatigue = fatigue, batteryDays = days(from, today))
        }

        val inside = EnergyPatterns.of(oldChecksWorld(0))
        val card = checkNotNull(inside.card(visit))
        assertThat(card.headline.metric).describedAs("the old checks are readable inside the window").isEqualTo(EnergyMetric.FATIGUE_NEXT)
        assertThat(card.withDays).isEqualTo(5)

        val gone = EnergyPatterns.of(oldChecksWorld(1))
        assertThat(gone.card(visit)).describedAs("one day later the first visit is outside the window: 4 WITH days, no card").isNull()
        assertThat(gone.cards.map { it.headline.metric }).doesNotContain(EnergyMetric.FATIGUE_NEXT, EnergyMetric.FATIGUE_SAME)

        // and with the old checks wholly older than the window, no fatigue card can be built at all
        val old = visitWorld()
        val outside = old.fatigue.filterKeys { it < old.from }
        val none = EnergyPatterns.of(
            world(old.from, moments = old.moments.map { it.moment }, checkDays = outside.keys, fatigue = outside, batteryDays = days(old.from, today)),
        )
        assertThat(none.cards).isEmpty()
    }

    @Test
    fun `a battery day with no over-limit answer does not fall back to the old check`() {
        val from = today.minusDays(30)
        val window = days(from, today)
        val visits = window.filterIndexed { i, _ -> i % 4 == 0 && i <= 28 }
        val all = days(seriesFrom, today)
        val checkOver = all.associateWith { d -> if (d.minusDays(1) in visits) 1 else 0 }

        // the day rows exist (the person answered a statement) but over-limit is null: no battery value, and the check's "yes" must not count either
        val rowsWithoutAnswer = EnergyPatterns.of(
            world(from, moments = visits.map { moment(it) }, checkDays = window, overLimit = checkOver, batteryDays = window, batteryOverLimit = emptyMap()),
        )

        assertThat(rowsWithoutAnswer.cards.map { it.headline.metric }).doesNotContain(EnergyMetric.OVER_LIMIT_NEXT)
        assertThat(rowsWithoutAnswer.card(visit)).isNull()
    }

    @Test
    fun `over-limit comes from the battery day when both exist`() {
        val from = today.minusDays(30)
        val window = days(from, today)
        val visits = window.filterIndexed { i, _ -> i % 4 == 0 && i <= 28 }
        val all = days(seriesFrom, today)
        // the old check says "over the limit" the day after a visit; the battery day of the same dates says "no" every day
        val checkOver = all.associateWith { d -> if (d.minusDays(1) in visits) 1 else 0 }
        val batteryNo = all.associateWith { 0 }

        val both = EnergyPatterns.of(
            world(from, moments = visits.map { moment(it) }, checkDays = window, overLimit = checkOver, batteryDays = window, batteryOverLimit = batteryNo),
        )
        val checkOnly = EnergyPatterns.of(world(from, moments = visits.map { moment(it) }, checkDays = window, overLimit = checkOver))

        assertThat(checkNotNull(checkOnly.card(visit)).headline.metric).describedAs("without a battery day the old answer counts").isEqualTo(EnergyMetric.OVER_LIMIT_NEXT)
        assertThat(both.card(visit)).describedAs("the battery day's 'no' replaces the check's 'yes'").isNull()
    }

    @Test
    fun `a battery metric uses the fixed margin 25 until the 28-day spread is valid`() {
        for (m in listOf(EnergyMetric.BODY_NEXT, EnergyMetric.FEELING_NEXT, EnergyMetric.MIND_NEXT, EnergyMetric.BODY_SAME, EnergyMetric.FEELING_SAME, EnergyMetric.MIND_SAME)) {
            assertThat(m.fallbackMargin).describedAs("$m").isEqualTo(25.0)
            assertThat(m.betterWhenUp).describedAs("$m: higher is fuller").isTrue()
        }
        // ten earlier days of 50, then 75: fewer than 14 days, no valid spread: one answer step is the yardstick, z = 1
        val short = (1..10).associate { today.minusDays(it.toLong()) to 50 } + (today to 75)
        val fixed = checkNotNull(EffectSeries.observationOf(short, today, EnergyMetric.BODY_NEXT.fallbackMargin))
        assertThat(fixed.margin).isEqualTo(25.0)
        assertThat(fixed.z).isEqualTo(1.0)
        // twenty earlier days alternating 40 and 60: a valid spread, which wins
        val long = (1..20).associate { today.minusDays(it.toLong()) to if (it % 2 == 0) 40 else 60 } + (today to 75)
        assertThat(checkNotNull(EffectSeries.observationOf(long, today, EnergyMetric.BODY_NEXT.fallbackMargin)).margin).isNotEqualTo(25.0)
    }

    @Test
    fun `the metrics come in the order of ADR 0035 section 6`() {
        assertThat(EnergyMetric.entries.map { it.name }).containsExactly(
            "BODY_NEXT", "FEELING_NEXT", "MIND_NEXT", "BB_WAKE_NEXT", "OVER_LIMIT_NEXT", "FATIGUE_NEXT", "LOWEST_SAME",
            "BODY_SAME", "FEELING_SAME", "MIND_SAME", "FATIGUE_SAME",
        )
    }
}
