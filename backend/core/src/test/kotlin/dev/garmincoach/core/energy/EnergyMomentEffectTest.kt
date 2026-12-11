package dev.garmincoach.core.energy

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.UUID

/** ADR 0034 section 10.3: a moment's effect on the curve against the usual drop at that time. The zone is UTC; today is 2026-12-07, now 20:00. */
class EnergyMomentEffectTest {
    private val today = LocalDate.parse("2026-12-07")
    private val now = Instant.parse("2026-12-07T20:00:00Z")

    private fun at(date: LocalDate, hhmm: String): Instant = Instant.parse("${date}T$hhmm:00Z")

    private fun moment(hhmm: String, minutes: Int?) = EnergyMoment(UUID.randomUUID(), FixedCategory.VISIT, null, at(today, hhmm), today, minutes)

    private fun lines(vararg points: CurvePoint) = DayLines.of(points.toList(), emptyList(), today, now, ZoneOffset.UTC)

    private fun p(date: LocalDate, hhmm: String, level: Int) = CurvePoint(at(date, hhmm), level)

    /** [days] earlier days with a point at 09:45 and one at 11:15: the usual change is [change]. */
    private fun usual(days: Int, change: Int): List<CurvePoint> = (1..days).flatMap { back ->
        val d = today.minusDays(back.toLong())
        listOf(p(d, "09:45", 60), p(d, "10:55", 60 + change))
    }

    @Test
    fun `a moment's effect needs a point on both sides`() {
        val m = moment("10:00", 60)

        assertThat(MomentEffects.of(m, lines(p(today, "09:45", 60)), ZoneOffset.UTC)).describedAs("nothing after").isNull()
        assertThat(MomentEffects.of(m, lines(p(today, "11:20", 45)), ZoneOffset.UTC)).describedAs("nothing before").isNull()
        assertThat(MomentEffects.of(m, lines(p(today, "09:20", 60), p(today, "11:20", 45)), ZoneOffset.UTC)).describedAs("before lies more than 30 minutes ahead").isNull()
        assertThat(MomentEffects.of(m, lines(p(today, "09:45", 60), p(today, "11:40", 45)), ZoneOffset.UTC)).describedAs("after lies more than 30 minutes behind the end").isNull()

        val effect = checkNotNull(MomentEffects.of(m, lines(p(today, "09:45", 60), p(today, "11:20", 45)), ZoneOffset.UTC))
        assertThat(effect).isEqualTo(MomentEffect(60, 45, -15, null, null))
    }

    @Test
    fun `before is the last point in the half hour up to the moment and after the last in the half hour from its end`() {
        val m = moment("10:00", 30)

        val effect = checkNotNull(
            MomentEffects.of(
                m, lines(p(today, "09:35", 70), p(today, "09:55", 62), p(today, "10:00", 61), p(today, "10:25", 58), p(today, "10:30", 50), p(today, "10:55", 44), p(today, "11:05", 40)),
                ZoneOffset.UTC,
            ),
        )

        assertThat(effect.before).describedAs("the point at 10:00 counts").isEqualTo(61)
        assertThat(effect.after).describedAs("end = 10:30; the last point up to 11:00").isEqualTo(44)
    }

    @Test
    fun `a moment without a duration lasts 60 minutes`() {
        val effect = checkNotNull(
            MomentEffects.of(moment("10:00", null), lines(p(today, "09:50", 60), p(today, "10:40", 50), p(today, "11:10", 44)), ZoneOffset.UTC),
        )

        assertThat(effect.after).describedAs("end = 11:00, so the point at 10:40 is not after the end").isEqualTo(44)
    }

