package dev.opencoach.core.planner

import dev.opencoach.core.TEST_USER
import dev.opencoach.core.plan.Intensity
import dev.opencoach.core.plan.MealSlot
import dev.opencoach.core.plan.PlanMeal
import dev.opencoach.core.plan.PlanSource
import dev.opencoach.core.plan.PlanStatus
import dev.opencoach.core.plan.PlanWorkout
import dev.opencoach.core.plan.PlannedKind
import dev.opencoach.core.plan.PlannerError
import dev.opencoach.core.plan.PlannerException
import dev.opencoach.core.plan.Proposal
import dev.opencoach.core.plan.ProposalChange
import dev.opencoach.core.plan.ProposalStatus
import dev.opencoach.core.plan.ProposalTrigger
import dev.opencoach.core.plan.WorkoutStatus
import dev.opencoach.core.planner.port.ProposalAnswer
import dev.opencoach.core.planner.port.WeekMessageKind
import dev.opencoach.core.profile.CoachProfile
import dev.opencoach.core.profile.FixedSession
import dev.opencoach.core.workout.workout
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import kotlin.random.Random

/**
 * ADR 0051 section 4 for the Sunday message: I1 (nothing is served for somebody who did not say yes or has Weekplan off, and who did gets one), I3 (no run
 * accepts a plan), I5 (undo and "Niet deze week" lose nothing) and I6 (at most three ignored proposals in a row). Seeded; the oracles keep their own
 * bookkeeping and never call the function under test; each has liveness counts.
 */
class WeekMessagePropertyTest {

    // ------------------------------------------------------------------------------------------------ I1

    @Test
    fun `I1 a message is served, and the evening note stays away for it, only while the last answer is yes and Weekplan is on`() {
        var servedDays = 0
        var hiddenByNo = 0
        var hiddenByWeek = 0
        var otherDays = 0
        repeat(80) { seed ->
            val random = Random(seed)
            val w = PlannerWorld(clock = clockAt(SUNDAY.minusDays(3), "08:00")).apply { helpYes() }
            val id = checkNotNull(w.plans.createGenerating(TEST_USER, WEEK, w.clock.now))
            w.rows.save(TEST_USER, WEEK, WeekMessageKind.PROPOSAL, id, w.clock.now)
            w.plans.complete(TEST_USER, id, content(workout(day(1))), w.clock.now)
            var yes = true
            var weekOn = true
            repeat(60) {
                w.clock.now = w.clock.now.plusSeconds(random.nextLong(600, 14_400))
                val row = w.functions.rows.getValue(TEST_USER)
                when (random.nextInt(6)) {
                    0 -> { yes = !yes; w.functions.rows[TEST_USER] = row.copy(planningOn = yes, planningChosenAt = w.clock.now) }
                    1 -> { weekOn = !weekOn; w.functions.rows[TEST_USER] = row.copy(active = row.active.copy(week = weekOn)) }
                }
                val today = w.clock.now.atZone(ZONE).toLocalDate()
                val itsDay = today == SUNDAY || today == WEEK // the test's own calendar: the Sunday before, and the Monday
                val served = w.view.week(TEST_USER, WEEK).message != null
                assertThat(served).describedAs("seed $seed: yes $yes, Weekplan $weekOn, $today").isEqualTo(yes && weekOn && itsDay)
                assertThat(w.messages.replacesNote(TEST_USER)).describedAs("seed $seed: the note on $today").isEqualTo(yes && weekOn && today == SUNDAY)
                when {
                    !itsDay -> otherDays++
                    served -> servedDays++
                    !yes -> hiddenByNo++
                    else -> hiddenByWeek++
                }
            }
        }
        assertThat(listOf(servedDays, hiddenByNo, hiddenByWeek, otherDays)).describedAs("served, no, Weekplan off, another day").allMatch { it > 80 }
    }

