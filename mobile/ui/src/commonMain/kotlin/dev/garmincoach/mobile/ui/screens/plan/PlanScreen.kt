package dev.garmincoach.mobile.ui.screens.plan

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import dev.garmincoach.mobile.api.PlanDay
import dev.garmincoach.mobile.api.PlanSource
import dev.garmincoach.mobile.api.PlanStatus
import dev.garmincoach.mobile.api.PlannedWorkout
import dev.garmincoach.mobile.api.ProposalStatus
import dev.garmincoach.mobile.api.WeekResponse
import dev.garmincoach.mobile.api.WeekView
import dev.garmincoach.mobile.i18n.plan
import dev.garmincoach.mobile.i18n.v4
import dev.garmincoach.mobile.state.CoachStore
import dev.garmincoach.mobile.state.LoadState
import dev.garmincoach.mobile.state.PlanStore
import dev.garmincoach.mobile.state.WeekSlot
import dev.garmincoach.mobile.state.message
import androidx.compose.ui.platform.testTag
import dev.garmincoach.mobile.text.PlanText
import dev.garmincoach.mobile.text.WeighText
import dev.garmincoach.mobile.ui.LocalBottomClearance
import dev.garmincoach.mobile.ui.LocalLang
import dev.garmincoach.mobile.ui.LocalNativeNav
import dev.garmincoach.mobile.ui.Page
import dev.garmincoach.mobile.ui.components.ActionKind
import dev.garmincoach.mobile.ui.components.CairnPullBox
import dev.garmincoach.mobile.ui.components.DashedRule
import dev.garmincoach.mobile.ui.components.ErrorState
import dev.garmincoach.mobile.ui.components.GcButton
import dev.garmincoach.mobile.ui.components.GcButtonRow
import dev.garmincoach.mobile.ui.components.GcLede
import dev.garmincoach.mobile.ui.components.GcListItem
import dev.garmincoach.mobile.ui.components.GcListSection
import dev.garmincoach.mobile.ui.components.GcSegmented
import dev.garmincoach.mobile.ui.components.Hairline
import dev.garmincoach.mobile.ui.components.ListStyle
import dev.garmincoach.mobile.ui.components.ResultLine
import dev.garmincoach.mobile.ui.components.RoundIconButton
import dev.garmincoach.mobile.ui.components.Spinner
import dev.garmincoach.mobile.ui.components.StairGlyph
import dev.garmincoach.mobile.ui.components.gcClickable
import dev.garmincoach.mobile.ui.icons.GcIcons
import dev.garmincoach.mobile.ui.theme.Gc

/** What Week asks of its host: the screens it opens. Under the SwiftUI shell these push; under the Compose chrome they switch state. */
class PlanNav(
    val openCoach: () -> Unit,
    /** "coach" or "links": a page of the settings sheet. */
    val openSettings: (String) -> Unit,
    val openStrength: () -> Unit,
    val openWorkout: (Long) -> Unit,
    /** ADR 0026 section 4: the page of the person's own workout (a planned workout with a `workoutId`). */
    val openTemplate: (Long) -> Unit = {},
)

/**
 * Week, the third tab (ADR 0021, docs/design/v4/week-coach.md; redesign §8.6): the eyebrow, the lede (the plan's focus),
 * the week switch, then the days (phone: one column with the past collapsed; wide: a ledger with a shared time axis),
 * the doors (Wat de coach van je weet, Koppelingen), and on a draft the sticky decision bar. The weight row moved to Vandaag
 * and the Gewicht page (WK10); "Coach ›" and the gear are the shell's toolbar. Pull to refresh re-reads both weeks.
 */
