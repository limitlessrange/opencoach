package dev.opencoach.core.chat

import dev.opencoach.core.TEST_USER
import dev.opencoach.core.coach.FakeLanguageModel
import dev.opencoach.core.plan.Intensity
import dev.opencoach.core.plan.PlanSource
import dev.opencoach.core.plan.PlannedKind
import dev.opencoach.core.plan.PlannerError
import dev.opencoach.core.plan.PlannerException
import dev.opencoach.core.plan.Proposal
import dev.opencoach.core.plan.ProposalChange
import dev.opencoach.core.plan.ProposalStatus
import dev.opencoach.core.plan.ProposalTrigger
import dev.opencoach.core.plan.WorkoutStatus
import dev.opencoach.core.planner.FakeCoachActions
import dev.opencoach.core.planner.FakeReads
import dev.opencoach.core.planner.PlannerWorld
import dev.opencoach.core.planner.WEEK
import dev.opencoach.core.planner.ZONE
import dev.opencoach.core.planner.content
import dev.opencoach.core.planner.day
import dev.opencoach.core.planner.instantAt
import dev.opencoach.core.planner.signals
import dev.opencoach.core.planner.workout
import dev.opencoach.core.shared.ModelReply
import dev.opencoach.core.shared.ModelStop
import dev.opencoach.core.shared.ToolCall
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

/** ADR 0021 R28.1: a proposal made in a chat turn has trigger CHAT and lives until the end of its local day, whatever the adjust triggers say. */
class ChatProposalLifecycleTest {
    private val monday = day(0)

    /** Monday 08:00, an accepted plan with a HARD run at 18:00 and a NORMAL strength at 20:00; returns the world and the two workout ids. */
    private fun world(model: FakeLanguageModel = FakeLanguageModel { _, _ -> error("no model call expected") }): Triple<PlannerWorld, Long, Long> {
        val w = PlannerWorld(model = model)
        w.clock.now = instantAt(monday, "08:00")
        w.sig.current = signals(today = monday)
        w.enable()
        val id = w.plans.createGenerating(TEST_USER, WEEK, w.clock.now)!!
        w.plans.complete(TEST_USER, id, content(workout(monday, intensity = Intensity.HARD, start = "18:00"), workout(monday, PlannedKind.STRENGTH, start = "20:00")), w.clock.now)
        w.plans.accept(TEST_USER, id, w.clock.now)
        val ids = w.plans.workouts(TEST_USER, id).map { it.id }
        return Triple(w, ids[0], ids[1])
    }

    private fun chatProposal(w: PlannerWorld, workoutId: Long, planId: Long = w.plans.plansOfWeek(TEST_USER, WEEK).single().id) =
        checkNotNull(w.plans.insertProposal(TEST_USER, Proposal(0, planId, workoutId, ProposalTrigger.CHAT, ProposalStatus.OPEN, PlanSource.MODEL, ProposalChange(intensity = Intensity.EASY), "Rust.", w.clock.now)))

    private fun status(w: PlannerWorld, id: Long) = w.plans.proposal(TEST_USER, id)!!.status

    @Test
    fun `a turn's propose_change is stored with trigger CHAT and source MODEL`() {
        var workoutId = 0L
        val (w, first, _) = world(
            FakeLanguageModel { _, n ->
                if (n == 1) ModelReply(null, listOf(ToolCall("c", "propose_change", """{"workoutId":$workoutId,"change":{"intensity":"EASY"},"why":"Rust."}""")), ModelStop.TOOL_CALLS)
                else ModelReply("ok", emptyList(), ModelStop.END)
            },
        )
        workoutId = first
        val messages = FakeCoachMessages()
        val actions = FakeCoachActions()
        val chat = CoachChatService(w.plans, w.profiles, messages, FakeChatTurnStore(w.plans, w.profiles, messages, actions), actions, w.contexts, w.sig, FakeReads(), w.models, w.clock, ZONE)

        val turn = chat.send(TEST_USER, "rustiger?", null)

        assertThat(turn.proposals.single().proposal).matches { it.trigger == ProposalTrigger.CHAT && it.source == PlanSource.MODEL }
    }

