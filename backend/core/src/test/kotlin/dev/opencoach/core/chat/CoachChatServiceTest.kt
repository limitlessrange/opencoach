package dev.opencoach.core.chat

import dev.opencoach.core.TEST_USER
import dev.opencoach.core.call.CallLevel
import dev.opencoach.core.coach.ActionStatus
import dev.opencoach.core.coach.ProfileChange
import dev.opencoach.core.coach.ProfilePayload
import dev.opencoach.core.coach.FakeLanguageModel
import dev.opencoach.core.coach.FakeLanguageModels
import dev.opencoach.core.shared.ModelException
import dev.opencoach.core.shared.ModelMessage
import dev.opencoach.core.shared.ModelPurpose
import dev.opencoach.core.shared.ModelReply
import dev.opencoach.core.shared.ModelStatus
import dev.opencoach.core.shared.ModelStop
import dev.opencoach.core.shared.ToolCall
import dev.opencoach.core.model.UserId
import dev.opencoach.core.plan.Intensity
import dev.opencoach.core.plan.PlanSource
import dev.opencoach.core.plan.PlanWorkout
import dev.opencoach.core.plan.PlannerError
import dev.opencoach.core.plan.PlannerException
import dev.opencoach.core.plan.Proposal
import dev.opencoach.core.plan.ProposalChange
import dev.opencoach.core.plan.ProposalStatus
import dev.opencoach.core.chat.port.ChatKind
import dev.opencoach.core.chat.port.ChatRole
import dev.opencoach.core.chat.port.CoachMessage
import dev.opencoach.core.chat.port.CoachMessageRepository
import dev.opencoach.core.chat.port.CoachReplyDraft
import dev.opencoach.core.profile.CoachProfile
import dev.opencoach.core.planner.FakeCoachActions
import dev.opencoach.core.planner.FakeProfiles
import dev.opencoach.core.planner.FakeReads
import dev.opencoach.core.planner.FakeWeekPlans
import dev.opencoach.core.planner.FakeWeightQueries
import dev.opencoach.core.planner.PlannerContexts
import dev.opencoach.core.planner.PlannerWorld
import dev.opencoach.core.planner.WEEK
import dev.opencoach.core.planner.ZONE
import dev.opencoach.core.planner.busy
import dev.opencoach.core.planner.content
import dev.opencoach.core.planner.day
import dev.opencoach.core.planner.instantAt
import dev.opencoach.core.planner.signals
import dev.opencoach.core.planner.workout
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import java.time.Instant

/** In-memory [CoachMessageRepository]; [failAppend] makes the write fail like a database error. */
class FakeCoachMessages : CoachMessageRepository {
    val rows = mutableListOf<Pair<UserId, CoachMessage>>()
    private var next = 1L

    private fun of(userId: UserId) = rows.filter { it.first == userId }.map { it.second }

    override fun page(userId: UserId, before: Long?, limit: Int): List<CoachMessage> {
        pageQueries++
        return of(userId).filter { before == null || it.id < before }.sortedBy { it.id }.takeLast(limit)
    }
    var pageQueries = 0
        private set
    override fun recent(userId: UserId, limit: Int) = of(userId).sortedBy { it.id }.takeLast(limit)
    override fun countUserMessages(userId: UserId, from: Instant, to: Instant) =
        of(userId).count { it.role == ChatRole.USER && it.createdAt >= from && it.createdAt < to }

    override fun latestUserMessageAt(userId: UserId, from: Instant, to: Instant) =
        of(userId).filter { it.role == ChatRole.USER && it.createdAt >= from && it.createdAt < to }.maxOfOrNull { it.createdAt }

    override fun between(userId: UserId, from: Instant, to: Instant, limit: Int) =
        of(userId).filter { it.createdAt >= from && it.createdAt < to && it.kind == ChatKind.TEXT }.sortedBy { it.id }.takeLast(limit)

    fun appendCoach(userId: UserId, text: String, now: Instant, opening: String? = null): CoachMessage =
        CoachMessage(next++, ChatRole.COACH, text, ChatKind.TEXT, emptyList(), now, opening = opening).also { rows += userId to it }

    override fun appendTurn(userId: UserId, userText: String, reply: CoachReplyDraft, now: Instant): CoachMessage {
        rows += userId to CoachMessage(next++, ChatRole.USER, userText, ChatKind.TEXT, emptyList(), now)
        return CoachMessage(next++, ChatRole.COACH, reply.text, reply.kind, reply.proposalIds, now, reply.links).also { rows += userId to it }
    }
}

/** ADR 0021 section 5, R5, R8: the chat turn with a scripted model: tool loop, proposals through the validator, profile intake, failures. */
class CoachChatServiceTest {

    private val monday = day(0)

    private fun call(name: String, args: String, id: String = "c-$name") = ToolCall(id, name, args)

    private fun toolCalls(vararg calls: ToolCall) = ModelReply(null, calls.toList(), ModelStop.TOOL_CALLS)

    private fun answer(text: String) = ModelReply(text, emptyList(), ModelStop.END)

    private class Fixture(
        val world: PlannerWorld, val model: FakeLanguageModel, val messages: FakeCoachMessages, val chat: CoachChatService, val store: FakeChatTurnStore,
        val actions: FakeCoachActions, val reads: FakeReads,
    )

    private fun fixture(
        enabled: Boolean = true,
        status: ModelStatus = ModelStatus.AVAILABLE,
        dailyLimit: Int = 40,
        turnDeadline: java.time.Duration = CoachChatService.DEFAULT_TURN_DEADLINE,
        notes: dev.opencoach.core.chat.port.DailyNoteRepository? = null,
        profile: CoachProfile = CoachProfile(),
        contexts: (PlannerWorld) -> PlannerContexts = { it.contexts },
        script: (dev.opencoach.core.shared.ModelRequest, Int) -> ModelReply,
    ): Fixture {
        val model = FakeLanguageModel(status, script)
        val world = PlannerWorld(model = model)
        world.clock.now = instantAt(monday, "08:00")
        world.sig.current = signals(today = monday)
        if (enabled) world.enable(profile) else world.profiles.rows[TEST_USER] = profile
        val messages = FakeCoachMessages()
        val actions = FakeCoachActions()
        val reads = FakeReads()
        val store = FakeChatTurnStore(world.plans, world.profiles, messages, actions)
        val chat = CoachChatService(
            world.plans, world.profiles, messages, store, actions, contexts(world), world.sig, reads, world.models, world.clock, ZONE, dailyLimit, turnDeadline, notes = notes,
        )
        return Fixture(world, model, messages, chat, store, actions, reads)
    }

