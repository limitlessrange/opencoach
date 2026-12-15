package dev.garmincoach.app.config

import dev.garmincoach.app.auth.AuthProperties
import dev.garmincoach.app.web.DemoReadOnlyFilter
import org.slf4j.LoggerFactory
import org.springframework.boot.SpringApplication
import org.springframework.boot.flyway.autoconfigure.FlywayConfigurationCustomizer
import org.springframework.boot.flyway.autoconfigure.FlywayMigrationStrategy
import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.context.ConfigurableApplicationContext
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.scheduling.annotation.Scheduled
import kotlin.system.exitProcess

/** Ends the JVM. A port so that tests never exit theirs (ADR 0044 section 5.1 D5). */
fun interface DemoExit {
    fun exit(status: Int)
}

/**
 * D5(b): at [DemoProperties.restartCron] the process ends with status 0; compose `restart: always` starts it again, which wipes (D5a).
 * A no-op unless [DemoProperties.enabled] (D15).
 */
class DemoRestartJob(private val properties: DemoProperties, private val exit: DemoExit) {
    @Scheduled(cron = "\${garmincoach.demo.restart-cron:0 30 4 * * *}", zone = "\${garmincoach.sync.zone:}")
    fun restart() {
        if (!properties.enabled) return
        log.info("Demo mode: the planned nightly restart")
        exit.exit(0)
    }

    private companion object {
        val log = LoggerFactory.getLogger(DemoRestartJob::class.java)
    }
}

/**
 * ADR 0044 section 5.1: demo mode. D15: every bean below is always registered and reads the typed [DemoProperties.enabled], the one
 * source of truth (no string-matching `@ConditionalOnProperty`, secrets.md); with it off each one does what the application did before.
 */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(DemoProperties::class)
class DemoConfiguration {

    /** D5(a): clean is allowed ONLY in demo mode (Flyway's default is off). The owner DataSource of [UserScopeConfiguration] stays. */
    @Bean
    fun demoFlywayCleanEnabled(demo: DemoProperties): FlywayConfigurationCustomizer = FlywayConfigurationCustomizer { it.cleanDisabled(!demo.enabled) }

    /** Demo on: D2 first (so a wrong configuration never wipes anything), then D5(a) clean and migrate. Off: Boot's own default, migrate. */
    @Bean
    fun demoFlywayStrategy(
        demo: DemoProperties,
        auth: AuthProperties,
        coach: CoachProperties,
        feedback: FeedbackProperties,
        garmin: GarminProperties,
    ): FlywayMigrationStrategy {
        val guard = DemoStartGuard(auth, coach, feedback, garmin)
        return FlywayMigrationStrategy { flyway ->
            if (demo.enabled) {
                guard.check()
                flyway.clean()
                log.warn("Demo mode: the database was wiped and is built again (ADR 0044 §5.1)")
            }
            flyway.migrate()
        }
    }

    @Bean
    fun demoReadOnlyFilter(demo: DemoProperties) = DemoReadOnlyFilter(demo)

    @Bean
    fun demoExit(context: ConfigurableApplicationContext) = DemoExit { status ->
        // A thread of its own: closing the context stops the scheduler thread that called this.
        Thread({ exitProcess(SpringApplication.exit(context, { status })) }, "demo-restart").start()
    }

    @Bean
    fun demoRestartJob(demo: DemoProperties, exit: DemoExit) = DemoRestartJob(demo, exit)

    private companion object {
        val log = LoggerFactory.getLogger(DemoConfiguration::class.java)
    }
}
