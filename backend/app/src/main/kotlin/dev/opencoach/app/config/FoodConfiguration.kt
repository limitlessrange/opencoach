package dev.opencoach.app.config

import dev.opencoach.app.food.AppVersion
import dev.opencoach.app.food.OpenFoodFactsClient
import dev.opencoach.app.food.TokenBucket
import dev.opencoach.app.integrations.OutboundHttp
import dev.opencoach.app.scope.UserScope
import dev.opencoach.app.scheduling.TargetSnapshotHook
import dev.opencoach.app.settings.FoodProperties
import dev.opencoach.app.settings.SyncProperties
import dev.opencoach.core.shared.LanguageModels
import dev.opencoach.core.food.BodyProfileService
import dev.opencoach.core.food.EstimateLimits
import dev.opencoach.core.food.FoodEstimateService
import dev.opencoach.core.food.FoodMacroEstimate
import dev.opencoach.core.food.FoodPortions
import dev.opencoach.core.food.FoodProductService
import dev.opencoach.core.food.FoodService
import dev.opencoach.core.food.OwnProductService
import dev.opencoach.core.food.SavedMealService
import dev.opencoach.core.food.TargetService
import dev.opencoach.core.food.port.SavedMealRepository
import dev.opencoach.core.garmin.GarminModes
import dev.opencoach.core.profile.ProfileReads
import dev.opencoach.core.planner.TargetProfiles
import dev.opencoach.core.planner.WeekSessions
import dev.opencoach.core.food.port.BodyProfiles
import dev.opencoach.core.profile.port.CoachProfileRepository
import dev.opencoach.core.food.port.FoodPortionMemory
import dev.opencoach.core.food.port.FoodProductSource
import dev.opencoach.core.food.port.FoodRepository
import dev.opencoach.core.plan.port.MealieRecipeQueries
import dev.opencoach.core.food.port.OwnProductRepository
import dev.opencoach.core.food.port.PlannedMealQueries
import dev.opencoach.core.food.port.TargetQueries
import dev.opencoach.core.workout.port.WorkoutQueries
import dev.opencoach.core.weight.WeightService
import dev.opencoach.core.weight.port.WeightQueries
import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import tools.jackson.databind.json.JsonMapper
import java.time.Clock

/** Wires the food log (ADR 0022 F2): the service, the product cache and the Open Food Facts adapter. */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(FoodProperties::class)
class FoodConfiguration {

    /** One server-wide client, so one pair of buckets: OFF counts per IP, not per user. */
    @Bean
    fun foodProductSource(properties: FoodProperties, mapper: JsonMapper, clock: Clock): FoodProductSource {
        return OpenFoodFactsClient(
            http = OutboundHttp(properties.offTimeout, OFF_MAX_BODY_BYTES),
            mapper = mapper,
            productUrl = properties.offBaseUrl,
            searchUrl = properties.offSearchUrl,
            userAgent = AppVersion.userAgent(AppVersion.current, properties.offContact),
            productBucket = TokenBucket(properties.productsPerMinute, clock),
            searchBucket = TokenBucket(properties.searchesPerMinute, clock),
        )
    }

    @Bean
    fun foodProductService(repository: FoodRepository, source: FoodProductSource, clock: Clock, ownProducts: OwnProductRepository) =
        FoodProductService(repository, source, clock, ownProducts)

    /** ADR 0022 F28: the person's own products (never mixed with Open Food Facts data, never sent anywhere). */
    @Bean
    fun ownProductService(repository: OwnProductRepository, clock: Clock) = OwnProductService(repository, clock)

    /** ADR 0030: the person's remembered portion sizes (then Open Food Facts, the model, the built-in table). */
    @Bean
    fun foodPortions(memory: FoodPortionMemory) = FoodPortions(memory)

    @Bean
    @Suppress("LongParameterList")
    fun foodService(
        repository: FoodRepository,
        planned: PlannedMealQueries,
        recipes: MealieRecipeQueries,
        products: FoodProductService,
        clock: Clock,
        sync: SyncProperties,
        profiles: CoachProfileRepository,
        portions: FoodPortions,
        ownProducts: OwnProductRepository,
    ) = FoodService(repository, planned, recipes, products, clock, sync.zone, ProfileReads(profiles), portions, ownProducts)

    /** ADR 0022 F36: "Mijn maaltijden"; nothing of it goes to the model, the planner or Mealie. */
    @Bean
    fun savedMealService(meals: SavedMealRepository, entries: FoodRepository, food: FoodService, clock: Clock) = SavedMealService(meals, entries, food, clock)

    /** The estimate by the user's own model (ADR 0022 F4); one server-wide counter, keyed by user and local day. */
    @Bean
    fun foodEstimateService(
        profiles: CoachProfileRepository,
        models: LanguageModels,
        clock: Clock,
        sync: SyncProperties,
        properties: FoodProperties,
        products: FoodProductService,
        portions: FoodPortions,
    ) = FoodEstimateService(ProfileReads(profiles), models, EstimateLimits(), clock, sync.zone, properties.dailyEstimateLimit, products = products, portions = portions)

    /** ADR 0022 F32: the coach fills the empty macros of a logged item; stores nothing. */
    @Bean
    fun foodMacroEstimate(food: FoodService, estimates: FoodEstimateService) = FoodMacroEstimate(food, estimates)

    /** The expenditure estimate and the daily target (ADR 0022 F3): today's is computed on read and stored, see [TargetService]. */
    @Bean
    fun targetService(
        queries: TargetQueries,
        weightQueries: WeightQueries,
        weights: WeightService,
        profiles: CoachProfileRepository,
        sessions: WeekSessions,
        workouts: WorkoutQueries,
        clock: Clock,
        sync: SyncProperties,
        functions: dev.opencoach.core.onboarding.ActiveFunctionsReader,
        bodyProfiles: BodyProfiles,
        modes: GarminModes,
    ) = TargetService(queries, weightQueries, weights, TargetProfiles(profiles, sessions), workouts, clock, sync.zone, functions, bodyProfiles, modes)

    /** ADR 0033 section 5.4: the body data behind the calorie start (`/api/food/body`). */
    @Bean
    fun bodyProfileService(bodyProfiles: BodyProfiles, clock: Clock, sync: SyncProperties) = BodyProfileService(bodyProfiles, clock, sync.zone)

    /** After a completed sync run today's target of that user is computed and stored (ADR 0022 F7.4). */
    @Bean
    fun targetSnapshotHook(targets: TargetService): TargetSnapshotHook = TargetSnapshotHook { userId ->
        UserScope.run(userId.value) { targets.targetOf(userId, targets.today()) }
    }

    private companion object {
        const val OFF_MAX_BODY_BYTES = 2L * 1024 * 1024
    }
}
