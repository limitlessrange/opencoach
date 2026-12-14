package dev.garmincoach.core.food

import dev.garmincoach.core.TEST_USER
import dev.garmincoach.core.coach.FakeLanguageModel
import dev.garmincoach.core.coach.FakeLanguageModels
import dev.garmincoach.core.coach.port.ModelImage
import dev.garmincoach.core.coach.port.ModelMessage
import dev.garmincoach.core.coach.port.ModelPurpose
import dev.garmincoach.core.json.MiniJson
import dev.garmincoach.core.model.RawJson
import dev.garmincoach.core.port.FoodProductSource
import dev.garmincoach.core.planner.CoachProfile
import dev.garmincoach.core.planner.FakeProfiles
import dev.garmincoach.core.planner.ZONE
import dev.garmincoach.core.planner.clockAt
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
    fun `a text estimate sends no image, the old prompt and schema, and never asks Open Food Facts even when the reply names a product`() {
        val source = Source(listOf(peanutButter()))
        val w = world(reply(null, entry("Pindakaas", "15", "g", "90", "4", "2", "7", hint(brand = "Calvé", name = "Pindakaas"))), source)

        val estimate = w.service.estimate(TEST_USER, "pindakaas op brood", "nl")

        val request = w.model.requests.single()
        assertThat(request.system).isEqualTo(EstimatePrompts.system("nl"))
        assertThat(request.responseSchema).isEqualTo(EstimatePrompts.SCHEMA)
        assertThat((request.messages.single() as ModelMessage.User).images).isEmpty()
        assertThat(source.calls).isEmpty()
        assertThat(estimate.items.single().product).isNull()
    }

    @Test
    fun `the model naming a brand and product is resolved in Open Food Facts and the item is per-100 nutrition times the amount`() {
        val source = Source(listOf(peanutButter()))
        val w = world(reply("een gebruikelijke portie: 1 boterham, ~15 g", entry("Calvé Pindakaas", "15", "g", "90", "4", "2", "7", hint(brand = "Calvé", name = "Pindakaas"))), source)

        val estimate = w.service.estimate(TEST_USER, "", "nl", photo)

        assertThat(source.calls).containsExactly("search:Calvé Pindakaas") // brand and name only: never the photo
        val item = estimate.items.single()
        assertThat(item).isEqualTo(EstimatedItem("Pindakaas", 15.0, FoodUnit.GRAM, 90.0, 3.75, 1.8, 7.5, EstimatedProduct("8710000000017", "Pindakaas", "Calvé")))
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
        val differing = listOf(peanutButter("11", kcal = 600.0), peanutButter("22", kcal = 400.0)) // same words, different nutrition: not clear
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
        val model = FakeLanguageModel { _, _ -> dev.garmincoach.core.coach.port.ModelReply(reply(null, entry("Brood", "70", "g", "170", "7", "30", "2")), emptyList(), dev.garmincoach.core.coach.port.ModelStop.END) }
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
