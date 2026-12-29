package dev.opencoach.core.energy

import dev.opencoach.core.TEST_USER
import dev.opencoach.core.bodycoach.DirectTransactions
import dev.opencoach.core.energy.port.EnergyDataWipe
import dev.opencoach.core.notify.TestClock
import dev.opencoach.core.onboarding.FakeDisplayRepository
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.temporal.ChronoUnit
import kotlin.random.Random

/**
 * ADR 0035 section 12.10 EB14 "Something small is rare, quiet and allowed". The predicate over any order of answers (today and yesterday, partial, cleared,
 * `{}`), exercise writes (late ones and ones of another device included: the states are drawn without regard to what is stored), switches, wipes and days.
 * The oracle is the test's own record of what it did, with the limits written as numbers (25, 7, 28) and its own score; nothing of [ExerciseRules] is used
 * but the entry points under test. Entry points driven: the answers' save, the exercise PUT, the settings PUT, the wipe and the day's read.
 */
class ExercisesPropertyTest {
    private val u = TEST_USER

    private class Offer(val date: LocalDate, var state: ExerciseState)

    /** What the sequences met, to prove that the predicate was not true by an empty world. */
    private class Seen {
        var exactlySevenAfterOpened = 0
        var exactlyTwentyEightAfterUnopened = 0
        var withdrawn = 0
        var allThreeLowOffered = 0
        var twoAnswersLowAndNotOffered = 0
        var sixAfterOpenedRefused = 0
        var twentySevenAfterUnopenedRefused = 0
        var scoreOf25Offered = 0
        val parts = mutableSetOf<Battery>()
        val states = mutableSetOf<ExerciseState>()
        var neverWithSwitchOff = 0
        var keptWhileNoLongerLow = 0
        var savedBodyEqualsRead = 0
    }

    private fun score(answers: List<Int>): Int = (answers.sum() * 50 + answers.size) / (2 * answers.size)

