package dev.opencoach.core.planner

import dev.opencoach.core.TEST_USER
import dev.opencoach.core.call.CallLevel
import dev.opencoach.core.plan.Intensity
import dev.opencoach.core.plan.OneVoiceKind
import dev.opencoach.core.plan.PlanSource
import dev.opencoach.core.plan.PlanStatus
import dev.opencoach.core.plan.PlanWorkout
import dev.opencoach.core.plan.PlannedKind
import dev.opencoach.core.plan.Proposal
import dev.opencoach.core.plan.ProposalChange
import dev.opencoach.core.plan.ProposalStatus
import dev.opencoach.core.plan.ProposalTrigger
import dev.opencoach.core.plan.WorkoutStatus
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.time.Instant
import java.time.LocalTime

/** ADR 0021 R43.1 (backlog B12): how an open card stands to today's call, and the check in `AdjustService`. */
class OneVoiceTest {

    private val monday = day(0)

    private fun card(change: ProposalChange, trigger: ProposalTrigger = ProposalTrigger.T4) =
        Proposal(1, 1, 1, trigger, ProposalStatus.OPEN, PlanSource.FALLBACK, change, "why", Instant.EPOCH)

    private fun item(intensity: Intensity) = workout(monday, intensity = intensity, id = 1)

    // ---- the pure judgement

    @Test
    fun `a card above the call is ABOVE_CALL`() {
        assertThat(OneVoice.judge(CallLevel.EASY, item(Intensity.EASY), card(ProposalChange(intensity = Intensity.NORMAL)))).isEqualTo(OneVoiceKind.ABOVE_CALL)
        assertThat(OneVoice.judge(CallLevel.REST, item(Intensity.REST), card(ProposalChange(intensity = Intensity.EASY)))).isEqualTo(OneVoiceKind.ABOVE_CALL)
        assertThat(OneVoice.judge(CallLevel.NORMAL, item(Intensity.NORMAL), card(ProposalChange(intensity = Intensity.HARD)))).describedAs("HARD is GO").isEqualTo(OneVoiceKind.ABOVE_CALL)
        assertThat(OneVoice.judge(CallLevel.EASY, item(Intensity.NORMAL), card(ProposalChange(start = LocalTime.of(19, 0))))).describedAs("an unchanged intensity above the call").isEqualTo(OneVoiceKind.ABOVE_CALL)
    }

    @Test
    fun `a card that lowers a session the call allows is EASIER_THAN_CALL`() {
        assertThat(OneVoice.judge(CallLevel.GO, item(Intensity.HARD), card(ProposalChange(intensity = Intensity.NORMAL)))).isEqualTo(OneVoiceKind.EASIER_THAN_CALL)
        assertThat(OneVoice.judge(CallLevel.NORMAL, item(Intensity.NORMAL), card(ProposalChange(intensity = Intensity.EASY)))).isEqualTo(OneVoiceKind.EASIER_THAN_CALL)
    }

    @Test
    fun `a rest card on a GO day is EASIER_THAN_CALL`() {
        assertThat(OneVoice.judge(CallLevel.GO, item(Intensity.NORMAL), card(ProposalChange(rest = true)))).isEqualTo(OneVoiceKind.EASIER_THAN_CALL)
    }

    @Test
    fun `a card that agrees with the call, and one that lowers a session the call does not allow, agree`() {
        // The call is EASY and the session was HARD: lowering it to EASY is what the call says (T1).
        assertThat(OneVoice.judge(CallLevel.EASY, item(Intensity.HARD), card(ProposalChange(intensity = Intensity.EASY), ProposalTrigger.T1))).isEqualTo(OneVoiceKind.AGREE)
        assertThat(OneVoice.judge(CallLevel.REST, item(Intensity.NORMAL), card(ProposalChange(rest = true), ProposalTrigger.T1))).isEqualTo(OneVoiceKind.AGREE)
    }

    @Test
    fun `a time-only change agrees`() {
        assertThat(OneVoice.judge(CallLevel.GO, item(Intensity.NORMAL), card(ProposalChange(start = LocalTime.of(19, 30)), ProposalTrigger.T2))).isEqualTo(OneVoiceKind.AGREE)
        assertThat(OneVoice.judge(CallLevel.NORMAL, item(Intensity.NORMAL), card(ProposalChange(minutes = 30, kind = PlannedKind.WALK)))).describedAs("kind and minutes are not about effort").isEqualTo(OneVoiceKind.AGREE)
    }

    @Test
    fun `no call means no judgement`() {
        assertThat(OneVoice.judge(null, item(Intensity.HARD), card(ProposalChange(rest = true)))).isNull()
    }

    // ---- the check in AdjustService

    /** Monday 08:00 with the accepted plan; today's item and tomorrow's. The call is [level]. */
    private fun world(level: CallLevel?, vararg workouts: PlanWorkout): PlannerWorld {
        val w = PlannerWorld()
        w.clock.now = instantAt(monday, "08:00")
        w.sig.current = signals(today = monday, callLevel = level)
        val id = w.plans.createGenerating(TEST_USER, WEEK, w.clock.now)!!
        w.plans.complete(TEST_USER, id, content(*workouts), w.clock.now)
        w.plans.accept(TEST_USER, id, w.clock.now)
        return w
    }

    private fun itemsOf(w: PlannerWorld) = w.plans.workouts(TEST_USER, w.plans.plansOfWeek(TEST_USER, WEEK).single { it.status == PlanStatus.ACCEPTED }.id)

