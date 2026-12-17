package dev.opencoach.mobile

import dev.opencoach.mobile.api.TargetHistory
import dev.opencoach.mobile.api.TargetSource
import kotlinx.serialization.json.Json
import java.io.File
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertNotEquals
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

    private val pairs = listOf(
        "food-target-history-burned.json" to "food-history-burned.json",
        "food-target-history-waiting.json" to "food-history-waiting.json",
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
        val strict = Json { ignoreUnknownKeys = false }
        for ((_, copy) in pairs) {
            val h = strict.decodeFromString(TargetHistory.serializer(), File(copies, copy).readText())
            h.days.forEach { assertNotEquals(TargetSource.UNKNOWN, it.source, copy) }
            assertTrue(h.days.any { it.burnedKcal != null && it.balanceKcal != null }, "$copy has burned values")
        }
    }
}
