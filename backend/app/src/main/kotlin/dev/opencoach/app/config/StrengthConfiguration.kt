package dev.opencoach.app.config

import dev.opencoach.app.settings.SyncProperties
import dev.opencoach.core.fitness.WeekVerdictService
import dev.opencoach.core.body.port.BodyLogRepository
import dev.opencoach.core.strength.port.StrengthAdviceStateRepository
import dev.opencoach.core.strength.port.StrengthPinRepository
import dev.opencoach.core.strength.port.StrengthQueries
import dev.opencoach.core.strength.port.StrengthSettingsRepository
import dev.opencoach.core.strength.HoldRule
import dev.opencoach.core.strength.StrengthService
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
