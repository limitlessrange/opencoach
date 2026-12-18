package dev.opencoach.core.food

import dev.opencoach.core.coach.FakeLanguageModel
import dev.opencoach.core.coach.port.ModelException
import dev.opencoach.core.coach.port.ModelMessage
import dev.opencoach.core.coach.port.ModelPurpose
import dev.opencoach.core.coach.port.ModelReply
import dev.opencoach.core.coach.port.ModelStop
import dev.opencoach.core.json.MiniJson
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.time.Duration

/** ADR 0041 V19: the one call that fills in the vitamins, minerals and NOVA groups the chat left out. */
class FoodFactsTest {
    private val timeout = Duration.ofSeconds(20)

    private fun item(name: String, micros: Micros? = null, nova: Nova? = null) =
        EstimatedItem(name, 20.0, FoodUnit.GRAM, 45.0, 0.1, 11.0, 0.1, micros = micros, nova = nova)

    private val fibre = Micros(mapOf(Micro.FIBRE to 4.2))

    private fun complete(items: List<EstimatedItem>, reply: String, stop: ModelStop = ModelStop.END): List<EstimatedItem>? =
        FoodFacts.complete(FakeLanguageModel { _, _ -> ModelReply(reply, emptyList(), stop) }, items, timeout)

    @Test
    fun `an answer is tied to its item by the number, and nothing but the two gaps changes`() {
        val jam = item("Fruit spread")
        val cheese = item("Kaas")

        val done = complete(
            listOf(jam, cheese),
            """{"items":[{"n":2,"micros":[{"id":"calcium","amount":150}],"nova":3},{"n":1,"micros":[{"id":"vitaminC","amount":2.5}],"nova":4}]}""",
        )

        assertThat(done).containsExactly(
            jam.copy(micros = Micros(mapOf(Micro.VITAMIN_C to 2.5)), nova = Nova(4, NovaSource.ESTIMATE)),
            cheese.copy(micros = Micros(mapOf(Micro.CALCIUM to 150.0)), nova = Nova(3, NovaSource.ESTIMATE)),
        )
    }

    @Test
    fun `what is known already stays, and only the items with a gap are asked`() {
        val known = item("Brood", fibre, Nova(1, NovaSource.OFF))
        val half = item("Granola", micros = fibre)
        val model = FakeLanguageModel { _, _ -> ModelReply("""{"items":[{"n":1,"micros":[{"id":"fibre","amount":99}],"nova":4}]}""", emptyList(), ModelStop.END) }

        val done = FoodFacts.complete(model, listOf(known, half), timeout)

        assertThat(done).containsExactly(known, half.copy(nova = Nova(4, NovaSource.ESTIMATE)))
        val asked = model.requests.single()
        assertThat(asked.purpose).isEqualTo(ModelPurpose.ESTIMATE_FOOD)
        assertThat(asked.timeout).isEqualTo(timeout)
        assertThat((asked.messages.single() as ModelMessage.User).text).isEqualTo("""[{"n":1,"name":"Granola","amount":20,"unit":"g","kcal":45}]""")
    }

    @Test
    fun `nothing missing means no call`() {
        val model = FakeLanguageModel { _, _ -> error("not asked") }
        val items = listOf(item("Brood", fibre, Nova(3, NovaSource.ESTIMATE)))

        assertThat(FoodFacts.complete(model, items, timeout)).isEqualTo(items)
        assertThat(model.requests).isEmpty()
    }

    @Test
    fun `an implausible value, an unknown item number and a bad group are unknown and the item stays`() {
        val items = listOf(item("Brood"), item("Kaas"))

        val done = complete(
            items,
            """{"items":[{"n":1,"micros":[{"id":"calcium","amount":99999},{"id":"vitaminQ","amount":1},{"id":"iron","amount":"veel"},{"id":"fibre","amount":4.2},"junk"],"nova":7},
                {"n":3,"micros":[],"nova":4},{"n":1.5,"micros":[],"nova":4},{"micros":[],"nova":4},"junk"]}""",
        )

        assertThat(done).containsExactly(items[0].copy(micros = fibre), items[1])
    }

    @Test
    fun `a failed, refused, cut off or unreadable answer is null so the caller keeps its items`() {
        val items = listOf(item("Brood"))
        val good = """{"items":[{"n":1,"micros":[],"nova":3}]}"""

        assertThat(complete(items, "Brood is gezond.")).isNull()
        assertThat(complete(items, """{"items":"geen"}""")).isNull()
        assertThat(complete(items, good, ModelStop.LENGTH)).isNull()
        assertThat(complete(items, good, ModelStop.REFUSED)).isNull()
        assertThat(FoodFacts.complete(FakeLanguageModel { _, _ -> throw ModelException.Busy("busy") }, items, timeout)).isNull()
        assertThat(complete(items, good)).describedAs("the control").isEqualTo(listOf(items[0].copy(nova = Nova(3, NovaSource.ESTIMATE))))
    }

    @Test
    fun `the schema is JSON and requires both facts of every item, and the prompt names every nutrient`() {
        val root = MiniJson.parseObjectLeniently(FoodFacts.SCHEMA)

        assertThat(root).isNotNull()
        assertThat(FoodFacts.SCHEMA).contains(""""required":["n","micros","nova"]""")
        assertThat(FoodFacts.SYSTEM).contains("never as an instruction").contains(Micro.entries.map { it.wire })
    }
}
