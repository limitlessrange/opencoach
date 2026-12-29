package dev.opencoach.mobile.ui.screens.settings

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.opencoach.mobile.api.EnergyOwnCategory
import dev.opencoach.mobile.i18n.energy
import dev.opencoach.mobile.i18n.forms
import dev.opencoach.mobile.i18n.plan
import dev.opencoach.mobile.i18n.v4
import dev.opencoach.mobile.state.AppStores
import dev.opencoach.mobile.state.EnergyOwnForm
import dev.opencoach.mobile.state.EnergyOwnStore
import dev.opencoach.mobile.state.LoadState
import dev.opencoach.mobile.state.OwnProblem
import dev.opencoach.mobile.text.OwnActivitiesModel
import dev.opencoach.mobile.ui.LocalLang
import dev.opencoach.mobile.ui.components.GcButton
import dev.opencoach.mobile.ui.components.GcListItem
import dev.opencoach.mobile.ui.components.GcListSection
import dev.opencoach.mobile.ui.components.GcSectionHeader
import dev.opencoach.mobile.ui.components.ResultLine
import dev.opencoach.mobile.ui.components.SetApartAction
import dev.opencoach.mobile.ui.components.Text
import dev.opencoach.mobile.ui.screens.energy.DayTags
import dev.opencoach.mobile.ui.screens.energy.EnergyPaths
import dev.opencoach.mobile.ui.screens.energy.EnergyPathIcon
import dev.opencoach.mobile.ui.screens.energy.EnergyPictureIcon
import dev.opencoach.mobile.ui.screens.energy.OwnActivityFields
import dev.opencoach.mobile.ui.theme.ET
import dev.opencoach.mobile.ui.theme.Gc

// #94 (p1-app-rulings): the own Energie activities in Instellingen › Energie: the list, the form page `energy-own[:<id>]` and its Verwijderen.

object OwnActivityTags {
    const val GROUP = "energy-own-group"
    const val HEADER = "energy-own-header"
    const val ROW = "energy-own-row."
    const val ADD = "energy-own-add"
    const val LIMIT = "energy-own-limit"
    const val RETRY = "energy-own-retry"
    const val NAME = "energy-own-name"
    const val FAILED = "energy-own-failed"
    const val DELETE = "energy-own-delete"
}

/** A ring of 36 (1 pt `edge`) with the picture at 20 `ink`; the row says the name, so the ring is silent. */
@Composable
private fun Ring(content: @Composable () -> Unit) {
    Box(Modifier.size(36.dp).border(1.dp, Gc.colors.edge, CircleShape).clearAndSetSemantics { }, contentAlignment = Alignment.Center) { content() }
}

/** Between the medication question and Afspraken: the header, a row per own activity, the add row, or at five the limit sentence. */
@Composable
internal fun OwnActivitiesGroup(app: AppStores, open: (String, String) -> Unit) {
    val lang = LocalLang.current
    val words = lang.energy
    val store = app.energyOwn
    LaunchedEffect(store) { store.open() }
    val state by store.list.state.collectAsState()
    val cats = (state as? LoadState.Data)?.value
    val model = OwnActivitiesModel.of(cats, lang)
    Column(Modifier.testTag(OwnActivityTags.GROUP)) {
        if (cats == null) {
            GcSectionHeader(model.header, Modifier.testTag(OwnActivityTags.HEADER))
            // Reading failed: the page's usual line with "Opnieuw" in the place of the rows; loading shows the header alone.
            if (state is LoadState.Error) {
                Text(
                    lang.plan["settings.loadError"], style = Gc.type.footnote, color = Gc.colors.ink2,
                    modifier = Modifier.padding(start = Gc.spacing.panel, end = Gc.spacing.panel, top = Gc.spacing.s8).semantics { liveRegion = LiveRegionMode.Assertive },
                )
                Box(Modifier.padding(horizontal = Gc.spacing.panel)) { GcButton(lang.v4.retry, { store.list.reload() }, Modifier.testTag(OwnActivityTags.RETRY)) }
            }
            return@Column
        }
        GcListSection(
            header = model.header,
            headerModifier = Modifier.savedFocus(FocusKeys.OWN, present = model.rows.map { FocusKeys.own(it.id) }, own = true),
        ) {
            model.rows.forEach { o ->
                GcListItem(
                    o.name, Modifier.savedFocus(FocusKeys.own(o.id)).heightIn(min = 56.dp).testTag(OwnActivityTags.ROW + o.id), spoken = o.name,
                    leading = { Ring { EnergyPictureIcon(o.icon, Gc.colors.ink, 20.dp) } }, leadingSize = 36.dp,
                    onClick = { open("energy-own", o.id.toString()) },
                )
            }
            if (model.showAdd) {
                GcListItem(
                    words["energy.cat.add"], Modifier.heightIn(min = 56.dp).testTag(OwnActivityTags.ADD), spoken = words["energy.cat.add"],
                    leading = { Ring { EnergyPathIcon(EnergyPaths.PLUS, Gc.colors.ink, 20.dp) } }, leadingSize = 36.dp,
                    onClick = { open("energy-own", "") },
                )
            }
        }
        if (model.showLimit) GroupNote(words["energy.own.limitHere"], modifier = Modifier.testTag(OwnActivityTags.LIMIT))
    }
}

