package dev.opencoach.stub

import java.time.DayOfWeek
import java.time.LocalDate

/**
 * The scenarios of ADR 0006 section 2, as ranges of days relative to today (today = 0, yesterday = -1). Every
 * generator and endpoint asks here, so a scenario is defined in exactly one place.
 */
/**
 * Whole-stub variants, chosen at start with `STUB_SCENARIO`. [REST_PAID_OFF] (ADR 0011 section 3): yesterday is a
 * TAKE_IT_EASY day without any activity, today is clearly good with no worse sign, so `GET /api/home` carries
 * the `REST_PAID_OFF` reason. The default keeps today EASY (ADR 0009 H7).
 */
enum class StubScenario(val id: String) {
    DEFAULT("default"),
    REST_PAID_OFF("rest-paid-off"),
    /** ADR 0014 T1: today READY with every sign in line, 7 h 50 against a 7 h 30 need, no session yesterday, a busy day. */
    GOOD_DAY("good-day"),
    /** ADR 0014 T2: today's sleep and HRV are not served all day (the night has not reached Garmin yet). */
    NIGHT_PENDING("night-pending"),
    /** ADR 0014 T3: a new user, data only for days -4..0, in the onboarding shape (no HRV band, no resting HR). */
    NEW("new"),
    /** ADR 0014 T7: no activity in the last 28 days (days -27..0). */
    NO_TRAINING("no-training"),
    /** ADR 0020 F1: VO2 max +1.5 over 12 weeks, resting HR -2 bpm and HRV +4 ms (4 weeks against 4 weeks), load steady: the settled week is FITTER. */
    FITTER("fitter"),
    /** ADR 0020 F3: the last full week has load ratio about 1.4, resting HR +3 bpm over 4 weeks and at most 3 of 7 recovered mornings: the settled week is WATCH. */
    WATCH("watch"),
    /** ADR 0020 F4: the settled week is the default one, the current week piles up load (ratio from 1.5) and its mornings before today are poor (W15: a body sign): STABLE with an early WATCH. */
    EARLY_WATCH("early-watch"),
    /**
     * B5 proposal section 10 (N14): the LONG-day and REST-day shapes of the carb guide. Every Sunday carries ONE ride (it replaces the scenario weeks' session) of exactly
     * [Scenarios.LONG_DAY_RIDE_MINUTES] minutes (08:00, a done activity with a training effect: the fixed Sunday session of the profile
     * is done), and the Monday after it is a REST day (no activity). Everything else is the default history.
     */
    LONG_DAY("long-day"),
}

internal object Scenarios {
    /** About 130 days ending today (ADR 0011 trends need 90 values in the 180-day window). */
    const val WINDOW_DAYS = 130L

    fun inWindow(rel: Long) = rel in -(WINDOW_DAYS - 1)..0

    /** Start of history: baselines are not ready (Garmin has no resting HR or HRV baseline yet). */
    fun onboarding(rel: Long) = rel in -129L..-122L

    /** No data on any date endpoint. */
    fun gap(rel: Long) = rel in -60L..-54L

    /** The days have data, but Garmin has no Body Battery report for them. */
    fun noBodyBatteryReport(rel: Long) = rel in -45L..-40L

    /** A daily basketball session: high training load, load ratio above 1.3. */
    fun basketballStreak(rel: Long) = rel in -20L..-14L

    /** A yoga/recovery week: low load, high sleep scores, HRV above baseline. */
    fun yogaWeek(rel: Long) = rel in -10L..-4L

    /** A late ride that ends after midnight (ADR 0007 section 1: the night's wake is later, so morning 1 is the ride's end date). */
    fun lateNightRide(rel: Long) = rel == -2L

    /** A session yesterday evening: morning 2 is still in the future (ADR 0007 NOT_YET). */
    fun eveningYesterday(rel: Long) = rel == -1L

    /** Days whose daily heart rate has null cells (D6): minutes without a reading. */
    val nullHeartRateCellDays = setOf(-77L, -66L, -47L, -33L, -21L, -12L, -9L, -3L)

    // ADR 0008 section 5 (S2, S3, S5, S6). Every rule that decides WHICH days is here; Days applies it.

    /**
     * S1 to S4 (ADR 0008 amendment #337 point 8): the nights that a session decides, as the shift from an ordinary night. Such a night is never a scattered
     * poor one and has a smaller noise ([Days]), so that the card is clear after a few months of them; the morning after it is ordinary again.
     */
    enum class SessionNight(val hrv: Int = 0, val restingHr: Int = 0, val sleepScore: Int = 0) {
        /** S2: the Saturday run. */
        RUN(hrv = -12, restingHr = 7),

