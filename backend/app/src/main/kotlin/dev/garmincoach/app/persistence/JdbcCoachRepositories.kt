package dev.garmincoach.app.persistence

import dev.garmincoach.app.integrations.SealedSecret
import dev.garmincoach.core.coach.ActionKind
import dev.garmincoach.core.coach.ActionPayload
import dev.garmincoach.core.coach.ActionPayloads
import dev.garmincoach.core.coach.ActionReplacement
import dev.garmincoach.core.coach.ActionStatus
import dev.garmincoach.core.coach.CoachAction
import dev.garmincoach.core.json.MiniJson
import dev.garmincoach.core.model.UserId
import dev.garmincoach.core.port.ChatKind
import dev.garmincoach.core.port.CoachActionRepository
import dev.garmincoach.core.port.ChatRole
import dev.garmincoach.core.port.CoachMessage
import dev.garmincoach.core.port.CoachMessageRepository
import dev.garmincoach.core.port.CoachReplyDraft
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate
import org.springframework.stereotype.Repository
import org.springframework.transaction.annotation.Transactional
import java.math.BigDecimal
import java.sql.ResultSet
import java.time.Instant

/** The user's own model connection as stored (ADR 0021 R16.1). The key is only a reference into `integration_secret`. */
data class ConnectionRow(
    val provider: String,
    val baseUrl: String,
    val model: String,
    val providerName: String?,
    val apiKeyRef: String?,
    val structuredOutput: Boolean,
    val lastCheckOk: Boolean?,
    val lastCheckAt: Instant?,
    val lastCheckError: String?,
    /** ADR 0021 R39: the backup model (same provider, URL and key); null = none. */
    val fallbackModel: String? = null,
    /** ADR 0043 (V59): the user's own price of [model] in USD per million tokens; both or neither. */
    val inputUsdPerMillion: BigDecimal? = null,
    val outputUsdPerMillion: BigDecimal? = null,
)

/** `coach_connection` of V17. Every statement names `user_id` itself (ADR 0019); the key's ciphertext is stored as bytes, a plaintext never passes through. */
@Repository
class JdbcCoachConnectionRepository(private val jdbc: NamedParameterJdbcTemplate) {

    fun find(userId: UserId): ConnectionRow? = jdbc.query(
        """
        SELECT provider, base_url, model, provider_name, api_key_ref, structured_output, last_check_ok, last_check_at, last_check_error, fallback_model,
               input_usd_per_million, output_usd_per_million
        FROM coach_connection WHERE user_id = :userId
        """.trimIndent(),
        mapOf("userId" to userId.value),
    ) { rs, _ ->
        ConnectionRow(
            provider = rs.getString("provider"),
            baseUrl = rs.getString("base_url"),
            model = rs.getString("model"),
            providerName = rs.getString("provider_name"),
            apiKeyRef = rs.getString("api_key_ref"),
            structuredOutput = rs.getBoolean("structured_output"),
            lastCheckOk = rs.booleanOrNull("last_check_ok"),
            lastCheckAt = rs.instantOrNull("last_check_at"),
            lastCheckError = rs.getString("last_check_error"),
            fallbackModel = rs.getString("fallback_model"),
            inputUsdPerMillion = rs.getBigDecimal("input_usd_per_million"),
            outputUsdPerMillion = rs.getBigDecimal("output_usd_per_million"),
        )
    }.firstOrNull()

