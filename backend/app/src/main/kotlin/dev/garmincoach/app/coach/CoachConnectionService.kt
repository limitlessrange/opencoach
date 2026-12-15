package dev.garmincoach.app.coach

import dev.garmincoach.app.auth.AuthRepository
import dev.garmincoach.app.coach.cost.CoachCostService
import dev.garmincoach.app.coach.cost.Cost
import dev.garmincoach.app.coach.cost.OwnPrice
import dev.garmincoach.app.coach.cost.Price
import dev.garmincoach.app.coach.cost.PriceSource
import dev.garmincoach.app.coach.cost.plain
import dev.garmincoach.app.coach.model.FakeLanguageModel
import dev.garmincoach.app.coach.model.MeteredLanguageModel
import dev.garmincoach.app.coach.model.ModelUsageRecorder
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
import java.math.BigDecimal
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
    /** ADR 0043 C10: the price of [model] as sent; [PriceInput.ABSENT] keeps the stored one (dropped when the model changes). */
    val price: PriceInput = PriceInput.ABSENT,
) {
    override fun toString() = "CoachConnectionInput(***)"
}

/**
 * ADR 0043 C10: the two price fields of a PUT or an estimate request, in USD per million tokens. [sent] = at least one of the keys was in the body;
 * both null (sent) = clear; [malformed] = a value that is not a JSON number.
 */
data class PriceInput(val input: BigDecimal?, val output: BigDecimal?, val sent: Boolean, val malformed: Boolean = false) {
    /**
     * The price to use, null when none: both null is none; otherwise both must be numbers from 0 to 1000 with at most 4 decimals.
     * @throws IntegrationException INVALID_FORMAT
     */
    fun validated(): Price? {
        if (malformed || (input == null) != (output == null)) throw IntegrationException(IntegrationError.INVALID_FORMAT)
        if (input == null || output == null) return null
        if (listOf(input, output).any { it < BigDecimal.ZERO || it > MAX_PRICE || it.stripTrailingZeros().scale() > MAX_DECIMALS }) throw IntegrationException(IntegrationError.INVALID_FORMAT)
        return Price(input, output)
    }

    companion object {
        val ABSENT = PriceInput(null, null, sent = false)
        val MAX_PRICE = BigDecimal(1000)
        private const val MAX_DECIMALS = 4
    }
}

