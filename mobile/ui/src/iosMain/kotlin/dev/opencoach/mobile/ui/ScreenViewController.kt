package dev.opencoach.mobile.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.only
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.uikit.OnFocusBehavior
import dev.opencoach.mobile.i18n.builder
import dev.opencoach.mobile.i18n.feedback
import dev.opencoach.mobile.i18n.feedbackCapture
import dev.opencoach.mobile.i18n.dagboek
import dev.opencoach.mobile.i18n.noGarmin
import dev.opencoach.mobile.i18n.notify
import dev.opencoach.mobile.i18n.energy
import dev.opencoach.mobile.i18n.retention
import dev.opencoach.mobile.i18n.onboarding
import dev.opencoach.mobile.i18n.deviceCalendar
import dev.opencoach.mobile.i18n.strength
import dev.opencoach.mobile.i18n.week
import dev.opencoach.mobile.ui.i18n.redesign
import dev.opencoach.mobile.state.AddMethod
import dev.opencoach.mobile.state.AppStores
import dev.opencoach.mobile.state.WeekSlot
import dev.opencoach.mobile.ui.screens.energy.EnergyWeekScreen
import dev.opencoach.mobile.ui.screens.insights.InsightEvidencePage
import dev.opencoach.mobile.ui.screens.strength.RepRangePage
import dev.opencoach.mobile.ui.screens.workouts.WorkoutDetailPage
import dev.opencoach.mobile.ui.screens.workouts.WorkoutTemplatePage
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.ComposeUIViewController
import dev.opencoach.mobile.i18n.v3
import dev.opencoach.mobile.state.AuthState
import dev.opencoach.mobile.ui.screens.login.CheckingScreen
import dev.opencoach.mobile.ui.screens.login.LoginScreen
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import dev.opencoach.mobile.i18n.v4
import dev.opencoach.mobile.i18n.food
import dev.opencoach.mobile.i18n.fixedMeal
import dev.opencoach.mobile.i18n.plan
import dev.opencoach.mobile.i18n.security
import dev.opencoach.mobile.i18n.ownData
import dev.opencoach.mobile.i18n.second
import dev.opencoach.mobile.i18n.forms
import dev.opencoach.mobile.i18n.auth
import dev.opencoach.mobile.ui.screens.plan.CoachChatScreen
import dev.opencoach.mobile.ui.screens.plan.PlanNav
import dev.opencoach.mobile.ui.screens.plan.PlanScreen
import dev.opencoach.mobile.ui.screens.coach.ExerciseScreen
import dev.opencoach.mobile.ui.screens.days.DaysScreen
import dev.opencoach.mobile.ui.screens.days.VerloopRoot
import dev.opencoach.mobile.ui.screens.days.VerloopSegment
import dev.opencoach.mobile.ui.screens.insights.InsightsScreen
import dev.opencoach.mobile.ui.screens.journal.JournalScreen
import dev.opencoach.mobile.ui.screens.journal.SpotAddPage
import dev.opencoach.mobile.ui.screens.settings.FirstLoginScreen
import dev.opencoach.mobile.ui.screens.settings.FixedSessionPage
import dev.opencoach.mobile.ui.screens.settings.LocalDatePicker
import dev.opencoach.mobile.ui.screens.settings.LocalTimePicker
import dev.opencoach.mobile.ui.screens.settings.OptInRoute
import dev.opencoach.mobile.ui.screens.settings.PACE_FORM_PATH
import dev.opencoach.mobile.ui.screens.settings.PageCtx
import dev.opencoach.mobile.ui.screens.settings.ProfileFormRoute
import dev.opencoach.mobile.ui.screens.settings.SettingsPage
import dev.opencoach.mobile.ui.screens.settings.SettingsScreen
import dev.opencoach.mobile.i18n.settingsWords
import dev.opencoach.mobile.ui.screens.food.AddHooks
import dev.opencoach.mobile.ui.screens.food.EntryEditorScreen
import dev.opencoach.mobile.ui.screens.food.FoodAddRoute
import dev.opencoach.mobile.ui.screens.food.FoodDayScreen
import dev.opencoach.mobile.ui.screens.food.FoodNav
import dev.opencoach.mobile.ui.screens.food.TargetNav
import dev.opencoach.mobile.ui.screens.food.TargetScreen
import dev.opencoach.mobile.ui.screens.strength.StrengthExerciseScreen
import dev.opencoach.mobile.ui.screens.strength.StrengthScreen
import dev.opencoach.mobile.ui.screens.today.COACH_CHECKIN
import dev.opencoach.mobile.ui.screens.today.TodayScreen
import dev.opencoach.mobile.ui.screens.today.WeightPage
import dev.opencoach.mobile.ui.screens.workouts.WorkoutsScreen
import dev.opencoach.mobile.ui.theme.Gc
import dev.opencoach.mobile.ui.theme.GcTheme
import dev.opencoach.mobile.ui.theme.accentTextArgb
import dev.opencoach.mobile.ui.theme.shellBgArgb
import dev.opencoach.mobile.ui.theme.shellSurfaceArgb
import dev.opencoach.mobile.ui.theme.theme
import platform.UIKit.UIViewController

/**
 * The native shell (design v4 §9 P1, docs/design/v4/shell-spike.md; redesign B, `docs/redesign.md` §6): one Compose screen
 * for a SwiftUI NavigationStack. [route] is a tab root (today, coach, food, week, days), a pushed page (journal, insights,
 * insight, coach, workout, day, strength, exercise, week with "next", today with a sub-page, settings-<page>, …) or a sheet's
 * root (settings, food-add, food-edit, optin, a form); [arg] its argument or "". The stores come from the process-wide
 * [iosHost] (and its [AppHost.pages] holders), so a tab switch, a pushed copy or a pop never loses state. Content runs edge to
 * edge and pads itself by the safe area (top: status + the opaque navigation bar, bottom: the tab bar), so it never slides
 * under a bar. [onTitle] gives the bar a title only known once the data is there (a workout's name, a day).
 *
 * Keyboard (R10): Compose does not move the view on focus (`OnFocusBehavior.DoNothing`); the content is padded by the
 * keyboard (`imePadding`, once at the root, consumed below it) and a focused field is brought into view by its scroll
 * container. The bottom clearance ([bottomClearance]) leaves the keyboard out, so no screen gets a double gap (ADR 0024 §4.1).
 */
fun ScreenViewController(
    route: String,
    arg: String,
    onNavigate: (String, String) -> Unit,
    onBack: () -> Unit,
    onSettings: () -> Unit,
    onTitle: (String) -> Unit,
): UIViewController {
    val shown = MutableStateFlow(false)
    return composeScreen(route, arg, onNavigate, onBack, onSettings, onTitle, shown).also { it.watchShown(shown) }
}

private fun composeScreen(
    route: String,
    arg: String,
    onNavigate: (String, String) -> Unit,
    onBack: () -> Unit,
    onSettings: () -> Unit,
    onTitle: (String) -> Unit,
    shown: StateFlow<Boolean>,
): UIViewController = ComposeUIViewController(configure = { onFocusBehavior = OnFocusBehavior.DoNothing }) {
    val host = iosHost
    val lang by host.settings.lang.collectAsState()
    val stores = host.stores
    val pages = host.pages
    // One door per Today store: a new object each recomposition would restart the effect that reads the status under the workout.
    val navigateNow = androidx.compose.runtime.rememberUpdatedState(onNavigate)
    val spotDoor = androidx.compose.runtime.remember(stores.today) { SpotDoor(stores.today) { part -> navigateNow.value("today", "heal:$part") } }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val regular = maxWidth >= 700.dp
        // #233: the view is not shrunk by the keyboard (OnFocusBehavior.DoNothing), so this flips only on a turn or a resize.
        val textFocus = androidx.compose.runtime.remember { dev.opencoach.mobile.ui.TextFocus() }
        dev.opencoach.mobile.ui.KeyboardAwayOnTurn(landscape = maxWidth > maxHeight, textFocus)
        // ADR 0034 section 1.5: "Grote letters en veel contrast" (the person's server-side setting) reaches every pushed screen too.
        val largeText by stores.display.view.collectAsState()
        // ADR 0034 section 17: the colour mode and accent of the same answer (the cached one before the network answers).
        GcTheme(regular = regular, largeText = largeText.largeText, mode = largeText.effectiveMode, accent = largeText.effectiveAccent.theme()) {
            // ADR 0024 §4.1: the bottom clearance never includes the keyboard (the root imePadding below already shrinks the viewport).
            val bottom = bottomClearance(WindowInsets.safeDrawing, WindowInsets.ime, LocalDensity.current)
            CompositionLocalProvider(
                LocalLang provides lang,
                LocalRegular provides regular,
                dev.opencoach.mobile.ui.screens.settings.LocalPageShown provides shown,
                dev.opencoach.mobile.ui.LocalTextFocus provides textFocus,
                // The login's entry animation: "checking" and "login" are two screens here; the host holds the intro's start time for both.
                dev.opencoach.mobile.ui.screens.login.LocalAuthIntro provides host.authIntro,
                // Debug (launch argument `-initialScroll`): the page starts scrolled, so the UI test can reach a line below the fold.
                LocalInitialScroll provides host.settings.initialScroll,
                LocalInitialDetail provides arg.ifEmpty { null },
                LocalBottomClearance provides bottom,
                LocalDomainSwitcherInPage provides host.domainSwitcherInPage.collectAsState().value,
                LocalNativeNav provides NativeNav(
                    onNavigate, onBack, forms = host.forms,
                    // A native confirmationDialog: the shell shows (title, verb); its destructive button runs the action.
                    confirm = { title, verb, message, run -> host.pendingConfirm = run; onNavigate("confirm", listOf(title, verb, message.orEmpty()).joinToString("\u001F")) },
                    title = onTitle,
                ),
                LocalDatePicker provides { value, onChange, label, bounds -> IosDatePicker(value, onChange, label, bounds) },
                LocalTimePicker provides { value, onChange, label -> IosTimePicker(value, onChange, label) },
                // D82: the door `spot:<part>` of the workout detail's due-spot rows pushes Vandaag's spot page in this stack (as Kracht's does).
                LocalSpotDoor provides spotDoor,
                LocalNoGarmin provides androidx.compose.runtime.remember(stores) { NoGarminEnv(stores.functions, stores.manual) { r, a -> navigateNow.value(r, a) } },
            ) {
                Box(
                    Modifier.fillMaxSize().background(Gc.colors.bg)
                        .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
                        .imePadding(),
                ) {
                    Route(route, arg, regular, stores, pages, onNavigate, onBack, onSettings)
                }
            }
        }
    }
}

