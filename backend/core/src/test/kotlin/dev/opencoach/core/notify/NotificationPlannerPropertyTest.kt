package dev.opencoach.core.notify

import dev.opencoach.core.weight.WeightGrip
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.time.Clock
import java.time.DayOfWeek
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.temporal.ChronoUnit
import kotlin.random.Random

/**
 * ADR 0031 section 2 (rulings L1) invariants as a property test (test-levels standard, "Safety invariants"): seeded random
 * worlds (settings, devices, activities that arrive late, weigh-ins, body follow-ups, failing or rejected Garmin runs, and
 * a prior ledger that may already break the cap or the gap) are run through [NotificationPlanner] on a 5-minute tick for
 * four days; every push it plans is "accepted" into the ledger. An oracle that does NOT call the planner or
 * [PushCandidates] then checks the WHOLE resulting ledger:
 *
 * never in quiet hours or a pause or with the switch off, never over the cap per local date, never < 60 min apart, never
 * twice per (type, subject), T1 only for activities that ended after the first subscription, 10 min to 12 h after the end,
 * at most 2 a day; T2 without a weigh plan after its gap on any day, from quiet end + 30 min; with a plan (A6) only
 * `plan:<today>` on a planned day inside its morning window (A8.1, never at night) while no weigh-in of today exists (never a day late, never held by a T3
 * day, the regular body), or an extra on an unplanned day (A5 extra mode, F24.8.4:
 * besides that an `extra:<date>` push on any day after a 2-day gap, at most 3 T2 per ISO week, the extra body, never a T2 on
 * two consecutive local days, with weigh-ins that sync days late); T3 at most once per 3
 * days per spot, from quiet end + 2 h; T4 only during an incident; T5 only Sunday 19:00 to Monday. Priority and liveness:
 * whenever the global gates are open, a due T4 is sent, else a due T1, else a T3 before a T2 or T5, and a due planned T2
 * when none of those is due.
 */
class NotificationPlannerPropertyTest {
    private val zone = ZoneId.of("Europe/Amsterdam")
    private val planner = NotificationPlanner(Clock.systemUTC(), zone)
    private val tick = Duration.ofMinutes(5)
    private val days = 4L

    private class Arrival(val activity: NotifyActivity, val visibleFrom: Instant)
    private class Window(val part: String, val episodeStart: LocalDate, val from: LocalDate, val to: LocalDate)
    private class Run(val start: Instant, val success: Boolean)

    /** A weigh-in of [date] that the snapshot sees from [visibleFrom] (a late sync shows it days after its date). */
    private class WeighIn(val date: LocalDate, val visibleFrom: Instant)

    private class World(
        val settings: NotificationSettings,
        val firstSubscriptionAt: Instant?,
        val arrivals: List<Arrival>,
        val weighIns: List<WeighIn>,
        val windows: List<Window>,
        val runs: List<Run>,
        val rejected: Pair<Instant, Instant?>?,
        val start: Instant,
        val prior: List<SentPush>,
        /** A5: the target's learning, fixed for the run. */
        val completeLogDays: Int = 0,
        val grip: WeightGrip? = null,
    ) {
        /** A5, written here without [PushCandidates]: T2 is in extra mode with 7 complete log days and a NOISY grip. */
        val extra: Boolean get() = completeLogDays >= 7 && grip == WeightGrip.NOISY
    }

    // ------------------------------------------------------------------------------------------------ the worlds

    private fun Random.time(): LocalTime = LocalTime.of(nextInt(24), nextInt(4) * 15)