    @Test
    fun `a chat proposal survives the adjust evaluation of a check-in and of a sync run the same day, though no trigger holds`() {
        val (w, first, _) = world()
        val id = chatProposal(w, first)

        w.adjust.evaluate(TEST_USER) // after the check-in
        w.clock.now = instantAt(monday, "12:00")
        w.adjust.evaluate(TEST_USER) // after a sync run

        assertThat(status(w, id)).isEqualTo(ProposalStatus.OPEN)
    }

    @Test
    fun `an item with an OPEN chat proposal gets no model call and no new proposal while a trigger holds (R29_2)`() {
        val model = FakeLanguageModel { _, _ -> error("the model must not be called") }
        val (w, first, second) = world(model)
        w.sig.current = signals(today = monday, callLevel = dev.opencoach.core.call.CallLevel.EASY) // T1 holds for both items (HARD and NORMAL exceed EASY)
        val chat = chatProposal(w, first)
        chatProposal(w, second)

        assertThat(w.adjust.evaluate(TEST_USER)).isZero()
        assertThat(w.adjust.evaluate(TEST_USER)).isZero()

        assertThat(model.requests).isEmpty()
        assertThat(status(w, chat)).isEqualTo(ProposalStatus.OPEN)
    }

    @Test
    fun `GET week hides a chat proposal of an earlier local day (R29_4)`() {
        val (w, first, _) = world()
        chatProposal(w, first)
        assertThat(w.view.week(TEST_USER, WEEK).proposals).hasSize(1)

        w.clock.now = instantAt(day(1), "07:00")
        w.sig.current = signals(today = day(1))

        assertThat(w.view.week(TEST_USER, WEEK).proposals).isEmpty()
    }

    @Test
    fun `a trigger proposal whose trigger no longer holds is still expired, only CHAT is exempt`() {
        val (w, first, second) = world()
        val chat = chatProposal(w, second)
        val t1 = checkNotNull(w.plans.insertProposal(TEST_USER, Proposal(0, w.plans.plansOfWeek(TEST_USER, WEEK).single().id, first, ProposalTrigger.T1, ProposalStatus.OPEN, PlanSource.FALLBACK, ProposalChange(intensity = Intensity.NORMAL), "x", w.clock.now)))

        w.adjust.evaluate(TEST_USER)

        assertThat(status(w, t1)).isEqualTo(ProposalStatus.EXPIRED)
        assertThat(status(w, chat)).isEqualTo(ProposalStatus.OPEN)
    }

    @Test
    fun `a chat proposal expires at the end of its local day, in the next evaluation and on accept`() {
        val (w, first, second) = world()
        val a = chatProposal(w, first)
        val b = chatProposal(w, second)

        w.clock.now = instantAt(day(1), "07:00")
        w.sig.current = signals(today = day(1))
        assertThatThrownBy { w.proposalService.accept(TEST_USER, a) }.isInstanceOfSatisfying(PlannerException::class.java) { assertThat(it.error).isEqualTo(PlannerError.PROPOSAL_CLOSED) }
        assertThat(status(w, a)).isEqualTo(ProposalStatus.EXPIRED)

        w.adjust.evaluate(TEST_USER)
        assertThat(status(w, b)).isEqualTo(ProposalStatus.EXPIRED)
    }

    @Test
    fun `accepting another proposal of the day expires a chat proposal for the day's other item`() {
        val (w, first, second) = world()
        val chat = chatProposal(w, second)
        val other = checkNotNull(w.plans.insertProposal(TEST_USER, Proposal(0, w.plans.plansOfWeek(TEST_USER, WEEK).single().id, first, ProposalTrigger.T1, ProposalStatus.OPEN, PlanSource.FALLBACK, ProposalChange(intensity = Intensity.EASY), "x", w.clock.now)))

        w.proposalService.accept(TEST_USER, other)

        assertThat(status(w, chat)).isEqualTo(ProposalStatus.EXPIRED)
    }

    @Test
    fun `a chat proposal is expired with its plan and by a manual status of its item`() {
        val (w, first, second) = world()
        val a = chatProposal(w, first)
        val b = chatProposal(w, second)

        w.planner.setWorkoutStatus(TEST_USER, first, WorkoutStatus.SKIPPED)
        assertThat(status(w, a)).isEqualTo(ProposalStatus.EXPIRED)

        w.planner.discard(TEST_USER, w.plans.plansOfWeek(TEST_USER, WEEK).single().id)
        assertThat(status(w, b)).isEqualTo(ProposalStatus.EXPIRED)
    }
}