/** A door's key ("journal", "week:next", "insights"): `key[:arg]` becomes one navigation request. */
private fun open(onNavigate: (String, String) -> Unit): (String) -> Unit = { token -> onNavigate(token.substringBefore(':'), token.substringAfter(':', "")) }

@Composable
private fun Route(
    route: String,
    arg: String,
    regular: Boolean,
    stores: AppStores,
    pages: PageHolders,
    onNavigate: (String, String) -> Unit,
    onBack: () -> Unit,
    onSettings: () -> Unit,
) {
    val host = iosHost
    when (route) {
        // Tab roots (redesign R1, ADR 0024 §4.2): Vandaag · Coach · Eten · Week · Verloop. Their bar (title, toolbar) is the shell's.
        "today" -> TodayScreen(
            // ADR 0024 §4.3: "Vertel het de coach" asks the chat store for the check-in turn, then selects the Coach tab (the door `coach:checkin`).
            stores.today, host.settings.jargon, onSettings, onOpen = { token -> if (token == COACH_CHECKIN) stores.chat.openCheckin(); open(onNavigate)(token) }, regular = regular, strength = stores.strength, body = stores.body,
            plan = stores.plan, food = stores.food, foodAdd = stores.foodAdd, garmin = stores.garmin, coach = stores.coach, prefs = host.settings.today, functions = stores.functions,
            firstSync = stores.firstSync, stripVisible = host.todayVisible.collectAsState().value,
        )
        // ADR 0033 section 9 (D94): one step of the first-run flow (arg = the step key); the native cover owns the bar and the back.
        "onboarding" -> dev.opencoach.mobile.ui.screens.onboarding.OnboardingStepScreen(
            stores, dev.opencoach.mobile.api.OnboardingStep.ofKey(arg), openModel = { onNavigate("settings-coach-model", "") },
        )
        // ADR 0034 E11b: the Energie day (the tab root), "Gisteren" (arg = the date, a pushed page) and the patterns page.
        "energy" -> dev.opencoach.mobile.ui.screens.energy.EnergyDayScreen(stores.energyDay, stores.energy, host.energyVisible.collectAsState().value, open(onNavigate))
        "energy-yesterday" -> key(arg) {
            // the app-wide owner holds the store while the page is open (the shell's word reaches it directly, #358) and lets it go when the page is closed
            val yesterday = remember(stores, arg) { stores.energyYesterday.open(arg) }
            androidx.compose.runtime.DisposableEffect(yesterday) { onDispose { stores.energyYesterday.close(yesterday) } }
            dev.opencoach.mobile.ui.screens.energy.EnergyDayScreen(yesterday, stores.energy, host.energyYesterdayVisible.collectAsState().value, open(onNavigate), yesterday = true)
        }
        "energy-patterns" -> dev.opencoach.mobile.ui.screens.energy.EnergyPatternsScreen(stores.energyPatterns, stores.energy, open(onNavigate))
        // "Terugkijken": on show only while the shell says so (a hidden page's composition does not run: the word also goes straight to the store)
        "energy-week" -> EnergyWeekScreen(stores.energyWeek, stores.energy, open(onNavigate), onShow = host.energyWeekVisible.collectAsState().value)
        // R16: the Gewicht page, pushed from Vandaag's readout.
        "weight" -> WeightPage(stores.plan, stores.food, stores.coach, onOpen = open(onNavigate))
        // "food-day": Eten's day page pushed in the stack that asked (Gewicht's door, ADR 0022 F40.3), so Back returns there.
        // A pushed day ("food-day", or "food" with a date from Week) gives the Eten tab its day back; the coach's `food:<date>` selects the tab instead.
        "food", "food-day" -> FoodDayScreen(stores.food, stores.foodAdd, FoodNav(onBack, { onNavigate("food-target", "") }, { onNavigate("food-add", it) }, { onNavigate("food-edit", it.toString()) }, foodHooks(onNavigate)), arg.ifEmpty { null }, coach = stores.coach, givesBack = route == "food-day" || arg.isNotEmpty())
        // The Week root, or (R4) a pushed week from another stack: arg "next" / "this" selects that week (the draft door).
        "week" -> {
            LaunchedEffect(arg) {
                when (arg) {
                    "next" -> stores.plan.select(WeekSlot.NEXT)
                    "this" -> stores.plan.select(WeekSlot.THIS)
                }
            }
            PlanScreen(
                stores.plan, stores.coach,
                PlanNav(
                    openCoach = { onNavigate("coach", "") },
                    openSettings = { page -> onNavigate("settings", page) },
                    openStrength = { onNavigate("strength", "") },
                    // R4: a matched activity pushes its workout in this stack (no more tab switch with a selection).
                    openWorkout = { id -> onNavigate("workout", id.toString()) },
                    openTemplate = { id -> onNavigate("workout-template", id.toString()) },
                ),
                onSettings = null,
            )
        }
        "workouts" -> WorkoutsScreen(stores.workouts, stores.api, stores.strength, onOpenStrength = { onNavigate("strength", "") }, held = pages.workouts)
        // ADR 0024 §4.2: Verloop = Overzicht | Trainingen (one root, the segment and both scroll positions held in `pages.verloop`).
        "days" -> VerloopRoot(
            pages.verloop, stores.today, stores.workouts, pages.workouts, stores.strength, stores.api, regular,
            onSettings = onSettings, onOpenDay = { onNavigate("day", it) }, onOpenInsights = { onNavigate("insights", "") },
            onOpenStrength = { onNavigate("strength", "") },
            journal = stores.journal, dagboek = pages.dagboek, body = pages.body, onOpen = open(onNavigate),
        )
        // Pushed pages.
        "workout" -> arg.toLongOrNull()?.let { WorkoutDetailPage(stores.workouts, pages.workouts, it, onBack) }
        // ADR 0026 section 4: the person's own workout. "Vraag de coach" hands the text to the chat and selects the Coach tab (focusing the composer).
        "workout-template" -> arg.toLongOrNull()?.let { id ->
            WorkoutTemplatePage(
                id, stores.builder, stores.plan, stores.body, stores.chat,
                onAskCoach = { onNavigate("coach", "focus") }, onBack = onBack, onOpenExercise = { onNavigate("exercise", "$it|") },
            )
        }
        "day" -> DaysScreen(stores.api, arg, onBack = onBack, browser = pages.days)
        "food-target" -> TargetScreen(stores.food, stores.coach, stores.plan, TargetNav(onBack, { stores.coach.beginEdit(); onNavigate("settings", PACE_FORM_PATH) }, { stores.coach.beginEdit(); onNavigate("settings", dev.opencoach.mobile.ui.screens.settings.CARB_FORM_PATH) }))
        "coach" -> CoachChatScreen(stores.chat, stores.plan, stores.coach, onBack = onBack, onOpenSettings = { page -> onNavigate("settings", page) }, focusRequest = pages.chatFocus)
        "insights" -> InsightsScreen(stores.insights, stores.today, onSettings = onSettings)
        "insight" -> InsightEvidencePage(stores.insights, stores.today, arg)
        // R1: Dagboek is pushed; arg "body", "body:add" or "body:<region>[|<part>]" (§6.6).
        "journal" -> JournalScreen(
            stores.journal, stores.api, arg == "body" || arg.startsWith("body:"), onSettings, open(onNavigate), pages.dagboek, pages.body,
            bodyArg = if (arg == "body") "" else arg.removePrefix("body:").takeIf { arg.startsWith("body:") },
        )
        "strength" -> StrengthScreen(
            stores.strength,
            onOpenExercise = { onNavigate("strength-exercise", it) },
            onBack = onBack,
            body = stores.body,
            onOpenSpot = { onNavigate("today", "heal:$it") },
        )
        "strength-exercise" -> StrengthExerciseScreen(stores.strength, arg, onBack = onBack)
        // R6: the rep range as a form page (the root of a contextual form sheet).
        "strength-reprange" -> RepRangePage(stores.strength, arg, onBack = onBack)
        // D81 B17: "Er doet iets pijn" on Vandaag: the body editor as a contextual form sheet, at the region picker, dated today.
        "spot-add" -> SpotAddPage(stores.bodyLog, onBack = onBack)
        // ADR 0033 D92: the manual workout sheet (arg new | plan | id) and the startdoel form, as form pages like the other contextual sheets.
        // A13: one env per stores, remembered (not a new one on every recomposition).
        "manual-workout" -> androidx.compose.runtime.remember(stores) { NoGarminEnv(stores.functions, stores.manual) { r, a -> onNavigate(r, a) } }.let { env -> dev.opencoach.mobile.ui.screens.workouts.ManualWorkoutPage(env, arg.ifEmpty { "new" }, onBack = onBack) }
        "food-body" -> androidx.compose.runtime.remember(stores) { NoGarminEnv(stores.functions, stores.manual) { r, a -> onNavigate(r, a) } }.let { env -> dev.opencoach.mobile.ui.screens.food.BodyFormPage(env, onBack = onBack) }
        // ADR 0016: arg = "<exercise id>|<part>"; the part may be empty (no Gedaan).
        "exercise" -> ExerciseScreen(stores.body, arg, onBack = onBack)
        // Sheet roots: the add flow, the entry editor, the opt-in (R5: one sheet at a time).
        "food-add" -> FoodAddRoute(stores.foodAdd, stores.food, foodHooks(onNavigate), arg.ifEmpty { null }, step = false)
        "food-amount", "food-recipe", "food-estimate", "food-scan", "food-own" -> FoodAddRoute(stores.foodAdd, stores.food, foodHooks(onNavigate), null, step = true)
        // D97: the pages of Mijn maaltijden (each page of the native stack draws its own) and the save form's sheet.
        "food-meals", "food-meal", "food-meal-change" -> dev.opencoach.mobile.ui.screens.food.MealPageRoute(stores.foodAdd, stores.food, route)
        "food-meal-save" -> dev.opencoach.mobile.ui.screens.food.MealSaveRoute(stores.food)
        "food-edit" -> arg.toLongOrNull()?.let { EntryEditorScreen(stores.food, it, onClose = onBack) }
        "optin" -> OptInRoute(stores.coach)
        "settings" -> SettingsScreen(host.settings, stores.sync, stores.api, auth = host.auth, coach = stores.coach, plan = stores.plan, garmin = stores.garmin, admin = stores.admin, start = arg, app = stores)
        // ADR 0021 A1 + R6: settings read pages push in any stack; forms are pages of a sheet (`settings-<id>`, SettingsPages.kt).
        // arg "pace": opened from "Tempo aanpassen", scrolled to Afvaltempo (design pass S5).
        "settings-coach-edit" -> ProfileFormRoute(stores.coach, stores.plan, onClose = onBack, focus = arg.ifEmpty { null })
        "settings-coach-fixed" -> FixedSessionPage(stores.coach, onDone = onBack)
        "login" -> LoginScreen(host.auth, host.settings)
        "checking" -> CheckingScreen(host.auth, host.settings)
        "mustchange" -> FirstLoginScreen(host.auth, stores.api)
        else -> if (route.startsWith("settings-")) {
            SettingsPage(
                route.removePrefix("settings-") + if (arg.isEmpty()) "" else ":$arg",
                PageCtx(host.settings, stores.api, host.auth, stores.coach, stores.plan, stores.garmin, stores.admin, { page, a -> onNavigate("settings-$page", a) }, onBack, stores.sync, stores),
            )
        }
    }
}

