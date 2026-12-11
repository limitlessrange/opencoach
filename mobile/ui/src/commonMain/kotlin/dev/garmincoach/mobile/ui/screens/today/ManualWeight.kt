package dev.garmincoach.mobile.ui.screens.today

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import dev.garmincoach.mobile.api.WeightPoint
import dev.garmincoach.mobile.api.WeightSource
import dev.garmincoach.mobile.format.formatDayShort
import dev.garmincoach.mobile.format.formatNumber
import dev.garmincoach.mobile.format.formatWeekdayShort
import dev.garmincoach.mobile.i18n.noGarmin
import dev.garmincoach.mobile.i18n.plan
import dev.garmincoach.mobile.state.ManualStore
import dev.garmincoach.mobile.state.ManualWeightEntry
import dev.garmincoach.mobile.text.NoGarminText
import dev.garmincoach.mobile.ui.LocalLang
import dev.garmincoach.mobile.ui.components.ActionKind
import dev.garmincoach.mobile.ui.components.GcButton
import dev.garmincoach.mobile.ui.components.GcSectionHeader
import dev.garmincoach.mobile.ui.components.GcTextField
import dev.garmincoach.mobile.ui.components.Hairline
import dev.garmincoach.mobile.ui.components.ResultLine
import dev.garmincoach.mobile.ui.screens.food.Foot
import dev.garmincoach.mobile.ui.screens.settings.DateBounds
import dev.garmincoach.mobile.ui.screens.settings.LocalDatePicker
import dev.garmincoach.mobile.ui.screens.settings.rememberConfirmer
import dev.garmincoach.mobile.ui.screens.settings.ConfirmCard
import dev.garmincoach.mobile.ui.theme.Gc

/** Test tags of the manual weight parts of Gewicht. */
internal object ManualWeightTags {
    const val FORM = "weight.entry"
    const val KG = "weight.entry.kg"
    const val SAVE = "weight.entry.save"
    const val SAVED = "weight.entry.saved"
    const val LIST = "weight.own"
    const val SHOW_ALL = "weight.own.showAll"
    const val DELETE = "weight.own.delete"
    const val FROM_GARMIN = "weight.fromGarmin"
    const val RESULT = "weight.own.result"
}

/** The newest seven rows of the own entries are shown, then "Toon alle {n}" (E11). */
internal const val OWN_WEIGHT_ROWS = 7

/** Manual points of the window, newest first. */
internal fun ownPoints(points: List<WeightPoint>): List<WeightPoint> = points.filter { it.source == WeightSource.MANUAL }.sortedByDescending { it.date }

/**
 * The inline form at the top of Gewicht (D92 option c, ADR 0033 section 5.3): the title, one row of two fields (Gewicht in kg, Datum),
 * `nog.weight.save` as the page's one Primary, and "Opgeslagen." under it. Errors are words under their field. At an accessibility
 * size the two fields stack.
 */
@Composable
internal fun WeightEntryForm(entry: ManualWeightEntry, modifier: Modifier = Modifier, focusKey: Int = 0) {
    val lang = LocalLang.current
    val t = lang.noGarmin
    val c = Gc.colors
    val kg by entry.kg.collectAsState()
    val date by entry.date.collectAsState()
    val error by entry.error.collectAsState()
    val saved by entry.saved.collectAsState()
    val saving by entry.saving.collectAsState()
    val picker = LocalDatePicker.current
    Column(modifier.fillMaxWidth().testTag(ManualWeightTags.FORM), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        // o3-fixes-2 A10: a card title (v4 `title` 17/23 680), not the page-level title3.
        Text(t["nog.weight.add"], style = Gc.type.takeaway, color = c.ink, modifier = Modifier.semantics { heading() })
        val kgField: @Composable (Modifier) -> Unit = { m ->
            GcTextField(
                t["nog.weight.kg"], kg, entry::setKg, m.testTag(ManualWeightTags.KG),
                error = error?.takeIf { it.field == "kg" }?.key?.let { t[it] },
                keyboard = KeyboardType.Decimal, ime = ImeAction.Done, onDone = entry::save, focusKey = focusKey,
            )
        }
        val dateField: @Composable () -> Unit = {
            Column {
                Text(t["nog.weight.date"], style = Gc.type.subhead, color = c.ink2, modifier = Modifier.padding(start = Gc.spacing.s16, bottom = Gc.spacing.s4).semantics { contentDescription = "" })
                Row(Modifier.heightIn(min = 44.dp).padding(start = Gc.spacing.s16), verticalAlignment = Alignment.CenterVertically) {
                    picker(date, entry::setDate, t["nog.weight.date"], DateBounds.manual(entry.today()))
                }
                error?.takeIf { it.field == "date" }?.key?.let { Text(t[it], style = Gc.type.footnote, color = c.ink, modifier = Modifier.padding(start = Gc.spacing.s16).semantics { liveRegion = LiveRegionMode.Polite }) }
            }
        }
        if (Gc.a11y.accessibilitySize) {
            kgField(Modifier)
            dateField()
        } else {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.Top) {
                kgField(Modifier.weight(1f))
                dateField()
            }
        }
        // A request that failed without a field of its own says so under the form (the words of every other failed save).
        error?.takeIf { it.field.isEmpty() }?.let { Text(lang.plan["action.notSaved"], style = Gc.type.footnote, color = c.ink, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }) }
        Row { GcButton(t["nog.weight.save"], entry::save, Modifier.testTag(ManualWeightTags.SAVE), kind = ActionKind.Primary, busy = saving, fill = Gc.a11y.accessibilitySize) }
        if (saved) ResultLine(t["nog.weight.saved"], Modifier.testTag(ManualWeightTags.SAVED), rule = false)
    }
}

