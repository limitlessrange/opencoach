package dev.opencoach.mobile.ui

import dev.opencoach.mobile.api.OpenCoachApi
import dev.opencoach.mobile.auth.InMemoryTokenStore
import dev.opencoach.mobile.auth.TokenStore
import dev.opencoach.mobile.format.deviceMinuteOfDay
import dev.opencoach.mobile.format.deviceToday
import dev.opencoach.mobile.settings.AppSettings
import dev.opencoach.mobile.ui.screens.login.AuthIntro
import dev.opencoach.mobile.state.AppStores
import dev.opencoach.mobile.state.AuthState
import dev.opencoach.mobile.state.AuthStore
import dev.opencoach.mobile.ui.screens.days.VerloopHolder
import dev.opencoach.mobile.ui.screens.days.VerloopSegment
import dev.opencoach.mobile.state.ActiveFunctions
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map

/**
 * The app's state outside any composition (design v4 D19: "move AppStores out of the composition first"). One host per
 * process; every screen reads [stores], so state survives tab switches, pushes and a recreated composition. A new server
 * address or a new login gets new stores: nothing from the old server is shown against the new one.
 */
class AppHost(
    val settings: AppSettings,
    /** How a server address becomes an API client; the JVM snapshot harness passes one backed by fixtures. Null = the real one with the session token. */
    apiFor: ((String) -> OpenCoachApi)? = null,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main),
    /** The session token (Keychain on iOS); the same instance [settings] clears when the server address changes. */
    val tokens: TokenStore = InMemoryTokenStore(),
    /** The first auth state; snapshots start in a login state. Null = by the rule below. */
    initialAuth: AuthState? = null,
    /** The date "today" means to the week screens; null = the device's. The JVM snapshots pin it. */
    private val todayDate: (() -> String)? = null,
    /** The clock of the slot default in the add flow (minutes since midnight); the JVM snapshots pin it. Null = the device's. */
    private val minuteOfDay: (() -> Int)? = null,
    /** The client of a notification cleanup (a DELETE with the server and login something began with); a test records what it was asked for. Null = by [apiFor]. */
    pushApiWith: ((server: String, token: String?) -> OpenCoachApi)? = null,
) {
    /** The barcode scanner of the platform (ADR 0022): the iOS shell sets its VisionKit scanner here; there is none on the JVM. */
    val scanner = dev.opencoach.mobile.scan.ScannerSlot()

    /** The camera and the photo library of the platform (ADR 0029): the iOS shell sets its pickers here; there is none on the JVM. */
    val photos = dev.opencoach.mobile.photo.PhotoPickerSlot()

    /** The phone's calendars (ADR 0023): the iOS shell sets its EventKit bridge here; the JVM harness may set a fake; none by default. */
    val deviceCalendars = dev.opencoach.mobile.calendar.DeviceCalendarsSlot()

    /** The phone's notification services (ADR 0050): the iOS shell sets its bridge here; the JVM harness may set a fake; none by default ("not in this build"). */
    val devicePush = dev.opencoach.mobile.push.DevicePushSlot()

    /** What the app remembers about notifications on this phone (ADR 0050 A2): "on", this phone's row id, the Apple token; never the keys. */
    val pushMemory = dev.opencoach.mobile.push.PushMemory(settings.keyValues)

    /** ADR 0050 A4: the one way out, run by logout, logout everywhere, account deleted, a rejected login and another server. A harness with its own API answers the DELETE through it. */
    val pushLeaver = dev.opencoach.mobile.push.PushLeaver(
        scope, devicePush, pushMemory,
        pushApiWith ?: if (apiFor == null) dev.opencoach.mobile.push.PushLeaver.Companion::apiWithLogin else { server, _ -> apiFor(server) },
        // The harness's own client is shared, not ours to close.
        closeAfter = apiFor == null || pushApiWith != null,
    )

    private val build: (String) -> OpenCoachApi =
        apiFor ?: { OpenCoachApi(it, tokens = tokens, onUnauthenticated = { auth.onUnauthenticated() }, onPasswordChangeRequired = { auth.onPasswordChangeRequired() }) }

    /** Login and session (ADR 0018). Starts in `Checking` (`Ready` when a harness supplies its own API); the shell calls [AuthStore.start]. */
    val auth: AuthStore = AuthStore(
        scope, settings, tokens, build, initial = initialAuth ?: if (apiFor == null) AuthState.Checking else AuthState.Ready,
        push = pushLeaver,
    )

    init {
        // ADR 0050 A4: another server address is a way out too; the old address and the old login are handed over before the token goes.
        settings.onLeavingServer = { url, token -> if (url.isNotEmpty()) pushLeaver.leaveInBackground(url, token) }
    }

    /**
     * The login's entry animation of this app launch (docs/design/brand/login.md): its start time lives here, above the checking and the login
     * screens (the iOS shell shows them as two separate compositions), so the second one continues the intro instead of starting or skipping it.
     */
    val authIntro = AuthIntro()

    /** The settings form on screen, for the SwiftUI bar's Annuleren / Opslaan (ADR 0021 R32). */
    val forms = dev.opencoach.mobile.state.FormRegistry()

    /** What the native `confirmationDialog` runs when its destructive button is pressed (set by the page that asked). */
    var pendingConfirm: (() -> Unit)? = null

    private var url: String? = null
    private var generation: Int = -1
    private var current: AppStores? = null

    /** The stores for the current server address. */
    val stores: AppStores
        get() {
            val now = settings.serverUrl.value
            val gen = auth.generation.value
            val existing = current
            if (existing != null && url == now && generation == gen) return existing
            // (v5 §13.5: the old stores' check-in queue sees its `sessionAlive` turn false and sends nothing that waits.)
            // D98 section 8: a save of "Ik heb alles ingevuld" that is still on its way lands nowhere once the session or the server is another one.
            existing?.food?.endLog()
            // ADR 0050 A2: an attempt of the old stores never writes into the new ones.
            existing?.push?.stop()
            existing?.api?.close()
            // #145: a focus wished before a logout or another server is not this session's.
            if (existing != null) dev.opencoach.mobile.ui.screens.settings.SavedFocus.drop()
            return AppStores(
                scope, build(now), todayDate ?: ::deviceToday, { settings.lang.value.code }, scanner, minuteOfDay ?: ::deviceMinuteOfDay,
                deviceCalendars = deviceCalendars, prefs = settings.keyValues, photos = photos,
                // ADR 0050 A4: an attempt and the start check keep the server and the login of the moment they begin, and clean up with those.
                pushEnv = dev.opencoach.mobile.state.PushEnv(
                    devicePush, pushMemory, pushLeaver, demo = { auth.demoServer.value },
                    server = { settings.serverUrl.value }, token = { tokens.get() },
                    demoKnown = { auth.demoKnown.value }, readDemo = { auth.readDemo() },
                ),
                // ADR 0023: the source belongs to the user logged in on this server, not to the server.
                deviceScope = { auth.identity()?.let { who -> "$now|$who" } },
                // v5 §13.5: "still the session the queue was made in", not "is the user's name known" (a launch on a bad line has none).
                sessionAlive = { auth.generation.value == gen && settings.serverUrl.value == now },
                server = now,
            ).also { current = it; url = now; generation = gen }
        }

    /**
     * Settings or a contextual form sheet closed (the shell's `SettingsClosed` / `FormSheetSaved`): what they changed is read again
     * (the chat, Week, the coach pages) and the result lines go, except, after a successful form save ([keepCoachNotice]), the coach's
     * "Opgeslagen." for the page under the sheet (ADR 0024 §4.1).
     */
    fun settingsClosed(keepCoachNotice: Boolean) {
        // #145: the person has left the settings; no row under the sheet takes a focus wish.
        dev.opencoach.mobile.ui.screens.settings.SavedFocus.drop()
        val s = stores
        // R35: a Taalmodel form still held (the sheet was dragged away while the list was pushed) ends here, its key with it.
        s.coach.releaseModelForm()
        s.garmin.clearNotice()
        s.admin.note(null)
        if (!keepCoachNotice) s.coach.clearNotice()
        s.coach.reload()
        s.chat.clearDisabled()
        s.plan.reload()
        // What the settings changed that the other tabs read (the Eten target, Kracht, the setup steps): read again, hard.
        s.profileChanged()
    }

    /**
     * ADR 0033 E58/B11/A1: the switches of the CURRENT stores, now and after every login, logout, rejected token or server change (each builds
     * new [AppStores], and with them a new, all-on functions store). The native shell observes this, never one store: an observer that read
     * `stores.functions` once would stay on the dead store of the previous user for the life of the process.
     */
    @OptIn(ExperimentalCoroutinesApi::class)
    val activeFunctions: Flow<ActiveFunctions>
        get() = combine(auth.generation, settings.serverUrl) { _, _ -> stores }.flatMapLatest { it.functions.active }

    /**
     * ADR 0034 sections 1.2 and 1.5: the tab keys at regular width in their order (Energie second, or first when it is the start screen) of the
     * CURRENT stores. The compact six-tab rule (Week leaves the bar) is the shell's: it knows the width.
     */
    @OptIn(ExperimentalCoroutinesApi::class)
    val shellTabKeys: Flow<List<String>>
        get() = combine(auth.generation, settings.serverUrl) { _, _ -> stores }.flatMapLatest { s ->
            combine(s.functions.active, s.display.view) { a, d -> a.shellTabs(startEnergy = a.energy && d.startsOnEnergy, compact = false) }
        }

    /** ADR 0034 section 1.5: "Grote letters en veel contrast" of the CURRENT stores. */
    @OptIn(ExperimentalCoroutinesApi::class)
    val largeText: Flow<Boolean>
        get() = combine(auth.generation, settings.serverUrl) { _, _ -> stores }.flatMapLatest { s -> s.display.view.map { it.largeText } }

    /**
     * ADR 0034 section 17: the colour mode and accent (the enum names, e.g. "DARK", "FLARE") of the CURRENT stores. Before the first
     * `GET /api/display` answer these are the cached ones, so the shell does not flash the default.
     */
    @OptIn(ExperimentalCoroutinesApi::class)
    val appearance: Flow<Pair<String, String>>
        get() = combine(auth.generation, settings.serverUrl) { _, _ -> stores }.flatMapLatest { s -> s.display.view.map { it.effectiveMode.name to it.effectiveAccent.name } }

    /** The launch tab of the CURRENT stores (`energy` once, after the first display answer when Energie is the start screen). */
    @OptIn(ExperimentalCoroutinesApi::class)
    val launchTab: Flow<String?>
        get() = combine(auth.generation, settings.serverUrl) { _, _ -> stores }.flatMapLatest { it.display.launchTab }

    /**
     * ADR 0033 section 9: whether the onboarding flow is open and at which step, of the CURRENT stores (as [activeFunctions]: a logout or a
     * user change builds new stores whose flow is closed, so the native cover closes with them).
     */
    @OptIn(ExperimentalCoroutinesApi::class)
    val activeOnboarding: Flow<Pair<Boolean, dev.opencoach.mobile.api.OnboardingStep>>
        get() = combine(auth.generation, settings.serverUrl) { _, _ -> stores }.flatMapLatest { s ->
            combine(s.onboarding.show, s.onboarding.step) { show, step -> show to step.shown }
        }

    /**
     * A5 (E61): Vandaag is the screen on show under the SwiftUI shell (its tab selected, nothing pushed or presented over it, no cover). Vandaag stays
     * composed under the cover and on other tabs, so only this flag lets it keep the first-sync poll alive. The shell sets it; true before it says.
     */
    val todayVisible = kotlinx.coroutines.flow.MutableStateFlow(true)

    /**
     * ADR 0034 section 11.2 (E11b): the Energie day is the screen on show (tab selected, nothing pushed, no sheet, no cover, app active). The shell
     * sets it; false before it says, so no poll runs behind a screen nobody sees.
     */
    val energyVisible = kotlinx.coroutines.flow.MutableStateFlow(false)

    /**
     * "Gisteren", the page pushed over the Energie tab, is the screen on show under the SwiftUI shell (the tab selected, Gisteren on top, no sheet, no cover,
     * the app active). A tab change or the app going away hides it: its question's line and its undo go. The shell sets it; true before it says (the page
     * has only just been pushed).
     */
    val energyYesterdayVisible = kotlinx.coroutines.flow.MutableStateFlow(true)

    /** "Terugkijken", the page pushed over the Energie tab, is the screen on show (as [energyYesterdayVisible]); true before the shell says. */
    val energyWeekVisible = kotlinx.coroutines.flow.MutableStateFlow(true)

    /**
     * #90: the shell's answer to "does the domain switcher stand in the page?" (a phone, an accessibility size or the large-text switch). False
     * before it says: the native bar's picker, so there is never a moment with two.
     */
    val domainSwitcherInPage = kotlinx.coroutines.flow.MutableStateFlow(false)

    private var holders: PageHolders? = null
    private var holdersFor: AppStores? = null

    /** The page stores that used to live in a composition (R7, P22), for the current [stores]: new stores get new holders. */
    val pages: PageHolders
        get() {
            val s = stores
            val existing = holders
            if (existing != null && holdersFor === s) return existing
            return PageHolders(scope, s, settings.initialScroll, settings.initialTab).also { holders = it; holdersFor = s }
        }
}

