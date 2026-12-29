package dev.opencoach.mobile.ui.screens.today

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import dev.opencoach.mobile.ui.components.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import dev.opencoach.mobile.ui.i18n.redesign
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.opencoach.mobile.api.ConnectionState
import dev.opencoach.mobile.api.FoodDay
import dev.opencoach.mobile.api.FoodSource
import dev.opencoach.mobile.api.PlanIntensity
import dev.opencoach.mobile.api.PlanSource
import dev.opencoach.mobile.api.PlannedMealItem
import dev.opencoach.mobile.api.WeightDirection
import dev.opencoach.mobile.api.WeightResponse
import dev.opencoach.mobile.format.DASH
import dev.opencoach.mobile.format.formatNumber
import dev.opencoach.mobile.i18n.food
import dev.opencoach.mobile.i18n.forms
import dev.opencoach.mobile.i18n.plan
import dev.opencoach.mobile.i18n.settingsWords
import dev.opencoach.mobile.i18n.v4
import dev.opencoach.mobile.state.CoachStore
import dev.opencoach.mobile.state.FoodAddStore
import dev.opencoach.mobile.state.FoodStore
import dev.opencoach.mobile.state.GarminStore
import dev.opencoach.mobile.state.LoadState
import dev.opencoach.mobile.state.PlanStore
import dev.opencoach.mobile.text.AllSpotsRow
import dev.opencoach.mobile.text.FoodText
import dev.opencoach.mobile.api.Status
import dev.opencoach.mobile.text.PlanText
import dev.opencoach.mobile.text.TodayLine
import dev.opencoach.mobile.ui.LocalBottomClearance
import dev.opencoach.mobile.ui.LocalLang
import dev.opencoach.mobile.ui.components.ActionKind
import dev.opencoach.mobile.ui.components.GcButton
import dev.opencoach.mobile.ui.components.Hairline
import dev.opencoach.mobile.ui.components.GcListItem
import dev.opencoach.mobile.ui.components.GcListSection
import dev.opencoach.mobile.ui.components.ListStyle
import dev.opencoach.mobile.ui.components.PromptCard
import dev.opencoach.mobile.ui.components.TileDomain
import dev.opencoach.mobile.ui.components.Readout
import dev.opencoach.mobile.ui.components.ResultLine
import dev.opencoach.mobile.ui.components.MiniStair
import dev.opencoach.mobile.ui.screens.plan.WeightMini
import dev.opencoach.mobile.ui.screens.plan.WorkoutRow
import dev.opencoach.mobile.ui.screens.plan.draftDoor
import dev.opencoach.mobile.ui.theme.Gc
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

// Vandaag's answers above the fold (redesign R12–R15, docs/redesign.md §8.1): today's plan (the collapsed workout and the current
// planned meal with an inline "Gegeten"), the Eten | Gewicht readouts and the one prompt slot (blocked key → check-in → one proposal →
// Sunday draft → Aan de slag). Everything here reads the existing stores; nothing new is fetched and no store changes.

/** ADR 0024 §4.3: the door "Vertel het de coach" opens (the Coach tab); the host also asks the chat store for the check-in turn. */
const val COACH_CHECKIN = "coach:checkin"

/** D81 B17: the door of "Er doet iets pijn": the body editor as a contextual form sheet over Vandaag (shell route `spot-add`). */
const val SPOT_ADD = "spot-add"

