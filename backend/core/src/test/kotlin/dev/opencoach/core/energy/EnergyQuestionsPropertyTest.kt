package dev.opencoach.core.energy

import dev.opencoach.core.energy.QF.curve
import dev.opencoach.core.energy.QF.event
import dev.opencoach.core.journal.MomentRules
import dev.opencoach.core.journal.port.StoredBbEvent
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.util.EnumMap
import java.util.UUID
import kotlin.math.abs
import kotlin.random.Random

/**
 * ADR 0034 section 20.11 EB12 "A question is rare, quiet and allowed": the predicate over everything a read of `GET /api/energy/day` hands out, in any order
 * of reads, with growing data and logs, workouts, diary actions, medication, switch and sleep changing in between. The oracle (sections 20.1 to 20.3) is
 * written in this test, in other code than the function under test; only [EnergyCurve] (the day's line, ADR 0034 section 3.6, not under test) is shared.
 */
class EnergyQuestionsPropertyTest {
    private val zone = QF.zone

    private fun local(date: LocalDate, minute: Int): Instant = date.atStartOfDay().plusMinutes(minute.toLong()).atZone(zone).toInstant()

    // ------------------------------------------------------------------------------------------------------------------------ the oracle

    private enum class Rule { DATE, SWITCH, CONSENT, MODE, MEDICATION, START_HOURS, SLEEP_END, END_HOURS, NEXT_SLEEP, LOGGED, WORKOUT, DIARY }

    private fun bounds(i: QuestionInput): Triple<Instant, Instant, Instant> {
        val d = i.date
        val eight = local(d, 8 * 60)
        val wake = i.sleepEnd ?: local(d, 12 * 60)
        return Triple(eight, wake, local(d, 22 * 60))
    }

    /** The rules of section 20.2 that the question breaks; empty = allowed. */
    private fun violated(i: QuestionInput, kind: QuestionKind, start: Instant, end: Instant): Set<Rule> {
        val out = mutableSetOf<Rule>()
        val d = i.date
        if (d != i.today && d != i.today.minusDays(1)) out += Rule.DATE
        if (!i.switchOn) out += Rule.SWITCH
        if (!i.consentCurrent) out += Rule.CONSENT
        if (!i.connected) out += Rule.MODE
        if (i.medication == true && kind != QuestionKind.DOWN && kind != QuestionKind.UP) out += Rule.MEDICATION
        val (eight, wake, ten) = bounds(i)
        if (start < eight) out += Rule.START_HOURS
        if (start < wake) out += Rule.SLEEP_END
        if (end > ten) out += Rule.END_HOURS
        val next = i.nextSleep
        val nextStart = if (next?.end != null && next.sleepingSeconds != null && next.awakeSeconds != null) next.end.minusSeconds(next.sleepingSeconds + next.awakeSeconds) else null
        if (nextStart != null) {
            if (end > nextStart) out += Rule.NEXT_SLEEP
        } else if (d == i.today.minusDays(1) && end > local(d, 20 * 60)) {
            out += Rule.NEXT_SLEEP
        }
        for (m in i.moments) {
            val mEnd = m.at.plusSeconds((m.minutes ?: 60) * 60L)
            if (!(mEnd < start || m.at > end)) out += Rule.LOGGED
        }
        val margin = when (kind) {
            QuestionKind.DOWN, QuestionKind.UP -> 15L
            else -> 0L
        }
        for (w in i.workouts) if (!(w.end.plusSeconds(margin * 60) < start || w.start > end)) out += Rule.WORKOUT
        for (s in i.actedDiary) {
            val length = Duration.between(s.start, s.end).toMillis()
            val inside = Duration.between(maxOf(s.start, start), minOf(s.end, end)).toMillis()
            val half = if (length <= 0L) s.start >= start && s.start <= end else inside > 0 && inside * 2 >= length
            if (half) out += Rule.DIARY
        }
        return out
    }

    private class Found(val kind: QuestionKind, val start: Instant, val end: Instant, val before: Int?, val after: Int?, val runBegin: Instant, val group: Int, val size: Double)

