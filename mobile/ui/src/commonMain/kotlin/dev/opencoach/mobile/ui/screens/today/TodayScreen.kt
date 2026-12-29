package dev.opencoach.mobile.ui.screens.today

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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.Spacer
import androidx.compose.material3.Icon
import dev.opencoach.mobile.ui.components.Text
import dev.opencoach.mobile.ui.components.dotsBound
import androidx.compose.ui.draw.alpha
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import dev.opencoach.mobile.ui.LocalInitialScroll
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.traversalIndex
import dev.opencoach.mobile.settings.InMemoryStore
import dev.opencoach.mobile.settings.TodayPrefs
import dev.opencoach.mobile.text.FoodText
import dev.opencoach.mobile.text.DayRailBracket
import kotlin.math.roundToInt
import dev.opencoach.mobile.text.OnboardingText
import dev.opencoach.mobile.text.StripInput
import dev.opencoach.mobile.text.TickSize
import dev.opencoach.mobile.text.WeekMessageRules
import dev.opencoach.mobile.text.StripWhere
import dev.opencoach.mobile.i18n.onboarding
import dev.opencoach.mobile.ui.screens.onboarding.WeekStrip
import dev.opencoach.mobile.text.NoGarminText
import dev.opencoach.mobile.api.GarminMode
import dev.opencoach.mobile.state.FunctionsStore
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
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
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import dev.opencoach.mobile.ui.screens.food.StackedParts
import dev.opencoach.mobile.ui.screens.food.partStyle
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.constrainHeight
import androidx.compose.ui.unit.constrainWidth
import androidx.compose.ui.unit.dp
import dev.opencoach.mobile.api.BodyAnswer
import dev.opencoach.mobile.api.BodyKind
import dev.opencoach.mobile.api.NightStatus
import dev.opencoach.mobile.api.NoteStatus
import dev.opencoach.mobile.api.Spot
import dev.opencoach.mobile.api.Status
import dev.opencoach.mobile.i18n.V4Dict
import dev.opencoach.mobile.i18n.strength
import dev.opencoach.mobile.i18n.v3
import dev.opencoach.mobile.i18n.v4
import dev.opencoach.mobile.api.PlannedMealItem
import dev.opencoach.mobile.i18n.dagboek
import dev.opencoach.mobile.i18n.week
import dev.opencoach.mobile.i18n.plan
import dev.opencoach.mobile.text.NewSpotRow
import dev.opencoach.mobile.settings.JargonCounter
import dev.opencoach.mobile.state.BodyCoachStore
import dev.opencoach.mobile.state.CoachStore
import dev.opencoach.mobile.state.FoodAddStore
import dev.opencoach.mobile.state.FoodStore
import dev.opencoach.mobile.state.GarminStore
import dev.opencoach.mobile.state.PlanStore
import dev.opencoach.mobile.ui.screens.plan.todayProposal
import dev.opencoach.mobile.state.LoadState
import dev.opencoach.mobile.state.NoteAnswer
import dev.opencoach.mobile.state.StrengthStore
import dev.opencoach.mobile.state.TodayStore
import dev.opencoach.mobile.state.CheckinAnswer
import dev.opencoach.mobile.state.TrackState
import dev.opencoach.mobile.text.BodyParts
import dev.opencoach.mobile.text.CheckinCard
import dev.opencoach.mobile.text.CheckinLine
import dev.opencoach.mobile.text.AllSpotsRow
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.runtime.withFrameNanos
import androidx.compose.foundation.focusGroup
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.focus.onFocusEvent
import androidx.compose.ui.semantics.disabled
import dev.opencoach.mobile.text.AnswerModel
import dev.opencoach.mobile.text.Domain
import dev.opencoach.mobile.text.HealCell
import dev.opencoach.mobile.text.HealingLineModel
import dev.opencoach.mobile.text.Mark
import dev.opencoach.mobile.text.PlanText
import dev.opencoach.mobile.text.ReasonLine
import dev.opencoach.mobile.text.TodayFit
import dev.opencoach.mobile.text.TodayLine
import dev.opencoach.mobile.text.FitRow
import dev.opencoach.mobile.text.StatusText
import dev.opencoach.mobile.ui.components.probeLayout
import dev.opencoach.mobile.text.StrengthText
import dev.opencoach.mobile.text.TodayModel
import dev.opencoach.mobile.api.ApiException
import dev.opencoach.mobile.text.TrendModel
import dev.opencoach.mobile.text.WeekRowToday
import dev.opencoach.mobile.text.VerdictModel
import dev.opencoach.mobile.text.WhatWorksText
import dev.opencoach.mobile.text.TodayBlock
import dev.opencoach.mobile.text.TodayLayout
import dev.opencoach.mobile.text.TodayTier
import dev.opencoach.mobile.ui.Loaded
import dev.opencoach.mobile.ui.LocalBottomClearance
import dev.opencoach.mobile.ui.LocalInitialDetail
import dev.opencoach.mobile.ui.LocalLang
import dev.opencoach.mobile.ui.i18n.redesign
import dev.opencoach.mobile.ui.LocalNativeNav
import dev.opencoach.mobile.ui.Page
import dev.opencoach.mobile.ui.components.ActionKind
import dev.opencoach.mobile.ui.components.CairnPullBox
import dev.opencoach.mobile.ui.components.ClickFocus
import dev.opencoach.mobile.ui.components.clickFocus
import dev.opencoach.mobile.ui.components.DashedRule
import dev.opencoach.mobile.ui.components.FitsList
import dev.opencoach.mobile.ui.components.GcButton
import dev.opencoach.mobile.ui.components.Metric
import dev.opencoach.mobile.ui.components.GcButtonRow
import dev.opencoach.mobile.ui.components.GcSegmented
import dev.opencoach.mobile.ui.components.ResultLine
import dev.opencoach.mobile.ui.components.SegmentStyle
import dev.opencoach.mobile.ui.components.Hairline
import dev.opencoach.mobile.ui.components.LearningRows
import dev.opencoach.mobile.ui.components.MarkGlyph
import dev.opencoach.mobile.ui.components.MiniTrend
import dev.opencoach.mobile.ui.components.Note
import dev.opencoach.mobile.ui.components.Panel
import dev.opencoach.mobile.ui.components.RichText
import dev.opencoach.mobile.ui.components.RoundIconButton
import dev.opencoach.mobile.ui.components.StairWord
import dev.opencoach.mobile.ui.components.dayHero
import dev.opencoach.mobile.ui.components.UpdatedButton
import dev.opencoach.mobile.ui.components.drawPendingCircle
import dev.opencoach.mobile.ui.components.drawSeverity
import dev.opencoach.mobile.ui.components.gcClickable
import dev.opencoach.mobile.ui.components.gcIconSize
import dev.opencoach.mobile.ui.components.rememberAxBreaksRich
import dev.opencoach.mobile.ui.components.spokenAs
import dev.opencoach.mobile.ui.components.spokenOnce
import dev.opencoach.mobile.text.plain
import dev.opencoach.mobile.ui.components.pressable
import dev.opencoach.mobile.ui.components.toSeverity
import dev.opencoach.mobile.ui.icons.GcIcons
import dev.opencoach.mobile.ui.platform.Haptics
import dev.opencoach.mobile.ui.screens.coach.ExerciseScreen
import dev.opencoach.mobile.ui.screens.insights.EffectCard
import dev.opencoach.mobile.ui.screens.journal.SpotPage
import dev.opencoach.mobile.ui.theme.Gc
import dev.opencoach.mobile.ui.theme.atMost
import dev.opencoach.mobile.ui.theme.dayTone
import dev.opencoach.mobile.ui.theme.domainHue

/** The Herstel cards a `herstel:<metric>` key can bring into view (ADR 0014 S9a): HRV, resting heart rate, Body Battery. */
internal val HERSTEL_FOCUS = setOf("hrv", "rhr", "bb")

