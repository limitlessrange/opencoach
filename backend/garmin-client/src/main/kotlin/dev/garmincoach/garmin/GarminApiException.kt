package dev.garmincoach.garmin

import java.time.Duration

private const val MAX_BODY_LENGTH = 500

sealed class GarminApiException(message: String, cause: Throwable? = null) : RuntimeException(message, cause) {

    /** No API key could be resolved from the configured source. */
    class NoApiKey(message: String) : GarminApiException(message)

    /** The key or token was rejected: HTTP 401/403 from the token endpoint, or a 401 that persisted after one token refresh. */
    class Unauthorized(message: String) : GarminApiException(message)

    /** HTTP 403 on a data request: this resource is not accessible, but the credentials are fine. */
    class Forbidden(message: String) : GarminApiException(message)

    /** HTTP 429 or 503 persisted after all retries. */
    class RateLimited(message: String) : GarminApiException(message)

    class NotFound(message: String) : GarminApiException(message)

    /** Any other non-2xx response; [body] is truncated. */
    class HttpStatus(val status: Int, val body: String) : GarminApiException("HTTP $status") // body kept out of the message: it may echo values

    /** The calling thread was interrupted (its interrupt flag is set again). */
    class Interrupted(message: String, cause: Throwable? = null) : GarminApiException(message, cause)

    /** I/O failure or timeout. */
    class Transport(message: String, cause: Throwable?) : GarminApiException(message, cause)

    /** A 2xx response whose content is unusable. */
    class InvalidResponse(message: String, cause: Throwable? = null) : GarminApiException(message, cause)
}

/** [tokenEndpoint]: a 403 there means the API key is refused, so it is [GarminApiException.Unauthorized], not [GarminApiException.Forbidden]. */
internal fun httpFailure(status: Int, body: String, what: String, tokenEndpoint: Boolean = false): GarminApiException = when (status) {
    401 -> GarminApiException.Unauthorized("$what was rejected with HTTP 401")
    403 ->
        if (tokenEndpoint) GarminApiException.Unauthorized("$what was rejected with HTTP 403")
        else GarminApiException.Forbidden("$what returned HTTP 403")
    404 -> GarminApiException.NotFound("$what returned HTTP 404")
    429 -> GarminApiException.RateLimited("$what is rate limited (HTTP 429)")
    else -> GarminApiException.HttpStatus(status, body.take(MAX_BODY_LENGTH))
}

internal fun Duration.coerceAtMost(max: Duration): Duration = if (this > max) max else this

internal fun Duration.coerceAtLeast(min: Duration): Duration = if (this < min) min else this
