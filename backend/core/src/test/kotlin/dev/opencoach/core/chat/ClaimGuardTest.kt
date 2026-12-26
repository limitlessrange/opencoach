package dev.opencoach.core.chat

import dev.opencoach.core.TEST_USER
import dev.opencoach.core.coach.FakeLanguageModel
import dev.opencoach.core.coach.FixedMealPayload
import dev.opencoach.core.shared.ModelMessage
import dev.opencoach.core.shared.ModelReply
import dev.opencoach.core.shared.ModelRequest
import dev.opencoach.core.shared.ModelStop
import dev.opencoach.core.shared.ToolCall
import dev.opencoach.core.food.EstimatedItem
import dev.opencoach.core.food.FoodUnit
import dev.opencoach.core.plan.MealSlot
import dev.opencoach.core.plan.PlanMeal
import dev.opencoach.core.plan.Words
import dev.opencoach.core.profile.CoachProfile
import dev.opencoach.core.planner.FakeCoachActions
import dev.opencoach.core.planner.FakeReads
import dev.opencoach.core.food.FixedMeal
import dev.opencoach.core.planner.PlannerWorld
import dev.opencoach.core.planner.WEEK
import dev.opencoach.core.planner.ZONE
import dev.opencoach.core.planner.busy
import dev.opencoach.core.planner.content
import dev.opencoach.core.planner.day
import dev.opencoach.core.planner.instantAt
import dev.opencoach.core.planner.signals
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.time.DayOfWeek

/** ADR 0025 A8 (claim guard) and A9 (`set_fixed_meal`) through the chat turn. */
class ClaimGuardTest {
    private val claim = "Ik heb je notitie in je profiel bijgewerkt."
    private val plain = "Dat klinkt goed, vertel eens meer."

    private class Fixture(val model: FakeLanguageModel, val chat: CoachChatService, val actions: FakeCoachActions, val world: PlannerWorld)

    /** [script] answers model call n (1-based). */
    private fun fixture(profile: CoachProfile = CoachProfile(), script: (ModelRequest, Int) -> ModelReply): Fixture {
        val model = FakeLanguageModel(script = script)
        val world = PlannerWorld(model = model)
        world.clock.now = instantAt(day(0), "08:00")
        world.sig.current = signals(today = day(0))
        world.enable(profile)
        val messages = FakeCoachMessages()
        val actions = FakeCoachActions()
        val store = FakeChatTurnStore(world.plans, world.profiles, messages, actions)
        return Fixture(model, CoachChatService(world.plans, world.profiles, messages, store, actions, world.contexts, world.sig, FakeReads(), world.models, world.clock, ZONE), actions, world)
    }

    private fun text(t: String) = ModelReply(t, emptyList(), ModelStop.END)

    private fun tool(name: String, args: String) = ModelReply(null, listOf(ToolCall("c-$name", name, args)), ModelStop.TOOL_CALLS)

    private val breadItem = """{"name":"Brood met kaas","amount":2,"unit":"serving","kcal":320,"proteinG":16,"carbsG":38,"fatG":10}"""

    // ------------------------------------------------------------------------------------------------ claim guard (A8)

    @Test
    fun `a claim without a card gets exactly one more round with the fixed instruction and the second answer is stored`() {
        val f = fixture { _, n -> if (n == 1) text(claim) else text(plain) }

        val turn = f.chat.send(TEST_USER, "ik heb een knieklacht", null)

        assertThat(f.model.requests).hasSize(2)
        val second = f.model.requests[1].messages
        assertThat(second.takeLast(2)).containsExactly(ModelMessage.Assistant(claim), ModelMessage.User(ChatPrompts.CLAIM_CORRECTION))
        assertThat(ChatPrompts.CLAIM_CORRECTION).isEqualTo("You said you changed or prepared something, but no card was prepared. Call the tool now, or answer again without claiming a change.")
        assertThat(turn.reply.text).isEqualTo(plain)
    }