    private fun world(seed: Int): World {
        val r = Random(seed)
        val startDay = LocalDate.of(2026, 1, 1).plusDays(r.nextLong(365))
        val start = startDay.atStartOfDay(zone).toInstant()
        val end = start.plus(Duration.ofDays(days))
        fun instantBetween(from: Instant, to: Instant) = from.plusSeconds(r.nextLong(Duration.between(from, to).seconds.coerceAtLeast(1)))
        val quietFrom = r.time()
        val enabled = r.nextInt(10) != 0
        val switches = PushTypes(r.nextInt(10) < 7, r.nextInt(10) < 7, r.nextInt(10) < 7, r.nextInt(10) < 7, r.nextInt(10) < 7)
        val cadence = WeighCadence.entries[r.nextInt(3)]
        // The retired weigh day (F25.3) is still drawn, so the worlds stay as they were; a stream of its own picks the A6 plan:
        // none (the cadence on any day), the one-day plan V37 makes of a weekly weigh day, or 1-4 random days.
        val oldWeighDay = if (r.nextInt(10) < 3) null else DayOfWeek.of(r.nextInt(1, 8))
        val p = Random(seed * 17 + 3)
        val weighDays = when (p.nextInt(10)) {
            in 0..4 -> emptySet()
            in 5..6 -> setOfNotNull(oldWeighDay)
            else -> (0 until p.nextInt(1, 5)).map { DayOfWeek.of(p.nextInt(1, 8)) }.toSet()
        }
        val settings = NotificationSettings(
            enabled = enabled,
            types = switches,
            weighCadence = cadence,
            weighDays = weighDays,
            quietFrom = quietFrom,
            quietTo = if (r.nextInt(10) == 0) quietFrom else r.time(),
            dailyCap = r.nextInt(1, 4),
            details = r.nextBoolean(),
            pausedUntil = if (r.nextInt(5) == 0) instantBetween(start.minus(Duration.ofDays(1)), end) else null,
            language = if (r.nextBoolean()) "nl" else "en",
        ).validated() // A1: types.weighIn follows the cadence
        val firstSubscription = when (r.nextInt(20)) {
            0 -> null
            in 1..12 -> start.minus(Duration.ofHours(r.nextLong(0, 72)))
            else -> start.plus(Duration.ofHours(r.nextLong(0, 30)))
        }
        val keys = listOf("running", "cycling", "strength_training", "walking", "yoga", "padel", null)
        var id = 1L
        fun activity(endAt: Instant, delayHours: Long): Arrival {
            val minutes = r.nextLong(10, 180)
            val startAt = endAt.minus(Duration.ofMinutes(minutes))
            val meters = if (r.nextInt(3) == 0) null else r.nextDouble(500.0, 40_000.0)
            val a = NotifyActivity(id++, keys[r.nextInt(keys.size)], startAt, startAt.atZone(zone).toLocalDate(), minutes * 60.0, meters)
            return Arrival(a, endAt.plus(Duration.ofMinutes(r.nextLong(0, delayHours * 60 + 1))))
        }
        val history = (0 until r.nextInt(12)).map { activity(instantBetween(start.minus(Duration.ofDays(200)), start.minus(Duration.ofDays(3))), 1) }
        val recent = (0 until r.nextInt(14)).map { activity(instantBetween(start.minus(Duration.ofDays(3)), end), 14) }
        val weighIns = (0 until r.nextInt(5)).map { startDay.minusDays(30).plusDays(r.nextLong(35)) }.map { WeighIn(it, it.atStartOfDay(zone).toInstant()) }
        val parts = listOf("knee-left", "lower-back", "abs")
        val windows = (0 until r.nextInt(4)).map {
            val from = startDay.minusDays(1).plusDays(r.nextLong(5))
            Window(parts[r.nextInt(parts.size)], from.minusDays(r.nextLong(1, 10)), from, from.plusDays(r.nextLong(0, 4)))
        }
        val failFrom = if (r.nextInt(3) == 0) instantBetween(start.minus(Duration.ofDays(2)), end) else null
        val recoverAt = failFrom?.let { if (r.nextBoolean()) instantBetween(it, end.plus(Duration.ofHours(1))) else null }
        val runs = generateSequence(start.minus(Duration.ofDays(3)).truncatedTo(ChronoUnit.HOURS)) { it.plus(Duration.ofHours(2)) }
            .takeWhile { it.isBefore(end) }
            .map { at -> Run(at, failFrom == null || at.isBefore(failFrom) || (recoverAt != null && !at.isBefore(recoverAt))) }
            .filter { r.nextInt(8) != 0 } // a missed round (server asleep)
            .toList()
        val rejected = failFrom?.takeIf { r.nextBoolean() }?.let { it to recoverAt }
        val types = CLASSIC_TYPES
        val prior = (0 until r.nextInt(5)).map {
            val at = instantBetween(start.minus(Duration.ofDays(2)), start.plus(PRIOR_HOURS))
            SentPush(types[r.nextInt(types.size)], "prior-$it", at, at.atZone(zone).toLocalDate())
        }
        // A5, from a second stream so the worlds above stay as they were: about a third learns with a NOISY grip, some of
        // those already had T2 pushes earlier in the ISO week of the start (up to the first 6 h of the run).
        val a5 = Random(seed * 31 + 7)
        val grip = if (a5.nextInt(3) == 0) WeightGrip.NOISY else listOf(WeightGrip.OK, WeightGrip.SPARSE, null)[a5.nextInt(3)]
        val completeLogDays = a5.nextInt(0, 21)
        val monday = startDay.minusDays(startDay.dayOfWeek.value - 1L).atStartOfDay(zone).toInstant()
        val priorT2 = if (grip == WeightGrip.NOISY && a5.nextBoolean()) {
            (0 until a5.nextInt(1, 4)).map {
                val at = monday.plusSeconds(a5.nextLong(Duration.between(monday, start.plus(PRIOR_HOURS)).seconds))
                SentPush(PushType.WEIGH_IN, "prior-t2-$it", at, at.atZone(zone).toLocalDate())
            }
        } else {
            emptyList()
        }
        // F24.8.4: weigh-ins during the run, some of them synced up to 3 days after their date (late).
        val lateWeighIns = (0 until a5.nextInt(0, 5)).map {
            val date = startDay.minusDays(1).plusDays(a5.nextLong(5))
            val late = if (a5.nextBoolean()) Duration.ofMinutes(a5.nextLong(0, 3 * 24 * 60)) else Duration.ZERO
            WeighIn(date, date.atTime(LocalTime.of(7, 0)).atZone(zone).toInstant().plus(late))
        }
        return World(settings, firstSubscription, history + recent, weighIns + lateWeighIns, windows, runs, rejected, start, prior + priorT2, completeLogDays, grip)
    }

