package dev.garmincoach.stub

import java.io.IOException
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse

/**
 * The test harness's HTTP: one [HttpClient], and ONE retry when the connection died before a single response byte arrived
 * ("HTTP/1.1 header parser received no bytes").
 *
 * Why (flake `StubContractTest`, CI run 46629433460, 2026-12-01): the JDK client reuses keep-alive connections. When a pooled
 * connection is stale or races with the pool cleanup, the request fails inside `HttpClientImpl.send` before the stub has
 * answered. For idempotent requests the JDK retries by itself; for POST it does not (`jdk.httpclient.enableAllMethodRetry` is
 * off), and the harness's first call of every `get` is the token POST. The stub's POST is safe to repeat (it only issues
 * a token), so the harness repeats it once. A second failure is a real failure and is thrown.
 */
internal class RetryingHttp(private val http: HttpClient) {
    fun send(request: HttpRequest): HttpResponse<ByteArray> =
        try {
            http.send(request, HttpResponse.BodyHandlers.ofByteArray())
        } catch (e: IOException) {
            if (!diedBeforeAnyByte(e)) throw e
            http.send(request, HttpResponse.BodyHandlers.ofByteArray())
        }

    private fun diedBeforeAnyByte(e: Throwable): Boolean =
        generateSequence(e) { it.cause }.take(MAX_CAUSE_DEPTH).any { it.message?.contains(NO_BYTES) == true }

    private companion object {
        const val NO_BYTES = "header parser received no bytes"
        const val MAX_CAUSE_DEPTH = 8
    }
}
