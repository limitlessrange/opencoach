package dev.garmincoach.app.config

import dev.garmincoach.core.fitness.WeekVerdictService
import dev.garmincoach.core.port.BodyLogRepository
import dev.garmincoach.core.port.StrengthAdviceStateRepository
import dev.garmincoach.core.port.StrengthPinRepository
import dev.garmincoach.core.port.StrengthQueries
import dev.garmincoach.core.port.StrengthSettingsRepository
import dev.garmincoach.core.strength.HoldRule
import dev.garmincoach.core.strength.StrengthService
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import java.time.Clock

/** Wires the strength coach (ADR 0015); the calendar zone is `garmincoach.sync.zone`, as for the journal. */
@Configuration(proxyBeanMethods = false)
class StrengthConfiguration {

    @Bean
    fun strengthService(
        queries: StrengthQueries,
        settings: StrengthSettingsRepository,
        states: StrengthAdviceStateRepository,
        bodyLog: BodyLogRepository,
        holds: HoldRule,
        weeks: WeekVerdictService,
        clock: Clock,
        sync: SyncProperties,
        pins: StrengthPinRepository,
    ) = StrengthService(queries, settings, states, bodyLog, holds, clock, sync.zone, pins) { userId, today -> weeks.current(userId, today).effective }
}
