package dev.opencoach.core.energy

import dev.opencoach.core.TEST_USER
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.Clock

/**
 * ADR 0035 section 12: something small at a very low score. The oracle is the ADR's text written out here: the table of section 12.6 (all 16 cells), the
 * rules of section 12.4 and the order of the errors. EB14 over random sequences is [ExercisesPropertyTest].
 */
class ExercisesTest {
    private val u = TEST_USER
    private val today = "2026-12-07"
    private val yesterday = "2026-12-06"

    private fun world(now: String = "2026-12-07T10:00:00Z") = EnergyLogWorld(clock = Clock.fixed(Instant.parse(now), ZoneOffset.UTC))

    /** Saves [values] for the part's statements of [date] (null clears), in the order of the day's mix. */
    private fun answer(world: EnergyLogWorld, date: String, part: Battery, vararg values: Int?): BatteryDay {
        val items = BatteryRotation.itemsFor(LocalDate.parse(date)).filter { it.battery == part }
        return world.batteries.save(u, date, BatteryInput(items.zip(values.toList()).associate { (item, value) -> item.name to value }, Patch.Absent))
    }

    /** A complete day, Lichaam [body] (three answers), the other two parts high. Lichaam last, so that it is the save that makes the day complete. */
    private fun day(world: EnergyLogWorld, date: String, body: List<Int>, feeling: List<Int> = listOf(3, 3, 3), mind: List<Int> = listOf(3, 3, 3)): BatteryDay {
        answer(world, date, Battery.MIND, *mind.toTypedArray())
        answer(world, date, Battery.FEELING, *feeling.toTypedArray())
        return answer(world, date, Battery.BODY, *body.toTypedArray())
    }

    private fun put(world: EnergyLogWorld, state: Any?, part: Any?, number: Any?, date: String = today) =
        world.exercises.put(u, date, ExerciseInput(state, part, number))

    // ---------------------------------------------------------------------------------------------------------------- section 12.6: the table

    @Test
    fun `the table of what a sent state does, all 16 cells`() {
        // stored number 2, sent number 3; written out as the ADR prints it: (the row after, the switch)
        fun row(state: ExerciseState, number: Int = 2) = StoredExercise(LocalDate.parse(today), Battery.BODY, number, state)
        val expected: Map<Pair<ExerciseState, ExerciseState>, Pair<StoredExercise?, Boolean?>> = mapOf(
            (ExerciseState.OPENED to ExerciseState.OFFERED) to (row(ExerciseState.OPENED, 3) to null),
            (ExerciseState.OPENED to ExerciseState.OPENED) to (row(ExerciseState.OPENED, 3) to null),
            (ExerciseState.OPENED to ExerciseState.NOT_NOW) to (row(ExerciseState.OPENED, 3) to null),
            (ExerciseState.OPENED to ExerciseState.NEVER) to (null to null),
            (ExerciseState.NOT_NOW to ExerciseState.OFFERED) to (row(ExerciseState.NOT_NOW) to null),
            (ExerciseState.NOT_NOW to ExerciseState.OPENED) to (null to null),
            (ExerciseState.NOT_NOW to ExerciseState.NOT_NOW) to (null to null),
            (ExerciseState.NOT_NOW to ExerciseState.NEVER) to (null to null),
            (ExerciseState.NEVER to ExerciseState.OFFERED) to (row(ExerciseState.NEVER) to false),
            (ExerciseState.NEVER to ExerciseState.OPENED) to (row(ExerciseState.NEVER) to false),
            (ExerciseState.NEVER to ExerciseState.NOT_NOW) to (row(ExerciseState.NEVER) to false),
            (ExerciseState.NEVER to ExerciseState.NEVER) to (null to null),
            (ExerciseState.OFFERED to ExerciseState.OFFERED) to (null to null),
            (ExerciseState.OFFERED to ExerciseState.OPENED) to (null to null),
            (ExerciseState.OFFERED to ExerciseState.NOT_NOW) to (row(ExerciseState.OFFERED) to null),
            (ExerciseState.OFFERED to ExerciseState.NEVER) to (row(ExerciseState.OFFERED) to true),
        )
        assertThat(expected).hasSize(16)
        for ((cell, outcome) in expected) {
            val (sent, stored) = cell
            val change = ExerciseRules.transition(row(stored), sent, 3)
            assertThat(change.row).describedAs("sent $sent, stored $stored: the row").isEqualTo(outcome.first)
            assertThat(change.switch).describedAs("sent $sent, stored $stored: the switch").isEqualTo(outcome.second)
        }
    }