@Composable
fun PlanScreen(plan: PlanStore, coach: CoachStore, nav: PlanNav, onSettings: (() -> Unit)?) {
    val lang = LocalLang.current
    LaunchedEffect(plan) {
        if (plan.thisWeek.state.value is LoadState.Loading) plan.reload()
        coach.reloadIfStale()
    }
    val selected by plan.selected.collectAsState()
    val thisState by plan.thisWeek.state.collectAsState()
    val nextState by plan.nextWeek.state.collectAsState()
    val state = if (selected == WeekSlot.THIS) thisState else nextState
    val refreshing = (state as? LoadState.Data)?.refreshing == true
    Box(Modifier.fillMaxSize()) {
        CairnPullBox(refreshing = refreshing, onRefresh = { plan.reload(); coach.reload() }, fetchingLabel = lang.v4.fetching) {
            when (val s = state) {
                is LoadState.Loading -> Page(maxWidth = 1240.dp) { WeekSkeleton() }
                is LoadState.Error -> Page(maxWidth = 1240.dp) {
                    val e = s.error
                    if (e.kind == dev.garmincoach.mobile.api.ApiException.Kind.NETWORK || e.status == 502) {
                        ErrorState(lang.dict.v2.errorTitle, e.message(lang), lang.dict.v2.retry, { plan.reload() }, null, null)
                    } else {
                        Text(lang.plan["week.title"], style = Gc.type.lede, color = Gc.colors.ink, modifier = Modifier.semantics { heading() })
                        Text(lang.plan["week.loadError"], style = Gc.type.body, color = Gc.colors.ink, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Assertive })
                    }
                }
                is LoadState.Data -> WeekContent(s.value, selected, nextState, plan, coach, nav, onSettings)
            }
        }
    }
}

/** Loading: the eyebrow's place, then static `band` blocks at their final positions (no shimmer). */
@Composable
private fun WeekSkeleton() {
    val band = Gc.colors.surface2
    Box(Modifier.fillMaxWidth().height(20.dp).background(band, Gc.shapes.inner))
    Box(Modifier.fillMaxWidth().height(64.dp).background(band, Gc.shapes.inner))
    Box(Modifier.width(220.dp).height(32.dp).background(band, Gc.shapes.inner))
    repeat(7) { Box(Modifier.fillMaxWidth().height(96.dp).background(band, Gc.shapes.panel)) }
}

