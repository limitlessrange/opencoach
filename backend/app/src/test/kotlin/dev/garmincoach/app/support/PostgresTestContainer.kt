package dev.garmincoach.app.support

import org.springframework.boot.jdbc.autoconfigure.JdbcConnectionDetails
import org.springframework.boot.test.context.TestConfiguration
import org.springframework.context.annotation.Bean
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.jdbc.datasource.SingleConnectionDataSource
import org.testcontainers.postgresql.PostgreSQLContainer
import java.sql.DriverManager
import java.util.concurrent.atomic.AtomicInteger

/**
 * Postgres for integration tests. Import it into any Spring test:
 *
 * ```
 * @SpringBootTest
 * @Import(PostgresTestContainer::class)
 * class MyEndToEndTest { ... }
 * ```
 *
 * Every application context gets its own empty database (so its own Flyway run and no data from other test classes),
 * but all of them live in ONE container per test JVM ([TestPostgres]). A container per context (and per migration
 * test) started ~30 containers per run. Inject [TestDatabase] to reach this context's database outside the DataSource.
 */
@TestConfiguration(proxyBeanMethods = false)
class PostgresTestContainer {
    @Bean
    fun postgresConnectionDetails(): TestDatabase = TestPostgres.newDatabase()
}

/**
 * The connection to one database in the shared test container. The app's DataSource runs as `garmincoach_app` under
 * row-level security (ADR 0019); [owner] is the database owner, for test setup and inspection that must see every
 * row whatever the scope (U4) and for TRUNCATE (the app role has no grant for it).
 */
data class TestDatabase(
    val url: String,
    val user: String,
    val secret: String,
) : JdbcConnectionDetails {
    override fun getJdbcUrl(): String = url
    override fun getUsername(): String = user
    override fun getPassword(): String = secret

    /**
     * One owner connection (it bypasses row-level security). `user_id` has no column default (ADR 0019 U19.2): every
     * insert names its user, e.g. [ownerId].
     */
    val owner: JdbcTemplate by lazy { JdbcTemplate(SingleConnectionDataSource(url, user, secret, true)) }

    /** The lowest user id: the owner whose data the app shows with auth off (ADR 0019 U1). */
    fun ownerId(): Long = checkNotNull(owner.queryForObject("SELECT min(id) FROM app_user", Long::class.java)) { "no user yet" }
}

/**
 * The one Postgres container of a test JVM, started on first use and removed by Testcontainers when the JVM exits.
 * Tuned for throwaway data: no fsync, data directory in memory. Use [newDatabase] for a fresh, empty database, also in
 * plain (non-Spring) tests such as the migration tests. The memory-capped CI runner (ADR 0017 D2) sets the system
 * property `gc.test.pgTmpfs=false`: every test database would otherwise count against its 3 GB cap; with fsync off the
 * container's disk is barely slower.
 */
object TestPostgres {
    private val container: PostgreSQLContainer by lazy {
        PostgreSQLContainer("postgres:18-alpine")
            .withCommand(
                "postgres", "-c", "fsync=off", "-c", "synchronous_commit=off", "-c", "full_page_writes=off",
                // cached Spring contexts keep their Hikari pools (10 connections each) open until the JVM exits
                "-c", "max_connections=500",
            )
            .apply { if (System.getProperty("gc.test.pgTmpfs") != "false") withTmpFs(mapOf("/var/lib/postgresql" to "rw")) }
            .apply { start() }
    }
    private val counter = AtomicInteger()

    fun newDatabase(): TestDatabase {
        val name = "test_${counter.incrementAndGet()}"
        DriverManager.getConnection(container.jdbcUrl, container.username, container.password).use {
            it.createStatement().use { statement -> statement.execute("CREATE DATABASE $name") }
        }
        val url = "jdbc:postgresql://${container.host}:${container.getMappedPort(PostgreSQLContainer.POSTGRESQL_PORT)}/$name"
        return TestDatabase(url, container.username, container.password)
    }
}