    /**
     * Saves the connection after a successful check. [newKey] (a fresh ref and the sealed key) replaces the stored key;
     * without it the stored key stays. Keys nothing refers to any more are deleted in the same transaction.
     */
    @Transactional
    fun save(userId: UserId, row: ConnectionRow, newKey: Pair<String, SealedSecret>?, now: Instant) {
        jdbc.queryForList("SELECT pg_advisory_xact_lock(:lock)", mapOf("lock" to LOCK_BASE + userId.value))
        if (newKey != null) {
            jdbc.update(
                "INSERT INTO integration_secret (user_id, ref, kind, nonce, ciphertext, created_at) VALUES (:userId, :ref, 'COACH_KEY', :nonce, :ciphertext, :now)",
                mapOf("userId" to userId.value, "ref" to newKey.first, "nonce" to newKey.second.nonce, "ciphertext" to newKey.second.ciphertext, "now" to now.toUtc()),
            )
        }
        jdbc.update(
            """
            INSERT INTO coach_connection (user_id, provider, base_url, model, provider_name, api_key_ref, structured_output,
                                          last_check_ok, last_check_at, last_check_error, updated_at, fallback_model,
                                          input_usd_per_million, output_usd_per_million)
            VALUES (:userId, :provider, :baseUrl, :model, :providerName, :ref, :structured, :ok, :checkedAt, :error, :now, :fallbackModel,
                    :inputPrice, :outputPrice)
            ON CONFLICT (user_id) DO UPDATE SET
                provider = EXCLUDED.provider, base_url = EXCLUDED.base_url, model = EXCLUDED.model, fallback_model = EXCLUDED.fallback_model,
                input_usd_per_million = EXCLUDED.input_usd_per_million, output_usd_per_million = EXCLUDED.output_usd_per_million,
                provider_name = EXCLUDED.provider_name, structured_output = EXCLUDED.structured_output,
                api_key_ref = COALESCE(:newRef, coach_connection.api_key_ref),
                last_check_ok = EXCLUDED.last_check_ok, last_check_at = EXCLUDED.last_check_at,
                last_check_error = EXCLUDED.last_check_error, updated_at = EXCLUDED.updated_at
            """.trimIndent(),
            mapOf(
                "userId" to userId.value, "provider" to row.provider, "baseUrl" to row.baseUrl, "model" to row.model,
                "providerName" to row.providerName, "ref" to newKey?.first, "newRef" to newKey?.first, "structured" to row.structuredOutput,
                "ok" to row.lastCheckOk, "checkedAt" to row.lastCheckAt?.toUtc(), "error" to row.lastCheckError, "now" to now.toUtc(),
                "fallbackModel" to row.fallbackModel, "inputPrice" to row.inputUsdPerMillion, "outputPrice" to row.outputUsdPerMillion,
            ),
        )
        dropUnreferencedKeys(userId)
    }

    /** Unlinks the model: the connection, its key and the user's recorded usage (ADR 0043 C15), in one transaction. */
    @Transactional
    fun delete(userId: UserId) {
        jdbc.queryForList("SELECT pg_advisory_xact_lock(:lock)", mapOf("lock" to LOCK_BASE + userId.value))
        jdbc.update("DELETE FROM coach_connection WHERE user_id = :userId", mapOf("userId" to userId.value))
        jdbc.update("DELETE FROM coach_model_usage WHERE user_id = :userId", mapOf("userId" to userId.value))
        dropUnreferencedKeys(userId)
    }

    private fun dropUnreferencedKeys(userId: UserId) {
        jdbc.update(
            """
            DELETE FROM integration_secret s WHERE s.user_id = :userId AND s.kind = 'COACH_KEY'
              AND NOT EXISTS (SELECT 1 FROM coach_connection c WHERE c.user_id = s.user_id AND c.api_key_ref = s.ref)
            """.trimIndent(),
            mapOf("userId" to userId.value),
        )
    }

    private companion object {
        /** Advisory-lock namespace for replacing or unlinking the model connection. */
        const val LOCK_BASE = 23_000_000_000L
    }
}

/** `coach_message` of V17 (ADR 0021 section 5, R20.3). Every statement names `user_id` itself (ADR 0019). */
@Repository
class JdbcCoachMessageRepository(private val jdbc: NamedParameterJdbcTemplate) : CoachMessageRepository {

    override fun page(userId: UserId, before: Long?, limit: Int): List<CoachMessage> = jdbc.query(
        """
        SELECT id, role, text, kind, proposal_ids, created_at, CAST(links AS text) AS links, opening FROM coach_message
        WHERE user_id = :userId AND (CAST(:before AS bigint) IS NULL OR id < :before)
        ORDER BY id DESC LIMIT :limit
        """.trimIndent(),
        mapOf("userId" to userId.value, "before" to before, "limit" to limit),
    ) { rs, _ -> message(rs) }.reversed()

    override fun recent(userId: UserId, limit: Int): List<CoachMessage> = page(userId, null, limit)

    override fun countUserMessages(userId: UserId, from: Instant, to: Instant): Int = jdbc.queryForObject(
        "SELECT count(*) FROM coach_message WHERE user_id = :userId AND role = 'USER' AND created_at >= :from AND created_at < :to",
        mapOf("userId" to userId.value, "from" to from.toUtc(), "to" to to.toUtc()),
        Int::class.java,
    ) ?: 0

