package dev.opencoach.core.onboarding

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

/** ADR 0051 H7 to H9 (the question, once) and section 6.1 `nextOn`: the pure rules, on the server's local days. */
class PlanningAskTest {
    private val amsterdam = ZoneId.of("Europe/Amsterdam")
    private val utc = ZoneId.of("UTC")

    // 2027-01-08 is a Friday, 2027-01-10 the Sunday after it.
    private val friday = LocalDate.parse("2027-01-08")

    private fun at(local: String, zone: ZoneId = amsterdam): Instant = LocalDateTime.parse(local).atZone(zone).toInstant()

    private fun completed(local: String, via: CompletedVia = CompletedVia.DONE, zone: ZoneId = amsterdam) =
        StoredOnboarding(OnboardingStep.COACH, null, at(local, zone), via, at(local, zone))

    private val setup = completed("2026-12-20T10:00:00")

    private fun stored(chosenAt: Instant? = null, askedOn: LocalDate? = null, on: Boolean = false) =
        StoredFunctions(ActiveFunctions.ALL_ON, false, false, false, DefaultsFrom.PLAIN, Instant.EPOCH, Instant.EPOCH, planningOn = on, planningChosenAt = chosenAt, planningAskedOn = askedOn)

    private fun ask(
        now: String, stored: StoredFunctions? = null, weekOn: Boolean = true, onboarding: StoredOnboarding? = setup, demo: Boolean = false, zone: ZoneId = amsterdam,
    ) = PlanningAsk.of(stored, weekOn, onboarding, at(now, zone), zone, demo)

    @Test
    fun `the question comes on Friday, Saturday and Sunday and on no other day`() {
        val days = (4..11).associate { LocalDate.of(2027, 1, it) to ask("2027-01-%02dT12:00:00".format(it)) }
        assertThat(days.filterValues { it }.keys.map { it.dayOfWeek.name }).containsExactly("FRIDAY", "SATURDAY", "SUNDAY")
        assertThat(days.filterValues { !it }.keys).describedAs("Monday to Thursday, twice around").hasSize(5)
    }

    @Test
    fun `the weekend runs from Friday 00 00 to Sunday 23 59 on the local clock`() {
        assertThat(ask("2027-01-07T23:59:00")).describedAs("Thursday 23:59").isFalse()
        assertThat(ask("2027-01-08T00:00:00")).describedAs("Friday 00:00").isTrue()
        assertThat(ask("2027-01-10T23:59:00")).describedAs("Sunday 23:59").isTrue()
        assertThat(ask("2027-01-11T00:00:00")).describedAs("Monday 00:00").isFalse()
        // Local, not UTC: Friday 00:30 in Amsterdam is still Thursday 23:30 in UTC.
        assertThat(PlanningAsk.of(null, true, setup, at("2027-01-08T00:30:00"), amsterdam, false)).isTrue()
    }

    @Test
    fun `the weekend edges hold across the change to summer time`() {
        // 2027-03-28 is the Sunday the clocks go forward (02:00 to 03:00).
        assertThat(ask("2027-03-25T23:59:00")).describedAs("Thursday 23:59").isFalse()
        assertThat(ask("2027-03-26T00:00:00")).describedAs("Friday 00:00").isTrue()
        assertThat(ask("2027-03-28T23:59:00")).describedAs("Sunday 23:59, an hour shorter day, now CEST").isTrue()
        assertThat(ask("2027-03-29T00:00:00")).describedAs("Monday 00:00").isFalse()
        assertThat(at("2027-03-28T23:59:00").toString()).describedAs("control: the offset really changed").isEqualTo("2027-03-28T21:59:00Z")
    }

    @Test
    fun `the setup must be done at least seven local days ago, day 6 no and day 7 yes, for every way it ended`() {
        // Friday the 8th is day 7 after the 1st, day 6 after the 2nd.
        for (via in CompletedVia.entries) {
            assertThat(ask("2027-01-08T12:00:00", onboarding = completed("2027-01-01T23:59:00", via))).describedAs("$via: done Jan 1 23:59 local, Friday Jan 8 is day 7").isTrue()
            assertThat(ask("2027-01-08T12:00:00", onboarding = completed("2027-01-02T00:00:00", via))).describedAs("$via: done Jan 2 00:00 local, Friday Jan 8 is day 6").isFalse()
        }
        assertThat(ask("2027-01-08T12:00:00", onboarding = null)).describedAs("the setup never done").isFalse()
        assertThat(ask("2027-01-08T12:00:00", onboarding = StoredOnboarding(OnboardingStep.GARMIN, null, null, null, Instant.EPOCH))).describedAs("a row that is not done").isFalse()
    }

