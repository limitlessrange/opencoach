package dev.garmincoach.mobile.text

import dev.garmincoach.mobile.api.BodyKind
import dev.garmincoach.mobile.api.NotificationDevice
import dev.garmincoach.mobile.api.NotificationSettings
import dev.garmincoach.mobile.api.NotificationTestResult
import dev.garmincoach.mobile.api.Spot
import dev.garmincoach.mobile.api.Status
import dev.garmincoach.mobile.api.WeighCadence
import dev.garmincoach.mobile.api.WorkoutFeel
import dev.garmincoach.mobile.format.CalendarDate
import dev.garmincoach.mobile.format.deviceUtcOffsetSeconds
import dev.garmincoach.mobile.format.formatDayHeading
import dev.garmincoach.mobile.format.formatDayShort
import dev.garmincoach.mobile.format.instantEpochSeconds
import dev.garmincoach.mobile.i18n.Lang
import dev.garmincoach.mobile.i18n.forms
import dev.garmincoach.mobile.i18n.notify
import dev.garmincoach.mobile.i18n.weigh

/** What the status line (design D79 section 2.0) offers next to its sentence. */
enum class StatusAction { NONE, RESUME, ALL_ON }

class NotifyStatus(val text: String, val action: StatusAction)

/** What a test notification came to (design D79 section 2.2): the words are `notify.test.*`. */
sealed interface TestOutcome {
    data object Sent : TestOutcome
    data object Gone : TestOutcome
    data class Refused(val status: Int, val reason: String) : TestOutcome
    data object Wait : TestOutcome
    data object Failed : TestOutcome

    /** ADR 0044 D12: a demo server refuses the test (403 `DEMO_READ_ONLY`): `demo.readOnly`. */
    data object DemoReadOnly : TestOutcome
}

/** The wording of Instellingen › Meldingen (design D79 section 2) and the feel window of the workout detail (section 3). Pure; the clock comes in as a parameter. */
object NotifyText {
    /** The "N" of quiet hours' stepper: 15 minutes. */
    const val STEP_MINUTES = 15

    /** Minutes since midnight of "HH:mm"; null for anything else. */
    fun minutes(time: String?): Int? {
        val m = Regex("""^(\d{2}):(\d{2})$""").matchEntire(time ?: return null) ?: return null
        val h = m.groupValues[1].toInt()
        val min = m.groupValues[2].toInt()
        return if (h in 0..23 && min in 0..59) h * 60 + min else null
    }

    fun time(minutes: Int): String {
        val m = minutes.mod(24 * 60)
        return "${(m / 60).toString().padStart(2, '0')}:${(m % 60).toString().padStart(2, '0')}"
    }

    /**
     * [time] moved one step (15 minutes, wrapping past midnight). An off-grid time snaps to the grid on its first step: 21:20 up = 21:30,
     * down = 21:15 (design D79 section 2.4).
     */
    fun step(time: String, up: Boolean): String {
        val m = minutes(time) ?: return time
        val onGrid = m % STEP_MINUTES == 0
        val next = if (up) (m / STEP_MINUTES + 1) * STEP_MINUTES else (if (onGrid) m - STEP_MINUTES else (m / STEP_MINUTES) * STEP_MINUTES)
        return time(next)
    }

    /** "21 uur 30" (NL), "21:30" (EN): what a screen reader says for a stepper value. */
    fun spokenTime(time: String, lang: Lang): String {
        val m = minutes(time) ?: return time
        if (lang == Lang.EN) return time
        return if (m % 60 == 0) "${m / 60} uur" else "${m / 60} uur ${m % 60}"
    }

    /** "From and until are the same": no quiet hours (footer `notify.quiet.none`). */
    fun noQuietHours(s: NotificationSettings): Boolean = s.quietFrom == s.quietTo

    /** The local date and "HH:mm" of an epoch second on this device. */
    private fun local(epoch: Long): Pair<CalendarDate, String> {
        val shifted = epoch + deviceUtcOffsetSeconds(epoch)
        val day = CalendarDate.fromEpochDay(shifted.floorDiv(86400L))
        return day to time((shifted.mod(86400L) / 60).toInt())
    }

