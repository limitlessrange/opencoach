package dev.garmincoach.mobile

import dev.garmincoach.mobile.api.ApiJson
import dev.garmincoach.mobile.api.ChatMessage
import dev.garmincoach.mobile.api.ChatReply
import dev.garmincoach.mobile.api.ChatRole
import dev.garmincoach.mobile.api.CoachMessages
import dev.garmincoach.mobile.api.CoachProfile
import dev.garmincoach.mobile.api.CoachStatus
import dev.garmincoach.mobile.api.IntegrationsResponse
import dev.garmincoach.mobile.api.OpenReply
import dev.garmincoach.mobile.api.Proposal
import dev.garmincoach.mobile.api.ReplyKind
import dev.garmincoach.mobile.state.ChatProblem
import dev.garmincoach.mobile.state.ChatStore
import dev.garmincoach.mobile.state.PlanStore
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class ChatStoreTest {
    private var day = "2026-12-01"
    private val coachReply = ChatMessage(9, ChatRole.COACH, "Ik zet het naar 20:30.", "2026-12-01T10:00:00Z")

    private fun reply(message: ChatMessage = coachReply, proposals: List<Proposal> = emptyList()) =
        ApiJson.encodeToString(ChatReply.serializer(), ChatReply(message, proposals))

    /** The client clock at send start: one second before the fixture replies were stored. */
    private val sendStart = dev.garmincoach.mobile.format.instantEpochSeconds("2026-12-01T09:59:59Z") ?: 0L

    private fun TestScope.chat(server: PlanServer, plan: PlanStore? = null) =
        ChatStore(this, server.api(this), today = { day }, language = { "en" }, plan = plan, nowEpoch = { sendStart })

    @Test
    fun `opening loads the latest messages in order and whether there are more`() = runTest {
        val server = PlanServer { _, _, _, _ -> Answer(body = Fixtures.planMessages) }
        val chat = chat(server)
        chat.open()
        advanceUntilIdle()
        assertEquals(listOf(3L, 4L, 5L), chat.state.value.messages.map { it.id })
        assertTrue(chat.state.value.hasMore)
        assertTrue(chat.state.value.loaded)
        assertEquals("limit=30", server.seen.single().query)
    }

    @Test
    fun `a failed load keeps the error for the load error line`() = runTest {
        val server = PlanServer { _, _, _, _ -> Answer(500, problem("BOOM")) }
        val chat = chat(server)
        chat.open()
        advanceUntilIdle()
        assertEquals(500, chat.state.value.loadError?.status)
        assertTrue(!chat.state.value.loaded)
    }

    @Test
    fun `earlier messages are put in front and read before the oldest id`() = runTest {
        val older = ApiJson.encodeToString(CoachMessages.serializer(), CoachMessages(listOf(ChatMessage(1, ChatRole.USER, "Hoi"), ChatMessage(2, ChatRole.COACH, "Hallo")), hasMore = false))
        val server = PlanServer { _, _, q, _ -> if (q.contains("before")) Answer(body = older) else Answer(body = Fixtures.planMessages) }
        val chat = chat(server)
        chat.open()
        advanceUntilIdle()
        chat.loadEarlier()
        advanceUntilIdle()
        assertEquals(listOf(1L, 2L, 3L, 4L, 5L), chat.state.value.messages.map { it.id })
        assertTrue(!chat.state.value.hasMore)
        assertEquals("before=3&limit=30", server.seen.last().query)
    }

    @Test
    fun `a sent message shows your text and the reply and sends the app language`() = runTest {
        val server = PlanServer { m, _, _, _ -> if (m == "POST") Answer(body = reply()) else Answer(body = Fixtures.planMessages) }
        val chat = chat(server)
        chat.open()
        advanceUntilIdle()
        chat.send("  Kan het later?  ")
        assertTrue(chat.state.value.typing)
        assertEquals("Kan het later?", chat.state.value.pending)
        advanceUntilIdle()
        val s = chat.state.value
        assertTrue(!s.typing)
        assertNull(s.pending)
        assertEquals(listOf(ChatRole.USER, ChatRole.COACH), s.messages.takeLast(2).map { it.role })
        assertEquals("Kan het later?", s.messages[s.messages.size - 2].text)
        assertEquals("""{"text":"Kan het later?","language":"en"}""", server.seen.single { it.method == "POST" }.body)
    }

    @Test
    fun `a tool limit reply keeps its kind so the screen can say the tool limit words`() = runTest {
        val limited = coachReply.copy(kind = ReplyKind.TOOL_LIMIT, text = "Server-tekst die niet getoond wordt")
        val server = PlanServer { _, _, _, _ -> Answer(body = reply(limited)) }
        val chat = chat(server)
        chat.send("Doe alles")
        advanceUntilIdle()
        assertEquals(ReplyKind.TOOL_LIMIT, chat.state.value.messages.last().kind)
    }

    @Test
    fun `nothing is sent for blank text or while a turn is running`() = runTest {
        val server = PlanServer { _, _, _, _ -> Answer(body = reply()) }
        val chat = chat(server)
        chat.send("   ")
        chat.send("a".repeat(2001))
        advanceUntilIdle()
        assertEquals(0, server.seen.size)
        chat.send("een")
        chat.send("twee")
        advanceUntilIdle()
        assertEquals(1, server.count("POST"))
    }

    @Test
    fun `a 429 keeps your text and holds the composer until the next local day`() = runTest {
        val server = PlanServer { _, _, _, _ -> Answer(429, problem("COACH_DAILY_LIMIT")) }
        val chat = chat(server)
        chat.send("Nog een vraag")
        advanceUntilIdle()
        assertEquals(ChatProblem.LIMIT, chat.state.value.problem)
        assertEquals("Nog een vraag", chat.state.value.pending)
        assertTrue(chat.state.value.messages.isEmpty(), "a refused turn is not in the transcript")
        assertTrue(chat.limitActive())
        chat.send("Nog een")
        advanceUntilIdle()
        assertEquals(1, server.count("POST"), "no second try on the same day")
        day = "2026-12-02"
        assertTrue(!chat.limitActive())
        server.handler = { _, _, _, _ -> Answer(body = reply()) }
        chat.send("Goedemorgen")
        advanceUntilIdle()
        assertNull(chat.state.value.problem)
        assertEquals(2, chat.state.value.messages.size)
    }

    @Test
    fun `a 502 stores nothing and the retry sends the same text again`() = runTest {
        var fail = true
        val server = PlanServer { _, _, _, _ -> if (fail) Answer(502, problem("COACH_FAILED")) else Answer(body = reply()) }
        val chat = chat(server)
        chat.send("Past kracht woensdag?")
        advanceUntilIdle()
        assertEquals(ChatProblem.FAILED, chat.state.value.problem)
        assertEquals("Past kracht woensdag?", chat.state.value.pending)
        assertTrue(chat.state.value.messages.isEmpty())
        fail = false
        chat.retry()
        advanceUntilIdle()
        assertNull(chat.state.value.problem)
        assertNull(chat.state.value.pending)
        assertEquals(2, chat.state.value.messages.size)
        assertEquals(2, server.seen.count { it.body?.contains("Past kracht woensdag?") == true })
    }

    @Test
    fun `a 503 MODEL_BUSY keeps the text with a busy problem and the retry sends it again`() = runTest {
        var busy = true
        val server = PlanServer { _, _, _, _ -> if (busy) Answer(503, problem("MODEL_BUSY")) else Answer(body = reply()) }
        val chat = chat(server)
        chat.send("Past kracht woensdag?")
        advanceUntilIdle()
        assertEquals(ChatProblem.BUSY, chat.state.value.problem, "not UNAVAILABLE: the coach is linked")
        assertEquals("Past kracht woensdag?", chat.state.value.pending)
        assertTrue(chat.state.value.messages.isEmpty())
        busy = false
        chat.retry()
        advanceUntilIdle()
        assertNull(chat.state.value.problem)
        assertNull(chat.state.value.pending)
        assertEquals(2, chat.state.value.messages.size)
    }

    @Test
    fun `a 503 MODEL_BUSY on the opening stays quiet`() = runTest {
        val server = openServer(open = { Answer(503, problem("MODEL_BUSY")) })
        val chat = chat(server)
        chat.open()
        advanceUntilIdle()
        assertNull(chat.state.value.problem)
        assertTrue(chat.state.value.loaded)
        assertTrue(chat.state.value.messages.isEmpty())
        assertTrue(!chat.state.value.opening)
    }

    @Test
    fun `a 503 stores nothing and says the coach is unavailable`() = runTest {
        val server = PlanServer { _, _, _, _ -> Answer(503, problem("COACH_UNAVAILABLE")) }
        val chat = chat(server)
        chat.send("Hallo")
        advanceUntilIdle()
        assertEquals(ChatProblem.UNAVAILABLE, chat.state.value.problem)
        assertNull(chat.state.value.pending)
        assertTrue(chat.state.value.messages.isEmpty())
    }

    @Test
    fun `a 409 COACH_DISABLED moves the chat to the off state`() = runTest {
        val server = PlanServer { _, _, _, _ -> Answer(409, problem("COACH_DISABLED")) }
        val chat = chat(server)
        chat.send("Hallo")
        advanceUntilIdle()
        assertEquals(ChatProblem.DISABLED, chat.state.value.problem)
        chat.clearDisabled()
        assertNull(chat.state.value.problem)
    }

    @Test
    fun `a network failure counts as a failed turn`() = runTest {
        val server = PlanServer { _, _, _, _ -> throw IllegalStateException("offline") }
        val chat = chat(server)
        chat.send("Hallo")
        advanceUntilIdle()
        assertEquals(ChatProblem.FAILED, chat.state.value.problem)
        assertEquals("Hallo", chat.state.value.pending)
        assertTrue(chat.state.value.messages.isEmpty())
    }

    @Test
    fun `a timeout that the server did store reads the messages and drops the temporary one`() = runTest {
        val stored = ApiJson.encodeToString(
            CoachMessages.serializer(),
            CoachMessages(listOf(ChatMessage(40, ChatRole.USER, "Hallo", "2026-12-01T10:00:00Z"), ChatMessage(41, ChatRole.COACH, "Dag!", "2026-12-01T10:00:09Z"))),
        )
        val server = PlanServer { m, _, _, _ -> if (m == "POST") throw IllegalStateException("timeout") else Answer(body = stored) }
        val chat = chat(server)
        chat.send("Hallo")
        advanceUntilIdle()
        assertNull(chat.state.value.problem)
        assertNull(chat.state.value.pending)
        assertEquals(listOf(40L, 41L), chat.state.value.messages.map { it.id })
    }

    @Test
    fun `an older message with the same text is not mistaken for the turn that timed out`() = runTest {
        val old = ApiJson.encodeToString(CoachMessages.serializer(), CoachMessages(listOf(ChatMessage(7, ChatRole.USER, "Ja", "2026-11-20T10:00:00Z"))))
        val server = PlanServer { m, _, _, _ -> if (m == "POST") throw IllegalStateException("timeout") else Answer(body = old) }
        val chat = chat(server)
        chat.send("Ja")
        advanceUntilIdle()
        assertEquals(ChatProblem.FAILED, chat.state.value.problem)
        assertEquals("Ja", chat.state.value.pending)
    }

    @Test
    fun `a proxy 504 without a code is re-read like a timeout and a 502 with a code is not`() = runTest {
        val stored = ApiJson.encodeToString(CoachMessages.serializer(), CoachMessages(listOf(ChatMessage(40, ChatRole.USER, "Hallo", "2026-12-01T10:00:00Z"))))
        val server = PlanServer { m, _, _, _ -> if (m == "POST") Answer(504, "") else Answer(body = stored) }
        val first = chat(server)
        first.send("Hallo")
        advanceUntilIdle()
        assertNull(first.state.value.pending, "the 504 turn was stored, so no Opnieuw")
        val coded = PlanServer { m, _, _, _ -> if (m == "POST") Answer(502, problem("COACH_FAILED")) else Answer(body = stored) }
        val other = chat(coded)
        other.send("Hallo")
        advanceUntilIdle()
        assertEquals(0, coded.count("GET /api/coach/messages"), "COACH_FAILED stores nothing, no re-read")
        assertEquals(ChatProblem.FAILED, other.state.value.problem)
    }

    @Test
    fun `a timeout that the server did not store still offers Opnieuw after the re-read`() = runTest {
        val server = PlanServer { m, _, _, _ -> if (m == "POST") throw IllegalStateException("timeout") else Answer(body = Fixtures.planMessages) }
        val chat = chat(server)
        chat.send("Hallo")
        advanceUntilIdle()
        assertEquals(ChatProblem.FAILED, chat.state.value.problem)
        assertEquals("Hallo", chat.state.value.pending)
        assertEquals(1, server.count("GET /api/coach/messages"), "the messages were read before Opnieuw")
    }

    @Test
    fun `a reply with proposals keeps them and makes the week read again`() = runTest {
        val proposal = week().proposals.first()
        val server = PlanServer { m, p, _, _ ->
            when {
                m == "POST" -> Answer(body = reply(coachReply.copy(proposalIds = listOf(7)), listOf(proposal)))
                p == "/api/week" -> Answer(body = week().encode())
                else -> Answer(404, problem("NOT_IN_TEST"))
            }
        }
        val api = server.api(this)
        val plan = PlanStore(this, api, { day }, { "nl" })
        val chat = ChatStore(this, api, { day }, { "nl" }, plan)
        chat.send("Maak het rustiger")
        advanceUntilIdle()
        assertEquals(proposal, chat.state.value.proposals[7])
        assertEquals(1, server.count("GET /api/week"))
    }

    @Test
    fun `the chat request waits 120 seconds and no other request sets a timeout`() = runTest {
        val server = PlanServer { m, _, _, _ -> if (m == "POST") Answer(body = reply()) else Answer(body = Fixtures.planMessages) }
        val chat = chat(server)
        chat.open()
        advanceUntilIdle()
        chat.send("Hallo")
        advanceUntilIdle()
        assertEquals(120_000L, server.seen.single { it.method == "POST" }.requestTimeoutMs)
        // Darwin maps only the socket timeout to the request's timeoutInterval (default 60 s).
        assertEquals(120_000L, server.seen.single { it.method == "POST" }.socketTimeoutMs)
        assertNull(server.seen.single { it.method == "GET" }.requestTimeoutMs)
    }

    // ---- R37: the coach opens the intake ----

    private val greeting = ChatMessage(20, ChatRole.COACH, "Hoi! Wat is je doel?", "2026-12-01T10:00:00Z")
    private val empty = ApiJson.encodeToString(CoachMessages.serializer(), CoachMessages(emptyList(), hasMore = false))

    private fun openServer(
        messages: String = empty,
        intakeDone: Boolean = false,
        enabled: Boolean = true,
        available: Boolean = true,
        open: () -> Answer = { Answer(body = ApiJson.encodeToString(OpenReply.serializer(), OpenReply(greeting))) },
    ) = PlanServer { m, path, _, _ ->
        when {
            path == "/api/coach/messages/open" -> open()
            path == "/api/coach/profile" -> Answer(body = ApiJson.encodeToString(CoachProfile.serializer(), CoachProfile(enabled = enabled, intakeDone = intakeDone)))
            path == "/api/integrations" -> Answer(body = ApiJson.encodeToString(IntegrationsResponse.serializer(), IntegrationsResponse(coach = CoachStatus(available = available, enabled = enabled))))
            m == "POST" -> Answer(body = reply())
            else -> Answer(body = messages)
        }
    }

    @Test
    fun `an empty intake chat is opened once and the greeting is appended`() = runTest {
        val server = openServer()
        val chat = chat(server)
        chat.open()
        advanceUntilIdle()
        assertEquals(1, server.count("POST /api/coach/messages/open"))
        assertEquals("""{"language":"en"}""", server.seen.single { it.path == "/api/coach/messages/open" }.body)
        assertEquals(listOf(20L), chat.state.value.messages.map { it.id })
        assertTrue(!chat.state.value.opening)
        assertNull(chat.state.value.problem)
    }

    @Test
    fun `the typing state shows while the coach opens`() = runTest {
        val server = openServer()
        server.latency = { if (it == "/api/coach/messages/open") 1000L else 0L }
        val chat = chat(server)
        chat.open()
        testScheduler.advanceTimeBy(500)
        testScheduler.runCurrent()
        assertTrue(chat.state.value.opening)
        assertTrue(!chat.state.value.typing, "the composer is not blocked")
        advanceUntilIdle()
        assertTrue(!chat.state.value.opening)
    }

    @Test
    fun `no opening call when the intake is done`() = runTest {
        val server = openServer(intakeDone = true)
        val chat = chat(server)
        chat.open()
        advanceUntilIdle()
        assertEquals(0, server.count("POST"))
        assertTrue(chat.state.value.messages.isEmpty())
    }

    @Test
    fun `no opening call when messages exist`() = runTest {
        val server = openServer(messages = Fixtures.planMessages)
        val chat = chat(server)
        chat.open()
        advanceUntilIdle()
        assertEquals(0, server.count("POST"))
    }

    @Test
    fun `no opening call when the coach is off`() = runTest {
        val server = openServer(enabled = false)
        val chat = chat(server)
        chat.open()
        advanceUntilIdle()
        assertEquals(0, server.count("POST"))
    }

    @Test
    fun `no opening call when the model is unavailable`() = runTest {
        val server = openServer(available = false)
        val chat = chat(server)
        chat.open()
        advanceUntilIdle()
        assertEquals(0, server.count("POST"))
    }

    @Test
    fun `a failing opening sets no problem and keeps the chat usable`() = runTest {
        for (status in listOf(502, 503, 409)) {
            val server = openServer(open = { Answer(status, problem("COACH_FAILED")) })
            val chat = chat(server)
            chat.open()
            advanceUntilIdle()
            assertNull(chat.state.value.problem)
            assertTrue(chat.state.value.loaded)
            assertTrue(chat.state.value.messages.isEmpty())
            assertTrue(!chat.state.value.opening)
            chat.send("Hallo")
            advanceUntilIdle()
            assertEquals(2, chat.state.value.messages.size)
        }
    }

    @Test
    fun `an empty chat whose opening failed makes no second opening call on the next open or refresh`() = runTest {
        val server = openServer(open = { Answer(503, problem("MODEL_BUSY")) })
        val chat = chat(server)
        chat.open()
        advanceUntilIdle()
        chat.open()
        advanceUntilIdle()
        chat.refresh()
        advanceUntilIdle()
        assertEquals(1, server.count("POST /api/coach/messages/open"))
        assertNull(chat.state.value.problem)
        assertTrue(chat.state.value.loaded)
    }

    @Test
    fun `a refresh of a loaded chat reads the messages and never starts an opening`() = runTest {
        val server = openServer()
        val chat = chat(server)
        chat.open()
        advanceUntilIdle()
        assertEquals(1, server.count("POST /api/coach/messages/open"))
        val before = server.count("GET /api/coach/messages")
        chat.refresh()
        advanceUntilIdle()
        assertEquals(before + 1, server.count("GET /api/coach/messages"))
        assertEquals(1, server.count("POST /api/coach/messages/open"))
    }

    @Test
    fun `a refresh after a load error reads the chat again`() = runTest {
        var fail = true
        val server = PlanServer { _, path, _, _ -> if (path != "/api/coach/messages" || fail) Answer(500, problem("X")) else Answer(body = empty) }
        val chat = chat(server)
        chat.open()
        advanceUntilIdle()
        assertTrue(chat.state.value.loadError != null && !chat.state.value.loaded)
        fail = false
        chat.refresh()
        advanceUntilIdle()
        assertTrue(chat.state.value.loaded)
        assertNull(chat.state.value.loadError)
    }

    @Test
    fun `a message sent during the opening keeps both in order`() = runTest {
        val server = openServer()
        server.latency = { if (it == "/api/coach/messages/open") 5000L else 0L }
        val chat = chat(server)
        chat.open()
        testScheduler.advanceTimeBy(1000)
        testScheduler.runCurrent()
        assertTrue(chat.state.value.opening)
        chat.send("Ik wil afvallen")
        advanceUntilIdle()
        assertEquals(listOf(20L, -1L, 9L), chat.state.value.messages.map { it.id })
        assertEquals(1, server.count("POST /api/coach/messages/open"))
    }

    @Test
    fun `a null opening reply appends nothing and does not loop`() = runTest {
        val server = openServer(open = { Answer(body = """{"reply":null,"proposals":[]}""") })
        val chat = chat(server)
        chat.open()
        advanceUntilIdle()
        assertTrue(chat.state.value.messages.isEmpty())
        assertEquals(1, server.count("POST /api/coach/messages/open"))
        advanceUntilIdle()
        assertEquals(1, server.count("POST /api/coach/messages/open"), "no automatic second call")
        chat.open()
        advanceUntilIdle()
        // ADR 0024 §4.2 (was "one call per visit" while the chat was pushed): at most one opening call per app session.
        assertEquals(1, server.count("POST /api/coach/messages/open"), "one call per session")
        assertTrue(chat.state.value.messages.isEmpty())
    }

    // ---- ADR 0025 ruling A10: the coach asks the check-in ----

    private val checkinAsk = ChatMessage(30, ChatRole.COACH, "Hoe voel je je vandaag? Moe, ok of fit?", "2026-12-01T10:05:00Z")
    private val checkinOpen: () -> Answer = { Answer(body = ApiJson.encodeToString(OpenReply.serializer(), OpenReply(checkinAsk))) }

    @Test
    fun `the check-in is opened once with its intent in a conversation that already has messages`() = runTest {
        val server = openServer(messages = Fixtures.planMessages, intakeDone = true, open = checkinOpen)
        val chat = chat(server)
        chat.open()
        advanceUntilIdle()
        assertEquals(0, server.count("POST /api/coach/messages/open"), "opening the tab asks nothing")
        chat.openCheckin()
        advanceUntilIdle()
        assertEquals(1, server.count("POST /api/coach/messages/open"))
        assertEquals("""{"language":"en","intent":"CHECKIN"}""", server.seen.single { it.path == "/api/coach/messages/open" }.body)
        assertEquals(listOf(3L, 4L, 5L, 30L), chat.state.value.messages.map { it.id }, "the question follows the conversation")
        assertTrue(!chat.state.value.opening)
        assertNull(chat.state.value.problem)
    }

    @Test
    fun `the check-in turn is independent of the once per session intake flag`() = runTest {
        var greeted = false
        val server = openServer(open = {
            if (!greeted) { greeted = true; Answer(body = ApiJson.encodeToString(OpenReply.serializer(), OpenReply(greeting))) } else checkinOpen()
        })
        val chat = chat(server)
        chat.open()
        advanceUntilIdle()
        assertEquals(1, server.count("POST /api/coach/messages/open"), "the intake opened the empty conversation")
        assertEquals("""{"language":"en"}""", server.seen.single { it.path == "/api/coach/messages/open" }.body)
        chat.openCheckin()
        advanceUntilIdle()
        assertEquals(2, server.count("POST /api/coach/messages/open"), "the intake flag does not stop the check-in")
        assertEquals(listOf(20L, 30L), chat.state.value.messages.map { it.id }, "the intake's greeting, then the check-in's question")
    }

    @Test
    fun `the check-in turn loads the conversation first when the coach tab was never opened`() = runTest {
        val server = openServer(messages = Fixtures.planMessages, open = checkinOpen)
        val chat = chat(server)
        chat.openCheckin()
        advanceUntilIdle()
        assertTrue(chat.state.value.loaded)
        assertEquals(listOf(3L, 4L, 5L, 30L), chat.state.value.messages.map { it.id })
    }

    @Test
    fun `the typing state shows while the coach asks the check-in and a second tap is ignored`() = runTest {
        val server = openServer(messages = Fixtures.planMessages, intakeDone = true, open = checkinOpen)
        server.latency = { if (it == "/api/coach/messages/open") 1000L else 0L }
        val chat = chat(server)
        chat.open()
        advanceUntilIdle()
        chat.openCheckin()
        testScheduler.advanceTimeBy(500)
        testScheduler.runCurrent()
        assertTrue(chat.state.value.opening)
        assertTrue(!chat.state.value.typing, "the composer is not blocked")
        chat.openCheckin()
        advanceUntilIdle()
        assertTrue(!chat.state.value.opening)
        assertEquals(1, server.count("POST /api/coach/messages/open"))
    }

    @Test
    fun `a check-in asked while the intake opens is remembered and runs after it`() = runTest {
        var greeted = false
        val server = openServer(open = {
            // The first call is the intake's greeting, the second the check-in's question.
            if (!greeted) { greeted = true; Answer(body = ApiJson.encodeToString(OpenReply.serializer(), OpenReply(greeting))) } else checkinOpen()
        })
        server.latency = { if (it == "/api/coach/messages/open") 1000L else 0L }
        val chat = chat(server)
        chat.open()
        testScheduler.advanceTimeBy(500)
        testScheduler.runCurrent()
        assertTrue(chat.state.value.opening)
        chat.openCheckin()
        chat.openCheckin()
        advanceUntilIdle()
        val posts = server.seen.filter { it.path == "/api/coach/messages/open" }
        assertEquals(listOf("""{"language":"en"}""", """{"language":"en","intent":"CHECKIN"}"""), posts.map { it.body }, "the intake first, one check-in after it")
        assertEquals(listOf(20L, 30L), chat.state.value.messages.map { it.id })
        assertTrue(!chat.state.value.opening)
    }

    @Test
    fun `a check-in asked in the gap before the intake flag is not run beside the intake`() = runTest {
        var greeted = false
        val server = openServer(open = {
            if (!greeted) { greeted = true; Answer(body = ApiJson.encodeToString(OpenReply.serializer(), OpenReply(greeting))) } else checkinOpen()
        })
        server.latency = { if (it == "/api/coach/profile") 500L else 0L }
        val chat = chat(server)
        chat.open()
        testScheduler.advanceTimeBy(100)
        testScheduler.runCurrent()
        assertTrue(chat.state.value.opening, "the flag is up while the intake's checks run")
        chat.openCheckin()
        advanceUntilIdle()
        val posts = server.seen.filter { it.path == "/api/coach/messages/open" }
        assertEquals(listOf("""{"language":"en"}""", """{"language":"en","intent":"CHECKIN"}"""), posts.map { it.body })
        assertEquals(listOf(20L, 30L), chat.state.value.messages.map { it.id })
    }

    @Test
    fun `a read that was in flight does not drop a check-in question that arrived meanwhile`() = runTest {
        val server = openServer(messages = Fixtures.planMessages, intakeDone = true, open = checkinOpen)
        val chat = chat(server)
        chat.open()
        advanceUntilIdle()
        server.latency = { if (it == "/api/coach/messages") 300L else if (it == "/api/coach/messages/open") 100L else 0L }
        chat.openCheckin()
        chat.refresh()
        advanceUntilIdle()
        assertEquals(listOf(3L, 4L, 5L, 30L), chat.state.value.messages.map { it.id }, "the read finished after the question and kept it")
    }

    @Test
    fun `a check-in question beside the first read is kept once and the intake is not opened`() = runTest {
        val server = openServer(open = checkinOpen)
        server.latency = { if (it == "/api/coach/messages") 300L else if (it == "/api/coach/messages/open") 100L else 0L }
        val chat = chat(server)
        chat.open()
        chat.openCheckin()
        advanceUntilIdle()
        assertEquals(listOf(30L), chat.state.value.messages.map { it.id })
        assertEquals(1, server.count("POST /api/coach/messages/open"), "only the check-in spoke")
    }

    @Test
    fun `a check-in turn with nothing open or a failure changes nothing and stays quiet`()= runTest {
        var answer = Answer(body = """{"reply":null,"proposals":[]}""")
        val server = openServer(messages = Fixtures.planMessages, intakeDone = true, open = { answer })
        val chat = chat(server)
        chat.open()
        advanceUntilIdle()
        chat.openCheckin()
        advanceUntilIdle()
        assertEquals(listOf(3L, 4L, 5L), chat.state.value.messages.map { it.id })
        assertTrue(!chat.state.value.opening)
        answer = Answer(503, problem("COACH_UNAVAILABLE"))
        chat.openCheckin()
        advanceUntilIdle()
        assertEquals(listOf(3L, 4L, 5L), chat.state.value.messages.map { it.id })
        assertNull(chat.state.value.problem, "no error line: the person can still use the card")
        assertTrue(!chat.state.value.opening)
    }
}