/** Where Vandaag drills down to (system.md §2): a domain page, a spot page, or Alle cijfers. Siblings, never nested. */
sealed interface TodaySub {
    data object Root : TodaySub
    data object Numbers : TodaySub
    /** ADR 0020 D28: "Fitter of voorzichtig", opened from Today's week row and the Presteren page door. */
    data object Week : TodaySub
    /** [focus] (ADR 0014 S9a): a Herstel metric card to bring into view once, `hrv` | `rhr` | `bb`; switching domains drops it. */
    data class DomainPage(val domain: dev.opencoach.mobile.text.Domain, val focus: String? = null) : TodaySub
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
internal const val VANDAAG_VIEWER = dev.opencoach.mobile.state.FirstSyncStore.TODAY_VIEWER

/**
 * Vandaag in design v4 (docs/design/v4/system.md §5, mock `final/today.html`): top line (date · "Bijgewerkt 07:12 ↻",
 * settings) → verdict (stair + word · Gereedheid ›, headline + deck in one ink, because) → the answers panel (Presteren ·
 * Herstel with its spots as own rows · Slaap & stress) → Past / Liever niet → Even checken (always open, one track per
 * question, tap = saved) → Bij jou gezien + the door list. Wide (≥ 820 pt content): hero 7 : 4,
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
    firstSync: dev.opencoach.mobile.state.FirstSyncStore? = null,
    /** A5 (E61): Vandaag is the screen on show (its tab selected, nothing over it); only then does it keep the first-sync poll alive. */
    stripVisible: Boolean = true,
) {
    val lang = LocalLang.current
    val d = lang.dict
    val initial = LocalInitialDetail.current
    var subKey by rememberSaveable { mutableStateOf(TodaySub.key(TodaySub.parse(initial))) }
    val sub = TodaySub.parse(subKey)
    val state by store.status.state.collectAsState()
    val nav = dev.opencoach.mobile.ui.LocalNativeNav.current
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
 * below it the answers, Past / Liever niet, Bij jou gezien and the doors. Wide (≥ 820 pt): the verdict beside the plan and the
 * readouts, then the prompt slot beside Past / Bij jou gezien / the doors.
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
    firstSync: dev.opencoach.mobile.state.FirstSyncStore?,
    stripVisible: Boolean,
) {
    val lang = LocalLang.current
    val v4 = lang.v4
    val device = remember(prefs) { prefs ?: TodayPrefs(InMemoryStore()) }
    // ADR 0033 D92: the mode decides the chrome. NONE: no Garmin parts at all; PENDING: the key banner stays; both: the check-in sits
    // directly under the verdict. A mode that has not answered yet (or failed) is CONNECTED: nothing is hidden.
    val functionsState = functions?.view?.state?.collectAsState()?.value
    // ADR 0033 section 3.3: which parts are switched off (all on until the switches answer, and after any failed read).
    val active by (functions?.active ?: kotlinx.coroutines.flow.MutableStateFlow(dev.opencoach.mobile.state.ActiveFunctions.ALL_ON)).collectAsState()
    val mode = if (functionsState == null) GarminMode.CONNECTED else NoGarminText.mode(functionsState)
    val noGarmin = mode == GarminMode.NONE
    val checkinFirst = mode == GarminMode.NONE || mode == GarminMode.PENDING
    // The first read of the mode holds the verdict area (a band), so a person without a Garmin never sees a Garmin verdict flash first.
    // A12: a device that last saw CONNECTED draws the verdict at once (as before O3); a changed mode is redrawn when it answers.
    val modeFirstRead = functionsState is LoadState.Loading && !device.lastSawConnected
    LaunchedEffect(functionsState) { if (functionsState is LoadState.Data) device.lastSawConnected = mode == GarminMode.CONNECTED }
    // ADR 0025 A19 + ADR 0014 S30: "Train zoals gepland." only when today has a planned session (an acceptedToday item that is not skipped)
    // and none of today's items is heavier than the advice; beside a heavier one the no-plan sentences stand.
    val planWeek = (plan?.thisWeek?.state?.collectAsState()?.value as? LoadState.Data)?.value
    val todayItems = if (active.week) planWeek?.acceptedToday.orEmpty() else emptyList()
    val planned = TodayLine.planFitsAdvice(status, todayItems)
    val heavier = TodayLine.heavierThanCall(status, todayItems)
    val baseModel = remember(status, lang, planned, heavier, noGarmin) { StatusText.today(status, lang, planned, { jargon.show(it, status.date) }, noGarmin, heavier) }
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
    // D16 (amended 2026-12-16): a failed fetch is said in the age readout, "Ophalen lukte niet · Bijgewerkt 07:12"; pull, the button and
    // "Nu ophalen" all go through the one flag in the store.
    val fetchFailure by store.fetchFailure.collectAsState()
    val readout = StatusText.readout(status, lang, fetchFailure)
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
    val firstHeadline = OnboardingText.firstSyncHeadline(backfill, mode) && status.verdict.call.status != dev.opencoach.mobile.api.DataStatus.OK
    // R36: not after a failed run: nothing is being read then.
    val coachReading = OnboardingText.coachReading(backfill, mode, coachOn == true) && (firstStatus?.running == true || firstStatus?.lastRun?.status != "FAILED")
    // ADR 0048 R22: nothing ever fetched = the status has no sync time AND the sync status has answered (an unanswered read says nothing).
    val stripInput = StripInput(mode, backfill, firstStatus?.running == true, firstStatus?.lastRun, StripWhere.TODAY, neverFetched = firstStatus != null && status.lastSyncedAt == null)
    val strip = OnboardingText.strip(lang, stripInput)
    val showStrip = OnboardingText.stripShown(strip, stripInput, sawDone)
    // R22: while that strip shows, Vandaag has one statement about fetching (the strip's); the verdict's own "Nu ophalen" and hint stay away.
    val stripFetches = OnboardingText.stripOwnsFetching(strip, stripInput, showStrip)
    val model = remember(baseModel, status, firstHeadline, stripFetches, lang) {
        if (firstHeadline) {
            val s1 = lang.onboarding["today.first"]
            // R36: while nothing was ever fetched the headline waits for the data, not for a night.
            val s2 = lang.onboarding[if (StatusText.nothingFetched(status)) "today.waitDeck" else "today.firstDeck"]
            // The pending night words, "Nu ophalen" and the Garmin Connect hint give way too (V1): there is nothing to fetch while the first sync runs.
            baseModel.copy(verdict = baseModel.verdict.copy(sentence1 = s1, sentence2 = s2, because = null, becauseTarget = null, becauseSpoken = null, heroReason = null, spoken = "$s1 $s2", pending = null))
        } else if (stripFetches) baseModel.copy(verdict = baseModel.verdict.copy(pending = null)) else baseModel
    }
    // Kracht (ADR 0015 section 6): one door when advice is open, first among the doors; re-read on a visit unless it is fresh.
    LaunchedEffect(strength, visit) { strength?.overview?.reloadIfStale() }
    val advice = (strength?.overview?.state?.collectAsState()?.value as? LoadState.Data)?.value
    // D78: "Alle cijfers en de methode" sits behind the disclosure with the answers; the other doors stay visible.
    val numbersDoor = TodayDoor(model.door, model.doorPreview) { open(TodaySub.Numbers) }
    val doors = listOfNotNull(
        // BL-265 (v5 §13.1 row 9, §13.2): "Vraag je coach" is the first row, always (Kracht and the draft door arrive late and push only what is
        // under them), a plain row like the others, no glyph; with the coach off the page it opens says so and how to turn him on.
        TodayDoor(lang.plan["chat.placeholderShort"], null, tag = TodayTags.COACH_LINE) { onOpen("coach:focus") },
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
    // v5 §13.5: while the check-in holds the slot the five words stand open (one tap checks in); the card stays open for the visit, so a
    // finished check-in shows its "✓ Meegenomen" line and collapses on the next visit as before; "Wijzig" opens it at once.
    // v5 §13.5: also while the day's queue holds a save that runs, waits or failed (the visit before left it so), whatever the status says;
    // once held it stays open for this visit (the card keeps its height), and the next visit collapses it as before.
    val queueView by remember(status) { store.checkinQueue(status) }.view.collectAsState()
    val holdsNow = queueView.holds
    val heldInVisit = remember(visit, status.date) { mutableStateOf(holdsNow) }
    LaunchedEffect(holdsNow) { if (holdsNow) heldInVisit.value = true }
    val checkinOpen = CheckinCard.open(doneAtStart, checkExpanded.value, holdsNow || heldInVisit.value)
    // R13: proposal → Sunday draft → Aan de slag, once the check-in has collapsed.
    // D6 (ADR 0024 §4.1): while the verdict shows its pending "Nu ophalen", the card's action is Secondary.
    val quiet = blocked == null && model.verdict.pending != null
    // E40: for mode ≠ CONNECTED the next-step card sits after the check-in (which stays the first read), also while it is open.
    val scroll = rememberScrollState(LocalInitialScroll.current)
    val atTop by remember { derivedStateOf { scroll.value == 0 } }
    // ADR 0051 H10: change proposal, then the question about help with planning, then the Sunday draft, then Aan de slag. A change proposal ranks
    // above the question also while the open check-in hides it ([higher]); the question is the one card that passes the open check-in.
    val proposalCard = if (active.week) plan?.let { todayProposal(it, { onOpen("week") }, { onOpen("coach") }, Modifier.testTag(TodayTags.PROMPT)) } else null
    // H10: the question is not drawn before the first read of the week has ended (a proposal may still come); a failed read counts as ended.
    val weekState = plan?.thisWeek?.state?.collectAsState()?.value
    val weekPending = active.week && plan != null && weekState is LoadState.Loading
    // What holds the focus on this page: the cards whose answer lands later leave it where the person went ([PageFocus]).
    val pageFocus = remember { PageFocus() }
    val question = rememberPlanningCard(
        functions, visit, higher = proposalCard != null, weekPending = weekPending, atTop = atTop, onScreen = stripVisible, page = pageFocus, onOpenWeek = { onOpen("week") },
    )
    // ADR 0051 step 2 (H21, H22): the week message; Sunday's stands under the verdict, Monday's in the next-step place (it takes the question's rank, passes
    // the open check-in as the question does, and a change proposal ranks above it).
    // H21: when Sunday's message goes to nothing on the open page, the note that was held is asked for once (the flow says when).
    val message = rememberWeekMessage(plan, functions, visit, atTop, quiet, weekOn = active.week, page = pageFocus, onOpen = onOpen, onNoteDue = { store.note.reload() }, coach = coach)
    // H21: the evening note gives way to a message only on a Sunday, by the device's local day (never by the card's place).
    val noteGivesWay = WeekMessageRules.noteGivesWay(message.stands, plan?.todayDate() ?: "")
    // A refresh reads both weeks hard, keeping what stands when a read fails; with the card on it opens a front read.
    val frontRead: (Boolean) -> Unit = { noteReadToo -> message.frontRead?.invoke(noteReadToo) ?: plan?.reloadWeeksKeeping() }
    // H22: ↻, "Nu ophalen" and ⌘R on Vandaag read the weeks when their fetch has ENDED, whatever came of it; the pull does so at once.
    val fetchEnded by rememberUpdatedState { frontRead(false) }
    LaunchedEffect(store) {
        var seen = store.frontFetches.value
        store.frontFetches.collect { n -> if (n != seen) { seen = n; fetchEnded() } }
    }
    val next = question ?: message.monday ?: if (checkinOpen && !checkinFirst) null else (
        // Weekplan off: no proposal and no draft door (the setup card, a different thing, stays).
        (proposalCard ?: if (active.week) draftCard(plan, onOpen, quiet) else null)
            ?: setupCard(coach, onOpen, quiet)
        )
    // Step-C1 review nit: during the key's first read the verdict area is held (a band), so a blocked card never replaces a verdict
    // that was already drawn ("nothing above jumps").
    val keyFirstRead = modeFirstRead || (garmin != null && garmin.connection.state.collectAsState().value is LoadState.Loading)
    val bottom = LocalBottomClearance.current
    val density = LocalDensity.current
    val ax = Gc.a11y.accessibilitySize
    // ADR 0027 §6, N9: Vandaag never jumps while the person reads. A note that arrives (or goes) while the page is scrolled down is
    // taken once the page is back at the top (below, with the direction); the card is only inserted or removed there.
    val noteState = store.note.state.collectAsState().value
    // The whole note travels: the eyebrow's time and the workout it asks about never belong to another note than the text shown.
    val readyNote = (noteState as? LoadState.Data)?.value?.takeIf { it.status == NoteStatus.READY }
    var shownNote by remember(store) { mutableStateOf(readyNote) }
    val latestNote by rememberUpdatedState(readyNote)
    val noteAnswered by rememberUpdatedState(noteState is LoadState.Data)
    val noteAnswers by store.noteFeel.answers.collectAsState()
    // Keyed on the load state, not the text: a load that answers the same text still counts as "the next load".
    LaunchedEffect(noteState) { if (scroll.value == 0) shownNote = readyNote }
    // ADR 0024 §4.5 (D78): the order follows the weight direction the person chose (LOSE/GAIN = goal order). Until the profile has
    // answered the page uses the direction this device last saw (none yet = day order), so nothing jumps when it loads late; a changed
    // direction is applied only at the top of the page, like the note.
    val profile = (coach?.profile?.state?.collectAsState()?.value as? LoadState.Data)?.value
    val liveDirection = if (profile != null) FoodText.profileDirection(profile) else device.direction
    val latestDirection by rememberUpdatedState(liveDirection)
    var shownDirection by remember { mutableStateOf(liveDirection) }
    LaunchedEffect(profile) { if (profile != null) device.rememberDirection(liveDirection) }
    LaunchedEffect(liveDirection) { if (scroll.value == 0) shownDirection = liveDirection }
    // Back at the top: what waited while the page was scrolled counts now, without another read (the note: #345).
    LaunchedEffect(scroll, store) {
        snapshotFlow { scroll.value == 0 }.collect { atTop ->
            if (atTop) {
                shownDirection = latestDirection
                // A read that failed or still runs is no answer: what stands stays (N9).
                if (noteAnswered) shownNote = latestNote
            }
        }
    }
    val goalOrder = TodayGoal.goalOrder(shownDirection)
    var moreOpen by remember { mutableStateOf(device.moreOpen) }
    val toggleMore = { moreOpen = !moreOpen; device.moreOpen = moreOpen }
    // ADR 0027 §2, §6: the note is read again on a visit (when stale) and on pull, not after a check-in (store.reread never reads it).
    LaunchedEffect(store, visit) { store.note.reloadIfStale() }
    CairnPullBox(
        // H22: the pull opens a front read at once: BOTH weeks (the message is on either), a failed read keeps what stands, and the answer may put the message in.
        refreshing = syncing, onRefresh = { store.fetchNow(); store.note.reload(); frontRead(true); plan?.weight?.reload(); food?.reloadRow() },
        fetchingLabel = v4.fetching, enabled = !noGarmin,
    ) {
        var container by remember { mutableStateOf<LayoutCoordinates?>(null) }
        BoxWithConstraints(Modifier.fillMaxSize().onGloballyPositioned { container = it }.onFocusEvent { pageFocus.changed(it) }) {
            // R12: below this the screen starts at [TodayFit.SHORT_START], so the four answers stay above the tab bar.
            val short = maxHeight - bottom < DECK_FOLD
            // ADR 0024 §4.1 (step-C1 review) and v5 §13.4 (amendment 2026-12-16): while the check-in holds the slot its energy track must end
            // 8 pt above the tab bar. Measured, not guessed: when the track ends lower, take the next step of [TodayFit] (the three trims; the
            // readout charts and the wide gaps; the reason line leaves the hero; the deck sentence goes under the check-in; compact: the
            // readouts keep their values but not their lines, and the spacing above the track tightens; measured on the iPhone SE, whose
            // floating tab bar starts at 584 of 667). Only up within a visit and a window height (content that loads late only grows), and
            // only at the top of the page (a scrolled page says nothing). Each step changes the layout, so the track is measured again after it.
            // Part 2 (the check-in card, v5 §13.5): the measured target becomes the row of five words, TodayTags.ENERGY, on every state.
            // Never a step at an accessibility text size, not even the start of a short screen (§13.4: there the line wraps and stays).
            var fit by remember(visit, maxHeight, ax) { mutableStateOf(TodayFit.start(short, ax)) }
            // M7: while the week message stands the ladder stays at step 0 (it would take reason and charts away for nothing).
            val level = WeekMessageRules.foldStep(fit, message.stands)
            val compact = TodayFit.compact(level)
            // The tab bar's top is `bottom - 16` above the viewport's foot (the clearance is the bar + 16); the track ends 8 pt above it.
            val limitPx = with(density) { (maxHeight - bottom + 8.dp).toPx() }
            val onTrack: (LayoutCoordinates) -> Unit = { track ->
                val box = container
                // Not at an accessibility size: there the answers may scroll (only their order is pinned) and nothing is dropped; the line wraps and stays.
                if (!ax && !message.stands && box != null && box.isAttached && track.isAttached && scroll.value == 0 && fit < TodayFit.LAST) {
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
                    // ADR 0014 S31.5: the reason stands in one place: the hero while it keeps its line, else the why card. Two columns (§14)
                    // keep it in the hero always, also when the window is low: their fold is not measured.
                    val heroKept = TodayFit.heroKeepsReason(model.verdict, level, wide)
                    val cardReason = TodayLine.cardReason(model.verdict, heroKept)
                    // D92: on a phone-sized column the because line and `nog.honest` stay with the verdict when the check-in sits right
                    // under it (checkinFirst); the why card then holds Past / Liever niet only.
                    val whyInHero = checkinFirst && !wide
                    val verdict: @Composable () -> Unit = {
                        if (blocked != null) BlockedKeyCard(blocked, reason, onOpen)
                        else if (keyFirstRead) Box(Modifier.fillMaxWidth().height(112.dp).background(Gc.colors.surface2, Gc.shapes.inner))
                        else Column {
                            // D6 (o3-fixes-2 A5): above a verdict the banner's "Instellen" is Secondary; the screen keeps one Primary.
                            if (banner != null) BlockedKeyCard(banner, reason, onOpen, Modifier.padding(bottom = 16.dp), actionKind = ActionKind.Secondary)
                            VerdictHeader(
                                model.verdict, store, onReadiness = { open(TodaySub.Numbers) }, onBecause = { open(TodaySub.parse(it)) },
                                deck = wideType || TodayFit.deckInHero(level), wideType = wideType, compact = compact,
                                reason = if (heroKept) model.verdict.heroReason else null,
                            )
                            if (whyInHero) VerdictDetails(model.verdict, { open(TodaySub.parse(it)) }, reason = cardReason)
                        }
                    }
                    val planBlock: @Composable (Modifier) -> Unit = { m -> if (blocked == null && active.week) PlanBlock(plan, if (active.food) food else null, foodAdd, eaten, onOpen, m, status = status, tight = TodayFit.trimmed(level), visible = stripVisible) }
                    // The order of the blocks (v5 §13.1, §14): at large text (an accessibility size, or the switch "Grote letters en veel contrast",
                    // which sets the same flag) the check-in card stands right under the hero and the next-step card has its own place after the plan.
                    val columnOrder = TodayLayout.column(goalOrder, checkinFirst, ax, message = message.sunday != null)
                    val wideOrder = TodayLayout.wide(checkinFirst, ax, message = message.sunday != null)
                    val nextInCheckin = TodayLayout.nextInCheckin(if (wide) wideOrder.first + wideOrder.second else columnOrder)
                    // BL-265: "Er doet iets pijn" is a row of the Even checken card in every state of it; the coach's door is the doors card's first row.
                    val onNewSpot = { onOpen(SPOT_ADD) }
                    val slot: @Composable (Modifier) -> Unit = { m ->
                        // The next-step card stands UNDER the check-in card, collapsed or not (it only shows while the card is collapsed, or on a call from
                        // the check-in alone); where the order has the card of its own (large text) it is not drawn here.
                        val nextHere = if (nextInCheckin) next else null
                        Column(m.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            if (checkinOpen) {
                                CheckInPanel(
                                    model, status, store, rail = wide, open = open, onOpen = onOpen, collapsed = false, onExpand = {},
                                    modifier = Modifier.testTag(TodayTags.PROMPT), onTrack = if (wide) null else onTrack, compact = compact, onNewSpot = onNewSpot,
                                    canAskCoach = canAskCoach, onAskCoach = { onOpen(COACH_CHECKIN) }, scroll = scroll, area = { container },
                                )
                                // ADR 0051: the question passes the open check-in at any time; the other cards only under a check-in first.
                                nextHere?.invoke()
                            } else if (checkinFirst) {
                                // E40: the answered check-in first, then the next-step card.
                                CheckInPanel(
                                    model, status, store, rail = false, open = open, onOpen = onOpen, collapsed = true, onExpand = { checkExpanded.value = true },
                                    modifier = Modifier.testTag(TodayTags.PROMPT), onNewSpot = onNewSpot,
                                )
                                nextHere?.invoke()
                            } else {
                                // The answered check-in: one line with Wijzig, "Er doet iets pijn" and "Dagboek ›"; the next-step card under it.
                                CheckInPanel(
                                    model, status, store, rail = false, open = open, onOpen = onOpen, collapsed = true, onExpand = { checkExpanded.value = true },
                                    modifier = if (next == null) Modifier.testTag(TodayTags.PROMPT) else Modifier, onNewSpot = onNewSpot,
                                )
                                nextHere?.invoke()
                            }
                        }
                    }
                    Column {
                        // Redesign R2: under the SwiftUI shell the toolbar has Instellingen; the circle is only the Compose chrome's (phone).
                        // Design pass S10: no settings circle, also not in the Compose chrome (the snapshot host; Instellingen is the toolbar's).
                        TopLine(model.verdict, syncing, { store.fetchNow(front = true) }, compact, plain = noGarmin || firstHeadline, trim = TodayFit.trimmed(level), readout = readout)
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
                        val gap = TodayFit.gap(level).dp
                        val readouts: @Composable (Modifier) -> Unit = { m -> Readouts(food, plan, onOpen, m, charts = TodayFit.charts(level), lines = !compact, direction = shownDirection, active = active) }
                        // ADR 0027 §6: the coach's note, only while READY (a failed or empty read draws nothing); its eyebrow carries the time it was
                        // written (V5-2 §15.6). The first sync: the coach reads himself in, a plain line (not the note card, D94).
                        val noteBlock: @Composable (Modifier) -> Unit = { m ->
                            if (coachReading) {
                                Text(
                                    lang.onboarding["today.coachReading"], style = Gc.type.subheadRegular, color = Gc.colors.ink2,
                                    modifier = m.testTag(TodayTags.COACH_READING),
                                )
                            } else shownNote?.let { note ->
                                val text = note.text ?: return@let
                                val asked = note.feelAsk?.activityId
                                CoachNoteCard(
                                    text, note.writtenAt, { onOpen("coach:focus") }, m,
                                    answer = asked?.let { noteAnswers[it] ?: NoteAnswer() }, onFeel = { feel -> asked?.let { store.noteFeel.save(it, feel) } },
                                    onChange = { asked?.let(store.noteFeel::reopen) },
                                )
                            }
                        }
                        val whyModel = if (whyInHero) model.verdict.copy(because = null, becauseTarget = null, becauseSpoken = null, honest = null, known = null, learningRows = emptyList(), note = null) else model.verdict
                        val whyFits = if (model.verdict.pending == null) model.verdict.fits else emptyList()
                        // D78: the answers, Bij jou gezien and "Alle cijfers" sit behind one disclosure, the last row of the doors card, closed by default.
                        // D92: no disclosure without a Garmin (everything in it needs one; no disclosure without content, D50); E37: and under every
                        // CHECKIN call, PENDING included.
                        val doorsBlock: @Composable (Modifier) -> Unit = { m ->
                            MoreDisclosure(moreOpen, toggleMore, m, doors = doors, disclosure = disclosure, scroll = scroll, area = { container }) {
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
                                    if (!wideType && !TodayFit.deckInHero(level) && blocked == null && model.verdict.sentence1 != null) {
                                        Text(model.verdict.sentence2, style = Gc.type.verdictAct, color = Gc.colors.ink, modifier = Modifier.padding(top = 24.dp).semantics { hideFromAccessibility() })
                                    }
                                }
                                // Large text: the next-step card alone, after the plan (a block that draws nothing leaves no gap).
                                TodayBlock.NEXT -> next?.let { n -> Box(m) { n() } }
                                TodayBlock.MESSAGE -> message.sunday?.let { s -> Box(m) { s() } }
                                // H21: on a Sunday the message and the evening note are not drawn together, also not a note that is still held.
                                TodayBlock.NOTE -> if (!noteGivesWay) noteBlock(m)
                                TodayBlock.WHY -> if (blocked == null) WhyCard(whyModel, whyFits, { open(TodaySub.parse(it)) }, reason = if (whyInHero) null else cardReason, modifier = m)
                                TodayBlock.BODY -> if (TodayLayout.bodyShown(model.healing)) OpenSpots(model.healing, open, m)
                                TodayBlock.DOORS -> doorsBlock(m)
                            }
                        }
                        if (wide) {
                            // §14: left hero, why, plan, Even checken; right note, tiles, Je lijf, doors. Each column is a traversal group, the left
                            // one first, so the spoken order is the visual one (the whole left column before the right).
                            val (left, right) = wideOrder
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                                Column(Modifier.weight(1f).semantics { isTraversalGroup = true; traversalIndex = 0f }) {
                                    // key(b): a block that changes place (large text on or off during a visit) keeps its state, e.g. the opened spots.
                                    left.forEachIndexed { i, b -> key(b) { block(b, if (i == 0) Modifier else Modifier.padding(top = gap)) } }
                                }
                                // Any of these can draw nothing, the first ones too: no note, no tiles (#346: the tiles then started one gap below the hero).
                                GapColumn(gap, Modifier.weight(1f).semantics { isTraversalGroup = true; traversalIndex = 1f }) {
                                    right.forEach { b -> key(b) { Column(Modifier.fillMaxWidth()) { block(b, Modifier) } } }
                                }
                            }
                        } else {
                            // The phone and the capped column (§13.1): the order is `TodayLayout.column`; a block that draws nothing leaves no gap.
                            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
                                Column(Modifier.then(if (tier == TodayTier.COLUMN) Modifier.widthIn(max = TodayLayout.COLUMN_MAX.dp) else Modifier).fillMaxWidth()) {
                                    val order = columnOrder
                                    order.forEachIndexed { i, b ->
                                        // Step 1 of the fold: the hero to the block under it is 4 (v5 §13.4); not in compact (gap 4 already).
                                        val top = if (i == 1 && order[0] == TodayBlock.HERO && TodayFit.trimmed(level)) minOf(gap, TodayFit.heroGap(level).dp) else gap
                                        key(b) { block(b, if (i == 0) Modifier else Modifier.padding(top = top)) }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/** A column with [gap] between the children that draw something: one without height takes no gap, wherever it stands. */
@Composable
private fun GapColumn(gap: Dp, modifier: Modifier = Modifier, content: @Composable () -> Unit) = Layout(content, modifier) { measurables, constraints ->
    val placed = measurables.map { it.measure(constraints.copy(minWidth = 0, minHeight = 0)) }
    var bottom = 0
    val tops = placed.map { p ->
        val top = if (p.height > 0 && bottom > 0) bottom + gap.roundToPx() else bottom
        bottom = top + p.height
        top
    }
    layout(constraints.constrainWidth(placed.maxOfOrNull { it.width } ?: 0), constraints.constrainHeight(bottom)) {
        placed.forEachIndexed { i, p -> p.placeRelative(0, tops[i]) }
    }
}

/** "Zondag 22 november · Bijgewerkt 07:12 ↻" (D16). */
@Composable
private fun TopLine(v: VerdictModel, syncing: Boolean, onFetch: () -> Unit, compact: Boolean = false, plain: Boolean = false, trim: Boolean = false, readout: String? = null) {
    // The fold's first step (v5 §13.4) takes the air under the eyebrow row; the 44 pt target is not touched (a child placed outside its
    // parent's bounds loses its hits in Compose, so the row does not shrink to 36: 6 pt of the 8 come from the padding).
    Row(Modifier.fillMaxWidth().padding(bottom = if (compact || trim) 0.dp else 6.dp).testTag(TodayTags.DATE), verticalAlignment = Alignment.CenterVertically) {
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
        } else Box(Modifier.weight(1f)) { UpdatedButton(readout?.let { " · $it" } ?: v.topRest, syncing, onFetch, lead = v.topBold, failed = readout != null && readout != v.topRest.removePrefix(" · ")) }
    }
}

/**
 * The verdict (v4 §3): stair + word · Gereedheid N › → headline (760 wdth 86) + deck (440), one ink → because. [deck] = false leaves
 * the deck sentence out of the headline (a short screen: R12 moves it below the fold); the spoken sentence keeps it.
 */
@Composable
private fun VerdictHeader(
    v: VerdictModel, store: TodayStore, onReadiness: () -> Unit, onBecause: (String) -> Unit,
    deck: Boolean = true, wideType: Boolean = true, compact: Boolean = false, reason: ReasonLine? = null,
) {
    val c = Gc.colors
    // v5 §4: the readiness call (the stair step, StatusText.stepOf) colours the hero; no call = the same panel (padding, radius) in `surface`,
    // so nothing shifts when the call arrives (lead ruling 2026-12-07).
    val tone = c.dayTone(v.stair.step)
    val ink = tone?.ink ?: c.ink
    val ink2 = tone?.ink2 ?: c.ink2
    // "Gereedheid 83 ›" is never larger than the day word beside it: the verdict under both is the first read (#327).
    val readinessStyle = Gc.type.subhead.atMost(Gc.type.dayWord)
    Column {
    // V5-3: the hero's controls draw no pressed state.
    androidx.compose.runtime.CompositionLocalProvider(dev.opencoach.mobile.ui.components.LocalGcPressFill provides false) {
    Column(Modifier.testTag(TodayTags.HERO).dayHero(tone?.fill ?: c.surface, wide = wideType, tight = compact, lineLast = reason != null)) {
        StairRow {
            Box(Modifier.testTag(TodayTags.STAIR)) { StairWord(v.stair.step, v.stair.word, tone = tone) }
            // A2: no Gereedheid row under a CHECKIN call (there is no Garmin readiness to follow).
            if (v.readinessShown) Row(
                Modifier.heightIn(min = 44.dp).gcClickable(role = Role.Button, enabled = v.readinessKnown, onClick = onReadiness)
                    .spokenOnce("${v.readinessLabel} ${v.readinessValue}"),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    buildAnnotatedString {
                        append("${v.readinessLabel} ")
                        withStyle(SpanStyle(fontWeight = FontWeight(640), color = ink)) { append(v.readinessValue) }
                        // At an accessibility size the › is part of the text, so it goes to the next line with the number, never alone (320 pt, #283).
                        if (v.readinessKnown && Gc.a11y.accessibilitySize) withStyle(SpanStyle(color = if (tone != null) ink2 else c.ink3)) { append(Char(0xA0).toString() + "›") }
                    },
                    style = readinessStyle,
                    color = ink2,
                )
                if (v.readinessKnown && !Gc.a11y.accessibilitySize) Text(" ›", style = readinessStyle, color = if (tone != null) ink2 else c.ink3)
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
                if (p.words) Text(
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
                    GcButton(p.fetch, { store.fetchNow(front = true) }, kind = ActionKind.Primary, busy = syncing, spoken = if (syncing) p.fetching else null)
                }
                if (p.words) Text(p.hint, style = Gc.type.subheadRegular, color = c.ink2)
            }
        }
        }
        // V5-2 §13.1: the hero is the verdict alone; "Vooral door", Past / Liever niet and the notes live in the why card (WhyCard).
        // A Column, never a Box: body() emits the headline and the pending block, and a Box drew them on top of each other.
        Column(Modifier.testTag(TodayTags.HERO_VERDICT)) { body() }
        // ADR 0014 S31 (v5 §4): the reason for the advice, one link of at least 44 pt, 15 pt ink2 with the named movers in ink 600,
        // wrapping, never truncated; it takes its height from the hero's own bottom padding (`lineLast`).
        if (reason != null) HeroReason(reason, ink, ink2, onBecause)
    }
    }
    }
}

/**
 * The hero's first line: the stair word left and "Gereedheid 66 ›" right, at least 12 apart (#309; the web's `.v3-eyebrow` wraps the same way).
 * When they do not fit beside each other (a narrow screen, a large text size) the second one starts at the left on its own line; at an
 * accessibility size always, because side by side it broke inside the word.
 */
@Composable
private fun StairRow(content: @Composable () -> Unit) {
    val stacked = Gc.a11y.accessibilitySize
    Layout(content, Modifier.fillMaxWidth()) { measurables, constraints ->
        val free = constraints.copy(minWidth = 0, minHeight = 0)
        val items = measurables.map { it.measure(free) }
        val beside = items.size < 2 || (!stacked && items.sumOf { it.width } + 12.dp.roundToPx() <= constraints.maxWidth)
        val height = if (beside) items.maxOfOrNull { it.height } ?: 0 else items.sumOf { it.height }
        layout(constraints.maxWidth, height) {
            var y = 0
            items.forEachIndexed { i, p ->
                if (beside) p.placeRelative(if (i == 0) 0 else constraints.maxWidth - p.width, (height - p.height) / 2)
                else { p.placeRelative(0, y); y += p.height }
            }
        }
    }
}

/** The hero's reason line (S31): plain text with its target, or a link with the " ›" drawn and the page named in the spoken label. */
@Composable
private fun HeroReason(reason: ReasonLine, ink: Color, ink2: Color, onBecause: (String) -> Unit) {
    val target = reason.target
    val plain = remember(reason) { reason.rich.joinToString("") { it.text } }
    val click = if (target != null) Modifier.gcClickable(role = Role.Button) { onBecause(target) } else Modifier
    Box(
        Modifier.fillMaxWidth().testTag(TodayTags.HERO_REASON).heightIn(min = 44.dp).then(click)
            .semantics(mergeDescendants = true) { contentDescription = reason.spoken ?: plain },
        contentAlignment = Alignment.CenterStart,
    ) {
        Text(
            buildAnnotatedString {
                reason.rich.forEach { p ->
                    if (p.bold) withStyle(SpanStyle(fontWeight = FontWeight(600), color = ink)) { append(p.text) } else append(p.text)
                }
                if (target != null) append("${Char(0xA0)}›")
            },
            style = Gc.type.subheadRegular, color = ink2,
            // A-M2: 11 above and below the words (as the web's .v5-reason): a one-line reason keeps its 44, a wrapped one never stands on the
            // hero's bottom padding or against the headline above.
            modifier = Modifier.padding(vertical = 11.dp).clearAndSetSemantics { },
        )
    }
}

/**
 * V5-2 §13.1 row 7 (the web's why card): "Vooral door" (a link to the first mover's page), the honest foot line, "Bekend", the learning
 * rows and the rest note, then Past / Liever niet, in one `surface` card with the same grammar as the others. Absent without content.
 */
@Composable
private fun WhyCard(v: VerdictModel, fits: List<FitRow>, onBecause: (String) -> Unit, reason: ReasonLine?, modifier: Modifier = Modifier) {
    val above = reason != null || v.honest != null || v.known != null || v.learningRows.isNotEmpty() || v.note != null
    if (!above && fits.isEmpty()) return
    // B5 (system.md 15.2): "Al bekend" and the labels of Past / Liever niet are ONE group: one column, as wide as the longest label plus 12.
    val t = LocalLang.current.v3
    val larger = Gc.a11y.scale(dev.opencoach.mobile.ui.theme.TextStyleKey.Body) > 1f
    val groupColumn = dev.opencoach.mobile.ui.components.labelColumnWidth(
        (if (v.known != null) listOf(t.knownLabel) else emptyList()) + fits.map { it.label }, Gc.type.subhead,
    )
    val column = if (larger) groupColumn else null
    Panel(modifier.testTag(TodayTags.WHY)) {
        VerdictDetails(v, onBecause, reason = reason, first = true, labelColumn = column)
        if (fits.isNotEmpty()) FitsList(fits, Modifier.padding(top = if (above) 14.dp else 0.dp), column = column)
    }
}

/**
 * The because line (ADR 0014 S9a). With a target it is ONE link to the first mover's page: the plain line + " ›" in ink3, a 44 pt
 * target, spoken as the line plus "Opent {page}.". Without one (energy, the sentence of a state, S31.6) it is plain text, read as it
 * stands: nothing else on the page says it. Compose has no link role: the app's links (the doors) are Role.Button.
 */
@Composable
private fun BecauseLine(reason: ReasonLine, onBecause: (String) -> Unit, modifier: Modifier = Modifier) {
    val pieces = reason.rich
    val target = reason.target
    val spoken = reason.spoken
    if (target == null || spoken == null) {
        val plain = remember(pieces) { pieces.joinToString("") { it.text } }
        RichText(pieces, Gc.type.body, modifier = modifier.testTag(TodayTags.BECAUSE_PLAIN).clearAndSetSemantics { contentDescription = plain })
        return
    }
    Box(
        modifier.testTag(TodayTags.BECAUSE).heightIn(min = 44.dp).gcClickable(role = Role.Button) { onBecause(target) }
            .semantics(mergeDescendants = true) { contentDescription = spoken },
        contentAlignment = Alignment.CenterStart,
    ) {
        RichText(pieces, Gc.type.body, suffix = "${Char(0xA0)}›", modifier = Modifier.clearAndSetSemantics { })
    }
}

/**
 * What explains the verdict: the because line, "Bekend", the learning rows and the note. On the phone they sit under the prompt slot
 * (R12: the four answers come first; the explanation leads into the answers it summarises); wide, they stay in the verdict.
 */
@Composable
private fun VerdictDetails(v: VerdictModel, onBecause: (String) -> Unit, reason: ReasonLine?, first: Boolean = false, labelColumn: Dp? = null) {
    val c = Gc.colors
    val t = LocalLang.current.v3
    Column {
        if (reason != null) BecauseLine(reason, onBecause, Modifier.padding(top = if (first) 0.dp else 10.dp))
        // ADR 0033 E6, D92: a foot line, ink2, no rule, no link, never boxed; the verdict's spoken label already ends in it. o3-fixes-2 A6 (as
        // the web): directly under the because line, before the rest note.
        v.honest?.let { Text(it, style = Gc.type.subheadRegular, color = c.ink2, modifier = Modifier.padding(top = 10.dp).testTag(TodayTags.HONEST).semantics { hideFromAccessibility() }) }
        v.known?.let { k ->
            Column(Modifier.padding(top = 12.dp)) {
                Hairline()
                // At an accessibility size the label stands above its text: an 86 pt column left the text a column of one word (#327).
                if (Gc.a11y.accessibilitySize) Column(Modifier.padding(top = 10.dp)) {
                    Text(t.knownLabel, style = Gc.type.subhead, color = c.ink2)
                    RichText(k, Gc.type.subheadRegular, color = c.ink)
                } else Row(Modifier.padding(top = 10.dp)) {
                    Text(t.knownLabel, style = Gc.type.subhead, color = c.ink2, modifier = Modifier.width(labelColumn ?: dev.opencoach.mobile.ui.components.labelColumnWidth(t.knownLabel, Gc.type.subhead)))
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

// ---- The answers ----

/** The key of a trend's mini chart: the "je normaal" swatch of its band (the metric's tint and hue) or sleep's "— nodig" line. */
@Composable
private fun TrendKey(t: TrendModel, v4: V4Dict) {
    when (t) {
        is TrendModel.LoadBars -> NormalKey(Metric.LOAD)
        is TrendModel.HrvLine -> NormalKey(Metric.HRV)
        is TrendModel.SleepBars -> Text("— ${v4.need}", style = Gc.type.chartKey, color = Gc.colors.ink2)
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
            PressRow(onClick = { open(TodaySub.DomainPage(a.domain)) }, label = a.spoken) {
                Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 12.dp, top = 12.dp, bottom = 13.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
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
                    if (a.line.isNotEmpty()) RichText(a.line, Gc.type.subheadRegular, modifier = Modifier.padding(top = 4.dp, end = 20.dp))
                }
            }
            if (a.domain == Domain.PERFORMING) model.week?.let { WeekRowPhone(it, open) }
        }
    }
}

/**
 * D78: the open spots ("Linkerknie · dag 2 · Bijna weg ›") under Past / Liever niet, outside the disclosure, in day and goal order.
 * BL-265: only with an open spot ([TodayLayout.bodyShown]); "Er doet iets pijn" is a row of the check-in card now.
 */
@Composable
private fun OpenSpots(h: HealingLineModel, open: (TodaySub) -> Unit, modifier: Modifier = Modifier) {
    // V5-2 §13.1 row 8: Je lijf is its own card (never loose on the canvas); the web's body card.
    Panel(modifier.testTag(TodayTags.SPOTS), padding = false) {
        SpotRows(h, open, rule = false)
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

/** A spot row's least height: a 44 pt hit row (a wrapped row grows past it, with 4 pt padding above and below its text). */
internal val SPOT_ROW_MIN = 44.dp

/**
 * Phone: each spot is its own row in the Je lijf card (D7): at least [SPOT_ROW_MIN], its own ›. "Er doet iets pijn" is not here any more
 * (BL-265: it is a row of the check-in card). Shared with the workout detail's feel block (D82, notifications.md 3.1): a tap opens the
 * spot's page through the `spot:<part>` door.
 */
@Composable
internal fun SpotRows(h: HealingLineModel, open: (TodaySub) -> Unit, rule: Boolean = true) {
    val c = Gc.colors
    if (rule) DashedRule(Modifier.padding(horizontal = 16.dp))
    Column(Modifier.padding(vertical = 2.dp)) {
        // Design v5 §13.2 (p1-app-rulings #80): a `hair` line between the rows, inset by the padding on both sides, none on top and none after the last.
        h.lines.forEachIndexed { i, l ->
            if (i > 0) Hairline(Modifier.padding(horizontal = 16.dp).testTag(TodayTags.SPOT_HAIR + i))
            PressRow(onClick = { open(TodaySub.Spot(l.part)) }, label = l.spoken) {
                Row(
                    Modifier.fillMaxWidth().heightIn(min = SPOT_ROW_MIN).padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    // Under each other the parts take more lines: the mark stays beside the first, the spot's name.
                    val line = with(LocalDensity.current) { partStyle(Gc.type.subheadRegular).run { fontSize.toDp() * lineHeight.value } }
                    val markSize = gcIconSize(14.dp)
                    MarkGlyph(l.mark, (if (Gc.a11y.accessibilitySize) Modifier.align(Alignment.Top).padding(top = maxOf(0.dp, (line - markSize) / 2)) else Modifier).size(markSize).testTag(TodayTags.SPOT_MARK + l.part))
                    val strong = SpanStyle(fontWeight = FontWeight(600), color = c.ink)
                    val m = Modifier.weight(1f).padding(start = 8.dp)
                    // At an accessibility size each part has its own line: "Linkerknie ·" did not fit and broke the word (#312).
                    if (Gc.a11y.accessibilitySize) StackedParts(
                        listOfNotNull(AnnotatedString(l.name, strong), AnnotatedString(l.day), l.word?.let { AnnotatedString(it, strong) }),
                        spoken = l.spoken, name = l.part, style = Gc.type.subheadRegular, color = c.ink2, modifier = m,
                    ) else Text(
                        buildAnnotatedString {
                            withStyle(strong) { append(l.name) }
                            // A line never starts with the dot: it stays with the part before it (#312).
                            append(dotsBound(" · ${l.day}"))
                            l.word?.let { w ->
                                append(dotsBound(" · "))
                                withStyle(strong) { append(w.replace(' ', Char(0xA0))) }
                            }
                        },
                        style = Gc.type.subheadRegular,
                        color = c.ink2,
                        modifier = m,
                        onTextLayout = probeLayout(l.part),
                    )
                    Chevron()
                }
            }
        }
        val more = h.more
        val morePart = h.morePart
        if (more != null && morePart != null) {
            if (h.lines.isNotEmpty()) Hairline(Modifier.padding(horizontal = 16.dp).testTag(TodayTags.SPOT_HAIR + "more"))
            PressRow(onClick = { open(TodaySub.Spot(morePart)) }) {
                Row(Modifier.fillMaxWidth().heightIn(min = SPOT_ROW_MIN).padding(start = 24.dp + gcIconSize(14.dp), end = 16.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(more, style = Gc.type.subheadRegular, color = c.ink, modifier = Modifier.weight(1f))
                    Chevron()
                }
            }
        }
    }
    // No closing hairline: the rows sit in the Je lijf card, whose own edge closes them (a trailing rule ran along the rounded corner).
}

/**
 * "Er doet iets pijn" (v5 §13.2, BL-265): a plain row of the check-in card, in every state of it. Label 17/600 `ink`, under it one line of 13
 * `ink2` ([NewSpotLine]: `spot.newSub`, or the tick and "Vandaag gemeld: …" once a spot began today), `›` `ink3` centred on the two lines, 10 above
 * and below, the whole row is the target; no glyph, no hue, no button look. One button for a screen reader: the label, then the line.
 * The card's 16 side padding in every state; the hairline above it is the card's ([hairline]), none when it is the only row.
 */
@Composable
private fun NewSpotEntry(status: Status, onNew: () -> Unit, hairline: Boolean) {
    val lang = LocalLang.current
    val c = Gc.colors
    val line = remember(status, lang) { NewSpotRow.line(status, lang) }
    val spoken = remember(status, lang) { NewSpotRow.spoken(status, lang) }
    if (hairline) Hairline(Modifier.padding(horizontal = 16.dp))
    PressRow(onClick = onNew, modifier = Modifier.testTag(TodayTags.SPOT_NEW), label = spoken) {
        Row(Modifier.fillMaxWidth().heightIn(min = 44.dp).padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(lang.v3.spotNew, style = Gc.type.body.copy(fontWeight = FontWeight(600)), color = c.ink)
                Row(Modifier.padding(top = 2.dp), verticalAlignment = Alignment.Top) {
                    // The tick is drawn (as the check-in's own lines), never typed: the text node holds the words only.
                    if (line.reported) {
                        val tick = tickSize(Gc.type.footnote)
                        Icon(GcIcons.Check, contentDescription = null, tint = c.ink, modifier = Modifier.padding(top = tickTop(Gc.type.footnote, tick)).size(tick).testTag(TodayTags.SPOT_NEW_SUB + ".tick"))
                        Spacer(Modifier.width(tickGap(6)))
                    }
                    Text(line.text, style = Gc.type.footnote, color = c.ink2, modifier = Modifier.weight(1f, fill = false).testTag(TodayTags.SPOT_NEW_SUB))
                }
            }
            Chevron()
        }
    }
}

/** The fixed right column of every navigating row (§4 affordance): the thin chevron in ink3, 20 pt, as `GcListItem` draws it. */
@Composable
private fun Chevron() {
    Box(Modifier.width(gcIconSize(20.dp)).testTag(TodayTags.CHEVRON), contentAlignment = Alignment.CenterEnd) {
        Icon(GcIcons.ChevronRight, contentDescription = null, tint = Gc.colors.ink3, modifier = Modifier.size(gcIconSize(20.dp)))
    }
}

/** A row target whose press state is `surface2` on `surface` (100 ms, §4). */
@Composable
private fun PressRow(onClick: () -> Unit, modifier: Modifier = Modifier, label: String? = null, content: @Composable () -> Unit) {
    val c = Gc.colors
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    Box(
        modifier.fillMaxWidth().background(if (pressed) c.surface2 else Color.Transparent).pressable(source, onClick = onClick)
            // One button node with one label; the children (the sentence, the ›) are not spoken again.
            .then(if (label != null) Modifier.clearAndSetSemantics { contentDescription = label } else Modifier),
    ) { content() }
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
    if (Gc.a11y.accessibilitySize) MarkedHead(mark, a.label, Gc.type.subhead.copy(fontWeight = FontWeight(700)), hue)
    else Row(verticalAlignment = Alignment.CenterVertically) {
        MarkGlyph(mark, Modifier.size(gcIconSize(11.dp)))
        Text("  ${a.label}", style = Gc.type.subhead.copy(fontWeight = FontWeight(700)), color = hue)
    }
}

// ---- Even checken (D1–D7): always open, one track per question, tap = saved ----

/** The focus goes to the chosen word of a track (its requester is on that segment only); a track that has none chosen has nothing to focus. */
internal fun ClickFocus.focusSelected() {
    try { request() } catch (_: IllegalStateException) { /* no chosen word on screen: nowhere to go */ }
}

/**
 * The check-in card (v5 section 13.5). [collapsed]: the answered check-in as one line ("Meegenomen …") with "Wijzig" ([onExpand]) and
 * "Dagboek ›"; else the open card: the five words open, one tap = saved. Both have "Er doet iets pijn ›" ([onNewSpot]) as the first thing
 * after the questions, then the evening's journal row (BL-265: "Vraag je coach" is the doors card's first row now).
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
    /** The fold's step 5 on a short screen: less air above the energy track, the track at its 44 pt minimum. */
    compact: Boolean = false,
    /** BL-265: "Er doet iets pijn" (the body editor at the region picker, dated today), in every state of the card. */
    onNewSpot: () -> Unit = {},
    /** False when the coach is off or has no model, and on a CHECKIN call: the title row has no "Vertel het de coach ›". */
    canAskCoach: Boolean = false,
    onAskCoach: () -> Unit = {},
    /** The page's scroll (v5 section 13.5): the spots that open are moved clear of the tab bar. Null = the page is not moved. */
    scroll: ScrollState? = null,
    /** The scrolling area (between the status bar and the screen's bottom edge, inside the safe area): the page's movement is measured in it, not in the window. */
    area: () -> LayoutCoordinates? = { null },
) {
    val lang = LocalLang.current
    val v4 = lang.v4
    val m = model.strip
    val visit by store.visit.collectAsState()
    // D5: complete before this visit started = collapsed, unless opened again with Wijzig (then every question is asked again);
    // the questions stay fixed for the visit.
    val doneAtStart = remember(visit, status.date) { m.done }

    // The wrapper only names the card (the tests and the order of Vandaag measure it; the next-step card sits under it, not in it).
    Box(Modifier.testTag(TodayTags.CHECKIN_CARD)) {
    Panel(modifier, padding = false) {
        val editDoor = StatusText.checkinEditDoor(status, lang)
        // "Nothing to ask and nothing answered" (v5 §13.5): the one-row card; the pain row has no hairline above it then.
        val alone = CheckinCard.painRowAlone(status, collapsed, editDoor != null)
        if (alone) {
            // nothing above the pain row
        } else if (collapsed && editDoor != null) {
            // ADR 0033 E43: on a CHECKIN call the verdict above is the check-in; the card repeats nothing and is one door that opens it again.
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 2.dp).testTag(TodayTags.CHECKIN_EDIT)) {
                GcButton(editDoor, onExpand, chevron = true)
            }
        } else if (collapsed) {
            // The answered card (v5 §13.5): the drawn tick, a gap, then the sentence, whose next lines hang under its first word (as on the web);
            // at an accessibility size the sentence has the full width, "Wijzig" under it flush left, and "Meegenomen" may break at its point.
            val saved = m.saved
            val axNow = Gc.a11y.accessibilitySize
            val sentence: @Composable (Modifier) -> Unit = { mod ->
                if (saved != null) Row(mod, verticalAlignment = Alignment.Top) {
                    val ticked = saved.firstOrNull()?.mark == Mark.CHECK
                    // The sentence may be drawn one step smaller (the text layer, #77): the tick is centred on the first line as laid out.
                    var firstMid by remember { mutableStateOf<Float?>(null) }
                    if (ticked) {
                        val density = LocalDensity.current
                        val tick = tickSize(Gc.type.subheadRegular)
                        val top = firstMid?.let { with(density) { maxOf(0.dp, it.toDp() - tick / 2) } } ?: tickTop(Gc.type.subheadRegular, tick)
                        Icon(GcIcons.Check, contentDescription = null, tint = Gc.colors.ink, modifier = Modifier.padding(top = top).size(tick).testTag(TodayTags.CHECKIN_SAVED + ".tick"))
                        Spacer(Modifier.width(tickGap(6)))
                    }
                    val pieces = if (ticked) saved.map { if (it.mark == Mark.CHECK) it.copy(mark = null) else it } else saved
                    val breaks = rememberAxBreaksRich(pieces, Gc.type.subheadRegular)
                    RichText(
                        breaks.shown, Gc.type.subheadRegular, modifier = Modifier.weight(1f).then(breaks.measure).spokenAs(breaks.spoken, breaks.shown.plain()).testTag(TodayTags.CHECKIN_SAVED),
                        onTextLayout = { l -> if (l.lineCount > 0) ((l.getLineTop(0) + l.getLineBottom(0)) / 2f).let { if (firstMid != it) firstMid = it } },
                    )
                }
            }
            if (axNow) {
                Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 4.dp)) {
                    sentence(Modifier.fillMaxWidth())
                    GcButton(v4.change, onExpand, flush = true)
                }
            } else {
                // A-S6: 8 pt under the line, so the last words never stand on the divider below.
                Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    sentence(Modifier.weight(1f))
                    GcButton(v4.change, onExpand, Modifier.padding(start = 4.dp), flush = false)
                }
            }
        } else {
            val t = lang.v3
            val c = Gc.colors
            // The queue belongs to the day and the account, not to this card (v5 §13.5): the store holds it, this card only draws it. Leaving
            // the card (another tab, a spot page) changes nothing in it; a newer status fills in the tracks without an own tap, save or failure.
            val saver = remember(status) { store.checkinQueue(status) }
            val view by saver.view.collectAsState()
            // v5 §13.5 "a held answer is always on screen": a visit that starts while the queue holds anything opens as "Wijzig" does; a spot
            // held later in the visit (from a pushed spot page) is added at the end with its track open. Nothing goes within a visit.
            val heldAtStart = remember(visit, status.date) { view.heldKeys }
            val expanded = CheckinCard.expanded(doneAtStart, collapsed, heldAtStart)
            val seenHeld = remember(visit, status.date) { mutableStateOf(emptySet<String>()) }
            val heldInVisit = seenHeld.value + view.heldKeys
            LaunchedEffect(seenHeld, heldInVisit) { seenHeld.value = heldInVisit }
            // The questions of THIS visit, the answers the server already has, and the check-in's state at its start (fixed for the visit).
            val base = remember(visit, status.date, expanded) { CheckinCard.questions(status, expanded) }
            val questions = CheckinCard.withHeld(base, status, heldInVisit)
            val ids = rememberUpdatedState(questions.map { it.key })
            val checkinAtStart = remember(visit, status.date) { StatusText.isCheckin(status) }
            val levelAtStart = remember(visit, status.date) { StatusText.level(status) }
            // D92: the headline just asked "Hoe voel je je vandaag?", so the card is titled "Even checken" and its status line stays empty.
            val askAtStart = checkinAtStart && levelAtStart == null
            val provisional = CheckinCard.provisional(status)
            // What the energy row itself shows when this visit starts (the queue can hold the energy before the status does): only a visit
            // that starts with "Telt mee …" keeps its room (v5 §13.5).
            val asksAtStart = remember(visit, status.date) { CheckinCard.asksAtStart(view, provisional, askAtStart) }
            // The ids are the CURRENT list: "Meegenomen" waits for a spot added during the visit.
            remember(saver, visit, expanded) { saver.attach("$visit:$expanded", { ids.value }, { CheckinCard.mayComplete(checkinAtStart) }) }
            // "The due spots stand open from the start" on a CHECKIN call and under "Wijzig"; else they open with the link (all of them).
            var opened by remember(visit, status.date, expanded) { mutableStateOf(checkinAtStart || expanded) }
            var focusSpots by remember(visit, status.date, expanded) { mutableStateOf(false) }
            val firstSpot = remember { ClickFocus() }
            val track = remember { ClickFocus() }
            val spotsShown = CheckinCard.spotsOpen(opened, heldInVisit)
            val spotsN = CheckinCard.spotsLink(questions, spotsShown)
            val shown = if (spotsShown) questions.filter { it.isSpot } else emptyList()
            // BL-264 (v5 §13.5): the visit that STARTED with three or more asked spots without an answer has the all-spots row, for the whole visit.
            // A visit that starts with a SPOT save held counts every spot the card shows WITH its mark and day, also one stored meanwhile;
            // a name-only spot (answered "Weg", no longer listed) is not one of "all" and does not count (v5 §13.5, as on the web).
            val allShows = remember(visit, status.date, expanded) {
                AllSpotsRow.stands(
                    dueAtStart = CheckinCard.questions(status, expanded = false).count { it.isSpot },
                    shownAtStart = CheckinCard.withHeld(base, status, heldAtStart).count { it.isSpot && !it.nameOnly },
                    heldAtStart = heldAtStart, doneAtStart = doneAtStart, collapsed = collapsed,
                )
            }
            // Spots that left "all" (refused for good at the last tap in the row) and the spots last tapped FROM the row (their lines stay silent).
            var leftAll by remember(visit, status.date, expanded) { mutableStateOf(emptySet<String>()) }
            // `quiet` only grows with row taps and shrinks when a spot is tapped or retried by itself: it is "whose lines the ROW speaks for" (no
            // live region on those lines) and "whose failure belongs to a row tap" (one vibration). It is not "all spots tapped so far".
            var quiet by remember(visit, status.date, expanded) { mutableStateOf(emptySet<String>()) }
            val candidates = shown.map { it.key to (it.spot != null) }
            val members = AllSpotsRow.members(candidates, leftAll)
            val allRow = allShows && members.isNotEmpty()
            val allFirst = remember { ClickFocus() }
            val coords = remember { mutableMapOf<String, LayoutCoordinates>() }
            val clearancePx = with(LocalDensity.current) { LocalBottomClearance.current.toPx() }
            val marginPx = with(LocalDensity.current) { 8.dp.toPx() }
            val axNow = Gc.a11y.accessibilitySize
            val reduceMotion = Gc.a11y.reduceMotion
            LaunchedEffect(focusSpots) {
                if (!focusSpots) return@LaunchedEffect
                if (allRow) allFirst.request() else firstSpot.request()
                // The spots have a place after two frames: then the page moves just enough that the row (or the first spot) with its answers
                // stands clear of the tab bar; at large text its title comes to the top. Reduce Motion: without movement.
                withFrameNanos { }
                withFrameNanos { }
                val box = coords["all"].takeIf { allRow }
                val top = coords["first"].takeIf { !allRow }
                val bottom = coords["firstTrack"].takeIf { !allRow }
                // Measured in the scrolling area, not in the window: the SwiftUI host draws Compose edge to edge, the page sits under the
                // status bar's inset and the tab bar floats over its bottom ([clearancePx] is the bar's room).
                val page = area()?.takeIf { it.isAttached } ?: return@LaunchedEffect
                val (y0, y1) = when {
                    box != null && box.isAttached -> page.localPositionOf(box, Offset.Zero).y.let { it to it + box.size.height }
                    top != null && bottom != null && top.isAttached && bottom.isAttached ->
                        page.localPositionOf(top, Offset.Zero).y to page.localPositionOf(bottom, Offset.Zero).y + bottom.size.height
                    else -> return@LaunchedEffect
                }
                val delta = AllSpotsRow.scrollDelta(y0, y1, page.size.height.toFloat(), clearancePx, marginPx, titleToTop = axNow)
                if (delta != 0f && scroll != null) { if (reduceMotion) scroll.scrollBy(delta) else scroll.animateScrollBy(delta) }
            }
            val completeNow = view.complete
            LaunchedEffect(completeNow) { if (completeNow) Haptics.success() }
            // One error haptic per failed save: a second track that fails plays it too ("Opnieuw" failing again as well); a card that comes
            // back with a failure already showing plays nothing.
            val failedNow = CheckinCard.failedTracks(view)
            var failedSeen by remember { mutableStateOf(failedNow) }
            // A tap in the all-spots row is ONE tap: however many of its saves fail, it vibrates once ([rowBuzzed], reset by the next tap in the row).
            var rowBuzzed by remember { mutableStateOf(false) }
            LaunchedEffect(failedNow) {
                if (AllSpotsRow.errorBuzz(failedSeen, failedNow, quiet, rowBuzzed)) Haptics.error()
                if ((failedNow - failedSeen).any { it in quiet }) rowBuzzed = true
                failedSeen = failedNow
            }
            // "Opnieuw" stored: the focus goes to the SELECTED WORD of that track, but only when it was still on "Opnieuw" at that moment
            // (v5 section 13.5 "Spoken"). The focus is read in composition, the pass in which the track turns Saved: the button leaves the tree
            // only when that pass is applied, so the answer is not yet lost. [onRetryFocus] follows the button's own focus all the time.
            val onRetryFocus = remember { mutableMapOf<String, Boolean>() }
            val trackRequesters = remember { mutableMapOf<String, ClickFocus>() }
            view.tracks.forEach { (key, s) ->
                val onRetryNow = onRetryFocus[key] == true
                LaunchedEffect(s) {
                    if (CheckinCard.focusTrackAfterRetry(onRetryNow, s)) (if (key == TodayStore.ENERGY) track else trackRequesters[key])?.focusSelected()
                }
            }
            val taken = StatusText.takenNow(status, model.verdict.stair.word, lang, CheckinCard.callChanged(levelAtStart, StatusText.level(status), model.verdict.stair.word))
            val ax = Gc.a11y.accessibilitySize
            val asks = canAskCoach && !checkinAtStart
            val ask = lang.redesign["checkin.askCoach"]
            val askLink: @Composable (Boolean) -> Unit = { under -> if (asks) GcButton(ask, onAskCoach, Modifier.testTag(TodayTags.CHECK_ASK), chevron = true, flush = under) }
            val title = if (askAtStart) v4.checkTitle else t.howDoYouFeel
            BoxWithConstraints(Modifier.fillMaxWidth()) { if (ax || (asks && !titleFitsBeside(title, ask, maxWidth))) {
                // The link drops under the title where the two do not fit one line: always at an accessibility size (beside it, the title broke per
                // letter), and at the largest usual size on a phone ("Hoe voel je je?" broke into three lines beside it).
                Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = if (ax) 16.dp else if (compact) 4.dp else 12.dp)) {
                    Text(title, style = Gc.type.takeaway, color = c.ink, modifier = Modifier.semantics { heading() })
                    askLink(true)
                }
            } else Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = if (compact) 4.dp else 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(title, style = Gc.type.takeaway, color = c.ink, modifier = Modifier.weight(1f).semantics { heading() })
                askLink(false)
            } }
            Column(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 12.dp)) {
                Box(Modifier.height(if (compact) 0.dp else 8.dp))
                if (questions.any { !it.isSpot }) {
                    val energy = (view.picked[TodayStore.ENERGY] as? CheckinAnswer.Energy)?.level
                    // R19: the Answer segmented control, ✓ on the chosen word, 56 pt. The title above names it; a screen reader says it once.
                    GcSegmented(
                        lang.dict.v2.energyWords,
                        energy?.let { it - 1 },
                        { i -> saver.tap(TodayStore.ENERGY, CheckinAnswer.Energy(i + 1)) },
                        Modifier.testTag(TodayTags.ENERGY).onGloballyPositioned { onTrack?.invoke(it) }.focusGroup(),
                        a11yLabel = t.howDoYouFeel,
                        style = SegmentStyle.Answer,
                        height = if (compact) 44.dp else 56.dp,
                        // A-M1: five words in ONE row at the default size (the tick is drawn in the label and its room is always reserved).
                        compact = !ax,
                        selectedFocus = track,
                    )
                    val line = CheckinCard.energyLine(view, provisional, askAtStart, spotsN != null, CheckinCard.callChanged(levelAtStart, StatusText.level(status), model.verdict.stair.word))
                    val words = checkinLineText(line, lang, taken)
                    val retry = { saver.retry(TodayStore.ENERGY) }
                    val more: (@Composable () -> Unit)? = spotsN?.let { n ->
                        {
                            // v5 §13.5 "The spots link": 15/640 `accent-text`, never wrapped or cut; the status text beside it takes the second line.
                            // Its arrow ends where the arrow of "Vertel het de coach ›" above it ends (the card's 16 side padding); at an
                            // accessibility size the link stands flush under the line.
                            SpotsLink(checkinSpotsLinkText(n, lang), { opened = true; focusSpots = true }, Modifier.testTag(TodayTags.CHECK_SPOTS))
                        }
                    }
                    CheckinStatusRow(words, retrying = (line as? CheckinLine.Failed)?.retrying == true, onRetry = retry, onRetryFocus = { onRetryFocus[TodayStore.ENERGY] = it }, more = more, tag = TodayTags.CHECK_STATUS, done = line is CheckinLine.Taken, reserve = CheckinCard.energyReserve(provisional, spotsN != null, asksAtStart = asksAtStart), long = (line as? CheckinLine.Failed)?.offline == true, moreWords = spotsN?.let { checkinSpotsLinkText(it, lang) })
                }
                if (allRow) {
                    // BL-264: under the status line, between two hairlines, so nobody takes it for the first spot. It sends no request of its own:
                    // a tap is a tap on every one of "all" through the day's queue; the spots then show what they hold.
                    Hairline(Modifier.padding(top = 14.dp).testTag(TodayTags.CHECK_ALL_RULE))
                    AllSpotsRowView(
                        AllSpotsRow.state(members, view), AllSpotsRow.reserve(members.size),
                        onTap = { word ->
                            val now = saver.view.value
                            val gone = leftAll + AllSpotsRow.leavingAt(now)
                            leftAll = gone
                            val targets = AllSpotsRow.targets(AllSpotsRow.members(candidates, gone), now, word)
                            quiet = quiet + targets
                            rowBuzzed = false
                            targets.forEach { saver.tap(it, CheckinAnswer.Spot(word)) }
                        },
                        firstAnswer = allFirst,
                        placed = Modifier.onGloballyPositioned { coords["all"] = it },
                    )
                }
                shown.forEachIndexed { qi, q ->
                    // A hairline (14 above and below) between two spots and between the energy track and the first spot (the web's rule); the
                    // first spot of a card without the energy track starts 8 under the card's top. Under the all-spots row the hairline has the
                    // row's 14 above it already.
                    if (qi == 0 && allRow) Hairline(Modifier.padding(bottom = 14.dp).testTag(TodayTags.CHECK_SPOT_RULE + qi))
                    else if (qi > 0 || questions.any { !it.isSpot }) Hairline(Modifier.padding(vertical = 14.dp).testTag(TodayTags.CHECK_SPOT_RULE + qi)) else Box(Modifier.height(8.dp))
                    val spot = q.spot
                    // A spot the status does not list as open (answered "Weg", rating removed) is drawn name-only: no mark, kind, day or rail,
                    // but the mark's column stays empty so the name starts where the other names do (v5 §13.5).
                    if (q.isSpot) {
                        val l = spot?.let { s -> remember(s, lang) { StatusText.healLine(s, lang) } }
                        val part = q.key
                        val name = l?.name ?: BodyParts.label(part, lang)
                        val markSize = gcIconSize(14.dp)
                        Row(Modifier.then(if (qi == 0) Modifier.onGloballyPositioned { coords["first"] = it } else Modifier), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                // A flow: the state ("stijf · dag 4 · Op schema") goes to the next line when it does not fit beside the
                                // name, instead of wrapping in a sliver (at an accessibility size it broke per letter).
                                // A-S1: the mark stands beside the whole block (level with the name's first line), so a state that wraps starts
                                // at the name's left edge, not under the mark.
                                Row {
                                // The name's line stands in the middle of its 44, or is taller than that at the largest text.
                                val markTop = maxOf(22.dp - markSize / 2, tickTop(Gc.type.subheadRegular, markSize))
                                if (l != null) MarkGlyph(l.mark, Modifier.padding(top = markTop).size(markSize)) else Spacer(Modifier.size(markSize))
                                FlowRow(Modifier.padding(start = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), itemVerticalAlignment = Alignment.CenterVertically) {
                                    // The name is the only link in the row (D7); a track never shares a line with a ›.
                                    val nameFocus = if (qi == 0) firstSpot else remember { ClickFocus() }
                                    Box(Modifier.heightIn(min = 44.dp).testTag(TodayTags.CHECK_SPOT_NAME + part).clickFocus(nameFocus).gcClickable(role = Role.Button) { open(TodaySub.Spot(part)) }, contentAlignment = Alignment.CenterStart) {
                                        Text(
                                            buildAnnotatedString {
                                                withStyle(SpanStyle(fontWeight = FontWeight(600), color = c.ink)) { append(name) }
                                                withStyle(SpanStyle(color = c.ink3)) { append(" ›") }
                                            },
                                            // The name is bold by its span, in the one size of the details beside it.
                                            style = Gc.type.subheadRegular,
                                        )
                                    }
                                    if (l != null) {
                                        val state = "${l.kind} · ${l.day}"
                                        val word = l.word?.replace(' ', Char(0xA0))
                                        // Drawn with the dot kept at the word before it (#312); spoken as before.
                                        val spoken = if (word == null) state else "$state · $word"
                                        Text(
                                            buildAnnotatedString {
                                                append(dotsBound(state))
                                                if (word != null) { append(dotsBound(" · ")); withStyle(SpanStyle(fontWeight = FontWeight(600), color = c.ink)) { append(word) } }
                                            },
                                            style = Gc.type.subheadRegular,
                                            color = c.ink2,
                                            modifier = Modifier.clearAndSetSemantics { text = AnnotatedString(spoken) },
                                            onTextLayout = probeLayout("check:$part"),
                                        )
                                    }
                                }
                                }
                                Text(v4.comparedWithYesterday, style = Gc.type.subheadRegular, color = c.ink2, modifier = Modifier.padding(start = markSize + 8.dp))
                            }
                            // Day rail (D7): wide only, with a usual range and ≥ 2 days.
                            if (rail && spot != null && l != null && spot.usual != null && l.cells.size >= 2) DayRail(l.cells, v4.usuallyGone, Modifier.padding(start = 12.dp))
                        }
                        val selected = (view.picked[part] as? CheckinAnswer.Spot)?.let { SPOT_ORDER.indexOf(it.answer) }?.takeIf { it >= 0 }
                        val spotTrack = trackRequesters.getOrPut(part) { ClickFocus() }
                        GcSegmented(
                            t.answerWords,
                            selected,
                            { i -> quiet = quiet - part; saver.tap(part, CheckinAnswer.Spot(SPOT_ORDER[i])) },
                            modifier = Modifier.padding(top = 8.dp).testTag(TodayTags.CHECK_SPOT + part).focusGroup()
                                .then(if (qi == 0) Modifier.onGloballyPositioned { coords["firstTrack"] = it } else Modifier),
                            a11yLabel = "$name: ${v4.comparedWithYesterday}",
                            style = SegmentStyle.Answer,
                            compact = !ax,
                            selectedFocus = spotTrack,
                        )
                        val spotWords = checkinLineText(CheckinCard.spotLine(view, part, provisional), lang, taken)
                        val failedHere = view.tracks[part] as? TrackState.Failed
                        CheckinStatusRow(
                            spotWords, retrying = failedHere?.retrying == true,
                            onRetry = { quiet = quiet - part; saver.retry(part) },
                            onRetryFocus = { onRetryFocus[part] = it }, more = null, tag = TodayTags.CHECK_SPOT_LINE + part, done = false, reserve = CheckinCard.spotReserve(provisional),
                            silent = AllSpotsRow.silent(part, quiet),
                        )
                    }
                }
            }
        }
        // A-N3: the dividers of this card are inset by 16, as §13.2 draws them (they ran to the card's edges).
        val inset = Modifier.padding(horizontal = 16.dp)
        // BL-265: "Er doet iets pijn" is the first thing after the questions (under the status line, the last spot, "Wijzig" or "Check-in
        // aanpassen"), before the evening's journal row; with a hairline above it, none as the only row.
        NewSpotEntry(status, onNewSpot, hairline = !alone)
        // E43: the CHECKIN card is its one door, the pain row and, in the evening, the journal row (Dagboek stays among Vandaag's doors).
        m.moment?.let { moment ->
            Hairline(inset)
            Row(Modifier.fillMaxWidth().heightIn(min = 52.dp).testTag(TodayTags.CHECK_MOMENT).gcClickable(role = Role.Button) { onOpen("journal") }.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                RichText(moment, Gc.type.subheadRegular, modifier = Modifier.weight(1f))
                // A-N2: the same thin grey chevron as the pain row above it and the doors below, not the heavy typed "›"; it grows with the text as theirs does (#320).
                Icon(GcIcons.ChevronRight, contentDescription = null, tint = Gc.colors.ink3, modifier = Modifier.size(gcIconSize(18.dp)))
            }
        }
        // §4.2 step 3: the collapsed card keeps "Dagboek ›" (pushes in Vandaag's stack, P9); the open card has the journal row above, as the web.
        // A-S6: "Iets dat je dag kleurde? ›" opens the same page, so with that row there is no second "Dagboek ›" under it. It stands under the
        // pain row after a hairline; the one-row card has none, and a CHECKIN call's card is its door (Dagboek is among Vandaag's doors).
        if (collapsed && m.moment == null && !alone && editDoor == null) {
            Hairline(inset)
            FlowRow(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 2.dp).testTag(TodayTags.CHECK_JOURNAL)) {
                GcButton(lang.dict.common.nav.journal, { onOpen("journal") }, chevron = true)
            }
        }
    }
    }
}

