package dev.opencoach.app.settings

import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import org.springframework.boot.context.properties.bind.Binder
import org.springframework.boot.context.properties.source.MapConfigurationPropertySource
import java.time.Duration
import java.time.LocalTime

/** ADR 0034 section 3.5: `garmincoach.sync.energy-pull.{max-age,from,until}`; a bad value fails the startup (the bind throws). */
class EnergyPullPropertiesTest {
    private fun bind(vararg values: Pair<String, String>): SyncProperties =
        Binder(MapConfigurationPropertySource(values.associate { "garmincoach.sync.energy-pull.${it.first}" to it.second }))
            .bindOrCreate("garmincoach.sync", SyncProperties::class.java)

    @Test
    fun `the energy-pull properties bind and a max age under 10 minutes fails at startup`() {
        val defaults = bind().energyPull
        assertThat(defaults.maxAge).isEqualTo(Duration.ofMinutes(15))
        assertThat(defaults.from).isEqualTo(LocalTime.of(6, 0))
        assertThat(defaults.until).isEqualTo(LocalTime.of(23, 0))

        val bound = bind("max-age" to "10m", "from" to "07:30", "until" to "22:00").energyPull
        assertThat(bound.maxAge).isEqualTo(Duration.ofMinutes(10))
        assertThat(bound.from).isEqualTo(LocalTime.of(7, 30))
        assertThat(bound.until).isEqualTo(LocalTime.of(22, 0))
        assertThat(bind("max-age" to "10m").toSettings().energyPull.maxAge).describedAs("reaches the sync settings").isEqualTo(Duration.ofMinutes(10))

        assertThatThrownBy { bind("max-age" to "9m") }.isInstanceOf(RuntimeException::class.java)
        assertThatThrownBy { bind("max-age" to "5m") }.isInstanceOf(RuntimeException::class.java)
    }

    @Test
    fun `a window that wraps past midnight or is empty fails at startup`() {
        assertThatThrownBy { bind("from" to "23:00", "until" to "06:00") }.isInstanceOf(RuntimeException::class.java)
        assertThatThrownBy { bind("from" to "06:00", "until" to "06:00") }.isInstanceOf(RuntimeException::class.java)
    }
}
