package dev.opencoach.core.insights

import dev.opencoach.core.dashboard.DashboardService
import dev.opencoach.core.dashboard.EffectMetric
import dev.opencoach.core.effect.Strength
import dev.opencoach.core.effect.Valence
import dev.opencoach.core.owner.*
import dev.opencoach.core.model.BodyBatterySample
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.data.Offset
import org.junit.jupiter.api.Test
import java.time.LocalDate

class InsightsServiceTest {
    private val w = InsightsWorld()
    private val first = LocalDate.of(2025, 3, 1)

    private fun List<InsightCard>.card(kind: CardKind, type: String = "yoga") = singleOrNull { it.kind == kind && it.typeKey == type }
    private fun InsightCard.effect(metric: EffectMetric, group: GroupKey = groups.first().key) =
        groups.first { it.key == group }.effects.first { it.metric == metric }

    // ---------- TYPE ----------

    @Test
    fun `TYPE card is OK with the mean effect and headline when five sessions have a value`() {
        w.series("yoga", first, hrv = 6)
        val card = w.cards().card(CardKind.TYPE)!!
        assertThat(card.id).isEqualTo("TYPE:yoga")
        assertThat(card.status).isEqualTo(CardStatus.OK)
        assertThat(card.strength).isEqualTo(Strength.CLEAR)
        assertThat(card.sampleSize).isEqualTo(5)
        assertThat(card.headline).isEqualTo(Headline(EffectMetric.HRV, 6.0, 2.0, Valence.BETTER))
        assertThat(card.recoveredBy).isNull()
        assertThat(card.groups.map { it.key }).containsExactly(GroupKey.ALL)
        assertThat(card.groups.single().effects.map { it.metric }).containsExactlyElementsOf(EffectMetric.entries)
        assertThat(card.effect(EffectMetric.HRV)).isEqualTo(MetricEffect(EffectMetric.HRV, 5, 6.0, 2.0, 5))
        assertThat(card.sessions).hasSize(5).allMatch { it.group == null }
    }

    @Test
    fun `TYPE card has NOT_ENOUGH_DATA with the sample size reached when fewer than five sessions`() {
        w.series("yoga", first, count = 3, hrv = 6)
        val card = w.cards().card(CardKind.TYPE)!!
        assertThat(card.status).isEqualTo(CardStatus.NOT_ENOUGH_DATA)
        assertThat(card.strength).isNull()
        assertThat(card.headline).isNull()
        assertThat(card.sampleSize).isEqualTo(3)
        assertThat(card.effect(EffectMetric.HRV)).isEqualTo(MetricEffect(EffectMetric.HRV, 3, null, null, null))
        assertThat(card.sessions).hasSize(3)
    }

    @Test
    fun `four sessions are not enough but five are`() {
        w.series("yoga", first, count = 4, hrv = 6)
        assertThat(w.cards().card(CardKind.TYPE)!!.status).isEqualTo(CardStatus.NOT_ENOUGH_DATA)
        val w5 = InsightsWorld()
        w5.series("yoga", first, count = 5, hrv = 6)
        assertThat(w5.cards().card(CardKind.TYPE)!!.status).isEqualTo(CardStatus.OK)
    }

    @Test
    fun `a metric with fewer than five values gives null delta effectSd and sameDirection while others stay`() {
        val days = w.series("yoga", first, hrv = 6, rhr = 4)
        w.edit(days[0].plusDays(1)) { it.copy(hrvLastNight = null) }
        val card = w.cards().card(CardKind.TYPE)!!
        assertThat(card.effect(EffectMetric.HRV)).isEqualTo(MetricEffect(EffectMetric.HRV, 4, null, null, null))
        assertThat(card.effect(EffectMetric.RESTING_HR).sampleSize).isEqualTo(5)
        assertThat(card.headline!!.metric).isEqualTo(EffectMetric.RESTING_HR)
        assertThat(card.sampleSize).isEqualTo(5)
    }

