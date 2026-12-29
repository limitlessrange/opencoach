package dev.opencoach.core.energy

import dev.opencoach.core.TEST_USER
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.Random

/**
 * ADR 0035 sections 1 and 5 and the safety invariant EB9: the daily mix, the part score and the writes. The oracle is the ADR's table written out here
 * (not the enum's order): for each part the anchor and the group A, B and C pairs.
 */
class BatteriesTest {
    private val u = TEST_USER

    /** Section 1.2 as the ADR prints it: part -> anchor and the three pairs (A, B, C). */
    private val oracle: Map<String, Pair<String, List<List<String>>>> = mapOf(
        "BODY" to ("BODY_STRENGTH" to listOf(listOf("BODY_WOKE_RESTED", "BODY_WALK"), listOf("BODY_AFTER_BREAK", "BODY_PAIN"), listOf("BODY_MOVE", "BODY_LIGHT"))),
        "FEELING" to ("FEELING_CALM" to listOf(listOf("FEELING_CONTACT", "FEELING_TOMORROW"), listOf("FEELING_COPE", "FEELING_NEEDS"), listOf("FEELING_JOY", "FEELING_PATIENT"))),
        "MIND" to ("MIND_CLEAR" to listOf(listOf("MIND_STIMULI", "MIND_PLAN"), listOf("MIND_FOCUS", "MIND_CONVERSATION"), listOf("MIND_SWITCH", "MIND_READ_TV"))),
    )

    /** The epoch, the far edges, and four years from the day the short list would have started (taken back, ADR 0035 section 11.17: every date has nine). */
    private val interesting: List<LocalDate> =
        (-1500L..1500L).map { LocalDate.ofEpochDay(it) } + (0L..1500L).map { LocalDate.parse("2026-12-28").plusDays(it) } + listOf(
            LocalDate.parse("1900-03-01"), LocalDate.parse("2026-12-06"), LocalDate.parse("2026-12-07"), LocalDate.parse("2026-12-08"),
            LocalDate.parse("2026-12-27"), LocalDate.parse("2100-12-31"),
        )

    private fun expected(date: LocalDate): List<String> {
        val group = Math.floorMod(date.toEpochDay(), 3L).toInt()
        return oracle.values.flatMap { (anchor, pairs) -> listOf(anchor) + pairs[group] }
    }

    // ------------------------------------------------------------------------------------------------ EB9: the mix

    @Test
    fun `the daily mix gives nine distinct statements with the anchor first`() {
        val seenGroups = mutableSetOf<BatteryGroup>()
        for (date in interesting) {
            val items = BatteryRotation.itemsFor(date)
            assertThat(items.map { it.name }).describedAs("$date").containsExactlyElementsOf(expected(date))
            assertThat(items).hasSize(9)
            assertThat(items.toSet()).hasSize(9)
            assertThat(items.map { it.battery }).containsExactly(*Battery.entries.flatMap { listOf(it, it, it) }.toTypedArray())
            assertThat(items.filter { it.anchor }.map { it.battery }).containsExactly(Battery.BODY, Battery.FEELING, Battery.MIND)
            assertThat(items.filter { it.retired }).isEmpty()
            seenGroups += BatteryRotation.groupOf(date)
        }
        assertThat(seenGroups).describedAs("each group occurs").containsExactlyInAnyOrder(*BatteryGroup.entries.toTypedArray())
    }

    @Test
    fun `the examples of the ADR hold, 2026-12-06 is A, 2026-12-07 is B, 2026-12-08 is C`() {
        assertThat(BatteryRotation.groupOf(LocalDate.parse("2026-12-06"))).isEqualTo(BatteryGroup.A)
        assertThat(BatteryRotation.groupOf(LocalDate.parse("2026-12-07"))).isEqualTo(BatteryGroup.B)
        assertThat(BatteryRotation.groupOf(LocalDate.parse("2026-12-08"))).isEqualTo(BatteryGroup.C)
    }