    /** An accepted plan for the week with [workouts]; returns the stored ids. */
    private fun accept(w: PlannerWorld, vararg workouts: PlanWorkout): List<Long> {
        val id = w.plans.createGenerating(TEST_USER, WEEK, w.clock.now)!!
        w.plans.complete(TEST_USER, id, content(*workouts), w.clock.now)
        w.plans.accept(TEST_USER, id, w.clock.now)
        return w.plans.workouts(TEST_USER, id).map { it.id }
    }

    @Test
    fun `a plain turn sends system prompt with the context, then stores the user message and the reply`() {
        val f = fixture { _, _ -> answer("Hoi, dat ziet er goed uit.") }

        val turn = f.chat.send(TEST_USER, "  Hoe staat mijn week ervoor?  ", null)

        assertThat(turn.reply).matches { it.role == ChatRole.COACH && it.text == "Hoi, dat ziet er goed uit." && it.kind == ChatKind.TEXT }
        assertThat(f.messages.rows.map { it.second.text }).containsExactly("Hoe staat mijn week ervoor?", "Hoi, dat ziet er goed uit.")
        val request = f.model.requests.single()
        assertThat(request.purpose).isEqualTo(ModelPurpose.CHAT)
        assertThat(request.system).contains("Intake: not done yet.").contains("\"rules\"").contains("\"calendar\"")
        assertThat(request.messages).containsExactly(ModelMessage.User("Hoe staat mijn week ervoor?"))
        assertThat(request.tools.map { it.name }).containsExactly(
            "get_week", "get_day", "get_free_slots", "search_recipes", "get_weight_trend", "propose_change", "update_profile",
            "get_food_day", "get_checkin", "get_status", "get_activities", "get_journal", "get_body", "log_food", "set_fixed_meal", "fill_checkin", "log_spot", "show_link",
            "log_journal", "set_workout_status", "edit_food", "delete_food", "request_week_draft", "set_feel",
        )
    }

    @Test
    fun `the note line names the asked activity while it has no feel, and not after`() {
        val feels = dev.opencoach.core.notify.FakeFeels()
        val notes = FakeDailyNotes()
        notes.rows[Triple(TEST_USER.value, monday, PartOfDay.MORNING)] = dev.opencoach.core.chat.port.DailyNote(
            monday, PartOfDay.MORNING, dev.opencoach.core.chat.port.NoteStatus.READY, "Rustig aan. Hoe ging het hardlopen vandaag?", instantAt(monday, "07:45"), feelAskActivityId = 7,
        )
        fun chatFixture() = fixture(
            notes = notes,
            contexts = { w ->
                PlannerContexts(
                    w.sig, w.calendar, w.recipes, dev.opencoach.core.weight.WeightService(FakeWeightQueries(), w.clock, ZONE), w.workouts, w.clock, ZONE,
                    sessions = w.sessions, overrides = w.overrides, feels = feels,
                )
            },
        ) { _, _ -> answer("ok") }.also { it.world.workouts.activities += dev.opencoach.core.workout.workout(7, "2026-11-30T06:30:00Z", "running") }

        val open = chatFixture()
        open.chat.send(TEST_USER, "ging goed", null)
        assertThat(open.model.requests.single().system)
            .contains("This is the note you showed on Vandaag at 07:45: Rustig aan. Hoe ging het hardlopen vandaag? It asked how activity 7 went (running, today).")

        feels.save(TEST_USER, 7, dev.opencoach.core.notify.Feel.GOOD, null, instantAt(monday, "07:50"))
        val answered = chatFixture()
        answered.chat.send(TEST_USER, "nog iets", null)
        assertThat(answered.model.requests.single().system).contains("This is the note you showed on Vandaag at 07:45: Rustig aan. Hoe ging het hardlopen vandaag?\n").doesNotContain("It asked how activity")
    }

    @Test
    fun `the system prompt holds the set_feel line`() {
        val f = fixture { _, _ -> answer("ok") }

        f.chat.send(TEST_USER, "hoi", null)

        assertThat(f.model.requests.single().system).contains(
            "When the person tells you how a recent workout went, use set_feel with GOOD (it went well) or HARD (it was tough) for that activity, " +
                "with the id the note's question names or one from get_activities; if it is unclear which workout or which of the two, ask first. " +
                "The card stores only that label: never repeat their reasons in it.",
        )
    }

    @Test
    fun `the system prompt carries today's latest READY note of Vandaag with the time it was written, and no FAILED one`() {
        val notes = FakeDailyNotes()
        notes.rows[Triple(TEST_USER.value, monday, PartOfDay.MORNING)] =
            dev.opencoach.core.chat.port.DailyNote(monday, PartOfDay.MORNING, dev.opencoach.core.chat.port.NoteStatus.READY, "Rustig aan vandaag.", instantAt(monday, "07:45"))
        notes.rows[Triple(TEST_USER.value, monday, PartOfDay.AFTERNOON)] =
            dev.opencoach.core.chat.port.DailyNote(monday, PartOfDay.AFTERNOON, dev.opencoach.core.chat.port.NoteStatus.FAILED, null, instantAt(monday, "13:00"))
        val f = fixture(notes = notes) { _, _ -> answer("ok") }

        f.chat.send(TEST_USER, "hoezo rustig aan?", null)

        assertThat(f.model.requests.single().system).contains("This is the note you showed on Vandaag at 07:45: Rustig aan vandaag.")
    }

    @Test
    fun `the system prompt has no note line when there is no note today`() {
        val f = fixture(notes = FakeDailyNotes()) { _, _ -> answer("ok") }

        f.chat.send(TEST_USER, "hoi", null)

        assertThat(f.model.requests.single().system).doesNotContain("note you showed")
    }

