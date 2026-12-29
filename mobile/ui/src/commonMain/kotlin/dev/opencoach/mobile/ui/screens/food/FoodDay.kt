package dev.opencoach.mobile.ui.screens.food

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.collapse
import androidx.compose.ui.semantics.expand
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import dev.opencoach.mobile.ui.components.DisclosureArrowAtFirstLine
import dev.opencoach.mobile.ui.components.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import dev.opencoach.mobile.text.BurnedLog
import dev.opencoach.mobile.ui.screens.today.LogBlock
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import dev.opencoach.mobile.ui.i18n.redesign
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import dev.opencoach.mobile.api.ApiException
import dev.opencoach.mobile.api.FoodDay
import dev.opencoach.mobile.api.FoodEntry
import dev.opencoach.mobile.api.IntakeSource
import dev.opencoach.mobile.i18n.food
import dev.opencoach.mobile.i18n.plan
import dev.opencoach.mobile.i18n.v4
import dev.opencoach.mobile.state.AddedLine
import dev.opencoach.mobile.state.onDay
import dev.opencoach.mobile.state.CoachStore
import dev.opencoach.mobile.state.FoodAddStore
import dev.opencoach.mobile.state.FoodStore
import dev.opencoach.mobile.state.LoadState
import dev.opencoach.mobile.state.PlannedFocusTarget
import androidx.compose.foundation.focusable
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import dev.opencoach.mobile.state.message
import dev.opencoach.mobile.text.EmptyPages
import dev.opencoach.mobile.text.FoodText
import dev.opencoach.mobile.text.SlotGroup
import dev.opencoach.mobile.ui.components.DomainBand
import dev.opencoach.mobile.ui.components.EmptyFrame
import dev.opencoach.mobile.ui.components.TileDomain
import dev.opencoach.mobile.ui.LocalLang
import dev.opencoach.mobile.ui.LocalNativeNav
import dev.opencoach.mobile.ui.Page
import dev.opencoach.mobile.ui.components.ActionKind
import dev.opencoach.mobile.ui.components.CairnPullBox
import dev.opencoach.mobile.ui.components.ErrorState
import dev.opencoach.mobile.ui.components.ClickFocus
import dev.opencoach.mobile.ui.components.clickFocus
import dev.opencoach.mobile.ui.components.GcButton
import dev.opencoach.mobile.ui.components.GcDayPager
import dev.opencoach.mobile.ui.components.GcLede
import dev.opencoach.mobile.ui.components.GcListItem
import dev.opencoach.mobile.ui.components.GcListSection
import dev.opencoach.mobile.ui.components.GcToggleRow
import dev.opencoach.mobile.ui.components.Hairline
import dev.opencoach.mobile.ui.components.ListStyle
import dev.opencoach.mobile.ui.components.ResultLine
import dev.opencoach.mobile.ui.components.ToggleKind
import dev.opencoach.mobile.ui.components.gcClickable
import dev.opencoach.mobile.ui.icons.GcIcons
import dev.opencoach.mobile.ui.theme.Gc

/** What the day page asks of its host: the screens it opens. Under the SwiftUI shell these push or present; under the Compose chrome they switch state. */
class FoodNav(
    val onBack: () -> Unit,
    val openTarget: () -> Unit,
    /** Phone: the add flow as a sheet (or a page) on [date]. */
    val openAdd: (String) -> Unit,
    /** Phone: the entry editor as a sheet (or a page). */
    val openEdit: (Long) -> Unit,
    val hooks: AddHooks,
)

private val WIDE = 940.dp

/**
 * Eten, the day page (docs/design/v4/food.md section 3): eyebrow and day stepper, the lede, the meter, the macro line, the
 * door to Dagdoel, "Eten toevoegen", the slots with their entries and unlogged planned meals, the Garmin groups, the
 * incomplete toggle and the Open Food Facts attribution. From a content width of 940 pt the add flow is docked on the right.
 */
