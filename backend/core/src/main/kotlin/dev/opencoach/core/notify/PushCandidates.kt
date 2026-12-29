package dev.opencoach.core.notify

import dev.opencoach.core.energy.CurvePoint
import dev.opencoach.core.plan.PlannedKind
import dev.opencoach.core.weight.WeightGrip
import java.time.DayOfWeek
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import java.time.temporal.IsoFields
import java.time.temporal.TemporalAdjusters

/** An activity as the planner needs it. [startDate] is its local calendar date; [end] is start + duration (V1 columns). */
data class NotifyActivity(
    val id: Long,
    val typeKey: String?,
    val startTime: Instant?,
    val startDate: LocalDate,
    val durationSeconds: Double?,
    val distanceMeters: Double?,
) {
    val end: Instant? get() = startTime?.let { start -> durationSeconds?.let { start.plusMillis((it * MILLIS).toLong()) } }

    private companion object {
        const val MILLIS = 1000.0
    }
}

/**
 * T4's inputs: [rejectedAt] is the key's INVALID mark (ADR 0019), [lastSuccessAt] the end of the latest run that stored
 * data (SUCCEEDED or PARTIAL), [lastAttemptAt] the start of the latest finished run of any status.
 */
data class GarminHealth(val rejectedAt: Instant?, val lastSuccessAt: Instant?, val lastAttemptAt: Instant?)

/** A spot whose follow-up is due today (`BodyEpisodes.followUpDue`); [episodeStart] is the open episode's `since`. */
data class BodyFollowUp(val part: String, val episodeStart: LocalDate)

/**
 * The data the planner reads (ADR 0031 section 2: a pure function of settings, ledger, this snapshot and now).
 * [activities] cover at least the current year and the two weeks before the current one; [firstSubscriptionAt] is the
 * creation of the user's oldest push subscription (null = no device: nothing is ever planned). A5: [completeLogDays] and
 * [weightGrip] are the target's learning over the 28 days before today (ADR 0022 section 3 and F24.2; 0 and null when T2 is off).
 */
data class NotificationSnapshot(
    val activities: List<NotifyActivity> = emptyList(),
    val lastWeighIn: LocalDate? = null,
    val followUps: List<BodyFollowUp> = emptyList(),
    val garmin: GarminHealth = GarminHealth(null, null, null),
    val firstSubscriptionAt: Instant? = null,
    val completeLogDays: Int = 0,
    val weightGrip: WeightGrip? = null,
    /** T6's input (ADR 0034 section 7); null = not read (Energie off, no consent, or the switch is off): no T6. */
    val energy: EnergyLowInput? = null,
    /** T7's input (ADR 0035 section 11.5): whether today has an `energy_battery_day` row; null = not read (Energie off, no consent, the answer is not yes, or outside the two hours): no T7. */
    val dayCheck: DayCheckInput? = null,
)

/** What T7 reads: [filledToday] = the person has a day row of today (an answer, or only the over-limit answer). Health data: [toString] says nothing. */
class DayCheckInput(val filledToday: Boolean) {
    override fun toString(): String = "DayCheckInput(redacted)"
}

/**
 * What T6 reads: the person's [threshold] and today's line (`EnergyCurve.build` of the report points and own samples up to now,
 * ADR 0034 section 3.6), full resolution, oldest first. Health data: [toString] says nothing about either.
 */
class EnergyLowInput(val threshold: Int, val line: List<CurvePoint>) {
    override fun toString(): String = "EnergyLowInput(redacted)"
}

/** The T1 highlight (PO doc T1, first match): never pace, heart rate or calories. */
sealed interface Highlight {
    /** The longest of its sport this year (ADR 0031 section 9: the words do not name the sport). */
    data object LongestYear : Highlight
    data object LongestMonth : Highlight
    data class CountMonth(val n: Int) : Highlight
}

/** What a push is about; [PushWords] turns it into words. Holds no body part, weight or other never-list value (ADR 0031 section 5). */
sealed interface PushContent {
    /** T1. [yesterday]: the single activity's date is not today. [highlight] is only shown with details on. */
    data class Workouts(val activities: List<NotifyActivity>, val yesterday: Boolean, val highlight: Highlight?) : PushContent

    data object WeighIn : PushContent

    /** T2 in extra mode (A5): the weight has no grip while the target is learning. */
    data object WeighInExtra : PushContent

    data object BodyCheck : PushContent

    data object Garmin : PushContent

