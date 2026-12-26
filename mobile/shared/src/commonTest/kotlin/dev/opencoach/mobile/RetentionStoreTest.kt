package dev.opencoach.mobile

import dev.opencoach.mobile.api.Retention
import dev.opencoach.mobile.state.RetentionNote
import dev.opencoach.mobile.state.RetentionPending
import dev.opencoach.mobile.state.RetentionStore
import dev.opencoach.mobile.text.AccountProblem
import dev.opencoach.mobile.text.RetentionGroup
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.toByteArray
import io.ktor.client.request.HttpRequestData
import io.ktor.client.request.HttpResponseData
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * ADR 0049 section 2.6 (#46): the table of "Hoe lang bewaren", cell by cell, against a server that behaves like the contract (a PUT changes only the
 * keys it carries; a shorter period without `confirmed` is a 409). Fixture: `retention.json`.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class RetentionStoreTest {
    private val json = headersOf("Content-Type", "application/json")
    private val problem = headersOf("Content-Type", "application/problem+json")
    private val fixture = Json.parseToJsonElement(Fixtures.retention).jsonObject

    /** The mock server: what it holds, the PUT bodies it got, and gates that hold an answer back. */
    private class Server(var history: Int? = 24, var chats: Int? = 3) {
        val puts = ConcurrentLog<String>()
        val gets = ConcurrentLog<String>()

        /** The groups whose preview the server let through (after its gate), so a test can wait for a held answer to be given. */
        val answered = ConcurrentLog<String>()
        var previewGate: CompletableDeferred<Unit>? = null
        val previewGates = mutableMapOf<String, CompletableDeferred<Unit>>()
        var putGate: CompletableDeferred<Unit>? = null
        var failPut = false
        var failPreview = false
        var failGet = false

        /** Holds the plain read back (not the preview). */
        var getGate: CompletableDeferred<Unit>? = null

        /** Done once a plain read stands before [getGate]. */
        val getHeld = CompletableDeferred<Unit>()
        var previewWithoutNumbers = false

        /** A one-time 409 on the next PUT; [then] runs first (another device changed the choice). */
        var force409: (() -> Unit)? = null
        var getAfterPutFails = false

        fun view() = """{"history":${history ?: "null"},"chats":${chats ?: "null"}}"""
    }

    private fun shorter(stored: Int?, next: Int?) = next != null && (stored == null || next < stored)

    private suspend fun MockRequestHandleScope.answer(s: Server, preview: JsonObject, req: HttpRequestData): HttpResponseData {
        val path = req.url.encodedPath
        return when {
            req.method == HttpMethod.Get && path.endsWith("/retention/preview") -> {
                s.gets += req.url.toString()
                val group = if (req.url.parameters["history"] != null) "history" else "chats"
                s.previewGates[group]?.await()
                s.previewGate?.await()
                s.answered += group
                if (s.failPreview) return respond("{}", HttpStatusCode.InternalServerError, problem)
                if (s.previewWithoutNumbers) return respond("""{"history":null,"chats":null}""", HttpStatusCode.OK, json)
                respond("""{"$group":${preview.getValue(group)}}""", HttpStatusCode.OK, json)
            }
            req.method == HttpMethod.Get -> {
                s.gets += req.url.toString()
                s.getGate?.let { s.getHeld.complete(Unit); it.await() }
                if (s.failGet || (s.getAfterPutFails && s.puts.isNotEmpty())) respond("{}", HttpStatusCode.InternalServerError, problem) else respond(s.view(), HttpStatusCode.OK, json)
            }
            else -> {
                s.putGate?.await()
                val body = Json.parseToJsonElement(req.body.toByteArray().decodeToString()).jsonObject
                s.puts += body.toString()
                s.force409?.let { f -> s.force409 = null; f(); return respond("""{"status":409,"code":"RETENTION_CONFIRM_REQUIRED"}""", HttpStatusCode.Conflict, problem) }
                if (s.failPut) return respond("{}", HttpStatusCode.InternalServerError, problem)
                val confirmed = body.getValue("confirmed").jsonPrimitive.boolean
                fun num(k: String): Int? = (body[k] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.int
                val needs = (body.containsKey("history") && shorter(s.history, num("history"))) || (body.containsKey("chats") && shorter(s.chats, num("chats")))
                if (needs && !confirmed) return respond("""{"status":409,"code":"RETENTION_CONFIRM_REQUIRED"}""", HttpStatusCode.Conflict, problem)
                if (body.containsKey("history")) s.history = num("history")
                if (body.containsKey("chats")) s.chats = num("chats")
                respond(s.view(), HttpStatusCode.OK, json)
            }
        }
    }

    private class Rig(val store: RetentionStore, val server: Server, val scope: CoroutineScope)

    private fun run(server: Server = Server(), block: suspend Rig.() -> Unit) = runTest {
        val scope = CoroutineScope(UnconfinedTestDispatcher(testScheduler))
        val preview = fixture.getValue("preview").jsonObject
        val h = OwnDataHarness(scope) { answer(server, preview, it) }
        val store = RetentionStore(scope, h.api)
        Rig(store, server, scope).block()
    }

    private suspend fun RetentionStore.loaded() = stored.first { it != null }
    private suspend fun RetentionStore.idle() = saving.first { !it }
    private suspend fun RetentionStore.card() = pending.first { it is RetentionPending.Card } as RetentionPending.Card
    private suspend fun RetentionStore.noted() = note.filterNotNull().first()

    private val H = RetentionGroup.HISTORY
    private val C = RetentionGroup.CHATS

    private suspend fun Rig.opened(): Rig { store.read(); store.loaded(); return this }

    // ---- Longer, or "Alles bewaren" ----

    @Test
    fun `longer saves at once with no question and says savedLonger for that group`() = run {
        opened()
        store.choose(H, 60)
        store.idle()
        assertEquals(listOf("""{"history":60,"confirmed":false}"""), server.puts.toList())
        assertEquals(Retention(60, 3), store.stored.value)
        assertEquals(RetentionNote(H, RetentionNote.Saved.LONGER, null), store.note.value)
        assertEquals(RetentionPending.None, store.pending.value)
        assertTrue(server.gets.none { "preview" in it }, "no preview for a longer period")
    }

    @Test
    fun `Alles bewaren sends an explicit null for its own group only`() = run {
        opened()
        store.choose(C, null)
        store.idle()
        assertEquals(listOf("""{"chats":null,"confirmed":false}"""), server.puts.toList())
        assertEquals(Retention(24, null), store.stored.value)
    }

    @Test
    fun `tapping the choice that is already marked does nothing`() = run {
        opened()
        store.choose(H, 24)
        assertTrue(server.puts.isEmpty())
        assertEquals(RetentionPending.None, store.pending.value)
        assertNull(store.note.value)
    }

    @Test
    fun `a longer tap while a preview runs drops the preview and saves`() = run {
        opened()
        server.previewGates["history"] = CompletableDeferred()
        store.choose(H, 12)
        assertEquals(RetentionPending.Preview(H, 12), store.pending.value)
        store.choose(C, null)
        store.idle()
        assertEquals(RetentionPending.None, store.pending.value)
        server.previewGates.getValue("history").complete(Unit)
        withContext(Dispatchers.Default) { while (server.answered.size < 1) delay(5); delay(100) }
        assertEquals(RetentionPending.None, store.pending.value, "the dropped preview does not open a card")
        assertEquals(1, server.puts.size)
    }

    @Test
    fun `a longer tap while the card is open closes it and saves`() = run {
        opened()
        store.choose(H, 12)
        store.card()
        store.choose(C, 12)
        store.idle()
        assertEquals(RetentionPending.None, store.pending.value)
        assertEquals(listOf("""{"chats":12,"confirmed":false}"""), server.puts.toList())
        assertEquals(Retention(24, 12), store.stored.value)
    }

    @Test
    fun `taps do nothing while a save runs`() = run {
        opened()
        server.putGate = CompletableDeferred()
        store.choose(H, 60)
        assertTrue(store.saving.value)
        store.choose(C, null)
        store.choose(H, 12)
        server.putGate?.complete(Unit)
        store.idle()
        assertEquals(1, server.puts.size, "one PUT only")
        assertEquals(RetentionPending.None, store.pending.value)
    }

    @Test
    fun `a failed longer save leaves the stored choice marked and says account failed under its group`() = run {
        opened()
        server.failPut = true
        store.choose(H, 60)
        val n = store.noted()
        assertEquals(Retention(24, 3), store.stored.value)
        assertEquals(H, n.group)
        assertEquals(AccountProblem.FAILED, n.error?.problem)
        assertNull(n.saved)
    }

    // ---- Shorter ----

    @Test
    fun `shorter reads the preview while the old choice stays marked and nothing is saved`() = run {
        opened()
        server.previewGate = CompletableDeferred()
        store.choose(H, 12)
        assertEquals(RetentionPending.Preview(H, 12), store.pending.value)
        assertEquals(Retention(24, 3), store.stored.value, "the mark has not moved")
        server.previewGate?.complete(Unit)
        val card = store.card()
        assertEquals(H, card.group)
        assertEquals(12, card.value)
        assertEquals(412, card.preview.history?.days)
        assertEquals(130, card.preview.history?.workouts)
        assertTrue(server.puts.isEmpty(), "a preview saves nothing")
        assertTrue(server.gets.any { it.endsWith("/api/account/retention/preview?history=12") }, "only the tapped group is asked: ${server.gets.toList()}")
    }

    @Test
    fun `the last tap wins and the first preview answer is dropped`() = run(Server(24, 12)) {
        opened()
        val first = CompletableDeferred<Unit>()
        server.previewGates["history"] = first
        store.choose(H, 12)
        store.choose(C, 3)
        assertEquals(RetentionPending.Preview(C, 3), store.pending.value)
        first.complete(Unit)
        val card = store.card()
        assertEquals(C, card.group)
        assertEquals(210, card.preview.chats?.messages)
        assertNull(card.preview.history)
    }

    @Test
    fun `a shorter tap while the card is open makes way for a new card`() = run(Server(24, 12)) {
        opened()
        store.choose(H, 12)
        store.card()
        store.choose(C, 3)
        val card = store.card()
        assertEquals(C, card.group)
    }

    @Test
    fun `a failed preview keeps the old choice and says account failed and opens no card`() = run {
        opened()
        server.failPreview = true
        store.choose(H, 12)
        val n = store.noted()
        assertEquals(RetentionPending.None, store.pending.value)
        assertEquals(AccountProblem.FAILED, n.error?.problem)
        assertEquals(Retention(24, 3), store.stored.value)
    }

    @Test
    fun `an answer without numbers for the group is no preview and opens no card`() = run {
        opened()
        server.previewWithoutNumbers = true
        store.choose(H, 12)
        store.noted()
        assertEquals(RetentionPending.None, store.pending.value)
    }

    // ---- Annuleren, leaving ----

    @Test
    fun `Annuleren while a preview runs drops it`() = run {
        opened()
        server.previewGates["history"] = CompletableDeferred()
        store.choose(H, 12)
        store.cancel()
        assertEquals(RetentionPending.None, store.pending.value)
        server.previewGates.getValue("history").complete(Unit)
        assertEquals(RetentionPending.None, store.pending.value)
    }

    @Test
    fun `Annuleren on the card closes it and saves nothing`() = run {
        opened()
        store.choose(H, 12)
        store.card()
        store.cancel()
        assertEquals(RetentionPending.None, store.pending.value)
        assertTrue(server.puts.isEmpty())
        assertEquals(Retention(24, 3), store.stored.value)
    }

    @Test
    fun `Annuleren while the confirmed save runs does not stop it`() = run {
        opened()
        store.choose(H, 12)
        store.card()
        server.putGate = CompletableDeferred()
        store.confirm()
        store.cancel()
        assertIs<RetentionPending.Card>(store.pending.value, "the card stays while its save runs")
        server.putGate?.complete(Unit)
        store.idle()
        assertEquals(Retention(12, 3), store.stored.value)
    }

    @Test
    fun `leaving the page drops a preview and a card and saves nothing`() = run(Server(24, 12)) {
        opened()
        server.previewGates["history"] = CompletableDeferred()
        store.choose(H, 12)
        store.leave()
        server.previewGates.getValue("history").complete(Unit)
        withContext(Dispatchers.Default) { while (server.answered.size < 1) delay(5); delay(100) }
        assertEquals(RetentionPending.None, store.pending.value, "a late preview answer opens no card after the page was left")
        server.previewGates.clear()
        store.choose(C, 3)
        store.card()
        store.leave()
        assertEquals(RetentionPending.None, store.pending.value)
        assertTrue(server.puts.isEmpty())
    }

    @Test
    fun `leaving the page while a save runs lets it finish`() = run {
        opened()
        server.putGate = CompletableDeferred()
        store.choose(H, 60)
        store.leave()
        server.putGate?.complete(Unit)
        store.idle()
        assertEquals(Retention(60, 3), store.stored.value)
    }

    // ---- Confirm ----

    @Test
    fun `the verb sends confirmed true with the card's own group and value alone`() = run {
        opened()
        store.choose(H, 12)
        store.card()
        store.confirm()
        store.idle()
        assertEquals(listOf("""{"history":12,"confirmed":true}"""), server.puts.toList())
        assertEquals(Retention(12, 3), store.stored.value)
        assertEquals(RetentionNote(H, RetentionNote.Saved.AFTER_CONFIRM, null), store.note.value)
    }

    @Test
    fun `the other group changed on another device is never sent and never confirmed`() = run {
        opened()
        store.choose(H, 12)
        store.card()
        server.chats = null // another device chose "Alles bewaren" for the chats after the card opened
        store.confirm()
        store.idle()
        assertEquals(listOf("""{"history":12,"confirmed":true}"""), server.puts.toList())
        assertEquals(null, server.chats, "the chats are as the other device left them")
        assertEquals(Retention(12, null), store.stored.value)
    }

    @Test
    fun `a history choice never carries the chats key`() = run {
        opened()
        store.choose(H, 12)
        store.card()
        store.confirm()
        store.idle()
        store.choose(H, 60)
        store.idle()
        assertFalse(server.puts.any { "chats" in it }, "a history choice never carries the chats key: ${server.puts.toList()}")
    }

    @Test
    fun `the card's own group changed meanwhile sends no confirmation and judges the tap anew`() = run {
        opened()
        store.choose(H, 12)
        store.card()
        server.history = 60 // another device chose 5 years
        store.confirm()
        val again = store.pending.first { it is RetentionPending.Card && it.base.history == 60 } as RetentionPending.Card
        assertEquals(Retention(60, 3), store.stored.value, "the mark is corrected")
        assertEquals(12, again.value)
        assertTrue(server.puts.isEmpty(), "nothing was confirmed on the old numbers: ${server.puts.toList()}")
    }

    @Test
    fun `a failed confirmed save leaves the card with its line and the old choice`() = run {
        opened()
        store.choose(H, 12)
        store.card()
        server.failPut = true
        store.confirm()
        store.idle()
        val card = store.pending.value
        assertIs<RetentionPending.Card>(card)
        assertEquals(AccountProblem.FAILED, card.error?.problem)
        assertEquals(Retention(24, 3), store.stored.value)
    }

    @Test
    fun `a failed read before the verb leaves the card with its line and sends nothing`() = run {
        opened()
        store.choose(H, 12)
        store.card()
        server.failGet = true
        store.confirm()
        store.idle()
        val card = store.pending.value
        assertIs<RetentionPending.Card>(card)
        assertEquals(AccountProblem.FAILED, card.error?.problem)
        assertTrue(server.puts.isEmpty())
    }

    @Test
    fun `a 409 after the verb reads again corrects the marks and shows the card anew`() = run {
        opened()
        store.choose(H, 12)
        store.card()
        server.force409 = { server.history = 60 }
        store.confirm()
        val anew = store.pending.first { it is RetentionPending.Card && it.base.history == 60 } as RetentionPending.Card
        assertEquals(12, anew.value)
        assertNull(anew.error)
        assertEquals(Retention(60, 3), store.stored.value)
        assertEquals(1, server.puts.size, "the second confirmation is the person's, not ours")
    }

    @Test
    fun `leaving while the 409 is being read again opens no card in the next visit`() = run {
        opened()
        store.choose(H, 12)
        store.card()
        val gate = CompletableDeferred<Unit>()
        server.force409 = { server.history = 60; server.getGate = gate }
        store.confirm()
        server.getHeld.await()
        store.leave()
        gate.complete(Unit)
        store.stored.first { it == Retention(60, 3) } // the mark is put right all the same
        withContext(Dispatchers.Default) { delay(200) }
        assertEquals(RetentionPending.None, store.pending.value)
        assertEquals(1, server.gets.count { "preview" in it }, "only the preview the person asked for")
    }

    @Test
    fun `leaving while the verb reads first opens no card in the next visit`() = run {
        opened()
        store.choose(H, 12)
        store.card()
        val gate = CompletableDeferred<Unit>()
        server.history = 60 // another device
        server.getGate = gate
        store.confirm()
        store.leave()
        gate.complete(Unit)
        store.stored.first { it == Retention(60, 3) }
        withContext(Dispatchers.Default) { delay(200) }
        assertEquals(RetentionPending.None, store.pending.value)
        assertTrue(server.puts.isEmpty())
    }

    @Test
    fun `a 409 for Alles bewaren reads again and judges the tap anew with a visible result`() = run {
        opened()
        server.force409 = { server.chats = null; server.history = 12 }
        store.choose(H, null)
        store.idle()
        store.stored.first { it?.history == null }
        assertEquals(Retention(null, null), store.stored.value, "the tap was saved after the correction")
        assertEquals(2, server.puts.size)
        assertEquals("""{"history":null,"confirmed":false}""", server.puts[1])
        assertEquals(RetentionNote.Saved.LONGER, store.noted().saved, "and the group says so")
    }

    @Test
    fun `the rows stay off until the choice was read again after a 409`() = run {
        opened()
        val gate = CompletableDeferred<Unit>()
        server.force409 = { server.history = 60; server.getGate = gate }
        store.choose(H, null)
        server.getHeld.await()
        assertTrue(store.saving.value, "off: a tap now would be dropped without a word")
        gate.complete(Unit)
        store.stored.first { it == Retention(null, 3) }
        store.idle()
        store.choose(C, null)
        store.stored.first { it == Retention(null, null) }
        assertEquals(3, server.puts.size, "and on again after it")
    }

    @Test
    fun `a 409 where the server already holds the tapped choice corrects the mark`() = run {
        opened()
        server.force409 = { server.history = null }
        store.choose(H, null)
        store.stored.first { it?.history == null }
        assertEquals(1, server.puts.size)
        assertEquals(Retention(null, 3), store.stored.value)
    }

    @Test
    fun `a 409 whose re-read fails says so instead of doing nothing`() = run {
        opened()
        server.getAfterPutFails = true
        server.force409 = { server.history = 60 }
        store.choose(H, null)
        val n = store.noted()
        assertEquals(AccountProblem.FAILED, n.error?.problem)
    }

    // ---- Reading ----

    @Test
    fun `a re-read when the app comes to the front moves the mark and leaves an open card`() = run {
        opened()
        store.choose(H, 12)
        val card = store.card()
        server.chats = 12
        store.onForeground()
        store.stored.first { it?.chats == 12 }
        assertEquals(card, store.pending.value, "the card stays as it was")
    }

    @Test
    fun `no re-read happens before the page or the row was ever read`() = run {
        store.onForeground()
        assertTrue(server.gets.isEmpty())
    }

    @Test
    fun `coming to the front during a save reads nothing so an old answer can never undo it`() = run {
        opened()
        val reads = server.gets.size
        server.putGate = CompletableDeferred()
        store.choose(H, 60)
        store.onForeground()
        withContext(Dispatchers.Default) { delay(200) }
        assertEquals(reads, server.gets.size, "its answer could hold the old choice and arrive after the save")
        server.putGate?.complete(Unit)
        store.idle()
        assertEquals(Retention(60, 3), store.stored.value)
    }

    @Test
    fun `a failed first read says why and Opnieuw reads again`() = run(Server(history = null, chats = null)) {
        server.failGet = true
        store.read()
        store.readError.first { it != null }
        assertNull(store.stored.value)
        server.failGet = false
        store.retry()
        store.loaded()
        assertEquals(Retention(null, null), store.stored.value)
        assertNull(store.readError.value)
    }
}