@Composable
fun FoodDayScreen(food: FoodStore, add: FoodAddStore, nav: FoodNav, startDate: String?, coach: CoachStore? = null, givesBack: Boolean = false) {
    val lang = LocalLang.current
    val state by food.day.state.collectAsState()
    val date by food.date.collectAsState()
    // A day page pushed over another screen (Gewicht's door, a day of Week) uses the tab's store: it gives the tab its day back when it leaves.
    if (givesBack) {
        val before = remember { food.keepVisit() }
        androidx.compose.runtime.DisposableEffect(Unit) { onDispose { food.restore(before) } }
    }
    LaunchedEffect(startDate) { food.open(startDate ?: food.takeRequestedDay()) }
    // F15.7b: the line of "Maak dit je vaste ..." belongs to the visit of one day.
    LaunchedEffect(date) { coach?.clearFixedMade() }
    // F17.4: "Foto" is hidden when the coach is off or no model is linked, so the day needs to know before the sheet opens.
    LaunchedEffect(coach) { coach?.profile?.reloadIfStale(); coach?.connection?.reloadIfStale() }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val wide = maxWidth >= WIDE
        LaunchedEffect(date, wide) { if (wide) add.ensureOpen(date) }
        // D97: from 940 pt the pages and the save form are drawn in place; the SwiftUI shell reads this and opens nothing native then.
        androidx.compose.runtime.DisposableEffect(wide) {
            add.meals.setDocked(wide)
            onDispose { add.meals.setDocked(false) }
        }
        CairnPullBox(refreshing = (state as? LoadState.Data)?.refreshing == true, onRefresh = food::pull, fetchingLabel = lang.v4.fetching) {
            when (val s = state) {
                is LoadState.Loading -> Page(maxWidth = 1240.dp) { Header(food, date); DaySkeleton() }
                is LoadState.Error -> Page(maxWidth = 1240.dp) {
                    Header(food, date)
                    val e = s.error
                    if (e.kind == ApiException.Kind.NETWORK || e.status == 502) ErrorState(lang.dict.v2.errorTitle, e.message(lang), lang.dict.v2.retry, onRetry = food::reloadAll, null, null)
                    else ResultLine(lang.food["food.loadError"], Modifier.padding(top = 4.dp), rule = false)
                }
                is LoadState.Data -> if (wide) WideDay(food, add, nav, s.value, coach) else Page(maxWidth = 1240.dp) {
                    Header(food, date, bare = EmptyPages.foodEmpty(s.value))
                    DayContent(food, nav, s.value, wide = false, editing = null, onEdit = { nav.openEdit(it) }, onQuick = { m -> add.openWithQuick(s.value.date, m.recipeName, m.slot); nav.openAdd(s.value.date) }, coach = coach, add = add)
                }
            }
        }
    }
}

@Composable
private fun WideDay(food: FoodStore, add: FoodAddStore, nav: FoodNav, day: FoodDay, coach: CoachStore?) {
    val date by food.date.collectAsState()
    val editor by food.editor.collectAsState()
    val saveForm by food.meals.saveForm.collectAsState()
    Row(Modifier.fillMaxSize().padding(horizontal = Gc.spacing.gutter), horizontalArrangement = Arrangement.spacedBy(40.dp)) {
        Column(Modifier.weight(7f).verticalScroll(rememberScrollState()).padding(top = Gc.spacing.s12, bottom = Gc.spacing.s24 + dev.opencoach.mobile.ui.LocalBottomClearance.current)) {
            Header(food, date, bare = EmptyPages.foodEmpty(day))
            DayContent(food, nav, day, wide = true, editing = editor, onEdit = { id -> food.openEditor(id) }, onQuick = { m -> add.openWithQuick(day.date, m.recipeName, m.slot) }, coach = coach)
        }
        Column(Modifier.weight(4f).verticalScroll(rememberScrollState()).padding(top = Gc.spacing.s24, bottom = Gc.spacing.s24)) {
            Column(Modifier.fillMaxWidth().clip(Gc.shapes.panel).background(Gc.colors.surface).padding(Gc.spacing.panel)) {
                // While an inline editor is open its Opslaan is the page's one ink button; the panel's commit drops to outline (food.md 6).
                androidx.compose.runtime.CompositionLocalProvider(LocalCommitOutline provides (editor != null || saveForm != null)) {
                    AddPanel(add, food, nav.hooks, AddMode.DOCKED, title = true)
                }
            }
        }
    }
}

// ---- header: eyebrow and the day stepper ----

@Composable
private fun Header(food: FoodStore, date: String, bare: Boolean = false) {
    val lang = LocalLang.current
    val today = food.today()
    // Redesign §8.3: the day pager "‹ vandaag · di 1 dec ›" (› hidden on today, its space kept). Under the native shell the bar says
    // "Eten"; the Compose chrome (no bar) keeps the eyebrow above it. F5 review: another day's eyebrow is "Eten" alone.
    // `bare` (the empty page, like the web): the header band holds the "⬣ Eten" eyebrow, only the day pager stays here.
    if (LocalNativeNav.current == null && !bare) {
        val eyebrow = if (date == today) lang.food["food.eyebrow.today"] else lang.food["food.title"]
        Text(eyebrow, style = Gc.type.subhead, color = Gc.colors.ink2)
    }
    GcDayPager(
        FoodText.dateLabel(date, lang), onPrevious = { food.previous() }, onNext = if (food.canGoNext) ({ food.next() }) else null,
        previousLabel = lang.food["food.prevDay"], nextLabel = lang.food["food.nextDay"],
    )
}

/** Test tag of the day page's loading skeleton (the JVM snapshots wait until it is gone, design pass S10). */
const val FOOD_DAY_SKELETON = "food.day.skeleton"
const val FOOD_ADD_PHOTO = "food.addPhoto"
/** The day page's "Eten toevoegen" Primary (V5-2: in the header band on the empty page, under the list row otherwise). */
const val FOOD_ADD = "food.add"

