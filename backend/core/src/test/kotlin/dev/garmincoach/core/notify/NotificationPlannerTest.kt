package dev.garmincoach.core.notify

import dev.garmincoach.core.planner.WeightDirection
import dev.garmincoach.core.weight.WeightGrip
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.time.Clock
import java.time.DayOfWeek
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId

/** The core-logic acceptance items 1-9 of the PO doc section 6, the T5 rules and the defaults, one behaviour per test. Sync zone Amsterdam. */
class NotificationPlannerTest {
    private val zone = ZoneId.of("Europe/Amsterdam")
    private val planner = NotificationPlanner(Clock.systemUTC(), zone)

    private fun at(local: String): Instant = LocalDateTime.parse(local).atZone(zone).toInstant()

    /** Wednesday 2 December 2026; 6 December is a Sunday. */
    private val subscribed = at("2026-11-01T12:00")

    private val base = NotificationSettings(
        enabled = true,
        types = PushTypes(workout = true, weighIn = true, bodyCheck = true, garmin = true, week = true),
        weighCadence = WeighCadence.WEEKLY,
        quietFrom = LocalTime.of(21, 30),
        quietTo = LocalTime.of(7, 0),
        dailyCap = 2,
        details = false,
        pausedUntil = null,
        language = "nl",
    )

    private fun only(vararg types: PushType) = base.copy(
        types = PushTypes(
            workout = PushType.WORKOUT in types, weighIn = PushType.WEIGH_IN in types, bodyCheck = PushType.BODY_CHECK in types,
            garmin = PushType.GARMIN in types, week = PushType.WEEK in types,
        ),
        weighCadence = if (PushType.WEIGH_IN in types) WeighCadence.WEEKLY else WeighCadence.OFF,
    )

    private fun activity(id: Long, endLocal: String, minutes: Long = 45, typeKey: String = "running", meters: Double? = 8000.0): NotifyActivity {
        val end = at(endLocal)
        val start = end.minus(Duration.ofMinutes(minutes))
        return NotifyActivity(id, typeKey, start, start.atZone(zone).toLocalDate(), minutes * 60.0, meters)
    }

    private fun snapshot(vararg activities: NotifyActivity, lastWeighIn: LocalDate? = null, followUps: List<BodyFollowUp> = emptyList(), garmin: GarminHealth = GarminHealth(null, null, null)) =
        NotificationSnapshot(activities.toList(), lastWeighIn, followUps, garmin, subscribed)

    private fun sent(type: PushType, subject: String, local: String) = SentPush(type, subject, at(local), LocalDateTime.parse(local).toLocalDate())

    // ---------------------------------------------------------------------------------------- 1. first sync, re-sync

    @Test
    fun `a backfill sends nothing, activities that ended before the first subscription never notify`() {
        val backfill = (1L..30L).map { activity(it, "2026-10-${(it % 28 + 1).toString().padStart(2, '0')}T18:00") } +
            activity(99, "2026-11-01T11:59")
        val snap = NotificationSnapshot(backfill, firstSubscriptionAt = subscribed)

        assertThat(planner.plan(only(PushType.WORKOUT), emptyList(), snap, at("2026-11-01T12:05"))).isNull()
        assertThat(planner.plan(only(PushType.WORKOUT), emptyList(), snap, at("2026-11-01T18:00"))).isNull()
    }

    @Test
    fun `an overlap re-sync of an activity that was pushed never sends a second T1`() {
        val run = activity(7, "2026-12-02T10:00")
        val first = planner.plan(only(PushType.WORKOUT), emptyList(), snapshot(run), at("2026-12-02T10:15"))
        assertThat(first?.subjects).containsExactly("7")

        val ledger = listOf(SentPush(PushType.WORKOUT, "7", at("2026-12-02T10:15"), LocalDate.parse("2026-12-02")))
        assertThat(planner.plan(only(PushType.WORKOUT), ledger, snapshot(run), at("2026-12-02T12:00"))).isNull()
    }

    @Test
    fun `T1 goes no earlier than 10 minutes after the end`() {
        val run = activity(7, "2026-12-02T10:00")
        assertThat(planner.plan(only(PushType.WORKOUT), emptyList(), snapshot(run), at("2026-12-02T10:09"))).isNull()
        assertThat(planner.plan(only(PushType.WORKOUT), emptyList(), snapshot(run), at("2026-12-02T10:10"))?.type).isEqualTo(PushType.WORKOUT)
    }

    // ---------------------------------------------------------------------------------------- 2. the 12-hour window

    @Test
    fun `a workout that ended 13 h before the end of quiet hours sends nothing, one that ended 11 h before gets the yesterday title`() {
        val late = activity(1, "2026-12-01T18:00")
        val evening = activity(2, "2026-12-01T20:00")

        assertThat(planner.plan(only(PushType.WORKOUT), emptyList(), snapshot(late), at("2026-12-01T22:00"))).describedAs("held: quiet hours").isNull()
        assertThat(planner.plan(only(PushType.WORKOUT), emptyList(), snapshot(late), at("2026-12-02T07:00"))).describedAs("13 h: dropped").isNull()
        val push = planner.plan(only(PushType.WORKOUT), emptyList(), snapshot(evening), at("2026-12-02T07:00"))
        assertThat(push?.subjects).containsExactly("2")
        assertThat(push?.payload?.title).isEqualTo("Training van gisteren binnengekomen")
    }

    // ---------------------------------------------------------------------------------------- 3. merged

    @Test
    fun `two new activities in one run make one push with both subjects`() {
        val push = planner.plan(only(PushType.WORKOUT), emptyList(), snapshot(activity(1, "2026-12-02T08:00"), activity(2, "2026-12-02T09:00")), at("2026-12-02T10:00"))

        assertThat(push?.subjects).containsExactly("1", "2")
        assertThat(push?.payload?.title).isEqualTo("2 trainingen binnengekomen")
        assertThat(push?.payload?.actions).isEmpty()
    }

    @Test
    fun `with details on a single new workout gets its numbers and the highlight`() {
        val history = (1L..5L).map { activity(it, "2026-0${it + 1}-10T08:00", meters = 5000.0) }
        val longest = activity(10, "2026-12-02T09:00", meters = 21_100.0, minutes = 125)
        val push = planner.plan(only(PushType.WORKOUT).copy(details = true), emptyList(), NotificationSnapshot(history + longest, firstSubscriptionAt = subscribed), at("2026-12-02T09:30"))

        assertThat(push?.payload?.title).isEqualTo("Hardlopen binnengekomen: 21,1 km, 2 u 5 min")
        assertThat(push?.payload?.body).isEqualTo("Je langste dit jaar. Hoe ging het?")
    }

