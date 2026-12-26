package dev.opencoach.app.config

import dev.opencoach.app.settings.StatusProperties
import dev.opencoach.app.settings.SyncProperties
import dev.opencoach.core.body.BodyService
import dev.opencoach.core.checkin.CheckinService
import dev.opencoach.core.dashboard.DashboardInputs
import dev.opencoach.core.dashboard.DashboardService
import dev.opencoach.core.fitness.WeekVerdictService
import dev.opencoach.core.insights.InsightsService
import dev.opencoach.core.body.port.BodyLogRepository
import dev.opencoach.core.status.port.StatusQueries
import dev.opencoach.core.status.HealingService
import dev.opencoach.core.status.StatusService
import dev.opencoach.core.workout.WorkoutResponseService
import dev.opencoach.core.workout.port.ManualWorkouts
import org.slf4j.LoggerFactory
import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import java.time.Clock

/** Wires `GET /api/status` and `GET /api/healing/{part}` (ADR 0014); the calendar zone is `garmincoach.sync.zone`. */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(StatusProperties::class)
class StatusConfiguration {

    @Bean
    fun statusService(
        inputs: DashboardInputs,
        body: BodyService,
        bodyLog: BodyLogRepository,
        checkins: CheckinService,
        workouts: WorkoutResponseService,
        insights: InsightsService,
        queries: StatusQueries,
        weeks: WeekVerdictService,
        clock: Clock,
        sync: SyncProperties,
        status: StatusProperties,
        modes: dev.opencoach.core.garmin.GarminModes,
        manual: ManualWorkouts,
    ): StatusService {
        status.phaseOverride?.let {
            log.warn("garmincoach.status.phase-override is set to {}: a DEV-ONLY setting, the status phase no longer follows the clock", it)
        }
        return StatusService(inputs, body, bodyLog, checkins, workouts, insights, queries, weeks, clock, sync.zone, status.phaseOverride, modes, manual)
    }

    /** ADR 0020: the weekly verdict, read by the status, the home and the strength coach. */
    @Bean
    fun weekVerdictService(dashboards: DashboardService, inputs: DashboardInputs, queries: StatusQueries) =
        WeekVerdictService(dashboards, inputs, queries)

    @Bean
    fun healingService(bodyLog: BodyLogRepository, body: BodyService, clock: Clock, sync: SyncProperties) =
        HealingService(bodyLog, body, clock, sync.zone)

    private companion object {
        val log = LoggerFactory.getLogger(StatusConfiguration::class.java)
    }
}