@Composable
private fun DaySkeleton() {
    Column(Modifier.padding(top = 16.dp).testTag(FOOD_DAY_SKELETON), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Band(null, 32.dp)
        Band(null, 8.dp)
        Band(160.dp, 14.dp)
        Band(null, 18.dp)
        Band(null, 44.dp)
        Band(null, 44.dp)
        repeat(6) { Band(null, 44.dp) }
    }
}

// ---- the day ----

@Composable
private fun DayContent(
    food: FoodStore, nav: FoodNav, day: FoodDay, wide: Boolean, editing: dev.opencoach.mobile.state.EditForm?, onEdit: (Long) -> Unit,
    onQuick: (dev.opencoach.mobile.api.PlannedMealItem) -> Unit,
    coach: CoachStore? = null,
    add: FoodAddStore? = null,
) {
    val lang = LocalLang.current
    // F13: "today" is the date the server's undated answer names, never the device clock.
    val today = food.today()
    val isToday = day.date == today
    val lede = remember(day, lang) { FoodText.dayLede(day, isToday, lang) }
    val meter = remember(day) { FoodText.meter(day) }
    val macro = remember(day, lang) { FoodText.macroLine(day, lang) }
    val unknownLine = remember(day, lang) { FoodText.unknownMacrosLine(day, lang) }
    val micros = remember(day, lang) { dev.opencoach.mobile.text.Micros.dayViewOf(day, lang) }
    val nova = remember(day, lang) { dev.opencoach.mobile.text.Nova.dayViewOf(day, lang) }
    // D75: an empty slot with a copy row (or the COPY_STALE line) gets its head; the row reads yesterday once per visit.
    val yesterday by food.yesterday.collectAsState()
    val stale by food.copyStale.collectAsState()
    val copyRows = remember(day, yesterday) { food.copyRows(day) }
    val groups = remember(day, copyRows, stale) {
        val base = FoodText.slotGroups(day).associateBy { it.slot }
        FoodText.SLOTS.mapNotNull { slot ->
            base[slot] ?: if (copyRows.any { it.slot == slot } || stale == slot) SlotGroup(slot, emptyList(), emptyList(), null) else null
        }
    }
    val (notCounted, hidden) = remember(day) { FoodText.garminGroups(day) }
    val added by food.added.collectAsState()
    val deleted by food.deleted.collectAsState()
    val override by food.incompleteOverride.collectAsState()
    val incompleteFailed by food.incompleteFailed.collectAsState()
    // V5-2 §15.6: nothing logged and no day target = no data yet. The add Primary (it hugs its label) and the outline "Foto" sit in the band
    // under the lede, on a docked (wide) page the add panel does; the meter's place is an empty frame with one caption.
    val empty = EmptyPages.foodEmpty(day)
    // F17.4: the secondary "Foto" capsule beside the primary one; hidden when Beschrijven is off (no coach, no model). At an
    // accessibility size the two stack, the primary first, so no label breaks inside its words.
    val addRow: @Composable (Boolean) -> Unit = { hug ->
        if (add != null) add.watch.forEach { it.collectAsState().value }
        val photo = add != null && add.describeAvailable()
        val primary: @Composable (Modifier) -> Unit = { m -> GcButton(lang.food["food.add"], { nav.openAdd(day.date) }, m.testTag(FOOD_ADD), kind = ActionKind.Primary, fill = !hug) }
        val secondary: @Composable (Modifier) -> Unit = { m ->
            GcButton(
                lang.food["food.addPhoto"], { add?.openWithPhoto(day.date); nav.openAdd(day.date) }, m.testTag(FOOD_ADD_PHOTO),
                kind = ActionKind.Secondary, spoken = lang.food["food.addPhoto.spoken"], icon = GcIcons.Camera,
            )
        }
        if (!photo) Box(Modifier.padding(top = 4.dp)) { primary(Modifier) }
        else if (Gc.a11y.accessibilitySize) Column(Modifier.fillMaxWidth().padding(top = 4.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            primary(Modifier.fillMaxWidth()); secondary(Modifier.fillMaxWidth())
        } else Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            if (hug) { primary(Modifier); secondary(Modifier.heightIn(min = 52.dp)) } else { primary(Modifier.weight(1f)); secondary(Modifier.heightIn(min = 52.dp)) }
        }
    }
    Column(Modifier.fillMaxWidth()) {
        if (empty) {
            // The web's empty Eten band always carries the "⬣ Eten" eyebrow (`DomainBand` without `bare`): the page's own header holds only the stepper.
            DomainBand(TileDomain.FOOD, lang.food["food.title"], lede.head + lede.tail?.let { " $it" }.orEmpty(), Modifier.padding(top = 8.dp)) {
                if (EmptyPages.foodPrimaryInBand(wide)) addRow(true)
            }
            EmptyFrame(bar = true, caption = lang.food["target.ledeNone"], modifier = Modifier.padding(top = 12.dp))
        } else GcLede(lede.head, lede.tail?.let { " $it" }.orEmpty(), Modifier.padding(top = 8.dp))
        val target = day.target
        if (meter != null && target != null) MeterBar(
            meter, FoodText.w(lang, "food.meter.eaten", "kcal" to FoodText.n(day.totals.kcal, lang)),
            FoodText.w(lang, "food.meter.target", "kcal" to FoodText.n(target.kcal, lang)), FoodText.meterSpoken(day, lang).orEmpty(), Modifier.padding(top = 14.dp),
        )
        // ADR 0022 F23 (D77 section 4): the week in one sentence, only when the server sent it; no colour, no icon, no live region.
        FoodText.weekLine(day.weekBalance, lang)?.let { WeekLine(it, Modifier.padding(top = 10.dp)) }
        if (macro != null) DayMacros(FoodText.dayMacroParts(day, lang), macro, Modifier.padding(top = if (day.weekBalance != null) 6.dp else 10.dp))
        if (macro != null) unknownLine?.let { Foot(it, Modifier.padding(top = 4.dp)) }
        if (day.intakeSource == IntakeSource.GARMIN) Text(lang.food["food.garmin.source"], style = Gc.type.subheadRegular, color = Gc.colors.ink2, modifier = Modifier.padding(top = 6.dp))
        // §8.3: "Je dagdoel ›" as a list row, then the root's own ink "Eten toevoegen" (R2: thumb reach; the toolbar `+` is plain glass).
        GcListSection(Modifier.padding(top = 14.dp, bottom = 6.dp), style = ListStyle.Plain) {
            val value = FoodText.targetRowValue(day, lang)
            GcListItem(lang.food["food.targetRow"], value = value, onClick = nav.openTarget, spoken = "${lang.food["food.targetRow"]}: $value")
        }
        if (!wide && !empty) addRow(false)
        Column(Modifier.padding(top = 20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            val inPlace = saveFormInPlace(wide)
            // The lines of an add or delete belong to the day their entries are on: Eten on another day draws neither (review M1; nothing is cleared).
            val addedHere = added.onDay(day.date)
            val deletedHere = deleted.onDay(day.date)
            groups.forEach { g -> SlotSection(food, g, addedHere, deletedHere, editing, onEdit, onQuick, coach, copyRows.firstOrNull { it.slot == g.slot }, inPlace) }
        }
        if (notCounted.isNotEmpty() || hidden.isNotEmpty()) Column(Modifier.padding(top = 20.dp)) {
            if (notCounted.isNotEmpty()) GarminGroup(food, notCounted, counted = true)
            if (hidden.isNotEmpty()) GarminGroup(food, hidden, counted = false)
        }
        // ADR 0022 F40: a day before today says why it counts or not, right above the tick, with the block of "Gegeten en verbrand".
        val logSaving by food.dayLogSaving.collectAsState()
        val log = BurnedLog.pageView(lang, day, food.today(), logSaving)
        var logFocused by remember(day.date) { mutableStateOf(false) }
        val logShown by rememberUpdatedState(log != null)
        val tickFocus = remember { ClickFocus() }
        // The block goes when the answer says the tick's own thing (MARKED): focus that was on its button moves to the tick.
        LaunchedEffect(log != null) { if (log == null && logFocused) { logFocused = false; runCatching { tickFocus.request() } } }
        log?.let {
            LogBlock(day.date, it, food::tapDayLog, { _, on -> if (on) logFocused = true else if (logShown) logFocused = false }, Modifier.padding(top = 20.dp))
        }
        if (day.intakeSource != IntakeSource.NONE) {
            Column(Modifier.padding(top = 16.dp)) {
                val incomplete = override ?: day.incomplete
                GcToggleRow(lang.food["food.incomplete"], incomplete, { food.setIncomplete(!incomplete) }, Modifier.clickFocus(tickFocus), supporting = lang.food["food.incompleteNote"], kind = ToggleKind.Checkbox)
                if (incompleteFailed) ResultLine(lang.food["food.saveFailed"], action = lang.food["food.saveRetry"], onAction = { food.setIncomplete(!incomplete) })
            }
        }
        // ADR 0041 section 8 (design review A1 M1): vitamins and minerals are reference reading AFTER the meals, the Garmin groups and "Niet alles
        // ingevuld", before the Open Food Facts credit (which stays the last line); as the server counted them (never summed here, V12); open, no
        // disclosure; none on Garmin or empty days.
        // ADR 0042 section 8: the ultra-processed share comes after the meals and directly BEFORE the vitamins and minerals; none when the server sent no block.
        nova?.let { NovaDaySection(it, Modifier.padding(top = 28.dp)) }
        micros?.let { MicrosDaySection(it, Modifier.padding(top = 28.dp)) }
        if (day.offAttribution) Attribution(null, Modifier.padding(top = 20.dp))
    }
}

// ---- macro lines (F19, food-macros.md) ----

/** Test tags of the macro lines: the slot's (`food.slotMacros.<SLOT>`) and the day's. */
fun slotMacrosTag(slot: dev.opencoach.mobile.api.MealSlot) = "food.slotMacros.$slot"
const val FOOD_DAY_MACROS = "food.dayMacros"

/** ADR 0022 F23: the 7-day line under the meter. */
const val FOOD_WEEK_LINE = "food.weekLine"

/** D77 section 4: "De laatste 7 dagen at je 1.060 kcal minder dan je dagdoelen samen (6 van de 7 dagen volledig ingevuld)." (subheadline ink2, numbers 640 ink, wraps). */
@Composable
private fun WeekLine(line: String, modifier: Modifier) {
    val strong = androidx.compose.ui.text.SpanStyle(fontWeight = FontWeight(640), color = Gc.colors.ink)
    val style = Gc.type.subheadRegular.copy(fontFeatureSettings = "tnum, lnum")
    Text(numbersStrong(line, strong), style = style, color = Gc.colors.ink2, modifier = modifier.testTag(FOOD_WEEK_LINE).semantics { contentDescription = FoodText.plain(line) })
}

/** The digits of a macro line: 640 ink, the words stay ink2 (food.md 3.1). */
private fun numbersStrong(text: String, strong: androidx.compose.ui.text.SpanStyle): androidx.compose.ui.text.AnnotatedString =
    androidx.compose.ui.text.buildAnnotatedString {
        var at = 0
        Regex("""\d+(?:[.,]\d+)*""").findAll(text).forEach { m ->
            append(text.substring(at, m.range.first))
            pushStyle(strong); append(m.value); pop()
            at = m.range.last + 1
        }
        append(text.substring(at))
    }

/**
 * The day's macro line: "Eiwit 96 van 144 g · koolhydraten 150 g · vet 48 g", numbers at 640 in ink. At an accessibility size one part
 * per line with no " · " (a part starts a line, so it starts with a capital); the numbers keep their unit (NBSP).
 */
@Composable
private fun DayMacros(parts: List<String>, line: String, modifier: Modifier) {
    val c = Gc.colors
    val strong = androidx.compose.ui.text.SpanStyle(fontWeight = FontWeight(640), color = c.ink)
    val spoken = FoodText.plain(FoodText.upperFirst(parts.joinToString(", ")))
    if (Gc.a11y.accessibilitySize && parts.size > 1) Column(modifier.testTag(FOOD_DAY_MACROS).clearAndSetSemantics { contentDescription = spoken }, verticalArrangement = PartGap) {
        parts.forEach { Text(numbersStrong(FoodText.upperFirst(it), strong), style = partStyle(Gc.type.subheadRegular), color = c.ink2) }
    } else Text(numbersStrong(line, strong), style = Gc.type.subheadRegular, color = c.ink2, modifier = modifier.testTag(FOOD_DAY_MACROS))
}

/** F19.1: the slot's protein, carbs and fat under its head (footnote, ink2, tabular, not bold); one part per line at accessibility sizes. */
@Composable
private fun SlotMacros(g: SlotGroup) {
    val lang = LocalLang.current
    val line = remember(g, lang) { FoodText.slotMacroLine(g, lang) } ?: return
    val spoken = remember(g, lang) { FoodText.slotMacroSpoken(g, lang).orEmpty() }
    val style = Gc.type.footnote.copy(fontFeatureSettings = "tnum, lnum")
    val m = Modifier.padding(bottom = 4.dp).testTag(slotMacrosTag(g.slot))
    if (Gc.a11y.accessibilitySize) Column(m.clearAndSetSemantics { contentDescription = spoken }, verticalArrangement = PartGap) {
        FoodText.slotMacroLines(g, lang).forEach { Text(it, style = partStyle(style), color = Gc.colors.ink2) }
    } else Text(line, style = style, color = Gc.colors.ink2, modifier = m.semantics { contentDescription = spoken })
}

// ---- slots and entries ----

@Composable
private fun SlotSection(
    food: FoodStore, g: SlotGroup, added: AddedLine?, deleted: AddedLine?, editing: dev.opencoach.mobile.state.EditForm?, onEdit: (Long) -> Unit,
    onQuick: (dev.opencoach.mobile.api.PlannedMealItem) -> Unit,
    coach: CoachStore? = null,
    copy: dev.opencoach.mobile.text.CopyRow? = null,
    saveInPlace: Boolean = true,
) {
    val lang = LocalLang.current
    val copying by food.copying.collectAsState()
    val copyFailed by food.copyFailed.collectAsState()
    val copyFocus by food.copyFocus.collectAsState()
    val stale by food.copyStale.collectAsState()
    val undo by food.undo.collectAsState()
    val busy by food.busyPlanned.collectAsState()
    val failed by food.failedPlanned.collectAsState()
    val name = FoodText.slotName(g.slot, lang)
    val total = g.totalKcal?.let { FoodText.kcalText(it, lang) }
    val requested by food.editorRequested.collectAsState()
    val editorError by food.editorError.collectAsState()
    val openEditor by food.editor.collectAsState()
    val words by food.env.portions.list.collectAsState()
    val failedSkip by food.failedSkip.collectAsState()
    val plannedFocus by food.plannedFocus.collectAsState()
    // F35.5c: after a 404 on a skip the meal may be gone: focus goes to this slot's heading.
    val headFocus = remember { androidx.compose.ui.focus.FocusRequester() }
    // #129: a heading is no Tab stop. It can take focus only while a planned focus asks for it, and keeps that until focus moves on.
    var headAsked by remember { mutableStateOf(false) }
    var headFocused by remember { mutableStateOf(false) }
    LaunchedEffect(plannedFocus) {
        val p = plannedFocus
        if (p != null && p.target == PlannedFocusTarget.HEADING && p.slot == g.slot) { headAsked = true; food.plannedFocusTaken() }
    }
    LaunchedEffect(headAsked) { if (headAsked) runCatching { headFocus.requestFocus() } }
    val headTarget = Modifier.focusRequester(headFocus)
        .onFocusChanged { if (it.isFocused) headFocused = true else if (headFocused) { headFocused = false; headAsked = false } }
        .then(if (headAsked) Modifier.focusable() else Modifier)
    Column(Modifier.fillMaxWidth()) {
        val headSemantics: androidx.compose.ui.semantics.SemanticsPropertyReceiver.() -> Unit = { heading(); contentDescription = FoodText.plain(listOfNotNull(name, total).joinToString(", ")) }
        // Slot totals are `num` (640, tabular) in ink2 (food.md 3.1); at accessibility sizes the total goes under the title.
        if (Gc.a11y.accessibilitySize) Column(Modifier.fillMaxWidth().padding(bottom = 2.dp).then(headTarget).clearAndSetSemantics(headSemantics)) {
            Text(name, style = Gc.type.takeaway, color = Gc.colors.ink)
            if (total != null) Text(total, style = Gc.type.num, color = Gc.colors.ink2, softWrap = false)
        } else Row(Modifier.fillMaxWidth().padding(bottom = 2.dp).then(headTarget).clearAndSetSemantics(headSemantics)) {
            Text(name, style = Gc.type.takeaway, color = Gc.colors.ink, modifier = Modifier.weight(1f))
            if (total != null) Text(total, style = Gc.type.num, color = Gc.colors.ink2, softWrap = false)
        }
        SlotMacros(g)
        if (stale == g.slot) ResultLine(lang.food["error.COPY_STALE"], Modifier.padding(bottom = 4.dp))
        if (added != null && added.slot == g.slot) {
            // D75: the undo belongs to its result line and goes when the line goes (compared by identity).
            val u = undo?.takeIf { it.line === added }
            ResultLine(
                FoodText.resultLine(added.name, added.count, added.estimate, added.slot, lang), Modifier.padding(bottom = 4.dp),
                extra = if (u != null) ({ UndoVerb(u) { food.undo() } }) else null,
            )
        }
        if (deleted != null && deleted.slot == g.slot) ResultLine(FoodText.w(lang, "food.deleted", "name" to (deleted.name ?: "")), Modifier.padding(bottom = 4.dp))
        // D97 2: after the save form closed, `food.meals.saved` stands where `food.added` stands (and takes focus).
        SlotSaveNotice(food, g.slot)
        // F31.3: an unlogged planned or fixed-meal row is the FIRST row of its slot, above the logged entries.
        g.planned.forEach { m ->
            val skip = PlannedSkipActions(
                onSkip = { viaSwipe -> food.skipPlanned(m, focus = !viaSwipe) }, onUnskip = { food.unskipPlanned(m) },
                retryIsSkip = m.key in failedSkip,
                focus = plannedFocus?.takeIf { it.key == m.key && it.target != PlannedFocusTarget.HEADING }?.target,
                onFocusTaken = { food.plannedFocusTaken() },
            )
            PlannedMealRow(m, pane = false, busy = m.key in busy, failed = m.key in failed, skip = skip) {
                if (food.needsQuick(m)) onQuick(m) else food.eatPlanned(m)
            }
            Hairline()
        }
        // F35.5b: in a slot that holds only skipped meals the copy row comes under the skipped line(s).
        if (copy != null && g.entries.isEmpty()) CopyRowView(copy, busy = g.slot in copying, failed = g.slot in copyFailed, focusNow = copyFocus == g.slot, onFocused = { food.copyFocusTaken() }) { food.copyYesterday(copy) }
        g.entries.forEach { e ->
            if (editing != null && editing.entry.id == e.id) Column(Modifier.padding(vertical = 8.dp)) {
                EntryEditorContent(editing, inline = true, onClose = { food.closeEditor() })
                Hairline(Modifier.padding(top = 8.dp))
            } else if (e.source == dev.opencoach.mobile.api.FoodSource.GARMIN) GarminRow(food, e, hide = true, marker = true)
            else {
                EntryLine(FoodText.entryRow(e, lang, words, marker = true)) { onEdit(e.id) }
                // F12.2 (M5): the product of an OFF entry in servings is loading, or could not be loaded: said under the tapped row.
                if (requested == e.id && openEditor == null) {
                    editorError?.let { ResultLine(FoodText.searchProblem(it, lang), Modifier.padding(bottom = 6.dp), rule = false) }
                        ?: Box(Modifier.padding(bottom = 6.dp)) { dev.opencoach.mobile.ui.components.Spinner() }
                }
            }
        }
        // F15.7b + D97 2: under a slot with entries, "Maak dit je vaste <slot>" (only when the entries can be one valid meal) and "Bewaar maaltijd" on one
        // row that wraps; the fixed meal's result line under it. With the save form open the form takes the row's place (wide and the Compose chrome).
        SlotVerbs(food, coach, g, saveInPlace)
    }
}

internal const val ENTRY_AMOUNT = "food-entry-amount"
internal const val ENTRY_KCAL = "food-entry-kcal"

/** One entry on the shared column set: name (wraps) | amount | kcal (never wrap); at AX sizes the amount stacks under the name. */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun EntryLine(row: dev.opencoach.mobile.text.EntryRow, onClick: () -> Unit) {
    val c = Gc.colors
    val stacked = Gc.a11y.accessibilitySize
    Column(Modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 48.dp).gcClickable(role = Role.Button, onClick = onClick)
                .clearAndSetSemantics { testTag = entryRowTag(row.entry.id); contentDescription = row.spoken; role = Role.Button }.padding(vertical = 6.dp),
            verticalAlignment = Alignment.Top,
        ) {
            Column(Modifier.weight(1f).padding(end = 8.dp)) {
                dev.opencoach.mobile.ui.components.BreakText(row.name, style = Gc.type.subheadRegular.hyphenated(), color = c.ink)
                // ADR 0042 section 8: the NOVA chip ends the note line (none on a GARMIN row, which has its own row).
                EntryNoteLine(row.note, row.chip, row.entry.id)
                // At accessibility sizes the amount and the kcal sit together under the name; the fixed columns would clip "225 kc" (M3).
                // FlowRow: the kcal drops under the amount when both do not fit; each text may wrap only at a plain space (the number
                // keeps its unit through a no-break space), so nothing is cut at the edge of the column.
                if (stacked) FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    row.amount?.let { Text(it, style = Gc.type.subheadRegular, color = c.ink2, modifier = Modifier.testTag(ENTRY_AMOUNT)) }
                    Text(row.kcal, style = entryNum(), color = c.ink, modifier = Modifier.testTag(ENTRY_KCAL))
                }
            }
            if (!stacked) {
                // widthIn: "2 boterhammen" (ADR 0030) is wider than the 84 pt column and must not clip; "40 g" keeps the column.
                Text(row.amount.orEmpty(), style = Gc.type.subheadRegular, color = c.ink2, softWrap = false, textAlign = TextAlign.End, modifier = Modifier.widthIn(min = AMOUNT_COLUMN))
                Text(row.kcal, style = entryNum(), color = c.ink, softWrap = false, textAlign = TextAlign.End, modifier = Modifier.widthIn(min = KCAL_COLUMN))
            }
        }
        Hairline()
    }
}

