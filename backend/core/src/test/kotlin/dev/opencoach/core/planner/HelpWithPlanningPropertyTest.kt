package dev.opencoach.core.planner

import dev.opencoach.core.TEST_USER
import dev.opencoach.core.garmin.GarminMode
import dev.opencoach.core.onboarding.CompletedVia
import dev.opencoach.core.onboarding.FunctionName
import dev.opencoach.core.onboarding.OnboardingStep
import dev.opencoach.core.onboarding.OnboardingWorld
import dev.opencoach.core.onboarding.PlanningAsk
import dev.opencoach.core.onboarding.PlanningHelp
import dev.opencoach.core.onboarding.PlanningHelpReader
import dev.opencoach.core.onboarding.StoredOnboarding
import dev.opencoach.core.plan.Intensity
import dev.opencoach.core.plan.PlanStatus
import dev.opencoach.core.plan.PlannedKind
import dev.opencoach.core.profile.CoachProfile
import dev.opencoach.core.profile.FixedSession
import dev.opencoach.core.workout.workout
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import kotlin.random.Random

/**
 * ADR 0051 section 4, the property tests written with the functions (test-levels standard, "Safety invariants"): I1 (nothing is made or served for
 * somebody who did not say yes or has Weekplan off), I2 (the question is drawn in at most one weekend), I3 (the job never accepts a plan) and I4 (help
 * changes nothing a plan may hold). Seeded; each oracle keeps its own bookkeeping and never calls the function under test; each has liveness counts.
 */
class HelpWithPlanningPropertyTest {
    private val nextWeek = WEEK.plusDays(7)
    private val tick = instantAt(WEEK.plusDays(6), "18:00")

    // ------------------------------------------------------------------------------------------------ I1

    @Test
    fun `I1 help is on exactly when the last answer is yes and Weekplan is on, over random sequences of answers, switches and time`() {
        var on = 0
        var off = 0
        var yesStoredWeekOff = 0
        var yesTurnedWeekOn = 0
        var beforeTickYes = 0
        var afterTickYes = 0
        repeat(60) { seed ->
            val random = Random(seed)
            val clock = MutableTestClock(Instant.parse("2027-01-01T10:00:00Z"))
            val world = OnboardingWorld(clock = clock)
            world.mode(GarminMode.CONNECTED)
            val reader = PlanningHelpReader(world.functions)
            // The oracle's own bookkeeping: the last answer, when it was given, and Weekplan.
            var lastAnswer: Boolean? = null
            var answeredAt: Instant? = null
            var weekOn = true // the defaults of a fixed row; the test never reads a row to know this
            repeat(200) {
                clock.now = clock.now.plusSeconds(random.nextLong(1, 7200))
                when (random.nextInt(4)) {
                    0, 1 -> {
                        val answer = random.nextBoolean()
                        world.functionsService.setPlanning(TEST_USER, answer)
                        lastAnswer = answer
                        answeredAt = clock.now
                        if (answer && !weekOn) yesTurnedWeekOn++
                        if (answer) weekOn = true // H4: yes while Weekplan is off turns it on
                    }
                    else -> {
                        val value = random.nextBoolean()
                        world.functionsService.set(TEST_USER, FunctionName.WEEK, value)
                        weekOn = value
                    }
                }
                val expected = lastAnswer == true && weekOn
                assertThat(reader.isOn(TEST_USER)).describedAs("seed $seed: answer $lastAnswer, Weekplan $weekOn").isEqualTo(expected)
                assertThat(PlanningHelp.isOn(world.functions.find(TEST_USER))).isEqualTo(expected)
                val probe = clock.now.minusSeconds(random.nextLong(0, 4000))
                val expectedBefore = expected && checkNotNull(answeredAt) < probe
                assertThat(reader.isOn(TEST_USER, probe)).describedAs("seed $seed: answered $answeredAt, the run's tick $probe").isEqualTo(expectedBefore)
                if (expected) on++ else off++
                if (lastAnswer == true && !weekOn) yesStoredWeekOff++
                if (expected && expectedBefore) beforeTickYes++ else if (expected) afterTickYes++
            }
        }
        // liveness: every interesting state occurred
        assertThat(on).isGreaterThan(2000)
        assertThat(off).isGreaterThan(2000)
        assertThat(yesStoredWeekOff).describedAs("a stored yes that Weekplan hides").isGreaterThan(500)
        assertThat(yesTurnedWeekOn).describedAs("yes turned Weekplan on (H4)").isGreaterThan(200)
        assertThat(beforeTickYes).isGreaterThan(1000)
        assertThat(afterTickYes).describedAs("a yes after the tick").isGreaterThan(500)
    }