    @Test
    fun `effectSd that rounds below 0 point 5 is SMALL without valence and one that rounds to 0 point 5 is CLEAR`() {
        // 20 sessions each, over all weekdays, so that chance is no question and only the rounding decides
        fun card(sleep: Int) = InsightsWorld().run {
            series("yoga", first, count = 20, stride = 30, sleep = sleep)
            cards().card(CardKind.TYPE)!!
        }
        val small = card(528) // 0.44 -> 0.4
        assertThat(small.strength).isEqualTo(Strength.SMALL)
        assertThat(small.headline!!.effectSd).isEqualTo(0.4)
        assertThat(small.headline.valence).isNull()
        val rounds = card(552) // 0.46 -> 0.5
        assertThat(rounds.headline!!.effectSd).isEqualTo(0.5)
        assertThat(rounds.strength).isEqualTo(Strength.CLEAR)
        assertThat(rounds.headline.valence).isEqualTo(Valence.BETTER)
        assertThat(card(600).strength).isEqualTo(Strength.CLEAR) // 0.5
    }

    @Test
    fun `RESTING_HR valence is inverted so a rise is WORSE and a fall is BETTER`() {
        w.series("up", first, stride = 60, rhr = 4)
        w.series("down", first.plusDays(30), stride = 60, rhr = -4)
        val cards = w.cards()
        assertThat(cards.card(CardKind.TYPE, "up")!!.headline).isEqualTo(Headline(EffectMetric.RESTING_HR, 4.0, 2.0, Valence.WORSE))
        assertThat(cards.card(CardKind.TYPE, "down")!!.headline).isEqualTo(Headline(EffectMetric.RESTING_HR, -4.0, -2.0, Valence.BETTER))
    }

    @Test
    fun `sameDirection counts sessions with the sign of the mean effect and zero counts as neither`() {
        val days = w.series("yoga", first, hrv = 6)
        w.spike(days[0].plusDays(1), hrv = -6) // back to 60: z = 0
        w.spike(days[1].plusDays(1), hrv = -12) // 54: z = -2
        val e = w.cards().card(CardKind.TYPE)!!.effect(EffectMetric.HRV)
        assertThat(e.sameDirection).isEqualTo(3)
        assertThat(e.effectSd).isEqualTo(0.8) // (0 - 2 + 2 + 2 + 2) / 5
    }

    @Test
    fun `the 28 day SD is the margin when valid and positive`() {
        val days = (0 until 5).map { k -> first.plusDays(k * 30L) }
        for (day in days) {
            val m = day.plusDays(1)
            for (i in 8L..28L) w.edit(m.minusDays(i)) { it.copy(hrvLastNight = if (i % 2 == 0L) 50 else 70) }
            w.session("yoga", day)
            w.spike(m, hrv = 6)
        }
        val window = (1L..28L).map { w.fake.days.getValue(days[0].plusDays(1).minusDays(it)).hrvLastNight!!.toDouble() }
        val mean = window.average()
        val sd = Math.sqrt(window.sumOf { (it - mean) * (it - mean) } / (window.size - 1))
        assertThat(sd).isGreaterThan(3.0)
        val e = w.cards().card(CardKind.TYPE)!!.effect(EffectMetric.HRV)
        assertThat(e.effectSd).isEqualTo(Math.round(6.0 / sd * 10) / 10.0)
    }

    @Test
    fun `a 28 day SD of zero falls back to the fixed margin`() {
        w.series("flat", first, hrv = 6)
        assertThat(w.cards().card(CardKind.TYPE, "flat")!!.headline!!.effectSd).isEqualTo(2.0)
    }

    @Test
    fun `a baseline too short for a 28 day SD falls back to the fixed margin`() {
        val start = w.firstDay.plusDays(4) // 4 days of history: 7d baseline valid, 28d baseline not
        for (k in 0 until 5L) {
            w.session("early", start.plusDays(k))
            if (k < 4) w.spike(start.plusDays(k + 1), hrv = 6)
        }
        w.spike(start.plusDays(0), hrv = 6)
        val e = w.cards().card(CardKind.TYPE, "early")!!.effect(EffectMetric.HRV)
        // mornings start+1..start+5; spikes at start, +1..+4 (value 66), 7d means over the available days, margin 3
        val deltas = (1..5).map { k ->
            val m = start.plusDays(k.toLong())
            val window = (1..7).map { m.minusDays(it.toLong()) }.filter { !it.isBefore(w.firstDay) }
            val values = window.map { if (it >= start && it <= start.plusDays(4)) 66.0 else 60.0 }
            (if (m <= start.plusDays(4)) 66.0 else 60.0) - values.average()
        }
        assertThat(e.sampleSize).isEqualTo(5)
        assertThat(e.effectSd).isEqualTo(Math.round(deltas.map { it / 3.0 }.average() * 10) / 10.0)
    }

