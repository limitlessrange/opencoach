package dev.opencoach.mobile.ui.screens.energy

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.traversalIndex
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import dev.opencoach.mobile.ui.components.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import dev.opencoach.mobile.ui.screens.strength.TextAction
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import dev.opencoach.mobile.ui.screens.settings.LocalTimePicker
import dev.opencoach.mobile.ui.screens.settings.TimePicker
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import dev.opencoach.mobile.ui.components.gcIconSize
import dev.opencoach.mobile.api.ApiException
import dev.opencoach.mobile.api.EnergyCategories
import dev.opencoach.mobile.api.EnergyCategory
import dev.opencoach.mobile.api.EnergyIcon
import dev.opencoach.mobile.api.EnergyMoment
import dev.opencoach.mobile.api.EnergyOutlook
import dev.opencoach.mobile.api.MomentEffect
import dev.opencoach.mobile.api.OutlookLevel
import dev.opencoach.mobile.api.OutlookState
import dev.opencoach.mobile.i18n.energy
import dev.opencoach.mobile.state.LogTarget
import dev.opencoach.mobile.text.EnergyChart
import dev.opencoach.mobile.ui.LocalLang
import dev.opencoach.mobile.ui.components.ActionKind
import dev.opencoach.mobile.ui.components.GcButton
import dev.opencoach.mobile.ui.components.verbColor
import dev.opencoach.mobile.ui.components.GcTextField
import dev.opencoach.mobile.ui.components.gcClickable
import dev.opencoach.mobile.ui.components.spokenOnce
import dev.opencoach.mobile.ui.theme.ET
import dev.opencoach.mobile.ui.theme.Gc
import kotlinx.coroutines.launch

internal const val SHEET_SCRIM_TAG = "energy-sheet-scrim"
internal const val MOMENT_TIME_TAG = "energy.moment.time"
internal const val MOMENT_TIME_LABEL_TAG = "energy.moment.time.label"
internal const val MOMENT_PICK_TAG = "energy.moment.pickTime"
internal const val OWN_NAME_LABEL_TAG = "energy.own.name.label"
internal const val SHEET_TITLE_TAG = "energy.sheet.title"
internal const val SHEET_VERB_TAG = "energy.sheet.verb"
internal const val SHEET_FOOTER_TAG = "energy.sheet.footer"
internal const val QUESTION_GRID_TAG = "energy.question.grid"
internal const val QUESTION_PROMISE_TAG = "energy.question.promise"

/**
 * A sheet inside the Energie screen (design section 4): a scrim and a panel from the bottom with a title and one text button ("Sluiten",
 * "Annuleren"). Drawn by Compose over the screen, so the same code serves the app and the JVM snapshots. The panel is one scroll.
 */
