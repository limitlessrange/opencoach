package dev.opencoach.app.account

import dev.opencoach.app.persistence.JdbcOwnData
import dev.opencoach.app.support.OwnRowSeeder
import dev.opencoach.app.support.TestPostgres
import org.assertj.core.api.Assertions.assertThat
import org.flywaydb.core.Flyway
import org.junit.jupiter.api.Test
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.jdbc.datasource.DelegatingDataSource
import org.springframework.jdbc.datasource.DriverManagerDataSource
import org.springframework.jdbc.datasource.SingleConnectionDataSource
import java.io.ByteArrayOutputStream
import java.lang.reflect.InvocationHandler
import java.lang.reflect.InvocationTargetException
import java.lang.reflect.Proxy
import java.sql.Connection
import java.sql.PreparedStatement
import java.sql.Statement
import java.time.Instant
import java.time.ZoneOffset
import javax.sql.DataSource
import dev.opencoach.app.support.MutableClock

/**
 * ADR 0049 section 1.2: the reads of the export are ONE read-only `REPEATABLE READ` transaction with `SET LOCAL TimeZone='UTC'`, a fetch size of 100 on
 * every row statement, and every statement names `user_id`. The calls are recorded on the connection the export uses.
 */
class OwnDataTransactionTest {

    private val postgres = TestPostgres.newDatabase()
    private val direct = DriverManagerDataSource(postgres.url, postgres.user, postgres.secret)
    private val jdbc = JdbcTemplate(SingleConnectionDataSource(postgres.url, postgres.user, postgres.secret, true))
        .also { Flyway.configure().dataSource(direct).load().migrate() }
    private val events = mutableListOf<String>()
    private var checkouts = 0

    private val recording = object : DelegatingDataSource(direct) {
        override fun getConnection(): Connection {
            checkouts++
            return proxy(super.getConnection(), Connection::class.java) { name, args, call ->
                when (name) {
                    "setReadOnly" -> events += "readOnly=${args[0]}"
                    "setAutoCommit" -> events += "autoCommit=${args[0]}"
                    "setTransactionIsolation" -> events += "isolation=${args[0]}"
                    "commit", "rollback" -> events += name
                }
                val result = call()
                when (name) {
                    "createStatement" -> proxy(result as Statement, Statement::class.java) { n, a, c ->
                        if (n == "execute") events += "execute:${a[0]}"
                        c()
                    }
                    "prepareStatement" -> {
                        val sql = args[0] as String
                        proxy(result as PreparedStatement, PreparedStatement::class.java) { n, a, c ->
                            if (n == "setFetchSize") events += "fetch=${a[0]}:$sql"
                            if (n == "executeQuery") events += "query:$sql"
                            c()
                        }
                    }
                    else -> result
                }
            }
        }
    }

    private fun <T : Any> proxy(target: T, type: Class<T>, around: (String, Array<Any?>, () -> Any?) -> Any?): T {
        val handler = InvocationHandler { _, method, args ->
            val actual = args ?: emptyArray()
            around(method.name, actual) {
                try {
                    method.invoke(target, *actual)
                } catch (e: InvocationTargetException) {
                    throw e.targetException
                }
            }
        }
        return type.cast(Proxy.newProxyInstance(type.classLoader, arrayOf(type), handler))
    }

    @Test
    fun `the whole export is one read-only repeatable-read transaction in UTC, fetched by 100, naming the user in every statement`() {
        val anna = checkNotNull(
            jdbc.queryForObject("INSERT INTO app_user (username, password_hash, role, created_at) VALUES ('anna', 'x', 'USER', now()) RETURNING id", Long::class.java),
        )
        assertThat(OwnRowSeeder(jdbc).seed(anna)).isEmpty()
        events.clear()
        checkouts = 0
        val info = AccountInfo(anna, "anna", "USER", Instant.parse("2026-03-15T10:00:00Z"))

        AccountExporter(JdbcOwnData(recording), MutableClock(Instant.parse("2026-12-22T10:00:00Z")), ZoneOffset.UTC, "1.0")
            .export(info, ExportLanguage.NL, ByteArrayOutputStream())

        assertThat(checkouts).describedAs("one connection for the whole export").isEqualTo(1)
        val firstQuery = events.indexOfFirst { it.startsWith("query:") }
        val before = events.take(firstQuery)
        assertThat(before).contains("isolation=${Connection.TRANSACTION_REPEATABLE_READ}", "readOnly=true", "autoCommit=false")
        assertThat(before.indexOf("execute:SET LOCAL TimeZone = 'UTC'")).describedAs("the time zone is set before the first read").isGreaterThanOrEqualTo(0)
        assertThat(events.count { it == "commit" }).describedAs("one transaction, ended once").isEqualTo(1)
        assertThat(events.indexOf("commit")).isGreaterThan(events.indexOfLast { it.startsWith("query:") })

        val rowStatements = events.filter { it.startsWith("query:SELECT row_to_json") }
        assertThat(rowStatements).describedAs("one statement per table").hasSize(OwnTables.EXPORTED.size)
        assertThat(events.filter { it.startsWith("fetch=") }).describedAs("every row statement is fetched by 100")
            .containsExactlyInAnyOrderElementsOf(rowStatements.map { "fetch=100:" + it.removePrefix("query:") })
        val dataStatements = events.filter { it.startsWith("query:") && !it.contains("information_schema") }
        assertThat(dataStatements).describedAs("every data statement names user_id").allSatisfy { assertThat(it).contains("user_id = ?") }
        assertThat(events.takeLast(4)).describedAs("the connection goes back as it came")
            .containsExactly("rollback", "readOnly=false", "autoCommit=true", "isolation=${Connection.TRANSACTION_READ_COMMITTED}")
    }
}
