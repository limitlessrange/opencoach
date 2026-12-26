package dev.opencoach.core.food

import dev.opencoach.core.food.port.FoodProductSource
import dev.opencoach.core.food.port.FoodRepository
import dev.opencoach.core.food.port.OwnProductRepository
import dev.opencoach.core.model.UserId
import java.time.Clock
import java.time.Duration

/**
 * Product lookups (ADR 0022 section 4): the cache in `food_product` first (a product fetched less than 30 days ago is
 * served without a call), Open Food Facts when it is missing or older. Everything fetched is cached, search results too, so
 * that an entry can later be added from it. Throws [FoodSourceException] and [InvalidFoodQueryException].
 */
class FoodProductService(
    private val repository: FoodRepository,
    private val source: FoodProductSource,
    private val clock: Clock,
    /** ADR 0022 F28.3: the user's own products; null = none exist (tests of Open Food Facts alone). */
    private val ownProducts: OwnProductRepository? = null,
) {

    /**
     * ADR 0022 F28.3: the user's OWN product with that barcode first (nothing is asked or cached anywhere), then [offBarcode].
     * @throws FoodSourceException
     */
    fun barcode(userId: UserId, code: String): FoundProduct {
        if (!BARCODE.matches(code)) throw FoodSourceException(FoodSourceException.Kind.NOT_FOUND)
        ownProducts?.byBarcode(userId, code)?.let { return FoundProduct.Own(it) }
        return FoundProduct.Off(fetchOff(code))
    }

    /**
     * The Open Food Facts product of [code] (cache, then the source), for every caller that wants OFF data only (the estimate, the coach's
     * product lookup). A barcode of one of the user's own products never reaches Open Food Facts (F28.3): it is NOT_FOUND here.
     */
    fun offBarcode(userId: UserId, code: String): FoodProduct {
        // Something that cannot be a barcode is not asked at all: the code ends up in a URL path.
        if (!BARCODE.matches(code)) throw FoodSourceException(FoodSourceException.Kind.NOT_FOUND)
        if (ownProducts?.byBarcode(userId, code) != null) throw FoodSourceException(FoodSourceException.Kind.NOT_FOUND)
        return fetchOff(code)
    }

    /** Cache, then the source; [code] is already a valid barcode and no own product of the user has it. */
    private fun fetchOff(code: String): FoodProduct {
        val cached = repository.products(listOf(code))[code]
        if (cached != null && cached.fetchedAt.plus(MAX_AGE) > clock.instant()) return cached.product
        val product = try {
            source.product(code)
        } catch (e: FoodSourceException) {
            // ADR 0022 F5: on a 5xx or timeout a stale cached product beats an error; a code never cached stays an error.
            if (e.kind == FoodSourceException.Kind.UNAVAILABLE && cached != null) return cached.product
            throw e
        }
        repository.saveProducts(listOf(product), clock.instant())
        return product
    }

    fun search(query: String): List<FoodProduct> {
        val text = query.trim()
        val length = text.codePointCount(0, text.length)
        if (length < MIN_QUERY) throw InvalidFoodQueryException(tooShort = true)
        if (length > MAX_QUERY) throw InvalidFoodQueryException(tooShort = false)
        // ADR 0022 F18.1: products with a known kcal first (source order kept within each group), then the cap.
        val found = source.search(text).distinctBy { it.code }.sortedBy { it.per100.kcal == null }.take(MAX_RESULTS)
        if (found.isNotEmpty()) repository.saveProducts(found, clock.instant())
        return found
    }

    companion object {
        val MAX_AGE: Duration = Duration.ofDays(30)
        const val MIN_QUERY = 3
        const val MAX_QUERY = 80
        const val MAX_RESULTS = 20
        private val BARCODE = Regex("[0-9]{6,14}")
    }
}