@Composable
internal fun EnergySheet(title: String, closeLabel: String, onClose: () -> Unit, tag: String, footer: (@Composable ColumnScope.() -> Unit)? = null, content: @Composable ColumnScope.() -> Unit) {
    val c = Gc.colors
    // VoiceOver: the page behind is hidden while the sheet is up (the caller), and the sheet is its own traversal group that takes the focus
    // with its heading, as a native sheet does.
    val heading = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { heading.requestFocus() } }
    // the sheet covers the tab bar: the shell hides the bar while one is up (design review E11b S5)
    val sheets = dev.opencoach.mobile.ui.LocalSheetCount.current
    androidx.compose.runtime.DisposableEffect(sheets) {
        sheets?.let { it.value += 1 }
        onDispose { sheets?.let { it.value -= 1 } }
    }
    BoxWithConstraints(Modifier.fillMaxSize().testTag(tag), contentAlignment = Alignment.BottomCenter) {
        // The dimmed backdrop closes by touch or mouse; for the keyboard it is no stop (it has no name and its ring would run round the screen):
        // Annuleren / Sluiten closes (#217).
        // Its own source: the scrim is no row and shows nothing while the finger is down.
        Box(Modifier.fillMaxSize().background(c.ink.copy(alpha = 0.45f)).testTag(SHEET_SCRIM_TAG).focusProperties { canFocus = false }.gcClickable(role = Role.Button, interactionSource = androidx.compose.runtime.remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, onClick = onClose).clearAndSetSemantics { })
        val clearance = if (sheets != null) 0.dp else dev.opencoach.mobile.ui.LocalBottomClearance.current
        val head: @Composable ColumnScope.() -> Unit = {
            // At an accessibility size the verb stands on its own line above the title, at the left, and the title has the whole line (C13, S3).
            if (Gc.a11y.accessibilitySize) Column(Modifier.fillMaxWidth()) {
                // In the title's size: a button's label grows on past it and would stand larger than the sheet's name.
                Box(Modifier.testTag(SHEET_VERB_TAG)) { TextAction(closeLabel, onClose, style = ET.head, flush = true, modifier = Modifier.heightIn(min = 56.dp).testTag(DayTags.SHEET_CLOSE)) }
                Text(title, style = ET.head, color = c.ink, modifier = Modifier.fillMaxWidth().testTag(SHEET_TITLE_TAG).focusRequester(heading).focusable().semantics { heading() })
            } else Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(title, style = ET.head, color = c.ink, modifier = Modifier.weight(1f).testTag(SHEET_TITLE_TAG).focusRequester(heading).focusable().semantics { heading() })
                GcButton(closeLabel, onClose, Modifier.heightIn(min = 56.dp).testTag(DayTags.SHEET_CLOSE))
            }
            content()
        }
        val panel = Modifier.widthIn(max = 640.dp).fillMaxWidth().heightIn(max = maxHeight * 0.92f).clip(RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp)).background(c.bg)
            .semantics { isTraversalGroup = true; traversalIndex = -1f; paneTitle = title }
            .imePadding()
        if (footer == null) Column(
            panel.verticalScroll(rememberScrollState())
                .padding(start = Gc.spacing.gutter, end = Gc.spacing.gutter, top = Gc.spacing.s16, bottom = Gc.spacing.s16 + clearance),
            verticalArrangement = Arrangement.spacedBy(Gc.spacing.s12),
        ) { head() }
        // With a footer (a question's sheet): the head and the body scroll, the footer stays at the bottom of the sheet however long the body is.
        // the panel itself takes a touch in the footer's padding or its hairline: else it falls through to the scrim and closes the sheet
        else Column(panel.pointerInput(Unit) { detectTapGestures { } }) {
            Column(
                Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())
                    .padding(start = Gc.spacing.gutter, end = Gc.spacing.gutter, top = Gc.spacing.s16, bottom = Gc.spacing.s12),
                verticalArrangement = Arrangement.spacedBy(Gc.spacing.s12),
            ) { head() }
            Box(Modifier.fillMaxWidth().height(1.dp).background(c.hair))
            Column(
                Modifier.fillMaxWidth().testTag(SHEET_FOOTER_TAG).padding(start = Gc.spacing.gutter, end = Gc.spacing.gutter, top = Gc.spacing.s12, bottom = Gc.spacing.s16 + clearance),
                verticalArrangement = Arrangement.spacedBy(Gc.spacing.s12),
            ) { footer() }
        }
    }
}

/**
 * A plain verb in a sheet's body. At an accessibility size it is drawn in the title's size, as the sheet's close verb: a button's label grows
 * on past it and would stand larger than the sheet's name. [destructive]: ink, not the verb colour (#220).
 */
@Composable
private fun SheetBodyVerb(text: String, onClick: () -> Unit, modifier: Modifier, destructive: Boolean = false) {
    val sized = modifier.heightIn(min = 56.dp)
    if (Gc.a11y.accessibilitySize) TextAction(text, onClick, style = ET.head, flush = true, color = if (destructive) Gc.colors.ink else verbColor(), modifier = sized)
    else GcButton(text, onClick, sized, destructive = destructive)
}

/** "Wat deed je?" (design 4.1): six fixed tiles, the own ones (oldest first), then the add tile; one tap logs. */
@Composable
internal fun LogGridSheet(cats: EnergyCategories?, yesterday: Boolean, onPick: (LogTarget) -> Unit, onAdd: () -> Unit, onClose: () -> Unit, onSettings: () -> Unit = {}) {
    val words = LocalLang.current.energy
    val c = Gc.colors
    val own = cats?.own ?: emptyList()
    val full = cats != null && own.size >= cats.ownMax
    EnergySheet(words[if (yesterday) "energy.log.askYesterday" else "energy.log.ask"], words["energy.close"], onClose, DayTags.GRID) {
        GridTiles(cats, onPick, onAdd)
        if (full) {
            Text(words["energy.log.limit"], style = ET.small, color = c.ink2)
            // #94: the sentence names a page; here is the way to it (Instellingen › Energie, where one can be removed).
            SheetBodyVerb(words["energy.settingsDoor"], onSettings, Modifier.testTag(DayTags.GRID_DOOR))
        }
        Text(words["energy.log.hint"], style = ET.small, color = c.ink2)
    }
}