    @Test
    fun `the highlight takes the first match, longest this year before this month before the count`() {
        fun a(id: Long, date: String, km: Double) = NotifyActivity(id, "running", LocalDateTime.parse(date + "T08:00").atZone(zone).toInstant(), LocalDate.parse(date), 1800.0, km * 1000)
        val year = listOf(a(1, "2026-01-05", 30.0), a(2, "2026-02-05", 5.0), a(3, "2026-03-05", 5.0), a(4, "2026-04-05", 5.0), a(5, "2026-05-05", 5.0))
        val month = listOf(a(6, "2026-12-01", 3.0), a(7, "2026-12-01", 4.0), a(8, "2026-12-02", 4.5))
        val now = a(9, "2026-12-03", 10.0)

        assertThat(PushCandidates.highlight(now, year + month + now)).isEqualTo(Highlight.LongestMonth)
        assertThat(PushCandidates.highlight(now.copy(distanceMeters = 31_000.0), year + month + now)).isEqualTo(Highlight.LongestYear)
        val fifth = a(20, "2026-12-03", 1.0)
        val four = (11L..14L).map { NotifyActivity(it, "yoga", Instant.parse("2026-12-01T0${it - 10}:00:00Z"), LocalDate.parse("2026-12-01"), 600.0, null) }
        assertThat(PushCandidates.highlight(fifth, four + fifth)).isEqualTo(Highlight.CountMonth(5))
        assertThat(PushCandidates.highlight(fifth, four.drop(1) + fifth)).isNull()
    }

    // ---------------------------------------------------------------------------------------- 5. T2

    private val sunday = "2026-12-06"

    @Test
    fun `T2 without a plan a LOSE user who last weighed 8 days ago gets one push and none the next week while no new weigh-in arrives`() {
        val last = LocalDate.parse("2026-11-28")
        val push = planner.plan(only(PushType.WEIGH_IN), emptyList(), snapshot(lastWeighIn = last), at("${sunday}T09:00"))
        assertThat(push?.type).isEqualTo(PushType.WEIGH_IN)
        assertThat(push?.subjects).containsExactly("2026-11-28")
        assertThat(push?.payload?.url).isEqualTo("/gewicht")

        val ledger = listOf(sent(PushType.WEIGH_IN, "2026-11-28", "${sunday}T09:00"))
        assertThat(planner.plan(only(PushType.WEIGH_IN), ledger, snapshot(lastWeighIn = last), at("2026-12-13T09:00"))).isNull()
        assertThat(planner.plan(only(PushType.WEIGH_IN), ledger, snapshot(lastWeighIn = LocalDate.parse("2026-12-05")), at("2026-12-13T09:00")))
            .describedAs("a new weigh-in opens a new gap").isNotNull()
    }

    @Test
    fun `T2 without a plan goes on any day once the gap is N days, from quiet-hours end plus 30 minutes, never for a daily weigher`() {
        val last = LocalDate.parse("2026-11-20")
        assertThat(planner.plan(only(PushType.WEIGH_IN), emptyList(), snapshot(lastWeighIn = last), at("2026-12-04T09:00"))?.subjects)
            .describedAs("F25.3: no weigh day any more, a Friday will do").containsExactly("2026-11-20")
        assertThat(planner.plan(only(PushType.WEIGH_IN), emptyList(), snapshot(lastWeighIn = last), at("${sunday}T07:29"))).isNull()
        assertThat(planner.plan(only(PushType.WEIGH_IN), emptyList(), snapshot(lastWeighIn = last), at("${sunday}T07:30"))).isNotNull()
        assertThat(planner.plan(only(PushType.WEIGH_IN), emptyList(), snapshot(lastWeighIn = LocalDate.parse("2026-11-27")), at("2026-12-03T09:00")))
            .describedAs("6 days, N = 7").isNull()
        assertThat(planner.plan(only(PushType.WEIGH_IN), emptyList(), snapshot(lastWeighIn = LocalDate.parse("2026-12-05")), at("${sunday}T09:00")))
            .describedAs("weighed yesterday").isNull()
        val biweekly = only(PushType.WEIGH_IN).copy(weighCadence = WeighCadence.BIWEEKLY)
        assertThat(planner.plan(biweekly, emptyList(), snapshot(lastWeighIn = LocalDate.parse("2026-11-26")), at("${sunday}T09:00"))).describedAs("10 days, N = 14").isNull()
        assertThat(planner.plan(only(PushType.WEIGH_IN).copy(weighCadence = WeighCadence.OFF), emptyList(), snapshot(lastWeighIn = last), at("${sunday}T09:00"))).isNull()
    }

    // ---------------------------------------------------------------------------------------- 5b. T2 extra mode (ADR 0031 A5)

    private fun learning(lastWeighIn: LocalDate?, completeLogDays: Int = 10, grip: WeightGrip? = WeightGrip.NOISY, followUps: List<BodyFollowUp> = emptyList()) =
        NotificationSnapshot(lastWeighIn = lastWeighIn, followUps = followUps, firstSubscriptionAt = subscribed, completeLogDays = completeLogDays, weightGrip = grip)

    @Test
    fun `A5 with a NOISY grip while learning T2 asks on any day once the last weigh-in is 2 days old, with the extra body`() {
        val last = LocalDate.parse("2026-11-30") // Monday; no plan, the regular gap is 7 days
        assertThat(planner.plan(only(PushType.WEIGH_IN), emptyList(), learning(last), at("2026-12-01T09:00"))).describedAs("1 day old").isNull()

        val push = planner.plan(only(PushType.WEIGH_IN), emptyList(), learning(last), at("2026-12-02T09:00"))

        assertThat(push?.type).isEqualTo(PushType.WEIGH_IN)
        assertThat(push?.subjects).describedAs("F24.8.4: its own subject").containsExactly("extra:2026-11-30")
        assertThat(push?.payload).isEqualTo(PushPayload("weighIn", "Weegmoment", "Een extra keer wegen helpt deze week.", "/gewicht", "weighIn"))
        assertThat(planner.plan(only(PushType.WEIGH_IN).copy(language = "en"), emptyList(), learning(last), at("2026-12-02T09:00"))?.payload?.body)
            .isEqualTo("One extra weigh-in helps this week.")
        assertThat(planner.plan(only(PushType.WEIGH_IN), emptyList(), learning(last), at("2026-12-02T07:29"))).describedAs("quiet end + 30 min holds").isNull()
    }

