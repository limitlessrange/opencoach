package dev.garmincoach.app.persistence

import org.springframework.jdbc.datasource.ConnectionHolder
import org.springframework.jdbc.datasource.DelegatingDataSource
import org.springframework.transaction.support.TransactionSynchronizationManager
import java.sql.Connection
import java.sql.SQLException
import javax.sql.DataSource

/**
 * The user the current thread acts for (ADR 0019 U2). Row-level security on every data table compares `user_id` with
 * the connection setting `garmincoach.user_id`, which [ScopedDataSource] sets from this scope on every connection
 * checkout. Outside a scope that setting is empty: no row is visible and every insert fails.
 *
 * Lives in `app` only; `core` passes users explicitly. Thread-bound, so work handed to another thread (the sync
 * executor) needs its own scope.
 */
object UserScope {
    private val current = ThreadLocal<Long>()

    /** The id of the user of the innermost scope on this thread, or null outside any scope. */
    fun currentUserId(): Long? = current.get()

    /**
     * Runs [block] as [userId] and restores the enclosing scope (or none) afterwards. A connection that is already
     * bound to this thread (a Spring or test transaction) was set at its checkout, so it is switched at entry and
     * switched back at exit.
     */
    fun <T> run(userId: Long, block: () -> T): T {
        require(userId > 0) { "A user id is positive" }
        val outer: Long? = current.get()
        current.set(userId)
        try {
            applyToBoundConnections(userId)
            return block()
        } finally {
            if (outer == null) current.remove() else current.set(outer)
            applyToBoundConnections(outer)
        }
    }

    /** The statement that puts [userId] (null = no user) on a connection; ids are Longs, so inlining is safe. */
    internal fun setUserSql(userId: Long?): String = "SELECT set_config('$USER_SETTING', '${userId ?: ""}', false)"

    private fun applyToBoundConnections(userId: Long?) {
        for ((key, value) in TransactionSynchronizationManager.getResourceMap()) {
            if (key !is ScopedDataSource || value !is ConnectionHolder || value.connectionHandle == null) continue
            try {
                value.connection.createStatement().use { it.execute(setUserSql(userId)) }
            } catch (e: SQLException) {
                // An aborted transaction runs no statement at all, and its rollback restores the value it had at checkout.
                if (e.sqlState != ABORTED_TRANSACTION) throw e
            }
        }
    }

    const val USER_SETTING = "garmincoach.user_id"
    private const val ABORTED_TRANSACTION = "25P02"
}

/**
 * The app's DataSource (ADR 0019 U2, U3): every checkout switches to the role [APP_ROLE], which is subject to row-level
 * security, and puts the current [UserScope] on the connection. Flyway does not use this DataSource: it migrates as
 * the owner.
 */
class ScopedDataSource(target: DataSource) : DelegatingDataSource(target), AutoCloseable {

    override fun getConnection(): Connection = prepare(super.getConnection())

    /** The wrapper is the bean, so its (inferred) destroy method must still close the pool. */
    override fun close() {
        (targetDataSource as? AutoCloseable)?.close()
    }

    override fun getConnection(username: String, password: String): Connection = prepare(super.getConnection(username, password))

    private fun prepare(connection: Connection): Connection {
        try {
            connection.createStatement().use { it.execute("SET ROLE $APP_ROLE; ${UserScope.setUserSql(UserScope.currentUserId())}") }
            // With auto-commit off, a later rollback would undo the role switch: commit it (nothing else is pending yet).
            if (!connection.autoCommit) connection.commit()
        } catch (e: SQLException) {
            connection.close()
            throw e
        } catch (e: RuntimeException) {
            connection.close()
            throw e
        }
        return connection
    }

    companion object {
        const val APP_ROLE = "garmincoach_app"
    }
}