    @Test
    fun `no question while Weekplan is off, once answered, in demo mode, and the first question needs no stored row`() {
        assertThat(ask("2027-01-08T12:00:00", stored = null)).describedAs("no row: nothing answered").isTrue()
        assertThat(ask("2027-01-08T12:00:00", weekOn = false)).isFalse()
        assertThat(ask("2027-01-08T12:00:00", stored = stored(chosenAt = at("2027-01-01T12:00:00"), on = true))).describedAs("answered yes").isFalse()
        assertThat(ask("2027-01-08T12:00:00", stored = stored(chosenAt = at("2027-01-01T12:00:00")))).describedAs("answered no").isFalse()
        assertThat(ask("2027-01-08T12:00:00", demo = true)).isFalse()
    }

    @Test
    fun `once reported the question stays that weekend and is never asked again in a later one`() {
        val reported = stored(askedOn = friday)
        assertThat(ask("2027-01-08T12:00:00", stored = reported)).describedAs("Friday, same weekend").isTrue()
        assertThat(ask("2027-01-10T20:00:00", stored = reported)).describedAs("Sunday, same weekend").isTrue()
        assertThat(ask("2027-01-15T12:00:00", stored = reported)).describedAs("next Friday").isFalse()
        assertThat(ask("2027-01-17T12:00:00", stored = reported)).describedAs("the Sunday after").isFalse()
        assertThat(ask("2027-02-12T12:00:00", stored = reported)).describedAs("a month later").isFalse()
    }

    @Test
    fun `a report is taken on any day for this or an earlier weekend's Friday, never for one still to come`() {
        val now = at("2027-01-12T12:00:00") // a Tuesday: its latest Friday is the 8th
        assertThat(PlanningAsk.reportable(null, friday, now, amsterdam)).describedAs("Tuesday, last Friday").isTrue()
        assertThat(PlanningAsk.reportable(null, friday.minusWeeks(2), now, amsterdam)).describedAs("an earlier weekend").isTrue()
        assertThat(PlanningAsk.reportable(null, friday.plusWeeks(1), now, amsterdam)).describedAs("a Friday in the future").isFalse()
        assertThat(PlanningAsk.reportable(null, friday, at("2027-01-07T12:00:00"), amsterdam)).describedAs("Thursday, the coming Friday").isFalse()
        assertThat(PlanningAsk.reportable(null, friday, at("2027-01-08T00:00:00"), amsterdam)).describedAs("Friday itself").isTrue()
        assertThat(PlanningAsk.reportable(stored(askedOn = friday.minusWeeks(1)), friday, now, amsterdam)).describedAs("already stored").isFalse()
        assertThat(PlanningAsk.reportable(stored(chosenAt = at("2027-01-09T10:00:00")), friday, now, amsterdam)).describedAs("already answered").isFalse()
        assertThat(PlanningAsk.reportable(stored(), friday, now, utc)).describedAs("a row without answer or date").isTrue()
    }

    @Test
    fun `nextOn is the next Sunday 18 00 strictly after now, at 18 00 itself a week later`() {
        fun next(local: String) = PlanningHelp.nextOn(at(local), amsterdam).toString()
        assertThat(next("2027-01-04T12:00:00")).describedAs("Monday").isEqualTo("2027-01-10")
        assertThat(next("2027-01-10T00:00:00")).describedAs("Sunday morning").isEqualTo("2027-01-10")
        assertThat(next("2027-01-10T17:59:59")).describedAs("Sunday 17:59:59").isEqualTo("2027-01-10")
        assertThat(next("2027-01-10T18:00:00")).describedAs("Sunday 18:00:00").isEqualTo("2027-01-17")
        assertThat(next("2027-01-10T18:01:00")).describedAs("Sunday 18:01").isEqualTo("2027-01-17")
        assertThat(next("2027-01-11T00:00:00")).describedAs("Monday 00:00").isEqualTo("2027-01-17")
        assertThat(next("2027-03-28T17:59:00")).describedAs("the Sunday of the clock change").isEqualTo("2027-03-28")
        assertThat(next("2027-03-28T18:00:00")).isEqualTo("2027-04-04")
    }
}
