package dev.opencoach.core.food

import dev.opencoach.core.OTHER_USER
import dev.opencoach.core.TEST_USER
import dev.opencoach.core.coach.FakeLanguageModel
import dev.opencoach.core.coach.FakeLanguageModels
import dev.opencoach.core.coach.port.ModelException
import dev.opencoach.core.coach.port.ModelMessage
import dev.opencoach.core.coach.port.ModelPurpose
import dev.opencoach.core.coach.port.ModelReply
import dev.opencoach.core.coach.port.ModelStatus
import dev.opencoach.core.coach.port.ModelStop
import dev.opencoach.core.planner.CoachProfile
import dev.opencoach.core.planner.FakeProfiles
import dev.opencoach.core.planner.MutableTestClock
import dev.opencoach.core.planner.ZONE
import dev.opencoach.core.planner.clockAt
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import java.time.Duration

/** ADR 0022 F4: `FoodEstimateService`, with an in-memory model. The outcomes asserted are the ADR's section 7 table. */
class FoodEstimateServiceTest {
    private fun item(name: String = "Brood", amount: String = "70", unit: String = "g", kcal: String = "170", protein: String = "7", carbs: String = "30", fat: String = "2") =
        """{"name":${quote(name)},"amount":$amount,"unit":"$unit","kcal":$kcal,"protein":$protein,"carbs":$carbs,"fat":$fat}"""

    private fun quote(s: String) = dev.opencoach.core.json.MiniJson.quote(s)

    private fun reply(vararg items: String) = """{"items":[${items.joinToString(",")}]}"""

    private class World(
        val model: FakeLanguageModel,
        val clock: MutableTestClock = clockAt(),
        limit: Int = 30,
        enabled: Boolean = true,
        otherModel: FakeLanguageModel? = null,
    ) {
        val profiles = FakeProfiles().also {
            it.rows[TEST_USER] = CoachProfile(enabled = enabled)
            it.rows[OTHER_USER] = CoachProfile(enabled = true)
        }
        val service = FoodEstimateService(
            profiles, FakeLanguageModels(model, perUser = otherModel?.let { m -> mapOf(OTHER_USER to m) } ?: emptyMap()), EstimateLimits(), clock, ZONE, limit,
        )
    }

    private fun answering(text: String) = FakeLanguageModel.replying(text)

    private fun failsWith(error: EstimateError, block: () -> Unit) {
        assertThatThrownBy(block).isInstanceOf(EstimateException::class.java).extracting { (it as EstimateException).error }.isEqualTo(error)
    }

    // ------------------------------------------------------------------------------------------------ the reply

    @Test
    fun `a valid reply becomes items with their units and nothing dropped`() {
        val world = World(answering(reply(item(), item(name = "Melk", amount = "200", unit = "ml", kcal = "100", protein = "7", carbs = "10", fat = "4"), item(name = "Appel", amount = "1", unit = "serving", kcal = "52", protein = "null", carbs = "null", fat = "null"))))

        val estimate = world.service.estimate(TEST_USER, "  twee boterhammen, melk en een appel ", "nl")

        assertThat(estimate.dropped).isZero()
        assertThat(estimate.items).containsExactly(
            EstimatedItem("Brood", 70.0, FoodUnit.GRAM, 170.0, 7.0, 30.0, 2.0),
            EstimatedItem("Melk", 200.0, FoodUnit.MILLILITRE, 100.0, 7.0, 10.0, 4.0),
            EstimatedItem("Appel", 1.0, FoodUnit.SERVING, 52.0, null, null, null),
        )
    }

    @Test
    fun `every schema and shape names alcohol`() {
        // F27.4: both schemas require it (nullable) and both spelled-out shapes show it after fat, so a model without structured output still gets the key.
        for (schema in listOf(EstimatePrompts.SCHEMA, EstimatePrompts.PHOTO_SCHEMA)) {
            val root = dev.opencoach.core.json.MiniJson.parse(schema) as Map<*, *>
            val items = ((root["properties"] as Map<*, *>)["items"] as Map<*, *>)["items"] as Map<*, *>
            assertThat(items["required"] as List<*>).contains("alcohol")
            assertThat(((items["properties"] as Map<*, *>)["alcohol"] as Map<*, *>)["type"]).isEqualTo(listOf("number", "null"))
        }
        for (prompt in listOf(EstimatePrompts.system("nl"), EstimatePrompts.system("en"), EstimatePrompts.photoSystem("nl"), EstimatePrompts.photoSystem("en"))) {
            assertThat(prompt).contains("\"fat\": number or null, \"alcohol\": number or null")
        }
    }