    override fun latestUserMessageAt(userId: UserId, from: Instant, to: Instant): Instant? = jdbc.query(
        "SELECT max(created_at) AS latest FROM coach_message WHERE user_id = :userId AND role = 'USER' AND created_at >= :from AND created_at < :to",
        mapOf("userId" to userId.value, "from" to from.toUtc(), "to" to to.toUtc()),
    ) { rs, _ -> rs.instantOrNull("latest") }.firstOrNull()

    override fun between(userId: UserId, from: Instant, to: Instant, limit: Int): List<CoachMessage> = jdbc.query(
        """
        SELECT id, role, text, kind, proposal_ids, created_at, CAST(links AS text) AS links, opening FROM coach_message
        WHERE user_id = :userId AND created_at >= :from AND created_at < :to AND kind = 'TEXT'
        ORDER BY id DESC LIMIT :limit
        """.trimIndent(),
        mapOf("userId" to userId.value, "from" to from.toUtc(), "to" to to.toUtc(), "limit" to limit),
    ) { rs, _ -> message(rs) }.reversed()

    @Transactional
    override fun appendTurn(userId: UserId, userText: String, reply: CoachReplyDraft, now: Instant): CoachMessage {
        lockOpening(userId) // a send and an opening of the same user never interleave (R37.4)
        jdbc.update(
            "INSERT INTO coach_message (user_id, role, text, kind, proposal_ids, created_at) VALUES (:userId, 'USER', :text, 'TEXT', '{}', :now)",
            mapOf("userId" to userId.value, "text" to userText, "now" to now.toUtc()),
        )
        return checkNotNull(
            jdbc.query(
                """
                INSERT INTO coach_message (user_id, role, text, kind, proposal_ids, created_at, links)
                VALUES (:userId, 'COACH', :text, :kind, :proposals, :now, CAST(:links AS jsonb))
                RETURNING id, role, text, kind, proposal_ids, created_at, CAST(links AS text) AS links, opening
                """.trimIndent(),
                mapOf(
                    "userId" to userId.value, "text" to reply.text, "kind" to reply.kind.name,
                    "proposals" to reply.proposalIds.toTypedArray(), "now" to now.toUtc(),
                    "links" to reply.links.takeIf { it.isNotEmpty() }?.let { MiniJson.write(it) },
                ),
            ) { rs, _ -> message(rs) }.firstOrNull(),
        )
    }

    /**
     * ADR 0021 R37.4: the coach's opening reply, only if the user has no message at all. The per-user advisory lock makes the
     * check and the insert one step against a second open or a send that commits meanwhile; must run in a transaction.
     */
    @Transactional
    fun appendOpeningIfEmpty(userId: UserId, text: String, now: Instant, onlyIfEmpty: Boolean = true, checkinSince: Instant? = null): CoachMessage? {
        lockOpening(userId)
        if (checkinSince != null) {
            // ADR 0025 A10.6 d: the newest message is today's check-in opening and nobody wrote since: no second one.
            val repeated = jdbc.queryForObject(
                """
                SELECT COALESCE((SELECT opening = 'CHECKIN' AND created_at >= :since FROM coach_message
                                 WHERE user_id = :userId ORDER BY id DESC LIMIT 1), false)
                """.trimIndent(),
                mapOf("userId" to userId.value, "since" to checkinSince.toUtc()),
                Boolean::class.java,
            ) ?: false
            if (repeated) return null
        }
        val any = onlyIfEmpty && (
            jdbc.queryForObject(
                "SELECT EXISTS (SELECT 1 FROM coach_message WHERE user_id = :userId)",
                mapOf("userId" to userId.value),
                Boolean::class.java,
            ) ?: false
            )
        if (any) return null
        return jdbc.query(
            """
            INSERT INTO coach_message (user_id, role, text, kind, proposal_ids, created_at, opening)
            VALUES (:userId, 'COACH', :text, 'TEXT', '{}', :now, :opening)
            RETURNING id, role, text, kind, proposal_ids, created_at, CAST(links AS text) AS links, opening
            """.trimIndent(),
            mapOf("userId" to userId.value, "text" to text, "now" to now.toUtc(), "opening" to checkinSince?.let { CoachMessage.CHECKIN_OPENING }),
        ) { rs, _ -> message(rs) }.firstOrNull()
    }

