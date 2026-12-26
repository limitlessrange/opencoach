package dev.opencoach.mobile.ui

import dev.opencoach.mobile.push.DevicePush
import dev.opencoach.mobile.push.PushKeys
import dev.opencoach.mobile.push.PushPermission

/**
 * The phone's notification services for the JVM tests and snapshots (ADR 0050): what iOS says, the token and the keys are fields; [holdAsk]
 * keeps the iOS question open (a busy block that stays busy), a null [token] fails the attempt. Synthetic values only.
 */
class FakeDevicePush(
    override val supported: Boolean = true,
    override val deviceLabel: String = "iPhone",
    var permission: PushPermission = PushPermission.NOT_ASKED,
    var allow: Boolean = true,
    var token: String? = "aa11",
    var holdAsk: Boolean = false,
    var keys: PushKeys? = PushKeys("pub-1", "sec-1"),
) : DevicePush {
    var asks = 0
    var settingsOpened = 0
    var forgets = 0
    private var pending: ((Boolean) -> Unit)? = null

    override fun permission(onResult: (PushPermission) -> Unit) = onResult(permission)

    override fun requestPermission(onResult: (Boolean) -> Unit) {
        asks++
        if (holdAsk) pending = onResult else answer(onResult)
    }

    private fun answer(onResult: (Boolean) -> Unit) {
        permission = if (allow) PushPermission.ALLOWED else PushPermission.REFUSED
        onResult(allow)
    }

    /** The person answers the iOS question now. */
    fun answerAsk() {
        val p = pending ?: return
        pending = null
        answer(p)
    }

    override fun token(onResult: (String?) -> Unit) = onResult(token)
    override fun newKeys(): PushKeys? = keys
    override fun keys(): PushKeys? = keys
    override fun forget() { forgets++ }
    override fun openSettings() { settingsOpened++ }
}