@Composable
private fun WeekContent(
    week: WeekResponse,
    slot: WeekSlot,
    nextState: LoadState<WeekResponse>,
    plan: PlanStore,
    coach: CoachStore,
    nav: PlanNav,
    onSettings: (() -> Unit)?,
) {
    val lang = LocalLang.current
    val c = Gc.colors
    val today = plan.todayDate()
    val integrations = (coach.integrations.state.collectAsState().value as? LoadState.Data)?.value
    val profile = (coach.profile.state.collectAsState().value as? LoadState.Data)?.value
    val justAccepted by plan.justAccepted.collectAsState()
    val busy by plan.action.busy.collectAsState()
    val info = PlanText.shown(week)
    val draft = week.view == WeekView.DRAFT && info?.status == PlanStatus.DRAFT
    val generating = PlanText.generating(week)
    val failed = week.view == WeekView.DRAFT && info?.status == PlanStatus.FAILED
    val hasPlan = week.view != WeekView.NONE && info != null && info.status != PlanStatus.GENERATING && info.status != PlanStatus.FAILED
    val linked = (integrations?.calendar?.feeds?.isNotEmpty() == true) || week.days.any { it.busy.isNotEmpty() || it.allDayBusy }
    val hours = remember(week, profile) { PlanText.stripHours(week.days, profile?.earliest, profile?.latestEnd) }
    // Proposals belong to the accepted plan: never on a draft view.
    val open = if (week.view == WeekView.DRAFT) emptyList() else week.proposals.filter { it.status == ProposalStatus.OPEN }
    val showWhy = info?.source != PlanSource.FALLBACK
    var confirmDiscard by remember { mutableStateOf(false) }

    Box(Modifier.fillMaxSize()) {
        Page(maxWidth = 1240.dp) {
            BoxWithConstraints {
                val wide = maxWidth >= 860.dp
                Column {
                    // The eyebrow alone: the toolbar has Coach and Instellingen on every root (redesign R2). Design pass S10: the
                    // Compose chrome (only the snapshot host) no longer draws the old "Coach ›" and settings circle either.
                    Text(PlanText.eyebrow(week, lang), style = Gc.type.subhead, color = c.ink2, modifier = Modifier.fillMaxWidth())
                    Lede(week, slot, generating)
                    // A failed write says so at the verb ("Niet opgeslagen."); the verb stays and is disabled while it runs.
                    if (week.view == WeekView.NONE) {
                        GcButton(lang.plan["week.make"], { plan.makeDraft() }, Modifier.padding(top = 16.dp), kind = ActionKind.Primary, enabled = !busy)
                    }
                    if (failed) GcButton(lang.plan["week.retry"], { plan.makeDraft() }, Modifier.padding(top = 16.dp), kind = ActionKind.Primary, enabled = !busy)
                    ActionLine(plan)
                    if (justAccepted && week.view == WeekView.ACCEPTED) ResultLine(lang.plan["draft.accepted"])
                    if (week.view == WeekView.ACCEPTED) MealieLine(week, plan, nav)
                    // §8.6: the week switch, GcSegmented(Switch) at most 280 pt.
                    GcSegmented(
                        listOf(lang.plan["week.this"], lang.plan["week.next"]),
                        if (slot == WeekSlot.THIS) 0 else 1,
                        { plan.select(if (it == 0) WeekSlot.THIS else WeekSlot.NEXT) },
                        Modifier.padding(top = 20.dp).widthIn(max = 280.dp),
                        a11yLabel = lang.plan["nav.week"],
                    )
                    val next = (nextState as? LoadState.Data)?.value
                    if (slot == WeekSlot.THIS && next != null && next.view == WeekView.DRAFT && next.draft?.status == PlanStatus.DRAFT) {
                        NextReadyRow { plan.select(WeekSlot.NEXT) }
                    }
                    if (!linked && integrations != null) {
                        // D49 (ADR 0024 §2): "Koppel je agenda …" pushes Agenda's in this stack.
                        Text(lang.plan["week.noCalendar"], style = Gc.type.subheadRegular, color = c.ink2, modifier = Modifier.padding(top = 12.dp))
                        GcButton(lang.plan["settings.calendar"], { nav.openSettings("calendars") }, chevron = true)
                    }
                    Spacer(Modifier.height(16.dp))
                    // D49: with no plan and no calendar the day list is not drawn (seven rows with only a date say nothing).
                    // ADR 0025 A15: a week without a plan still lists its days when any has an item (fixed sessions, one-day extras).
                    val bareDays = !hasPlan && !linked && week.days.none { it.workouts.isNotEmpty() }
                    // ADR 0022 F25 (D80 section 3): the weigh days come from the profile in every view; with no plan and no calendar only
                    // those days are drawn (date head + line), the other six say nothing.
                    val weighOnly = week.copy(days = week.days.filter { it.weighIn != null })
                    if (bareDays && weighOnly.days.isEmpty()) Unit
                    else if (wide) Ledger(if (bareDays) weighOnly else week, hours, linked, hasPlan, today, open, showWhy, plan, coach, nav)
                    else Phone(if (bareDays) weighOnly else week, slot, hours, linked, hasPlan, today, open, showWhy, plan, coach, nav)
                    // WK10 (ADR 0024 §2): the weight row left the Week foot (Vandaag's Gewicht readout and page). The doors, then the
                    // re-plan verb.
                    Spacer(Modifier.height(28.dp))
                    Column(Modifier.widthIn(max = 560.dp)) {
                        Doors(profile, integrations, nav)
                        if (week.view == WeekView.ACCEPTED) GcButton(lang.plan["week.remake"], { plan.makeDraft() }, Modifier.padding(top = 12.dp), enabled = !busy)
                    }
                    if (draft) Spacer(Modifier.height(88.dp))
                }
            }
        }
        if (draft) {
            val planId = info.id
            // A12: the bar's surface runs to the screen edge under the floating tab bar; only its controls sit above it.
            Column(Modifier.align(Alignment.BottomCenter)) {
                // Native shell: "Gooi weg" asks through an iOS action sheet (the shell reads the plan id and whether a plan stays).
                val native = LocalNativeNav.current
                val askDiscard: (Boolean) -> Unit = { ask ->
                    if (native != null && ask) native.navigate("discard", "$planId|${if (week.accepted != null) "keep" else "none"}") else confirmDiscard = ask
                }
                DraftBar(week, confirmDiscard, busy, askDiscard, { plan.accept(planId) }, { confirmDiscard = false; plan.discard(planId) })
                Box(Modifier.fillMaxWidth().height(LocalBottomClearance.current).background(Gc.colors.surface))
            }
        }
    }
}

