package dev.opencoach.mobile.api

import kotlinx.serialization.Serializable

// Mirrors of ADR 0049 section 3.2 (#47: your devices; fixture 0049-fixtures/sessions.json). Same rules as Dto.kt: unknown fields ignored, an unknown
// code decodes to UNKNOWN. The backend sends codes only; the words are in SecondDict.

/** Which kind of client holds a session. An unknown one (a newer server) reads as [UNKNOWN] and is named like an app. */
@Serializable(with = SessionClient.S::class)
enum class SessionClient { WEB, APP, UNKNOWN; object S : LenientEnumSerializer<SessionClient>("SessionClient", entries, UNKNOWN) }

/** One row of `GET /api/auth/sessions`: [label] is null for a session of before or one without a known browser. Timestamps are ISO-8601 instants. */
@Serializable
data class DeviceSession(
    val id: Long,
    val client: SessionClient = SessionClient.UNKNOWN,
    val label: String? = null,
    val createdAt: String,
    val lastUsedAt: String,
    val current: Boolean = false,
)

/** `GET /api/auth/sessions`: the current one first, then the newest used (the server orders them; the app keeps that order). */
@Serializable
data class DeviceSessions(val sessions: List<DeviceSession> = emptyList())
