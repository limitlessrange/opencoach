package dev.opencoach.mobile.ui.screens.food

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.ui.focus.focusRequester
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import dev.opencoach.mobile.ui.components.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.opencoach.mobile.api.ApiException
import dev.opencoach.mobile.api.FoodDay
import dev.opencoach.mobile.api.GoalSource
import dev.opencoach.mobile.api.TargetHistoryDay
import dev.opencoach.mobile.format.formatDayShort
import dev.opencoach.mobile.format.formatNumber
import dev.opencoach.mobile.i18n.food
import dev.opencoach.mobile.i18n.plan
import dev.opencoach.mobile.i18n.v4
import dev.opencoach.mobile.state.CoachStore
import dev.opencoach.mobile.state.FoodStore
import dev.opencoach.mobile.state.LoadState
import dev.opencoach.mobile.state.PlanStore
import dev.opencoach.mobile.state.message
import dev.opencoach.mobile.text.FoodText
import dev.opencoach.mobile.text.Lede
import dev.opencoach.mobile.api.GarminMode
import dev.opencoach.mobile.api.TargetNeeds
import dev.opencoach.mobile.api.TargetSource
import dev.opencoach.mobile.i18n.noGarmin
import dev.opencoach.mobile.text.NoGarminText
import dev.opencoach.mobile.ui.LocalNoGarmin
import dev.opencoach.mobile.ui.components.GcListItem
import dev.opencoach.mobile.ui.components.GcListSection
import dev.opencoach.mobile.ui.components.ResultLine
import dev.opencoach.mobile.ui.LocalLang
import dev.opencoach.mobile.ui.Page
import dev.opencoach.mobile.ui.components.BackLink
import dev.opencoach.mobile.ui.components.BreakText
import dev.opencoach.mobile.ui.components.CairnPullBox
import dev.opencoach.mobile.ui.components.ErrorState
import dev.opencoach.mobile.ui.components.Hairline
import dev.opencoach.mobile.ui.components.drawnOnly
import dev.opencoach.mobile.ui.components.gcClickable
import dev.opencoach.mobile.ui.theme.Gc

/** What Dagdoel asks of its host: back to Eten, and the door to "Afvallen of aankomen" (the settings sheet at the Coach page). */
class TargetNav(val onBack: () -> Unit, val openPace: () -> Unit, /** ADR 0022 F22 (D76): the offer door opens the profile form at the carb switch. */ val openCarb: () -> Unit = {})

private val WIDE = 940.dp

/**
 * Dagdoel (docs/design/v4/food.md section 8-9): today's target as a ledger (expenditure, deficit, training, floor, sum,
 * protein), the last 8 weeks, how it learns, and the pace. It always explains today (`GET /api/food` without a date).
 */