/**
 * What the add flow asks of the shell: the coach opt-in and the model link. Both are pushed in the add sheet's own stack
 * (R5: one sheet at a time; the shell treats a `settings` request from inside a sheet as a push there).
 */
private fun foodHooks(onNavigate: (String, String) -> Unit) = AddHooks(onOptIn = { onNavigate("optin", "") }, onLinkModel = { onNavigate("settings", "coach/coach-model") })

/**
 * The routes that are forms (redesign R6): from a tab stack they open as a contextual form sheet, inside a sheet they push.
 * Each has Annuleren | title | Opslaan in the native bar; the page registers its form with [AppHost.forms] (one at a time).
 */
fun ShellFormRoutes(): List<String> = listOf(
    "settings-garmin-key", "settings-coach-model", "settings-links-feed", "settings-links-device", "settings-links-mealie", "settings-mealie-server",
    "settings-password", "settings-users-add", "settings-user-password", "settings-server", "settings-coach-edit", "settings-fixed-meal", "strength-reprange",
    "spot-add",
    // ADR 0033 (design D92): the manual workout sheet and the startdoel form; Annuleren | title | Opslaan.
    "manual-workout", "food-body",
    // ADR 0032 (design D88): Feedback geven; Annuleren | title | Versturen (the shell words the confirming item).
    "settings-feedback",
)

/** ADR 0024 §4.2: "alle van dit type" from a workout pushed in the Verloop stack lands on Verloop › Trainingen (the filtered list). */
fun VerloopSelectWorkouts() { iosHost.pages.verloop.segment = VerloopSegment.WORKOUTS }

/**
 * ADR 0024 §4.4: every Dagboek door (the check-in's link, Vandaag's doors, ⌘J, the coach's `journal` link) selects Verloop › Dagboek, starting
 * at [arg] ("", "body" or "body:add"). Whether an argument is such a root (and not a body region pushed on top) is [IsDagboekRoot].
 */
fun VerloopSelectDagboek(arg: String) { iosHost.pages.verloop.showDagboek(arg) }

/** The `journal` door arguments that are Dagboek's roots (the shell's `RouteDecision` asks, so Swift and Kotlin share one rule). */
fun IsDagboekRoot(arg: String): Boolean = dev.opencoach.mobile.ui.screens.days.VerloopHolder.isDagboekRoot(arg)

/**
 * ADR 0024 §4.2: the Coach tab was selected: a conversation that is already on screen is read again (the pushed chat did this on every
 * push). A first load still in flight is left alone (the screen's own load starts the coach's opening once).
 */
fun CoachTabSelected() { iosHost.stores.chat.refresh() }

/** ADR 0024 §4.2: the Vandaag line switched to the Coach tab; its composer takes the focus once it is on screen. */
fun CoachFocusComposer() { iosHost.pages.chatFocus.value = true }

/** The day the toolbar's `+` adds to (R2): the Eten tab's shown day when it is the Eten root, else today. */
fun FoodAddDate(onFoodTab: Boolean): String {
    val food = iosHost.stores.food
    return if (onFoodTab) food.date.value else food.today()
}

/**
 * The `+` menu (R2, Nice): the add flow on [date] with a method chosen ("PLANNED", "SEARCH", "DESCRIBE", "QUICK"; "SCAN" =
 * Zoeken, and the shell starts the scanner once the sheet is up through [FoodAddScan]).
 */
fun FoodAddOpen(date: String, method: String) {
    val add = iosHost.stores.foodAdd
    add.open(date)
    val m = if (method == "SCAN") AddMethod.SEARCH else AddMethod.entries.firstOrNull { it.name == method }
    m?.let(add::selectMethod)
}

/** The scanner of the add flow (the `+` menu's Scan, after the sheet appeared). */
fun FoodAddScan() = iosHost.stores.foodAdd.scanBarcode()

/** Whether the scan item belongs in the `+` menu (the device has a camera scanner). */
fun FoodScanSupported(): Boolean = iosHost.scanner.supported

/**
 * The Eten tab was selected (C6): its day is read again, hard on purpose. The day page is the tab's own screen (a meal logged by
 * the coach, the watch or another device must show at once) and the row and the day share one GET of today, so it costs one request.
 */
fun FoodTabSelected() = iosHost.stores.food.tabSelected()

/** ADR 0018: the startup session check; the shell shows the app, the login screen or nothing (yet) by [ObserveAuth]. */
fun StartAuth() { iosHost.auth.start() }

/** A running [ObserveAuth]; [cancel] it when the observing view goes away. */
class AuthObservation internal constructor(private val job: kotlinx.coroutines.Job) {
    fun cancel() = job.cancel()
}

/** Calls [onChange] on the main thread with "checking", "ready" or "login" now and whenever the auth state changes. */
fun ObserveAuth(onChange: (String) -> Unit): AuthObservation = AuthObservation(
    CoroutineScope(SupervisorJob() + Dispatchers.Main).launch {
        iosHost.auth.state.collect {
            onChange(when (it) {
                AuthState.Checking, is AuthState.Unreachable, is AuthState.ServerTooOld -> "checking"
                AuthState.Ready -> "ready"
                is AuthState.LoginRequired -> "login"
                AuthState.PasswordChangeRequired -> "mustchange"
            })
        }
    },
)

/** Vandaag appeared again (launch or back from another tab): the check-in collapses if it was complete (D5). */
fun TodayAppeared() {
    iosHost.stores.today.newVisit()
    // ADR 0032: whether feedback is on is read here too, so the ⚙ long press knows without the settings sheet having been opened.
    iosHost.stores.feedback.info.reloadIfStale()
}

/** ADR 0032 section 1: the ⚙ long press offers "Feedback geven" only when the server said feedback is on (false until read). */
fun FeedbackAvailable(): Boolean = iosHost.stores.feedback.available()

/** ADR 0032 section 11.5: the ⚙ long-press item follows the live info (now and on every change), it is not read once at body build. */
fun ObserveFeedbackAvailable(onChange: (Boolean) -> Unit): AuthObservation = AuthObservation(
    CoroutineScope(SupervisorJob() + Dispatchers.Main).launch {
        iosHost.stores.feedback.info.state.map { iosHost.stores.feedback.available() }.distinctUntilChanged().collect { onChange(it) }
    },
)

/** The feedback form shows its sent line (a 204 came back): the shell then offers Klaar to leave instead of a disabled Versturen. */
fun ObserveFeedbackSent(onChange: (Boolean) -> Unit): AuthObservation = AuthObservation(
    CoroutineScope(SupervisorJob() + Dispatchers.Main).launch {
        iosHost.stores.feedback.sent.collect { onChange(it) }
    },
)

/**
 * ADR 0032 section 12.1: the shell asks BEFORE it draws the screen for a screenshot the person just took: false = no capture, no bar
 * (feedback off, screenshots off, or the form is the screen on top). The shell itself has checked that someone is logged in, past onboarding.
 */
fun FeedbackCaptureWanted(formOnTop: Boolean): Boolean = iosHost.stores.feedback.captureWanted(formOnTop)

/**
 * ADR 0032 section 12.2: hands the encoded capture ([data] = the base64 JPEG of `photoJPEG`, ADR 0029) with the route of the screen in it to the
 * store, in memory only. [autoHide] false while VoiceOver runs. Returns whether the bar shows (false: the rules no longer held).
 */
fun FeedbackCaptureOffer(data: String, routeKey: String, arg: String, formOnTop: Boolean, autoHide: Boolean): Boolean =
    iosHost.stores.feedback.offerCapture(dev.opencoach.mobile.photo.PhotoAttachment("image/jpeg", data), routeKey, arg, formOnTop, autoHide)

/** "Feedback geven" on the bar: true = the capture is attached and its page set, the shell opens the form now. */
fun FeedbackCaptureAccept(): Boolean = iosHost.stores.feedback.acceptCapture()

