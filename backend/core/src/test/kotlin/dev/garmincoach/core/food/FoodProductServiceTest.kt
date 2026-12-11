package dev.garmincoach.core.food

import dev.garmincoach.core.OTHER_USER
import dev.garmincoach.core.TEST_USER
import dev.garmincoach.core.planner.clockAt
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import java.time.Duration
import java.time.LocalDate

/** The product cache of ADR 0022 section 4: 30 days, refresh on use, nothing asked for what is not a barcode. */
class FoodProductServiceTest {
    private val clock = clockAt(LocalDate.parse("2026-11-30"))
    private val repository = FakeFoodRepository()
    private val source = FakeProductSource().also { it.products["8710400000000"] = product() }
    private val service = FoodProductService(repository, source, clock)

    @Test
    fun `a product is fetched once, cached, and served from the cache for 30 days`() {
        assertThat(service.offBarcode(TEST_USER,"8710400000000").name).isEqualTo("Volkoren brood")
        clock.now = clock.now.plus(Duration.ofDays(29))
        assertThat(service.offBarcode(TEST_USER,"8710400000000").name).isEqualTo("Volkoren brood")

        assertThat(source.calls).containsExactly("product:8710400000000")
    }

    @Test
    fun `a product older than 30 days is fetched again and the cache is refreshed`() {
        service.offBarcode(TEST_USER,"8710400000000")
        clock.now = clock.now.plus(Duration.ofDays(31))
        source.products["8710400000000"] = product(name = "Nieuwe naam")

        assertThat(service.offBarcode(TEST_USER,"8710400000000").name).isEqualTo("Nieuwe naam")

        assertThat(source.calls).hasSize(2)
        assertThat(repository.stored.getValue("8710400000000").fetchedAt).isEqualTo(clock.now)
    }

    @Test
    fun `something that is not a barcode is not found without asking Open Food Facts`() {
        listOf("abc", "123", "12345678901234567", "871040000000/../x", "").forEach { code ->
            assertThatThrownBy { service.offBarcode(TEST_USER,code) }.isInstanceOf(FoodSourceException::class.java)
                .extracting { (it as FoodSourceException).kind }.isEqualTo(FoodSourceException.Kind.NOT_FOUND)
        }
        assertThat(source.calls).isEmpty()
    }

    @Test
    fun `when OFF is down a product older than 30 days is served from the cache, a code never cached is an error (ADR 0022 F5)`() {
        service.offBarcode(TEST_USER,"8710400000000")
        clock.now = clock.now.plus(Duration.ofDays(45))
        source.failure = FoodSourceException(FoodSourceException.Kind.UNAVAILABLE)

        assertThat(service.offBarcode(TEST_USER,"8710400000000").name).isEqualTo("Volkoren brood")
        assertThat(source.calls).describedAs("OFF was asked and failed").hasSize(2)
        assertThat(repository.stored.getValue("8710400000000").fetchedAt).describedAs("a stale product stays stale").isNotEqualTo(clock.now)
        assertThatThrownBy { service.offBarcode(TEST_USER,"5000000000000") }.isInstanceOf(FoodSourceException::class.java)
            .extracting { (it as FoodSourceException).kind }.isEqualTo(FoodSourceException.Kind.UNAVAILABLE)
    }

    @Test
    fun `a stale product is not served for a rate limit or a not-found, only for an outage`() {
        service.offBarcode(TEST_USER,"8710400000000")
        clock.now = clock.now.plus(Duration.ofDays(45))

        for (kind in listOf(FoodSourceException.Kind.RATE_LIMITED, FoodSourceException.Kind.NOT_FOUND)) {
            source.failure = FoodSourceException(kind)
            assertThatThrownBy { service.offBarcode(TEST_USER,"8710400000000") }.extracting { (it as FoodSourceException).kind }.isEqualTo(kind)
        }
    }

    @Test
    fun `a failure of the source is passed on and nothing is cached`() {
        source.failure = FoodSourceException(FoodSourceException.Kind.UNAVAILABLE)

        assertThatThrownBy { service.offBarcode(TEST_USER,"8710400000000") }.isInstanceOf(FoodSourceException::class.java)
        assertThat(repository.stored).isEmpty()
    }

    // ------------------------------------------------------------------------------------------------ own products (ADR 0022 F28.3)

    private val own = FakeOwnProducts()
    private val withOwn = FoodProductService(repository, source, clock, own)
    private val pindakaas = OwnProductDraft("Mijn pindakaas", "Huismerk", "8710400000000", FoodUnit.GRAM, Per100(600.0, 25.0, 12.0, 50.0))

