package dev.opencoach.app.config

import dev.opencoach.app.auth.AuthProperties
import dev.opencoach.app.settings.CoachProperties
import dev.opencoach.app.settings.DemoProperties
import dev.opencoach.app.settings.FeedbackProperties
import dev.opencoach.app.settings.GarminProperties
import org.slf4j.LoggerFactory
import org.springframework.boot.Banner
import org.springframework.boot.WebApplicationType
import org.springframework.boot.autoconfigure.ImportAutoConfiguration
import org.springframework.boot.builder.SpringApplicationBuilder
import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.boot.flyway.autoconfigure.FlywayAutoConfiguration
import org.springframework.boot.flyway.autoconfigure.FlywayConfigurationCustomizer
import org.springframework.boot.flyway.autoconfigure.FlywayMigrationStrategy
import org.springframework.boot.jdbc.autoconfigure.DataSourceAutoConfiguration
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.context.annotation.Import

/**
 * ADR 0046 §1.4: the database step of a start on its own. It migrates as the database owner, applies the grants and creates or
 * repairs the app's login role, exactly as a start of the whole application does, and ends. The image's `start.sh` runs it
 * before the server, so that the server never has the owner's password.
 *
 * Deliberately not a `@Configuration`: the component scan of the application must not find it.
 */
@ImportAutoConfiguration(DataSourceAutoConfiguration::class, FlywayAutoConfiguration::class)
@Import(UserScopeConfiguration::class, DemoDatabaseConfiguration::class)
class DatabaseSetup {
    companion object {
        /** Throws when the database cannot be set up; the server must then not start. */
        fun run(vararg args: String) {
            SpringApplicationBuilder(DatabaseSetup::class.java)
                .web(WebApplicationType.NONE)
                .bannerMode(Banner.Mode.OFF)
                .run(*args)
                .close()
        }
    }
}

/** Demo mode's part of the database step (ADR 0044 section 5.1 D5a), in [DatabaseSetup] and in the application itself. */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(
    DemoProperties::class, AuthProperties::class, CoachProperties::class, FeedbackProperties::class, GarminProperties::class,
)
class DemoDatabaseConfiguration {

    /** Clean is allowed ONLY in demo mode (Flyway's default is off). The owner DataSource of [UserScopeConfiguration] stays. */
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

    private companion object {
        val log = LoggerFactory.getLogger(DemoDatabaseConfiguration::class.java)
    }
}