    @Test
    fun `I1 and I3 who said yes and has a usual sport with room for it always gets a row that counts, and no run accepts anything`() {
        var proposals = 0
        var withFixed = 0
        var mondays = 0
        repeat(150) { seed ->
            val random = Random(seed)
            val monday = random.nextInt(4) == 0 // the server was down on Sunday
            val at = if (monday) instantAt(WEEK, "07:00") else instantAt(SUNDAY, "18:00")
            val w = PlannerWorld(clock = MutableTestClock(at))
            val fixed = if (random.nextBoolean()) listOf(FixedSession(DayOfWeek.of(random.nextInt(2, 7)), LocalTime.of(random.nextInt(8, 20), 0), 60, PlannedKind.BASKETBALL, Intensity.NORMAL, "Basketbal")) else emptyList()
            w.profiles.rows[TEST_USER] = CoachProfile(enabled = random.nextBoolean(), fixedSessions = fixed, sessionsPerWeek = listOf(null, 3, 4)[random.nextInt(3)])
            (1..random.nextInt(8, 20)).forEach { w.workouts.activities += workout(it.toLong(), "${SUNDAY.minusDays(it * 2L + 1)}T07:00:00Z", "running") }
            w.helpYes(at = instantAt(SUNDAY, "18:00").minusSeconds(random.nextLong(1, 500_000)))

            val outcome = if (monday) w.sunday.runMonday(TEST_USER, at) else w.sunday.run(TEST_USER, at)

            assertThat(outcome).describedAs("seed $seed").isEqualTo(SundayOutcome.DRAFTED)
            assertThat(w.view.week(TEST_USER, WEEK).message).describedAs("seed $seed").matches { it?.kind == WeekMessageKind.PROPOSAL && it.state == WeekMessageState.OPEN }
            assertThat(w.plans.plansOfWeek(TEST_USER, WEEK).map { it.status }).describedAs("I3").containsExactly(PlanStatus.DRAFT)
            proposals++
            if (fixed.isNotEmpty()) withFixed++
            if (monday) mondays++
        }
        assertThat(proposals).isEqualTo(150)
        assertThat(withFixed).isGreaterThan(40)
        assertThat(mondays).isGreaterThan(20)
    }

    // ------------------------------------------------------------------------------------------------ I5

    /** What the test itself knows of a session: what the person or a match did to it. */
    private data class Known(val status: WorkoutStatus, val activityId: Long?, val date: LocalDate, val moved: Boolean, val intensity: Intensity)

    private fun known(w: PlanWorkout) = Known(w.status, w.activityId, w.date, w.moved, w.intensity)

    private fun refused(call: () -> Unit): PlannerError? = try {
        call()
        null
    } catch (e: PlannerException) {
        e.error
    }