    // ---------- eligibility ----------

    @Test
    fun `a session with another activity before the next morning is excluded counted and not listed`() {
        val days = w.series("yoga", first, count = 6, hrv = 6)
        w.session(null, days[5], hour = 18) // same evening, untyped: still an overlap
        val card = w.cards().card(CardKind.TYPE)!!
        assertThat(card.status).isEqualTo(CardStatus.OK)
        assertThat(card.sampleSize).isEqualTo(5)
        assertThat(card.excludedOverlap).isEqualTo(1)
        assertThat(card.groups.single().sessionCount).isEqualTo(5)
        assertThat(card.sessions).hasSize(5)
        assertThat(card.sessions.map { it.id }).doesNotContain(6L)
    }

    @Test
    fun `of two sessions on the same day the earlier is excluded and the later keeps the night`() {
        val days = w.series("yoga", first, count = 5, hrv = 6)
        val early = w.session("yoga", days[4], hour = 7)
        val card = w.cards().card(CardKind.TYPE)!!
        assertThat(card.excludedOverlap).isEqualTo(1)
        assertThat(card.sessions.map { it.id }).doesNotContain(early)
        assertThat(card.sessions).hasSize(5)
    }

    @Test
    fun `a session whose first morning is after today is neither listed nor counted as overlap`() {
        w.series("yoga", first, hrv = 6)
        w.session("yoga", w.today) // M1 = tomorrow
        val card = w.cards().card(CardKind.TYPE)!!
        assertThat(card.sessions).hasSize(5)
        assertThat(card.excludedOverlap).isEqualTo(0)
    }

    @Test
    fun `sessions without a type key never become a card`() {
        repeat(6) { w.session(null, first.plusDays(it * 30L)) }
        assertThat(w.cards()).isEmpty()
    }

    @Test
    fun `no sessions give no cards and read nothing else`() {
        assertThat(w.service().insights().cards).isEmpty()
        assertThat(w.inputs.daysCalls).isEqualTo(0)
    }

    @Test
    fun `asOf is today in the configured zone and minSessions is 5`() {
        val r = w.service().insights()
        assertThat(r.asOf).isEqualTo(w.today)
        assertThat(r.minSessions).isEqualTo(5)
    }

    // ---------- RECOVERY ----------

    private fun recovery(m1: Int, m2: Int, extra: (List<LocalDate>) -> Unit = {}): InsightCard {
        val days = w.series("run", first, hrv = m1)
        for (d in days) w.spike(d.plusDays(2), hrv = m2)
        extra(days)
        return w.cards().card(CardKind.RECOVERY, "run")!!
    }

    @Test
    fun `RECOVERY is MORNING_1 with SMALL strength when no metric dips`() {
        val card = recovery(0, 0)
        assertThat(card.status).isEqualTo(CardStatus.OK)
        assertThat(card.recoveredBy).isEqualTo(RecoveredBy.MORNING_1)
        assertThat(card.strength).isEqualTo(Strength.SMALL)
        assertThat(card.groups.map { it.key }).containsExactly(GroupKey.MORNING_1, GroupKey.MORNING_2)
        assertThat(card.sampleSize).isEqualTo(5)
    }

    @Test
    fun `RECOVERY is MORNING_2 when below normal at morning 1 and back at morning 2`() {
        val card = recovery(-9, 0)
        assertThat(card.recoveredBy).isEqualTo(RecoveredBy.MORNING_2)
        assertThat(card.strength).isEqualTo(Strength.CLEAR)
        assertThat(card.headline).isEqualTo(Headline(EffectMetric.HRV, -9.0, -3.0, Valence.WORSE))
    }

