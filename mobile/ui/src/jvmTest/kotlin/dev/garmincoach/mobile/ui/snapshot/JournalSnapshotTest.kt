package dev.garmincoach.mobile.ui.snapshot

import kotlin.test.Test
import kotlin.test.assertTrue

/** Run with `./gradlew :mobile-ui:snapshots --tests '*Journal*'`; PNGs in ui/build/snapshots/{journal,body}/. */
class JournalSnapshotTest {
    @Test
    fun `the journal renders on iPhone and iPad, light and dark, and at AX3`() {
        val files = Snapshots.render("journal", "journal")
        assertTrue(files.all { it.length() > 10_000 }, "every snapshot has content: ${files.map { "${it.name}=${it.length()}" }}")
    }

    @Test
    fun `the body map renders on iPhone and iPad, light and dark, and at AX3`() {
        val files = Snapshots.render("body", "body")
        assertTrue(files.all { it.length() > 10_000 }, "every snapshot has content: ${files.map { "${it.name}=${it.length()}" }}")
    }
}