/**
 * The link to the due sore spots ("Nog 2 zere plekken ›", v5 §13.5): 15/640 in `accent-text`, its 44 pt row the target; the › is `ink3`. At the
 * default size one line that is never wrapped or cut (the status text beside it wraps instead); at an accessibility size its own row, wrapping
 * between words, the › after its last word.
 */
@Composable
internal fun SpotsLink(text: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val style = spotsLinkStyle()
    if (Gc.a11y.accessibilitySize) {
        // At an accessibility size (v5 §13.5): its own row under the status text, it may wrap between words, and the arrow follows its LAST word
        // (typed with a no-break space, so it never stands alone on a line): cut off is worse than wrapped.
        val shown = buildAnnotatedString {
            append(text)
            withStyle(SpanStyle(color = Gc.colors.ink3)) { append(Char(0xA0).toString() + "›") }
        }
        Box(modifier.fillMaxWidth().heightIn(min = 44.dp).gcClickable(role = Role.Button, onClick = onClick), contentAlignment = Alignment.CenterStart) {
            Text(shown, style = style, color = Gc.colors.accentText, modifier = Modifier.semantics { this.text = AnnotatedString(text) })
        }
    } else Row(modifier.heightIn(min = 44.dp).gcClickable(role = Role.Button, onClick = onClick), verticalAlignment = Alignment.CenterVertically) {
        Text(text, style = style, color = Gc.colors.accentText, maxLines = 1, softWrap = false)
        Icon(GcIcons.ChevronRight, contentDescription = null, tint = Gc.colors.ink3, modifier = Modifier.size(gcIconSize(16.dp)))
    }
}

