package dev.garmincoach.mobile.ui.screens.today

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Text
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import dev.garmincoach.mobile.ui.LocalInitialScroll
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.traversalIndex
import dev.garmincoach.mobile.settings.InMemoryStore
import dev.garmincoach.mobile.settings.TodayPrefs
import dev.garmincoach.mobile.text.FoodText
import dev.garmincoach.mobile.text.OnboardingText
import dev.garmincoach.mobile.text.StripInput
import dev.garmincoach.mobile.text.StripWhere
import dev.garmincoach.mobile.i18n.onboarding
import dev.garmincoach.mobile.ui.screens.onboarding.WeekStrip
import dev.garmincoach.mobile.text.NoGarminText
import dev.garmincoach.mobile.api.GarminMode
import dev.garmincoach.mobile.state.FunctionsStore
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import dev.garmincoach.mobile.api.BodyAnswer
import dev.garmincoach.mobile.api.BodyKind
import dev.garmincoach.mobile.api.NightStatus
import dev.garmincoach.mobile.api.NoteStatus
import dev.garmincoach.mobile.api.Spot
import dev.garmincoach.mobile.api.Status
import dev.garmincoach.mobile.i18n.V4Dict
import dev.garmincoach.mobile.i18n.strength
import dev.garmincoach.mobile.i18n.v3
import dev.garmincoach.mobile.i18n.v4
import dev.garmincoach.mobile.api.PlannedMealItem
import dev.garmincoach.mobile.i18n.dagboek
import dev.garmincoach.mobile.i18n.week
import dev.garmincoach.mobile.settings.JargonCounter
import dev.garmincoach.mobile.state.BodyCoachStore
import dev.garmincoach.mobile.state.CoachStore
import dev.garmincoach.mobile.state.FoodAddStore
import dev.garmincoach.mobile.state.FoodStore
import dev.garmincoach.mobile.state.GarminStore
import dev.garmincoach.mobile.state.PlanStore
import dev.garmincoach.mobile.ui.screens.plan.todayProposal
import dev.garmincoach.mobile.state.LoadState
import dev.garmincoach.mobile.state.StrengthStore
import dev.garmincoach.mobile.state.TodayStore
import dev.garmincoach.mobile.text.AnswerModel
import dev.garmincoach.mobile.text.Domain
import dev.garmincoach.mobile.text.HealCell
import dev.garmincoach.mobile.text.HealingLineModel
import dev.garmincoach.mobile.text.Mark
import dev.garmincoach.mobile.text.PlanText
import dev.garmincoach.mobile.text.FitRow
import dev.garmincoach.mobile.text.StatusText
import dev.garmincoach.mobile.text.StrengthText
import dev.garmincoach.mobile.text.TodayModel
import dev.garmincoach.mobile.api.ApiException
import dev.garmincoach.mobile.text.TrendModel
import dev.garmincoach.mobile.text.WeekRowToday
import dev.garmincoach.mobile.text.VerdictModel
import dev.garmincoach.mobile.text.WhatWorksText
import dev.garmincoach.mobile.text.TodayBlock
import dev.garmincoach.mobile.text.TodayLayout
import dev.garmincoach.mobile.text.TodayTier
import dev.garmincoach.mobile.ui.Loaded
import dev.garmincoach.mobile.ui.LocalBottomClearance
import dev.garmincoach.mobile.ui.LocalInitialDetail
import dev.garmincoach.mobile.ui.LocalLang
import dev.garmincoach.mobile.ui.i18n.redesign
import dev.garmincoach.mobile.ui.LocalNativeNav
import dev.garmincoach.mobile.ui.Page
import dev.garmincoach.mobile.ui.components.ActionKind
import dev.garmincoach.mobile.ui.components.CairnPullBox
import dev.garmincoach.mobile.ui.components.DashedRule
import dev.garmincoach.mobile.ui.components.FitsList
import dev.garmincoach.mobile.ui.components.GcButton
import dev.garmincoach.mobile.ui.components.Metric
import dev.garmincoach.mobile.ui.components.GcButtonRow
import dev.garmincoach.mobile.ui.components.GcSegmented
import dev.garmincoach.mobile.ui.components.ResultLine
import dev.garmincoach.mobile.ui.components.SegmentStyle
import dev.garmincoach.mobile.ui.components.Hairline
import dev.garmincoach.mobile.ui.components.LearningRows
import dev.garmincoach.mobile.ui.components.MarkGlyph
import dev.garmincoach.mobile.ui.components.MiniTrend
import dev.garmincoach.mobile.ui.components.Note
import dev.garmincoach.mobile.ui.components.Panel
import dev.garmincoach.mobile.ui.components.RichText
import dev.garmincoach.mobile.ui.components.RoundIconButton
import dev.garmincoach.mobile.ui.components.StairWord
import dev.garmincoach.mobile.ui.components.dayHero
import dev.garmincoach.mobile.ui.components.UpdatedButton
import dev.garmincoach.mobile.ui.components.drawPendingCircle
import dev.garmincoach.mobile.ui.components.drawSeverity
import dev.garmincoach.mobile.ui.components.gcClickable
import dev.garmincoach.mobile.ui.components.pressable
import dev.garmincoach.mobile.ui.components.toSeverity
import dev.garmincoach.mobile.ui.icons.GcIcons
import dev.garmincoach.mobile.ui.platform.Haptics
import dev.garmincoach.mobile.ui.screens.coach.ExerciseScreen
import dev.garmincoach.mobile.ui.screens.insights.EffectCard
import dev.garmincoach.mobile.ui.screens.journal.SpotPage
import dev.garmincoach.mobile.ui.theme.Gc
import dev.garmincoach.mobile.ui.theme.dayTone
import dev.garmincoach.mobile.ui.theme.domainHue

/** The Herstel cards a `herstel:<metric>` key can bring into view (ADR 0014 S9a): HRV, resting heart rate, Body Battery. */
internal val HERSTEL_FOCUS = setOf("hrv", "rhr", "bb")

/** Where Vandaag drills down to (system.md §2): a domain page, a spot page, or Alle cijfers. Siblings, never nested. */
sealed interface TodaySub {
    data object Root : TodaySub
    data object Numbers : TodaySub
    /** ADR 0020 D28: "Fitter of voorzichtig", opened from Today's week row and the Presteren page door. */
    data object Week : TodaySub
    /** [focus] (ADR 0014 S9a): a Herstel metric card to bring into view once, `hrv` | `rhr` | `bb`; switching domains drops it. */
    data class DomainPage(val domain: dev.garmincoach.mobile.text.Domain, val focus: String? = null) : TodaySub
    data class Spot(val part: String) : TodaySub
    /** One suggested exercise, opened from a spot page (ADR 0016); [part] is empty without a spot (no Gedaan). */
    data class Exercise(val id: String, val part: String) : TodaySub

    companion object {
        /** `-initialDetail cijfers | week | presteren | herstel | slaap | heal:<part>` (debug start, snapshots). */
        fun parse(key: String?): TodaySub = when {
            key == "cijfers" -> Numbers
            key == "week" -> Week
            key == "presteren" -> DomainPage(Domain.PERFORMING)
            key == "herstel" -> DomainPage(Domain.RECOVERY)
            key == "slaap" -> DomainPage(Domain.SLEEP)
            key?.startsWith("herstel:") == true -> DomainPage(Domain.RECOVERY, key.removePrefix("herstel:").takeIf { it in HERSTEL_FOCUS })
            key?.startsWith("heal:") == true -> Spot(key.removePrefix("heal:"))
            key?.startsWith("exercise:") == true -> key.removePrefix("exercise:").let { Exercise(it.substringBefore('|'), it.substringAfter('|', "")) }
            else -> Root
        }

        fun key(s: TodaySub): String = when (s) {
            Root -> ""
            Numbers -> "cijfers"
            Week -> "week"
            is DomainPage -> when (s.domain) {
                Domain.PERFORMING -> "presteren"
                Domain.RECOVERY -> if (s.focus != null) "herstel:${s.focus}" else "herstel"
                Domain.SLEEP -> "slaap"
            }
            is Spot -> "heal:${s.part}"
            is Exercise -> "exercise:${s.id}|${s.part}"
        }
    }
}

/** The key Vandaag registers with the first-sync poll (A5): one entry in the store's set of screens that show the strip. */
internal const val VANDAAG_VIEWER = "vandaag"

/**
 * Vandaag in design v4 (docs/design/v4/system.md §5, mock `final/today.html`): top line (date · "Bijgewerkt 07:12 ↻",
 * settings) → verdict (stair + word · Gereedheid ›, headline + deck in one ink, because) → the answers panel (Presteren ·
 * Herstel with its spots as own rows · Slaap & stress) → Past / Liever niet → Even checken (always open, one track per
 * question, tap = saved) → Bij jou gezien + the door list. Wide (≥ 820 pt content): hero 7 : 4, the boxless ledger,
 * row 3 = Even checken (columns 1–2) and Bij jou gezien + doors (column 3).
 */