    private fun message(rs: ResultSet) = CoachMessage(
        id = rs.getLong("id"),
        role = ChatRole.valueOf(rs.getString("role")),
        text = rs.getString("text"),
        kind = ChatKind.valueOf(rs.getString("kind")),
        proposalIds = (rs.getArray("proposal_ids")?.array as? Array<*>)?.filterIsInstance<Number>()?.map { it.toLong() }.orEmpty(),
        createdAt = checkNotNull(rs.instantOrNull("created_at")),
        links = rs.getString("links")?.let { (MiniJson.parse(it) as? List<*>)?.filterIsInstance<String>() }.orEmpty(),
        opening = rs.getString("opening"),
    )

    /**
     * The per-user conversation lock (R37.4). Every transaction that writes the conversation takes it FIRST, before any row
     * lock (proposal, profile), so a send and an opening always lock in the same order and cannot deadlock (R37 review).
     * Taking it twice in one transaction is harmless.
     */
    fun lockOpening(userId: UserId) {
        jdbc.queryForList("SELECT pg_advisory_xact_lock(:lock)", mapOf("lock" to LOCK_OPENING_BASE + userId.value))
    }

    private companion object {
        /** Advisory-lock namespace for the coach conversation (bases in use: 21e9 calendar feeds, 22e9 Mealie, 23e9 model connection, 24e9 phone calendars, 25e9 here). */
        const val LOCK_OPENING_BASE = 25_000_000_000L
    }
}

/** `server_setting` of V17: global key/value settings an admin changes (ADR 0021 R15.2). No user_id, no row-level security. */
@Repository
class JdbcServerSettings(private val jdbc: NamedParameterJdbcTemplate) {

    fun get(key: String): String? = jdbc.query("SELECT value FROM server_setting WHERE key = :key", mapOf("key" to key)) { rs, _ -> rs.getString("value") }.firstOrNull()

    fun put(key: String, value: String, now: Instant) {
        jdbc.update(
            """
            INSERT INTO server_setting (key, value, secret, updated_at) VALUES (:key, :value, false, :now)
            ON CONFLICT (key) DO UPDATE SET value = EXCLUDED.value, updated_at = EXCLUDED.updated_at
            """.trimIndent(),
            mapOf("key" to key, "value" to value, "now" to now.toUtc()),
        )
    }

    fun delete(key: String) {
        jdbc.update("DELETE FROM server_setting WHERE key = :key", mapOf("key" to key))
    }

    /** A value sealed with the secrets key (`secret = true`), written only when the key has none yet (ADR 0031 section 4: the VAPID key). */
    fun putSecretIfAbsent(key: String, sealedValue: String, now: Instant) {
        jdbc.update(
            "INSERT INTO server_setting (key, value, secret, updated_at) VALUES (:key, :value, true, :now) ON CONFLICT (key) DO NOTHING",
            mapOf("key" to key, "value" to sealedValue, "now" to now.toUtc()),
        )
    }
}

/** `coach_action` of V26 (ADR 0025 section 4). Every statement names `user_id` itself (ADR 0019). */
@Repository
class JdbcCoachActionRepository(private val jdbc: NamedParameterJdbcTemplate) : CoachActionRepository {

    /** The card of a turn, status OPEN; runs in the transaction of the turn (the message exists there). */
    fun insert(userId: UserId, messageId: Long, payload: ActionPayload, now: Instant) {
        jdbc.update(
            """
            INSERT INTO coach_action (user_id, message_id, kind, payload, status, created_at)
            VALUES (:userId, :messageId, :kind, CAST(:payload AS jsonb), 'OPEN', :now)
            """.trimIndent(),
            mapOf("userId" to userId.value, "messageId" to messageId, "kind" to payload.kind.name, "payload" to ActionPayloads.toJson(payload), "now" to now.toUtc()),
        )
    }

    /**
     * ADR 0025 A14.6: sets the OPEN cards that the cards [newer] of a turn replace to DISMISSED (see [ActionReplacement]). Runs in the
     * transaction of the turn, before the new cards are inserted; the rows are locked, so a card that is being tapped is not overwritten
     * (the status condition is checked again after the lock).
     */
    fun dismissReplaced(userId: UserId, newer: List<ActionPayload>, now: Instant) {
        if (newer.none { it.kind in ActionReplacement.KINDS }) return
        val open = jdbc.query(
            "$SELECT WHERE user_id = :userId AND status = 'OPEN' AND kind IN (:kinds) ORDER BY id FOR UPDATE",
            mapOf("userId" to userId.value, "kinds" to ActionReplacement.KINDS.map { it.name }),
        ) { rs, _ -> action(rs) }.filterNotNull()
        open.filter { ActionReplacement.replaced(it.payload, newer) }.forEach { decide(userId, it.id, ActionStatus.DISMISSED, null, now) }
    }

