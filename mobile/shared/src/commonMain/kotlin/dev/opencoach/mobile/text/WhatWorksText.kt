package dev.opencoach.mobile.text

import dev.opencoach.mobile.api.DataStatus
import dev.opencoach.mobile.api.EffectMetric
import dev.opencoach.mobile.api.InsightCard
import dev.opencoach.mobile.api.InsightGroup
import dev.opencoach.mobile.api.InsightGroupKey
import dev.opencoach.mobile.api.InsightKind
import dev.opencoach.mobile.api.InsightStrength
import dev.opencoach.mobile.api.InsightsResponse
import dev.opencoach.mobile.api.JournalCard
import dev.opencoach.mobile.api.JournalItem
import dev.opencoach.mobile.api.MetricEffect
import dev.opencoach.mobile.api.PainPattern
import dev.opencoach.mobile.api.PainPatterns
import dev.opencoach.mobile.api.PatternDirection
import dev.opencoach.mobile.api.Valence
import dev.opencoach.mobile.format.formatSigned
import dev.opencoach.mobile.format.formatTypeKey
import dev.opencoach.mobile.format.formatZoneTime
import dev.opencoach.mobile.i18n.EffectKind
import dev.opencoach.mobile.i18n.Lang
import dev.opencoach.mobile.i18n.whatWorks
import kotlin.math.abs

// "Wat werkt" in design v2 as plain models: what each effect card, progress row and body-log row says, built only
// from the /api/insights (ADR 0008, 0010) and /api/home painPatterns (ADR 0009) fields. No Compose here; the UI draws.
// The API gives one aggregate per metric (mean delta, mean z, sampleSize, sameDirection), not the per-session values,
// so a card's strip shows the mean against the band, never invented dots.

/** The filter chips: Alles, Trainingen, Dagboek, Tijdstip. */
enum class EffectFilter { ALL, WORKOUTS, JOURNAL, TIME_OF_DAY }

/** One metric of a card's main group, for the detail table. */
data class MetricLine(val metric: EffectMetric, val label: String, val change: String?, val count: String)

/** One effect card (§7 EffectCard), CLEAR or SMALL. */
data class EffectModel(
    val id: String,
    val kind: EffectKind,
    val filter: EffectFilter,
    /** "Training · Basketbal". */
    val kindLine: String,
    /** The card standing alone, for "Na basketbal · het bewijs". */
    val name: String,
    val metric: EffectMetric,
    /** "Rusthartslag 3,4 bpm hoger". */
    val headline: String,
    /** "de ochtend erna" / "die dag". */
    val whenWords: String,
    /** A second line where the kind has one (RECOVERY: "Na 2 dagen weer normaal."). */
    val note: String?,
    val clear: Boolean,
    /** duidelijk / klein. */
    val sizeWord: String,
    /** ADR 0008 valence as a neutral word; "nog geen duidelijk effect" for SMALL. */
    val valenceWord: String,
    /** "6 keer" / "15 en 14 keer". */
    val countText: String,
    /** "5 van 6 hoger"; null when the API's numbers do not say it (two-group differences). */
    val consistencyText: String?,
    val delta: Double,
    val effectSd: Double,
    /** Half the "geen verschil" band in the metric's own units (0.5 × the margin, ADR 0008 I3). */
    val halfBand: Double,
    /** "+3,4 bpm" / "−5,7 ms" / "+13,5". */
    val signedDelta: String,
    /** The ADR 0008/0010 finding as a sentence, the takeaway above the evidence. */
    val takeaway: String,
    /** "1 sessie weggelaten: …" when overlap excluded sessions. */
    val leftOut: String?,
    val metrics: List<MetricLine>,
    /** What the phone card says as one node (it clears its children): kind, name and finding, the note line it draws, and its meta line. */
    val cardSpoken: String,
    /** What the iPad row says: the same without the note (the row draws none). */
    val rowSpoken: String,
)

/** Not enough data yet (§7 ProgressRow): "Koude douche of ijsbad · Dagboek — 3 van 5". */
data class ProgressModel(val id: String, val filter: EffectFilter, val name: String, val kindWord: String, val have: Int, val of: Int, val countText: String, val a11y: String)

/** A body-log pattern with a direction (ADR 0009 §4): "Linkerknie slechter de dag na basketbal", 4 van 5. */
data class BodyRowModel(val id: String, val filter: EffectFilter, val text: String, val on: Int, val n: Int, val tally: String)

