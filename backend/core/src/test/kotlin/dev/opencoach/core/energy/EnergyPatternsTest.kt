package dev.opencoach.core.energy

import dev.opencoach.core.dashboard.Rounding
import dev.opencoach.core.effect.EffectSeries
import dev.opencoach.core.effect.EffectStats
import dev.opencoach.core.effect.Strength
import dev.opencoach.core.effect.Valence
import dev.opencoach.core.journal.EntrySource
import dev.opencoach.core.journal.JournalEntry
import dev.opencoach.core.journal.JournalItem
import dev.opencoach.core.journal.port.StoredBbEvent
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.time.Instant
import java.time.LocalDate
import java.util.UUID
import kotlin.math.abs
import kotlin.math.sqrt
import kotlin.random.Random

/** ADR 0034 section 10.2 and EB7: what goes with what, from logging days only, on the ADR 0010 engine's arithmetic. */
class EnergyPatternsTest {
    private val today = LocalDate.parse("2026-12-07")
    private val seriesFrom = today.minusDays(84)

    private fun days(from: LocalDate, to: LocalDate): List<LocalDate> = generateSequence(from) { it.plusDays(1) }.takeWhile { !it.isAfter(to) }.toList()

    private fun moment(date: LocalDate, category: FixedCategory? = FixedCategory.VISIT, own: Long? = null, key: Int = 0, asked: Boolean = false) = EnergyMoment(
        UUID.nameUUIDFromBytes("$date/$category/$own/$key".toByteArray()), category, own, date.atTime(10, 0).toInstant(java.time.ZoneOffset.UTC), date, null,
        if (asked) UUID.nameUUIDFromBytes("question/$date/$category/$own/$key".toByteArray()) else null,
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
    private fun visitWorld(extraEvents: List<StoredBbEvent> = emptyList(), onlyGarmin: Boolean = false, asked: Boolean = false): PatternsWorld {
        val from = today.minusDays(30)
        val window = days(from, today)
        val visits = window.filterIndexed { i, _ -> i % 4 == 0 && i <= 28 }
        val fatigue = days(seriesFrom, today).associateWith { d -> if (d.minusDays(1) in visits) 4 else 2 }
        return world(
            from,
            moments = if (onlyGarmin) emptyList() else visits.map { moment(it, asked = asked) },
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
    fun `a moment effect needs five dates with a reading and shows the rounded mean`() {
        val from = today.minusDays(30)
        val window = days(from, today)
        val visits = window.take(6).mapIndexed { i, d -> moment(d, key = i) }
        val naps = window.take(5).mapIndexed { i, d -> moment(d, FixedCategory.NAP, key = i) }
        val effects = visits.zip(listOf(-6, -7, -9, -7, -8)).associate { (m, extra) -> m.id to MomentEffect(50, 40, -10, -4, extra) as MomentEffect? } + // -7.4 -> -7
            (visits[5].id to MomentEffect(50, 49, -1, null, null)) + // no usual drop: counts for nothing
            naps.zip(listOf(-6, -7, -9, -7)).associate { (m, extra) -> m.id to MomentEffect(50, 40, -10, -4, extra) as MomentEffect? } +
            (naps[4].id to null) // only four dates

        val patterns = EnergyPatterns.of(world(from, moments = visits + naps, checkDays = window, effects = effects))

        assertThat(patterns.momentEffects).containsExactly(MomentEffectMean(visit, -7, 5))
    }

    // ------------------------------------------------------------------------------------------------ ADR 0034 section 19.10: the bar of the moment effects

    /** The moment effects of a visit with these extras, a list per date (from the first day of the window on). */
    private fun effectsOf(vararg perDate: List<Int>): List<MomentEffectMean> {
        val from = today.minusDays(30)
        val window = days(from, today)
        val rows = perDate.flatMapIndexed { day, extras -> extras.mapIndexed { k, extra -> moment(window[day], key = k) to extra } }
        val effects = rows.associate { (m, extra) -> m.id to MomentEffect(50, 40, -10, -4, extra) as MomentEffect? }
        return EnergyPatterns.of(world(from, moments = rows.map { it.first }, checkDays = window, effects = effects)).momentEffects
    }

    @Test
    fun `five moments on one day are one proof, so a moment effect needs five dates and not five moments`() {
        assertThat(effectsOf(listOf(-6, -7, -9, -7, -8))).isEmpty()
        assertThat(effectsOf(listOf(-6), listOf(-7), listOf(-9), listOf(-7, -8))).describedAs("five moments on four dates").isEmpty()
    }

    @Test
    fun `the numbers of a moment effect stay those of the moments, also when a date holds more than one`() {
        // per date -6, -7, -9, -7 and the mean of -8, -10, -12: -10; over the seven moments -59 / 7 = -8.4
        assertThat(effectsOf(listOf(-6), listOf(-7), listOf(-9), listOf(-7), listOf(-8, -10, -12))).containsExactly(MomentEffectMean(visit, -8, 7))
    }

    @Test
    fun `a mean of one is not worth a sentence, however sure it is, and a mean that rounds to two is`() {
        // 1.4 over ten dates with a spread of 0.5: ratio 8.6; 1.5 with the same spread rounds to 2
        assertThat(effectsOf(*List(10) { listOf(if (it < 6) 1 else 2) }.toTypedArray())).describedAs("1.4 shows 1").isEmpty()
        assertThat(effectsOf(*List(10) { listOf(if (it < 5) 1 else 2) }.toTypedArray())).containsExactly(MomentEffectMean(visit, 2, 10))
    }

    @Test
    fun `a moment effect that chance explains is not listed, however large its mean`() {
        // mean -8 with a spread of 14 over six dates: ratio 1.4 where T(5) is 5.7
        assertThat(effectsOf(listOf(-20), listOf(6), listOf(-22), listOf(8), listOf(-18), listOf(-2))).isEmpty()
    }

    @Test
    fun `five equal readings have no spread and are no proof`() {
        assertThat(effectsOf(listOf(-6), listOf(-6), listOf(-6), listOf(-6), listOf(-6))).isEmpty()
    }

    @Test
    fun `a mean per date to the other side than the shown mean proves nothing`() {
        // 29 dates at -3 or -4 and one date with 40 moments of +9: the mean per date is -3.1, the mean over the moments +3.8
        val dates = List(29) { listOf(if (it % 2 == 0) -3 else -4) }
        val pulled = effectsOf(*dates.toTypedArray(), List(40) { 9 })
        val without = effectsOf(*dates.toTypedArray())

        assertThat(without).describedAs("the dates alone are a clear fall").containsExactly(MomentEffectMean(visit, -3, 29))
        assertThat(pulled).describedAs("shown +4, proven below 0").isEmpty()
    }

    // ------------------------------------------------------------------------------------------------ ADR 0034 section 20.7: an asked moment was found because energy moved

    private val restItem = EnergyItem(ItemKind.CATEGORY, "REST", null)

    @Test
    fun `an asked moment is left out of the moment effects, of n and of the mean`() {
        val from = today.minusDays(30)
        val window = days(from, today)
        val own = window.take(5).mapIndexed { i, d -> moment(d, key = i) }
        val asked = window.drop(5).take(2).mapIndexed { i, d -> moment(d, key = i, asked = true) }
        val effects = own.zip(listOf(-6, -7, -9, -7, -8)).associate { (m, extra) -> m.id to MomentEffect(50, 40, -10, -4, extra) as MomentEffect? } +
            asked.associate { it.id to MomentEffect(50, 70, 20, 0, 20) as MomentEffect? }

        val patterns = EnergyPatterns.of(world(from, moments = own + asked, checkDays = window, effects = effects))

        assertThat(patterns.momentEffects).describedAs("the mean of -6 to -9, never of the two 20s").containsExactly(MomentEffectMean(visit, -7, 5))
    }

    @Test
    fun `an item with only four moments of the person and three asked ones has no moment effect`() {
        val from = today.minusDays(30)
        val window = days(from, today)
        val own = window.take(4).mapIndexed { i, d -> moment(d, key = i) }
        val asked = window.drop(4).take(3).mapIndexed { i, d -> moment(d, key = i, asked = true) }
        val effects = (own + asked).withIndex().associate { (i, m) -> m.id to MomentEffect(50, 40, -10, -4, -6 - i % 3) as MomentEffect? }

        assertThat(EnergyPatterns.of(world(from, moments = own + asked, checkDays = window, effects = effects)).momentEffects).isEmpty()
    }

    /**
     * 20 days of "Rust" the person logged and 20 other days with only a fall, in pairs of days (20 rows of each); the day's lowest is 60 on a Rust day and 20 on a
     * fall day, 40 or so before. [askedFalls]: the fall's moment answers an Energie question (the person did not log it).
     */
    private fun fallWorld(askedFalls: Boolean): Triple<PatternsWorld, List<LocalDate>, List<LocalDate>> {
        val from = today.minusDays(40)
        val pairs = days(from, today.minusDays(1)).chunked(2)
        val restDays = pairs.filterIndexed { i, _ -> i % 2 == 0 }.flatten()
        val fallDays = pairs.filterIndexed { i, _ -> i % 2 == 1 }.flatten()
        val lowest = days(seriesFrom, today.minusDays(1)).associateWith { d ->
            when (d) {
                in restDays -> 60 + d.dayOfMonth % 3
                in fallDays -> 20 + d.dayOfMonth % 3
                else -> 40 + d.dayOfMonth % 4
            }
        }
        val moments = restDays.map { moment(it, FixedCategory.REST) } + fallDays.map { moment(it, FixedCategory.VISIT, asked = askedFalls) }
        return Triple(world(from, moments = moments, lowest = lowest), restDays, fallDays)
    }

    @Test
    fun `20 days of Rust logged and 20 days with only an answered fall give no LOWEST_SAME card, as the fall days are no logging days there`() {
        val (world, restDays, fallDays) = fallWorld(askedFalls = true)

        val patterns = EnergyPatterns.of(world)

        assertThat(patterns.cards.filter { it.headline.metric == EnergyMetric.LOWEST_SAME }).isEmpty()
        val lowest = EnergyPatterns.lowestSameSetsOf(world).getValue(restItem)
        assertThat(lowest.with).containsExactlyInAnyOrderElementsOf(restDays)
        assertThat(lowest.without).describedAs("no fall day stands on the without side").isEmpty()
        assertThat(EnergyPatterns.daySetsOf(world).getValue(restItem).without).describedAs("every other metric keeps them as logging days").containsExactlyInAnyOrderElementsOf(fallDays)
        assertThat(patterns.lookbackLoggingDays).describedAs("the count of logging days is the old one").isEqualTo(40)
    }

    @Test
    fun `the same world with falls the person logged gives a LOWEST_SAME card for Rust`() {
        val (world, _, _) = fallWorld(askedFalls = false)

        val card = checkNotNull(EnergyPatterns.of(world).card(restItem))

        assertThat(card.headline.metric).isEqualTo(EnergyMetric.LOWEST_SAME)
    }

    @Test
    fun `a date whose moments of an item are all asked is left out of both groups of that item for LOWEST_SAME`() {
        val from = today.minusDays(10)
        val window = days(from, today)
        val x = window[2]
        val y = window[3]
        val other = window[5]
        val moments = listOf(
            moment(x, FixedCategory.VISIT, asked = true), moment(x, FixedCategory.REST), // x: every visit asked, a rest of the person
            moment(y, FixedCategory.VISIT, key = 0, asked = true), moment(y, FixedCategory.VISIT, key = 1), // y: a visit of the person too
            moment(other, FixedCategory.NAP),
        )

        val sets = EnergyPatterns.lowestSameSetsOf(world(from, moments = moments))

        assertThat(sets.getValue(visit).with).containsExactly(y)
        assertThat(sets.getValue(visit).without).describedAs("x is left out of both").containsExactly(other)
        assertThat(sets.getValue(restItem).with).containsExactly(x)
        assertThat(sets.getValue(restItem).without).containsExactlyInAnyOrder(y, other)
    }

    @Test
    fun `a check or a battery day makes a logging day of LOWEST_SAME also where the moment is asked`() {
        val from = today.minusDays(10)
        val window = days(from, today)

        val sets = EnergyPatterns.lowestSameSetsOf(
            world(from, moments = listOf(moment(window[1], asked = true), moment(window[2], asked = true), moment(window[3], FixedCategory.REST)), checkDays = listOf(window[1]), batteryDays = listOf(window[2])),
        )

        assertThat(sets.getValue(restItem).without).describedAs("the days with a check and a battery day count, as before").containsExactlyInAnyOrder(window[1], window[2])
    }

    @Test
    fun `the other metrics keep asked moments as they were`() {
        val logged = EnergyPatterns.of(visitWorld())
        val asked = EnergyPatterns.of(visitWorld(asked = true))

        assertThat(asked.card(visit)).isEqualTo(logged.card(visit))
        assertThat(asked.card(visit)).isNotNull()
        assertThat(asked.loggingDays).isEqualTo(logged.loggingDays)
    }

    // ------------------------------------------------------------------------------------------------ EB7 property

    /** [loggingLowest]: the logging days of `LOWEST_SAME` (ADR 0034 section 20.7), the old [logging] without the days that only hold asked moments. */
    private class Built(val world: PatternsWorld, val logging: Set<LocalDate>, val journalDays: Set<LocalDate>, val loggingLowest: Set<LocalDate>)

    private fun randomWorld(r: Random): Built {
        val from = today.minusDays(r.nextLong(20, 182))
        val far = today.minusDays(210) // the series reach 28 days before the longest window (26 weeks, ADR 0034 section 19.3)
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
        val fatigue = days(far, today).filter { it < from || it in checkDays }.associateWith { d ->
            val base = r.nextInt(1, 4)
            if (d.minusDays(1) in visitDays) minOf(5, base + 2) else base
        }
        val overLimit = fatigue.keys.filter { r.nextInt(100) < 50 }.associateWith { r.nextInt(2) }
        val wake = days(far, today).filter { r.nextInt(100) < 85 }.associateWith { d -> 60 + r.nextInt(20) - (if (d.minusDays(1) in visitDays) 12 else 0) }
        val lowest = days(far, today.minusDays(1)).filter { r.nextInt(100) < 65 }.associateWith { 10 + r.nextInt(40) }
        val journalDays = window.filter { r.nextInt(100) < 15 }.toSet()
        val journal = journalDays.flatMap { d -> JournalItem.entries.filter { r.nextInt(100) < 25 }.map { entry(d, it) } }
        val events = window.filter { r.nextInt(100) < 40 }.map { d ->
            val type = listOf("NAP", "RECOVERY", "STRESS", "SLEEP", "ACTIVITY")[r.nextInt(5)]
            event(d, type, listOf(null, 500L, 700L, 1000L, 1300L)[r.nextInt(5)], listOf(null, -5, -3, 0, 2, 6)[r.nextInt(6)])
        }
        val workouts = window.filter { r.nextInt(100) < 20 }.toSet()
        // battery days over the whole series range (the earlier history too); a part's score by date, with a visit effect, and an over-limit answer on some
        val batteryDays = days(far, today).filter { r.nextInt(100) < 80 }.toSet()
        fun score(d: LocalDate, hit: Boolean): Int? = if (r.nextInt(100) < 92) maxOf(0, listOf(50, 75, 100)[r.nextInt(3)] - (if (hit) 50 else 0)) else null
        val scores = mapOf(
            Battery.BODY to batteryDays.mapNotNull { d -> score(d, d.minusDays(1) in visitDays || d.minusDays(1) in workouts)?.let { d to it } }.toMap(),
            Battery.FEELING to batteryDays.mapNotNull { d -> score(d, false)?.let { d to it } }.toMap(),
            Battery.MIND to batteryDays.mapNotNull { d -> score(d, d in visitDays)?.let { d to it } }.toMap(),
        )
        val batteryOver = batteryDays.filter { r.nextInt(100) < 50 }.associateWith { r.nextInt(2) }
        // ADR 0034 section 20.7: some moments answer a question, and most moments have an effect. A stream of its own, so the worlds of the other metrics stay what they were.
        val flagRandom = Random(from.toEpochDay() * 31 + moments.size)
        val flagged = moments.map { m -> if (flagRandom.nextInt(100) < 30) m.copy(question = UUID(flagRandom.nextLong(), flagRandom.nextLong())) else m }
        // a visit and the first own category really move the line, the rest is chance (ADR 0034 section 19.10)
        fun trueEffect(m: EnergyMoment) = if (m.category == FixedCategory.VISIT) -18 else if (m.ownCategory == 1L) 15 else 0
        val effects = flagged.associate { m -> m.id to (if (flagRandom.nextInt(100) < 70) MomentEffect(50, 40, -10, -4, trueEffect(m) + flagRandom.nextInt(-15, 16)) else null) }
        val w = PatternsWorld(
            today, from, flagged.map { MomentWithEffect(it, effects[it.id]) }, own, checkDays.toSet(), fatigue, overLimit, wake, lowest, journal, events, workouts,
            null, batteryDays, scores, batteryOver,
        )
        val loggingLowest = (flagged.filter { !it.asked }.map { it.localDate } + checkDays + batteryDays.filter { it >= from }).toSet()
        return Built(w, (moments.map { it.localDate } + checkDays + batteryDays.filter { it >= from }).toSet(), journal.map { it.date }.toSet(), loggingLowest)
    }

    private val items = FixedCategory.entries.map { EnergyItem(ItemKind.CATEGORY, it.name, null) } +
        (1L..3L).map { EnergyItem(ItemKind.OWN, null, it) } + JournalItem.entries.map { EnergyItem(ItemKind.JOURNAL, it.name, null) } +
        GarminItem.entries.map { EnergyItem(ItemKind.GARMIN, it.name, null) }

    /** The day sets of section 10.2 written out in the test: what each item's WITH days and its allowed base days are. */
    private fun oracleSets(b: Built, item: EnergyItem): Pair<Set<LocalDate>, Set<LocalDate>> {
        val withDays = oracleWithDays(b, item)
        val base = if (item.kind == ItemKind.JOURNAL) {
            val start = b.journalDays.minOrNull()
            if (start == null) emptySet() else (b.logging + b.journalDays).filter { it >= start }.toSet()
        } else {
            b.logging
        }
        return withDays.filter { it in base }.toSet() to (base - withDays)
    }

    /**
     * ADR 0034 section 20.7 written out: `LOWEST_SAME` reads the logging days without the days that hold only asked moments, and leaves out of both groups of an
     * item the dates whose moments of that item are all asked.
     */
    private fun oracleLowestSets(b: Built, item: EnergyItem): Pair<Set<LocalDate>, Set<LocalDate>> {
        val withDays = oracleWithDays(b, item)
        val base = if (item.kind == ItemKind.JOURNAL) {
            val start = b.journalDays.minOrNull()
            if (start == null) emptySet() else (b.loggingLowest + b.journalDays).filter { it >= start }.toSet()
        } else {
            b.loggingLowest
        }
        return (withDays - oracleAllAsked(b, item)).filter { it in base }.toSet() to (base - withDays)
    }

    /** The dates that hold moments of the item, all of them asked. */
    private fun oracleAllAsked(b: Built, item: EnergyItem): Set<LocalDate> {
        val moments = when (item.kind) {
            ItemKind.CATEGORY -> b.world.moments.filter { it.moment.category?.name == item.code }
            ItemKind.OWN -> b.world.moments.filter { it.moment.ownCategory == item.ownCategory }
            else -> emptyList()
        }.map { it.moment }
        return moments.map { it.localDate }.toSet().filter { d -> moments.filter { it.localDate == d }.all { it.question != null } }.toSet()
    }

    private fun oracleWithDays(b: Built, item: EnergyItem): Set<LocalDate> {
        val w = b.world
        val inWindow = { d: LocalDate -> d >= w.from && d <= w.today }
        return when (item.kind) {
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
    }

    /** One observation of the ADR 0010 arithmetic (`EffectSeries.observationOf`) on [date], the item's date: its z and its delta. */
    private class Rd(val date: LocalDate, val z: Double, val delta: Double)

    /** The ADR 0010 observations of one metric on the oracle's day set (`EffectSeries.observationOf`, the ADR 0010 eligibility), in date order. */
    private fun readings(b: Built, metric: EnergyMetric, group: Set<LocalDate>): List<Rd> {
        val w = b.world
        // ADR 0035 section 6.1 written out: the over-limit answer of a battery day wins where the day row exists, else the old check's
        val over = w.overLimit.filterKeys { it !in w.batteryDays } + w.batteryOverLimit
        fun part(p: Battery) = w.batteryScores[p].orEmpty()
        val series = mapOf(
            EnergyMetric.BODY_NEXT to part(Battery.BODY), EnergyMetric.FEELING_NEXT to part(Battery.FEELING), EnergyMetric.MIND_NEXT to part(Battery.MIND),
            EnergyMetric.BB_WAKE_NEXT to w.bodyBatteryAtWake, EnergyMetric.OVER_LIMIT_NEXT to over, EnergyMetric.FATIGUE_NEXT to w.fatigue,
            EnergyMetric.LOWEST_SAME to w.lowest,
            EnergyMetric.BODY_SAME to part(Battery.BODY), EnergyMetric.FEELING_SAME to part(Battery.FEELING), EnergyMetric.MIND_SAME to part(Battery.MIND),
            EnergyMetric.FATIGUE_SAME to w.fatigue,
        )
        return group.sorted().filter { if (metric.sameDay) it <= w.today.minusDays(1) else it.plusDays(1) <= w.today }.mapNotNull { date ->
            EffectSeries.observationOf(series.getValue(metric), if (metric.sameDay) date else date.plusDays(1), metric.fallbackMargin)?.let { Rd(date, it.z, it.delta) }
        }
    }

    private enum class Band { UNUSABLE, STRUCTURE_FAILS, BELOW, BETWEEN, ABOVE }

    /** [d] is the unrounded mean z WITH minus WITHOUT, [deltaDiff] the same of the deltas, [ratio] |d| / se. */
    private class Judged(val metric: EnergyMetric, val band: Band, val d: Double, val deltaDiff: Double, val ratio: Double)

    /** The published two-sided 0.2% values of Student's t (ADR 0034 section 19.1). */
    private val tTable = mapOf(8 to 4.501, 10 to 4.144, 20 to 3.552, 30 to 3.385, 60 to 3.232, 120 to 3.160)

    /** The lowest ratio that may pass: the table value at the next tabulated df at or above (3.090 above 120), minus 0.02. */
    private fun lowBar(df: Int): Double = (tTable.keys.sorted().firstOrNull { it >= df }?.let { tTable.getValue(it) } ?: 3.090) - 0.02

    /** The ratio from which a metric always passes: the table value at the next tabulated df at or below, plus 0.02. */
    private fun highBar(df: Int): Double = tTable.getValue(tTable.keys.sorted().last { it <= df }) + 0.02

    /**
     * The chance bar of ADR 0034 section 19.1 written out for the oracle, with its own stretches and the table band instead of the production formula: a metric
     * below [lowBar] never passes, one from [highBar] (and the other conditions) always does, in between nothing is claimed.
     */
    private fun judge(metric: EnergyMetric, with: List<Rd>, without: List<Rd>): Judged {
        if (with.size < 5 || without.size < 5) return Judged(metric, Band.UNUSABLE, 0.0, 0.0, 0.0)
        val n1 = with.size.toDouble()
        val n2 = without.size.toDouble()
        val m1 = with.sumOf { it.z } / n1
        val m2 = without.sumOf { it.z } / n2
        val d = m1 - m2
        val deltaDiff = with.sumOf { it.delta } / n1 - without.sumOf { it.delta } / n2
        // the rows of one group in date order: a group change starts a row
        val rows = mutableListOf<Pair<Boolean, MutableList<Double>>>()
        for ((isWith, r) in (with.map { true to it } + without.map { false to it }).sortedBy { it.second.date }) {
            if (rows.lastOrNull()?.first != isWith) rows += isWith to mutableListOf()
            rows.last().second += r.z
        }
        val g1 = rows.count { it.first }
        val g2 = rows.count { !it.first }
        val pooled = sqrt((with.sumOf { (it.z - m1) * (it.z - m1) } + without.sumOf { (it.z - m2) * (it.z - m2) }) / (n1 + n2 - 2))
        val se1 = pooled * sqrt(1 / n1 + 1 / n2)
        val rowsWith = rows.filter { it.first }.map { it.second }
        val rowsWithout = rows.filter { !it.first }.map { it.second }
        fun variance(groupRows: List<List<Double>>, mean: Double, n: Double): Double =
            groupRows.size.toDouble() / (groupRows.size - 1) * groupRows.sumOf { row -> val dev = row.sumOf { it - mean }; dev * dev } / (n * n)
        val se = maxOf(se1, sqrt(variance(rowsWith, m1, n1) + variance(rowsWithout, m2, n2)))
        if (g1 < 5 || g2 < 5 || abs(d) < 0.45 || !(se > 1e-9)) return Judged(metric, Band.STRUCTURE_FAILS, d, deltaDiff, 0.0)
        val ratio = abs(d) / se
        val df = g1 + g2 - 2
        val band = if (ratio < lowBar(df)) Band.BELOW else if (ratio >= highBar(df)) Band.ABOVE else Band.BETWEEN
        return Judged(metric, band, d, deltaDiff, ratio)
    }

    /** The published values of Student's t at 0.2% for few dates (ADR 0034 section 19.10), where the closed form of the code may lie up to 4% lower. */
    private val fewDatesT = mapOf(4 to 7.173, 5 to 5.893, 6 to 5.208, 7 to 4.785)

    /** ADR 0034 section 19.10 written out: one reading per date from 5 dates, a shown mean of at least 2, the mean per date on the same side and far enough from 0. */
    private fun momentBand(extras: List<Pair<LocalDate, Int>>, shownMean: Int): Band {
        val perDate = extras.map { it.first }.distinct().map { date -> extras.filter { it.first == date }.map { it.second }.average() }
        if (perDate.size < 5 || abs(shownMean) < 2) return Band.BELOW
        val mean = perDate.average()
        if (mean * shownMean <= 0) return Band.BELOW
        val spread = sqrt(perDate.sumOf { (it - mean) * (it - mean) } / (perDate.size - 1))
        if (spread < 1e-9) return Band.BELOW
        val ratio = abs(mean) / (spread / sqrt(perDate.size.toDouble()))
        val df = perDate.size - 1
        val few = fewDatesT[df]
        val low = if (few != null) few * 0.955 else lowBar(df)
        val high = few ?: highBar(df)
        return if (ratio < low) Band.BELOW else if (ratio >= high) Band.ABOVE else Band.BETWEEN
    }

    private fun judgeAll(b: Built, with: Set<LocalDate>, without: Set<LocalDate>, lowestWith: Set<LocalDate>, lowestWithout: Set<LocalDate>): List<Judged> =
        EnergyMetric.entries.map {
            if (it == EnergyMetric.LOWEST_SAME) judge(it, readings(b, it, lowestWith), readings(b, it, lowestWithout)) else judge(it, readings(b, it, with), readings(b, it, without))
        }.filter { it.band != Band.UNUSABLE }

    /** The headline of section 19.2 from the metrics that surely pass: the largest |d|, the first in metric order on a tie. */
    private fun headlineOf(passing: List<Judged>): Judged? {
        var best: Judged? = null
        for (j in passing) if (best == null || abs(j.d) > abs(best.d)) best = j
        return best
    }

    @Test
    fun `EB7 over seeded worlds the sets are disjoint subsets of the logging days and a card exists exactly when the oracle's chance bar is passed`() {
        val random = Random(34)
        var okCards = 0
        var worldsWithJournalOnlyDays = 0
        var worldsWithProgress = 0
        var worldsWithArchivedOwn = 0
        var worldsWithGarminWith = 0
        var batteryCards = 0
        var worldsWithBatteryOnlyDays = 0
        var aboveMetrics = 0
        var belowMetrics = 0
        var betweenMetrics = 0
        var suppressedByStructure = 0
        var suppressedByChance = 0
        var exactHeadlines = 0
        var withFivePlus = 0
        var worldsWithUnclear = 0
        var worldsWithTwoCounts = 0
        var worldsWithAskedOnlyDays = 0
        var lowestSetsDiffer = 0
        var itemsWithAllAskedDates = 0
        var effectsChangedByAsked = 0
        var momentEffectsAbove = 0
        var momentEffectsBelow = 0
        repeat(120) {
            val b = randomWorld(random)
            val batteryOnly = b.world.batteryDays.filter { it >= b.world.from } - b.world.checkDates - b.world.moments.map { it.moment.localDate }.toSet()
            if (batteryOnly.isNotEmpty()) worldsWithBatteryOnlyDays++
            val patterns = EnergyPatterns.of(b.world)
            val daySets = EnergyPatterns.daySetsOf(b.world)
            val lowestSets = EnergyPatterns.lowestSameSetsOf(b.world)
            if ((b.logging - b.loggingLowest).isNotEmpty()) worldsWithAskedOnlyDays++
            // ADR 0034 sections 20.7 and 19.10: the rounded mean over the moments that are not asked and have an extra, listed only when chance is unlikely
            val expectedEffects = mutableMapOf<EnergyItem, Pair<Int, Int>>()
            val shownEffects = patterns.momentEffects.associate { it.item to (it.extraMean to it.n) }
            b.world.moments.filter { it.moment.question == null }.groupBy { m ->
                m.moment.category?.let { EnergyItem(ItemKind.CATEGORY, it.name, null) } ?: EnergyItem(ItemKind.OWN, null, m.moment.ownCategory)
            }.forEach { (item, ms) ->
                val extras = ms.mapNotNull { m -> m.effect?.extra?.let { m.moment.localDate to it } }
                if (extras.isEmpty()) return@forEach
                val shown = Rounding.round(extras.sumOf { it.second }.toDouble() / extras.size, 0).toInt() to extras.size
                if (extras.size >= 3) expectedEffects[item] = shown
                val band = momentBand(extras, shown.first)
                if (item in shownEffects) assertThat(shownEffects[item]).describedAs("the mean and the number of the moments that are not asked").isEqualTo(shown)
                if (band == Band.ABOVE) momentEffectsAbove++
                if (band == Band.BELOW) momentEffectsBelow++
                if (band != Band.BETWEEN) assertThat(item in shownEffects).describedAs("a moment effect exactly when its mean per date passes the bar").isEqualTo(band == Band.ABOVE)
            }
            assertThat(expectedEffects.keys).describedAs("no moment effect without moments that are not asked").containsAll(shownEffects.keys)
            val byItem = b.world.moments.groupBy { m ->
                m.moment.category?.let { EnergyItem(ItemKind.CATEGORY, it.name, null) } ?: EnergyItem(ItemKind.OWN, null, m.moment.ownCategory)
            }
            for ((item, ms) in byItem) {
                val everything = ms.mapNotNull { it.effect?.extra }
                if (everything.size >= 3 && expectedEffects[item] != (Rounding.round(everything.sum().toDouble() / everything.size, 0).toInt() to everything.size)) effectsChangedByAsked++
            }
            val workoutSets = daySets.getValue(EnergyItem(ItemKind.GARMIN, "WORKOUT", null))
            assertThat(workoutSets.with + workoutSets.without).describedAs("the engine's base days include every battery-only day").containsAll(batteryOnly)
            val qualifying = mutableMapOf<EnergyItem, Int>() // items without a card and 1..4 WITH days: the progress rows
            val expectedUnclear = mutableSetOf<EnergyItem>() // items without a card and 5 or more WITH days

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
                // ADR 0034 section 20.7: LOWEST_SAME's own day sets, written out
                val (lowestWith, lowestWithout) = oracleLowestSets(b, item)
                val lowestGot = checkNotNull(lowestSets[item]) { "no LOWEST_SAME day sets for $item" }
                assertThat(lowestGot.with).describedAs("LOWEST_SAME WITH of $item").isEqualTo(lowestWith)
                assertThat(lowestGot.without).describedAs("LOWEST_SAME WITHOUT of $item").isEqualTo(lowestWithout)
                assertThat(lowestWithout intersect (b.logging - b.loggingLowest - b.journalDays)).describedAs("a day with only asked moments is no logging day of LOWEST_SAME: $item").isEmpty()
                if (lowestWithout != without - (b.logging - b.loggingLowest) || lowestWith != with) lowestSetsDiffer++
                if (oracleAllAsked(b, item).any { it in b.loggingLowest }) itemsWithAllAskedDates++

                // ADR 0034 section 19.7 predicate: a card exists exactly when some metric passes the bar; the oracle has its own stretches and the table band
                val judged = judgeAll(b, with, without, lowestWith, lowestWithout)
                val above = judged.filter { it.band == Band.ABOVE }
                val between = judged.filter { it.band == Band.BETWEEN }
                aboveMetrics += above.size
                belowMetrics += judged.count { it.band == Band.BELOW }
                if (between.isNotEmpty()) betweenMetrics += between.size
                if (judged.any { it.band == Band.STRUCTURE_FAILS && abs(it.d) >= 0.45 }) suppressedByStructure++
                if (judged.any { it.band == Band.BELOW }) suppressedByChance++
                val card = patterns.card(item)
                if (above.isNotEmpty()) assertThat(card).describedAs("a metric surely passes, so a card: $item").isNotNull()
                if (card == null) {
                    assertThat(above).describedAs("no card, so no metric surely passes: $item").isEmpty()
                    when {
                        with.size in 1..4 -> qualifying[item] = with.size
                        with.size >= 5 -> expectedUnclear += item
                    }
                } else {
                    assertThat(above + between).describedAs("a card needs a metric that passes or may pass: $item").isNotEmpty()
                    assertThat(card.strength).isEqualTo(Strength.CLEAR)
                    assertThat(card.withDays).describedAs("5 WITH minimum").isGreaterThanOrEqualTo(5)
                    assertThat(card.withoutDays).describedAs("5 WITHOUT minimum").isGreaterThanOrEqualTo(5)
                    assertThat(card.sampleSize).isEqualTo(minOf(card.withDays, card.withoutDays))
                    assertThat(abs(card.headline.effectSd)).describedAs("the shown difference is at least 0.5").isGreaterThanOrEqualTo(0.5)
                    assertThat(card.headline.valence).isEqualTo(EffectStats.valence(card.headline.metric.betterWhenUp, card.headline.effectSd))
                    // for every card: the headline metric may pass, its |d| is at least the largest |d| of the metrics that surely pass, and the numbers are the oracle's
                    val shown = checkNotNull((above + between).singleOrNull { it.metric == card.headline.metric }) { "the headline metric must be in the band: $item" }
                    assertThat(abs(shown.d)).describedAs("the headline has the largest |d| of the passing: $item").isGreaterThanOrEqualTo(above.maxOfOrNull { abs(it.d) } ?: 0.0)
                    assertThat(card.headline.delta).isEqualTo(Rounding.round(shown.deltaDiff, 1))
                    assertThat(card.headline.effectSd).isEqualTo(Rounding.round(shown.d, 1))
                    if (between.isEmpty()) {
                        val head = checkNotNull(headlineOf(above))
                        assertThat(card.headline.metric).describedAs("the passing metric with the largest |d|: $item").isEqualTo(head.metric)
                        assertThat(card.headline.delta).isEqualTo(Rounding.round(head.deltaDiff, 1))
                        assertThat(card.headline.effectSd).isEqualTo(Rounding.round(head.d, 1))
                        exactHeadlines++
                    }
                    okCards++
                    if (card.headline.metric.name.startsWith("BODY") || card.headline.metric.name.startsWith("FEELING") || card.headline.metric.name.startsWith("MIND")) batteryCards++
                }
            }
            assertThat(patterns.unclear).describedAs("unclear: every item without a card and 5 or more logging days WITH it, in catalogue order, never cut off")
                .isEqualTo(items.filter { it in expectedUnclear })
            val everywhere = patterns.cards.map { it.item } + patterns.progress.map { it.item } + patterns.unclear
            assertThat(everywhere).describedAs("no item in two places, or twice").doesNotHaveDuplicates()
            for (item in items) if (item in daySets && daySets.getValue(item).with.size >= 5) {
                assertThat(patterns.cards.any { it.item == item } || item in patterns.unclear).describedAs("5 or more days WITH: a card or unclear: $item").isTrue()
                withFivePlus++
            }
            assertThat(patterns.lookbackLoggingDays).isEqualTo(b.logging.size)
            assertThat(patterns.loggingDays).describedAs("the old meaning: the last 56 days only").isEqualTo(b.logging.count { it >= today.minusDays(55) })
            if (patterns.unclear.isNotEmpty()) worldsWithUnclear++
            if (patterns.loggingDays != patterns.lookbackLoggingDays) worldsWithTwoCounts++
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
        assertThat(aboveMetrics).describedAs("non-vacuity: metrics at or above the high end of the band occur").isGreaterThanOrEqualTo(20)
        assertThat(belowMetrics).describedAs("non-vacuity: metrics below the low end of the band, the rest of the bar holding, occur").isGreaterThanOrEqualTo(20)
        assertThat(exactHeadlines).describedAs("non-vacuity: cards whose headline the oracle decides exactly occur").isGreaterThan(20)
        assertThat(suppressedByChance).describedAs("non-vacuity: items kept from a card by the chance bar occur").isGreaterThan(20)
        assertThat(withFivePlus).describedAs("non-vacuity: items with 5 or more days WITH occur").isGreaterThan(100)
        assertThat(worldsWithUnclear).describedAs("non-vacuity: unclear items occur").isGreaterThan(20)
        assertThat(worldsWithTwoCounts).describedAs("non-vacuity: worlds where the two logging-day counts differ occur").isGreaterThan(20)
        assertThat(worldsWithAskedOnlyDays).describedAs("non-vacuity: worlds with a day that only holds asked moments occur").isGreaterThan(50)
        assertThat(lowestSetsDiffer).describedAs("non-vacuity: items whose LOWEST_SAME sets differ from the general ones occur").isGreaterThan(100)
        assertThat(itemsWithAllAskedDates).describedAs("non-vacuity: items with a date whose moments of it are all asked, on a logging day of LOWEST_SAME, occur").isGreaterThan(20)
        assertThat(effectsChangedByAsked).describedAs("non-vacuity: items whose moment effect would differ if asked moments counted occur").isGreaterThan(10)
        assertThat(momentEffectsAbove).describedAs("non-vacuity: moment effects that surely pass their bar occur").isGreaterThan(20)
        assertThat(momentEffectsBelow).describedAs("non-vacuity: moment effects that surely do not pass occur").isGreaterThan(100)
        println("EB7 band counts: above=$aboveMetrics below=$belowMetrics between=$betweenMetrics byStructure=$suppressedByStructure byChance=$suppressedByChance cards=$okCards exact=$exactHeadlines")
        assertThat(okCards).describedAs("non-vacuity: cards occur").isGreaterThan(20)
        assertThat(worldsWithJournalOnlyDays).describedAs("non-vacuity: journal-only days occur").isGreaterThan(20)
        assertThat(worldsWithProgress).describedAs("non-vacuity: progress rows occur").isGreaterThan(20)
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
        // The world's window here is today-55 .. today (the page's own is 26 weeks; the cut works the same at any `from`). Old checks end 41 days ago; five visits start on the window's first day (D + 1 inside the window: five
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

    // ------------------------------------------------------------------------------------------------ ADR 0034 section 19 (#336)

    private val farFrom = today.minusDays(210)
    private val lookbackFrom = today.minusDays(181)

    /** The next-day check of the 26-week worlds: 2 or 3 by the day (so the 28-day spread is valid), [effect] more the day after an item day. */
    private fun fatigueOf(itemDays: Set<LocalDate>, effect: Int): Map<LocalDate, Int> =
        days(farFrom, today).associateWith { d -> 2 + (d.toEpochDay() % 2).toInt() + (if (d.minusDays(1) in itemDays) effect else 0) }

    private fun longWorld(
        visits: Set<LocalDate>,
        fatigue: Map<LocalDate, Int>,
        wake: Map<LocalDate, Int> = emptyMap(),
        extraMoments: List<EnergyMoment> = emptyList(),
        own: List<OwnCategory> = emptyList(),
        events: List<StoredBbEvent> = emptyList(),
    ): PatternsWorld = world(
        lookbackFrom, moments = visits.sorted().map { moment(it) } + extraMoments, own = own, checkDays = days(lookbackFrom, today), fatigue = fatigue, wake = wake, events = events,
    )

    private fun builtOf(w: PatternsWorld) = Built(w, days(w.from, w.today).toSet(), emptySet(), days(w.from, w.today).toSet())

    @Test
    fun `the metric of the largest difference fails the bar and another metric that passes heads the card`() {
        val window = days(lookbackFrom, today)
        // visits come in pairs of days, 2 of every 6: 61 WITH days in 31 stretches
        val visits = window.filterIndexed { i, _ -> i % 6 < 2 && i < 180 }.toSet()
        // Body Battery at wake is only known for the first 4 pairs: 8 WITH days but 4 stretches, with a drop of 40 the day after
        val wakeUntil = lookbackFrom.plusDays(22)
        val wake = days(farFrom, wakeUntil).associateWith { d -> 70 + (d.toEpochDay() % 3).toInt() - (if (d.minusDays(1) in visits) 40 else 0) }
        val w = longWorld(visits, fatigueOf(visits, effect = 1), wake)
        val b = builtOf(w)

        val patterns = EnergyPatterns.of(w)

        val wakeJudged = judge(EnergyMetric.BB_WAKE_NEXT, readings(b, EnergyMetric.BB_WAKE_NEXT, visits), readings(b, EnergyMetric.BB_WAKE_NEXT, window.toSet() - visits))
        val fatigueJudged = judge(EnergyMetric.FATIGUE_NEXT, readings(b, EnergyMetric.FATIGUE_NEXT, visits), readings(b, EnergyMetric.FATIGUE_NEXT, window.toSet() - visits))
        assertThat(wakeJudged.band).describedAs("4 WITH stretches").isEqualTo(Band.STRUCTURE_FAILS)
        assertThat(abs(wakeJudged.d)).describedAs("the wake metric has the larger difference").isGreaterThan(abs(fatigueJudged.d))
        assertThat(fatigueJudged.band).isEqualTo(Band.ABOVE)
        val card = checkNotNull(patterns.card(visit))
        assertThat(card.headline.metric).isEqualTo(EnergyMetric.FATIGUE_NEXT)
        assertThat(card.headline.valence).isEqualTo(Valence.WORSE)
        assertThat(card.headline.effectSd).describedAs("the smaller difference is the one shown").isLessThan(abs(wakeJudged.d))
        assertThat(card.withDays).isEqualTo(visits.size)
    }

    @Test
    fun `two blocks of 7 days with a big difference give no card and the item is unclear, the same days spread out give a card`() {
        val window = days(lookbackFrom, today)
        val blocks = window.filterIndexed { i, _ -> i in 40..46 || i in 100..106 }.toSet()
        val spread = window.filterIndexed { i, _ -> i % 12 == 3 && i < 170 }.take(14).toSet()
        assertThat(blocks).hasSize(14)
        assertThat(spread).hasSize(14)

        val inBlocks = EnergyPatterns.of(longWorld(blocks, fatigueOf(blocks, effect = 2)))
        val inDays = EnergyPatterns.of(longWorld(spread, fatigueOf(spread, effect = 2)))

        assertThat(inBlocks.card(visit)).describedAs("14 days in 2 stretches").isNull()
        assertThat(inBlocks.unclear).containsExactly(visit)
        assertThat(inBlocks.progress).isEmpty()
        assertThat(inDays.card(visit)).describedAs("14 days in 14 stretches").isNotNull()
        assertThat(inDays.unclear).isEmpty()
    }

    @Test
    fun `a series that never moves gives no card and nothing odd, the item is unclear`() {
        val window = days(lookbackFrom, today)
        val visits = window.filterIndexed { i, _ -> i % 5 == 0 }.toSet()

        val patterns = EnergyPatterns.of(longWorld(visits, days(farFrom, today).associateWith { 3 }))

        assertThat(patterns.cards).isEmpty()
        assertThat(patterns.unclear).containsExactly(visit)
    }

    @Test
    fun `an item with 5 or more logging days and no card is unclear, with 1 to 4 it is progress, never logged it is nowhere`() {
        val window = days(lookbackFrom, today)
        val walking = OwnCategory(2, "Wandelen", CategoryIcon.WALK, archived = true)
        val moments = window.take(6).map { moment(it, FixedCategory.GROCERIES) } +
            window.take(12).map { moment(it, null, own = 2) } +
            window.take(3).map { moment(it, FixedCategory.REST) } +
            window.take(1).map { moment(it, FixedCategory.THERAPY) } +
            window.drop(4).map { moment(it, FixedCategory.VISIT) } // every day but 4: only 4 WITHOUT days, WITHOUT too few
        val nap = window.filterIndexed { i, _ -> i % 25 == 0 }.map { event(it, "NAP", 1800, 6) }
        val w = longWorld(emptySet(), fatigueOf(emptySet(), 0), extraMoments = moments, own = listOf(walking), events = nap)

        val patterns = EnergyPatterns.of(w)

        assertThat(patterns.cards).isEmpty()
        assertThat(patterns.unclear).describedAs("in catalogue order: fixed categories, own, Garmin; a Garmin item too")
            .containsExactly(
                EnergyItem(ItemKind.CATEGORY, "VISIT", null), EnergyItem(ItemKind.CATEGORY, "GROCERIES", null), EnergyItem(ItemKind.OWN, null, 2),
                EnergyItem(ItemKind.GARMIN, "GARMIN_NAP", null),
            )
        assertThat(patterns.progress).containsExactly(
            PatternProgress(EnergyItem(ItemKind.CATEGORY, "REST", null), 3), PatternProgress(EnergyItem(ItemKind.CATEGORY, "THERAPY", null), 1),
        )
        val everywhere = patterns.cards.map { it.item } + patterns.progress.map { it.item } + patterns.unclear
        assertThat(everywhere).doesNotContain(EnergyItem(ItemKind.CATEGORY, "SCREEN", null), EnergyItem(ItemKind.CATEGORY, "NAP", null))
    }

    @Test
    fun `unclear is never cut off while progress stops at 5 rows`() {
        val window = days(lookbackFrom, today)
        val moments = FixedCategory.entries.flatMapIndexed { i, c -> window.take(5 + i).map { moment(it, c) } } + // 5 to 10 days each: all six unclear
            (1L..7L).flatMap { id -> window.take(id.toInt() % 4 + 1).map { moment(it, null, own = id) } } // 7 own categories on 1 to 4 days: progress, cut at 5
        val own = (1L..7L).map { OwnCategory(it, "own$it", CategoryIcon.STAR, archived = false) }

        val patterns = EnergyPatterns.of(longWorld(emptySet(), fatigueOf(emptySet(), 0), extraMoments = moments, own = own))

        assertThat(patterns.unclear).hasSize(6 + (1..7).count { it % 4 + 1 >= 5 })
        assertThat(patterns.progress).hasSize(5)
    }

    @Test
    fun `loggingDays stays the last 56 days while the lookback counts 26 weeks`() {
        val window = days(lookbackFrom, today)
        val w = world(lookbackFrom, moments = listOf(moment(today.minusDays(3)), moment(today.minusDays(56)), moment(today.minusDays(55))), checkDays = listOf(today.minusDays(120), lookbackFrom))

        val patterns = EnergyPatterns.of(w)

        assertThat(window).hasSize(182)
        assertThat(patterns.loggingDays).describedAs("today - 55 counts, today - 56 does not").isEqualTo(2)
        assertThat(patterns.lookbackLoggingDays).isEqualTo(5)
    }

    @Test
    fun `a moment effect is counted from the whole window of 26 weeks`() {
        val effect = MomentEffect(50, 40, -10, -4, -6)
        // day 57 back (today is day 1), day 71, 86, 100 and day 182 count; day 183 does not, whatever it says
        val counted = listOf(56L, 70L, 85L, 99L, 181L).mapIndexed { i, back -> moment(today.minusDays(back), key = i) }
        val tooOld = moment(today.minusDays(182), key = 9)
        val patterns = EnergyPatterns.of(
            world(
                lookbackFrom, moments = counted + tooOld, checkDays = days(lookbackFrom, today),
                effects = counted.withIndex().associate { (i, m) -> m.id to effect.copy(extra = -4 - i) } + (tooOld.id to MomentEffect(50, 0, -50, 0, -50)), // -4 .. -8
            ),
        )

        assertThat(patterns.momentEffects).containsExactly(MomentEffectMean(visit, -6, 5))
    }

    @Test
    fun `the metrics come in the order of ADR 0035 section 6`() {
        assertThat(EnergyMetric.entries.map { it.name }).containsExactly(
            "BODY_NEXT", "FEELING_NEXT", "MIND_NEXT", "BB_WAKE_NEXT", "OVER_LIMIT_NEXT", "FATIGUE_NEXT", "LOWEST_SAME",
            "BODY_SAME", "FEELING_SAME", "MIND_SAME", "FATIGUE_SAME",
        )
    }
}