    @Test
    fun `I5 no undo and no skip loses a mark, an activity, a move or the last answer, over random answers on two devices that each show their own line`() {
        var undone = 0
        var undoneThenTaken = 0
        var refusedInUse = 0
        var refusedSkip = 0
        var oldSkipLine = 0
        var oldTakeLine = 0
        var tooLate = 0
        var besideOther = 0
        var marks = 0
        var servedOpen = 0
        var servedTaken = 0
        repeat(500) { seed ->
            val random = Random(seed)
            val w = PlannerWorld(clock = clockAt(SUNDAY, "18:00")).apply { helpYes() }
            val id = checkNotNull(w.plans.createGenerating(TEST_USER, WEEK, w.clock.now))
            w.rows.save(TEST_USER, WEEK, WeekMessageKind.PROPOSAL, id, w.clock.now)
            val shifted = workout(day(3), PlannedKind.BASKETBALL, start = "20:00", fixed = true).copy(adjustedBy = listOf("G7")) // a fixed session the fixer moved
            val meal = PlanMeal(date = day(1), slot = MealSlot.DINNER, recipeId = "r-soup", recipeName = "Linzensoep", kcalPerServing = null, servings = 2)
            w.plans.complete(TEST_USER, id, content(workout(day(0)), workout(day(1), PlannedKind.BASKETBALL, start = "19:00", fixed = true), shifted, meals = listOf(meal)), w.clock.now)
            // The oracle's own record of the plan: its sessions, whether a change was accepted, its status and the day of the last answer.
            val record = w.plans.workouts(TEST_USER, id).associate { it.id to known(it) }.toMutableMap()
            var changeAccepted = false
            var status = PlanStatus.DRAFT
            var answeredOn: LocalDate? = null
            var otherPlan = false
            var activity = 1L
            // What each of the two devices still shows: the line of an answer with its undo, or none (the open proposal, or nothing).
            val lines = arrayOfNulls<ProposalAnswer>(2)

            fun used() = changeAccepted || record.values.any { it.status != WorkoutStatus.PLANNED || it.activityId != null || it.moved }
            repeat(30) { step ->
                w.clock.now = w.clock.now.plusSeconds(random.nextLong(1, 1500))
                val today = w.clock.now.atZone(ZONE).toLocalDate()
                val item = record.keys.random(random)
                val at = "seed $seed, step $step"
                val choice = random.nextInt(14)
                // An undo comes from a device with an old line when there is one: rare by chance, and what this test is about.
                val old = lines.indexOfFirst { it == ProposalAnswer.TAKEN && status == PlanStatus.DISCARDED || it == ProposalAnswer.SKIPPED && status == PlanStatus.ACCEPTED }
                val device = if (choice in 4..6 && old >= 0) old else random.nextInt(2)
                when (choice) {
                    0, 1, 2 -> { // "Neem dit plan"
                        val error = refused { w.planner.accept(TEST_USER, id) }
                        assertThat(error).describedAs(at).isEqualTo(if (status == PlanStatus.DRAFT) null else PlannerError.NOT_A_DRAFT)
                        if (error == null) { status = PlanStatus.ACCEPTED; answeredOn = today; if (undone > 0) undoneThenTaken++ }
                    }
                    3, 12, 13 -> { // "Niet deze week", also on a card that is old
                        val error = refused { w.messages.skip(TEST_USER, id) }
                        assertThat(error).describedAs(at).isEqualTo(if (status == PlanStatus.ACCEPTED) PlannerError.NOT_A_DRAFT else null)
                        if (error != null) refusedSkip++
                        if (status == PlanStatus.DRAFT) { status = PlanStatus.DISCARDED; answeredOn = today }
                    }
                    4, 5, 6 -> for (line in listOfNotNull(lines[device])) { // undo: the line this device shows, however old it is
                        val error = refused { w.messages.reopen(TEST_USER, id, line) }
                        val expected = when {
                            status == PlanStatus.DRAFT -> null
                            line == ProposalAnswer.TAKEN && status == PlanStatus.DISCARDED || line == ProposalAnswer.SKIPPED && status == PlanStatus.ACCEPTED -> PlannerError.NOT_A_DRAFT
                            answeredOn != today -> PlannerError.UNDO_OVER
                            otherPlan -> PlannerError.DRAFT_EXISTS
                            used() -> PlannerError.PLAN_IN_USE
                            else -> null
                        }
                        assertThat(error).describedAs(at).isEqualTo(expected)
                        when (expected) {
                            PlannerError.NOT_A_DRAFT -> if (line == ProposalAnswer.SKIPPED) oldSkipLine++ else oldTakeLine++
                            PlannerError.UNDO_OVER -> tooLate++
                            PlannerError.DRAFT_EXISTS -> besideOther++
                            PlannerError.PLAN_IN_USE -> refusedInUse++
                            else -> if (status != PlanStatus.DRAFT) { status = PlanStatus.DRAFT; undone++ }
                        }
                    }
                    7 -> if (random.nextInt(3) == 0) { // the person marks a session
                        val to = listOf(WorkoutStatus.DONE, WorkoutStatus.SKIPPED, WorkoutStatus.PLANNED).random(random)
                        val error = refused { w.planner.setWorkoutStatus(TEST_USER, item, to) }
                        assertThat(error).describedAs(at).isEqualTo(if (status == PlanStatus.ACCEPTED) null else PlannerError.NOT_ACCEPTED)
                        if (error == null) { marks++; record.computeIfPresent(item) { _, k -> k.copy(status = to, activityId = if (to == WorkoutStatus.PLANNED) null else k.activityId) } }
                    }
                    8 -> if (random.nextInt(3) == 0) { // an activity comes in
                        val manual = checkNotNull(w.plans.workout(TEST_USER, item)).workout.statusManual
                        val linked = w.plans.matchWorkout(TEST_USER, item, WorkoutStatus.DONE, activity)
                        assertThat(linked).describedAs(at).isEqualTo(status == PlanStatus.ACCEPTED && !manual)
                        if (linked) { marks++; record.computeIfPresent(item) { _, k -> k.copy(status = WorkoutStatus.DONE, activityId = activity) } }
                        activity++
                    }
                    9 -> if (random.nextInt(3) == 0 && status == PlanStatus.ACCEPTED) { // a change is proposed, and perhaps accepted
                        val before = checkNotNull(w.plans.workout(TEST_USER, item)).workout
                        val proposal = w.plans.insertProposal(TEST_USER, Proposal(0, id, item, ProposalTrigger.USER, ProposalStatus.OPEN, PlanSource.FALLBACK, ProposalChange(date = day(5)), "", w.clock.now))
                        if (proposal != null && random.nextBoolean() && w.plans.acceptProposal(TEST_USER, proposal, before.copy(date = day(5)), w.clock.now)) {
                            marks++
                            changeAccepted = true
                            record[item] = known(checkNotNull(w.plans.workout(TEST_USER, item)).workout)
                            assertThat(record.getValue(item).date).isEqualTo(day(5))
                        }
                    }
                    10 -> if (random.nextInt(4) == 0) { // the queue: writes the meals, or cleans them up
                        if (status == PlanStatus.ACCEPTED) w.planner.syncMeals(TEST_USER, id) else w.planner.deleteEntriesOf(TEST_USER, id)
                    }
                    else -> if (status == PlanStatus.DISCARDED && !otherPlan && random.nextBoolean()) { // the person makes a plan themself, and throws it away later
                        w.planner.startDraft(TEST_USER, WEEK, null)
                        otherPlan = true
                    } else if (otherPlan) {
                        w.plans.plansOfWeek(TEST_USER, WEEK).filter { it.id != id }.forEach { w.planner.discard(TEST_USER, it.id) }
                        otherPlan = false
                    }
                }
                assertThat(w.plans.plan(TEST_USER, id)?.status).describedAs(at).isEqualTo(status)
                assertThat(w.plans.workouts(TEST_USER, id).associate { it.id to known(it) }).describedAs("$at: everything that happened is still there").isEqualTo(record)
                val week = w.view.week(TEST_USER, WEEK)
                val servedPlan = week.message?.planId
                when (week.message?.state) {
                    WeekMessageState.OPEN -> { servedOpen++; assertThat(week.draft).describedAs(at).matches { it?.id == servedPlan && it?.status == PlanStatus.DRAFT } }
                    WeekMessageState.TAKEN -> { servedTaken++; assertThat(week.accepted?.id).describedAs(at).isEqualTo(servedPlan) }
                    else -> Unit
                }
                // The device that did something shows the answer it got, or what is true after a refusal; the other one only when somebody looks at it, which is
                // often while it shows no answer yet and seldom after that.
                val line = when (week.message?.state) {
                    WeekMessageState.TAKEN -> ProposalAnswer.TAKEN
                    WeekMessageState.SKIPPED -> ProposalAnswer.SKIPPED
                    else -> null
                }
                if (choice <= 6 || choice >= 12) lines[device] = line
                if (random.nextInt(if (lines[1 - device] == null) 2 else 12) == 0) lines[1 - device] = line
                assertThat(w.writer.created.size - w.writer.deleted.size).describedAs("$at: the meal is in Mealie at most once").isBetween(0, 1)
            }
        }
        assertThat(undone).describedAs("undone").isGreaterThan(300)
        assertThat(undoneThenTaken).describedAs("taken after an undo").isGreaterThan(300)
        assertThat(refusedInUse).describedAs("undo refused: something happened").isGreaterThan(100)
        assertThat(refusedSkip).describedAs("an old card on a taken plan").isGreaterThan(100)
        assertThat(oldSkipLine).describedAs("an old 'Toch bekijken' on a plan that was taken after it").isGreaterThan(30)
        assertThat(oldTakeLine).describedAs("an old 'Toch niet' on a plan that was skipped after it").isGreaterThan(30)
        assertThat(tooLate).describedAs("the next day").isGreaterThan(50)
        assertThat(besideOther).describedAs("beside another plan").isGreaterThan(20)
        assertThat(marks).describedAs("marks, activities and moves").isGreaterThan(200)
        assertThat(listOf(servedOpen, servedTaken)).allMatch { it > 500 }
    }

