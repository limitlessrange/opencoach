package dev.garmincoach.app.food

import dev.garmincoach.app.config.FoodProperties
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import org.springframework.boot.context.properties.bind.Binder
import org.springframework.boot.context.properties.source.MapConfigurationPropertySource

/** ADR 0022 ruling F6.4: the rate caps (startup fails above OFF's limits) and the app version in the User-Agent. */
class FoodSettingsTest {
    private fun bind(vararg entries: Pair<String, String>): FoodProperties =
        Binder(MapConfigurationPropertySource(entries.toMap())).bind("garmincoach.food", FoodProperties::class.java).orElseGet { FoodProperties() }

    @Test
    fun `15 products and 10 searches per minute bind, one more of either fails startup`() {
        val ok = bind("garmincoach.food.products-per-minute" to "15", "garmincoach.food.searches-per-minute" to "10")
        assertThat(ok.productsPerMinute).isEqualTo(15)
        assertThat(ok.searchesPerMinute).isEqualTo(10)

        assertThatThrownBy { bind("garmincoach.food.products-per-minute" to "16") }.hasStackTraceContaining("products-per-minute")
        assertThatThrownBy { bind("garmincoach.food.searches-per-minute" to "11") }.hasStackTraceContaining("searches-per-minute")
        assertThatThrownBy { bind("garmincoach.food.products-per-minute" to "0") }.hasStackTraceContaining("products-per-minute")
    }

    @Test
    fun `the daily estimate limit defaults to 30 and binds from daily-estimate-limit, 0 fails startup`() {
        assertThat(FoodProperties().dailyEstimateLimit).isEqualTo(30)
        assertThat(bind("garmincoach.food.daily-estimate-limit" to "5").dailyEstimateLimit).isEqualTo(5)
        assertThatThrownBy { bind("garmincoach.food.daily-estimate-limit" to "0") }.hasStackTraceContaining("daily-estimate-limit")
    }

    @Test
    fun `the defaults are below the caps`() {
        assertThat(FoodProperties().productsPerMinute).isLessThanOrEqualTo(FoodProperties.MAX_PRODUCTS_PER_MINUTE)
        assertThat(FoodProperties().searchesPerMinute).isLessThanOrEqualTo(FoodProperties.MAX_SEARCHES_PER_MINUTE)
    }

    @Test
    fun `the User-Agent carries the Gradle project version the build wrote, not dev`() {
        val expected = System.getProperty("garmincoach.expected-app-version")
        assertThat(expected).describedAs("the test task passes the Gradle project version").isNotBlank().isNotEqualTo("unspecified")

        assertThat(AppVersion.current).isEqualTo(expected)
        assertThat(AppVersion.userAgent(AppVersion.current, null)).isEqualTo("OpenCoach/$expected (self-hosted)")
        assertThat(AppVersion.userAgent("1.2.3", " me@example.com ")).isEqualTo("OpenCoach/1.2.3 (me@example.com)")
        assertThat(AppVersion.userAgent("1.2.3", "bad\r\nX: y")).isEqualTo("OpenCoach/1.2.3 (self-hosted)")
    }
}