    /** T6: the local [time] of the point (the "rond" of the body) and its [level]; the level is only worded with details on. */
    data class EnergyLow(val time: LocalTime, val level: Int) : PushContent {
        override fun toString(): String = "EnergyLow(redacted)"
    }

    /** T7 (ADR 0035 section 11.5): no part, answer or number. */
    data object DayCheck : PushContent

    /** T5: [seconds] and [meters] are the week's totals, [previousCount] the week before's number of activities. */
    data class Week(val count: Int, val seconds: Double, val meters: Double, val previousCount: Int) : PushContent
}

/** A push that is due by its own rules; the global rules (quiet hours, cap, gap, pause) are the planner's. */
data class Candidate(val type: PushType, val subjects: List<String>, val content: PushContent)

/** The ledger as the rules read it. Rows of one push share their `sentAt`, so a push is a distinct `sentAt`. */
class Ledger(private val rows: List<SentPush>) {
    fun has(type: PushType, subject: String): Boolean = rows.any { it.type == type && it.subject == subject }

    /** The number of pushes (not rows) on the local [date], of [type] or of any type. */
    fun pushesOn(date: LocalDate, type: PushType? = null): Int =
        rows.filter { it.localDate == date && (type == null || it.type == type) }.map { it.sentAt }.distinct().size

    val lastSentAt: Instant? get() = rows.maxOfOrNull { it.sentAt }

    fun sentOf(type: PushType): List<SentPush> = rows.filter { it.type == type }
}

/**
 * The candidate builders of T1-T5 (PO doc section 2, rulings L1, L2). Each one applies its own trigger, timing and
 * once-per-subject rule; [NotificationPlanner] applies the global rules and the priority.
 */
object PushCandidates {
    /** T1: the earliest moment after the end, the window after it, and the most T1 pushes per day (PO doc T1). */
    val WORKOUT_DELAY: Duration = Duration.ofMinutes(10)
    val WORKOUT_WINDOW: Duration = Duration.ofHours(12)
    const val WORKOUT_MAX_PER_DAY = 2

    /** T2 at quiet-hours end + 30 min, T3 at quiet-hours end + 2 h; T3 at most once per 3 days per spot. */
    val WEIGH_IN_AFTER_QUIET: Duration = Duration.ofMinutes(30)
    val BODY_CHECK_AFTER_QUIET: Duration = Duration.ofHours(2)

    /**
     * A3.8: whether [delay] has passed since quiet hours last ended, as instants (no wrap past midnight). The last end is the
     * latest moment at or before [now] whose wall-clock time in [zone] is [quietTo] (today's, else yesterday's).
     */
    fun afterQuietEnd(now: Instant, zone: ZoneId, quietTo: LocalTime, delay: Duration): Boolean {
        val today = now.atZone(zone).toLocalDate()
        val todayEnd = today.atTime(quietTo).atZone(zone).toInstant()
        val lastEnd = if (todayEnd.isAfter(now)) today.minusDays(1).atTime(quietTo).atZone(zone).toInstant() else todayEnd
        return !now.isBefore(lastEnd.plus(delay))
    }
    val BODY_CHECK_SPACING: Duration = Duration.ofDays(3)

    /** T4: no stored data for 24 h while rounds ran. */
    val GARMIN_STALE: Duration = Duration.ofHours(24)

    /** T5: Sunday 19:00 in the sync zone, dropped after Monday. */
    val WEEK_AT: LocalTime = LocalTime.of(19, 0)

    /** T6: a value older than this at evaluation never triggers (ADR 0034 section 7.2). */
    val ENERGY_FRESH: Duration = Duration.ofMinutes(45)

    /** T6's ledger subject: once per local date. */
    const val ENERGY_SUBJECT_PREFIX = "low:"