    /**
     * `{when}` (design D79 section 6): today "07:00", tomorrow "morgen 07:00" / "tomorrow 07:00", later the weekday, day and month
     * ("woensdag 9 december").
     */
    fun whenWords(epoch: Long, nowEpoch: Long, lang: Lang): String {
        val (day, clock) = local(epoch)
        val today = local(nowEpoch).first
        return when {
            day == today -> clock
            day == today.plusDays(1) -> "${if (lang == Lang.NL) "morgen" else "tomorrow"} $clock"
            else -> formatDayHeading(day.toString(), lang)
        }
    }

    /** The end of the pause as epoch seconds while it is still running, else null (a past or unreadable `pausedUntil` is no pause). */
    fun pauseEnd(s: NotificationSettings, nowEpoch: Long): Long? = instantEpochSeconds(s.pausedUntil)?.takeIf { it > nowEpoch }

    /** The next time quiet hours end after now (the "Stil tot morgenochtend" pause): the next `quietTo` on this device's clock. */
    fun nextQuietEnd(s: NotificationSettings, nowEpoch: Long): Long {
        val end = minutes(s.quietTo) ?: 7 * 60
        val shifted = nowEpoch + deviceUtcOffsetSeconds(nowEpoch)
        val midnight = shifted.floorDiv(86400L) * 86400L
        val candidate = midnight + end * 60L
        val local = if (candidate > shifted) candidate else candidate + 86400L
        // Back to an instant at the offset of that moment (a DST change in between moves it by an hour at most; the server decides the exact end).
        return local - deviceUtcOffsetSeconds(nowEpoch)
    }

    /** The 7-day pause's end. */
    fun weekPauseEnd(nowEpoch: Long): Long = nowEpoch + 7 * 86400L

    fun enabledDevices(devices: List<NotificationDevice>): Int = devices.count { it.enabled }

    /** The value of the root row (design D79 section 1): Alles uit, Stil tot ..., Nog niet aan, else Aan. Null until both reads are in. */
    fun rootValue(s: NotificationSettings?, devices: List<NotificationDevice>?, nowEpoch: Long, lang: Lang): String? {
        s ?: return null
        val w = lang.notify
        if (!s.enabled) return w["notify.off"]
        pauseEnd(s, nowEpoch)?.let { return w.w("notify.root.paused", "when" to whenWords(it, nowEpoch, lang)) }
        devices ?: return null
        return if (enabledDevices(devices) == 0) w["notify.root.none"] else w["notify.on"]
    }

    /** The status line: will anything arrive? (design D79 section 2.0). Null until both reads are in. */
    fun status(s: NotificationSettings?, devices: List<NotificationDevice>?, nowEpoch: Long, lang: Lang): NotifyStatus? {
        s ?: return null
        val w = lang.notify
        if (!s.enabled) return NotifyStatus(w["notify.status.off"], StatusAction.ALL_ON)
        pauseEnd(s, nowEpoch)?.let { return NotifyStatus(w.w("notify.status.paused", "when" to whenWords(it, nowEpoch, lang)), StatusAction.RESUME) }
        devices ?: return null
        return when (val n = enabledDevices(devices)) {
            0 -> NotifyStatus(w["notify.status.none"], StatusAction.NONE)
            1 -> NotifyStatus(w["notify.status.on.one"], StatusAction.NONE)
            else -> NotifyStatus(w.w("notify.status.on.other", "n" to n.toString()), StatusAction.NONE)
        }
    }

    /** True when T2 reminds at all: `weighCadence` is the single source (ADR 0031 A1: OFF = off; `types.weighIn` is derived and ignored on PUT). */
    fun weighOn(s: NotificationSettings): Boolean = s.weighCadence != WeighCadence.OFF