/**
 * The tiles of "Wat deed je?" and of a question's sheet (design 4.1, 4.4): the six fixed ones, the own ones (oldest first), then the add tile while there
 * is room for one more. Two a row, one a row at an accessibility size.
 */
@Composable
private fun ColumnScope.GridTiles(cats: EnergyCategories?, onPick: (LogTarget) -> Unit, onAdd: () -> Unit) {
    val words = LocalLang.current.energy
    val c = Gc.colors
    val own = cats?.own ?: emptyList()
    val full = cats != null && own.size >= cats.ownMax
    val tiles = buildList<@Composable (Modifier) -> Unit> {
        EnergyCategory.entries.filter { it != EnergyCategory.UNKNOWN }.forEach { cat ->
            add { m -> Tile(words["energy.cat.${cat.name}"], m, { onPick(LogTarget(cat, null)) }) { EnergyCategoryIcon(cat, c.ink, 28.dp) } }
        }
        own.forEach { o -> add { m -> Tile(o.name, m, { onPick(LogTarget(null, o.id, o)) }) { EnergyPictureIcon(o.icon, c.ink, 28.dp) } } }
        if (!full) add { m -> Tile(words["energy.cat.add"], m.testTag(DayTags.ADD_OWN), onAdd) { EnergyPathIcon(EnergyPaths.PLUS, c.ink, 28.dp) } }
    }
    // two tiles a row, one a row at an accessibility size (a label is never broken inside a word: "Boodscha/ppen", design review M4)
    tiles.chunked(if (Gc.a11y.accessibilitySize) 1 else 2).forEach { pair ->
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Gc.spacing.s12)) {
            pair.forEach { t -> t(Modifier.weight(1f)) }
            if (pair.size == 1 && !Gc.a11y.accessibilitySize) Box(Modifier.weight(1f))
        }
    }
}

/**
 * A question's sheet (design 4, brief 339-E point 5): "Wat deed je hier?" with "Sluiten", the time and what stood out, `private` and `after`, the same grid
 * as "Wat deed je?" (with five own activities no add tile and no limit line: neither helps to answer), and "Niets bijzonders, of weet ik niet" in the
 * footer, which stays at the bottom of the sheet however long the grid is. [question] is the sheet's own copy: a read that drops the question leaves it open.
 */
@Composable
internal fun QuestionSheet(
    question: dev.opencoach.mobile.api.EnergyQuestion,
    yesterday: Boolean,
    cats: EnergyCategories?,
    onPick: (LogTarget) -> Unit,
    onAdd: () -> Unit,
    onNothing: () -> Unit,
    onClose: () -> Unit,
) {
    val lang = LocalLang.current
    val words = lang.energy
    val c = Gc.colors
    EnergySheet(
        words["energy.question.ask"], words["energy.close"], onClose, DayTags.Q_SHEET,
        footer = { GcButton(words["energy.question.nothing"], onNothing, Modifier.fillMaxWidth().heightIn(min = 56.dp).testTag(DayTags.Q_NOTHING), kind = ActionKind.Secondary, fill = true) },
    ) {
        Text(dev.opencoach.mobile.text.EnergyQuestions.whenText(lang, question, yesterday), style = ET.text, color = c.ink)
        Text(dev.opencoach.mobile.text.EnergyQuestions.sentence(lang, question), style = ET.textStrong, color = c.ink)
        Column(Modifier.fillMaxWidth().testTag(QUESTION_GRID_TAG), verticalArrangement = Arrangement.spacedBy(Gc.spacing.s12)) { GridTiles(cats, onPick, onAdd) }
        // under the grid, in one paragraph, the last of what scrolls (design 4): the activities come first at large text
        Text(words["energy.question.private"] + " " + words["energy.question.after"], style = ET.small, color = c.ink2, modifier = Modifier.testTag(QUESTION_PROMISE_TAG))
    }
}