    @Test
    fun `A5 extra mode needs 7 complete log days and a NOISY grip, and ends with OK or SPARSE`() {
        val last = LocalDate.parse("2026-11-30")
        val wednesday = at("2026-12-02T09:00")

        assertThat(planner.plan(only(PushType.WEIGH_IN), emptyList(), learning(last, completeLogDays = 6), wednesday)).describedAs("not learning").isNull()
        assertThat(planner.plan(only(PushType.WEIGH_IN), emptyList(), learning(last, completeLogDays = 7), wednesday)).isNotNull()
        assertThat(planner.plan(only(PushType.WEIGH_IN), emptyList(), learning(last, grip = WeightGrip.OK), wednesday)).describedAs("grip OK").isNull()
        assertThat(planner.plan(only(PushType.WEIGH_IN), emptyList(), learning(last, grip = WeightGrip.SPARSE), wednesday)).describedAs("SPARSE: the cadence").isNull()
        assertThat(planner.plan(only(PushType.WEIGH_IN), emptyList(), learning(last, grip = null), wednesday)).isNull()
        val off = only(PushType.WEIGH_IN).copy(weighCadence = WeighCadence.OFF)
        assertThat(planner.plan(off, emptyList(), learning(last), wednesday)).describedAs("cadence OFF").isNull()
        // SPARSE after the gap: the regular push with the regular body
        val regular = planner.plan(only(PushType.WEIGH_IN), emptyList(), learning(LocalDate.parse("2026-11-28"), grip = WeightGrip.SPARSE), at("${sunday}T09:00"))
        assertThat(regular?.payload?.body).isEqualTo("Als het uitkomt: op je weegschaal of in Garmin Connect. Eén keer is genoeg.")
    }

    @Test
    fun `A5 at most 3 T2 pushes per ISO week, the regular one included, and the week before does not count`() {
        val last = LocalDate.parse("2026-12-03") // Thursday
        val saturday = at("2026-12-05T09:00") // 2 days after
        val twoThisWeek = listOf(
            sent(PushType.WEIGH_IN, "2026-11-28", "2026-11-30T09:00"),
            sent(PushType.WEIGH_IN, "2026-12-01", "2026-12-03T08:00"),
        )
        assertThat(planner.plan(only(PushType.WEIGH_IN), twoThisWeek, learning(last), saturday)).describedAs("2 this week").isNotNull()

        val three = twoThisWeek + sent(PushType.WEIGH_IN, "2026-11-20", "2026-12-01T09:00")
        assertThat(planner.plan(only(PushType.WEIGH_IN), three, learning(last), saturday)).describedAs("3 this week").isNull()
        assertThat(planner.plan(only(PushType.WEIGH_IN), three, learning(last), at("2026-12-07T09:00"))).describedAs("a new ISO week").isNotNull()
        val lastWeek = listOf("2026-11-23T09:00", "2026-11-25T09:00", "2026-11-29T09:00").mapIndexed { i, t -> sent(PushType.WEIGH_IN, "old-$i", t) }
        assertThat(planner.plan(only(PushType.WEIGH_IN), lastWeek, learning(last), saturday)).describedAs("the week before").isNotNull()
    }

    @Test
    fun `A5 extra mode keeps the rest of T2, once per gap and never on a T3 day`() {
        val last = LocalDate.parse("2026-11-30")
        val sentOnce = listOf(sent(PushType.WEIGH_IN, "extra:2026-11-30", "2026-12-02T09:00"))
        assertThat(planner.plan(only(PushType.WEIGH_IN), sentOnce, learning(last), at("2026-12-04T09:00"))).describedAs("same gap").isNull()
        assertThat(planner.plan(only(PushType.WEIGH_IN), sentOnce, learning(LocalDate.parse("2026-12-02")), at("2026-12-04T09:00"))?.subjects)
            .describedAs("a new weigh-in opens a new gap").containsExactly("extra:2026-12-02")

        val both = only(PushType.BODY_CHECK, PushType.WEIGH_IN)
        val knee = BodyFollowUp("knee-left", LocalDate.parse("2026-11-25"))
        assertThat(planner.plan(both, emptyList(), learning(last, followUps = listOf(knee)), at("2026-12-02T08:00"))).describedAs("T3 due later today").isNull()
    }

    @Test
    fun `F24 8 4 an extra push is additive, the regular weigh-day reminder of the same gap still comes`() {
        val last = LocalDate.parse("2026-11-28") // Saturday; no plan, the regular push is due from Saturday 5 December
        val extra = checkNotNull(planner.plan(only(PushType.WEIGH_IN), emptyList(), learning(last), at("2026-12-02T09:00")))
        val extraSent = extra.subjects.map { sent(PushType.WEIGH_IN, it, "2026-12-02T09:00") }
        assertThat(extra.subjects).containsExactly("extra:2026-11-28")

        val regular = planner.plan(only(PushType.WEIGH_IN), extraSent, learning(last), at("${sunday}T09:00"))

        assertThat(regular?.subjects).containsExactly("2026-11-28")
        assertThat(regular?.payload?.body).describedAs("extra mode: every T2 has the extra body (F24.7)").isEqualTo("Een extra keer wegen helpt deze week.")
        val both = extraSent + sent(PushType.WEIGH_IN, "2026-11-28", "${sunday}T09:00")
        assertThat(planner.plan(only(PushType.WEIGH_IN), both, learning(last), at("2026-12-08T09:00"))).describedAs("both sent: nothing more this gap").isNull()
        // the regular push is due first once the gap is 7 days; the extra of the gap is then not sent the same day
        val first = planner.plan(only(PushType.WEIGH_IN), emptyList(), learning(last), at("${sunday}T09:00"))
        assertThat(first?.subjects).containsExactly("2026-11-28")
        assertThat(planner.plan(only(PushType.WEIGH_IN), listOf(sent(PushType.WEIGH_IN, "2026-11-28", "${sunday}T09:00")), learning(last), at("${sunday}T15:00")))
            .describedAs("never twice a day").isNull()
    }

