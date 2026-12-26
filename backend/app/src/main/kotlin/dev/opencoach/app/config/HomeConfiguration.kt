package dev.opencoach.app.config

import dev.opencoach.app.settings.SyncProperties
import dev.opencoach.core.body.BodyService
import dev.opencoach.core.checkin.CheckinService
import dev.opencoach.core.dashboard.DashboardService
import dev.opencoach.core.fitness.WeekVerdictService
import dev.opencoach.core.home.HomeService
import dev.opencoach.core.journal.JournalService
import dev.opencoach.core.workout.WorkoutResponseService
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
        modes: dev.opencoach.core.garmin.GarminModes,
    ) = HomeService(body, dashboards, workouts, checkins, journal, weeks, clock, sync.zone, modes)
}