    @Test
    fun `every prompt asks for alcohol grams`() {
        for (prompt in listOf(EstimatePrompts.system("nl"), EstimatePrompts.photoSystem("nl"))) assertThat(prompt).contains(EstimatePrompts.ALCOHOL_NL)
        for (prompt in listOf(EstimatePrompts.system("en"), EstimatePrompts.photoSystem("en"))) assertThat(prompt).contains(EstimatePrompts.ALCOHOL_EN)
        assertThat(EstimatePrompts.ALCOHOL_NL).startsWith("Bij een drank met alcohol geef je bij alcohol de grammen alcohol (een halve liter bier van 5 % is ongeveer 20 g)")
        assertThat(EstimatePrompts.ALCOHOL_EN).startsWith("For a drink with alcohol, put the grams of alcohol in alcohol (half a litre of 5 % beer is about 20 g)")
    }

    @Test
    fun `a beer keeps its carbs and its alcohol, a reply without the alcohol key still reads`() {
        val beer = """{"name":"Pils","amount":500,"unit":"ml","kcal":215,"protein":2.5,"carbs":18,"fat":0,"alcohol":19.7}"""
        val legacy = """{"name":"Pils","amount":500,"unit":"ml","kcal":215,"protein":2.5,"carbs":18,"fat":0}"""
        val kcalOnly = """{"name":"Pils","amount":500,"unit":"ml","kcal":215,"protein":2.5,"carbs":18,"fat":0,"alcohol":null}"""

        val estimate = World(answering(reply(beer, legacy, kcalOnly))).service.estimate(TEST_USER, "een pils", "nl")

        assertThat(estimate.items.first()).isEqualTo(EstimatedItem("Pils", 500.0, FoodUnit.MILLILITRE, 215.0, 2.5, 18.0, 0.0, alcoholG = 19.7))
        // Without any alcohol the macros do not balance (F16): kcal stays, macros and alcohol are unknown.
        assertThat(estimate.items.drop(1)).containsOnly(EstimatedItem("Pils", 500.0, FoodUnit.MILLILITRE, 215.0, null, null, null))
    }

    @Test
    fun `an item that breaks S1 is dropped and counted while the others stay`() {
        val world = World(
            answering(
                reply(
                    item(),
                    item(name = "Raar", kcal = "100", protein = "50", carbs = "50", fat = "50"), // 850 kcal of macros against 100
                    item(name = "Te veel", kcal = "3001", protein = "0", carbs = "0", fat = "0"),
                    item(name = "Niets", amount = "0"),
                    item(name = "Te groot", amount = "3001"),
                    item(name = "Te veel porties", amount = "21", unit = "serving"),
                    item(name = "Negatief", protein = "-1"),
                    item(name = "x".repeat(121)),
                ),
            ),
        )

        val estimate = world.service.estimate(TEST_USER, "een heleboel", "nl")

        assertThat(estimate.items.map { it.name }).containsExactly("Brood")
        assertThat(estimate.dropped).isEqualTo(7)
    }

    @Test
    fun `an item named wijn that fails S1 is dropped once and named (ADR 0022 F17 1)`() {
        val world = World(answering(reply(item(), item(name = "wijn", kcal = "100", protein = "50", carbs = "50", fat = "50"))))

        val estimate = world.service.estimate(TEST_USER, "brood en wijn", "nl")

        assertThat(estimate.dropped).isEqualTo(1)
        assertThat(estimate.droppedNames).containsExactly("wijn")
    }

    @Test
    fun `dropped names are cleaned, at most 60 characters and 10, and an unreadable name is counted but not named`() {
        val bad = { name: String -> item(name = name, amount = "0") }
        val world = World(
            answering(
                reply(
                    bad("  Rode\u0001wijn  "), bad("x".repeat(100)), bad(" "), """{"amount":1}""",
                    bad("a"), bad("b"), bad("c"), bad("d"), bad("e"), bad("f"), // the 10th item is the last that is read
                ),
            ),
        )

        val estimate = world.service.estimate(TEST_USER, "veel", "nl")

        assertThat(estimate.items).isEmpty()
        assertThat(estimate.dropped).isEqualTo(10)
        assertThat(estimate.droppedNames).hasSize(8).startsWith("Rode wijn", "x".repeat(60)).doesNotContain("")
    }

    @Test
    fun `a dropped name cut at 60 characters never ends in half an emoji`() {
        // 59 letters and a beer emoji (two chars, a surrogate pair): a plain cut at 60 would keep only its first half.
        val name = "b".repeat(59) + "🍺"
        val estimate = World(answering(reply(item(name = name, amount = "0")))).service.estimate(TEST_USER, "bier", "nl")

        assertThat(estimate.droppedNames).containsExactly("b".repeat(59))
        assertThat("ab🍺".takeWhole(3)).isEqualTo("ab")
        assertThat("ab🍺".takeWhole(4)).isEqualTo("ab🍺")
    }