data class BodyLogModel(val rows: List<BodyRowModel>, val quiet: Int, val waiting: List<ProgressModel>, val empty: Boolean)

data class WhatWorksModel(
    val clear: List<EffectModel>,
    val small: List<EffectModel>,
    val waiting: List<ProgressModel>,
    val body: BodyLogModel?,
    val min: Int,
) {
    val isEmpty: Boolean get() = clear.isEmpty() && small.isEmpty() && waiting.isEmpty()

    /** Ranking order for the iPad list: clear first, then small (each already ranked). */
    val ranked: List<EffectModel> get() = clear + small

    fun filtered(filter: EffectFilter): WhatWorksModel = if (filter == EffectFilter.ALL) this else copy(
        clear = clear.filter { it.filter == filter },
        small = small.filter { it.filter == filter },
        waiting = waiting.filter { it.filter == filter },
        body = body?.let { b -> b.copy(rows = b.rows.filter { it.filter == filter }, waiting = b.waiting.filter { it.filter == filter }) },
    )
}

object WhatWorksText {
    /** The ADR 0008 §1 / ADR 0010 fixed margins, used when the API's numbers cannot give the margin back. */
    private val FIXED_MARGIN = mapOf(
        EffectMetric.HRV to 3.0,
        EffectMetric.RESTING_HR to 2.0,
        EffectMetric.SLEEP_SCORE to 2.0,
        EffectMetric.SLEEP_DURATION to 1200.0,
        EffectMetric.BODY_BATTERY_AT_WAKE to 5.0,
        EffectMetric.DAY_STRESS to 3.0,
        EffectMetric.DAY_RECHARGE to 5.0,
    )

    private val SAME_DAY = setOf(EffectMetric.DAY_STRESS, EffectMetric.DAY_RECHARGE)

    /**
     * Half the "geen verschil" band in real units: CLEAR means |mean z| ≥ 0.5, so the band is ±0.5 × the margin. The
     * margin is |delta / effectSd| (mean delta over mean z); with a small effectSd that ratio is too rounded to trust,
     * so the fixed margin of ADR 0008 is used instead.
     */
    fun halfBand(metric: EffectMetric, delta: Double, effectSd: Double): Double {
        val margin = if (abs(effectSd) >= 0.5 && delta != 0.0) abs(delta / effectSd) else FIXED_MARGIN[metric] ?: 1.0
        return margin * 0.5
    }

    /** "+3,4 bpm", "−5,7 ms", "+12 min", "+13,5" (points without a unit, as in the mock). */
    fun signedDelta(metric: EffectMetric, delta: Double, lang: Lang): String = when (metric) {
        EffectMetric.HRV -> "${formatSigned(delta, lang, 1)} ms"
        EffectMetric.RESTING_HR -> "${formatSigned(delta, lang, 1)} bpm"
        EffectMetric.SLEEP_DURATION -> (if (delta > 0) "+" else if (delta < 0) "−" else "") + formatZoneTime(abs(delta), lang)
        else -> formatSigned(delta, lang, 1)
    }

    /** "Rusthartslag 3,4 bpm hoger": the existing metric change, as a sentence start. */
    fun headline(metric: EffectMetric, delta: Double, lang: Lang): String =
        InsightText.metricChange(metric, delta, lang).replaceFirstChar { it.uppercaseChar() }

    fun sizeWord(strength: InsightStrength?, lang: Lang): String =
        if (strength == InsightStrength.CLEAR) lang.whatWorks.sizeClear else lang.whatWorks.sizeSmall

    /** ADR 0008 valence as a neutral word; SMALL or no valence = "nog geen duidelijk effect". */
    fun valenceWord(strength: InsightStrength?, valence: Valence?, lang: Lang): String {
        val w = lang.whatWorks
        if (strength != InsightStrength.CLEAR) return w.valenceNone
        return when (valence) {
            Valence.BETTER -> w.valenceBetter
            Valence.WORSE -> w.valenceWorse
            else -> w.valenceNone
        }
    }