@Composable
private fun Tile(label: String, modifier: Modifier, onClick: () -> Unit, icon: @Composable () -> Unit) {
    val c = Gc.colors
    Column(
        modifier.heightIn(min = 76.dp).clip(Gc.shapes.panel).background(c.surface).border(1.dp, c.edge, Gc.shapes.panel).gcClickable(role = Role.Button, shape = Gc.shapes.panel, onClick = onClick).padding(Gc.spacing.s12)
            .semantics(mergeDescendants = true) { contentDescription = label },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(Gc.spacing.s4, Alignment.CenterVertically),
    ) {
        Box(Modifier.clearAndSetSemantics { }) { icon() }
        Text(label, style = ET.textStrong, color = c.ink, textAlign = TextAlign.Center, modifier = Modifier.clearAndSetSemantics { })
    }
}

/**
 * The name field and the twelve pictures of an own activity, with the line of a refusal under each: the sheet "Eigen activiteit" (design 4.3) and the
 * form page in Instellingen (#94) draw the same thing. Emits into the caller's column (its spacing is the gap between the three).
 */
@Composable
internal fun ColumnScope.OwnActivityFields(
    name: String,
    onName: (String) -> Unit,
    icon: EnergyIcon?,
    onIcon: (EnergyIcon) -> Unit,
    nameError: String?,
    iconError: String?,
    enabled: Boolean = true,
    nameModifier: Modifier = Modifier,
) {
    val words = LocalLang.current.energy
    val c = Gc.colors
    GcTextField(words["energy.own.name"], name, { onName(it.take(24)) }, nameModifier, error = nameError, help = ownNameHelp(nameError, words["energy.own.nameHint"]), maxLength = 24, enabled = enabled, focusOnStart = false, labelTag = OWN_NAME_LABEL_TAG,
        // The label role of "Hoe laat?" (#323 D2): Energie's text strong, the value in its text, the label at the field's edge.
        labelStyle = if (Gc.a11y.accessibilitySize) ET.textStrong else null, valueStyle = if (Gc.a11y.accessibilitySize) ET.text else null,
        supportStyle = if (Gc.a11y.accessibilitySize) ET.small else null, labelIndent = if (Gc.a11y.accessibilitySize) 0.dp else null)
    // The label of a field (GcTextField: subhead, ink2, 16 in), not a section head; in the Energie role at an accessibility size (#327: `subhead` grew to 49 over a 37 text).
    Text(words["energy.own.icon"], style = if (Gc.a11y.accessibilitySize) ET.textStrong else Gc.type.subhead, color = c.ink2, modifier = Modifier.padding(start = if (Gc.a11y.accessibilitySize) 0.dp else Gc.spacing.s16).semantics { heading() })
    FlowRow(horizontalArrangement = Arrangement.spacedBy(Gc.spacing.s8), verticalArrangement = Arrangement.spacedBy(Gc.spacing.s8)) {
        ICONS.forEach { k ->
            val on = icon == k
            Box(
                Modifier.size(56.dp).testTag(DayTags.ICON_PREFIX + k.name).answerLook(on, CircleShape)
                    .gcClickable(role = Role.RadioButton, enabled = enabled, shape = CircleShape) { onIcon(k) }.semantics { contentDescription = words["energy.own.icon.${k.name}"]; role = Role.RadioButton; selected = on },
                contentAlignment = Alignment.Center,
            ) { EnergyPictureIcon(k, c.ink, 24.dp) }
        }
    }
    // The line of a field's refusal (GcTextField's supporting text: footnote, ink, 16 in; the Energie small role at an accessibility size, as the field's).
    if (iconError != null) Text(iconError, style = if (Gc.a11y.accessibilitySize) ET.small else Gc.type.footnote, color = c.ink, modifier = Modifier.padding(start = Gc.spacing.s16).testTag(DayTags.ICON_ERROR))
}

/** The name field's hint stays away while its error shows: two lines of help under one field say too much (design review, #94). */
internal fun ownNameHelp(nameError: String?, hint: String): String? = if (nameError == null) hint else null

private val ICONS = listOf(EnergyIcon.WALK, EnergyIcon.HOUSE, EnergyIcon.CAR, EnergyIcon.PEOPLE, EnergyIcon.PHONE, EnergyIcon.BOOK, EnergyIcon.MUSIC, EnergyIcon.PLANT, EnergyIcon.FOOD, EnergyIcon.SPORT, EnergyIcon.CALENDAR, EnergyIcon.STAR)

