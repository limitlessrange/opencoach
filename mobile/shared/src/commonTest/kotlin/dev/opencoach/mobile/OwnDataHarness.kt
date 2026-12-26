package dev.opencoach.mobile

import dev.opencoach.mobile.api.OpenCoachApi
import dev.opencoach.mobile.auth.InMemoryTokenStore
import dev.opencoach.mobile.export.ExportFile
import dev.opencoach.mobile.settings.AppSettings
import dev.opencoach.mobile.settings.InMemoryStore
import dev.opencoach.mobile.state.AuthState
import dev.opencoach.mobile.state.AuthStore
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.engine.mock.toByteArray
import io.ktor.client.request.HttpRequestData
import io.ktor.client.request.HttpResponseData
import kotlinx.coroutines.CoroutineScope

/** A file in memory with the calls it received (the tests of the export need no disk). */
class MemoryExportFile(override val path: String = "/tmp/opencoach-test.zip") : ExportFile {
    val bytes = mutableListOf<Byte>()
    val writes = mutableListOf<Int>()
    var closed = false
    var deleted = false
    var deleteCalls = 0

    override fun write(bytes: ByteArray, count: Int) {
        for (i in 0 until count) this.bytes += bytes[i]
        writes += count
    }

    override fun close() { closed = true }

    override fun delete() { deleted = true; deleteCalls++ }
}

/** The server a person talks to in the own-data tests: [answer] is the mock server, [token] what the app holds. */
class OwnDataHarness(scope: CoroutineScope, token: String? = "tok", answer: suspend MockRequestHandleScope.(HttpRequestData) -> HttpResponseData) {
    val url = "https://garmin.example.com"
    val requests = ConcurrentLog<HttpRequestData>()
    val bodies = ConcurrentLog<String>()
    val tokens = InMemoryTokenStore().also { it.useServer(url); if (token != null) it.set(token) }
    val settings = AppSettings(InMemoryStore(mutableMapOf(AppSettings.SERVER_URL to url)), tokens)
    private var store: AuthStore? = null
    val auth: AuthStore get() = store ?: error("the harness is not built yet")
    private val client = HttpClient(MockEngine { req ->
        requests += req
        bodies += req.body.toByteArray().decodeToString()
        answer(req)
    })
    val api = OpenCoachApi(url, client, tokens, onUnauthenticated = { store?.onUnauthenticated() })

    init {
        store = AuthStore(scope, settings, tokens, { api }, label = { "iPhone" }, initial = AuthState.Ready, sessionTimeoutMs = null)
    }
}