    /**
     * T6 (ADR 0034 section 7.2): the newest point of today's line is at or below the threshold, at most 45 min old, on today's local date and
     * not before the end of today's quiet hours, and the line has an earlier point of today after that end that is above the threshold (a
     * crossing: waking up low gives no push). No T6 ledger row for today (subject `low:<date>`): once a day, recovering and dropping again
     * gives no second one. With no quiet hours the day starts at midnight.
     */
    fun energyLow(input: EnergyLowInput?, quietFrom: LocalTime, quietTo: LocalTime, ledger: Ledger, now: Instant, zone: ZoneId): Candidate? {
        val energy = input ?: return null
        val line = energy.line
        val newest = line.maxByOrNull { it.at } ?: return null
        val localNow = now.atZone(zone)
        val today = localNow.toLocalDate()
        if (newest.at.isAfter(now) || Duration.between(newest.at, now) > ENERGY_FRESH) return null
        if (newest.at.atZone(zone).toLocalDate() != today || newest.level > energy.threshold) return null
        // ADR 0034 D12: after the most recent end of quiet hours before now, never before today's local midnight (a daytime window such as
        // 13:00-15:00 leaves a morning before 13:00 in). By the wall clock, like the gate's quiet-hours test (a DST gap or fold cannot move it).
        val bound: LocalTime = if (quietFrom != quietTo && !localNow.toLocalTime().isBefore(quietTo)) quietTo else LocalTime.MIDNIGHT
        fun afterQuietEnd(point: CurvePoint): Boolean {
            val local = point.at.atZone(zone)
            return local.toLocalDate() == today && !local.toLocalTime().isBefore(bound)
        }
        if (!afterQuietEnd(newest)) return null
        val crossed = line.any { it.at.isBefore(newest.at) && afterQuietEnd(it) && it.level > energy.threshold }
        val subject = "$ENERGY_SUBJECT_PREFIX$today"
        if (!crossed || ledger.has(PushType.ENERGY_LOW, subject)) return null
        val time = newest.at.atZone(zone).toLocalTime().truncatedTo(ChronoUnit.MINUTES)
        return Candidate(PushType.ENERGY_LOW, listOf(subject), PushContent.EnergyLow(time, newest.level))
    }

    /** T7's ledger subject: once per local date. */
    const val DAY_CHECK_SUBJECT_PREFIX = "day:"

    /**
     * T7 (ADR 0035 section 11.5), when the answer is yes and Energie is on (the caller reads [input] only then): the local wall clock is in
     * [DayCheckTime.remindAt, + 2 h) of today, today has no day row, and no ledger row `day:<local date>`. The global rules are the planner's.
     */
    fun dayCheck(input: DayCheckInput?, quietFrom: LocalTime, quietTo: LocalTime, ledger: Ledger, now: Instant, zone: ZoneId): Candidate? {
        val read = input ?: return null
        val local = now.atZone(zone)
        if (read.filledToday || !DayCheckTime.inWindow(local.toLocalTime(), DayCheckTime.remindAt(quietFrom, quietTo))) return null
        val subject = "$DAY_CHECK_SUBJECT_PREFIX${local.toLocalDate()}"
        return if (ledger.has(PushType.DAY_CHECK, subject)) null else Candidate(PushType.DAY_CHECK, listOf(subject), PushContent.DayCheck)
    }

    /**
     * T4: the key is marked INVALID, or the last run that stored data ended 24 h or more ago and a run started at least
     * 24 h after it. Once per incident: the subject is the last success (`never` without one), so only a new success
     * opens a new incident.
     */
    fun garmin(health: GarminHealth, ledger: Ledger, now: Instant): Candidate? {
        val success = health.lastSuccessAt
        val attempt = health.lastAttemptAt
        val stale = success != null && attempt != null &&
            Duration.between(success, now) >= GARMIN_STALE && !attempt.isBefore(success.plus(GARMIN_STALE))
        if (health.rejectedAt == null && !stale) return null
        val subject = "since:" + (success?.toString() ?: "never")
        if (ledger.has(PushType.GARMIN, subject)) return null
        return Candidate(PushType.GARMIN, listOf(subject), PushContent.Garmin)
    }

    /**
     * T1: every activity that ended after the first subscription (a backfill never notifies), at least 10 min and at
     * most 12 h before [now], without a ledger row, whose due day (end + 10 min) still had room under the cap and the
     * T1 maximum (over the cap a T1 is dropped, not moved). Several make one push.
     */
    fun workout(
        activities: List<NotifyActivity>,
        firstSubscriptionAt: Instant?,
        ledger: Ledger,
        dailyCap: Int,
        now: Instant,
        zone: ZoneId,
    ): Candidate? {
        val firstSubscription = firstSubscriptionAt ?: return null
        val today = now.atZone(zone).toLocalDate()
        if (ledger.pushesOn(today, PushType.WORKOUT) >= WORKOUT_MAX_PER_DAY) return null
        val due = activities.filter { activity ->
            val end = activity.end ?: return@filter false
            val dueAt = end.plus(WORKOUT_DELAY)
            val dueDate = dueAt.atZone(zone).toLocalDate()
            end.isAfter(firstSubscription) &&
                !now.isBefore(dueAt) &&
                Duration.between(end, now) <= WORKOUT_WINDOW &&
                !ledger.has(PushType.WORKOUT, activity.id.toString()) &&
                ledger.pushesOn(dueDate) < dailyCap &&
                ledger.pushesOn(dueDate, PushType.WORKOUT) < WORKOUT_MAX_PER_DAY
        }.sortedWith(compareBy({ it.end }, { it.id }))
        if (due.isEmpty()) return null
        val single = due.singleOrNull()
        val content = PushContent.Workouts(
            activities = due,
            yesterday = single != null && single.startDate != today,
            highlight = single?.let { highlight(it, activities) },
        )
        return Candidate(PushType.WORKOUT, due.map { it.id.toString() }, content)
    }

