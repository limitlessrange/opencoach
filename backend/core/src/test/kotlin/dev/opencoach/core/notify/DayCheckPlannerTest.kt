package dev.opencoach.core.notify

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId

/**
 * ADR 0035 section 11.5 (T7, the evening reminder of the day's check): one behaviour per test, the sync zone is Amsterdam. The randomized invariant (SC1) is
 * `DayCheckPlannerPropertyTest`.
 */
class DayCheckPlannerTest {
    private val zone = ZoneId.of("Europe/Amsterdam")
    private val planner = NotificationPlanner(Clock.systemUTC(), zone)

    private fun at(local: String): Instant = LocalDateTime.parse(local).atZone(zone).toInstant()

    private fun t(hhmm: String) = LocalTime.parse(hhmm)

    private val subscribed = at("2026-11-01T12:00")

    private val yes = NotificationSettings(
        enabled = true,
        types = PushTypes(workout = true, weighIn = false, bodyCheck = true, garmin = true, week = true, energyLow = true, dayCheck = true),
        weighCadence = WeighCadence.OFF,
        quietFrom = LocalTime.of(21, 30),
        quietTo = LocalTime.of(7, 0),
        dailyCap = 2,
        details = false,
        pausedUntil = null,
        language = "nl",
    )

    private fun snapshot(filled: Boolean = false, activities: List<NotifyActivity> = emptyList()) =
        NotificationSnapshot(activities = activities, firstSubscriptionAt = subscribed, dayCheck = DayCheckInput(filled))

    private fun plan(
        now: String,
        filled: Boolean = false,
        settings: NotificationSettings = yes,
        ledger: List<SentPush> = emptyList(),
        scope: NotificationScope = NotificationScope.ALL,
        activities: List<NotifyActivity> = emptyList(),
    ) = planner.plan(settings, ledger, snapshot(filled, activities), at(now), scope)

    private fun sent(type: PushType, subject: String, local: String) = SentPush(type, subject, at(local), at(local).atZone(zone).toLocalDate())

    // ------------------------------------------------------------------------------------------------ the time

    @Test
    fun `remindAt is 20 00, the earlier of 20 00 and an hour before quiet hours that cover 21 00, never before 17 00`() {
        val cases = listOf(
            "21:30" to "07:00" to "20:00", // the default: 21:00 is not covered
            "20:30" to "07:00" to "19:30", // covered: an hour before the start
            "21:00" to "07:00" to "20:00", // covered, an hour before is 20:00
            "20:00" to "21:30" to "19:00", // a window of the evening that covers 21:00
            "22:00" to "21:30" to "20:00", // across midnight, covers 21:00 (ends 21:30), an hour before 22:00 is 21:00: 20:00 stays
            "18:00" to "07:00" to "17:00", // an hour before is 17:00
            "16:00" to "07:00" to "17:00", // not earlier than 17:00
            "02:00" to "22:00" to "17:00", // a long daytime window: clamped
            "00:30" to "22:00" to "17:00", // starts after midnight and covers 21:00: no wrap to the evening
            "23:00" to "07:00" to "20:00", // starts after 21:00: untouched
            "00:00" to "06:00" to "20:00", // at midnight, 21:00 not covered
            "03:00" to "03:00" to "20:00", // no quiet hours
        )
        for ((pair, expected) in cases) {
            val (from, to) = pair
            assertThat(DayCheckTime.remindAt(t(from), t(to))).describedAs("quiet $from-$to").isEqualTo(t(expected))
        }
    }

    @Test
    fun `the two hours are by the wall clock, also on the days the clocks change`() {
        for (day in listOf("2026-03-29", "2026-10-25", "2026-12-06")) {
            assertThat(plan("${day}T19:59")).describedAs("$day 19:59").isNull()
            assertThat(plan("${day}T20:00")?.type).describedAs("$day 20:00").isEqualTo(PushType.DAY_CHECK)
            assertThat(plan("${day}T21:29")?.type).describedAs("$day 21:29, before the quiet hours").isEqualTo(PushType.DAY_CHECK)
        }
        // the window itself, outside the quiet hours: remind at 17:00 (quiet 21:30 is not covered by 20:00 + 2 h only up to 21:30)
        val noQuiet = yes.copy(quietFrom = t("23:00"), quietTo = t("07:00"))
        assertThat(plan("2026-12-06T21:59", settings = noQuiet)?.type).describedAs("the last minute of the two hours").isEqualTo(PushType.DAY_CHECK)
        assertThat(plan("2026-12-06T22:00", settings = noQuiet)).describedAs("the two hours are over").isNull()
    }

    // ------------------------------------------------------------------------------------------------ due or not

    @Test
    fun `the default person gets it at 20 00 on a day without a day row and not on a day with one`() {
        val planned = plan("2026-12-02T20:00")

        assertThat(planned?.type).isEqualTo(PushType.DAY_CHECK)
        assertThat(planned?.subjects).containsExactly("day:2026-12-02")
        assertThat(planned?.payload).isEqualTo(PushPayload("dayCheck", "Hoe was je dag?", "De vragen over je dag staan klaar.", "/energie?check=1", "dayCheck"))
        assertThat(plan("2026-12-02T20:00", filled = true)).describedAs("a day row of today (an answer, or only the over-limit answer)").isNull()
    }