    @Test
    fun `I5 with nothing between them, taking or skipping, undoing and taking always works`() {
        repeat(60) { seed ->
            val random = Random(seed)
            val w = PlannerWorld(clock = clockAt(SUNDAY, "18:00")).apply { helpYes() }
            val id = checkNotNull(w.plans.createGenerating(TEST_USER, WEEK, w.clock.now))
            w.rows.save(TEST_USER, WEEK, WeekMessageKind.PROPOSAL, id, w.clock.now)
            w.plans.complete(TEST_USER, id, content(*(0..random.nextInt(0, 5)).map { workout(day(it), fixed = random.nextBoolean()) }.toTypedArray()), w.clock.now)
            repeat(random.nextInt(1, 4)) {
                w.clock.now = w.clock.now.plusSeconds(random.nextLong(1, 60))
                val answer = ProposalAnswer.entries.random(random)
                if (answer == ProposalAnswer.TAKEN) w.planner.accept(TEST_USER, id) else w.messages.skip(TEST_USER, id)
                assertThat(w.messages.reopen(TEST_USER, id, answer).changed).isTrue()
            }
            w.planner.accept(TEST_USER, id)
            assertThat(w.plans.plan(TEST_USER, id)?.status).isEqualTo(PlanStatus.ACCEPTED)
        }
    }