    // ---------------------------------------------------------------------------------------------------------------- section 12.4: the save

    @Test
    fun `the answer that makes a low day complete stores the offer and serves it, number 1`() {
        val w = world()
        val saved = day(w, today, body = listOf(1, 1, 1))
        assertThat(saved.exercise).isEqualTo(ServedExercise(Battery.BODY, 1, ExerciseState.OFFERED))
        assertThat(w.exerciseRepo.rows[u]).isEqualTo(StoredExercise(LocalDate.parse(today), Battery.BODY, 1, ExerciseState.OFFERED))
    }

    @Test
    fun `a day that is not complete, or a part with two answers, offers nothing`() {
        val w = world()
        answer(w, today, Battery.MIND, 3, 3, 3)
        answer(w, today, Battery.FEELING, 3, 3, 3)
        val twoAnswers = answer(w, today, Battery.BODY, 1, 1, null)
        assertThat(twoAnswers.complete).describedAs("two answers give a score").isTrue()
        assertThat(twoAnswers.scores[Battery.BODY]).isEqualTo(25)
        assertThat(twoAnswers.exercise).describedAs("but it is not low: not all three statements are answered").isNull()
        assertThat(w.exerciseRepo.rows).isEmpty()
        assertThat(day(world(), today, body = listOf(1, 1, 2)).exercise).describedAs("a score of 33").isNull()
    }

    @Test
    fun `the part changes while the offer is OFFERED, the number stays`() {
        val w = world()
        day(w, today, body = listOf(1, 1, 1))
        // Gevoel goes down to 0 while Lichaam stays at 25: the lowest is Gevoel now, and the offer was still OFFERED
        val changed = answer(w, today, Battery.FEELING, 0, 0, 0)
        assertThat(w.exerciseRepo.rows[u]).isEqualTo(StoredExercise(LocalDate.parse(today), Battery.FEELING, 1, ExerciseState.OFFERED))
        assertThat(changed.exercise).isEqualTo(ServedExercise(Battery.FEELING, 1, ExerciseState.OFFERED))
    }

    @Test
    fun `all three low gives Lichaam, else the lowest part, a tie the first of Lichaam Gevoel Hoofd`() {
        assertThat(day(world(), today, body = listOf(1, 1, 1), feeling = listOf(0, 0, 0), mind = listOf(1, 1, 0)).exercise?.part).describedAs("all three low").isEqualTo(Battery.BODY)
        assertThat(day(world(), today, body = listOf(3, 3, 3), feeling = listOf(0, 1, 0), mind = listOf(1, 1, 1)).exercise?.part).describedAs("8 under 25").isEqualTo(Battery.FEELING)
        assertThat(day(world(), today, body = listOf(3, 3, 3), feeling = listOf(1, 1, 1), mind = listOf(1, 1, 1)).exercise?.part).describedAs("a tie").isEqualTo(Battery.FEELING)
        assertThat(day(world(), today, body = listOf(3, 3, 3), feeling = listOf(3, 3, 3), mind = listOf(1, 1, 1)).exercise?.part).isEqualTo(Battery.MIND)
    }

    @Test
    fun `a correction withdraws the offer and the same correction back offers the same number again`() {
        val w = world()
        day(w, today, body = listOf(1, 1, 1))
        val withdrawn = answer(w, today, Battery.BODY, 3, 3, 3)
        assertThat(withdrawn.exercise).isNull()
        assertThat(w.exerciseRepo.rows[u]).isEqualTo(StoredExercise(null, Battery.BODY, 1, ExerciseState.OFFERED))
        val back = answer(w, today, Battery.BODY, 1, 1, 1)
        assertThat(back.exercise).describedAs("withdrawn and offered again with the same number").isEqualTo(ServedExercise(Battery.BODY, 1, ExerciseState.OFFERED))
        assertThat(w.exerciseRepo.rows[u]?.offeredOn).isEqualTo(LocalDate.parse(today))
    }