    @Test
    fun `F24 8 4 in extra mode no T2 on the local day after a day with one, also when a late weigh-in opens a new gap`() {
        val pushedWednesday = listOf(sent(PushType.WEIGH_IN, "extra:2026-11-30", "2026-12-02T09:00"))
        // Thursday: a weigh-in of Tuesday synced late, 2 days old, a new gap
        val late = learning(LocalDate.parse("2026-12-01"))

        assertThat(planner.plan(only(PushType.WEIGH_IN), pushedWednesday, late, at("2026-12-03T09:00"))).describedAs("Thursday after Wednesday").isNull()
        assertThat(planner.plan(only(PushType.WEIGH_IN), pushedWednesday, late, at("2026-12-04T09:00"))?.subjects).describedAs("Friday")
            .containsExactly("extra:2026-12-01")
        val regularMode = learning(LocalDate.parse("2026-11-20"), grip = WeightGrip.OK)
        val pushedSaturday = listOf(sent(PushType.WEIGH_IN, "2026-11-13", "2026-12-05T09:00"))
        assertThat(planner.plan(only(PushType.WEIGH_IN), pushedSaturday, regularMode, at("${sunday}T09:00"))).describedAs("outside extra mode the rule does not apply").isNotNull()
    }

    // ---------------------------------------------------------------------------------------- 5c. T2 plan mode (ADR 0031 A6)

    /** Monday, Wednesday, Friday; 2 December 2026 is a Wednesday. */
    private val mwf = setOf(DayOfWeek.MONDAY, DayOfWeek.WEDNESDAY, DayOfWeek.FRIDAY)
    private fun plan(days: Set<DayOfWeek> = mwf) = only(PushType.WEIGH_IN).copy(weighDays = days)

    @Test
    fun `A6 on a planned day T2 is due from quiet end plus 30 minutes until 12 00, with subject plan date and the regular body`() {
        val last = LocalDate.parse("2026-11-30") // weighed Monday: the gap does not matter with a plan
        assertThat(planner.plan(plan(), emptyList(), snapshot(lastWeighIn = last), at("2026-12-02T07:29"))).isNull()
        val push = planner.plan(plan(), emptyList(), snapshot(lastWeighIn = last), at("2026-12-02T07:30"))
        assertThat(push?.subjects).containsExactly("plan:2026-12-02")
        assertThat(push?.payload).isEqualTo(
            PushPayload("weighIn", "Weegmoment", "Als het uitkomt: op je weegschaal of in Garmin Connect. Eén keer is genoeg.", "/gewicht", "weighIn"),
        )
        assertThat(planner.plan(plan(), emptyList(), snapshot(lastWeighIn = last), at("2026-12-02T11:55"))).isNotNull()
        assertThat(planner.plan(plan(), emptyList(), snapshot(lastWeighIn = last), at("2026-12-02T12:00"))).describedAs("12:00: the window is over").isNull()
        assertThat(planner.plan(plan(), emptyList(), snapshot(lastWeighIn = null), at("2026-12-02T09:00"))?.subjects).describedAs("never weighed").containsExactly("plan:2026-12-02")
    }

    @Test
    fun `A6 only on a planned day, only while no weigh-in of that date exists, and once per date`() {
        assertThat(planner.plan(plan(), emptyList(), snapshot(lastWeighIn = LocalDate.parse("2026-11-20")), at("2026-12-03T09:00")))
            .describedAs("Thursday is not planned, however long the gap").isNull()
        assertThat(planner.plan(plan(), emptyList(), snapshot(lastWeighIn = LocalDate.parse("2026-12-02")), at("2026-12-02T09:00")))
            .describedAs("weighed this morning").isNull()
        val sentToday = listOf(sent(PushType.WEIGH_IN, "plan:2026-12-02", "2026-12-02T07:30"))
        assertThat(planner.plan(plan(), sentToday, snapshot(lastWeighIn = LocalDate.parse("2026-11-30")), at("2026-12-02T10:00"))).isNull()
        assertThat(planner.plan(plan(setOf(DayOfWeek.WEDNESDAY)), sentToday, snapshot(lastWeighIn = LocalDate.parse("2026-11-30")), at("2026-12-02T10:00")))
            .describedAs("editing the plan never sends twice").isNull()
        assertThat(planner.plan(plan().copy(weighCadence = WeighCadence.OFF), emptyList(), snapshot(lastWeighIn = null), at("2026-12-02T09:00")))
            .describedAs("OFF stays T2 off").isNull()
    }

    @Test
    fun `A6 a planned push held all morning is never moved to the next day, also when the next day is planned too`() {
        val wedThu = plan(setOf(DayOfWeek.WEDNESDAY, DayOfWeek.THURSDAY)).copy(dailyCap = 1)
        val ledger = mutableListOf(sent(PushType.GARMIN, "since:x", "2026-12-02T07:00")) // Wednesday's cap is full
        val snap = snapshot(lastWeighIn = LocalDate.parse("2026-11-25"))
        val pushes = mutableListOf<Pair<List<String>, Instant>>()
        var t = at("2026-12-02T07:00")
        while (t.isBefore(at("2026-12-04T00:00"))) {
            planner.plan(wedThu, ledger, snap, t)?.let { p ->
                pushes += p.subjects to t
                ledger += p.subjects.map { SentPush(p.type, it, t, t.atZone(zone).toLocalDate()) }
            }
            t = t.plus(Duration.ofMinutes(5))
        }
        assertThat(pushes).describedAs("Wednesday's push is gone; Thursday gets only its own, at its window start")
            .containsExactly(listOf("plan:2026-12-03") to at("2026-12-03T07:30"))
    }

    @Test
    fun `A6 the window is at least 2 hours, a late quiet end gives quiet end plus 30 minutes plus 2 hours`() {
        val snap = snapshot(lastWeighIn = null)
        val late = plan().copy(quietFrom = LocalTime.of(23, 0), quietTo = LocalTime.of(10, 30))
        assertThat(planner.plan(late, emptyList(), snap, at("2026-12-02T10:59"))).isNull()
        assertThat(planner.plan(late, emptyList(), snap, at("2026-12-02T11:00"))).isNotNull()
        assertThat(planner.plan(late, emptyList(), snap, at("2026-12-02T12:55"))).isNotNull()
        assertThat(planner.plan(late, emptyList(), snap, at("2026-12-02T13:00"))).isNull()
        assertThat(PushCandidates.planWindow(LocalDate.parse("2026-12-02"), zone, LocalTime.of(21, 30), LocalTime.of(9, 45)))
            .describedAs("quiet end 09:45: 10:15 to 12:15").isEqualTo(at("2026-12-02T10:15") to at("2026-12-02T12:15"))
        assertThat(PushCandidates.planWindow(LocalDate.parse("2026-12-02"), zone, LocalTime.of(21, 30), LocalTime.of(11, 0)))
            .describedAs("11:00 is still a morning end").isEqualTo(at("2026-12-02T11:30") to at("2026-12-02T13:30"))
        assertThat(PushCandidates.planWindow(LocalDate.parse("2026-12-02"), zone, LocalTime.of(21, 30), LocalTime.of(4, 0)).first)
            .describedAs("04:00 is too").isEqualTo(at("2026-12-02T04:30"))
    }

