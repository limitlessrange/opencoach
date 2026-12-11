package dev.garmincoach.stub

import com.garmin.fit.DateTime
import com.garmin.fit.FileEncoder
import com.garmin.fit.FileIdMesg
import com.garmin.fit.Fit
import com.garmin.fit.Manufacturer
import com.garmin.fit.RecordMesg
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.nio.file.Files
import java.time.LocalDate
import java.time.ZoneId
import java.util.Date

/**
 * The stub encodes FIT files in memory (the SDK's file encoder wrote every message unbuffered, which dominated the time
 * of a stub sync). The bytes must be exactly what the file encoder writes, for every activity of the stub's window.
 */
class FitFilesTest {
    private val zone = ZoneId.of("UTC")
    private val today = LocalDate.of(2026, 11, 22)

    /** The previous implementation, kept as the reference. */
    private fun withFileEncoder(activity: ActivityPlan, strength: StrengthSessionPlan?): ByteArray {
        val file = Files.createTempFile("garmin-stub-reference", ".fit")
        try {
            val encoder = FileEncoder(file.toFile(), Fit.ProtocolVersion.V2_0)
            encoder.write(
                FileIdMesg().apply {
                    type = com.garmin.fit.File.ACTIVITY
                    manufacturer = Manufacturer.GARMIN
                    product = 1
                    timeCreated = DateTime(Date.from(activity.start))
                },
            )
            (activity.heartRate + activity.tailHeartRate).forEachIndexed { index, bpm ->
                encoder.write(
                    RecordMesg().apply {
                        timestamp = DateTime(Date.from(activity.sampleInstant(index)))
                        heartRate = bpm.toShort()
                        if (activity.kind.outdoor) {
                            val (lat, lon) = SyntheticLoop.at(index.toDouble() / (activity.heartRate.size - 1).coerceAtLeast(1))
                            positionLat = lat
                            positionLong = lon
                        }
                    },
                )
            }
            if (strength != null) StrengthScenario.messages(activity, strength).forEach(encoder::write)
            encoder.close()
            return Files.readAllBytes(file)
        } finally {
            Files.deleteIfExists(file)
        }
    }

    @Test
    fun `the in-memory encoder writes the same bytes as the file encoder for every activity of the window`() {
        val days = Days(20_260_101L, zone, today)
        var compared = 0
        var strengthCompared = 0
        var outdoorCompared = 0
        generateSequence(today) { it.minusDays(1) }.take(130).mapNotNull(days::day).forEach { day ->
            day.activities.forEach { activity ->
                val strength = days.strengthSession(activity)
                assertThat(FitFiles.fit(activity, strength)).describedAs("activity ${activity.id}").isEqualTo(withFileEncoder(activity, strength))
                compared++
                if (strength != null) strengthCompared++
                if (activity.kind.outdoor) outdoorCompared++
            }
        }
        assertThat(compared).isGreaterThan(30)
        assertThat(strengthCompared).describedAs("strength sessions compared").isGreaterThan(0)
        assertThat(outdoorCompared).describedAs("outdoor activities compared").isGreaterThan(0)
    }
}
