package dev.garmincoach.app.config

import dev.garmincoach.app.coach.AfterCommitWork
import dev.garmincoach.app.coach.CoachTriggers
import dev.garmincoach.app.coach.CoachConnectionService
import dev.garmincoach.app.coach.cost.CoachCostService
import dev.garmincoach.app.coach.CoachWork
import dev.garmincoach.app.coach.MealieDefaultService
import dev.garmincoach.app.coach.SetupService
import dev.garmincoach.app.auth.AuthRepository
import dev.garmincoach.app.connection.GarminConnectionService
import dev.garmincoach.app.integrations.IntegrationsService
import dev.garmincoach.app.integrations.OutboundHttp
import dev.garmincoach.app.integrations.SecretsKeyProvider
import dev.garmincoach.app.integrations.UrlPolicy
import dev.garmincoach.app.persistence.JdbcCoachConnectionRepository
import dev.garmincoach.app.persistence.JdbcCoachProfileRepository
import dev.garmincoach.app.persistence.JdbcIntegrationRepository
import dev.garmincoach.app.persistence.JdbcModelUsageRepository
import dev.garmincoach.app.persistence.JdbcServerSettings
import dev.garmincoach.app.scheduling.CoachTriggerHook
import dev.garmincoach.core.builder.BuilderPorts
import dev.garmincoach.core.notify.NotificationService
import dev.garmincoach.core.onboarding.ActiveFunctionsReader
import dev.garmincoach.core.port.FirstSync
import dev.garmincoach.core.port.GarminModes
import dev.garmincoach.core.builder.WorkoutService
import dev.garmincoach.core.port.ActivityFeelRepository
import dev.garmincoach.core.port.FocusRepository
import dev.garmincoach.core.coach.CoachActionService
import dev.garmincoach.core.food.FoodPortions
import dev.garmincoach.core.food.FoodProductService
import dev.garmincoach.core.food.FoodService
import dev.garmincoach.core.planner.CoachChatService
import dev.garmincoach.core.planner.DailyNoteService
import dev.garmincoach.core.port.DailyNoteRepository
import dev.garmincoach.core.planner.CoachReads
import dev.garmincoach.core.planner.ServiceCoachReads
import dev.garmincoach.core.port.ChatTurnStore
import dev.garmincoach.core.port.NestedTransaction
import org.springframework.transaction.PlatformTransactionManager
import org.springframework.transaction.TransactionDefinition
import org.springframework.transaction.support.TransactionTemplate
import dev.garmincoach.core.port.CoachActionRepository
import dev.garmincoach.core.status.StatusService
import dev.garmincoach.core.port.CoachMessageRepository
import tools.jackson.databind.json.JsonMapper
import dev.garmincoach.core.body.BodyService
import dev.garmincoach.core.bodycoach.BodyCoachService
import dev.garmincoach.core.checkin.CheckinService
import dev.garmincoach.core.coach.port.LanguageModel
import dev.garmincoach.core.coach.port.LanguageModels
import dev.garmincoach.core.coach.port.ModelStatus
import dev.garmincoach.core.dashboard.DashboardService
import dev.garmincoach.core.journal.JournalService
import dev.garmincoach.core.fitness.WeekVerdictService
import dev.garmincoach.core.food.TargetService
import dev.garmincoach.core.model.UserId
import dev.garmincoach.core.planner.AdjustService
import dev.garmincoach.core.planner.CoachProfileService
import dev.garmincoach.core.planner.HomePlannerSignals
import dev.garmincoach.core.planner.PlanTracker
import dev.garmincoach.core.planner.PlannerContexts
import dev.garmincoach.core.planner.PlannerSignalSource
import dev.garmincoach.core.planner.MoveService
import dev.garmincoach.core.planner.ProposalService
import dev.garmincoach.core.planner.SundayDraftJob
import dev.garmincoach.core.planner.WeekPlannerService
import dev.garmincoach.core.planner.WeekViewService
import dev.garmincoach.core.planner.OccurrenceService
import dev.garmincoach.core.planner.WeekSessions
import dev.garmincoach.core.port.PlanOverrideRepository
import dev.garmincoach.core.port.CalendarBusyQueries
import dev.garmincoach.core.port.CheckinRepository
import dev.garmincoach.core.port.CoachProfileRepository
import dev.garmincoach.core.port.CoachStatus
import dev.garmincoach.core.port.CoachStatusQueries
import dev.garmincoach.core.port.JournalRepository
import dev.garmincoach.core.port.MealPlanWriter
import dev.garmincoach.core.port.MealieRecipeQueries
import dev.garmincoach.core.port.WeekPlanRepository
import dev.garmincoach.core.port.WeightQueries
import dev.garmincoach.core.port.WorkoutQueries
import dev.garmincoach.core.weight.WeightService
import dev.garmincoach.core.workout.WorkoutResponseService
import org.springframework.beans.factory.annotation.Qualifier
import org.springframework.beans.factory.annotation.Value
import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import java.time.Clock
import java.time.Duration
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/**
 * Wires the week planner and the coach (ADR 0021 sections 3 to 5, task A3). "Today" and the week are judged in
 * `garmincoach.sync.zone`. The language models come from [LanguageModels], i.e. from each user's own connection (R16); a user
 * without one (or without the opt-in) gets a FALLBACK draft with its reason.
 */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(CoachProperties::class)
