package dev.garmincoach.core.food

import dev.garmincoach.core.OTHER_USER
import dev.garmincoach.core.TEST_USER
import dev.garmincoach.core.coach.ActionCards
import dev.garmincoach.core.coach.ActionPayloads
import dev.garmincoach.core.coach.ActionKind
import dev.garmincoach.core.coach.ActionStatus
import dev.garmincoach.core.coach.CoachAction
import dev.garmincoach.core.coach.CoachActionWords
import dev.garmincoach.core.coach.FakeLanguageModel
import dev.garmincoach.core.coach.FakeLanguageModels
import dev.garmincoach.core.coach.FoodLogPayload
import dev.garmincoach.core.coach.port.ModelImage
import dev.garmincoach.core.model.RawJson
import dev.garmincoach.core.planner.CoachProfile
import dev.garmincoach.core.planner.FakeProfiles
import dev.garmincoach.core.planner.FakeRecipes
import dev.garmincoach.core.planner.ZONE
import dev.garmincoach.core.planner.clockAt
import dev.garmincoach.core.port.FoodProductSource
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

/** ADR 0030: natural portions. The grams of a plakje come from memory, then Open Food Facts, then the model, then the table; the amount is count x grams. */
class NaturalPortionsTest {
    private val day = LocalDate.parse("2026-11-30")
    private val clock = clockAt(day)
    private val repository = FakeFoodRepository()
    private val memory = FakePortionMemory()
    private val portions = FoodPortions(memory)
    private val source = FakeProductSource()
    private val profiles = FakeProfiles().also { it.rows[TEST_USER] = CoachProfile(enabled = true); it.rows[OTHER_USER] = CoachProfile(enabled = true) }
    private val food = FoodService(repository, FakePlannedMeals(), FakeRecipes(emptyList()), FoodProductService(repository, source, clock), clock, ZoneOffset.UTC, profiles, portions)

    private val plakje10 = PortionSize("plakje", 10.0, null)

    private fun turkey(servingLabel: String? = null, servingG: Double? = null) =
        FoodProduct("8710000000123", "Ovengebakken kalkoenfilet", "Jumbo", Per100(110.0, 22.0, 1.0, 2.0), servingG, servingLabel, FoodUnit.GRAM, RawJson("{}"))

    // ----------------------------------------------------------------------------------------------- lookup order

    @Test
    fun `the grams of a portion come from memory first, then the Open Food Facts serving, then the model, then the table`() {
        val product = turkey("1 plakje (12 g)", 12.0)
        val fromModel = PortionSize("plakje", 9.0, null)

        // 4. the table, when nothing else knows the portion (a plakje of something that is not cheese is 10 g)
        assertThat(portions.resolve(TEST_USER, null, "Kalkoenfilet", Portion.PLAKJE, null, null)).isEqualTo(PortionSize("plakje", 10.0, null))
        // 3. the model's estimate beats the table
        assertThat(portions.resolve(TEST_USER, null, "Kalkoenfilet", Portion.PLAKJE, null, fromModel)).isEqualTo(fromModel)
        // 2. a serving that names the portion beats the model
        assertThat(portions.resolve(TEST_USER, product.code, product.name, Portion.PLAKJE, product, fromModel)).isEqualTo(PortionSize("plakje", 12.0, null))
        // 1. the person's own memory beats all of them
        memory.remember(TEST_USER, product.code, "plakje", 14.0, FoodUnit.GRAM, Instant.EPOCH)
        assertThat(portions.resolve(TEST_USER, product.code, product.name, Portion.PLAKJE, product, fromModel)).isEqualTo(PortionSize("plakje", 14.0, null))
    }

    @Test
    fun `another person's memory is never used`() {
        memory.remember(OTHER_USER, FoodKeys.of("Kalkoenfilet"), "plakje", 25.0, FoodUnit.GRAM, Instant.EPOCH)

        assertThat(portions.resolve(TEST_USER, null, "Kalkoenfilet", Portion.PLAKJE, null, null)?.grams).isEqualTo(10.0)
    }

    @Test
    fun `a serving that counts several portions gives the grams of one`() {
        val product = turkey("2 plakjes (30 g)", 30.0)

        assertThat(portions.resolve(TEST_USER, product.code, product.name, Portion.PLAKJE, product, null)?.grams).isEqualTo(15.0)
        assertThat(portions.forProducts(TEST_USER, listOf(product)).getValue(product.code)).isEqualTo(ProductPortion(PortionSize("plakje", 15.0, null), 2.0))
    }