    /** "5 van 6 hoger" from a group's effect, only when that group went the headline's way. */
    fun consistency(effect: MetricEffect?, headlineDelta: Double, lang: Lang): String? {
        val k = effect?.sameDirection ?: return null
        val d = effect.delta ?: return null
        if (effect.sampleSize <= 0 || d == 0.0 || (d > 0) != (headlineDelta > 0)) return null
        return lang.whatWorks.consistency(k, effect.sampleSize, InsightText.directionWord(effect.metric, d, lang))
    }

    private fun MetricEffect?.n(): Int = this?.sampleSize ?: 0

    private fun group(card: InsightCard, key: InsightGroupKey): InsightGroup? = card.groups.firstOrNull { it.key == key }

    private fun effectOf(group: InsightGroup?, metric: EffectMetric): MetricEffect? = group?.effects?.firstOrNull { it.metric == metric }

    private fun kindOf(kind: InsightKind): EffectKind? = when (kind) {
        InsightKind.TYPE -> EffectKind.TRAINING
        InsightKind.RECOVERY -> EffectKind.RECOVERY
        InsightKind.TIME_OF_DAY -> EffectKind.TIME_OF_DAY
        InsightKind.BACK_TO_BACK -> EffectKind.BACK_TO_BACK
        InsightKind.UNKNOWN -> null
    }

    private fun filterOf(kind: EffectKind): EffectFilter = when (kind) {
        EffectKind.TIME_OF_DAY -> EffectFilter.TIME_OF_DAY
        EffectKind.JOURNAL -> EffectFilter.JOURNAL
        else -> EffectFilter.WORKOUTS
    }

    /** What a card is about, standing alone: "Na basketbal", "Basketbal twee dagen achter elkaar", "Herstel na hardlopen". */
    private fun nameOf(card: InsightCard, lang: Lang): String {
        val w = lang.whatWorks
        val type = formatTypeKey(card.typeKey, lang)
        return when (card.kind) {
            InsightKind.TIME_OF_DAY -> w.timeOfDay(type)
            InsightKind.BACK_TO_BACK -> w.backToBack(type)
            InsightKind.RECOVERY -> w.recovery(type)
            else -> w.after(type.lowercase())
        }
    }

    /** After the kind word on a card: "Training · Basketbal", "Tijdstip · Krachttraining 's avonds vs. 's ochtends". */
    private fun shortNameOf(card: InsightCard, lang: Lang): String {
        val type = formatTypeKey(card.typeKey, lang)
        return if (card.kind == InsightKind.TIME_OF_DAY) lang.whatWorks.timeOfDay(type) else type
    }

    /** The main group of a kind: where N and consistency come from. */
    private fun mainGroup(card: InsightCard): InsightGroup? = when (card.kind) {
        InsightKind.TYPE -> group(card, InsightGroupKey.ALL)
        InsightKind.RECOVERY -> group(card, InsightGroupKey.MORNING_1)
        InsightKind.BACK_TO_BACK -> group(card, InsightGroupKey.BACK_TO_BACK)
        InsightKind.TIME_OF_DAY -> group(card, InsightGroupKey.EVENING)
        InsightKind.UNKNOWN -> null
    }

    private fun metricLines(group: InsightGroup?, lang: Lang): List<MetricLine> {
        val w = lang.whatWorks
        return group?.effects.orEmpty().filter { it.metric != EffectMetric.UNKNOWN }.map { e ->
            MetricLine(
                metric = e.metric,
                label = InsightText.metricLabel(e.metric, lang).replaceFirstChar { it.uppercaseChar() },
                change = e.delta?.let { signedDelta(e.metric, it, lang) },
                count = if (e.delta == null) w.tableTooFew else w.tableCount(e.sampleSize),
            )
        }
    }

    /** Units in full, whole words in one pass: " min" also stands at the start of "minuut", so "bpm" was said as "slagen per minutenuut". */
    private fun spoken(text: String, lang: Lang): String {
        val units = lang.whatWorks.spokenUnits
        return Regex("(?:${units.keys.joinToString("|") { Regex.escape(it) }})\\b").replace(text) { units.getValue(it.value) }
    }

