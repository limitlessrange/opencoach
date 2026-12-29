package dev.opencoach.core.energy

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.time.DayOfWeek
import java.time.LocalDate
import java.util.Random

/** ADR 0034 section 21 on its own: which days count, what is left out and what the page is told. The arithmetic is held by [MeasuredLinksGateTest]. */
class MeasuredLinksTest {
    private val today = MeasuredWorlds.TODAY
    private val days = MeasuredWorlds.DAYS

    /** An ordinary series around [middle] that follows nothing. */
    private fun plain(seed: Long, middle: Int, spread: Int, dates: List<LocalDate> = days): Map<LocalDate, Int> {
        val r = Random(seed)
        return dates.associateWith { middle + r.nextInt(2 * spread + 1) - spread }
    }

    /** Scores of [part] that follow [series] exactly: [step] points per unit from its middle. */
    private fun following(series: Map<LocalDate, Int>, middle: Int, step: Double) =
        series.mapValues { (_, v) -> (50 + (v - middle) * step).toInt().coerceIn(0, 100) }

    private fun links(world: PatternsWorld) = checkNotNull(MeasuredLinks.of(world))

    @Test
    fun `a short night with a lower score of Hoofd is one card and the other values are unclear`() {
        val sleep = plain(1, 27_000, 5_000)
        val links = links(
            MeasuredWorlds.world(
                mapOf(Battery.MIND to following(sleep, 27_000, 0.008), Battery.BODY to plain(2, 50, 25)),
                sleep, wake = plain(3, 60, 20), stress = plain(4, 35, 15), lowest = plain(5, 30, 15),
            ),
        )

        val card = links.cards.single()
        assertThat(card.value).isEqualTo(MeasuredValue.SLEEP)
        assertThat(card.part).isEqualTo(Battery.MIND)
        assertThat(card.direction).isEqualTo(MeasuredDirection.LOWER)
        assertThat(card.lowDays).isBetween(40, 80)
        assertThat(card.highDays).isBetween(40, 80)
        assertThat(links.unclear).containsExactly(MeasuredValue.WAKE, MeasuredValue.STRESS, MeasuredValue.LOWEST)
        assertThat(links.days).describedAs("today counts for the night").isEqualTo(182)
        assertThat(links.excluded).isEmpty()
    }

    @Test
    fun `the direction is about the days the sentence names - the low ones, for stress the high ones`() {
        val series = plain(6, 40, 20)
        val up = mapOf(Battery.FEELING to following(series, 40, 2.0))
        val down = mapOf(Battery.FEELING to following(series, 40, -2.0))

        fun direction(world: PatternsWorld) = links(world).cards.single().direction
        assertThat(direction(MeasuredWorlds.world(up, wake = series))).describedAs("little energy, a lower score").isEqualTo(MeasuredDirection.LOWER)
        assertThat(direction(MeasuredWorlds.world(down, wake = series))).describedAs("little energy, a higher score").isEqualTo(MeasuredDirection.HIGHER)
        assertThat(direction(MeasuredWorlds.world(down, stress = series))).describedAs("much stress, a lower score").isEqualTo(MeasuredDirection.LOWER)
        assertThat(direction(MeasuredWorlds.world(up, stress = series))).describedAs("much stress, a higher score").isEqualTo(MeasuredDirection.HIGHER)
        assertThat(direction(MeasuredWorlds.world(up, lowest = series))).describedAs("dropped far, a lower score").isEqualTo(MeasuredDirection.LOWER)
    }

    @Test
    fun `of two parts that go together with one value only one is shown, the first of two equal ones`() {
        val wake = plain(7, 60, 20)
        val same = following(wake, 60, 2.0)

        val links = links(MeasuredWorlds.world(mapOf(Battery.MIND to same, Battery.BODY to same), wake = wake))

        assertThat(links.cards.map { it.part }).containsExactly(Battery.BODY)
    }

    @Test
    fun `the cards stand in the order of the values, not of their size`() {
        val sleep = plain(8, 27_000, 5_000)
        val lowest = plain(9, 30, 15)
        val r = Random(10)
        val noisy = following(sleep, 27_000, 0.004).mapValues { (_, v) -> (v + r.nextInt(31) - 15).coerceIn(0, 100) }

        val links = links(MeasuredWorlds.world(mapOf(Battery.BODY to noisy, Battery.MIND to following(lowest, 30, 3.0)), sleep, lowest = lowest))

        assertThat(links.cards.map { it.value }).containsExactly(MeasuredValue.SLEEP, MeasuredValue.LOWEST)
        assertThat(links.unclear).describedAs("a value without a reading is not named").isEmpty()
    }

    @Test
    fun `29 days with both count and name nothing, 30 are compared`() {
        val sleep = plain(11, 27_000, 5_000)
        fun upTo(n: Long) = links(MeasuredWorlds.world(mapOf(Battery.BODY to plain(12, 50, 25, (0 until n).map { today.minusDays(it) })), sleep))

        assertThat(upTo(29).days).isEqualTo(29)
        assertThat(upTo(29).unclear).isEmpty()
        assertThat(upTo(30).days).isEqualTo(30)
        assertThat(upTo(30).unclear).containsExactly(MeasuredValue.SLEEP)
    }

