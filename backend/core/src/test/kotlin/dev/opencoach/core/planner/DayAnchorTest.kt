package dev.opencoach.core.planner

import dev.opencoach.core.TEST_USER
import dev.opencoach.core.chat.ChatPrompts
import dev.opencoach.core.chat.CoachChatService
import dev.opencoach.core.chat.DailyNotePrompts
import dev.opencoach.core.chat.FakeChatTurnStore
import dev.opencoach.core.chat.FakeCoachMessages
import dev.opencoach.core.chat.PartOfDay
import dev.opencoach.core.chat.TodayChangePrompts
import dev.opencoach.core.coach.FakeLanguageModel
import dev.opencoach.core.coach.FoodLogPayload
import dev.opencoach.core.food.FoodDuplicates
import dev.opencoach.core.profile.CoachProfile
import dev.opencoach.core.shared.ModelMessage
import dev.opencoach.core.shared.ModelReply
import dev.opencoach.core.shared.ModelRequest
import dev.opencoach.core.shared.ModelStop
import dev.opencoach.core.shared.ToolCall
import dev.opencoach.core.plan.DayWords
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.time.LocalDate
import java.time.LocalTime

/** ADR 0025 A21: the day is named in words, and the coach does not log twice what is already in the food log or the journal. */
class DayAnchorTest {
    private val monday = day(0) // 2026-11-30
    private val yesterday = day(-1)

    private class Fixture(val world: PlannerWorld, val model: FakeLanguageModel, val chat: CoachChatService, val actions: FakeCoachActions, val reads: FakeReads) {
        fun results(): List<ModelMessage.ToolResult> = model.requests[1].messages.filterIsInstance<ModelMessage.ToolResult>()
    }

    private fun call(name: String, args: String, id: String = "c-$name") = ToolCall(id, name, args)

    private fun fixture(vararg calls: ToolCall): Fixture {
        val model = FakeLanguageModel { _: ModelRequest, n ->
            if (n == 1) ModelReply(null, calls.toList(), ModelStop.TOOL_CALLS) else ModelReply("Dat staat er al.", emptyList(), ModelStop.END)
        }
        val world = PlannerWorld(model = model)
        world.clock.now = instantAt(monday, "08:00")
        world.sig.current = signals(today = monday)
        world.enable(CoachProfile())
        val messages = FakeCoachMessages()
        val actions = FakeCoachActions()
        val reads = FakeReads()
        val store = FakeChatTurnStore(world.plans, world.profiles, messages, actions)
        val chat = CoachChatService(world.plans, world.profiles, messages, store, actions, world.contexts, world.sig, reads, world.models, world.clock, ZONE)
        return Fixture(world, model, chat, actions, reads)
    }

    private fun context(today: LocalDate) =
        CoachContext("UTC", signals(today = today), guard(today = today), emptyList(), emptyList(), WeightFacts(null, null, null, null), emptyList())

    // ------------------------------------------------------------------------------------------------ A21.1 the day in words

    @Test
    fun `the chat prompt names today, yesterday and tomorrow with weekday and date`() {
        val prompt = ChatPrompts.system(CoachProfile(), context(day(2)), LocalTime.of(10, 0)) // Wednesday 2 December

        assertThat(prompt).contains("Today is Wednesday 2 December 2026 (2026-12-02); yesterday was Tuesday (2026-12-01); tomorrow is Thursday (2026-12-03).")
        assertThat(prompt).contains(ChatPrompts.DAY_RULE)
    }

    @Test
    fun `the day sentence is right across a month boundary`() {
        assertThat(ChatPrompts.system(CoachProfile(), context(day(0)), LocalTime.of(10, 0)))
            .contains("Today is Monday 30 November 2026 (2026-11-30); yesterday was Sunday (2026-11-29); tomorrow is Tuesday (2026-12-01).")
        assertThat(DayWords.sentence(LocalDate.parse("2026-12-01")))
            .isEqualTo("Today is Tuesday 1 December 2026 (2026-12-01); yesterday was Monday (2026-11-30); tomorrow is Wednesday (2026-12-02).")
    }

    @Test
    fun `the rules of the chat prompt come first and are the same text at another time, day and note, so the provider's cache can serve them`() {
        val morning = ChatPrompts.system(CoachProfile(), context(day(0)), LocalTime.of(8, 5), consults = true)
        val evening = ChatPrompts.system(CoachProfile(), context(day(3)), LocalTime.of(21, 40), consults = true, note = LocalTime.of(18, 0) to "Rustig aan vandaag.")

        val shared = morning.commonPrefixWith(evening)

        assertThat(shared).endsWith("Their local time is ")
        assertThat(shared).contains(ChatPrompts.CLAIM_RULE).contains(PlannerPrompts.MEDICAL_RULE).contains(TodayChangePrompts.RULE).contains("call update_profile with field intakeDone")
        assertThat(evening.removePrefix(shared))
            .startsWith("21:40 (").contains(DayWords.sentence(day(3))).contains(ChatPrompts.DAY_RULE).contains("Rustig aan vandaag.").contains("The context follows as JSON.")
    }

