package dev.garmincoach.app.config

import dev.garmincoach.core.body.BodyService
import dev.garmincoach.core.checkin.CheckinService
import dev.garmincoach.core.dashboard.DashboardService
import dev.garmincoach.core.fitness.WeekVerdictService
import dev.garmincoach.core.home.HomeService
import dev.garmincoach.core.journal.JournalService
import dev.garmincoach.core.workout.WorkoutResponseService
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import java.time.Clock

/** Wires the home use case (ADR 0009 section 7); the calendar zone is `garmincoach.sync.zone`. */
@Configuration(proxyBeanMethods = false)
class HomeConfiguration {

    @Bean
    fun homeService(
        body: BodyService,
        dashboards: DashboardService,
        workouts: WorkoutResponseService,
        checkins: CheckinService,
        journal: JournalService,
        weeks: WeekVerdictService,
        clock: Clock,
        sync: SyncProperties,
        modes: dev.garmincoach.core.port.GarminModes,
    ) = HomeService(body, dashboards, workouts, checkins, journal, weeks, clock, sync.zone, modes)
}