    /**
     * PO doc T1 "Highlight", first match: the longest of its sport this year (at least 5 earlier ones), this month (at
     * least 3 earlier), or the 5th, 10th, ... 30th workout this month. Longest by distance when it has one, else by duration.
     */
    fun highlight(activity: NotifyActivity, all: List<NotifyActivity>): Highlight? {
        val start = activity.startTime
        val kind = PlannedKind.ofTypeKey(activity.typeKey)
        val earlier = all.filter { it.id != activity.id && it.startTime != null && start != null && it.startTime.isBefore(start) }
        if (kind != null) {
            val byDistance = (activity.distanceMeters ?: 0.0) > 0.0
            fun measure(a: NotifyActivity): Double = (if (byDistance) a.distanceMeters else a.durationSeconds) ?: 0.0
            val sameSport = earlier.filter { PlannedKind.ofTypeKey(it.typeKey) == kind }
            val year = sameSport.filter { it.startDate.year == activity.startDate.year }
            if (year.size >= LONGEST_YEAR_EARLIER && year.all { measure(it) < measure(activity) }) return Highlight.LongestYear
            val month = year.filter { it.startDate.month == activity.startDate.month }
            if (month.size >= LONGEST_MONTH_EARLIER && month.all { measure(it) < measure(activity) }) return Highlight.LongestMonth
        }
        val n = 1 + earlier.count { it.startDate.year == activity.startDate.year && it.startDate.month == activity.startDate.month }
        return if (n in COUNT_MILESTONES) Highlight.CountMonth(n) else null
    }

    /**
     * T3: the first spot whose follow-up is due, not pushed for this episode (subject `<part>:<episode start>`) and not
     * for this spot in the last 3 days, from quiet-hours end + 2 h. [ignoreTime] asks "due today at all" (T2 waits for it).
     */
    fun bodyCheck(
        followUps: List<BodyFollowUp>,
        ledger: Ledger,
        quietTo: LocalTime,
        now: Instant,
        zone: ZoneId,
        ignoreTime: Boolean = false,
    ): Candidate? {
        if (!ignoreTime && !afterQuietEnd(now, zone, quietTo, BODY_CHECK_AFTER_QUIET)) return null
        val sent = ledger.sentOf(PushType.BODY_CHECK)
        val spot = followUps.sortedWith(compareBy({ it.part }, { it.episodeStart })).firstOrNull { followUp ->
            val subject = "${followUp.part}:${followUp.episodeStart}"
            sent.none { it.subject == subject } &&
                sent.none { it.subject.substringBefore(':') == followUp.part && Duration.between(it.sentAt, now) < BODY_CHECK_SPACING }
        } ?: return null
        return Candidate(PushType.BODY_CHECK, listOf("${spot.part}:${spot.episodeStart}"), PushContent.BodyCheck)
    }

    /** A5: T2's extra mode, at least 2 days after the last weigh-in, at most 3 T2 pushes per ISO week (the regular one included). */
    const val EXTRA_MIN_COMPLETE_DAYS = 7
    const val EXTRA_GAP_DAYS = 2L
    const val EXTRA_MAX_PER_WEEK = 3

    /**
     * A5: T2 is in extra mode while the target is learning (at least 7 complete log days in the 28-day window) and the weight
     * grip is NOISY. It ends as soon as the grip is OK or SPARSE (SPARSE is solved by the normal cadence).
     */
    fun extraWeighIns(completeLogDays: Int, grip: WeightGrip?): Boolean =
        completeLogDays >= EXTRA_MIN_COMPLETE_DAYS && grip == WeightGrip.NOISY

