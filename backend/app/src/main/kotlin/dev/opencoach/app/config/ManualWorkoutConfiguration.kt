package dev.opencoach.app.config

import dev.opencoach.app.settings.SyncProperties
import dev.opencoach.core.garmin.GarminModes
import dev.opencoach.core.planner.OccurrenceService
import dev.opencoach.core.planner.PlanItems
import dev.opencoach.core.planner.WeekPlannerService
import dev.opencoach.core.workout.port.ManualWorkouts
import dev.opencoach.core.shared.TransactionRunner
import dev.opencoach.core.planner.port.WeekPlanRepository
import dev.opencoach.core.workout.ManualWorkoutService
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import java.time.Clock

/** Wiring of the manual workouts (ADR 0033 section 5.5); the calendar zone is `garmincoach.sync.zone`. */
@Configuration(proxyBeanMethods = false)
class ManualWorkoutConfiguration {
    @Bean
    @Suppress("LongParameterList")
    fun manualWorkoutService(
        workouts: ManualWorkouts,
        modes: GarminModes,
        plans: WeekPlanRepository,
        planner: WeekPlannerService,
        occurrences: OccurrenceService,
        transactions: TransactionRunner,
        clock: Clock,
        sync: SyncProperties,
    ) = ManualWorkoutService(workouts, modes, PlanItems(plans, planner, occurrences), transactions, clock, sync.zone)
}
