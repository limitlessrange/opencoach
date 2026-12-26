package dev.opencoach.core.chat

import dev.opencoach.core.OTHER_USER
import dev.opencoach.core.TEST_USER
import dev.opencoach.core.body.BodyAnswer
import dev.opencoach.core.body.BodyKind
import dev.opencoach.core.model.BodyPart
import dev.opencoach.core.body.BodySeverity
import dev.opencoach.core.body.ClosedSpot
import dev.opencoach.core.body.FollowUp
import dev.opencoach.core.body.LastRating
import dev.opencoach.core.coach.BodySpotPayload
import dev.opencoach.core.coach.CheckinPayload
import dev.opencoach.core.coach.CheckinSpotAnswer
import dev.opencoach.core.coach.FakeLanguageModel
import dev.opencoach.core.shared.ModelMessage
import dev.opencoach.core.shared.ModelReply
import dev.opencoach.core.shared.ModelRequest
import dev.opencoach.core.shared.ModelStop
import dev.opencoach.core.shared.ToolCall
import dev.opencoach.core.chat.port.ChatRole
import dev.opencoach.core.chat.port.CoachReplyDraft
import dev.opencoach.core.profile.CoachProfile
import dev.opencoach.core.planner.FakeCoachActions
import dev.opencoach.core.planner.FakeReads
import dev.opencoach.core.planner.PlannerWorld
import dev.opencoach.core.planner.ZONE
import dev.opencoach.core.planner.day
import dev.opencoach.core.planner.instantAt
import dev.opencoach.core.planner.signals
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import java.time.LocalTime
import java.time.ZoneId

/** ADR 0025 A10: the check-in opening, `fill_checkin` and `log_spot` through the chat turn. */
class CheckinThroughCoachTest {
    private val monday = day(0)
    private val back = BodyPart.LOWER_BACK
    private val knee = BodyPart.KNEE_LEFT

    private class Fixture(val world: PlannerWorld, val model: FakeLanguageModel, val messages: FakeCoachMessages, val chat: CoachChatService, val actions: FakeCoachActions, val reads: FakeReads) {
        fun results(): List<ModelMessage.ToolResult> = model.requests[1].messages.filterIsInstance<ModelMessage.ToolResult>()
    }

    private fun followUp(part: BodyPart) = FollowUp(part, LastRating(day(-1), BodyKind.STIFF, BodySeverity.MILD), emptyList(), day(-2))

    private fun fixture(
        questions: CheckinQuestions,
        dailyLimit: Int = 40,
        enabled: Boolean = true,
        zone: ZoneId = ZONE,
        script: (ModelRequest, Int) -> ModelReply = { _, _ -> ModelReply("Even checken: hoe voel je je?", emptyList(), ModelStop.END) },
    ): Fixture {
        val model = FakeLanguageModel { request, n -> script(request, n) }
        val world = PlannerWorld(model = model)
        world.clock.now = instantAt(monday, "08:00")
        world.sig.current = signals(today = monday)
        if (enabled) world.enable() else world.profiles.rows[TEST_USER] = CoachProfile()
        val messages = FakeCoachMessages()
        val actions = FakeCoachActions()
        val reads = FakeReads().also { it.questions = questions }
        val store = FakeChatTurnStore(world.plans, world.profiles, messages, actions)
        val chat = CoachChatService(world.plans, world.profiles, messages, store, actions, world.contexts, world.sig, reads, world.models, world.clock, zone, dailyLimit)
        return Fixture(world, model, messages, chat, actions, reads)
    }

    private fun toolsThenOk(vararg calls: ToolCall): (ModelRequest, Int) -> ModelReply = { _, n ->
        if (n == 1) ModelReply(null, calls.toList(), ModelStop.TOOL_CALLS) else ModelReply("Ik heb het klaargezet.", emptyList(), ModelStop.END)
    }

    private fun call(name: String, args: String, id: String = "c-$name") = ToolCall(id, name, args)

    private val everything = CheckinQuestions(true, listOf(followUp(back)), listOf(ClosedSpot(knee, day(-5))))

    // ------------------------------------------------------------------------------------------------ the opening (A10.1)