    /** An OPEN chat card on [workoutId] (a chat card needs no trigger to keep holding; it lives until the end of its day). */
    private fun chatCard(w: PlannerWorld, workoutId: Long, change: ProposalChange, createdAt: Instant = w.clock.now): Long {
        val plan = w.plans.plansOfWeek(TEST_USER, WEEK).single { it.status == PlanStatus.ACCEPTED }
        return checkNotNull(w.plans.insertProposal(TEST_USER, Proposal(0, plan.id, workoutId, ProposalTrigger.CHAT, ProposalStatus.OPEN, PlanSource.MODEL, change, "why", createdAt)))
    }

    @Test
    fun `with the check on, today's open cards are marked once and an agreement may become a disagreement but never back`() {
        val w = world(CallLevel.GO, workout(monday, intensity = Intensity.NORMAL))
        val today = itemsOf(w).single()
        val card = chatCard(w, today.id, ProposalChange(start = LocalTime.of(19, 0)))

        w.adjustWithOneVoiceCheck.evaluate(TEST_USER)
        assertThat(w.plans.oneVoice).describedAs("a time-only card agrees").containsExactly(entry(card, OneVoiceKind.AGREE))

        w.sig.current = signals(today = monday, callLevel = CallLevel.EASY)
        w.adjustWithOneVoiceCheck.evaluate(TEST_USER)
        assertThat(w.plans.oneVoice).describedAs("the call dropped: the card now asks more than it allows").containsExactly(entry(card, OneVoiceKind.ABOVE_CALL))

        w.sig.current = signals(today = monday, callLevel = CallLevel.GO)
        w.adjustWithOneVoiceCheck.evaluate(TEST_USER)
        assertThat(w.plans.oneVoice).describedAs("a disagreement is never undone, nor changed to another").containsExactly(entry(card, OneVoiceKind.ABOVE_CALL))
    }

    @Test
    fun `with the check on, a card that makes a GO day's session easier is marked EASIER_THAN_CALL`() {
        val w = world(CallLevel.GO, workout(monday, intensity = Intensity.HARD))
        val card = chatCard(w, itemsOf(w).single().id, ProposalChange(intensity = Intensity.NORMAL))

        w.adjustWithOneVoiceCheck.evaluate(TEST_USER)

        assertThat(w.plans.oneVoice).containsExactly(entry(card, OneVoiceKind.EASIER_THAN_CALL))
    }

    @Test
    fun `tomorrow's items, done items and an earlier day's chat card are not judged`() {
        val w = world(
            CallLevel.GO,
            workout(monday, intensity = Intensity.HARD, start = "07:00", status = WorkoutStatus.DONE),
            workout(day(1), intensity = Intensity.HARD),
            workout(monday, kind = PlannedKind.CYCLING, intensity = Intensity.HARD, start = "20:00"),
        )
        val items = itemsOf(w)
        val done = items.first { it.status == WorkoutStatus.DONE }
        val tomorrow = items.first { it.date == day(1) }
        val old = items.first { it.date == monday && it.status == WorkoutStatus.PLANNED }
        val easier = ProposalChange(intensity = Intensity.EASY)
        chatCard(w, done.id, easier)
        chatCard(w, tomorrow.id, easier)
        chatCard(w, old.id, easier, createdAt = instantAt(monday.minusDays(1), "20:00")) // an earlier day's chat card: expired by the pass

        w.adjustWithOneVoiceCheck.evaluate(TEST_USER)

        assertThat(w.plans.oneVoice).isEmpty()
    }

    @Test
    fun `a USER move is not judged against the call`() {
        // The call is EASY and today's session is NORMAL: a date-only card would read ABOVE_CALL, but a move asks nothing about effort.
        val w = world(CallLevel.EASY, workout(monday, intensity = Intensity.NORMAL, start = "18:00"))
        val plan = w.plans.plansOfWeek(TEST_USER, WEEK).single { it.status == PlanStatus.ACCEPTED }
        checkNotNull(
            w.plans.insertProposal(
                TEST_USER,
                Proposal(0, plan.id, itemsOf(w).single().id, ProposalTrigger.USER, ProposalStatus.OPEN, PlanSource.FALLBACK, ProposalChange(date = day(2)), "", w.clock.now),
            ),
        )

        w.adjustWithOneVoiceCheck.evaluate(TEST_USER)

        assertThat(w.plans.oneVoice).isEmpty()
    }

    @Test
    fun `no call today means no card is judged`() {
        val w = world(null, workout(monday, intensity = Intensity.HARD))
        chatCard(w, itemsOf(w).single().id, ProposalChange(intensity = Intensity.EASY))

        w.adjustWithOneVoiceCheck.evaluate(TEST_USER)

        assertThat(w.plans.oneVoice).isEmpty()
    }

    @Test
    fun `with the check off nothing is judged or marked`() {
        val w = world(CallLevel.GO, workout(monday, intensity = Intensity.HARD))
        chatCard(w, itemsOf(w).single().id, ProposalChange(intensity = Intensity.EASY))

        w.adjust.evaluate(TEST_USER)

        assertThat(w.plans.oneVoice).isEmpty()
    }

    private fun entry(id: Long, kind: OneVoiceKind) = java.util.AbstractMap.SimpleEntry(id, kind)
}