    // ------------------------------------------------------------------------------------------------ what the world shows at a moment

    private fun lastSuccess(w: World, now: Instant): Instant? = w.runs.filter { it.success && it.start.plusSeconds(60) <= now }.maxOfOrNull { it.start.plusSeconds(60) }
    private fun lastAttempt(w: World, now: Instant): Instant? = w.runs.filter { it.start.plusSeconds(60) <= now }.maxOfOrNull { it.start }
    private fun rejectedAt(w: World, now: Instant): Instant? = w.rejected?.let { (from, until) -> from.takeIf { !now.isBefore(from) && (until == null || now.isBefore(until)) } }
    private fun visible(w: World, now: Instant) = w.arrivals.filter { !it.visibleFrom.isAfter(now) }.map { it.activity }
    /** The latest weigh-in date the snapshot sees at [now]: synced by then, and not after the local date. */
    private fun lastWeighIn(w: World, now: Instant): LocalDate? {
        val today = now.atZone(zone).toLocalDate()
        return w.weighIns.filter { !it.visibleFrom.isAfter(now) && !it.date.isAfter(today) }.maxOfOrNull { it.date }
    }
    /** The open follow-up of each spot on [today] (one episode per spot, as `BodyEpisodes` has). */
    private fun windowsOn(w: World, today: LocalDate) = w.windows.filter { !today.isBefore(it.from) && !today.isAfter(it.to) }.distinctBy { it.part }

    private fun snapshot(w: World, now: Instant): NotificationSnapshot {
        val today = now.atZone(zone).toLocalDate()
        return NotificationSnapshot(
            activities = visible(w, now),
            lastWeighIn = lastWeighIn(w, now),
            followUps = windowsOn(w, today).map { BodyFollowUp(it.part, it.episodeStart) },
            garmin = GarminHealth(rejectedAt(w, now), lastSuccess(w, now), lastAttempt(w, now)),
            firstSubscriptionAt = w.firstSubscriptionAt,
            completeLogDays = w.completeLogDays,
            weightGrip = w.grip,
        )
    }

    /** A5: the T2 pushes (distinct times) before [t] in the Monday-Sunday week of [today]. */
    private fun t2InWeek(ledger: List<SentPush>, today: LocalDate, t: Instant): Int {
        val monday = today.minusDays(today.dayOfWeek.value - 1L)
        return ledger.filter { it.type == PushType.WEIGH_IN && it.sentAt.isBefore(t) && it.localDate in monday..monday.plusDays(6) }.map { it.sentAt }.distinct().size
    }

    /** A6: with a plan, an extra may go only on an unplanned day. */
    private fun extraDay(w: World, today: LocalDate) = today.dayOfWeek !in w.settings.weighDays

    /** A5 non-vacuity: an extra-mode T2 would be due by its gap and subject at [t], but the ISO week already has 3 T2 pushes. */
    private fun t2HeldByTheWeek(w: World, ledger: List<SentPush>, t: Instant): Boolean {
        val today = t.atZone(zone).toLocalDate()
        val weighed = lastWeighIn(w, t)
        val subject = "extra:" + (weighed?.toString() ?: "none")
        return w.extra && extraDay(w, today) && w.settings.weighCadence != WeighCadence.OFF && (weighed == null || ChronoUnit.DAYS.between(weighed, today) >= 2) &&
            ledger.none { it.type == PushType.WEIGH_IN && it.subject == subject } && atLeast(t, w.settings.quietTo, 30) &&
            t2InWeek(ledger, today, t.plusNanos(1)) >= 3
    }

