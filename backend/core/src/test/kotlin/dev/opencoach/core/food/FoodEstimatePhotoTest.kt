package dev.opencoach.core.food

import dev.opencoach.core.TEST_USER
import dev.opencoach.core.coach.FakeLanguageModel
import dev.opencoach.core.coach.FakeLanguageModels
import dev.opencoach.core.shared.ModelImage
import dev.opencoach.core.shared.ModelMessage
import dev.opencoach.core.shared.ModelPurpose
import dev.opencoach.core.json.MiniJson
import dev.opencoach.core.model.RawJson
import dev.opencoach.core.food.port.FoodProductSource
import dev.opencoach.core.profile.CoachProfile
import dev.opencoach.core.planner.FakeProfiles
import dev.opencoach.core.planner.ZONE
import dev.opencoach.core.planner.clockAt
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

/** ADR 0029 sections 2, 3 and 5: the estimate with a photo, the product path through Open Food Facts, the assumption. */
class FoodEstimatePhotoTest {
    private val photo = ModelImage("image/jpeg", byteArrayOf(1, 2, 3, 4, 5))

    private fun q(s: String) = MiniJson.quote(s)

    private fun entry(name: String, amount: String, unit: String, kcal: String, protein: String, carbs: String, fat: String, product: String = "null") =
        """{"name":${q(name)},"amount":$amount,"unit":"$unit","kcal":$kcal,"protein":$protein,"carbs":$carbs,"fat":$fat,"product":$product}"""

    private fun hint(barcode: String? = null, brand: String? = null, name: String? = null) =
        """{"barcode":${barcode?.let(::q) ?: "null"},"brand":${brand?.let(::q) ?: "null"},"name":${name?.let(::q) ?: "null"}}"""

    private fun reply(assumption: String?, vararg items: String) = """{"items":[${items.joinToString(",")}],"assumption":${assumption?.let(::q) ?: "null"}}"""

    /** Like Open Food Facts: the brand is a field of its own, the search finds a product whose brand or name contains the words. */
    private class Source(val found: List<FoodProduct> = emptyList(), val searchFound: List<FoodProduct> = found) : FoodProductSource {
        val calls = mutableListOf<String>()
        var failure: FoodSourceException? = null
        override fun product(code: String): FoodProduct {
            calls += "product:$code"
            failure?.let { throw it }
            return found.firstOrNull { it.code == code } ?: throw FoodSourceException(FoodSourceException.Kind.NOT_FOUND)
        }

        override fun search(query: String): List<FoodProduct> {
            calls += "search:$query"
            failure?.let { throw it }
            return searchFound
        }
    }

    private fun peanutButter(code: String = "8710000000017", kcal: Double = 600.0, servingG: Double? = 15.0) =
        FoodProduct(code, "Pindakaas", "Calvé", Per100(kcal, 25.0, 12.0, 50.0), servingG, servingG?.let { "1 portie ($it g)" }, FoodUnit.GRAM, RawJson("{}"))

    private class World(val model: FakeLanguageModel, val source: Source) {
        val clock = clockAt()
        val profiles = FakeProfiles().also { it.rows[TEST_USER] = CoachProfile(enabled = true) }
        val products = FoodProductService(FakeFoodRepository(), source, clock)
        val service = FoodEstimateService(profiles, FakeLanguageModels(model), EstimateLimits(), clock, ZONE, 30, products = products)
    }

    private fun world(text: String, source: Source = Source()) = World(FakeLanguageModel.replying(text), source)

    @Test
    fun `a photo without text is estimated and the image goes to the model with the photo prompt and schema`() {
        val w = world(reply("ongeveer 1 bord, ~450 g", entry("Pasta met saus", "450", "g", "600", "20", "90", "16")))

        val estimate = w.service.estimate(TEST_USER, "", "nl", photo)

        assertThat(estimate.items.map { it.name }).containsExactly("Pasta met saus")
        assertThat(estimate.assumption).isEqualTo("ongeveer 1 bord, ~450 g")
        val request = w.model.requests.single()
        assertThat(request.purpose).isEqualTo(ModelPurpose.ESTIMATE_FOOD)
        assertThat(request.system).isEqualTo(EstimatePrompts.photoSystem("nl"))
        assertThat(request.responseSchema).isEqualTo(EstimatePrompts.PHOTO_SCHEMA)
        val user = request.messages.single() as ModelMessage.User
        assertThat(user.images).containsExactly(photo)
        assertThat(user.text).isEqualTo(EstimatePrompts.photoOnlyText("nl"))
    }

    @Test
    fun `typed text next to the photo is sent as it is, trimmed`() {
        val w = world(reply(null, entry("Brood", "70", "g", "170", "7", "30", "2")))

        w.service.estimate(TEST_USER, "  twee sneetjes  ", "nl", photo)

        assertThat((w.model.requests.single().messages.single() as ModelMessage.User).text).isEqualTo("twee sneetjes")
    }

    @Test
    fun `an empty text without a photo is still INVALID_PARAMETER and the model is not called`() {
        val w = world(reply(null, entry("Brood", "70", "g", "170", "7", "30", "2")))

        assertThatThrownBy { w.service.estimate(TEST_USER, "  ", "nl") }.isInstanceOf(EstimateException::class.java)
            .extracting { (it as EstimateException).error }.isEqualTo(EstimateError.INVALID_PARAMETER)
        assertThat(w.model.requests).isEmpty()
    }

    @Test
    fun `a text estimate sends no image and the text prompt and schema, and a brand the person did not write never goes to Open Food Facts`() {
        val source = Source(listOf(peanutButter()))
        val w = world(reply(null, entry("Pindakaas", "15", "g", "90", "4", "2", "7", hint(brand = "Calvé", name = "Pindakaas"))), source)

        val estimate = w.service.estimate(TEST_USER, "pindakaas op brood", "nl")

        val request = w.model.requests.single()
        assertThat(request.system).isEqualTo(EstimatePrompts.system("nl"))
        assertThat(request.responseSchema).isEqualTo(EstimatePrompts.SCHEMA)
        assertThat((request.messages.single() as ModelMessage.User).images).isEmpty()
        assertThat(source.calls).isEmpty()
        assertThat(estimate.items.single().product).isNull()
        assertThat(estimate.items.single().kcal).isEqualTo(90.0)
    }

    // ------------------------------------------------------------------------------------------------ ADR 0029 P5: a brand in the text

    @Test
    fun `a brand the person wrote is looked up by brand and name only, and the item gets the product's nutrition (issue 9)`() {
        val source = Source(listOf(peanutButter()))
        val w = world(reply(null, entry("Brood", "70", "g", "170", "7", "30", "2"), entry("Calvé pindakaas", "15", "g", "80", "4", "2", "6", hint(brand = "Calvé", name = "pindakaas"))), source)

        val estimate = w.service.estimate(TEST_USER, "twee boterhammen met calve pindakaas bij oma", "nl")

        assertThat(source.calls).containsExactly("search:Calvé pindakaas")
        assertThat(estimate.items.map { it.product?.code }).containsExactly(null, "8710000000017")
        assertThat(estimate.items[1].copy(options = emptyList())).isEqualTo(EstimatedItem("Pindakaas", 15.0, FoodUnit.GRAM, 90.0, 3.75, 1.8, 7.5, EstimatedProduct("8710000000017", "Pindakaas", "Calvé")))
        assertThat(estimate.assumption).isNull()
    }

    @Test
    fun `a brand is recognised in the text without its capitals, accents, spaces and punctuation`() {
        for ((text, brand) in listOf("een zakje lays" to "Lay's", "blikje coca cola" to "Coca-Cola", "Ben en jerrys ijs, ben&jerrys" to "Ben & Jerry's")) {
            val source = Source()
            world(reply(null, entry("x", "15", "g", "90", "4", "2", "7", hint(brand = brand, name = "ding"))), source).service.estimate(TEST_USER, text, "nl")

            assertThat(source.calls).describedAs(text).containsExactly("search:$brand ding")
        }
    }

