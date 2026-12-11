package dev.garmincoach.core.food

import dev.garmincoach.core.OTHER_USER
import dev.garmincoach.core.TEST_USER
import dev.garmincoach.core.planner.clockAt
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import java.time.LocalDate

/** ADR 0022 F28.2: the rules of an own product, the 200 limit and the barcode, through the service with an in-memory repository. */
class OwnProductServiceTest {
    private val repository = FakeOwnProducts()
    private val service = OwnProductService(repository, clockAt(LocalDate.parse("2026-12-03")))

    private fun draft(
        name: String = "Mijn pindakaas",
        brand: String? = "Huismerk",
        barcode: String? = "8710400000011",
        unit: FoodUnit = FoodUnit.GRAM,
        per100: Per100 = Per100(600.0, 25.0, 12.0, 50.0),
    ) = OwnProductDraft(name, brand, barcode, unit, per100)

    private fun field(block: () -> Unit): NutritionField {
        val thrown = runCatching(block).exceptionOrNull()
        assertThat(thrown).isInstanceOf(InvalidNutritionException::class.java)
        return (thrown as InvalidNutritionException).field
    }

    @Test
    fun `a valid product is stored as typed, cleaned, and listed by name`() {
        val saved = service.create(TEST_USER, draft(name = "  Zelfgemaakte\tgranola ", brand = "  ", barcode = " 8710400000011 "))
        service.create(TEST_USER, draft(name = "appeltaart", barcode = null, brand = null))

        assertThat(saved).matches { it.name == "Zelfgemaakte granola" && it.brand == null && it.barcode == "8710400000011" && it.unit == FoodUnit.GRAM }
        assertThat(service.list(TEST_USER).map { it.name }).containsExactly("appeltaart", "Zelfgemaakte granola") // case-insensitive
        assertThat(service.list(OTHER_USER)).isEmpty()
    }

    @Test
    fun `each field names itself when it is wrong`() {
        assertThat(field { service.create(TEST_USER, draft(name = "")) }).isEqualTo(NutritionField.NAME)
        assertThat(field { service.create(TEST_USER, draft(name = " \n ")) }).describedAs("blank after cleaning").isEqualTo(NutritionField.NAME)
        assertThat(field { service.create(TEST_USER, draft(name = "x".repeat(121))) }).isEqualTo(NutritionField.NAME)
        assertThat(service.create(TEST_USER, draft(name = "x".repeat(120), barcode = null)).name).hasSize(120)
        assertThat(field { service.create(TEST_USER, draft(brand = "y".repeat(121))) }).isEqualTo(NutritionField.BRAND)
        assertThat(field { service.create(TEST_USER, draft(barcode = "12345")) }).describedAs("5 digits").isEqualTo(NutritionField.BARCODE)
        assertThat(field { service.create(TEST_USER, draft(barcode = "123456789012345")) }).describedAs("15 digits").isEqualTo(NutritionField.BARCODE)
        assertThat(field { service.create(TEST_USER, draft(barcode = "8710 4000")) }).isEqualTo(NutritionField.BARCODE)
        assertThat(field { service.create(TEST_USER, draft(unit = FoodUnit.SERVING)) }).isEqualTo(NutritionField.AMOUNT)
        assertThat(field { service.create(TEST_USER, draft(per100 = Per100(null, null, null, null))) }).isEqualTo(NutritionField.KCAL)
        assertThat(field { service.create(TEST_USER, draft(per100 = Per100(-1.0, null, null, null))) }).isEqualTo(NutritionField.KCAL)
        assertThat(field { service.create(TEST_USER, draft(per100 = Per100(900.1, null, null, null))) }).describedAs("above 900 per 100").isEqualTo(NutritionField.KCAL)
        assertThat(field { service.create(TEST_USER, draft(per100 = Per100(Double.NaN, null, null, null))) }).isEqualTo(NutritionField.KCAL)
        assertThat(field { service.create(TEST_USER, draft(per100 = Per100(400.0, -0.1, null, null))) }).isEqualTo(NutritionField.PROTEIN)
        assertThat(field { service.create(TEST_USER, draft(per100 = Per100(400.0, null, 100.1, null))) }).isEqualTo(NutritionField.CARBS)
        assertThat(field { service.create(TEST_USER, draft(per100 = Per100(400.0, null, null, 101.0))) }).isEqualTo(NutritionField.FAT)
        assertThat(field { service.create(TEST_USER, draft(per100 = Per100(400.0, null, null, null, 100.5))) }).isEqualTo(NutritionField.ALCOHOL)
        assertThat(field { service.create(TEST_USER, draft(per100 = Per100(100.0, 50.0, 50.0, 50.0))) }).describedAs("the energy balance of S1").isEqualTo(NutritionField.MACROS)
        assertThat(repository.count(TEST_USER)).describedAs("only the 120-character name was stored").isEqualTo(1)
    }