    /** F24.9.3 non-vacuity: an extra-mode T2 would be due by gap, subject and week limit at [t], but yesterday had a T2 (A5 consecutive-day rule). */
    private fun t2HeldByYesterday(w: World, ledger: List<SentPush>, t: Instant): Boolean {
        val today = t.atZone(zone).toLocalDate()
        val weighed = lastWeighIn(w, t)
        val subject = "extra:" + (weighed?.toString() ?: "none")
        return w.extra && extraDay(w, today) && w.settings.weighCadence != WeighCadence.OFF && (weighed == null || ChronoUnit.DAYS.between(weighed, today) >= 2) &&
            ledger.none { it.type == PushType.WEIGH_IN && it.subject == subject } && atLeast(t, w.settings.quietTo, 30) &&
            t2InWeek(ledger, today, t.plusNanos(1)) < 3 && pushesBefore(ledger, today, t, PushType.BODY_CHECK) == 0 &&
            ledger.none { it.type == PushType.WEIGH_IN && it.localDate == today } &&
            ledger.any { it.type == PushType.WEIGH_IN && it.localDate == today.minusDays(1) }
    }

    /**
     * A6 with A8.1, written here in local wall-clock minutes of the day (not instants, and without [PushCandidates.planWindow]):
     * the window starts at the quiet end when quiet hours exist and end between 04:00 and 11:00 (minute 240 to 660), else at
     * 07:00; it runs from that start + 30 to max(12:00, start + 150). Every such window lies inside 04:30-13:30, so this
     * also rejects a night push; Amsterdam's DST shifts happen at night, so wall-clock minutes are exact here.
     */
    private fun inPlanWindow(t: Instant, today: LocalDate, s: NotificationSettings): Boolean {
        val local = t.atZone(zone)
        if (local.toLocalDate() != today) return false
        val to = minutes(s.quietTo)
        val start = if (s.quietFrom != s.quietTo && to in 240..660) to else 420
        val m = minutes(local.toLocalTime())
        return m >= start + 30 && m < maxOf(720, start + 150)
    }

    /** A6: the planned push of today would be due at [t] by its own rule (T2 on, a planned day, no weigh-in today, the window, not yet sent). */
    private fun planDue(w: World, ledger: List<SentPush>, t: Instant): Boolean {
        val s = w.settings
        val today = t.atZone(zone).toLocalDate()
        return s.weighCadence != WeighCadence.OFF && today.dayOfWeek in s.weighDays && lastWeighIn(w, t) != today &&
            inPlanWindow(t, today, s) && ledger.none { it.type == PushType.WEIGH_IN && it.subject == "plan:$today" }
    }

    /** A6 non-vacuity: the planned push would be due at [t] but a weigh-in of today (visible by now) exists. */
    private fun planSuppressed(w: World, ledger: List<SentPush>, t: Instant): Boolean {
        val s = w.settings
        val today = t.atZone(zone).toLocalDate()
        return s.weighCadence != WeighCadence.OFF && today.dayOfWeek in s.weighDays && lastWeighIn(w, t) == today &&
            inPlanWindow(t, today, s) && ledger.none { it.type == PushType.WEIGH_IN && it.subject == "plan:$today" }
    }

    // ------------------------------------------------------------------------------------------------ the oracle (never calls the planner)

    private fun minutes(t: LocalTime) = t.hour * 60 + t.minute

    private fun quiet(s: NotificationSettings, t: LocalTime): Boolean {
        val m = minutes(t)
        val from = minutes(s.quietFrom)
        val to = minutes(s.quietTo)
        if (from == to) return false
        return if (from < to) m in from until to else m >= from || m < to
    }

    /**
     * A3.8: at least [plus] minutes have passed since quiet hours last ended, as instants (no wrap past midnight): the last
     * moment before or at [t] whose wall-clock time is [quietTo], found by stepping back a minute at a time.
     */
    private fun atLeast(t: Instant, quietTo: LocalTime, plus: Long): Boolean {
        var end = t.truncatedTo(ChronoUnit.MINUTES)
        while (end.atZone(zone).toLocalTime().let { it.hour != quietTo.hour || it.minute != quietTo.minute }) end = end.minusSeconds(60)
        return Duration.between(end, t).toMinutes() >= plus
    }

    private fun pushTimes(ledger: List<SentPush>) = ledger.map { it.sentAt }.distinct().sorted()
    private fun pushesBefore(ledger: List<SentPush>, date: LocalDate, t: Instant, type: PushType? = null) =
        ledger.filter { it.localDate == date && it.sentAt.isBefore(t) && (type == null || it.type == type) }.map { it.sentAt }.distinct().size

    private fun gatesOpen(w: World, ledger: List<SentPush>, t: Instant): Boolean {
        val s = w.settings
        val local = t.atZone(zone)
        val last = ledger.filter { !it.sentAt.isAfter(t) }.maxOfOrNull { it.sentAt }
        return s.enabled && (s.pausedUntil == null || !t.isBefore(s.pausedUntil)) && w.firstSubscriptionAt != null &&
            !quiet(s, local.toLocalTime()) && pushesBefore(ledger, local.toLocalDate(), t.plusNanos(1)) < s.dailyCap &&
            (last == null || last.plusSeconds(3600) <= t)
    }