    /**
     * T2. Without a weigh plan ([weighDays] empty; ADR 0022 F25.3 retired the one weigh day): no weigh-in for N days (the last
     * one N or more days before today, or none), on any day, from quiet-hours end + 30 min, once per last weigh-in (subject: its
     * date, `none` without one), and never on a day with a T3 sent or due (T3 goes first and T2 waits a day; a push held by the
     * cap moves to the next slot).
     *
     * With a plan (ADR 0031 A6): see [plannedWeighIn]; the gap rule above does not apply.
     *
     * A5 with F24.8.4, [extra] ([extraWeighIns]): additive. The regular push of the gap above still comes (with the extra body);
     * besides it an extra push (subject `extra:<last weigh-in date>`) is due once the last weigh-in is 2 or more days old (with a
     * plan: only on an unplanned day). Every extra push, and without a plan every T2 in extra mode, needs this ISO week to have
     * fewer than 3 T2 pushes (planned ones included) and no T2 today or yesterday (local dates). The cadence still switches T2 off.
     */
    fun weighIn(
        lastWeighIn: LocalDate?,
        cadence: WeighCadence,
        weighDays: Set<DayOfWeek>,
        ledger: Ledger,
        quietTo: LocalTime,
        bodyCheckDueToday: Boolean,
        now: Instant,
        zone: ZoneId,
        extra: Boolean,
        /** A8.1: with [quietTo], where the plan window starts. */
        quietFrom: LocalTime,
    ): Candidate? {
        if (cadence == WeighCadence.OFF) return null
        val today = now.atZone(zone).toLocalDate()
        val planned = weighDays.isNotEmpty()
        if (planned && today.dayOfWeek in weighDays) return plannedWeighIn(lastWeighIn, ledger, quietFrom, quietTo, now, zone)
        if (!afterQuietEnd(now, zone, quietTo, WEIGH_IN_AFTER_QUIET)) return null
        if (bodyCheckDueToday || ledger.pushesOn(today, PushType.BODY_CHECK) > 0) return null
        val subject = lastWeighIn?.toString() ?: "none"
        val regular = !planned &&
            (lastWeighIn == null || !lastWeighIn.isAfter(today.minusDays(cadence.days))) &&
            !ledger.has(PushType.WEIGH_IN, subject)
        if (!extra) return if (regular) Candidate(PushType.WEIGH_IN, listOf(subject), PushContent.WeighIn) else null
        if (weighInsThisWeek(ledger, today) >= EXTRA_MAX_PER_WEEK) return null
        // F24.8.4: never daily, also when a late weigh-in opens a new gap: no T2 on the local day after a day with one (or twice a day)
        if (ledger.pushesOn(today, PushType.WEIGH_IN) > 0 || ledger.pushesOn(today.minusDays(1), PushType.WEIGH_IN) > 0) return null
        if (regular) return Candidate(PushType.WEIGH_IN, listOf(subject), PushContent.WeighInExtra)
        val extraSubject = "$EXTRA_SUBJECT_PREFIX$subject"
        val old = lastWeighIn == null || !lastWeighIn.isAfter(today.minusDays(EXTRA_GAP_DAYS))
        return if (old && !ledger.has(PushType.WEIGH_IN, extraSubject)) Candidate(PushType.WEIGH_IN, listOf(extraSubject), PushContent.WeighInExtra) else null
    }

    /**
     * ADR 0031 A6, T2 on a planned weigh day: due inside [planWindow] of today, only while no weigh-in of today exists, once per
     * date (subject `plan:<date>`, so editing the plan never sends twice). Never moved to the next day: past the window it is
     * gone. Only the planner's priority, the cap and the 60-minute gap hold it within the window (a T3 due today goes first by
     * priority; no "T3 day" rule, which would move it a day). Always the regular body: it is the planned weigh-in, not an extra.
     */
    private fun plannedWeighIn(lastWeighIn: LocalDate?, ledger: Ledger, quietFrom: LocalTime, quietTo: LocalTime, now: Instant, zone: ZoneId): Candidate? {
        val today = now.atZone(zone).toLocalDate()
        if (lastWeighIn == today) return null
        val (from, until) = planWindow(today, zone, quietFrom, quietTo)
        if (now.isBefore(from) || !now.isBefore(until)) return null
        val subject = "$PLAN_SUBJECT_PREFIX$today"
        if (ledger.has(PushType.WEIGH_IN, subject)) return null
        return Candidate(PushType.WEIGH_IN, listOf(subject), PushContent.WeighIn)
    }

