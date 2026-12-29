package dev.opencoach.mobile.ui

import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Alignment
import dev.opencoach.mobile.i18n.energy
import dev.opencoach.mobile.i18n.food
import dev.opencoach.mobile.i18n.onboarding
import dev.opencoach.mobile.i18n.plan
import dev.opencoach.mobile.ui.screens.plan.CoachChatScreen
import dev.opencoach.mobile.ui.screens.plan.PlanNav
import dev.opencoach.mobile.ui.screens.plan.PlanScreen
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.dp
import dev.opencoach.mobile.api.OpenCoachApi
import dev.opencoach.mobile.format.formatTime
import dev.opencoach.mobile.i18n.Lang
import dev.opencoach.mobile.settings.AppSettings
import dev.opencoach.mobile.state.AuthState
import dev.opencoach.mobile.state.LoadState
import dev.opencoach.mobile.ui.components.BackLabel
import dev.opencoach.mobile.ui.components.GcScaffold
import dev.opencoach.mobile.ui.components.NavItem
import dev.opencoach.mobile.ui.components.TabBarClearance
import dev.opencoach.mobile.ui.components.gcClickable
import dev.opencoach.mobile.ui.icons.GcIcons
import dev.opencoach.mobile.ui.screens.food.FoodChromeHost
import dev.opencoach.mobile.ui.screens.days.DaysScreen
import dev.opencoach.mobile.ui.screens.days.VerloopRoot
import dev.opencoach.mobile.ui.screens.days.VerloopSegment
import dev.opencoach.mobile.ui.screens.gallery.GalleryScreen
import dev.opencoach.mobile.ui.screens.insights.InsightsScreen
import dev.opencoach.mobile.ui.screens.journal.JournalScreen
import dev.opencoach.mobile.ui.screens.login.CheckingScreen
import dev.opencoach.mobile.ui.screens.login.LoginScreen
import dev.opencoach.mobile.ui.screens.settings.FirstLoginScreen
import dev.opencoach.mobile.ui.screens.settings.SettingsScreen
import dev.opencoach.mobile.ui.screens.strength.StrengthExerciseScreen
import dev.opencoach.mobile.ui.screens.strength.StrengthScreen
import dev.opencoach.mobile.ui.screens.today.TodayScreen
import dev.opencoach.mobile.ui.screens.today.WeightPage
import dev.opencoach.mobile.ui.screens.workouts.WorkoutTemplatePage
import dev.opencoach.mobile.ui.theme.Gc
import dev.opencoach.mobile.ui.theme.GcTheme
import dev.opencoach.mobile.ui.theme.PlatformA11y
import dev.opencoach.mobile.ui.theme.theme
import dev.opencoach.mobile.ui.components.Text

/**
 * The five tabs, fixed and never disabled (ADR 0024 §4.2: Vandaag · Coach · Eten · Week · Verloop; five, so the iPhone never
 * shows "Meer"; ⌘1-n follow the tabs on show). The coach is the heart of the app: its chat is the Coach tab's root, and every coach
 * door switches to it. Trainingen is a segment of Verloop. Dagboek, Wat werkt and Instellingen are never tabs: they are pushed
 * (or, Instellingen, a sheet). The keys are the shell's route keys.
 */
enum class Tab(val key: String) {
    TODAY("today"), COACH("coach"), FOOD("food"), WEEK("week"), DAYS("days"), ENERGY("energy");

    fun label(lang: Lang): String = with(lang.dict.common.nav) {
        when (this@Tab) {
            ENERGY -> lang.energy["fn.energy"]
            TODAY -> today
            COACH -> lang.plan["chat.title"]
            FOOD -> lang.food["food.title"]
            WEEK -> lang.plan["nav.week"]
            DAYS -> days
        }
    }

    val icon get() = when (this) {
        TODAY -> GcIcons.Cairn
        COACH -> GcIcons.Coach
        FOOD -> GcIcons.Food
        WEEK -> GcIcons.Days
        DAYS -> GcIcons.Trend
        ENERGY -> GcIcons.Energy
    }

    companion object {
        fun parse(key: String?): Tab? = entries.firstOrNull { it.key == key }

        /**
         * ADR 0033 section 3.3 (D93): the tabs on show, in the fixed order Vandaag · Coach · [Eten] · [Week] · Verloop. A function that is
         * off has no tab (no placeholder, no gap); Vandaag, Coach and Verloop are always there.
         */
        fun visible(active: dev.opencoach.mobile.state.ActiveFunctions, startEnergy: Boolean = false, compact: Boolean = false): List<Tab> =
            active.shellTabs(startEnergy, compact).mapNotNull { parse(it) }
    }
}