    @Test
    fun `RECOVERY is NOT_WITHIN_2 when still below normal at morning 2`() {
        val card = recovery(-9, -9)
        assertThat(card.recoveredBy).isEqualTo(RecoveredBy.NOT_WITHIN_2)
        assertThat(card.strength).isEqualTo(Strength.CLEAR)
    }

    @Test
    fun `RECOVERY headline is the worst metric at morning 1 by valence signed effect`() {
        val days = w.series("run", first, hrv = 3, rhr = 4) // HRV +1.0 sd better, RHR +2.0 sd worse
        assertThat(days).hasSize(5)
        val card = w.cards().card(CardKind.RECOVERY, "run")!!
        assertThat(card.headline!!.metric).isEqualTo(EffectMetric.RESTING_HR)
    }

    @Test
    fun `RECOVERY is NOT_ENOUGH_DATA with the smaller group when every metric lacks a value at one morning 2`() {
        val days = w.series("run", first, hrv = -9)
        val m2 = days[0].plusDays(2)
        w.edit(m2) { it.copy(hrvLastNight = null, restingHeartRate = null, sleepScore = null, sleepSeconds = null) }
        w.dropBattery(m2)
        val card = w.cards().card(CardKind.RECOVERY, "run")!!
        assertThat(card.status).isEqualTo(CardStatus.NOT_ENOUGH_DATA)
        assertThat(card.headline).isNull()
        assertThat(card.recoveredBy).isNull()
        assertThat(card.strength).isNull()
        assertThat(card.effect(EffectMetric.HRV, GroupKey.MORNING_1).sampleSize).isEqualTo(5)
        assertThat(card.effect(EffectMetric.HRV, GroupKey.MORNING_2).sampleSize).isEqualTo(4)
        assertThat(card.sampleSize).isEqualTo(4)
    }

    @Test
    fun `RECOVERY ignores a metric with five values at morning 1 and four at morning 2 (I11)`() {
        val days = w.series("run", first, hrv = -9) // HRV clearly worse at morning 1 (z -3)
        w.edit(days[0].plusDays(2)) { it.copy(hrvLastNight = null) } // HRV: 5 at morning 1, 4 at morning 2
        val card = w.cards().card(CardKind.RECOVERY, "run")!!
        assertThat(card.status).isEqualTo(CardStatus.OK)
        assertThat(card.effect(EffectMetric.HRV, GroupKey.MORNING_1).effectSd).isEqualTo(-3.0)
        assertThat(card.effect(EffectMetric.HRV, GroupKey.MORNING_2).sampleSize).isEqualTo(4)
        // HRV does not meet the RECOVERY sample rule: no "back to normal after 2 nights", no dip counted
        assertThat(card.recoveredBy).isEqualTo(RecoveredBy.MORNING_1)
        assertThat(card.strength).isEqualTo(Strength.SMALL)
        assertThat(card.headline!!.metric).isNotEqualTo(EffectMetric.HRV)
    }

    @Test
    fun `RECOVERY is NOT_ENOUGH_DATA when morning 2 is not reached yet`() {
        val days = w.series("run", first, count = 3, hrv = 0)
        w.session("run", w.today.minusDays(2)) // morning 2 = today: reached
        val card = w.cards().card(CardKind.RECOVERY, "run")!!
        assertThat(days).hasSize(3)
        assertThat(card.status).isEqualTo(CardStatus.NOT_ENOUGH_DATA)
        assertThat(card.headline).isNull()
        assertThat(card.recoveredBy).isNull()
        assertThat(card.sampleSize).isEqualTo(4)
    }

    @Test
    fun `an activity between morning 1 and morning 2 excludes a session from RECOVERY only`() {
        val days = w.series("run", first, count = 6, hrv = 0)
        w.session(null, days[5].plusDays(1), hour = 12)
        val cards = w.cards()
        val recovery = cards.card(CardKind.RECOVERY, "run")!!
        assertThat(recovery.sessions).hasSize(5)
        assertThat(recovery.excludedOverlap).isEqualTo(1)
        val type = cards.card(CardKind.TYPE, "run")!!
        assertThat(type.sessions).hasSize(6)
        assertThat(type.excludedOverlap).isEqualTo(0)
    }