    private fun incidentSubject(w: World, t: Instant): String? {
        val success = lastSuccess(w, t)
        val attempt = lastAttempt(w, t)
        val stale = success != null && attempt != null && success.plusSeconds(24 * 3600) <= t && attempt >= success.plusSeconds(24 * 3600)
        return if (rejectedAt(w, t) != null || stale) "since:" + (success?.toString() ?: "never") else null
    }

    private fun t4Due(w: World, ledger: List<SentPush>, t: Instant): Boolean =
        w.settings.types.garmin && incidentSubject(w, t)?.let { s -> ledger.none { it.type == PushType.GARMIN && it.subject == s } } == true

    private fun t1Ok(w: World, ledger: List<SentPush>, a: NotifyActivity, t: Instant): Boolean {
        val start = a.startTime ?: return false
        val first = w.firstSubscriptionAt ?: return false
        val end = start.plusMillis(((a.durationSeconds ?: return false) * 1000).toLong())
        val dueDate = end.plusSeconds(600).atZone(zone).toLocalDate()
        val today = t.atZone(zone).toLocalDate()
        return end.isAfter(first) && end.plusSeconds(600) <= t && t <= end.plusSeconds(12 * 3600) &&
            pushesBefore(ledger, dueDate, t) < w.settings.dailyCap && pushesBefore(ledger, dueDate, t, PushType.WORKOUT) < 2 &&
            pushesBefore(ledger, today, t, PushType.WORKOUT) < 2
    }

    private fun t1Due(w: World, ledger: List<SentPush>, t: Instant): Boolean = w.settings.types.workout &&
        visible(w, t).any { a -> ledger.none { it.type == PushType.WORKOUT && it.subject == a.id.toString() } && t1Ok(w, ledger, a, t) }

    private fun t3Ok(w: World, ledger: List<SentPush>, part: String, t: Instant): Boolean =
        ledger.none { it.type == PushType.BODY_CHECK && it.subject.startsWith("$part:") && it.sentAt.isBefore(t) && it.sentAt.plus(Duration.ofDays(3)).isAfter(t) }

    private fun t3Due(w: World, ledger: List<SentPush>, t: Instant): Boolean {
        val local = t.atZone(zone)
        return w.settings.types.bodyCheck && atLeast(t, w.settings.quietTo, 120) &&
            windowsOn(w, local.toLocalDate()).any { win ->
                ledger.none { it.type == PushType.BODY_CHECK && it.subject == "${win.part}:${win.episodeStart}" } && t3Ok(w, ledger, win.part, t)
            }
    }

