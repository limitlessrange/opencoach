package dev.opencoach.app.account

import java.time.Clock
import java.time.Instant

/** What [OwnRoutes.put] did: [Saved] (the state now), or [ConfirmRequired] when turning routes off was asked without the person's yes. */
sealed interface RoutesPut {
    data class Saved(val on: Boolean) : RoutesPut
    data object ConfirmRequired : RoutesPut
}

/** V65 `route_settings` and what turning routes on or off does to the stored routes. Every statement names the person; the callers run in their `UserScope`. */
interface OwnRoutesStore {
    /** No row is off. */
    fun read(userId: Long): Boolean

    /**
     * Sets the choice in one transaction under the row's lock. Turning OFF while on needs [confirmed] (else [RoutesPut.ConfirmRequired], nothing changes);
     * it removes every stored point and sets `DONE`, `PENDING` and `FAILED` to `OFF`, for good. Turning ON sets `OFF` to `PENDING` where the FIT file is still
     * stored (the route backfill decodes it, cut); other activities count from the next workout. Asking for the state a person is in changes nothing.
     */
    fun put(userId: Long, on: Boolean, confirmed: Boolean, now: Instant): RoutesPut

    /** The start of a person that begins with routes on (the demo, the stub): a row with `true` unless there is a row; a choice already made is kept. */
    fun startOn(userId: Long, now: Instant)
}

/** ADR 0046 section 2.3: whether the server keeps the CURRENT person's routes. */
class OwnRoutes(private val store: OwnRoutesStore, private val clock: Clock) {
    fun isOn(userId: Long): Boolean = store.read(userId)

    fun put(userId: Long, on: Boolean, confirmed: Boolean): RoutesPut = store.put(userId, on, confirmed, clock.instant())

    fun startOn(userId: Long) = store.startOn(userId, clock.instant())
}
