package dev.opencoach.mobile.text

import dev.opencoach.mobile.api.AdviceKind
import dev.opencoach.mobile.api.AdviceState
import dev.opencoach.mobile.api.DecidedAdvice
import dev.opencoach.mobile.api.AdviceReason
import dev.opencoach.mobile.api.StrengthAdvice
import dev.opencoach.mobile.api.StrengthExercise
import dev.opencoach.mobile.api.StrengthExerciseDetail
import dev.opencoach.mobile.api.StrengthOverview
import dev.opencoach.mobile.api.StrengthSettings
import dev.opencoach.mobile.api.StrengthSettingsInput
import dev.opencoach.mobile.format.CalendarDate
import dev.opencoach.mobile.format.formatDayShort
import dev.opencoach.mobile.format.formatNumber
import dev.opencoach.mobile.i18n.Lang
import dev.opencoach.mobile.i18n.body
import dev.opencoach.mobile.i18n.strength
import dev.opencoach.mobile.i18n.week
import kotlin.math.roundToInt

/** One advice row: what to do, the exercise and the weights, and why. */
data class AdviceModel(val id: String, val head: String, val change: String, val why: String, val spoken: String)

/** One exercise row of the overview. */
data class ExerciseRowModel(val key: String, val label: String, val top: String, val meta: String, val adviceOpen: String?, val spoken: String)

/**
 * A pinned row of Kracht (ADR 0015 K17): name · "geschat max 92 kg" · the best set of the last sessions, oldest first ([recent], one part
 * each so the screen can stack them at an accessibility size) · ›. [spoken] is one label for the row.
 */
data class PinnedRowModel(val key: String, val label: String, val e1rm: String?, val recent: List<String>, val spoken: String)

/** A chart of the progress page: points over the range, x as a 0..1 position on `from`..`to`. */
data class StrengthPoint(val x: Double, val value: Double)

data class StrengthChart(val points: List<StrengthPoint>, val planned: List<StrengthPoint>, val last: Double, val first: Double)

/** Words and geometry for Kracht (ADR 0015 section 6). Structured API fields in; nothing is invented. */
object StrengthText {
    /** "BENCH_PRESS.DUMBBELL_BENCH_PRESS" or its parts: the name wins over the category; unknown codes are humanised. */
    fun label(category: String?, name: String?, lang: Lang): String {
        val t = lang.strength
        name?.let { n -> t.names[n]?.let { return it } }
        category?.let { c -> t.categories[c]?.takeIf { name == null }?.let { return it } }
        val code = name ?: category ?: return ""
        return humanise(code)
    }

    fun label(key: String, lang: Lang): String {
        val category = key.substringBefore('.')
        val name = key.substringAfter('.', "").ifEmpty { null }
        return label(category, name, lang)
    }

    fun label(a: StrengthAdvice, lang: Lang): String = labelOf(a.exerciseKey, a.category, a.exerciseName, lang)
    fun label(e: StrengthExercise, lang: Lang): String = labelOf(e.exerciseKey, e.category, e.exerciseName, lang)
    fun label(d: StrengthExerciseDetail, lang: Lang): String = labelOf(d.exerciseKey, d.category, d.exerciseName, lang)

    private fun labelOf(key: String, category: String?, name: String?, lang: Lang): String =
        if (category == null && name == null) label(key, lang) else label(category, name, lang)

    /** "DUMBBELL_BENCH_PRESS" to "Dumbbell bench press". */
    fun humanise(code: String): String =
        code.replace('_', ' ').trim().lowercase().replaceFirstChar { it.uppercase() }

    /** 18.0 to "18", 17.5 to "17,5", 17.25 to "17,25". */
    fun kg(value: Double?, lang: Lang): String {
        if (value == null) return "–"
        val digits = when {
            value % 1.0 == 0.0 -> 0
            (value * 10) % 1.0 == 0.0 -> 1
            else -> 2
        }
        return formatNumber(value, lang, digits)
    }

