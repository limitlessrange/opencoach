package dev.opencoach.app.config

import dev.opencoach.app.persistence.ClasspathExerciseLibrary
import dev.opencoach.app.settings.SyncProperties
import dev.opencoach.core.bodycoach.BodyCoach
import dev.opencoach.core.bodycoach.BodyCoachService
import dev.opencoach.core.journal.StretchingJournal
import dev.opencoach.core.body.port.BodyLogRepository
import dev.opencoach.core.bodycoach.port.ExerciseDoneRepository
import dev.opencoach.core.bodycoach.port.ExerciseLibrarySource
import dev.opencoach.core.shared.TransactionRunner
import dev.opencoach.core.strength.StrengthService
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.transaction.PlatformTransactionManager
import org.springframework.transaction.support.TransactionTemplate
import tools.jackson.databind.json.JsonMapper
import java.time.Clock

/** Wires the pain-aware coach (ADR 0016); the calendar zone is `garmincoach.sync.zone`. */
@Configuration(proxyBeanMethods = false)
class BodyCoachConfiguration {

    @Bean
    fun exerciseLibrarySource(json: JsonMapper): ExerciseLibrarySource = ClasspathExerciseLibrary(json)

    /** One instance: also the strength coach's `HoldRule`, injected by type. */
    @Bean
    fun bodyCoach(source: ExerciseLibrarySource) = BodyCoach(source.library(), source.mappings())

    @Bean
    fun transactionRunner(manager: PlatformTransactionManager): TransactionRunner {
        val template = TransactionTemplate(manager)
        return object : TransactionRunner {
            // execute() returns a platform type: a nullable T passes through, nothing is asserted non-null.
            override fun <T> run(block: () -> T): T = template.execute { block() }
        }
    }

    @Bean
    fun bodyCoachService(
        bodyLog: BodyLogRepository,
        source: ExerciseLibrarySource,
        coach: BodyCoach,
        done: ExerciseDoneRepository,
        journal: StretchingJournal,
        strength: StrengthService,
        transactions: TransactionRunner,
        clock: Clock,
        sync: SyncProperties,
    ) = BodyCoachService(bodyLog, source, coach, done, journal, strength, transactions, clock, sync.zone)
}