/** The last failed write of Week ("Niet opgeslagen."), or why a draft was refused (`week.pastWeek`); polite, at the verbs. */
@Composable
private fun ActionLine(plan: PlanStore) {
    val lang = LocalLang.current
    val error by plan.action.error.collectAsState()
    val draftError by plan.draftError.collectAsState()
    val text = when {
        draftError == "PAST_WEEK" -> lang.plan["week.pastWeek"]
        error != null && draftError == null -> lang.plan["action.notSaved"]
        else -> return
    }
    ResultLine(text)
}

@Composable
private fun Lede(week: WeekResponse, slot: WeekSlot, generating: Boolean) {
    val lang = LocalLang.current
    val l = PlanText.lede(week, lang, next = slot == WeekSlot.NEXT)
    Row(Modifier.padding(top = 6.dp), verticalAlignment = Alignment.Top) {
        if (generating) Box(Modifier.padding(top = 10.dp, end = 8.dp)) { Spinner() }
        GcLede(l.head, l.tail?.let { " $it" }.orEmpty(), Modifier.weight(1f))
    }
}

/**
 * The plan-level Mealie line of an accepted plan: sending, or not in Mealie with the retry and "Koppelingen ›", which opens the
 * Mealie page (ADR 0024 §2 D49 row, step-B review: a door about Mealie lands on Mealie, not on Agenda's).
 */
@Composable
private fun MealieLine(week: WeekResponse, plan: PlanStore, nav: PlanNav) {
    val lang = LocalLang.current
    val line = PlanText.mealieLine(week, lang) ?: return
    val failed = week.accepted?.mealieSync == dev.garmincoach.mobile.api.MealieSync.FAILED
    Column(Modifier.padding(top = 8.dp)) {
        Text(line, style = Gc.type.subheadRegular, color = Gc.colors.ink2, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
        if (failed) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                GcButton(lang.plan["week.mealie.retry"], { week.accepted?.let { plan.retryMealie(it.id) } })
                GcButton(lang.plan["settings.links"], { nav.openSettings("mealie") }, chevron = true, flush = false)
            }
        }
    }
}

@Composable
private fun NextReadyRow(onClick: () -> Unit) {
    val lang = LocalLang.current
    Column(Modifier.fillMaxWidth().padding(top = 12.dp)) {
        DashedRule()
        GcListItem(lang.plan["week.nextReady"], onClick = onClick)
    }
}

// ---- Days ----

private class DayCtx(
    val week: WeekResponse,
    val hours: Pair<Int, Int>,
    val linked: Boolean,
    val hasPlan: Boolean,
    val today: String,
    val open: List<dev.garmincoach.mobile.api.Proposal>,
    val showWhy: Boolean,
    val plan: PlanStore,
    val coach: CoachStore,
    val nav: PlanNav,
)

