package dev.opencoach.core.planner

import dev.opencoach.core.builder.FocusStatus
import dev.opencoach.core.fitness.WeekVerdict
import dev.opencoach.core.food.NutritionFacts
import dev.opencoach.core.food.NutritionFactsSource
import dev.opencoach.core.garmin.GarminMode
import dev.opencoach.core.garmin.GarminModes
import dev.opencoach.core.model.UserId
import dev.opencoach.core.onboarding.ActiveFunctions
import dev.opencoach.core.onboarding.ActiveFunctionsReader
import dev.opencoach.core.notify.port.ActivityFeelQueries
import dev.opencoach.core.plan.DayWords
import dev.opencoach.core.plan.PlannedKind
import dev.opencoach.core.plan.WorkoutStatus
import dev.opencoach.core.planner.port.BusyInterval
import dev.opencoach.core.planner.port.CalendarBusyQueries
import dev.opencoach.core.builder.port.FocusQueries
import dev.opencoach.core.plan.port.MealieRecipe
import dev.opencoach.core.plan.port.MealieRecipeQueries
import dev.opencoach.core.planner.port.OverrideKind
import dev.opencoach.core.planner.port.PlanOverrideRepository
import dev.opencoach.core.profile.CoachProfile
import dev.opencoach.core.workout.port.ManualWorkoutQueries
import dev.opencoach.core.workout.port.WorkoutQueries
import dev.opencoach.core.workout.ManualKinds
import dev.opencoach.core.workout.ManualWorkout
import dev.opencoach.core.workout.WorkoutActivity
import dev.opencoach.core.weight.WeightService
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

/**
 * Builds the [GuardrailInput] and the [CoachContext] from the ports. One clock read per call; dates are in [zone].
 * A caller that passes `sig` or `knownRecipes` (a chat turn) keeps using values frozen at its start; a turn is bounded by the
 * turn deadline, so they cannot go stale in a way that matters.
 */
