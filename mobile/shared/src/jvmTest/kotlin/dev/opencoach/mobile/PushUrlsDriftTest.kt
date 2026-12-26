package dev.opencoach.mobile

import dev.opencoach.mobile.push.PushTaps
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.test.fail

/**
 * ADR 0050 A6: the app opens a page only for a url on its list, so a url the server starts to send must be noticed. This reads the url literals of the
 * backend's `PushWords.kt` (every string that starts with a slash) and compares them with [PushTaps.URLS] and the workout url. A new url there fails
 * this test (and its Swift twin `PushUrlsTests`, which reads the same file); the fix is to add it to both lists and to the page mapping, or to decide
 * that the app opens Vandaag for it. Fails, never skips, when the file is missing.
 */
class PushUrlsDriftTest {
    private fun urlsOfPushWords(): Set<String> {
        val path = System.getProperty("gc.pushwords") ?: fail("system property gc.pushwords is not set")
        val file = File(path)
        if (!file.exists()) fail("PushWords.kt not found at $path")
        // A string that starts with a slash and a letter (a comment's `"training"/"workout"` has a lone slash between two strings).
        return Regex("\"(/[a-z][^\"]*)\"").findAll(file.readText()).map { it.groupValues[1].replace("\${single.id}", "1") }.toSet()
    }

    @Test
    fun the_urls_PushWords_can_produce_are_exactly_the_list_of_the_app() {
        val produced = urlsOfPushWords()
        assertTrue(produced.size >= 7, "found only $produced")
        assertEquals(PushTaps.URLS.toSet() + "/workouts/1?feel=1", produced)
    }

    @Test
    fun every_url_PushWords_can_produce_is_listed() {
        urlsOfPushWords().forEach { assertTrue(PushTaps.isListed(it), "not on the list: $it") }
    }
}