@Composable
private fun Phone(
    week: WeekResponse, slot: WeekSlot, hours: Pair<Int, Int>, linked: Boolean, hasPlan: Boolean, today: String,
    open: List<dev.garmincoach.mobile.api.Proposal>, showWhy: Boolean, plan: PlanStore, coach: CoachStore, nav: PlanNav,
) {
    val lang = LocalLang.current
    val ctx = DayCtx(week, hours, linked, hasPlan, today, open, showWhy, plan, coach, nav)
    // "Eerder deze week": from Tuesday on, the past days of this week are one row each (phone only).
    val pastDays = if (slot == WeekSlot.THIS) week.days.filter { it.date < today } else emptyList()
    var openPast by rememberSaveable { mutableStateOf(setOf<String>()) }
    if (pastDays.isNotEmpty()) {
        Text(lang.plan["week.earlier"], style = Gc.type.subhead, color = Gc.colors.ink2, modifier = Modifier.padding(bottom = 4.dp).semantics { heading() })
        pastDays.forEach { d ->
            val expanded = d.date in openPast
            PastRow(d, expanded, !showWhy, hasPlan) { openPast = if (expanded) openPast - d.date else openPast + d.date }
            if (expanded) PhoneDay(d, ctx, first = false, showStripAxis = false)
        }
        Spacer(Modifier.height(8.dp))
    }
    val shown = week.days.filter { it !in pastDays }
    shown.forEachIndexed { i, d ->
        if (i > 0) Hairline(Modifier.padding(vertical = 12.dp))
        PhoneDay(d, ctx, first = i == 0, showStripAxis = i == 0 && linked)
    }
}

@Composable
private fun PastRow(d: PlanDay, expanded: Boolean, fallbackPlan: Boolean, hasPlan: Boolean, onToggle: () -> Unit) {
    val lang = LocalLang.current
    val (titles, status) = PlanText.pastRow(d, lang, fallbackPlan, hasPlan)
    val spoken = "${PlanText.daySpoken(d, null, false, lang).removeSuffix(".")}: $titles${status?.let { ", $it" } ?: ""}. ${if (expanded) lang.plan["week.collapse"] else lang.plan["week.expand"]}"
    Row(
        Modifier.fillMaxWidth().heightIn(min = 44.dp).gcClickable(onClick = onToggle).semantics(mergeDescendants = true) { contentDescription = spoken },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(PlanText.dayShort(d.date, lang), style = Gc.type.subhead, color = Gc.colors.ink2, modifier = Modifier.width(84.dp))
        Text(titles, style = Gc.type.subheadRegular, color = Gc.colors.ink, modifier = Modifier.weight(1f))
        if (status != null) Text(status, style = Gc.type.subheadRegular, color = Gc.colors.ink2, modifier = Modifier.padding(start = 8.dp))
        Text(if (expanded) "⌃" else "⌄", style = Gc.type.subhead, color = Gc.colors.ink3, modifier = Modifier.padding(start = 8.dp))
    }
}

@Composable
private fun PhoneDay(d: PlanDay, ctx: DayCtx, first: Boolean, showStripAxis: Boolean) {
    val lang = LocalLang.current
    val c = Gc.colors
    val isToday = d.date == ctx.today
    Column(Modifier.fillMaxWidth()) {
        if (showStripAxis) StripAxis(ctx.hours)
        Row(
            Modifier.fillMaxWidth().padding(top = if (first) 0.dp else 4.dp).semantics(mergeDescendants = true) { contentDescription = PlanText.daySpoken(d, ctx.today, ctx.linked, lang) },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(PlanText.dayHead(d.date, ctx.today, lang), style = if (isToday) Gc.type.subhead.copy(fontWeight = FontWeight(720)) else Gc.type.subhead.copy(fontWeight = FontWeight(640)), color = c.ink, modifier = Modifier.weight(1f))
            if (isToday) CallWord(d)
            // D49 (phone): a day without a busy block and a workout has no strip; its head says "Geen afspraken" instead.
            else if (ctx.linked && d.busy.isEmpty() && !d.allDayBusy && d.workouts.isEmpty()) {
                Text(lang.plan["busy.none"], style = Gc.type.subheadRegular, color = c.ink2)
            }
        }
        if (ctx.linked && (isToday || d.busy.isNotEmpty() || d.allDayBusy || d.workouts.isNotEmpty())) {
            DayStrip(d, ctx.hours, if (isToday) ctx.plan.nowMinute() else null, Modifier.padding(top = 4.dp))
        }
        DayPlan(d, ctx, Modifier.padding(top = 6.dp))
    }
}