    @Test
    fun `a reply without dropped items has no dropped names`() {
        val estimate = World(answering(reply(item()))).service.estimate(TEST_USER, "brood", "nl")

        assertThat(estimate.droppedNames).isEmpty()
    }

    @Test
    fun `all four estimate prompts say that a named item is never left out and that unknown macros are null (ADR 0022 F17 1)`() {
        for (language in listOf("nl", "en")) {
            val sentence = if (language == "nl") EstimatePrompts.NEVER_LEAVE_OUT_NL else EstimatePrompts.NEVER_LEAVE_OUT_EN
            for (prompt in listOf(EstimatePrompts.system(language), EstimatePrompts.photoSystem(language))) {
                assertThat(prompt).contains(sentence).doesNotContainIgnoringCase("laat het weg").doesNotContainIgnoringCase("leave it out")
            }
        }
        assertThat(EstimatePrompts.NEVER_LEAVE_OUT_NL).isEqualTo("Laat nooit eten of drinken weg dat de gebruiker noemt: geef je beste schatting van de kcal; weet je eiwit, koolhydraten of vet niet, zet die dan op null.")
        assertThat(EstimatePrompts.NEVER_LEAVE_OUT_EN).isEqualTo("Never leave out food or drink the user names: give your best estimate of the kcal; when you do not know protein, carbs or fat, put null.")
    }

    @Test
    fun `a drink whose kcal come largely from alcohol is kept with its kcal and unknown macros (ADR 0022 F16)`() {
        // "3 halve liter bud bier" (2026-12-01): 615 kcal against 240 kcal of protein and carbs; the rest is alcohol.
        val world = World(answering(reply(item(name = "Bud bier", amount = "1500", unit = "ml", kcal = "615", protein = "6", carbs = "54", fat = "0"))))

        val estimate = world.service.estimate(TEST_USER, "3 halve liter bud bier", "nl")

        assertThat(estimate.dropped).isZero()
        assertThat(estimate.items).containsExactly(EstimatedItem("Bud bier", 1500.0, FoodUnit.MILLILITRE, 615.0, null, null, null))
    }

    @Test
    fun `an unknown unit, a missing field or a field of the wrong type drops the item`() {
        val world = World(
            answering(
                reply(
                    item(unit = "cup"),
                    """{"name":"Zonder kcal","amount":1,"unit":"g","protein":1,"carbs":1,"fat":1}""",
                    """{"name":"Tekst","amount":"70","unit":"g","kcal":170,"protein":7,"carbs":30,"fat":2}""",
                    """{"name":"Macro tekst","amount":70,"unit":"g","kcal":170,"protein":"7","carbs":30,"fat":2}""",
                    """"just a string"""",
                    """{"amount":70,"unit":"g","kcal":170,"protein":7,"carbs":30,"fat":2}""",
                    item(),
                ),
            ),
        )

        val estimate = world.service.estimate(TEST_USER, "iets", "nl")

        assertThat(estimate.items).hasSize(1)
        assertThat(estimate.dropped).isEqualTo(6)
    }

    @Test
    fun `a name with a control character is not repaired, S1 drops the item and it is counted`() {
        val world = World(answering(reply(item(name = "Bro\u0000od"), item(name = "Brood\nmet kaas"), item(name = "\u0001\u0002"), item(name = "Kaas"))))

        val estimate = world.service.estimate(TEST_USER, "brood", "nl")

        assertThat(estimate.items.map { it.name }).containsExactly("Kaas")
        assertThat(estimate.dropped).isEqualTo(3)
    }

    @Test
    fun `both prompts spell out every key of the schema, so a connection without structured output still gets the shape`() {
        fun keys(node: Any?): Set<String> = when (node) {
            is Map<*, *> -> node.entries.flatMap { (k, v) -> (if (k == "properties") (v as Map<*, *>).keys.map { it as String } else emptyList()) + keys(v) }.toSet()
            is List<*> -> node.flatMap { keys(it) }.toSet()
            else -> emptySet()
        }
        val schemaKeys = keys(dev.opencoach.core.json.MiniJson.parse(EstimatePrompts.SCHEMA))

        assertThat(schemaKeys).containsExactlyInAnyOrder("items", "name", "amount", "unit", "kcal", "protein", "carbs", "fat", "alcohol", "portion", "count", "grams", "ml", "micros", "id", "nova", "product", "brand") // ADR 0030: portion {name, grams, ml} and count; ADR 0041: micros [{id, amount}]; ADR 0042: nova; ADR 0029 P5: product {brand, name}
        for (language in listOf("nl", "en")) {
            val prompt = EstimatePrompts.system(language)
            for (key in schemaKeys) assertThat(prompt).describedAs("the $language prompt names the key $key").contains("\"$key\"")
            assertThat(prompt).contains("\"g\"", "\"ml\"", "\"serving\"")
        }
    }