    @Test
    fun `any three days in a row ask each pool statement once`() {
        for (date in interesting) {
            val rotating = (0L..2L).flatMap { BatteryRotation.itemsFor(date.plusDays(it)) }.filter { !it.anchor }
            for ((part, pool) in oracle) {
                val asked = rotating.filter { it.battery.name == part }.map { it.name }
                assertThat(asked).describedAs("$part from $date").containsExactlyInAnyOrderElementsOf(pool.second.flatten())
            }
        }
    }

    @Test
    fun `the same date always gives the same statements`() {
        for (date in interesting) assertThat(BatteryRotation.itemsFor(date)).isEqualTo(BatteryRotation.itemsFor(date))
    }

    // ------------------------------------------------------------------------------------------------ EB9: the score

    @Test
    fun `a part's score needs two of three answers and rounds half up`() {
        assertThat(BatteryScore.of(emptyList())).isNull()
        assertThat(BatteryScore.of(listOf(4))).isNull()
        assertThat(BatteryScore.of(listOf(3, 2))).describedAs("2.5 x 25 = 62.5").isEqualTo(63)
        assertThat(BatteryScore.of(listOf(0, 0))).isEqualTo(0)
        assertThat(BatteryScore.of(listOf(4, 4, 4))).isEqualTo(100)
        assertThat(BatteryScore.of(listOf(1, 0, 0))).describedAs("8.33").isEqualTo(8)
        assertThat(BatteryScore.of(listOf(1, 1, 0))).describedAs("16.67").isEqualTo(17)
        // every combination: oracle = round half up of mean x 25, null below two answers
        val values = listOf(0, 1, 2, 3, 4)
        var nulls = 0
        var scored = 0
        for (size in 0..3) for (combo in combinations(values, size)) {
            val score = BatteryScore.of(combo)
            if (size < 2) {
                assertThat(score).isNull()
                nulls++
            } else {
                val exact = combo.sum() * 25.0 / size
                val half = Math.floor(exact + 0.5).toInt()
                assertThat(score).describedAs("$combo").isEqualTo(half)
                assertThat(score).isBetween(0, 100)
                scored++
            }
        }
        assertThat(nulls).isGreaterThan(0)
        assertThat(scored).isGreaterThan(0)
    }

    @Test
    fun `the three fixed statements alone are a part-filled day without a score, also from 2026-12-28 on (ADR 0035 section 11_17)`() {
        val anchors = mapOf(BatteryItem.BODY_STRENGTH to 4, BatteryItem.FEELING_CALM to 2, BatteryItem.MIND_CLEAR to 0)
        for (date in listOf("2026-12-27", "2026-12-28", "2027-06-01")) {
            val day = BatteryDay.of(LocalDate.parse(date), StoredBatteryDay(true, Instant.EPOCH, anchors), editable = true)
            assertThat(day.items).describedAs(date).hasSize(9)
            assertThat(day.total).isEqualTo(10)
            assertThat(day.answered).describedAs("three answers and the over-limit answer").isEqualTo(4)
            assertThat(day.scores.values).describedAs("one of three is too few").containsOnlyNulls()
            assertThat(day.complete).isFalse()
        }
    }

    private fun combinations(values: List<Int>, size: Int): List<List<Int>> =
        if (size == 0) listOf(emptyList()) else combinations(values, size - 1).flatMap { rest -> values.map { rest + it } }

    // ------------------------------------------------------------------------------------------------ writes

    private fun put(world: EnergyLogWorld, date: String, answers: Map<String, Any?>? = null, overLimit: Patch<Any?> = Patch.Absent) =
        world.batteries.save(u, date, BatteryInput(answers, overLimit))

    @Test
    fun `a save for a date before yesterday is refused`() {
        val world = EnergyLogWorld()

        for (date in listOf("2026-12-05", "2026-12-08", "nonsense", "")) {
            assertThatThrownBy { put(world, date, mapOf("BODY_STRENGTH" to 1)) }.isInstanceOf(InvalidBatteryException::class.java).extracting { (it as InvalidBatteryException).field }.isEqualTo("date")
        }
        assertThat(world.batteryRepo.all(u)).isEmpty()
        assertThat(world.batteryRepo.writes).isZero()
    }