@Composable
private fun CallWord(d: PlanDay) {
    val lang = LocalLang.current
    val word = PlanText.callWord(d.callLevel, lang) ?: return
    val step = when (d.callLevel) {
        dev.garmincoach.mobile.api.CallLevel.REST -> 1
        dev.garmincoach.mobile.api.CallLevel.EASY -> 2
        dev.garmincoach.mobile.api.CallLevel.NORMAL -> 3
        dev.garmincoach.mobile.api.CallLevel.GO -> 4
        else -> 0
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        StairGlyph(step, width = 22.dp, height = 12.dp)
        Text(" $word", style = Gc.type.subhead, color = Gc.colors.ink)
    }
}

/** Workouts then meals of one day (the plan cell). A plan day without workouts says "▁ Rust". */
@Composable
private fun DayPlan(d: PlanDay, ctx: DayCtx, modifier: Modifier = Modifier) {
    val lang = LocalLang.current
    val c = Gc.colors
    val accepted = ctx.week.view == WeekView.ACCEPTED
    val overrides = remember { mutableStateOf(mapOf<Long, Boolean>()) }
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        // ADR 0023 section 9: a busy span that names a sport reads "Yoga 19:00–20:00" in front of the plan. The day's spoken label already
        // carries it (`busy.sportSpoken`), so the line is hidden from the screen reader instead of being read twice.
        d.busy.mapNotNull { PlanText.sportBusyLine(it, lang) }.forEach { line ->
            Text(line, style = Gc.type.subheadRegular, color = c.ink2, modifier = Modifier.heightIn(min = 24.dp).clearAndSetSemantics { })
        }
        if (ctx.hasPlan && d.workouts.isEmpty()) {
            // The title column, like the workouts' titles (A6).
            Row(Modifier.heightIn(min = 32.dp).padding(start = 52.dp), verticalAlignment = Alignment.CenterVertically) {
                StairGlyph(PlanText.step(dev.garmincoach.mobile.api.PlanIntensity.REST), width = 22.dp, height = 12.dp)
                Text(" " + PlanText.intensity(dev.garmincoach.mobile.api.PlanIntensity.REST, lang), style = Gc.type.subhead.copy(fontWeight = FontWeight(600)), color = c.ink)
            }
        }
        d.workouts.forEach { w ->
            val proposals = ctx.open.filter { it.workoutId == w.id }
            val expanded = overrides.value[w.id] ?: (d.date == ctx.today || proposals.isNotEmpty())
            // An item without a plan row (A15) has no accepted plan behind it but takes the same status answer, via its occurrence id.
            val options = PlanText.statusOptions(w, d.date, ctx.today, accepted)
            val track = options.isNotEmpty()
            WorkoutRow(
                w, expanded, { overrides.value = overrides.value + (w.id to !expanded) },
                why = if (ctx.showWhy) w.why else null,
                track = track, trackOptions = options, plan = ctx.plan,
                onOpenStrength = ctx.nav.openStrength, onOpenWorkout = ctx.nav.openWorkout, onOpenTemplate = ctx.nav.openTemplate,
                fallbackPlan = !ctx.showWhy,
                pastDay = d.date < ctx.today,
                date = d.date,
                moveTargets = if (PlanText.movable(ctx.week, d, w, ctx.today, ctx.plan.nowMinute(), lang)) {
                    PlanText.moveTargets(ctx.week.days, d.date, w.start, ctx.today, ctx.plan.nowMinute(), lang)
                } else emptyList(),
            ) {
                val coachOn = PlanText.coachOn(ctx.week)
                proposals.forEach { p ->
                    ProposalCard(p, PlanText.oldWorkout(p, ctx.week.days), showDay = false, plan = ctx.plan, onAsk = if (coachOn) ctx.nav.openCoach else null, modifier = Modifier.padding(start = 0.dp, top = 8.dp, bottom = 8.dp), fallbackPlan = !ctx.showWhy)
                }
            }
        }
        d.meals.forEach { m ->
            val line = PlanText.mealLine(m, lang)
            val slot = PlanText.meal(m.slot, lang)
            val suffix = " · " + if (m.fixed) dev.garmincoach.mobile.text.FixedMealText.note(lang) else lang.plan["mealie.FAILED"]
            val failedSuffix = line.endsWith(suffix)
            val body = line.removeSuffix(suffix).removePrefix(slot)
            Text(
                buildAnnotatedString {
                    withStyle(SpanStyle(fontWeight = FontWeight(560), color = c.ink2)) { append(slot) }
                    append(PlanText.nb(body))
                    if (failedSuffix) withStyle(SpanStyle(color = c.ink3)) { append(suffix) }
                },
                style = Gc.type.subheadRegular, color = c.ink,
                modifier = Modifier.padding(start = 52.dp, top = 2.dp).heightIn(min = 24.dp),
            )
        }
        // ADR 0022 F25 (D80 section 3): the weigh-in is the day's last line, in the meal-line grammar: label 560 ink2, the rest 400 ink, in the
        // title column, 24 pt min, top 2, not tappable. A missed past day reads like a planned one: no status, no colour, no count. No weight.
        WeighText.weekLine(d.weighIn, lang)?.let { line ->
            Text(
                buildAnnotatedString {
                    withStyle(SpanStyle(fontWeight = FontWeight(560), color = c.ink2)) { append(line.label) }
                    append(WeighText.SEP + line.rest)
                },
                style = Gc.type.subheadRegular, color = c.ink,
                modifier = Modifier.padding(start = 52.dp, top = 2.dp).heightIn(min = 24.dp).testTag(WEIGH_LINE_TAG).semantics { contentDescription = line.spoken },
            )
        }
    }
}

