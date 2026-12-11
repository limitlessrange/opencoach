package dev.garmincoach.mobile.ui.snapshot

import kotlin.test.Test
import kotlin.test.assertTrue

/** The component library with the mock's numbers: `./gradlew :mobile-ui:snapshots --tests '*Gallery*'`. */
class GallerySnapshotTest {
    @Test
    fun `the component gallery renders in light and dark`() {
        val files = Snapshots.render(
            "gallery", "gallery",
            listOf(Variant("iphone-long-light", 393, 2600), Variant("iphone-long-dark", 393, 2600, dark = true), Variant("ipad-long-light", 1180, 2000)),
        )
        assertTrue(files.all { it.length() > 10_000 })
    }
}
