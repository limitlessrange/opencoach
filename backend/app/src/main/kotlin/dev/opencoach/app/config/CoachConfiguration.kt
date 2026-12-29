package dev.opencoach.app.config

import dev.opencoach.app.coach.AfterCommitWork
import dev.opencoach.app.coach.CoachTriggers
import dev.opencoach.app.coach.CoachConnectionService
import dev.opencoach.app.coach.cost.CoachCostService
import dev.opencoach.app.coach.CoachWork
import dev.opencoach.app.coach.MealieDefaultService
import dev.opencoach.app.coach.SetupService
import dev.opencoach.app.auth.AuthRepository
import dev.opencoach.app.connection.GarminConnectionService
import dev.opencoach.app.integrations.IntegrationsService
import dev.opencoach.app.integrations.OutboundHttp
import dev.opencoach.app.integrations.SecretsKeyProvider
import dev.opencoach.app.integrations.UrlPolicy
import dev.opencoach.app.persistence.JdbcCoachConnectionRepository
import dev.opencoach.app.persistence.JdbcCoachProfileRepository
import dev.opencoach.app.persistence.JdbcIntegrationRepository
import dev.opencoach.app.persistence.JdbcModelUsageRepository
import dev.opencoach.app.persistence.JdbcServerSettings
import dev.opencoach.app.scheduling.CoachTriggerHook
import dev.opencoach.app.settings.CoachProperties
import dev.opencoach.app.settings.IntegrationProperties
import dev.opencoach.app.settings.MealieProperties
import dev.opencoach.app.settings.SyncProperties
import dev.opencoach.core.builder.BuilderPorts
import dev.opencoach.core.garmin.GarminModes
import dev.opencoach.core.notify.NotificationService
import dev.opencoach.core.onboarding.ActiveFunctionsReader
import dev.opencoach.core.sync.port.FirstSyncQueries
import dev.opencoach.core.builder.WorkoutService
import dev.opencoach.core.notify.port.ActivityFeelRepository
import dev.opencoach.core.builder.port.FocusRepository
import dev.opencoach.core.coach.CoachActionService
import dev.opencoach.core.food.FoodPortions
import dev.opencoach.core.food.FoodProductService
import dev.opencoach.core.food.FoodService
import dev.opencoach.core.chat.CoachChatService
import dev.opencoach.core.chat.DailyNoteService
import dev.opencoach.core.chat.port.DailyNoteRepository
import dev.opencoach.core.chat.CoachReads
import dev.opencoach.core.chat.ServiceCoachReads
import dev.opencoach.core.chat.port.ChatTurnStore
import dev.opencoach.core.shared.NestedTransaction
import dev.opencoach.core.shared.TransactionRunner
import org.springframework.transaction.PlatformTransactionManager
import org.springframework.transaction.TransactionDefinition
import org.springframework.transaction.support.TransactionTemplate
import dev.opencoach.core.coach.port.CoachActionRepository
import dev.opencoach.core.status.StatusService
import dev.opencoach.core.chat.port.CoachMessageRepository
import tools.jackson.databind.json.JsonMapper
import dev.opencoach.core.body.BodyService
import dev.opencoach.core.bodycoach.BodyCoachService
import dev.opencoach.core.checkin.CheckinService
import dev.opencoach.core.shared.LanguageModel
import dev.opencoach.core.shared.LanguageModels
import dev.opencoach.core.shared.ModelStatus
import dev.opencoach.core.dashboard.DashboardService
import dev.opencoach.core.journal.JournalService
import dev.opencoach.core.fitness.WeekVerdictService
import dev.opencoach.core.food.TargetService
import dev.opencoach.core.model.UserId
import dev.opencoach.core.planner.AdjustService
import dev.opencoach.core.profile.CoachProfileService
import dev.opencoach.core.profile.CoachProfiles
import dev.opencoach.core.planner.HomePlannerSignals
import dev.opencoach.core.planner.PlanTracker
import dev.opencoach.core.planner.PlannerContexts
import dev.opencoach.core.planner.PlannerSignalSource
import dev.opencoach.core.planner.MoveService
import dev.opencoach.core.planner.ProposalService
import dev.opencoach.core.planner.SundayDraftJob
import dev.opencoach.core.onboarding.FunctionsService
import dev.opencoach.core.onboarding.PlanningHelpReader
import dev.opencoach.core.planner.WeekMessageService
import dev.opencoach.core.planner.WeekPlannerService
import dev.opencoach.core.planner.WeekViewService
import dev.opencoach.core.planner.OccurrenceService
import dev.opencoach.core.planner.WeekSessions
import dev.opencoach.core.planner.port.PlanOverrideRepository
import dev.opencoach.core.planner.port.CalendarBusyQueries
import dev.opencoach.core.checkin.port.CheckinRepository
import dev.opencoach.core.profile.port.CoachProfileRepository
import dev.opencoach.core.planner.port.CoachStatus
import dev.opencoach.core.planner.port.CoachStatusQueries
import dev.opencoach.core.journal.port.JournalEntryQueries
import dev.opencoach.core.planner.port.MealPlanWriter
import dev.opencoach.core.plan.port.MealieRecipeQueries
import dev.opencoach.core.planner.port.WeekMessageRepository
import dev.opencoach.core.planner.port.WeekPlanRepository
import dev.opencoach.core.workout.port.ManualWorkouts
import dev.opencoach.core.workout.port.WorkoutQueries
import dev.opencoach.core.weight.WeightService
import dev.opencoach.core.weight.port.WeightQueries
import dev.opencoach.core.workout.WorkoutResponseService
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
    ) = SetupService(garmin, integrations, mealieDefaults, connections, profiles, profiles, clock, functions, modes)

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
        sessions, occurrences, products, portions, completeFacts = true,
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
        firstSync: FirstSyncQueries,
        feels: ActivityFeelRepository,
        weekMessages: WeekMessageService,
    ) = DailyNoteService(profiles, notes, messages, workouts, contexts, signals, models, work, clock, sync.zone, firstSync = firstSync, feelStore = feels, weekMessages = weekMessages)

    /** ADR 0051 H16 to H25: the Sunday message, one reader for the week view and the evening note, and the answers to a proposal. */
    @Bean
    fun weekMessageService(
        rows: WeekMessageRepository,
        plans: WeekPlanRepository,
        help: PlanningHelpReader,
        profiles: CoachProfileRepository,
        overrides: PlanOverrideRepository,
        clock: Clock,
        sync: SyncProperties,
    ) = WeekMessageService(rows, plans, help, profiles, overrides, clock, sync.zone)

    /** ADR 0025 section 1: what the coach may read, over the same services the screens use. */
    @Bean
    @Suppress("LongParameterList")
    fun coachReads(
        food: FoodService,
        targets: TargetService,
        checkins: CheckinService,
        status: StatusService,
        workouts: WorkoutQueries,
        journal: JournalEntryQueries,
        body: BodyService,
        clock: Clock,
        sync: SyncProperties,
        feels: ActivityFeelRepository,
        modes: GarminModes,
        manual: ManualWorkouts,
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
            actions, food, CoachProfiles(profiles), clock, sync.zone, nested, workouts, focuses, checkins, body, journal, planner, plans, AfterCommitWork(work), occurrences, notifications,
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
        manual: ManualWorkouts,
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
    ) = WeekPlannerService(plans, CoachProfiles(profiles), contexts, models, writer, clock, sync.zone, staleAfter(modelTimeout))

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
        messages: WeekMessageService,
    ) = WeekViewService(plans, profiles, checkins, contexts, signals, coach, clock, sync.zone, staleAfter(modelTimeout), overrides, sessions, weights, weighIns, messages)

    @Bean
    @Suppress("LongParameterList")
    fun sundayDraftJob(
        planner: WeekPlannerService,
        plans: WeekPlanRepository,
        rows: WeekMessageRepository,
        help: PlanningHelpReader,
        functions: FunctionsService,
        transactions: TransactionRunner,
        clock: Clock,
        sync: SyncProperties,
        contexts: PlannerContexts,
    ) = SundayDraftJob(planner, plans, rows, help, functions::pausePlanning, transactions, clock, sync.zone, contexts)

    @Bean
    fun planTracker(plans: WeekPlanRepository, workouts: WorkoutQueries, journal: JournalEntryQueries, clock: Clock, sync: SyncProperties) =
        PlanTracker(plans, workouts, journal, clock, sync.zone)

    @Bean
    fun coachTriggers(work: CoachWork, tracker: PlanTracker, adjust: AdjustService): CoachTriggerHook = CoachTriggers(AfterCommitWork(work), tracker, adjust)
}