    @Test
    fun `today and yesterday can be saved and are the dates of the sync zone, not of UTC`() {
        val world = EnergyLogWorld(now = Instant.parse("2026-12-07T23:30:00Z"), zone = ZoneId.of("Europe/Amsterdam"))

        // 00:30 on 2026-12-08 in Amsterdam: today is 12-08, yesterday 12-07, and 12-06 is too old
        put(world, "2026-12-08", mapOf("BODY_STRENGTH" to 2))
        put(world, "2026-12-07", mapOf("BODY_STRENGTH" to 3))
        assertThatThrownBy { put(world, "2026-12-06", mapOf("BODY_STRENGTH" to 1)) }.isInstanceOf(InvalidBatteryException::class.java)
    }

    @Test
    fun `a statement that is not on that date's list is refused`() {
        val world = EnergyLogWorld() // 2026-12-07 is group B
        val notToday = "BODY_WALK" // group A

        for (key in listOf(notToday, "BODY_NOPE", "", "body_strength")) {
            assertThatThrownBy { put(world, "2026-12-07", mapOf(key to 1)) }.isInstanceOf(InvalidBatteryException::class.java).extracting { (it as InvalidBatteryException).field }.isEqualTo("item")
        }
        put(world, "2026-12-06", mapOf(notToday to 1)) // yesterday is group A: valid there
        assertThat(world.batteryRepo.all(u).keys).containsExactly(LocalDate.parse("2026-12-06"))
    }

    @Test
    fun `an answer outside 0 to 4 is refused`() {
        val world = EnergyLogWorld()

        for (bad in listOf(5, -1, 100, 2.5, 2L + Int.MAX_VALUE, "3", true, listOf(1))) {
            assertThatThrownBy { put(world, "2026-12-07", mapOf("BODY_STRENGTH" to bad)) }.describedAs("$bad").isInstanceOf(InvalidBatteryException::class.java)
                .extracting { (it as InvalidBatteryException).field }.isEqualTo("answer")
        }
        assertThat(world.batteryRepo.all(u)).isEmpty()
    }

    @Test
    fun `the over-limit answer must be a boolean or null`() {
        val world = EnergyLogWorld()

        for (bad in listOf(1, "yes", 0.0)) {
            assertThatThrownBy { put(world, "2026-12-07", overLimit = Patch.Value(bad)) }.isInstanceOf(InvalidBatteryException::class.java)
                .extracting { (it as InvalidBatteryException).field }.isEqualTo("overLimit")
        }
        assertThatThrownBy { put(world, "2026-12-07", overLimit = Patch.Malformed) }.isInstanceOf(InvalidBatteryException::class.java)
    }

    @Test
    fun `the first failing field names the error, date before item before answer before overLimit`() {
        val world = EnergyLogWorld()

        fun field(date: String, answers: Map<String, Any?>, over: Patch<Any?>) =
            runCatching { put(world, date, answers, over) }.exceptionOrNull().let { (it as InvalidBatteryException).field }

        assertThat(field("2020-01-01", mapOf("NOPE" to 9), Patch.Value("x"))).isEqualTo("date")
        assertThat(field("2026-12-07", mapOf("BODY_STRENGTH" to 9, "NOPE" to 1), Patch.Value("x"))).isEqualTo("item")
        assertThat(field("2026-12-07", mapOf("BODY_STRENGTH" to 9), Patch.Value("x"))).isEqualTo("answer")
        assertThat(field("2026-12-07", mapOf("BODY_STRENGTH" to 1), Patch.Value("x"))).isEqualTo("overLimit")
    }