    @Test
    fun `another session starting exactly at the end counts as overlap and one starting exactly at wake of morning 1 does not`() {
        val days = w.series("yoga", first, hrv = 6) // each session 10:00-11:00, wake 06:30
        w.session(null, days[4], hour = 11, minute = 0) // starts exactly at the end
        w.session(null, days[3].plusDays(1), hour = 6, minute = 30) // exactly Wake(M1) of session 3
        val card = w.cards().card(CardKind.TYPE)!!
        assertThat(card.excludedOverlap).isEqualTo(1)
        assertThat(card.sessions.map { it.id }).doesNotContain(5L).contains(4L)
    }

    @Test
    fun `an activity one minute before wake of morning 1 is an overlap`() {
        val days = w.series("yoga", first, hrv = 6)
        w.session(null, days[4].plusDays(1), hour = 6, minute = 29)
        val card = w.cards().card(CardKind.TYPE)!!
        assertThat(card.excludedOverlap).isEqualTo(1)
        assertThat(card.sessions.map { it.id }).doesNotContain(5L)
    }

    @Test
    fun `RECOVERY overlap window ends exactly at wake of morning 2 and a start at that instant is not an overlap`() {
        val days = w.series("run", first, hrv = 0)
        w.session(null, days[4].plusDays(2), hour = 6, minute = 30) // exactly Wake(M2)
        w.session(null, days[3].plusDays(2), hour = 6, minute = 29) // one minute before Wake(M2)
        val card = w.cards().card(CardKind.RECOVERY, "run")!!
        assertThat(card.excludedOverlap).isEqualTo(1)
        assertThat(card.sessions.map { it.id }).contains(5L).doesNotContain(4L)
    }

    @Test
    fun `without a sleep row the wake falls back to 12 00 local`() {
        val days = w.series("yoga", first, hrv = 6)
        val m1 = days[4].plusDays(1)
        w.edit(m1) { it.copy(sleepEnd = null) }
        w.session(null, m1, hour = 11, minute = 59) // before the fallback wake: overlap
        val before = w.cards().card(CardKind.TYPE)!!
        assertThat(before.excludedOverlap).isEqualTo(1)
        assertThat(before.sessions.map { it.id }).doesNotContain(5L)

        val w2 = InsightsWorld()
        val days2 = w2.series("yoga", first, hrv = 6)
        val m2 = days2[4].plusDays(1)
        w2.edit(m2) { it.copy(sleepEnd = null) }
        w2.session(null, m2, hour = 12, minute = 0) // exactly the fallback wake: no overlap
        val after = w2.cards().card(CardKind.TYPE)!!
        assertThat(after.excludedOverlap).isEqualTo(0)
        assertThat(after.sessions).hasSize(5)
    }

    // ---------- start_time_local (I12, ADR 0008 section 1) ----------

    @Test
    fun `a card session without start_time_local gets start_time in the zone and a present one is passed through`() {
        w.series("yoga", first, hrv = 6)
        w.session("yoga", first.plusDays(200), hour = 9, minute = 15, noLocal = true)
        w.session("yoga", first.plusDays(230), hour = 9, minute = 15, localOverride = java.time.LocalDateTime.of(2025, 9, 1, 3, 3))
        val sessions = w.cards().card(CardKind.TYPE)!!.sessions.associateBy { it.id }
        assertThat(sessions.getValue(6L).startTimeLocal).isEqualTo(java.time.LocalDateTime.of(first.plusDays(200), java.time.LocalTime.of(9, 15)))
        assertThat(sessions.getValue(7L).startTimeLocal).isEqualTo(java.time.LocalDateTime.of(2025, 9, 1, 3, 3))
    }

    @Test
    fun `TIME_OF_DAY groups by start_time in the zone and ignores a differing start_time_local`() {
        // zone time 11:59 / 17:00 but stored local says the opposite side of the boundary
        for (k in 0 until 5) {
            val m = first.plusDays(k * 60L)
            w.session("lift", m, hour = 11, minute = 59, localOverride = m.atTime(12, 30))
            val e = first.plusDays(30 + k * 60L)
            w.session("lift", e, hour = 17, minute = 0, localOverride = e.atTime(16, 30))
        }
        val card = w.cards().card(CardKind.TIME_OF_DAY, "lift")!!
        assertThat(card.groups.map { it.key to it.sessionCount }).containsExactly(GroupKey.MORNING to 5, GroupKey.EVENING to 5)
        assertThat(card.sessions.count { it.group == GroupKey.MORNING }).isEqualTo(5)
        assertThat(card.sessions.count { it.group == GroupKey.EVENING }).isEqualTo(5)
    }

