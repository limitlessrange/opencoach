package dev.opencoach.mobile.api

import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.Serializable

// Instellingen: the Garmin connection state (ADR 0002 §5, GET /api/garmin/connection; never the key itself) and the
// answer to "Nu synchroniseren" (POST /api/sync: 202 STARTED; 409 and 503 arrive as an ApiException with that status).

@Serializable(with = ConnectionState.S::class)
enum class ConnectionState {
    NOT_CONNECTED, CONNECTED, INVALID, EXPIRED, UNKNOWN;
    object S : LenientEnumSerializer<ConnectionState>("ConnectionState", entries, UNKNOWN)
}

@Serializable
data class GarminConnection(
    val state: ConnectionState,
    val managedByEnvironment: Boolean = false,
    val expiresOn: String? = null,
    val daysUntilExpiry: Long? = null,
    /** Garmin's own words for why it refused the key (state INVALID); shown under `garmin.invalidKey`. */
    val rejectedReason: String? = null,
)

@Serializable
data class SyncRequestResult(val result: String, val reason: String? = null)

// ---- ADR 0021 R32: every setting is written in the app. Request bodies of the write endpoints (contract unchanged). ----
// A body that holds a secret never prints it: toString() hides it (a crash breadcrumb or a log line cannot leak it).

/** `PUT /api/garmin/key` (ADR 0002 section 5); `expiresOn` is left out when there is none, as the web does. */
@OptIn(ExperimentalSerializationApi::class)
@Serializable
data class GarminKeyInput(val apiKey: String, @EncodeDefault(EncodeDefault.Mode.NEVER) val expiresOn: String? = null) {
    override fun toString() = "GarminKeyInput(apiKey=***, expiresOn=$expiresOn)"
}

/** `POST /api/integrations/calendar/feeds` (the link is a credential, ADR 0021 section 6.1). */
@Serializable
data class FeedInput(val label: String, val url: String) {
    override fun toString() = "FeedInput(label=$label, url=***)"
}

/** `PUT /api/integrations/mealie`; `baseUrl` null = the server default. */
@Serializable
data class MealieInput(val baseUrl: String? = null, val token: String) {
    override fun toString() = "MealieInput(baseUrl=$baseUrl, token=***)"
}

/** `PUT /api/coach/connection`; `apiKey` null = keep the stored key (R16.3, R29.3). */
@Serializable
data class CoachConnectionInput(
    val provider: String,
    val baseUrl: String? = null,
    val model: String? = null,
    val providerName: String? = null,
    val apiKey: String? = null,
    val structuredOutput: Boolean = false,
    /** R39: null = none. The form always sends it (an absent field would keep the stored backup). */
    val fallbackModel: String? = null,
    /** ADR 0043 C10: the model's price in dollars per million tokens; the form always sends both (null when empty: an absent pair would keep the stored one). */
    val inputUsdPerMillion: Double? = null,
    val outputUsdPerMillion: Double? = null,
) {
    override fun toString() = "CoachConnectionInput(provider=$provider, baseUrl=$baseUrl, model=$model, apiKey=${if (apiKey == null) "null" else "***"})"
}

/** `POST /api/coach/connection/models` (R34); `apiKey` null = the stored key, only for the same scheme, host and port (R29.3). */
@Serializable
data class CoachModelsInput(val provider: String, val baseUrl: String, val apiKey: String? = null) {
    override fun toString() = "CoachModelsInput(provider=$provider, baseUrl=$baseUrl, apiKey=${if (apiKey == null) "null" else "***"})"
}

/** The provider's chat models, sorted, de-duplicated, at most 200 (R34). */
@Serializable
data class CoachModelsResponse(val models: List<String> = emptyList())

/** `GET /api/admin/setup` (ADMIN): the server's own Mealie address. `managedBy` ENV = read-only. */
@Serializable
data class AdminMealie(val defaultUrl: String? = null, val managedBy: String? = null)

@Serializable
data class AdminSetup(val mealie: AdminMealie = AdminMealie())

/** `PUT /api/admin/mealie`; null = no default. */
@Serializable
data class AdminMealieInput(val defaultUrl: String? = null)

/** `PUT /api/auth/password` once the server asked for the second step (ADR 0049 section 3.3): [code] exists only then. */
@Serializable
data class PasswordInputWithCode(val currentPassword: String, val newPassword: String, val code: String) {
    override fun toString() = "PasswordInputWithCode(currentPassword=***, newPassword=***, code=***)"
}

/** `PUT /api/auth/password` (ADR 0018). */
@Serializable
data class PasswordInput(val currentPassword: String, val newPassword: String) {
    override fun toString() = "PasswordInput(currentPassword=***, newPassword=***)"
}

@Serializable(with = UserRole.S::class)
enum class UserRole {
    ADMIN, USER, UNKNOWN;
    object S : LenientEnumSerializer<UserRole>("UserRole", entries, UNKNOWN)
}

/** One row of `GET /api/admin/users` (ADR 0019 section 6): never a key or a hash. */
@Serializable
data class AdminUser(
    val id: Long,
    val username: String,
    val role: UserRole = UserRole.UNKNOWN,
    val createdAt: String? = null,
    val disabled: Boolean = false,
    val hasGarminKey: Boolean = false,
    val lastSyncAt: String? = null,
    val mustChangePassword: Boolean = false,
    /** ADR 0049 section 3.2 (#47): the person has the second step on. A server of before sends none: false. */
    val secondFactor: Boolean = false,
)

/**
 * One state of `GET /api/admin/security` (ADR 0046 section 5). A code this app does not know decodes to [UNRECOGNISED]: shown as
 * "Onbekend" with `security.unknownState` (the UI never fails on a newer server); the server's own `UNKNOWN` is [UNKNOWN].
 */
@Serializable(with = SecurityState.S::class)
enum class SecurityState {
    OK, ACT, UNKNOWN, NOT_AVAILABLE, UNRECOGNISED;
    object S : LenientEnumSerializer<SecurityState>("SecurityState", entries, UNRECOGNISED)
}

@Serializable
data class SecurityLoginRole(val state: SecurityState = SecurityState.UNRECOGNISED)

/** [lastAt] is an ISO-8601 instant, null exactly when the state is UNKNOWN. */
@Serializable
data class SecurityBackup(val state: SecurityState = SecurityState.UNRECOGNISED, val lastAt: String? = null)

/** [admins] = the active (not disabled) admins. */
@Serializable
data class SecuritySecondFactor(val state: SecurityState = SecurityState.UNRECOGNISED, val admins: Int = 0, val adminsWithout: Int = 0)

/** `GET /api/admin/security` (ADMIN): states only, never a password, key, token, role name or path. */
@Serializable
data class AdminSecurity(
    val loginRole: SecurityLoginRole = SecurityLoginRole(),
    val backup: SecurityBackup = SecurityBackup(),
    val secondFactor: SecuritySecondFactor = SecuritySecondFactor(),
    val version: String = "",
)

/** `POST /api/admin/users`. */
@Serializable
data class UserCreateInput(val username: String, val initialPassword: String, val role: UserRole) {
    override fun toString() = "UserCreateInput(username=$username, initialPassword=***, role=$role)"
}

/** `PUT /api/admin/users/{id}/disabled`. */
@Serializable
data class DisabledInput(val disabled: Boolean)

/** `PUT /api/admin/users/{id}/password` (ADR 0019 U8). */
@Serializable
data class InitialPasswordInput(val initialPassword: String) {
    override fun toString() = "InitialPasswordInput(initialPassword=***)"
}