@Composable
fun TodayScreen(
    store: TodayStore,
    jargon: JargonCounter,
    onSettings: () -> Unit,
    onOpen: (String) -> Unit,
    regular: Boolean,
    strength: StrengthStore? = null,
    body: BodyCoachStore? = null,
    /** ADR 0021: the Gepland row, proposal cards, the draft door and (Presteren) the weight row. Null = none of them. */
    plan: PlanStore? = null,
    /** ADR 0022: the Eten readout and the planned meal's "Gegeten". Null = none. */
    food: FoodStore? = null,
    /** The add flow: a planned meal without calories opens it on Snel (the store's rule). */
    foodAdd: FoodAddStore? = null,
    /** R13 priority 1: the key's state (the blocked card). Null = never blocked. */
    garmin: GarminStore? = null,
    /** R13 priority 5: the setup steps (the Aan de slag card). Null = none. */
    coach: CoachStore? = null,
    /** ADR 0024 §4.5: the device's memory of the last weight direction and of the disclosure (AppSettings.today). Null = this composition only. */
    prefs: TodayPrefs? = null,
    /** ADR 0033: the Garmin mode. Null = CONNECTED (nothing changes). */
    functions: FunctionsStore? = null,
    /** ADR 0033 section 4 (E61): the first sync's progress (the strip, `today.first`, `today.coachReading`). Null = none of them. */
    firstSync: dev.garmincoach.mobile.state.FirstSyncStore? = null,
    /** A5 (E61): Vandaag is the screen on show (its tab selected, nothing over it); only then does it keep the first-sync poll alive. */
    stripVisible: Boolean = true,
) {
    val lang = LocalLang.current
    val d = lang.dict
    val initial = LocalInitialDetail.current
    var subKey by rememberSaveable { mutableStateOf(TodaySub.key(TodaySub.parse(initial))) }
    val sub = TodaySub.parse(subKey)
    val state by store.status.state.collectAsState()
    val nav = dev.garmincoach.mobile.ui.LocalNativeNav.current
    LaunchedEffect(store) {
        if (nav == null || sub == TodaySub.Root || store.status.state.value is LoadState.Loading) store.reload()
        // A new composition of Vandaag is a new visit (D5) under the Compose chrome; the SwiftUI shell counts its
        // own tab appearances (TodayAppeared in iosMain).
        if (nav == null && sub == TodaySub.Root) store.newVisit()
    }
    val open: (TodaySub) -> Unit = { s -> if (nav != null) nav.navigate("today", TodaySub.key(s)) else subKey = TodaySub.key(s) }
    val back: () -> Unit = { if (nav != null) nav.back() else subKey = "" }

    // D28 states: a failed load says its own line under the eyebrow; "unreachable" stays the app's shared state.
    val failure = (state as? LoadState.Error)?.error
    if (sub == TodaySub.Week && failure != null && failure.kind != ApiException.Kind.NETWORK && failure.status != 502) {
        WeekErrorPage(back)
        return
    }
    Loaded(state, d.v2.loading, d.v2.errorTitle, onRetry = store::reload) { status ->
        when (sub) {
            TodaySub.Root -> TodayRoot(store, status, jargon, regular, onSettings, onOpen, open, strength, plan, food, foodAdd, garmin, coach, prefs, functions, firstSync, stripVisible)
            TodaySub.Numbers -> AllNumbersPage(store, status, back)
            TodaySub.Week -> WeekPage(status, back, open, onOpen)
            is TodaySub.DomainPage -> DomainPageV4(store, status, sub.domain, back, open, onOpen, plan, focus = sub.focus)
            is TodaySub.Spot -> SpotPage(
                store, sub.part, back, body,
                onOpenExercise = { id, part -> if (nav != null) nav.navigate("exercise", "$id|$part") else open(TodaySub.Exercise(id, part)) },
                onOpenStrength = { onOpen("strength") },
            )
            // Under the SwiftUI shell the exercise is its own route (ScreenViewController "exercise"); this is the Compose chrome.
            is TodaySub.Exercise -> if (body != null) {
                ExerciseScreen(body, "${sub.id}|${sub.part}") { subKey = if (sub.part.isEmpty()) "" else TodaySub.key(TodaySub.Spot(sub.part)) }
            }
        }
    }
}


/**
 * The visible content height under which the verdict's deck sentence drops below the fold (R12: it is the first thing to go when
 * space is short). An iPhone 17 shows about 650 pt between the `.inlineLarge` bar and the tab bar; an iPhone SE about 540.
 */
internal val DECK_FOLD = 620.dp

/** redesign.md §7.4 / §9.2 "Today wide ≥ 820": the window width from which Vandaag uses its two columns (iPad portrait is 834). */
internal val TODAY_WIDE = 820.dp

/**
 * Vandaag (redesign R12–R15, docs/redesign.md §8.1): date · verdict · today's plan · Eten | Gewicht · ONE prompt slot above the fold;
 * below it the answers ledger, Past / Liever niet, Bij jou gezien and the doors. Wide (≥ 820 pt): the verdict beside the plan and the
 * readouts, then the prompt slot beside Past / Bij jou gezien / the doors, then the ledger.
 */