/** `price` of the connection view: the user's (UI) or the server's (ENV) price of the main model, USD per million tokens. */
data class ModelPriceView(val inputUsdPerMillion: BigDecimal, val outputUsdPerMillion: BigDecimal)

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
    /** ADR 0043 C9: the user's or ENV price of [model]; null = none set. */
    val price: ModelPriceView? = null,
    /** ADR 0043 C9: null only when nothing is linked (`provider: none`). */
    val cost: Cost? = null,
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
    /** ADR 0043: where every answered model call is recorded (counts only). */
    private val usageRecorder: ModelUsageRecorder,
    private val costs: CoachCostService,
    /** The pause before the retry of R39.3; tests pass one that does not sleep. */
    private val pause: Pause = Pause.SLEEP,
) : LanguageModels {

    // ------------------------------------------------------------------------------------------------ reading

    private fun managedByEnv(userId: UserId): Boolean = properties.configured && users.findOwner()?.id == userId.value

    /** What `GET /api/coach/connection` and `PUT` answer. */
    fun view(userId: UserId): CoachConnectionView = view(userId, withCost = true)

    private fun view(userId: UserId, withCost: Boolean): CoachConnectionView = UserScope.run(userId.value) {
        if (managedByEnv(userId)) {
            val model = properties.model?.takeIf { it.isNotBlank() }
            val base = properties.baseUrl?.takeIf { it.isNotBlank() }
            val own = envPrice()
            return@run CoachConnectionView(
                provider = properties.provider, baseUrl = base, model = model,
                fallbackModel = envFallback(), providerName = properties.providerName?.takeIf { it.isNotBlank() }, apiKeySet = !properties.apiKey.isNullOrBlank(),
                structuredOutput = properties.structuredOutput, managedBy = "ENV", lastCheck = null,
                price = own?.price?.toView(), cost = if (withCost) costs.forConnection(userId, base, model ?: FAKE.takeIf { properties.provider == FAKE }, own, envFallback()) else null, // the fake model records as "fake"
            )
        }
        val row = repository.find(userId) ?: return@run UNLINKED
        val own = storedPrice(row)
        CoachConnectionView(
            provider = row.provider, baseUrl = row.baseUrl, model = row.model, fallbackModel = row.fallbackModel, providerName = row.providerName, apiKeySet = row.apiKeyRef != null,
            structuredOutput = row.structuredOutput, managedBy = "UI",
            lastCheck = row.lastCheckOk?.let { LastCheck(it, row.lastCheckAt, row.lastCheckError) },
            price = own?.price?.toView(), cost = if (withCost) costs.forConnection(userId, row.baseUrl, row.model, own, row.fallbackModel) else null,
        )
    }

    /** The owner's environment price (C5, C17): both, each from 0 to 1000; else none, with one WARN at start (never the values). */
    private val envPriceAtStart: OwnPrice? = run {
        val input = properties.inputUsdPerMillion
        val output = properties.outputUsdPerMillion
        val priced = if (input != null && output != null && listOf(input, output).all { it >= BigDecimal.ZERO && it <= PriceInput.MAX_PRICE }) {
            OwnPrice(Price(input, output), PriceSource.ENV)
        } else {
            null
        }
        if (priced == null && (input != null || output != null)) log.warn("The coach price in the environment is ignored: set both prices, each from 0 to 1000")
        priced
    }

    private fun envPrice(): OwnPrice? = envPriceAtStart

    private fun storedPrice(row: ConnectionRow): OwnPrice? {
        val input = row.inputUsdPerMillion ?: return null
        val output = row.outputUsdPerMillion ?: return null
        return OwnPrice(Price(input, output), PriceSource.USER)
    }

    private fun Price.toView() = ModelPriceView(inputUsdPerMillion.plain(), outputUsdPerMillion.plain())

    /**
     * `POST /api/coach/connection/estimate` (ADR 0043 C11): the typical-use cost of the model being picked in the link form. Pure computation:
     * no model call, nothing stored, no 409. A blank [model] is `null`; an unparsable [baseUrl] is simply not local.
     * @throws IntegrationException INVALID_FORMAT for a bad price
     */
    fun estimate(baseUrl: String?, model: String?, price: PriceInput): Cost? {
        val own = price.validated()?.let { OwnPrice(it, PriceSource.USER) }
        val name = model?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        return costs.estimate(baseUrl, name, own)
    }

    /** The model of [userId]: their own connection, or the owner's environment configuration; NOT_CONFIGURED otherwise (R16.4). Every configured model records its usage (ADR 0043 C1). */
    override fun forUser(userId: UserId): LanguageModel = UserScope.run(userId.value) {
        val model = if (managedByEnv(userId)) fromEnvironment() else fromConnection(userId)
        if (model === NotConfiguredLanguageModel) model else MeteredLanguageModel(model, userId, usageRecorder, clock)
    }

    private fun fromConnection(userId: UserId): LanguageModel {
        val row = repository.find(userId) ?: return NotConfiguredLanguageModel
        if (row.provider != OPENAI_COMPATIBLE) return NotConfiguredLanguageModel
        val base = urls.modelBase(row.baseUrl, checkHost = false) ?: return NotConfiguredLanguageModel
        val key = row.apiKeyRef?.let { open(userId, it) ?: return NotConfiguredLanguageModel } // a key that does not open: link again
        return resilient(base, row.model, row.fallbackModel?.takeIf { it != row.model }, key, row.structuredOutput)
    }

    /** The adapter for [model] and, if any, [fallback] (same server and key, R39.1), behind the one wrapper of R39.3. */
    private fun resilient(base: URI, model: String, fallback: String?, key: String?, structuredOutput: Boolean): LanguageModel {
        val images = OpenAiCompatibleLanguageModel.acceptsImages(base, properties.imageHosts)
        val cacheKey = OpenAiCompatibleLanguageModel.acceptsCacheKey(base)
        fun adapter(name: String) = OpenAiCompatibleLanguageModel(
            base, name, key, structuredOutput, modelHttp, mapper, OpenAiCompatibleLanguageModel.acceptsReasoningEffort(base, name), images, cacheKey,
        )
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
        val view = view(userId, withCost = false)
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
        val sentPrice = input.price.validated() // ADR 0043 C10: after the name checks, before the 409
        if (managedByEnv(userId)) throw IntegrationException(IntegrationError.ENV_MANAGED)

        val key = keyFor(userId, base, newKey)
        check(base, key)

        val stored = repository.find(userId)
        // A price belongs to one model: absent keeps the stored one, unless the model changed; both null (sent) clears.
        val price = if (input.price.sent) sentPrice else stored?.takeIf { it.model == model }?.let { storedPrice(it)?.price }
        val now = clock.instant()
        val ref = newKey?.let { UUID.randomUUID().toString() }
        val sealed = if (ref != null && cipher != null) ref to cipher.seal(newKey, userId.value, ref) else null
        repository.save(
            userId,
            ConnectionRow(OPENAI_COMPATIBLE, base.toString(), model, providerName, null, input.structuredOutput ?: true, true, now, null, fallback, price?.inputUsdPerMillion, price?.outputUsdPerMillion),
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