    @Test
    fun `A8 1 without quiet hours or with a quiet end outside 04 00-11 00 the window starts at 07 30, never at night`() {
        val snap = snapshot(lastWeighIn = null)
        val wednesday = LocalDate.parse("2026-12-02")
        val morning = at("2026-12-02T07:30") to at("2026-12-02T12:00")
        for ((from, to) in listOf("00:00" to "00:00", "21:30" to "21:30", "23:00" to "01:00", "13:00" to "15:00", "22:00" to "03:59")) {
            val settings = plan().copy(quietFrom = LocalTime.parse(from), quietTo = LocalTime.parse(to))
            assertThat(PushCandidates.planWindow(wednesday, zone, settings.quietFrom, settings.quietTo)).describedAs("$from-$to").isEqualTo(morning)
            val pushes = generateSequence(at("2026-12-02T00:00")) { it.plus(Duration.ofMinutes(5)) }.takeWhile { it.isBefore(at("2026-12-03T00:00")) }
                .filter { planner.plan(settings, emptyList(), snap, it) != null }.toList()
            assertThat(pushes.first()).describedAs("$from-$to: the first moment due").isEqualTo(at("2026-12-02T07:30"))
            assertThat(pushes.last()).describedAs("$from-$to: the last moment due").isEqualTo(at("2026-12-02T11:55"))
        }
        assertThat(PushCandidates.planWindow(wednesday, zone, LocalTime.of(20, 0), LocalTime.of(11, 1))).describedAs("11:01 is not a morning end").isEqualTo(morning)
    }

    @Test
    fun `A8 1 the window keeps local morning time across the DST spring gap and the autumn fold`() {
        val snap = snapshot(lastWeighIn = null)
        val everyDay = plan(DayOfWeek.entries.toSet())
        for (quiet in listOf(LocalTime.of(2, 30) to LocalTime.of(2, 30), LocalTime.of(23, 0) to LocalTime.of(2, 30), LocalTime.of(21, 30) to LocalTime.of(7, 0))) {
            val settings = everyDay.copy(quietFrom = quiet.first, quietTo = quiet.second)
            for (day in listOf("2026-03-29", "2026-10-25")) { // Amsterdam: 02:00 -> 03:00, and 03:00 -> 02:00
                val date = LocalDate.parse(day)
                val (from, until) = PushCandidates.planWindow(date, zone, settings.quietFrom, settings.quietTo)
                assertThat(from.atZone(zone).toLocalTime()).describedAs("$day $quiet").isEqualTo(LocalTime.of(7, 30))
                assertThat(until.atZone(zone).toLocalTime()).isEqualTo(LocalTime.NOON)
                val due = generateSequence(date.atStartOfDay(zone).toInstant()) { it.plus(Duration.ofMinutes(5)) }
                    .takeWhile { it.isBefore(date.plusDays(1).atStartOfDay(zone).toInstant()) }
                    .filter { planner.plan(settings, emptyList(), snap, it) != null }.toList()
                assertThat(due.first().atZone(zone).toLocalTime()).describedAs("$day $quiet: never in the night").isEqualTo(LocalTime.of(7, 30))
                assertThat(due.last().atZone(zone).toLocalTime()).isEqualTo(LocalTime.of(11, 55))
            }
        }
    }

    @Test
    fun `A6 a T3 that morning does not move the planned T2 a day, priority and the 60-minute gap order them within the window`() {
        val both = plan().copy(types = PushTypes(workout = false, weighIn = true, bodyCheck = true, garmin = false, week = false))
        val snap = snapshot(lastWeighIn = null, followUps = listOf(BodyFollowUp("knee-left", LocalDate.parse("2026-11-25"))))
        fun run(from: String): List<Pair<PushType, Instant>> {
            val order = mutableListOf<Pair<PushType, Instant>>()
            val ledger = mutableListOf<SentPush>()
            var t = at(from)
            while (t.isBefore(at("2026-12-02T13:00"))) {
                planner.plan(both, ledger, snap, t)?.let { p ->
                    order += p.type to t
                    ledger += p.subjects.map { SentPush(p.type, it, t, LocalDate.parse("2026-12-02")) }
                }
                t = t.plus(Duration.ofMinutes(5))
            }
            return order
        }
        assertThat(run("2026-12-02T07:00")).describedAs("T3 is not due before 09:00")
            .containsExactly(PushType.WEIGH_IN to at("2026-12-02T07:30"), PushType.BODY_CHECK to at("2026-12-02T09:00"))
        assertThat(run("2026-12-02T09:00")).describedAs("both due at once (the server woke at 09:00): T3 first, T2 an hour later")
            .containsExactly(PushType.BODY_CHECK to at("2026-12-02T09:00"), PushType.WEIGH_IN to at("2026-12-02T10:00"))
    }