    /** Every invariant of one push [push] planned at [t] against the ledger [before] it. Returns the violations. */
    private fun violations(w: World, before: List<SentPush>, push: PlannedPush, t: Instant): List<String> = buildList {
        val s = w.settings
        val local: ZonedDateTime = t.atZone(zone)
        val today = local.toLocalDate()
        if (!s.enabled) add("switched off")
        if (s.pausedUntil != null && t.isBefore(s.pausedUntil)) add("paused")
        if (w.firstSubscriptionAt == null) add("no device")
        if (quiet(s, local.toLocalTime())) add("quiet hours")
        if (pushesBefore(before, today, t) >= s.dailyCap) add("over the cap")
        val last = before.maxOfOrNull { it.sentAt }
        if (last != null && Duration.between(last, t) < Duration.ofMinutes(60)) add("less than 60 min after $last")
        if (!s.types.isOn(push.type)) add("type off")
        if (push.subjects.isEmpty() || push.subjects.distinct().size != push.subjects.size) add("bad subjects")
        for (subject in push.subjects) if (before.any { it.type == push.type && it.subject == subject }) add("twice: $subject")
        when (push.type) {
            // T6 has its own worlds and oracle (NotificationPlannerEnergyPropertyTest); these worlds carry no energy line.
            PushType.ENERGY_LOW -> add("T6 planned in a world without an energy line")
            // T7 has its own worlds and oracle (DayCheckPlannerPropertyTest); these worlds carry no day-check input and no yes.
            PushType.DAY_CHECK -> add("T7 planned in a world without a day-check input")
            PushType.WORKOUT -> for (subject in push.subjects) {
                val a = visible(w, t).firstOrNull { it.id.toString() == subject }
                if (a == null || !t1Ok(w, before, a, t)) add("T1 $subject not allowed")
            }
            PushType.WEIGH_IN -> {
                val cadence = when (s.weighCadence) { WeighCadence.WEEKLY -> 7L; WeighCadence.BIWEEKLY -> 14L; WeighCadence.OFF -> { add("T2 cadence off"); 0L } }
                // A5 with F24.8.4: the regular push of the gap (subject = the last weigh-in's date) keeps its rule; in extra mode an
                // additional push with subject extra:<date> may go on any day after a 2-day gap; at most 3 T2 per ISO week, the
                // extra body, and never a T2 on the local day after a day with one (nor twice a day).
                // A6 with a plan: only `plan:<today>` (on a planned day, in its window, without a weigh-in of today; so never a day
                // late) or an extra on an unplanned day. The gap, the T3-day rule and the A5 limits do not hold the planned push.
                val weighed = lastWeighIn(w, t)
                val subject = weighed?.toString() ?: "none"
                val plan = s.weighDays
                val isPlan = push.subjects == listOf("plan:$today")
                val isExtra = push.subjects == listOf("extra:$subject")
                if (plan.isEmpty() && !isExtra && push.subjects != listOf(subject)) add("T2 subject ${push.subjects} for $subject")
                if (plan.isNotEmpty() && !isPlan && !isExtra) add("A6: with a plan only plan:$today or an extra, not ${push.subjects}")
                if (isPlan) {
                    if (local.dayOfWeek !in plan) add("A6: a planned push on an unplanned day")
                    if (weighed == today) add("A6: a planned push while a weigh-in of today exists")
                    if (!inPlanWindow(t, today, s)) add("A6: a planned push outside the window")
                    // A8.1, stated on its own: a planned push is a morning push (the latest window, 11:00 + 30 min + 2 h, ends 13:30).
                    if (local.toLocalTime() !in LocalTime.of(4, 30)..LocalTime.of(13, 29)) add("A8.1: a planned push at ${local.toLocalTime()}, not in the morning")
                }
                if (isExtra && !w.extra) add("A5: an extra push outside extra mode")
                if (isExtra && local.dayOfWeek in plan) add("A6: an extra push on a planned day")
                if (!isPlan) {
                    val n = if (isExtra) 2L else cadence
                    if (weighed != null && ChronoUnit.DAYS.between(weighed, today) < n) add("T2 within the gap")
                    if (!atLeast(t, s.quietTo, 30)) add("T2 too early")
                    if (pushesBefore(before, today, t, PushType.BODY_CHECK) > 0) add("T2 on a T3 day")
                }
                // A5: every T2 in extra mode without a plan; with one, the extras (the planned pushes count in the week).
                val limited = w.extra && (plan.isEmpty() || isExtra)
                if (limited && t2InWeek(before, today, t) >= 3) add("A5: a 4th T2 in the ISO week")
                if (limited && before.any { it.type == PushType.WEIGH_IN && (it.localDate == today.minusDays(1) || it.localDate == today) }) {
                    add("A5: a T2 on two consecutive local days (or twice a day) in extra mode")
                }
                val extraBody = if (s.language == "en") "One extra weigh-in helps this week." else "Een extra keer wegen helpt deze week."
                if ((w.extra && !isPlan) != (push.payload.body == extraBody)) add("A5: the extra body exactly in extra mode, never on a planned push")
            }
            PushType.BODY_CHECK -> {
                val part = push.subjects.single().substringBefore(':')
                if (windowsOn(w, today).none { "${it.part}:${it.episodeStart}" == push.subjects.single() }) add("T3 without a follow-up")
                if (!t3Ok(w, before, part, t)) add("T3 within 3 days")
                if (!atLeast(t, s.quietTo, 120)) add("T3 too early")
            }
            PushType.GARMIN -> if (push.subjects != listOf(incidentSubject(w, t))) add("T4 without an incident")
            PushType.WEEK -> {
                val sundayEvening = local.dayOfWeek == DayOfWeek.SUNDAY && local.hour >= 19
                if (!sundayEvening && local.dayOfWeek != DayOfWeek.MONDAY) add("T5 outside Sunday 19:00 - Monday")
                val monday = if (local.dayOfWeek == DayOfWeek.SUNDAY) today.minusDays(6) else today.minusDays(7)
                if (visible(w, t).none { it.startDate in monday..monday.plusDays(6) }) add("T5 for a week without training")
            }
        }
        val t4 = t4Due(w, before, t)
        val t1 = t1Due(w, before, t)
        if (t4 && push.type != PushType.GARMIN) add("priority: T4 was due")
        if (!t4 && t1 && push.type != PushType.WORKOUT) add("priority: T1 was due")
        if (push.type == PushType.WEIGH_IN || push.type == PushType.WEEK) if (t3Due(w, before, t)) add("priority: T3 was due")
    }

    // ------------------------------------------------------------------------------------------------ the property

