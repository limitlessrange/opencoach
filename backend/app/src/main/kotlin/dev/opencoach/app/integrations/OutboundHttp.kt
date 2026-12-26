package dev.opencoach.app.integrations

import dev.opencoach.app.outbound.OutsideCalls
import java.io.IOException
import java.net.InetAddress
import java.net.URI
import java.net.UnknownHostException
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ExecutionException
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

/** A reply with its body already read (at most the size limit). */
class HttpReply(val status: Int, val body: ByteArray, internal val location: String? = null)

/**
 * Why an outbound call produced no reply. The message is fixed text: a URL, a host or a token never appears in an
 * exception, a log line or a ProblemDetail (ADR 0021 section 6.1).
 */
class OutboundException(val kind: Kind) : RuntimeException(kind.name) {
    enum class Kind {
        /** Network, DNS, timeout, a redirect that went too far. */
        UNREACHABLE,

        /** The body is larger than the limit. */
        TOO_LARGE,

        /** The thread was interrupted (shutdown): not a failure of the remote side, so nothing may be recorded about it. */
        INTERRUPTED,

        /** Refused before connecting: a link-local/metadata address or a redirect to another host. */
        REFUSED,
    }
}

/**
 * The one way integrations call out (ADR 0021 section 6.1, R22): JDK [HttpClient], ONE overall deadline per call
 * ([timeout], default 15 s) that covers the name lookup (ADR 0048 R5), the headers, the body and every redirect hop (the future is cancelled when it
 * runs out), a body limit ([maxBodyBytes], default 5 MB), no redirect to another host, and no
 * connection to a host that resolves to a link-local range (169.254.0.0/16, fe80::/10, the metadata addresses).
 * Redirects are followed only for GET, at most [MAX_REDIRECTS] times. The address check happens before the connect, so
 * DNS rebinding between the check and the connect is accepted as defence in depth (invite-only users, section 6.1).
 * Refuses inside a database transaction ([OutsideCalls]).
 */