    @Test
    fun `A6 with A5 extras go only on unplanned days and the week limit counts the planned pushes`() {
        // Plan Monday and Wednesday; NOISY while learning. Last weigh-in Monday 30 November.
        val monWed = plan(setOf(DayOfWeek.MONDAY, DayOfWeek.WEDNESDAY))
        val last = LocalDate.parse("2026-11-30")
        val planned = planner.plan(monWed, emptyList(), learning(last), at("2026-12-02T09:00"))
        assertThat(planned?.subjects).containsExactly("plan:2026-12-02")
        assertThat(planned?.payload?.body).describedAs("the planned push keeps the regular body").startsWith("Als het uitkomt")
        val wednesday = listOf(sent(PushType.WEIGH_IN, "plan:2026-12-02", "2026-12-02T09:00"))
        assertThat(planner.plan(monWed, wednesday, learning(last), at("2026-12-03T09:00"))).describedAs("Thursday: the day after a T2").isNull()
        val friday = planner.plan(monWed, wednesday, learning(last), at("2026-12-04T09:00"))
        assertThat(friday?.subjects).describedAs("Friday is unplanned: an extra").containsExactly("extra:2026-11-30")
        assertThat(friday?.payload?.body).isEqualTo("Een extra keer wegen helpt deze week.")
        val three = wednesday + sent(PushType.WEIGH_IN, "plan:2026-11-30", "2026-11-30T09:00") + sent(PushType.WEIGH_IN, "prior", "2026-12-01T09:00")
        assertThat(planner.plan(monWed, three, learning(last), at("2026-12-04T09:00"))).describedAs("3 this ISO week, planned ones counted").isNull()
        val mwfPlan = plan()
        val mwfSent = listOf("2026-11-30", "2026-12-02").map { sent(PushType.WEIGH_IN, "plan:$it", "${it}T09:00") }
        for (day in listOf("2026-12-03", "2026-12-05", "2026-12-06")) {
            assertThat(planner.plan(mwfPlan, mwfSent + sent(PushType.WEIGH_IN, "plan:2026-12-04", "2026-12-04T09:00"), learning(last), at("${day}T10:00")))
                .describedAs("a 3-day plan gets no extras ($day)").isNull()
        }
        assertThat(planner.plan(monWed, wednesday, learning(last, grip = WeightGrip.OK), at("2026-12-04T09:00"))).describedAs("not NOISY: no extras").isNull()
    }

    @Test
    fun `T2 defaults on for LOSE or GAIN with a weigh-in in 90 days, off for HOLD and not chosen, with the suggested cadence`() {
        val today = LocalDate.parse("2026-12-02")
        fun of(direction: WeightDirection?, last: LocalDate?) = NotificationDefaults.effective(null, direction, last, today, null)

        assertThat(of(WeightDirection.LOSE, today.minusDays(90))).matches { it.types.weighIn && it.weighCadence == WeighCadence.WEEKLY }
        assertThat(of(WeightDirection.GAIN, today.minusDays(10)).weighCadence).isEqualTo(WeighCadence.WEEKLY)
        assertThat(of(WeightDirection.LOSE, today.minusDays(91))).matches { !it.types.weighIn && it.weighCadence == WeighCadence.OFF }
        assertThat(of(WeightDirection.LOSE, null).weighCadence).isEqualTo(WeighCadence.OFF)
        assertThat(of(WeightDirection.LOSE, null).suggestedWeighCadence).isEqualTo(WeighCadence.WEEKLY)
        assertThat(of(WeightDirection.HOLD, today)).matches { !it.types.weighIn && it.weighCadence == WeighCadence.OFF }
        assertThat(of(WeightDirection.HOLD, today).suggestedWeighCadence).describedAs("HOLD switched on: N = 14").isEqualTo(WeighCadence.BIWEEKLY)
        assertThat(of(null, today).types.weighIn).isFalse()
        val defaults = of(null, null)
        assertThat(defaults).isEqualTo(
            NotificationSettings(
                true, PushTypes(workout = true, weighIn = false, bodyCheck = true, garmin = true, week = false), WeighCadence.OFF,
                LocalTime.of(21, 30), LocalTime.of(7, 0), 2, false, null, "nl", WeighCadence.BIWEEKLY, emptySet(),
            ),
        )
        assertThat(NotificationDefaults.effective(StoredNotificationSettings(weighCadence = WeighCadence.BIWEEKLY), WeightDirection.HOLD, null, today, null).types.weighIn)
            .describedAs("types.weighIn is derived from the cadence").isTrue()
        assertThat(defaults.copy(types = defaults.types.copy(weighIn = true)).validated().types.weighIn).describedAs("a client's weighIn is ignored").isFalse()
        assertThat(NotificationDefaults.effective(StoredNotificationSettings(language = "en"), null, null, today, "nl", setOf(DayOfWeek.FRIDAY, DayOfWeek.MONDAY)))
            .describedAs("A6: the profile's weigh days are echoed").matches { it.weighDays == setOf(DayOfWeek.MONDAY, DayOfWeek.FRIDAY) && it.language == "en" }
        assertThat(NotificationDefaults.effective(null, null, null, today, "en").language).describedAs("the profile's language").isEqualTo("en")
    }

    // ---------------------------------------------------------------------------------------- 6. T3

    private val knee = BodyFollowUp("knee-left", LocalDate.parse("2026-11-25"))

    @Test
    fun `A3_8 quiet end plus 2 h and plus 30 min are instants, a late quiet end does not wrap past midnight`() {
        val late = base.copy(quietFrom = LocalTime.of(21, 0), quietTo = LocalTime.of(23, 0), types = PushTypes(false, true, true, false, false))
        val snap = snapshot(lastWeighIn = LocalDate.parse("2026-11-20"), followUps = listOf(knee))
        assertThat(planner.plan(late, emptyList(), snap, at("2026-12-02T23:30"))).describedAs("30 min after quiet end, not 2 h").isNull()
        assertThat(planner.plan(late, emptyList(), snap, at("2026-12-03T00:59"))).isNull()
        assertThat(planner.plan(late, emptyList(), snap, at("2026-12-03T01:00"))?.type).isEqualTo(PushType.BODY_CHECK)

        val veryLate = only(PushType.WEIGH_IN).copy(quietFrom = LocalTime.of(21, 0), quietTo = LocalTime.of(23, 45))
        assertThat(planner.plan(veryLate, emptyList(), snap, at("${sunday}T23:50"))).describedAs("5 min after quiet end").isNull()
        assertThat(planner.plan(veryLate, emptyList(), snap, at("2026-12-07T00:15"))?.type).describedAs("the next day, 30 min after").isEqualTo(PushType.WEIGH_IN)
        assertThat(PushCandidates.afterQuietEnd(at("2026-12-02T12:00"), zone, LocalTime.of(17, 0), Duration.ofHours(2))).describedAs("yesterday's 17:00 end").isTrue()
    }

