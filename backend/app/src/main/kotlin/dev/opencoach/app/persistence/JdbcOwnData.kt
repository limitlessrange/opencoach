package dev.opencoach.app.persistence

import dev.opencoach.app.account.OwnData
import dev.opencoach.app.account.OwnDataReader
import dev.opencoach.app.account.OwnTable
import dev.opencoach.app.account.OwnTables
import dev.opencoach.app.scope.UserScope
import org.springframework.stereotype.Repository
import java.sql.Connection
import java.util.UUID
import javax.sql.DataSource

/**
 * The reads of the account export (ADR 0049 section 1.2). One connection, checked out on the calling thread inside the caller's [UserScope], one
 * read-only `REPEATABLE READ` transaction with the times in UTC. Every statement names `user_id` as well as relying on the row-level security.
 * A row comes as `row_to_json(..)::text` with a fetch size of [FETCH_SIZE], so a table never sits in memory as a whole.
 */
@Repository
class JdbcOwnData(private val dataSource: DataSource) : OwnData {

    override fun <T> snapshot(userId: Long, block: (OwnDataReader) -> T): T = UserScope.run(userId) {
        dataSource.connection.use { connection ->
            val isolation = connection.transactionIsolation
            val autoCommit = connection.autoCommit
            try {
                connection.transactionIsolation = Connection.TRANSACTION_REPEATABLE_READ
                connection.autoCommit = false
                connection.isReadOnly = true
                connection.createStatement().use { it.execute("SET LOCAL TimeZone = 'UTC'") }
                val result = block(Reader(connection, userId))
                connection.commit()
                result
            } finally {
                runCatching {
                    connection.rollback()
                    connection.isReadOnly = false
                    connection.autoCommit = autoCommit
                    connection.transactionIsolation = isolation
                }
            }
        }
    }

    private class Reader(private val connection: Connection, private val userId: Long) : OwnDataReader {
        override fun rows(table: OwnTable, each: (String) -> Unit) {
            val columns = exportedColumns(connection, table)
            val select = columns.joinToString(", ") { quote(it) }
            val sql = "SELECT row_to_json(t)::text FROM (SELECT $select FROM ${quote(table.name)} WHERE ${OwnTables.USER_COLUMN} = ? ORDER BY ${table.order}) t"
            connection.prepareStatement(sql).use { statement ->
                statement.fetchSize = FETCH_SIZE
                statement.setLong(1, userId)
                statement.executeQuery().use { rs -> while (rs.next()) each(checkNotNull(rs.getString(1)) { "row_to_json gave null" }) }
            }
        }

        override fun fitActivityIds(): List<Long> = connection.prepareStatement(
            "SELECT activity_id FROM activity_file WHERE user_id = ? AND fit IS NOT NULL ORDER BY activity_id",
        ).use { statement ->
            statement.setLong(1, userId)
            statement.executeQuery().use { rs -> buildList { while (rs.next()) add(rs.getLong(1)) } }
        }

        override fun fit(activityId: Long): ByteArray? = connection.prepareStatement(
            "SELECT fit FROM activity_file WHERE user_id = ? AND activity_id = ?",
        ).use { statement ->
            statement.setLong(1, userId)
            statement.setLong(2, activityId)
            statement.executeQuery().use { rs -> if (rs.next()) rs.getBytes(1) else null }
        }

        override fun screenshotIds(): List<String> = connection.prepareStatement(
            "SELECT id::text FROM feedback WHERE user_id = ? AND screenshot IS NOT NULL ORDER BY id",
        ).use { statement ->
            statement.setLong(1, userId)
            statement.executeQuery().use { rs -> buildList { while (rs.next()) add(rs.getString(1)) } }
        }

        override fun screenshot(id: String): ByteArray? = connection.prepareStatement(
            "SELECT screenshot FROM feedback WHERE user_id = ? AND id = ?",
        ).use { statement ->
            statement.setLong(1, userId)
            statement.setObject(2, UUID.fromString(id))
            statement.executeQuery().use { rs -> if (rs.next()) rs.getBytes(1) else null }
        }
    }

    companion object {
        const val FETCH_SIZE = 100

        /**
         * The columns of [table] that go into the JSON, in table order: all of the schema without `user_id` and [OwnTable.omit]. Read from the
         * catalog on purpose, so that a column a later migration adds is exported, and `OwnTablesTest` looks at it.
         */
        fun exportedColumns(connection: Connection, table: OwnTable): List<String> = connection.prepareStatement(
            "SELECT column_name FROM information_schema.columns WHERE table_schema = 'public' AND table_name = ? ORDER BY ordinal_position",
        ).use { statement ->
            statement.setString(1, table.name)
            statement.executeQuery().use { rs -> buildList { while (rs.next()) add(rs.getString(1)) } }
        }.filter { it != OwnTables.USER_COLUMN && it !in table.omit }

        private fun quote(identifier: String) = "\"" + identifier.replace("\"", "\"\"") + "\""
    }
}