/** Test tags of the four answers (the fold test measures them). */
internal object TodayTags {
    const val DATE = "today.date"
    /** #90: the domain switcher in the page (Compose bar or, under the shell, the in-page segmented); absent while the native bar holds it. */
    const val DOMAIN_SWITCHER = "today.domainSwitcher"
    /** The hero panel, the verdict column and the "Past / Liever niet" column inside it (wide, v5 §4). */
    const val HERO = "today.hero"
    const val HERO_VERDICT = "today.hero.verdict"
    const val HERO_FITS = "today.hero.fits"
    const val STAIR = "today.stair"
    const val PLAN = "today.plan"
    /** The hairline between two sessions of the Gepland card. */
    const val PLAN_SEP = "today.plan.sep"
    const val COACH_READING = "today.coachReading"
    const val FOOD = "today.readout.food"
    const val WEIGHT = "today.readout.weight"
    const val PROMPT = "today.prompt"
    /** BL-265 (v5 §13.1 row 9): "Vraag je coach", the first row of the doors card. */
    const val COACH_LINE = "today.coachLine"
    /** The blocked-key card in the verdict's place (the check-in under it keeps [PROMPT]). */
    const val BLOCKED = "today.blocked"
    /** The check-in's energy track (ADR 0024 §4.1: above the tab bar whenever the check-in holds the prompt slot). */
    const val ENERGY = "today.energy"
    /** v5 §13.5: "Vertel het de coach ›", the quiet link at the right of the check-in card's title row (no Primary any more). */
    const val CHECK_ASK = "today.checkin.askCoach"
    /** v5 §13.5: the status line under the five words (its text node; ".row" the row, ".retry" the "Opnieuw" button). */
    const val CHECK_STATUS = "today.checkin.status"
    /** v5 §13.5: the link "Nog 3 zere plekken ›" that opens all due spots. */
    const val CHECK_SPOTS = "today.checkin.spots"
    /** v5 §13.5: a spot's own track and its own line, followed by the body part's id. */
    const val CHECK_SPOT = "today.checkin.spot."
    const val CHECK_SPOT_LINE = "today.checkin.spotLine."
    /** The name link of a spot's block in the card (where the focus goes when the spots open). */
    const val CHECK_SPOT_NAME = "today.checkin.spotName."
    /** ADR 0027 §6: the coach's note card at the top of Vandaag (only while READY), and its quiet "Reageer". */
    const val NOTE = "today.note"
    const val NOTE_REPLY = "today.note.reply"
    const val NOTE_EYEBROW = "today.note.eyebrow"
    const val NOTE_SAVED = "today.note.saved"
    const val NOTE_CHANGE = "today.note.change"
    const val NOTE_NOT_SAVED ="today.note.notSaved"
    /** ADR 0051 step 2: the week message card and its parts. */
    const val MESSAGE = "today.message"
    const val MESSAGE_EYEBROW = "today.message.eyebrow"
    const val MESSAGE_TITLE = "today.message.title"
    const val MESSAGE_TEXT = "today.message.text"
    const val MESSAGE_ROW = "today.message.row"
    const val MESSAGE_LINE = "today.message.line"
    const val MESSAGE_NOTE = "today.message.note"
    const val MESSAGE_ACCEPT = "today.message.accept"
    const val MESSAGE_SKIP = "today.message.skip"
    const val MESSAGE_LOOK = "today.message.look"
    const val MESSAGE_UNDO = "today.message.undo"
    const val MESSAGE_STOP = "today.message.stop"
    const val MESSAGE_LINK = "today.message.link"
    const val MESSAGE_FAILED = "today.message.failed"
    const val MESSAGE_RETRY = "today.message.retry"
    /** ADR 0051 step 1: the one question about help with planning (look (b)) and its parts. */
    const val PLANNING = "today.planning"
    const val PLANNING_QUESTION = "today.planning.question"
    const val PLANNING_BODY = "today.planning.body"
    const val PLANNING_YES = "today.planning.yes"
    const val PLANNING_NO = "today.planning.no"
    const val PLANNING_FOOT = "today.planning.foot"
    const val PLANNING_LINE = "today.planning.line"
    const val PLANNING_NOW = "today.planning.now"
    const val PLANNING_CHANGE = "today.planning.change"
    const val PLANNING_FAILED = "today.planning.failed"
    const val PLANNING_RETRY = "today.planning.retry"
    /** ADR 0014 S31: the hero's reason line ("Door lagere HRV en hogere rusthartslag ›"), one target of at least 44. */
    const val HERO_REASON = "today.hero.reason"
    /** ADR 0014 S9a: the because line when it is a link to the first mover's page. */
    const val BECAUSE = "today.because"
    /** The because line as plain text: the sentence of a state (ADR 0014 S31.6) or a mover without a page. */
    const val BECAUSE_PLAIN = "today.because.plain"
    /** ADR 0033 E6: `nog.honest`, the foot line under the because line of a CHECKIN-basis verdict. */
    const val HONEST = "today.honest"
    /** ADR 0033 E43: the answered check-in on a CHECKIN call, the one door "Check-in aanpassen". */
    const val CHECKIN_EDIT = "today.checkin.edit"
    /** The rest note ("Rust telt mee…") under the because line and `nog.honest` (E36, o3-fixes-2 A6). */
    const val NOTE_LINE = "today.noteLine"
    /** A Herstel metric card on the domain page, `domain.herstel.<hrv|rhr|bb>` (the target of `herstel:<metric>`). */
    const val HERSTEL_CARD = "domain.herstel."
    /** V5-2 §15.6: the Presteren load card's line plot, its "Per dag" label, the bars plot and the one caption row under them. */
    const val LOAD_LINE = "domain.load.line"
    const val LOAD_PER_DAY = "domain.load.perDay"
    const val LOAD_BARS = "domain.load.bars"
    const val LOAD_CAPTION = "domain.load.caption"
    /** The pending night's arrival sentence under the verdict. */
    const val NIGHT_PENDING = "today.nightPending"
    /** D78: the Gewicht readout's goal line (goal order) and its trend line (the first line in day order, the second in goal order). */
    const val GOAL_LINE = "today.weight.goal"
    const val TREND_LINE = "today.weight.trend"
    /** D78: the disclosure row "Training, herstel en slaap" at the end of Vandaag, and the answers it holds. */
    const val MORE = "today.more"
    const val MORE_BODY = "today.more.body"
    /** D78: the open spots (outside the disclosure). */
    const val SPOTS = "today.spots"
    /** The thin chevron at the right end of a navigating row of Vandaag's cards (the spot rows, the pain row). */
    const val CHEVRON = "today.chevron"
    /** The hairline above an opened spot of the check-in card, followed by its index (0 = under the energy track's status line). */
    const val CHECK_SPOT_RULE = "today.checkin.spotRule."
    /** BL-264 (v5 §13.5): the all-spots row (its title and line; "<this>.line" the line, ".rule" the hairline above it) and its outlined control. */
    const val CHECK_ALL = "today.checkin.all"
    const val CHECK_ALL_TRACK = "today.checkin.all.track"
    const val CHECK_ALL_LINE = "today.checkin.all.line"
    const val CHECK_ALL_RULE = "today.checkin.all.rule"
    /** The evening's journal row of the check-in card ("Iets dat je dag kleurde?"). */
    const val CHECK_MOMENT = "today.checkin.moment"
    /** The collapsed card's "Dagboek ›". */
    const val CHECK_JOURNAL = "today.checkin.journal"
    /** The answered card's sentence ("Meegenomen: …"; its drawn tick is "<this>.tick"). */
    const val CHECKIN_SAVED = "today.checkin.saved"
    /** BL-265 (v5 §13.2): "Er doet iets pijn", a row of the check-in card in every state of it (also without a spot): opens the body editor sheet at the region picker. */
    const val SPOT_NEW = "today.spots.new"
    /** The line between the rows of Je lijf: `SPOT_HAIR + i` above row i (the first has none), `SPOT_HAIR + "more"` above the "more" row. */
    const val SPOT_HAIR = "today.spots.hair."