    @Test
    fun `the daily limit is per local day of the zone, not of UTC`() {
        val amsterdam = java.time.ZoneId.of("Europe/Amsterdam")
        fun service(model: FakeLanguageModel, clock: MutableTestClock) = FoodEstimateService(
            FakeProfiles().also { it.rows[TEST_USER] = CoachProfile(enabled = true) }, FakeLanguageModels(model), EstimateLimits(), clock, amsterdam, 1,
        )

        // 22:30Z is 23:30 on the 29th in Amsterdam; 23:30Z is 00:30 on the 30th: a new local day.
        val across = clockAt(time = "22:30")
        val first = service(answering(reply(item())), across)
        first.estimate(TEST_USER, "brood", "nl")
        across.now = dev.opencoach.core.planner.instantAt(dev.opencoach.core.planner.SUNDAY, "23:30")
        assertThat(first.estimate(TEST_USER, "brood", "nl").items).hasSize(1)

        // 21:00Z and 22:30Z are both on the 29th in Amsterdam: the second is refused.
        val same = clockAt(time = "21:00")
        val second = service(answering(reply(item())), same)
        second.estimate(TEST_USER, "brood", "nl")
        same.now = dev.opencoach.core.planner.instantAt(dev.opencoach.core.planner.SUNDAY, "22:30")
        failsWith(EstimateError.ESTIMATE_DAILY_LIMIT) { second.estimate(TEST_USER, "brood", "nl") }
    }

    @Test
    fun `a model that throws something unexpected gives the slot back`() {
        var boom = true
        val world = World(FakeLanguageModel { _, _ -> if (boom) throw IllegalStateException("x") else ModelReply(reply(item()), emptyList(), ModelStop.END) }, limit = 1)

        assertThatThrownBy { world.service.estimate(TEST_USER, "brood", "nl") }.isInstanceOf(IllegalStateException::class.java)
        boom = false
        assertThat(world.service.estimate(TEST_USER, "brood", "nl").items).hasSize(1)
    }

    @Test
    fun `parallel requests at the limit let exactly the limit through`() {
        val model = answering(reply(item()))
        val world = World(model, limit = 5)
        val pool = java.util.concurrent.Executors.newFixedThreadPool(16)
        try {
            val results = (1..40).map { pool.submit<Boolean> { runCatching { world.service.estimate(TEST_USER, "brood", "nl") }.isSuccess } }.map { it.get() }
            assertThat(results.count { it }).isEqualTo(5)
            assertThat(model.requests).hasSize(5)
        } finally {
            pool.shutdownNow()
        }
    }

    @Test
    fun `an oversized reply keeps the first ten items and counts the rest as dropped`() {
        val world = World(answering(reply(*Array(12) { item(name = "Item $it") })))

        val estimate = world.service.estimate(TEST_USER, "veel", "nl")

        assertThat(estimate.items).hasSize(FoodEstimateService.MAX_ITEMS)
        assertThat(estimate.items.first().name).isEqualTo("Item 0")
        assertThat(estimate.dropped).isEqualTo(2)
    }

    @Test
    fun `a reply with every item invalid is an answer with no items and the count, not a failure`() {
        val world = World(answering(reply(item(amount = "0"), item(unit = "cup"))))

        val estimate = world.service.estimate(TEST_USER, "iets", "en")

        assertThat(estimate.items).isEmpty()
        assertThat(estimate.dropped).isEqualTo(2)
    }

    @Test
    fun `a reply in a code fence is read`() {
        val world = World(answering("```json\n${reply(item())}\n```"))

        assertThat(world.service.estimate(TEST_USER, "brood", "nl").items).hasSize(1)
    }

    @Test
    fun `an unreadable, empty, cut-off or refused reply is ESTIMATE_FAILED`() {
        val replies = listOf(
            ModelReply("not json at all", emptyList(), ModelStop.END),
            ModelReply("""{"items":"brood"}""", emptyList(), ModelStop.END),
            ModelReply("""{"foods":[]}""", emptyList(), ModelStop.END),
            ModelReply("""{"items":[]}""", emptyList(), ModelStop.END),
            ModelReply(null, emptyList(), ModelStop.END),
            ModelReply(reply(item()), emptyList(), ModelStop.LENGTH),
            ModelReply(reply(item()), emptyList(), ModelStop.REFUSED),
        )
        for (r in replies) {
            val world = World(FakeLanguageModel { _, _ -> r })
            failsWith(EstimateError.ESTIMATE_FAILED) { world.service.estimate(TEST_USER, "brood", "nl") }
        }
    }

    @Test
    fun `every model error is ESTIMATE_FAILED`() {
        val errors = listOf(ModelException.Unavailable("x"), ModelException.RateLimited("x"), ModelException.Rejected("x"))
        for (e in errors) {
            val world = World(FakeLanguageModel { _, _ -> throw e })
            failsWith(EstimateError.ESTIMATE_FAILED) { world.service.estimate(TEST_USER, "brood", "nl") }
        }
    }