    @Test
    fun `without a photo a hint without a brand or a name is not looked up, and a barcode in it is ignored`() {
        for (product in listOf(hint(name = "Pindakaas"), hint(brand = "Calvé"), hint(barcode = "8710000000017", name = "Pindakaas"), hint(brand = "'", name = "Pindakaas"))) {
            val source = Source(listOf(peanutButter()))

            val item = world(reply(null, entry("Pindakaas", "15", "g", "90", "4", "2", "7", product)), source).service.estimate(TEST_USER, "calvé pindakaas", "nl").items.single()

            assertThat(source.calls).describedAs(product).isEmpty()
            assertThat(item.product).isNull()
        }
        val source = Source(listOf(peanutButter()))
        world(reply(null, entry("Pindakaas", "15", "g", "90", "4", "2", "7", hint("8710000000017", "Calvé", "Pindakaas"))), source).service.estimate(TEST_USER, "calvé pindakaas", "nl")
        assertThat(source.calls).containsExactly("search:Calvé Pindakaas")
    }

    @Test
    fun `Open Food Facts trouble never fails a text estimate either`() {
        for (kind in FoodSourceException.Kind.entries) {
            val source = Source().also { it.failure = FoodSourceException(kind) }

            val item = world(reply(null, entry("Pindakaas", "15", "g", "90", "4", "2", "7", hint(brand = "Calvé", name = "Pindakaas"))), source).service.estimate(TEST_USER, "calvé pindakaas", "nl").items.single()

            assertThat(item.product).describedAs(kind.name).isNull()
            assertThat(item.kcal).isEqualTo(90.0)
        }
    }

    // ------------------------------------------------------------------------------------------------ ADR 0029 P5.6 and P7

    @Test
    fun `an item whose kcal the person typed is never looked up, whatever product the model names (issue 229)`() {
        for (text in listOf("calvé pindakaas 90 kcal", "calvé pindakaas, 90kcal", "90 Calorieën calvé pindakaas", "calvé pindakaas (90.4 cal)", "calvé pindakaas 90 calories")) {
            for (image in listOf(null, photo)) {
                val source = Source(listOf(peanutButter()))
                val item = world(reply(null, entry("Pindakaas", "20", "g", "90", "4", "2", "7", hint(brand = "Calvé", name = "Pindakaas"))), source).service.estimate(TEST_USER, text, "nl", image).items.single()

                assertThat(source.calls).describedAs(text).isEmpty()
                assertThat(item.kcal).isEqualTo(90.0)
                assertThat(item.product).isNull()
                assertThat(item.lookupFailed).describedAs("nothing was asked, so nothing failed").isFalse()
            }
        }
    }

    @Test
    fun `kcal of another item, a weight and a word that only starts like calories do not stop the lookup`() {
        for (text in listOf("calvé pindakaas en een koek van 200 kcal", "90 g calvé pindakaas", "90 calvé pindakaas", "90 calippo en calvé pindakaas", "calvé pindakaas 1.090 kcal")) {
            val source = Source(listOf(peanutButter()))
            world(reply(null, entry("Pindakaas", "20", "g", "90", "4", "2", "7", hint(brand = "Calvé", name = "Pindakaas"))), source).service.estimate(TEST_USER, text, "nl")

            assertThat(source.calls).describedAs(text).hasSize(1)
        }
    }

    @Test
    fun `typed kcal are read with a comma, a dot for thousands and any accent form`() {
        assertThat(TypedKcal.says("stamppot 1.200 kcal", 1200.0)).isTrue()
        assertThat(TypedKcal.says("stamppot 1,200 kcal", 1200.0)).isTrue()
        assertThat(TypedKcal.says("koek 89,5 kcal", 90.0)).isTrue()
        assertThat(TypedKcal.says("koek 89,5 kcal", 895.0)).isFalse()
        assertThat(TypedKcal.says("koek 88 kcal", 90.0)).isFalse()
        assertThat(TypedKcal.says("90 calorie" + "e" + Char(0x308) + "n", 90.0)).describedAs("an e with a loose trema").isTrue()
        assertThat(TypedKcal.says("", 0.0)).isFalse()
    }

    @Test
    fun `kcal typed for one piece stand for the pieces that were eaten`() {
        assertThat(TypedKcal.says("2 boterhammen met pindakaas, 90 kcal per stuk", 180.0, count = 2.0)).isTrue()
        assertThat(TypedKcal.says("2 boterhammen met pindakaas, samen 180 kcal", 180.0, count = 2.0)).isTrue()
        assertThat(TypedKcal.says("2 boterhammen met pindakaas en een koek van 200 kcal", 180.0, count = 2.0)).isFalse()
        assertThat(TypedKcal.says("2 boterhammen met pindakaas, 90 kcal per stuk", 180.0)).describedAs("without a count nothing says there were two").isFalse()

        val source = Source(listOf(peanutButter()))
        val two = entry("Pindakaas", "40", "g", "180", "8", "4", "14", hint(brand = "Calvé", name = "Pindakaas")).removeSuffix("}") + ""","portion":{"name":"portie","grams":20,"ml":null},"count":2}"""
        val item = world(reply(null, two), source).service.estimate(TEST_USER, "2 porties calvé pindakaas, 90 kcal per portie", "nl").items.single()
        assertThat(source.calls).isEmpty()
        assertThat(item.kcal).isEqualTo(180.0)
    }

    @Test
    fun `an item says that its product could not be looked up, but not when Open Food Facts answered that it has none (P7, issue 228)`() {
        for (kind in FoodSourceException.Kind.entries) {
            val source = Source(listOf(peanutButter())).also { it.failure = FoodSourceException(kind) }
            val items = (1..3).map { entry("Pindakaas $it", "15", "g", "90", "4", "2", "7", hint(brand = "Calvé", name = "Pindakaas")) } + entry("Brood", "35", "g", "85", "3", "15", "1")

            val estimate = world(reply(null, *items.toTypedArray()), source).service.estimate(TEST_USER, "drie keer calvé pindakaas met brood", "nl")

            val failed = kind != FoodSourceException.Kind.NOT_FOUND
            assertThat(estimate.items.map { it.lookupFailed }).describedAs(kind.name).containsExactly(failed, failed, failed, false)
        }
        val nothing = world(reply(null, entry("Pindakaas", "15", "g", "90", "4", "2", "7", hint(brand = "Calvé", name = "Pindakaas")))).service.estimate(TEST_USER, "calvé pindakaas", "nl")
        assertThat(nothing.items.single().lookupFailed).describedAs("an empty answer is an answer").isFalse()
    }

    @Test
    fun `a named product beyond the three that are looked up was not asked for, so it did not fail`() {
        val items = (1..4).map { entry("Pindakaas $it", "15", "g", "90", "4", "2", "7", hint(brand = "Calvé", name = "Pindakaas")) }

        val estimate = world(reply(null, *items.toTypedArray())).service.estimate(TEST_USER, "vier keer calvé pindakaas", "nl")

        assertThat(estimate.items.map { it.lookupFailed }).containsOnly(false)
    }

    private fun found(code: Int, name: String, brand: String?, kcal: Double?, unit: FoodUnit = FoodUnit.GRAM) =
        FoodProduct("871000000%04d".format(code), name, brand, Per100(kcal, null, null, null), null, null, unit, RawJson("{}"))

    /** [own] is the model's own kcal for the 100 g or ml; without it the middle of the [results], so that it has no say. */
    private fun resolved(brand: String, name: String, results: List<FoodProduct>, unit: String = "g", own: Double? = null): EstimatedItem {
        val source = Source(results)
        val kcals = results.mapNotNull { it.per100.kcal }.sorted()
        val kcal = own ?: kcals.getOrNull((kcals.size - 1) / 2) ?: 50.0
        return world(reply(null, entry("x", "100", unit, "$kcal", "null", "null", "null", hint(brand = brand, name = name))), source).service.estimate(TEST_USER, "$brand $name", "nl").items.single()
    }