    @Test
    fun `the system prompt says the coach cannot change anything itself, that changes are cards, and that food goes through log_food`() {
        val f = fixture { _, _ -> answer("ok") }

        f.chat.send(TEST_USER, "hoi", null)

        val system = f.model.requests.single().system
        assertThat(system).contains("You cannot change anything yourself").contains("card that the person taps").contains("never say that it is done")
        assertThat(system).contains("log_food").contains("never into the profile or the notes").contains("show_link")
    }

    @Test
    fun `the last 20 messages travel with the next turn, the older ones do not`() {
        val f = fixture { _, _ -> answer("ok") }
        repeat(12) { f.chat.send(TEST_USER, "vraag $it", null) } // 24 stored messages

        f.chat.send(TEST_USER, "de laatste", null)

        val sent = f.model.requests.last().messages
        assertThat(sent).hasSize(21)
        assertThat(sent.first()).isEqualTo(ModelMessage.User("vraag 2")) // 24 stored: the oldest four are cut (vraag 0 and 1)
        assertThat(sent.last()).isEqualTo(ModelMessage.User("de laatste"))
    }

    @Test
    fun `a tool round is executed and its result goes back to the model, the turn stores only the final text`() {
        val f = fixture { request, n ->
            if (n == 1) toolCalls(call("get_weight_trend", "{}"), call("search_recipes", """{"query":"soep"}"""))
            else answer("Je recept: ${(request.messages.last() as ModelMessage.ToolResult).name}")
        }

        val turn = f.chat.send(TEST_USER, "Wat eten we?", null)

        val second = f.model.requests[1].messages
        assertThat(second[1]).isEqualTo(ModelMessage.Assistant(null, listOf(call("get_weight_trend", "{}"), call("search_recipes", """{"query":"soep"}"""))))
        val results = second.filterIsInstance<ModelMessage.ToolResult>()
        assertThat(results.map { it.callId }).containsExactly("c-get_weight_trend", "c-search_recipes")
        assertThat(results[1].json).contains("Linzensoep").doesNotContain("Curry")
        assertThat(turn.reply.text).isEqualTo("Je recept: search_recipes")
        assertThat(f.messages.rows).hasSize(2) // tool calls are never stored
    }

    @Test
    fun `a model that keeps calling tools ends after 6 rounds with a TOOL_LIMIT reply that is stored`() {
        val f = fixture { _, _ -> toolCalls(call("get_week", "{}")) }

        val turn = f.chat.send(TEST_USER, "Plan alles", "en")

        assertThat(f.model.requests).hasSize(CoachChatService.MAX_TOOL_ROUNDS + 1)
        assertThat(turn.reply.kind).isEqualTo(ChatKind.TOOL_LIMIT)
        assertThat(turn.reply.text).isEqualTo("That was too much at once. Could you ask one thing at a time?")
        assertThat(f.messages.rows.map { it.second.kind }).containsExactly(ChatKind.TEXT, ChatKind.TOOL_LIMIT)
    }

    @Test
    fun `propose_change makes a validated proposal that is written after the turn, never applied`() {
        val f = fixture { _, n ->
            if (n == 1) toolCalls(call("propose_change", """{"workoutId":100,"change":{"intensity":"EASY"},"why":"Je herstel is laag."}"""))
            else answer("Ik heb een voorstel gedaan.")
        }
        accept(f.world, workout(monday, intensity = Intensity.HARD, start = "18:00"))
        f.world.sig.current = signals(today = monday, callLevel = CallLevel.EASY)

        val turn = f.chat.send(TEST_USER, "Kan het rustiger?", null)

        val proposal = f.world.plans.proposal(TEST_USER, turn.reply.proposalIds.single())!!
        assertThat(proposal).matches { it.source == PlanSource.MODEL && it.status == ProposalStatus.OPEN && it.change == ProposalChange(intensity = Intensity.EASY) && it.why == "Je herstel is laag." }
        assertThat(turn.proposals.single().workout.intensity).isEqualTo(Intensity.HARD) // the item is unchanged
        assertThat((f.model.requests[1].messages.last() as ModelMessage.ToolResult).isError).isFalse()
    }

    @Test
    fun `propose_change that breaks a rule comes back as an error result the model sees and creates nothing`() {
        val f = fixture { _, n ->
            if (n == 1) toolCalls(call("propose_change", """{"workoutId":100,"change":{"intensity":"HARD"},"why":"Lekker pushen."}"""))
            else answer("Dat mag niet.")
        }
        accept(f.world, workout(monday, intensity = Intensity.NORMAL, start = "18:00"))

        val turn = f.chat.send(TEST_USER, "Zwaarder graag", null)

        val result = f.model.requests[1].messages.last() as ModelMessage.ToolResult
        assertThat(result.isError).isTrue()
        assertThat(result.json).contains("BREAKS_RULES")
        assertThat(turn.reply.proposalIds).isEmpty()
        assertThat(f.world.plans.proposalsOfWorkout(TEST_USER, 100)).isEmpty()
    }

    @Test
    fun `propose_change for a workout that is not in the accepted plan is an error, also another plan's item`() {
        val f = fixture { _, n ->
            if (n == 1) toolCalls(call("propose_change", """{"workoutId":999,"change":{"rest":true},"why":"Rust."}""")) else answer("ok")
        }
        accept(f.world, workout(monday))

        f.chat.send(TEST_USER, "rust?", null)

        assertThat((f.model.requests[1].messages.last() as ModelMessage.ToolResult).json).contains("NO_SUCH_WORKOUT")
    }