    @Test
    fun `the check-in opening with open questions stores ONE coach message, in a conversation that already has messages`() {
        val f = fixture(everything)
        f.messages.appendTurn(TEST_USER, "hallo", CoachReplyDraft("hoi", dev.opencoach.core.chat.port.ChatKind.TEXT, emptyList()), f.world.clock.now)

        val reply = f.chat.openCheckin(TEST_USER, null)

        assertThat(reply).matches { it != null && it.role == ChatRole.COACH && it.text == "Even checken: hoe voel je je?" }
        assertThat(f.messages.rows.map { it.second.text }).containsExactly("hallo", "hoi", "Even checken: hoe voel je je?")
        assertThat(f.actions.rows).describedAs("the opening only asks, it prepares no card").isEmpty()
    }

    @Test
    fun `the instruction names the open questions in the person's words and is never stored as a user message`() {
        val f = fixture(everything)

        f.chat.openCheckin(TEST_USER, null)

        val prompt = (f.model.requests.single().messages.single() as ModelMessage.User).text
        assertThat(prompt).startsWith(ChatPrompts.CHECKIN_OPEN)
            .contains("How energetic").contains("onderrug").contains("linkerknie").contains("still fine, or is it back")
        assertThat(f.messages.rows.map { it.second.role }).containsExactly(ChatRole.COACH)
    }

    @Test
    fun `a morning check-in asks about this morning and does not look back`() {
        val f = fixture(everything)

        f.chat.openCheckin(TEST_USER, null)

        val request = f.model.requests.single()
        val prompt = (request.messages.single() as ModelMessage.User).text
        assertThat(prompt).contains("It is morning now").contains("feel this morning").doesNotContain("look back")
        assertThat(request.system).contains("Their local time is 08:00 (morning)")
    }

    @Test
    fun `an evening check-in instruction looks back on the day first and never asks about this morning`() {
        val f = fixture(everything)
        f.world.clock.now = instantAt(monday, "18:44")

        f.chat.openCheckin(TEST_USER, null)

        val request = f.model.requests.single()
        val prompt = (request.messages.single() as ModelMessage.User).text
        assertThat(prompt).contains("It is evening now").contains("look back on today").contains("how the day went")
            .contains("feel now, at the end of the day").doesNotContain("this morning")
        assertThat(request.system).contains("Their local time is 18:44 (evening)").contains("say good morning only in the morning")
    }

    @Test
    fun `an afternoon check-in asks about so far today and an after-midnight one does not look back on the new empty day`() {
        val afternoon = fixture(everything).also { it.world.clock.now = instantAt(monday, "14:10") }
        afternoon.chat.openCheckin(TEST_USER, null)
        assertThat((afternoon.model.requests.single().messages.single() as ModelMessage.User).text)
            .contains("It is afternoon now").contains("feel so far today").doesNotContain("look back")

        val night = fixture(everything).also { it.world.clock.now = instantAt(monday, "00:30") }
        night.chat.openCheckin(TEST_USER, null)
        assertThat((night.model.requests.single().messages.single() as ModelMessage.User).text)
            .contains("It is night now").contains("feel right now").doesNotContain("look back")
    }

    @Test
    fun `the part of the day is read in the configured zone, not in UTC`() {
        // 17:30 UTC is 18:30 in Amsterdam in winter: evening there, afternoon in UTC.
        val f = fixture(everything, zone = ZoneId.of("Europe/Amsterdam"))
        f.world.clock.now = instantAt(monday, "17:30")

        f.chat.openCheckin(TEST_USER, null)

        assertThat(f.model.requests.single().system).contains("Their local time is 18:30 (evening)")
    }

    @Test
    fun `an ordinary chat turn carries the local time too`() {
        val f = fixture(everything)
        f.world.clock.now = instantAt(monday, "19:05")

        f.chat.send(TEST_USER, "Hoe was mijn dag?", null)

        assertThat(f.model.requests.first().system).contains("Their local time is 19:05 (evening)")
            .contains("Questions about tomorrow are answered as usual")
    }