    /** The answer of the real search for "calve pindakaas" on 2026-12-16 (names, brands and kcal). */
    private val calveResults = listOf(
        found(1, "Calve pindakaas light", null, 533.3), found(2, "CALVÉ pindakaas", "CALVÉ", 669.0), found(3, "Calvé Pindakaas", "Calvé", null),
        found(4, "CALVÉ pindakaas Crunchy", "CALVÉ", 655.0), found(5, "Calvé Pindakaas stukjes pinda 1000 gram", "Calvé", 651.0), found(6, "Calvé Sinterklaas Pindakaas met kruidnootjeskruimel", "Calvé", 597.0),
    )

    @Test
    fun `the product called exactly what was named wins over its light and special kinds`() {
        assertThat(resolved("Calvé", "pindakaas", calveResults).kcal).isEqualTo(669.0)
        assertThat(resolved("Calvé", "pindakaas light", calveResults).kcal).isEqualTo(533.3)
    }

    @Test
    fun `wrong entries of the community are outvoted, and a kJ number in the kcal field does not count at all`() {
        val cola = listOf(140.0, 42.0, 42.0, 42.0, 42.3, 200.0, 38.9, 3.0, 1.0, 0.3, 42.0, 43.0).mapIndexed { i, kcal -> found(i, "Coca-Cola", "Coca Cola", kcal) }

        val item = resolved("Coca-Cola", "Coca-Cola", listOf(found(90, "Coca-Cola Zero", "Coca-Cola", 0.4)) + cola)
        assertThat(item.kcal).isEqualTo(42.0)
        assertThat(item.product?.code).isEqualTo(cola[1].code)

        assertThat(resolved("Calvé", "pindakaas", listOf(found(1, "Pindakaas", "Calvé", 4460.0), found(2, "Pindakaas", "Calvé", 650.0))).kcal).isEqualTo(650.0)
    }

    @Test
    fun `without a majority, or with different kinds and none called exactly that, the model's estimate stays`() {
        val split = listOf(found(1, "Pindakaas", "Calvé", 650.0), found(2, "Pindakaas", "Calvé", 400.0))
        val kinds = listOf(found(1, "Pindakaas light", "Calvé", 533.0), found(2, "Pindakaas crunchy", "Calvé", 655.0))

        for (results in listOf(split, kinds)) {
            val item = resolved("Calvé", "pindakaas", results, own = 600.0)
            assertThat(item.product).isNull()
            assertThat(item.kcal).isEqualTo(600.0)
        }
    }

    @Test
    fun `diet drinks that differ by a fraction of a kcal are the same product`() {
        val zero = listOf(0.3, 0.0, 1.0, 0.2).mapIndexed { i, kcal -> found(i, "Coca-Cola Zero", "Coca-Cola", kcal) }

        assertThat(resolved("Coca-Cola", "zero", zero).product?.code).isEqualTo(zero[0].code)
    }

    @Test
    fun `a brand that is already in the name is asked once`() {
        val source = Source()
        world(reply(null, entry("Cola", "330", "ml", "139", "0", "35", "0", hint(brand = "Coca-Cola", name = "Coca-Cola Zero"))), source).service.estimate(TEST_USER, "coca-cola zero", "nl")

        assertThat(source.calls).containsExactly("search:Coca-Cola Zero")
    }

    @Test
    fun `a drink in ml takes a product without a serving text per 100 ml, but not one whose serving is in grams`() {
        val noServing = found(1, "Coca-Cola", "Coca-Cola", 42.0)

        val item = resolved("Coca-Cola", "Coca-Cola", listOf(noServing), unit = "ml")
        assertThat(item.unit).isEqualTo(FoodUnit.MILLILITRE)
        assertThat(item.amount).isEqualTo(100.0)
        assertThat(item.kcal).isEqualTo(42.0)

        assertThat(resolved("Calvé", "Pindakaas", listOf(peanutButter()), unit = "ml").product).isNull()
        assertThat(resolved("Optimel", "Drink", listOf(found(1, "Drink", "Optimel", 31.0, FoodUnit.MILLILITRE)), unit = "g").product).isNull()
    }

    @Test
    fun `oil in ml keeps the model's estimate, because 100 ml of it does not weigh 100 g`() {
        val item = resolved("Bertolli", "olijfolie", listOf(found(1, "Olijfolie", "Bertolli", 822.0)), unit = "ml", own = 750.0)

        assertThat(item.product).isNull()
        assertThat(item.kcal).isEqualTo(750.0)
    }

    @Test
    fun `a glass of a named drink stays a glass, with the product's values for its ml`() {
        val glass = entry("AH halfvolle melk", "400", "ml", "190", "14", "19", "6",hint(brand = "AH", name = "halfvolle melk")).removeSuffix("}") + ""","portion":{"name":"glas","grams":null,"ml":200},"count":2}"""

        val item = world(reply(null, glass), Source(listOf(found(1, "AH halfvolle melk", "Albert Heijn", 46.0)))).service.estimate(TEST_USER, "2 glazen AH halfvolle melk", "nl").items.single()

        assertThat(item.product?.name).isEqualTo("AH halfvolle melk")
        assertThat(item.portion?.name).isEqualTo("glas")
        assertThat(item.count).isEqualTo(2.0)
        assertThat(item.unit).isEqualTo(FoodUnit.MILLILITRE)
        assertThat(item.amount).isEqualTo(400.0)
        assertThat(item.kcal).isEqualTo(184.0)
    }

    @Test
    fun `a brand typed without its apostrophe finds the product that has it`() {
        for (product in listOf(found(1, "Naturel", "Lay's", 536.0), found(1, "Lay's Naturel", null, 536.0), found(1, "Lays naturel", "Lay's", 536.0))) {
            assertThat(resolved("Lays", "naturel", listOf(product)).product?.name).isEqualTo(product.name)
        }
    }

    @Test
    fun `a brand is a whole word - Bio is not named in biologische melk, nor found in a product of that name`() {
        val source = Source(listOf(found(1, "Biologische melk", "Campina", 46.0)))
        world(reply(null, entry("Melk", "200", "ml", "90", "7", "9", "3", hint(brand = "Bio", name = "melk"))), source).service.estimate(TEST_USER, "glas biologische melk", "nl")
        assertThat(source.calls).isEmpty()

        assertThat(resolved("Bio", "melk", source.found).product).isNull()
    }

    /** The answer of the real search for "Lidl 100% pindakaas" on 2026-12-16; the 65.9 is a typing error of the community. */
    @Test
    fun `a shop instead of a brand finds the product that has the shop in its name`() {
        val results = listOf(found(1, "100% Pindakaas Met Stukjes Pinda XXL", "Maribel", 65.9), found(2, "Lidl 100% Pindakaas Naturel", "Vita D Or", 639.0))

        val item = resolved("Lidl", "100% pindakaas", results, own = 600.0)

        assertThat(item.product?.name).isEqualTo("Lidl 100% Pindakaas Naturel")
        assertThat(item.kcal).isEqualTo(639.0)
    }

    /** The answers of the real searches for "Jumbo kipfilet" and "AH kipfilet" on 2026-12-16 (the results with kcal, the AH ones shortened). */
    @Test
    fun `of many kinds the plain one is chosen, and without a plain one the model's estimate stays`() {
        val jumbo = listOf(
            found(1, "Kipfilet Jumbo", "Jumbo", 110.0), found(2, "Biologisch kipfilet - Jumbo - Jumbo", null, 126.7), found(3, "Gerookte Kipfilet Jumbo", "Jumbo", 116.0),
            found(4, "Gerookte Kipfilet Jumbo", "Jumbo", 105.0), found(5, "Jumbo Scharrel Kipfilet Gerookt 135 g", "Jumbo", 124.0), found(6, "Kipfilet By Jumbo", "Jumbo", 106.0),
        )
        val ah = listOf(
            found(1, "AH bio Kipfilet", "Albert Heijn", 126.0), found(2, "Ah Vvb Kipfilet", "Ah To Go", 234.0), found(3, "Scharrel kipfilet", "Albert Heijn", 114.0),
            found(4, "Kipfilet curry ah", null, 138.0), found(5, "AH Roasted Kipfilet", "Albert Heijn", 110.0), found(6, "Gebraden kipfilet ah", "Ah", 109.0),
        )

        assertThat(resolved("Jumbo", "kipfilet", jumbo).product?.name).isEqualTo("Kipfilet Jumbo")
        assertThat(resolved("Jumbo", "gerookte kipfilet", jumbo).product).isNull() // two of them, 116 and 105: just over 10% apart
        assertThat(resolved("AH", "kipfilet", ah).product).isNull()
    }