    @Test
    fun `I1 and I3 the job makes a plan exactly for a yes from before the tick with Weekplan on, and never accepts one`() {
        var drafted = 0
        var skippedNever = 0
        var skippedNo = 0
        var skippedWeekOff = 0
        var skippedLate = 0
        repeat(240) { seed ->
            val random = Random(seed)
            val w = PlannerWorld(clock = clockAt(WEEK.plusDays(6), "18:00")).apply { usualRunning() }
            val kind = random.nextInt(5)
            // 0 never answered, 1 no, 2 yes with Weekplan off, 3 yes after the tick, 4 yes before it
            when (kind) {
                0 -> if (random.nextBoolean()) w.helpYes().also { w.functions.rows[w.user] = w.functions.rows.getValue(w.user).copy(planningOn = false, planningChosenAt = null) }
                1 -> w.helpYes().also { w.functions.rows[w.user] = w.functions.rows.getValue(w.user).copy(planningOn = false) }
                2 -> w.helpYes(weekOn = false)
                3 -> w.helpYes(at = tick.plusSeconds(random.nextLong(1, 600)))
                else -> w.helpYes(at = tick.minusSeconds(random.nextLong(1, 86_400 * 3)))
            }
            val expected = kind == 4

            w.sunday.run(TEST_USER, tick)

            val made = w.plans.plansOfWeek(TEST_USER, nextWeek)
            assertThat(made.isNotEmpty()).describedAs("seed $seed, case $kind").isEqualTo(expected)
            assertThat(made.map { it.status }).describedAs("I3: the job never accepts").doesNotContain(PlanStatus.ACCEPTED)
            assertThat(w.view.week(TEST_USER, nextWeek).message != null).describedAs("seed $seed, case $kind: the message").isEqualTo(expected)
            when (kind) { 0 -> skippedNever++; 1 -> skippedNo++; 2 -> skippedWeekOff++; 3 -> skippedLate++; else -> drafted++ }
        }
        assertThat(listOf(drafted, skippedNever, skippedNo, skippedWeekOff, skippedLate)).allMatch { it > 20 }
    }