    private fun round5(t: Instant): Instant = Instant.ofEpochSecond(Math.round(t.epochSecond / 300.0) * 300)

    private fun cutOf(i: QuestionInput): Instant = if (i.date == i.today) i.now else local(i.date.plusDays(1), 0)

    private fun cleanReport(i: QuestionInput): List<CurvePoint> =
        EnergyCurve.build(i.reportPoints.filter { LocalDate.ofInstant(it.at, zone) == i.date }, emptyList(), cutOf(i), zone).line

    private fun quarterOf(t: Instant): Int = t.atZone(zone).let { (it.hour * 60 + it.minute) / 15 }

    private fun quarterStart(d: LocalDate, q: Int): Instant = local(d, q * 15)

    /** DOWN and UP, written with sets and a flood fill instead of the production scan. */
    private fun oracleMoves(i: QuestionInput): List<Found> {
        val d = i.date
        val g = cleanReport(i)
        val line = EnergyCurve.build(i.reportPoints.filter { LocalDate.ofInstant(it.at, zone) == d }, i.ownPoints.filter { LocalDate.ofInstant(it.at, zone) == d }, cutOf(i), zone)
        if (line.source != CurveSource.GARMIN) return emptyList()
        val level = mutableMapOf<Int, CurvePoint>()
        for (p in g.sortedBy { it.at }) level[quarterOf(p.at)] = p
        val out = mutableListOf<Found>()
        for (down in listOf(true, false)) {
            val hits = level.keys.filter { q ->
                val a = level[q]
                val b = level[q + 4]
                a != null && b != null && (if (down) b.level - a.level <= -8 else b.level - a.level >= 4)
            }
            val left = hits.sorted().toMutableList()
            while (left.isNotEmpty()) {
                val comp = mutableListOf(left.removeAt(0))
                var grew = true
                while (grew) {
                    grew = false
                    val each = left.iterator()
                    while (each.hasNext()) {
                        val h = each.next()
                        if (comp.any { abs(it - h) <= 4 }) {
                            comp += h
                            each.remove()
                            grew = true
                        }
                    }
                }
                val quarters = comp.flatMap { (it..it + 4).toList() }.toSet().filter { it in level }
                val extreme = quarters.minWithOrNull(
                    if (down) compareBy<Int>({ level.getValue(it).level }, { it }) else compareBy<Int>({ -level.getValue(it).level }, { it }),
                ) ?: continue
                val origin = quarters.filter { it < extreme }.maxWithOrNull(
                    if (down) compareBy<Int>({ level.getValue(it).level }, { it }) else compareBy<Int>({ -level.getValue(it).level }, { it }),
                ) ?: continue
                val runEnd = local(d, (comp.max() + 5) * 15)
                if (d == i.today && g.none { it.at >= runEnd.plusSeconds(30 * 60) }) continue
                val a = level.getValue(origin)
                val b = level.getValue(extreme)
                out += Found(if (down) QuestionKind.DOWN else QuestionKind.UP, a.at, b.at, a.level, b.level, quarterStart(d, comp.min()), 0, abs(a.level - b.level).toDouble())
            }
        }
        return out
    }

    private fun oracleWatch(i: QuestionInput): List<Found> {
        val d = i.date
        val g = cleanReport(i)
        return i.events.filter { LocalDate.ofInstant(it.start, zone) == d }.mapNotNull { e ->
            val seconds = e.durationSeconds ?: return@mapNotNull null
            val impact = e.impact ?: return@mapNotNull null
            val kind = when {
                e.type == "NAP" && seconds >= MomentRules.NAP_MIN_SECONDS -> QuestionKind.NAP
                e.type == "RECOVERY" && seconds >= MomentRules.RECOVERY_MIN_SECONDS && impact >= MomentRules.RECOVERY_MIN_IMPACT -> QuestionKind.REST
                e.type == "STRESS" && seconds >= MomentRules.STRESS_MIN_SECONDS && impact <= MomentRules.STRESS_MAX_IMPACT -> QuestionKind.STRESS
                else -> return@mapNotNull null
            }
            val end = e.start.plusSeconds(seconds)
            if (d == i.today && g.none { it.at >= end.plusSeconds(30 * 60) }) return@mapNotNull null
            Found(kind, e.start, end, null, null, e.start, 1, abs(impact).toDouble())
        }
    }

