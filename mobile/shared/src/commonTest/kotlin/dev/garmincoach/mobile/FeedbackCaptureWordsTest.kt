package dev.garmincoach.mobile

import dev.garmincoach.mobile.i18n.Lang
import dev.garmincoach.mobile.i18n.feedback
import dev.garmincoach.mobile.i18n.feedbackCapture
import kotlin.test.Test
import kotlin.test.assertEquals

/** ADR 0032 section 12.5: the two app-only words of the screenshot bar, verbatim, and the 8.1 dictionary stays at its twenty keys. */
class FeedbackCaptureWordsTest {
    @Test
    fun `the capture words equal the table of section 12 in NL`() {
        assertEquals("Feedback geven met deze screenshot?", Lang.NL.feedbackCapture["feedback.capture.prompt"])
        assertEquals("Niet nu", Lang.NL.feedbackCapture["feedback.capture.notNow"])
        assertEquals("Feedback geven", Lang.NL.feedback["feedback.title"])
    }

    @Test
    fun `the capture words equal the table of section 12 in EN`() {
        assertEquals("Send feedback with this screenshot?", Lang.EN.feedbackCapture["feedback.capture.prompt"])
        assertEquals("Not now", Lang.EN.feedbackCapture["feedback.capture.notNow"])
        assertEquals("Send feedback", Lang.EN.feedback["feedback.title"])
    }

    @Test
    fun `the capture dictionary holds only its two keys and the shared dictionary none of them`() {
        val keys = setOf("feedback.capture.prompt", "feedback.capture.notNow")
        assertEquals(keys, Lang.NL.feedbackCapture.keys)
        assertEquals(keys, Lang.EN.feedbackCapture.keys)
        assertEquals(20, Lang.NL.feedback.keys.size)
        assertEquals(20, Lang.EN.feedback.keys.size)
        assertEquals(emptySet(), Lang.NL.feedback.keys.intersect(keys))
        assertEquals(emptySet(), Lang.EN.feedback.keys.intersect(keys))
    }
}