    @Test
    fun `update_profile during the intake prepares ONE profile card with every field and intakeDone, writes nothing, and the whitelist keeps enabled out`() {
        val f = fixture(enabled = true) { _, n ->
            when (n) {
                1 -> toolCalls(
                    call("update_profile", """{"field":"goalText","value":"Afvallen en sterker worden"}""", "a"),
                    call("update_profile", """{"field":"weightGoalKg","value":"80,5"}""", "b"),
                    call("update_profile", """{"field":"enabled","value":"false"}""", "c"),
                    call("update_profile", """{"field":"intakeDone","value":"true"}""", "d"),
                )
                else -> answer("Bedankt, ik ken je nu.")
            }
        }

        val turn = f.chat.send(TEST_USER, "Ik wil afvallen", null)

        // Nothing is written by the turn (ADR 0025 section 2): the profile is as it was.
        val stored = f.world.profiles.rows.getValue(TEST_USER)
        assertThat(stored).matches { it.goalText.isEmpty() && it.weightGoalKg == null && !it.intakeDone && it.enabled }
        val card = f.actions.of(TEST_USER).single()
        assertThat(card.status).isEqualTo(ActionStatus.OPEN)
        assertThat((card.payload as ProfilePayload).changes.map { it.field }).containsExactly("goalText", "weightGoalKg", "intakeDone")
        assertThat(turn.extras.actions.single().lines).containsExactly("Wat je wilt bereiken: Afvallen en sterker worden", "Streefgewicht: 80,5 kg", "Kennismaking klaar: ja")
        val results = f.model.requests[1].messages.filterIsInstance<ModelMessage.ToolResult>()
        assertThat(results.map { it.isError }).containsExactly(false, false, true, false)
        assertThat(results[2].json).contains("FIELD_NOT_ALLOWED")
        assertThat(results[0].json).contains("prepared").contains("never that it is done")
        assertThat(f.chat.send(TEST_USER, "nog iets", null)).isNotNull
        assertThat(f.model.requests.last().system).describedAs("the intake is open until the person taps").contains("Intake: not done yet.")
    }

    @Test
    fun `the same profile field changed twice in a turn is one line with the last value`() {
        val f = fixture { _, n ->
            if (n == 1) toolCalls(call("update_profile", """{"field":"notes","value":"een"}""", "a"), call("update_profile", """{"field":"notes","value":"twee"}""", "b"))
            else answer("ok")
        }

        f.chat.send(TEST_USER, "notitie", null)

        assertThat((f.actions.of(TEST_USER).single().payload as ProfilePayload).changes).containsExactly(ProfileChange("notes", "twee"))
    }

    @Test
    fun `update_profile with a value out of range prepares no card and tells the model`() {
        val f = fixture { _, n ->
            if (n == 1) toolCalls(call("update_profile", """{"field":"weightGoalKg","value":"5"}""")) else answer("Dat klopt niet.")
        }

        f.chat.send(TEST_USER, "ik wil 5 kilo wegen", null)

        assertThat(f.actions.rows).isEmpty()
        assertThat((f.model.requests[1].messages.last() as ModelMessage.ToolResult)).matches { it.isError && it.json.contains("INVALID_PROFILE") }
    }

    @Test
    fun `update_profile takes weightPaceKgPerWeek of 0, 0_25, 0_5 and 0_75 only, after a direction was chosen`() {
        val f = fixture { _, n ->
            when (n) {
                1 -> toolCalls(
                    call("update_profile", """{"field":"weightDirection","value":"LOSE"}""", "d"),
                    call("update_profile", """{"field":"weightPaceKgPerWeek","value":"0,25"}""", "a"),
                    call("update_profile", """{"field":"weightPaceKgPerWeek","value":"0.6"}""", "b"),
                )
                else -> answer("ok")
            }
        }

        f.chat.send(TEST_USER, "ik wil rustiger afvallen", null)

        assertThat((f.actions.of(TEST_USER).single().payload as ProfilePayload).changes)
            .containsExactly(ProfileChange("weightDirection", "LOSE"), ProfileChange("weightPaceKgPerWeek", "0,25"))
        assertThat(f.model.requests[1].messages.filterIsInstance<ModelMessage.ToolResult>().map { it.isError }).containsExactly(false, false, true)
        assertThat(f.model.requests[0].tools.first { it.name == "update_profile" }.parametersSchema).contains("weightPaceKgPerWeek").contains("weightDirection")
    }

    @Test
    fun `a pace without a chosen direction is refused, the coach never assumes weight loss (ADR 0022 F23)`() {
        val f = fixture { _, n ->
            if (n == 1) toolCalls(call("update_profile", """{"field":"weightPaceKgPerWeek","value":"0,5"}""")) else answer("Wil je afvallen, houden of aankomen?")
        }

        f.chat.send(TEST_USER, "ik wil sneller", null)

        assertThat(f.actions.rows).isEmpty()
        assertThat(f.model.requests[1].messages.last() as ModelMessage.ToolResult).matches { it.isError && it.json.contains("INVALID_PROFILE") }
    }

    @Test
    fun `a direction must be one of LOSE, HOLD and GAIN and its pace one that direction allows`() {
        val f = fixture { _, n ->
            when (n) {
                1 -> toolCalls(
                    call("update_profile", """{"field":"weightDirection","value":"SHRINK"}""", "a"),
                    call("update_profile", """{"field":"weightDirection","value":"gain"}""", "b"),
                    call("update_profile", """{"field":"weightPaceKgPerWeek","value":"0,75"}""", "c"),
                    call("update_profile", """{"field":"weightPaceKgPerWeek","value":"0,5"}""", "d"),
                )
                else -> answer("ok")
            }
        }

        f.chat.send(TEST_USER, "ik wil aankomen", null)

        assertThat(f.model.requests[1].messages.filterIsInstance<ModelMessage.ToolResult>().map { it.isError }).containsExactly(true, false, true, false)
        assertThat((f.actions.of(TEST_USER).single().payload as ProfilePayload).changes)
            .containsExactly(ProfileChange("weightDirection", "gain"), ProfileChange("weightPaceKgPerWeek", "0,5"))
    }

    @Test
    fun `the intake asks whether they want to lose, maintain or gain and the prompt says never to assume weight loss, nor to make up for an over day`() {
        val f = fixture { _, _ -> answer("Hoi") }

        f.chat.send(TEST_USER, "hoi", null)

        val system = f.model.requests.single().system
        assertThat(system).contains("whether they want to lose weight, maintain it or gain it (and how fast)")
        assertThat(system).contains("Never assume that the person wants to lose weight")
        assertThat(system).contains("weightDirection")
        assertThat(system).contains("never of making up for the day")
        assertThat(system.indexOf("whether they want to lose weight")).isLessThan(system.indexOf("weight goal and date"))
    }