    /** What the person's data holds for the date, rounded and cut to length as section 20.1 says, before section 20.2 judges it. */
    private fun oracleFound(i: QuestionInput): List<Found> = (oracleMoves(i) + oracleWatch(i)).mapNotNull { f ->
        val s = round5(f.start)
        val e = round5(f.end)
        val minutes = Duration.between(s, e).toMinutes()
        if (minutes < 15 || minutes > 600) null else Found(f.kind, s, e, f.before, f.after, f.runBegin, f.group, f.size)
    }

    private class Expected(val fresh: List<NewQuestion>, val handedOut: List<StoredQuestion>)

    private fun expected(i: QuestionInput, tally: Tally?): Expected {
        val d = i.date
        val stored = i.stored.filter { it.date == d }
        val handed = stored.filter { it.status == QuestionStatus.OPEN && violated(i, it.kind, it.start, it.end).isEmpty() }.sortedBy { it.start }
        if (!i.askForNew) return Expected(emptyList(), handed)
        val (eight, wake, _) = bounds(i)
        val lower = maxOf(eight, wake)
        val line = EnergyCurve.build(
            i.reportPoints.filter { LocalDate.ofInstant(it.at, zone) == d }, i.ownPoints.filter { LocalDate.ofInstant(it.at, zone) == d }, cutOf(i), zone,
        )
        val pointFresh = d != i.today || (line.now != null && Duration.between(line.now.at, i.now) <= Duration.ofMinutes(60))
        val found = oracleFound(i)
        val allowed = mutableListOf<Found>()
        for (f in found) {
            val v = violated(i, f.kind, f.start, f.end)
            if (tally != null) {
                if (v.size == 1) tally.alone.merge(v.first(), 1, Int::plus)
                if (v.isEmpty() && f.runBegin < lower) tally.runBegin++
                if (v.isEmpty() && f.runBegin >= lower && !pointFresh) tally.stale++
            }
            if (v.isEmpty() && f.runBegin >= lower) allowed += f
        }
        val taken = stored.map { it.start to it.end }.toMutableList()
        val picked = mutableListOf<NewQuestion>()
        if (!pointFresh || taken.size >= 2) return Expected(emptyList(), handed)
        for (f in allowed.sortedWith(compareBy({ it.group }, { -it.size }, { it.start }))) {
            if (picked.size + stored.size >= 2) {
                tally?.cap++
                continue
            }
            val tooNear = taken.any { (s, e) -> maxOf(Duration.between(f.end, s), Duration.between(e, f.start)) < Duration.ofMinutes(30) }
            if (tooNear) {
                tally?.apart++
                continue
            }
            taken += f.start to f.end
            picked += NewQuestion(d, f.kind, f.start, f.end, f.before, f.after)
        }
        return Expected(picked.sortedBy { it.start }, handed)
    }

    private class Tally {
        val alone = EnumMap<Rule, Int>(Rule::class.java)
        val kinds = EnumMap<QuestionKind, Int>(QuestionKind::class.java)
        var runBegin = 0
        var stale = 0
        var cap = 0
        var apart = 0
        var reads = 0
        var readsWithNew = 0
        var worldsWithTwo = 0
        var handedOut = 0
        var undone = 0
        var answered = 0
    }

    // ------------------------------------------------------------------------------------------------------------------------ the seeded worlds

    private class Timed<T>(val value: T, val at: Instant)

    private class Truth(
        val report: List<CurvePoint>,
        val own: List<CurvePoint>,
        val events: List<StoredBbEvent>,
        val workouts: List<Timed<QuestionSpan>>,
        val moments: List<Timed<EnergyMoment>>,
        val diary: List<Timed<QuestionSpan>>,
        val nights: Map<LocalDate, Timed<SleepNight>?>,
    )

