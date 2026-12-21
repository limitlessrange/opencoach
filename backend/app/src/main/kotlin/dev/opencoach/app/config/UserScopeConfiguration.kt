package dev.opencoach.app.config

import com.zaxxer.hikari.HikariDataSource
import dev.opencoach.app.persistence.AppLogin
import dev.opencoach.app.persistence.AppLoginRoleCallback
import dev.opencoach.app.persistence.ScopedDataSource
import org.flywaydb.core.api.callback.Callback
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.config.BeanPostProcessor
import org.springframework.boot.flyway.autoconfigure.FlywayConfigurationCustomizer
import org.springframework.boot.jdbc.autoconfigure.JdbcConnectionDetails
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.core.env.Environment
import org.springframework.jdbc.datasource.DriverManagerDataSource
import java.util.Properties
import javax.sql.DataSource

/**
 * ADR 0019 U2/U3: the app's DataSource runs every connection as `garmincoach_app` within the current user scope;
 * Flyway gets its own DataSource from the same connection details, without that hook, so it migrates (and creates
 * the role) as the owner. Both use `spring.datasource.*`.
 *
 * U19.1: with `OPENCOACH_DB_APP_USERNAME` (and its password) set, the app pool logs in as that LOGIN role instead of
 * the owner, and [AppLoginRoleCallback] creates or repairs it after every migrate. Unset: as before, with one WARN.
 * Always registered; the flag is the typed `garmincoach.db.app.username` (secrets.md). The image always sets one, and runs
 * the Flyway part in a process before this one ([DatabaseSetup], ADR 0046 §1.4); unset is a start from the IDE or the bare jar.
 */
@Configuration(proxyBeanMethods = false)
class UserScopeConfiguration {

    @Bean
    fun ownerFlywayDataSource(details: JdbcConnectionDetails): FlywayConfigurationCustomizer = FlywayConfigurationCustomizer {
        it.dataSource(
            DriverManagerDataSource(details.jdbcUrl).apply {
                username = details.username
                password = details.password
                // As for the app pool (application.yml): no bound values or server Detail lines in exception messages.
                connectionProperties = Properties().apply { setProperty("logServerErrorDetail", "false") }
            },
        )
    }

    /** U19.1: picked up by Flyway's auto-configuration as an AFTER_MIGRATE callback; a no-op without a login role. */
    @Bean
    fun appLoginRoleCallback(environment: Environment): Callback = AppLoginRoleCallback(AppLogin.from(environment))

    companion object {
        private val log = LoggerFactory.getLogger(UserScopeConfiguration::class.java)

        /**
         * Static, so that it is registered before the DataSource it wraps is created. With a login role (U19.1) the
         * pool's credentials become that role's before the pool starts; Flyway keeps the owner's (above).
         */
        @Bean
        @JvmStatic
        fun scopedDataSourcePostProcessor(environment: Environment): BeanPostProcessor = object : BeanPostProcessor {
            override fun postProcessAfterInitialization(bean: Any, beanName: String): Any {
                if (bean !is DataSource || bean is ScopedDataSource) return bean
                useLoginRole(bean, AppLogin.from(environment))
                return ScopedDataSource(bean)
            }
        }

        /** Points the pool at [login]'s role, or WARNs that the pool runs as the owner. */
        internal fun useLoginRole(pool: DataSource, login: AppLogin) {
            val name = login.username
            if (name == null) {
                log.warn(
                    "OPENCOACH_DB_APP_USERNAME is not set: the app connects as the database owner. SQL injected into the app " +
                        "could switch back to the owner's rights (DDL, DROP, COPY ... PROGRAM for a superuser, the Flyway " +
                        "history, every table without row-level security). A login role of its own leaves an injection none " +
                        "of those (ADR 0019 U19.1)",
                )
                return
            }
            check(pool is HikariDataSource) { "A database login role for the app needs the Hikari pool" }
            pool.username = name
            pool.password = login.password()
            log.info("The app pool connects as the database login role {}", name)
        }
    }
}