    @Test
    fun `BACK_TO_BACK uses the zone date of start_time across local midnight and ignores start_time_local`() {
        for (k in 0 until 5) {
            val d = first.plusDays(k * 30L)
            // 23:30 on d-1 in the zone, stored local claims d 00:30; the next session is on d: back to back by the zone date
            w.session("ball", d.minusDays(1), hour = 23, minute = 30, localOverride = d.atTime(0, 30))
            w.session("ball", d, hour = 10)
        }
        val card = w.cards().card(CardKind.BACK_TO_BACK, "ball")!!
        assertThat(card.groups.first { it.key == GroupKey.BACK_TO_BACK }.sessionCount).isEqualTo(5)
        assertThat(card.groups.first { it.key == GroupKey.SINGLE }.sessionCount).isEqualTo(5)
    }

    // ---------- TIME_OF_DAY ----------

    @Test
    fun `TIME_OF_DAY compares evening with morning sessions using local time and leaves midday out`() {
        w.series("lift", LocalDate.of(2025, 2, 1), count = 7, stride = 60, hour = 11, minute = 59)
        w.varied("lift", LocalDate.of(2025, 3, 3), stride = 60, hour = 17, hrv = AROUND_6)
        w.session("lift", LocalDate.of(2026, 5, 10), hour = 12, minute = 0)
        w.session("lift", LocalDate.of(2026, 6, 10), hour = 16, minute = 59)
        val card = w.cards().card(CardKind.TIME_OF_DAY, "lift")!!
        assertThat(card.status).isEqualTo(CardStatus.OK)
        assertThat(card.groups.map { it.key to it.sessionCount }).containsExactly(GroupKey.MORNING to 7, GroupKey.EVENING to 7)
        assertThat(card.headline).isEqualTo(Headline(EffectMetric.HRV, 6.0, 2.0, Valence.BETTER))
        assertThat(card.strength).isEqualTo(Strength.CLEAR)
        assertThat(card.fixedDays).isFalse()
        assertThat(card.sampleSize).isEqualTo(7)
        assertThat(card.sessions).hasSize(14)
        assertThat(card.sessions.count { it.group == GroupKey.EVENING }).isEqualTo(7)
    }

    /** [InsightsWorld.series] with a value of its own for every morning. */
    private fun InsightsWorld.varied(type: String, first: LocalDate, stride: Long, hrv: List<Int>, hour: Int = 10): List<LocalDate> = hrv.mapIndexed { k, up ->
        val day = first.plusDays(k * stride)
        session(type, day, hour)
        spike(day.plusDays(1), hrv = up)
        day
    }

    @Test
    fun `TIME_OF_DAY is NOT_ENOUGH_DATA with the smaller group and absent without sessions in both groups`() {
        w.series("lift", LocalDate.of(2025, 2, 1), stride = 60, hour = 8)
        w.series("lift", LocalDate.of(2025, 3, 3), count = 3, stride = 60, hour = 19)
        val card = w.cards().card(CardKind.TIME_OF_DAY, "lift")!!
        assertThat(card.status).isEqualTo(CardStatus.NOT_ENOUGH_DATA)
        assertThat(card.sampleSize).isEqualTo(3)
        assertThat(card.headline).isNull()
        val w2 = InsightsWorld()
        w2.series("lift", first, hour = 8)
        assertThat(w2.cards().card(CardKind.TIME_OF_DAY, "lift")).isNull()
    }

    // ---------- BACK_TO_BACK ----------

