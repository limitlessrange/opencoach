package dev.opencoach.app.config

import dev.opencoach.app.settings.SyncProperties
import dev.opencoach.core.garmin.GarminModes
import dev.opencoach.core.profile.port.CoachProfileRepository
import dev.opencoach.core.weight.ManualWeightService
import dev.opencoach.core.weight.WeightService
import dev.opencoach.core.weight.port.ManualWeights
import dev.opencoach.core.weight.port.WeightQueries
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import java.time.Clock

/** Wires the weight page (ADR 0021 section 9) and the manual weigh-ins (ADR 0033 section 5.3); "today" is judged in `garmincoach.sync.zone`. */
@Configuration(proxyBeanMethods = false)
class WeightConfiguration {

    @Bean
    fun weightService(queries: WeightQueries, clock: Clock, sync: SyncProperties, modes: GarminModes, profiles: CoachProfileRepository) =
        WeightService(queries, clock, sync.zone, modes, { userId -> profiles.find(userId)?.weightGoalKg }, { userId -> profiles.find(userId)?.weightDirection })

    @Bean
    fun manualWeightService(manual: ManualWeights, modes: GarminModes, clock: Clock, sync: SyncProperties) =
        ManualWeightService(manual, modes, clock, sync.zone)
}