    private fun FoodProduct.with(kcal: Double, protein: Double?, carbs: Double?, fat: Double?) = copy(per100 = Per100(kcal, protein, carbs, fat))

    @Test
    fun `an entry whose kcal contradicts its own macros never becomes the item, alone or next to a good one of another name`() {
        val typo = found(1, "Pindakaas", "Calvé", null).with(65.9, 25.0, 12.0, 50.0)

        assertThat(resolved("Calvé", "pindakaas", listOf(typo)).product).isNull()
        val beside = resolved("Calvé", "pindakaas", listOf(typo, found(2, "Calvé Pindakaas met noten", "Calvé", 650.0)))
        assertThat(beside.product).isNull()
        assertThat(beside.optionNames()).containsExactly("Calvé Pindakaas met noten", "coach")
        assertThat(resolved("Calvé", "pindakaas", listOf(typo, found(2, "Pindakaas", "Calvé", 650.0)), own = 600.0).kcal).isEqualTo(650.0) // it has no vote either
    }

    @Test
    fun `a product far from the model's own kcal is offered, not taken`() {
        for ((product, own) in listOf(
            found(1, "Kipfilet", "Jumbo", 460.0) to 110.0, // kJ in the kcal field
            found(1, "Kipfilet", "Jumbo", 0.0) to 110.0,
            found(1, "Kipfilet", "Jumbo", 221.0) to 110.0,
        )) {
            val item = resolved("Jumbo", "kipfilet", listOf(product), own = own)
            assertThat(item.product).describedAs("$product").isNull()
            assertThat(item.kcal).isEqualTo(own)
            assertThat(item.optionNames()).containsExactly("Kipfilet", "coach")
        }
        assertThat(resolved("Jumbo", "kipfilet", listOf(found(1, "Kipfilet", "Jumbo", 220.0)), own = 110.0).kcal).isEqualTo(220.0)
        assertThat(resolved("Jumbo", "ijsthee", listOf(found(1, "IJsthee", "Jumbo", 2.0)), own = 20.0).kcal).isEqualTo(2.0) // drinks: a few kcal apart is not far
    }

    @Test
    fun `without a kcal per 100 of the model nothing is far`() {
        val item = world(reply(null, entry("Pindakaas", "1", "serving", "900", "null", "null", "null", hint(brand = "Calvé", name = "pindakaas"))), Source(listOf(peanutButter())))
            .service.estimate(TEST_USER, "calvé pindakaas", "nl").items.single()

        assertThat(item.kcal).isEqualTo(90.0)
    }

    @Test
    fun `a barcode whose product has an impossible kcal leaves it to the search, and a sweetener is no such thing`() {
        fun scanned(product: FoodProduct, kcal: String, vararg searched: FoodProduct) =
            world(reply(null, entry("x", "100", "g", kcal, "null", "null", "null", hint(barcode = product.code, brand = "Calvé", name = "pindakaas"))), Source(listOf(product), searched.toList()))
                .service.estimate(TEST_USER, "", "nl", photo).items.single()
        val typo = peanutButter(kcal = 65.9)

        assertThat(scanned(typo, "600", peanutButter("5000000000008")).product?.code).isEqualTo("5000000000008")
        assertThat(scanned(typo, "600").product).isNull()
        assertThat(scanned(peanutButter().with(240.0, 0.0, 97.0, 0.0), "250").kcal).isEqualTo(240.0) // polyols carry less than 4 kcal per gram

        val kilojoules = peanutButter().with(2500.0 / 9, null, null, null) // possible, but no macro confirms it
        val item = scanned(kilojoules, "600", peanutButter("5000000000008", kcal = 610.0))
        assertThat(item.kcal).isEqualTo(610.0)
        assertThat(item.options.map { it.product?.code }).containsExactly("5000000000008", "8710000000017", null) // what was scanned can still be chosen
        assertThat(scanned(peanutButter().copy(unit = FoodUnit.MILLILITRE), "600", peanutButter("5000000000008")).product?.code).isEqualTo("5000000000008") // no grams of it
        assertThat(scanned(kilojoules, "600").let { it.product to it.options.first().product?.code }).isEqualTo(null to "8710000000017")
        assertThat(scanned(kilojoules, "300").product?.code).isEqualTo("8710000000017")
    }

    @Test
    fun `a scanned product of an item in servings is never far, and one that is in doubt is offered without a name too`() {
        val beer = FoodProduct("8710000000017", "Pils", "Merk", Per100(43.0, 0.4, 3.1, 0.0), 330.0, "330 ml", FoodUnit.MILLILITRE, RawJson("{}"))
        val can = world(reply(null, entry("Bier", "1", "serving", "140", "1", "10", "0", hint(barcode = beer.code))), Source(listOf(beer))).service.estimate(TEST_USER, "", "nl", photo).items.single()
        assertThat(can.product?.code).isEqualTo(beer.code)

        val doubtful = found(1, "Kipfilet", "Jumbo", 460.0).copy(code = "8710000000017")
        val item = world(reply(null, entry("Kip", "100", "g", "110", "null", "null", "null", hint(barcode = doubtful.code))), Source(listOf(doubtful))).service.estimate(TEST_USER, "", "nl", photo).items.single()
        assertThat(item.product).isNull()
        assertThat(item.optionNames()).containsExactly("Kipfilet", "coach")
    }

    @Test
    fun `a result in a unit that cannot be computed does not hide one that can`() {
        val perSpoon = found(1, "AH Knoflooksaus", "Albert Heijn", 400.0, FoodUnit.MILLILITRE)

        assertThat(resolved("AH", "knoflooksaus", listOf(perSpoon, found(2, "AH Knoflooksaus", "Albert Heijn", 400.0))).product?.code).endsWith("2")
        assertThat(resolved("AH", "knoflooksaus", listOf(perSpoon)).options).isEmpty()
    }

    @Test
    fun `one product of another kind is offered, not taken`() {
        for ((brand, product) in listOf("AH" to found(1, "AH Vegetarische kipfilet", "Albert Heijn", 179.0), "Calvé" to found(1, "Calve kipfilet light", null, 100.0))) {
            val item = resolved(brand, "kipfilet", listOf(product), own = 120.0)

            assertThat(item.product).describedAs(product.name).isNull()
            assertThat(item.kcal).isEqualTo(120.0)
            assertThat(item.optionNames()).containsExactly(product.name, "coach")
        }
    }

    @Test
    fun `a pack size in the name is not another kind`() {
        for (name in listOf("Calvé Pindakaas 350 g", "Pindakaas 350g", "Pindakaas 1,5 kg", "Pindakaas 6 x 350 g", "Pindakaas 6x350g", "Pindakaas 1 ltr")) {
            assertThat(resolved("Calvé", "pindakaas", listOf(found(1, name, "Calvé", 650.0))).product?.name).isEqualTo(name)
        }
        assertThat(resolved("Calvé", "pindakaas", listOf(found(1, "Pindakaas 30% minder vet", "Calvé", 500.0))).product).isNull()
    }

    @Test
    fun `of the products that agree the one with its macros is taken`() {
        val item = resolved("Jumbo", "kipfilet", listOf(found(1, "Kipfilet", "Jumbo", 110.0), found(2, "Kipfilet", "Jumbo", null).with(111.0, 24.7, 0.0, 1.2)))

        assertThat(item.kcal).isEqualTo(111.0)
        assertThat(item.proteinG).isEqualTo(24.7)
    }