    private inner class Run(seed: Int, private val seen: Seen) {
        val random = Random(seed)
        val clock = TestClock(Instant.parse("2026-12-01T09:00:00Z"), ZoneOffset.UTC)
        val world = EnergyLogWorld(clock = clock)
        var answers = mutableMapOf<LocalDate, MutableMap<BatteryItem, Int>>()
        var switchOn = true
        var history = mutableListOf<Offer>()
        var previousOfferedOn: LocalDate? = null
        val lastNumber = mutableMapOf<LocalDate, Int>()
        val opened = mutableMapOf<LocalDate, Boolean>()

        /** The offer (date, state) the row held after the step before, null after a wipe or without one: an offer that was not `OFFERED` stays without a wipe. */
        var lastOffer: Pair<LocalDate, ExerciseState>? = null

        fun today(): LocalDate = LocalDate.ofInstant(clock.now, ZoneOffset.UTC)

        fun partItems(date: LocalDate, part: Battery) = BatteryRotation.itemsFor(date).filter { it.battery == part }

        /** The oracle's view of a part of [date]: its answers in the model. */
        fun own(date: LocalDate, part: Battery): List<Int> = partItems(date, part).mapNotNull { answers[date]?.get(it) }

        fun complete(date: LocalDate): Boolean = Battery.entries.all { own(date, it).size >= 2 }

        fun low(date: LocalDate, part: Battery): Boolean = own(date, part).let { it.size == 3 && score(it) <= 25 }

        fun anyLow(date: LocalDate): Boolean = complete(date) && Battery.entries.any { low(date, it) }

        fun row() = world.exerciseRepo.rows[u]

        // ------------------------------------------------------------------------------------------------------------------------ the steps

        fun requestFor(date: LocalDate): Pair<Map<String, Any?>, Patch<Any?>> {
            val sent = mutableMapOf<String, Any?>()
            val parts = Battery.entries.filter { random.nextInt(3) != 0 }
            for (part in parts) {
                val items = partItems(date, part)
                val values: List<Int?> = when (random.nextInt(6)) {
                    0, 1 -> items.map { random.nextInt(2) } // three answers of 0 or 1: a score of 25 or less
                    2 -> random.nextInt(3).let { skip -> items.mapIndexed { i, _ -> if (i == skip) null else random.nextInt(2) } } // two answers: not low
                    3 -> items.map { 2 + random.nextInt(3) }
                    4 -> items.map { if (random.nextInt(4) == 0) null else random.nextInt(5) }
                    else -> items.map { 1 }
                }
                items.zip(values).forEach { (item, value) -> sent[item.name] = value }
            }
            val overLimit: Patch<Any?> = if (random.nextInt(8) == 0) Patch.Value(if (random.nextBoolean()) true else null) else Patch.Absent
            return sent to overLimit
        }

        fun save(date: LocalDate) {
            val before = row()
            val (sent, overLimit) = requestFor(date)
            val body = if (random.nextInt(10) == 0) emptyMap<String, Any?>() else sent
            val result = world.batteries.save(u, date.toString(), BatteryInput(body, if (body.isEmpty()) Patch.Absent else overLimit))
            val model = answers.getOrPut(date) { mutableMapOf() }
            for ((key, value) in body) {
                val item = BatteryItem.valueOf(key)
                if (value == null) model.remove(item) else model[item] = value as Int
            }
            if (date != today()) {
                assertThat(row()).describedAs("a save for yesterday never touches the row").isEqualTo(before)
                assertThat(result.exercise).describedAs("and serves nothing").isNull()
            } else {
                if (body.isEmpty()) assertThat(row()).describedAs("{} does nothing").isEqualTo(before) else noteRefusals(date)
                // today's 200 (also of {}) is what the day's read serves
                assertThat(result.exercise).describedAs("the 200 of the answers and the read of today agree").isEqualTo(serve())
                if (result.exercise != null) seen.savedBodyEqualsRead++
            }
        }

        fun put() {
            val served = serve()
            val onDate = if (random.nextInt(8) == 0) today().minusDays(1) else today()
            val state = if (random.nextInt(15) == 0) "NOPE" else ExerciseState.entries.random(random).name
            val part = if (served != null && random.nextInt(10) < 7) served.part.name else Battery.entries.random(random).name
            val number: Any? = if (random.nextInt(15) == 0) 0 else 1 + random.nextInt(4)
            val result = runCatching { world.exercises.put(u, onDate.toString(), ExerciseInput(state, part, number)) }
            val failure = result.exceptionOrNull()
            if (failure != null) {
                assertThat(failure).isInstanceOfAny(InvalidExerciseException::class.java, ExerciseGoneException::class.java)
                return
            }
            assertThat(onDate).isEqualTo(today())
            val back = result.getOrThrow().exercise
            assertThat(back).describedAs("the 200 and the read agree").isEqualTo(serve())
            if (state == "OPENED" && back?.state == ExerciseState.OPENED) opened[today()] = true
            // the ADR's table: NEVER writes the switch off, and the undo of a NEVER writes it on
            if (state == "NEVER" && served != null && served.state != ExerciseState.NEVER && back?.state == ExerciseState.NEVER) switchOn = false
            if (state == "OFFERED" && served?.state == ExerciseState.NEVER && back?.state == ExerciseState.OFFERED) switchOn = true
        }

        fun toggle() {
            switchOn = random.nextBoolean()
            world.settings.save(u, EnergySettingsPatch(Patch.Absent, Patch.Absent, exercises = Patch.Value(switchOn)))
        }

        /** The wipe goes through the real [EnergyWipeService]; the fake [EnergyDataWipe] deletes what the adapter's list deletes. */
        private val wipeService = EnergyWipeService(
            object : EnergyDataWipe {
                override fun deleteAll(userId: dev.opencoach.core.model.UserId) {
                    for (date in world.batteryRepo.all(userId).keys) world.batteryRepo.deleteDay(userId, date)
                    world.exerciseRepo.rows.remove(userId)
                    world.settingsRepo.rows.remove(userId)
                }
            },
            EnergySwitchOff { },
            DisplayService(FakeDisplayRepository(), { true }, DirectTransactions, clock),
            DirectTransactions,
        )

        fun wipe() {
            wipeService.wipe(u)
            world.settings.acceptConsent(u, EnergyConsent.CURRENT_VERSION)
            lastOffer = null
            answers = mutableMapOf()
            switchOn = true
            history = mutableListOf()
            previousOfferedOn = null
            lastNumber.clear()
            opened.clear()
        }

        fun advance() {
            val days = listOf(1, 1, 1, 2, 3, 5, 6, 6, 7, 7, 7, 8, 13, 14, 27, 27, 28, 28, 28, 29, 35).random(random)
            clock.now = today().plusDays(days.toLong()).atStartOfDay().plusHours(6L + random.nextInt(12)).toInstant(ZoneOffset.UTC)
        }

        fun serve(): ServedExercise? {
            val date = today()
            return world.exercises.serve(u, date, BatteryDay.of(date, world.batteryRepo.find(u, date), editable = true)).exercise
        }

        // ------------------------------------------------------------------------------------------------------------------------ the predicate

        fun observe() {
            val date = today()
            val served = serve()
            if (served != null) {
                // only for a part with three answers and a score of 25 or less in a complete day, with the switch on (or NEVER with it off)
                assertThat(complete(date)).describedAs("served in a complete day").isTrue()
                assertThat(low(date, served.part)).describedAs("served for a low part").isTrue()
                assertThat(if (switchOn) served.state != ExerciseState.NEVER else served.state == ExerciseState.NEVER).describedAs("the switch").isTrue()
                assertThat(row()?.offeredOn).describedAs("only for the offer of today").isEqualTo(date)
                seen.parts += served.part
                seen.states += served.state
                if (!switchOn) seen.neverWithSwitchOff++
                if (served.part == Battery.BODY && Battery.entries.all { low(date, it) }) seen.allThreeLowOffered++
                if (own(date, served.part).let { score(it) } == 25) seen.scoreOf25Offered++
                val last = lastNumber[date]
                if (last != null && last != served.number) assertThat(opened[date]).describedAs("a date serves one number without an OPENED between").isEqualTo(true)
                lastNumber[date] = served.number
                opened[date] = false
            }
            for (other in listOf(date.minusDays(1), date.minusDays(2), date.plusDays(1))) {
                val day = BatteryDay.of(other, world.batteryRepo.find(u, other), editable = false)
                assertThat(world.exercises.serve(u, other, day).exercise).describedAs("another date never serves one").isNull()
            }
            if (complete(date) && !Battery.entries.any { low(date, it) } && Battery.entries.any { part -> own(date, part).let { it.size == 2 && score(it) <= 25 } }) {
                seen.twoAnswersLowAndNotOffered++
                assertThat(served).describedAs("a part with two answers is not low").isNull()
            }
            val kept = lastOffer
            if (kept != null && kept.first == date && kept.second != ExerciseState.OFFERED) {
                // an offer that was opened, put away or never wanted is not taken back by a correction of the answers: only a wipe removes it
                assertThat(row()?.offeredOn).describedAs("an offer that ended ${kept.second} stays").isEqualTo(kept.first)
                if (!anyLow(date)) seen.keptWhileNoLongerLow++
            }
            lastOffer = row()?.offeredOn?.let { it to checkNotNull(row()).state }
            bookkeeping(date)
        }

        /** The spacing: two dates with an offer that was not withdrawn lie at least 7 days apart, 28 when the first ended OFFERED or NOT_NOW. */
        private fun bookkeeping(date: LocalDate) {
            val stored = row()
            val offeredOn = stored?.offeredOn
            if (offeredOn == null) {
                if (previousOfferedOn != null && history.isNotEmpty()) {
                    history.removeAt(history.lastIndex)
                    seen.withdrawn++
                }
                previousOfferedOn = null
                return
            }
            checkNotNull(stored)
            val last = history.lastOrNull()
            if (last != null && last.date == offeredOn) {
                last.state = stored.state
            } else {
                if (last != null) {
                    val required = if (last.state == ExerciseState.OPENED || last.state == ExerciseState.NEVER) 7L else 28L
                    val gap = ChronoUnit.DAYS.between(last.date, offeredOn)
                    assertThat(gap).describedAs("an offer on $offeredOn after one on ${last.date} that ended ${last.state}").isGreaterThanOrEqualTo(required)
                    if (gap == 7L && last.state == ExerciseState.OPENED) seen.exactlySevenAfterOpened++
                    if (gap == 28L && (last.state == ExerciseState.OFFERED || last.state == ExerciseState.NOT_NOW)) seen.exactlyTwentyEightAfterUnopened++
                }
                history += Offer(offeredOn, stored.state)
            }
            previousOfferedOn = offeredOn
            assertThat(offeredOn).describedAs("never an offer in the future").isBeforeOrEqualTo(date)
        }

        /** A day that is complete and low today, with the last offer 6 days (opened) or 27 days (unopened) ago and no offer of today: nothing may be offered. */
        fun noteRefusals(date: LocalDate) {
            val stored = row() ?: return
            val on = stored.offeredOn ?: return
            if (on == date || !anyLow(date) || !switchOn) return
            val gap = ChronoUnit.DAYS.between(on, date)
            if (gap == 6L && (stored.state == ExerciseState.OPENED || stored.state == ExerciseState.NEVER)) seen.sixAfterOpenedRefused++
            if (gap == 27L && (stored.state == ExerciseState.OFFERED || stored.state == ExerciseState.NOT_NOW)) seen.twentySevenAfterUnopenedRefused++
        }

        fun step() {
            when (random.nextInt(100)) {
                in 0..27 -> save(today())
                in 28..36 -> save(today().minusDays(1))
                in 37..55 -> put()
                in 56..62 -> toggle()
                in 63..64 -> wipe()
                in 65..84 -> advance()
                else -> Unit // a read only
            }
            observe()
        }
    }

