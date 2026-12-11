package dev.garmincoach.mobile.text

import dev.garmincoach.mobile.api.BodyKind
import dev.garmincoach.mobile.api.BodySeverity
import dev.garmincoach.mobile.api.DataStatus
import dev.garmincoach.mobile.api.InsightGroupKey
import dev.garmincoach.mobile.api.JournalEntry
import dev.garmincoach.mobile.api.JournalInsights
import dev.garmincoach.mobile.api.JournalItem
import dev.garmincoach.mobile.api.OpenPart
import dev.garmincoach.mobile.api.PainPattern
import dev.garmincoach.mobile.api.PainPatterns
import dev.garmincoach.mobile.api.PatternDirection
import dev.garmincoach.mobile.format.CalendarDate
import dev.garmincoach.mobile.format.formatDayShort
import dev.garmincoach.mobile.format.formatTypeKey
import dev.garmincoach.mobile.format.formatWeekdayShort
import dev.garmincoach.mobile.i18n.Lang
import dev.garmincoach.mobile.i18n.dagboek

/** One journal group (docs/adr/0010-journal-items.json) with its items in catalogue order. */
data class JournalGroup(val key: String, val items: List<JournalItem>)

/**
 * "Hoe vaak": one item, one square per day (oldest first, today last), the logged days in the window ([count]) and the
 * days Wat werkt already counts ([counted], the server's WITH group: a day only counts once its measurements are in).
 * The two differ on purpose (today is logged but not measured yet), so the UI shows "x van min geteld", never "nog n".
 */
data class FrequencyRow(val item: JournalItem, val days: List<Boolean>, val count: Int, val ready: Boolean, val counted: Int)

/** "Wat je lichaamslog laat zien": the finding rows (status OK), the ONE progress line, the flag notes. */
data class PatternSummary(val rows: List<String>, val progress: String?, val flags: List<String>, val empty: Boolean)

/** Sentences of the Dagboek tab (journal + Lichaam), built from the API's codes; every word comes from the dicts. */
object DagboekText {
    val groups: List<JournalGroup> = listOf(
        JournalGroup(
            "RECOVERY_CARE",
            listOf(JournalItem.SPORTS_MASSAGE, JournalItem.SAUNA, JournalItem.STRETCHING, JournalItem.PHYSIO, JournalItem.FOAM_ROLLING, JournalItem.COLD_EXPOSURE),
        ),
        JournalGroup("LIFESTYLE", listOf(JournalItem.ALCOHOL, JournalItem.LATE_CAFFEINE, JournalItem.LATE_MEAL, JournalItem.SCREEN_IN_BED)),
        JournalGroup("STRESS_MOOD", listOf(JournalItem.STRESSFUL_DAY, JournalItem.TRAVEL, JournalItem.ILL)),
    )

    /** The items that may carry body parts (ADR 0010 `bodyParts: true`). */
    val withParts: Set<JournalItem> = setOf(JournalItem.SPORTS_MASSAGE, JournalItem.PHYSIO, JournalItem.FOAM_ROLLING)

    /** "Vandaag · zo 22 nov". */
    fun dayLabel(date: String, yesterday: Boolean, lang: Lang): String {
        val d = "${formatWeekdayShort(date, lang)} ${formatDayShort(date, lang)}"
        return if (yesterday) lang.dagboek.dayYesterday(d) else lang.dagboek.dayToday(d)
    }

    /** The parts in running text: "linkerkuit", "linkerkuit en rechterkuit", "linkerkuit, rechterkuit en 2 meer". */
    fun partsText(parts: List<String>, lang: Lang): String? {
        if (parts.isEmpty()) return null
        val phrases = parts.map { BodyParts.phrase(it, lang) }
        return lang.dagboek.partsList(phrases[0], phrases.getOrNull(1), (phrases.size - 2).coerceAtLeast(0))
    }

    /** Under a logged row: "gelogd 08:10 · kuiten". */
    fun loggedLine(entry: JournalEntry, lang: Lang): String =
        listOfNotNull(lang.dagboek.logged(entry.time), partsText(entry.parts, lang)).joinToString(" · ")

    /**
     * The last [days] days ending at [today] per item that was logged in them, most logged first (catalogue order on a
     * tie). Days come from GET /api/insights `journal.cards[].days` (the WITH dates); `ready` = the card is OK (Wat werkt
     * shows it); `counted` = the WITH group's day count (all time, capped at the minimum).
     */
    fun frequency(journal: JournalInsights, today: String, days: Int = 35): List<FrequencyRow> {
        val end = CalendarDate.parse(today) ?: return emptyList()
        val start = end.plusDays(-(days - 1).toLong())
        return journal.cards.filter { it.item != JournalItem.UNKNOWN }.mapNotNull { card ->
            val logged = card.days.mapNotNull { CalendarDate.parse(it) }.filter { it in start..end }.map { it.epochDay }.toSet()
            if (logged.isEmpty()) return@mapNotNull null
            val squares = (0 until days).map { start.epochDay + it in logged }
            val withDays = card.groups.firstOrNull { it.key == InsightGroupKey.WITH }?.dayCount ?: card.days.size
            FrequencyRow(card.item, squares, logged.size, card.status == DataStatus.OK, withDays.coerceIn(0, journal.minDays.coerceAtLeast(0)))
        }.sortedWith(compareByDescending<FrequencyRow> { it.count }.thenBy { JournalItem.catalogue.indexOf(it.item) })
    }