    @Test
    fun `the size of a pack is never a number somebody named`() {
        for ((brand, name, product) in listOf(
            Triple("Campina", "melk 1,5%", found(1, "Campina Melk 1,5 l", "Campina", 62.0)),
            Triple("Heineken", "Heineken 0.0", found(1, "Heineken 0,5 l", "Heineken", 42.0)),
        )) {
            assertThat(resolved(brand, name, listOf(product)).product).describedAs(name).isNull()
        }
        assertThat(resolved("Heineken", "Heineken 0.0", listOf(found(1, "Heineken 0.0 0,33 l", "Heineken", 21.0))).kcal).isEqualTo(21.0)
        assertThat(resolved("Calvé", "pindakaas 350 g", listOf(found(1, "Calvé Pindakaas 650 g", "Calvé", 650.0))).kcal).isEqualTo(650.0)
    }

    @Test
    fun `another kind that stands only in the brand is offered, not taken`() {
        for ((brand, name, product) in listOf(
            Triple("Pepsi", "Pepsi", found(1, "Pepsi Max", "Pepsi Max", 0.4)),
            Triple("Pepsi", "Pepsi", found(1, "Pepsi Max", "Pepsi", 0.4).copy(otherBrands = listOf("Pepsi Max"))),
            Triple("AH", "gehakt", found(1, "Terra Gehakt", "AH Terra", 160.0)),
            Triple("AH", "gehakt", found(1, "Gehakt", "AH Terra", 160.0)),
            Triple("Lidl", "gehakt", found(1, "Gehakt", "Vemondo", 160.0).copy(otherBrands = listOf("Lidl"))),
            Triple("Lidl", "gehakt", found(1, "Gehakt", "Lidl", 160.0).copy(otherBrands = listOf("Vemondo"))),
            Triple("Jumbo", "gehakt", found(1, "Jumbo Lekker Veggie Gehakt", "Jumbo", 170.0).copy(otherBrands = listOf("Lekker Veggie"))),
            Triple("AH", "gehakt", found(1, "AH Terra Gehakt", "Albert Heijn", 170.0).copy(otherBrands = listOf("Terra"))),
            Triple("Lidl", "gehakt", found(1, "Vemondo Gehakt Lidl", "Vemondo", 170.0).copy(otherBrands = listOf("Lidl"))),
        )) {
            val item = resolved(brand, name, listOf(product))
            assertThat(item.product).describedAs("$product").isNull()
            assertThat(item.optionNames()).describedAs("$product").containsExactly(product.name, "coach")
        }
        assertThat(resolved("Pepsi", "Pepsi Max", listOf(found(1, "Pepsi Max", "Pepsi Max", 0.4))).kcal).isEqualTo(0.4)
    }

    @Test
    fun `the company behind a brand is not another kind, and products with only the plain name can stop a wrong entry`() {
        fun calve(code: Int, kcal: Double, vararg other: String) = found(code, "Pindakaas", "Calvé", kcal).copy(otherBrands = other.toList())
        assertThat(resolved("Calvé", "pindakaas", listOf(calve(1, 650.0, "Unilever"))).kcal).isEqualTo(650.0)
        assertThat(resolved("Calvé", "pindakaas", listOf(calve(1, 400.0), calve(2, 650.0, "Unilever"), calve(3, 650.0, "Unilever")), own = 600.0).kcal).isEqualTo(650.0)

        val company = found(2, "Pindakaas", "Calvé Company", 650.0)
        val item = resolved("Calvé", "pindakaas", listOf(calve(1, 400.0), company, company.copy(code = "8710000000003", per100 = company.per100.copy(kcal = 640.0))), own = 600.0)
        assertThat(item.product).isNull()
        assertThat(item.options).hasSize(3)
    }

    /** The answers of the real searches of 2026-12-16: name, brands, kcal per 100 (only the results with a kcal). */
    @Test
    fun `real answers of Open Food Facts - what is taken and what is offered first`() {
        fun hit(code: Int, name: String, kcal: Double, vararg brands: String) = found(code, name, brands.firstOrNull(), kcal).copy(otherBrands = brands.drop(1))
        val ahPeanut = listOf(
            hit(1, "AH Pindakaas naturel", 643.0, "Albert Heijn"), hit(2, "AH Smeuïge pindakaas", 640.0, "Albert Heijn"), hit(3, "AH Terra 100% pindakaas", 630.0, "Albert Heyn"),
            hit(4, "AH Terra Plantaardig 100% pindakaas naturel", 579.0, "Albert Heijn Terra"), hit(5, "Pindakaas 100% naturel", 630.0, "Albert Heijn Terra"),
            hit(6, "Smeuïge pindakaas met stukjes pinda", 640.0, "Albert Heijn"), hit(7, "AH Smeuïge pindakaas met honing", 637.0, "Albert Heijn"),
        )
        val jumboMince = listOf(
            hit(1, "Mager Gehakt JUMBO", 197.0, "Jumbo"), hit(2, "Jumbo Plantaardige Gehakte Kruimige Stukjes 200 g", 139.0, "Jumbo"), hit(3, "Gehakt Balletjes Jumbo", 259.0, "Jumbo"), hit(4, "Jumbo Mix voor Gehakt met Uitjes 40 g", 312.5, "Jumbo"),
        )
        val cola = listOf(
            hit(1, "Coca Cola", 43.0, "Coke Zero"), hit(2, "Coca-Cola Original Taste", 42.0, "Coca-Cola"), hit(3, "Cola - Coca-cola", 43.0, "Granini"), hit(4, "Coca-Cola", 42.0, "coca-cola"), hit(5, "Coca Cola", 140.0, "coca"),
            hit(6, "Coca-Cola", 42.0, "coca-cola"), hit(7, "Coca-Cola", 42.3, "Coca-Cola"), hit(8, "Coca Cola", 200.0, "coca-cola"), hit(9, "Coca Cola", 38.9, "Coca-Cola", "Coca-Cola Original Taste"),
            hit(10, "Coca cola", 1.0, "coca-cola-citron"), hit(11, "Coca-Cola", 0.3, "coca-cola-sans-sucres"),
        )
        val pepsi = listOf(42.3, 18.0, 28.2, 18.0, 18.0, 27.0, 42.3, 27.0).mapIndexed { i, kcal -> hit(i, "Pepsi", kcal, "Pepsi") } + hit(20, "Pepsi", 18.0, "Pepsi Austria")

        assertThat(resolved("AH", "pindakaas", ahPeanut).product?.name).isEqualTo("AH Pindakaas naturel")
        val hundred = resolved("AH", "100% pindakaas", ahPeanut)
        assertThat(hundred.product).isNull() // its own kinds are all "Terra"
        assertThat(hundred.optionNames().first()).isEqualTo("Pindakaas 100% naturel")
        assertThat(resolved("Jumbo", "gehakt", jumboMince).product).isNull()
        assertThat(resolved("Coca-Cola", "Coca-Cola", cola, own = 42.0).kcal).isBetween(42.0, 43.0)
        assertThat(resolved("Pepsi", "Pepsi", pepsi, own = 42.0).product).isNull() // three recipes of three countries
    }

    @Test
    fun `the product with the plain name is always one of the options, however many kinds come before it`() {
        val kinds = listOf("bio", "vvb", "curry", "roasted", "gebraden", "cajun").mapIndexed { i, kind -> found(i, "AH $kind kipfilet", "Albert Heijn", 110.0 + 20 * i) }

        val item = resolved("AH", "kipfilet", kinds + found(9, "AH kipfilet", "Albert Heijn", 460.0), own = 110.0)

        assertThat(item.product).isNull()
        assertThat(item.optionNames().first()).isEqualTo("AH kipfilet")
    }

    @Test
    fun `known macros that carry more energy than the kcal refuse a product, also when one is missing`() {
        val typo = found(1, "Pindakaas", "Calvé", null).with(65.9, 25.0, null, 50.0)
        assertThat(resolved("Calvé", "pindakaas", listOf(typo)).options).isEmpty()

        assertThat(resolved("Calvé", "pindakaas", listOf(typo.with(650.0, 25.0, null, 50.0))).kcal).isEqualTo(650.0)
    }