/** Test tag of the weigh-in line of a Week day (ADR 0022 F25). */
const val WEIGH_LINE_TAG = "plan.weighIn"

// ---- Wide ledger (content width >= 860) ----

@Composable
private fun Ledger(
    week: WeekResponse, hours: Pair<Int, Int>, linked: Boolean, hasPlan: Boolean, today: String,
    open: List<dev.garmincoach.mobile.api.Proposal>, showWhy: Boolean, plan: PlanStore, coach: CoachStore, nav: PlanNav,
) {
    val lang = LocalLang.current
    val c = Gc.colors
    val ctx = DayCtx(week, hours, linked, hasPlan, today, open, showWhy, plan, coach, nav)
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val strip = ((maxWidth - 128.dp - 56.dp) * 0.42f).coerceIn(240.dp, 400.dp)
        Column {
            if (linked) Row(Modifier.fillMaxWidth()) {
                Spacer(Modifier.width(128.dp + 28.dp))
                Box(Modifier.width(strip)) { StripAxis(hours) }
            }
            week.days.forEachIndexed { i, d ->
                if (i > 0) Hairline()
                val isToday = d.date == today
                Row(Modifier.fillMaxWidth().padding(vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(28.dp), verticalAlignment = Alignment.Top) {
                    Column(Modifier.width(128.dp).semantics(mergeDescendants = true) { contentDescription = PlanText.daySpoken(d, today, linked, lang) }) {
                        Text(PlanText.dayShort(d.date, lang), style = Gc.type.subhead.copy(fontWeight = FontWeight(if (isToday) 720 else 640)), color = c.ink)
                        when {
                            isToday -> {
                                Text(lang.plan["day.today"], style = Gc.type.subhead.copy(fontWeight = FontWeight(720)), color = c.ink)
                                CallWord(d)
                            }
                            d.allDayBusy -> Text(lang.plan["busy.allDay"], style = Gc.type.footnote, color = c.ink2)
                            else -> PlanText.energyWord(d, lang)?.let { Text(it, style = Gc.type.footnote, color = c.ink2) }
                        }
                    }
                    if (linked) Box(Modifier.width(strip).padding(top = 2.dp)) { DayStrip(d, hours, if (isToday) plan.nowMinute() else null) }
                    Box(Modifier.weight(1f)) { DayPlan(d, ctx) }
                }
            }
        }
    }
}