    @Test
    fun `the daily note and the planner prompts carry the day sentence too`() {
        val ctx = context(day(2))
        val sentence = DayWords.sentence(day(2))

        assertThat(DailyNotePrompts.system(CoachProfile(), ctx, PartOfDay.MORNING, "10:00")).contains(sentence)
        assertThat(PlannerPrompts.draftUser(ctx)).contains(sentence)
    }

    @Test
    fun `the context marks relative on the right calendar days and sessions, and leaves other days without it`() {
        val wednesday = day(2)
        val ctx = CoachContext(
            "UTC", signals(today = wednesday), guard(today = wednesday), emptyList(), emptyList(), WeightFacts(null, null, null, null), emptyList(),
            sessions = listOf(workout(day(3), id = 1), workout(day(5), id = 2)),
        )
        val json = ctx.toJson()

        for ((date, weekday, relative) in listOf(Triple(day(1), "TUESDAY", "yesterday"), Triple(day(2), "WEDNESDAY", "today"), Triple(day(3), "THURSDAY", "tomorrow"))) {
            assertThat(json).contains("{\"date\":\"$date\",\"weekday\":\"$weekday\",\"relative\":\"$relative\",\"allDayBusy\"")
        }
        assertThat(json).contains("{\"date\":\"${day(4)}\",\"weekday\":\"FRIDAY\",\"allDayBusy\"")
        assertThat(json).contains("\"date\":\"${day(3)}\",\"weekday\":\"THURSDAY\",\"start\"").contains("\"relative\":\"tomorrow\"")
        assertThat(json).contains("\"date\":\"${day(5)}\",\"weekday\":\"SATURDAY\",\"start\"")
    }

    @Test
    fun `the day tools answer with date, weekday and relative`() {
        val f = fixture(call("get_day", """{"date":"2026-12-01"}""", "a"), call("get_free_slots", """{"date":"2026-11-29"}""", "b"), call("get_food_day", """{"date":"2026-11-29"}""", "c"))

        f.chat.send(TEST_USER, "wat staat er morgen", null)

        val (a, b, c) = f.results().map { it.json }
        assertThat(a).contains("\"date\":\"2026-12-01\",\"weekday\":\"TUESDAY\",\"relative\":\"tomorrow\"")
        assertThat(b).contains("\"date\":\"2026-11-29\",\"weekday\":\"SUNDAY\",\"relative\":\"yesterday\"")
        assertThat(c).contains("\"date\":\"2026-11-29\",\"weekday\":\"SUNDAY\",\"relative\":\"yesterday\"")
    }

    @Test
    fun `get_journal days carry weekday and relative`() {
        val f = fixture(call("get_journal", """{"from":"2026-11-29","to":"2026-11-30"}"""))
        f.reads.journalRows[yesterday] = listOf(mapOf("item" to "ALCOHOL"))

        f.chat.send(TEST_USER, "dagboek", null)

        assertThat(f.results().single().json).contains("\"date\":\"2026-11-29\",\"weekday\":\"SUNDAY\",\"relative\":\"yesterday\"")
    }

    // ------------------------------------------------------------------------------------------------ A21.2 no double food

    private val bud = """{"name":"Bud bier","amount":1500,"unit":"ml","kcal":615,"proteinG":6,"carbsG":54,"fatG":0}"""
    private val chicken = """{"name":"Kipfilet","amount":150,"unit":"g","kcal":165,"proteinG":31,"carbsG":0,"fatG":4}"""
    private val loggedBeer = mapOf("id" to 7, "slot" to "SNACK", "name" to "3 Halve Liter Bud", "amount" to 1.0, "unit" to "serving", "kcal" to 615.0)

    @Test
    fun `log_food for beer already logged yesterday makes no card and answers ALREADY_LOGGED with the entry`() {
        val f = fixture(call("log_food", """{"date":"2026-11-29","slot":"SNACK","items":[$bud]}"""))
        f.reads.foodRows[yesterday] = listOf(loggedBeer)

        val turn = f.chat.send(TEST_USER, "ik had gisteren 3 bier", null)

        val result = f.results().single()
        assertThat(result.isError).isTrue()
        assertThat(result.json).contains("ALREADY_LOGGED").contains("3 Halve Liter Bud").contains("SNACK").contains("615")
        assertThat(f.actions.rows).isEmpty()
        assertThat(turn.extras.actions).isEmpty()
    }

    @Test
    fun `a mixed log_food call prepares only the new item and lists the logged one as alreadyLogged`() {
        val f = fixture(call("log_food", """{"date":"2026-11-29","slot":"SNACK","items":[$bud,$chicken]}"""))
        f.reads.foodRows[yesterday] = listOf(loggedBeer)

        f.chat.send(TEST_USER, "bier en kip", null)

        val result = f.results().single()
        assertThat(result.isError).isFalse()
        assertThat(result.json).contains("\"alreadyLogged\":[").contains("3 Halve Liter Bud")
        val payload = f.actions.of(TEST_USER).single().payload as FoodLogPayload
        assertThat(payload.items.map { it.name }).containsExactly("Kipfilet")
    }

