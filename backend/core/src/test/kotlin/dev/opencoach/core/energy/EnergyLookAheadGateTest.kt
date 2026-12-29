package dev.opencoach.core.energy

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import java.time.LocalDate
import java.time.ZoneOffset
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.sqrt

/**
 * ADR 0034 section 22.6, EB14 gate: the made-up people of the design (docs/design/ux/2026-12-28-look-ahead.md section 3), four kinds of life, limits 20, 25 and
 * 30, 14 days each after 28, a look at every quarter hour from 08:00 to 21:45 until the limit is reached, the reading 0 to 45 minutes old. The days are
 * generated here (the model of the design's simulation, seeded) and fed to the real function as line points; nothing of the rule is copied. Right = the limit
 * is reached within 60 minutes before or after the time said (within an hour: within 90 minutes); not reached that day is wrong. The bar is the ADR's 70% per
 * kind; the design measured 73 to 76%.
 */
@Tag("scenario")
class EnergyLookAheadGateTest {
    private class Rng(private var seed: Int) {
        fun next(): Double {
            seed += 0x6D2B79F5
            var t = (seed xor (seed ushr 15)) * (1 or seed)
            t = (t + ((t xor (t ushr 7)) * (61 or t))) xor t
            return ((t xor (t ushr 14)).toLong() and 0xFFFFFFFFL) / 4294967296.0
        }

        fun gauss(): Double {
            val a = sqrt(-2 * ln(1 - next()))
            return a * cos(2 * Math.PI * next())
        }

        fun poisson(lambda: Double): Int {
            var k = 0
            var p = exp(-lambda)
            var s = p
            val u = next()
            while (u > s) { k++; p *= lambda / k; s += p }
            return k
        }
    }

    /** Day-to-day spread of the waking level, of the pace, loose activities per day, the habit of a nap and the weekend. */
    private class Kind(val wakeSd: Double, val paceSd: Double, val loose: Double, val nap: Double, val weekend: Double)

    private val kinds = linkedMapOf(
        "steady" to Kind(6.0, 0.10, 0.7, 0.85, 0.0),
        "middling" to Kind(10.0, 0.20, 1.5, 0.5, 0.0),
        "loose" to Kind(14.0, 0.35, 2.5, 0.35, 0.0),
        "weekend" to Kind(8.0, 0.15, 1.0, 0.5, 0.45),
    )

    private class SimDay(val line: IntArray, val up: Int)

    private fun clamp(v: Double, lo: Double, hi: Double) = maxOf(lo, minOf(hi, v))

    private fun round(v: Double): Int = floor(v + 0.5).toInt() // as Math.round of the design's script

    private fun person(r: Rng, k: Kind, days: Int): List<SimDay> {
        val wake = 62 + 8 * r.gauss()
        val pace = clamp(3.4 + 0.6 * r.gauss(), 2.0, 5.0)
        val wakeAt = 28 + round(3 * r.gauss())
        val napAt = 53 + round(3 * r.gauss())
        val out = ArrayList<SimDay>()
        var carry = 0.0
        for (d in 0 until days) {
            carry = 0.4 * carry + sqrt(1 - 0.16) * r.gauss()
            val w = clamp(wake + k.wakeSd * carry, 15.0, 100.0)
            val weekend = d % 7 >= 5
            val p = pace * exp(k.paceSd * r.gauss()) * (if (weekend) 1 + k.weekend else 1.0)
            val up = wakeAt + round(2 * r.gauss() + (if (weekend) 3 else 0))
            val extra = DoubleArray(96)
            var i = r.poisson(k.loose)
            while (i > 0) {
                val s = 36 + floor(r.next() * 44).toInt()
                val len = 3 + floor(r.next() * 6).toInt()
                val drop = 4 + r.next() * 10
                for (q in s until minOf(96, s + len)) extra[q] -= drop / len
                i--
            }
            if (r.next() < k.nap) {
                val s = napAt + round(2 * r.gauss())
                val len = 2 + floor(r.next() * 5).toInt()
                val gain = 3 + r.next() * 9
                for (q in s until s + len) if (q in 0..95) extra[q] += gain / len + p / 4
            }
            val line = IntArray(96)
            var lv = w
            var ar = 0.0
            for (q in 0 until 96) {
                if (q <= up) { line[q] = round(clamp(w - (up - q) * 1.1, 5.0, 100.0)); continue }
                ar = 0.7 * ar + 0.35 * r.gauss()
                lv = clamp(lv - p / 4 + extra[q] + ar, 5.0, 100.0)
                line[q] = round(lv)
            }
            out += SimDay(line, up)
        }
        return out
    }

    private class Score { var said = 0; var right = 0; var soon = 0; var days = 0; var daysWith = 0 }

    @Test
    fun `at least 70 percent of the sentences are right for each kind of life, the rates are printed`() {
        val zone = ZoneOffset.UTC
        val first = LocalDate.parse("2026-01-05")
        val rates = linkedMapOf<String, Double>()
        for ((name, kind) in kinds) {
            val r = Rng(340 + name.hashCode() % 1000)
            val score = Score()
            repeat(PEOPLE) { n ->
                val all = person(r, kind, 42)
                val limit = intArrayOf(20, 25, 30)[n % 3]
                for (d in 28 until 42) {
                    val today = all[d]
                    val date = first.plusDays(d.toLong())
                    val report = (d - 28 until d).filter { r.next() < 0.9 }.flatMap { i ->
                        all[i].line.mapIndexed { q, level -> CurvePoint(first.plusDays(i.toLong()).atStartOfDay(zone).toInstant().plusSeconds(q * 900L), level) }
                    }
                    val lines = DayLines.of(report, emptyList(), date, date.plusDays(1).atStartOfDay(zone).toInstant(), zone)
                    val real = (today.up + 1..95).firstOrNull { today.line[it] <= limit } ?: Int.MAX_VALUE
                    score.days++
                    var saidToday = false
                    for (q in 32..87) {
                        if (q >= real) break
                        if (q <= today.up) continue
                        val lag = floor(r.next() * 4).toInt()
                        val readingQ = maxOf(today.up + 1, q - lag)
                        val readingAt = date.atStartOfDay(zone).toInstant().plusSeconds(readingQ * 900L)
                        val now = date.atStartOfDay(zone).toInstant().plusSeconds(q * 900L)
                        val reading = NowReading(today.line[readingQ], readingAt, (q - readingQ) * 15L, false)
                        val said = EnergyLookAhead.of(lines, date, now, reading, limit, zone) ?: continue
                        val minute = said.minute
                        val right = if (minute == null) real != Int.MAX_VALUE && real - q <= 6 else abs(real - minute / 15) <= 4
                        score.said++
                        if (right) score.right++
                        if (minute == null) score.soon++
                        saidToday = true
                    }
                    if (saidToday) score.daysWith++
                }
            }
            rates[name] = 100.0 * score.right / score.said
            println("EB14 gate %-9s looks with a sentence %6d (%d within the hour), days with one %2.0f%%, right %.1f%% (design: 73 to 76%%)".format(
                name, score.said, score.soon, 100.0 * score.daysWith / score.days, rates.getValue(name),
            ))
            assertThat(score.said).describedAs("%s: looks with a sentence", name).isGreaterThan(1_000)
        }
        for ((name, rate) in rates) assertThat(rate).describedAs("%s: share of the sentences that are right", name).isGreaterThanOrEqualTo(70.0)
    }

    private companion object {
        const val PEOPLE = 250
    }
}
