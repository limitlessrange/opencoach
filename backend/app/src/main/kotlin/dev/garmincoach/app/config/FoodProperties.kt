package dev.garmincoach.app.config

import org.springframework.boot.context.properties.ConfigurationProperties
import java.net.URI
import java.time.Duration

/**
 * `garmincoach.food.*` (ADR 0022 section 4). The two Open Food Facts base URLs are configurable so the stub stack and the
 * tests point elsewhere. [offContact] is what the admin puts in the User-Agent (`OpenCoach/<version> (<contact>)`); unset gives
 * `OpenCoach/<version> (self-hosted)`. The rates are per server (OFF limits per IP) and stay below OFF's 15 and 10 per minute.
 */
@ConfigurationProperties("garmincoach.food")
data class FoodProperties(
    val offBaseUrl: URI = URI.create("https://world.openfoodfacts.org"),
    val offSearchUrl: URI = URI.create("https://search.openfoodfacts.org"),
    val offContact: String? = null,
    val offTimeout: Duration = Duration.ofSeconds(10),
    val productsPerMinute: Int = 12,
    val searchesPerMinute: Int = 8,
    /** Estimates by the user's own model per user per local day (ADR 0022 section 4). */
    val dailyEstimateLimit: Int = 30,
) {
    init {
        require(dailyEstimateLimit in 1..MAX_DAILY_ESTIMATE_LIMIT) { "garmincoach.food.daily-estimate-limit must be 1..$MAX_DAILY_ESTIMATE_LIMIT" }
        // Startup fails above OFF's per-IP limits (ADR 0022 ruling F6.4).
        require(productsPerMinute in 1..MAX_PRODUCTS_PER_MINUTE) { "garmincoach.food.products-per-minute must be 1..$MAX_PRODUCTS_PER_MINUTE" }
        require(searchesPerMinute in 1..MAX_SEARCHES_PER_MINUTE) { "garmincoach.food.searches-per-minute must be 1..$MAX_SEARCHES_PER_MINUTE" }
    }

    companion object {
        const val MAX_PRODUCTS_PER_MINUTE = 15
        const val MAX_SEARCHES_PER_MINUTE = 10
        const val MAX_DAILY_ESTIMATE_LIMIT = 1000
    }
}
