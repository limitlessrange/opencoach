package dev.opencoach.app.config

import dev.opencoach.app.settings.SyncProperties
import dev.opencoach.core.body.BodyService
import dev.opencoach.core.journal.port.JournalEntryQueries
import dev.opencoach.core.body.port.BodyLogRepository
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import java.time.Clock

/** Wires the body log use case (ADR 0009); the calendar zone is `garmincoach.sync.zone`. */
@Configuration(proxyBeanMethods = false)
class BodyConfiguration {

    @Bean
    fun bodyService(repository: BodyLogRepository, journal: JournalEntryQueries, clock: Clock, sync: SyncProperties) =
        BodyService(repository, clock, sync.zone, journal)
}