@Composable
private fun TodayRoot(
    store: TodayStore,
    status: Status,
    jargon: JargonCounter,
    regular: Boolean,
    onSettings: () -> Unit,
    onOpen: (String) -> Unit,
    open: (TodaySub) -> Unit,
    strength: StrengthStore?,
    plan: PlanStore?,
    food: FoodStore?,
    foodAdd: FoodAddStore?,
    garmin: GarminStore?,
    coach: CoachStore?,
    prefs: TodayPrefs?,
    functions: FunctionsStore?,
    firstSync: dev.garmincoach.mobile.state.FirstSyncStore?,
    stripVisible: Boolean,
) {
    val lang = LocalLang.current
    val v4 = lang.v4
    val device = remember(prefs) { prefs ?: TodayPrefs(InMemoryStore()) }
    // ADR 0033 D92: the mode decides the chrome. NONE: no Garmin parts at all; PENDING: the key banner stays; both: the check-in sits
    // directly under the verdict. A mode that has not answered yet (or failed) is CONNECTED: nothing is hidden.
    val functionsState = functions?.view?.state?.collectAsState()?.value
    // ADR 0033 section 3.3: which parts are switched off (all on until the switches answer, and after any failed read).
    val active by (functions?.active ?: kotlinx.coroutines.flow.MutableStateFlow(dev.garmincoach.mobile.state.ActiveFunctions.ALL_ON)).collectAsState()
    val mode = if (functionsState == null) GarminMode.CONNECTED else NoGarminText.mode(functionsState)
    val noGarmin = mode == GarminMode.NONE
    val checkinFirst = mode == GarminMode.NONE || mode == GarminMode.PENDING
    // The first read of the mode holds the verdict area (a band), so a person without a Garmin never sees a Garmin verdict flash first.
    // A12: a device that last saw CONNECTED draws the verdict at once (as before O3); a changed mode is redrawn when it answers.
    val modeFirstRead = functionsState is LoadState.Loading && !device.lastSawConnected
    LaunchedEffect(functionsState) { if (functionsState is LoadState.Data) device.lastSawConnected = mode == GarminMode.CONNECTED }
    // ADR 0025 A19: "Train zoals gepland." only when today has a planned session (an acceptedToday item that is not skipped).
    val planWeek = (plan?.thisWeek?.state?.collectAsState()?.value as? LoadState.Data)?.value
    val planned = active.week && planWeek?.let { PlanText.hasPlannedSession(it.acceptedToday) } == true
    val baseModel = remember(status, lang, planned, noGarmin) { StatusText.today(status, lang, planned, { jargon.show(it, status.date) }, noGarmin) }
    // ADR 0033 section 4 + E61: during the first sync Vandaag reads the sync status once per load and, while it is active, every five seconds
    // (a failed read backs off); the strip, the headline `today.first` and the coach's waiting line follow it.
    val firstStatus = firstSync?.status?.collectAsState()?.value
    val sawDone = firstSync?.sawDone?.collectAsState()?.value == true
    val backfill = firstStatus?.backfill
    // A5: the store runs ONE poll job for every screen that shows the strip; Vandaag is one of them only while it is on show.
    val pollHere = firstSync != null && stripVisible && mode == GarminMode.CONNECTED
    DisposableEffect(firstSync, pollHere) {
        if (pollHere) firstSync.setVisible(VANDAAG_VIEWER, true)
        onDispose { firstSync?.setVisible(VANDAAG_VIEWER, false) }
    }
    val syncing by store.syncing.collectAsState()
    val visit by store.visit.collectAsState()
    LaunchedEffect(functions, visit) { functions?.view?.reloadIfStale() }
    // ADR 0021 D40: the week (and the weight) is read on appear and on pull; a check-in re-reads it at +3 s and +15 s.
    LaunchedEffect(plan, visit) { plan?.reloadIfStale() }
    // ADR 0022 D54: the Eten readout is read on appear (and again when returning from Eten, which is a new visit), and on pull.
    LaunchedEffect(food, visit) { food?.reloadRowIfStale() }
    // R13: the prompt slot's first and last candidates: the key's state and the setup steps.
    LaunchedEffect(garmin, visit) { garmin?.connection?.reloadIfStale() }
    LaunchedEffect(coach, visit) { coach?.setup?.reloadIfStale(); coach?.profile?.reloadIfStale(); coach?.connection?.reloadIfStale(); coach?.integrations?.reloadIfStale() }
    // ADR 0024 §4.3: "Vertel het de coach" needs a coach that is on and has an available model (the server's own `coach.available`);
    // only a known "off" hides it (unknown while loading shows it).
    val coachOn = (coach?.profile?.state?.collectAsState()?.value as? LoadState.Data)?.value?.enabled
    val coachModel = (coach?.connection?.state?.collectAsState()?.value as? LoadState.Data)?.value?.provider
    val coachAvailable = (coach?.integrations?.state?.collectAsState()?.value as? LoadState.Data)?.value?.coach?.available
    val canAskCoach = coachOn != false && coachModel != "none" && coachAvailable != false
    // ADR 0033 section 4: while the first sync learns, the verdict says so (`today.first`, `today.firstDeck`) in place of the pending words;
    // it gives way to the advice as soon as the status has it (E61). The coach's note waits with `today.coachReading` (a plain line).
    val firstHeadline = OnboardingText.firstSyncHeadline(backfill, mode) && status.verdict.call.status != dev.garmincoach.mobile.api.DataStatus.OK
    val coachReading = OnboardingText.coachReading(backfill, mode, coachOn == true)
    val model = remember(baseModel, firstHeadline, lang) {
        if (!firstHeadline) baseModel else {
            val s1 = lang.onboarding["today.first"]
            val s2 = lang.onboarding["today.firstDeck"]
            // The pending night words, "Nu ophalen" and the Garmin Connect hint give way too (V1): there is nothing to fetch while the first sync runs.
            baseModel.copy(verdict = baseModel.verdict.copy(sentence1 = s1, sentence2 = s2, because = null, becauseTarget = null, becauseSpoken = null, spoken = "$s1 $s2", pending = null))
        }
    }
    val stripInput = StripInput(mode, backfill, firstStatus?.running == true, firstStatus?.lastRun, StripWhere.TODAY)
    val strip = OnboardingText.strip(lang, stripInput)
    val showStrip = OnboardingText.stripShown(strip, stripInput, sawDone)
    // Kracht (ADR 0015 section 6): one door when advice is open, first among the doors; re-read on a visit unless it is fresh.
    LaunchedEffect(strength, visit) { strength?.overview?.reloadIfStale() }
    val advice = (strength?.overview?.state?.collectAsState()?.value as? LoadState.Data)?.value
    // D78: "Alle cijfers en de methode" sits behind the disclosure with the answers; the other doors stay visible.
    val numbersDoor = TodayDoor(model.door, model.doorPreview) { open(TodaySub.Numbers) }
    val doors = listOfNotNull(
        advice?.takeIf { it.advice.isNotEmpty() }?.let { o -> TodayDoor(lang.strength.todayTitle(o.advice.size), StrengthText.todayPreview(o, lang)) { onOpen("strength") } },
        // A3: "Fitter of voorzichtig" reads the Garmin weeks; NONE has none (ADR 0033 §5.1: no doors to Garmin parts).
        if (noGarmin) null else TodayDoor(lang.week.pageTitle, null) { open(TodaySub.Week) },
        // A5: Dagboek stays reachable when the check-in is not on screen (blocked, collapsed under another prompt).
        TodayDoor(lang.dict.common.nav.journal, null) { onOpen("journal") },
    )
    // NONE has no key banner (D92 C1: there is no key to ask for). A1: PENDING keeps it ABOVE the verdict (E12), never instead of it;
    // only a CONNECTED key error (its data exists, ADR 0033 §1) still takes the verdict's place, as before.
    val blockedByKey = blockedKey(garmin)
    val banner = if (mode == GarminMode.PENDING) blockedByKey else null
    val blocked = if (checkinFirst) null else blockedByKey
    val reason = (garmin?.connection?.state?.collectAsState()?.value as? LoadState.Data)?.value?.rejectedReason
    // E37: the "Training, herstel en slaap" disclosure needs Garmin answers: absent for NONE and for every CHECKIN call.
    val disclosure = !noGarmin && !StatusText.isCheckin(status)
    // The planned meal eaten on this visit: its row becomes the result line with "Aanpassen" (R15).
    val eaten = remember(visit) { mutableStateOf<PlannedMealItem?>(null) }
    // D5: the check-in collapses when it was complete before this visit started; "Wijzig" opens it again.
    val doneAtStart = remember(visit, status.date) { model.strip.done }
    val checkExpanded = remember(visit, status.date) { mutableStateOf(false) }
    // ADR 0024 §4.3: while the check-in holds the slot it is a compact card until "Zelf invullen" expands it in place (it stays expanded
    // for the visit, so a finished check-in shows its "✓ Meegenomen" line and collapses on the next visit as before; "Wijzig" opens it at once).
    val selfFill = remember(visit, status.date) { mutableStateOf(false) }
    val checkinOpen = !doneAtStart || checkExpanded.value
    // Without a Garmin the energy track is the first read: no compact card with "Vertel het de coach" in front of it (D92).
    val checkinCompact = checkinOpen && !checkExpanded.value && !selfFill.value && !model.strip.done && !checkinFirst
    // R13: proposal → Sunday draft → Aan de slag, once the check-in has collapsed.
    // D6 (ADR 0024 §4.1): while the verdict shows its pending "Nu ophalen", the card's action is Secondary.
    val quiet = blocked == null && model.verdict.pending != null
    // E40: for mode ≠ CONNECTED the next-step card sits after the check-in (which stays the first read), also while it is open.
    val next = if (checkinOpen && !checkinFirst) null else (
        // Weekplan off: no proposal and no draft door (the setup card, a different thing, stays).
        (if (active.week) plan?.let { todayProposal(it, { onOpen("week") }, { onOpen("coach") }, Modifier.testTag(TodayTags.PROMPT)) } ?: draftCard(plan, onOpen, quiet) else null)
            ?: setupCard(coach, onOpen, quiet)
        )
    // Step-C1 review nit: during the key's first read the verdict area is held (a band), so a blocked card never replaces a verdict
    // that was already drawn ("nothing above jumps").
    val keyFirstRead = modeFirstRead || (garmin != null && garmin.connection.state.collectAsState().value is LoadState.Loading)
    val bottom = LocalBottomClearance.current
    val density = LocalDensity.current
    val ax = Gc.a11y.accessibilitySize
    val scroll = rememberScrollState(LocalInitialScroll.current)
    // ADR 0027 §6: Vandaag never jumps while the person reads. A note that arrives (or goes) while the page is scrolled down is
    // taken on the next arrival at the top; the card is only inserted or removed when the page is at the top.
    val noteState = store.note.state.collectAsState().value
    val readyNote = (noteState as? LoadState.Data)?.value?.takeIf { it.status == NoteStatus.READY }
    // The text and the time it was written travel together, so the eyebrow's time never belongs to another note than the text shown.
    val noteText = readyNote?.text?.let { it to readyNote.writtenAt }
    var shownNote by remember(store) { mutableStateOf(noteText) }
    // Keyed on the load state, not the text: a load that answers the same text still counts as "the next load".
    LaunchedEffect(noteState) { if (scroll.value == 0) shownNote = noteText }
    // ADR 0024 §4.5 (D78): the order follows the weight direction the person chose (LOSE/GAIN = goal order). Until the profile has
    // answered the page uses the direction this device last saw (none yet = day order), so nothing jumps when it loads late; a changed
    // direction is applied only at the top of the page, like the note.
    val profile = (coach?.profile?.state?.collectAsState()?.value as? LoadState.Data)?.value
    val liveDirection = if (profile != null) FoodText.profileDirection(profile) else device.direction
    val latestDirection by rememberUpdatedState(liveDirection)
    var shownDirection by remember { mutableStateOf(liveDirection) }
    LaunchedEffect(profile) { if (profile != null) device.rememberDirection(liveDirection) }
    LaunchedEffect(liveDirection) { if (scroll.value == 0) shownDirection = liveDirection }
    LaunchedEffect(scroll) { snapshotFlow { scroll.value == 0 }.collect { atTop -> if (atTop) shownDirection = latestDirection } }
    val goalOrder = TodayGoal.goalOrder(shownDirection)
    var moreOpen by remember { mutableStateOf(device.moreOpen) }
    val toggleMore = { moreOpen = !moreOpen; device.moreOpen = moreOpen }
    // ADR 0027 §2, §6: the note is read again on a visit (when stale) and on pull, not after a check-in (store.reread never reads it).
    LaunchedEffect(store, visit) { store.note.reloadIfStale() }
    CairnPullBox(
        refreshing = syncing, onRefresh = { store.fetchNow(); store.note.reload(); plan?.thisWeek?.reload(); plan?.weight?.reload(); food?.reloadRow() },
        fetchingLabel = v4.fetching, enabled = !noGarmin,
    ) {
        var container by remember { mutableStateOf<LayoutCoordinates?>(null) }
        BoxWithConstraints(Modifier.fillMaxSize().onGloballyPositioned { container = it }) {
            // R12: below this the deck sentence is moved under the prompt slot, so the four answers stay above the tab bar.
            val short = maxHeight - bottom < DECK_FOLD
            // ADR 0024 §4.1 (step-C1 review): while the check-in holds the slot its energy track must end 8 pt above the tab bar.
            // Measured, not guessed: when the track ends lower, drop the deck sentence (fit 1), then the readout charts and the wide
            // gaps (fit 2), then compact (fit 3: the readouts keep their values but not their lines, and the spacing above the track
            // tightens; measured on the iPhone SE, whose floating tab bar starts at 584 of 667). Only up within a visit and a window
            // height (content that loads late only grows), and only at the top of the page (a scrolled page says nothing).
            // Each step changes the layout, so the track is measured again after it (a short screen starts at step 2).
            var fit by remember(visit, maxHeight) { mutableStateOf(if (short) 2 else 0) }
            val level = fit
            val compact = level >= 3
            // The tab bar's top is `bottom - 16` above the viewport's foot (the clearance is the bar + 16); the track ends 8 pt above it.
            val limitPx = with(density) { (maxHeight - bottom + 8.dp).toPx() }
            val onTrack: (LayoutCoordinates) -> Unit = { track ->
                val box = container
                // Not at an accessibility size: there the answers may scroll (only their order is pinned) and nothing is dropped.
                if (!ax && box != null && box.isAttached && track.isAttached && scroll.value == 0 && fit < 3) {
                    val end = box.localPositionOf(track, Offset.Zero).y + track.size.height
                    if (end > limitPx) fit += 1
                }
            }
            Page(maxWidth = 1240.dp, scroll = scroll, top = if (compact) 0.dp else Gc.spacing.s12) {
                // V5-2 §14: the tier follows the CONTENT column (after the gutters), not the window: an iPad in portrait is ONE column
                // capped at 720 pt; two columns from 860 pt of content.
                BoxWithConstraints {
                    val tier = TodayLayout.tier(maxWidth.value)
                    val wide = tier == TodayTier.WIDE
                    val wideType = tier != TodayTier.PHONE
                    // D92: on a phone-sized column the because line and `nog.honest` stay with the verdict when the check-in sits right
                    // under it (checkinFirst); the why card then holds Past / Liever niet only.
                    val whyInHero = checkinFirst && !wide
                    val verdict: @Composable () -> Unit = {
                        if (blocked != null) BlockedKeyCard(blocked, reason, onOpen)
                        else if (keyFirstRead) Box(Modifier.fillMaxWidth().height(112.dp).background(Gc.colors.surface2, Gc.shapes.inner))
                        else Column {
                            // D6 (o3-fixes-2 A5): above a verdict the banner's "Instellen" is Secondary; the screen keeps one Primary.
                            if (banner != null) BlockedKeyCard(banner, reason, onOpen, Modifier.padding(bottom = 16.dp), actionKind = ActionKind.Secondary)
                            VerdictHeader(model.verdict, store, onReadiness = { open(TodaySub.Numbers) }, onBecause = { open(TodaySub.parse(it)) }, deck = wideType || level < 1, wideType = wideType, compact = compact)
                            if (whyInHero) VerdictDetails(model.verdict, { open(TodaySub.parse(it)) }, because = true)
                        }
                    }
                    val planBlock: @Composable (Modifier) -> Unit = { m -> if (blocked == null && active.week) PlanBlock(plan, if (active.food) food else null, foodAdd, eaten, onOpen, m) }
                    // ADR 0024 §4.2 + V5-2 §13.1: the coach's door is the LAST ROW of the Even checken card (every state of it).
                    val askRow: @Composable () -> Unit = { CoachLine(onOpen) }
                    val slot: @Composable (Modifier) -> Unit = { m ->
                        Column(m.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            if (checkinCompact) {
                                CheckInCompact(
                                    status, model, canAskCoach, onAsk = { onOpen(COACH_CHECKIN) }, onSelf = { selfFill.value = true },
                                    modifier = Modifier.testTag(TodayTags.PROMPT), onPrimary = if (wide) null else onTrack, ask = askRow,
                                )
                            } else if (checkinOpen) {
                                CheckInPanel(
                                    model, status, store, rail = wide, open = open, onOpen = onOpen, collapsed = false, onExpand = {},
                                    modifier = Modifier.testTag(TodayTags.PROMPT), onTrack = if (wide) null else onTrack, compact = compact, ask = askRow,
                                )
                                if (checkinFirst) next?.invoke()
                            } else if (checkinFirst) {
                                // E40: the answered check-in first, then the next-step card.
                                CheckInPanel(
                                    model, status, store, rail = false, open = open, onOpen = onOpen, collapsed = true, onExpand = { checkExpanded.value = true },
                                    modifier = Modifier.testTag(TodayTags.PROMPT), ask = askRow,
                                )
                                next?.invoke()
                            } else {
                                next?.invoke()
                                // The answered check-in: one line directly under the slot, with Wijzig and both Dagboek links.
                                CheckInPanel(
                                    model, status, store, rail = false, open = open, onOpen = onOpen, collapsed = true, onExpand = { checkExpanded.value = true },
                                    modifier = if (next == null) Modifier.testTag(TodayTags.PROMPT) else Modifier, ask = askRow,
                                )
                            }
                        }
                    }
                    Column {
                        // Redesign R2: under the SwiftUI shell the toolbar has Instellingen; the circle is only the Compose chrome's (phone).
                        // Design pass S10: no settings circle, also not in the Compose chrome (the snapshot host; Instellingen is the toolbar's).
                        TopLine(model.verdict, syncing, store::fetchNow, compact, plain = noGarmin || firstHeadline)
                        // ADR 0033 section 4: the first sync's strip under the top line, only while it runs (or "Alles binnen" in the session that saw it end).
                        if (showStrip && strip != null && firstSync != null) {
                            val retrying by firstSync.retrying.collectAsState()
                            val retryNote by firstSync.retryNote.collectAsState()
                            // V4: a rejected or expired key is why the sync failed; the strip says so and "Koppelen" opens the key form (as the blocked card does).
                            val keyConn = (garmin?.connection?.state?.collectAsState()?.value as? LoadState.Data)?.value?.takeIf { !it.managedByEnvironment }?.state
                            WeekStrip(
                                strip, Modifier.padding(bottom = 12.dp), retrying = retrying, note = retryNote, onRetry = firstSync::retry,
                                onConnect = { onOpen("settings:garmin-key") }, keyState = keyConn,
                            )
                        }
                        // On a short screen the gaps tighten and the readouts' charts go too (after the deck), so the answers fit.
                        val gap = if (compact) 4.dp else if (level >= 2) 8.dp else 12.dp
                        val readouts: @Composable (Modifier) -> Unit = { m -> Readouts(food, plan, onOpen, m, charts = level < 2, lines = !compact, direction = shownDirection, active = active) }
                        // ADR 0027 §6: the coach's note, only while READY (a failed or empty read draws nothing); its eyebrow carries the time it was
                        // written (V5-2 §15.6). The first sync: the coach reads himself in, a plain line (not the note card, D94).
                        val noteBlock: @Composable (Modifier) -> Unit = { m ->
                            if (coachReading) {
                                Text(
                                    lang.onboarding["today.coachReading"], style = Gc.type.subheadRegular, color = Gc.colors.ink2,
                                    modifier = m.testTag(TodayTags.COACH_READING),
                                )
                            } else shownNote?.let { (text, writtenAt) -> CoachNoteCard(text, writtenAt, { onOpen("coach:focus") }, m) }
                        }
                        val whyModel = if (whyInHero) model.verdict.copy(because = null, becauseTarget = null, becauseSpoken = null, honest = null, known = null, learningRows = emptyList(), note = null) else model.verdict
                        val whyFits = if (model.verdict.pending == null) model.verdict.fits else emptyList()
                        // D78: the answers, Bij jou gezien and "Alle cijfers" sit behind one disclosure, the last row of the doors card, closed by default.
                        // D92: no disclosure without a Garmin (everything in it needs one; no disclosure without content, D50); E37: and under every
                        // CHECKIN call, PENDING included.
                        val doorsBlock: @Composable (Modifier) -> Unit = { m ->
                            MoreDisclosure(moreOpen, toggleMore, m, doors = doors, disclosure = disclosure) {
                                // The answers heading is visually hidden but kept for VoiceOver; it takes no room, so the opened answers card sits one
                                // block gap (12) under the doors card (the body's own top padding), not 12 + 1 + 12 + 14.
                                Column {
                                    Text(
                                        lang.v3.answersHeading, style = Gc.type.caption, color = Gc.colors.bg,
                                        modifier = Modifier.layout { m, c -> val p = m.measure(c); layout(0, 0) { p.place(0, 0) } }.semantics { heading() },
                                    )
                                    AnswersPhone(model, open)
                                }
                                SeenForYou(status, onOpen)
                                TodayDoors(listOf(numbersDoor))
                            }
                        }
                        val block: @Composable (TodayBlock, Modifier) -> Unit = { b, m ->
                            when (b) {
                                TodayBlock.HERO -> Box(m) { verdict() }
                                TodayBlock.TILES -> readouts(m)
                                TodayBlock.PLAN -> planBlock(m)
                                TodayBlock.CHECKIN -> {
                                    slot(m)
                                    // R12: on a short screen the deck sentence is the first to drop below the fold; it is not lost.
                                    if (!wideType && level >= 1 && blocked == null && model.verdict.sentence1 != null) {
                                        Text(model.verdict.sentence2, style = Gc.type.verdictAct, color = Gc.colors.ink, modifier = Modifier.padding(top = 24.dp).semantics { hideFromAccessibility() })
                                    }
                                }
                                TodayBlock.NOTE -> noteBlock(m)
                                TodayBlock.WHY -> if (blocked == null) WhyCard(whyModel, whyFits, { open(TodaySub.parse(it)) }, because = !whyInHero, modifier = m)
                                TodayBlock.BODY -> OpenSpots(model.healing, open, { onOpen(SPOT_ADD) }, m)
                                TodayBlock.DOORS -> doorsBlock(m)
                            }
                        }
                        if (wide) {
                            // §14: left hero, why, plan, Even checken; right note, tiles, Je lijf, doors. Each column is a traversal group, the left
                            // one first, so the spoken order is the visual one (the whole left column before the right).
                            val (left, right) = TodayLayout.wide(checkinFirst)
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                                Column(Modifier.weight(1f).semantics { isTraversalGroup = true; traversalIndex = 0f }) {
                                    left.forEachIndexed { i, b -> block(b, if (i == 0) Modifier else Modifier.padding(top = gap)) }
                                }
                                Column(Modifier.weight(1f).semantics { isTraversalGroup = true; traversalIndex = 1f }) {
                                    right.forEachIndexed { i, b -> block(b, if (i == 0) Modifier else Modifier.padding(top = gap)) }
                                }
                            }
                        } else {
                            // The phone and the capped column (§13.1): the order is `TodayLayout.column`; a block that draws nothing leaves no gap.
                            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
                                Column(Modifier.then(if (tier == TodayTier.COLUMN) Modifier.widthIn(max = TodayLayout.COLUMN_MAX.dp) else Modifier).fillMaxWidth()) {
                                    TodayLayout.column(goalOrder, checkinFirst).forEachIndexed { i, b -> block(b, if (i == 0) Modifier else Modifier.padding(top = gap)) }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/** "Zondag 22 november · Bijgewerkt 07:12 ↻" (D16). */
@Composable
private fun TopLine(v: VerdictModel, syncing: Boolean, onFetch: () -> Unit, compact: Boolean = false, plain: Boolean = false) {
    Row(Modifier.fillMaxWidth().padding(bottom = if (compact) 0.dp else 6.dp).testTag(TodayTags.DATE), verticalAlignment = Alignment.CenterVertically) {
        // ADR 0033 D92: "{date} · Zonder Garmin", no "Bijgewerkt ↻" button: there is nothing to fetch.
        if (plain) {
            Text(
                buildAnnotatedString {
                    withStyle(SpanStyle(fontWeight = FontWeight(600), color = Gc.colors.ink)) { append(v.topBold) }
                    append(v.topRest)
                },
                style = Gc.type.subhead, color = Gc.colors.ink2,
                modifier = Modifier.weight(1f).heightIn(min = 44.dp).semantics { contentDescription = v.topBold + v.topRest },
            )
        } else Box(Modifier.weight(1f)) { UpdatedButton(v.topRest, syncing, onFetch, lead = v.topBold) }
    }
}

/**
 * The verdict (v4 §3): stair + word · Gereedheid N › → headline (760 wdth 86) + deck (440), one ink → because. [deck] = false leaves
 * the deck sentence out of the headline (a short screen: R12 moves it below the fold); the spoken sentence keeps it.
 */
@Composable
private fun VerdictHeader(
    v: VerdictModel, store: TodayStore, onReadiness: () -> Unit, onBecause: (String) -> Unit,
    deck: Boolean = true, wideType: Boolean = true, compact: Boolean = false,
) {
    val c = Gc.colors
    // v5 §4: the readiness call (the stair step, StatusText.stepOf) colours the hero; no call = the same panel (padding, radius) in `surface`,
    // so nothing shifts when the call arrives (lead ruling 2026-12-07).
    val tone = c.dayTone(v.stair.step)
    val ink = tone?.ink ?: c.ink
    val ink2 = tone?.ink2 ?: c.ink2
    Column {
    Column(Modifier.testTag(TodayTags.HERO).dayHero(tone?.fill ?: c.surface, wide = wideType, tight = compact)) {
        // At an accessibility size "Gereedheid 66 ›" drops under the stair word (side by side it broke inside the word).
        val stairRow: @Composable (@Composable () -> Unit) -> Unit = { body ->
            if (Gc.a11y.accessibilitySize) Column(Modifier.fillMaxWidth()) { body() }
            else Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) { body() }
        }
        stairRow {
            Box(Modifier.testTag(TodayTags.STAIR)) { StairWord(v.stair.step, v.stair.word, v.stair.a11y, tone = tone) }
            // A2: no Gereedheid row under a CHECKIN call (there is no Garmin readiness to follow).
            if (v.readinessShown) Row(
                Modifier.heightIn(min = 44.dp).gcClickable(enabled = v.readinessKnown, onClick = onReadiness)
                    .semantics(mergeDescendants = true) { contentDescription = "${v.readinessLabel} ${v.readinessValue}" },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    buildAnnotatedString {
                        append("${v.readinessLabel} ")
                        withStyle(SpanStyle(fontWeight = FontWeight(640), color = ink)) { append(v.readinessValue) }
                    },
                    style = Gc.type.subhead,
                    color = ink2,
                )
                if (v.readinessKnown) Text(" ›", style = Gc.type.subhead, color = if (tone != null) ink2 else c.ink3)
            }
        }
        // One spoken sentence for the whole verdict (§11): the h1 carries it; its visible text is hidden from VoiceOver.
        // v5 §7, the fold's last step: the verdict goes 33 / 35 to 32 / 34 (the same ratio at a scaled size).
        val verdictStyle = Gc.type.verdict.let { s -> if (compact) s.copy(fontSize = s.fontSize * (32f / 33f), lineHeight = s.lineHeight * (34f / 35f)) else s }
        val deckStyle = Gc.type.verdictAct
        val body: @Composable () -> Unit = {
        Entrance(store) { m ->
            Text(
                buildAnnotatedString {
                    val s1 = v.sentence1
                    if (s1 != null) withStyle(verdictStyle.toSpanStyle()) { append(if (deck) s1 + "\n" else s1) }
                    if (deck || s1 == null) withStyle(deckStyle.toSpanStyle()) { append(v.sentence2) }
                },
                style = verdictStyle.copy(lineBreak = LineBreak.Heading),
                color = ink,
                modifier = m.padding(top = if (compact) 0.dp else 6.dp).semantics { heading(); contentDescription = v.spoken },
            )
        }
        v.pending?.let { p ->
            val syncing by store.syncing.collectAsState()
            Column(Modifier.padding(top = 10.dp)) {
                // Without a usual arrival time (too few nights yet) the "…rond {time}." sentence has no end: the web's no-time
                // sentence stands in (ADR 0024 §6 today.nightNoTime, the web's because.pendingNoTime).
                val noTime = LocalLang.current.redesign["today.nightNoTime"]
                Text(
                    buildAnnotatedString {
                        if (p.time != null) {
                            append(p.lead.trimEnd() + " ")
                            withStyle(SpanStyle(fontWeight = FontWeight(640), color = c.ink)) { append(p.time) }
                            append(".")
                        } else {
                            append(noTime)
                        }
                    },
                    style = Gc.type.body,
                    color = c.ink2,
                    modifier = Modifier.testTag(TodayTags.NIGHT_PENDING),
                )
                // PENDING: Nu ophalen is the one ink button of the screen (D6).
                Row(Modifier.padding(top = 10.dp, bottom = 8.dp)) {
                    GcButton(p.fetch, store::fetchNow, kind = ActionKind.Primary, busy = syncing, spoken = if (syncing) p.fetching else null)
                }
                Text(p.hint, style = Gc.type.subheadRegular, color = c.ink2)
            }
        }
        }
        // V5-2 §13.1: the hero is the verdict alone; "Vooral door", Past / Liever niet and the notes live in the why card (WhyCard).
        // A Column, never a Box: body() emits the headline and the pending block, and a Box drew them on top of each other.
        Column(Modifier.testTag(TodayTags.HERO_VERDICT)) { body() }
    }
    }
}

/**
 * V5-2 §13.1 row 7 (the web's why card): "Vooral door" (a link to the first mover's page), the honest foot line, "Bekend", the learning
 * rows and the rest note, then Past / Liever niet, in one `surface` card with the same grammar as the others. Absent without content.
 */
@Composable
private fun WhyCard(v: VerdictModel, fits: List<FitRow>, onBecause: (String) -> Unit, because: Boolean, modifier: Modifier = Modifier) {
    val has = (because && v.because != null) || v.honest != null || v.known != null || v.learningRows.isNotEmpty() || v.note != null || fits.isNotEmpty()
    if (!has) return
    Panel(modifier.testTag(TodayTags.WHY)) {
        VerdictDetails(v, onBecause, because = because, first = true)
        if (fits.isNotEmpty()) FitsList(fits, Modifier.padding(top = if (v.because != null || v.honest != null || v.known != null || v.learningRows.isNotEmpty() || v.note != null) 14.dp else 0.dp))
    }
}

/**
 * The because line (ADR 0014 S9a). With a target it is ONE link to the first mover's page: the plain line + " ›" in ink3, a 44 pt
 * target, spoken as the line plus "Opent {page}." (it is no longer hidden from VoiceOver). Without one (energy, a state sentence,
 * FEEL_LOWER's line) it is plain text as before. Compose has no link role: the app's links (the doors) are Role.Button.
 */
@Composable
private fun BecauseLine(v: VerdictModel, onBecause: (String) -> Unit, modifier: Modifier = Modifier) {
    val pieces = v.because ?: return
    val target = v.becauseTarget
    val spoken = v.becauseSpoken
    if (target == null || spoken == null) {
        RichText(pieces, Gc.type.body, modifier = modifier.semantics { hideFromAccessibility() })
        return
    }
    Box(
        modifier.testTag(TodayTags.BECAUSE).heightIn(min = 44.dp).gcClickable { onBecause(target) }
            .semantics(mergeDescendants = true) { contentDescription = spoken },
        contentAlignment = Alignment.CenterStart,
    ) {
        RichText(pieces, Gc.type.body, suffix = "${Char(0xA0)}›", modifier = Modifier.clearAndSetSemantics { })
    }
}

/**
 * What explains the verdict: the because line, "Bekend", the learning rows and the note. On the phone they sit under the prompt slot
 * (R12: the four answers come first; the explanation leads into the answers ledger it summarises); wide, they stay in the verdict.
 */
@Composable
private fun VerdictDetails(v: VerdictModel, onBecause: (String) -> Unit, because: Boolean, first: Boolean = false) {
    val c = Gc.colors
    val t = LocalLang.current.v3
    Column {
        if (because) BecauseLine(v, onBecause, Modifier.padding(top = if (first) 0.dp else 10.dp))
        // ADR 0033 E6, D92: a foot line, ink2, no rule, no link, never boxed; the verdict's spoken label already ends in it. o3-fixes-2 A6 (as
        // the web): directly under the because line, before the rest note.
        v.honest?.let { Text(it, style = Gc.type.subheadRegular, color = c.ink2, modifier = Modifier.padding(top = 10.dp).testTag(TodayTags.HONEST).semantics { hideFromAccessibility() }) }
        v.known?.let { k ->
            Column(Modifier.padding(top = 12.dp)) {
                Hairline()
                Row(Modifier.padding(top = 10.dp)) {
                    Text(t.knownLabel, style = Gc.type.subhead, color = c.ink2, modifier = Modifier.width(86.dp))
                    RichText(k, Gc.type.subheadRegular, color = c.ink, modifier = Modifier.weight(1f))
                }
            }
        }
        if (v.learningRows.isNotEmpty()) LearningRows(v.learningRows, Modifier.padding(top = 14.dp))
        v.note?.let { Note(it, Modifier.padding(top = 12.dp).testTag(TodayTags.NOTE_LINE)) }
    }
}

/**
 * The one entrance per new verdict day (D17): the headline rises 6 pt and fades in over 320 ms
 * cubic-bezier(.2,.7,.2,1). In the accessibility tree from frame 0; nothing under Reduce Motion, on a re-open of the
 * same day, or in snapshot runs ([EntranceMemory.enabled]).
 */
@Composable
private fun Entrance(store: TodayStore, content: @Composable (Modifier) -> Unit) {
    val status by store.status.state.collectAsState()
    val day = (status as? LoadState.Data)?.value?.date
    val reduced = Gc.motion.reduced
    val first = remember(day) { day != null && !reduced && EntranceMemory.firstTime(day) }
    if (!first) {
        content(Modifier)
        return
    }
    val progress = remember(day) { Animatable(0f) }
    LaunchedEffect(day) { progress.animateTo(1f, tween(320, easing = CubicBezierEasing(0.2f, 0.7f, 0.2f, 1f))) }
    content(Modifier.graphicsLayer { alpha = progress.value; translationY = (1f - progress.value) * 6.dp.toPx() })
}

/** Which verdict days already had their entrance in this process; snapshot runs switch it off. */
object EntranceMemory {
    private val seen = mutableSetOf<String>()
    var enabled = true
    fun firstTime(day: String): Boolean = enabled && seen.add(day)
}

// ---- The answers (phone panel, wide ledger) ----

/** The key of a trend's mini chart: the "je normaal" swatch of its band (the metric's tint and hue) or sleep's "— nodig" line. */
@Composable
private fun TrendKey(t: TrendModel, v4: V4Dict) {
    when (t) {
        is TrendModel.LoadBars -> NormalKey(Metric.LOAD)
        is TrendModel.HrvLine -> NormalKey(Metric.HRV)
        is TrendModel.SleepBars -> Text("— ${v4.need}", style = Gc.type.chart, color = Gc.colors.ink2)
        else -> Unit
    }
}

@Composable
private fun AnswersPhone(model: TodayModel, open: (TodaySub) -> Unit) {
    val v4 = LocalLang.current.v4
    Panel(Modifier.testTag(TodayTags.ANSWERS), padding = false) {
        model.answers.forEachIndexed { i, a ->
            // Inset like the other list cards (the rows' own 16 pt), never edge to edge.
            if (i > 0) Hairline(Modifier.padding(horizontal = 16.dp).testTag(TodayTags.ANSWER_DIVIDER))
            PressRow(onClick = { open(TodaySub.DomainPage(a.domain)) }) {
                Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 12.dp, top = 12.dp, bottom = 13.dp)) {
                    Row(Modifier.semantics(mergeDescendants = true) { contentDescription = a.spoken }, verticalAlignment = Alignment.CenterVertically) {
                        val ax = Gc.a11y.accessibilitySize
                        Column(Modifier.weight(1f).padding(end = 10.dp)) {
                            AnswerLabel(a)
                            Text(a.word, style = Gc.type.answerWord, color = if (a.muted) Gc.colors.ink3 else Gc.colors.ink, modifier = Modifier.padding(top = 2.dp))
                            // At an accessibility size the mini goes under the word: beside it, the label broke per letter.
                            if (ax) MiniTrend(a.trend, Modifier.padding(top = 6.dp).width(120.dp).height(36.dp))
                        }
                        if (!ax) Column(horizontalAlignment = Alignment.End) {
                            MiniTrend(a.trend, Modifier.width(120.dp).height(36.dp))
                            Box(Modifier.height(14.dp).padding(top = 1.dp)) { TrendKey(a.trend, v4) }
                        }
                        Chevron()
                    }
                    if (a.line.isNotEmpty()) RichText(a.line, Gc.type.subheadRegular, modifier = Modifier.padding(top = 4.dp, end = 20.dp).semantics { hideFromAccessibility() })
                }
            }
            if (a.domain == Domain.PERFORMING) model.week?.let { WeekRowPhone(it, open) }
        }
    }
}

/**
 * D78: the open spots ("Linkerknie · dag 2 · Bijna weg ›") under Past / Liever niet, outside the disclosure, in day and goal order.
 * D81 B17: their last row is "Er doet iets pijn" ([onNew]: the body editor sheet at the region picker), so without a spot it is the
 * only row.
 */
@Composable
private fun OpenSpots(h: HealingLineModel, open: (TodaySub) -> Unit, onNew: () -> Unit, modifier: Modifier = Modifier) {
    // V5-2 §13.1 row 8: Je lijf is its own card (never loose on the canvas); the web's body card.
    Panel(modifier.testTag(TodayTags.SPOTS), padding = false) {
        SpotRows(h, open, onNew, rule = false)
    }
}

/** The one-line week sentence under Presteren (ADR 0020 D27): a dashed rule, then its own row and ›, like the spot rows. */
@Composable
private fun WeekRowPhone(w: WeekRowToday, open: (TodaySub) -> Unit) {
    DashedRule(Modifier.padding(horizontal = 16.dp))
    Column(Modifier.padding(vertical = 2.dp)) {
        PressRow(onClick = { open(TodaySub.Week) }, label = w.spoken) {
            Row(Modifier.fillMaxWidth().heightIn(min = 40.dp).padding(start = 16.dp, end = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(w.text, style = Gc.type.subhead.copy(fontWeight = FontWeight(600)), color = Gc.colors.ink, modifier = Modifier.weight(1f))
                Chevron()
            }
        }
    }
}

/**
 * The ledger's sixth row (D27): its own row under the columns, in the Presteren column only, a dashed rule across the
 * column's content width and then the week row. A sibling of the column link, never inside it; Herstel and Slaap leave
 * the row empty and their hair column rules run through it.
 */
@Composable
private fun LedgerWeekRow(model: TodayModel, w: WeekRowToday, open: (TodaySub) -> Unit) {
    val c = Gc.colors
    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
        model.answers.forEachIndexed { i, a ->
            if (i > 0) Box(Modifier.width(0.5.dp).fillMaxHeight().background(c.hair))
            Box(Modifier.weight(1f).fillMaxHeight()) {
                if (a.domain == Domain.PERFORMING) {
                    Column(Modifier.fillMaxWidth().padding(start = if (i == 0) 0.dp else 28.dp, end = 28.dp)) {
                        DashedRule()
                        PressRow(onClick = { open(TodaySub.Week) }, onBg = true, label = w.spoken) {
                            Row(Modifier.fillMaxWidth().heightIn(min = 44.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text(w.text, style = Gc.type.subhead.copy(fontWeight = FontWeight(600)), color = c.ink, modifier = Modifier.weight(1f))
                                Chevron()
                            }
                        }
                    }
                }
            }
        }
    }
}

/** A spot row's least height: a 44 pt hit row (a wrapped row grows past it, with 4 pt padding above and below its text). */
internal val SPOT_ROW_MIN = 44.dp

/**
 * Phone: each spot is its own row in the Je lijf card (D7): at least [SPOT_ROW_MIN], its own ›; the last row starts a new spot
 * (D81 B17), no hairline after it.
 * Shared with the workout detail's feel block (D82, notifications.md 3.1): there [onNew] is null (no "Er doet iets pijn" row)
 * and a tap opens the spot's page through the `spot:<part>` door.
 */
@Composable
internal fun SpotRows(h: HealingLineModel, open: (TodaySub) -> Unit, onNew: (() -> Unit)?, rule: Boolean = true) {
    val c = Gc.colors
    if (rule) DashedRule(Modifier.padding(horizontal = 16.dp))
    Column(Modifier.padding(vertical = 2.dp)) {
        h.lines.forEach { l ->
            PressRow(onClick = { open(TodaySub.Spot(l.part)) }) {
                Row(
                    Modifier.fillMaxWidth().heightIn(min = SPOT_ROW_MIN).padding(start = 16.dp, end = 12.dp, top = 4.dp, bottom = 4.dp).semantics(mergeDescendants = true) { contentDescription = l.spoken },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    MarkGlyph(l.mark, Modifier.size(14.dp))
                    Text(
                        buildAnnotatedString {
                            withStyle(SpanStyle(fontWeight = FontWeight(600), color = c.ink)) { append(l.name) }
                            append(" · ${l.day}")
                            l.word?.let { w ->
                                append(" · ")
                                withStyle(SpanStyle(fontWeight = FontWeight(600), color = c.ink)) { append(w.replace(' ', Char(0xA0))) }
                            }
                        },
                        style = Gc.type.subheadRegular,
                        color = c.ink2,
                        modifier = Modifier.weight(1f).padding(start = 8.dp),
                    )
                    Chevron()
                }
            }
        }
        val more = h.more
        val morePart = h.morePart
        if (more != null && morePart != null) {
            PressRow(onClick = { open(TodaySub.Spot(morePart)) }) {
                Row(Modifier.fillMaxWidth().heightIn(min = SPOT_ROW_MIN).padding(start = 38.dp, end = 12.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(more, style = Gc.type.subheadRegular, color = c.ink, modifier = Modifier.weight(1f))
                    Chevron()
                }
            }
        }
        // D81 B17: a list row, never an ink button (D6): 17/600 ink, its sub 13 ink2, › ink3, ≥ 44 pt; one button, spoken title + sub.
        val t = LocalLang.current.v3
        if (onNew != null) {
            if (h.lines.isNotEmpty()) Hairline(Modifier.padding(start = 16.dp))
            PressRow(onClick = onNew, modifier = Modifier.testTag(TodayTags.SPOT_NEW), label = "${t.spotNew}. ${t.spotNewSub}") {
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 44.dp).padding(start = 16.dp, end = 12.dp, top = 10.dp, bottom = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(t.spotNew, style = Gc.type.body.copy(fontWeight = FontWeight(600)), color = c.ink)
                        Text(t.spotNewSub, style = Gc.type.footnote, color = c.ink2, modifier = Modifier.padding(top = 2.dp))
                    }
                    Chevron()
                }
            }
        }
    }
    // No closing hairline: the rows sit in the Je lijf card, whose own edge closes them (a trailing rule ran along the rounded corner).
}

/** The fixed right column of every navigating row (§4 affordance): › in ink3. */
@Composable
private fun Chevron() {
    Box(Modifier.width(20.dp), contentAlignment = Alignment.CenterEnd) {
        Text("›", style = Gc.type.takeaway, color = Gc.colors.ink3)
    }
}

/** A row target whose press state is `surface2` on `surface`, `surface` on `bg` (100 ms, §4). */
@Composable
private fun PressRow(onClick: () -> Unit, onBg: Boolean = false, modifier: Modifier = Modifier, label: String? = null, content: @Composable () -> Unit) {
    val c = Gc.colors
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    Box(
        modifier.fillMaxWidth().background(if (pressed) (if (onBg) c.surface else c.surface2) else Color.Transparent).pressable(source, onClick = onClick)
            // One button node with one label; the children (the sentence, the ›) are not spoken again.
            .then(if (label != null) Modifier.clearAndSetSemantics { contentDescription = label } else Modifier),
    ) { content() }
}

/**
 * The wide ledger (D25): no box, a 1.5 pt ink top rule, 0.5 pt `hair` column rules, equal-height columns; each column is
 * one target with › in the label row. Rows: label · word · line · mini 72 (≤ 360) · extra.
 */
@Composable
private fun Ledger(model: TodayModel, modifier: Modifier, open: (TodaySub) -> Unit) {
    val c = Gc.colors
    val v4 = LocalLang.current.v4
    Column(modifier.fillMaxWidth()) {
        Box(Modifier.fillMaxWidth().height(1.5.dp).background(c.ink))
        Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
            model.answers.forEachIndexed { i, a ->
                if (i > 0) Box(Modifier.width(0.5.dp).fillMaxHeight().background(c.hair))
                PressRow(onClick = { open(TodaySub.DomainPage(a.domain)) }, onBg = true, modifier = Modifier.weight(1f).fillMaxHeight()) {
                    Column(Modifier.fillMaxHeight().padding(start = if (i == 0) 0.dp else 28.dp, end = 28.dp, top = 18.dp, bottom = 18.dp)) {
                        Column(Modifier.semantics(mergeDescendants = true) { contentDescription = a.spoken }) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Box(Modifier.weight(1f)) { AnswerLabel(a) }
                                Text("›", style = Gc.type.takeaway, color = c.ink3)
                            }
                            Text(a.word, style = Gc.type.answerWord, color = if (a.muted) c.ink3 else c.ink, modifier = Modifier.padding(top = 4.dp))
                            if (a.line.isNotEmpty()) RichText(a.line, Gc.type.subheadRegular, modifier = Modifier.padding(top = 8.dp))
                        }
                        Box(Modifier.weight(1f).heightIn(min = 20.dp))
                        MiniTrend(a.trend, Modifier.widthIn(max = 360.dp).fillMaxWidth().height(72.dp), maxBar = 14.dp)
                        Row(Modifier.widthIn(max = 360.dp).fillMaxWidth().padding(top = 6.dp)) {
                            // The span on the left, the reference key on the right (§6.4); sleep's old "-- nodig" label is the key now.
                            val span = if (a.trend is TrendModel.SleepBars) LocalLang.current.v3.nights7 else a.trendLabel
                            Text(span, style = Gc.type.chart, color = c.ink2, modifier = Modifier.weight(1f))
                            TrendKey(a.trend, v4)
                        }
                        Hairline(Modifier.padding(top = 14.dp))
                        a.wideExtra?.let { RichText(it, Gc.type.subheadRegular, modifier = Modifier.padding(top = 12.dp)) }
                        // D78: no Herstel pointer line; the open spots sit outside the disclosure, under Past.
                    }
                }
            }
        }
        model.week?.let { LedgerWeekRow(model, it, open) }
    }
}

