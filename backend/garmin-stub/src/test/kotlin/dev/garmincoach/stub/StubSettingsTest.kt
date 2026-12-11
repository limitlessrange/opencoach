package dev.garmincoach.stub

import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import java.time.ZoneId

class StubSettingsTest {
    @Test
    fun `defaults apply when nothing is set`() {
        val settings = StubSettings.parse(emptyMap())
        assertThat(settings.port).isEqualTo(8090)
        assertThat(settings.bind).isEqualTo("127.0.0.1")
        assertThat(settings.seed).isEqualTo(20_260_101L)
    }

    @Test
    fun `valid values are used`() {
        val settings = StubSettings.parse(mapOf("STUB_PORT" to "0", "STUB_SEED" to "-5", "STUB_ZONE" to "Europe/Amsterdam", "STUB_BIND" to "0.0.0.0"))
        assertThat(settings).isEqualTo(StubSettings("0.0.0.0", 0, -5L, ZoneId.of("Europe/Amsterdam")))
    }

    @Test
    fun `an invalid port, seed or zone fails with a message naming the variable`() {
        listOf("STUB_PORT" to "abc", "STUB_PORT" to "70000", "STUB_PORT" to "-1", "STUB_SEED" to "1.5", "STUB_ZONE" to "Mars/Base").forEach { (name, value) ->
            assertThatThrownBy { StubSettings.parse(mapOf(name to value)) }
                .describedAs("$name=$value")
                .isInstanceOf(IllegalArgumentException::class.java)
                .hasMessageContaining(name).hasMessageContaining(value)
        }
        assertThatThrownBy { StubSettings.parse(mapOf("STUB_PORT" to "abc")) }.hasMessageContaining("STUB_PORT")
    }
}
