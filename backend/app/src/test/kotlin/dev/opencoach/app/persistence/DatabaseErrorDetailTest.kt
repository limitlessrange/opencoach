package dev.opencoach.app.persistence

import ch.qos.logback.classic.Logger
import ch.qos.logback.classic.spi.ILoggingEvent
import ch.qos.logback.classic.spi.ThrowableProxyUtil
import ch.qos.logback.core.read.ListAppender
import dev.opencoach.app.config.UserScopeConfiguration
import dev.opencoach.app.support.PersistenceTest
import org.assertj.core.api.Assertions.assertThat
import org.flywaydb.core.Flyway
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.jdbc.autoconfigure.JdbcConnectionDetails
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.jdbc.datasource.DriverManagerDataSource
import org.springframework.transaction.annotation.Propagation
import org.springframework.transaction.annotation.Transactional
import java.sql.SQLException
import javax.sql.DataSource

/**
 * ADR 0048 R1: a database error carries no stored value. PostgreSQL's "Detail:" of a unique violation is the key that exists
 * ("Key (key)=(value) already exists."); every `log.error(..., e)` prints the exception chain. Every DataSource the app builds sets
 * `logServerErrorDetail=false`: the pool (application.yml) and the owner's Flyway source ([UserScopeConfiguration]). Each test below
 * fails a write through the real source with a recognisable text value and looks at the messages of the chain and at the log line that
 * prints it. The table is `server_setting`: the server leaves the detail out of a table with row-level security, so a user table
 * would prove nothing.
 */
@PersistenceTest
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class DatabaseErrorDetailTest @Autowired constructor(
    private val pool: DataSource,
    private val details: JdbcConnectionDetails,
) {
    private val marker = "geheime-sleutel-q7x-4711"
    private val insert = "INSERT INTO server_setting (key, value, updated_at) VALUES (?, 'x', now())"

    @AfterEach
    fun cleanUp() {
        JdbcTemplate(pool).update("DELETE FROM server_setting WHERE key = ?", marker)
    }

    /** Stores the [marker] key, then stores it again through [jdbc]: the second write is the failure. */
    private fun duplicate(jdbc: JdbcTemplate): Throwable {
        jdbc.update(insert, marker)
        return checkNotNull(runCatching { jdbc.update(insert, marker) }.exceptionOrNull()) { "the second insert should fail" }
    }

    private fun assertNoValue(failure: Throwable) {
        val chain = generateSequence(failure) { it.cause }.toList()
        val messages = chain.mapNotNull { it.message }
        assertThat(chain.filterIsInstance<SQLException>().map { it.sqlState }).describedAs("not vacuous: the unique key failed").contains("23505")
        assertThat(messages.joinToString("\n")).describedAs("not vacuous: the server's message reached the chain").contains("server_setting_pkey")
        assertThat(messages).noneMatch { it.contains(marker) }

        val appender = ListAppender<ILoggingEvent>().also { it.start() }
        val logger = LoggerFactory.getLogger("dev.opencoach.app.persistence.DatabaseErrorDetailTest") as Logger
        logger.addAppender(appender)
        try {
            logger.error("The write failed", failure)
        } finally {
            logger.detachAppender(appender)
        }
        val logged = appender.list.joinToString("\n") { it.formattedMessage + "\n" + ThrowableProxyUtil.asString(it.throwableProxy) }
        assertThat(logged).describedAs("not vacuous: the log line prints the chain").contains("server_setting_pkey")
        assertThat(logged).doesNotContain(marker)
    }

    @Test
    fun `the app pool keeps the key of a unique violation out of the exception chain and the log`() {
        assertNoValue(duplicate(JdbcTemplate(pool)))
    }

    @Test
    fun `the owner source of Flyway keeps the key of a unique violation out of the exception chain and the log`() {
        val config = Flyway.configure()
        UserScopeConfiguration().ownerFlywayDataSource(details).customize(config)
        val owner = config.dataSource
        assertThat(owner).isInstanceOf(DriverManagerDataSource::class.java)
        assertNoValue(duplicate(JdbcTemplate(owner)))
    }
}
