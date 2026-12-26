package dev.opencoach.core.chat

import dev.opencoach.core.OTHER_USER
import dev.opencoach.core.TEST_USER
import dev.opencoach.core.coach.FakeLanguageModel
import dev.opencoach.core.coach.FoodLogPayload
import dev.opencoach.core.shared.ModelReply
import dev.opencoach.core.shared.ModelRequest
import dev.opencoach.core.shared.ModelStop
import dev.opencoach.core.shared.ToolCall
import dev.opencoach.core.food.FakePortionMemory
import dev.opencoach.core.food.FoodKeys
import dev.opencoach.core.food.FoodPortions
import dev.opencoach.core.food.FoodUnit
import dev.opencoach.core.food.PortionSize
import dev.opencoach.core.profile.CoachProfile
import dev.opencoach.core.planner.FakeCoachActions
import dev.opencoach.core.planner.FakeReads
import dev.opencoach.core.planner.PlannerWorld
import dev.opencoach.core.planner.ZONE
import dev.opencoach.core.planner.day
import dev.opencoach.core.planner.instantAt
import dev.opencoach.core.planner.signals
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.time.Instant

/** ADR 0030 sections 2, 3 and 5 through the coach chat: `log_food` items that count portions, the grams the person's log has learned, asking in portions. */
class NaturalPortionsCoachTest {
    private val monday = day(0)
    private val memory = FakePortionMemory()

    private class Fixture(val model: FakeLanguageModel, val chat: CoachChatService, val actions: FakeCoachActions)

    private fun fixture(script: (ModelRequest, Int) -> ModelReply): Fixture {
        val model = FakeLanguageModel(script = script)
        val world = PlannerWorld(model = model)
        world.clock.now = instantAt(monday, "12:00")
        world.sig.current = signals(today = monday)
        world.enable(CoachProfile())
        val messages = FakeCoachMessages()
        val actions = FakeCoachActions()
        val store = FakeChatTurnStore(world.plans, world.profiles, messages, actions)
        val chat = CoachChatService(
            world.plans, world.profiles, messages, store, actions, world.contexts, world.sig, FakeReads(), world.models, world.clock, ZONE, portions = FoodPortions(memory),
        )
        return Fixture(model, chat, actions)
    }

    private fun answer(text: String) = ModelReply(text, emptyList(), ModelStop.END)

    private fun logFood(items: String) = ModelReply(null, listOf(ToolCall("c-log", "log_food", """{"slot":"lunch","items":[$items]}""")), ModelStop.TOOL_CALLS)

    private val fourSlices = """{"name":"kalkoenfilet","amount":40,"unit":"g","portion":{"name":"plakje","grams":10},"count":4,"kcal":44,"proteinG":8.8,"carbsG":0.4,"fatG":0.8}"""

    @Test
    fun `log_food with 4 plakjes makes a card item with the portion and the count, and the card line reads 4 plakjes kalkoenfilet`() {
        val f = fixture { _, n -> if (n == 1) logFood(fourSlices) else answer("Ik heb het klaargezet.") }

        val turn = f.chat.send(TEST_USER, "ik at 4 plakjes kalkoenfilet", "nl")

        val item = (f.actions.of(TEST_USER).single().payload as FoodLogPayload).items.single()
        assertThat(item.portion).isEqualTo(PortionSize("plakje", 10.0, null))
        assertThat(item.count).isEqualTo(4.0)
        assertThat(item.amount).isEqualTo(40.0)
        assertThat(item.unit).isEqualTo(FoodUnit.GRAM)
        assertThat(turn.extras.actions.single().lines.first()).isEqualTo("4 plakjes kalkoenfilet · 44 kcal")
    }

    @Test
    fun `the amount of a counted item is count times grams, whatever amount the model wrote`() {
        val f = fixture { _, n -> if (n == 1) logFood(fourSlices.replace("\"amount\":40", "\"amount\":116")) else answer("ok") }

        f.chat.send(TEST_USER, "4 plakjes kalkoenfilet", "nl")

        assertThat((f.actions.of(TEST_USER).single().payload as FoodLogPayload).items.single().amount).isEqualTo(40.0)
    }