@Composable
fun TargetScreen(food: FoodStore, coach: CoachStore, plan: PlanStore?, nav: TargetNav) {
    val lang = LocalLang.current
    val state by food.row.state.collectAsState()
    val history by food.history.state.collectAsState()
    val profile = (coach.profile.state.collectAsState().value as? LoadState.Data)?.value
    val garminGoal = (plan?.weight?.state?.collectAsState()?.value as? LoadState.Data)?.value?.takeIf { it.goalSource == GoalSource.GARMIN }?.goalKg
    val env = LocalNoGarmin.current
    LaunchedEffect(food, env) {
        env?.functions?.view?.reloadIfStale()
        food.row.reload()
        food.history.reload()
        coach.profile.reload()
        plan?.weight?.reload()
    }
    val goalWeight = profile?.weightGoalKg != null || garminGoal != null
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val wide = maxWidth >= WIDE
        CairnPullBox(refreshing = (state as? LoadState.Data)?.refreshing == true, onRefresh = { food.row.reload(); food.history.reload() }, fetchingLabel = lang.v4.fetching) {
            when (val s = state) {
                is LoadState.Loading -> Page(maxWidth = 1240.dp) { TargetHeader(nav); TargetSkeleton() }
                is LoadState.Error -> Page(maxWidth = 1240.dp) {
                    TargetHeader(nav)
                    val e = s.error
                    if (e.kind == ApiException.Kind.NETWORK || e.status == 502) ErrorState(lang.dict.v2.errorTitle, e.message(lang), lang.dict.v2.retry, onRetry = { food.row.reload() }, null, null)
                    else Polite(lang.food["target.loadError"], Modifier.padding(top = 12.dp))
                }
                is LoadState.Data -> {
                    // ADR 0033 section 5.4: a source this app does not know reads as NONE (no ledger, no invented number).
                    val day = s.value.let { d -> if (d.target?.source == TargetSource.UNKNOWN) d.copy(target = null) else d }
                    // The door's value: what the profile says now (a saved change shows at once), else what the target was computed with (F23).
                    val doorValue = FoodText.profileDirectionValue(profile, lang) ?: day.target?.let { FoodText.targetDirectionValue(it, lang) }
                    val hist = (history as? LoadState.Data)?.value?.days
                    val historyFailed = history is LoadState.Error
                    if (wide) Row(Modifier.fillMaxSize().padding(horizontal = Gc.spacing.gutter), horizontalArrangement = Arrangement.spacedBy(40.dp)) {
                        Column(Modifier.weight(7f).verticalScroll(rememberScrollState()).padding(top = Gc.spacing.s12, bottom = Gc.spacing.s24)) {
                            TargetHeader(nav)
                            LedgerPart(day, goalWeight, profile?.weightPaceKgPerWeek)
                            BodyDoor(day)
                            HistoryPart(hist, historyFailed, day.date, wide = true)
                        }
                        Column(Modifier.weight(4f).verticalScroll(rememberScrollState()).padding(top = Gc.spacing.s24 + 44.dp, bottom = Gc.spacing.s24)) {
                            LearnPart(day, hist)
                            PaceDoor(doorValue, medicalKey(day), nav.openPace)
                            CarbOfferDoor(day, nav.openCarb)
                            Foot(lang.food["target.disclaimer"], Modifier.padding(top = 16.dp), soft = true)
                        }
                    } else Page(maxWidth = 1240.dp) {
                        TargetHeader(nav)
                        LedgerPart(day, goalWeight, profile?.weightPaceKgPerWeek)
                        BodyDoor(day)
                        HistoryPart(hist, historyFailed, day.date, wide = false)
                        LearnPart(day, hist)
                        PaceDoor(doorValue, medicalKey(day), nav.openPace)
                        CarbOfferDoor(day, nav.openCarb)
                        Foot(lang.food["target.disclaimer"], Modifier.padding(top = 8.dp), soft = true)
                    }
                }
            }
        }
    }
}

@Composable
private fun TargetHeader(nav: TargetNav) {
    val lang = LocalLang.current
    BackLink("‹ " + lang.food["food.title"], nav.onBack)
    Text(lang.food["target.title"], style = Gc.type.subhead, color = Gc.colors.ink2)
}