    @Test
    fun `a call that takes longer than its timeout is ESTIMATE_FAILED even when it answered`() {
        val model = FakeLanguageModel { _, _ -> Thread.sleep(60); ModelReply(reply(item()), emptyList(), ModelStop.END) }
        val service = FoodEstimateService(FakeProfiles().also { it.rows[TEST_USER] = CoachProfile(enabled = true) }, FakeLanguageModels(model), EstimateLimits(), clockAt(), ZONE, 30, Duration.ofMillis(20))

        failsWith(EstimateError.ESTIMATE_FAILED) { service.estimate(TEST_USER, "brood", "nl") }
    }

    // ------------------------------------------------------------------------------------------------ the request

    @Test
    fun `the model gets only the prompt in the requested language and the trimmed text, with the 30 s timeout and the strict schema`() {
        val model = answering(reply(item()))
        val world = World(model)

        world.service.estimate(TEST_USER, "  brood met kaas  ", "nl")
        world.service.estimate(TEST_USER, "bread with cheese", "en")

        val (nl, en) = model.requests
        assertThat(nl.purpose).isEqualTo(ModelPurpose.ESTIMATE_FOOD)
        assertThat(nl.messages).containsExactly(ModelMessage.User("brood met kaas"))
        assertThat(nl.tools).isEmpty()
        assertThat(nl.timeout).isEqualTo(Duration.ofSeconds(30))
        assertThat(nl.system).contains("Nederlands", "realistische Nederlandse porties")
        assertThat(en.system).contains("in English", "realistic Dutch portions")
        assertThat(nl.responseSchema).contains(""""additionalProperties":false""", """"enum":["g","ml","serving"]""")
        // The item list itself is not capped by the schema (the parser caps it at 10); only ADR 0041's micros array has maxItems 21.
        assertThat(nl.responseSchema).doesNotContainPattern(""""maxItems"\s*:\s*10\b""").containsPattern(""""maxItems"\s*:\s*21\b""")
        assertThat(en.messages).containsExactly(ModelMessage.User("bread with cheese"))
    }

    // ------------------------------------------------------------------------------------------------ the errors

    @Test
    fun `text outside 3 to 500 characters after trimming or a language other than nl and en is INVALID_PARAMETER and the model is not called`() {
        val model = answering(reply(item()))
        val world = World(model)

        for ((text, language) in listOf("  ab  " to "nl", "" to "nl", "x".repeat(501) to "nl", "brood" to "fr", "brood" to null, "brood" to "NL")) {
            failsWith(EstimateError.INVALID_PARAMETER) { world.service.estimate(TEST_USER, text, language) }
        }
        assertThat(model.requests).isEmpty()
        assertThat(world.service.estimate(TEST_USER, "abc", "nl").items).hasSize(1)
        assertThat(world.service.estimate(TEST_USER, "x".repeat(500), "nl").items).hasSize(1)
    }

    @Test
    fun `with the coach off it is COACH_DISABLED and the model is not called`() {
        val model = answering(reply(item()))
        val world = World(model, enabled = false)

        failsWith(EstimateError.COACH_DISABLED) { world.service.estimate(TEST_USER, "brood", "nl") }
        assertThat(model.requests).isEmpty()
    }

    @Test
    fun `without a usable connection it is COACH_UNAVAILABLE and nothing counts against the limit`() {
        val model = FakeLanguageModel(ModelStatus.NOT_CONFIGURED) { _, _ -> error("never called") }
        val world = World(model, limit = 1)
        failsWith(EstimateError.COACH_UNAVAILABLE) { world.service.estimate(TEST_USER, "brood", "nl") }

        model.status = ModelStatus.AVAILABLE
        val ok = World(answering(reply(item())), limit = 1)
        assertThat(ok.service.estimate(TEST_USER, "brood", "nl").items).hasSize(1)
    }

    // ------------------------------------------------------------------------------------------------ the limit

    @Test
    fun `the daily limit is checked before the model call and the call after it is never made`() {
        val model = answering(reply(item()))
        val world = World(model, limit = 2)

        world.service.estimate(TEST_USER, "een", "nl")
        world.service.estimate(TEST_USER, "twee", "nl")
        failsWith(EstimateError.ESTIMATE_DAILY_LIMIT) { world.service.estimate(TEST_USER, "drie", "nl") }

        assertThat(model.requests).hasSize(2)
    }