    /** `SPOT_MARK + part`: the mark of a row of Je lijf. */
    const val SPOT_MARK = "today.spots.mark."
    /** The day rail (#91): the words "meestal weg", the bracket over the usual days, and cell i (`RAIL_CELL + i`). */
    const val RAIL_WORDS = "today.rail.words"
    const val RAIL_BRACKET = "today.rail.bracket"
    const val RAIL_CELL = "today.rail.cell."
    /** The Even checken card (any state), as one box; the check-in's own PROMPT tag is on the card and moves to the next-step card when one stands under it. */
    const val CHECKIN_CARD = "today.checkin.card"
    /** The line under "Er doet iets pijn" (its drawn tick is "<this>.tick"). */
    const val SPOT_NEW_SUB = "today.spots.new.sub"
    /** V5-2 §13.1: the why card ("Vooral door" + Past / Liever niet), the doors card and "Bij jou gezien" card. */
    const val WHY = "today.why"
    const val DOORS = "today.doors"
    const val SEEN = "today.seen"
    /** The opened answers card (Herstel, Presteren, Slaap rows) inside the doors disclosure. */
    const val ANSWERS = "today.answers"
    const val ANSWER_DIVIDER = "today.answers.divider"
    /** V5-2 §15.1: the Slaap page's second card (Slaap, Slaapscore, Stress tot nu toe with their source chips). */
    const val SLEEP_ROWS = "domain.sleep.rows"
    /** The Slaap chart's end label (the last night's duration). */
    const val SLEEP_END = "domain.sleep.end"
    /** The Presteren per-day bars' ink now cap is drawn on the last day; the "je normaal" key swatch. */
    const val NORMAL_KEY = "domain.normal.key"

    /** The chart of a Herstel card and the value at its end (at large text it must stay inside the chart, #283). */
    const val METRIC_CHART = "domain.metric.chart"
    const val METRIC_END = "domain.metric.end"
    /** The VO2 max card's plot and the value at its end (level with its dot). */
    const val VO2_CHART = "domain.vo2.chart"
    const val VO2_END = "domain.vo2.end"
    /** A head with a mark in front (the Herstel answer line, the chart panels' titles): the row, the mark and the words. */
    const val MARKED_HEAD = "domain.marked.head"
    const val MARKED_HEAD_MARK = "domain.marked.head.mark"
    const val MARKED_HEAD_TEXT = "domain.marked.head.text"
}

/**
 * The Garmin key is missing, rejected or expired (and not managed by the server's environment): the blocked card takes the
 * verdict's place (assumption A2). Null while the connection is loading, unreadable or fine.
 */
@Composable
internal fun blockedKey(garmin: GarminStore?): ConnectionState? {
    val conn = (garmin?.connection?.state?.collectAsState()?.value as? LoadState.Data)?.value ?: return null
    if (conn.managedByEnvironment) return null
    return conn.state.takeIf { it == ConnectionState.NOT_CONNECTED || it == ConnectionState.INVALID || it == ConnectionState.EXPIRED }
}

/**
 * The blocked card (§4.8 step 2): title "Garmin-sleutel", the reason, and "Instellen", which opens the key form as a contextual form
 * sheet. The rejected and expired reasons are the form's own sentences; a missing key says `today.noKey` (ADR 0024 §6, the app's copy
 * of ADR 0019 `sync.noKeyNonOwner`). It carries no prompt tag: the check-in under it is the slot's prompt (one PROMPT node).
 */