    /** A HOLD advice (ADR 0016): the weight stays, and the spot that asks for it is named calmly ("onderrug is gevoelig"). */
    private fun hold(a: StrengthAdvice, lang: Lang): AdviceModel {
        val b = lang.body
        val head = label(a, lang)
        val weight = lang.strength.kg(kg(a.fromKg, lang))
        // ADR 0020 D30: a week hold names the week, not a spot ("Blijf op 30 kg: pas deze week op jezelf"); a PART hold wins.
        val change = if (a.reason == AdviceReason.WEEK_CAREFUL && a.part == null) {
            lang.week.holdCareful(weight)
        } else {
            b.holdChange(weight, a.part?.let { b.sensitive(BodyParts.phrase(it, lang)) })
        }
        val ev = a.evidence
        val last = if (ev.sets > 0 && ev.repHigh > 0) b.holdWhy(ev.sets, ev.repHigh, ev.weightKg?.let { lang.strength.kg(kg(it, lang)) }) else ""
        val why = listOf(last, formatDayShort(a.sessionDate, lang)).filter { it.isNotEmpty() }.joinToString(" · ")
        return AdviceModel(a.id, head, change, why, "$head. $change. $why")
    }

    fun advice(a: StrengthAdvice, lang: Lang): AdviceModel {
        if (a.kind == AdviceKind.HOLD) return hold(a, lang)
        val t = lang.strength
        val head = if (a.kind == AdviceKind.UPDATE_WORKOUT) t.updateWorkout(a.workoutName) else t.addWeight
        val change = t.change(label(a, lang), kg(a.fromKg, lang), kg(a.toKg, lang))
        val date = formatDayShort(a.sessionDate, lang)
        val reason = when {
            a.reason == AdviceReason.LIFTED_HEAVIER -> t.liftedHeavier(kg(a.evidence.weightKg ?: a.toKg, lang), kg(a.fromKg, lang))
            a.evidence.sets > 0 && a.evidence.repHigh > 0 -> t.reached(a.evidence.sets, a.evidence.repHigh)
            else -> ""
        }
        val why = listOf(reason, t.onDate(date)).filter { it.isNotEmpty() }.joinToString(" · ")
        return AdviceModel(a.id, head, change, why, "$head: $change. $why")
    }

    /** The status line of a decided suggestion names the button the app showed (ADR 0015, amendment 2026-12-26); "" when unknown. */
    fun decidedStatus(d: DecidedAdvice, lang: Lang): String {
        val t = lang.strength
        return when (d.decision) {
            AdviceState.DONE -> if (d.advice.kind == AdviceKind.UPDATE_WORKOUT) t.decidedUpdated else t.decidedDone
            AdviceState.DISMISSED -> t.decidedDismissed
            AdviceState.UNKNOWN -> ""
        }
    }

    fun exerciseRow(e: StrengthExercise, lang: Lang): ExerciseRowModel {
        val t = lang.strength
        val label = label(e, lang)
        val top = if (e.topKg == null) t.bodyweight else t.kg(kg(e.topKg, lang))
        val trend = t.trend[e.trend]?.takeIf { e.trend != dev.opencoach.mobile.api.StrengthTrend.NOT_ENOUGH }
        val meta = listOfNotNull(t.sessions(e.sessions), t.lastOn(formatDayShort(e.lastDate, lang)), trend).joinToString(" · ")
        val open = if (e.openAdvice) t.adviceOpen else null
        return ExerciseRowModel(e.exerciseKey, label, top, meta, open, listOfNotNull(label, top, meta, open).joinToString(", "))
    }

    /** K16: the pinned exercises in served order (pin order); a pinned exercise is not repeated under Oefeningen ([unpinned]). */
    fun pinned(o: StrengthOverview): List<StrengthExercise> = o.exercises.filter { it.pinned }
    fun unpinned(o: StrengthOverview): List<StrengthExercise> = o.exercises.filter { !it.pinned }

    /** "geschat max 92 kg", or null when the exercise has no estimate (bodyweight, sets above twelve reps). */
    fun e1rm(kg: Double?, lang: Lang): String? = kg?.let { lang.strength.e1rmValue(kg(it, lang)) }

    /** K17: "18 kg × 12 · 18 kg × 12 · …" as parts (each `{kg} kg × {reps}`, "Eigen gewicht × {reps}" without kg), oldest first. */
    fun recentParts(e: StrengthExercise, lang: Lang): List<String> = e.recent.map { lang.strength.recentSet(it.kg?.let { k -> kg(k, lang) }, it.reps) }