// ---- Doors ----

@Composable
internal fun Doors(profile: dev.garmincoach.mobile.api.CoachProfile?, integrations: dev.garmincoach.mobile.api.IntegrationsResponse?, nav: PlanNav, modifier: Modifier = Modifier) {
    val lang = LocalLang.current
    // "4 trainingen per week · basketbal di 19:30": the same short line as the web, from existing words (A7).
    val first = profile?.fixedSessions?.firstOrNull()
    val coachPreview = listOfNotNull(
        profile?.sessionsPerWeek?.let { "$it ${lang.plan["profile.sessionsPerWeek"].lowercase()}" },
        first?.let { "${PlanText.kind(it.kind, lang).lowercase()} ${PlanText.weekdayWord(it.weekday.iso, lang).lowercase()} ${it.start}" },
    ).joinToString(" · ").ifEmpty { profile?.goalText?.takeIf { it.isNotBlank() } }
    val noMealie = integrations != null && !integrations.mealie.configured
    val linksPreview = integrations?.let { if (noMealie) lang.plan["week.noMealie"] else PlanText.linksValue(it, lang) }
    // §8.6: "Wat de coach van je weet" pushes the coach page; the Koppelingen door pushes Agenda's, or the Mealie page while its
    // preview is about Mealie (`week.noMealie`, ADR 0024 §2 D49 row).
    GcListSection(modifier, style = ListStyle.Plain) {
        GcListItem(lang.plan["profile.title"], supporting = coachPreview, onClick = { nav.openSettings("coach") })
        GcListItem(lang.plan["settings.links"], supporting = linksPreview, onClick = { nav.openSettings(if (noMealie) "mealie" else "calendars") })
    }
}

// ---- The draft decision bar (D38) ----

/**
 * Sticky bottom bar on a draft: "Gooi weg" leading, "Neem dit plan" (the screen's one ink capsule) trailing. Discarding
 * asks first: the bar turns into the question with its consequence, "Annuleren" first and an outline "Gooi weg".
 */
@Composable
private fun DraftBar(week: WeekResponse, confirming: Boolean, busy: Boolean, setConfirming: (Boolean) -> Unit, onAccept: () -> Unit, onDiscard: () -> Unit) {
    val lang = LocalLang.current
    val c = Gc.colors
    // ADR 0021 R19: no elevation; a hair top border across the full width separates the bar from the page.
    Column(Modifier.fillMaxWidth().background(c.surface)) {
        Box(Modifier.fillMaxWidth().height(1.dp).background(c.hair))
        Column(Modifier.padding(horizontal = Gc.spacing.gutter, vertical = 8.dp)) {
            // §8.6: GcButtonRow, the commit trailing (last in the reading order); stacked full width at an accessibility size.
            if (!confirming) {
                GcButtonRow(
                    primary = { m -> GcButton(lang.plan["draft.accept"], onAccept, m, kind = ActionKind.Primary, enabled = !busy) },
                    secondary = { m -> GcButton(lang.plan["draft.discard"], { setConfirming(true) }, m, enabled = !busy) },
                    primaryTrailing = true,
                )
            } else {
                Text(lang.plan["draft.discardConfirm"], style = Gc.type.takeaway, color = c.ink, modifier = Modifier.padding(top = 4.dp).semantics { heading() })
                Text(PlanText.discardNote(week, lang), style = Gc.type.subheadRegular, color = c.ink2, modifier = Modifier.padding(top = 2.dp))
                GcButtonRow(
                    primary = { m -> GcButton(lang.plan["draft.discard"], onDiscard, m, kind = ActionKind.Secondary, enabled = !busy) },
                    secondary = { m -> GcButton(lang.v4.cancel, { setConfirming(false) }, m) },
                    primaryTrailing = true,
                )
            }
        }
    }
}
