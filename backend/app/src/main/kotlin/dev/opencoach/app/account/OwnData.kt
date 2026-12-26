package dev.opencoach.app.account

/**
 * What the export reads of one person (ADR 0049 section 1.2), implemented in `persistence` because it is SQL. The package `account` itself
 * depends on nothing else of the app, so that it closes no package cycle.
 */
interface OwnData {
    /**
     * Runs [block] on the calling thread, scoped to [userId], inside ONE read-only transaction (`REPEATABLE READ`, times in UTC): every
     * read of [block] sees the same moment. The reader is valid only inside [block].
     */
    fun <T> snapshot(userId: Long, block: (OwnDataReader) -> T): T
}

interface OwnDataReader {
    /** The rows of [table] as one JSON text each, in [OwnTable.order]; the columns are those of the schema, minus `user_id` and [OwnTable.omit]. */
    fun rows(table: OwnTable, each: (String) -> Unit)

    /** The activities of the person that have a FIT file stored. */
    fun fitActivityIds(): List<Long>

    /** The FIT file of one activity, read on its own (one file in memory at a time). */
    fun fit(activityId: Long): ByteArray?

    /** The feedback rows of the person that have a screenshot. */
    fun screenshotIds(): List<String>

    fun screenshot(id: String): ByteArray?
}
