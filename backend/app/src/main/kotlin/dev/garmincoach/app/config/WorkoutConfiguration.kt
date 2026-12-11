package dev.garmincoach.app.config

import dev.garmincoach.core.dashboard.DashboardService
import dev.garmincoach.core.port.WorkoutQueries
import dev.garmincoach.core.workout.WorkoutResponseService
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import java.time.Clock

/** Wires the workout response use case (ADR 0007); the calendar zone is `garmincoach.sync.zone`, as for the dashboard. */
@Configuration(proxyBeanMethods = false)
class WorkoutConfiguration {

    @Bean
    fun workoutResponseService(queries: WorkoutQueries, dashboards: DashboardService, clock: Clock, sync: SyncProperties) =
        WorkoutResponseService(queries, dashboards, clock, sync.zone)
}
