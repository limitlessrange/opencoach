package dev.opencoach.mobile.settings

import dev.opencoach.mobile.auth.TokenStore
import dev.opencoach.mobile.i18n.Lang
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** A string store: NSUserDefaults on iOS (ADR 0012 section 4), memory on the JVM and in tests. Never holds a Garmin key. */
interface KeyValueStore {
    fun get(key: String): String?
    fun set(key: String, value: String)

    /** Every key that holds a value (ADR 0023 R4.1: the phone calendars look for install ids stored under another server address). */
    fun keys(): Set<String>
}

class InMemoryStore(initial: Map<String, String> = emptyMap()) : KeyValueStore {
    private val values = initial.toMutableMap()
    override fun keys(): Set<String> = values.keys.toSet()
    override fun get(key: String): String? = values[key]
    override fun set(key: String, value: String) { values[key] = value }
}

expect fun platformStore(): KeyValueStore

/** Whether this build reads the debug launch arguments ([AppSettings.initialTab] and the four after it): a debug binary only on iOS, always on the JVM. */
expect val platformDebugArguments: Boolean

/** The app's own settings: the server address and the language. Nothing else is stored on the device. */
class AppSettings(
    private val store: KeyValueStore,
    private val tokens: TokenStore? = null,
    /** False in a release build: the debug launch arguments read as absent (#127). */
    private val debugArguments: Boolean = platformDebugArguments,
) {
    private val _serverUrl = MutableStateFlow(normalizeServerUrl(store.get(SERVER_URL)) ?: DEFAULT_SERVER_URL)
    val serverUrl: StateFlow<String> = _serverUrl.asStateFlow()

    init {
        tokens?.useServer(_serverUrl.value)
    }

    /**
     * Called with the OLD address and the OLD login (null = none) right before another address replaces it and the token is cleared (ADR 0050 A4:
     * this phone's notifications end with the login). The host sets it; it must not wait.
     */
    var onLeavingServer: (url: String, token: String?) -> Unit = { _, _ -> }

    /** The preferences themselves, for state that is kept per install and not shown here (the phone calendars' selection, ADR 0023). */
    val keyValues: KeyValueStore get() = store

    /** The last `authEnabled` answer of [url] (R10); not a secret. Null = never asked. */
    fun lastAuthEnabled(url: String = _serverUrl.value): Boolean? = store.get("$AUTH_ENABLED:$url")?.let { it == "true" }

    fun rememberAuthEnabled(enabled: Boolean, url: String = _serverUrl.value) = store.set("$AUTH_ENABLED:$url", enabled.toString())

    /**
     * [url] was below the app's minimum at its last real session answer (ADR 0044 section 4): the version it told, "" = it told none.
     * Null = it was new enough, or never answered.
     */
    fun lastTooOld(url: String = _serverUrl.value): String? = store.get("$TOO_OLD:$url")?.takeIf { it.isNotEmpty() }?.removePrefix("v")

    fun rememberTooOld(tooOld: Boolean, version: String?, url: String = _serverUrl.value) =
        store.set("$TOO_OLD:$url", if (tooOld) "v${version.orEmpty()}" else "")

    private val _lang = MutableStateFlow(Lang.parse(store.get(LANG)))
    val lang: StateFlow<Lang> = _lang.asStateFlow()

    /**
     * Puts the address back to [previous] after a "Probeer de demo" that found no demo (ADR 0044 D11); "" = not configured.
     * Another address means another login, as in [setServerUrl].
     */
    fun restoreServerUrl(previous: String) {
        if (previous == _serverUrl.value) return
        onLeavingServer(_serverUrl.value, tokens?.get())
        tokens?.clear()
        tokens?.useServer(previous)
        store.set(SERVER_URL, previous)
        _serverUrl.value = previous
    }

    /** Stores a valid http(s) address; returns false (and stores nothing) for anything else. */
    fun setServerUrl(input: String): Boolean {
        val url = normalizeServerUrl(input) ?: return false
        // A token belongs to one server (ADR 0018): another address means another login.
        if (url != _serverUrl.value) {
            // ADR 0050 A4: another server is a way out: the OLD server and the OLD login, before the token goes.
            onLeavingServer(_serverUrl.value, tokens?.get())
            tokens?.clear()
        }
        tokens?.useServer(url)
        store.set(SERVER_URL, url)
        _serverUrl.value = url
        return true
    }

    fun setLang(lang: Lang) {
        store.set(LANG, lang.code)
        _lang.value = lang
    }

    /** A UI start tab for screenshots and debugging (`-initialTab days` as a launch argument on iOS); null = Today. */
    val initialTab: String? get() = debugArgument(INITIAL_TAB)

    private fun debugArgument(key: String): String? = if (debugArguments) store.get(key) else null

    /** Which jargon one-liners Vandaag still shows (design v3 §9.3). */
    val jargon: JargonCounter = JargonCounter(store)

    /** Vandaag's remembered direction and disclosure (ADR 0024 section 4.5); device only. */
    val today: TodayPrefs = TodayPrefs(store)

    /** A starting scroll offset in px for screenshots (`-initialScroll 2400`); 0 normally. */
    val initialScroll: Int get() = debugArgument(INITIAL_SCROLL)?.toIntOrNull() ?: 0

    /** A sub-page to open at start for screenshots (`-initialDetail <workout id | effect card id>`); null normally. */
    val initialDetail: String? get() = debugArgument(INITIAL_DETAIL)

    /** UI tests pin "today" to the fixture server's date (`-uiTestToday 2026-12-01`); null = the device's. Never set in normal use. */
    val pinnedToday: String? get() = debugArgument(PINNED_TODAY)?.takeIf { CalendarDateShape.matches(it) }

    /** UI tests pin the minute of the day (`-uiTestMinute 720`); null = the device's. */
    val pinnedMinute: Int? get() = debugArgument(PINNED_MINUTE)?.toIntOrNull()?.takeIf { it in 0..1439 }

    companion object {
        const val PINNED_TODAY = "uiTestToday"
        const val PINNED_MINUTE = "uiTestMinute"
        private val CalendarDateShape = Regex("""\d{4}-\d{2}-\d{2}""")
        const val INITIAL_DETAIL = "initialDetail"
        const val INITIAL_SCROLL = "initialScroll"
        const val SERVER_URL = "serverUrl"
        const val AUTH_ENABLED = "authEnabled"
        const val TOO_OLD = "serverTooOld"
        const val LANG = "lang"
        const val INITIAL_TAB = "initialTab"
        /** ADR 0044 D10: no server is configured until the person types one or taps "Probeer de demo". */
        const val DEFAULT_SERVER_URL = ""

        /** ADR 0044 D11: the public demo server (a constant, not a secret). */
        const val DEMO_SERVER_URL = "https://demo.opencoach.nl"

        /** "192.168.1.20:8080" -> "http://192.168.1.20:8080"; trailing slashes go; anything without a host is null. */
        fun normalizeServerUrl(input: String?): String? {
            val raw = input?.trim()?.trimEnd('/') ?: return null
            if (raw.isEmpty() || raw.any { it.isWhitespace() }) return null
            val withScheme = if (raw.startsWith("http://") || raw.startsWith("https://")) raw else "http://$raw"
            val host = withScheme.substringAfter("://").substringBefore('/').substringBefore('?')
            return if (host.isEmpty() || host.startsWith(':')) null else withScheme
        }
    }
}