    @Test
    fun `the corrective round may call the tool, and then the card is there`() {
        val f = fixture { _, n ->
            when (n) {
                1 -> text(claim)
                2 -> tool("update_profile", """{"field":"notes","value":"knieklacht"}""")
                else -> text("Ik heb het klaargezet, tik op de kaart.")
            }
        }

        val turn = f.chat.send(TEST_USER, "ik heb een knieklacht", null)

        assertThat(f.model.requests).hasSize(3)
        assertThat(turn.extras.actions.map { it.kind }).containsExactly("PROFILE")
        assertThat(turn.reply.text).isEqualTo("Ik heb het klaargezet, tik op de kaart.")
    }

    @Test
    fun `a second claim gets no third round and never reaches the person, the neutral sentence is shown when nothing else is left`() {
        val f = fixture { _, _ -> text(claim) }

        val turn = f.chat.send(TEST_USER, "x", null)

        assertThat(f.model.requests).hasSize(2)
        assertThat(turn.reply.text).isEqualTo(Words.chatNoClaim("nl"))
        assertThat(ChatPrompts.claimsChange(turn.reply.text)).isFalse()
    }

    @Test
    fun `a second claim loses only the claiming sentences`() {
        val f = fixture { _, _ -> text("Dat klinkt als een fijne avond.\nIk sla meteen op dat je op dinsdag basketbalt. Wil je ook nog een rustdag?") }

        val turn = f.chat.send(TEST_USER, "x", null)

        assertThat(turn.reply.text).isEqualTo("Dat klinkt als een fijne avond.\nWil je ook nog een rustdag?")
    }

    @Test
    fun `an English reply that still claims is cleaned with the English neutral sentence`() {
        val f = fixture(CoachProfile(language = "en")) { _, _ -> text("I have saved your wishes. I'm adding it to your profile.") }

        val turn = f.chat.send(TEST_USER, "x", null)

        assertThat(turn.reply.text).isEqualTo(Words.chatNoClaim("en"))
    }

    @Test
    fun `a text that claims nothing triggers no extra round`() {
        val f = fixture { _, _ -> text(plain) }

        f.chat.send(TEST_USER, "x", null)

        assertThat(f.model.requests).hasSize(1)
    }

    @Test
    fun `a turn with a card triggers no extra round even when the text says prepared or saved`() {
        val f = fixture { _, n -> if (n == 1) tool("log_food", """{"slot":"BREAKFAST","items":[$breadItem]}""") else text("Ik heb het klaargezet en opgeslagen.") }

        val turn = f.chat.send(TEST_USER, "ontbijt", null)

        assertThat(f.model.requests).hasSize(2)
        assertThat(turn.extras.actions).hasSize(1)
    }

    @Test
    fun `the claim words of both languages are recognised, other words are not`() {
        listOf("bijgewerkt", "Opgeslagen", "toegevoegd", "genoteerd", "aangepast", "ingesteld", "klaargezet", "gelogd")
            .forEach {
                assertThat(ChatPrompts.claimsChange("Ik heb je notitie $it.")).describedAs(it).isTrue()
                assertThat(ChatPrompts.claimsChange("Heb ik dat al $it?")).describedAs("heb ik $it").isTrue()
            }
        listOf("updated", "saved", "added", "noted", "changed", "set up", "Prepared", "logged").forEach {
            assertThat(ChatPrompts.claimsChange("I have $it your profile.")).describedAs("I have $it").isTrue()
            assertThat(ChatPrompts.claimsChange("I've $it it.")).describedAs("I've $it").isTrue()
            assertThat(ChatPrompts.claimsChange("Good. I $it it for you.")).describedAs("I $it").isTrue()
        }
        assertThat(ChatPrompts.claimsChange(plain)).isFalse()
        assertThat(ChatPrompts.claimsChange("Wil je dat ik het opsla?")).isFalse()
    }