    /** The cadences of the picker: the suggested one first (BIWEEKLY for a HOLD user), then the other, then OFF. */
    fun cadenceChoices(suggested: WeighCadence?): List<WeighCadence> =
        if (suggested == WeighCadence.BIWEEKLY) listOf(WeighCadence.BIWEEKLY, WeighCadence.WEEKLY, WeighCadence.OFF)
        else listOf(WeighCadence.WEEKLY, WeighCadence.BIWEEKLY, WeighCadence.OFF)

    /** The word of one cadence (`notify.weigh.WEEKLY` ...); UNKNOWN reads as WEEKLY, what the server would compute. */
    fun cadenceWord(c: WeighCadence, lang: Lang): String = lang.notify["notify.weigh.${if (c == WeighCadence.UNKNOWN) WeighCadence.WEEKLY.name else c.name}"]

    /** T2 is in plan mode when the profile has weigh days (ADR 0031 A6, design D80 section 5); the page is then one ✓ list. */
    fun planMode(s: NotificationSettings): Boolean = WeighText.normalize(s.weighDays).isNotEmpty()

    /**
     * What tapping "Op je weegdagen" writes (D80 section 5): the stored cadence if it is not OFF, else the suggested one (the server's
     * WEEKLY/BIWEEKLY pick), else WEEKLY. Clearing the days brings that cadence back with no extra step.
     */
    fun planCadence(s: NotificationSettings): WeighCadence = when {
        s.weighCadence != WeighCadence.OFF && s.weighCadence != WeighCadence.UNKNOWN -> s.weighCadence
        s.suggestedWeighCadence != null && s.suggestedWeighCadence != WeighCadence.OFF && s.suggestedWeighCadence != WeighCadence.UNKNOWN -> s.suggestedWeighCadence
        else -> WeighCadence.WEEKLY
    }

    /**
     * The value of T2's row (D80 section 5): "Op je weegdagen · Ma, wo, vr" with a plan, the cadence word alone without one
     * (R-1: `weighDay` is retired), and `notify.weigh.OFF` when T2 is off.
     */
    fun weighValue(s: NotificationSettings, lang: Lang): String {
        if (!weighOn(s)) return lang.notify["notify.weigh.OFF"]
        if (planMode(s)) return lang.weigh.w("notify.weigh.value.plan", "days" to WeighText.value(s.weighDays, lang))
        return lang.notify.w("notify.weigh.value", "cadence" to cadenceWord(s.weighCadence, lang))
    }

    /** The sub line of T2's row: `notify.type.T2.sub.plan` with a plan, else the R-1 line. */
    fun weighSub(s: NotificationSettings, lang: Lang): String = if (planMode(s)) lang.weigh["notify.type.T2.sub.plan"] else lang.notify["notify.type.T2.sub"]

    /** The supporting line of a device row: `notify.device.failing` after a failed last attempt, else `Toegevoegd {date}`. */
    fun deviceSupporting(d: NotificationDevice, lang: Lang): String {
        val w = lang.notify
        if (failing(d)) return w["notify.device.failing"]
        return w.w("notify.device.added", "date" to dateWords(d.createdAt, lang))
    }

    /** The footnote of the device page: `Toegevoegd {date}` and, when there was one, ` · laatste melding {date}`. */
    fun deviceFootnote(d: NotificationDevice, lang: Lang): String {
        val w = lang.notify
        val added = w.w("notify.device.added", "date" to dateWords(d.createdAt, lang))
        val last = d.lastSuccessAt ?: return added
        return "$added · ${w.w("notify.device.lastSent", "date" to dateWords(last, lang))}"
    }

    /** The last attempt failed after the last success (or there was never a success). */
    fun failing(d: NotificationDevice): Boolean {
        val failure = instantEpochSeconds(d.lastFailureAt) ?: return false
        val success = instantEpochSeconds(d.lastSuccessAt) ?: return true
        return failure > success
    }

    private fun dateWords(iso: String?, lang: Lang): String {
        val epoch = instantEpochSeconds(iso) ?: return iso?.take(10) ?: "—"
        return formatDayShort(local(epoch).first.toString(), lang)
    }