    @Test
    fun `EB14 something small is rare, quiet and allowed, over any order of answers, writes, switches, wipes and days`() {
        val seen = Seen()
        for (seed in 1..400) {
            val run = Run(seed, seen)
            repeat(160) { run.step() }
        }
        // non-vacuity: what the predicate was true about
        assertThat(seen.exactlySevenAfterOpened).describedAs("an offer exactly 7 days after an opened one").isPositive()
        assertThat(seen.exactlyTwentyEightAfterUnopened).describedAs("an offer exactly 28 days after an unopened one").isPositive()
        assertThat(seen.sixAfterOpenedRefused).describedAs("a low day 6 days after an opened one").isPositive()
        assertThat(seen.twentySevenAfterUnopenedRefused).describedAs("a low day 27 days after an unopened one").isPositive()
        assertThat(seen.withdrawn).describedAs("a withdrawn offer").isPositive()
        assertThat(seen.allThreeLowOffered).describedAs("all three parts low at once").isPositive()
        assertThat(seen.twoAnswersLowAndNotOffered).describedAs("a part with two answers and a low score").isPositive()
        assertThat(seen.scoreOf25Offered).describedAs("a score of exactly 25 is low").isPositive()
        assertThat(seen.parts).describedAs("all three parts").containsExactlyInAnyOrder(*Battery.entries.toTypedArray())
        assertThat(seen.states).describedAs("all four states").containsExactlyInAnyOrder(*ExerciseState.entries.toTypedArray())
        assertThat(seen.neverWithSwitchOff).describedAs("the line with the undo").isPositive()
        assertThat(seen.keptWhileNoLongerLow).describedAs("an offer that was not OFFERED, kept while its day stopped being low").isPositive()
        assertThat(seen.savedBodyEqualsRead).describedAs("a 200 of the answers that served an exercise, and the read agreed").isPositive()
    }

    @Test
    fun `a correction and back gives the same number`() {
        // the safe change of EB14, deterministic: three corrections of a low Lichaam, each time back to the same answers
        val clock = TestClock(Instant.parse("2026-12-07T10:00:00Z"), ZoneOffset.UTC)
        val world = EnergyLogWorld(clock = clock)
        val date = "2026-12-07"
        val items = BatteryRotation.itemsFor(LocalDate.parse(date))
        fun set(part: Battery, value: Int) = world.batteries.save(u, date, BatteryInput(items.filter { it.battery == part }.associate { it.name to value }, Patch.Absent))
        set(Battery.MIND, 3)
        set(Battery.FEELING, 3)
        val first = set(Battery.BODY, 1).exercise
        assertThat(first).isEqualTo(ServedExercise(Battery.BODY, 1, ExerciseState.OFFERED))
        repeat(3) {
            assertThat(set(Battery.BODY, 4).exercise).isNull()
            assertThat(set(Battery.BODY, 1).exercise).isEqualTo(first)
        }
    }
}
