package dev.garmincoach.mobile

import dev.garmincoach.mobile.api.CoachNote
import dev.garmincoach.mobile.api.GarminCoachApi
import dev.garmincoach.mobile.api.NoteStatus
import dev.garmincoach.mobile.state.LoadState
import dev.garmincoach.mobile.state.TodayStore
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockEngineConfig
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

/** ADR 0027 sections 2, 3 and 6: the coach's note on Vandaag: READY shows, WRITING is read once more, failures and NONE show nothing. */
@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class CoachNoteStoreTest {
    private val ready = """{"status":"READY","date":"2026-12-01","partOfDay":"MORNING","text":"Je herstel is goed.","writtenAt":"2026-12-01T06:40:00Z"}"""
    private val writing = """{"status":"WRITING","date":"2026-12-01","partOfDay":"MORNING"}"""
    private val none = """{"status":"NONE"}"""

    /** [answers] are served in order for GET /api/coach/note (the last one repeats); null = a 500. */
    private fun TestScope.api(paths: MutableList<String>, answers: List<String?>): GarminCoachApi {
        var n = 0
        return GarminCoachApi("http://stub", HttpClient(MockEngine(MockEngineConfig().apply {
            dispatcher = StandardTestDispatcher(testScheduler)
            addHandler { req ->
                val path = req.url.encodedPath
                paths += "${req.method.value} $path"
                val json = headersOf(HttpHeaders.ContentType, "application/json")
                if (path == "/api/coach/note") {
                    val body = answers[minOf(n++, answers.size - 1)]
                    if (body == null) respond("""{"code":"BOOM"}""", HttpStatusCode.InternalServerError, json) else respond(body, HttpStatusCode.OK, json)
                } else respond("{}", HttpStatusCode.OK, json)
            }
        })))
    }

    private fun TodayStore.shown(): CoachNote? = (note.state.value as? LoadState.Data)?.value?.takeIf { it.status == NoteStatus.READY }
    private fun List<String>.noteReads() = count { it == "GET /api/coach/note" }

    @Test
    fun `a READY note is shown with its text`() = runTest {
        val paths = mutableListOf<String>()
        val store = TodayStore(this, api(paths, listOf(ready))) {}
        store.reload()
        advanceUntilIdle()
        assertEquals("Je herstel is goed.", store.shown()?.text)
        assertEquals(1, paths.noteReads())
    }

    @Test
    fun `a NONE note shows nothing`() = runTest {
        val paths = mutableListOf<String>()
        val store = TodayStore(this, api(paths, listOf(none))) {}
        store.reload()
        advanceUntilIdle()
        assertEquals(null, store.shown())
        assertEquals(1, paths.noteReads())
    }

    @Test
    fun `an unknown status counts as NONE`() = runTest {
        val paths = mutableListOf<String>()
        val store = TodayStore(this, api(paths, listOf("""{"status":"SOMETHING_NEW"}"""))) {}
        store.reload()
        advanceUntilIdle()
        assertEquals(NoteStatus.NONE, (store.note.state.value as LoadState.Data).value.status)
    }

    @Test
    fun `a failed note read shows nothing`() = runTest {
        val paths = mutableListOf<String>()
        val store = TodayStore(this, api(paths, listOf(null))) {}
        store.reload()
        advanceUntilIdle()
        assertIs<LoadState.Error>(store.note.state.value)
        assertEquals(null, store.shown())
    }

    @Test
    fun `a WRITING note is read once more after the pause and then shows`() = runTest {
        val paths = mutableListOf<String>()
        val pauses = mutableListOf<Long>()
        val store = TodayStore(this, api(paths, listOf(writing, ready)), pause = { pauses += it })
        store.reload()
        advanceUntilIdle()
        assertEquals(listOf(6000L), pauses)
        assertEquals(2, paths.noteReads())
        assertEquals("Je herstel is goed.", store.shown()?.text)
    }

    @Test
    fun `a note that is WRITING twice is not read a third time`() = runTest {
        val paths = mutableListOf<String>()
        val store = TodayStore(this, api(paths, listOf(writing, writing, ready))) {}
        store.reload()
        advanceUntilIdle()
        assertEquals(2, paths.noteReads())
        assertEquals(null, store.shown())
    }

    @Test
    fun `nobody logged in means no note request`() = runTest {
        val paths = mutableListOf<String>()
        val store = TodayStore(this, api(paths, listOf(ready)), noteAllowed = { false }) {}
        store.reload()
        advanceUntilIdle()
        assertEquals(0, paths.noteReads())
        assertEquals(null, store.shown())
    }

    @Test
    fun `a saved check-in does not read the note again`() = runTest {
        val paths = mutableListOf<String>()
        val store = TodayStore(this, api(paths, listOf(ready))) {}
        store.reload()
        advanceUntilIdle()
        store.answerEnergy(4)
        advanceUntilIdle()
        assertEquals(1, paths.noteReads())
    }
}