    private fun truthOf(r: Random, d0: LocalDate): Truth {
        val recent = listOf(d0.minusDays(1), d0, d0.plusDays(1))
        val workouts = mutableListOf<Timed<QuestionSpan>>()
        for (d in recent) {
            if (r.nextInt(100) < 25) {
                val s = local(d, r.nextInt(9 * 60 / 5, 19 * 60 / 5) * 5)
                val e = s.plusSeconds(r.nextInt(20, 91) * 60L)
                workouts += Timed(QuestionSpan(s, e), if (d < d0) s else e.plusSeconds(r.nextInt(0, 3 * 3600).toLong()))
            }
        }
        val report = mutableListOf<CurvePoint>()
        val own = mutableListOf<CurvePoint>()
        val events = mutableListOf<StoredBbEvent>()
        for (d in recent) {
            // the Body Battery line: a quarter hour grid with episodes of a fall or a rise, sometimes holes, sometimes only every second hour (a coarse line)
            val coarse = r.nextInt(100) < 12
            var level = r.nextInt(40, 95)
            // a rise that began in the night is what every morning does: it starts before 08:00 in half of the days
            val eps = (0 until r.nextInt(0, 4)).map { Triple(r.nextInt(32, 85), r.nextInt(2, 9), r.nextInt(-24, 18)) } +
                (if (r.nextBoolean()) listOf(Triple(r.nextInt(24, 33), r.nextInt(3, 9), r.nextInt(8, 21))) else emptyList())
            for (q in 24..95) {
                val drift = eps.filter { q >= it.first && q < it.first + it.second }.sumOf { it.third.toDouble() / it.second }
                level = (level + r.nextInt(-1, 2) + Math.round(drift).toInt()).coerceIn(3, 100)
                val inQuarter = local(d, q * 15 + r.nextInt(0, 15))
                if (coarse) {
                    if (q % 8 == 0) report += CurvePoint(inQuarter, level)
                } else if (r.nextInt(100) >= 8) {
                    report += CurvePoint(inQuarter, level)
                    if (r.nextInt(100) < 15) report += CurvePoint(inQuarter.plusSeconds(60), (level + r.nextInt(-1, 2)).coerceIn(0, 100))
                }
            }
            if (r.nextInt(100) < 25) {
                var ownAt = local(d, r.nextInt(8 * 60, 18 * 60))
                while (ownAt < local(d, 23 * 60)) {
                    own += CurvePoint(ownAt, (level + r.nextInt(-14, 8)).coerceIn(0, 100))
                    ownAt = ownAt.plusSeconds(r.nextInt(15, 45) * 60L)
                }
            }
            for (k in 0 until r.nextInt(0, 4)) {
                val start = local(d, r.nextInt(7 * 60, 22 * 60 + 30))
                events += when (r.nextInt(5)) {
                    0 -> StoredBbEvent(d, "NAP", start, r.nextInt(8, 90) * 60L, r.nextInt(-3, 10))
                    1 -> StoredBbEvent(d, "RECOVERY", start, r.nextInt(15, 70) * 60L, r.nextInt(0, 10))
                    2 -> StoredBbEvent(d, "STRESS", start, r.nextInt(12, 90) * 60L, r.nextInt(-9, 1))
                    3 -> StoredBbEvent(d, "SLEEP", start, r.nextInt(30, 120) * 60L, r.nextInt(-9, 10))
                    else -> StoredBbEvent(d, listOf("NAP", "RECOVERY", "STRESS")[r.nextInt(3)], start, listOf(null, 300L, 6000L)[r.nextInt(3)], listOf(null, 0, 5)[r.nextInt(3)])
                }
            }
        }
        val moments = recent.flatMap { d ->
            (0 until r.nextInt(0, 4)).map {
                val m = local(d, r.nextInt(8 * 60, 22 * 60))
                Timed(EnergyMoment(UUID(r.nextLong(), r.nextLong()), FixedCategory.VISIT, null, m, d, listOf(null, 10, 30, 60, 90)[r.nextInt(5)]), m.plusSeconds(r.nextInt(0, 4 * 3600).toLong()))
            }
        }
        val diary = recent.flatMap { d ->
            (0 until r.nextInt(0, 3)).map {
                val s = local(d, r.nextInt(8 * 60, 21 * 60))
                val e = s.plusSeconds(r.nextInt(20, 91) * 60L)
                Timed(QuestionSpan(s, e), e.plusSeconds(r.nextInt(0, 3 * 3600).toLong()))
            }
        }
        val nights = (recent + d0.plusDays(2)).associateWith { wake ->
            if (r.nextInt(100) < 85) {
                val end = local(wake, r.nextInt(330, 630))
                Timed(SleepNight(end, r.nextInt(5, 10) * 3600L, if (r.nextInt(100) < 10) null else r.nextInt(0, 90) * 60L), end.plusSeconds(r.nextInt(0, 120) * 60L))
            } else {
                null
            }
        }
        return Truth(report, own, events, workouts, moments, diary, nights)
    }

