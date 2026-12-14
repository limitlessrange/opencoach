package dev.garmincoach.mobile.format

import dev.garmincoach.mobile.i18n.Lang

/** The device's UTC offset at an instant (seconds east of UTC); instants are shown in the device's zone. */
expect fun deviceUtcOffsetSeconds(epochSeconds: Long): Int

/** Today's date on this device, "2026-11-29" (the app assumes the backend's sync zone is the device's zone). */
fun deviceToday(): String {
    val now = kotlin.time.Clock.System.now().epochSeconds
    return CalendarDate.fromEpochDay((now + deviceUtcOffsetSeconds(now)).floorDiv(86400L)).toString()
}

/** Minutes since local midnight on this device (the clock default of the food slot, ADR 0022 food.md 4.2). */
fun deviceMinuteOfDay(): Int {
    val now = kotlin.time.Clock.System.now().epochSeconds
    return ((now + deviceUtcOffsetSeconds(now)).mod(86400L) / 60).toInt()
}

/** A calendar date "YYYY-MM-DD" (Garmin dates are local to the backend's sync zone and are never shifted). */
data class CalendarDate(val year: Int, val month: Int, val day: Int) : Comparable<CalendarDate> {
    /** Days since 1970-01-01 (proleptic Gregorian). */
    val epochDay: Long get() = daysFromCivil(year, month, day)

    /** 1 = Monday ... 7 = Sunday. */
    val isoDayOfWeek: Int get() = ((epochDay + 3).mod(7L) + 1).toInt()

    fun plusDays(n: Long): CalendarDate = fromEpochDay(epochDay + n)

    override fun compareTo(other: CalendarDate): Int = epochDay.compareTo(other.epochDay)

    override fun toString(): String = "${year.toString().padStart(4, '0')}-${month.pad2()}-${day.pad2()}"

    companion object {
        private val PATTERN = Regex("""^(\d{4})-(\d{2})-(\d{2})$""")

        fun parse(text: String?): CalendarDate? {
            val m = PATTERN.matchEntire(text ?: return null) ?: return null
            val (y, mo, d) = m.destructured
            return CalendarDate(y.toInt(), mo.toInt(), d.toInt()).takeIf { it.month in 1..12 && it.day in 1..31 }
        }

        fun fromEpochDay(epochDay: Long): CalendarDate {
            // Howard Hinnant's civil_from_days.
            val z = epochDay + 719468
            val era = z.floorDiv(146097L)
            val doe = z - era * 146097
            val yoe = (doe - doe / 1460 + doe / 36524 - doe / 146096) / 365
            val y = yoe + era * 400
            val doy = doe - (365 * yoe + yoe / 4 - yoe / 100)
            val mp = (5 * doy + 2) / 153
            val d = (doy - (153 * mp + 2) / 5 + 1).toInt()
            val m = (if (mp < 10) mp + 3 else mp - 9).toInt()
            return CalendarDate((if (m <= 2) y + 1 else y).toInt(), m, d)
        }

        private fun daysFromCivil(year: Int, month: Int, day: Int): Long {
            val y = (if (month <= 2) year - 1 else year).toLong()
            val era = y.floorDiv(400L)
            val yoe = y - era * 400
            val mp = ((month + 9) % 12).toLong()
            val doy = (153 * mp + 2) / 5 + day - 1
            val doe = yoe * 365 + yoe / 4 - yoe / 100 + doy
            return era * 146097 + doe - 719468
        }
    }
}

private fun Int.pad2() = toString().padStart(2, '0')

private val WEEKDAY_LONG = mapOf(
    Lang.NL to listOf("maandag", "dinsdag", "woensdag", "donderdag", "vrijdag", "zaterdag", "zondag"),
    Lang.EN to listOf("Monday", "Tuesday", "Wednesday", "Thursday", "Friday", "Saturday", "Sunday"),
)
private val WEEKDAY_SHORT = mapOf(
    Lang.NL to listOf("ma", "di", "wo", "do", "vr", "za", "zo"),
    Lang.EN to listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun"),
)
private val MONTH_LONG = mapOf(
    Lang.NL to listOf("januari", "februari", "maart", "april", "mei", "juni", "juli", "augustus", "september", "oktober", "november", "december"),
    Lang.EN to listOf("January", "February", "March", "April", "May", "June", "July", "August", "September", "October", "November", "December"),
)
private val MONTH_SHORT = mapOf(
    Lang.NL to listOf("jan", "feb", "mrt", "apr", "mei", "jun", "jul", "aug", "sep", "okt", "nov", "dec"),
    Lang.EN to listOf("Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sept", "Oct", "Nov", "Dec"),
)

/** "2026-11-19" -> "donderdag 19 november" / "Thursday 19 November", with the year when not `currentYear`. */
fun formatDayHeading(date: String?, lang: Lang, currentYear: Int? = null): String {
    val d = CalendarDate.parse(date) ?: return date ?: DASH
    val year = if (currentYear == null || d.year == currentYear) "" else " ${d.year}"
    return "${WEEKDAY_LONG.getValue(lang)[d.isoDayOfWeek - 1]} ${d.day} ${MONTH_LONG.getValue(lang)[d.month - 1]}$year"
}

/** "2026-11-13" -> "vr" / "Fri". */
fun formatWeekdayShort(date: String?, lang: Lang): String {
    val d = CalendarDate.parse(date) ?: return date ?: DASH
    return WEEKDAY_SHORT.getValue(lang)[d.isoDayOfWeek - 1]
}