@Composable
private fun spotsLinkStyle(): TextStyle = Gc.type.subhead.copy(fontWeight = FontWeight(640))

/**
 * The top padding that centres a 12 pt tick on the first line of text in [style] (v5 section 13.5: "centred on that word's first line"). The
 * line's box is measured with the style itself (the engine trims the first line of a style with a line height, so the style's `lineHeight`
 * alone is a few points off at the large sizes), once per style and density.
 */
@Composable
internal fun tickSize(style: TextStyle): Dp = TickSize.points(style.fontSize.value, Gc.a11y.accessibilitySize).dp

/** The gap between a tick and its word: [normal] points as before, 8 at large text (#81). */
@Composable
internal fun tickGap(normal: Int): Dp = TickSize.gap(Gc.a11y.accessibilitySize, normal).dp

@Composable
internal fun tickTop(style: TextStyle, size: Dp = 12.dp): Dp {
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    return remember(style, density, size) {
        val line = measurer.measure("0\n0", style)
        with(density) { maxOf(0.dp, ((line.getLineTop(0) + line.getLineBottom(0)) / 2f).toDp() - size / 2) }
    }
}

/**
 * The line under a track (v5 section 13.5): [words], and after a failed save "· Opnieuw" ([CheckinLineText.retry]); [more] (the spots link)
 * at its right end. It stands at its full 44 pt height from the first view, also when it says nothing, so answering moves nothing. The text
 * is a polite live region ([tag] is its node; "[tag].row" the row). "Opnieuw" stays in place and is not usable while it sends [retrying].
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun CheckinStatusRow(
    words: CheckinLineText,
    retrying: Boolean,
    onRetry: () -> Unit,
    onRetryFocus: (Boolean) -> Unit,
    more: (@Composable () -> Unit)?,
    tag: String,
    done: Boolean,
    /** The lines whose room is reserved at an accessibility size: the tallest of them (the caller says which the row can show; `CheckinCard.energyReserve`, `spotReserve`). */
    reserve: List<CheckinLine>,
    /** After a tap in the all-spots row only the row's line speaks (v5 section 13.5): this line is no live region until its own track is tapped. */
    silent: Boolean = false,
    /** The words are too long to stand beside [more] ("... geen verbinding", #211): they get the width, "Opnieuw" and [more] the row under them. */
    long: Boolean = false,
    /** The words of [more]: where a word of this row's lines does not fit beside them (393 pt at the largest usual size), [more] stands under the line. */
    moreWords: String? = null,
) {
    val lang = LocalLang.current
    if (moreWords != null && !Gc.a11y.accessibilitySize) {
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val tight = !lineFitsBeside(moreWords, reserve.map { checkinLineText(it, lang, "").text } + words.text, maxWidth)
            CheckinStatusLines(words, retrying, onRetry, onRetryFocus, more, tag, done, reserve, silent, long || tight, tight)
        }
    } else CheckinStatusLines(words, retrying, onRetry, onRetryFocus, more, tag, done, reserve, silent, long, false)
}