    @Test
    fun `I1 and I3 a switch flipped inside the model call leaves no DRAFT and no message, and a plan the person threw away meanwhile stays away`() {
        val planJson = """{"focus":"f","workouts":[{"date":"${nextWeek.plusDays(1)}","kind":"RUN","title":"Run","intensity":"EASY","start":"18:00","minutes":40}],"restDays":[],"meals":[]}"""
        var noInCall = 0
        var weekOffInCall = 0
        var thrownAway = 0
        var stillOn = 0
        repeat(120) { seed ->
            val random = Random(seed)
            val kind = random.nextInt(4) // 0 "no" in the call, 1 Weekplan off in the call, 2 the person throws the plan away in Week during the call, 3 nothing happens
            lateinit var flip: () -> Unit
            val model = dev.opencoach.core.coach.FakeLanguageModel { _, _ ->
                flip()
                dev.opencoach.core.shared.ModelReply(planJson, emptyList(), dev.opencoach.core.shared.ModelStop.END)
            }
            val w = PlannerWorld(clock = clockAt(WEEK.plusDays(6), "18:00"), model = model).apply { enable(CoachProfile(sessionsPerWeek = 3)); helpYes(at = tick.minusSeconds(random.nextLong(1, 86_400 * 3))) }
            flip = {
                val row = w.functions.rows.getValue(w.user)
                when (kind) {
                    0 -> w.functions.rows[w.user] = row.copy(planningOn = false)
                    1 -> w.functions.rows[w.user] = row.copy(active = row.active.copy(week = false))
                    2 -> w.planner.discard(TEST_USER, w.plans.plansOfWeek(TEST_USER, nextWeek).single().id)
                    else -> Unit
                }
            }

            val outcome = w.sunday.run(TEST_USER, tick)

            val statuses = w.plans.plansOfWeek(TEST_USER, nextWeek).map { it.status } // a discarded plan is not listed
            val status = statuses.firstOrNull()
            assertThat(w.view.week(TEST_USER, nextWeek).message != null).describedAs("seed $seed, case $kind: a message only about a plan that is there").isEqualTo(kind == 3)
            when (kind) {
                0, 1 -> {
                    assertThat(outcome).describedAs("seed $seed, case $kind").isEqualTo(SundayOutcome.DISCARDED_HELP_OFF)
                    assertThat(statuses).describedAs("no DRAFT is left").isEmpty()
                    if (kind == 0) noInCall++ else weekOffInCall++
                }
                2 -> {
                    assertThat(outcome).describedAs("seed $seed").isEqualTo(SundayOutcome.PLAN_GONE)
                    assertThat(statuses).describedAs("the person's tap wins").isEmpty()
                    thrownAway++
                }
                else -> {
                    assertThat(outcome).isEqualTo(SundayOutcome.DRAFTED)
                    assertThat(status).isEqualTo(PlanStatus.DRAFT)
                    stillOn++
                }
            }
        }
        assertThat(listOf(noInCall, weekOffInCall, thrownAway, stillOn)).allMatch { it > 15 }
    }

    // ------------------------------------------------------------------------------------------------ I4

    @Test
    fun `I4 the job's plan and the context are the same as the ones POST week draft makes, with help on or off`() {
        var compared = 0
        var withWorkouts = 0
        var withFixed = 0
        var onlyFixed = 0
        repeat(120) { seed ->
            val random = Random(seed)
            val fixed = (0 until random.nextInt(0, 4)).map {
                FixedSession(
                    DayOfWeek.of(random.nextInt(1, 8)), LocalTime.of(random.nextInt(6, 21), 0), random.nextInt(30, 90),
                    PlannedKind.entries[random.nextInt(0, 4)], Intensity.NORMAL, "S$it",
                )
            }.distinctBy { it.weekday }
            val profile = CoachProfile(enabled = random.nextBoolean(), fixedSessions = fixed, sessionsPerWeek = listOf(null, 2, 3, 5)[random.nextInt(4)])
            val runs = random.nextInt(0, 12)

            fun world() = PlannerWorld(clock = clockAt(WEEK.plusDays(6), "18:00")).apply {
                profiles.rows[user] = profile
                (1..runs).forEach { workouts.activities += workout(it.toLong(), "${WEEK.minusDays(it * 4L)}T07:00:00Z", "running") }
            }

            val viaJob = world().apply { helpYes() }
            val viaRoute = world() // no answer at all: what the person's own "Maak een weekplan" does
            val job = viaJob.sunday.run(TEST_USER, tick)
            val id = viaRoute.planner.startDraft(TEST_USER, nextWeek, null)
            viaRoute.planner.generate(TEST_USER, id)

            val routeWorkouts = viaRoute.plans.workouts(TEST_USER, id).map { listOf(it.date, it.kind, it.title, it.intensity, it.start, it.minutes, it.fixed, it.adjustedBy) }
            if (routeWorkouts.isEmpty()) {
                assertThat(job).describedAs("seed $seed: no workouts, no draft").isEqualTo(SundayOutcome.EMPTY)
            } else if (viaRoute.plans.workouts(TEST_USER, id).all { it.fixed }) {
                assertThat(job).describedAs("seed $seed: only fixed sessions, no draft").isEqualTo(SundayOutcome.FIXED)
                onlyFixed++
            } else {
                val jobPlan = viaJob.plans.plansOfWeek(TEST_USER, nextWeek).single()
                assertThat(viaJob.plans.workouts(TEST_USER, jobPlan.id).map { listOf(it.date, it.kind, it.title, it.intensity, it.start, it.minutes, it.fixed, it.adjustedBy) })
                    .describedAs("seed $seed").isEqualTo(routeWorkouts)
                assertThat(jobPlan.source).isEqualTo(viaRoute.plans.plan(TEST_USER, id)?.source)
                withWorkouts++
                if (fixed.isNotEmpty()) withFixed++
            }
            assertThat(viaJob.contexts.context(TEST_USER, nextWeek, profile).toJson()).describedAs("seed $seed: the context the model reads")
                .isEqualTo(viaRoute.contexts.context(TEST_USER, nextWeek, profile).toJson())
            compared++
        }
        assertThat(compared).isEqualTo(120)
        assertThat(withWorkouts).describedAs("plans with something in them").isGreaterThan(40)
        assertThat(withFixed).describedAs("plans with fixed sessions").isGreaterThan(20)
        assertThat(onlyFixed).describedAs("only fixed sessions").isGreaterThan(8)
    }