@Composable
internal fun BlockedKeyCard(
    state: ConnectionState, reason: String?, onOpen: (String) -> Unit, modifier: Modifier = Modifier,
    /** D6 (o3-fixes-2 A5): Secondary when the card is a banner above a verdict whose check-in holds the screen's one Primary (PENDING). */
    actionKind: ActionKind = ActionKind.Primary,
) {
    val lang = LocalLang.current
    val f = lang.forms
    val body = when (state) {
        ConnectionState.INVALID -> listOfNotNull(f["garmin.invalidKey"], reason?.takeIf { it.isNotBlank() }).joinToString(" ")
        ConnectionState.EXPIRED -> f["garmin.expiredKey"]
        else -> lang.redesign["today.noKey"]
    }
    PromptCard(lang.v4.keyGroup, body, lang.plan["setup.open"], { onOpen("settings:garmin-key") }, modifier.testTag(TodayTags.BLOCKED), actionKind = actionKind)
}

// ---- today's plan ----

/** The planned meal of the current slot that is not logged yet (food.md §2: no unlogged meal for the slot → no row). */
internal fun currentPlannedMeal(day: FoodDay?, minuteOfDay: Int): PlannedMealItem? {
    val slot = FoodText.slotByClock(minuteOfDay)
    return day?.plannedMeals?.firstOrNull { it.pending && it.slot == slot }
}

/**
 * Today's plan (R12, §4.3): a grouped section "Gepland" with "Je week ›" (the Week root, R4), the accepted plan's workouts as collapsed
 * WorkoutRows (tap = why + the status answer; Bekijk de training pushes the workout, Kracht pushes strength), [PlanText.noPlanToday] without an
 * accepted plan, the rest step on a rest day; and the current planned meal with "Gegeten" (R15). Absent when neither part has anything
 * to say (the week did not load and no meal is planned for this slot).
 */
@Composable
internal fun PlanBlock(
    plan: PlanStore?,
    food: FoodStore?,
    foodAdd: FoodAddStore?,
    eaten: MutableState<PlannedMealItem?>,
    onOpen: (String) -> Unit,
    modifier: Modifier = Modifier,
    /** S29: the day's call, for the sign under each session; null = no sign (a call that is not OK or not loaded gives none anyway). */
    status: Status? = null,
    /** The fold's first step: the Gepland header row gives 8 pt of its air (the "Je week ›" target keeps its 44). */
    tight: Boolean = false,
    /** False while Vandaag is kept alive but not on show: the minute tick waits (ADR 0048 R32). */
    visible: Boolean = true,
) {
    val lang = LocalLang.current
    val week = (plan?.thisWeek?.state?.collectAsState()?.value as? LoadState.Data)?.value
    val row = (food?.row?.state?.collectAsState()?.value as? LoadState.Data)?.value
    // ADR 0048 R32: one device minute for the rows that depend on the time (the meal and "tijd voorbij"), kept current while the page is up.
    val minute = rememberDeviceMinute(visible) { plan?.nowMinute() ?: food?.env?.minuteOfDay?.invoke() ?: 0 }
    val current = food?.let { currentPlannedMeal(row, minute) }
    val meal = eaten.value ?: current
    if (week == null && meal == null) return
    val expanded = remember { mutableStateMapOf<Long, Boolean>() }
    GcListSection(modifier.testTag(TodayTags.PLAN), header = lang.plan["today.planned"], aside = lang.plan["week.title"], onAside = { onOpen("week") }, tight = tight) {
        if (week != null) {
            val accepted = week.accepted
            val fallback = accepted?.source == PlanSource.FALLBACK
            Column(Modifier.fillMaxWidth().padding(horizontal = Gc.spacing.s16, vertical = Gc.spacing.s8)) {
                // ADR 0025 A15: today's items without a plan row (a fixed session, a one-day extra) show before "no plan for this week".
                when {
                    week.acceptedToday.isEmpty() && accepted == null -> Text(PlanText.noPlanToday(week, plan.todayDate(), lang), style = Gc.type.subheadRegular, color = Gc.colors.ink2, modifier = Modifier.heightIn(min = 28.dp))
                    week.acceptedToday.isEmpty() -> Row(Modifier.heightIn(min = 32.dp), verticalAlignment = Alignment.CenterVertically) {
                        MiniStair(PlanText.step(PlanIntensity.REST))
                        Text(" " + PlanText.intensity(PlanIntensity.REST, lang), style = Gc.type.subhead.copy(fontWeight = FontWeight(600)), color = Gc.colors.ink)
                    }
                    else -> {
                        val rows: @Composable (Boolean?) -> Unit = { chipAboveAll ->
                            week.acceptedToday.forEachIndexed { i, w ->
                                // Several sessions: the web's hairline and row padding between them (the sign line of one never touches the next title).
                                if (i > 0) Hairline(Modifier.padding(vertical = Gc.spacing.s8).testTag(TodayTags.PLAN_SEP))
                                val open = expanded[w.id] ?: false
                                WorkoutRow(
                                    w, open, { expanded[w.id] = !open },
                                    why = if (fallback) null else w.why,
                                    track = w.activityId == null, plan = plan,
                                    onOpenStrength = { onOpen("strength") }, onOpenWorkout = { id -> onOpen("workout:$id") }, onOpenTemplate = { id -> onOpen("workout-template:$id") },
                                    fallbackPlan = fallback, chip = true,
                                    // ADR 0048 R37: no advice for beforehand once the session's time is over.
                                    sign = if (PlanText.timeOver(w, minute)) null else status?.let { TodayLine.planSign(it, w) },
                                    passed = PlanText.sessionPassed(w, minute),
                                    chipAboveAll = chipAboveAll,
                                )
                            }
                        }
                        // At an accessibility size ONE choice for the whole list where the chip stands (S17): above every row or beside every row.
                        if (Gc.a11y.accessibilitySize) androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxWidth()) {
                            val above = dev.opencoach.mobile.ui.screens.plan.chipAboveList(
                                week.acceptedToday.map { PlanText.workoutTitle(it, lang, fallback) }, week.acceptedToday.map { PlanText.workoutLine(it, lang) }, maxWidth,
                            )
                            Column(Modifier.fillMaxWidth()) { rows(above) }
                        } else rows(null)
                    }
                }
            }
        }
        if (meal != null && food != null) MealRow(meal, food, foodAdd, eaten, onOpen)
    }
}

