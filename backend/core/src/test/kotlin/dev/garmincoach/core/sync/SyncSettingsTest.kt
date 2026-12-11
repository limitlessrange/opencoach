package dev.garmincoach.core.sync

import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import java.time.ZoneOffset

class SyncSettingsTest {
    @Test
    fun `overlapDays below one is rejected because the incremental window would miss days in another zone`() {
        assertThatThrownBy { SyncSettings(zone = ZoneOffset.UTC, overlapDays = 0) }
            .isInstanceOf(IllegalArgumentException::class.java)
            .hasMessageContaining("overlapDays")
        assertThat(SyncSettings(zone = ZoneOffset.UTC, overlapDays = 1).overlapDays).isEqualTo(1)
    }
}
