package dev.opencoach.app.config

import dev.opencoach.app.settings.SyncProperties
import dev.opencoach.core.builder.BuilderPorts
import dev.opencoach.core.builder.WorkoutService
import dev.opencoach.core.builder.WorkoutValidator
import dev.opencoach.core.planner.PlannerSignalSource
import dev.opencoach.core.profile.CoachProfiles
import dev.opencoach.core.profile.port.CoachProfileRepository
import dev.opencoach.core.bodycoach.port.ExerciseLibrarySource
import dev.opencoach.core.builder.port.FocusRepository
import dev.opencoach.core.shared.TransactionRunner
import dev.opencoach.core.builder.port.WorkoutRepository
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import java.time.Clock

/** Wires the workout builder (ADR 0026): the one validation, the person's workouts and focuses, and what the coach chat gets of them. */
@Configuration(proxyBeanMethods = false)
class WorkoutBuilderConfiguration {

    @Bean
    fun workoutValidator(source: ExerciseLibrarySource) = WorkoutValidator(source.library(), source.mappings())

    @Bean
    @Suppress("LongParameterList")
    fun workoutService(
        workouts: WorkoutRepository,
        focuses: FocusRepository,
        profiles: CoachProfileRepository,
        validator: WorkoutValidator,
        source: ExerciseLibrarySource,
        signals: PlannerSignalSource,
        transactions: TransactionRunner,
        clock: Clock,
        sync: SyncProperties,
    ) = WorkoutService(workouts, focuses, CoachProfiles(profiles), validator, source.library(), { signals.signals(it).spots }, transactions, clock, sync.zone)

    @Bean
    fun builderPorts(workouts: WorkoutRepository, focuses: FocusRepository, validator: WorkoutValidator, source: ExerciseLibrarySource) =
        BuilderPorts(workouts, focuses, validator, source.library())
}
