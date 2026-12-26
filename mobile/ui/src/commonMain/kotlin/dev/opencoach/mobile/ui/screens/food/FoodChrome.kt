package dev.opencoach.mobile.ui.screens.food

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import dev.opencoach.mobile.ui.components.Text
import androidx.compose.ui.Alignment
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import dev.opencoach.mobile.ui.components.GcBarRow
import dev.opencoach.mobile.ui.components.gcClickable
import dev.opencoach.mobile.ui.theme.Gc
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import dev.opencoach.mobile.i18n.food
import dev.opencoach.mobile.i18n.v4
import dev.opencoach.mobile.state.AddMethod
import dev.opencoach.mobile.state.AddStep
import dev.opencoach.mobile.state.AppStores
import dev.opencoach.mobile.state.LoadState
import dev.opencoach.mobile.text.FoodText
import dev.opencoach.mobile.ui.LocalLang
import dev.opencoach.mobile.ui.Page
import kotlinx.coroutines.delay

/**
 * The food screens under the Compose chrome (the JVM snapshots and `-composeChrome`): pages of Vandaag's content area, no native
 * stack. [page] is `food[:<date>]`, `food-target`, `food-add[:<method>[:<state>]]` or `food-edit:<id>`; the second part of an add page is a
 * debug state for the snapshots (`results`, `barcode`, `amount`, `amount-nokcal`, `working`, `confirm`, `confirm-open`, `confirm-choose`,
 * `confirm-choose-edit`, `confirm-chosen`, `short`).
 * Under the SwiftUI shell the same composables are routes (`ScreenViewController`).
 */
@Composable
fun FoodChromeHost(pageToken: String, stores: AppStores, onPage: (String?) -> Unit, onOpenSettings: (String) -> Unit) {
    // `food!open` etc. are snapshot flags read from the initial detail (the harness has no touch); the page is what precedes the `!`.
    val page = pageToken.substringBefore('!')
    val food = stores.food
    val add = stores.foodAdd
    val hooks = remember { AddHooks(onOptIn = { onOpenSettings("coach-optin") }, onLinkModel = { onOpenSettings("coach-model") }) }
    val parts = page.split(":")
    when (parts[0]) {
        "food" -> {
            // `food:<date>:<method>:<state>`: for the snapshots, the docked panel in a pane or step state (the harness has no touch).
            LaunchedEffect(page) {
                if (parts.size > 2) {
                    delay(300)
                    parts[2].takeIf { it.isNotEmpty() }?.let { m -> AddMethod.entries.firstOrNull { it.name == m }?.let(add::selectMethod) }
                    runDebug(stores, parts.getOrNull(3))
                }
            }
            FoodDayScreen(
                food, add,
                FoodNav(
                    onBack = { onPage(null) }, openTarget = { onPage("food-target") },
                    openAdd = { d -> onPage("food-add:$d") }, openEdit = { id -> onPage("food-edit:$id") }, hooks = hooks,
                ),
                parts.getOrNull(1)?.takeIf { it.isNotEmpty() },
                coach = stores.coach,
            )
        }
        "food-target" -> TargetScreen(food, stores.coach, stores.plan, TargetNav(onBack = { onPage("food") }, openPace = { onOpenSettings("coach-edit:${dev.opencoach.mobile.ui.screens.settings.PROFILE_FOCUS_PACE}") }, openCarb = { onOpenSettings("coach-edit:${dev.opencoach.mobile.ui.screens.settings.PROFILE_FOCUS_CARB}") }))
        "food-add" -> AddPage(stores, hooks, parts.getOrNull(1)?.takeIf { it.isNotEmpty() }, parts.getOrNull(2), parts.getOrNull(3)) { onPage("food") }
        "food-edit" -> parts.getOrNull(1)?.substringBefore('!')?.toLongOrNull()?.let { id ->
            LaunchedEffect(Unit) { food.open(null) }
            androidx.compose.foundation.layout.Box(Modifier.fillMaxSize()) { EntryEditorScreen(food, id, onClose = { onPage("food") }) }
        }
    }
}

/** The phone sheet as a page of the Compose chrome: title centre, Klaar top-trailing (D21), the panes and the steps inline. */
@Composable
private fun AddPage(stores: AppStores, hooks: AddHooks, dateArg: String?, method: String?, debug: String?, onDone: () -> Unit) {
    val lang = LocalLang.current
    val food = stores.food
    val add = stores.foodAdd
    val date = dateArg ?: food.today()
    LaunchedEffect(date, method, debug) {
        food.open(date.takeIf { it != food.today() })
        while (food.day.state.value is LoadState.Loading) delay(20)
        add.open(date)
        method?.takeIf { it.isNotEmpty() }?.let { m -> AddMethod.entries.firstOrNull { it.name == m }?.let(add::selectMethod) }
        runDebug(stores, debug)
    }
    Column(Modifier.fillMaxSize()) {
        SheetBar(FoodText.addTitle(date, food.today(), lang), lang.v4.done, onDone)
        Page(maxWidth = 580.dp) { AddPanel(add, food, hooks, AddMode.DOCKED, onFinished = {}) }
    }
}