@Composable
private fun TargetSkeleton() {
    Column(Modifier.padding(top = 16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Band(null, 32.dp)
        Band(null, 21.dp)
        repeat(5) { Band(null, 52.dp) }
        Band(null, 132.dp)
        Band(null, 72.dp)
    }
}

@Composable
private fun LedgerPart(day: FoodDay, goalWeight: Boolean, profilePace: Double?) {
    val lang = LocalLang.current
    val target = day.target
    Column(Modifier.fillMaxWidth()) {
        if (target != null) {
            FoodLede(Lede(FoodText.w(lang, "target.lede", "kcal" to FoodText.n(target.kcal, lang)), lang.food["target.ledeTail"]), Modifier.padding(top = 8.dp))
            Text(FoodText.howLine(target, lang), style = Gc.type.subheadRegular, color = Gc.colors.ink2, modifier = Modifier.padding(top = 8.dp).testTag(TargetTags.HOW))
            val rows = remember(target, goalWeight, lang, profilePace) { FoodText.ledger(target, goalWeight, lang, profilePace) }
            Column(Modifier.padding(top = 16.dp).fillMaxWidth().clip(Gc.shapes.panel).background(Gc.colors.surface).semantics { }) {
                rows.forEachIndexed { i, r ->
                    if (i > 0) { if (r.rule) Box(Modifier.fillMaxWidth().height(1.5.dp).background(Gc.colors.ink)) else Hairline() }
                    // At an accessibility size the value goes under the label: beside it the label column was squeezed until words broke.
                    val stacked = Gc.a11y.accessibilitySize
                    val label: @Composable () -> Unit = {
                        BreakText(r.label, style = if (r.strong) Gc.type.takeaway else Gc.type.subheadRegular, color = Gc.colors.ink)
                        if (stacked && r.value.isNotEmpty()) Text(r.value, style = Gc.type.num, color = Gc.colors.ink)
                        r.note?.let { BreakText(it, style = Gc.type.footnote, color = Gc.colors.ink3) }
                        // The carb row's second foot line: the guide's grams when the day's target capped them (D76).
                        r.extraNote?.let { BreakText(it, style = Gc.type.footnote, color = Gc.colors.ink3) }
                    }
                    Row(
                        Modifier.fillMaxWidth().heightIn(min = 52.dp).padding(horizontal = 16.dp, vertical = 8.dp).clearAndSetSemantics { contentDescription = FoodText.ledgerSpoken(r) },
                        verticalAlignment = Alignment.Top,
                    ) {
                        Column(Modifier.weight(1f).padding(end = if (stacked) 0.dp else 12.dp)) { label() }
                        if (!stacked) Text(r.value, style = Gc.type.num, color = Gc.colors.ink, softWrap = false, textAlign = TextAlign.End)
                    }
                }
            }
            // ADR 0022 F22 (D76): the doctor line under the panel (foot, ink2), the same safety line as the chat and the planner carry.
            FoodText.carbMedical(target, lang)?.let { Text(it, style = Gc.type.footnote, color = Gc.colors.ink2, modifier = Modifier.padding(top = 8.dp).testTag(TargetTags.CARB_MEDICAL)) }
        } else {
            // Source NONE: no ledger, nothing to add up and no invented number.
            Text(lang.food["target.ledeNone"], style = Gc.type.lede, color = Gc.colors.ink, modifier = Modifier.padding(top = 8.dp).semantics { heading() })
            // ADR 0033 section 5.4: `targetNeeds` BODY says "Zonder Garmin schatten we je startdoel ..." (not the Garmin-days sentence), WEIGHT asks for a weight.
            val body = when (day.targetNeeds) {
                TargetNeeds.BODY -> lang.noGarmin["nog.target.none"]
                TargetNeeds.WEIGHT -> lang.noGarmin["nog.body.needsWeight"]
                else -> lang.food["target.noneBody"]
            }
            Text(body, style = Gc.type.subheadRegular, color = Gc.colors.ink2, modifier = Modifier.padding(top = 8.dp).testTag(TargetTags.NONE_BODY))
        }
    }
}

/**
 * The doors of the starting target (ADR 0033 section 5.4, D92): `nog.body.door` ("Startdoel instellen") when `targetNeeds` is BODY or WEIGHT, the
 * edit door `fn.bodyData` ("Gegevens voor je startdoel") under a BODY target, only while Eten is on; and the "Verwijderd." line after a removal.
 */
@Composable
private fun BodyDoor(day: FoodDay) {
    val env = LocalNoGarmin.current ?: return
    val lang = LocalLang.current
    val t = lang.noGarmin
    val functions = env.functions.view.state.collectAsState().value
    val mode = NoGarminText.mode(functions)
    val foodOn = (functions as? LoadState.Data)?.value?.food?.on != false
    val removed by env.manual.bodyResult.collectAsState()
    val needs = day.targetNeeds
    val source = day.target?.source
    val label = when {
        needs == TargetNeeds.BODY || needs == TargetNeeds.WEIGHT -> t["nog.body.door"]
        source == TargetSource.BODY && foodOn -> NoGarminText.bodyDataDoor(lang)
        else -> null
    }
    // E30: the line (a removal, the 409 of the form's weight) stays until the person leaves the page.
    DisposableEffect(env) { onDispose { env.manual.clearBodyResult() } }
    if (mode == GarminMode.CONNECTED && label == null && removed == null) return
    Column(Modifier.fillMaxWidth().padding(top = 16.dp)) {
        if (label != null) {
            GcListSection { GcListItem(label, onClick = { env.manual.clearResults(); env.open("food-body", "") }, modifier = Modifier.testTag(TargetTags.BODY_DOOR)) }
        }
        removed?.let { ResultLine(NoGarminText.resultWord(it, lang), Modifier.testTag(TargetTags.BODY_REMOVED), rule = false) }
    }
}

// ---- how it learns, the pace ----

@Composable
private fun LearnPart(day: FoodDay, history: List<TargetHistoryDay>?) {
    val lang = LocalLang.current
    // E35: without a Garmin (NONE, PENDING) the weight line names Gewicht; the floor line follows `target.floorBasis` (E48: none for a null
    // basis without a key). o3-fixes-2 C9: while the mode loads or failed, the lines that could name Garmin wait.
    val env = LocalNoGarmin.current
    val functions = env?.functions?.view?.state?.collectAsState()?.value
    val mode = NoGarminText.knownMode(if (env == null) null else functions)
    val lines = remember(day, history, lang, mode) { FoodText.learnLines(day.target, history, lang, mode = mode) }
    Column(Modifier.fillMaxWidth().padding(top = 24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(lang.food["target.learn"], style = Gc.type.takeaway, color = Gc.colors.ink, modifier = Modifier.semantics { heading() })
        lines.forEach { BreakText(it, style = Gc.type.subheadRegular, color = Gc.colors.ink2) }
    }
}

@Composable
private fun PaceDoor(value: String?, medicalKey: String?, onClick: () -> Unit) {
    val lang = LocalLang.current
    Column(Modifier.padding(top = 16.dp)) {
        Hairline()
        val stacked = Gc.a11y.accessibilitySize
        Row(
            Modifier.fillMaxWidth().heightIn(min = 48.dp).gcClickable(role = Role.Button, onClick = onClick).clearAndSetSemantics { contentDescription = FoodText.plain(listOfNotNull(lang.food["target.paceLink"], value).joinToString(", ")); role = Role.Button }.padding(vertical = if (stacked) 6.dp else 0.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (stacked) Column(Modifier.weight(1f)) {
                Text(lang.food["target.paceLink"], style = Gc.type.subhead.copy(fontWeight = FontWeight(600)), color = Gc.colors.ink)
                value?.let { Text(it, style = Gc.type.subheadRegular, color = Gc.colors.ink2) }
            } else {
                Text(lang.food["target.paceLink"], style = Gc.type.subhead.copy(fontWeight = FontWeight(600)), color = Gc.colors.ink)
                Text(value.orEmpty(), style = Gc.type.subheadRegular, color = Gc.colors.ink2, textAlign = TextAlign.End, modifier = Modifier.weight(1f).padding(horizontal = 8.dp))
            }
            Text("›", style = Gc.type.takeaway, color = Gc.colors.ink3)
        }
        Hairline()
        // UX2 / ADR 0022 F17.2, F23: a deficit (target.medical) or a surplus (target.medical.GAIN) asks the person with a condition or
        // medication to check the pace with the huisarts first.
        if (medicalKey != null) Text(lang.food[medicalKey], style = Gc.type.footnote, color = Gc.colors.ink3, modifier = Modifier.padding(top = 8.dp).testTag(TargetTags.MEDICAL))
    }
}

/**
 * ADR 0022 F22 (D76): the carb offer, a door after "Tempo aanpassen" while the guide is OFFER: "Koolhydraten voor je training", value "Uit";
 * it opens the profile form at the switch (nothing is turned on from here, the switch is saved with Opslaan).
 */
@Composable
private fun CarbOfferDoor(day: FoodDay, onClick: () -> Unit) {
    val target = day.target ?: return
    if (!FoodText.carbOffer(target)) return
    val lang = LocalLang.current
    val label = lang.food["profile.carbGuide"]
    val value = lang.plan["coach.off"]
    val note = lang.food["target.carbsOffer"]
    Column(Modifier.padding(top = 16.dp).testTag(TargetTags.CARB_OFFER)) {
        Hairline()
        val stacked = Gc.a11y.accessibilitySize
        Row(
            Modifier.fillMaxWidth().heightIn(min = 48.dp).gcClickable(role = Role.Button, onClick = onClick)
                .clearAndSetSemantics { contentDescription = FoodText.plain(listOf(label, value, note).joinToString(", ")); role = Role.Button }
                .padding(vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                if (stacked) {
                    Text(label, style = Gc.type.subhead.copy(fontWeight = FontWeight(600)), color = Gc.colors.ink)
                    Text(value, style = Gc.type.subheadRegular, color = Gc.colors.ink2)
                } else Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(label, style = Gc.type.subhead.copy(fontWeight = FontWeight(600)), color = Gc.colors.ink, modifier = Modifier.weight(1f))
                    Text(value, style = Gc.type.subheadRegular, color = Gc.colors.ink2, textAlign = TextAlign.End, modifier = Modifier.padding(horizontal = 8.dp))
                }
                Text(note, style = Gc.type.footnote, color = Gc.colors.ink3)
            }
            Text("›", style = Gc.type.takeaway, color = Gc.colors.ink3)
        }
        Hairline()
    }
}

/** Test tags of Dagdoel. */
internal object TargetTags {
    const val MEDICAL = "target.medical"
    const val HOW = "target.how"
    const val CARB_MEDICAL = "target.carbMedical"
    const val CARB_OFFER = "target.carbOffer"
    const val NONE_BODY = "target.noneBody"
    const val BODY_DOOR = "target.bodyDoor"
    const val BODY_REMOVED = "target.bodyRemoved"
}

/**
 * ADR 0022 F17.2, F23: the doctor line under the door: `target.medical` with a deficit, `target.medical.GAIN` with a surplus, none for
 * "Gewicht houden", not chosen or a reached goal.
 */
internal fun medicalKey(day: FoodDay): String? = day.target?.let { FoodText.medicalKey(it) }

// ---- the history chart (food.md 9) ----

/** "De laatste 8 weken" (food.md 9): the intake/target chart and the weight small multiple; also on the Gewicht page (R16). */
@Composable
internal fun HistoryPart(history: List<TargetHistoryDay>?, failed: Boolean, today: String, wide: Boolean, headingFocus: androidx.compose.ui.focus.FocusRequester? = null) {
    val lang = LocalLang.current
    Column(Modifier.fillMaxWidth().padding(top = 24.dp)) {
        // Gewicht passes a requester: focus that was inside "Gegeten en verbrand" goes to this heading when the chart takes over (D98 R5). Dagdoel passes none.
        val focus = if (headingFocus == null) Modifier else Modifier.focusRequester(headingFocus).focusable()
        Text(lang.food["target.history"], style = Gc.type.takeaway, color = Gc.colors.ink, modifier = focus.semantics { heading() })
        when {
            failed -> Polite(lang.food["target.historyError"], Modifier.padding(top = 8.dp))
            history == null -> Column(Modifier.padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { Band(null, 132.dp); Band(null, 72.dp) }
            else -> HistoryChart(history, today, wide)
        }
    }
}

@Composable
private fun HistoryChart(all: List<TargetHistoryDay>, today: String, wide: Boolean) {
    val lang = LocalLang.current
    val c = Gc.colors
    // E42, E47: for mode ≠ CONNECTED (and while the mode is not known yet, o3-fixes-2 C9) Garmin's burned calories are not drawn; BODY and
    // ADAPTIVE lines stay. E44: a BODY line has its own key and end label, and is not drawn when it equals the target on every drawn day.
    val env = LocalNoGarmin.current
    val functions = env?.functions?.view?.state?.collectAsState()?.value
    val mode = NoGarminText.knownMode(if (env == null) null else functions)
    val days = remember(all, today, mode) { FoodText.hideFlatExpenditure(FoodText.chartExpenditure(FoodText.chartDays(all, today), mode), mode) }
    val words = remember(days) { FoodText.expenditureWords(days) }
    val weeks = remember(days) { FoodText.weekSummaries(days) }
    val spoken = remember(weeks, lang) { weeks.joinToString(" ") { FoodText.weekSpoken(it, lang) } }
    // F5 review: no plot 1 with fewer than 3 complete days or without any reference series (target or expenditure) in the 56 days.
    val fewComplete = FoodText.showsFewLine(days)
    val plot1 = !fewComplete && FoodText.hasReference(days)
    val gutter: Dp = if (wide) 120.dp else 96.dp
    val plotH: Dp = if (wide) 160.dp else 118.dp
    Column(Modifier.fillMaxWidth().padding(top = 8.dp).semantics { contentDescription = spoken }) {
        // F6 review S2: under 3 complete days the line says so, also when the weight mini still draws below it.
        if (fewComplete) {
            Text(lang.food["target.history.few"], style = Gc.type.subheadRegular, color = c.ink2)
        } else if (plot1) {
            val domain = FoodText.intakeDomain(days)
            if (domain != null) {
                val lastExpenditure = days.lastOrNull { it.expenditureKcal != null }?.expenditureKcal
                BoxWithConstraints(Modifier.fillMaxWidth().height(plotH + 14.dp + 4.dp).clearAndSetSemantics { }) {
                    val density = LocalDensity.current
                    val plotW = maxWidth - gutter
                    val lo = domain.first
                    val hi = domain.second
                    fun yDp(v: Double): Dp = plotH * ((hi - v) / (hi - lo)).toFloat()
                    Canvas(Modifier.fillMaxSize()) {
                        val w = with(density) { plotW.toPx() }
                        val h = with(density) { plotH.toPx() }
                        val n = days.size
                        val step = w / n
                        fun x(i: Int) = step * (i + 0.5f)
                        fun y(v: Double) = (h * ((hi - v) / (hi - lo))).toFloat()
                        // The baseline (edge-bg) and the lane under it.
                        drawLine(c.edge, Offset(0f, h), Offset(w, h), 1.dp.toPx())
                        // expenditure: a solid 1 pt ink2 step line (continuous + thin + ink2; the target is broken + heavy + ink)
                        val dash = Stroke(width = 1.dp.toPx())
                        var prevY: Float? = null
                        days.forEachIndexed { i, d ->
                            val e = d.expenditureKcal ?: run { prevY = null; return@forEachIndexed }
                            val ey = y(e)
                            val py = prevY
                            if (py != null && py != ey) drawLine(c.ink2, Offset(x(i) - step / 2, py), Offset(x(i) - step / 2, ey), dash.width, pathEffect = dash.pathEffect)
                            drawLine(c.ink2, Offset(x(i) - step / 2, ey), Offset(x(i) + step / 2, ey), dash.width, pathEffect = dash.pathEffect)
                            prevY = ey
                        }
                        // targets: a 2 pt ink dash per day (80 % of the day's width)
                        days.forEachIndexed { i, d -> d.targetKcal?.let { t -> drawLine(c.ink, Offset(x(i) - step * 0.4f, y(t)), Offset(x(i) + step * 0.4f, y(t)), 2.dp.toPx()) } }
                        // complete days: ink dots; incomplete days: hollow ink3 dots in the lane under the baseline
                        days.forEachIndexed { i, d ->
                            val v = d.intakeKcal ?: return@forEachIndexed
                            if (d.complete) drawCircle(c.ink, 2.5.dp.toPx(), Offset(x(i), y(v)))
                            else drawCircle(c.ink3, 2.5.dp.toPx(), Offset(x(i), h + 8.dp.toPx()), style = Stroke(1.dp.toPx()))
                        }
                    }
                    // One end label only, at the last expenditure (F5 review: the last plotted target is yesterday's, and today's is the lede).
                    lastExpenditure?.let { e ->
                        val parts = FoodText.endLabel(lang, words.endKey, "kcal" to FoodText.n(e, lang))
                        EndLabel(parts, gutter - 6.dp, Modifier.offset(plotW + 6.dp, (yDp(e).value - 7f).dp))
                    }
                    // The lane label only when an incomplete day sits in the lane.
                    if (days.any { !it.complete && it.intakeKcal != null }) Text(lang.food["target.history.lane"], style = Gc.type.chart, color = c.ink3, maxLines = 1, modifier = Modifier.offset(plotW + 6.dp, plotH + 1.dp))
                }
                AxisRow(days, gutter, lang)
                KeyRow(
                    intake = days.any { it.complete && it.intakeKcal != null }, target = days.any { it.targetKcal != null },
                    expenditure = days.any { it.expenditureKcal != null },
                    expenditureKey = words.keyKey,
                )
            }
        }
        WeightPlot(days, gutter)
    }
}

@Composable
private fun AxisRow(days: List<TargetHistoryDay>, gutter: Dp, lang: dev.opencoach.mobile.i18n.Lang) {
    val c = Gc.colors
    if (days.isEmpty()) return
    Row(Modifier.fillMaxWidth().padding(end = gutter).clearAndSetSemantics { }) {
        // At an accessibility size the axis keeps its two ends only: three labels in thirds broke "vandaag" inside the word at 320 pt.
        val ax = Gc.a11y.accessibilitySize
        Text(formatDayShort(days.first().date, lang), style = Gc.type.chart, color = c.ink3, modifier = Modifier.weight(1f), softWrap = !ax)
        if (!ax) Text(formatDayShort(days[days.size / 2].date, lang), style = Gc.type.chart, color = c.ink3, modifier = Modifier.weight(1f), textAlign = TextAlign.Center)
        Text(lang.food["target.history.today"], style = Gc.type.chart, color = c.ink3, modifier = if (ax) Modifier else Modifier.weight(1f), textAlign = TextAlign.End, softWrap = !ax)
    }
}

/**
 * D81 §2: an end label in the gutter, never truncated: "gem. verbrand 2.560" on one line when it fits [width], else the name over
 * the number (the name itself may wrap further at a large text size).
 */
@Composable
private fun EndLabel(parts: Pair<String, String>, width: Dp, modifier: Modifier) {
    val c = Gc.colors
    val style = Gc.type.chart
    val (name, number) = parts
    val one = if (number.isEmpty()) name else "$name $number"
    val measurer = rememberTextMeasurer()
    val widthPx = with(LocalDensity.current) { width.toPx() }
    val fits = remember(one, style, widthPx) { measurer.measure(one, style, softWrap = false, maxLines = 1).size.width <= widthPx }
    Column(modifier.width(width).testTag(FoodTargetTags.END_LABEL)) {
        if (fits) Text(one, style = style, color = c.ink, softWrap = false)
        else {
            BreakText(name, style = style, color = c.ink)
            Text(number, style = style, color = c.ink, softWrap = false)
        }
    }
}

/** The key under the chart: one row of entries (wrapping whole entries); at an accessibility size one entry per line (D81 §2). */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun KeyRow(intake: Boolean, target: Boolean, expenditure: Boolean, expenditureKey: String = "target.history.keyExpenditure") {
    val lang = LocalLang.current
    val c = Gc.colors
    // The key lists only the series that are drawn.
    val entries = listOfNotNull(
        if (intake) "● " + lang.food["target.history.keyIntake"] else null,
        if (target) "▬ " + lang.food["target.history.keyTarget"] else null,
        if (expenditure) "— " + lang.food[expenditureKey] else null,
    )
    if (Gc.a11y.accessibilitySize) {
        Column(Modifier.fillMaxWidth().padding(top = 8.dp).clearAndSetSemantics { }.testTag(FoodTargetTags.KEY), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            entries.forEach { BreakText(it, style = Gc.type.chartKey, color = c.ink2) }
        }
    } else {
        FlowRow(
            Modifier.fillMaxWidth().padding(top = 8.dp).clearAndSetSemantics { }.testTag(FoodTargetTags.KEY),
            horizontalArrangement = Arrangement.spacedBy(14.dp), verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            entries.forEach { Text(it, style = Gc.type.chartKey, color = c.ink2, softWrap = false) }
        }
    }
}

/** Test tags of the Dagdoel chart (D81 §2: the key and the end labels). */
object FoodTargetTags {
    const val KEY = "food-target-key"
    const val END_LABEL = "food-target-end-label"
}

/** ADR 0038 F8: the 8-week weight line is the weight hue, the now mark r 5 filled the same with a 1.5 pt ink outline. */
internal object WeightPlotStyle {
    fun lineColor(c: dev.opencoach.mobile.ui.theme.GcColors): androidx.compose.ui.graphics.Color = c.weight
    const val LINE_DP = 2f
    const val NOW_R_DP = 5f
    const val NOW_RING_DP = 1.5f
}

/** Plot 2: the 7-day weight average as a 2 pt weight-hue line with the standard now mark; absent with fewer than 3 weights. */
@Composable
private fun WeightPlot(days: List<TargetHistoryDay>, gutter: Dp) {
    val lang = LocalLang.current
    val c = Gc.colors
    if (FoodText.weightPoints(days) < 3) return
    val weights = days.map { it.weightAvg7Kg }
    val known = weights.filterNotNull()
    val lo = known.min()
    val hi = known.max()
    val pad = maxOf((hi - lo) * 0.12, 0.2)
    val plotH = 72.dp
    Column(Modifier.fillMaxWidth().padding(top = 16.dp)) {
        BoxWithConstraints(Modifier.fillMaxWidth().height(plotH).clearAndSetSemantics { }) {
            val density = LocalDensity.current
            val plotW = maxWidth - gutter
            val last = weights.lastOrNull { it != null }
            Canvas(Modifier.fillMaxSize()) {
                val w = with(density) { plotW.toPx() }
                val h = size.height
                val n = weights.size
                val step = w / n
                fun y(v: Double) = (h * ((hi + pad - v) / (hi - lo + 2 * pad))).toFloat()
                var prev: Offset? = null
                weights.forEachIndexed { i, v ->
                    if (v == null) return@forEachIndexed
                    val p = Offset(step * (i + 0.5f), y(v))
                    prev?.let { drawLine(WeightPlotStyle.lineColor(c), it, p, WeightPlotStyle.LINE_DP.dp.toPx(), cap = androidx.compose.ui.graphics.StrokeCap.Round) }
                    prev = p
                }
                // ADR 0038 F8: the now mark as WeightMini's: r 5 in the line's colour with a 1.5 pt ink outline.
                prev?.let {
                    drawCircle(WeightPlotStyle.lineColor(c), WeightPlotStyle.NOW_R_DP.dp.toPx(), it)
                    drawCircle(c.ink, WeightPlotStyle.NOW_R_DP.dp.toPx(), it, style = Stroke(WeightPlotStyle.NOW_RING_DP.dp.toPx()))
                }
            }
            if (last != null) EndLabel(FoodText.endLabel(lang, "target.history.weightEnd", "kg" to formatNumber(last, lang, 1)), gutter - 6.dp, Modifier.offset(plotW + 6.dp, plotH / 2 - 7.dp))
        }
        Text(lang.food["target.history.weight"], style = Gc.type.chartKey, color = c.ink2, modifier = Modifier.padding(top = 4.dp).width(280.dp).drawnOnly())
    }
}
