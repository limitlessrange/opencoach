package dev.opencoach.mobile.api

import dev.opencoach.mobile.auth.TokenStore
import dev.opencoach.mobile.auth.truncateLabel
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.HttpTimeoutConfig
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.plugins.timeout
import io.ktor.client.request.HttpRequestBuilder
import io.ktor.client.request.header
import io.ktor.client.request.parameter
import io.ktor.client.request.prepareGet
import io.ktor.client.request.request
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsChannel
import io.ktor.client.statement.bodyAsText
import io.ktor.utils.io.readAvailable
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.contentType
import io.ktor.http.encodeURLParameter
import io.ktor.http.encodeURLPathPart
import io.ktor.http.isSuccess
import io.ktor.serialization.kotlinx.json.json
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.jsonObject

/** The JSON rules of the client: unknown fields are ignored and unknown codes decode to UNKNOWN (never a crash). */
val ApiJson: Json = Json {
    ignoreUnknownKeys = true
    coerceInputValues = true
    // Writes send every field, nulls and empty lists included, as the web does ({"time":null,"parts":[]}).
    encodeDefaults = true
}

/** Sent on every state-changing request (ADR 0012 section 3). Browsers never send an `app:` origin. */
const val APP_ORIGIN = "app://garmincoach"

/** The `code` of a 401 when there is no (valid) session (ADR 0018 section 3). */
const val UNAUTHENTICATED = "UNAUTHENTICATED"

/** The `code` of a 403 while the user still has the initial password (ADR 0019 U9). */
const val PASSWORD_CHANGE_REQUIRED = "PASSWORD_CHANGE_REQUIRED"

/** The `code` of a 403 from a demo server for an action it refuses (ADR 0044 D4, D12). */
const val DEMO_READ_ONLY = "DEMO_READ_ONLY"

/** Why a call failed: no answer at all (status null), an error answer (with its ProblemDetail code), or an unreadable body. */
class ApiException(
    val kind: Kind,
    val status: Int? = null,
    val code: String? = null,
    cause: Throwable? = null,
    /** `Retry-After` of a 429 in seconds (ADR 0018 section 4); null when absent. */
    val retryAfterSeconds: Long? = null,
    /** The `field` of an `INVALID_NUTRITION` answer (ADR 0022 F1.3); null otherwise. */
    val field: String? = null,
) :
    Exception("${kind.name}${status?.let { " ($it)" } ?: ""}${code?.let { " $it" } ?: ""}", cause) {
    enum class Kind { NETWORK, HTTP, INVALID_RESPONSE }

    /** A demo server refused the action (403 [DEMO_READ_ONLY], ADR 0044 D12). */
    val isDemoReadOnly: Boolean get() = status == 403 && code == DEMO_READ_ONLY
}

/** The engine is the platform's (Darwin on iOS, CIO on the JVM); tests pass a MockEngine client. */
expect fun platformHttpClient(): HttpClient

/** The chat POST waits for the model (ADR 0021 section 9): 120 s. Every other call keeps the engine's own timeout. */
const val CHAT_TIMEOUT_MS = 120_000L

/** The estimate POST waits for the model (ADR 0022 section 4: 30 s on the server): 60 s here. */
const val ESTIMATE_TIMEOUT_MS = 60_000L

/** A barcode lookup waits for Open Food Facts at most this long (the add flow's product step gives up with it). */
const val BARCODE_TIMEOUT_MS = 8_000L

/** ADR 0033 O4 (B4): `GET /api/functions` gives up after 10 s (all on); the tabs never wait for it, but Instellingen › Functies does. */
const val FUNCTIONS_TIMEOUT_MS = 10_000L

/**
 * The check-in's two PUTs (energy, a spot's answer) give up after 10 s, as the web does: before this they kept the engine's own limit
 * (about 60 s on iOS, none on the JVM), so a request that never answered left the card "saving" for a minute.
 */
const val SAVE_TIMEOUT_MS = 10_000L

/** The answer to the reminder question (ADR 0035 section 11.12): out of time after 15 s counts as failed. */
const val DAY_CHECK_TIMEOUT_MS = 15_000L

/** The export download has no request timeout (ADR 0049 section 1.4); a stream that sends nothing for this long has stopped. */
const val EXPORT_SOCKET_TIMEOUT_MS = 60_000L

/** The first session check: 4 s to connect, 8 s in all; then the app says the server cannot be reached (the engine's own limit is about 60 s). */
const val SESSION_CONNECT_TIMEOUT_MS = 4_000L
const val SESSION_TIMEOUT_MS = 8_000L

fun HttpClient.withJson(): HttpClient = config {
    install(ContentNegotiation) { json(ApiJson) }
    install(HttpTimeout)
}

/**
 * The OpenCoach REST API as the app uses it. `baseUrl` is the server address from Settings, e.g. http://localhost:8080.
 * GETs carry no Origin; PUT/DELETE carry `Origin: app://garmincoach` and (when they have one) a JSON body.
 */