/** "Niet nu", the background, a logout: the capture is dropped and the bar goes. */
fun FeedbackCaptureDrop() = iosHost.stores.feedback.dropCapture()

/**
 * Whether the bar shows, now and on every change: the store's 8 seconds, a new info that no longer allows screenshots and a drop all end here.
 * Through the host, so a logout or server change (new stores, nothing on offer) hides the bar too.
 */
@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
fun ObserveFeedbackCapture(onChange: (Boolean) -> Unit): AuthObservation = AuthObservation(
    CoroutineScope(SupervisorJob() + Dispatchers.Main).launch {
        combine(iosHost.auth.generation, iosHost.settings.serverUrl) { _, _ -> iosHost.stores }
            .flatMapLatest { it.feedback.offered }
            .distinctUntilChanged()
            .collect { onChange(it) }
    },
)

/** ADR 0032 section 11.5: the feedback form is left in any way (Weggooien, Annuleren, Klaar after a 204): the draft goes. */
fun FeedbackLeft() = iosHost.stores.feedback.discard()

/**
 * ADR 0032 section 1: the shell calls this before it opens the settings sheet from a page: [routeKey] and [arg] are the route behind it
 * (a tab root, or a pushed page). Only the key is kept (`today/herstel` for a Vandaag domain page); an argument never is.
 */
fun FeedbackOver(routeKey: String, arg: String) = iosHost.stores.feedback.page.setRoute(routeKey, arg)

/** ADR 0032 section 2: `CFBundleShortVersionString (CFBundleVersion)`, e.g. `0.1.0 (1)`, set once at start. */
fun SetAppVersion(version: String) { dev.opencoach.mobile.AppInfo.version = version }

/**
 * A5 (E61): Vandaag is on show (its tab is selected, nothing pushed over it, no sheet, no cover). While it is not, it does not keep the first-sync
 * poll alive; the flow's own steps do while they show the strip.
 * The word also goes straight to the first-sync store (idempotent): the hidden tab's composition does not run, so its `DisposableEffect` never heard the
 * change and the poll went on behind other tabs. (The device-minute ticker of `rememberDeviceMinute` still hangs on the flow: it only moves a clock.)
 */
fun TodayVisible(visible: Boolean) {
    iosHost.todayVisible.value = visible
    iosHost.stores.firstSync.setTodayShown(visible)
}

/**
 * ADR 0034 section 11.2 (E11b): the Energie day is on show (its tab selected, nothing pushed over it, no sheet, no cover, the app active). The tab
 * root stays composed under everything else, so only this flag lets it poll every 5 minutes and stop when hidden.
 * The word also goes straight to the store (idempotent): the hidden tab's composition does not run, so its `LaunchedEffect` never heard a `false`
 * (the 5 minute poll went on behind another tab) and, when the reminder's tap set `true` before the view was back, heard no change at all.
 */
fun EnergyVisible(visible: Boolean) {
    iosHost.energyVisible.value = visible
    iosHost.stores.energyDay.setVisible(visible)
}

/** ADR 0035 section 11.12: the person chose the Energie tab; a new visit starts (the reminder question, the flag of `?check=1`). */
fun EnergyChosen() { iosHost.stores.energyDay.energyChosen() }

/**
 * ADR 0035 section 11.13: a tap on the evening reminder (`/energie?check=1`) opens Energie. Reported before the tab is chosen; it starts the visit.
 * [choiceFollows]: the shell is about to choose the Energie tab (it was another one); else Energie is on show already and one asking read goes out at once.
 */
fun EnergyCheckTapped(choiceFollows: Boolean) { iosHost.stores.energyDay.checkTapped(choiceFollows) }

/**
 * "Gisteren" is on show (the Energie tab selected, Gisteren on top, no sheet, no cover, the app active); hidden, its question's line and undo go.
 * The word also goes straight to the open store (#358, as [EnergyVisible] does for the day): behind another tab the page's composition does not run,
 * so its `LaunchedEffect` never heard a `false`.
 */
fun EnergyYesterdayVisible(visible: Boolean) {
    iosHost.energyYesterdayVisible.value = visible
    iosHost.stores.energyYesterday.setVisible(visible)
}

/**
 * "Terugkijken" is on show (the Energie tab selected, the page on top, no sheet, no cover, the app active). The word goes straight to the store, as
 * [EnergyYesterdayVisible] does: a page behind another tab or under a sheet has no composition running, so it cannot hear that it is hidden. The order
 * of this word and [AppForeground] does not matter (the store pairs them).
 */
fun EnergyWeekVisible(visible: Boolean) {
    iosHost.energyWeekVisible.value = visible
    iosHost.stores.energyWeek.setShellShown(visible)
}

/**
 * #90: the shell's one answer (`DomainSwitcher.inPage` in ShellModel.swift: a compact window, an accessibility size or "Grote letters en veel
 * contrast"). True: the page draws the domain switcher and the bar has none; false: the bar's picker is the only one.
 */
fun DomainSwitcherInPage(inPage: Boolean) { iosHost.domainSwitcherInPage.value = inPage }

/** ⌘R / the shell's refresh: the same as "Bijgewerkt ↻"; while Vandaag is shown its end also reads the weeks for the message (ADR 0051 H22). */
fun FetchNow() = iosHost.stores.today.fetchNow(front = iosHost.todayVisible.value)

/**
 * Week is visible (its tab is selected, nothing pushed over it, no sheet): it reads again and polls a draft that is being
 * made every 3 s; hidden, it polls nothing (ADR 0021 section 9).
 */
fun WeekVisible(visible: Boolean) {
    val plan = iosHost.stores.plan
    plan.setVisible(visible)
    if (visible) {
        plan.newVisit()
        plan.reloadIfStale()
    }
}

/** The app came back to the foreground: Vandaag, Week and the coach state are read again unless they are fresh (no sync is started). */
fun AppForeground() {
    val s = iosHost.stores
    s.today.reloadIfStale()
    s.plan.reloadIfStale()
    s.coach.reloadIfStale()
    // ADR 0033 section 3.3: the switches (tabs, the +, Vandaag's parts) are read again on every foreground.
    s.functions.onForeground()
    // ADR 0034 section 1.5: the display (large text, start screen) is read again (a change on another device).
    s.display.read()
    // ADR 0049 section 2.7 (#46): "Hoe lang bewaren" is read again (a choice made on another device).
    s.retention.onForeground()
    s.routes.onForeground()
    // ADR 0033 section 9: the first-run flow is read again (a flow finished on another device closes an open cover).
    s.onboarding.read()
    // E61: a first-sync poll that gave up (its backoff ran out) starts again while a strip is on show.
    s.firstSync.restart()
    // ADR 0023 section 4: launch and return to the foreground push the busy times (at most once per 60 s).
    s.deviceCalendar.onForeground()
    // ADR 0050 A5: at each app start with "on" remembered, the device list and the Apple token are checked (once per login); A2: the permission is read
    // again every time (back from the iOS settings, our button in this visit: it goes on by itself).
    s.push.startCheck()
    s.push.onForeground()
    // ADR 0034 section 20.14: Energie's day on show, older than 30 s: an asking read (the store checks that it is on show).
    s.energyDay.cameToFront()
    s.energyWeek.cameToFront()
}

/**
 * ADR 0033 section 3.3 (D93): the keys of the tabs on show, in the fixed order (`today`, `coach`, [`food`], [`week`], `days`). The last answer
 * stays while a re-read runs, all five after a failed read and on a first launch: never a flash of a missing tab.
 */
fun VisibleTabKeys(): List<String> = iosHost.stores.functions.active.value.let { it.shellTabs(startEnergy = it.energy && iosHost.stores.display.view.value.startsOnEnergy, compact = false) }

/**
 * [VisibleTabKeys] now and whenever it changes (a switch saved in Instellingen › Functies, a foreground read, the start screen), on the main
 * thread. ADR 0034: with Energie on, `energy` is in the list (second, or first when it is the start screen); the shell drops `week` itself on a
 * phone-width window when that makes six tabs (it knows the width).
 */
fun ObserveVisibleTabs(onChange: (List<String>) -> Unit): AuthObservation = AuthObservation(
    CoroutineScope(SupervisorJob() + Dispatchers.Main).launch {
        // Through the host, so a login, logout or server change moves the observer to the new stores (A1).
        iosHost.shellTabKeys.distinctUntilChanged().collect { onChange(it) }
    },
)

/** ADR 0034 section 1.5: "Grote letters en veel contrast" now and whenever it changes: the shell raises the Dynamic Type floor to AX1. */
fun ObserveLargeText(onChange: (Boolean) -> Unit): AuthObservation = AuthObservation(
    CoroutineScope(SupervisorJob() + Dispatchers.Main).launch {
        iosHost.largeText.distinctUntilChanged().collect { onChange(it) }
    },
)

/** ADR 0034 section 17: the colour mode ("SYSTEM", "DARK", "LIGHT") of the current stores now (the cached one before the first answer). */
fun CurrentColourMode(): String = iosHost.stores.display.view.value.effectiveMode.name

/** ADR 0034 section 17: the accent ("VOLT", "FLARE", "PULSE") of the current stores now. */
fun CurrentAccent(): String = iosHost.stores.display.view.value.effectiveAccent.name

/** ADR 0034 section 17: mode and accent now and whenever either changes: the shell sets its colour scheme and `.tint` from them. */
fun ObserveAppearance(onChange: (String, String) -> Unit): AuthObservation = AuthObservation(
    CoroutineScope(SupervisorJob() + Dispatchers.Main).launch {
        iosHost.appearance.distinctUntilChanged().collect { (mode, accent) -> onChange(mode, accent) }
    },
)

/**
 * ADR 0034 section 17: the `accentText` colour of [accent] ("VOLT", "FLARE", "PULSE") as 0xAARRGGBB for the shell's `.tint`, in the given
 * appearance (the shell passes its trait collection, so Increase Contrast and dark/light stay the system's). The hex stays in `Colors.kt`.
 */
