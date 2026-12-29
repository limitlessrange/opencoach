package dev.opencoach.mobile.ui.screens.today

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import dev.opencoach.mobile.ui.components.Text
import androidx.compose.runtime.Composable
import dev.opencoach.mobile.format.formatNumber
import dev.opencoach.mobile.text.garminGoalToName
import dev.opencoach.mobile.text.goalRowValue
import dev.opencoach.mobile.ui.theme.Gc
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import dev.opencoach.mobile.api.ApiException
import dev.opencoach.mobile.i18n.food
import dev.opencoach.mobile.i18n.plan
import dev.opencoach.mobile.i18n.v4
import dev.opencoach.mobile.state.CoachNotice
import dev.opencoach.mobile.state.CoachStore
import dev.opencoach.mobile.state.FoodStore
import dev.opencoach.mobile.state.LoadState
import dev.opencoach.mobile.state.PlanStore
import dev.opencoach.mobile.state.message
import dev.opencoach.mobile.text.FoodText
import dev.opencoach.mobile.text.PlanText
import dev.opencoach.mobile.ui.LocalLang
import dev.opencoach.mobile.ui.LocalNoGarmin
import dev.opencoach.mobile.ui.Page
import dev.opencoach.mobile.i18n.noGarmin
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import dev.opencoach.mobile.text.EmptyPages
import dev.opencoach.mobile.ui.LocalNativeNav
import dev.opencoach.mobile.ui.components.ActionKind
import dev.opencoach.mobile.ui.components.CairnPullBox
import dev.opencoach.mobile.ui.components.DomainBand
import dev.opencoach.mobile.ui.components.EmptyFrame
import dev.opencoach.mobile.ui.components.ErrorState
import dev.opencoach.mobile.ui.components.GcButton
import dev.opencoach.mobile.ui.components.TileDomain
import dev.opencoach.mobile.ui.components.GcListItem
import dev.opencoach.mobile.ui.components.GcListNote
import dev.opencoach.mobile.ui.components.GcListSection
import dev.opencoach.mobile.ui.components.ResultLine
import dev.opencoach.mobile.ui.screens.food.Foot
import dev.opencoach.mobile.text.Burned
import dev.opencoach.mobile.text.NoGarminText
import dev.opencoach.mobile.ui.screens.plan.WeightRow
import dev.opencoach.mobile.ui.screens.settings.PACE_FORM_PATH
import dev.opencoach.mobile.ui.screens.settings.WEIGH_FORM_PATH
import dev.opencoach.mobile.i18n.weigh
import dev.opencoach.mobile.text.WeighText

/** Test tags of the Gewicht page's doors. */
internal object WeightTags {
    const val PACE = "weight.pace"
    const val WEIGH = "weight.weighDays"
    const val TARGET = "weight.target"
    const val SOURCE = "weight.source"
    const val GOAL = "weight.goal"
    /** ADR 0040 R4.1: "In Garmin staat nog 93,0 kg. ..." under Streefgewicht. */
    const val GOAL_NOTE = "weight.goalGarminDiffers"
    /** The empty page's band link "Gewicht invoeren ›", which focuses the form's weight field. */
    const val ADD_LINK = "weight.addLink"
}

/**
 * Gewicht (redesign R16, docs/redesign.md §8.2; push `weight`, title `weight.title`): "is my weight on track" as its own page, composed
 * from existing parts and existing data: the wide weight row (the latest kg, the trend and goal sentences, the ink mini over 90 days),
 * Streefgewicht and "Afvallen of aankomen" (both open the profile form as a contextual form sheet; Opslaan there leaves
 * `profile.saved` here), "De laatste 8 weken" (the Dagdoel history chart with its weight small multiple) and "Je dagdoel ›" (pushes
 * Dagdoel). No goal → no Streefgewicht row (the pace row stays). [onOpen] takes a door key: `settings:coach/coach-edit`, `food-target`.
 */