    @Test
    fun `the bounds themselves are valid, so are macros that are not given`() {
        assertThat(service.create(TEST_USER, draft(barcode = "123456", per100 = Per100(0.0, null, null, null))).per100.kcal).isZero()
        assertThat(service.create(TEST_USER, draft(barcode = "12345678901234", per100 = Per100(900.0, 0.0, 0.0, 100.0))).per100.kcal).isEqualTo(900.0)
        assertThat(service.create(TEST_USER, draft(barcode = null, per100 = Per100(250.0, null, null, null))).per100.proteinG).isNull()
    }

    @Test
    fun `the label balance includes alcohol`() {
        // A 5 % beer per 100 ml: 43 kcal, 0.5 g protein, 3.6 g carbs, 0 fat and 3.9 g alcohol: 2 + 14.4 + 27.3 = 43.7, balanced. Without the alcohol it is not.
        val beer = draft(name = "Pils", barcode = null, unit = FoodUnit.MILLILITRE, per100 = Per100(43.0, 0.5, 3.6, 0.0, 3.9))
        assertThat(service.create(TEST_USER, beer).per100.alcoholG).isEqualTo(3.9)
        assertThat(field { service.create(TEST_USER, beer.copy(per100 = beer.per100.copy(alcoholG = null))) }).isEqualTo(NutritionField.MACROS)
        assertThat(field { service.create(TEST_USER, beer.copy(per100 = beer.per100.copy(alcoholG = 30.0))) }).describedAs("210 kcal of alcohol in 43").isEqualTo(NutritionField.ALCOHOL)
    }

    @Test
    fun `the 201st product is refused`() {
        repeat(OwnProductService.MAX_PRODUCTS) { service.create(TEST_USER, draft(name = "Product $it", barcode = null)) }

        assertThatThrownBy { service.create(TEST_USER, draft(name = "Een te veel", barcode = null)) }.isInstanceOf(OwnProductLimitException::class.java)
        assertThat(service.list(TEST_USER)).hasSize(200)
        assertThat(service.create(OTHER_USER, draft(name = "Eerste van een ander", barcode = null)).name).describedAs("the limit is per user").isEqualTo("Eerste van een ander")
        // A wrong product at the limit is a 400, not a 409: the rules are checked first.
        assertThat(field { service.create(TEST_USER, draft(name = "")) }).isEqualTo(NutritionField.NAME)
        // Replacing and deleting still work at the limit.
        val first = service.list(TEST_USER).first()
        service.replace(TEST_USER, first.id, draft(name = "Hernoemd", barcode = null))
        service.delete(TEST_USER, first.id)
        assertThat(service.create(TEST_USER, draft(name = "Weer ruimte", barcode = null)).name).isEqualTo("Weer ruimte")
    }

    @Test
    fun `a taken barcode is refused on create and on change`() {
        val first = service.create(TEST_USER, draft(barcode = "8710400000011"))
        val second = service.create(TEST_USER, draft(name = "Tweede", barcode = "8710400000028"))

        assertThatThrownBy { service.create(TEST_USER, draft(name = "Dubbel", barcode = "8710400000011")) }.isInstanceOf(BarcodeTakenException::class.java)
        assertThatThrownBy { service.replace(TEST_USER, second.id, draft(name = "Tweede", barcode = "8710400000011")) }.isInstanceOf(BarcodeTakenException::class.java)
        // Keeping its own barcode, or taking one nobody has, is fine; another user may have the same barcode.
        assertThat(service.replace(TEST_USER, first.id, draft(name = "Eerste anders", barcode = "8710400000011")).name).isEqualTo("Eerste anders")
        assertThat(service.replace(TEST_USER, second.id, draft(name = "Tweede", barcode = null)).barcode).isNull()
        assertThat(service.create(OTHER_USER, draft(barcode = "8710400000011")).barcode).isEqualTo("8710400000011")
        assertThat(service.create(TEST_USER, draft(name = "Zonder", barcode = null)).barcode).isNull()
        assertThat(service.create(TEST_USER, draft(name = "Ook zonder", barcode = null)).barcode).describedAs("no barcode never collides").isNull()
    }

    @Test
    fun `another user's product answers like an unknown one and nothing changes`() {
        val mine = service.create(TEST_USER, draft())

        assertThatThrownBy { service.replace(OTHER_USER, mine.id, draft(name = "Gekaapt")) }.isInstanceOf(OwnProductNotFoundException::class.java)
        assertThatThrownBy { service.delete(OTHER_USER, mine.id) }.isInstanceOf(OwnProductNotFoundException::class.java)
        assertThatThrownBy { service.delete(TEST_USER, 999) }.isInstanceOf(OwnProductNotFoundException::class.java)
        assertThat(service.list(TEST_USER).single().name).isEqualTo("Mijn pindakaas")
    }
}