    @Test
    fun `the built-in table knows the common portions and a cheese slice is heavier than a slice of ham`() {
        assertThat(PortionDefaults.size(Portion.EETLEPEL, "pindakaas")).isEqualTo(PortionSize("eetlepel", 15.0, null))
        assertThat(PortionDefaults.size(Portion.THEELEPEL, "suiker")).isEqualTo(PortionSize("theelepel", 5.0, null))
        assertThat(PortionDefaults.size(Portion.BOTERHAM, "volkoren")).isEqualTo(PortionSize("boterham", 35.0, null))
        assertThat(PortionDefaults.size(Portion.PLAKJE, "Jonge kaas")).isEqualTo(PortionSize("plakje", 20.0, null))
        assertThat(PortionDefaults.size(Portion.PLAKJE, "Kipfilet")).isEqualTo(PortionSize("plakje", 10.0, null))
        assertThat(PortionDefaults.size(Portion.GLAS, "melk")).isEqualTo(PortionSize("glas", null, 200.0))
        assertThat(PortionDefaults.size(Portion.KOPJE, "koffie")).isEqualTo(PortionSize("kopje", null, 150.0))
        assertThat(PortionDefaults.size(Portion.BORD, "pasta")).isNull()
    }

    @Test
    fun `portion words are read in both languages, singular and plural, and food keys ignore case, accents and a plural`() {
        assertThat(Portion.parse("Plakjes")).isEqualTo(Portion.PLAKJE)
        assertThat(Portion.parse("slices of bread")).isEqualTo(Portion.BOTERHAM)
        assertThat(Portion.parse("glazen")).isEqualTo(Portion.GLAS)
        assertThat(Portion.parse("scoop")).isNull()
        assertThat(Portion.inText("1 plakje (12 g)")).isEqualTo(Portion.PLAKJE to 1.0)
        assertThat(Portion.inText("2 slices of bread (70g)")).isEqualTo(Portion.BOTERHAM to 2.0)
        assertThat(Portion.inText("25 g")).isNull()
        assertThat(FoodKeys.of("  Crème  Fraîche ")).isEqualTo("creme fraiche")
        assertThat(FoodKeys.of("Boterhammen")).isEqualTo(FoodKeys.of("boterham"))
        assertThat(FoodKeys.of("Kalkoen")).isEqualTo("kalkoen")
        assertThat(FoodKeys.of("8710000000123", "Kalkoenfilet")).isEqualTo("8710000000123")
    }

    @Test
    fun `the server words for the portions are the fixed list`() {
        for (p in Portion.entries) {
            assertThat(CoachActionWords.text("portion.${p.wire}.one", "nl")).isEqualTo(p.nlOne)
            assertThat(CoachActionWords.text("portion.${p.wire}.other", "en")).isEqualTo(p.enMany)
        }
        assertThat(CoachActionWords.text("portion.grams", "nl", mapOf("grams" to "10", "portion" to "plakje"))).isEqualTo("10 g per plakje")
    }

    // ----------------------------------------------------------------------------------------------- entries

    private fun estimateCommand(count: Double?, portion: PortionSize? = plakje10, amount: Double? = null, kcal: Double = 44.0) = EntryCommand(
        date = day, slot = FoodSlot.LUNCH, source = FoodSource.ESTIMATE, name = "Kalkoenfilet", amount = amount, unit = if (amount != null) FoodUnit.GRAM else null,
        kcal = kcal, proteinG = 8.8, carbsG = 0.4, fatG = 0.8, portion = portion, count = count,
    )

    @Test
    fun `an entry that counts a portion has amount count times grams, and a client amount that disagrees is replaced`() {
        val entry = food.add(TEST_USER, estimateCommand(count = 4.0, amount = 116.0))

        assertThat(entry.amount).isEqualTo(40.0)
        assertThat(entry.unit).isEqualTo(FoodUnit.GRAM)
        assertThat(entry.portionName).isEqualTo("plakje")
        assertThat(entry.portionCount).isEqualTo(4.0)
        assertThat(entry.portion).isEqualTo(PortionSize("plakje", 10.0, null))
    }