@Composable
fun WeightPage(plan: PlanStore, food: FoodStore, coach: CoachStore, onOpen: (String) -> Unit) {
    val lang = LocalLang.current
    val env = LocalNoGarmin.current
    val weight by plan.weight.state.collectAsState()
    // The Garmin mode decides the section (design 1): not known yet = null, the answer decides.
    val functions = env?.functions?.view?.state?.collectAsState()?.value
    val row by food.row.state.collectAsState()
    val profile = (coach.profile.state.collectAsState().value as? LoadState.Data)?.value
    val notice by coach.notice.collectAsState()
    // The band's "Gewicht invoeren" link focuses the form's weight field (GcTextField `focusKey`).
    var focusKey by remember { androidx.compose.runtime.mutableStateOf(0) }
    // D98 section 4: the section's week, open days, last answer, failed flag and the return observer live here, above `Page`: the error page below
    // replaces the whole column, and the section must come back as it was. Leaving this page drops them (a new visit).
    val noGarmin = Burned.noGarmin(NoGarminText.knownMode(if (env == null) null else functions))
    // ADR 0022 F40.3: the doors of the section to Eten only while Eten is on.
    val foodOn = (functions as? LoadState.Data)?.value?.food?.on != false
    val burned = rememberBurned(food, noGarmin, foodOn)
    // E30: Gewicht's own result line lives until the person leaves the page.
    DisposableEffect(env) { onDispose { env?.manual?.clearWeightResult() } }
    LaunchedEffect(plan, food, coach) {
        // A notice from another page is not this page's (ADR 0024 §4.1: the page clears it on appear and on its next edit).
        coach.clearNotice()
        plan.weight.reload()
        // keepOnError: a failed read keeps what was shown (design 4); the section only fails while nothing was ever known. Only this read may set
        // the week again when it lands (R3).
        burned.openingRead(this, food)
        food.reloadRow()
        coach.profile.reload()
    }
    // E42: the chart below hides Garmin's burned calories for mode ≠ CONNECTED, so the page reads the Garmin mode itself (opened from Eten too).
    LaunchedEffect(env) { env?.functions?.view?.reloadIfStale() }
    // Design pass S5: the form opens scrolled to the direction control ("Afvallen of aankomen").
    val openPace = { coach.clearNotice(); coach.beginEdit(); onOpen("settings:$PACE_FORM_PATH") }
    // ADR 0022 F25 (D80 section 1): the weigh days door, the same form scrolled to Weegdagen.
    val openWeigh = { coach.clearNotice(); coach.beginEdit(); onOpen("settings:$WEIGH_FORM_PATH") }
    val refreshing = (weight as? LoadState.Data)?.refreshing == true
    CairnPullBox(refreshing = refreshing, onRefresh = { plan.weight.reload(); food.history.reload(keepOnError = true); food.reloadRow(); coach.profile.reload() }, fetchingLabel = lang.v4.fetching) {
        Page(maxWidth = 680.dp) {
            val failure = (weight as? LoadState.Error)?.error
            if (failure != null) {
                // The page's own data could not be read: the cause and Probeer opnieuw (offline: the unreachable sentence).
                ErrorState(lang.dict.v2.errorTitle, failure.message(lang), lang.dict.v2.retry, onRetry = { plan.weight.reload() }, null, null)
                return@Page
            }
            // ADR 0033 D92: with `canEnter` the person types their own weigh-ins here (the form under the readout, or under "nog geen weegmomenten").
            val data = (weight as? LoadState.Data)?.value
            val canEnter = data?.canEnter == true && env != null
            val entry = remember(env) { env?.manual?.weightEntry() }
            // V5-2 §15.6: no weigh-in yet = the domain band (what is missing, a text link to the form's field when one can be entered here;
            // the form's Opslaan is the page's ONE Primary) and the chart's card as an empty frame. The title is the native bar's.
            if (data != null && EmptyPages.weightEmpty(data)) {
                DomainBand(
                    TileDomain.WEIGHT, if (EmptyPages.eyebrow(pageHasTitle = LocalNativeNav.current != null)) lang.plan["weight.title"] else null,
                    if (canEnter) lang.noGarmin["nog.weight.none"] else lang.plan["weight.none"],
                ) {
                    if (EmptyPages.weightLink(canEnter && entry != null)) GcButton(lang.noGarmin["nog.weight.add"], { focusKey++ }, Modifier.testTag(WeightTags.ADD_LINK), kind = ActionKind.Plain, chevron = true)
                }
                EmptyFrame(bar = false, caption = lang.plan["weight.noTrend"], modifier = Modifier.padding(top = 12.dp))
            } else WeightRow(plan.weight, card = false, wide = true, noneText = if (canEnter) lang.noGarmin["nog.weight.none"] else null)
            if (canEnter && entry != null) WeightEntryForm(entry, Modifier.padding(top = 16.dp), focusKey = focusKey)
            // B2 (E30): a 409 on the form says "Er is al een Garmin gekoppeld." here; the line stays when the form gives way.
            if (env != null) WeightResultLine(env.manual, connectedSlot = true)
            // UX4 / ADR 0021 R41.3: where the weight comes from and how to add it, with data and without. With `canEnter` the form says it;
            // after connecting a Garmin, one line says where the weight comes from now when own entries exist (not two lines that say the same).
            // o3-fixes-2 C9: while the weight loads, `canEnter` is not known; the line that names Garmin waits for it.
            if (!canEnter && data != null) {
                if (ownPoints(data.points).isNotEmpty()) FromGarminLine() else Foot(lang.plan["weight.source"], Modifier.testTag(WeightTags.SOURCE))
            }
            if (env != null && data != null) OwnWeightList(data.points, env.manual, Modifier.padding(top = 16.dp))
            if (env != null) WeightResultLine(env.manual, connectedSlot = false)
            // ADR 0036 section 7: where the 28-day change sits; nothing without a composition (the page is as it was).
            WeightCompositionBlock(data, profile?.weightDirection)
            if (notice == CoachNotice.SAVED) ResultLine(lang.plan["profile.saved"])
            GcListSection(Modifier.padding(top = 8.dp)) {
                // ADR 0040 R5: the row also shows a Garmin-only goal. R4.1: when Garmin still holds another goal, a footnote sits right under it.
                goalRowValue(profile, data, lang)?.let { goal ->
                    GcListItem(lang.plan["profile.weightGoal"], value = goal, onClick = openPace, modifier = Modifier.testTag(WeightTags.GOAL))
                    garminGoalToName(data)?.let { kg ->
                        GcListNote(PlanText.w(lang, "profile.weightGoalGarminDiffers", "kg" to formatNumber(kg, lang, 1)), testTag = WeightTags.GOAL_NOTE)
                    }
                }
                // ADR 0022 F23 (D77 section 2.4): the one door to "Afvallen of aankomen"; the duplicate "Tempo aanpassen" link is gone.
                GcListItem(lang.food["profile.pace"], value = FoodText.profileDirectionValue(profile, lang), onClick = openPace, modifier = Modifier.testTag(WeightTags.PACE))
                // ADR 0022 F25 (D80 section 1): directly after the "Afvallen of aankomen" door.
                GcListItem(lang.weigh["profile.weighDays"], value = WeighText.value(profile?.weighDays.orEmpty(), lang), onClick = openWeigh, modifier = Modifier.testTag(WeightTags.WEIGH))
            }
            // ADR 0022 F37 (D98): "Gegeten en verbrand" or, when the design says so, the chart as it is; Dagdoel keeps its own HistoryPart.
            Column {
                HistorySection(food, burned, noGarmin, onToFood = if (foodOn) ({ date -> onOpen("food-day:$date") }) else null)
            }
            GcListSection(Modifier.padding(top = 8.dp)) {
                val day = (row as? LoadState.Data)?.value
                GcListItem(
                    lang.food["food.targetRow"], supporting = day?.let { FoodText.targetRowValue(it, lang) },
                    onClick = { onOpen("food-target") }, modifier = Modifier.testTag(WeightTags.TARGET),
                )
            }
            if (row is LoadState.Error && (row as? LoadState.Error)?.error?.kind != ApiException.Kind.NETWORK) ResultLine(lang.food["target.loadError"], rule = false)
        }
    }
}