/**
 * Eigen activiteit (design 4.3): a name (up to 24 characters) and one of twelve pictures. "Opslaan en vastleggen" creates the category and logs
 * it; the words of a refusal sit under the field it is about. A missing name or picture is said, never a disabled button.
 */
@Composable
internal fun OwnCategorySheet(onSave: suspend (String, EnergyIcon) -> Unit, onCancel: () -> Unit, initialName: String = "", initialIcon: EnergyIcon? = null) {
    val words = LocalLang.current.energy
    val c = Gc.colors
    val scope = rememberCoroutineScope()
    var name by remember { mutableStateOf(initialName) }
    var icon by remember { mutableStateOf(initialIcon) }
    var problem by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    val trimmed = name.trim()
    fun save() {
        if (busy) return
        val chosen = icon
        if (trimmed.isEmpty()) { problem = "name"; return }
        if (chosen == null) { problem = "icon"; return }
        problem = null
        busy = true
        scope.launch {
            try {
                onSave(trimmed, chosen)
            } catch (e: ApiException) {
                busy = false
                problem = when {
                    e.code == "CATEGORY_INVALID" && e.field == "name" -> "name"
                    e.code == "CATEGORY_INVALID" && e.field == "icon" -> "icon"
                    e.code == "CATEGORY_EXISTS" -> "exists"
                    e.code == "CATEGORY_LIMIT" -> "limit"
                    else -> "failed"
                }
            }
        }
    }
    EnergySheet(words["energy.own.title"], words["energy.cancel"], onCancel, DayTags.OWN) {
        OwnActivityFields(
            name, { name = it }, icon, { icon = it },
            nameError = when (problem) { "name" -> words["energy.own.error.name"]; "exists" -> words["energy.own.error.exists"]; else -> null },
            iconError = if (problem == "icon") words["energy.own.error.icon"] else null,
        )
        GcButton(words["energy.own.saveLog"], { save() }, Modifier.fillMaxWidth().heightIn(min = 56.dp).testTag(DayTags.OWN_SAVE), kind = ActionKind.Primary, busy = busy, fill = true)
        Text(words.fill("energy.own.after", "name" to trimmed.ifEmpty { "…" }), style = ET.small, color = c.ink2)
        if (problem == "limit") Text(words["energy.log.limit"], style = ET.small, color = c.ink)
        if (problem == "failed") Text(words["energy.saveFailed"], style = ET.smallStrong, color = c.ink)
    }
}

/**
 * One moment (design 4.4): when and how long, "Opslaan", and "Verwijderen" last (undoable for 10 seconds on the day). A new moment of yesterday has
 * no time yet: the field is empty and required. `at` is composed on [date] (the day shown).
 */
