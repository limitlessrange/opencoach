package dev.opencoach.mobile

import dev.opencoach.mobile.text.RouteBreaks
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.double
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** ADR 0046 section 2.4: the cases of `docs/adr/0046-fixtures/route-breaks.json`, copied verbatim to `adr-route-breaks.json`. */
class RouteBreaksTest {
    private val cases = Json.parseToJsonElement(Fixtures.adrRouteBreaks).jsonObject.getValue("cases").jsonArray

    @Test
    fun `the fixture has its nine cases`() {
        assertEquals(9, cases.size)
    }

    @Test
    fun `every case of the ADR fixture gives its breaks`() {
        cases.forEach { c ->
            val o = c.jsonObject
            val t = o.getValue("t").jsonArray.map { it.jsonPrimitive.double }
            val want = o.getValue("breaks").jsonArray.map { it.jsonPrimitive.int }.toSet()
            assertEquals(want, RouteBreaks.breaks(t), o.getValue("name").jsonPrimitive.content)
        }
    }

    @Test
    fun `a gap in the middle of a loop breaks exactly one segment`() {
        val t = (0..20).map { it * 10.0 } .filter { it < 80 || it > 150 }
        assertEquals(setOf(7), RouteBreaks.breaks(t))
        assertTrue(RouteBreaks.breaks(emptyList()).isEmpty())
    }
}