    @Test
    fun `a pair needs 30 days that can be compared with their own weeks`() {
        // 29 and 30 scores in a row that follow the night exactly: on 29 days there is nothing to say, however strong it looks
        val sleep = plain(13, 27_000, 5_000)
        fun cards(n: Long) = links(
            MeasuredWorlds.world(mapOf(Battery.BODY to following(sleep, 27_000, 0.008).filterKeys { it > today.minusDays(n) && it <= today }), sleep),
        ).cards

        assertThat(cards(29)).isEmpty()
        assertThat(cards(30)).hasSize(1)
    }

    @Test
    fun `the count is that of the value with the most days, and only values with 30 of their own are named`() {
        val scores = mapOf(Battery.BODY to plain(14, 50, 25, (0L until 40).map { today.minusDays(it) }))
        val links = links(MeasuredWorlds.world(scores, plain(15, 27_000, 5_000), wake = plain(16, 60, 20, (0L until 12).map { today.minusDays(it) })))

        assertThat(links.days).isEqualTo(40)
        assertThat(links.unclear).containsExactly(MeasuredValue.SLEEP)
    }

    @Test
    fun `the days are those of one part - 12 of Lichaam, 12 of Gevoel and 14 of Hoofd are 14 days, not 38`() {
        val dates = (0L until 38).map { today.minusDays(it) }
        val scores = mapOf(
            Battery.BODY to plain(17, 50, 25, dates.take(12)),
            Battery.FEELING to plain(18, 50, 25, dates.drop(12).take(12)),
            Battery.MIND to plain(26, 50, 25, dates.drop(24)),
        )

        val links = links(MeasuredWorlds.world(scores, plain(19, 27_000, 5_000)))

        assertThat(links.days).isEqualTo(14)
        assertThat(links.unclear).describedAs("nothing was compared, so nothing is named").isEmpty()
    }

    @Test
    fun `whoever fills in two days a week is compared too`() {
        val sleep = plain(27, 27_000, 5_000)
        val twice = following(sleep, 27_000, 0.008).filterKeys { it.dayOfWeek == DayOfWeek.MONDAY || it.dayOfWeek == DayOfWeek.THURSDAY }

        val links = links(MeasuredWorlds.world(mapOf(Battery.BODY to twice), sleep))

        assertThat(links.days).isEqualTo(52)
        assertThat(links.cards.map { it.part }).containsExactly(Battery.BODY)
    }

    @Test
    fun `of two links with one value the larger difference is shown, also when it is the other way round`() {
        val wake = plain(28, 60, 20)
        val r = Random(29)
        val weak = following(wake, 60, 0.9).mapValues { (_, v) -> (v + r.nextInt(41) - 20).coerceIn(0, 100) }

        assertThat(links(MeasuredWorlds.world(mapOf(Battery.BODY to weak), wake = wake)).cards.map { it.part }).describedAs("Lichaam alone is a link too").containsExactly(Battery.BODY)
        val card = links(MeasuredWorlds.world(mapOf(Battery.BODY to weak, Battery.MIND to following(wake, 60, -2.0)), wake = wake)).cards.single()
        assertThat(card.part).isEqualTo(Battery.MIND)
        assertThat(card.direction).isEqualTo(MeasuredDirection.HIGHER)
    }

    /**
     * Every fifteenth day differs from [usual], by turns [less] below and above it: all 14 days on either side of it are the same, so only the constant of
     * section 21.3 says whether it is a low or a high day.
     */
    private fun nowAndThen(usual: Int, less: Int) = days.withIndex().associate { (i, d) -> d to usual + (if (i % 30 == 7) -less else if (i % 30 == 22) less else 0) }

    @Test
    fun `against 14 equal days on either side a value is low or high from half of its constant`() {
        val r = Random(30)
        val scores = mapOf(Battery.BODY to days.withIndex().associate { (i, d) -> d to 50 + r.nextInt(5) + (if (i % 30 == 7) -25 else if (i % 30 == 22) 25 else 0) })
        fun cards(world: PatternsWorld) = links(world).cards.map { it.value }

        assertThat(cards(MeasuredWorlds.world(scores, sleep = nowAndThen(27_000, 600)))).describedAs("10 minutes, half of 1200 seconds").containsExactly(MeasuredValue.SLEEP)
        assertThat(cards(MeasuredWorlds.world(scores, sleep = nowAndThen(27_000, 599)))).isEmpty()
        for (value in listOf(MeasuredValue.WAKE, MeasuredValue.STRESS, MeasuredValue.LOWEST)) {
            fun with(less: Int): PatternsWorld = nowAndThen(50, less).let {
                when (value) {
                    MeasuredValue.WAKE -> MeasuredWorlds.world(scores, wake = it)
                    MeasuredValue.STRESS -> MeasuredWorlds.world(scores, stress = it)
                    else -> MeasuredWorlds.world(scores, lowest = it)
                }
            }
            assertThat(cards(with(3))).describedAs("$value: 3 is more than half of 5").containsExactly(value)
            assertThat(cards(with(2))).describedAs("$value: 2 is less").isEmpty()
        }
    }