/** A page pushed from a tab under the Compose chrome: "‹ back" and its title, then the page (the SwiftUI shell draws its own bar). */
@Composable
private fun PushedPage(backLabel: String, title: String, onBack: () -> Unit, content: @Composable () -> Unit) {
    Column(Modifier.fillMaxSize()) {
        // Design pass S10: at an accessibility size the back link and the title would overlap ("‹ Va/Gewicht"): they stack.
        if (Gc.a11y.accessibilitySize) {
            Column(Modifier.fillMaxWidth().padding(horizontal = Gc.spacing.gutter)) {
                BackLabel(backLabel, onBack)
                Text(title, style = Gc.type.takeaway, color = Gc.colors.ink)
            }
            androidx.compose.foundation.layout.Box(Modifier.weight(1f)) { content() }
            return@Column
        }
        androidx.compose.foundation.layout.Box(Modifier.fillMaxWidth().heightIn(min = 52.dp).padding(horizontal = Gc.spacing.gutter)) {
            BackLabel(backLabel, onBack, Modifier.align(Alignment.CenterStart))
            Text(title, style = Gc.type.takeaway, color = Gc.colors.ink, modifier = Modifier.align(Alignment.Center))
        }
        androidx.compose.foundation.layout.Box(Modifier.weight(1f)) { content() }
    }
}

/** What the content area shows: a tab, Settings, or the component gallery (a debug start tab for screenshots). */
private enum class Overlay { NONE, SETTINGS, GALLERY }

/**
 * The app: the adaptive shell by window width (≥ 700 pt = regular: sidebar, two columns), the five tabs, and Settings
 * (a corner button on iPhone, a sidebar item on iPad). First run (no server address saved) opens Settings.
 */