    @Test
    fun `an article in front of the brand says nothing`() {
        assertThat(resolved("de Lidl", "pindakaas", listOf(found(1, "Pindakaas", "Lidl", 620.0))).kcal).isEqualTo(620.0)
        assertThat(resolved("De Ruijter", "hagelslag", listOf(found(1, "De Ruijter Hagelslag", "Ruijter", 450.0))).kcal).isEqualTo(450.0)
        assertThat(resolved("De Ruijter", "hagelslag", listOf(found(1, "Hagelslag", "De Ruijter", 450.0))).kcal).isEqualTo(450.0)
    }

    @Test
    fun `AH is Albert Heijn, in the text and in the product, and a shop beside another brand is offered`() {
        for ((brand, label) in listOf("AH" to "Albert Heijn", "Albert Heijn" to "AH", "Albert Heijn" to "Albert-Heijn")) {
            assertThat(resolved(brand, "pindakaas", listOf(found(1, "Pindakaas", label, 620.0))).kcal).describedAs("$brand $label").isEqualTo(620.0)
        }
        val source = Source()
        world(reply(null, entry("x", "15", "g", "90", "4", "2", "7", hint(brand = "AH", name = "pindakaas"))), source).service.estimate(TEST_USER, "pindakaas van albert heijn", "nl")
        assertThat(source.calls).containsExactly("search:AH pindakaas")

        val maribel = resolved("Lidl", "pindakaas", listOf(found(1, "Pindakaas", "Maribel", 601.0).copy(otherBrands = listOf("Lidl"))))
        assertThat(maribel.product).isNull()
        assertThat(maribel.options.first().product?.brand).isEqualTo("Maribel")
    }

    @Test
    fun `a label without a brand needs all its results to agree`() {
        fun photo(vararg results: FoodProduct) = world(reply(null, entry("x", "100", "g", "310", "null", "null", "null", hint(name = "ontbijtkoek"))), Source(results.toList())).service.estimate(TEST_USER, "", "nl", photo).items.single()

        assertThat(photo(found(1, "Ontbijtkoek", "Peijnenburg", 300.0), found(2, "Ontbijtkoek gember", "Huismerk", 310.0)).kcal).isEqualTo(300.0)
        assertThat(photo(found(1, "Ontbijtkoek", "Peijnenburg", 300.0), found(2, "Ontbijtkoek gember", "Huismerk", 350.0)).product).isNull()
    }

    // ------------------------------------------------------------------------------------------------ ADR 0029 P6: the products to choose from

    private fun EstimatedItem.optionNames() = options.map { if (it.product == null) "coach" else it.name }

    @Test
    fun `a clear product comes first in its options, then the other products, then the coach's own estimate for the same amount`() {
        val item = resolved("Lidl", "100% pindakaas", listOf(found(1, "100% Pindakaas Met Stukjes Pinda XXL", "Maribel", 601.0), found(2, "Lidl 100% Pindakaas Naturel", "Vita D Or", 639.0), found(3, "Hagelslag", "Lidl", 450.0)), own = 610.0)

        assertThat(item.optionNames()).containsExactly("Lidl 100% Pindakaas Naturel", "100% Pindakaas Met Stukjes Pinda XXL", "coach")
        assertThat(item.options.first()).isEqualTo(item.copy(options = emptyList()))
        assertThat(item.options.map { it.amount }).containsOnly(100.0)
        assertThat(item.options.last().kcal).isEqualTo(610.0)
        assertThat(item.options.flatMap { it.options }).isEmpty()
    }

    @Test
    fun `without a clear product the coach's estimate stays the item and the kinds are offered, at most 6`() {
        val kinds = listOf("bio" to 126.0, "vvb" to 234.0, "curry" to 138.0, "roasted" to 110.0, "gebraden" to 109.0, "cajun" to 120.0, "gerookt" to 105.0).mapIndexed { i, (kind, kcal) -> found(i, "AH $kind kipfilet", "Albert Heijn", kcal) }

        val item = resolved("AH", "kipfilet", kinds, own = 112.0)

        assertThat(item.product).isNull()
        assertThat(item.kcal).isEqualTo(112.0)
        assertThat(item.optionNames()).containsExactly("AH bio kipfilet", "AH vvb kipfilet", "AH curry kipfilet", "AH roasted kipfilet", "AH gebraden kipfilet", "AH cajun kipfilet", "coach")
    }

    @Test
    fun `no option for a product without kcal, with kcal that contradicts its macros, twice the same, outvoted, or that cannot be computed for the amount`() {
        val typo = found(1, "Pindakaas crunchy", "Calvé", 65.9).let { it.copy(per100 = Per100(65.9, 25.0, 12.0, 50.0)) }
        val results = listOf(
            typo, found(2, "Pindakaas", "Calvé", 650.0), found(3, "Pindakaas", "Calvé", 660.0), found(4, "PINDAKAAS", "calvé", 400.0), found(5, "Pindakaas mini", "Calvé", null),
            found(6, "Pindakaas light", "Calvé", 533.0), found(7, "Calvé pindakaas light", "Calvé", 530.0), found(8, "Pindakaas drink", "Calvé", 60.0, FoodUnit.MILLILITRE),
        )

        assertThat(resolved("Calvé", "pindakaas", results).options.map { it.product?.code?.takeLast(1) }).containsExactly("2", "6", null)
    }

    @Test
    fun `an item has no options when nothing was found, nothing fits or Open Food Facts failed`() {
        assertThat(resolved("Calvé", "pindakaas", emptyList()).options).isEmpty()
        assertThat(resolved("Calvé", "pindakaas", listOf(found(1, "Hagelslag", "De Ruijter", 450.0))).options).isEmpty()
        val source = Source(listOf(peanutButter())).also { it.failure = FoodSourceException(FoodSourceException.Kind.UNAVAILABLE) }
        assertThat(world(reply(null, entry("Pindakaas", "15", "g", "90", "4", "2", "7", hint(brand = "Calvé", name = "Pindakaas"))), source).service.estimate(TEST_USER, "calvé pindakaas", "nl").items.single().options).isEmpty()
    }

    @Test
    fun `an option keeps the portion and count of the item`() {
        val slices = entry("AH kipfilet", "40", "g", "44", "9", "0", "1", hint(brand = "AH", name = "kipfilet")).removeSuffix("}") + ""","portion":{"name":"plakje","grams":10,"ml":null},"count":4}"""

        val item = world(reply(null, slices), Source(listOf(found(1, "AH bio Kipfilet", null, 126.0), found(2, "AH Kipfilet curry", null, 160.0)))).service.estimate(TEST_USER, "4 plakjes AH kipfilet", "nl").items.single()

        assertThat(item.optionNames()).containsExactly("AH bio Kipfilet", "AH Kipfilet curry", "coach")
        assertThat(item.options.map { it.portion?.name to it.count }).containsOnly("plakje" to 4.0)
        assertThat(item.options.map { it.kcal }).containsExactly(50.4, 64.0, 44.0)
    }

    @Test
    fun `both text prompts ask for a brand only when the person names one`() {
        assertThat(EstimatePrompts.system("nl")).contains(EstimatePrompts.BRAND_NL).contains("Verzin nooit een merk").contains("Open Food Facts")
        assertThat(EstimatePrompts.system("en")).contains(EstimatePrompts.BRAND_EN).contains("Never make up a brand").contains("Open Food Facts")
        val product = ((((MiniJson.parse(EstimatePrompts.SCHEMA) as Map<*, *>)["properties"] as Map<*, *>)["items"] as Map<*, *>)["items"] as Map<*, *>).let { (it["properties"] as Map<*, *>)["product"] as Map<*, *> }
        assertThat(product["type"] as List<*>).containsExactly("object", "null")
        assertThat(product["required"] as List<*>).containsExactly("brand", "name")
    }

