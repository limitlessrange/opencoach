package dev.garmincoach.mobile.i18n

/**
 * The words of the phone's calendars: ADR 0023 section 8, copied verbatim, key by key. `{label}` is a placeholder (the source's label as sent:
 * "iPhone", "iPad"). `DeviceCalendarWordsParityTest` parses the ADR table and fails (never skips) when this file and the ADR differ by one
 * character or one key. `calendar.device.usage` is also the Info.plist `NSCalendarsFullAccessUsageDescription` (InfoPlist.strings).
 */
class DeviceCalendarDict(private val words: Map<String, String>) {
    /** The raw template of [key]; a missing key is a programming error, caught by the parity test. */
    operator fun get(key: String): String = words[key] ?: error("missing calendar word: $key")
    val keys: Set<String> get() = words.keys

    /** [key] with its `{name}` placeholders filled. */
    fun w(key: String, vararg values: Pair<String, String>): String =
        values.fold(get(key)) { acc, (name, value) -> acc.replace("{$name}", value) }
}

val Lang.deviceCalendar: DeviceCalendarDict get() = if (this == Lang.NL) NlDeviceCalendar else EnDeviceCalendar

val NlDeviceCalendar = DeviceCalendarDict(
    mapOf(
        "calendar.device.title" to "Agenda's op deze iPhone",
        "calendar.device.titleIpad" to "Agenda's op deze iPad",
        "calendar.device.intro" to "Alleen je bezette tijden gaan naar de server, en de sport als een afspraak er een noemt (zoals yoga). Nooit titels of details. De app werkt ze bij als je hem opent.",
        "calendar.device.turnOn" to "Agenda's gebruiken",
        "calendar.device.pick" to "Welke agenda's tellen mee?",
        "calendar.device.allDayNote" to "Een afspraak van een hele dag telt alleen mee als hij op ‘Bezet’ staat.",
        "calendar.device.stale" to "open de app op je {label}",
        "calendar.device.staleHere" to "bijwerken lukt nu niet",
        "calendar.device.turnOff" to "Niet meer gebruiken",
        "calendar.device.denied" to "OpenCoach mag je agenda's niet lezen. Kies bij Agenda's voor ‘Volledige toegang’.",
        "calendar.device.allow" to "Toegang geven",
        "calendar.device.webNote" to "Gebruik je Apple Agenda of andere agenda's op je iPhone of iPad? Zet ze aan in de app.",
        "calendar.device.none" to "Kies minstens één agenda.",
        "calendar.device.others" to "Andere agenda's",
        "calendar.device.rowLabel" to "Agenda's op je {label}",
        "calendar.device.removeTitle" to "Agenda's op je {label} niet meer gebruiken?",
        "calendar.device.removeNote" to "Er verdwijnt niets uit je agenda.",
        "calendar.device.removeNoteOther" to "Er verdwijnt niets uit je agenda. Je zet ze weer aan in de app op je {label}.",
        "calendar.device.usage" to "OpenCoach leest wanneer je bezet bent om je trainingen eromheen te plannen. Titels en details blijven op dit apparaat.",
        "err.TOO_MANY_DEVICES" to "Je gebruikt al agenda's van drie apparaten. Verwijder er eerst een.",
    ),
)

val EnDeviceCalendar = DeviceCalendarDict(
    mapOf(
        "calendar.device.title" to "Calendars on this iPhone",
        "calendar.device.titleIpad" to "Calendars on this iPad",
        "calendar.device.intro" to "Only your busy times go to the server, plus the sport when an appointment names one (like yoga). Never titles or details. The app updates them whenever you open it.",
        "calendar.device.turnOn" to "Use calendars",
        "calendar.device.pick" to "Which calendars count?",
        "calendar.device.allDayNote" to "An all-day event only counts when it's shown as ‘Busy’.",
        "calendar.device.stale" to "open the app on your {label}",
        "calendar.device.staleHere" to "can't update right now",
        "calendar.device.turnOff" to "Stop using",
        "calendar.device.denied" to "OpenCoach isn't allowed to read your calendars. Under Calendars, choose ‘Full Access’.",
        "calendar.device.allow" to "Allow access",
        "calendar.device.webNote" to "Using Apple Calendar or other calendars on your iPhone or iPad? Turn them on in the app.",
        "calendar.device.none" to "Pick at least one calendar.",
        "calendar.device.others" to "Other calendars",
        "calendar.device.rowLabel" to "Calendars on your {label}",
        "calendar.device.removeTitle" to "Stop using the calendars on your {label}?",
        "calendar.device.removeNote" to "Nothing is removed from your calendar.",
        "calendar.device.removeNoteOther" to "Nothing is removed from your calendar. Turn them back on in the app on your {label}.",
        "calendar.device.usage" to "OpenCoach reads when you're busy so it can plan your workouts around those times. Titles and details stay on this device.",
        "err.TOO_MANY_DEVICES" to "You already use calendars from three devices. Remove one first.",
    ),
)

/**
 * The words of a busy span that names a sport: ADR 0023 section 9 (second table), copied verbatim. `{sport}`, `{from}` and `{to}` are
 * placeholders. Kept apart from the plan dictionary, whose parity test owns exactly the table of ADR 0021 section 10.
 * `BusySportWordsParityTest` parses the ADR table.
 */
val Lang.busySportWords:DeviceCalendarDict get() = if (this == Lang.NL) NlBusySport else EnBusySport

val NlBusySport = DeviceCalendarDict(
    mapOf(
        "busy.sport.OTHER" to "Sport",
        "busy.sportSpoken" to "{sport} {from} tot {to}",
    ),
)

val EnBusySport = DeviceCalendarDict(
    mapOf(
        "busy.sport.OTHER" to "Sport",
        "busy.sportSpoken" to "{sport} {from} to {to}",
    ),
)