    // ------------------------------------------------------------------------------------------------ I2

    /** A client of the question (ADR 0051 H8, H9): what it keeps on the device and what it did. */
    private class Device {
        var kept: LocalDate? = null
        var abandoned = false
    }

    @Test
    fun `I2 the question is drawn in at most one weekend, over two devices with lost, late and repeated reports for 60 days`() {
        val amsterdam = ZoneId.of("Europe/Amsterdam")
        var people = 0
        var drawn = 0
        var lostReports = 0
        var lateDelivered = 0
        var secondDeviceSameWeekend = 0
        var afterLoss = 0
        var answeredPeople = 0
        repeat(80) { seed ->
            val random = Random(seed)
            val start = LocalDate.parse("2027-02-26").plusDays(random.nextLong(0, 40)) // spans the change to summer time on 2027-03-28
            val clock = MutableTestClock(start.atStartOfDay(amsterdam).toInstant())
            val world = OnboardingWorld(clock = clock, zone = amsterdam)
            world.mode(GarminMode.CONNECTED)
            val done = start.minusDays(random.nextLong(7, 12)).atTime(10, 0).atZone(amsterdam).toInstant() // day 7 or later
            world.onboardingRepo.rows[TEST_USER] = StoredOnboarding(OnboardingStep.COACH, null, done, CompletedVia.DONE, done)
            val devices = listOf(Device(), Device())
            val weekendsDrawn = mutableListOf<LocalDate>() // the oracle's record: where a card was DRAWN, not what the server stored
            var delivered = 0
            var answered = false
            var afterLossSeed = 0 // per person: a card in another weekend, allowed only after a report of this person was really lost
            val lostFridays = mutableSetOf<LocalDate>() // the Fridays whose report was lost on the way and never delivered
            people++

            for (offset in 0 until 60) {
                val day = start.plusDays(offset.toLong())
                for (device in devices) {
                    if (device.abandoned || random.nextInt(100) >= 45) continue
                    if (random.nextInt(100) < 6) { device.abandoned = true; continue } // that device never opens Vandaag again
                    clock.now = day.atTime(random.nextInt(0, 24), random.nextInt(0, 60)).atZone(amsterdam).toInstant()
                    val view = world.functionsService.view(TEST_USER).planning // read live on every visit
                    val localToday = clock.now.atZone(amsterdam).toLocalDate()
                    val weekend = localToday.with(java.time.temporal.TemporalAdjusters.previousOrSame(DayOfWeek.FRIDAY)) // the client's own arithmetic
                    val isWeekend = localToday.dayOfWeek.value >= DayOfWeek.FRIDAY.value
                    var reportThis: LocalDate? = null
                    if (view.ask) assertThat(isWeekend).describedAs("seed $seed: the server says ask on a weekday ($localToday)").isTrue()
                    if (view.ask && (device.kept == null || device.kept == weekend)) {
                        // The card is drawn and was completely on the screen for a second.
                        assertThat(answered).describedAs("seed $seed: an answered person is asked again (day $localToday)").isFalse()
                        if (weekendsDrawn.isNotEmpty() && weekend !in weekendsDrawn) {
                            assertThat(delivered).describedAs("seed $seed: a card in a second weekend, but a report had arrived (day $localToday)").isZero()
                            assertThat(lostFridays).describedAs("seed $seed: a card in a second weekend without any lost report (day $localToday)").isNotEmpty()
                            afterLoss++
                            afterLossSeed++
                        }
                        if (weekend in weekendsDrawn && device.kept == null) secondDeviceSameWeekend++
                        weekendsDrawn += weekend
                        drawn++
                        device.kept = weekend // kept before sending
                        reportThis = weekend
                        if (random.nextInt(100) < 2) { // the person answers on this device
                            world.functionsService.setPlanning(TEST_USER, random.nextBoolean())
                            answered = true
                            reportThis = null
                        }
                    } else if (!view.chosen && device.kept != null) {
                        reportThis = device.kept // the lost report: send the same Friday again, once per visit
                    }
                    if (reportThis != null) {
                        if (random.nextInt(100) < 45) { lostReports++; lostFridays += reportThis } else {
                            val before = world.functions.rows[TEST_USER]?.planningAskedOn
                            world.functionsService.reportAsked(TEST_USER, reportThis)
                            delivered++
                            if (before == null && (!isWeekend || reportThis != weekend)) lateDelivered++ // stored on a Tuesday, or for an earlier weekend
                        }
                    }
                }
            }
            if (answered) answeredPeople++
            // Over the whole run: the oracle's rule, in terms of what was drawn.
            val distinct = weekendsDrawn.distinct()
            if (distinct.size > 1) assertThat(afterLossSeed).describedAs("seed $seed: weekends $distinct").isPositive()
        }
        assertThat(people).isEqualTo(80)
        assertThat(drawn).describedAs("an unanswered person who opens Vandaag gets the card").isGreaterThan(80)
        assertThat(lostReports).isGreaterThan(40)
        assertThat(lateDelivered).describedAs("a report that arrived on a later day for an earlier Friday").isGreaterThan(5)
        assertThat(secondDeviceSameWeekend).describedAs("two devices in one weekend: the same one time").isGreaterThan(3)
        assertThat(answeredPeople).isGreaterThan(0)
        assertThat(afterLoss).describedAs("what is left of H9: the only report lost and that device gone").isGreaterThanOrEqualTo(1)
    }