    private fun known(p: OpenPart) = p.kind != BodyKind.UNKNOWN && p.severity != BodySeverity.UNKNOWN

    /** Under "N plekken gemarkeerd": "Linkerknie pijn · matig, rechterkuit stijf · licht". */
    fun bodySummary(open: List<OpenPart>, lang: Lang): String? {
        val h = lang.dict.home
        val parts = open.filter(::known).mapIndexed { i, p ->
            val name = if (i == 0) BodyParts.label(p.part, lang) else BodyParts.phrase(p.part, lang)
            val trend = p.trend?.let { h.answer[it]?.lowercase() }
            "$name ${trend ?: "${h.kind[p.kind]} · ${h.severity[p.severity]}"}"
        }
        return parts.takeIf { it.isNotEmpty() }?.joinToString(", ")
    }

    /** "stijf · matig · sinds do 19 nov (4 dagen)" / "pijn · matig · sinds vandaag". */
    fun openMeta(p: OpenPart, today: String, lang: Lang): String {
        val h = lang.dict.home
        val t = lang.dagboek
        val since = if (p.since == today) t.sinceToday else {
            val days = CalendarDate.parse(p.since)?.let { s -> CalendarDate.parse(today)?.let { (it.epochDay - s.epochDay + 1).toInt() } }
            t.sinceDays("${formatWeekdayShort(p.since, lang)} ${formatDayShort(p.since, lang)}", days)
        }
        return listOfNotNull(h.kind[p.kind], h.severity[p.severity], since).joinToString(" · ")
    }

    /** "Hoe is je rechterkuit vandaag?". */
    fun followQuestion(part: String, lang: Lang): String = lang.dagboek.followQuestion(BodyParts.phrase(part, lang))

    /** What a pattern follows: a journal item, a workout type, or a day without a workout (frontend lib/painCopy). */
    fun patternWhat(p: PainPattern, lang: Lang): String {
        p.journalItem?.takeIf { it != JournalItem.UNKNOWN }?.let { item -> lang.dict.journal.items[item]?.let { return it.inline } }
        return if (p.typeKey == null) lang.dagboek.noWorkout else formatTypeKey(p.typeKey, lang).lowercase()
    }

    /**
     * The body-log patterns (frontend PatternsSection): findings as rows, everything still waiting as ONE line naming
     * the closest, plus a gentle note per flagged open part. Never a diagnosis; the footer is the UI's.
     */
    fun patterns(patterns: PainPatterns, open: List<OpenPart>, lang: Lang): PatternSummary {
        val t = lang.dagboek
        val items = patterns.parts.flatMap { part -> part.patterns.map { part.part to it } }
        val ready = items.filter { it.second.status == DataStatus.OK }
        val rows = ready.map { (part, p) ->
            val what = patternWhat(p, lang)
            val dayAfter = if (p.tagged == 0) t.dayAfter(what) else t.after(what)
            when (p.direction) {
                PatternDirection.WORSE -> t.rowDirection(BodyParts.label(part, lang), t.worse, dayAfter) + " (${t.ofN(p.worse, p.n)})"
                PatternDirection.BETTER -> t.rowDirection(BodyParts.label(part, lang), t.better, dayAfter) + " (${t.ofN(p.better, p.n)})"
                else -> t.rowQuiet(BodyParts.label(part, lang), what, p.worse, p.n)
            }
        }
        val waiting = items.filter { it.second.status != DataStatus.OK }
        val min = patterns.minObservations
        val progress = if (waiting.isEmpty()) null else {
            val head = t.needData(waiting.size)
            val closest = if (min > 0) waiting.maxByOrNull { it.second.n.toDouble() / min } else null
            if (closest == null) head else t.closest(head, t.labelAfter(BodyParts.phrase(closest.first, lang), patternWhat(closest.second, lang)), closest.second.n, min)
        }
        val flags = open.filter { it.flags.isNotEmpty() }.mapNotNull { o ->
            val words = o.flags.mapNotNull { t.flag[it] }
            if (words.isEmpty()) null else t.flagNote(BodyParts.label(o.part, lang), words.joinToString(", "))
        }
        return PatternSummary(rows, progress, flags, empty = patterns.parts.isEmpty())
    }
}