class OpenCoachApi(
    baseUrl: String,
    client: HttpClient = platformHttpClient(),
    /** The session token (ADR 0018): sent as `Authorization: Bearer` on every request when there is one. */
    private val tokens: TokenStore? = null,
    /** Called after a `401 UNAUTHENTICATED`; the token is already deleted by then. */
    private val onUnauthenticated: () -> Unit = {},
    /** Called after a `403 PASSWORD_CHANGE_REQUIRED` (ADR 0019 U9); the token stays, the call is never retried. */
    private val onPasswordChangeRequired: () -> Unit = {},
) {
    private val base = baseUrl.trim().trimEnd('/')
    private val http = client.withJson()

    /** Releases the HTTP client when the app replaces this API (another server or another login). */
    fun close() = http.close()

    /** ADR 0018: does the server want a login, and is this token (if any) accepted? */
    suspend fun session(quick: Boolean = false): AuthSession = sessionAnswer(quick).session

    /** The session and whether the server really said so ([SessionAnswer.real]); false for the R9 stand-in of a 404. */
    class SessionAnswer(val session: AuthSession, val real: Boolean)

    /**
     * Like [session], but tells a real answer from the stand-in: only a real `authEnabled:false` body may be remembered as "this server
     * has no logins". [quick] is the 4 s / 8 s limit of the checks the person waits for (every `AuthStore.check()`), not of other calls.
     */
    suspend fun sessionAnswer(quick: Boolean = false): SessionAnswer = try {
        SessionAnswer(
            get("/api/auth/session") {
                // Both timeouts: the Darwin engine maps only the socket one (R24.7).
                if (quick) timeout { connectTimeoutMillis = SESSION_CONNECT_TIMEOUT_MS; requestTimeoutMillis = SESSION_TIMEOUT_MS; socketTimeoutMillis = SESSION_TIMEOUT_MS }
            },
            real = true,
        )
    } catch (e: ApiException) {
        // R9: a backend from before ADR 0018 has no such path: it has no logins.
        if (e.kind == ApiException.Kind.HTTP && e.status == 404) SessionAnswer(AuthSession(authEnabled = false, authenticated = true), real = false) else throw e
    }

    /** ADR 0018: the token of a new session. A mutation: carries the app Origin. [label] is cut to 60 characters. */
    suspend fun login(username: String, password: String, label: String, code: String? = null): String =
        call<LoginResponse>(HttpMethod.Post, "/api/auth/login") {
            header(HttpHeaders.Origin, APP_ORIGIN)
            contentType(ContentType.Application.Json)
            // ADR 0049 section 3.3: `code` goes only once the server asked for it (SECOND_FACTOR_REQUIRED).
            if (code == null) setBody(LoginInput(username, password, "APP", truncateLabel(label)))
            else setBody(LoginInputWithCode(username, password, "APP", truncateLabel(label), code))
        }.token

    /** ADR 0018: ends the current session on the server. The caller drops the token whatever happens. */
    suspend fun logout() {
        send(HttpMethod.Post, "/api/auth/logout") { header(HttpHeaders.Origin, APP_ORIGIN) }
    }

    suspend fun home(): Home = get("/api/home")
    /** ADR 0014: the verdict, the three answers, healing and the phase of the day. */
    suspend fun status(): Status = get("/api/status")
    /** ADR 0014: one body part's open episode, its reports, earlier episodes and patterns. */
    suspend fun healing(part: String): Healing = get("/api/healing/${part.encodeURLPathPart()}")
    suspend fun dashboard(date: String? = null): DashboardDay = get("/api/dashboard") { if (date != null) parameter("date", date) }
    suspend fun insights(): InsightsResponse = get("/api/insights")
    /** ADR 0013: the series for the explained charts, ending at the server's today. */
    suspend fun history(range: HistoryRange = HistoryRange.FOUR_WEEKS): History = get("/api/history") { parameter("days", range.days) }
    suspend fun syncStatus(): SyncStatus = get("/api/sync/status")
    suspend fun requestSync(): SyncRequestResult = call(HttpMethod.Post, "/api/sync") { header(HttpHeaders.Origin, APP_ORIGIN) }
    suspend fun garminConnection(): GarminConnection = get("/api/garmin/connection")
    suspend fun workouts(type: String? = null, before: String? = null, limit: Int? = null): WorkoutList = get("/api/workouts") {
        if (type != null) parameter("type", type)
        if (before != null) parameter("before", before)
        if (limit != null) parameter("limit", limit)
    }
    suspend fun workout(id: Long): WorkoutDetail = get("/api/workouts/$id")

    // ---- ADR 0031 section 6: notification settings, devices and the feel (the app edits them and, since ADR 0050, registers this phone) ----

    suspend fun notificationSettings(): NotificationSettings = get("/api/notifications/settings")
    /** The whole settings object; the answer is the effective settings. 400 invalid values. */
    suspend fun putNotificationSettings(settings: NotificationSettings): NotificationSettings {
        // ADR 0031 A3.5: a pause changes only through POST /pause, so a stale screen cannot lift one; `suggestedWeighCadence` is GET only.
        // ADR 0031 A6: `weighDays` is echoed read-only (the coach profile owns it).
        // ADR 0035 section 11.7: `dayCheckAt` and `reachesDevice` are GET only; `types.dayCheck` goes back as read, and an older server (none read) gets no such key.
        val all = ApiJson.encodeToJsonElement(NotificationSettings.serializer(), settings).jsonObject
        val types = all["types"]?.jsonObject?.let { if (settings.types.dayCheck == null) JsonObject(it - "dayCheck") else it }
        val kept = all - "pausedUntil" - "suggestedWeighCadence" - "weighDays" - "hidden" - "dayCheckAt" - "reachesDevice"
        val body = JsonObject(if (types != null) kept + ("types" to types) else kept)
        return put<JsonObject, NotificationSettings>("/api/notifications/settings", body)
    }
    /**
     * `PUT /api/notifications/day-check` `{"on": true|false}` (ADR 0035 section 11.7): the answer to the question in the card; 200 the settings.
     * A plain call with its own limit of [DAY_CHECK_TIMEOUT_MS], outside the day's writes.
     */
    suspend fun putDayCheck(on: Boolean): NotificationSettings =
        put("/api/notifications/day-check", buildJsonObject { put("on", on) }) {
            timeout { requestTimeoutMillis = DAY_CHECK_TIMEOUT_MS; socketTimeoutMillis = DAY_CHECK_TIMEOUT_MS }
        }
    /** `morning` | `7d` | null (resume); answers the settings. */
    suspend fun pauseNotifications(until: String?): NotificationSettings = post("/api/notifications/pause", PauseInput(until))
    suspend fun notificationDevices(): List<NotificationDevice> = get("/api/notifications/devices")
    /** ADR 0050 P6: where this server sends app notifications (`relay` null = it does not); a 404 is an older server. */
    suspend fun appPush(): AppPushInfo = get("/api/notifications/app-push")
    /** ADR 0050 P6: registers this phone (an app session only); the same endpoint again moves the row to the caller's session. */
    suspend fun subscribeDevice(input: SubscribeInput): NotificationDevice = post("/api/notifications/devices", input)
    /** Only the given fields go. The answer is not read (the caller reads the list again). */
    suspend fun patchNotificationDevice(id: String, enabled: Boolean? = null, label: String? = null) {
        send(HttpMethod.Patch, "/api/notifications/devices/${id.encodeURLPathPart()}") {
            header(HttpHeaders.Origin, APP_ORIGIN)
            contentType(ContentType.Application.Json)
            setBody(buildJsonObject {
                if (enabled != null) put("enabled", JsonPrimitive(enabled))
                if (label != null) put("label", JsonPrimitive(label))
            })
        }
    }
    /** 204. */
    suspend fun deleteNotificationDevice(id: String) { send(HttpMethod.Delete, "/api/notifications/devices/${id.encodeURLPathPart()}") { header(HttpHeaders.Origin, APP_ORIGIN) } }
    /** Sends now (ignores quiet hours and the cap, no ledger row). */
    suspend fun testNotificationDevice(id: String): NotificationTestResult = postNoBody("/api/notifications/devices/${id.encodeURLPathPart()}/test")
    /** 200 the stored feel | 409 outside the 7-day window | 400 note too long. `note` is left out when there is none. */
    suspend fun putFeel(activityId: Long, feel: Feel, note: String?): WorkoutFeel =
        put("/api/workouts/$activityId/feel", buildJsonObject {
            put("feel", JsonPrimitive(feel.name))
            // ADR 0031 A3.4: the forms always send `note`; null clears it (a missing key would keep the stored note).
            put("note", if (note.isNullOrBlank()) JsonNull else JsonPrimitive(note))
        })
    /** The one-tap answer under the coach's note (ADR 0027 N8): the label only, so a stored note stays (ADR 0031 A3.4). */
    suspend fun putFeelLabel(activityId: Long, feel: Feel): WorkoutFeel =
        put("/api/workouts/$activityId/feel", buildJsonObject { put("feel", JsonPrimitive(feel.name)) })
    /** 204 | 409 outside the window. */
    suspend fun deleteFeel(activityId: Long) { send(HttpMethod.Delete, "/api/workouts/$activityId/feel") { header(HttpHeaders.Origin, APP_ORIGIN) } }

    suspend fun checkinToday(): CheckInToday = get("/api/checkin/today")
    suspend fun putCheckin(energy: Int): CheckIn = put("/api/checkin/today", CheckInInput(energy)) {
        // Both timeouts: the Darwin engine maps only the socket one (R24.7).
        timeout { requestTimeoutMillis = SAVE_TIMEOUT_MS; socketTimeoutMillis = SAVE_TIMEOUT_MS }
    }

    suspend fun journal(): Journal = get("/api/journal")
    suspend fun putJournalEntry(day: JournalDayKey, item: JournalItem, time: String? = null, parts: List<String> = emptyList()): Journal =
        put("/api/journal/${day.path}/${item.name}", JournalEntryInput(time, parts))
    suspend fun deleteJournalEntry(day: JournalDayKey, item: JournalItem): Journal =
        delete("/api/journal/${day.path}/${item.name}")
    suspend fun labelMoment(id: String, item: JournalItem, parts: List<String> = emptyList()): Journal =
        put("/api/journal/moments/${id.encodeURLPathPart()}/label", MomentLabelInput(item, parts))
    suspend fun dismissMoment(id: String, reason: DismissReason? = null): Journal =
        put("/api/journal/moments/${id.encodeURLPathPart()}/dismiss", MomentDismissInput(reason))

    suspend fun putBodyRating(part: String, kind: BodyKind, severity: BodySeverity, tagActivityId: Long? = null): Body =
        put("/api/body/today/${part.encodeURLPathPart()}", BodyRatingInput(kind, severity, tagActivityId))
    suspend fun deleteBodyRating(part: String): Body = delete("/api/body/today/${part.encodeURLPathPart()}")
    suspend fun putFollowUp(part: String, answer: BodyAnswer, tagActivityId: Long? = null): Body =
        put("/api/body/today/${part.encodeURLPathPart()}/follow-up", FollowUpInput(answer, tagActivityId)) {
            timeout { requestTimeoutMillis = SAVE_TIMEOUT_MS; socketTimeoutMillis = SAVE_TIMEOUT_MS }
        }

    /** ADR 0015: open advice and the exercises. */
    suspend fun strength(): StrengthOverview = get("/api/strength")
    suspend fun strengthExercise(key: String, range: StrengthRange = StrengthRange.SIX_MONTHS): StrengthExerciseDetail =
        get("/api/strength/exercises/${key.encodeURLPathPart()}") { parameter("days", range.days) }
    /** ADR 0015 K16: PUT 200 the exercise (idempotent) | 404 UNKNOWN_EXERCISE | 409 PIN_LIMIT; DELETE 200 the exercise (idempotent) | 404. No body. */
    suspend fun pinStrengthExercise(key: String): StrengthExerciseDetail = putNoBody("/api/strength/exercises/${key.encodeURLPathPart()}/pin")
    suspend fun unpinStrengthExercise(key: String): StrengthExerciseDetail = delete("/api/strength/exercises/${key.encodeURLPathPart()}/pin")
    suspend fun putStrengthSettings(key: String, input: StrengthSettingsInput): StrengthExerciseDetail =
        put("/api/strength/exercises/${key.encodeURLPathPart()}/settings", input)
    suspend fun deleteStrengthSettings(key: String): StrengthExerciseDetail =
        delete("/api/strength/exercises/${key.encodeURLPathPart()}/settings")
    suspend fun strengthAdviceDone(id: String): StrengthOverview = putNoBody("/api/strength/advice/${id.encodeURLPathPart()}/done")
    suspend fun strengthAdviceDismiss(id: String): StrengthOverview = putNoBody("/api/strength/advice/${id.encodeURLPathPart()}/dismiss")
    /** Undo: back to open. */
    suspend fun strengthAdviceUndo(id: String): StrengthOverview = delete("/api/strength/advice/${id.encodeURLPathPart()}")

    /** ADR 0016: what helps each open spot, and the strength weights held back. */
    suspend fun bodySuggestions(): BodySuggestions = get("/api/body/suggestions")
    suspend fun partSuggestions(part: String): PartSuggestions = get("/api/body/suggestions/${part.encodeURLPathPart()}")
    suspend fun exercise(id: String): ExerciseDetail = get("/api/exercises/${id.encodeURLPathPart()}")
    /** Gedaan for one exercise and the spot it was opened from; idempotent. Answers with the spot's suggestions. */
    suspend fun exerciseDone(id: String, part: String): PartSuggestions =
        put("/api/exercises/${id.encodeURLPathPart()}/done", ExerciseDoneInput(part))
    /** Undo Gedaan; nothing to delete is fine. */
    suspend fun undoExerciseDone(id: String, part: String): PartSuggestions =
        call(HttpMethod.Delete, "/api/exercises/${id.encodeURLPathPart()}/done") {
            header(HttpHeaders.Origin, APP_ORIGIN)
            parameter("part", part)
        }

    // ---- ADR 0021: weight, integrations (status only), coach profile, week plan, proposals, chat ----

    suspend fun weight(): WeightResponse = get("/api/weight")

    // ---- ADR 0033 section 9: the no-Garmin v1 (mode, manual weight, body data, manual workouts) ----

    /** The mode and the switches. Any failure is the caller's "CONNECTED, all on" (section 9 compatibility). */
    suspend fun functions(): FunctionsView = get<FunctionsWire>("/api/functions") {
        // Both timeouts: the Darwin engine maps only the socket one (R24.7).
        timeout { requestTimeoutMillis = FUNCTIONS_TIMEOUT_MS; socketTimeoutMillis = FUNCTIONS_TIMEOUT_MS }
    }.view()
    /** ADR 0033 section 9: `PUT /api/functions/{week|food|weight} {"on": bool}` -> 200 the view. */
    suspend fun putFunction(name: String, on: Boolean): FunctionsView = put<FunctionOnInput, FunctionsWire>("/api/functions/${name.encodeURLPathPart()}", FunctionOnInput(on)).view()
    /**
     * ADR 0051 section 6.1: `PUT /api/functions/planning {"on": bool}` -> 200 the whole answer. Sent only when the last GET had `planning`
     * (an older server refuses it); the caller checks.
     */
    suspend fun putPlanning(on: Boolean): FunctionsView = put<FunctionOnInput, FunctionsWire>("/api/functions/planning", FunctionOnInput(on)).view()
    /** ADR 0051 H8: `PUT /api/functions/planning/asked {"friday": "2027-01-08"}` -> 200 the whole answer (400 when not a Friday). */
    suspend fun putPlanningAsked(friday: String): FunctionsView = put<PlanningAskedInput, FunctionsWire>("/api/functions/planning/asked", PlanningAskedInput(friday)).view()
    /** ADR 0033 section 9 (O5): `GET /api/onboarding` -> 200 `{show, step, completedAt, completedVia}`; the caller reads ANY failure as "no flow". */
    suspend fun onboarding(): OnboardingView = get("/api/onboarding") {
        timeout { requestTimeoutMillis = FUNCTIONS_TIMEOUT_MS; socketTimeoutMillis = FUNCTIONS_TIMEOUT_MS }
    }
    /** `PUT /api/onboarding {"step"}` -> 200 the view (after completion the step is ignored). */
    suspend fun putOnboardingStep(step: OnboardingStep): OnboardingView = put("/api/onboarding", OnboardingStepInput(step.name))
    /** `POST /api/onboarding/finish {"via": "DONE" | "LATER"}` -> 200 the view with `show: false`; idempotent. */
    suspend fun finishOnboarding(via: String): OnboardingView = post("/api/onboarding/finish", OnboardingFinishInput(via))
    /** `PUT /api/functions/garmin {"answer": "YES" | "NO"}` -> 200 the view | 409 GARMIN_CONNECTED while a key is stored. */
    suspend fun putGarminAnswer(answer: String): FunctionsView = put<GarminAnswerInput, FunctionsWire>("/api/functions/garmin", GarminAnswerInput(answer)).view()

    // ---- ADR 0034 section 9: Energie (the switch is `putFunction("energy", ..)`: 409 ENERGY_CONSENT_REQUIRED without the current consent) ----

    /** `GET /api/display` (the app has no cookie, ADR 0034 D11): the effective start screen and large text. Any failure is the caller's "normal text". */
    suspend fun display(): DisplayView = get("/api/display") {
        timeout { requestTimeoutMillis = FUNCTIONS_TIMEOUT_MS; socketTimeoutMillis = FUNCTIONS_TIMEOUT_MS }
    }
    /** `PUT /api/display`: an absent key keeps the stored value, so only the given one is sent. 409 ENERGY_OFF for ENERGY while Energie is off; 400 DISPLAY_INVALID. */
    suspend fun putDisplay(largeText: Boolean? = null, startScreen: StartScreen? = null, colourMode: ColourMode? = null, accent: AccentChoice? = null): DisplayView {
        val body = buildJsonObject {
            if (largeText != null) put("largeText", largeText)
            if (startScreen != null) put("startScreen", startScreen.name)
            if (colourMode != null) put("colourMode", colourMode.name)
            if (accent != null) put("accent", accent.name)
        }
        return put<JsonObject, DisplayView>("/api/display", body)
    }
    suspend fun energyConsent(): EnergyConsentView = get("/api/energy/consent")
    /** 200 the same shape | 400 CONSENT_VERSION_MISMATCH (a stale client: read again). */
    suspend fun postEnergyConsent(version: String): EnergyConsentView = post("/api/energy/consent", EnergyConsentInput(version))
    suspend fun energySettings(): EnergySettingsView = get("/api/energy/settings")
    /** An absent key keeps the stored value; `heartRateMedication: null` clears it, so [clearMedication] sends the explicit null. 400 ENERGY_SETTINGS_INVALID | 409 ENERGY_CONSENT_REQUIRED. */
    suspend fun putEnergySettings(threshold: Int? = null, medication: Boolean? = null, clearMedication: Boolean = false, questions: Boolean? = null, exercises: Boolean? = null): EnergySettingsView {
        val body = buildJsonObject {
            if (threshold != null) put("threshold", threshold)
            if (clearMedication) put("heartRateMedication", JsonNull) else if (medication != null) put("heartRateMedication", medication)
            if (questions != null) put("questions", questions)
            if (exercises != null) put("exercises", exercises)
        }
        return put<JsonObject, EnergySettingsView>("/api/energy/settings", body)
    }
    /** `DELETE /api/energy` -> 204 (also when nothing is stored): the wipe of ADR 0034 section 2.3. */
    suspend fun deleteEnergy() { send(HttpMethod.Delete, "/api/energy") { header(HttpHeaders.Origin, APP_ORIGIN) } }

    // ---- ADR 0034 section 9: the day, the log and the check (E11b) ----

    /** `GET /api/energy/day?date=` (default today; today - 27 ... today). CONSENT_MISSING answers only date, state and consentVersion. */
    suspend fun energyDay(date: String? = null, askForNew: Boolean = false): EnergyDay =
        get("/api/energy/day") {
            if (date != null) parameter("date", date)
            // ADR 0034 section 20.4: the only read that makes the server look for new questions
            if (askForNew) parameter("questions", "new")
        }
    /**
     * `GET /api/energy/week?end=` (ADR 0034 section 23.5): the first page is asked without `end`, a step with the date that was offered.
     * 400 INVALID_PARAMETER (an `end` out of range) | 404 (an older server) | 200 CONSENT_MISSING or OK.
     */
    suspend fun energyWeek(end: String? = null): EnergyWeek =
        get("/api/energy/week") { if (end != null) parameter("end", end) }
    /** `GET /api/energy/categories`: the active own categories, oldest first, and the limit. Needs no consent. */
    suspend fun energyCategories(): EnergyCategories = get("/api/energy/categories")
    /** 201 the category | 400 CATEGORY_INVALID (`field` name | icon) | 409 CATEGORY_LIMIT | 409 CATEGORY_EXISTS | 409 ENERGY_CONSENT_REQUIRED. */
    suspend fun postEnergyCategory(name: String, icon: EnergyIcon): EnergyOwnCategory = post("/api/energy/categories", EnergyCategoryInput(name, icon))
    /** `PUT /api/energy/categories/{id}` (#94, ADR 0034): 200 the category | 400 CATEGORY_INVALID (`field`) | 404 CATEGORY_NOT_FOUND | 409 CATEGORY_EXISTS | 409 ENERGY_CONSENT_REQUIRED. */
    suspend fun putEnergyCategory(id: Int, name: String, icon: EnergyIcon): EnergyOwnCategory = put("/api/energy/categories/$id", EnergyCategoryInput(name, icon))
    /** `DELETE /api/energy/categories/{id}` (#94): 204 | 404 CATEGORY_NOT_FOUND | 409 ENERGY_CONSENT_REQUIRED. What was logged keeps its name on the day. */
    suspend fun deleteEnergyCategory(id: Int) { send(HttpMethod.Delete, "/api/energy/categories/$id") { header(HttpHeaders.Origin, APP_ORIGIN) } }
    /** Create-or-update by the client's uuid, so a retry or a double tap is one row. 400 MOMENT_INVALID (`field`) | 409 ENERGY_CONSENT_REQUIRED. */
    suspend fun putEnergyMoment(id: String, body: EnergyMomentInput, question: String? = null): EnergyMomentSaved {
        // `question` (ADR 0034 section 20.5) is absent when there is none: the four keys stay as they are
        val keys = ApiJson.encodeToJsonElement(EnergyMomentInput.serializer(), body).jsonObject
        val sent = if (question == null) keys else JsonObject(keys + ("question" to JsonPrimitive(question)))
        return put("/api/energy/moments/${id.encodeURLPathPart()}", sent)
    }
    /** 204, also when there is no such moment; allowed at any time. [undo] (`?undo=true`, section 20.5) takes back an answer: the question it named goes back to what it was. */
    suspend fun deleteEnergyMoment(id: String, undo: Boolean = false) {
        send(HttpMethod.Delete, "/api/energy/moments/${id.encodeURLPathPart()}") {
            header(HttpHeaders.Origin, APP_ORIGIN)
            if (undo) parameter("undo", "true")
        }
    }
    /** `PUT /api/energy/questions/{id}/nothing` -> 204, also for an unknown id (section 20.9). The body is not read. */
    suspend fun putEnergyQuestionNothing(id: String) { send(HttpMethod.Put, "/api/energy/questions/${id.encodeURLPathPart()}/nothing") { header(HttpHeaders.Origin, APP_ORIGIN) } }
    /** The undo of "Niets bijzonders" -> 204; reopens only a question that is `NOTHING`. */
    suspend fun deleteEnergyQuestionNothing(id: String) { send(HttpMethod.Delete, "/api/energy/questions/${id.encodeURLPathPart()}/nothing") { header(HttpHeaders.Origin, APP_ORIGIN) } }
    /**
     * `PUT /api/energy/batteries/{date}` (ADR 0035 section 5.3; today or yesterday): the body holds only what the tap changed (an absent key keeps
     * what is stored). 200 the date's `batteries` | 400 BATTERY_INVALID (`field` date | item | answer | overLimit) | 409 ENERGY_CONSENT_REQUIRED.
     * The old `PUT/DELETE /api/energy/check/{date}` answer 410 and are never called.
     */
    suspend fun putEnergyBatteries(date: String, write: BatteriesWrite): Batteries {
        val body = buildJsonObject {
            write.answers?.let { a -> put("answers", buildJsonObject { a.forEach { (k, v) -> put(k, v) } }) }
            write.overLimit?.let { put("overLimit", it) }
        }
        val saved = put<JsonObject, Batteries>("/api/energy/batteries/${date.encodeURLPathPart()}", body)
        if (!saved.valid) throw ApiException(ApiException.Kind.INVALID_RESPONSE, 200)
        return saved
    }
    /**
     * `PUT /api/energy/exercise/{date}` `{"state","part","number"}` (ADR 0035 section 12.6): 200 the day's `batteries` (of today; the date is the page's) | 400 EXERCISE_INVALID (`field`
     * date | state | part | number) | 409 EXERCISE_GONE | 409 ENERGY_CONSENT_REQUIRED. Its limit is [DAY_CHECK_TIMEOUT_MS]. It goes through the day's write path, as the answers do.
     */
    suspend fun putEnergyExercise(date: String, state: ExerciseState, part: BatteryPart, number: Int): Batteries {
        val body = buildJsonObject {
            put("state", state.name)
            put("part", part.name)
            put("number", number)
        }
        val saved = put<JsonObject, Batteries>("/api/energy/exercise/${date.encodeURLPathPart()}", body) {
            timeout { requestTimeoutMillis = DAY_CHECK_TIMEOUT_MS; socketTimeoutMillis = DAY_CHECK_TIMEOUT_MS }
        }
        if (!saved.valid) throw ApiException(ApiException.Kind.INVALID_RESPONSE, 200)
        return saved
    }
    /** `GET /api/energy/patterns`: "Wat je ziet in je gegevens". */
    suspend fun energyPatterns(): EnergyPatterns = get("/api/energy/patterns")
    /** 200 the `GET /api/weight` body | 400 WEIGHT_INVALID (`field` kg | date) | 409 GARMIN_CONNECTED. */
    suspend fun putManualWeight(date: String, kg: Double): WeightResponse = put("/api/weight/manual/${date.encodeURLPathPart()}", ManualWeightInput(kg))
    /** 204, also when there was none. */
    suspend fun deleteManualWeight(date: String) { send(HttpMethod.Delete, "/api/weight/manual/${date.encodeURLPathPart()}") { header(HttpHeaders.Origin, APP_ORIGIN) } }
    suspend fun foodBody(): BodyResponse = get("/api/food/body")
    /** 200 | 400 BODY_INVALID (`field` heightCm | birthYear | sex | activity) | 400 BODY_UNDER_18. Allowed in every mode. */
    suspend fun putFoodBody(body: BodyData): BodyResponse = put("/api/food/body", body)
    /** 204. */
    suspend fun deleteFoodBody() { send(HttpMethod.Delete, "/api/food/body") { header(HttpHeaders.Origin, APP_ORIGIN) } }
    suspend fun manualWorkouts(): ManualWorkoutList = get("/api/workouts/manual")
    /** 201 | 400 WORKOUT_INVALID (`field` date | kind | minutes | intensity | distanceKm | title | planItem) | 409 GARMIN_CONNECTED. */
    suspend fun postManualWorkout(input: ManualWorkoutInput): ManualWorkout = post("/api/workouts/manual", input)
    /** 200 | 400 WORKOUT_INVALID | 404 MANUAL_WORKOUT_NOT_FOUND | 409 GARMIN_CONNECTED. */
    suspend fun putManualWorkout(id: Long, input: ManualWorkoutInput): ManualWorkout = put("/api/workouts/manual/$id", input)
    /** 204 (always allowed) | 404 MANUAL_WORKOUT_NOT_FOUND. */
    suspend fun deleteManualWorkout(id: Long) { send(HttpMethod.Delete, "/api/workouts/manual/$id") { header(HttpHeaders.Origin, APP_ORIGIN) } }
    suspend fun integrations(): IntegrationsResponse = get("/api/integrations")
    suspend fun coachProfile(): CoachProfile = get("/api/coach/profile")

    /** ADR 0027 section 3: the coach's note for the current part of the day (READY | WRITING | NONE). */
    suspend fun coachNote(): CoachNote = get("/api/coach/note")
    /**
     * PUT the profile. ADR 0022 F15.9: `fixedMeals` is left OUT unless [withFixedMeals] (absent keeps the stored list, so a general
     * save never wipes a meal the coach added meanwhile); only the fixed-meal actions send it, each after a fresh GET. The server-set
     * `since` and `madeFrom` of a meal are never sent.
     */
    suspend fun putCoachProfile(profile: CoachProfile, withFixedMeals: Boolean = false): CoachProfile {
        // ADR 0022 F23: a direction this app does not know (UNKNOWN) goes back as "not chosen", never as a code the server would refuse.
        // With a pace above 0 it goes as LOSE (the read rule for a profile without a direction): null with a pace is refused (400).
        val sent = if (profile.weightDirection == WeightDirection.UNKNOWN) {
            profile.copy(weightDirection = if ((profile.weightPaceKgPerWeek ?: 0.0) > 0.0) WeightDirection.LOSE else null)
        } else profile
        val encoded = ApiJson.encodeToJsonElement(CoachProfile.serializer(), sent).jsonObject
        // ADR 0026 section 4 and ruling B9: a fixed session's `workoutId` that is absent keeps the stored link, so the null of a session read
        // without one is left out and a set one goes back as read; a session just added sends an explicit null (it is no stored session's link).
        val sessions = JsonArray(
            (encoded["fixedSessions"] as? JsonArray).orEmpty().mapIndexed { i, s ->
                if (s is JsonObject && s["workoutId"] is JsonNull && profile.fixedSessions.getOrNull(i)?.fresh != true) JsonObject(s - "workoutId") else s
            },
        )
        val json = JsonObject(encoded + ("fixedSessions" to sessions))
        val body = if (!withFixedMeals) JsonObject(json - "fixedMeals") else JsonObject(
            json + ("fixedMeals" to JsonArray((json["fixedMeals"] as? JsonArray).orEmpty().map { m -> JsonObject((m as JsonObject) - "since" - "madeFrom") })),
        )
        return put<JsonObject, CoachProfile>("/api/coach/profile", body)
    }

    /** R16: the user's own language model (the key is write-only: `apiKeySet` is all the app ever sees). */
    suspend fun coachConnection(): CoachConnection = get("/api/coach/connection")
    /** R15.4: the first-time setup steps. */
    suspend fun setup(): SetupResponse = get("/api/setup")

    // ---- ADR 0021 R32: the settings the app writes. Secrets go out once, in the body, and are never kept here. ----

    /** ADR 0002: the one writer of the Garmin key. 400 INVALID_FORMAT, 409 MANAGED_BY_ENVIRONMENT, 422 KEY_REJECTED, 502 GARMIN_UNREACHABLE. */
    suspend fun putGarminKey(apiKey: String, expiresOn: String?): GarminConnection = put("/api/garmin/key", GarminKeyInput(apiKey, expiresOn))
    /** 204; 409 MANAGED_BY_ENVIRONMENT. */
    suspend fun deleteGarminKey() { send(HttpMethod.Delete, "/api/garmin/key") { header(HttpHeaders.Origin, APP_ORIGIN) } }

    /** 201 the feed's status | 400 INVALID_URL | 409 TOO_MANY_FEEDS | 503 SECRETS_KEY_MISSING. */
    suspend fun addCalendarFeed(label: String, url: String): CalendarFeed = post("/api/integrations/calendar/feeds", FeedInput(label, url))
    /**
     * ADR 0023 section 5: the busy intervals of this install for `[from, to]` replace what the server holds for that window. 200 the
     * source's status | 400 INVALID_INTERVALS (+field) / INVALID_PARAMETER | 409 TOO_MANY_DEVICES | 410 DEVICE_REMOVED. The body names only
     * what leaves the phone: a timed interval `start` + `end`, an all-day one `date`; nothing else, no nulls.
     */
    suspend fun putCalendarDevice(installId: String, label: String, from: String, to: String, intervals: List<dev.opencoach.mobile.calendar.BusyInterval>): CalendarFeed =
        put<JsonObject, CalendarFeed>(
            "/api/integrations/calendar/devices/${installId.encodeURLPathPart()}",
            buildJsonObject {
                put("label", label)
                put("from", from)
                put("to", to)
                put("intervals", buildJsonArray {
                    intervals.forEach { i ->
                        add(buildJsonObject {
                            if (i.date != null) put("date", i.date) else {
                                put("start", i.start.orEmpty()); put("end", i.end.orEmpty())
                                if (i.sport != null) put("sport", i.sport)
                            }
                        })
                    }
                })
            },
        )
    suspend fun removeCalendarFeed(id: Long) { send(HttpMethod.Delete, "/api/integrations/calendar/feeds/$id") { header(HttpHeaders.Origin, APP_ORIGIN) } }
    /** 200 | 400 INVALID_URL | 422 MEALIE_TOKEN_REJECTED | 502 MEALIE_UNREACHABLE | 503 SECRETS_KEY_MISSING. */
    suspend fun putMealie(baseUrl: String?, token: String): MealieConnection = put("/api/integrations/mealie", MealieInput(baseUrl, token))
    suspend fun removeMealie() { send(HttpMethod.Delete, "/api/integrations/mealie") { header(HttpHeaders.Origin, APP_ORIGIN) } }

    /** 200 | 400 INVALID_URL, INVALID_FORMAT | 409 ENV_MANAGED | 422 COACH_KEY_REJECTED | 502 COACH_UNREACHABLE | 503 SECRETS_KEY_MISSING. */
    suspend fun putCoachConnection(input: CoachConnectionInput): CoachConnection = put("/api/coach/connection", input)
    /** R34: the provider's model list. 200 | 400 INVALID_URL, INVALID_FORMAT | 409 ENV_MANAGED | 422 COACH_KEY_REJECTED | 502 COACH_UNREACHABLE | 503 SECRETS_KEY_MISSING. Stores nothing. */
    suspend fun coachModels(input: CoachModelsInput): CoachModelsResponse = post("/api/coach/connection/models", input)
    /** ADR 0043 C11: the link form's live estimate; pure computation on the server, nothing stored, never the key. */
    suspend fun estimateCoachCost(input: CoachEstimateInput): CoachEstimateResponse = post("/api/coach/connection/estimate", input)
    suspend fun deleteCoachConnection() { send(HttpMethod.Delete, "/api/coach/connection") { header(HttpHeaders.Origin, APP_ORIGIN) } }

    /** ADMIN: the server's own Mealie address (403 for a USER). */
    suspend fun adminSetup(): AdminSetup = get("/api/admin/setup")
    /** 200 | 400 INVALID_URL | 409 ENV_MANAGED. */
    suspend fun putAdminMealie(defaultUrl: String?): AdminSetup = put("/api/admin/mealie", AdminMealieInput(defaultUrl))

    /** ADR 0018: 204 | 400 PASSWORD_TOO_SHORT, PASSWORD_TOO_LONG, PASSWORD_UNCHANGED | 401 INVALID_CREDENTIALS | 429 TOO_MANY_ATTEMPTS. Ends your OTHER sessions. */
    suspend fun changePassword(current: String, new: String, code: String? = null) {
        // ADR 0049 section 3.3: `code` goes only once the server asked for it; null leaves the field out of the JSON.
        if (code == null) sendJson(HttpMethod.Put, "/api/auth/password", PasswordInput(current, new))
        else sendJson(HttpMethod.Put, "/api/auth/password", PasswordInputWithCode(current, new, code))
    }
    /** ADR 0018: ends all your sessions, this one included (204). The caller drops the token. */
    suspend fun logoutAll() { send(HttpMethod.Post, "/api/auth/logout-all") { header(HttpHeaders.Origin, APP_ORIGIN) } }

    // ---- ADR 0049 section 3.2 (#47): your devices ----

    /** `GET /api/auth/sessions`: the sessions of this person. 404 AUTH_DISABLED without logins; 404 without a code = an older server. */
    suspend fun sessions(): DeviceSessions = get("/api/auth/sessions")

    /** `DELETE /api/auth/sessions/{id}`: 204. 404 SESSION_NOT_FOUND (also another person's) and 409 SESSION_IS_CURRENT reach the caller as [ApiException]. */
    suspend fun endSession(id: Long) { send(HttpMethod.Delete, "/api/auth/sessions/$id") { header(HttpHeaders.Origin, APP_ORIGIN) } }

    /** `POST /api/auth/sessions/end-others`: 204, every session but this one is gone. */
    suspend fun endOtherSessions() { send(HttpMethod.Post, "/api/auth/sessions/end-others") { header(HttpHeaders.Origin, APP_ORIGIN) } }

    // ---- ADR 0049 section 3.2 (#47): the second step ----

    /** `GET /api/auth/second-factor`. 404 AUTH_DISABLED without logins; 404 without a code = an older server. */
    suspend fun secondFactor(): SecondFactorState = get("/api/auth/second-factor") { secondTimeout() }

    // The page leaves nobody behind a dead connection: confirm, new codes and the state read give up after SAVE_TIMEOUT_MS (both timeouts: the Darwin
    // engine maps only the socket one, R24.7). A timeout is a lost answer, which the page says (`second.codesUnseen`).
    private fun HttpRequestBuilder.secondTimeout() { timeout { requestTimeoutMillis = SAVE_TIMEOUT_MS; socketTimeoutMillis = SAVE_TIMEOUT_MS } }

    /** `POST .../setup`: the key and the link. 409 SECOND_FACTOR_ON | 401 INVALID_CREDENTIALS | 429 | 503 SECRETS_KEY_MISSING | 403 DEMO_READ_ONLY. */
    suspend fun startSecondFactor(password: String): SecondFactorSetup = post("/api/auth/second-factor/setup", SecondFactorSetupRequest(password))

    /** `POST .../confirm`: the ten recovery codes, once. 401 SECOND_FACTOR_INVALID | 409 SECOND_FACTOR_ON or SECOND_FACTOR_NOT_STARTED. */
    suspend fun confirmSecondFactor(code: String): RecoveryCodes = post("/api/auth/second-factor/confirm", SecondFactorConfirmRequest(code)) { secondTimeout() }

    /** `POST .../recovery-codes`: ten new codes, the old ones are gone. 409 SECOND_FACTOR_OFF | 401 INVALID_CREDENTIALS or SECOND_FACTOR_INVALID. */
    suspend fun newRecoveryCodes(password: String, code: String): RecoveryCodes =
        post("/api/auth/second-factor/recovery-codes", SecondFactorProofRequest(password, code)) { secondTimeout() }

    /** `POST .../off`: 204. 409 SECOND_FACTOR_OFF | 401 INVALID_CREDENTIALS or SECOND_FACTOR_INVALID. */
    suspend fun turnOffSecondFactor(password: String, code: String) { sendJson(HttpMethod.Post, "/api/auth/second-factor/off", SecondFactorProofRequest(password, code)) }

    // ---- ADR 0049 section 2.5 (#46): how long your data stays ----

    private fun checked(r: Retention): Retention = if (r.valid) r else throw ApiException(ApiException.Kind.INVALID_RESPONSE, 200)

    /** `GET /api/account/retention`. A number the ADR does not list is [ApiException.Kind.INVALID_RESPONSE]. */
    suspend fun retention(): Retention = checked(get("/api/account/retention"))

    /**
     * `GET /api/account/retention/preview?history=12` (or `chats=3`): only the group asked for. An answer without that group's numbers is no preview
     * (INVALID_RESPONSE), so no confirmation card can open without numbers.
     */
    suspend fun retentionPreview(group: String, months: Int): RetentionPreview {
        val p: RetentionPreview = get("/api/account/retention/preview?$group=$months")
        val whole = if (group == "history") p.history != null else p.chats != null
        if (!whole) throw ApiException(ApiException.Kind.INVALID_RESPONSE, 200)
        return p
    }

    /**
     * `PUT /api/account/retention`: ONLY the tapped [group] (`history` or `chats`) and `confirmed`; the other key is absent, so the server leaves that
     * choice alone. [months] null is an explicit null = keep everything. 409 RETENTION_CONFIRM_REQUIRED for a shorter period without [confirmed].
     */
    suspend fun putRetention(group: String, months: Int?, confirmed: Boolean): Retention {
        val body = buildJsonObject {
            put(group, months?.let { JsonPrimitive(it) } ?: JsonNull)
            put("confirmed", confirmed)
        }
        return checked(put<JsonObject, Retention>("/api/account/retention", body))
    }

    // ---- ADR 0046 section 2.3 (#41): keep routes ----

    private fun routesOn(r: RoutesState): Boolean = r.on ?: throw ApiException(ApiException.Kind.INVALID_RESPONSE, 200)

    /** `GET /api/account/routes` -> `{"on":bool}`. An answer without a boolean is INVALID_RESPONSE; 404 (an older server) reaches the caller as [ApiException]. */
    suspend fun routes(): Boolean = routesOn(get("/api/account/routes"))

    /**
     * `PUT /api/account/routes`: turning on sends `{"on":true}`; turning off sends `{"on":false,"confirmed":true}` (the person was asked first). Answers the stored
     * value. 409 ROUTES_CONFIRM_REQUIRED and 403 DEMO_READ_ONLY reach the caller as [ApiException].
     */
    suspend fun putRoutes(on: Boolean): Boolean {
        val body = buildJsonObject {
            put("on", on)
            if (!on) put("confirmed", true)
        }
        return routesOn(put<JsonObject, RoutesState>("/api/account/routes", body))
    }

    // ---- ADR 0049 section 1.3 (#45): download your data, delete your account ----

    /** `GET /api/account`: what deleting would say. 404 AUTH_DISABLED without logins; 404 without a code = an older server. */
    suspend fun account(): AccountState = get("/api/account")

    /** `POST /api/account/export`: the one-time ticket. 401 INVALID_CREDENTIALS | 429 TOO_MANY_ATTEMPTS or EXPORT_LIMIT | 409 EXPORT_BUSY | 403 DEMO_READ_ONLY. */
    suspend fun requestExport(password: String, lang: String, code: String? = null): ExportTicket =
        if (code == null) post("/api/account/export", ExportRequest(password, lang)) else post("/api/account/export", ExportRequestWithCode(password, lang, code))

    /** `POST /api/account/delete`: 204 | 409 OWNER_PROTECTED or LAST_ADMIN | 401 INVALID_CREDENTIALS | 429 TOO_MANY_ATTEMPTS | 403 DEMO_READ_ONLY. */
    suspend fun deleteAccount(password: String, code: String? = null) {
        if (code == null) sendJson(HttpMethod.Post, "/api/account/delete", DeleteRequest(password))
        else sendJson(HttpMethod.Post, "/api/account/delete", DeleteRequestWithCode(password, code))
    }

    /**
     * `GET /api/account/export/{ticket}`: the zip, streamed in chunks of [dev.opencoach.mobile.export.EXPORT_CHUNK_BYTES] into the file [openFile] makes and
     * never held whole. No request timeout (a 300 MB body takes minutes) and a socket timeout of [EXPORT_SOCKET_TIMEOUT_MS]. A refusal (404
     * EXPORT_TICKET_GONE, 409 EXPORT_BUSY, 401) throws like any call, before a file exists. The file is made only after a 200, from the server's file
     * name. A body that ends early (a dropped connection, a server that stopped without closing the zip) throws [ApiException.Kind.INVALID_RESPONSE]
     * with status 200, and so does any failure while it is written; then, and when the call is cancelled, the half file is deleted here. A file that
     * is returned is closed and whole.
     */
    suspend fun downloadExport(ticket: String, openFile: (name: String) -> dev.opencoach.mobile.export.ExportFile): dev.opencoach.mobile.export.ExportFile {
        val sent = tokens?.get()
        try {
            return http.prepareGet(base + "/api/account/export/" + ticket.encodeURLPathPart()) {
                header(HttpHeaders.Accept, "application/zip, application/json;q=0.5")
                bearer(sent)
                timeout { requestTimeoutMillis = HttpTimeoutConfig.INFINITE_TIMEOUT_MS; socketTimeoutMillis = EXPORT_SOCKET_TIMEOUT_MS }
            }.execute { response ->
                if (!response.status.isSuccess()) {
                    val problem = problem(response)
                    dropSession(response.status.value, problem?.code, sent)
                    val retry = response.headers[HttpHeaders.RetryAfter]?.trim()?.toLongOrNull()
                    throw ApiException(ApiException.Kind.HTTP, response.status.value, problem?.code, retryAfterSeconds = retry)
                }
                val file = try {
                    openFile(dev.opencoach.mobile.export.ExportName.from(response.headers[HttpHeaders.ContentDisposition]))
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    throw ApiException(ApiException.Kind.INVALID_RESPONSE, 200, cause = e)
                }
                try {
                    val end = dev.opencoach.mobile.export.ZipEnd()
                    try {
                        // Off the caller's thread (on iOS the page's scope is the main thread): 300 MB of chunk writes and the zip tail check must not freeze the screen.
                        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                            val channel = response.bodyAsChannel()
                            val buffer = ByteArray(dev.opencoach.mobile.export.EXPORT_CHUNK_BYTES)
                            while (true) {
                                val n = channel.readAvailable(buffer, 0, buffer.size)
                                if (n < 0) break
                                file.write(buffer, n)
                                end.push(buffer, n)
                            }
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        throw ApiException(ApiException.Kind.INVALID_RESPONSE, 200, cause = e)
                    }
                    val promised = response.headers[HttpHeaders.ContentLength]?.trim()?.toLongOrNull()
                    if ((promised != null && promised != end.bytesSeen) || !end.isComplete()) throw ApiException(ApiException.Kind.INVALID_RESPONSE, 200)
                    file.close()
                    file
                } catch (e: Throwable) {
                    // A half file never reaches the share sheet: whatever ended this (an early end, an error, the page left), it goes.
                    file.delete()
                    throw e
                }
            }
        } catch (e: ApiException) {
            throw e
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            throw ApiException(ApiException.Kind.NETWORK, cause = e)
        }
    }

    /** ADR 0019 section 6 (ADMIN): users, ordered by id. */
    suspend fun adminUsers(): List<AdminUser> = get("/api/admin/users")
    /** ADR 0046 section 5 (ADMIN): the Veiligheid page's states; 403 ADMIN_REQUIRED for a USER. */
    suspend fun adminSecurity(): AdminSecurity = get("/api/admin/security")
    suspend fun createUser(username: String, initialPassword: String, role: UserRole): AdminUser = post("/api/admin/users", UserCreateInput(username, initialPassword, role))
    suspend fun setUserDisabled(id: Long, disabled: Boolean) { sendJson(HttpMethod.Put, "/api/admin/users/$id/disabled", DisabledInput(disabled)) }
    suspend fun resetUserPassword(id: Long, initialPassword: String) { sendJson(HttpMethod.Put, "/api/admin/users/$id/password", InitialPasswordInput(initialPassword)) }
    suspend fun deleteUser(id: Long) { send(HttpMethod.Delete, "/api/admin/users/$id") { header(HttpHeaders.Origin, APP_ORIGIN) } }
    /** ADR 0049 section 3.2 (ADMIN): turns another person's second step off; they are logged out everywhere. 404 USER_NOT_FOUND. */
    suspend fun resetUserSecondFactor(id: Long) { send(HttpMethod.Delete, "/api/admin/users/$id/second-factor") { header(HttpHeaders.Origin, APP_ORIGIN) } }
    suspend fun dismissSetup() { send(HttpMethod.Post, "/api/setup/dismiss") { header(HttpHeaders.Origin, APP_ORIGIN) } }

    /** `week` = "2026-W49"; null = the current ISO week in the server's zone. */
    suspend fun week(week: String? = null): WeekResponse = get("/api/week") { if (week != null) parameter("week", week) }
    /** 202 with the plan id; 409 DRAFT_EXISTS and 400 PAST_WEEK are [ApiException]s with that code. [language] is the app language (R5). */
    suspend fun draftWeek(week: String, language: String?): DraftStarted = post("/api/week/draft", DraftInput(week, language))
    suspend fun acceptPlan(id: Long): WeekResponse = postNoBody("/api/week/plans/$id/accept")
    suspend fun discardPlan(id: Long) { send(HttpMethod.Post, "/api/week/plans/$id/discard") { header(HttpHeaders.Origin, APP_ORIGIN) } }
    /** ADR 0051 H24: "Niet deze week": 204; discards only a DRAFT (409 NOT_A_DRAFT: taken elsewhere), 404 PLAN_NOT_FOUND. */
    suspend fun skipPlan(id: Long) { send(HttpMethod.Post, "/api/week/plans/$id/skip") { header(HttpHeaders.Origin, APP_ORIGIN) } }
    /** ADR 0051 H24: "Bekijk in Week": 204, the first call stamps the plan as looked at; losing it costs nothing. */
    suspend fun lookedAtPlan(id: Long) { send(HttpMethod.Put, "/api/week/plans/$id/looked") { header(HttpHeaders.Origin, APP_ORIGIN) } }
    /** ADR 0051 H25: "Toch niet" / "Toch bekijken": the 200 week; [answer] is `TAKEN` or `SKIPPED`. 409 NOT_A_DRAFT, UNDO_OVER, DRAFT_EXISTS, PLAN_IN_USE; 404 PLAN_NOT_FOUND. */
    suspend fun reopenPlan(id: Long, answer: String): WeekResponse = post("/api/week/plans/$id/reopen", ReopenInput(answer))
    /** R7: re-sends the meals not yet DONE; 202 without a body, 409 NOT_ACCEPTED. */
    suspend fun retryMealieSync(id: Long) { send(HttpMethod.Post, "/api/week/plans/$id/mealie-sync") { header(HttpHeaders.Origin, APP_ORIGIN) } }
    suspend fun setWorkoutStatus(id: Long, status: ItemStatus): PlannedWorkout =
        call(HttpMethod.Patch, "/api/week/workouts/$id") {
            header(HttpHeaders.Origin, APP_ORIGIN)
            contentType(ContentType.Application.Json)
            setBody(WorkoutStatusInput(status))
        }
    /** ADR 0025 A15: the status of an item that is not a plan row (`fx:<date>:<HH:mm>`, `ov:<id>`); the id carries ':' and is encoded. */
    suspend fun setOccurrenceStatus(occurrenceId: String, status: ItemStatus): PlannedWorkout =
        call(HttpMethod.Patch, "/api/week/occurrences/${occurrenceId.encodeURLParameter()}") {
            header(HttpHeaders.Origin, APP_ORIGIN)
            contentType(ContentType.Application.Json)
            setBody(WorkoutStatusInput(status))
        }
    /**
     * ADR 0021 R44: the person's own "Verplaats naar…": 200 the week with an OPEN USER proposal | 400 | 404 PLANNED_WORKOUT_NOT_FOUND |
     * 409 NOT_ACCEPTED or PROPOSAL_OPEN | 422 MOVE_NOT_VALID (all [ApiException]s with that code).
     */
    suspend fun moveItem(id: Long, date: String): WeekResponse = post("/api/week/workouts/$id/move", MoveInput(date))
    suspend fun acceptProposal(id: Long): WeekResponse = postNoBody("/api/coach/proposals/$id/accept")
    suspend fun dismissProposal(id: Long) { send(HttpMethod.Post, "/api/coach/proposals/$id/dismiss") { header(HttpHeaders.Origin, APP_ORIGIN) } }

    /** ADR 0025 §5: 200 the card (DONE) | 404 ACTION_NOT_FOUND | 409 ACTION_CLOSED | 422 ACTION_INVALID. */
    suspend fun acceptAction(id: Long): ActionAnswer = postNoBody("/api/coach/actions/$id/accept")
    /** 200 the card (DISMISSED) | 404 | 409. */
    suspend fun dismissAction(id: Long): ActionAnswer = postNoBody("/api/coach/actions/$id/dismiss")

    // ---- ADR 0026 section 5: the workout builder and the coach's focus ----

    /** [lang] `nl` or `en` picks the instruction language (ruling B1); null = the profile's. */
    suspend fun workoutTemplates(lang: String? = null): WorkoutTemplates = get("/api/workouts/templates") { if (lang != null) parameter("lang", lang) }
    /** 200 (library steps enriched with `photos` and `instructions`) | 404 WORKOUT_NOT_FOUND. */
    suspend fun workoutTemplate(id: Long, lang: String? = null): WorkoutTemplate = get("/api/workouts/templates/$id") { if (lang != null) parameter("lang", lang) }
    /**
     * PATCH: only the given fields go (absent = unchanged); [steps] is the WHOLE array and carries the stored fields only (no photos,
     * no instructions). 200 | 400 INVALID_WORKOUT (+ the `field` on the exception) | 404.
     */
    suspend fun patchWorkoutTemplate(id: Long, name: String? = null, minutes: Int? = null, steps: List<WorkoutStep>? = null): WorkoutTemplate {
        val body = buildJsonObject {
            if (name != null) put("name", JsonPrimitive(name))
            if (minutes != null) put("minutes", JsonPrimitive(minutes))
            if (steps != null) put("steps", ApiJson.encodeToJsonElement(kotlinx.serialization.builtins.ListSerializer(WorkoutStepInput.serializer()), steps.map { it.toInput() }))
        }
        return call(HttpMethod.Patch, "/api/workouts/templates/$id") {
            header(HttpHeaders.Origin, APP_ORIGIN)
            contentType(ContentType.Application.Json)
            setBody(body)
        }
    }
    /** 204 (fixed sessions pointing to it lose their `workoutId`) | 404. */
    suspend fun deleteWorkoutTemplate(id: Long) { send(HttpMethod.Delete, "/api/workouts/templates/$id") { header(HttpHeaders.Origin, APP_ORIGIN) } }
    suspend fun coachFocus(): CoachFocusList = get("/api/coach/focus")
    /** 200 the closed focus | 404. `{}` without an outcome. */
    suspend fun closeFocus(id: Long, outcome: String? = null): CoachFocus =
        call(HttpMethod.Post, "/api/coach/focus/$id/close") {
            header(HttpHeaders.Origin, APP_ORIGIN)
            contentType(ContentType.Application.Json)
            setBody(buildJsonObject { if (!outcome.isNullOrBlank()) put("outcome", JsonPrimitive(outcome)) })
        }

    suspend fun coachMessages(before: Long? = null, limit: Int = 30): CoachMessages = get("/api/coach/messages") {
        if (before != null) parameter("before", before)
        parameter("limit", limit)
    }
    /** Synchronous up to the model's timeout: this request waits 120 s ([CHAT_TIMEOUT_MS]). 409 COACH_DISABLED, 503 COACH_UNAVAILABLE, 429 COACH_DAILY_LIMIT, 502 COACH_FAILED. */
    suspend fun postCoachMessage(text: String, language: String?, photo: PhotoInput? = null): ChatReply =
        call(HttpMethod.Post, "/api/coach/messages") {
            header(HttpHeaders.Origin, APP_ORIGIN)
            contentType(ContentType.Application.Json)
            // ADR 0029 section 5: `photo` is in the body only when there is one; `text` may then be empty. 400 PHOTO_INVALID, 422 PHOTO_UNSUPPORTED.
            setBody(withoutNullPhoto(ApiJson.encodeToJsonElement(ChatInput.serializer(), ChatInput(text, language, photo)).jsonObject))
            // Ktor's Darwin engine maps only the SOCKET timeout to NSURLRequest.timeoutInterval (default 60 s): set both (R24.7).
            timeout { requestTimeoutMillis = CHAT_TIMEOUT_MS; socketTimeoutMillis = CHAT_TIMEOUT_MS }
        }

    /** R37: the coach opens the intake in an empty conversation; `reply` is null when nothing was opened. Same timeout rules as the chat POST. */
    suspend fun openCoachChat(language: String?): OpenReply = openCoach(OpenInput(language))

    /** ADR 0025 ruling A10: the coach asks today's open check-in questions (`intent` = `CHECKIN`); `reply` is null when nothing is open. */
    suspend fun openCoachCheckin(language: String?): OpenReply = openCoach(OpenIntentInput(language, "CHECKIN"))

    private suspend inline fun <reified B : Any> openCoach(input: B): OpenReply =
        call(HttpMethod.Post, "/api/coach/messages/open") {
            header(HttpHeaders.Origin, APP_ORIGIN)
            contentType(ContentType.Application.Json)
            setBody(input)
            timeout { requestTimeoutMillis = CHAT_TIMEOUT_MS; socketTimeoutMillis = CHAT_TIMEOUT_MS }
        }

    // ---- ADR 0022: the food log and the daily target ----

    /** `date` "2026-11-30"; null = the server's today. */
    suspend fun food(date: String? = null): FoodDay = get("/api/food") { if (date != null) parameter("date", date) }
    /** 201 the entry | 400 INVALID_NUTRITION (+field), INVALID_SOURCE. */
    suspend fun addFoodEntry(input: FoodEntryInput): FoodEntry = post("/api/food/entries", input)
    /** ADR 0022 F20: copies `from`'s [slot] to [date]'s slot in one transaction. 201 the created entries | 409 COPY_STALE | 400 INVALID_DATE. */
    suspend fun copyFood(date: String, from: String, slot: MealSlot): List<FoodEntry> =
        post<FoodCopyInput, FoodCopyResponse>("/api/food/days/${date.encodeURLPathPart()}/copy", FoodCopyInput(from, slot)).entries
    /**
     * ADR 0022 F36.5: the person's saved meals. 200 | 404 on an older server (no list, no save verb: the store decides, D97 3).
     */
    suspend fun savedMeals(): SavedMeals = get("/api/food/meals")
    /** 201 the meal | 400 INVALID_NUTRITION (field `name`), INVALID_PARAMETER | 409 MEAL_STALE, SAVED_MEAL_NAME_TAKEN, SAVED_MEAL_LIMIT. */
    suspend fun saveMeal(input: SavedMealSaveInput): SavedMeal = post("/api/food/meals", input)
    /** 200 the meal | 400 INVALID_NUTRITION, INVALID_PARAMETER | 404 SAVED_MEAL_NOT_FOUND | 409 SAVED_MEAL_NAME_TAKEN. */
    suspend fun putSavedMeal(id: Long, input: SavedMealPutInput): SavedMeal = put("/api/food/meals/$id", input)
    /** 204 | 404 SAVED_MEAL_NOT_FOUND. */
    suspend fun deleteSavedMeal(id: Long) { send(HttpMethod.Delete, "/api/food/meals/$id") { header(HttpHeaders.Origin, APP_ORIGIN) } }
    /** 201 the created entries | 400 INVALID_DATE, INVALID_PARAMETER, INVALID_NUTRITION | 404 SAVED_MEAL_NOT_FOUND. */
    suspend fun logSavedMeal(date: String, input: SavedMealLogInput): List<FoodEntry> =
        post<SavedMealLogInput, SavedMealLogResponse>("/api/food/days/${date.encodeURLPathPart()}/meals", input).entries
    /** 200 | 400 | 404 ENTRY_NOT_FOUND. */
    suspend fun patchFoodEntry(id: Long, input: FoodEntryInput): FoodEntry =
        call(HttpMethod.Patch, "/api/food/entries/$id") { header(HttpHeaders.Origin, APP_ORIGIN); contentType(ContentType.Application.Json); setBody(input) }
    /** A Garmin item: only `hidden` (ADR 0022 section 7). */
    suspend fun hideFoodEntry(id: Long, hidden: Boolean): FoodEntry =
        call(HttpMethod.Patch, "/api/food/entries/$id") { header(HttpHeaders.Origin, APP_ORIGIN); contentType(ContentType.Application.Json); setBody(FoodHiddenInput(hidden)) }
    /** 204 | 404 ENTRY_NOT_FOUND. */
    suspend fun deleteFoodEntry(id: Long) { send(HttpMethod.Delete, "/api/food/entries/$id") { header(HttpHeaders.Origin, APP_ORIGIN) } }
    /** 204. */
    suspend fun putFoodDay(date: String, incomplete: Boolean) { sendJson(HttpMethod.Put, "/api/food/days/${date.encodeURLPathPart()}", FoodDayInput(incomplete)) }
    /** ADR 0022 F38: `{"complete": …}` only. */
    suspend fun putFoodDayComplete(date: String, complete: Boolean) { sendJson(HttpMethod.Put, "/api/food/days/${date.encodeURLPathPart()}", FoodDayCompleteInput(complete)) }
    /** ADR 0022 F35: marks a plan or fixed meal of [date] "Niet gegeten" (or puts it back). 204 | 400 INVALID_PARAMETER/INVALID_DATE | 404 MEAL_NOT_FOUND. */
    suspend fun setFoodMealSkipped(date: String, meal: PlannedMealItem, skipped: Boolean) {
        val path = "/api/food/days/${date.encodeURLPathPart()}/skips"
        val fixed = meal.fixedMealId
        if (fixed != null) sendJson(HttpMethod.Put, path, FoodFixedSkipInput(fixed, skipped))
        else {
            // F35.5c: a plan meal with neither id is malformed: no request, the row shows its failure line.
            val planned = meal.plannedMealId ?: throw ApiException(ApiException.Kind.INVALID_RESPONSE)
            sendJson(HttpMethod.Put, path, FoodPlannedSkipInput(planned, skipped))
        }
    }
    /** 200 | 404 PRODUCT_NOT_FOUND | 429 FOOD_RATE_LIMIT | 502 FOOD_SOURCE_UNAVAILABLE. */
    suspend fun foodProductByBarcode(code: String): FoodProduct = get("/api/food/products/barcode/${code.encodeURLPathPart()}") {
        // The person waits at the scanner's step: give up after 8 s (both timeouts: the Darwin engine maps only the socket one, R24.7).
        timeout { requestTimeoutMillis = BARCODE_TIMEOUT_MS; socketTimeoutMillis = BARCODE_TIMEOUT_MS }
    }
    /** ADR 0022 F28.3: the person's own products, by name (no external call). */
    suspend fun ownProducts(): OwnProducts = get("/api/food/own-products")
    /** 201 the product | 400 INVALID_NUTRITION (+field) | 409 BARCODE_TAKEN | 409 OWN_PRODUCT_LIMIT. */
    suspend fun createOwnProduct(input: OwnProductInput): FoodProduct = post("/api/food/own-products", input)
    /** 200 | 400 | 404 OWN_PRODUCT_NOT_FOUND | 409 BARCODE_TAKEN (full replace). */
    suspend fun updateOwnProduct(id: Long, input: OwnProductInput): FoodProduct = put("/api/food/own-products/$id", input)
    /** 204 | 404 OWN_PRODUCT_NOT_FOUND. */
    suspend fun deleteOwnProduct(id: Long) { send(HttpMethod.Delete, "/api/food/own-products/$id") { header(HttpHeaders.Origin, APP_ORIGIN) } }
    /** 200 (max 20) | 400 QUERY_TOO_SHORT | 429 FOOD_RATE_LIMIT | 502 FOOD_SOURCE_UNAVAILABLE. */
    suspend fun foodProducts(query: String): FoodProducts = get("/api/food/products") { parameter("q", query) }
    /** F1.1: the user's Mealie recipes (no external call). */
    suspend fun foodRecipes(query: String): FoodRecipes = get("/api/food/recipes") { parameter("q", query) }
    /** F1.2: recently added items (no external call). */
    suspend fun foodRecent(limit: Int = 20): FoodRecent = get("/api/food/recent") { parameter("limit", limit) }
    /** ADR 0030 section 5: the fixed list of portion words, both languages (no user data). */
    suspend fun foodPortions(): PortionList = get("/api/food/portions")
    /** 200 (stores nothing) | 409 COACH_DISABLED | 503 COACH_UNAVAILABLE | 429 ESTIMATE_DAILY_LIMIT | 502 ESTIMATE_FAILED. The model may take 30 s: this request waits 60 s. */
    suspend fun foodEstimate(text: String, language: String, photo: PhotoInput? = null): EstimateResponse =
        call(HttpMethod.Post, "/api/food/estimate") {
            header(HttpHeaders.Origin, APP_ORIGIN)
            contentType(ContentType.Application.Json)
            // ADR 0029 section 5: `photo` only when there is one (then `text` may be empty); 400 PHOTO_INVALID | 422 PHOTO_UNSUPPORTED.
            setBody(withoutNullPhoto(ApiJson.encodeToJsonElement(EstimateInput.serializer(), EstimateInput(text, language, photo)).jsonObject))
            timeout { requestTimeoutMillis = ESTIMATE_TIMEOUT_MS; socketTimeoutMillis = ESTIMATE_TIMEOUT_MS }
        }

    /**
     * ADR 0022 F32: the unknown macros of one QUICK or ESTIMATE entry, estimated to fit its kcal; stores nothing. 200 | 400 INVALID_PARAMETER | 404 ENTRY_NOT_FOUND (a 404
     * without a code: an older server) | 409 MACROS_KNOWN, COACH_DISABLED | 422 MACROS_NOT_ESTIMATED | 429 ESTIMATE_DAILY_LIMIT | 502 ESTIMATE_FAILED |
     * 503 COACH_UNAVAILABLE, MODEL_BUSY. The model may take 30 s: this request waits 60 s like [foodEstimate].
     */
    suspend fun estimateMacros(id: Long, language: String): MacroEstimate =
        call(HttpMethod.Post, "/api/food/entries/$id/estimate-macros") {
            header(HttpHeaders.Origin, APP_ORIGIN)
            contentType(ContentType.Application.Json)
            setBody(ApiJson.encodeToJsonElement(MacroEstimateInput.serializer(), MacroEstimateInput(language)))
            timeout { requestTimeoutMillis = ESTIMATE_TIMEOUT_MS; socketTimeoutMillis = ESTIMATE_TIMEOUT_MS }
        }

    /**
     * ADR 0022 F34.2: the unknown macros of one fixed-meal item, estimated to fit its kcal; stateless, stores nothing. 200 | 400 INVALID_PARAMETER,
     * INVALID_NUTRITION (+field), INVALID_FORMAT | 404 without a code (an older server) | 409 MACROS_KNOWN, COACH_DISABLED | 422 MACROS_NOT_ESTIMATED |
     * 429 ESTIMATE_DAILY_LIMIT | 502 ESTIMATE_FAILED | 503 COACH_UNAVAILABLE, MODEL_BUSY. Waits 60 s like [estimateMacros].
     */
    suspend fun estimateItemMacros(item: FixedMealItem, language: String): MacroEstimate =
        call(HttpMethod.Post, "/api/food/estimate-macros") {
            header(HttpHeaders.Origin, APP_ORIGIN)
            contentType(ContentType.Application.Json)
            setBody(ApiJson.encodeToJsonElement(ItemMacroEstimateInput.serializer(), ItemMacroEstimateInput(language, item)))
            timeout { requestTimeoutMillis = ESTIMATE_TIMEOUT_MS; socketTimeoutMillis = ESTIMATE_TIMEOUT_MS }
        }

    // ---- ADR 0032: feedback as a GitHub issue ----

    /** 200 {available, screenshots, dailyLimit}. */
    suspend fun feedback(): FeedbackInfo = get("/api/feedback")

    /**
     * 204 | 400 INVALID_PARAMETER | 400 PHOTO_INVALID | 429 FEEDBACK_DAILY_LIMIT | 502 FEEDBACK_FAILED | 503 FEEDBACK_UNAVAILABLE. The body carries
     * `page` and `appVersion` (null stays null) and `screenshot` only when there is one.
     */
    suspend fun sendFeedback(body: FeedbackBody) {
        val json = ApiJson.encodeToJsonElement(FeedbackBody.serializer(), body).jsonObject
        sendJson(HttpMethod.Post, "/api/feedback", if (json["screenshot"] is JsonNull) JsonObject(json - "screenshot") else json)
    }

    private fun withoutNullPhoto(body: JsonObject): JsonObject = if (body["photo"] is JsonNull) JsonObject(body - "photo") else body

    suspend fun foodTargetHistory(weeks: Int = 8): TargetHistory = get("/api/food/target/history") { parameter("weeks", weeks) }

    /** The absolute address of a server path from a payload (a photo): the configured server address in front. */
    fun url(path: String): String = if (path.startsWith("http://") || path.startsWith("https://")) path else base + path

    /** The bytes of a photo from a payload's server path (JPEG); network and error answers throw [ApiException]. */
    suspend fun photo(path: String): ByteArray {
        val sent = tokens?.get()
        val response: HttpResponse = try {
            http.request(url(path)) {
                method = HttpMethod.Get
                header(HttpHeaders.Accept, "image/jpeg, image/*")
                bearer(sent)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            throw ApiException(ApiException.Kind.NETWORK, cause = e)
        }
        if (!response.status.isSuccess()) {
            val code = problemCode(response)
            dropSession(response.status.value, code, sent)
            throw ApiException(ApiException.Kind.HTTP, response.status.value, code)
        }
        return try {
            response.body<ByteArray>()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            throw ApiException(ApiException.Kind.INVALID_RESPONSE, response.status.value, cause = e)
        }
    }

    private fun HttpRequestBuilder.bearer(token: String?) {
        if (token != null) header(HttpHeaders.Authorization, "Bearer $token")
    }

    /** A 401 UNAUTHENTICATED ends the session on this device (ADR 0018); any other 401 is an ordinary error. */
    private fun dropSession(status: Int, code: String?, sent: String?) {
        // A late answer to a request sent before a new login must not end the new session.
        if (status == 401 && code == UNAUTHENTICATED && tokens?.get() == sent) {
            tokens?.clear()
            onUnauthenticated()
        }
        // ADR 0019 U9: the user must choose their own password first; the token stays so that logout still works.
        if (status == 403 && code == PASSWORD_CHANGE_REQUIRED) onPasswordChangeRequired()
    }

    private suspend fun problemCode(response: HttpResponse): String? = problem(response)?.code

    private suspend fun problem(response: HttpResponse): Problem? = try {
        ApiJson.decodeFromString(Problem.serializer(), response.bodyAsText())
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }

    private suspend inline fun <reified T> get(path: String, crossinline block: HttpRequestBuilder.() -> Unit = {}): T =
        call(HttpMethod.Get, path) { block() }

    private suspend inline fun <reified B : Any, reified T> put(path: String, body: B, crossinline more: HttpRequestBuilder.() -> Unit = {}): T =
        call(HttpMethod.Put, path) {
            header(HttpHeaders.Origin, APP_ORIGIN)
            contentType(ContentType.Application.Json)
            setBody(body)
            more()
        }

    private suspend inline fun <reified B : Any, reified T> post(path: String, body: B, crossinline more: HttpRequestBuilder.() -> Unit = {}): T =
        call(HttpMethod.Post, path) {
            header(HttpHeaders.Origin, APP_ORIGIN)
            contentType(ContentType.Application.Json)
            setBody(body)
            more()
        }

    /** A write whose answer has no body (204). */
    private suspend inline fun <reified B : Any> sendJson(method: HttpMethod, path: String, body: B) {
        send(method, path) {
            header(HttpHeaders.Origin, APP_ORIGIN)
            contentType(ContentType.Application.Json)
            setBody(body)
        }
    }

    private suspend inline fun <reified T> postNoBody(path: String): T =
        call(HttpMethod.Post, path) { header(HttpHeaders.Origin, APP_ORIGIN) }

    private suspend inline fun <reified T> putNoBody(path: String): T =
        call(HttpMethod.Put, path) { header(HttpHeaders.Origin, APP_ORIGIN) }

    private suspend inline fun <reified T> delete(path: String): T =
        call(HttpMethod.Delete, path) { header(HttpHeaders.Origin, APP_ORIGIN) }

    private suspend inline fun send(method: HttpMethod, path: String, crossinline block: HttpRequestBuilder.() -> Unit): HttpResponse {
        val sent = tokens?.get()
        val response: HttpResponse = try {
            http.request(base + path) {
                this.method = method
                header(HttpHeaders.Accept, ContentType.Application.Json.toString())
                bearer(sent)
                block()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            throw ApiException(ApiException.Kind.NETWORK, cause = e)
        }
        if (!response.status.isSuccess()) {
            val problem = problem(response)
            val code = problem?.code
            dropSession(response.status.value, code, sent)
            val retry = response.headers[HttpHeaders.RetryAfter]?.trim()?.toLongOrNull()
            throw ApiException(ApiException.Kind.HTTP, response.status.value, code, retryAfterSeconds = retry, field = problem?.field)
        }
        return response
    }

    private suspend inline fun <reified T> call(method: HttpMethod, path: String, crossinline block: HttpRequestBuilder.() -> Unit): T {
        val response = send(method, path, block)
        return try {
            response.body<T>()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Ktor wraps a SerializationException in a JsonConvertException: any decoding failure is an invalid response.
            throw ApiException(ApiException.Kind.INVALID_RESPONSE, response.status.value, cause = e)
        }
    }
}