@Composable
fun App(
    settings: AppSettings,
    /** How a server address becomes an API client; the JVM snapshot harness passes one backed by fixtures. */
    apiFor: ((String) -> OpenCoachApi)? = null,
    darkOverride: Boolean? = null,
    a11yOverride: PlatformA11y? = null,
    /** The state outside the composition (D19); tests may leave it out and get one bound to this composition. */
    host: AppHost? = null,
    /** The date "today" means to the week screens; null = the device's. The JVM snapshots pin it. */
    todayDate: (() -> String)? = null,
    /** The clock of the add flow's slot default (minutes since midnight); the JVM snapshots pin it. */
    minuteOfDay: (() -> Int)? = null,
    /** Tests only: receives the app's door function (`openKey`), to use a door no screen offers from where the test stands. */
    doors: ((String) -> Unit) -> Unit = {},
    /** The JVM snapshots: "Grote letters en veel contrast" without a `GET /api/display` answer; null = the person's setting (ADR 0034 section 1.5). */
    largeTextOverride: Boolean? = null,
) {
    val scope = rememberCoroutineScope()
    val h = host ?: remember(settings) { AppHost(settings, apiFor, scope, todayDate = todayDate, minuteOfDay = minuteOfDay) }
    val lang by settings.lang.collectAsState()
    val serverUrl by settings.serverUrl.collectAsState()
    // A new server address gets new stores: nothing from the old server is shown against the new one.
    val generation by h.auth.generation.collectAsState()
    val authState by h.auth.state.collectAsState()
    val stores = remember(serverUrl, generation) { h.stores }
    /** ADR 0022 + redesign R1: Eten is a tab; `food[:<date>]`, Dagdoel, the add flow and the entry editor are its pages under the Compose chrome. */
    val startFood = settings.initialDetail?.takeIf { it.startsWith("food") && (settings.initialTab == "today" || settings.initialTab == "food") }
    var tab by rememberSaveable {
        mutableStateOf(
            when {
                startFood != null || settings.initialTab == "food" -> Tab.FOOD
                // ADR 0024 §4.4: Dagboek is Verloop's third segment (`PageHolders` starts it on that segment).
                settings.initialTab == "workouts" || settings.initialTab == "journal" || settings.initialTab == "body" -> Tab.DAYS
                else -> Tab.parse(settings.initialTab) ?: Tab.TODAY
            },
        )
    }
    /** A Dagboek page pushed on top of Verloop's Dagboek (a zoomed body region, `journal:body:<region>`); under the Compose chrome a state of the content area. */
    var journalOpen by rememberSaveable { mutableStateOf(false) }
    var journalArg by rememberSaveable { mutableStateOf("") }
    /** The Verloop day whose v2 details are open (null = the Verloop root). */
    var verloopDay by rememberSaveable { mutableStateOf<String?>(null) }
    /** Kracht under the Compose chrome: null = the Verloop root, "" = the Kracht page, else an exercise key (the SwiftUI shell pushes instead). */
    var strengthSub by rememberSaveable { mutableStateOf<String?>(null) }
    /** A Vandaag sub-page opened from elsewhere (Kracht's "Voor je lichaam" opens a spot page); null = the start argument. */
    var todayDetail by rememberSaveable { mutableStateOf<String?>(null) }
    /** Wat werkt is a pushed page (D33); under the Compose chrome it is a state of the content area. The coach chat is the Coach tab (ADR 0024 §4.2). */
    var insightsOpen by rememberSaveable { mutableStateOf(settings.initialTab == "insights") }
    val insightOpen = rememberSaveable { mutableStateOf(settings.initialDetail?.takeIf { settings.initialTab == "insights" }) }
    LaunchedEffect(insightsOpen) { if (!insightsOpen) insightOpen.value = null }
    /** Redesign R16: the Gewicht page, pushed from Vandaag's readout (start tab `weight` for the snapshots). */
    var weightOpen by rememberSaveable { mutableStateOf(settings.initialTab == "weight") }
    /** ADR 0033 D92: the manual workout sheet (`manual-workout:<new|plan|id>`) and the startdoel form (`food-body`); under the Compose chrome pages of the content area. */
    var manualOpen by rememberSaveable {
        mutableStateOf(
            when (settings.initialTab) {
                "manual-workout" -> "manual-workout:${settings.initialDetail ?: "new"}"
                "food-body" -> "food-body"
                else -> null
            },
        )
    }
    /** D81 B17: the "Er doet iets pijn" sheet over Vandaag (`spot-add`; start tab `spot-add` for the snapshots); under the Compose chrome a page. */
    var spotAddOpen by rememberSaveable { mutableStateOf(settings.initialTab == "spot-add") }
    /** ADR 0026: the workout page of the person's own workout (`workout-template:<id>`), a pushed page; under the Compose chrome a state of the content area. */
    var templateOpen by rememberSaveable {
        mutableStateOf(settings.initialDetail?.takeIf { settings.initialTab != "settings" && it.startsWith("workout-template:") }?.substringAfter(':')?.toLongOrNull())
    }
    /** D82: the spot page pushed by the door `spot:<part>` over the current tab (the workout detail's due-spot rows); null = none. Back clears it. */
    var spotOpen by rememberSaveable { mutableStateOf<String?>(null) }
    /** An exercise opened from that spot page ("id|part"); Back returns to the spot page. */
    var spotExercise by rememberSaveable { mutableStateOf<String?>(null) }
    /** The page of the Eten tab: `food[:<date>]` (the day page, its root), `food-target`, `food-add:<date>`, `food-edit:<id>`. */
    var foodPage by rememberSaveable { mutableStateOf(startFood ?: "food") }
    /** The settings page to open at once: "coach" or "links" (the Week doors). */
    var settingsStart by rememberSaveable { mutableStateOf(settings.initialDetail?.takeIf { settings.initialTab == "settings" } ?: "") }
    var overlay by rememberSaveable {
        mutableStateOf(
            when {
                // ADR 0044 D10: an empty server address is the login screen's job now (not a Settings overlay behind it).
                settings.initialTab == "settings" -> Overlay.SETTINGS
                settings.initialTab == "gallery" -> Overlay.GALLERY
                else -> Overlay.NONE
            },
        )
    }
    val home by stores.today.home.state.collectAsState()
    // The sidebar's "Gesynchroniseerd om" comes from the home: load it once even when the app starts on another
    // screen (Verloop, Dagboek, Instellingen), so the line is never missing on iPad. Today reloads it on its own.
    // Only while the app runs: no data call on the login, checking or must-change screens (ADR 0019 U9).
    LaunchedEffect(stores, authState) {
        if (authState is AuthState.Ready && stores.today.home.state.value is LoadState.Loading) stores.today.home.reload()
    }
    // ADR 0033 section 3.3: the visible tabs. The last answer stays while a re-read runs (never a flash of a missing tab), all on after a failure.
    val active by stores.functions.active.collectAsState()
    // ADR 0034 sections 1.2 and 1.5: Energie is the first tab when it is the start screen; on a phone-width window with all three of Energie,
    // Eten and Week on, Week leaves the bar (it is reached from Vandaag's Gepland row, as a pushed page). The width is known inside the layout.
    val display by stores.display.view.collectAsState()
    // The window's width is known before the first composition of the tabs, so no frame computes the compact list for a wide window (that would
    // reset a Week tab to Vandaag). Width 0 = not known yet: nothing is reset until it is.
    val windowWidth = with(LocalDensity.current) { LocalWindowInfo.current.containerSize.width.toDp() }
    val widthKnown = windowWidth > 0.dp
    val wide = windowWidth >= 700.dp
    val visibleTabs = Tab.visible(active, startEnergy = display.startsOnEnergy && active.energy, compact = !wide)
    var weekPushed by rememberSaveable { mutableStateOf(false) }
    // ADR 0034 E11b: a page pushed on the Energie tab: "yesterday:<date>" or "patterns" (the SwiftUI shell uses its own stack).
    var energyPage by rememberSaveable { mutableStateOf(settings.initialDetail?.takeIf { settings.initialTab == "energy" && (it == "patterns" || it == "week" || it.startsWith("yesterday:")) }) }
    // The display setting is read once the app runs (no call on the login screens); the launch tab comes with that first answer.
    LaunchedEffect(stores, authState) { if (authState is AuthState.Ready) stores.display.read() }
    val launch by stores.display.launchTab.collectAsState()
    LaunchedEffect(launch, Tab.ENERGY in visibleTabs) {
        if (launch == "energy" && Tab.ENERGY in visibleTabs) {
            if (tab == Tab.TODAY && overlay == Overlay.NONE) tab = Tab.ENERGY
            stores.display.takeLaunchTab()
        }
    }
    // The shell re-reads the switches when the app comes up (the foreground and every write do the same).
    LaunchedEffect(stores, authState) { if (authState is AuthState.Ready) stores.functions.onForeground() }
    // ADR 0033 section 2 (O5): the flow is read at start (after the session and the password gate); `show: true` replaces the content with the
    // flow. Any answer that is not a 200 is "no flow". The SwiftUI shell does the same through AppForeground.
    LaunchedEffect(stores, authState) { if (authState is AuthState.Ready) stores.onboarding.read() }
    val onboardingShow by stores.onboarding.show.collectAsState()
    var onboardingWasShown by remember(stores) { mutableStateOf(false) }
    val synced = (home as? LoadState.Data)?.value?.lastSyncedAt?.let { lang.dict.v2.syncedAt(formatTime(it)) }
    // Week polls its draft only while it is on screen (ADR 0021 section 9) and reads again each time it appears.
    val weekVisible = authState is AuthState.Ready && (tab == Tab.WEEK || weekPushed) && overlay == Overlay.NONE && !insightsOpen && !journalOpen && !weightOpen
    LaunchedEffect(stores, weekVisible) {
        stores.plan.setVisible(weekVisible)
        if (weekVisible) {
            stores.plan.newVisit()
            stores.plan.reload()
        }
    }
    // The function of the current tab went off (in the settings sheet, or by a re-read): Vandaag is selected, as the sheet closes (never while it is up).
    // E59: the same step drops every pushed page whose function is off (Gewicht, the startdoel form; Eten's pages go with the Eten tab).
    val functionsKnown by stores.functions.known.collectAsState()
    LaunchedEffect(tab, visibleTabs, overlay, active, widthKnown, functionsKnown) {
        if (overlay == Overlay.SETTINGS || !widthKnown) return@LaunchedEffect
        // Energie is off until the switches are read (ALL_ON has it off): a start on that tab waits for the first answer instead of falling to Vandaag.
        if (tab == Tab.ENERGY && stores.functions.known.value == null && authState is AuthState.Ready) return@LaunchedEffect
        if (tab !in visibleTabs) {
            tab = Tab.TODAY
            weekPushed = false
            verloopDay = null; strengthSub = null; todayDetail = null; insightsOpen = false; journalOpen = false; weightOpen = false; templateOpen = null; foodPage = "food"; spotAddOpen = false; spotOpen = null; spotExercise = null; manualOpen = null
        } else {
            if (weightOpen && active.hides("weight")) weightOpen = false
            if (active.hides(foodPage)) foodPage = "food"
            if (manualOpen?.let { active.hides(it) } == true) manualOpen = null
        }
    }
    val shownTab = if (tab in visibleTabs) tab else Tab.TODAY
    // #145: the person has left the settings (the Compose chrome's; the native sheet says it in `settingsClosed`).
    LaunchedEffect(overlay) { if (overlay != Overlay.SETTINGS) dev.opencoach.mobile.ui.screens.settings.SavedFocus.drop() }
    // ADR 0034 section 11.2: the Energie poll runs only while that screen is on show (the same rule the SwiftUI shell hands over as a flag).
    val energyOnShow = authState is AuthState.Ready && shownTab == Tab.ENERGY && overlay == Overlay.NONE &&
        !insightsOpen && !journalOpen && !weightOpen && !weekPushed
    val energyVisible = energyOnShow && energyPage == null
    LaunchedEffect(stores, energyVisible) { stores.energyDay.setVisible(energyVisible) }
    // "Gisteren" is on show on the same terms (a tab change, a sheet or the settings over it hide it: its question's line and its undo go)
    val yesterdayVisible = energyOnShow && energyPage?.startsWith("yesterday:") == true
    val openSettingsPage: (String) -> Unit = { page -> settingsStart = page; overlay = Overlay.SETTINGS }
    /**
     * The doors: a tab key, a pushed page ("insights", "strength", "journal", "weight"), "coach[:focus]" (the Coach tab; "focus" also
     * focuses its composer), "week[:next]" (the draft door), "workout:<id>" / "workouts" (Verloop › Trainingen), "food-edit:<id>",
     * "food-add:<date>" or "settings:<page>" (the Compose chrome has no native stack: it switches).
     */
    fun openKey(door: String) {
        // ADR 0033 section 3.3 "Hidden routes": a door to a function that is off opens Vandaag, no page.
        val token = if (stores.functions.active.value.hides(door)) Tab.TODAY.key else door
        overlay = Overlay.NONE
        val arg = token.substringAfter(':', "")
        // The spot page of a door lies over the tab; any other door leaves it, or it would cover the page that door opens.
        if (token.substringBefore(':') != "spot") { spotOpen = null; spotExercise = null }
        when (val key = token.substringBefore(':')) {
            "strength" -> { tab = Tab.DAYS; verloopDay = null; strengthSub = ""; h.pages.verloop.segment = VerloopSegment.WORKOUTS }
            "insights" -> insightsOpen = true
            "coach" -> {
                tab = Tab.COACH; insightsOpen = false; journalOpen = false; weightOpen = false; templateOpen = null
                if (arg == "focus") h.pages.chatFocus.value = true
                // ADR 0024 §4.3: "Vertel het de coach" also asks the chat store for the check-in turn.
                if (token == dev.opencoach.mobile.ui.screens.today.COACH_CHECKIN) stores.chat.openCheckin()
            }
            // ADR 0024 §4.4: every door that pushed Dagboek selects Verloop › Dagboek; a body region is a page on top of it.
            "journal" ->
                if (dev.opencoach.mobile.ui.screens.days.VerloopHolder.isDagboekRoot(arg)) {
                    tab = Tab.DAYS; verloopDay = null; strengthSub = null; insightsOpen = false; weightOpen = false; journalOpen = false; templateOpen = null
                    h.pages.verloop.showDagboek(arg)
                } else { journalArg = arg; journalOpen = true; insightsOpen = false }
            "weight" -> weightOpen = true
            "spot-add" -> spotAddOpen = true
            "manual-workout", "food-body" -> manualOpen = token
            "workout-template" -> arg.toLongOrNull()?.let { templateOpen = it }
            // D82 (notifications.md 3.1): the same page Vandaag opens, over the current tab; Back returns to where the door was tapped.
            "spot" -> if (arg.isNotEmpty()) { spotOpen = arg; spotExercise = null }
            "food" -> { tab = Tab.FOOD; foodPage = "food"; weightOpen = false }
            "food-day" -> { stores.food.showDay(arg); tab = Tab.FOOD; foodPage = "food"; weightOpen = false }
            "food-edit", "food-add", "food-target" -> { tab = Tab.FOOD; foodPage = token; weightOpen = false }
            "workout" -> arg.toLongOrNull()?.let { id -> stores.workouts.open(id); tab = Tab.DAYS; verloopDay = null; strengthSub = null; h.pages.verloop.segment = VerloopSegment.WORKOUTS }
            "workouts" -> { tab = Tab.DAYS; verloopDay = null; strengthSub = null; h.pages.verloop.segment = VerloopSegment.WORKOUTS }
            "settings" -> openSettingsPage(arg)
            // ADR 0034 E11b: Gisteren and the patterns page are pages pushed on the Energie tab.
            "energy-yesterday" -> { tab = Tab.ENERGY; energyPage = "yesterday:$arg"; weekPushed = false; insightsOpen = false; journalOpen = false; weightOpen = false }
            "energy-patterns" -> { tab = Tab.ENERGY; energyPage = "patterns"; weekPushed = false; insightsOpen = false; journalOpen = false; weightOpen = false }
            "energy-week" -> { tab = Tab.ENERGY; energyPage = "week"; weekPushed = false; insightsOpen = false; journalOpen = false; weightOpen = false }
            // ADR 0034 section 1.2: Week is not in the bar when Energie makes six tabs: the door pushes it over the current tab.
            "week" -> if (Tab.WEEK !in visibleTabs) { weekPushed = true; insightsOpen = false; journalOpen = false; weightOpen = false } else { tab = Tab.WEEK; weekPushed = false; insightsOpen = false; journalOpen = false; weightOpen = false }
            else -> Tab.parse(key)?.let { tab = it; weekPushed = false; energyPage = null; insightsOpen = false; journalOpen = false; weightOpen = false }
        }
    }

    // One door per Today store: a new object each recomposition would restart the effect that reads the status under the workout.
    val openKeyNow = rememberUpdatedState(::openKey)
    val spotDoor = remember(stores.today) { SpotDoor(stores.today) { part -> openKeyNow.value("spot:$part") } }
    LaunchedEffect(Unit) { doors { token -> openKeyNow.value(token) } }
    // The flow closed (Later, Kennismaken, Naar Vandaag, a read that says no flow): Vandaag, or the Coach tab after "Kennismaken", once.
    LaunchedEffect(onboardingShow) {
        if (onboardingShow) onboardingWasShown = true
        else if (onboardingWasShown) {
            onboardingWasShown = false
            if (stores.onboarding.takeLanding() == dev.opencoach.mobile.state.Landing.COACH) openKeyNow.value("coach") else openKeyNow.value("today")
        }
    }
    val sheetCount = remember { mutableStateOf(0) }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        // The same width the tab list was computed from: one source, so the bar and the layout never disagree.
        val regular = wide
        GcTheme(regular = regular, darkOverride = darkOverride, a11yOverride = a11yOverride, largeText = largeTextOverride ?: display.largeText, mode = display.effectiveMode, accent = display.effectiveAccent.theme()) {
            CompositionLocalProvider(
                LocalLang provides lang,
                dev.opencoach.mobile.ui.screens.login.LocalAuthIntro provides h.authIntro,
                LocalRegular provides regular,
                LocalInitialScroll provides settings.initialScroll,
                LocalInitialDetail provides (todayDetail ?: settings.initialDetail),
                LocalBottomClearance provides if (regular) 0.dp else TabBarClearance,
                LocalSheetCount provides sheetCount,
                LocalSpotDoor provides spotDoor,
                LocalNoGarmin provides remember(stores) { NoGarminEnv(stores.functions, stores.manual) { r, a -> openKeyNow.value(if (a.isEmpty()) r else "$r:$a") } },
            ) {
                val d = lang.dict
                // ADR 0018: a server with logins and no accepted session shows the login screen instead of the app.
                if (authState is AuthState.LoginRequired) LoginScreen(h.auth, settings)
                else if (authState is AuthState.PasswordChangeRequired) FirstLoginScreen(h.auth, stores.api)
                else if (authState is AuthState.Checking || authState is AuthState.Unreachable || authState is AuthState.ServerTooOld) CheckingScreen(h.auth, settings)
                else if (onboardingShow) dev.opencoach.mobile.ui.screens.onboarding.OnboardingChrome(stores)
                else GcScaffold(
                    regular = regular,
                    rail = overlay == Overlay.NONE && shownTab == Tab.DAYS && (verloopDay != null || h.pages.verloop.segment == VerloopSegment.WORKOUTS),
                    items = visibleTabs.map { NavItem(it.key, it.label(lang), it.icon, if (it == Tab.TODAY) GcIcons.CairnFilled else it.icon) },
                    // Wat werkt and Dagboek are pages pushed from Vandaag: the Vandaag item stays highlighted.
                    selected = if (insightsOpen) Tab.TODAY.key else if (journalOpen) Tab.DAYS.key else shownTab.key,
                    onSelect = { key ->
                        Tab.parse(key)?.let { tab = it }
                        weekPushed = false; energyPage = null
                        overlay = Overlay.NONE; verloopDay = null; strengthSub = null; todayDetail = null; insightsOpen = false; journalOpen = false; weightOpen = false; templateOpen = null; foodPage = "food"; spotAddOpen = false; spotOpen = null; spotExercise = null; manualOpen = null
                    },
                    settings = NavItem("settings", d.common.nav.settings, GcIcons.Settings),
                    settingsSelected = overlay == Overlay.SETTINGS,
                    onSettings = { settingsStart = ""; overlay = Overlay.SETTINGS },
                    syncLine = synced,
                    tabBarHidden = sheetCount.value > 0,
                ) {
                    when (overlay) {
                        // v4 D21: Settings is a sheet (title centre, Klaar top-trailing).
                        Overlay.SETTINGS -> SettingsScreen(settings, stores.sync, stores.api, onDone = { overlay = Overlay.NONE }, auth = h.auth, coach = stores.coach, plan = stores.plan, garmin = stores.garmin, admin = stores.admin, start = settingsStart, app = stores, onOpenKey = ::openKey)
                        Overlay.GALLERY -> GalleryScreen()
                        Overlay.NONE -> if (manualOpen != null) {
                            val token = manualOpen.orEmpty()
                            // A13: the one env this chrome provides (LocalNoGarmin above), not a second one.
                            val env = LocalNoGarmin.current ?: remember(stores) { NoGarminEnv(stores.functions, stores.manual) { r, a -> openKeyNow.value(if (a.isEmpty()) r else "$r:$a") } }
                            if (token.startsWith("food-body")) dev.opencoach.mobile.ui.screens.food.BodyFormPage(env, onBack = { manualOpen = null })
                            else dev.opencoach.mobile.ui.screens.workouts.ManualWorkoutPage(env, token.substringAfter(':', "new"), onBack = { manualOpen = null })
                        } else if (templateOpen != null) {
                            val id = templateOpen ?: 0L
                            WorkoutTemplatePage(
                                id, stores.builder, stores.plan, stores.body, stores.chat,
                                onAskCoach = { templateOpen = null; openKey("coach:focus") }, onBack = { templateOpen = null },
                            )
                        } else if (spotOpen != null) {
                            val part = spotOpen.orEmpty()
                            val ex = spotExercise
                            if (ex != null) dev.opencoach.mobile.ui.screens.coach.ExerciseScreen(stores.body, ex) { spotExercise = null }
                            else dev.opencoach.mobile.ui.screens.journal.SpotPage(
                                stores.today, part, onBack = { spotOpen = null }, body = stores.body,
                                onOpenExercise = { id, p -> spotExercise = "$id|$p" },
                                onOpenStrength = { spotOpen = null; openKey("strength") },
                                // Back returns to the workout it was opened from (Verloop › Trainingen).
                                backLabel = lang.dict.common.nav.workouts,
                            )
                        } else if (spotAddOpen) {
                            dev.opencoach.mobile.ui.screens.journal.SpotAddPage(stores.bodyLog, onBack = { spotAddOpen = false })
                        } else if (weekPushed) {
                            PushedPage(Tab.TODAY.label(lang), lang.plan["nav.week"], onBack = { weekPushed = false }) {
                                PlanScreen(
                                    stores.plan, stores.coach,
                                    PlanNav(
                                        openCoach = { openKey("coach") }, openSettings = openSettingsPage, openStrength = { openKey("strength") },
                                        openWorkout = { id -> openKey("workout:$id") }, openTemplate = { id -> openKey("workout-template:$id") },
                                    ),
                                    onSettings = null,
                                )
                            }
                        } else if (weightOpen) {
                            PushedPage(Tab.TODAY.label(lang), lang.plan["weight.title"], onBack = { weightOpen = false }) {
                                WeightPage(stores.plan, stores.food, stores.coach, onOpen = ::openKey)
                            }
                        } else if (insightsOpen) {
                            // One bar with one title and one back link (14f): from a card's evidence it goes to Wat werkt, from there to Vandaag.
                            PushedPage(
                                if (insightOpen.value != null) d.common.nav.insights else Tab.TODAY.label(lang), d.common.nav.insights,
                                onBack = { if (insightOpen.value != null) insightOpen.value = null else insightsOpen = false },
                            ) {
                                InsightsScreen(stores.insights, stores.today, onSettings = { overlay = Overlay.SETTINGS }, opened = insightOpen)
                            }
                        } else if (journalOpen) {
                            JournalScreen(
                                stores.journal, stores.api, journalArg.startsWith("body"), { overlay = Overlay.SETTINGS }, ::openKey, h.pages.dagboek, h.pages.body,
                                bodyArg = if (journalArg == "body") "" else journalArg.removePrefix("body:").takeIf { journalArg.startsWith("body:") },
                            )
                        } else when (shownTab) {
                            Tab.TODAY -> TodayScreen(
                                stores.today,
                                settings.jargon,
                                prefs = settings.today,
                                onSettings = { overlay = Overlay.SETTINGS },
                                onOpen = ::openKey,
                                regular = regular,
                                strength = stores.strength,
                                body = stores.body,
                                plan = stores.plan,
                                food = stores.food,
                                foodAdd = stores.foodAdd,
                                garmin = stores.garmin,
                                coach = stores.coach,
                                functions = stores.functions,
                                firstSync = stores.firstSync,
                            )
                            // ADR 0024 §4.2: the chat is the Coach tab's root (title only, no back).
                            Tab.COACH -> CoachChatScreen(stores.chat, stores.plan, stores.coach, onBack = null, onOpenSettings = openSettingsPage, focusRequest = h.pages.chatFocus)
                            // The day page is the tab's root: "back" from it stays on it.
                            Tab.FOOD -> FoodChromeHost(foodPage, stores, { foodPage = it ?: "food" }, openSettingsPage)
                            Tab.WEEK -> PlanScreen(
                                stores.plan, stores.coach,
                                PlanNav(
                                    openCoach = { openKey("coach") },
                                    openSettings = openSettingsPage,
                                    openStrength = { openKey("strength") },
                                    openWorkout = { id -> openKey("workout:$id") },
                                    openTemplate = { id -> openKey("workout-template:$id") },
                                ),
                                onSettings = if (regular) null else ({ settingsStart = ""; overlay = Overlay.SETTINGS }),
                            )
                            // ADR 0034 E11b: the Energie day; Gisteren and the patterns page are pushed over it.
                            Tab.ENERGY -> {
                                val page = energyPage
                                if (page != null && page.startsWith("yesterday:")) {
                                    val date = page.removePrefix("yesterday:")
                                    PushedPage(Tab.ENERGY.label(lang), lang.energy["energy.yesterday"], onBack = { energyPage = null }) {
                                        val yesterdayStore = remember(stores, date) { stores.energyDayOf(date) }
                                        dev.opencoach.mobile.ui.screens.energy.EnergyDayScreen(yesterdayStore, stores.energy, yesterdayVisible, ::openKey, yesterday = true)
                                    }
                                } else if (page == "patterns") {
                                    PushedPage(Tab.ENERGY.label(lang), lang.energy["energy.patterns.title"], onBack = { energyPage = null }) {
                                        dev.opencoach.mobile.ui.screens.energy.EnergyPatternsScreen(stores.energyPatterns, stores.energy, ::openKey)
                                    }
                                } else if (page == "week") {
                                    PushedPage(Tab.ENERGY.label(lang), lang.energy["energy.week.title"], onBack = { energyPage = null }) {
                                        dev.opencoach.mobile.ui.screens.energy.EnergyWeekScreen(stores.energyWeek, stores.energy, ::openKey, onShow = energyOnShow)
                                    }
                                } else dev.opencoach.mobile.ui.screens.energy.EnergyDayScreen(stores.energyDay, stores.energy, energyVisible, ::openKey, startSheet = dev.opencoach.mobile.ui.screens.energy.EnergyStart.sheet, startFlow = dev.opencoach.mobile.ui.screens.energy.EnergyStart.flow)
                            }
                            Tab.DAYS -> when (val day = verloopDay) {
                                null -> when (val sub = strengthSub) {
                                null -> VerloopRoot(
                                    h.pages.verloop, stores.today, stores.workouts, h.pages.workouts, stores.strength, stores.api, regular,
                                    onSettings = { overlay = Overlay.SETTINGS }, onOpenDay = { verloopDay = it }, onOpenInsights = { openKey("insights") },
                                    onOpenStrength = { strengthSub = "" },
                                    journal = stores.journal, dagboek = h.pages.dagboek, body = h.pages.body, onOpen = ::openKey,
                                )
                                "" -> StrengthScreen(
                                    stores.strength,
                                    onOpenExercise = { strengthSub = it },
                                    onBack = { strengthSub = null },
                                    body = stores.body,
                                    // Compose chrome: Vandaag opens on that spot (the SwiftUI shell pushes the page instead).
                                    onOpenSpot = { part -> todayDetail = "heal:$part"; strengthSub = null; tab = Tab.TODAY },
                                )
                                else -> StrengthExerciseScreen(stores.strength, sub, onBack = { strengthSub = "" })
                                }
                                else -> DaysScreen(stores.api, day, onBack = { verloopDay = null }, browser = h.pages.days)
                            }
                        }
                    }
                }
            }
        }
    }
}