/**
 * The current planned meal: "Avondeten · Linzensoep", "1 portie · 420 kcal" and "Gegeten" (outline). Gegeten posts it through the
 * store's existing planned path (one serving); a meal without calories opens the add sheet on Snel with its name (the store's rule).
 * After the post the row becomes the result line "Linzensoep toegevoegd bij avondeten." with "Aanpassen", which opens that entry's
 * editor once the re-read has it (found by its planned meal id). No undo (R15). A failure keeps the row and says "Niet opgeslagen."
 * with "Opnieuw".
 */
@Composable
private fun MealRow(meal: PlannedMealItem, food: FoodStore, foodAdd: FoodAddStore?, eaten: MutableState<PlannedMealItem?>, onOpen: (String) -> Unit) {
    val lang = LocalLang.current
    val busy by food.busyPlanned.collectAsState()
    val failed by food.failedPlanned.collectAsState()
    val added by food.added.collectAsState()
    val id = meal.key
    val eat: () -> Unit = {
        if (food.needsQuick(meal)) {
            val today = food.today()
            foodAdd?.openWithQuick(today, meal.recipeName, meal.slot)
            onOpen("food-add:$today")
        } else {
            // The planned path posts to the day the store shows: make that today first (A3: Vandaag is about today).
            if (food.date.value != food.today()) food.open(null)
            eaten.value = meal
            food.eatPlanned(meal, on = food.today())
        }
    }
    // Step-C1 review: the done state and its line belong to THIS meal, never to the store's last add (an apple added through `+`
    // would rename the line). Done = eaten here, not running, not failed, and its entry in the re-read; until the re-read has
    // answered once, the post's own success stands in. Once seen, an entry that is gone again (deleted in its editor) brings
    // "Gegeten" back.
    val entries = (food.row.state.collectAsState().value as? LoadState.Data)?.value?.entries.orEmpty() + food.loaded()?.entries.orEmpty()
    val entry = entries.firstOrNull { it.plannedKey == id && it.editable && it.source != FoodSource.GARMIN }
    val mine = eaten.value?.key == id && id !in busy && id !in failed
    val seen = remember(eaten.value) { mutableStateOf(false) }
    LaunchedEffect(mine, entry != null) { if (mine && entry != null) seen.value = true }
    val done = mine && (entry != null || (!seen.value && added != null))
    if (done) {
        val line = FoodText.resultLine(meal.recipeName, 1, false, meal.slot, lang)
        Box(Modifier.padding(start = Gc.spacing.s16, end = Gc.spacing.s16, bottom = Gc.spacing.s8)) {
            ResultLine(line, action = entry?.let { lang.food["food.edit.title"] }, onAction = entry?.let { e -> { onOpen("food-edit:${e.id}") } })
        }
        return
    }
    val headline = PlanText.fill(lang.plan["meal.line"], mapOf("slot" to FoodText.slotName(meal.slot, lang), "recipe" to meal.recipeName))
    val verb = lang.food["food.planned.eat"]
    GcListItem(
        headline,
        supporting = FoodText.plannedSecondLine(meal, lang, pane = false),
        trailing = { GcButton(verb, eat, kind = ActionKind.Secondary, busy = id in busy, spoken = "$verb: ${meal.recipeName}") },
    )
    if (id in failed) {
        Box(Modifier.padding(start = Gc.spacing.s16, end = Gc.spacing.s16, bottom = Gc.spacing.s8)) {
            ResultLine(lang.plan["action.notSaved"], action = lang.food["food.saveRetry"], onAction = eat)
        }
    }
}

// ---- Eten | Gewicht ----

