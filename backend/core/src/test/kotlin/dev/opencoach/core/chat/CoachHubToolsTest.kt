package dev.opencoach.core.chat

import dev.opencoach.core.OTHER_USER
import dev.opencoach.core.TEST_USER
import dev.opencoach.core.coach.ActionKind
import dev.opencoach.core.coach.ActionPayloads
import dev.opencoach.core.coach.FakeLanguageModel
import dev.opencoach.core.coach.FoodLogPayload
import dev.opencoach.core.food.EstimatedItem
import dev.opencoach.core.food.FoodSlot
import dev.opencoach.core.food.FoodUnit
import dev.opencoach.core.food.Micro
import dev.opencoach.core.food.Micros
import dev.opencoach.core.food.Nova
import dev.opencoach.core.food.NovaSource
import dev.opencoach.core.planner.FakeCoachActions
import dev.opencoach.core.planner.FakeReads
import dev.opencoach.core.planner.PlannerWorld
import dev.opencoach.core.planner.ZONE
import dev.opencoach.core.planner.day
import dev.opencoach.core.planner.instantAt
import dev.opencoach.core.planner.signals
import dev.opencoach.core.planner.workout
import dev.opencoach.core.profile.CoachProfile
import dev.opencoach.core.shared.ModelMessage
import dev.opencoach.core.shared.ModelPurpose
import dev.opencoach.core.shared.ModelReply
import dev.opencoach.core.shared.ModelRequest
import dev.opencoach.core.shared.ModelStop
import dev.opencoach.core.shared.ToolCall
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
    fun `log_food names the items that fail S1 once, then drops them and counts them on the card (ADR 0025 A27)`() {
        val args = """{"date":"2026-11-29","slot":"LUNCH","items":[$bread,
                    {"name":"Mysterieuze reep","amount":1,"unit":"serving","kcal":100,"proteinG":50,"carbsG":50,"fatG":50},
                    {"name":"Zonder eenheid","amount":1,"kcal":100,"proteinG":5,"carbsG":10,"fatG":4},
                    {"name":"Te veel","amount":1,"unit":"serving","kcal":5000,"proteinG":5,"carbsG":10,"fatG":4},
                    {"name":"","amount":1,"unit":"g","kcal":100,"proteinG":5,"carbsG":10,"fatG":4}]}"""
        val f = fixture(call("log_food", args, "first"), call("log_food", args, "second"))

        f.chat.send(TEST_USER, "lunch gisteren", null)

        assertThat(f.results().map { it.isError }).containsExactly(true, false)
        assertThat(f.results().first().json).contains("UNUSABLE_ITEMS").contains("Mysterieuze reep, Zonder eenheid, Te veel, item 5").contains("ALL 5 items").doesNotContain("Brood met kaas")
        val payload = f.actions.of(TEST_USER).single().payload as FoodLogPayload
        assertThat(payload.items.map { it.name }).containsExactly("Brood met kaas")
        assertThat(payload.dropped).isEqualTo(4)
        assertThat(payload.date.toString()).isEqualTo("2026-11-29")
    }

    @Test
    fun `each food card of a turn names its own unusable items, and a third refusal is never given (ADR 0025 A27)`() {
        fun mixed(slot: String, bad: String) = """{"slot":"$slot","items":[$bread,{"name":"$bad","amount":1,"unit":"serving","kcal":5000,"proteinG":5,"carbsG":10,"fatG":4}]}"""
        val f = fixture(
            call("log_food", mixed("LUNCH", "Taart"), "a"), call("log_food", mixed("SNACK", "Reep"), "b"), call("log_food", mixed("DINNER", "Soep"), "c"),
        )

        f.chat.send(TEST_USER, "lunch, tussendoortje en avondeten", null)

        val results = f.results()
        assertThat(results.map { it.isError }).containsExactly(true, true, false)
        assertThat(results[0].json).contains("Taart")
        assertThat(results[1].json).contains("UNUSABLE_ITEMS").contains("Reep").doesNotContain("Taart")
        assertThat((f.actions.of(TEST_USER).single().payload as FoodLogPayload)).matches { it.slot == FoodSlot.DINNER && it.dropped == 1 }
    }

    @Test
    fun `log_food items may carry micros, the card keeps the plausible ones and nothing is refused for them (ADR 0041)`() {
        val oats = """{"name":"Havermout","amount":50,"unit":"g","kcal":185,"proteinG":6.5,"carbsG":30,"fatG":3.5,
            "micros":[{"id":"fibre","amount":5.3},{"id":"vitaminC","amount":99999},{"id":"vitaminQ","amount":1},"junk",{"id":"iron","amount":"2,2"},{"id":"zinc"}]}"""
        val f = fixture(call("log_food", """{"slot":"breakfast","items":[$oats,$bread]}"""))

        f.chat.send(TEST_USER, "havermout en brood", null)

        val payload = f.actions.of(TEST_USER).single().payload as FoodLogPayload
        assertThat(payload.dropped).isZero()
        assertThat(payload.items.map { it.name }).containsExactly("Havermout", "Brood met kaas")
        assertThat(payload.items[0].micros).isEqualTo(Micros(mapOf(Micro.FIBRE to 5.3, Micro.IRON to 2.2)))
        assertThat(payload.items[1].micros).isNull()
        assertThat(f.results().single().isError).isFalse()
    }

    @Test
    fun `set_fixed_meal items carry micros too, only the plausible ones, and a bad or missing one never refuses the meal (ADR 0041 V17)`() {
        val f = fixture(
            call(
                "set_fixed_meal",
                """{"slot":"breakfast","name":"Havermout","items":[
                    {"name":"Havermout","amount":50,"unit":"g","kcal":185,"proteinG":6.5,"carbsG":30,"fatG":3.5,"micros":[{"id":"fibre","amount":5.3},{"id":"vitaminC","amount":99999},"junk"]},
                    {"name":"Koffie","amount":200,"unit":"ml","kcal":2,"micros":"veel"},$bread]}""",
            ),
        )

        f.chat.send(TEST_USER, "elke ochtend havermout", null)

        val payload = f.actions.of(TEST_USER).single().payload as dev.opencoach.core.coach.FixedMealPayload
        assertThat(payload.items.map { it.name to it.micros }).containsExactly("Havermout" to Micros(mapOf(Micro.FIBRE to 5.3)), "Koffie" to null, "Brood met kaas" to null)
        assertThat(f.results().single().isError).isFalse()
    }

    private val breadWithFibre = bread.dropLast(1) + ""","micros":[{"id":"fibre","amount":4.2}]}"""

    @Test
    fun `set_fixed_meal says on the card and to the model that the tap also fills in what is logged today, and shows no value (ADR 0041 V18)`() {
        val f = fixture(call("set_fixed_meal", """{"slot":"breakfast","name":"Ontbijt","items":[$breadWithFibre]}"""))
        f.reads.fillable += TEST_USER to monday

        val turn = f.chat.send(TEST_USER, "zet de vitamines ook bij vandaag", null)

        val payload = f.actions.of(TEST_USER).single().payload as dev.opencoach.core.coach.FixedMealPayload
        assertThat(payload.fillDate).isEqualTo(monday)
        assertThat(ActionPayloads.fromJson(ActionKind.FIXED_MEAL, ActionPayloads.toJson(payload))).isEqualTo(payload)
        assertThat(turn.extras.actions.single().lines.last())
            .isEqualTo("Vult ook de vitamines en mineralen in bij wat je vandaag al van deze maaltijd hebt gelogd. Calorieën en hoeveelheden blijven gelijk.")
        assertThat(f.results().single().json).contains("\"fillsToday\":true").contains("tell the person").doesNotContain("4.2")
    }

    @Test
    fun `set_fixed_meal with nothing to fill in today promises nothing`() {
        val f = fixture(call("set_fixed_meal", """{"slot":"breakfast","name":"Ontbijt","items":[$breadWithFibre]}"""))
        f.reads.fillable += OTHER_USER to monday

        val turn = f.chat.send(TEST_USER, "elke ochtend brood", null)

        val payload = f.actions.of(TEST_USER).single().payload as dev.opencoach.core.coach.FixedMealPayload
        assertThat(payload.fillDate).isNull()
        assertThat(ActionPayloads.toJson(payload)).doesNotContain("fillDate")
        assertThat(ActionPayloads.fromJson(ActionKind.FIXED_MEAL, ActionPayloads.toJson(payload))).isEqualTo(payload)
        assertThat(turn.extras.actions.single().lines).noneMatch { it.startsWith("Vult ook") }
        assertThat(f.results().single().json).contains("\"fillsToday\":false").doesNotContain("same tap")
    }

    @Test
    fun `log_food with micros that are not a list still prepares the card`() {
        val f = fixture(call("log_food", """{"slot":"breakfast","items":[{"name":"Koffie","amount":200,"unit":"ml","kcal":2,"micros":"veel"}]}"""))

        f.chat.send(TEST_USER, "koffie", null)

        val payload = f.actions.of(TEST_USER).single().payload as FoodLogPayload
        assertThat(payload.items.single()).matches { it.name == "Koffie" && it.micros == null }
        assertThat(payload.dropped).isZero()
    }

    @Test
    fun `the log_food and set_fixed_meal tools describe micros as an optional array of id and amount`() {
        val f = fixture(call("log_food", """{"slot":"breakfast","items":[$bread]}"""))
        f.chat.send(TEST_USER, "brood", null)

        val tools = f.model.requests.first().tools.associate { it.name to it.parametersSchema }

        for (name in listOf("log_food", "set_fixed_meal")) {
            assertThat(tools.getValue(name)).describedAs(name).contains("\"micros\"").contains("fibre g, vitaminA µg").contains("salt g").contains("\"enum\":[\"fibre\",\"vitaminA\"")
            assertThat(tools.getValue(name)).describedAs("optional, never required").doesNotContain("\"required\":[\"name\",\"amount\",\"unit\",\"kcal\",\"micros\"")
        }
        assertThat(tools.getValue("edit_food")).describedAs("V10: edit_food never touches them").doesNotContain("micros")
    }

    // ------------------------------------------------------------------------------------------------ ADR 0041 V19

    /** A chat that completes the facts: [facts] answers the separate call, the chat itself calls [calls] and then says "ok". */
    private fun factsFixture(vararg calls: ToolCall, turnDeadline: java.time.Duration = CoachChatService.DEFAULT_TURN_DEADLINE, facts: () -> String): Fixture {
        var chats = 0
        val model = FakeLanguageModel { request, _ ->
            when {
                request.purpose == ModelPurpose.ESTIMATE_FOOD -> ModelReply(facts(), emptyList(), ModelStop.END)
                ++chats == 1 -> ModelReply(null, calls.toList(), ModelStop.TOOL_CALLS)
                else -> ModelReply("Ik heb het klaargezet.", emptyList(), ModelStop.END)
            }
        }
        val world = PlannerWorld(model = model)
        world.clock.now = instantAt(monday, "08:00")
        world.sig.current = signals(today = monday)
        world.enable(CoachProfile())
        val messages = FakeCoachMessages()
        val actions = FakeCoachActions()
        val reads = FakeReads()
        val store = FakeChatTurnStore(world.plans, world.profiles, messages, actions)
        val chat = CoachChatService(
            world.plans, world.profiles, messages, store, actions, world.contexts, world.sig, reads, world.models, world.clock, ZONE, turnDeadline = turnDeadline, completeFacts = true,
        )
        return Fixture(world, model, messages, chat, actions, reads)
    }

    private fun Fixture.factRequests() = model.requests.filter { it.purpose == ModelPurpose.ESTIMATE_FOOD }

    private val spread = """{"name":"Aardbeien fruit spread","amount":20,"unit":"g","kcal":45,"proteinG":0.1,"carbsG":11,"fatG":0}"""

    @Test
    fun `a lunch the model logs without vitamins and NOVA groups gets both on the card, and the coach sees no value`() {
        val f = factsFixture(call("log_food", """{"slot":"lunch","items":[$bread,$spread]}""")) {
            """{"items":[{"n":1,"micros":[{"id":"fibre","amount":5.5}],"nova":3},{"n":2,"micros":[{"id":"vitaminC","amount":1.25}],"nova":4}]}"""
        }

        f.chat.send(TEST_USER, "log mijn lunch", null)

        val items = (f.actions.of(TEST_USER).single().payload as FoodLogPayload).items
        assertThat(items.map { it.micros }).containsExactly(Micros(mapOf(Micro.FIBRE to 5.5)), Micros(mapOf(Micro.VITAMIN_C to 1.25)))
        assertThat(items.map { it.nova }).containsExactly(Nova(3, NovaSource.ESTIMATE), Nova(4, NovaSource.ESTIMATE))
        assertThat(items.map { it.kcal }).containsExactly(320.0, 45.0)
        assertThat(f.factRequests()).hasSize(1)
        assertThat(f.model.requests.last().messages.filterIsInstance<ModelMessage.ToolResult>().single().json).doesNotContain("5.5").doesNotContain("1.25").doesNotContain("nova")
    }

    @Test
    fun `when the facts fail the card is still made, and they are not asked again for the next card of the turn`() {
        val f = factsFixture(call("log_food", """{"slot":"lunch","items":[$bread]}""", "a"), call("log_food", """{"slot":"snack","items":[$spread]}""", "b")) { "geen idee" }

        f.chat.send(TEST_USER, "log mijn lunch", null)

        val cards = f.actions.of(TEST_USER).map { it.payload as FoodLogPayload }
        assertThat(cards.map { it.items.single().name }).containsExactly("Brood met kaas", "Aardbeien fruit spread")
        assertThat(cards.map { it.items.single().micros }).containsOnlyNulls()
        assertThat(f.factRequests()).hasSize(1)
    }

    @Test
    fun `the facts are not asked when the turn needs its time for the answer`() {
        val f = factsFixture(call("log_food", """{"slot":"lunch","items":[$bread]}"""), turnDeadline = java.time.Duration.ofSeconds(30)) { error("not asked") }

        f.chat.send(TEST_USER, "log mijn lunch", null)

        assertThat(f.actions.of(TEST_USER)).hasSize(1)
        assertThat(f.factRequests()).isEmpty()
    }

    @Test
    fun `a fixed meal gets the facts too, and the same tap fills them in on what is logged today`() {
        val f = factsFixture(call("set_fixed_meal", """{"slot":"breakfast","name":"Ontbijt","items":[$bread]}""")) { """{"items":[{"n":1,"micros":[{"id":"fibre","amount":5.5}],"nova":3}]}""" }
        f.reads.fillable += TEST_USER to monday

        f.chat.send(TEST_USER, "elke ochtend brood", null)

        val payload = f.actions.of(TEST_USER).single().payload as dev.opencoach.core.coach.FixedMealPayload
        assertThat(payload.items.single()).matches { it.micros == Micros(mapOf(Micro.FIBRE to 5.5)) && it.nova == Nova(3, NovaSource.ESTIMATE) }
        assertThat(payload.fillDate).isEqualTo(monday)
    }

    // ------------------------------------------------------------------------------------------------ ADR 0042 N9 (rows 14 and 15)

    @Test
    fun `log_food items may carry nova, the card gets group 1 to 4 as ESTIMATE and anything else is unknown, nothing is refused (ADR 0042)`() {
        fun item(name: String, nova: String) = """{"name":"$name","amount":330,"unit":"ml","kcal":139,"proteinG":0,"carbsG":35,"fatG":0,"nova":$nova}"""
        val items = listOf(item("a", "4"), item("b", "1"), item("c", "0"), item("d", "5"), item("e", "2.5"), item("f", "\"x\""), item("g", "null"), item("h", "true"), """{"name":"i","amount":200,"unit":"ml","kcal":2}""")
        val f = fixture(call("log_food", """{"slot":"snack","items":[${items.joinToString(",")}]}"""))

        f.chat.send(TEST_USER, "dingen", null)

        val payload = f.actions.of(TEST_USER).single().payload as FoodLogPayload
        assertThat(payload.dropped).isZero()
        assertThat(payload.items.map { it.nova }).containsExactly(Nova(4, NovaSource.ESTIMATE), Nova(1, NovaSource.ESTIMATE), null, null, null, null, null, null, null)
        assertThat(f.results().single().isError).isFalse()
    }

    @Test
    fun `set_fixed_meal items may carry nova too, and a bad one never refuses the meal`() {
        val f = fixture(
            call(
                "set_fixed_meal",
                """{"slot":"breakfast","name":"Ontbijt","items":[
                    {"name":"Granola","amount":50,"unit":"g","kcal":185,"proteinG":6.5,"carbsG":30,"fatG":3.5,"nova":4},
                    {"name":"Kwark","amount":150,"unit":"g","kcal":90,"proteinG":15,"carbsG":6,"fatG":0.5,"nova":9}]}""",
            ),
        )

        f.chat.send(TEST_USER, "elke ochtend granola met kwark", null)

        val payload = f.actions.of(TEST_USER).single().payload as dev.opencoach.core.coach.FixedMealPayload
        assertThat(payload.items.map { it.nova }).containsExactly(Nova(4, NovaSource.ESTIMATE), null)
        assertThat(f.results().single().isError).isFalse()
    }

    @Test
    fun `log_food and set_fixed_meal describe nova as an optional nullable integer and edit_food_entry has none`() {
        val f = fixture(call("log_food", """{"slot":"breakfast","items":[$bread]}"""))
        f.chat.send(TEST_USER, "brood", null)

        val tools = f.model.requests.first().tools.associate { it.name to it.parametersSchema }

        for (name in listOf("log_food", "set_fixed_meal")) {
            assertThat(tools.getValue(name)).contains("\"nova\":{\"type\":[\"integer\",\"null\"],\"description\":\"optional: the NOVA group 1-4 of the food (4 = ultra-processed), null when unsure\"}")
            assertThat(tools.getValue(name)).describedAs("optional, never required").doesNotContain("\"nova\"]")
        }
        assertThat(tools.getValue("edit_food")).describedAs("N9: edit_food_entry never touches it").doesNotContain("nova")
    }

    @Test
    fun `a food card payload keeps the NOVA group and source through its JSON and a card without it reads back without`() {
        val withNova = EstimatedItem("Cola", 330.0, FoodUnit.MILLILITRE, 139.0, 0.0, 35.0, 0.0, nova = Nova(4, NovaSource.ESTIMATE))
        val without = EstimatedItem("Brood", 35.0, FoodUnit.GRAM, 90.0, 3.0, 17.0, 1.0)
        val payload = FoodLogPayload(java.time.LocalDate.parse("2026-11-30"), FoodSlot.SNACK, listOf(withNova, without), 0)

        val json = ActionPayloads.toJson(payload)
        val back = ActionPayloads.fromJson(ActionKind.FOOD_LOG, json) as FoodLogPayload

        assertThat(json).contains("\"nova\":{\"group\":4,\"source\":\"ESTIMATE\"}")
        assertThat(back.items.map { it.nova }).containsExactly(Nova(4, NovaSource.ESTIMATE), null)
        val old = ActionPayloads.fromJson(ActionKind.FOOD_LOG, """{"date":"2026-11-30","slot":"SNACK","dropped":0,"items":[{"name":"Brood","amount":35,"unit":"g","kcal":90}]}""") as FoodLogPayload
        assertThat(old.items.single().nova).isNull()
        val bad = ActionPayloads.fromJson(ActionKind.FOOD_LOG, """{"date":"2026-11-30","slot":"SNACK","dropped":0,"items":[{"name":"X","amount":35,"unit":"g","kcal":90,"nova":{"group":7,"source":"ESTIMATE"}},{"name":"Y","amount":35,"unit":"g","kcal":90,"nova":{"group":2,"source":"WHO"}}]}""") as FoodLogPayload
        assertThat(bad.items.map { it.nova }).describedAs("a bad stored value reads as unknown").containsExactly(null, null)
    }

    @Test
    fun `a food card payload keeps the micros through its JSON and a card without them reads back without`() {
        val withMicros = EstimatedItem("Appel", 100.0, FoodUnit.GRAM, 52.0, 0.3, 14.0, 0.2, micros = Micros(mapOf(Micro.VITAMIN_C to 4.6, Micro.FIBRE to 2.4)))
        val without = EstimatedItem("Brood", 35.0, FoodUnit.GRAM, 90.0, 3.0, 17.0, 1.0)
        val payload = FoodLogPayload(java.time.LocalDate.parse("2026-11-30"), FoodSlot.SNACK, listOf(withMicros, without), 0)

        val json = ActionPayloads.toJson(payload)
        val back = ActionPayloads.fromJson(ActionKind.FOOD_LOG, json) as FoodLogPayload

        assertThat(json).contains("\"micros\":{\"fibre\":2.4,\"vitaminC\":4.6}")
        assertThat(back.items.map { it.micros }).containsExactly(withMicros.micros, null)
        val old = ActionPayloads.fromJson(ActionKind.FOOD_LOG, """{"date":"2026-11-30","slot":"SNACK","dropped":0,"items":[{"name":"Brood","amount":35,"unit":"g","kcal":90}]}""") as FoodLogPayload
        assertThat(old.items.single().micros).isNull()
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

        assertThat((f.actions.of(TEST_USER).single().payload as dev.opencoach.core.coach.ProfilePayload).changes.single().value).isEqualTo("a b c")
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