    @Test
    fun `the part of the day has fixed edges`() {
        fun at(t: String) = PartOfDay.of(LocalTime.parse(t))
        assertThat(listOf("04:59", "05:00", "11:59", "12:00", "17:59", "18:00", "23:59", "00:00").map(::at)).containsExactly(
            PartOfDay.NIGHT, PartOfDay.MORNING, PartOfDay.MORNING, PartOfDay.AFTERNOON,
            PartOfDay.AFTERNOON, PartOfDay.EVENING, PartOfDay.EVENING, PartOfDay.NIGHT,
        )
    }

    @Test
    fun `the check-in opening returns null without a model call when nothing is open, also when a spot was closed recently`() {
        val f = fixture(CheckinQuestions(false, emptyList(), listOf(ClosedSpot(knee, day(-5)))) )

        assertThat(f.chat.openCheckin(TEST_USER, null)).isNull()

        assertThat(f.model.requests).isEmpty()
        assertThat(f.messages.rows).isEmpty()
    }

    @Test
    fun `the check-in opening is no user message, so the daily limit is neither checked nor counted`() {
        val f = fixture(everything, dailyLimit = 1)

        f.chat.openCheckin(TEST_USER, null)
        val turn = f.chat.send(TEST_USER, "hoi", null) // the limit of 1 is still free
        f.chat.openCheckin(TEST_USER, null) // the person wrote since: asked again, although the limit of 1 is used

        assertThat(turn.reply.role).isEqualTo(ChatRole.COACH)
        assertThat(f.messages.rows.count { it.second.role == ChatRole.USER }).isEqualTo(1)
        assertThat(f.messages.rows.count { it.second.opening != null }).isEqualTo(2)
    }

    @Test
    fun `no second check-in opening while the last message is today's check-in opening and nobody wrote since`() {
        val f = fixture(everything)

        assertThat(f.chat.openCheckin(TEST_USER, null)).isNotNull()
        assertThat(f.chat.openCheckin(TEST_USER, null)).isNull()

        assertThat(f.model.requests).describedAs("no model call for the repeat").hasSize(1)
        assertThat(f.messages.rows).hasSize(1)
    }

    @Test
    fun `a check-in opening of yesterday does not block today's`() {
        val f = fixture(everything)
        f.chat.openCheckin(TEST_USER, null)
        f.world.clock.now = f.world.clock.now.plusSeconds(24 * 3600L)

        assertThat(f.chat.openCheckin(TEST_USER, null)).isNotNull()
        assertThat(f.messages.rows).hasSize(2)
    }

    @Test
    fun `a concurrent second check-in opening is refused by the store under the lock`() {
        val f = fixture(everything)
        val store = FakeChatTurnStore(f.world.plans, f.world.profiles, f.messages, f.actions)
        val since = f.world.clock.now.minusSeconds(3600)

        assertThat(store.writeOpening(TEST_USER, "a", null, f.world.clock.now, onlyIfEmpty = false, checkinSince = since)).isNotNull()
        assertThat(store.writeOpening(TEST_USER, "b", null, f.world.clock.now, onlyIfEmpty = false, checkinSince = since)).isNull()
    }

    @Test
    fun `the check-in opening with the coach off is COACH_DISABLED and stores nothing`() {
        val f = fixture(everything, enabled = false) { _, _ -> error("no model call expected") }

        assertThatThrownBy { f.chat.openCheckin(TEST_USER, null) }
            .isInstanceOfSatisfying(ChatException::class.java) { assertThat(it.error).isEqualTo(ChatError.COACH_DISABLED) }
        assertThat(f.messages.rows).isEmpty()
    }

    @Test
    fun `a failing model in the check-in opening stores nothing`() {
        val f = fixture(everything) { _, _ -> throw dev.opencoach.core.shared.ModelException.Unavailable("down") }

        assertThatThrownBy { f.chat.openCheckin(TEST_USER, null) }.isInstanceOf(ChatException::class.java)
        assertThat(f.messages.rows).isEmpty()
    }

