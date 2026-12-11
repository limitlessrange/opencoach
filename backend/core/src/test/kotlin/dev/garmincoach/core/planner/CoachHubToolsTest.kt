package dev.garmincoach.core.planner

import dev.garmincoach.core.OTHER_USER
import dev.garmincoach.core.TEST_USER
import dev.garmincoach.core.coach.FakeLanguageModel
import dev.garmincoach.core.coach.FoodLogPayload
import dev.garmincoach.core.coach.port.ModelMessage
import dev.garmincoach.core.coach.port.ModelReply
import dev.garmincoach.core.coach.port.ModelRequest
import dev.garmincoach.core.coach.port.ModelStop
import dev.garmincoach.core.coach.port.ToolCall
import dev.garmincoach.core.food.FoodSlot
import dev.garmincoach.core.food.FoodUnit
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

/** ADR 0025 sections 1 to 3 through the chat turn: the read tools, `log_food`, `show_link` and the cards the turn stores. */
class CoachHubToolsTest {
    private val monday = day(0)

    private class Fixture(val world: PlannerWorld, val model: FakeLanguageModel, val messages: FakeCoachMessages, val chat: CoachChatService, val actions: FakeCoachActions, val reads: FakeReads) {
        /** The tool results the model saw in its second request. */
        fun results(): List<ModelMessage.ToolResult> = model.requests[1].messages.filterIsInstance<ModelMessage.ToolResult>()
    }

    private fun call(name: String, args: String, id: String = "c-$name") = ToolCall(id, name, args)

    /** The model calls [calls] in its first answer and then says "ok". */
    private fun fixture(vararg calls: ToolCall, profile: CoachProfile = CoachProfile()): Fixture {
        val model = FakeLanguageModel { _: ModelRequest, n ->
            if (n == 1) ModelReply(null, calls.toList(), ModelStop.TOOL_CALLS) else ModelReply("Ik heb het klaargezet.", emptyList(), ModelStop.END)
        }
        val world = PlannerWorld(model = model)
        world.clock.now = instantAt(monday, "08:00")
        world.sig.current = signals(today = monday)
        world.enable(profile)
        val messages = FakeCoachMessages()
        val actions = FakeCoachActions()
        val reads = FakeReads()
        val store = FakeChatTurnStore(world.plans, world.profiles, messages, actions)
        val chat = CoachChatService(world.plans, world.profiles, messages, store, actions, world.contexts, world.sig, reads, world.models, world.clock, ZONE)
        return Fixture(world, model, messages, chat, actions, reads)
    }

    private val bread = """{"name":"Brood met kaas","amount":2,"unit":"serving","kcal":320,"proteinG":16,"carbsG":38,"fatG":10}"""

    // ------------------------------------------------------------------------------------------------ reads (section 1)

    @Test
    fun `every read tool reads for the user of the turn only and no date means today`() {
        val f = fixture(
            call("get_food_day", "{}"), call("get_checkin", """{"date":"2026-11-29"}"""), call("get_status", "{}"), call("get_body", "{}"),
            call("get_activities", """{"from":"2026-11-01","to":"2026-11-30"}"""), call("get_journal", """{"from":"2026-11-24","to":"2026-11-30"}"""),
        )

        f.chat.send(TEST_USER, "hoe sta ik ervoor", null)

        assertThat(f.reads.calls).containsExactly(
            "foodDay:$TEST_USER:2026-11-30", "checkin:$TEST_USER:2026-11-29", "status:$TEST_USER", "body:$TEST_USER",
            "activities:$TEST_USER:2026-11-01:2026-11-30", "journal:$TEST_USER:2026-11-24:2026-11-30",
        )
        assertThat(f.results().map { it.isError }).containsOnly(false)
    }

    @Test
    fun `a range of more than 31 days or backwards is an error and nothing is read`() {
        val f = fixture(
            call("get_activities", """{"from":"2026-10-01","to":"2026-11-30"}""", "a"),
            call("get_journal", """{"from":"2026-10-30","to":"2026-11-30"}""", "b"), // 32 days
            call("get_journal", """{"from":"2026-11-30","to":"2026-11-01"}""", "c"),
            call("get_activities", """{"from":"2026-10-31","to":"2026-11-30"}""", "d"), // exactly 31 days
        )

        f.chat.send(TEST_USER, "alles", null)

        val results = f.results()
        assertThat(results.map { it.isError }).containsExactly(true, true, true, false)
        assertThat(results[0].json).contains("RANGE_TOO_LARGE")
        assertThat(results[1].json).contains("RANGE_TOO_LARGE")
        assertThat(results[2].json).contains("INVALID_RANGE")
        assertThat(f.reads.calls).containsExactly("activities:$TEST_USER:2026-10-31:2026-11-30")
    }