    @Test
    fun `get_free_slots lists the time between busy intervals with the buffer`() {
        val f = fixture { request, n ->
            if (n == 1) toolCalls(call("get_free_slots", """{"date":"2026-12-02"}""")) else answer((request.messages.last() as ModelMessage.ToolResult).json)
        }
        f.world.calendar.intervals += dev.opencoach.core.planner.port.BusyInterval(instantAt(day(2), "09:00"), instantAt(day(2), "17:00"), false)

        val turn = f.chat.send(TEST_USER, "wanneer kan ik trainen woensdag?", null)

        // earliest 06:30, latest end 21:30, busy 09:00-17:00 with a 30 minute buffer: 06:30-08:30 and 17:30-21:30
        assertThat(turn.reply.text).contains("\"start\":\"06:30\",\"end\":\"08:30\"").contains("\"start\":\"17:30\",\"end\":\"21:30\"")
    }

    @Test
    fun `a model failure stores nothing, neither message nor proposal nor profile change (R8)`() {
        val f = fixture { _, n ->
            if (n == 1) toolCalls(
                call("update_profile", """{"field":"goalText","value":"nieuw doel"}""", "a"),
                call("propose_change", """{"workoutId":100,"change":{"rest":true},"why":"Rust."}""", "b"),
            ) else throw ModelException.Unavailable("down")
        }
        accept(f.world, workout(monday, intensity = Intensity.NORMAL, start = "18:00"))
        val before = f.world.profiles.rows.getValue(TEST_USER)

        assertThatThrownBy { f.chat.send(TEST_USER, "hallo", "en") }.isInstanceOfSatisfying(ChatException::class.java) { assertThat(it.error).isEqualTo(ChatError.COACH_FAILED) }

        assertThat(f.messages.rows).isEmpty()
        assertThat(f.actions.rows).describedAs("a failed turn stores no card").isEmpty()
        assertThat(f.world.plans.proposalsOfWorkout(TEST_USER, 100)).isEmpty()
        assertThat(f.world.profiles.rows.getValue(TEST_USER)).isEqualTo(before) // not even the language
    }

    @Test
    fun `an opt-out or an edit made while the turn runs stays and the turn writes no profile, only the language (R29_1, ADR 0025)`() {
        val f = fixture { _, n ->
            if (n == 1) toolCalls(call("update_profile", """{"field":"goalText","value":"nieuw doel"}""")) else answer("ok")
        }
        // The user switches the coach off and edits their notes while the model works; the turn must not undo either.
        val model = FakeLanguageModel { _, n ->
            if (n == 1) toolCalls(call("update_profile", """{"field":"goalText","value":"nieuw doel"}""")) else {
                f.world.profiles.rows[TEST_USER] = f.world.profiles.rows.getValue(TEST_USER).copy(enabled = false, notes = "eigen notitie")
                answer("ok")
            }
        }
        f.world.models = FakeLanguageModels(model)
        val chat = CoachChatService(
            f.world.plans, f.world.profiles, f.messages, f.store, f.actions, f.world.contexts, f.world.sig, f.reads, f.world.models, f.world.clock, ZONE,
        )

        chat.send(TEST_USER, "hallo", "en")

        val saved = f.world.profiles.rows.getValue(TEST_USER)
        assertThat(saved.enabled).describedAs("the opt-out").isFalse()
        assertThat(saved.notes).describedAs("an edit made meanwhile").isEqualTo("eigen notitie")
        assertThat(saved.goalText).describedAs("the card is not applied until the tap").isEmpty()
        assertThat(saved.language).isEqualTo("en")
        assertThat(f.actions.of(TEST_USER).single().status).isEqualTo(ActionStatus.OPEN)
    }

    @Test
    fun `a turn that outlasts its deadline is COACH_FAILED and stores nothing (R29_5)`() {
        val f = fixture(turnDeadline = java.time.Duration.ofMillis(40)) { _, _ ->
            Thread.sleep(80)
            toolCalls(call("update_profile", """{"field":"goalText","value":"x"}"""))
        }

        assertThatThrownBy { f.chat.send(TEST_USER, "hallo", null) }.isInstanceOfSatisfying(ChatException::class.java) { assertThat(it.error).isEqualTo(ChatError.COACH_FAILED) }

        assertThat(f.messages.rows).isEmpty()
        assertThat(f.world.profiles.rows.getValue(TEST_USER).goalText).isEmpty()
        assertThat(f.model.requests).hasSize(1) // no second call after the deadline
    }

    @Test
    fun `an empty, refused or filtered reply is COACH_FAILED and stores nothing`() {
        for (reply in listOf(ModelReply("", emptyList(), ModelStop.END), ModelReply(null, emptyList(), ModelStop.END), ModelReply("nope", emptyList(), ModelStop.REFUSED))) {
            val f = fixture { _, _ -> reply }
            assertThatThrownBy { f.chat.send(TEST_USER, "hallo", null) }.isInstanceOfSatisfying(ChatException::class.java) { assertThat(it.error).isEqualTo(ChatError.COACH_FAILED) }
            assertThat(f.messages.rows).isEmpty()
        }
    }

    @Test
    fun `rate limited, rejected and unavailable models all end as COACH_FAILED`() {
        for (failure in listOf(ModelException.RateLimited("429"), ModelException.Rejected("401"), ModelException.Unavailable("5xx"))) {
            val f = fixture { _, _ -> throw failure }
            assertThatThrownBy { f.chat.send(TEST_USER, "hallo", null) }.isInstanceOfSatisfying(ChatException::class.java) { assertThat(it.error).isEqualTo(ChatError.COACH_FAILED) }
        }
    }

    // ------------------------------------------------------------------------------------------------ ADR 0048 R6: the limit holds at the same moment

    /** A model that holds its call number [holdCall] until [release]; the other calls answer at once. [entered] counts down when that call is in. */
    private class HeldModel(private val holdCall: Int = 1) {
        val entered = java.util.concurrent.CountDownLatch(1)
        val release = java.util.concurrent.CountDownLatch(1)

        fun script(reply: ModelReply): (dev.opencoach.core.shared.ModelRequest, Int) -> ModelReply = { _, call ->
            if (call == holdCall) {
                entered.countDown()
                check(release.await(30, java.util.concurrent.TimeUnit.SECONDS)) { "the test never released the model" }
            }
            reply
        }
    }

    private fun assertDailyLimit(block: () -> Any?) {
        assertThatThrownBy { block() }.isInstanceOfSatisfying(ChatException::class.java) { assertThat(it.error).isEqualTo(ChatError.COACH_DAILY_LIMIT) }
    }