class PlannerContexts(
    private val signals: PlannerSignalSource,
    private val calendar: CalendarBusyQueries,
    private val recipes: MealieRecipeQueries,
    private val weights: WeightService,
    private val workouts: WorkoutQueries,
    private val clock: Clock,
    private val zone: ZoneId,
    private val nutrition: NutritionFactsSource = NutritionFactsSource { NutritionFacts.NONE },
    /** ADR 0026 section 3: the active focuses of the context; null = none are listed. */
    private val focuses: FocusQueries? = null,
    /** ADR 0025 A15: the week's items as Vandaag shows them; null = [context] never lists them. */
    private val sessions: WeekSessions? = null,
    /** ADR 0025 A17 e: the one-day overrides the planner sees (one-off sessions as busy time, skipped fixed sessions); null = none. */
    private val overrides: PlanOverrideRepository? = null,
    /** ADR 0021 R42: the feel labels of the history's activities (never the notes); null = none are listed. */
    private val feels: ActivityFeelQueries? = null,
    /** ADR 0033 section 3.1: the person's functions, read once per [context]; null = all on (no onboarding wired). */
    private val functions: ActiveFunctionsReader? = null,
    /** ADR 0033 section 1: the Garmin mode; null = CONNECTED. */
    private val modes: GarminModes? = null,
    /** ADR 0033 section 5.5: the person's own workouts join the history and the usual week (never load); null = none are read. */
    private val manual: ManualWorkoutQueries? = null,
) {
    fun today(): LocalDate = LocalDate.now(clock.withZone(zone))

    /** The functions the server applies for [userId] (ADR 0033 section 3.1); one read per request or job. */
    fun active(userId: UserId): ActiveFunctions = functions?.read(userId) ?: ActiveFunctions.ALL_ON

    /** The Garmin mode of [userId] (ADR 0033 section 1). */
    fun mode(userId: UserId): GarminMode = modes?.mode(userId) ?: GarminMode.CONNECTED

    /** [extraDays] are dates outside the week whose busy time is needed too (the adjust triggers' tomorrow). */
    fun guardrails(
        userId: UserId, weekStart: LocalDate, profile: CoachProfile, sig: PlannerSignals, extraDays: List<LocalDate> = emptyList(),
        knownRecipes: Map<String, MealieRecipe>? = null,
        /** ADR 0025 A17 e: what the planner and the validators see: the week's one-off sessions count as busy time and skipped fixed sessions are not expected. Not for the Week view's own busy list. */
        withOverrides: Boolean = false,
    ): GuardrailInput {
        val now = clock.instant().atZone(zone)
        val days = ((0L..6L).map { weekStart.plusDays(it) } + extraDays).distinct().sorted()
        val intervals = calendar.busy(userId, days.first().atStartOfDay(zone).toInstant(), days.last().plusDays(1).atStartOfDay(zone).toInstant())
        var busy = busyByDay(intervals, days, zone)
        var skipped = emptySet<Pair<LocalDate, LocalTime>>()
        val rows = if (withOverrides) overrides?.inRange(userId, weekStart, weekStart.plusDays(6)).orEmpty() else emptyList()
        if (rows.isNotEmpty()) {
            skipped = rows.filter { it.kind == OverrideKind.FIXED_SKIPPED && it.status == WorkoutStatus.SKIPPED }.mapNotNull { r -> r.fixedStart?.let { r.date to it } }.toSet()
            val spans = rows.filter { it.kind == OverrideKind.EXTRA && it.status != WorkoutStatus.SKIPPED }.mapNotNull { r ->
                r.session?.let { s -> r.date to LocalSpan(s.start, s.start.plusMinutes(s.minutes.toLong()).takeIf { it > s.start } ?: LocalTime.of(LAST_HOUR, LAST_MINUTE)) }
            }
            busy = busy.mapValues { (d, b) -> b.copy(spans = (b.spans + spans.filter { it.first == d }.map { it.second }).sortedBy { it.start }) }
        }
        return GuardrailInput(
            weekStart = weekStart, today = now.toLocalDate(), nowLocal = now.toLocalTime().withSecond(0).withNano(0),
            callLevel = sig.callLevel, weekWatch = sig.weekVerdict == WeekVerdict.WATCH, spots = sig.spots, loadRatio = sig.loadRatio,
            profile = profile, busy = busy, recipes = knownRecipes ?: recipes.recipes(userId).associateBy { it.id }, skippedFixed = skipped,
        )
    }

    /**
     * The input of the adjust triggers and the proposal validator: the week's guardrails plus the busy time of today and
     * tomorrow (the one place of that rule). [knownRecipes] spares the recipe read when the caller already has them.
     */
    fun adjustInput(
        userId: UserId, weekStart: LocalDate, profile: CoachProfile, sig: PlannerSignals, knownRecipes: Map<String, MealieRecipe>? = null,
    ): AdjustInput {
        val today = clock.instant().atZone(zone).toLocalDate()
        return AdjustInput(guardrails(userId, weekStart, profile, sig, listOf(today, today.plusDays(1)), knownRecipes, withOverrides = true), sig.energyToday)
    }

    /** [sig] defaults to a fresh read; a chat turn passes the one it already computed. */
    fun context(
        userId: UserId, weekStart: LocalDate, profile: CoachProfile, sig: PlannerSignals = signals.signals(userId),
        /** ADR 0025 A15: list the week's items (the chat and the daily note do; the planner does not). */
        withSessions: Boolean = false,
        /**
         * ADR 0027 N6: the activity ids other notes already asked about; non-null only for the daily note, whose context then carries
         * `askFeel` for the one workout [FeelAsk.pick] chooses (null = no key, as for every other context).
         */
        askedFeelIds: Set<Long>? = null,
        /** N6.1 (b): another row of the note's date asked already, so this write asks nothing. Only read with [askedFeelIds]. */
        dateAsked: Boolean = false,
        /** N6.1 (a): the asked id of the row this note replaces; a rewrite asks about that workout again or nothing. Only read with [askedFeelIds]. */
        replacedAskId: Long? = null,
    ): CoachContext {
        val g = guardrails(userId, weekStart, profile, sig, withOverrides = true)
        val today = g.today
        val from = today.minusDays(HISTORY_DAYS)
        val acts = workouts.startingBetween(userId, from.atStartOfDay(zone).toInstant(), today.plusDays(1).atStartOfDay(zone).toInstant())
        val recent = acts.filter { (it.startTimeLocal?.toLocalDate() ?: it.startTime.atZone(zone).toLocalDate()) >= today.minusDays(RECENT_DAYS) }
        val feelOf = feels?.feels(userId, recent.map { it.id }).orEmpty()
        val own = manual?.list(userId, from, today, MANUAL_LIMIT).orEmpty()
        val history = acts.map { a ->
            HistoryActivity(a.startTimeLocal?.toLocalDate() ?: a.startTime.atZone(zone).toLocalDate(), a.typeKey, a.durationSeconds?.let { (it / SECONDS).toInt() }, a.trainingLoad, feelOf[a.id])
        } + own.map { m -> HistoryActivity(m.date, ManualKinds.typeKey(m.kind), m.minutes, null, source = "MANUAL", intensity = m.intensity) }
        val trend = weights.trend(userId)
        val active = active(userId)
        return CoachContext(
            zoneId = zone.id, signals = sig, rules = g,
            history = history.filter { it.date >= today.minusDays(RECENT_DAYS) }.sortedBy { it.date },
            usual = usualOf(acts, own),
            weight = WeightFacts(trend.latestKg, trend.avg7Kg, trend.changePerWeekKg, trend.goalKg, trend.composition),
            recipes = g.recipes.values.take(MAX_RECIPES),
            nutrition = if (active.food) nutrition.nutrition(userId) else NutritionFacts.NONE,
            focuses = focuses?.list(userId)?.filter { it.status == FocusStatus.ACTIVE }.orEmpty(),
            sessions = if (withSessions && active.week) sessions?.week(userId, weekStart, profile) else null,
            functions = active,
            mode = mode(userId),
            askFeel = askedFeelIds?.let { FeelAsk.pick(recent, feelOf.keys, it, today, zone, dateAsked, replacedAskId) },
        )
    }

    /**
     * ADR 0027 N6.6: what the note asked, for the chat's system prompt: [activityId] as [FeelAsk] while it is one of the person's activities
     * without a stored feel, else null. [today] is the date the note was written on (the chat reads today's note).
     */
    fun askedFeel(userId: UserId, activityId: Long, today: LocalDate): FeelAsk? {
        val activity = workouts.activity(userId, activityId) ?: return null
        if (feels?.feels(userId, listOf(activityId))?.containsKey(activityId) == true) return null
        val date = activity.startTimeLocal?.toLocalDate() ?: activity.startTime.atZone(zone).toLocalDate()
        return FeelAsk.of(activity, DayWords.relative(date, today)?.takeIf { it == "today" || it == "yesterday" } ?: return null)
    }

    /** The `usual` of [context] on its own (ADR 0051 H17.6): what the person did in the last [HISTORY_WEEKS] weeks, without the rest of the context. */
    fun usual(userId: UserId): List<UsualKind> {
        val today = today()
        val from = today.minusDays(HISTORY_DAYS)
        return usualOf(
            workouts.startingBetween(userId, from.atStartOfDay(zone).toInstant(), today.plusDays(1).atStartOfDay(zone).toInstant()),
            manual?.list(userId, from, today, MANUAL_LIMIT).orEmpty(),
        )
    }

    private fun usualOf(acts: List<WorkoutActivity>, own: List<ManualWorkout>): List<UsualKind> = usualKinds(
        acts.mapNotNull { a -> PlannedKind.ofTypeKey(a.typeKey)?.let { Triple(it, a.durationSeconds, a.startTimeLocal?.toLocalTime()) } } +
            own.map { m -> Triple(m.kind, m.minutes * SECONDS, null) },
    )

    private fun usualKinds(acts: List<Triple<PlannedKind, Double?, LocalTime?>>): List<UsualKind> =
        acts.groupBy { it.first }
            .map { (kind, list) ->
                val minutes = list.mapNotNull { it.second }.map { (it / SECONDS).toInt() }.sorted().let { if (it.isEmpty()) kind.defaultMinutes else it[it.size / 2] }
                val starts = list.mapNotNull { it.third }.map { it.toSecondOfDay() / 900 * 900 }.sorted()
                UsualKind(kind, Math.round(list.size * 10.0 / HISTORY_WEEKS) / 10.0, minutes, starts.takeIf { it.isNotEmpty() }?.let { LocalTime.ofSecondOfDay(it[it.size / 2].toLong()) })
            }
            .sortedByDescending { it.perWeek }

    companion object {
        const val HISTORY_WEEKS = 8
        const val HISTORY_DAYS = 56L
        const val RECENT_DAYS = 14L
        const val MAX_RECIPES = 150
        private const val SECONDS = 60.0
        private const val MANUAL_LIMIT = 500
        private const val LAST_HOUR = 23
        private const val LAST_MINUTE = 59

        /** The busy time of each of [days] as local spans, clipped to the day; an all-day block marks the day. */
        fun busyByDay(intervals: List<BusyInterval>, days: List<LocalDate>, zone: ZoneId): Map<LocalDate, DayBusy> = days.associateWith { day ->
            val dayStart: Instant = day.atStartOfDay(zone).toInstant()
            val dayEnd: Instant = day.plusDays(1).atStartOfDay(zone).toInstant()
            val overlapping = intervals.filter { it.start < dayEnd && it.end > dayStart }
            val spans = overlapping.filter { !it.allDay }.mapNotNull { b ->
                val s = maxOf(b.start, dayStart).atZone(zone).toLocalTime()
                val e = if (b.end >= dayEnd) LocalTime.of(23, 59) else b.end.atZone(zone).toLocalTime()
                LocalSpan(s, e, b.sport).takeIf { e > s }
            }
            DayBusy(spans, overlapping.any { it.allDay })
        }
    }
}