    @Test
    fun `a failed call does not use up the limit, a successful one does, and the next local day starts again`() {
        var fail = true
        val model = FakeLanguageModel { _, _ -> if (fail) throw ModelException.Unavailable("x") else ModelReply(reply(item()), emptyList(), ModelStop.END) }
        val world = World(model, limit = 1)

        failsWith(EstimateError.ESTIMATE_FAILED) { world.service.estimate(TEST_USER, "brood", "nl") }
        failsWith(EstimateError.ESTIMATE_FAILED) { world.service.estimate(TEST_USER, "brood", "nl") }
        fail = false
        world.service.estimate(TEST_USER, "brood", "nl")
        failsWith(EstimateError.ESTIMATE_DAILY_LIMIT) { world.service.estimate(TEST_USER, "brood", "nl") }

        world.clock.now = world.clock.now.plus(Duration.ofDays(1))
        world.service.estimate(TEST_USER, "brood", "nl")
    }

    @Test
    fun `an unreadable reply does not use up the limit either`() {
        val replies = ArrayDeque(listOf("rubbish", reply(item())))
        val world = World(FakeLanguageModel { _, _ -> ModelReply(replies.removeFirst(), emptyList(), ModelStop.END) }, limit = 1)

        failsWith(EstimateError.ESTIMATE_FAILED) { world.service.estimate(TEST_USER, "brood", "nl") }
        assertThat(world.service.estimate(TEST_USER, "brood", "nl").items).hasSize(1)
    }

    @Test
    fun `the limit is per user and each user's own model answers`() {
        val mine = answering(reply(item(name = "Van mij")))
        val theirs = answering(reply(item(name = "Van hen")))
        val world = World(mine, limit = 1, otherModel = theirs)

        assertThat(world.service.estimate(TEST_USER, "brood", "nl").items.single().name).isEqualTo("Van mij")
        failsWith(EstimateError.ESTIMATE_DAILY_LIMIT) { world.service.estimate(TEST_USER, "brood", "nl") }
        assertThat(world.service.estimate(OTHER_USER, "brood", "nl").items.single().name).isEqualTo("Van hen")
        assertThat(mine.requests).hasSize(1)
        assertThat(theirs.requests).hasSize(1)
    }

    // ------------------------------------------------------------------------------------------------ ADR 0041: micronutrients

    private fun withMicros(micros: String, name: String = "Brood") =
        """{"name":${quote(name)},"amount":70,"unit":"g","kcal":170,"protein":7,"carbs":30,"fat":2,"micros":$micros}"""

    @Test
    fun `micros pairs are read through the bounds, an out-of-bound value and an unknown id are left out`() {
        val micros = """[{"id":"fibre","amount":4.2},{"id":"vitaminC","amount":99999},{"id":"vitaminX","amount":3},{"id":"salt","amount":0.9},{"id":"iron","amount":-1},{"id":"zinc","amount":0}]"""

        val item = World(answering(reply(withMicros(micros)))).service.estimate(TEST_USER, "brood", "nl").items.single()

        assertThat(item.micros).isEqualTo(Micros(mapOf(Micro.FIBRE to 4.2, Micro.SALT to 0.9, Micro.ZINC to 0.0)))
    }

    @Test
    fun `a bad pair is skipped, never the item`() {
        val micros = """["rubbish",{"id":"calcium"},{"id":5,"amount":1},{"amount":3},{"id":"iron","amount":"2"},{"id":"magnesium","amount":40}]"""

        val estimate = World(answering(reply(withMicros(micros)))).service.estimate(TEST_USER, "brood", "nl")

        assertThat(estimate.dropped).isZero()
        assertThat(estimate.items.single().micros).isEqualTo(Micros(mapOf(Micro.MAGNESIUM to 40.0)))
        assertThat(estimate.items.single()).matches { it.kcal == 170.0 && it.proteinG == 7.0 }
    }

    @Test
    fun `micros missing, not a list or empty leave the item whole with none known`() {
        val estimate = World(answering(reply(item(), withMicros("\"lots\""), withMicros("{\"iron\":3}"), withMicros("[]"), withMicros("null")))).service.estimate(TEST_USER, "brood", "nl")

        assertThat(estimate.dropped).isZero()
        assertThat(estimate.items).hasSize(5).allMatch { it.micros == null && it.kcal == 170.0 }
    }

    @Test
    fun `micros never decide S1 and stay with an item whose macros do not add up`() {
        val beer = """{"name":"Pils","amount":500,"unit":"ml","kcal":215,"protein":2.5,"carbs":18,"fat":0,"alcohol":null,"micros":[{"id":"potassium","amount":150}]}"""

        val item = World(answering(reply(beer))).service.estimate(TEST_USER, "een pils", "nl").items.single()

        assertThat(item.proteinG).describedAs("macros unknown, F16").isNull()
        assertThat(item.micros).isEqualTo(Micros(mapOf(Micro.POTASSIUM to 150.0)))
    }