    @Test
    fun `an answer that is cleared makes the day not complete and withdraws the offer`() {
        val w = world()
        day(w, today, body = listOf(1, 1, 1))
        val cleared = answer(w, today, Battery.BODY, null, null, 1)
        assertThat(cleared.complete).isFalse()
        assertThat(cleared.exercise).isNull()
        assertThat(w.exerciseRepo.rows[u]?.offeredOn).isNull()
    }

    @Test
    fun `the switch off and then a correction withdraws an offer of today that was OFFERED, and offers nothing new`() {
        val w = world()
        day(w, today, body = listOf(1, 1, 1))
        w.settings.save(u, EnergySettingsPatch(Patch.Absent, Patch.Absent, exercises = Patch.Value(false)))
        assertThat(w.exerciseRepo.rows[u]?.offeredOn).describedAs("the row stays").isEqualTo(LocalDate.parse(today))
        answer(w, today, Battery.BODY, 3, 3, 3)
        assertThat(w.exerciseRepo.rows[u]?.offeredOn).describedAs("part chosen again from the new scores: none").isNull()
        val low = answer(w, today, Battery.BODY, 0, 0, 0)
        assertThat(low.exercise).describedAs("the switch is off: nothing is offered").isNull()
        assertThat(w.exerciseRepo.rows[u]?.offeredOn).isNull()
    }

    @Test
    fun `an offer that is OPENED, NOT_NOW or NEVER does not change by a correction`() {
        for ((state, number) in listOf(ExerciseState.OPENED to 2, ExerciseState.NOT_NOW to 1, ExerciseState.NEVER to 1)) {
            val w = world()
            day(w, today, body = listOf(1, 1, 1))
            put(w, state.name, "BODY", number)
            val before = w.exerciseRepo.rows[u]
            answer(w, today, Battery.FEELING, 0, 0, 0)
            answer(w, today, Battery.BODY, 4, 4, 4)
            assertThat(w.exerciseRepo.rows[u]).describedAs("$state").isEqualTo(before)
        }
    }

    @Test
    fun `a save for yesterday never touches the row and never serves one`() {
        val w = world()
        val old = day(w, yesterday, body = listOf(0, 0, 0))
        assertThat(old.exercise).isNull()
        assertThat(w.exerciseRepo.rows).isEmpty()
        day(w, today, body = listOf(1, 1, 1))
        val before = w.exerciseRepo.rows[u]
        val writes = w.exerciseRepo.writes
        val again = answer(w, yesterday, Battery.MIND, 0, 0, 0)
        assertThat(again.exercise).isNull()
        assertThat(w.exerciseRepo.rows[u]).isEqualTo(before)
        assertThat(w.exerciseRepo.writes).isEqualTo(writes)
    }

    @Test
    fun `an empty save does nothing, also on a stored low day`() {
        val w = world()
        w.batteryRepo.upsertDay(u, LocalDate.parse(today), null, w.clock.instant())
        for (part in Battery.entries) for (item in BatteryRotation.itemsFor(LocalDate.parse(today)).filter { it.battery == part }) {
            w.batteryRepo.upsertAnswer(u, LocalDate.parse(today), item, 0, w.clock.instant())
        }
        val saved = w.batteries.save(u, today, BatteryInput(emptyMap<String, Any?>(), Patch.Absent))
        assertThat(w.exerciseRepo.rows).describedAs("{} writes nothing").isEmpty()
        assertThat(saved.exercise).isNull()
        val none = w.batteries.save(u, today, BatteryInput(null, Patch.Absent))
        assertThat(none.exercise).isNull()
        assertThat(w.exerciseRepo.writes).isZero()
    }

    @Test
    fun `a retry of the same answers changes nothing more`() {
        val w = world()
        day(w, today, body = listOf(1, 1, 1))
        put(w, "OPENED", "BODY", 3)
        val writes = w.exerciseRepo.writes
        val retry = answer(w, today, Battery.BODY, 1, 1, 1)
        assertThat(w.exerciseRepo.writes).isEqualTo(writes)
        assertThat(retry.exercise).isEqualTo(ServedExercise(Battery.BODY, 3, ExerciseState.OPENED))
    }

    // ---------------------------------------------------------------------------------------------------------------- section 12.2 and 12.3: when, which

