package dev.opencoach.mobile.text

import dev.opencoach.mobile.api.Backfill
import dev.opencoach.mobile.api.FunctionsView
import dev.opencoach.mobile.api.GarminMode
import dev.opencoach.mobile.api.OnboardingStep
import dev.opencoach.mobile.api.SyncRun
import dev.opencoach.mobile.i18n.Lang
import dev.opencoach.mobile.i18n.food
import dev.opencoach.mobile.i18n.noGarmin
import dev.opencoach.mobile.i18n.onboarding
import dev.opencoach.mobile.i18n.plan
import dev.opencoach.mobile.api.WeightDirection
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** Which state of the week strip a person sees (ADR 0033 section 4, first match). */
enum class StripKind { NO_KEY, FAILED, PROGRESS, REST, DONE, WAITING }

/** Where the strip is drawn: steps 2-3 of the flow, or Vandaag. */
enum class StripWhere { FLOW, TODAY }

/**
 * One drawn state of the strip: the [line] and the optional [sub] line (both words of ADR 0033 section 12.3), the ticks drawn and how many are
 * filled (from the right, newest first; 0 ticks for the states without), and whether the line is announced politely ([announce]: only
 * `strip.sub.known` and `strip.done`, D94).
 */
data class Strip(val kind: StripKind, val line: String, val sub: String?, val ticks: Int, val filled: Int, val announce: Boolean)

/**
 * What the strip is decided from: the mode, `GET /api/sync/status` (`backfill`, `running`, `lastRun`) and where it is drawn.
 * [neverFetched] (ADR 0048 R22): Vandaag's status has `lastSyncedAt` null AND the sync status has answered (an unanswered read is not "never").
 */
data class StripInput(
    val mode: GarminMode,
    val backfill: Backfill?,
    val running: Boolean,
    val lastRun: SyncRun?,
    val where: StripWhere,
    val neverFetched: Boolean = false,
)

/** The four states of step 1 below the heading (ADR 0033 section 2.3), derived from `GET /api/functions` and the key saved in this flow. */
enum class GarminSub { ASK, KEY, NONE, CONNECTED }

/**
 * Rules and composed words of the onboarding flow (ADR 0033 sections 2-4, 12; design D94). The words are only
 * [dev.opencoach.mobile.i18n.OnboardingDict]'s (and ADR 0021 / 0022 rows the ADR names as reused); this object decides which one applies.
 */
object OnboardingText {
    /** ceil(daysPlanned / 7), never a hard-coded count (D94): 26 at 180 days; at least one. */
    fun tickCount(daysPlanned: Int): Int = max(1, ceil(daysPlanned / 7.0).toInt())

    /**
     * ADR 0033 section 4, first match: PENDING gives `strip.noKey` (flow only, E12; Vandaag keeps its key banner); NONE nothing; a failed run
     * with days missing, not running: `strip.failed`; `daysIn < daysPlanned`: `strip.progress` with the start / learning / known sub line;
     * all days in but not complete: `strip.rest`; complete: `strip.done` (with the short-history sub line under [Backfill.normalNeeds] days
     * with data). Null = no strip.
     */
    fun strip(lang: Lang, i: StripInput): Strip? {
        val o = lang.onboarding
        if (i.mode == GarminMode.NONE) return null
        if (i.mode == GarminMode.PENDING) {
            return if (i.where == StripWhere.FLOW) Strip(StripKind.NO_KEY, o["strip.noKey"], null, 0, 0, false) else null
        }
        // ADR 0048 R22 (amends section 4): on Vandaag, CONNECTED, nothing ever fetched and the first sync not active (sync off, never ran, or the
        // last run failed): a failed last run is `strip.failed` (no ticks without a backfill), anything else `strip.waiting` (no sub line, no ticks).
        if (neverFetchedCase(i)) {
            val failed = i.lastRun?.status == "FAILED" && !i.running
            if (!failed) return Strip(StripKind.WAITING, o["strip.waiting"], null, 0, 0, false)
            val bf = i.backfill
            val ticks = bf?.let { tickCount(it.daysPlanned) } ?: 0
            val filled = bf?.let { min(ticks, max(0, ((it.daysIn.toDouble() / max(1, it.daysPlanned)) * ticks).roundToInt())) } ?: 0
            return Strip(StripKind.FAILED, o["strip.failed"], null, ticks, filled, false)
        }
        val b = i.backfill ?: return null
        val ticks = tickCount(b.daysPlanned)
        val filled = min(ticks, max(0, ((b.daysIn.toDouble() / max(1, b.daysPlanned)) * ticks).roundToInt()))
        if (i.lastRun?.status == "FAILED" && !i.running && b.daysIn < b.daysPlanned) {
            return Strip(StripKind.FAILED, o["strip.failed"], null, ticks, filled, false)
        }
        if (b.daysIn < b.daysPlanned) {
            val line = o.fill("strip.progress", "in" to b.daysIn.toString(), "planned" to b.daysPlanned.toString())
            return when {
                b.daysWithData == 0 -> Strip(StripKind.PROGRESS, line, o["strip.sub.start"], ticks, filled, false)
                b.daysWithData < b.normalNeeds ->
                    Strip(StripKind.PROGRESS, line, o.fill("strip.sub.learning", "need" to b.normalNeeds.toString(), "n" to b.daysWithData.toString()), ticks, filled, false)
                else -> Strip(StripKind.PROGRESS, line, o["strip.sub.known"], ticks, filled, true)
            }
        }
        if (!b.complete) return Strip(StripKind.REST, o["strip.rest"], o["strip.sub.rest"], ticks, filled, false)
        val line = if (b.daysWithData == 1) o["strip.doneOne"] else o.fill("strip.done", "n" to b.daysWithData.toString())
        if (b.daysWithData >= b.normalNeeds) return Strip(StripKind.DONE, line, null, ticks, ticks, true)
        val k = b.normalNeeds - b.daysWithData
        val sub = if (k == 1) o["strip.sub.shortOne"] else o.fill("strip.sub.short", "k" to k.toString())
        return Strip(StripKind.DONE, line, sub, ticks, ticks, true)
    }

