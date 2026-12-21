package dev.opencoach.app.support

import org.springframework.beans.factory.config.BeanPostProcessor
import org.springframework.core.Ordered
import org.springframework.core.PriorityOrdered
import org.springframework.jdbc.datasource.DelegatingDataSource
import java.lang.reflect.InvocationTargetException
import java.lang.reflect.Method
import java.lang.reflect.Proxy
import java.sql.Connection
import java.sql.PreparedStatement
import java.sql.Statement
import javax.sql.DataSource

/** What one [StatementCounter.record] saw on its thread: the SQL of every execution, and how often a connection was taken. */
class RecordedStatements(val sql: List<String>, val checkouts: Int) {

    /** The SQL that ran most often, with its count: more than a few of the same is a read in a loop. */
    val mostRepeated: Pair<String, Int>? = sql.groupingBy { it }.eachCount().maxByOrNull { it.value }?.toPair()
}

/**
 * Counts the SQL statements of a block of test code on the current thread. The statement with which
 * `ScopedDataSource` puts the role and the user on every connection is not in [RecordedStatements.sql]: there is
 * exactly one per checkout.
 */
object StatementCounter {
    private class Recording {
        val sql = mutableListOf<String>()
        var checkouts = 0
    }

    private val current = ThreadLocal<Recording?>()

    fun record(block: () -> Unit): RecordedStatements {
        check(current.get() == null) { "a recording is already running on this thread" }
        val recording = Recording()
        current.set(recording)
        try {
            block()
        } finally {
            current.remove()
        }
        return RecordedStatements(recording.sql, recording.checkouts)
    }

    internal fun checkout() {
        current.get()?.let { it.checkouts++ }
    }

    internal fun executed(sql: String) {
        if (!sql.startsWith("SET ROLE ")) current.get()?.sql?.add(sql.replace(WHITESPACE, " ").trim())
    }

    private val WHITESPACE = Regex("\\s+")
}

/**
 * Puts the counter between the connection pool and the app's `ScopedDataSource`: it runs before the (unordered)
 * post-processor of `UserScopeConfiguration`. Register it as a `@JvmStatic @Bean` of a test configuration's companion.
 * Not for a test with a database login role (`OPENCOACH_DB_APP_USERNAME`): that path needs to see the Hikari pool itself
 * and refuses to start with the counter around it.
 */
class CountingDataSourcePostProcessor : BeanPostProcessor, PriorityOrdered {
    override fun getOrder(): Int = Ordered.HIGHEST_PRECEDENCE

    override fun postProcessAfterInitialization(bean: Any, beanName: String): Any =
        if (bean is DataSource && bean !is CountingDataSource) CountingDataSource(bean) else bean
}

private class CountingDataSource(target: DataSource) : DelegatingDataSource(target), AutoCloseable {

    override fun getConnection(): Connection {
        StatementCounter.checkout()
        return counting(super.getConnection())
    }

    override fun close() {
        (targetDataSource as? AutoCloseable)?.close()
    }
}

private fun counting(connection: Connection): Connection = proxy(Connection::class.java) { method, args ->
    val result = method.call(connection, args)
    when {
        method.name.startsWith("prepare") && result is PreparedStatement -> counting(result, args?.firstOrNull() as String)
        method.name == "createStatement" && result is Statement -> counting(result)
        else -> result
    }
}

private fun counting(statement: PreparedStatement, sql: String): PreparedStatement = proxy(PreparedStatement::class.java) { method, args ->
    if (method.name.startsWith("execute")) StatementCounter.executed(sql)
    method.call(statement, args)
}

private fun counting(statement: Statement): Statement = proxy(Statement::class.java) { method, args ->
    if (method.name.startsWith("execute")) StatementCounter.executed(args?.firstOrNull() as? String ?: "batch")
    method.call(statement, args)
}

private fun <T> proxy(type: Class<T>, handler: (Method, Array<Any?>?) -> Any?): T =
    type.cast(Proxy.newProxyInstance(type.classLoader ?: StatementCounter::class.java.classLoader, arrayOf(type)) { _, method, args -> handler(method, args) })

private fun Method.call(target: Any, args: Array<Any?>?): Any? =
    try {
        invoke(target, *args.orEmpty())
    } catch (e: InvocationTargetException) {
        throw e.targetException
    }
