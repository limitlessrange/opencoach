package dev.opencoach.core.planner

import dev.opencoach.core.model.UserId
import dev.opencoach.core.plan.IsoWeeks
import dev.opencoach.core.plan.PlanStatus
import dev.opencoach.core.plan.PlanWorkout
import dev.opencoach.core.plan.Words
import dev.opencoach.core.plan.WorkoutStatus
import dev.opencoach.core.planner.port.OverrideKind
import dev.opencoach.core.planner.port.PlanOverride
import dev.opencoach.core.planner.port.PlanOverrideRepository
import dev.opencoach.core.planner.port.WeekPlanRepository
import dev.opencoach.core.profile.CoachProfile
import dev.opencoach.core.workout.port.WorkoutQueries
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * ADR 0025 A15 and A17: the sessions of a week as Vandaag, Week and the coach show them. The ONE place that derives a profile's
 * fixed sessions as dated workouts ([fixedOccurrences], also used by the planner through `GuardrailInput.expectedFixed`) and merges
 * the one-day overrides into a day's items ([effective]).
 *
 * An item that is not a plan row has a stable NEGATIVE id next to its occurrence id (A17 a): `fx:` is -(epochDay x 1440 + minute of
 * day), `ov:` is -(10^12 + override id), so a client that only knows plan rows can still key and PATCH it.
 */
object PlanSessions {
    private val HHMM: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")
    private const val MINUTES_PER_DAY = 1440L
    private const val EXTRA_BASE = 1_000_000_000_000L
    private const val FIXED_PREFIX = "fx:"
    private const val EXTRA_PREFIX = "ov:"

    fun fixedId(date: LocalDate, start: LocalTime): String = "$FIXED_PREFIX$date:${start.format(HHMM)}"

    fun extraId(id: Long): String = "$EXTRA_PREFIX$id"

    fun fixedNumber(date: LocalDate, start: LocalTime): Long = -(date.toEpochDay() * MINUTES_PER_DAY + start.hour * 60L + start.minute)

    fun extraNumber(id: Long): Long = -(EXTRA_BASE + id)

    /** The occurrence id of a negative item id, or null when [id] is not one (a plan row, or a number that decodes to no time of day). */
    fun occurrenceIdOf(id: Long): String? {
        if (id >= 0) return null
        if (id <= -EXTRA_BASE) return extraId(-id - EXTRA_BASE)
        val n = -id
        val minutes = (n % MINUTES_PER_DAY).toInt()
        return fixedId(LocalDate.ofEpochDay(n / MINUTES_PER_DAY), LocalTime.of(minutes / 60, minutes % 60))
    }

    /** The profile's fixed sessions of the week starting [weekStart] as workouts (fixed = true), past ones included, without an occurrence. */
    fun fixedOccurrences(profile: CoachProfile, weekStart: LocalDate): List<PlanWorkout> = profile.fixedSessions.map { f ->
        val date = weekStart.plusDays((f.weekday.value - 1).toLong())
        PlanWorkout(
            date = date, kind = f.kind, title = f.title.ifBlank { Words.kind(f.kind, profile.language) }, intensity = f.intensity, start = f.start,
            minutes = f.minutes, why = null, fixed = true, workoutId = f.workoutId,
        )
    }

    /** The one-off sessions of [overrides] in the week, as items (listed in every view of the week, A17 b). */
    fun extras(weekStart: LocalDate, overrides: List<PlanOverride>): List<PlanWorkout> {
        val end = weekStart.plusDays(6)
        return overrides.filter { it.kind == OverrideKind.EXTRA && it.date >= weekStart && it.date <= end }.mapNotNull { o ->
            o.session?.let { s ->
                PlanWorkout(
                    id = extraNumber(o.id), date = o.date, kind = s.kind, title = s.title, intensity = s.intensity, start = s.start, minutes = s.minutes, why = null,
                    status = o.status, statusManual = o.status != WorkoutStatus.PLANNED, fixed = false, workoutId = o.workoutId, occurrenceId = extraId(o.id),
                )
            }
        }
    }

    /** True when fixed sessions are derived for [weekStart]: the current week and later ones (A17 c). */
    fun derivesFixed(weekStart: LocalDate, today: LocalDate): Boolean = !weekStart.isBefore(IsoWeeks.mondayOf(today))

