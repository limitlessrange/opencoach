package dev.opencoach.mobile

import dev.opencoach.mobile.push.DevicePush
import dev.opencoach.mobile.push.PushKeys
import dev.opencoach.mobile.push.PushPermission

/**
 * The phone of ADR 0050 for tests: what iOS says, the token and the keys are fields; [holdAsk] and [holdToken] keep the callback until the
 * test answers (the person reading iOS's question, Apple being slow). Counters say what the shared code called.
 */
class FakePush(
    override val supported: Boolean = true,
    override val deviceLabel: String = "iPhone",
) : DevicePush {
    var permission = PushPermission.NOT_ASKED
    /** What the person answers the iOS question. */
    var allow = true
    var token: String? = "aa11"
    var holdAsk = false
    var holdToken = false
    var keys: PushKeys? = null
    var keysToMake: PushKeys? = PushKeys("pub-1", "sec-1")

    var asks = 0
    var tokenCalls = 0
    var newKeysCalls = 0
    var forgets = 0
    var settingsOpened = 0
    private var pendingAsk: ((Boolean) -> Unit)? = null
    private var pendingToken: ((String?) -> Unit)? = null

    override fun permission(onResult: (PushPermission) -> Unit) = onResult(permission)

    override fun requestPermission(onResult: (Boolean) -> Unit) {
        asks++
        if (holdAsk) pendingAsk = onResult else answerAsk(onResult)
    }

    private fun answerAsk(onResult: (Boolean) -> Unit) {
        permission = if (allow) PushPermission.ALLOWED else PushPermission.REFUSED
        onResult(allow)
    }

    /** The person answers iOS's question now. */
    fun answerAsk() {
        val p = pendingAsk ?: return
        pendingAsk = null
        answerAsk(p)
    }

    override fun token(onResult: (String?) -> Unit) {
        tokenCalls++
        if (holdToken) pendingToken = onResult else onResult(token)
    }

    /** Apple answers now. */
    fun answerToken() {
        val p = pendingToken ?: return
        pendingToken = null
        p(token)
    }

    override fun newKeys(): PushKeys? {
        newKeysCalls++
        keys = keysToMake
        return keys
    }

    override fun keys(): PushKeys? = keys

    override fun forget() {
        forgets++
        keys = null
    }

    override fun openSettings() {
        settingsOpened++
    }
}