fun AccentTextArgb(accent: String, dark: Boolean, highContrast: Boolean): Long =
    accentTextArgb((dev.opencoach.mobile.api.AccentChoice.entries.firstOrNull { it.name == accent } ?: dev.opencoach.mobile.api.AccentChoice.VOLT).theme(), dark, highContrast)

/** #92: the shell's canvas (`bg` of the palette for dark x high contrast) as 0xAARRGGBB: the bars, the first frame and the native pages. */
fun ShellBgArgb(dark: Boolean, highContrast: Boolean): Long = shellBgArgb(dark, highContrast)

/** #92: the shell's panel (`surface`) as 0xAARRGGBB, for the native model list's rows. */
fun ShellSurfaceArgb(dark: Boolean, highContrast: Boolean): Long = shellSurfaceArgb(dark, highContrast)

/**
 * ADR 0034 section 1.5: `energy` once when Energie is the start screen: at once at a start whose last answers said so (ADR 0033 E65), else after the
 * first display answer. "" = nothing (Vandaag, or already said): also said, so that a login that ends takes back a launch tab nobody used.
 */
fun ObserveLaunchTab(onChange: (String) -> Unit): AuthObservation = AuthObservation(
    CoroutineScope(SupervisorJob() + Dispatchers.Main).launch {
        iosHost.launchTab.collect { tab -> onChange(tab.orEmpty()) }
    },
)

/** The shell used the launch tab: it is not said again. */
fun TakeLaunchTab() = iosHost.stores.display.takeLaunchTab()

/**
 * ADR 0033 section 9: [onChange] (open, step key) now and whenever the flow opens, closes or moves, on the main thread. Followed through the
 * host, so a logout or a user change (new stores, a closed flow) closes the native cover.
 */
fun ObserveOnboarding(onChange: (Boolean, String) -> Unit): AuthObservation = AuthObservation(
    CoroutineScope(SupervisorJob() + Dispatchers.Main).launch {
        iosHost.activeOnboarding.distinctUntilChanged().collect { (show, step) -> onChange(show, step.key) }
    },
)

/** Native back in the cover (the bar's button or the edge swipe): the store shows the step at once and writes it. */
fun OnboardingMoveTo(step: String) = iosHost.stores.onboarding.moveTo(dev.opencoach.mobile.api.OnboardingStep.ofKey(step))

/** The flow closed: "coach" when the person finished with the coach just switched on (Vandaag is the landing otherwise). Said once. */
fun OnboardingLanding(): String =
    if (iosHost.stores.onboarding.takeLanding() == dev.opencoach.mobile.state.Landing.COACH) "coach" else "today"

/** The `+` (and its long press, and ⌘N) goes with Eten: false while Eten is off. */
fun FoodOn(): Boolean = iosHost.stores.functions.active.value.addFood

/** [FoodOn] now and whenever it changes. */
fun ObserveFoodOn(onChange: (Boolean) -> Unit): AuthObservation = AuthObservation(
    CoroutineScope(SupervisorJob() + Dispatchers.Main).launch {
        iosHost.activeFunctions.map { it.addFood }.distinctUntilChanged().collect { onChange(it) }
    },
)

/** Gewicht has no tab, so its switch is observed on its own: a Gewicht-off from a foreground read closes a pushed Gewicht page (E59). */
fun ObserveWeightOn(onChange: (Boolean) -> Unit): AuthObservation = AuthObservation(
    CoroutineScope(SupervisorJob() + Dispatchers.Main).launch {
        iosHost.activeFunctions.map { it.weight }.distinctUntilChanged().collect { onChange(it) }
    },
)

/** True when [route] leads to a function that is off (a deep link or a stale route): the shell then opens Vandaag and no page. */
fun RouteIsOff(route: String): Boolean = iosHost.stores.functions.active.value.hides(route)

/** The form's Annuleren (native toolbar): the unsaved profile is dropped. */
fun CoachFormCancel() {
    iosHost.stores.coach.clearNotice()
    iosHost.stores.coach.endEdit()
}

/** The form's Opslaan (native toolbar): validates and saves; [onDone] runs after a successful save (the shell pops). */
fun CoachFormSave(onDone: () -> Unit) = iosHost.stores.coach.saveDraft(onDone)

/** The opt-in sheet's "Zet aan": the coach is turned on with the saved profile. */
fun OptInConfirm(onDone: () -> Unit) {
    iosHost.stores.coach.clearNotice()
    iosHost.stores.coach.setEnabled(true) {
        iosHost.stores.chat.clearDisabled()
        onDone()
    }
}

/** True while a save or the opt-in write runs (the profile form or a settings form): the toolbar verbs are disabled (one request per tap). */
@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
fun ObserveSaving(onChange: (Boolean) -> Unit): AuthObservation = AuthObservation(
    CoroutineScope(SupervisorJob() + Dispatchers.Main).launch {
        val form = iosHost.forms.active.flatMapLatest { it?.saving ?: flowOf(false) }
        combine(iosHost.stores.coach.saving, form) { a, b -> a || b }.distinctUntilChanged().collect { onChange(it) }
    },
)

/** Opslaan of the settings form on screen: false for an empty required secret (section 16.1) and while no form is registered (a page still loading). */
@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
fun ObserveFormCanSave(onChange: (Boolean) -> Unit): AuthObservation = AuthObservation(
    CoroutineScope(SupervisorJob() + Dispatchers.Main).launch {
        iosHost.forms.active.flatMapLatest { it?.canSave ?: flowOf(false) }.distinctUntilChanged().collect { onChange(it) }
    },
)

/** The bar's Opslaan of a settings form (not the profile form): one request; [onDone] runs after a save that pops. */
fun FormSave(onDone: () -> Unit) = iosHost.forms.save(onDone)

/** What the native model list (`settings-coach-model-pick`, ADR 0021 R34) shows: the ids (it is only pushed once they are loaded) and the current value. */
class ModelPickState(val models: List<String>, val current: String, /** R39.5: the list fills the Reservemodel row: a first row "Geen" (`model.fallbackNone`) clears it. */ val backup: Boolean = false)

/** Calls [onChange] with the model list of the Taalmodel form on screen, now and on every change. */
@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
fun ObserveModelPicker(onChange: (ModelPickState) -> Unit): AuthObservation = AuthObservation(
    CoroutineScope(SupervisorJob() + Dispatchers.Main).launch {
        iosHost.stores.coach.modelForm.flatMapLatest { f ->
            if (f == null) flowOf(null)
            else combine(f.models, f.model, f.fallback) { m, c, fb ->
                val backup = f.pickTarget == dev.opencoach.mobile.state.PickTarget.FALLBACK
                ModelPickState(m, (if (backup) fb else c).trim(), backup)
            }
        }.collect { if (it != null) onChange(it) }
    },
)

/** The ids that contain [query] (the search field's text). */
fun ModelPickerVisible(query: String): List<String> = iosHost.stores.coach.modelForm.value?.visibleModels(query).orEmpty()

/** A row was picked: the form (still under the list page) gets the value and stays dirty; Opslaan does the PUT. */
fun ModelPickerPick(id: String) { iosHost.stores.coach.modelForm.value?.let { it.pick(id); dev.opencoach.mobile.ui.screens.settings.focusOnPicked(it) } }

/** "Geen" (Reservemodel list only): the form has no backup model. */
fun ModelPickerNone() { iosHost.stores.coach.modelForm.value?.let { it.pickNone(); dev.opencoach.mobile.ui.screens.settings.focusOnPicked(it) } }

/** "Ander model...": the form's box becomes the text input, prefilled with the search text when there is one. */
fun ModelPickerOther(query: String) { iosHost.stores.coach.modelForm.value?.chooseOther(query) }

/** The list page left the screen: the form page under it is the form again (its own leaving ends the form). */
fun ModelPickerLeft() { iosHost.stores.coach.modelForm.value?.picking = false }

// ---- ADR 0022: the add flow in the shell ----

/** What the Swift shell implements with VisionKit's `DataScannerViewController` (`BarcodeScanner.swift`); plain types only. */
interface SwiftBarcodeScanner {
    fun isSupported(): Boolean
    /** "authorized", "notDetermined" or "denied". */
    fun cameraAccess(): String
    /** Shows the scanner and answers once: the code, "" when it was closed, null when the camera is not allowed. */
    fun scan(onResult: (String?) -> Unit)
    fun openSettings()
}

private class ScannerAdapter(private val swift: SwiftBarcodeScanner) : dev.opencoach.mobile.scan.BarcodeScanner {
    override val supported: Boolean get() = swift.isSupported()
    override fun access(): dev.opencoach.mobile.scan.CameraAccess = when (swift.cameraAccess()) {
        "authorized" -> dev.opencoach.mobile.scan.CameraAccess.AUTHORIZED
        "denied" -> dev.opencoach.mobile.scan.CameraAccess.DENIED
        else -> dev.opencoach.mobile.scan.CameraAccess.NOT_DETERMINED
    }
    override fun scan(onResult: (dev.opencoach.mobile.scan.ScanResult) -> Unit) = swift.scan { code ->
        onResult(
            when {
                code == null -> dev.opencoach.mobile.scan.ScanResult.Denied
                code.isEmpty() -> dev.opencoach.mobile.scan.ScanResult.Cancelled
                else -> dev.opencoach.mobile.scan.ScanResult.Code(code)
            },
        )
    }
    override fun openSettings() = swift.openSettings()
}

/** The shell hands over its scanner once at start; until then the scan button is hidden. */
fun SetBarcodeScanner(scanner: SwiftBarcodeScanner) {
    iosHost.scanner.target = ScannerAdapter(scanner)
}

// ---- ADR 0029: the camera and the photo library in the shell ----

/**
 * What the Swift shell implements with `UIImagePickerController` and `PHPickerViewController` (`PhotoPicker.swift`); plain types only.
 * The shell converts whatever was picked (HEIC too) to JPEG, downscales it to 1280 px on the long edge at quality ~0.8 and hands it over as base64.
 */