/**
 * The person's own weigh-ins (D92): a ruled list headed "Zelf ingevoerd" of the window's manual points, newest first ("di 1 dec · 81,4 kg" and a
 * Plain "Verwijderen" at the row end; at an accessibility size under the label, A8), seven rows then "Toon alle {n}" opens the rest in place.
 * Deleting asks first (E33: "Dit weegmoment verwijderen?", the row's label as the message). Nothing when there are none. The page draws the result
 * line ([WeightResultLine]) under the list, so it stays when the last row goes.
 */
@Composable
internal fun OwnWeightList(points: List<WeightPoint>, manual: ManualStore, modifier: Modifier = Modifier) {
    val own = remember(points) { ownPoints(points) }
    if (own.isEmpty()) return
    val lang = LocalLang.current
    val t = lang.noGarmin
    val c = Gc.colors
    var all by remember { mutableStateOf(false) }
    val confirmer = rememberConfirmer()
    val shown = if (all) own else own.take(OWN_WEIGHT_ROWS)
    val ax = Gc.a11y.accessibilitySize
    Column(modifier.fillMaxWidth().testTag(ManualWeightTags.LIST)) {
        GcSectionHeader(t["nog.workout.manual"])
        Hairline()
        shown.forEach { p ->
            val label = ownWeightLabel(p, lang)
            val delete: @Composable () -> Unit = {
                GcButton(
                    t["nog.weight.delete"],
                    { confirmer.ask(t["nog.weight.deleteConfirm"], t["nog.weight.delete"], label) { manual.deleteWeight(p.date) } },
                    Modifier.testTag(ManualWeightTags.DELETE), spoken = "${t["nog.weight.delete"]}, $label", flush = ax,
                )
            }
            if (ax) {
                Column(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
                    Text(label, style = Gc.type.body, color = c.ink, modifier = Modifier.semantics { contentDescription = label })
                    delete()
                }
            } else {
                Row(Modifier.fillMaxWidth().heightIn(min = 52.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(label, style = Gc.type.body, color = c.ink, modifier = Modifier.weight(1f).semantics { contentDescription = label })
                    delete()
                }
            }
            Hairline()
        }
        if (!all && own.size > OWN_WEIGHT_ROWS) {
            GcButton(t.fill("nog.weight.showAll", "n" to own.size.toString()), { all = true }, Modifier.testTag(ManualWeightTags.SHOW_ALL), flush = true)
        }
        ConfirmCard(confirmer)
    }
}

/** "za 5 dec · 81,0 kg": the row's label and the delete confirm's message (E33); no break inside the date or between number and unit (A8). */
internal fun ownWeightLabel(p: WeightPoint, lang: dev.garmincoach.mobile.i18n.Lang): String {
    val nb = Char(0xA0)
    val date = "${formatWeekdayShort(p.date, lang)} ${formatDayShort(p.date, lang)}".replace(' ', nb)
    return "$date · ${formatNumber(p.kg, lang, 1)}${nb}kg"
}

/**
 * Gewicht's result line: [connectedSlot] = true draws only the 409 line (E30, in the form's place; it stays after the form gave way), false
 * every other line ("Verwijderd.", "Niet opgeslagen.") under the own list.
 */
@Composable
internal fun WeightResultLine(manual: ManualStore, connectedSlot: Boolean, modifier: Modifier = Modifier) {
    val result by manual.weightResult.collectAsState()
    val key = result ?: return
    if ((key == ManualStore.CONNECTED) != connectedSlot) return
    ResultLine(NoGarminText.resultWord(key, LocalLang.current), modifier.testTag(ManualWeightTags.RESULT), rule = false)
}

/** After connecting a Garmin: "Je gewicht komt nu uit Garmin. …" in the place of the source foot, when own points exist. */
@Composable
internal fun FromGarminLine(modifier: Modifier = Modifier) {
    Foot(LocalLang.current.noGarmin["nog.weight.fromGarmin"], modifier.testTag(ManualWeightTags.FROM_GARMIN))
}