    private val clockChangeDays = listOf("2026-03-28", "2026-03-29", "2026-10-24", "2026-10-25").map(LocalDate::parse)

    private class Switches(var switchOn: Boolean, var consent: Boolean, var connected: Boolean, var medication: Boolean?)

    /** Runs one world: reads in time order across a midnight, with the person's actions in between; returns the number of questions stored. */
    private fun runWorld(index: Int, tally: Tally): Int {
        val r = Random(1200L + index)
        val d0 = if (index % 5 == 0) clockChangeDays[(index / 5) % clockChangeDays.size] else LocalDate.parse("2026-05-01").plusDays(r.nextLong(0, 330))
        val truth = truthOf(r, d0)
        val switches = Switches(r.nextInt(100) < 90, r.nextInt(100) < 95, r.nextInt(100) < 95, listOf(null, null, false, false, true)[r.nextInt(5)])
        val store = mutableMapOf<LocalDate, MutableList<StoredQuestion>>()
        val answers = mutableListOf<EnergyMoment>()
        val answerOf = mutableMapOf<UUID, EnergyMoment>()
        val nowsMinutes = (List(r.nextInt(5, 9)) { r.nextInt(9 * 60, 24 * 60) } + (if (r.nextBoolean()) listOf(24 * 60 + r.nextInt(1, 30), 24 * 60 + r.nextInt(30, 200)) else emptyList())).sorted()
        var stored = 0
        for (minute in nowsMinutes) {
            val now = local(d0, minute)
            val today = LocalDate.ofInstant(now, zone)
            if (r.nextInt(100) < 8) switches.switchOn = !switches.switchOn
            if (r.nextInt(100) < 5) switches.consent = !switches.consent
            if (r.nextInt(100) < 4) switches.connected = !switches.connected
            if (r.nextInt(100) < 12) switches.medication = listOf(null, false, true)[r.nextInt(3)]
            // the person answers, says nothing special, or undoes it, on whichever device
            for (list in store.values) for (idx in list.indices) {
                val q = list[idx]
                val roll = r.nextInt(100)
                when {
                    q.status == QuestionStatus.OPEN && roll < 8 -> {
                        val mid = q.start.plusSeconds(Duration.between(q.start, q.end).seconds / 2)
                        val answer = EnergyMoment(UUID(r.nextLong(), r.nextLong()), FixedCategory.VISIT, null, mid, q.date, 5, q.id)
                        answers += answer
                        answerOf[q.id] = answer
                        list[idx] = q.copy(status = QuestionStatus.ANSWERED)
                        tally.answered++
                    }
                    q.status == QuestionStatus.OPEN && roll < 14 -> list[idx] = q.copy(status = QuestionStatus.NOTHING)
                    q.status == QuestionStatus.ANSWERED && roll < 12 -> {
                        answerOf.remove(q.id)?.let { answers.remove(it) }
                        list[idx] = q.copy(status = QuestionStatus.OPEN)
                        tally.undone++
                    }
                    q.status == QuestionStatus.NOTHING && roll < 12 -> list[idx] = q.copy(status = QuestionStatus.OPEN)
                }
            }
            val dates = listOf(today, today.minusDays(1), today.minusDays(2)).filter { it.isAfter(d0.minusDays(3)) }.shuffled(r)
            for (d in dates) {
                tally.reads++
                val ask = r.nextInt(100) < 60
                val input = inputOf(truth, switches, store, answers, now, today, d, ask, if (r.nextInt(100) < 30) r.nextLong(50, 200) else 0L)
                val before = store[d].orEmpty().toList()
                val result = EnergyQuestions.open(input)
                val want = expected(input, tally)
                assertThat(result.fresh).describedAs("world $index, read $now for $d: the new questions are the oracle's").isEqualTo(want.fresh)
                assertThat(result.handedOut).describedAs("world $index, read $now for $d: what is handed out is what is stored, open and still allowed").isEqualTo(want.handedOut)
                if (!ask) assertThat(result.fresh).describedAs("a read without questions=new stores nothing").isEmpty()
                tally.handedOut += result.handedOut.size
                if (ask) tally.readsWithNew++
                // the server stores them, each with a random id, as "inserted by that read"
                val list = store.getOrPut(d) { mutableListOf() }
                for (f in result.fresh) {
                    list += StoredQuestion(UUID(r.nextLong(), r.nextLong()), d, f.kind, f.start, f.end, f.before, f.after, QuestionStatus.OPEN)
                    tally.kinds.merge(f.kind, 1, Int::plus)
                    stored++
                }
                // the predicate over the whole answer
                val answer = (result.handedOut + result.fresh.map { StoredQuestion(UUID.randomUUID(), d, it.kind, it.start, it.end, it.before, it.after, QuestionStatus.OPEN) })
                assertThat(answer.size).describedAs("at most 2 in one answer").isLessThanOrEqualTo(2)
                assertThat(list.size).describedAs("never more than 2 stored for a person and date").isLessThanOrEqualTo(2)
                for (q in answer) assertThat(violated(input, q.kind, q.start, q.end)).describedAs("world $index $d handed out $q: touches a rule of section 20.2").isEmpty()
                for (a in list) for (b in list) if (a !== b) {
                    val gap = maxOf(Duration.between(a.end, b.start), Duration.between(b.end, a.start))
                    assertThat(gap).describedAs("two of one date are at least 30 minutes apart").isGreaterThanOrEqualTo(Duration.ofMinutes(30))
                }
                assertThat(list.take(before.size).map { Triple(it.id, it.kind, it.start to it.end) })
                    .describedAs("a stored one never changes its kind or times").isEqualTo(before.map { Triple(it.id, it.kind, it.start to it.end) })
                for (q in result.handedOut) assertThat(before.any { it == q }).describedAs("a handed out one is the stored one, unchanged").isTrue()
            }
        }
        if (store.values.any { it.size == 2 }) tally.worldsWithTwo++
        return stored
    }