    /** Two "ball" days in a row every 30 days, with an HRV spike of [hrv] on the morning after the second one. */
    private fun pairs(hrv: List<Int> = List(5) { 6 }): List<LocalDate> =
        hrv.mapIndexed { k, up ->
            val d = first.plusDays(k * 30L)
            w.session("ball", d.minusDays(1))
            w.session("ball", d)
            w.spike(d.plusDays(1), hrv = up)
            d
        }

    @Test
    fun `BACK_TO_BACK groups sessions after a same type session the previous local date apart from single ones`() {
        pairs(AROUND_6)
        val card = w.cards().card(CardKind.BACK_TO_BACK, "ball")!!
        assertThat(card.status).isEqualTo(CardStatus.OK)
        assertThat(card.groups.map { it.key to it.sessionCount }).containsExactly(GroupKey.BACK_TO_BACK to 7, GroupKey.SINGLE to 7)
        assertThat(card.headline).isEqualTo(Headline(EffectMetric.HRV, 6.0, 2.0, Valence.BETTER))
        assertThat(card.strength).isEqualTo(Strength.CLEAR)
        assertThat(card.effect(EffectMetric.HRV, GroupKey.SINGLE).effectSd).isEqualTo(0.0)
        assertThat(card.sessions.count { it.group == GroupKey.BACK_TO_BACK }).isEqualTo(7)
        assertThat(card.sessions.count { it.group == GroupKey.SINGLE }).isEqualTo(7)
    }

    @Test
    fun `BACK_TO_BACK ignores a previous day session of another type and absent without any pair`() {
        for (k in 0 until 5) {
            val d = first.plusDays(k * 30L)
            w.session("other", d.minusDays(1))
            w.session("ball", d)
        }
        assertThat(w.cards().card(CardKind.BACK_TO_BACK, "ball")).isNull()
    }

    @Test
    fun `an overlap excluded previous day session still makes the next day back to back`() {
        val days = pairs()
        w.session(null, days[0].minusDays(1), hour = 18) // overlaps the day before's session
        val card = w.cards().card(CardKind.BACK_TO_BACK, "ball")!!
        assertThat(card.groups.first { it.key == GroupKey.BACK_TO_BACK }.sessionCount).isEqualTo(5)
        assertThat(card.groups.first { it.key == GroupKey.SINGLE }.sessionCount).isEqualTo(4)
        assertThat(card.excludedOverlap).isEqualTo(1)
    }

    @Test
    fun `BACK_TO_BACK with fewer than five pairs is NOT_ENOUGH_DATA`() {
        for (k in 0 until 3) {
            val d = first.plusDays(k * 30L)
            w.session("ball", d.minusDays(1))
            w.session("ball", d)
        }
        val card = w.cards().card(CardKind.BACK_TO_BACK, "ball")!!
        assertThat(card.status).isEqualTo(CardStatus.NOT_ENOUGH_DATA)
        assertThat(card.sampleSize).isEqualTo(3)
    }

    @Test
    fun `BACK_TO_BACK NOT_ENOUGH_DATA sampleSize is the BACK_TO_BACK group's and ignores the smaller SINGLE group (I13)`() {
        for (k in 0 until 2) {
            val d = first.plusDays(k * 30L)
            w.session("ball", d.minusDays(2)) // single
            w.session("ball", d.minusDays(1)) // back to back
            w.session("ball", d) // back to back
        }
        val card = w.cards().card(CardKind.BACK_TO_BACK, "ball")!!
        assertThat(card.groups.first { it.key == GroupKey.BACK_TO_BACK }.sessionCount).isEqualTo(4)
        assertThat(card.groups.first { it.key == GroupKey.SINGLE }.sessionCount).isEqualTo(2)
        assertThat(card.status).isEqualTo(CardStatus.NOT_ENOUGH_DATA)
        assertThat(card.sampleSize).isEqualTo(4)
    }

    // ---------- top cards ----------

    @Test
    fun `topCards and dashboardCards use the OK and CLEAR cards only`() {
        w.series("yoga", first, hrv = 6)
        w.series("walk", first.plusDays(1), hrv = 0)
        val service = w.service()
        val top = service.dashboardCards()
        assertThat(top).isNotEmpty().allMatch { it.status == CardStatus.OK && it.strength == Strength.CLEAR }
        assertThat(service.topCards(service.insights())).isEqualTo(top)
    }