    @Test
    fun `two turns at the same moment with one place left, one passes and the other is COACH_DAILY_LIMIT`() {
        val held = HeldModel()
        val f = fixture(dailyLimit = 1, script = held.script(answer("ok")))
        val first = java.util.concurrent.CompletableFuture.supplyAsync { f.chat.send(TEST_USER, "een", null) }
        try {
            assertThat(held.entered.await(10, java.util.concurrent.TimeUnit.SECONDS)).describedAs("the first turn is in the model").isTrue()

            assertDailyLimit { f.chat.send(TEST_USER, "twee", null) }

            assertThat(f.model.requests).describedAs("the second turn never reached the model").hasSize(1)
        } finally {
            held.release.countDown()
        }

        assertThat(first.get(10, java.util.concurrent.TimeUnit.SECONDS).reply.text).isEqualTo("ok")
        assertThat(f.messages.rows).describedAs("one turn stored").hasSize(2)
        assertDailyLimit { f.chat.send(TEST_USER, "drie", null) }
    }

    @Test
    fun `turns under way count together with the stored messages`() {
        val held = HeldModel(holdCall = 2)
        val f = fixture(dailyLimit = 2, script = held.script(answer("ok")))
        f.chat.send(TEST_USER, "stored", null)
        val second = java.util.concurrent.CompletableFuture.supplyAsync { f.chat.send(TEST_USER, "onderweg", null) }
        try {
            assertThat(held.entered.await(10, java.util.concurrent.TimeUnit.SECONDS)).describedAs("the second turn is in the model").isTrue()

            assertDailyLimit { f.chat.send(TEST_USER, "drie", null) }
        } finally {
            held.release.countDown()
        }

        assertThat(second.get(10, java.util.concurrent.TimeUnit.SECONDS).reply.text).isEqualTo("ok")
        assertThat(f.messages.rows).hasSize(4)
    }

    @Test
    fun `the place comes back after a model failure`() {
        val f = fixture(dailyLimit = 1) { _, call -> if (call == 1) throw ModelException.Unavailable("5xx") else answer("ok") }
        assertThatThrownBy { f.chat.send(TEST_USER, "een", null) }.isInstanceOfSatisfying(ChatException::class.java) { assertThat(it.error).isEqualTo(ChatError.COACH_FAILED) }

        assertThat(f.chat.send(TEST_USER, "twee", null).reply.text).isEqualTo("ok")
    }

    @Test
    fun `the place comes back after the model refused, and after an error nobody expected`() {
        val f = fixture(dailyLimit = 1) { _, call ->
            when (call) {
                1 -> ModelReply("nope", emptyList(), ModelStop.REFUSED)
                2 -> error("a bug in a tool")
                else -> answer("ok")
            }
        }
        assertThatThrownBy { f.chat.send(TEST_USER, "een", null) }.isInstanceOfSatisfying(ChatException::class.java) { assertThat(it.error).isEqualTo(ChatError.COACH_FAILED) }
        assertThatThrownBy { f.chat.send(TEST_USER, "twee", null) }.isInstanceOf(IllegalStateException::class.java)

        assertThat(f.chat.send(TEST_USER, "drie", null).reply.text).isEqualTo("ok")
    }

    @Test
    fun `a turn refused by an earlier check holds no place`() {
        val f = fixture(dailyLimit = 1) { _, _ -> answer("ok") }
        assertThatThrownBy { f.chat.send(TEST_USER, "  ", null) }.isInstanceOfSatisfying(ChatException::class.java) { assertThat(it.error).isEqualTo(ChatError.INVALID_MESSAGE) }

        assertThat(f.chat.send(TEST_USER, "een", null).reply.text).isEqualTo("ok")
    }

    @Test
    fun `the coach off is COACH_DISABLED and no model is called`() {
        val f = fixture(enabled = false) { _, _ -> error("no model call expected") }
        assertThatThrownBy { f.chat.send(TEST_USER, "hallo", null) }.isInstanceOfSatisfying(ChatException::class.java) { assertThat(it.error).isEqualTo(ChatError.COACH_DISABLED) }
        assertThat(f.model.requests).isEmpty()
    }

    @Test
    fun `no model for this user is COACH_UNAVAILABLE`() {
        val f = fixture(status = ModelStatus.NOT_CONFIGURED) { _, _ -> error("no model call expected") }
        assertThatThrownBy { f.chat.send(TEST_USER, "hallo", null) }.isInstanceOfSatisfying(ChatException::class.java) { assertThat(it.error).isEqualTo(ChatError.COACH_UNAVAILABLE) }
    }

    @Test
    fun `the daily limit is checked before anything is stored or sent, and a new day starts again`() {
        val f = fixture(dailyLimit = 2) { _, _ -> answer("ok") }
        f.chat.send(TEST_USER, "een", null)
        f.chat.send(TEST_USER, "twee", null)

        assertThatThrownBy { f.chat.send(TEST_USER, "drie", null) }.isInstanceOfSatisfying(ChatException::class.java) { assertThat(it.error).isEqualTo(ChatError.COACH_DAILY_LIMIT) }

        assertThat(f.messages.rows).hasSize(4)
        assertThat(f.model.requests).hasSize(2)
        f.world.clock.now = instantAt(day(1), "07:00")
        f.world.sig.current = signals(today = day(1))
        assertThat(f.chat.send(TEST_USER, "drie", null).reply.text).isEqualTo("ok")
    }

    @Test
    fun `an empty or too long text is INVALID_MESSAGE and a bad language INVALID_LANGUAGE`() {
        val f = fixture { _, _ -> answer("ok") }
        for (bad in listOf("", "   ", "x".repeat(2001))) {
            assertThatThrownBy { f.chat.send(TEST_USER, bad, null) }.isInstanceOfSatisfying(ChatException::class.java) { assertThat(it.error).isEqualTo(ChatError.INVALID_MESSAGE) }
        }
        assertThat(f.chat.send(TEST_USER, "x".repeat(2000), null).reply.text).isEqualTo("ok")
        assertThatThrownBy { f.chat.send(TEST_USER, "hi", "de") }.isInstanceOfSatisfying(PlannerException::class.java) { assertThat(it.error).isEqualTo(PlannerError.INVALID_LANGUAGE) }
    }