        /**
         * The night of yesterday's run, with yesterday evening's basketball after it: today then shows a recovery that is BEHIND (ADR 0014 S8c). The resting HR
         * moves less than after [RUN], or this one morning after a single day of basketball would hide S4 on Sundays.
         */
        RUN_AND_BASKETBALL(hrv = -12, restingHr = 2),

        /** S3: strength on Tuesday evening costs sleep, strength on Thursday morning gives some. */
        EVENING_STRENGTH(sleepScore = -6),
        MORNING_STRENGTH(sleepScore = 6),

        /** S1: yoga helps. */
        YOGA(hrv = 16),

        /** S1 and S4: one day of basketball costs a little, the second in a row a lot. */
        BASKETBALL(hrv = -3),
        SECOND_BASKETBALL(hrv = -17, restingHr = 6),
    }

    /** The session of [rel] whose night is the one before the next day, or null when that night is ordinary or belongs to one of the two scenario weeks. */
    fun nightAfter(rel: Long, weekday: DayOfWeek): SessionNight? {
        if (!rhythmDay(rel) || !rhythmDay(rel + 1)) return null
        return when (roundDay(rel, weekday)) {
            RoundDay.FIRST_BASKETBALL -> SessionNight.BASKETBALL
            RoundDay.SECOND_BASKETBALL -> SessionNight.SECOND_BASKETBALL
            RoundDay.YOGA -> SessionNight.YOGA
            null -> when (weekday) {
                DayOfWeek.TUESDAY -> SessionNight.EVENING_STRENGTH
                DayOfWeek.SATURDAY -> if (eveningYesterday(rel)) SessionNight.RUN_AND_BASKETBALL else SessionNight.RUN
                // Yesterday evening's basketball comes after the morning's strength, so today's night does not gain from it.
                DayOfWeek.THURSDAY -> SessionNight.MORNING_STRENGTH.takeUnless { eveningYesterday(rel) }
                else -> null
            }
        }
    }

    enum class RoundDay { FIRST_BASKETBALL, SECOND_BASKETBALL, YOGA }

    private const val ROUND_DAYS = 8L
    private val rounds = -115L..-60L
    private val yogaWeekdays = setOf(DayOfWeek.MONDAY, DayOfWeek.WEDNESDAY, DayOfWeek.FRIDAY)

    /**
     * S1 and S4: one yoga week and one basketball streak are one coincidence each, so before the gap week both sports come back in rounds of [ROUND_DAYS]
     * days, each round one weekday later than the one before. They replace the weekly session of that day; yoga leaves the sessions of S2 and S3 alone.
     */
    fun roundDay(rel: Long, weekday: DayOfWeek): RoundDay? = if (rel !in rounds) null else when ((rel - rounds.first) % ROUND_DAYS) {
        0L -> RoundDay.FIRST_BASKETBALL
        1L -> RoundDay.SECOND_BASKETBALL
        in 3L..7L -> RoundDay.YOGA.takeIf { weekday in yogaWeekdays }
        else -> null
    }

    /** S5: exactly this many "Stub hike" Fridays. */
    const val HIKE_COUNT = 3

    /** A day on the weekly rhythm: not one of the two scenario weeks, inside the window, with data. */
    fun rhythmDay(rel: Long) = inWindow(rel) && !gap(rel) && !basketballStreak(rel) && !yogaWeek(rel)

    /**
     * S5: the Fridays that may carry a hike: before the scenario weeks (relative day -22 or earlier), and neither the
     * Friday nor the Saturday morning after it (its morning 1) in the onboarding days, the gap or the no-Body-Battery days.
     * Days picks the newest [HIKE_COUNT] of them.
     */
    fun hikeCandidate(rel: Long) =
        rel <= -22L && inWindow(rel) && !onboarding(rel) && !gap(rel) && !gap(rel + 1) && !noBodyBatteryReport(rel) && !noBodyBatteryReport(rel + 1)

    /** S6: today a short morning walk, after the wake; it is served once it has completed. */
    fun walkDay(rel: Long) = rel == 0L

    // ADR 0010 section 9 (J4): the moments of yesterday. Every rule that decides WHICH events and WHEN is here.

    /** J4: yesterday carries the moment events below (instead of the random recovery of the other days). */
    fun momentsDay(rel: Long) = rel == -1L

    /** One Body Battery event of the J4 day: local wall-clock start, length and Garmin's impact. */
    class MomentEvent(val type: String, val startLocal: java.time.LocalTime, val minutes: Int, val impact: Int)

