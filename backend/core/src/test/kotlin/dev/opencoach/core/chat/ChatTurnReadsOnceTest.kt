package dev.opencoach.core.chat

import dev.opencoach.core.TEST_USER
import dev.opencoach.core.coach.FakeLanguageModel
import dev.opencoach.core.plan.Intensity
import dev.opencoach.core.planner.FakeCoachActions
import dev.opencoach.core.planner.FakeReads
import dev.opencoach.core.planner.PlannerWorld
import dev.opencoach.core.planner.WEEK
import dev.opencoach.core.planner.ZONE
import dev.opencoach.core.planner.busy
import dev.opencoach.core.planner.content
import dev.opencoach.core.planner.day
import dev.opencoach.core.planner.instantAt
import dev.opencoach.core.planner.signals
import dev.opencoach.core.planner.workout
import dev.opencoach.core.profile.CoachProfile
import dev.opencoach.core.shared.ModelReply
import dev.opencoach.core.shared.ModelStop
import dev.opencoach.core.shared.ToolCall
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

/** Performance contract of a chat turn: what it prepares once (signals, recipes, a plan's workouts) it does not read again per tool call. */
class ChatTurnReadsOnceTest {
    private val monday = day(0)

    private class Turn(val world: PlannerWorld, val workoutId: Long)

    private fun turn(): Pair<Turn, CoachChatService> {
        var workoutId = 0L
        val model = FakeLanguageModel { _, n ->
            if (n == 1) {
                ModelReply(
                    null,
                    listOf(
                        ToolCall("a", "get_day", """{"date":"$monday"}"""),
                        ToolCall("b", "get_free_slots", """{"date":"$monday"}"""),
                        ToolCall("c", "get_body", "{}"),
                        ToolCall("d", "propose_change", """{"workoutId":$workoutId,"change":{"intensity":"EASY"},"why":"Rust."}"""),
                    ),
                    ModelStop.TOOL_CALLS,
                )
            } else {
                ModelReply("ok", emptyList(), ModelStop.END)
            }
        }
        val w = PlannerWorld(model = model)
        w.clock.now = instantAt(monday, "08:00")
        w.sig.current = signals(today = monday)
        w.enable()
        val id = checkNotNull(w.plans.createGenerating(TEST_USER, WEEK, w.clock.now))
        w.plans.complete(TEST_USER, id, content(workout(monday, intensity = Intensity.HARD, start = "18:00")), w.clock.now)
        w.plans.accept(TEST_USER, id, w.clock.now)
        workoutId = w.plans.workouts(TEST_USER, id).single().id
        val messages = FakeCoachMessages()
        val actions = FakeCoachActions()
        val chat = CoachChatService(w.plans, w.profiles, messages, FakeChatTurnStore(w.plans, w.profiles, messages, actions), actions, w.contexts, w.sig, FakeReads(), w.models, w.clock, ZONE)
        return Turn(w, workoutId) to chat
    }

    @Test
    fun `a turn that reads the day, the free slots and the body and proposes a change computes the signals once`() {
        val (t, chat) = turn()
        val before = t.world.sig.calls

        val reply = chat.send(TEST_USER, "rustiger vandaag?", null)

        assertThat(reply.proposals).describedAs("the proposal was accepted by the validator, so propose_change really ran").hasSize(1)
        assertThat(t.world.sig.calls - before).isEqualTo(1) // was 4: context, guardrails, propose_change, get_body
    }

    @Test
    fun `a turn reads the recipes and a plan's workouts once however many tools need them`() {
        val (t, chat) = turn()
        val recipesBefore = t.world.recipes.reads
        val workoutsBefore = t.world.plans.workoutReads

        chat.send(TEST_USER, "rustiger vandaag?", null)

        assertThat(t.world.recipes.reads - recipesBefore).isEqualTo(1) // was 3 (context, week guardrails, adjust input)
        assertThat(t.world.plans.workoutReads - workoutsBefore).isEqualTo(1) // was 3 (get_day, get_free_slots, propose_change)
    }

    @Test
    fun `the adjust input of one place has today and tomorrow in its busy days, whatever the week`() {
        val w = PlannerWorld()
        w.clock.now = instantAt(WEEK.plusDays(6), "10:00") // a Sunday: tomorrow is next week
        val input = w.contexts.adjustInput(TEST_USER, WEEK, CoachProfile(), signals(today = WEEK.plusDays(6), energyToday = 2))

        assertThat(input.g.busy.keys).contains(WEEK.plusDays(6), WEEK.plusDays(7))
        assertThat(input.energyToday).isEqualTo(2)
    }
}