    @Test
    fun `the language of a successful turn is stored on the profile`() {
        val f = fixture { _, _ -> answer("ok") }
        f.chat.send(TEST_USER, "hi", "en")
        assertThat(f.world.profiles.rows.getValue(TEST_USER).language).isEqualTo("en")
        assertThat(f.model.requests.single().system).contains("Answer in English")
    }

    // ------------------------------------------------------------------------------------------------ R37: the coach opens

    private fun openFixture(dailyLimit: Int = 40, profile: CoachProfile = CoachProfile(), script: (dev.opencoach.core.shared.ModelRequest, Int) -> ModelReply = { _, _ -> answer("Hoi! Wat is je doel?") }) =
        fixture(dailyLimit = dailyLimit, profile = profile, script = script)

    @Test
    fun `open with the coach on, a model, no intake and no messages stores only the coach reply, the instruction goes to the model but is never stored`() {
        val f = openFixture()

        val reply = f.chat.open(TEST_USER, null)

        assertThat(reply).matches { it != null && it.role == ChatRole.COACH && it.kind == ChatKind.TEXT && it.text == "Hoi! Wat is je doel?" }
        assertThat(f.messages.rows.map { it.second.role to it.second.text }).containsExactly(ChatRole.COACH to "Hoi! Wat is je doel?")
        val request = f.model.requests.single()
        assertThat(request.purpose).isEqualTo(ModelPurpose.CHAT)
        assertThat(request.system).contains("Intake: not done yet.").contains("\"rules\"")
        assertThat(request.messages).containsExactly(ModelMessage.User(ChatPrompts.OPEN))
        assertThat(request.tools.map { it.name }).contains("get_week", "update_profile")
    }

    @Test
    fun `open without a model call returns null when there are messages, when the intake is done, and a second call is harmless`() {
        val f = openFixture(script = { _, _ -> answer("ok") })
        f.chat.open(TEST_USER, null)
        assertThat(f.chat.open(TEST_USER, null)).isNull()
        assertThat(f.model.requests).hasSize(1)
        assertThat(f.messages.rows).hasSize(1)

        val done = openFixture(profile = CoachProfile(intakeDone = true))
        assertThat(done.chat.open(TEST_USER, null)).isNull()
        assertThat(done.model.requests).isEmpty()
        assertThat(done.messages.rows).isEmpty()

        val talked = openFixture()
        talked.messages.appendTurn(TEST_USER, "hallo", CoachReplyDraft("hoi", ChatKind.TEXT, emptyList()), talked.world.clock.now)
        assertThat(talked.chat.open(TEST_USER, null)).isNull()
        assertThat(talked.model.requests).isEmpty()
    }

    @Test
    fun `open with the coach off is COACH_DISABLED and without a model is COACH_UNAVAILABLE, no model call`() {
        val off = fixture(enabled = false) { _, _ -> error("no model call expected") }
        assertThatThrownBy { off.chat.open(TEST_USER, null) }.isInstanceOfSatisfying(ChatException::class.java) { assertThat(it.error).isEqualTo(ChatError.COACH_DISABLED) }
        val none = fixture(status = ModelStatus.NOT_CONFIGURED) { _, _ -> error("no model call expected") }
        assertThatThrownBy { none.chat.open(TEST_USER, null) }.isInstanceOfSatisfying(ChatException::class.java) { assertThat(it.error).isEqualTo(ChatError.COACH_UNAVAILABLE) }
        assertThat(off.model.requests).isEmpty()
        assertThat(none.model.requests).isEmpty()
        assertThatThrownBy { openFixture().chat.open(TEST_USER, "de") }.isInstanceOfSatisfying(PlannerException::class.java) { assertThat(it.error).isEqualTo(PlannerError.INVALID_LANGUAGE) }
    }

    @Test
    fun `open drops the proposals, cards and links the model makes in this turn, and keeps the language`() {
        val f = openFixture { _, n ->
            if (n == 1) toolCalls(
                call("update_profile", """{"field":"goalText","value":"verzonnen doel"}""", "a"),
                call("propose_change", """{"workoutId":100,"change":{"rest":true},"why":"Rust."}""", "b"),
                call("log_food", """{"slot":"BREAKFAST","items":[{"name":"Brood","amount":2,"unit":"serving","kcal":200}]}""", "c"),
                call("show_link", """{"route":"food"}""", "d"),
            ) else answer("Hoi! Wat is je doel?")
        }
        accept(f.world, workout(monday, intensity = Intensity.NORMAL, start = "18:00"))

        val reply = f.chat.open(TEST_USER, "en")

        assertThat(reply?.text).isEqualTo("Hoi! Wat is je doel?")
        assertThat(reply?.proposalIds).isEmpty()
        assertThat(reply?.links).isEmpty()
        assertThat(f.actions.rows).describedAs("the opening stores no action (ADR 0025 section 4)").isEmpty()
        assertThat(f.world.plans.proposalsOfWorkout(TEST_USER, 100)).isEmpty()
        assertThat(f.world.profiles.rows.getValue(TEST_USER)).matches { it.goalText.isEmpty() && it.language == "en" }
    }

    @Test
    fun `open that fails (model error, tool limit, empty, refused) is COACH_FAILED and stores nothing, not even the language`() {
        val failing = listOf<(dev.opencoach.core.shared.ModelRequest, Int) -> ModelReply>(
            { _, _ -> throw ModelException.Unavailable("down") },
            { _, _ -> toolCalls(call("get_week", "{}")) },
            { _, _ -> answer("   ") },
            { _, _ -> ModelReply("nee", emptyList(), ModelStop.REFUSED) },
        )
        for (script in failing) {
            val f = openFixture(script = script)
            val before = f.world.profiles.rows.getValue(TEST_USER)
            assertThatThrownBy { f.chat.open(TEST_USER, "en") }.isInstanceOfSatisfying(ChatException::class.java) { assertThat(it.error).isEqualTo(ChatError.COACH_FAILED) }
            assertThat(f.messages.rows).isEmpty()
            assertThat(f.world.profiles.rows.getValue(TEST_USER)).isEqualTo(before)
        }
    }

