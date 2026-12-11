package dev.garmincoach.core.food

import dev.garmincoach.core.OTHER_USER
import dev.garmincoach.core.TEST_USER
import dev.garmincoach.core.planner.FakeProfiles
import dev.garmincoach.core.planner.FakeRecipes
import dev.garmincoach.core.planner.clockAt
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import java.time.LocalDate
import java.time.ZoneOffset

/** ADR 0022 F28.3 and F28.4 and ADR 0030 PO3: entries of the person's own products through the food service, with in-memory fakes. */
class OwnProductEntriesTest {
    private val day = LocalDate.parse("2026-12-03")
    private val clock = clockAt(day)
    private val repository = FakeFoodRepository()
    private val own = FakeOwnProducts()
    private val memory = FakePortionMemory()
    private val ownService = OwnProductService(own, clock)
    private val service = FoodService(
        repository, FakePlannedMeals(), FakeRecipes(emptyList()), FoodProductService(repository, FakeProductSource(), clock, own), clock, ZoneOffset.UTC, FakeProfiles(),
        FoodPortions(memory), own,
    )

    private fun granola(per100: Per100 = Per100(400.0, 10.0, 60.0, 14.0), barcode: String? = "8710400000011") =
        ownService.create(TEST_USER, OwnProductDraft("Mijn granola", "Huismerk", barcode, FoodUnit.GRAM, per100))

    private fun post(id: Long?, amount: Double? = 50.0, unit: FoodUnit? = FoodUnit.GRAM, extra: EntryCommand.() -> EntryCommand = { this }) =
        service.add(TEST_USER, EntryCommand(date = day, slot = FoodSlot.BREAKFAST, source = FoodSource.OWN, ownProductId = id, amount = amount, unit = unit).extra())

    private fun field(block: () -> Unit): NutritionField {
        val thrown = runCatching(block).exceptionOrNull()
        assertThat(thrown).isInstanceOf(InvalidNutritionException::class.java)
        return (thrown as InvalidNutritionException).field
    }

    @Test
    fun `an OWN entry is computed from the product and ignores client nutrition`() {
        val product = granola()

        val entry = post(product.id) { copy(kcal = 1.0, proteinG = 999.0, carbsG = 5.0, fatG = 5.0, alcoholG = 50.0, name = "hack", productCode = "8710400000011") }

        assertThat(entry.source).isEqualTo(FoodSource.OWN)
        assertThat(entry.name).isEqualTo("Mijn granola")
        assertThat(listOf(entry.kcal, entry.proteinG, entry.carbsG, entry.fatG)).containsExactly(200.0, 5.0, 30.0, 7.0)
        assertThat(entry.alcoholG).isNull()
        assertThat(entry.amount).isEqualTo(50.0)
        assertThat(entry.unit).isEqualTo(FoodUnit.GRAM)
        assertThat(entry.ownProductId).isEqualTo(product.id)
        assertThat(entry.productCode).describedAs("an OWN entry has no Open Food Facts code").isNull()
        assertThat(entry.per100).isEqualTo(product.per100)
        assertThat(entry.brand).isEqualTo("Huismerk")
        assertThat(entry.servingG).isNull()
        assertThat(entry.ownSnapshot).isEqualTo(OwnSnapshot(FoodUnit.GRAM, "Huismerk", product.per100))
    }

    @Test
    fun `an OWN beer takes its alcohol per 100 times the amount`() {
        val beer = ownService.create(TEST_USER, OwnProductDraft("Eigen bier", null, null, FoodUnit.MILLILITRE, Per100(43.0, 0.5, 3.6, 0.0, 3.9)))

        val entry = post(beer.id, 330.0, FoodUnit.MILLILITRE)

        assertThat(listOf(entry.kcal, entry.carbsG, entry.alcoholG)).containsExactly(141.9, 11.9, 12.9)
        assertThat(service.day(TEST_USER, day).intake.alcoholG).isEqualTo(12.9)
    }

    @Test
    fun `the unit must be the product's, an unknown or foreign product is an invalid source`() {
        val product = granola()

        assertThat(field { post(product.id, 1.0, FoodUnit.SERVING) }).isEqualTo(NutritionField.AMOUNT)
        assertThat(field { post(product.id, 50.0, FoodUnit.MILLILITRE) }).isEqualTo(NutritionField.AMOUNT)
        assertThat(field { post(product.id, null, null) }).describedAs("no amount").isEqualTo(NutritionField.AMOUNT)
        assertThat(field { post(product.id, 3001.0) }).describedAs("S1 amount").isEqualTo(NutritionField.AMOUNT)
        assertThat(post(product.id, 40.0, null).unit).describedAs("no unit = the product's").isEqualTo(FoodUnit.GRAM)
        assertThatThrownBy { post(999) }.isInstanceOf(InvalidFoodSourceException::class.java)
        assertThatThrownBy { post(null) }.isInstanceOf(InvalidFoodSourceException::class.java)
        assertThatThrownBy { service.add(OTHER_USER, EntryCommand(date = day, slot = FoodSlot.BREAKFAST, source = FoodSource.OWN, ownProductId = product.id, amount = 50.0, unit = FoodUnit.GRAM)) }
            .isInstanceOf(InvalidFoodSourceException::class.java)
    }