    @Test
    fun `the model naming a brand and product is resolved in Open Food Facts and the item is per-100 nutrition times the amount`() {
        val source = Source(listOf(peanutButter()))
        val w = world(reply("een gebruikelijke portie: 1 boterham, ~15 g", entry("Calvé Pindakaas", "15", "g", "90", "4", "2", "7", hint(brand = "Calvé", name = "Pindakaas"))), source)

        val estimate = w.service.estimate(TEST_USER, "", "nl", photo)

        assertThat(source.calls).containsExactly("search:Calvé Pindakaas") // brand and name only: never the photo
        val item = estimate.items.single()
        assertThat(item.copy(options = emptyList())).isEqualTo(EstimatedItem("Pindakaas", 15.0, FoodUnit.GRAM, 90.0, 3.75, 1.8, 7.5, EstimatedProduct("8710000000017", "Pindakaas", "Calvé")))
        assertThat(estimate.assumption).isEqualTo("een gebruikelijke portie: 1 boterham, ~15 g")
    }

    private fun entryWithMicros(micros: String) =
        entry("Calvé Pindakaas", "15", "g", "90", "4", "2", "7", hint(brand = "Calvé", name = "Pindakaas")).removeSuffix("}") + ""","micros":$micros}"""

    @Test
    fun `per nutrient the label value of a resolved product wins over the model and the model fills the gaps (ADR 0041 V7)`() {
        val labelled = peanutButter().let { it.copy(per100 = it.per100.copy(micros = Micros(mapOf(Micro.VITAMIN_E to 10.0, Micro.IRON to 2.0)))) }
        val w = world(reply(null, entryWithMicros("""[{"id":"vitaminE","amount":99},{"id":"vitaminB3","amount":3},{"id":"calcium","amount":40}]""")), Source(listOf(labelled)))

        val item = w.service.estimate(TEST_USER, "", "nl", photo).items.single()

        assertThat(item.product?.code).isEqualTo("8710000000017")
        // 15 g: vitamin E 10 x 15 / 100 = 1.5 (not the model's 99), iron 0.3 only from the label; B3 and calcium only from the model
        assertThat(item.micros).isEqualTo(Micros(mapOf(Micro.VITAMIN_E to 1.5, Micro.IRON to 0.3, Micro.VITAMIN_B3 to 3.0, Micro.CALCIUM to 40.0)))
    }

    private fun entryWithNova(nova: String) =
        entry("Calvé Pindakaas", "15", "g", "90", "4", "2", "7", hint(brand = "Calvé", name = "Pindakaas")).removeSuffix("}") + ""","nova":$nova}"""

    @Test
    fun `row 2 - a resolved product's own NOVA group wins over the model's with source OFF`() {
        val w = world(reply(null, entryWithNova("1")), Source(listOf(peanutButter().copy(novaGroup = 4))))

        assertThat(w.service.estimate(TEST_USER, "", "nl", photo).items.single().nova).isEqualTo(Nova(4, NovaSource.OFF))
    }

    @Test
    fun `row 2 - a resolved product without a NOVA group keeps the model's as ESTIMATE, and none stays unknown`() {
        val modelKnows = world(reply(null, entryWithNova("3")), Source(listOf(peanutButter())))
        val nobodyKnows = world(reply(null, entryWithNova("null")), Source(listOf(peanutButter())))

        assertThat(modelKnows.service.estimate(TEST_USER, "", "nl", photo).items.single().nova).isEqualTo(Nova(3, NovaSource.ESTIMATE))
        assertThat(nobodyKnows.service.estimate(TEST_USER, "", "nl", photo).items.single().nova).isNull()
    }

    @Test
    fun `a resolved product without label micros keeps the model's, and a label value above the bound falls back to the model's`() {
        val plain = world(reply(null, entryWithMicros("""[{"id":"zinc","amount":0.5}]""")), Source(listOf(peanutButter())))
        assertThat(plain.service.estimate(TEST_USER, "", "nl", photo).items.single().micros).isEqualTo(Micros(mapOf(Micro.ZINC to 0.5)))

        val absurd = peanutButter().let { it.copy(per100 = it.per100.copy(micros = Micros(mapOf(Micro.ZINC to 90000.0)))) } // 15 g: 13500 mg, above the 100 mg bound
        val bounded = world(reply(null, entryWithMicros("""[{"id":"zinc","amount":0.5}]""")), Source(listOf(absurd)))
        assertThat(bounded.service.estimate(TEST_USER, "", "nl", photo).items.single().micros).isEqualTo(Micros(mapOf(Micro.ZINC to 0.5)))
    }

    @Test
    fun `a barcode read from the label is looked up first`() {
        val source = Source(listOf(peanutButter()))
        val w = world(reply(null, entry("Pindakaas", "30", "g", "180", "8", "4", "14", hint(barcode = "8710000000017", brand = "Calvé", name = "Pindakaas"))), source)

        val estimate = w.service.estimate(TEST_USER, "", "nl", photo)

        assertThat(source.calls).containsExactly("product:8710000000017")
        assertThat(estimate.items.single().kcal).isEqualTo(180.0)
        assertThat(estimate.items.single().product?.code).isEqualTo("8710000000017")
    }

    @Test
    fun `a barcode that is not found falls back to the brand and name search`() {
        val source = Source(listOf(peanutButter()))
        val w = world(reply(null, entry("Pindakaas", "15", "g", "90", "4", "2", "7", hint(barcode = "1234567890128", brand = "Calvé", name = "Pindakaas"))), source)

        val estimate = w.service.estimate(TEST_USER, "", "nl", photo)

        assertThat(source.calls).containsExactly("product:1234567890128", "search:Calvé Pindakaas")
        assertThat(estimate.items.single().product?.name).isEqualTo("Pindakaas")
    }

    @Test
    fun `a barcode whose check digit is wrong is never looked up, the brand and name search decides`() {
        val source = Source(listOf(peanutButter()))
        val w = world(reply(null, entry("Pindakaas", "15", "g", "90", "4", "2", "7", hint(barcode = "8710000000011", brand = "Calvé", name = "Pindakaas"))), source)

        val item = w.service.estimate(TEST_USER, "", "nl", photo).items.single()

        assertThat(source.calls).containsExactly("search:Calvé Pindakaas")
        assertThat(item.product?.code).isEqualTo("8710000000017")
    }

    @Test
    fun `a barcode result that does not match the brand and name that were read falls back to the search`() {
        val hagelslag = FoodProduct("8710000000017", "Hagelslag", "De Ruijter", Per100(450.0, 5.0, 70.0, 15.0), null, null, FoodUnit.GRAM, RawJson("{}"))
        val other = peanutButter("5000000000008") // found by the search only
        val source = Source(listOf(hagelslag), searchFound = listOf(other))
        val w = world(reply(null, entry("Pindakaas", "15", "g", "90", "4", "2", "7", hint(barcode = "8710000000017", brand = "Calvé", name = "Pindakaas"))), source)

        val item = w.service.estimate(TEST_USER, "", "nl", photo).items.single()

        assertThat(source.calls).containsExactly("product:8710000000017", "search:Calvé Pindakaas")
        assertThat(item.product?.code).isEqualTo("5000000000008")
    }

    @Test
    fun `a barcode alone, with no brand or name read, is accepted as the product`() {
        val source = Source(listOf(peanutButter()))
        val w = world(reply(null, entry("Iets", "15", "g", "90", "4", "2", "7", hint(barcode = "8710000000017"))), source)

        assertThat(w.service.estimate(TEST_USER, "", "nl", photo).items.single().product?.code).isEqualTo("8710000000017")
    }

    @Test
    fun `at most 3 product hints are looked up, the rest keep the model's estimate`() {
        val source = Source(listOf(peanutButter()))
        val items = (1..5).map { entry("Pindakaas $it", "15", "g", "90", "4", "2", "7", hint(brand = "Calvé", name = "Pindakaas")) }
        val w = world(reply(null, *items.toTypedArray()), source)

        val estimate = w.service.estimate(TEST_USER, "", "nl", photo)

        assertThat(source.calls).hasSize(3)
        assertThat(estimate.items.map { it.product != null }).containsExactly(true, true, true, false, false)
    }