    @Test
    fun `a drink in glasses is counted in ml`() {
        val entry = food.add(TEST_USER, estimateCommand(count = 1.5, portion = PortionSize("glas", null, 200.0)).copy(name = "Melk", kcal = 150.0, proteinG = 10.0, carbsG = 14.0, fatG = 5.0))

        assertThat(entry.amount).isEqualTo(300.0)
        assertThat(entry.unit).isEqualTo(FoodUnit.MILLILITRE)
    }

    @Test
    fun `writing an entry with a portion teaches the grams and the next estimate of that food uses them`() {
        food.add(TEST_USER, estimateCommand(count = 4.0, portion = PortionSize("plakje", 12.0, null), kcal = 53.0))

        assertThat(memory.amountOf(TEST_USER, FoodKeys.of("Kalkoenfilet"), "plakje")).isEqualTo(12.0)
        // the model still guesses 10 g per plakje for 2 plakjes (20 g, 22 kcal); the person's 12 g wins: 24 g, kcal scaled to 26.4
        val item = estimator().estimate(TEST_USER, "twee plakjes kalkoenfilet", "nl").items.single()
        assertThat(item.portion).isEqualTo(PortionSize("plakje", 12.0, null))
        assertThat(item.count).isEqualTo(2.0)
        assertThat(item.amount).isEqualTo(24.0)
        assertThat(item.kcal).isEqualTo(26.4)
        assertThat(item.proteinG).isEqualTo(5.3)
    }

    @Test
    fun `editing the grams per portion replaces the memory, an untouched portion keeps it`() {
        val entry = food.add(TEST_USER, estimateCommand(count = 4.0))
        food.update(TEST_USER, entry.id, EntryCommand(slot = FoodSlot.SNACK)) // a move teaches nothing new
        assertThat(memory.amountOf(TEST_USER, FoodKeys.of("Kalkoenfilet"), "plakje")).isEqualTo(10.0)

        food.update(TEST_USER, entry.id, EntryCommand(portion = PortionSize("plakje", 11.0, null), count = 4.0))

        assertThat(memory.amountOf(TEST_USER, FoodKeys.of("Kalkoenfilet"), "plakje")).isEqualTo(11.0)
    }

    @Test
    fun `changing the count recomputes the amount and, without nutrition in the body, scales kcal and macros`() {
        val entry = food.add(TEST_USER, estimateCommand(count = 4.0))

        val more = food.update(TEST_USER, entry.id, EntryCommand(count = 6.0))

        assertThat(more.amount).isEqualTo(60.0)
        assertThat(more.portionCount).isEqualTo(6.0)
        assertThat(more.kcal).isEqualTo(66.0)
        assertThat(more.proteinG).isEqualTo(13.2)
        assertThat(more.portionName).isEqualTo("plakje")
    }

    @Test
    fun `a new amount in grams on a portion entry becomes the matching count, another unit drops the portion`() {
        val entry = food.add(TEST_USER, estimateCommand(count = 4.0))

        val grams = food.update(TEST_USER, entry.id, EntryCommand(amount = 50.0, unit = FoodUnit.GRAM))
        val ml = food.update(TEST_USER, entry.id, EntryCommand(amount = 50.0, unit = FoodUnit.MILLILITRE))

        assertThat(grams.portionCount).isEqualTo(5.0)
        assertThat(ml.portionName).isNull()
        assertThat(ml.portionCount).isNull()
    }

    @Test
    fun `an OFF entry counted in portions recomputes its nutrition from the product per 100 for count times grams`() {
        repository.saveProducts(listOf(turkey("1 plakje (12 g)", 12.0)), clock.instant())
        val entry = food.add(TEST_USER, EntryCommand(date = day, slot = FoodSlot.LUNCH, source = FoodSource.OFF, productCode = "8710000000123", portion = PortionSize("plakje", 12.0, null), count = 4.0))

        assertThat(entry.amount).isEqualTo(48.0)
        assertThat(entry.kcal).isEqualTo(52.8)
        assertThat(entry.portionCount).isEqualTo(4.0)
        assertThat(memory.amountOf(TEST_USER, "8710000000123", "plakje")).isEqualTo(12.0)

        val three = food.update(TEST_USER, entry.id, EntryCommand(count = 3.0))
        assertThat(three.amount).isEqualTo(36.0)
        assertThat(three.kcal).isEqualTo(39.6)
    }