    @Test
    fun `over 400 seeded worlds every planned push keeps every invariant, and due T4, T1 and planned T2 pushes are never withheld`() {
        val sentByType = mutableMapOf<PushType, Int>()
        var livenessChecks = 0
        var planLiveness = 0
        var t2Planned = 0
        var t2PlanSuppressed = 0
        var t2PlanMissed = 0
        var t2ExtraWithPlan = 0
        var t2Extra = 0
        var t2HeldByWeek = 0
        var t2HeldByYesterday = 0
        var t2ExtraSubject = 0
        var t2RegularInExtra = 0
        val problems = mutableListOf<String>()
        for (seed in 0 until SEEDS) {
            val w = world(seed)
            val ledger = w.prior.toMutableList()
            // The prior ledger reaches into the first day (up to 6 h): the run starts after it, so that day may already be over the cap.
            // Ticks on whole 5 minutes, so they meet the quiet-hour edges (quarter hours) exactly.
            var t = w.start.plus(PRIOR_HOURS)
            val end = w.start.plus(Duration.ofDays(days))
            while (t.isBefore(end)) {
                val push = planner.plan(w.settings, ledger, snapshot(w, t), t)
                val open = gatesOpen(w, ledger, t)
                if (open && (t4Due(w, ledger, t) || t1Due(w, ledger, t))) {
                    livenessChecks++
                    if (push == null) problems += "seed $seed at $t: a due ${if (t4Due(w, ledger, t)) "T4" else "T1"} was withheld"
                }
                // A6 liveness: a planned T2 due by its own rule, with the gates open and nothing of higher priority due, goes out.
                if (open && planDue(w, ledger, t) && !t4Due(w, ledger, t) && !t1Due(w, ledger, t) && !t3Due(w, ledger, t)) {
                    planLiveness++
                    val today = t.atZone(zone).toLocalDate()
                    if (push?.subjects != listOf("plan:$today")) problems += "seed $seed at $t: a due planned T2 was withheld (got ${push?.subjects})"
                }
                if (open && planSuppressed(w, ledger, t)) t2PlanSuppressed++
                if (open && w.settings.weighInOn && t2HeldByTheWeek(w, ledger, t)) t2HeldByWeek++
                if (open && w.settings.weighInOn && t2HeldByYesterday(w, ledger, t)) t2HeldByYesterday++
                if (push != null) {
                    violations(w, ledger, push, t).forEach { problems += "seed $seed at $t ${push.type} ${push.subjects}: $it" }
                    if (push.type == PushType.WEIGH_IN && push.subjects.single().startsWith("plan:")) t2Planned++
                    if (push.type == PushType.WEIGH_IN && w.settings.weighDays.isNotEmpty() && push.subjects.single().startsWith("extra:")) t2ExtraWithPlan++
                    if (push.type == PushType.WEIGH_IN && w.extra) t2Extra++
                    if (push.type == PushType.WEIGH_IN && w.extra && push.subjects.single().startsWith("extra:")) t2ExtraSubject++
                    if (push.type == PushType.WEIGH_IN && w.extra && !push.subjects.single().startsWith("extra:")) t2RegularInExtra++
                    ledger += push.subjects.map { SentPush(push.type, it, t, t.atZone(zone).toLocalDate()) }
                    sentByType.merge(push.type, 1, Int::plus)
                }
                t = t.plus(tick)
            }
            // A6 non-vacuity of "never moved to the next day": planned days of the run that ended without their push (the oracle
            // above refuses any plan:<date> push on another day than <date>).
            if (w.settings.weighInOn) {
                val runDays = generateSequence(w.start.plus(PRIOR_HOURS).atZone(zone).toLocalDate()) { it.plusDays(1) }.takeWhile { it.atStartOfDay(zone).toInstant().isBefore(end) }
                t2PlanMissed += runDays.count { d -> d.dayOfWeek in w.settings.weighDays && ledger.none { it.subject == "plan:$d" } }
            }
        }
        assertThat(problems).describedAs(problems.take(20).joinToString("\n")).isEmpty()
        // Non-vacuity: every type was planned, often, and the liveness clause was exercised.
        assertThat(sentByType.keys).containsExactlyInAnyOrderElementsOf(CLASSIC_TYPES)
        assertThat(sentByType.values).allSatisfy { assertThat(it).isGreaterThan(10) }
        assertThat(livenessChecks).isGreaterThan(200)
        assertThat(planLiveness).describedAs("A6: the planned-push liveness clause was exercised").isGreaterThan(20)
        assertThat(t2Planned).describedAs("A6: planned pushes were sent").isGreaterThan(10)
        assertThat(t2PlanSuppressed).describedAs("A6: a weigh-in of the planned day held its push").isGreaterThan(0)
        assertThat(t2PlanMissed).describedAs("A6: planned days ended without their push (and none came a day late)").isGreaterThan(0)
        assertThat(t2ExtraWithPlan).describedAs("A6: extras on unplanned days of a plan").isGreaterThan(0)
        assertThat(t2Extra).describedAs("A5: extra-mode T2 pushes were planned").isGreaterThan(10)
        assertThat(t2HeldByWeek).describedAs("A5: the week limit held a T2 that was otherwise due").isGreaterThan(0)
        assertThat(t2HeldByYesterday).describedAs("F24.9.3: the consecutive-day rule held a T2 that was otherwise due").isGreaterThan(0)
        assertThat(t2ExtraSubject).describedAs("F24.8.4: extra pushes with their own subject").isGreaterThan(5)
        assertThat(t2RegularInExtra).describedAs("F24.8.4: the regular push of a gap still came in extra mode").isGreaterThan(0)
    }