    @Test
    fun `due and the number, with the limits written as numbers`() {
        val d = LocalDate.parse("2026-12-07")
        fun row(offered: LocalDate?, state: ExerciseState, number: Int = 4) = StoredExercise(offered, Battery.BODY, number, state)
        assertThat(ExerciseRules.due(null, d)).isTrue()
        assertThat(ExerciseRules.due(row(null, ExerciseState.OFFERED), d)).describedAs("withdrawn").isTrue()
        for (state in listOf(ExerciseState.OPENED, ExerciseState.NEVER)) {
            assertThat(ExerciseRules.due(row(d.minusDays(6), state), d)).describedAs("$state, 6 days").isFalse()
            assertThat(ExerciseRules.due(row(d.minusDays(7), state), d)).describedAs("$state, 7 days").isTrue()
        }
        for (state in listOf(ExerciseState.OFFERED, ExerciseState.NOT_NOW)) {
            assertThat(ExerciseRules.due(row(d.minusDays(27), state), d)).describedAs("$state, 27 days").isFalse()
            assertThat(ExerciseRules.due(row(d.minusDays(28), state), d)).describedAs("$state, 28 days").isTrue()
        }
        assertThat(ExerciseRules.number(null)).isEqualTo(1)
        assertThat(ExerciseRules.number(row(null, ExerciseState.OFFERED, 3))).describedAs("never seen: the stored number").isEqualTo(3)
        assertThat((1..4).map { ExerciseRules.number(row(d.minusDays(30), ExerciseState.OPENED, it)) }).containsExactly(2, 3, 4, 1)
    }

    @Test
    fun `the limits are the ADR's numbers`() {
        assertThat(ExerciseRules.LOW_SCORE).describedAs("no score between 26 and 32 can occur with three answers: the number itself is pinned").isEqualTo(25)
        assertThat(ExerciseRules.OPENED_DAYS).isEqualTo(7L)
        assertThat(ExerciseRules.UNOPENED_DAYS).isEqualTo(28L)
        assertThat(ExerciseRules.NUMBERS).isEqualTo(4)
    }

    @Test
    fun `a low day exactly 7 days after an opened one, and exactly 28 after an unopened one, has an offer`() {
        for ((state, wait) in listOf("OPENED" to 7L, "NOT_NOW" to 28L, "NEVER" to 7L)) {
            val first = LocalDate.parse(today)
            val w = world()
            day(w, today, body = listOf(1, 1, 1))
            put(w, state, "BODY", 1)
            if (state == "NEVER") w.settings.save(u, EnergySettingsPatch(Patch.Absent, Patch.Absent, exercises = Patch.Value(true)))
            val tooEarly = first.plusDays(wait - 1)
            val w2 = EnergyLogWorld(clock = Clock.fixed(tooEarly.atTime(10, 0).toInstant(ZoneOffset.UTC), ZoneOffset.UTC))
            w2.exerciseRepo.rows[u] = checkNotNull(w.exerciseRepo.rows[u])
            assertThat(day(w2, tooEarly.toString(), body = listOf(1, 1, 1)).exercise).describedAs("$state after ${wait - 1} days").isNull()
            val on = first.plusDays(wait)
            val w3 = EnergyLogWorld(clock = Clock.fixed(on.atTime(10, 0).toInstant(ZoneOffset.UTC), ZoneOffset.UTC))
            w3.exerciseRepo.rows[u] = checkNotNull(w.exerciseRepo.rows[u])
            assertThat(day(w3, on.toString(), body = listOf(1, 1, 1)).exercise).describedAs("$state after $wait days").isNotNull()
        }
    }

    @Test
    fun `the number goes on by one for the next offer, 4 is followed by 1`() {
        val w = world()
        w.exerciseRepo.rows[u] = StoredExercise(LocalDate.parse("2026-11-01"), Battery.MIND, 4, ExerciseState.OFFERED)
        assertThat(day(w, today, body = listOf(1, 1, 1)).exercise).isEqualTo(ServedExercise(Battery.BODY, 1, ExerciseState.OFFERED))
    }

    // ---------------------------------------------------------------------------------------------------------------- section 12.6: the PUT