    @Test
    fun `open is not checked against and not counted toward the daily limit`() {
        val f = openFixture(dailyLimit = 0) // a limit that allows no USER message at all: a send would be 429

        assertThat(f.chat.open(TEST_USER, null)).isNotNull
        assertThat(f.messages.countUserMessages(TEST_USER, f.world.clock.now.minusSeconds(3600), f.world.clock.now.plusSeconds(3600))).isZero()

        val one = openFixture(dailyLimit = 1)
        one.chat.open(TEST_USER, null)
        assertThat(one.chat.send(TEST_USER, "hallo", null)).isNotNull // the opening did not use the one message of the day
    }

    @Test
    fun `a message that lands while the coach is opening wins, the opening stores nothing and answers null`() {
        val f = openFixture()
        f.store.beforeOpening = {
            f.messages.appendTurn(TEST_USER, "ik was eerst", CoachReplyDraft("hoi", ChatKind.TEXT, emptyList()), f.world.clock.now)
        }

        assertThat(f.chat.open(TEST_USER, "en")).isNull()

        assertThat(f.messages.rows.map { it.second.text }).containsExactly("ik was eerst", "hoi")
        assertThat(f.world.profiles.rows.getValue(TEST_USER).language).isEqualTo("nl")
    }

    @Test
    fun `history pages newest last with hasMore`() {
        val f = fixture { _, _ -> answer("ok") }
        repeat(3) { f.chat.send(TEST_USER, "vraag $it", null) } // ids 1..6

        val newest = f.chat.history(TEST_USER, null, 4)
        assertThat(newest.messages.map { it.id }).containsExactly(3L, 4L, 5L, 6L)
        assertThat(newest.hasMore).isTrue()
        val older = f.chat.history(TEST_USER, 3, 30)
        assertThat(older.messages.map { it.id }).containsExactly(1L, 2L)
        assertThat(older.hasMore).isFalse()
    }

    @Test
    fun `history says hasMore from the page itself and a page that ends exactly at the oldest message has none`() {
        val f = fixture { _, _ -> answer("ok") }
        repeat(2) { f.chat.send(TEST_USER, "vraag $it", null) } // ids 1..4
        val queriesBefore = f.messages.pageQueries

        assertThat(f.chat.history(TEST_USER, null, 4).let { it.messages.map { m -> m.id } to it.hasMore }).isEqualTo(listOf(1L, 2L, 3L, 4L) to false)
        assertThat(f.chat.history(TEST_USER, null, 3).let { it.messages.map { m -> m.id } to it.hasMore }).isEqualTo(listOf(2L, 3L, 4L) to true)
        assertThat(f.chat.history(TEST_USER, 1, 5).let { it.messages.map { m -> m.id } to it.hasMore }).isEqualTo(emptyList<Long>() to false)
        assertThat(f.messages.pageQueries - queriesBefore).describedAs("one query per history call, no second one for hasMore").isEqualTo(3)
    }

    @Test
    fun `another user's messages and plan never reach this user's turn`() {
        val f = fixture { _, _ -> answer("ok") }
        val other = UserId(TEST_USER.value + 1)
        f.messages.appendTurn(other, "geheim van de ander", CoachReplyDraft("antwoord aan de ander", ChatKind.TEXT, emptyList()), f.world.clock.now)

        f.chat.send(TEST_USER, "hallo", null)

        assertThat(f.model.requests.single().messages).containsExactly(ModelMessage.User("hallo"))
        assertThat(f.chat.history(TEST_USER, null, 30).messages.map { it.text }).doesNotContain("geheim van de ander")
    }

    @Test
    fun `models of other users are not used, a user without a model is unavailable`() {
        val f = fixture { _, _ -> answer("ok") }
        val other = UserId(TEST_USER.value + 1)
        f.world.profiles.rows[other] = CoachProfile(enabled = true)
        val chat = CoachChatService(
            f.world.plans, f.world.profiles, f.messages, FakeChatTurnStore(f.world.plans, f.world.profiles, f.messages, f.actions), f.actions, f.world.contexts, f.world.sig, f.reads,
            FakeLanguageModels(FakeLanguageModel(ModelStatus.NOT_CONFIGURED) { _, _ -> error("never") }, mapOf(TEST_USER to f.model)),
            f.world.clock, ZONE,
        )

        assertThat(chat.send(TEST_USER, "hallo", null).reply.text).isEqualTo("ok")
        assertThatThrownBy { chat.send(other, "hallo", null) }.isInstanceOfSatisfying(ChatException::class.java) { assertThat(it.error).isEqualTo(ChatError.COACH_UNAVAILABLE) }
    }
}

/** In-memory [ChatTurnStore] over the fakes: writes in the order of the real one, like one transaction would. */
class FakeChatTurnStore(
    private val plans: FakeWeekPlans,
    private val profiles: FakeProfiles,
    private val messages: FakeCoachMessages,
    private val actions: FakeCoachActions,
) : dev.opencoach.core.chat.port.ChatTurnStore {
    override fun write(
        userId: UserId, userText: String, replyText: String, kind: ChatKind, proposals: List<Proposal>,
        actions: List<dev.opencoach.core.coach.ActionPayload>, links: List<String>, language: String?, now: Instant,
    ): CoachMessage {
        val ids = proposals.mapNotNull { plans.insertProposal(userId, it) }
        if (language != null) profiles.saveLanguage(userId, language, now)
        val reply = messages.appendTurn(userId, userText, CoachReplyDraft(replyText, kind, ids, links), now)
        actions.forEach { this.actions.insert(userId, reply.id, it, now) }
        return reply
    }

    /** Runs before the "no messages yet" check of an opening (a test lets another tab write here). */
    var beforeOpening: () -> Unit = {}

    override fun writeOpening(userId: UserId, replyText: String, language: String?, now: Instant, onlyIfEmpty: Boolean, checkinSince: Instant?): CoachMessage? {
        beforeOpening()
        if (onlyIfEmpty && messages.recent(userId, 1).isNotEmpty()) return null
        if (checkinSince != null && messages.recent(userId, 1).lastOrNull()?.let { it.opening == CoachMessage.CHECKIN_OPENING && it.createdAt >= checkinSince } == true) return null
        if (language != null) profiles.saveLanguage(userId, language, now)
        return messages.appendCoach(userId, replyText, now, if (checkinSince != null) CoachMessage.CHECKIN_OPENING else null)
    }
}
