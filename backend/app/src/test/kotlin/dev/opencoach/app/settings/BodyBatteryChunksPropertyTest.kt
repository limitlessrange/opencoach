package dev.opencoach.app.settings

import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import org.springframework.boot.context.properties.bind.Binder
import org.springframework.boot.context.properties.source.MapConfigurationPropertySource

/** ADR 0034 section 3.1: `garmincoach.sync.body-battery-chunks` is 96 by default, 0 = not sent, otherwise 1..288; else the startup fails. */
class BodyBatteryChunksPropertyTest {
    private fun bind(value: String?): SyncProperties {
        val source = if (value == null) emptyMap() else mapOf("garmincoach.sync.body-battery-chunks" to value)
        return Binder(MapConfigurationPropertySource(source)).bindOrCreate("garmincoach.sync", SyncProperties::class.java)
    }

    @Test
    fun `body-battery-chunks defaults to 96`() {
        assertThat(bind(null).bodyBatteryChunks).isEqualTo(96)
    }

    @Test
    fun `body-battery-chunks accepts 0 and 1 to 288`() {
        assertThat(listOf("0", "1", "96", "288").map { bind(it).bodyBatteryChunks }).containsExactly(0, 1, 96, 288)
    }

    @Test
    fun `any other body-battery-chunks fails at startup`() {
        for (bad in listOf("-1", "289", "1000", "many")) {
            assertThatThrownBy { bind(bad) }.describedAs(bad).isInstanceOf(RuntimeException::class.java)
        }
    }
}
