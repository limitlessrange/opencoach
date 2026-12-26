package dev.opencoach.mobile.ui.screens.settings

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import dev.opencoach.mobile.api.OpenCoachApi
import dev.opencoach.mobile.settings.AppSettings
import dev.opencoach.mobile.state.AdminStore
import dev.opencoach.mobile.state.AuthStore
import dev.opencoach.mobile.state.CoachStore
import dev.opencoach.mobile.state.GarminStore
import dev.opencoach.mobile.state.PlanStore

/** What every page of the settings sheet needs; [open] pushes `(page, arg)`, [back] pops. */
internal class PageCtx(
    val settings: AppSettings,
    val api: OpenCoachApi,
    val auth: AuthStore?,
    val coach: CoachStore,
    val plan: PlanStore?,
    val garmin: GarminStore,
    val admin: AdminStore,
    val open: (String, String) -> Unit,
    val back: () -> Unit,
    /** The server's state line on Account and Server (redesign R8). */
    val sync: dev.opencoach.mobile.state.SyncStore,
    /** ADR 0026: all the stores, for the workout builder's pages (the workout page reads the plan, the photo cache and the chat); null = no builder pages. */
    val app: dev.opencoach.mobile.state.AppStores? = null,
    /** A door's key (`coach:focus`) for the Compose chrome, which has no native stack to select the Coach tab. */
    val openKey: ((String) -> Unit)? = null,
)

/**
 * The pages of the settings sheet (ADR 0021 R32), by id: the same ids are the shell's routes (`settings-<id>`). [token] is
 * `page[:arg][!state]`; `!error` and `!saving` start a form in that state for the JVM snapshots.
 */
