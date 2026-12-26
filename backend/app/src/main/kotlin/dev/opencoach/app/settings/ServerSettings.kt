package dev.opencoach.app.settings

import java.time.Instant

/** The settings of the whole server that the app stores itself (`server_setting`, ADR 0021 R15.2); the rest of this package comes from the environment. */
interface ServerSettings {
    fun get(key: String): String?
    fun put(key: String, value: String, now: Instant)
    fun delete(key: String)

    /** A value sealed with the secrets key (`secret = true`), written only when the key has none yet (ADR 0031 section 4: the VAPID key). */
    fun putSecretIfAbsent(key: String, sealedValue: String, now: Instant)
}