    @Test
    fun `the errors come in the order consent, date, state, part, number, then gone`() {
        val w = world()
        day(w, today, body = listOf(1, 1, 1))
        fun field(block: () -> Unit): String {
            val thrown = runCatching(block).exceptionOrNull()
            assertThat(thrown).isInstanceOf(InvalidExerciseException::class.java)
            return (thrown as InvalidExerciseException).field
        }
        assertThat(field { put(w, "X", "Y", 9, date = yesterday) }).isEqualTo("date")
        assertThat(field { put(w, "X", "Y", 9, date = "nope") }).isEqualTo("date")
        assertThat(field { put(w, "X", "Y", 9) }).isEqualTo("state")
        assertThat(field { put(w, null, "BODY", 1) }).isEqualTo("state")
        assertThat(field { put(w, "opened", "BODY", 1) }).describedAs("the names are exact").isEqualTo("state")
        assertThat(field { put(w, "OPENED", "Y", 9) }).isEqualTo("part")
        assertThat(field { put(w, "OPENED", null, 1) }).isEqualTo("part")
        for (number in listOf<Any?>(9, 0, 5, -1, "2", 2.0, null, true)) assertThat(field { put(w, "OPENED", "BODY", number) }).describedAs("$number").isEqualTo("number")
        assertThat(field { put(w, "NOT_NOW", "BODY", 9) }).describedAs("the number is read for every state").isEqualTo("number")
        assertThat(field { put(w, "NEVER", "BODY", null) }).isEqualTo("number")
        assertThat(w.exerciseRepo.rows[u]?.state).describedAs("nothing was written").isEqualTo(ExerciseState.OFFERED)
        assertThatThrownBy { put(w, "OPENED", "MIND", 1) }.describedAs("another part").isInstanceOf(ExerciseGoneException::class.java)
        // the consent comes before everything
        w.settingsRepo.rows.remove(u)
        assertThatThrownBy { put(w, "X", "Y", 9, date = yesterday) }.isInstanceOf(EnergyConsentRequiredException::class.java)
    }

    @Test
    fun `GONE when nothing is served, the part differs, the switch went off or the day is no longer low`() {
        val none = world()
        assertThatThrownBy { put(none, "OPENED", "BODY", 1) }.describedAs("nothing offered").isInstanceOf(ExerciseGoneException::class.java)

        val w = world()
        day(w, today, body = listOf(1, 1, 1))
        assertThatThrownBy { put(w, "NOT_NOW", "FEELING", 1) }.isInstanceOf(ExerciseGoneException::class.java)
        w.settings.save(u, EnergySettingsPatch(Patch.Absent, Patch.Absent, exercises = Patch.Value(false)))
        for (state in ExerciseState.entries) assertThatThrownBy { put(w, state.name, "BODY", 1) }.describedAs("switch off, $state").isInstanceOf(ExerciseGoneException::class.java)
        assertThat(w.exerciseRepo.rows[u]?.state).isEqualTo(ExerciseState.OFFERED)

        val stale = world()
        day(stale, today, body = listOf(1, 1, 1))
        stale.batteryRepo.upsertAnswer(u, LocalDate.parse(today), BatteryRotation.itemsFor(LocalDate.parse(today)).first { it.battery == Battery.BODY }, 4, stale.clock.instant())
        stale.batteryRepo.upsertAnswer(u, LocalDate.parse(today), BatteryRotation.itemsFor(LocalDate.parse(today)).last { it.battery == Battery.BODY }, 4, stale.clock.instant())
        assertThatThrownBy { put(stale, "NOT_NOW", "BODY", 1) }.describedAs("its part is no longer low").isInstanceOf(ExerciseGoneException::class.java)
    }

    @Test
    fun `the states walk through the table, never turns the switch off and the undo turns it on`() {
        val w = world()
        day(w, today, body = listOf(1, 1, 1))
        assertThat(put(w, "OPENED", "BODY", 2).exercise).isEqualTo(ServedExercise(Battery.BODY, 2, ExerciseState.OPENED))
        assertThat(put(w, "NOT_NOW", "BODY", 1).exercise).describedAs("late Niet nu of another device").isEqualTo(ServedExercise(Battery.BODY, 2, ExerciseState.OPENED))
        assertThat(put(w, "OPENED", "BODY", 3).exercise?.number).isEqualTo(3)
        assertThat(put(w, "NEVER", "BODY", 1).exercise).isEqualTo(ServedExercise(Battery.BODY, 3, ExerciseState.NEVER))
        assertThat(w.settings.settings(u).exercises).isFalse()
        assertThat(put(w, "OPENED", "BODY", 1).exercise).describedAs("nothing after NEVER").isEqualTo(ServedExercise(Battery.BODY, 3, ExerciseState.NEVER))
        assertThat(put(w, "OFFERED", "BODY", 1).exercise).isEqualTo(ServedExercise(Battery.BODY, 3, ExerciseState.OFFERED))
        assertThat(w.settings.settings(u).exercises).isTrue()
        assertThat(put(w, "NOT_NOW", "BODY", 1).exercise?.state).isEqualTo(ExerciseState.NOT_NOW)
        assertThat(put(w, "OFFERED", "BODY", 1).exercise?.state).describedAs("undo").isEqualTo(ExerciseState.OFFERED)
    }