    @Test
    fun `a read tool returns at most 100 rows however many the source has`() {
        val f = fixture(call("get_activities", """{"from":"2026-11-01","to":"2026-11-30"}"""))
        f.reads.activityRows = { _, _ -> (1..150).map { mapOf("id" to it) } }

        f.chat.send(TEST_USER, "alle trainingen", null)

        val json = f.results().single().json
        assertThat(Regex("\"id\":").findAll(json).count()).isEqualTo(CoachReads.MAX_ROWS)
    }

    // ------------------------------------------------------------------------------------------------ log_food (section 2)

    @Test
    fun `log_food makes one OPEN food card with the items and the turn logs nothing`() {
        val f = fixture(call("log_food", """{"slot":"breakfast","items":[$bread,{"name":"Koffie","amount":200,"unit":"ml","kcal":2}]}"""))

        val turn = f.chat.send(TEST_USER, "ontbijt gegeten", null)

        val card = f.actions.of(TEST_USER).single()
        val payload = card.payload as FoodLogPayload
        assertThat(payload.date.toString()).isEqualTo("2026-11-30")
        assertThat(payload.slot).isEqualTo(FoodSlot.BREAKFAST)
        assertThat(payload.items.map { it.name }).containsExactly("Brood met kaas", "Koffie")
        assertThat(payload.items[1]).matches { it.unit == FoodUnit.MILLILITRE && it.proteinG == null }
        assertThat(payload.dropped).isZero()
        assertThat(card.messageId).isEqualTo(turn.reply.id)
        assertThat(turn.extras.actions.single()).matches { it.kind == "FOOD_LOG" && it.status == "OPEN" && it.doneText == null && it.refresh == listOf("food") }
        assertThat(f.results().single().json).contains("prepared").contains("never that it is done")
    }

    @Test
    fun `log_food drops items that fail S1 and counts them on the card`() {
        val f = fixture(
            call(
                "log_food",
                """{"date":"2026-11-29","slot":"LUNCH","items":[$bread,
                    {"name":"Mysterieuze reep","amount":1,"unit":"serving","kcal":100,"proteinG":50,"carbsG":50,"fatG":50},
                    {"name":"Zonder eenheid","amount":1,"kcal":100,"proteinG":5,"carbsG":10,"fatG":4},
                    {"name":"Te veel","amount":1,"unit":"serving","kcal":5000,"proteinG":5,"carbsG":10,"fatG":4},
                    {"name":"","amount":1,"unit":"g","kcal":100,"proteinG":5,"carbsG":10,"fatG":4}]}""",
            ),
        )

        f.chat.send(TEST_USER, "lunch gisteren", null)

        val payload = f.actions.of(TEST_USER).single().payload as FoodLogPayload
        assertThat(payload.items.map { it.name }).containsExactly("Brood met kaas")
        assertThat(payload.dropped).isEqualTo(4)
        assertThat(payload.date.toString()).isEqualTo("2026-11-29")
    }

    @Test
    fun `log_food keeps a beer whose kcal are above its macro energy, with the kcal and unknown macros (ADR 0022 F16)`() {
        val f = fixture(
            call(
                "log_food",
                """{"date":"2026-11-29","slot":"SNACK","items":[
                    {"name":"Bud bier","amount":1500,"unit":"ml","kcal":615,"proteinG":6,"carbsG":54,"fatG":0}]}""",
            ),
        )

        f.chat.send(TEST_USER, "3 halve liter bud bier gisteren", null)

        val payload = f.actions.of(TEST_USER).single().payload as FoodLogPayload
        val beer = payload.items.single()
        assertThat(beer.name).isEqualTo("Bud bier")
        assertThat(beer.kcal).isEqualTo(615.0)
        assertThat(listOf(beer.proteinG, beer.carbsG, beer.fatG)).containsOnlyNulls()
        assertThat(payload.dropped).isZero()
    }

    @Test
    fun `log_food keeps a beer with its carbs and its alcohol, and alcohol the macros cannot explain is dropped with them (ADR 0022 F27)`() {
        val f = fixture(
            call(
                "log_food",
                """{"date":"2026-11-29","slot":"SNACK","items":[
                    {"name":"Pils","amount":500,"unit":"ml","kcal":215,"proteinG":2.5,"carbsG":18,"fatG":0,"alcoholG":19.7},
                    {"name":"Wijn","amount":150,"unit":"ml","kcal":120,"proteinG":0.1,"carbsG":2,"fatG":0,"alcoholG":9}]}""",
            ),
        )

        f.chat.send(TEST_USER, "een pils en een wijn gisteren", null)

        val items = (f.actions.of(TEST_USER).single().payload as FoodLogPayload).items
        assertThat(items[0]).matches { it.name == "Pils" && it.carbsG == 18.0 && it.alcoholG == 19.7 }
        // 4*0.1 + 4*2 + 7*9 = 71.4 against 120 kcal: off by more than 20, the macros and the alcohol are unknown together (F27.2)
        assertThat(items[1]).matches { it.kcal == 120.0 && it.proteinG == null && it.carbsG == null && it.fatG == null && it.alcoholG == null }
    }

