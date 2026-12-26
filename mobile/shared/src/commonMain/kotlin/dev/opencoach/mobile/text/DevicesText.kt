package dev.opencoach.mobile.text

import dev.opencoach.mobile.api.DeviceSession
import dev.opencoach.mobile.api.SessionClient
import dev.opencoach.mobile.format.CalendarDate
import dev.opencoach.mobile.format.deviceUtcOffsetSeconds
import dev.opencoach.mobile.format.formatDayMonthYear
import dev.opencoach.mobile.format.instantEpochSeconds
import dev.opencoach.mobile.i18n.Lang
import dev.opencoach.mobile.i18n.second

/** The pure sentences and decisions of "Apparaten" (ADR 0049 section 3.6), in the web twin's `lib/sessions.ts` order. */
object DevicesText {
    /** The calendar day of an instant on this device ("2026-12-22"), or null for a text that is no instant. */
    fun localDay(iso: String, offsetOf: (Long) -> Int = ::deviceUtcOffsetSeconds): String? =
        instantEpochSeconds(iso)?.let { CalendarDate.fromEpochDay((it + offsetOf(it)).floorDiv(86400L)).toString() }

    /** `{date}` of `devices.since`: "20 december 2026". */
    fun dateText(iso: String, lang: Lang, offsetOf: (Long) -> Int = ::deviceUtcOffsetSeconds): String =
        formatDayMonthYear(localDay(iso, offsetOf), lang)

    /** `{when}` of `devices.seen`: today and yesterday in words (calendar days of this device), else the date; never a clock time. */
    fun whenText(iso: String, today: String, lang: Lang, offsetOf: (Long) -> Int = ::deviceUtcOffsetSeconds): String {
        val day = localDay(iso, offsetOf) ?: return iso
        val w = lang.second
        val yesterday = CalendarDate.parse(today)?.plusDays(-1)?.toString()
        return when (day) {
            today -> w["devices.today"]
            yesterday -> w["devices.yesterday"]
            else -> formatDayMonthYear(day, lang)
        }
    }

    /** The device's name: its label, else the word for its client (a null label is never a dash). A client this app does not know reads as an app. */
    fun deviceName(s: DeviceSession, lang: Lang): String =
        s.label?.takeIf { it.isNotBlank() } ?: if (s.client == SessionClient.WEB) lang.second["devices.web"] else lang.second["devices.app"]

    /** The row's first line: the name, with `devices.this` behind the current one. */
    fun title(s: DeviceSession, lang: Lang): String =
        if (s.current) deviceName(s, lang) + " (" + lang.second["devices.this"] + ")" else deviceName(s, lang)

    fun seenLine(s: DeviceSession, today: String, lang: Lang, offsetOf: (Long) -> Int = ::deviceUtcOffsetSeconds): String =
        lang.second.fill("devices.seen", "when" to whenText(s.lastUsedAt, today, lang, offsetOf))

    fun sinceLine(s: DeviceSession, lang: Lang, offsetOf: (Long) -> Int = ::deviceUtcOffsetSeconds): String =
        lang.second.fill("devices.since", "date" to dateText(s.createdAt, lang, offsetOf))

    fun endConfirm(s: DeviceSession, lang: Lang): String = lang.second.fill("devices.endConfirm", "device" to deviceName(s, lang))

    /** Whether the end-all button stands under the list: there is another device. Otherwise `devices.onlyThis` does. */
    fun hasOthers(list: List<DeviceSession>): Boolean = list.any { !it.current }

    /** Whether a question about [id] may still be asked: that device is in the list and is not this one. */
    fun mayEnd(list: List<DeviceSession>, id: Long): Boolean = list.any { it.id == id && !it.current }

    /** The row's first line in two parts (design S5): the name (drawn at weight 600) and, for this device, "(dit apparaat)" (weight 400, `ink2`); [title] is both with a space. */
    fun titleParts(s: DeviceSession, lang: Lang): Pair<String, String?> =
        deviceName(s, lang) to if (s.current) "(" + lang.second["devices.this"] + ")" else null

    /**
     * Where the question about one device stands (design S8): the list splits after that device's row, the card goes between the two parts.
     * No question, or one about a device that is not in the list: everything is the first part and the card (the end-all question) goes after it.
     */
    fun splitForQuestion(list: List<DeviceSession>, askedId: Long?): Pair<List<DeviceSession>, List<DeviceSession>> {
        val at = if (askedId == null) -1 else list.indexOfFirst { it.id == askedId }
        return if (at < 0) list to emptyList() else list.take(at + 1) to list.drop(at + 1)
    }

    /** Whether the end-all button works (design S7): not while any end runs, and not while its own question is open. */
    fun endAllEnabled(endingOthers: Boolean, endingIds: Set<Long>, ownQuestionOpen: Boolean): Boolean =
        !endingOthers && endingIds.isEmpty() && !ownQuestionOpen
}
