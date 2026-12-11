package dev.garmincoach.mobile.ui.snapshot

import kotlin.test.Test
import kotlin.test.assertTrue

/** Run with `./gradlew :mobile-ui:snapshots --tests '*Today*'`; PNGs in ui/build/snapshots/today/. */
class TodaySnapshotTest {
    @Test
    fun `today renders on iPhone and iPad, light and dark, and at AX3`() {
        val files = Snapshots.render("today", "today")
        assertTrue(files.all { it.length() > 10_000 }, "every snapshot has content: ${files.map { "${it.name}=${it.length()}" }}")
    }
}