    @Test
    fun `log_food with no valid item is a tool error and makes no card`() {
        val f = fixture(call("log_food", """{"slot":"SNACK","items":[{"name":"Reep","amount":1,"unit":"serving","kcal":100,"proteinG":50,"carbsG":50,"fatG":50}]}"""))

        val turn = f.chat.send(TEST_USER, "reep", null)

        assertThat(f.results().single()).matches { it.isError && it.json.contains("NO_VALID_ITEMS") }
        assertThat(f.actions.rows).isEmpty()
        assertThat(turn.extras.actions).isEmpty()
    }

    @Test
    fun `log_food with a bad slot or no items is an invalid-arguments error`() {
        val f = fixture(call("log_food", """{"slot":"BRUNCH","items":[$bread]}""", "a"), call("log_food", """{"slot":"LUNCH"}""", "b"), call("log_food", """{"slot":"LUNCH","items":[]}""", "c"))

        f.chat.send(TEST_USER, "x", null)

        assertThat(f.results().map { it.isError }).containsExactly(true, true, true)
        assertThat(f.actions.rows).isEmpty()
    }

    @Test
    fun `at most 5 cards in one turn and the profile card counts`() {
        val f = fixture(*(1..6).map { call("log_food", """{"slot":"SNACK","items":[$bread]}""", "c$it") }.toTypedArray())

        f.chat.send(TEST_USER, "veel", null)

        assertThat(f.actions.rows).hasSize(5)
        assertThat(f.results().last()).matches { it.isError && it.json.contains("TOO_MANY_ACTIONS") }
    }

    @Test
    fun `five food cards and then update_profile is a tool error and five cards are stored`() {
        val f = fixture(
            *(1..5).map { call("log_food", """{"slot":"SNACK","items":[$bread]}""", "c$it") }.toTypedArray(),
            call("update_profile", """{"field":"notes","value":"x"}""", "p"),
        )

        f.chat.send(TEST_USER, "veel", null)

        assertThat(f.actions.rows).hasSize(5)
        assertThat(f.actions.of(TEST_USER).map { it.kind.name }).containsOnly("FOOD_LOG")
        assertThat(f.results().last()).matches { it.isError && it.json.contains("TOO_MANY_ACTIONS") }
    }

    @Test
    fun `log_food takes a date from today minus 31 days to today and nothing else`() {
        val f = fixture(
            call("log_food", """{"date":"2026-10-30","slot":"SNACK","items":[$bread]}""", "edge"), // exactly 31 days back
            call("log_food", """{"date":"2026-10-29","slot":"SNACK","items":[$bread]}""", "old"),
            call("log_food", """{"date":"2026-12-01","slot":"SNACK","items":[$bread]}""", "future"),
        )

        f.chat.send(TEST_USER, "datum", null)

        assertThat(f.results().map { it.isError }).containsExactly(false, true, true)
        assertThat(f.results()[1].json).contains("INVALID_DATE")
        assertThat((f.actions.of(TEST_USER).single().payload as FoodLogPayload).date.toString()).isEqualTo("2026-10-30")
    }

    @Test
    fun `in the opening log_food, update_profile and show_link are errors and nothing is stored`() {
        val f = fixture(
            call("log_food", """{"slot":"SNACK","items":[$bread]}""", "a"), call("update_profile", """{"field":"notes","value":"x"}""", "b"),
            call("show_link", """{"route":"food"}""", "c"), call("get_status", "{}", "d"),
        )

        val reply = f.chat.open(TEST_USER, null)

        assertThat(reply).isNotNull
        val results = f.results()
        assertThat(results.map { it.isError }).containsExactly(true, true, true, false)
        assertThat(results.take(3).all { it.json.contains("NOTHING_TO_PREPARE") && it.json.contains("ask first") }).isTrue()
        assertThat(f.actions.rows).isEmpty()
        assertThat(reply?.links).isEmpty()
    }

    @Test
    fun `a control character in a profile value is cleaned before it is stored`() {
        val f = fixture(call("update_profile", "{\"field\":\"notes\",\"value\":\"a\\u0000b\\u0007c\"}"))

        f.chat.send(TEST_USER, "notitie", null)

        assertThat((f.actions.of(TEST_USER).single().payload as dev.garmincoach.core.coach.ProfilePayload).changes.single().value).isEqualTo("a b c")
    }