    @Test
    fun `sentences about the person or the data are no claim`() {
        listOf(
            "Je hebt vandaag al 1.430 kcal gelogd.", "Je gewicht is aangepast door Garmin.", "Dat is added sugar.", "Has your schedule changed?",
            "Ik zie dat je ontbijt gelogd is. Ik kijk even mee.", "You logged 2 workouts.",
        ).forEach { assertThat(ChatPrompts.claimsChange(it)).describedAs(it).isFalse() }
        // One sentence only: the verb in a later sentence does not belong to "ik heb".
        assertThat(ChatPrompts.claimsChange("Ik heb gekeken. Je gewicht is aangepast door Garmin.")).isFalse()
        assertThat(ChatPrompts.hasStrippableClaim("Ik heb gekeken. Je gewicht is aangepast.")).isFalse()
    }

    @Test
    fun `a sentence about the data gets no extra round`() {
        val f = fixture { _, _ -> text("Je hebt vandaag al 1.430 kcal gelogd.") }

        f.chat.send(TEST_USER, "hoeveel at ik", null)

        assertThat(f.model.requests).hasSize(1)
    }

    @Test
    fun `no corrective round on the last allowed round`() {
        // Rounds 0..4 call a read tool; the answer of round 5 (MAX_TOOL_ROUNDS - 1) claims but is stored as it is.
        val f = fixture { _, n -> if (n <= 5) tool("get_status", "{}") else text(claim) }

        val turn = f.chat.send(TEST_USER, "x", null)

        assertThat(f.model.requests).hasSize(6)
        assertThat(turn.reply.text).isEqualTo(Words.chatNoClaim("nl"))
    }

    @Test
    fun `a failing corrective round stores the first answer instead of failing the turn, busy or not`() {
        for (failure in listOf<dev.opencoach.core.shared.ModelException>(
            dev.opencoach.core.shared.ModelException.Unavailable("down"), dev.opencoach.core.shared.ModelException.Busy("busy"),
        )) {
            val f = fixture { _, n -> if (n == 1) text(claim) else throw failure }

            val turn = f.chat.send(TEST_USER, "x", null)

            assertThat(f.model.requests).hasSize(2)
            assertThat(turn.reply.text).describedAs(failure.javaClass.simpleName).isEqualTo(Words.chatNoClaim("nl"))
        }
    }

    @Test
    fun `the opening never gets a corrective round`() {
        val f = fixture { _, _ -> text("Hoi! Ik heb je profiel alvast ingesteld.") }

        f.chat.open(TEST_USER, null)

        assertThat(f.model.requests).hasSize(1)
    }

    // ------------------------------------------------------------------------------------------------ set_fixed_meal (A9)

    @Test
    fun `set_fixed_meal prepares one FIXED_MEAL card with every day as the default and stores nothing in the profile`() {
        val f = fixture { _, n -> if (n == 1) tool("set_fixed_meal", """{"slot":"breakfast","name":"Boterham met kaas","items":[$breadItem]}""") else text("Ik heb het klaargezet.") }

        val turn = f.chat.send(TEST_USER, "ik eet elke dag een boterham met kaas", null)

        val payload = f.actions.of(TEST_USER).single().payload as FixedMealPayload
        assertThat(payload).matches { it.slot == MealSlot.BREAKFAST && it.name == "Boterham met kaas" && it.weekdays == DayOfWeek.entries && it.items.single().kcal == 320.0 }
        assertThat(turn.extras.actions.single()).matches { it.kind == "FIXED_MEAL" && it.status == "OPEN" && it.title == "Vaste maaltijd instellen · ontbijt, elke dag" }
        assertThat(f.model.requests).describedAs("a card was prepared, so no corrective round").hasSize(2)
    }