    @Test
    fun `against equal scores half of 25 points is a difference and 10 points is not`() {
        // the low nights stand 30 days apart, so each has equal scores around it: its z is the points it differs, divided by 25
        fun cards(points: Int) = links(
            MeasuredWorlds.world(
                mapOf(Battery.BODY to days.withIndex().associate { (i, d) -> d to 50 - (if (i % 30 == 7) points + i / 30 % 2 else 0) }),
                sleep = nowAndThen(27_000, 4_000),
            ),
        ).cards

        assertThat(cards(13)).hasSize(1)
        assertThat(cards(9)).isEmpty()
    }

    @Test
    fun `stress and the lowest energy of today do not count, the night and the waking of today do`() {
        val scores = mapOf(Battery.BODY to mapOf(today to 50))
        val now = mapOf(today to 40)

        assertThat(links(MeasuredWorlds.world(scores, sleep = mapOf(today to 27_000))).days).isEqualTo(1)
        assertThat(links(MeasuredWorlds.world(scores, wake = now)).days).isEqualTo(1)
        assertThat(MeasuredLinks.of(MeasuredWorlds.world(scores, stress = now, lowest = now))).isNull()
    }

    @Test
    fun `a day before the 26 weeks does not count, but it is a neighbour of one that does`() {
        val before = MeasuredWorlds.FROM.minusDays(1)
        val scores = mapOf(Battery.BODY to mapOf(before to 50, MeasuredWorlds.FROM to 50))

        assertThat(links(MeasuredWorlds.world(scores, plain(20, 27_000, 5_000))).days).describedAs("only the first day of the window").isEqualTo(1)
        // 30 nights in the first 31 days of the window (the sixth is missing): the first of them has 13 neighbours after it, and enough with those before it
        val first = MeasuredWorlds.FROM
        val jitter = plain(21, 0, 600)
        val sleep = days.withIndex().associate { (i, d) -> d to 27_000 + 4_000 * (i % 3 - 1) + jitter.getValue(d) }.filterKeys { it < first.plusDays(31) && it != first.plusDays(5) }
        val follows = mapOf(Battery.BODY to following(sleep, 27_000, 0.008))
        assertThat(links(MeasuredWorlds.world(follows, sleep)).cards).hasSize(1)
        assertThat(links(MeasuredWorlds.world(follows, sleep.filterKeys { it >= first })).cards)
            .describedAs("without the nights before the window 29 days are left to compare").isEmpty()
    }

    @Test
    fun `with medicine that changes the heart rate stress is left out and said to be`() {
        val stress = plain(22, 40, 20)
        val scores = mapOf(Battery.FEELING to following(stress, 40, -2.0))
        fun world(medication: Boolean) = MeasuredWorlds.world(scores, plain(23, 27_000, 5_000), stress = stress, medication = medication)

        assertThat(links(world(false)).cards.map { it.value }).containsExactly(MeasuredValue.STRESS)
        val without = links(world(true))
        assertThat(without.cards).isEmpty()
        assertThat(without.unclear).containsExactly(MeasuredValue.SLEEP)
        assertThat(without.excluded).containsExactly(MeasuredValue.STRESS)
        assertThat(MeasuredLinks.of(MeasuredWorlds.world(scores, stress = stress, medication = true))).describedAs("nothing left to compare").isNull()
    }

    @Test
    fun `without a reading there is no part, and a negative stress is no reading`() {
        val scores = mapOf(Battery.BODY to plain(24, 50, 25))

        assertThat(MeasuredLinks.of(MeasuredWorlds.world(scores))).isNull()
        assertThat(MeasuredLinks.of(MeasuredWorlds.world(scores, stress = days.associateWith { -1 }))).isNull()
        assertThat(MeasuredLinks.of(MeasuredWorlds.world(scores, sleep = mapOf(MeasuredWorlds.FROM.minusDays(1) to 27_000)))).describedAs("only before the 26 weeks").isNull()
    }

    @Test
    fun `without any answer the count is 0`() {
        val links = links(MeasuredWorlds.world(emptyMap(), plain(25, 27_000, 5_000)))

        assertThat(links.days).isZero()
        assertThat(links.cards).isEmpty()
        assertThat(links.unclear).isEmpty()
    }

    @Test
    fun `series that never change make no card and no error`() {
        val links = links(MeasuredWorlds.world(mapOf(Battery.BODY to days.associateWith { 50 }), days.associateWith { 27_000 }))

        assertThat(links.cards).isEmpty()
        assertThat(links.unclear).containsExactly(MeasuredValue.SLEEP)
    }

    @Test
    fun `nothing of it can be printed`() {
        val sleep = plain(1, 27_000, 5_000)
        val links = links(MeasuredWorlds.world(mapOf(Battery.MIND to following(sleep, 27_000, 0.008)), sleep))

        assertThat(links.toString()).isEqualTo("MeasuredLinks(redacted)")
        assertThat(links.cards.single().toString()).isEqualTo("MeasuredCard(redacted)")
    }
}