    /**
     * Vandaag draws the strip only while the first sync is active, or (done) in the session that saw it finish; the flow draws every
     * CONNECTED state (ADR 0033 section 4).
     */
    fun stripShown(strip: Strip?, i: StripInput, sawDone: Boolean): Boolean {
        strip ?: return false
        if (i.where == StripWhere.FLOW) return true
        if (i.mode != GarminMode.CONNECTED) return false
        if (neverFetchedStrip(strip, i)) return true
        return i.backfill?.active == true || (sawDone && strip.kind == StripKind.DONE)
    }

    /** ADR 0048 R22: the strip on Vandaag is the "nothing was ever fetched" one (`strip.waiting`, or `strip.failed` of a never-fetched day). */
    fun neverFetchedStrip(strip: Strip?, i: StripInput): Boolean =
        strip != null && neverFetchedCase(i) && (strip.kind == StripKind.WAITING || strip.kind == StripKind.FAILED)

    /** Vandaag, CONNECTED, nothing ever fetched, the first sync not active and not complete (a complete one fetched, whatever the status says yet). */
    private fun neverFetchedCase(i: StripInput): Boolean =
        i.where == StripWhere.TODAY && i.mode == GarminMode.CONNECTED && i.neverFetched && i.backfill?.active != true && i.backfill?.complete != true

    /**
     * R22: while that strip shows, Vandaag has one statement about fetching: the strip's. The verdict's own "Nu ophalen" and the Garmin
     * Connect hint (the pending night block) stay away.
     */
    fun stripOwnsFetching(strip: Strip?, i: StripInput, shown: Boolean): Boolean = shown && neverFetchedStrip(strip, i)

    /** Vandaag during the first sync (ADR 0033 section 4): CONNECTED, active, fewer days with data than the normal needs. */
    fun firstSyncHeadline(b: Backfill?, mode: GarminMode): Boolean = mode == GarminMode.CONNECTED && b != null && b.active && b.daysWithData < b.normalNeeds

    /** The coach's note waits (`today.coachReading` in its place): CONNECTED, the first sync active, the coach on. */
    fun coachReading(b: Backfill?, mode: GarminMode, coachOn: Boolean): Boolean = mode == GarminMode.CONNECTED && b?.active == true && coachOn

    // ---- step 1 ----

    /** The sub-state of step 1 (ADR 0033 section 2.3). [savedKey]: the key was accepted in this flow (the view's re-read may still be on its way). */
    fun garminSub(view: FunctionsView, savedKey: Boolean): GarminSub = when {
        savedKey || view.garmin == GarminMode.CONNECTED -> GarminSub.CONNECTED
        view.garminAnswer == "NO" || view.garmin == GarminMode.NONE -> GarminSub.NONE
        view.garminAnswer == "YES" -> GarminSub.KEY
        else -> GarminSub.ASK
    }

    // ---- headings ----