    /**
     * The week's items: [accepted] (the accepted plan's workouts, as stored) or, when the person has no accepted plan (null) and the
     * week is the current or a later one, the fixed sessions of the profile (past ones too: Vandaag shows them done or skipped), each
     * with its FIXED_SKIPPED status from [overrides]. EXTRA overrides are always added. Sorted by date and start.
     */
    fun effective(profile: CoachProfile, weekStart: LocalDate, accepted: List<PlanWorkout>?, overrides: List<PlanOverride>, today: LocalDate): List<PlanWorkout> {
        val skips = overrides.filter { it.kind == OverrideKind.FIXED_SKIPPED }.associateBy { it.date to it.fixedStart }
        val base = when {
            accepted != null -> accepted
            derivesFixed(weekStart, today) -> fixedOccurrences(profile, weekStart).map { w ->
                val o = skips[w.date to w.start]
                w.copy(
                    id = fixedNumber(w.date, w.start), occurrenceId = fixedId(w.date, w.start),
                    status = o?.status ?: WorkoutStatus.PLANNED, statusManual = o != null,
                )
            }
            else -> emptyList()
        }
        return (base + extras(weekStart, overrides)).sortedWith(compareBy({ it.date }, { it.start }))
    }
}

/**
 * Reads the week's effective items from the repositories (the coach's context, tools and daily note) and matches the occurrence items
 * to activities ([matched], ADR 0025 A19 a): the one place, also used by the week view.
 */
class WeekSessions(
    private val plans: WeekPlanRepository,
    private val overrides: PlanOverrideRepository,
    /** The activities of the week for [matched]. */
    private val workouts: WorkoutQueries,
    private val zone: ZoneId,
    private val today: () -> LocalDate,
) {
    fun week(userId: UserId, weekStart: LocalDate, profile: CoachProfile): List<PlanWorkout> {
        val accepted = plans.plansOfWeek(userId, weekStart).lastOrNull { it.status == PlanStatus.ACCEPTED }?.let { plans.workouts(userId, it.id) }
        return matched(userId, weekStart, PlanSessions.effective(profile, weekStart, accepted, overrides.inRange(userId, weekStart, weekStart.plusDays(6)), today()))
    }

    /**
     * [items] with each occurrence item (`fx:`, `ov:`) that is still PLANNED and has no status the person set, and whose date is not
     * after today, read as DONE with its `activityId` when an activity of the week matches it. The same [DoneMatcher] as for plan rows
     * decides, run over all of [items] so an activity a plan row (or a manual item) holds is not reused; only occurrence items change here.
     * One activity read per call, and none when no item can match. Nothing is stored. Not stored also means that PATCHing a played
     * session to PLANNED reads DONE again; SKIPPED is how the person overrides a match.
     */
    fun matched(userId: UserId, weekStart: LocalDate, items: List<PlanWorkout>): List<PlanWorkout> {
        val today = today()
        // No read when nothing can match: no PLANNED occurrence item is due yet (a future week has none), or none is left to the matcher.
        if (items.none { it.occurrenceId != null && !it.statusManual && it.status == WorkoutStatus.PLANNED && it.date <= today }) return items
        val upTo = minOf(today, weekStart.plusDays(6))
        // DoneMatcher seeds `taken` from manual items only; a plan row PlanTracker set DONE holds its activity too.
        val held = items.filter { it.id > 0 && it.status == WorkoutStatus.DONE }.mapNotNull { it.activityId }.toSet()
        val activities = workouts.startingBetween(userId, weekStart.atStartOfDay(zone).toInstant(), upTo.plusDays(1).atStartOfDay(zone).toInstant())
            .filter { it.id !in held }.map { it.toMatchActivity(zone) }
        val done = DoneMatcher.match(items, activities, emptySet(), today).filter { it.status == WorkoutStatus.DONE && it.workoutId < 0 }.associateBy { it.workoutId }
        return items.map { w -> done[w.id]?.let { w.copy(status = WorkoutStatus.DONE, activityId = it.activityId) } ?: w }
    }

    /** The EXTRA items of the week (what the validators of plan rows see on top of the raw rows). */
    fun extras(userId: UserId, weekStart: LocalDate): List<PlanWorkout> = PlanSessions.extras(weekStart, overrides.inRange(userId, weekStart, weekStart.plusDays(6)))
}