/**
 * Redesign R7 (P22): the stores a pushed detail page shares with the page under it (the workout list and its detail, a Verloop
 * day and its pager, Dagboek and a body region). They were made in the composition, so a pushed copy or a recreated view
 * controller started empty; here they live as long as the [AppStores] they read through. Presentation only: the classes are
 * the shared ones, unchanged.
 */
class PageHolders(scope: CoroutineScope, stores: AppStores, initialScroll: Int = 0, initialTab: String? = null) {
    /** ADR 0024 §4.2: the Verloop root's segment and the two segments' scroll positions (Trainingen starts selected for `-initialTab workouts`). */
    val verloop = VerloopHolder(
        initialScroll,
        initialSegment = when (initialTab) {
            "workouts" -> VerloopSegment.WORKOUTS
            // ADR 0024 §4.4: the debug start tabs `journal` and `body` are Verloop's Dagboek segment now.
            "journal", "body" -> VerloopSegment.DAGBOEK
            else -> VerloopSegment.OVERVIEW
        },
        initialDagboekArg = if (initialTab == "body") "body" else "",
    )

    /** ADR 0024 §4.2: a door that wants the chat's composer focused (the Vandaag line) sets this; the composer takes the request once it is on screen. */
    val chatFocus = kotlinx.coroutines.flow.MutableStateFlow(false)
    val workouts = dev.opencoach.mobile.state.WorkoutPager(scope, stores.api)
    val days = dev.opencoach.mobile.state.DaysBrowser(scope, stores.api)
    val dagboek = dev.opencoach.mobile.state.DagboekStore(scope, stores.api, stores.journal)
    val body = stores.bodyLog
}