@Composable
internal fun MomentSheet(
    title: String,
    moment: EnergyMoment?,
    date: String,
    onSave: suspend (String, Int?) -> Unit,
    onDelete: (() -> Unit)?,
    onCancel: () -> Unit,
) {
    val words = LocalLang.current.energy
    val c = Gc.colors
    val scope = rememberCoroutineScope()
    var time by remember { mutableStateOf(if (moment != null) EnergyChart.hhmm(moment.at) else "") }
    var minutes by remember { mutableStateOf(moment?.minutes) }
    var problem by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    val stored = moment?.minutes
    val options = if (stored != null && stored !in EnergyChart.DURATIONS) EnergyChart.DURATIONS + stored else EnergyChart.DURATIONS
    fun save() {
        if (busy) return
        val at = EnergyChart.parseTime(time)?.let { EnergyChart.composeAt(date, it) }
        if (at == null) { problem = "time"; return }
        problem = null
        busy = true
        scope.launch {
            try {
                onSave(at, minutes)
            } catch (e: ApiException) {
                busy = false
                problem = if (e.code == "MOMENT_INVALID" && e.field == "at") "time" else "failed"
            }
        }
    }
    EnergySheet(title, words["energy.cancel"], onCancel, DayTags.MOMENT) {
        if (moment != null) EffectSection(moment.effect)
        val picker = LocalTimePicker.current
        val timeError = if (problem == "time") words["energy.moment.error.time"] else null
        if (picker != null) {
            MomentTimeRow(picker, time, { time = it; problem = null }, timeError)
        } else GcTextField(words["energy.moment.time"], time, { time = it }, error = timeError, placeholder = "14:45", keyboard = KeyboardType.Number, maxLength = 5,
            labelTag = MOMENT_TIME_LABEL_TAG, modifier = Modifier.testTag(MOMENT_TIME_TAG),
            // At an accessibility size the field speaks in Energie's own roles and its label stands at the field's edge (C12).
            labelStyle = if (Gc.a11y.accessibilitySize) ET.textStrong else null,
            valueStyle = if (Gc.a11y.accessibilitySize) ET.text else null,
            supportStyle = if (Gc.a11y.accessibilitySize) ET.small else null,
            labelIndent = if (Gc.a11y.accessibilitySize) 0.dp else null,
        )
        Text(words["energy.moment.duration"], style = ET.textStrong, color = c.ink, modifier = Modifier.semantics { heading() })
        FlowRow(horizontalArrangement = Arrangement.spacedBy(Gc.spacing.s8), verticalArrangement = Arrangement.spacedBy(Gc.spacing.s8)) {
            options.forEach { m ->
                val label = if (m == null) words["energy.moment.duration.none"] else EnergyChart.durationText(LocalLang.current, m)
                Chip(label, minutes == m) { minutes = m }
            }
        }
        GcButton(words["energy.save"], { save() }, Modifier.fillMaxWidth().heightIn(min = 56.dp).testTag(DayTags.MOMENT_SAVE), kind = ActionKind.Primary, busy = busy, fill = true)
        if (problem == "failed") Text(words["energy.saveFailed"], style = ET.smallStrong, color = c.ink)
        if (onDelete != null) {
            Column(Modifier.padding(top = Gc.spacing.s8), verticalArrangement = Arrangement.spacedBy(Gc.spacing.s4)) {
                SheetBodyVerb(words["energy.delete"], onDelete, Modifier.testTag(DayTags.MOMENT_DELETE), destructive = true)
                Text(words["energy.moment.delete.note"], style = ET.small, color = c.ink2)
            }
        }
    }
}

/** The room of the native time picker: the compact `UIDatePicker` follows Dynamic Type, so the box follows the text ("12:00" whole at AX5). */
@Composable
internal fun momentPickerSize(): DpSize = DpSize(gcIconSize(120.dp), maxOf(56.dp, gcIconSize(44.dp)))

/**
 * The native time picker of a moment (#242, ADR 0034 section 18). Without a time (a new moment of yesterday) one button stands in its
 * place: it sets 12:00 and the picker takes the focus.
 */
@Composable
private fun MomentTimeRow(picker: TimePicker, time: String, onTime: (String) -> Unit, error: String?) {
    val words = LocalLang.current.energy
    val c = Gc.colors
    val label = words["energy.moment.time"]
    val focus = remember { FocusRequester() }
    var picked by remember { mutableStateOf(false) }
    LaunchedEffect(picked) { if (picked) runCatching { focus.requestFocus() } }
    Column(Modifier.testTag(MOMENT_TIME_TAG), verticalArrangement = Arrangement.spacedBy(Gc.spacing.s8)) {
        if (time.isEmpty()) {
            Text(label, style = ET.textStrong, color = c.ink, modifier = Modifier.testTag(MOMENT_TIME_LABEL_TAG).clearAndSetSemantics { })
            val pick = words["energy.moment.pickTime"]
            GcButton(pick, { onTime("12:00"); picked = true }, Modifier.heightIn(min = 56.dp).testTag(MOMENT_PICK_TAG), kind = ActionKind.Secondary, spoken = "$label $pick")
        } else {
            Text(label, style = ET.textStrong, color = c.ink, modifier = Modifier.testTag(MOMENT_TIME_LABEL_TAG).semantics { heading() })
            Box(Modifier.focusRequester(focus).focusable()) { picker(time, onTime, label) }
        }
        if (error != null) Text(error, style = ET.small, color = c.ink, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
    }
}

@Composable
internal fun Chip(label: String, on: Boolean, onClick: () -> Unit) {
    val c = Gc.colors
    Row(
        Modifier.heightIn(min = 56.dp).answerLook(on, CHIP_SHAPE)
            .gcClickable(role = Role.RadioButton, shape = CHIP_SHAPE, onClick = onClick).padding(horizontal = Gc.spacing.s16).semantics { role = Role.RadioButton; selected = on },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Gc.spacing.s4),
    ) {
        if (on) EnergyPathIcon(CHECK_PATH, c.ink, 18.dp)
        Text(label, style = answerText(on, small = true), color = c.ink, modifier = Modifier.padding(vertical = Gc.spacing.s12))
    }
}