interface SwiftPhotoPicker {
    /** False on the simulator and on devices without a camera. */
    fun cameraAvailable(): Boolean
    /** "authorized", "notDetermined" or "denied". */
    fun cameraAccess(): String
    /** [source] "camera" or "library". Answers once: status "picked" (then [data] is the base64 JPEG), "cancelled", "denied" or "unreadable"; [data] is "" otherwise. */
    fun pick(source: String, onResult: (String, String) -> Unit)
    fun openSettings()
}

private class PhotoPickerAdapter(private val swift: SwiftPhotoPicker) : dev.opencoach.mobile.photo.PhotoPicker {
    override val cameraAvailable: Boolean get() = swift.cameraAvailable()
    override fun access(): dev.opencoach.mobile.scan.CameraAccess = when (swift.cameraAccess()) {
        "authorized" -> dev.opencoach.mobile.scan.CameraAccess.AUTHORIZED
        "denied" -> dev.opencoach.mobile.scan.CameraAccess.DENIED
        else -> dev.opencoach.mobile.scan.CameraAccess.NOT_DETERMINED
    }
    override fun pick(source: dev.opencoach.mobile.photo.PhotoSource, onResult: (dev.opencoach.mobile.photo.PhotoResult) -> Unit) =
        swift.pick(if (source == dev.opencoach.mobile.photo.PhotoSource.CAMERA) "camera" else "library") { status, data ->
            onResult(
                when {
                    status == "picked" && data.isNotEmpty() -> dev.opencoach.mobile.photo.PhotoResult.Picked(dev.opencoach.mobile.photo.PhotoAttachment("image/jpeg", data))
                    status == "denied" -> dev.opencoach.mobile.photo.PhotoResult.Denied
                    status == "cancelled" -> dev.opencoach.mobile.photo.PhotoResult.Cancelled
                    else -> dev.opencoach.mobile.photo.PhotoResult.Unreadable
                },
            )
        }
    override fun openSettings() = swift.openSettings()
}

/** The shell hands over its picker once at start; until then the photo button offers nothing. */
fun SetPhotoPicker(picker: SwiftPhotoPicker) {
    iosHost.photos.target = PhotoPickerAdapter(picker)
}

// ---- ADR 0023: the phone's calendars in the shell ----

/**
 * What the Swift shell implements with EventKit (`DeviceCalendars.swift`); plain types only. Records are strings of fields joined by U+001F:
 * a calendar `id, title, account, "1" when it is a subscription`; an event `allDay, availability, cancelled, declined, startEpoch, endEpoch,
 * offsetSeconds, firstDate, lastDate` (booleans "1"/"0"; availability one of busy, free, tentative, unavailable, notSupported; dates yyyy-MM-dd).
 */
interface SwiftDeviceCalendars {
    fun deviceLabel(): String
    /** "full", "notDetermined" or "denied" (denied, restricted and write-only). */
    fun access(): String
    /** Asks for full access once and answers "1" when granted, else "0". */
    fun requestAccess(onResult: (String) -> Unit)
    fun calendars(): List<String>
    fun events(calendarIds: List<String>, from: String, to: String): List<String>
    fun openSettings()
}

private const val FIELD = '\u001F'

private class DeviceCalendarsAdapter(private val swift: SwiftDeviceCalendars) : dev.opencoach.mobile.calendar.DeviceCalendars {
    override val supported: Boolean = true
    override val deviceLabel: String get() = swift.deviceLabel()
    override fun access(): dev.opencoach.mobile.calendar.CalendarAccess = when (swift.access()) {
        "full" -> dev.opencoach.mobile.calendar.CalendarAccess.FULL
        "notDetermined" -> dev.opencoach.mobile.calendar.CalendarAccess.NOT_DETERMINED
        else -> dev.opencoach.mobile.calendar.CalendarAccess.DENIED
    }
    override fun requestAccess(onResult: (Boolean) -> Unit) = swift.requestAccess { onResult(it == "1") }
    override fun calendars(): List<dev.opencoach.mobile.calendar.DeviceCalendarInfo> = swift.calendars().mapNotNull { rec ->
        val f = rec.split(FIELD)
        if (f.size < 4) null else dev.opencoach.mobile.calendar.DeviceCalendarInfo(f[0], f[1], f[2], f[3] == "1")
    }
    override fun events(calendarIds: List<String>, from: String, to: String): List<dev.opencoach.mobile.calendar.DeviceEvent> =
        swift.events(calendarIds, from, to).mapNotNull { rec ->
            val f = rec.split(FIELD)
            if (f.size < 9) return@mapNotNull null
            dev.opencoach.mobile.calendar.DeviceEvent(
                allDay = f[0] == "1",
                availability = when (f[1]) {
                    "busy" -> dev.opencoach.mobile.calendar.EventAvailability.BUSY
                    "free" -> dev.opencoach.mobile.calendar.EventAvailability.FREE
                    "tentative" -> dev.opencoach.mobile.calendar.EventAvailability.TENTATIVE
                    "unavailable" -> dev.opencoach.mobile.calendar.EventAvailability.UNAVAILABLE
                    else -> dev.opencoach.mobile.calendar.EventAvailability.NOT_SUPPORTED
                },
                cancelled = f[2] == "1",
                declined = f[3] == "1",
                startEpoch = f[4].toLongOrNull() ?: 0L,
                endEpoch = f[5].toLongOrNull() ?: 0L,
                offsetSeconds = f[6].toIntOrNull() ?: 0,
                firstDate = f[7].ifEmpty { null },
                lastDate = f[8].ifEmpty { null },
                sport = f.getOrNull(9)?.ifEmpty { null },
            )
        }
    override fun openSettings() = swift.openSettings()
}

/** The shell hands over its EventKit bridge once at start; until then there is no "Agenda's op deze iPhone" section. */
fun SetDeviceCalendars(calendars: SwiftDeviceCalendars) {
    iosHost.deviceCalendars.target = DeviceCalendarsAdapter(calendars)
}

// ---- ADR 0050 A2 to A6: notifications in the shell ----

/**
 * What the Swift shell implements with UserNotifications, CryptoKit and the keychain (`DevicePushImpl.swift`); plain types only. Every callback runs
 * ONCE on the main thread. [supported] false = built without the push right. Keys are `[p256dh, auth]` (base64url), an empty list = none.
 */
interface SwiftDevicePush {
    fun supported(): Boolean
    fun deviceLabel(): String
    /** "notDetermined", "allowed" or "refused". */
    fun permission(onResult: (String) -> Unit)
    /** Asks iOS once and answers "1" when allowed, else "0". */
    fun requestPermission(onResult: (String) -> Unit)
    /** The device token as lower-case hex; "" = none (refused, failed, or iOS said nothing in time). */
    fun token(onResult: (String) -> Unit)
    /** Not `newKeys`: Objective-C reads a `new` prefix as an initializer and Kotlin/Native renames it. */
    fun makeKeys(): List<String>
    fun keys(): List<String>
    fun forget()
    fun openSettings()
}

private class DevicePushAdapter(private val swift: SwiftDevicePush) : dev.opencoach.mobile.push.DevicePush {
    override val supported: Boolean get() = swift.supported()
    override val deviceLabel: String get() = swift.deviceLabel()
    override fun permission(onResult: (dev.opencoach.mobile.push.PushPermission) -> Unit) = swift.permission {
        onResult(
            when (it) {
                "allowed" -> dev.opencoach.mobile.push.PushPermission.ALLOWED
                "refused" -> dev.opencoach.mobile.push.PushPermission.REFUSED
                else -> dev.opencoach.mobile.push.PushPermission.NOT_ASKED
            },
        )
    }
    override fun requestPermission(onResult: (Boolean) -> Unit) = swift.requestPermission { onResult(it == "1") }
    override fun token(onResult: (String?) -> Unit) = swift.token { onResult(it.ifEmpty { null }) }
    override fun newKeys(): dev.opencoach.mobile.push.PushKeys? = pair(swift.makeKeys())
    override fun keys(): dev.opencoach.mobile.push.PushKeys? = pair(swift.keys())
    override fun forget() = swift.forget()
    override fun openSettings() = swift.openSettings()

    private fun pair(parts: List<String>): dev.opencoach.mobile.push.PushKeys? =
        if (parts.size == 2 && parts.all { it.isNotEmpty() }) dev.opencoach.mobile.push.PushKeys(parts[0], parts[1]) else null
}

/** The shell hands over its notification services once at start; until then the app says "not in this build" for notifications. */
fun SetDevicePush(push: SwiftDevicePush) {
    iosHost.devicePush.target = DevicePushAdapter(push)
}

/**
 * ADR 0050 A6: the page a tap on a notification opens, as a token (`PushTaps.target`): [url] is the one the extension kept ("" = none). "wait" =
 * the functions are not read yet; the shell asks again. [giveUp] true (it has waited long enough, or the read failed) answers with what the app holds.
 */
fun PushTapTarget(url: String, giveUp: Boolean): String =
    dev.opencoach.mobile.push.PushTaps.target(
        url.ifEmpty { null },
        iosHost.stores.functions.active.value,
        giveUp || iosHost.stores.functions.known.value != null,
    )

/**
 * ADR 0023 section 9: the sport an event's [title] names (`SportWords.classify`), or null. The Swift bridge calls it while it builds each event
 * record and keeps only the result; the title goes nowhere else.
 */
fun ClassifySport(title: String?): String? = dev.opencoach.mobile.calendar.SportWords.classify(title)

/** `EKEventStoreChanged` while the app runs (ADR 0023 section 4): a push, debounced to once per 60 s. */
fun DeviceCalendarStoreChanged() {
    iosHost.stores.deviceCalendar.onStoreChanged()
}

