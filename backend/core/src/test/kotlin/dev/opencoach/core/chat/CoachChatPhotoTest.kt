package dev.opencoach.core.chat

import dev.opencoach.core.TEST_USER
import dev.opencoach.core.coach.FakeLanguageModel
import dev.opencoach.core.coach.FoodLogPayload
import dev.opencoach.core.shared.ModelException
import dev.opencoach.core.shared.ModelImage
import dev.opencoach.core.shared.ModelMessage
import dev.opencoach.core.shared.ModelReply
import dev.opencoach.core.shared.ModelRequest
import dev.opencoach.core.shared.ModelStop
import dev.opencoach.core.shared.ToolCall
import dev.opencoach.core.food.FakeFoodRepository
import dev.opencoach.core.food.FoodProduct
import dev.opencoach.core.food.FoodProductService
import dev.opencoach.core.food.FoodUnit
import dev.opencoach.core.food.FoodSourceException
import dev.opencoach.core.food.Per100
import dev.opencoach.core.model.RawJson
import dev.opencoach.core.chat.port.CoachMessage
import dev.opencoach.core.food.port.FoodProductSource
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

/** ADR 0029 sections 2 to 5 through the chat turn: the model sees the image in that turn only, the history keeps a marker, the food rule applies. */
class CoachChatPhotoTest {
    private val monday = day(0)
    private val photo = ModelImage("image/png", byteArrayOf(9, 8, 7, 6, 5, 4))

    private class Source : FoodProductSource {
        val calls = mutableListOf<String>()
        val found = FoodProduct("8710000000017", "Pindakaas", "Calvé", Per100(600.0, 25.0, 12.0, 50.0), 15.0, "1 portie (15 g)", FoodUnit.GRAM, RawJson("{}"))
        var unknown = false
        override fun product(code: String): FoodProduct {
            calls += "product:$code"
            if (unknown) throw FoodSourceException(FoodSourceException.Kind.NOT_FOUND)
            return found
        }

        override fun search(query: String): List<FoodProduct> {
            calls += "search:$query"
            return if (unknown) emptyList() else listOf(found)
        }
    }

    private class Fixture(val world: PlannerWorld, val model: FakeLanguageModel, val messages: FakeCoachMessages, val chat: CoachChatService, val actions: FakeCoachActions, val source: Source)

    private fun fixture(withProducts: Boolean = true, dailyLimit: Int = 40, script: (ModelRequest, Int) -> ModelReply): Fixture {
        val model = FakeLanguageModel(script = script)
        val world = PlannerWorld(model = model)
        world.clock.now = instantAt(monday, "08:00")
        world.sig.current = signals(today = monday)
        world.enable(CoachProfile())
        val messages = FakeCoachMessages()
        val actions = FakeCoachActions()
        val source = Source()
        val products = if (withProducts) FoodProductService(FakeFoodRepository(), source, world.clock) else null
        val store = FakeChatTurnStore(world.plans, world.profiles, messages, actions)
        val chat = CoachChatService(
            world.plans, world.profiles, messages, store, actions, world.contexts, world.sig, FakeReads(), world.models, world.clock, ZONE, dailyLimit, products = products,
        )
        return Fixture(world, model, messages, chat, actions, source)
    }

    private fun answer(text: String) = ModelReply(text, emptyList(), ModelStop.END)

    private fun tool(name: String, args: String) = ModelReply(null, listOf(ToolCall("c-$name", name, args)), ModelStop.TOOL_CALLS)

    @Test
    fun `the model sees the image and the marked text in that turn, with the photo rule in the system prompt`() {
        val f = fixture { _, _ -> answer("Ziet er lekker uit.") }

        f.chat.send(TEST_USER, " wat is dit? ", "nl", photo)

        val request = f.model.requests.single()
        assertThat(request.messages.last()).isEqualTo(ModelMessage.User("[foto] wat is dit?", listOf(photo)))
        assertThat(request.system).contains(ChatPrompts.PHOTO_RULE).contains("search_food_products").contains("ONE question")
    }

    @Test
    fun `the stored user message is the marker plus the text, in the language of the turn, and flags photo`() {
        val f = fixture { _, _ -> answer("ok") }

        f.chat.send(TEST_USER, "mijn lunch", "nl", photo)
        f.chat.send(TEST_USER, "my snack", "en", photo)
        f.chat.send(TEST_USER, "", "en", photo)
        f.chat.send(TEST_USER, "[foto] zelf getypt", "nl") // typed by hand without a photo: the text is as typed

        val users = f.messages.rows.map { it.second }.filter { it.role == dev.opencoach.core.chat.port.ChatRole.USER }
        assertThat(users.map { it.text }).containsExactly("[foto] mijn lunch", "[photo] my snack", "[photo]", "[foto] zelf getypt")
        assertThat(users.take(3).map { it.photo }).containsOnly(true)
        assertThat(CoachMessage.photoMarker("nl", "")).isEqualTo("[foto]")
    }