/** A moment's effect on the curve (design 9.2): two numbers in a sentence, or the too-few-readings line; "not known" draws nothing. */
@Composable
internal fun EffectSection(effect: MomentEffect) {
    if (effect is MomentEffect.Unknown) return
    val lang = LocalLang.current
    val words = lang.energy
    val c = Gc.colors
    Column(Modifier.fillMaxWidth().testTag(DayTags.EFFECT), verticalArrangement = Arrangement.spacedBy(Gc.spacing.s4)) {
        Text(words["energy.effect.title"], style = ET.textStrong, color = c.ink, modifier = Modifier.semantics { heading() })
        when (effect) {
            is MomentEffect.Known -> {
                val l = EnergyChart.effectLines(lang, effect.effect)
                Text(l.moment, style = ET.text, color = c.ink)
                l.extra?.let { Text(it, style = ET.textStrong, color = c.ink) }
            }
            else -> Text(words["energy.effect.none"], style = ET.text, color = c.ink)
        }
    }
}

/** "Vanochtend: minder dan je gewoon hebt." with the lead word bold (the word's own text, split at its first colon). */
@Composable
internal fun LeadText(text: String, modifier: Modifier = Modifier) {
    val c = Gc.colors
    val i = text.indexOf(':')
    val annotated = androidx.compose.ui.text.buildAnnotatedString {
        if (i < 0) append(text) else {
            pushStyle(androidx.compose.ui.text.SpanStyle(fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold))
            append(text.substring(0, i + 1))
            pop()
            append(text.substring(i + 1))
        }
    }
    Text(annotated, style = ET.text, color = c.ink, modifier = modifier)
}

/** The outlook detail (design 9.1): the level sentence, the four signals in words, the medication note, the days like today, the basis. */
@Composable
internal fun OutlookSheet(outlook: EnergyOutlook, ahead: Boolean = false, onClose: () -> Unit) {
    val words = LocalLang.current.energy
    val c = Gc.colors
    EnergySheet(words["energy.outlook.title"], words["energy.close"], onClose, DayTags.OUTLOOK) {
        if (outlook.state == OutlookState.READY && outlook.level != null && outlook.level != OutlookLevel.UNKNOWN) LeadText(words["energy.outlook.${outlook.level}"])
        Column(Modifier.fillMaxWidth()) {
            outlook.signals.forEach { s ->
                val cmpKey = s.cmp?.let { "energy.outlook.cmp.$it" }?.takeIf { words.has(it) } ?: "energy.outlook.cmp.none"
                val value = words[if (s.excluded) "energy.outlook.cmp.excluded" else cmpKey]
                // an unknown signal key (a newer server) has no word: its row is left out, never a made-up label
                val label = "energy.outlook.sig.${s.key}".takeIf { words.has(it) }?.let { words[it] } ?: return@forEach
                Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).spokenOnce("$label, $value"), verticalAlignment = Alignment.CenterVertically) {
                    Text(label, style = ET.text, color = if (s.excluded) c.ink2 else c.ink, modifier = Modifier.weight(1f))
                    Text(value, style = ET.textStrong, color = if (s.excluded) c.ink2 else c.ink)
                }
            }
        }
        if (outlook.signals.any { it.excluded }) Text(words["energy.outlook.excluded"], style = ET.small, color = c.ink2)
        val like = outlook.likeToday
        // while the look-ahead sentence stood on the page at opening, it says the same thing better: no like-today line (ADR 0034 section 22.5)
        if (!ahead) Text(
            if (like != null) words.fill("energy.outlook.likeToday", "level" to like.lowestMedian.toString(), "time" to like.lowestAtMedian)
            else words["energy.outlook.likeToday.none"],
            style = ET.text, color = c.ink, modifier = Modifier.testTag(DayTags.OUTLOOK_LIKE),
        )
        Text(words["energy.outlook.basis"], style = ET.small, color = c.ink2)
    }
}