    /** An OK insight card as an effect card; null while it waits for data or for a kind the app does not know. */
    fun effect(card: InsightCard, min: Int, lang: Lang): EffectModel? {
        val h = card.headline ?: return null
        if (card.status != DataStatus.OK) return null
        val kind = kindOf(card.kind) ?: return null
        if (h.metric == EffectMetric.UNKNOWN) return null
        val w = lang.whatWorks
        val main = mainGroup(card)
        val count = if (card.kind == InsightKind.TIME_OF_DAY) {
            w.timesTwo(effectOf(group(card, InsightGroupKey.EVENING), h.metric).n(), effectOf(group(card, InsightGroupKey.MORNING), h.metric).n())
        } else {
            w.times(effectOf(main, h.metric)?.sampleSize ?: card.sampleSize)
        }
        // TIME_OF_DAY's headline is a difference of two groups: no group's sameDirection describes it.
        val consistency = if (card.kind == InsightKind.TIME_OF_DAY) null else consistency(effectOf(main, h.metric), h.delta, lang)
        val metricLabel = InsightText.metricLabel(h.metric, lang)
        val note = if (card.kind == InsightKind.RECOVERY) card.recoveredBy?.let { w.recovered(it, metricLabel) } else null
        return build(
            id = card.id, kind = kind, name = nameOf(card, lang), shortName = shortNameOf(card, lang), metric = h.metric, delta = h.delta, effectSd = h.effectSd,
            strength = card.strength, valence = h.valence, whenWords = w.nextMorning, note = note, count = count,
            consistency = consistency, takeaway = InsightText.finding(card, min, lang) ?: headline(h.metric, h.delta, lang),
            leftOut = card.excludedOverlap.takeIf { it > 0 }?.let(w::leftOut), metrics = metricLines(main, lang), lang = lang,
        )
    }

    /** An OK journal card as an effect card (ADR 0010: delta = with − without). */
    fun effect(card: JournalCard, lang: Lang): EffectModel? {
        val h = card.headline ?: return null
        if (card.status != DataStatus.OK || h.metric == EffectMetric.UNKNOWN) return null
        val name = JournalText.itemName(card.item, lang) ?: return null
        val w = lang.whatWorks
        val with = card.groups.firstOrNull { it.key == InsightGroupKey.WITH }
        val withEffect = effectOf(with, h.metric)
        return build(
            id = card.id, kind = EffectKind.JOURNAL, name = w.after(lang.dict.journal.items[card.item]?.inline ?: name), shortName = name, metric = h.metric, delta = h.delta, effectSd = h.effectSd,
            strength = card.strength, valence = h.valence, whenWords = if (h.metric in SAME_DAY) w.sameDay else w.nextMorning,
            note = null, count = w.times(withEffect?.sampleSize?.takeIf { it > 0 } ?: card.sampleSize),
            consistency = consistency(withEffect, h.delta, lang), takeaway = JournalText.finding(card, lang) ?: headline(h.metric, h.delta, lang),
            leftOut = null, metrics = metricLines(with, lang), lang = lang,
        )
    }

    private fun build(
        id: String, kind: EffectKind, name: String, shortName: String, metric: EffectMetric, delta: Double, effectSd: Double, strength: InsightStrength?,
        valence: Valence?, whenWords: String, note: String?, count: String, consistency: String?, takeaway: String, leftOut: String?,
        metrics: List<MetricLine>, lang: Lang,
    ): EffectModel {
        val w = lang.whatWorks
        val headline = headline(metric, delta, lang)
        val valenceWord = valenceWord(strength, valence, lang)
        val lead = "${w.kind(kind)}, $shortName. $headline $whenWords"
        val size = sizeWord(strength, lang).lowercase()
        return EffectModel(
            id = id, kind = kind, filter = filterOf(kind), kindLine = "${w.kind(kind)} · $shortName", name = name, metric = metric,
            headline = headline, whenWords = whenWords, note = note, clear = strength == InsightStrength.CLEAR,
            sizeWord = sizeWord(strength, lang), valenceWord = valenceWord, countText = count, consistencyText = consistency,
            delta = delta, effectSd = effectSd, halfBand = halfBand(metric, delta, effectSd), signedDelta = signedDelta(metric, delta, lang),
            takeaway = takeaway, leftOut = leftOut, metrics = metrics,
            cardSpoken = spoken(w.cardA11y(if (note != null) "$lead. ${note.trimEnd('.')}" else lead, "$size, $valenceWord", count, consistency), lang),
            rowSpoken = spoken(w.cardA11y(lead, "$size, $valenceWord", count, consistency), lang),
        )
    }

