package dev.opencoach.app.coach

import dev.opencoach.app.auth.Role
import dev.opencoach.app.connection.ConnectionState
import dev.opencoach.app.connection.GarminConnectionService
import dev.opencoach.app.integrations.IntegrationError
import dev.opencoach.app.integrations.IntegrationException
import dev.opencoach.app.integrations.IntegrationsService
import dev.opencoach.app.integrations.UrlPolicy
import dev.opencoach.app.settings.MealieProperties
import dev.opencoach.app.settings.ServerSettings
import dev.opencoach.core.garmin.GarminMode
import dev.opencoach.core.garmin.GarminModes
import dev.opencoach.core.model.UserId
import dev.opencoach.core.onboarding.ActiveFunctions
import dev.opencoach.core.onboarding.ActiveFunctionsReader
import dev.opencoach.core.profile.port.CoachProfileQueries
import dev.opencoach.core.shared.ModelStatus
import java.time.Clock
import java.time.Instant

/** `GET /api/admin/setup` (ADR 0021 R15.3, R16.3): the household Mealie address and who sets it. */
data class MealieDefaultView(val defaultUrl: String?, val managedBy: String?)

/**
 * The server's default Mealie address (R16.3): `OPENCOACH_MEALIE_URL` wins and is read-only (`managedBy: ENV`), else
 * the admin's value in `server_setting` (`managedBy: UI`), else none. Read at call time, so a change needs no restart.
 */
class MealieDefaultService(
    private val settings: ServerSettings,
    private val properties: MealieProperties,
    private val urls: UrlPolicy,
    private val clock: Clock,
) {
    private fun environment(): String? = properties.url?.takeIf { it.isNotBlank() }

    /** The effective default address as configured (not yet checked), or null. */
    fun effective(): String? = environment() ?: settings.get(KEY)

    fun view(): MealieDefaultView {
        val env = environment()
        if (env != null) return MealieDefaultView(env, "ENV")
        val stored = settings.get(KEY)
        return MealieDefaultView(stored, if (stored != null) "UI" else null)
    }

    /** `PUT /api/admin/mealie`: null or blank removes the setting. @throws IntegrationException INVALID_URL, ENV_MANAGED */
    fun save(defaultUrl: String?): MealieDefaultView {
        if (defaultUrl != null && defaultUrl.isNotBlank() && urls.mealieBase(defaultUrl) == null) throw IntegrationException(IntegrationError.INVALID_URL)
        if (environment() != null) throw IntegrationException(IntegrationError.ENV_MANAGED)
        val normalised = defaultUrl?.takeIf { it.isNotBlank() }?.let { checkNotNull(urls.mealieBase(it)).toString() }
        if (normalised == null) settings.delete(KEY) else settings.put(KEY, normalised, clock.instant())
        return view()
    }

    companion object {
        const val KEY = "mealie.defaultUrl"
    }
}

/** ADR 0022 F23: `GOAL` (lose, maintain or gain) comes after `GARMIN_KEY` and is done once the person has chosen a direction. */
enum class SetupStepId { GARMIN_KEY, GOAL, MEALIE_SERVER, MEALIE_TOKEN, CALENDAR, COACH_MODEL, COACH_ON }

data class SetupStep(val id: SetupStepId, val done: Boolean)

/** `GET /api/setup` (R15.4, R16.6): [show] is "not dismissed and any step not done". */
data class SetupView(val steps: List<SetupStep>, val show: Boolean)

/** Remembers that a user does not want the first-time setup offered again (ADR 0021 R15.4). */
fun interface SetupDismissals {
    fun dismissSetup(userId: UserId, now: Instant)
}

/**
 * The first-time setup checklist of one user. The step lists follow R16.6 (ADMIN: Garmin key, goal (F23), Mealie server, Mealie token,
 * calendar, model, coach on; USER without the server step; COACH_ON only once a model is linked); `done` is read from
 * the existing state, nothing is stored but the dismissal. Secrets are entered in the web app, never here.
 */
class SetupService(
    private val garmin: GarminConnectionService,
    private val integrations: IntegrationsService,
    private val mealieDefaults: MealieDefaultService,
    private val connections: CoachConnectionService,
    private val profiles: CoachProfileQueries,
    private val dismissals: SetupDismissals,
    private val clock: Clock,
    /** ADR 0033 section 3.3: the functions and the Garmin mode that decide which steps exist. */
    private val functions: ActiveFunctionsReader,
    private val modes: GarminModes,
) {
    fun setup(userId: UserId, role: Role): SetupView {
        val overview = integrations.overview(userId)
        val modelLinked = connections.forUser(userId).status == ModelStatus.AVAILABLE
        val profile = profiles.find(userId)
        val steps = SetupSteps.of(
            role = role, mode = modes.mode(userId), active = functions.read(userId),
            garminKey = garmin.connection(userId).state == ConnectionState.CONNECTED,
            goal = profile?.weightDirection != null,
            mealieServer = mealieDefaults.effective() != null,
            mealieToken = overview.mealie != null,
            calendar = overview.feeds.isNotEmpty(),
            modelLinked = modelLinked,
            coachOn = profile?.enabled == true,
        )
        return SetupView(steps, show = profile?.setupDismissedAt == null && steps.any { !it.done })
    }

    fun dismiss(userId: UserId) = dismissals.dismissSetup(userId, clock.instant())
}

/** The step list of one user (ADR 0033 section 3.3 "Aan de slag"): pure, so that every function and mode is tested without a database. */
object SetupSteps {
    @Suppress("LongParameterList")
    fun of(
        role: Role, mode: GarminMode, active: ActiveFunctions,
        garminKey: Boolean, goal: Boolean, mealieServer: Boolean, mealieToken: Boolean, calendar: Boolean, modelLinked: Boolean, coachOn: Boolean,
    ): List<SetupStep> = buildList {
        if (mode != GarminMode.NONE) add(SetupStep(SetupStepId.GARMIN_KEY, garminKey))
        if (active.food || active.weight) add(SetupStep(SetupStepId.GOAL, goal))
        if (active.food) {
            if (role == Role.ADMIN) add(SetupStep(SetupStepId.MEALIE_SERVER, mealieServer))
            add(SetupStep(SetupStepId.MEALIE_TOKEN, mealieToken))
        }
        if (active.week) add(SetupStep(SetupStepId.CALENDAR, calendar))
        add(SetupStep(SetupStepId.COACH_MODEL, modelLinked))
        if (modelLinked) add(SetupStep(SetupStepId.COACH_ON, coachOn))
    }
}
