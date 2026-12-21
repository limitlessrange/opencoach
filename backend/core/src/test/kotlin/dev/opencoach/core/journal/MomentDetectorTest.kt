package dev.opencoach.core.journal

import dev.opencoach.core.insights.port.InsightSession
import dev.opencoach.core.journal.port.StoredBbEvent
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.time.Instant
import java.time.LocalDate

/** ADR 0010 section 5: every threshold at its boundary, overlap exclusion, id and order. */
class MomentDetectorTest {
    private val start = Instant.parse("2026-11-21T15:10:00Z")
    private val date = LocalDate.parse("2026-11-21")

    private fun ev(type: String, duration: Long?, impact: Int?, at: Instant = start) = StoredBbEvent(date, type, at, duration, impact)

    private fun detect(vararg e: StoredBbEvent, activities: List<Window> = emptyList()) = MomentDetector.detect(e.toList(), activities)

    @Test
    fun `recovery needs 1200 seconds`() {
        assertThat(detect(ev("RECOVERY", 1199, 12))).isEmpty()
        assertThat(detect(ev("RECOVERY", 1200, 12))).hasSize(1)
    }

    @Test
    fun `recovery needs impact 2`() {
        assertThat(detect(ev("RECOVERY", 1200, 1))).isEmpty()
        assertThat(detect(ev("RECOVERY", 1200, 2))).hasSize(1)
    }

    @Test
    fun `nap needs 600 seconds and no impact threshold`() {
        assertThat(detect(ev("NAP", 599, 5))).isEmpty()
        assertThat(detect(ev("NAP", 600, 0))).hasSize(1)
        assertThat(detect(ev("NAP", 600, -4))).hasSize(1)
    }

    @Test
    fun `nap without impact is not a moment because the output impact is an int`() {
        assertThat(detect(ev("NAP", 600, null))).isEmpty()
    }

    @Test
    fun `stress needs 900 seconds`() {
        assertThat(detect(ev("STRESS", 899, -6))).isEmpty()
        assertThat(detect(ev("STRESS", 900, -6))).hasSize(1)
    }

    @Test
    fun `stress needs impact of minus 3 or lower`() {
        assertThat(detect(ev("STRESS", 900, -2))).isEmpty()
        assertThat(detect(ev("STRESS", 900, -3))).hasSize(1)
    }

    @Test
    fun `null duration or null required impact is not a moment`() {
        assertThat(detect(ev("RECOVERY", null, 12), ev("NAP", null, 5), ev("STRESS", null, -6))).isEmpty()
        assertThat(detect(ev("RECOVERY", 1200, null), ev("STRESS", 900, null))).isEmpty()
    }

    @Test
    fun `activity sleep and unknown types are never moments`() {
        assertThat(detect(ev("ACTIVITY", 5000, 12), ev("SLEEP", 5000, 12), ev("WEIRD", 5000, 12))).isEmpty()
    }

    @Test
    fun `kinds follow the event type`() {
        val m = detect(ev("RECOVERY", 1200, 5), ev("NAP", 600, 5, start.plusSeconds(10_000)), ev("STRESS", 900, -5, start.plusSeconds(20_000)))
        assertThat(m.map { it.eventType to it.kind }).containsExactly(
            "STRESS" to MomentKind.STRESSFUL, "NAP" to MomentKind.RELAXED, "RECOVERY" to MomentKind.RELAXED,
        )
    }

    @Test
    fun `a moment intersecting an activity is excluded and a touching one is kept`() {
        val moment = ev("RECOVERY", 1200, 5) // [15:10, 15:30)
        val overlapping = Window(start.minusSeconds(600), start.plusSeconds(1))
        val before = Window(start.minusSeconds(600), start)
        val after = Window(start.plusSeconds(1200), start.plusSeconds(1800))
        assertThat(detect(moment, activities = listOf(overlapping))).isEmpty()
        assertThat(detect(moment, activities = listOf(before, after))).hasSize(1)
    }

    @Test
    fun `activity end follows the ADR 0007 rule duration then last heart rate then start`() {
        fun s(duration: Double?, lastHr: Instant?) = InsightSession(1, "running", start, null, duration, lastHr)
        assertThat(MomentDetector.activityWindows(listOf(s(600.0, null))).single().end).isEqualTo(start.plusSeconds(600))
        assertThat(MomentDetector.activityWindows(listOf(s(null, start.plusSeconds(90)))).single().end).isEqualTo(start.plusSeconds(90))
        assertThat(MomentDetector.activityWindows(listOf(s(null, null))).single().end).isEqualTo(start)
    }

    @Test
    fun `id is the type and start epoch seconds and moments are newest first`() {
        val later = start.plusSeconds(7200)
        val m = detect(ev("RECOVERY", 1200, 5), ev("RECOVERY", 1200, 5, later))
        assertThat(m.map { it.id }).containsExactly("RECOVERY-${later.epochSecond}", "RECOVERY-${start.epochSecond}")
        assertThat(MomentDetector.classify(ev("RECOVERY", 1200, 5, Instant.ofEpochSecond(1763737800)))?.id).isEqualTo("RECOVERY-1763737800")
    }

    @Test
    fun `duration minutes round half up`() {
        assertThat(MomentDetector.durationMinutes(3000)).isEqualTo(50)
        assertThat(MomentDetector.durationMinutes(930)).isEqualTo(16) // 15.5
        assertThat(MomentDetector.durationMinutes(929)).isEqualTo(15)
    }

    @Test
    fun `the same id on two calendar dates keeps the earlier date whatever the input order`() {
        val earlier = StoredBbEvent(date, "RECOVERY", start, 1200, 5)
        val later = StoredBbEvent(date.plusDays(1), "RECOVERY", start, 1200, 5)
        listOf(listOf(later, earlier), listOf(earlier, later)).forEach { events ->
            val m = MomentDetector.detect(events, emptyList())
            assertThat(m.map { it.id to it.date }).containsExactly("RECOVERY-${start.epochSecond}" to date)
        }
    }
}