    private fun inputOf(
        truth: Truth, s: Switches, store: Map<LocalDate, List<StoredQuestion>>, answers: List<EnergyMoment>, now: Instant, today: LocalDate, d: LocalDate, ask: Boolean,
        lagMinutes: Long,
    ): QuestionInput {
        val synced = now.minusSeconds(lagMinutes * 60) // the watch has not passed on what happened since
        fun inDay(t: Instant) = LocalDate.ofInstant(t, zone) == d
        val night = { wake: LocalDate -> truth.nights[wake]?.takeIf { it.at <= now }?.value }
        return QuestionInput(
            now = now, today = today, zone = zone, date = d, askForNew = ask, switchOn = s.switchOn, consentCurrent = s.consent, connected = s.connected, medication = s.medication,
            reportPoints = truth.report.filter { inDay(it.at) && it.at <= synced }, ownPoints = truth.own.filter { inDay(it.at) && it.at <= now },
            events = truth.events.filter { inDay(it.start) && it.start.plusSeconds(it.durationSeconds ?: 0) <= now },
            workouts = truth.workouts.filter { it.at <= now }.map { it.value },
            sleepEnd = night(d)?.end,
            nextSleep = night(d.plusDays(1)),
            moments = truth.moments.filter { it.at <= now }.map { it.value } + answers,
            actedDiary = truth.diary.filter { it.at <= now }.map { it.value },
            stored = store[d].orEmpty().toList(),
        )
    }