    @Test
    fun `the validator still applies to the computed amount`() {
        // 400 plakjes of 10 g = 4000 g: above the 3000 g of S1, whatever the client says
        val thrown = runCatching { food.add(TEST_USER, estimateCommand(count = 400.0, amount = 100.0)) }.exceptionOrNull()

        assertThat(thrown).isInstanceOf(InvalidNutritionException::class.java)
        assertThat((thrown as InvalidNutritionException).field).isEqualTo(NutritionField.AMOUNT)
    }

    @Test
    fun `a portion needs a count, a known portion and positive numbers, and only OFF and ESTIMATE entries count portions`() {
        fun field(block: () -> Unit) = (runCatching(block).exceptionOrNull() as? InvalidNutritionException)?.field

        assertThat(field { food.add(TEST_USER, estimateCommand(count = null)) }).isEqualTo(NutritionField.AMOUNT)
        assertThat(field { food.add(TEST_USER, estimateCommand(count = 0.0)) }).isEqualTo(NutritionField.AMOUNT)
        assertThat(field { food.add(TEST_USER, estimateCommand(count = 2.0, portion = PortionSize("scoop", 10.0, null))) }).isEqualTo(NutritionField.AMOUNT)
        assertThat(field { food.add(TEST_USER, estimateCommand(count = 2.0).copy(source = FoodSource.QUICK)) }).isEqualTo(NutritionField.AMOUNT)
    }

    @Test
    fun `recent items carry the portion and the count of the entry`() {
        food.add(TEST_USER, estimateCommand(count = 4.0))

        val recent = food.recent(TEST_USER, 5).single()

        assertThat(recent.portion).isEqualTo(plakje10)
        assertThat(recent.count).isEqualTo(4.0)
    }

    // ----------------------------------------------------------------------------------------------- estimates

    private fun q(s: String) = dev.garmincoach.core.json.MiniJson.quote(s)

    private fun estimator(model: FakeLanguageModel = FakeLanguageModel.replying(TEXT_REPLY), products: FoodProductService? = null) =
        FoodEstimateService(profiles, FakeLanguageModels(model), EstimateLimits(), clock, ZONE, 30, products = products, portions = portions)

    @Test
    fun `a photo of a 116 g pack of turkey is two plakjes of 10 g, not the whole pack`() {
        // The model's reply for the photo of the Jumbo pack, as the new prompt asks for it: the product it read and ONE usual portion.
        val reply = """{"items":[{"name":"Ovengebakken kalkoenfilet","amount":20,"unit":"g","kcal":22,"protein":4.4,"carbs":0.2,"fat":0.4,
            "portion":{"name":"plakje","grams":10,"ml":null},"count":2,
            "product":{"barcode":null,"brand":"Jumbo","name":"Ovengebakken kalkoenfilet"}}],"assumption":"2 plakjes van de verpakking van 116 g"}"""
        val products = FoodProductService(repository, object : FoodProductSource {
            override fun product(code: String) = turkey()
            override fun search(query: String) = listOf(turkey())
        }, clock)
        val service = estimator(FakeLanguageModel.replying(reply), products)

        val estimate = service.estimate(TEST_USER, "", "nl", ModelImage("image/jpeg", byteArrayOf(1, 2, 3, 4, 5)))

        val item = estimate.items.single()
        assertThat(item.portion).isEqualTo(plakje10)
        assertThat(item.count).isEqualTo(2.0)
        assertThat(item.amount).isEqualTo(20.0).isNotEqualTo(116.0)
        assertThat(item.product?.code).isEqualTo("8710000000123")
        assertThat(item.kcal).isEqualTo(22.0) // per-100 110 kcal x 20 g
    }

    @Test
    fun `an Open Food Facts serving that names the portion sets the grams of a photo item over the model's guess`() {
        val reply = """{"items":[{"name":"Kalkoenfilet","amount":20,"unit":"g","kcal":22,"protein":4.4,"carbs":0.2,"fat":0.4,
            "portion":{"name":"plakje","grams":10,"ml":null},"count":2,
            "product":{"barcode":null,"brand":"Jumbo","name":"Ovengebakken kalkoenfilet"}}],"assumption":null}"""
        val products = FoodProductService(repository, object : FoodProductSource {
            override fun product(code: String) = turkey("1 plakje (12 g)", 12.0)
            override fun search(query: String) = listOf(turkey("1 plakje (12 g)", 12.0))
        }, clock)

        val item = estimator(FakeLanguageModel.replying(reply), products).estimate(TEST_USER, "", "nl", ModelImage("image/jpeg", byteArrayOf(1, 2, 3, 4, 5))).items.single()

        assertThat(item.portion?.grams).isEqualTo(12.0)
        assertThat(item.amount).isEqualTo(24.0)
        assertThat(item.kcal).isEqualTo(26.4)
    }