    @Test
    fun `I2 a person who opens Vandaag in the weekend gets the card once and never in the next weekend`() {
        val amsterdam = ZoneId.of("Europe/Amsterdam")
        val clock = MutableTestClock(Instant.parse("2027-01-08T10:00:00Z"))
        val world = OnboardingWorld(clock = clock, zone = amsterdam)
        world.mode(GarminMode.CONNECTED)
        val done = Instant.parse("2026-12-20T10:00:00Z")
        world.onboardingRepo.rows[TEST_USER] = StoredOnboarding(OnboardingStep.COACH, null, done, CompletedVia.DONE, done)

        assertThat(world.functionsService.view(TEST_USER).planning.ask).describedAs("Friday: drawn").isTrue()
        world.functionsService.reportAsked(TEST_USER, LocalDate.parse("2027-01-08"))
        clock.now = Instant.parse("2027-01-10T20:00:00Z")
        assertThat(world.functionsService.view(TEST_USER).planning.ask).describedAs("Sunday of the same weekend").isTrue()
        clock.now = Instant.parse("2027-01-15T10:00:00Z")
        assertThat(world.functionsService.view(TEST_USER).planning.ask).describedAs("the next Friday").isFalse()
        assertThat(PlanningAsk.weekendFriday(LocalDate.parse("2027-01-10"))).isEqualTo(LocalDate.parse("2027-01-08"))
    }

    /** Eight runs in the last eight weeks: a usual sport of one a week, which the rules plan places. */
    private fun PlannerWorld.usualRunning() {
        (1..8).forEach { workouts.activities += workout(it.toLong(), "${WEEK.minusDays(it * 6L)}T07:00:00Z", "running") }
    }
}
