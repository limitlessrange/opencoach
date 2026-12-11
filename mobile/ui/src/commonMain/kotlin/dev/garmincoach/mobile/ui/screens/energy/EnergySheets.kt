package dev.garmincoach.mobile.ui.screens.energy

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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.focusable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.traversalIndex
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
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
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import dev.garmincoach.mobile.api.ApiException
import dev.garmincoach.mobile.api.EnergyCategories
import dev.garmincoach.mobile.api.EnergyCategory
import dev.garmincoach.mobile.api.EnergyIcon
import dev.garmincoach.mobile.api.EnergyMoment
import dev.garmincoach.mobile.api.EnergyOutlook
import dev.garmincoach.mobile.api.MomentEffect
import dev.garmincoach.mobile.api.OutlookLevel
import dev.garmincoach.mobile.api.OutlookState
import dev.garmincoach.mobile.i18n.energy
import dev.garmincoach.mobile.state.LogTarget
import dev.garmincoach.mobile.text.EnergyChart
import dev.garmincoach.mobile.ui.LocalLang
import dev.garmincoach.mobile.ui.components.ActionKind
import dev.garmincoach.mobile.ui.components.GcButton
import dev.garmincoach.mobile.ui.components.GcTextField
import dev.garmincoach.mobile.ui.components.gcClickable
import dev.garmincoach.mobile.ui.theme.ET
import dev.garmincoach.mobile.ui.theme.Gc
import kotlinx.coroutines.launch

/**
 * A sheet inside the Energie screen (design section 4): a scrim and a panel from the bottom with a title and one text button ("Sluiten",
 * "Annuleren"). Drawn by Compose over the screen, so the same code serves the app and the JVM snapshots. The panel is one scroll.
 */
@Composable
internal fun EnergySheet(title: String, closeLabel: String, onClose: () -> Unit, tag: String, content: @Composable ColumnScope.() -> Unit) {
    val c = Gc.colors
    // VoiceOver: the page behind is hidden while the sheet is up (the caller), and the sheet is its own traversal group that takes the focus
    // with its heading, as a native sheet does.
    val heading = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { heading.requestFocus() } }
    // the sheet covers the tab bar: the shell hides the bar while one is up (design review E11b S5)
    val sheets = dev.garmincoach.mobile.ui.LocalSheetCount.current
    androidx.compose.runtime.DisposableEffect(sheets) {
        sheets?.let { it.value += 1 }
        onDispose { sheets?.let { it.value -= 1 } }
    }
    BoxWithConstraints(Modifier.fillMaxSize().testTag(tag), contentAlignment = Alignment.BottomCenter) {
        Box(Modifier.fillMaxSize().background(c.ink.copy(alpha = 0.45f)).gcClickable(role = Role.Button, onClick = onClose).clearAndSetSemantics { })
        Column(
            Modifier.widthIn(max = 640.dp).fillMaxWidth().heightIn(max = maxHeight * 0.92f).clip(RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp)).background(c.bg)
                .semantics { isTraversalGroup = true; traversalIndex = -1f; paneTitle = title }
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(start = Gc.spacing.gutter, end = Gc.spacing.gutter, top = Gc.spacing.s16, bottom = Gc.spacing.s16 + (if (sheets != null) 0.dp else dev.garmincoach.mobile.ui.LocalBottomClearance.current)),
            verticalArrangement = Arrangement.spacedBy(Gc.spacing.s12),
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(title, style = ET.head, color = c.ink, modifier = Modifier.weight(1f).focusRequester(heading).focusable().semantics { heading() })
                GcButton(closeLabel, onClose, Modifier.heightIn(min = 56.dp).testTag(DayTags.SHEET_CLOSE))
            }
            content()
        }
    }
}

/** "Wat deed je?" (design 4.1): six fixed tiles, the own ones (oldest first), then the add tile; one tap logs. */
@Composable
internal fun LogGridSheet(cats: EnergyCategories?, yesterday: Boolean, onPick: (LogTarget) -> Unit, onAdd: () -> Unit, onClose: () -> Unit) {
    val words = LocalLang.current.energy
    val c = Gc.colors
    val own = cats?.own ?: emptyList()
    val full = cats != null && own.size >= cats.ownMax
    EnergySheet(words[if (yesterday) "energy.log.askYesterday" else "energy.log.ask"], words["energy.close"], onClose, DayTags.GRID) {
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
        if (full) Text(words["energy.log.limit"], style = ET.small, color = c.ink2)
        Text(words["energy.log.hint"], style = ET.small, color = c.ink2)
    }
}