    @Test
    fun `dashboardCards is empty without a clear card`() {
        w.series("walk", first, hrv = 0)
        assertThat(w.service().dashboardCards()).isEmpty()
    }

    // ---------- I9: equals the dashboard, bounded reads ----------

    @Test
    fun `per session delta and margin equal the dashboard deltaVs7d and baseline28d sd including fallback margins`() {
        val wd = InsightsWorld()
        // noisy HRV/score/sleep/BB, flat resting HR (SD 0 -> fallback), early dates (< 14 baseline days -> no SD)
        var d = wd.firstDay
        while (!d.isAfter(wd.today)) {
            val n = d.toEpochDay()
            wd.edit(d) { it.copy(hrvLastNight = (50 + n * 7 % 13).toInt(), sleepScore = (70 + n * 5 % 11).toInt(), sleepSeconds = (25000 + n * 311 % 4000).toInt()) }
            d = d.plusDays(1)
        }
        val service = wd.service()
        wd.fake.samples.clear()
        var dd = wd.firstDay
        while (!dd.isAfter(wd.today)) {
            wd.fake.samples += BodyBatterySample(wd.wake(dd), (60 + dd.toEpochDay() * 5 % 17).toInt())
            dd = dd.plusDays(1)
        }
        val series = service.loadSeries(dev.opencoach.core.TEST_USER, wd.firstDay, wd.today)
        val dashboard = DashboardService(wd.fake)
        val samples = listOf(wd.firstDay.plusDays(5), wd.firstDay.plusDays(40), LocalDate.of(2025, 9, 9), wd.today.minusDays(1))
        for (m in samples) {
            val dash = dashboard.dashboard(m)
            val expected = mapOf(
                EffectMetric.HRV to dash.hrv.lastNight,
                EffectMetric.RESTING_HR to dash.restingHeartRate,
                EffectMetric.SLEEP_SCORE to dash.sleep.score,
                EffectMetric.SLEEP_DURATION to dash.sleep.duration,
                EffectMetric.BODY_BATTERY_AT_WAKE to dash.bodyBattery.atWake,
            )
            for ((metric, dm) in expected) {
                val obs = series.observation(metric, m)
                assertThat(obs?.delta?.let { Math.round(it * 10) / 10.0 }).`as`("$metric delta at $m").isEqualTo(dm.deltaVs7d)
                if (obs != null) {
                    val sd = dm.baseline28d.sd
                    val expectedMargin = if (dm.baseline28d.valid && sd != null && sd > 0.0) sd else metric.fallbackMargin
                    assertThat(obs.margin).`as`("$metric margin at $m").isCloseTo(expectedMargin, Offset.offset(0.051))
                }
            }
        }
        // the sample dates really cover a valid-SD date and fallback dates
        val noisy = dashboard.dashboard(LocalDate.of(2025, 9, 9))
        assertThat(noisy.hrv.lastNight.baseline28d.sd).isGreaterThan(0.0)
        assertThat(series.observation(EffectMetric.RESTING_HR, LocalDate.of(2025, 9, 9))!!.margin).isEqualTo(2.0)
        assertThat(series.observation(EffectMetric.HRV, wd.firstDay.plusDays(5))!!.margin).isEqualTo(3.0)
    }

    @Test
    fun `the number of reads does not grow with the number of sessions`() {
        w.series("yoga", first, count = 5, stride = 10, hrv = 6)
        w.service().insights()
        val small = Triple(w.queries.calls, w.inputs.daysCalls, w.inputs.sampleCalls)

        val big = InsightsWorld()
        big.series("yoga", first, count = 20, stride = 10, hrv = 6)
        big.series("run", first.plusDays(3), count = 20, stride = 10)
        big.service().insights()
        assertThat(Triple(big.queries.calls, big.inputs.daysCalls, big.inputs.sampleCalls)).isEqualTo(small).isEqualTo(Triple(1, 1, 1))
    }

    private companion object {
        /** Seven spikes with a mean of 6: a group of equal values has no spread, and then nothing is proven (ADR 0008 amendment #337). */
        val AROUND_6 = listOf(4, 8, 5, 7, 6, 6, 6)
    }
}
