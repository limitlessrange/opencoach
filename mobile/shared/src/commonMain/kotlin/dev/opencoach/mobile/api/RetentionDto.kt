package dev.opencoach.mobile.api

import kotlinx.serialization.Serializable

// Mirrors of ADR 0049 section 2.5 (#46: how long your data stays; fixture 0049-fixtures/retention.json). `null` = keep everything. A number the
// ADR does not list is no answer (the API functions throw INVALID_RESPONSE); the words are in RetentionDict.

/** `GET` and `PUT /api/account/retention`: history 12, 24, 60 or null; chats 3, 12 or null. */
@Serializable
data class Retention(val history: Int? = null, val chats: Int? = null) {
    /** True when both numbers are ones the ADR lists. */
    val valid: Boolean get() = history in HISTORY_MONTHS && chats in CHAT_MONTHS

    companion object {
        val HISTORY_MONTHS: Set<Int?> = setOf(null, 12, 24, 60)
        val CHAT_MONTHS: Set<Int?> = setOf(null, 3, 12)
    }
}

/** What a shorter history would remove now: the first day kept, the number of different days and of workouts before it. */
@Serializable
data class HistoryPreview(val keepFrom: String, val days: Int, val workouts: Int)

/** What shorter chats would remove now. */
@Serializable
data class ChatsPreview(val keepFrom: String, val messages: Int)

/** `GET /api/account/retention/preview`: only the group asked for is filled. */
@Serializable
data class RetentionPreview(val history: HistoryPreview? = null, val chats: ChatsPreview? = null)
