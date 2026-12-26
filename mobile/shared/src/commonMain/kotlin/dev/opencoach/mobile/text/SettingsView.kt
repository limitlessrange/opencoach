package dev.opencoach.mobile.text

import dev.opencoach.mobile.api.ApiException
import dev.opencoach.mobile.api.CoachConnection
import dev.opencoach.mobile.api.ConnectionState
import dev.opencoach.mobile.api.GarminConnection
import dev.opencoach.mobile.api.IntegrationsResponse

/**
 * Which rows and verbs a settings group shows (week-coach.md sections 11.2, 16.2; D52: disabled = hidden, ENV-managed =
 * read-only, never a greyed form). Pure, so the rules are tested without a screen.
 */
object SettingsView {
    const val MAX_FEEDS = 5

    /**
     * ADR 0046 section 5 (#43): a server without logins has no users to manage and no page to read. Known from the session
     * ([sessionReady] and not [canLogOut]: `authEnabled=false`, the same test as `AuthStore.identity() == "open"`) and from a read that answered
     * `404 AUTH_DISABLED` ([readError]).
     */
    fun noLogins(sessionReady: Boolean, canLogOut: Boolean, readError: ApiException?): Boolean =
        (sessionReady && !canLogOut) || (readError?.status == 404 && readError.code == "AUTH_DISABLED")

    /** The rows of Beheer: Gebruikers and Veiligheid need logins; the server's Mealie address stays (it is drawn when the coach store is there). */
    data class AdminRows(val users: Boolean, val security: Boolean, val mealieServer: Boolean) {
        val any: Boolean get() = users || security || mealieServer
    }

    fun adminRows(noLogins: Boolean, hasCoach: Boolean): AdminRows = AdminRows(users = !noLogins, security = !noLogins, mealieServer = hasCoach)

    /** The Garmin-sleutel group. [stateOpensForm]: no key, the state row itself pushes the form (no second row). */
    data class GarminRows(val stateOpensForm: Boolean, val replace: Boolean, val remove: Boolean, val managed: Boolean)

    fun garmin(c: GarminConnection?): GarminRows = when {
        c == null -> GarminRows(stateOpensForm = false, replace = false, remove = false, managed = false)
        c.managedByEnvironment -> GarminRows(stateOpensForm = false, replace = false, remove = false, managed = true)
        c.state == ConnectionState.NOT_CONNECTED -> GarminRows(stateOpensForm = true, replace = false, remove = false, managed = false)
        else -> GarminRows(stateOpensForm = false, replace = true, remove = true, managed = false)
    }

    /** Koppelingen. With `secretsReady=false` every add/replace row is hidden and only the status rows stay. */
    data class LinksRows(val addFeed: Boolean, val feedMaxNote: Boolean, val mealieForm: Boolean, val mealieRemove: Boolean, val serverAddress: Boolean, val serverAddressReadOnly: Boolean)

    fun links(i: IntegrationsResponse, feedMax: Boolean, admin: Boolean, serverManagedByEnv: Boolean): LinksRows {
        // ADR 0023 / week-coach.md 11.3: device sources do not count towards the 5 ICS feeds.
        val atMax = i.calendar.feeds.count { it.kind != dev.opencoach.mobile.api.FeedKind.DEVICE } >= MAX_FEEDS || feedMax
        return LinksRows(
            addFeed = i.secretsReady && !atMax,
            feedMaxNote = atMax,
            mealieForm = i.secretsReady,
            mealieRemove = i.mealie.configured,
            serverAddress = admin,
            serverAddressReadOnly = serverManagedByEnv,
        )
    }

    /** Coach > Taalmodel: a ENV-managed link has no koppelen row and no verb; unlinked has no verb. */
    data class ModelRows(val linked: Boolean, val connectRow: Boolean, val remove: Boolean, val envNote: Boolean)

    fun model(c: CoachConnection?): ModelRows {
        val linked = c != null && !c.provider.isNullOrBlank() && c.provider != "none"
        val env = c?.managedBy == "ENV"
        return ModelRows(linked = linked, connectRow = c != null && !env, remove = linked && !env, envNote = env)
    }
}