    fun pinnedRow(e: StrengthExercise, lang: Lang): PinnedRowModel {
        val t = lang.strength
        val label = label(e, lang)
        val estimate = e1rm(e.e1rmKg, lang)
        val recent = recentParts(e, lang)
        // Two sentences like the web: "Name, geschat max 96 kg. Laatste 5 trainingen: …." (no capital after a comma).
        val head = listOfNotNull(label, estimate).joinToString(", ")
        val tail = recent.takeIf { it.isNotEmpty() }?.let { if (it.size == 1) t.recentSpokenOne(it.single()) else t.recentSpoken(it.size, it.joinToString(", ")) }
        val spoken = if (tail == null) head else "$head. $tail"
        return PinnedRowModel(e.exerciseKey, label, estimate, recent, spoken)
    }

    /** "Dumbbell bench press 18 → 20 kg en 1 ander voorstel" for the Vandaag door; null without open advice. */
    fun todayPreview(o: StrengthOverview, lang: Lang): String? {
        val first = o.advice.firstOrNull { it.kind != AdviceKind.HOLD } ?: o.advice.firstOrNull() ?: return null
        val t = lang.strength
        val line = if (first.kind == AdviceKind.HOLD) lang.body.heldLine(label(first, lang), t.kg(kg(first.fromKg, lang)))
        else t.change(label(first, lang), kg(first.fromKg, lang), kg(first.toKg, lang))
        return t.todayPreview(line, o.advice.size - 1)
    }

    /**
     * The page's so-what as a v4 lede (head, tail), the same words as the web: "2 oefeningen kunnen zwaarder." + " Pas 1
     * workout aan in Garmin Connect."; with exercises but nothing open "Je gewichten kloppen …"; null when empty.
     */
    fun lede(o: StrengthOverview, lang: Lang): Pair<String, String>? {
        val t = lang.strength
        if (o.advice.isEmpty()) return if (o.exercises.isEmpty()) null else t.ledeNone to ""
        // A held weight (HOLD) is not "kan zwaarder": it only counts when nothing else is open.
        val heavier = o.advice.count { it.kind != AdviceKind.HOLD }
        if (heavier == 0) return lang.body.ledeHold to ""
        val workouts = o.advice.filter { it.kind == AdviceKind.UPDATE_WORKOUT }.mapNotNull { it.workoutName }.toSet().size
        return t.ledeHead(heavier) to t.ledeTail(workouts)
    }

    /** True when the planned line lies under the lifted one in every session (the key then says so). */
    fun plannedSame(d: StrengthExerciseDetail): Boolean =
        d.sessions.any { it.plannedKg != null } && d.sessions.all { it.plannedKg == null || it.plannedKg == it.topKg }

    fun doorPreview(o: StrengthOverview?, lang: Lang): String? {
        o ?: return null
        val t = lang.strength
        // ADR 0048 R24 (#56): the door counts what the Kracht page's lede counts, the advice that is not a HOLD (the web's `heavierAdvice`);
        // only holds is "Geen voorstel open".
        val heavier = o.advice.count { it.kind != AdviceKind.HOLD }
        return when {
            heavier > 0 -> t.doorOpen(heavier)
            o.advice.isNotEmpty() || o.exercises.isNotEmpty() -> t.doorNone
            else -> null
        }
    }

    // ---- Progress charts ----

    /** Position of [date] between the range's [from] and [to]; sessions outside clamp to the ends. */
    private fun position(date: String, from: String, to: String): Double? {
        val d = CalendarDate.parse(date) ?: return null
        val f = CalendarDate.parse(from) ?: return null
        val e = CalendarDate.parse(to) ?: return null
        val span = (e.epochDay - f.epochDay).coerceAtLeast(1)
        return ((d.epochDay - f.epochDay).toDouble() / span).coerceIn(0.0, 1.0)
    }

    /** The first session's date when it falls after the start of the chosen range (#202.1), else null. */
    private fun lateStart(d: StrengthExerciseDetail): String? = d.sessions.minOfOrNull { it.date }?.takeIf { it > d.from }

    /** The top-weight chart (planned kg as a dashed reference); null below 3 sessions with a weight (D26 rule 11). */
    fun topChart(d: StrengthExerciseDetail): StrengthChart? {
        // Ruling §12: the axis starts where the label under it says "Sinds".
        val from = lateStart(d) ?: d.from
        val pts = d.sessions.mapNotNull { s -> s.topKg?.let { kg -> position(s.date, from, d.to)?.let { StrengthPoint(it, kg) } } }
        if (pts.size < MIN_SESSIONS) return null
        val planned = d.sessions.mapNotNull { s -> s.plannedKg?.let { kg -> position(s.date, from, d.to)?.let { StrengthPoint(it, kg) } } }
        return StrengthChart(pts, planned, pts.last().value, pts.first().value)
    }