    @Test
    fun `the own product wins the barcode lookup without asking Open Food Facts`() {
        // The same barcode is an Open Food Facts product too: the person's own numbers win, and OFF is not asked and nothing is cached.
        val mine = own.insert(TEST_USER, pindakaas, clock.instant())

        val found = withOwn.barcode(TEST_USER, "8710400000000")

        assertThat(found).isEqualTo(FoundProduct.Own(mine))
        assertThat(source.calls).isEmpty()
        assertThat(repository.stored).isEmpty()
        assertThat(repository.saves).isZero()
    }

    @Test
    fun `a barcode scan asks the own products once`() {
        withOwn.barcode(TEST_USER, "8710400000000")

        assertThat(own.barcodeLookups).containsExactly("8710400000000")
    }

    @Test
    fun `a typed barcode of 6 or 7 digits is found as an own product and asked of Open Food Facts otherwise`() {
        val seven = own.insert(TEST_USER, pindakaas.copy(barcode = "1234567"), clock.instant())
        assertThat(withOwn.barcode(TEST_USER, "1234567")).isEqualTo(FoundProduct.Own(seven))
        assertThat(source.calls).isEmpty()

        assertThatThrownBy { withOwn.barcode(TEST_USER, "123456") }.extracting { (it as FoodSourceException).kind }.isEqualTo(FoodSourceException.Kind.NOT_FOUND)
        assertThat(source.calls).describedAs("a 6 digit code is a barcode: Open Food Facts is asked (and misses)").containsExactly("product:123456")
    }

    @Test
    fun `without an own product the lookup is Open Food Facts as before`() {
        val found = withOwn.barcode(TEST_USER, "8710400000000")

        assertThat((found as FoundProduct.Off).product.name).isEqualTo("Volkoren brood")
        assertThat(source.calls).containsExactly("product:8710400000000")
    }

    @Test
    fun `another user's own barcode is looked up in Open Food Facts`() {
        own.insert(OTHER_USER, pindakaas, clock.instant())

        val found = withOwn.barcode(TEST_USER, "8710400000000")

        assertThat(found).isInstanceOf(FoundProduct.Off::class.java)
        assertThat(source.calls).containsExactly("product:8710400000000")
    }

    @Test
    fun `an own barcode never reaches Open Food Facts from the estimate or the coach either`() {
        own.insert(TEST_USER, pindakaas, clock.instant())

        assertThatThrownBy { withOwn.offBarcode(TEST_USER, "8710400000000") }.isInstanceOf(FoodSourceException::class.java)
            .extracting { (it as FoodSourceException).kind }.isEqualTo(FoodSourceException.Kind.NOT_FOUND)
        assertThat(source.calls).isEmpty()
        assertThat(withOwn.offBarcode(OTHER_USER, "8710400000000").name).describedAs("another user's lookup is unchanged").isEqualTo("Volkoren brood")
    }

    @Test
    fun `a search needs 3 to 80 characters and caches what it finds so that an entry can be added from it`() {
        assertThat(runCatching { service.search(" ab ") }.exceptionOrNull()).isInstanceOf(InvalidFoodQueryException::class.java)
        assertThat((runCatching { service.search("x".repeat(81)) }.exceptionOrNull() as InvalidFoodQueryException).tooShort).isFalse()
        assertThat(source.calls).isEmpty()

        assertThat(service.search("  brood ").map { it.code }).containsExactly("8710400000000")

        assertThat(source.calls).containsExactly("search:brood")
        assertThat(repository.stored.keys).containsExactly("8710400000000")
    }

    @Test
    fun `products with known calories come first, in their own order, and the cap drops the unknown ones first (ADR 0022 F18)`() {
        source.products.clear()
        // 25 results: the source answers unknown ones first, as Open Food Facts did for "bier".
        (1..10).forEach { source.products["u$it"] = product(code = "u$it", name = "Bier onbekend $it", kcal = null) }
        (1..15).forEach { source.products["k$it"] = product(code = "k$it", name = "Bier bekend $it", kcal = 40.0 + it) }

        val found = service.search("bier")

        assertThat(found).hasSize(FoodProductService.MAX_RESULTS)
        assertThat(found.take(15).map { it.code }).containsExactlyElementsOf((1..15).map { "k$it" })
        assertThat(found.drop(15).map { it.code }).containsExactlyElementsOf((1..5).map { "u$it" })
    }
}
