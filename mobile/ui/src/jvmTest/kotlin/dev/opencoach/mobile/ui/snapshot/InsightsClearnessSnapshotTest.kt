package dev.opencoach.mobile.ui.snapshot

import dev.opencoach.mobile.api.ApiJson
import dev.opencoach.mobile.api.InsightStrength
import dev.opencoach.mobile.api.InsightsResponse
import java.io.File
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * #337: Wat werkt voor jou, a card that is not clear says no number, a clear card on fixed weekdays says so.
 * Run with `./gradlew :mobile-ui:snapshots --tests '*InsightsClearness*'`; PNGs in ui/build/snapshots/insights-337-*.
 */
class InsightsClearnessSnapshotTest {
    private val variants = listOf(
        Variant("iphone-light", 393, 4600),
        Variant("iphone-ax5-light", 393, 16000, ax5 = true),
        Variant("ipad-light", 1180, 1500),
    )

    private fun fixedDaysRoute(): Map<String, String> {
        val text = File(System.getProperty("gc.fixtures") ?: "../shared/src/commonTest/fixtures", "insights.json").readText()
        val answer = ApiJson.decodeFromString(InsightsResponse.serializer(), text)
        val fixed = answer.copy(cards = answer.cards.map { if (it.strength == InsightStrength.CLEAR) it.copy(fixedDays = true) else it })
        return mapOf("/api/insights" to ApiJson.encodeToString(InsightsResponse.serializer(), fixed))
    }

    /** The fixture with two cards that are not clear moved to a mean inside the band (TYPE:running, 0.1) and outside it (TYPE:cycling, 9.0). */
    private fun meanRoute(): Map<String, String> {
        val text = File(System.getProperty("gc.fixtures") ?: "../shared/src/commonTest/fixtures", "insights.json").readText()
        val answer = ApiJson.decodeFromString(InsightsResponse.serializer(), text)
        fun moved(c: dev.opencoach.mobile.api.InsightCard, delta: Double) = c.copy(headline = c.headline?.copy(delta = delta))
        val cards = answer.cards.map {
            when (it.id) { "TYPE:running" -> moved(it, 0.1); "TYPE:cycling" -> moved(it, 9.0); else -> it }
        }
        return mapOf("/api/insights" to ApiJson.encodeToString(InsightsResponse.serializer(), answer.copy(cards = cards)))
    }

    /** The evidence of a card that is not clear: the mean inside the band keeps the strip, outside it the evidence draws none and says one sentence. */
    @Test
    fun `evidence of a card that is not clear with the mean inside the band`() {
        val files = Snapshots.render("insights-337-evidence-inside", "insights", evidenceVariants, detail = "TYPE:running", routes = meanRoute())
        assertTrue(files.all { it.length() > 10_000 }, "every snapshot has content: ${files.map { "${it.name}=${it.length()}" }}")
    }

    @Test
    fun `evidence of a card that is not clear with the mean outside the band`() {
        val files = Snapshots.render("insights-337-evidence-outside", "insights", evidenceVariants, detail = "TYPE:cycling", routes = meanRoute())
        assertTrue(files.all { it.length() > 10_000 }, "every snapshot has content: ${files.map { "${it.name}=${it.length()}" }}")
    }

    private val evidenceVariants = listOf(
        Variant("iphone-light", 393, 2600),
        Variant("iphone-ax5-light", 393, 9000, ax5 = true),
        Variant("ipad-light", 1180, 1500),
    )

    @Test
    fun `wat werkt in the fixture answer without the new field`() {
        val files = Snapshots.render("insights-337-base", "insights", variants)
        assertTrue(files.all { it.length() > 10_000 }, "every snapshot has content: ${files.map { "${it.name}=${it.length()}" }}")
    }

    @Test
    fun `wat werkt with the clear cards on fixed weekdays`() {
        val files = Snapshots.render("insights-337-fixed", "insights", variants, routes = fixedDaysRoute())
        assertTrue(files.all { it.length() > 10_000 }, "every snapshot has content: ${files.map { "${it.name}=${it.length()}" }}")
    }
}