    fun volumeChart(d: StrengthExerciseDetail): StrengthChart? {
        val from = lateStart(d) ?: d.from
        val pts = d.sessions.mapNotNull { s -> position(s.date, from, d.to)?.let { StrengthPoint(it, s.volumeKg) } }
        if (pts.size < MIN_SESSIONS) return null
        return StrengthChart(pts, emptyList(), pts.last().value, pts.first().value)
    }

    fun volume(kg: Double, lang: Lang): String = formatNumber(kg, lang)

    /**
     * The period under a chart: "Sinds 3 nov" when the first session falls after the start of the chosen range (#202.1), else the range
     * "from – to".
     */
    fun periodLabel(d: StrengthExerciseDetail, lang: Lang): String {
        val first = lateStart(d)
        return if (first != null) lang.strength.sinceDate(formatDayShort(first, lang))
        else "${formatDayShort(d.from, lang)} – ${formatDayShort(d.to, lang)}"
    }

    /** The value at the top-weight line's first point, without "kg" (the end label carries the unit, #202.2); null = no start label. */
    fun startLabel(c: StrengthChart, lang: Lang): String? =
        if (c.points.size < 2 || c.first == c.last) null else kg(c.first, lang)

    fun topTakeaway(c: StrengthChart, lang: Lang): String {
        val t = lang.strength
        return if (c.first == c.last) t.topSteady(kg(c.last, lang)) else t.topTakeaway(kg(c.first, lang), kg(c.last, lang))
    }

    const val MIN_SESSIONS = 3
}

/**
 * The rep-range sheet's values with the ADR 0015 bounds: `1 ≤ repLow ≤ repHigh ≤ 50`, `1 ≤ sets ≤ 10`,
 * `stepKg` in [0.25, 20] in steps of 0.25. Every move stays inside the bounds, so a draft is always valid.
 */
data class StrengthSettingsDraft(val repLow: Int, val repHigh: Int, val sets: Int, val stepKg: Double) {
    fun repLowDown() = if (repLow > MIN_REPS) copy(repLow = repLow - 1) else this
    fun repLowUp() = if (repLow < repHigh) copy(repLow = repLow + 1) else this
    fun repHighDown() = if (repHigh > repLow) copy(repHigh = repHigh - 1) else this
    fun repHighUp() = if (repHigh < MAX_REPS) copy(repHigh = repHigh + 1) else this
    fun setsDown() = if (sets > MIN_SETS) copy(sets = sets - 1) else this
    fun setsUp() = if (sets < MAX_SETS) copy(sets = sets + 1) else this
    fun stepDown() = if (stepKg - STEP > MIN_STEP - EPS) copy(stepKg = stepKg - STEP) else this
    fun stepUp() = if (stepKg + STEP < MAX_STEP + EPS) copy(stepKg = stepKg + STEP) else this

    val canRepLowDown get() = repLow > MIN_REPS
    val canRepLowUp get() = repLow < repHigh
    val canRepHighDown get() = repHigh > repLow
    val canRepHighUp get() = repHigh < MAX_REPS
    val canSetsDown get() = sets > MIN_SETS
    val canSetsUp get() = sets < MAX_SETS
    val canStepDown get() = stepKg - STEP > MIN_STEP - EPS
    val canStepUp get() = stepKg + STEP < MAX_STEP + EPS

    fun input() = StrengthSettingsInput(repLow, repHigh, sets, stepKg)
    fun sameAs(s: StrengthSettings) = repLow == s.repLow && repHigh == s.repHigh && sets == s.sets && stepKg == s.stepKg

    companion object {
        const val MIN_REPS = 1
        const val MAX_REPS = 50
        const val MIN_SETS = 1
        const val MAX_SETS = 10
        const val MIN_STEP = 0.25
        const val MAX_STEP = 20.0
        private const val STEP = 0.25
        private const val EPS = 1e-9

        /** The current settings, snapped into the bounds (the server's values are already valid). */
        fun of(s: StrengthSettings): StrengthSettingsDraft {
            val high = s.repHigh.coerceIn(MIN_REPS, MAX_REPS)
            val step = ((s.stepKg / STEP).roundToInt() * STEP).coerceIn(MIN_STEP, MAX_STEP)
            return StrengthSettingsDraft(s.repLow.coerceIn(MIN_REPS, high), high, s.sets.coerceIn(MIN_SETS, MAX_SETS), step)
        }
    }
}
