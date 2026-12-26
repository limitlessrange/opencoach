package dev.opencoach.mobile.push

/** What iOS says about notifications for this app (ADR 0050 A2): never asked, allowed, or refused (also "provisional" and "ephemeral" count as allowed by the shell). */
enum class PushPermission { NOT_ASKED, ALLOWED, REFUSED }

/** The public key and the secret of one device, base64url (ADR 0050 A3). Neither value is ever printed. */
data class PushKeys(val p256dh: String, val auth: String) {
    override fun toString(): String = "PushKeys(p256dh=***, auth=***)"
}

/**
 * The phone's notification services as the shared code sees them (ADR 0050 A2 to A4). The iOS shell implements it (Swift: UserNotifications,
 * CryptoKit, the keychain); tests use a fake. Every `onResult` is called ONCE, on the main thread, from whatever iOS answers on.
 * [supported] false (built without the push right, or the JVM harness) = the block says "not in this build".
 */
interface DevicePush {
    val supported: Boolean

    /** "iPhone" or "iPad": the same source as `DeviceCalendars.deviceLabel`, never the name the owner gave the phone. */
    val deviceLabel: String

    /** What iOS says now. */
    fun permission(onResult: (PushPermission) -> Unit)

    /** Asks iOS once (the system alert); true = allowed. Never called on a demo or a server that cannot send. */
    fun requestPermission(onResult: (Boolean) -> Unit)

    /** Registers with Apple and answers the device token as lower-case hex; null = it failed. */
    fun token(onResult: (String?) -> Unit)

    /** Makes and stores a NEW pair and secret (replacing any earlier ones); null = it could not. */
    fun newKeys(): PushKeys?

    /** The stored ones; null = none. */
    fun keys(): PushKeys?

    /** Deletes the keys, unregisters from Apple and clears what is on the lock screen. */
    fun forget()

    /** This app's own notification page in the iOS settings. */
    fun openSettings()
}

/** The phone of a platform without push (the JVM harness, a build without the right). */
object NoDevicePush : DevicePush {
    override val supported: Boolean = false
    override val deviceLabel: String = "iPhone"
    override fun permission(onResult: (PushPermission) -> Unit) = onResult(PushPermission.NOT_ASKED)
    override fun requestPermission(onResult: (Boolean) -> Unit) = onResult(false)
    override fun token(onResult: (String?) -> Unit) = onResult(null)
    override fun newKeys(): PushKeys? = null
    override fun keys(): PushKeys? = null
    override fun forget() {}
    override fun openSettings() {}
}

/** What the stores hold: the shell sets [target] once it has the real thing (like the calendars' slot). */
class DevicePushSlot : DevicePush {
    var target: DevicePush = NoDevicePush
    override val supported: Boolean get() = target.supported
    override val deviceLabel: String get() = target.deviceLabel
    override fun permission(onResult: (PushPermission) -> Unit) = target.permission(onResult)
    override fun requestPermission(onResult: (Boolean) -> Unit) = target.requestPermission(onResult)
    override fun token(onResult: (String?) -> Unit) = target.token(onResult)
    override fun newKeys(): PushKeys? = target.newKeys()
    override fun keys(): PushKeys? = target.keys()
    override fun forget() = target.forget()
    override fun openSettings() = target.openSettings()
}