@Composable
private fun AnswerLabel(a: AnswerModel) {
    val mark = when (a.domain) {
        Domain.PERFORMING -> Mark.LOAD
        Domain.RECOVERY -> Mark.HRV
        Domain.SLEEP -> Mark.SLEEP
    }
    // v5 §5: the label row (shape + word) in the domain's own hue; the panel stays `surface`.
    val hue = Gc.colors.domainHue(a.domain)
    Row(verticalAlignment = Alignment.CenterVertically) {
        MarkGlyph(mark, Modifier.size(11.dp))
        Text("  ${a.label}", style = Gc.type.subhead.copy(fontWeight = FontWeight(700)), color = hue)
    }
}

// ---- Even checken (D1–D7): always open, one track per question, tap = saved ----

/** One question of this visit: energy, or a spot follow-up. Fixed at the start of the visit so the panel never shrinks. */
private data class Question(val key: String, val spot: Spot?)

/**
 * Even checken, the prompt slot's second form (R13, D1–D7). [collapsed]: the answered check-in as one line ("Meegenomen …") with
 * "Wijzig" ([onExpand]); else the open panel, one track per question, tap = saved. Both forms end in "Dagboek ›" (pushes `journal`)
 * so the diary is one tap away whether the panel is open or not (§4.2 step 3). A new spot has ONE entry (D81 §3): the last spot row.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CheckInPanel(
    model: TodayModel,
    status: Status,
    store: TodayStore,
    rail: Boolean,
    open: (TodaySub) -> Unit,
    onOpen: (String) -> Unit,
    collapsed: Boolean,
    onExpand: () -> Unit,
    modifier: Modifier = Modifier,
    /** Where the energy track was laid out (the fold fit of TodayRoot, ADR 0024 §4.1). */
    onTrack: ((LayoutCoordinates) -> Unit)? = null,
    /** The fold's third step on a short screen: less air above the energy track, the track at its 44 pt minimum. */
    compact: Boolean = false,
    /** V5-2 §13.1 row 4: the card's last row "Vraag je coach", under a hairline, in every state of the card. */
    ask: (@Composable () -> Unit)? = null,
) {
    val lang = LocalLang.current
    val t = lang.v3
    val v4 = lang.v4
    val c = Gc.colors
    val m = model.strip
    val visit by store.visit.collectAsState()
    val saved by store.saved.collectAsState()
    val failed by store.failed.collectAsState()
    val order = listOf(BodyAnswer.BETTER, BodyAnswer.SAME, BodyAnswer.WORSE, BodyAnswer.GONE)
    // D5: complete before this visit started = collapsed, unless opened again with Wijzig (then every question is asked again);
    // the questions stay fixed for the visit.
    val doneAtStart = remember(visit, status.date) { m.done }
    val expanded = doneAtStart && !collapsed
    val questions = remember(visit, status.date, expanded) {
        val spots = status.recovery.spots.filter { it.kind != BodyKind.UNKNOWN && (expanded || !it.answeredToday) }
        (if (expanded || !status.verdict.checkin.done) listOf(Question(TodayStore.ENERGY, null)) else emptyList()) + spots.map { Question(it.part, it) }
    }
    // Local choices win until the re-read answers; a failed save reverts to the stored answer (D3).
    val energyChoice = remember(visit) { mutableStateOf<Int?>(null) }
    val spotChoice = remember(visit) { mutableStateMapOf<String, Int>() }
    LaunchedEffect(failed) {
        if (failed.isNotEmpty()) Haptics.error()
        if (TodayStore.ENERGY in failed) energyChoice.value = null
        failed.forEach { spotChoice.remove(it) }
    }
    val completeNow = !doneAtStart && m.done
    LaunchedEffect(completeNow) { if (completeNow) Haptics.success() }
    val pending = !StatusText.isCheckin(status) && status.night.status == NightStatus.PENDING
    // D92: the headline just asked "Hoe voel je je vandaag?", so for this visit the panel neither counts ("1 vraag · telt mee in je advies")
    // nor writes "Hoe voel je je?" above the track (the radiogroup keeps it as its accessible name). Fixed for the visit, like D5.
    val askAtStart = remember(visit, status.date) { StatusText.isCheckin(status) && StatusText.level(status) == null }

    Panel(modifier, padding = false) {
        val editDoor = StatusText.checkinEditDoor(status, lang)
        if (collapsed && editDoor != null) {
            // ADR 0033 E43: on a CHECKIN call the verdict above is the check-in; the card repeats nothing and is one door that opens it again.
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 2.dp).testTag(TodayTags.CHECKIN_EDIT)) {
                GcButton(editDoor, onExpand, chevron = true)
            }
        } else if (collapsed) {
            Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                m.saved?.let { RichText(it, Gc.type.subheadRegular, modifier = Modifier.weight(1f)) }
                GcButton(v4.change, onExpand, Modifier.padding(start = 4.dp), flush = false)
            }
        } else {
            val head = when {
                completeNow -> "✓ ${StatusText.takenNow(status, model.verdict.stair.word, lang)}"
                askAtStart -> ""
                pending -> v4.checkCountPending(questions.size)
                else -> v4.checkCount(questions.size)
            }
            if (Gc.a11y.accessibilitySize) {
                // The count drops under the title at an accessibility size (beside it, the title broke per letter).
                Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 16.dp)) {
                    Text(v4.checkTitle, style = Gc.type.takeaway, color = c.ink, modifier = Modifier.semantics { heading() })
                    Text(head, style = Gc.type.footnote, color = if (completeNow) c.ink else c.ink2, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
                }
            } else Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = if (compact) 4.dp else 16.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(v4.checkTitle, style = Gc.type.takeaway, color = c.ink, modifier = Modifier.weight(1f).semantics { heading() })
                Text(head, style = Gc.type.footnote, color = if (completeNow) c.ink else c.ink2, modifier = Modifier.padding(start = 8.dp).semantics { liveRegion = LiveRegionMode.Polite })
            }
            Column(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 16.dp)) {
                questions.forEachIndexed { qi, q ->
                    if (qi > 0) Hairline(Modifier.padding(vertical = 14.dp)) else Box(Modifier.height(if (compact) 0.dp else 12.dp))
                    val spot = q.spot
                    if (spot == null) {
                        val selected = energyChoice.value ?: status.verdict.checkin.energy
                        // R19: the Answer segmented control (the question drawn above it, ✓ on the chosen one, 56 pt).
                        GcSegmented(
                            lang.dict.v2.energyWords,
                            selected?.let { it - 1 },
                            { i -> energyChoice.value = i + 1; store.answerEnergy(i + 1) },
                            Modifier.testTag(TodayTags.ENERGY).onGloballyPositioned { onTrack?.invoke(it) },
                            question = if (askAtStart) null else t.howDoYouFeel,
                            a11yLabel = if (askAtStart) t.howDoYouFeel else null,
                            style = SegmentStyle.Answer,
                            height = if (compact) 44.dp else 56.dp,
                        )
                        SaveLine(q.key in saved, q.key in failed, pending) { store.retry(TodayStore.ENERGY) }
                    } else {
                        val l = remember(spot, lang) { StatusText.healLine(spot, lang) }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                // A flow: the state ("stijf · dag 4 · Op schema") goes to the next line when it does not fit beside the
                                // name, instead of wrapping in a sliver (at an accessibility size it broke per letter).
                                FlowRow(itemVerticalAlignment = Alignment.CenterVertically) {
                                    MarkGlyph(l.mark, Modifier.size(14.dp))
                                    // The name is the only link in the row (D7); a track never shares a line with a ›.
                                    Box(Modifier.padding(start = 8.dp).heightIn(min = 44.dp).gcClickable { open(TodaySub.Spot(spot.part)) }, contentAlignment = Alignment.CenterStart) {
                                        Text(
                                            buildAnnotatedString {
                                                withStyle(SpanStyle(fontWeight = FontWeight(600), color = c.ink)) { append(l.name) }
                                                withStyle(SpanStyle(color = c.ink3)) { append(" ›") }
                                            },
                                            style = Gc.type.subhead,
                                        )
                                    }
                                    Text(
                                        buildAnnotatedString {
                                            append("  ${l.kind} · ${l.day}")
                                            l.word?.let { w -> append(" · "); withStyle(SpanStyle(fontWeight = FontWeight(600), color = c.ink)) { append(w.replace(' ', '\u00A0')) } }
                                        },
                                        style = Gc.type.subheadRegular,
                                        color = c.ink2,
                                    )
                                }
                                Text(v4.comparedWithYesterday, style = Gc.type.subheadRegular, color = c.ink2, modifier = Modifier.padding(start = 22.dp))
                            }
                            // Day rail (D7): wide only, with a usual range and ≥ 2 days.
                            if (rail && spot.usual != null && l.cells.size >= 2) DayRail(l.cells, v4.usuallyGone, Modifier.padding(start = 12.dp))
                        }
                        val stored = status.verdict.checkin.spotAnswers.firstOrNull { it.part == spot.part }?.answer?.let { order.indexOf(it) }?.takeIf { it >= 0 }
                        val selected = spotChoice[spot.part] ?: stored
                        GcSegmented(
                            t.answerWords,
                            selected,
                            { i -> spotChoice[spot.part] = i; store.answerSpot(spot.part, order[i]) },
                            modifier = Modifier.padding(top = 8.dp),
                            a11yLabel = "${l.name}: ${v4.comparedWithYesterday}",
                            style = SegmentStyle.Answer,
                        )
                        SaveLine(q.key in saved, q.key in failed, pending) { store.retry(spot.part) }
                    }
                }
            }
        }
        // E43: the CHECKIN card is that one door only (Dagboek stays among Vandaag's doors).
        if (collapsed && editDoor != null) {
            ask?.let { Hairline(); it() }
            return@Panel
        }
        m.moment?.let { moment ->
            Hairline()
            Row(Modifier.fillMaxWidth().heightIn(min = 52.dp).gcClickable { onOpen("journal") }.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                RichText(moment, Gc.type.subheadRegular, modifier = Modifier.weight(1f))
                Chevron()
            }
        }
        // §4.2 step 3: the diary links, open and collapsed; they push in Vandaag's stack (no tab jump, P9).
        // Flush verbs (design pass S6): the first label lines up with the panel's text at 16 pt; wrapped (AX) the second one does too.
        FlowRow(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 2.dp)) {
            GcButton(lang.dict.common.nav.journal, { onOpen("journal") }, chevron = true)
        }
        ask?.let { Hairline(); it() }
    }
}