private val AMOUNT_COLUMN = 84.dp
private val KCAL_COLUMN = 80.dp

// ---- Garmin items (food.md 7) ----

/** A Garmin item: not a button to the editor but a disclosure that shows its macros and "Verbergen" / "Tonen". */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun GarminRow(food: FoodStore, e: FoodEntry, hide: Boolean, marker: Boolean = false) {
    val lang = LocalLang.current
    val c = Gc.colors
    var open by remember { mutableStateOf(false) }
    val failed by food.hideFailed.collectAsState()
    val row = FoodText.entryRow(e, lang, marker = marker)
    val macros = FoodText.entryMacros(e, lang)
    val stacked = Gc.a11y.accessibilitySize
    Column(Modifier.fillMaxWidth()) {
        // S4 (food.md 7): an invalid item is not a disclosure and has no verb; it reads "name, amount, note" (no dash for its missing kcal).
        val spoken = FoodText.plain((if (e.invalid) listOfNotNull(row.name, row.amount, row.note) else listOfNotNull(row.name, row.amount, row.kcal, row.note)).joinToString(", "))
        Row(
            Modifier.fillMaxWidth().heightIn(min = 48.dp).then(if (e.invalid) Modifier else Modifier.gcClickable(role = Role.Button) { open = !open })
                .clearAndSetSemantics {
                    contentDescription = spoken
                    if (!e.invalid) { role = Role.Button; stateDescription = lang.redesign[if (open) "disclosure.expanded" else "disclosure.collapsed"]; if (open) collapse { open = false; true } else expand { open = true; true } }
                }.padding(vertical = 6.dp),
            verticalAlignment = Alignment.Top,
        ) {
            Column(Modifier.weight(1f).padding(end = 8.dp)) {
                Text(row.name, style = Gc.type.subheadRegular, color = c.ink)
                row.note?.let { Text(it, style = Gc.type.footnote, color = c.ink3) }
                if (stacked) FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    row.amount?.let { Text(it, style = Gc.type.subheadRegular, color = c.ink2) }
                    if (!e.invalid) Text(row.kcal, style = entryNum(), color = c.ink)
                }
            }
            if (!stacked) {
                Text(row.amount.orEmpty(), style = Gc.type.subheadRegular, color = c.ink2, softWrap = false, textAlign = TextAlign.End, modifier = Modifier.width(AMOUNT_COLUMN))
                Text(if (e.invalid) "" else row.kcal, style = entryNum(), color = c.ink, softWrap = false, textAlign = TextAlign.End, modifier = Modifier.widthIn(min = KCAL_COLUMN))
            }
        }
        if (open && !e.invalid) Column(Modifier.padding(bottom = 6.dp)) {
            macros?.let { Text(it, style = Gc.type.footnote, color = c.ink2) }
            GcButton(lang.food[if (hide) "food.garmin.hide" else "food.garmin.show"], { food.hideGarmin(e, hide) })
            if (e.id in failed) ResultLine(lang.food["food.saveFailed"], action = lang.food["food.saveRetry"], onAction = { food.hideGarmin(e, hide) })
        }
        Hairline()
    }
}

