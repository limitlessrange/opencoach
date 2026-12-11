package dev.garmincoach.mobile.ui.snapshot

import kotlin.test.Test
import kotlin.test.assertTrue

/** Run with `./gradlew :mobile-ui:snapshots --tests '*Insights*'`; PNGs in ui/build/snapshots/insights/. */
class InsightsSnapshotTest {
    @Test
    fun `wat werkt renders on iPhone and iPad, light and dark, and at AX3`() {
        val files = Snapshots.render("insights", "insights", Snapshots.DEFAULT.map { v ->
            // The page is longer than the default "long" height; show all of it.
            when (v.name) {
                "iphone-long-light", "iphone-long-dark" -> v.copy(height = 4600)
                "iphone-long-ax3" -> v.copy(height = 9000)
                "ipad-long-light" -> v.copy(height = 2600)
                else -> v
            }
        })
        assertTrue(files.all { it.length() > 10_000 }, "every snapshot has content: ${files.map { "${it.name}=${it.length()}" }}")
    }
}