/**
 * ADR 0024 §4.3: the check-in while it holds the prompt slot, compact: "Even checken" with its count line, a Primary "Vertel het de
 * coach" ([onAsk]: the Coach tab, where the coach asks the questions) and a quiet "Zelf invullen" ([onSelf]: the answer controls
 * expand in place). No answer controls are drawn here. [onPrimary] reports where the Primary was laid out (the fold fit: its foot
 * must end above the tab bar).
 */
@Composable
private fun CheckInCompact(
    status: Status,
    model: TodayModel,
    /** False when the coach is off or has no model: the Primary is not drawn and "Zelf invullen" stands alone. */
    canAskCoach: Boolean,
    onAsk: () -> Unit,
    onSelf: () -> Unit,
    modifier: Modifier = Modifier,
    onPrimary: ((LayoutCoordinates) -> Unit)? = null,
    ask: (@Composable () -> Unit)? = null,
) {
    val lang = LocalLang.current
    val v4 = lang.v4
    val c = Gc.colors
    // The questions of this visit (as CheckInPanel counts them): energy when it is open, and each open spot.
    val count = (if (status.verdict.checkin.done) 0 else 1) + status.recovery.spots.count { it.kind != BodyKind.UNKNOWN && !it.answeredToday }
    val head = if (status.night.status == NightStatus.PENDING) v4.checkCountPending(count) else v4.checkCount(count)
    Panel(modifier, padding = false) {
        if (Gc.a11y.accessibilitySize) {
            Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 16.dp)) {
                Text(v4.checkTitle, style = Gc.type.takeaway, color = c.ink, modifier = Modifier.semantics { heading() })
                Text(head, style = Gc.type.footnote, color = c.ink2)
            }
        } else Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(v4.checkTitle, style = Gc.type.takeaway, color = c.ink, modifier = Modifier.weight(1f).semantics { heading() })
            Text(head, style = Gc.type.footnote, color = c.ink2, modifier = Modifier.padding(start = 8.dp))
        }
        if (canAskCoach) GcButtonRow(
            primary = { m ->
                GcButton(
                    lang.redesign["checkin.askCoach"], onAsk,
                    m.testTag(TodayTags.CHECK_ASK).onGloballyPositioned { onPrimary?.invoke(it) }, kind = ActionKind.Primary,
                )
            },
            secondary = { m -> GcButton(lang.redesign["checkin.self"], onSelf, m.testTag(TodayTags.CHECK_SELF)) },
            modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 16.dp),
        ) else Box(Modifier.padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 8.dp)) {
            GcButton(lang.redesign["checkin.self"], onSelf, Modifier.testTag(TodayTags.CHECK_SELF), kind = ActionKind.Primary)
        }
        ask?.let { Hairline(); it() }
    }
}