/**
 * The two readouts side by side (stacked at an accessibility size, §7.5): Eten (kcal left, the meter, protein) switches to the Eten
 * tab's root (R4); Gewicht (the latest kg, the ink mini, the trend) pushes the Gewicht page (R16). A section that cannot be read says
 * so in its own place: Eten shows "—" (spoken `food.row.unavailable`), Gewicht is left out; the rest of Vandaag stays. [charts] = false
 * leaves the meter and the mini out (a short screen: after the deck sentence they are the next to go, the values and lines stay).
 */
@Composable
internal fun Readouts(food: FoodStore?, plan: PlanStore?, onOpen: (String) -> Unit, modifier: Modifier = Modifier, charts: Boolean = true, lines: Boolean = true, direction: WeightDirection? = null, active: dev.opencoach.mobile.state.ActiveFunctions = dev.opencoach.mobile.state.ActiveFunctions.ALL_ON) {
    val foodState = food?.row?.state?.collectAsState()?.value
    val weightState = plan?.weight?.state?.collectAsState()?.value
    // ADR 0033 section 3.3: a function that is off has no readout, and no gap where it was; the one left takes the full row.
    val showWeight = active.weight && plan != null && weightState !is LoadState.Error
    val showFood = active.food && food != null
    if (!showFood && !showWeight) return
    // V5-2 §7, §15 (TileScale): side by side the two tiles share the smaller numeral scale; stacked each is at 100 %.
    var foodScale by remember { mutableStateOf(1f) }
    var weightScale by remember { mutableStateOf(1f) }
    val paired = !(Gc.a11y.accessibilitySize || !showWeight || !showFood)
    val eten: @Composable (Modifier) -> Unit = { m -> if (showFood) FoodReadout(foodState, { onOpen("food") }, m.testTag(TodayTags.FOOD), charts, lines, TilePair(paired, weightScale) { foodScale = it }) }
    val gewicht: @Composable (Modifier) -> Unit = { m -> if (showWeight) WeightReadout(weightState, { onOpen("weight") }, m.testTag(TodayTags.WEIGHT), charts, lines, direction, TilePair(paired, foodScale) { weightScale = it }) }
    if (!paired) {
        Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(Gc.spacing.s8)) {
            eten(Modifier)
            gewicht(Modifier)
        }
    } else {
        Row(modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(Gc.spacing.s12)) {
            eten(Modifier.weight(1f))
            gewicht(Modifier.weight(1f))
        }
    }
}

/** How a tile relates to its neighbour (V5-2 [TileScale]): side by side with the neighbour's own scale, or stacked (`sideBySide` false, 100 %). */
internal class TilePair(val sideBySide: Boolean = false, val neighbour: Float? = null, val onScale: (Float) -> Unit = {})

@Composable
internal fun FoodReadout(state: LoadState<FoodDay>?, onOpen: () -> Unit, modifier: Modifier, charts: Boolean, lines: Boolean = true, pair: TilePair = TilePair()) {
    val lang = LocalLang.current
    val label = lang.food["food.title"]
    when (state) {
        is LoadState.Data -> {
            val day = state.value
            // The row's line is "{kcal}[ · {protein}][ · {carbs}]": the kcal part is the readout's value, the protein part its line and
            // the carbs (D76) a second line. The parts come from the text layer, never from splitting a string.
            val parts = FoodText.rowParts(day, lang)
            val meter = FoodText.meter(day)?.takeIf { charts }
            Readout(
                label, parts.kcal, null, parts.protein?.takeIf { lines }, onOpen, modifier,
                chart = meter?.let { m -> { MiniMeter(m.fill, m.tick) } },
                spoken = FoodText.rowSpoken(parts, lang),
                line2 = parts.carbs?.takeIf { lines },
                tile = TileDomain.FOOD, dense = !lines,
                neighbourScale = pair.neighbour, sideBySide = pair.sideBySide, onScale = pair.onScale,
            )
        }
        is LoadState.Error -> Readout(label, DASH, null, null, onOpen, modifier, spoken = FoodText.rowSpoken(null, lang), tile = TileDomain.FOOD, dense = !lines)
        else -> ReadoutLoading(modifier)
    }
}

