package dev.opencoach.mobile.push

import dev.opencoach.mobile.api.NotificationDevice
import dev.opencoach.mobile.i18n.Lang
import dev.opencoach.mobile.i18n.notify

/** What `GET /api/notifications/app-push` has said (ADR 0050 P6): not asked yet, a relay, "this server cannot" (404 or `relay: null`), or it could not be read. */
enum class RelayState { UNKNOWN, AVAILABLE, NOT_SERVER, UNREADABLE }

/** The attempt (ADR 0050 A2): nothing running, running from the tap to the test's answer, or ended without "on". */
enum class PushPhase { IDLE, BUSY, FAILED }

/** Why an attempt ended in [PushPhase.FAILED]: the server was not reached (`account.unreachable`) or anything else (`notify.enable.failed`). */
enum class PushFailure { GENERIC, UNREACHABLE }

/** The nine states of the block in the order of the brief's section 2: the first one that fits wins ([PushRules.block]). */
enum class PushBlock {
    BUSY, NOT_BUILD, DEMO, NOT_SERVER, REFUSED, FAILED, FAILED_UNREACHABLE, IN_LIST_OFF, OFF_NEVER, OFF_ENDED, ON, ON_SENT;

    /** The button the block shows, if any (the sentence slot is always there). */
    val button: PushButton
        get() = when (this) {
            BUSY, FAILED, FAILED_UNREACHABLE, IN_LIST_OFF, OFF_NEVER, OFF_ENDED -> PushButton.ENABLE
            REFUSED -> PushButton.TO_SETTINGS
            NOT_BUILD, DEMO, NOT_SERVER, ON, ON_SENT -> PushButton.NONE
        }
}

enum class PushButton { NONE, ENABLE, TO_SETTINGS }

/** Everything the block decides on, read from the stores. [thisRow] is this phone's row of `GET /devices` (by the id kept from `POST`), null = none. */
data class PushInputs(
    val supported: Boolean,
    val demo: Boolean,
    val relay: RelayState,
    /** Null = iOS not asked yet (the read is under way). */
    val permission: PushPermission?,
    val phase: PushPhase,
    val failure: PushFailure?,
    val on: Boolean,
    val wasOn: Boolean,
    val thisRow: NotificationDevice?,
    /** The test was accepted in this visit of the page: `notify.app.sent` follows the sentence. */
    val justOn: Boolean,
)

/** The pure decisions of Instellingen › Meldingen "In deze app" (design 2026-12-23, sections 2 and 5; ADR 0050 A2). */
object PushRules {
    fun block(i: PushInputs): PushBlock = when {
        i.phase == PushPhase.BUSY -> PushBlock.BUSY
        !i.supported -> PushBlock.NOT_BUILD
        i.demo -> PushBlock.DEMO
        i.relay == RelayState.NOT_SERVER -> PushBlock.NOT_SERVER
        i.permission == PushPermission.REFUSED -> PushBlock.REFUSED
        i.phase == PushPhase.FAILED -> if (i.failure == PushFailure.UNREACHABLE) PushBlock.FAILED_UNREACHABLE else PushBlock.FAILED
        i.thisRow != null && !i.thisRow.enabled -> PushBlock.IN_LIST_OFF
        i.on && i.thisRow != null -> if (i.justOn) PushBlock.ON_SENT else PushBlock.ON
        i.wasOn -> PushBlock.OFF_ENDED
        else -> PushBlock.OFF_NEVER
    }

    /**
     * The list as it is drawn and counted: this phone's row (the one with [thisId]) first and, while iOS refuses, off, so the status line and the
     * root row never promise what iOS blocks. No such row (or no id): the list as it came.
     */
    fun devicesFor(devices: List<NotificationDevice>, thisId: String?, refused: Boolean): List<NotificationDevice> {
        val mine = thisId?.let { id -> devices.firstOrNull { it.id == id } } ?: return devices
        return listOf(if (refused) mine.copy(enabled = false) else mine) + devices.filter { it !== mine }
    }

    /**
     * One spoken line per change (design 2026-12-23): the status line's live region is quiet while an attempt is busy AND until the device list
     * has been read again after it ([listPending]); the block's own sentence is the one that speaks. Every other change of the line is spoken.
     */
    fun statusSpoken(phase: PushPhase, listPending: Boolean): Boolean = phase != PushPhase.BUSY && !listPending

    /** True when the row of [id] is this phone's. */
    fun isThisPhone(id: String, thisId: String?): Boolean = thisId != null && id == thisId

    /**
     * "Twice on one phone" (design section 5): this phone's row is on AND another row that is on starts with this device ("iPhone · ") without
     * being an app ("iPhone · app"). The app can't know that the other is this very phone, so the sentence asks.
     */
    fun twice(devices: List<NotificationDevice>, thisId: String?, deviceLabel: String): Boolean {
        val mine = thisId?.let { id -> devices.firstOrNull { it.id == id } } ?: return false
        if (!mine.enabled) return false
        return devices.any { it !== mine && it.enabled && it.label.startsWith("$deviceLabel · ") && !it.label.endsWith(" · app") }
    }

    /** `notify.device.label`: "iPhone · app" (the web's own on the same phone is "iPhone · beginscherm"). */
    fun label(deviceLabel: String, lang: Lang): String =
        lang.notify.w("notify.device.label", "device" to deviceLabel, "where" to lang.notify["notify.device.app"])

    /** The supporting line of this phone's row: `notify.device.thisOne`, with `notify.device.failing` on a second line when its last notification failed. */
    fun thisPhoneSupporting(failing: Boolean, lang: Lang): String =
        if (failing) lang.notify["notify.device.thisOne"] + "\n" + lang.notify["notify.device.failing"] else lang.notify["notify.device.thisOne"]

    /** The endpoint a relay device is registered with (ADR 0050 P4): `<relay>/v1/push/<token>`. */
    fun endpoint(relay: String, token: String): String = relay.trimEnd('/') + "/v1/push/" + token
}