    @Test
    fun `saving without the current consent is refused`() {
        for (world in listOf(EnergyLogWorld(consent = false), EnergyLogWorld().also { it.settingsRepo.rows[u] = StoredEnergySettings("energie-1", it.clock.instant(), null, 25, it.clock.instant()) })) {
            assertThatThrownBy { put(world, "2026-12-07", mapOf("BODY_STRENGTH" to 1)) }.isInstanceOf(EnergyConsentRequiredException::class.java)
            // the consent is judged before the fields: a bad date does not hide it
            assertThatThrownBy { put(world, "1999-01-01", mapOf("NOPE" to 9)) }.isInstanceOf(EnergyConsentRequiredException::class.java)
            assertThat(world.batteryRepo.all(u)).isEmpty()
        }
    }

    @Test
    fun `a save is all or nothing, one invalid entry stores nothing`() {
        val world = EnergyLogWorld()
        put(world, "2026-12-07", mapOf("BODY_STRENGTH" to 1))
        val before = world.batteryRepo.all(u)

        assertThatThrownBy { put(world, "2026-12-07", mapOf("BODY_STRENGTH" to 4, "BODY_PAIN" to 2, "FEELING_CALM" to 9), Patch.Value(true)) }.isInstanceOf(InvalidBatteryException::class.java)
        assertThatThrownBy { put(world, "2026-12-07", mapOf("BODY_PAIN" to 2, "BODY_WALK" to 2)) }.isInstanceOf(InvalidBatteryException::class.java)

        val after = world.batteryRepo.all(u)
        assertThat(after.keys).isEqualTo(before.keys)
        assertThat(after.getValue(LocalDate.parse("2026-12-07")).answers).containsExactlyEntriesOf(mapOf(BatteryItem.BODY_STRENGTH to 1))
        assertThat(after.getValue(LocalDate.parse("2026-12-07")).overLimit).isNull()
    }

    @Test
    fun `null clears one statement and keeps the others`() {
        val world = EnergyLogWorld()
        put(world, "2026-12-07", mapOf("BODY_STRENGTH" to 3, "BODY_PAIN" to 2, "MIND_CLEAR" to 1), Patch.Value(true))

        val result = put(world, "2026-12-07", mapOf("BODY_PAIN" to null))

        assertThat(world.batteryRepo.all(u).getValue(LocalDate.parse("2026-12-07")).answers)
            .containsExactlyInAnyOrderEntriesOf(mapOf(BatteryItem.BODY_STRENGTH to 3, BatteryItem.MIND_CLEAR to 1))
        assertThat(result.items.first { it.item == BatteryItem.BODY_PAIN }.answer).isNull()
        assertThat(result.overLimit).describedAs("an absent overLimit keeps what is stored").isTrue()
    }

    @Test
    fun `an absent key keeps what is stored and an empty body changes nothing`() {
        val world = EnergyLogWorld()
        put(world, "2026-12-07", mapOf("BODY_STRENGTH" to 3), Patch.Value(false))
        val writes = world.batteryRepo.writes

        val result = put(world, "2026-12-07")

        assertThat(world.batteryRepo.writes).describedAs("no write for {}").isEqualTo(writes)
        assertThat(result.answered).isEqualTo(2)
        assertThat(put(world, "2026-12-07", overLimit = Patch.Value(null)).overLimit).describedAs("null clears the over-limit answer").isNull()
        assertThat(world.batteryRepo.all(u)).hasSize(1)
    }

    @Test
    fun `the last answer wins and saving the same answer twice leaves one`() {
        val world = EnergyLogWorld()

        put(world, "2026-12-07", mapOf("BODY_STRENGTH" to 3))
        put(world, "2026-12-07", mapOf("BODY_STRENGTH" to 3))
        put(world, "2026-12-07", mapOf("BODY_STRENGTH" to 1))

        assertThat(world.batteryRepo.all(u).getValue(LocalDate.parse("2026-12-07")).answers).containsExactlyEntriesOf(mapOf(BatteryItem.BODY_STRENGTH to 1))
    }

    @Test
    fun `clearing the last answer with no over-limit answer removes the day`() {
        val world = EnergyLogWorld()
        put(world, "2026-12-07", mapOf("BODY_STRENGTH" to 3))

        val result = put(world, "2026-12-07", mapOf("BODY_STRENGTH" to null))

        assertThat(world.batteryRepo.all(u)).isEmpty()
        assertThat(result.answered).isZero()
        assertThat(result.updatedAt).isNull()
    }