@Composable
internal fun WeightReadout(state: LoadState<WeightResponse>?, onOpen: () -> Unit, modifier: Modifier, charts: Boolean, lines: Boolean = true, direction: WeightDirection? = null, pair: TilePair = TilePair()) {
    val lang = LocalLang.current
    val label = lang.plan["weight.title"]
    val r = (state as? LoadState.Data)?.value ?: return ReadoutLoading(modifier)
    val latest = r.latestKg
    val wl = remember(r, lang, direction) { TodayGoal.lines(r, direction, lang) }
    if (latest == null || wl == null) {
        val none = PlanText.weight(r, lang).none
        Readout(label, DASH, null, none, onOpen, modifier, spoken = listOfNotNull(label, none).joinToString(", "), tile = TileDomain.WEIGHT)
        return
    }
    // D78: in goal order the goal line is the first line and never drops; the trend (second line) goes with the other lines on the
    // tightest fold step. In day order the trend is the one line, as before.
    Readout(
        label, formatNumber(latest, lang, 1), "kg", wl.line.takeIf { lines || wl.goalLine }, onOpen, modifier,
        chart = if (charts && r.points.size >= 3) ({ WeightMini(r, 120.dp, 36.dp, showGoalLabel = false) }) else null,
        // The spoken label starts with the word Gewicht ("Gewicht 84,2 kg, gewogen 28 november. Nog 4,5 kg tot 80,0 kg. Je gewicht daalt …").
        spoken = wl.spoken,
        line2 = (wl.tileLine2 ?: wl.line2)?.takeIf { lines },
        line2Apart = wl.noTrendYet,
        lineTag = if (wl.goalLine) TodayTags.GOAL_LINE else TodayTags.TREND_LINE,
        line2Tag = TodayTags.TREND_LINE,
        tile = TileDomain.WEIGHT, dense = !lines,
        neighbourScale = pair.neighbour, sideBySide = pair.sideBySide, onScale = pair.onScale,
    )
}

/** A readout while its section loads: the label row's height and a band for the value (no shimmer). */
@Composable
private fun ReadoutLoading(modifier: Modifier) {
    Column(modifier.fillMaxWidth().padding(top = Gc.spacing.s8), verticalArrangement = Arrangement.spacedBy(Gc.spacing.s8)) {
        Box(Modifier.width(64.dp).height(15.dp).clip(Gc.shapes.control).background(Gc.colors.surface2))
        Box(Modifier.fillMaxWidth().height(29.dp).clip(Gc.shapes.control).background(Gc.colors.surface2))
    }
}

/** The food meter at readout size (v5 §5): 6 pt, the Eten hue = eaten, `surface` = the track on the tile, a 1.5 pt ink tick = the target. */
@Composable
private fun MiniMeter(fill: Float, tick: Float) {
    val c = Gc.colors
    Canvas(Modifier.fillMaxWidth().height(14.dp).clearAndSetSemantics { }) {
        val h = 6.dp.toPx()
        val top = (size.height - h) / 2
        drawRoundRect(c.surface, Offset(0f, top), Size(size.width, h), CornerRadius(h / 2))
        if (fill > 0f) drawRoundRect(c.food, Offset(0f, top), Size(size.width * fill, h), CornerRadius(h / 2))
        val x = (size.width * tick).coerceIn(0.75.dp.toPx(), size.width - 0.75.dp.toPx())
        drawLine(c.ink, Offset(x, 0f), Offset(x, size.height), 1.5.dp.toPx())
    }
}

// ---- the prompt slot's other cards ----

/** Priority 4 (§4.4): the Sunday draft, "Je weekvoorstel staat klaar", "Voorstel voor 7 – 13 dec" and "Je week", which pushes the week. */
@Composable
internal fun draftCard(plan: PlanStore?, onOpen: (String) -> Unit, quiet: Boolean = false): (@Composable () -> Unit)? {
    val lang = LocalLang.current
    val door = plan?.let { draftDoor(it, onOpen) } ?: return null
    val body = door.preview?.let { PlanText.w(lang, "draft.banner", "range" to it) }
    // [quiet]: the verdict's pending "Nu ophalen" is the screen's one ink action (D6, ADR 0024 §4.1).
    return { PromptCard(door.title, body, door.action ?: lang.plan["week.title"], door.onOpen, Modifier.testTag(TodayTags.PROMPT), actionKind = if (quiet) ActionKind.Secondary else ActionKind.Primary) }
}

/**
 * Priority 5 (R14, §4.8 step 3): Aan de slag while steps are open and the setup is not dismissed: the lede, "2 van 5", "Instellen"
 * (pushes the setup page in Vandaag's stack) and "Niet meer tonen" (the existing dismiss; Settings keeps its row).
 */
@Composable
internal fun setupCard(coach: CoachStore?, onOpen: (String) -> Unit, quiet: Boolean = false): (@Composable () -> Unit)? {
    val lang = LocalLang.current
    val weekOn = dev.opencoach.mobile.ui.screens.settings.weekIsOn()
    val setup = (coach?.setup?.state?.collectAsState()?.value as? LoadState.Data)?.value ?: return null
    if (!setup.show || setup.steps.none { !it.done }) return null
    val progress = PlanText.w(lang, "setup.progress", "done" to setup.steps.count { it.done }.toString(), "total" to setup.steps.size.toString())
    return {
        PromptCard(
            lang.plan["setup.title"], dev.opencoach.mobile.text.FunctionsText.weekText(weekOn, "setup.lede", lang), lang.plan["setup.open"], { onOpen("settings:setup") }, Modifier.testTag(TodayTags.PROMPT),
            secondary = lang.plan["setup.dismiss"], onSecondary = { coach.dismissSetup() }, progress = progress,
            actionKind = if (quiet) ActionKind.Secondary else ActionKind.Primary,
        )
    }
}

