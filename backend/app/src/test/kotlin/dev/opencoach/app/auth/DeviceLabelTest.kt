package dev.opencoach.app.auth

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import tools.jackson.databind.json.JsonMapper
import java.nio.file.Files
import java.nio.file.Path

/** ADR 0049 section 3.4: the device label a web session gets from its User-Agent; the rows are the ADR's fixture. */
class DeviceLabelTest {

    private val rows = JsonMapper.builder().build().readTree(Files.readString(Path.of("../../docs/adr/0049-fixtures/device-labels.json")))

    @Test
    fun `every row of the fixture gives the label the ADR names`() {
        assertThat(rows.size()).isGreaterThan(10)
        for (row in rows) {
            val userAgent = row.get("userAgent").let { if (it.isNull) null else it.asString() }
            val expected = row.get("label").let { if (it.isNull) null else it.asString() }
            assertThat(DeviceLabel.of(userAgent)).describedAs("User-Agent: $userAgent").isEqualTo(expected)
        }
    }
}