/** "✓ Opgeslagen · telt mee in je advies" or "Niet opgeslagen · Opnieuw" under a track (D3); a polite live region. */
@Composable
private fun SaveLine(saved: Boolean, failed: Boolean, pending: Boolean, onRetry: () -> Unit) {
    val c = Gc.colors
    val v4 = LocalLang.current.v4
    when {
        // R19: the inline result with its one follow-up (a polite live region; "Opnieuw" is a 44 pt plain button).
        failed -> ResultLine(v4.notSaved, action = v4.retry, onAction = onRetry, rule = false)
        saved -> Text(
            "✓ ${if (pending) v4.savedPendingLine else v4.savedLine}",
            style = Gc.type.footnote,
            color = c.ink2,
            modifier = Modifier.padding(top = 8.dp).semantics { liveRegion = LiveRegionMode.Polite },
        )
    }
}

/**
 * The day rail (v4 §6): 16 pt cells day 1 … max(day, usual.high + 1), SeverityMarks, today dashed hollow until answered,
 * "meestal weg" as `band` with a dashed start and its label right-aligned to the band, "dag N" under today.
 */
@Composable
private fun DayRail(cells: List<HealCell>, usualLabel: String, modifier: Modifier = Modifier) {
    val c = Gc.colors
    val cell = 16.dp
    val firstUsual = cells.indexOfFirst { it.usual }
    val lastUsual = cells.indexOfLast { it.usual }
    Column(modifier.clearAndSetSemantics { }) {
        if (firstUsual >= 0) {
            Box(Modifier.width(cell * (lastUsual + 1)), contentAlignment = Alignment.CenterEnd) {
                Text(usualLabel, style = Gc.type.chart, color = c.ink2)
            }
        }
        Row {
            cells.forEachIndexed { i, hc ->
                Box(Modifier.size(cell).then(if (hc.usual) Modifier.background(c.surface2) else Modifier), contentAlignment = Alignment.Center) {
                    Canvas(Modifier.size(11.dp)) {
                        val center = Offset(size.width / 2, size.height / 2)
                        val r = size.minDimension / 2 - 0.5.dp.toPx()
                        val sev = hc.severity.toSeverity()
                        when {
                            hc.pending -> drawPendingCircle(center, r, c.ink)
                            sev != null -> drawSeverity(sev, center, r, c.ink)
                            else -> drawLine(c.hair, Offset(0f, center.y), Offset(size.width, center.y), 1.dp.toPx())
                        }
                    }
                    if (i == firstUsual) {
                        Canvas(Modifier.matchParentSize()) {
                            drawLine(c.edge, Offset(0f, 0f), Offset(0f, size.height), 1.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(2.dp.toPx(), 2.dp.toPx())))
                        }
                    }
                }
            }
        }
        val today = cells.indexOfFirst { it.today }
        if (today >= 0) {
            Box(Modifier.width(cell * cells.size + 24.dp)) {
                Text(cells[today].label, style = Gc.type.chart.copy(fontWeight = FontWeight(640)), color = c.ink, modifier = Modifier.offset(x = (cell * today) - 4.dp))
            }
        }
    }
}

/** Bij jou gezien (flat on `bg`, v4 §4): one EffectCard that fits today's call (ADR 0014 S12); else absent. */
@Composable
private fun SeenForYou(status: Status, onOpen: (String) -> Unit) {
    val lang = LocalLang.current
    val eff = status.effectOfTheDay ?: return
    val model = remember(eff, lang) { WhatWorksText.effect(eff.card, 5, lang) } ?: return
    val headlineGroups = eff.points.filter { it.delta != null }
    // V5-2 §13.1 row 10: "Bij jou gezien" is its own `surface` card, its title with no hairline under it.
    Panel(Modifier.testTag(TodayTags.SEEN)) {
        Text(lang.v3.seenForYou, style = Gc.type.subhead, color = Gc.colors.ink2, modifier = Modifier.semantics { heading() })
        EffectCard(model, lang, dots = headlineGroups.mapNotNull { it.delta }, inset = 0.dp) { onOpen("insights") }
    }
}