    @Test
    fun `the usual drop needs seven days`() {
        val m = moment("10:00", 60)
        val own = arrayOf(p(today, "09:45", 60), p(today, "11:20", 45))

        val six = checkNotNull(MomentEffects.of(m, lines(*own, *usual(6, -8).toTypedArray()), ZoneOffset.UTC))
        val seven = checkNotNull(MomentEffects.of(m, lines(*own, *usual(7, -8).toTypedArray()), ZoneOffset.UTC))

        assertThat(six.usualDelta).describedAs("6 usual days").isNull()
        assertThat(six.extra).isNull()
        assertThat(six.delta).isEqualTo(-15)
        assertThat(seven.usualDelta).describedAs("7 usual days").isEqualTo(-8)
        assertThat(seven.extra).describedAs("delta - usual drop").isEqualTo(-7)
    }

    @Test
    fun `only the 28 previous days count for the usual drop and a day needs a point on both sides`() {
        val m = moment("10:00", 60)
        val own = arrayOf(p(today, "09:45", 60), p(today, "11:20", 45))
        val old = (29..40).flatMap { back -> listOf(p(today.minusDays(back.toLong()), "09:45", 60), p(today.minusDays(back.toLong()), "10:55", 20)) }
        val halfDays = (1..10).map { back -> p(today.minusDays(back.toLong()), "09:45", 60) } // only a before point: no change

        val effect = checkNotNull(MomentEffects.of(m, lines(*own, *old.toTypedArray(), *halfDays.toTypedArray()), ZoneOffset.UTC))

        assertThat(effect.usualDelta).describedAs("older days and half days say nothing").isNull()
    }

    /** A constant drain of 1 per quarter hour from 09:00 to 12:30 on [date], [shift] lower after 10:00 (the moment's own cost). */
    private fun drain(date: LocalDate, shift: Int): List<CurvePoint> = (0..14).map { i ->
        val minutes = 9 * 60 + i * 15
        p(date, "%02d:%02d".format(minutes / 60, minutes % 60), 80 - i - (if (minutes > 10 * 60) shift else 0))
    }

    @Test
    fun `with a constant daily drain a known shift is exactly the extra - the usual drop is read between the actual before and after points`() {
        // before = 09:45 (the last point up to 10:00), after = 11:45 (the last from 11:30): 120 minutes, 8 quarter hours, a usual drop of 8
        val m = moment("10:00", 90)
        val earlier = (1..10).flatMap { back -> drain(today.minusDays(back.toLong()), 0) }

        val effect = checkNotNull(MomentEffects.of(m, lines(*(drain(today, 6) + earlier).toTypedArray()), ZoneOffset.UTC))

        assertThat(effect.usualDelta).describedAs("the usual change between 09:45 and 11:45").isEqualTo(-8)
        assertThat(effect.delta).isEqualTo(-14)
        assertThat(effect.extra).describedAs("the shift of 6, not more (the moment's own span is 90 minutes, the measured one 120)").isEqualTo(-6)
    }

    @Test
    fun `with a constant daily drain and no shift the extra is zero`() {
        val m = moment("10:00", 90)
        val earlier = (1..10).flatMap { back -> drain(today.minusDays(back.toLong()), 0) }

        val effect = checkNotNull(MomentEffects.of(m, lines(*(drain(today, 0) + earlier).toTypedArray()), ZoneOffset.UTC))

        assertThat(effect.extra).isEqualTo(0)
    }

    @Test
    fun `the median of an even number of days is rounded half up`() {
        val m = moment("10:00", 60)
        val own = arrayOf(p(today, "09:45", 60), p(today, "11:20", 45))
        val history = (1..4).flatMap { back -> val d = today.minusDays(back.toLong()); listOf(p(d, "09:45", 60), p(d, "10:55", 52)) } +
            (5..8).flatMap { back -> val d = today.minusDays(back.toLong()); listOf(p(d, "09:45", 60), p(d, "10:55", 53)) }

        val effect = checkNotNull(MomentEffects.of(m, lines(*own, *history.toTypedArray()), ZoneOffset.UTC))

        assertThat(effect.usualDelta).describedAs("changes -8 x4 and -7 x4: median -7.5 -> -7").isEqualTo(-7)
    }
}