    /** A card still waiting for data as a progress row; two-group kinds count the short group. */
    fun progress(card: InsightCard, min: Int, lang: Lang): ProgressModel? {
        if (card.status == DataStatus.OK && card.headline != null) return null
        val kind = kindOf(card.kind) ?: return null
        val name = if (card.kind == InsightKind.TYPE) formatTypeKey(card.typeKey, lang) else nameOf(card, lang)
        return progressOf(card.id, filterOf(kind), name, lang.whatWorks.kind(kind), card.sampleSize, min, lang)
    }

    fun progress(card: JournalCard, min: Int, lang: Lang): ProgressModel? {
        if (card.status == DataStatus.OK && card.headline != null) return null
        val name = JournalText.itemName(card.item, lang) ?: return null
        return progressOf(card.id, EffectFilter.JOURNAL, name, lang.whatWorks.kind(EffectKind.JOURNAL), card.sampleSize, min, lang)
    }

    private fun progressOf(id: String, filter: EffectFilter, name: String, kindWord: String, have: Int, of: Int, lang: Lang): ProgressModel {
        val w = lang.whatWorks
        val capped = have.coerceIn(0, of.coerceAtLeast(0))
        return ProgressModel(id, filter, name, kindWord, capped, of, w.ofN(capped, of), w.progressA11y("$name, $kindWord", capped, of))
    }

    private fun painWhat(p: PainPattern, lang: Lang): String {
        p.journalItem?.takeIf { it != JournalItem.UNKNOWN }?.let { item -> lang.dict.journal.items[item]?.inline?.let { return it } }
        return p.typeKey?.let { formatTypeKey(it, lang).lowercase() } ?: lang.whatWorks.bodyNoWorkout
    }

    /** "Je lichaamslog" (ADR 0009 §4, web lib/painRows.ts): rows with a direction, a count of quiet ones, the rest as progress. */
    fun bodyLog(patterns: PainPatterns, lang: Lang): BodyLogModel {
        val w = lang.whatWorks
        val rows = mutableListOf<BodyRowModel>()
        val waiting = mutableListOf<ProgressModel>()
        var quiet = 0
        patterns.parts.forEach { part ->
            val label = BodyParts.label(part.part, lang)
            part.patterns.forEach { p ->
                val filter = if (p.journalItem != null && p.journalItem != JournalItem.UNKNOWN) EffectFilter.JOURNAL else EffectFilter.WORKOUTS
                val id = "${part.part}:${p.journalItem?.name ?: p.typeKey ?: "none"}"
                val what = painWhat(p, lang)
                when {
                    p.status != DataStatus.OK -> waiting += progressOf(id, filter, w.bodyLabel(label, what), w.bodyKindWord, p.n, patterns.minObservations, lang)
                    p.direction == PatternDirection.WORSE || p.direction == PatternDirection.BETTER -> {
                        val worse = p.direction == PatternDirection.WORSE
                        val on = if (worse) p.worse else p.better
                        rows += BodyRowModel(id, filter, w.bodyRow(label, worse, what, p.tagged > 0), on, p.n, w.ofN(on, p.n))
                    }
                    else -> quiet++
                }
            }
        }
        return BodyLogModel(rows, quiet, waiting.sortedByDescending { it.have }, patterns.parts.isEmpty())
    }

    /**
     * The whole screen: CLEAR cards ranked (the API's order for sessions; journal cards merged in by |effectSd|),
     * SMALL cards, everything waiting for data (most data first), and the body log when the home answered.
     */
    fun build(insights: InsightsResponse, painPatterns: PainPatterns?, lang: Lang): WhatWorksModel {
        val min = insights.minSessions
        val sessionEffects = insights.cards.mapNotNull { effect(it, min, lang) }
        val journalEffects = insights.journal.cards.mapNotNull { effect(it, lang) }
        fun rank(list: List<EffectModel>) = list.sortedByDescending { abs(it.effectSd) }
        val clear = rank(sessionEffects.filter { it.clear } + journalEffects.filter { it.clear })
        val small = rank(sessionEffects.filter { !it.clear } + journalEffects.filter { !it.clear })
        val waiting = (insights.cards.mapNotNull { progress(it, min, lang) } + insights.journal.cards.mapNotNull { progress(it, insights.journal.minDays, lang) })
            .sortedByDescending { it.have }
        return WhatWorksModel(clear, small, waiting, painPatterns?.let { bodyLog(it, lang) }, min)
    }
}