    @Test
    fun `the first unavailable or rate limited answer stops all further lookups of the estimate`() {
        for (kind in listOf(FoodSourceException.Kind.UNAVAILABLE, FoodSourceException.Kind.RATE_LIMITED)) {
            val source = Source(listOf(peanutButter())).also { it.failure = FoodSourceException(kind) }
            val items = (1..3).map { entry("Pindakaas $it", "15", "g", "90", "4", "2", "7", hint(brand = "Calvé", name = "Pindakaas")) }
            val w = world(reply(null, *items.toTypedArray()), source)

            val estimate = w.service.estimate(TEST_USER, "", "nl", photo)

            assertThat(source.calls).describedAs(kind.name).hasSize(1)
            assertThat(estimate.items).hasSize(3)
        }
    }

    @Test
    fun `a successful photo estimate uses exactly one daily slot`() {
        val clock = clockAt()
        val profiles = FakeProfiles().also { it.rows[TEST_USER] = CoachProfile(enabled = true) }
        val good = FakeLanguageModel.replying(reply(null, entry("Brood", "70", "g", "170", "7", "30", "2")))
        val service = FoodEstimateService(profiles, FakeLanguageModels(good), EstimateLimits(), clock, ZONE, 2)

        service.estimate(TEST_USER, "", "nl", photo)
        service.estimate(TEST_USER, "", "nl", photo)

        assertThatThrownBy { service.estimate(TEST_USER, "", "nl", photo) }.isInstanceOf(EstimateException::class.java)
            .extracting { (it as EstimateException).error }.isEqualTo(EstimateError.ESTIMATE_DAILY_LIMIT)
    }

    @Test
    fun `a text estimate never carries an assumption, even when the model writes one`() {
        val w = world(reply("ik nam aan", entry("Brood", "70", "g", "170", "7", "30", "2")))

        assertThat(w.service.estimate(TEST_USER, "brood", "nl").assumption).isNull()
    }

    @Test
    fun `only well-formed EAN-8, UPC-A and EAN-13 numbers are valid barcodes`() {
        assertThat(listOf("8710000000017", "4006381333931", "036000291452", "96385074").map(Gtin::isValid)).containsOnly(true)
        assertThat(listOf("8710000000011", "123", "871000000001", "87100000000170", "abcdefgh", "").map(Gtin::isValid)).containsOnly(false)
    }

    @Test
    fun `an item counted in servings uses the product's serving size`() {
        val source = Source(listOf(peanutButter(servingG = 15.0)))
        val w = world(reply(null, entry("Pindakaas", "2", "serving", "180", "8", "4", "14", hint(brand = "Calvé", name = "Pindakaas"))), source)

        val item = w.service.estimate(TEST_USER, "", "nl", photo).items.single()

        assertThat(item.unit).isEqualTo(FoodUnit.GRAM)
        assertThat(item.amount).isEqualTo(30.0)
        assertThat(item.kcal).isEqualTo(180.0)
    }

    @Test
    fun `results that do not clearly fit leave the model's own estimate and mark nothing as a product`() {
        val other = FoodProduct("1", "Hagelslag", "De Ruijter", Per100(450.0, 5.0, 70.0, 15.0), null, null, FoodUnit.GRAM, RawJson("{}"))
        // same words, different nutrition (each in line with its own macros): not clear
        val differing = listOf(peanutButter("11", kcal = 600.0), peanutButter("22").with(400.0, 20.0, 35.0, 20.0))
        for (found in listOf(listOf(other), differing, emptyList())) {
            val w = world(reply(null, entry("Pindakaas", "15", "g", "90", "4", "2", "7", hint(brand = "Calvé", name = "Pindakaas"))), Source(found))

            val item = w.service.estimate(TEST_USER, "", "nl", photo).items.single()

            assertThat(item.product).isNull()
            assertThat(item.kcal).isEqualTo(90.0)
        }
    }

    @Test
    fun `several pack sizes of the same product with the same nutrition are clear`() {
        val w = world(reply(null, entry("Pindakaas", "15", "g", "90", "4", "2", "7", hint(brand = "Calvé", name = "Pindakaas"))), Source(listOf(peanutButter("11", kcal = 600.0), peanutButter("22", kcal = 590.0))))

        assertThat(w.service.estimate(TEST_USER, "", "nl", photo).items.single().product?.code).isEqualTo("11")
    }

    @Test
    fun `Open Food Facts failing or being rate limited never fails the estimate`() {
        for (kind in FoodSourceException.Kind.entries) {
            val source = Source(listOf(peanutButter())).also { it.failure = FoodSourceException(kind) }
            val w = world(reply(null, entry("Pindakaas", "15", "g", "90", "4", "2", "7", hint(brand = "Calvé", name = "Pindakaas"))), source)

            val estimate = w.service.estimate(TEST_USER, "", "nl", photo)

            assertThat(estimate.items.single().product).describedAs(kind.name).isNull()
            assertThat(estimate.items.single().kcal).isEqualTo(90.0)
        }
    }

    @Test
    fun `an assumption is cleaned and cut to 160 characters, and a blank one is none`() {
        val long = "x".repeat(300)
        assertThat(world(reply(long, entry("Brood", "70", "g", "170", "7", "30", "2"))).service.estimate(TEST_USER, "", "nl", photo).assumption).hasSize(160)
        assertThat(world(reply("  ", entry("Brood", "70", "g", "170", "7", "30", "2"))).service.estimate(TEST_USER, "", "nl", photo).assumption).isNull()
        assertThat(world(reply("regel\u0000een", entry("Brood", "70", "g", "170", "7", "30", "2"))).service.estimate(TEST_USER, "", "nl", photo).assumption).isEqualTo("regel een")
    }

    @Test
    fun `a model that cannot read images is PHOTO_UNSUPPORTED, gives the daily slot back and a text estimate still works`() {
        val model = FakeLanguageModel { _, _ -> dev.opencoach.core.shared.ModelReply(reply(null, entry("Brood", "70", "g", "170", "7", "30", "2")), emptyList(), dev.opencoach.core.shared.ModelStop.END) }
        model.acceptsImages = false
        val clock = clockAt()
        val profiles = FakeProfiles().also { it.rows[TEST_USER] = CoachProfile(enabled = true) }
        val service = FoodEstimateService(profiles, FakeLanguageModels(model), EstimateLimits(), clock, ZONE, 1)

        assertThatThrownBy { service.estimate(TEST_USER, "", "nl", photo) }.isInstanceOf(EstimateException::class.java)
            .extracting { (it as EstimateException).error }.isEqualTo(EstimateError.PHOTO_UNSUPPORTED)
        assertThat(service.estimate(TEST_USER, "brood", "nl").items).hasSize(1) // the limit of 1 was not used up by the refused photo
    }

    @Test
    fun `the photo prompts and schema name the keys the parser reads`() {
        for (language in listOf("nl", "en")) {
            val prompt = EstimatePrompts.photoSystem(language)
            for (key in listOf("items", "name", "amount", "unit", "kcal", "protein", "carbs", "fat", "product", "barcode", "brand", "assumption")) {
                assertThat(prompt).describedAs("the $language photo prompt names $key").contains("\"$key\"")
            }
            assertThat(prompt).contains("160").contains("Open Food Facts")
        }
        val schema = MiniJson.parseObjectLeniently(EstimatePrompts.PHOTO_SCHEMA)
        assertThat(schema).isNotNull
        assertThat(schema?.get("required") as List<*>).containsExactly("items", "assumption")
    }

    @Test
    fun `ModelImage never prints its bytes`() {
        assertThat(photo.toString()).isEqualTo("ModelImage(image/jpeg, 5 bytes)")
        assertThat(ModelMessage.User("x", listOf(photo)).toString()).doesNotContain("1, 2, 3")
    }
}
