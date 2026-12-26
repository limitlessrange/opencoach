package dev.opencoach.mobile.push

import dev.opencoach.mobile.settings.KeyValueStore

/**
 * What the app remembers about notifications on this phone (ADR 0050 A2, A4), in the store the settings already use: "on", the id the server
 * gave this phone and the Apple token. NEVER the keys (those stay in the keychain, behind [DevicePush]). [wasOn] is the one mark "it was on
 * here once": set at the first "on", never cleared, no person and no id in it; it only picks the words of "off".
 * Leaving ([PushLeaver]) clears the rest, so a second person on this phone never inherits "on".
 */
class PushMemory(private val store: KeyValueStore) {
    /** Registered and the test notification was accepted. */
    var on: Boolean
        get() = store.get(ON) == "1"
        set(value) = store.set(ON, if (value) "1" else "")

    /** The row the server made for this phone (from `POST`); kept from the answer on, also before "on" so leaving can remove a half-made row. */
    var deviceId: String?
        get() = store.get(DEVICE_ID)?.takeIf { it.isNotEmpty() }
        set(value) = store.set(DEVICE_ID, value.orEmpty())

    var token: String?
        get() = store.get(TOKEN)?.takeIf { it.isNotEmpty() }
        set(value) = store.set(TOKEN, value.orEmpty())

    /** "It was on here once." */
    val wasOn: Boolean get() = store.get(WAS_ON) == "1"

    fun markWasOn() = store.set(WAS_ON, "1")

    /** Everything but [wasOn]. */
    fun forget() {
        on = false
        deviceId = null
        token = null
    }

    companion object {
        const val ON = "push.on"
        const val DEVICE_ID = "push.deviceId"
        const val TOKEN = "push.token"
        const val WAS_ON = "push.wasOn"
    }
}
