package dev.garmincoach.app.coach

import dev.garmincoach.app.auth.AuthRepository
import dev.garmincoach.app.coach.model.FakeLanguageModel
import dev.garmincoach.app.coach.model.NotConfiguredLanguageModel
import dev.garmincoach.app.coach.model.OpenAiCompatibleLanguageModel
import dev.garmincoach.app.coach.model.Pause
import dev.garmincoach.app.coach.model.ResilientLanguageModel
import dev.garmincoach.app.config.CoachProperties
import dev.garmincoach.app.integrations.HttpReply
import dev.garmincoach.app.integrations.IntegrationError
import dev.garmincoach.app.integrations.IntegrationException
import dev.garmincoach.app.integrations.OutboundException
import dev.garmincoach.app.integrations.OutboundHttp
import dev.garmincoach.app.integrations.SecretCipher
import dev.garmincoach.app.integrations.SecretsKeyProvider
import dev.garmincoach.app.integrations.SecretsState
import dev.garmincoach.app.integrations.UrlPolicy
import dev.garmincoach.app.persistence.ConnectionRow
import dev.garmincoach.app.persistence.JdbcCoachConnectionRepository
import dev.garmincoach.app.persistence.JdbcIntegrationRepository
import dev.garmincoach.app.persistence.UserScope
import dev.garmincoach.core.coach.port.LanguageModel
import dev.garmincoach.core.coach.port.LanguageModels
import dev.garmincoach.core.model.UserId
import org.slf4j.LoggerFactory
import tools.jackson.databind.json.JsonMapper
import java.net.URI
import java.time.Clock
import java.time.Instant
import java.util.UUID

/** `PUT /api/coach/connection` (ADR 0021 R16.3). `toString` hides the key. A null [apiKey] keeps the stored one. */
data class CoachConnectionInput(
    val provider: String?,
    val baseUrl: String?,
    val model: String?,
    val providerName: String?,
    val apiKey: String?,
    val structuredOutput: Boolean?,
    /** R39.2: null or blank = no backup model; equal to [model] = none. */
    val fallbackModel: String? = null,
    /** R39 review: the request did not carry the field (an older client): keep the stored backup, ignore [fallbackModel]. */
    val keepFallback: Boolean = false,
) {
    override fun toString() = "CoachConnectionInput(***)"
}

data class LastCheck(val ok: Boolean, val at: Instant?, val errorCode: String?)

/** `GET /api/coach/connection` (R16.3): never the key, only whether one is set. */
data class CoachConnectionView(
    val provider: String,
    val baseUrl: String?,
    val model: String?,
    /** R39.2: the backup model (same server and key), null = none. */
    val fallbackModel: String?,
    val providerName: String?,
    val apiKeySet: Boolean,
    val structuredOutput: Boolean,
    /** ENV: configured in the server environment (the owner only), read-only; UI: linked by the user; null: not linked. */
    val managedBy: String?,
    val lastCheck: LastCheck?,
)

/**
 * Each user's own language model (ADR 0021 R16), and the one place that turns a connection into a [LanguageModel].
 * A user's key is only ever used for that user's calls (R16.1): [model] reads the row of the user it is given and never
 * falls back to another user's or a server key. The OWNER's environment configuration (R16.2) is read-only (`managedBy:
 * ENV`). Keys are sealed with the secrets key like every integration secret (R15.1) and opened only for one call.
 * Nothing here logs or returns a key, and error texts are fixed.
 */