    /** The name in the caption: `garmin.name`, `fn.name` or `coach.name`; null for Welkom. */
    fun stepName(step: OnboardingStep, lang: Lang): String? = when (step.shown) {
        OnboardingStep.GARMIN -> lang.onboarding["garmin.name"]
        OnboardingStep.FUNCTIONS -> lang.onboarding["fn.name"]
        OnboardingStep.COACH -> lang.onboarding["coach.name"]
        else -> null
    }

    /** The h1: `welcome.title`, `garmin.title`, `fn.title` and, for step 3, ADR 0021's `optin.title` (reused unchanged). */
    fun title(step: OnboardingStep, lang: Lang): String = when (step.shown) {
        OnboardingStep.GARMIN -> lang.onboarding["garmin.title"]
        OnboardingStep.FUNCTIONS -> lang.onboarding["fn.title"]
        OnboardingStep.COACH -> lang.plan["optin.title"]
        else -> lang.onboarding["welcome.title"]
    }

    /** "Stap 2 van 3 · Functies"; null for Welkom. The visible caption, hidden from assistive tech (it is part of the heading's label). */
    fun caption(step: OnboardingStep, lang: Lang): String? {
        val n = step.number ?: return null
        val name = stepName(step, lang) ?: return null
        return lang.onboarding.fill("step.caption", "n" to n.toString(), "name" to name)
    }

    /** The heading's spoken label: "Stap 2 van 3, Functies. Wat wil je gebruiken?"; null for Welkom (the title alone is spoken). */
    fun spoken(step: OnboardingStep, lang: Lang): String? {
        val n = step.number ?: return null
        val name = stepName(step, lang) ?: return null
        return lang.onboarding.fill("step.spoken", "n" to n.toString(), "name" to name, "title" to title(step, lang))
    }

    // ---- step 2's preview ----

    /** "Op Vandaag: advies · plan · eten · gewicht · notitie van de coach" with the parts that are on (the advice always). */
    fun todayLine(view: FunctionsView?, lang: Lang): String {
        val o = lang.onboarding
        val parts = buildList {
            add(o["fn.part.advice"])
            if (view?.week?.on != false) add(o["fn.part.plan"])
            if (view?.food?.on != false) add(o["fn.part.food"])
            if (view?.weight?.on != false) add(o["fn.part.weight"])
            if (view?.coach?.on == true) add(o["fn.part.note"])
        }
        return o.fill("fn.today", "parts" to parts.joinToString(" · "))
    }

    /**
     * ADR 0048 R21 (#53): the preview's Gepland row. Today's plan row when the plan store holds a week with a session today (the same text as
     * the Gepland row of Vandaag, [PlanText.plannedToday]); null = no plan row today, and the example (`fn.example`) is drawn instead.
     */
    fun previewPlanned(today: List<dev.opencoach.mobile.api.PlannedWorkout>?, fallbackPlan: Boolean, lang: Lang): String? =
        today?.takeIf { it.isNotEmpty() }?.let { PlanText.plannedToday(it, lang, fallbackPlan) }

    /** One line of the iPad preview: a label, and under it what Vandaag will show; [quiet] = a promise of what comes, drawn in the lighter role. */
    data class PreviewLine(val label: String, val value: String, val quiet: Boolean = false)

    /** #187.2: the Eten line, with the readout's own empty words. */
    fun previewFood(lang: Lang): PreviewLine = PreviewLine(lang.food["food.title"], lang.food["food.row.nothing"])

    /** #187.2: the Gewicht line: the words of an empty weight (with or without Garmin), or the promise when weigh-ins were found. */
    fun previewWeight(view: FunctionsView?, mode: GarminMode, lang: Lang): PreviewLine {
        val label = lang.plan["weight.title"]
        return when {
            view?.weight?.why?.code == "FOUND" -> PreviewLine(label, lang.onboarding["fn.preview.weightFound"], quiet = true)
            mode == GarminMode.CONNECTED -> PreviewLine(label, lang.plan["weight.none"])
            else -> PreviewLine(label, lang.noGarmin["nog.weight.none"])
        }
    }

    /** At an accessibility size the bar becomes a sentence: "Je tabbladen: Vandaag, Coach, Week en Verloop". */
    fun tabsSpoken(labels: List<String>, lang: Lang): String = lang.onboarding.fill("fn.tabs.spoken", "list" to FunctionsText.joinList(labels, lang))

    /** The direction track's three answers (ADR 0022 §10 words, reused). */
    fun directionLabel(d: WeightDirection, lang: Lang): String = lang.food["profile.direction.short.${d.name}"]
}