    @Test
    fun `no image bytes reach the store or the history of the next turn`() {
        val f = fixture { _, _ -> answer("ok") }
        f.chat.send(TEST_USER, "kijk", "nl", photo)

        f.chat.send(TEST_USER, "en nu?", "nl")

        val second = f.model.requests[1].messages
        assertThat(second.filterIsInstance<ModelMessage.User>().flatMap { it.images }).isEmpty()
        assertThat(second.filterIsInstance<ModelMessage.User>().first().text).isEqualTo("[foto] kijk")
        assertThat(f.messages.rows.map { it.second.text }.joinToString()).doesNotContain("9, 8, 7")
        assertThat(f.chat.history(TEST_USER, null, 10).messages.first().photo).isTrue()
    }

    @Test
    fun `a message needs text or a photo`() {
        val f = fixture { _, _ -> answer("ok") }

        assertThatThrownBy { f.chat.send(TEST_USER, "  ", "nl") }.isInstanceOf(ChatException::class.java)
            .extracting { (it as ChatException).error }.isEqualTo(ChatError.INVALID_MESSAGE)
        assertThat(f.model.requests).isEmpty()
        f.chat.send(TEST_USER, "", "nl", photo) // a photo alone is a message
        assertThat(f.model.requests).hasSize(1)
    }

    @Test
    fun `a text turn has no photo rule, and the turn without a photo is unchanged`() {
        val f = fixture { _, _ -> answer("ok") }

        f.chat.send(TEST_USER, "hoi", "nl")

        assertThat(f.model.requests.single().system).doesNotContain(ChatPrompts.PHOTO_RULE)
        assertThat(f.model.requests.single().messages.last()).isEqualTo(ModelMessage.User("hoi"))
    }

    @Test
    fun `a photo of a jar goes through search_food_products with the label text and ends in a FOOD_LOG card with macros`() {
        val f = fixture { _, n ->
            when (n) {
                1 -> tool("search_food_products", """{"query":"Calvé pindakaas"}""")
                2 -> tool(
                    "log_food",
                    """{"slot":"breakfast","items":[{"name":"Calvé Pindakaas","amount":15,"unit":"g","kcal":90,"proteinG":3.75,"carbsG":1.8,"fatG":7.5}]}""",
                )
                else -> answer("Een boterham met pindakaas, ~15 g: 90 kcal. Dit is een gebruikelijke portie.")
            }
        }

        val turn = f.chat.send(TEST_USER, "", "nl", photo)

        assertThat(f.source.calls).containsExactly("search:Calvé pindakaas")
        val result = f.model.requests[1].messages.filterIsInstance<ModelMessage.ToolResult>().single()
        assertThat(result.json).contains("8710000000017").contains("\"kcal\":600")
        val payload = f.actions.of(TEST_USER).single().payload as FoodLogPayload
        assertThat(payload.items.single()).matches { it.proteinG == 3.75 && it.carbsG == 1.8 && it.fatG == 7.5 }
        assertThat(turn.extras.actions.single().kind).isEqualTo("FOOD_LOG")
        // the image stays in the user message of every round of the turn, and the product search carries only the text of the tool call
        assertThat(f.model.requests.all { r -> r.messages.filterIsInstance<ModelMessage.User>().last { it.images.isNotEmpty() }.images == listOf(photo) }).isTrue()
    }

    @Test
    fun `the product tool is offered only in a turn with a photo, and only when the chat has Open Food Facts`() {
        val with = fixture { _, _ -> answer("ok") }
        val without = fixture(withProducts = false) { _, _ -> answer("ok") }

        with.chat.send(TEST_USER, "hoi", "nl")
        with.chat.send(TEST_USER, "kijk", "nl", photo)
        without.chat.send(TEST_USER, "kijk", "nl", photo)

        assertThat(with.model.requests[0].tools.map { it.name }).describedAs("text turn").doesNotContain("search_food_products")
        assertThat(with.model.requests[1].tools.map { it.name }).describedAs("photo turn").contains("search_food_products")
        assertThat(without.model.requests.single().tools.map { it.name }).doesNotContain("search_food_products")
    }