    @Test
    fun `the model's own sum is not trusted, the amount is count times grams`() {
        val withoutGrams = """{"items":[{"name":"Kaas","amount":999,"unit":"g","kcal":160,"protein":10,"carbs":0,"fat":13,"portion":{"name":"plakje","grams":null,"ml":null},"count":2}]}"""
        val withGrams = """{"items":[{"name":"Kaas","amount":999,"unit":"g","kcal":160,"protein":10,"carbs":0,"fat":13,"portion":{"name":"plakje","grams":20,"ml":null},"count":2}]}"""

        // a portion without grams is no portion: the item stays the model's plain amount
        val plain = estimator(FakeLanguageModel.replying(withoutGrams)).estimate(TEST_USER, "twee plakjes kaas", "nl").items.single()
        val counted = estimator(FakeLanguageModel.replying(withGrams)).estimate(TEST_USER, "twee plakjes kaas", "nl").items.single()

        assertThat(plain.portion).isNull()
        assertThat(plain.amount).isEqualTo(999.0)
        assertThat(counted.amount).describedAs("count x grams, not the 999 the model wrote").isEqualTo(40.0)
        assertThat(counted.portion).isEqualTo(PortionSize("plakje", 20.0, null))
    }

    @Test
    fun `a text estimate item carries the portion and the count, and the prompts and schemas ask for portions`() {
        val item = estimator().estimate(TEST_USER, "kalkoenfilet", "nl").items.single()

        assertThat(item).isEqualTo(EstimatedItem("Kalkoenfilet", 20.0, FoodUnit.GRAM, 22.0, 4.4, 0.2, 0.4, portion = plakje10, count = 2.0))
        for (language in listOf("nl", "en")) {
            assertThat(EstimatePrompts.system(language)).contains("\"portion\"").contains("plakje").contains("count")
            assertThat(EstimatePrompts.photoSystem(language)).contains("\"portion\"").contains("count")
        }
        assertThat(EstimatePrompts.photoSystem("nl")).contains("nooit de hele verpakking")
        assertThat(EstimatePrompts.photoSystem("en")).contains("never the whole pack")
        assertThat(EstimatePrompts.SCHEMA).contains("\"portion\"").contains("\"count\"")
        assertThat(EstimatePrompts.PHOTO_SCHEMA).contains("\"portion\"").contains("\"count\"")
    }

    // ----------------------------------------------------------------------------------------------- bounds, drift, units

    @Test
    fun `a portion size is above 0 and at most 500, bord and portie 1000, and a count above 0 and at most 100`() {
        assertThat(PortionSize.of("plakje", 500.0, FoodUnit.GRAM)).isNotNull
        assertThat(PortionSize.of("plakje", 500.1, FoodUnit.GRAM)).isNull()
        assertThat(PortionSize.of("plakje", 0.0, FoodUnit.GRAM)).isNull()
        assertThat(PortionSize.of("glas", Double.NaN, FoodUnit.MILLILITRE)).isNull()
        assertThat(PortionSize.of("bord", 1000.0, FoodUnit.GRAM)).isNotNull
        assertThat(PortionSize.of("portie", 1000.1, FoodUnit.GRAM)).isNull()
        assertThat(PortionSize.of("plakje", 10.0, FoodUnit.SERVING)).isNull()
        assertThat(PortionSize.orNull("plakje", 10.0, 10.0)).isNull()
        assertThat(PortionSize.orNull("plakje", null, null)).isNull()
        assertThat(listOf(0.0, 0.001, 100.0, 100.1, -1.0, Double.NaN).map(PortionBounds::countOk)).containsExactly(false, true, true, false, false, false)
    }

    @Test
    fun `a model portion out of range is dropped and the item keeps the model's grams`() {
        val reply = """{"items":[{"name":"Kaas","amount":40,"unit":"g","kcal":160,"protein":10,"carbs":0,"fat":13,"portion":{"name":"plakje","grams":600,"ml":null},"count":2}]}"""
        val tooMany = """{"items":[{"name":"Kaas","amount":40,"unit":"g","kcal":160,"protein":10,"carbs":0,"fat":13,"portion":{"name":"plakje","grams":20,"ml":null},"count":101}]}"""

        for (text in listOf(reply, tooMany)) {
            val item = estimator(FakeLanguageModel.replying(text)).estimate(TEST_USER, "kaas", "nl").items.single()
            assertThat(item.portion).isNull()
            assertThat(item.count).isNull()
            assertThat(item.amount).isEqualTo(40.0)
        }
    }

