package dev.opencoach.app.coach

import dev.opencoach.app.integrations.SealedSecret
import dev.opencoach.core.model.UserId
import java.math.BigDecimal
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

/** One row per user: the language model that user linked. */
interface CoachConnectionRepository {
    fun find(userId: UserId): ConnectionRow?

    /**
     * Saves the connection after a successful check. [newKey] (a fresh ref and the sealed key) replaces the stored key;
     * without it the stored key stays. Keys nothing refers to any more are deleted in the same transaction.
     */
    fun save(userId: UserId, row: ConnectionRow, newKey: Pair<String, SealedSecret>?, now: Instant)

    /** Unlinks the model: the connection, its key and the user's recorded usage (ADR 0043 C15), in one transaction. */
    fun delete(userId: UserId)
}