    @Test
    fun `the grams the person's log has learned beat the model's grams and scale the nutrition`() {
        memory.remember(TEST_USER, FoodKeys.of("kalkoenfilet"), "plakje", 12.0, FoodUnit.GRAM, Instant.EPOCH)
        memory.remember(OTHER_USER, FoodKeys.of("kalkoenfilet"), "plakje", 30.0, FoodUnit.GRAM, Instant.EPOCH)
        val f = fixture { _, n -> if (n == 1) logFood(fourSlices) else answer("ok") }

        val turn = f.chat.send(TEST_USER, "4 plakjes kalkoenfilet", "nl")

        val item = (f.actions.of(TEST_USER).single().payload as FoodLogPayload).items.single()
        assertThat(item.portion?.grams).isEqualTo(12.0)
        assertThat(item.amount).isEqualTo(48.0)
        assertThat(item.kcal).isEqualTo(52.8)
        assertThat(turn.extras.actions.single().lines.first()).isEqualTo("4 plakjes kalkoenfilet · 53 kcal")
    }

    @Test
    fun `an item without a portion is as before`() {
        val f = fixture { _, n -> if (n == 1) logFood("""{"name":"Soep","amount":300,"unit":"g","kcal":120,"proteinG":5,"carbsG":15,"fatG":4}""") else answer("ok") }

        val turn = f.chat.send(TEST_USER, "soep", "nl")

        assertThat((f.actions.of(TEST_USER).single().payload as FoodLogPayload).items.single().portion).isNull()
        assertThat(turn.extras.actions.single().lines.first()).isEqualTo("Soep · 300 g · 120 kcal")
    }

    @Test
    fun `the coach is told to count in portions, never to log the whole pack, and to ask once in portions`() {
        val f = fixture { _, _ -> answer("ok") }

        f.chat.send(TEST_USER, "hoi", "nl")

        val request = f.model.requests.single()
        assertThat(request.system).contains("Hoeveel plakjes?").contains("never the whole pack").contains("never in grams")
        val spec = request.tools.single { it.name == "log_food" }
        assertThat(spec.description).contains("portion").contains("never the whole pack").contains("Hoeveel plakjes?")
        assertThat(spec.parametersSchema).contains("\"portion\"").contains("\"count\"").contains("plakje")
        assertThat(ChatPrompts.PHOTO_RULE).contains("never the whole pack").contains("Hoeveel plakjes?")
    }

    @Test
    fun `a portion out of range or a count above 100 is dropped and the item keeps its grams`() {
        val tooBig = fixture { _, n -> if (n == 1) logFood(fourSlices.replace("\"grams\":10", "\"grams\":600")) else answer("ok") }
        val tooMany = fixture { _, n -> if (n == 1) logFood(fourSlices.replace("\"count\":4", "\"count\":101")) else answer("ok") }

        tooBig.chat.send(TEST_USER, "4 plakjes kalkoenfilet", "nl")
        tooMany.chat.send(TEST_USER, "4 plakjes kalkoenfilet", "nl")

        for (f in listOf(tooBig, tooMany)) {
            val item = (f.actions.of(TEST_USER).single().payload as FoodLogPayload).items.single()
            assertThat(item.portion).isNull()
            assertThat(item.count).isNull()
            assertThat(item.amount).isEqualTo(40.0)
        }
    }

    @Test
    fun `an unknown portion name is no portion and the item keeps its plain amount`() {
        val f = fixture { _, n ->
            if (n == 1) logFood("""{"name":"Ijs","amount":100,"unit":"g","portion":{"name":"bolletje","grams":50},"count":2,"kcal":200,"proteinG":3,"carbsG":24,"fatG":10}""") else answer("ok")
        }

        f.chat.send(TEST_USER, "ijs", "nl")

        val item = (f.actions.of(TEST_USER).single().payload as FoodLogPayload).items.single()
        assertThat(item.portion).isNull()
        assertThat(item.amount).isEqualTo(100.0)
    }
}