    @Test
    fun `a tiny amount of an own product rounds without being rejected`() {
        val product = granola(Per100(400.0, 10.0, 60.0, 14.0))

        val tiny = post(product.id, 1.0)

        assertThat(tiny.kcal).isEqualTo(4.0)
        assertThat(tiny.proteinG).isEqualTo(0.1)
    }

    @Test
    fun `changing the product leaves earlier entries as they were`() {
        val product = granola()
        val entry = post(product.id)

        ownService.replace(TEST_USER, product.id, OwnProductDraft("Mijn granola", "Huismerk", "8710400000011", FoodUnit.GRAM, Per100(800.0, 10.0, 90.0, 44.0)))

        val stored = repository.entries(TEST_USER, day).single()
        assertThat(listOf(stored.kcal, stored.proteinG, stored.carbsG, stored.fatG)).containsExactly(200.0, 5.0, 30.0, 7.0)
        // A PATCH recomputes from the snapshot the entry carries, never from the live product.
        val patched = service.update(TEST_USER, entry.id, EntryCommand(amount = 100.0, unit = FoodUnit.GRAM))
        assertThat(listOf(patched.kcal, patched.proteinG, patched.carbsG, patched.fatG)).containsExactly(400.0, 10.0, 60.0, 14.0)
        assertThat(patched.per100?.kcal).isEqualTo(400.0)
        // The entry keeps its name too (as OFF, the name is not editable).
        assertThat(service.update(TEST_USER, entry.id, EntryCommand(name = "Anders", amount = 100.0)).name).isEqualTo("Mijn granola")
    }

    @Test
    fun `an entry whose product was deleted still edits its amount from its snapshot`() {
        val product = granola()
        val entry = post(product.id)
        own.delete(TEST_USER, product.id)
        // What the foreign key does in the database: the link goes, the snapshot stays.
        repository.seed(TEST_USER, repository.entry(TEST_USER, entry.id)!!.copy(ownProductId = null))

        val patched = service.update(TEST_USER, entry.id, EntryCommand(amount = 150.0, unit = FoodUnit.GRAM))

        assertThat(listOf(patched.kcal, patched.proteinG, patched.carbsG, patched.fatG)).containsExactly(600.0, 15.0, 90.0, 21.0)
        assertThat(patched.ownProductId).isNull()
        assertThat(patched.brand).isEqualTo("Huismerk")
        assertThat(field { service.update(TEST_USER, entry.id, EntryCommand(amount = 150.0, unit = FoodUnit.MILLILITRE)) }).isEqualTo(NutritionField.AMOUNT)
    }

    @Test
    fun `recent lists a live own product and skips a deleted one`() {
        val kept = granola()
        val gone = ownService.create(TEST_USER, OwnProductDraft("Weggegooid", null, null, FoodUnit.GRAM, Per100(100.0, 5.0, 10.0, 4.0)))
        post(gone.id, 30.0)
        post(kept.id, 60.0)
        repository.seed(TEST_USER, repository.entries(TEST_USER, day).first { it.ownProductId == gone.id }.copy(ownProductId = null)) // as the SET NULL does
        ownService.delete(TEST_USER, gone.id)
        ownService.replace(TEST_USER, kept.id, OwnProductDraft("Granola nieuwe naam", "Ander merk", "8710400000011", FoodUnit.GRAM, Per100(410.0, 10.0, 60.0, 15.0)))

        val items = service.recent(TEST_USER, 20)

        val item = items.single()
        assertThat(item).matches {
            it.source == FoodSource.OWN && it.ownProductId == kept.id && it.name == "Granola nieuwe naam" && it.brand == "Ander merk" &&
                it.per100 == Per100(410.0, 10.0, 60.0, 15.0) && it.amount == 60.0 && it.unit == FoodUnit.GRAM && it.productCode == null
        }
        // The amounts of the entry (its last amount) and not of the product: 60 g of the OLD numbers.
        assertThat(item.kcal).isEqualTo(240.0)
    }