    @Test
    fun `two PUTs of the same body give the same answer and the second writes nothing`() {
        val w = world()
        day(w, today, body = listOf(1, 1, 1))
        for (state in listOf("OPENED", "NOT_NOW", "NEVER", "OFFERED")) {
            val first = put(w, state, "BODY", 2).exercise
            val writes = w.exerciseRepo.writes
            assertThat(put(w, state, "BODY", 2).exercise).describedAs(state).isEqualTo(first)
            assertThat(w.exerciseRepo.writes).describedAs("$state writes nothing the second time").isEqualTo(writes)
        }
    }

    // ---------------------------------------------------------------------------------------------------------------- section 12.5: the read

    @Test
    fun `the read of today serves, any other date never does, and a read writes nothing`() {
        val w = world()
        val saved = day(w, today, body = listOf(1, 1, 1))
        val writes = w.exerciseRepo.writes
        val read = w.exercises.serve(u, LocalDate.parse(today), BatteryDay.of(LocalDate.parse(today), w.batteryRepo.find(u, LocalDate.parse(today)), editable = true))
        assertThat(read.exercise).isEqualTo(saved.exercise)
        val gone = w.exercises.serve(u, LocalDate.parse(yesterday), saved)
        assertThat(gone.exercise).isNull()
        assertThat(w.exerciseRepo.writes).isEqualTo(writes)
        val past = BatteryDay.of(LocalDate.parse("2026-12-03"), StoredBatteryDay(null, Instant.EPOCH, emptyMap()), editable = false)
        assertThat(w.exercises.serve(u, LocalDate.parse("2026-12-03"), past).exercise).isNull()
    }

    @Test
    fun `with the switch off nothing is served but a NEVER, and the redacted types say nothing`() {
        val w = world()
        day(w, today, body = listOf(1, 1, 1))
        w.settings.save(u, EnergySettingsPatch(Patch.Absent, Patch.Absent, exercises = Patch.Value(false)))
        val d = LocalDate.parse(today)
        assertThat(w.exercises.serve(u, d, BatteryDay.of(d, w.batteryRepo.find(u, d), editable = true)).exercise).isNull()
        for (text in listOf(
            StoredExercise(d, Battery.BODY, 1, ExerciseState.OFFERED).toString(), ServedExercise(Battery.BODY, 1, ExerciseState.OFFERED).toString(),
            ExerciseInput("OPENED", "BODY", 1).toString(), ExerciseChange(null, null).toString(),
        )) assertThat(text).doesNotContain("BODY", "OFFERED", "OPENED", "2026")
    }

    @Test
    fun `the switch is part of the settings and an absent key keeps it, a non-boolean is refused`() {
        val w = world()
        assertThat(w.settings.settings(u).exercises).isTrue()
        assertThat(w.settings.save(u, EnergySettingsPatch(Patch.Absent, Patch.Absent, exercises = Patch.Value(false))).exercises).isFalse()
        assertThat(w.settings.save(u, EnergySettingsPatch(Patch.Absent, Patch.Value(30))).exercises).describedAs("absent = keep").isFalse()
        assertThatThrownBy { w.settings.save(u, EnergySettingsPatch(Patch.Absent, Patch.Value(35), exercises = Patch.Malformed)) }
            .isInstanceOfSatisfying(InvalidEnergySettingsException::class.java) { assertThat(it.field).isEqualTo("exercises") }
        assertThat(w.settings.settings(u).threshold).describedAs("nothing half-written").isEqualTo(30)
    }
}