    @Test
    fun `both schemas require micros per item as an array of id and amount pairs with the 21 ids`() {
        for (schema in listOf(EstimatePrompts.SCHEMA, EstimatePrompts.PHOTO_SCHEMA)) {
            val root = dev.opencoach.core.json.MiniJson.parse(schema) as Map<*, *>
            val items = ((root["properties"] as Map<*, *>)["items"] as Map<*, *>)["items"] as Map<*, *>
            assertThat(items["required"] as List<*>).contains("micros")
            val micros = (items["properties"] as Map<*, *>)["micros"] as Map<*, *>
            assertThat(micros["type"]).isEqualTo("array")
            assertThat(micros["maxItems"]).isEqualTo(java.math.BigDecimal(21))
            val pair = micros["items"] as Map<*, *>
            assertThat(pair["additionalProperties"]).isEqualTo(false)
            assertThat(pair["required"] as List<*>).containsExactly("id", "amount")
            val props = pair["properties"] as Map<*, *>
            assertThat((props["id"] as Map<*, *>)["enum"] as List<*>).containsExactlyElementsOf(Micro.entries.map { it.wire })
            assertThat((props["amount"] as Map<*, *>)["type"]).isEqualTo("number")
        }
    }

    @Test
    fun `every spelled-out shape shows micros after count`() {
        for (prompt in listOf(EstimatePrompts.system("nl"), EstimatePrompts.system("en"), EstimatePrompts.photoSystem("nl"), EstimatePrompts.photoSystem("en"))) {
            assertThat(prompt).contains("\"count\": number or null, \"micros\": [{\"id\": \"fibre\" | \"vitaminA\" |").contains("| \"salt\", \"amount\": number}]")
        }
    }

    @Test
    fun `all four prompts carry the micros sentence of the ADR after the alcohol sentence`() {
        val list = "fibre g, vitaminA µg, vitaminB1 mg, vitaminB2 mg, vitaminB3 mg, vitaminB6 mg, vitaminB9 µg, vitaminB12 µg, vitaminC mg, vitaminD µg, vitaminE mg, vitaminK µg, " +
            "calcium mg, iron mg, magnesium mg, phosphorus mg, potassium mg, zinc mg, iodine µg, selenium µg, salt g"
        val nl = "Geef per onderdeel bij micros alleen de vezels, vitamines en mineralen die je redelijk kunt schatten, voor precies die hoeveelheid, in deze eenheden: $list; " +
            "laat weg wat je niet weet (nooit 0 als je het niet weet), een lege lijst mag."
        val en = "For each item put in micros only the fibre, vitamins and minerals you can reasonably estimate, for exactly that amount, in these units: $list; " +
            "leave out what you do not know (never 0 when you do not know), an empty list is fine."
        for (prompt in listOf(EstimatePrompts.system("nl"), EstimatePrompts.photoSystem("nl"))) {
            assertThat(prompt).contains(nl)
            assertThat(prompt.indexOf(nl)).isGreaterThan(prompt.indexOf(EstimatePrompts.ALCOHOL_NL))
        }
        for (prompt in listOf(EstimatePrompts.system("en"), EstimatePrompts.photoSystem("en"))) {
            assertThat(prompt).contains(en)
            assertThat(prompt.indexOf(en)).isGreaterThan(prompt.indexOf(EstimatePrompts.ALCOHOL_EN))
        }
    }

    @Test
    fun `a counted portion rescaled to the person's grams scales its micros with the kcal`() {
        val memory = FakePortionMemory().also { it.remember(TEST_USER, FoodKeys.of("Kalkoenfilet"), "plakje", 12.0, FoodUnit.GRAM, clockAt().instant()) }
        val turkey = """{"name":"Kalkoenfilet","amount":20,"unit":"g","kcal":22,"protein":4.4,"carbs":0.2,"fat":0.4,"portion":{"name":"plakje","grams":10,"ml":null},"count":2,"micros":[{"id":"vitaminB3","amount":2.0}]}"""
        val model = answering(reply(turkey))
        val item = FoodEstimateService(
            FakeProfiles().also { it.rows[TEST_USER] = CoachProfile(enabled = true) }, FakeLanguageModels(model), EstimateLimits(), clockAt(), ZONE, 30, portions = FoodPortions(memory),
        ).estimate(TEST_USER, "twee plakjes kalkoenfilet", "nl").items.single()

        assertThat(item.amount).isEqualTo(24.0) // 12 g instead of 10 g per plakje
        assertThat(item.micros).isEqualTo(Micros(mapOf(Micro.VITAMIN_B3 to 2.4)))
    }

    // ------------------------------------------------------------------------------------------------ ADR 0042 NOVA (section 4, §5 rows 1 and 3)

    private fun withNova(nova: String, name: String = "Cola") =
        """{"name":${quote(name)},"amount":330,"unit":"ml","kcal":139,"protein":0,"carbs":35,"fat":0,"nova":$nova}"""

