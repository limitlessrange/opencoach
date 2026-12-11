package dev.garmincoach.mobile.ui.snapshot

import kotlin.test.Test
import kotlin.test.assertTrue

/** D91 (batch 8): the search hint of Zoeken ends in an ellipsis when it does not fit (AX5, light and dark). PNGs in ui/build/snapshots/search-hint/. */
class SearchHintSnapshotTest {
    @Test
    fun `renders Zoeken at AX5 for review`() {
        val vs = listOf(Variant("iphone-ax5-light", 393, 1700, ax5 = true), Variant("iphone-ax5-dark", 393, 1700, dark = true, ax5 = true))
        val files = Snapshots.render("search-hint", "today", vs, detail = "food-add::SEARCH")
        assertTrue(files.all { it.length() > 10_000 })
    }
}
