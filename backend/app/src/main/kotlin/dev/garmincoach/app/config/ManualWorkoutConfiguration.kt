package dev.garmincoach.app.config

import dev.garmincoach.core.planner.OccurrenceService
import dev.garmincoach.core.planner.WeekPlannerService
import dev.garmincoach.core.port.GarminModes
import dev.garmincoach.core.port.ManualWorkouts
import dev.garmincoach.core.port.TransactionRunner
import dev.garmincoach.core.port.WeekPlanRepository
import dev.garmincoach.core.workout.ManualWorkoutService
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
    ) = ManualWorkoutService(workouts, modes, plans, planner, occurrences, transactions, clock, sync.zone)
}