@Composable
internal fun SettingsPage(token: String, ctx: PageCtx) {
    val debug = token.substringAfter('!', "").ifEmpty { null }
    val id = token.substringBefore('!')
    val page = id.substringBefore(':')
    val arg = id.substringAfter(':', "")
    val role by (ctx.auth?.role ?: kotlinx.coroutines.flow.MutableStateFlow<String?>(null)).collectAsState()
    val setup by ctx.coach.setup.state.collectAsState()
    val isAdmin = isAdminUser(role, (setup as? dev.opencoach.mobile.state.LoadState.Data)?.value)
    when (page) {
        // ADR 0031 (design D79): Instellingen › Meldingen, a device, and T2's cadence and day.
        // ADR 0033 (design D93): Instellingen › Functies.
        "functions" -> ctx.app?.let { FunctionsPage(it, ctx.open, ctx.back) }
        "retention" -> ctx.app?.let { RetentionPage(it.retention, ctx.back, debug, it.routes) }
        // ADR 0034 (design 5.1-5.3): Weergave, Instellingen › Energie, and the consent / medication steps (arg "read": the Afspraken text).
        "display" -> ctx.app?.let { DisplayPage(it, ctx.open, ctx.back) }
        "energy" -> ctx.app?.let { EnergySettingsPage(it, ctx.open, ctx.back) }
        // #94: an own activity (arg = its id; none = a new one), a pushed form with Annuleren and Opslaan.
        "energy-own" -> ctx.app?.let { OwnActivityPage(it.energyOwn, arg, ctx.back) }
        "energy-consent" -> ctx.app?.let { EnergyConsentPage(it, read = arg == "read", onBack = ctx.back) }
        "notifications" -> ctx.app?.let { NotificationsPage(it.notifications, ctx.open, ctx.back, debug, it.push) }
        "notifications-device" -> ctx.app?.let { NotificationDevicePage(it.notifications, arg, ctx.back, it.push, debug) }
        "notifications-weigh" -> ctx.app?.let { NotificationWeighPage(it.notifications, ctx.open, ctx.back) }
        // ADR 0032 (design D88): Instellingen › Feedback geven, a native settings form (Annuleren | Versturen).
        "feedback" -> ctx.app?.let { FeedbackFormPage(it.feedback, ctx.back) }
        "coach" -> CoachSettingsPage(ctx.coach, ctx.plan, ctx.open, onBack = ctx.back, builder = ctx.app?.builder)
        "coach-edit" -> CoachSettingsPage(ctx.coach, ctx.plan, ctx.open, startPage = "edit", onBack = ctx.back, focus = arg.ifEmpty { null })
        "coach-fixed" -> CoachSettingsPage(ctx.coach, ctx.plan, ctx.open, startPage = "fixed", onBack = ctx.back)
        "coach-optin" -> CoachSettingsPage(ctx.coach, ctx.plan, ctx.open, startPage = "optin", onBack = ctx.back)
        // ADR 0026 section 4: the workout editor, and (Compose chrome only: the native shell pushes the route itself) the workout page.
        "workout-edit" -> ctx.app?.let { s -> arg.toLongOrNull()?.let { WorkoutEditPage(s.builder, it, ctx.back) } }
        "workout-template" -> ctx.app?.let { s ->
            arg.toLongOrNull()?.let { id ->
                dev.opencoach.mobile.ui.screens.workouts.WorkoutTemplatePage(id, s.builder, s.plan, s.body, s.chat, onAskCoach = { ctx.openKey?.invoke("coach:focus") }, onBack = ctx.back)
            }
        }
        "fixed-meal" -> FixedMealPage(ctx.coach, arg, ctx.back, debug)
        "coach-model" -> ModelFormPage(ctx.coach, ctx.api, isAdmin, ctx.back, ctx.open, debug)
        "coach-model-pick" -> ModelPickPage(ctx.coach, ctx.back, debug)
        // Redesign R8: Koppelingen is a group of the root now; its pages are Garmin-sleutel, Agenda's and Mealie. "links" (the old
        // single page, the Week's "Koppel je agenda" door) opens Agenda's.
        "calendars", "links" -> CalendarsPage(ctx.coach, ctx.admin, isAdmin, ctx.open, ctx.back, ctx.app?.deviceCalendar)
        // ADR 0023: the phone's calendar checklist (a D52 form page).
        "links-device" -> ctx.app?.let { DeviceChecklistPage(it.deviceCalendar, ctx.back, debug) }
        "mealie" -> MealieLinkPage(ctx.coach, ctx.admin, isAdmin, ctx.open, ctx.back)
        "garmin" -> GarminPage(ctx.garmin, ctx.open, ctx.back)
        "account" -> ctx.auth?.let { AccountPage(it, ctx.settings, ctx.sync, ctx.open, ctx.back, ctx.app?.secondStatus, ctx.app?.push) }
        "server" -> ServerPage(ctx.settings, ctx.auth, ctx.back)
        "links-feed" -> FeedPage(ctx.coach, ctx.api, ctx.back, debug)
        "links-mealie" -> MealiePage(ctx.coach, ctx.api, ctx.back, debug)
        "mealie-server" -> MealieServerPage(ctx.coach, ctx.admin, ctx.api, ctx.back)
        "setup" -> SetupPage(ctx.coach, ctx.open, ctx.back)
        "garmin-key" -> GarminKeyPage(ctx.garmin, ctx.api, ctx.back, debug)
        // ADR 0049 (#45): both only with a session; with login off no row opens them and a stray route draws nothing.
        "export" -> if (ctx.auth?.canLogOut?.value == true) ExportPage(ctx.api, ctx.back, debug)
        "delete-account" -> ctx.auth?.let { if (it.canLogOut.value) DeleteAccountPage(ctx.api, it, ctx.open, ctx.back, debug) }
        // ADR 0049 (#47): Apparaten, again only with a session.
        "devices" -> if (ctx.auth?.canLogOut?.value == true) DevicesPage(ctx.api, ctx.back, debug)
        // ADR 0049 (#47): Tweede stap, with a session only; the Account row needs the stores for its value, the page itself only the api.
        "second-step" -> if (ctx.auth?.canLogOut?.value == true) SecondStepPage(ctx.api, ctx.app?.secondStatus, ctx.back, debug)
        "password" -> ctx.auth?.let { PasswordPage(it, ctx.api, ctx.back, debug) }
        "users" -> UsersPage(ctx.admin, ctx.auth, ctx.open, ctx.back)
        "security" -> SecurityPage(ctx.admin, ctx.settings.serverUrl.collectAsState().value, ctx.back)
        "users-add" -> UserAddPage(ctx.admin, ctx.api, ctx.back, debug)
        "user" -> arg.toLongOrNull()?.let { UserPage(ctx.admin, ctx.auth, it, ctx.open, ctx.back) }
        "user-password" -> arg.toLongOrNull()?.let { UserResetPage(ctx.admin, ctx.api, it, ctx.back) }
    }
}