    /** J4: a relaxed RECOVERY (+12), a STRESS (-6) and a RECOVERY of 8 minutes (+2, below any threshold: never a moment). */
    val momentEvents = listOf(
        MomentEvent("STRESS", java.time.LocalTime.of(9, 30), 35, -6),
        MomentEvent("RECOVERY", java.time.LocalTime.of(11, 20), 8, 2),
        MomentEvent("RECOVERY", java.time.LocalTime.of(15, 10), 50, 12),
    )

    /** J4: the window of the long RECOVERY, in which the heart rate is [MOMENT_HEART_RATE_DROP] bpm below the usual. */
    val momentRecoveryStart: java.time.LocalTime = java.time.LocalTime.of(15, 10)
    val momentRecoveryEnd: java.time.LocalTime = java.time.LocalTime.of(16, 0)
    const val MOMENT_HEART_RATE_DROP = 12

    fun momentHeartRateDrop(rel: Long, local: java.time.LocalTime): Int =
        if (momentsDay(rel) && !local.isBefore(momentRecoveryStart) && local.isBefore(momentRecoveryEnd)) MOMENT_HEART_RATE_DROP else 0

    /** Days other than J4 have a random RECOVERY event about three days in four. */
    const val RECOVERY_DAY_SHARE = 0.75

    // ADR 0014 section 7 (T1-T8). The scenario-specific rules; Days and StubServer apply them.

    /** T3: the `new` scenario has data on these days only. */
    fun newUserDay(rel: Long) = rel in -4L..0L

    /** T7: the `no-training` scenario has no activity on these days. */
    fun noTrainingDay(rel: Long) = rel in -27L..0L

    /** T1: today's sleep in seconds (7 h 50) and Garmin's sleep need in minutes (7 h 30). */
    const val GOOD_DAY_SLEEP_SECONDS = 28_200
    const val GOOD_DAY_NEED_MINUTES = 450

    /** T1/T5: today's average stress in `good-day` (Garmin's MEDIUM band), high against any usual day. */
    const val GOOD_DAY_STRESS = 60

    // ADR 0020 section 9 (F1, F3, F4). Dates are relative to the judged Sunday: the Sunday before today's ISO week.

    /** The judged week of ADR 0020 section 1 ends on this Sunday (on a Monday: yesterday). */
    fun judgedSunday(today: LocalDate): LocalDate = today.minusDays(today.dayOfWeek.value.toLong())

    /**
     * F1: VO2 max rises this much per day. The verdict compares the latest value with the NEWEST one within 28 days around
     * E-84 (about 8 weeks back), so 0.03 a day gives about +1.7 there and about +2.5 over the 12 weeks; the default 0.01
     * (about +0.6) stays below the 1.0 bar.
     */
    const val FITTER_VO2_PER_DAY = 0.03
    const val DEFAULT_VO2_PER_DAY = 0.01

    /** F1: resting HR / HRV of the 4 weeks up to the judged Sunday sit this far from those of the 4 weeks before (half each way). */
    const val FITTER_RESTING_HR_SHIFT = 1
    const val FITTER_HRV_SHIFT = 2

    /** F3: resting HR is this much higher on every day of the 4 weeks up to today than before them (about +3 net: the history before has its own streak and yoga weeks). */
    const val WATCH_RESTING_HR_RISE = 5

    /** F3: the days of the judged week (0 = the Sunday) that are poor nights (the stub's "bad day" shape): 5 of 7, so at most 2 mornings recover. */
    val watchBadDaysBack = setOf(0L, 1L, 2L, 3L, 5L)

    /** F3: every day of the judged week carries one extra ride of this many minutes (a heavy week: load ratio about 1.4). */
    const val WATCH_EXTRA_RIDE_MINUTES = 100

    /** F4: all the extra load of the current week (days after the judged Sunday), spread over those days, one basketball session each, 30 to 150 minutes. */
    const val EARLY_WATCH_TOTAL_LOAD = 920.0
    const val EARLY_WATCH_MIN_MINUTES = 30
    const val EARLY_WATCH_MAX_MINUTES = 150

    /** N14 (`long-day`): the Sunday ride, in minutes (a LONG day of 180 minutes or more, B5 section 3) and its local start. */
    const val LONG_DAY_RIDE_MINUTES = 210
    val longDayRideStart: java.time.LocalTime = java.time.LocalTime.of(8, 0)

    /** Garmin's sleep need outside the scenarios: 8 h, plus 45 min during the basketball streak. */
    const val SLEEP_NEED_MINUTES = 480
    const val STREAK_EXTRA_NEED_MINUTES = 45
}