/** Calls [onChange] with the pushed step of the add flow ("root", "amount", "recipe" or "estimate") now and whenever it changes: the sheet's NavigationStack follows. */
fun ObserveFoodStep(onChange: (String) -> Unit): AuthObservation = AuthObservation(
    CoroutineScope(SupervisorJob() + Dispatchers.Main).launch {
        iosHost.stores.foodAdd.step.collect {
            onChange(
                when (it) {
                    dev.opencoach.mobile.state.AddStep.Root -> "root"
                    is dev.opencoach.mobile.state.AddStep.Amount -> "amount"
                    is dev.opencoach.mobile.state.AddStep.Recipe -> "recipe"
                    is dev.opencoach.mobile.state.AddStep.Estimate -> "estimate"
                    // ADR 0022 F28.6: the own-product form is a pushed step of the sheet like the amount step.
                    is dev.opencoach.mobile.state.AddStep.Own -> "own"
                    // After a scan: the product step (loading, not found, failed); a found product turns it into the amount step in place.
                    is dev.opencoach.mobile.state.AddStep.Lookup -> "scan"
                },
            )
        }
    },
)

/** Native back from a pushed step is "cancel": nothing was saved, the pane is back. */
fun FoodStepCancel() = iosHost.stores.foodAdd.back()

/**
 * D97 3: calls [onChange] with the stack of the "Mijn maaltijden" pages, comma-joined (`meals`, `meals,meal`, `meal`, `meals,meal,meal-change`, `meal,meal-change`,
 * "" at the root), now and whenever it changes. The shell keeps its native stack equal to it.
 */
fun ObserveMealStack(onChange: (String) -> Unit): AuthObservation = AuthObservation(
    CoroutineScope(SupervisorJob() + Dispatchers.Main).launch {
        iosHost.stores.foodAdd.meals.page.map { dev.opencoach.mobile.state.MealStack.join(dev.opencoach.mobile.state.MealStack.keys(it)) }.distinctUntilChanged().collect { onChange(it) }
    },
)

/**
 * The native stack was popped (the bar's back, the edge swipe) down to [keys]: the flow goes back to exactly those pages. Returns the keys the flow shows now
 * (a write that runs, or the change page's question, keeps a page), so the shell puts a page back that did not leave.
 */
fun FoodStepsChanged(keys: String): String {
    val flow = iosHost.stores.foodAdd.meals
    return dev.opencoach.mobile.state.MealStack.join(flow.backTo(dev.opencoach.mobile.state.MealStack.parse(keys)))
}

/** The change page's "Weggooien": the typed changes go and the log step is back. */
fun MealChangeDiscard() = iosHost.stores.foodAdd.meals.discardChange()

/** Calls [onChange] with whether a write of the meal pages runs: the bar's back and the edge swipe are off then. */
fun ObserveMealsBusy(onChange: (Boolean) -> Unit): AuthObservation = AuthObservation(
    CoroutineScope(SupervisorJob() + Dispatchers.Main).launch { iosHost.stores.foodAdd.meals.busy.collect { onChange(it) } },
)

/** Calls [onChange] with whether the day page draws the add flow docked (from 940 pt): then the pages and the save form are in place and nothing native opens. */
fun ObserveMealsDocked(onChange: (Boolean) -> Unit): AuthObservation = AuthObservation(
    CoroutineScope(SupervisorJob() + Dispatchers.Main).launch { iosHost.stores.foodAdd.meals.docked.collect { onChange(it) } },
)

/** Calls [onChange] with the date of the open save form ("Bewaar maaltijd"), "" when none is open. */
fun ObserveMealSave(onChange: (String) -> Unit): AuthObservation = AuthObservation(
    CoroutineScope(SupervisorJob() + Dispatchers.Main).launch { iosHost.stores.food.meals.saveForm.map { it?.date.orEmpty() }.distinctUntilChanged().collect { onChange(it) } },
)

/** The save sheet was cancelled or swiped away: the form closes (a late answer finds none). */
fun MealSaveClosed() = iosHost.stores.food.meals.closeSave()

/** The add sheet closed: the next opening starts clean and Vandaag's row is read again. */
fun FoodAddClosed() {
    iosHost.stores.foodAdd.sheetClosed()
    iosHost.stores.food.reloadAll()
}

/** The "+" sheet is the active sheet (or not): the docked panel behind it stays at its root while it is. */
fun FoodAddSheetActive(on: Boolean) = iosHost.stores.foodAdd.meals.setSheetOpen(on)

/** Vandaag is on top again (a page above it was popped): the Eten row is read again (D54). */
fun FoodRowAppeared() = iosHost.stores.food.reloadRowIfStale()

/** The entry editor sheet closed (saved, deleted or cancelled). */
fun FoodEditClosed() = iosHost.stores.food.closeEditor()

/** Calls [onChange] with the commit verb of the form on screen ("Toevoegen", "3 toevoegen"), "" when it is not a food form. */
@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
fun ObserveFormCommit(onChange: (String) -> Unit): AuthObservation = AuthObservation(
    CoroutineScope(SupervisorJob() + Dispatchers.Main).launch {
        iosHost.forms.active.flatMapLatest { f ->
            if (f is dev.opencoach.mobile.state.CommitLabel) combine(f.commitKey, f.commitCount) { key, n -> key to n } else flowOf(null)
        }.collect { pair ->
            onChange(pair?.let { (key, n) -> dev.opencoach.mobile.text.FoodText.w(iosHost.settings.lang.value, key, "n" to n.toString()) }.orEmpty())
        }
    },
)

/** "Uitloggen" in the bar of the first-login form. */
fun AuthLogout() {
    iosHost.auth.logout()
}

/** The native confirmation dialog's destructive button: runs what the page asked. */
fun ConfirmAccepted() {
    val run = iosHost.pendingConfirm
    iosHost.pendingConfirm = null
    run?.invoke()
}

/** The native confirmation dialog was dismissed. */
fun ConfirmDismissed() {
    iosHost.pendingConfirm = null
}

/** The settings sheet closed: what it changed is read again (the chat, Week and the coach pages), the result lines go. */
fun SettingsClosed() = iosHost.settingsClosed(keepCoachNotice = false)

/**
 * A contextual form sheet closed after a successful save (ADR 0024 §4.1 "pace save notice"): the same re-read as [SettingsClosed],
 * but the coach's "Opgeslagen." stays for the page under the sheet (Gewicht, Dagdoel, the coach page), which clears it itself on its
 * next appearance or edit.
 */
fun FormSheetSaved() = iosHost.settingsClosed(keepCoachNotice = true)

/**
 * The native bar's title of a route when it is not the route's fixed shell word (redesign R3: every pushed page has its own
 * title, never "Vandaag" and never empty): a Vandaag sub-page's own name, a spot's part, a day, a region, the username on a
 * user's page, "koppelen" or "wijzigen" on the model and Mealie forms. A page whose name comes with its data (a workout, an
 * exercise, an insight) starts with a fixed word here and hands the name over through `NativeTitle`. Null = the shell word.
 */
fun ShellTitle(route: String, arg: String): String? {
    val lang = iosHost.settings.lang.value
    val s = iosHost.stores
    return when (route) {
        "today" -> when {
            arg.isEmpty() -> null
            arg == "cijfers" -> lang.v3.cijfersTitle
            arg == "week" -> lang.week.pageTitle
            arg == "presteren" -> lang.v3.domainPerforming
            // ADR 0014 S9a: `herstel:<metric>` is the Herstel page opened at a card.
            arg == "herstel" || arg.startsWith("herstel:") -> lang.v3.domainRecovery
            arg == "slaap" -> lang.v3.domainSleep
            arg.startsWith("heal:") -> dev.opencoach.mobile.text.BodyParts.label(arg.removePrefix("heal:"), lang)
            else -> lang.dict.common.nav.today
        }
        "day" -> dev.opencoach.mobile.text.DaysText.heading(arg, lang)
        "food-day" -> lang.food["food.title"]
        "workout" -> lang.dict.common.nav.workouts
        // ADR 0026: the person's own workout: "Workout" until the page hands over its name (NativeTitle); its editor.
        "workout-template" -> lang.builder["workout.title"]
        // ADR 0033 D92: the manual workout sheet ("Training aanpassen" for an existing one) and "Je startdoel".
        "manual-workout" -> lang.noGarmin[if (arg.toLongOrNull() != null) "nog.workout.edit" else "nog.workout.add"]
        "food-body" -> lang.noGarmin["nog.body.title"]
        "settings-workout-edit" -> lang.builder["workout.edit"]
        "insight" -> lang.dict.common.nav.insights
        "exercise" -> arg.substringAfter('|', "").takeIf { it.isNotEmpty() }?.let { dev.opencoach.mobile.text.BodyParts.label(it, lang) } ?: lang.strength.title
        "strength-exercise" -> dev.opencoach.mobile.text.StrengthText.label(arg, lang)
        "strength-reprange" -> lang.strength.sheetTitle
        "journal" -> when {
            arg.startsWith("body:") && arg != "body:add" ->
                dev.opencoach.mobile.body.BodyMap.zoomRegion(arg.removePrefix("body:").substringBefore('|'))?.let { z ->
                    lang.dagboek.zoomTitle(lang.dagboek.regions[z.region] ?: z.region, z.view == dev.opencoach.mobile.body.BodyView.FRONT)
                } ?: lang.dagboek.scopeBody
            arg.startsWith("body") -> lang.dagboek.scopeBody
            else -> null
        }
        // food.md 4.1: the add sheet's title is `food.add.title` today and `food.add.titleDay` with the date for another day.
        "food-add" -> dev.opencoach.mobile.text.FoodText.addTitle(arg.ifEmpty { s.food.today() }, s.food.today(), lang)
        "settings-user" -> (s.admin.users.state.value as? dev.opencoach.mobile.state.LoadState.Data)?.value?.firstOrNull { it.id.toString() == arg }?.username
        // ADR 0031: a device's page is titled with its label (the web builds it: "iPhone · beginscherm").
        "settings-notifications-device" -> (s.notifications.devices.state.value as? dev.opencoach.mobile.state.LoadState.Data)?.value?.firstOrNull { it.id == arg }?.label
        "settings-coach-model" -> lang.plan[if (dev.opencoach.mobile.text.SettingsView.model((s.coach.connection.state.value as? dev.opencoach.mobile.state.LoadState.Data)?.value).linked) "model.change" else "model.connect"]
        "settings-links-mealie" -> lang.plan[if ((s.coach.integrations.state.value as? dev.opencoach.mobile.state.LoadState.Data)?.value?.mealie?.configured == true) "settings.mealieReplace" else "settings.mealieConnect"]
        else -> null
    }
}