    @Test
    fun `the tools that prepare cards are refused in the check-in opening, nothing is prepared`() {
        val f = fixture(everything) { _, n ->
            if (n == 1) ModelReply(null, listOf(call("fill_checkin", """{"energy":2}"""), call("log_spot", """{"part":"abs","kind":"STIFF","severity":"MILD"}""")), ModelStop.TOOL_CALLS)
            else ModelReply("Hoe voel je je?", emptyList(), ModelStop.END)
        }

        f.chat.openCheckin(TEST_USER, null)

        assertThat(f.model.requests[1].messages.filterIsInstance<ModelMessage.ToolResult>().map { it.isError }).containsExactly(true, true)
        assertThat(f.actions.rows).isEmpty()
    }

    // ------------------------------------------------------------------------------------------------ fill_checkin (A10.2)

    @Test
    fun `fill_checkin prepares ONE CHECKIN card from energy and a follow-up answer, several calls merge`() {
        val f = fixture(
            everything,
            script = toolsThenOk(
                call("fill_checkin", """{"energy":2}""", "a"),
                call("fill_checkin", """{"spots":[{"part":"lower-back","answer":"better"}]}""", "b"),
            ),
        )

        f.chat.send(TEST_USER, "moe, rug gaat beter", null)

        assertThat(f.results().map { it.isError }).containsExactly(false, false)
        assertThat(f.actions.of(TEST_USER).map { it.payload }).containsExactly(CheckinPayload(2, listOf(CheckinSpotAnswer(back, BodyAnswer.BETTER))))
    }

    @Test
    fun `fill_checkin refuses values that are not open today, and prepares nothing`() {
        val f = fixture(
            CheckinQuestions(false, listOf(followUp(back)), emptyList()), // the energy is answered already
            script = toolsThenOk(
                call("fill_checkin", """{"energy":3}""", "energy-answered"),
                call("fill_checkin", """{"spots":[{"part":"knee-left","answer":"BETTER"}]}""", "spot-not-open"),
                call("fill_checkin", """{"spots":[{"part":"lower-back","answer":"FINE"}]}""", "bad-answer"),
                call("fill_checkin", """{"spots":[{"part":"neck","answer":"BETTER"}]}""", "unknown-part"),
                call("fill_checkin", """{"energy":9}""", "out-of-range"),
                call("fill_checkin", """{}""", "nothing"),
            ),
        )

        f.chat.send(TEST_USER, "ik voel me goed", null)

        val byId = f.results().associate { it.callId to it }
        assertThat(byId.values.map { it.isError }).containsOnly(true)
        assertThat(byId.getValue("energy-answered").json).contains("ENERGY_NOT_OPEN")
        assertThat(byId.getValue("spot-not-open").json).contains("SPOT_NOT_OPEN")
        assertThat(byId.getValue("bad-answer").json).contains("INVALID_ANSWER")
        assertThat(byId.getValue("unknown-part").json).contains("UNKNOWN_PART")
        assertThat(byId.getValue("out-of-range").json).contains("INVALID_ENERGY")
        assertThat(byId.getValue("nothing").json).contains("NOTHING_TO_FILL")
        assertThat(f.actions.rows).isEmpty()
    }

    @Test
    fun `a call with one bad spot prepares none of its lines`() {
        val f = fixture(
            everything,
            script = toolsThenOk(call("fill_checkin", """{"energy":4,"spots":[{"part":"lower-back","answer":"SAME"},{"part":"knee-left","answer":"SAME"}]}""")),
        )

        f.chat.send(TEST_USER, "fris, rug hetzelfde", null)

        assertThat(f.results().single().isError).isTrue()
        assertThat(f.actions.rows).isEmpty()
    }

    // ------------------------------------------------------------------------------------------------ log_spot (A10.5)

    @Test
    fun `log_spot prepares a BODY_SPOT card for an exact place, side given or in the id`() {
        val f = fixture(
            everything,
            script = toolsThenOk(
                call("log_spot", """{"part":"knee","side":"left","kind":"pain","severity":"moderate"}""", "a"),
                call("log_spot", """{"part":"lower-back","kind":"STIFF","severity":"MILD"}""", "b"),
                call("log_spot", """{"part":"shin-right","kind":"SORE","severity":"BAD"}""", "c"),
            ),
        )

        f.chat.send(TEST_USER, "mijn linkerknie doet pijn", null)

        assertThat(f.results().map { it.isError }).containsExactly(false, false, false)
        assertThat(f.actions.of(TEST_USER).map { it.payload }).containsExactly(
            BodySpotPayload(BodyPart.KNEE_LEFT, BodyKind.PAIN, BodySeverity.MODERATE),
            BodySpotPayload(BodyPart.LOWER_BACK, BodyKind.STIFF, BodySeverity.MILD),
            BodySpotPayload(BodyPart.SHIN_RIGHT, BodyKind.SORE, BodySeverity.BAD),
        )
    }