    @Test
    fun `EB12 over seeded worlds and several reads each the answer holds the predicate and the new questions are the oracle's`() {
        val tally = Tally()
        val started = System.nanoTime()
        var stored = 0
        val worlds = 240
        for (index in 0 until worlds) stored += runWorld(index, tally)
        val seconds = (System.nanoTime() - started) / 1e9
        println(
            "EB12: worlds=$worlds reads=${tally.reads} readsWithNew=${tally.readsWithNew} stored=$stored kinds=${tally.kinds} alone=${tally.alone} runBegin=${tally.runBegin} stale=${tally.stale} " +
                "cap=${tally.cap} apart=${tally.apart} handedOut=${tally.handedOut} answered=${tally.answered} undone=${tally.undone} worldsWithTwo=${tally.worldsWithTwo} seconds=$seconds",
        )
        for (kind in QuestionKind.entries) assertThat(tally.kinds[kind] ?: 0).describedAs("non-vacuity: $kind questions were stored").isGreaterThanOrEqualTo(NON_VACUITY)
        for (rule in Rule.entries) assertThat(tally.alone[rule] ?: 0).describedAs("non-vacuity: $rule alone blocked a found moment").isGreaterThanOrEqualTo(NON_VACUITY)
        assertThat(tally.runBegin).describedAs("non-vacuity: a run that began before the bound").isGreaterThanOrEqualTo(NON_VACUITY)
        assertThat(tally.stale).describedAs("non-vacuity: a moment held back by a stale point").isGreaterThanOrEqualTo(NON_VACUITY)
        assertThat(tally.cap).describedAs("non-vacuity: a moment left because the place is taken").isGreaterThanOrEqualTo(NON_VACUITY)
        assertThat(tally.apart).describedAs("non-vacuity: a moment that is the same moment as another").isGreaterThanOrEqualTo(NON_VACUITY)
        assertThat(tally.worldsWithTwo).describedAs("non-vacuity: worlds with two questions on a date").isGreaterThanOrEqualTo(NON_VACUITY)
        assertThat(tally.handedOut).describedAs("non-vacuity: stored questions are handed out again").isGreaterThanOrEqualTo(NON_VACUITY)
        assertThat(tally.answered).describedAs("non-vacuity: answers").isGreaterThanOrEqualTo(NON_VACUITY)
        assertThat(tally.undone).describedAs("non-vacuity: undone answers").isGreaterThanOrEqualTo(NON_VACUITY)
        assertThat(seconds).describedAs("the property test stays fast").isLessThan(60.0)
    }

    // ------------------------------------------------------------------------------------------------------------------------ liveness and the named cases

    private val fall = curve(QF.today, "08:00" to 52, "14:00" to 52, "14:45" to 43, "16:30" to 43)

    @Test
    fun `EB12 liveness - 52 at 14 00 falling to 43 at 14 45 gives one DOWN with 52 and 43`() {
        val got = EnergyQuestions.open(QF.input(report = fall)).fresh.single()

        assertThat(got.kind).isEqualTo(QuestionKind.DOWN)
        assertThat(got.before to got.after).isEqualTo(52 to 43)
    }

    @Test
    fun `EB12 liveness - a nap of 40 minutes at 13 00 gives one NAP`() {
        assertThat(EnergyQuestions.open(QF.input(events = listOf(event(QF.today, "NAP", "13:00", 40, 5)))).fresh.map { it.kind }).containsExactly(QuestionKind.NAP)
    }

    @Test
    fun `EB12 liveness - a fall over three hours gives one question, not three`() {
        val long = curve(QF.today, "08:00" to 90, "11:00" to 90, "14:00" to 30, "16:30" to 30)

        assertThat(EnergyQuestions.open(QF.input(report = long)).fresh).hasSize(1)
    }

    @Test
    fun `EB12 never - a rise 08 15 to 09 15 while the sleep of that day is not known gives no question`() {
        val rise = curve(QF.today, "08:00" to 30, "08:15" to 30, "09:15" to 40, "16:30" to 40)

        assertThat(EnergyQuestions.open(QF.input(report = rise, sleepEnd = null)).fresh).isEmpty()
    }

    private companion object {
        const val NON_VACUITY = 8
    }
}