    @Test
    fun `a Sunday with the week push at 19 00 gives T7 at 20 00`() {
        val sunday = "2026-12-06"
        val week = listOf(NotifyActivity(1, "running", at("2026-12-05T09:00"), LocalDate.parse("2026-12-05"), 1800.0, 5000.0))
        val ledger = listOf(sent(PushType.WEEK, "2026-W49", "${sunday}T19:00"))

        assertThat(plan("${sunday}T19:00", activities = week)?.type).describedAs("T5 goes first by its time").isEqualTo(PushType.WEEK)
        assertThat(plan("${sunday}T19:30", ledger = ledger, activities = week)).describedAs("60 minutes between two pushes").isNull()
        assertThat(plan("${sunday}T20:00", ledger = ledger, activities = week)?.type).isEqualTo(PushType.DAY_CHECK)
    }

    @Test
    fun `T7 is last, a due T5 goes before it`() {
        val sunday = "2026-12-06"
        val week = listOf(NotifyActivity(1, "running", at("2026-12-05T09:00"), LocalDate.parse("2026-12-05"), 1800.0, 5000.0))

        assertThat(plan("${sunday}T20:00", activities = week)?.type).isEqualTo(PushType.WEEK)
    }

    @Test
    fun `a full cap at 20 00 gives nothing then and nothing the next morning`() {
        val cap = listOf(sent(PushType.WORKOUT, "1", "2026-12-02T12:00"), sent(PushType.WORKOUT, "2", "2026-12-02T15:00"))

        assertThat(plan("2026-12-02T20:00", ledger = cap)).isNull()
        assertThat(plan("2026-12-02T21:00", ledger = cap)).isNull()
        assertThat(plan("2026-12-03T08:00", ledger = cap)).describedAs("dropped after its two hours, not moved to the morning").isNull()
        assertThat(plan("2026-12-03T08:00")).describedAs("the next day is not due before its own 20:00").isNull()
    }

    @Test
    fun `held by the 60 minute gap it is tried again within the two hours and then dropped`() {
        val workout = listOf(sent(PushType.WORKOUT, "1", "2026-12-02T19:40"))

        assertThat(plan("2026-12-02T20:00", ledger = workout)).describedAs("20 minutes after a push").isNull()
        assertThat(plan("2026-12-02T20:40", ledger = workout)?.type).describedAs("tried again").isEqualTo(PushType.DAY_CHECK)
        val late = listOf(sent(PushType.WORKOUT, "1", "2026-12-02T21:20"))
        val noQuiet = yes.copy(quietFrom = t("23:00"))
        assertThat(plan("2026-12-02T21:55", ledger = late, settings = noQuiet)).describedAs("still held by the gap inside the two hours").isNull()
        assertThat(plan("2026-12-02T22:25", ledger = late, settings = noQuiet)).describedAs("the gap is over, but the two hours are: dropped").isNull()
    }

    @Test
    fun `only once a date`() {
        val done = listOf(sent(PushType.DAY_CHECK, "day:2026-12-02", "2026-12-02T20:00"))

        assertThat(plan("2026-12-02T21:05", ledger = done)).isNull()
        assertThat(plan("2026-12-03T20:00", ledger = done)?.type).describedAs("tomorrow it is due again").isEqualTo(PushType.DAY_CHECK)
    }

    @Test
    fun `earlier quiet hours move the time, and a push in quiet hours never goes`() {
        val early = yes.copy(quietFrom = t("20:30"))

        assertThat(plan("2026-12-02T19:29", settings = early)).isNull()
        assertThat(plan("2026-12-02T19:30", settings = early)?.type).isEqualTo(PushType.DAY_CHECK)
        assertThat(plan("2026-12-02T20:30", settings = early)).describedAs("quiet hours have begun").isNull()
        val veryEarly = yes.copy(quietFrom = t("16:00"))
        assertThat(plan("2026-12-02T17:00", settings = veryEarly)).describedAs("never earlier than 17:00, and 17:00 is in these quiet hours").isNull()
    }

    @Test
    fun `without a yes it never goes, not asked and no and the function off and the master switch off`() {
        for (answer in listOf(null, false)) {
            assertThat(plan("2026-12-02T20:00", settings = yes.copy(types = yes.types.copy(dayCheck = answer)))).describedAs("answer $answer").isNull()
        }
        assertThat(plan("2026-12-02T20:00", scope = NotificationScope(week = true, weight = true, garmin = true, energy = false))).describedAs("Energie off or no consent").isNull()
        assertThat(plan("2026-12-02T20:00", settings = yes.copy(enabled = false))).isNull()
        assertThat(plan("2026-12-02T20:00", settings = yes.copy(pausedUntil = at("2026-12-03T07:00")))).isNull()
    }

    @Test
    fun `T7 is held by the scope and its key is hidden last`() {
        val off = NotificationScope(week = true, weight = true, garmin = true, energy = false)

        assertThat(off.allows(PushType.DAY_CHECK)).isFalse()
        assertThat(off.hidden()).containsExactly("energyLow", "dayCheck")
        assertThat(NotificationScope.ALL.hidden()).isEmpty()
        assertThat(NotificationScope(week = false, weight = true, garmin = true, energy = false).hidden()).containsExactly("week", "energyLow", "dayCheck")
    }

    @Test
    fun `NOT ASKED is not a yes, the switch reads only true as on`() {
        assertThat(PushTypes(true, false, true, true, false).dayCheck).isNull()
        assertThat(PushTypes(true, false, true, true, false).isOn(PushType.DAY_CHECK)).isFalse()
        assertThat(PushTypes(true, false, true, true, false, dayCheck = false).isOn(PushType.DAY_CHECK)).isFalse()
        assertThat(PushTypes(true, false, true, true, false, dayCheck = true).isOn(PushType.DAY_CHECK)).isTrue()
        assertThat(NotificationDefaults.effective(null, null, null, LocalDate.parse("2026-12-02"), null).types.dayCheck).describedAs("the default is not asked").isNull()
    }
}