/** The sheet's bar under the Compose chrome: the title centred, Klaar top-trailing (D21, food.md 4.1); no Annuleren at the root. */
@Composable
internal fun SheetBar(title: String, done: String, onDone: () -> Unit) {
    // The title stays centred when it fits next to Klaar, else it wraps on its own lines under the row (GcBarRow).
    GcBarRow(title, Modifier.fillMaxWidth().padding(horizontal = Gc.spacing.gutter), trailing = {
        androidx.compose.foundation.layout.Box(Modifier.heightIn(min = 44.dp).gcClickable(role = Role.Button, onClick = onDone), contentAlignment = Alignment.CenterEnd) {
            Text(done, style = Gc.type.body.copy(fontWeight = FontWeight(640)), color = Gc.colors.ink)
        }
    })
}

private suspend fun waitOwn(add: dev.opencoach.mobile.state.FoodAddStore) {
    while (add.ownProducts.state.value !is LoadState.Data && add.ownProducts.state.value !is LoadState.Error) delay(20)
}

private fun ownProduct(add: dev.opencoach.mobile.state.FoodAddStore, id: Long) =
    (add.ownProducts.state.value as? LoadState.Data)?.value?.products?.firstOrNull { it.ownProductId == id }

/** Puts the add flow in a state the snapshots show (the harness has no touch). */
private suspend fun runDebug(stores: AppStores, debug: String?) {
    val add = stores.foodAdd
    when (debug) {
        "results" -> { add.setQuery("yoghurt"); add.submit() }
        "short" -> { add.setQuery("ab"); add.submit() }
        // The product step after a scan (the snapshot's fake scanner hands over the code): loading, found, not found, failed.
        "scan" -> add.scanBarcode()
        "barcode" -> { add.setQuery("8710400000102"); add.submit() }
        "barcode-found" -> { add.setQuery("8710400000035"); add.submit() }
        "amount" -> { add.setQuery("8710400000035"); add.submit() }
        "amount-nokcal" -> { add.setQuery("8710400000102"); add.submit() }
        "working" -> { add.setEstimateText("twee boterhammen met kaas en een appel"); add.submitEstimate() }
        "confirm", "confirm-open", "confirm-choose", "confirm-choose-edit", "confirm-chosen" -> {
            add.setEstimateText("twee boterhammen met kaas en een appel")
            add.submitEstimate()
            while (add.step.value !is AddStep.Estimate && add.estimate.value !is dev.opencoach.mobile.state.EstimateState.Problem) delay(20)
            if (debug == "confirm-open") (add.step.value as? AddStep.Estimate)?.form?.drafts?.value?.getOrNull(1)?.editing?.value = true
            // ADR 0029 P6: the products of the first item are open.
            if (debug == "confirm-choose") (add.step.value as? AddStep.Estimate)?.form?.drafts?.value?.getOrNull(0)?.choosing?.value = true
            // The doubt of the second item is answered with the coach's own estimate.
            if (debug == "confirm-chosen") (add.step.value as? AddStep.Estimate)?.form?.let { form -> form.drafts.value.getOrNull(1)?.let { form.choose(it.key, it.picked.options.last()) } }
            // The second item is open for editing, with its products open as well.
            if (debug == "confirm-choose-edit") (add.step.value as? AddStep.Estimate)?.form?.drafts?.value?.getOrNull(1)?.let { it.editing.value = true; it.choosing.value = true }
        }
        // F17.6: Snel opened for the dropped "wijn" of a kept estimate (Annuleren shows), and the estimate back after Annuleren.
        "own-open", "own-back" -> {
            add.setEstimateText("een boterham en een glas wijn")
            add.submitEstimate()
            while (add.step.value !is AddStep.Estimate && add.estimate.value !is dev.opencoach.mobile.state.EstimateState.Problem) delay(20)
            add.addOwn("wijn")
            if (debug == "own-back") add.cancelOwn()
        }
        // The inline editor beside the docked panel (an own entry, and an Open Food Facts entry in servings whose product is looked up).
        "edit25" -> stores.food.openEditor(25)
        "edit27" -> stores.food.openEditor(27)
        // ADR 0022 F28 (snapshots): own rows above the results, the own-product form (new, prefilled, changing one), the amount step after a save.
        "own-rows" -> { waitOwn(add); add.setQuery("gran"); add.submit() }
        "own-new" -> add.openOwnForm()
        "own-barcode" -> add.openOwnForm(barcode = "8712345678906")
        "own-filled" -> {
            add.openOwnForm(name = "Granola van mijn zus", barcode = "8712345678906")
            (add.step.value as? AddStep.Own)?.form?.let { f -> f.kcal.value = "450"; f.protein.value = "10"; f.carbs.value = "60"; f.fat.value = "18" }
        }
        "own-error" -> {
            add.openOwnForm(name = "Granola", barcode = "123")
            (add.step.value as? AddStep.Own)?.form?.save {}
        }
        "own-edit" -> { waitOwn(add); ownProduct(add, 5)?.let { add.editOwn(it, add.defaultSlot()) } }
        "own-amount" -> { waitOwn(add); ownProduct(add, 7)?.let { add.openProduct(it, notice = FoodText.w(stores.food.env.lang(), "food.own.saved", "name" to it.name)) } }
        "describe" -> add.setEstimateText("twee boterhammen met kaas en een appel")
        "estimate-submit" -> { add.setEstimateText("een appel"); add.submitEstimate() }
        "recipe" -> {
            add.setQuery("pannenkoek"); add.submit()
            while (add.search.value !is dev.opencoach.mobile.state.SearchState.Results) delay(20)
            (add.search.value as? dev.opencoach.mobile.state.SearchState.Results)?.recipes?.firstOrNull { it.kcalPerServing != null }?.let { add.openRecipe(it) }
        }
        else -> Unit
    }
}