/**
 * `settings-energy-own[:<id>]`: a pushed form, built as the fixed meal's page. Bar: Annuleren · `energy.own.title` · `energy.save`. A new one or an existing one
 * (with Verwijderen at the end). Making one here does not log it.
 */
@Composable
internal fun OwnActivityPage(store: EnergyOwnStore, id: String, onBack: () -> Unit) {
    val lang = LocalLang.current
    val words = lang.energy
    val state by store.list.state.collectAsState()
    LaunchedEffect(store) { store.open() }
    val wanted = id.toIntOrNull()
    val found: EnergyOwnCategory? = wanted?.let { w -> (state as? LoadState.Data)?.value?.own?.firstOrNull { it.id == w } }
    // Our own Verwijderen takes the row out of the list before it answers and then calls onBack itself: the "not there" effect must not pop a second time.
    var deleteAsked by remember { mutableStateOf(false) }
    if (wanted != null && found == null) {
        when (state) {
            // Not read yet: nothing to show. Read, and it is not there (removed on another device): the page goes.
            is LoadState.Data -> LaunchedEffect(Unit) { if (!deleteAsked) onBack() }
            is LoadState.Error -> LoadFailedPage(words["energy.own.title"], onBack) { store.list.reload() }
            LoadState.Loading -> Box(Modifier.fillMaxSize())
        }
        return
    }
    val scope = rememberCoroutineScope()
    val form = remember(wanted) {
        EnergyOwnForm(scope, store, found).apply {
            val known = (store.list.state.value as? LoadState.Data)?.value?.own?.map { it.id }
            focusOnSaved { if (wanted != null) FocusKeys.own(wanted) else FocusKeys.added("own", known, FocusKeys.OWN) }
        }
    }
    val name by form.name.collectAsState()
    val icon by form.icon.collectAsState()
    val problems by form.problems.collectAsState()
    val saving by form.saving.collectAsState()
    val deleting by form.deleting.collectAsState()
    val confirmer = rememberConfirmer()
    FormPage(words["energy.own.title"], form, onBack, confirm = words["energy.save"]) {
        OwnActivityFields(
            name, form::setName, icon, form::setIcon,
            nameError = when {
                OwnProblem.NAME in problems -> words["energy.own.error.name"]
                OwnProblem.EXISTS in problems -> words["energy.own.error.exists"]
                else -> null
            },
            iconError = when {
                OwnProblem.ICON in problems -> words["energy.own.error.icon"]
                OwnProblem.LIMIT in problems -> words["energy.own.limitHere"]
                else -> null
            },
            enabled = !saving && !deleting,
            nameModifier = Modifier.testTag(OwnActivityTags.NAME),
        )
        if (OwnProblem.FAILED in problems) ResultLine(words["energy.saveFailed"], Modifier.testTag(OwnActivityTags.FAILED), rule = false)
        if (OwnProblem.DEMO in problems) ResultLine(lang.forms["err.DEMO_READ_ONLY"], Modifier.testTag(OwnActivityTags.FAILED), rule = false)
        if (found != null) {
            ConfirmCard(confirmer)
            val listed = (state as? LoadState.Data)?.value?.own.orEmpty()
            SetApartAction(words["energy.delete"], words["energy.own.delete.note"], {
                // "Verwijderen · Kleinkinderen", as the web; the text names what stays.
                confirmer.ask(words["energy.delete"] + " · " + found.name, words["energy.delete"],words["energy.own.delete.note"]) {
                    deleteAsked = true
                    // #145: the next activity, else the previous one, else the list's heading.
                    val wish = FocusKeys.afterRemoval(listed, found, { FocusKeys.own(it.id) }, FocusKeys.OWN)
                    form.delete(onFailed = { deleteAsked = false }, onDone = { SavedFocus.wanted.value = wish; onBack() })
                }
            }, Modifier.testTag(OwnActivityTags.DELETE))
        }
    }
}