    @Test
    fun `a food card and a profile card of one turn are two cards, the profile fields share one`() {
        val f = fixture(
            call("log_food", """{"slot":"BREAKFAST","items":[$bread]}""", "a"),
            call("update_profile", """{"field":"dislikes","value":"spruitjes"}""", "b"),
            call("update_profile", """{"field":"notes","value":"traint liever 's avonds"}""", "c"),
        )

        val turn = f.chat.send(TEST_USER, "ontbijt en spruitjes", null)

        assertThat(turn.extras.actions.map { it.kind }).containsExactly("FOOD_LOG", "PROFILE")
        assertThat(turn.extras.actions[1].lines).hasSize(2)
    }

    // ------------------------------------------------------------------------------------------------ show_link (section 3)

    @Test
    fun `show_link accepts the whitelisted routes, and the labels are rendered in the profile's language`() {
        val f = fixture(call("show_link", """{"route":"food"}""", "a"), call("show_link", """{"route":"food:2026-11-29"}""", "b"), call("show_link", """{"route":"settings:coach"}""", "c"))
        f.world.profiles.rows[TEST_USER] = f.world.profiles.rows.getValue(TEST_USER).copy(language = "en")

        val turn = f.chat.send(TEST_USER, "waar kan ik dat zien", null)

        assertThat(f.results().map { it.isError }).containsOnly(false)
        assertThat(turn.reply.links).containsExactly("food", "food:2026-11-29", "settings:coach")
        assertThat(turn.extras.links.map { it.route to it.label }).containsExactly("food" to "Open Food", "food:2026-11-29" to "Open Food", "settings:coach" to "Coach settings")
    }

    @Test
    fun `show_link refuses unknown routes and malformed dates and ids`() {
        val f = fixture(
            call("show_link", """{"route":"admin"}""", "a"), call("show_link", """{"route":"food:2026-13-40"}""", "b"),
            call("show_link", """{"route":"food:2026-1-5"}""", "c"), call("show_link", """{"route":"workout:abc"}""", "d"),
            call("show_link", """{"route":"https://example.com"}""", "e"),
        )

        val turn = f.chat.send(TEST_USER, "x", null)

        assertThat(f.results().map { it.isError }).containsOnly(true)
        assertThat(f.results().all { it.json.contains("UNKNOWN_ROUTE") }).isTrue()
        assertThat(turn.extras.links).isEmpty()
    }

    @Test
    fun `show_link to a workout needs an activity the person owns`() {
        val f = fixture(call("show_link", """{"route":"workout:77"}""", "mine"), call("show_link", """{"route":"workout:88"}""", "theirs"))
        f.reads.ownedActivities += TEST_USER to 77L
        f.reads.ownedActivities += OTHER_USER to 88L

        val turn = f.chat.send(TEST_USER, "die training", null)

        val results = f.results()
        assertThat(results[0].isError).isFalse()
        assertThat(results[1]).matches { it.isError && it.json.contains("NO_SUCH_WORKOUT") }
        assertThat(turn.reply.links).containsExactly("workout:77")
    }

    @Test
    fun `at most 3 links per reply and the same route twice counts once`() {
        val f = fixture(
            call("show_link", """{"route":"today"}""", "a"), call("show_link", """{"route":"today"}""", "a2"), call("show_link", """{"route":"week"}""", "b"),
            call("show_link", """{"route":"weight"}""", "c"), call("show_link", """{"route":"days"}""", "d"),
        )

        val turn = f.chat.send(TEST_USER, "overal heen", null)

        assertThat(turn.reply.links).containsExactly("today", "week", "weight")
        assertThat(f.results().last()).matches { it.isError && it.json.contains("TOO_MANY_LINKS") }
    }

    // ------------------------------------------------------------------------------------------------ the list

    @Test
    fun `the history shows each message with its own cards and links, texts in the language of the profile now`() {
        val f = fixture(call("log_food", """{"slot":"DINNER","items":[$bread]}"""), call("show_link", """{"route":"food"}""", "l"))
        f.chat.send(TEST_USER, "avondeten", null)
        f.world.profiles.rows[TEST_USER] = f.world.profiles.rows.getValue(TEST_USER).copy(language = "en")

        val page = f.chat.history(TEST_USER, null, 30)

        val coach = page.messages.last()
        assertThat(page.extras.getValue(coach.id).actions.single().title).isEqualTo("Log food · dinner, today")
        assertThat(page.extras.getValue(coach.id).links.single().label).isEqualTo("Open Food")
        assertThat(page.extras[page.messages.first().id]?.actions.orEmpty()).isEmpty()
    }

    @Test
    fun `another user's cards never appear in this user's history`() {
        val f = fixture(call("log_food", """{"slot":"DINNER","items":[$bread]}"""))
        f.chat.send(TEST_USER, "avondeten", null)

        val page = f.chat.history(OTHER_USER, null, 30)

        assertThat(page.messages).isEmpty()
        assertThat(page.extras).isEmpty()
    }
}