    @Test
    fun `set_fixed_meal takes the given weekdays, and an invalid item, weekday or an empty list is an error with no card`() {
        val f = fixture { _, n ->
            if (n == 1) {
                ModelReply(
                    null,
                    listOf(
                        ToolCall("a", "set_fixed_meal", """{"slot":"LUNCH","name":"Soep","weekdays":["monday","FRIDAY"],"items":[$breadItem]}"""),
                        ToolCall("b", "set_fixed_meal", """{"slot":"DINNER","name":"Kapot","items":[$breadItem,{"name":"Te veel","amount":1,"unit":"serving","kcal":9000}]}"""),
                        ToolCall("c", "set_fixed_meal", """{"slot":"DINNER","name":"Dag","weekdays":["FUNDAY"],"items":[$breadItem]}"""),
                        ToolCall("d", "set_fixed_meal", """{"slot":"SNACK","name":"Leeg","items":[]}"""),
                        ToolCall("e", "set_fixed_meal", """{"slot":"SNACK","name":"Geen dagen","weekdays":[],"items":[$breadItem]}"""),
                    ),
                    ModelStop.TOOL_CALLS,
                )
            } else {
                text(plain)
            }
        }

        f.chat.send(TEST_USER, "x", null)

        val results = f.model.requests[1].messages.filterIsInstance<ModelMessage.ToolResult>()
        assertThat(results.map { it.isError }).containsExactly(false, true, true, true, true)
        assertThat((f.actions.of(TEST_USER).single().payload as FixedMealPayload).weekdays).containsExactly(DayOfWeek.MONDAY, DayOfWeek.FRIDAY)
    }

    // ------------------------------------------------------------------------------------------------ one item per food (ADR 0022 F21.2)

    @Test
    fun `set_fixed_meal without macros on an item above zero kcal is MACROS_REQUIRED and the retry with macros prepares the card`() {
        val bare = """{"slot":"BREAKFAST","name":"Ontbijt","items":[{"name":"Magere kwark","amount":300,"unit":"g","kcal":180},{"name":"Zwarte koffie","amount":200,"unit":"ml","kcal":2}]}"""
        val full = """{"slot":"BREAKFAST","name":"Ontbijt","items":[{"name":"Magere kwark","amount":300,"unit":"g","kcal":180,"proteinG":30,"carbsG":12,"fatG":1},{"name":"Zwarte koffie","amount":200,"unit":"ml","kcal":2}]}"""
        val f = fixture { _, n ->
            when (n) {
                1 -> tool("set_fixed_meal", bare)
                2 -> tool("set_fixed_meal", full)
                else -> text("Ik heb het klaargezet.")
            }
        }

        f.chat.send(TEST_USER, "elke dag kwark en koffie", null)

        val first = f.model.requests[1].messages.filterIsInstance<ModelMessage.ToolResult>().single()
        assertThat(first.isError).isTrue()
        assertThat(first.json).contains("MACROS_REQUIRED").contains("Magere kwark").doesNotContain("Zwarte koffie").contains("set_fixed_meal")
        val payload = f.actions.of(TEST_USER).single().payload as FixedMealPayload
        assertThat(payload.items.map { it.proteinG }).containsExactly(30.0, null)
    }

    @Test
    fun `after the second MACROS_REQUIRED in a turn set_fixed_meal accepts kcal only`() {
        val bare = """{"slot":"BREAKFAST","name":"Ontbijt","items":[{"name":"Magere kwark","amount":300,"unit":"g","kcal":180}]}"""
        val f = fixture { _, n -> if (n <= 3) ModelReply(null, listOf(ToolCall("c$n", "set_fixed_meal", bare)), ModelStop.TOOL_CALLS) else text("Ik heb het klaargezet.") }

        f.chat.send(TEST_USER, "elke dag kwark", null)

        val results = f.model.requests.last().messages.filterIsInstance<ModelMessage.ToolResult>()
        assertThat(results.map { it.isError }).containsExactly(true, true, false)
        val payload = f.actions.of(TEST_USER).single().payload as FixedMealPayload
        assertThat(payload.items.single()).matches { it.kcal == 180.0 && it.proteinG == null }
    }