/** "2026-11-13" -> "13 nov" / "13 Nov". */
fun formatDayShort(date: String?, lang: Lang): String {
    val d = CalendarDate.parse(date) ?: return date ?: DASH
    return "${d.day} ${MONTH_SHORT.getValue(lang)[d.month - 1]}"
}

private val LOCAL_DATE_TIME = Regex("""^(\d{4}-\d{2}-\d{2})[T ](\d{2}):(\d{2})(?::(\d{2}))?(?:\.\d+)?$""")
private val INSTANT = Regex("""^(\d{4}-\d{2}-\d{2})[T ](\d{2}):(\d{2})(?::(\d{2}))?(?:\.\d+)?(Z|[+-]\d{2}:?\d{2})$""")

/** The local date and "HH:mm" of an ISO timestamp: a local date-time as written, an instant in the device's zone. */
fun dateTimeParts(iso: String?): Pair<String, String>? {
    if (iso == null) return null
    LOCAL_DATE_TIME.matchEntire(iso)?.let { m -> return m.groupValues[1] to "${m.groupValues[2]}:${m.groupValues[3]}" }
    val m = INSTANT.matchEntire(iso) ?: return null
    val date = CalendarDate.parse(m.groupValues[1]) ?: return null
    val zone = m.groupValues[5]
    val zoneSeconds = if (zone == "Z") 0 else {
        val digits = zone.substring(1).replace(":", "")
        (if (zone[0] == '-') -1 else 1) * (digits.substring(0, 2).toInt() * 3600 + digits.substring(2, 4).toInt() * 60)
    }
    val seconds = m.groupValues[4].ifEmpty { "0" }.toInt()
    val epoch = date.epochDay * 86400 + m.groupValues[2].toInt() * 3600 + m.groupValues[3].toInt() * 60 + seconds - zoneSeconds
    val local = epoch + deviceUtcOffsetSeconds(epoch)
    val localDay = CalendarDate.fromEpochDay(local.floorDiv(86400L))
    val secondOfDay = local.mod(86400L)
    return localDay.toString() to "${(secondOfDay / 3600).toInt().pad2()}:${((secondOfDay % 3600) / 60).toInt().pad2()}"
}

/** The epoch seconds of an ISO instant with a zone ("2026-12-01T09:30:00Z"); null for anything else. */
fun instantEpochSeconds(iso: String?): Long? {
    val m = INSTANT.matchEntire(iso ?: return null) ?: return null
    val date = CalendarDate.parse(m.groupValues[1]) ?: return null
    val zone = m.groupValues[5]
    val zoneSeconds = if (zone == "Z") 0 else {
        val digits = zone.substring(1).replace(":", "")
        (if (zone[0] == '-') -1 else 1) * (digits.substring(0, 2).toInt() * 3600 + digits.substring(2, 4).toInt() * 60)
    }
    return date.epochDay * 86400 + m.groupValues[2].toInt() * 3600 + m.groupValues[3].toInt() * 60 + m.groupValues[4].ifEmpty { "0" }.toInt() - zoneSeconds
}

/** "HH:mm" of an ISO timestamp. */
fun formatTime(iso: String?): String = dateTimeParts(iso)?.second ?: DASH

/** The sync line: "Bijgewerkt 07:31" when it happened on `today`, "Bijgewerkt 18 nov, 21:10" otherwise. */
fun formatSynced(iso: String?, today: String?, lang: Lang): String {
    if (iso == null) return DASH
    val c = lang.dict.common
    val (date, time) = dateTimeParts(iso) ?: return c.synced(iso)
    return if (date == today) c.synced(time) else c.syncedOn(formatDayShort(date, lang), time)
}

/** "2026-11-21" -> "zaterdag" / "Saturday". */
fun formatWeekdayLong(date: String?, lang: Lang): String {
    val d = CalendarDate.parse(date) ?: return date ?: DASH
    return WEEKDAY_LONG.getValue(lang)[d.isoDayOfWeek - 1]
}

/** A day range: "16 – 22 nov" (same month) or "26 okt – 1 nov". */
fun formatDayRange(from: String?, to: String?, lang: Lang): String {
    val a = CalendarDate.parse(from) ?: return formatDayShort(to, lang)
    val b = CalendarDate.parse(to) ?: return formatDayShort(from, lang)
    return if (a.month == b.month && a.year == b.year) "${a.day} – ${formatDayShort(to, lang)}" else "${formatDayShort(from, lang)} – ${formatDayShort(to, lang)}"
}

/** "2026-08-12" -> "12 augustus" / "12 August". */
fun formatDayMonth(date: String?, lang: Lang): String {
    val d = CalendarDate.parse(date) ?: return date ?: DASH
    return "${d.day} ${MONTH_LONG.getValue(lang)[d.month - 1]}"
}

/** "2026-12-13" -> "13 december 2026" / "13 December 2026". */
fun formatDayMonthYear(date: String?, lang: Lang): String {
    val d = CalendarDate.parse(date) ?: return date ?: DASH
    return "${d.day} ${MONTH_LONG.getValue(lang)[d.month - 1]} ${d.year}"
}

/** The ISO 8601 week number (Monday weeks; week 1 holds the year's first Thursday). */
fun isoWeek(date: String?): Int? {
    val d = CalendarDate.parse(date) ?: return null
    val thursday = d.plusDays((4 - d.isoDayOfWeek).toLong())
    val jan1 = CalendarDate(thursday.year, 1, 1)
    return ((thursday.epochDay - jan1.epochDay) / 7 + 1).toInt()
}