    @Test
    fun `log_spot never guesses the place, a part without its side or an unknown part or value is an error`() {
        val f = fixture(
            everything,
            script = toolsThenOk(
                call("log_spot", """{"part":"knee","kind":"PAIN","severity":"MILD"}""", "no-side"),
                call("log_spot", """{"part":"abs","side":"left","kind":"PAIN","severity":"MILD"}""", "side-on-sideless"),
                call("log_spot", """{"part":"elleboog","kind":"PAIN","severity":"MILD"}""", "unknown"),
                call("log_spot", """{"part":"knee","side":"front","kind":"PAIN","severity":"MILD"}""", "bad-side"),
                call("log_spot", """{"part":"knee","side":"left","kind":"ACHE","severity":"MILD"}""", "bad-kind"),
                call("log_spot", """{"part":"knee","side":"left","kind":"PAIN","severity":"AWFUL"}""", "bad-severity"),
            ),
        )

        f.chat.send(TEST_USER, "mijn knie doet pijn", null)

        val byId = f.results().associate { it.callId to it }
        assertThat(byId.values.map { it.isError }).containsOnly(true)
        assertThat(byId.getValue("no-side").json).contains("SIDE_NEEDED")
        assertThat(byId.getValue("side-on-sideless").json).contains("SIDE_NOT_APPLICABLE")
        assertThat(byId.getValue("unknown").json).contains("UNKNOWN_PART")
        assertThat(byId.getValue("bad-side").json).contains("INVALID_SIDE")
        assertThat(byId.getValue("bad-kind").json).contains("INVALID_KIND")
        assertThat(byId.getValue("bad-severity").json).contains("INVALID_SEVERITY")
        assertThat(f.actions.rows).isEmpty()
    }

    @Test
    fun `log_spot with a full id whose side conflicts with side is SIDE_CONFLICT, not SIDE_NOT_APPLICABLE`() {
        val f = fixture(everything, script = toolsThenOk(call("log_spot", """{"part":"knee-left","side":"right","kind":"PAIN","severity":"MILD"}""")))

        f.chat.send(TEST_USER, "mijn knie doet pijn", null)

        assertThat(f.results().single().json).contains("SIDE_CONFLICT").doesNotContain("SIDE_NOT_APPLICABLE")
        assertThat(f.actions.rows).isEmpty()
    }

    @Test
    fun `the cards of a turn are at most five, the check-in and the spots count`() {
        val spots = listOf("neck-front", "neck-back", "abs", "lower-back", "knee-left").mapIndexed { i, id ->
            call("log_spot", """{"part":"$id","kind":"STIFF","severity":"MILD"}""", "s$i")
        }
        val f = fixture(everything, script = toolsThenOk(*spots.toTypedArray(), call("fill_checkin", """{"energy":3}""", "late")))

        f.chat.send(TEST_USER, "overal stijf", null)

        assertThat(f.results().map { it.isError }).containsExactly(false, false, false, false, false, true)
        assertThat(f.results().last().json).contains("TOO_MANY_ACTIONS")
        assertThat(f.actions.rows).hasSize(5)
    }

    @Test
    fun `a card of another user is not visible to this user`() {
        val f = fixture(everything, script = toolsThenOk(call("fill_checkin", """{"energy":2}""")))
        val turn = f.chat.send(TEST_USER, "moe", null)

        assertThat(f.actions.forMessages(OTHER_USER, listOf(turn.reply.id))).isEmpty()
        assertThat(f.actions.forMessages(TEST_USER, listOf(turn.reply.id))).hasSize(1)
    }
}
