package dev.garmincoach.garmin

import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration
import java.util.concurrent.ExecutionException
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

/**
 * Sends [request] and waits at most [deadline] for the COMPLETE response (headers and body). `HttpRequest.timeout`
 * only covers the headers, so a server that dribbles the body would otherwise block the sync forever.
 * Timeouts and I/O failures become [GarminApiException.Transport], an interrupt becomes [GarminApiException.Interrupted].
 */
internal fun <T> HttpClient.sendWithin(
    request: HttpRequest,
    handler: HttpResponse.BodyHandler<T>,
    deadline: Duration,
    what: String,
): HttpResponse<T> {
    val future = sendAsync(request, handler)
    try {
        return future.get(deadline.toNanos(), TimeUnit.NANOSECONDS)
    } catch (e: TimeoutException) {
        future.cancel(true)
        throw GarminApiException.Transport("$what timed out after ${deadline.toMillis()} ms", e)
    } catch (e: ExecutionException) {
        throw GarminApiException.Transport("$what failed: ${(e.cause ?: e).javaClass.simpleName}", e.cause ?: e)
    } catch (e: InterruptedException) {
        future.cancel(true)
        Thread.currentThread().interrupt()
        throw GarminApiException.Interrupted("$what interrupted", e)
    }
}

/** Default sleeper: an interrupt re-sets the thread's flag and surfaces as [GarminApiException.Interrupted]. */
internal fun sleepInterruptibly(duration: Duration) {
    try {
        Thread.sleep(duration)
    } catch (e: InterruptedException) {
        Thread.currentThread().interrupt()
        throw GarminApiException.Interrupted("Interrupted while waiting", e)
    }
}
