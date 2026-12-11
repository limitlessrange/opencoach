package dev.garmincoach.app.config

import dev.garmincoach.core.body.BodyService
import dev.garmincoach.core.port.BodyLogRepository
import dev.garmincoach.core.port.JournalRepository
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import java.time.Clock

/** Wires the body log use case (ADR 0009); the calendar zone is `garmincoach.sync.zone`. */
@Configuration(proxyBeanMethods = false)
class BodyConfiguration {

    @Bean
    fun bodyService(repository: BodyLogRepository, journal: JournalRepository, clock: Clock, sync: SyncProperties) =
        BodyService(repository, clock, sync.zone, journal)
}