class CoachConnectionService(
    private val repository: JdbcCoachConnectionRepository,
    private val integrations: JdbcIntegrationRepository,
    private val secrets: SecretsKeyProvider,
    private val urls: UrlPolicy,
    private val checkHttp: OutboundHttp,
    private val modelHttp: OutboundHttp,
    private val users: AuthRepository,
    private val properties: CoachProperties,
    private val mapper: JsonMapper,
    private val clock: Clock,
    /** The pause before the retry of R39.3; tests pass one that does not sleep. */
    private val pause: Pause = Pause.SLEEP,
) : LanguageModels {

    // ------------------------------------------------------------------------------------------------ reading

    private fun managedByEnv(userId: UserId): Boolean = properties.configured && users.findOwner()?.id == userId.value

    /** What `GET /api/coach/connection` and `PUT` answer. */
    fun view(userId: UserId): CoachConnectionView = UserScope.run(userId.value) {
        if (managedByEnv(userId)) {
            return@run CoachConnectionView(
                provider = properties.provider, baseUrl = properties.baseUrl?.takeIf { it.isNotBlank() }, model = properties.model?.takeIf { it.isNotBlank() },
                fallbackModel = envFallback(), providerName = properties.providerName?.takeIf { it.isNotBlank() }, apiKeySet = !properties.apiKey.isNullOrBlank(),
                structuredOutput = properties.structuredOutput, managedBy = "ENV", lastCheck = null,
            )
        }
        val row = repository.find(userId) ?: return@run UNLINKED
        CoachConnectionView(
            provider = row.provider, baseUrl = row.baseUrl, model = row.model, fallbackModel = row.fallbackModel, providerName = row.providerName, apiKeySet = row.apiKeyRef != null,
            structuredOutput = row.structuredOutput, managedBy = "UI",
            lastCheck = row.lastCheckOk?.let { LastCheck(it, row.lastCheckAt, row.lastCheckError) },
        )
    }

    /** The model of [userId]: their own connection, or the owner's environment configuration; NOT_CONFIGURED otherwise (R16.4). */
    override fun forUser(userId: UserId): LanguageModel = UserScope.run(userId.value) {
        if (managedByEnv(userId)) return@run fromEnvironment()
        val row = repository.find(userId) ?: return@run NotConfiguredLanguageModel
        if (row.provider != OPENAI_COMPATIBLE) return@run NotConfiguredLanguageModel
        val base = urls.modelBase(row.baseUrl, checkHost = false) ?: return@run NotConfiguredLanguageModel
        val key = row.apiKeyRef?.let { open(userId, it) ?: return@run NotConfiguredLanguageModel } // a key that does not open: link again
        resilient(base, row.model, row.fallbackModel?.takeIf { it != row.model }, key, row.structuredOutput)
    }

    /** The adapter for [model] and, if any, [fallback] (same server and key, R39.1), behind the one wrapper of R39.3. */
    private fun resilient(base: URI, model: String, fallback: String?, key: String?, structuredOutput: Boolean): LanguageModel {
        val thinking = OpenAiCompatibleLanguageModel.acceptsReasoningEffort(base)
        val images = OpenAiCompatibleLanguageModel.acceptsImages(base, properties.imageHosts)
        fun adapter(name: String) = OpenAiCompatibleLanguageModel(base, name, key, structuredOutput, modelHttp, mapper, thinking, images)
        return ResilientLanguageModel(adapter(model), fallback?.let(::adapter), properties.timeout, clock, pause)
    }

    private fun envFallback(): String? = properties.fallbackModel.clean(MAX_MODEL_LENGTH)?.takeIf { it != properties.model?.trim() }

    private fun fromEnvironment(): LanguageModel = when (properties.provider) {
        FAKE -> FakeLanguageModel()
        OPENAI_COMPATIBLE -> {
            val base = urls.modelBase(properties.baseUrl, checkHost = false)
            val model = properties.model?.trim()?.takeIf { it.isNotEmpty() }
            if (base == null || model == null) NotConfiguredLanguageModel
            else resilient(base, model, envFallback(), properties.apiKey?.trim()?.takeIf { it.isNotEmpty() }, properties.structuredOutput)
        }
        else -> NotConfiguredLanguageModel
    }

    /** `provider`/`providerName` of the coach status (R4): the adapter id and the name clients show; `none` and null without a model. */
    fun summary(userId: UserId): Pair<String, String?> {
        val view = view(userId)
        return view.provider to view.providerName
    }

    private fun open(userId: UserId, ref: String): String? {
        val cipher = (secrets.state() as? SecretsState.Ready)?.cipher ?: return null
        return integrations.secret(userId, ref)?.let { cipher.open(it, userId.value, ref) }
    }

    // ------------------------------------------------------------------------------------------------ writing

    /**
     * Links or replaces the user's model after checking it with `GET {baseUrl}models` (R15.3). `provider: none` unlinks.
     * Check order: 503 (a key to store but no secrets key), 400, 409 (environment), then the check (422, 502).
     * @throws IntegrationException SECRETS_KEY_MISSING, INVALID_URL, INVALID_FORMAT, ENV_MANAGED, COACH_KEY_REJECTED, COACH_UNREACHABLE
     */
    fun save(userId: UserId, input: CoachConnectionInput): CoachConnectionView = UserScope.run(userId.value) {
        val provider = input.provider?.trim()
        if (provider == NONE) {
            if (managedByEnv(userId)) throw IntegrationException(IntegrationError.ENV_MANAGED)
            repository.delete(userId)
            return@run UNLINKED
        }
        val (base, newKey) = checkInputs(provider, input.baseUrl, input.apiKey)
        val cipher = if (newKey != null) cipher() else null
        val model = input.model.clean(MAX_MODEL_LENGTH) ?: throw IntegrationException(IntegrationError.INVALID_FORMAT)
        val sent = if (input.keepFallback) repository.find(userId)?.fallbackModel else input.fallbackModel
        val fallback = sent?.takeIf { it.isNotBlank() }?.let { it.clean(MAX_MODEL_LENGTH) ?: throw IntegrationException(IntegrationError.INVALID_FORMAT) }
            ?.takeIf { it != model }
        val providerName = input.providerName?.takeIf { it.isNotBlank() }?.let { it.clean(MAX_NAME_LENGTH) ?: throw IntegrationException(IntegrationError.INVALID_FORMAT) }
        if (managedByEnv(userId)) throw IntegrationException(IntegrationError.ENV_MANAGED)

        val key = keyFor(userId, base, newKey)
        check(base, key)

        val now = clock.instant()
        val ref = newKey?.let { UUID.randomUUID().toString() }
        val sealed = if (ref != null && cipher != null) ref to cipher.seal(newKey, userId.value, ref) else null
        repository.save(
            userId,
            ConnectionRow(OPENAI_COMPATIBLE, base.toString(), model, providerName, null, input.structuredOutput ?: true, true, now, null, fallback),
            sealed, now,
        )
        view(userId)
    }

    /**
     * `POST /api/coach/connection/models` (R34): the chat model ids of `GET {baseUrl}models`. Same checks and order as [save]
     * (503, 400, 409, then the call), the same key rule (R29.3), nothing is stored.
     * @throws IntegrationException SECRETS_KEY_MISSING, INVALID_URL, INVALID_FORMAT, ENV_MANAGED, COACH_KEY_REJECTED, COACH_UNREACHABLE
     */
    fun listModels(userId: UserId, provider: String?, baseUrl: String?, apiKey: String?): List<String> = UserScope.run(userId.value) {
        val (base, newKey) = checkInputs(provider, baseUrl, apiKey)
        if (managedByEnv(userId)) throw IntegrationException(IntegrationError.ENV_MANAGED)
        val reply = check(base, keyFor(userId, base, newKey))
        val ids = try {
            mapper.readTree(reply.body).get("data")?.takeIf { it.isArray }?.mapNotNull { it.get("id")?.takeIf { id -> id.isString }?.asString() }
        } catch (_: Exception) {
            null
        }
        if (ids == null) {
            log.info("Language model list failed: MALFORMED")
            throw IntegrationException(IntegrationError.COACH_UNREACHABLE)
        }
        ids.mapNotNull { it.removePrefix(MODELS_PREFIX).clean(MAX_MODEL_LENGTH) }
            .filter { id -> NOT_CHAT.none { id.lowercase().contains(it) } }
            .distinct().sorted().take(MAX_LISTED)
    }

    /**
     * The inputs shared by [save] and [listModels], in the contract's order: 503 (a typed key but no secrets key), then 400 for the
     * provider, the address and the key. A key is visible ASCII (R29.3): anything else (a zero-width space, a line break) never reaches
     * the HTTP client. Returns the base URI and the typed key (null: none or blank).
     */
    private fun checkInputs(provider: String?, baseUrl: String?, apiKey: String?): Pair<URI, String?> {
        val newKey = apiKey?.takeIf { it.isNotBlank() }
        if (newKey != null) cipher()
        if (provider?.trim() != OPENAI_COMPATIBLE) throw IntegrationException(IntegrationError.INVALID_FORMAT)
        val base = urls.modelBase(baseUrl) ?: throw IntegrationException(IntegrationError.INVALID_URL)
        if (newKey != null && (newKey.length > MAX_KEY_LENGTH || !newKey.all { it.code in VISIBLE_ASCII })) throw IntegrationException(IntegrationError.INVALID_FORMAT)
        return base to newKey
    }

    /** The key for a call to [base]: a new one, or the stored one only for the same server (R29.3); a stored key that is dead means INVALID_FORMAT. */
    private fun keyFor(userId: UserId, base: URI, newKey: String?): String? {
        if (newKey != null) return newKey
        val stored = repository.find(userId)
        if (stored?.apiKeyRef == null) return null
        // `apiKey: null` keeps the stored key only for the SAME server (scheme, host, port), so a stolen session cannot
        // point the connection at its own host and collect the key (R29.3). A stored key that no longer opens is not kept
        // either (no dead reference stays behind): in both cases a key has to be entered again, else the user unlinks.
        val sameServer = urls.modelBase(stored.baseUrl, checkHost = false)?.let { sameServer(it, base) } == true
        return (if (sameServer) open(userId, stored.apiKeyRef) else null) ?: throw IntegrationException(IntegrationError.INVALID_FORMAT)
    }

    /** @throws IntegrationException ENV_MANAGED */
    fun delete(userId: UserId) = UserScope.run(userId.value) {
        if (managedByEnv(userId)) throw IntegrationException(IntegrationError.ENV_MANAGED)
        repository.delete(userId)
    }

    /** `GET {base}models` with the Bearer key: 401/403 reject the key, anything but 2xx else is unreachable. The text of an answer is never kept. */
    private fun check(base: URI, key: String?): HttpReply {
        val headers = buildMap {
            put("Accept", "application/json")
            key?.let { put("Authorization", "Bearer $it") }
        }
        val reply = try {
            checkHttp.send("GET", base.resolve("models"), headers)
        } catch (e: OutboundException) {
            log.info("Language model check failed: {}", e.kind.name)
            throw IntegrationException(IntegrationError.COACH_UNREACHABLE)
        }
        return when {
            reply.status in 200..299 -> reply
            reply.status == 401 || reply.status == 403 -> throw IntegrationException(IntegrationError.COACH_KEY_REJECTED)
            else -> throw IntegrationException(IntegrationError.COACH_UNREACHABLE)
        }
    }

    private fun sameServer(a: URI, b: URI): Boolean =
        a.scheme.equals(b.scheme, ignoreCase = true) && a.host.equals(b.host, ignoreCase = true) && port(a) == port(b)

    private fun port(uri: URI): Int = if (uri.port >= 0) uri.port else if (uri.scheme.equals("https", ignoreCase = true)) HTTPS_PORT else HTTP_PORT

    private fun cipher(): SecretCipher =
        (secrets.state() as? SecretsState.Ready)?.cipher ?: throw IntegrationException(IntegrationError.SECRETS_KEY_MISSING)

    private fun String?.clean(max: Int): String? = this?.trim()?.takeIf { it.isNotEmpty() && it.length <= max && it.none(Char::isISOControl) }

    companion object {
        const val OPENAI_COMPATIBLE = "openai-compatible"
        const val FAKE = "fake"
        const val NONE = "none"
        private const val MAX_MODEL_LENGTH = 200
        private const val MAX_NAME_LENGTH = 80
        private const val MAX_LISTED = 200
        private const val MODELS_PREFIX = "models/"
        private val NOT_CHAT = listOf("embedding", "embed", "imagen", "veo", "tts", "aqa")
        private const val MAX_KEY_LENGTH = 4096
        private val VISIBLE_ASCII = 0x21..0x7E
        private const val HTTPS_PORT = 443
        private const val HTTP_PORT = 80

        /** `provider: none` and `structuredOutput: false`: nothing is linked (R16.3). */
        val UNLINKED = CoachConnectionView(NONE, null, null, null, null, apiKeySet = false, structuredOutput = false, managedBy = null, lastCheck = null)

        private val log = LoggerFactory.getLogger(CoachConnectionService::class.java)
    }
}
