package dev.garmincoach.app.config

import dev.garmincoach.core.port.CoachProfileRepository
import dev.garmincoach.core.port.GarminModes
import dev.garmincoach.core.port.ManualWeights
import dev.garmincoach.core.port.WeightQueries
import dev.garmincoach.core.weight.ManualWeightService
import dev.garmincoach.core.weight.WeightService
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