    @Test
    fun `row 1 - the model's nova 1 to 4 becomes an ESTIMATE group and anything else is unknown without dropping the item`() {
        val reply = reply(
            withNova("4", "a"), withNova("1", "b"), withNova("0", "c"), withNova("5", "d"), withNova("2.5", "e"), withNova("\"x\"", "f"),
            withNova("null", "g"), withNova("true", "h"), withNova("[4]", "i"), item(name = "zonder"),
        )

        val estimate = World(answering(reply)).service.estimate(TEST_USER, "cola", "nl")

        assertThat(estimate.dropped).isZero()
        assertThat(estimate.items.map { it.nova }).containsExactly(
            Nova(4, NovaSource.ESTIMATE), Nova(1, NovaSource.ESTIMATE), null, null, null, null, null, null, null, null,
        )
    }

    @Test
    fun `both schemas require nova per item as a nullable integer without enum or bounds, after micros`() {
        for (schema in listOf(EstimatePrompts.SCHEMA, EstimatePrompts.PHOTO_SCHEMA)) {
            val root = dev.opencoach.core.json.MiniJson.parse(schema) as Map<*, *>
            val items = ((root["properties"] as Map<*, *>)["items"] as Map<*, *>)["items"] as Map<*, *>
            val required = items["required"] as List<*>
            assertThat(required.indexOf("nova")).isEqualTo(required.indexOf("micros") + 1)
            val nova = (items["properties"] as Map<*, *>)["nova"] as Map<*, *>
            assertThat(nova).hasSize(1)
            assertThat(nova["type"] as List<*>).containsExactly("integer", "null")
        }
    }

    @Test
    fun `every spelled-out shape shows nova right after micros`() {
        for (prompt in listOf(EstimatePrompts.system("nl"), EstimatePrompts.system("en"), EstimatePrompts.photoSystem("nl"), EstimatePrompts.photoSystem("en"))) {
            assertThat(prompt).contains("\"amount\": number}], \"nova\": 1 | 2 | 3 | 4 | null")
        }
    }

    @Test
    fun `all four prompts carry the NOVA sentence of the ADR after the micros sentence`() {
        val nl = "Geef per onderdeel bij nova de NOVA-groep van het eten: 1 onbewerkt of weinig bewerkt (groente, fruit, vlees, vis, eieren, melk, rijst; " +
            "ook een zelfgemaakt gerecht daarvan met olie, boter of zout), 2 keukeningrediënt (olie, boter, suiker, zout), 3 bewerkt (kaas, vers brood, groente in blik, " +
            "gezouten noten) of 4 ultrabewerkt (frisdrank, chips, koek, snoep, gezoete ontbijtgranen, kant-en-klaarmaaltijden); null als je het niet weet."
        val en = "For each item put in nova the NOVA group of the food: 1 unprocessed or minimally processed (vegetables, fruit, meat, fish, eggs, milk, rice; " +
            "also a home-made dish of those with oil, butter or salt), 2 culinary ingredient (oil, butter, sugar, salt), 3 processed (cheese, fresh bread, canned vegetables, " +
            "salted nuts) or 4 ultra-processed (soft drinks, crisps, biscuits, sweets, sweetened breakfast cereals, ready meals); null when you do not know."
        for (prompt in listOf(EstimatePrompts.system("nl"), EstimatePrompts.photoSystem("nl"))) {
            assertThat(prompt).contains(nl)
            assertThat(prompt.indexOf(nl)).isGreaterThan(prompt.indexOf("een lege lijst mag."))
        }
        for (prompt in listOf(EstimatePrompts.system("en"), EstimatePrompts.photoSystem("en"))) {
            assertThat(prompt).contains(en)
            assertThat(prompt.indexOf(en)).isGreaterThan(prompt.indexOf("an empty list is fine."))
        }
    }

    @Test
    fun `row 3 - the portion memory rescale keeps the item's nova`() {
        val memory = FakePortionMemory().also { it.remember(TEST_USER, FoodKeys.of("Kalkoenfilet"), "plakje", 12.0, FoodUnit.GRAM, clockAt().instant()) }
        val turkey = """{"name":"Kalkoenfilet","amount":20,"unit":"g","kcal":22,"protein":4.4,"carbs":0.2,"fat":0.4,"portion":{"name":"plakje","grams":10,"ml":null},"count":2,"nova":3}"""
        val item = FoodEstimateService(
            FakeProfiles().also { it.rows[TEST_USER] = CoachProfile(enabled = true) }, FakeLanguageModels(answering(reply(turkey))), EstimateLimits(), clockAt(), ZONE, 30,
            portions = FoodPortions(memory),
        ).estimate(TEST_USER, "twee plakjes kalkoenfilet", "nl").items.single()

        assertThat(item.amount).isEqualTo(24.0)
        assertThat(item.nova).isEqualTo(Nova(3, NovaSource.ESTIMATE))
    }
}