@Suppress("LongParameterList")
class CoachConfiguration {

    /** ADR 0021 R25.5: a draft makes up to three model calls, so a generation that started 3 x timeout + 2 min ago is lost. */
    private fun staleAfter(modelTimeout: Duration): Duration = modelTimeout.multipliedBy(3).plusMinutes(2)

    /** ADR 0021 R21: one thread for the coach's slow work (model calls, Mealie writes), apart from the integrations executor. */
    @Bean(destroyMethod = "shutdownNow")
    fun coachExecutor(): ExecutorService = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "garmincoach-coach").apply { isDaemon = true }
    }

    @Bean
    fun coachWork(@Qualifier("coachExecutor") executor: ExecutorService) = CoachWork(executor)

    /**
     * ADR 0021 R16: each user's own model connection, and the one [LanguageModels] of the application (it is also the
     * `LanguageModels` bean). One model call may take up to `garmincoach.coach.timeout`; the check of a PUT takes the
     * integrations' 15 s.
     */
    @Bean
    @Suppress("LongParameterList")
    fun coachConnectionService(
        repository: JdbcCoachConnectionRepository,
        integrations: JdbcIntegrationRepository,
        secrets: SecretsKeyProvider,
        urls: UrlPolicy,
        checkHttp: OutboundHttp,
        users: AuthRepository,
        properties: CoachProperties,
        integrationProperties: IntegrationProperties,
        mapper: JsonMapper,
        clock: Clock,
        usage: JdbcModelUsageRepository,
        costs: CoachCostService,
    ) = CoachConnectionService(
        repository, integrations, secrets, urls, checkHttp, OutboundHttp(properties.timeout, integrationProperties.maxBodyBytes), users, properties, mapper, clock,
        usage, costs,
    )

    /** ADR 0043: what the coach costs per month; the day count is in `garmincoach.sync.zone` (C8). */
    @Bean
    fun coachCostService(usage: JdbcModelUsageRepository, sync: SyncProperties, clock: Clock) = CoachCostService(usage, sync.zone, clock)

    /**
     * R4, R16: `enabled` is the user's opt-in from `coach_profile`; `available` is whether the user's model can serve;
     * `provider` and `providerName` come from the user's own connection (`none` / null without one).
     */
    @Bean
    fun coachStatusQueries(profiles: CoachProfileRepository, models: LanguageModels, connections: CoachConnectionService): CoachStatusQueries = object : CoachStatusQueries {
        override fun status(userId: UserId): CoachStatus {
            val model: LanguageModel = models.forUser(userId)
            val (provider, name) = connections.summary(userId)
            return CoachStatus(provider, name, model.status == ModelStatus.AVAILABLE, profiles.find(userId)?.enabled ?: false)
        }
    }

    @Bean
    fun mealieDefaultService(settings: JdbcServerSettings, properties: MealieProperties, urls: UrlPolicy, clock: Clock) =
        MealieDefaultService(settings, properties, urls, clock)

    @Bean
    @Suppress("LongParameterList")
    fun setupService(
        garmin: GarminConnectionService,
        integrations: IntegrationsService,
        mealieDefaults: MealieDefaultService,
        connections: CoachConnectionService,
        profiles: JdbcCoachProfileRepository,
        clock: Clock,
        functions: ActiveFunctionsReader,
        modes: GarminModes,
    ) = SetupService(garmin, integrations, mealieDefaults, connections, profiles, clock, functions, modes)

    @Bean
    @Suppress("LongParameterList")
    fun coachChatService(
        plans: WeekPlanRepository,
        profiles: CoachProfileRepository,
        messages: CoachMessageRepository,
        store: ChatTurnStore,
        actions: CoachActionRepository,
        contexts: PlannerContexts,
        signals: PlannerSignalSource,
        reads: CoachReads,
        models: LanguageModels,
        clock: Clock,
        sync: SyncProperties,
        properties: CoachProperties,
        builder: BuilderPorts,
        notes: DailyNoteRepository,
        sessions: WeekSessions,
        occurrences: OccurrenceService,
        products: FoodProductService,
        portions: FoodPortions,
    ) = CoachChatService(
        plans, profiles, messages, store, actions, contexts, signals, reads, models, clock, sync.zone, properties.dailyChatLimit, properties.turnDeadline, builder, notes,
        sessions, occurrences, products, portions,
    )

    /** ADR 0025 A15: the week's items as Vandaag shows them (plan items or fixed sessions, with the one-day overrides), for the coach's context and tools. */
    @Bean
    fun weekSessions(plans: WeekPlanRepository, overrides: PlanOverrideRepository, workouts: WorkoutQueries, clock: Clock, sync: SyncProperties) =
        WeekSessions(plans, overrides, workouts, sync.zone) { java.time.LocalDate.now(clock.withZone(sync.zone)) }

    /** ADR 0025 A15: status changes and one-off sessions of items that are not plan rows. */
    @Bean
    fun occurrenceService(overrides: PlanOverrideRepository, profiles: CoachProfileRepository, plans: WeekPlanRepository, clock: Clock, sync: SyncProperties) =
        OccurrenceService(overrides, profiles, plans, clock, sync.zone)

    /** ADR 0027: the daily note of Vandaag; its generation runs on the coach executor (never in the request thread). */
    @Bean
    @Suppress("LongParameterList")
    fun dailyNoteService(
        profiles: CoachProfileRepository,
        notes: DailyNoteRepository,
        messages: CoachMessageRepository,
        workouts: WorkoutQueries,
        contexts: PlannerContexts,
        signals: PlannerSignalSource,
        models: LanguageModels,
        work: CoachWork,
        clock: Clock,
        sync: SyncProperties,
        firstSync: FirstSync,
        feels: ActivityFeelRepository,
    ) = DailyNoteService(profiles, notes, messages, workouts, contexts, signals, models, work, clock, sync.zone, firstSync = firstSync, feelStore = feels)

    /** ADR 0025 section 1: what the coach may read, over the same services the screens use. */
    @Bean
    @Suppress("LongParameterList")
    fun coachReads(
        food: FoodService,
        targets: TargetService,
        checkins: CheckinService,
        status: StatusService,
        workouts: WorkoutQueries,
        journal: JournalRepository,
        body: BodyService,
        clock: Clock,
        sync: SyncProperties,
        feels: ActivityFeelRepository,
        modes: GarminModes,
        manual: dev.garmincoach.core.port.ManualWorkouts,
    ): CoachReads = ServiceCoachReads(food, targets, checkins, status, workouts, journal, body, clock, sync.zone, feels, modes, manual)

    /** ADR 0025 sections 2 and 5: the tap on a card (the adapter wraps it in one transaction). */
    @Bean
    fun coachActionService(
        actions: CoachActionRepository,
        food: FoodService,
        profiles: CoachProfileRepository,
        clock: Clock,
        sync: SyncProperties,
        manager: PlatformTransactionManager,
        workouts: WorkoutService,
        focuses: FocusRepository,
        checkins: CheckinService,
        body: BodyService,
        journal: JournalService,
        planner: WeekPlannerService,
        plans: WeekPlanRepository,
        work: CoachWork,
        occurrences: OccurrenceService,
        notifications: NotificationService,
    ): CoachActionService {
        // A savepoint inside the tap's own transaction (ADR 0025 A6): what a failed execution wrote is rolled back, the card is not.
        val savepoint = TransactionTemplate(manager).apply { propagationBehavior = TransactionDefinition.PROPAGATION_NESTED }
        val nested = NestedTransaction { block -> savepoint.executeWithoutResult { block() } }
        return CoachActionService(
            actions, food, profiles, clock, sync.zone, nested, workouts, focuses, checkins, body, journal, planner, plans, AfterCommitWork(work), occurrences, notifications,
        )
    }

    @Bean
    fun plannerSignals(
        body: BodyService,
        dashboards: DashboardService,
        workouts: WorkoutResponseService,
        checkins: CheckinService,
        checkinRepository: CheckinRepository,
        weeks: WeekVerdictService,
        bodyCoach: BodyCoachService,
        clock: Clock,
        sync: SyncProperties,
        modes: GarminModes,
    ): PlannerSignalSource = HomePlannerSignals(body, dashboards, workouts, checkins, checkinRepository, weeks, bodyCoach, clock, sync.zone, modes)

    @Bean
    fun plannerContexts(
        signals: PlannerSignalSource,
        calendar: CalendarBusyQueries,
        recipes: MealieRecipeQueries,
        weights: WeightService,
        workouts: WorkoutQueries,
        clock: Clock,
        sync: SyncProperties,
        targets: TargetService,
        focuses: FocusRepository,
        sessions: WeekSessions,
        overrides: PlanOverrideRepository,
        feels: ActivityFeelRepository,
        functions: ActiveFunctionsReader,
        modes: GarminModes,
        manual: dev.garmincoach.core.port.ManualWorkouts,
    ) = PlannerContexts(signals, calendar, recipes, weights, workouts, clock, sync.zone, targets, focuses, sessions, overrides, feels, functions, modes, manual)

    @Bean
    fun weekPlannerService(
        plans: WeekPlanRepository,
        profiles: CoachProfileRepository,
        contexts: PlannerContexts,
        models: LanguageModels,
        writer: MealPlanWriter,
        clock: Clock,
        sync: SyncProperties,
        @Value("\${garmincoach.coach.timeout:90s}") modelTimeout: Duration,
    ) = WeekPlannerService(plans, profiles, contexts, models, writer, clock, sync.zone, staleAfter(modelTimeout))

    @Bean
    fun adjustService(
        plans: WeekPlanRepository,
        profiles: CoachProfileRepository,
        contexts: PlannerContexts,
        signals: PlannerSignalSource,
        models: LanguageModels,
        clock: Clock,
        sync: SyncProperties,
        properties: CoachProperties,
    ) = AdjustService(plans, profiles, contexts, signals, models, clock, sync.zone, properties.oneVoiceCheck)

    @Bean
    fun proposalService(
        plans: WeekPlanRepository,
        profiles: CoachProfileRepository,
        contexts: PlannerContexts,
        signals: PlannerSignalSource,
        clock: Clock,
        sync: SyncProperties,
    ) = ProposalService(plans, profiles, contexts, signals, clock, sync.zone)

    @Bean
    fun moveService(
        plans: WeekPlanRepository,
        profiles: CoachProfileRepository,
        contexts: PlannerContexts,
        signals: PlannerSignalSource,
        clock: Clock,
        sync: SyncProperties,
    ) = MoveService(plans, profiles, contexts, signals, clock, sync.zone)

    @Bean
    fun coachProfileService(profiles: CoachProfileRepository, clock: Clock, food: FoodService, sync: SyncProperties) =
        CoachProfileService(profiles, clock, food, sync.zone)

    @Bean
    fun weekViewService(
        plans: WeekPlanRepository,
        profiles: CoachProfileRepository,
        checkins: CheckinRepository,
        contexts: PlannerContexts,
        signals: PlannerSignalSource,
        coach: CoachStatusQueries,
        clock: Clock,
        sync: SyncProperties,
        @Value("\${garmincoach.coach.timeout:90s}") modelTimeout: Duration,
        overrides: PlanOverrideRepository,
        sessions: WeekSessions,
        weights: WeightService,
        weighIns: WeightQueries,
    ) = WeekViewService(plans, profiles, checkins, contexts, signals, coach, clock, sync.zone, staleAfter(modelTimeout), overrides, sessions, weights, weighIns)

    @Bean
    fun sundayDraftJob(
        planner: WeekPlannerService,
        profiles: CoachProfileRepository,
        plans: WeekPlanRepository,
        clock: Clock,
        sync: SyncProperties,
        contexts: PlannerContexts,
    ) = SundayDraftJob(planner, profiles, plans, clock, sync.zone, contexts)

    @Bean
    fun planTracker(plans: WeekPlanRepository, workouts: WorkoutQueries, journal: JournalRepository, clock: Clock, sync: SyncProperties) =
        PlanTracker(plans, workouts, journal, clock, sync.zone)

    @Bean
    fun coachTriggers(work: CoachWork, tracker: PlanTracker, adjust: AdjustService): CoachTriggerHook = CoachTriggers(work, tracker, adjust)
}