    @Test
    fun `T3 fires only while a follow-up is due, from quiet-hours end plus 2 h, without the body part and without actions`() {
        assertThat(planner.plan(only(PushType.BODY_CHECK), emptyList(), snapshot(), at("2026-12-02T10:00"))).isNull()
        assertThat(planner.plan(only(PushType.BODY_CHECK), emptyList(), snapshot(followUps = listOf(knee)), at("2026-12-02T08:59"))).isNull()
        val push = planner.plan(only(PushType.BODY_CHECK), emptyList(), snapshot(followUps = listOf(knee)), at("2026-12-02T09:00"))

        assertThat(push?.subjects).containsExactly("knee-left:2026-11-25")
        assertThat(push?.payload).isEqualTo(PushPayload("bodyCheck", "Even checken", "Eén tik is genoeg.", "/body", "bodyCheck"))
    }

    @Test
    fun `T3 at most once per 3 days per spot, and once per episode`() {
        val ledger = listOf(sent(PushType.BODY_CHECK, "knee-left:2026-11-20", "2026-11-30T10:00"))
        val newEpisode = BodyFollowUp("knee-left", LocalDate.parse("2026-12-01"))

        assertThat(planner.plan(only(PushType.BODY_CHECK), ledger, snapshot(followUps = listOf(newEpisode)), at("2026-12-03T09:59"))).isNull()
        assertThat(planner.plan(only(PushType.BODY_CHECK), ledger, snapshot(followUps = listOf(newEpisode)), at("2026-12-03T10:00"))).isNotNull()
        val episodeSent = listOf(sent(PushType.BODY_CHECK, "knee-left:2026-11-25", "2026-11-26T10:00"))
        assertThat(planner.plan(only(PushType.BODY_CHECK), episodeSent, snapshot(followUps = listOf(knee)), at("2026-12-02T10:00"))).isNull()
    }

    @Test
    fun `without a plan T3 goes first and T2 waits a day when both are due on one day`() {
        val both = only(PushType.BODY_CHECK, PushType.WEIGH_IN)
        val snap = snapshot(lastWeighIn = LocalDate.parse("2026-11-20"), followUps = listOf(knee))

        assertThat(planner.plan(both, emptyList(), snap, at("${sunday}T07:30"))).describedAs("T3 due later this morning").isNull()
        val first = planner.plan(both, emptyList(), snap, at("${sunday}T09:00"))
        assertThat(first?.type).isEqualTo(PushType.BODY_CHECK)
        val ledger = listOf(sent(PushType.BODY_CHECK, "knee-left:2026-11-25", "${sunday}T09:00"))
        assertThat(planner.plan(both, ledger, snap, at("${sunday}T15:00"))).describedAs("T2 waits a day").isNull()
        assertThat(planner.plan(both, ledger, snap, at("2026-12-07T08:00"))?.type).isEqualTo(PushType.WEIGH_IN)
    }

    // ---------------------------------------------------------------------------------------- 7. T4

    @Test
    fun `T4 fires once per incident and again only after a recovery`() {
        val success = at("2026-12-01T08:00")
        val rejected = GarminHealth(rejectedAt = at("2026-12-02T08:00"), lastSuccessAt = success, lastAttemptAt = at("2026-12-02T08:00"))
        val push = planner.plan(only(PushType.GARMIN), emptyList(), snapshot(garmin = rejected), at("2026-12-02T08:05"))
        assertThat(push?.payload?.url).isEqualTo("/settings")
        val ledger = listOf(SentPush(PushType.GARMIN, checkNotNull(push).subjects.single(), at("2026-12-02T08:05"), LocalDate.parse("2026-12-02")))

        val staleToo = GarminHealth(rejectedAt = at("2026-12-02T08:00"), lastSuccessAt = success, lastAttemptAt = at("2026-12-03T10:00"))
        assertThat(planner.plan(only(PushType.GARMIN), ledger, snapshot(garmin = staleToo), at("2026-12-03T10:05"))).describedAs("same incident").isNull()
        val recoveredThenStale = GarminHealth(null, at("2026-12-04T08:00"), at("2026-12-05T08:00"))
        assertThat(planner.plan(only(PushType.GARMIN), ledger, snapshot(garmin = recoveredThenStale), at("2026-12-05T08:05"))).describedAs("a new incident").isNotNull()
    }

    @Test
    fun `T4 for no stored data in 24 h only while rounds ran, not for a server that was off`() {
        val ranAndFailed = GarminHealth(null, at("2026-12-01T08:00"), at("2026-12-02T08:00"))
        val noRounds = GarminHealth(null, at("2026-12-01T08:00"), at("2026-12-01T08:00"))
        assertThat(planner.plan(only(PushType.GARMIN), emptyList(), snapshot(garmin = ranAndFailed), at("2026-12-02T08:05"))).isNotNull()
        assertThat(planner.plan(only(PushType.GARMIN), emptyList(), snapshot(garmin = noRounds), at("2026-12-02T12:00"))).isNull()
        assertThat(planner.plan(only(PushType.GARMIN), emptyList(), snapshot(garmin = GarminHealth(null, at("2026-12-01T09:00"), at("2026-12-02T08:00"))), at("2026-12-02T08:05")))
            .describedAs("23 h").isNull()
    }

    // ---------------------------------------------------------------------------------------- 8. global rules

    @Test
    fun `nothing in quiet hours, across midnight and within a day, and nothing when they are equal is never quiet`() {
        val run = activity(1, "2026-12-02T21:00")
        assertThat(planner.plan(only(PushType.WORKOUT), emptyList(), snapshot(run), at("2026-12-02T21:30"))).isNull()
        assertThat(planner.plan(only(PushType.WORKOUT), emptyList(), snapshot(run), at("2026-12-02T21:29"))).isNotNull()
        val dayQuiet = only(PushType.WORKOUT).copy(quietFrom = LocalTime.of(9, 0), quietTo = LocalTime.of(17, 0))
        val noon = activity(2, "2026-12-02T11:00")
        assertThat(planner.plan(dayQuiet, emptyList(), snapshot(noon), at("2026-12-02T12:00"))).isNull()
        assertThat(planner.plan(dayQuiet, emptyList(), snapshot(noon), at("2026-12-02T17:00"))).isNotNull()
        val never = only(PushType.WORKOUT).copy(quietFrom = LocalTime.of(0, 0), quietTo = LocalTime.of(0, 0))
        assertThat(planner.plan(never, emptyList(), snapshot(activity(3, "2026-12-02T02:00")), at("2026-12-02T03:00"))).isNotNull()
    }