class OutboundHttp(
    private val timeout: Duration = Duration.ofSeconds(15),
    private val maxBodyBytes: Long = 5L * 1024 * 1024,
    private val resolve: (String) -> List<InetAddress> = { host -> InetAddress.getAllByName(host).toList() },
) {
    private val client: HttpClient = HttpClient.newBuilder()
        .connectTimeout(timeout)
        .followRedirects(HttpClient.Redirect.NEVER)
        .build()

    /** GET [uri], following redirects to the SAME host only. [schemeAllowed] judges the scheme of every hop. */
    fun get(uri: URI, headers: Map<String, String> = emptyMap(), schemeAllowed: (String?) -> Boolean): HttpReply {
        var current = uri
        val deadline = System.nanoTime() + timeout.toNanos()
        repeat(MAX_REDIRECTS + 1) {
            val reply = exchange("GET", current, headers, null, deadline)
            if (reply.status !in REDIRECT_STATUSES) return reply
            val location = reply.location ?: throw OutboundException(OutboundException.Kind.UNREACHABLE)
            val target = try {
                current.resolve(location)
            } catch (_: IllegalArgumentException) {
                throw OutboundException(OutboundException.Kind.UNREACHABLE)
            }
            if (!target.host.equals(current.host, ignoreCase = true) || !schemeAllowed(target.scheme)) {
                throw OutboundException(OutboundException.Kind.REFUSED)
            }
            current = target
        }
        throw OutboundException(OutboundException.Kind.UNREACHABLE)
    }

    /** Any method, no redirects (a 3xx is returned as it is). */
    fun send(method: String, uri: URI, headers: Map<String, String> = emptyMap(), body: String? = null, limit: Duration? = null): HttpReply =
        exchange(method, uri, headers, body?.let { HttpRequest.BodyPublishers.ofString(it) }, System.nanoTime() + (if (limit != null && limit < timeout) limit else timeout).toNanos())

    /** Like [send] with a binary body (a Web Push message, ADR 0031 section 4). */
    fun sendBytes(method: String, uri: URI, headers: Map<String, String>, body: ByteArray, limit: Duration? = null): HttpReply =
        exchange(method, uri, headers, HttpRequest.BodyPublishers.ofByteArray(body), System.nanoTime() + (if (limit != null && limit < timeout) limit else timeout).toNanos())

    /**
     * True when [host] is, or resolves to, a link-local address. An unresolvable name is not "refused": it is unreachable later. The lookup ends
     * at a deadline of [timeout] (ADR 0048 R5): a name that does not answer in time is not refused either, like an unknown one. An interrupt
     * during the lookup also answers false, and the interrupt flag stays set for the call that follows (it answers INTERRUPTED).
     */
    fun isRefusedHost(host: String): Boolean = addressesOf(host)?.any { it.isLinkLocalAddress } == true

    /**
     * Every address [host] resolves to, with the lookup of [isRefusedHost] (one lookup, the deadline of [timeout], ADR 0048 R5); null when
     * the name does not resolve, answers nothing, runs out of time or the caller was interrupted (the flag stays set). An IP literal is parsed.
     */
    fun addressesOf(host: String): List<InetAddress>? = try {
        lookup(host, System.nanoTime() + timeout.toNanos()).takeIf { it.isNotEmpty() }
    } catch (_: UnknownHostException) {
        null
    } catch (_: OutboundException) {
        null
    }

    /**
     * ADR 0048 R5 (amends ADR 0021 R25.8): the name lookup counts in the deadline. The JDK's lookup cannot be interrupted or given a time, so it
     * runs on a thread of its own (a daemon, never pooled) and is left behind when the deadline passes: UNREACHABLE. An interrupt of the caller is
     * INTERRUPTED, with the flag set again.
     */
    private fun lookup(host: String, deadline: Long): List<InetAddress> {
        val remaining = deadline - System.nanoTime()
        if (remaining <= 0) throw OutboundException(OutboundException.Kind.UNREACHABLE)
        val outcome = CompletableFuture<List<InetAddress>>()
        Thread({
            try {
                outcome.complete(resolve(host))
            } catch (e: Throwable) {
                outcome.completeExceptionally(e)
            }
        }, "garmincoach-outbound-dns").apply { isDaemon = true }.start()
        try {
            return outcome.get(remaining, TimeUnit.NANOSECONDS)
        } catch (_: TimeoutException) {
            throw OutboundException(OutboundException.Kind.UNREACHABLE)
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
            throw OutboundException(OutboundException.Kind.INTERRUPTED)
        } catch (e: ExecutionException) {
            throw e.cause ?: OutboundException(OutboundException.Kind.UNREACHABLE)
        }
    }

    private fun exchange(method: String, uri: URI, headers: Map<String, String>, body: HttpRequest.BodyPublisher?, deadline: Long): HttpReply {
        OutsideCalls.refuseInsideTransaction("an integration")
        if (Thread.currentThread().isInterrupted) throw OutboundException(OutboundException.Kind.INTERRUPTED)
        val host = uri.host ?: throw OutboundException(OutboundException.Kind.UNREACHABLE)
        val addresses = try {
            lookup(host, deadline)
        } catch (_: UnknownHostException) {
            throw OutboundException(OutboundException.Kind.UNREACHABLE)
        }
        if (addresses.any { it.isLinkLocalAddress }) throw OutboundException(OutboundException.Kind.REFUSED)

        val remaining = Duration.ofNanos(deadline - System.nanoTime())
        if (remaining.isNegative || remaining.isZero) throw OutboundException(OutboundException.Kind.UNREACHABLE)
        val request = try {
            HttpRequest.newBuilder(uri).timeout(remaining).also { builder ->
                headers.forEach { (name, value) -> builder.header(name, value) }
                builder.method(method, body ?: HttpRequest.BodyPublishers.noBody())
            }.build()
        } catch (_: IllegalArgumentException) {
            throw OutboundException(OutboundException.Kind.UNREACHABLE)
        }
        val future = client.sendAsync(request, HttpResponse.BodyHandlers.ofInputStream())
        val response = try {
            future.get(remaining.toNanos(), TimeUnit.NANOSECONDS)
        } catch (_: TimeoutException) {
            future.cancel(true)
            throw OutboundException(OutboundException.Kind.UNREACHABLE)
        } catch (_: ExecutionException) {
            throw OutboundException(OutboundException.Kind.UNREACHABLE)
        } catch (_: InterruptedException) {
            future.cancel(true)
            Thread.currentThread().interrupt()
            throw OutboundException(OutboundException.Kind.INTERRUPTED)
        }
        val declared = response.headers().firstValueAsLong("Content-Length")
        val stream = response.body()
        if (declared.isPresent && declared.asLong > maxBodyBytes) {
            stream.close()
            throw OutboundException(OutboundException.Kind.TOO_LARGE)
        }
        // The deadline also covers a body that stalls: closing the stream from the timer ends the blocked read.
        val left = (deadline - System.nanoTime()).coerceAtLeast(0)
        val closer = timer.schedule({ runCatching { stream.close() } }, left, TimeUnit.NANOSECONDS)
        val bytes = try {
            stream.use { it.readNBytes((maxBodyBytes + 1).toInt()) }
        } catch (_: java.io.InterruptedIOException) {
            Thread.currentThread().interrupt()
            throw OutboundException(OutboundException.Kind.INTERRUPTED)
        } catch (_: IOException) {
            // The JDK reports an interrupt of a blocked body read as a plain IOException with the flag set.
            throw OutboundException(if (Thread.currentThread().isInterrupted) OutboundException.Kind.INTERRUPTED else OutboundException.Kind.UNREACHABLE)
        } finally {
            closer.cancel(false)
        }
        if (bytes.size > maxBodyBytes) throw OutboundException(OutboundException.Kind.TOO_LARGE)
        return HttpReply(response.statusCode(), bytes, response.headers().firstValue("Location").orElse(null))
    }

    private companion object {
        const val MAX_REDIRECTS = 3
        val REDIRECT_STATUSES = setOf(301, 302, 303, 307, 308)
        val timer = Executors.newSingleThreadScheduledExecutor { runnable -> Thread(runnable, "garmincoach-outbound-timer").apply { isDaemon = true } }
    }
}