    /**
     * ADR 0033 I5: the same seeded worlds with a [NotificationScope] per seed (all 8 subsets of Weekplan, Gewicht, key). The oracle is
     * written here without [NotificationScope]: never T5 with Weekplan off, never T2 with Gewicht off, never T1 or T4 without a key;
     * a type the scope allows is planned exactly as without a scope (held types are only taken out, never lost: they come back
     * unchanged), and each held type was actually withheld somewhere (non-vacuity).
     */
    @Test
    fun `over 400 seeded worlds with the functions off, a held type is never planned and every other push is unchanged`() {
        val heldCount = mutableMapOf<PushType, Int>()
        val problems = mutableListOf<String>()
        for (seed in 0 until SEEDS) {
            val w = world(seed)
            val weekOn = seed % 2 == 0
            val weightOn = (seed / 2) % 2 == 0
            val keyed = (seed / 4) % 2 == 0
            val scope = NotificationScope(week = weekOn, weight = weightOn, garmin = keyed, energy = true)
            val held = buildSet {
                if (!weekOn) add(PushType.WEEK)
                if (!weightOn) add(PushType.WEIGH_IN)
                if (!keyed) { add(PushType.WORKOUT); add(PushType.GARMIN) }
            }
            val ledger = w.prior.toMutableList()
            var t = w.start.plus(PRIOR_HOURS)
            val end = w.start.plus(Duration.ofDays(days))
            while (t.isBefore(end)) {
                val snap = snapshot(w, t)
                val free = planner.plan(w.settings, ledger, snap, t)
                val scoped = planner.plan(w.settings, ledger, snap, t, scope)
                if (scoped != null && scoped.type in held) problems += "seed $seed at $t: held ${scoped.type} was planned"
                if (free != null && free.type !in held && scoped != free) problems += "seed $seed at $t: ${free.type} changed by the scope"
                if (free != null && free.type in held) heldCount.merge(free.type, 1, Int::plus)
                if (free != null) ledger += free.subjects.map { SentPush(free.type, it, t, t.atZone(zone).toLocalDate()) }
                t = t.plus(tick)
            }
        }
        assertThat(problems).describedAs(problems.take(20).joinToString("\n")).isEmpty()
        assertThat(heldCount.keys).describedAs("every held type was withheld somewhere").containsExactlyInAnyOrder(PushType.WEEK, PushType.WEIGH_IN, PushType.WORKOUT, PushType.GARMIN)
    }

    @Test
    fun `named safe states always get their push`() {
        val settings = NotificationDefaults.effective(null, null, null, LocalDate.parse("2026-06-10"), "nl")
        val now = LocalDate.parse("2026-06-10").atTime(12, 0).atZone(zone).toInstant()
        val sub = now.minus(Duration.ofDays(1))
        val end = now.minus(Duration.ofMinutes(30))
        val run = NotifyActivity(1, "running", end.minus(Duration.ofMinutes(30)), LocalDate.parse("2026-06-10"), 1800.0, 5000.0)
        assertThat(planner.plan(settings, emptyList(), NotificationSnapshot(listOf(run), firstSubscriptionAt = sub), now)?.type)
            .describedAs("a fresh workout at noon with nothing sent").isEqualTo(PushType.WORKOUT)
        assertThat(planner.plan(settings, emptyList(), NotificationSnapshot(garmin = GarminHealth(now, null, null), firstSubscriptionAt = sub), now)?.type)
            .describedAs("a rejected key at noon").isEqualTo(PushType.GARMIN)
        assertThat(planner.plan(settings, emptyList(), NotificationSnapshot(followUps = listOf(BodyFollowUp("abs", LocalDate.parse("2026-06-08"))), firstSubscriptionAt = sub), now)?.type)
            .describedAs("a due follow-up at noon").isEqualTo(PushType.BODY_CHECK)
    }

    private companion object {
        const val SEEDS = 400

        /** The five types of ADR 0031; T6 is in [NotificationPlannerEnergyPropertyTest]. */
        /** T6 and T7 have their own worlds and oracles (energy line; day-check input). */
        val CLASSIC_TYPES = PushType.entries.filter { it != PushType.ENERGY_LOW && it != PushType.DAY_CHECK }
        val PRIOR_HOURS: Duration = Duration.ofHours(6)
    }
}
