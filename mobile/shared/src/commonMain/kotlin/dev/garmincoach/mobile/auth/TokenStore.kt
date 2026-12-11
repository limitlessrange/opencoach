package dev.garmincoach.mobile.auth

/**
 * Where the session token (ADR 0018 section 3) lives: the iOS Keychain on the device, memory on the JVM and in tests.
 * Never NSUserDefaults, never logged, never part of a screenshot or an error message.
 *
 * A token belongs to one server (R11): [get], [set] and [clear] act on the server chosen by [useServer], and a token
 * is never read for, or sent to, another address.
 */
interface TokenStore {
    /** Chooses the server whose token the other calls mean (the normalized server address). */
    fun useServer(url: String)

    /** The current server's token; null when there is none or it cannot be read right now (never cleared because of that). */
    fun get(): String?

    /** Stores the token for the current server; false when the secure store refused it. */
    fun set(token: String): Boolean

    fun clear()
}

/** What the secure store answered for one account: a token, "nothing there", or "could not tell" (do not clear on that). */
sealed interface VaultRead {
    data class Found(val token: String) : VaultRead
    data object NotFound : VaultRead
    data object Unknown : VaultRead
}

/** The raw secure storage under a [VaultTokenStore], keyed by account (the server address). */
interface TokenVault {
    fun read(account: String): VaultRead
    fun write(account: String, token: String): Boolean
    fun delete(account: String)
}

class InMemoryVault : TokenVault {
    private val items = mutableMapOf<String, String>()
    override fun read(account: String): VaultRead = items[account]?.let { VaultRead.Found(it) } ?: VaultRead.NotFound
    override fun write(account: String, token: String): Boolean { items[account] = token; return true }
    override fun delete(account: String) { items.remove(account) }
}

/**
 * Tokens per server on top of a [TokenVault], with a memory cache: the vault is read once per server (lazily) and
 * written through, so no Keychain call happens per request. An unreadable vault answers null without caching.
 */
open class VaultTokenStore(private val vault: TokenVault) : TokenStore {
    private var account: String = ""
    private val cache = mutableMapOf<String, String?>()

    override fun useServer(url: String) { account = url.trim().trimEnd('/').lowercase() }

    override fun get(): String? {
        val key = account
        if (cache.containsKey(key)) return cache[key]
        return when (val r = vault.read(key)) {
            is VaultRead.Found -> r.token.also { cache[key] = it }
            VaultRead.NotFound -> null.also { cache[key] = null }
            VaultRead.Unknown -> null
        }
    }

    override fun set(token: String): Boolean {
        val ok = vault.write(account, token)
        if (ok) cache[account] = token else cache.remove(account)
        return ok
    }

    override fun clear() {
        vault.delete(account)
        cache[account] = null
    }
}

class InMemoryTokenStore : VaultTokenStore(InMemoryVault())

/** The platform's secure store: Keychain on iOS (this device only, after first unlock), memory on the JVM. */
expect fun platformTokenStore(): TokenStore

/** The device name for the session label (ADR 0018: max 60 characters), e.g. "Alex's iPhone". */
expect fun deviceLabel(): String

/** At most 60 characters, without cutting a surrogate pair in half. */
fun truncateLabel(label: String): String {
    if (label.length <= 60) return label
    val cut = label.take(60)
    return if (cut.last().isHighSurrogate()) cut.dropLast(1) else cut
}