    @Test
    fun `again true skips the check and prepares the beer`() {
        val f = fixture(call("log_food", """{"date":"2026-11-29","slot":"SNACK","again":true,"items":[$bud]}"""))
        f.reads.foodRows[yesterday] = listOf(loggedBeer)

        f.chat.send(TEST_USER, "ja, nog een rondje", null)

        assertThat(f.results().single().isError).isFalse()
        assertThat((f.actions.of(TEST_USER).single().payload as FoodLogPayload).items.map { it.name }).containsExactly("Bud bier")
    }

    @Test
    fun `brood at breakfast does not block kipfilet because they share no word`() {
        val f = fixture(call("log_food", """{"slot":"LUNCH","items":[$chicken]}"""))
        f.reads.foodRows[monday] = listOf(mapOf("id" to 1, "slot" to "BREAKFAST", "name" to "Brood met kaas", "kcal" to 320.0))

        f.chat.send(TEST_USER, "kip", null)

        assertThat(f.results().single().json).doesNotContain("alreadyLogged")
        assertThat((f.actions.of(TEST_USER).single().payload as FoodLogPayload).items.map { it.name }).containsExactly("Kipfilet")
    }

    @Test
    fun `numbers, units and stopwords never make a match, the same name does and accents are ignored`() {
        assertThat(FoodDuplicates.matches("3 Halve Liter Bier", "2 halve liter wijn")).isFalse()
        assertThat(FoodDuplicates.matches("500 g kip", "500 g rijst")).isFalse()
        assertThat(FoodDuplicates.matches("  Crème Brûlée ", "creme brulee")).isTrue()
        assertThat(FoodDuplicates.matches("Bud bier", "3 Halve Liter Bud")).isTrue()
    }

    // ------------------------------------------------------------------------------------------------ A21.3 no double journal

    @Test
    fun `log_journal for an item already in the journal makes no card and answers ALREADY_IN_JOURNAL`() {
        val f = fixture(call("log_journal", """{"day":"yesterday","item":"ALCOHOL"}"""))
        f.reads.journalRows[yesterday] = listOf(mapOf("item" to "ALCOHOL", "time" to null, "parts" to emptyList<String>()))

        val turn = f.chat.send(TEST_USER, "gisteren alcohol gedronken", null)

        val result = f.results().single()
        assertThat(result.isError).isTrue()
        assertThat(result.json).contains("ALREADY_IN_JOURNAL")
        assertThat(f.actions.rows).isEmpty()
        assertThat(turn.extras.actions).isEmpty()
    }

    @Test
    fun `log_journal for the same item with another time or other parts is a real change and makes a card`() {
        for (args in listOf("""{"day":"yesterday","item":"PHYSIO","time":"10:00","parts":["lower-back"]}""", """{"day":"yesterday","item":"PHYSIO","time":"09:00","parts":["knee-left"]}""")) {
            val f = fixture(call("log_journal", args))
            f.reads.journalRows[yesterday] = listOf(mapOf("item" to "PHYSIO", "time" to "09:00", "parts" to listOf("lower-back")))

            f.chat.send(TEST_USER, "fysio", null)

            assertThat(f.results().single().isError).describedAs(args).isFalse()
            assertThat(f.actions.rows).describedAs(args).hasSize(1)
        }
    }

    @Test
    fun `log_journal with the same item, time and parts is ALREADY_IN_JOURNAL`() {
        val f = fixture(call("log_journal", """{"day":"yesterday","item":"PHYSIO","time":"09:00","parts":["lower-back"]}"""))
        f.reads.journalRows[yesterday] = listOf(mapOf("item" to "PHYSIO", "time" to "09:00", "parts" to listOf("lower-back")))

        f.chat.send(TEST_USER, "fysio", null)

        assertThat(f.results().single().json).contains("ALREADY_IN_JOURNAL")
        assertThat(f.actions.rows).isEmpty()
    }

    @Test
    fun `log_journal for another item than the one in the journal still makes a card`() {
        val f = fixture(call("log_journal", """{"day":"yesterday","item":"SAUNA"}"""))
        f.reads.journalRows[yesterday] = listOf(mapOf("item" to "ALCOHOL"))

        f.chat.send(TEST_USER, "sauna", null)

        assertThat(f.results().single().isError).isFalse()
        assertThat(f.actions.rows).hasSize(1)
    }

    // ------------------------------------------------------------------------------------------------ A21.4 the prompt

    @Test
    fun `the prompt tells the coach to read the food day and journal before logging an earlier moment`() {
        val prompt = ChatPrompts.system(CoachProfile(), context(monday), LocalTime.of(10, 0))

        assertThat(prompt).contains("Before log_food or log_journal for an earlier moment (yesterday, last night, this morning), read get_food_day or get_journal for that date first")
    }
}