    @Test
    fun `nothing is remembered when the portion is out of range`() {
        fun entry(amount: Double, count: Double) = FoodEntry(
            1, day, FoodSlot.LUNCH, FoodSource.ESTIMATE, "Kaas", amount, FoodUnit.GRAM, 100.0, null, null, null, null, null, null, false, false,
            portionName = "plakje", portionCount = count,
        )

        portions.remember(TEST_USER, entry(1200.0, 2.0), Instant.EPOCH) // 600 g per plakje
        portions.remember(TEST_USER, entry(1010.0, 101.0), Instant.EPOCH) // a count of 101
        assertThat(memory.amountOf(TEST_USER, "kaas", "plakje")).isNull()

        portions.remember(TEST_USER, entry(40.0, 2.0), Instant.EPOCH)
        assertThat(memory.amountOf(TEST_USER, "kaas", "plakje")).isEqualTo(20.0)
    }

    @Test
    fun `apply never throws or returns NaN when the model amount rounds to zero`() {
        val item = EstimatedItem("Zout", 0.001, FoodUnit.GRAM, 1.0, null, null, null, portion = PortionSize("theelepel", 1.0, null), count = 0.001)

        val settled = portions.apply(TEST_USER, item, null)

        assertThat(settled).isEqualTo(item)
        assertThat(settled.kcal.isFinite()).isTrue()
    }

    @Test
    fun `count edits do not drift, 3 to 7 to 3 and 7 to 3 to 7 return the original values exactly`() {
        val three = food.add(TEST_USER, estimateCommand(count = 3.0, kcal = 44.0))
        food.update(TEST_USER, three.id, EntryCommand(count = 7.0))
        val back = food.update(TEST_USER, three.id, EntryCommand(count = 3.0))

        assertThat(back.kcal).isEqualTo(44.0)
        assertThat(back.proteinG).isEqualTo(8.8)
        assertThat(back.carbsG).isEqualTo(0.4)
        assertThat(back.fatG).isEqualTo(0.8)
        assertThat(back.amount).isEqualTo(30.0)

        // 5 kcal over 7 plakjes: scaling the ROUNDED 2.1 kcal of 3 plakjes back up would give 4.9
        val seven = food.add(TEST_USER, estimateCommand(count = 7.0, kcal = 5.0).copy(proteinG = 1.0, carbsG = 0.2, fatG = 0.2))
        val fewer = food.update(TEST_USER, seven.id, EntryCommand(count = 3.0))
        val again = food.update(TEST_USER, seven.id, EntryCommand(count = 7.0))

        assertThat(fewer.kcal).isEqualTo(2.1)
        assertThat(again.kcal).isEqualTo(5.0)
        assertThat(again.proteinG).isEqualTo(1.0)
        assertThat(again.portionNutrition?.kcal).isEqualTo(5.0 / 7)
    }

    @Test
    fun `changing the grams per portion scales the nutrition of one portion, and an explicit kcal sets it`() {
        val entry = food.add(TEST_USER, estimateCommand(count = 4.0)) // 4 x 10 g = 44 kcal, 11 per plakje

        val heavier = food.update(TEST_USER, entry.id, EntryCommand(portion = PortionSize("plakje", 20.0, null), count = 4.0))
        val explicit = food.update(TEST_USER, entry.id, EntryCommand(count = 2.0, kcal = 30.0, proteinG = 6.0, carbsG = 0.0, fatG = 0.5))

        assertThat(heavier.amount).isEqualTo(80.0)
        assertThat(heavier.kcal).isEqualTo(88.0)
        assertThat(explicit.kcal).isEqualTo(30.0)
        assertThat(explicit.portionNutrition?.kcal).isEqualTo(15.0)
    }

