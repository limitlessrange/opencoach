package dev.opencoach.mobile

import dev.opencoach.mobile.api.ApiException
import dev.opencoach.mobile.text.RoutesRead
import dev.opencoach.mobile.text.RoutesTap
import dev.opencoach.mobile.text.RoutesText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** ADR 0046 section 2.3 (#41): the pure decisions of the routes switch and of the caption under the map. */
class RoutesTextTest {
    private fun http(status: Int, code: String? = null) = ApiException(ApiException.Kind.HTTP, status, code)

    @Test
    fun `turning on saves at once and turning off asks first`() {
        assertEquals(RoutesTap.SAVE_NOW, RoutesText.tap(true))
        assertEquals(RoutesTap.ASK_FIRST, RoutesText.tap(false))
    }

    @Test
    fun `a route is drawn from two points on`() {
        assertFalse(RoutesText.routeDrawn(null))
        assertFalse(RoutesText.routeDrawn(0))
        assertFalse(RoutesText.routeDrawn(1))
        assertTrue(RoutesText.routeDrawn(2))
        assertTrue(RoutesText.routeDrawn(120))
    }

    @Test
    fun `a 404 without a code is an older server and gives no row`() {
        assertEquals(RoutesRead.ABSENT, RoutesText.readFailed(http(404)))
    }

    @Test
    fun `every other failed read gives a line`() {
        assertEquals(RoutesRead.LINE, RoutesText.readFailed(http(404, "NOT_FOUND")))
        assertEquals(RoutesRead.LINE, RoutesText.readFailed(http(500)))
        assertEquals(RoutesRead.LINE, RoutesText.readFailed(http(502)))
        assertEquals(RoutesRead.LINE, RoutesText.readFailed(ApiException(ApiException.Kind.NETWORK)))
        assertEquals(RoutesRead.LINE, RoutesText.readFailed(ApiException(ApiException.Kind.INVALID_RESPONSE, 200)))
    }

    @Test
    fun `a write without a definite answer is uncertain`() {
        assertTrue(RoutesText.writeUncertain(ApiException(ApiException.Kind.NETWORK)))
        assertTrue(RoutesText.writeUncertain(ApiException(ApiException.Kind.INVALID_RESPONSE, 200)))
        assertTrue(RoutesText.writeUncertain(http(502)))
        assertTrue(RoutesText.writeUncertain(http(503)))
        assertTrue(RoutesText.writeUncertain(http(504)))
    }

    @Test
    fun `a refusal or an error with a definite answer is not uncertain`() {
        assertFalse(RoutesText.writeUncertain(http(403, "DEMO_READ_ONLY")))
        assertFalse(RoutesText.writeUncertain(http(409, "ROUTES_CONFIRM_REQUIRED")))
        assertFalse(RoutesText.writeUncertain(http(400)))
        assertFalse(RoutesText.writeUncertain(http(500)))
    }
}