    @Test
    fun `an item name that joins foods with a plus is SPLIT_ITEMS for both log_food and set_fixed_meal, and the meal name may join them`() {
        val joined = """{"name":"Kwark + banaan","amount":400,"unit":"g","kcal":250,"proteinG":30,"carbsG":25,"fatG":1}"""
        val f = fixture { _, n ->
            if (n == 1) {
                ModelReply(
                    null,
                    listOf(
                        ToolCall("a", "log_food", """{"slot":"BREAKFAST","items":[$joined]}"""),
                        ToolCall("b", "set_fixed_meal", """{"slot":"BREAKFAST","name":"Kwark + banaan","items":[$joined]}"""),
                        ToolCall("c", "set_fixed_meal", """{"slot":"BREAKFAST","name":"Kwark + banaan","items":[$breadItem]}"""),
                    ),
                    ModelStop.TOOL_CALLS,
                )
            } else {
                text(plain)
            }
        }

        f.chat.send(TEST_USER, "kwark en banaan", null)

        val results = f.model.requests[1].messages.filterIsInstance<ModelMessage.ToolResult>()
        assertThat(results.map { it.isError }).containsExactly(true, true, false)
        assertThat(results[0].json).contains("SPLIT_ITEMS").contains("one item per food")
        assertThat(results[1].json).contains("SPLIT_ITEMS")
        assertThat((f.actions.of(TEST_USER).single().payload as FixedMealPayload).name).isEqualTo("Kwark + banaan")
    }

    @Test
    fun `the tool descriptions tell the model to give one item per food with macros`() {
        val fixed = ChatTools.SPECS.single { it.name == "set_fixed_meal" }.description
        assertThat(fixed).contains("SPLIT_ITEMS").contains("REQUIRED")
        assertThat(ChatTools.SPECS.single { it.name == "log_food" }.description).contains("SPLIT_ITEMS")
    }

    @Test
    fun `in the opening set_fixed_meal prepares nothing`() {
        val f = fixture { _, n -> if (n == 1) tool("set_fixed_meal", """{"slot":"LUNCH","name":"Soep","items":[$breadItem]}""") else text("Hoi! Wat is je doel?") }

        f.chat.open(TEST_USER, null)

        assertThat(f.actions.rows).isEmpty()
        assertThat(f.model.requests[1].messages.filterIsInstance<ModelMessage.ToolResult>().single().json).contains("NOTHING_TO_PREPARE")
    }

    @Test
    fun `get_week and get_day hide plan meals in slots a fixed meal fills, from its since date`() {
        val dinner = FixedMeal("fm", MealSlot.DINNER, "Soep", DayOfWeek.entries, listOf(EstimatedItem("Soep", 1.0, FoodUnit.SERVING, 300.0, null, null, null)), since = day(1))
        val f = fixture(CoachProfile(mealSlots = listOf(MealSlot.DINNER), fixedMeals = listOf(dinner))) { _, n ->
            if (n == 1) {
                ModelReply(null, listOf(ToolCall("w", "get_week", "{}"), ToolCall("d0", "get_day", """{"date":"${day(0)}"}"""), ToolCall("d1", "get_day", """{"date":"${day(1)}"}""")), ModelStop.TOOL_CALLS)
            } else {
                text(plain)
            }
        }
        val id = f.world.plans.createGenerating(TEST_USER, WEEK, f.world.clock.now)!!
        val meal = { d: Int -> PlanMeal(date = day(d), slot = MealSlot.DINNER, recipeId = "r-soup", recipeName = "Linzensoep", kcalPerServing = 420.0, servings = 2) }
        f.world.plans.complete(TEST_USER, id, content(meals = listOf(meal(0), meal(1))), f.world.clock.now)
        f.world.plans.accept(TEST_USER, id, f.world.clock.now)

        f.chat.send(TEST_USER, "wat eet ik", null)

        val results = f.model.requests[1].messages.filterIsInstance<ModelMessage.ToolResult>().associate { it.callId to it.json }
        assertThat(results.getValue("d0")).describedAs("before since: the real plan meal").contains("Linzensoep")
        assertThat(results.getValue("d1")).describedAs("from since: hidden").doesNotContain("Linzensoep")
        assertThat(results.getValue("w").split("Linzensoep")).describedAs("get_week shows it once, on day 0 only").hasSize(2)
    }

    @Test
    fun `the tool list names set_fixed_meal and the prompt explains it`() {
        assertThat(ChatTools.SPECS.map { it.name }).contains("set_fixed_meal")
    }
}