    @Test
    fun `clearing the last answer keeps the day while an over-limit answer is stored`() {
        val world = EnergyLogWorld()
        put(world, "2026-12-07", mapOf("BODY_STRENGTH" to 3), Patch.Value(true))

        put(world, "2026-12-07", mapOf("BODY_STRENGTH" to null))
        assertThat(world.batteryRepo.all(u)).hasSize(1)

        put(world, "2026-12-07", overLimit = Patch.Value(null))
        assertThat(world.batteryRepo.all(u)).isEmpty()
    }

    @Test
    fun `the 200 body is the date's nine statements with scores and stamps from the clock`() {
        val world = EnergyLogWorld(now = Instant.parse("2026-12-07T15:10:00Z"))

        val result = put(world, "2026-12-07", mapOf("BODY_STRENGTH" to 3, "BODY_AFTER_BREAK" to 2, "FEELING_CALM" to 1))

        assertThat(result.editable).isTrue()
        assertThat(result.items.map { it.item }).containsExactlyElementsOf(BatteryRotation.itemsFor(LocalDate.parse("2026-12-07")))
        assertThat(result.scores).containsEntry(Battery.BODY, 63).containsEntry(Battery.FEELING, null).containsEntry(Battery.MIND, null)
        assertThat(result.answered).isEqualTo(3)
        assertThat(result.total).isEqualTo(10)
        assertThat(result.complete).isFalse()
        assertThat(result.updatedAt).isEqualTo(Instant.parse("2026-12-07T15:10:00Z"))
    }

    @Test
    fun `a stored key is always one of its date's nine, whatever the body`() {
        val random = Random(35)
        val everyKey = BatteryItem.entries.map { it.name } + listOf("BODY_NOPE")
        var stored = 0
        var refused = 0
        repeat(300) {
            val world = EnergyLogWorld()
            val date = if (random.nextBoolean()) "2026-12-07" else "2026-12-06"
            val allowed = BatteryRotation.itemsFor(LocalDate.parse(date)).toSet()
            // Mostly the date's nine with answers 0-4; now and then an off-list key or an out-of-range answer (-1, 5)
            val answers = allowed.map { it.name }.filter { random.nextInt(3) == 0 }.associateWith { random.nextInt(5) }.toMutableMap()
            if (random.nextInt(4) == 0) answers[everyKey[random.nextInt(everyKey.size)]] = random.nextInt(7) - 1
            if (random.nextInt(8) == 0) answers[allowed.first().name] = if (random.nextBoolean()) -1 else 5
            val before = world.batteryRepo.all(u)
            val result = runCatching { put(world, date, answers) }
            if (result.isFailure) {
                refused++
                assertThat(world.batteryRepo.all(u)).describedAs("a refused body changes nothing").isEqualTo(before)
            }
            for (day in world.batteryRepo.all(u).values) {
                if (day.answers.isNotEmpty()) stored++
                assertThat(allowed).containsAll(day.answers.keys)
                assertThat(day.answers.values).allMatch { it in 0..4 }
            }
        }
        assertThat(stored).describedAs("the property is not vacuous: bodies were stored").isGreaterThan(100)
        assertThat(refused).describedAs("and bodies were refused").isGreaterThan(20)
    }

    @Test
    fun `the request and domain classes do not print the answers`() {
        val world = EnergyLogWorld()
        val result = put(world, "2026-12-07", mapOf("BODY_STRENGTH" to 3), Patch.Value(true))
        val stored = world.batteryRepo.all(u).values.single()

        for (text in listOf(BatteryInput(mapOf("BODY_STRENGTH" to 3), Patch.Value(true)).toString(), result.toString(), stored.toString(), result.items.first().toString())) {
            assertThat(text).doesNotContain("BODY", "3", "true")
        }
        assertThat(InvalidBatteryException("item").message).doesNotContain("BODY")
    }
}
