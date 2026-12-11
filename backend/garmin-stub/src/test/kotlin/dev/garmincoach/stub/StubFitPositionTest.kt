package dev.garmincoach.stub

import com.garmin.fit.Decode
import com.garmin.fit.MesgBroadcaster
import com.garmin.fit.RecordMesg
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.io.ByteArrayInputStream
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

/** ADR 0009 section 9 H5/H6: outdoor stub FIT records carry synthetic positions, indoor ones none. */
class StubFitPositionTest {
    private val noise = Noise(42)
    private val zone = ZoneId.of("UTC")
    private val date = LocalDate.of(2026, 1, 5)

    private fun records(kind: ActivityKind, minutes: Int = 30): List<RecordMesg> {
        val fit = FitFiles.fit(ActivityPlan.create(noise, date, 0, kind, LocalTime.of(8, 0), minutes, zone, recoverySeconds = 60))
        val out = mutableListOf<RecordMesg>()
        val broadcaster = MesgBroadcaster(Decode())
        broadcaster.addListener(com.garmin.fit.RecordMesgListener { out += it })
        broadcaster.run(ByteArrayInputStream(fit))
        return out
    }

    @Test
    fun `outdoor activities carry positions on a closed loop near the synthetic spot`() {
        for (kind in listOf(ActivityKind.RUN, ActivityKind.RIDE, ActivityKind.WALK, ActivityKind.HIKE)) {
            val positioned = records(kind).filter { it.positionLat != null && it.positionLong != null }
            assertThat(positioned.size).describedAs(kind.typeKey).isGreaterThan(2)
            val lats = positioned.map { it.positionLat * 180.0 / 2_147_483_648.0 }
            val lons = positioned.map { it.positionLong * 180.0 / 2_147_483_648.0 }
            assertThat(lats).allMatch { Math.abs(it) < 0.01 }
            assertThat(lons).allMatch { Math.abs(it + 30.0) < 0.01 }
            assertThat(lons.max() - lons.min()).isGreaterThan(0.001)
            assertThat(positioned.first().positionLat).isBetween(positioned.last().positionLat - 50, positioned.last().positionLat + 50)
        }
    }

    @Test
    fun `indoor activities carry no positions`() {
        for (kind in listOf(ActivityKind.STRENGTH, ActivityKind.BASKETBALL, ActivityKind.YOGA)) {
            val all = records(kind)
            assertThat(all).describedAs(kind.typeKey).isNotEmpty()
            assertThat(all).allMatch { it.positionLat == null && it.positionLong == null }
        }
    }

    @Test
    fun `positions are deterministic`() {
        assertThat(FitFiles.fit(ActivityPlan.create(noise, date, 0, ActivityKind.RUN, LocalTime.of(8, 0), 30, zone)))
            .isEqualTo(FitFiles.fit(ActivityPlan.create(noise, date, 0, ActivityKind.RUN, LocalTime.of(8, 0), 30, zone)))
    }
}