/** A door of Vandaag's list (Kracht, Fitter of voorzichtig, Alle cijfers, Dagboek): one row with its preview and ›. */
internal data class TodayDoor(val title: String, val preview: String?, val tag: String? = null, val onOpen: () -> Unit)

/**
 * D78: the one disclosure at the end of Vandaag. The row sits in its own plain section; [body] appears BELOW it (nothing above moves, focus
 * stays on the row): 200 ms ease-out height, none under Reduce Motion. Spoken as a button with the state `disclosure.collapsed` / `.expanded`.
 *
 * #212: the row is the last thing on the page, so what opened stood under the tab bar and the tap seemed to do nothing. A tap that opens
 * moves the page up until the content stands clear of the bar, never so far that the row leaves the page ([AllSpotsRow.scrollDelta], the
 * same rule as the spots; at large text the row comes to the top). A row that was remembered open moves nothing.
 */
@Composable
internal fun MoreDisclosure(
    open: Boolean,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier,
    /** V5-2 §13.1 row 9: the doors card, the disclosure row LAST in the same card (no doors: the row alone). */
    doors: List<TodayDoor> = emptyList(),
    /** False (no Garmin, CHECKIN call): the card has the doors only. */
    disclosure: Boolean = true,
    /** The page's scroll and its scrolling area (null in a preview: the page is not moved). */
    scroll: ScrollState? = null,
    area: () -> LayoutCoordinates? = { null },
    body: @Composable () -> Unit = {},
) {
    val r = LocalLang.current.redesign
    val reduced = Gc.motion.reduced
    var tapped by remember { mutableStateOf(false) }
    var row by remember { mutableStateOf<LayoutCoordinates?>(null) }
    var section by remember { mutableStateOf<LayoutCoordinates?>(null) }
    var bodyHeight by remember { mutableIntStateOf(0) }
    val clearancePx = with(LocalDensity.current) { LocalBottomClearance.current.toPx() }
    val marginPx = with(LocalDensity.current) { 8.dp.toPx() }
    val titleToTop = Gc.a11y.accessibilitySize
    LaunchedEffect(open) {
        if (!open || !tapped || scroll == null) return@LaunchedEffect
        tapped = false
        // The content has its full height after two frames (only its clip still grows), so the place it ends is known before it is all there.
        withFrameNanos { }
        withFrameNanos { }
        val page = area()?.takeIf { it.isAttached } ?: return@LaunchedEffect
        val top = row?.takeIf { it.isAttached }?.let { page.localPositionOf(it, Offset.Zero).y } ?: return@LaunchedEffect
        val bottom = section?.takeIf { it.isAttached }?.let { page.localPositionOf(it, Offset.Zero).y + it.size.height + bodyHeight } ?: return@LaunchedEffect
        val delta = AllSpotsRow.scrollDelta(top, bottom, page.size.height.toFloat(), clearancePx, marginPx, titleToTop)
        if (delta <= 0f) return@LaunchedEffect
        // The page can only move into room that is there, and the clip is still opening. The limit is for a page that never gets that long
        // (large text brings the row to the top): it then moves as far as it can.
        val target = (scroll.value + delta).toInt()
        withTimeoutOrNull(500) { snapshotFlow { scroll.maxValue }.first { it >= target } }
        if (reduced) scroll.scrollBy(delta) else scroll.animateScrollBy(delta)
    }
    Column(modifier) {
        GcListSection(Modifier.testTag(TodayTags.DOORS).onGloballyPositioned { section = it }) {
            doors.forEach { d -> GcListItem(d.title, supporting = d.preview, onClick = d.onOpen, modifier = d.tag?.let { Modifier.testTag(it) } ?: Modifier) }
            if (disclosure) GcListItem(
                r["today.more"], supporting = r["today.more.sub"], disclosure = open, onClick = { tapped = !open; onToggle() },
                stateDescription = r[if (open) "disclosure.expanded" else "disclosure.collapsed"],
                modifier = Modifier.testTag(TodayTags.MORE).onGloballyPositioned { row = it },
            )
        }
        AnimatedVisibility(
            visible = open,
            enter = if (reduced) EnterTransition.None else expandVertically(tween(200, easing = LinearOutSlowInEasing)),
            exit = if (reduced) ExitTransition.None else shrinkVertically(tween(200, easing = LinearOutSlowInEasing)),
        ) {
            Column(Modifier.fillMaxWidth().onSizeChanged { bodyHeight = it.height }.padding(top = 12.dp).testTag(TodayTags.MORE_BODY), verticalArrangement = Arrangement.spacedBy(12.dp)) { body() }
        }
    }
}

/** The doors at the foot of Vandaag (VA10, A5): a plain list, flat on `bg`, hairlines between the rows. */
@Composable
internal fun TodayDoors(doors: List<TodayDoor>, modifier: Modifier = Modifier) {
    if (doors.isEmpty()) return
    GcListSection(modifier) {
        doors.forEach { d -> GcListItem(d.title, supporting = d.preview, onClick = d.onOpen) }
    }
}
