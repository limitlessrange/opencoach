package dev.opencoach.app.config

import dev.opencoach.app.scheduling.CoachTriggerHook
import dev.opencoach.app.settings.SyncProperties
import dev.opencoach.core.checkin.CheckinService
import dev.opencoach.core.dashboard.DashboardService
import dev.opencoach.core.checkin.port.CheckinRepository
import org.springframework.beans.factory.ObjectProvider
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import java.time.Clock

/** Wires the morning check-in use case (ADR 0008); the calendar zone is `garmincoach.sync.zone`. */
@Configuration(proxyBeanMethods = false)
class CheckinConfiguration {

    @Bean
    fun checkinService(
        repository: CheckinRepository,
        clock: Clock,
        sync: SyncProperties,
        dashboards: DashboardService,
        // Resolved at call time: the coach's services read the check-in service, so injecting the hook here would be a cycle.
        coach: ObjectProvider<CoachTriggerHook>,
    ) = CheckinService(repository, clock, sync.zone, dashboards) { userId -> coach.ifAvailable?.afterCheckin(userId) }
}