    /**
     * ADR 0031 A6 with A7.2 and A8.1: the plan window of [date], as instants: from the morning start ([planStart]) + 30 min
     * until 12:00 local, and at least 2 hours long (a late quiet end gives start + 2 h), never past the end of [date] (never
     * moved to the next day). The start is always a morning time (04:00-11:00), so it never falls in a DST gap or fold of
     * a zone that shifts at night.
     */
    fun planWindow(date: LocalDate, zone: ZoneId, quietFrom: LocalTime, quietTo: LocalTime): Pair<Instant, Instant> {
        val from = date.atTime(planStart(quietFrom, quietTo)).atZone(zone).toInstant().plus(WEIGH_IN_AFTER_QUIET)
        val until = maxOf(date.atTime(PLAN_UNTIL).atZone(zone).toInstant(), from.plus(PLAN_MIN_WINDOW))
        return from to minOf(until, date.plusDays(1).atStartOfDay(zone).toInstant())
    }

    /**
     * A8.1: the quiet end the plan window starts from: [quietTo] when it is a morning time (04:00 to 11:00, both included) of
     * real quiet hours; else (no quiet hours, or quiet hours that end at night, in the afternoon or the evening) 07:00, the
     * default quiet end, so the window opens at 07:30.
     */
    fun planStart(quietFrom: LocalTime, quietTo: LocalTime): LocalTime =
        if (quietFrom != quietTo && quietTo in MORNING_FROM..MORNING_UNTIL) quietTo else NotificationDefaults.QUIET_TO

    /** A6: the plan window ends at 12:00 local and lasts at least 2 hours. */
    val PLAN_UNTIL: LocalTime = LocalTime.NOON
    val PLAN_MIN_WINDOW: Duration = Duration.ofHours(2)

    /** A8.1: a quiet end in this range starts the plan window; any other the default 07:00. */
    val MORNING_FROM: LocalTime = LocalTime.of(4, 0)
    val MORNING_UNTIL: LocalTime = LocalTime.of(11, 0)

    /** A6: the ledger subject of a planned push is `plan:<date>`. */
    const val PLAN_SUBJECT_PREFIX = "plan:"

    /** F24.8.4: the ledger subject of an A5 extra push is `extra:<last weigh-in date>`, apart from the regular one of the gap. */
    const val EXTRA_SUBJECT_PREFIX = "extra:"

    /** The T2 pushes (not rows) sent in the Monday-Sunday week of [today], by their local date. */
    private fun weighInsThisWeek(ledger: Ledger, today: LocalDate): Int {
        val monday = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
        return ledger.sentOf(PushType.WEIGH_IN).filter { !it.localDate.isBefore(monday) && !it.localDate.isAfter(monday.plusDays(6)) }
            .map { it.sentAt }.distinct().size
    }

    /**
     * T5: from Sunday 19:00 to the end of Monday, about the Monday-Sunday week of that Sunday, only when it has an
     * activity; once per ISO week (subject `2026-W48`).
     */
    fun week(activities: List<NotifyActivity>, ledger: Ledger, now: Instant, zone: ZoneId): Candidate? {
        val local = now.atZone(zone)
        val date = local.toLocalDate()
        val monday = when {
            date.dayOfWeek == DayOfWeek.SUNDAY && !local.toLocalTime().isBefore(WEEK_AT) -> date.minusDays(6)
            date.dayOfWeek == DayOfWeek.MONDAY -> date.minusDays(7)
            else -> return null
        }
        val week = activities.filter { !it.startDate.isBefore(monday) && !it.startDate.isAfter(monday.plusDays(6)) }
        if (week.isEmpty()) return null
        val subject = "%d-W%02d".format(monday.get(IsoFields.WEEK_BASED_YEAR), monday.get(IsoFields.WEEK_OF_WEEK_BASED_YEAR))
        if (ledger.has(PushType.WEEK, subject)) return null
        val previous = activities.count { !it.startDate.isBefore(monday.minusDays(7)) && it.startDate.isBefore(monday) }
        val content = PushContent.Week(
            count = week.size,
            seconds = week.sumOf { it.durationSeconds ?: 0.0 },
            meters = week.sumOf { it.distanceMeters ?: 0.0 },
            previousCount = previous,
        )
        return Candidate(PushType.WEEK, listOf(subject), content)
    }

    private const val LONGEST_YEAR_EARLIER = 5
    private const val LONGEST_MONTH_EARLIER = 3
    private val COUNT_MILESTONES = setOf(5, 10, 15, 20, 25, 30)
}