    @Test
    fun `a remembered size in another unit than the food's is not used`() {
        memory.remember(TEST_USER, FoodKeys.of("Melk"), "glas", 250.0, FoodUnit.GRAM, Instant.EPOCH)

        val glass = portions.resolve(TEST_USER, null, "Melk", Portion.GLAS, null, PortionSize("glas", null, 200.0))

        assertThat(glass).isEqualTo(PortionSize("glas", null, 200.0))
        memory.remember(TEST_USER, FoodKeys.of("Melk"), "glas", 250.0, FoodUnit.MILLILITRE, Instant.EPOCH)
        assertThat(portions.resolve(TEST_USER, null, "Melk", Portion.GLAS, null, PortionSize("glas", null, 200.0))).isEqualTo(PortionSize("glas", null, 250.0))
    }

    @Test
    fun `a product with a remembered portion has count 1, the label's count is ignored once the person has a row`() {
        val product = turkey("2 plakjes (30 g)", 30.0)
        assertThat(portions.forProducts(TEST_USER, listOf(product)).getValue(product.code).count).describedAs("no memory: the label's 2").isEqualTo(2.0)

        memory.remember(TEST_USER, product.code, "plakje", 14.0, FoodUnit.GRAM, Instant.EPOCH)

        assertThat(portions.forProducts(TEST_USER, listOf(product)).getValue(product.code)).isEqualTo(ProductPortion(PortionSize("plakje", 14.0, null), 1.0))
    }

    // ----------------------------------------------------------------------------------------------- the card

    @Test
    fun `the FOOD_LOG card reads 4 plakjes kalkoenfilet with the kcal, in both languages, and the payload round-trips`() {
        val item = EstimatedItem("kalkoenfilet", 40.0, FoodUnit.GRAM, 44.0, 8.8, 0.4, 0.8, portion = plakje10, count = 4.0)
        val plain = EstimatedItem("Soep", 300.0, FoodUnit.GRAM, 120.0, 5.0, 15.0, 4.0)
        val payload = FoodLogPayload(day, FoodSlot.LUNCH, listOf(item, plain, item.copy(amount = 10.0, count = 1.0)), 0)

        val back = ActionPayloads.fromJson(ActionKind.FOOD_LOG, ActionPayloads.toJson(payload))
        val nl = ActionCards.render(CoachAction(1, 1, ActionStatus.OPEN, back, Instant.EPOCH, null, null), "nl", day)
        val en = ActionCards.render(CoachAction(1, 1, ActionStatus.OPEN, back, Instant.EPOCH, null, null), "en", day)

        assertThat(back).isEqualTo(payload)
        assertThat(nl.lines[0]).isEqualTo("4 plakjes kalkoenfilet · 44 kcal")
        assertThat(nl.lines[1]).isEqualTo("Soep · 300 g · 120 kcal")
        assertThat(nl.lines[2]).isEqualTo("1 plakje kalkoenfilet · 44 kcal")
        assertThat(en.lines[0]).isEqualTo("4 slices kalkoenfilet · 44 kcal")
    }

    @Test
    fun `a card stored before portions existed reads back without a portion`() {
        val old = """{"date":"2026-11-30","slot":"LUNCH","dropped":0,"items":[{"name":"Brood","amount":70,"unit":"g","kcal":170,"proteinG":7,"carbsG":30,"fatG":2}]}"""

        val payload = ActionPayloads.fromJson(ActionKind.FOOD_LOG, old) as FoodLogPayload

        assertThat(payload.items.single().portion).isNull()
        assertThat(payload.items.single().count).isNull()
    }

    @Test
    fun `an unknown portion name in a stored card is no portion, so the card still renders`() {
        val bad = """{"date":"2026-11-30","slot":"LUNCH","dropped":0,"items":[{"name":"Brood","amount":70,"unit":"g","kcal":170,"proteinG":7,"carbsG":30,"fatG":2,"portion":{"name":"scoop","grams":10,"ml":null},"count":7}]}"""

        val payload = ActionPayloads.fromJson(ActionKind.FOOD_LOG, bad) as FoodLogPayload

        assertThat(payload.items.single().portion).isNull()
        assertThat(ActionCards.render(CoachAction(1, 1, ActionStatus.OPEN, payload, Instant.EPOCH, null, null), "nl", day).lines.first()).isEqualTo("Brood · 70 g · 170 kcal")
    }

    private companion object {
        /** Two plakjes of 10 g: 20 g, 22 kcal, as a model that follows the new prompt answers. */
        const val TEXT_REPLY = """{"items":[{"name":"Kalkoenfilet","amount":20,"unit":"g","kcal":22,"protein":4.4,"carbs":0.2,"fat":0.4,"portion":{"name":"plakje","grams":10,"ml":null},"count":2}]}"""
    }
}
