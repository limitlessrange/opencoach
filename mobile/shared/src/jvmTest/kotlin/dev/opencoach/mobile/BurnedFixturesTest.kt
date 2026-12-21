package dev.opencoach.mobile

import dev.opencoach.mobile.api.LogStatus
import dev.opencoach.mobile.api.TargetHistory
import dev.opencoach.mobile.api.TargetSource
import kotlinx.serialization.json.Json
import java.io.File
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.test.fail

/**
 * The two contract fixtures of ADR 0022 F37 (`docs/adr/0022-fixtures/food-target-history-{burned,waiting}.json`) are copied byte for byte into
 * `src/commonTest/fixtures` (as `food-history-burned.json`, `food-history-waiting.json`), decode under strict rules (no key the DTOs lack, no
 * code that decodes to UNKNOWN), and carry what the section needs. Fails (never skips) when a file is missing.
 */
class BurnedFixturesTest {
    private val adr22 = File(System.getProperty("gc.adr22") ?: fail("system property gc.adr22 is not set"))
    private val docs = File(adr22.parentFile, "0022-fixtures")
    private val copies = File("src/commonTest/fixtures")
    private val strictJson = Json { ignoreUnknownKeys = false }

    private val pairs = listOf(
        "food-target-history-burned.json" to "food-history-burned.json",
        "food-target-history-waiting.json" to "food-history-waiting.json",
        // F38: all five cases of `logStatus` (12-07 LOW with burned, 12-08 CONFIRMED, 12-03 MARKED, 12-04 LOW without burned, 12-05 no intake).
        "food-target-history-said.json" to "food-history-said.json",
    )

    @Test
    fun `the copies are the ADR fixtures byte for byte`() {
        for ((doc, copy) in pairs) {
            val a = File(docs, doc)
            val b = File(copies, copy)
            assertTrue(a.isFile, "missing ADR fixture $a")
            assertTrue(b.isFile, "missing copy $b")
            assertContentEquals(a.readBytes(), b.readBytes(), "$copy differs from $doc")
        }
    }

    @Test
    fun `the fixtures decode strictly`() {
        val strict = strictJson
        for ((_, copy) in pairs) {
            val h = strict.decodeFromString(TargetHistory.serializer(), File(copies, copy).readText())
            h.days.forEach { assertNotEquals(TargetSource.UNKNOWN, it.source, copy); assertNotEquals(LogStatus.UNKNOWN, it.logStatus, "$copy ${it.date}") }
            assertTrue(h.days.any { it.burnedKcal != null && it.balanceKcal != null }, "$copy has burned values")
        }
    }

    @Test
    fun `the said fixture holds the five cases of logStatus`() {
        val h = strictJson.decodeFromString(TargetHistory.serializer(), File(copies, "food-history-said.json").readText())
        fun day(date: String) = h.days.first { it.date == date }
        assertEquals("2026-12-09", h.days.last().date)
        assertEquals(LogStatus.LOW, day("2026-12-07").logStatus)
        assertNotNull(day("2026-12-07").burnedKcal)
        assertEquals(LogStatus.CONFIRMED, day("2026-12-08").logStatus)
        assertEquals(LogStatus.MARKED, day("2026-12-03").logStatus)
        assertEquals(LogStatus.LOW, day("2026-12-04").logStatus)
        assertNull(day("2026-12-04").burnedKcal)
        assertNull(day("2026-12-05").logStatus)
        assertNull(day("2026-12-05").intakeKcal)
    }
}