    @Test
    fun `at most 3 product searches per turn, the fourth is an error result and OFF is not asked`() {
        val f = fixture { _, n -> if (n <= 4) tool("search_food_products", """{"query":"Calvé pindakaas $n"}""") else answer("ok") }

        f.chat.send(TEST_USER, "", "nl", photo)

        assertThat(f.source.calls).hasSize(3)
        val fourth = f.model.requests[4].messages.filterIsInstance<ModelMessage.ToolResult>().last()
        assertThat(fourth.isError).isTrue()
        assertThat(fourth.json).contains("TOO_MANY_SEARCHES")
    }

    @Test
    fun `a query that is not a barcode or a short product text is a tool error and OFF is not asked`() {
        val bad = listOf(
            "ab", "x".repeat(81), "mijn adres is Straat 1 <script>", "naam: Jan; tel: 06-12345678 en dan nog een lange zin met dubbele punt:", "line\nbreak",
            "8710000000011", // a barcode with a wrong check digit
            "123456", // a number that is not EAN-8/12/13
        )
        for (query in bad) {
            val f = fixture { _, n -> if (n == 1) tool("search_food_products", """{"query":${dev.opencoach.core.json.MiniJson.quote(query)}}""") else answer("ok") }

            f.chat.send(TEST_USER, "", "nl", photo)

            val result = f.model.requests[1].messages.filterIsInstance<ModelMessage.ToolResult>().single()
            assertThat(result.isError).describedAs(query).isTrue()
            assertThat(result.json).describedAs(query).contains("INVALID_QUERY")
            assertThat(f.source.calls).describedAs(query).isEmpty()
        }
    }

    @Test
    fun `a valid barcode and a plain brand and product text go to OFF`() {
        val f = fixture { _, n ->
            when (n) {
                1 -> tool("search_food_products", """{"query":"8710000000017"}""")
                2 -> tool("search_food_products", """{"query":"Calvé Pindakaas, 350 g"}""")
                else -> answer("ok")
            }
        }

        f.chat.send(TEST_USER, "", "nl", photo)

        assertThat(f.source.calls).containsExactly("product:8710000000017", "search:Calvé Pindakaas, 350 g")
    }

    @Test
    fun `a model that cannot read images is PHOTO_UNSUPPORTED before any call, and nothing is stored`() {
        val f = fixture { _, _ -> answer("ok") }
        f.model.acceptsImages = false

        assertThatThrownBy { f.chat.send(TEST_USER, "kijk", "nl", photo) }.isInstanceOf(ChatException::class.java)
            .extracting { (it as ChatException).error }.isEqualTo(ChatError.PHOTO_UNSUPPORTED)
        assertThat(f.model.requests).isEmpty()
        assertThat(f.messages.rows).isEmpty()
        assertThat(f.chat.send(TEST_USER, "tekst werkt nog", "nl").reply.text).isEqualTo("ok")
    }

    @Test
    fun `an ImagesUnsupported from the model during the turn is PHOTO_UNSUPPORTED and stores nothing`() {
        val f = fixture { _, _ -> throw ModelException.ImagesUnsupported() }

        assertThatThrownBy { f.chat.send(TEST_USER, "kijk", "nl", photo) }.isInstanceOf(ChatException::class.java)
            .extracting { (it as ChatException).error }.isEqualTo(ChatError.PHOTO_UNSUPPORTED)
        assertThat(f.messages.rows).isEmpty()
    }

    @Test
    fun `a photo turn counts toward the daily limit of questions`() {
        val f = fixture(dailyLimit = 1) { _, _ -> answer("ok") }
        f.chat.send(TEST_USER, "", "nl", photo)

        assertThatThrownBy { f.chat.send(TEST_USER, "", "nl", photo) }.isInstanceOf(ChatException::class.java)
            .extracting { (it as ChatException).error }.isEqualTo(ChatError.COACH_DAILY_LIMIT)
    }

    @Test
    fun `an unknown product is an empty result, not an error, for a text search and for a barcode`() {
        val f = fixture { _, n ->
            when (n) {
                1 -> tool("search_food_products", """{"query":"Zelfgemaakt Pindakaas"}""")
                2 -> tool("search_food_products", """{"query":"8710000000017"}""")
                else -> answer("Ik schat het zelf: ~90 kcal.")
            }
        }
        f.source.unknown = true

        val turn = f.chat.send(TEST_USER, "", "nl", photo)

        assertThat(f.source.calls).containsExactly("search:Zelfgemaakt Pindakaas", "product:8710000000017")
        val results = f.model.requests[2].messages.filterIsInstance<ModelMessage.ToolResult>()
        assertThat(results).hasSize(2)
        assertThat(results.map { it.isError }).containsOnly(false)
        assertThat(results.map { it.json }).containsOnly("""{"products":[]}""")
        assertThat(turn.reply.text).isEqualTo("Ik schat het zelf: ~90 kcal.")
    }
}