/** The collapsed group at the end: "Ook in Garmin Connect · 2, telt niet mee" or "1 verborgen onderdeel", with ⌄ and its note inside. */
@Composable
private fun GarminGroup(food: FoodStore, items: List<FoodEntry>, counted: Boolean) {
    val lang = LocalLang.current
    // Snapshots (`food!open`): the group is already open (the harness has no touch).
    val startOpen = dev.opencoach.mobile.ui.LocalInitialDetail.current?.contains("!open") == true
    var open by remember { mutableStateOf(startOpen) }
    val head = if (counted) lang.food["food.garmin.notCounted"] + " · " + FoodText.w(lang, "food.garmin.notCountedCount", "n" to items.size.toString())
    else if (items.size == 1) lang.food["food.garmin.hidden.one"] else FoodText.w(lang, "food.garmin.hidden.other", "n" to items.size.toString())
    Column(Modifier.fillMaxWidth()) {
        dev.opencoach.mobile.ui.components.DisclosureRow(
            Modifier.fillMaxWidth().heightIn(min = 48.dp).gcClickable(role = Role.Button) { open = !open }
                .clearAndSetSemantics {
                    contentDescription = FoodText.plain(head)
                    role = Role.Button
                    stateDescription = lang.redesign[if (open) "disclosure.expanded" else "disclosure.collapsed"]
                    // Expanded or collapsed is also said by the action the group offers.
                    if (open) collapse { open = false; true } else expand { open = true; true }
                },
        ) {
            Text(head, style = Gc.type.subhead, color = Gc.colors.ink, modifier = Modifier.weight(1f))
            DisclosureArrowAtFirstLine(open, Gc.type.subhead)
        }
        if (open) {
            Foot(lang.food[if (counted) "food.garmin.notCountedNote" else "food.garmin.hideNote"], Modifier.padding(bottom = 6.dp))
            items.forEach { GarminRow(food, it, hide = counted) }
        }
        Hairline()
    }
}