    @Test
    fun `the daily cap counts pushes per local date, and over the cap a T1 is dropped while the others move to the next day`() {
        val cap1 = base.copy(dailyCap = 1)
        val ledger = listOf(sent(PushType.GARMIN, "since:x", "2026-12-06T08:00"))
        val run = activity(1, "2026-12-06T20:00")
        val snap = snapshot(run, lastWeighIn = LocalDate.parse("2026-11-20"))

        assertThat(planner.plan(cap1, ledger, snap, at("2026-12-06T20:00"))).describedAs("cap reached").isNull()
        val next = planner.plan(cap1, ledger, snap, at("2026-12-07T07:30"))
        assertThat(next?.type).describedAs("T1 of yesterday dropped, T2 moved to Monday").isEqualTo(PushType.WEIGH_IN)
    }

    @Test
    fun `a merged push with two subjects counts once against the cap`() {
        val ledger = listOf(sent(PushType.WORKOUT, "1", "2026-12-02T08:00"), sent(PushType.WORKOUT, "2", "2026-12-02T08:00"))
        val push = planner.plan(base, ledger, snapshot(garmin = GarminHealth(at("2026-12-02T09:00"), null, null)), at("2026-12-02T10:00"))
        assertThat(push?.type).isEqualTo(PushType.GARMIN)
    }

    @Test
    fun `at most two T1 pushes a day, even with a cap of 3`() {
        val cap3 = only(PushType.WORKOUT).copy(dailyCap = 3)
        val ledger = listOf(sent(PushType.WORKOUT, "1", "2026-12-02T08:00"), sent(PushType.WORKOUT, "2", "2026-12-02T10:00"))
        assertThat(planner.plan(cap3, ledger, snapshot(activity(3, "2026-12-02T12:00")), at("2026-12-02T12:30"))).isNull()
    }

    @Test
    fun `priority T4 before T1 before T3 before T2 before T5, and 60 minutes between two pushes`() {
        val snap = NotificationSnapshot(
            activities = listOf(activity(1, "${sunday}T18:30")),
            lastWeighIn = LocalDate.parse("2026-11-20"),
            followUps = listOf(knee),
            garmin = GarminHealth(at("${sunday}T18:00"), null, null),
            firstSubscriptionAt = subscribed,
        )
        val cap3 = base.copy(dailyCap = 3)
        val now = at("${sunday}T19:00")
        val order = mutableListOf<PushType>()
        val ledger = mutableListOf<SentPush>()
        var t = now
        repeat(12) {
            val push = planner.plan(cap3.copy(dailyCap = 3), ledger, snap, t)
            if (push != null) {
                order += push.type
                ledger += push.subjects.map { SentPush(push.type, it, t, t.atZone(zone).toLocalDate()) }
            }
            t = t.plus(Duration.ofMinutes(30))
        }
        assertThat(order).describedAs("3 a day, 60 min apart, quiet from 21:30").containsExactly(PushType.GARMIN, PushType.WORKOUT, PushType.BODY_CHECK)
        val gaps = ledger.map { it.sentAt }.distinct().zipWithNext { a, b -> Duration.between(a, b).toMinutes() }
        assertThat(gaps).allSatisfy { assertThat(it).isGreaterThanOrEqualTo(60) }
    }

    @Test
    fun `a pause and the master switch hold everything`() {
        val run = activity(1, "2026-12-02T10:00")
        val paused = only(PushType.WORKOUT).copy(pausedUntil = at("2026-12-09T10:00"))
        assertThat(planner.plan(paused, emptyList(), snapshot(run), at("2026-12-02T10:30"))).isNull()
        assertThat(planner.plan(paused.copy(pausedUntil = at("2026-12-02T10:20")), emptyList(), snapshot(run), at("2026-12-02T10:30"))).isNotNull()
        assertThat(planner.plan(only(PushType.WORKOUT).copy(enabled = false), emptyList(), snapshot(run), at("2026-12-02T10:30"))).isNull()
        assertThat(planner.plan(only(), emptyList(), snapshot(run, garmin = GarminHealth(at("2026-12-02T09:00"), null, null)), at("2026-12-02T10:30"))).isNull()
    }

    @Test
    fun `no device, no push`() {
        val run = activity(1, "2026-12-02T10:00")
        assertThat(planner.plan(base, emptyList(), NotificationSnapshot(listOf(run), firstSubscriptionAt = null), at("2026-12-02T10:30"))).isNull()
    }

    // ---------------------------------------------------------------------------------------- T5

    @Test
    fun `T5 from Sunday 19 00, only for a week with an activity, dropped after Monday, once per ISO week`() {
        val week = snapshot(activity(1, "2026-12-01T08:00"), activity(2, "2026-11-24T08:00"), activity(3, "2026-11-25T08:00"))
        val onlyWeek = only(PushType.WEEK).copy(details = true)

        assertThat(planner.plan(onlyWeek, emptyList(), week, at("${sunday}T18:59"))).isNull()
        val push = planner.plan(onlyWeek, emptyList(), week, at("${sunday}T19:00"))
        assertThat(push?.subjects).containsExactly("2026-W49")
        assertThat(push?.payload?.let { it.title to it.body }).isEqualTo("Je week: 1 trainingen" to "45 min in totaal, 8,0 km. Vorige week: 2.")
        assertThat(planner.plan(onlyWeek, emptyList(), week, at("2026-12-07T20:00"))).describedAs("Monday still").isNotNull()
        assertThat(planner.plan(onlyWeek, emptyList(), week, at("2026-12-08T08:00"))).describedAs("Tuesday: dropped").isNull()
        assertThat(planner.plan(onlyWeek, emptyList(), snapshot(activity(2, "2026-11-24T08:00")), at("${sunday}T19:00"))).describedAs("no training this week").isNull()
        assertThat(planner.plan(onlyWeek, listOf(sent(PushType.WEEK, "2026-W49", "${sunday}T19:00")), week, at("2026-12-07T09:00"))).isNull()
    }

    // ---------------------------------------------------------------------------------------- 9. language

    @Test
    fun `the language follows the stored setting`() {
        val run = activity(1, "2026-12-02T10:00")
        assertThat(planner.plan(only(PushType.WORKOUT).copy(language = "en"), emptyList(), snapshot(run), at("2026-12-02T10:30"))?.payload?.title).isEqualTo("Workout synced")
        assertThat(planner.plan(only(PushType.WORKOUT), emptyList(), snapshot(run), at("2026-12-02T10:30"))?.payload?.title).isEqualTo("Training binnengekomen")
    }
}