    @Test
    fun `recent leaves out an own item whose product changed its unit since`() {
        val product = granola()
        post(product.id, 60.0)
        assertThat(service.recent(TEST_USER, 20)).hasSize(1)

        ownService.replace(TEST_USER, product.id, OwnProductDraft("Mijn granola", "Huismerk", "8710400000011", FoodUnit.MILLILITRE, Per100(400.0, 10.0, 60.0, 14.0)))

        assertThat(service.recent(TEST_USER, 20)).isEmpty()
        post(product.id, 100.0, FoodUnit.MILLILITRE)
        assertThat(service.recent(TEST_USER, 20).single().unit).isEqualTo(FoodUnit.MILLILITRE)
    }

    @Test
    fun `an own item's meals come only from entries in the product's current unit`() {
        val product = granola()
        post(product.id, 60.0) // BREAKFAST, grams
        ownService.replace(TEST_USER, product.id, OwnProductDraft("Mijn granola", "Huismerk", "8710400000011", FoodUnit.MILLILITRE, Per100(400.0, 10.0, 60.0, 14.0)))
        service.add(TEST_USER, EntryCommand(date = day, slot = FoodSlot.DINNER, source = FoodSource.OWN, ownProductId = product.id, amount = 100.0, unit = FoodUnit.MILLILITRE))
        // the BREAKFAST entry is in grams, not the product's unit now: it is not offered and gives no meal

        val item = service.recent(TEST_USER, 20).single()

        assertThat(item.slots.toList()).containsExactly(FoodSlot.DINNER)
    }

    @Test
    fun `an OWN item is one recent line per product, newest amount, and other users see none of it`() {
        val product = granola()
        post(product.id, 30.0)
        post(product.id, 80.0)

        assertThat(service.recent(TEST_USER, 20).map { it.amount }).containsExactly(80.0)
        assertThat(service.recent(OTHER_USER, 20)).isEmpty()
    }

    @Test
    fun `an OWN entry counts portions under own colon id`() {
        val product = granola()
        val glas = PortionSize.of("eetlepel", 15.0, FoodUnit.GRAM)

        val entry = post(product.id, null, null) { copy(portion = glas, count = 2.0) }

        assertThat(entry.amount).isEqualTo(30.0)
        assertThat(entry.portionName).isEqualTo("eetlepel")
        assertThat(entry.portionCount).isEqualTo(2.0)
        assertThat(memory.amountOf(TEST_USER, "own:${product.id}", "eetlepel")).isEqualTo(15.0)
        assertThat(memory.amountOf(TEST_USER, FoodKeys.of("Mijn granola"), "eetlepel")).describedAs("not under the name while the product exists").isNull()
        // The memory is offered on the product (PO1 f): its portion, count 1.
        assertThat(FoodPortions(memory).forOwn(TEST_USER, listOf(product))[product.id]).isEqualTo(ProductPortion(checkNotNull(glas), 1.0))
        // A count edit multiplies the same grams: 2 -> 4 eetlepels.
        val four = service.update(TEST_USER, entry.id, EntryCommand(count = 4.0))
        assertThat(four.amount).isEqualTo(60.0)
        assertThat(four.kcal).isEqualTo(240.0)
        // A portion in the other unit than the product's is refused.
        assertThat(field { post(product.id, null, null) { copy(portion = PortionSize.of("glas", 200.0, FoodUnit.MILLILITRE), count = 1.0) } }).isEqualTo(NutritionField.AMOUNT)
    }

    @Test
    fun `an OWN entry of a deleted product teaches its portion under the normalised name`() {
        val product = granola()
        val entry = post(product.id, null, null) { copy(portion = PortionSize.of("eetlepel", 15.0, FoodUnit.GRAM), count = 2.0) }
        own.delete(TEST_USER, product.id)
        repository.seed(TEST_USER, repository.entry(TEST_USER, entry.id)!!.copy(ownProductId = null))

        service.update(TEST_USER, entry.id, EntryCommand(portion = PortionSize.of("eetlepel", 12.0, FoodUnit.GRAM), count = 3.0))

        assertThat(memory.amountOf(TEST_USER, FoodKeys.of("Mijn granola"), "eetlepel")).isEqualTo(12.0)
    }

    @Test
    fun `without an own product repository an OWN entry is an invalid source`() {
        val bare = FoodService(repository, FakePlannedMeals(), FakeRecipes(emptyList()), FoodProductService(repository, FakeProductSource(), clock), clock, ZoneOffset.UTC, FakeProfiles())

        assertThatThrownBy { bare.add(TEST_USER, EntryCommand(date = day, slot = FoodSlot.BREAKFAST, source = FoodSource.OWN, ownProductId = 1, amount = 50.0, unit = FoodUnit.GRAM)) }
            .isInstanceOf(InvalidFoodSourceException::class.java)
    }
}
