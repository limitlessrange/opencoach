package dev.garmincoach.mobile.ui.snapshot

import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * Run with `./gradlew :mobile-ui:snapshots --tests '*Days*'`; PNGs in ui/build/snapshots/days/. iPhone opens on today's
 * details (the list is behind "‹ Dagen"); iPad shows the icon rail, the day list and the details side by side.
 */
class DaysSnapshotTest {
    @Test
    fun `days renders on iPhone and iPad, light and dark, and at AX3`() {
        val files = Snapshots.render("days", "days")
        assertTrue(files.all { it.length() > 10_000 }, "every snapshot has content: ${files.map { "${it.name}=${it.length()}" }}")
    }
}
