package dev.opencoach.mobile.text

import dev.opencoach.mobile.api.ApiException

/** What a tap on the switch "Routes bewaren" does (ADR 0046 section 2.3): turning on sends at once, turning off asks first. */
enum class RoutesTap { SAVE_NOW, ASK_FIRST }

/** What a failed read means for the row. */
enum class RoutesRead { ABSENT, LINE }

/** The pure decisions of the routes switch and of the caption under the map. */
object RoutesText {
    /** The switch is tapped towards [next]. */
    fun tap(next: Boolean): RoutesTap = if (next) RoutesTap.SAVE_NOW else RoutesTap.ASK_FIRST

    /** A route is drawn from two points on (a single point draws nothing); `route.cut` stands under the map only then. */
    fun routeDrawn(pointCount: Int?): Boolean = pointCount != null && pointCount >= 2

    /** A failed read: an older server (404 without a code) has no such row and says nothing; any other failure is one line with "Opnieuw" and no switch. */
    fun readFailed(e: ApiException): RoutesRead = if (AccountText.of(e).problem == AccountProblem.OLD_SERVER) RoutesRead.ABSENT else RoutesRead.LINE

    /**
     * A write without a definite answer (no network, a timeout, 502/503/504, a body that did not read): the server may or may not have done it
     * (the routes may already be deleted), so the switch is set from a new read. A refusal with a code (demo, 409, 4xx) is definite: the old value stands.
     */
    fun writeUncertain(e: ApiException): Boolean =
        e.kind == ApiException.Kind.NETWORK || e.kind == ApiException.Kind.INVALID_RESPONSE || e.status in setOf(502, 503, 504)
}