/** True when the check-in's [title] and the coach link [link] (a Plain button with its arrow, 16 before the title and 8 after the link) fit one line of [width]. */
@Composable
private fun titleFitsBeside(title: String, link: String, width: Dp): Boolean {
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val head = Gc.type.takeaway
    val button = Gc.type.button
    val words = remember(title, link, head, button, density) {
        with(density) { (measurer.measure(title, head, softWrap = false).size.width + measurer.measure(link, button, softWrap = false).size.width).toDp() }
    }
    // 24 around the row, the button's own 10 on both sides, the arrow's box, and 2 for the rounding of the two widths.
    return words + 24.dp + 20.dp + gcIconSize(18.dp) + 2.dp <= width
}

/** True when every word of [lines], behind the tick, fits in [width] beside the spots link with the words [link] ([SpotsLink]). */
@Composable
private fun lineFitsBeside(link: String, lines: List<String>, width: Dp): Boolean {
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val footnote = Gc.type.footnote
    val linkStyle = spotsLinkStyle()
    val needed = remember(link, lines, footnote, linkStyle, density) {
        val word = lines.flatMap { it.split(' ') }.maxOfOrNull { measurer.measure(it, footnote, softWrap = false).size.width } ?: 0
        with(density) { (word + measurer.measure(link, linkStyle, softWrap = false).size.width).toDp() }
    }
    return needed + tickSize(footnote) + tickGap(6) + gcIconSize(16.dp) <= width
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CheckinStatusLines(
    words: CheckinLineText, retrying: Boolean, onRetry: () -> Unit, onRetryFocus: (Boolean) -> Unit, more: (@Composable () -> Unit)?, tag: String, done: Boolean,
    reserve: List<CheckinLine>, silent: Boolean, long: Boolean,
    /** [more] stands under the line at this width whatever the line says: the stored line's room is kept, so answering moves nothing. */
    keepRoom: Boolean,
) {
    val c = Gc.colors
    val ax = Gc.a11y.accessibilitySize
    val lang = LocalLang.current
    val retryLabel = lang.v4.retry
    val stacked = long && more != null && !ax
    // The app draws "Opnieuw" as a button of its own beside the failed text, so no " · " there; at an accessibility size the two stand in one
    // column, "Opnieuw" under the words at their left edge and no dot (system.md 15.2, as `FailedRetry`). The tick is drawn (12 x 12, `ink`, 6 before the words, centred on the first line), never
    // typed: the text node holds the words only. [shown] = false is the invisible copy that holds the room: no node, no tag.
    val line: @Composable (Modifier, CheckinLineText, Boolean) -> Unit = { m, w, shown ->
        CheckinLineView(m, w, shown, tag, if (done) c.ink else c.ink2, silent)
    }
    val text: @Composable (Modifier) -> Unit = { m -> line(m, words, true) }
    val button: @Composable () -> Unit = {
        if (words.retry) GcButton(
            retryLabel, { if (!retrying) onRetry() },
            Modifier.testTag("$tag.retry").alpha(if (retrying) 0.6f else 1f).onFocusChanged { onRetryFocus(it.hasFocus) }.then(if (retrying) Modifier.semantics { disabled() } else Modifier),
            flush = ax || stacked,
            // The line it stands in is `footnote`: a `body` verb there grew the failed state past the room of the stored line, and the spots moved.
            smallLine = true,
        )
    }
    val left: @Composable (Modifier) -> Unit = { m ->
        // One line at the default size (the 44 pt button is inside the row's height); at an accessibility size the words wrap and "Opnieuw" follows.
        // At an accessibility size the room of the stored line is reserved by an invisible copy of it (same style, width and tick), so the
        // track above and the sentence below never move when it appears; a failed or refused line may grow below that room (v5 section 13.5).
        if (ax) Box(m) {
            reserve.forEach { line(Modifier.alpha(0f).clearAndSetSemantics { }, checkinLineText(it, lang, ""), false) }
            // "Niet opgeslagen" and "Opnieuw" under each other at one left edge, no dot (the one part of `FailedRetry`, system.md 15.2 item 4).
            Column { text(Modifier); button() }
        }
        else Row(m, verticalAlignment = Alignment.CenterVertically) { text(Modifier.weight(1f, fill = false)); button() }
    }
    if (ax) {
        Column(Modifier.fillMaxWidth().padding(top = 8.dp).heightIn(min = 44.dp).testTag("$tag.row"), verticalArrangement = Arrangement.Center) {
            left(Modifier)
            more?.invoke()
        }
    } else if (stacked) {
        Column(Modifier.fillMaxWidth().padding(top = 8.dp).testTag("$tag.row")) {
            if (keepRoom) Box {
                reserve.forEach { line(Modifier.alpha(0f).clearAndSetSemantics { }, checkinLineText(it, lang, ""), false) }
                text(Modifier)
            } else text(Modifier)
            // "Opnieuw" first, then the link, both on the leading edge and wrapping under each other where they do not fit (a link that has a line of
            // its own stands left, owner 2026-12-25; it stood at the right end).
            FlowRow(Modifier.fillMaxWidth().heightIn(min = 44.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), itemVerticalAlignment = Alignment.CenterVertically) {
                button()
                more()
            }
        }
    } else {
        Row(Modifier.fillMaxWidth().heightIn(min = 44.dp).testTag("$tag.row"), verticalAlignment = Alignment.CenterVertically) {
            left(Modifier.weight(1f))
            more?.invoke()
        }
    }
}

/**
 * One line of the check-in card, drawn the same under the energy track, under a spot's answers and under the all-spots row: the drawn tick
 * (12 x 12, `ink`, 6 before the words, centred on the first line) and the words in `footnote`, a polite live region unless [silent]. [shown] =
 * false is the invisible copy that holds the room: no node, no tag.
 */
@Composable
internal fun CheckinLineView(m: Modifier, w: CheckinLineText, shown: Boolean, tag: String, color: Color, silent: Boolean = false) {
    val tick = tickSize(Gc.type.footnote)
    val tickTop = tickTop(Gc.type.footnote, tick)
    Row(m, verticalAlignment = Alignment.Top) {
        if (w.tick) {
            Icon(GcIcons.Check, contentDescription = null, tint = Gc.colors.ink, modifier = Modifier.padding(top = tickTop).size(tick).then(if (shown) Modifier.testTag("$tag.tick") else Modifier))
            Spacer(Modifier.width(tickGap(6)))
        }
        Text(
            w.text,
            style = Gc.type.footnote, color = color,
            modifier = Modifier.weight(1f, fill = false).then(if (shown) Modifier.testTag(tag).then(if (silent) Modifier else Modifier.semantics { liveRegion = LiveRegionMode.Polite }) else Modifier),
        )
    }
}

/**
 * The day rail (v4 §6): 16 pt cells day 1 … max(day, usual.high + 1), SeverityMarks, today dashed hollow until answered,
 * "meestal weg" as a bracket over the usual days (no fill; #91) with its words ending at the bracket's right end, "dag N" under today.
 */
@Composable
internal fun DayRail(cells: List<HealCell>, usualLabel: String, modifier: Modifier = Modifier) {
    val c = Gc.colors
    val cell = 16.dp
    val firstUsual = cells.indexOfFirst { it.usual }
    val lastUsual = cells.indexOfLast { it.usual }
    Column(modifier.clearAndSetSemantics { }) {
        if (firstUsual >= 0) {
            val span = DayRailBracket.span(firstUsual, lastUsual)
            // The words end at the bracket's right end; too long for the rail so far, they start at its left edge.
            Box(
                Modifier.layout { m, _ ->
                    val p = m.measure(androidx.compose.ui.unit.Constraints())
                    val right = span.second.dp.roundToPx()
                    val x = DayRailBracket.wordsStart(right.toFloat(), p.width.toFloat()).roundToInt()
                    layout(maxOf(right, p.width), p.height) { p.place(x, 0) }
                },
            ) {
                Text(usualLabel, style = Gc.type.chart, color = c.ink2, softWrap = false, maxLines = 1, modifier = Modifier.testTag(TodayTags.RAIL_WORDS))
            }
            Spacer(Modifier.height(DayRailBracket.GAP.dp))
            Canvas(
                Modifier.offset(x = span.first.dp).size((span.second - span.first).dp, (DayRailBracket.END + 1f).dp).testTag(TodayTags.RAIL_BRACKET),
            ) {
                val w = 1.dp.toPx()
                drawLine(c.edge, Offset(0f, w / 2), Offset(size.width, w / 2), w)
                drawLine(c.edge, Offset(w / 2, 0f), Offset(w / 2, size.height), w)
                drawLine(c.edge, Offset(size.width - w / 2, 0f), Offset(size.width - w / 2, size.height), w)
            }
            Spacer(Modifier.height(DayRailBracket.GAP.dp))
        }
        Row {
            cells.forEachIndexed { i, hc ->
                Box(Modifier.size(cell).testTag(TodayTags.RAIL_CELL + i), contentAlignment = Alignment.Center) {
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