    override fun forMessages(userId: UserId, messageIds: Collection<Long>): Map<Long, List<CoachAction>> {
        if (messageIds.isEmpty()) return emptyMap()
        return jdbc.query(
            "$SELECT WHERE user_id = :userId AND message_id IN (:ids) ORDER BY id",
            mapOf("userId" to userId.value, "ids" to messageIds),
        ) { rs, _ -> action(rs)?.let { rs.getLong("message_id") to it } }.filterNotNull().groupBy({ it.first }, { it.second })
    }

    /** A card the server cannot read (an unknown kind after a rollback) answers like no card: 404 on a tap. */
    override fun lock(userId: UserId, id: Long): CoachAction? = jdbc.query(
        "$SELECT WHERE user_id = :userId AND id = :id FOR UPDATE",
        mapOf("userId" to userId.value, "id" to id),
    ) { rs, _ -> action(rs) }.firstOrNull()

    override fun decide(userId: UserId, id: Long, status: ActionStatus, errorCode: String?, now: Instant) {
        jdbc.update(
            "UPDATE coach_action SET status = :status, error_code = :error, decided_at = :now WHERE user_id = :userId AND id = :id AND status = 'OPEN'",
            mapOf("userId" to userId.value, "id" to id, "status" to status.name, "error" to errorCode, "now" to now.toUtc()),
        )
    }

    /** Null (and a log line with the id only) for a row that cannot be read: one bad card must not fail the whole list (ADR 0025 A6). */
    private fun action(rs: ResultSet): CoachAction? = try {
        val kind = ActionKind.valueOf(rs.getString("kind"))
        CoachAction(
            id = rs.getLong("id"),
            messageId = rs.getLong("message_id"),
            status = ActionStatus.valueOf(rs.getString("status")),
            payload = ActionPayloads.fromJson(kind, rs.getString("payload")),
            createdAt = checkNotNull(rs.instantOrNull("created_at")),
            decidedAt = rs.instantOrNull("decided_at"),
            errorCode = rs.getString("error_code"),
        )
    } catch (_: RuntimeException) {
        org.slf4j.LoggerFactory.getLogger(JdbcCoachActionRepository::class.java).warn("Skipping an unreadable coach action (id {})", rs.getLong("id"))
        null
    }

    private companion object {
        const val SELECT = "SELECT id, message_id, kind, CAST(payload AS text) AS payload, status, created_at, decided_at, error_code FROM coach_action"
    }
}

/**
 * ADR 0021 R29.1, ADR 0025 section 4: the writes of one finished chat turn in ONE transaction: the proposals the model made,
 * the language, the user message with the reply and its links, and the cards the model prepared. Everything or nothing. The
 * profile is not written: `update_profile` prepared a card.
 */
@Repository
class JdbcChatTurnStore(
    private val plans: JdbcWeekPlanRepository,
    private val profiles: JdbcCoachProfileRepository,
    private val messages: JdbcCoachMessageRepository,
    private val actions: JdbcCoachActionRepository,
) : dev.garmincoach.core.port.ChatTurnStore {

    @Transactional
    @Suppress("LongParameterList")
    override fun write(
        userId: UserId, userText: String, replyText: String, kind: ChatKind, proposals: List<dev.garmincoach.core.planner.Proposal>,
        actions: List<ActionPayload>, links: List<String>, language: String?, now: Instant,
    ): CoachMessage {
        messages.lockOpening(userId) // first, before the proposal and profile row locks: the same order as writeOpening (R37.4)
        val ids = proposals.mapNotNull { plans.insertProposal(userId, it) }
        if (language != null) profiles.saveLanguage(userId, language, now)
        val reply = messages.appendTurn(userId, userText, CoachReplyDraft(replyText, kind, ids, links), now)
        this.actions.dismissReplaced(userId, actions, now) // A14.6: before the new cards exist, so a card never replaces itself
        actions.forEach { this.actions.insert(userId, reply.id, it, now) }
        return reply
    }

    @Transactional
    override fun writeOpening(userId: UserId, replyText: String, language: String?, now: Instant, onlyIfEmpty: Boolean, checkinSince: Instant?): CoachMessage? {
        val stored = messages.appendOpeningIfEmpty(userId, replyText, now, onlyIfEmpty, checkinSince) ?: return null
        if (language != null) profiles.saveLanguage(userId, language, now)
        return stored
    }
}