    /** What a test answer means (design D79 section 2.2): sent, gone (404/410), wait (429), refused (another 4xx), else failed. */
    fun testOutcome(r: NotificationTestResult): TestOutcome = when {
        r.ok -> TestOutcome.Sent
        r.status == 404 || r.status == 410 -> TestOutcome.Gone
        r.status == 429 -> TestOutcome.Wait
        r.status != null && r.status in 400..499 -> TestOutcome.Refused(r.status, r.reason.orEmpty())
        else -> TestOutcome.Failed
    }

    fun testWords(o: TestOutcome, lang: Lang): String {
        val w = lang.notify
        return when (o) {
            TestOutcome.Sent -> w["notify.test.sent"]
            TestOutcome.Gone -> w["notify.test.gone"]
            is TestOutcome.Refused -> w.w("notify.test.refused", "status" to o.status.toString(), "reason" to o.reason)
            TestOutcome.Wait -> w["notify.test.wait"]
            TestOutcome.Failed -> w["notify.test.failed"]
            TestOutcome.DemoReadOnly -> lang.forms["err.DEMO_READ_ONLY"]
        }
    }

    // ---- The feel block (design D79 section 3) ----

    /** How many days after the workout's local date the feel stays editable (ADR 0031 section 10, ruling 2). */
    const val FEEL_DAYS = 7

    /** The three looks of the block: A asks, B shows the stored answer (editable inside the window, read-only after), or nothing. */
    sealed interface FeelBlock {
        data object Ask : FeelBlock
        data class Saved(val feel: WorkoutFeel, val editable: Boolean) : FeelBlock
        data object None : FeelBlock
    }

    /**
     * [workoutDate] is the workout's local date "YYYY-MM-DD", [today] the sync zone's today. Inside the window (today <= date + 7) with
     * nothing stored the buttons ask; a stored feel always shows; nothing stored after day 7: no block.
     */
    fun feelBlock(workoutDate: String?, today: String, stored: WorkoutFeel?, closed: Boolean = false): FeelBlock {
        val date = CalendarDate.parse(workoutDate)
        val now = CalendarDate.parse(today)
        // [closed]: the server said 409 FEEL_CLOSED for this workout (ADR 0031 A3.6); the device's day count never overrides it.
        val inWindow = !closed && date != null && now != null && now <= date.plusDays(FEEL_DAYS.toLong())
        return when {
            stored != null -> FeelBlock.Saved(stored, inWindow)
            inWindow -> FeelBlock.Ask
            else -> FeelBlock.None
        }
    }

    /**
     * The pre-check before the status is read for the due-spot rows: a workout of today or yesterday by the device's date. Anything else
     * (an unreadable date included) can never have a row, so nothing is read for it. [dueSpots] decides again by the status date.
     */
    fun inSpotWindow(workoutDate: String?, deviceToday: String): Boolean {
        val today = CalendarDate.parse(deviceToday) ?: return false
        val date = CalendarDate.parse(workoutDate) ?: return false
        return date == today || date == today.plusDays(-1)
    }

    /**
     * The spots whose follow-up is due under the feel block (design D82, notifications.md section 3.1): the status's spots that are not
     * answered today and started before the status date (the backend's `followUpDue`), for a workout of today or yesterday only (the T1
     * window). Status order kept (S13); a spot of a kind this app does not know is left out, as on Vandaag.
     */
    fun dueSpots(status: Status, workoutDate: String?): List<Spot> {
        val today = CalendarDate.parse(status.date) ?: return emptyList()
        val date = CalendarDate.parse(workoutDate) ?: return emptyList()
        if (date != today && date != today.plusDays(-1)) return emptyList()
        return status.recovery.spots.filter { s ->
            val since = CalendarDate.parse(s.since)
            !s.answeredToday && s.kind != BodyKind.UNKNOWN && since != null && since < today
        }
    }

    /** The word of a feel; an answer this app does not know (UNKNOWN) reads as a dash, never as the wrong word. */
    fun feelWord(f: dev.garmincoach.mobile.api.Feel, lang: Lang): String =
        if (f == dev.garmincoach.mobile.api.Feel.UNKNOWN) "—" else lang.notify["feel.${f.name}"]
}