/** The discard action sheet's "Gooi weg": POST discard for the draft plan, then both weeks are read again. */
fun DiscardPlan(planId: Long) = iosHost.stores.plan.discard(planId)

/** Calls [onChange] with whether the profile form has unsaved edits, now and whenever that changes (the sheet then cannot be dragged away). */
@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
fun ObserveFormDirty(onChange: (Boolean) -> Unit): AuthObservation = AuthObservation(
    CoroutineScope(SupervisorJob() + Dispatchers.Main).launch {
        val form = iosHost.forms.active.flatMapLatest { it?.dirty ?: flowOf(false) }
        combine(iosHost.stores.coach.dirty, form) { a, b -> a || b }.distinctUntilChanged().collect { onChange(it) }
    },
)

/** The words the SwiftUI shell shows (tab titles, sheet bar, domain switcher), in the app's language. */
fun ShellWords(): Map<String, String> {
    val lang = iosHost.settings.lang.value
    val nav = lang.dict.common.nav
    val t = lang.v3
    return mapOf(
        // Redesign R1: the five tabs (Eten = `food.title`), and the pages that left the tab bar.
        "today" to nav.today, "food" to lang.food["food.title"], "week" to lang.plan["nav.week"], "days" to nav.days, "workouts" to nav.workouts,
        "insights" to nav.insights, "journal" to nav.journal,
        "coach" to lang.plan["chat.title"],
        // R2: the toolbar trio (Coach = `coach` above, Instellingen = `settings` below) and the `+` menu's food methods.
        "foodAdd" to lang.food["food.add"], "foodPlanned" to lang.food["food.method.PLANNED"], "foodSearch" to lang.food["food.method.SEARCH"],
        "foodDescribe" to lang.food["food.method.DESCRIBE"], "foodQuick" to lang.food["food.method.QUICK"],
        // R11: the ⌘R menu item.
        "fetchNow" to lang.v4.fetchNow,
        // D23 + ADR 0024 §6: the domain switcher's accessibility label.
        "domainPicker" to lang.redesign["domain.pickerLabel"],
        // Pushed page titles (R3) that are fixed words.
        "strength" to lang.strength.title, "exercise" to lang.strength.title,
        // D81 B17: the "Er doet iets pijn" sheet.
        "spot-add" to t.spotNew,
        // R16: the Gewicht page (`weight.title`).
        "weight" to lang.plan["weight.title"],
        // R8: the regrouped settings pages.
        "settings-account" to lang.auth.account, "settings-server" to lang.settingsWords.server, "settings-garmin" to lang.v4.keyGroup,
        "settings-calendars" to lang.plan["settings.calendar"], "settings-mealie" to lang.plan["settings.mealie"],
        // The sheet's pushed pages and sheets (ADR 0021 A1): titles, form verbs and the discard action sheet.
        // ADR 0031: Instellingen › Meldingen and its pushed pages (a device page takes its label from ShellTitle).
        // ADR 0033 (D93): Instellingen › Functies.
        "settings-functions" to lang.onboarding["settings.functions"],
        "settings-retention" to lang.retention["keep.title"],
        // ADR 0034: Energie (the tab and its settings), Weergave, and the consent / medication steps.
        "energy" to lang.energy["fn.energy"], "energy-yesterday" to lang.energy["energy.yesterday"], "energy-patterns" to lang.energy["energy.patterns.title"], "energy-week" to lang.energy["energy.week.title"], "settings-energy" to lang.energy["fn.energy"], "settings-display" to lang.energy["display.title"],
        "settings-energy-consent" to lang.energy["energy.consent.title"],
        "settings-notifications" to lang.notify["notify.title"],"settings-notifications-weigh" to lang.notify["notify.type.T2"],
        "settings-notifications-device" to lang.notify["notify.devices.title"],
        "settings-coach" to lang.plan["settings.coach"], "settings-links" to lang.plan["settings.links"], "settings-setup" to lang.plan["setup.title"],
        "settings-coach-edit" to lang.plan["profile.title"], "settings-coach-fixed" to lang.plan["profile.fixedAdd"], "settings-fixed-meal" to lang.fixedMeal["fixedMeal.edit"],
        // ADR 0021 R32: the form pages of the settings sheet (a title, and the words of the bar and its dialogs).
        "settings-garmin-key" to lang.v4.keyGroup, "settings-coach-model" to lang.plan["model.connect"],
        // R34: the native model list.
        "settings-coach-model-pick" to lang.plan["model.model"], "model.loadingModels" to lang.plan["model.loadingModels"],
        "model.other" to lang.plan["model.other"], "model.fallbackNone" to lang.plan["model.fallbackNone"], "model.search" to lang.plan["model.search"],
        "settings-links-feed" to lang.plan["settings.calendarAdd"], "settings-links-device" to lang.deviceCalendar["calendar.device.pick"], "settings-links-mealie" to lang.plan["settings.mealieConnect"],
        "settings-mealie-server" to lang.plan["setup.step.MEALIE_SERVER"], "settings-password" to lang.forms["account.changeTitle"],
        "settings-security" to lang.security["security.title"],
        // ADR 0049 (#45): the two pushed pages, not forms (their buttons are in the page).
        "settings-export" to lang.ownData["export.title"], "settings-delete-account" to lang.ownData["delete.title"],
        // ADR 0049 (#47): Apparaten (a pushed page, not a form).
        "settings-devices" to lang.second["devices.title"],
        // ADR 0049 (#47): Tweede stap (a pushed page, not a form) and the words of its held back button: with the ten codes on screen the shell
        // hides the back button and the swipe and asks `secondCodesLeave` (Ik heb ze bewaard | Terug naar de codes).
        "settings-second-step" to lang.second["second.title"], "secondBack" to lang.second["second.back"],
        "secondCodesLeave" to lang.second["second.codesLeave"], "secondCodesDone" to lang.second["second.codesDone"], "secondCodesStay" to lang.second["second.codesStay"],
        "settings-users" to lang.forms["users.title"], "settings-users-add" to lang.forms["users.add.title"],
        "settings-user" to lang.forms["users.title"], "settings-user-password" to lang.forms["users.resetPassword"],
        // ADR 0032: Feedback geven: the page's title, the ⚙ long-press item, Versturen (the form's confirming item) and its spoken "Versturen…".
        "manual-workout" to lang.noGarmin["nog.workout.add"], "food-body" to lang.noGarmin["nog.body.title"],
        "settings-feedback" to lang.feedback["feedback.title"], "feedbackTitle" to lang.feedback["feedback.title"],
        "feedbackSend" to lang.feedback["feedback.send"], "feedbackSending" to lang.feedback["feedback.sending"],
        // ADR 0032 section 12.5: the screenshot bar (its primary button is `feedbackTitle`).
        "feedbackCapturePrompt" to lang.feedbackCapture["feedback.capture.prompt"], "feedbackCaptureNotNow" to lang.feedbackCapture["feedback.capture.notNow"],
        "usersAddSubmit" to lang.forms["users.add.submit"],"logOut" to lang.auth.logOut, "firstLoginTitle" to lang.forms["password.title"],
        "saving" to lang.forms["form.saving"],
        // ADR 0022 food.md 4, 6: Eten, Dagdoel and the add flow's sheet (titles are fixed words; the product name never sits in the bar).
        "food-target" to lang.food["target.title"], "food-amount" to lang.food["food.amount.title"], "food-scan" to lang.food["food.add.title"],
        "food-own" to lang.food["food.own.formTitle"], "food-recipe" to lang.food["food.amount.title"], "food-estimate" to lang.food["estimate.confirmTitle"], "food-edit" to lang.food["food.edit.title"],
        // D97: Mijn maaltijden. The log step's title is the amount step's (as the recipe step); the save form's is the verb.
        "food-meals" to lang.food["food.meals.title"], "food-meal" to lang.food["food.amount.title"], "food-meal-change" to lang.food["food.edit.title"],
        "food-meal-save" to lang.food["food.meals.save"],
        "foodDone" to lang.food["food.done"], "foodCancel" to lang.food["food.cancel"], "foodSave" to lang.food["food.save"],
        "foodBackSearch" to lang.food["food.method.SEARCH"], "foodBackDescribe" to lang.food["food.method.DESCRIBE"],
        "foodScanHint" to lang.food["food.scan.hint"], "foodScanTitle" to lang.food["food.scan"],
        "cancel" to lang.v4.cancel, "save" to lang.settingsWords.serverSave,
        "optin" to lang.plan["optin.title"], "optinConfirm" to lang.plan["optin.confirm"],
        "discardConfirm" to lang.plan["draft.discardConfirm"], "discard" to lang.plan["draft.discard"],
        "formDiscardTitle" to lang.plan["form.discardTitle"], "formDiscard" to lang.plan["form.discard"], "formKeepEditing" to lang.plan["form.keepEditing"],
        "discardNoteKeep" to lang.plan["draft.discardNote.keep"], "discardNoteNone" to lang.plan["draft.discardNote.none"],
        "settings" to nav.settings, "done" to lang.v4.done,
        "presteren" to t.domainPerforming, "herstel" to t.domainRecovery, "slaap" to t.domainSleep,
    )
}

/** ADR 0025 §7: the coach's `food:<date>` link selected the Eten tab; it shows that day (a root that is not composed yet takes it on appearing). */
fun FoodShowDay(date: String) = iosHost.stores.food.showDay(date)