    // ------------------------------------------------------------------------------------------------ I6

    @Test
    fun `I6 no more than three ignored proposals in a row after any answer, and one answer in between always brings the fourth`() {
        var pauses = 0
        var brokenByAnswer = 0
        var resumed = 0
        var ownPlans = 0
        var missed = 0
        repeat(120) { seed ->
            val random = Random(seed)
            val w = PlannerWorld(clock = clockAt(SUNDAY.minusDays(2), "10:00")).apply { helpYes() }
            // The oracle: how many proposals in a row nobody touched since the last answer to the switch, and whether it was paused.
            var ignored = 0
            var paused = false
            for (n in 0L until 26L) {
                val sunday = SUNDAY.plusWeeks(n)
                val week = WEEK.plusWeeks(n)
                w.workouts.activities.clear()
                (1..12).forEach { w.workouts.activities += workout(it.toLong(), "${sunday.minusDays(it * 3L)}T07:00:00Z", "running") } // they keep running
                val own = random.nextInt(8) == 0
                val down = random.nextInt(10) == 0
                w.clock.now = instantAt(sunday, "10:00")
                if (own) w.planner.startDraft(TEST_USER, week, null)
                var made = 0
                var outcome: SundayOutcome? = null
                fun run(at: Instant, job: (Instant) -> SundayOutcome) {
                    w.clock.now = at
                    outcome = job(at)
                    if (outcome == SundayOutcome.DRAFTED) made++
                }
                if (!down) run(instantAt(sunday, "18:00")) { w.sunday.run(TEST_USER, it) }
                if (!down || random.nextBoolean()) {
                    val first = outcome
                    run(instantAt(week, "07:00")) { w.sunday.runMonday(TEST_USER, it) }
                    if (first != null && first != SundayOutcome.PAUSED) assertThat(outcome).describedAs("seed $seed, week $n: Monday adds nothing").isNotEqualTo(SundayOutcome.DRAFTED)
                    if (first == SundayOutcome.PAUSED) outcome = first
                }
                val at = "seed $seed, week $n, ignored $ignored, paused $paused, $outcome"
                val ran = outcome != null
                when {
                    !ran || own -> { assertThat(made).describedAs(at).isZero(); ignored = 0; if (own) ownPlans++ else missed++ } // a week without a proposal breaks the row
                    paused -> assertThat(made).describedAs(at).isZero()
                    ignored == 3 -> { assertThat(outcome).describedAs(at).isEqualTo(SundayOutcome.PAUSED); assertThat(made).isZero(); paused = true; ignored = 0; pauses++ }
                    else -> assertThat(made).describedAs("$at: the next one comes").isEqualTo(1)
                }
                if (made == 1) {
                    val plan = checkNotNull(w.rows.find(TEST_USER, week)?.plan).id
                    w.clock.now = instantAt(week, "12:00")
                    when (random.nextInt(9)) {
                        0 -> { w.planner.accept(TEST_USER, plan); brokenByAnswer++; ignored = 0 }
                        1 -> { w.messages.looked(TEST_USER, plan); brokenByAnswer++; ignored = 0 }
                        2 -> { if (random.nextBoolean()) w.messages.skip(TEST_USER, plan) else w.planner.discard(TEST_USER, plan); brokenByAnswer++; ignored = 0 }
                        else -> ignored++
                    }
                }
                if ((paused && random.nextInt(3) == 0) || random.nextInt(15) == 0) { // "Weer sturen", or the switch once more
                    w.clock.now = instantAt(week.plusDays(2), "20:00")
                    w.functions.setPlanning(TEST_USER, true, w.clock.now)
                    if (paused) resumed++
                    paused = false
                    ignored = 0
                }
            }
        }
        assertThat(pauses).describedAs("pauses").isGreaterThan(60)
        assertThat(resumed).describedAs("sent again").isGreaterThan(40)
        assertThat(brokenByAnswer).describedAs("answers in between").isGreaterThan(200)
        assertThat(ownPlans).isGreaterThan(100)
        assertThat(missed).describedAs("weeks the server was down").isGreaterThan(40)
    }
}