/** Test tag of the "Maak dit je vaste ..." action of a slot (`fixedMeal.make.<SLOT>`). */
fun fixedMealMakeTag(slot: dev.opencoach.mobile.api.MealSlot) = "fixedMeal.make.$slot"

/**
 * F15.7b: the verb under a slot with entries (it sits first on the verb row, D97 2; [SlotVerbs]); the profile PUT keeps everything else; the day is read
 * again after it (the fixed meal is planned from then on).
 */
@Composable
internal fun FixedMealVerb(coach: CoachStore, g: SlotGroup, food: FoodStore) {
    val lang = LocalLang.current
    val busy by coach.fixedBusy.collectAsState()
    val makeable = dev.opencoach.mobile.text.FixedMealText.makeable(g.entries, g.planned) ?: return
    GcButton(
        dev.opencoach.mobile.text.FixedMealText.makeLabel(g.slot, lang), { coach.makeFixedMeal(g.slot, makeable, lang) { food.reloadAll() } },
        Modifier.testTag(fixedMealMakeTag(g.slot)), kind = ActionKind.Plain, busy = busy,
    )
}

/** The result line of the fixed-meal verb, under the verb row. */
@Composable
internal fun FixedMealMade(coach: CoachStore, g: SlotGroup) {
    val lang = LocalLang.current
    val result by coach.fixedMade.collectAsState()
    val mine = result?.takeIf { it.slot == g.slot } ?: return
    ResultLine(
        if (mine.ok) dev.opencoach.mobile.text.FixedMealText.made(g.slot, lang) else lang.plan["action.notSaved"],
        Modifier.padding(bottom = 4.dp), rule = false,
    )
}