@Composable
private fun Tile(label: String, modifier: Modifier, onClick: () -> Unit, icon: @Composable () -> Unit) {
    val c = Gc.colors
    Column(
        modifier.heightIn(min = 76.dp).clip(Gc.shapes.panel).background(c.surface).border(1.dp, c.edge, Gc.shapes.panel).gcClickable(role = Role.Button, onClick = onClick).padding(Gc.spacing.s12)
            .semantics(mergeDescendants = true) { contentDescription = label },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(Gc.spacing.s4, Alignment.CenterVertically),
    ) {
        Box(Modifier.clearAndSetSemantics { }) { icon() }
        Text(label, style = ET.textStrong, color = c.ink, textAlign = TextAlign.Center, modifier = Modifier.clearAndSetSemantics { })
    }
}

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
        val nameWord = when (problem) { "name" -> words["energy.own.error.name"]; "exists" -> words["energy.own.error.exists"]; else -> null }
        GcTextField(words["energy.own.name"], name, { name = it.take(24) }, error = nameWord, help = words["energy.own.nameHint"], maxLength = 24, focusOnStart = false)
        Text(words["energy.own.icon"], style = ET.textStrong, color = c.ink, modifier = Modifier.semantics { heading() })
        FlowRow(horizontalArrangement = Arrangement.spacedBy(Gc.spacing.s8), verticalArrangement = Arrangement.spacedBy(Gc.spacing.s8)) {
            ICONS.forEach { k ->
                val on = icon == k
                Box(
                    Modifier.size(56.dp).answerLook(on, CircleShape)
                        .gcClickable(role = Role.RadioButton) { icon = k }.semantics { contentDescription = words["energy.own.icon.${k.name}"]; role = Role.RadioButton; selected = on },
                    contentAlignment = Alignment.Center,
                ) { EnergyPictureIcon(k, c.ink, 24.dp) }
            }
        }
        if (problem == "icon") Text(words["energy.own.error.icon"], style = ET.small, color = c.ink)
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
        GcTextField(words["energy.moment.time"], time, { time = it }, error = if (problem == "time") words["energy.moment.error.time"] else null, placeholder = "14:45", keyboard = KeyboardType.Number, maxLength = 5)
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
                GcButton(words["energy.delete"], onDelete, Modifier.heightIn(min = 56.dp).testTag(DayTags.MOMENT_DELETE))
                Text(words["energy.moment.delete.note"], style = ET.small, color = c.ink2)
            }
        }
    }
}

@Composable
internal fun Chip(label: String, on: Boolean, onClick: () -> Unit) {
    val c = Gc.colors
    Row(
        Modifier.heightIn(min = 56.dp).answerLook(on, CHIP_SHAPE)
            .gcClickable(role = Role.RadioButton, onClick = onClick).padding(horizontal = Gc.spacing.s16).semantics { role = Role.RadioButton; selected = on },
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
internal fun OutlookSheet(outlook: EnergyOutlook, onClose: () -> Unit) {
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
                Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).semantics(mergeDescendants = true) { contentDescription = "$label, $value" }, verticalAlignment = Alignment.CenterVertically) {
                    Text(label, style = ET.text, color = if (s.excluded) c.ink2 else c.ink, modifier = Modifier.weight(1f))
                    Text(value, style = ET.textStrong, color = if (s.excluded) c.ink2 else c.ink)
                }
            }
        }
        if (outlook.signals.any { it.excluded }) Text(words["energy.outlook.excluded"], style = ET.small, color = c.ink2)
        val like = outlook.likeToday
        Text(
            if (like != null) words.fill("energy.outlook.likeToday", "level" to like.lowestMedian.toString(), "time" to like.lowestAtMedian)
            else words["energy.outlook.likeToday.none"],
            style = ET.text, color = c.ink,
        )
        Text(words["energy.outlook.basis"], style = ET.small, color = c.ink2)
    }
}
